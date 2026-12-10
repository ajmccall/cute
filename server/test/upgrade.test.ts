import { test } from 'node:test';
import assert from 'node:assert/strict';
import { DatabaseSync } from 'node:sqlite';
import { createHash, randomBytes, randomUUID } from 'node:crypto';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createServer } from '../src/server.js';

const secret=()=>randomBytes(32).toString('base64url');
const hash=(s:string)=>createHash('sha256').update(Buffer.from(s,'base64url')).digest('hex');
test('v1 and v2 legacy waiters are removed on upgrade, while current joins survive restart',async()=>{
 for(const version of [1,2]) {
  const dir=mkdtempSync(join(tmpdir(),'upgrade-')),db=join(dir,'db'),id=randomUUID(),white=secret(),invite=randomBytes(16).toString('base64url');
  const sql=new DatabaseSync(db);sql.exec(`CREATE TABLE games (id TEXT PRIMARY KEY, white TEXT NOT NULL, black TEXT, data TEXT, removed INTEGER NOT NULL DEFAULT 0, invite TEXT, expires INTEGER, claimInvite TEXT); CREATE TABLE receipts (game TEXT NOT NULL, seat TEXT NOT NULL, actionId TEXT NOT NULL, payload TEXT NOT NULL, revision INTEGER NOT NULL, PRIMARY KEY(game,seat,actionId));`);
  if(version===2) sql.exec(`CREATE TABLE matchmaking (game TEXT PRIMARY KEY, created INTEGER NOT NULL, deadline INTEGER NOT NULL, creator TEXT NOT NULL, reason TEXT); CREATE TABLE installations (installation TEXT PRIMARY KEY, game TEXT NOT NULL, seat TEXT NOT NULL, UNIQUE(game,seat)); CREATE TABLE joins (installation TEXT NOT NULL, joinId TEXT NOT NULL, credential TEXT NOT NULL, game TEXT NOT NULL, seat TEXT NOT NULL, PRIMARY KEY(installation,joinId)); CREATE TABLE cancellations (game TEXT NOT NULL, seat TEXT NOT NULL, cancelId TEXT NOT NULL, outcome TEXT NOT NULL, PRIMARY KEY(game,seat,cancelId));`);
  sql.exec(`PRAGMA user_version=${version}`);const game={id,revision:0,state:'waiting',fen:null,captures:{white:[],black:[]},stake:1,nextDoubler:null,pendingDouble:null,result:null};sql.prepare('INSERT INTO games(id,white,data,invite,expires) VALUES (?,?,?,?,?)').run(id,hash(white),JSON.stringify(game),hash(invite),Date.now()+86400000);sql.close();
  let app=createServer(db);const installation=secret(),credential=secret(),body={joinId:randomUUID(),credential};
  const post=(url:string,token:string,payload:object)=>app.inject({method:'POST',url,headers:{authorization:`Bearer ${token}`},payload});
  try {
   assert.equal((await app.inject({method:'GET',url:`/v1/games/${id}`,headers:{authorization:`Bearer ${white}`}})).json().error,'gameRemoved');
   assert.equal((await post(`/v1/games/${id}/associate`,white,{installation})).json().error,'gameRemoved');
   assert.equal((await post('/v1/game-joins',secret(),{invite})).statusCode,403);
   const first=await post('/v1/matchmaking/joins',installation,body);assert.equal(first.statusCode,200);assert.notEqual(first.json().game.id,id);
   await app.close();app=createServer(db);
   const retry=await post('/v1/matchmaking/joins',installation,body);assert.equal(retry.json().game.id,first.json().game.id);
   assert.equal((await post(`/v1/games/${id}/associate`,white,{installation})).json().error,'gameRemoved');
  } finally {await app.close();rmSync(dir,{recursive:true,force:true});}
 }
});

test('operator cannot create or invite an unmatched legacy game',async()=>{
 const {spawnSync}=await import('node:child_process');const dir=mkdtempSync(join(tmpdir(),'legacy-cli-')),db=join(dir,'db');
 const cli=(...args:string[])=>spawnSync(process.execPath,['--import','tsx','src/cli.ts',...args,'--db',db],{encoding:'utf8'});
 try {assert.notEqual(cli('provision').status,0);assert.notEqual(cli('invite','--game',randomUUID()).status,0);assert.equal(cli('provision','--preassigned').status,0);}
 finally {rmSync(dir,{recursive:true,force:true});}
});

test('invite endpoint never claims a new seat',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'disabled-claim-')),db=join(dir,'db'),id=randomUUID(),white=secret(),invite=randomBytes(16).toString('base64url');const app=createServer(db);
 const sql=new DatabaseSync(db);const game={id,revision:0,state:'waiting',fen:null,captures:{white:[],black:[]},stake:1,nextDoubler:null,pendingDouble:null,result:null};sql.prepare('INSERT INTO games(id,white,data,invite,expires) VALUES (?,?,?,?,?)').run(id,hash(white),JSON.stringify(game),hash(invite),Date.now()+86400000);sql.close();
 try {const claim=await app.inject({method:'POST',url:'/v1/game-joins',headers:{authorization:`Bearer ${secret()}`},payload:{invite}});assert.equal(claim.statusCode,403);}
 finally {await app.close();rmSync(dir,{recursive:true,force:true});}
});

test('v2 matchmaking waiting and accepted join receipts survive migration and restart',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'upgrade-current-')),db=join(dir,'db');let app=createServer(db);const installation=secret(),credential=secret(),body={joinId:randomUUID(),credential};
 const send=()=>app.inject({method:'POST',url:'/v1/matchmaking/joins',headers:{authorization:`Bearer ${installation}`},payload:body});
 try {
  const first=await send();assert.equal(first.statusCode,200);await app.close();const sql=new DatabaseSync(db);sql.exec('PRAGMA user_version=2');sql.close();
  app=createServer(db);const retry=await send();assert.deepEqual(retry.json(),first.json());
  const second=await app.inject({method:'POST',url:'/v1/matchmaking/joins',headers:{authorization:`Bearer ${secret()}`},payload:{joinId:randomUUID(),credential:secret()}});assert.equal(second.json().game.id,first.json().game.id);assert.equal(second.json().game.state,'playing');
  await app.close();app=createServer(db);const final=await send();assert.equal(final.json().game.id,first.json().game.id);assert.equal(final.json().game.state,'playing');
 } finally {await app.close();rmSync(dir,{recursive:true,force:true});}
});
