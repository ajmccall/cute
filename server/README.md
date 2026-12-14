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

Keep this terminal open; Ctrl-C stops the service. Restart with the same command and database; restart does not reset. Reset is an explicit private operator action: `node --import tsx src/cli.ts reset --db "$PRIVATE/game.sqlite" --game "$GAME_ID"`. It removes that game and its board. Destroy private files and revoke/remove test CA trust after the playtest.

Before the shared-board checkpoint, each actual test build must perform an authenticated GET over the same Wi-Fi, a missing credential must fail, and normal certificate validation must remain active. The automated local HTTPS test does not replace this two-phone evidence.

## Matchmaking (#93)

New clients join automatically over the existing HTTPS connection; the operator no longer needs to provision seats or invites for them. Start the service with the `serve` command above, using a private persistent database and the same CA/certificate setup. Restarting preserves games and retries; reset remains a private explicit operator action. Only `provision --preassigned` remains for the connection checkpoint; invite issuance and invite-only provisioning are no longer supported.

On startup, version 1 or 2 databases migrate to version 3. Unmatched legacy invite-only games are removed with authenticated `gameRemoved`; current matchmaking records, playing games, credentials, accepted claims and action receipts remain intact. Back up the database safely before upgrade; older service versions refuse the migrated version. Updated clients with legacy seats must first associate them using the seat credential, as specified in [the matchmaking contract](../docs/online-game-service.md#matchmaking-extension-for-93). Protect the database, TLS keys and all credentials as before.

## Automatic doubles (#125)

Every new online game has automatic doubles and no setting, so nothing extra is provisioned. A game stored before this feature has no milestones or pending decision in its saved state: start the feature's playtest with a fresh database file, or `reset` the named game first. No migration or mixed-version compatibility is provided for that transition.
