import { Store } from './store.js';
import { createServer } from './server.js';
import { createGoogleVerifier } from './google.js';
import { readFileSync } from 'node:fs';
const args = process.argv.slice(2), command = args.shift();
const option = (name: string) => { const n = args.indexOf(name); if (n < 0 || !args[n + 1] || args[n + 1].startsWith('--')) throw new Error(`Missing ${name}`); return args[n + 1]; };
function portOption(name: string) {
  const port = Number(option(name));
  if (!Number.isInteger(port) || port < 0 || port > 65535) throw new Error('Invalid port');
  return port;
}
try {
  const db = option('--db');
  if (command === 'serve') {
    const host = option('--host'), port = portOption('--port');
    const adminPort = args.includes('--admin-port') ? portOption('--admin-port') : undefined;
    const password = process.env.CUTE_ADMIN_PASSWORD;
    if (adminPort !== undefined && !password?.trim()) throw new Error('Missing CUTE_ADMIN_PASSWORD');
    if (adminPort === port && port !== 0) throw new Error('Administration requires a separate port');
    const audience = option('--google-client-id');
    const app = createServer(db, Date.now, { key: readFileSync(option('--key')), cert: readFileSync(option('--cert')) }, createGoogleVerifier({ audience }));
    try {
      const address = await app.listen({ host, port });
      const admin = adminPort === undefined ? undefined : await app.listenForOperator(adminPort, password!);
      console.log(address);
      if (admin) console.log(admin);
    } catch (e) { await app.close(); throw e; }
  } else {
    const store = new Store(db);
    try {
      if (command === 'reset') { store.reset(option('--match')); console.log(JSON.stringify({ removed: true })); }
      else throw new Error('Unknown command');
    } finally { store.close(); }
  }
} catch (e) { console.error(e instanceof Error ? e.message : 'Command failed'); process.exitCode = 1; }
