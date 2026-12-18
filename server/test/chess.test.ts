import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { randomUUID } from 'node:crypto';
import { createServer } from '../src/server.js';
import { createTestGoogle } from '../test-support/google.js';
import { playableGame, auth } from '../test-support/players.js';

async function play(moves: string[], check: (app: ReturnType<typeof createServer>, s: { white: string; black: string; id: string; revision: number }) => Promise<void>) {
  const dir = mkdtempSync(join(tmpdir(), 'chess-')), db = join(dir, 'db'), google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const game = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
    let revision = game.revision;
    for (const [i, m] of moves.entries()) {
      const seat = i % 2 ? 'black' : 'white';
      const r = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(seat === 'white' ? game.white.token : game.black.token), payload: { actionId: randomUUID(), gameId: game.game.id, expectedRevision: revision, kind: 'move', from: m.slice(0, 2), to: m.slice(2) } });
      assert.equal(r.statusCode, 200, `move ${m}: ${r.body}`);
      revision = r.json().game.revision;
    }
    await check(app, { white: game.white.token, black: game.black.token, id: game.game.id, revision });
  } finally { await app.close(); rmSync(dir, { recursive: true, force: true }); }
}

test('en passant appears as a legal move and captures the pawn', async () => {
  await play(['e2e4', 'a7a6', 'e4e5', 'd7d5'], async (app, s) => {
    const headers = auth(s.white), url = '/v1/me/game';
    const before = await app.inject({ method: 'GET', url, headers }); assert.ok(before.json().game.legalMoves.some((m: any) => m.from === 'e5' && m.to === 'd6'));
    const r = await app.inject({ method: 'POST', url: url + '/actions', headers, payload: { actionId: randomUUID(), gameId: s.id, expectedRevision: s.revision, kind: 'move', from: 'e5', to: 'd6' } });
    assert.equal(r.statusCode, 200); assert.deepEqual(r.json().game.captures.white, ['pawn']); assert.equal(r.json().game.fen, 'rnbqkbnr/1pp1pppp/p2P4/8/8/8/PPPP1PPP/RNBQKBNR b KQkq - 0 3');
  });
});

test('promotion requires a choice and records the captured rook', async () => {
  await play(['a2a4', 'h7h5', 'a4a5', 'h5h4', 'a5a6', 'h4h3', 'a6b7', 'h3g2'], async (app, s) => {
    const headers = auth(s.white), url = '/v1/me/game', action = { actionId: randomUUID(), gameId: s.id, expectedRevision: s.revision, kind: 'move', from: 'b7', to: 'a8' };
    const before = (await app.inject({ method: 'GET', url, headers })).json().game; assert.deepEqual(before.legalMoves.filter((m: any) => m.from === 'b7' && m.to === 'a8').map((m: any) => m.promotion).sort(), ['bishop', 'knight', 'queen', 'rook']);
    assert.equal((await app.inject({ method: 'POST', url: url + '/actions', headers, payload: action })).statusCode, 422);
    const r = await app.inject({ method: 'POST', url: url + '/actions', headers, payload: { ...action, promotion: 'knight' } }); assert.equal(r.statusCode, 200, r.body); assert.equal(r.json().game.fen.split(' ')[0][0], 'N'); assert.deepEqual(r.json().game.captures.white, ['pawn', 'rook']);
    let revision = r.json().game.revision, game: any;
    const next = ['b8c6', 'a8b6', 'g7g6', 'b6c8', 'd8c8'];
    for (const [i, m] of next.entries()) {
      const seat = i % 2 ? 'white' : 'black';
      const response = await app.inject({ method: 'POST', url: url + '/actions', headers: auth(s[seat]), payload: { actionId: randomUUID(), gameId: s.id, expectedRevision: revision, kind: 'move', from: m.slice(0, 2), to: m.slice(2) } });
      assert.equal(response.statusCode, 200, response.body); game = response.json().game; revision = game.revision;
    }
    assert.deepEqual(game.captures.black, ['pawn', 'knight']);
  });
});

test('repeated positions do not end Cute online play', async () => {
  await play(['g1f3', 'g8f6', 'f3g1', 'f6g8', 'g1f3', 'g8f6', 'f3g1', 'f6g8'], async (app, s) => {
    const r = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(s.white) }); assert.equal(r.json().game.state, 'playing'); assert.equal(r.json().game.result, null);
  });
});

test('legal castling moves king and rook together', async () => {
  await play(['e2e4', 'e7e5', 'g1f3', 'b8c6', 'f1c4', 'g8f6'], async (app, s) => {
    const headers = auth(s.white), url = '/v1/me/game'; const before = await app.inject({ method: 'GET', url, headers }); assert.ok(before.json().game.legalMoves.some((m: any) => m.from === 'e1' && m.to === 'g1'));
    const result = await app.inject({ method: 'POST', url: url + '/actions', headers, payload: { actionId: randomUUID(), gameId: s.id, expectedRevision: s.revision, kind: 'move', from: 'e1', to: 'g1' } }); assert.equal(result.statusCode, 200, result.body); assert.ok(result.json().game.fen.split(' ')[0].endsWith('RNBQ1RK1'));
  });
});

test('promotion without capture leaves the captures unchanged', async () => {
  await play(['a2a4', 'h7h5', 'a4a5', 'h5h4', 'a5a6', 'b8c6', 'a6b7', 'h4h3'], async (app, s) => {
    const headers = auth(s.white), url = '/v1/me/game';
    const r = await app.inject({ method: 'POST', url: url + '/actions', headers, payload: { actionId: randomUUID(), gameId: s.id, expectedRevision: s.revision, kind: 'move', from: 'b7', to: 'b8', promotion: 'queen' } });
    assert.equal(r.statusCode, 200, r.body); assert.deepEqual(r.json().game.captures.white, ['pawn']); assert.equal(r.json().game.fen.split(' ')[0][1], 'Q');
  });
});
