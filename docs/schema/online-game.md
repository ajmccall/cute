# Online game

Two people sign in with Google and play one untimed chess game from separate phones, with one Seat per Player and voluntary and automatic doubles. Automatic doubles are part of every online game: both players privately decide whether to continue at twice the stake. Cute is already installed on both phones. For this playtest, the server runs on the operator’s Mac and both phones use the same Wi‑Fi. Home opens at launch and offers Pass-and-play or Online play. The saved local match remains separate.

## Data

### Player

| Field | Type | Saved | Notes |
|---|---|---|---|
| Online identity | Player | yes | Signing in with the same Google account finds the same Player after reinstalling or changing phones. A Player can have at most one current game or pending join. |
| Chosen name | text? | yes | Absent until the Player confirms a unique name. The Player can change it from Online play; seats already taken keep their captured names. |

### Game (multiple games can coexist on the server)

| Field | Type | Saved | Notes |
|---|---|---|---|
| Game ID and revision | unique ID and increasing revision | yes | The ID is never reused. A revision identifies committed state, not a local selection or pending request. |
| Seats | White and Black | yes | The first Player is randomly assigned either colour; the other Seat is initially open. Each occupied Seat records its Player and the name they had when they took it. Only the signed-in Player who holds a Seat has access to that Seat and its game. |
| Waiting deadline | time | yes | An unmatched game expires 24 hours after creation. |
| Position and captures | chess position and each colour’s captures | yes | Includes turn, castling rights and en passant availability. Captures take the kind of the piece on the captured square. Starts at the standard opening, White to move, with no captures. |
| Cube | stake, next doubler, pending offer | yes | Starts at one point with neither player having sole offer rights. Stakes are 1, 2, 4, 8, 16, 32 or 64 points, shared by voluntary and automatic doubles. |
| Automatic milestones | availability for opening and endgame | yes | Both available in a fresh game. Used or retired milestones never become available again in that game. Automatic doubles are always enabled online, independently of either phone's local testing switch. |
| Automatic decision | decision? | yes | Absent before the first decision. Each seat can commit Continue or Stop once per decision. Before both answer, each sees only its own answer; after both answer, both choices and the outcome are visible. Keep the most recent resolution available on return without a history screen. |
| Result | winner or draw with reason and award | yes | Absent until the game finishes, including while only one automatic answer is committed. Each player can view the final position and result until they choose to join another game or the operator resets the game. |
| Accepted requests | evidence sufficient to resolve a retry | yes | Committed with the corresponding claim or game change. A retry cannot apply the same change twice. |

### Phone (separate from the saved local match)

| Field | Type | Saved | Notes |
|---|---|---|---|
| Online sign-in | private record? | yes | Saved securely so reopening need not prompt for Google sign-in again. A newer sign-in replaces the old one for that Player. |
| Pending join or cancellation | private Player-scoped record? | yes | Save a pending join securely before sending it. Keep unresolved requests for retry; never show or replay them under a different Player. |
| Pending action | last submitted, unresolved action? | yes | Enough to check or retry the same action after the app exits. At most one per phone, and usable only under the Player who submitted it. |
| Selection and unconfirmed promotion choice | square and piece choice | no | Not sent until the move is complete. A choice abandoned by closing Cute does not move a piece. |

Material is derived from the committed position. A phone does not decide the result of a move, a double, or the game. No match score is stored for online play.

## States

**Sign-in.** States: signed out, checking sign-in, signing in, choosing name, signed in. On Online play entry, check a saved sign-in before offering Join or Resume; if there is no saved sign-in, start signed out.

