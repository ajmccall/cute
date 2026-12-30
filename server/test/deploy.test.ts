import { afterEach, beforeEach, test } from 'vitest';
import assert from 'node:assert/strict';
import { spawn, spawnSync } from 'node:child_process';
import { once } from 'node:events';
import { chmodSync, cpSync, existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { createServer, type Server } from 'node:https';
import type { AddressInfo } from 'node:net';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { certificate } from '../test-support/https.js';

// `npm run deploy` as the operator runs it: a process, in a repository and a home folder of its own. npm, Wrangler and
// sleep are stand-ins that write down how they were called, and the public address is a server on this machine.
//
// Nothing here can deploy. The script runs the Wrangler of its own folder, which is the stand-in or nothing. One test gives
// the real one --dry-run. Even without it, the home folder holds no Cloudflare sign-in, and Wrangler's own setting for
// Cloudflare's address leads nowhere.
const host = 'play.example.test', clientId = '000000000000-example.apps.googleusercontent.com';
const service = fileURLToPath(new URL('..', import.meta.url));
const command: string = JSON.parse(readFileSync(join(service, 'package.json'), 'utf8')).scripts.deploy;

let dir: string, home: string, repository: string, server: string, env: Record<string, string>;
let address: Server, replies: { status: number; body: string }[], asked: { method?: string; url?: string; authorization?: string }[];

const git = (...args: string[]) => {
  const { status, stdout, stderr } = spawnSync('git', ['-c', 'user.name=Test', '-c', 'user.email=test@example.com', ...args], { cwd: repository, env, encoding: 'utf8' });
  assert.equal(status, 0, stderr);
  return stdout.trim();
};
const program = (path: string, body: string) => { writeFileSync(path, `#!/bin/sh\n${body}\n`); chmodSync(path, 0o755); };
const settings = (text: string) => writeFileSync(join(home, 'cute-playtest/deploy.env'), text);
const calls = () => existsSync(join(dir, 'calls')) ? readFileSync(join(dir, 'calls'), 'utf8').trim().split('\n') : [];
const uploaded = () => readFileSync(join(dir, 'upload'), 'utf8').split('\n').slice(0, -1);

async function deploy() {
  const child = spawn('/bin/sh', ['-c', command], { cwd: server, env, stdio: ['ignore', 'pipe', 'pipe'] });
  let output = '';
  for (const stream of [child.stdout, child.stderr]) stream.setEncoding('utf8').on('data', chunk => { output += chunk; });
  const [code] = await once(child, 'close');
  return { code, output };
}

beforeEach(async () => {
  dir = mkdtempSync(join(tmpdir(), 'cute-deploy-'));
  home = join(dir, 'home'); repository = join(dir, 'repository'); server = join(repository, 'server');
  const programs = join(dir, 'programs');
  for (const folder of [join(home, 'cute-playtest'), join(server, 'node_modules/.bin'), programs]) mkdirSync(folder, { recursive: true });
  env = { HOME: home, PATH: `${programs}:/usr/bin:/bin`, CLOUDFLARE_API_BASE_URL: 'http://127.0.0.1:1', WRANGLER_SEND_METRICS: 'false' };

  // Each stand-in fails when a file named after its call exists.
  const record = (name: string) => `echo "${name} $*" >> '${dir}/calls'\n[ ! -e "${dir}/fail ${name} $*" ]`;
  program(join(programs, 'npm'), record('npm'));
  program(join(programs, 'sleep'), record('sleep'));
  program(join(server, 'node_modules/.bin/wrangler'), `echo "wrangler $1" >> '${dir}/calls'\nprintf '%s\\n' "$@" > '${dir}/upload'\n[ ! -e '${dir}/fail wrangler' ]`);

  for (const file of ['deploy', '.gitignore']) if (existsSync(join(service, file))) cpSync(join(service, file), join(server, file));
  git('init', '--quiet', '--initial-branch', '12-a-feature');
  git('add', '.');
  git('commit', '--quiet', '--message', 'A release');
  settings(`SERVICE_HOST=${host}\nGOOGLE_CLIENT_ID=${clientId}\n`);

  // The last reply is repeated. curl reads the way here from the home folder, and checks the certificate as usual.
  replies = [{ status: 401, body: '{"error":"invalidCredential"}' }]; asked = [];
  const { cert, tls } = certificate(dir, `DNS:${host}`);
  address = createServer(tls, (request, response) => {
    asked.push({ method: request.method, url: request.url, authorization: request.headers.authorization });
    const { status, body } = replies.length > 1 ? replies.shift()! : replies[0];
    response.writeHead(status, { 'content-type': 'application/json' }).end(body);
  }).listen(0, '127.0.0.1');
  await once(address, 'listening');
  writeFileSync(join(home, '.curlrc'), `connect-to = "${host}:443:127.0.0.1:${(address.address() as AddressInfo).port}"\ncacert = "${cert}"\n`);
});

afterEach(() => {
  address?.close();
  rmSync(dir, { recursive: true, force: true });
});

test('tests and uploads the committed service, then finds it at the public address', async () => {
  const { code, output } = await deploy();
  assert.equal(code, 0, output);
  assert.deepEqual(calls(), ['npm ci', 'npm test', 'npm run typecheck', 'wrangler deploy', 'sleep 10']);
  assert.match(output, /is live/);
  assert.ok(!output.includes(host) && !output.includes(clientId), output);
});

test('uploads to the private address with the private client ID, labelled with the branch and commit', async () => {
  await deploy();
  const commit = git('rev-parse', '--short', 'HEAD');
  assert.deepEqual(uploaded(), ['deploy', '--domain', host, '--var', `GOOGLE_CLIENT_ID:${clientId}`, '--tag', commit, '--message', `12-a-feature at ${commit}`]);
  // An earlier commit, checked out by itself to deploy it again.
  git('checkout', '--quiet', '--detach');
  await deploy();
  assert.equal(uploaded().at(-1), `no branch at ${commit}`);
});

test('Wrangler accepts exactly what is uploaded', async () => {
  await deploy();
  const dryRun = spawnSync(process.execPath, ['node_modules/wrangler/bin/wrangler.js', ...uploaded(), '--dry-run'], { cwd: service, env, encoding: 'utf8' });
  assert.equal(dryRun.status, 0, dryRun.stdout + dryRun.stderr);
  assert.match(dryRun.stdout, /--dry-run: exiting now/);
});

test('stops before anything else when a private value is missing', async () => {
  for (const [text, missing] of [
    [null, 'SERVICE_HOST'], [`GOOGLE_CLIENT_ID=${clientId}\n`, 'SERVICE_HOST'],
    [`SERVICE_HOST=${host}\n`, 'GOOGLE_CLIENT_ID'], [`SERVICE_HOST=${host}\nGOOGLE_CLIENT_ID=\n`, 'GOOGLE_CLIENT_ID'],
    [`SERVICE_HOST=${host}\nGOOGLE_CLIENT_ID = ${clientId}\n`, 'GOOGLE_CLIENT_ID'],
  ] as const) {
    if (text === null) rmSync(join(home, 'cute-playtest/deploy.env')); else settings(text);
    const { code, output } = await deploy();
    assert.equal(code, 1, output);
    assert.match(output, new RegExp(`Stopped: ${missing} is missing from .*deploy\\.env`));
  }
  assert.deepEqual(calls(), []);
});

test('stops when the service has a change that is not committed, and only the service', async () => {
  writeFileSync(join(server, 'new.ts'), '');
  const added = await deploy();
  assert.equal(added.code, 1, added.output);
  assert.match(added.output, /Stopped: .*not committed:\n.*new\.ts/);
  rmSync(join(server, 'new.ts'));
  writeFileSync(join(server, 'deploy'), readFileSync(join(server, 'deploy'), 'utf8') + '\n');
  const changed = await deploy();
  assert.equal(changed.code, 1, changed.output);
  assert.match(changed.output, /Stopped: .*not committed:\n.*deploy/);
  assert.deepEqual(calls(), []);

  git('checkout', '--quiet', '--', '.');
  writeFileSync(join(repository, 'notes.md'), '');
  assert.equal((await deploy()).code, 0);
});

test('stops, and uploads nothing, when a step before the upload fails', async () => {
  for (const [step, said] of [['npm ci', /Stopped: the packages .*Nothing was uploaded/], ['npm test', /Stopped: a test failed.*Nothing was uploaded/], ['npm run typecheck', /Stopped: the typecheck failed.*Nothing was uploaded/]] as const) {
    writeFileSync(join(dir, `fail ${step}`), '');
    const { code, output } = await deploy();
    rmSync(join(dir, `fail ${step}`));
    assert.equal(code, 1, output);
    assert.match(output, said);
    assert.equal(calls().at(-1), step);
  }
});

test('says that the upload failed, and does not look for the release', async () => {
  writeFileSync(join(dir, 'fail wrangler'), '');
  const { code, output } = await deploy();
  assert.equal(code, 1, output);
  assert.match(output, /Stopped: the upload failed/);
  assert.equal(calls().at(-1), 'wrangler deploy');
  assert.deepEqual(asked, []);
});

test('waits for the public address to refuse a made-up Player token', async () => {
  const refused = replies[0];
  replies = [{ status: 530, body: 'error code: 1016' }, { status: 404, body: '' }, { status: 200, body: '{"game":null}' }, refused];
  const { code, output } = await deploy();
  assert.equal(code, 0, output);
  assert.deepEqual(asked.map(({ method, url }) => `${method} ${url}`), Array(4).fill('GET /v1/me/game'));
  for (const { authorization } of asked) assert.match(authorization ?? '', /^Bearer [A-Za-z0-9_-]{43}$/);
});

test('says that the release is live but does not answer, when only something else answers for a minute', async () => {
  for (const reply of [{ status: 403, body: '<title>Just a moment...</title>' }, { status: 401, body: '{"error":"somethingElse"}' }, { status: 200, body: '{"error":"invalidCredential"}' }]) {
    replies = [reply];
    rmSync(join(dir, 'calls'), { force: true });
    const { code, output } = await deploy();
    assert.equal(code, 1, output);
    assert.match(output, new RegExp(`Stopped: the new release is already live, but .*\\n.*${reply.status}`));
    assert.deepEqual(calls().slice(4), Array(6).fill('sleep 10'));
  }
});
