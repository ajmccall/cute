# Online game

Two people play one untimed chess game with a voluntary doubling cube, one seat per phone. Cute is already installed on both phones. For this playtest, the server runs on the operator’s Mac and both phones use the same Wi‑Fi. Home opens at launch and offers Pass-and-play or Online play. The saved local match remains separate.

## Data

### Game (multiple games can coexist on the server)

| Field | Type | Saved | Notes |
|---|---|---|---|
| Game ID and revision | unique ID and increasing revision | yes | The ID is never reused. A revision identifies committed state, not a local selection or pending request. |
| Seats | White and Black | yes | The first player is randomly assigned either colour; the other seat is initially open. A credential grants access to only its game and seat. |
| Waiting deadline | time | yes | An unmatched game expires 24 hours after creation. |
| Position and captures | chess position and each colour’s captures | yes | Includes turn, castling rights and en passant availability. Captures take the kind of the piece on the captured square. Starts at the standard opening, White to move, with no captures. |
| Cube | stake, next doubler, pending offer | yes | Starts at one point with neither player having sole offer rights. Stakes are 1, 2, 4, 8, 16, 32 or 64 points. |
| Result | winner or draw with reason and award | yes | Absent until the game finishes. Each player can view the final position and result until they choose to join another game or the operator resets the game. |
| Accepted requests | evidence sufficient to resolve a retry | yes | Committed with the corresponding claim or game change. A retry cannot apply the same change twice. |

### Phone (separate from the saved local match)

| Field | Type | Saved | Notes |
|---|---|---|---|
| Online seat or pending join | private record | yes | A pending join is saved securely before sending it. An accepted seat can be reopened on that installation. At most one online game or pending join is kept per phone. |
| Pending action | last submitted, unresolved action | yes | Enough to check or retry that same action after the app exits. At most one per phone. |
| Selection and unconfirmed promotion choice | square and piece choice | no | Not sent until the move is complete. A choice abandoned by closing Cute does not move a piece. |

Material is derived from the committed position. A phone does not decide the result of a move, a double, or the game. No match score is stored for online play.

## States

**Game.** States: waiting for an opponent, playing, awaiting double response, finished, removed. Initially one randomly assigned seat is occupied; the other is open. Multiple games coexist independently.

| From | Event | Guard | To | Effect |
|---|---|---|---|---|
| waiting for an opponent | Join | Oldest eligible unexpired waiting game | playing | Claim the open seat and start play together. White moves first without a Ready step. |
| waiting for an opponent | Cancel or 24-hour expiry | Still unmatched | removed | Stop offering the game for matching. Explain cancellation or expiry to its player. |
| playing | Complete move | Acting seat has the turn; move and any promotion are legal | playing or finished | Commit the position, any capture and any automatic ending together. If play continues, the other seat has the turn. |
| playing | Offer double | Acting seat has the turn and the right to offer; stake below 64 | awaiting double response | Commit the offer without confirmation; keep board, stake and turn. Clear selection; the offer cannot be withdrawn. |
| awaiting double response | Take | Acting seat is the responder | playing | Double the stake, clear the offer and give the responder the sole right to offer next. The offerer still has the turn in the unchanged position. |
| awaiting double response | Decline | Acting seat is the responder | finished | Clear the offer and record the offerer’s win at the old stake without making a move. |
| playing | Confirm resignation | Acting seat has the turn | finished | Record a loss for that seat at the current stake without making a move. Cancelling changes nothing. |
| waiting for an opponent, playing, awaiting double response, finished | Operator resets game | — | removed | Old seat access ends. Any new game uses a new game ID and credentials. |

Checkmate wins for the mover; stalemate draws. Insufficient mating material draws with kings alone, just one bishop or knight besides the kings, or only bishops besides the kings and all those bishops on squares of one colour. Do not end play for repetition or move count. The winner earns the stake; a draw awards half to each seat. Before the first take, either player can offer on their turn, including the opening turn or while in check. Only the non-offering seat can answer a pending double; no move, resignation or second offer is possible then.

