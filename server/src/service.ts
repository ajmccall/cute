import { Validator, type Schema } from '@cfworker/json-schema';
import { InvalidGoogleCredential, type GoogleClaims, type GoogleVerifier } from './google.js';
import { promotion, targets, tenMinutes, type Action, type Target } from './match.js';
import { createOperator } from './operator.js';
import { Store, type ErrorCode } from './store.js';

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
// Checks a body without generating code, which Workers refuse.
const body = <T>(schema: object) => {
  const validator = new Validator(schema as Schema, '2020-12');
  return async (request: Request): Promise<T> => {
    if (!/^application\/json\s*(;|$)/i.test(request.headers.get('Content-Type') ?? '')) throw new InvalidRequest();
    const text = await request.text();
    let value: unknown;
    try { value = JSON.parse(text); } catch { throw new InvalidRequest(); }
    if (!validator.validate(value).valid) throw new InvalidRequest();
    return value as T;
  };
};
const sessionBody = body<{ idToken: string; nonce: string }>({ type: 'object', additionalProperties: false, required: ['idToken', 'nonce'], properties: { idToken: { type: 'string', minLength: 1 }, nonce: { type: 'string', minLength: 1 } } });
const nameBody = body<{ name: string }>({ type: 'object', additionalProperties: false, required: ['name'], properties: { name: { type: 'string' } } });
const joinBody = body<{ joinId: string; target: Target }>({ type: 'object', additionalProperties: false, required: ['joinId', 'target'], properties: { joinId: uuid, target: { type: 'integer', enum: [...targets] } } });
const cancelBody = body<{ cancelId: string }>({ type: 'object', additionalProperties: false, required: ['cancelId'], properties: { cancelId: uuid } });
const actionBody = body<Action>(actionSchema);
class InvalidRequest extends Error {}

const statuses: Record<ErrorCode, number> = { invalidCredential: 401, actionIdReused: 409, joinIdReused: 409, activeGame: 409, staleRevision: 409, gameRemoved: 410, gameExpired: 410, gameCancelled: 410, actionNotAllowed: 422, nameTaken: 409, invalidName: 422, tryLater: 429 };
const json = (status: number, reply: object) => Response.json(reply, { status, headers: { 'Cache-Control': 'no-store', 'Content-Type': 'application/json; charset=utf-8' } });
const empty = (status: number) => new Response(null, { status, headers: { 'Cache-Control': 'no-store' } });
const send = (outcome: object) => json('error' in outcome ? statuses[outcome.error as ErrorCode] : 200, outcome);
const bearer = (request: Request) => /^Bearer ([A-Za-z0-9_-]+)$/.exec(request.headers.get('Authorization') ?? '')?.[1] ?? '';

export type Service = (request: Request) => Promise<Response>;
export type ServiceOptions = {
  storage: DurableObjectStorage;
  google: GoogleVerifier;
  dashboard: Fetcher;
  adminPassword?: string;
  now?: () => number;
  clockMs?: number;
};

// The whole service: every request in, its reply out, with all its data in one Durable Object's storage.
export function createService({ storage, google, dashboard, adminPassword, now = Date.now, clockMs = tenMinutes }: ServiceOptions): Service {
  const store = new Store(storage, now, clockMs), operator = createOperator(store, dashboard, adminPassword);

  async function signIn(request: Request): Promise<object> {
    const { idToken, nonce } = await sessionBody(request);
    const replay = store.replayExchange(nonce, idToken);
    if (replay) return 'error' in replay ? replay : replay.response;
    let claims: GoogleClaims;
    try { claims = await google.verify(idToken, now()); }
    catch (error) {
      if (error instanceof InvalidGoogleCredential) return { error: 'invalidCredential' satisfies ErrorCode };
      throw error;
    }
    if (claims.nonce !== nonce) return { error: 'invalidCredential' satisfies ErrorCode };
    return store.session(claims, idToken, nonce);
  }

  async function answer(request: Request): Promise<Response> {
    const { pathname } = new URL(request.url), token = bearer(request);
    if (/^\/admin(\/|$)/.test(pathname)) return operator(request, pathname);
    switch (`${request.method} ${pathname}`) {
      case 'POST /v1/sessions': return send(await signIn(request));
      case 'DELETE /v1/session': store.signOut(token); return empty(204);
      case 'GET /v1/me/game': return send(store.lookup(token));
      case 'POST /v1/me/game/actions': return send(store.act(token, await actionBody(request)));
      case 'POST /v1/me/joins': { const { joinId, target } = await joinBody(request); return send(store.join(token, joinId, target)); }
      case 'POST /v1/me/cancel-waiting': return send(store.cancelWaiting(token, (await cancelBody(request)).cancelId));
      case 'PUT /v1/me/name': return send(store.saveName(token, (await nameBody(request)).name));
      default: return empty(404);
    }
  }

  return async request => {
    try { return await answer(request); }
    catch (error) {
      if (error instanceof InvalidRequest) return json(400, { error: 'invalidRequest' });
      console.error(error);
      return json(500, { error: 'internalError' });
    }
  };
}
