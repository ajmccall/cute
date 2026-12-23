import { test } from 'node:test';
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdtempSync, readFileSync, readdirSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { randomUUID } from 'node:crypto';
import { createServer } from '../src/server.js';
import { createTestGoogle, type TestGoogle } from '../test-support/google.js';
import { positionAfter } from '../test-support/moves.js';
import { namedPlayer, auth, join as joinGame } from '../test-support/players.js';

type App = ReturnType<typeof createServer>;
type Fixture = {
  description?: string;
  google?: Record<string, unknown>;
  request: { method: string; path: string; seat?: string; body?: Record<string, unknown> };
  status: number;
  response: unknown;
};
const exampleDecision = '7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90';
const exampleToken = 'player-token-example';
const exampleGame = (index: number) => `00000000-0000-4000-8000-00000000010${index + 1}`;
const exampleMatch = (index: number) => `00000000-0000-4000-8000-00000000020${index + 1}`;
const exampleOffer = (index: number) => `00000000-0000-4000-8000-00000000050${index + 1}`;
type Live = { decisionId?: string; gameIds: string[]; matchIds: string[]; offerIds: string[]; googleTokens: Record<string, string> };
function exampleId(id: string, ids: string[], example: (index: number) => string) {
  if (!ids.includes(id)) ids.push(id);
  return example(ids.indexOf(id));
}

const fixture = (name: string) => JSON.parse(readFileSync(`contract/fixtures/${name}.json`, 'utf8')) as Fixture;
const clone = (value: unknown) => structuredClone(value);

function sortMoves(game: any) { if (game?.legalMoves) game.legalMoves.sort((a: unknown, b: unknown) => JSON.stringify(a).localeCompare(JSON.stringify(b))); }

function normalize(value: any, live: Live): any {
  if (Array.isArray(value)) return value.map(item => normalize(item, live));
  if (!value || typeof value !== 'object') return value;
  const result: Record<string, unknown> = {};
  for (const [key, item] of Object.entries(value)) {
    if (key === 'playerToken' && typeof item === 'string') result[key] = exampleToken;
    else if (key === 'decisionId' && typeof item === 'string') {
      if (item !== exampleDecision) live.decisionId = item;
      result[key] = exampleDecision;
    } else if (key === 'offerId' && typeof item === 'string') result[key] = exampleId(item, live.offerIds, exampleOffer);
    else result[key] = normalize(item, live);
  }
  if (typeof result.id === 'string' && 'revision' in result && 'state' in result) result.id = exampleId(result.id, live.gameIds, exampleGame);
  if (typeof result.id === 'string' && 'scoreHalfPoints' in result) result.id = exampleId(result.id, live.matchIds, exampleMatch);
  sortMoves(result);
  return result;
}

async function execute(app: App, google: TestGoogle, tokens: Record<string, string>, name: string, live: Live) {
  const spec = fixture(name);
  const body = spec.request.body ? clone(spec.request.body) as Record<string, unknown> : undefined;
  if (body?.idToken === 'google-id-token-example' && typeof body.nonce === 'string') {
    body.idToken = live.googleTokens[body.nonce] ??= google.sign(body.nonce, spec.google ?? {});
  }
  if (body?.gameId) {
    const id = live.gameIds.find((_, i) => exampleGame(i) === body.gameId);
    assert.ok(id, `fixture ${name} needs a live game ID`);
    body.gameId = id;
  }
  if (body?.decisionId === exampleDecision && live.decisionId) body.decisionId = live.decisionId;
  if (body?.offerId) {
    body.offerId = live.offerIds.find((_, i) => exampleOffer(i) === body.offerId);
    assert.ok(body.offerId, `fixture ${name} needs a live offer ID`);
  }
  const token = spec.request.seat ? tokens[spec.request.seat] : undefined;
  if (spec.request.seat) assert.ok(token, `fixture ${name} needs a live token for ${spec.request.seat}`);
  const reply = await app.inject({
    method: spec.request.method as 'GET' | 'POST' | 'PUT' | 'DELETE',
    url: spec.request.path,
    ...(token ? { headers: auth(token) } : {}),
    ...(body ? { payload: body } : {}),
  });
  return { spec, reply };
}

