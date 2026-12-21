// A second test file: does it start with the rows the first file left?
import { env, runInDurableObject } from 'cloudflare:test';
import { it, expect } from 'vitest';
it('a new file starts empty', async () => {
  const stub = env.PROBE.get(env.PROBE.idFromName('main'));
  expect(await runInDurableObject(stub, (_, state) => { state.storage.sql.exec("INSERT INTO matchmaking VALUES ('x', 1, 2, NULL)"); return state.storage.sql.exec('SELECT COUNT(*) AS n FROM matchmaking').one().n; })).toBe(1);
});
