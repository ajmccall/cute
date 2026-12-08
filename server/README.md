# Online playtest service (operator)

Node 24.15+ within major 24 and npm are required. The service listens only on the supplied address and serves HTTPS only. Do not expose it to the Internet. Keep the database, CA, private key, seat credentials and invites outside this repository. Do not paste them into issue comments, logs or chat. The following is a local playtest setup; choose a private directory and keep its contents private.

```sh
cd server
npm ci
umask 077
mkdir -p "$HOME/cute-playtest"
PRIVATE="$HOME/cute-playtest"
# Set to this Mac's Wi-Fi IPv4 address, reachable by both test phones.
WIFI_IP=192.168.1.10
# Dedicated local CA and a server certificate whose IP SAN matches the endpoint.
openssl req -x509 -newkey rsa:3072 -nodes -days 30 \
  -keyout "$PRIVATE/ca.key" -out "$PRIVATE/ca.pem" -subj '/CN=Cute playtest CA' \
  -addext 'basicConstraints=critical,CA:TRUE' -addext 'keyUsage=critical,keyCertSign,cRLSign'
openssl req -newkey rsa:2048 -nodes -keyout "$PRIVATE/server.key" \
  -out "$PRIVATE/server.csr" -subj '/CN=Cute playtest server'
printf 'subjectAltName=IP:%s\nextendedKeyUsage=serverAuth\n' "$WIFI_IP" > "$PRIVATE/server.ext"
openssl x509 -req -in "$PRIVATE/server.csr" -CA "$PRIVATE/ca.pem" -CAkey "$PRIVATE/ca.key" \
  -CAcreateserial -out "$PRIVATE/server.pem" -days 7 -extfile "$PRIVATE/server.ext"
```

Trust `ca.pem` on the iOS test device using system CA trust and in the Android **debug-only** network security configuration. Never install the CA private key on a phone. Both builds must use `https://<WIFI_IP>:8443`, validate the hostname/IP and certificate normally, and have the necessary local-network permission. See [the service spec](../docs/online-game-service.md#run-it-on-the-mac) for platform references. Do not disable verification or ship the debug trust configuration in a production build.

Provision the preassigned checkpoint in a private file (the output includes credentials). The CLI refuses to overwrite an active game. Install each corresponding seat and the same game ID privately in its actual test build; do not put them in source control.

```sh
node --import tsx src/cli.ts provision --db "$PRIVATE/game.sqlite" --preassigned > "$PRIVATE/seats.json"
node --import tsx src/cli.ts serve --db "$PRIVATE/game.sqlite" --host "$WIFI_IP" --port 8443 \
  --key "$PRIVATE/server.key" --cert "$PRIVATE/server.pem"
```

Keep this terminal open; Ctrl-C stops the service. Restart with the same command and database; restart does not reset. For the invited game instead, explicitly reset the old game first, provision White, and issue Black's invite in another private file. Obtain `GAME_ID` from the private provisioning file without publishing the file or credentials.

```sh
node --import tsx src/cli.ts reset --db "$PRIVATE/game.sqlite" --game "$GAME_ID"
node --import tsx src/cli.ts provision --db "$PRIVATE/game.sqlite" > "$PRIVATE/white.json"
# Set GAME_ID to the new ID from white.json.
node --import tsx src/cli.ts invite --db "$PRIVATE/game.sqlite" --game "$GAME_ID" > "$PRIVATE/invite.json"
```

Deliver only the invite value to Black through a private channel; White's credential stays private. Running `invite` again replaces the unused invite without changing White's seat. Invites expire after 24 hours. Reset removes the old game and its board, and is distinct from restarting. Destroy private files and revoke/remove test CA trust after the playtest.

Before the shared-board checkpoint, each actual test build must perform an authenticated GET over the same Wi-Fi, a missing credential must fail, and normal certificate validation must remain active. The automated local HTTPS test does not replace this two-phone evidence.

## Matchmaking (#93)

New clients join automatically over the existing HTTPS connection; the operator no longer needs to provision seats or invites for them. Start the service with the `serve` command above, using a private persistent database and the same CA/certificate setup. Restarting preserves games and retries; reset remains a private explicit operator action. The provisioning and invite commands above remain available for legacy clients and the original connection checkpoint, not for the new player-facing flow.

On first startup with a version 1 database the service migrates it transactionally, retaining existing games, credentials, accepted claims and action receipts. Back up the database safely before upgrade; older service versions refuse the migrated version. Updated clients with legacy seats must first associate them using the seat credential, as specified in [the matchmaking contract](../docs/online-game-service.md#matchmaking-extension-for-93). Protect the database, TLS keys and all credentials as before.
