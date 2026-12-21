# What the Workers free plan and runtime allow the online game service

Research for [#225](https://github.com/ajmccall/cute/issues/225), on the map
[#216 Host the online game service on a public address](https://github.com/ajmccall/cute/issues/216),
after the choice of Cloudflare Workers with one SQLite-backed Durable Object
([#218](https://github.com/ajmccall/cute/issues/218)). It follows the Cloudflare
sections of `docs/research/free-hosting.md` on `research/free-hosting` and does
not repeat them.

Every page below was read on 2026-12-21. Claims no primary source states are
marked "Unconfirmed". Where the docs were silent, a throwaway Worker in
`scratch/workers-check/` settled it locally under `wrangler dev` 4.176.2 and
`@cloudflare/vitest-plugin` 1.13.2 (how to rerun is at the end). Nothing was
signed up for, logged in to or deployed.

Load assumed, as before: 2 phones polling every 2 s is 3,600 requests an hour
per open game; a busy day is about 32,400 requests.

## Summary

1. **Account:** no card is needed for Workers Free. Over a Free limit, requests
   fail (error 1027 for the Worker; Durable Object operations "may fail with an
   error"). No page says outright that a Free account can never be billed, but
   every Free-plan statement describes failure, never a charge; charges exist
   only on the $5 Paid plan, which has to be chosen.
2. **EU placement:** `env.X.jurisdiction("eu")` is set in code (no wrangler
   field), and `idFromName` works on the EU subnamespace. Unconfirmed on Free and
   at no cost: no page ties jurisdictions to a plan or a price, and none
   restricts them.
3. **Request counting:** a poll is 1 Worker request and 1 Durable Object request,
   metered separately at 100,000 a day each. Workers "does not bill for
   subrequests". Unconfirmed whether the object call also counts against the
   Worker's 100k, but even counted twice a busy day is 64,800, under the limit.
4. **CPU:** Workers Free is 10 ms CPU per request, with unspecified leeway for
   occasional overruns. For a Durable Object the limits table says 30 s with no
   plan split, but its FAQ says objects "have the same per invocation CPU
   limits as any Workers do", so plan for 10 ms on Free (Unconfirmed either
   way). Measured locally: a warm move request's chess.js work takes 0.5 to 2 ms
   and a warm poll's 0.2 to 1.1 ms; only the first call in a fresh isolate
   reaches 7 to 11 ms. It fits, run in the object; the Worker should only
   forward.
5. **SQLite in a Durable Object:** `CREATE INDEX` works. `PRAGMA user_version`
   is refused (documented, and `SQLITE_AUTH` locally), as are `journal_mode`
   and `busy_timeout`. The schema version moves to a one-row table. The
   bootstrap's `BEGIN IMMEDIATE ... COMMIT` becomes `transactionSync(() =>
   sql.exec(<all the CREATE statements>))` in the constructor, under
   `blockConcurrencyWhile`; `exec` runs several statements in one string.
   `transactionSync` rolls back on a throw and nests.
6. **Libraries:** chess.js 1.4.0 (pure ESM, no dependencies) and `google.ts`'s
   `createPublicKey({ format: 'jwk' })` with `verify('RSA-SHA256', ...)` both run
   unchanged under `nodejs_compat`, checked locally. `nodejs_compat` is on by
   default for compatibility dates from 2026-08-04.
7. **Request validation:** Workers refuse `eval` and `new Function`, so Ajv
   can't compile at runtime. Ajv standalone (precompiled at build time) and
   `@cfworker/json-schema` 4.1.9 (no code generation; pass draft `'2020-12'`)
   both validated the action schema in the Worker. Hono runs on Workers and
   Durable Objects; for 7 routes it adds routing, a thin validator hook and
   middleware, which a plain `fetch` handler does in a few lines.
8. **Local and test runs:** `wrangler dev --ip 0.0.0.0 --local-protocol https
   --https-key-path ... --https-cert-path ...` serves HTTPS on the LAN with our
   own key and certificate, checked locally. `@cloudflare/vitest-pool-workers`
   is deprecated, renamed `@cloudflare/vitest-plugin` (vitest 4 or 5). Storage
   is isolated per test file, not per test: `isolatedStorage` was removed. Each
   test needs its own object name or a `reset()`.
9. **Custom domain:** with `alasdair.md`'s zone active on Cloudflare (Free, full
   setup), add `routes: [{ pattern: "<sub>.alasdair.md", custom_domain: true }]`
   in wrangler (or the dashboard). Cloudflare creates the DNS record and issues
   and renews the certificate itself (a CA of Cloudflare's choosing: Let's
   Encrypt, Google Trust Services or SSL.com). No extra purchase is listed. When
   the nameservers move, the GitHub Pages records must be imported and set to
   DNS-only, and DNSSEC turned off at the registrar first.

Nothing found makes the Free plan unworkable at this load or blocks porting
`store.ts`, `google.ts` or chess.js. What changes the earlier picture:

- **The Durable Object's CPU limit on Free is probably 10 ms, not 30 s.** Chess
  work fits when warm, but leaves little room; keep each request's work small.
- **`PRAGMA user_version`, `journal_mode` and `busy_timeout` must go** from
  `store.ts`. The other SQL, `json_extract`, `RETURNING` and indexes work.
- **Fastify's response schemas also act as filters.** `fast-json-stringify`
  drops any property the schema doesn't list. A port that uses
  `JSON.stringify` sends whatever the store returns, so each reply must already
  match the contract.
- **Tests can't catch `eval`.** The test pool allows `new Function` (it needs it
  to load modules) while `wrangler dev` refuses it, so a library that uses
  `eval` passes tests and fails when served.
- **The rows-read limit is still the first to bind.** 5M rows a day over
  32,400 requests is about 154 rows per request, so `expire()`'s full scans
  need the index on `matchmaking(reason, deadline)` (see `free-hosting.md`).

## 1. Account and billing

- "Start building for free — no credit card required."
  ([workers.cloudflare.com/plans](https://workers.cloudflare.com/plans))
- "By default, users have access to the Workers Free plan." The Paid plan has "a
  minimum charge of $5 USD per month."
  ([Workers pricing](https://developers.cloudflare.com/workers/platform/pricing/))
- "Accounts on the Workers Free plan have a daily request limit of 100,000
  requests, resetting at midnight UTC. When a Worker exceeds this limit,
  Cloudflare returns Error 1027." Fail open or closed is set per route, and
  does not apply to a Custom Domain, where the Worker is the origin.
  ([Workers limits](https://developers.cloudflare.com/workers/platform/limits/))
- "On Workers Free plan: If you exceed any one of the free tier limits, further
  operations on your Durable Objects may fail with an error."
  ([Durable Objects pricing](https://developers.cloudflare.com/durable-objects/platform/pricing/))
- Unconfirmed: a sentence saying a Free account can never be billed.

## 2. EU placement

- "Durable Objects can be restricted to a specific jurisdiction by creating a
  `DurableObjectNamespace` restricted to a jurisdiction. All Durable Object ID
  methods are valid on IDs within a namespace restricted to a jurisdiction."
  The example is `euSubnamespace.idFromName(name)`; values are `eu`, `us` and
  `fedramp`. "A `DurableObjectId` will be logged outside of the specified
  jurisdiction for billing and debugging purposes."
  ([data location](https://developers.cloudflare.com/durable-objects/reference/data-location/))
- `jurisdiction()` "creates a subnamespace ... restricted to the specified
  jurisdiction."
  ([namespace API](https://developers.cloudflare.com/durable-objects/api/namespace/))
- A Durable Object binding has `name`, `class_name`, `script_name` and
  `environment`; no `jurisdiction`.
  ([wrangler configuration](https://developers.cloudflare.com/workers/wrangler/configuration/))
- Unconfirmed: availability on Free and cost. The pricing and limits pages and
  the full Durable Objects docs never mention jurisdiction with a plan or price.
- One code consequence: "It is possible to have the same name represent
  different IDs in different jurisdictions", so pick EU from the start; moving
  later means a new, empty object.

## 3. Request counting

- Workers requests are "Inbound requests to your Worker. Cloudflare does not
  bill for subrequests you make from your Worker."
  ([Workers pricing](https://developers.cloudflare.com/workers/platform/pricing/))
- Durable Object requests include "HTTP requests, RPC sessions, WebSocket
  messages, and alarm invocations"; "Every RPC method call on a Durable Objects
  stub is its own RPC session and therefore a single billed request."
  ([Durable Objects pricing](https://developers.cloudflare.com/durable-objects/platform/pricing/))
- "Limits allow developers to build real-world applications, with every Worker
  request able to call a Durable Object on the free plan."
  ([changelog 2025-04-07](https://developers.cloudflare.com/changelog/post/2025-04-07-durable-objects-free-tier/))
- Subrequests per invocation on Free: 50. One per request here.
  ([Workers limits](https://developers.cloudflare.com/workers/platform/limits/))
- Duration, my arithmetic: an object active all day is 0.125 GB × 86,400 s =
  10,800 GB-s, under the 13,000 GB-s a day.

## 4. CPU

- Workers: "CPU time per HTTP request | 10 ms" on Free. "Waiting on network
  requests ... does not count toward CPU time." "Each isolate has some built-in
  flexibility to allow for cases where your Worker infrequently runs over the
  configured limit." The error is 1102.
  ([Workers limits](https://developers.cloudflare.com/workers/platform/limits/))
- Durable Objects: "CPU per request: 30 seconds (default) / configurable to 5
  minutes of active CPU time", with no plan split; the same page's FAQ says
  "Durable Objects are Worker scripts, and have the same per invocation CPU
  limits as any Workers do."
  ([Durable Objects limits](https://developers.cloudflare.com/durable-objects/platform/limits/))
- `Date.now()` "does not advance during code execution", so CPU can't be timed
  inside a Worker.
  ([web standards](https://developers.cloudflare.com/workers/runtime-apis/web-standards/))
- Measured with `scratch/workers-check/cpu-chess.mjs` in Node 24 (V8, as in
  workerd) on the operator's Mac, using the chess.js calls a move request and a
  poll make in `server/src` (parse, `moves({ verbose: true })`, `move`, the
  end-of-game checks, a board scan, and the snapshot's parse and move list):

  | Position | Move, first call | Move, warm | Poll, warm |
  | --- | --- | --- | --- |
  | Start | 7.7 ms | 0.46 ms | 0.21 ms |
  | Middlegame | 11.5 ms | 1.31 ms | 0.78 ms |
  | Busy (many captures and castling) | 8.1 ms | 2.01 ms | 1.12 ms |

  The first call in a fresh isolate is unoptimised code; it happens once per
  isolate, which the "flexibility" above is meant for. Unconfirmed: CPU on
  Cloudflare's own machines.

## 5. SQLite in a Durable Object

- "`PRAGMA user_version` is not supported by Durable Objects SQLite storage."
  "Use `blockConcurrencyWhile()` in the constructor to run migrations"; the
  page's example keeps versions in a table and uses `CREATE INDEX IF NOT
  EXISTS`.
  ([rules of Durable Objects](https://developers.cloudflare.com/durable-objects/best-practices/rules-of-durable-objects/))
- "Multiple SQL statements, separated with a semicolon, can be executed in the
  `query`." `sql.exec()` "cannot execute transaction-related statements like
  `BEGIN TRANSACTION` or `SAVEPOINT`." The `transactionSync` callback "must
  complete synchronously".
  ([SQLite storage API](https://developers.cloudflare.com/durable-objects/api/sqlite-storage-api/))
- `blockConcurrencyWhile` has "a 30 second timeout"; "If the callback throws an
  exception, the object will be terminated and reset."
  ([state API](https://developers.cloudflare.com/durable-objects/api/state/))
- The allowed pragmas are listed only in workerd's source, `ALLOWED_PRAGMAS` in
  [`src/workerd/util/sqlite.c++`](https://github.com/cloudflare/workerd/blob/main/src/workerd/util/sqlite.c++):
  `data_version`, `page_size`, `foreign_keys` and the other on/off toggles,
  `index_list` and the other index and foreign-key readers, `quick_check`,
  `optimize`, `table_list`, `table_info`. Nested transactions are savepoints
  ([`actor-sqlite.c++`](https://github.com/cloudflare/workerd/blob/main/src/workerd/io/actor-sqlite.c++)).
- Checked locally (`GET /sql`, and `test/checks.test.mjs`):
  - `PRAGMA user_version`, `journal_mode=WAL` and `busy_timeout=5000`: "not
    authorized: SQLITE_AUTH".
  - `BEGIN IMMEDIATE` and `SAVEPOINT` in `exec`: refused, pointing to
    `transactionSync`.
  - A bootstrap of `CREATE TABLE`, `CREATE INDEX` and a version row in one
    `exec` inside `transactionSync`: works; `EXPLAIN QUERY PLAN` shows
    `expire()`'s filter using the new index.
  - A throw inside `transactionSync` rolls back; an inner `transactionSync`
    that throws rolls back only its own writes.
  - `json_extract`, `RETURNING`, `PRAGMA table_info` and `PRAGMA table_list`
    work. `PRAGMA foreign_keys` reads 1 (the schema has no foreign keys).
- Mapping for `store.ts`: drop the three refused pragmas (WAL and the busy wait
  have no meaning when one object owns the database); read the version from a
  `meta` table, or from `sqlite_master`; run the bootstrap in the constructor as
  `ctx.blockConcurrencyWhile(async () => ctx.storage.transactionSync(...))`;
  the private `transaction()` helper becomes `ctx.storage.transactionSync`.
  `db.prepare(sql).get/all/run(...)` becomes `sql.exec(sql, ...)` with
  `.one()`, `.toArray()` or nothing. Bound parameters are capped at 100 per
  query and statements at 100 KB
  ([limits](https://developers.cloudflare.com/durable-objects/platform/limits/)).

## 6. Libraries on workerd

- chess.js 1.4.0 is the latest (npm, 2025-06-14). "Import (as ESM): `import {
  Chess } from 'chess.js'`" ([README](https://github.com/jhlywa/chess.js)). The
  package has no dependencies and its ESM build imports nothing.
- "All `node:crypto` APIs are fully supported in Workers with the following
  exceptions": DSA/DH key generation, argon2, `randomUUIDv7`, ed448/x448, FIPS
  mode. `createPublicKey` and `verify` are not named.
  ([node:crypto](https://developers.cloudflare.com/workers/runtime-apis/nodejs/crypto/))
- "For compatibility dates of `2026-08-04` or later, Workers enables both
  `nodejs_compat` and `nodejs_compat_v2` by default."
  ([Node.js compatibility](https://developers.cloudflare.com/workers/runtime-apis/nodejs/))
- Checked locally (`GET /chess`, `GET /crypto`):
  - chess.js: Fool's mate and Scholar's mate end in `isCheckmate()`; 20 legal
    moves from the start.
  - A 2048-bit RS256 key made with Web Crypto, exported as JWK, then
    `createPublicKey({ key: jwk, format: 'jwk' })` and `verify('RSA-SHA256',
    ...)` exactly as `google.ts` does: the real signature verifies, a tampered
    input doesn't. `Buffer`'s `base64url` round trip, which `google.ts` uses to
    reject non-canonical parts, behaves as in Node.
- Fallback if ever needed: Web Crypto supports "RSASSA PKCS1 v1.5" and needs no
  flag ([Web Crypto](https://developers.cloudflare.com/workers/runtime-apis/web-crypto/)).

## 7. Request validation and routing

- "For security reasons, the following are not allowed: `eval()`, `new
  Function`."
  ([web standards](https://developers.cloudflare.com/workers/runtime-apis/web-standards/))
  Locally: "Code generation from strings disallowed for this context".
- Ajv standalone code lets you "do validation without initialising Ajv" and
  avoids "dynamic code evaluation with Function constructor"
  ([Ajv standalone](https://ajv.js.org/standalone.html), Ajv 8.20.0). Locally,
  `build-validators.mjs` precompiled the action schema to ESM in Node, and the
  Worker validated a good and a bad action correctly.
- `@cfworker/json-schema` 4.1.9: "A JSON schema validator that will run on
  Cloudflare workers. Supports drafts 4, 7, 2019-09, and 2020-12."
  ([cfworker](https://github.com/cfworker/cfworker)) Its default draft is
  2019-09; `openapi.json` is OpenAPI 3.1 (2020-12), so pass `'2020-12'`.
  Locally it validated the same good and bad actions correctly, with no build
  step.
- Hono: latest 5.0.4 (4.x at 4.13.27). Its Workers guide: "we can bind the
  environment values, KV namespace, R2 bucket, or Durable Object"
  ([Hono on Workers](https://hono.dev/docs/getting-started/cloudflare-workers)).
  "Hono provides only a very thin Validator"
  ([validation](https://hono.dev/docs/guides/validation)). Not run locally.
- What Hono would add over a `fetch` handler for 7 routes: method and path
  matching, a validator hook and middleware (the `Cache-Control: no-store`
  header, error mapping). A `fetch` handler does each in a few lines: a
  `switch` on `method + path`, a shared `json(status, body)` helper, and one
  validator call per body. Neither needs a schema compiler.

## 8. Local runs and tests

- `wrangler dev`: "`--ip` IP address to listen on, defaults to `localhost`";
  "`--local-protocol` 'http'|'https'"; "`--https-key-path` Path to a custom
  certificate key"; "`--https-cert-path` Path to a custom certificate";
  "`--persist-to` Specify directory to use for local persistence". "By default,
  `wrangler dev` executes your Worker in a local `workerd` process."
  ([wrangler dev](https://developers.cloudflare.com/workers/wrangler/commands/workers/))
- Checked locally: with a throwaway self-signed key and certificate, `wrangler
  dev --ip 0.0.0.0 --local-protocol https ...` listened on all interfaces,
  answered HTTPS from the Mac's LAN address and presented our certificate; plain
  HTTP got no answer. So the private CA in `server/README.md` carries over. No
  login was needed.
- "Version 1 of the Workers Vitest integration is published as
  `@cloudflare/vitest-plugin`. The package was formerly named
  `@cloudflare/vitest-pool-workers`." "The Vitest configuration API is
  unchanged."
  ([changelog 2026-08-19](https://developers.cloudflare.com/changelog/post/2026-08-19-vitest-plugin/))
  npm marks the old package deprecated; the new one is 1.13.2, for vitest
  `^4.1.0 || ^5.0.0`.
- "By default, the Workers Vitest integration isolates local storage per test
  file, not per individual test." "Storage is not automatically reset between
  individual `test()` or `it()` blocks within the same test file." The Vitest 4
  integration "ignores the removed `isolatedStorage` and `singleWorker` options
  at runtime." Options: a unique `idFromName(crypto.randomUUID())` per test,
  `reset()`, or separate files.
  ([isolation and concurrency](https://developers.cloudflare.com/workers/testing/vitest-integration/isolation-and-concurrency/))
- Checked locally (`test/isolation.test.mjs`, `test/other-file.test.mjs`): a
  second test in a file sees the first test's row; `reset()` clears it; another
  file starts empty.
- For the service, whose tests each need "a data store of its own"
  (`docs/process.md`), the simplest fit is one object per test: give the Worker
  the object's name per environment, or have each test call its own
  `idFromName(crypto.randomUUID())` object directly.
- Found locally: the test pool allows `new Function`, which served code may not
  use. Keep a `wrangler dev` smoke check for anything new in the bundle.

## 9. Custom domain, DNS and certificates

- "After you set up a Custom Domain for your Worker, Cloudflare will create DNS
  records and issue necessary certificates on your behalf." It needs "An active
  Cloudflare zone". "With Wrangler, set `custom_domain` to `true` for each
  hostname in `routes`." "You cannot create a Custom Domain on a hostname with
  an existing CNAME DNS record". It generates an Advanced Certificate for the
  hostname, and "no separate Advanced Certificate Manager subscription is
  required." The hostname "can appear in public Certificate Transparency (CT)
  logs".
  ([custom domains](https://developers.cloudflare.com/workers/configuration/routing/custom-domains/))
- "Cloudflare issues — and renews — free, unshared, publicly trusted SSL
  certificates to all domains added to and activated on Cloudflare." "The auto
  renewal period starts 30 days before expiration."
  ([Universal SSL](https://developers.cloudflare.com/ssl/edge-certificates/universal-ssl/enable-universal-ssl/))
  Universal SSL covers the apex and first-level subdomains only
  ([limitations](https://developers.cloudflare.com/ssl/edge-certificates/universal-ssl/limitations/));
  a first-level subdomain such as `<sub>.alasdair.md` is covered either way.
  Issuers are Let's Encrypt, Google Trust Services or SSL.com
  ([certificate authorities](https://developers.cloudflare.com/ssl/reference/certificate-authorities/)).
- Unconfirmed: a price for Custom Domains on Free. None is listed, and no plan
  limit either.
- Moving the nameservers
  ([full setup](https://developers.cloudflare.com/dns/zone-setups/full-setup/setup/)):
  - Cloudflare "can automatically scan for your records", but "the quick scan
    is not guaranteed to find all existing DNS records"; review them before
    switching.
  - "If your domain has DNSSEC active, you must turn it off at your registrar
    before replacing nameservers."
  - The registration stays at the registrar.
- GitHub Pages under `alasdair.md`: "Proxying is on by default when you onboard
  a domain via the dashboard"
  ([proxy status](https://developers.cloudflare.com/dns/proxy-status/)). For a
  hosting platform that "does not explicitly support Cloudflare's proxy, set
  the record to DNS-only", or risk SSL errors and redirect loops
  ([use cases](https://developers.cloudflare.com/dns/proxy-status/use-cases/)).
  GitHub issues its Pages certificate after a DNS check of the apex A records
  ([securing Pages with HTTPS](https://docs.github.com/en/pages/getting-started-with-github-pages/securing-your-github-pages-site-with-https)).
  Inference: keep the apex A records and any `www` CNAME DNS-only, and the Pages
  sites, including paths under `alasdair.md/`, carry on as they are. The
  Worker's subdomain is a separate record.

## Rerunning the local checks

From `scratch/workers-check/` (Node 24):

- `npm install`, then `npm test`: builds the Ajv validator and runs the
  findings in sections 5 to 8 as assertions under `@cloudflare/vitest-plugin`.
- `npm run cpu`: the chess.js timings in section 4.
- `npm run dev -- --ip 0.0.0.0 --local-protocol https --https-key-path <key>
  --https-cert-path <cert>`, then `GET /sql`, `/chess`, `/crypto`,
  `/validate`: the same checks under `wrangler dev`, where `new Function` is
  refused.
