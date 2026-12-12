import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
import { randomBytes, randomUUID } from 'node:crypto';
import { Chess, type Square } from 'chess.js';
import { createServer } from '../src/server.js';

type Seat = 'white'|'black';
type Game = {dir:string;db:string;seats:{id:string;white:string;black:string};app:ReturnType<typeof createServer>};
const promotions:Record<string,string>={q:'queen',r:'rook',b:'bishop',n:'knight'};

function provision(clock?:()=>number):Game {
  const dir=mkdtempSync(join(tmpdir(),'automatic-')),db=join(dir,'db');
  const p=spawnSync(process.execPath,['--import','tsx','src/cli.ts','provision','--db',db,'--preassigned'],{encoding:'utf8'});
  assert.equal(p.status,0,p.stderr);
  return {dir,db,seats:JSON.parse(p.stdout),app:clock?createServer(db,clock):createServer(db)};
}
const temporary=()=>mkdtempSync(join(tmpdir(),'automatic-'));
const close=(g:Game)=>{g.app.close();rmSync(g.dir,{recursive:true,force:true});};
const act=(g:Game,seat:Seat,body:object)=>g.app.inject({method:'POST',url:`/v1/games/${g.seats.id}/actions`,headers:{authorization:`Bearer ${g.seats[seat]}`},payload:{actionId:randomUUID(),...body}});
const read=async(g:Game,seat:Seat)=>(await g.app.inject({method:'GET',url:`/v1/games/${g.seats.id}`,headers:{authorization:`Bearer ${g.seats[seat]}`}})).json().game;
const move=(g:Game,seat:Seat,revision:number,squares:string)=>act(g,seat,{expectedRevision:revision,kind:'move',from:squares.slice(0,2),to:squares.slice(2,4),...(squares.length>4?{promotion:promotions[squares[4]]}:{})});
const answer=(g:Game,seat:Seat,revision:number,decisionId:string,choice:string)=>act(g,seat,{expectedRevision:revision,kind:'answerAutomatic',decisionId,answer:choice});
const moves=(line:string)=>line.split(' ');
// The two position tests are the schema's own thresholds, so the harness reads them from the position the service committed.
const home:Record<string,[string,string]>=({b1:['w','n'],g1:['w','n'],c1:['w','b'],f1:['w','b'],b8:['b','n'],g8:['b','n'],c8:['b','b'],f8:['b','b']});
const clearedHomeSquares=(fen:string)=>{const chess=new Chess(fen);return Object.entries(home).filter(([square,[color,kind]])=>{const piece=chess.get(square as Square);return !(piece && piece.color===color && piece.type===kind);}).length;};
const minorPieces=(fen:string)=>new Chess(fen).board().flat().filter(piece=>piece && piece.type!=='k' && piece.type!=='p');

// Both seats continue, so a scripted game can pass a decision and keep playing.
async function script(g:Game,line:string[],from:number):Promise<{revision:number;decisionPlies:number[]}> {
  let revision=from;const decisionPlies:number[]=[];
  for(const [i,squares] of line.entries()) {
    let response=await move(g,i%2?'black':'white',revision,squares);
    assert.equal(response.statusCode,200,`move ${i+1} ${squares}: ${response.body}`);
    let game=response.json().game;
    while(game.state==='awaitingAutomatic') {
      decisionPlies.push(from+i+1);
      for(const seat of ['white','black'] as const) {response=await answer(g,seat,game.revision,game.pendingAutomatic.decisionId,'continue');assert.equal(response.statusCode,200,response.body);game=response.json().game;}
    }
    revision=game.revision;
  }
  return {revision,decisionPlies};
}

