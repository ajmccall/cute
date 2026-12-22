import { test, type TestContext } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join as pathJoin } from 'node:path';
import { randomUUID } from 'node:crypto';
import { createServer } from '../src/server.js';
import type { Color, Target } from '../src/match.js';
import { createTestGoogle } from '../test-support/google.js';
import { auth, playableGame } from '../test-support/players.js';

const minutes = 60_000, tenMinutes = 600_000;
const other = (player: Color): Color => player === 'white' ? 'black' : 'white';
const moveBody = (squares: string) => ({ kind: 'move', from: squares.slice(0, 2), to: squares.slice(2) });
// Ten plies that leave White one move, f1e2, from an automatic decision.
const openingPrefix = 'b1c3 b8c6 g1f3 g8f6 d2d3 a7a6 c1g5 h7h6 e2e3 g7g6'.split(' ');

// A service whose time the test controls. White and Black are the Players' first-game Seats.
async function clockMatch(t: TestContext, target: Target = 15) {
  const dir = mkdtempSync(pathJoin(tmpdir(), 'clock-')), db = pathJoin(dir, 'db'), google = createTestGoogle();
  const time = { now: 5_000_000 };
  const open = () => createServer(db, () => time.now, undefined, google.verifier);
  let app = open();
  t.after(async () => { await app.close(); rmSync(dir, { recursive: true, force: true }); });
  const pair = async (names: Record<Color, string>, pairTarget: Target) => {
    const players = await playableGame(app, google, names, pairTarget);
    const read = async (player: Color) => {
      const reply = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(players[player].token) });
      assert.equal(reply.statusCode, 200, reply.body);
      return reply.json().game;
    };
    const request = (view: any, body: Record<string, unknown>) => ({ actionId: randomUUID(), gameId: view.id, expectedRevision: view.revision, ...body });
    const send = async (player: Color, payload: object) => {
      const reply = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(players[player].token), payload });
      return { status: reply.statusCode, body: reply.json() };
    };
    const act = async (player: Color, body: Record<string, unknown>) => {
      const reply = await send(player, request(await read(player), body));
      assert.equal(reply.status, 200, JSON.stringify(reply.body));
      return reply.body.game;
    };
    const play = async (plies: string[]) => {
      let game: any;
      for (const [index, squares] of plies.entries()) game = await act(index % 2 ? 'black' : 'white', moveBody(squares));
      return game;
    };
    return { players, read, request, send, act, play };
  };
  const main = await pair({ white: 'Ada', black: 'Grace' }, target);
  return { ...main, time, google, pair, app: () => app, async restart(away = 0) { await app.close(); time.now += away; app = open(); } };
}

test('both Clocks start at 10 minutes and neither runs until both Seats have made their first move', async t => {
  const m = await clockMatch(t);
  const full = { remainingMs: { white: tenMinutes, black: tenMinutes }, running: null };
  assert.deepEqual((await m.read('white')).clocks, full);
  m.time.now += 3 * minutes;
  assert.deepEqual((await m.act('white', moveBody('e2e4'))).clocks, full, 'White takes as long as it likes over its first move');
  m.time.now += 3 * minutes;
  assert.deepEqual((await m.read('black')).clocks, full, 'so does Black');
  assert.deepEqual((await m.act('black', moveBody('e7e5'))).clocks, { ...full, running: 'white' });
});

test('only the Clock of the Seat on move runs, and a committed move stops it and starts the other', async t => {
  const m = await clockMatch(t);
  await m.play(['e2e4', 'e7e5']);
  m.time.now += 12_345;
  for (const player of ['white', 'black'] as const) {
    assert.deepEqual((await m.read(player)).clocks, { remainingMs: { white: 587_655, black: 600_000 }, running: 'white' });
  }
  m.time.now += 655;
  assert.deepEqual((await m.act('white', moveBody('g1f3'))).clocks, { remainingMs: { white: 587_000, black: 600_000 }, running: 'black' });
  m.time.now += 7_000;
  assert.deepEqual((await m.act('black', moveBody('b8c6'))).clocks, { remainingMs: { white: 587_000, black: 593_000 }, running: 'white' }, 'no time is added for a move');
});

