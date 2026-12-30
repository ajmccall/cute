import { Chess, type Move as ChessMove, type Square } from 'chess.js';
import { randomInt, randomUUID } from 'node:crypto';
import { freshMilestones, spendMilestone, type Milestones } from './milestones.js';

// The Online match's rules: its current Game, score, readiness for the next Game and result. No HTTP, SQL or tokens.
// A member is a Player's colour in the match's first Game, which never changes. Their Seat swaps each Game, and only
// this module converts between the two.

export type Color = 'white' | 'black';
export const targets = [15, 7, 3, 1] as const;
export type Target = typeof targets[number];
type GameResult = { winner: Color | null; reason: 'checkmate' | 'stalemate' | 'insufficientMaterial' | 'resignation' | 'doubleDeclined' | 'opponentStopped' | 'bothStopped' | 'agreedDraw' | 'outOfTime'; awardHalfPoints: Record<Color, number> };
type MatchResult = { winner: Color | null; reason: 'targetReached' | 'concession' };
type Answer = 'continue' | 'stop';
// Both answer slots are stored together; only the requesting seat's slot is ever serialized before resolution.
type PendingAutomatic = { decisionId: string; currentStake: number; proposedStake: number; answers: Record<Color, Answer | null> };
type AutomaticOutcome = { decisionId: string; currentStake: number; proposedStake: number; choices: Record<Color, Answer>; outcome: 'bothContinued' | 'whiteContinued' | 'blackContinued' | 'bothStopped' };
// A move as Players see it, legal now or already played. Castling is the king's move.
type Move = { from: string; to: string; promotion?: string };
// The stored record. Callers save it whole and read it through view and summary. The exception is the operator's SQL in
// the store, which reads state and match.result.winner by name.
export type Match = {
  // The current Game's ID. The Match's own is match.id.
  id: string;
  revision: number;
  state: 'waiting' | 'playing' | 'awaitingDouble' | 'awaitingAutomatic' | 'betweenGames' | 'matchOver';
  fen: string | null;
  captures: Record<Color, string[]>;
  // The current Game's confirmed moves, for Players to look back through. The position is never derived from them.
  moveHistory: Move[];
  stake: number;
  nextDoubler: Color | null;
  pendingDouble: { offerer: Color; responder: Color } | null;
  // Play goes on while a draw offer is open. An answer names offerId, not a revision.
  pendingDraw: { offerId: string; offerer: Color; responder: Color } | null;
  drawOfferUsed: boolean;
  // Whose own draw offer was declined, until that seat next moves or either seat makes a new offer. Never both.
  drawDeclined: Record<Color, boolean>;
  // The revision a declineDraw answer committed: a move sent just before it is not out of date.
  drawDeclinedAt: number | null;
  result: GameResult | null;
  pendingAutomatic: PendingAutomatic | null;
  automaticOutcome: AutomaticOutcome | null;
  milestones: Milestones;
  // Each Seat's remaining time as it stood at `at`. Which Clock runs follows from the Game, so it isn't stored.
  clocks: { remainingMs: Record<Color, number>; at: number };
  match: {
    id: string;
    target: Target;
    swapped: boolean;
    names: Record<Color, string | null>;
    scoreHalfPoints: Record<Color, number>;
    ready: Record<Color, boolean> | null;
    result: MatchResult | null;
  };
};
export type Action = { actionId: string; gameId: string; expectedRevision: number; kind: string; from?: string; to?: string; promotion?: string; decisionId?: string; answer?: string; offerId?: string };
// The promotions an Action can name, each with chess.js's letter for it.
export const promotion: Record<string, string> = { queen: 'q', rook: 'r', bishop: 'b', knight: 'n' };
export type Refusal = 'staleRevision' | 'actionNotAllowed';
export const tenMinutes = 600_000;

// A Waiting match. The first Player's colour is random.
export function newMatch(target: Target, name: string, clockMs: number): { match: Match; member: Color } {
  const member: Color = randomInt(2) === 0 ? 'white' : 'black';
  const names: Record<Color, string | null> = { white: null, black: null };
  names[member] = name;
  const match: Match = {
    ...freshGame(clockMs), revision: 0, state: 'waiting',
    match: { id: randomUUID(), target, swapped: false, names, scoreHalfPoints: { white: 0, black: 0 }, ready: null, result: null },
  };
  return { match, member };
}

// The second Player takes the free place and the first Game starts. Returns their member.
export function pair(g: Match, name: string): Color {
  const member: Color = g.match.names.white === null ? 'white' : 'black';
  g.match.names[member] = name;
  g.state = 'playing';
  g.revision++;
  return member;
}

