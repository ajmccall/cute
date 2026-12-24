# Online playtest service (operator)

Node 24.15+ within major 24 and npm are required. The service listens only on the supplied address and serves HTTPS only. Do not expose it to the Internet. Keep the database, CA, private key and Player tokens out of this repository and out of issue comments, logs and chat. This is a local playtest setup; choose a private directory and keep its contents private.

```sh
cd server
npm ci
umask 077
mkdir -p "$HOME/cute-playtest"
PRIVATE="$HOME/cute-playtest"
# Use a new file when the stored-data version changes (Stored data, below).
MATCH_DB="$PRIVATE/match.sqlite"
# Set to this Mac's Wi-Fi IPv4 address, reachable by both test phones.
WIFI_IP=192.168.1.10
# The Google web OAuth client ID (the ID token audience both apps request).
GOOGLE_CLIENT_ID=000000000000-example.apps.googleusercontent.com
# Dedicated local CA and a server certificate covering Wi-Fi and local administration.
openssl req -x509 -newkey rsa:3072 -nodes -days 30 \
  -keyout "$PRIVATE/ca.key" -out "$PRIVATE/ca.pem" -subj '/CN=Cute playtest CA' \
  -addext 'basicConstraints=critical,CA:TRUE' -addext 'keyUsage=critical,keyCertSign,cRLSign'
openssl req -newkey rsa:2048 -nodes -keyout "$PRIVATE/server.key" \
  -out "$PRIVATE/server.csr" -subj '/CN=Cute playtest server'
printf 'subjectAltName=IP:%s,IP:127.0.0.1\nextendedKeyUsage=serverAuth\n' "$WIFI_IP" > "$PRIVATE/server.ext"
openssl x509 -req -in "$PRIVATE/server.csr" -CA "$PRIVATE/ca.pem" -CAkey "$PRIVATE/ca.key" \
  -CAcreateserial -out "$PRIVATE/server.pem" -days 7 -extfile "$PRIVATE/server.ext"
node --import tsx src/cli.ts serve --db "$MATCH_DB" --host "$WIFI_IP" --port 8443 \
  --key "$PRIVATE/server.key" --cert "$PRIVATE/server.pem" --google-client-id "$GOOGLE_CLIENT_ID"
```

Trust `ca.pem` on the iOS test device using system CA trust and in the Android **debug-only** network security configuration. Never install the CA private key on a phone. Both builds use `https://<WIFI_IP>:8443`, validate the hostname/IP and certificate normally, and have the necessary local-network permission. See [the service spec](../docs/online-game-service.md) for platform references. Do not disable verification or ship the debug trust configuration in a production build.

Keep this terminal open; Ctrl-C stops the service. Restart with the same command and database; restart preserves games and retries and never resets. Reset is an explicit private operator action:

```sh
node --import tsx src/cli.ts reset --db "$MATCH_DB" --match "$MATCH_ID"
```

Use `game.match.id` from the confirmed snapshot. Reset removes that match’s board and leaves `410 gameRemoved` evidence for its Players. Destroy private files and revoke/remove test CA trust after the playtest.

## Administration

Administration is off unless you pass `--admin-port`. The normal command above needs no operator password. To enable the [read-only dashboard and API](contract/operator.md), stop the normal process first and use the same database, keys and Google client ID. Only the Player listener uses the supplied `--host`. The second listener binds to `127.0.0.1` on a separate port in the same process.

The server certificate needs both the Wi-Fi IP and `127.0.0.1` as IP subject alternative names. If an existing certificate covers Wi-Fi only, repeat the `printf` and `openssl x509` steps above with the original CSR and CA. On the operator’s Mac, import the dedicated `ca.pem` into the login keychain in Keychain Access, open that certificate’s Trust settings and allow SSL trust for the playtest. Remove that trust afterwards. Never import the CA key or click through a certificate warning.

In macOS zsh, run this from `server/` in the same shell as the setup above. Enter a unique, strong playtest password at the hidden prompt. The subshell keeps the password out of shell history and clears it on exit. Do not use shell tracing, put credentials in a URL or save them in the browser.

```zsh
(
  unset CUTE_ADMIN_PASSWORD
  read -rs 'CUTE_ADMIN_PASSWORD?Operator password: ' || exit 1
  echo
  export CUTE_ADMIN_PASSWORD
  exec node --import tsx src/cli.ts serve --db "$MATCH_DB" --host "$WIFI_IP" --port 8443 \
    --key "$PRIVATE/server.key" --cert "$PRIVATE/server.pem" --google-client-id "$GOOGLE_CLIENT_ID" \
    --admin-port 8444
)
```

An absent or blank password with `--admin-port` prevents startup. Open `https://127.0.0.1:8444/` in a private browser window on this Mac. Enter `operator` and the password at the browser’s **Admin** Basic authentication prompt, not a Player sign-in. The page shows **Open matches** and, below it, **Players**. Both refresh together every five seconds or on **Refresh**. Click a Match or Game ID to copy just that ID. If either read fails, the page warns once and keeps both tables' last successful rows, if any. Close all private windows to clear cached credentials and stop the service with Ctrl-C.

## Short clocks for tests

Every online game gives each Player 10 minutes. To check what happens when a Clock runs out, start the service through its test-only runner instead, with a Clock of any whole number of seconds. It takes the same options as `serve`, except `--admin-port`, plus `--clock-seconds`:

```sh
node --import tsx test-support/run-short-clock-service.ts --clock-seconds 20 \
  --db "$PRIVATE/short-clock.sqlite" --host "$WIFI_IP" --port 8443 \
  --key "$PRIVATE/server.key" --cert "$PRIVATE/server.pem" --google-client-id "$GOOGLE_CLIENT_ID"
```

Use a fresh database of its own, never the playtest's: a game keeps the Clock it started with. Everything else is the real service, and the apps can't tell the difference. `serve` has no such setting.

## Stored data

The service initialises a fresh SQLite database as stored-data **version 9** for online matches. It refuses a database of any other version; there is no migration or legacy credential path. Use coordinated service and app builds and a new, empty database path for the playtest. Do not reset or overwrite the old database to start the new version. This is the only document that gives the version's number: the others link here.

## Player sign-in

Players are created only by signing in with Google and choosing a name in the apps: there is no provisioning, invitation or seat-script step. `serve` requires `--google-client-id`, the Google web OAuth client ID whose value is the ID tokens' `aud`.

`POST /v1/me/joins` requires the Player's chosen target, 15, 7, 3 or 1 points. Matchmaking pairs only Players seeking the same target, so different targets can wait at the same time; the confirmed target is stored with the match and returned in every snapshot.

`POST /v1/sessions` verifies the Google ID token server-side with Node's `node:crypto` and cached Google signing keys fetched from `https://www.googleapis.com/oauth2/v3/certs`. The Mac needs normal HTTPS access to Google for that fetch; the keys are cached for the response's `Cache-Control: max-age` and refreshed on rotation. The service stores only a digest of the active Player token; an accepted-exchange receipt retains the original reply solely for exact idempotent retry, as documented in [the service spec](../docs/online-game-service.md#players-sign-in-and-names). The newest sign-in owns the only active Player token; sign-out is always `204` and never changes a match.

## Checkpoints and evidence

Before a shared-board checkpoint, each actual test build must perform an authenticated read over the same Wi-Fi after signing in, a missing or invalid Player token must fail, and normal certificate validation must remain active. The automated local HTTPS tests do not replace two-phone evidence. Keep the database, TLS keys, Player tokens and Google ID tokens private; only outcome and counts belong in reports.