// Ten legal moves that leave five of the eight knight and bishop starting squares, one short of the opening milestone.
const openingPrefix=moves('b1c3 b8c6 g1f3 g8f6 d2d3 a7a6 c1g5 h7h6 e2e3 g7g6');
// Captures that meet the opening milestone at move 29 and the endgame milestone at move 30.
const twoMilestoneLine=moves('g1h3 f7f5 g2g4 f5g4 b1c3 d7d5 c3d5 d8d5 a2a4 g4h3 d2d3 d5e6 h1g1 e6f7 g1g7 c8f5 g7g8 e8d7 g8f8 f5d3 d1d3 f7d5 f8h8 h7h5 h8e8 c7c6 d3d5 c6d5 e8b8 a8b8');
// Captures that first meet the endgame milestone at move 42, then leave the board able to meet the opening test again.
const endgameLine=moves('c2c3 h7h5 b2b3 a7a6 a2a4 h8h7 a1a3 a8a7 c1b2 a6a5 d1c2 e7e6 c2h7 f8a3 b2a3 c7c6 h7h5 d8f6 g2g4 f6f2 e1f2 g8e7 h5a5 e7f5 a5a7 f5g3 a7b8 g3h1 f2f3 b7b5 a4b5 c6b5 f3f4 d7d6 a3d6 f7f6 b8c8 e8f7 c8e6 f7e6 e2e4 e6d6 b1a3 h1g3 f1e2 g3e2');
// Black promotes on move 58; the endgame count still includes that promoted queen when it first reaches four.
const promotionLine=moves('e2e3 h7h6 e1e2 d7d6 e2f3 a7a5 f1a6 b7a6 d1e2 f7f6 e2b5 a6b5 h2h3 b8a6 f3e2 c8h3 g1h3 e7e6 h3g1 a8a7 h1h6 g7h6 e2f3 a6b8 e3e4 a7a8 g2g3 d8e7 f3f4 a8a6 f4e3 d6d5 a2a3 c7c5 e4d5 e6d5 e3d3 e7e4 d3c3 a5a4 d2d4 e4e1 c1d2 e1d2 c3d2 c5d4 d2d3 f8b4 a3b4 a6b6 d3d4 b6d6 d4c5 a4a3 c5d6 a3b2 d6d5 b2a1q d5c5 a1b1 c5b5 b1g1');
// The mating move on move 38 clears the sixth knight and bishop starting square, so the ending must win over the prompt.
// Both thresholds are met on move 62, and the tail keeps both met, so an opening-first check would prompt again.
const promotionTail=moves('b5b6 e8d7 b6c5 d7e6 c5d4');
const mateLine=moves('c2c3 g8f6 a2a3 b7b6 d1b3 d7d6 b3a2 e8d7 a2f7 c7c6 f7g7 f8g7 e2e4 f6e4 a3a4 e4c3 b2c3 e7e5 d2d4 d8g8 d4e5 g7e5 c1h6 e5c3 b1c3 g8e8 f1e2 h8g8 h2h4 e8e7 h1h3 g8g2 h3h2 e7h4 e2f3 h4f2 e1d1 f2g1');

async function decided(g:Game,from=0) {
  const prefix=await script(g,openingPrefix,from);
  assert.deepEqual(prefix.decisionPlies,[]);assert.equal(prefix.revision,from+10);
  const trigger=await move(g,'white',from+10,'f1e2');assert.equal(trigger.statusCode,200,trigger.body);
  const game=trigger.json().game;
  assert.equal(game.state,'awaitingAutomatic');
  return {decisionId:game.pendingAutomatic.decisionId as string,revision:game.revision as number,game};
}

test('a completed move that meets the opening milestone pauses play for an automatic decision',async()=>{
 const g=provision();
 try {
  const prefix=await script(g,openingPrefix,0);
  assert.deepEqual(prefix.decisionPlies,[]);assert.equal(prefix.revision,10);
  const trigger=await move(g,'white',10,'f1e2');assert.equal(trigger.statusCode,200,trigger.body);
  const game=trigger.json().game;
  assert.equal(game.state,'awaitingAutomatic');assert.equal(game.stake,1);assert.equal(game.result,null);assert.equal(game.automaticOutcome,null);assert.equal(game.pendingDouble,null);
  assert.deepEqual(game.legalMoves,[]);
  assert.equal(game.pendingAutomatic.currentStake,1);assert.equal(game.pendingAutomatic.proposedStake,2);assert.equal(game.pendingAutomatic.yourAnswer,null);
  assert.equal(typeof game.pendingAutomatic.decisionId,'string');
  const opponent=await read(g,'black');
  assert.equal(opponent.state,'awaitingAutomatic');
  assert.equal(opponent.pendingAutomatic.decisionId,game.pendingAutomatic.decisionId);
  assert.equal(opponent.pendingAutomatic.yourAnswer,null);
 } finally {close(g);}
});

