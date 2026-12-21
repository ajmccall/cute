import { test, type TestContext } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { networkInterfaces, tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawn, spawnSync } from 'node:child_process';
import { get } from 'node:https';
import { once } from 'node:events';
import { createInterface } from 'node:readline';
import { randomUUID } from 'node:crypto';
import { createServer } from '../src/server.js';
import { createTestGoogle } from '../test-support/google.js';
import { certificate, request } from '../test-support/https.js';

function files(t: TestContext) {
  const dir = mkdtempSync(join(tmpdir(), 'open-matches-'));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  return { db: join(dir, 'game.sqlite'), ...certificate(dir) };
}

test('requesting administration without a password or on the Player port fails closed', t => {
  const { db, key, cert } = files(t);
  for (const [port, password, message] of [['0', '', 'CUTE_ADMIN_PASSWORD'], ['8443', 'test', 'separate port']]) {
    const result = spawnSync(process.execPath, ['--import', 'tsx', 'src/cli.ts', 'serve', '--db', db,
      '--host', '127.0.0.1', '--port', port, '--key', key, '--cert', cert, '--google-client-id', 'test', '--admin-port', port],
    { env: { ...process.env, CUTE_ADMIN_PASSWORD: password }, encoding: 'utf8', timeout: 3000 });
    assert.equal(result.status, 1);
    assert.ok(result.stderr.includes(message), result.stderr);
  }
});

const password = randomUUID();
const basic = (secret: string) => `Basic ${Buffer.from(`operator:${secret}`).toString('base64')}`;
const authorization = basic(password);
const listPath = '/api/open-matches';

test('the CLI serves the dashboard only over separate loopback HTTPS with Basic authentication', async t => {
  const { db, key, cert, tls } = files(t);
  const child = spawn(process.execPath, ['--import', 'tsx', 'src/cli.ts', 'serve', '--db', db,
    '--host', '127.0.0.1', '--port', '0', '--key', key, '--cert', cert, '--google-client-id', 'test', '--admin-port', '0'],
  { env: { ...process.env, CUTE_ADMIN_PASSWORD: password }, timeout: 6000 });
  const exited = once(child, 'exit');
  try {
    const lines = createInterface({ input: child.stdout })[Symbol.asyncIterator]();
    const player = (await lines.next()).value;
    const admin = (await lines.next()).value;
    assert.ok(player && admin);
    assert.match(admin, /^https:\/\/127\.0\.0\.1:\d+$/);
    assert.notEqual(admin, player);
    const ca = tls.cert;
    await assert.rejects(request('GET', admin), { code: 'DEPTH_ZERO_SELF_SIGNED_CERT' });
    // A wildcard listener can also advertise a loopback URL. Try this host's other interface when available.
    const lan = Object.values(networkInterfaces()).flat().find(ip => ip?.family === 'IPv4' && !ip.internal);
    if (lan) {
      const url = new URL(listPath, admin);
      url.hostname = lan.address;
      await assert.rejects(request('GET', url.href, { ca }), { code: 'ECONNREFUSED' });
    }
    for (const path of ['/', '/dashboard.js', '/dashboard.css', listPath]) {
      assert.equal((await request('GET', player + path, { ca, authorization })).status, 404);
      for (const header of [undefined, basic('wrong')]) {
        const denied = await request('GET', admin + path, { ca, authorization: header });
        assert.equal(denied.status, 401);
        assert.equal(denied.headers['cache-control'], 'no-store');
        assert.equal(denied.headers['www-authenticate'], 'Basic realm="Open matches", charset="UTF-8"');
        assert.deepEqual(denied.body, { error: 'invalidCredential' });
      }
      const reply = await request('GET', admin + path, { ca, authorization });
      assert.equal(reply.status, 200);
      assert.equal(reply.headers['cache-control'], 'no-store');
      if (path === '/') assert.match(reply.text, /<h1>Open matches/);
      if (path === listPath) assert.deepEqual(reply.body, { matches: [] });
    }
    assert.equal((await request('GET', admin + '/v1/me/game', { ca, authorization })).status, 404);
    assert.equal((await request('POST', admin + listPath, { ca, authorization })).status, 404);
  } finally { child.kill(); await exited; }
});

