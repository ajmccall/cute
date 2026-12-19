import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { randomUUID } from 'node:crypto';
import { createServer } from '../src/server.js';
import { createTestGoogle } from '../test-support/google.js';
import { playableGame, auth } from '../test-support/players.js';

async function setup() {
  const dir = mkdtempSync(join(tmpdir(), 'ending-')), db = join(dir, 'db'), google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  const game = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
  return { dir, app, google, game };
}

test('checkmate finishes with the same final board and winner for both seats', async () => {
  const { dir, app, game } = await setup();
  const send = (seat: 'white' | 'black', revision: number, from: string, to: string) => app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(game[seat].token), payload: { actionId: randomUUID(), gameId: game.game.id, expectedRevision: revision, kind: 'move', from, to } });
  try {
    let revision = game.revision;
    for (const [i, seat, from, to] of [[0, 'white', 'f2', 'f3'], [1, 'black', 'e7', 'e5'], [2, 'white', 'g2', 'g4'], [3, 'black', 'd8', 'h4']] as const) {
      const reply = await send(seat, revision, from, to);
      assert.equal(reply.statusCode, 200, reply.body); revision = reply.json().game.revision;
    }
    for (const seat of ['white', 'black'] as const) {
      const r = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(game[seat].token) });
      assert.equal(r.json().game.state, 'betweenGames'); assert.deepEqual(r.json().game.result, { winner: 'black', reason: 'checkmate', awardHalfPoints: { white: 0, black: 2 } }); assert.equal(r.json().game.inCheck, true); assert.deepEqual(r.json().game.legalMoves, []);
      assert.deepEqual(r.json().game.match.scoreHalfPoints, { white: 0, black: 2 });
    }
    assert.equal((await send('white', revision, 'e2', 'e4')).statusCode, 422);
  } finally { await app.close(); rmSync(dir, { recursive: true, force: true }); }
});

test('a stalemate draws and awards half a point to each seat', async () => {
  const { dir, app, game } = await setup();
  const moves = ['e2e3', 'a7a5', 'd1h5', 'a8a6', 'h5a5', 'h7h5', 'h2h4', 'a6h6', 'a5c7', 'f7f6', 'c7d7', 'e8f7', 'd7b7', 'd8d3', 'b7b8', 'd3h7', 'b8c8', 'f7g6', 'c8e6'];
  try {
    let revision = game.revision, state: any;
    for (const [i, m] of moves.entries()) {
      const seat = i % 2 ? 'black' : 'white';
      const r = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(game[seat].token), payload: { actionId: randomUUID(), gameId: game.game.id, expectedRevision: revision, kind: 'move', from: m.slice(0, 2), to: m.slice(2) } });
      assert.equal(r.statusCode, 200, `move ${i}: ${r.body}`); state = r.json().game; revision = state.revision;
    }
    assert.equal(state.state, 'betweenGames'); assert.equal(state.inCheck, false); assert.deepEqual(state.result, { winner: null, reason: 'stalemate', awardHalfPoints: { white: 1, black: 1 } });
    assert.deepEqual(state.match.scoreHalfPoints, { white: 1, black: 1 });
  } finally { await app.close(); rmSync(dir, { recursive: true, force: true }); }
});

test('insufficient mating material ends in a draw without using move-count draws', async () => {
  const { dir, app, game } = await setup();
  const moves = 'f2f4 h7h6 b1c3 e7e5 f4e5 f8c5 d2d4 c5d4 d1d4 f7f6 d4a7 b8c6 c1h6 c6a7 e5f6 g8f6 h6g7 h8h2 g7f6 d7d5 c3d5 d8f6 d5f6 e8e7 h1h2 e7f8 g2g3 f8g7 e2e4 g7f6 g3g4 c8g4 f1g2 a8f8 a1d1 g4d1 e1d1 f8a8 h2h5 a7b5 h5b5 a8a2 b5b7 a2b2 b7c7 b2c2 d1c2 f6e5 c2b2 e5e6 c7c5 e6f6 b2c1 f6g7 c5d5 g7h6 c1b1 h6g6 b1b2 g6f6 d5a5 f6e7 b2c1 e7e6 e4e5 e6f5 g2a8 f5f4 a5a4 f4e5 a4a6 e5d4 a8d5 d4d5 a6e6 d5e6'.split(' ');
  try {
    let state: any, revision = game.revision;
    for (const [i, m] of moves.entries()) {
      const seat = i % 2 ? 'black' : 'white';
      let r = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(game[seat].token), payload: { actionId: randomUUID(), gameId: game.game.id, expectedRevision: revision, kind: 'move', from: m.slice(0, 2), to: m.slice(2) } });
      assert.equal(r.statusCode, 200, `move ${i}: ${r.body}`); state = r.json().game; revision = state.revision;
      while (state.state === 'awaitingAutomatic') {
        const decisionId = state.pendingAutomatic.decisionId;
        for (const answering of ['white', 'black'] as const) {
          const a = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(game[answering].token), payload: { actionId: randomUUID(), gameId: game.game.id, expectedRevision: state.revision, kind: 'answerAutomatic', decisionId, answer: 'continue' } });
          assert.equal(a.statusCode, 200, a.body); state = a.json().game; revision = state.revision;
        }
      }
    }
    assert.equal(state.state, 'betweenGames'); assert.equal(state.result.reason, 'insufficientMaterial'); assert.equal(state.result.winner, null);
    assert.deepEqual(state.result.awardHalfPoints, { white: state.stake, black: state.stake });
    assert.deepEqual(state.match.scoreHalfPoints, { white: 4, black: 4 });
  } finally { await app.close(); rmSync(dir, { recursive: true, force: true }); }
});
