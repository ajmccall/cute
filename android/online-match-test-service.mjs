// The same isolated HTTPS and controlled Google verifier setup as server/test/https.test.ts.
// Run through check-online-match; no credentials or test routes in the app or service.
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';
import https from 'node:https';
import { join } from 'node:path';
import { createServer } from '../server/src/server.ts';
import { createTestGoogle } from '../server/test-support/google.ts';

const dir = process.argv[2];
const tls = {
  key: readFileSync(join(dir, 'key.pem')),
  cert: readFileSync(join(dir, 'cert.pem')),
};
const google = createTestGoogle();
// The second service gives each Player a short Clock, so a check can let one run out.
const CLOCK_SECONDS = 12;
const services = [
  createServer(join(dir, 'match.sqlite'), Date.now, tls, google.verifier),
  createServer(join(dir, 'clock.sqlite'), Date.now, tls, google.verifier, CLOCK_SECONDS * 1000),
];
const close = () => Promise.all(services.map(service => service.close()));
for (const signal of ['SIGINT', 'SIGTERM']) process.on(signal, close);
const [baseUrl, clockUrl] = await Promise.all(
  services.map(service => service.listen({ host: '127.0.0.1', port: 0 })),
);

function send(baseUrl, method, path, body, token) {
  return new Promise((resolve, reject) => {
    const request = https.request(baseUrl + path, {
      method,
      ca: tls.cert,
      headers: {
        'content-type': 'application/json',
        ...(token && { authorization: `Bearer ${token}` }),
      },
    }, response => {
      let text = '';
      response.setEncoding('utf8');
      response.on('data', chunk => { text += chunk; });
      response.on('end', () => resolve({ status: response.statusCode, body: JSON.parse(text) }));
      response.on('error', reject);
    });
    request.on('error', reject);
    request.setTimeout(5000, () => request.destroy(new Error('Service setup request timed out')));
    request.end(body && JSON.stringify(body));
  });
}

async function createPlayer(baseUrl, name) {
  const playerKey = randomUUID();
  const nonce = randomUUID();
  const idToken = google.sign(nonce, { sub: playerKey, given_name: name });
  const session = await send(baseUrl, 'POST', '/v1/sessions', { idToken, nonce });
  assert.equal(session.status, 200, 'Test sign-in failed');
  const playerToken = session.body.playerToken;
  const chosen = await send(baseUrl, 'PUT', '/v1/me/name', { name }, playerToken);
  assert.equal(chosen.status, 200, 'Test name setup failed');
  return { playerKey, playerToken, name };
}

try {
  // Each device check gets its own pair of Players, so one test never depends on another's match.
  const names = [
    'Ada', 'Grace', 'Amy', 'Beth', 'Cara', 'Dale', 'Eve', 'Finn',
    'Gina', 'Hugo', 'Iris', 'Jack', 'Kai', 'Lena', 'Milo', 'Nora',
    'Omar', 'Pia', 'Quin', 'Rosa', 'Sam', 'Tess', 'Uma', 'Vic',
    'Wes', 'Xena', 'Yara', 'Zoe', 'Abel', 'Bo', 'Cleo', 'Dara',
    'Enzo', 'Faye', 'Gus', 'Hana', 'Ivo', 'Joy', 'Kit', 'Liv',
    'Max', 'Nell', 'Ola', 'Per', 'Rex', 'Sia', 'Tom', 'Val',
    'Wren', 'Yves', 'Zara', 'Ari', 'Bea', 'Cy', 'Dov', 'Elle', 'Fay', 'Gil'
  ];
  const createPlayers = async url => {
    const players = [];
    for (const name of names) players.push(await createPlayer(url, name));
    return players;
  };
  const shortClock = { baseUrl: clockUrl, players: await createPlayers(clockUrl) };
  const all = { baseUrl, players: await createPlayers(baseUrl), shortClock };
  writeFileSync(join(dir, 'players.json'), JSON.stringify(all), { mode: 0o600 });
  writeFileSync(join(dir, 'ports'), [baseUrl, clockUrl].map(url => new URL(url).port).join(' '));
} catch (error) {
  await close();
  throw error;
}
