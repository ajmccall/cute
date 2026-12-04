import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from '../src/server.js';

test('malformed JSON and unsupported fields return stable invalidRequest without storage detail',async()=>{
 const app=createServer();
 try {
  const malformed=await app.inject({method:'POST',url:'/v1/game-joins',headers:{'content-type':'application/json'},payload:'{'});
  assert.equal(malformed.statusCode,400);assert.deepEqual(malformed.json(),{error:'invalidRequest'});
  const extra=await app.inject({method:'POST',url:'/v1/game-joins',payload:{invite:'x',extra:true}});
  assert.equal(extra.statusCode,400);assert.deepEqual(extra.json(),{error:'invalidRequest'});
  const unsupported=await app.inject({method:'POST',url:'/v1/game-joins',headers:{'content-type':'text/plain'},payload:'x'});
  assert.equal(unsupported.statusCode,400);assert.deepEqual(unsupported.json(),{error:'invalidRequest'});
 }finally{await app.close();}
});
