import Fastify, { type FastifyInstance } from 'fastify';
import { Chess, type Square } from 'chess.js';
import { randomInt, randomUUID } from 'node:crypto';
import { Store, digest, snapshot, type AutomaticOutcome, type Color, type State } from './store.js';
import { params, responses } from './schemas.js';
import { freshMilestones, spendMilestone } from './milestones.js';

type Action = {actionId:string;expectedRevision:number;kind:string;from?:string;to?:string;promotion?:string;decisionId?:string;answer?:string};
const promotion:Record<string,string>={queen:'q',rook:'r',bishop:'b',knight:'n'};
const pieces:Record<string,string>={p:'pawn',n:'knight',b:'bishop',r:'rook',q:'queen'};
const base={actionId:{type:'string',pattern:'^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$'},expectedRevision:{type:'integer',minimum:0}};
const actionSchema={oneOf:[{type:'object',additionalProperties:false,required:['actionId','expectedRevision','kind','from','to'],properties:{...base,kind:{const:'move'},from:{type:'string',pattern:'^[a-h][1-8]$'},to:{type:'string',pattern:'^[a-h][1-8]$'},promotion:{type:'string',enum:Object.keys(promotion)}}},{type:'object',additionalProperties:false,required:['actionId','expectedRevision','kind','decisionId','answer'],properties:{...base,kind:{const:'answerAutomatic'},decisionId:base.actionId,answer:{type:'string',enum:['continue','stop']}}},...['offerDouble','take','decline','resign'].map(kind=>({type:'object',additionalProperties:false,required:['actionId','expectedRevision','kind'],properties:{...base,kind:{const:kind}}}))]};
function insufficientMaterial(chess:Chess):boolean {
  const material=chess.board().flatMap((row,y)=>row.flatMap((piece,x)=>piece && piece.type!=='k'?[{type:piece.type,color:(x+y)%2}]:[]));
  return material.length===0 || (material.length===1 && ['b','n'].includes(material[0].type)) || (material.length>0 && material.every(p=>p.type==='b' && p.color===material[0].color));
}
const canonical=(a:Action)=>JSON.stringify({actionId:a.actionId,expectedRevision:a.expectedRevision,kind:a.kind,...(a.kind==='move'?{from:a.from,to:a.to,...(a.promotion?{promotion:a.promotion}:{})}:{}),...(a.kind==='answerAutomatic'?{decisionId:a.decisionId,answer:a.answer}:{})});
// Both slots filled: commit both choices with twice the stake, the sole continuing seat's old stake, or the both-stop draw.
function resolveAutomatic(g:State,answers:Record<Color,'continue'|'stop'>):void {
  const decision=g.pendingAutomatic!,[white,black]=[answers.white,answers.black];
  const outcome:AutomaticOutcome['outcome']=white==='continue'?(black==='continue'?'bothContinued':'whiteContinued'):(black==='continue'?'blackContinued':'bothStopped');
  g.pendingAutomatic=null;
  g.automaticOutcome={decisionId:decision.decisionId,currentStake:decision.currentStake,proposedStake:decision.proposedStake,choices:{white,black},outcome};
  if(outcome==='bothContinued') {g.state='playing';g.stake=decision.proposedStake;return;}
  g.state='finished';
  if(outcome==='bothStopped') {g.result={winner:null,reason:'bothStopped',awardHalfPoints:{white:decision.currentStake,black:decision.currentStake}};return;}
  const winner:Color=outcome==='whiteContinued'?'white':'black';
  g.result={winner,reason:'opponentStopped',awardHalfPoints:{white:winner==='white'?decision.currentStake*2:0,black:winner==='black'?decision.currentStake*2:0}};
}
export function createServer(path = ':memory:', now:()=>number = Date.now, tls?:{key:Buffer;cert:Buffer}) {
  const store=new Store(path);
  const options = { logger:false, ajv:{customOptions:{removeAdditional:false,coerceTypes:false}} };
  const app:FastifyInstance = tls ? Fastify({...options,https:tls}) as unknown as FastifyInstance : Fastify(options);
  app.setErrorHandler((error,_request,reply)=>{const clientError = typeof error === 'object' && error !== null && (('validation' in error && !!error.validation) || ('statusCode' in error && typeof error.statusCode === 'number' && error.statusCode >= 400 && error.statusCode < 500)); reply.code(clientError?400:500).send({error:clientError?'invalidRequest':'internalError'});});
  app.addHook('onSend', async (_request, reply, payload) => { reply.header('Cache-Control', 'no-store'); return payload; });
  app.addHook('onClose', async () => { store.close(); });
  function auth(id:string, authorization:string|undefined) {
    const token=/^Bearer ([A-Za-z0-9_-]+)$/.exec(authorization ?? '')?.[1] ?? '';
    const hash=digest(token,32), row=store.get(id);
    const seat:Color|null=hash && row && hash===row.white?'white':hash && row && hash===row.black?'black':null;
    return seat && row ? {seat,row} : null;
  }
  function expire() {
    store.db.prepare(`UPDATE matchmaking SET reason='gameExpired' WHERE reason IS NULL AND deadline<=? AND game IN (SELECT id FROM games WHERE removed=0 AND (white='' OR black IS NULL))`).run(now());
    store.db.exec(`UPDATE games SET removed=1, data=NULL WHERE id IN (SELECT game FROM matchmaking WHERE reason='gameExpired') AND removed=0`);
  }
  function removal(id:string) { const m=store.db.prepare('SELECT reason FROM matchmaking WHERE game=?').get(id) as {reason:string|null}|undefined; return m?.reason ?? 'gameRemoved'; }
  app.get<{Params:{id:string}}>('/v1/games/:id', {schema:{params,response:responses('SeatGame')}}, async (request, reply) => {
    const result=store.transaction(()=>{ expire(); const identity=auth(request.params.id,request.headers.authorization);
      if (!identity) return {status:401,body:{error:'invalidCredential'}};
      if (identity.row.removed) return {status:410,body:{error:removal(identity.row.id)}};
      return {status:200,body:{seat:identity.seat,game:snapshot(JSON.parse(identity.row.data!) as State,identity.seat)}};
    });
    return reply.code(result.status).send(result.body);
  });
  app.post<{Body:{joinId:string;credential:string}}>('/v1/matchmaking/joins',{schema:{body:{type:'object',additionalProperties:false,required:['joinId','credential'],properties:{joinId:base.actionId,credential:{type:'string'}}},response:responses('SeatGame')}},async(request,reply)=>{
    const token=/^Bearer ([A-Za-z0-9_-]+)$/.exec(request.headers.authorization ?? '')?.[1] ?? '';
    const installation=digest(token,32), credential=digest(request.body.credential,32);
    if(!installation || !credential || installation===credential) return reply.code(401).send({error:'invalidCredential'});
    const result=store.transaction(()=>{
      expire();
      const old=store.db.prepare('SELECT * FROM joins WHERE installation=? AND joinId=?').get(installation,request.body.joinId) as {credential:string;game:string;seat:Color}|undefined;
      if(old) {
        if(old.credential!==credential) return {status:409,body:{error:'actionIdReused'}};
        const row=store.get(old.game)!;
        if(row.removed) return {status:410,body:{error:removal(row.id)}};
        return {status:200,body:{seat:old.seat,game:snapshot(JSON.parse(row.data!) as State,old.seat)}};
      }
      const active=store.db.prepare('SELECT game FROM installations WHERE installation=?').get(installation) as {game:string}|undefined;
      if(active) { const row=store.get(active.game)!; if(!row.removed && (JSON.parse(row.data!) as State).state!=='finished') return {status:409,body:{error:'activeGame'}}; }
      if(store.db.prepare('SELECT id FROM games WHERE white=? OR black=?').get(credential,credential)) return {status:409,body:{error:'credentialReused'}};
      const waiting=store.db.prepare('SELECT games.* FROM games JOIN matchmaking ON games.id=matchmaking.game WHERE games.removed=0 AND matchmaking.deadline>? AND (games.white=\'\' OR games.black IS NULL) ORDER BY matchmaking.created, games.rowid LIMIT 1').get(now()) as import('./store.js').Row|undefined;
      let seat:Color, game:State;
      if(waiting) {
        seat=waiting.white===''?'white':'black'; game=JSON.parse(waiting.data!) as State; game.state='playing';game.revision++;
        store.db.prepare(`UPDATE games SET ${seat}=?, data=? WHERE id=?`).run(credential,JSON.stringify(game),game.id);
      } else {
        seat=randomInt(2)===0?'white':'black';const id=randomUUID();
        game={id,revision:0,state:'waiting',fen:new Chess().fen(),captures:{white:[],black:[]},stake:1,nextDoubler:null,pendingDouble:null,result:null,pendingAutomatic:null,automaticOutcome:null,milestones:freshMilestones()};
        store.db.prepare('INSERT INTO games (id,white,black,data) VALUES (?,?,?,?)').run(id,seat==='white'?credential:'',seat==='black'?credential:null,JSON.stringify(game));
        store.db.prepare('INSERT INTO matchmaking (game,created,deadline,creator) VALUES (?,?,?,?)').run(id,now(),now()+86400000,seat);
      }
      store.db.prepare('INSERT INTO installations VALUES (?,?,?) ON CONFLICT(installation) DO UPDATE SET game=excluded.game,seat=excluded.seat').run(installation,game.id,seat);
      store.db.prepare('INSERT INTO joins VALUES (?,?,?,?,?)').run(installation,request.body.joinId,credential,game.id,seat);
      return {status:200,body:{seat,game:snapshot(game,seat)}};
    });
    return reply.code(result.status).send(result.body);
  });
  app.post<{Params:{id:string};Body:{installation:string}}>('/v1/games/:id/associate',{schema:{params,body:{type:'object',additionalProperties:false,required:['installation'],properties:{installation:{type:'string'}}},response:responses('SeatGame')}},async(request,reply)=>{
    const installation=digest(request.body.installation,32);
    if(!installation) return reply.code(401).send({error:'invalidCredential'});
    const result=store.transaction(()=>{
      expire();const identity=auth(request.params.id,request.headers.authorization);
      if(!identity) return {status:401,body:{error:'invalidCredential'}};
      const {row,seat}=identity;
      if(row.removed) return {status:410,body:{error:removal(row.id)}};
      if(installation===row.white || installation===row.black) return {status:401,body:{error:'invalidCredential'}};
      const owner=store.db.prepare('SELECT installation FROM installations WHERE game=? AND seat=?').get(row.id,seat) as {installation:string}|undefined;
      if(owner && owner.installation!==installation) return {status:409,body:{error:'seatAssociated'}};
      const current=store.db.prepare('SELECT game,seat FROM installations WHERE installation=?').get(installation) as {game:string;seat:Color}|undefined;
      if(current && (current.game!==row.id || current.seat!==seat)) {
        const existing=store.get(current.game)!;
        if(!existing.removed && (JSON.parse(existing.data!) as State).state!=='finished') return {status:409,body:{error:'activeGame'}};
      }
      store.db.prepare('INSERT INTO installations VALUES (?,?,?) ON CONFLICT(installation) DO UPDATE SET game=excluded.game,seat=excluded.seat').run(installation,row.id,seat);
      return {status:200,body:{seat,game:snapshot(JSON.parse(row.data!) as State,seat)}};
    });
    return reply.code(result.status).send(result.body);
  });
  app.post<{Params:{id:string};Body:{cancelId:string}}>('/v1/games/:id/cancel-waiting',{schema:{params,body:{type:'object',additionalProperties:false,required:['cancelId'],properties:{cancelId:base.actionId}},response:responses('Cancellation')}},async(request,reply)=>{
    const result=store.transaction(()=>{
      expire();const identity=auth(request.params.id,request.headers.authorization);
      if(!identity) return {status:401,body:{error:'invalidCredential'}};
      const {seat,row}=identity;
      const receipt=store.db.prepare('SELECT outcome FROM cancellations WHERE game=? AND seat=? AND cancelId=?').get(row.id,seat,request.body.cancelId) as {outcome:string}|undefined;
      if(receipt?.outcome==='cancelled') return {status:200,body:{outcome:'cancelled'}};
      if(row.removed) return {status:410,body:{error:removal(row.id)}};
      const game=JSON.parse(row.data!) as State;
      if(receipt?.outcome==='matched') return {status:200,body:{outcome:'matched',seat,game:snapshot(game,seat)}};
      const m=store.db.prepare('SELECT creator FROM matchmaking WHERE game=?').get(row.id) as {creator:Color}|undefined;
      const legacyCreator=!m && seat==='white' && (game.state==='waiting' || row.claimInvite!==null);
      if(m ? m.creator!==seat : !legacyCreator) return {status:422,body:{error:'actionNotAllowed'}};
      const outcome=game.state==='waiting'?'cancelled':'matched';
      if(outcome==='cancelled') {
        if(m) store.db.prepare("UPDATE matchmaking SET reason='gameCancelled' WHERE game=?").run(row.id);
        else store.db.prepare("INSERT INTO matchmaking (game,created,deadline,creator,reason) VALUES (?,0,0,'white','gameCancelled')").run(row.id);
        store.db.prepare('UPDATE games SET removed=1,data=NULL,invite=NULL,expires=NULL WHERE id=?').run(row.id);
      }
      store.db.prepare('INSERT INTO cancellations VALUES (?,?,?,?)').run(row.id,seat,request.body.cancelId,outcome);
      return outcome==='cancelled'?{status:200,body:{outcome}}:{status:200,body:{outcome,seat,game:snapshot(game,seat)}};
    });
    return reply.code(result.status).send(result.body);
  });
  const failures:number[]=[];
  app.post<{Body:{invite:string}}>('/v1/game-joins',{schema:{body:{type:'object',additionalProperties:false,required:['invite'],properties:{invite:{type:'string'}}},response:responses('SeatGame')}},async(request,reply)=>{
    const token=/^Bearer ([A-Za-z0-9_-]+)$/.exec(request.headers.authorization ?? '')?.[1] ?? '';
    const credential=digest(token,32);
    if(!credential) return reply.code(401).send({error:'invalidCredential'});
    const invite=digest(request.body.invite.trim(),16);
    const outcome=store.transaction(()=>{
      if(invite) {
        const accepted=store.db.prepare('SELECT * FROM games WHERE claimInvite=? AND black=?').get(invite,credential) as import('./store.js').Row|undefined;
        if(accepted) return accepted.removed ? {status:410,body:{error:'gameRemoved'}} : {status:200,body:{seat:'black',game:snapshot(JSON.parse(accepted.data!) as State,'black')}};
      }
      while(failures.length && failures[0] <= now()-60000) failures.shift();
      if(failures.length>=10) return {status:429,body:{error:'tryLater'}};
      failures.push(now()); return {status:403,body:{error:'inviteUnavailable'}};
    });
    return reply.code(outcome.status).send(outcome.body);
  });
  app.post<{Params:{id:string};Body:Action}>('/v1/games/:id/actions',{schema:{params,body:actionSchema,response:responses('AcceptedAction')}},async(request,reply)=>{
    const outcome=store.transaction(()=>{
      expire();
      const identity=auth(request.params.id,request.headers.authorization);
      if(!identity) return {status:401,body:{error:'invalidCredential'}};
      const {seat,row}=identity;
      if(row.removed) return {status:410,body:{error:removal(row.id)}};
      const g=JSON.parse(row.data!) as State, a=request.body, payload=canonical(a);
      const receipt=store.db.prepare('SELECT payload,revision FROM receipts WHERE game=? AND seat=? AND actionId=?').get(g.id,seat,a.actionId) as {payload:string;revision:number}|undefined;
      if(receipt) return receipt.payload===payload ? {status:200,body:{seat,acceptedRevision:receipt.revision,game:snapshot(g,seat)}} : {status:409,body:{error:'actionIdReused'}};
      // An answer is bound to its own decision: a live decision accepts a stale revision, and any other decision id is rejected.
      if(a.kind==='answerAutomatic') {
        if(g.state!=='awaitingAutomatic' || g.pendingAutomatic?.decisionId!==a.decisionId) return {status:409,body:{error:'staleRevision'}};
      } else if(g.revision!==a.expectedRevision) return {status:409,body:{error:'staleRevision'}};
      if (!g.fen) return {status:422,body:{error:'actionNotAllowed'}};
      const chess=new Chess(g.fen), turn=chess.turn()==='w'?'white':'black';
      const other:Color=seat==='white'?'black':'white';
      if (g.state==='awaitingDouble' && (a.kind==='take'||a.kind==='decline') && g.pendingDouble?.responder===seat) {
        const offerer=g.pendingDouble.offerer; g.pendingDouble=null;
        if(a.kind==='take') { g.stake*=2; g.nextDoubler=seat; g.state='playing'; }
        else { g.state='finished'; g.result={winner:offerer,reason:'doubleDeclined',awardHalfPoints:{white:offerer==='white'?g.stake*2:0,black:offerer==='black'?g.stake*2:0}}; }
      } else if(g.state==='playing' && seat===turn && a.kind==='offerDouble' && g.stake<64 && (!g.nextDoubler || g.nextDoubler===seat)) {
        g.state='awaitingDouble'; g.pendingDouble={offerer:seat,responder:other};
      } else if(g.state==='playing' && seat===turn && a.kind==='resign') {
        g.state='finished'; g.result={winner:other,reason:'resignation',awardHalfPoints:{white:other==='white'?g.stake*2:0,black:other==='black'?g.stake*2:0}};
      } else if(g.state==='awaitingAutomatic' && a.kind==='answerAutomatic') {
        const decision=g.pendingAutomatic!;
        if(decision.answers[seat]) return {status:422,body:{error:'actionNotAllowed'}};
        decision.answers[seat]=a.answer as 'continue'|'stop';
        if(decision.answers.white && decision.answers.black) resolveAutomatic(g,decision.answers as Record<Color,'continue'|'stop'>);
      } else if(g.state==='playing' && seat===turn && a.kind==='move') {
        const selected=chess.moves({verbose:true}).find(m=>m.from===a.from && m.to===a.to && (m.promotion??null)===(a.promotion?promotion[a.promotion]:null));
        if(!selected) return {status:422,body:{error:'actionNotAllowed'}};
        const moved=chess.move({from:a.from as Square,to:a.to as Square,...(a.promotion?{promotion:promotion[a.promotion]}:{})});
        if(moved.captured) g.captures[seat].push(pieces[moved.captured]);
        g.fen=chess.fen();
        if(chess.isCheckmate()) { g.state='finished'; g.result={winner:seat,reason:'checkmate',awardHalfPoints:{white:seat==='white'?g.stake*2:0,black:seat==='black'?g.stake*2:0}}; }
        else if(chess.isStalemate() || insufficientMaterial(chess)) { g.state='finished'; g.result={winner:null,reason:chess.isStalemate()?'stalemate':'insufficientMaterial',awardHalfPoints:{white:g.stake,black:g.stake}}; }
        else if(g.stake<64 && spendMilestone(g.milestones,chess)) { g.state='awaitingAutomatic'; g.automaticOutcome=null; g.pendingAutomatic={decisionId:randomUUID(),currentStake:g.stake,proposedStake:g.stake*2,answers:{white:null,black:null}}; }
      } else return {status:422,body:{error:'actionNotAllowed'}};
      g.revision++;
      store.save(g); store.db.prepare('INSERT INTO receipts VALUES (?,?,?,?,?)').run(g.id,seat,a.actionId,payload,g.revision);
      return {status:200,body:{seat,acceptedRevision:g.revision,game:snapshot(g,seat)}};
    });
    return reply.code(outcome.status).send(outcome.body);
  });
  return app;
}
