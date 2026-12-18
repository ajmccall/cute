import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { randomUUID } from 'node:crypto';
import http from 'node:http';
import { Chess } from 'chess.js';
import { createServer } from '../src/server.js';
import { createTestGoogle, type TestGoogle } from '../test-support/google.js';
import { playableGame, auth } from '../test-support/players.js';

type Who = 'ada' | 'grace';
type DrawMatch = { dir: string; db: string; app: ReturnType<typeof createServer>; google: TestGoogle; ada: string; grace: string };
const promotions: Record<string, string> = { q: 'queen', r: 'rook', b: 'bishop', n: 'knight' };
const openingFen = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';
const fenAfter = (...moves: Array<{ from: string; to: string; promotion?: string }>) => {
  const chess = new Chess();
  for (const move of moves) chess.move(move);
  return chess.fen();
};

async function provision(clock?: () => number): Promise<DrawMatch> {
  const dir = mkdtempSync(join(tmpdir(), 'draw-')), db = join(dir, 'db'), google = createTestGoogle();
  const app = createServer(db, clock, undefined, google.verifier);
  const { white, black } = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
  return { dir, db, app, google, ada: white.token, grace: black.token };
}
const token = (m: DrawMatch, who: Who) => who === 'ada' ? m.ada : m.grace;
const close = async (m: DrawMatch) => { await m.app.close(); rmSync(m.dir, { recursive: true, force: true }); };
const restart = async (m: DrawMatch, clock?: () => number) => { await m.app.close(); m.app = createServer(m.db, clock, undefined, m.google.verifier); };
const read = async (m: DrawMatch, who: Who) => {
  const reply = await m.app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(token(m, who)) });
  assert.equal(reply.statusCode, 200, reply.body);
  return reply.json().game;
};
const submit = async (m: DrawMatch, who: Who, body: Record<string, unknown>, options: { view?: any; actionId?: string } = {}) => {
  const view = options.view ?? await read(m, who);
  const actionId = options.actionId ?? randomUUID();
  const reply = await m.app.inject({
    method: 'POST', url: '/v1/me/game/actions', headers: auth(token(m, who)),
    payload: { actionId, gameId: view.id, expectedRevision: view.revision, ...body },
  });
  return { reply, actionId, view };
};
const commit = async (m: DrawMatch, who: Who, body: Record<string, unknown>, options: { view?: any; actionId?: string } = {}) => {
  const { reply, actionId, view } = await submit(m, who, body, options);
  assert.equal(reply.statusCode, 200, reply.body);
  return { body: reply.json(), actionId, view };
};
const act = async (m: DrawMatch, who: Who, body: Record<string, unknown>, options: { view?: any; actionId?: string } = {}) => (await commit(m, who, body, options)).body;
const moveBody = (squares: string) => ({
  kind: 'move', from: squares.slice(0, 2), to: squares.slice(2, 4),
  ...(squares.length > 4 ? { promotion: promotions[squares[4]] } : {}),
});
const queueBody = (squares: string) => ({ ...moveBody(squares), kind: 'queueMove' });
const other = (who: Who): Who => who === 'ada' ? 'grace' : 'ada';
const whiteSeat = async (m: DrawMatch): Promise<Who> => (await read(m, 'ada')).seat === 'white' ? 'ada' : 'grace';
// Play alternating legal moves from White, asserting each commits without an automatic decision.
async function playLine(m: DrawMatch, plies: string[]): Promise<any> {
  const white = await whiteSeat(m);
  for (const [index, squares] of plies.entries()) {
    const game = await act(m, index % 2 ? other(white) : white, moveBody(squares));
    assert.equal(game.game.state, 'playing', `ply ${index + 1} ${squares} left ${game.game.state}`);
  }
  return read(m, 'ada');
}
const openingPrefix = 'b1c3 b8c6 g1f3 g8f6 d2d3 a7a6 c1g5 h7h6 e2e3 g7g6'.split(' ');
// Black's mating move f2g1 on ply 38 follows the first 37 plies without meeting a milestone.
const matePrefix = 'c2c3 g8f6 a2a3 b7b6 d1b3 d7d6 b3a2 e8d7 a2f7 c7c6 f7g7 f8g7 e2e4 f6e4 a3a4 e4c3 b2c3 e7e5 d2d4 d8g8 d4e5 g7e5 c1h6 e5c3 b1c3 g8e8 f1e2 h8g8 h2h4 e8e7 h1h3 g8g2 h3h2 e7h4 e2f3 h4f2 e1d1'.split(' ');
// White's b7xa8=Q promotion is legal on White's fifth move.
const promotionPrefix = 'e2e4 d7d5 e4d5 b8c6 d5c6 g8f6 c6b7 e7e6'.split(' ');

test('only the seat on move can offer a draw once that turn, and the offer opens without changing the board, turn, stake or score', async () => {
  const m = await provision();
  try {
    const before = await read(m, 'ada');
    assert.equal(before.state, 'playing');
    assert.equal(before.fen, openingFen);
    assert.equal(before.offerDrawAvailable, true);
    assert.equal(before.pendingDraw, null);
    assert.equal(before.queuedMove, null);
    assert.equal((await read(m, 'grace')).offerDrawAvailable, false, 'the seat not on move cannot offer');

    const refused = await submit(m, 'grace', { kind: 'offerDraw' });
    assert.equal(refused.reply.statusCode, 422);
    assert.deepEqual(refused.reply.json(), { error: 'actionNotAllowed' });
    assert.equal((await read(m, 'ada')).revision, before.revision);

    const offered = await act(m, 'ada', { kind: 'offerDraw' });
    assert.equal(offered.acceptedRevision, before.revision + 1);
    const view = offered.game;
    assert.equal(view.seat, 'white');
    assert.equal(view.state, 'awaitingDraw');
    assert.deepEqual(view.pendingDraw, { offerer: 'white', responder: 'black' });
    assert.equal(view.fen, openingFen);
    assert.equal(view.stake, 1);
    assert.deepEqual(view.captures, { white: [], black: [] });
    assert.deepEqual(view.match.scoreHalfPoints, { white: 0, black: 0 });
    assert.equal(view.nextDoubler, null);
    assert.equal(view.pendingDouble, null);
    assert.equal(view.result, null);
    assert.equal(view.queuedMove, null);
    assert.equal(view.offerDrawAvailable, false);
    assert.equal(view.legalMoves.length, 20, 'the offerer can still choose a move to queue');

    const recipient = await read(m, 'grace');
    assert.equal(recipient.seat, 'black');
    assert.equal(recipient.state, 'awaitingDraw');
    assert.deepEqual(recipient.pendingDraw, { offerer: 'white', responder: 'black' });
    assert.equal(recipient.fen, openingFen);
    assert.deepEqual(recipient.legalMoves, []);
    assert.equal(recipient.queuedMove, null);
    assert.equal(recipient.offerDrawAvailable, false);

    const again = await submit(m, 'ada', { kind: 'offerDraw' });
    assert.equal(again.reply.statusCode, 422);
    assert.deepEqual(again.reply.json(), { error: 'actionNotAllowed' });
  } finally { await close(m); }
});

