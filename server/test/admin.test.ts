import { test } from 'vitest';
import assert from 'node:assert/strict';
import { authorization, basic, openMatchesPath, playersPath, service } from '../test-support/operator.js';
import { createServer, createStore } from '../test-support/service.js';

const pages = ['/admin', '/admin/dashboard.css', '/admin/dashboard.js'];

test('without a password there is no dashboard, whatever is sent', async () => {
  for (const adminPassword of [undefined, '', ' ']) {
    const app = createServer(createStore(), undefined, undefined, { adminPassword });
    for (const path of [...pages, openMatchesPath, playersPath]) {
      for (const authorization of ['', basic('undefined'), basic(adminPassword ?? '')]) {
        const reply = await app.inject({ method: 'GET', url: path, headers: { authorization } });
        assert.equal(reply.statusCode, 404, path);
        assert.equal(reply.body, '');
      }
    }
  }
});

test('the dashboard and both lists need the password, and nothing of the page is given away before it', async () => {
  const s = service();
  for (const path of [...pages, openMatchesPath, playersPath, '/admin/other']) {
    for (const wrong of ['', basic('wrong'), `Bearer ${authorization.slice(6)}`]) {
      const denied = await s.read(path, { authorization: wrong });
      assert.equal(denied.statusCode, 401, path);
      assert.equal(denied.headers['cache-control'], 'no-store');
      assert.equal(denied.headers['www-authenticate'], 'Basic realm="Admin", charset="UTF-8"');
      assert.deepEqual(denied.json(), { error: 'invalidCredential' });
    }
  }
  for (const [path, type, content] of [
    ['/admin', /^text\/html/, /<title>Admin<\/title>/], ['/admin/dashboard.css', /^text\/css/, /table/], ['/admin/dashboard.js', /^text\/javascript/, /Refresh failed/],
  ] as const) {
    const reply = await s.read(path);
    assert.equal(reply.statusCode, 200, path);
    assert.equal(reply.headers['cache-control'], 'no-store');
    assert.equal(reply.headers['content-security-policy'], "default-src 'self'; frame-ancestors 'none'; base-uri 'none'");
    assert.match(reply.headers['content-type'], type);
    assert.match(reply.body, content);
  }
  assert.deepEqual((await s.read(openMatchesPath)).json(), { matches: [] });
  assert.deepEqual((await s.read(playersPath)).json(), { players: [] });
});

test('the dashboard only reads: other methods and paths answer 404', async () => {
  const s = service();
  for (const path of [...pages, openMatchesPath, playersPath]) {
    for (const method of ['POST', 'PUT', 'DELETE']) assert.equal((await s.read(path, undefined, method)).statusCode, 404, `${method} ${path}`);
  }
  for (const path of ['/admin/', '/admin/index.html', '/admin/other', '/admin/constructor', '/admin/v1/me/game', '/administrator', '/', '/index.html', '/dashboard.css', '/dashboard.js']) {
    assert.equal((await s.read(path)).statusCode, 404, path);
  }
});

test('a Player token never opens the dashboard or either list, and the password never opens a Player\u2019s routes', async () => {
  const s = service();
  const token = await s.signIn('Ada');
  for (const path of [...pages, openMatchesPath, playersPath]) {
    const denied = await s.read(path, { authorization: `Bearer ${token}` });
    assert.equal(denied.statusCode, 401);
    assert.match(denied.headers['www-authenticate'], /^Basic /);
  }
  assert.equal((await s.read('/v1/me/game')).statusCode, 401);
});
