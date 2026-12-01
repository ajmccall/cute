import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync,rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
import { randomBytes,randomUUID } from 'node:crypto';
import http from 'node:http';
import { createServer } from '../src/server.js';

test('HTTP reply loss after committed join and move recovers across server restart',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'reply-loss-')),db=join(dir,'db');
 const cli=(...args:string[])=>{const p=spawnSync(process.execPath,['--import','tsx','src/cli.ts',...args,'--db',db],{encoding:'utf8'});assert.equal(p.status,0,p.stderr);return JSON.parse(p.stdout);};
 const white=cli('provision'),invite=cli('invite','--game',white.id),black=randomBytes(32).toString('base64url');
 let app=createServer(db), endpoint=await app.listen({host:'127.0.0.1',port:0});
 // The proxy consumes the committed response and deliberately disconnects its client.
 const proxy=http.createServer((req,res)=>{const target=new URL(req.url!,endpoint);const upstream=http.request(target,{method:req.method,headers:req.headers},r=>{r.resume();r.on('end',()=>res.destroy());});upstream.on('error',()=>res.destroy());req.pipe(upstream);});
 await new Promise<void>(resolve=>proxy.listen(0,'127.0.0.1',resolve));const address=proxy.address();if(!address||typeof address==='string')throw Error('no address');const proxyUrl=`http://127.0.0.1:${address.port}`;
 const post=(base:string,path:string,token:string,body:object)=>new Promise<{status:number,body:any}>((resolve,reject)=>{const req=http.request(base+path,{method:'POST',headers:{authorization:`Bearer ${token}`,'content-type':'application/json'}},r=>{let data='';r.on('data',x=>data+=x);r.on('end',()=>resolve({status:r.statusCode!,body:JSON.parse(data)}));});req.on('error',reject);req.end(JSON.stringify(body));});
 try {
  const joinRequest={invite:invite.invite};await assert.rejects(post(proxyUrl,'/v1/game-joins',black,joinRequest));
  await app.close();app=createServer(db);endpoint=await app.listen({host:'127.0.0.1',port:0});
  const retriedJoin=await post(endpoint,'/v1/game-joins',black,joinRequest);assert.equal(retriedJoin.status,200);assert.equal(retriedJoin.body.game.revision,1);
  const move={actionId:randomUUID(),expectedRevision:1,kind:'move',from:'e2',to:'e4'};const path=`/v1/games/${white.id}/actions`;
  await assert.rejects(post(proxyUrl,path,white.white,move));await app.close();app=createServer(db);endpoint=await app.listen({host:'127.0.0.1',port:0});
  const retriedMove=await post(endpoint,path,white.white,move);assert.equal(retriedMove.status,200);assert.equal(retriedMove.body.acceptedRevision,2);assert.equal(retriedMove.body.game.revision,2);
 }finally{await app.close();await new Promise<void>((resolve,reject)=>proxy.close(e=>e?reject(e):resolve()));rmSync(dir,{recursive:true,force:true});}
});
