# Chess Up to 11 — design handoff

2026-12-17 · @Alasdair McCall

## Overview

This handoff specifies the Scoresheet design of Chess Up to 11 for portrait phones on iOS and Android, so both native teams can build it from the same written spec without looking at each other’s app.

The references it describes:

- Design canvas. Build from two pages: Scoresheet screens and Prototype (scripted states; press Play). Scoresheet screens holds rows 1–6 on the reference phone, the name sheet 1.9 and About 5.7; row 7, iOS at the largest text size; 8, online matches (built later); 9, other phone heights; 10, Android at 200% text; 11, states the app already has; 12, the specs for Home, the screens outside a game, the board marks and the artwork. Cube in play still shows the cube’s model, but its band below the board is superseded. The other pages record earlier explorations.
- Design system: tokens (each type style with its platform text style), 16 components, the guide, the lockup, the iOS and Android launch and icon artwork, the brand marks and the 12 pieces.
- Reference images: the design system’s Screens group holds a PNG of every Scoresheet screens frame at 2×, named by screen number (2.1-your-move.png), for comparing builds against.

Two principles carry the design:

1. **The board never moves.** Within a mode it sits at the same height on every game screen. A prompt changes what the bands above and below it say, never where the board is.
2. **The cube is a piece you handle.** It sits on its owner’s strip. You offer it by sending it into the centre of the board, and the other player answers with buttons or with the cube itself.

The annotated references and the prototype illustrate this spec; they add no requirements of their own. Where they differ, this document wins.

**Round-three pages** on Scoresheet screens, and where this document specifies each:

| Page | Frames | Specified in |
| --- | --- | --- |
| 5.7 About | About, from More | State table (5.7); Assets, fonts and licences |
| Row 7: iOS at the largest text size (AX5) | 7.1 Your move · 7.2 White doubles to 8 · 7.3 Pass-and-play: White answers · 7.4 Automatic double · 7.5 More · 7.6 Home | Layout specification: Largest text sizes; Design values: Text sizes |
| Row 8: online matches (built later) | 8.1–8.9 | Online matches; Behaviour changes and decisions (feature Online matches) |
| Row 9: other phone heights | 9.1–9.3 on 375 × 667: your move, White doubles to 8, automatic double · 9.4–9.5 on 430 × 932: your move, White doubles to 8 | Layout specification: Rules (other widths and heights); Behaviour changes and decisions |
| Row 10: Android at 200% text | 10.1 Your move, with the cube’s 48 dp touch area · 10.2 White doubles to 8 · 10.3 Pass-and-play: White answers · 10.4 Automatic double · 10.5 Home | Layout specification: Largest text sizes; Design values: Text sizes; Native differences |
| Row 11: states the app already has | 11.1–11.11 | State table (11.1–11.11); Design values: Board marks (check, 11.7–11.8) |
| 12.1 Home | Spec sheet | Layout specification: Home |
| 12.2 Screens outside a game | Spec sheet | Layout specification: Screens outside a game |
| 12.3 Board marks | Spec sheet | Design values: Board marks |
| 12.4 Artwork | Every artwork file | Assets, fonts and licences: Artwork files; Native differences (launch screen, app icon) |

## Behaviour changes and decisions

These changes alter behaviour, game rules or platform conventions. Feature names the piece of work each row waits on: Redesign (this design), Online draw offers, Match rule at 15, and Online matches (designed now, built later). Alasdair approved sixteen on 17 December and rejected the 500 ms delay; round three’s changes and proposals were approved the same day, with leaving an online match made a forfeit. Game rules among them: draw scoring, how long a draw offer stands, a draw that takes both players to 15, and, in online matches, colours and leaving between games.

