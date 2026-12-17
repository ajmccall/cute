Chess Up to 11 is chess with a backgammon-style doubling cube, for club players who enjoy a bluff. The look is a scoresheet: ink on paper, one signal colour that only ever means heat, and the board first on every game screen. The cube is a piece of the game you handle, not a control you read about. Build every surface from these tokens; one fixed theme (`paper`), whatever the phone's appearance settings.

## Name and wordmark

- The name is **Chess Up to 11**; in conversation, **Up to 11**. Write it so in copy.
- The wordmark sets CHESS small in `wordmark-chess` (IBM Plex Mono, tracked) above a much larger UP TO 11 in `wordmark` (Space Grotesk 700). It always reads in that order. Use it on Home and the launch screen only.
- The mark is two offset squares, the stake doubled: an ink square with a paper **2** in front of a `heat-2` square outlined in ink. Use `assets/Brand/mark.svg` beside or above the wordmark, `assets/Brand/app-icon.svg` for the icon. Never redraw it, tint it or put a third square in it.
- The "up to eleven" joke stays out of the interface; the game's own limit is 64.

## Content fundamentals

- **Plain, literal, few words.** Players who know backgammon don't need the cube explained. Say what happened and what each choice does, nothing more: "White doubles to 8." · Take: "Play for 8" · Decline: "Lose 4". Never hype, never casino language (no "bet", "jackpot", "all in").
- **Name who acts.** Online the player is **You** and the opponent is named by colour: "Waiting for White". In Pass-and-play, name the responder over the headline: WHITE TO ANSWER.
- **Three numbers, three places.**
  - *Stake* is what this game is worth. It lives on the cube and nowhere else.
  - *Match score* is the running total to 15 (Pass-and-play only), on the one-line ledger: MATCH TO 15 · WHITE 9 · BLACK 11. After a drawn game it can end in a half: 9½.
  - *Material* is the piece-value advantage in this game: "+3" after the leader's captured pieces on their strip. Never call material "points".
- **The outcome is on the button.** Each answer button carries its consequence under its label. When a Decline ends the match, say so: "Black wins 4 and the match". An outcome that belongs to neither button goes in the reason line under the headline: "If only one of you continues, they win 8."
- **A draw splits the stake.** Agreed, or both stopping at an automatic double: each player gets half the stake. Say the share, not the total: "Draw: 2 points each", and "Draw: ½ point each" at a stake of 1. On a Stop button: "Both stop: draw, 4 each".
- **Casing.** Sentence case for headlines and buttons ("Offer draw", "Retry now"). Uppercase only in mono labels (`label`, `label-sm`): WHITE TO ANSWER, MATCH TO, TO MOVE, PAUSED, WHITE TOOK 8.
- **Numbers as digits**, always: 4, 8, 15.
- **Private choices stay private.** After a private answer, name only your own: "Waiting for White · YOU CHOSE CONTINUE". Never "White has answered".
- No emoji, no exclamation marks.

## Visual foundations

### Colour
- `paper` is the ground everywhere; `ink` is text, rules, the board's frame and the fill of answer and primary buttons; `white` raises dialogs and the promotion picker off the paper.
- Secondary copy is `ink-soft`; captions and mono labels are `ink-muted`.
- The heat scale `heat-0` … `heat-6` is the only colour in the product, and only the cube wears it: 1 → `heat-0`, 2 → `heat-1`, 4 → `heat-2`, 8 → `heat-3`, 16 → `heat-4`, 32 → `heat-5`, 64 → `heat-6` (numeral in `on-heat-6`). `signal` (= `heat-5`) marks a waiting prompt with one small square. Nothing else in the UI is vermilion.
- Squares are `board-light` and `board-dark`; a locked board takes the `board-dim` wash. The frame is `ink` with `frame-hinge` marks.

### Type
- Two families: `display` (Space Grotesk) for words, `mono` (IBM Plex Mono) for numbers and labels. Load both from Google Fonts (weights 400–700).
- By role: `status` for what's happening above the board, `body-sm` for the reason line under it, `button` for actions, `consequence` under an answer's label, `decision` for a confirmation's headline, `label` / `label-sm` for uppercase captions, `number` in the ledger, `cube` for the cube's numeral.
- Text scales with the system text size. At the largest sizes the screen scrolls; nothing truncates and the board never shrinks below legibility.

