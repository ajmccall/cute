import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { randomUUID } from 'node:crypto';
import { DatabaseSync } from 'node:sqlite';
import { createServer } from '../src/server.js';
import { createGoogleVerifier } from '../src/google.js';
import { createTestGoogle, createKey, signIdToken } from '../test-support/google.js';
import { signIn, namedPlayer, auth, join as joinGame } from '../test-support/players.js';

function isolated() {
  const dir = mkdtempSync(join(tmpdir(), 'cute-session-'));
  return { dir, db: join(dir, 'db'), cleanup: () => rmSync(dir, { recursive: true, force: true }) };
}

test('first sign-in creates a Player keyed by Google subject with a creation-only suggestion and no game', async () => {
  const { dir, db, cleanup } = isolated();
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const nonce = randomUUID();
    const idToken = google.sign(nonce, { sub: 'google-subject-1', given_name: '  Ada   Lovelace ', name: 'Ignored Name', email: 'ada@example.test' });
    const reply = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken, nonce } });
    assert.equal(reply.statusCode, 200, reply.body);
    assert.equal(reply.headers['cache-control'], 'no-store');
    const body = reply.json();
    assert.match(body.playerToken, /^[A-Za-z0-9_-]{43}$/);
    assert.equal(Buffer.from(body.playerToken, 'base64url').length, 32);
    assert.deepEqual(body.player, { name: null });
    assert.equal(body.suggestedName, 'Ada Lovelace');
    assert.equal(body.game, null);

    // Exact retry replays the original response, same token, without calling Google or rotating.
    const retry = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken, nonce } });
    assert.equal(retry.statusCode, 200);
    assert.deepEqual(retry.json(), body);

    // The subject, not email, identifies the Player; suggestion is ignored on later sign-ins.
    const laterNonce = randomUUID();
    const laterToken = google.sign(laterNonce, { sub: 'google-subject-1', given_name: 'Changed', email: 'different@example.test' });
    const later = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken: laterToken, nonce: laterNonce } });
    assert.equal(later.statusCode, 200);
    assert.notEqual(later.json().playerToken, body.playerToken);
    assert.equal(later.json().suggestedName, 'Ada Lovelace');
    assert.equal(later.json().player.name, null);

    const otherNonce = randomUUID();
    const otherToken = google.sign(otherNonce, { sub: 'google-subject-2', email: 'ada@example.test' });
    const other = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken: otherToken, nonce: otherNonce } });
    assert.equal(other.statusCode, 200);
    assert.notEqual(other.json().playerToken, later.json().playerToken);
    assert.equal(other.json().suggestedName, null);
  } finally { await app.close(); cleanup(); }
});

test('creation suggestion falls back from invalid given_name to full name and never truncates', async () => {
  const { dir, db, cleanup } = isolated();
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const badGiven = await signIn(app, google, { sub: 'fallback', claims: { given_name: 'Bad😀', name: 'Sam Smith' } });
    assert.equal(badGiven.status, 200);
    assert.equal(badGiven.body.suggestedName, 'Sam Smith');
    const tooLong = await signIn(app, google, { sub: 'long', claims: { given_name: 'A'.repeat(21), name: 'Short Name' } });
    assert.equal(tooLong.body.suggestedName, 'Short Name');
    const none = await signIn(app, google, { sub: 'none', claims: { given_name: 'A'.repeat(21), name: '😀' } });
    assert.equal(none.body.suggestedName, null);
  } finally { await app.close(); cleanup(); }
});

test('invalid Google ID tokens and malformed exchanges return 401 invalidCredential or 400 invalidRequest', async () => {
  const { dir, db, cleanup } = isolated();
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const nonce = randomUUID();
    const valid = google.sign(nonce, { sub: 'subject-x' });
    const cases = [
      google.sign(nonce, { sub: 'subject-x', iss: 'https://evil.example' }),
      google.sign(nonce, { sub: 'subject-x', aud: 'wrong-client-id' }),
      google.sign(nonce, { sub: 'subject-x', exp: 1 }),
      google.sign('other-nonce', { sub: 'subject-x', nonce: 'other-nonce' }),
      google.sign(nonce, { sub: 'subject-x', nonce: 'other-nonce' }),
      `${valid.slice(0, -1)}${valid.endsWith('A') ? 'B' : 'A'}`,
      signIdToken(createKey('unknown-kid'), { iss: 'https://accounts.google.com', aud: google.audience, exp: Math.floor(Date.now() / 1000) + 3600, sub: 'subject-x', nonce }),
      'not-a-jwt',
    ];
    for (const idToken of cases) {
      const reply = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken, nonce } });
      assert.equal(reply.statusCode, 401, `${idToken}: ${reply.body}`);
      assert.deepEqual(reply.json(), { error: 'invalidCredential' });
    }
    for (const payload of [{ idToken: valid }, { nonce }, { idToken: valid, nonce, extra: true }, { idToken: '', nonce }]) {
      const reply = await app.inject({ method: 'POST', url: '/v1/sessions', payload });
      assert.equal(reply.statusCode, 400);
      assert.deepEqual(reply.json(), { error: 'invalidRequest' });
    }
    // A different ID token presenting an already-used nonce is refused.
    const first = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken: valid, nonce } });
    assert.equal(first.statusCode, 200);
    const different = google.sign(nonce, { sub: 'subject-x', given_name: 'Different' });
    const reuse = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken: different, nonce } });
    assert.equal(reuse.statusCode, 401);
    assert.deepEqual(reuse.json(), { error: 'invalidCredential' });
  } finally { await app.close(); cleanup(); }
});

