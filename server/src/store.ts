import { DatabaseSync } from 'node:sqlite';
import { createHash, randomBytes, randomUUID } from 'node:crypto';
import { openSync, closeSync } from 'node:fs';
import type { GoogleClaims } from './google.js';
import { newMatch, pair, play, summary, tenMinutes, tick, view, type Action, type Color, type Match, type Refusal, type Target } from './match.js';
import { parseName, suggestedName } from './name.js';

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
export type ErrorCode =
  | Refusal
  | 'invalidCredential'
  | 'actionIdReused'
  | 'joinIdReused'
  | 'activeGame'
  | 'gameRemoved'
  | 'gameExpired'
  | 'gameCancelled'
  | 'tryLater'
  | 'nameTaken'
  | 'invalidName';
const failure = (error: ErrorCode) => ({ error });
// What an exact retry of an action must repeat; saved with its receipt.
const canonical = (a: Action) => JSON.stringify({ actionId: a.actionId, gameId: a.gameId, expectedRevision: a.expectedRevision, kind: a.kind, ...(a.kind === 'move' ? { from: a.from, to: a.to, ...(a.promotion ? { promotion: a.promotion } : {}) } : {}), ...(a.kind === 'answerAutomatic' ? { decisionId: a.decisionId, answer: a.answer } : {}), ...(a.offerId ? { offerId: a.offerId } : {}) });
type NamedPlayer = PlayerRow & { name: string };
// A match with the member its Player is in it.
type PlayersMatch = { member: Color; match: Match };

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
    if (version.user_version !== 0 && version.user_version !== 9) { this.db.close(); throw new Error('Unsupported database version'); }
    this.db.exec('PRAGMA journal_mode=WAL;');
    if (version.user_version === 0) this.db.exec(`BEGIN IMMEDIATE;
      CREATE TABLE players (id TEXT PRIMARY KEY, subject TEXT NOT NULL UNIQUE, name TEXT, nameKey TEXT UNIQUE, suggestedName TEXT, tokenHash TEXT UNIQUE, currentMatch TEXT);
      CREATE TABLE matches (id TEXT PRIMARY KEY, firstWhitePlayer TEXT, firstBlackPlayer TEXT, data TEXT, removed INTEGER NOT NULL DEFAULT 0);
      CREATE TABLE matchmaking (matchId TEXT PRIMARY KEY, created INTEGER NOT NULL, deadline INTEGER NOT NULL, creator TEXT NOT NULL, target INTEGER NOT NULL, reason TEXT);
      CREATE TABLE joins (player TEXT NOT NULL, joinId TEXT NOT NULL, matchId TEXT NOT NULL, PRIMARY KEY(player, joinId));
      CREATE TABLE cancellations (player TEXT NOT NULL, cancelId TEXT NOT NULL, matchId TEXT NOT NULL, outcome TEXT NOT NULL, PRIMARY KEY(player, cancelId));
      CREATE TABLE receipts (player TEXT NOT NULL, actionId TEXT NOT NULL, matchId TEXT NOT NULL, payload TEXT NOT NULL, revision INTEGER NOT NULL, PRIMARY KEY(player, actionId));
      CREATE TABLE exchanges (nonce TEXT PRIMARY KEY, subject TEXT NOT NULL, idTokenHash TEXT NOT NULL, response TEXT NOT NULL);
      PRAGMA user_version=9; COMMIT;`);
  }
  private transaction<T>(f: () => T): T {
    this.db.exec('BEGIN IMMEDIATE');
    try { const r = f(); this.db.exec('COMMIT'); return r; }
    catch (e) { this.db.exec('ROLLBACK'); throw e; }
  }
  private getMatch(id: string): MatchRow | undefined {
    return this.db.prepare('SELECT * FROM matches WHERE id = ?').get(id) as MatchRow | undefined;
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
  // A request from a signed-in Player: one transaction, one reading of the time, overdue Waiting matches expired, then the token.
  private asPlayer<T>(token: string, request: (player: PlayerRow, now: number) => T) {
    return this.transaction(() => {
      const now = this.now();
      this.expire(now);
      const player = this.playerForToken(token);
      return player ? request(player, now) : failure('invalidCredential');
    });
  }
  // A request about a match also needs a confirmed name.
  private asNamedPlayer<T>(token: string, request: (player: NamedPlayer, now: number) => T) {
    return this.asPlayer(token, (player, now) => player.name === null ? failure('actionNotAllowed') : request(player as NamedPlayer, now));
  }
  // The only way to a Player's match, their current one or a receipt's: null when there is none, and why it went when it was removed.
  // It is opened as it stands now, so a Clock that has reached zero has already ended the Game, and that is saved.
  private playersMatch(player: PlayerRow, now: number, matchId = player.currentMatch): PlayersMatch | { error: ErrorCode } | null {
    const row = matchId && this.getMatch(matchId);
    if (!row) return null;
    if (row.removed) {
      const m = this.db.prepare('SELECT reason FROM matchmaking WHERE matchId=?').get(row.id) as { reason: ErrorCode | null } | undefined;
      return failure(m?.reason ?? 'gameRemoved');
    }
    const match = JSON.parse(row.data!) as Match;
    if (tick(match, now)) this.save(row.id, match);
    return { match, member: this.memberIn(row, player.id)! };
  }
  // Signing in and saving a name show a removed match as no game. A lookup, an action, a cancellation and an exact retry say why it went.
  private gameOrNull(player: PlayerRow, now: number) {
    const own = this.playersMatch(player, now);
    return own && !('error' in own) ? view(own.match, own.member) : null;
  }
  private save(id: string, match: Match) {
    this.db.prepare('UPDATE matches SET data=? WHERE id=?').run(JSON.stringify(match), id);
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
      const now = this.now();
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
        game: this.gameOrNull(player, now),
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
    return this.asPlayer(token, (player, now) => {
      const parsed = parseName(rawName);
      if (!parsed) return failure('invalidName');
      const taken = this.db.prepare('SELECT id FROM players WHERE nameKey=? AND id<>?').get(parsed.key, player.id) as { id: string } | undefined;
      if (taken) return failure('nameTaken');
      this.db.prepare('UPDATE players SET name=?, nameKey=?, suggestedName=NULL WHERE id=?').run(parsed.name, parsed.key, player.id);
      return { player: { name: parsed.name }, game: this.gameOrNull(player, now) };
    });
  }

  lookup(token: string) {
    return this.asNamedPlayer(token, (player, now) => {
      const own = this.playersMatch(player, now);
      if (!own) return { game: null };
      return 'error' in own ? own : { game: view(own.match, own.member) };
    });
  }

  join(token: string, joinId: string, target: Target) {
    return this.asNamedPlayer(token, (player, now) => {
      const receipt = this.db.prepare('SELECT matchId FROM joins WHERE player=? AND joinId=?').get(player.id, joinId) as
        { matchId: string } | undefined;
      if (receipt) {
        const own = this.playersMatch(player, now, receipt.matchId)!;
        if ('error' in own) return own;
        const game = view(own.match, own.member);
        return game.match.target === target ? { seat: game.seat, game } : failure('joinIdReused');
      }
      const current = this.playersMatch(player, now);
      if (current && !('error' in current) && view(current.match, current.member).state !== 'matchOver') return failure('activeGame');
      const waiting = this.db.prepare(`SELECT matches.* FROM matches JOIN matchmaking ON matches.id=matchmaking.matchId
        WHERE matches.removed=0 AND matchmaking.deadline>? AND matchmaking.target=? AND ((matches.firstWhitePlayer IS NULL) <> (matches.firstBlackPlayer IS NULL))
        ORDER BY matchmaking.created, matches.rowid LIMIT 1`).get(now, target) as MatchRow | undefined;
      let own: PlayersMatch;
      if (waiting) {
        const match = JSON.parse(waiting.data!) as Match, member = pair(match, player.name);
        own = { match, member };
        this.db.prepare(`UPDATE matches SET ${member === 'white' ? 'firstWhitePlayer' : 'firstBlackPlayer'}=? WHERE id=?`).run(player.id, waiting.id);
        this.save(waiting.id, match);
      } else {
        own = newMatch(target, player.name, this.clockMs);
        const { match, member } = own, { id } = view(match, member).match;
        this.db.prepare('INSERT INTO matches (id,firstWhitePlayer,firstBlackPlayer,data,removed) VALUES (?,?,?,?,0)')
          .run(id, member === 'white' ? player.id : null, member === 'black' ? player.id : null, JSON.stringify(match));
        this.db.prepare('INSERT INTO matchmaking (matchId,created,deadline,creator,target) VALUES (?,?,?,?,?)')
          .run(id, now, now + 86400000, member, target);
      }
      const game = view(own.match, own.member);
      this.db.prepare('INSERT INTO joins (player,joinId,matchId) VALUES (?,?,?)').run(player.id, joinId, game.match.id);
      this.setCurrentMatch(player.id, game.match.id);
      return { seat: game.seat, game };
    });
  }

  cancelWaiting(token: string, cancelId: string) {
    return this.asNamedPlayer(token, (player, now) => {
      const receipt = this.db.prepare('SELECT matchId, outcome FROM cancellations WHERE player=? AND cancelId=?').get(player.id, cancelId) as
        { matchId: string; outcome: string } | undefined;
      if (receipt?.outcome === 'cancelled') return { outcome: 'cancelled' };
      const own = this.playersMatch(player, now, receipt?.matchId);
      if (!own) return failure('actionNotAllowed');
      if ('error' in own) return own;
      const game = view(own.match, own.member), matched = { outcome: 'matched', seat: game.seat, game };
      if (receipt) return matched;
      const m = this.db.prepare('SELECT creator FROM matchmaking WHERE matchId=?').get(game.match.id) as { creator: Color } | undefined;
      if (m?.creator !== own.member) return failure('actionNotAllowed');
      const outcome = game.state === 'waiting' ? 'cancelled' : 'matched';
      if (outcome === 'cancelled') {
        this.db.prepare("UPDATE matchmaking SET reason='gameCancelled' WHERE matchId=?").run(game.match.id);
        this.db.prepare('UPDATE matches SET removed=1, data=NULL WHERE id=?').run(game.match.id);
      }
      this.db.prepare('INSERT INTO cancellations (player,cancelId,matchId,outcome) VALUES (?,?,?,?)')
        .run(player.id, cancelId, game.match.id, outcome);
      return outcome === 'cancelled' ? { outcome } : matched;
    });
  }

  act(token: string, action: Action) {
    return this.asNamedPlayer(token, (player, now) => {
      const payload = canonical(action);
      const receipt = this.db.prepare('SELECT matchId, payload, revision FROM receipts WHERE player=? AND actionId=?').get(player.id, action.actionId) as
        { matchId: string; payload: string; revision: number } | undefined;
      const own = this.playersMatch(player, now, receipt?.matchId);
      if (!own) return failure('actionNotAllowed');
      if ('error' in own) return own;
      const { match, member } = own;
      if (receipt) {
        if (receipt.payload !== payload) return failure('actionIdReused');
        const game = view(match, member);
        return { seat: game.seat, acceptedRevision: receipt.revision, game };
      }
      const refusal = play(match, member, action, this.clockMs);
      if (refusal) return failure(refusal);
      const game = view(match, member);
      this.save(game.match.id, match);
      this.db.prepare('INSERT INTO receipts (player,actionId,matchId,payload,revision) VALUES (?,?,?,?,?)')
        .run(player.id, action.actionId, game.match.id, payload, game.revision);
      return { seat: game.seat, acceptedRevision: game.revision, game };
    });
  }

  openMatches() {
    const rows = this.db.prepare(`SELECT matches.data, matchmaking.created FROM ${openMatch}
      ORDER BY matchmaking.created DESC, matches.rowid DESC`).all(this.now()) as { data: string; created: number }[];
    return rows.map(({ data, created }) => ({ ...summary(JSON.parse(data) as Match), createdAt: new Date(created).toISOString() }));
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
      FROM players ORDER BY players.rowid DESC`).all(this.now()) as { name: string | null; openState: Match['state'] | null; matchesFinished: number; matchesWon: number }[];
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
