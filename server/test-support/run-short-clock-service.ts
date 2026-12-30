import { readFileSync } from 'node:fs';
import { parseArgs } from 'node:util';
import { createServer } from '../src/server.js';
import { createGoogleVerifier } from '../src/google.js';

// Test only: the local HTTPS service with a short Clock, so a check can let one run out. The real start-up command has no such setting.
const names = ['clock-seconds', 'db', 'host', 'port', 'key', 'cert', 'google-client-id'];
try {
  const { values } = parseArgs({ options: Object.fromEntries(names.map(name => [name, { type: 'string' as const }])) });
  const option = (name: string) => { const value = values[name]; if (!value) throw new Error(`Missing --${name}`); return value; };
  const seconds = Number(option('clock-seconds'));
  if (!Number.isInteger(seconds) || seconds < 1) throw new Error('--clock-seconds must be a whole number of seconds');
  const app = createServer(option('db'), Date.now, { key: readFileSync(option('key')), cert: readFileSync(option('cert')) },
    createGoogleVerifier({ audience: option('google-client-id') }), seconds * 1000);
  console.log(await app.listen({ host: option('host'), port: Number(option('port')) }));
} catch (error) { console.error(error instanceof Error ? error.message : 'Could not start the service'); process.exitCode = 1; }
