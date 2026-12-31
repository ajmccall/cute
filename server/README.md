# Online game service

The service both apps play online games through. It runs on Cloudflare Workers, in one Durable Object that holds all its data. [Its technical spec](../docs/online-game-service.md) says how it works, and [its contract](contract/README.md) what it answers. The product owner deploys it, with one command: [Put the online game service on the Internet](DEPLOY.md). Everyone else runs it on their own Mac, in the same runtime, as below.

Node 24.15+ within major 24 and npm are required. No Cloudflare account is needed to run or test it.

```sh
cd server
npm ci
npm test
npm run typecheck
```

## Run it on this Mac

The certificates, keys, settings and stored data go in `.build/service`, at the top of the worktree, so each worktree has its own. Git ignores that folder. Never commit anything in it, and keep its contents and Player tokens out of issue comments, logs and chat.

These steps never use `~/cute-playtest`. That folder is the operator's, and holds what a deploy needs. The operator's permanent playtest devices have a folder of their own too: [Online service](../docs/android-manual-playtest.md#online-service).

Each instance on the same Mac needs its own port. If 8443 is taken, choose a free one and use it wherever this page says 8443.

```sh
umask 077
PRIVATE="$(git rev-parse --show-toplevel)/.build/service"
mkdir -p "$PRIVATE"
# A dedicated local CA, and a server certificate for this Mac's own address.
openssl req -x509 -newkey rsa:3072 -nodes -days 30 \
  -keyout "$PRIVATE/ca.key" -out "$PRIVATE/ca.pem" -subj '/CN=Cute playtest CA' \
  -addext 'basicConstraints=critical,CA:TRUE' -addext 'keyUsage=critical,keyCertSign,cRLSign'
openssl req -newkey rsa:2048 -nodes -keyout "$PRIVATE/server.key" \
  -out "$PRIVATE/server.csr" -subj '/CN=Cute playtest server'
printf 'subjectAltName=IP:127.0.0.1\nextendedKeyUsage=serverAuth\n' > "$PRIVATE/server.ext"
openssl x509 -req -in "$PRIVATE/server.csr" -CA "$PRIVATE/ca.pem" -CAkey "$PRIVATE/ca.key" \
  -CAcreateserial -out "$PRIVATE/server.pem" -days 7 -extfile "$PRIVATE/server.ext"
# The Google web OAuth client ID: the audience of the ID tokens both apps request.
echo 'GOOGLE_CLIENT_ID=000000000000-example.apps.googleusercontent.com' > "$PRIVATE/service.env"
```

Then start it from `server/`:

```sh
npm run dev -- --port 8443 --persist-to "$PRIVATE/data" --env-file "$PRIVATE/service.env" \
  --https-key-path "$PRIVATE/server.key" --https-cert-path "$PRIVATE/server.pem"
```

It is ready when it prints `Ready on https://127.0.0.1:8443`. Ctrl-C stops it. The same command starts it again with the same data, so games and retries carry on. A changed source file restarts it too.

Trust `ca.pem` on the iOS simulator using system CA trust, and in the Android **debug-only** network security configuration. Never install the CA private key on a device. Both builds use `https://127.0.0.1:8443`, an Android emulator through `adb reverse tcp:8443 tcp:8443`, and validate the address and certificate normally. Do not disable verification or ship the debug trust configuration in a production build.

When you have finished, stop the service, remove the test CA's trust wherever you added it, and delete `.build/service`.

A local instance answers this Mac only. Never give it another address with `--ip`, share it with `--tunnel` or forward its port to a network: Wrangler's Local Explorer, on the same port, can read and change all its data without a password.

## Dashboard

The [read-only dashboard](contract/operator.md) is at `/admin`. Without a password it doesn't exist, and answers `404`. To have it, add a line to `service.env` in an editor, so that the password stays out of the shell's history, then start the service again:

```sh
ADMIN_PASSWORD=<a strong, unique password of letters and digits>
```

Import `ca.pem` into the login keychain in Keychain Access, open the certificate's Trust settings and allow SSL trust for the playtest. Remove that trust afterwards. Never import the CA key or click through a certificate warning.

Open `https://127.0.0.1:8443/admin`. Enter `operator` and the password at the browser's **Admin** prompt, which isn't a Player sign-in. You can save the password in a password manager and use an ordinary browser window, but never put it in a URL. The page shows **Open matches** and, below it, **Players**. Both refresh together every 30 seconds while the page is in view, and at once on **Refresh**. Click a Match or Game ID to copy just that ID. If either read fails, the page warns once and keeps both tables' last successful rows, if any.

## Remove a match

Removing a match clears its board and tells both its Players that it is gone, with `410 gameRemoved`, so they can join again. It can't be undone. Copy the match's ID from the dashboard, put it in place of both `MATCH_ID`s, and run both statements together:

```sql
UPDATE matches SET removed=1, data=NULL WHERE id='MATCH_ID';
UPDATE matchmaking SET deadline=NULL WHERE matchId='MATCH_ID';
```

For a local instance, run them in Wrangler's Local Explorer: open `https://127.0.0.1:8443/cdn-cgi/explorer`, then the `OnlineGame` Durable Object and its `storage-v…` object. For the deployed service, the product owner runs them on the same object in Data Studio, in Cloudflare's dashboard: [DEPLOY.md](DEPLOY.md#7-after-the-first-match-look-at-two-things) says how to open it.

## Instances for checks

A test-only entry, `test-support/worker.ts`, runs the same service with two more settings, each optional. The deployed entry, `src/worker.ts`, has neither, and the apps can't tell the difference.

- `CLOCK_SECONDS`: each Player's Clock in a new game, in whole seconds, in place of 10 minutes.
- `TEST_GOOGLE_KEY`: the public key that ID tokens are checked with, as a JWK, in place of Google's own keys.

By hand, to check what happens when a Clock runs out, use `npm run dev:test` with the same options as `npm run dev`, a data folder of its own, and the Clock's length. Sign-in is still checked with Google:

```sh
npm run dev:test -- --port 8443 --persist-to "$PRIVATE/short-clock" --env-file "$PRIVATE/service.env" \
  --https-key-path "$PRIVATE/server.key" --https-cert-path "$PRIVATE/server.pem" --var CLOCK_SECONDS:20
```

A game keeps the Clock it started with, so never use a data folder that has other games in it.

From a script, use `startInstance` in [`test-support/instance.ts`](test-support/instance.ts), run with Node's `--import tsx` from `server/`. It starts one instance and returns its `url` and `stop()`. Its options are a private data folder, the certificate's paths, and optionally a port, the Google client ID, the dashboard's password and the two settings above. The same data folder and port again are a restart. `createTestGoogle` in `test-support/google.ts` makes a key and signs ID tokens with it: pass `current[0].jwk` as `googleKey`. [`test/served.test.ts`](test/served.test.ts) does all of this.

## Stored data

The service stores its data as **version 10**. The number is part of the Durable Object's name, so a build that stores data differently raises it in `src/worker.ts` and starts on a new, empty object. There is no migration, and the old object is left as it is. Use coordinated service and app builds. This is the only document that gives the version's number: the others link here.

**Two branches must not use one number for different stored data.** If each of two branches changes how data is stored, both may have raised the number to the same one. Give the second branch the next number before it is deployed, or run on a data folder that the first one used. Nothing checks this. The second build would then open the first one's data, and could fail on it: a deploy could end with `Done`, while nobody could sign in.

## Player sign-in

Players are created only by signing in with Google and choosing a name in the apps: there is no provisioning, invitation or seat-script step. Every request fails without `GOOGLE_CLIENT_ID`, the Google web OAuth client ID whose value is the ID tokens' `aud`.

`POST /v1/me/joins` requires the Player's chosen target, 15, 7, 3 or 1 points. Matchmaking pairs only Players seeking the same target, so different targets can wait at the same time; the confirmed target is stored with the match and returned in every snapshot.

`POST /v1/sessions` verifies the Google ID token in the service, with Google signing keys fetched from `https://www.googleapis.com/oauth2/v3/certs`. The keys are cached for the response's `Cache-Control: max-age` and refreshed on rotation. The service stores only a digest of the active Player token; an accepted-exchange receipt retains the original reply solely for exact idempotent retry, as documented in [the service spec](../docs/online-game-service.md#players-sign-in-and-names). The newest sign-in owns the only active Player token; sign-out is always `204` and never changes a match.

## Checkpoints and evidence

Before a shared-board checkpoint, each actual test build must perform an authenticated read after signing in, a missing or invalid Player token must fail, and normal certificate validation must remain active. The automated local HTTPS test does not replace evidence from two devices. Keep the database, TLS keys, Player tokens and Google ID tokens private; only outcome and counts belong in reports.
