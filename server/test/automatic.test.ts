import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { createServer } from '../src/server.js';

type Seat = 'white'|'black';
type Game = {dir:string;db:string;seats:{id:string;white:string;black:string};app:ReturnType<typeof createServer>};
const promotions:Record<string,string>={q:'queen',r:'rook',b:'bishop',n:'knight'};

function provision():Game {
  const dir=mkdtempSync(join(tmpdir(),'automatic-')),db=join(dir,'db');
  const p=spawnSync(process.execPath,['--import','tsx','src/cli.ts','provision','--db',db,'--preassigned'],{encoding:'utf8'});
  assert.equal(p.status,0,p.stderr);
  return {dir,db,seats:JSON.parse(p.stdout),app:createServer(db)};
}
const close=(g:Game)=>{g.app.close();rmSync(g.dir,{recursive:true,force:true});};
const act=(g:Game,seat:Seat,body:object)=>g.app.inject({method:'POST',url:`/v1/games/${g.seats.id}/actions`,headers:{authorization:`Bearer ${g.seats[seat]}`},payload:{actionId:randomUUID(),...body}});
const read=async(g:Game,seat:Seat)=>(await g.app.inject({method:'GET',url:`/v1/games/${g.seats.id}`,headers:{authorization:`Bearer ${g.seats[seat]}`}})).json().game;
const move=(g:Game,seat:Seat,revision:number,squares:string)=>act(g,seat,{expectedRevision:revision,kind:'move',from:squares.slice(0,2),to:squares.slice(2,4),...(squares.length>4?{promotion:promotions[squares[4]]}:{})});
const answer=(g:Game,seat:Seat,revision:number,decisionId:string,choice:string)=>act(g,seat,{expectedRevision:revision,kind:'answerAutomatic',decisionId,answer:choice});

// Both seats continue, so a scripted game can pass a decision and keep playing.
async function script(g:Game,moves:string[],from:number):Promise<{revision:number;decisionPlies:number[]}> {
  let revision=from;const decisionPlies:number[]=[];
  for(const [i,squares] of moves.entries()) {
    let response=await move(g,i%2?'black':'white',revision,squares);
    assert.equal(response.statusCode,200,`move ${i+1} ${squares}: ${response.body}`);
    let game=response.json().game;
    while(game.state==='awaitingAutomatic') {
      decisionPlies.push(from+i+1);
      response=await answer(g,'white',game.revision,game.pendingAutomatic.decisionId,'continue');assert.equal(response.statusCode,200,response.body);game=response.json().game;
      response=await answer(g,'black',game.revision,game.pendingAutomatic.decisionId,'continue');assert.equal(response.statusCode,200,response.body);game=response.json().game;
    }
    revision=game.revision;
  }
  return {revision,decisionPlies};
}

// Ten legal moves that leave five of the eight knight and bishop starting squares, one short of the opening milestone.
const openingPrefix=['b1c3','b8c6','g1f3','g8f6','d2d3','a7a6','c1g5','h7h6','e2e3','g7g6'];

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
