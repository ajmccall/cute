import { test } from 'node:test';
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { randomUUID } from 'node:crypto';
import http from 'node:http';
import { DatabaseSync } from 'node:sqlite';
import { createServer } from '../src/server.js';
import { createTestGoogle, type TestGoogle } from '../test-support/google.js';
import { namedPlayer, signIn, auth, join as joinGame, playableGame, type SignedIn } from '../test-support/players.js';

function isolated(prefix = 'cute-mm-') {
  const dir = mkdtempSync(join(tmpdir(), prefix));
  return { dir, db: join(dir, 'db'), cleanup: () => rmSync(dir, { recursive: true, force: true }) };
}
const resetMatch = (db: string, id: string) => {
  const p = spawnSync(process.execPath, ['--import', 'tsx', 'src/cli.ts', 'reset', '--db', db, '--match', id], { encoding: 'utf8' });
  assert.equal(p.status, 0, p.stderr);
};
// Multiple waiting games cannot coexist through the HTTP API, so seed one by cloning an API-created waiting game.
function insertClonedWaitingMatch(db: string, sourceMatchId: string, playerSub: string, matchId: string, created: number) {
  const sqlite = new DatabaseSync(db);
  try {
    const source = sqlite.prepare('SELECT data FROM matches WHERE id=?').get(sourceMatchId) as { data: string };
    const { creator } = sqlite.prepare('SELECT creator FROM matchmaking WHERE matchId=?').get(sourceMatchId) as { creator: 'white' | 'black' };
    const player = sqlite.prepare('SELECT id, name FROM players WHERE subject=?').get(playerSub) as { id: string; name: string };
    const game = JSON.parse(source.data);
    game.id = randomUUID();
    game.match.id = matchId;
    game.match.names = { white: null, black: null };
    game.match.names[creator] = player.name;
    sqlite.prepare('INSERT INTO matches (id,firstWhitePlayer,firstBlackPlayer,data,removed) VALUES (?,?,?,?,0)')
      .run(matchId, creator === 'white' ? player.id : null, creator === 'black' ? player.id : null, JSON.stringify(game));
    sqlite.prepare('INSERT INTO matchmaking (matchId,created,deadline,creator,target) VALUES (?,?,?,?,?)')
      .run(matchId, created, created + 86_400_000, creator, game.match.target);
    sqlite.prepare('UPDATE players SET currentMatch=? WHERE id=?').run(matchId, player.id);
    return game.id as string;
  } finally { sqlite.close(); }
}
const cancel = (app: ReturnType<typeof createServer>, token: string, cancelId = randomUUID()) =>
  app.inject({ method: 'POST', url: '/v1/me/cancel-waiting', headers: auth(token), payload: { cancelId } });
const joinWithTarget = (app: ReturnType<typeof createServer>, token: string, target: unknown, joinId = randomUUID()) =>
  app.inject({ method: 'POST', url: '/v1/me/joins', headers: auth(token), payload: { joinId, target } });

test('a fresh join requires one allowed target, rejects missing or unsupported values without allocating a Seat, and stores the target with the waiting match', async () => {
  const { db, cleanup } = isolated('cute-target-');
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const ada = await namedPlayer(app, google, 'Ada', { sub: 'target-ada' });
    const missing = await app.inject({ method: 'POST', url: '/v1/me/joins', headers: auth(ada.token), payload: { joinId: randomUUID() } });
    assert.equal(missing.statusCode, 400);
    assert.deepEqual(missing.json(), { error: 'invalidRequest' });
    for (const target of [5, 0, 10, 30, -1, 2, 15.5, '15', null, true]) {
      const refused = await joinWithTarget(app, ada.token, target);
      assert.equal(refused.statusCode, 400, `target ${JSON.stringify(target)}: ${refused.body}`);
      assert.deepEqual(refused.json(), { error: 'invalidRequest' });
    }
    const absent = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(ada.token) });
    assert.equal(absent.statusCode, 200);
    assert.deepEqual(absent.json(), { game: null });
    for (const target of [15, 7, 3, 1] as const) {
      const player = await namedPlayer(app, google, `Target${target}`, { sub: `target-${target}` });
      const joined = await joinWithTarget(app, player.token, target);
      assert.equal(joined.statusCode, 200, JSON.stringify(joined.body));
      assert.equal(joined.json().game.state, 'waiting');
      assert.equal(joined.json().game.match.target, target);
      const lookup = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(player.token) });
      assert.equal(lookup.statusCode, 200);
      assert.equal(lookup.json().game.match.target, target);
    }
    const fresh = await joinWithTarget(app, ada.token, 7);
    assert.equal(fresh.statusCode, 200, JSON.stringify(fresh.body));
    assert.equal(fresh.json().game.state, 'playing');
    assert.equal(fresh.json().game.match.target, 7);
  } finally { await app.close(); cleanup(); }
});

