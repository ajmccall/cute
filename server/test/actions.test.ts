import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { createServer } from '../src/server.js';

test('moves, rejected conflicts, and lost-reply retry survive restart', async () => {
  const dir=mkdtempSync(join(tmpdir(),'cute-')); const db=join(dir,'game.sqlite');
  const p=spawnSync(process.execPath,['--import','tsx','src/cli.ts','provision','--db',db,'--preassigned'],{encoding:'utf8'}); assert.equal(p.status,0,p.stderr); const seats=JSON.parse(p.stdout);
  let app=createServer(db);
  const send=(color:string,body:object)=>app.inject({method:'POST',url:`/v1/games/${seats.id}/actions`,headers:{authorization:`Bearer ${seats[color]}`},payload:body});
  const white={actionId:randomUUID(),expectedRevision:0,kind:'move',from:'e2',to:'e4'};
  try {
    assert.equal((await send('black',white)).statusCode,422);
    const committed=await send('white',white); assert.equal(committed.statusCode,200); assert.equal(committed.json().acceptedRevision,1);
    const stale={actionId:randomUUID(),expectedRevision:0,kind:'move',from:'e7',to:'e5'};
    assert.deepEqual((await send('black',stale)).json(),{error:'staleRevision'});
    const black={...stale,actionId:randomUUID(),expectedRevision:1};
    assert.equal((await send('black',black)).statusCode,200);
    await app.close(); app=createServer(db);
    const retry=await send('white',white); assert.equal(retry.statusCode,200); assert.equal(retry.json().acceptedRevision,1); assert.equal(retry.json().game.revision,2);
    const changed=await send('white',{...white,to:'e3'}); assert.equal(changed.statusCode,409); assert.equal(changed.json().error,'actionIdReused');
    const read=await app.inject({method:'GET',url:`/v1/games/${seats.id}`,headers:{authorization:`Bearer ${seats.black}`}});
    assert.equal(read.json().game.fen,'rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2');
  } finally {await app.close(); rmSync(dir,{recursive:true,force:true});}
});

test('conflicting actions at one revision commit at most one move',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'conflicts-')),db=join(dir,'db');const p=spawnSync(process.execPath,['--import','tsx','src/cli.ts','provision','--db',db,'--preassigned'],{encoding:'utf8'});assert.equal(p.status,0,p.stderr);const s=JSON.parse(p.stdout),app=createServer(db);
 const send=(to:string)=>app.inject({method:'POST',url:`/v1/games/${s.id}/actions`,headers:{authorization:`Bearer ${s.white}`},payload:{actionId:randomUUID(),expectedRevision:0,kind:'move',from:'e2',to}});
 try {const responses=await Promise.all([send('e3'),send('e4')]);assert.deepEqual(responses.map(r=>r.statusCode).sort(),[200,409]);const rejected=responses.find(r=>r.statusCode===409)!;assert.equal(rejected.json().error,'staleRevision');const read=await app.inject({method:'GET',url:`/v1/games/${s.id}`,headers:{authorization:`Bearer ${s.black}`}});assert.equal(read.json().game.revision,1);}
 finally {await app.close();rmSync(dir,{recursive:true,force:true});}
});
