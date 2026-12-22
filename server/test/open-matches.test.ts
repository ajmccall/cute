import { test } from 'node:test';
import assert from 'node:assert/strict';
import { networkInterfaces } from 'node:os';
import { spawn, spawnSync } from 'node:child_process';
import { once } from 'node:events';
import { createInterface } from 'node:readline';
import { randomUUID } from 'node:crypto';
import { request } from '../test-support/https.js';
import { authorization, basic, files, openMatchesPath, password, playersPath, service } from '../test-support/operator.js';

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

test('the CLI serves the Admin dashboard and both lists only over separate loopback HTTPS with Basic authentication', async t => {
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
      const url = new URL(openMatchesPath, admin);
      url.hostname = lan.address;
      await assert.rejects(request('GET', url.href, { ca }), { code: 'ECONNREFUSED' });
    }
    for (const path of ['/', '/dashboard.js', '/dashboard.css', openMatchesPath, playersPath]) {
      assert.equal((await request('GET', player + path, { ca, authorization })).status, 404);
      for (const header of [undefined, basic('wrong')]) {
        const denied = await request('GET', admin + path, { ca, authorization: header });
        assert.equal(denied.status, 401);
        assert.equal(denied.headers['cache-control'], 'no-store');
        assert.equal(denied.headers['www-authenticate'], 'Basic realm="Admin", charset="UTF-8"');
        assert.deepEqual(denied.body, { error: 'invalidCredential' });
      }
      const reply = await request('GET', admin + path, { ca, authorization });
      assert.equal(reply.status, 200);
      assert.equal(reply.headers['cache-control'], 'no-store');
      if (path === '/') assert.match(reply.text, /<title>Admin<\/title>/);
      if (path === openMatchesPath) assert.deepEqual(reply.body, { matches: [] });
      if (path === playersPath) assert.deepEqual(reply.body, { players: [] });
    }
    assert.equal((await request('GET', admin + '/v1/me/game', { ca, authorization })).status, 404);
    assert.equal((await request('POST', admin + openMatchesPath, { ca, authorization })).status, 404);
    assert.equal((await request('POST', admin + playersPath, { ca, authorization })).status, 404);
  } finally { child.kill(); await exited; }
});

test('a Player token never authorizes the dashboard or either list', async t => {
  const s = await service(t);
  const token = await s.signIn('Ada');
  for (const path of ['/', openMatchesPath, playersPath]) {
    const denied = await s.operatorWithPlayerToken(path, token);
    assert.equal(denied.status, 401);
    assert.match(String(denied.headers['www-authenticate']), /^Basic /);
  }
});

test('a failed Open matches read returns only an internal error, not an empty list', async t => {
  const s = await service(t, () => { throw new Error('clock unavailable'); });
  const failed = await s.readOpenMatches();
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
    assert.deepEqual(await s.openMatches(), [{
      matchId: game.match.id, gameId: game.id, createdAt: '2026-01-02T03:04:05.000Z',
      white: seat === 'white' ? ada : null, black: seat === 'black' ? ada : null,
      stake: 1, status: 'waiting',
    }]);
    await s.play('me/cancel-waiting', token, { cancelId: randomUUID() });
    assert.deepEqual(await s.openMatches(), []);
  }
  assert.equal(seats.size, 2);
});

test('newest matches come first; an open draw offer shows whose move it is', async t => {
  const s = await service(t);
  const { white, black, game } = await s.pair();
  const first = {
    matchId: game.match.id, gameId: game.id, createdAt: '2026-01-02T03:04:05.000Z',
    white: { name: game.names.white, points: 0 }, black: { name: game.names.black, points: 0 },
    stake: 1, status: 'whiteToMove',
  };
  assert.deepEqual(await s.openMatches(), [first]);
  s.advance(1000);
  const { game: next, seat } = await s.join(await s.signIn('Lin'));
  const lin = { name: 'Lin', points: 0 };
  const waiting = {
    matchId: next.match.id, gameId: next.id, createdAt: '2026-01-02T03:04:06.000Z',
    white: seat === 'white' ? lin : null, black: seat === 'black' ? lin : null,
    stake: 1, status: 'waiting',
  };
  const doubled = await s.act(white, game, 'offerDouble');
  assert.deepEqual(await s.openMatches(), [waiting, { ...first, status: 'awaitingDouble' }]);
  const taken = await s.act(black, doubled, 'take');
  const draw = await s.act(white, taken, 'offerDraw');
  assert.deepEqual(await s.openMatches(), [waiting, { ...first, stake: 2 }]);
  const moved = await s.act(white, draw, 'move', { from: 'e2', to: 'e4' });
  assert.ok(moved.pendingDraw);
  assert.deepEqual(await s.openMatches(), [waiting, { ...first, stake: 2, status: 'blackToMove' }]);
});

