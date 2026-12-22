import Fastify, { type FastifyInstance, type FastifyReply } from 'fastify';
import { Chess, type Square } from 'chess.js';
import { randomUUID } from 'node:crypto';
import { Store, freshGame, matchColor, opposite, pieces, targets, type GameResult, type Answer, type AutomaticOutcome, type Color, type ErrorCode, type State, type Target } from './store.js';
import { operatorServer } from './operator.js';
import { responses } from './schemas.js';
import { spendMilestone } from './milestones.js';
import { InvalidGoogleCredential, type GoogleVerifier } from './google.js';

type Action = { actionId: string; gameId: string; expectedRevision: number; kind: string; from?: string; to?: string; promotion?: string; decisionId?: string; answer?: string; offerId?: string };
const promotion: Record<string, string> = { queen: 'q', rook: 'r', bishop: 'b', knight: 'n' };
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

function insufficientMaterial(chess: Chess): boolean {
  const material = chess.board().flatMap((row, y) => row.flatMap((piece, x) => piece && piece.type !== 'k' ? [{ type: piece.type, color: (x + y) % 2 }] : []));
  return material.length === 0 || (material.length === 1 && ['b', 'n'].includes(material[0].type)) || (material.length > 0 && material.every(p => p.type === 'b' && p.color === material[0].color));
}
const canonical = (a: Action) => JSON.stringify({ actionId: a.actionId, gameId: a.gameId, expectedRevision: a.expectedRevision, kind: a.kind, ...(a.kind === 'move' ? { from: a.from, to: a.to, ...(a.promotion ? { promotion: a.promotion } : {}) } : {}), ...(a.kind === 'answerAutomatic' ? { decisionId: a.decisionId, answer: a.answer } : {}), ...(a.offerId ? { offerId: a.offerId } : {}) });
// The offerer's opponent declines by answering, moving or doubling.
function declineOffer(g: State): void {
  g.drawDeclined[g.pendingDraw!.offerer] = true;
  g.pendingDraw = null;
}
// An ending or an automatic decision closes the offer and is shown on its own, without a draw message.
function clearDraw(g: State): void {
  g.pendingDraw = null;
  g.drawDeclined = { white: false, black: false };
}
function finishGame(g: State, winner: Color | null, reason: GameResult['reason']): void {
  const awardHalfPoints = winner === null ? { white: g.stake, black: g.stake } : {
    white: winner === 'white' ? g.stake * 2 : 0,
    black: winner === 'black' ? g.stake * 2 : 0,
  };
  g.result = { winner, reason, awardHalfPoints };
  clearDraw(g);
  const score = g.match.scoreHalfPoints;
  score[matchColor(g, 'white')] += awardHalfPoints.white;
  score[matchColor(g, 'black')] += awardHalfPoints.black;
  if (Math.max(score.white, score.black) >= g.match.target * 2) {
    g.state = 'matchOver';
    g.match.result = { winner: score.white === score.black ? null : score.white > score.black ? 'white' : 'black', reason: 'targetReached' };
  } else {
    g.state = 'betweenGames';
    g.match.ready = { white: false, black: false };
  }
}
// Both slots filled: commit both choices with twice the stake, the sole continuing seat's old stake, or the both-stop draw.
function resolveAutomatic(g: State, answers: Record<Color, Answer>): void {
  const decision = g.pendingAutomatic!, [white, black] = [answers.white, answers.black];
  const outcome: AutomaticOutcome['outcome'] = white === 'continue' ? (black === 'continue' ? 'bothContinued' : 'whiteContinued') : (black === 'continue' ? 'blackContinued' : 'bothStopped');
  g.pendingAutomatic = null;
  g.automaticOutcome = { decisionId: decision.decisionId, currentStake: decision.currentStake, proposedStake: decision.proposedStake, choices: { white, black }, outcome };
  if (outcome === 'bothContinued') { g.state = 'playing'; g.stake = decision.proposedStake; return; }
  if (outcome === 'bothStopped') finishGame(g, null, 'bothStopped');
  else finishGame(g, outcome === 'whiteContinued' ? 'white' : 'black', 'opponentStopped');
}
// Applies a legal move to the position, captures and endings, and spends at most one automatic milestone.
function commitMove(g: State, chess: Chess, seat: Color, from: string | undefined, to: string | undefined, choice: string | undefined): ErrorCode | undefined {
  const selected = chess.moves({ verbose: true }).find(m => m.from === from && m.to === to && (m.promotion ?? null) === (choice ? promotion[choice] : null));
  if (!selected) return 'actionNotAllowed';
  const moved = chess.move({ from: from as Square, to: to as Square, ...(choice ? { promotion: promotion[choice] } : {}) });
  if (moved.captured) g.captures[seat].push(pieces[moved.captured]);
  g.fen = chess.fen();
  g.drawOfferUsed = false;
  g.drawDeclined[seat] = false;
  if (g.pendingDraw?.responder === seat) declineOffer(g);
  if (chess.isCheckmate()) finishGame(g, seat, 'checkmate');
  else if (chess.isStalemate()) finishGame(g, null, 'stalemate');
  else if (insufficientMaterial(chess)) finishGame(g, null, 'insufficientMaterial');
  else if (g.stake < 64 && spendMilestone(g.milestones, chess)) { clearDraw(g); g.state = 'awaitingAutomatic'; g.automaticOutcome = null; g.pendingAutomatic = { decisionId: randomUUID(), currentStake: g.stake, proposedStake: g.stake * 2, answers: { white: null, black: null } }; }
  return undefined;
}
const statuses: Record<ErrorCode, number> = { invalidCredential: 401, actionIdReused: 409, joinIdReused: 409, activeGame: 409, staleRevision: 409, gameRemoved: 410, gameExpired: 410, gameCancelled: 410, actionNotAllowed: 422, nameTaken: 409, invalidName: 422, tryLater: 429 };
const unconfiguredGoogleVerifier: GoogleVerifier = { async verify() { throw new InvalidGoogleCredential(); } };
const send = (reply: FastifyReply, outcome: object) => reply.code('error' in outcome ? statuses[outcome.error as ErrorCode] : 200).send(outcome);
const bearer = (authorization: string | undefined) => /^Bearer ([A-Za-z0-9_-]+)$/.exec(authorization ?? '')?.[1] ?? '';

