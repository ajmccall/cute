import { test } from 'node:test';
import assert from 'node:assert/strict';
import { randomBytes, randomUUID, createHash } from 'node:crypto';
import { DatabaseSync } from 'node:sqlite';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { Chess } from 'chess.js';
import { createServer } from '../src/server.js';

test('accepted legacy claim retries survive upgrade, rate limiting and restart',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'claim-retry-')),db=join(dir,'db'),id=randomUUID();
 const secret=(n:number)=>randomBytes(n).toString('base64url'),hash=(s:string)=>createHash('sha256').update(Buffer.from(s,'base64url')).digest('hex');
 const white=secret(32),black=secret(32),invite=secret(16);const sql=new DatabaseSync(db);
 sql.exec(`CREATE TABLE games (id TEXT PRIMARY KEY, white TEXT NOT NULL, black TEXT, data TEXT, removed INTEGER NOT NULL DEFAULT 0, invite TEXT, expires INTEGER, claimInvite TEXT); CREATE TABLE receipts (game TEXT NOT NULL, seat TEXT NOT NULL, actionId TEXT NOT NULL, payload TEXT NOT NULL, revision INTEGER NOT NULL, PRIMARY KEY(game,seat,actionId)); PRAGMA user_version=1;`);
 const game={id,revision:1,state:'playing',fen:new Chess().fen(),captures:{white:[],black:[]},stake:1,nextDoubler:null,pendingDouble:null,result:null};
 sql.prepare('INSERT INTO games(id,white,black,data,claimInvite) VALUES (?,?,?,?,?)').run(id,hash(white),hash(black),JSON.stringify(game),hash(invite));sql.close();
 let app=createServer(db);const claim=(value:string)=>app.inject({method:'POST',url:'/v1/game-joins',headers:{authorization:`Bearer ${black}`},payload:{invite:value}});
 try {for(let i=0;i<10;i++)assert.equal((await claim('invalid')).statusCode,403);assert.equal((await claim('invalid')).statusCode,429);assert.equal((await claim(invite)).statusCode,200);await app.close();app=createServer(db);const retry=await claim(invite);assert.equal(retry.statusCode,200);assert.equal(retry.json().game.id,id);}
 finally {await app.close();rmSync(dir,{recursive:true,force:true});}
});
