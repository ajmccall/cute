import { spawn } from 'node:child_process';
import { once } from 'node:events';
import { writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

// Test only: starts the service on this machine over HTTPS, through the test-only entry, for checks that run in Node.
export type InstanceOptions = {
  // A private folder for the stored data. The same folder again is the same service, restarted.
  data: string;
  // The paths of the TLS private key and certificate. The certificate must name 127.0.0.1.
  key: string;
  cert: string;
  // A free port is chosen if none is given.
  port?: number;
  googleClientId?: string;
  adminPassword?: string;
  // The public JWK that ID tokens are checked with, in place of Google's own keys.
  googleKey?: JsonWebKey;
  // Each Player's Clock in a new game, in place of 10 minutes.
  clockSeconds?: number;
};

const server = fileURLToPath(new URL('..', import.meta.url));

export async function startInstance({ data, key, cert, port = 0, googleClientId = 'test-client-id', adminPassword, googleKey, clockSeconds }: InstanceOptions) {
  const settings = { GOOGLE_CLIENT_ID: googleClientId, ADMIN_PASSWORD: adminPassword, TEST_GOOGLE_KEY: googleKey && JSON.stringify(googleKey), CLOCK_SECONDS: clockSeconds };
  const env = join(data, 'service.env');
  writeFileSync(env, Object.entries(settings).filter(([, value]) => value !== undefined).map(([name, value]) => `${name}='${value}'\n`).join(''), { mode: 0o600 });
  const child = spawn(process.execPath, [
    'node_modules/wrangler/bin/wrangler.js', 'dev', 'test-support/worker.ts', '--port', String(port),
    '--https-key-path', key, '--https-cert-path', cert, '--env-file', env, '--persist-to', data, '--show-interactive-dev-session=false',
  ], { cwd: server, env: { ...process.env, WRANGLER_SEND_METRICS: 'false' }, stdio: ['ignore', 'pipe', 'pipe'] });
  const stop = async () => {
    if (child.exitCode !== null || child.signalCode !== null) return;
    child.kill('SIGTERM');
    await once(child, 'exit');
  };
  let output = '';
  const url = await new Promise<string>((resolve, reject) => {
    for (const stream of [child.stdout, child.stderr]) {
      stream.setEncoding('utf8').on('data', chunk => {
        output += chunk;
        const ready = /Ready on (https:\/\/127\.0\.0\.1:\d+)/.exec(output);
        if (ready) resolve(ready[1]);
      });
    }
    child.once('error', reject);
    child.once('exit', () => reject(new Error(`The service didn't start:\n${output}`)));
  });
  return { url, stop };
}
