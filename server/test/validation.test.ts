import { test } from 'node:test';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { createServer } from '../src/server.js';
import { createTestGoogle } from '../test-support/google.js';
import { namedPlayer, auth } from '../test-support/players.js';

test('malformed JSON, unsupported fields and bad identifiers return stable invalidRequest without storage detail', async () => {
  const google = createTestGoogle();
  const app = createServer(':memory:', Date.now, undefined, google.verifier);
  try {
    const malformed = await app.inject({ method: 'POST', url: '/v1/sessions', headers: { 'content-type': 'application/json' }, payload: '{' });
    assert.equal(malformed.statusCode, 400); assert.deepEqual(malformed.json(), { error: 'invalidRequest' });
    const extra = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken: 'x', nonce: 'y', extra: true } });
    assert.equal(extra.statusCode, 400); assert.deepEqual(extra.json(), { error: 'invalidRequest' });
    const unsupported = await app.inject({ method: 'POST', url: '/v1/sessions', headers: { 'content-type': 'text/plain' }, payload: 'x' });
    assert.equal(unsupported.statusCode, 400); assert.deepEqual(unsupported.json(), { error: 'invalidRequest' });
    const player = await namedPlayer(app, google, 'Ada');
    const cases = [
      app.inject({ method: 'PUT', url: '/v1/me/name', headers: auth(player.token), payload: {} }),
      app.inject({ method: 'PUT', url: '/v1/me/name', headers: auth(player.token), payload: { name: 'Ada', extra: true } }),
      app.inject({ method: 'POST', url: '/v1/me/joins', headers: auth(player.token), payload: { joinId: 'not-a-uuid', target: 15 } }),
      app.inject({ method: 'POST', url: '/v1/me/joins', headers: auth(player.token), payload: { joinId: randomUUID(), target: 15, extra: true } }),
      app.inject({ method: 'POST', url: '/v1/me/joins', headers: auth(player.token), payload: { joinId: randomUUID() } }),
      app.inject({ method: 'POST', url: '/v1/me/joins', headers: auth(player.token), payload: { joinId: randomUUID(), target: 5 } }),
      app.inject({ method: 'POST', url: '/v1/me/joins', headers: auth(player.token), payload: { joinId: randomUUID(), target: '15' } }),
      app.inject({ method: 'POST', url: '/v1/me/joins', headers: auth(player.token), payload: { joinId: randomUUID(), target: null } }),
      app.inject({ method: 'POST', url: '/v1/me/cancel-waiting', headers: auth(player.token), payload: { cancelId: 'not-a-uuid' } }),
      app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(player.token), payload: { actionId: randomUUID(), expectedRevision: 0, kind: 'resign', gameId: randomUUID(), extra: true } }),
      app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(player.token), payload: { actionId: randomUUID(), gameId: 'not-a-uuid', expectedRevision: 0, kind: 'nextGame' } }),
      app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(player.token), payload: { actionId: randomUUID(), expectedRevision: 0, kind: 'leaveMatch' } }),
      app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(player.token), payload: { actionId: randomUUID(), gameId: randomUUID(), expectedRevision: 0, kind: 'offerDraw', extra: true } }),
      app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(player.token), payload: { actionId: randomUUID(), gameId: randomUUID(), expectedRevision: 0, kind: 'queueMove', from: 'e2', to: 'e4' } }),
      app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(player.token), payload: { actionId: randomUUID(), gameId: randomUUID(), expectedRevision: 0, kind: 'move', from: 'e2', to: 'e4', promotion: 'king' } }),
      app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(player.token), payload: { actionId: randomUUID(), gameId: randomUUID(), expectedRevision: 0, kind: 'acceptDraw' } }),
      app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(player.token), payload: { actionId: randomUUID(), gameId: randomUUID(), expectedRevision: 0, kind: 'declineDraw', offerId: 'not-a-uuid' } }),
      app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(player.token), payload: { actionId: 'not-a-uuid', gameId: randomUUID(), expectedRevision: 0, kind: 'resign' } }),
    ];
    for (const reply of await Promise.all(cases)) {
      assert.equal(reply.statusCode, 400);
      assert.deepEqual(reply.json(), { error: 'invalidRequest' });
    }
  } finally { await app.close(); }
});