function play(g: State, seat: Color, a: Action): ErrorCode | undefined {
  if (g.id !== a.gameId) return 'staleRevision';
  // An answer is bound to its own decision: a live decision accepts a stale revision, and any other decision id is rejected.
  if (a.kind === 'answerAutomatic') {
    if (g.state !== 'awaitingAutomatic' || g.pendingAutomatic?.decisionId !== a.decisionId) return 'staleRevision';
  } else if (a.kind === 'acceptDraw' || a.kind === 'declineDraw') {
    // A draw answer is bound to its own offer in the same way.
    const offer = g.pendingDraw;
    if (!offer || offer.offerId !== a.offerId) return 'staleRevision';
    if (offer.responder !== seat) return 'actionNotAllowed';
    if (a.kind === 'acceptDraw') finishGame(g, null, 'agreedDraw');
    else { declineOffer(g); g.drawDeclinedAt = g.revision + 1; }
    return;
  } else if (a.kind === 'resign') {
    // A resignation belongs to its game, not to a revision or a turn.
    if (g.state !== 'playing') return 'actionNotAllowed';
    finishGame(g, opposite(seat), 'resignation');
    return;
  } else if (a.kind === 'nextGame') {
    const ready = g.match.ready;
    if (g.state !== 'betweenGames' || !ready) return 'actionNotAllowed';
    const member = matchColor(g, seat);
    if (ready[member]) return 'actionNotAllowed';
    // Only the other Player's readiness can have advanced this completed board's revision.
    if (a.expectedRevision !== g.revision && !(ready[opposite(member)] && a.expectedRevision === g.revision - 1)) return 'staleRevision';
    if (ready[opposite(member)]) {
      g.match.swapped = !g.match.swapped;
      g.match.ready = null;
      Object.assign(g, freshGame(), { state: 'playing' });
    } else ready[member] = true;
    return;
  } else if (g.revision !== a.expectedRevision) {
    const onlyDeclinedSince = g.revision === g.drawDeclinedAt && a.expectedRevision === g.revision - 1;
    if (a.kind !== 'move' || !onlyDeclinedSince) return 'staleRevision';
  }
  if (a.kind === 'leaveMatch') {
    if (g.state === 'waiting' || g.state === 'matchOver') return 'actionNotAllowed';
    g.state = 'matchOver';
    g.match.result = { winner: matchColor(g, opposite(seat)), reason: 'concession' };
    g.match.ready = null;
    g.pendingDouble = null;
    g.pendingAutomatic = null;
    clearDraw(g);
    return;
  }
  if (!g.fen) return 'actionNotAllowed';
  const chess = new Chess(g.fen), turn = chess.turn() === 'w' ? 'white' : 'black';
  const other = opposite(seat);
  if (g.state === 'awaitingDouble' && (a.kind === 'take' || a.kind === 'decline') && g.pendingDouble?.responder === seat) {
    const offerer = g.pendingDouble.offerer; g.pendingDouble = null;
    if (a.kind === 'take') { g.stake *= 2; g.nextDoubler = seat; g.state = 'playing'; }
    else finishGame(g, offerer, 'doubleDeclined');
  } else if (g.state === 'playing' && seat === turn && a.kind === 'offerDouble' && g.stake < 64 && (!g.nextDoubler || g.nextDoubler === seat) && g.pendingDraw?.offerer !== seat) {
    if (g.pendingDraw) declineOffer(g);
    g.state = 'awaitingDouble'; g.pendingDouble = { offerer: seat, responder: other };
  } else if (g.state === 'playing' && seat === turn && a.kind === 'offerDraw' && !g.pendingDraw && !g.drawOfferUsed) {
    g.drawOfferUsed = true; g.drawDeclined = { white: false, black: false }; g.pendingDraw = { offerId: randomUUID(), offerer: seat, responder: other };
  } else if (g.state === 'awaitingAutomatic' && a.kind === 'answerAutomatic') {
    const decision = g.pendingAutomatic!;
    if (decision.answers[seat]) return 'actionNotAllowed';
    decision.answers[seat] = a.answer as Answer;
    if (decision.answers.white && decision.answers.black) resolveAutomatic(g, decision.answers as Record<Color, Answer>);
  } else if (g.state === 'playing' && seat === turn && a.kind === 'move') {
    return commitMove(g, chess, seat, a.from, a.to, a.promotion);
  } else return 'actionNotAllowed';
}

export function createServer(path = ':memory:', now: () => number = Date.now, tls?: { key: Buffer; cert: Buffer }, google?: GoogleVerifier) {
  const store = new Store(path, now);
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
    send(reply, store.act(bearer(request.headers.authorization), request.body.actionId, canonical(request.body), (game, seat) => play(game, seat, request.body))));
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
