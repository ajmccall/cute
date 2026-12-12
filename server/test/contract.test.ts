import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync,readFileSync,rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { createServer } from '../src/server.js';

type App = ReturnType<typeof createServer>;
type Seats = {id:string;white:string;black:string};
type Fixture = {description?:string;request:{method:string;path:string;seat:string;body?:Record<string,unknown>};status:number;response:unknown};
// Decision identities are generated per game, so fixtures carry this example value and the runner substitutes the live one.
const exampleDecision='7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90';

function provision():{dir:string;db:string;seats:Seats} {
  const dir=mkdtempSync(join(tmpdir(),'contract-')),db=join(dir,'db');
  const p=spawnSync(process.execPath,['--import','tsx','src/cli.ts','provision','--db',db,'--preassigned'],{encoding:'utf8'});
  assert.equal(p.status,0,p.stderr);
  return {dir,db,seats:JSON.parse(p.stdout)};
}

function sortMoves(game:any) {if(game?.legalMoves) game.legalMoves.sort((a:unknown,b:unknown)=>JSON.stringify(a).localeCompare(JSON.stringify(b)));}

async function check(app:App,seats:Seats,name:string,live:{decisionId?:string}):Promise<void> {
  const fixture=JSON.parse(readFileSync(`contract/fixtures/${name}.json`,'utf8')) as Fixture;
  const request=fixture.request, body=request.body && {...request.body};
  if(body?.decisionId===exampleDecision) body.decisionId=live.decisionId;
  const reply=await app.inject({method:request.method as 'GET',url:request.path.replace('game-example',seats.id),headers:{authorization:`Bearer ${seats[request.seat as 'white'|'black']}`},...(body?{payload:body}:{})});
  assert.equal(reply.statusCode,fixture.status,name);
  const actual=reply.json();
  if(actual.game?.pendingAutomatic) live.decisionId=actual.game.pendingAutomatic.decisionId;
  if(actual.game) {actual.game.id='game-example';if(actual.game.pendingAutomatic) actual.game.pendingAutomatic.decisionId=exampleDecision;if(actual.game.automaticOutcome) actual.game.automaticOutcome.decisionId=exampleDecision;}
  sortMoves(actual.game);sortMoves((fixture.response as any).game);
  assert.deepEqual(actual,fixture.response,name);
}

test('shared preassigned, move, rejection and retry fixtures match the live API',async()=>{
 const {dir,db,seats}=provision(),app=createServer(db);
 try {for(const name of ['preassigned-seat','wrong-seat','move-accepted','stale-revision','lost-reply-retry']) await check(app,seats,name,{});}
 finally {await app.close();rmSync(dir,{recursive:true,force:true});}
});

test('automatic double fixtures match the live API for both seats',async()=>{
 const {dir,db,seats}=provision(),app=createServer(db),live:{decisionId?:string}={};
 try {
  // Ten opening moves leave five of the eight knight and bishop starting squares cleared, one short of the milestone.
  let revision=0;
  for(const [i,squares] of ['b1c3','b8c6','g1f3','g8f6','d2d3','a7a6','c1g5','h7h6','e2e3','g7g6'].entries()) {
    const reply=await app.inject({method:'POST',url:`/v1/games/${seats.id}/actions`,headers:{authorization:`Bearer ${seats[i%2?'black':'white']}`},payload:{actionId:randomUUID(),expectedRevision:revision,kind:'move',from:squares.slice(0,2),to:squares.slice(2)}});
    assert.equal(reply.statusCode,200,reply.body);revision=reply.json().game.revision;
  }
  for(const name of ['automatic-triggered','automatic-first-answer','automatic-opponent-read','automatic-answer-locked','automatic-resolution','automatic-old-decision','automatic-answer-retry']) await check(app,seats,name,live);
 } finally {await app.close();rmSync(dir,{recursive:true,force:true});}
});
