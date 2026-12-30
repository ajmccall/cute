import { test } from 'vitest';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { createPhone, createServer, createStore } from '../test-support/service.js';
import { createTestGoogle } from '../test-support/google.js';
import { playableGame, auth } from '../test-support/players.js';

test('HTTP reply loss after a committed move recovers across server restart', async () => {
  const db = createStore(), google = createTestGoogle();
  let app = createServer(db, Date.now, google.verifier);
  const matched = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
  const phone = createPhone(() => app), { send } = phone;
  const move = { actionId: randomUUID(), gameId: matched.game.id, expectedRevision: matched.revision, kind: 'move', from: 'e2', to: 'e4' }, path = '/v1/me/game/actions';
  phone.loseNextReply(); await assert.rejects(send('POST', path, matched.white.token, move), /Reply lost/);
  app = createServer(db, Date.now, google.verifier);
  const retried = await send('POST', path, matched.white.token, move);
  assert.equal(retried.status, 200); assert.equal(retried.body.acceptedRevision, matched.revision + 1); assert.equal(retried.body.game.revision, matched.revision + 1);
  assert.deepEqual(retried.body.game.moveHistory, [{ from: 'e2', to: 'e4' }]);
  const opponent = await send('GET', '/v1/me/game', matched.black.token);
  assert.deepEqual(opponent.body.game.moveHistory, [{ from: 'e2', to: 'e4' }], 'the move the retry confirmed is there once');
  const changed = await send('POST', path, matched.white.token, { ...move, to: 'e3' });
  assert.equal(changed.status, 409); assert.deepEqual(changed.body, { error: 'actionIdReused' });
});

test('replies lost after the triggering move, the first answer and the resolving answer recover exactly once', async () => {
  const db = createStore(), google = createTestGoogle();
  let app = createServer(db, Date.now, google.verifier);
  const matched = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
  const seats = { white: matched.white.token, black: matched.black.token };
  const phone = createPhone(() => app), { send } = phone;
  const restart = () => { app = createServer(db, Date.now, google.verifier); };
  const actions = '/v1/me/game/actions';
  let revision = matched.revision;
  for (const [index, squares] of ['b1c3', 'b8c6', 'g1f3', 'g8f6', 'd2d3', 'a7a6', 'c1g5', 'h7h6', 'e2e3', 'g7g6'].entries()) {
    const reply = await send('POST', actions, seats[index % 2 ? 'black' : 'white'], { actionId: randomUUID(), gameId: matched.game.id, expectedRevision: revision, kind: 'move', from: squares.slice(0, 2), to: squares.slice(2) });
    assert.equal(reply.status, 200, JSON.stringify(reply.body)); revision = reply.body.game.revision;
  }
  const trigger = { actionId: randomUUID(), gameId: matched.game.id, expectedRevision: revision, kind: 'move', from: 'f1', to: 'e2' };
  phone.loseNextReply(); await assert.rejects(send('POST', actions, seats.white, trigger), /Reply lost/);
  restart();
  const recovered = await send('POST', actions, seats.white, trigger);
  assert.equal(recovered.status, 200); assert.equal(recovered.body.acceptedRevision, revision + 1);
  assert.equal(recovered.body.game.revision, revision + 1); assert.equal(recovered.body.game.state, 'awaitingAutomatic');
  assert.equal(recovered.body.game.moveHistory.length, 11); assert.deepEqual(recovered.body.game.moveHistory.at(-1), { from: 'f1', to: 'e2' });
  assert.equal(recovered.body.game.stake, 1);
  const decision = recovered.body.game.pendingAutomatic.decisionId;
  revision = recovered.body.game.revision;
  const firstAnswer = { actionId: randomUUID(), gameId: matched.game.id, expectedRevision: revision, kind: 'answerAutomatic', decisionId: decision, answer: 'continue' };
  phone.loseNextReply(); await assert.rejects(send('POST', actions, seats.white, firstAnswer), /Reply lost/);
  restart();
  const firstRecovered = await send('POST', actions, seats.white, firstAnswer);
  assert.equal(firstRecovered.status, 200); assert.equal(firstRecovered.body.acceptedRevision, revision + 1);
  assert.equal(firstRecovered.body.game.revision, revision + 1); assert.equal(firstRecovered.body.game.pendingAutomatic.yourAnswer, 'continue');
  const opponentView = await send('GET', '/v1/me/game', seats.black);
  assert.equal(opponentView.body.game.pendingAutomatic.yourAnswer, null); assert.equal(opponentView.body.game.automaticOutcome, null); assert.equal(opponentView.body.game.result, null);
  revision = firstRecovered.body.game.revision;
  const resolution = { actionId: randomUUID(), gameId: matched.game.id, expectedRevision: revision, kind: 'answerAutomatic', decisionId: decision, answer: 'stop' };
  phone.loseNextReply(); await assert.rejects(send('POST', actions, seats.black, resolution), /Reply lost/);
  restart();
  const resolved = await send('POST', actions, seats.black, resolution);
  assert.equal(resolved.status, 200); assert.equal(resolved.body.acceptedRevision, revision + 1);
  assert.equal(resolved.body.game.revision, revision + 1); assert.equal(resolved.body.game.state, 'betweenGames'); assert.equal(resolved.body.game.stake, 1);
  assert.deepEqual(resolved.body.game.result, { winner: 'white', reason: 'opponentStopped', awardHalfPoints: { white: 2, black: 0 } });
  const again = await send('POST', actions, seats.black, resolution);
  assert.equal(again.status, 200); assert.equal(again.body.acceptedRevision, revision + 1); assert.equal(again.body.game.revision, revision + 1);
  assert.deepEqual(again.body.game.result, resolved.body.game.result);
});