test('no draw offer is allowed during either pending double, between games or when waiting', async () => {
  for (const phase of ['awaitingDouble', 'awaitingAutomatic', 'betweenGames'] as const) {
    const m = await provision();
    try {
      let view: any;
      if (phase === 'awaitingDouble') {
        view = (await act(m, 'ada', { kind: 'offerDouble' })).game;
      } else if (phase === 'awaitingAutomatic') {
        await playLine(m, openingPrefix);
        view = (await act(m, 'ada', moveBody('f1e2'))).game;
        assert.equal(view.state, 'awaitingAutomatic');
      } else {
        view = (await act(m, 'ada', { kind: 'resign' })).game;
        assert.equal(view.state, 'betweenGames');
      }
      assert.equal(view.state, phase);
      assert.equal(view.offerDrawAvailable, false);
      for (const who of ['ada', 'grace'] as const) {
        const refused = await submit(m, who, { kind: 'offerDraw' });
        assert.equal(refused.reply.statusCode, 422, `${phase} ${who}: ${refused.reply.body}`);
        assert.deepEqual(refused.reply.json(), { error: 'actionNotAllowed' });
      }
    } finally { await close(m); }
  }
});

test('while awaiting a draw answer neither seat can move, use the cube, resign, offer again or answer an automatic decision', async () => {
  const m = await provision();
  try {
    const offered = await commit(m, 'ada', { kind: 'offerDraw' });
    const response = await commit(m, 'ada', queueBody('e2e4'));
    assert.equal(response.body.game.state, 'awaitingDraw');
    const forbidden: Array<[Record<string, unknown>, string, number, string]> = [
      [moveBody('e2e4'), 'offerer move', 422, 'actionNotAllowed'],
      [moveBody('e7e5'), 'responder move', 422, 'actionNotAllowed'],
      [{ kind: 'offerDouble' }, 'offerer double', 422, 'actionNotAllowed'],
      [{ kind: 'offerDouble' }, 'responder double', 422, 'actionNotAllowed'],
      [{ kind: 'take' }, 'offerer take', 422, 'actionNotAllowed'],
      [{ kind: 'take' }, 'responder take', 422, 'actionNotAllowed'],
      [{ kind: 'decline' }, 'offerer decline double', 422, 'actionNotAllowed'],
      [{ kind: 'decline' }, 'responder decline double', 422, 'actionNotAllowed'],
      [{ kind: 'resign' }, 'offerer resign', 422, 'actionNotAllowed'],
      [{ kind: 'resign' }, 'responder resign', 422, 'actionNotAllowed'],
      [{ kind: 'offerDraw' }, 'offerer offer again', 422, 'actionNotAllowed'],
      [{ kind: 'offerDraw' }, 'responder offer draw', 422, 'actionNotAllowed'],
      [{ kind: 'answerAutomatic', decisionId: randomUUID(), answer: 'continue' }, 'offerer automatic answer', 409, 'staleRevision'],
      [{ kind: 'answerAutomatic', decisionId: randomUUID(), answer: 'continue' }, 'responder automatic answer', 409, 'staleRevision'],
      [{ kind: 'nextGame' }, 'offerer next game', 422, 'actionNotAllowed'],
      [{ kind: 'nextGame' }, 'responder next game', 422, 'actionNotAllowed'],
    ];
    for (const [body, label, status, error] of forbidden) {
      for (const who of ['ada', 'grace'] as const) {
        const refused = await submit(m, who, body);
        assert.equal(refused.reply.statusCode, status, `${label} ${who}: ${refused.reply.body}`);
        assert.deepEqual(refused.reply.json(), { error }, `${label} ${who}`);
      }
    }
    const view = await read(m, 'ada');
    assert.equal(view.state, 'awaitingDraw');
    assert.equal(view.revision, offered.body.acceptedRevision);
    assert.equal(view.fen, openingFen);
    assert.equal(view.pendingDouble, null);
    assert.equal(view.result, null);
    assert.deepEqual(view.queuedMove, { from: 'e2', to: 'e4' });
    assert.deepEqual(view.pendingDraw, { offerer: 'white', responder: 'black' });
    assert.deepEqual(view.match.scoreHalfPoints, { white: 0, black: 0 });
  } finally { await close(m); }
});

test('the offerer queues one legal move privately without changing the recipient\u2019s reads, action replies or retries', async () => {
  const m = await provision();
  try {
    const adaMove = await commit(m, 'ada', moveBody('e2e4'));
    const graceMove = await commit(m, 'grace', moveBody('e7e5'));
    assert.equal(adaMove.body.seat, 'white');
    assert.equal(graceMove.body.seat, 'black');
    const offered = await commit(m, 'ada', { kind: 'offerDraw' });
    const offerRevision = offered.body.acceptedRevision;
    assert.ok(offered.body.game.legalMoves.some((legal: any) => legal.from === 'g1' && legal.to === 'f3'));

    const recipientBefore = await read(m, 'grace');
    const retryRequest = { actionId: graceMove.actionId, view: graceMove.view };
    const retryBefore = await submit(m, 'grace', moveBody('e7e5'), retryRequest);
    assert.equal(retryBefore.reply.statusCode, 200, retryBefore.reply.body);
    const retryBeforeBody = retryBefore.reply.json();
    const rejectedBefore = await submit(m, 'grace', moveBody('d7d5'));
    assert.equal(rejectedBefore.reply.statusCode, 422);

    const queued = await commit(m, 'ada', queueBody('g1f3'));
    assert.equal(queued.body.acceptedRevision, offerRevision, 'the private queue keeps the shared revision');
    assert.equal(queued.body.game.revision, offerRevision);
    assert.equal(queued.body.game.state, 'awaitingDraw');
    assert.deepEqual(queued.body.game.pendingDraw, { offerer: 'white', responder: 'black' });
    assert.deepEqual(queued.body.game.queuedMove, { from: 'g1', to: 'f3' });
    assert.equal(queued.body.game.fen, offered.body.game.fen);
    assert.deepEqual(queued.body.game.captures, { white: [], black: [] });
    assert.deepEqual(queued.body.game.match.scoreHalfPoints, { white: 0, black: 0 });
    assert.equal(queued.body.game.stake, 1);
    assert.deepEqual(queued.body.game.legalMoves, []);

    const recipientAfter = await read(m, 'grace');
    assert.deepEqual(recipientAfter, recipientBefore, 'the responder\u2019s read is identical before and after the queue');
    assert.equal(recipientAfter.queuedMove, null);
    const retryAfter = await submit(m, 'grace', moveBody('e7e5'), retryRequest);
    assert.equal(retryAfter.reply.statusCode, 200, retryAfter.reply.body);
    assert.deepEqual(retryAfter.reply.json(), retryBeforeBody, 'the responder\u2019s action retry discloses nothing');
    const rejectedAfter = await submit(m, 'grace', moveBody('d7d5'));
    assert.equal(rejectedAfter.reply.statusCode, 422);
    assert.deepEqual(rejectedAfter.reply.json(), rejectedBefore.reply.json());

    const retriedQueue = await submit(m, 'ada', queueBody('g1f3'), { actionId: queued.actionId });
    assert.equal(retriedQueue.reply.statusCode, 200, retriedQueue.reply.body);
    assert.deepEqual(retriedQueue.reply.json(), queued.body, 'an exact queue retry replays the private confirmation');
    const reusedQueue = await submit(m, 'ada', queueBody('b1c3'), { actionId: queued.actionId });
    assert.equal(reusedQueue.reply.statusCode, 409);
    assert.deepEqual(reusedQueue.reply.json(), { error: 'actionIdReused' });

    const replacement = await submit(m, 'ada', queueBody('b1c3'));
    assert.equal(replacement.reply.statusCode, 422);
    assert.deepEqual(replacement.reply.json(), { error: 'actionNotAllowed' });
    const responderQueue = await submit(m, 'grace', queueBody('e2e4'));
    assert.equal(responderQueue.reply.statusCode, 422);
    assert.deepEqual(responderQueue.reply.json(), { error: 'actionNotAllowed' });
    const illegalQueue = await submit(m, 'ada', queueBody('e2e5'));
    assert.equal(illegalQueue.reply.statusCode, 422);
    assert.deepEqual(illegalQueue.reply.json(), { error: 'actionNotAllowed' });
  } finally { await close(m); }
});