test('a server created without a verifier rejects exchanges and never reads CUTE_GOOGLE_CLIENT_ID', async () => {
  const { db, cleanup } = isolated();
  const google = createTestGoogle({ audience: 'env-client-id' });
  const previous = process.env.CUTE_GOOGLE_CLIENT_ID;
  const originalFetch = globalThis.fetch;
  let fetched = 0;
  process.env.CUTE_GOOGLE_CLIENT_ID = google.audience;
  globalThis.fetch = (async () => {
    fetched++;
    return new Response(JSON.stringify({ keys: google.current.map(key => key.jwk) }), { status: 200, headers: { 'content-type': 'application/json', 'cache-control': 'max-age=3600' } });
  }) as typeof fetch;
  const app = createServer(db);
  try {
    const nonce = randomUUID();
    const idToken = google.sign(nonce, { sub: 'no-verifier-subject' });
    const reply = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken, nonce } });
    assert.equal(reply.statusCode, 401, reply.body);
    assert.deepEqual(reply.json(), { error: 'invalidCredential' });
    assert.equal(fetched, 0);
  } finally {
    await app.close();
    globalThis.fetch = originalFetch;
    if (previous === undefined) delete process.env.CUTE_GOOGLE_CLIENT_ID; else process.env.CUTE_GOOGLE_CLIENT_ID = previous;
    cleanup();
  }
});

