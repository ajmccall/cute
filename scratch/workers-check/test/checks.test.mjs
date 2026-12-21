// The findings in docs/research/workers-runtime.md, as assertions against the Worker and its object.
import { exports } from 'cloudflare:workers';
import { it, expect } from 'vitest';
const get = async (path) => (await exports.default.fetch(`https://check.test${path}`)).json();

it('SQL: user_version, journal_mode and busy_timeout are refused; CREATE INDEX and transactionSync work', async () => {
  const r = await get('/sql');
  expect(r.bootstrap).toEqual({ ok: true, value: { before: 0, after: 6 } });
  for (const k of ['userVersion', 'journalMode', 'busyTimeout']) expect(r[k].error).toMatch(/SQLITE_AUTH/);
  expect(r.beginInExec.error).toMatch(/transactionSync/);
  expect(r.explainUsesIndex.value[0]).toMatch(/USING INDEX matchmaking_reason_deadline/);
  expect(r.rollbackOnThrow.value).toBe(0);
  expect(r.innerThrowOuterCommits.value).toEqual(['outer']);
});
it('chess.js runs unchanged', async () => {
  expect((await get('/chess')).value).toMatchObject({ checkmate: true, scholarMate: true, legalFromStart: 20 });
});
it('node:crypto verifies an RS256 signature from a JWK', async () => {
  expect((await get('/crypto')).value).toMatchObject({ keyType: 'rsa', good: true, tampered: false });
});
// new Function is refused under wrangler dev, but the test pool allows it (it needs it to load test modules), so tests can't catch it.
it('Ajv standalone and @cfworker/json-schema validate; the test pool, unlike wrangler dev, allows new Function', async () => {
  const v = (await get('/validate')).value;
  expect(v.ajvStandalone).toEqual({ good: true, bad: false });
  expect(v.cfworker).toEqual({ good: true, bad: false });
  expect(v.newFunction).toEqual({ ok: true, value: 1 });
});