test('the recipient answers from the pre-queue view: an accepted draw splits the stake of one without playing the queued move', async () => {
  const m = await provision();
  try {
    const offered = await commit(m, 'ada', { kind: 'offerDraw' });
    const preQueue = await read(m, 'grace');
    const queued = await commit(m, 'ada', queueBody('g1f3'));
    assert.deepEqual(queued.body.game.legalMoves, []);

    const accepted = await commit(m, 'grace', { kind: 'acceptDraw' }, { view: preQueue });
    assert.equal(accepted.body.game.revision, offered.body.acceptedRevision + 1);
    assert.equal(accepted.body.game.state, 'betweenGames');
    assert.equal(accepted.body.game.fen, openingFen, 'the queued move is not played');
    assert.deepEqual(accepted.body.game.captures, { white: [], black: [] });
    assert.equal(accepted.body.game.stake, 1);
    assert.deepEqual(accepted.body.game.result, { winner: null, reason: 'agreedDraw', awardHalfPoints: { white: 1, black: 1 } });
    assert.deepEqual(accepted.body.game.match, {
      id: offered.body.game.match.id, target: 15, scoreHalfPoints: { white: 1, black: 1 },
      ready: { white: false, black: false }, result: null,
    });
    assert.equal(accepted.body.game.pendingDraw, null);
    assert.equal(accepted.body.game.queuedMove, null);
    assert.equal(accepted.body.game.pendingAutomatic, null);
    assert.equal(accepted.body.game.automaticOutcome, null);
    assert.deepEqual(accepted.body.game.legalMoves, []);
    assert.equal(accepted.body.game.offerDrawAvailable, false);

    const offerer = await read(m, 'ada');
    assert.deepEqual(offerer, { ...accepted.body.game, seat: 'white' });
    assert.equal(offerer.queuedMove, null, 'the queued move is discarded without disclosure');
  } finally { await close(m); }
});

test('declining without a queued move leaves the offerer on move without a second offer that turn, and the next turn can offer again', async () => {
  const m = await provision();
  try {
    const offered = await commit(m, 'ada', { kind: 'offerDraw' });
    const offererDecline = await submit(m, 'ada', { kind: 'declineDraw' });
    assert.equal(offererDecline.reply.statusCode, 422);
    assert.deepEqual(offererDecline.reply.json(), { error: 'actionNotAllowed' });
    const offererAccept = await submit(m, 'ada', { kind: 'acceptDraw' });
    assert.equal(offererAccept.reply.statusCode, 422);
    assert.deepEqual(offererAccept.reply.json(), { error: 'actionNotAllowed' });

    const declined = await commit(m, 'grace', { kind: 'declineDraw' });
    assert.equal(declined.body.game.revision, offered.body.acceptedRevision + 1);
    assert.equal(declined.body.game.state, 'playing');
    assert.equal(declined.body.game.fen, openingFen);
    assert.equal(declined.body.game.pendingDraw, null);
    assert.equal(declined.body.game.queuedMove, null);
    assert.equal(declined.body.game.result, null);
    assert.deepEqual(declined.body.game.match.scoreHalfPoints, { white: 0, black: 0 });
    assert.deepEqual(declined.body.game.legalMoves, []);
    assert.equal(declined.body.game.offerDrawAvailable, false);

    const offerer = await read(m, 'ada');
    assert.equal(offerer.state, 'playing');
    assert.equal(offerer.legalMoves.length, 20, 'the offerer is still on move');
    assert.equal(offerer.offerDrawAvailable, false, 'the offer is used for this turn');
    const secondOffer = await submit(m, 'ada', { kind: 'offerDraw' });
    assert.equal(secondOffer.reply.statusCode, 422);
    assert.deepEqual(secondOffer.reply.json(), { error: 'actionNotAllowed' });

    const moved = await commit(m, 'ada', moveBody('e2e4'));
    assert.equal(moved.body.game.state, 'playing');
    assert.equal(moved.body.game.fen, fenAfter({ from: 'e2', to: 'e4' }));
    const responder = await read(m, 'grace');
    assert.equal(responder.offerDrawAvailable, true, 'a new turn restores the offer');
    const offeredAgain = await commit(m, 'grace', { kind: 'offerDraw' });
    assert.equal(offeredAgain.body.game.state, 'awaitingDraw');
    assert.deepEqual(offeredAgain.body.game.pendingDraw, { offerer: 'black', responder: 'white' });
    const blackQueued = await commit(m, 'grace', queueBody('e7e5'));
    assert.deepEqual(blackQueued.body.game.queuedMove, { from: 'e7', to: 'e5' });
    const whiteDeclined = await commit(m, 'ada', { kind: 'declineDraw' });
    assert.equal(whiteDeclined.body.game.state, 'playing');
    assert.equal(whiteDeclined.body.game.fen, fenAfter({ from: 'e2', to: 'e4' }, { from: 'e7', to: 'e5' }), 'the black queued move played on decline');
    assert.equal(whiteDeclined.body.game.pendingDraw, null);
    assert.equal(whiteDeclined.body.game.queuedMove, null);
  } finally { await close(m); }
});

