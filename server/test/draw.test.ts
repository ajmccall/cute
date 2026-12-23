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
const openingFen = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';
const fenAfter = (...moves: Array<{ from: string; to: string }>) => {
  const chess = new Chess();
  for (const move of moves) chess.move(move);
  return chess.fen();
};

// Time stands still unless a test moves it, so a running Clock never changes a compared snapshot.
const still = () => 1_000_000;
async function provision(clock = still): Promise<DrawMatch> {
  const dir = mkdtempSync(join(tmpdir(), 'draw-')), db = join(dir, 'db'), google = createTestGoogle();
  const app = createServer(db, clock, undefined, google.verifier);
  const { white, black } = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
  return { dir, db, app, google, ada: white.token, grace: black.token };
}
const token = (m: DrawMatch, who: Who) => who === 'ada' ? m.ada : m.grace;
const close = async (m: DrawMatch) => { await m.app.close(); rmSync(m.dir, { recursive: true, force: true }); };
const restart = async (m: DrawMatch, clock = still) => { await m.app.close(); m.app = createServer(m.db, clock, undefined, m.google.verifier); };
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
const moveBody = (squares: string) => ({ kind: 'move', from: squares.slice(0, 2), to: squares.slice(2) });
const answerBody = (kind: 'acceptDraw' | 'declineDraw', view: any) => ({ kind, offerId: view.pendingDraw.offerId });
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

test('only the Seat on move can offer a draw, and the offer opens without changing the board, turn, stake or score', async () => {
  const m = await provision();
  try {
    const before = await read(m, 'ada');
    assert.equal(before.offerDrawAvailable, true);
    assert.equal(before.pendingDraw, null);
    assert.equal((await read(m, 'grace')).offerDrawAvailable, false, 'the Seat not on move cannot offer');
    const refused = await submit(m, 'grace', { kind: 'offerDraw' });
    assert.equal(refused.reply.statusCode, 422);
    assert.deepEqual(refused.reply.json(), { error: 'actionNotAllowed' });
    assert.deepEqual(await read(m, 'ada'), before);

    const offered = await act(m, 'ada', { kind: 'offerDraw' });
    assert.equal(offered.acceptedRevision, before.revision + 1);
    const { offerId, ...seats } = offered.game.pendingDraw;
    assert.match(offerId, /^[0-9a-f-]{36}$/);
    assert.deepEqual(seats, { offerer: 'white', responder: 'black' });
    assert.deepEqual(offered.game, { ...before, revision: before.revision + 1, pendingDraw: offered.game.pendingDraw, offerDrawAvailable: false },
      'the game is still playing with the same position, moves, captures, stake and score');

    const recipient = await read(m, 'grace');
    assert.equal(recipient.state, 'playing');
    assert.deepEqual(recipient.pendingDraw, offered.game.pendingDraw, 'both Players see the same offer');
    assert.deepEqual(recipient.legalMoves, []);
    assert.equal(recipient.offerDrawAvailable, false);
  } finally { await close(m); }
});

test('the offerer moves as usual and the offer stays open on the new position', async () => {
  const m = await provision();
  try {
    await playLine(m, ['e2e4', 'd7d5']);
    const offered = await act(m, 'ada', { kind: 'offerDraw' });
    const moved = await act(m, 'ada', moveBody('e4d5'));
    assert.equal(moved.acceptedRevision, offered.acceptedRevision + 1);
    assert.equal(moved.game.state, 'playing');
    assert.equal(moved.game.fen, fenAfter({ from: 'e2', to: 'e4' }, { from: 'd7', to: 'd5' }, { from: 'e4', to: 'd5' }));
    assert.deepEqual(moved.game.captures, { white: ['pawn'], black: [] });
    assert.deepEqual(moved.game.pendingDraw, offered.game.pendingDraw);
    const recipient = await read(m, 'grace');
    assert.deepEqual(recipient.pendingDraw, offered.game.pendingDraw);
    assert.ok(recipient.legalMoves.length > 0, 'the recipient is on move and may play on');
    assert.equal(recipient.offerDrawAvailable, false, 'no second offer while one is open, even on a fresh turn');
    const second = await submit(m, 'grace', { kind: 'offerDraw' });
    assert.equal(second.reply.statusCode, 422);
    assert.deepEqual(second.reply.json(), { error: 'actionNotAllowed' });
  } finally { await close(m); }
});