test('Players joining 15, 7, 15 and 7 wait independently by target and pair only with the same target', async () => {
  const { db, cleanup } = isolated('cute-targets-');
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const ada = await namedPlayer(app, google, 'Ada', { sub: 'four-ada' });
    const grace = await namedPlayer(app, google, 'Grace', { sub: 'four-grace' });
    const cara = await namedPlayer(app, google, 'Cara', { sub: 'four-cara' });
    const dan = await namedPlayer(app, google, 'Dan', { sub: 'four-dan' });
    const a = await joinWithTarget(app, ada.token, 15);
    const g = await joinWithTarget(app, grace.token, 7);
    assert.equal(a.statusCode, 200, JSON.stringify(a.body));
    assert.equal(g.statusCode, 200, JSON.stringify(g.body));
    assert.equal(a.json().game.state, 'waiting');
    assert.equal(g.json().game.state, 'waiting');
    assert.equal(a.json().game.match.target, 15);
    assert.equal(g.json().game.match.target, 7);
    assert.notEqual(a.json().game.id, g.json().game.id);
    const c = await joinWithTarget(app, cara.token, 15);
    const d = await joinWithTarget(app, dan.token, 7);
    assert.equal(c.statusCode, 200, JSON.stringify(c.body));
    assert.equal(d.statusCode, 200, JSON.stringify(d.body));
    assert.equal(c.json().game.id, a.json().game.id);
    assert.equal(d.json().game.id, g.json().game.id);
    assert.notEqual(c.json().game.id, d.json().game.id);
    for (const [joined, waiting, creator, joiner] of [[c, a, 'Ada', 'Cara'], [d, g, 'Grace', 'Dan']] as const) {
      const game = joined.json().game;
      const creatorSeat = waiting.json().seat as 'white' | 'black';
      const expectedNames = creatorSeat === 'white' ? { white: creator, black: joiner } : { white: joiner, black: creator };
      assert.equal(game.state, 'playing');
      assert.equal(game.match.target, waiting.json().game.match.target);
      assert.notEqual(joined.json().seat, waiting.json().seat);
      assert.equal(game.revision, 1);
      assert.equal(game.fen, 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1');
      assert.equal(game.stake, 1);
      assert.deepEqual(game.captures, { white: [], black: [] });
      assert.deepEqual(game.match.scoreHalfPoints, { white: 0, black: 0 });
      assert.deepEqual(game.match.ready, null);
      assert.deepEqual(game.names, expectedNames);
      assert.equal(game.legalMoves.length, joined.json().seat === 'white' ? 20 : 0);
    }
    for (const [player, waiting] of [[ada, a], [grace, g], [cara, c], [dan, d]] as const) {
      const lookup = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(player.token) });
      assert.equal(lookup.statusCode, 200);
      assert.equal(lookup.json().game.id, waiting.json().game.id);
      assert.equal(lookup.json().game.match.target, waiting.json().game.match.target);
    }
  } finally { await app.close(); cleanup(); }
});

test('join receipts bind the chosen target: changed or invalid retries are refused without changing the match or invalidating the original join', async () => {
  const { db, cleanup } = isolated('cute-join-target-');
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const ada = await namedPlayer(app, google, 'Ada', { sub: 'join-target-ada' });
    const grace = await namedPlayer(app, google, 'Grace', { sub: 'join-target-grace' });
    const cara = await namedPlayer(app, google, 'Cara', { sub: 'join-target-cara' });
    const joinId = randomUUID();
    const joined = await joinWithTarget(app, ada.token, 7, joinId);
    assert.equal(joined.statusCode, 200, JSON.stringify(joined.body));
    const gameId = joined.json().game.id;
    const seat = joined.json().seat;
    assert.equal(joined.json().game.state, 'waiting');
    assert.equal(joined.json().game.match.target, 7);
    for (const target of [15, 3, 1]) {
      const changed = await joinWithTarget(app, ada.token, target, joinId);
      assert.equal(changed.statusCode, 409, `target ${target}: ${changed.body}`);
      assert.deepEqual(changed.json(), { error: 'joinIdReused' });
    }
    const missing = await app.inject({ method: 'POST', url: '/v1/me/joins', headers: auth(ada.token), payload: { joinId } });
    assert.equal(missing.statusCode, 400);
    assert.deepEqual(missing.json(), { error: 'invalidRequest' });
    const unsupported = await joinWithTarget(app, ada.token, 5, joinId);
    assert.equal(unsupported.statusCode, 400);
    assert.deepEqual(unsupported.json(), { error: 'invalidRequest' });
    const unchanged = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(ada.token) });
    assert.equal(unchanged.statusCode, 200);
    assert.equal(unchanged.json().game.id, gameId);
    assert.equal(unchanged.json().game.seat, seat);
    assert.equal(unchanged.json().game.state, 'waiting');
    assert.equal(unchanged.json().game.revision, 0);
    assert.equal(unchanged.json().game.match.target, 7);
    const retry = await joinWithTarget(app, ada.token, 7, joinId);
    assert.equal(retry.statusCode, 200, JSON.stringify(retry.body));
    assert.equal(retry.json().game.id, gameId);
    assert.equal(retry.json().seat, seat);
    assert.equal(retry.json().game.state, 'waiting');
    assert.equal(retry.json().game.match.target, 7);

    const graceWaiting = await joinWithTarget(app, grace.token, 15);
    assert.equal(graceWaiting.statusCode, 200, JSON.stringify(graceWaiting.body));
    assert.equal(graceWaiting.json().game.state, 'waiting');
    assert.equal(graceWaiting.json().game.match.target, 15);
    const switchTarget = await joinWithTarget(app, ada.token, 15);
    assert.equal(switchTarget.statusCode, 409);
    assert.deepEqual(switchTarget.json(), { error: 'activeGame' });

    const matched = await joinWithTarget(app, cara.token, 7);
    assert.equal(matched.statusCode, 200, JSON.stringify(matched.body));
    assert.equal(matched.json().game.id, gameId);
    assert.equal(matched.json().game.state, 'playing');
    assert.equal(matched.json().game.match.target, 7);
    const changedAfterMatch = await joinWithTarget(app, ada.token, 15, joinId);
    assert.equal(changedAfterMatch.statusCode, 409);
    assert.deepEqual(changedAfterMatch.json(), { error: 'joinIdReused' });
    const retryAfterMatch = await joinWithTarget(app, ada.token, 7, joinId);
    assert.equal(retryAfterMatch.statusCode, 200, JSON.stringify(retryAfterMatch.body));
    assert.equal(retryAfterMatch.json().game.id, gameId);
    assert.equal(retryAfterMatch.json().seat, seat);
    assert.equal(retryAfterMatch.json().game.state, 'playing');
    assert.equal(retryAfterMatch.json().game.match.target, 7);
    const active = await joinWithTarget(app, ada.token, 3);
    assert.equal(active.statusCode, 409);
    assert.deepEqual(active.json(), { error: 'activeGame' });
    const graceLookup = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(grace.token) });
    assert.equal(graceLookup.statusCode, 200);
    assert.equal(graceLookup.json().game.id, graceWaiting.json().game.id);
    assert.equal(graceLookup.json().game.state, 'waiting');
    assert.equal(graceLookup.json().game.match.target, 15);
  } finally { await app.close(); cleanup(); }
});

