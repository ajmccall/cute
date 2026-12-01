import { Store } from './store.js';
const args = process.argv.slice(2), command=args.shift();
const option=(name:string)=>{const n=args.indexOf(name); if(n<0 || !args[n+1] || args[n+1].startsWith('--')) throw new Error(`Missing ${name}`); return args[n+1];};
try {
  const db=option('--db');
  const store=new Store(db);
  try {
    if (command==='provision') console.log(JSON.stringify(store.provision(args.includes('--preassigned'))));
    else if(command==='invite') console.log(JSON.stringify(store.issueInvite(option('--game'))));
    else if(command==='reset') { store.reset(option('--game')); console.log(JSON.stringify({removed:true})); }
    else throw new Error('Unknown command');
  } finally { store.close(); }
} catch(e) { console.error(e instanceof Error?e.message:'Command failed'); process.exitCode=1; }