test('accepting before the offerer moves agrees a draw at half a point each on the unchanged board', async () => {
  const m = await provision();
  try {
    const offered = await act(m, 'ada', { kind: 'offerDraw' });
    const own = await submit(m, 'ada', answerBody('acceptDraw', offered.game));
    assert.equal(own.reply.statusCode, 422, 'the offerer cannot answer its own offer');
    assert.deepEqual(own.reply.json(), { error: 'actionNotAllowed' });

    const accepted = await act(m, 'grace', answerBody('acceptDraw', offered.game));
    assert.equal(accepted.acceptedRevision, offered.acceptedRevision + 1);
    assert.equal(accepted.game.state, 'betweenGames');
    assert.equal(accepted.game.fen, openingFen);
    assert.deepEqual(accepted.game.result, { winner: null, reason: 'agreedDraw', awardHalfPoints: { white: 1, black: 1 } });
    assert.deepEqual(accepted.game.match.scoreHalfPoints, { white: 1, black: 1 });
    assert.deepEqual(accepted.game.match.ready, { white: false, black: false });
    assert.equal(accepted.game.pendingDraw, null);
    assert.equal(accepted.game.offerDrawAvailable, false);
    assert.deepEqual(accepted.game.legalMoves, []);
    assert.deepEqual(await read(m, 'ada'), { ...accepted.game, seat: 'white' });
  } finally { await close(m); }
});

test('an accept from the view before the offerer\u2019s move counts, and the draw stands on the position after it', async () => {
  const m = await provision();
  try {
    await act(m, 'ada', { kind: 'offerDraw' });
    const olderView = await read(m, 'grace');
    const moved = await act(m, 'ada', moveBody('g1f3'));
    const accepted = await act(m, 'grace', answerBody('acceptDraw', olderView), { view: olderView });
    assert.equal(accepted.acceptedRevision, moved.acceptedRevision + 1);
    assert.equal(accepted.game.state, 'betweenGames');
    assert.equal(accepted.game.fen, fenAfter({ from: 'g1', to: 'f3' }));
    assert.deepEqual(accepted.game.result, { winner: null, reason: 'agreedDraw', awardHalfPoints: { white: 1, black: 1 } });
    assert.deepEqual(accepted.game.match.scoreHalfPoints, { white: 1, black: 1 });
  } finally { await close(m); }
});

test('Decline draw changes nothing on the board, tells only the offerer until they next move, and leaves no second offer that turn', async () => {
  const m = await provision();
  try {
    const before = await read(m, 'ada');
    assert.equal(before.drawDeclined, false);
    const offered = await act(m, 'ada', { kind: 'offerDraw' });
    assert.equal(offered.game.drawDeclined, false);
    const own = await submit(m, 'ada', answerBody('declineDraw', offered.game));
    assert.equal(own.reply.statusCode, 422);

    const declined = await act(m, 'grace', answerBody('declineDraw', offered.game));
    assert.equal(declined.acceptedRevision, offered.acceptedRevision + 1);
    assert.equal(declined.game.drawDeclined, false, 'the recipient is not told their own answer was declined');
    const offerer = await read(m, 'ada');
    assert.deepEqual(offerer, { ...before, revision: declined.acceptedRevision, offerDrawAvailable: false, drawDeclined: true },
      'same position, legal moves, turn, stake and score');
    const second = await submit(m, 'ada', { kind: 'offerDraw' });
    assert.equal(second.reply.statusCode, 422);
    assert.deepEqual(second.reply.json(), { error: 'actionNotAllowed' });

    const moved = await act(m, 'ada', moveBody('e2e4'));
    assert.equal(moved.game.drawDeclined, false, 'the offerer has moved');
    await act(m, 'grace', moveBody('e7e5'));
    assert.equal((await read(m, 'ada')).offerDrawAvailable, true, 'the offerer can offer again on a later turn');
    const again = await act(m, 'ada', { kind: 'offerDraw' });
    assert.notEqual(again.game.pendingDraw.offerId, offered.game.pendingDraw.offerId);
  } finally { await close(m); }
});

test('Decline draw after the offerer\u2019s move, even from the older view, keeps the new position and the recipient on move', async () => {
  const m = await provision();
  try {
    await act(m, 'ada', { kind: 'offerDraw' });
    const olderView = await read(m, 'grace');
    const moved = await act(m, 'ada', moveBody('e2e4'));
    const declined = await act(m, 'grace', answerBody('declineDraw', olderView), { view: olderView });
    assert.equal(declined.game.fen, moved.game.fen);
    assert.equal(declined.game.pendingDraw, null);
    assert.equal(declined.game.legalMoves.length, 20);
    assert.equal(declined.game.offerDrawAvailable, true, 'it is the recipient\u2019s turn and they have not offered on it');
    const offerer = await read(m, 'ada');
    assert.equal(offerer.drawDeclined, true);
    const reply = await act(m, 'grace', moveBody('e7e5'));
    assert.equal(reply.game.drawDeclined, false);
    assert.equal((await read(m, 'ada')).drawDeclined, true, 'only the offerer\u2019s own next move ends the message');
    assert.equal((await act(m, 'ada', moveBody('g1f3'))).game.drawDeclined, false);
  } finally { await close(m); }
});

