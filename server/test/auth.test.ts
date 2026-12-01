import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from '../src/server.js';

test('a request without a seat credential cannot read a game', async () => {
  const server = createServer();
  try {
    const response = await server.inject({ method: 'GET', url: '/v1/games/unknown' });
    assert.equal(response.statusCode, 401);
    assert.deepEqual(response.json(), { error: 'invalidCredential' });
    assert.equal(response.headers['cache-control'], 'no-store');
  } finally {
    await server.close();
  }
});
