import { randomBytes, randomUUID } from 'node:crypto';
import type { IncomingMessage } from 'node:http';
import { createServer, request } from 'node:https';
import { isDeepStrictEqual } from 'node:util';

const joinPath = '/v1/matchmaking/joins';
const timeout = 12_000;
const diagnosticCodes = new Set([
 'ECONNREFUSED', 'ECONNRESET', 'ETIMEDOUT', 'DEPTH_ZERO_SELF_SIGNED_CERT',
 'UNABLE_TO_VERIFY_LEAF_SIGNATURE', 'UNABLE_TO_GET_ISSUER_CERT_LOCALLY',
 'ERR_TLS_CERT_ALTNAME_INVALID', 'ERR_SSL_TLSV1_ALERT_UNKNOWN_CA',
]);

function diagnostic(error: unknown): string {
 const code = (error as NodeJS.ErrnoException | undefined)?.code;
 return code && diagnosticCodes.has(code) ? ` (${code})` : '';
}

type Options = {
 key: Buffer;
 cert: Buffer;
 ca: Buffer;
 upstream: string;
 report?: (event: string) => void;
};
type SeatGame = {
 seat: 'white' | 'black';
 game: { id: string; state: string; revision: number };
};
type Attempt = { authorization?: string; body: Buffer; status?: number; reply?: SeatGame };

async function read(message: IncomingMessage): Promise<Buffer> {
 const chunks: Buffer[] = [];
 let size = 0;
 for await (const chunk of message) {
  size += chunk.length;
  if (size > 64 * 1024) throw new Error('Unexpectedly large request or response');
  chunks.push(chunk);
 }
 return Buffer.concat(chunks);
}

// These assertions never include an identifier, credential, or raw message in an error.
export class EvidenceError extends Error {}

function requireEvidence(condition: unknown, message: string): asserts condition {
 if (!condition) throw new EvidenceError(message);
}

export function createLostJoinProxy({ key, cert, ca, upstream, report = () => {} }: Options) {
 const origin = new URL(upstream);
 if (origin.protocol !== 'https:' || origin.hostname !== '127.0.0.1') {
  throw new Error('Expected a loopback HTTPS service');
 }
 const attempts: Attempt[] = [];
 let dropped = false;
 let readRecoveredSeat = false;

 function exchange(path: string, authorization: string | undefined, body?: Buffer) {
  return new Promise<{ status: number; data: Buffer }>((resolve, reject) => {
   const req = request(new URL(path, origin), {
    method: body ? 'POST' : 'GET', ca, agent: false, rejectUnauthorized: true,
    headers: {
     ...(authorization ? { authorization } : {}),
     ...(body ? { 'content-type': 'application/json', 'content-length': body.length } : {}),
    },
   }, async response => {
    try { resolve({ status: response.statusCode ?? 502, data: await read(response) }); }
    catch (error) { reject(error); }
   });
   const timer = setTimeout(() => req.destroy(new Error('Upstream deadline exceeded')), timeout);
   req.on('close', () => clearTimeout(timer));
   req.on('error', reject);
   req.end(body);
  });
 }

 const server = createServer({ key, cert, requestTimeout: timeout }, async (incoming, outgoing) => {
  const path = incoming.url ?? '';
  const join = incoming.method === 'POST' && path === joinPath;
  if (!join && !(incoming.method === 'GET' && /^\/v1\/games\/[\w-]+$/.test(path))) {
   outgoing.writeHead(404).end();
   return;
  }
  try {
   let attempt: Attempt | undefined;
   const authorization = incoming.headers.authorization;
   if (join) {
    attempt = { authorization, body: await read(incoming) };
    attempts.push(attempt);
   }
   const { status, data } = await exchange(path, authorization, attempt?.body);
   if (attempt) {
    attempt.status = status;
    if (status === 200) {
     attempt.reply = JSON.parse(data.toString()) as SeatGame;
     if (!dropped) {
      // The complete success has been read; the transaction is committed before EOF to the app.
      dropped = true;
      outgoing.destroy();
      report('Committed join reply dropped');
      return;
     }
    }
    report(`Join reply forwarded (HTTP ${status})`);
   } else if (!readRecoveredSeat && status === 200) {
    const retry = attempts[1];
    const recovered = retry?.reply;
    if (recovered && path === `/v1/games/${recovered.game.id}`) {
     const { credential } = JSON.parse(retry.body.toString());
     const current = JSON.parse(data.toString()) as SeatGame;
     if (authorization === `Bearer ${credential}` && current.seat === recovered.seat &&
      current.game.id === recovered.game.id && current.game.state === 'waiting') {
      readRecoveredSeat = true;
      report('App read the waiting game using the recovered seat');
     }
    }
   }
   outgoing.writeHead(status, { 'content-type': 'application/json' }).end(data);
  } catch (error) {
   report(`Proxy could not complete an exchange${diagnostic(error)}`);
   outgoing.destroy();
  }
 });
 server.on('tlsClientError', error => report(`Client TLS handshake did not complete${diagnostic(error)}`));

 async function verify() {
  requireEvidence(dropped, 'No committed join reply reached the proxy');
  requireEvidence(attempts.length === 2, `Expected one app join and one retry; saw ${attempts.length}`);
  const [first, retry] = attempts;
  requireEvidence(first.reply && retry.reply, 'A join did not receive a success upstream');
  requireEvidence(first.authorization && first.authorization === retry.authorization,
   'The app retried with a different installation authorization');
  requireEvidence(isDeepStrictEqual(JSON.parse(first.body.toString()), JSON.parse(retry.body.toString())),
   'The app retried with different join fields');
  const { seat, game } = first.reply;
  requireEvidence(game.state === 'waiting' && retry.reply.game.state === 'waiting' &&
   retry.reply.seat === seat && retry.reply.game.id === game.id && retry.reply.game.revision === game.revision,
   'Retry did not recover the same waiting seat and game');
  requireEvidence(readRecoveredSeat, 'No successful app read of the recovered waiting seat');

  async function joinFreshPeer() {
   const secret = () => randomBytes(32).toString('base64url');
   const response = await exchange(joinPath, `Bearer ${secret()}`,
    Buffer.from(JSON.stringify({ joinId: randomUUID(), credential: secret() })));
   requireEvidence(response.status === 200, 'Fresh peer join was rejected');
   return JSON.parse(response.data.toString()) as SeatGame;
  }

  const peer = await joinFreshPeer();
  requireEvidence(peer.game.id === game.id && peer.seat !== seat && peer.game.state === 'playing',
   'Fresh peer did not take the opposite seat in the original game');
  const next = await joinFreshPeer();
  requireEvidence(next.game.id !== game.id && next.game.state === 'waiting',
   'Another peer found an unexpected waiting game after the original filled');
  report('Verified identical request, same game and seat, and no duplicate waiting game');
 }

 return { server, verify };
}
