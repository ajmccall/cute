import { runInDurableObject } from 'cloudflare:test';
import { env, exports } from 'cloudflare:workers';
import { afterEach, test, vi } from 'vitest';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { GOOGLE_JWKS_URL } from '../src/google.js';
import { OnlineGame } from '../src/worker.js';
import { createTestGoogle, type TestGoogle } from '../test-support/google.js';

// The entry that is deployed, with the Google keys it fetches for itself.
afterEach(() => { vi.unstubAllGlobals(); });
function googleServes(google: TestGoogle) {
  vi.stubGlobal('fetch', async (url: string) => {
    assert.equal(url, GOOGLE_JWKS_URL);
    return Response.json({ keys: google.current.map(key => key.jwk) });
  });
}

test('the deployed entry checks sign-in with Google\u2019s own keys and gives 10-minute Clocks, whatever test settings it is given', async () => {
  const google = createTestGoogle(), other = createTestGoogle();
  googleServes(google);
  await runInDurableObject(env.SERVICE.getByName(randomUUID()), async (_instance, state) => {
    const settings = { ...env, TEST_GOOGLE_KEY: JSON.stringify(other.current[0].jwk), CLOCK_SECONDS: '20' };
    const entry = new OnlineGame(state, settings);
    const send = async (method: string, path: string, body: object, token = '') => {
      const reply = await entry.fetch(new Request(`https://cute.test/v1/${path}`, { method, body: JSON.stringify(body), headers: { 'content-type': 'application/json', authorization: `Bearer ${token}` } }));
      return { status: reply.status, body: await reply.json<any>() };
    };
    const refused = await send('POST', 'sessions', { nonce: 'n', idToken: other.sign('n', { sub: 'other' }) });
    assert.deepEqual(refused, { status: 401, body: { error: 'invalidCredential' } });
    let game;
    for (const name of ['Ada', 'Grace']) {
      const signedIn = await send('POST', 'sessions', { nonce: name, idToken: google.sign(name, { sub: name }) });
      assert.equal(signedIn.status, 200);
      const token = signedIn.body.playerToken;
      await send('PUT', 'me/name', { name }, token);
      game = (await send('POST', 'me/joins', { joinId: randomUUID(), target: 15 }, token)).body.game;
    }
    assert.equal(game.state, 'playing');
    assert.deepEqual(game.clocks, { remainingMs: { white: 600_000, black: 600_000 }, running: null });
  });
});

test('the deployed entry sends every request to the one Durable Object', async () => {
  const google = createTestGoogle();
  googleServes(google);
  const nonce = randomUUID();
  const signedIn = await exports.default.fetch('https://cute.test/v1/sessions', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ nonce, idToken: google.sign(nonce, { sub: 'one' }) }) });
  assert.equal(signedIn.status, 200);
  const { playerToken } = await signedIn.json<{ playerToken: string }>();
  const named = await exports.default.fetch('https://cute.test/v1/me/name', { method: 'PUT', headers: { 'content-type': 'application/json', authorization: `Bearer ${playerToken}` }, body: JSON.stringify({ name: 'Ada' }) });
  assert.deepEqual(await named.json(), { player: { name: 'Ada' }, game: null });
});

test('the deployed entry refuses to run without a Google client ID', async () => {
  await runInDurableObject(env.SERVICE.getByName(randomUUID()), (_instance, state) => {
    assert.throws(() => new OnlineGame(state, { ...env, GOOGLE_CLIENT_ID: undefined as never }), /Google web OAuth client ID/);
  });
});