async function check(app: App, google: TestGoogle, tokens: Record<string, string>, name: string, live: Live) {
  const { spec, reply } = await execute(app, google, tokens, name, live);
  assert.equal(reply.statusCode, spec.status, `${name}: ${reply.body}`);
  if (spec.status === 204) {
    assert.equal(reply.body, '', `${name} returned a body`);
    assert.equal(reply.headers['cache-control'], 'no-store');
    return null;
  }
  const actual = reply.json();
  const normalized = normalize(actual, live);
  const expected = clone(spec.response);
  function sortExpected(value: any): any {
    if (Array.isArray(value)) return value.map(sortExpected);
    if (!value || typeof value !== 'object') return value;
    const result: Record<string, unknown> = {};
    for (const [key, item] of Object.entries(value)) result[key] = sortExpected(item);
    sortMoves(result);
    return result;
  }
  assert.deepEqual(normalized, sortExpected(expected), name);
  return actual;
}

// Time stands still unless a test moves it, so the fixtures' Clocks are exact.
type Context = { dir: string; db: string; time: { now: number }; app: App; google: TestGoogle; tokens: Record<string, string>; live: Live; close(): Promise<void> };
async function context(): Promise<Context> {
  const dir = mkdtempSync(join(tmpdir(), 'contract-')), db = join(dir, 'db'), google = createTestGoogle();
  const time = { now: Date.now() };
  const app = createServer(db, () => time.now, undefined, google.verifier);
  return { dir, db, time, app, google, tokens: {}, live: { gameIds: [], matchIds: [], offerIds: [], googleTokens: {} }, async close() { await app.close(); rmSync(dir, { recursive: true, force: true }); } };
}
async function whiteWaitingContext(): Promise<Context> {
  for (let attempt = 0; attempt < 40; attempt++) {
    const ctx = await context();
    const ada = await namedPlayer(ctx.app, ctx.google, 'Ada', { sub: 'fixture-ada' });
    const grace = await namedPlayer(ctx.app, ctx.google, 'Grace', { sub: 'fixture-grace' });
    ctx.tokens = { white: ada.token, black: grace.token, ada: ada.token, grace: grace.token };
    const joined = await joinGame(ctx.app, ada.token, '00000000-0000-4000-8000-000000000001');
    if (joined.status === 200 && joined.body.seat === 'white') return ctx;
    await ctx.close();
  }
  throw new Error('could not create a white-seated waiting game');
}
async function sevenWaitingContext(): Promise<Context> {
  for (let attempt = 0; attempt < 40; attempt++) {
    const ctx = await context();
    const cara = await namedPlayer(ctx.app, ctx.google, 'Cara', { sub: 'fixture-cara' });
    const dan = await namedPlayer(ctx.app, ctx.google, 'Dan', { sub: 'fixture-dan' });
    ctx.tokens = { seven: cara.token, other: dan.token };
    const joined = await joinGame(ctx.app, cara.token, '00000000-0000-4000-8000-000000000005', 7);
    if (joined.status === 200 && joined.body.seat === 'white') return ctx;
    await ctx.close();
  }
  throw new Error('could not create a white-seated target-seven waiting game');
}
async function onePointWhiteWaitingContext(): Promise<Context> {
  for (let attempt = 0; attempt < 40; attempt++) {
    const ctx = await context();
    const ada = await namedPlayer(ctx.app, ctx.google, 'Ada', { sub: 'fixture-ada' });
    const grace = await namedPlayer(ctx.app, ctx.google, 'Grace', { sub: 'fixture-grace' });
    ctx.tokens = { white: ada.token, black: grace.token };
    const joined = await joinGame(ctx.app, ada.token, '00000000-0000-4000-8000-000000000009', 1);
    if (joined.status === 200 && joined.body.seat === 'white') return ctx;
    await ctx.close();
  }
  throw new Error('could not create a white-seated target-one waiting game');
}
async function matchedWhiteContext(): Promise<Context> {
  for (let attempt = 0; attempt < 40; attempt++) {
    const ctx = await context();
    const ada = await namedPlayer(ctx.app, ctx.google, 'Ada', { sub: 'fixture-ada' });
    const grace = await namedPlayer(ctx.app, ctx.google, 'Grace', { sub: 'fixture-grace' });
    ctx.tokens = { white: ada.token, black: grace.token, ada: ada.token, grace: grace.token };
    const first = await joinGame(ctx.app, ada.token);
    if (first.status === 200 && first.body.seat === 'white') {
      const second = await joinGame(ctx.app, grace.token);
      assert.equal(second.status, 200, JSON.stringify(second.body));
      assert.equal(second.body.seat, 'black');
      assert.equal(second.body.game.id, first.body.game.id);
      ctx.live.gameIds.push(second.body.game.id);
      return ctx;
    }
    await ctx.close();
  }
  throw new Error('could not create a white-created matched game');
}