test('both continuing resumes play at twice the stake with the position, turn and offer rights unchanged',async()=>{
 const g=provision();
 try {
  const d=await decided(g);
  const first=await answer(g,'black',d.revision,d.decisionId,'continue');assert.equal(first.statusCode,200,first.body);
  assert.equal(first.json().game.state,'awaitingAutomatic');assert.equal(first.json().game.stake,1);
  const second=await answer(g,'white',first.json().game.revision,d.decisionId,'continue');assert.equal(second.statusCode,200,second.body);
  const game=second.json().game;
  assert.equal(game.state,'playing');assert.equal(game.stake,2);assert.equal(game.fen,d.game.fen);assert.equal(game.nextDoubler,null);assert.equal(game.result,null);assert.equal(game.pendingAutomatic,null);
  assert.deepEqual(game.automaticOutcome,{decisionId:d.decisionId,currentStake:1,proposedStake:2,choices:{white:'continue',black:'continue'},outcome:'bothContinued'});
  const blackView=await read(g,'black');assert.ok(blackView.legalMoves.length>0);
  const offer=await act(g,'black',{expectedRevision:blackView.revision,kind:'offerDouble'});
  assert.equal(offer.statusCode,200,offer.body);assert.equal(offer.json().game.stake,2);
 } finally {close(g);}
});

test('two stops draw at the old stake and a first stop does not finish the game',async()=>{
 const g=provision();
 try {
  const d=await decided(g);
  const first=await answer(g,'white',d.revision,d.decisionId,'stop');assert.equal(first.statusCode,200,first.body);
  assert.equal(first.json().game.state,'awaitingAutomatic');assert.equal(first.json().game.result,null);assert.equal(first.json().game.stake,1);
  assert.equal(first.json().game.pendingAutomatic.yourAnswer,'stop');
  const opponent=await read(g,'black');
  assert.equal(opponent.state,'awaitingAutomatic');assert.equal(opponent.result,null);assert.equal(opponent.automaticOutcome,null);assert.equal(opponent.pendingAutomatic.yourAnswer,null);
  const second=await answer(g,'black',opponent.revision,d.decisionId,'stop');assert.equal(second.statusCode,200,second.body);
  const game=second.json().game;
  assert.equal(game.state,'finished');assert.equal(game.stake,1);
  assert.deepEqual(game.result,{winner:null,reason:'bothStopped',awardHalfPoints:{white:1,black:1}});
  assert.deepEqual(game.automaticOutcome,{decisionId:d.decisionId,currentStake:1,proposedStake:2,choices:{white:'stop',black:'stop'},outcome:'bothStopped'});
 } finally {close(g);}
});

test('exactly one continuing seat wins the old stake whichever order the answers arrive in',async()=>{
 for(const [firstSeat,firstChoice,secondSeat,secondChoice,outcome,winner] of [
  ['white','continue','black','stop','whiteContinued','white'],
  ['black','stop','white','continue','whiteContinued','white'],
  ['white','stop','black','continue','blackContinued','black'],
  ['black','continue','white','stop','blackContinued','black'],
 ] as const) {
  const g=provision();
  try {
   const d=await decided(g);
   const first=await answer(g,firstSeat,d.revision,d.decisionId,firstChoice);assert.equal(first.statusCode,200,first.body);
   assert.equal(first.json().game.state,'awaitingAutomatic',`${firstChoice} first`);
   assert.equal(first.json().game.result,null,`${firstChoice} first discloses no result`);
   const second=await answer(g,secondSeat,first.json().game.revision,d.decisionId,secondChoice);assert.equal(second.statusCode,200,second.body);
   const game=second.json().game;
   assert.equal(game.state,'finished');assert.equal(game.stake,1);
   assert.deepEqual(game.result,{winner,reason:'opponentStopped',awardHalfPoints:{white:winner==='white'?2:0,black:winner==='black'?2:0}});
   assert.deepEqual(game.automaticOutcome,{decisionId:d.decisionId,currentStake:1,proposedStake:2,choices:{white:firstSeat==='white'?firstChoice:secondChoice,black:firstSeat==='black'?firstChoice:secondChoice},outcome});
  } finally {close(g);}
 }
});