test('declining with a queued move plays it once with its capture and advances the turn to the responder', async () => {
  const m = await provision();
  try {
    await playLine(m, ['e2e4', 'd7d5']);
    const offered = await commit(m, 'ada', { kind: 'offerDraw' });
    const preQueue = await read(m, 'grace');
    assert.equal(await m.app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(token(m, 'ada')) }).then(reply => reply.json().game.queuedMove), null);
    await commit(m, 'ada', queueBody('e4d5'));

    const declined = await commit(m, 'grace', { kind: 'declineDraw' }, { view: preQueue });
    const board = declined.body.game;
    assert.equal(board.revision, offered.body.acceptedRevision + 1);
    assert.equal(board.state, 'playing');
    assert.equal(board.fen, fenAfter({ from: 'e2', to: 'e4' }, { from: 'd7', to: 'd5' }, { from: 'e4', to: 'd5' }));
    assert.deepEqual(board.captures, { white: ['pawn'], black: [] });
    assert.equal(board.stake, 1);
    assert.deepEqual(board.match.scoreHalfPoints, { white: 0, black: 0 });
    assert.equal(board.pendingDraw, null);
    assert.equal(board.queuedMove, null);
    assert.equal(board.result, null);
    assert.ok(board.legalMoves.length > 0, 'the responder is on move');
    assert.equal(board.offerDrawAvailable, true);

    const retried = await submit(m, 'grace', { kind: 'declineDraw' }, { actionId: declined.actionId, view: preQueue });
    assert.equal(retried.reply.statusCode, 200, retried.reply.body);
    assert.equal(retried.reply.json().acceptedRevision, board.revision);
    assert.deepEqual(retried.reply.json().game, board, 'a retried decline applies no second move');
    const offerer = await read(m, 'ada');
    assert.equal(offerer.fen, board.fen);
    assert.deepEqual(offerer.captures, { white: ['pawn'], black: [] });
    assert.deepEqual(offerer.legalMoves, []);
    assert.equal(offerer.queuedMove, null);
  } finally { await close(m); }
});

test('a queued promotion requires its promotion choice and plays the chosen piece on decline', async () => {
  const m = await provision();
  try {
    await playLine(m, promotionPrefix);
    const offered = await commit(m, 'ada', { kind: 'offerDraw' });
    const withoutChoice = await submit(m, 'ada', { kind: 'queueMove', from: 'b7', to: 'a8' });
    assert.equal(withoutChoice.reply.statusCode, 422);
    assert.deepEqual(withoutChoice.reply.json(), { error: 'actionNotAllowed' });
    const queued = await commit(m, 'ada', queueBody('b7a8q'));
    assert.equal(queued.body.game.revision, offered.body.acceptedRevision);
    assert.deepEqual(queued.body.game.queuedMove, { from: 'b7', to: 'a8', promotion: 'queen' });
    assert.equal(new Chess(queued.body.game.fen).get('a8')?.type, 'r', 'the board still shows the pawn and rook before decline');

    const declined = await commit(m, 'grace', { kind: 'declineDraw' });
    const board = declined.body.game;
    assert.equal(board.state, 'playing');
    assert.equal(board.pendingAutomatic, null, 'the promotion does not meet a milestone here');
    assert.equal(board.automaticOutcome, null);
    assert.equal(board.result, null);
    assert.deepEqual(new Chess(board.fen).get('a8'), { type: 'q', color: 'w' });
    assert.deepEqual(board.captures, { white: ['pawn', 'knight', 'pawn', 'rook'], black: [] });
    assert.equal(board.queuedMove, null);
    assert.equal(board.pendingDraw, null);
    assert.ok(board.legalMoves.length > 0, 'Black is on move after the released promotion');
  } finally { await close(m); }
});

test('a released queued move that checkmates ends the game with the chess award and score once', async () => {
  const m = await provision();
  try {
    await playLine(m, matePrefix);
    await commit(m, 'grace', { kind: 'offerDraw' });
    const preQueue = await read(m, 'ada');
    const queued = await commit(m, 'grace', queueBody('f2g1'));
    assert.deepEqual(queued.body.game.queuedMove, { from: 'f2', to: 'g1' });
    const declined = await commit(m, 'ada', { kind: 'declineDraw' }, { view: preQueue });
    const board = declined.body.game;
    assert.equal(board.seat, 'white');
    assert.equal(board.state, 'betweenGames');
    assert.deepEqual(board.result, { winner: 'black', reason: 'checkmate', awardHalfPoints: { white: 0, black: 2 } });
    assert.deepEqual(board.match.scoreHalfPoints, { white: 0, black: 2 });
    assert.deepEqual(board.match.ready, { white: false, black: false });
    assert.equal(board.match.result, null);
    assert.equal(board.pendingDraw, null);
    assert.equal(board.queuedMove, null);
    assert.equal(board.pendingAutomatic, null);
    assert.equal(board.automaticOutcome, null);
    assert.deepEqual(board.legalMoves, []);
    assert.equal(board.offerDrawAvailable, false);
    const retried = await submit(m, 'ada', { kind: 'declineDraw' }, { actionId: declined.actionId, view: preQueue });
    assert.equal(retried.reply.statusCode, 200, retried.reply.body);
    assert.deepEqual(retried.reply.json().game, board, 'a retried decline never awards the game twice');
    assert.deepEqual(await read(m, 'grace'), { ...board, seat: 'black' });
  } finally { await close(m); }
});

