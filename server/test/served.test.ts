import { test } from 'vitest';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { mkdtempSync, rmSync } from 'node:fs';
import { networkInterfaces, tmpdir } from 'node:os';
import { join } from 'node:path';
import { createTestGoogle } from '../test-support/google.js';
import { certificate, request } from '../test-support/https.js';
import { startInstance, type InstanceOptions } from '../test-support/instance.js';

// The one test of a served instance: what only serving it over HTTPS can show. The rest is tested in Workers' runtime.
test('a local instance serves both Players and the operator over verified HTTPS, and keeps a match across a restart', { timeout: 60_000 }, async () => {
  const dir = mkdtempSync(join(tmpdir(), 'cute-served-'));
  const { key, cert, tls: { cert: ca } } = certificate(dir), google = createTestGoogle();
  const options: InstanceOptions = { data: dir, key, cert, googleKey: google.current[0].jwk, adminPassword: 'smoke' };
  let instance = await startInstance({ ...options, clockSeconds: 20 });
  try {
    const { url } = instance;
    await assert.rejects(request('GET', `${url}/v1/me/game`), { code: 'DEPTH_ZERO_SELF_SIGNED_CERT' });
    // Only this machine is answered: the same port also serves Wrangler's Local Explorer.
    const lan = Object.values(networkInterfaces()).flat().find(ip => ip?.family === 'IPv4' && !ip.internal);
    if (lan) await assert.rejects(request('GET', `https://${lan.address}:${new URL(url).port}/v1/me/game`, { ca }), { code: 'ECONNREFUSED' });

    const send = async (method: string, path: string, token?: string, body?: object) => {
      const reply = await request(method, `${url}/v1/${path}`, { ca, token, body });
      assert.equal(reply.status, 200, reply.text);
      return reply.body;
    };
    const player = async (name: string) => {
      const nonce = randomUUID();
      const { playerToken } = await send('POST', 'sessions', undefined, { nonce, idToken: google.sign(nonce, { sub: name }) });
      await send('PUT', 'me/name', playerToken, { name });
      return playerToken as string;
    };
    const ada = await player('Ada'), grace = await player('Grace');
    await send('POST', 'me/joins', ada, { joinId: randomUUID(), target: 15 });
    const { game } = await send('POST', 'me/joins', grace, { joinId: randomUUID(), target: 15 });
    assert.deepEqual(game.clocks, { remainingMs: { white: 20_000, black: 20_000 }, running: null });

    for (const [path, shown] of [['/admin', /<title>Admin<\/title>/], ['/admin/dashboard.js', /Refresh failed/], ['/admin/api/players', /Grace/]] as const) {
      const denied = await request('GET', url + path, { ca });
      assert.equal(denied.status, 401);
      assert.deepEqual(denied.body, { error: 'invalidCredential' });
      const reply = await request('GET', url + path, { ca, authorization: `Basic ${btoa('operator:smoke')}` });
      assert.equal(reply.status, 200);
      assert.match(reply.text, shown);
    }
    for (const path of ['/', '/index.html', '/dashboard.js', '/dashboard.css']) assert.equal((await request('GET', url + path, { ca })).status, 404);

    // The same address and data is a restart. This one is given no Clock length, so its new games get 10 minutes.
    await instance.stop();
    instance = await startInstance({ ...options, port: Number(new URL(url).port) });
    assert.equal(instance.url, url);
    assert.deepEqual((await send('GET', 'me/game', grace)).game, game);
    const over = (await send('POST', 'me/game/actions', grace, { actionId: randomUUID(), gameId: game.id, expectedRevision: game.revision, kind: 'leaveMatch' })).game;
    assert.equal(over.state, 'matchOver');
    const next = await send('POST', 'me/joins', grace, { joinId: randomUUID(), target: 1 });
    assert.deepEqual(next.game.clocks.remainingMs, { white: 600_000, black: 600_000 });
  } finally {
    await instance.stop();
    rmSync(dir, { recursive: true, force: true });
  }
});
