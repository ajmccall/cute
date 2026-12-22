import { DatabaseSync } from 'node:sqlite';
import { createHash, randomBytes, randomInt, randomUUID } from 'node:crypto';
import { openSync, closeSync } from 'node:fs';
import { Chess } from 'chess.js';
import { freshMilestones, type Milestones } from './milestones.js';
import { clocksAt, freshClocks, tenMinutes, type Clocks } from './clocks.js';
import type { GoogleClaims } from './google.js';
import { parseName, suggestedName } from './name.js';

export type Color = 'white' | 'black';
export const targets = [15, 7, 3, 1] as const;
export type Target = typeof targets[number];
export const opposite = (color: Color): Color => color === 'white' ? 'black' : 'white';
export type GameResult = { winner: Color | null; reason: 'checkmate' | 'stalemate' | 'insufficientMaterial' | 'resignation' | 'doubleDeclined' | 'opponentStopped' | 'bothStopped' | 'agreedDraw' | 'outOfTime'; awardHalfPoints: Record<Color, number> };
type MatchResult = { winner: Color | null; reason: 'targetReached' | 'concession' };
export type Answer = 'continue' | 'stop';
// Both answer slots are stored together; only the requesting seat's slot is ever serialized before resolution.
export type PendingAutomatic = { decisionId: string; currentStake: number; proposedStake: number; answers: Record<Color, Answer | null> };
export type AutomaticOutcome = { decisionId: string; currentStake: number; proposedStake: number; choices: Record<Color, Answer>; outcome: 'bothContinued' | 'whiteContinued' | 'blackContinued' | 'bothStopped' };
export type State = {
  id: string;
  revision: number;
  state: 'waiting' | 'playing' | 'awaitingDouble' | 'awaitingAutomatic' | 'betweenGames' | 'matchOver';
  fen: string | null;
  captures: Record<Color, string[]>;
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
  clocks: Clocks;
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
// Converts between a current game seat and the Player's first-game colour, which keys saved match data.
export const matchColor = (g: State, color: Color): Color => g.match.swapped ? opposite(color) : color;
export function freshGame(clockMs: number) {
  return {
    id: randomUUID(), fen: new Chess().fen(), captures: { white: [], black: [] }, stake: 1,
    nextDoubler: null, pendingDouble: null, pendingDraw: null, drawOfferUsed: false, drawDeclined: { white: false, black: false }, drawDeclinedAt: null,
    result: null, pendingAutomatic: null, automaticOutcome: null, milestones: freshMilestones(), clocks: freshClocks(clockMs),
  };
}
// An ending or an automatic decision closes the offer and is shown on its own, without a draw message.
export function clearDraw(g: State): void {
  g.pendingDraw = null;
  g.drawDeclined = { white: false, black: false };
}
export function finishGame(g: State, winner: Color | null, reason: GameResult['reason']): void {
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
export type PlayerRow = { id: string; subject: string; name: string | null; nameKey: string | null; suggestedName: string | null; tokenHash: string | null; currentMatch: string | null };
export type MatchRow = { id: string; firstWhitePlayer: string | null; firstBlackPlayer: string | null; data: string | null; removed: number };
export const secret = (bytes: number) => randomBytes(bytes).toString('base64url');
export function digest(value: string, bytes: number): string | null {
  if (!/^[A-Za-z0-9_-]+$/.test(value)) return null;
  const decoded = Buffer.from(value, 'base64url');
  if (decoded.length !== bytes || decoded.toString('base64url') !== value) return null;
  return createHash('sha256').update(decoded).digest('hex');
}
const sha256 = (value: string) => createHash('sha256').update(value).digest('hex');
export const pieces: Record<string, string> = { p: 'pawn', n: 'knight', b: 'bishop', r: 'rook', q: 'queen' };
export type ErrorCode =
  | 'invalidCredential'
  | 'actionIdReused'
  | 'joinIdReused'
  | 'activeGame'
  | 'staleRevision'
  | 'gameRemoved'
  | 'gameExpired'
  | 'gameCancelled'
  | 'actionNotAllowed'
  | 'tryLater'
  | 'nameTaken'
  | 'invalidName';
const failure = (error: ErrorCode) => ({ error });
const parse = (row: MatchRow) => JSON.parse(row.data!) as State;

// Every Open match, joined to its matchmaking row: not removed, not over, and either still within its waiting deadline or paired.
// Binds one parameter, the current time. Both operator reads use it so their rule cannot drift.
const openMatch = `matches JOIN matchmaking ON matches.id=matchmaking.matchId
  WHERE matches.removed=0 AND json_extract(matches.data, '$.state') <> 'matchOver'
    AND (matchmaking.deadline>? OR (matches.firstWhitePlayer IS NOT NULL AND matches.firstBlackPlayer IS NOT NULL))`;

export class Store {
  private readonly db: DatabaseSync;
  constructor(path: string, private readonly now: () => number = Date.now, private readonly clockMs = tenMinutes) {
    if (path !== ':memory:') { const fd = openSync(path, 'a', 0o600); closeSync(fd); }
    this.db = new DatabaseSync(path);
    this.db.exec('PRAGMA busy_timeout=5000;');
    const version = this.db.prepare('PRAGMA user_version').get() as { user_version: number };
    if (version.user_version !== 0 && version.user_version !== 8) { this.db.close(); throw new Error('Unsupported database version'); }
    this.db.exec('PRAGMA journal_mode=WAL;');
    if (version.user_version === 0) this.db.exec(`BEGIN IMMEDIATE;
      CREATE TABLE players (id TEXT PRIMARY KEY, subject TEXT NOT NULL UNIQUE, name TEXT, nameKey TEXT UNIQUE, suggestedName TEXT, tokenHash TEXT UNIQUE, currentMatch TEXT);
      CREATE TABLE matches (id TEXT PRIMARY KEY, firstWhitePlayer TEXT, firstBlackPlayer TEXT, data TEXT, removed INTEGER NOT NULL DEFAULT 0);
      CREATE TABLE matchmaking (matchId TEXT PRIMARY KEY, created INTEGER NOT NULL, deadline INTEGER NOT NULL, creator TEXT NOT NULL, target INTEGER NOT NULL, reason TEXT);
      CREATE TABLE joins (player TEXT NOT NULL, joinId TEXT NOT NULL, matchId TEXT NOT NULL, PRIMARY KEY(player, joinId));
      CREATE TABLE cancellations (player TEXT NOT NULL, cancelId TEXT NOT NULL, matchId TEXT NOT NULL, outcome TEXT NOT NULL, PRIMARY KEY(player, cancelId));
      CREATE TABLE receipts (player TEXT NOT NULL, actionId TEXT NOT NULL, matchId TEXT NOT NULL, payload TEXT NOT NULL, revision INTEGER NOT NULL, PRIMARY KEY(player, actionId));
      CREATE TABLE exchanges (nonce TEXT PRIMARY KEY, subject TEXT NOT NULL, idTokenHash TEXT NOT NULL, response TEXT NOT NULL);
      PRAGMA user_version=8; COMMIT;`);
  }
  // One time for the whole transaction: what it checks, commits and replies all agree.
  private transaction<T>(f: (now: number) => T): T {
    this.db.exec('BEGIN IMMEDIATE');
    try { const r = f(this.now()); this.db.exec('COMMIT'); return r; }
    catch (e) { this.db.exec('ROLLBACK'); throw e; }
  }
  private getMatch(id: string): MatchRow | undefined {
    return this.db.prepare('SELECT * FROM matches WHERE id = ?').get(id) as MatchRow | undefined;
  }
  // The match as it stands now: a running Clock that has reached zero ends the game before anything reads or changes it.
  private currentRow(id: string, now: number): MatchRow | undefined {
    const row = this.getMatch(id);
    if (!row || row.removed) return row;
    const g = parse(row), clocks = clocksAt(g, now);
    if (!clocks.running || clocks.remainingMs[clocks.running] > 0) return row;
    g.clocks = { remainingMs: clocks.remainingMs, at: now };
    finishGame(g, opposite(clocks.running), 'outOfTime');
    g.revision++;
    return this.saveGame(row, g);
  }
  private saveGame(row: MatchRow, g: State): MatchRow {
    const data = JSON.stringify(g);
    this.db.prepare('UPDATE matches SET data=? WHERE id=?').run(data, row.id);
    return { ...row, data };
  }
  private playerForToken(token: string): PlayerRow | undefined {
    const hash = token ? digest(token, 32) : null;
    if (!hash) return undefined;
    return this.db.prepare('SELECT * FROM players WHERE tokenHash = ?').get(hash) as PlayerRow | undefined;
  }
  private memberIn(row: MatchRow, playerId: string): Color | null {
    if (row.firstWhitePlayer === playerId) return 'white';
    if (row.firstBlackPlayer === playerId) return 'black';
    return null;
  }
  private setCurrentMatch(playerId: string, matchId: string) {
    this.db.prepare('UPDATE players SET currentMatch=? WHERE id=?').run(matchId, playerId);
  }
  private expire(now: number) {
    this.db.prepare(`UPDATE matchmaking SET reason='gameExpired' WHERE reason IS NULL AND deadline<=? AND matchId IN (SELECT id FROM matches WHERE removed=0 AND ((firstWhitePlayer IS NULL) <> (firstBlackPlayer IS NULL)))`).run(now);
    this.db.exec(`UPDATE matches SET removed=1, data=NULL WHERE id IN (SELECT matchId FROM matchmaking WHERE reason='gameExpired') AND removed=0`);
  }
  private removal(id: string): ErrorCode {
    const m = this.db.prepare('SELECT reason FROM matchmaking WHERE matchId=?').get(id) as { reason: string | null } | undefined;
    return (m?.reason ?? 'gameRemoved') as ErrorCode;
  }
  private matchView(row: MatchRow, player: PlayerRow, now: number) {
    const game = parse(row);
    return snapshot(game, matchColor(game, this.memberIn(row, player.id)!), now);
  }
  private viewFor(player: PlayerRow, now: number): object | null {
    const row = player.currentMatch && this.currentRow(player.currentMatch, now);
    return !row || row.removed || player.name === null ? null : this.matchView(row, player, now);
  }
  private exchanged(nonce: string, idToken: string, subject?: string): { response: object } | { error: ErrorCode } | null {
    const row = this.db.prepare('SELECT subject, idTokenHash, response FROM exchanges WHERE nonce=?').get(nonce) as
      { subject: string; idTokenHash: string; response: string } | undefined;
    if (!row) return null;
    if (row.idTokenHash !== sha256(idToken) || (subject !== undefined && row.subject !== subject)) return { error: 'invalidCredential' as const };
    return { response: JSON.parse(row.response) as object };
  }

  replayExchange(nonce: string, idToken: string): { response: object } | { error: ErrorCode } | null {
    return this.exchanged(nonce, idToken);
  }

  session(claims: GoogleClaims, idToken: string, nonce: string): object {
    return this.transaction(now => {
      const receipt = this.exchanged(nonce, idToken, claims.sub);
      if (receipt) return 'error' in receipt ? failure(receipt.error) : receipt.response;
      this.expire(now);
      let player = this.db.prepare('SELECT * FROM players WHERE subject=?').get(claims.sub) as PlayerRow | undefined;
      if (!player) {
        const id = randomUUID(), suggestion = suggestedName(claims);
        this.db.prepare('INSERT INTO players (id,subject,name,nameKey,suggestedName,tokenHash,currentMatch) VALUES (?,?,?,?,?,?,?)').run(id, claims.sub, null, null, suggestion, null, null);
        player = { id, subject: claims.sub, name: null, nameKey: null, suggestedName: suggestion, tokenHash: null, currentMatch: null };
      }
      const token = secret(32);
      this.db.prepare('UPDATE players SET tokenHash=? WHERE id=?').run(digest(token, 32)!, player.id);
      const response = {
        playerToken: token,
        player: { name: player.name },
        suggestedName: player.name === null ? player.suggestedName : null,
        game: this.viewFor(player, now),
      };
      this.db.prepare('INSERT INTO exchanges (nonce,subject,idTokenHash,response) VALUES (?,?,?,?)')
        .run(nonce, claims.sub, sha256(idToken), JSON.stringify(response));
      return response;
    });
  }

  signOut(token: string) {
    this.transaction(() => {
      const player = this.playerForToken(token);
      if (player) this.db.prepare('UPDATE players SET tokenHash=NULL WHERE id=? AND tokenHash=?').run(player.id, player.tokenHash!);
    });
  }

  saveName(token: string, rawName: string) {
    return this.transaction(now => {
      this.expire(now);
      const player = this.playerForToken(token);
      if (!player) return failure('invalidCredential');
      const parsed = parseName(rawName);
      if (!parsed) return failure('invalidName');
      const taken = this.db.prepare('SELECT id FROM players WHERE nameKey=? AND id<>?').get(parsed.key, player.id) as { id: string } | undefined;
      if (taken) return failure('nameTaken');
      this.db.prepare('UPDATE players SET name=?, nameKey=?, suggestedName=NULL WHERE id=?').run(parsed.name, parsed.key, player.id);
      return { player: { name: parsed.name }, game: this.viewFor({ ...player, name: parsed.name }, now) };
    });
  }

  lookup(token: string) {
    return this.transaction(now => {
      this.expire(now);
      const player = this.playerForToken(token);
      if (!player) return failure('invalidCredential');
      if (player.name === null) return failure('actionNotAllowed');
      const row = player.currentMatch && this.currentRow(player.currentMatch, now);
      if (!row) return { game: null };
      if (row.removed) return failure(this.removal(row.id));
      return { game: this.matchView(row, player, now) };
    });
  }

  join(token: string, joinId: string, target: Target) {
    return this.transaction(now => {
      this.expire(now);
      const player = this.playerForToken(token);
      if (!player) return failure('invalidCredential');
      if (player.name === null) return failure('actionNotAllowed');
      const receipt = this.db.prepare('SELECT matchId FROM joins WHERE player=? AND joinId=?').get(player.id, joinId) as
        { matchId: string } | undefined;
      if (receipt) {
        const row = this.currentRow(receipt.matchId, now)!;
        if (row.removed) return failure(this.removal(row.id));
        if (parse(row).match.target !== target) return failure('joinIdReused');
        const game = this.matchView(row, player, now);
        return { seat: game.seat, game };
      }
      const current = player.currentMatch && this.currentRow(player.currentMatch, now);
      if (current && !current.removed && parse(current).state !== 'matchOver') return failure('activeGame');
      const waiting = this.db.prepare(`SELECT matches.* FROM matches JOIN matchmaking ON matches.id=matchmaking.matchId
        WHERE matches.removed=0 AND matchmaking.deadline>? AND matchmaking.target=? AND ((matches.firstWhitePlayer IS NULL) <> (matches.firstBlackPlayer IS NULL))
        ORDER BY matchmaking.created, matches.rowid LIMIT 1`).get(now, target) as MatchRow | undefined;
      let seat: Color, game: State;
      if (waiting) {
        seat = waiting.firstWhitePlayer === null ? 'white' : 'black';
        game = parse(waiting); game.state = 'playing'; game.revision++; game.match.names[seat] = player.name;
        this.db.prepare(`UPDATE matches SET ${seat === 'white' ? 'firstWhitePlayer' : 'firstBlackPlayer'}=?, data=? WHERE id=?`)
          .run(player.id, JSON.stringify(game), waiting.id);
      } else {
        seat = randomInt(2) === 0 ? 'white' : 'black';
        const id = randomUUID();
        const names: Record<Color, string | null> = { white: null, black: null };
        names[seat] = player.name;
        game = {
          ...freshGame(this.clockMs), revision: 0, state: 'waiting',
          match: { id, target, swapped: false, names, scoreHalfPoints: { white: 0, black: 0 }, ready: null, result: null },
        };
        this.db.prepare('INSERT INTO matches (id,firstWhitePlayer,firstBlackPlayer,data,removed) VALUES (?,?,?,?,0)')
          .run(id, seat === 'white' ? player.id : null, seat === 'black' ? player.id : null, JSON.stringify(game));
        this.db.prepare('INSERT INTO matchmaking (matchId,created,deadline,creator,target) VALUES (?,?,?,?,?)')
          .run(id, now, now + 86400000, seat, target);
      }
      this.db.prepare('INSERT INTO joins (player,joinId,matchId) VALUES (?,?,?)').run(player.id, joinId, game.match.id);
      this.setCurrentMatch(player.id, game.match.id);
      return { seat, game: snapshot(game, seat, now) };
    });
  }

  cancelWaiting(token: string, cancelId: string) {
    return this.transaction(now => {
      this.expire(now);
      const player = this.playerForToken(token);
      if (!player) return failure('invalidCredential');
      if (player.name === null) return failure('actionNotAllowed');
      const receipt = this.db.prepare('SELECT matchId, outcome FROM cancellations WHERE player=? AND cancelId=?').get(player.id, cancelId) as
        { matchId: string; outcome: string } | undefined;
      if (receipt?.outcome === 'cancelled') return { outcome: 'cancelled' };
      if (receipt) {
        const row = this.currentRow(receipt.matchId, now)!;
        if (row.removed) return failure(this.removal(row.id));
        const game = this.matchView(row, player, now);
        return { outcome: 'matched', seat: game.seat, game };
      }
      const row = player.currentMatch && this.currentRow(player.currentMatch, now);
      if (!row) return failure('actionNotAllowed');
      if (row.removed) return failure(this.removal(row.id));
      const m = this.db.prepare('SELECT creator FROM matchmaking WHERE matchId=?').get(row.id) as { creator: Color } | undefined;
      if (!m || m.creator !== this.memberIn(row, player.id)) return failure('actionNotAllowed');
      const game = this.matchView(row, player, now);
      const outcome = game.state === 'waiting' ? 'cancelled' : 'matched';
      if (outcome === 'cancelled') {
        this.db.prepare("UPDATE matchmaking SET reason='gameCancelled' WHERE matchId=?").run(row.id);
        this.db.prepare('UPDATE matches SET removed=1, data=NULL WHERE id=?').run(row.id);
      }
      this.db.prepare('INSERT INTO cancellations (player,cancelId,matchId,outcome) VALUES (?,?,?,?)')
        .run(player.id, cancelId, row.id, outcome);
      return outcome === 'cancelled' ? { outcome } : { outcome, seat: game.seat, game };
    });
  }

  act(token: string, actionId: string, payload: string, apply: (game: State, seat: Color) => ErrorCode | undefined) {
    return this.transaction(now => {
      this.expire(now);
      const player = this.playerForToken(token);
      if (!player) return failure('invalidCredential');
      if (player.name === null) return failure('actionNotAllowed');
      const receipt = this.db.prepare('SELECT matchId, payload, revision FROM receipts WHERE player=? AND actionId=?').get(player.id, actionId) as
        { matchId: string; payload: string; revision: number } | undefined;
      if (receipt) {
        const row = this.currentRow(receipt.matchId, now)!;
        if (row.removed) return failure(this.removal(row.id));
        if (receipt.payload !== payload) return failure('actionIdReused');
        const game = this.matchView(row, player, now);
        return { seat: game.seat, acceptedRevision: receipt.revision, game };
      }
      const row = player.currentMatch && this.currentRow(player.currentMatch, now);
      if (!row) return failure('actionNotAllowed');
      if (row.removed) return failure(this.removal(row.id));
      const g = parse(row);
      g.clocks = { remainingMs: clocksAt(g, now).remainingMs, at: now };
      const member = this.memberIn(row, player.id)!;
      const error = apply(g, matchColor(g, member));
      if (error) return failure(error);
      g.revision++;
      this.saveGame(row, g);
      this.db.prepare('INSERT INTO receipts (player,actionId,matchId,payload,revision) VALUES (?,?,?,?,?)')
        .run(player.id, actionId, row.id, payload, g.revision);
      const seat = matchColor(g, member);
      return { seat, acceptedRevision: g.revision, game: snapshot(g, seat, now) };
    });
  }

  openMatches() {
    const rows = this.db.prepare(`SELECT matches.data, matchmaking.created FROM ${openMatch}
      ORDER BY matchmaking.created DESC, matches.rowid DESC`).all(this.now()) as { data: string; created: number }[];
    return rows.map(({ data, created }) => {
      const game = JSON.parse(data) as State;
      const seat = (color: Color) => {
        const member = matchColor(game, color);
        const name = game.match.names[member];
        return name === null ? null : { name, points: game.match.scoreHalfPoints[member] / 2 };
      };
      return {
        matchId: game.match.id, gameId: game.id, createdAt: new Date(created).toISOString(),
        white: seat('white'), black: seat('black'), stake: game.stake,
        status: game.state !== 'playing' ? game.state : new Chess(game.fen!).turn() === 'w' ? 'whiteToMove' : 'blackToMove',
      };
    });
  }

  // Operator view: every signed-in Player, newest sign-up first, derived from what is already stored.
  // A Player's Open match follows the same rule as openMatches(), by sharing openMatch.
  players() {
    // Only reaching the Target or concession ends a Match; removal clears its record. The winner is a first-Game colour.
    const rows = this.db.prepare(`WITH finished AS (SELECT firstWhitePlayer, firstBlackPlayer, json_extract(data, '$.match.result.winner') AS winner
        FROM matches WHERE removed=0 AND json_extract(data, '$.state')='matchOver')
      SELECT players.name,
        (SELECT json_extract(matches.data, '$.state') FROM ${openMatch}
          AND players.id IN (matches.firstWhitePlayer, matches.firstBlackPlayer)) AS openState,
        (SELECT count(*) FROM finished WHERE players.id IN (firstWhitePlayer, firstBlackPlayer)) AS matchesFinished,
        (SELECT count(*) FROM finished WHERE players.id = CASE winner WHEN 'white' THEN firstWhitePlayer WHEN 'black' THEN firstBlackPlayer END) AS matchesWon
      FROM players ORDER BY players.rowid DESC`).all(this.now()) as { name: string | null; openState: State['state'] | null; matchesFinished: number; matchesWon: number }[];
    return rows.map(({ name, openState, matchesFinished, matchesWon }) => ({
      name, matchesFinished, matchesWon,
      now: openState === null ? null : openState === 'waiting' ? 'waiting' : 'playing',
    }));
  }

  reset(id: string) {
    this.transaction(() => {
      const row = this.getMatch(id);
      if (!row || row.removed) throw new Error('No match with that ID');
      this.db.prepare('UPDATE matches SET removed=1, data=NULL WHERE id=?').run(id);
    });
  }
  close() { this.db.close(); }
}

// The seat's own answer only: the opponent's slot and any revealing outcome never leave the store's private state.
const seatDecision = (pending: PendingAutomatic | null, seat: Color) => pending ? { decisionId: pending.decisionId, currentStake: pending.currentStake, proposedStake: pending.proposedStake, yourAnswer: pending.answers[seat] } : null;
function snapshot(g: State, seat: Color, now: number) {
  const chess = g.fen ? new Chess(g.fen) : null;
  const ownTurn = chess?.turn() === (seat === 'white' ? 'w' : 'b');
  const legalMoves = chess && g.state === 'playing' && ownTurn
    ? chess.moves({ verbose: true }).map(m => ({ from: m.from, to: m.to, ...(m.promotion ? { promotion: pieces[m.promotion] } : {}) })) : [];
  const bySeat = <T>(values: Record<Color, T>): Record<Color, T> => ({ white: values[matchColor(g, 'white')], black: values[matchColor(g, 'black')] });
  const { id, target, scoreHalfPoints, ready, result } = g.match;
  return {
    id: g.id, revision: g.revision, seat, state: g.state, fen: g.fen, inCheck: chess ? chess.isCheck() : null,
    captures: g.captures, stake: g.stake, nextDoubler: g.nextDoubler, pendingDouble: g.pendingDouble, result: g.result,
    legalMoves, pendingDraw: g.pendingDraw, offerDrawAvailable: g.state === 'playing' && !g.pendingDraw && !g.drawOfferUsed && !!ownTurn, drawDeclined: g.drawDeclined[seat],
    pendingAutomatic: seatDecision(g.pendingAutomatic, seat), automaticOutcome: g.automaticOutcome,
    clocks: clocksAt(g, now), names: bySeat(g.match.names),
    match: { id, target, scoreHalfPoints: bySeat(scoreHalfPoints), ready: ready && bySeat(ready), result: result && { ...result, winner: result.winner && matchColor(g, result.winner) } },
  };
}