test('concurrent sign-in exchanges keep one Player per subject, exactly one newest active token, and exact retry replies', async () => {
  const { dir, db, cleanup } = isolated();
  const google = createTestGoogle();
  let app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const sameSubject = 'concurrent-sign-in-same';
    const requests = Array.from({ length: 6 }, () => {
      const nonce = randomUUID();
      return { nonce, idToken: google.sign(nonce, { sub: sameSubject, given_name: 'Ada' }) };
    });
    const replies = await Promise.all(requests.map(request => app.inject({ method: 'POST', url: '/v1/sessions', payload: request })));
    assert.ok(replies.every(reply => reply.statusCode === 200), JSON.stringify(replies.map(reply => reply.body)));
    const tokens = replies.map(reply => reply.json().playerToken as string);
    assert.equal(new Set(tokens).size, requests.length);

    const identical = { nonce: randomUUID(), idToken: '' };
    identical.idToken = google.sign(identical.nonce, { sub: 'concurrent-sign-in-identical', given_name: 'Grace' });
    const identicalReplies = await Promise.all(Array.from({ length: 5 }, () => app.inject({ method: 'POST', url: '/v1/sessions', payload: identical })));
    assert.ok(identicalReplies.every(reply => reply.statusCode === 200), JSON.stringify(identicalReplies.map(reply => reply.body)));
    const identicalTokens = new Set(identicalReplies.map(reply => reply.json().playerToken as string));
    assert.equal(identicalTokens.size, 1);
    const identicalToken = [...identicalTokens][0];

    const otherSubjects = Array.from({ length: 4 }, (_, index) => ({ sub: `concurrent-sign-in-other-${index}`, nonce: randomUUID() }));
    const otherRequests = otherSubjects.map(subject => ({ nonce: subject.nonce, idToken: google.sign(subject.nonce, { sub: subject.sub, given_name: `Other${subject.sub}` }) }));
    const otherReplies = await Promise.all(otherRequests.map(request => app.inject({ method: 'POST', url: '/v1/sessions', payload: request })));
    assert.ok(otherReplies.every(reply => reply.statusCode === 200), JSON.stringify(otherReplies.map(reply => reply.body)));
    const otherTokens = otherReplies.map(reply => reply.json().playerToken as string);
    assert.equal(new Set(otherTokens).size, otherSubjects.length);

    const sqlite = new DatabaseSync(db);
    try {
      const count = (subject: string) => (sqlite.prepare('SELECT COUNT(*) AS count FROM players WHERE subject=?').get(subject) as { count: number }).count;
      assert.equal(count(sameSubject), 1);
      assert.equal(count('concurrent-sign-in-identical'), 1);
      for (const subject of otherSubjects) assert.equal(count(subject.sub), 1);
      assert.equal((sqlite.prepare('SELECT COUNT(*) AS count FROM exchanges WHERE subject=?').get(sameSubject) as { count: number }).count, requests.length);
      assert.equal((sqlite.prepare('SELECT COUNT(*) AS count FROM exchanges WHERE nonce=?').get(identical.nonce) as { count: number }).count, 1);
    } finally { sqlite.close(); }

    const probe = (token: string, name: string) => app.inject({ method: 'PUT', url: '/v1/me/name', headers: auth(token), payload: { name } });
    const sameSubjectProbes = await Promise.all(tokens.map(token => probe(token, 'Ada')));
    assert.equal(sameSubjectProbes.filter(reply => reply.statusCode === 200).length, 1);
    assert.equal(sameSubjectProbes.filter(reply => reply.statusCode === 401).length, tokens.length - 1);
    const activeToken = tokens[sameSubjectProbes.findIndex(reply => reply.statusCode === 200)];
    const otherProbes = await Promise.all(otherTokens.map((token, index) => probe(token, `Other ${index}`)));
    assert.ok(otherProbes.every(reply => reply.statusCode === 200), JSON.stringify(otherProbes.map(reply => reply.body)));
    assert.equal((await probe(identicalToken, 'Grace')).statusCode, 200);
    const lookup = (token: string) => app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(token) });

    // Exact retry replays the original reply and token without rotating, even after restart.
    const replay = await app.inject({ method: 'POST', url: '/v1/sessions', payload: requests[0] });
    assert.equal(replay.statusCode, 200);
    assert.equal(replay.json().playerToken, tokens[0]);
    assert.equal((await lookup(tokens[0])).statusCode, tokens[0] === activeToken ? 200 : 401);
    const replaced = { nonce: randomUUID(), idToken: '' };
    replaced.idToken = google.sign(replaced.nonce, { sub: sameSubject });
    const newest = await app.inject({ method: 'POST', url: '/v1/sessions', payload: replaced });
    assert.equal(newest.statusCode, 200);
    const newestToken = newest.json().playerToken as string;
    for (const token of tokens) assert.equal((await lookup(token)).statusCode, 401);
    assert.equal((await lookup(newestToken)).statusCode, 200);

    await app.close();
    app = createServer(db, Date.now, undefined, google.verifier);
    const replayAfterRestart = await app.inject({ method: 'POST', url: '/v1/sessions', payload: requests[0] });
    assert.equal(replayAfterRestart.statusCode, 200);
    assert.equal(replayAfterRestart.json().playerToken, tokens[0]);
    assert.equal((await lookup(newestToken)).statusCode, 200);
    assert.equal((await lookup(tokens[0])).statusCode, 401);
  } finally { await app.close(); cleanup(); }
});

test('newest sign-in owns the only active Player token; old token gets 401 invalidCredential', async () => {
  const { dir, db, cleanup } = isolated();
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const first = await namedPlayer(app, google, 'Ada', { sub: 'same-subject' });
    const second = await signIn(app, google, { sub: 'same-subject' });
    assert.notEqual(second.token, first.token);
    assert.equal(second.body.player.name, 'Ada');
    assert.equal(second.body.suggestedName, null);
    const denied = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(first.token) });
    assert.equal(denied.statusCode, 401);
    assert.deepEqual(denied.json(), { error: 'invalidCredential' });
    const allowed = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(second.token) });
    assert.equal(allowed.statusCode, 200);
    assert.deepEqual(allowed.json(), { game: null });
    // Newer sign-in does not clear the game or rename the Player.
    const renamed = await app.inject({ method: 'PUT', url: '/v1/me/name', headers: auth(second.token), payload: { name: 'Ada L' } });
    assert.equal(renamed.statusCode, 200);
  } finally { await app.close(); cleanup(); }
});

