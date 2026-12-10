import { test } from 'node:test';
import assert from 'node:assert/strict';
import { randomBytes, randomUUID } from 'node:crypto';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createServer } from '../src/server.js';

const secret=()=>randomBytes(32).toString('base64url');
test('two installations match into one game and retain distinct seats',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'matchmaking-')),app=createServer(join(dir,'db'));
 const joinGame=(installation:string,credential:string)=>app.inject({method:'POST',url:'/v1/matchmaking/joins',headers:{authorization:`Bearer ${installation}`},payload:{joinId:randomUUID(),credential}});
 try {
  const first=await joinGame(secret(),secret()),second=await joinGame(secret(),secret());
  assert.equal(first.statusCode,200);assert.equal(first.json().game.state,'waiting');
  assert.equal(second.statusCode,200);assert.equal(second.json().game.state,'playing');
  assert.equal(first.json().game.id,second.json().game.id);assert.notEqual(first.json().seat,second.json().seat);
 } finally {await app.close();rmSync(dir,{recursive:true,force:true});}
});

test('expired waiting seat and accepted join retry remain resolved after restart',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'expiry-')),db=join(dir,'db');let now=1000,app=createServer(db,()=>now);
 const installation=secret(),credential=secret(),body={joinId:randomUUID(),credential};
 const request=()=>app.inject({method:'POST',url:'/v1/matchmaking/joins',headers:{authorization:`Bearer ${installation}`},payload:body});
 try {
  const first=await request();assert.equal(first.statusCode,200);const id=first.json().game.id;
  await app.close();now+=86400000;app=createServer(db,()=>now);
  const retry=await request();assert.equal(retry.statusCode,410);assert.equal(retry.json().error,'gameExpired');
  const read=await app.inject({method:'GET',url:`/v1/games/${id}`,headers:{authorization:`Bearer ${credential}`}});assert.equal(read.statusCode,410);assert.equal(read.json().error,'gameExpired');
  const next=await app.inject({method:'POST',url:'/v1/matchmaking/joins',headers:{authorization:`Bearer ${installation}`},payload:{joinId:randomUUID(),credential:secret()}});assert.equal(next.statusCode,200);assert.notEqual(next.json().game.id,id);
 }finally{await app.close();rmSync(dir,{recursive:true,force:true});}
});

test('cancellation and matching are atomic and retries survive restart',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'cancel-')),db=join(dir,'db');let app=createServer(db);
 const a=secret(),b=secret(),ca=secret(),cb=secret();
 const joinGame=(i:string,c:string)=>app.inject({method:'POST',url:'/v1/matchmaking/joins',headers:{authorization:`Bearer ${i}`},payload:{joinId:randomUUID(),credential:c}});
 try {
  const first=await joinGame(a,ca);const id=first.json().game.id,cancelId=randomUUID();
  const cancel=()=>app.inject({method:'POST',url:`/v1/games/${id}/cancel-waiting`,headers:{authorization:`Bearer ${ca}`},payload:{cancelId}});
  const [cancelled,second]=await Promise.all([cancel(),joinGame(b,cb)]);assert.equal(cancelled.statusCode,200);assert.equal(second.statusCode,200);
  if(cancelled.json().outcome==='cancelled') assert.notEqual(second.json().game.id,id);
  else {assert.equal(cancelled.json().outcome,'matched');assert.equal(second.json().game.id,id);}
  await app.close();app=createServer(db);const retry=await cancel();assert.equal(retry.statusCode,200);assert.equal(retry.json().outcome,cancelled.json().outcome);
 }finally{await app.close();rmSync(dir,{recursive:true,force:true});}
});