const start = Date.parse('2026-01-02T03:04:05.000Z');
async function service(t: TestContext, clock?: () => number) {
  const { db, tls } = files(t);
  const google = createTestGoogle();
  let now = start;
  const readTime = clock ?? (() => now);
  async function listen() {
    const app = createServer(db, readTime, tls, google.verifier);
    const player = await app.listen({ host: '127.0.0.1', port: 0 });
    const admin = await app.listenForOperator(0, password);
    return { app, player, admin };
  }
  let running = await listen();
  t.after(() => running.app.close());
  const ca = tls.cert;
  async function play(path: string, token?: string, body?: object, method = body ? 'POST' : 'GET', status = 200) {
    const reply = await request(method, running.player + '/v1/' + path, { ca, token, body });
    assert.equal(reply.status, status, `${path}: ${reply.status}`);
    return reply.body;
  }
  async function signIn(name: string): Promise<string> {
    const nonce = randomUUID();
    const idToken = google.sign(nonce, { sub: randomUUID() }, { nowMs: readTime() });
    const { playerToken } = await play('sessions', undefined, { nonce, idToken });
    await play('me/name', playerToken, { name }, 'PUT');
    return playerToken;
  }
  const readList = () => request('GET', running.admin + listPath, { ca, authorization });
  async function list() {
    const reply = await readList();
    assert.equal(reply.status, 200, reply.text);
    return reply.body.matches;
  }
  const join = (token: string) => play('me/joins', token, { joinId: randomUUID(), target: 15 });
  async function pair() {
    const ada = await signIn('Ada'), grace = await signIn('Grace');
    const { seat } = await join(ada);
    const { game } = await join(grace);
    const white = seat === 'white' ? ada : grace;
    const black = seat === 'white' ? grace : ada;
    return { white, black, game };
  }
  async function act(token: string, game: { id: string; revision: number }, kind: string, extra = {}) {
    const result = await play('me/game/actions', token, {
      actionId: randomUUID(), gameId: game.id, expectedRevision: game.revision, kind, ...extra,
    });
    return result.game;
  }
  return {
    play, signIn, readList, list, join, pair, act,
    advance(ms: number) { now += ms; },
    async restart() {
      await running.app.close();
      running = await listen();
    },
    async discardList() {
      const req = get(running.admin + listPath, { ca, headers: { authorization } });
      const [response] = await once(req, 'response');
      response.destroy();
      assert.equal(response.statusCode, 200);
    },
    reset(matchId: string) {
      const result = spawnSync(process.execPath, ['--import', 'tsx', 'src/cli.ts', 'reset', '--db', db, '--match', matchId]);
      assert.equal(result.status, 0);
    },
    operatorWithPlayerToken: (path: string, token: string) => request('GET', running.admin + path, { ca, token }),
  };
}

test('a Player token never authorizes the dashboard or list', async t => {
  const s = await service(t);
  const token = await s.signIn('Ada');
  for (const path of ['/', listPath]) {
    const denied = await s.operatorWithPlayerToken(path, token);
    assert.equal(denied.status, 401);
    assert.match(String(denied.headers['www-authenticate']), /^Basic /);
  }
});

test('a failed Open matches read returns only an internal error, not an empty list', async t => {
  const s = await service(t, () => { throw new Error('clock unavailable'); });
  const failed = await s.readList();
  assert.equal(failed.status, 500);
  assert.equal(failed.headers['cache-control'], 'no-store');
  assert.deepEqual(failed.body, { error: 'internalError' });
});

test('both waiting Seat assignments show one vacancy until cancellation', async t => {
  const s = await service(t);
  const token = await s.signIn('Ada');
  const seats = new Set<string>();
  for (let i = 0; i < 100 && seats.size < 2; i++) {
    const { game, seat } = await s.join(token);
    seats.add(seat);
    const ada = { name: 'Ada', points: 0 };
    assert.deepEqual(await s.list(), [{
      matchId: game.match.id, gameId: game.id, createdAt: '2026-01-02T03:04:05.000Z',
      white: seat === 'white' ? ada : null, black: seat === 'black' ? ada : null,
      stake: 1, status: 'waiting',
    }]);
    await s.play('me/cancel-waiting', token, { cancelId: randomUUID() });
    assert.deepEqual(await s.list(), []);
  }
  assert.equal(seats.size, 2);
});

test('newest matches come first; public turns, stake and offers never reveal a Queued move', async t => {
  const s = await service(t);
  const { white, black, game } = await s.pair();
  const first = {
    matchId: game.match.id, gameId: game.id, createdAt: '2026-01-02T03:04:05.000Z',
    white: { name: game.names.white, points: 0 }, black: { name: game.names.black, points: 0 },
    stake: 1, status: 'whiteToMove',
  };
  assert.deepEqual(await s.list(), [first]);
  s.advance(1000);
  const { game: next, seat } = await s.join(await s.signIn('Lin'));
  const lin = { name: 'Lin', points: 0 };
  const waiting = {
    matchId: next.match.id, gameId: next.id, createdAt: '2026-01-02T03:04:06.000Z',
    white: seat === 'white' ? lin : null, black: seat === 'black' ? lin : null,
    stake: 1, status: 'waiting',
  };
  const doubled = await s.act(white, game, 'offerDouble');
  assert.deepEqual(await s.list(), [waiting, { ...first, status: 'awaitingDouble' }]);
  const taken = await s.act(black, doubled, 'take');
  const draw = await s.act(white, taken, 'offerDraw');
  const pending = [waiting, { ...first, stake: 2, status: 'awaitingDraw' }];
  assert.deepEqual(await s.list(), pending);
  const queued = await s.act(white, draw, 'queueMove', { from: 'e2', to: 'e4' });
  assert.deepEqual(await s.list(), pending);
  assert.deepEqual(await s.play('me/game', white), { game: queued });
  await s.act(black, draw, 'declineDraw');
  assert.deepEqual(await s.list(), [waiting, { ...first, stake: 2, status: 'blackToMove' }]);
});

