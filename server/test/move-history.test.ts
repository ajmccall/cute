import { test, type TestContext } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join as pathJoin } from 'node:path';
import { randomUUID } from 'node:crypto';
import { createServer } from '../src/server.js';
import type { Target } from '../src/match.js';
import { createTestGoogle } from '../test-support/google.js';
import { positionAfter, type WireMove } from '../test-support/moves.js';
import { auth, join, namedPlayer, playableGame } from '../test-support/players.js';

// Ada has White in the first game and Grace has Black. Their Seats swap in the next.
type Who = 'ada' | 'grace';
const both = ['ada', 'grace'] as const;
const other = (who: Who): Who => who === 'ada' ? 'grace' : 'ada';
const openingFen = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';

async function service(t: TestContext) {
  const dir = mkdtempSync(pathJoin(tmpdir(), 'move-history-')), db = pathJoin(dir, 'db'), google = createTestGoogle();
  const time = { now: 5_000_000 };
  const open = () => createServer(db, () => time.now, undefined, google.verifier);
  let app = open();
  t.after(async () => { await app.close(); rmSync(dir, { recursive: true, force: true }); });
  return { google, time, app: () => app, async restart() { await app.close(); app = open(); } };
}
type Service = Awaited<ReturnType<typeof service>>;

async function match(s: Service, target: Target = 15) {
  const { white, black, joinIds } = await playableGame(s.app(), s.google, { white: `Ada ${randomUUID().slice(0, 8)}`, black: `Grace ${randomUUID().slice(0, 8)}` }, target);
  const tokens: Record<Who, string> = { ada: white.token, grace: black.token };
  const subjects: Record<Who, string> = { ada: white.sub, grace: black.sub };
  const read = async (who: Who) => {
    const reply = await s.app().inject({ method: 'GET', url: '/v1/me/game', headers: auth(tokens[who]) });
    assert.equal(reply.statusCode, 200, reply.body);
    return reply.json().game;
  };
  const request = (view: any, body: Record<string, unknown>) => ({ actionId: randomUUID(), gameId: view.id, expectedRevision: view.revision, ...body });
  const send = async (who: Who, payload: object) => {
    const reply = await s.app().inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(tokens[who]), payload });
    return { status: reply.statusCode, body: reply.json() };
  };
  const act = async (who: Who, body: Record<string, unknown>) => {
    const reply = await send(who, request(await read(who), body));
    assert.equal(reply.status, 200, JSON.stringify(reply.body));
    return reply.body.game;
  };
  // Both Players' lists, which are always the same one.
  const history = async (): Promise<WireMove[]> => {
    const [ada, grace] = [await read('ada'), await read('grace')];
    assert.deepEqual(ada.moveHistory, grace.moveHistory);
    return ada.moveHistory;
  };
  // Plays a line from the current position, both Players continuing at any automatic decision. White has the first move.
  const play = async (line: WireMove[]) => {
    const white: Who = (await read('ada')).seat === 'white' ? 'ada' : 'grace', played = (await history()).length;
    for (const [index, squares] of line.entries()) {
      const mover = (played + index) % 2 ? other(white) : white, game = await act(mover, { kind: 'move', ...squares });
      if (game.pendingAutomatic) for (const who of both) await act(who, { kind: 'answerAutomatic', decisionId: game.pendingAutomatic.decisionId, answer: 'continue' });
    }
  };
  return { tokens, subjects, joinIds, read, request, send, act, history, play };
}
const move = (from: string, to: string, promotion?: string): WireMove => ({ from, to, ...(promotion ? { promotion } : {}) });
const line = (plies: string) => plies.split(' ').map(squares => move(squares.slice(0, 2), squares.slice(2)));
const threePlies = line('e2e4 d7d5 e4d5');
// Ten plies that leave White one move, f1e2, from an automatic decision.
const nearlyAutomatic = line('b1c3 b8c6 g1f3 g8f6 d2d3 a7a6 c1g5 h7h6 e2e3 g7g6');
const trigger = move('f1', 'e2');