test('legacy seats can be associated without losing their game and block joining until finished',async()=>{
 const {spawnSync}=await import('node:child_process');const dir=mkdtempSync(join(tmpdir(),'legacy-')),db=join(dir,'db');
 const cli=spawnSync(process.execPath,['--import','tsx','src/cli.ts','provision','--db',db,'--preassigned'],{encoding:'utf8'});assert.equal(cli.status,0,cli.stderr);const old=JSON.parse(cli.stdout),installation=secret();let app=createServer(db);
 const associate=()=>app.inject({method:'POST',url:`/v1/games/${old.id}/associate`,headers:{authorization:`Bearer ${old.white}`},payload:{installation}});
 const next=()=>app.inject({method:'POST',url:'/v1/matchmaking/joins',headers:{authorization:`Bearer ${installation}`},payload:{joinId:randomUUID(),credential:secret()}});
 try {
  assert.equal((await associate()).statusCode,200);assert.equal((await associate()).statusCode,200);assert.equal((await next()).json().error,'activeGame');
  const resign=await app.inject({method:'POST',url:`/v1/games/${old.id}/actions`,headers:{authorization:`Bearer ${old.white}`},payload:{kind:'resign',actionId:randomUUID(),expectedRevision:0}});assert.equal(resign.statusCode,200);
  assert.equal((await next()).statusCode,200);
  const read=await app.inject({method:'GET',url:`/v1/games/${old.id}`,headers:{authorization:`Bearer ${old.black}`}});assert.equal(read.json().game.state,'finished');
 }finally{await app.close();rmSync(dir,{recursive:true,force:true});}
});

test('concurrent joins pair once, preserve order and isolate authenticated games',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'pairs-')),db=join(dir,'db');let clock=10;const app=createServer(db,()=>clock++);
 const players=Array.from({length:6},()=>({installation:secret(),credential:secret(),joinId:randomUUID()}));
 const send=(p:typeof players[number])=>app.inject({method:'POST',url:'/v1/matchmaking/joins',headers:{authorization:`Bearer ${p.installation}`},payload:{credential:p.credential,joinId:p.joinId}});
 try {
  const replies=await Promise.all(players.map(send));assert.ok(replies.every(r=>r.statusCode===200));
  const games=replies.map(r=>r.json().game.id);assert.equal(games[0],games[1]);assert.equal(games[2],games[3]);assert.equal(games[4],games[5]);assert.equal(new Set(games).size,3);
  const unauthorized=await app.inject({method:'GET',url:`/v1/games/${games[0]}`,headers:{authorization:`Bearer ${players[2].credential}`}});assert.equal(unauthorized.statusCode,401);
  const retry=await send(players[0]);assert.equal(retry.statusCode,200);assert.equal(retry.json().game.id,games[0]);assert.equal(retry.json().game.state,'playing');
  const duplicate=await app.inject({method:'POST',url:'/v1/matchmaking/joins',headers:{authorization:`Bearer ${players[0].installation}`},payload:{joinId:players[0].joinId,credential:secret()}});assert.equal(duplicate.statusCode,409);assert.equal(duplicate.json().error,'actionIdReused');
  const active=await send({...players[0],joinId:randomUUID(),credential:secret()});assert.equal(active.statusCode,409);assert.equal(active.json().error,'activeGame');
 }finally{await app.close();rmSync(dir,{recursive:true,force:true});}
});

test('a committed matchmaking reply dropped on the wire can be retried after restart',async()=>{
 const http=await import('node:http');const dir=mkdtempSync(join(tmpdir(),'lost-match-')),db=join(dir,'db');let app=createServer(db),address=await app.listen({host:'127.0.0.1',port:0});
 const proxy=http.createServer((req,res)=>{const upstream=http.request(new URL(req.url!,address),{method:req.method,headers:req.headers},r=>{r.resume();r.on('end',()=>res.destroy());});upstream.on('error',()=>res.destroy());req.pipe(upstream);});
 await new Promise<void>(resolve=>proxy.listen(0,'127.0.0.1',resolve));const bound=proxy.address();if(!bound||typeof bound==='string')throw Error('no address');
 const p={installation:secret(),credential:secret(),joinId:randomUUID()};
 const post=(base:string)=>new Promise<any>((resolve,reject)=>{const request=http.request(base+'/v1/matchmaking/joins',{method:'POST',headers:{authorization:`Bearer ${p.installation}`,'content-type':'application/json'}},r=>{let body='';r.on('data',x=>body+=x);r.on('end',()=>resolve(JSON.parse(body)));});request.on('error',reject);request.end(JSON.stringify({credential:p.credential,joinId:p.joinId}));});
 try {
  await assert.rejects(post(`http://127.0.0.1:${bound.port}`));await app.close();app=createServer(db);address=await app.listen({host:'127.0.0.1',port:0});
  const retry=await post(address),again=await post(address);assert.equal(retry.game.state,'waiting');assert.equal(retry.game.id,again.game.id);assert.equal(retry.seat,again.seat);
 }finally{await app.close();await new Promise<void>((resolve,reject)=>proxy.close(e=>e?reject(e):resolve()));rmSync(dir,{recursive:true,force:true});}
});