test('a new draw offer by either Player ends an earlier declined message for both', async () => {
  const m = await provision();
  try {
    const first = await act(m, 'ada', { kind: 'offerDraw' });
    await act(m, 'ada', moveBody('e2e4'));
    await act(m, 'grace', answerBody('declineDraw', first.game));
    assert.equal((await read(m, 'ada')).drawDeclined, true);

    const second = await act(m, 'grace', { kind: 'offerDraw' });
    assert.equal(second.game.drawDeclined, false);
    assert.equal((await read(m, 'ada')).drawDeclined, false, 'the opponent\u2019s offer replaces the message');
    const declined = await act(m, 'ada', answerBody('declineDraw', second.game));
    assert.equal(declined.game.drawDeclined, false, 'the earlier message does not come back');
    assert.equal((await read(m, 'grace')).drawDeclined, true, 'only the latest offer\u2019s own offerer is told');

    await act(m, 'grace', moveBody('e7e5'));
    const third = await act(m, 'ada', { kind: 'offerDraw' });
    await act(m, 'ada', moveBody('g1f3'));
    await act(m, 'grace', moveBody('b8c6'));
    assert.equal((await read(m, 'ada')).drawDeclined, true);
    const again = await act(m, 'ada', { kind: 'offerDraw' });
    assert.notEqual(again.game.pendingDraw.offerId, third.game.pendingDraw.offerId);
    assert.equal(again.game.drawDeclined, false, 'so does the offerer\u2019s own new offer');
  } finally { await close(m); }
});

test('a decline alone never makes the offerer\u2019s move out of date', async () => {
  const m = await provision();
  try {
    const offered = await act(m, 'ada', { kind: 'offerDraw' });
    const sentFrom = offered.game;
    await act(m, 'grace', answerBody('declineDraw', offered.game));
    const moved = await act(m, 'ada', moveBody('e2e4'), { view: sentFrom });
    assert.equal(moved.acceptedRevision, offered.acceptedRevision + 2);
    assert.equal(moved.game.fen, fenAfter({ from: 'e2', to: 'e4' }));
    const repeated = await submit(m, 'ada', moveBody('d2d4'), { view: sentFrom });
    assert.equal(repeated.reply.statusCode, 409, 'only the decline is overlooked, never a later change');
    assert.deepEqual(repeated.reply.json(), { error: 'staleRevision' });
  } finally { await close(m); }
});

test('the recipient declines by moving: the move and the decline commit together', async () => {
  const m = await provision();
  try {
    await playLine(m, ['e2e4', 'd7d5']);
    await act(m, 'ada', { kind: 'offerDraw' });
    const offererMoved = await act(m, 'ada', moveBody('b1c3'));
    const illegal = await submit(m, 'grace', moveBody('d5d3'));
    assert.equal(illegal.reply.statusCode, 422);
    assert.deepEqual((await read(m, 'ada')).pendingDraw, offererMoved.game.pendingDraw, 'a refused move does not decline');

    const answered = await act(m, 'grace', moveBody('d5e4'));
    assert.equal(answered.acceptedRevision, offererMoved.acceptedRevision + 1);
    assert.equal(answered.game.fen, fenAfter({ from: 'e2', to: 'e4' }, { from: 'd7', to: 'd5' }, { from: 'b1', to: 'c3' }, { from: 'd5', to: 'e4' }));
    assert.deepEqual(answered.game.captures, { white: [], black: ['pawn'] });
    assert.equal(answered.game.pendingDraw, null);
    assert.equal(answered.game.drawDeclined, false);
    const offerer = await read(m, 'ada');
    assert.equal(offerer.drawDeclined, true);
    assert.equal(offerer.offerDrawAvailable, true, 'this is a later turn of the offerer\u2019s');

    const stale = await submit(m, 'ada', moveBody('c3e4'), { view: offererMoved.game });
    assert.equal(stale.reply.statusCode, 409, 'a decline made with a move did change the position');
    assert.deepEqual(stale.reply.json(), { error: 'staleRevision' });
    assert.equal((await act(m, 'ada', moveBody('c3e4'))).game.drawDeclined, false);
  } finally { await close(m); }
});