test('both Clocks stop while a double waits, and the offerer\u2019s runs on from the same time after Take', async t => {
  for (const offerer of ['white', 'black'] as const) {
    const m = await clockMatch(t);
    await m.play(offerer === 'white' ? ['e2e4', 'e7e5'] : ['e2e4', 'e7e5', 'g1f3']);
    m.time.now += 20_000;
    const stopped = { remainingMs: { white: tenMinutes, black: tenMinutes, [offerer]: 580_000 }, running: null };
    assert.deepEqual((await m.act(offerer, { kind: 'offerDouble' })).clocks, stopped);
    m.time.now += 3 * 24 * 60 * minutes;
    assert.deepEqual((await m.read(offerer)).clocks, stopped, 'time cannot run out while a double waits');
    const taken = await m.act(other(offerer), { kind: 'take' });
    assert.deepEqual(taken.clocks, { ...stopped, running: offerer });
    m.time.now += 5_000;
    assert.deepEqual((await m.read(offerer)).clocks, { remainingMs: { ...stopped.remainingMs, [offerer]: 575_000 }, running: offerer });
  }
});

test('a double before both first moves starts no Clock', async t => {
  const m = await clockMatch(t);
  await m.act('white', { kind: 'offerDouble' });
  m.time.now += minutes;
  await m.act('black', { kind: 'take' });
  m.time.now += minutes;
  assert.deepEqual((await m.read('white')).clocks, { remainingMs: { white: tenMinutes, black: tenMinutes }, running: null });
});

test('both Clocks stop from a move that triggers an automatic decision until both have answered, then the Seat on move runs', async t => {
  const m = await clockMatch(t);
  await m.play(openingPrefix);
  m.time.now += 30_000;
  const triggered = await m.act('white', moveBody('f1e2'));
  assert.equal(triggered.state, 'awaitingAutomatic');
  const stopped = { remainingMs: { white: 570_000, black: 600_000 }, running: null };
  assert.deepEqual(triggered.clocks, stopped);
  const answer = { kind: 'answerAutomatic', decisionId: triggered.pendingAutomatic.decisionId, answer: 'continue' };
  m.time.now += 60 * minutes;
  assert.deepEqual((await m.act('black', answer)).clocks, stopped, 'one answer does not start a Clock');
  m.time.now += 60 * minutes;
  assert.deepEqual((await m.act('white', answer)).clocks, { ...stopped, running: 'black' });
  m.time.now += 1_000;
  assert.deepEqual((await m.read('white')).clocks, { remainingMs: { white: 570_000, black: 599_000 }, running: 'black' });
});

test('the Clock of the Seat on move keeps running while a draw offer is open, and Decline draw changes neither Clock', async t => {
  const m = await clockMatch(t);
  await m.play(['e2e4', 'e7e5']);
  m.time.now += 10_000;
  const offered = await m.act('white', { kind: 'offerDraw' });
  assert.deepEqual(offered.clocks, { remainingMs: { white: 590_000, black: 600_000 }, running: 'white' });
  m.time.now += 10_000;
  assert.deepEqual((await m.read('black')).clocks, { remainingMs: { white: 580_000, black: 600_000 }, running: 'white' }, 'the offerer\u2019s Clock runs while its opponent decides');
  assert.deepEqual((await m.act('white', moveBody('g1f3'))).clocks.running, 'black');
  m.time.now += 10_000;
  const declined = await m.act('black', { kind: 'declineDraw', offerId: offered.pendingDraw.offerId });
  assert.deepEqual(declined.clocks, { remainingMs: { white: 580_000, black: 590_000 }, running: 'black' });
});