// Brings the match to the present, before anything reads or changes it: takes the time since `at` off the running Clock
// and, if none is left, ends the Game on time. True only when it did, and then the match must be saved.
export function tick(g: Match, now: number): boolean {
  const running = runningSeat(g), { remainingMs, at } = g.clocks;
  g.clocks.at = now;
  if (!running) return false;
  remainingMs[running] = Math.max(0, remainingMs[running] - (now - at));
  if (remainingMs[running] > 0) return false;
  finishGame(g, opposite(running), 'outOfTime');
  g.revision++;
  return true;
}

// A refused action leaves the match as it was; an accepted one advances the revision by exactly one.
export function play(g: Match, member: Color, a: Action, clockMs: number): Refusal | undefined {
  const refusal = apply(g, convert(g, member), a, clockMs);
  if (!refusal) g.revision++;
  return refusal;
}

// The match as one Player may see it.
export const view = (g: Match, member: Color) => snapshot(g, convert(g, member));

// The match as the operator's list of Open matches shows it.
export function summary(g: Match) {
  const seat = (color: Color) => {
    const member = convert(g, color), name = g.match.names[member];
    return name === null ? null : { name, points: g.match.scoreHalfPoints[member] / 2 };
  };
  return {
    matchId: g.match.id, gameId: g.id, white: seat('white'), black: seat('black'), stake: g.stake,
    status: g.state !== 'playing' ? g.state : new Chess(g.fen!).turn() === 'w' ? 'whiteToMove' : 'blackToMove',
  };
}

const opposite = (color: Color): Color => color === 'white' ? 'black' : 'white';
// A member's Seat in the current Game, or the member in a Seat: the swap is its own inverse.
const convert = (g: Match, color: Color): Color => g.match.swapped ? opposite(color) : color;
const pieces: Record<string, string> = { p: 'pawn', n: 'knight', b: 'bishop', r: 'rook', q: 'queen' };
const wireMove = (m: ChessMove): Move => ({ from: m.from, to: m.to, ...(m.promotion ? { promotion: pieces[m.promotion] } : {}) });
function freshGame(clockMs: number) {
  return {
    id: randomUUID(), fen: new Chess().fen(), captures: { white: [], black: [] }, moveHistory: [], stake: 1,
    nextDoubler: null, pendingDouble: null, pendingDraw: null, drawOfferUsed: false, drawDeclined: { white: false, black: false }, drawDeclinedAt: null,
    result: null, pendingAutomatic: null, automaticOutcome: null, milestones: freshMilestones(),
    clocks: { remainingMs: { white: clockMs, black: clockMs }, at: 0 },
  };
}
// The Seat on move, while play is on and once both Seats have moved: the position's move number passes 1 with Black's first move.
function runningSeat(g: Match): Color | null {
  if (g.state !== 'playing' || !g.fen) return null;
  const [, turn, , , , moveNumber] = g.fen.split(' ');
  return moveNumber === '1' ? null : turn === 'w' ? 'white' : 'black';
}

