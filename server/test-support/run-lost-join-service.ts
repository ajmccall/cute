import { readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { createInterface } from 'node:readline';
import { startInstance } from './instance.js';
import { createLostJoinProxy, EvidenceError } from './lost-join-proxy.js';

const dir = process.argv[2];
const audience = process.env.CUTE_GOOGLE_CLIENT_ID?.trim();
if (!audience) {
 console.error('CUTE_GOOGLE_CLIENT_ID is required: set it to the Google web OAuth client ID both apps use for sign-in');
 process.exit(1);
}
const [key, cert, ca] = ['server.key', 'server.pem', 'ca.pem'].map(file => join(dir, file));
let instance: Awaited<ReturnType<typeof startInstance>> | undefined;
try {
 instance = await startInstance({ data: dir, key, cert, googleClientId: audience });
 const proxy = createLostJoinProxy({ key: readFileSync(key), cert: readFileSync(cert), ca: readFileSync(ca), upstream: instance.url, report: console.log });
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
 await instance?.stop();
}
