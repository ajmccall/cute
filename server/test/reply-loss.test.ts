import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { randomUUID } from 'node:crypto';
import http from 'node:http';
import { createServer } from '../src/server.js';
import { createTestGoogle } from '../test-support/google.js';
import { playableGame, auth } from '../test-support/players.js';

type App = ReturnType<typeof createServer>;

// The proxy passes replies through until armed, then consumes the committed reply and drops its client connection.
async function droppingProxy(target: { url: string }) {
  const armed = { drop: false };
  const server = http.createServer((request, response) => {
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
  await new Promise<void>(resolve => server.listen(0, '127.0.0.1', resolve));
  const address = server.address();
  if (!address || typeof address === 'string') throw new Error('no address');
  return { url: `http://127.0.0.1:${address.port}`, dropNext: () => { armed.drop = true; }, close: () => new Promise<void>((resolve, reject) => server.close(error => error ? reject(error) : resolve())) };
}
function client(base: string) {
  return (method: 'GET' | 'POST', path: string, token: string, body?: object) => new Promise<{ status: number; body: any }>((resolve, reject) => {
    const request = http.request(base + path, { method, headers: { authorization: `Bearer ${token}`, 'content-type': 'application/json' } }, response => {
      let data = '';
      response.on('data', chunk => data += chunk);
      response.on('end', () => resolve({ status: response.statusCode!, body: JSON.parse(data) }));
    });
    request.on('error', reject);
    request.end(body ? JSON.stringify(body) : undefined);
  });
}

test('HTTP reply loss after a committed move recovers across server restart', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'reply-loss-')), db = join(dir, 'db'), google = createTestGoogle();
  let app: App = createServer(db, Date.now, undefined, google.verifier);
  const matched = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
  const target = { url: await app.listen({ host: '127.0.0.1', port: 0 }) }, proxy = await droppingProxy(target), send = client(proxy.url);
  try {
    const move = { actionId: randomUUID(), gameId: matched.game.id, expectedRevision: matched.revision, kind: 'move', from: 'e2', to: 'e4' }, path = '/v1/me/game/actions';
    proxy.dropNext(); await assert.rejects(send('POST', path, matched.white.token, move));
    await app.close(); app = createServer(db, Date.now, undefined, google.verifier); target.url = await app.listen({ host: '127.0.0.1', port: 0 });
    const retried = await send('POST', path, matched.white.token, move);
    assert.equal(retried.status, 200); assert.equal(retried.body.acceptedRevision, matched.revision + 1); assert.equal(retried.body.game.revision, matched.revision + 1);
    assert.deepEqual(retried.body.game.moveHistory, [{ from: 'e2', to: 'e4' }]);
    const opponent = await send('GET', '/v1/me/game', matched.black.token);
    assert.deepEqual(opponent.body.game.moveHistory, [{ from: 'e2', to: 'e4' }], 'the move the retry confirmed is there once');
    const changed = await send('POST', path, matched.white.token, { ...move, to: 'e3' });
    assert.equal(changed.status, 409); assert.deepEqual(changed.body, { error: 'actionIdReused' });
  } finally { await app.close(); await proxy.close(); rmSync(dir, { recursive: true, force: true }); }
});

