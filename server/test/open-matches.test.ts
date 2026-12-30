import { test } from 'vitest';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { openMatchesPath, service } from '../test-support/operator.js';
import { removeMatch } from '../test-support/service.js';

test('a failed Open matches read returns only an internal error, not an empty list', async () => {
  const s = service(() => { throw new Error('clock unavailable'); });
  const failed = await s.readOpenMatches();
  assert.equal(failed.statusCode, 500);
  assert.equal(failed.headers['cache-control'], 'no-store');
  assert.deepEqual(failed.json(), { error: 'internalError' });
});

test('both waiting Seat assignments show one vacancy until cancellation', async () => {
  const s = service();
  const token = await s.signIn('Ada');
  const seats = new Set<string>();
  for (let i = 0; i < 100 && seats.size < 2; i++) {
    const { game, seat } = await s.join(token);
    seats.add(seat);
    const ada = { name: 'Ada', points: 0 };
    assert.deepEqual(await s.openMatches(), [{
      matchId: game.match.id, gameId: game.id, createdAt: '2026-01-02T03:04:05.000Z',
      white: seat === 'white' ? ada : null, black: seat === 'black' ? ada : null,
      stake: 1, status: 'waiting',
    }]);
    await s.play('me/cancel-waiting', token, { cancelId: randomUUID() });
    assert.deepEqual(await s.openMatches(), []);
  }
  assert.equal(seats.size, 2);
});

test('newest matches come first; an open draw offer shows whose move it is', async () => {
  const s = service();
  const { white, black, game } = await s.pair();
  const first = {
    matchId: game.match.id, gameId: game.id, createdAt: '2026-01-02T03:04:05.000Z',
    white: { name: game.names.white, points: 0 }, black: { name: game.names.black, points: 0 },
    stake: 1, status: 'whiteToMove',
  };
  assert.deepEqual(await s.openMatches(), [first]);
  s.advance(1000);
  const { game: next, seat } = await s.join(await s.signIn('Lin'));
  const lin = { name: 'Lin', points: 0 };
  const waiting = {
    matchId: next.match.id, gameId: next.id, createdAt: '2026-01-02T03:04:06.000Z',
    white: seat === 'white' ? lin : null, black: seat === 'black' ? lin : null,
    stake: 1, status: 'waiting',
  };
  const doubled = await s.act(white, game, 'offerDouble');
  assert.deepEqual(await s.openMatches(), [waiting, { ...first, status: 'awaitingDouble' }]);
  const taken = await s.act(black, doubled, 'take');
  const draw = await s.act(white, taken, 'offerDraw');
  assert.deepEqual(await s.openMatches(), [waiting, { ...first, stake: 2 }]);
  const moved = await s.act(white, draw, 'move', { from: 'e2', to: 'e4' });
  assert.ok(moved.pendingDraw);
  assert.deepEqual(await s.openMatches(), [waiting, { ...first, stake: 2, status: 'blackToMove' }]);
});

test('reads observe the original waiting deadline without cleanup or timing out paired matches', async () => {
  const s = service();
  const { game } = await s.pair();
  const lin = await s.signIn('Lin');
  const waiting = await s.join(lin);
  const both = await s.openMatches();
  assert.deepEqual(both.map((m: { matchId: string }) => m.matchId), [waiting.game.match.id, game.match.id]);
  s.advance(86_400_000 - 1);
  assert.deepEqual(await s.openMatches(), both);
  s.advance(1);
  assert.deepEqual(await s.openMatches(), [both[1]]);
  // No Player operation has triggered cleanup: reversing the test clock must still find the record.
  s.advance(-1);
  assert.deepEqual(await s.openMatches(), both);
  s.advance(86_400_000);
  assert.deepEqual(await s.play('me/game', lin, undefined, 'GET', 410), { error: 'gameExpired' });
  assert.deepEqual(await s.openMatches(), [both[1]]);
});

