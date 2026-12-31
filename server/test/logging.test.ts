import { afterEach, test, vi } from 'vitest';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { inspect } from 'node:util';
import { createGoogleVerifier } from '../src/google.js';
import { createTestGoogle } from '../test-support/google.js';
import { auth, playableGame } from '../test-support/players.js';
import { createServer, createStore } from '../test-support/service.js';

afterEach(() => { vi.restoreAllMocks(); });
function logged() {
  const lines: string[] = [];
  for (const level of ['debug', 'log', 'info', 'warn', 'error'] as const) {
    vi.spyOn(console, level).mockImplementation((...values) => { lines.push(`${level}: ${values.map(value => inspect(value)).join(' ')}`); });
  }
  return lines;
}

test('an uncaught error is logged, without the request\u2019s body', async () => {
  const lines = logged(), google = createTestGoogle();
  const app = createServer(createStore(), Date.now, createGoogleVerifier({ audience: google.audience, fetchKeys: async () => { throw new Error('Google unreachable'); } }));
  const nonce = randomUUID(), idToken = google.sign(nonce, { given_name: 'Ada' });
  const reply = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken, nonce } });
  assert.equal(reply.statusCode, 500);
  assert.deepEqual(reply.json(), { error: 'internalError' });
  assert.equal(lines.length, 1);
  assert.match(lines[0], /^error: Error: Google unreachable/);
  for (const secret of [idToken, nonce, 'Ada']) assert.ok(!lines[0].includes(secret));
});

test('nothing is logged for any request that is answered, accepted or refused', async () => {
  const lines = logged(), google = createTestGoogle();
  const app = createServer(createStore(), Date.now, google.verifier);
  const { white, black, game } = await playableGame(app, google);
  const act = (payload: object | string, headers: Record<string, string>) => app.inject({ method: 'POST', url: '/v1/me/game/actions', headers, payload });
  const move = { actionId: randomUUID(), gameId: game.id, expectedRevision: game.revision, kind: 'move', from: 'e2', to: 'e4' };
  assert.equal((await act(move, auth(white.token))).statusCode, 200);
  assert.equal((await act({ ...move, actionId: randomUUID() }, auth(black.token))).statusCode, 409);
  assert.equal((await act('{"name":"Ada', { ...auth(white.token), 'content-type': 'application/json' })).statusCode, 400);
  assert.equal((await act(move, auth('A'.repeat(43)))).statusCode, 401);
  assert.equal((await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken: 'not.a.token', nonce: 'n' } })).statusCode, 401);
  assert.deepEqual(lines, []);
});
