import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawn, spawnSync } from 'node:child_process';
import { once } from 'node:events';
import { randomUUID } from 'node:crypto';
import { certificate, request } from '../test-support/https.js';
import { createServer } from '../src/server.js';
import { createTestGoogle } from '../test-support/google.js';
import { auth, playableGame } from '../test-support/players.js';

const runner = ['test-support/run-short-clock-service.ts'], realCommand = ['src/cli.ts', 'serve'];

// Starts the next game of a match through the given command, and returns that game's Clocks.
async function clocksOfNextGame(command: string[]) {
  const dir = mkdtempSync(join(tmpdir(), 'short-clock-')), db = join(dir, 'game.sqlite'), google = createTestGoogle();
  const { key, cert, tls } = certificate(dir);
  const seed = createServer(db, Date.now, undefined, google.verifier);
  const { white, black, game } = await playableGame(seed, google);
  const action = (view: { id: string; revision: number }, kind: string) => ({ actionId: randomUUID(), gameId: view.id, expectedRevision: view.revision, kind });
  let view = game;
  for (const kind of ['resign', 'nextGame']) {
    const reply = await seed.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(white.token), payload: action(view, kind) });
    assert.equal(reply.statusCode, 200, reply.body);
    view = reply.json().game;
  }
  await seed.close();
  const child = spawn(process.execPath, ['--import', 'tsx', ...command, '--clock-seconds', '20', '--db', db, '--host', '127.0.0.1', '--port', '0', '--key', key, '--cert', cert, '--google-client-id', 'test-client-id'], { stdio: ['ignore', 'pipe', 'pipe'] });
  const exited = once(child, 'exit');
  let stderr = ''; child.stderr.on('data', chunk => stderr += chunk.toString());
  try {
    const [chunk] = await Promise.race([once(child.stdout, 'data'), exited.then(() => { throw Error(`service exited: ${stderr}`); })]);
    const reply = await request('POST', `${String(chunk).trim()}/v1/me/game/actions`, { ca: tls.cert, token: black.token, body: action(view, 'nextGame') });
    assert.equal(reply.status, 200, reply.text);
    assert.equal(reply.body.game.state, 'playing');
    return reply.body.game.clocks;
  } finally { child.kill('SIGTERM'); await exited.catch(() => {}); rmSync(dir, { recursive: true, force: true }); }
}

test('the test-only runner starts games with a short Clock, and the real start-up command has no such setting', async () => {
  assert.deepEqual(await clocksOfNextGame(runner), { remainingMs: { white: 20_000, black: 20_000 }, running: null });
  assert.deepEqual(await clocksOfNextGame(realCommand), { remainingMs: { white: 600_000, black: 600_000 }, running: null });
});

test('the test-only runner needs every option and a whole number of seconds', () => {
  const run = (...args: string[]) => spawnSync(process.execPath, ['--import', 'tsx', ...runner, ...args], { encoding: 'utf8' });
  const missing = run('--clock-seconds', '20');
  assert.notEqual(missing.status, 0);
  assert.match(missing.stderr, /Missing --db/);
  const invalid = run('--clock-seconds', '0', '--db', 'x', '--host', '127.0.0.1', '--port', '0', '--key', 'x', '--cert', 'x', '--google-client-id', 'x');
  assert.notEqual(invalid.status, 0);
  assert.match(invalid.stderr, /--clock-seconds/);
});
