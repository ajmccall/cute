import test from 'node:test';
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { randomBytes, randomUUID } from 'node:crypto';
import { mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { request } from 'node:https';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createServer } from '../src/server.js';
import { createLostJoinProxy } from '../test-support/lost-join-proxy.js';

test('proxy drops a committed join response and forwards the same join over verified TLS', { timeout: 20_000 }, async () => {
 const dir = mkdtempSync(join(tmpdir(), 'cute-proxy-test-'));
 let app: ReturnType<typeof createServer> | undefined;
 let proxy: ReturnType<typeof createLostJoinProxy> | undefined;
 try {
  const key = join(dir, 'key.pem'), cert = join(dir, 'cert.pem');
  execFileSync('openssl', ['req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-days', '1',
   '-keyout', key, '-out', cert, '-subj', '/CN=localhost', '-addext', 'subjectAltName=IP:127.0.0.1'],
  { stdio: 'ignore', timeout: 5000 });
  const tls = { key: readFileSync(key), cert: readFileSync(cert) };
  app = createServer(join(dir, 'db'), Date.now, tls);
  const upstream = await app.listen({ host: '127.0.0.1', port: 0 });
  proxy = createLostJoinProxy({ ...tls, ca: tls.cert, upstream });
  const server = proxy.server;
  await new Promise<void>((resolve, reject) => {
   server.once('error', reject);
   server.listen(0, '127.0.0.1', resolve);
  });
  const address = server.address();
  assert.ok(address && typeof address !== 'string');
  const installation = randomBytes(32).toString('base64url');
  const joinId = randomUUID(), credential = randomBytes(32).toString('base64url');
  const send = (path: string, authorization: string, body?: string, ca: Buffer = tls.cert) =>
   new Promise<{ status: number; data: string }>((resolve, reject) => {
    const req = request(`https://127.0.0.1:${address.port}${path}`, {
     method: body ? 'POST' : 'GET', ca, rejectUnauthorized: true,
     headers: { authorization: `Bearer ${authorization}`, 'content-type': 'application/json' },
    }, res => {
     let data = '';
     res.setEncoding('utf8');
     res.on('data', chunk => { data += chunk; });
     res.once('error', reject);
     res.once('end', () => resolve({ status: res.statusCode!, data }));
    });
    req.once('error', reject);
    req.setTimeout(5000, () => req.destroy(new Error('Test request timed out')));
    req.end(body);
   });
  const path = '/v1/matchmaking/joins';
  const body = JSON.stringify({ joinId, credential });
  await assert.rejects(send(path, installation, body, Buffer.alloc(0)), { code: 'DEPTH_ZERO_SELF_SIGNED_CERT' });
  await assert.rejects(send(path, installation, body), { code: 'ECONNRESET' });
  // JSON property order isn't part of the installation, join ID or seat credential.
  const retry = await send(path, installation, JSON.stringify({ credential, joinId }));
  assert.equal(retry.status, 200);
  await assert.rejects(proxy.verify(), /no successful app read/i);
  const gamePath = `/v1/games/${JSON.parse(retry.data).game.id}`;
  assert.equal((await send(gamePath, credential)).status, 200);
  await proxy.verify();
 } finally {
  if (proxy) {
   const server = proxy.server;
   server.closeAllConnections();
   await new Promise<void>(resolve => server.close(() => resolve()));
  }
  if (app) await app.close();
  rmSync(dir, { recursive: true, force: true });
 }
});
