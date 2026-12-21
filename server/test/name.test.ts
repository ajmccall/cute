import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { randomUUID } from 'node:crypto';
import { createServer } from '../src/server.js';
import { createTestGoogle } from '../test-support/google.js';
import { signIn, namedPlayer, auth, join as joinGame, playableGame } from '../test-support/players.js';

function isolated() {
  const dir = mkdtempSync(join(tmpdir(), 'cute-name-'));
  return { dir, db: join(dir, 'db'), cleanup: () => rmSync(dir, { recursive: true, force: true }) };
}
const putName = (app: ReturnType<typeof createServer>, token: string, name: string) =>
  app.inject({ method: 'PUT', url: '/v1/me/name', headers: auth(token), payload: { name } });

test('name rules normalise NFKC, trim and collapse whitespace, and allow only the agreed characters', async () => {
  const { dir, db, cleanup } = isolated();
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const player = await signIn(app, google, { sub: 'name-rules' });
    const valid: [string, string][] = [
      ['  Ada   Lovelace ', 'Ada Lovelace'],
      ['Ｏ\u2019Neill', 'O\u2019Neill'],
      ["Anne-Marie", 'Anne-Marie'],
      ['J. Smith', 'J. Smith'],
      ['Иван', 'Иван'],
      ['李雷', '李雷'],
      ['123', '123'],
      ['e\u0301'.repeat(20), '\u00e9'.repeat(20)],
      ['Ａｌａｓｄａｉｒ', 'Alasdair'],
    ];
    for (const [input, expected] of valid) {
      const reply = await putName(app, player.token, input);
      assert.equal(reply.statusCode, 200, `${input}: ${reply.body}`);
      assert.equal(reply.json().player.name, expected);
    }
    const invalid = [
      '', '   ', 'A'.repeat(21), 'e\u0301'.repeat(21), 'Ada😀', 'Ada_1', 'Ada/B', 'Ada@home',
      'Ada\tLovelace', 'Ada\nLovelace', 'Ada\u200bLovelace', 'Ada\u2028Lovelace', 'Ada\u202eLovelace',
      '-.', '...', 'A  B'.replace(/ /g, '\u00a0').replace('B', '😀'),
    ];
    for (const input of invalid) {
      const reply = await putName(app, player.token, input);
      assert.equal(reply.statusCode, 422, `${JSON.stringify(input)}: ${reply.body}`);
      assert.deepEqual(reply.json(), { error: 'invalidName' });
      assert.ok(!reply.body.includes(input) || input === '');
    }
  } finally { await app.close(); cleanup(); }
});

test('names are unique after Unicode case folding and whitespace collapse; taken and invalid stay distinct', async () => {
  const { dir, db, cleanup } = isolated();
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const first = await namedPlayer(app, google, 'Straße', { sub: 'unique-1' });
    const second = await signIn(app, google, { sub: 'unique-2' });
    const taken = await putName(app, second.token, '  STRASSE  ');
    assert.equal(taken.statusCode, 409);
    assert.deepEqual(taken.json(), { error: 'nameTaken' });
    assert.ok(!taken.body.includes('STRASSE'));
    const takenCapitalSharpS = await putName(app, second.token, 'STRAẞE');
    assert.equal(takenCapitalSharpS.statusCode, 409);
    assert.deepEqual(takenCapitalSharpS.json(), { error: 'nameTaken' });
    const takenAlasdair = await (async () => { await putName(app, first.token, 'Alasdair'); return putName(app, second.token, 'ALASDAIR'); })();
    assert.equal(takenAlasdair.statusCode, 409);
    const invalid = await putName(app, second.token, 'Ada 😀');
    assert.equal(invalid.statusCode, 422);
    assert.deepEqual(invalid.json(), { error: 'invalidName' });
    // The rejected save did not set a name or create game access.
    const lookup = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(second.token) });
    assert.equal(lookup.statusCode, 422);
    assert.equal(lookup.json().error, 'actionNotAllowed');
    // The same Player may change only the display casing of their own name.
    const own = await putName(app, first.token, 'strasse');
    assert.equal(own.statusCode, 200);
    assert.equal(own.json().player.name, 'strasse');
  } finally { await app.close(); cleanup(); }
});