test('replies lost after the triggering move, the first answer and the resolving answer recover exactly once', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'reply-loss-auto-')), db = join(dir, 'db'), google = createTestGoogle();
  let app: App = createServer(db, Date.now, undefined, google.verifier);
  const matched = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
  const seats = { white: matched.white.token, black: matched.black.token };
  let target = { url: await app.listen({ host: '127.0.0.1', port: 0 }) };
  const proxy = await droppingProxy(target), send = client(proxy.url);
  const restart = async () => { await app.close(); app = createServer(db, Date.now, undefined, google.verifier); target.url = await app.listen({ host: '127.0.0.1', port: 0 }); };
  const actions = '/v1/me/game/actions';
  try {
    let revision = matched.revision;
    for (const [index, squares] of ['b1c3', 'b8c6', 'g1f3', 'g8f6', 'd2d3', 'a7a6', 'c1g5', 'h7h6', 'e2e3', 'g7g6'].entries()) {
      const reply = await send('POST', actions, seats[index % 2 ? 'black' : 'white'], { actionId: randomUUID(), gameId: matched.game.id, expectedRevision: revision, kind: 'move', from: squares.slice(0, 2), to: squares.slice(2) });
      assert.equal(reply.status, 200, JSON.stringify(reply.body)); revision = reply.body.game.revision;
    }
    const trigger = { actionId: randomUUID(), gameId: matched.game.id, expectedRevision: revision, kind: 'move', from: 'f1', to: 'e2' };
    proxy.dropNext(); await assert.rejects(send('POST', actions, seats.white, trigger));
    await restart();
    const recovered = await send('POST', actions, seats.white, trigger);
    assert.equal(recovered.status, 200); assert.equal(recovered.body.acceptedRevision, revision + 1);
    assert.equal(recovered.body.game.revision, revision + 1); assert.equal(recovered.body.game.state, 'awaitingAutomatic');
    assert.equal(recovered.body.game.moveHistory.length, 11); assert.deepEqual(recovered.body.game.moveHistory.at(-1), { from: 'f1', to: 'e2' });
    assert.equal(recovered.body.game.stake, 1);
    const decision = recovered.body.game.pendingAutomatic.decisionId;
    revision = recovered.body.game.revision;
    const firstAnswer = { actionId: randomUUID(), gameId: matched.game.id, expectedRevision: revision, kind: 'answerAutomatic', decisionId: decision, answer: 'continue' };
    proxy.dropNext(); await assert.rejects(send('POST', actions, seats.white, firstAnswer));
    await restart();
    const firstRecovered = await send('POST', actions, seats.white, firstAnswer);
    assert.equal(firstRecovered.status, 200); assert.equal(firstRecovered.body.acceptedRevision, revision + 1);
    assert.equal(firstRecovered.body.game.revision, revision + 1); assert.equal(firstRecovered.body.game.pendingAutomatic.yourAnswer, 'continue');
    const opponentView = await send('GET', '/v1/me/game', seats.black);
    assert.equal(opponentView.body.game.pendingAutomatic.yourAnswer, null); assert.equal(opponentView.body.game.automaticOutcome, null); assert.equal(opponentView.body.game.result, null);
    revision = firstRecovered.body.game.revision;
    const resolution = { actionId: randomUUID(), gameId: matched.game.id, expectedRevision: revision, kind: 'answerAutomatic', decisionId: decision, answer: 'stop' };
    proxy.dropNext(); await assert.rejects(send('POST', actions, seats.black, resolution));
    await restart();
    const resolved = await send('POST', actions, seats.black, resolution);
    assert.equal(resolved.status, 200); assert.equal(resolved.body.acceptedRevision, revision + 1);
    assert.equal(resolved.body.game.revision, revision + 1); assert.equal(resolved.body.game.state, 'betweenGames'); assert.equal(resolved.body.game.stake, 1);
    assert.deepEqual(resolved.body.game.result, { winner: 'white', reason: 'opponentStopped', awardHalfPoints: { white: 2, black: 0 } });
    const again = await send('POST', actions, seats.black, resolution);
    assert.equal(again.status, 200); assert.equal(again.body.acceptedRevision, revision + 1); assert.equal(again.body.game.revision, revision + 1);
    assert.deepEqual(again.body.game.result, resolved.body.game.result);
  } finally { await app.close(); await proxy.close(); rmSync(dir, { recursive: true, force: true }); }
});

