import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join as pathJoin } from 'node:path';
import { test, type TestContext } from 'node:test';
import { createServer } from '../src/server.js';
import { createTestGoogle } from '../test-support/google.js';
import { auth, join, playableGame } from '../test-support/players.js';

const openingFen = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';
type Color = 'white' | 'black';
type GameIdentity = { id: string; revision: number };

async function onlineMatch(t: TestContext) {
  const dir = mkdtempSync(pathJoin(tmpdir(), 'online-match-'));
  const db = pathJoin(dir, 'match.sqlite');
  const google = createTestGoogle();
  const open = () => createServer(db, Date.now, undefined, google.verifier);
  let app = open();
  t.after(async () => { try { await app.close(); } finally { rmSync(dir, { recursive: true, force: true }); } });
  const { white, black, game } = await playableGame(app, google);
  const players = { white, black }; // Roles here are the Players' first-game colours.
  const action = (view: GameIdentity, kind: string, fields = {}) => ({
    actionId: randomUUID(), gameId: view.id, expectedRevision: view.revision, kind, ...fields,
  });
  const send = (player: Color, payload: ReturnType<typeof action>) =>
    app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(players[player].token), payload });
  const act = async (player: Color, view: GameIdentity, kind: string, fields = {}) => {
    const reply = await send(player, action(view, kind, fields));
    assert.equal(reply.statusCode, 200, reply.body);
    return reply.json().game;
  };
  const lookup = async (player: Color) => {
    const reply = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(players[player].token) });
    assert.equal(reply.statusCode, 200, reply.body);
    return reply.json().game;
  };
  return { game, players, action, send, act, lookup, google, app: () => app, async restart() { await app.close(); app = open(); } };
}

test('a paired match starts at zero; resigning awards the game but keeps both Players in the match', async t => {
  const m = await onlineMatch(t);
  assert.equal(m.game.state, 'playing');
  assert.equal(m.game.fen, openingFen);
  assert.equal(m.game.stake, 1);
  assert.deepEqual(m.game.match, {
    id: (await m.lookup('black')).match?.id, target: 15,
    scoreHalfPoints: { white: 0, black: 0 }, ready: null, result: null,
  });
  assert.ok(m.game.match.id);
  const over = await m.act('white', m.game, 'resign');
  assert.equal(over.state, 'betweenGames');
  assert.equal(over.fen, openingFen);
  assert.deepEqual(over.legalMoves, []);
  assert.deepEqual(over.result, { winner: 'black', reason: 'resignation', awardHalfPoints: { white: 0, black: 2 } });
  assert.deepEqual(over.match, { id: m.game.match.id, target: 15, scoreHalfPoints: { white: 0, black: 2 }, ready: { white: false, black: false }, result: null });
  assert.deepEqual((await m.lookup('black')).match, over.match);
  const blockedJoin = await join(m.app(), m.players.white.token);
  assert.equal(blockedJoin.status, 409);
  assert.deepEqual(blockedJoin.body, { error: 'activeGame' });
});

for (const resigner of ['white', 'black'] as const) for (const turn of ['white', 'black'] as const) {
  test(`${resigner} can resign on ${turn}\u2019s turn, and an exact retry after restart awards the game once`, async t => {
    const m = await onlineMatch(t);
    const view = turn === 'white' ? m.game : await m.act('white', m.game, 'move', { from: 'e2', to: 'e4' });
    const resign = m.action(view, 'resign');
    const reply = await m.send(resigner, resign);
    assert.equal(reply.statusCode, 200, reply.body);
    const winner = resigner === 'white' ? 'black' : 'white';
    const award = { white: 0, black: 0, [winner]: 2 };
    const { game, acceptedRevision } = reply.json();
    assert.equal(acceptedRevision, view.revision + 1);
    assert.equal(game.state, 'betweenGames');
    assert.equal(game.fen, view.fen, 'no move is made');
    assert.deepEqual(game.result, { winner, reason: 'resignation', awardHalfPoints: award });
    assert.deepEqual(game.match.scoreHalfPoints, award);
    assert.deepEqual(await m.lookup(winner), { ...game, seat: winner });
    await m.restart();
    const retry = await m.send(resigner, resign);
    assert.equal(retry.statusCode, 200, retry.body);
    assert.deepEqual(retry.json(), reply.json());
  });
}