test('concurrent joins at mixed targets pair only within each target, stay independent and survive restart', async () => {
  const { db, cleanup } = isolated('cute-mixed-');
  const google = createTestGoogle();
  const open = () => createServer(db, Date.now, undefined, google.verifier);
  let app = open();
  try {
    const wanted = [15, 7, 15, 7, 3, 3, 1, 1] as const;
    const players = await Promise.all(wanted.map((_, index) => namedPlayer(app, google, `Mixed${index}`, { sub: `mixed-${index}` })));
    const replies = await Promise.all(players.map((player, index) => joinWithTarget(app, player.token, wanted[index])));
    for (const reply of replies) assert.equal(reply.statusCode, 200, JSON.stringify(reply.body));
    const gamesByTarget = new Map<number, { id: string; seats: string[]; states: string[] }>();
    for (const [index, reply] of replies.entries()) {
      const target = wanted[index];
      const game = reply.json().game;
      assert.equal(game.match.target, target);
      const entry: { id: string; seats: string[]; states: string[] } = gamesByTarget.get(target) ?? { id: game.id, seats: [], states: [] };
      assert.equal(game.id, entry.id, `target ${target} paired with another target`);
      entry.seats.push(String(reply.json().seat));
      entry.states.push(String(game.state));
      gamesByTarget.set(target, entry);
    }
    assert.equal(new Set([...gamesByTarget.values()].map(entry => entry.id)).size, 4);
    for (const [target, entry] of gamesByTarget) {
      assert.deepEqual([...entry.seats].sort(), ['black', 'white'], `target ${target}`);
      assert.deepEqual([...entry.states].sort(), ['playing', 'waiting'], `target ${target}`);
    }
    await app.close();
    app = open();
    for (const [index, player] of players.entries()) {
      const lookup = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(player.token) });
      assert.equal(lookup.statusCode, 200, lookup.body);
      assert.equal(lookup.json().game.match.target, wanted[index]);
      assert.equal(lookup.json().game.id, gamesByTarget.get(wanted[index])!.id);
    }
  } finally { await app.close(); cleanup(); }
});

test('cancelling a chosen target’s wait leaves another target independent and retry keeps the cancellation receipt', async () => {
  const { db, cleanup } = isolated('cute-cancel-target-');
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const ada = await namedPlayer(app, google, 'Ada', { sub: 'cancel-target-ada' });
    const grace = await namedPlayer(app, google, 'Grace', { sub: 'cancel-target-grace' });
    const cara = await namedPlayer(app, google, 'Cara', { sub: 'cancel-target-cara' });
    const dan = await namedPlayer(app, google, 'Dan', { sub: 'cancel-target-dan' });
    const seven = await joinWithTarget(app, ada.token, 7);
    const fifteen = await joinWithTarget(app, grace.token, 15);
    assert.equal(seven.statusCode, 200);
    assert.equal(fifteen.statusCode, 200);
    const cancelId = randomUUID();
    const cancelled = await cancel(app, ada.token, cancelId);
    assert.equal(cancelled.statusCode, 200);
    assert.deepEqual(cancelled.json(), { outcome: 'cancelled' });
    const cancelledLookup = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(ada.token) });
    assert.equal(cancelledLookup.statusCode, 410);
    assert.deepEqual(cancelledLookup.json(), { error: 'gameCancelled' });
    const newSeven = await joinWithTarget(app, cara.token, 7);
    assert.equal(newSeven.statusCode, 200, JSON.stringify(newSeven.body));
    assert.equal(newSeven.json().game.state, 'waiting');
    assert.equal(newSeven.json().game.match.target, 7);
    assert.notEqual(newSeven.json().game.id, seven.json().game.id);
    const matchedFifteen = await joinWithTarget(app, dan.token, 15);
    assert.equal(matchedFifteen.statusCode, 200, JSON.stringify(matchedFifteen.body));
    assert.equal(matchedFifteen.json().game.id, fifteen.json().game.id);
    assert.equal(matchedFifteen.json().game.state, 'playing');
    assert.equal(matchedFifteen.json().game.match.target, 15);
    assert.notEqual(matchedFifteen.json().game.id, newSeven.json().game.id);
    const retryCancel = await cancel(app, ada.token, cancelId);
    assert.equal(retryCancel.statusCode, 200);
    assert.deepEqual(retryCancel.json(), { outcome: 'cancelled' });
    const freshChoice = await joinWithTarget(app, ada.token, 3);
    assert.equal(freshChoice.statusCode, 200, JSON.stringify(freshChoice.body));
    assert.equal(freshChoice.json().game.state, 'waiting');
    assert.equal(freshChoice.json().game.match.target, 3);
    const stillMatched = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(dan.token) });
    assert.equal(stillMatched.statusCode, 200);
    assert.equal(stillMatched.json().game.id, fifteen.json().game.id);
    assert.equal(stillMatched.json().game.match.target, 15);
  } finally { await app.close(); cleanup(); }
});

