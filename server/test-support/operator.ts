import { type TestContext } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
import { get } from 'node:https';
import { once } from 'node:events';
import { randomUUID } from 'node:crypto';
import { createServer } from '../src/server.js';
import type { Target } from '../src/match.js';
import { createTestGoogle } from './google.js';
import { certificate, request } from './https.js';

// A running service with Player and operator HTTPS listeners, each test with its own data store.
export function files(t: TestContext) {
  const dir = mkdtempSync(join(tmpdir(), 'operator-'));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  return { db: join(dir, 'game.sqlite'), ...certificate(dir) };
}

export const password = randomUUID();
export const basic = (secret: string) => `Basic ${Buffer.from(`operator:${secret}`).toString('base64')}`;
export const authorization = basic(password);
export const openMatchesPath = '/api/open-matches';
export const playersPath = '/api/players';

// One row of a Players read, as contract/players.json defines it.
export type PlayerRow = { name: string | null; matchesFinished: number; matchesWon: number; now: 'waiting' | 'playing' | null };

const start = Date.parse('2026-01-02T03:04:05.000Z');
export async function service(t: TestContext, clock?: () => number) {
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
  // Without a name the Player has signed in with Google but not chosen a name.
  async function signIn(name?: string): Promise<string> {
    const nonce = randomUUID();
    const idToken = google.sign(nonce, { sub: randomUUID() }, { nowMs: readTime() });
    const { playerToken } = await play('sessions', undefined, { nonce, idToken });
    if (name !== undefined) await play('me/name', playerToken, { name }, 'PUT');
    return playerToken;
  }
  const read = (path: string) => request('GET', running.admin + path, { ca, authorization });
  async function readOk(path: string) {
    const reply = await read(path);
    assert.equal(reply.status, 200, reply.text);
    return reply.body;
  }
  const readOpenMatches = () => read(openMatchesPath);
  const openMatches = async () => (await readOk(openMatchesPath)).matches;
  const readPlayers = () => read(playersPath);
  const players = async (): Promise<PlayerRow[]> => (await readOk(playersPath)).players;
  const join = (token: string, target: Target = 15) => play('me/joins', token, { joinId: randomUUID(), target });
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
    play, signIn, readOpenMatches, openMatches, readPlayers, players, join, pair, act,
    advance(ms: number) { now += ms; },
    async restart() {
      await running.app.close();
      running = await listen();
    },
    async discardRead(path: string) {
      const req = get(running.admin + path, { ca, headers: { authorization } });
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