test('a released queued move that meets a milestone commits the move and shows a separate automatic decision', async () => {
  const m = await provision();
  try {
    await playLine(m, openingPrefix);
    const offered = await commit(m, 'ada', { kind: 'offerDraw' });
    const preQueue = await read(m, 'grace');
    await commit(m, 'ada', queueBody('f1e2'));
    const declined = await commit(m, 'grace', { kind: 'declineDraw' }, { view: preQueue });
    const board = declined.body.game;
    const afterMove = fenAfter(...openingPrefix.map(squares => ({ from: squares.slice(0, 2), to: squares.slice(2) })), { from: 'f1', to: 'e2' });
    assert.equal(board.revision, offered.body.acceptedRevision + 1);
    assert.equal(board.state, 'awaitingAutomatic');
    assert.equal(board.fen, afterMove);
    assert.equal(board.stake, 1);
    assert.equal(board.result, null);
    assert.equal(board.pendingDraw, null);
    assert.equal(board.queuedMove, null);
    assert.equal(board.automaticOutcome, null, 'no draw notice precedes the automatic decision');
    assert.deepEqual(board.legalMoves, []);
    assert.equal(board.offerDrawAvailable, false);
    assert.equal(board.pendingAutomatic.currentStake, 1);
    assert.equal(board.pendingAutomatic.proposedStake, 2);
    assert.equal(board.pendingAutomatic.yourAnswer, null);

    const decisionId = board.pendingAutomatic.decisionId;
    const whiteContinued = await commit(m, 'ada', { kind: 'answerAutomatic', decisionId, answer: 'continue' });
    assert.equal(whiteContinued.body.game.state, 'awaitingAutomatic');
    const blackContinued = await commit(m, 'grace', { kind: 'answerAutomatic', decisionId, answer: 'continue' });
    assert.equal(blackContinued.body.game.state, 'playing');
    assert.equal(blackContinued.body.game.stake, 2);
    assert.equal(blackContinued.body.game.fen, afterMove);
    assert.deepEqual(blackContinued.body.game.automaticOutcome, { decisionId, currentStake: 1, proposedStake: 2, choices: { white: 'continue', black: 'continue' }, outcome: 'bothContinued' });
    const blackView = await read(m, 'grace');
    assert.equal(blackView.offerDrawAvailable, true, 'Black is on move after the resolved decision');
    assert.equal((await read(m, 'ada')).offerDrawAvailable, false);
  } finally { await close(m); }
});

test('an agreed draw awards half the current stake, and a stake-of-64 draw ends the match at the target', async () => {
  const doubled = await provision();
  try {
    await commit(doubled, 'ada', { kind: 'offerDouble' });
    const taken = await commit(doubled, 'grace', { kind: 'take' });
    assert.equal(taken.body.game.stake, 2);
    const offered = await commit(doubled, 'ada', { kind: 'offerDraw' });
    assert.equal(offered.body.game.stake, 2);
    const accepted = await commit(doubled, 'grace', { kind: 'acceptDraw' });
    assert.deepEqual(accepted.body.game.result, { winner: null, reason: 'agreedDraw', awardHalfPoints: { white: 2, black: 2 } });
    assert.deepEqual(accepted.body.game.match.scoreHalfPoints, { white: 2, black: 2 });
    assert.equal(accepted.body.game.state, 'betweenGames');
  } finally { await close(doubled); }

  const big = await provision();
  try {
    const steps: Array<[Who, Who, string | null]> = [
      ['ada', 'grace', 'e2e4'],
      ['grace', 'ada', 'e7e5'],
      ['ada', 'grace', 'g1f3'],
      ['grace', 'ada', 'g8f6'],
      ['ada', 'grace', 'b1c3'],
      ['grace', 'ada', null],
    ];
    let stake = 1;
    for (const [offerer, responder, squares] of steps) {
      await commit(big, offerer, { kind: 'offerDouble' });
      const taken = await commit(big, responder, { kind: 'take' });
      stake *= 2;
      assert.equal(taken.body.game.stake, stake);
      if (squares) {
        const moved = await commit(big, offerer, moveBody(squares));
        assert.equal(moved.body.game.state, 'playing');
      }
    }
    assert.equal(stake, 64);
    const offered = await commit(big, 'grace', { kind: 'offerDraw' });
    assert.equal(offered.body.game.stake, 64);
    const accepted = await commit(big, 'ada', { kind: 'acceptDraw' });
    const board = accepted.body.game;
    assert.equal(board.state, 'matchOver');
    assert.deepEqual(board.result, { winner: null, reason: 'agreedDraw', awardHalfPoints: { white: 64, black: 64 } });
    assert.deepEqual(board.match.scoreHalfPoints, { white: 64, black: 64 });
    assert.deepEqual(board.match.result, { winner: null, reason: 'targetReached' });
    assert.equal(board.match.ready, null);
    assert.deepEqual(board.legalMoves, []);
    assert.equal(board.pendingDraw, null);
    assert.equal(board.queuedMove, null);
  } finally { await close(big); }
});

test('Leave match with a draw offer and queued move pending concedes without playing or revealing the move or awarding the game', async () => {
  for (const leaver of ['ada', 'grace'] as const) {
    const m = await provision();
    try {
      await commit(m, 'ada', { kind: 'offerDraw' });
      const queued = await commit(m, 'ada', queueBody('e2e4'));
      const concession = await commit(m, leaver, { kind: 'leaveMatch' });
      const board = concession.body.game;
      assert.equal(board.state, 'matchOver', leaver);
      assert.equal(board.fen, openingFen, `${leaver}: the queued move is not played`);
      assert.equal(board.result, null, 'an unfinished game has no award');
      assert.deepEqual(board.match.scoreHalfPoints, { white: 0, black: 0 });
      assert.deepEqual(board.match.result, { winner: leaver === 'ada' ? 'black' : 'white', reason: 'concession' });
      assert.equal(board.match.ready, null);
      assert.equal(board.pendingDraw, null);
      assert.equal(board.queuedMove, null);
      assert.equal(board.pendingAutomatic, null);
      assert.deepEqual(board.legalMoves, []);
      const observer = other(leaver);
      assert.deepEqual(await read(m, observer), { ...board, seat: observer === 'ada' ? 'white' : 'black' }, 'the queued move is not revealed');
      const late = await submit(m, 'ada', queueBody('e2e4'), { view: queued.view });
      assert.equal(late.reply.statusCode, 409, late.reply.body);
      assert.deepEqual(late.reply.json(), { error: 'staleRevision' });
      const retried = await submit(m, leaver, { kind: 'leaveMatch' }, { actionId: concession.actionId, view: concession.view });
      assert.equal(retried.reply.statusCode, 200, retried.reply.body);
      assert.deepEqual(retried.reply.json().game, board);
    } finally { await close(m); }
  }
});