test('the offerer cannot double while their offer is open, and the recipient declines by doubling', async () => {
  const m = await provision();
  try {
    const offered = await act(m, 'ada', { kind: 'offerDraw' });
    const refused = await submit(m, 'ada', { kind: 'offerDouble' });
    assert.equal(refused.reply.statusCode, 422);
    assert.deepEqual(refused.reply.json(), { error: 'actionNotAllowed' });
    assert.deepEqual(await read(m, 'ada'), offered.game, 'the refused double changes nothing');

    await act(m, 'ada', moveBody('e2e4'));
    const doubled = await act(m, 'grace', { kind: 'offerDouble' });
    assert.equal(doubled.game.state, 'awaitingDouble');
    assert.deepEqual(doubled.game.pendingDouble, { offerer: 'black', responder: 'white' });
    assert.equal(doubled.game.pendingDraw, null);
    assert.equal(doubled.game.drawDeclined, false);
    assert.equal((await read(m, 'ada')).drawDeclined, true);
    const taken = await act(m, 'ada', { kind: 'take' });
    assert.equal(taken.game.stake, 2);
    assert.equal(taken.game.drawDeclined, true, 'the message lasts through the double and the take');
    await act(m, 'grace', moveBody('e7e5'));
    assert.equal((await act(m, 'ada', moveBody('g1f3'))).game.drawDeclined, false);
  } finally { await close(m); }
});

test('the offerer can double again as soon as the offer is declined', async () => {
  const m = await provision();
  try {
    const offered = await act(m, 'ada', { kind: 'offerDraw' });
    await act(m, 'grace', answerBody('declineDraw', offered.game));
    assert.equal((await act(m, 'ada', { kind: 'offerDouble' })).game.state, 'awaitingDouble');
    const taken = await act(m, 'grace', { kind: 'take' });
    const late = await submit(m, 'ada', moveBody('e2e4'), { view: { ...taken.game, revision: offered.acceptedRevision } });
    assert.equal(late.reply.statusCode, 409, 'a double since the decline is not overlooked');
  } finally { await close(m); }
});

test('either Seat can resign on either turn while an offer is open, and that result stands', async () => {
  for (const resigner of ['ada', 'grace'] as const) for (const offererMoved of [false, true]) {
    const m = await provision();
    try {
      const offered = await act(m, 'ada', { kind: 'offerDraw' });
      if (offererMoved) await act(m, 'ada', moveBody('e2e4'));
      const resigned = await act(m, resigner, { kind: 'resign' });
      const winner = resigner === 'ada' ? 'black' : 'white';
      assert.equal(resigned.game.state, 'betweenGames');
      assert.deepEqual(resigned.game.result, { winner, reason: 'resignation', awardHalfPoints: { white: 0, black: 0, [winner]: 2 } });
      const late = await submit(m, 'grace', answerBody('acceptDraw', offered.game));
      assert.equal(late.reply.statusCode, 409);
      for (const who of ['ada', 'grace'] as const) {
        const view = await read(m, who);
        assert.equal(view.pendingDraw, null);
        assert.equal(view.drawDeclined, false, 'the result is the only message');
      }
    } finally { await close(m); }
  }
});

test('a draw offer or a decline that commits first does not make a resignation out of date, and an agreed draw stands', async () => {
  const cases: Array<[string, Who, (m: DrawMatch) => Promise<any>, number]> = [
    ['an offer', 'grace', async m => { const view = await read(m, 'grace'); await act(m, 'ada', { kind: 'offerDraw' }); return view; }, 200],
    ['a decline', 'ada', async m => { const { game } = await act(m, 'ada', { kind: 'offerDraw' }); await act(m, 'grace', answerBody('declineDraw', game)); return game; }, 200],
    ['an accept', 'ada', async m => { const { game } = await act(m, 'ada', { kind: 'offerDraw' }); await act(m, 'grace', answerBody('acceptDraw', game)); return game; }, 422],
  ];
  for (const [label, resigner, arrange, status] of cases) {
    const m = await provision();
    try {
      const olderView = await arrange(m);
      const { reply } = await submit(m, resigner, { kind: 'resign' }, { view: olderView });
      assert.equal(reply.statusCode, status, label);
      const { result, match } = await read(m, 'ada');
      if (status === 200) assert.equal(result.reason, 'resignation', label);
      else {
        assert.deepEqual(reply.json(), { error: 'actionNotAllowed' });
        assert.equal(result.reason, 'agreedDraw');
        assert.deepEqual(match.scoreHalfPoints, { white: 1, black: 1 }, 'one award');
      }
    } finally { await close(m); }
  }
});

