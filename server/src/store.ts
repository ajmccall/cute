import { DatabaseSync } from 'node:sqlite';
import { createHash, randomBytes, randomInt, randomUUID } from 'node:crypto';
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
export const pieces:Record<string,string> = {p:'pawn',n:'knight',b:'bishop',r:'rook',q:'queen'};
export type ErrorCode = 'invalidCredential'|'inviteUnavailable'|'actionIdReused'|'activeGame'|'credentialReused'|'seatAssociated'|'staleRevision'|'gameRemoved'|'gameExpired'|'gameCancelled'|'actionNotAllowed'|'tryLater';
const failure=(error:ErrorCode)=>({error});
const parse=(row:Row)=>JSON.parse(row.data!) as State;
export class Store {
  private readonly db:DatabaseSync;
  constructor(path:string, private readonly now:()=>number = Date.now) {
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
  private transaction<T>(f:()=>T):T { this.db.exec('BEGIN IMMEDIATE'); try { const r=f(); this.db.exec('COMMIT'); return r; } catch(e) { this.db.exec('ROLLBACK'); throw e; } }
  private get(id:string):Row|undefined { return this.db.prepare('SELECT * FROM games WHERE id = ?').get(id) as Row|undefined; }
  private identify(id:string, seatCredential:string) {
    const hash=digest(seatCredential,32), row=this.get(id);
    const seat:Color|null=hash && row && hash===row.white?'white':hash && row && hash===row.black?'black':null;
    return seat && row ? {seat,row} : null;
  }
  private expire() {
    this.db.prepare(`UPDATE matchmaking SET reason='gameExpired' WHERE reason IS NULL AND deadline<=? AND game IN (SELECT id FROM games WHERE removed=0 AND (white='' OR black IS NULL))`).run(this.now());
    this.db.exec(`UPDATE games SET removed=1, data=NULL WHERE id IN (SELECT game FROM matchmaking WHERE reason='gameExpired') AND removed=0`);
  }
  private removal(id:string) { const m=this.db.prepare('SELECT reason FROM matchmaking WHERE game=?').get(id) as {reason:string|null}|undefined; return (m?.reason ?? 'gameRemoved') as ErrorCode; }
  private install(installation:string, game:string, seat:Color) { this.db.prepare('INSERT INTO installations VALUES (?,?,?) ON CONFLICT(installation) DO UPDATE SET game=excluded.game,seat=excluded.seat').run(installation,game,seat); }
  private isActive(game:string) { const row=this.get(game)!; return !row.removed && parse(row).state!=='finished'; }
  read(id:string, seatCredential:string) {
    return this.transaction(()=>{
      this.expire(); const identity=this.identify(id,seatCredential);
      if (!identity) return failure('invalidCredential');
      if (identity.row.removed) return failure(this.removal(identity.row.id));
      return {seat:identity.seat,game:snapshot(parse(identity.row),identity.seat)};
    });
  }
  join(installationSecret:string, joinId:string, seatCredential:string) {
    const installation=digest(installationSecret,32), credential=digest(seatCredential,32);
    if(!installation || !credential || installation===credential) return failure('invalidCredential');
    return this.transaction(()=>{
      this.expire();
      const old=this.db.prepare('SELECT * FROM joins WHERE installation=? AND joinId=?').get(installation,joinId) as {credential:string;game:string;seat:Color}|undefined;
      if(old) {
        if(old.credential!==credential) return failure('actionIdReused');
        const row=this.get(old.game)!;
        if(row.removed) return failure(this.removal(row.id));
        return {seat:old.seat,game:snapshot(parse(row),old.seat)};
      }
      const active=this.db.prepare('SELECT game FROM installations WHERE installation=?').get(installation) as {game:string}|undefined;
      if(active && this.isActive(active.game)) return failure('activeGame');
      if(this.db.prepare('SELECT id FROM games WHERE white=? OR black=?').get(credential,credential)) return failure('credentialReused');
      const waiting=this.db.prepare('SELECT games.* FROM games JOIN matchmaking ON games.id=matchmaking.game WHERE games.removed=0 AND matchmaking.deadline>? AND (games.white=\'\' OR games.black IS NULL) ORDER BY matchmaking.created, games.rowid LIMIT 1').get(this.now()) as Row|undefined;
      let seat:Color, game:State;
      if(waiting) {
        seat=waiting.white===''?'white':'black'; game=parse(waiting); game.state='playing';game.revision++;
        this.db.prepare(`UPDATE games SET ${seat}=?, data=? WHERE id=?`).run(credential,JSON.stringify(game),game.id);
      } else {
        seat=randomInt(2)===0?'white':'black';const id=randomUUID();
        game={id,revision:0,state:'waiting',fen:new Chess().fen(),captures:{white:[],black:[]},stake:1,nextDoubler:null,pendingDouble:null,result:null,pendingAutomatic:null,automaticOutcome:null,milestones:freshMilestones()};
        this.db.prepare('INSERT INTO games (id,white,black,data) VALUES (?,?,?,?)').run(id,seat==='white'?credential:'',seat==='black'?credential:null,JSON.stringify(game));
        this.db.prepare('INSERT INTO matchmaking (game,created,deadline,creator) VALUES (?,?,?,?)').run(id,this.now(),this.now()+86400000,seat);
      }
      this.install(installation,game.id,seat);
      this.db.prepare('INSERT INTO joins VALUES (?,?,?,?,?)').run(installation,joinId,credential,game.id,seat);
      return {seat,game:snapshot(game,seat)};
    });
  }
  associate(id:string, seatCredential:string, installationSecret:string) {
    const installation=digest(installationSecret,32);
    if(!installation) return failure('invalidCredential');
    return this.transaction(()=>{
      this.expire(); const identity=this.identify(id,seatCredential);
      if(!identity) return failure('invalidCredential');
      const {row,seat}=identity;
      if(row.removed) return failure(this.removal(row.id));
      if(installation===row.white || installation===row.black) return failure('invalidCredential');
      const owner=this.db.prepare('SELECT installation FROM installations WHERE game=? AND seat=?').get(row.id,seat) as {installation:string}|undefined;
      if(owner && owner.installation!==installation) return failure('seatAssociated');
      const current=this.db.prepare('SELECT game,seat FROM installations WHERE installation=?').get(installation) as {game:string;seat:Color}|undefined;
      if(current && (current.game!==row.id || current.seat!==seat) && this.isActive(current.game)) return failure('activeGame');
      this.install(installation,row.id,seat);
      return {seat,game:snapshot(parse(row),seat)};
    });
  }
  cancelWaiting(id:string, seatCredential:string, cancelId:string) {
    return this.transaction(()=>{
      this.expire(); const identity=this.identify(id,seatCredential);
      if(!identity) return failure('invalidCredential');
      const {seat,row}=identity;
      const receipt=this.db.prepare('SELECT outcome FROM cancellations WHERE game=? AND seat=? AND cancelId=?').get(row.id,seat,cancelId) as {outcome:string}|undefined;
      if(receipt?.outcome==='cancelled') return {outcome:'cancelled'};
      if(row.removed) return failure(this.removal(row.id));
      const game=parse(row);
      if(receipt?.outcome==='matched') return {outcome:'matched',seat,game:snapshot(game,seat)};
      const m=this.db.prepare('SELECT creator FROM matchmaking WHERE game=?').get(row.id) as {creator:Color}|undefined;
      const legacyCreator=!m && seat==='white' && (game.state==='waiting' || row.claimInvite!==null);
      if(m ? m.creator!==seat : !legacyCreator) return failure('actionNotAllowed');
      const outcome=game.state==='waiting'?'cancelled':'matched';
      if(outcome==='cancelled') {
        if(m) this.db.prepare("UPDATE matchmaking SET reason='gameCancelled' WHERE game=?").run(row.id);
        else this.db.prepare("INSERT INTO matchmaking (game,created,deadline,creator,reason) VALUES (?,0,0,'white','gameCancelled')").run(row.id);
        this.db.prepare('UPDATE games SET removed=1,data=NULL,invite=NULL,expires=NULL WHERE id=?').run(row.id);
      }
      this.db.prepare('INSERT INTO cancellations VALUES (?,?,?,?)').run(row.id,seat,cancelId,outcome);
      return outcome==='cancelled'?{outcome}:{outcome,seat,game:snapshot(game,seat)};
    });
  }
  acceptedClaim(seatCredential:string, invite:string) {
    const credential=digest(seatCredential,32);
    if(!credential) return failure('invalidCredential');
    const hash=digest(invite.trim(),16); if(!hash) return undefined;
    const accepted=this.db.prepare('SELECT * FROM games WHERE claimInvite=? AND black=?').get(hash,credential) as Row|undefined;
    if(!accepted) return undefined;
    return accepted.removed ? failure('gameRemoved') : {seat:'black' as const,game:snapshot(parse(accepted),'black')};
  }
  act(id:string, seatCredential:string, actionId:string, payload:string, apply:(game:State, seat:Color)=>ErrorCode|undefined) {
    return this.transaction(()=>{
      this.expire(); const identity=this.identify(id,seatCredential);
      if(!identity) return failure('invalidCredential');
      const {seat,row}=identity;
      if(row.removed) return failure(this.removal(row.id));
      const g=parse(row);
      const receipt=this.db.prepare('SELECT payload,revision FROM receipts WHERE game=? AND seat=? AND actionId=?').get(g.id,seat,actionId) as {payload:string;revision:number}|undefined;
      if(receipt) return receipt.payload===payload ? {seat,acceptedRevision:receipt.revision,game:snapshot(g,seat)} : failure('actionIdReused');
      const error=apply(g,seat); if(error) return failure(error);
      g.revision++;
      this.db.prepare('UPDATE games SET data=? WHERE id=?').run(JSON.stringify(g),g.id);
      this.db.prepare('INSERT INTO receipts VALUES (?,?,?,?,?)').run(g.id,seat,actionId,payload,g.revision);
      return {seat,acceptedRevision:g.revision,game:snapshot(g,seat)};
    });
  }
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
// The seat's own answer only: the opponent's slot and any revealing outcome never leave the store's private state.
const seatDecision = (pending:PendingAutomatic|null|undefined, seat:Color) => pending ? {decisionId:pending.decisionId,currentStake:pending.currentStake,proposedStake:pending.proposedStake,yourAnswer:pending.answers[seat]} : null;
export function snapshot(g:State, seat:Color) {
  const chess = g.fen ? new Chess(g.fen) : null;
  const legalMoves = chess && g.state==='playing' && chess.turn()===(seat==='white'?'w':'b') ? chess.moves({verbose:true}).map(m=>({from:m.from,to:m.to,...(m.promotion?{promotion:pieces[m.promotion]}:{})})) : [];
  return {id:g.id,revision:g.revision,state:g.state,fen:g.fen,inCheck:chess?chess.isCheck():null,captures:g.captures,stake:g.stake,nextDoubler:g.nextDoubler,pendingDouble:g.pendingDouble,result:g.result,legalMoves,pendingAutomatic:seatDecision(g.pendingAutomatic,seat),automaticOutcome:g.automaticOutcome??null};
}
