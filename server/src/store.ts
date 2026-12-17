import { DatabaseSync } from 'node:sqlite';
import { createHash, randomBytes, randomInt, randomUUID } from 'node:crypto';
import { openSync, closeSync } from 'node:fs';
import { Chess } from 'chess.js';
import { freshMilestones, type Milestones } from './milestones.js';
import type { GoogleClaims } from './google.js';
import { parseName, suggestedName } from './name.js';

export type Color = 'white' | 'black';
export type Answer = 'continue' | 'stop';
// Both answer slots are stored together; only the requesting seat's slot is ever serialized before resolution.
export type PendingAutomatic = { decisionId: string; currentStake: number; proposedStake: number; answers: Record<Color, Answer | null> };
export type AutomaticOutcome = { decisionId: string; currentStake: number; proposedStake: number; choices: Record<Color, Answer>; outcome: 'bothContinued' | 'whiteContinued' | 'blackContinued' | 'bothStopped' };
export type State = {
  id: string;
  revision: number;
  state: 'waiting' | 'playing' | 'awaitingDouble' | 'awaitingAutomatic' | 'finished';
  fen: string | null;
  captures: Record<Color, string[]>;
  stake: number;
  nextDoubler: Color | null;
  pendingDouble: { offerer: Color; responder: Color } | null;
  result: unknown;
  pendingAutomatic: PendingAutomatic | null;
  automaticOutcome: AutomaticOutcome | null;
  milestones: Milestones;
  names: Record<Color, string | null>;
};
export type PlayerRow = { id: string; subject: string; name: string | null; nameKey: string | null; suggestedName: string | null; tokenHash: string | null; currentGame: string | null };
export type GameRow = { id: string; whitePlayer: string | null; blackPlayer: string | null; data: string | null; removed: number };
export type MatchRow = { game: string; created: number; deadline: number; creator: Color; reason: string | null };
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
const parse = (row: GameRow) => JSON.parse(row.data!) as State;

