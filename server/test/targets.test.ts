import { test, type TestContext } from 'node:test';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join as pathJoin } from 'node:path';
import { createServer } from '../src/server.js';
import type { Target } from '../src/store.js';
import { createTestGoogle } from '../test-support/google.js';
import { auth, join as joinGame, namedPlayer, playableGame, signIn } from '../test-support/players.js';

const openingFen = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';
type FirstGameSeat = 'white' | 'black';

async function targetMatch(t: TestContext, target: Target = 15) {
  const dir = mkdtempSync(pathJoin(tmpdir(), 'targets-')), db = pathJoin(dir, 'match.sqlite'), google = createTestGoogle();
  const open = () => createServer(db, Date.now, undefined, google.verifier);
  let app = open();
  t.after(async () => { try { await app.close(); } finally { rmSync(dir, { recursive: true, force: true }); } });
  const { white, black, game } = await playableGame(app, google, undefined, target);
  const tokens: Record<FirstGameSeat, string> = { white: white.token, black: black.token };
  const action = (view: { id: string; revision: number }, kind: string, fields: Record<string, unknown> = {}) => ({
    actionId: randomUUID(), gameId: view.id, expectedRevision: view.revision, kind, ...fields,
  });
  const send = (player: FirstGameSeat, payload: object) =>
    app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(tokens[player]), payload });
  const act = async (player: FirstGameSeat, view: { id: string; revision: number }, kind: string, fields: Record<string, unknown> = {}) => {
    const reply = await send(player, action(view, kind, fields));
    assert.equal(reply.statusCode, 200, reply.body);
    return reply.json().game;
  };
  const lookup = async (player: FirstGameSeat) => {
    const reply = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(tokens[player]) });
    assert.equal(reply.statusCode, 200, reply.body);
    return reply.json().game;
  };
  return { app: () => app, tokens, game, action, send, act, lookup, async restart() { await app.close(); app = open(); } };
}

async function doubleTo(m: Awaited<ReturnType<typeof targetMatch>>, view: any, white: FirstGameSeat, stake: number) {
  const black: FirstGameSeat = white === 'white' ? 'black' : 'white';
  const moves = ['a2a3', 'b7b6', 'h2h3', 'e7e6'];
  for (let i = 0; 2 ** i < stake; i++) {
    if (i > 0) view = await m.act(i % 2 ? white : black, view, 'move', { from: moves[i - 1].slice(0, 2), to: moves[i - 1].slice(2) });
    view = await m.act(i % 2 ? black : white, view, 'offerDouble');
    view = await m.act(i % 2 ? white : black, view, 'take');
  }
  return view;
}

test('a target-one match leaves half a point each between games after a stake-one agreed draw and keeps the target through the colour swap', async t => {
  const m = await targetMatch(t, 1);
  assert.equal(m.game.match.target, 1);
  assert.deepEqual(m.game.match.scoreHalfPoints, { white: 0, black: 0 });
  const offered = await m.act('white', m.game, 'offerDraw');
  const drawn = await m.act('black', offered, 'acceptDraw', { offerId: offered.pendingDraw.offerId });
  assert.equal(drawn.state, 'betweenGames');
  assert.deepEqual(drawn.result, { winner: null, reason: 'agreedDraw', awardHalfPoints: { white: 1, black: 1 } });
  assert.deepEqual(drawn.match, {
    id: m.game.match.id, target: 1, scoreHalfPoints: { white: 1, black: 1 },
    ready: { white: false, black: false }, result: null,
  });
  const ready = await Promise.all([m.send('white', m.action(drawn, 'nextGame')), m.send('black', m.action(drawn, 'nextGame'))]);
  for (const reply of ready) assert.equal(reply.statusCode, 200, reply.body);
  assert.deepEqual(ready.map(reply => reply.json().game.state).sort(), ['betweenGames', 'playing']);
  const next = await m.lookup('white');
  assert.equal(next.state, 'playing');
  assert.equal(next.fen, openingFen);
  assert.equal(next.stake, 1);
  assert.equal(next.match.id, m.game.match.id);
  assert.equal(next.match.target, 1);
  assert.deepEqual(next.match.scoreHalfPoints, { white: 1, black: 1 });
  assert.equal(next.match.ready, null);
  await m.restart();
  const resumed = await m.lookup('black');
  assert.equal(resumed.state, 'playing');
  assert.equal(resumed.match.target, 1);
  assert.deepEqual(resumed.match.scoreHalfPoints, { white: 1, black: 1 });
});

