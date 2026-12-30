import { test } from 'vitest';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { createTestGoogle } from '../test-support/google.js';
import { auth, join, namedPlayer, playableGame } from '../test-support/players.js';
import { createServer, createStore } from '../test-support/service.js';

// Cloudflare's free plan counts the rows each day's requests read and write.

const day = 86_400_000;
async function service() {
  const time = { now: Date.now() }, google = createTestGoogle();
  const app = createServer(createStore(), () => time.now, google.verifier, { adminPassword: 'secret' });
  const poll = async (token: string) => {
    const reply = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(token) });
    assert.equal(reply.statusCode, 200, reply.body);
    return reply.rows;
  };
  return { time, google, app, poll };
}

test('a poll reads the same few rows however many matches are finished, cancelled or expired, and writes none', async () => {
  const { time, google, app, poll } = await service();
  const { white, black } = await playableGame(app, google);
  const [lin, kay] = [await namedPlayer(app, google, 'Lin'), await namedPlayer(app, google, 'Kay')];
  const first = await poll(white.token);
  assert.ok(first.read <= 3, `${first.read} rows read`);
  for (let i = 0; i < 20; i++) {
    await join(app, lin.token);
    const { game } = (await join(app, kay.token)).body;
    const left = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(lin.token), payload: { actionId: randomUUID(), gameId: game.id, expectedRevision: game.revision, kind: 'leaveMatch' } });
    assert.equal(left.statusCode, 200, left.body);
    await join(app, lin.token);
    await app.inject({ method: 'POST', url: '/v1/me/cancel-waiting', headers: auth(lin.token), payload: { cancelId: randomUUID() } });
  }
  await join(app, lin.token);
  assert.deepEqual(await poll(white.token), { read: first.read, written: 0 });
  // The Clocks are spent and Lin's wait is overdue: the first poll settles both, and the next is as cheap as before.
  time.now += day;
  assert.ok((await poll(white.token)).written > 0);
  assert.deepEqual(await poll(black.token), { read: first.read, written: 0 });
});

test('the Players read grows with Players plus matches, not Players times matches', async () => {
  const { google, app } = await service();
  const read = async () => {
    const reply = await app.inject({ method: 'GET', url: '/admin/api/players', headers: { authorization: `Basic ${btoa('operator:secret')}` } });
    assert.equal(reply.statusCode, 200, reply.body);
    return { players: reply.json().players.length as number, rows: reply.rows.read };
  };
  // Each pair of Players finishes three matches.
  const grow = async (pairs: number) => {
    for (let pair = 0; pair < pairs; pair++) {
      const one = await namedPlayer(app, google, `A${randomUUID().slice(0, 8)}`), two = await namedPlayer(app, google, `B${randomUUID().slice(0, 8)}`);
      for (let i = 0; i < 3; i++) {
        await join(app, one.token);
        const { game } = (await join(app, two.token)).body;
        await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(one.token), payload: { actionId: randomUUID(), gameId: game.id, expectedRevision: game.revision, kind: 'leaveMatch' } });
      }
    }
  };
  await grow(4);
  const small = await read();
  await grow(12);
  const large = await read();
  assert.deepEqual([small.players, large.players], [8, 32]);
  assert.ok(large.rows <= small.rows * 4, `${small.rows} rows for 8 Players and 12 matches, ${large.rows} for 32 and 48`);
});