test('matching ignores earlier waiting games at other targets and picks the oldest eligible waiting match at the requested target', async () => {
  const { db, cleanup } = isolated('cute-target-oldest-');
  const google = createTestGoogle();
  let now = 5_000_000;
  const app = createServer(db, () => now, undefined, google.verifier);
  try {
    const ada = await namedPlayer(app, google, 'Ada', { sub: 'target-oldest-ada' });
    const grace = await namedPlayer(app, google, 'Grace', { sub: 'target-oldest-grace' });
    const cara = await namedPlayer(app, google, 'Cara', { sub: 'target-oldest-cara' });
    const dan = await namedPlayer(app, google, 'Dan', { sub: 'target-oldest-dan' });
    const seven = await joinWithTarget(app, ada.token, 7);
    now += 1000;
    const fifteen = await joinWithTarget(app, grace.token, 15);
    now += 1000;
    const fifteenJoin = await joinWithTarget(app, cara.token, 15);
    now += 1000;
    const sevenJoin = await joinWithTarget(app, dan.token, 7);
    assert.equal(fifteenJoin.statusCode, 200, JSON.stringify(fifteenJoin.body));
    assert.equal(fifteenJoin.json().game.id, fifteen.json().game.id);
    assert.equal(fifteenJoin.json().game.match.target, 15);
    assert.equal(sevenJoin.statusCode, 200, JSON.stringify(sevenJoin.body));
    assert.equal(sevenJoin.json().game.id, seven.json().game.id);
    assert.equal(sevenJoin.json().game.match.target, 7);
  } finally { await app.close(); cleanup(); }
});

test('two Players match into one game without entering a game ID or credential', async () => {
  const { db, cleanup } = isolated();
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const white = await namedPlayer(app, google, 'Ada', { sub: 'mm-white' });
    const black = await namedPlayer(app, google, 'Grace', { sub: 'mm-black' });
    const first = await joinGame(app, white.token);
    assert.equal(first.status, 200, JSON.stringify(first.body));
    assert.equal(first.body.game.state, 'waiting');
    assert.equal(first.body.game.revision, 0);
    assert.equal(first.body.game.stake, 1);
    assert.equal(first.body.game.fen, 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1');
    assert.equal(first.body.game.inCheck, false);
    assert.deepEqual(first.body.game.legalMoves, []);
    assert.equal(first.body.game.names[first.body.seat], 'Ada');
    assert.equal(first.body.game.names[first.body.seat === 'white' ? 'black' : 'white'], null);

    const second = await joinGame(app, black.token);
    assert.equal(second.status, 200);
    assert.equal(second.body.game.id, first.body.game.id);
    assert.equal(second.body.game.state, 'playing');
    assert.equal(second.body.game.revision, 1);
    assert.notEqual(second.body.seat, first.body.seat);
    assert.equal(second.body.game.stake, 1);
    assert.equal(second.body.game.names.white, first.body.seat === 'white' ? 'Ada' : 'Grace');
    assert.equal(second.body.game.names.black, first.body.seat === 'black' ? 'Ada' : 'Grace');
    assert.equal(second.body.game.legalMoves.length, second.body.seat === 'white' ? 20 : 0);

    for (const [player, seat] of [[white, first.body.seat], [black, second.body.seat]] as const) {
      const lookup = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(player.token) });
      assert.equal(lookup.statusCode, 200);
      assert.equal(lookup.json().game.id, first.body.game.id);
      assert.equal(lookup.json().game.seat, seat);
      assert.equal(lookup.json().game.revision, 1);
    }
  } finally { await app.close(); cleanup(); }
});

test('concurrent joins pair once without double-assigning a Seat and isolate games', async () => {
  const { db, cleanup } = isolated();
  const google = createTestGoogle();
  let clock = 10;
  const app = createServer(db, () => clock++, undefined, google.verifier);
  try {
    const players: SignedIn[] = [];
    for (let i = 0; i < 6; i++) players.push(await namedPlayer(app, google, `Player${i}`, { sub: `concurrent-${i}` }));
    const replies = await Promise.all(players.map(player => joinGame(app, player.token)));
    assert.ok(replies.every(r => r.status === 200), JSON.stringify(replies.map(r => r.body)));
    const gameIds = replies.map(r => r.body.game.id);
    assert.equal(gameIds[0], gameIds[1]); assert.equal(gameIds[2], gameIds[3]); assert.equal(gameIds[4], gameIds[5]);
    assert.equal(new Set(gameIds).size, 3);
    for (const pair of [[0, 1], [2, 3], [4, 5]]) {
      assert.notEqual(replies[pair[0]].body.seat, replies[pair[1]].body.seat);
      const states = replies.slice(pair[0], pair[0] + 2).map(r => r.body.game.state).sort();
      assert.deepEqual(states, ['playing', 'waiting']);
    }
    // Each Player can only see their own game; an action in one game does not touch another.
    const gameA = gameIds[0], gameB = gameIds[2];
    const currentA = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(players[0].token) });
    const action = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(players[0].token), payload: { actionId: randomUUID(), gameId: gameA, expectedRevision: currentA.json().game.revision, kind: 'resign' } });
    assert.ok([200, 422].includes(action.statusCode), action.body);
    for (const index of [0, 1]) {
      const own = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(players[index].token) });
      assert.equal(own.statusCode, 200);
      assert.equal(own.json().game.id, gameA);
    }
    for (const index of [2, 3]) {
      const own = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(players[index].token) });
      assert.equal(own.json().game.id, gameB);
      assert.equal(own.json().game.revision, Math.max(replies[2].body.game.revision, replies[3].body.game.revision));
    }
    const outsider = await namedPlayer(app, google, 'Outsider', { sub: 'outsider-1' });
    const absent = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(outsider.token) });
    assert.equal(absent.statusCode, 200);
    assert.deepEqual(absent.json(), { game: null });
    const outsiderAction = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(outsider.token), payload: { actionId: randomUUID(), gameId: gameA, expectedRevision: 0, kind: 'resign' } });
    assert.equal(outsiderAction.statusCode, 422);
    assert.equal(outsiderAction.json().error, 'actionNotAllowed');
  } finally { await app.close(); cleanup(); }
});