| Change | Why | What it affects | Feature | Status |
| --- | --- | --- | --- | --- |
| Online, answers arrive in their own row: the game actions sit right under your strip and pause in place; answers, Retry and the next steps after a game appear at the bottom. Two tap rules, no delay: a touch already down when a control appears doesn’t act on it, and the second tap of a double-tap that began on the screen before is ignored. | Replaces the 500 ms delay: a tap meant for Resign can’t land on a Take or Decline that has just appeared. | Online band layout (94 above, 158 below); input handling on every screen. | Redesign | Approved |
| At the largest text sizes the game actions stay as full buttons, stacked right under your strip; the headline and the answers follow below them. | Offer draw and Resign stay direct, for screen readers too, and nothing above them changes height, so they never move. | Largest-text layout. | Redesign | Approved |
| Every drawn game splits the stake: an agreed draw scores like two Stops, half the stake each. | One rule for every draw, simple to explain and to build. | Results; match score, which can end in ½. | Match rule at 15 | Approved |
| If one draw takes both players to 15 or more, the higher score wins the match; level scores play a next game. | Half-point draws can carry both players past 15 at once. | Match over (6.6), and online matches when they exist. | Match rule at 15 | Approved |
| An online draw offer stands until the other player answers, moves or doubles, then lapses. It can’t be withdrawn; after a decline or a lapse you can offer again once you’ve moved. | It matches chess: FIDE’s online regulations count a move as rejecting the offer, and play never stalls on a forgotten offer. | Online service; states 3.5–3.10. | Online draw offers | Approved |
| The launcher label is “Up to 11”; the full name stays in the stores and About. | A label under an icon fits about 10–12 characters; “Chess Up to 11” is 14 and gets cut short. | iOS display name, Android label. | Redesign | Approved |
| You double with the cube: double-tap it, or drag it onto the board. The Offer double button is removed. | The cube becomes the control; backgammon players read it without instructions. | Game actions row; the current iOS double-response placement and its reserved space; screen-reader actions; haptics. | Redesign | Approved |
| You answer with the buttons or with the cube: double-tap it or drag it to your strip to take, drag it back to the offerer to decline. | The answer happens on the object being offered. | Gesture handling while a double waits; screen-reader actions. | Redesign | Approved |
| The cube’s place shows who may double. At the start of an online game each phone shows it on its own player’s strip. The stake ladder and “only White can offer” lines are removed. | Less explaining; the place carries the rule, as in backgammon. | Online rendering per seat; copy. | Redesign | Approved |
| The board never moves: prompts use fixed bands above and below it, confirmations open over the board, promotion opens on the board. | A board that jumps when a prompt arrives feels wrong at the table. | Every game screen layout; the iOS double-response placement. | Redesign | Approved |
| Online draws become an offer and an answer (Offer draw). Pass-and-play keeps Agree draw with its confirmation. | Online, the other player has to agree. | Online service (a new request and answer); the online actions row. | Online draw offers | Approved |
| At the largest text sizes both bands stack below the board. | Keeps the whole board on the first screen and still never moves it. | Layout at accessibility text sizes. | Redesign | Approved |
| Home uses the app’s own visuals instead of standard native-only visuals. | One identity across platforms. | Home on iOS and Android. | Redesign | Approved |
| One fixed theme replaces Android dynamic colour. | One identity; heat must mean one thing. | Android theming. | Redesign | Approved |
| The app is renamed Chess Up to 11, with the CHESS / UP TO 11 wordmark. | The agreed name. | Home, launch screen, stores, launcher label (1.9). | Redesign | Approved |
| The local Automatic doubles switch moves into More. | Settings live in one place during a game. | Pass-and-play settings; the More sheet (6.9). | Redesign | Approved |
| Back is each platform’s own: on iOS the system back button with the previous screen’s name, on Android the top app bar’s up arrow; both tinted ink. | People already know it, and the system back gesture does the same thing. | The nav bar on every screen. | Redesign | Approved |
| Screen readers get a summary of the position, never the moves: “Black to move. White pawn on e4; every other piece on its starting square.” | The app keeps no move history. | The board’s accessibility label. | Redesign | Approved |
| Offline, nothing is queued: “Moves and offers wait until you reconnect” is removed. | A move or an offer needs the connection. | Offline (5.4). | Redesign | Approved |
| Help under More holds only About (5.7): the name, the version and the font licences. How the cube works is removed. | About is required for the licences; the cube is learned by using it. | More (5.6, 6.9); About (5.7). | Redesign | Approved |
| Android touch targets are 48 dp; the cube’s touch area grows to 48, its drawing doesn’t. | Android’s minimum touch target. | Android: game actions, the cube, the app bar. | Redesign | Approved |
| One haptic: a light impact when a cube gesture acts (a double, a take, a decline by drag). None for buttons, none for a drag let go elsewhere. | Three sources gave different lists; the feedback belongs to the cube. | Cube gestures on both platforms. | Redesign | Approved |
| Short screens: when the bands don’t fit round the full-width board (375 × 667 at default text), both stack below it as at the largest text sizes, and the screen never scrolls by itself. Tall screens: the band below keeps 158 and the extra height goes above. | Shrinking the board would take squares below the touch minimum; on tall phones the board and actions sit nearer the thumb. | Layout on other phone heights (row 9). | Redesign | Approved |
| Online matches show each player’s score on their own strip, and “Match to 15” as the title. | The ledger’s 140-high band would move the board on 390 × 844. | Online match screens (row 8). | Online matches | Approved |
| In an online match, colours swap each game. | Neither player keeps the first move. | Next game (8.6). | Online matches | Approved |
| Leaving an online match between games forfeits it: the other player wins the match and is told who left. A seat that expires between games counts the same as leaving. Going Home only keeps your seat. | A match can’t wait indefinitely for a player who has gone. | Leave match (8.8, 8.9); Away (8.5). | Online matches | Approved |
| Answer buttons ignore taps for their first 500 ms on screen. | Not going ahead: the app adds no input delay. | — | — | Rejected |

