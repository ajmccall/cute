import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawn, spawnSync } from 'node:child_process';
import https from 'node:https';
import { once } from 'node:events';
import { randomUUID } from 'node:crypto';
import { createServer } from '../src/server.js';
import { createTestGoogle } from '../test-support/google.js';

function certificate(dir: string) {
  const key = join(dir, 'key.pem'), cert = join(dir, 'cert.pem');
  const certgen = spawnSync('openssl', ['req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-keyout', key, '-out', cert, '-days', '1', '-subj', '/CN=localhost', '-addext', 'subjectAltName=IP:127.0.0.1'], { encoding: 'utf8' });
  assert.equal(certgen.status, 0, certgen.stderr);
  return { key, cert, tls: { key: readFileSync(key), cert: readFileSync(cert) } };
}

function request(method: string, url: string, options: { token?: string; body?: object; ca?: Buffer } = {}) {
  return new Promise<{ status: number; headers: Record<string, string | string[] | undefined>; body: any; text: string }>((resolve, reject) => {
    const payload = options.body ? JSON.stringify(options.body) : undefined;
    const req = https.request(url, {
      method, ca: options.ca, rejectUnauthorized: true, timeout: 3000,
      headers: {
        ...(options.token ? { authorization: `Bearer ${options.token}` } : {}),
        ...(payload ? { 'content-type': 'application/json' } : {}),
      },
    }, res => {
      let text = '';
      res.setEncoding('utf8');
      res.on('data', chunk => { text += chunk; });
      res.on('end', () => resolve({ status: res.statusCode ?? 0, headers: res.headers, body: text ? JSON.parse(text) : null, text }));
    });
    req.on('error', reject);
    req.on('timeout', () => req.destroy(new Error('timeout')));
    req.end(payload);
  });
}