test('a move that commits first does not make a resignation out of date', async t => {
  for (const order of [['move', 'resign'], ['resign', 'move']]) {
    const m = await onlineMatch(t);
    const sent: Record<string, { statusCode: number }> = {};
    await Promise.all(order.map(async kind => {
      sent[kind] = kind === 'move' ? await m.send('white', m.action(m.game, 'move', { from: 'e2', to: 'e4' })) : await m.send('black', m.action(m.game, 'resign'));
    }));
    assert.equal(sent.resign.statusCode, 200, 'the resignation counts whichever commits first');
    assert.equal(sent.move.statusCode, order[0] === 'move' ? 200 : 409);
    const over = await m.lookup('black');
    assert.deepEqual(over.result, { winner: 'white', reason: 'resignation', awardHalfPoints: { white: 2, black: 0 } });
    assert.equal(over.fen === openingFen, order[0] === 'resign', 'the result stands on the committed board');
  }
});

test('a resignation is refused while either double waits, and changes nothing', async t => {
  for (const phase of ['awaitingDouble', 'awaitingAutomatic'] as const) {
    const m = await onlineMatch(t);
    const paused = phase === 'awaitingDouble' ? await m.act('white', m.game, 'offerDouble') : await openingMilestone(m, m.game);
    assert.equal(paused.state, phase);
    for (const player of ['white', 'black'] as const) for (const revision of [paused.revision, paused.revision - 1]) {
      const before = await m.lookup(player);
      const refused = await m.send(player, m.action({ id: paused.id, revision }, 'resign'));
      assert.equal(refused.statusCode, 422, `${phase} ${player} from revision ${revision}`);
      assert.deepEqual(refused.json(), { error: 'actionNotAllowed' });
      assert.deepEqual(await m.lookup(player), before);
    }
  }
});

test('a result that commits first stands, and a late resignation cannot reach the next game', async t => {
  const m = await onlineMatch(t);
  let view = m.game;
  for (const [player, from, to] of [['white', 'f2', 'f3'], ['black', 'e7', 'e5'], ['white', 'g2', 'g4']] as const) view = await m.act(player, view, 'move', { from, to });
  const late = () => m.action(view, 'resign'); // White confirms Resign while Black's mate is on its way.
  const mated = await m.act('black', view, 'move', { from: 'd8', to: 'h4' });
  assert.equal(mated.result.reason, 'checkmate');
  const refused = await m.send('white', late());
  assert.equal(refused.statusCode, 422);
  assert.deepEqual(refused.json(), { error: 'actionNotAllowed' });
  assert.deepEqual(await m.lookup('black'), mated, 'the checkmate and its one award stand');

  await m.act('white', mated, 'nextGame');
  const next = await m.act('black', mated, 'nextGame');
  const older = await m.send('white', late());
  assert.equal(older.statusCode, 409, 'it names the finished game');
  assert.deepEqual(older.json(), { error: 'staleRevision' });
  assert.deepEqual(await m.lookup('black'), next);

  const ended = await m.act('white', next, 'leaveMatch');
  const afterMatch = await m.send('white', m.action(ended, 'resign'));
  assert.equal(afterMatch.statusCode, 422);
  assert.deepEqual(afterMatch.json(), { error: 'actionNotAllowed' });
});