test('a move that triggers an automatic double closes the offer, and neither Player gets a draw message', async () => {
  const afterMove = fenAfter(...openingPrefix.map(squares => ({ from: squares.slice(0, 2), to: squares.slice(2) })), { from: 'f1', to: 'e2' });
  const cases: Array<[string, (m: DrawMatch) => Promise<unknown>]> = [
    ['the offerer\u2019s move', async m => { await playLine(m, openingPrefix); await act(m, 'ada', { kind: 'offerDraw' }); }],
    ['the recipient\u2019s move', async m => { await playLine(m, openingPrefix.slice(0, -1)); await act(m, 'grace', { kind: 'offerDraw' }); await act(m, 'grace', moveBody('g7g6')); }],
    ['a move after Decline draw', async m => {
      await playLine(m, openingPrefix.slice(0, -1));
      const offered = await act(m, 'grace', { kind: 'offerDraw' });
      await act(m, 'grace', moveBody('g7g6'));
      await act(m, 'ada', answerBody('declineDraw', offered.game));
      assert.equal((await read(m, 'grace')).drawDeclined, true);
    }],
  ];
  for (const [label, arrange] of cases) {
    const m = await provision();
    try {
      await arrange(m);
      const offer = (await read(m, 'ada')).pendingDraw;
      const triggered = await act(m, 'ada', moveBody('f1e2'));
      assert.equal(triggered.game.state, 'awaitingAutomatic', label);
      assert.equal(triggered.game.fen, afterMove);
      for (const who of ['ada', 'grace'] as const) {
        const view = await read(m, who);
        assert.equal(view.pendingDraw, null, label);
        assert.equal(view.drawDeclined, false, label);
        assert.equal(view.offerDrawAvailable, false);
      }
      if (offer) {
        const late = await submit(m, offer.responder === 'black' ? 'grace' : 'ada', { kind: 'acceptDraw', offerId: offer.offerId });
        assert.equal(late.reply.statusCode, 409, 'the offer closed with the move');
        assert.deepEqual(late.reply.json(), { error: 'staleRevision' });
      }
      const { decisionId } = triggered.game.pendingAutomatic;
      await act(m, 'grace', { kind: 'answerAutomatic', decisionId, answer: 'continue' });
      const resumed = await act(m, 'ada', { kind: 'answerAutomatic', decisionId, answer: 'continue' });
      assert.equal(resumed.game.state, 'playing');
      assert.equal(resumed.game.stake, 2);
      assert.equal(resumed.game.drawDeclined, false);
      assert.equal((await read(m, 'grace')).drawDeclined, false);
    } finally { await close(m); }
  }
});

test('checkmate by either Player while an offer is open closes it and awards the game once', async () => {
  for (const offerer of ['ada', 'grace'] as const) {
    const m = await provision();
    try {
      if (offerer === 'ada') {
        await playLine(m, matePrefix.slice(0, -1));
        await act(m, 'ada', { kind: 'offerDraw' });
        await act(m, 'ada', moveBody(matePrefix.at(-1)!));
      } else {
        await playLine(m, matePrefix);
        await act(m, 'grace', { kind: 'offerDraw' });
      }
      const open = (await read(m, 'ada')).pendingDraw;
      const mated = await act(m, 'grace', moveBody('f2g1'));
      assert.equal(mated.game.state, 'betweenGames');
      assert.deepEqual(mated.game.result, { winner: 'black', reason: 'checkmate', awardHalfPoints: { white: 0, black: 2 } });
      const late = await submit(m, other(offerer), { kind: 'acceptDraw', offerId: open.offerId });
      assert.equal(late.reply.statusCode, 409);
      for (const who of ['ada', 'grace'] as const) {
        const view = await read(m, who);
        assert.deepEqual(view.match.scoreHalfPoints, { white: 0, black: 2 });
        assert.equal(view.pendingDraw, null);
        assert.equal(view.drawDeclined, false);
      }
    } finally { await close(m); }
  }
});

test('refusing a double that declined the offer ends the game without a draw message', async () => {
  const m = await provision();
  try {
    await act(m, 'ada', { kind: 'offerDraw' });
    await act(m, 'ada', moveBody('e2e4'));
    await act(m, 'grace', { kind: 'offerDouble' });
    const refused = await act(m, 'ada', { kind: 'decline' });
    assert.deepEqual(refused.game.result, { winner: 'black', reason: 'doubleDeclined', awardHalfPoints: { white: 0, black: 2 } });
    assert.equal(refused.game.drawDeclined, false);
  } finally { await close(m); }
});