test('a late queue request after decline is rejected and never plays as an ordinary move', async () => {
  const m = await provision();
  try {
    await commit(m, 'ada', { kind: 'offerDraw' });
    const offererView = await read(m, 'ada');
    const declined = await commit(m, 'grace', { kind: 'declineDraw' });
    assert.equal(declined.body.game.state, 'playing');
    assert.equal(declined.body.game.fen, openingFen);

    const late = await submit(m, 'ada', queueBody('e2e4'), { view: offererView });
    assert.equal(late.reply.statusCode, 409, late.reply.body);
    assert.deepEqual(late.reply.json(), { error: 'staleRevision' });
    const fresh = await submit(m, 'ada', queueBody('e2e4'));
    assert.equal(fresh.reply.statusCode, 422);
    assert.deepEqual(fresh.reply.json(), { error: 'actionNotAllowed' });
    const staleAccept = await submit(m, 'grace', { kind: 'acceptDraw' }, { view: declined.view });
    assert.equal(staleAccept.reply.statusCode, 409);
    assert.deepEqual(staleAccept.reply.json(), { error: 'staleRevision' });
    const closedAccept = await submit(m, 'grace', { kind: 'acceptDraw' });
    assert.equal(closedAccept.reply.statusCode, 422);
    assert.deepEqual(closedAccept.reply.json(), { error: 'actionNotAllowed' });

    const closed = await read(m, 'ada');
    assert.equal(closed.fen, openingFen, 'no move was played');
    assert.equal(closed.state, 'playing');
    assert.equal(closed.pendingDraw, null);
    assert.equal(closed.queuedMove, null);
    assert.equal(closed.offerDrawAvailable, false, 'the offer stays used this turn');
    assert.equal(closed.legalMoves.length, 20);
    assert.equal(closed.revision, declined.body.game.revision);
    await restart(m);
    assert.equal((await read(m, 'ada')).offerDrawAvailable, false, 'the used offer survives restart');
    const normal = await commit(m, 'ada', moveBody('e2e4'));
    assert.equal(normal.body.game.fen, fenAfter({ from: 'e2', to: 'e4' }));
  } finally { await close(m); }
});

test('an open offer and private queue survive restarts and a long absence with each seat seeing only what it may', async () => {
  let now = 1000;
  const m = await provision(() => now);
  try {
    const offered = await commit(m, 'ada', { kind: 'offerDraw' });
    const graceBeforeQueue = await read(m, 'grace');
    await restart(m, () => now);
    now += 7 * 86400000;
    const recoveredAda = await read(m, 'ada');
    assert.equal(recoveredAda.state, 'awaitingDraw');
    assert.deepEqual(recoveredAda.pendingDraw, { offerer: 'white', responder: 'black' });
    assert.equal(recoveredAda.queuedMove, null);
    assert.equal(recoveredAda.revision, offered.body.acceptedRevision);
    assert.equal(recoveredAda.offerDrawAvailable, false);
    assert.equal(recoveredAda.legalMoves.length, 20);
    assert.deepEqual(await read(m, 'grace'), graceBeforeQueue);

    const queued = await commit(m, 'ada', queueBody('g1f3'), { view: recoveredAda });
    assert.equal(queued.body.game.revision, offered.body.acceptedRevision);
    await restart(m, () => now);
    now += 7 * 86400000;
    assert.deepEqual(await read(m, 'grace'), graceBeforeQueue, 'the responder still cannot tell a move was queued');
    const adaAfter = await read(m, 'ada');
    assert.deepEqual(adaAfter.queuedMove, { from: 'g1', to: 'f3' });
    assert.equal(adaAfter.state, 'awaitingDraw');

    const declined = await commit(m, 'grace', { kind: 'declineDraw' }, { view: graceBeforeQueue });
    assert.equal(declined.body.game.state, 'playing');
    assert.equal(declined.body.game.revision, offered.body.acceptedRevision + 1);
    assert.equal(declined.body.game.fen, fenAfter({ from: 'g1', to: 'f3' }));
    assert.equal(declined.body.game.pendingDraw, null);
    assert.equal(declined.body.game.queuedMove, null);
  } finally { await close(m); }
});

test('a draw offer and its private queue leave another match untouched', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'draw-isolation-')), db = join(dir, 'db'), google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const firstPair = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
    const secondPair = await playableGame(app, google, { white: 'Cara', black: 'Dana' });
    const first: DrawMatch = { dir, db, app, google, ada: firstPair.white.token, grace: firstPair.black.token };
    const second: DrawMatch = { dir, db, app, google, ada: secondPair.white.token, grace: secondPair.black.token };

    const offered = await commit(first, 'ada', { kind: 'offerDraw' });
    await commit(first, 'ada', queueBody('g1f3'));
    const secondBefore = await read(second, 'ada');
    assert.equal(secondBefore.state, 'playing');
    assert.equal(secondBefore.revision, 1);
    assert.equal(secondBefore.pendingDraw, null);
    assert.equal(secondBefore.queuedMove, null);
    assert.equal(secondBefore.offerDrawAvailable, true);

    await commit(second, 'ada', moveBody('e2e4'));
    await commit(second, 'grace', { kind: 'offerDraw' });
    const secondDeclined = await commit(second, 'ada', { kind: 'declineDraw' });
    assert.equal(secondDeclined.body.game.state, 'playing');
    assert.equal(secondDeclined.body.game.revision, 4);
    assert.deepEqual(secondDeclined.body.game.match.scoreHalfPoints, { white: 0, black: 0 });

    const firstAda = await read(first, 'ada');
    assert.equal(firstAda.state, 'awaitingDraw');
    assert.equal(firstAda.revision, offered.body.acceptedRevision);
    assert.deepEqual(firstAda.queuedMove, { from: 'g1', to: 'f3' });
    assert.deepEqual(firstAda.pendingDraw, { offerer: 'white', responder: 'black' });
    assert.deepEqual(firstAda.captures, { white: [], black: [] });
    const firstGrace = await read(first, 'grace');
    assert.equal(firstGrace.queuedMove, null);
    assert.equal(firstGrace.fen, openingFen);

    const firstAccepted = await commit(first, 'grace', { kind: 'acceptDraw' });
    assert.deepEqual(firstAccepted.body.game.match.scoreHalfPoints, { white: 1, black: 1 });
    const secondAfter = await read(second, 'ada');
    assert.equal(secondAfter.state, 'playing');
    assert.equal(secondAfter.fen, fenAfter({ from: 'e2', to: 'e4' }));
    assert.deepEqual(secondAfter.match.scoreHalfPoints, { white: 0, black: 0 });
    assert.equal(secondAfter.pendingDraw, null);
  } finally { await app.close(); rmSync(dir, { recursive: true, force: true }); }
});

