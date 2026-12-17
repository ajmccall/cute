import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { randomUUID } from 'node:crypto';
import { createServer } from '../src/server.js';
import { createTestGoogle } from '../test-support/google.js';
import { playableGame, auth } from '../test-support/players.js';

test('double waits for responder, take preserves turn, and decline awards the old stake', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'cube-')), db = join(dir, 'db'), google = createTestGoogle();
  let app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const game = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
    const s = { white: game.white.token, black: game.black.token };
    let revision = game.revision;
    const send = (seat: 'white' | 'black', kind: string, fields: object = {}) =>
      app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(s[seat]), payload: { actionId: randomUUID(), gameId: game.game.id, expectedRevision: revision, kind, ...fields } });
    assert.equal((await send('black', 'offerDouble')).statusCode, 422);
    const offered = await send('white', 'offerDouble'); assert.equal(offered.statusCode, 200, offered.body); revision = offered.json().game.revision; assert.equal(offered.json().game.state, 'awaitingDouble'); assert.deepEqual(offered.json().game.pendingDouble, { offerer: 'white', responder: 'black' }); assert.equal(offered.json().game.stake, 1);
    assert.equal((await send('white', 'take')).statusCode, 422); assert.equal((await send('black', 'resign')).statusCode, 422); assert.equal((await send('white', 'move', { from: 'e2', to: 'e4' })).statusCode, 422);
    await app.close();
    app = createServer(db, Date.now, undefined, google.verifier);
    const taken = await send('black', 'take'); assert.equal(taken.statusCode, 200, taken.body); revision = taken.json().game.revision; assert.equal(taken.json().game.stake, 2); assert.equal(taken.json().game.nextDoubler, 'black');
    assert.equal((await send('white', 'offerDouble')).statusCode, 422);
    const moved = await send('white', 'move', { from: 'e2', to: 'e4' }); assert.equal(moved.statusCode, 200, moved.body); revision = moved.json().game.revision;
    const secondOffer = await send('black', 'offerDouble'); assert.equal(secondOffer.statusCode, 200, secondOffer.body); revision = secondOffer.json().game.revision;
    const declined = await send('white', 'decline'); assert.equal(declined.statusCode, 200, declined.body); revision = declined.json().game.revision; assert.equal(declined.json().game.state, 'betweenGames'); assert.deepEqual(declined.json().game.result, { winner: 'black', reason: 'doubleDeclined', awardHalfPoints: { white: 0, black: 4 } });
    assert.equal((await send('black', 'move', { from: 'e7', to: 'e5' })).statusCode, 422);
  } finally { await app.close(); rmSync(dir, { recursive: true, force: true }); }
});

test('resignation is accepted only on the turn and survives retry', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'resign-')), db = join(dir, 'db'), google = createTestGoogle();
  let app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const game = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
    const action = { actionId: randomUUID(), gameId: game.game.id, expectedRevision: game.revision, kind: 'resign' };
    const send = (seat: 'white' | 'black') => app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(game[seat].token), payload: action });
    assert.equal((await send('black')).statusCode, 422);
    const r = await send('white'); assert.equal(r.statusCode, 200, r.body); assert.deepEqual(r.json().game.result, { winner: 'black', reason: 'resignation', awardHalfPoints: { white: 0, black: 2 } });
    await app.close();
    app = createServer(db, Date.now, undefined, google.verifier);
    const retry = await send('white'); assert.equal(retry.statusCode, 200, retry.body); assert.equal(retry.json().acceptedRevision, game.revision + 1);
  } finally { await app.close(); rmSync(dir, { recursive: true, force: true }); }
});

test('cube reaches 64 and then neither seat can offer again', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'cube-cap-')), db = join(dir, 'db'), google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const game = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
    let revision = game.revision;
    const send = async (seat: 'white' | 'black', kind: string, fields: object = {}) =>
      app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(game[seat].token), payload: { actionId: randomUUID(), gameId: game.game.id, expectedRevision: revision, kind, ...fields } });
    const moves = [['white', 'e2', 'e4'], ['black', 'e7', 'e5'], ['white', 'g1', 'f3'], ['black', 'g8', 'f6'], ['white', 'b1', 'c3']] as const;
    for (let i = 0; i < 6; i++) {
      const offerer = i % 2 ? 'black' : 'white', responder = i % 2 ? 'white' : 'black';
      const offer = await send(offerer, 'offerDouble'); assert.equal(offer.statusCode, 200, offer.body); revision = offer.json().game.revision;
      const take = await send(responder, 'take'); assert.equal(take.statusCode, 200, take.body); revision = take.json().game.revision; assert.equal(take.json().game.stake, 2 ** (i + 1));
      if (i < 5) {
        const [seat, from, to] = moves[i];
        const moved = await send(seat, 'move', { from, to }); assert.equal(moved.statusCode, 200, moved.body); revision = moved.json().game.revision;
      }
    }
    assert.equal((await send('black', 'offerDouble')).statusCode, 422);
  } finally { await app.close(); rmSync(dir, { recursive: true, force: true }); }
});

