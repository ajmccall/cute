import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { randomUUID } from 'node:crypto';
import { createServer } from '../src/server.js';
import { createTestGoogle } from '../test-support/google.js';
import { auth, playableGame } from '../test-support/players.js';

function isolated() {
  const dir = mkdtempSync(join(tmpdir(), 'cute-actions-'));
  return { dir, db: join(dir, 'db'), cleanup: () => rmSync(dir, { recursive: true, force: true }) };
}

test('moves, rejected conflicts and lost-reply retry survive restart', async () => {
  const { db, cleanup } = isolated();
  const google = createTestGoogle();
  let app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const { white, black, revision, game } = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
    const send = (token: string, body: object) => app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(token), payload: body });
    const whiteMove = { actionId: randomUUID(), gameId: game.id, expectedRevision: revision, kind: 'move', from: 'e2', to: 'e4' };
    assert.equal((await send(black.token, whiteMove)).statusCode, 422);
    const committed = await send(white.token, whiteMove);
    assert.equal(committed.statusCode, 200, committed.body);
    assert.equal(committed.json().acceptedRevision, revision + 1);
    assert.equal(committed.json().seat, 'white');
    assert.equal(committed.json().game.seat, 'white');
    const stale = { actionId: randomUUID(), gameId: game.id, expectedRevision: revision, kind: 'move', from: 'e7', to: 'e5' };
    assert.deepEqual((await send(black.token, stale)).json(), { error: 'staleRevision' });
    const blackMove = { ...stale, actionId: randomUUID(), gameId: game.id, expectedRevision: revision + 1 };
    assert.equal((await send(black.token, blackMove)).statusCode, 200);
    await app.close();
    app = createServer(db, Date.now, undefined, google.verifier);
    const retry = await send(white.token, whiteMove);
    assert.equal(retry.statusCode, 200);
    assert.equal(retry.json().acceptedRevision, revision + 1);
    assert.equal(retry.json().game.revision, revision + 2);
    const changed = await send(white.token, { ...whiteMove, to: 'e3' });
    assert.equal(changed.statusCode, 409);
    assert.equal(changed.json().error, 'actionIdReused');
    const read = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(black.token) });
    assert.equal(read.json().game.fen, 'rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2');
  } finally { await app.close(); cleanup(); }
});

test('conflicting actions at one revision commit at most one move', async () => {
  const { db, cleanup } = isolated();
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const { white, black, revision, game } = await playableGame(app, google);
    const send = (to: string) => app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(white.token), payload: { actionId: randomUUID(), gameId: game.id, expectedRevision: revision, kind: 'move', from: 'e2', to } });
    const responses = await Promise.all([send('e3'), send('e4')]);
    assert.deepEqual(responses.map(r => r.statusCode).sort(), [200, 409]);
    const rejected = responses.find(r => r.statusCode === 409)!;
    assert.equal(rejected.json().error, 'staleRevision');
    const read = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(black.token) });
    assert.equal(read.json().game.revision, revision + 1);
  } finally { await app.close(); cleanup(); }
});

test('action receipts are keyed by Player and never cross Player or game boundaries', async () => {
  const { db, cleanup } = isolated();
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const first = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
    // A second independent pair.
    const { namedPlayer } = await import('../test-support/players.js');
    const { join } = await import('../test-support/players.js');
    const c = await namedPlayer(app, google, 'Cara', { sub: 'receipt-c' });
    const d = await namedPlayer(app, google, 'Dana', { sub: 'receipt-d' });
    const cJoin = await join(app, c.token);
    const dJoin = await join(app, d.token);
    assert.equal(cJoin.body.game.id, dJoin.body.game.id);
    const sharedActionId = randomUUID();
    const firstMove = { actionId: sharedActionId, gameId: first.game.id, expectedRevision: first.revision, kind: 'move', from: 'e2', to: 'e4' };
    const firstReply = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(first.white.token), payload: firstMove });
    assert.equal(firstReply.statusCode, 200, firstReply.body);
    const otherRevision = dJoin.body.game.revision;
    const otherWhite = cJoin.body.seat === 'white' ? c.token : d.token;
    const secondReply = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(otherWhite), payload: { actionId: sharedActionId, gameId: dJoin.body.game.id, expectedRevision: otherRevision, kind: 'move', from: 'e2', to: 'e4' } });
    assert.equal(secondReply.statusCode, 200, secondReply.body);
    assert.notEqual(secondReply.json().game.id, firstReply.json().game.id);
    assert.equal(secondReply.json().game.id, cJoin.body.game.id);
    // A Player cannot retrieve another Player's receipt or game state.
    const outsider = await (await import('../test-support/players.js')).namedPlayer(app, google, 'Eve', { sub: 'receipt-e' });
    const outsiderReply = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(outsider.token), payload: firstMove });
    assert.equal(outsiderReply.statusCode, 422);
    assert.equal(outsiderReply.json().error, 'actionNotAllowed');
  } finally { await app.close(); cleanup(); }
});

test('a removed game rejects action retries and fresh actions with 410 instead of applying to a newer game', async () => {
  const { db, cleanup } = isolated();
  const google = createTestGoogle();
  const { spawnSync } = await import('node:child_process');
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const { white, black, revision, game } = await playableGame(app, google);
    const move = { actionId: randomUUID(), gameId: game.id, expectedRevision: revision, kind: 'move', from: 'e2', to: 'e4' };
    const accepted = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(white.token), payload: move });
    assert.equal(accepted.statusCode, 200, accepted.body);
    const p = spawnSync(process.execPath, ['--import', 'tsx', 'src/cli.ts', 'reset', '--db', db, '--match', game.match.id], { encoding: 'utf8' });
    assert.equal(p.status, 0, p.stderr);
    const retry = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(white.token), payload: move });
    assert.equal(retry.statusCode, 410);
    assert.deepEqual(retry.json(), { error: 'gameRemoved' });
    const changedRetry = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(white.token), payload: { ...move, to: 'e3' } });
    assert.equal(changedRetry.statusCode, 410);
    assert.deepEqual(changedRetry.json(), { error: 'gameRemoved' });
    const fresh = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(black.token), payload: { actionId: randomUUID(), gameId: game.id, expectedRevision: revision + 1, kind: 'move', from: 'e7', to: 'e5' } });
    assert.equal(fresh.statusCode, 410);
    assert.deepEqual(fresh.json(), { error: 'gameRemoved' });
  } finally { await app.close(); cleanup(); }
});