test('a finished game keeps both Clocks at their final times, and the next game starts both fresh', async t => {
  const m = await clockMatch(t);
  await m.play(['e2e4', 'e7e5']);
  m.time.now += 45_000;
  const final = { remainingMs: { white: 555_000, black: 600_000 }, running: null };
  assert.deepEqual((await m.act('black', { kind: 'resign' })).clocks, final, 'White\u2019s Clock ran until the resignation');
  m.time.now += 60 * minutes;
  await m.act('white', { kind: 'nextGame' });
  assert.deepEqual((await m.read('black')).clocks, final);
  const next = await m.act('black', { kind: 'nextGame' });
  const full = { remainingMs: { white: tenMinutes, black: tenMinutes }, running: null };
  assert.equal(next.seat, 'white');
  assert.deepEqual(next.clocks, full);
  m.time.now += minutes;
  assert.deepEqual((await m.act('black', moveBody('e2e4'))).clocks, full, 'and again waits for both first moves');
  assert.equal((await m.act('white', moveBody('e7e5'))).clocks.running, 'white');
});

// The Seat on move's Clock is the one to run out: White's after two plies, Black's after three.
const untilOnMove = { white: ['e2e4', 'e7e5'], black: ['e2e4', 'e7e5', 'g1f3'] };
const lossFor = (loser: Color, stake = 1) => ({ winner: other(loser), reason: 'outOfTime', awardHalfPoints: { white: 0, black: 0, [other(loser)]: stake * 2 } });
const outOfTime = (loser: Color) => ({ remainingMs: { white: tenMinutes, black: tenMinutes, [loser]: 0 }, running: null });

test('the Seat whose Clock reaches zero loses the game on time, on the next read by either Player', async t => {
  for (const loser of ['white', 'black'] as const) for (const reader of ['white', 'black'] as const) {
    const m = await clockMatch(t);
    const before = await m.play(untilOnMove[loser]);
    m.time.now += tenMinutes - 1;
    const last = await m.read(reader);
    assert.equal(last.state, 'playing', 'one millisecond is left');
    assert.equal(last.clocks.remainingMs[loser], 1);
    m.time.now += 1;
    const lost = await m.read(reader);
    assert.equal(lost.state, 'betweenGames');
    assert.equal(lost.revision, before.revision + 1);
    assert.equal(lost.fen, before.fen);
    assert.deepEqual(lost.legalMoves, []);
    assert.deepEqual(lost.result, lossFor(loser));
    assert.deepEqual(lost.clocks, outOfTime(loser));
    assert.deepEqual(lost.match.scoreHalfPoints, lost.result.awardHalfPoints);
    assert.deepEqual(lost.match.ready, { white: false, black: false });
    m.time.now += 60 * minutes;
    assert.deepEqual(await m.read(other(reader)), { ...lost, seat: other(reader) }, 'committed once, for both Players');
  }
});

// Each action a phone can send while a Clock runs. The offerer of a draw is on move, or has moved since offering.
type Late = { label: string; from: 'mover' | 'opponent'; offer?: 'mover' | 'opponent'; body: (view: any) => Record<string, unknown>; refusal: [number, string]; applied: (game: any) => void };
const stale: [number, string] = [409, 'staleRevision'];
const answerDraw = (kind: string) => (view: any) => ({ kind, offerId: view.pendingDraw.offerId });
const agreed = (game: any) => assert.equal(game.result.reason, 'agreedDraw');
const lateActions: Late[] = [
  { label: 'a move', from: 'mover', body: view => ({ kind: 'move', ...view.legalMoves[0] }), refusal: stale, applied: game => assert.equal(game.legalMoves.length, 0) },
  { label: 'a double', from: 'mover', body: () => ({ kind: 'offerDouble' }), refusal: stale, applied: game => assert.equal(game.state, 'awaitingDouble') },
  { label: 'a draw offer', from: 'mover', body: () => ({ kind: 'offerDraw' }), refusal: stale, applied: game => assert.notEqual(game.pendingDraw, null) },
  { label: 'accepting the mover\u2019s draw', from: 'opponent', offer: 'mover', body: answerDraw('acceptDraw'), refusal: stale, applied: agreed },
  { label: 'accepting the opponent\u2019s draw', from: 'mover', offer: 'opponent', body: answerDraw('acceptDraw'), refusal: stale, applied: agreed },
  { label: 'declining the mover\u2019s draw', from: 'opponent', offer: 'mover', body: answerDraw('declineDraw'), refusal: stale, applied: game => assert.equal(game.pendingDraw, null) },
  { label: 'declining the opponent\u2019s draw', from: 'mover', offer: 'opponent', body: answerDraw('declineDraw'), refusal: stale, applied: game => assert.equal(game.pendingDraw, null) },
  { label: 'the mover\u2019s resignation', from: 'mover', body: () => ({ kind: 'resign' }), refusal: [422, 'actionNotAllowed'], applied: game => assert.equal(game.result.reason, 'resignation') },
  { label: 'the opponent\u2019s resignation', from: 'opponent', body: () => ({ kind: 'resign' }), refusal: [422, 'actionNotAllowed'], applied: game => assert.equal(game.result.reason, 'resignation') },
];
// Plays until the given Seat is on move, with the draw offer the action needs, and its Clock about to run out.
async function almostOut(m: Awaited<ReturnType<typeof clockMatch>>, mover: Color, offer?: 'mover' | 'opponent') {
  const plies = untilOnMove[mover];
  if (offer === 'opponent') {
    await m.play(plies.slice(0, -1));
    await m.act(other(mover), { kind: 'offerDraw' });
    await m.act(other(mover), moveBody(plies.at(-1)!));
  } else {
    await m.play(plies);
    if (offer === 'mover') await m.act(mover, { kind: 'offerDraw' });
  }
}