| From | Event | Guard | To | Effect |
|---|---|---|---|---|
| signed out | Sign in with Google | — | signing in | Open Google's sign-in flow. Do not offer game access while sign-in is unresolved. |
| signing in | Cancel Google sign-in | — | signed out | Return to Online play without joining or changing any game. |
| checking sign-in, signing in | Sign-in confirmed | Player has no chosen name | choosing name | Open the name screen. On Player creation only, prefill a valid suggestion from Google's given name, then full name, otherwise leave the field blank. Never truncate a suggestion or save it without confirmation. |
| checking sign-in, signing in | Sign-in confirmed | Player has a chosen name | signed in | Show Online play with the confirmed game status. Offer Resume for a waiting, live, paused or finished game, and keep an unresolved join available to check. Offer Join only when no game or unresolved join remains, or the confirmed game is finished or gone. |
| choosing name | Save name | Service accepts the name | signed in | Save the chosen name and return to Online play. Until confirmation, do not offer Join or Resume. |
| choosing name, signed in | Save name | Service cannot confirm it or rejects it | same | Keep the entered text and show the applicable error. Do not show the name as saved. |
| choosing name | Native back | — | signed out | Return to the signed-out Online play entry without choosing a name or joining a game. |
| signed in | Change name | — | signed in | Open the same name screen, prefilled with the current chosen name. Save only on confirmation; native back leaves the current name unchanged. |
| choosing name, signed in | Sign out | — | signed out | Clear the phone's saved sign-in even when offline. Hide Player and game data; do not give up a Seat or cancel waiting. |
| checking sign-in, choosing name, signed in | Service confirms the saved sign-in is invalid | — | signed out | Clear the saved sign-in and hide Player and game data. Return to Online play with the signed-out message. An outstanding reply from the old sign-in must not restore its view. Inability to reach the service is not confirmation. |
| checking sign-in, signing in | Service cannot be reached | — | same | Explain the outage and offer Retry without reporting sign-in as complete or discarding a saved sign-in. |

**Game.** States: waiting for an opponent, playing, awaiting double response (voluntary), awaiting automatic answers, finished, removed. Initially one randomly assigned seat is occupied; the other is open. Multiple games coexist independently.

| From | Event | Guard | To | Effect |
|---|---|---|---|---|
| waiting for an opponent | Join | Signed-in Player with a confirmed name; oldest eligible unexpired waiting game | playing | Claim the open Seat with the joining Player's name and start play together. White moves first without a Ready step. |
| waiting for an opponent | Cancel or 24-hour expiry | Still unmatched | removed | Stop offering the game for matching. Explain cancellation or expiry to its player. |
| playing | Complete move | Acting seat has the turn; move and any promotion are legal | playing, awaiting automatic answers or finished | Commit the position and any capture together with either a chess ending and its award, or a triggered automatic decision and spent milestones. If neither occurs, the other seat can move. |
| awaiting automatic answers | Continue or Stop | Acting seat has not answered this decision; other seat has not answered | awaiting automatic answers | Commit only the acting seat's answer, without confirmation, withdrawal or replacement. Do not change the position, turn or stake, reveal the answer to the opponent, or resolve even if it is Stop. |
| awaiting automatic answers | Continue or Stop | Acting seat has not answered this decision; other seat has answered; both choose Continue | playing | Commit both choices and their resolution with twice the old stake. Keep the position, side to move and voluntary offer rights. Show both choices and resume without acknowledgement. |
| awaiting automatic answers | Continue or Stop | Acting seat has not answered this decision; other seat has answered; at least one chooses Stop | finished | Commit both choices, their resolution, the result and award together at the old stake. The sole player choosing Continue wins; both choosing Stop draw and earn half each. Keep the position and show both choices without acknowledgement. |
| playing | Offer double | Acting seat has the turn and the right to offer; stake below 64 | awaiting double response | Commit the offer without confirmation; keep board, stake and turn. Clear selection; the offer cannot be withdrawn. |
| awaiting double response | Take | Acting seat is the responder | playing | Double the stake, clear the offer and give the responder the sole right to offer next. The offerer still has the turn in the unchanged position. |
| awaiting double response | Decline | Acting seat is the responder | finished | Clear the offer and record the offerer’s win at the old stake without making a move. |
| playing | Confirm resignation | Acting seat has the turn | finished | Record a loss for that seat at the current stake without making a move. Cancelling changes nothing. |
| waiting for an opponent, playing, awaiting double response, awaiting automatic answers, finished | Operator resets game | — | removed | Old Seat access ends. The Player stays signed in and any new game uses a new game ID. |

