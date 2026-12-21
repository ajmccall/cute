import { DurableObject } from 'cloudflare:workers';
import { Chess } from 'chess.js';
import { createPublicKey, verify } from 'node:crypto';
import { Validator } from '@cfworker/json-schema';
import { validateAction } from './validators.generated.mjs';
import { actionSchema, good, bad } from './schemas.mjs';

function attempt(f) { try { return { ok: true, value: f() }; } catch (e) { return { ok: false, error: String(e && e.message || e) }; } }

export class Probe extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    // Schema bootstrap shaped like store.ts. PRAGMA user_version is refused (SQLITE_AUTH), so the version lives in a one-row meta table.
    this.bootstrap = attempt(() => {
      const sql = ctx.storage.sql;
      const read = () => sql.exec("SELECT COUNT(*) AS n FROM sqlite_master WHERE name='meta'").one().n === 0 ? 0 : sql.exec('SELECT version FROM meta').one().version;
      const before = read();
      if (before === 0) ctx.storage.transactionSync(() => {
        sql.exec(`CREATE TABLE matchmaking (matchId TEXT PRIMARY KEY, created INTEGER NOT NULL, deadline INTEGER NOT NULL, reason TEXT);
          CREATE INDEX matchmaking_reason_deadline ON matchmaking(reason, deadline);
          CREATE TABLE meta (version INTEGER NOT NULL);
          INSERT INTO meta VALUES (6);`);
      });
      return { before, after: read() };
    });
  }

  sqlChecks() {
    const { sql } = this.ctx.storage;
    const s = this.ctx.storage;
    return {
      bootstrap: this.bootstrap,
      userVersion: attempt(() => sql.exec('PRAGMA user_version').toArray()),
      indexList: attempt(() => sql.exec("PRAGMA index_list('matchmaking')").toArray()),
      explainUsesIndex: attempt(() => sql.exec("EXPLAIN QUERY PLAN UPDATE matchmaking SET reason='x' WHERE reason IS NULL AND deadline<?", 5).toArray().map(r => r.detail)),
      beginInExec: attempt(() => sql.exec('BEGIN IMMEDIATE')),
      savepointInExec: attempt(() => sql.exec('SAVEPOINT a')),
      journalMode: attempt(() => sql.exec('PRAGMA journal_mode=WAL').toArray()),
      busyTimeout: attempt(() => sql.exec('PRAGMA busy_timeout=5000').toArray()),
      foreignKeys: attempt(() => sql.exec('PRAGMA foreign_keys').toArray()),
      tableInfo: attempt(() => sql.exec("PRAGMA table_info('meta')").toArray().map(r => r.name)),
      tableList: attempt(() => sql.exec('PRAGMA table_list').toArray().map(r => r.name)),
      innerThrowOuterCommits: attempt(() => {
        s.transactionSync(() => {
          sql.exec("INSERT INTO matchmaking VALUES ('outer', 1, 2, NULL)");
          try { s.transactionSync(() => { sql.exec("INSERT INTO matchmaking VALUES ('inner', 1, 2, NULL)"); throw new Error('inner'); }); } catch {}
        });
        const ids = sql.exec('SELECT matchId FROM matchmaking').toArray().map(r => r.matchId);
        sql.exec('DELETE FROM matchmaking');
        return ids;
      }),
      jsonExtract: attempt(() => sql.exec(`SELECT json_extract('{"state":"playing"}', '$.state') AS s`).one()),
      rollbackOnThrow: attempt(() => {
        try { s.transactionSync(() => { sql.exec("INSERT INTO matchmaking VALUES ('m1', 1, 2, NULL)"); throw new Error('abort'); }); } catch {}
        return sql.exec('SELECT COUNT(*) AS n FROM matchmaking').one().n;
      }),
      nestedTransactionSync: attempt(() => s.transactionSync(() => s.transactionSync(() => sql.exec('SELECT 1 AS x').one().x))),
      returningClause: attempt(() => { const r = sql.exec("INSERT INTO matchmaking VALUES ('m2', 1, 2, NULL) RETURNING matchId").toArray(); sql.exec("DELETE FROM matchmaking WHERE matchId='m2'"); return r; }),
    };
  }

  chessChecks() {
    // Fool's mate, then the service's end-of-game checks.
    const chess = new Chess();
    for (const m of ['f3', 'e5', 'g4', 'Qh4#']) chess.move(m);
    const mid = new Chess('r1bqkb1r/pppp1ppp/2n2n2/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 4 4');
    const moved = mid.move({ from: 'h5', to: 'f7' });
    return { checkmate: chess.isCheckmate(), stalemate: chess.isStalemate(), fen: chess.fen(), scholar: moved.san, scholarMate: mid.isCheckmate(), legalFromStart: new Chess().moves({ verbose: true }).length };
  }

  async cryptoChecks() {
    // Make an RS256 key and signature with Web Crypto, then verify them the way server/src/google.ts does.
    const pair = await crypto.subtle.generateKey({ name: 'RSASSA-PKCS1-v1_5', modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: 'SHA-256' }, true, ['sign', 'verify']);
    const jwk = { ...(await crypto.subtle.exportKey('jwk', pair.publicKey)), kid: 'test', use: 'sig', alg: 'RS256' };
    const signingInput = 'eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiIxIn0';
    const signature = Buffer.from(await crypto.subtle.sign('RSASSA-PKCS1-v1_5', pair.privateKey, new TextEncoder().encode(signingInput)));
    return attempt(() => {
      const key = createPublicKey({ key: jwk, format: 'jwk' });
      const good = verify('RSA-SHA256', Buffer.from(signingInput), key, signature);
      const tampered = verify('RSA-SHA256', Buffer.from(signingInput + 'x'), key, signature);
      const roundTrip = Buffer.from(Buffer.from('abc-_', 'base64url').toString('base64url'));
      return { keyType: key.asymmetricKeyType, good, tampered, base64url: roundTrip.toString() };
    });
  }

  validationChecks() {
    const cf = new Validator(actionSchema, '2020-12', false);
    return {
      ajvStandalone: { good: validateAction(good), bad: validateAction(bad) },
      cfworker: { good: cf.validate(good).valid, bad: cf.validate(bad).valid },
      newFunction: attempt(() => new Function('return 1')()),
    };
  }

  async fetch(request) {
    const path = new URL(request.url).pathname;
    if (path === '/sql') return Response.json(this.sqlChecks());
    if (path === '/chess') return Response.json(attempt(() => this.chessChecks()));
    if (path === '/crypto') return Response.json(await this.cryptoChecks());
    if (path === '/validate') return Response.json(attempt(() => this.validationChecks()));
    return new Response('not found', { status: 404 });
  }
}

export default {
  async fetch(request, env) {
    // The thin Worker: forward everything to the one object named "main".
    return env.PROBE.get(env.PROBE.idFromName('main')).fetch(request);
  },
};