test('matching before cancel reports the started game rather than cancellation',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'match-wins-')),app=createServer(join(dir,'db'));const a=secret(),b=secret(),ca=secret(),cb=secret();
 const add=(i:string,c:string)=>app.inject({method:'POST',url:'/v1/matchmaking/joins',headers:{authorization:`Bearer ${i}`},payload:{joinId:randomUUID(),credential:c}});
 try {
  const first=await add(a,ca),id=first.json().game.id;await add(b,cb);
  const cancel=await app.inject({method:'POST',url:`/v1/games/${id}/cancel-waiting`,headers:{authorization:`Bearer ${ca}`},payload:{cancelId:randomUUID()}});assert.equal(cancel.statusCode,200);assert.equal(cancel.json().outcome,'matched');assert.equal(cancel.json().game.state,'playing');
  const unauthorized=await app.inject({method:'POST',url:`/v1/games/${id}/cancel-waiting`,headers:{authorization:`Bearer ${secret()}`},payload:{cancelId:randomUUID()}});assert.equal(unauthorized.statusCode,401);
 }finally{await app.close();rmSync(dir,{recursive:true,force:true});}
});

test('migrating a version 1 database preserves legacy game and action receipts',async()=>{
 const {DatabaseSync}=await import('node:sqlite');const {createHash}=await import('node:crypto');const {Chess}=await import('chess.js');
 const dir=mkdtempSync(join(tmpdir(),'migrate-')),db=join(dir,'db'),white=secret(),black=secret(),id=randomUUID(),actionId=randomUUID();const digest=(s:string)=>createHash('sha256').update(Buffer.from(s,'base64url')).digest('hex');
 const sqlite=new DatabaseSync(db);sqlite.exec(`CREATE TABLE games (id TEXT PRIMARY KEY, white TEXT NOT NULL, black TEXT, data TEXT, removed INTEGER NOT NULL DEFAULT 0, invite TEXT, expires INTEGER, claimInvite TEXT); CREATE TABLE receipts (game TEXT NOT NULL, seat TEXT NOT NULL, actionId TEXT NOT NULL, payload TEXT NOT NULL, revision INTEGER NOT NULL, PRIMARY KEY(game, seat, actionId)); PRAGMA user_version=1;`);
 const chess=new Chess();chess.move('e4');const game={id,revision:1,state:'playing',fen:chess.fen(),captures:{white:[],black:[]},stake:1,nextDoubler:null,pendingDouble:null,result:null};const action={actionId,expectedRevision:0,kind:'move',from:'e2',to:'e4'};
 sqlite.prepare('INSERT INTO games(id,white,black,data) VALUES (?,?,?,?)').run(id,digest(white),digest(black),JSON.stringify(game));sqlite.prepare('INSERT INTO receipts VALUES (?,?,?,?,?)').run(id,'white',actionId,JSON.stringify(action),1);sqlite.close();
 const app=createServer(db);try {const read=await app.inject({method:'GET',url:`/v1/games/${id}`,headers:{authorization:`Bearer ${black}`}});assert.equal(read.json().game.fen,game.fen);const retry=await app.inject({method:'POST',url:`/v1/games/${id}/actions`,headers:{authorization:`Bearer ${white}`},payload:action});assert.equal(retry.statusCode,200);assert.equal(retry.json().acceptedRevision,1);}finally{await app.close();rmSync(dir,{recursive:true,force:true});}
});

