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
| `POST /v1/game-joins` | `{ "invite": "…" }`. The bearer value is the candidate Black credential, generated and saved securely on that phone before sending. | `200` with `{ "seat": "black", "game": <snapshot> }`. Only a previously accepted claim confirms Black and returns the current snapshot; new claims are rejected. No credential is returned. |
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
- Accepted invite claims retain their 16-byte unpadded base64url invite and 32-byte credential verification and retry semantics. New claims are rejected and rate limited. Do not log authorization headers, invite bodies, or provisioning output.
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

The repo supplies documented terminal entry points to start the HTTPS service with a configured database, listen address and certificate; provision both seats for the checkpoint; and explicitly reset a named game. Creation refuses to overwrite an existing playtest. Restarting uses the same file and never resets the game. Provisioning emits seat information privately for the operator to install through test configuration, not source, ordinary logs or an HTTP admin endpoint. Invite-only provisioning and issuance are no longer supported. Both native apps keep saved credentials and pending requests separate from pass-and-play.

Use a Mac Wi‑Fi address reachable by both phones and an HTTPS certificate whose subject alternative name matches that address. Trust a dedicated playtest CA on the two test devices: iOS uses [system trust for the test CA](https://support.apple.com/en-us/102390) and the [Local Network usage description and permission](https://developer.apple.com/documentation/technotes/tn3179-understanding-local-network-privacy); Android uses a [debug-only trust configuration](https://developer.android.com/privacy-and-security/security-config) for that CA and follows the [LAN permission rules](https://developer.android.com/privacy-and-security/local-network-permission) for the build's target SDK. Keep normal certificate and host verification enabled. Keep private keys and the database out of version control. No public listener setup, port forwarding or discovery is needed.

## Checkpoints and evidence

1. **Connection first.** Start the real service on the Mac, provision preassigned seats, and make an authenticated `GET` from each actual test build over the test Wi‑Fi. Record the two successes without credentials; verify that a missing credential fails and normal certificate validation is active. The product owner allows board UI work to proceed after the corresponding simulator and emulator checks; the physical-phone checks remain outstanding and must pass before the feature is ready for review.
2. **Shared board.** On the two phones, alternate legal opening moves against the real service. Test wrong-seat and illegal moves, stale revisions, a reply dropped after commit, app reopen and server restart. The first integrated checkpoint is not passed by a stub.
3. **Matchmaking game.** Test waiting, expiry, concurrent joins, a lost join reply after commit, Take, Decline, a chess ending and a pending double restored on reopen. Verify captures, legal moves and the final result against the schema on each platform.

Automate the wire contract and failure cases with isolated on-disk databases and a controllable test clock at the HTTP boundary. Exercise real commit and restart with the same test database; use test-only hooks or a harness to drop a reply after commit, not a switch in the shipped UI or service. Exercise the native board and controls with the existing platform test patterns, and verify actual-device TLS, perceived update delay and spoken accessibility at acceptance.

## Matchmaking extension for #93

This section supersedes invite-only matchmaking above. The OpenAPI contract in `server/contract/openapi.json` is authoritative. New invite claims are disabled; already accepted claims remain retryable. Version 1 and 2 databases upgrade to version 3: unmatched legacy invite-only waiting games are removed, with seat verifiers retained for authenticated `410 gameRemoved`. Matchmaking records and receipts, active games, credentials, action receipts and accepted claims are preserved. Back up SQLite safely, including any live WAL, before upgrading. Older services reject version 3; restore the backup rather than downgrade.

Each installation generates and securely persists one independent 32-random-byte unpadded base64url **installation secret**. This is not an account, is not a seat credential, and is never sent in a URL or logged. Each join also generates a fresh independent 32-byte seat credential and UUID join ID. Before sending, securely save the exact installation secret, join ID and seat credential as the pending join. Never send if saving fails. Retry the identical request after a transport error, 5xx, app exit or restart. The service stores only secret verifiers, never the plaintext, and atomically commits the seat and join receipt. A successful reply contains the seat and current game, not a secret; subsequent game operations use the saved seat credential. A repeat returns the current state of the original game, even if later matched, and never creates a second game. Reusing a join ID with another credential returns `409 actionIdReused`. A new join requires a new ID and credential.

`POST /v1/matchmaking/joins` authenticates with the installation secret and `{ "joinId": "<uuid>", "credential": "<seat secret>" }`. The service serializes joins, expires unmatched games at their persisted 24-hour deadline and assigns the oldest eligible waiter, breaking equal creation times by creation order. Otherwise it creates an independent game with randomly selected creator colour, the standard opening, stake one and revision zero. Matching increments revision once. A registered installation with a waiting, playing or awaiting-double game gets `409 activeGame`; a finished or removed one can join again without affecting the opponent's old seat. `409 credentialReused` prevents reusing any old seat credential. Installation identity cannot survive reinstall or secret loss, as specified; the service cannot identify a client that discards or deliberately replaces its secret.

For an upgraded installation with a legacy saved seat, generate and save the installation secret, then call `POST /v1/games/{id}/associate` with the existing seat credential as bearer and `{ "installation": "<installation secret>" }`. Resolve that association **before attempting any new join**: a `200` confirms the binding; an authenticated `410 gameRemoved`, `gameExpired`, or `gameCancelled` conclusively confirms the saved game is removed, so no binding is needed. Explain that the game is unavailable (or expired, as appropriate), then allow a fresh join with a new join ID and seat credential using the saved installation secret. Do not transfer or reuse the old seat. A transport failure or `5xx` is uncertain: retain the saved seat and retry the same association. A `401`, `409`, or other error is not confirmation of removal and must not be treated as permission to discard the seat. A successful association binds the existing game to that installation without replacing the seat or altering the board. `409 seatAssociated` means a different installation already holds the binding; `409 activeGame` means this installation already has a different unfinished game. This step is necessary because legacy games have no installation identity: the server cannot infer the association from an unrelated new secret. It does not grant access to another seat. Legacy invite-only joining is no longer supported.

`POST /v1/games/{id}/cancel-waiting` authenticates as the waiting creator with `{ "cancelId": "<uuid>" }`. Persist the ID before sending and retry the same ID after an uncertain outcome. In the same transaction as matching, cancellation either returns `{ "outcome": "cancelled" }` and permanently removes the waiter, or `{ "outcome": "matched", "seat": "white|black", "game": <current snapshot> }` if matching won. Matching is never reported cancelled. The receipt survives restart. Another seat cannot cancel the waiting creator's game. An unmatched deadline is evaluated transactionally on requests (no background worker); expired games never match, and the original authenticated player receives `410 gameExpired`. A cancelled seat gets `410 gameCancelled` on ordinary reads; an operator reset returns `410 gameRemoved`. A saved accepted join retry gets the appropriate removal error, not a fresh game. Cancellation retries that committed as cancelled still return cancelled. Unknown credentials always get `401 invalidCredential`; errors do not disclose another game's existence. `400 invalidRequest` denotes malformed input and `422 actionNotAllowed` a valid but ineligible cancellation. A transport failure or 5xx proves nothing: preserve the pending request and retry.

Legacy invite-only waiting games are removed during upgrade; their seat receives authenticated `gameRemoved` on association and may join afresh after that definitive response.

New matchmaking waiting snapshots already contain the standard-opening FEN and check state but no legal moves until both seats are occupied. Existing action and seat GET rules, TLS setup, final boards, action retries and errors above remain unchanged except for the additional removal reasons. These APIs protect credentials and isolate games, but do not prevent a deliberately modified client from discarding its installation secret and acting as a new installation; no account or device-attestation mechanism is in scope.

## Online automatic doubles (#125)

[Feature #125](https://github.com/ajmccall/cute/issues/125) extends the service and shared contract. The online-game schema owns the milestone references, player choices, interface text, privacy and outcomes in online-game#C18 through online-game#C29. The existing local-game schema remains the sole owner of the opening/endgame position tests. No native app calculates whether a milestone has been reached or determines a decision's outcome.

### Authoritative decisions and persistence

Extend the existing completed-move transition: after legal move/promotion and capture processing, apply the schema's chess endings first; only a continuing game may spend a milestone and enter an awaiting-automatic-answers phase. Persist the move, captures, milestone changes, pending decision and action receipt in one transaction. Both milestones start available; there is no online setting. During the pending decision, keep the old stake, voluntary offer rights and post-move side to move until the schema calls for a stake change or final award.

A pending decision has a stable identity specific to that game and occurrence, and a single immutable answer slot for each seat. Either seat may answer first regardless of turn. Persist the first answer and receipt together; persist the second answer, resolved choices, new stake or result/award and receipt together. Keep the most recent resolution in the durable game view so both clients can show it after a missed reply or reopen, without introducing a history screen or acknowledgement action. Continue to preserve committed state and accepted receipts across ordinary restarts within this feature's version.

### Shared contract and private views

The service ticket must extend the OpenAPI contract, fixtures and contract-derived response serializers before native integration. It owns the exact wire field and action names. Required concepts are the additional phase, decision identity, current/proposed stakes, the requesting seat's answer/answer eligibility, both resolved choices and outcome, and automatic-stop result reasons. These replace the voluntary-only assumptions in the earlier snapshot/action tables; until implemented, the current contract does not expose them.

The wire names are the snapshot's `awaitingAutomatic` state, `pendingAutomatic` (decision identity, current and proposed stakes, and the requesting seat's own answer only, which is also its eligibility), `automaticOutcome` (the most recent resolution's decision identity, stakes, both choices and one of `bothContinued`, `whiteContinued`, `blackContinued`, `bothStopped`), the `answerAutomatic` action carrying `decisionId` and `answer` of `continue` or `stop`, and the `opponentStopped` and `bothStopped` result reasons. `server/contract/openapi.json` and its fixtures are authoritative.

An automatic-answer intent binds an authenticated seat, its action ID and Continue/Stop choice to one particular decision. Acceptance of the other seat's answer must not invalidate an otherwise eligible answer: two submissions from the same displayed pending decision both count without asking either player to refresh/rechoose. Scope that concurrency allowance to the same live decision; retain strict stale-state protection for ordinary game actions. An old decision ID must never answer a later decision. Reusing an action ID with different content, replacing an answer, or answering another seat's slot is rejected. Accepted retries retain the existing receipt-first, exactly-once effect semantics, including after the decision has resolved or play has advanced.

Before both slots are filled, every seat-facing read and response, including accepted/retried actions and error responses, must omit the other seat's choice and any result that would reveal it. A Stop in the first slot does not finish the game early. Render snapshots from authenticated seat-specific views before contract serialization, not by sending the private stored state and hiding it in the UI. Once both answers commit, both choices and the outcome become public to the two seats. Do not add answer payloads to ordinary request logs. The service is trusted to hold the private answers; cryptographic player-to-player commit/reveal is not required.

While a decision is pending, only eligible automatic answers and reads/retries are game operations; existing navigation and connection handling do not answer it. Treat awaiting-automatic-answers as an active unfinished game for installation/join guards. No timeout, disconnect forfeit, automatic answer, voluntary offer, move or resignation is introduced in this phase. Keep decisions and receipts isolated between concurrent games.

### Compatibility and playtest acceptance

A database written before this feature lacks the milestones, pending decision and resolution in each stored game, so the operator starts the feature's playtest with a fresh database file or an explicit `reset`; see `server/README.md`. The product owner explicitly requires no preservation or migration of pre-feature online games, old database formats or old client versions. This supersedes any earlier preservation requirement for this feature's transition; it does not weaken ordinary within-version restart durability. A coordinated server/iOS/Android update may require a fresh database and game. Document that setup rather than adding legacy conversion, mixed-client negotiation or automatic destructive resets. A running playtest and its data remain the operator's responsibility; implementation sessions use isolated local instances only.

The approved device seam is an iOS simulator and Android emulator, including both against one feature-built real service. Physical-phone testing is not an acceptance gate for #125. Retain real HTTPS verification and the existing HTTP-boundary tests with per-scenario durable databases; extend the cube, contract, concurrency, ending and lost-reply/restart coverage. The project's interaction scenarios specify the per-app and cross-app cases. Spoken VoiceOver/TalkBack remains a human check or explicit skip, not an inferred pass from automated semantics assertions.