test('a waiting match and the opening position have no moves', async t => {
  const s = await service(t);
  const waiting = await namedPlayer(s.app(), s.google, 'Cara');
  const joined = await join(s.app(), waiting.token, randomUUID(), 7);
  assert.equal(joined.body.game.state, 'waiting');
  assert.deepEqual(joined.body.game.moveHistory, []);
  const m = await match(s);
  assert.equal((await m.read('ada')).fen, openingFen);
  assert.deepEqual(await m.history(), []);
});

// Captures by both sides, castling on each side, en passant and a promotion.
const everyKind = [
  move('e2', 'e4'), move('d7', 'd5'), move('e4', 'd5'), move('d8', 'd5'), move('g1', 'f3'), move('b8', 'c6'), move('f1', 'e2'), move('c8', 'g4'),
  move('e1', 'g1'), move('e8', 'c8'), move('a2', 'a4'), move('h7', 'h5'), move('a4', 'a5'), move('b7', 'b5'), move('a5', 'b6'), move('g4', 'f3'),
  move('b6', 'a7'), move('f3', 'e2'), move('a7', 'a8', 'queen'),
];
const afterEveryKind = 'Q1kr1bnr/2p1ppp1/2n5/3q3p/8/8/1PPPbPPP/RNBQ1RK1 b - - 0 10';

test('both Players get the same moves after each one, in order, and playing them gives the snapshot\u2019s own position', async t => {
  const m = await match(await service(t));
  for (const [index, played] of everyKind.entries()) {
    const mover = index % 2 ? 'grace' : 'ada', before = await m.read(mover);
    assert.ok(before.legalMoves.some((legal: WireMove) => JSON.stringify(legal) === JSON.stringify(played)), `${played.from}${played.to} was offered in the same form`);
    const game = await m.act(mover, { kind: 'move', ...played });
    assert.deepEqual(game.moveHistory, everyKind.slice(0, index + 1));
    assert.deepEqual(await m.history(), game.moveHistory);
    assert.equal(positionAfter(game.moveHistory), game.fen);
  }
  const final = await m.read('grace');
  assert.equal(final.fen, afterEveryKind);
  assert.deepEqual(final.captures, { white: ['pawn', 'pawn', 'pawn'], black: ['pawn', 'knight', 'bishop'] });
});

test('only a confirmed move joins the list: a double, a draw offer, an automatic decision and a refused move do not', async t => {
  const m = await match(await service(t));
  await m.act('ada', { kind: 'offerDouble' });
  assert.deepEqual(await m.history(), []);
  await m.act('grace', { kind: 'take' });
  assert.deepEqual(await m.history(), []);
  await m.play([nearlyAutomatic[0]]);

  const refuse = async (who: Who, body: Record<string, unknown>, status: number) => {
    const before = await m.read(who), reply = await m.send(who, m.request(before, body));
    assert.equal(reply.status, status, JSON.stringify(reply.body));
    assert.deepEqual(await m.read(who), before);
    assert.deepEqual(await m.history(), [nearlyAutomatic[0]]);
  };
  await refuse('ada', { kind: 'move', ...move('e2', 'e4') }, 422);
  await refuse('grace', { kind: 'move', ...move('e7', 'e4') }, 422);
  await refuse('grace', { kind: 'move', ...move('e7', 'e5', 'queen') }, 422);
  await refuse('grace', { kind: 'move', ...move('e7', 'e9') }, 400);
  await refuse('grace', { kind: 'move', ...move('e7', 'e5'), expectedRevision: 1 }, 409);
  await refuse('grace', { kind: 'move', ...move('e7', 'e5'), gameId: randomUUID() }, 409);

  for (const answer of ['declineDraw', 'move'] as const) {
    const played = await m.history(), mover = played.length % 2 ? 'grace' : 'ada';
    const { pendingDraw } = await m.act(mover, { kind: 'offerDraw' });
    assert.deepEqual(await m.history(), played);
    if (answer === 'declineDraw') {
      await m.act(other(mover), { kind: 'declineDraw', offerId: pendingDraw.offerId });
      assert.deepEqual(await m.history(), played);
    }
    await m.play(nearlyAutomatic.slice(played.length, played.length + 2));
    assert.deepEqual(await m.history(), nearlyAutomatic.slice(0, played.length + 2), `with the offer closed by ${answer}`);
  }

  await m.play(nearlyAutomatic.slice(5));
  const { state, pendingAutomatic: { decisionId } } = await m.act('ada', { kind: 'move', ...trigger }), all = [...nearlyAutomatic, trigger];
  assert.equal(state, 'awaitingAutomatic');
  assert.deepEqual(await m.history(), all, 'the move that triggers a decision is confirmed with it');
  assert.equal((await m.send('grace', m.request(await m.read('grace'), { kind: 'move', ...move('e7', 'e5') }))).status, 422);
  for (const who of both) {
    await m.act(who, { kind: 'answerAutomatic', decisionId, answer: 'continue' });
    assert.deepEqual(await m.history(), all);
  }
});