export class Store {
  private readonly db: DatabaseSync;
  constructor(path: string, private readonly now: () => number = Date.now) {
    if (path !== ':memory:') { const fd = openSync(path, 'a', 0o600); closeSync(fd); }
    this.db = new DatabaseSync(path);
    this.db.exec('PRAGMA busy_timeout=5000; PRAGMA journal_mode=WAL;');
    const version = this.db.prepare('PRAGMA user_version').get() as { user_version: number };
    if (version.user_version !== 0 && version.user_version !== 4) throw new Error('Unsupported database version');
    if (version.user_version === 0) this.db.exec(`BEGIN IMMEDIATE;
      CREATE TABLE players (id TEXT PRIMARY KEY, subject TEXT NOT NULL UNIQUE, name TEXT, nameKey TEXT UNIQUE, suggestedName TEXT, tokenHash TEXT UNIQUE, currentGame TEXT);
      CREATE TABLE games (id TEXT PRIMARY KEY, whitePlayer TEXT, blackPlayer TEXT, data TEXT, removed INTEGER NOT NULL DEFAULT 0);
      CREATE TABLE matchmaking (game TEXT PRIMARY KEY, created INTEGER NOT NULL, deadline INTEGER NOT NULL, creator TEXT NOT NULL, reason TEXT);
      CREATE TABLE joins (player TEXT NOT NULL, joinId TEXT NOT NULL, game TEXT NOT NULL, seat TEXT NOT NULL, PRIMARY KEY(player, joinId));
      CREATE TABLE cancellations (player TEXT NOT NULL, cancelId TEXT NOT NULL, game TEXT NOT NULL, seat TEXT NOT NULL, outcome TEXT NOT NULL, PRIMARY KEY(player, cancelId));
      CREATE TABLE receipts (player TEXT NOT NULL, actionId TEXT NOT NULL, game TEXT NOT NULL, payload TEXT NOT NULL, revision INTEGER NOT NULL, PRIMARY KEY(player, actionId));
      CREATE TABLE exchanges (nonce TEXT PRIMARY KEY, subject TEXT NOT NULL, idTokenHash TEXT NOT NULL, response TEXT NOT NULL);
      PRAGMA user_version=4; COMMIT;`);
  }
  private transaction<T>(f: () => T): T {
    this.db.exec('BEGIN IMMEDIATE');
    try { const r = f(); this.db.exec('COMMIT'); return r; }
    catch (e) { this.db.exec('ROLLBACK'); throw e; }
  }
  private getGame(id: string): GameRow | undefined {
    return this.db.prepare('SELECT * FROM games WHERE id = ?').get(id) as GameRow | undefined;
  }
  private playerForToken(token: string): PlayerRow | undefined {
    const hash = token ? digest(token, 32) : null;
    if (!hash) return undefined;
    return this.db.prepare('SELECT * FROM players WHERE tokenHash = ?').get(hash) as PlayerRow | undefined;
  }
  private seatIn(row: GameRow, playerId: string): Color | null {
    if (row.whitePlayer === playerId) return 'white';
    if (row.blackPlayer === playerId) return 'black';
    return null;
  }
  private currentGame(playerId: string): { row: GameRow; seat: Color } | null {
    const row = this.db.prepare('SELECT games.* FROM players JOIN games ON games.id = players.currentGame WHERE players.id = ?')
      .get(playerId) as GameRow | undefined;
    if (!row) return null;
    const seat = this.seatIn(row, playerId)!;
    return { row, seat };
  }
  private setCurrentGame(playerId: string, gameId: string) {
    this.db.prepare('UPDATE players SET currentGame=? WHERE id=?').run(gameId, playerId);
  }
  private expire() {
    this.db.prepare(`UPDATE matchmaking SET reason='gameExpired' WHERE reason IS NULL AND deadline<=? AND game IN (SELECT id FROM games WHERE removed=0 AND ((whitePlayer IS NULL) <> (blackPlayer IS NULL)))`).run(this.now());
    this.db.exec(`UPDATE games SET removed=1, data=NULL WHERE id IN (SELECT game FROM matchmaking WHERE reason='gameExpired') AND removed=0`);
  }
  private removal(id: string): ErrorCode {
    const m = this.db.prepare('SELECT reason FROM matchmaking WHERE game=?').get(id) as { reason: string | null } | undefined;
    return (m?.reason ?? 'gameRemoved') as ErrorCode;
  }
  private isActive(row: GameRow) { return !row.removed && parse(row).state !== 'finished'; }
  private viewFor(player: PlayerRow): object | null {
    const current = this.currentGame(player.id);
    if (!current || current.row.removed || player.name === null) return null;
    return snapshot(parse(current.row), current.seat);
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
    return this.transaction(() => {
      const receipt = this.exchanged(nonce, idToken, claims.sub);
      if (receipt) return 'error' in receipt ? failure(receipt.error) : receipt.response;
      this.expire();
      let player = this.db.prepare('SELECT * FROM players WHERE subject=?').get(claims.sub) as PlayerRow | undefined;
      if (!player) {
        const id = randomUUID(), suggestion = suggestedName(claims);
        this.db.prepare('INSERT INTO players (id,subject,name,nameKey,suggestedName,tokenHash,currentGame) VALUES (?,?,?,?,?,?,?)').run(id, claims.sub, null, null, suggestion, null, null);
        player = { id, subject: claims.sub, name: null, nameKey: null, suggestedName: suggestion, tokenHash: null, currentGame: null };
      }
      const token = secret(32);
      this.db.prepare('UPDATE players SET tokenHash=? WHERE id=?').run(digest(token, 32)!, player.id);
      const response = {
        playerToken: token,
        player: { name: player.name },
        suggestedName: player.name === null ? player.suggestedName : null,
        game: this.viewFor(player),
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
    return this.transaction(() => {
      this.expire();
      const player = this.playerForToken(token);
      if (!player) return failure('invalidCredential');
      const parsed = parseName(rawName);
      if (!parsed) return failure('invalidName');
      const taken = this.db.prepare('SELECT id FROM players WHERE nameKey=? AND id<>?').get(parsed.key, player.id) as { id: string } | undefined;
      if (taken) return failure('nameTaken');
      this.db.prepare('UPDATE players SET name=?, nameKey=?, suggestedName=NULL WHERE id=?').run(parsed.name, parsed.key, player.id);
      return { player: { name: parsed.name }, game: this.viewFor({ ...player, name: parsed.name }) };
    });
  }

  lookup(token: string) {
    return this.transaction(() => {
      this.expire();
      const player = this.playerForToken(token);
      if (!player) return failure('invalidCredential');
      if (player.name === null) return failure('actionNotAllowed');
      const current = this.currentGame(player.id);
      if (!current) return { game: null };
      if (current.row.removed) return failure(this.removal(current.row.id));
      return { game: snapshot(parse(current.row), current.seat) };
    });
  }

  join(token: string, joinId: string) {
    return this.transaction(() => {
      this.expire();
      const player = this.playerForToken(token);
      if (!player) return failure('invalidCredential');
      if (player.name === null) return failure('actionNotAllowed');
      const receipt = this.db.prepare('SELECT game, seat FROM joins WHERE player=? AND joinId=?').get(player.id, joinId) as
        { game: string; seat: Color } | undefined;
      if (receipt) {
        const row = this.getGame(receipt.game)!;
        if (row.removed) return failure(this.removal(row.id));
        return { seat: receipt.seat, game: snapshot(parse(row), receipt.seat) };
      }
      const current = this.currentGame(player.id);
      if (current && this.isActive(current.row)) return failure('activeGame');
      const waiting = this.db.prepare(`SELECT games.* FROM games JOIN matchmaking ON games.id=matchmaking.game
        WHERE games.removed=0 AND matchmaking.deadline>? AND ((games.whitePlayer IS NULL) <> (games.blackPlayer IS NULL))
        ORDER BY matchmaking.created, games.rowid LIMIT 1`).get(this.now()) as GameRow | undefined;
      let seat: Color, game: State;
      if (waiting) {
        seat = waiting.whitePlayer === null ? 'white' : 'black';
        game = parse(waiting); game.state = 'playing'; game.revision++; game.names[seat] = player.name;
        this.db.prepare(`UPDATE games SET ${seat === 'white' ? 'whitePlayer' : 'blackPlayer'}=?, data=? WHERE id=?`)
          .run(player.id, JSON.stringify(game), game.id);
      } else {
        seat = randomInt(2) === 0 ? 'white' : 'black';
        const id = randomUUID();
        const names: Record<Color, string | null> = { white: null, black: null };
        names[seat] = player.name;
        game = {
          id, revision: 0, state: 'waiting', fen: new Chess().fen(), captures: { white: [], black: [] }, stake: 1,
          nextDoubler: null, pendingDouble: null, result: null, pendingAutomatic: null, automaticOutcome: null,
          milestones: freshMilestones(), names,
        };
        this.db.prepare('INSERT INTO games (id,whitePlayer,blackPlayer,data,removed) VALUES (?,?,?,?,0)')
          .run(id, seat === 'white' ? player.id : null, seat === 'black' ? player.id : null, JSON.stringify(game));
        this.db.prepare('INSERT INTO matchmaking (game,created,deadline,creator) VALUES (?,?,?,?)')
          .run(id, this.now(), this.now() + 86400000, seat);
      }
      this.db.prepare('INSERT INTO joins (player,joinId,game,seat) VALUES (?,?,?,?)').run(player.id, joinId, game.id, seat);
      this.setCurrentGame(player.id, game.id);
      return { seat, game: snapshot(game, seat) };
    });
  }

  cancelWaiting(token: string, cancelId: string) {
    return this.transaction(() => {
      this.expire();
      const player = this.playerForToken(token);
      if (!player) return failure('invalidCredential');
      if (player.name === null) return failure('actionNotAllowed');
      const receipt = this.db.prepare('SELECT game, seat, outcome FROM cancellations WHERE player=? AND cancelId=?').get(player.id, cancelId) as
        { game: string; seat: Color; outcome: string } | undefined;
      if (receipt?.outcome === 'cancelled') return { outcome: 'cancelled' };
      if (receipt) {
        const row = this.getGame(receipt.game)!;
        if (row.removed) return failure(this.removal(row.id));
        return { outcome: 'matched', seat: receipt.seat, game: snapshot(parse(row), receipt.seat) };
      }
      const current = this.currentGame(player.id);
      if (!current) return failure('actionNotAllowed');
      const { row, seat } = current;
      if (row.removed) return failure(this.removal(row.id));
      const game = parse(row);
      const m = this.db.prepare('SELECT creator FROM matchmaking WHERE game=?').get(row.id) as { creator: Color } | undefined;
      if (!m || m.creator !== seat) return failure('actionNotAllowed');
      const outcome = game.state === 'waiting' ? 'cancelled' : 'matched';
      if (outcome === 'cancelled') {
        this.db.prepare("UPDATE matchmaking SET reason='gameCancelled' WHERE game=?").run(row.id);
        this.db.prepare('UPDATE games SET removed=1, data=NULL WHERE id=?').run(row.id);
      }
      this.db.prepare('INSERT INTO cancellations (player,cancelId,game,seat,outcome) VALUES (?,?,?,?,?)')
        .run(player.id, cancelId, row.id, seat, outcome);
      return outcome === 'cancelled' ? { outcome } : { outcome, seat, game: snapshot(game, seat) };
    });
  }

  act(token: string, actionId: string, payload: string, apply: (game: State, seat: Color) => ErrorCode | undefined) {
    return this.transaction(() => {
      this.expire();
      const player = this.playerForToken(token);
      if (!player) return failure('invalidCredential');
      if (player.name === null) return failure('actionNotAllowed');
      const receipt = this.db.prepare('SELECT game, payload, revision FROM receipts WHERE player=? AND actionId=?').get(player.id, actionId) as
        { game: string; payload: string; revision: number } | undefined;
      if (receipt) {
        const row = this.getGame(receipt.game)!;
        if (row.removed) return failure(this.removal(row.id));
        if (receipt.payload !== payload) return failure('actionIdReused');
        const seat = this.seatIn(row, player.id);
        if (!seat) return failure('invalidCredential');
        return { seat, acceptedRevision: receipt.revision, game: snapshot(parse(row), seat) };
      }
      const current = this.currentGame(player.id);
      if (!current) return failure('actionNotAllowed');
      const { row, seat } = current;
      if (row.removed) return failure(this.removal(row.id));
      const g = parse(row);
      const error = apply(g, seat);
      if (error) return failure(error);
      g.revision++;
      this.db.prepare('UPDATE games SET data=? WHERE id=?').run(JSON.stringify(g), g.id);
      this.db.prepare('INSERT INTO receipts (player,actionId,game,payload,revision) VALUES (?,?,?,?,?)')
        .run(player.id, actionId, g.id, payload, g.revision);
      return { seat, acceptedRevision: g.revision, game: snapshot(g, seat) };
    });
  }

  reset(id: string) {
    this.transaction(() => {
      const row = this.getGame(id);
      if (!row || row.removed) throw new Error('No active game with that ID');
      this.db.prepare('UPDATE games SET removed=1, data=NULL WHERE id=?').run(id);
    });
  }
  close() { this.db.close(); }
}

// The seat's own answer only: the opponent's slot and any revealing outcome never leave the store's private state.
const seatDecision = (pending: PendingAutomatic | null | undefined, seat: Color) => pending ? { decisionId: pending.decisionId, currentStake: pending.currentStake, proposedStake: pending.proposedStake, yourAnswer: pending.answers[seat] } : null;
export function snapshot(g: State, seat: Color) {
  const chess = g.fen ? new Chess(g.fen) : null;
  const legalMoves = chess && g.state === 'playing' && chess.turn() === (seat === 'white' ? 'w' : 'b') ? chess.moves({ verbose: true }).map(m => ({ from: m.from, to: m.to, ...(m.promotion ? { promotion: pieces[m.promotion] } : {}) })) : [];
  return {
    id: g.id, revision: g.revision, seat, state: g.state, fen: g.fen, inCheck: chess ? chess.isCheck() : null,
    captures: g.captures, stake: g.stake, nextDoubler: g.nextDoubler, pendingDouble: g.pendingDouble, result: g.result,
    legalMoves, pendingAutomatic: seatDecision(g.pendingAutomatic, seat), automaticOutcome: g.automaticOutcome ?? null,
    names: { white: g.names?.white ?? null, black: g.names?.black ?? null },
  };
}