test('a target-one stake-two agreed draw from 0–0 draws the match at 1–1 and ends it', async t => {
  const m = await targetMatch(t, 1);
  let view = await m.act('white', m.game, 'offerDouble');
  assert.equal(view.match.target, 1);
  view = await m.act('black', view, 'take');
  assert.equal(view.stake, 2);
  assert.equal(view.match.target, 1);
  view = await m.act('white', view, 'offerDraw');
  assert.equal(view.match.target, 1);
  const over = await m.act('black', view, 'acceptDraw', { offerId: view.pendingDraw.offerId });
  assert.equal(over.state, 'matchOver');
  assert.deepEqual(over.result, { winner: null, reason: 'agreedDraw', awardHalfPoints: { white: 2, black: 2 } });
  assert.deepEqual(over.match, {
    id: m.game.match.id, target: 1, scoreHalfPoints: { white: 2, black: 2 },
    ready: null, result: { winner: null, reason: 'targetReached' },
  });
  const noNext = await m.send('white', m.action(over, 'nextGame'));
  assert.equal(noNext.statusCode, 422);
  assert.deepEqual(noNext.json(), { error: 'actionNotAllowed' });
  for (const player of ['white', 'black'] as const) assert.deepEqual((await m.lookup(player)).match, over.match);
});

test('at target one, a declined stake-one double or a resignation loses the match immediately', async t => {
  const declined = await targetMatch(t, 1);
  const offered = await declined.act('white', declined.game, 'offerDouble');
  const over = await declined.act('black', offered, 'decline');
  assert.equal(over.state, 'matchOver');
  assert.deepEqual(over.result, { winner: 'white', reason: 'doubleDeclined', awardHalfPoints: { white: 2, black: 0 } });
  assert.deepEqual(over.match, {
    id: declined.game.match.id, target: 1, scoreHalfPoints: { white: 2, black: 0 },
    ready: null, result: { winner: 'white', reason: 'targetReached' },
  });

  const resigned = await targetMatch(t, 1);
  const lost = await resigned.act('white', resigned.game, 'resign');
  assert.equal(lost.state, 'matchOver');
  assert.deepEqual(lost.result, { winner: 'black', reason: 'resignation', awardHalfPoints: { white: 0, black: 2 } });
  assert.deepEqual(lost.match, {
    id: resigned.game.match.id, target: 1, scoreHalfPoints: { white: 0, black: 2 },
    ready: null, result: { winner: 'black', reason: 'targetReached' },
  });
});