test('Leave match with an offer open concedes on the last committed board without awarding the game', async () => {
  for (const leaver of ['ada', 'grace'] as const) for (const moved of [false, true]) {
    const m = await provision();
    try {
      await act(m, 'ada', { kind: 'offerDraw' });
      if (moved) await act(m, 'ada', moveBody('e2e4'));
      const before = await read(m, leaver);
      const left = await act(m, leaver, { kind: 'leaveMatch' });
      assert.equal(left.game.state, 'matchOver');
      assert.equal(left.game.fen, before.fen);
      assert.equal(left.game.result, null);
      assert.deepEqual(left.game.match.scoreHalfPoints, { white: 0, black: 0 });
      assert.deepEqual(left.game.match.result, { winner: leaver === 'ada' ? 'black' : 'white', reason: 'concession' });
      assert.equal(left.game.pendingDraw, null);
      const late = await submit(m, 'grace', answerBody('acceptDraw', before));
      assert.equal(late.reply.statusCode, 409);
      assert.deepEqual(await read(m, leaver), left.game);
    } finally { await close(m); }
  }
  const declined = await provision();
  try {
    const offered = await act(declined, 'ada', { kind: 'offerDraw' });
    await act(declined, 'grace', answerBody('declineDraw', offered.game));
    await act(declined, 'grace', { kind: 'leaveMatch' });
    assert.equal((await read(declined, 'ada')).drawDeclined, false, 'the match result is the only message');
  } finally { await close(declined); }
});

test('an agreed draw awards half the current stake after the offerer\u2019s move, and can end the match', async () => {
  const doubled = await provision();
  try {
    await act(doubled, 'ada', { kind: 'offerDouble' });
    await act(doubled, 'grace', { kind: 'take' });
    await act(doubled, 'ada', { kind: 'offerDraw' });
    const moved = await act(doubled, 'ada', moveBody('e2e4'));
    const accepted = await act(doubled, 'grace', answerBody('acceptDraw', moved.game));
    assert.equal(accepted.game.state, 'betweenGames');
    assert.deepEqual(accepted.game.result.awardHalfPoints, { white: 2, black: 2 });
    assert.deepEqual(accepted.game.match.scoreHalfPoints, { white: 2, black: 2 });
  } finally { await close(doubled); }

  const big = await provision();
  try {
    for (const squares of ['e2e4', 'e7e5', 'g1f3', 'g8f6', 'b1c3', null]) {
      const doubler = (await read(big, 'ada')).legalMoves.length ? 'ada' : 'grace';
      await act(big, doubler, { kind: 'offerDouble' });
      await act(big, other(doubler), { kind: 'take' });
      if (squares) await act(big, doubler, moveBody(squares));
    }
    const offered = await act(big, 'grace', { kind: 'offerDraw' });
    assert.equal(offered.game.stake, 64);
    const accepted = await act(big, 'ada', answerBody('acceptDraw', offered.game));
    assert.equal(accepted.game.state, 'matchOver');
    assert.deepEqual(accepted.game.result, { winner: null, reason: 'agreedDraw', awardHalfPoints: { white: 64, black: 64 } });
    assert.deepEqual(accepted.game.match.scoreHalfPoints, { white: 64, black: 64 });
    assert.deepEqual(accepted.game.match.result, { winner: null, reason: 'targetReached' });
  } finally { await close(big); }
});

test('no draw offer is allowed during either pending double or between games', async () => {
  for (const phase of ['awaitingDouble', 'awaitingAutomatic', 'betweenGames'] as const) {
    const m = await provision();
    try {
      if (phase === 'awaitingAutomatic') await playLine(m, openingPrefix);
      const { game } = await act(m, 'ada', phase === 'awaitingDouble' ? { kind: 'offerDouble' } : phase === 'awaitingAutomatic' ? moveBody('f1e2') : { kind: 'resign' });
      assert.equal(game.state, phase);
      for (const who of ['ada', 'grace'] as const) {
        assert.equal((await read(m, who)).offerDrawAvailable, false);
        const refused = await submit(m, who, { kind: 'offerDraw' });
        assert.equal(refused.reply.statusCode, 422, `${phase} ${who}`);
      }
    } finally { await close(m); }
  }
});

test('an answer that arrives after its offer closed changes nothing and never reaches a later offer', async () => {
  const m = await provision();
  try {
    const first = await act(m, 'ada', { kind: 'offerDraw' });
    await act(m, 'ada', moveBody('e2e4'));
    await act(m, 'grace', moveBody('e7e5'));
    const later = await act(m, 'ada', { kind: 'offerDraw' });
    for (const kind of ['acceptDraw', 'declineDraw'] as const) {
      const late = await submit(m, 'grace', answerBody(kind, first.game));
      assert.equal(late.reply.statusCode, 409, 'the offer named has closed, whatever the revision sent');
      assert.deepEqual(late.reply.json(), { error: 'staleRevision' });
    }
    assert.deepEqual(await read(m, 'ada'), later.game, 'the later offer is untouched');
    const missing = await submit(m, 'grace', { kind: 'acceptDraw' });
    assert.equal(missing.reply.statusCode, 400, 'an answer must name its offer');
    assert.deepEqual(missing.reply.json(), { error: 'invalidRequest' });
  } finally { await close(m); }
});