Source for the draw-offer rule: [FIDE Online Chess Regulations, Article 5.3](https://handbook.fide.com/chapter/OnlineChessRegulations).

### Settled in round 3

- Fonts are bundled with the app. The design system loads the same faces from Google Fonts only to draw its previews.
- Game actions and every secondary button use the new `action` style, 15/600; `button`, 17/700, is for primary buttons, and answer labels are 18.
- ConfirmDialog covers Resign, New match and Agree draw, and Leave match in online matches.
- Haptics: one list, in the table above and in Motion and feedback.
- A take or decline by drag counts when let go on the strip or within 24 of its edge. The prototype’s 72 was the 48 strip plus that 24.
- No shadow while the cube is dragged: it keeps its raised edge, and the strip it left shows a dashed outline.
- The cube’s screen-reader label names its owner: “on your side”, “on White’s side”; “in the middle of the board, offered” when centred.
- Eyebrows: WHITE TO ANSWER when White answers a double; WHITE, CHOOSE PRIVATELY for White’s automatic-double choice in Pass-and-play, then BLACK, CHOOSE PRIVATELY; YOUR CHOICE IS PRIVATE online.
- Captures keep their overlapping piece icons.
- All wording in the screens and in this document is proposed copy. The content rules in the design system (who is named, what a button says it does, how numbers are written) are what to keep when the words change.

## Layout specification

Every game screen is nav bar, band above the board, board group, band below; the bands take their height from the screen and the text size, never from what they hold, so the board stays put.

Values on the 390 × 844 reference phone, in points from the top:

| Part | Online | Pass-and-play | Holds |
| --- | --- | --- | --- |
| Status bar (system) | 0–54 | 0–54 | — |
| Nav bar | 54–98 | 54–98 | Back, title; online the connection chip |
| Band above | 98–192 (94) | 98–238 (140) | Headline; eyebrow, caption or reason line; Pass-and-play adds the one-line match score |
| Opponent’s strip | 192–240 | 238–286 | Colour, name, captures and material, tag, cube place |
| Board frame | 244–634 | 290–680 | 6 ink frame round a 378 board |
| Your strip | 638–686 | 684–732 | As the opponent’s |
| Band below | 686–844 (158) | 732–844 (112) | Online: actions row 694–738, answer row ending at 810. Pass-and-play: one row, actions or answers. 34 safe bottom included |

**Rules**

- The space left after the nav bar and the board group (252 on the reference phone) goes 94 above and 158 below online, so the band below holds two rows; Pass-and-play gives 140 above (with the ledger) and 112 below. On other screens each band is sized for the tallest state it ever holds at the current text size, and online the band below always keeps both rows.
- Online, two fixed rows below the board. The actions row sits 8 under your strip and never moves; while anything waits its actions pause in place. The answer row is bottom-aligned 34 above the screen edge and holds everything that comes to you: answers, Retry, the next steps after a game. The rows never overlap, so nothing new appears where a game action is.
- Pass-and-play has one row: the actions sit 8 under your strip and answers replace them, bottom-aligned. A prompt there only ever follows your own tap on the cube or the board.
- The band above is bottom-aligned, 8 above the opponent’s strip. Side margin 12 in both bands and on the strips.
- The board frame runs the full screen width: 6 of ink on every side, a 2 ink rule inside, squares 46.75. Hinge marks 6 × 2 in 50% paper sit on both sides at the board’s middle.
- Strips are 48 high, 4 from the frame. Their last 40 always belong to the cube, empty or not. Online, each strip's clock sits right before that slot (Online clocks).
- Cube on a strip: 40 square at x 338, 4 below the strip’s top. Cube offered: 36 square centred on the board’s centre (top-left x 177; y 421 online, 467 in Pass-and-play).
- Confirmation dialog: inset 24 from the screen edges, laid over the dimmed board, its top 104 below the frame’s top.
- More sheet: from the bottom edge, white, 2 ink top rule, over the screen washed in paper at 72%. Its lowest row opens About (5.7).
- Promotion picker: one square wide plus 4, four squares tall from the promotion square, over that file.
- Other widths: the board stays full width less the frame, squares = (screen width − 16) ÷ 8; margins and band rules unchanged. Other heights (row 9): the band below keeps its height and any extra goes to the band above, so on 430 × 932 the bands are 137 above and 158 below and the board, strips and actions sit lower. When the bands don’t fit round the board (375 × 667 at default text leaves 124 for the 252 they need), both stack below it exactly as at the largest text sizes, and the screen scrolls, never by itself: a question shows on the first screen as the dim wash and the offered cube, which can be answered by gesture. The board is never shrunk to fit; its squares would fall below the touch minimum.

**Largest text sizes** (Scoresheet screens row 7, iOS at AX5; row 10, Android at 200%; both 360 × 640)

- When either band’s tallest content no longer fits its band, both bands move below the board: nav bar, opponent’s strip, board, your strip, the game actions, what’s happening, the answers. The screen scrolls; the board is 348 on a 360 screen and never shrinks further.
- The game actions stay as full-width buttons, at least 80 high (85 at AX5), stacked right under your strip: Offer draw, Resign, More online; Agree draw, Resign, More in Pass-and-play. Nothing above them changes height, so they never move and an answer never appears in their place. They pause in place while anything waits.
- A prompt’s headline then starts below the first screen of a 360 × 640 phone; the board’s dim wash and the cube landing in the centre show on it, and screen readers announce the prompt and read the headline first.
- The opponent’s strip always keeps a second 40 line for captures and its tag, so the first capture can’t push the board down.
- Sizes follow each style’s platform text style (Design values, Text sizes). iOS at AX5: headline 56, reason 49, game actions 49, primary buttons 53, answer labels 56, consequences 44, labels 43, cube on a strip 52. Android at 200%: headline 40, reason 27, game actions 27, primary buttons 29, answer labels 30, consequences 25, labels 24, cube 48. Answers stack full width below the headline.
- The nav bar title keeps its standard size, as system bars do.

**Home** (Scoresheet screens 12.1)

- The lockup, 250.99 × 162.84, at x 20, centred vertically between the status bar and the mode list. It keeps its size at every text size and reads as one heading, “Chess Up to 11”.
- The mode list at x 20, 350 wide, its bottom 40 above the screen edge: a 2 ink rule, then two rows, each at least 120 high (padding 18 and 2) with a 1 rule below. Title in option (27/700); description in body (16/400), ink-soft; a 44 square arrow with a 2 rule. The whole row is one button.
- At the largest text sizes (7.6, 10.5) the rows grow and the screen scrolls; the lockup doesn’t change.

**Screens outside a game** (12.2): Join, Joining, Waiting, Resume, the join errors, Game unavailable, and the seat and save errors in row 11.

- Nav bar: 44 (56 dp on Android), the platform’s Back, the title in button and, online, the connection chip.
- Headline in status, x 16, 8 below the nav bar; one per screen.
- Body paragraphs in body, ink-soft, 12 apart, 8 below the headline. When the service gave a reason, it comes first: THE GAME SAID in label, then the reason in 18/600, between a 2 rule above and a 1 rule below.
- A waiting status (Joining…, CHECKING…) rides on the paused button.
- Buttons at the bottom, x 16, 40 above the screen edge: the primary, 52 high, in button; a second choice under it, secondary, 52 high, in action; 10 apart.
- At the largest text sizes the column scrolls; nothing is pinned.
- Launch (1.1): the lockup, 240 wide, centred on paper: the same picture as the platform launch screen, so the hand-off is still.

## Design values

All values come from the design system’s tokens; one fixed theme, paper, whatever the phone’s appearance settings.

**Colour**

| Token | Value | Use |
| --- | --- | --- |
| paper | #F7F6F2 | Every screen’s ground |
| white | #FFFFFF | Dialogs, promotion picker, banner outside the game, cube at 1, white pieces |
| ink | #111111 | Text, rules, board frame, answer and primary buttons (17.6:1 on paper) |
| ink-soft | #3A3A37 | Reason lines, Home descriptions (10.6:1) |
| ink-muted | #5E5E5A | Mono captions, event captions, notes (6.1:1) |
| on-ink | = paper | Text on ink; consequence lines at 78% |
| disabled-ink / disabled-rule | #6E6E69 / #8A8A84 | Paused actions, always with a dashed border |
| board-light / board-dark | #F1EEE6 / #CFCABD | Squares; coordinates in ink |
| board-dim | paper at 30% | Wash over a locked board |
| frame-hinge | paper at 50% | Hinge marks on the frame |
| heat-0 … heat-6 | #FFFFFF, #FCEDE6, #F9D5C6, #F2AE95, #E9805F, #DD5539, #C2321C | The cube’s fill at 1, 2, 4, 8, 16, 32, 64; numeral white at 64 |
| signal | = heat-5 | The square before WHITE TO ANSWER, YOUR CHOICE IS PRIVATE; never text or a fill |
| focus | = ink | 3 solid ring, 2 offset |

**Type**: Space Grotesk for words, IBM Plex Mono for numbers and labels.

| Style | Font | Size / line height / weight | Use |
| --- | --- | --- | --- |
| status | Space Grotesk | 32 / 1.1 / 700, −0.02em | Headline above the board |
| decision | Space Grotesk | 27 / 1.1 / 700, −0.02em | Confirmation headline |
| button | Space Grotesk | 17 / 1.2 / 700 (18 on answers) | Primary buttons, answer labels, nav title |
| action | Space Grotesk | 15 / 1.2 / 600 | Game actions and every secondary button |
| body | Space Grotesk | 16 / 1.4 / 400 | Join, Home, dialogs |
| body-sm | Space Grotesk | 15 / 1.35 / 400 | Reason line |
| consequence | Space Grotesk | 13 / 1.25 / 400 | Outcome under an answer’s label |
| label | IBM Plex Mono | 12 / 1.2 / 600, 0.06em, uppercase | Strip names, tags, eyebrows, captions |
| label-sm | IBM Plex Mono | 11 / 1.2 / 600, 0.06em, uppercase | Ledger captions |
| number | IBM Plex Mono | 17 / 1.1 / 600 | Match score values |
| cube | IBM Plex Mono | 0.4 × cube size / 0.9 / 600 | Cube numeral |

**Text sizes**: every style follows one platform text style, so it grows with the system setting. iOS scales each style by its text style’s own ratio (UIFontMetrics); Android scales nonlinearly up to 200%, by the platform’s own table.

| Style | Default | iOS text style | iOS at AX5 | Android at 200% |
| --- | --- | --- | --- | --- |
| status | 32 | Large Title | 56 | 40 |
| decision, option | 27 | Large Title | 48 | 37 |
| button | 17 (18 on answers) | Headline | 53 (56) | 29 (30) |
| action | 15 | Subheadline | 49 | 27 |
| body | 16 | Callout | 51 | 28 |
| body-sm | 15 | Subheadline | 49 | 27 |
| consequence | 13 | Footnote | 44 | 25 |
| label | 12 | Caption 1 | 43 | 24 |
| label-sm | 11 | Caption 2 | 40 | 22 |
| number | 17 | Headline | 53 | 29 |

Not scaled: the nav bar title (the platform’s own), the lockup (artwork), board coordinates, and the cube’s numeral, which follows the cube: 52 on iOS at the largest sizes, 48 on Android.

**Sizes**: tap target 44 minimum (48 dp on Android) · primary button 52 · answer button 64 minimum · frame edge 6 · board 378 · strip 48 · cube 40 on a strip, 36 in the centre · raised edge 3 · captured piece 22 (16 when more than eight).

**Spacing and edges**: 4, 8, 12, 16, 20, 24, 32; safe bottom 34. Borders 1, 1.5, 2; corners 2 on controls and the cube, square elsewhere. No shadows, gradients or blur: the only hard edges are the cube’s raised edge and its 3 paper halo in the centre.

**Board marks** (Scoresheet screens 12.3): all ink, never colour. Values at the reference board, squares 46.75; percentages scale with the square, rules don’t.

- Selected piece: an inset 3 ink ring round the square.
- Legal move: a dot 28% of the square, ink at 55%. Legal capture: a ring inset 5%, 3 wide, ink at 55%.
- Last move: both squares washed with ink at 10%.
- Unconfirmed move: a 2 dashed ink square inset 3, and NOT CONFIRMED on the strip.
- Check: the king’s square hatched at 135°, 2 lines of ink at 45% every 7, with a 2 inset ink rule; CHECK is the caption under the headline (11.7). A mated king keeps the hatch on the result (11.8).
- Locked board: paper at 30% over the whole board.
- Coordinates: IBM Plex Mono 600 in ink at the square ÷ 4.25 (11 on the reference board, never under 9); ranks top-left, files bottom-right.

## The cube

The cube’s place says who may double: free at the start, on its owner’s strip after a take, and in the centre of the board while an offer waits.

*Diagram: cube places · 5 places, 7 moves (embedded in the doc; not exported)*

Online, your strip is always the bottom one; at the start your opponent’s strip shows no cube, though their own phone shows it on theirs. In Pass-and-play the board turns, so a free cube sits on the strip of whoever is to move.

**States**

| State | Looks | When |
| --- | --- | --- |
| Held | Solid 2 ink border, flat | A cube you can’t act on now |
| Live | Stands on a 3 ink edge | You may double now, or you are answering |
| Offered | Dashed border at the next stake, 36 square in the centre, 3 paper halo; board dimmed | An offer waits, on both phones |
| Automatic double | A second ink ring, 3 out | Both players are choosing |

The fill is the stake’s heat (Design values) and six ticks fill one per double, so the stake reads without colour. The numeral is 0.4 × the cube’s size. At 64 the cube is never live.

**Gestures**

| Gesture | When | Result |
| --- | --- | --- |
| Double-tap the cube | It’s yours or free, on your move, before you move a piece, and no draw offer of yours stands | Doubles to the next stake; the cube goes to the centre |
| Drag it onto the board | As above | As above |
| Release a drag anywhere else | — | The cube returns to its strip; nothing happens |
| Double-tap the centre cube | You’re answering | Take |
| Drag the centre cube to your strip | You’re answering; let go on your strip or within 24 of its edge | Take |
| Drag it back to the offerer’s strip | You’re answering; let go on the offerer’s strip or within 24 of its edge | Decline |
| A single tap | Any time | Nothing |

Every gesture has a button or a screen-reader action that does the same (Accessibility).

## State table

The numbers match the Scoresheet screens page; online you play Black and your seat stays at the bottom. Back always goes up one level and never answers, resigns or cancels anything.

| # | Screen | Shown when | Cube | What you can do → result |
| --- | --- | --- | --- | --- |
| 1.1 | Launch | Cold start | — | Opens Home |
| 1.2 | Home | Fresh launch; Back from a mode | — | The lockup over the modes (12.1) · Pass-and-play → saved match or a fresh board · Online play → 1.3, or 1.4 when you hold a seat |
| 1.3 | Join | Online play, no seat | — | Join game → 1.5 |
| 1.4 | Resume | Online play, seat held | — | Resume game → the screen you left, a waiting answer included |
| 1.5 | Joining | Join game tapped | — | Waits → 1.6 seated, 1.7 no answer, 1.8 refused |
| 1.6 | Waiting for an opponent | Seated, no opponent | — | Cancel waiting → seat given up, Home · Back keeps the seat |
| 1.7 | Join not confirmed | No answer from the service | — | Retry → the same request; never a second seat |
| 1.8 | Couldn’t join | The service refused; shows its own reason | — | Try again → 1.5 · Home |
| 2.1 | Your move | Your turn | On your strip, live when yours or free | Double-tap or drag the cube → 3.1 · tap a piece → 2.2 · Offer draw → 3.5 · Resign → 5.1 · More → 5.6 |
| 2.2 | Piece selected | A piece with legal moves tapped | As 2.1 | Tap a destination → 2.4 · tap the piece again → 2.1 |
| 2.3 | Opponent’s move | Their turn | Flat | Offer draw → 3.6 · Resign · More |
| 2.4 | Sending your move | Move made | Flat | Actions paused → 2.3 when confirmed, 2.5 when not |
| 2.5 | Move not sent | No confirmation | Flat | Retry, in the answer row → 2.4 with the same move; actions paused |
| 2.6 | Promotion | A pawn reaches the last rank | Flat | Pick on the board → 2.4 · Cancel, in the answer row → pawn back, 2.1 |
| 3.1 | You doubled, waiting | You doubled | Centre, dashed, next stake | Actions paused, More live → 3.4 if taken, 5.2 if declined |
| 3.2 | Answer a double | Opponent doubled | Centre, dashed, live for you | Actions paused in place; Take or cube gesture → 3.3 · Decline or drag back → result, you lose the old stake |
| 3.3 | You took | You took | Your strip, new stake | Opponent still moves → 2.3 |
| 3.4 | They took | Your double taken | Their strip, new stake | You move → 2.1 |
| 3.5 | You offered a draw | Offer draw tapped on your move | Yours, flat while your offer stands | Offer draw reads Draw offered, paused · move as usual → 3.6 · White accepts → 3.10 · declines → 3.8 |
| 3.6 | Your offer stands | Their move with your offer open, or offered on their move | Unchanged | White accepts → 3.10 · declines → 3.8 · moves or doubles instead → 3.9 |
| 3.7 | Answer a draw offer | Opponent offered | Unchanged, live if yours | Accept → 3.10 · Decline → play on · a move or a double declines it. Board stays live; Offer draw paused |
| 3.8 | Draw declined | Your offer declined | Unchanged | Play on; Offer draw paused until you’ve made a move |
| 3.9 | Offer lapsed | They moved or doubled instead of answering | Unchanged | As 3.8 |
| 3.10 | Draw agreed | An offer accepted | Final stake | Game over: each gets half the stake · Join another game · Home |
| 4.1 | Automatic double | A milestone is reached (always on online) | Ringed where it sits | Continue or Stop, privately → 4.2 |
| 4.2 | After you answer | Your choice is in | Ringed | Actions paused; names only your choice → 4.3, 4.4 or 4.5 when both are in |
| 4.3 | Both continued | Both chose Continue | Doubled in place | Play on; who may double is unchanged |
| 4.4 | One stopped | One Continue, one Stop | Final stake | Game over: the one who continued wins the old stake · Join another game · Home |
| 4.5 | Both stopped | Both chose Stop | Final stake | Game over, a draw: each gets half the old stake · Join another game · Home |
| 5.1 | Confirm resign | Resign tapped | Flat | Dialog over the board: Resign → result · Keep playing → back |
| 5.2 | Result: double declined | Your double declined | Final stake | Join another game · Home |
| 5.3 | Loading | Opening a saved game | — | Paused until the position is confirmed |
| 5.4 | Offline | Connection lost | Flat, PAUSED tag | Retry now, in the answer row; last confirmed position shown; nothing is queued |
| 5.5 | Game unavailable | The game ended or was closed | — | Join another game · Home |
| 5.6 | More | More tapped | Unchanged | Automatic doubles: always on online · About → 5.7 · Done or Back closes |
| 5.7 | About | About, from More | — | The lockup at 160, VERSION 1.0 (1), and a row per font with its licence (SIL Open Font License 1.1 and the copyright line); a row opens the full licence text · Back → More |
| 6.1 | Pass-and-play: to move (scene 2) | Black to move, holds the cube | Black’s strip, live | As 2.1; a move turns the board to the next player · Agree draw (asks first) · More → 6.9 |
| 6.2 | Pass-and-play: answer (scene 3) | Black doubled | Centre; board faces White | Take → board back to Black, cube on White’s strip · Decline → 6.6 when it ends the match |
| 6.3 | Automatic double: White privately | Milestone; board faces White | Ringed | Continue or Stop → 6.4 at once: no handover screen, nothing about White’s answer |
| 6.4 | Automatic double: Black privately | Straight after White answers; board faces Black | Ringed | Looks the same whatever White chose, also after leaving and returning · Continue or Stop → both answers and the result shown together |
| 6.5 | Game over, match goes on | A game ends below 15 | Winner’s strip | Next game · New match (asks first, 6.7) |
| 6.6 | Match over | A player reaches 15; if one draw takes both there, the higher score wins and level scores play a next game | Winner’s strip | New match · Home |
| 6.7 | Confirm new match | New match, from More or after a game | Flat | Start new match · Keep playing |
| 6.8 | Both stopped | Both chose Stop | Final stake | A draw: half the old stake each to the match score (½ each at a stake of 1) · Next game · New match |
| 6.9 | More | More tapped | Unchanged | Automatic doubles switch · New match (asks first) · About → 5.7 · Done or Back closes |
| 11.1 | Couldn’t open your match (Pass-and-play) | The match saved on the phone can’t be read | — | Try again → read it again · Start a new match → replaces it (asks first) |
| 11.2 | Match not saved (Pass-and-play) | A save failed | As before | MATCH NOT SAVED caption and “It tries again after the next move.” until a save works; play on |
| 11.3 | Your seat expired | A waiting game closed with no opponent | — | Join again → 1.5 · Home |
| 11.4 | Couldn’t open your seat | The seat saved on the phone can’t be read | — | Try again → read it again · Join again → a new seat, 1.5 |
| 11.5 | Cancel not confirmed | Cancel waiting got no answer | — | Try again → the same cancel, never a second request · Keep waiting → 1.6 |
| 11.6 | Action refused | The service rejected a move, double, offer or answer | As before | THE GAME SAID over what didn’t happen (“Double not made”) and the service’s own reason; the position stays; play on |
| 11.7 | Check | Your king is in check | As 2.1 | CHECK caption under the headline; the king’s square hatched; as 2.1 |
| 11.8 | Result: checkmate | A king is mated | Final stake | “You win 4 points” · “Checkmate.”; the mated king stays hatched · Join another game · Home |
| 11.9 | Result: stalemate | The side to move has no legal move and isn’t in check | Final stake | “Draw: 2 points each” · “Stalemate.”: half the stake each · Join another game · Home |
| 11.10 | Result: they resigned | The other player resigned | Final stake | “You win 4 points” · “White resigned.” · Join another game · Home |
| 11.11 | Confirm agreed draw (Pass-and-play) | Agree draw tapped | Flat | Dialog over the board, “Agree a draw?” · “You each get 2 points, half the stake of 4.”: Agree draw → result · Keep playing → back |

The largest-text versions (row 7, iOS; row 10, Android) and the other phone heights (row 9) are the same states. In Pass-and-play, a cube either player may use sits on the strip of whoever is to move.

## Online matches (built later)

Online play today is a single game. Row 8 designs matches to 15 for when the service supports them; nothing here is part of the redesign.

- The board stays where it is. Online already uses the 94 and 158 bands, and the Pass-and-play ledger’s 140 would push the board down on 390 × 844. Instead the nav bar title says “Match to 15”, and each player’s score sits on their own strip after the name, in number (17/600), behind a 1.5 rule. The stake stays on the cube; material stays after the captures.
- After a game that doesn’t end the match: the result above the board (“You win 4 points” · “Checkmate. You reach 13 of 15.”) and Next game · Leave match in the answer row.
- Next game waits until both players are ready: “Waiting for White” · NEXT GAME: YOU PLAY WHITE. Colours swap each game, and the opponent is then named by their new colour.
- Back between games keeps your seat, as in a game. The other player sees “White has left the app. Their seat is kept.” and AWAY on that strip.
- Leave match asks first (8.8) and forfeits the match: the other player wins it. They see “You win the match” and that White left, with Join another match · Home (8.9). A seat that expires between games counts the same as leaving.
- Match over: “You win the match” and how it ended, then New match (with the same player, once both are ready) · Home.
- Join says it’s a match: “You play a match to 15 points. Each game is worth the stake on its cube.” (8.1)

| # | Screen | Shown when | What you can do → result |
| --- | --- | --- | --- |
| 8.1 | Join a match | Online play, no seat | Join match → 1.5 |
| 8.2 | Your move | Your turn in a match | As 2.1; the scores on the strips |
| 8.3 | Game over, match goes on | A game ends below 15 | Next game → 8.4 · Leave match → 8.8 |
| 8.4 | Waiting for the next game | You chose Next game | → 8.6 when both are ready · Leave match → 8.8 |
| 8.5 | Away | The other player left the app between games | Their seat is kept · Leave match → 8.8 |
| 8.6 | Next game | Both ready | Colours swap; as 2.1 or 2.3 |
| 8.7 | Match over | A player reaches 15 | New match · Home |
| 8.8 | Confirm leaving | Leave match tapped | Leave match → you forfeit and the other player wins the match; Home · Stay → back |
| 8.9 | They left: you win | The other player left the match between games, or their seat expired | “You win the match” · Join another match · Home |

## Online clocks

Every online game gives each player 10 minutes (feature #214). The clock takes the turn tag's place and its job: the side to move has the filled clock. Scoresheet screens row 13 shows it.

- **Place:** on each strip, right before the cube's 40 slot, 8 from it. Online the YOUR MOVE and TO MOVE tags are gone; NOT CONFIRMED and PAUSED stay, to the clock's left. The strip is no wider than with the tag: the clock is about 64, the tag about 85.
- **Type:** number (IBM Plex Mono 17/600), tabular figures, m:ss: minutes without a leading zero, seconds as two digits (10:00, 4:07, 0:00). No tenths.
- **Box:** 28 high, at least 64 wide, padding 0 6, a 1.5 ink border, square corners. Its width never changes as it ticks.
- **Side to move:** ink fill, paper numerals. **The other side:** outlined, ink numerals on paper. The fill marks the side to move even while no clock runs: before both first moves, and while a double, an automatic double or a draw offer waits.
- **Game over:** both outlined and frozen at their final values; the one that ran out shows 0:00 and the reason line says “{side} ran out of time.” or “You ran out of time.”
- **No low-time look:** no colour, sound, haptic or motion as time runs down.
- **Largest text sizes:** the clock moves to the strip's second line, where the tag was, and scales with number: 53 on iOS at AX5, 29 on Android at 200%.
- **Screen readers:** “Your clock, 4 minutes 7 seconds left” or “White's clock, …” when focused; never announced as it ticks.
- Pass-and-play has no clock and keeps its tags.

| # | Screen | Shown when | Clocks |
| --- | --- | --- | --- |
| 13.1 | Your move | Your turn in a timed game | Yours filled and running, theirs outlined |
| 13.2 | Their move | Their turn | Theirs filled and running, yours outlined |
| 13.3 | A double waits | You doubled; they are answering | Both stopped; yours stays filled, as you are still to move |
| 13.4 | Lost on time | Their clock reached zero | Both outlined; theirs at 0:00 |
| 13.5 | Your move, largest text | iOS at AX5 | On each strip's second line |

## Motion and feedback

Motion is limited to the cube travelling and pieces sliding; nothing pulses, counts down or loops, and every cue also shows without motion.

| Trigger | Motion | Timing | Reduce Motion | Feedback |
| --- | --- | --- | --- | --- |
| A move | The piece slides to its square | 120 ms, ease-out | Appears on its square | — |
| Double (double-tap) | Cube travels from the strip to the centre; numeral and heat change on arrival | 200 ms, ease; 150 ms crossfade | Fades out (130 ms) and appears in the centre | Light impact as it doubles |
| Double (drag) | Cube follows the finger, keeping its raised edge and casting no shadow; released over the board it settles in the centre | Follows input; 120 ms settle | Settles instantly | Light impact as it doubles |
| Drag released elsewhere | Cube returns to the strip | 200 ms, ease | Returns instantly | — |
| Take | Cube travels from the centre to the taker’s strip | 200 ms, ease | Fades and appears on the strip | Light impact when taken with the cube; none from the button |
| Decline | Cube travels back to the offerer’s strip, then the result shows | 200 ms, ease | Fades and appears | Light impact when declined by drag; none from the button |
| Automatic double, both continue | The ring goes; numeral and heat change in place | 150 ms crossfade | Instant swap | — |
| A prompt arrives | The bands’ contents change; the board takes the dim wash | Instant; wash 150 ms | Instant | Screen reader announcement (Accessibility) |
| Board turns to the next player (Pass-and-play) | Swaps to the new orientation | Instant | Instant | — |

**Input timing**

- No input delay anywhere: every tap acts the moment it lands.
- Double-tap: two taps within 360 ms, moving less than 6 points. A single tap on the cube does nothing.
- Drag: starts after 6 points of movement. Over the board means anywhere inside the board frame; to a strip means released within 24 points of it.
- Nothing new under a finger, by layout: online, anything that comes to you appears in the answer row, never where a game action is (Layout specification).
- A touch already down when a control appears doesn’t act on that control when it lifts. Both platforms’ standard buttons behave this way; keep it for custom controls.
- The second tap of a double-tap stays with the first: a tap within 360 ms and 24 points of a tap on a control that has since gone is ignored. This protects 6.3 → 6.4, where Black’s Continue and Stop appear straight after White answers, in the same place. A first tap on a new screen always counts.
- While a double or an automatic double waits, the other game actions pause in place; Back and More still work. A draw offer pauses only Offer draw.

## Accessibility

Every consequential action has a button, every cue shows without colour or motion, and a screen reader hears each prompt once, with nothing that discloses a private answer.

**Reading order** on a game screen: headline and its eyebrow, caption or reason → opponent’s strip → board → your strip → the actions or answers. At the largest text sizes the headline sits below the board visually but keeps its place first in the reading order.

**Announcements and focus**

- A new prompt is announced once as it arrives, with its choices: “White doubles to 8. Take: play for 8. Decline: lose 4.” Focus moves to the headline.
- A draw offer: “White offers a draw. Accept: draw, 2 points each. Decline: play on. A move or a double also declines it.” Focus stays where it was, because play goes on.
- After you answer, the new headline is announced. In an automatic double, “Waiting for White. You chose Continue.” names only your choice; both answers are announced together once both are in. In Pass-and-play, Black’s prompt is announced exactly as White’s was, so nothing hints at White’s answer.
- A half point reads as “half”: “White nine and a half.”
- The More sheet takes focus on its title; Done and Back close it and return focus to More. The Automatic doubles switch is a switch with its name and state.
- Unconfirmed, not sent, offline and refused states are each announced once as a status. Check is read with the headline: “Your move. Check.”

**Controls**

- The cube is a button labelled with its stake and owner: “Doubling cube at 8, on your side.” or “on White’s side.” online; “on White’s side” or “on Black’s side” in Pass-and-play; “Doubling cube at 8, in the middle of the board, offered.” when centred. Its actions are Offer double when it’s live, and Take and Decline while you answer. Activating it (VoiceOver or TalkBack double-tap, a switch, a keyboard) offers the double or takes, the same as the gesture.
- Take and Decline, Continue and Stop always exist as buttons; gestures are a shortcut, never the only way.
- The board is one element with a summary of the position, never the moves (the app keeps no move history): “Board, Black at the bottom. White to move. Pawns on e4 and e5; every other piece on its starting square.” Then one element per square: “e7, black pawn”, “e5, empty, legal move”, “e8, black king, in check”.
- Touch targets are 44 or larger on iOS and 48 dp or larger on Android. The cube on a strip is drawn at 40; its touch area is 44 (48 dp), centred, and nothing changes visually.

**Cues beyond colour**: offered = dashed border; live = raised edge; automatic double = second ring; stake = numeral plus six ticks; paused = dashed border and grey label; unconfirmed = dashed square and NOT CONFIRMED.

**Text size and contrast**: text follows the system size to the largest accessibility size, each style by its platform text style (Design values, Text sizes); nothing truncates; the screen scrolls instead. Text contrast is 4.8:1 or more on paper (Design values).

The prototype illustrates these rules but doesn’t establish native screen-reader behaviour; each team verifies it on device.

## Native differences

The screens, values and rules are the same on both platforms; the differences below are where each platform’s own systems carry them.

| Area | iOS | Android |
| --- | --- | --- |
| Back | The system back button: chevron and the previous screen’s name (“Home”; “Back” from About), tinted ink; and the edge swipe | The top app bar’s up arrow, 56 dp bar, 48 dp target, tinted ink; and system back (predictive back where available) |
| Top and bottom insets | Status bar and home indicator safe areas (54 and 34 on the reference phone) | Edge-to-edge with system bar insets; the 34 bottom becomes the gesture or button bar inset |
| Haptic when a cube gesture acts (double, take, decline by drag) | UIImpactFeedbackGenerator, light | HapticFeedbackConstants.CONFIRM, with a light tick where it isn’t available |
| Reduce Motion | The system Reduce Motion setting | “Remove animations” (animator duration scale 0) |
| Text size | Dynamic Type: each style follows a text style (Design values, Text sizes), up to AX5 (row 7) | Font scale up to 200%, nonlinear: each size comes from the platform’s own table (Text sizes; row 10) |
| Cube actions for screen readers | VoiceOver custom actions | TalkBack custom accessibility actions |
| Drag | A pan gesture that yields to the system edge gestures | Pointer input that yields to system gesture insets |
| Theme | Fixed paper theme; ignores Dark Mode | Fixed paper theme; ignores dark theme and dynamic colour (approved) |
| Fonts | Space Grotesk and IBM Plex Mono bundled | Same fonts bundled |
| Confirmations | In-app dialog over the board, not a system alert; full-width sheet at the largest text sizes | Same |
| More | In-app sheet from the bottom edge, not a system action sheet; full screen at the largest text sizes | Same |
| Name under the icon | Display name “Up to 11”; App Store name “Chess Up to 11” | App label “Up to 11”; Play listing title “Chess Up to 11” |
| Launch screen | A launch screen: LaunchLockup, 240 wide, centred on paper (design system, assets/iOS; 1.1) | The system splash screen on paper: the mark as the icon (288 dp, no icon background, inside the 192 dp circle) and the wordmark as the branding image, 200 × 80 dp (assets/Android) |
| App icon | Icon Composer: one group of four layers on a paper background; AppIcon-1024 for a flat set; the system rounds the corners (assets/iOS) | An adaptive icon: the mark as the foreground, inside the 66 dp safe zone; a paper background; a monochrome layer for themed icons (assets/Android) |
| Touch targets | 44 minimum | 48 dp minimum; the cube’s touch area grows to 48, its drawing doesn’t |

The brief’s tracked items: the current iOS double-response placement and its reserved space are replaced by the band below the board; Home’s standard native-only visuals and Android dynamic colour are replaced as approved under Behaviour changes and decisions.

## Assets, fonts and licences

Everything ships from the design system as vector source; the only third-party assets are two open-licence font families.

| Asset | Source | Format | Licence |
| --- | --- | --- | --- |
| Space Grotesk, 400–700 | [Space Grotesk project](https://github.com/floriankarsten/space-grotesk) | Bundled font files | SIL Open Font License 1.1 |
| IBM Plex Mono, 400–700 | [IBM Plex](https://www.fontsquirrel.com/license/ibm-plex) | Bundled font files | SIL Open Font License 1.1, Reserved Font Name “Plex”: rename it if you modify the files |
| 12 pieces, Staunton style | Design system, assets/Pieces | SVG, 100 × 100 viewBox, no text | Drawn for this project |
| Mark, lockup, launch and icon artwork | Design system: assets/Brand, Lockup, iOS and Android; each group’s README says where each file goes | SVG, PDF and PNG, all outlined so no file needs a font; the Android resource XML as files in the Android group’s res folder (repeated in its README); the measurements in Lockup/geometry.json | Drawn for this project |
| Cube, board, frame | Drawn in code from the tokens | — | — |
| Back and forward arrows | Inline line icons, 2.2–2.4 strokes on a 20 grid | SVG | Drawn for this project |

- Use the platform artwork as it comes (Scoresheet screens 12.4 shows every file). Convert the other SVGs, the pieces and the mark, to each platform’s vector format (an asset catalogue vector on iOS, vector drawables on Android) and compare them against the design system’s previews.
- Pieces are drawn at 90% of a square; captured pieces at 22, the same type overlapping by 45%.
- No pictures or emoji appear in the game.

**Artwork files** (design system assets; Scoresheet screens 12.4). Everything is outlined, so no file needs a font installed; each group’s README says where each file goes.

- Lockup: lockup.svg, 250.99 × 162.84, and lockup.png at 1×, 2× and 3×; wordmark.svg, CHESS above UP TO 11 without the mark; geometry.json, the measurements every artwork file is built from.
- iOS: LaunchLockup.pdf (single scale), .svg, and .png at 1×–3×, for the launch screen: 240 × 155.7, centred on paper. IconComposer-01-numeral, -02-front, -03-back-rule and -04-back-fill .svg: one group, top first, over IconComposer-background.svg (paper). AppIcon-1024.svg and .png for a flat set.
- Android: res/mipmap-anydpi-v26/ic_launcher.xml (also as ic_launcher_round.xml); res/drawable/ic_launcher_foreground.xml and ic_launcher_monochrome.xml; res/values/ic_launcher_colors.xml; res/drawable/splash_icon.xml for the splash screen’s icon; splash_branding-\<density\>.png, each into drawable-\<density\>/splash_branding.png, for the branding image. The SVGs of each are there for review.

## Open items

Five items remain before build, two of them parked; none blocks the final walkthrough.

- [ ] When a change to the Automatic doubles switch takes effect: the switch keeps today’s behaviour; only its place moves.
- [ ] The point where the stacked layout takes over, at large text sizes and on short phones: the rule is when a band’s tallest content no longer fits; each team confirms it on device against the Dynamic Type and font-scale steps and on the smallest supported phone.
- [ ] Screen-reader behaviour: verified on device by each team; the prototype can’t establish it.
- [ ] A setting to put the cube at the left end of the strips: parked.
- [ ] Coins instead of points: parked.