test('session, sign-out, name and confirmed-absence fixtures match the live API', async () => {
  const ctx = await context();
  try {
    await check(ctx.app, ctx.google, ctx.tokens, 'session-invalid-credential', ctx.live);
    const created = await check(ctx.app, ctx.google, ctx.tokens, 'session-created', ctx.live);
    assert.ok(created?.playerToken);
    ctx.tokens.ada = created.playerToken;
    const retried = await check(ctx.app, ctx.google, ctx.tokens, 'session-retry', ctx.live);
    assert.equal(retried?.playerToken, created.playerToken);
    await check(ctx.app, ctx.google, ctx.tokens, 'name-accepted', ctx.live);
    const grace = await namedPlayer(ctx.app, ctx.google, 'Grace', { sub: 'fixture-grace' });
    ctx.tokens.grace = grace.token;
    await check(ctx.app, ctx.google, ctx.tokens, 'name-taken', ctx.live);
    await check(ctx.app, ctx.google, ctx.tokens, 'name-invalid', ctx.live);
    await check(ctx.app, ctx.google, ctx.tokens, 'lookup-absent', ctx.live);
    await check(ctx.app, ctx.google, ctx.tokens, 'sign-out', ctx.live);
    await check(ctx.app, ctx.google, ctx.tokens, 'sign-out-repeat', ctx.live);
    const denied = await ctx.app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(ctx.tokens.ada) });
    assert.equal(denied.statusCode, 401);
    assert.deepEqual(denied.json(), { error: 'invalidCredential' });
  } finally { await ctx.close(); }
});

test('join, lookup, cancel and game-action fixtures match the live API', async () => {
  const ctx = await whiteWaitingContext();
  try {
    // join-waiting was exercised while constructing the deterministic white-seated waiting game.
    const spec = fixture('join-waiting');
    const joined = await ctx.app.inject({ method: 'POST', url: '/v1/me/joins', headers: auth(ctx.tokens.white), payload: { joinId: '00000000-0000-4000-8000-000000000001', target: 15 } });
    assert.equal(joined.statusCode, spec.status);
    // The exact retry replays the original waiting response.
    const normalized = normalize(joined.json(), ctx.live);
    const expected = clone(spec.response) as any;
    expected.game.legalMoves.sort((a: any, b: any) => JSON.stringify(a).localeCompare(JSON.stringify(b)));
    assert.deepEqual(normalized, expected);
    await check(ctx.app, ctx.google, ctx.tokens, 'lookup-waiting', ctx.live);
    await check(ctx.app, ctx.google, ctx.tokens, 'join-matched', ctx.live);
    await check(ctx.app, ctx.google, ctx.tokens, 'lookup-playing', ctx.live);
    await check(ctx.app, ctx.google, ctx.tokens, 'cancel-matched', ctx.live);
    await check(ctx.app, ctx.google, ctx.tokens, 'wrong-seat', ctx.live);
    await check(ctx.app, ctx.google, ctx.tokens, 'move-accepted', ctx.live);
    await check(ctx.app, ctx.google, ctx.tokens, 'stale-revision', ctx.live);
    await check(ctx.app, ctx.google, ctx.tokens, 'lost-reply-retry', ctx.live);
  } finally { await ctx.close(); }
});