type Match = Awaited<ReturnType<typeof match>>;
const stalemate = line('e2e3 a7a5 d1h5 a8a6 h5a5 h7h5 h2h4 a6h6 a5c7 f7f6 c7d7 e8f7 d7b7 d8d3 b7b8 d3h7 b8c8 f7g6 c8e6');
const insufficientMaterial = line('f2f4 h7h6 b1c3 e7e5 f4e5 f8c5 d2d4 c5d4 d1d4 f7f6 d4a7 b8c6 c1h6 c6a7 e5f6 g8f6 h6g7 h8h2 g7f6 d7d5 c3d5 d8f6 d5f6 e8e7 h1h2 e7f8 g2g3 f8g7 e2e4 g7f6 g3g4 c8g4 f1g2 a8f8 a1d1 g4d1 e1d1 f8a8 h2h5 a7b5 h5b5 a8a2 b5b7 a2b2 b7c7 b2c2 d1c2 f6e5 c2b2 e5e6 c7c5 e6f6 b2c1 f6g7 c5d5 g7h6 c1b1 h6g6 b1b2 g6f6 d5a5 f6e7 b2c1 e7e6 e4e5 e6f5 g2a8 f5f4 a5a4 f4e5 a4a6 e5d4 a8d5 d4d5 a6e6 d5e6');
const stops = (grace: 'continue' | 'stop') => async (m: Match) => {
  const { decisionId } = (await m.act('ada', { kind: 'move', ...trigger })).pendingAutomatic;
  await m.act('ada', { kind: 'answerAutomatic', decisionId, answer: 'stop' });
  await m.act('grace', { kind: 'answerAutomatic', decisionId, answer: grace });
};
// How each game ends once its line is played, and any move the ending itself makes.
const endings: { reason: string; moves: WireMove[]; end?: (m: Match, s: Service) => Promise<unknown>; last?: WireMove }[] = [
  { reason: 'checkmate', moves: line('f2f3 e7e5 g2g4 d8h4') },
  { reason: 'stalemate', moves: stalemate },
  { reason: 'insufficientMaterial', moves: insufficientMaterial },
  { reason: 'resignation', moves: threePlies, end: m => m.act('ada', { kind: 'resign' }) },
  { reason: 'doubleDeclined', moves: threePlies, end: async m => { await m.act('grace', { kind: 'offerDouble' }); await m.act('ada', { kind: 'decline' }); } },
  { reason: 'opponentStopped', moves: nearlyAutomatic, end: stops('continue'), last: trigger },
  { reason: 'bothStopped', moves: nearlyAutomatic, end: stops('stop'), last: trigger },
  { reason: 'agreedDraw', moves: threePlies, end: async m => { const { offerId } = (await m.act('grace', { kind: 'offerDraw' })).pendingDraw; await m.act('ada', { kind: 'acceptDraw', offerId }); } },
  { reason: 'outOfTime', moves: threePlies, end: async (m, s) => { const late = m.request(await m.read('grace'), { kind: 'move', ...move('d8', 'd5') }); s.time.now += 600_000; assert.equal((await m.send('grace', late)).status, 409); } },
];
for (const { reason, moves, end, last } of endings) {
  test(`a game that ends by ${reason} keeps its moves until the next game starts with none`, async t => {
    const s = await service(t), m = await match(s), played = last ? [...moves, last] : moves;
    await m.play(moves);
    await end?.(m, s);
    const finished = await m.read('ada');
    assert.equal(finished.state, 'betweenGames');
    assert.equal(finished.result.reason, reason);
    assert.deepEqual(await m.history(), played);
    assert.equal(positionAfter(played), finished.fen);

    await m.act('ada', { kind: 'nextGame' });
    assert.deepEqual(await m.history(), played, 'one Player ready starts nothing');
    await m.act('grace', { kind: 'nextGame' });
    assert.equal((await m.read('ada')).seat, 'black');
    assert.deepEqual(await m.history(), []);
    await m.play(moves.slice(0, 1));
    assert.deepEqual(await m.history(), moves.slice(0, 1));
  });
}

