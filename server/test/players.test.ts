import { test } from 'vitest';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { playersPath, service } from '../test-support/operator.js';
import { removeMatch } from '../test-support/service.js';

const idle = (name: string | null) => ({ name, matchesFinished: 0, matchesWon: 0, now: null });

test('every signed-in Player is listed newest sign-up first, named or not, with only name, counts and Now', async () => {
  const s = service();
  assert.deepEqual(await s.players(), []);
  await s.signIn('Ada');
  const unnamed = await s.signIn();
  await s.signIn('Grace');
  assert.deepEqual(await s.players(), [idle('Grace'), idle(null), idle('Ada')]);
  // Choosing a name later keeps the sign-up position.
  await s.play('me/name', unnamed, { name: 'Lin' }, 'PUT');
  assert.deepEqual(await s.players(), [idle('Grace'), idle('Lin'), idle('Ada')]);
});

test('Now shows waiting within the deadline, playing for any other Open match, and blank otherwise', async () => {
  const s = service();
  const lin = await s.signIn('Lin');
  await s.join(lin);
  assert.deepEqual(await s.players(), [{ ...idle('Lin'), now: 'waiting' }]);
  s.advance(86_400_000);
  // Past its deadline the Waiting match is no longer open, though no Player operation has cleaned it up.
  assert.deepEqual(await s.players(), [idle('Lin')]);
  s.advance(-1);
  assert.deepEqual(await s.players(), [{ ...idle('Lin'), now: 'waiting' }]);
  await s.play('me/cancel-waiting', lin, { cancelId: randomUUID() });
  assert.deepEqual(await s.players(), [idle('Lin')]);

  const { white, black, game } = await s.pair();
  const nowOf = async () => Object.fromEntries((await s.players()).map(p => [p.name, p.now]));
  const playing = { Grace: 'playing', Ada: 'playing', Lin: null };
  assert.deepEqual(await nowOf(), playing);
  const doubled = await s.act(white, game, 'offerDouble');
  assert.deepEqual(await nowOf(), playing);
  const taken = await s.act(black, doubled, 'take');
  const draw = await s.act(white, taken, 'offerDraw');
  assert.deepEqual(await nowOf(), playing);
  const declined = await s.act(black, draw, 'declineDraw', { offerId: draw.pendingDraw.offerId });
  const between = await s.act(white, declined, 'resign');
  assert.equal(between.state, 'betweenGames');
  assert.deepEqual(await nowOf(), playing);
  s.advance(2 * 86_400_000);
  // A paired Match never times out.
  assert.deepEqual(await nowOf(), playing);
  await s.act(white, between, 'leaveMatch');
  assert.deepEqual(await nowOf(), { Grace: null, Ada: null, Lin: null });
});

test('Players waiting at different Targets each show waiting, and a Match finished at a smaller Target counts', async () => {
  const s = service();
  const ada = await s.signIn('Ada'), lin = await s.signIn('Lin');
  await s.join(ada, 15);
  await s.join(lin, 1);
  const state = async () => Object.fromEntries((await s.players()).map(p => [p.name, [p.now, p.matchesFinished, p.matchesWon]]));
  assert.deepEqual(await state(), { Lin: ['waiting', 0, 0], Ada: ['waiting', 0, 0] });
  const grace = await s.signIn('Grace');
  const { game } = await s.join(grace, 1);
  assert.equal(game.match.target, 1);
  assert.deepEqual(await state(), { Grace: ['playing', 0, 0], Lin: ['playing', 0, 0], Ada: ['waiting', 0, 0] });
  // White resigns on its turn, which ends a one-point Match.
  const graceWhite = game.seat === 'white';
  const over = await s.act(graceWhite ? grace : lin, game, 'resign');
  assert.equal(over.match.result.reason, 'targetReached');
  assert.deepEqual(await state(), { Grace: [null, 1, graceWhite ? 0 : 1], Lin: [null, 1, graceWhite ? 1 : 0], Ada: ['waiting', 0, 0] });
});

