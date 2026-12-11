import { DatabaseSync } from 'node:sqlite';
import { createHash, randomBytes, randomUUID } from 'node:crypto';
import { openSync, closeSync } from 'node:fs';
import { Chess } from 'chess.js';
import { freshMilestones, type Milestones } from './milestones.js';

export type Color = 'white' | 'black';
export type Answer = 'continue' | 'stop';
// Both answer slots are stored together; only the requesting seat's slot is ever serialized before resolution.
export type PendingAutomatic = { decisionId:string; currentStake:number; proposedStake:number; answers:Record<Color,Answer|null> };
export type AutomaticOutcome = { decisionId:string; currentStake:number; proposedStake:number; choices:Record<Color,Answer>; outcome:'bothContinued'|'whiteContinued'|'blackContinued'|'bothStopped' };
export type State = { id:string; revision:number; state:'waiting'|'playing'|'awaitingDouble'|'awaitingAutomatic'|'finished'; fen:string|null; captures:Record<Color,string[]>; stake:number; nextDoubler:Color|null; pendingDouble:{offerer:Color;responder:Color}|null; result:unknown; pendingAutomatic:PendingAutomatic|null; automaticOutcome:AutomaticOutcome|null; milestones:Milestones };
export type Row = { id:string; white:string; black:string|null; data:string|null; removed:number; invite:string|null; expires:number|null; claimInvite:string|null };
export const secret = (bytes:number) => randomBytes(bytes).toString('base64url');
export function digest(value:string, bytes:number):string|null {
  if (!/^[A-Za-z0-9_-]+$/.test(value)) return null;
  const decoded = Buffer.from(value, 'base64url');
  if (decoded.length !== bytes || decoded.toString('base64url') !== value) return null;
  return createHash('sha256').update(decoded).digest('hex');
}
export class Store {
  db:DatabaseSync;
  constructor(path:string) {
    if (path !== ':memory:') { const fd = openSync(path, 'a', 0o600); closeSync(fd); }
    this.db = new DatabaseSync(path);
    this.db.exec('PRAGMA busy_timeout=5000; PRAGMA journal_mode=WAL;');
    const version = this.db.prepare('PRAGMA user_version').get() as { user_version:number };
    if (version.user_version > 3) throw new Error('Unsupported database version');
    if (version.user_version === 0) this.db.exec(`BEGIN IMMEDIATE;
      CREATE TABLE games (id TEXT PRIMARY KEY, white TEXT NOT NULL, black TEXT, data TEXT, removed INTEGER NOT NULL DEFAULT 0, invite TEXT, expires INTEGER, claimInvite TEXT);
      CREATE TABLE receipts (game TEXT NOT NULL, seat TEXT NOT NULL, actionId TEXT NOT NULL, payload TEXT NOT NULL, revision INTEGER NOT NULL, PRIMARY KEY(game, seat, actionId));
      PRAGMA user_version=1; COMMIT;`);
    if (version.user_version <= 1) this.db.exec(`BEGIN IMMEDIATE;
      CREATE TABLE matchmaking (game TEXT PRIMARY KEY, created INTEGER NOT NULL, deadline INTEGER NOT NULL, creator TEXT NOT NULL, reason TEXT);
      CREATE TABLE installations (installation TEXT PRIMARY KEY, game TEXT NOT NULL, seat TEXT NOT NULL, UNIQUE(game,seat));
      CREATE TABLE joins (installation TEXT NOT NULL, joinId TEXT NOT NULL, credential TEXT NOT NULL, game TEXT NOT NULL, seat TEXT NOT NULL, PRIMARY KEY(installation,joinId));
      CREATE TABLE cancellations (game TEXT NOT NULL, seat TEXT NOT NULL, cancelId TEXT NOT NULL, outcome TEXT NOT NULL, PRIMARY KEY(game,seat,cancelId));
      PRAGMA user_version=2; COMMIT;`);
    if (version.user_version <= 2) this.db.exec(`BEGIN IMMEDIATE;
      UPDATE games SET removed=1, data=NULL, invite=NULL, expires=NULL
      WHERE removed=0 AND black IS NULL AND white<>''
        AND json_extract(data,'$.state')='waiting'
        AND NOT EXISTS (SELECT 1 FROM matchmaking WHERE matchmaking.game=games.id);
      PRAGMA user_version=3; COMMIT;`);
  }
  transaction<T>(f:()=>T):T { this.db.exec('BEGIN IMMEDIATE'); try { const r=f(); this.db.exec('COMMIT'); return r; } catch(e) { this.db.exec('ROLLBACK'); throw e; } }
  get(id:string):Row|undefined { return this.db.prepare('SELECT * FROM games WHERE id = ?').get(id) as Row|undefined; }
  save(g:State) { this.db.prepare('UPDATE games SET data=? WHERE id=?').run(JSON.stringify(g),g.id); }
  provision(preassigned:boolean) {
    if (!preassigned) throw new Error('Invite-only provisioning is no longer supported');
    return this.transaction(()=>{
      if (this.db.prepare('SELECT id FROM games WHERE removed=0').get()) throw new Error('An active game already exists; reset it first');
      const id=randomUUID(), white=secret(32), black=preassigned?secret(32):undefined;
      const state:State={id,revision:0,state:preassigned?'playing':'waiting',fen:preassigned?new Chess().fen():null,captures:{white:[],black:[]},stake:1,nextDoubler:null,pendingDouble:null,result:null,pendingAutomatic:null,automaticOutcome:null,milestones:freshMilestones()};
      this.db.prepare('INSERT INTO games (id,white,black,data) VALUES (?,?,?,?)').run(id,digest(white,32)!,black?digest(black,32):null,JSON.stringify(state));
      return {id,white,...(black?{black}:{})};
    });
  }
  reset(id:string) {
    this.transaction(()=>{
      const row=this.get(id); if(!row || row.removed) throw new Error('No active game with that ID');
      this.db.prepare('UPDATE games SET removed=1, data=NULL, invite=NULL, expires=NULL WHERE id=?').run(id);
      this.db.prepare('DELETE FROM receipts WHERE game=?').run(id);
    });
  }
  close() { this.db.close(); }
}
const kinds:Record<string,string> = {p:'pawn',n:'knight',b:'bishop',r:'rook',q:'queen'};
// The seat's own answer only: the opponent's slot and any revealing outcome never leave the store's private state.
const seatDecision = (pending:PendingAutomatic|null|undefined, seat:Color) => pending ? {decisionId:pending.decisionId,currentStake:pending.currentStake,proposedStake:pending.proposedStake,yourAnswer:pending.answers[seat]} : null;
export function snapshot(g:State, seat:Color) {
  const chess = g.fen ? new Chess(g.fen) : null;
  const legalMoves = chess && g.state==='playing' && chess.turn()===(seat==='white'?'w':'b') ? chess.moves({verbose:true}).map(m=>({from:m.from,to:m.to,...(m.promotion?{promotion:kinds[m.promotion]}:{})})) : [];
  return {id:g.id,revision:g.revision,state:g.state,fen:g.fen,inCheck:chess?chess.isCheck():null,captures:g.captures,stake:g.stake,nextDoubler:g.nextDoubler,pendingDouble:g.pendingDouble,result:g.result,legalMoves,pendingAutomatic:seatDecision(g.pendingAutomatic,seat),automaticOutcome:g.automaticOutcome??null};
}