test('the opponent answer stays private on reads, retries and rejections until both seats commit',async()=>{
 const g=provision();
 try {
  const d=await decided(g),actionId=randomUUID();
  const accepted=await act(g,'white',{actionId,expectedRevision:d.revision,kind:'answerAutomatic',decisionId:d.decisionId,answer:'continue'});
  assert.equal(accepted.statusCode,200,accepted.body);
  for(const [seat,own] of [['white','continue'],['black',null]] as const) {
   const view=await read(g,seat);
   assert.equal(view.state,'awaitingAutomatic');assert.equal(view.pendingAutomatic.yourAnswer,own,`${seat} own answer`);
   assert.equal(view.automaticOutcome,null);assert.equal(view.result,null);assert.equal(view.stake,1);
   assert.deepEqual(Object.keys(view.pendingAutomatic).sort(),['currentStake','decisionId','proposedStake','yourAnswer']);
  }
  const retried=await act(g,'white',{actionId,expectedRevision:d.revision,kind:'answerAutomatic',decisionId:d.decisionId,answer:'continue'});
  assert.equal(retried.statusCode,200,retried.body);
  assert.equal(retried.json().acceptedRevision,accepted.json().acceptedRevision);assert.equal(retried.json().game.revision,accepted.json().game.revision);
  assert.equal(retried.json().game.pendingAutomatic.yourAnswer,'continue');assert.equal(retried.json().game.automaticOutcome,null);
  const wrongDecision=await act(g,'black',{expectedRevision:accepted.json().game.revision,kind:'answerAutomatic',decisionId:randomUUID(),answer:'stop'});
  assert.equal(wrongDecision.statusCode,409);assert.deepEqual(wrongDecision.json(),{error:'staleRevision'});
  const blockedMove=await act(g,'black',{expectedRevision:accepted.json().game.revision,kind:'move',from:'e7',to:'e5'});
  assert.equal(blockedMove.statusCode,422);assert.deepEqual(blockedMove.json(),{error:'actionNotAllowed'});
  const resolved=await answer(g,'black',accepted.json().game.revision,d.decisionId,'stop');assert.equal(resolved.statusCode,200,resolved.body);
  const shared=await read(g,'white');
  assert.deepEqual(shared.automaticOutcome.choices,{white:'continue',black:'stop'});
  assert.equal(shared.automaticOutcome.outcome,'whiteContinued');
 } finally {close(g);}
});

test('answers submitted at the same time from one displayed decision both count',async()=>{
 for(const [whiteChoice,blackChoice,state,stake] of [['continue','continue','playing',2],['continue','stop','finished',1]] as const) {
  const g=provision();
  try {
   const d=await decided(g);
   const replies=await Promise.all([answer(g,'white',d.revision,d.decisionId,whiteChoice),answer(g,'black',d.revision,d.decisionId,blackChoice)]);
   assert.deepEqual(replies.map(reply=>reply.statusCode),[200,200],`${whiteChoice}/${blackChoice}`);
   assert.deepEqual(replies.map(reply=>reply.json().acceptedRevision).sort(),[d.revision+1,d.revision+2]);
   const game=await read(g,'white');
   assert.equal(game.state,state);assert.equal(game.stake,stake);assert.equal(game.revision,d.revision+2);
   assert.deepEqual(game.automaticOutcome.choices,{white:whiteChoice,black:blackChoice});
  } finally {close(g);}
 }
});

test('a committed answer is final and a retry of it never applies twice',async()=>{
 const g=provision();
 try {
  const d=await decided(g),actionId=randomUUID();
  const accepted=await act(g,'white',{actionId,expectedRevision:d.revision,kind:'answerAutomatic',decisionId:d.decisionId,answer:'continue'});
  assert.equal(accepted.statusCode,200,accepted.body);
  const changed=await act(g,'white',{actionId,expectedRevision:d.revision,kind:'answerAutomatic',decisionId:d.decisionId,answer:'stop'});
  assert.equal(changed.statusCode,409);assert.deepEqual(changed.json(),{error:'actionIdReused'});
  const replaced=await act(g,'white',{expectedRevision:accepted.json().game.revision,kind:'answerAutomatic',decisionId:d.decisionId,answer:'stop'});
  assert.equal(replaced.statusCode,422);assert.deepEqual(replaced.json(),{error:'actionNotAllowed'});
  const resolved=await answer(g,'black',accepted.json().game.revision,d.decisionId,'continue');assert.equal(resolved.statusCode,200,resolved.body);
  assert.equal(resolved.json().game.stake,2);
  const retry=await act(g,'white',{actionId,expectedRevision:d.revision,kind:'answerAutomatic',decisionId:d.decisionId,answer:'continue'});
  assert.equal(retry.statusCode,200,retry.body);
  assert.equal(retry.json().acceptedRevision,accepted.json().acceptedRevision);
  assert.equal(retry.json().game.revision,resolved.json().game.revision);assert.equal(retry.json().game.stake,2);
  assert.equal(retry.json().game.automaticOutcome.outcome,'bothContinued');
 } finally {close(g);}
});

