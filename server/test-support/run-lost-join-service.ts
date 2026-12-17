import { readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { createInterface } from 'node:readline';
import { createServer } from '../src/server.js';
import { createGoogleVerifier } from '../src/google.js';
import { createLostJoinProxy, EvidenceError } from './lost-join-proxy.js';

const dir = process.argv[2];
const audience = process.env.CUTE_GOOGLE_CLIENT_ID?.trim();
if (!audience) {
 console.error('CUTE_GOOGLE_CLIENT_ID is required: set it to the Google web OAuth client ID both apps use for sign-in');
 process.exit(1);
}
const key = readFileSync(join(dir, 'server.key'));
const cert = readFileSync(join(dir, 'server.pem'));
const ca = readFileSync(join(dir, 'ca.pem'));
const app = createServer(join(dir, 'game.sqlite'), Date.now, { key, cert },
  createGoogleVerifier({ audience }));
try {
 const upstream = await app.listen({ host: '127.0.0.1', port: 0 });
 const proxy = createLostJoinProxy({ key, cert, ca, upstream, report: console.log });
 await new Promise<void>((resolve, reject) => {
  proxy.server.once('error', reject);
  proxy.server.listen(0, '127.0.0.1', resolve);
 });
 try {
  const address = proxy.server.address();
  if (!address || typeof address === 'string') throw new Error('No proxy port');
  writeFileSync(join(dir, 'port'), String(address.port));
  const commands = createInterface({ input: process.stdin });
  for await (const command of commands) {
   if (command === 'verify') {
    await proxy.verify();
    writeFileSync(join(dir, 'verified'), 'ok\n');
   }
  }
 } finally {
  proxy.server.closeAllConnections();
  await new Promise<void>(resolve => proxy.server.close(() => resolve()));
 }
} catch (error) {
 console.error(error instanceof EvidenceError ? error.message : 'Could not start or verify the local HTTPS service');
 process.exitCode = 1;
} finally {
 await app.close();
}