test('an action in one matched game leaves another pair unchanged across restart',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'isolated-')),db=join(dir,'db');let app=createServer(db);
 const players=Array.from({length:4},()=>({i:secret(),c:secret()}));
 try {
  const games=[];for(const p of players) games.push((await app.inject({method:'POST',url:'/v1/matchmaking/joins',headers:{authorization:`Bearer ${p.i}`},payload:{joinId:randomUUID(),credential:p.c}})).json());
  const white=games[0].seat==='white'?players[0]:players[1];const move=await app.inject({method:'POST',url:`/v1/games/${games[0].game.id}/actions`,headers:{authorization:`Bearer ${white.c}`},payload:{actionId:randomUUID(),expectedRevision:1,kind:'move',from:'e2',to:'e4'}});assert.equal(move.statusCode,200);assert.equal(move.json().game.revision,2);
  await app.close();app=createServer(db);const other=await app.inject({method:'GET',url:`/v1/games/${games[2].game.id}`,headers:{authorization:`Bearer ${players[2].c}`}});assert.equal(other.statusCode,200);assert.equal(other.json().game.revision,1);assert.equal(other.json().game.fen,games[3].game.fen);
 }finally{await app.close();rmSync(dir,{recursive:true,force:true});}
});

test('legacy operator invite cannot bypass matchmaking seat ownership',async()=>{
 const {spawnSync}=await import('node:child_process');const dir=mkdtempSync(join(tmpdir(),'no-invite-')),db=join(dir,'db'),app=createServer(db);
 try {
  // A white creator has the legacy database shape of an open Black seat.
  let candidate:any;
  for(let n=0;n<100;n++) {const r=await app.inject({method:'POST',url:'/v1/matchmaking/joins',headers:{authorization:`Bearer ${secret()}`},payload:{joinId:randomUUID(),credential:secret()}});if(r.json().game.state==='waiting'&&r.json().seat==='white'){candidate=r.json();break;}}
  assert.ok(candidate,'random white creator');
  const attempt=spawnSync(process.execPath,['--import','tsx','src/cli.ts','invite','--db',db,'--game',candidate.game.id],{encoding:'utf8'});assert.notEqual(attempt.status,0);
 }finally{await app.close();rmSync(dir,{recursive:true,force:true});}
});

test('a removed legacy seat gives definitive association evidence and permits a fresh join after restart',async()=>{
 const {spawnSync}=await import('node:child_process');const dir=mkdtempSync(join(tmpdir(),'removed-legacy-')),db=join(dir,'db');
 const provision=spawnSync(process.execPath,['--import','tsx','src/cli.ts','provision','--db',db,'--preassigned'],{encoding:'utf8'});assert.equal(provision.status,0);const old=JSON.parse(provision.stdout);
 const reset=spawnSync(process.execPath,['--import','tsx','src/cli.ts','reset','--db',db,'--game',old.id],{encoding:'utf8'});assert.equal(reset.status,0);
 const installation=secret();let app=createServer(db);
 const associate=(credential:string)=>app.inject({method:'POST',url:`/v1/games/${old.id}/associate`,headers:{authorization:`Bearer ${credential}`},payload:{installation}});
 try {
  const denied=await associate(secret());assert.equal(denied.statusCode,401);assert.equal(denied.json().error,'invalidCredential');
  const removed=await associate(old.white);assert.equal(removed.statusCode,410);assert.deepEqual(removed.json(),{error:'gameRemoved'});
  await app.close();app=createServer(db);
  assert.deepEqual((await associate(old.white)).json(),{error:'gameRemoved'});
  const next=await app.inject({method:'POST',url:'/v1/matchmaking/joins',headers:{authorization:`Bearer ${installation}`},payload:{joinId:randomUUID(),credential:secret()}});assert.equal(next.statusCode,200);assert.notEqual(next.json().game.id,old.id);
 }finally{await app.close();rmSync(dir,{recursive:true,force:true});}
});