test('an action that reaches the service just before zero counts', async t => {
  for (const mover of ['white', 'black'] as const) for (const { label, from, offer, body, applied } of lateActions) {
    const m = await clockMatch(t);
    await almostOut(m, mover, offer);
    const sender = from === 'mover' ? mover : other(mover), view = await m.read(sender);
    m.time.now += tenMinutes - 1;
    const reply = await m.send(sender, m.request(view, body(view)));
    assert.equal(reply.status, 200, `${mover}: ${label}`);
    assert.equal(reply.body.acceptedRevision, view.revision + 1);
    assert.equal(reply.body.game.clocks.remainingMs[mover], 1);
    assert.notEqual(reply.body.game.result?.reason, 'outOfTime');
    applied(reply.body.game);
  }
});

test('an action that reaches the service at or after zero changes nothing, and the loss on time stands', async t => {
  for (const late of [0, 1, 5 * minutes]) for (const mover of ['white', 'black'] as const) for (const { label, from, offer, body, refusal } of lateActions) {
    const m = await clockMatch(t);
    await almostOut(m, mover, offer);
    const sender = from === 'mover' ? mover : other(mover), view = await m.read(sender);
    m.time.now += tenMinutes + late;
    const request = m.request(view, body(view));
    for (const attempt of ['first', 'retried']) {
      const reply = await m.send(sender, request);
      assert.deepEqual([reply.status, reply.body.error], refusal, `${mover}: ${label}, ${attempt}`);
    }
    for (const player of ['white', 'black'] as const) {
      const game = await m.read(player);
      assert.equal(game.revision, view.revision + 1, 'only the loss on time was committed');
      assert.equal(game.fen, view.fen);
      assert.equal(game.stake, 1);
      assert.deepEqual(game.result, lossFor(mover));
      assert.deepEqual(game.clocks, outOfTime(mover));
      assert.deepEqual(game.match.scoreHalfPoints, game.result.awardHalfPoints);
      assert.equal(game.pendingDraw, null);
      assert.equal(game.drawDeclined, false, 'an open offer closes without a declined message');
    }
  }
});

test('a move that would have triggered an automatic decision triggers nothing at zero', async t => {
  const m = await clockMatch(t);
  await m.play(openingPrefix);
  const view = await m.read('white');
  m.time.now += tenMinutes;
  const reply = await m.send('white', m.request(view, moveBody('f1e2')));
  assert.deepEqual([reply.status, reply.body.error], stale);
  const game = await m.read('black');
  assert.deepEqual(game.result, lossFor('white'));
  assert.equal(game.fen, view.fen);
  assert.equal(game.pendingAutomatic, null);
  assert.equal(game.automaticOutcome, null);
});

