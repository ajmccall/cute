import { test } from 'vitest';
import assert from 'node:assert/strict';
import { createHash, randomUUID } from 'node:crypto';
import { createServer, createStore } from '../test-support/service.js';
import { createTestGoogle } from '../test-support/google.js';
import { namedPlayer, signIn } from '../test-support/players.js';

test('superseded credential routes are gone', async () => {
  const app = createServer(createStore());
  const id = randomUUID();
  for (const [method, url, payload] of [
    ['POST', '/v1/game-joins', { invite: 'x' }],
    ['GET', `/v1/games/${id}`, undefined],
    ['POST', `/v1/games/${id}/actions`, { actionId: randomUUID(), expectedRevision: 0, kind: 'resign' }],
    ['POST', '/v1/matchmaking/joins', { joinId: randomUUID(), credential: 'x' }],
    ['POST', `/v1/games/${id}/associate`, { installation: 'x' }],
    ['POST', `/v1/games/${id}/cancel-waiting`, { cancelId: randomUUID() }],
  ] as const) {
    const reply = await app.inject({ method, url, ...(payload ? { payload } : {}) } as any);
    assert.equal(reply.statusCode, 404, `${method} ${url}`);
  }
});

test('the active Player credential is stored only as a digest while an accepted-exchange receipt retains the exact reply for idempotent retry', async () => {
  const db = createStore(), google = createTestGoogle();
  const app = createServer(db, Date.now, google.verifier);
  const nonce = randomUUID();
  const idToken = google.sign(nonce, { sub: 'digest-subject', given_name: 'Ada' });
  const reply = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken, nonce } });
  assert.equal(reply.statusCode, 200);
  const token = reply.json().playerToken;
  const [player] = await db.query<{ tokenHash: string }>('SELECT tokenHash FROM players WHERE subject=?', 'digest-subject');
  const expected = createHash('sha256').update(Buffer.from(token, 'base64url')).digest('hex');
  assert.equal(player.tokenHash, expected);
  assert.notEqual(player.tokenHash, token);
  const [receipt] = await db.query<{ nonce: string; subject: string; idTokenHash: string; response: string }>('SELECT nonce, subject, idTokenHash, response FROM exchanges WHERE nonce=?', nonce);
  assert.equal(receipt.subject, 'digest-subject');
  assert.equal(receipt.idTokenHash, createHash('sha256').update(idToken).digest('hex'));
  assert.equal(JSON.parse(receipt.response).playerToken, token);
  // Receipts are retained after supersession; exact retry still returns the original reply and the old token stays invalid.
  const newer = await signIn(app, google, { sub: 'digest-subject' });
  assert.notEqual(newer.token, token);
  const replay = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken, nonce } });
  assert.equal(replay.statusCode, 200);
  assert.equal(replay.json().playerToken, token);
  const denied = await app.inject({ method: 'GET', url: '/v1/me/game', headers: { authorization: `Bearer ${token}` } });
  assert.equal(denied.statusCode, 401);
});