test('Unicode case folding keeps dotless ı distinct from i while folding ß/ẞ, final sigma and İ', async () => {
  const { dir, db, cleanup } = isolated();
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const dotless = await namedPlayer(app, google, 'ı', { sub: 'fold-dotless' });
    assert.equal(dotless.name, 'ı');
    const upperI = await signIn(app, google, { sub: 'fold-upper-i' });
    const upperIReply = await putName(app, upperI.token, 'I');
    assert.equal(upperIReply.statusCode, 200, upperIReply.body);
    const lowerI = await signIn(app, google, { sub: 'fold-lower-i' });
    const lowerIReply = await putName(app, lowerI.token, 'i');
    assert.equal(lowerIReply.statusCode, 409);
    assert.deepEqual(lowerIReply.json(), { error: 'nameTaken' });

    const sharp = await signIn(app, google, { sub: 'fold-capital-sharp-s' });
    assert.equal((await putName(app, sharp.token, 'STRAẞE')).statusCode, 200);
    const sharpTaken = await signIn(app, google, { sub: 'fold-lower-sharp-s' });
    const sharpTakenReply = await putName(app, sharpTaken.token, 'straße');
    assert.equal(sharpTakenReply.statusCode, 409);
    assert.deepEqual(sharpTakenReply.json(), { error: 'nameTaken' });

    const sigma = await signIn(app, google, { sub: 'fold-sigma' });
    assert.equal((await putName(app, sigma.token, 'Σ')).statusCode, 200);
    const finalSigma = await signIn(app, google, { sub: 'fold-final-sigma' });
    const finalSigmaReply = await putName(app, finalSigma.token, 'ς');
    assert.equal(finalSigmaReply.statusCode, 409);
    assert.deepEqual(finalSigmaReply.json(), { error: 'nameTaken' });
    const smallSigma = await signIn(app, google, { sub: 'fold-small-sigma' });
    const smallSigmaReply = await putName(app, smallSigma.token, 'σ');
    assert.equal(smallSigmaReply.statusCode, 409);
    assert.deepEqual(smallSigmaReply.json(), { error: 'nameTaken' });

    const dotted = await signIn(app, google, { sub: 'fold-dotted-i' });
    assert.equal((await putName(app, dotted.token, 'İa')).statusCode, 200);
    const plain = await signIn(app, google, { sub: 'fold-plain-i' });
    assert.equal((await putName(app, plain.token, 'ia')).statusCode, 200);
    const combining = await signIn(app, google, { sub: 'fold-combining-dot' });
    const combiningReply = await putName(app, combining.token, 'i\u0307a');
    assert.equal(combiningReply.statusCode, 409);
    assert.deepEqual(combiningReply.json(), { error: 'nameTaken' });
  } finally { await app.close(); cleanup(); }
});

test('a confirmed name gates game lookup, joining, cancelling and actions', async () => {
  const { dir, db, cleanup } = isolated();
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const unnamed = await signIn(app, google, { sub: 'gated' });
    const checks = [
      app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(unnamed.token) }),
      app.inject({ method: 'POST', url: '/v1/me/joins', headers: auth(unnamed.token), payload: { joinId: randomUUID(), target: 15 } }),
      app.inject({ method: 'POST', url: '/v1/me/cancel-waiting', headers: auth(unnamed.token), payload: { cancelId: randomUUID() } }),
      app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(unnamed.token), payload: { actionId: randomUUID(), gameId: randomUUID(), expectedRevision: 0, kind: 'resign' } }),
    ];
    for (const reply of await Promise.all(checks)) {
      assert.equal(reply.statusCode, 422);
      assert.deepEqual(reply.json(), { error: 'actionNotAllowed' });
    }
    assert.equal((await putName(app, unnamed.token, 'Ada')).statusCode, 200);
    const lookup = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(unnamed.token) });
    assert.equal(lookup.statusCode, 200);
    assert.deepEqual(lookup.json(), { game: null });
    const joined = await joinGame(app, unnamed.token);
    assert.equal(joined.status, 200);
  } finally { await app.close(); cleanup(); }
});

