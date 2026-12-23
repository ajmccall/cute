Chess Up to 11 is chess with a backgammon-style doubling cube, for club players who enjoy a bluff. The look is a scoresheet: ink on paper, one signal colour that only ever means heat, and the board first on every game screen. The cube is a piece of the game you handle, not a control you read about. Build every surface from these tokens; one fixed theme (`paper`), whatever the phone's appearance settings.

Wording in the screens is proposed copy. The rules on this page (who is named, what a button says it does, how numbers are written) are what to keep when the words change.

## Who changes this design system

Only design (Claude in Alasdair's design chat) changes this design system, after Alasdair approves a feature in the design handoff: https://claude.ai/artifact/NWAZ8myCkKnQaJLWtJVxhb. Engineering agents read it and pull it; they don't edit it. To ask for a change, add a row to the handoff's Behaviour changes and decisions, as its section "How these design documents change" says. The copy in the repo's design/ folder is overwritten at each pull, so never edit it.

## Name, lockup and artwork

- The name is **Chess Up to 11**; in conversation, **Up to 11**, which is also the label under the app icon. Write it so in copy.
- **The lockup has one arrangement:** the mark above CHESS above UP TO 11, their left edges aligned. CHESS is `wordmark-chess`, UP TO 11 is `wordmark`, and the gaps are fixed in the artwork (mark to CHESS 38, CHESS to UP TO 11 20.7, at 250.99 × 162.84 points). It's artwork, not live text: use `assets/Lockup/lockup.svg` (or the PNGs) and never re-set it. It keeps its size at every text size. Screen readers read it as one heading, "Chess Up to 11".
- Where it goes: Home, left-aligned at `space-5`; the launch screen and splash, centred; About, at 160 wide.
- The mark is two offset squares, the stake doubled: an ink square with a paper **2** in front of a `heat-2` square outlined in ink. Never redraw it, tint it or put a third square in it. Every file in `assets/` is the same four shapes scaled.
- Platform artwork is ready to drop in: the iOS launch screen and Icon Composer layers in `assets/iOS`, the Android adaptive icon (foreground, background, monochrome) and splash icon and branding image in `assets/Android`. Each group's README says where each file goes. Everything is outlined, so no file needs a font installed.
- The "up to eleven" joke stays out of the interface; the game's own limit is 64.

## Content fundamentals

- **Plain, literal, few words.** Players who know backgammon don't need the cube explained. Say what happened and what each choice does, nothing more: "White doubles to 8." · Take: "Play for 8" · Decline: "Lose 4". Never hype, never casino language (no "bet", "jackpot", "all in").
- **Name who acts.** Online the player is **You** and the opponent is named by colour: "Waiting for White". Eyebrows over the headline, one each:
  - WHITE TO ANSWER: Pass-and-play, White answers a double.
  - WHITE, CHOOSE PRIVATELY: Pass-and-play, White's private choice at an automatic double (then BLACK, CHOOSE PRIVATELY).
  - YOUR CHOICE IS PRIVATE: online, at an automatic double.
- **Three numbers, three places.**
  - *Stake* is what this game is worth. It lives on the cube and nowhere else.
  - *Match score* is the running total to 15. In Pass-and-play it's the one-line ledger: MATCH TO 15 · WHITE 9 · BLACK 11. In online matches (built later) each player's score sits on their own strip, after the name. After a drawn game it can end in a half: 9½.
  - *Material* is the piece-value advantage in this game: "+3" after the leader's captured pieces on their strip. Never call material "points".
- **The outcome is on the button.** Each answer button carries its consequence under its label. When a Decline ends the match, say so: "Black wins 4 and the match". An outcome that belongs to neither button goes in the reason line under the headline: "If only one of you continues, they win 8."
- **A draw splits the stake.** Agreed, stalemate, or both stopping at an automatic double: each player gets half the stake. Say the share, not the total: "Draw: 2 points each", and "Draw: ½ point each" at a stake of 1. On a Stop button: "Both stop: draw, 4 each".
- **Results say how.** The headline gives the points, the reason line how it ended: "Checkmate." · "Stalemate." · "White resigned." · "Black declined your double."
- **Casing.** Sentence case for headlines and buttons ("Offer draw", "Retry now"). Uppercase only in mono labels (`label`, `label-sm`): WHITE TO ANSWER, MATCH TO, TO MOVE (Pass-and-play only), NOT CONFIRMED, WHITE TOOK 8, CHECK.
- **Numbers as digits**, always: 4, 8, 15.
- **Private choices stay private.** After a private answer, name only your own: "Waiting for White · YOU CHOSE CONTINUE". Never "White has answered".
- **Say what the game said.** When the service refuses something, show its reason under THE GAME SAID; never guess one.
- No emoji, no exclamation marks.

## Visual foundations

### Colour
- `paper` is the ground everywhere; `ink` is text, rules, the board's frame and the fill of answer and primary buttons; `white` raises dialogs and the promotion picker off the paper.
- Secondary copy is `ink-soft`; captions and mono labels are `ink-muted`.
- The heat scale `heat-0` … `heat-6` is the only colour in the product, and only the cube wears it: 1 → `heat-0`, 2 → `heat-1`, 4 → `heat-2`, 8 → `heat-3`, 16 → `heat-4`, 32 → `heat-5`, 64 → `heat-6` (numeral in `on-heat-6`). `signal` (= `heat-5`) marks a waiting prompt with one small square. Nothing else in the UI is vermilion.
- Squares are `board-light` and `board-dark`; a locked board takes the `board-dim` wash. The frame is `ink` with `frame-hinge` marks.

### Type
- Two families: `display` (Space Grotesk) for words, `mono` (IBM Plex Mono) for numbers and labels. **Both are bundled with the app**, weights 400–700, under the SIL Open Font License 1.1, which About credits. Take the font files from each family's own release (Space Grotesk: github.com/floriankarsten/space-grotesk; IBM Plex Mono: github.com/IBM/plex). These previews load the same faces from Google Fonts only to draw the cards.
- By role: `status` for what's happening above the board, `body-sm` for the reason line under it, `action` for game actions and secondary buttons, `button` for primary buttons and the nav bar title (18 on answer buttons), `consequence` under an answer's label, `decision` for a confirmation's headline, `label` / `label-sm` for uppercase captions, `number` in the ledger, for the clocks, and for match scores on strips, `cube` for the cube's numeral.
- **Text sizes.** Every style follows one platform text style, so it grows with the system setting. iOS uses Dynamic Type; Android scales by the font-size setting, nonlinearly, up to 200%:

| Style | Default | iOS text style | iOS largest (AX5) | Android at 200% |
| --- | --- | --- | --- | --- |
| `status` | 32 | Large Title | 56 | 40 |
| `decision`, `option` | 27 | Large Title | 48 | 37 |
| `button` | 17 (18 on answers) | Headline | 53 (56) | 29 (30) |
| `action` | 15 | Subheadline | 49 | 27 |
| `body` | 16 | Callout | 51 | 28 |
| `body-sm` | 15 | Subheadline | 49 | 27 |
| `consequence` | 13 | Footnote | 44 | 25 |
| `label` | 12 | Caption 1 | 43 | 24 |
| `label-sm` | 11 | Caption 2 | 40 | 22 |
| `number` | 17 | Headline | 53 | 29 |

- iOS sizes scale each style by its text style's own ratio (UIFontMetrics); Android sizes come from the platform's nonlinear table at 2.0. Not scaled: the nav bar title (the platform's own), the lockup (artwork), the cube's numeral (it follows the cube, which grows to 52 on iOS at the largest sizes and 48 on Android), and board coordinates.
- At the largest sizes the screen scrolls; nothing truncates and the board never shrinks.

### Layout: the board never moves
- Every game screen, top to bottom: nav bar · **the band above the board**: what's happening · opponent's strip · **board in its frame** · your strip · **the band below the board**: what you can do.
- The bands take their height from the screen and the text size, set by the tallest state they ever hold, never by what they hold now. On the 390 × 844 reference phone: online, 94 above and 158 below; Pass-and-play, 140 above (it holds the ledger) and 112 below. So within a mode the board sits in the same place on every screen, and a prompt changes what the bands say without moving anything.
- Above: the headline, bottom-aligned onto the opponent's strip, with an eyebrow, caption or reason line when needed.
- Below, online, two fixed rows. **The actions row**, `space-2` under your strip: the game actions (Offer draw · Resign · More) and, at its right end, the MoveArrows, paused in place while anything waits. **The answer row**, at the bottom above `safe-bottom`: everything that comes to you lands here and only here: the AnswerButtons, Retry, and the next steps after a game. After a game only the arrows stay in the actions row, in the same place. An answer never appears where a game action is, so a tap aimed at Resign as a double arrives lands on Resign, paused, and does nothing.
- Below, in Pass-and-play, one row: Agree draw · Resign · More, with no arrows, which the answers replace. A prompt there only ever follows your own tap on the cube or the board; it never arrives on its own.
- The board and frame run the full screen width; strips and bands keep a `space-3` side margin.
- **Other phone heights.** The board always runs full width; the bands share what's left.
  - Tall screens: the band below keeps its height and the extra goes to the band above, so the board, strips and actions sit lower, nearer the thumb (430 × 932: 137 above, 158 below).
  - Short screens: when the bands don't fit round the board (375 × 667 leaves 124 for the 252 they need), both stack below it, as at the largest text sizes, and the screen scrolls, never by itself: a question shows on the first screen as the dim wash and the cube in the centre, which can be answered by gesture, with the headline at the fold. The board is never shrunk to fit: squares would fall below the touch minimum.
- Confirmations (Resign, New match, Agree draw; Leave match in online matches) open over the dimmed board, never where the tapped button was. Promotion opens on the board, over the promotion file.
- **No input delay, anywhere.** A tap acts the moment it lands. Two rules keep a stray tap off a control that has just appeared, without delaying a deliberate one:
  - A touch that was already down when a control appeared doesn't act on it when it lifts.
  - The second tap of a double-tap stays with the first: a tap within 360 ms and 24 points of a tap on a control that has since gone is the end of that double-tap, and is ignored. This covers Pass-and-play's private automatic-double prompts, where Black's Continue and Stop appear straight after White answers, in the same place: there is no handover screen.
- Online keeps your colour at the bottom. Pass-and-play turns the board to face whoever acts next, or the named responder.
- **Largest text sizes:** both bands move below the board, which stays put and on the first screen: nav bar · opponent's strip (always two lines, so a first capture or a tag can't push the board down) · board · your strip · what's happening · what you can do. The game actions stay as full-width buttons, stacked right under your strip (online the arrows come first, as a row of their own), where nothing above can change height: they never move and are always direct, for screen readers too. The headline and the answers follow below them, stacked full width; the screen scrolls. Screen readers still read the headline first and announce a new prompt once. Confirmations become a full-width sheet.
- **Outside a game** (Join, Joining, Waiting, Resume, the join and seat errors, Game unavailable): nav bar · headline in `status` at `space-4`, 8 below the bar · body paragraphs in `body`, `ink-soft`, 12 apart · the service's reason, if any, under THE GAME SAID between rules · the buttons at the bottom, 40 above the edge: a primary, then a secondary under it. Nothing is pinned at the largest sizes; the column scrolls.

### Navigation
- Back is each platform's own: on iOS the chevron and the previous screen's name ("Home"), on Android the top app bar's arrow (bar 56 dp). Tinted `ink`; no other colour. The system back gesture does the same.
- Back goes up one level, even during a decision; it never resigns, cancels or answers anything. Leaving a game keeps your seat.

### Borders, radii, edges
- Borders, not shadows. `rule-strong` (2px) on the board's inner edge, the cube, dialogs and the picker; `rule` (1.5px) on secondary buttons and chips; `hairline` for inner rules.
- Square corners: `radius-sm` (2px) on controls and the cube, `radius-none` on the board, frame, ledger and dialogs.
- Two hard edges and nothing softer: a cube you can double now stands on a `cube-raise` ink edge; a cube in the centre of the board has a 3px `paper` halo so it reads over the pieces. No blur, gradients or glows, and no shadow while the cube is dragged.

### Board marks
All ink, never colour: heat only ever means the stake. Values at the reference board (squares 46.75); sizes in percent scale with the square, rules don't.
- **Selected piece:** an inset 3px `ink` ring round the square.
- **Legal move:** a dot 28% of the square, `ink` at 55%. **Legal capture:** a ring inset 5%, 3px, `ink` at 55%.
- **Last move:** both squares washed `ink` at 10%, whoever moved. Castling marks the king's two squares; the opening position has none. Online only.
- **Unconfirmed move:** a 2px dashed `ink` square inset 3px, and NOT CONFIRMED on the strip; never shown as played.
- **Check:** the king's square hatched at 135° (`ink` at 45%, 2px lines 7px apart) with a 2px inset `ink` rule, and CHECK as the caption under the headline. Mate keeps the hatch on the result.
- **Locked:** `board-dim` over the whole board. The same wash shows while a player looks back at an earlier move.
- **Coordinates:** IBM Plex Mono 600 in `ink`, square ÷ 4.25 (11 on the reference board, never under 9); ranks top-left, files bottom-right.

### States
- **Focus:** 3px solid `focus`, 2px offset.
- **Pressed:** ink fills invert to `paper` with an ink border for the press.
- **Paused (waiting):** dashed `disabled-rule` border, `disabled-ink` label. More stays live.
- **Locked board:** `board-dim` wash while an offer, a prompt or a confirmation is open, or while loading.
- **Looking back, online only:** the MoveArrows step the board through this game's moves while the game goes on. Only the board goes back: its pieces, the last-move wash and the check mark. The headline, clocks, cube, captures, score and buttons stay current. Three things show it: the board is paler (`board-dim`), Next move is filled `ink`, and the cube lies flat. No words say so. Pieces and the cube wait until the player is back at the latest position. **A quick tap anywhere that isn't a button returns there**, and does nothing else. A drag, a scroll or a long press doesn't return. A double, an automatic double or the end of the game brings the board back by itself, and so does leaving the screen or the app.
- **Offered:** the cube waits in the centre of the board at the next stake, dashed. The offerer sees "Waiting for White" and paused actions; the responder sees "White doubles to 8.", the paused actions and the answer buttons below them, and the centre cube is live for them.
- **Draw offered:** online, you can offer only on your own turn, once a turn, so Offer draw is paused while the other player is to move. The offerer's Offer draw becomes a paused "Draw offered", their cube lies flat while the offer stands and the caption says YOU OFFERED A DRAW; play goes on and Resign stays live. The other player sees "White offered a draw." with whose turn it is as the caption (YOUR MOVE, or YOUR MOVE · CHECK) and Accept draw · Decline draw in the answer row, while the board stays live: a move or a double declines it. However it was declined, the offerer sees DRAW DECLINED. as the caption until their next move (CHECK · DRAW DECLINED. when in check). The offer can't be withdrawn. A double or automatic double to answer replaces the whole message.
- **Automatic double:** the cube takes a second ink ring (3px offset) where it sits while both choose, then turns in place.
- **Clocks, online only:** each strip shows its player's time (Clock). Filled: their turn, time running. Outlined: their turn, clocks stopped. Plain: not their turn, or the game is over. Clocks replace the YOUR MOVE and TO MOVE tags; Pass-and-play has no clock and keeps its tags. Low time changes nothing: no colour, sound or movement.
- **Offline:** LAST CONFIRMED POSITION over "You're offline", with "Your clock is still running." when it's your turn, the cube flat and the actions paused, Retry now below the board. There's no PAUSED tag, because the clock isn't paused. At 0:00 the line becomes "The result comes when you reconnect." and the clock is outlined. Nothing is queued: a move or offer needs the connection.
- **Refused:** THE GAME SAID over the service's reason ("Double not made" · "It isn't your turn to double."); the position stays as it was.

### Motion and feedback
- Moves slide 120 ms, in both directions when stepping with the arrows; under Reduce Motion the pieces appear in place. A tap never waits for a slide to finish. The cube travels strip → centre → taker's strip in 200 ms; a doubled numeral and its heat crossfade in 150 ms. Under Reduce Motion the cube fades out and appears in its new place; numerals swap instantly. Nothing pulses or loops. The only thing that counts down is a clock: its digits change in place once a second, with no animation.
- **Haptics, one list:** a light impact when a cube gesture acts (a double, a take, a decline by drag). Nothing for buttons, and nothing when a drag is let go anywhere else. iOS: UIImpactFeedbackGenerator, light. Android: HapticFeedbackConstants.CONFIRM, falling back to a light tick where it isn't available.

## The cube

- A square (`cube-strip` on a strip, `cube-centre` on the board, `rule-strong` border, `radius-sm`) showing the stake in `cube`, with six ticks under the numeral, one filled per double. The ticks carry the heat without colour.
- **Where it sits says who may double.** On your strip: you. On your opponent's strip: them. At the start, either: online each phone shows the cube on its own player's strip; in Pass-and-play it sits on the strip of whoever is to move.
- **Doubling:** on your move, before you move a piece, and while no draw offer of yours stands, double-tap the cube or drag it onto the board. It lands in the centre at the next stake, dashed, over the corners of d4, e4, d5 and e5.
- **Answering:** Take or Decline with the answer buttons, or with the cube: double-tap it or drag it to your strip to take; drag it back to the offerer's strip to decline. A drag counts when it's let go on the strip or within 24 points of its edge.
- **Automatic doubles** ring the cube where it sits, then turn it in place; who may double doesn't change.
- At 64 the cube can't be doubled and is never live.
- Touch area: 44 points on iOS, 48 dp on Android, centred on the cube; the cube itself doesn't change size.
- Screen readers get the cube as a button named by stake and owner, "Doubling cube at 8, on your side." (on White's side; in Pass-and-play, on White's or Black's side; "in the middle of the board, offered" when centred), with Offer double, Take and Decline as actions. The answer buttons are always there too.

## Online matches (built later)

- A match to 15 online, as in Pass-and-play, with the board where it is now. The nav bar title says "Match to 15"; each player's score sits on their own strip after the name, in `number`, behind a `rule`.
- After a game that doesn't end the match: Next game · Leave match. The next game starts when both are ready; colours swap each game, and the opponent is named by their new colour.
- Leave match asks first and forfeits the match: the other player wins it, and is told who left. A seat that expires between games counts the same as leaving. Going Home only keeps your seat, as in a game; your opponent sees that you've left the app.
- Match over: New match · Home.

## Iconography

- Inline SVG line icons: 2.2–2.4px strokes in `ink`, square caps and joins, drawn on a 20px grid. The set is small: forward arrow, the connection square (filled when connected, outlined when offline). The one solid icon is the 16px triangle in the MoveArrows, so they don't read as the arrow that leaves the screen. Back is the platform's own.
- Pieces are `assets/Pieces/*`: Staunton-style silhouettes, white in `white` with an `ink` outline, black in `ink` with `white` details. Use them on the board, in captures and in the promotion picker; never substitute font glyphs.
- Captures keep overlapping piece icons, same type overlapping by 45%.
- No emoji and no illustrations in the game.

## About

- Under More, the only Help row: the lockup at 160, VERSION 1.0 (1) in `label`, then FONTS with one row each: Space Grotesk and IBM Plex Mono, each "SIL Open Font License 1.1" and its copyright line. A row opens the licence's full text in a plain scrolling screen.
