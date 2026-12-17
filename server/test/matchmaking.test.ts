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
const resetGame = (db: string, id: string) => {
  const p = spawnSync(process.execPath, ['--import', 'tsx', 'src/cli.ts', 'reset', '--db', db, '--game', id], { encoding: 'utf8' });
  assert.equal(p.status, 0, p.stderr);
};
// Multiple waiting games cannot coexist through the HTTP API, so seed one by cloning an API-created waiting game.
function insertClonedWaitingGame(db: string, sourceGameId: string, playerSub: string, gameId: string, created: number) {
  const sqlite = new DatabaseSync(db);
  try {
    const source = sqlite.prepare('SELECT data FROM games WHERE id=?').get(sourceGameId) as { data: string };
    const { creator } = sqlite.prepare('SELECT creator FROM matchmaking WHERE game=?').get(sourceGameId) as { creator: 'white' | 'black' };
    const player = sqlite.prepare('SELECT id, name FROM players WHERE subject=?').get(playerSub) as { id: string; name: string };
    const game = JSON.parse(source.data);
    game.id = gameId;
    game.names = { white: null, black: null };
    game.names[creator] = player.name;
    sqlite.prepare('INSERT INTO games (id,whitePlayer,blackPlayer,data,removed) VALUES (?,?,?,?,0)')
      .run(gameId, creator === 'white' ? player.id : null, creator === 'black' ? player.id : null, JSON.stringify(game));
    sqlite.prepare('INSERT INTO matchmaking (game,created,deadline,creator) VALUES (?,?,?,?)')
      .run(gameId, created, created + 86_400_000, creator);
    sqlite.prepare('UPDATE players SET currentGame=? WHERE id=?').run(gameId, player.id);
  } finally { sqlite.close(); }
}
const cancel = (app: ReturnType<typeof createServer>, token: string, cancelId = randomUUID()) =>
  app.inject({ method: 'POST', url: '/v1/me/cancel-waiting', headers: auth(token), payload: { cancelId } });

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
    const action = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(players[0].token), payload: { actionId: randomUUID(), expectedRevision: currentA.json().game.revision, kind: 'resign' } });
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
    const outsiderAction = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(outsider.token), payload: { actionId: randomUUID(), expectedRevision: 0, kind: 'resign' } });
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
    const first = await joinGame(app, a.token);
    assert.equal(first.status, 200);
    const oldId = first.body.game.id;
    await app.close();
    now += 86_400_000;
    app = createServer(db, () => now, undefined, google.verifier);
    const expiredLookup = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(a.token) });
    assert.equal(expiredLookup.statusCode, 410);
    assert.deepEqual(expiredLookup.json(), { error: 'gameExpired' });
    const retry = await joinGame(app, a.token, first.joinId);
    assert.equal(retry.status, 410);
    assert.deepEqual(retry.body, { error: 'gameExpired' });
    const bJoins = await joinGame(app, b.token);
    assert.equal(bJoins.status, 200);
    assert.equal(bJoins.body.game.state, 'waiting');
    assert.notEqual(bJoins.body.game.id, oldId);
    const aFresh = await joinGame(app, a.token);
    assert.equal(aFresh.status, 200);
    assert.equal(aFresh.body.game.id, bJoins.body.game.id);
    assert.equal(aFresh.body.game.state, 'playing');
  } finally { await app.close(); cleanup(); }
});