test('concurrent draw actions keep one outcome and never duplicate a move, award or offer', async () => {
  // A queue racing a decline either commits first (and the decline plays it) or loses as stale.
  for (let round = 0; round < 2; round++) {
    const m = await provision();
    try {
      const offered = await commit(m, 'ada', { kind: 'offerDraw' });
      const adaView = await read(m, 'ada'), graceView = await read(m, 'grace');
      const [queueAttempt, declineAttempt] = await Promise.all([
        submit(m, 'ada', queueBody('e2e4'), { view: adaView }),
        submit(m, 'grace', { kind: 'declineDraw' }, { view: graceView }),
      ]);
      assert.equal(declineAttempt.reply.statusCode, 200, declineAttempt.reply.body);
      assert.ok([200, 409].includes(queueAttempt.reply.statusCode), queueAttempt.reply.body);
      if (queueAttempt.reply.statusCode === 409) assert.deepEqual(queueAttempt.reply.json(), { error: 'staleRevision' });
      const final = await read(m, 'ada');
      assert.equal(final.revision, offered.body.acceptedRevision + 1);
      assert.equal(final.state, 'playing');
      assert.equal(final.pendingDraw, null);
      assert.equal(final.queuedMove, null);
      assert.equal(final.offerDrawAvailable, false);
      if (queueAttempt.reply.statusCode === 200) assert.equal(final.fen, fenAfter({ from: 'e2', to: 'e4' }));
      else assert.equal(final.fen, openingFen);
    } finally { await close(m); }
  }

  // Two accepts from the same view award the draw once.
  const acceptRace = await provision();
  try {
    const offered = await commit(acceptRace, 'ada', { kind: 'offerDraw' });
    const view = await read(acceptRace, 'grace');
    const replies = await Promise.all([
      submit(acceptRace, 'grace', { kind: 'acceptDraw' }, { view }),
      submit(acceptRace, 'grace', { kind: 'acceptDraw' }, { view }),
    ]);
    assert.deepEqual(replies.map(entry => entry.reply.statusCode).sort(), [200, 409]);
    const rejected = replies.find(entry => entry.reply.statusCode === 409)!;
    assert.deepEqual(rejected.reply.json(), { error: 'staleRevision' });
    const final = await read(acceptRace, 'ada');
    assert.equal(final.revision, offered.body.acceptedRevision + 1);
    assert.equal(final.state, 'betweenGames');
    assert.deepEqual(final.result, { winner: null, reason: 'agreedDraw', awardHalfPoints: { white: 1, black: 1 } });
    assert.deepEqual(final.match.scoreHalfPoints, { white: 1, black: 1 });
  } finally { await close(acceptRace); }

  // An accept racing a queue discards any queued move and ends the game once.
  const acceptQueue = await provision();
  try {
    const offered = await commit(acceptQueue, 'ada', { kind: 'offerDraw' });
    const adaView = await read(acceptQueue, 'ada'), graceView = await read(acceptQueue, 'grace');
    const [queueAttempt, acceptAttempt] = await Promise.all([
      submit(acceptQueue, 'ada', queueBody('g1f3'), { view: adaView }),
      submit(acceptQueue, 'grace', { kind: 'acceptDraw' }, { view: graceView }),
    ]);
    assert.equal(acceptAttempt.reply.statusCode, 200, acceptAttempt.reply.body);
    assert.ok([200, 409].includes(queueAttempt.reply.statusCode), queueAttempt.reply.body);
    const final = await read(acceptQueue, 'ada');
    assert.equal(final.revision, offered.body.acceptedRevision + 1);
    assert.equal(final.state, 'betweenGames');
    assert.equal(final.fen, openingFen);
    assert.deepEqual(final.result, { winner: null, reason: 'agreedDraw', awardHalfPoints: { white: 1, black: 1 } });
    assert.deepEqual(final.match.scoreHalfPoints, { white: 1, black: 1 });
    assert.equal(final.queuedMove, null);
  } finally { await close(acceptQueue); }

  // A concession racing a queue never plays or reveals the move and awards nothing.
  const concessionRace = await provision();
  try {
    await commit(concessionRace, 'ada', { kind: 'offerDraw' });
    const adaView = await read(concessionRace, 'ada'), graceView = await read(concessionRace, 'grace');
    const [queueAttempt, leaveAttempt] = await Promise.all([
      submit(concessionRace, 'ada', queueBody('g1f3'), { view: adaView }),
      submit(concessionRace, 'grace', { kind: 'leaveMatch' }, { view: graceView }),
    ]);
    assert.equal(leaveAttempt.reply.statusCode, 200, leaveAttempt.reply.body);
    assert.ok([200, 409].includes(queueAttempt.reply.statusCode), queueAttempt.reply.body);
    const final = await read(concessionRace, 'ada');
    assert.equal(final.state, 'matchOver');
    assert.equal(final.fen, openingFen);
    assert.equal(final.result, null);
    assert.deepEqual(final.match.scoreHalfPoints, { white: 0, black: 0 });
    assert.deepEqual(final.match.result, { winner: 'white', reason: 'concession' });
    assert.equal(final.pendingDraw, null);
    assert.equal(final.queuedMove, null);
  } finally { await close(concessionRace); }

  // Two queue submissions from one view commit at most one move.
  const queueRace = await provision();
  try {
    const offered = await commit(queueRace, 'ada', { kind: 'offerDraw' });
    const adaView = await read(queueRace, 'ada');
    const replies = await Promise.all([
      submit(queueRace, 'ada', queueBody('g1f3'), { view: adaView }),
      submit(queueRace, 'ada', queueBody('b1c3'), { view: adaView }),
    ]);
    assert.deepEqual(replies.map(entry => entry.reply.statusCode).sort(), [200, 422]);
    const rejected = replies.find(entry => entry.reply.statusCode === 422)!;
    assert.deepEqual(rejected.reply.json(), { error: 'actionNotAllowed' });
    const accepted = replies.find(entry => entry.reply.statusCode === 200)!;
    const final = await read(queueRace, 'ada');
    assert.equal(final.revision, offered.body.acceptedRevision, 'the private queue still keeps the shared revision');
    assert.deepEqual(final.queuedMove, accepted.reply.json().game.queuedMove);
  } finally { await close(queueRace); }

  // Two offers from one view open one offer only.
  const offerRace = await provision();
  try {
    const view = await read(offerRace, 'ada');
    const replies = await Promise.all([
      submit(offerRace, 'ada', { kind: 'offerDraw' }, { view }),
      submit(offerRace, 'ada', { kind: 'offerDraw' }, { view }),
    ]);
    assert.deepEqual(replies.map(entry => entry.reply.statusCode).sort(), [200, 409]);
    assert.deepEqual(replies.find(entry => entry.reply.statusCode === 409)!.reply.json(), { error: 'staleRevision' });
    const final = await read(offerRace, 'ada');
    assert.equal(final.revision, view.revision + 1);
    assert.equal(final.state, 'awaitingDraw');
    assert.deepEqual(final.pendingDraw, { offerer: 'white', responder: 'black' });
  } finally { await close(offerRace); }
});

