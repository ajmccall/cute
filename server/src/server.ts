import Fastify, { type FastifyInstance, type FastifyReply } from 'fastify';
import { Chess, type Square } from 'chess.js';
import { randomUUID } from 'node:crypto';
import { Store, pieces, type Answer, type AutomaticOutcome, type Color, type ErrorCode, type State } from './store.js';
import { params, responses } from './schemas.js';
import { spendMilestone } from './milestones.js';

type Action = {actionId:string;expectedRevision:number;kind:string;from?:string;to?:string;promotion?:string;decisionId?:string;answer?:string};
const promotion:Record<string,string>={queen:'q',rook:'r',bishop:'b',knight:'n'};
const base={actionId:{type:'string',pattern:'^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$'},expectedRevision:{type:'integer',minimum:0}};
const actionSchema={oneOf:[{type:'object',additionalProperties:false,required:['actionId','expectedRevision','kind','from','to'],properties:{...base,kind:{const:'move'},from:{type:'string',pattern:'^[a-h][1-8]$'},to:{type:'string',pattern:'^[a-h][1-8]$'},promotion:{type:'string',enum:Object.keys(promotion)}}},{type:'object',additionalProperties:false,required:['actionId','expectedRevision','kind','decisionId','answer'],properties:{...base,kind:{const:'answerAutomatic'},decisionId:base.actionId,answer:{type:'string',enum:['continue','stop']}}},...['offerDouble','take','decline','resign'].map(kind=>({type:'object',additionalProperties:false,required:['actionId','expectedRevision','kind'],properties:{...base,kind:{const:kind}}}))]};
function insufficientMaterial(chess:Chess):boolean {
  const material=chess.board().flatMap((row,y)=>row.flatMap((piece,x)=>piece && piece.type!=='k'?[{type:piece.type,color:(x+y)%2}]:[]));
  return material.length===0 || (material.length===1 && ['b','n'].includes(material[0].type)) || (material.length>0 && material.every(p=>p.type==='b' && p.color===material[0].color));
}
const canonical=(a:Action)=>JSON.stringify({actionId:a.actionId,expectedRevision:a.expectedRevision,kind:a.kind,...(a.kind==='move'?{from:a.from,to:a.to,...(a.promotion?{promotion:a.promotion}:{})}:{}),...(a.kind==='answerAutomatic'?{decisionId:a.decisionId,answer:a.answer}:{})});
// Both slots filled: commit both choices with twice the stake, the sole continuing seat's old stake, or the both-stop draw.
function resolveAutomatic(g:State,answers:Record<Color,Answer>):void {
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
const statuses:Record<ErrorCode,number>={invalidCredential:401,inviteUnavailable:403,actionIdReused:409,activeGame:409,credentialReused:409,seatAssociated:409,staleRevision:409,gameRemoved:410,gameExpired:410,gameCancelled:410,actionNotAllowed:422,tryLater:429};
const send=(reply:FastifyReply, outcome:object)=>reply.code('error' in outcome ? statuses[outcome.error as ErrorCode] : 200).send(outcome);
const bearer=(authorization:string|undefined)=>/^Bearer ([A-Za-z0-9_-]+)$/.exec(authorization ?? '')?.[1] ?? '';
function play(g:State, seat:Color, a:Action):ErrorCode|undefined {
  // An answer is bound to its own decision: a live decision accepts a stale revision, and any other decision id is rejected.
  if (a.kind==='answerAutomatic') {
    if (g.state!=='awaitingAutomatic' || g.pendingAutomatic?.decisionId!==a.decisionId) return 'staleRevision';
  } else if(g.revision!==a.expectedRevision) return 'staleRevision';
  if (!g.fen) return 'actionNotAllowed';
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
    if(decision.answers[seat]) return 'actionNotAllowed';
    decision.answers[seat]=a.answer as Answer;
    if(decision.answers.white && decision.answers.black) resolveAutomatic(g,decision.answers as Record<Color,Answer>);
  } else if(g.state==='playing' && seat===turn && a.kind==='move') {
    const selected=chess.moves({verbose:true}).find(m=>m.from===a.from && m.to===a.to && (m.promotion??null)===(a.promotion?promotion[a.promotion]:null));
    if(!selected) return 'actionNotAllowed';
    const moved=chess.move({from:a.from as Square,to:a.to as Square,...(a.promotion?{promotion:promotion[a.promotion]}:{})});
    if(moved.captured) g.captures[seat].push(pieces[moved.captured]);
    g.fen=chess.fen();
    if(chess.isCheckmate()) { g.state='finished'; g.result={winner:seat,reason:'checkmate',awardHalfPoints:{white:seat==='white'?g.stake*2:0,black:seat==='black'?g.stake*2:0}}; }
    else if(chess.isStalemate() || insufficientMaterial(chess)) { g.state='finished'; g.result={winner:null,reason:chess.isStalemate()?'stalemate':'insufficientMaterial',awardHalfPoints:{white:g.stake,black:g.stake}}; }
    else if(g.stake<64 && spendMilestone(g.milestones,chess)) { g.state='awaitingAutomatic'; g.automaticOutcome=null; g.pendingAutomatic={decisionId:randomUUID(),currentStake:g.stake,proposedStake:g.stake*2,answers:{white:null,black:null}}; }
  } else return 'actionNotAllowed';
}
export function createServer(path = ':memory:', now:()=>number = Date.now, tls?:{key:Buffer;cert:Buffer}) {
  const store=new Store(path,now);
  const options = { logger:false, ajv:{customOptions:{removeAdditional:false,coerceTypes:false}} };
  const app:FastifyInstance = tls ? Fastify({...options,https:tls}) as unknown as FastifyInstance : Fastify(options);
  app.setErrorHandler((error,_request,reply)=>{const clientError = typeof error === 'object' && error !== null && (('validation' in error && !!error.validation) || ('statusCode' in error && typeof error.statusCode === 'number' && error.statusCode >= 400 && error.statusCode < 500)); reply.code(clientError?400:500).send({error:clientError?'invalidRequest':'internalError'});});
  app.addHook('onSend', async (_request, reply, payload) => { reply.header('Cache-Control', 'no-store'); return payload; });
  app.addHook('onClose', async () => { store.close(); });
  app.get<{Params:{id:string}}>('/v1/games/:id', {schema:{params,response:responses('SeatGame')}}, async (request, reply) =>
    send(reply, store.read(request.params.id,bearer(request.headers.authorization))));
  app.post<{Body:{joinId:string;credential:string}}>('/v1/matchmaking/joins',{schema:{body:{type:'object',additionalProperties:false,required:['joinId','credential'],properties:{joinId:base.actionId,credential:{type:'string'}}},response:responses('SeatGame')}},async(request,reply)=>
    send(reply, store.join(bearer(request.headers.authorization),request.body.joinId,request.body.credential)));
  app.post<{Params:{id:string};Body:{installation:string}}>('/v1/games/:id/associate',{schema:{params,body:{type:'object',additionalProperties:false,required:['installation'],properties:{installation:{type:'string'}}},response:responses('SeatGame')}},async(request,reply)=>
    send(reply, store.associate(request.params.id,bearer(request.headers.authorization),request.body.installation)));
  app.post<{Params:{id:string};Body:{cancelId:string}}>('/v1/games/:id/cancel-waiting',{schema:{params,body:{type:'object',additionalProperties:false,required:['cancelId'],properties:{cancelId:base.actionId}},response:responses('Cancellation')}},async(request,reply)=>
    send(reply, store.cancelWaiting(request.params.id,bearer(request.headers.authorization),request.body.cancelId)));
  const failures:number[]=[];
  app.post<{Body:{invite:string}}>('/v1/game-joins',{schema:{body:{type:'object',additionalProperties:false,required:['invite'],properties:{invite:{type:'string'}}},response:responses('SeatGame')}},async(request,reply)=>{
    const claim=store.acceptedClaim(bearer(request.headers.authorization),request.body.invite);
    if(claim) return send(reply, claim);
    while(failures.length && failures[0] <= now()-60000) failures.shift();
    if(failures.length>=10) return send(reply, {error:'tryLater' satisfies ErrorCode});
    failures.push(now()); return send(reply, {error:'inviteUnavailable' satisfies ErrorCode});
  });
  app.post<{Params:{id:string};Body:Action}>('/v1/games/:id/actions',{schema:{params,body:actionSchema,response:responses('AcceptedAction')}},async(request,reply)=>
    send(reply, store.act(request.params.id,bearer(request.headers.authorization),request.body.actionId,canonical(request.body),(game,seat)=>play(game,seat,request.body))));
  return app;
}