test('a target-three match ends when a total reaches three and carries the target and points through a colour swap', async t => {
  const m = await targetMatch(t, 3);
  assert.equal(m.game.match.target, 3);
  const gameOne = await m.act('white', m.game, 'resign');
  assert.equal(gameOne.state, 'betweenGames');
  assert.deepEqual(gameOne.result, { winner: 'black', reason: 'resignation', awardHalfPoints: { white: 0, black: 2 } });
  assert.deepEqual(gameOne.match, {
    id: m.game.match.id, target: 3, scoreHalfPoints: { white: 0, black: 2 },
    ready: { white: false, black: false }, result: null,
  });
  const ready = await Promise.all([m.send('white', m.action(gameOne, 'nextGame')), m.send('black', m.action(gameOne, 'nextGame'))]);
  for (const reply of ready) assert.equal(reply.statusCode, 200, reply.body);
  let view = await m.lookup('black');
  assert.equal(view.state, 'playing');
  assert.equal(view.seat, 'white');
  assert.equal(view.match.target, 3);
  assert.deepEqual(view.match.scoreHalfPoints, { white: 2, black: 0 });
  view = await m.act('black', view, 'offerDouble');
  view = await m.act('white', view, 'take');
  assert.equal(view.stake, 2);
  view = await m.act('black', view, 'move', { from: 'a2', to: 'a3' });
  view = await m.act('white', view, 'resign');
  assert.equal(view.state, 'matchOver');
  assert.deepEqual(view.result, { winner: 'white', reason: 'resignation', awardHalfPoints: { white: 4, black: 0 } });
  assert.deepEqual(view.match, {
    id: m.game.match.id, target: 3, scoreHalfPoints: { white: 6, black: 0 },
    ready: null, result: { winner: 'white', reason: 'targetReached' },
  });
  assert.deepEqual((await m.lookup('white')).match, view.match);
  const rejoined = await joinGame(m.app(), m.tokens.white, randomUUID(), 7);
  assert.equal(rejoined.status, 200, JSON.stringify(rejoined.body));
  assert.equal(rejoined.body.game.state, 'waiting');
  assert.equal(rejoined.body.game.match.target, 7);
  const retained = await m.lookup('black');
  assert.equal(retained.id, view.id);
  assert.equal(retained.state, 'matchOver');
  assert.equal(retained.match.id, m.game.match.id);
  assert.equal(retained.match.target, 3);
  assert.deepEqual(retained.match.result, { winner: 'white', reason: 'targetReached' });
});

test('an award past the match target counts in full and ends the match', async t => {
  const m = await targetMatch(t, 3);
  const doubled = await doubleTo(m, m.game, 'white', 4);
  assert.equal(doubled.stake, 4);
  const over = await m.act('black', doubled, 'resign');
  assert.equal(over.state, 'matchOver');
  assert.deepEqual(over.result, { winner: 'white', reason: 'resignation', awardHalfPoints: { white: 8, black: 0 } });
  assert.deepEqual(over.match, {
    id: m.game.match.id, target: 3, scoreHalfPoints: { white: 8, black: 0 },
    ready: null, result: { winner: 'white', reason: 'targetReached' },
  });
});

