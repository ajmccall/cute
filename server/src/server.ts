import Fastify, { type FastifyInstance } from 'fastify';
import { Chess, type Square } from 'chess.js';
import { Store, digest, snapshot, type Color, type State } from './store.js';
import { params, responses } from './schemas.js';

type Action = {actionId:string;expectedRevision:number;kind:string;from?:string;to?:string;promotion?:string};
const promotion:Record<string,string>={queen:'q',rook:'r',bishop:'b',knight:'n'};
const pieces:Record<string,string>={p:'pawn',n:'knight',b:'bishop',r:'rook',q:'queen'};
const base={actionId:{type:'string',pattern:'^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$'},expectedRevision:{type:'integer',minimum:0}};
const actionSchema={oneOf:[{type:'object',additionalProperties:false,required:['actionId','expectedRevision','kind','from','to'],properties:{...base,kind:{const:'move'},from:{type:'string',pattern:'^[a-h][1-8]$'},to:{type:'string',pattern:'^[a-h][1-8]$'},promotion:{type:'string',enum:Object.keys(promotion)}}},...['offerDouble','take','decline','resign'].map(kind=>({type:'object',additionalProperties:false,required:['actionId','expectedRevision','kind'],properties:{...base,kind:{const:kind}}}))]};
function insufficientMaterial(chess:Chess):boolean {
  const material=chess.board().flatMap((row,y)=>row.flatMap((piece,x)=>piece && piece.type!=='k'?[{type:piece.type,color:(x+y)%2}]:[]));
  return material.length===0 || (material.length===1 && ['b','n'].includes(material[0].type)) || (material.length>0 && material.every(p=>p.type==='b' && p.color===material[0].color));
}
const canonical=(a:Action)=>JSON.stringify({actionId:a.actionId,expectedRevision:a.expectedRevision,kind:a.kind,...(a.kind==='move'?{from:a.from,to:a.to,...(a.promotion?{promotion:a.promotion}:{})}:{})});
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
  app.get<{Params:{id:string}}>('/v1/games/:id', {schema:{params,response:responses('SeatGame')}}, async (request, reply) => {
    const identity=auth(request.params.id,request.headers.authorization);
    if (!identity) return reply.code(401).send({error:'invalidCredential'});
    if (identity.row.removed) return reply.code(410).send({error:'gameRemoved'});
    return {seat:identity.seat,game:snapshot(JSON.parse(identity.row.data!) as State,identity.seat)};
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
      const row=invite ? store.db.prepare('SELECT * FROM games WHERE invite=? AND removed=0 AND black IS NULL').get(invite) as import('./store.js').Row|undefined : undefined;
      if(!row || row.expires===null || row.expires<=now() || store.db.prepare('SELECT id FROM games WHERE white=? OR black=?').get(credential,credential)) { failures.push(now()); return {status:403,body:{error:'inviteUnavailable'}}; }
      const game=JSON.parse(row.data!) as State;
      game.state='playing'; game.fen=new Chess().fen(); game.revision++;
      store.db.prepare('UPDATE games SET black=?,claimInvite=?,invite=NULL,expires=NULL,data=? WHERE id=?').run(credential,invite,JSON.stringify(game),game.id);
      return {status:200,body:{seat:'black',game:snapshot(game,'black')}};
    });
    return reply.code(outcome.status).send(outcome.body);
  });
  app.post<{Params:{id:string};Body:Action}>('/v1/games/:id/actions',{schema:{params,body:actionSchema,response:responses('AcceptedAction')}},async(request,reply)=>{
    const outcome=store.transaction(()=>{
      const identity=auth(request.params.id,request.headers.authorization);
      if(!identity) return {status:401,body:{error:'invalidCredential'}};
      const {seat,row}=identity;
      if(row.removed) return {status:410,body:{error:'gameRemoved'}};
      const g=JSON.parse(row.data!) as State, a=request.body, payload=canonical(a);
      const receipt=store.db.prepare('SELECT payload,revision FROM receipts WHERE game=? AND seat=? AND actionId=?').get(g.id,seat,a.actionId) as {payload:string;revision:number}|undefined;
      if(receipt) return receipt.payload===payload ? {status:200,body:{seat,acceptedRevision:receipt.revision,game:snapshot(g,seat)}} : {status:409,body:{error:'actionIdReused'}};
      if(g.revision!==a.expectedRevision) return {status:409,body:{error:'staleRevision'}};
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
      } else if(g.state==='playing' && seat===turn && a.kind==='move') {
        const selected=chess.moves({verbose:true}).find(m=>m.from===a.from && m.to===a.to && (m.promotion??null)===(a.promotion?promotion[a.promotion]:null));
        if(!selected) return {status:422,body:{error:'actionNotAllowed'}};
        const moved=chess.move({from:a.from as Square,to:a.to as Square,...(a.promotion?{promotion:promotion[a.promotion]}:{})});
        if(moved.captured) g.captures[seat].push(pieces[moved.captured]);
        g.fen=chess.fen();
        if(chess.isCheckmate()) { g.state='finished'; g.result={winner:seat,reason:'checkmate',awardHalfPoints:{white:seat==='white'?g.stake*2:0,black:seat==='black'?g.stake*2:0}}; }
        else if(chess.isStalemate() || insufficientMaterial(chess)) { g.state='finished'; g.result={winner:null,reason:chess.isStalemate()?'stalemate':'insufficientMaterial',awardHalfPoints:{white:g.stake,black:g.stake}}; }
      } else return {status:422,body:{error:'actionNotAllowed'}};
      g.revision++;
      store.save(g); store.db.prepare('INSERT INTO receipts VALUES (?,?,?,?,?)').run(g.id,seat,a.actionId,payload,g.revision);
      return {status:200,body:{seat,acceptedRevision:g.revision,game:snapshot(g,seat)}};
    });
    return reply.code(outcome.status).send(outcome.body);
  });
  return app;
}
