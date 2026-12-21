// Does a second test see rows the first test wrote into the same Durable Object, and does reset() clear them?
import { env, runInDurableObject, reset } from 'cloudflare:test';
import { describe, it, expect } from 'vitest';
const rows = (state) => state.storage.sql.exec('SELECT COUNT(*) AS n FROM matchmaking').one().n;
const insert = (state) => state.storage.sql.exec("INSERT INTO matchmaking VALUES (?, 1, 2, NULL)", crypto.randomUUID());
const main = () => env.PROBE.get(env.PROBE.idFromName('main'));

describe('without reset()', () => {
  it('first test writes one row', async () => {
    expect(await runInDurableObject(main(), (_, state) => { insert(state); return rows(state); })).toBe(1);
  });
  it('second test sees the first test\'s row', async () => {
    expect(await runInDurableObject(main(), (_, state) => rows(state))).toBe(1);
  });
});
describe('with reset()', () => {
  it('reset() deletes it', async () => {
    await reset();
    expect(await runInDurableObject(main(), (_, state) => rows(state))).toBe(0);
  });
});
describe('left behind for the other file', () => {
  it('writes two rows and does not reset', async () => {
    expect(await runInDurableObject(main(), (_, state) => { insert(state); insert(state); return rows(state); })).toBe(2);
  });
});
