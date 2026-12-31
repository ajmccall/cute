import { runInDurableObject } from 'cloudflare:test';
import { env } from 'cloudflare:workers';
import { randomUUID } from 'node:crypto';
import readme from '../README.md?raw';
import type { GoogleVerifier } from '../src/google.js';
import { createService, type Service } from '../src/service.js';

// The service in Workers' own runtime, as a test drives it: its requests, with a store, time and Google keys of the test's own.

export type TestStore = ReturnType<typeof createStore>;
export type TestService = ReturnType<typeof createServer>;

// The storage of a Durable Object that no other test uses.
export function createStore() {
  const object = env.SERVICE.getByName(randomUUID());
  const run = <T>(use: (storage: DurableObjectStorage) => T | Promise<T>) => runInDurableObject(object, (_instance, state) => use(state.storage));
  const query = <T>(sql: string, ...values: SqlStorageValue[]) => run(storage => storage.sql.exec(sql, ...values).toArray() as T[]);
  return { run, query };
}

// The same storage, keeping every query so its rows, which Cloudflare bills by, can be counted.
function counted(storage: DurableObjectStorage, cursors: SqlStorageCursor<Record<string, SqlStorageValue>>[]) {
  const exec = (sql: string, ...values: SqlStorageValue[]) => {
    const cursor = storage.sql.exec(sql, ...values);
    cursors.push(cursor);
    return cursor;
  };
  return { sql: { exec }, transactionSync: <T>(use: () => T) => storage.transactionSync(use) } as DurableObjectStorage;
}

// Another service over the same store is a restart: nothing but the store carries over.
export function createServer(store: TestStore, now?: () => number, google: GoogleVerifier = { verify: () => { throw new Error('This test has no Google keys'); } }, options: { clockMs?: number; adminPassword?: string } = {}) {
  let service: Service | undefined;
  const cursors: SqlStorageCursor<Record<string, SqlStorageValue>>[] = [];
  return {
    async inject({ method, url, headers, payload }: { method: string; url: string; headers?: Record<string, string>; payload?: object | string }) {
      return store.run(async storage => {
        const request = new Request(new URL(url, 'https://cute.test'), {
          method,
          headers: { ...(typeof payload === 'object' ? { 'content-type': 'application/json' } : {}), ...headers },
          body: typeof payload === 'object' ? JSON.stringify(payload) : payload,
        });
        service ??= createService({ storage: counted(storage, cursors), now, google, dashboard: env.DASHBOARD, ...options });
        cursors.length = 0;
        const reply = await service(request), body = await reply.text();
        const rows = { read: 0, written: 0 };
        for (const cursor of cursors) { rows.read += cursor.rowsRead; rows.written += cursor.rowsWritten; }
        return { statusCode: reply.status, headers: Object.fromEntries(reply.headers), body, json: () => JSON.parse(body), rows };
      });
    },
  };
}

// A phone that can lose a reply: the service has committed the request, and the phone never hears. It follows a restart.
export function createPhone(service: () => TestService) {
  let losing = false;
  return {
    loseNextReply() { losing = true; },
    async send(method: string, path: string, token?: string, body?: object): Promise<{ status: number; body: any }> {
      const reply = await service().inject({ method, url: path, headers: token ? { authorization: `Bearer ${token}` } : {}, payload: body });
      if (losing) { losing = false; throw new Error('Reply lost'); }
      return { status: reply.statusCode, body: reply.json() };
    },
  };
}

// Runs the README's own statement, as the operator would.
export async function removeMatch(store: TestStore, matchId: string) {
  const statement = /```sql\n(.*?)```/s.exec(readme)![1];
  await store.query(statement.replaceAll('MATCH_ID', matchId));
}