test('Leave match before zero concedes without a game result, with the Clocks at their final times', async t => {
  for (const leaver of ['white', 'black'] as const) {
    const m = await clockMatch(t);
    await m.play(untilOnMove.white);
    m.time.now += tenMinutes - 1;
    const left = await m.act(leaver, { kind: 'leaveMatch' });
    assert.equal(left.state, 'matchOver');
    assert.equal(left.result, null);
    assert.deepEqual(left.match.result, { winner: other(leaver), reason: 'concession' });
    assert.deepEqual(left.clocks, { remainingMs: { white: 1, black: tenMinutes }, running: null });
    m.time.now += minutes;
    assert.deepEqual(await m.read(leaver), left, 'no loss on time follows');
  }
});

test('Leave match sent at or after zero still concedes the match, with the loss on time committed first', async t => {
  for (const loser of ['white', 'black'] as const) for (const leaver of ['white', 'black'] as const) for (const alreadyLost of [false, true]) {
    const m = await clockMatch(t);
    await m.play(untilOnMove[loser]);
    const view = await m.read(leaver);
    m.time.now += tenMinutes;
    if (alreadyLost) await m.read(other(leaver));
    const request = m.request(view, { kind: 'leaveMatch' });
    const left = await m.send(leaver, request);
    assert.equal(left.status, 200, JSON.stringify(left.body));
    assert.equal(left.body.acceptedRevision, view.revision + 2);
    assert.equal(left.body.game.state, 'matchOver');
    assert.deepEqual(left.body.game.result, lossFor(loser));
    assert.deepEqual(left.body.game.match.scoreHalfPoints, left.body.game.result.awardHalfPoints);
    assert.deepEqual(left.body.game.match.result, { winner: other(leaver), reason: 'concession' });
    assert.deepEqual(left.body.game.clocks, outOfTime(loser));
    assert.deepEqual((await m.send(leaver, request)).body, left.body);
  }
});

test('Leave match sent from before a loss on time counts even once the opponent is ready for the next game', async t => {
  const m = await clockMatch(t);
  await m.play(untilOnMove.white);
  const view = await m.read('white');
  m.time.now += tenMinutes;
  await m.act('black', { kind: 'nextGame' });
  const left = await m.send('white', m.request(view, { kind: 'leaveMatch' }));
  assert.equal(left.status, 200, JSON.stringify(left.body));
  assert.deepEqual(left.body.game.match.result, { winner: 'black', reason: 'concession' });
});

test('a loss on time that ends the match stands, and a late Leave match changes nothing', async t => {
  for (const leaver of ['white', 'black'] as const) {
    const m = await clockMatch(t, 1);
    await m.play(untilOnMove.black);
    const view = await m.read(leaver);
    m.time.now += tenMinutes;
    const reply = await m.send(leaver, m.request(view, { kind: 'leaveMatch' }));
    assert.deepEqual([reply.status, reply.body.error], stale);
    const over = await m.read(leaver);
    assert.equal(over.state, 'matchOver');
    assert.deepEqual(over.result, lossFor('black'));
    assert.deepEqual(over.match.scoreHalfPoints, { white: 2, black: 0 });
    assert.deepEqual(over.match.result, { winner: 'white', reason: 'targetReached' });
    assert.deepEqual(over.clocks, outOfTime('black'));
  }
});

test('a loss on time awards the raised stake, and the next game starts with a fresh 10 minutes each', async t => {
  const m = await clockMatch(t);
  await m.play(untilOnMove.white);
  await m.act('white', { kind: 'offerDouble' });
  await m.act('black', { kind: 'take' });
  m.time.now += tenMinutes;
  const lost = await m.read('black');
  assert.equal(lost.stake, 2);
  assert.deepEqual(lost.result, lossFor('white', 2));
  assert.deepEqual(lost.match.scoreHalfPoints, { white: 0, black: 4 });
  await m.act('black', { kind: 'nextGame' });
  const next = await m.act('white', { kind: 'nextGame' });
  assert.equal(next.seat, 'black');
  assert.equal(next.result, null);
  assert.deepEqual(next.match.scoreHalfPoints, { white: 4, black: 0 });
  assert.deepEqual(next.clocks, { remainingMs: { white: tenMinutes, black: tenMinutes }, running: null });
});

