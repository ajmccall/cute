import { timingSafeEqual } from 'node:crypto';
import { readFileSync } from 'node:fs';
import Fastify from 'fastify';
import type { Store } from './store.js';

const errorSchema = (code: string) => ({
  type: 'object', additionalProperties: false, required: ['error'],
  properties: { error: { type: 'string', const: code } },
});
const errors = { 401: errorSchema('invalidCredential'), 500: errorSchema('internalError') };

export function operatorServer(store: Store, tls: { key: Buffer; cert: Buffer }, password: string) {
  if (!password.trim()) throw new Error('Missing CUTE_ADMIN_PASSWORD');
  const expected = Buffer.from(Buffer.from(`operator:${password}`).toString('base64'));
  const app = Fastify({ https: tls });
  app.addHook('onRequest', async (request, reply) => {
    reply.header('Cache-Control', 'no-store');
    reply.header('Content-Security-Policy', "default-src 'self'; frame-ancestors 'none'; base-uri 'none'");
    const supplied = Buffer.from(/^Basic +(.+)$/i.exec(request.headers.authorization ?? '')?.[1] ?? '');
    if (supplied.length !== expected.length || !timingSafeEqual(supplied, expected)) {
      return reply.code(401).header('WWW-Authenticate', 'Basic realm="Admin", charset="UTF-8"')
        .send({ error: 'invalidCredential' });
    }
  });
  app.setErrorHandler((_error, _request, reply) => reply.code(500).send({ error: 'internalError' }));
  for (const [file, type] of [['index.html', 'text/html'], ['dashboard.css', 'text/css'], ['dashboard.js', 'text/javascript']]) {
    const content = readFileSync(new URL(`../dashboard/${file}`, import.meta.url), 'utf8');
    app.get(file === 'index.html' ? '/' : `/${file}`, { schema: { response: errors } },
      async (_request, reply) => reply.type(type).send(content));
  }
  const contract = (file: string) => JSON.parse(readFileSync(new URL(`../contract/${file}`, import.meta.url), 'utf8'));
  app.get('/api/open-matches', { schema: { response: { 200: contract('open-matches.json'), ...errors } } },
    async () => ({ matches: store.openMatches() }));
  app.get('/api/players', { schema: { response: { 200: contract('players.json'), ...errors } } },
    async () => ({ players: store.players() }));
  return app;
}