test('expired and cancelled seats yield definitive association errors and allow a fresh join',async()=>{
 for(const reason of ['gameExpired','gameCancelled'] as const) {
  const dir=mkdtempSync(join(tmpdir(),'removed-association-')),db=join(dir,'db');let now=1000,app=createServer(db,()=>now);
  const installation=secret(),credential=secret();
  try {
   const first=await app.inject({method:'POST',url:'/v1/matchmaking/joins',headers:{authorization:`Bearer ${installation}`},payload:{joinId:randomUUID(),credential}});assert.equal(first.statusCode,200);const id=first.json().game.id;
   if(reason==='gameExpired') now+=86400000;
   else {const cancel=await app.inject({method:'POST',url:`/v1/games/${id}/cancel-waiting`,headers:{authorization:`Bearer ${credential}`},payload:{cancelId:randomUUID()}});assert.equal(cancel.json().outcome,'cancelled');}
   await app.close();app=createServer(db,()=>now);
   const associate=await app.inject({method:'POST',url:`/v1/games/${id}/associate`,headers:{authorization:`Bearer ${credential}`},payload:{installation}});assert.equal(associate.statusCode,410);assert.deepEqual(associate.json(),{error:reason});
   const next=await app.inject({method:'POST',url:'/v1/matchmaking/joins',headers:{authorization:`Bearer ${installation}`},payload:{joinId:randomUUID(),credential:secret()}});assert.equal(next.statusCode,200);assert.notEqual(next.json().game.id,id);
  }finally{await app.close();rmSync(dir,{recursive:true,force:true});}
 }
});

test('upgraded legacy waiter cancels durably without releasing an invite',async()=>{
 const {DatabaseSync}=await import('node:sqlite');const {createHash}=await import('node:crypto');
 const dir=mkdtempSync(join(tmpdir(),'legacy-cancel-')),db=join(dir,'db'),white=secret(),installation=secret(),invite=randomBytes(16).toString('base64url'),id=randomUUID(),cancelId=randomUUID();
 const hash=(s:string)=>createHash('sha256').update(Buffer.from(s,'base64url')).digest('hex');
 const sqlite=new DatabaseSync(db);sqlite.exec(`CREATE TABLE games (id TEXT PRIMARY KEY, white TEXT NOT NULL, black TEXT, data TEXT, removed INTEGER NOT NULL DEFAULT 0, invite TEXT, expires INTEGER, claimInvite TEXT); CREATE TABLE receipts (game TEXT NOT NULL, seat TEXT NOT NULL, actionId TEXT NOT NULL, payload TEXT NOT NULL, revision INTEGER NOT NULL, PRIMARY KEY(game, seat, actionId)); PRAGMA user_version=1;`);
 const game={id,revision:0,state:'waiting',fen:null,captures:{white:[],black:[]},stake:1,nextDoubler:null,pendingDouble:null,result:null};
 sqlite.prepare('INSERT INTO games(id,white,data,invite,expires) VALUES (?,?,?,?,?)').run(id,hash(white),JSON.stringify(game),hash(invite),Date.now()+86400000);sqlite.close();
 let app=createServer(db);
 const post=(path:string,credential:string,payload:object)=>app.inject({method:'POST',url:path,headers:{authorization:`Bearer ${credential}`},payload});
 const cancel=(credential=white)=>post(`/v1/games/${id}/cancel-waiting`,credential,{cancelId});
 try {
  assert.equal((await post(`/v1/games/${id}/associate`,white,{installation})).statusCode,200);
  assert.equal((await cancel(secret())).statusCode,401);
  const result=await cancel();assert.equal(result.statusCode,200);assert.deepEqual(result.json(),{outcome:'cancelled'});
  await app.close();app=createServer(db);
  assert.deepEqual((await cancel()).json(),{outcome:'cancelled'});
  const read=await app.inject({method:'GET',url:`/v1/games/${id}`,headers:{authorization:`Bearer ${white}`}});assert.equal(read.statusCode,410);assert.deepEqual(read.json(),{error:'gameCancelled'});
  const claim=await post('/v1/game-joins',secret(),{invite});assert.equal(claim.statusCode,403);
  const next=await post('/v1/matchmaking/joins',installation,{joinId:randomUUID(),credential:secret()});assert.equal(next.statusCode,200);assert.notEqual(next.json().game.id,id);
 }finally{await app.close();rmSync(dir,{recursive:true,force:true});}
});