test('an exact retry of an action accepted before zero returns its original revision with the finished game', async t => {
  for (const loser of ['white', 'black'] as const) for (const restarted of [false, true]) {
    const m = await clockMatch(t);
    await m.play(untilOnMove[loser].slice(0, -1));
    // The mover's reply is lost, and then the other Clock runs out.
    const mover = other(loser), view = await m.read(mover);
    const request = m.request(view, moveBody(untilOnMove[loser].at(-1)!));
    assert.equal((await m.send(mover, request)).status, 200);
    if (restarted) await m.restart(tenMinutes); else m.time.now += tenMinutes;
    const retried = await m.send(mover, request);
    assert.equal(retried.status, 200, JSON.stringify(retried.body));
    assert.equal(retried.body.acceptedRevision, view.revision + 1);
    assert.equal(retried.body.game.revision, view.revision + 2);
    assert.deepEqual(retried.body.game.result, lossFor(loser));
    assert.deepEqual(retried.body.game.clocks, outOfTime(loser));
    assert.deepEqual((await m.send(mover, request)).body, retried.body, 'a further retry adds nothing');
    assert.deepEqual(await m.read(mover), retried.body.game);
  }
});

test('an exact retry while the Clock still runs shows the time left now and takes none away', async t => {
  const m = await clockMatch(t);
  await m.play(['e2e4', 'e7e5']);
  m.time.now += 10_000;
  const request = m.request(await m.read('white'), moveBody('g1f3'));
  await m.send('white', request);
  m.time.now += 4_000;
  for (let attempt = 0; attempt < 2; attempt++) {
    assert.deepEqual((await m.send('white', request)).body.game.clocks, { remainingMs: { white: 590_000, black: 596_000 }, running: 'black' });
  }
});

test('every other route that returns a game commits the loss on time first', async t => {
  type Match = Awaited<ReturnType<typeof clockMatch>>;
  const call = async (m: Match, player: Color, method: 'POST' | 'PUT', url: string, payload: object) => {
    const reply = await m.app().inject({ method, url, headers: auth(m.players[player].token), payload });
    assert.equal(reply.statusCode, 200, reply.body);
    return reply.json().game;
  };
  // Black made this match, so only Black can ask to cancel its wait.
  const cancelId = randomUUID(), cancel = (m: Match) => call(m, 'black', 'POST', '/v1/me/cancel-waiting', { cancelId });
  const routes: Array<{ label: string; seat: Color; before?: (m: Match) => Promise<unknown>; game: (m: Match) => Promise<any> }> = [
    { label: 'saving a name', seat: 'white', game: m => call(m, 'white', 'PUT', '/v1/me/name', { name: 'Ada' }) },
    { label: 'a join retry', seat: 'white', game: m => call(m, 'white', 'POST', '/v1/me/joins', { joinId: m.players.joinIds.white, target: 15 }) },
    { label: 'Cancel waiting', seat: 'black', game: cancel },
    { label: 'a Cancel waiting retry', seat: 'black', before: cancel, game: cancel },
    { label: 'signing in', seat: 'white', game: m => {
      const nonce = randomUUID();
      return call(m, 'white', 'POST', '/v1/sessions', { idToken: m.google.sign(nonce, { sub: m.players.white.sub }), nonce });
    } },
  ];
  for (const { label, seat, before, game } of routes) {
    const m = await clockMatch(t);
    await m.play(untilOnMove.white);
    await before?.(m);
    m.time.now += tenMinutes;
    const reply = await game(m);
    assert.equal(reply.seat, seat, label);
    assert.deepEqual(reply.result, lossFor('white'), label);
    assert.deepEqual(reply.clocks, outOfTime('white'), label);
  }
});

