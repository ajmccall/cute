import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { Validator, type Schema } from '@cfworker/json-schema';
import openMatchesContract from '../contract/open-matches.json';
import playersContract from '../contract/players.json';
import type { Target } from '../src/match.js';
import { createTestGoogle } from './google.js';
import { createServer, createStore } from './service.js';

// A service with its dashboard's password set, each test with its own store.
export const password = randomUUID();
export const basic = (secret: string) => `Basic ${Buffer.from(`operator:${secret}`).toString('base64')}`;
export const authorization = basic(password);
export const openMatchesPath = '/admin/api/open-matches';
export const playersPath = '/admin/api/players';

// One row of a Players read, as contract/players.json defines it.
export type PlayerRow = { name: string | null; matchesFinished: number; matchesWon: number; now: 'waiting' | 'playing' | null };

const contracts = { [openMatchesPath]: openMatchesContract, [playersPath]: playersContract };
const start = Date.parse('2026-01-02T03:04:05.000Z');
export function service(clock?: () => number) {
  const db = createStore(), google = createTestGoogle();
  let now = start;
  const readTime = clock ?? (() => now);
  const open = () => createServer(db, readTime, google.verifier, { adminPassword: password });
  let running = open();
  async function play(path: string, token?: string, body?: object, method = body ? 'POST' : 'GET', status = 200) {
    const reply = await running.inject({ method, url: '/v1/' + path, headers: token ? { authorization: `Bearer ${token}` } : {}, payload: body });
    assert.equal(reply.statusCode, status, `${path}: ${reply.statusCode}`);
    return reply.json();
  }
  // Without a name the Player has signed in with Google but not chosen a name.
  async function signIn(name?: string): Promise<string> {
    const nonce = randomUUID();
    const idToken = google.sign(nonce, { sub: randomUUID() }, { nowMs: readTime() });
    const { playerToken } = await play('sessions', undefined, { nonce, idToken });
    if (name !== undefined) await play('me/name', playerToken, { name }, 'PUT');
    return playerToken;
  }
  const read = (path: string, headers: Record<string, string> = { authorization }, method = 'GET') => running.inject({ method, url: path, headers });
  async function readOk(path: keyof typeof contracts) {
    const reply = await read(path);
    assert.equal(reply.statusCode, 200, reply.body);
    assert.equal(reply.rows.written, 0);
    const { valid, errors } = new Validator(contracts[path] as Schema, '2020-12').validate(reply.json());
    assert.ok(valid, JSON.stringify(errors));
    return reply.json();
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
    db, play, signIn, read, readOpenMatches, openMatches, readPlayers, players, join, pair, act,
    advance(ms: number) { now += ms; },
    restart() { running = open(); },
  };
}