test('sign-out is always 204, idempotent, leaves the game untouched, and does not clear a newer session', async () => {
  const { dir, db, cleanup } = isolated();
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const signed = await namedPlayer(app, google, 'Ada', { sub: 'signout-subject' });
    const signOut = (token?: string) => app.inject({ method: 'DELETE', url: '/v1/session', ...(token ? { headers: auth(token) } : {}) });
    assert.equal((await signOut(signed.token)).statusCode, 204);
    assert.equal((await signOut(signed.token)).statusCode, 204);
    assert.equal((await signOut()).statusCode, 204);
    assert.equal((await signOut('not-a-token')).statusCode, 204);
    assert.equal((await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(signed.token) })).statusCode, 401);

    // Sign back in resumes the same Player; an old token clearing after a newer sign-in must not sign the new phone out.
    const nonce = randomUUID();
    const idToken = google.sign(nonce, { sub: 'signout-subject' });
    const again = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken, nonce } });
    const fresh = again.json().playerToken;
    assert.equal(again.statusCode, 200);
    assert.equal((await signOut(signed.token)).statusCode, 204);
    assert.equal((await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(fresh) })).statusCode, 200);

    // Exact exchange replay still returns the original reply, but its old token remains invalid.
    const replay = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken, nonce } });
    assert.equal(replay.statusCode, 200);
    assert.equal(replay.json().playerToken, fresh);
    assert.equal((await signOut(fresh)).statusCode, 204);
    const afterSignOutReplay = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken, nonce } });
    assert.equal(afterSignOutReplay.statusCode, 200);
    assert.equal(afterSignOutReplay.json().playerToken, fresh);
    assert.equal((await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(fresh) })).statusCode, 401);
  } finally { await app.close(); cleanup(); }
});

test('sign-out while waiting leaves the Seat and waiting game intact for the other device', async () => {
  const { dir, db, cleanup } = isolated();
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const creator = await namedPlayer(app, google, 'Ada', { sub: 'waiting-signout' });
    const waiting = await joinGame(app, creator.token);
    assert.equal(waiting.status, 200);
    assert.equal(waiting.body.game.state, 'waiting');
    assert.equal((await app.inject({ method: 'DELETE', url: '/v1/session', headers: auth(creator.token) })).statusCode, 204);
    const resumed = await signIn(app, google, { sub: 'waiting-signout' });
    const looked = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(resumed.token) });
    assert.equal(looked.statusCode, 200);
    assert.equal(looked.json().game.id, waiting.body.game.id);
    assert.equal(looked.json().game.state, 'waiting');
    assert.equal(looked.json().game.seat, waiting.body.seat);
    assert.equal(looked.json().game.names[waiting.body.seat], 'Ada');
  } finally { await app.close(); cleanup(); }
});

test('Google signing keys are cached, refreshed once on rotation, and fetch failure is not reported as valid or invalid credentials', async () => {
  const { dir, db, cleanup } = isolated();
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const a = await signIn(app, google, { sub: 'cache-a' });
    await signIn(app, google, { sub: 'cache-b' });
    assert.equal(a.status, 200);
    assert.equal(google.fetches, 1);
    const oldKey = google.current[0];
    const [newKey] = google.rotate();
    const rotated = await signIn(app, google, { sub: 'cache-c' });
    assert.equal(rotated.status, 200);
    assert.equal(google.fetches, 2);
    const stale = google.sign(randomUUID(), { sub: 'cache-d' }, { key: oldKey });
    const staleReply = await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken: stale, nonce: JSON.parse(Buffer.from(stale.split('.')[1], 'base64url').toString()).nonce } });
    assert.equal(staleReply.statusCode, 401);
    const fresh = google.sign(randomUUID(), { sub: 'cache-e' }, { key: newKey });
    const freshNonce = JSON.parse(Buffer.from(fresh.split('.')[1], 'base64url').toString()).nonce;
    assert.equal((await app.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken: fresh, nonce: freshNonce } })).statusCode, 200);
  } finally { await app.close(); cleanup(); }

  const second = isolated();
  const tokenGoogle = createTestGoogle();
  const broken = createServer(second.db, Date.now, undefined, createGoogleVerifier({ audience: tokenGoogle.audience, fetchKeys: async () => { throw new Error('Google unreachable'); } }));
  try {
    const nonce = randomUUID();
    const idToken = tokenGoogle.sign(nonce, { sub: 'offline' });
    const reply = await broken.inject({ method: 'POST', url: '/v1/sessions', payload: { idToken, nonce } });
    assert.equal(reply.statusCode, 500);
    assert.deepEqual(reply.json(), { error: 'internalError' });
  } finally { await broken.close(); second.cleanup(); }
});