test('an answer to an earlier decision is rejected and leaves the live decision untouched',async()=>{
 const g=provision();
 try {
  const prefix=await script(g,twoMilestoneLine.slice(0,28),0);
  assert.deepEqual(prefix.decisionPlies,[]);
  const opening=await move(g,'white',prefix.revision,'e8b8');assert.equal(opening.statusCode,200,opening.body);
  assert.equal(opening.json().game.state,'awaitingAutomatic');
  const openingDecision=opening.json().game.pendingAutomatic.decisionId as string;
  let game=opening.json().game;
  for(const seat of ['white','black'] as const) {const reply=await answer(g,seat,game.revision,openingDecision,'continue');assert.equal(reply.statusCode,200,reply.body);game=reply.json().game;}
  assert.equal(game.state,'playing');assert.equal(game.stake,2);
  const endgame=await move(g,'black',game.revision,'a8b8');assert.equal(endgame.statusCode,200,endgame.body);
  const live=endgame.json().game.pendingAutomatic.decisionId as string;
  assert.notEqual(live,openingDecision);assert.equal(endgame.json().game.pendingAutomatic.currentStake,2);
  const late=await act(g,'white',{expectedRevision:endgame.json().game.revision,kind:'answerAutomatic',decisionId:openingDecision,answer:'stop'});
  assert.equal(late.statusCode,409);assert.deepEqual(late.json(),{error:'staleRevision'});
  const view=await read(g,'white');
  assert.equal(view.state,'awaitingAutomatic');assert.equal(view.pendingAutomatic.decisionId,live);assert.equal(view.pendingAutomatic.yourAnswer,null);
  const white=await answer(g,'white',view.revision,live,'continue');assert.equal(white.statusCode,200,white.body);
  const black=await answer(g,'black',white.json().game.revision,live,'stop');assert.equal(black.statusCode,200,black.body);
  assert.deepEqual(black.json().game.automaticOutcome.choices,{white:'continue',black:'stop'});
  assert.equal(black.json().game.automaticOutcome.outcome,'whiteContinued');
  assert.deepEqual(black.json().game.result,{winner:'white',reason:'opponentStopped',awardHalfPoints:{white:4,black:0}});
 } finally {close(g);}
});

test('moves, voluntary doubles and resignations are refused while answers are pending',async()=>{
 const g=provision();
 try {
  const d=await decided(g);
  const responses=[await move(g,'black',d.revision,'e7e5'),await act(g,'black',{expectedRevision:d.revision,kind:'offerDouble'}),await act(g,'white',{expectedRevision:d.revision,kind:'offerDouble'}),await act(g,'black',{expectedRevision:d.revision,kind:'resign'}),await act(g,'white',{expectedRevision:d.revision,kind:'take'})];
  for(const response of responses) {assert.equal(response.statusCode,422,response.body);assert.deepEqual(response.json(),{error:'actionNotAllowed'});}
  const game=await read(g,'black');assert.equal(game.state,'awaitingAutomatic');assert.equal(game.revision,d.revision);
 } finally {close(g);}
});

