import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawn, spawnSync } from 'node:child_process';
import https from 'node:https';
import { once } from 'node:events';

test('operator serves provisioned seats over verified HTTPS only', async () => {
  const dir=mkdtempSync(join(tmpdir(),'cute-tls-')), db=join(dir,'game.sqlite'), key=join(dir,'key.pem'), cert=join(dir,'cert.pem');
  const certgen=spawnSync('openssl',['req','-x509','-newkey','rsa:2048','-nodes','-keyout',key,'-out',cert,'-days','1','-subj','/CN=localhost','-addext','subjectAltName=IP:127.0.0.1'],{encoding:'utf8'}); assert.equal(certgen.status,0,certgen.stderr);
  const p=spawnSync(process.execPath,['--import','tsx','src/cli.ts','provision','--db',db,'--preassigned'],{encoding:'utf8'}); assert.equal(p.status,0,p.stderr); const seats=JSON.parse(p.stdout);
  const child=spawn(process.execPath,['--import','tsx','src/cli.ts','serve','--db',db,'--host','127.0.0.1','--port','0','--key',key,'--cert',cert],{stdio:['ignore','pipe','pipe']});
  const exited=once(child,'exit');
  let stderr=''; child.stderr.on('data',chunk=>stderr+=chunk.toString());
  const get=(url:string, credential?:string, ca?:Buffer)=>new Promise<{status:number;body:any}>((resolve,reject)=>{const req=https.get(url,{ca,headers:credential?{authorization:`Bearer ${credential}`}:{},timeout:3000},res=>{let text='';res.on('data',c=>text+=c);res.on('end',()=>resolve({status:res.statusCode!,body:JSON.parse(text)}));});req.on('error',reject);req.on('timeout',()=>req.destroy(new Error('timeout')));});
  try {
    const [chunk]=await Promise.race([once(child.stdout,'data'),exited.then(()=>{throw Error(`server exited: ${stderr}`);})]);
    const url=String(chunk).trim()+`/v1/games/${seats.id}`, ca=readFileSync(cert);
    await assert.rejects(get(url,seats.white));
    assert.equal((await get(url,undefined,ca)).status,401);
    for (const seat of ['white','black']) { const res=await get(url,seats[seat],ca);assert.equal(res.status,200);assert.equal(res.body.seat,seat); }
  } finally { child.kill('SIGTERM'); await exited.catch(()=>{}); rmSync(dir,{recursive:true,force:true}); }
});