const openingPrefix = 'b1c3 b8c6 g1f3 g8f6 d2d3 a7a6 c1g5 h7h6 e2e3 g7g6'.split(' ');
test('automatic double and match progression fixtures match the live API for both Players', async () => {
  const ctx = await matchedWhiteContext();
  try {
    assert.equal(await playMoves(ctx, openingPrefix), 11);
    for (const name of ['automatic-triggered', 'automatic-first-answer', 'automatic-opponent-read', 'automatic-answer-locked', 'automatic-resolution', 'automatic-old-decision', 'automatic-answer-retry', 'lookup-between-games', 'next-game-ready', 'next-game-started', 'previous-game-action', 'next-game-retry', 'leave-match', 'lookup-match-over']) {
      await check(ctx.app, ctx.google, ctx.tokens, name, ctx.live);
    }
  } finally { await ctx.close(); }
});

// Play moves that no fixture covers, from White unless told otherwise, one a second, and return the revision they leave.
async function playMoves(ctx: Context, plies: string[], revision = 1, first: 'white' | 'black' = 'white') {
  for (const [i, squares] of plies.entries()) {
    ctx.time.now += 1000;
    const reply = await ctx.app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(ctx.tokens[(i % 2 === 0) === (first === 'white') ? 'white' : 'black']), payload: { actionId: randomUUID(), gameId: ctx.live.gameIds[0], expectedRevision: revision, kind: 'move', from: squares.slice(0, 2), to: squares.slice(2) } });
    assert.equal(reply.statusCode, 200, reply.body);
    revision = reply.json().game.revision;
  }
  return revision;
}
async function offerDraw(ctx: Context, revision: number) {
  const reply = await ctx.app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(ctx.tokens.white), payload: { actionId: randomUUID(), gameId: ctx.live.gameIds[0], expectedRevision: revision, kind: 'offerDraw' } });
  assert.equal(reply.statusCode, 200, reply.body);
}

test('draw offer fixtures match the live API before and after the offerer\u2019s move and for each way an offer closes', async () => {
  const opened = ['draw-offered', 'draw-offer-moved'];
  for (const names of [
    ['draw-offer-wrong-seat', 'draw-offered', 'draw-recipient-read', 'draw-offerer-double-refused', 'draw-offer-moved', 'draw-recipient-read-after-move', 'draw-declined', 'draw-declined-offerer-read', 'draw-answer-too-late', 'draw-offered-by-black', 'draw-declined-before-move', 'draw-move-sent-before-decline'],
    [...opened, 'draw-accepted'],
    [...opened, 'draw-declined-by-move', 'draw-declined-by-move-offerer-read'],
    [...opened, 'draw-declined-by-double', 'draw-declined-by-double-offerer-read'],
    [...opened, 'draw-closed-by-resignation'],
    ['draw-offered', 'draw-concession'],
  ]) {
    const ctx = await matchedWhiteContext();
    try {
      for (const name of names) await check(ctx.app, ctx.google, ctx.tokens, name, ctx.live);
    } finally { await ctx.close(); }
  }
});

test('resignation fixtures match the live API on the opponent\u2019s turn, too late, and sent from before a move', async () => {
  for (const names of [['resign-on-opponents-turn', 'resign-too-late'], ['move-accepted', 'resign-sent-before-move']]) {
    const ctx = await matchedWhiteContext();
    try {
      for (const name of names) await check(ctx.app, ctx.google, ctx.tokens, name, ctx.live);
    } finally { await ctx.close(); }
  }
});

test('checkmate and automatic-double fixtures close an open draw offer as the live API does', async () => {
  const mate = await matchedWhiteContext();
  try {
    const revision = await playMoves(mate, ['f2f3', 'e7e5']);
    await offerDraw(mate, revision);
    await playMoves(mate, ['g2g4'], revision + 1);
    await check(mate.app, mate.google, mate.tokens, 'draw-closed-by-checkmate', mate.live);
  } finally { await mate.close(); }
  const automatic = await matchedWhiteContext();
  try {
    await offerDraw(automatic, await playMoves(automatic, openingPrefix));
    await check(automatic.app, automatic.google, automatic.tokens, 'draw-closed-by-automatic', automatic.live);
  } finally { await automatic.close(); }
});

test('target-seven matchmaking, changed-target retries and invalid-target fixtures match the live API', async () => {
  const ctx = await sevenWaitingContext();
  try {
    for (const name of ['join-seven-waiting', 'join-changed-target', 'join-unsupported-target', 'join-missing-target', 'join-seven-retry', 'join-seven-matched']) {
      await check(ctx.app, ctx.google, ctx.tokens, name, ctx.live);
    }
  } finally { await ctx.close(); }
});