test('the confirmed target survives waiting, reopening, a new phone and a server restart while captured names stay fixed', async t => {
  const dir = mkdtempSync(pathJoin(tmpdir(), 'target-persist-')), db = pathJoin(dir, 'match.sqlite'), google = createTestGoogle();
  const open = () => createServer(db, Date.now, undefined, google.verifier);
  let app = open();
  t.after(async () => { try { await app.close(); } finally { rmSync(dir, { recursive: true, force: true }); } });
  try {
    const ada = await namedPlayer(app, google, 'Ada', { sub: 'target-persist-ada' });
    const joined = await joinGame(app, ada.token, randomUUID(), 7);
    assert.equal(joined.status, 200, JSON.stringify(joined.body));
    const seat = joined.body.seat as 'white' | 'black';
    const other = seat === 'white' ? 'black' : 'white';
    assert.equal(joined.body.game.state, 'waiting');
    assert.equal(joined.body.game.match.target, 7);
    assert.equal(joined.body.game.names[seat], 'Ada');
    assert.equal(joined.body.game.names[other], null);

    const renamed = await app.inject({ method: 'PUT', url: '/v1/me/name', headers: auth(ada.token), payload: { name: 'Ada Lovelace' } });
    assert.equal(renamed.statusCode, 200, renamed.body);
    assert.equal(renamed.json().game.match.target, 7);
    assert.equal(renamed.json().game.names[seat], 'Ada');
    const reopened = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(ada.token) });
    assert.equal(reopened.statusCode, 200);
    assert.equal(reopened.json().game.match.target, 7);
    assert.equal(reopened.json().game.names[seat], 'Ada');
    assert.equal(reopened.json().game.names[other], null);

    const newPhone = await signIn(app, google, { sub: 'target-persist-ada' });
    assert.equal(newPhone.status, 200);
    assert.equal(newPhone.body.game.match.target, 7);
    assert.equal(newPhone.body.game.state, 'waiting');
    assert.equal(newPhone.body.game.seat, seat);
    assert.equal(newPhone.body.game.names[seat], 'Ada');
    await app.close();
    app = open();
    const restartedWaiting = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(newPhone.token) });
    assert.equal(restartedWaiting.statusCode, 200);
    assert.equal(restartedWaiting.json().game.match.target, 7);
    assert.equal(restartedWaiting.json().game.state, 'waiting');
    assert.equal(restartedWaiting.json().game.names[seat], 'Ada');

    const grace = await namedPlayer(app, google, 'Grace', { sub: 'target-persist-grace' });
    const matched = await joinGame(app, grace.token, randomUUID(), 7);
    assert.equal(matched.status, 200, JSON.stringify(matched.body));
    assert.equal(matched.body.game.id, joined.body.game.id);
    assert.equal(matched.body.game.state, 'playing');
    assert.equal(matched.body.game.match.target, 7);
    assert.equal(matched.body.game.names[seat], 'Ada');
    assert.equal(matched.body.game.names[other], 'Grace');
    await app.close();
    app = open();
    for (const [token, tokenSeat] of [[newPhone.token, seat], [grace.token, other]] as const) {
      const resumed = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(token) });
      assert.equal(resumed.statusCode, 200);
      assert.equal(resumed.json().game.state, 'playing');
      assert.equal(resumed.json().game.seat, tokenSeat);
      assert.equal(resumed.json().game.match.target, 7);
      assert.equal(resumed.json().game.names[seat], 'Ada');
      assert.equal(resumed.json().game.names[other], 'Grace');
    }
  } finally { await app.close(); }
});

test('a Player has one current match across targets; after match over each Player joins again independently without changing the other’s final result', async t => {
  const m = await targetMatch(t, 3);
  const over = await m.act('black', m.game, 'leaveMatch');
  assert.equal(over.state, 'matchOver');
  assert.deepEqual(over.match, {
    id: m.game.match.id, target: 3, scoreHalfPoints: { white: 0, black: 0 },
    ready: null, result: { winner: 'white', reason: 'concession' },
  });
  const freshWhite = await joinGame(m.app(), m.tokens.white, randomUUID(), 7);
  assert.equal(freshWhite.status, 200, JSON.stringify(freshWhite.body));
  assert.equal(freshWhite.body.game.state, 'waiting');
  assert.equal(freshWhite.body.game.match.target, 7);
  assert.notEqual(freshWhite.body.game.match.id, m.game.match.id);
  const opponent = await m.lookup('black');
  assert.equal(opponent.id, m.game.id);
  assert.equal(opponent.match.id, m.game.match.id);
  assert.equal(opponent.match.target, 3);
  assert.equal(opponent.state, 'matchOver');
  assert.deepEqual(opponent.match.result, { winner: 'white', reason: 'concession' });
  const blocked = await joinGame(m.app(), m.tokens.white, randomUUID(), 1);
  assert.equal(blocked.status, 409);
  assert.deepEqual(blocked.body, { error: 'activeGame' });
  const freshBlack = await joinGame(m.app(), m.tokens.black, randomUUID(), 1);
  assert.equal(freshBlack.status, 200, JSON.stringify(freshBlack.body));
  assert.equal(freshBlack.body.game.state, 'waiting');
  assert.equal(freshBlack.body.game.match.target, 1);
  assert.notEqual(freshBlack.body.game.match.id, m.game.match.id);
  assert.notEqual(freshBlack.body.game.match.id, freshWhite.body.game.match.id);
  assert.equal((await m.lookup('white')).match.target, 7);
  assert.equal((await m.lookup('black')).match.target, 1);
});