test('a lost sign-in exchange reply replays the original Player token across restart without rotating', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'reply-loss-session-')), db = join(dir, 'db'), google = createTestGoogle();
  let app: App = createServer(db, Date.now, undefined, google.verifier);
  const target = { url: await app.listen({ host: '127.0.0.1', port: 0 }) }, proxy = await droppingProxy(target);
  const sendJson = (method: string, path: string, body: object, token?: string) => new Promise<{ status: number; body: any }>((resolve, reject) => {
    const request = http.request(proxy.url + path, { method, headers: { 'content-type': 'application/json', ...(token ? { authorization: `Bearer ${token}` } : {}) } }, response => {
      let data = '';
      response.on('data', chunk => data += chunk);
      response.on('end', () => resolve({ status: response.statusCode!, body: JSON.parse(data) }));
    });
    request.on('error', reject);
    request.end(JSON.stringify(body));
  });
  const post = (path: string, body: object, token?: string) => sendJson('POST', path, body, token);
  try {
    const nonce = randomUUID(), idToken = google.sign(nonce, { sub: 'lost-session-subject', given_name: 'Ada' });
    proxy.dropNext();
    await assert.rejects(post('/v1/sessions', { idToken, nonce }));
    await app.close();
    app = createServer(db, Date.now, undefined, google.verifier);
    target.url = await app.listen({ host: '127.0.0.1', port: 0 });
    const retry = await post('/v1/sessions', { idToken, nonce });
    assert.equal(retry.status, 200);
    assert.equal(retry.body.suggestedName, 'Ada');
    assert.match(retry.body.playerToken, /^[A-Za-z0-9_-]{43}$/);
    const named = await sendJson('PUT', '/v1/me/name', { name: 'Ada' }, retry.body.playerToken);
    assert.equal(named.status, 200);
    const again = await post('/v1/sessions', { idToken, nonce });
    assert.equal(again.status, 200);
    assert.equal(again.body.playerToken, retry.body.playerToken);
    await app.close();
    app = createServer(db, Date.now, undefined, google.verifier);
    target.url = await app.listen({ host: '127.0.0.1', port: 0 });
    const afterRestart = await post('/v1/sessions', { idToken, nonce });
    assert.equal(afterRestart.body.playerToken, retry.body.playerToken);
    const lookup = await new Promise<{ status: number; body: any }>((resolve, reject) => {
      const request = http.request(proxy.url + '/v1/me/game', { method: 'GET', headers: { authorization: `Bearer ${retry.body.playerToken}` } }, response => {
        let data = ''; response.on('data', chunk => data += chunk); response.on('end', () => resolve({ status: response.statusCode!, body: JSON.parse(data) }));
      });
      request.on('error', reject); request.end();
    });
    assert.equal(lookup.status, 200);
    assert.deepEqual(lookup.body, { game: null });
  } finally { await app.close(); await proxy.close(); rmSync(dir, { recursive: true, force: true }); }
});

test('lost scoring, readiness and concession replies recover across restart without duplicate awards or games', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'reply-loss-match-')), db = join(dir, 'db'), google = createTestGoogle();
  const open = () => createServer(db, Date.now, undefined, google.verifier);
  let app = open();
  const { white, black, game } = await playableGame(app, google);
  const target = { url: await app.listen({ host: '127.0.0.1', port: 0 }) };
  const proxy = await droppingProxy(target), send = client(proxy.url);
  const actions = '/v1/me/game/actions';
  const action = (view: { id: string; revision: number }, kind: string) => ({
    actionId: randomUUID(), gameId: view.id, expectedRevision: view.revision, kind,
  });
  const dropAndRetry = async (token: string, payload: ReturnType<typeof action>) => {
    proxy.dropNext();
    await assert.rejects(send('POST', actions, token, payload));
    await app.close();
    app = open();
    target.url = await app.listen({ host: '127.0.0.1', port: 0 });
    const recovered = await send('POST', actions, token, payload);
    assert.equal(recovered.status, 200, JSON.stringify(recovered.body));
    return recovered.body;
  };
  try {
    const resign = action(game, 'resign');
    const scored = await dropAndRetry(white.token, resign);
    assert.equal(scored.acceptedRevision, game.revision + 1);
    assert.deepEqual(scored.game.match.scoreHalfPoints, { white: 0, black: 2 });
    const ready = action(scored.game, 'nextGame');
    const first = await send('POST', actions, white.token, ready);
    assert.equal(first.status, 200);
    const advance = await dropAndRetry(black.token, action(scored.game, 'nextGame'));
    assert.notEqual(advance.game.id, game.id);
    assert.equal(advance.game.revision, game.revision + 3);
    assert.deepEqual(advance.game.match.scoreHalfPoints, { white: 2, black: 0 });
    const scoreRetry = await send('POST', actions, white.token, resign);
    assert.equal(scoreRetry.status, 200);
    assert.equal(scoreRetry.body.acceptedRevision, scored.acceptedRevision);
    assert.equal(scoreRetry.body.game.id, advance.game.id);
    assert.deepEqual(scoreRetry.body.game.match, advance.game.match);
    const conceded = await dropAndRetry(black.token, action(advance.game, 'leaveMatch'));
    assert.equal(conceded.game.id, advance.game.id);
    assert.equal(conceded.game.revision, advance.game.revision + 1);
    assert.deepEqual(conceded.game.match, { ...advance.game.match, result: { winner: 'black', reason: 'concession' } });
    assert.equal(conceded.game.result, null);
    const opponent = await send('GET', '/v1/me/game', white.token);
    assert.equal(opponent.status, 200);
    assert.deepEqual(opponent.body.game, { ...conceded.game, seat: 'black' });
  } finally { await app.close(); await proxy.close(); rmSync(dir, { recursive: true, force: true }); }
});
