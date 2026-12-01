import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync,rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { createServer } from '../src/server.js';

test('double waits for responder, take preserves turn, and decline awards the old stake',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'cube-')),db=join(dir,'db');const p=spawnSync(process.execPath,['--import','tsx','src/cli.ts','provision','--db',db,'--preassigned'],{encoding:'utf8'});assert.equal(p.status,0,p.stderr);const s=JSON.parse(p.stdout);let app=createServer(db);
 const send=(seat:string,revision:number,kind:string,fields:object={})=>app.inject({method:'POST',url:`/v1/games/${s.id}/actions`,headers:{authorization:`Bearer ${s[seat]}`},payload:{actionId:randomUUID(),expectedRevision:revision,kind,...fields}});
 try {
  assert.equal((await send('black',0,'offerDouble')).statusCode,422);
  const offered=await send('white',0,'offerDouble');assert.equal(offered.statusCode,200);assert.equal(offered.json().game.state,'awaitingDouble');assert.deepEqual(offered.json().game.pendingDouble,{offerer:'white',responder:'black'});assert.equal(offered.json().game.stake,1);
  assert.equal((await send('white',1,'take')).statusCode,422); assert.equal((await send('black',1,'resign')).statusCode,422);assert.equal((await send('white',1,'move',{from:'e2',to:'e4'})).statusCode,422);
  await app.close();app=createServer(db);
  const taken=await send('black',1,'take');assert.equal(taken.statusCode,200);assert.equal(taken.json().game.stake,2);assert.equal(taken.json().game.nextDoubler,'black');
  assert.equal((await send('white',2,'offerDouble')).statusCode,422);
  assert.equal((await send('white',2,'move',{from:'e2',to:'e4'})).statusCode,200);
  assert.equal((await send('black',3,'offerDouble')).statusCode,200);
  const declined=await send('white',4,'decline');assert.equal(declined.statusCode,200);assert.equal(declined.json().game.state,'finished');assert.deepEqual(declined.json().game.result,{winner:'black',reason:'doubleDeclined',awardHalfPoints:{white:0,black:4}});
  assert.equal((await send('black',5,'move',{from:'e7',to:'e5'})).statusCode,422);
 }finally{await app.close();rmSync(dir,{recursive:true,force:true});}
});