test('an open offer and a declined message survive restart and a long absence', async () => {
  let now = 1000;
  const m = await provision(() => now);
  try {
    const offered = await act(m, 'ada', { kind: 'offerDraw' });
    const recipient = await read(m, 'grace');
    now += 7 * 86400000;
    await restart(m, () => now);
    assert.deepEqual(await read(m, 'ada'), offered.game);
    assert.deepEqual(await read(m, 'grace'), recipient);
    await act(m, 'grace', answerBody('declineDraw', recipient));
    const declined = await read(m, 'ada');
    await restart(m, () => now);
    assert.deepEqual(await read(m, 'ada'), declined);
    assert.equal(declined.drawDeclined, true);
    await act(m, 'ada', moveBody('e2e4'), { view: offered.game });
  } finally { await close(m); }
});

test('offers and answers in one match leave another match untouched', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'draw-isolation-')), db = join(dir, 'db'), google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const pair = async (white: string, black: string): Promise<DrawMatch> => {
      const players = await playableGame(app, google, { white, black });
      return { dir, db, app, google, ada: players.white.token, grace: players.black.token };
    };
    const first = await pair('Ada', 'Grace'), second = await pair('Cara', 'Dana');
    const untouched = await read(second, 'ada');
    const offered = await act(first, 'ada', { kind: 'offerDraw' });
    const foreign = await submit(second, 'grace', answerBody('acceptDraw', offered.game));
    assert.equal(foreign.reply.statusCode, 409, 'another match\u2019s offer cannot be answered');
    assert.deepEqual(await read(second, 'ada'), untouched);
    const other = await act(second, 'ada', { kind: 'offerDraw' });
    await act(first, 'grace', answerBody('acceptDraw', offered.game));
    assert.deepEqual(await read(second, 'ada'), other.game);
  } finally { await app.close(); rmSync(dir, { recursive: true, force: true }); }
});

