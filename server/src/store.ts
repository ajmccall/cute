import { createHash, randomBytes, randomUUID } from 'node:crypto';
import type { GoogleClaims } from './google.js';
import { newMatch, pair, play, summary, tick, view, type Action, type Color, type Match, type Refusal, type Target } from './match.js';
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

// An Open match: not removed, not over, and still within its deadline if it is waiting.
// Binds one parameter, the current time. Both operator reads use it so their rule cannot drift.
const isOpen = "removed=0 AND json_extract(data, '$.state')<>'matchOver' AND (deadline IS NULL OR deadline>?)";

export class Store {
  constructor(private readonly storage: DurableObjectStorage, private readonly now: () => number, private readonly clockMs: number) {
    storage.transactionSync(() => storage.sql.exec(`
      CREATE TABLE IF NOT EXISTS players (id TEXT PRIMARY KEY, subject TEXT NOT NULL UNIQUE, name TEXT, nameKey TEXT UNIQUE, suggestedName TEXT, tokenHash TEXT UNIQUE, currentMatch TEXT);
      CREATE TABLE IF NOT EXISTS matches (id TEXT PRIMARY KEY, firstWhitePlayer TEXT, firstBlackPlayer TEXT, data TEXT, removed INTEGER NOT NULL DEFAULT 0);
      CREATE TABLE IF NOT EXISTS matchmaking (matchId TEXT PRIMARY KEY, created INTEGER NOT NULL, deadline INTEGER, creator TEXT NOT NULL, target INTEGER NOT NULL, reason TEXT);
      CREATE INDEX IF NOT EXISTS deadlines ON matchmaking (deadline);
      CREATE TABLE IF NOT EXISTS joins (player TEXT NOT NULL, joinId TEXT NOT NULL, matchId TEXT NOT NULL, PRIMARY KEY(player, joinId));
      CREATE TABLE IF NOT EXISTS cancellations (player TEXT NOT NULL, cancelId TEXT NOT NULL, matchId TEXT NOT NULL, outcome TEXT NOT NULL, PRIMARY KEY(player, cancelId));
      CREATE TABLE IF NOT EXISTS receipts (player TEXT NOT NULL, actionId TEXT NOT NULL, matchId TEXT NOT NULL, payload TEXT NOT NULL, revision INTEGER NOT NULL, PRIMARY KEY(player, actionId));
      CREATE TABLE IF NOT EXISTS exchanges (nonce TEXT PRIMARY KEY, subject TEXT NOT NULL, idTokenHash TEXT NOT NULL, response TEXT NOT NULL);`));
  }
  private all<T>(sql: string, ...values: SqlStorageValue[]): T[] {
    return this.storage.sql.exec(sql, ...values).toArray() as T[];
  }
  private get<T>(sql: string, ...values: SqlStorageValue[]): T | undefined {
    return this.all<T>(sql, ...values)[0];
  }
  private run(sql: string, ...values: SqlStorageValue[]) {
    this.storage.sql.exec(sql, ...values);
  }
  private getMatch(id: string): MatchRow | undefined {
    return this.get<MatchRow>('SELECT * FROM matches WHERE id = ?', id);
  }
  private playerForToken(token: string): PlayerRow | undefined {
    const hash = token ? digest(token, 32) : null;
    if (!hash) return undefined;
    return this.get<PlayerRow>('SELECT * FROM players WHERE tokenHash = ?', hash);
  }
  private memberIn(row: MatchRow, playerId: string): Color | null {
    if (row.firstWhitePlayer === playerId) return 'white';
    if (row.firstBlackPlayer === playerId) return 'black';
    return null;
  }
  private setCurrentMatch(playerId: string, matchId: string) {
    this.run('UPDATE players SET currentMatch=? WHERE id=?', matchId, playerId);
  }
  // Only a Waiting match has a deadline, so this reads nothing but the overdue ones.
  private expire(now: number) {
    for (const { matchId } of this.all<{ matchId: string }>('SELECT matchId FROM matchmaking WHERE deadline<=?', now)) this.endWait(matchId, 'gameExpired');
  }
  private endWait(matchId: string, reason: ErrorCode) {
    this.run('UPDATE matchmaking SET reason=?, deadline=NULL WHERE matchId=?', reason, matchId);
    this.run('UPDATE matches SET removed=1, data=NULL WHERE id=?', matchId);
  }
  // A request from a signed-in Player: one transaction, one reading of the time, overdue Waiting matches expired, then the token.
  private asPlayer<T>(token: string, request: (player: PlayerRow, now: number) => T) {
    return this.storage.transactionSync(() => {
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
      const m = this.get<{ reason: ErrorCode | null }>('SELECT reason FROM matchmaking WHERE matchId=?', row.id);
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
    this.run('UPDATE matches SET data=? WHERE id=?', JSON.stringify(match), id);
  }
  private exchanged(nonce: string, idToken: string, subject?: string): { response: object } | { error: ErrorCode } | null {
    const row = this.get<{ subject: string; idTokenHash: string; response: string }>('SELECT subject, idTokenHash, response FROM exchanges WHERE nonce=?', nonce);
    if (!row) return null;
    if (row.idTokenHash !== sha256(idToken) || (subject !== undefined && row.subject !== subject)) return { error: 'invalidCredential' as const };
    return { response: JSON.parse(row.response) as object };
  }

  replayExchange(nonce: string, idToken: string): { response: object } | { error: ErrorCode } | null {
    return this.exchanged(nonce, idToken);
  }

  session(claims: GoogleClaims, idToken: string, nonce: string): object {
    return this.storage.transactionSync(() => {
      const receipt = this.exchanged(nonce, idToken, claims.sub);
      if (receipt) return 'error' in receipt ? failure(receipt.error) : receipt.response;
      const now = this.now();
      this.expire(now);
      let player = this.get<PlayerRow>('SELECT * FROM players WHERE subject=?', claims.sub);
      if (!player) {
        const id = randomUUID(), suggestion = suggestedName(claims);
        this.run('INSERT INTO players (id,subject,name,nameKey,suggestedName,tokenHash,currentMatch) VALUES (?,?,?,?,?,?,?)', id, claims.sub, null, null, suggestion, null, null);
        player = { id, subject: claims.sub, name: null, nameKey: null, suggestedName: suggestion, tokenHash: null, currentMatch: null };
      }
      const token = secret(32);
      this.run('UPDATE players SET tokenHash=? WHERE id=?', digest(token, 32)!, player.id);
      const response = {
        playerToken: token,
        player: { name: player.name },
        suggestedName: player.name === null ? player.suggestedName : null,
        game: this.gameOrNull(player, now),
      };
      this.run('INSERT INTO exchanges (nonce,subject,idTokenHash,response) VALUES (?,?,?,?)', nonce, claims.sub, sha256(idToken), JSON.stringify(response));
      return response;
    });
  }

  signOut(token: string) {
    this.storage.transactionSync(() => {
      const player = this.playerForToken(token);
      if (player) this.run('UPDATE players SET tokenHash=NULL WHERE id=? AND tokenHash=?', player.id, player.tokenHash!);
    });
  }

  saveName(token: string, rawName: string) {
    return this.asPlayer(token, (player, now) => {
      const parsed = parseName(rawName);
      if (!parsed) return failure('invalidName');
      const taken = this.get<{ id: string }>('SELECT id FROM players WHERE nameKey=? AND id<>?', parsed.key, player.id);
      if (taken) return failure('nameTaken');
      this.run('UPDATE players SET name=?, nameKey=?, suggestedName=NULL WHERE id=?', parsed.name, parsed.key, player.id);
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
      const receipt = this.get<{ matchId: string }>('SELECT matchId FROM joins WHERE player=? AND joinId=?', player.id, joinId);
      if (receipt) {
        const own = this.playersMatch(player, now, receipt.matchId)!;
        if ('error' in own) return own;
        const game = view(own.match, own.member);
        return game.match.target === target ? { seat: game.seat, game } : failure('joinIdReused');
      }
      const current = this.playersMatch(player, now);
      if (current && !('error' in current) && view(current.match, current.member).state !== 'matchOver') return failure('activeGame');
      const waiting = this.get<MatchRow>(`SELECT matches.* FROM matches JOIN matchmaking ON matches.id=matchmaking.matchId
        WHERE matches.removed=0 AND matchmaking.deadline>? AND matchmaking.target=?
        ORDER BY matchmaking.created, matches.rowid LIMIT 1`, now, target);
      let own: PlayersMatch;
      if (waiting) {
        const match = JSON.parse(waiting.data!) as Match, member = pair(match, player.name);
        own = { match, member };
        this.run(`UPDATE matches SET ${member === 'white' ? 'firstWhitePlayer' : 'firstBlackPlayer'}=? WHERE id=?`, player.id, waiting.id);
        this.run('UPDATE matchmaking SET deadline=NULL WHERE matchId=?', waiting.id);
        this.save(waiting.id, match);
      } else {
        own = newMatch(target, player.name, this.clockMs);
        const { match, member } = own, { id } = view(match, member).match;
        this.run('INSERT INTO matches (id,firstWhitePlayer,firstBlackPlayer,data,removed) VALUES (?,?,?,?,0)', id, member === 'white' ? player.id : null, member === 'black' ? player.id : null, JSON.stringify(match));
        this.run('INSERT INTO matchmaking (matchId,created,deadline,creator,target) VALUES (?,?,?,?,?)', id, now, now + 86400000, member, target);
      }
      const game = view(own.match, own.member);
      this.run('INSERT INTO joins (player,joinId,matchId) VALUES (?,?,?)', player.id, joinId, game.match.id);
      this.setCurrentMatch(player.id, game.match.id);
      return { seat: game.seat, game };
    });
  }

  cancelWaiting(token: string, cancelId: string) {
    return this.asNamedPlayer(token, (player, now) => {
      const receipt = this.get<{ matchId: string; outcome: string }>('SELECT matchId, outcome FROM cancellations WHERE player=? AND cancelId=?', player.id, cancelId);
      if (receipt?.outcome === 'cancelled') return { outcome: 'cancelled' };
      const own = this.playersMatch(player, now, receipt?.matchId);
      if (!own) return failure('actionNotAllowed');
      if ('error' in own) return own;
      const game = view(own.match, own.member), matched = { outcome: 'matched', seat: game.seat, game };
      if (receipt) return matched;
      const m = this.get<{ creator: Color }>('SELECT creator FROM matchmaking WHERE matchId=?', game.match.id);
      if (m?.creator !== own.member) return failure('actionNotAllowed');
      const outcome = game.state === 'waiting' ? 'cancelled' : 'matched';
      if (outcome === 'cancelled') this.endWait(game.match.id, 'gameCancelled');
      this.run('INSERT INTO cancellations (player,cancelId,matchId,outcome) VALUES (?,?,?,?)', player.id, cancelId, game.match.id, outcome);
      return outcome === 'cancelled' ? { outcome } : matched;
    });
  }

  act(token: string, action: Action) {
    return this.asNamedPlayer(token, (player, now) => {
      const payload = canonical(action);
      const receipt = this.get<{ matchId: string; payload: string; revision: number }>('SELECT matchId, payload, revision FROM receipts WHERE player=? AND actionId=?', player.id, action.actionId);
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
      this.run('INSERT INTO receipts (player,actionId,matchId,payload,revision) VALUES (?,?,?,?,?)', player.id, action.actionId, game.match.id, payload, game.revision);
      return { seat: game.seat, acceptedRevision: game.revision, game };
    });
  }

  openMatches() {
    const rows = this.all<{ data: string; created: number }>(`SELECT data, created FROM matches JOIN matchmaking ON id=matchId WHERE ${isOpen}
      ORDER BY created DESC, matches.rowid DESC`, this.now());
    return rows.map(({ data, created }) => ({ ...summary(JSON.parse(data) as Match), createdAt: new Date(created).toISOString() }));
  }

  // Operator view: every signed-in Player, newest sign-up first, derived from what is already stored.
  // It reads each Player and each match once, and counts here: asking per Player would read them all again for each.
  players() {
    const now = this.now();
    const players = this.all<{ id: string; name: string | null }>('SELECT id, name FROM players ORDER BY rowid DESC')
      .map(({ id, name }) => ({ id, row: { name, matchesFinished: 0, matchesWon: 0, now: null as 'waiting' | 'playing' | null } }));
    const rows = new Map(players.map(({ id, row }) => [id, row]));
    // Only reaching the Target or concession ends a Match; removal clears its record. The winner is a first-Game colour.
    const matches = this.all<{ white: string | null; black: string | null; state: Match['state']; winner: Color | null; open: number }>(
      `SELECT firstWhitePlayer AS white, firstBlackPlayer AS black, json_extract(data, '$.state') AS state,
        json_extract(data, '$.match.result.winner') AS winner, ${isOpen} AS open
      FROM matches JOIN matchmaking ON id=matchId WHERE removed=0`, now);
    for (const { white, black, state, winner, open } of matches) {
      for (const [seat, id] of [['white', white], ['black', black]] as const) {
        const row = id && rows.get(id);
        if (!row) continue;
        if (open) row.now = state === 'waiting' ? 'waiting' : 'playing';
        if (state === 'matchOver') { row.matchesFinished++; if (winner === seat) row.matchesWon++; }
      }
    }
    return players.map(({ row }) => row);
  }
}
