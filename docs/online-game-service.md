# Online game service

Technical spec for [#75](https://github.com/ajmccall/cute/issues/75). The [online-game schema](schema/online-game.md) owns what players see and do. This document defines the service built under `server/`, how the operator runs it on the Mac, and the contract both native apps use independently.

## Stack and ownership

- One Node.js 24 LTS process (24.15 or newer in that major), TypeScript, npm lockfile, and [Fastify](https://fastify.dev/docs/latest/Reference/Validation-and-Serialization/) with explicit request and response schemas. Start with the bundled [`node:sqlite`](https://nodejs.org/docs/latest-v24.x/api/sqlite.html) driver (`DatabaseSync`); its release-candidate API avoids a separate native dependency for this playtest. Use prepared statements and short transactions. No separate database process, Docker requirement, cloud dependency, or background worker.
- The service is authoritative. Use [chess.js](https://jhlywa.github.io/chess.js/) for legal moves and check detection; implement the schema's specific endings and voluntary cube rules explicitly. Do not use the library's aggregate draw or game-over checks: Cute does not end play for repetition or move count. The native apps render the server's legal destinations and submit player intent, never a position, result, stake or claimed colour.
- Use one durable SQLite file at a configured path. Store the game snapshot and revision, seat and invite verifiers, accepted-action receipts, and enough removal evidence to confirm an operator reset. Apply any schema migration deliberately; reopening the file must not seed over a saved game. No public history or event-sourced model.

## Phone API: HTTPS and JSON v1

The base URL is configured for test installs. Calls use `application/json` for bodies and `Cache-Control: no-store` for responses. Requests and responses never put secrets in URLs. Authenticated reads and writes use `Authorization: Bearer <seat credential>`. The game ID identifies the game; only the credential identifies which seat is acting.

| Request | Body or input | Success |
|---|---|---|
| `POST /v1/game-joins` | `{ "invite": "…" }`. The bearer value is the candidate Black credential, generated and saved securely on that phone before sending. | `200` with `{ "seat": "black", "game": <snapshot> }`. The first claim starts play; a repeat of that accepted claim confirms Black and returns the current snapshot. No credential is returned. |
| `GET /v1/games/{id}` | No body. Bearer credential for the requested game. | `200` with `{ "seat": "white" or "black", "game": <snapshot> }`. |
| `POST /v1/games/{id}/actions` | Bearer credential for the requested game, plus the action body below. | `200` with `{ "seat": "white" or "black", "acceptedRevision": <integer>, "game": <snapshot> }`. `acceptedRevision` identifies the original commit; `game` is the latest confirmed snapshot at the time of the reply, which can be newer on retry. |

### Snapshot

All three routes use the same `game` shape. A revision is a nonnegative integer, starting at `0`. Every accepted new claim or action increments it once. Snapshot fields are read together from committed state.

| Field | JSON value |
|---|---|
| `id`, `revision` | Unique opaque game ID and revision integer. |
| `state` | `waiting`, `playing`, `awaitingDouble`, or `finished`. Removal is an error response, not a playable snapshot. |
| `fen`, `inCheck` | FEN string and boolean for whether the side to move is in check. Both are `null` while waiting. FEN carries the position and side to move. |
| `captures` | `{ "white": [], "black": [] }`, each array listing the piece kinds that seat has taken, in capture order: `pawn`, `knight`, `bishop`, `rook`, `queen`. |
| `stake`, `nextDoubler` | Current stake in whole points and `white`, `black` or `null` if neither has sole offer rights. At 64 there is no offer regardless of the stored right. |
| `pendingDouble` | `{ "offerer": <colour>, "responder": <colour> }` or `null`. The current `stake` is the old stake until Take commits. |
| `result` | `null`, or `{ "winner": <colour or null for a draw>, "reason": <reason>, "awardHalfPoints": { "white": <integer>, "black": <integer> } }`. Reasons are `checkmate`, `stalemate`, `insufficientMaterial`, `resignation`, and `doubleDeclined`. One half-point unit is ½ point; no match totals. |
| `legalMoves` | Array of `{ "from": "e2", "to": "e4" }` or `{ "from": "a7", "to": "a8", "promotion": "queen" }`. Only list moves for the requesting seat when it has the turn in `playing`; otherwise `[]`. Promotion options are separate moves. |

Colours on the wire are `white` and `black`. The apps derive material advantage from the position and format awards and status using the player-facing schema.

### Actions, retries and errors

Each action carries a client-generated UUID `actionId`, integer `expectedRevision` from the displayed snapshot, and a `kind`. For `move`, include algebraic `from` and `to` squares and `promotion` only when required (`queen`, `rook`, `bishop`, or `knight`). `offerDouble`, `take`, `decline`, and `resign` have no additional fields. Example:

```json
{
  "actionId": "8327a1aa-0f32-4ef3-bf91-d21bd80728a7",
  "expectedRevision": 0,
  "kind": "move",
  "from": "e2",
  "to": "e4"
}
```

- After authenticating an action, look up an accepted receipt by game, seat and action ID **before** testing `expectedRevision`. A receipt with the same validated payload returns its original accepted revision without writing again. The same ID with different content is rejected. A new action must match the current revision and the game's phase, turn and eligibility rules. Commit the change and receipt in one transaction, before replying. The phone persists and retries the original action, never rewrites it against a newer revision, and does not replace a newer snapshot with an older reply.
- An invite is 16 cryptographically random bytes, encoded as unpadded base64url; trim surrounding whitespace. Seat credentials use 32 random bytes, encoded the same way. Check length and canonical encoding before computing verifier digests; store the digests rather than raw secrets. In one transaction, check an existing accepted claim first; otherwise check unused expiry, claim the open Black seat, spend the invite and start play. The accepted invite/credential pair can confirm the claim after its unused deadline, but a different credential cannot. Rate-limit new failed claim attempts. Do not log authorization headers, invite bodies, or provisioning output.
- Use these stable error codes in `{ "error": "<code>" }`. Do not expose other games, secrets, or storage errors. A transport error or `5xx` is not proof an action failed to commit; leave it unresolved and retry the same request.

| Status | Code | Meaning |
|---|---|---|
| `400` | `invalidRequest` | Malformed request or unsupported fields. |
| `401` | `invalidCredential` | Missing/invalid seat credential, or it does not identify a seat for this game. Do not indicate whether an unknown game ID exists. |
| `403` | `inviteUnavailable` | Invalid, expired, replaced or spent invite without a matching accepted claim. No game or seat is disclosed. |
| `409` | `staleRevision` | A new action's expected revision does not match the current revision. Refresh; do not replay it with a new revision. |
| `409` | `actionIdReused` | This seat already used that action ID with different content. |
| `410` | `gameRemoved` | An operator reset removed this game and the request proves it was for the old seat or accepted join. No old board is returned. |
| `422` | `actionNotAllowed` | Valid request shape and revision, but disallowed by the game phase, seat or chess rules. |
| `429` | `tryLater` | New invite claim attempts are limited. A pending claim can be retried. |

A reset keeps the old game ID and credential verifiers as removal markers, including the accepted join binding if present. This lets a phone distinguish a confirmed reset from no connection or invalid credentials. It does not preserve access to the old board. Never reuse a game ID or credential after reset.

## Run it on the Mac

The repo supplies documented terminal entry points to start the HTTPS service with a configured database, listen address and certificate; provision both seats for the checkpoint or White for the invited game; issue or replace Black's unused invite; and explicitly reset a named game. Creation refuses to overwrite an existing playtest. Restarting uses the same file and never resets the game. Provisioning emits seat information privately for the operator to install through test configuration, not source, ordinary logs or an HTTP admin endpoint. The Black tester receives only the invite for the full playtest. Both native apps keep saved credentials and pending requests separate from pass-and-play.

Use a Mac Wi‑Fi address reachable by both phones and an HTTPS certificate whose subject alternative name matches that address. Trust a dedicated playtest CA on the two test devices: iOS uses [system trust for the test CA](https://support.apple.com/en-us/102390) and the [Local Network usage description and permission](https://developer.apple.com/documentation/technotes/tn3179-understanding-local-network-privacy); Android uses a [debug-only trust configuration](https://developer.android.com/privacy-and-security/security-config) for that CA and follows the [LAN permission rules](https://developer.android.com/privacy-and-security/local-network-permission) for the build's target SDK. Keep normal certificate and host verification enabled. Keep private keys and the database out of version control. No public listener setup, port forwarding or discovery is needed.

## Checkpoints and evidence

1. **Connection first.** Start the real service on the Mac, provision preassigned seats, and make an authenticated `GET` from each actual test build over the test Wi‑Fi. Record the two successes without credentials; verify that a missing credential fails and normal certificate validation is active. The product owner allows board UI work to proceed after the corresponding simulator and emulator checks; the physical-phone checks remain outstanding and must pass before the feature is ready for review.
2. **Shared board.** On the two phones, alternate legal opening moves against the real service. Test wrong-seat and illegal moves, stale revisions, a reply dropped after commit, app reopen and server restart. The first integrated checkpoint is not passed by a stub.
3. **Invited game.** Test waiting, expiry or replacement, concurrent claims, a lost join reply after commit, Take, Decline, a chess ending and a pending double restored on reopen. Run an explicit reset and show that Black can use a new invite without reinstalling. Verify captures, legal moves and the final result against the schema on each platform.

Automate the wire contract and failure cases with isolated on-disk databases and a controllable test clock at the HTTP boundary. Exercise real commit and restart with the same test database; use test-only hooks or a harness to drop a reply after commit, not a switch in the shipped UI or service. Exercise the native board and controls with the existing platform test patterns, and verify actual-device TLS, perceived update delay and spoken accessibility at acceptance.

## Matchmaking extension for #93

This section supersedes invite-only matchmaking above for the updated apps. The OpenAPI contract in `server/contract/openapi.json` is authoritative for all request and response shapes; the existing invite and action routes remain available for installed legacy clients. Existing game IDs, seat verifiers, states, action receipts, accepted invite claims and reset markers are retained. Database version 1 is migrated in one transaction to version 2 without rewriting or deleting those records. Back up the SQLite database (including any live WAL, or use SQLite's backup facility) before upgrading. A version 2 database must not be opened by the older service, which rejects unsupported versions; restore the backup rather than downgrade it.

Each installation generates and securely persists one independent 32-random-byte unpadded base64url **installation secret**. This is not an account, is not a seat credential, and is never sent in a URL or logged. Each join also generates a fresh independent 32-byte seat credential and UUID join ID. Before sending, securely save the exact installation secret, join ID and seat credential as the pending join. Never send if saving fails. Retry the identical request after a transport error, 5xx, app exit or restart. The service stores only secret verifiers, never the plaintext, and atomically commits the seat and join receipt. A successful reply contains the seat and current game, not a secret; subsequent game operations use the saved seat credential. A repeat returns the current state of the original game, even if later matched, and never creates a second game. Reusing a join ID with another credential returns `409 actionIdReused`. A new join requires a new ID and credential.

`POST /v1/matchmaking/joins` authenticates with the installation secret and `{ "joinId": "<uuid>", "credential": "<seat secret>" }`. The service serializes joins, expires unmatched games at their persisted 24-hour deadline and assigns the oldest eligible waiter, breaking equal creation times by creation order. Otherwise it creates an independent game with randomly selected creator colour, the standard opening, stake one and revision zero. Matching increments revision once. A registered installation with a waiting, playing or awaiting-double game gets `409 activeGame`; a finished or removed one can join again without affecting the opponent's old seat. `409 credentialReused` prevents reusing any old seat credential. Installation identity cannot survive reinstall or secret loss, as specified; the service cannot identify a client that discards or deliberately replaces its secret.

For an upgraded installation with a legacy saved seat, generate and save the installation secret, then call `POST /v1/games/{id}/associate` with the existing seat credential as bearer and `{ "installation": "<installation secret>" }`. Resolve that association **before attempting any new join**: a `200` confirms the binding; an authenticated `410 gameRemoved`, `gameExpired`, or `gameCancelled` conclusively confirms the saved game is removed, so no binding is needed. Explain that the game is unavailable (or expired, as appropriate), then allow a fresh join with a new join ID and seat credential using the saved installation secret. Do not transfer or reuse the old seat. A transport failure or `5xx` is uncertain: retain the saved seat and retry the same association. A `401`, `409`, or other error is not confirmation of removal and must not be treated as permission to discard the seat. A successful association binds the existing game to that installation without replacing the seat or altering the board. `409 seatAssociated` means a different installation already holds the binding; `409 activeGame` means this installation already has a different unfinished game. This step is necessary because legacy games have no installation identity: the server cannot infer the association from an unrelated new secret. It does not grant access to another seat. Legacy apps and endpoints remain functional; they do not enforce the new installation policy until upgraded and associated.

`POST /v1/games/{id}/cancel-waiting` authenticates as the waiting creator with `{ "cancelId": "<uuid>" }`. Persist the ID before sending and retry the same ID after an uncertain outcome. In the same transaction as matching, cancellation either returns `{ "outcome": "cancelled" }` and permanently removes the waiter, or `{ "outcome": "matched", "seat": "white|black", "game": <current snapshot> }` if matching won. Matching is never reported cancelled. The receipt survives restart. Another seat cannot cancel the waiting creator's game. An unmatched deadline is evaluated transactionally on requests (no background worker); expired games never match, and the original authenticated player receives `410 gameExpired`. A cancelled seat gets `410 gameCancelled` on ordinary reads; an operator reset returns `410 gameRemoved`. A saved accepted join retry gets the appropriate removal error, not a fresh game. Cancellation retries that committed as cancelled still return cancelled. Unknown credentials always get `401 invalidCredential`; errors do not disclose another game's existence. `400 invalidRequest` denotes malformed input and `422 actionNotAllowed` a valid but ineligible cancellation. A transport failure or 5xx proves nothing: preserve the pending request and retry.

Legacy invite-based waiting games have no matchmaking creation time or deadline and are not candidates for automatic matchmaking. Their White creator can use the same cancellation request: it atomically removes the waiting game and invalidates its outstanding invite, or returns `matched` if an invite claim committed first. The original White seat can retry either outcome after restart; the invite claimant cannot cancel it. Cancellation does not infer a legacy game's age or add it to the matchmaking queue.

New matchmaking waiting snapshots already contain the standard-opening FEN and check state but no legal moves until both seats are occupied. Legacy waiting snapshots can still have null FEN and check state. Existing action and seat GET rules, TLS setup, final boards, action retries and errors above remain unchanged except for the additional removal reasons. These APIs protect credentials and isolate games, but do not prevent a deliberately modified client from discarding its installation secret and acting as a new installation; no account or device-attestation mechanism is in scope.
