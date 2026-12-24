# Online game service

Technical spec for the online game service under `server/`. The [online-game schema](schema/online-game.md) owns what players see and do. This document defines the service built under `server/`, how the operator runs it on the Mac, and the contract both native apps use independently.

## Stack and ownership

- One Node.js 24 LTS process (24.15 or newer in that major), TypeScript, npm lockfile, and [Fastify](https://fastify.dev/docs/latest/Reference/Validation-and-Serialization/) with explicit request and response schemas. Start with the bundled [`node:sqlite`](https://nodejs.org/docs/latest-v24.x/api/sqlite.html) driver (`DatabaseSync`); its release-candidate API avoids a separate native dependency for this playtest. Use prepared statements and short transactions. No separate database process, Docker requirement, cloud dependency, timer or background worker.
- The service is authoritative. Use [chess.js](https://jhlywa.github.io/chess.js/) for legal moves and check detection; implement the schema's specific endings and voluntary cube rules explicitly. Do not use the library's aggregate draw or game-over checks: Cute does not end play for repetition or move count. The native apps render the server's legal destinations and submit player intent, never a position, result, stake or claimed colour.
- Use one durable SQLite file at a configured path, initialised at the current stored-data version ([Stored data](../server/README.md#stored-data)). Online matches require a fresh database; any other version is refused and no migration is provided. Store Player rows keyed by Google’s stable subject, matches with stable membership, target, score and latest game, matchmaking by target, join/cancellation/action receipts keyed by Player, removal evidence, and accepted-exchange receipts. Reopening the file preserves matches, chosen targets and retry outcomes. The current game keeps its moves for Players to look back through (Move history, below), but there is no history of earlier games or matches and no event-sourced model.

## Phone API: HTTPS and JSON v1

The base URL is configured for test installs. Calls use `application/json` for bodies and `Cache-Control: no-store` for responses. Requests and responses never put secrets or names in URLs, and names never reach logs or error messages. Authenticated routes use `Authorization: Bearer <Player token>`. There is one credential type: the Player token returned by `POST /v1/sessions`; installation, seat, join and invite credentials and their routes are removed.

The authoritative wire shapes and fixtures are `server/contract/openapi.json` (contract version 8.0.0) and `server/contract/fixtures/`.

| Request | Body or input | Success |
|---|---|---|
| `POST /v1/sessions` | `{ "idToken": "…", "nonce": "…" }`. No bearer. | `200` with `{ "playerToken": "…", "player": { "name": <string or null> }, "suggestedName": <string or null>, "game": <snapshot> or null }`. The nonce doubles as the idempotency key. |
| `DELETE /v1/session` | Optional bearer. | Always `204`, with no body. Clears a live Player token; does nothing for a missing, invalid or already dead token. |
| `GET /v1/me/game` | Bearer Player token. No body. | `200` with `{ "game": <snapshot> or null }`. `null` is confirmed absence only; a removed match is `410`. |
| `POST /v1/me/game/actions` | Bearer Player token plus the action body below. | `200` with `{ "seat": "white" or "black", "acceptedRevision": <integer>, "game": <snapshot> }`. `acceptedRevision` identifies the original commit within the match. `game` is that match’s latest confirmed snapshot, which can show a later game and different seats on retry. |
| `POST /v1/me/joins` | Bearer Player token and `{ "joinId": "<uuid>", "target": 15 }`, with `target` one of 15, 7, 3 or 1. | `200` with `{ "seat": "white" or "black", "game": <snapshot> }`. The snapshot shows the Player’s waiting match or paired match, with the confirmed target in `game.match.target`. |
| `POST /v1/me/cancel-waiting` | Bearer Player token and `{ "cancelId": "<uuid>" }`. | `200` with `{ "outcome": "cancelled" }` or `{ "outcome": "matched", "seat": <colour>, "game": <snapshot> }`. |
| `PUT /v1/me/name` | Bearer Player token and `{ "name": "…" }`. | `200` with `{ "player": { "name": "…" }, "game": <snapshot> or null }`. |

Every authenticated route authenticates the Player token before looking up their current match or joining, cancelling waiting, saving a name, or submitting an action. Game access is gated on a confirmed name; an unnamed Player receives `422 actionNotAllowed` on game routes until `PUT /v1/me/name` succeeds. `POST /v1/sessions` and `PUT /v1/me/name` return `game: null` when the Player has no match or their retained match was removed; `GET /v1/me/game` is the authoritative lookup that returns `410 gameRemoved`, `gameExpired` or `gameCancelled` instead of `game: null`.

### Snapshot

Every route that returns a board uses the same seat-specific `game` shape. `game.match.id` identifies the match; `game.id` identifies the game currently shown. A revision is a nonnegative integer that starts at `0` for the waiting match and increases once per join claim, accepted new action (including one that starts a new game) and loss on time. Compare revisions only within the same match. Snapshot fields are read together from committed state.

| Field | JSON value |
|---|---|
| `id`, `revision` | Unique game UUID and match-scoped revision. Send the displayed game UUID as `gameId` on every action. |
| `seat` | The requesting Player's `white` or `black` Seat. |
| `state` | `waiting`, `playing`, `awaitingDouble`, `awaitingAutomatic`, `betweenGames`, or `matchOver`. Removal is an error response, not a playable snapshot. |
| `fen`, `inCheck` | FEN string and boolean for whether the side to move is in check. A waiting match already carries the standard opening position and `false`, with no legal moves. |
| `captures` | `{ "white": [], "black": [] }`, each array listing the piece kinds that seat has taken, in capture order: `pawn`, `knight`, `bishop`, `rook`, `queen`. |
| `moveHistory` | The current game’s confirmed moves, oldest first, each in the form of `legalMoves`. The same for both seats; `[]` at the opening position (Move history, below). |
| `stake`, `nextDoubler` | Current stake in whole points and `white`, `black` or `null` if neither has sole offer rights. At 64 there is no offer regardless of the stored right. |
| `pendingDouble` | `{ "offerer": <colour>, "responder": <colour> }` or `null`. The current `stake` is the old stake until Take commits. |
| `pendingDraw` | `{ "offerId": <uuid>, "offerer": <colour>, "responder": <colour> }` or `null`. The open draw offer, the same for both seats, before and after the offerer moves. `state` stays `playing` while it is open. |
| `result` | `null`, or `{ "winner": <colour or null for a draw>, "reason": <reason>, "awardHalfPoints": { "white": <integer>, "black": <integer> } }`. Reasons are `checkmate`, `stalemate`, `insufficientMaterial`, `resignation`, `doubleDeclined`, `opponentStopped`, `bothStopped`, `agreedDraw`, and `outOfTime`. One half-point unit is ½ point. This is the game award, not the match score. An unfinished game has no result even if the match was conceded. |
| `legalMoves` | Array of `{ "from": "e2", "to": "e4" }` or `{ "from": "a7", "to": "a8", "promotion": "queen" }`. Only list moves for the requesting seat when it has the turn in `playing`, with or without an open draw offer; otherwise `[]`. Promotion options are separate moves. |
| `offerDrawAvailable` | Boolean for the requesting seat: `true` only in `playing` on that seat’s turn, with no draw offer open from either seat and none made yet this turn. |
| `drawDeclined` | Boolean for the requesting seat: `true` when its own latest draw offer was declined, by an answer, a move or a double, until it next moves or either seat makes a new offer. An automatic decision, the end of the game or `leaveMatch` also makes it `false`. |
| `pendingAutomatic` | The live automatic decision while `awaitingAutomatic`, otherwise `null`: `{ "decisionId", "currentStake", "proposedStake", "yourAnswer" }`. `yourAnswer` is the requesting seat's committed answer, never the opponent's. |
| `automaticOutcome` | Latest resolved automatic decision, or `null`: `{ "decisionId", "currentStake", "proposedStake", "choices": { "white", "black" }, "outcome" }`, where outcome is `bothContinued`, `whiteContinued`, `blackContinued` or `bothStopped`. |
| `clocks` | `{ "remainingMs": { "white": <integer>, "black": <integer> }, "running": <colour or null> }`, measured when the reply was made (Clocks, below). |
| `names` | `{ "white": <string or null>, "black": <string or null> }`, the names captured when each occupied Seat was taken. An open Seat is `null`; a waiting snapshot exposes only the requesting Player's already occupied Seat and never reveals a prospective opponent. A rename does not change captured names, and names follow their Players when the colours swap. |
| `match` | `{ "id": <match UUID>, "target": 15, "scoreHalfPoints": { "white": <integer>, "black": <integer> }, "ready": <object or null>, "result": <object or null> }`. `target` is 15, 7, 3 or 1 whole points, fixed when the match is created and present in every snapshot from waiting through `matchOver`; score is in half-point units. |
| `match.ready` | `{ "white": <boolean>, "black": <boolean> }` only in `betweenGames`; otherwise `null`. |
| `match.result` | `{ "winner": <colour or null for a draw>, "reason": "targetReached" or "concession" }` only in `matchOver`; otherwise `null`. |

Colour keys refer to the seats of the reported game, not the first game’s colours. Use `seat` to put the requesting Player’s score and readiness first, and `names` to label the current colours. Match totals follow the Players across games. The apps derive material advantage from the position and format awards and status using the player-facing schema.

### Players, sign-in and names

`POST /v1/sessions` accepts a Google ID token and a nonce that doubles as the exchange idempotency key. The service verifies the ID token with Node's `node:crypto` and cached Google signing keys from `https://www.googleapis.com/oauth2/v3/certs`:

- the JWT has three canonical base64url parts and header `alg` is `RS256`; look up `kid` in the cached JWKS, refreshing once on a miss for key rotation;
- verify the RSA-SHA256 signature over `header.payload`;
- require `iss` to be `https://accounts.google.com` or `accounts.google.com`, `aud` to equal the configured Google web client ID, `exp` not to have passed, and the token's `nonce` claim to equal the presented nonce;
- use the provider `sub` as the Player key, never email, and read `given_name` and `name` only for the creation suggestion.

The service caches keys for the Google response's `Cache-Control: max-age` and shares one fetch between concurrent sign-ins. A Google key-fetch failure is a service error (`500 internalError`), not a successful or invalid sign-in. There is no exchange rate limit for this LAN beta; capturing an ID token and nonce on the LAN and replaying it within its lifetime is a recorded beta limitation.

The Player token is 32 random bytes, unpadded base64url. The Player's active credential row stores only `digest(token, 32)`, one token per Player; a new successful sign-in overwrites it, so only the newest sign-in stays active and older tokens receive `401 invalidCredential`. The token has no expiry. Sign-out clears the active token when the bearer matches it and is always `204`, including for a dead token; it does not change any match, Seat or pending join.

The nonce is the idempotency key. An exact retry with the same nonce and exact same ID token returns the original reply, including the same `playerToken`, without rotating the session again, including across restart. A different ID token presenting an already-used nonce returns `401 invalidCredential`. **Storage exception:** to preserve both the digest-only active credential and exact retry, an accepted-exchange receipt separately retains the exact original response (which includes that `playerToken`) solely for idempotent replay. The receipt is keyed by nonce and bound to the Google subject and ID token, cannot be used to authenticate, and is retained after supersession or sign-out; exact retry still returns the original reply while the old token remains invalid.

A Player's chosen name is confirmed with `PUT /v1/me/name` before any game access. Names are normalised with Unicode NFKC, trimmed, and inner whitespace collapsed to a single space; the result must be 1–20 grapheme clusters and contain at least one letter or digit. Only Unicode letters, combining marks, digits, space, hyphen-minus, straight or typographic apostrophe and full stop are allowed; control, format, surrogate, private-use, unassigned and line/paragraph-separator characters are rejected. Uniqueness uses the normalised key with Unicode case folding and whitespace collapse (so `Straße`/`Strasse` and `ALASDAIR`/`alasdair` collide). An invalid name returns `422 invalidName`; another Player's name returns `409 nameTaken`. On Player creation only, `suggestedName` is returned from a valid `given_name`, otherwise a valid full `name`, otherwise `null`, and is never truncated; later sign-ins ignore Google's name claims. The name is captured into the match when the Player joins and does not change on rename or when colours swap.

### Matchmaking, cancellation and lookup

A Player has at most one current match or pending join across phones. Their current match is the one they most recently created or joined, regardless of when that match was created. The completed or removed match remains current for lookup until that Player joins again. The opponent retains their own current match independently, including its final board, score and result. No acknowledgement is required to join again; there is no match history route.

`POST /v1/me/joins` authenticates the Player, requires a confirmed name and requires one allowed `target` of 15, 7, 3 or 1 whole points. A missing or unsupported target is `400 invalidRequest` and allocates no Seat, creates no match and leaves any existing receipt untouched. Receipt lookup by Player and `joinId` comes first and binds the original target: an exact retry with the same target returns the original match’s latest snapshot and requesting Player’s seat in that snapshot, with its confirmed target, even after matching, a colour swap, or restart. The same `joinId` with a different target is not an exact retry and returns `409 joinIdReused` without changing the match or invalidating retries with the original target; a removed retained match still returns its `410` removal error first. A current match in `waiting`, `playing`, `awaitingDouble`, `awaitingAutomatic`, or `betweenGames` blocks a fresh join at any target with `409 activeGame`. `matchOver` or removal does not. Matchmaking chooses the oldest eligible waiting match at the requested target only (equal creation times broken by creation order), or creates a waiting match at that target with a randomly selected creator colour, a standard first game and a zero match score. The open seat is filled atomically and play starts immediately with White to move and stake 1. The target is persisted with the match for its lifetime and returned as `match.target` from waiting through completion, including every `nextGame` and colour swap. Different targets wait independently at the same time. No format, game ID, credential or invite is entered by the Player. Waiting exposes only the creator’s captured name.

Unmatched entries expire at their persisted 24-hour deadline and never match after it. Their creator receives `410 gameExpired` on lookup and on retry of the original join, and may join again at a fresh choice. `POST /v1/me/cancel-waiting` authenticates the Player and only the waiting match creator may cancel. Cancellation and matching resolve in one transaction: cancellation returns `{ "outcome": "cancelled" }` and the entry cannot match, or matching wins and returns `{ "outcome": "matched", "seat": <colour>, "game": <snapshot> }` with that match’s confirmed target. Receipts are keyed by Player and `cancelId` and survive restart. A matched receipt returns the latest snapshot of that match, including its current seats. Cancelled waiting gives `410 gameCancelled` on lookup. An operator reset removes the board and keeps membership as removal evidence (`410 gameRemoved`). `GET /v1/me/game` returns `200 { "game": null }` only when no retained match exists, never `404`.

### Actions, scoring and retries

Each action carries a client-generated UUID `actionId`, the displayed `game.id` as `gameId`, the displayed `game.revision` as `expectedRevision`, and a `kind`. `move` includes algebraic `from` and `to` and a `promotion` (`queen`, `rook`, `bishop` or `knight`) only when required. `answerAutomatic` carries `decisionId` and an `answer` of `continue` or `stop`. `acceptDraw` and `declineDraw` carry the displayed `pendingDraw.offerId`. `offerDouble`, `take`, `decline`, `offerDraw`, `resign`, `nextGame` and `leaveMatch` have no additional fields. Example:

```json
{
  "actionId": "8327a1aa-0f32-4ef3-bf91-d21bd80728a7",
  "gameId": "00000000-0000-4000-8000-000000000101",
  "expectedRevision": 1,
  "kind": "move",
  "from": "e2",
  "to": "e4"
}
```

- **Scoring:** A game ending and its result, award and updated match score commit together. The winner earns the applicable stake (old stake for decline or an automatic stop); a draw awards each Player half. A Player reaching or exceeding the match’s target — `target` whole points, or `target` × 2 half-point units — ends the match immediately: higher total wins, equal totals draw. Awards are never capped at the target, and there is no match-score restriction on doubling. `resign` is eligible for either seat in `playing`, on either turn, with or without an open draw offer; it ends only the game unless the award reaches or exceeds the match target.
- **Readiness:** Below the match’s target, the state becomes `betweenGames` with both readiness flags false and the final board still present and unplayable. `nextGame` is eligible once per Player for this completed game, with no undo. The second eligible submission atomically starts one fresh game under the same match ID, with a new game ID, opposite seats, same names, totals and target, and fresh position, cube, captures and automatic milestones. Both Players may submit from the same revision of the final board: the first readiness alone does not stale the other submission. If the game has already changed, an unaccepted request against its previous ID is stale.
- **Concession:** `leaveMatch` is eligible for either Player of a paired match still under way, including out of turn, during either kind of double, with a draw offer open and between games. It ends the match as `concession`, with the opponent as winner. The position, captures, score and any already-finished game result stay unchanged. Pending decisions are closed, not resolved: no award is recorded for an unfinished game and no private answer becomes visible. There is no action for going back, closing, disconnecting or losing a reply; none concedes, marks readiness, answers a double or cancels waiting.
- **Clock first:** A running Clock that has reached zero ends the game before the receipt or the action is looked at (Clocks, below).
- **Receipt-first:** Authenticate the Player and look up the receipt by Player and `actionId` before checking `gameId` or revision. A committed receipt stores the unchanged payload, match ID and accepted revision in the same transaction as the game or match update. The identical request returns its original `acceptedRevision` and that match’s latest seat-specific snapshot, without a new write. Top-level `seat` always matches `game.seat` in the reply, not the caller’s colour when the action was submitted. The same Player’s accepted ID with different content returns `409 actionIdReused`. If the retained match was removed, return its `410` instead.
- **New request:** A new action applies only to the Player’s current match and must name its current game. A missing match yields `422 actionNotAllowed`; a removed one yields its `410`. Match the committed revision, phase, turn and eligibility. Exceptions: `nextGame` can accept the revision before the opponent’s readiness; `acceptDraw` and `declineDraw` instead match the open `offerId`; a `move` can accept the revision just before a `declineDraw` (Draw offers, below); `leaveMatch` accepts any earlier revision of a game that ended on time, while the match goes on; `resign` matches only its `gameId`, because it means the same whatever move or draw action committed first, and gets `422 actionNotAllowed` in any state but `playing`; and `answerAutomatic` instead matches the live `decisionId` in that game. Another decision (including a resolved one) is stale, and a committed answer cannot be replaced.
- **Client recovery:** Record the original request before sending and retry it unchanged after transport failure or `5xx`. Those failures prove nothing about commit, removal or sign-out. A rejection does not permit rebasing the action on a newer position. Never regress a displayed revision within a match, and never let a late receipt for a prior match replace a newer confirmed current match. A new match can have a lower revision; use the confirmed join or a current lookup to establish which match is current.

Errors are `{ "error": "<code>" }`, without other Players’ state, secrets, names or storage detail.

| Status | Code | Meaning |
|---|---|---|
| `400` | `invalidRequest` | Malformed request or unsupported fields, including a missing or unsupported join target. |
| `401` | `invalidCredential` | Missing, invalid, signed-out or superseded Player token, or rejected Google exchange credential. |
| `409` | `staleRevision` | A new action names the wrong game, its revision is stale, an automatic answer names a non-live decision, a draw answer names an offer that has closed, or the game ended on time before the action arrived. Refresh, do not replay with new fields. |
| `409` | `actionIdReused` | This Player already used that action ID with different content. |
| `409` | `joinIdReused` | This Player already used that join ID with a different target. |
| `409` | `activeGame` | This Player has a current waiting or active match, including between games, at any target. |
| `409` | `nameTaken` | Another Player holds that normalised, case-folded name. |
| `410` | `gameRemoved` | An operator reset removed the retained match. No old board is returned. |
| `410` | `gameExpired` | Unmatched waiting expired at its 24-hour deadline. |
| `410` | `gameCancelled` | The waiting creator explicitly cancelled. |
| `422` | `actionNotAllowed` | Valid request shape but disallowed by the phase, seat, chess rules, or a missing confirmed name. |
| `422` | `invalidName` | The name fails the normalisation, character, content or grapheme-cluster rules. |
| `429` | `tryLater` | Reserved; no current route rate-limits. |
| `500` | `internalError` | The service could not confirm a reply. Keep unresolved requests for retry. |

## Automatic doubles (#125)

Every new online game has automatic doubles for both Opening and Endgame milestones, with no online setting. The schema owns the position thresholds (shared with Local game), interface, privacy and outcomes in online-game#C18 through online-game#C29; the service does not use chess.js's aggregate draw or repetition checks.

The wire names are the snapshot's `awaitingAutomatic` state, `pendingAutomatic` (decision identity, current and proposed stakes, and the requesting seat's own answer only, which is also its eligibility), `automaticOutcome` (the most recent resolution's decision identity, stakes, both choices and one of `bothContinued`, `whiteContinued`, `blackContinued`, `bothStopped`), the `answerAutomatic` action carrying `decisionId` and `answer` of `continue` or `stop`, and the `opponentStopped` and `bothStopped` result reasons. `server/contract/openapi.json` and its fixtures are authoritative.

Extend the completed-move transition: after legal move/promotion and capture processing, apply chess endings first; only a continuing game may spend a milestone and enter `awaitingAutomatic`. Persist the move, captures, milestone changes, pending decision and action receipt in one transaction. Both milestones start available. During the pending decision, keep the old stake, voluntary offer rights and post-move side to move until resolution commits a new stake or result and match score. The endgame milestone is checked first and retires any unused opening milestone. Spent or retired milestones never re-arm; at 64 skip the decision; at 32 the proposed stake is 64. Resolving keeps the position and does not transfer voluntary offer rights.

A pending decision has a stable identity specific to that game and occurrence and one immutable answer slot per seat. Either seat may answer first regardless of turn; the first answer and receipt commit together, and the second answer, resolved choices, new stake or result/award/match score and receipt commit together. Retry semantics remain receipt-first and exactly-once, including after resolution or later play. Before both answers commit, every seat-facing read, action reply, retry and error omits the opponent's choice and any revealing result; snapshots are built from authenticated seat-specific views before serialization, not by sending private state and hiding it. Once both commit, both choices and the outcome are public to the two seats. Pending decisions have no deadline; leaving, backgrounding, disconnecting or quitting never answers or forfeits them. Treat awaiting-automatic as an active match for join guards.

## Draw offers (#227)

The schema owns the draw-offer states, interface and outcomes in online-game#C46, online-game#C51, online-game#C52, online-game#C54 through online-game#C58, online-game#C72 and online-game#C73. The [contract](../server/contract/README.md#draw-offers) says which actions each seat may take with an offer open, how an offer closes, and what late and repeated requests get back. This section holds what the service keeps and why.

An open offer is not a state of its own: the game stays `playing`, and `pendingDraw` holds the offer beside it. A move by the offerer leaves the offer open. A move or double by the responder closes it as declined, in the same transaction. An automatic decision, any game result and `leaveMatch` close it without a declined message. There is no queued move, and every accepted action advances `revision`.

The stored game keeps four things about draws:

- `pendingDraw`, with a fresh `offerId` for each offer;
- whether the seat on move has offered this turn, reset by every completed move;
- `drawDeclined` for each seat. A new offer clears both, so at most one is true, and neither while an offer is open;
- `drawDeclinedAt`, the revision committed by the latest `declineDraw`. It is never sent.

`acceptDraw` and `declineDraw` are matched by `offerId` instead of `expectedRevision`, as `answerAutomatic` is by `decisionId`. An answer sent before the offerer moved still counts, and one to a closed offer gets `409 staleRevision` and cannot reach a later offer. The action receipt includes the `offerId`.

A `declineDraw` advances `revision` so that phones can order their snapshots, but it doesn’t change the position. A `move` is therefore also accepted when its `expectedRevision` is one behind and the current revision is `drawDeclinedAt`: only that decline happened in between. A decline made by moving or doubling did change the game, so it gives no such allowance.

## Clocks (#214)

The schema owns the Clock rules, interface and outcomes in online-game#C64 through online-game#C70. The [contract](../server/contract/README.md#clocks) says what each snapshot carries and what an action gets back when it arrives after zero. This section holds what the service keeps and why.

The stored game keeps each Seat's remaining time and when it was measured, updated with every accepted action. Which Clock runs isn't stored, because it follows from the game: the Seat on move, only while `playing`, and only once the position's move number has passed 1, which Black's first move does. So a double, an automatic decision and the end of a game stop both Clocks without a rule of their own, and a draw offer stops neither. `nextGame` starts with fresh Clocks.

There is no timer or background work. Each request takes the service's time once, and the one step that opens a Player's match checks the Clock, so every read, retry and action goes through it. If the running Clock has reached zero, the loss on time is committed in that same transaction, before anything else, with `revision` raised by one, the loser's Clock at zero and the award at the current stake. The rest of the request then sees a finished game. A committed loss stops the Clock, so it can't be committed again. Two things follow:

- A match nobody asks about stays in play in the database, and on the administration page, until one of its Players' phones next contacts the service.
- The service's time is the Mac's clock, so time keeps passing while the service is stopped or the Mac sleeps.

`createServer` takes the length of the Clock, for the test-only short-clock runner. `serve` has no option for it.

## Move history (#300)

The schema owns what a Player sees while looking back, in online-game#C77 through online-game#C84. The [contract](../server/contract/README.md#move-history) says what each snapshot carries and when the list is empty, kept and dropped. This section holds what the service keeps and why.

The stored game keeps its confirmed moves beside its position, as the Players see them. The one step that commits a move adds it, in the same transaction as the position, captures and action receipt, so a retry never adds it twice and a restart loses nothing. The one step that starts a game fresh empties the list, so moves of earlier games aren’t kept. The exception is the accepted-exchange receipt (Players, sign-in and names, above), whose original reply holds the game as it was at that sign-in.

The stored position stays the only source for the latest position, legal moves and endings: the service never replays the list. Looking back is on the phone only, so the service has no request for it.

## Chosen match targets (#202)

The schema owns player-facing target choice, waiting, scoring and match outcomes in online-game#C2–C4, online-game#C12–C15, online-game#C32, online-game#C41–C43, online-game#C48 and online-game#C60–C62. `POST /v1/me/joins` requires `target` of 15, 7, 3 or 1 whole points on every request; a missing or unsupported target is `400 invalidRequest` without allocating a Seat, creating a match or changing an existing receipt. The join receipt binds the original target: an exact retry with the same target replays the original outcome across restart, while the same `joinId` with a changed target returns `409 joinIdReused` without changing the match or invalidating the original retry.

Matchmaking considers only unexpired waiting matches at the requested target, oldest first, so different targets wait independently and Players never match across targets. The chosen target is persisted with the match for its lifetime and returned as `match.target` in every snapshot from waiting through `matchOver`, including after reopen, changing phones, service restart and every `nextGame` and colour swap. Scoring, readiness, decline and resignation use the match’s target: reaching or exceeding `target` × 2 half-point units ends the match, with the higher total winning and equal totals drawing. Awards are never capped at the target, and targets do not restrict doubling.

## Run it on the Mac

Node 24.15+ within major 24 and npm are required. Start with a fresh SQLite database file: the service initialises it at its own stored-data version and refuses any other ([Stored data](../server/README.md#stored-data)); no migration or legacy credential path is supported. The service listens only on the supplied address and serves HTTPS only. Do not expose it to the Internet. Keep the database, CA, private key and Player tokens and ID tokens out of this repository, issue comments, logs and chat.

```sh
cd server
npm ci
umask 077
mkdir -p "$HOME/cute-playtest"
PRIVATE="$HOME/cute-playtest"
# Use a new file when the stored-data version changes (Stored data in server/README.md).
MATCH_DB="$PRIVATE/match.sqlite"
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
node --import tsx src/cli.ts serve --db "$MATCH_DB" --host "$WIFI_IP" --port 8443 \
  --key "$PRIVATE/server.key" --cert "$PRIVATE/server.pem" --google-client-id "$GOOGLE_CLIENT_ID"
```

Trust `ca.pem` on the iOS test device using system CA trust and in the Android **debug-only** network security configuration. Never install the CA private key on a phone. Both builds use `https://<WIFI_IP>:8443`, validate the hostname/IP and certificate normally, and have the necessary local-network permission. See the service spec references in [the schema](schema/online-game.md) and platform conventions. Keep normal certificate validation enabled. No public listener, port forwarding or discovery is needed.

Players are created only by signing in with Google and choosing a name in the apps; there is no provisioning or invite script and the operator does not seed Players or seats. `serve` requires `--google-client-id`, the web OAuth client ID whose value Google puts in the ID tokens' `aud`. Restart with the same command and database; restart never resets. Reset is an explicit private operator action: `node --import tsx src/cli.ts reset --db "$MATCH_DB" --match "$MATCH_ID"`. Use the snapshot’s `game.match.id`, not the current game ID. Reset removes the match’s board and leaves `410 gameRemoved` evidence for its Players; it does not sign them out. Destroy private files and revoke/remove test CA trust after the playtest.

## Tests and evidence

Automated service tests drive the service through its HTTPS contract with isolated SQLite files and controlled Google signing keys and ID-token inputs; CI never calls a live Google login. They cover first and exact-retry sign-in, invalid tokens, newest-sign-in replacement, idempotent sign-out, name rules and collisions, waiting/active/completed match lookup, absence versus removal, concurrent sign-ins and joins, chosen-target matchmaking with independent waits and the 15/7/15/7 scenario, invalid and changed-target joins, matching/cancellation atomicity, game and match receipts, resignation from each seat on each turn and from an older view, one-point and target-three draws, declines and resignations, awards past the target, confirmed target across reopen, new phone, colour swap and restart, simultaneous readiness, colour swaps, private-answer concession, loss of scoring/readiness/concession replies, draw offers with play going on (acceptance before and after the offerer’s move and from the older view, declines by answer, move and double, refused doubles and second offers, automatic doubles, checkmate, resignation and concession with an offer open, late answers, a move racing a decline, lost replies, exact retries, restarts and isolation), Clocks under a controlled time (starting, switching, stopping and running on, every action from each Seat just before and at zero, losses on time at a raised stake and at the end of a match, retries, simultaneous requests, restarts and isolation), the move history (the same list for both Players after each kind of move, replayed to the snapshot’s position; what adds nothing to it; every game ending, match over and the next game; lost replies, exact retries, simultaneous requests, restarts, another phone and isolation), and restarts against the same database. The checked-in fixtures in `server/contract/fixtures/` are shared by both apps. Run the suite with `npm ci && npm test` in `server/`. Device and playtest evidence remains the platform tickets' responsibility; automated tests do not establish spoken VoiceOver/TalkBack output or two-phone TLS/playtest setup.