### Layout: the board never moves
- Every game screen, top to bottom: nav bar · **the band above the board**: what's happening · opponent's strip · **board in its frame** · your strip · **the band below the board**: what you can do.
- The bands take their height from the screen and the text size, set by the tallest state they ever hold, never by what they hold now. On the 390 × 844 reference phone: online, 94 above and 158 below; Pass-and-play, 140 above (it holds the ledger) and 112 below. So within a mode the board sits in the same place on every screen, and a prompt changes what the bands say without moving anything.
- Above: the headline, bottom-aligned onto the opponent's strip, with an eyebrow, caption or reason line when needed.
- Below, online, two fixed rows. **The actions row**, `space-2` under your strip: the game actions (Offer draw · Resign · More), paused in place while anything waits. **The answer row**, at the bottom above `safe-bottom`: everything that comes to you lands here and only here: the AnswerButtons, Retry, and the next steps after a game. An answer never appears where a game action is, so a tap aimed at Resign as a double arrives lands on Resign, paused, and does nothing.
- Below, in Pass-and-play, one row: Agree draw · Resign · More, which the answers replace. A prompt there only ever follows your own tap on the cube or the board; it never arrives on its own.
- The board and frame run the full screen width; strips and bands keep a `space-3` side margin.
- Confirmations (Resign, New match) open over the dimmed board, never where the tapped button was. Promotion opens on the board, over the promotion file.
- **No input delay, anywhere.** A tap acts the moment it lands. Two rules keep a stray tap off a control that has just appeared, without delaying a deliberate one:
  - A touch that was already down when a control appeared doesn't act on it when it lifts.
  - The second tap of a double-tap stays with the first: a tap within 360 ms and 24 points of a tap on a control that has since gone is the end of that double-tap, and is ignored. This covers Pass-and-play's private automatic-double prompts, where Black's Continue and Stop appear straight after White answers, in the same place: there is no handover screen.
- Online keeps your colour at the bottom. Pass-and-play turns the board to face whoever acts next, or the named responder.
- **Largest text sizes:** both bands move below the board, which stays put and on the first screen: nav bar · opponent's strip (always two lines, so a first capture or a tag can't push the board down) · board · your strip · what's happening · what you can do. The game actions stay as full-width buttons, stacked right under your strip, where nothing above can change height: they never move and are always direct, for screen readers too. The headline and the answers follow below them, stacked full width; the screen scrolls. Screen readers still read the headline first and announce a new prompt once. Resign and New match become a full-width sheet.

### Borders, radii, edges
- Borders, not shadows. `rule-strong` (2px) on the board's inner edge, the cube, dialogs and the picker; `rule` (1.5px) on secondary buttons and chips; `hairline` for inner rules.
- Square corners: `radius-sm` (2px) on controls and the cube, `radius-none` on the board, frame, ledger and dialogs.
- Two hard edges and nothing softer: a cube you can double now stands on a `cube-raise` ink edge; a cube in the centre of the board has a 3px `paper` halo so it reads over the pieces. No blur, gradients or glows.

### States
- **Focus:** 3px solid `focus`, 2px offset.
- **Pressed:** ink fills invert to `paper` with an ink border for the press.
- **Paused (waiting):** dashed `disabled-rule` border, `disabled-ink` label. More stays live.
- **Locked board:** `board-dim` wash while an offer, a prompt or a confirmation is open, or while loading.
- **Offered:** the cube waits in the centre of the board at the next stake, dashed. The offerer sees "Waiting for White" and paused actions; the responder sees "White doubles to 8.", the paused actions and the answer buttons below them, and the centre cube is live for them.
- **Draw offered:** online, the offerer's Offer draw becomes a paused "Draw offered" and their cube lies flat until their next move; play goes on. The other player sees "White offers a draw." with Accept · Decline in the answer row while the board stays live: a move or a double declines it. The offer lapses when they move; it can't be withdrawn.
- **Automatic double:** the cube takes a second ink ring (3px offset) where it sits while both choose, then turns in place.
- **Unconfirmed:** a dashed square on the board and NOT CONFIRMED on the strip; never shown as played.
- **Offline:** LAST CONFIRMED POSITION over "You're offline", the cube and actions paused, Retry now below the board.

### Motion and feedback
- Moves slide 120 ms. The cube travels strip → centre → taker's strip in 200 ms; a doubled numeral and its heat crossfade in 150 ms. Under Reduce Motion the cube fades out and appears in its new place; numerals swap instantly. Nothing pulses, counts down or loops.
- Haptics: a light tick on the second tap of a double-tap, and on a take.

## The cube

- A square (`cube-strip` on a strip, `cube-centre` on the board, `rule-strong` border, `radius-sm`) showing the stake in `cube`, with six ticks under the numeral, one filled per double. The ticks carry the heat without colour.
- **Where it sits says who may double.** On your strip: you. On your opponent's strip: them. At the start, either: online each phone shows the cube on its own player's strip; in Pass-and-play it sits on the strip of whoever is to move.
- **Doubling:** on your move, before you move a piece, double-tap the cube or drag it onto the board. It lands in the centre at the next stake, dashed, over the corners of d4, e4, d5 and e5.
- **Answering:** Take or Decline with the answer buttons, or with the cube: double-tap it or drag it to your strip to take; drag it back to the offerer's strip to decline. Taking sends it to the taker's strip.
- **Automatic doubles** ring the cube where it sits, then turn it in place; who may double doesn't change.
- At 64 the cube can't be doubled and is never live.
- Screen readers get the cube as a button with Offer double, Take and Decline as actions; the answer buttons are always there too.

## Iconography

- Inline SVG line icons: 2.2–2.4px strokes in `ink`, square caps and joins, drawn on a 20px grid. The set is small: back arrow, forward arrow, the connection square (filled when connected, outlined when offline).
- Pieces are `assets/Pieces/*`: Staunton-style silhouettes, white in `white` with an `ink` outline, black in `ink` with `white` details. Use them on the board, in captures and in the promotion picker; never substitute font glyphs.
- No emoji and no illustrations in the game.