test('Matches finished and won count only Matches ended by the Target or concession, per Player across Matches', async () => {
  const s = service();
  const ada = await s.signIn('Ada'), grace = await s.signIn('Grace'), lin = await s.signIn('Lin');
  const tally = async () => Object.fromEntries((await s.players()).map(p =>
    [p.name, [p.matchesFinished, p.matchesWon]]));
  // Each cancelled attempt is a cancelled Match, which never counts.
  async function pairAs(white: string, black: string) {
    for (let i = 0; i < 100; i++) {
      if ((await s.join(white)).seat === 'white') return (await s.join(black)).game;
      await s.play('me/cancel-waiting', white, { cancelId: randomUUID() });
    }
    throw new Error('never seated as white');
  }
  async function doubleTo16(game: object, first: string, second: string) {
    let current = game;
    for (const [offerer, responder, move] of [
      [first, second, 'e2e4'], [second, first, 'e7e5'], [first, second, 'd2d4'], [second, first, 'd7d5'],
    ]) {
      current = await s.act(offerer, current as never, 'offerDouble');
      current = await s.act(responder, current as never, 'take');
      current = await s.act(offerer, current as never, 'move', { from: move.slice(0, 2), to: move.slice(2) });
    }
    return current as { id: string; revision: number; stake: number };
  }

  // Concession with no Game result: won by the opponent.
  let game = await pairAs(ada, grace);
  assert.deepEqual(await tally(), { Lin: [0, 0], Grace: [0, 0], Ada: [0, 0] });
  assert.equal((await s.act(ada, game, 'leaveMatch')).result, null);
  assert.deepEqual(await tally(), { Lin: [0, 0], Grace: [1, 1], Ada: [1, 0] });

  // Between Games the Open match is not yet finished; after the Seats swap, conceding while ahead still loses the Match.
  game = await pairAs(ada, grace);
  const between = await s.act(ada, game, 'resign');
  assert.equal(between.state, 'betweenGames');
  assert.deepEqual(await tally(), { Lin: [0, 0], Grace: [1, 1], Ada: [1, 0] });
  await s.act(ada, between, 'nextGame');
  const swapped = await s.act(grace, between, 'nextGame');
  assert.equal(swapped.seat, 'white');
  await s.act(grace, swapped, 'leaveMatch');
  assert.deepEqual(await tally(), { Lin: [0, 0], Grace: [2, 1], Ada: [2, 1] });

  // Reaching the Target.
  game = await pairAs(ada, grace);
  let current: any = await doubleTo16(game, ada, grace);
  assert.equal(current.stake, 16);
  assert.equal((await s.act(ada, current, 'resign')).match.result.reason, 'targetReached');
  assert.deepEqual(await tally(), { Lin: [0, 0], Grace: [3, 2], Ada: [3, 1] });

  // Reaching the Target level: finished for both, won by neither.
  game = await pairAs(ada, grace);
  current = await doubleTo16(game, ada, grace);
  current = await s.act(ada, current, 'offerDouble');
  current = await s.act(grace, current, 'take');
  current = await s.act(ada, current, 'offerDraw');
  const level = await s.act(grace, current, 'acceptDraw', { offerId: current.pendingDraw.offerId });
  assert.deepEqual(level.match.result, { winner: null, reason: 'targetReached' });
  assert.deepEqual(await tally(), { Lin: [0, 0], Grace: [4, 2], Ada: [4, 1] });

  // A reset Match, even after a Game result, never counts.
  game = await pairAs(ada, grace);
  await s.act(ada, game, 'resign');
  await removeMatch(s.db, game.match.id);
  assert.deepEqual(await tally(), { Lin: [0, 0], Grace: [4, 2], Ada: [4, 1] });

  // An expired Waiting match never counts.
  await s.join(lin);
  s.advance(86_400_000);
  assert.deepEqual(await s.play('me/game', lin, undefined, 'GET', 410), { error: 'gameExpired' });
  assert.deepEqual(await s.players(), [
    { name: 'Lin', matchesFinished: 0, matchesWon: 0, now: null },
    { name: 'Grace', matchesFinished: 4, matchesWon: 2, now: null },
    { name: 'Ada', matchesFinished: 4, matchesWon: 1, now: null },
  ]);
});

test('a failed Players read returns only an internal error, not an empty list', async () => {
  const s = service(() => { throw new Error('clock unavailable'); });
  const failed = await s.readPlayers();
  assert.equal(failed.statusCode, 500);
  assert.equal(failed.headers['cache-control'], 'no-store');
  assert.deepEqual(failed.json(), { error: 'internalError' });
});

test('repeated, concurrent and discarded Players reads and a restart change nothing Players see', async () => {
  const s = service();
  const first = await s.pair();
  await s.act(first.white, first.game, 'leaveMatch');
  const { seat } = await s.join(first.white);
  const { game } = await s.join(first.black);
  const [white, black] = seat === 'white' ? [first.white, first.black] : [first.black, first.white];
  const offered = await s.act(white, game, 'offerDouble');
  assert.equal(offered.state, 'awaitingDouble');
  const lin = await s.signIn('Lin');
  await s.join(lin);
  const views = () => Promise.all([white, black, lin].map(token => s.play('me/game', token)));
  const before = await views();
  const figures = await s.players();
  assert.deepEqual(figures.map(p => p.now), ['waiting', 'playing', 'playing']);
  assert.deepEqual(figures.map(p => p.matchesFinished), [0, 1, 1]);
  await s.read(playersPath);
  const [one, two, , three] = await Promise.all([s.players(), s.players(), s.openMatches(), s.players()]);
  assert.deepEqual([one, two, three], [figures, figures, figures]);
  assert.deepEqual(await views(), before);
  s.restart();
  assert.deepEqual(await s.players(), figures);
  assert.deepEqual(await views(), before);
  // Play continues normally after the reads.
  await s.act(black, offered, 'take');
});
