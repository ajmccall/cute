import test from 'node:test';
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { request } from 'node:https';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createServer } from '../src/server.js';
import { createTestGoogle } from '../test-support/google.js';
import { createLostJoinProxy } from '../test-support/lost-join-proxy.js';

test('proxy drops a committed Player join response and forwards the identical retry over verified TLS', { timeout: 20_000 }, async () => {
 const dir = mkdtempSync(join(tmpdir(), 'cute-proxy-test-'));
 let app: ReturnType<typeof createServer> | undefined;
 let proxy: ReturnType<typeof createLostJoinProxy> | undefined;
 try {
  const key = join(dir, 'key.pem'), cert = join(dir, 'cert.pem');
  execFileSync('openssl', ['req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-days', '1',
   '-keyout', key, '-out', cert, '-subj', '/CN=localhost', '-addext', 'subjectAltName=IP:127.0.0.1'],
  { stdio: 'ignore', timeout: 5000 });
  const tls = { key: readFileSync(key), cert: readFileSync(cert) };
  const google = createTestGoogle();
  app = createServer(join(dir, 'db'), Date.now, tls, google.verifier);
  const upstream = await app.listen({ host: '127.0.0.1', port: 0 });
  proxy = createLostJoinProxy({ ...tls, ca: tls.cert, upstream });
  const server = proxy.server;
  await new Promise<void>((resolve, reject) => { server.once('error', reject); server.listen(0, '127.0.0.1', resolve); });
  const address = server.address();
  assert.ok(address && typeof address !== 'string');
  const base = `https://127.0.0.1:${address.port}`;
  const send = (method: string, path: string, token?: string, body?: object, ca: Buffer = tls.cert) =>
   new Promise<{ status: number; data: string; json: any }>((resolve, reject) => {
    const payload = body ? JSON.stringify(body) : undefined;
    const req = request(base + path, {
     method, ca, rejectUnauthorized: true,
     headers: { ...(token ? { authorization: `Bearer ${token}` } : {}), ...(payload ? { 'content-type': 'application/json' } : {}) },
    }, res => {
     let data = '';
     res.setEncoding('utf8');
     res.on('data', chunk => { data += chunk; });
     res.once('error', reject);
     res.once('end', () => resolve({ status: res.statusCode!, data, json: data ? JSON.parse(data) : null }));
    });
    req.once('error', reject);
    req.setTimeout(5000, () => req.destroy(new Error('Test request timed out')));
    req.end(payload);
   });
  const nonce = randomUUID(), idToken = google.sign(nonce, { sub: 'proxy-subject', given_name: 'Ada' });
  const session = await send('POST', '/v1/sessions', undefined, { idToken, nonce });
  assert.equal(session.status, 200);
  const token = session.json.playerToken;
  assert.equal((await send('PUT', '/v1/me/name', token, { name: 'Ada' })).status, 200);
  const body = { joinId: randomUUID(), target: 7 };
  await assert.rejects(send('POST', '/v1/me/joins', token, body, Buffer.alloc(0)), { code: 'DEPTH_ZERO_SELF_SIGNED_CERT' });
  await assert.rejects(send('POST', '/v1/me/joins', token, body), { code: 'ECONNRESET' });
  const retry = await send('POST', '/v1/me/joins', token, body);
  assert.equal(retry.status, 200);
  assert.equal(retry.json.game.match.target, 7);
  await assert.rejects(proxy.verify(), /no successful app read/i);
  assert.equal((await send('GET', '/v1/me/game', token)).status, 200);
  await proxy.verify();
  // A fresh Player over the service contract takes the opposite seat in the same game.
  const peerNonce = randomUUID(), peerToken = google.sign(peerNonce, { sub: 'proxy-peer', given_name: 'Grace' });
  const peerSession = await send('POST', '/v1/sessions', undefined, { idToken: peerToken, nonce: peerNonce });
  await send('PUT', '/v1/me/name', peerSession.json.playerToken, { name: 'Grace' });
  const peer = await send('POST', '/v1/me/joins', peerSession.json.playerToken, { joinId: randomUUID(), target: 7 });
  assert.equal(peer.status, 200);
  assert.equal(peer.json.game.id, retry.json.game.id);
  assert.equal(peer.json.game.state, 'playing');
  assert.equal(peer.json.game.match.target, 7);
  assert.notEqual(peer.json.seat, retry.json.seat);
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
