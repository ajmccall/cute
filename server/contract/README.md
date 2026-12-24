# Online match wire contract (8.0.0)

[`openapi.json`](openapi.json) defines HTTPS JSON `/v1` routes for both phone clients. Use the Player bearer token from `POST /v1/sessions`. The [technical spec](../../docs/online-game-service.md) describes the state transitions and errors; the [online game schema](../../docs/schema/online-game.md) owns player-facing behaviour and copy. Version 8.0.0 adds `moveHistory`, the current game’s confirmed moves, to every snapshot (see [Move history](#move-history)). It requires coordinated service and app updates and a fresh, empty database ([Stored data](../README.md#stored-data)); existing online games need not be preserved and running playtest data remains the operator’s to reset.

## Snapshot and actions

- The envelope still uses `game`; `game.match.id` identifies the whole match, `game.id` identifies the displayed game, and `game.revision` increases within a match, including across game changes. Compare revisions within the same match only. Late receipts for a prior match must not replace a newer confirmed current match.
- `game.match` gives `target` (15, 7, 3 or 1 whole points, fixed when the match is created), `scoreHalfPoints` (integer half-point units), `ready` (both flags in `betweenGames`, otherwise `null`), and `result` (`targetReached` or `concession`, with winner colour or `null` for a draw). The target is confirmed in every snapshot from waiting through `matchOver`, including on retry, reopen, a new phone, restart and every `nextGame`. The existing `game.result` is just the game outcome and award. It can be `null` at `matchOver` if a Player conceded an unfinished game. `betweenGames` and `matchOver` replace `finished`.
- `game.seat`, `game.names`, score, readiness and winner colours refer to the seats in the reported game. The requesting Player’s score and readiness are keyed by `game.seat`. Colours swap; names and points follow each Player. Waiting exposes only the requesting Player’s captured name and never a prospective opponent.
- Send `gameId: game.id` alongside `actionId`, `expectedRevision` and `kind` on **every** action. `nextGame`, `leaveMatch` and `offerDraw` take no extra fields; `acceptDraw` and `declineDraw` carry `offerId`. Either Player can submit `nextGame` from that game’s same final revision; the first readiness alone does not invalidate the other’s. `leaveMatch` concedes the match, not the game, without adding points. An unresolved automatic answer never becomes public through concession. `answerAutomatic` still binds to its live decision rather than requiring the other seat’s revision.
- `resign` is accepted from either Player, on either Player’s turn, whenever `state` is `playing`, with or without an open draw offer. It belongs to its `gameId`, not to a revision: `expectedRevision` is still required, but it is not compared. A move, a draw offer or a draw answer that commits first does not make it out of date. In any other state of that game it changes nothing and gets `422 actionNotAllowed`: in `awaitingDouble` or `awaitingAutomatic` the double is still there to answer, and in `betweenGames` or `matchOver` the result that committed first stands, such as a checkmate or an agreed draw. Once the next game has started it gets `409 staleRevision`, like any action for a previous game.
- After a transport failure or `5xx`, retry the identical request. An accepted action returns its original `acceptedRevision` and the latest seat-specific snapshot of the receipt’s match, possibly a new game after a colour swap. Top-level `seat` agrees with `game.seat`. Join and matched-cancellation retries also return that original match’s latest snapshot, not a different match the Player later joined. An unaccepted action for a previous game gets `409 staleRevision`; an already accepted ID with changed content gets `409 actionIdReused`.

## Move history

Every snapshot has `moveHistory`, the current game’s confirmed moves, oldest first. Both Players get the same list. After 1 e4 d5 2 exd5:

```json
"moveHistory": [{ "from": "e2", "to": "e4" }, { "from": "d7", "to": "d5" }, { "from": "e4", "to": "d5" }]
```

- **Each move has the form of a move in `legalMoves`:** `from`, `to`, and `promotion` with the piece chosen, only when a pawn promotes. White made the first and the Seats alternate. Castling is the king’s move alone, such as `e1` to `g1`, and en passant is the capturing pawn’s move; the rook’s move and the captured pawn follow from the rules of chess.
- **Earlier positions aren’t sent.** Play the list from the standard opening, up to the move you want.
- **`fen` stays the only source for the latest position,** as `captures`, `legalMoves` and `result` are for theirs. Playing the whole list always gives the position in `fen`, but never decide anything from a position you rebuilt. If a test compares the two as text, note that `fen` names an en passant square only when a capture there is legal.
- **Within one `game.id` the list only grows,** so a position counted from the start of the game stays the same one when a move arrives.

| When | `moveHistory` |
|---|---|
| `waiting`, and the opening position | `[]` |
| A `move` is accepted, including one that triggers an automatic decision or ends the game | One more move, committed with its position |
| Any other action is accepted, except the second `nextGame`; a Clock runs out; or an action is refused | Unchanged |
| `betweenGames` and `matchOver`, however the game or match ended | Kept, also while one Player is ready |
| The second `nextGame` starts the next game | `[]`. Moves of earlier games are neither kept nor sent |

**Retries never add a move twice.** An exact retry of an accepted `move` returns the latest snapshot, as every retry does: the move is in its list once, followed by any moves since. If the next game has started, the list is that game’s.

**An exact sign-in retry** is the one exception: it returns the original reply, with `moveHistory` as it was then, which can be an earlier game’s. Look the game up before showing it.

**Looking back is on the phone only.** There is no request for it, and the service and the opponent never hear about it.

## Draw offers

Play goes on while a draw offer is open, so `state` stays `playing`. These snapshot fields carry everything about it:

- **`pendingDraw`** is the open offer, `{ offerId, offerer, responder }`, or `null`. Both Players see the same one, before and after the offerer moves. Compare `offerer` with `seat` to tell whose offer it is.
- **`offerDrawAvailable`** is `true` only when the requesting Player may submit `offerDraw` now: on move in `playing`, with no offer open from either Player, and none made yet this turn. It says nothing about whether an offer was declined.
- **`drawDeclined`** is `true` only for the Player whose own latest offer was declined, however it was declined. It stays `true` until that Player next moves or either Player makes a new offer, including through a double and a take. An automatic decision, the end of the game or `leaveMatch` also makes it `false`. A new offer makes it `false` for both Players, so it is never `true` while an offer is open, or for both Players at once. It can be `true` while a double waits for an answer; the schema says which message to show.

`legalMoves` is the same with or without an open offer: the seat on move has its moves and the other seat has none.

While an offer is open:

| Action | Offerer | Responder |
|---|---|---|
| `acceptDraw`, `declineDraw` | `422 actionNotAllowed` | Allowed on either Player’s turn |
| `move` | On its turn; the offer stays open | On its turn; declines the offer |
| `offerDouble` | `422 actionNotAllowed` | On its turn, if the cube allows it; declines the offer |
| `offerDraw` | `422 actionNotAllowed` | `422 actionNotAllowed` |
| `resign` | Allowed on either Player’s turn | Allowed on either Player’s turn |
| `leaveMatch` | Allowed | Allowed |

An offer closes in one of these ways, and each commits as one revision:

- **`acceptDraw`** ends the game on the current committed board, including any move the offerer has made since offering, with `result.reason: "agreedDraw"` and half the stake to each.
- **`declineDraw`** changes nothing on the board. The offerer cannot offer again until a later turn of theirs, but can double again.
- **The responder’s `move` or `offerDouble`** commits together with the decline.
- **A move by either Player that triggers an automatic decision** closes the offer. `drawDeclined` is `false` for both.
- **The game or match ending in any other way**, including a loss on time, closes the offer. That result stands, and `drawDeclined` is `false` for both.

An offer has no deadline and cannot be withdrawn. It survives restart.

**An answer names its offer, not a revision.** Send the displayed `pendingDraw.offerId` with `acceptDraw` or `declineDraw`. `expectedRevision` is still required, but it is not compared, so an answer sent before the offerer’s move arrived still counts. If that offer has closed, the answer changes nothing and gets `409 staleRevision`, even if a later offer is open. Refresh to see what happened; do not send the answer again for another offer.

**A decline alone never makes the offerer’s move out of date.** `declineDraw` raises `revision` by one but leaves `fen` and `legalMoves` as they were, so a piece or promotion the offerer is choosing is still good. A `move` whose `expectedRevision` is the one just before the decline is accepted if nothing else has changed. The same `move` gets `409 staleRevision` if the offer was accepted instead. Only `move` has this allowance: `leaveMatch` sent from before the decline gets `409 staleRevision` as usual, unless the game has since ended on time (see [Clocks](#clocks)). `resign` needs none, because it is never compared with a revision.

**Retries** are as for every action. Retrying an accepted `offerDraw` returns its original `acceptedRevision` with the latest snapshot; it never reopens an offer that has closed. An accepted `actionId` sent with a different `offerId` gets `409 actionIdReused`.

## Clocks

Each Seat has a Clock that starts every game at 10 minutes. The service keeps both, in every online game at every target, and it alone decides when one has run out. Every snapshot has `clocks`:

```json
"clocks": { "remainingMs": { "white": 587655, "black": 600000 }, "running": "black" }
```

- **`remainingMs`** is the time each Seat had left when the reply was made, in whole milliseconds, by the colours of the reported game. In `betweenGames` and `matchOver` these are the final times, with `0` for a Seat that ran out.
- **`running`** is the Seat whose Clock is running, or `null`. It is the Seat on move whenever `state` is `playing` and both Seats have made their first move in the game, with or without an open draw offer. It is `null` until then, and in every other state: `waiting`, `awaitingDouble`, `awaitingAutomatic`, `betweenGames` and `matchOver`.

Count the running Clock down from the reply’s arrival, and replace both times with each newer snapshot. A new reply at the same `revision` has newer times. When the count reaches zero, look the game up: the count started after the service measured it, so by then the service has normally reached zero too. If time is left, count down from the new value.

**A Player’s own first move, once the other Player has made theirs,** can only be Black’s. It is when `seat` is `black`, `state` is `playing`, and `fen` has Black to move (`b`) on move number `1`, its last field. White always moves first, so White has no such moment.

**Only a double and an automatic decision stop the Clocks during play.** `take`, or the second `answerAutomatic` when both continue, starts the Clock of the Seat on move from the time it had. `offerDraw` and `declineDraw` change neither Clock, nor does a refused action. Nothing adds time, and `nextGame` starts a game with both Clocks full.

**Loss on time.** When the running Clock reaches zero, that Seat loses the game at the current `stake`, as of that moment. The result is `reason: "outOfTime"` with the other Seat as `winner`, and the match goes on as after any other result. It raises `revision` by one. It is committed once, before the service replies to the next request about the match from either Player. Nothing happens in the background, so keep refreshing as usual. An open draw offer closes, and `drawDeclined` is `false` for both. Being offline, signed out or away does not stop a Clock, nor does stopping the service.

**What an action gets back.** The service’s time when the request arrives decides. Before zero, an action counts as usual, even if a phone already shows 0:00. At zero or later, from either Player, the loss on time is committed first and the action then finds a finished game:

| Action | Reply at zero or later |
|---|---|
| `move`, `offerDouble`, `offerDraw`, `acceptDraw`, `declineDraw` | `409 staleRevision`, not applied |
| `resign` | `422 actionNotAllowed`, not applied |
| `leaveMatch`, while the match goes on | `200`: concedes the match, after the loss on time. It counts from any earlier revision of that game |
| `leaveMatch`, if that loss ended the match | `409 staleRevision`: the match result stands |

These are the same errors as for any action that arrives after the game has ended, and repeating the request gets the same error. After either error, look the game up. If that game’s `result.reason` is `outOfTime`, show the finished board and not a rejected-action message.

**An exact retry of an action that was accepted before zero** still returns `200` with its original `acceptedRevision`. The action stands, and `game` is the latest snapshot, which can be the finished game. Retries never add or remove time or repeat the award.

**An exact sign-in retry** returns the original reply, including `clocks` as they were then. Look the game up before showing them.

## Lookup and sign-in

`GET /v1/me/game` returns `200 { "game": null }` only for confirmed absence and `410 gameRemoved`, `gameExpired` or `gameCancelled` for removal. An unnamed Player receives `422 actionNotAllowed` on game routes. Session and name replies return `game: null` on absence or removal, so use lookup for authoritative status. A current match blocks another join while waiting or active, including between games, at any target. Once it is over, either Player can join again independently without affecting the opponent’s final board. Operator reset is a private CLI action by match ID; it removes the board and does not sign the Players out.

`POST /v1/me/joins` requires a `target` of 15, 7, 3 or 1 whole points; a missing or unsupported value is `400 invalidRequest` and allocates no Seat. Matching considers only unexpired waiting matches at the requested target, oldest first, so different targets wait independently. The join receipt binds the original target: retrying the same `joinId` with the same target replays the original outcome across restart, while the same `joinId` with a changed target returns `409 joinIdReused` without changing the match or invalidating the original retry.

The nonce is the sign-in idempotency key. An exact retry of an accepted exchange returns the original reply and same `playerToken` without rotating; a different ID token using that nonce returns `401 invalidCredential`. The active Player credential row stores only the token digest; the accepted-exchange receipt separately retains the original reply for exact replay only and cannot authenticate. The newest sign-in owns the only active token; older tokens get `401 invalidCredential`. Sign-out neither cancels waiting nor changes a match.

## Fixtures

The fixtures are request/reply examples with no real credentials. `request.seat` is a test-only bearer selector (such as `ada`, `grace`, `white`, `black`, `seven` or `other`), not a wire field. `white` and `black` name the Players by their **first-game** seats; their later snapshot seats can differ. Session fixtures have test-only `google` claims and an ID-token placeholder. The test harness substitutes live game, decision and offer IDs in requests, and normalises live tokens, game IDs, match IDs, decision IDs and offer IDs in replies. A `204` sign-out has no body.

The progression sequence is `automatic-resolution`, `lookup-between-games`, `next-game-ready`, `next-game-started`, `previous-game-action`, `next-game-retry`, `leave-match`, and `lookup-match-over`. The target matchmaking sequence is `join-seven-waiting`, `join-changed-target`, `join-unsupported-target`, `join-missing-target`, `join-seven-retry`, and `join-seven-matched`; the one-point completion sequence is `join-one-waiting`, `join-one-matched`, and `resign-one-point-match-over`. The resignation sequences, each in a match of its own, are `resign-on-opponents-turn` then `resign-too-late`, and `move-accepted` then `resign-sent-before-move`. `npm test` in `server/` exercises these and the other fixtures through the real service with isolated SQLite files and controlled Google verification inputs.

In every fixture with a game, `moveHistory` leads from the standard opening to that fixture’s `fen`. These show each kind of move and when the list is empty, kept and dropped. The castling, en passant and promotion fixtures continue the match of the row above them, and moves without a fixture are made one second apart.

| What it shows | Fixtures, in order |
|---|---|
| Empty while waiting and at the opening position | `join-waiting`, `lookup-playing` |
| The middle of a game, after a capture (new match) | `move-history-middle`, after eight moves |
| Castling | `move-history-castling` |
| En passant | `move-history-en-passant`, after one more move |
| A promotion that captures | `move-history-promotion`, after three more moves |
| An exact retry of `move-accepted` | `lost-reply-retry` |
| A finished game, then the next game | `lookup-between-games`, `next-game-ready`, `next-game-started` |
| Match over | `clock-leave-after-loss` |

The Clock fixtures are these. Time stands still between requests except where a wait is given. Each row continues the match of the row above unless it says it starts a new one.

| What it shows | Fixtures, in order |
|---|---|
| No Clock running: White has moved, Black hasn’t (new match) | `move-accepted`, `clock-none-running` |
| White’s Clock running, then Black’s | `clock-white-running`, 12.345 s, `clock-black-running` |
| Both stopped by a double, then running on | 10 s, `clock-stopped-by-double`, 60 s, `clock-running-after-take` |
| Black loses on time at a stake of 2; a late move | 590 s, `clock-move-too-late`, `clock-lost-by-black` |
| An exact retry of `clock-black-running` after that loss | `clock-retry-after-loss` |
| Leave match sent from before that loss | `clock-leave-after-loss` |
| Running with a draw offer open (new match) | `move-accepted`, `clock-white-running`, 10 s, `clock-draw-offer-open` (offerer), 5 s, `clock-draw-offer-open-opponent-read` |
| White loses on time with that offer open; a late resignation | 585 s, `clock-resign-too-late`, `clock-lost-by-white` |
| Both stopped by an automatic decision, before and after one answer (new match) | `automatic-triggered`, `automatic-first-answer`, after ten moves one second apart |

The draw-offer fixtures are these. The first six rows are one sequence in one match; each later row starts a new match.

| What it shows | Fixtures, in order |
|---|---|
| Only the seat on move can offer | `draw-offer-wrong-seat` |
| Open before the offerer moves; the offerer cannot double | `draw-offered` (offerer), `draw-recipient-read` (responder), `draw-offerer-double-refused` |
| Open after the offerer moves | `draw-offer-moved` (offerer), `draw-recipient-read-after-move` (responder) |
| Declined by answer, sent from the view before that move | `draw-declined` (responder), `draw-declined-offerer-read` (offerer) |
| An answer after the offer closed | `draw-answer-too-late` |
| Declined before the offerer moves, then a move sent before that decline | `draw-offered-by-black`, `draw-declined-before-move`, `draw-move-sent-before-decline` |
| Accepted, from the view before the offerer’s move | `draw-offered`, `draw-offer-moved`, `draw-accepted` |
| Declined by a move | `draw-offered`, `draw-offer-moved`, `draw-declined-by-move`, `draw-declined-by-move-offerer-read` |
| Declined by a double | `draw-offered`, `draw-offer-moved`, `draw-declined-by-double`, `draw-declined-by-double-offerer-read` |
| Closed by resignation | `draw-offered`, `draw-offer-moved`, `draw-closed-by-resignation` |
| Closed by checkmate | `draw-closed-by-checkmate`, after 1 f3 e5, White’s offer and 2 g4 |
| Closed by an automatic decision | `draw-closed-by-automatic`, after ten moves and White’s offer |
| Closed by leaving the match | `draw-offered`, `draw-concession` |