test('racing draw actions settle on one outcome without repeating a move, offer or award', async () => {
  const race = async (first: (m: DrawMatch, view: any) => ReturnType<typeof submit>, second: (m: DrawMatch, view: any) => ReturnType<typeof submit>, check: (m: DrawMatch, view: any, statuses: number[], firstSentFirst: boolean) => Promise<void>) => {
    for (const order of [[first, second], [second, first]]) {
      const m = await provision();
      try {
        const view = (await act(m, 'ada', { kind: 'offerDraw' })).game;
        const replies = await Promise.all(order.map(send => send(m, view)));
        const statuses = replies.map(({ reply }) => reply.statusCode);
        const firstSentFirst = order[0] === first;
        await check(m, view, firstSentFirst ? statuses : statuses.reverse(), firstSentFirst);
      } finally { await close(m); }
    }
  };
  const move = (m: DrawMatch, view: any) => submit(m, 'ada', moveBody('e2e4'), { view });
  const accept = (m: DrawMatch, view: any) => submit(m, 'grace', answerBody('acceptDraw', view), { view });
  const decline = (m: DrawMatch, view: any) => submit(m, 'grace', answerBody('declineDraw', view), { view });
  const moved = fenAfter({ from: 'e2', to: 'e4' });

  await race(move, decline, async (m, view, statuses) => {
    assert.deepEqual(statuses, [200, 200], 'neither the move nor the decline is out of date');
    const final = await read(m, 'grace');
    assert.equal(final.revision, view.revision + 2);
    assert.equal(final.fen, moved);
    assert.equal(final.pendingDraw, null);
  });
  await race(move, accept, async (m, view, statuses, moveFirst) => {
    assert.deepEqual(statuses, [moveFirst ? 200 : 409, 200], 'the accept always counts, and so does a move that goes first');
    const final = await read(m, 'ada');
    assert.equal(final.state, 'betweenGames');
    assert.equal(final.fen, moveFirst ? moved : view.fen);
    assert.deepEqual(final.match.scoreHalfPoints, { white: 1, black: 1 });
  });
  await race(accept, accept, async (m, _view, statuses) => {
    assert.deepEqual(statuses.sort(), [200, 409]);
    assert.deepEqual((await read(m, 'ada')).match.scoreHalfPoints, { white: 1, black: 1 });
  });
  await race(accept, decline, async (m, _view, statuses) => {
    assert.deepEqual([...statuses].sort(), [200, 409]);
    const final = await read(m, 'ada');
    assert.equal(final.state, statuses[0] === 200 ? 'betweenGames' : 'playing');
  });
  await race(accept, (m, view) => submit(m, 'ada', { kind: 'leaveMatch' }, { view }), async (m, _view, statuses) => {
    const final = await read(m, 'ada');
    assert.deepEqual([...statuses].sort(), [200, 409]);
    if (statuses[0] === 200) assert.equal(final.result.reason, 'agreedDraw');
    else assert.deepEqual(final.match.result, { winner: 'black', reason: 'concession' });
  });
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

async function lossyMatch() {
  const dir = mkdtempSync(join(tmpdir(), 'draw-reply-loss-')), db = join(dir, 'db'), google = createTestGoogle();
  let app = createServer(db, still, undefined, google.verifier);
  const { white, black, game } = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
  const tokens: Record<Who, string> = { ada: white.token, grace: black.token };
  const target = { url: await app.listen({ host: '127.0.0.1', port: 0 }) };
  const proxy = await droppingProxy(target);
  const call = httpClient(proxy.url);
  const send = (who: Who, payload: object) => call('POST', '/v1/me/game/actions', tokens[who], payload);
  // The service commits, the reply is lost, the service restarts, and the phone retries the identical request twice.
  const recover = async (who: Who, expectedRevision: number, body: object) => {
    const request = { actionId: randomUUID(), gameId: game.id, expectedRevision, ...body };
    proxy.dropNext();
    await assert.rejects(send(who, request));
    await app.close();
    app = createServer(db, still, undefined, google.verifier);
    target.url = await app.listen({ host: '127.0.0.1', port: 0 });
    const recovered = await send(who, request);
    assert.equal(recovered.status, 200, JSON.stringify(recovered.body));
    assert.deepEqual((await send(who, request)).body, recovered.body, 'a further retry applies nothing');
    return { ...recovered.body, request };
  };
  return { game, send, recover, async close() { await app.close(); await proxy.close(); rmSync(dir, { recursive: true, force: true }); } };
}

test('lost offer, move, decline and accept replies recover exactly once across restart', async () => {
  const { send, recover, close } = await lossyMatch();
  try {
    const offer = await recover('ada', 1, { kind: 'offerDraw' });
    assert.equal(offer.acceptedRevision, 2);
    const { offerId } = offer.game.pendingDraw;
    const decline = await recover('grace', 2, { kind: 'declineDraw', offerId });
    assert.equal(decline.acceptedRevision, 3);
    const move = await recover('ada', 2, { kind: 'move', from: 'g1', to: 'f3' });
    assert.equal(move.acceptedRevision, 4, 'the move sent before the decline is not out of date');
    assert.equal(move.game.fen, fenAfter({ from: 'g1', to: 'f3' }));

    const reopened = await send('ada', offer.request);
    assert.equal(reopened.status, 200);
    assert.equal(reopened.body.acceptedRevision, 2);
    assert.equal(reopened.body.game.pendingDraw, null, 'retrying the offer does not reopen it');

    const second = await recover('grace', 4, { kind: 'offerDraw' });
    const changed = await send('grace', { ...decline.request, offerId: second.game.pendingDraw.offerId });
    assert.equal(changed.status, 409);
    assert.deepEqual(changed.body, { error: 'actionIdReused' }, 'an accepted answer cannot be turned on another offer');
    await recover('grace', 5, { kind: 'move', from: 'e7', to: 'e5' });
    const accept = await recover('ada', 5, { kind: 'acceptDraw', offerId: second.game.pendingDraw.offerId });
    assert.equal(accept.acceptedRevision, 7);
    assert.equal(accept.game.fen, fenAfter({ from: 'g1', to: 'f3' }, { from: 'e7', to: 'e5' }));
    assert.deepEqual(accept.game.match.scoreHalfPoints, { white: 1, black: 1 }, 'one award');
  } finally { await close(); }
});

test('a lost resignation reply, sent on the opponent\u2019s turn from before their move, recovers exactly once across restart', async () => {
  const { game, send, recover, close } = await lossyMatch();
  try {
    const moved = await send('ada', { actionId: randomUUID(), gameId: game.id, expectedRevision: 1, kind: 'move', from: 'e2', to: 'e4' });
    assert.equal(moved.status, 200);
    const resigned = await recover('grace', 1, { kind: 'resign' });
    assert.equal(resigned.acceptedRevision, 3);
    assert.equal(resigned.game.fen, moved.body.game.fen);
    assert.deepEqual(resigned.game.match.scoreHalfPoints, { white: 2, black: 0 }, 'one award');
  } finally { await close(); }
});