test('reads observe the original waiting deadline without cleanup or timing out paired matches', async t => {
  const s = await service(t);
  const { game } = await s.pair();
  const lin = await s.signIn('Lin');
  const waiting = await s.join(lin);
  const both = await s.list();
  assert.deepEqual(both.map((m: { matchId: string }) => m.matchId), [waiting.game.match.id, game.match.id]);
  s.advance(86_400_000 - 1);
  assert.deepEqual(await s.list(), both);
  s.advance(1);
  assert.deepEqual(await s.list(), [both[1]]);
  // No Player operation has triggered cleanup: reversing the test clock must still find the record.
  s.advance(-1);
  assert.deepEqual(await s.list(), both);
  s.advance(86_400_000);
  assert.deepEqual(await s.play('me/game', lin, undefined, 'GET', 410), { error: 'gameExpired' });
  assert.deepEqual(await s.list(), [both[1]]);
});

test('concession without a Game result, reaching the Target and operator reset each remove the match', async t => {
  const s = await service(t);
  const { white, black, game } = await s.pair();
  const conceded = await s.act(white, game, 'leaveMatch');
  assert.equal(conceded.result, null);
  assert.deepEqual(await s.list(), []);

  const { seat } = await s.join(white);
  let current = (await s.join(black)).game;
  const [first, second] = seat === 'white' ? [white, black] : [black, white];
  for (const [offerer, responder, move] of [
    [first, second, 'e2e4'], [second, first, 'e7e5'], [first, second, 'd2d4'], [second, first, 'd7d5'],
  ]) {
    current = await s.act(offerer, current, 'offerDouble');
    current = await s.act(responder, current, 'take');
    current = await s.act(offerer, current, 'move', { from: move.slice(0, 2), to: move.slice(2) });
  }
  assert.equal((await s.list())[0].stake, 16);
  const over = await s.act(first, current, 'resign');
  assert.equal(over.match.result.reason, 'targetReached');
  assert.deepEqual(await s.list(), []);

  await s.join(white);
  const paired = await s.join(black);
  assert.equal((await s.list()).length, 1);
  s.reset(paired.game.match.id);
  assert.deepEqual(await s.list(), []);
});

test('an Automatic double stays public but a private answer is invisible and unaffected by list reads', async t => {
  const s = await service(t);
  const { white, black, game } = await s.pair();
  let current = game;
  const opening = 'b1c3 b8c6 g1f3 g8f6 d2d3 a7a6 c1g5 h7h6 e2e3 g7g6 f1e2'.split(' ');
  for (const [i, move] of opening.entries()) {
    current = await s.act(i % 2 ? black : white, current, 'move', { from: move.slice(0, 2), to: move.slice(2) });
  }
  const pending = [{
    matchId: game.match.id, gameId: game.id, createdAt: '2026-01-02T03:04:05.000Z',
    white: { name: game.names.white, points: 0 }, black: { name: game.names.black, points: 0 },
    stake: 1, status: 'awaitingAutomatic',
  }];
  assert.deepEqual(await s.list(), pending);
  const { decisionId } = current.pendingAutomatic;
  const answered = await s.act(white, current, 'answerAutomatic', { decisionId, answer: 'stop' });
  assert.deepEqual(await s.list(), pending);
  assert.deepEqual(await s.play('me/game', white), { game: answered });
  await s.act(black, current, 'answerAutomatic', { decisionId, answer: 'stop' });
  assert.deepEqual(await s.list(), [{
    ...pending[0], status: 'betweenGames',
    white: { name: game.names.white, points: 0.5 }, black: { name: game.names.black, points: 0.5 },
  }]);
});

test('concurrent reads, discarded reply, retry and restart preserve readiness; points and names follow Players across Seat swaps', async t => {
  const s = await service(t);
  const { white, black, game } = await s.pair();
  const between = await s.act(white, game, 'resign');
  const row = {
    matchId: game.match.id, gameId: game.id, createdAt: '2026-01-02T03:04:05.000Z',
    white: { name: game.names.white, points: 0 }, black: { name: game.names.black, points: 1 },
    stake: 1, status: 'betweenGames',
  };
  assert.deepEqual(await s.list(), [row]);
  await s.act(white, between, 'nextGame');
  const views = () => Promise.all([s.play('me/game', white), s.play('me/game', black)]);
  const before = await views();
  assert.deepEqual(before[0].game.match.ready, { white: true, black: false });
  await s.discardList();
  assert.deepEqual(await Promise.all([s.list(), s.list(), s.list()]), [[row], [row], [row]]);
  assert.deepEqual(await views(), before);
  await s.restart();
  assert.deepEqual(await s.list(), [row]);
  assert.deepEqual(await views(), before);
  s.advance(1000);
  const next = await s.act(black, between, 'nextGame');
  assert.notEqual(next.id, game.id);
  assert.deepEqual(await s.list(), [{
    ...row, gameId: next.id, white: row.black, black: row.white, status: 'whiteToMove',
  }]);
});
