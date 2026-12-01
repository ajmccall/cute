import Fastify from 'fastify';

/** First vertical slice: reject reads until a seat can be authenticated. */
export function createServer() {
  const app = Fastify({ logger: false });
  app.addHook('onSend', async (_request, reply, payload) => {
    reply.header('Cache-Control', 'no-store');
    return payload;
  });
  app.get('/v1/games/:id', async (_request, reply) => {
    return reply.code(401).send({ error: 'invalidCredential' });
  });
  return app;
}