test('a Player whose match ended on time while away can join again at once', async t => {
  const m = await clockMatch(t, 1);
  await m.play(untilOnMove.white);
  const fresh = () => m.app().inject({ method: 'POST', url: '/v1/me/joins', headers: auth(m.players.white.token), payload: { joinId: randomUUID(), target: 7 } });
  m.time.now += tenMinutes - 1;
  assert.deepEqual((await fresh()).json(), { error: 'activeGame' });
  m.time.now += 1;
  const joined = await fresh();
  assert.equal(joined.statusCode, 200, joined.body);
  assert.deepEqual(joined.json().game.clocks, { remainingMs: { white: tenMinutes, black: tenMinutes }, running: null });
  assert.deepEqual((await m.read('black')).result, lossFor('white'), 'the opponent keeps the finished board');
});

test('a sign-in retry returns the original reply, with the Clocks as they were then', async t => {
  const m = await clockMatch(t);
  await m.play(untilOnMove.white);
  const nonce = randomUUID(), payload = { idToken: m.google.sign(nonce, { sub: m.players.white.sub }), nonce };
  const signIn = async () => (await m.app().inject({ method: 'POST', url: '/v1/sessions', payload })).json();
  const original = await signIn();
  m.time.now += tenMinutes;
  assert.deepEqual(await signIn(), original);
  m.players.white.token = original.playerToken;
  assert.deepEqual((await m.read('white')).result, lossFor('white'));
});

test('a running Clock keeps running while the service is stopped, and stopped Clocks keep their time', async t => {
  const running = await clockMatch(t);
  await running.play(['e2e4', 'e7e5']);
  running.time.now += 10_000;
  await running.restart(50_000);
  assert.deepEqual((await running.read('black')).clocks, { remainingMs: { white: 540_000, black: 600_000 }, running: 'white' });
  await running.restart(9 * minutes);
  const lost = await running.read('black');
  assert.deepEqual(lost.result, lossFor('white'));
  await running.restart(minutes);
  assert.deepEqual(await running.read('black'), lost, 'the loss is not committed again');

  const doubled = await clockMatch(t);
  await doubled.play(['e2e4', 'e7e5']);
  doubled.time.now += 10_000;
  await doubled.act('white', { kind: 'offerDouble' });
  const automatic = await clockMatch(t);
  await automatic.play(openingPrefix);
  automatic.time.now += 10_000;
  await automatic.act('white', moveBody('f1e2'));
  for (const m of [doubled, automatic]) {
    await m.restart(7 * 24 * 60 * minutes);
    assert.deepEqual((await m.read('white')).clocks, { remainingMs: { white: 590_000, black: 600_000 }, running: null });
  }
});

test('requests at the same time commit one loss on time and one award', async t => {
  for (const loser of ['white', 'black'] as const) {
    const m = await clockMatch(t);
    await almostOut(m, loser, 'mover');
    const view = await m.read(loser), opponent = await m.read(other(loser));
    m.time.now += tenMinutes;
    const [move, accept] = await Promise.all([
      m.send(loser, m.request(view, { kind: 'move', ...view.legalMoves[0] })),
      m.send(other(loser), m.request(opponent, answerDraw('acceptDraw')(opponent))),
      m.read('white'), m.read('black'),
    ]);
    assert.deepEqual([move.status, accept.status], [409, 409]);
    const game = await m.read('white');
    assert.equal(game.revision, view.revision + 1);
    assert.deepEqual(game.match.scoreHalfPoints, lossFor(loser).awardHalfPoints);
  }
});

test('Clocks and a loss on time in one match leave another match untouched', async t => {
  const m = await clockMatch(t);
  const second = await m.pair({ white: 'Cara', black: 'Dana' }, 15);
  await m.play(['e2e4', 'e7e5']);
  m.time.now += 4 * minutes;
  await second.play(['e2e4', 'e7e5']);
  m.time.now += 6 * minutes;
  assert.deepEqual((await m.read('white')).result, lossFor('white'));
  const untouched = await second.read('white');
  assert.equal(untouched.state, 'playing');
  assert.deepEqual(untouched.clocks, { remainingMs: { white: 4 * minutes, black: tenMinutes }, running: 'white' });
  assert.deepEqual(untouched.match.scoreHalfPoints, { white: 0, black: 0 });
});