test('confirmed readiness survives restart and starts one fresh game with the same Players, captured names and points', async t => {
  const m = await onlineMatch(t);
  let view = await m.act('white', m.game, 'offerDouble');
  view = await m.act('black', view, 'take');
  view = await m.act('white', view, 'move', { from: 'e2', to: 'e4' });
  view = await m.act('black', view, 'move', { from: 'd7', to: 'd5' });
  view = await m.act('white', view, 'move', { from: 'e4', to: 'd5' });
  const finished = await m.act('black', view, 'resign');
  const rename = await m.app().inject({ method: 'PUT', url: '/v1/me/name', headers: auth(m.players.white.token), payload: { name: 'Renamed Ada' } });
  assert.equal(rename.statusCode, 200, rename.body);
  const whiteReady = m.action(finished, 'nextGame');
  const blackReady = m.action(finished, 'nextGame'); // Both Players submit from the same final board.
  const first = await m.send('white', whiteReady);
  assert.equal(first.statusCode, 200, first.body);
  await m.restart();
  const retained = await m.lookup('black');
  assert.deepEqual(retained.match.ready, { white: true, black: false });
  assert.equal(retained.fen, finished.fen);
  assert.deepEqual(retained.captures, { white: ['pawn'], black: [] });
  assert.deepEqual(retained.legalMoves, []);
  const duplicate = await m.send('white', m.action(retained, 'nextGame'));
  assert.equal(duplicate.statusCode, 422);
  assert.deepEqual(duplicate.json(), { error: 'actionNotAllowed' });
  const started = await m.send('black', blackReady);
  assert.equal(started.statusCode, 200, started.body);
  const next = started.json().game;
  assert.notEqual(next.id, finished.id);
  assert.equal(next.revision, finished.revision + 2);
  assert.equal(next.seat, 'white');
  assert.equal(started.json().seat, 'white');
  assert.equal(next.state, 'playing');
  assert.equal(next.fen, openingFen);
  assert.equal(next.stake, 1);
  assert.equal(next.nextDoubler, null);
  assert.deepEqual(next.captures, { white: [], black: [] });
  assert.deepEqual(next.names, { white: 'Grace', black: 'Ada' });
  assert.deepEqual(next.match, { id: finished.match.id, target: 15, scoreHalfPoints: { white: 0, black: 4 }, ready: null, result: null });
  assert.equal(next.result, null);
  assert.equal(next.pendingDouble, null);
  assert.equal(next.pendingAutomatic, null);
  assert.equal(next.automaticOutcome, null);
  assert.equal(next.legalMoves.length, 20);
  const replay = await m.send('white', whiteReady);
  assert.equal(replay.statusCode, 200, replay.body);
  assert.equal(replay.json().acceptedRevision, finished.revision + 1);
  assert.equal(replay.json().seat, 'black');
  assert.equal(replay.json().game.id, next.id);
  const stale = await m.send('black', m.action({ id: finished.id, revision: next.revision }, 'move', { from: 'e2', to: 'e4' }));
  assert.equal(stale.statusCode, 409);
  assert.deepEqual(stale.json(), { error: 'staleRevision' });
  assert.deepEqual(await m.lookup('black'), next);
});

const openingMilestoneMoves = 'b1c3 b8c6 g1f3 g8f6 d2d3 a7a6 c1g5 h7h6 e2e3 g7g6 f1e2'.split(' ');
async function openingMilestone(m: Awaited<ReturnType<typeof onlineMatch>>, view: any, white: Color = 'white') {
  const black = white === 'white' ? 'black' : 'white';
  for (const [index, move] of openingMilestoneMoves.entries()) {
    view = await m.act(index % 2 ? black : white, view, 'move', { from: move.slice(0, 2), to: move.slice(2) });
  }
  assert.equal(view.state, 'awaitingAutomatic');
  return view;
}