test('the endgame milestone takes precedence, retires the opening milestone and no milestone re-arms',async()=>{
 const g=provision();
 try {
  const prefix=await script(g,endgameLine.slice(0,41),0);
  assert.deepEqual(prefix.decisionPlies,[]);
  const before=await read(g,'white');
  assert.ok(minorPieces(before.fen).length>4);
  assert.ok(before.captures.white.length+before.captures.black.length>0);
  const trigger=await move(g,'black',prefix.revision,'e6d6');assert.equal(trigger.statusCode,200,trigger.body);
  const game=trigger.json().game;
  assert.equal(game.state,'awaitingAutomatic');
  assert.deepEqual(game.captures.white,before.captures.white);
  assert.deepEqual(game.captures.black,[...before.captures.black,'bishop'],'the triggering capture commits with the decision');
  assert.equal(game.pendingAutomatic.currentStake,1);assert.equal(game.pendingAutomatic.proposedStake,2);
  assert.ok(minorPieces(game.fen).length<=4);
  let resolved=game;
  for(const seat of ['white','black'] as const) {const reply=await answer(g,seat,resolved.revision,game.pendingAutomatic.decisionId,'continue');assert.equal(reply.statusCode,200,reply.body);resolved=reply.json().game;}
  assert.equal(resolved.state,'playing');assert.equal(resolved.stake,2);
  // The tail clears a sixth knight and bishop square, which the retired opening milestone must not act on again.
  const tail=await script(g,endgameLine.slice(42),resolved.revision);
  assert.deepEqual(tail.decisionPlies,[]);
  const final=await read(g,'white');
  assert.ok(clearedHomeSquares(final.fen)>=6,final.fen);
  assert.ok(minorPieces(final.fen).length<=4,final.fen);
  assert.equal(final.state,'playing');assert.equal(final.stake,2);assert.equal(final.pendingAutomatic,null);
 } finally {close(g);}
});

test('promoted pieces count as their current kinds when the endgame milestone is measured',async()=>{
 const g=provision();
 try {
  const prefix=await script(g,promotionLine.slice(0,61),0);
  assert.deepEqual(prefix.decisionPlies,[]);
  const before=await read(g,'white');
  assert.equal(minorPieces(before.fen).length,5,before.fen);
  const queens=(fen:string)=>fen.split(' ')[0].split('').filter((character:string)=>character==='q').length;
  assert.ok(promotionLine.slice(0,61).some(squares=>squares.length>4),'the line promotes a pawn');
  assert.equal(queens(before.fen),1,'the only queen on the board is the promoted one');
  const trigger=await move(g,'black',prefix.revision,'b1g1');assert.equal(trigger.statusCode,200,trigger.body);
  const game=trigger.json().game;
  assert.equal(game.state,'awaitingAutomatic');
  assert.equal(minorPieces(game.fen).length,4,game.fen);
  // Counting the promoted queen as a pawn would have met the milestone one move earlier, at move 60.
  assert.equal(queens(game.fen),1,game.fen);
  let resolved=game;
  for(const seat of ['white','black'] as const) {const reply=await answer(g,seat,resolved.revision,game.pendingAutomatic.decisionId,'continue');assert.equal(reply.statusCode,200,reply.body);resolved=reply.json().game;}
  const tail=await script(g,promotionTail,resolved.revision);
  assert.deepEqual(tail.decisionPlies,[]);
  const final=await read(g,'white');
  assert.ok(clearedHomeSquares(final.fen)>=6,final.fen);assert.ok(minorPieces(final.fen).length<=4,final.fen);
 } finally {close(g);}
});

test('a chess ending on the milestone move wins over the decision',async()=>{
 const g=provision();
 try {
  const prefix=await script(g,mateLine.slice(0,37),0);
  assert.deepEqual(prefix.decisionPlies,[]);
  const mating=await move(g,'black',prefix.revision,'f2g1');assert.equal(mating.statusCode,200,mating.body);
  const game=mating.json().game;
  assert.equal(game.state,'finished');assert.equal(game.pendingAutomatic,null);assert.equal(game.automaticOutcome,null);
  assert.deepEqual(game.result,{winner:'black',reason:'checkmate',awardHalfPoints:{white:0,black:2}});
  assert.ok(clearedHomeSquares(game.fen)>=6,game.fen);
 } finally {close(g);}
});

test('a pending decision has no deadline and keeps the seat after a long absence',async()=>{
 const dir=temporary(),db=join(dir,'db'),p=spawnSync(process.execPath,['--import','tsx','src/cli.ts','provision','--db',db,'--preassigned'],{encoding:'utf8'});
 assert.equal(p.status,0,p.stderr);
 const seats=JSON.parse(p.stdout);let now=1000;
 let app=createServer(db,()=>now);
 const g:Game={dir,db,seats,app};
 try {
  const d=await decided(g);
  await app.close();now+=7*86400000;app=createServer(db,()=>now);g.app=app;
  const later=await read(g,'black');
  assert.equal(later.state,'awaitingAutomatic');assert.equal(later.pendingAutomatic.decisionId,d.decisionId);assert.equal(later.pendingAutomatic.yourAnswer,null);
  const continued=await answer(g,'black',later.revision,d.decisionId,'continue');assert.equal(continued.statusCode,200,continued.body);
  assert.equal(continued.json().game.state,'awaitingAutomatic');
 } finally {close(g);}
});