test('match over keeps the last game\u2019s moves, at the target and after Leave match, even once a Player has moved on', async t => {
  const s = await service(t);
  const won = await match(s, 1);
  await won.play(threePlies);
  await won.act('ada', { kind: 'resign' });
  assert.equal((await won.read('ada')).match.result.reason, 'targetReached');
  assert.deepEqual(await won.history(), threePlies);

  const left = await match(s);
  await left.play(threePlies);
  await left.act('ada', { kind: 'leaveMatch' });
  assert.equal((await left.read('ada')).result, null);
  assert.deepEqual(await left.history(), threePlies);
  assert.equal((await join(s.app(), left.tokens.ada, randomUUID(), 3)).status, 200);
  assert.deepEqual((await left.read('ada')).moveHistory, []);
  assert.deepEqual((await left.read('grace')).moveHistory, threePlies);

  const between = await match(s);
  await between.play(threePlies);
  await between.act('ada', { kind: 'resign' });
  await between.act('grace', { kind: 'leaveMatch' });
  assert.deepEqual(await between.history(), threePlies);

  const second = await match(s);
  await second.play(threePlies);
  await second.act('ada', { kind: 'resign' });
  for (const who of both) await second.act(who, { kind: 'nextGame' });
  await second.act('ada', { kind: 'leaveMatch' });
  assert.deepEqual(await second.history(), [], 'a match left at the start of its second game has none of the first');
});

test('an exact retry adds its move once, whatever has happened since', async t => {
  const s = await service(t), m = await match(s);
  const first = m.request(await m.read('ada'), { kind: 'move', ...threePlies[0] });
  const accepted = await m.send('ada', first);
  assert.deepEqual(accepted.body.game.moveHistory, threePlies.slice(0, 1));
  assert.deepEqual(await m.send('ada', first), accepted);
  assert.equal((await m.send('ada', { ...first, to: 'e3' })).status, 409);
  assert.deepEqual(await m.history(), threePlies.slice(0, 1));

  const retried = async (expected: WireMove[]) => {
    const reply = await m.send('ada', first);
    assert.equal(reply.status, 200);
    assert.equal(reply.body.acceptedRevision, accepted.body.acceptedRevision);
    assert.deepEqual(reply.body.game.moveHistory, expected);
    assert.deepEqual(await m.history(), expected);
  };
  await m.play(threePlies.slice(1));
  await retried(threePlies);
  await m.act('grace', { kind: 'resign' });
  await retried(threePlies);
  for (const who of both) await m.act(who, { kind: 'nextGame' });
  await retried([]);
  await m.play(line('d2d4'));
  await retried(line('d2d4'));
});

