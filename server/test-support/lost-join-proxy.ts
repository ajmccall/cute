import { randomUUID } from 'node:crypto';
import type { IncomingMessage } from 'node:http';
import { createServer, request } from 'node:https';
import { isDeepStrictEqual } from 'node:util';

const joinPath = '/v1/me/joins';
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
type SeatGame = { seat: 'white' | 'black'; game: { id: string; state: string; revision: number } };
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

  function exchange(path: string, method: string, authorization: string | undefined, body?: Buffer) {
    return new Promise<{ status: number; data: Buffer }>((resolve, reject) => {
      const req = request(new URL(path, origin), {
        method, ca, agent: false, rejectUnauthorized: true,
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
    const method = incoming.method ?? 'GET';
    const join = method === 'POST' && path === joinPath;
    try {
      let attempt: Attempt | undefined;
      const authorization = incoming.headers.authorization;
      const body = method === 'POST' || method === 'PUT' ? await read(incoming) : undefined;
      if (join) { attempt = { authorization, body: body! }; attempts.push(attempt); }
      const { status, data } = await exchange(path, method, authorization, body);
      if (attempt) {
        attempt.status = status;
        if (status === 200) {
          attempt.reply = JSON.parse(data.toString()) as SeatGame;
          if (!dropped) {
            dropped = true;
            outgoing.destroy();
            report('Committed join reply dropped');
            return;
          }
        }
        report(`Join reply forwarded (HTTP ${status})`);
      } else if (!readRecoveredSeat && method === 'GET' && path === '/v1/me/game' && status === 200) {
        const retry = attempts[1]?.reply;
        if (retry && authorization && authorization === attempts[1]?.authorization) {
          const current = JSON.parse(data.toString()) as { game?: { id: string; state: string; seat: string } | null };
          if (current.game && current.game.id === retry.game.id && current.game.seat === retry.seat && current.game.state === 'waiting') {
            readRecoveredSeat = true;
            report('App read the waiting game using the recovered Player token');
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
      'The app retried with a different Player authorization');
    requireEvidence(isDeepStrictEqual(JSON.parse(first.body.toString()), JSON.parse(retry.body.toString())),
      'The app retried with different join fields');
    const { seat, game } = first.reply!;
    requireEvidence(game.state === 'waiting' && retry.reply!.game.state === 'waiting' &&
      retry.reply!.seat === seat && retry.reply!.game.id === game.id && retry.reply!.game.revision === game.revision,
      'Retry did not recover the same waiting seat and game');
    requireEvidence(readRecoveredSeat, 'No successful app read of the recovered waiting seat');
    report('Verified identical Player request, same game and seat, and a recovered seat read');
  }

  return { server, verify };
}