Checkmate wins for the mover; stalemate draws. Insufficient mating material draws with kings alone, just one bishop or knight besides the kings, or only bishops besides the kings and all those bishops on squares of one colour. Do not end play for repetition or move count. The winner earns the stake; a draw awards half to each seat. Before the first take, either player can offer on their turn, including the opening turn or while in check. Only the non-offering seat can answer a pending voluntary double. During either kind of pending double, no move, resignation, second offer or join to another game is possible.

**Automatic doubles.** Use the Opening milestone and Endgame milestone position tests defined under [Local game, Automatic doubles](local-game.md#states); those definitions are shared rules, not separate online thresholds. Check only the resulting position of a completed legal move, including promotion, and only if the game continues. Check the available endgame milestone first: if met, consume it and retire any available opening milestone; otherwise consume the available opening milestone if met. A used or retired milestone never re-arms. At 64 skip the decision and continue; at 32 the proposed stake is 64. Reopening, refreshing, answering a voluntary double or resolving an automatic decision does not trigger a new check. No cooldown follows a voluntary take. An automatic double does not transfer voluntary offer rights.

Both seats can answer independently, in either order or at the same time, regardless of whose turn follows the triggering move. Committing the other seat's answer alone must not require a refresh or a second choice. An answer belongs only to its particular decision; retries cannot answer twice, change a choice or affect a later decision. Until both answers are committed, the opponent's choice and any outcome that would reveal it remain private on every read, action reply and retry, not just hidden by the interface. Each seat may see its own confirmed choice. The decision has no deadline; leaving, backgrounding, disconnecting or quitting does not answer or forfeit it. Reopening restores the committed step without revealing the other answer. After resolution, show both choices with the resulting stake or final result; the playable board needs no acknowledgement or dismissal.

**Connection.** States: disconnected, checking, current, action unconfirmed, unavailable. Initial on entry or foreground return: checking when there is a saved sign-in or pending request for the signed-in Player. Connection state does not change game state.

| From | Event | Guard | To | Effect |
|---|---|---|---|---|
| disconnected, current, action unconfirmed | Enter, return or Retry | Saved sign-in or pending request for the signed-in Player | checking | Fetch the Player's current game or check the saved request. Preserve the last confirmed state while checking. |
| checking, current | Current state received | Sign-in is valid; any outstanding action is resolved | current | Display the latest confirmed game status or, on Resume, the waiting screen or board. An older reply never replaces a newer view. |
| current | Submit game action | No other action unresolved; current view allows it | action unconfirmed | Send the action for the displayed committed state; an automatic answer belongs to its particular pending decision. Do not show it as committed or allow another game action before resolving it. |
| action unconfirmed, checking | Action confirmed or rejected | Outcome is known | current or checking | Show the confirmed change, or explain a rejected action and refresh. Do not reapply a rejected action against a newer position. |
| checking, current, action unconfirmed | Connection cannot be confirmed | — | disconnected | Keep the saved sign-in and any unresolved request. Label any displayed board as potentially out of date, disable game actions and offer Retry. |
| checking, current, action unconfirmed | Server confirms the Player's game was removed | — | unavailable | Explain that the game is no longer available. Allow joining a new game; the old Seat does not transfer. A connection failure is not confirmation of removal. |

A join or cancellation with no conclusive reply stays pending. On Retry or reopen, resolve the same request without creating a duplicate game or falsely claiming cancellation. Matching and cancellation are atomic: if matching wins, show the started game; if cancellation wins, no opponent is joined to it. Do not treat temporary inability to read a saved record as absence or discard it. On a different phone without the original request, recover confirmed state; do not reconstruct or resend the request or report it as successful without confirmation.

## Screens and surfaces

| Destination | Kind | Opens from | Returns to |
|---|---|---|---|
| Online play | entry | Home, Online play | Home |
| Choose or change your name | push | Online play, first sign-in without a chosen name or Change name | Online play |
| Waiting for opponent / Online board | destination | Join game or Resume online game | Online play using the platform’s back navigation, then Home |
| Promotion choice | dialog | Online board, legal promotion destination | Online board |
| Resign confirmation | dialog | Online board, eligible seat | Online board |

| Surface | Shown on | Shown while | Notes |
|---|---|---|---|
| Double response | Online board | awaiting double response | Both see the named responder, unchanged position, stake and consequences. Only the responder can Take or Decline. |
| Automatic double | Online board | awaiting automatic answers | Both see the board, current and proposed stakes, consequences and the same Continue / Stop choices. Only a seat that has not committed an answer can choose. A seat that has answered sees its own choice and waits without learning the opponent's choice. |
| Automatic resolution | Online board | latest automatic decision resolved | Show both choices and the resulting stake or final result, including on return. Do not block resumed play with an acknowledgement or dismissal. A later automatic decision replaces the previous summary; no history screen. |
| Player names | Waiting for opponent or Online board | waiting, live, paused or finished | Show your captured name beside your assigned colour while waiting, and the opponent's captured name and colour above the board. A rename does not change either line for that game. |
| Checking or retry status | Online play, name screen, Waiting for opponent or Online board | sign-in, save, join, refresh or action unresolved; retry needed | Distinguish merely checking from unconfirmed or unavailable. A cached board is not presented as current after a failed refresh. |

Native back remains available through the online hierarchy to Home, including during either kind of pending double or an unresolved join/action. Navigation does not give up a seat, resolve a request or answer a double; the existing return and retry rules still apply.

## Component roles

| Element | Role | Meaning | Content and behaviour |
|---|---|---|---|
| Online play entry | navigation | Open the online playtest | One entry from Home, not from the local board. Offer Sign in with Google when signed out. A signed-in Player with a confirmed name can change it or sign out, and can Join or Resume as allowed by the confirmed game status. Resume can also check a pending join without entering game details. |
| Name field and save | player-name | Choose or change how the Player is known to opponents | Label the editable field, show the naming rules, and announce any error with VoiceOver and TalkBack. Keep the entered text on rejection. |
| Cancel waiting | action | Leave matchmaking | Explicitly cancel a waiting game; leaving the screen or quitting does not cancel. Resolve any uncertain cancellation before reporting success. |
| Online board position | chessboard | Play the confirmed position | Keep the local seat’s colour at the bottom, even while waiting for the other seat or answering a double. Label squares by coordinate and occupant; show selection and legal destinations without relying on colour alone. Only an eligible seat can select and move. Promotion offers queen, rook, bishop or knight and can be cancelled before submission. |
| Online board status, stake and actions | game status, stake and game actions | Identify turn, check, waiting for a response or final result | Show the current stake and who can offer on their turn. Show the result, reason and award on the final, non-playable board, including automatic-stop outcomes. No online match score or New match. After the game finishes, allow joining another game. |
| Automatic decision | automatic-double-choice | Independently choose whether to continue at twice the stake | Title “Automatic double”; show current/proposed stakes, consequences and Continue / Stop without naming or explaining the milestone. Only an unanswered local seat can submit; its confirmed choice is final and replaces the choices with waiting status. Keep the local seat's colour at the bottom, retain captures and material, and disable all other game actions. Expose title, stakes, consequences, actions, own confirmed choice and waiting state as text for VoiceOver and TalkBack. |
| Automatic resolution | automatic-double-outcome | See both choices and what they mean for play | Show White's and Black's choices with the new stake or result and award, announced as text rather than by colour alone. Keep the resumed board actionable immediately when both continue. |
| Online board captures and material | captured pieces and material advantage | Show the same information as in pass-and-play without turning the board | Show each colour’s committed captures at its edge, grouped in pawn, knight, bishop, rook, queen order. A kind with one piece shows its icon alone; show ×N from two up. Show +N immediately after the leading colour’s captures, or nothing at equal material. Pawn 1, knight 3, bishop 3, rook 5, queen 9, kings not counted. Announce captures by colour, piece and count, and material by colour and amount without point units. |
| Online updates | foreground refresh | See the other phone’s actions | Fetch on entry and foreground return; check about every two seconds while waiting for an opponent or the live board is visible, including during a double. Show the submitting seat’s confirmed change as soon as the reply arrives. Do not poll in the background or send notifications. |

## Interface text

| Key | Text | Notes |
|---|---|---|
| entry / join / resume | Online play / Join game / Resume online game | Join game starts matchmaking; Resume opens the Player's game or checks a pending join. |
| signIn / signingIn / signOut | Sign in with Google / Signing in… / Sign out | Sign out does not give up a Seat. |
| signedOut / signInFailed | You’ve been signed out. Sign in again to continue. / Couldn’t sign in with Google. Try again. | For a confirmed invalid saved sign-in or an unsuccessful Google sign-in respectively; not for a service outage or cancellation. |
| chooseName / changeName / name / saveName | Choose your name / Change name / Name / Save name | Show the name field even if prefilled. |
| nameRules | Use 1–20 characters, including at least one letter or number. Spaces, hyphens, apostrophes and full stops are allowed. | Shown on the name screen; count user-perceived characters. |
| nameTaken / invalidName | That name is taken. / Enter a name that follows the rules. | Keep the field populated; do not echo its value in the error or suggest replacements. |
| serviceUnreachable | Couldn’t reach the online game service. | Use for a service outage before a game is displayed, including on sign-in or name save. On the board use the disconnected status. Offer Retry in either case. |
| waiting / waitingIdentity / cancel | Waiting for an opponent / You are {side} · {name} / Cancel waiting | Use the waiting Seat's captured name; cancelling is explicit. |
| opponentIdentity | {name} is {side} | Above the board, including on return and after the game finishes. Turn, double and result text continues to use colours. |
| checkingJoin / expired | Checking join… / Your waiting game expired. | A timeout does not mean a join failed. |
| checking / disconnected / retry | Checking game… / Couldn’t confirm the latest game state. / Retry | When disconnected, identify any visible board as the last confirmed position. |
| checkingAction / rejectedAction | Checking your action… / Action not applied. | Do not use the rejected wording if the outcome is unknown. |
| gameRemoved / signInUnreadable | This game is no longer available. / Couldn’t open your saved sign-in. | Removed offers a fresh Join game. An unreadable sign-in offers Retry and does not discard the record. |
| turn / check | {side} to move / {side} to move · Check | Side is White or Black. |
| square / selection / destination | {coordinate}, {occupant} / Selected / Legal destination | Occupant is empty or colour and piece name. |
| stake / right | Stake: {stake} / Either player can offer / Only {next doubler} can offer / Maximum stake reached | Include point units. |
| offer / response / waitingResponse | Offer double / {responder}, answer the double / Waiting for {responder} to answer the double | Waiting text is for the offerer; the offer is not a move. |
| take / decline | Take / Decline | Take: play for {doubled stake}. Decline: {offerer} wins {stake}. Include point units. |
| automaticTitle | Automatic double | No milestone name, explanation, tutorial or advance warning. |
| automaticQuestion | Continue for {proposed stake}? | Show the current stake alongside it. Include point units. The stake has not yet increased. |
| automaticContinue / automaticStop | Continue / Stop | Submit immediately, without confirmation or backtracking; Stop is not a resignation. |
| automaticEffects | If both continue, play for {proposed stake}. If only one continues, they win {current stake}. If both stop, it’s a draw and each earns {half current stake}. | Same explanation for both seats. Include point units and the existing half-point formatting/announcement. |
| automaticOwnChoice | You chose {choice}. | Shown only after the answer is confirmed; choice is Continue or Stop. |
| automaticWaiting | Waiting for your opponent to answer. | Does not reveal the opponent's answer. |
| automaticChoices | White chose {white choice}. Black chose {black choice}. | Only after both answers commit. Each choice is Continue or Stop. |
| automaticContinued | Play continues for {stake}. | Both Continue; include point units and show with both choices, without an acknowledgement. |
| promotion / resign | Promote pawn / Resign as {side}? | Use standard choice or confirm and cancel actions. |
| win / draw | {winner} wins · {reason} / Draw · {reason} | Reasons: Checkmate, Resignation, Double declined, Stalemate, Insufficient material, Opponent stopped at automatic double, Both stopped at automatic double. |
| award | {winner} earns {stake}. / Each player earns {half stake}. | Include point units. Show ½ point and announce “half a point”. |
| captures / advantage | Captured by {side}: {pieces} / +{N} | Use “none” for no captures. Announce advantage as “{side} ahead by {N} in material”. |

## Deliberate platform differences

- The Android board-square exception to the 48 dp touch-target rule that applies to pass-and-play also applies to the same full-width 8×8 board here. It does not apply to other controls. See the local game’s documented exception and product owner decision on [#6](https://github.com/ajmccall/cute/issues/6).

## Non-goals

Remote internet hosting, play from different networks, public discovery, choosing an opponent, spectators, password recovery, account linking, tappable invite links, installation handoff, background notifications, clock or disconnect forfeits, seat transfer to a different Player, in-app hosting or reset, agreed draws, an online automatic-doubles setting or testing switch, match totals or target, rematches, and an offline move queue. No automatic-double history screen, milestone explanation, progress cue, advance warning or tutorial. No mandatory stake increase without both players choosing Continue, or way to change or withdraw a committed answer. No plain-chess player mode: preassigned seats are a test milestone only. Phone support only for this playtest.

**Release constraint:** This Google-only playtest is not App Store releasable until Sign in with Apple exists. Adding it is out of scope for this playtest.

## Links to other features

- [Home](home.md): owns launch and mode selection. Online play opens here from Home, and native back returns through this flow to Home.
- [Local game](local-game.md): owns the shared Opening milestone and Endgame milestone position tests under Automatic doubles in States. Online play uses those tests, chess interactions, captures and material conventions, but not the local testing switch, board handoff, mover-first automatic-answer sequence, agreed draw, saves or match flow. Both games remain separate.

## Acceptance criteria

- **C1.** Both phones shall launch into Home, with Online play entered from Home rather than the local board. Pass-and-play shall retain its own match. Entering, joining, resuming or leaving Online play shall not replace or alter the saved local match. Turning a phone shall keep Online play in portrait and playable.
- **C2.** With the server on the operator’s Mac and phones on the same Wi‑Fi, Join game shall match the player to the oldest eligible waiting game, or create a waiting game if none exists. The first player is randomly assigned White or Black; the next takes the other seat. Both see the standard opening, one point and White to move, without a Ready step. No game ID, seat credential or invite is entered by the player.
- **C3.** Concurrent joins shall pair players without assigning a seat twice. An unmatched game shall expire 24 hours after creation and shall no longer be eligible for matching. Its player shall be told it expired and may join again. A signed-in Player without a Seat shall not read or change another Player’s game.
- **C4.** A join reply lost after commit shall be resolved by retry or reopening, including after server restart, without creating a duplicate game or losing the assigned seat. If the phone cannot securely save the pending join, it shall not submit it.
- **C5.** Each phone shall keep its own colour at the bottom and show whose turn it is and whether that side is in check. Only the seat with the turn shall be able to play a move. Show legal destinations, including for castling and en passant, and require a promotion choice before committing a promotion. Cancelling a promotion, an illegal move, or a wrong-seat move shall leave the position and turn unchanged. The server shall reject invalid game actions independently of the app controls.
- **C6.** In play, during a double, and on the final board, both phones shall show the committed captures beside the capturing colours with counts by kind and show material advantage beside the leading colour’s captures, or none at equal material. En passant, captures of promoted pieces and promotion without capture shall be reflected correctly. VoiceOver and TalkBack shall convey coordinate and occupant, selection and legal destination, turn or game status, captures by colour, kind and count, and material advantage by colour and amount apart from point units.
- **C7.** Each phone shall fetch current state on entry and foreground return, and check about every two seconds while the waiting or live board is visible. The acting phone shall show the confirmed revision on receipt; the other shall pick it up on refresh. Older replies shall not move either board backwards. Do not poll in the background or send notifications.
- **C8.** If connection or action outcome is uncertain, the phone shall not show an unconfirmed move, double or result as committed. It shall keep its seat, label any visible cached board as potentially out of date, pause further game actions and allow checking or retrying the same request across app exit. A lost reply to a committed action followed by retry shall apply it only once. Conflicting stale moves and voluntary actions shall not apply to a newer position and shall lead to a refresh. An otherwise eligible automatic answer shall not be rejected solely because the opponent has answered the same decision. Restarting the server shall preserve the last committed state and its retry outcomes.
- **C9.** The board shall show the stake and who can offer. Only the eligible seat on its own turn may offer without confirmation, including on the opening turn and while in check, but never at 64. Both phones shall show the same pending offer and its consequences without changing position, stake or turn. Only the responder shall be able to Take or Decline; neither seat shall be able to move, resign, offer again or withdraw the offer while it is pending.
- **C10.** Taking shall double the stake, keep the offerer’s turn and the position, and give only the taker the right to offer next on a turn of theirs below the cap. Declining shall leave the position unchanged and finish the game with the offerer winning the old stake. Both phones shall show the same outcome.
- **C11.** Both phones shall show the same final position, result, reason and award after checkmate, stalemate, insufficient material, confirmed resignation on the resigning seat’s turn, decline, or resolution of an automatic double that finishes the game. Cancelled resignation shall not change the game. The winner shall earn the stake and on a draw each shall earn half. The finished board shall not accept game actions or show a match score. Either player may independently join another game after viewing it.
- **C12.** Leaving, disconnecting or quitting shall not forfeit the game or cancel waiting. Reopening Online play with a valid saved sign-in shall fetch the latest committed state and make the correct actions available on Resume, including a pending double or final result. A temporary connection or sign-in record read failure shall not discard the saved sign-in or give up the Seat. When the server confirms a game was removed, Cute shall explain that it is no longer available and allow joining a fresh game.
- **C13.** The server shall support multiple simultaneous independent games. Joining or acting in one shall not change or disclose another; restarting the server shall preserve committed games and retry outcomes.
- **C14.** A waiting player shall be able to cancel explicitly. Cancellation and matching shall resolve atomically: either cancellation succeeds and no opponent joins, or matching succeeds and the player sees the started game. An uncertain cancellation shall be retried or checked without falsely reporting success.
- **C15.** Each Player shall have at most one current online game or pending join, across all phones. A player may join another after the game finishes, without an operator reset. The previous final board remains available to the other player independently.
- **C16.** A player may not join another game while an active game remains unfinished. Existing resignation eligibility applies: only on that player's turn and never during a pending double.
- **C17.** Joining and resuming shall not require entering a game ID, seat credential or invite. The configured service connection and certificate remain necessary. After reinstalling or changing phones, signing in with the same Google account shall make the Player’s waiting, active or finished game available to Resume, without transferring or entering anything from the old phone.
- **C18.** Every fresh online game shall enable automatic doubles with both milestones available, without a player setting or testing switch. Neither phone's pass-and-play switch setting shall change the online rule, and online decisions shall not alter the saved local match or switch.
- **C19.** When a completed legal move, including a promotion, leaves the game ongoing and its resulting position meets an available opening or endgame position test linked from Local game, the game shall pause for an automatic decision before the next move or voluntary offer. A chess ending shall take precedence; an illegal, cancelled or uncommitted move shall not trigger a decision.
- **C20.** Each automatic milestone shall be used at most once per game. The endgame milestone shall take precedence and retire any unused opening milestone when both tests are met. Returning pieces or promotions shall not re-arm spent milestones. Refreshing, reopening, completing a voluntary response or resolving an automatic decision shall not independently trigger a milestone.
- **C21.** While awaiting automatic answers, both players shall see “Automatic double”, the current/proposed stakes and the same consequences, without an opening/endgame explanation. Each player who has not answered shall have Continue / Stop choices; a confirmed answer shall replace those choices with their own choice and waiting status. Each board shall keep its own seat at the bottom and its captures/material visible. Neither seat shall be able to move, resign, offer or answer a voluntary double, or join another game; native navigation shall remain available.
- **C22.** Until both players have committed answers, neither shall learn the opponent's choice from the interface or any server response, including reads, action replies and retries. A first Stop shall not finish the game or disclose an outcome before the other player answers. A player whose answer is confirmed shall see only their own choice and waiting status.
- **C23.** Either seat shall be able to answer first, independently of turn, without confirmation, withdrawal or replacement. When both submit against the same pending decision at nearly the same time, both eligible answers shall count without requiring another choice or refresh solely because the other answered. Retrying an accepted answer shall not apply it twice; a delayed or changed answer shall not replace a committed answer or answer another decision.
- **C24.** When the second answer commits, both Continue choices shall resume play at twice the old stake with the position, side to move and voluntary offer rights unchanged; exactly one Continue shall award that player the old stake; both Stop shall draw and award half the old stake to each. Both players shall see both choices and the same new stake or final reason/award immediately on receiving the resolved state, including on return, without acknowledgement or dismissal. No match totals shall be added.
- **C25.** Automatic and voluntary doubles shall share the current stake and 64-point cap. At 32 an automatic decision may propose 64; at 64 no automatic prompt shall appear. A voluntary take shall not delay a later automatic decision, and neither triggering nor resolving an automatic decision shall transfer voluntary offer rights.
- **C26.** A triggering move, its captures, spent milestones and pending decision shall commit together. Each confirmed answer shall survive app exit and server restart, and resolution shall commit both choices with either the new stake or result and award. If a reply is lost after the move, first answer or resolving answer, retrying the same request across reopen/restart shall recover the committed step exactly once without exposing the opponent's choice before both answer, duplicating an award or moving either phone backwards.
- **C27.** A pending automatic decision shall have no deadline. Leaving, backgrounding, disconnecting, locking or quitting shall neither answer nor forfeit it, and shall not free the seat to join another game. Returning shall fetch the current committed decision, own confirmed answer or resolution under the existing connection/retry rules; the paused game shall not resume before both answers.
- **C28.** VoiceOver and TalkBack shall be able to identify and activate Continue and Stop and convey the title, stakes, consequences, own confirmed choice, waiting status and resolved choices/outcome as text without exposing the opponent's choice early. Both choices and the relevant status shall remain readable and reachable in light/dark appearance and at the largest supported accessibility text size.
- **C29.** Automatic decisions, answers, milestones and resolutions shall remain isolated to their game and seat permissions. Simultaneous play or decisions in another game shall not change them or disclose an answer; restarting the server shall preserve each game's committed decision and retry outcomes.
- **C30.** Online play shall offer Sign in with Google when signed out, without offering Join or Resume until the Player has signed in and confirmed a name. Cancelling Google sign-in or backing out of first-time name choice shall return to the signed-out entry without changing a game. A saved valid sign-in shall not require another Google prompt on reopening. Signing out shall clear that phone’s saved sign-in even offline without forfeiting the Player’s game, giving up their Seat or cancelling waiting.
- **C31.** The first sign-in shall open an editable name field. On Player creation only, prefill a valid Google given name, otherwise a valid full name, otherwise nothing; do not truncate or silently save it. Normalise names using Unicode NFKC, trim and collapse whitespace, and accept 1–20 grapheme clusters containing at least one letter or digit. Allow only letters, combining marks, digits, space, hyphen-minus, straight or typographic apostrophe and full stop; reject control and format characters and line or paragraph separators. Enforce uniqueness after normalisation, Unicode case folding and whitespace collapse. A taken or invalid name shall keep the field populated with the corresponding error. The Player may change their name from Online play without changing any previously captured Seat name.
- **C32.** The waiting screen shall show the Player’s captured name and assigned colour, and the board shall show the opponent’s captured name and colour above the board, including on return and after the game finishes. These names shall be available as text to VoiceOver and TalkBack. A rename shall not change either Seat’s captured name. Join shall not show prospective opponents and turn, double and result text shall still use colours.
- **C33.** Only the newest confirmed sign-in for a Player shall remain active. When a check confirms the older phone’s saved sign-in is invalid, that phone shall clear it, hide Player and game data, and show “You’ve been signed out. Sign in again to continue.” On the newer phone, Resume shall recover the latest confirmed game without recreating or resending a request it does not have. A previously saved request shall never be shown or retried under another Player.
- **C34.** If the service cannot be reached during sign-in, name save, game lookup or play, Cute shall explain the problem and offer Retry. It shall not present sign-in, a name save or an action as confirmed, offer Join on the assumption that there is no game, or treat the outage as sign-out or game removal. Keep any saved sign-in and unresolved requests; mark any visible cached board as potentially out of date and disable game actions until refreshed.
