import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { createServer } from '../src/server.js';

test('replacement, atomic claim, expiry, restart and reset preserve join recovery without board access', async () => {
  const dir=mkdtempSync(join(tmpdir(),'cute-')), db=join(dir,'game.sqlite');
  const cli=(...args:string[])=>{const p=spawnSync(process.execPath,['--import','tsx','src/cli.ts',...args,'--db',db],{encoding:'utf8'});assert.equal(p.status,0,p.stderr);return JSON.parse(p.stdout);};
  const white=cli('provision'), old=cli('invite','--game',white.id), current=cli('invite','--game',white.id);
  let now=Date.now(), app=createServer(db,()=>now);
  const candidate=()=>randomBytes(32).toString('base64url'), black=candidate(), other=candidate();
  const claim=(invite:string, credential:string)=>app.inject({method:'POST',url:'/v1/game-joins',headers:{authorization:`Bearer ${credential}`},payload:{invite}});
  try {
    assert.equal((await claim(old.invite,other)).statusCode,403);
    const [a,b]=await Promise.all([claim(current.invite,black),claim(current.invite,other)]);
    assert.deepEqual([a.statusCode,b.statusCode].sort(),[200,403]);
    const winner=a.statusCode===200?black:other, loser=winner===black?other:black;
    assert.equal((await app.inject({method:'GET',url:`/v1/games/${white.id}`,headers:{authorization:`Bearer ${loser}`}})).statusCode,401);
    now+=25*60*60*1000; await app.close(); app=createServer(db,()=>now);
    const retry=await claim(current.invite,winner); assert.equal(retry.statusCode,200); assert.equal(retry.json().game.revision,1);
    cli('reset','--game',white.id);
    assert.equal((await claim(current.invite,winner)).statusCode,410);
    assert.equal((await app.inject({method:'GET',url:`/v1/games/${white.id}`,headers:{authorization:`Bearer ${white.white}`}})).statusCode,410);
    const next=cli('provision'); assert.notEqual(next.id,white.id);
    const fresh=cli('invite','--game',next.id); now+=25*60*60*1000;
    assert.equal((await claim(fresh.invite,candidate())).statusCode,403);
  } finally {await app.close(); rmSync(dir,{recursive:true,force:true});}
});

test('a removed seat credential cannot be reused to claim a new game',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'reused-seat-')),db=join(dir,'game.sqlite');
 const cli=(...args:string[])=>{const p=spawnSync(process.execPath,['--import','tsx','src/cli.ts',...args,'--db',db],{encoding:'utf8'});assert.equal(p.status,0,p.stderr);return JSON.parse(p.stdout);};
 const old=cli('provision','--preassigned');cli('reset','--game',old.id);const fresh=cli('provision');const invite=cli('invite','--game',fresh.id);const app=createServer(db);
 try {const r=await app.inject({method:'POST',url:'/v1/game-joins',headers:{authorization:`Bearer ${old.black}`},payload:{invite:invite.invite}});assert.equal(r.statusCode,403);}
 finally{await app.close();rmSync(dir,{recursive:true,force:true});}
});

test('failed new claims are limited without blocking an accepted claim retry',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'rate-limit-')),db=join(dir,'game.sqlite');
 const cli=(...args:string[])=>{const p=spawnSync(process.execPath,['--import','tsx','src/cli.ts',...args,'--db',db],{encoding:'utf8'});assert.equal(p.status,0,p.stderr);return JSON.parse(p.stdout);};
 const white=cli('provision'),invite=cli('invite','--game',white.id), credential=randomBytes(32).toString('base64url');let now=Date.now();const app=createServer(db,()=>now);
 const claim=(value:string)=>app.inject({method:'POST',url:'/v1/game-joins',headers:{authorization:`Bearer ${credential}`},payload:{invite:value}});
 try {assert.equal((await claim(invite.invite)).statusCode,200);for(let i=0;i<10;i++)assert.equal((await claim('invalid')).statusCode,403);assert.equal((await claim('invalid')).statusCode,429);assert.equal((await claim(invite.invite)).statusCode,200);now+=60001;assert.equal((await claim('invalid')).statusCode,403);}
 finally{await app.close();rmSync(dir,{recursive:true,force:true});}
});