test('legacy invite claim and cancellation serialize in either order',async()=>{
 const {spawnSync}=await import('node:child_process');
 for(const claimFirst of [false,true]) {
  const dir=mkdtempSync(join(tmpdir(),'legacy-race-')),db=join(dir,'db');
  const cli=(...args:string[])=>{const r=spawnSync(process.execPath,['--import','tsx','src/cli.ts',...args],{encoding:'utf8'});assert.equal(r.status,0,r.stderr);return JSON.parse(r.stdout);};
  const old=cli('provision','--db',db),invitation=cli('invite','--db',db,'--game',old.id),black=secret(),installation=secret(),cancelId=randomUUID();let app=createServer(db);
  const post=(url:string,credential:string,payload:object)=>app.inject({method:'POST',url,headers:{authorization:`Bearer ${credential}`},payload});
  const cancel=(credential=old.white)=>post(`/v1/games/${old.id}/cancel-waiting`,credential,{cancelId});
  const claim=()=>post('/v1/game-joins',black,{invite:invitation.invite});
  try {
   assert.equal((await post(`/v1/games/${old.id}/associate`,old.white,{installation})).statusCode,200);
   const [first,second]=await Promise.all(claimFirst?[claim(),cancel()]:[cancel(),claim()]);const result=claimFirst?second:first,claimed=claimFirst?first:second;
   assert.equal(result.statusCode,200);
   if(claimFirst) {
    assert.equal(claimed.statusCode,200);assert.equal(result.json().outcome,'matched');assert.equal(result.json().game.state,'playing');
    const other=await cancel(black);assert.equal(other.statusCode,422);
   } else {assert.equal(result.json().outcome,'cancelled');assert.equal(claimed.statusCode,403);}
   await app.close();app=createServer(db);
   const retry=await cancel();assert.equal(retry.statusCode,200);assert.equal(retry.json().outcome,claimFirst?'matched':'cancelled');
  }finally{await app.close();rmSync(dir,{recursive:true,force:true});}
 }
});

test('legacy waiter cancellation and new matchmaking join do not pair',async()=>{
 const {spawnSync}=await import('node:child_process');const dir=mkdtempSync(join(tmpdir(),'legacy-new-')),db=join(dir,'db');
 const provision=spawnSync(process.execPath,['--import','tsx','src/cli.ts','provision','--db',db],{encoding:'utf8'});assert.equal(provision.status,0,provision.stderr);const old=JSON.parse(provision.stdout),app=createServer(db);
 try {
  const [cancel,next]=await Promise.all([
   app.inject({method:'POST',url:`/v1/games/${old.id}/cancel-waiting`,headers:{authorization:`Bearer ${old.white}`},payload:{cancelId:randomUUID()}}),
   app.inject({method:'POST',url:'/v1/matchmaking/joins',headers:{authorization:`Bearer ${secret()}`},payload:{joinId:randomUUID(),credential:secret()}})
  ]);
  assert.equal(cancel.statusCode,200);assert.equal(cancel.json().outcome,'cancelled');assert.equal(next.statusCode,200);assert.notEqual(next.json().game.id,old.id);
 }finally{await app.close();rmSync(dir,{recursive:true,force:true});}
});
