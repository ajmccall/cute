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
const service = createServer(join(dir, 'match.sqlite'), Date.now, tls, google.verifier);
for (const signal of ['SIGINT', 'SIGTERM']) process.on(signal, () => service.close());
const baseUrl = await service.listen({ host: '127.0.0.1', port: 0 });

function send(method, path, body, token) {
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

async function createPlayer(name) {
  const playerKey = randomUUID();
  const nonce = randomUUID();
  const idToken = google.sign(nonce, { sub: playerKey, given_name: name });
  const session = await send('POST', '/v1/sessions', { idToken, nonce });
  assert.equal(session.status, 200, 'Test sign-in failed');
  const playerToken = session.body.playerToken;
  const chosen = await send('PUT', '/v1/me/name', { name }, playerToken);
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
    'Max', 'Nell'
  ];
  const players = [];
  for (const name of names) players.push(await createPlayer(name));
  writeFileSync(join(dir, 'players.json'), JSON.stringify({ baseUrl, players }), { mode: 0o600 });
  writeFileSync(join(dir, 'port'), new URL(baseUrl).port);
} catch (error) {
  await service.close();
  throw error;
}