function insufficientMaterial(chess: Chess): boolean {
  const material = chess.board().flatMap((row, y) => row.flatMap((piece, x) => piece && piece.type !== 'k' ? [{ type: piece.type, color: (x + y) % 2 }] : []));
  return material.length === 0 || (material.length === 1 && ['b', 'n'].includes(material[0].type)) || (material.length > 0 && material.every(p => p.type === 'b' && p.color === material[0].color));
}
// The offerer's opponent declines by answering, moving or doubling.
function declineOffer(g: Match): void {
  g.drawDeclined[g.pendingDraw!.offerer] = true;
  g.pendingDraw = null;
}
// An ending or an automatic decision closes the offer and is shown on its own, without a draw message.
function clearDraw(g: Match): void {
  g.pendingDraw = null;
  g.drawDeclined = { white: false, black: false };
}
function finishGame(g: Match, winner: Color | null, reason: GameResult['reason']): void {
  const awardHalfPoints = winner === null ? { white: g.stake, black: g.stake } : {
    white: winner === 'white' ? g.stake * 2 : 0,
    black: winner === 'black' ? g.stake * 2 : 0,
  };
  g.result = { winner, reason, awardHalfPoints };
  clearDraw(g);
  const score = g.match.scoreHalfPoints;
  score[convert(g, 'white')] += awardHalfPoints.white;
  score[convert(g, 'black')] += awardHalfPoints.black;
  if (Math.max(score.white, score.black) >= g.match.target * 2) {
    g.state = 'matchOver';
    g.match.result = { winner: score.white === score.black ? null : score.white > score.black ? 'white' : 'black', reason: 'targetReached' };
  } else {
    g.state = 'betweenGames';
    g.match.ready = { white: false, black: false };
  }
}
// Both slots filled: commit both choices with twice the stake, the sole continuing seat's old stake, or the both-stop draw.
function resolveAutomatic(g: Match, answers: Record<Color, Answer>): void {
  const decision = g.pendingAutomatic!, [white, black] = [answers.white, answers.black];
  const outcome: AutomaticOutcome['outcome'] = white === 'continue' ? (black === 'continue' ? 'bothContinued' : 'whiteContinued') : (black === 'continue' ? 'blackContinued' : 'bothStopped');
  g.pendingAutomatic = null;
  g.automaticOutcome = { decisionId: decision.decisionId, currentStake: decision.currentStake, proposedStake: decision.proposedStake, choices: { white, black }, outcome };
  if (outcome === 'bothContinued') { g.state = 'playing'; g.stake = decision.proposedStake; return; }
  if (outcome === 'bothStopped') finishGame(g, null, 'bothStopped');
  else finishGame(g, outcome === 'whiteContinued' ? 'white' : 'black', 'opponentStopped');
}
// Applies a legal move to the position, captures and endings, and spends at most one automatic milestone.
function commitMove(g: Match, chess: Chess, seat: Color, from: string | undefined, to: string | undefined, choice: string | undefined): Refusal | undefined {
  const selected = chess.moves({ verbose: true }).find(m => m.from === from && m.to === to && (m.promotion ?? null) === (choice ? promotion[choice] : null));
  if (!selected) return 'actionNotAllowed';
  const moved = chess.move({ from: from as Square, to: to as Square, ...(choice ? { promotion: promotion[choice] } : {}) });
  if (moved.captured) g.captures[seat].push(pieces[moved.captured]);
  g.moveHistory.push(wireMove(moved));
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
function apply(g: Match, seat: Color, a: Action, clockMs: number): Refusal | undefined {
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
    const member = convert(g, seat);
    if (ready[member]) return 'actionNotAllowed';
    // Only the other Player's readiness can have advanced this completed board's revision.
    if (a.expectedRevision !== g.revision && !(ready[opposite(member)] && a.expectedRevision === g.revision - 1)) return 'staleRevision';
    if (ready[opposite(member)]) {
      g.match.swapped = !g.match.swapped;
      g.match.ready = null;
      Object.assign(g, freshGame(clockMs), { state: 'playing' });
    } else ready[member] = true;
    return;
  } else if (g.revision !== a.expectedRevision) {
    const onlyDeclinedSince = a.kind === 'move' && g.revision === g.drawDeclinedAt && a.expectedRevision === g.revision - 1;
    // Leave match concedes whatever the Clocks show, so a loss on time doesn't make it out of date while the match goes on.
    const leavesAfterTime = a.kind === 'leaveMatch' && g.state === 'betweenGames' && g.result?.reason === 'outOfTime';
    if (!onlyDeclinedSince && !leavesAfterTime) return 'staleRevision';
  }
  if (a.kind === 'leaveMatch') {
    if (g.state === 'waiting' || g.state === 'matchOver') return 'actionNotAllowed';
    g.state = 'matchOver';
    g.match.result = { winner: convert(g, opposite(seat)), reason: 'concession' };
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
// The seat's own answer only: a view never shows the opponent's slot or anything that reveals it.
const seatDecision = (pending: PendingAutomatic | null, seat: Color) => pending ? { decisionId: pending.decisionId, currentStake: pending.currentStake, proposedStake: pending.proposedStake, yourAnswer: pending.answers[seat] } : null;
function snapshot(g: Match, seat: Color) {
  const chess = g.fen ? new Chess(g.fen) : null;
  const ownTurn = chess?.turn() === (seat === 'white' ? 'w' : 'b');
  const legalMoves = chess && g.state === 'playing' && ownTurn
    ? chess.moves({ verbose: true }).map(wireMove) : [];
  const bySeat = <T>(values: Record<Color, T>): Record<Color, T> => ({ white: values[convert(g, 'white')], black: values[convert(g, 'black')] });
  const { id, target, scoreHalfPoints, ready, result } = g.match;
  return {
    id: g.id, revision: g.revision, seat, state: g.state, fen: g.fen, inCheck: chess ? chess.isCheck() : null,
    captures: g.captures, moveHistory: g.moveHistory, stake: g.stake, nextDoubler: g.nextDoubler, pendingDouble: g.pendingDouble, result: g.result,
    legalMoves, pendingDraw: g.pendingDraw, offerDrawAvailable: g.state === 'playing' && !g.pendingDraw && !g.drawOfferUsed && !!ownTurn, drawDeclined: g.drawDeclined[seat],
    pendingAutomatic: seatDecision(g.pendingAutomatic, seat), automaticOutcome: g.automaticOutcome,
    clocks: { remainingMs: g.clocks.remainingMs, running: runningSeat(g) }, names: bySeat(g.match.names),
    match: { id, target, scoreHalfPoints: bySeat(scoreHalfPoints), ready: ready && bySeat(ready), result: result && { ...result, winner: result.winner && convert(g, result.winner) } },
  };
}