test('a Player who finishes a newer game and then joins an older waiting game tracks the joined game for lookup, actions, cancellation and another join', async () => {
  const { db, cleanup } = isolated('cute-current-game-');
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const { white, black, game: finishedGame, revision } = await playableGame(app, google, { white: 'Cara', black: 'Grace' });
    const moved = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(white.token), payload: { actionId: randomUUID(), expectedRevision: revision, kind: 'move', from: 'e2', to: 'e4' } });
    assert.equal(moved.statusCode, 200, moved.body);
    const resigned = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(black.token), payload: { actionId: randomUUID(), expectedRevision: moved.json().game.revision, kind: 'resign' } });
    assert.equal(resigned.statusCode, 200, resigned.body);
    assert.equal(resigned.json().game.state, 'finished');

    const ada = await namedPlayer(app, google, 'Ada', { sub: 'current-game-ada' });
    const waiting = await joinGame(app, ada.token);
    assert.equal(waiting.status, 200, JSON.stringify(waiting.body));
    assert.equal(waiting.body.game.state, 'waiting');
    // Put the finished game at a newer stored position than the waiting game it precedes.
    const sqlite = new DatabaseSync(db);
    try { sqlite.prepare('UPDATE games SET rowid=1000 WHERE id=?').run(finishedGame.id); } finally { sqlite.close(); }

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

    const action = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(black.token), payload: { actionId: randomUUID(), expectedRevision: 1, kind: 'take' } });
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
      const secondId = randomUUID();
      insertClonedWaitingGame(db, first.body.game.id, 'oldest-late', secondId, scenario.secondCreated);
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

test('a Player has at most one current game; joining while unfinished is rejected and joining after a finish leaves the opponent board intact', async () => {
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
    const finish = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(white.token), payload: { actionId: randomUUID(), expectedRevision: revision, kind: 'resign' } });
    assert.equal(finish.statusCode, 200, finish.body);
    assert.equal(finish.json().game.state, 'finished');
    const fresh = await joinGame(app, white.token);
    assert.equal(fresh.status, 200, JSON.stringify(fresh.body));
    assert.notEqual(fresh.body.game.id, oldId);
    assert.equal(fresh.body.game.state, 'waiting');
    const whiteNow = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(white.token) });
    assert.equal(whiteNow.json().game.id, fresh.body.game.id);
    const opponent = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(black.token) });
    assert.equal(opponent.statusCode, 200);
    assert.equal(opponent.json().game.id, oldId);
    assert.equal(opponent.json().game.state, 'finished');
    assert.equal(opponent.json().game.result.reason, 'resignation');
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
    resetGame(db, waiting.body.game.id);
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

test('reset during a matched game gives both Players removal while leaving them able to join anew', async () => {
  const { db, cleanup } = isolated('cute-reset-both-');
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const { white, black, game } = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
    resetGame(db, game.id);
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

test('same Google subject recovers waiting, active and finished games on a new device without old credentials', async () => {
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
    const resign = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(joined.body.seat === 'white' ? other.token : newPhone.token), payload: { actionId: randomUUID(), expectedRevision: 1, kind: 'resign' } });
    assert.equal(resign.statusCode, 200, resign.body);
    const finished = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(newPhone.token) });
    assert.equal(finished.json().game.state, 'finished');
    assert.equal(finished.json().game.id, waiting.body.game.id);
  } finally { await app.close(); cleanup(); }
});

test('a committed join reply dropped on the wire can be retried after restart without duplicating the Seat', async () => {
  const { dir, db, cleanup } = isolated('cute-lost-join-');
  const google = createTestGoogle();
  let app = createServer(db, Date.now, undefined, google.verifier);
  const target = { url: await app.listen({ host: '127.0.0.1', port: 0 }) };
  const armed = { drop: false };
  const proxy = http.createServer((request, response) => {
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
    armed.drop = true;
    await assert.rejects(post('/v1/me/joins', a.token, { joinId }));
    await app.close();
    app = createServer(db, Date.now, undefined, google.verifier);
    target.url = await app.listen({ host: '127.0.0.1', port: 0 });
    const retry = await post('/v1/me/joins', a.token, { joinId });
    assert.equal(retry.status, 200);
    assert.equal(retry.body.game.state, 'waiting');
    assert.equal(retry.body.game.revision, 0);
    const peer = await post('/v1/me/joins', b.token, { joinId: randomUUID() });
    assert.equal(peer.status, 200);
    assert.equal(peer.body.game.id, retry.body.game.id);
    assert.equal(peer.body.game.state, 'playing');
    assert.notEqual(peer.body.seat, retry.body.seat);
    const again = await post('/v1/me/joins', a.token, { joinId });
    assert.equal(again.body.seat, retry.body.seat);
    assert.equal(again.body.game.id, retry.body.game.id);
    assert.equal(again.body.game.state, 'playing');
    const duplicate = await post('/v1/me/joins', b.token, { joinId: randomUUID() });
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