test('concession without a Game result, reaching the Target and operator reset each remove the match', async () => {
  const s = service();
  const { white, black, game } = await s.pair();
  const conceded = await s.act(white, game, 'leaveMatch');
  assert.equal(conceded.result, null);
  assert.deepEqual(await s.openMatches(), []);

  const { seat } = await s.join(white);
  let current = (await s.join(black)).game;
  const [first, second] = seat === 'white' ? [white, black] : [black, white];
  for (const [offerer, responder, move] of [
    [first, second, 'e2e4'], [second, first, 'e7e5'], [first, second, 'd2d4'], [second, first, 'd7d5'],
  ]) {
    current = await s.act(offerer, current, 'offerDouble');
    current = await s.act(responder, current, 'take');
    current = await s.act(offerer, current, 'move', { from: move.slice(0, 2), to: move.slice(2) });
  }
  assert.equal((await s.openMatches())[0].stake, 16);
  const over = await s.act(first, current, 'resign');
  assert.equal(over.match.result.reason, 'targetReached');
  assert.deepEqual(await s.openMatches(), []);

  await s.join(white);
  const paired = await s.join(black);
  assert.equal((await s.openMatches()).length, 1);
  await removeMatch(s.db, paired.game.match.id);
  assert.deepEqual(await s.openMatches(), []);
});

test('an Automatic double stays public but a private answer is invisible and unaffected by list reads', async () => {
  const s = service();
  const { white, black, game } = await s.pair();
  let current = game;
  const opening = 'b1c3 b8c6 g1f3 g8f6 d2d3 a7a6 c1g5 h7h6 e2e3 g7g6 f1e2'.split(' ');
  for (const [i, move] of opening.entries()) {
    current = await s.act(i % 2 ? black : white, current, 'move', { from: move.slice(0, 2), to: move.slice(2) });
  }
  const pending = [{
    matchId: game.match.id, gameId: game.id, createdAt: '2026-01-02T03:04:05.000Z',
    white: { name: game.names.white, points: 0 }, black: { name: game.names.black, points: 0 },
    stake: 1, status: 'awaitingAutomatic',
  }];
  assert.deepEqual(await s.openMatches(), pending);
  const { decisionId } = current.pendingAutomatic;
  const answered = await s.act(white, current, 'answerAutomatic', { decisionId, answer: 'stop' });
  assert.deepEqual(await s.openMatches(), pending);
  assert.deepEqual(await s.play('me/game', white), { game: answered });
  await s.act(black, current, 'answerAutomatic', { decisionId, answer: 'stop' });
  assert.deepEqual(await s.openMatches(), [{
    ...pending[0], status: 'betweenGames',
    white: { name: game.names.white, points: 0.5 }, black: { name: game.names.black, points: 0.5 },
  }]);
});

test('concurrent reads, discarded reply, retry and restart preserve readiness; points and names follow Players across Seat swaps', async () => {
  const s = service();
  const { white, black, game } = await s.pair();
  const between = await s.act(white, game, 'resign');
  const row = {
    matchId: game.match.id, gameId: game.id, createdAt: '2026-01-02T03:04:05.000Z',
    white: { name: game.names.white, points: 0 }, black: { name: game.names.black, points: 1 },
    stake: 1, status: 'betweenGames',
  };
  assert.deepEqual(await s.openMatches(), [row]);
  await s.act(white, between, 'nextGame');
  const views = () => Promise.all([s.play('me/game', white), s.play('me/game', black)]);
  const before = await views();
  assert.deepEqual(before[0].game.match.ready, { white: true, black: false });
  await s.read(openMatchesPath);
  assert.deepEqual(await Promise.all([s.openMatches(), s.openMatches(), s.openMatches()]), [[row], [row], [row]]);
  assert.deepEqual(await views(), before);
  s.restart();
  assert.deepEqual(await s.openMatches(), [row]);
  assert.deepEqual(await views(), before);
  s.advance(1000);
  const next = await s.act(black, between, 'nextGame');
  assert.notEqual(next.id, game.id);
  assert.deepEqual(await s.openMatches(), [{
    ...row, gameId: next.id, white: row.black, black: row.white, status: 'whiteToMove',
  }]);
});

test('a Match whose running Clock is spent keeps its last status here until one of its Players\u2019 phones asks, and then stays finished', async () => {
  const s = service();
  const { white, black, game } = await s.pair();
  const opened = await s.act(white, game, 'move', { from: 'e2', to: 'e4' });
  await s.act(black, opened, 'move', { from: 'e7', to: 'e5' });
  s.advance(600_000);
  assert.equal((await s.openMatches())[0].status, 'whiteToMove', 'reading the list commits nothing');
  assert.equal((await s.play('me/game', black)).game.result.reason, 'outOfTime');
  const [match] = await s.openMatches();
  assert.equal(match.status, 'betweenGames');
  assert.deepEqual([match.white.points, match.black.points], [0, 1]);
});