test('concession keeps the last board and score without resolving or disclosing a private automatic answer, even after queuing again', async t => {
  const m = await onlineMatch(t);
  const paused = await openingMilestone(m, m.game);
  const firstAnswer = m.action(paused, 'answerAutomatic', { answer: 'stop', decisionId: paused.pendingAutomatic.decisionId });
  const committed = await m.send('white', firstAnswer);
  assert.equal(committed.statusCode, 200, committed.body);
  const opponentView = await m.lookup('black');
  assert.equal(opponentView.pendingAutomatic.yourAnswer, null);
  assert.equal(opponentView.result, null);
  assert.deepEqual(opponentView.match.scoreHalfPoints, { white: 0, black: 0 });
  const resign = await m.send('black', m.action(opponentView, 'resign'));
  assert.equal(resign.statusCode, 422);
  const concession = m.action(opponentView, 'leaveMatch');
  const over = await m.send('black', concession);
  assert.equal(over.statusCode, 200, over.body);
  const board = over.json().game;
  assert.equal(board.state, 'matchOver');
  assert.equal(board.fen, paused.fen);
  assert.equal(board.result, null);
  assert.equal(board.automaticOutcome, null);
  assert.equal(board.pendingAutomatic, null);
  assert.deepEqual(board.match, { ...paused.match, result: { winner: 'white', reason: 'concession' } });
  const late = await m.send('black', m.action(board, 'answerAutomatic', { answer: 'continue', decisionId: paused.pendingAutomatic.decisionId }));
  assert.equal(late.statusCode, 409);
  assert.deepEqual(late.json(), { error: 'staleRevision' });
  const rejoined = await join(m.app(), m.players.black.token);
  assert.equal(rejoined.status, 200);
  assert.notEqual(rejoined.body.game.match.id, board.match.id);
  await m.restart();
  const other = await m.lookup('white');
  assert.deepEqual(other, { ...board, seat: 'white' });
  assert.equal((await m.lookup('black')).match.id, rejoined.body.game.match.id);
  const replayAnswer = await m.send('white', firstAnswer);
  assert.equal(replayAnswer.statusCode, 200, replayAnswer.body);
  assert.deepEqual(replayAnswer.json().game, other);
  const retry = await m.send('black', concession);
  assert.equal(retry.statusCode, 200, retry.body);
  assert.deepEqual(retry.json(), over.json());
  const alsoRejoined = await join(m.app(), m.players.white.token);
  assert.equal(alsoRejoined.status, 200);
  assert.equal(alsoRejoined.body.game.match.id, rejoined.body.game.match.id);
});

async function bothStop(m: Awaited<ReturnType<typeof onlineMatch>>, paused: GameIdentity & { pendingAutomatic: { decisionId: string } }, white: Color) {
  const action = () => m.action(paused, 'answerAutomatic', { answer: 'stop', decisionId: paused.pendingAutomatic.decisionId });
  const replies = await Promise.all([m.send(white, action()), m.send(white === 'white' ? 'black' : 'white', action())]);
  for (const reply of replies) assert.equal(reply.statusCode, 200, reply.body);
  return m.lookup(white);
}

async function doubleTo(m: Awaited<ReturnType<typeof onlineMatch>>, view: GameIdentity, white: Color, stake: number) {
  const black = white === 'white' ? 'black' : 'white';
  const moves = ['a2a3', 'b7b6', 'h2h3', 'e7e6'];
  for (let i = 0; 2 ** i < stake; i++) {
    if (i > 0) view = await m.act(i % 2 ? white : black, view, 'move', { from: moves[i - 1].slice(0, 2), to: moves[i - 1].slice(2) });
    view = await m.act(i % 2 ? black : white, view, 'offerDouble');
    view = await m.act(i % 2 ? white : black, view, 'take');
  }
  return view;
}