test('Player sign-in, naming, matching and game reads work over verified HTTPS with controlled Google keys', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'cute-https-')), db = join(dir, 'game.sqlite');
  const { tls } = certificate(dir);
  const google = createTestGoogle();
  const app = createServer(db, Date.now, tls, google.verifier);
  try {
    const base = await app.listen({ host: '127.0.0.1', port: 0 });
    await assert.rejects(request('POST', `${base}/v1/sessions`, { body: { idToken: 'not-a-token', nonce: 'n' } }), { code: 'DEPTH_ZERO_SELF_SIGNED_CERT' });
    const signIn = async (sub: string, name: string) => {
      const nonce = randomUUID();
      const idToken = google.sign(nonce, { sub, given_name: name });
      const session = await request('POST', `${base}/v1/sessions`, { ca: tls.cert, body: { idToken, nonce } });
      assert.equal(session.status, 200, session.text);
      assert.equal(session.headers['cache-control'], 'no-store');
      const token = session.body.playerToken;
      const named = await request('PUT', `${base}/v1/me/name`, { ca: tls.cert, token, body: { name } });
      assert.equal(named.status, 200, named.text);
      assert.equal(named.body.player.name, name);
      return token;
    };
    const white = await signIn('https-white', 'Ada');
    const black = await signIn('https-black', 'Grace');
    const absent = await request('GET', `${base}/v1/me/game`, { ca: tls.cert, token: white });
    assert.deepEqual(absent.body, { game: null });
    const first = await request('POST', `${base}/v1/me/joins`, { ca: tls.cert, token: white, body: { joinId: randomUUID(), target: 15 } });
    assert.equal(first.status, 200, first.text);
    const second = await request('POST', `${base}/v1/me/joins`, { ca: tls.cert, token: black, body: { joinId: randomUUID(), target: 15 } });
    assert.equal(second.status, 200, second.text);
    assert.equal(second.body.game.id, first.body.game.id);
    assert.equal(second.body.game.state, 'playing');
    const whiteSeat = first.body.seat === 'white' ? white : black;
    const blackSeat = whiteSeat === white ? black : white;
    const act = async (token: string, view: { id: string; revision: number }, kind: string) => {
      const reply = await request('POST', `${base}/v1/me/game/actions`, { ca: tls.cert, token, body: {
        actionId: randomUUID(), gameId: view.id, expectedRevision: view.revision, kind,
      } });
      assert.equal(reply.status, 200, reply.text);
      return reply.body.game;
    };
    const between = await act(whiteSeat, second.body.game, 'resign');
    assert.deepEqual(between.match.scoreHalfPoints, { white: 0, black: 2 });
    const ready = await act(whiteSeat, between, 'nextGame');
    assert.equal(ready.state, 'betweenGames');
    const next = await act(blackSeat, between, 'nextGame');
    assert.equal(next.state, 'playing');
    assert.equal(next.seat, 'white');
    assert.notEqual(next.id, between.id);
    const over = await act(whiteSeat, next, 'leaveMatch');
    const resumed = await request('GET', `${base}/v1/me/game`, { token: blackSeat, ca: tls.cert });
    assert.equal(resumed.status, 200, resumed.text);
    assert.deepEqual(resumed.body.game.match, over.match);
    assert.deepEqual(over.match.result, { winner: 'white', reason: 'concession' });
    assert.equal(over.result, null);
    const missing = await request('GET', `${base}/v1/me/game`, { ca: tls.cert });
    assert.equal(missing.status, 401); assert.deepEqual(missing.body, { error: 'invalidCredential' });
    const badToken = await request('GET', `${base}/v1/me/game`, { ca: tls.cert, token: 'A'.repeat(43) });
    assert.equal(badToken.status, 401); assert.deepEqual(badToken.body, { error: 'invalidCredential' });
    const out = await request('DELETE', `${base}/v1/session`, { ca: tls.cert, token: white });
    assert.equal(out.status, 204); assert.equal(out.text, '');
    assert.equal((await request('GET', `${base}/v1/me/game`, { ca: tls.cert, token: white })).status, 401);
    assert.equal((await request('GET', `${base}/v1/me/game`, { ca: tls.cert, token: black })).status, 200);
  } finally { await app.close(); rmSync(dir, { recursive: true, force: true }); }
});

test('operator CLI serves only verified HTTPS and requires the Google client ID configuration', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'cute-tls-')), db = join(dir, 'game.sqlite');
  const { key, cert, tls } = certificate(dir);
  const child = spawn(process.execPath, ['--import', 'tsx', 'src/cli.ts', 'serve', '--db', db, '--host', '127.0.0.1', '--port', '0', '--key', key, '--cert', cert, '--google-client-id', 'test-client-id'], { stdio: ['ignore', 'pipe', 'pipe'] });
  const exited = once(child, 'exit');
  let stderr = ''; child.stderr.on('data', chunk => stderr += chunk.toString());
  try {
    const [chunk] = await Promise.race([once(child.stdout, 'data'), exited.then(() => { throw Error(`server exited: ${stderr}`); })]);
    const base = String(chunk).trim();
    await assert.rejects(request('GET', `${base}/v1/me/game`), { code: 'DEPTH_ZERO_SELF_SIGNED_CERT' });
    const reply = await request('GET', `${base}/v1/me/game`, { ca: tls.cert });
    assert.equal(reply.status, 401); assert.deepEqual(reply.body, { error: 'invalidCredential' });
    assert.equal(reply.headers['cache-control'], 'no-store');
  } finally { child.kill('SIGTERM'); await exited.catch(() => {}); rmSync(dir, { recursive: true, force: true }); }

  const missing = spawnSync(process.execPath, ['--import', 'tsx', 'src/cli.ts', 'serve', '--db', db, '--host', '127.0.0.1', '--port', '0', '--key', key, '--cert', cert], { encoding: 'utf8' });
  assert.notEqual(missing.status, 0);
  assert.match(missing.stderr, /Missing --google-client-id/);
});
