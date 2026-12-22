import Fastify, { type FastifyInstance, type FastifyReply } from 'fastify';
import { Store, type ErrorCode } from './store.js';
import { promotion, targets, tenMinutes, type Action, type Target } from './match.js';
import { operatorServer } from './operator.js';
import { responses } from './schemas.js';
import { InvalidGoogleCredential, type GoogleVerifier } from './google.js';

const uuid = { type: 'string', pattern: '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$' };
const base = { actionId: uuid, gameId: uuid, expectedRevision: { type: 'integer', minimum: 0 } };
const actionSchema = {
  oneOf: [
    { type: 'object', additionalProperties: false, required: ['actionId', 'gameId', 'expectedRevision', 'kind', 'from', 'to'], properties: { ...base, kind: { const: 'move' }, from: { type: 'string', pattern: '^[a-h][1-8]$' }, to: { type: 'string', pattern: '^[a-h][1-8]$' }, promotion: { type: 'string', enum: Object.keys(promotion) } } },
    { type: 'object', additionalProperties: false, required: ['actionId', 'gameId', 'expectedRevision', 'kind', 'decisionId', 'answer'], properties: { ...base, kind: { const: 'answerAutomatic' }, decisionId: uuid, answer: { type: 'string', enum: ['continue', 'stop'] } } },
    ...['acceptDraw', 'declineDraw'].map(kind => ({ type: 'object', additionalProperties: false, required: ['actionId', 'gameId', 'expectedRevision', 'kind', 'offerId'], properties: { ...base, kind: { const: kind }, offerId: uuid } })),
    ...['offerDouble', 'take', 'decline', 'resign', 'nextGame', 'leaveMatch', 'offerDraw'].map(kind => ({ type: 'object', additionalProperties: false, required: ['actionId', 'gameId', 'expectedRevision', 'kind'], properties: { ...base, kind: { const: kind } } })),
  ],
};
const sessionBody = { type: 'object', additionalProperties: false, required: ['idToken', 'nonce'], properties: { idToken: { type: 'string', minLength: 1 }, nonce: { type: 'string', minLength: 1 } } };
const nameBody = { type: 'object', additionalProperties: false, required: ['name'], properties: { name: { type: 'string' } } };
const joinBody = { type: 'object', additionalProperties: false, required: ['joinId', 'target'], properties: { joinId: base.actionId, target: { type: 'integer', enum: [...targets] } } };
const cancelBody = { type: 'object', additionalProperties: false, required: ['cancelId'], properties: { cancelId: base.actionId } };

const statuses: Record<ErrorCode, number> = { invalidCredential: 401, actionIdReused: 409, joinIdReused: 409, activeGame: 409, staleRevision: 409, gameRemoved: 410, gameExpired: 410, gameCancelled: 410, actionNotAllowed: 422, nameTaken: 409, invalidName: 422, tryLater: 429 };
const unconfiguredGoogleVerifier: GoogleVerifier = { async verify() { throw new InvalidGoogleCredential(); } };
const send = (reply: FastifyReply, outcome: object) => reply.code('error' in outcome ? statuses[outcome.error as ErrorCode] : 200).send(outcome);
const bearer = (authorization: string | undefined) => /^Bearer ([A-Za-z0-9_-]+)$/.exec(authorization ?? '')?.[1] ?? '';

export function createServer(path = ':memory:', now: () => number = Date.now, tls?: { key: Buffer; cert: Buffer }, google?: GoogleVerifier, clockMs = tenMinutes) {
  const store = new Store(path, now, clockMs);
  const verifier = google ?? unconfiguredGoogleVerifier;
  const options = { logger: false, ajv: { customOptions: { removeAdditional: false, coerceTypes: false } } };
  const app: FastifyInstance = tls ? Fastify({ ...options, https: tls }) as unknown as FastifyInstance : Fastify(options);
  app.setErrorHandler((error, _request, reply) => { const clientError = typeof error === 'object' && error !== null && (('validation' in error && !!error.validation) || ('statusCode' in error && typeof error.statusCode === 'number' && error.statusCode >= 400 && error.statusCode < 500)); reply.code(clientError ? 400 : 500).send({ error: clientError ? 'invalidRequest' : 'internalError' }); });
  app.addHook('onSend', async (_request, reply, payload) => { reply.header('Cache-Control', 'no-store'); return payload; });
  let operator: ReturnType<typeof operatorServer> | undefined;
  app.addHook('onClose', async () => {
    await operator?.close();
    store.close();
  });
  app.post<{ Body: { idToken: string; nonce: string } }>('/v1/sessions', { schema: { body: sessionBody, response: responses('Session', [200, 400, 401]) } }, async (request, reply) => {
    const { idToken, nonce } = request.body;
    const replay = store.replayExchange(nonce, idToken);
    if (replay) return 'error' in replay ? send(reply, replay) : reply.code(200).send(replay.response);
    let claims;
    try { claims = await verifier.verify(idToken, now()); }
    catch (error) {
      if (error instanceof InvalidGoogleCredential) return send(reply, { error: 'invalidCredential' satisfies ErrorCode });
      throw error;
    }
    if (claims.nonce !== nonce) return send(reply, { error: 'invalidCredential' satisfies ErrorCode });
    return send(reply, store.session(claims, idToken, nonce));
  });
  app.delete('/v1/session', { schema: { response: { 204: { type: 'null' } } } }, async (request, reply) => {
    store.signOut(bearer(request.headers.authorization));
    return reply.code(204).send();
  });
  app.get('/v1/me/game', { schema: { response: responses('GameLookup', [200, 400, 401, 410, 422]) } }, async (request, reply) =>
    send(reply, store.lookup(bearer(request.headers.authorization))));
  app.post<{ Body: Action }>('/v1/me/game/actions', { schema: { body: actionSchema, response: responses('AcceptedAction', [200, 400, 401, 409, 410, 422]) } }, async (request, reply) =>
    send(reply, store.act(bearer(request.headers.authorization), request.body)));
  app.post<{ Body: { joinId: string; target: Target } }>('/v1/me/joins', { schema: { body: joinBody, response: responses('SeatGame', [200, 400, 401, 409, 410, 422]) } }, async (request, reply) =>
    send(reply, store.join(bearer(request.headers.authorization), request.body.joinId, request.body.target)));
  app.post<{ Body: { cancelId: string } }>('/v1/me/cancel-waiting', { schema: { body: cancelBody, response: responses('Cancellation', [200, 400, 401, 410, 422]) } }, async (request, reply) =>
    send(reply, store.cancelWaiting(bearer(request.headers.authorization), request.body.cancelId)));
  app.put<{ Body: { name: string } }>('/v1/me/name', { schema: { body: nameBody, response: responses('NameResult', [200, 400, 401, 409, 422]) } }, async (request, reply) =>
    send(reply, store.saveName(bearer(request.headers.authorization), request.body.name)));
  async function listenForOperator(port: number, password: string) {
    if (!tls || operator) throw new Error('Operator listener requires HTTPS and can only start once');
    operator = operatorServer(store, tls, password);
    return operator.listen({ host: '127.0.0.1', port });
  }
  return Object.assign(app, { listenForOperator });
}
