import { test } from 'node:test';
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createHash, randomUUID } from 'node:crypto';
import { DatabaseSync } from 'node:sqlite';
import { createServer } from '../src/server.js';
import { createTestGoogle } from '../test-support/google.js';
import { namedPlayer, signIn } from '../test-support/players.js';

test('a fresh store starts at version 9 and older database versions are refused without migration', () => {
  const dir = mkdtempSync(join(tmpdir(), 'store-v9-')), db = join(dir, 'db');
  try {
    const app = createServer(db);
    app.close();
    const sqlite = new DatabaseSync(db);
    assert.equal((sqlite.prepare('PRAGMA user_version').get() as { user_version: number }).user_version, 9);
    const tables = sqlite.prepare("SELECT name FROM sqlite_master WHERE type='table'").all().map((row: any) => row.name).sort();
    assert.deepEqual(tables, ['cancellations', 'exchanges', 'joins', 'matches', 'matchmaking', 'players', 'receipts']);
    sqlite.exec('PRAGMA user_version=8'); sqlite.close();
    assert.throws(() => createServer(db), /Unsupported database version/);
  } finally { rmSync(dir, { recursive: true, force: true }); }
});

test('superseded credential routes and provisioning are gone', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'legacy-routes-')), db = join(dir, 'db');
  const app = createServer(db);
  const id = randomUUID();
  try {
    for (const [method, url, payload] of [
      ['POST', '/v1/game-joins', { invite: 'x' }],
      ['GET', `/v1/games/${id}`, undefined],
      ['POST', `/v1/games/${id}/actions`, { actionId: randomUUID(), expectedRevision: 0, kind: 'resign' }],
      ['POST', '/v1/matchmaking/joins', { joinId: randomUUID(), credential: 'x' }],
      ['POST', `/v1/games/${id}/associate`, { installation: 'x' }],
      ['POST', `/v1/games/${id}/cancel-waiting`, { cancelId: randomUUID() }],
    ] as const) {
      const reply = await app.inject({ method, url, ...(payload ? { payload } : {}) } as any);
      assert.equal(reply.statusCode, 404, `${method} ${url}`);
    }
    assert.notEqual(spawnSync(process.execPath, ['--import', 'tsx', 'src/cli.ts', 'provision', '--db', db, '--preassigned'], { encoding: 'utf8' }).status, 0);
    assert.notEqual(spawnSync(process.execPath, ['--import', 'tsx', 'src/cli.ts', 'invite', '--db', db, '--game', id], { encoding: 'utf8' }).status, 0);
  } finally { await app.close(); rmSync(dir, { recursive: true, force: true }); }
});

test('the active Player credential is stored only as a digest while an accepted-exchange receipt retains the exact reply for idempotent retry', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'digest-')), db = join(dir, 'db'), google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const nonce = randomUUID();
    const idToken = google.sign(nonce, { sub: 'digest-subject', given_name: 'Ada' });
    const reply = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken, nonce } });
    assert.equal(reply.statusCode, 200);
    const token = reply.json().playerToken;
    const sqlite = new DatabaseSync(db);
    const player = sqlite.prepare('SELECT tokenHash FROM players WHERE subject=?').get('digest-subject') as { tokenHash: string };
    const expected = createHash('sha256').update(Buffer.from(token, 'base64url')).digest('hex');
    assert.equal(player.tokenHash, expected);
    assert.notEqual(player.tokenHash, token);
    const receipt = sqlite.prepare('SELECT nonce, subject, idTokenHash, response FROM exchanges WHERE nonce=?').get(nonce) as { nonce: string; subject: string; idTokenHash: string; response: string };
    assert.equal(receipt.subject, 'digest-subject');
    assert.equal(receipt.idTokenHash, createHash('sha256').update(idToken).digest('hex'));
    assert.equal(JSON.parse(receipt.response).playerToken, token);
    sqlite.close();
    // Receipts are retained after supersession; exact retry still returns the original reply and the old token stays invalid.
    const newer = await signIn(app, google, { sub: 'digest-subject' });
    assert.notEqual(newer.token, token);
    const replay = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken, nonce } });
    assert.equal(replay.statusCode, 200);
    assert.equal(replay.json().playerToken, token);
    const denied = await app.inject({ method: 'GET', url: '/v1/me/game', headers: { authorization: `Bearer ${token}` } });
    assert.equal(denied.statusCode, 401);
  } finally { await app.close(); rmSync(dir, { recursive: true, force: true }); }
});
