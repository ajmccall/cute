// Starts the two local instances check-online-match plays against, the way server/test/served.test.ts
// starts one, with test Google keys. Run through check-online-match.
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { createTestGoogle } from '../server/test-support/google.ts';
import { request } from '../server/test-support/https.ts';
import { startInstance } from '../server/test-support/instance.ts';

const dir = process.argv[2];
const [key, cert] = ['key.pem', 'cert.pem'].map(file => join(dir, file));
const ca = readFileSync(cert);
const google = createTestGoogle();

function start(name, clockSeconds) {
  const data = join(dir, name);
  mkdirSync(data);
  return startInstance({ data, key, cert, googleKey: google.current[0].jwk, clockSeconds });
}

// The second instance gives each Player a short Clock, so a check can let one run out.
const starting = [start('match'), start('clock', 12)];

async function stop(code) {
  for (const { value } of await Promise.allSettled(starting)) await value?.stop();
  process.exit(code);
}
for (const signal of ['SIGINT', 'SIGTERM']) process.on(signal, () => stop(0));

async function send(url, method, path, body, token) {
  const reply = await request(method, `${url}/v1/${path}`, { ca, token, body });
  assert.equal(reply.status, 200, 'Test Player setup failed');
  return reply.body;
}

async function createPlayer(url, name) {
  const playerKey = randomUUID();
  const nonce = randomUUID();
  const idToken = google.sign(nonce, { sub: playerKey, given_name: name });
  const { playerToken } = await send(url, 'POST', 'sessions', { idToken, nonce });
  await send(url, 'PUT', 'me/name', { name }, playerToken);
  return { playerKey, playerToken, name };
}

// Each device check gets its own pair of Players, so one test never depends on another's match.
const names = [
  'Ada', 'Grace', 'Amy', 'Beth', 'Cara', 'Dale', 'Eve', 'Finn',
  'Gina', 'Hugo', 'Iris', 'Jack', 'Kai', 'Lena', 'Milo', 'Nora',
  'Omar', 'Pia', 'Quin', 'Rosa', 'Sam', 'Tess', 'Uma', 'Vic',
  'Wes', 'Xena', 'Yara', 'Zoe', 'Abel', 'Bo', 'Cleo', 'Dara',
  'Enzo', 'Faye', 'Gus', 'Hana', 'Ivo', 'Joy', 'Kit', 'Liv',
  'Max', 'Nell', 'Ola', 'Per', 'Rex', 'Sia', 'Tom', 'Val',
  'Wren', 'Yves', 'Zara', 'Ari', 'Bea', 'Cy', 'Dov', 'Elle', 'Fay', 'Gil',
];

async function withPlayers({ url }) {
  const players = [];
  for (const name of names) players.push(await createPlayer(url, name));
  return { baseUrl: url, players };
}

try {
  const [match, shortClock] = await Promise.all((await Promise.all(starting)).map(withPlayers));
  writeFileSync(join(dir, 'players.json'), JSON.stringify({ ...match, shortClock }), { mode: 0o600 });
  writeFileSync(join(dir, 'ports'), [match, shortClock].map(({ baseUrl }) => new URL(baseUrl).port).join(' '));
} catch (error) {
  console.error(error);
  await stop(1);
}