**Connection.** States: disconnected, checking, current, action unconfirmed, unavailable. Initial on entry or foreground return: checking when there is a saved seat or a pending join. Connection state does not change game state.

| From | Event | Guard | To | Effect |
|---|---|---|---|---|
| disconnected, current, action unconfirmed | Enter, return or Retry | Saved seat or pending request | checking | Fetch current state or check the saved request. Preserve the last confirmed state while checking. |
| checking, current | Current state received | Seat is valid; any outstanding action is resolved | current | Display the latest confirmed board or waiting state. An older reply never replaces a newer view. |
| current | Submit game action | No other action unresolved; current view allows it | action unconfirmed | Send the action against the displayed revision. Do not show it as committed or allow another game action before resolving it. |
| action unconfirmed, checking | Action confirmed or rejected | Outcome is known | current or checking | Show the confirmed change, or explain a rejected action and refresh. Do not reapply a rejected action against a newer position. |
| checking, current, action unconfirmed | Connection cannot be confirmed | — | disconnected | Keep the saved seat and any unresolved request. Label any displayed board as potentially out of date, disable game actions and offer Retry. |
| checking, current, action unconfirmed | Server confirms the saved game was removed | — | unavailable | Explain that the game is no longer available. Allow joining a new game; the old seat does not transfer. A connection failure is not confirmation of removal. |

A join or cancellation with no conclusive reply stays pending. On Retry or reopen, resolve the same request without creating a duplicate game or falsely claiming cancellation. Matching and cancellation are atomic: if matching wins, show the started game; if cancellation wins, no opponent is joined to it. Do not treat temporary inability to read a saved record as absence or discard it. A permanently lost credential does not free the seat or give another installation access.

## Screens and surfaces

| Destination | Kind | Opens from | Returns to |
|---|---|---|---|
| Online play | entry | Home, Online play | Home |
| Waiting for opponent / Online board | destination | Join game, or open a saved seat | Online play using the platform’s back navigation, then Home |
| Promotion choice | dialog | Online board, legal promotion destination | Online board |
| Resign confirmation | dialog | Online board, eligible seat | Online board |

| Surface | Shown on | Shown while | Notes |
|---|---|---|---|
| Double response | Online board | awaiting double response | Both see the named responder, unchanged position, stake and consequences. Only the responder can Take or Decline. |
| Checking or retry status | Online play, Waiting for opponent or Online board | join, refresh or action unresolved; retry needed | Distinguish merely checking from unconfirmed or unavailable. A cached board is not presented as current after a failed refresh. |

Native back remains available through the online hierarchy to Home, including during a pending double or unresolved join/action. Navigation does not give up a seat, resolve a request or answer a double; the existing return and retry rules still apply.

## Component roles

| Element | Role | Meaning | Content and behaviour |
|---|---|---|---|
| Online play entry | navigation | Open the online playtest | One entry from Home, not from the local board. Offer Join game when there is no seat and Resume online game when there is one. Join game starts matchmaking directly. Resume a pending join without entering game details. |
| Cancel waiting | action | Leave matchmaking | Explicitly cancel a waiting game; leaving the screen or quitting does not cancel. Resolve any uncertain cancellation before reporting success. |
| Online board position | chessboard | Play the confirmed position | Keep the local seat’s colour at the bottom, even while waiting for the other seat or answering a double. Label squares by coordinate and occupant; show selection and legal destinations without relying on colour alone. Only an eligible seat can select and move. Promotion offers queen, rook, bishop or knight and can be cancelled before submission. |
| Online board status, stake and actions | game status, stake and game actions | Identify turn, check, waiting for a response or final result | Show the current stake and who can offer on their turn. Show the result, reason and award on the final, non-playable board. No online match score or New match. After the game finishes, allow joining another game. |
| Online board captures and material | captured pieces and material advantage | Show the same information as in pass-and-play without turning the board | Show each colour’s committed captures at its edge, grouped in pawn, knight, bishop, rook, queen order. A kind with one piece shows its icon alone; show ×N from two up. Show +N immediately after the leading colour’s captures, or nothing at equal material. Pawn 1, knight 3, bishop 3, rook 5, queen 9, kings not counted. Announce captures by colour, piece and count, and material by colour and amount without point units. |
| Online updates | foreground refresh | See the other phone’s actions | Fetch on entry and foreground return; check about every two seconds while waiting for an opponent or the live board is visible, including during a double. Show the submitting seat’s confirmed change as soon as the reply arrives. Do not poll in the background or send notifications. |