test('a lost sign-in exchange reply replays the original Player token across restart without rotating', async () => {
  const db = createStore(), google = createTestGoogle();
  let app = createServer(db, Date.now, google.verifier);
  const phone = createPhone(() => app), post = (path: string, body: object, token?: string) => phone.send('POST', path, token, body);
  const nonce = randomUUID(), idToken = google.sign(nonce, { sub: 'lost-session-subject', given_name: 'Ada' });
  phone.loseNextReply();
  await assert.rejects(post('/v1/sessions', { idToken, nonce }), /Reply lost/);
  app = createServer(db, Date.now, google.verifier);
  const retry = await post('/v1/sessions', { idToken, nonce });
  assert.equal(retry.status, 200);
  assert.equal(retry.body.suggestedName, 'Ada');
  assert.match(retry.body.playerToken, /^[A-Za-z0-9_-]{43}$/);
  const named = await phone.send('PUT', '/v1/me/name', retry.body.playerToken, { name: 'Ada' });
  assert.equal(named.status, 200);
  const again = await post('/v1/sessions', { idToken, nonce });
  assert.equal(again.status, 200);
  assert.equal(again.body.playerToken, retry.body.playerToken);
  app = createServer(db, Date.now, google.verifier);
  const afterRestart = await post('/v1/sessions', { idToken, nonce });
  assert.equal(afterRestart.body.playerToken, retry.body.playerToken);
  const lookup = await phone.send('GET', '/v1/me/game', retry.body.playerToken);
  assert.equal(lookup.status, 200);
  assert.deepEqual(lookup.body, { game: null });
});

test('lost scoring, readiness and concession replies recover across restart without duplicate awards or games', async () => {
  const db = createStore(), google = createTestGoogle();
  const open = () => createServer(db, Date.now, google.verifier);
  let app = open();
  const { white, black, game } = await playableGame(app, google);
  const phone = createPhone(() => app), { send } = phone;
  const actions = '/v1/me/game/actions';
  const action = (view: { id: string; revision: number }, kind: string) => ({
    actionId: randomUUID(), gameId: view.id, expectedRevision: view.revision, kind,
  });
  const dropAndRetry = async (token: string, payload: ReturnType<typeof action>) => {
    phone.loseNextReply();
    await assert.rejects(send('POST', actions, token, payload), /Reply lost/);
    app = open();
    const recovered = await send('POST', actions, token, payload);
    assert.equal(recovered.status, 200, JSON.stringify(recovered.body));
    return recovered.body;
  };
  const resign = action(game, 'resign');
  const scored = await dropAndRetry(white.token, resign);
  assert.equal(scored.acceptedRevision, game.revision + 1);
  assert.deepEqual(scored.game.match.scoreHalfPoints, { white: 0, black: 2 });
  const ready = action(scored.game, 'nextGame');
  const first = await send('POST', actions, white.token, ready);
  assert.equal(first.status, 200);
  const advance = await dropAndRetry(black.token, action(scored.game, 'nextGame'));
  assert.notEqual(advance.game.id, game.id);
  assert.equal(advance.game.revision, game.revision + 3);
  assert.deepEqual(advance.game.match.scoreHalfPoints, { white: 2, black: 0 });
  const scoreRetry = await send('POST', actions, white.token, resign);
  assert.equal(scoreRetry.status, 200);
  assert.equal(scoreRetry.body.acceptedRevision, scored.acceptedRevision);
  assert.equal(scoreRetry.body.game.id, advance.game.id);
  assert.deepEqual(scoreRetry.body.game.match, advance.game.match);
  const conceded = await dropAndRetry(black.token, action(advance.game, 'leaveMatch'));
  assert.equal(conceded.game.id, advance.game.id);
  assert.equal(conceded.game.revision, advance.game.revision + 1);
  assert.deepEqual(conceded.game.match, { ...advance.game.match, result: { winner: 'black', reason: 'concession' } });
  assert.equal(conceded.game.result, null);
  const opponent = await send('GET', '/v1/me/game', white.token);
  assert.equal(opponent.status, 200);
  assert.deepEqual(opponent.body.game, { ...conceded.game, seat: 'black' });
});
