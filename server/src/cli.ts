import { Store } from './store.js';
import { createServer } from './server.js';
import { readFileSync } from 'node:fs';
const args = process.argv.slice(2), command=args.shift();
const option=(name:string)=>{const n=args.indexOf(name); if(n<0 || !args[n+1] || args[n+1].startsWith('--')) throw new Error(`Missing ${name}`); return args[n+1];};
try {
  const db=option('--db');
  if(command==='serve') {
    const host=option('--host'), port=Number(option('--port'));
    if(!Number.isInteger(port)||port<0||port>65535) throw new Error('Invalid port');
    const app=createServer(db,Date.now,{key:readFileSync(option('--key')),cert:readFileSync(option('--cert'))});
    try { const address=await app.listen({host,port}); console.log(address); }
    catch(e) { await app.close(); throw e; }
  } else {
  const store=new Store(db);
  try {
    if (command==='provision') console.log(JSON.stringify(store.provision(args.includes('--preassigned'))));
    else if(command==='invite') console.log(JSON.stringify(store.issueInvite(option('--game'))));
    else if(command==='reset') { store.reset(option('--game')); console.log(JSON.stringify({removed:true})); }
    else throw new Error('Unknown command');
  } finally { store.close(); }
  }
} catch(e) { console.error(e instanceof Error?e.message:'Command failed'); process.exitCode=1; }
