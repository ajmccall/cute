import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
import { createServer } from '../src/server.js';

test('a request without a seat credential cannot read a game', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'cute-'));
  const server = createServer(join(dir, 'game.sqlite'));
  try {
    const response = await server.inject({ method: 'GET', url: '/v1/games/unknown' });
    assert.equal(response.statusCode, 401);
    assert.deepEqual(response.json(), { error: 'invalidCredential' });
    assert.equal(response.headers['cache-control'], 'no-store');
  } finally { await server.close(); rmSync(dir, { recursive: true, force: true }); }
});

test('operator provisioned seats can read their initial game', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'cute-')); const db = join(dir, 'game.sqlite');
  const proc = spawnSync(process.execPath, ['--import', 'tsx', 'src/cli.ts', 'provision', '--db', db, '--preassigned'], { encoding: 'utf8' });
  assert.equal(proc.status, 0, proc.stderr);
  const seats = JSON.parse(proc.stdout);
  const server = createServer(db);
  try {
    for (const color of ['white', 'black']) {
      const r = await server.inject({ method:'GET', url:`/v1/games/${seats.id}`, headers:{authorization:`Bearer ${seats[color]}`} });
      assert.equal(r.statusCode, 200); assert.equal(r.json().seat, color);
      assert.equal(r.json().game.revision, 0); assert.equal(r.json().game.state, 'playing');
      assert.equal(r.json().game.legalMoves.length, color === 'white' ? 20 : 0);
    }
  } finally { await server.close(); rmSync(dir, { recursive:true, force:true }); }
});