test('requests at the same time add one move for each one accepted', async t => {
  const m = await match(await service(t));
  const view = await m.read('ada'), same = m.request(view, { kind: 'move', ...threePlies[0] });
  const twice = await Promise.all([m.send('ada', same), m.send('ada', same)]);
  assert.deepEqual(twice.map(reply => reply.status), [200, 200]);
  assert.deepEqual(await m.history(), threePlies.slice(0, 1));

  const replies = [move('d7', 'd5'), move('e7', 'e5')], next = await m.read('grace');
  const raced = await Promise.all(replies.map(squares => m.send('grace', m.request(next, { kind: 'move', ...squares }))));
  assert.deepEqual(raced.map(reply => reply.status).sort(), [200, 409]);
  assert.deepEqual(await m.history(), [threePlies[0], replies[raced.findIndex(reply => reply.status === 200)]]);

  const white = await m.read('ada'), played = await m.history();
  const [moved, resigned] = await Promise.all([m.send('ada', m.request(white, { kind: 'move', ...move('b1', 'c3') })), m.send('grace', m.request(white, { kind: 'resign' }))]);
  assert.equal(resigned.status, 200);
  const final = await m.read('ada');
  assert.deepEqual(await m.history(), moved.status === 200 ? [...played, move('b1', 'c3')] : played);
  assert.equal(positionAfter(final.moveHistory), final.fen);
});

test('a restart keeps the moves in the middle of a game, after one and at the start of the next', async t => {
  const s = await service(t), m = await match(s);
  const restarted = async (expected: WireMove[]) => {
    const before = await m.read('grace');
    await s.restart();
    assert.deepEqual(await m.read('grace'), before);
    assert.deepEqual(await m.history(), expected);
  };
  await m.play(everyKind);
  await restarted(everyKind);
  const further = move('c6', 'b8');
  await m.play([further]);
  await restarted([...everyKind, further]);
  await m.act('ada', { kind: 'resign' });
  await restarted([...everyKind, further]);
  await m.act('ada', { kind: 'nextGame' });
  await restarted([...everyKind, further]);
  await m.act('grace', { kind: 'nextGame' });
  await restarted([]);
});

test('every reply that carries a game carries its moves, so signing in on another phone brings the whole game', async t => {
  const s = await service(t), m = await match(s);
  await m.play(everyKind);
  const nonce = randomUUID(), idToken = s.google.sign(nonce, { sub: m.subjects.grace });
  const exchange = async () => (await s.app().inject({ method: 'POST', url: '/v1/sessions', payload: { idToken, nonce } })).json();
  const session = await exchange();
  assert.deepEqual(session.game.moveHistory, everyKind);
  m.tokens.grace = session.playerToken;
  assert.deepEqual(await m.history(), everyKind);
  const headers = auth(m.tokens.grace);
  const renamed = await s.app().inject({ method: 'PUT', url: '/v1/me/name', headers, payload: { name: 'Grace Renamed' } });
  assert.deepEqual(renamed.json().game.moveHistory, everyKind);
  const cancelled = await s.app().inject({ method: 'POST', url: '/v1/me/cancel-waiting', headers, payload: { cancelId: randomUUID() } });
  assert.equal(cancelled.json().outcome, 'matched');
  assert.deepEqual(cancelled.json().game.moveHistory, everyKind);
  assert.deepEqual((await join(s.app(), m.tokens.grace, m.joinIds.black)).body.game.moveHistory, everyKind);

  await m.play([move('c6', 'b8')]);
  assert.deepEqual((await exchange()).game.moveHistory, everyKind, 'an exact sign-in retry is the original reply');
  assert.deepEqual(await m.history(), [...everyKind, move('c6', 'b8')], 'and a lookup is the game now');
});

test('each match has its own moves', async t => {
  const s = await service(t), one = await match(s), two = await match(s);
  await one.play(threePlies);
  assert.deepEqual(await two.history(), []);
  await two.play(line('d2d4 g8f6'));
  await one.play(line('d8d5'));
  await one.act('ada', { kind: 'resign' });
  for (const who of both) await one.act(who, { kind: 'nextGame' });
  await s.restart();
  assert.deepEqual(await one.history(), []);
  assert.deepEqual(await two.history(), line('d2d4 g8f6'));
});