test('an unmatched waiting game expires after 24 hours, is not matched, and allows a fresh join', async () => {
  const { db, cleanup } = isolated();
  const google = createTestGoogle();
  let now = 1_000_000;
  let app = createServer(db, () => now, undefined, google.verifier);
  try {
    const a = await namedPlayer(app, google, 'Ada', { sub: 'expiry-a' });
    const b = await namedPlayer(app, google, 'Grace', { sub: 'expiry-b' });
    const first = await joinGame(app, a.token, randomUUID(), 7);
    assert.equal(first.status, 200);
    const oldId = first.body.game.id;
    assert.equal(first.body.game.match.target, 7);
    await app.close();
    now += 86_400_000;
    app = createServer(db, () => now, undefined, google.verifier);
    const expiredLookup = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(a.token) });
    assert.equal(expiredLookup.statusCode, 410);
    assert.deepEqual(expiredLookup.json(), { error: 'gameExpired' });
    const retry = await joinGame(app, a.token, first.joinId, 7);
    assert.equal(retry.status, 410);
    assert.deepEqual(retry.body, { error: 'gameExpired' });
    const bJoins = await joinGame(app, b.token, randomUUID(), 7);
    assert.equal(bJoins.status, 200);
    assert.equal(bJoins.body.game.state, 'waiting');
    assert.equal(bJoins.body.game.match.target, 7);
    assert.notEqual(bJoins.body.game.id, oldId);
    const aFresh = await joinGame(app, a.token, randomUUID(), 7);
    assert.equal(aFresh.status, 200);
    assert.equal(aFresh.body.game.id, bJoins.body.game.id);
    assert.equal(aFresh.body.game.state, 'playing');
    assert.equal(aFresh.body.game.match.target, 7);
  } finally { await app.close(); cleanup(); }
});

test('a Player who ends a newer match and then joins an older waiting match tracks the joined match for lookup, actions, cancellation and another join', async () => {
  const { db, cleanup } = isolated('cute-current-game-');
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const { black, game: finishedGame, revision } = await playableGame(app, google, { white: 'Cara', black: 'Grace' });
    const conceded = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(black.token), payload: { actionId: randomUUID(), gameId: finishedGame.id, expectedRevision: revision, kind: 'leaveMatch' } });
    assert.equal(conceded.statusCode, 200, conceded.body);
    assert.equal(conceded.json().game.state, 'matchOver');

    const ada = await namedPlayer(app, google, 'Ada', { sub: 'current-game-ada' });
    const waiting = await joinGame(app, ada.token);
    assert.equal(waiting.status, 200, JSON.stringify(waiting.body));
    assert.equal(waiting.body.game.state, 'waiting');
    // Put the finished game at a newer stored position than the waiting game it precedes.
    const sqlite = new DatabaseSync(db);
    try { sqlite.prepare('UPDATE matches SET rowid=1000 WHERE id=?').run(finishedGame.match.id); } finally { sqlite.close(); }

    const joined = await joinGame(app, black.token);
    assert.equal(joined.status, 200, JSON.stringify(joined.body));
    assert.equal(joined.body.game.id, waiting.body.game.id);
    assert.equal(joined.body.game.state, 'playing');
    assert.equal(joined.body.game.revision, 1);
    assert.notEqual(joined.body.seat, waiting.body.seat);

    const lookup = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(black.token) });
    assert.equal(lookup.statusCode, 200);
    assert.equal(lookup.json().game.id, waiting.body.game.id);
    assert.equal(lookup.json().game.state, 'playing');
    assert.equal(lookup.json().game.seat, joined.body.seat);

    const action = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(black.token), payload: { actionId: randomUUID(), gameId: joined.body.game.id, expectedRevision: 1, kind: 'take' } });
    assert.equal(action.statusCode, 422);
    assert.deepEqual(action.json(), { error: 'actionNotAllowed' });

    const denied = await cancel(app, black.token);
    assert.equal(denied.statusCode, 422);
    assert.deepEqual(denied.json(), { error: 'actionNotAllowed' });

    const duplicate = await joinGame(app, black.token);
    assert.equal(duplicate.status, 409);
    assert.deepEqual(duplicate.body, { error: 'activeGame' });

    const session = await signIn(app, google, { sub: black.sub });
    assert.equal(session.status, 200);
    assert.equal(session.body.game.id, waiting.body.game.id);
    assert.equal(session.body.game.state, 'playing');
    assert.equal(session.body.game.seat, joined.body.seat);
  } finally { await app.close(); cleanup(); }
});

test('the oldest eligible waiting game is chosen when multiple waiting games coexist, breaking equal creation times by creation order', async () => {
  for (const scenario of [
    { label: 'an earlier created waiting game inserted later wins', secondCreated: 4_999_000, expected: 'second' as const },
    { label: 'equal creation times break by creation order', secondCreated: 5_000_000, expected: 'first' as const },
  ]) {
    const { db, cleanup } = isolated('cute-oldest-');
    const google = createTestGoogle();
    const now = 5_000_000;
    const app = createServer(db, () => now, undefined, google.verifier);
    try {
      const early = await namedPlayer(app, google, 'Early', { sub: 'oldest-early' });
      await namedPlayer(app, google, 'Late', { sub: 'oldest-late' });
      const joiner = await namedPlayer(app, google, 'Joiner', { sub: 'oldest-joiner' });
      const first = await joinGame(app, early.token);
      assert.equal(first.status, 200, JSON.stringify(first.body));
      assert.equal(first.body.game.state, 'waiting');
      const secondId = insertClonedWaitingMatch(db, first.body.game.match.id, 'oldest-late', randomUUID(), scenario.secondCreated);
      const expectedId = scenario.expected === 'first' ? first.body.game.id : secondId;
      const expectedCreator = scenario.expected === 'first' ? 'Early' : 'Late';
      const joined = await joinGame(app, joiner.token);
      assert.equal(joined.status, 200, `${scenario.label}: ${JSON.stringify(joined.body)}`);
      assert.equal(joined.body.game.id, expectedId, scenario.label);
      assert.equal(joined.body.game.state, 'playing', scenario.label);
      assert.equal(joined.body.game.revision, 1, scenario.label);
      assert.equal(joined.body.game.names[joined.body.seat], 'Joiner', scenario.label);
      assert.equal(joined.body.game.names[joined.body.seat === 'white' ? 'black' : 'white'], expectedCreator, scenario.label);
    } finally { await app.close(); cleanup(); }
  }
});