## Interface text

| Key | Text | Notes |
|---|---|---|
| entry / join / resume | Online play / Join game / Resume online game | Join game starts matchmaking; Resume opens the saved or pending game. |
| waiting / cancel | Waiting for an opponent / Cancel waiting | Show the assigned colour; cancelling is explicit. |
| checkingJoin / expired | Checking join… / Your waiting game expired. | A timeout does not mean a join failed. |
| checking / disconnected / retry | Checking game… / Couldn’t confirm the latest game state. / Retry | When disconnected, identify any visible board as the last confirmed position. |
| checkingAction / rejectedAction | Checking your action… / Action not applied. | Do not use the rejected wording if the outcome is unknown. |
| gameRemoved / seatUnreadable | This game is no longer available. / Couldn’t open your saved seat. | Removed offers a fresh Join game. Unreadable alone does not discard the record. |
| turn / check | {side} to move / {side} to move · Check | Side is White or Black. |
| square / selection / destination | {coordinate}, {occupant} / Selected / Legal destination | Occupant is empty or colour and piece name. |
| stake / right | Stake: {stake} / Either player can offer / Only {next doubler} can offer / Maximum stake reached | Include point units. |
| offer / response / waitingResponse | Offer double / {responder}, answer the double / Waiting for {responder} to answer the double | Waiting text is for the offerer; the offer is not a move. |
| take / decline | Take / Decline | Take: play for {doubled stake}. Decline: {offerer} wins {stake}. Include point units. |
| promotion / resign | Promote pawn / Resign as {side}? | Use standard choice or confirm and cancel actions. |
| win / draw | {winner} wins · {reason} / Draw · {reason} | Reasons: Checkmate, Resignation, Double declined, Stalemate, Insufficient material. |
| award | {winner} earns {stake}. / Each player earns {half stake}. | Include point units. Show ½ point and announce “half a point”. |
| captures / advantage | Captured by {side}: {pieces} / +{N} | Use “none” for no captures. Announce advantage as “{side} ahead by {N} in material”. |

## Deliberate platform differences

