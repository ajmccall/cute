import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync,rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { createServer } from '../src/server.js';

async function play(moves:string[],check:(app:ReturnType<typeof createServer>,s:any)=>Promise<void>) {
 const dir=mkdtempSync(join(tmpdir(),'chess-')),db=join(dir,'db');const p=spawnSync(process.execPath,['--import','tsx','src/cli.ts','provision','--db',db,'--preassigned'],{encoding:'utf8'});assert.equal(p.status,0,p.stderr);const s=JSON.parse(p.stdout),app=createServer(db);
 try {for(const [i,m] of moves.entries()){const seat=i%2?'black':'white';const r=await app.inject({method:'POST',url:`/v1/games/${s.id}/actions`,headers:{authorization:`Bearer ${s[seat]}`},payload:{actionId:randomUUID(),expectedRevision:i,kind:'move',from:m.slice(0,2),to:m.slice(2)}});assert.equal(r.statusCode,200,`move ${m}: ${r.body}`);}await check(app,s);}finally{await app.close();rmSync(dir,{recursive:true,force:true});}
}

test('en passant appears as a legal move and captures the pawn',async()=>{
 await play(['e2e4','a7a6','e4e5','d7d5'],async(app,s)=>{
  const headers={authorization:`Bearer ${s.white}`},url=`/v1/games/${s.id}`;
  const before=await app.inject({method:'GET',url,headers});assert.ok(before.json().game.legalMoves.some((m:any)=>m.from==='e5'&&m.to==='d6'));
  const r=await app.inject({method:'POST',url:url+'/actions',headers,payload:{actionId:randomUUID(),expectedRevision:4,kind:'move',from:'e5',to:'d6'}});
  assert.equal(r.statusCode,200);assert.deepEqual(r.json().game.captures.white,['pawn']);assert.equal(r.json().game.fen,'rnbqkbnr/1pp1pppp/p2P4/8/8/8/PPPP1PPP/RNBQKBNR b KQkq - 0 3');
 });
});

test('promotion requires a choice and records the captured rook',async()=>{
 await play(['a2a4','h7h5','a4a5','h5h4','a5a6','h4h3','a6b7','h3g2'],async(app,s)=>{
  const headers={authorization:`Bearer ${s.white}`},url=`/v1/games/${s.id}`,action={actionId:randomUUID(),expectedRevision:8,kind:'move',from:'b7',to:'a8'};
  const before=(await app.inject({method:'GET',url,headers})).json().game;assert.deepEqual(before.legalMoves.filter((m:any)=>m.from==='b7'&&m.to==='a8').map((m:any)=>m.promotion).sort(),['bishop','knight','queen','rook']);
  assert.equal((await app.inject({method:'POST',url:url+'/actions',headers,payload:action})).statusCode,422);
  const r=await app.inject({method:'POST',url:url+'/actions',headers,payload:{...action,promotion:'knight'}});assert.equal(r.statusCode,200);assert.equal(r.json().game.fen.split(' ')[0][0],'N');assert.deepEqual(r.json().game.captures.white,['pawn','rook']);
 });
});

test('repeated positions do not end Cute online play',async()=>{
 await play(['g1f3','g8f6','f3g1','f6g8','g1f3','g8f6','f3g1','f6g8'],async(app,s)=>{
  const r=await app.inject({method:'GET',url:`/v1/games/${s.id}`,headers:{authorization:`Bearer ${s.white}`}});assert.equal(r.json().game.state,'playing');assert.equal(r.json().game.result,null);
 });
});