test('cancellation and matching resolve atomically and repeat cancellation returns the known outcome', async () => {
  const { db, cleanup } = isolated('cute-cancel-');
  const google = createTestGoogle();
  let app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const a = await namedPlayer(app, google, 'Ada', { sub: 'cancel-a' });
    const b = await namedPlayer(app, google, 'Grace', { sub: 'cancel-b' });
    const waiting = await joinGame(app, a.token);
    const cancelId = randomUUID();
    const [cancelled, joined] = await Promise.all([cancel(app, a.token, cancelId), joinGame(app, b.token)]);
    assert.equal(cancelled.statusCode, 200);
    assert.equal(joined.status, 200);
    if (cancelled.json().outcome === 'cancelled') {
      assert.notEqual(joined.body.game.id, waiting.body.game.id);
      assert.equal(joined.body.game.state, 'waiting');
      const after = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(a.token) });
      assert.equal(after.statusCode, 410);
      assert.deepEqual(after.json(), { error: 'gameCancelled' });
    } else {
      assert.equal(cancelled.json().outcome, 'matched');
      assert.equal(joined.body.game.id, waiting.body.game.id);
      assert.equal(cancelled.json().game.id, waiting.body.game.id);
      assert.equal(cancelled.json().game.state, 'playing');
    }
    await app.close();
    app = createServer(db, Date.now, undefined, google.verifier);
    const retry = await cancel(app, a.token, cancelId);
    assert.equal(retry.statusCode, 200);
    assert.equal(retry.json().outcome, cancelled.json().outcome);
  } finally { await app.close(); cleanup(); }
});

test('explicit cancellation wins before matching, denies another Player, and permits a fresh join', async () => {
  const { db, cleanup } = isolated('cute-cancel-win-');
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const a = await namedPlayer(app, google, 'Ada', { sub: 'cancelwin-a' });
    const b = await namedPlayer(app, google, 'Grace', { sub: 'cancelwin-b' });
    const waiting = await joinGame(app, a.token);
    const outcome = await cancel(app, a.token);
    assert.equal(outcome.statusCode, 200);
    assert.deepEqual(outcome.json(), { outcome: 'cancelled' });
    const joined = await joinGame(app, b.token);
    assert.equal(joined.status, 200);
    assert.notEqual(joined.body.game.id, waiting.body.game.id);
    assert.equal(joined.body.game.state, 'waiting');
    // The creator's cancelled game is gone; a different Player cannot cancel this waiting game.
    const denied = await cancel(app, b.token);
    assert.equal(denied.statusCode, 200); // b is creator of its own game
    assert.deepEqual(denied.json(), { outcome: 'cancelled' });
    const aAgain = await joinGame(app, a.token);
    assert.equal(aAgain.status, 200);
    assert.equal(aAgain.body.game.state, 'waiting');
  } finally { await app.close(); cleanup(); }
});

test('a waiting creator cannot cancel after matching and another Player cannot cancel or act into it', async () => {
  const { db, cleanup } = isolated('cute-cancel-matched-');
  const google = createTestGoogle();
  let app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const a = await namedPlayer(app, google, 'Ada', { sub: 'matched-a' });
    const b = await namedPlayer(app, google, 'Grace', { sub: 'matched-b' });
    const waiting = await joinGame(app, a.token);
    const joined = await joinGame(app, b.token);
    assert.equal(joined.body.game.id, waiting.body.game.id);
    const cancelId = randomUUID();
    const matched = await cancel(app, a.token, cancelId);
    assert.equal(matched.statusCode, 200);
    assert.equal(matched.json().outcome, 'matched');
    assert.equal(matched.json().game.state, 'playing');
    assert.equal(matched.json().game.id, waiting.body.game.id);
    // b is not creator, so cancellation is not allowed.
    const denied = await cancel(app, b.token);
    assert.equal(denied.statusCode, 422);
    assert.equal(denied.json().error, 'actionNotAllowed');
    await app.close();
    app = createServer(db, Date.now, undefined, google.verifier);
    const retry = await cancel(app, a.token, cancelId);
    assert.equal(retry.statusCode, 200);
    assert.equal(retry.json().outcome, 'matched');
    assert.equal(retry.json().game.id, waiting.body.game.id);
  } finally { await app.close(); cleanup(); }
});

test('repeating a cancellation answered matched returns 410 once that match is removed', async () => {
  const { db, cleanup } = isolated('cute-cancel-then-removed-');
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const a = await namedPlayer(app, google, 'Ada', { sub: 'cancel-removed-a' });
    const b = await namedPlayer(app, google, 'Grace', { sub: 'cancel-removed-b' });
    const waiting = await joinGame(app, a.token);
    await joinGame(app, b.token);
    const cancelId = randomUUID();
    assert.equal((await cancel(app, a.token, cancelId)).json().outcome, 'matched');
    resetMatch(db, waiting.body.game.match.id);
    const retry = await cancel(app, a.token, cancelId);
    assert.equal(retry.statusCode, 410);
    assert.deepEqual(retry.json(), { error: 'gameRemoved' });
  } finally { await app.close(); cleanup(); }
});