test('captured Seat names stay unchanged by a rename, and waiting never reveals a prospective opponent', async () => {
  const { dir, db, cleanup } = isolated();
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const creator = await namedPlayer(app, google, 'Ada', { sub: 'capture-creator' });
    const waiting = await joinGame(app, creator.token);
    assert.equal(waiting.status, 200);
    assert.equal(waiting.body.game.state, 'waiting');
    const seat = waiting.body.seat as 'white' | 'black';
    const other = seat === 'white' ? 'black' : 'white';
    assert.equal(waiting.body.game.names[seat], 'Ada');
    assert.equal(waiting.body.game.names[other], null);

    const renamed = await putName(app, creator.token, 'Ada Lovelace');
    assert.equal(renamed.statusCode, 200);
    assert.equal(renamed.json().player.name, 'Ada Lovelace');
    assert.equal(renamed.json().game.names[seat], 'Ada');
    const waitingRead = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(creator.token) });
    assert.equal(waitingRead.json().game.names[seat], 'Ada');
    assert.equal(waitingRead.json().game.names[other], null);

    const joiner = await namedPlayer(app, google, 'Grace', { sub: 'capture-joiner' });
    const matched = await joinGame(app, joiner.token);
    assert.equal(matched.status, 200);
    assert.equal(matched.body.seat, other);
    assert.deepEqual(matched.body.game.names, { ...matched.body.game.names, [seat]: 'Ada', [other]: 'Grace' });
    for (const [token, tokenSeat] of [[creator.token, seat], [joiner.token, other]] as const) {
      const read = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(token) });
      assert.equal(read.statusCode, 200);
      assert.equal(read.json().game.seat, tokenSeat);
      assert.equal(read.json().game.names.white, seat === 'white' ? 'Ada' : 'Grace');
      assert.equal(read.json().game.names.black, seat === 'black' ? 'Ada' : 'Grace');
    }
  } finally { await app.close(); cleanup(); }
});

test('renaming between games keeps the board captured names while sign-in shows the new name', async () => {
  const { dir, db, cleanup } = isolated();
  const google = createTestGoogle();
  const app = createServer(db, Date.now, undefined, google.verifier);
  try {
    const { white, black, game } = await playableGame(app, google, { white: 'Ada', black: 'Grace' });
    const resign = await app.inject({ method: 'POST', url: '/v1/me/game/actions', headers: auth(white.token), payload: { actionId: randomUUID(), gameId: game.id, expectedRevision: 1, kind: 'resign' } });
    assert.equal(resign.statusCode, 200, resign.body);
    assert.equal(resign.json().game.state, 'betweenGames');
    const rename = await putName(app, white.token, 'Ada New');
    assert.equal(rename.statusCode, 200);
    assert.equal(rename.json().player.name, 'Ada New');
    assert.equal(rename.json().game.names.white, 'Ada');
    const blackRead = await app.inject({ method: 'GET', url: '/v1/me/game', headers: auth(black.token) });
    assert.equal(blackRead.json().game.names.white, 'Ada');
    const exchange = await signIn(app, google, { sub: white.sub });
    assert.equal(exchange.status, 200);
    assert.equal(exchange.body.player.name, 'Ada New');
    assert.equal(exchange.body.game.names.white, 'Ada');
  } finally { await app.close(); cleanup(); }
});