- The Android board-square exception to the 48 dp touch-target rule that applies to pass-and-play also applies to the same full-width 8×8 board here. It does not apply to other controls. See the local game’s documented exception and product owner decision on [#6](https://github.com/ajmccall/cute/issues/6).

## Non-goals

Remote internet hosting, play from different networks, public discovery, choosing an opponent, spectators, accounts, tappable invite links, installation handoff, background notifications, clock or disconnect forfeits, seat transfer, recovery after reinstall, switching phones, in-app hosting or reset, agreed draws, automatic doubles and their testing switch, match totals or target, rematches, and an offline move queue. No plain-chess player mode: preassigned seats are a test milestone only. Phone support only for this playtest.

## Links to other features

- [Home](home.md): owns launch and mode selection. Online play opens here from Home, and native back returns through this flow to Home.
- [Local game](local-game.md): the online board carries over its chess interactions, captures and material conventions, but not its board handoff, automatic doubles, agreed draw, saves, or match flow. Both games remain separate.

## Acceptance criteria

- **C1.** Both phones shall launch into Home, with Online play entered from Home rather than the local board. Pass-and-play shall retain its own match. Entering, joining, resuming or leaving Online play shall not replace or alter the saved local match. Turning a phone shall keep Online play in portrait and playable.
- **C2.** With the server on the operator’s Mac and phones on the same Wi‑Fi, Join game shall match the player to the oldest eligible waiting game, or create a waiting game if none exists. The first player is randomly assigned White or Black; the next takes the other seat. Both see the standard opening, one point and White to move, without a Ready step. No game ID, seat credential or invite is entered by the player.
- **C3.** Concurrent joins shall pair players without assigning a seat twice. An unmatched game shall expire 24 hours after creation and shall no longer be eligible for matching. Its player shall be told it expired and may join again. An unseated phone shall not read or change a game.
- **C4.** A join reply lost after commit shall be resolved by retry or reopening, including after server restart, without creating a duplicate game or losing the assigned seat. If the phone cannot securely save the pending join, it shall not submit it.
- **C5.** Each phone shall keep its own colour at the bottom and show whose turn it is and whether that side is in check. Only the seat with the turn shall be able to play a move. Show legal destinations, including for castling and en passant, and require a promotion choice before committing a promotion. Cancelling a promotion, an illegal move, or a wrong-seat move shall leave the position and turn unchanged. The server shall reject invalid game actions independently of the app controls.
- **C6.** In play, during a double, and on the final board, both phones shall show the committed captures beside the capturing colours with counts by kind and show material advantage beside the leading colour’s captures, or none at equal material. En passant, captures of promoted pieces and promotion without capture shall be reflected correctly. VoiceOver and TalkBack shall convey coordinate and occupant, selection and legal destination, turn or game status, captures by colour, kind and count, and material advantage by colour and amount apart from point units.
- **C7.** Each phone shall fetch current state on entry and foreground return, and check about every two seconds while the waiting or live board is visible. The acting phone shall show the confirmed revision on receipt; the other shall pick it up on refresh. Older replies shall not move either board backwards. Do not poll in the background or send notifications.
- **C8.** If connection or action outcome is uncertain, the phone shall not show an unconfirmed move, double or result as committed. It shall keep its seat, label any visible cached board as potentially out of date, pause further game actions and allow checking or retrying the same request across app exit. A lost reply to a committed action followed by retry shall apply it only once. Conflicting stale actions shall not apply to a newer position and shall lead to a refresh. Restarting the server shall preserve the last committed state and its retry outcomes.
- **C9.** The board shall show the stake and who can offer. Only the eligible seat on its own turn may offer without confirmation, including on the opening turn and while in check, but never at 64. Both phones shall show the same pending offer and its consequences without changing position, stake or turn. Only the responder shall be able to Take or Decline; neither seat shall be able to move, resign, offer again or withdraw the offer while it is pending.
- **C10.** Taking shall double the stake, keep the offerer’s turn and the position, and give only the taker the right to offer next on a turn of theirs below the cap. Declining shall leave the position unchanged and finish the game with the offerer winning the old stake. Both phones shall show the same outcome.
- **C11.** Both phones shall show the same final position, result, reason and award after checkmate, stalemate, insufficient material, confirmed resignation on the resigning seat’s turn, or decline. Cancelled resignation shall not change the game. The winner shall earn the stake and on a draw each shall earn half. The finished board shall not accept game actions or show a match score. Either player may independently join another game after viewing it.
- **C12.** Leaving, disconnecting or quitting shall not forfeit the game or cancel waiting. Reopening on the same installation shall fetch the latest committed state and correct actions, including a pending double or final result. A temporary connection or credential-read failure shall not discard the seat. When the server confirms a game was removed, Cute shall explain that it is no longer available and allow joining a fresh game.
- **C13.** The server shall support multiple simultaneous independent games. Joining or acting in one shall not change or disclose another; restarting the server shall preserve committed games and retry outcomes.
- **C14.** A waiting player shall be able to cancel explicitly. Cancellation and matching shall resolve atomically: either cancellation succeeds and no opponent joins, or matching succeeds and the player sees the started game. An uncertain cancellation shall be retried or checked without falsely reporting success.
- **C15.** Each installation shall keep at most one online game or pending join. A player may join another after the game finishes, without an operator reset. The previous final board remains available to the other player independently.
- **C16.** A player may not join another game while an active game remains unfinished. Existing resignation eligibility applies: only on that player's turn and never during a pending double.
- **C17.** Joining and resuming shall not require an account, game ID, seat credential or invite. The configured server connection and certificate remain necessary. Recovery after uninstalling or changing phones is not provided.