test('a pending decision keeps the game unfinished so neither installation can join another',async()=>{
 const dir=temporary(),app=createServer(join(dir,'db')),installation=(color:number)=>({installation:randomBytes(32).toString('base64url'),credential:randomBytes(32).toString('base64url'),join:randomUUID()});
 const players=[installation(0),installation(1)];
 const joinGame=(player:typeof players[number])=>app.inject({method:'POST',url:'/v1/matchmaking/joins',headers:{authorization:`Bearer ${player.installation}`},payload:{joinId:player.join,credential:player.credential}});
 try {
  const first=(await joinGame(players[0])).json(),second=(await joinGame(players[1])).json();
  assert.equal(first.game.id,second.game.id);
  const seats:{id:string;white:string;black:string}={id:first.game.id,white:'',black:''};
  for(const [player,reply] of [[players[0],first],[players[1],second]] as const) seats[reply.seat as Seat]=player.credential;
  const g:Game={dir,db:join(dir,'db'),seats,app};
  const d=await decided(g,1);
  assert.equal(d.game.state,'awaitingAutomatic');
  const blocked=await joinGame({...players[0],join:randomUUID(),credential:randomBytes(32).toString('base64url')});
  assert.equal(blocked.statusCode,409);assert.deepEqual(blocked.json(),{error:'activeGame'});
  let resolved=d.game;
  for(const seat of ['white','black'] as const) {const reply=await answer(g,seat,resolved.revision,d.decisionId,'continue');assert.equal(reply.statusCode,200,reply.body);resolved=reply.json().game;}
  const stillBlocked=await joinGame({...players[1],join:randomUUID(),credential:randomBytes(32).toString('base64url')});
  assert.equal(stillBlocked.statusCode,409);assert.deepEqual(stillBlocked.json(),{error:'activeGame'});
 } finally {app.close();rmSync(dir,{recursive:true,force:true});}
});

test('a decision in one game leaves another game and its answers untouched across restart',async()=>{
 const dir=temporary(),db=join(dir,'db');let app=createServer(db);
 const players=Array.from({length:4},()=>({installation:randomBytes(32).toString('base64url'),credential:randomBytes(32).toString('base64url'),join:randomUUID()}));
 const joinGame=(player:typeof players[number])=>app.inject({method:'POST',url:'/v1/matchmaking/joins',headers:{authorization:`Bearer ${player.installation}`},payload:{joinId:player.join,credential:player.credential}});
 try {
  const replies:any[]=[];for(const player of players) replies.push((await joinGame(player)).json());
  const seatsFor=(first:number,second:number)=>{const seats:{id:string;white:string;black:string}={id:replies[first].game.id,white:'',black:''};for(const index of [first,second]) seats[replies[index].seat as Seat]=players[index].credential;return seats;};
  const first:Game={dir,db,seats:seatsFor(0,1),app},second:Game={dir,db,seats:seatsFor(2,3),app};
  const d=await decided(first,1);
  const answered=await answer(first,'white',d.revision,d.decisionId,'continue');assert.equal(answered.statusCode,200,answered.body);
  const untouched=await read(second,'white');
  assert.equal(untouched.state,'playing');assert.equal(untouched.pendingAutomatic,null);assert.equal(untouched.automaticOutcome,null);assert.equal(untouched.revision,1);
  await app.close();app=createServer(db);first.app=app;second.app=app;
  const restored=await read(first,'black');
  assert.equal(restored.pendingAutomatic.decisionId,d.decisionId);assert.equal(restored.pendingAutomatic.yourAnswer,null);
  const stillUntouched=await read(second,'black');
  assert.equal(stillUntouched.state,'playing');assert.equal(stillUntouched.pendingAutomatic,null);
 } finally {app.close();rmSync(dir,{recursive:true,force:true});}
});