type Proxy = { url: string; dropNext(): void; close(): Promise<void> };
async function droppingProxy(target: { url: string }): Promise<Proxy> {
  const armed = { drop: false };
  const server = http.createServer((request, response) => {
    const upstream = http.request(new URL(request.url!, target.url), { method: request.method, headers: request.headers }, reply => {
      const chunks: Buffer[] = [];
      reply.on('data', chunk => chunks.push(chunk));
      reply.on('end', () => {
        if (armed.drop) { armed.drop = false; response.destroy(); return; }
        response.writeHead(reply.statusCode!);
        response.end(Buffer.concat(chunks));
      });
    });
    upstream.on('error', () => response.destroy());
    request.pipe(upstream);
  });
  await new Promise<void>(resolve => server.listen(0, '127.0.0.1', resolve));
  const address = server.address();
  if (!address || typeof address === 'string') throw new Error('no address');
  return { url: `http://127.0.0.1:${address.port}`, dropNext: () => { armed.drop = true; }, close: () => new Promise<void>((resolve, reject) => server.close(error => error ? reject(error) : resolve())) };
}
function httpClient(base: string) {
  return (method: 'GET' | 'POST', path: string, token: string, body?: object) => new Promise<{ status: number; body: any }>((resolve, reject) => {
    const request = http.request(base + path, { method, headers: { authorization: `Bearer ${token}`, 'content-type': 'application/json' } }, response => {
      let data = '';
      response.on('data', chunk => data += chunk);
      response.on('end', () => resolve({ status: response.statusCode!, body: JSON.parse(data) }));
    });
    request.on('error', reject);
    request.end(body ? JSON.stringify(body) : undefined);
  });
}

test('lost offer, queue, decline and accept replies recover exactly once across restart', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'draw-reply-loss-')), db = join(dir, 'db'), google = createTestGoogle();
  let app = createServer(db, Date.now, undefined, google.verifier);
  const { white, black, game } = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
  const tokens: Record<Who, string> = { ada: white.token, grace: black.token };
  const target = { url: await app.listen({ host: '127.0.0.1', port: 0 }) };
  const proxy = await droppingProxy(target);
  const call = httpClient(proxy.url);
  const actions = '/v1/me/game/actions';
  const sendAction = (who: Who, payload: object) => call('POST', actions, tokens[who], payload);
  const restartService = async () => {
    await app.close();
    app = createServer(db, Date.now, undefined, google.verifier);
    target.url = await app.listen({ host: '127.0.0.1', port: 0 });
  };
  try {
    const offer = { actionId: randomUUID(), gameId: game.id, expectedRevision: game.revision, kind: 'offerDraw' };
    proxy.dropNext();
    await assert.rejects(sendAction('ada', offer));
    await restartService();
    const recoveredOffer = await sendAction('ada', offer);
    assert.equal(recoveredOffer.status, 200, JSON.stringify(recoveredOffer.body));
    assert.equal(recoveredOffer.body.acceptedRevision, game.revision + 1);
    assert.equal(recoveredOffer.body.game.state, 'awaitingDraw');
    const offerRevision = recoveredOffer.body.acceptedRevision;

    const queue = { actionId: randomUUID(), gameId: game.id, expectedRevision: offerRevision, kind: 'queueMove', from: 'g1', to: 'f3' };
    proxy.dropNext();
    await assert.rejects(sendAction('ada', queue));
    await restartService();
    const recoveredQueue = await sendAction('ada', queue);
    assert.equal(recoveredQueue.status, 200, JSON.stringify(recoveredQueue.body));
    assert.equal(recoveredQueue.body.acceptedRevision, offerRevision);
    assert.equal(recoveredQueue.body.game.revision, offerRevision);
    assert.deepEqual(recoveredQueue.body.game.queuedMove, { from: 'g1', to: 'f3' });
    const recipient = await call('GET', '/v1/me/game', tokens.grace);
    assert.equal(recipient.body.game.revision, offerRevision);
    assert.equal(recipient.body.game.queuedMove, null);

    const decline = { actionId: randomUUID(), gameId: game.id, expectedRevision: offerRevision, kind: 'declineDraw' };
    proxy.dropNext();
    await assert.rejects(sendAction('grace', decline));
    await restartService();
    const recoveredDecline = await sendAction('grace', decline);
    assert.equal(recoveredDecline.status, 200, JSON.stringify(recoveredDecline.body));
    assert.equal(recoveredDecline.body.acceptedRevision, offerRevision + 1);
    assert.equal(recoveredDecline.body.game.state, 'playing');
    assert.equal(recoveredDecline.body.game.fen, fenAfter({ from: 'g1', to: 'f3' }));
    const declineRetry = await sendAction('grace', decline);
    assert.deepEqual(declineRetry.body, recoveredDecline.body, 'a retried decline plays nothing twice');

    const blackView = await call('GET', '/v1/me/game', tokens.grace);
    const secondOffer = await sendAction('grace', { actionId: randomUUID(), gameId: game.id, expectedRevision: blackView.body.game.revision, kind: 'offerDraw' });
    assert.equal(secondOffer.status, 200, JSON.stringify(secondOffer.body));
    const secondRevision = secondOffer.body.acceptedRevision;
    const whitePreQueue = await call('GET', '/v1/me/game', tokens.ada);
    assert.equal(whitePreQueue.body.game.revision, secondRevision);
    const secondQueue = { actionId: randomUUID(), gameId: game.id, expectedRevision: secondRevision, kind: 'queueMove', from: 'e7', to: 'e5' };
    const queuedAgain = await sendAction('grace', secondQueue);
    assert.equal(queuedAgain.status, 200, JSON.stringify(queuedAgain.body));
    assert.deepEqual(queuedAgain.body.game.queuedMove, { from: 'e7', to: 'e5' });

    const accept = { actionId: randomUUID(), gameId: game.id, expectedRevision: secondRevision, kind: 'acceptDraw' };
    proxy.dropNext();
    await assert.rejects(sendAction('ada', accept));
    await restartService();
    const recoveredAccept = await sendAction('ada', accept);
    assert.equal(recoveredAccept.status, 200, JSON.stringify(recoveredAccept.body));
    assert.equal(recoveredAccept.body.acceptedRevision, secondRevision + 1);
    assert.equal(recoveredAccept.body.game.state, 'betweenGames');
    assert.equal(recoveredAccept.body.game.fen, fenAfter({ from: 'g1', to: 'f3' }), 'the queued move is discarded without play');
    assert.deepEqual(recoveredAccept.body.game.result, { winner: null, reason: 'agreedDraw', awardHalfPoints: { white: 1, black: 1 } });
    assert.deepEqual(recoveredAccept.body.game.match.scoreHalfPoints, { white: 1, black: 1 });
    const acceptRetry = await sendAction('ada', accept);
    assert.equal(acceptRetry.status, 200);
    assert.deepEqual(acceptRetry.body.game.match.scoreHalfPoints, { white: 1, black: 1 }, 'no duplicate award');
    const queueRetry = await sendAction('grace', secondQueue);
    assert.equal(queueRetry.status, 200);
    assert.equal(queueRetry.body.acceptedRevision, secondRevision);
    assert.equal(queueRetry.body.game.queuedMove, null);
    assert.deepEqual(queueRetry.body.game.match.scoreHalfPoints, { white: 1, black: 1 });
  } finally { await app.close(); await proxy.close(); rmSync(dir, { recursive: true, force: true }); }
});
