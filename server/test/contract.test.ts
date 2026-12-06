import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync,readFileSync,rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
import { createServer } from '../src/server.js';

test('shared preassigned, move, rejection and retry fixtures match the live API',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'contract-')),db=join(dir,'db');const p=spawnSync(process.execPath,['--import','tsx','src/cli.ts','provision','--db',db,'--preassigned'],{encoding:'utf8'});assert.equal(p.status,0,p.stderr);const seats=JSON.parse(p.stdout),app=createServer(db);
 try {for(const name of ['preassigned-seat','wrong-seat','move-accepted','stale-revision','lost-reply-retry']){
  const fixture=JSON.parse(readFileSync(`contract/fixtures/${name}.json`,'utf8'));const request=fixture.request;
  const r=await app.inject({method:request.method,url:request.path.replace('game-example',seats.id),headers:{authorization:`Bearer ${seats[request.seat]}`},...(request.body?{payload:request.body}:{})});
  assert.equal(r.statusCode,fixture.status,name);const actual=r.json(), expected=fixture.response;
  if(actual.game){actual.game.id='game-example';actual.game.legalMoves.sort((a:any,b:any)=>JSON.stringify(a).localeCompare(JSON.stringify(b)));expected.game.legalMoves.sort((a:any,b:any)=>JSON.stringify(a).localeCompare(JSON.stringify(b)));}
  assert.deepEqual(actual,expected,name);
 }}finally{await app.close();rmSync(dir,{recursive:true,force:true});}
});
