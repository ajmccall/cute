# Online game service

Technical spec for the online game service under `server/`. The [online-game schema](schema/online-game.md) owns what players see and do. This document defines the service built under `server/`, how the operator runs it on the Mac, and the contract both native apps use independently.

## Stack and ownership

- One Node.js 24 LTS process (24.15 or newer in that major), TypeScript, npm lockfile, and [Fastify](https://fastify.dev/docs/latest/Reference/Validation-and-Serialization/) with explicit request and response schemas. Start with the bundled [`node:sqlite`](https://nodejs.org/docs/latest-v24.x/api/sqlite.html) driver (`DatabaseSync`); its release-candidate API avoids a separate native dependency for this playtest. Use prepared statements and short transactions. No separate database process, Docker requirement, cloud dependency, or background worker.
- The service is authoritative. Use [chess.js](https://jhlywa.github.io/chess.js/) for legal moves and check detection; implement the schema's specific endings and voluntary cube rules explicitly. Do not use the library's aggregate draw or game-over checks: Cute does not end play for repetition or move count. The native apps render the server's legal destinations and submit player intent, never a position, result, stake or claimed colour.
- Use one durable SQLite file at a configured path, initialised as stored-data **version 4**. Player-enabled online play uses a fresh database; there is no migration from versions 1–3 and older files are refused. Store Player rows keyed by Google's stable subject, games with their seat→Player columns, matchmaking, join/cancellation/action receipts keyed by Player, removal evidence, and accepted-exchange receipts. Reopening the file must not seed over saved data and must preserve games and retries. No public history or event-sourced model.

## Phone API: HTTPS and JSON v1

The base URL is configured for test installs. Calls use `application/json` for bodies and `Cache-Control: no-store` for responses. Requests and responses never put secrets or names in URLs, and names never reach logs or error messages. Authenticated routes use `Authorization: Bearer <Player token>`. There is one credential type: the Player token returned by `POST /v1/sessions`; installation, seat, join and invite credentials and their routes are removed.

The authoritative wire shapes and fixtures are `server/contract/openapi.json` (contract version 2.0.0) and `server/contract/fixtures/`.

| Request | Body or input | Success |
|---|---|---|
| `POST /v1/sessions` | `{ "idToken": "…", "nonce": "…" }`. No bearer. | `200` with `{ "playerToken": "…", "player": { "name": <string or null> }, "suggestedName": <string or null>, "game": <snapshot> or null }`. The nonce doubles as the idempotency key. |
| `DELETE /v1/session` | Optional bearer. | Always `204`, with no body. Clears a live Player token; does nothing for a missing, invalid or already dead token. |
| `GET /v1/me/game` | Bearer Player token. No body. | `200` with `{ "game": <snapshot> or null }`. `null` is confirmed absence only; a removed game is `410`. |
| `POST /v1/me/game/actions` | Bearer Player token plus the action body below. | `200` with `{ "seat": "white" or "black", "acceptedRevision": <integer>, "game": <snapshot> }`. `acceptedRevision` identifies the original commit; `game` is the latest confirmed snapshot of that game for the seat, which can be newer on retry. |
| `POST /v1/me/joins` | Bearer Player token and `{ "joinId": "<uuid>" }`. | `200` with `{ "seat": "white" or "black", "game": <snapshot> }`. The snapshot is the Player's waiting game or the matched game. |
| `POST /v1/me/cancel-waiting` | Bearer Player token and `{ "cancelId": "<uuid>" }`. | `200` with `{ "outcome": "cancelled" }` or `{ "outcome": "matched", "seat": <colour>, "game": <snapshot> }`. |
| `PUT /v1/me/name` | Bearer Player token and `{ "name": "…" }`. | `200` with `{ "player": { "name": "…" }, "game": <snapshot> or null }`. |

Every authenticated route authenticates the Player token before looking up their current game or matching, cancelling waiting, saving a name, or submitting an action. Game access is gated on a confirmed name; an unnamed Player receives `422 actionNotAllowed` on game routes until `PUT /v1/me/name` succeeds. `POST /v1/sessions` and `PUT /v1/me/name` return `game: null` when the Player has no game or their retained game was removed; `GET /v1/me/game` is the authoritative lookup that returns `410 gameRemoved`, `gameExpired` or `gameCancelled` instead of `game: null`.

### Snapshot

Every route returns the same seat-specific `game` shape. A revision is a nonnegative integer, starting at `0`. Every accepted new join claim or action increments it once. Snapshot fields are read together from committed state.

| Field | JSON value |
|---|---|
| `id`, `revision` | Unique opaque game ID and revision integer. The game ID travels in the snapshot, not in a route. |
| `seat` | The requesting Player's `white` or `black` Seat. |
| `state` | `waiting`, `playing`, `awaitingDouble`, `awaitingAutomatic`, or `finished`. Removal is an error response, not a playable snapshot. |
| `fen`, `inCheck` | FEN string and boolean for whether the side to move is in check. A waiting matchmaking game already carries the standard opening position and `false`, with no legal moves. |
| `captures` | `{ "white": [], "black": [] }`, each array listing the piece kinds that seat has taken, in capture order: `pawn`, `knight`, `bishop`, `rook`, `queen`. |
| `stake`, `nextDoubler` | Current stake in whole points and `white`, `black` or `null` if neither has sole offer rights. At 64 there is no offer regardless of the stored right. |
| `pendingDouble` | `{ "offerer": <colour>, "responder": <colour> }` or `null`. The current `stake` is the old stake until Take commits. |
| `result` | `null`, or `{ "winner": <colour or null for a draw>, "reason": <reason>, "awardHalfPoints": { "white": <integer>, "black": <integer> } }`. Reasons are `checkmate`, `stalemate`, `insufficientMaterial`, `resignation`, `doubleDeclined`, `opponentStopped`, and `bothStopped`. One half-point unit is ½ point; no match totals. |
| `legalMoves` | Array of `{ "from": "e2", "to": "e4" }` or `{ "from": "a7", "to": "a8", "promotion": "queen" }`. Only list moves for the requesting seat when it has the turn in `playing`; otherwise `[]`. Promotion options are separate moves. |
| `pendingAutomatic` | The live automatic decision while `awaitingAutomatic`, otherwise `null`: `{ "decisionId", "currentStake", "proposedStake", "yourAnswer" }`. `yourAnswer` is the requesting seat's committed answer, never the opponent's. |
| `automaticOutcome` | Latest resolved automatic decision, or `null`: `{ "decisionId", "currentStake", "proposedStake", "choices": { "white", "black" }, "outcome" }`, where outcome is `bothContinued`, `whiteContinued`, `blackContinued` or `bothStopped`. |
| `names` | `{ "white": <string or null>, "black": <string or null> }`, the names captured when each occupied Seat was taken. An open Seat is `null`; a waiting snapshot exposes only the requesting Player's already occupied Seat and never reveals a prospective opponent. A rename does not change captured Seat names. |

Colours on the wire are `white` and `black`. The apps derive material advantage from the position and format awards and status using the player-facing schema.

### Players, sign-in and names

`POST /v1/sessions` accepts a Google ID token and a nonce that doubles as the exchange idempotency key. The service verifies the ID token with Node's `node:crypto` and cached Google signing keys from `https://www.googleapis.com/oauth2/v3/certs`:

- the JWT has three canonical base64url parts and header `alg` is `RS256`; look up `kid` in the cached JWKS, refreshing once on a miss for key rotation;
- verify the RSA-SHA256 signature over `header.payload`;
- require `iss` to be `https://accounts.google.com` or `accounts.google.com`, `aud` to equal the configured Google web client ID, `exp` not to have passed, and the token's `nonce` claim to equal the presented nonce;
- use the provider `sub` as the Player key, never email, and read `given_name` and `name` only for the creation suggestion.

The service caches keys for the Google response's `Cache-Control: max-age` and shares one fetch between concurrent sign-ins. A Google key-fetch failure is a service error (`500 internalError`), not a successful or invalid sign-in. There is no exchange rate limit for this LAN beta; capturing an ID token and nonce on the LAN and replaying it within its lifetime is a recorded beta limitation.

The Player token is 32 random bytes, unpadded base64url. The Player's active credential row stores only `digest(token, 32)`, one token per Player; a new successful sign-in overwrites it, so only the newest sign-in stays active and older tokens receive `401 invalidCredential`. The token has no expiry. Sign-out clears the active token when the bearer matches it and is always `204`, including for a dead token; it does not change any game, Seat, waiting game or pending join.

The nonce is the idempotency key. An exact retry with the same nonce and exact same ID token returns the original reply, including the same `playerToken`, without rotating the session again, including across restart. A different ID token presenting an already-used nonce returns `401 invalidCredential`. **Storage exception:** to preserve both the digest-only active credential and exact retry, an accepted-exchange receipt separately retains the exact original response (which includes that `playerToken`) solely for idempotent replay. The receipt is keyed by nonce and bound to the Google subject and ID token, cannot be used to authenticate, and is retained after supersession or sign-out; exact retry still returns the original reply while the old token remains invalid.

A Player's chosen name is confirmed with `PUT /v1/me/name` before any game access. Names are normalised with Unicode NFKC, trimmed, and inner whitespace collapsed to a single space; the result must be 1–20 grapheme clusters and contain at least one letter or digit. Only Unicode letters, combining marks, digits, space, hyphen-minus, straight or typographic apostrophe and full stop are allowed; control, format, surrogate, private-use, unassigned and line/paragraph-separator characters are rejected. Uniqueness uses the normalised key with Unicode case folding and whitespace collapse (so `Straße`/`Strasse` and `ALASDAIR`/`alasdair` collide). An invalid name returns `422 invalidName`; another Player's name returns `409 nameTaken`. On Player creation only, `suggestedName` is returned from a valid `given_name`, otherwise a valid full `name`, otherwise `null`, and is never truncated; later sign-ins ignore Google's name claims. The name is captured into the game snapshot when the Seat is taken and a later rename does not change any captured Seat name.

### Matchmaking, cancellation and lookup

A Player has at most one current game or pending join across phones. A Player's current game is the game they created or joined; filling an older waiting game makes it current, and a finished or removed current game stays current for lookup until a fresh join replaces it. `POST /v1/me/joins` authenticates the Player and requires a confirmed name. Receipt lookup by Player and `joinId` comes first: an exact retry returns the original Seat and that game's latest snapshot, even after matching or restart. A Player whose current game is waiting, playing, awaitingDouble or awaitingAutomatic gets `409 activeGame`; a finished or removed game does not block a fresh join and leaves the opponent's final board intact. Matching serializes joins, expires unmatched games at their persisted 24-hour deadline, assigns the oldest eligible waiting game (equal creation times broken by creation order), or creates a new waiting game with a randomly selected creator colour, standard opening, stake one and revision zero. Filling the open Seat increments revision once and starts play; no game ID, seat credential or invite is entered. A waiting snapshot carries the creator's captured name and a null open Seat; the joining Player's reply reveals both captured names and the opposite seat.

Unmatched waiting games expire 24 hours after creation and never match. Their creator receives `410 gameExpired` on lookup and on retry of the original join; they may join again. `POST /v1/me/cancel-waiting` authenticates the Player and only the waiting game creator may cancel. Cancellation and matching resolve atomically in the same transaction: cancellation returns `{ "outcome": "cancelled" }` and permanently removes the waiter; matching returns `{ "outcome": "matched", seat, game }` with the current snapshot. Cancellation receipts are keyed by Player and survive restart; a repeat returns the known outcome. Cancelled waiting gives `410 gameCancelled` on lookup; an operator reset keeps the game row and its seat→Player columns as removal evidence and gives `410 gameRemoved`. `GET /v1/me/game` returns `200 { "game": null }` only when no retained game exists, never `404`; a transport failure or `5xx` proves nothing and must not be treated as absence or removal. Leaving, disconnecting, backgrounding or quitting never forfeits, answers or cancels anything.

### Actions, retries and errors

Each action carries a client-generated UUID `actionId`, integer `expectedRevision` from the displayed snapshot, and a `kind`. For `move`, include algebraic `from` and `to` squares and `promotion` only when required (`queen`, `rook`, `bishop`, or `knight`). `offerDouble`, `take`, `decline`, and `resign` have no additional fields. `answerAutomatic` carries `decisionId` and `answer` of `continue` or `stop`. Example:

```json
{
  "actionId": "8327a1aa-0f32-4ef3-bf91-d21bd80728a7",
  "expectedRevision": 1,
  "kind": "move",
  "from": "e2",
  "to": "e4"
}
```

- Authenticate the Player token before game lookup. Receipts are keyed by Player and store the action ID, payload, game and accepted revision. Look up an accepted receipt **before** testing `expectedRevision`: a receipt with the same validated payload returns its original accepted revision with the latest confirmed snapshot of that receipt's game, without writing again. The same Player's action ID with different content is `409 actionIdReused`. A receipt cannot cross Player boundaries or apply its action to a newer game.
- A new action acts on the Player's current game. No current game is `422 actionNotAllowed`; a removed game is its `410` removal error. The action must match the current revision and the game's phase, turn and eligibility rules. Commit the changed state and receipt in one transaction, before replying. A transport error or `5xx` is not proof an action failed to commit; leave it unresolved and retry the same request. The phone never rewrites the action against a newer revision and never replaces a newer snapshot with an older reply.
- `answerAutomatic` binds to its `decisionId` rather than `expectedRevision`: a live decision accepts an answer whose displayed revision the other seat has already moved past, and any other decision id, live or resolved, is rejected with `staleRevision`. The same decision's eligible answer from the other seat is not invalidated; a seat that already answered or reuses an action ID with different content is rejected. Until both answers commit, every response omits the opponent's choice and any revealing result.
- Use these stable error codes in `{ "error": "<code>" }`. Do not expose other games, secrets, names or storage errors.

| Status | Code | Meaning |
|---|---|---|
| `400` | `invalidRequest` | Malformed request or unsupported fields. |
| `401` | `invalidCredential` | Missing, invalid, signed-out or superseded Player token, or rejected Google exchange credential. |
| `409` | `staleRevision` | A new action's expected revision does not match the current revision, or an automatic answer names another decision. Refresh; do not replay it with a new revision. |
| `409` | `actionIdReused` | This Player already used that action ID with different content. |
| `409` | `activeGame` | This Player's current game is still unfinished, so they cannot join another. |
| `409` | `nameTaken` | Another Player holds that normalised, case-folded name. |
| `410` | `gameRemoved` | An operator reset removed the Player's retained game. No old board is returned. |
| `410` | `gameExpired` | The unmatched waiting game expired at its 24-hour deadline. |
| `410` | `gameCancelled` | The waiting creator explicitly cancelled that waiting game. |
| `422` | `actionNotAllowed` | Valid request shape but disallowed by the game phase, seat, chess rules, or a missing confirmed name. |
| `422` | `invalidName` | The name fails the normalisation, character, content or grapheme-cluster rules. |
| `429` | `tryLater` | Reserved in the error table; no current route rate-limits. |

An operator reset keeps the old game row, its `removed` marker and its seat→Player columns as removal evidence, so the affected Players receive `410 gameRemoved` on lookup, action or cancel while still being able to join a fresh game afterwards. No credential verifiers or invite columns remain in the version 4 format. Never reuse a game ID.

## Automatic doubles (#125)

Every new online game has automatic doubles for both Opening and Endgame milestones, with no online setting. The schema owns the position thresholds (shared with Local game), interface, privacy and outcomes in online-game#C18 through online-game#C29; the service does not use chess.js's aggregate draw or repetition checks.

The wire names are the snapshot's `awaitingAutomatic` state, `pendingAutomatic` (decision identity, current and proposed stakes, and the requesting seat's own answer only, which is also its eligibility), `automaticOutcome` (the most recent resolution's decision identity, stakes, both choices and one of `bothContinued`, `whiteContinued`, `blackContinued`, `bothStopped`), the `answerAutomatic` action carrying `decisionId` and `answer` of `continue` or `stop`, and the `opponentStopped` and `bothStopped` result reasons. `server/contract/openapi.json` and its fixtures are authoritative.

Extend the completed-move transition: after legal move/promotion and capture processing, apply chess endings first; only a continuing game may spend a milestone and enter `awaitingAutomatic`. Persist the move, captures, milestone changes, pending decision and action receipt in one transaction. Both milestones start available. During the pending decision, keep the old stake, voluntary offer rights and post-move side to move until resolution commits a new stake or result. The endgame milestone is checked first and retires any unused opening milestone. Spent or retired milestones never re-arm; at 64 skip the decision; at 32 the proposed stake is 64. Resolving keeps the position and does not transfer voluntary offer rights.

A pending decision has a stable identity specific to that game and occurrence and one immutable answer slot per seat. Either seat may answer first regardless of turn; the first answer and receipt commit together, and the second answer, resolved choices, new stake or result/award and receipt commit together. Retry semantics remain receipt-first and exactly-once, including after resolution or later play. Before both answers commit, every seat-facing read, action reply, retry and error omits the opponent's choice and any revealing result; snapshots are built from authenticated seat-specific views before serialization, not by sending private state and hiding it. Once both commit, both choices and the outcome are public to the two seats. Pending decisions have no deadline; leaving, backgrounding, disconnecting or quitting never answers or forfeits them. Treat awaiting-automatic as an active unfinished game for join guards.

## Run it on the Mac

Node 24.15+ within major 24 and npm are required. Start with a fresh SQLite database file: the service initialises version 4 and refuses earlier versions; no migration or legacy credential path is supported. The service listens only on the supplied address and serves HTTPS only. Do not expose it to the Internet. Keep the database, CA, private key and Player tokens and ID tokens out of this repository, issue comments, logs and chat.

```sh
cd server
npm ci
umask 077
mkdir -p "$HOME/cute-playtest"
PRIVATE="$HOME/cute-playtest"
# Set to this Mac's Wi-Fi IPv4 address, reachable by both test phones.
WIFI_IP=192.168.1.10
# The Google web OAuth client ID: the ID token audience both apps request.
GOOGLE_CLIENT_ID=000000000000-example.apps.googleusercontent.com
# Dedicated local CA and a server certificate whose IP SAN matches the endpoint.
openssl req -x509 -newkey rsa:3072 -nodes -days 30 \
  -keyout "$PRIVATE/ca.key" -out "$PRIVATE/ca.pem" -subj '/CN=Cute playtest CA' \
  -addext 'basicConstraints=critical,CA:TRUE' -addext 'keyUsage=critical,keyCertSign,cRLSign'
openssl req -newkey rsa:2048 -nodes -keyout "$PRIVATE/server.key" \
  -out "$PRIVATE/server.csr" -subj '/CN=Cute playtest server'
printf 'subjectAltName=IP:%s\nextendedKeyUsage=serverAuth\n' "$WIFI_IP" > "$PRIVATE/server.ext"
openssl x509 -req -in "$PRIVATE/server.csr" -CA "$PRIVATE/ca.pem" -CAkey "$PRIVATE/ca.key" \
  -CAcreateserial -out "$PRIVATE/server.pem" -days 7 -extfile "$PRIVATE/server.ext"
node --import tsx src/cli.ts serve --db "$PRIVATE/game.sqlite" --host "$WIFI_IP" --port 8443 \
  --key "$PRIVATE/server.key" --cert "$PRIVATE/server.pem" --google-client-id "$GOOGLE_CLIENT_ID"
```

Trust `ca.pem` on the iOS test device using system CA trust and in the Android **debug-only** network security configuration. Never install the CA private key on a phone. Both builds use `https://<WIFI_IP>:8443`, validate the hostname/IP and certificate normally, and have the necessary local-network permission. See the service spec references in [the schema](schema/online-game.md) and platform conventions. Keep normal certificate validation enabled. No public listener, port forwarding or discovery is needed.

Players are created only by signing in with Google and choosing a name in the apps; there is no provisioning or invite script and the operator does not seed Players or seats. `serve` requires `--google-client-id`, the web OAuth client ID whose value Google puts in the ID tokens' `aud`. Restart with the same command and database; restart never resets. Reset is an explicit private operator action: `node --import tsx src/cli.ts reset --db "$PRIVATE/game.sqlite" --game "$GAME_ID"`. It marks that game removed, removes its board, and leaves `410 gameRemoved` evidence for its Players. Destroy private files and revoke/remove test CA trust after the playtest.

## Tests and evidence

Automated service tests drive the service through its HTTPS contract with isolated SQLite files and controlled Google signing keys and ID-token inputs; CI never calls a live Google login. They cover first and exact-retry sign-in, invalid tokens, newest-sign-in replacement, idempotent sign-out, name rules and collisions, waiting/active/finished lookup, absence versus removal, concurrent sign-ins and joins, matching/cancellation atomicity, action and automatic-answer receipts, lost replies, and restarts against the same database. The checked-in fixtures in `server/contract/fixtures/` are shared by both apps. Run the suite with `npm ci && npm test` in `server/`. Device and playtest evidence remains the platform tickets' responsibility; automated tests do not establish spoken VoiceOver/TalkBack output or two-phone TLS/playtest setup.