// The opening milestone line: eleven legal moves that meet it on the last one, with no captures.
const openingLine = 'b1c3 b8c6 g1f3 g8f6 d2d3 a7a6 c1g5 h7h6 e2e3 g7g6 f1e2'.split(' ');
// Voluntary offer and take pairs, each followed by the next opening move, so the whole line reaches one milestone.
const deliberate = (pairs: number) => { const steps: { double?: boolean; squares?: string }[] = []; for (let i = 0; i < pairs; i++) { steps.push({ double: true }); if (openingLine[i]) steps.push({ squares: openingLine[i] }); } for (const squares of openingLine.slice(pairs)) steps.push({ squares }); return steps; };

async function deliberateGame(pairs: number) {
  const dir = mkdtempSync(join(tmpdir(), 'deliberate-')), db = join(dir, 'db'), google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  const matched = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
  const s = { white: matched.white.token, black: matched.black.token };
  const game = matched.game;
  let revision = matched.revision, pair = 0, last: any;
  const send = async (seat: 'white' | 'black', kind: string, fields: object = {}) =>
    app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(s[seat]), payload: { actionId: randomUUID(), gameId: game.id, expectedRevision: revision, kind, ...fields } });
  const play = async () => {
    for (const step of deliberate(pairs)) {
      if (step.double) {
        const offerer = pair % 2 ? 'black' : 'white', responder = pair % 2 ? 'white' : 'black';
        const offer = await send(offerer, 'offerDouble'); assert.equal(offer.statusCode, 200, offer.body); revision = offer.json().game.revision;
        const take = await send(responder, 'take'); assert.equal(take.statusCode, 200, take.body); revision = take.json().game.revision; assert.equal(take.json().game.stake, 2 ** (pair + 1)); pair++;
      } else {
        const seat = openingLine.indexOf(step.squares!) % 2 ? 'black' : 'white';
        const reply = await send(seat, 'move', { from: step.squares!.slice(0, 2), to: step.squares!.slice(2) });
        assert.equal(reply.statusCode, 200, reply.body); revision = reply.json().game.revision; last = reply.json().game;
      }
    }
  };
  const bothContinue = async (decisionId: string) => {
    let game: any;
    for (const seat of ['white', 'black'] as const) {
      const reply = await send(seat, 'answerAutomatic', { decisionId, answer: 'continue' });
      assert.equal(reply.statusCode, 200, reply.body); game = reply.json().game; revision = game.revision;
    }
    return game;
  };
  return { dir, db, seats: s, app: () => app, play, state: () => last, send, bothContinue };
}

test('an automatic decision at a stake of 32 proposes 64 and a voluntary take does not delay it', async () => {
  const game = await deliberateGame(5);
  try {
    await game.play();
    const pending = game.state();
    assert.equal(pending.state, 'awaitingAutomatic'); assert.equal(pending.stake, 32);
    assert.equal(pending.pendingAutomatic.currentStake, 32); assert.equal(pending.pendingAutomatic.proposedStake, 64);
    const resolved = await game.bothContinue(pending.pendingAutomatic.decisionId);
    assert.equal(resolved.state, 'playing'); assert.equal(resolved.stake, 64);
  } finally { game.app().close(); rmSync(game.dir, { recursive: true, force: true }); }
});

test('no automatic prompt appears once the stake is 64', async () => {
  const game = await deliberateGame(6);
  try {
    await game.play();
    const final = game.state();
    assert.equal(final.stake, 64); assert.equal(final.state, 'playing'); assert.equal(final.pendingAutomatic, null); assert.equal(final.automaticOutcome, null);
  } finally { game.app().close(); rmSync(game.dir, { recursive: true, force: true }); }
});

test('resolving an automatic decision keeps the voluntary offer right it inherited', async () => {
  const game = await deliberateGame(1);
  try {
    await game.play();
    const pending = game.state();
    assert.equal(pending.state, 'awaitingAutomatic'); assert.equal(pending.stake, 2); assert.equal(pending.nextDoubler, 'black');
    const resolved = await game.bothContinue(pending.pendingAutomatic.decisionId);
    assert.equal(resolved.stake, 4); assert.equal(resolved.nextDoubler, 'black');
    assert.equal((await game.send('white', 'offerDouble')).statusCode, 422);
    const offer = await game.send('black', 'offerDouble'); assert.equal(offer.statusCode, 200, offer.body); assert.equal(offer.json().game.state, 'awaitingDouble');
  } finally { game.app().close(); rmSync(game.dir, { recursive: true, force: true }); }
});