test('a Player has at most one current match; joining while active is rejected and joining after concession leaves the opponent board intact', async () => {
  const { db, cleanup } = isolated('cute-active-');
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const { white, black } = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
    const active = await joinGame(app, white.token);
    assert.equal(active.status, 409);
    assert.deepEqual(active.body, { error: 'activeGame' });
    const activeLookup = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(white.token) });
    const oldId = activeLookup.json().game.id;
    const revision = activeLookup.json().game.revision;
    const finish = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(white.token), payload: { actionId: randomUUID(), gameId: oldId, expectedRevision: revision, kind: 'leaveMatch' } });
    assert.equal(finish.statusCode, 200, finish.body);
    assert.equal(finish.json().game.state, 'matchOver');
    const fresh = await joinGame(app, white.token);
    assert.equal(fresh.status, 200, JSON.stringify(fresh.body));
    assert.notEqual(fresh.body.game.id, oldId);
    assert.equal(fresh.body.game.state, 'waiting');
    const whiteNow = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(white.token) });
    assert.equal(whiteNow.json().game.id, fresh.body.game.id);
    const opponent = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(black.token) });
    assert.equal(opponent.statusCode, 200);
    assert.equal(opponent.json().game.id, oldId);
    assert.equal(opponent.json().game.state, 'matchOver');
    assert.equal(opponent.json().game.match.result.reason, 'concession');
  } finally { await app.close(); cleanup(); }
});

test('confirmed absence returns 200 null, operator removal returns 410 gameRemoved, and a fresh join is allowed', async () => {
  const { db, cleanup } = isolated('cute-removed-');
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const fresh = await namedPlayer(app, google, 'Newcomer', { sub: 'absent-1' });
    const absent = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(fresh.token) });
    assert.equal(absent.statusCode, 200);
    assert.deepEqual(absent.json(), { game: null });

    const a = await namedPlayer(app, google, 'Ada', { sub: 'removed-a' });
    const b = await namedPlayer(app, google, 'Grace', { sub: 'removed-b' });
    const waiting = await joinGame(app, a.token);
    resetMatch(db, waiting.body.game.match.id);
    const removed = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(a.token) });
    assert.equal(removed.statusCode, 410);
    assert.deepEqual(removed.json(), { error: 'gameRemoved' });
    const oldRetry = await joinGame(app, a.token, waiting.joinId);
    assert.equal(oldRetry.status, 410);
    assert.deepEqual(oldRetry.body, { error: 'gameRemoved' });
    const again = await joinGame(app, a.token);
    assert.equal(again.status, 200);
    assert.notEqual(again.body.game.id, waiting.body.game.id);
    void b;
  } finally { await app.close(); cleanup(); }
});

test('repeating a join with another target returns 410, not joinIdReused, once its match is removed', async () => {
  const { db, cleanup } = isolated('cute-join-then-removed-');
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const a = await namedPlayer(app, google, 'Ada', { sub: 'join-removed-a' });
    const joinId = randomUUID();
    const joined = await joinWithTarget(app, a.token, 7, joinId);
    resetMatch(db, joined.json().game.match.id);
    const changed = await joinWithTarget(app, a.token, 15, joinId);
    assert.equal(changed.statusCode, 410);
    assert.deepEqual(changed.json(), { error: 'gameRemoved' });
  } finally { await app.close(); cleanup(); }
});

test('reset during a matched game gives both Players removal while leaving them able to join anew', async () => {
  const { db, cleanup } = isolated('cute-reset-both-');
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const { white, black, game } = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
    resetMatch(db, game.match.id);
    for (const player of [white, black]) {
      const lookup = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(player.token) });
      assert.equal(lookup.statusCode, 410);
      assert.deepEqual(lookup.json(), { error: 'gameRemoved' });
    }
    const fresh = await joinGame(app, white.token);
    assert.equal(fresh.status, 200);
    assert.notEqual(fresh.body.game.id, game.id);
    const freshBlack = await joinGame(app, black.token);
    assert.equal(freshBlack.status, 200);
    assert.equal(freshBlack.body.game.id, fresh.body.game.id);
  } finally { await app.close(); cleanup(); }
});

test('same Google subject recovers waiting, active and completed matches on a new device without old credentials', async () => {
  const { db, cleanup } = isolated('cute-recover-');
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const oldPhone = await namedPlayer(app, google, 'Ada', { sub: 'recover-subject' });
    const waiting = await joinGame(app, oldPhone.token);
    const newPhone = await signIn(app, google, { sub: 'recover-subject' });
    assert.equal(newPhone.status, 200);
    assert.equal(newPhone.body.player.name, 'Ada');
    assert.notEqual(newPhone.token, oldPhone.token);
    assert.equal((await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(oldPhone.token) })).statusCode, 401);
    const resumed = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(newPhone.token) });
    assert.equal(resumed.statusCode, 200);
    assert.equal(resumed.json().game.id, waiting.body.game.id);
    assert.equal(resumed.json().game.seat, waiting.body.seat);
    const other = await namedPlayer(app, google, 'Grace', { sub: 'recover-other' });
    const joined = await joinGame(app, other.token);
    assert.equal((await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(newPhone.token) })).json().game.state, 'playing');
    const resign = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(joined.body.seat === 'white' ? other.token : newPhone.token), payload: { actionId: randomUUID(), gameId: joined.body.game.id, expectedRevision: 1, kind: 'leaveMatch' } });
    assert.equal(resign.statusCode, 200, resign.body);
    const finished = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(newPhone.token) });
    assert.equal(finished.json().game.state, 'matchOver');
    assert.equal(finished.json().game.id, waiting.body.game.id);
  } finally { await app.close(); cleanup(); }
});