test('simultaneous readiness starts one game; a later draw that puts both Players past the target ties the match', async t => {
  const m = await onlineMatch(t);
  const draw = await bothStop(m, await openingMilestone(m, m.game), 'white');
  assert.deepEqual(draw.result, { winner: null, reason: 'bothStopped', awardHalfPoints: { white: 1, black: 1 } });
  assert.deepEqual(draw.match.scoreHalfPoints, { white: 1, black: 1 });
  const ready = await Promise.all([m.send('white', m.action(draw, 'nextGame')), m.send('black', m.action(draw, 'nextGame'))]);
  for (const reply of ready) assert.equal(reply.statusCode, 200, reply.body);
  assert.deepEqual(ready.map(reply => reply.json().game.state).sort(), ['betweenGames', 'playing']);
  const next = await m.lookup('black');
  assert.equal(next.revision, draw.revision + 2);
  assert.equal(next.automaticOutcome, null);
  const doubled = await doubleTo(m, next, 'black', 32);
  const over = await bothStop(m, await openingMilestone(m, doubled, 'black'), 'black');
  assert.equal(over.state, 'matchOver');
  assert.deepEqual(over.match.scoreHalfPoints, { white: 33, black: 33 });
  assert.deepEqual(over.match.result, { winner: null, reason: 'targetReached' });
  assert.equal(over.match.ready, null);
  assert.deepEqual((await m.lookup('white')).match, over.match);
  const noNext = await m.send('white', m.action(over, 'nextGame'));
  assert.equal(noNext.statusCode, 422);
});

test('a game award can overshoot 15 and fixes a winning match result that concession cannot change', async t => {
  const m = await onlineMatch(t);
  const doubled = await doubleTo(m, m.game, 'white', 16);
  const over = await m.act('black', doubled, 'resign');
  assert.equal(over.state, 'matchOver');
  assert.deepEqual(over.match.scoreHalfPoints, { white: 32, black: 0 });
  assert.deepEqual(over.match.result, { winner: 'white', reason: 'targetReached' });
  const noLeave = await m.send('white', m.action(over, 'leaveMatch'));
  assert.equal(noLeave.statusCode, 422);
  assert.deepEqual(await m.lookup('white'), { ...over, seat: 'white' });
});

for (const phase of ['playing', 'awaitingDouble', 'betweenGames'] as const) {
  test(`Leave match works for either Player in ${phase} without adding a game award`, async t => {
    const m = await onlineMatch(t);
    const view = phase === 'playing' ? m.game : await m.act('white', m.game, phase === 'awaitingDouble' ? 'offerDouble' : 'resign');
    assert.equal(view.state, phase);
    if (phase !== 'playing') {
      const forbidden = await m.send('white', m.action(view, 'resign'));
      assert.equal(forbidden.statusCode, 422);
    }
    const actions = await Promise.all([m.send('black', m.action(view, 'leaveMatch')), m.send('white', m.action(view, 'leaveMatch'))]);
    const accepted = actions.find(reply => reply.statusCode === 200);
    assert.ok(accepted);
    assert.deepEqual(actions.map(reply => reply.statusCode).sort(), [200, 409]);
    const over = accepted.json().game;
    assert.equal(over.state, 'matchOver');
    assert.equal(over.fen, view.fen);
    assert.equal(over.pendingDouble, null);
    assert.deepEqual(over.result, view.result);
    assert.deepEqual(over.match.scoreHalfPoints, view.match.scoreHalfPoints);
    assert.deepEqual(over.match.result, { winner: over.seat === 'white' ? 'black' : 'white', reason: 'concession' });
    assert.equal(over.match.ready, null);
  });
}

test('exactly 15 points ends the match after the same Player wins from alternating colours', async t => {
  const m = await onlineMatch(t);
  let view = m.game;
  for (const [index, stake] of [1, 2, 4, 8].entries()) {
    const winnerSeat = index % 2 === 0 ? 'white' : 'black';
    view = await doubleTo(m, view, winnerSeat, stake);
    if (stake === 1) view = await m.act('white', view, 'move', { from: 'e2', to: 'e4' });
    view = await m.act('black', view, 'resign');
    assert.equal(view.match.scoreHalfPoints[winnerSeat], [2, 6, 14, 30][index]);
    if (stake < 8) {
      assert.equal(view.state, 'betweenGames');
      view = await m.act('white', view, 'nextGame');
      view = await m.act('black', view, 'nextGame');
    }
  }
  assert.equal(view.state, 'matchOver');
  assert.deepEqual(view.match.result, { winner: 'black', reason: 'targetReached' });
  assert.deepEqual(view.match.scoreHalfPoints, { white: 0, black: 30 });
});