test('a one-point match completion fixture matches the live API', async () => {
  const ctx = await onePointWhiteWaitingContext();
  try {
    for (const name of ['join-one-waiting', 'join-one-matched', 'resign-one-point-match-over']) {
      await check(ctx.app, ctx.google, ctx.tokens, name, ctx.live);
    }
  } finally { await ctx.close(); }
});

test('cancellation and removed-game lookup fixtures match the live API', async () => {
  for (let attempt = 0; attempt < 40; attempt++) {
    const ctx = await context();
    const ada = await namedPlayer(ctx.app, ctx.google, 'Ada', { sub: 'fixture-ada' });
    ctx.tokens = { white: ada.token, ada: ada.token };
    const joined = await joinGame(ctx.app, ada.token);
    if (joined.status !== 200 || joined.body.seat !== 'white') { await ctx.close(); continue; }
    try {
      await check(ctx.app, ctx.google, ctx.tokens, 'cancel-waiting', ctx.live);
      await check(ctx.app, ctx.google, ctx.tokens, 'lookup-cancelled', ctx.live);
      // A fresh join after cancellation is allowed; operator reset then yields gameRemoved.
      const fresh = await joinGame(ctx.app, ada.token);
      assert.equal(fresh.status, 200, JSON.stringify(fresh.body));
      const id = fresh.body.game.match.id;
      const reset = spawnSync(process.execPath, ['--import', 'tsx', 'src/cli.ts', 'reset', '--db', ctx.db, '--match', id], { encoding: 'utf8' });
      assert.equal(reset.status, 0, reset.stderr);
      await check(ctx.app, ctx.google, ctx.tokens, 'lookup-removed', ctx.live);
    } finally { await ctx.close(); }
    return;
  }
  throw new Error('could not create a white-seated waiting game');
});

test('Clock fixtures match the live API while running, stopped and out of time', async () => {
  // Each name can follow a wait in milliseconds.
  for (const steps of [
    ['move-accepted', 'clock-none-running', 'clock-white-running', 12_345, 'clock-black-running', 10_000, 'clock-stopped-by-double', 60_000, 'clock-running-after-take',
      590_000, 'clock-move-too-late', 'clock-lost-by-black', 'clock-retry-after-loss', 'clock-leave-after-loss'],
    ['move-accepted', 'clock-white-running', 10_000, 'clock-draw-offer-open', 5_000, 'clock-draw-offer-open-opponent-read', 585_000, 'clock-resign-too-late', 'clock-lost-by-white'],
  ]) {
    const ctx = await matchedWhiteContext();
    try {
      for (const step of steps) {
        if (typeof step === 'number') ctx.time.now += step;
        else await check(ctx.app, ctx.google, ctx.tokens, step, ctx.live);
      }
    } finally { await ctx.close(); }
  }
});

test('move history fixtures match the live API through a capture, castling, en passant and a promotion', async () => {
  const ctx = await matchedWhiteContext();
  try {
    await playMoves(ctx, 'e2e4 d7d5 e4d5 g8f6 g1f3 g7g6 f1e2 f8g7'.split(' '));
    for (const name of ['move-history-middle', 'move-history-castling']) await check(ctx.app, ctx.google, ctx.tokens, name, ctx.live);
    await playMoves(ctx, ['c7c5'], 10, 'black');
    await check(ctx.app, ctx.google, ctx.tokens, 'move-history-en-passant', ctx.live);
    await playMoves(ctx, ['e8g8', 'c6b7', 'h7h6'], 12, 'black');
    await check(ctx.app, ctx.google, ctx.tokens, 'move-history-promotion', ctx.live);
  } finally { await ctx.close(); }
});

test('the moves in every fixture lead from the standard opening to its own position', () => {
  let games = 0;
  for (const file of readdirSync('contract/fixtures')) {
    const game = (fixture(file.replace('.json', '')).response as { game?: { fen: string; moveHistory: { from: string; to: string; promotion?: string }[] } } | undefined)?.game;
    if (!game) continue;
    games++;
    assert.equal(positionAfter(game.moveHistory), game.fen, file);
  }
  assert.ok(games > 0);
});