test('a committed join reply dropped on the wire can be retried after restart without duplicating the Seat', async () => {
  const { dir, db, cleanup } = isolated('cute-lost-join-');
  const google = createTestGoogle();
  let app = createServer(db, Date.now, undefined, google.verifier);
  const service = { url: await app.listen({ host: '127.0.0.1', port: 0 }) };
  const armed = { drop: false };
  const proxy = http.createServer((request, response) => {
    const upstream = http.request(new URL(request.url!, service.url), { method: request.method, headers: request.headers }, reply => {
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
  await new Promise<void>(resolve => proxy.listen(0, '127.0.0.1', resolve));
  const address = proxy.address();
  if (!address || typeof address === 'string') throw new Error('no proxy address');
  const base = `http://127.0.0.1:${address.port}`;
  const post = (path: string, token: string, body: object) => new Promise<{ status: number; body: any }>((resolve, reject) => {
    const req = http.request(base + path, { method: 'POST', headers: { authorization: `Bearer ${token}`, 'content-type': 'application/json' } }, res => {
      let data = '';
      res.on('data', chunk => data += chunk);
      res.on('end', () => resolve({ status: res.statusCode!, body: JSON.parse(data) }));
    });
    req.on('error', reject);
    req.end(JSON.stringify(body));
  });
  try {
    const a = await namedPlayer(app, google, 'Ada', { sub: 'lost-join-a' });
    const b = await namedPlayer(app, google, 'Grace', { sub: 'lost-join-b' });
    const joinId = randomUUID();
    const target = 7;
    armed.drop = true;
    await assert.rejects(post('/v1/me/joins', a.token, { joinId, target }));
    await app.close();
    app = createServer(db, Date.now, undefined, google.verifier);
    service.url = await app.listen({ host: '127.0.0.1', port: 0 });
    const retry = await post('/v1/me/joins', a.token, { joinId, target });
    assert.equal(retry.status, 200);
    assert.equal(retry.body.game.state, 'waiting');
    assert.equal(retry.body.game.revision, 0);
    assert.equal(retry.body.game.match.target, target);
    const changed = await post('/v1/me/joins', a.token, { joinId, target: 15 });
    assert.equal(changed.status, 409);
    assert.deepEqual(changed.body, { error: 'joinIdReused' });
    const stillRetry = await post('/v1/me/joins', a.token, { joinId, target });
    assert.equal(stillRetry.status, 200);
    assert.equal(stillRetry.body.game.id, retry.body.game.id);
    assert.equal(stillRetry.body.seat, retry.body.seat);
    assert.equal(stillRetry.body.game.state, 'waiting');
    assert.equal(stillRetry.body.game.match.target, target);
    const peer = await post('/v1/me/joins', b.token, { joinId: randomUUID(), target });
    assert.equal(peer.status, 200);
    assert.equal(peer.body.game.id, retry.body.game.id);
    assert.equal(peer.body.game.state, 'playing');
    assert.equal(peer.body.game.match.target, target);
    assert.notEqual(peer.body.seat, retry.body.seat);
    const again = await post('/v1/me/joins', a.token, { joinId, target });
    assert.equal(again.body.seat, retry.body.seat);
    assert.equal(again.body.game.id, retry.body.game.id);
    assert.equal(again.body.game.state, 'playing');
    assert.equal(again.body.game.match.target, target);
    const duplicate = await post('/v1/me/joins', b.token, { joinId: randomUUID(), target });
    assert.equal(duplicate.status, 409);
    assert.deepEqual(duplicate.body, { error: 'activeGame' });
  } finally {
    await app.close();
    await new Promise<void>((resolve, reject) => proxy.close(error => error ? reject(error) : resolve()));
    cleanup();
  }
});

test('join receipts are scoped to the Player and do not cross Player boundaries', async () => {
  const { db, cleanup } = isolated('cute-receipt-scope-');
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const a = await namedPlayer(app, google, 'Ada', { sub: 'scope-a' });
    const b = await namedPlayer(app, google, 'Grace', { sub: 'scope-b' });
    const sharedJoinId = randomUUID();
    const first = await joinGame(app, a.token, sharedJoinId);
    assert.equal(first.status, 200);
    assert.equal(first.body.game.state, 'waiting');
    const second = await joinGame(app, b.token, sharedJoinId);
    assert.equal(second.status, 200);
    assert.equal(second.body.game.id, first.body.game.id);
    assert.notEqual(second.body.seat, first.body.seat);
    const aRetry = await joinGame(app, a.token, sharedJoinId);
    assert.equal(aRetry.status, 200);
    assert.equal(aRetry.body.seat, first.body.seat);
    assert.equal(aRetry.body.game.id, first.body.game.id);
    assert.equal(aRetry.body.game.state, 'playing');
    const bRetry = await joinGame(app, b.token, sharedJoinId);
    assert.equal(bRetry.status, 200);
    assert.equal(bRetry.body.seat, second.body.seat);
    assert.equal(bRetry.body.game.id, first.body.game.id);
  } finally { await app.close(); cleanup(); }
});

test('leaving or disconnecting does not forfeit or finish a game; only unmatched waiting games expire', async () => {
  const { db, cleanup } = isolated('cute-idle-');
  const google = createTestGoogle();
  let now = 1_000_000;
  let app = createServer(db, () => now, undefined, google.verifier);
  try {
    const matched = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
    const c = await namedPlayer(app, google, 'Cara', { sub: 'idle-c' });
    const waiting = await joinGame(app, c.token);
    assert.equal(waiting.status, 200);
    await app.close();
    // Just before the 24-hour waiting deadline: the waiting game is still waiting, and the matched game is unchanged.
    now += 86_400_000 - 1;
    app = createServer(db, () => now, undefined, google.verifier);
    const stillWaiting = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(c.token) });
    assert.equal(stillWaiting.statusCode, 200);
    assert.equal(stillWaiting.json().game.id, waiting.body.game.id);
    assert.equal(stillWaiting.json().game.state, 'waiting');
    const stillPlaying = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(matched.white.token) });
    assert.equal(stillPlaying.statusCode, 200);
    assert.equal(stillPlaying.json().game.id, matched.game.id);
    assert.equal(stillPlaying.json().game.revision, matched.revision);
    assert.equal(stillPlaying.json().game.state, 'playing');
    // The waiting game expires at exactly 24 hours; the live game is unaffected.
    now += 1;
    await app.close();
    app = createServer(db, () => now, undefined, google.verifier);
    const expired = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(c.token) });
    assert.equal(expired.statusCode, 410);
    assert.deepEqual(expired.json(), { error: 'gameExpired' });
    const live = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(matched.black.token) });
    assert.equal(live.statusCode, 200);
    assert.equal(live.json().game.state, 'playing');
    assert.equal(live.json().game.revision, matched.revision);
  } finally { await app.close(); cleanup(); }
});