test('reads observe the original waiting deadline without cleanup or timing out paired matches', async t => {
  const s = await service(t);
  const { game } = await s.pair();
  const lin = await s.signIn('Lin');
  const waiting = await s.join(lin);
  const both = await s.openMatches();
  assert.deepEqual(both.map((m: { matchId: string }) => m.matchId), [waiting.game.match.id, game.match.id]);
  s.advance(86_400_000 - 1);
  assert.deepEqual(await s.openMatches(), both);
  s.advance(1);
  assert.deepEqual(await s.openMatches(), [both[1]]);
  // No Player operation has triggered cleanup: reversing the test clock must still find the record.
  s.advance(-1);
  assert.deepEqual(await s.openMatches(), both);
  s.advance(86_400_000);
  assert.deepEqual(await s.play('me/game', lin, undefined, 'GET', 410), { error: 'gameExpired' });
  assert.deepEqual(await s.openMatches(), [both[1]]);
});

test('concession without a Game result, reaching the Target and operator reset each remove the match', async t => {
  const s = await service(t);
  const { white, black, game } = await s.pair();
  const conceded = await s.act(white, game, 'leaveMatch');
  assert.equal(conceded.result, null);
  assert.deepEqual(await s.openMatches(), []);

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
  assert.equal((await s.openMatches())[0].stake, 16);
  const over = await s.act(first, current, 'resign');
  assert.equal(over.match.result.reason, 'targetReached');
  assert.deepEqual(await s.openMatches(), []);

  await s.join(white);
  const paired = await s.join(black);
  assert.equal((await s.openMatches()).length, 1);
  s.reset(paired.game.match.id);
  assert.deepEqual(await s.openMatches(), []);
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
  assert.deepEqual(await s.openMatches(), pending);
  const { decisionId } = current.pendingAutomatic;
  const answered = await s.act(white, current, 'answerAutomatic', { decisionId, answer: 'stop' });
  assert.deepEqual(await s.openMatches(), pending);
  assert.deepEqual(await s.play('me/game', white), { game: answered });
  await s.act(black, current, 'answerAutomatic', { decisionId, answer: 'stop' });
  assert.deepEqual(await s.openMatches(), [{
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
  assert.deepEqual(await s.openMatches(), [row]);
  await s.act(white, between, 'nextGame');
  const views = () => Promise.all([s.play('me/game', white), s.play('me/game', black)]);
  const before = await views();
  assert.deepEqual(before[0].game.match.ready, { white: true, black: false });
  await s.discardRead(openMatchesPath);
  assert.deepEqual(await Promise.all([s.openMatches(), s.openMatches(), s.openMatches()]), [[row], [row], [row]]);
  assert.deepEqual(await views(), before);
  await s.restart();
  assert.deepEqual(await s.openMatches(), [row]);
  assert.deepEqual(await views(), before);
  s.advance(1000);
  const next = await s.act(black, between, 'nextGame');
  assert.notEqual(next.id, game.id);
  assert.deepEqual(await s.openMatches(), [{
    ...row, gameId: next.id, white: row.black, black: row.white, status: 'whiteToMove',
  }]);
});

test('a Match whose running Clock is spent keeps its last status here until one of its Players\u2019 phones asks, and then stays finished', async t => {
  const s = await service(t);
  const { white, black, game } = await s.pair();
  const opened = await s.act(white, game, 'move', { from: 'e2', to: 'e4' });
  await s.act(black, opened, 'move', { from: 'e7', to: 'e5' });
  s.advance(600_000);
  assert.equal((await s.openMatches())[0].status, 'whiteToMove', 'reading the list commits nothing');
  assert.equal((await s.play('me/game', black)).game.result.reason, 'outOfTime');
  const [match] = await s.openMatches();
  assert.equal(match.status, 'betweenGames');
  assert.deepEqual([match.white.points, match.black.points], [0, 1]);
});
