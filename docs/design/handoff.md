# Chess Up to 11 — design handoff

2026-12-17 · @Alasdair McCall

## How these design documents change

Read this before changing the handoff doc, the design canvas or the design system. It applies to every agent and every person working on Chess Up to 11. Alasdair approves every change.

**Roles.** *Engineering* is any agent or person building the app. *Design* is Claude in Alasdair’s design chat, which made these documents.

| Document | Link | Master of | Who edits what |
| --- | --- | --- | --- |
| Design handoff (this doc) | https://claude.ai/artifact/NWAZ8myCkKnQaJLWtJVxhb | What the app does: rules, states, wording, decisions | Engineering: rows in Behaviour changes and decisions, each feature’s behaviour section, open questions. Design: Layout specification, the state table, Design values, Assets, the native differences. Alasdair: Status. |
| Design canvas | https://claude.ai/artifact/Jv1nMscPd2yH1Ve6HjLQxM | How each screen looks, and the prototype | Design only |
| Design system | https://claude.ai/artifact/Q9j6yTtmTrj9YdGS5rAiTA | Tokens, components, artwork, reference images | Design only |
| The repo’s design/ folder | — | Nothing: a copy pulled at fixed versions | No one. Change the document, then pull again. |

When two documents disagree, this doc wins on behaviour, the canvas on layout, and the design system on values. Ask Alasdair before acting on a disagreement.

**Adding or changing a feature (engineering)**

1. Add a row to Behaviour changes and decisions: No. (the next number; numbers are never changed or reused), Change, Why, What it affects, Feature (the ticket number), Status Proposed.
2. Add or update the feature’s own section in this doc. Write the rules in full, including edge cases: what starts, pauses and ends it; going offline and reconnecting; doubles, automatic doubles, draw offers and resigning; online and Pass-and-play. Add the wording it needs, and list open questions at the end of the section.
3. Tell Alasdair it is ready. Don’t draw frames on the canvas and don’t change the design system.

**What happens next**

1. Alasdair answers the open questions and sets Status to Approved or Rejected.
2. Design draws the feature on its own canvas page, named after the feature; updates the design system and this doc’s design sections; and re-exports the reference images.
3. Once Alasdair has reviewed it, design moves the frames into Scoresheet screens and gives the versions of all three documents to pull.
4. Engineering pulls all three at those versions and builds.

**Rules**

- Only Alasdair changes Status. Never delete a row: rejected rows stay as a record.
- Don’t rewrite or remove anything already approved. To change it, add a new row that says what changes, marked Proposed.
- Scoresheet screens holds approved screens only: every frame on it is exported as a reference image. Proposals go on their own page.
- Never edit the files in the repo’s design/ folder. They are overwritten at the next pull.
- All wording is proposed copy until its row is approved.
- If anything here is unclear, stop and ask Alasdair.

## Overview

This handoff specifies the Scoresheet design of Chess Up to 11 for portrait phones on iOS and Android, so both native teams can build it from the same written spec without looking at each other’s app.

The references it describes:

- Design canvas. Build from two pages: Scoresheet screens and Prototype (scripted states; press Play). Scoresheet screens holds rows 1–6 on the reference phone, the name sheet 1.9 and About 5.7; row 7, iOS at the largest text size; 8, online matches (built later); 9, other phone heights; 10, Android at 200% text; 11, states the app already has; 12, the specs for Home, the screens outside a game, the board marks, the artwork, the clock and the move arrows. Cube in play still shows the cube’s model, but its band below the board is superseded. The other pages record earlier explorations.
- Design system: tokens (each type style with its platform text style), 17 components, the guide, the lockup, the iOS and Android launch and icon artwork, the brand marks and the 12 pieces.
- Reference images: the design system’s Screens group holds a PNG of every Scoresheet screens frame at 2×, named by screen number (2.1-your-move.png), for comparing builds against.

Two principles carry the design:

1. **The board never moves.** Within a mode it sits at the same height on every game screen. A prompt changes what the bands above and below it say, never where the board is.
2. **The cube is a piece you handle.** It sits on its owner’s strip. You offer it by sending it into the centre of the board, and the other player answers with buttons or with the cube itself.

The annotated references and the prototype illustrate this spec; they add no requirements of their own. Where they differ, this document wins.

**Round-three pages** on Scoresheet screens, and where this document specifies each:

| Page | Frames | Specified in |
| --- | --- | --- |
| 5.7 About | About, from More | State table (5.7); Assets, fonts and licences |
| Row 7: iOS at the largest text size (AX5) | 7.1 Your move · 7.2 White doubles to 8 · 7.3 Pass-and-play: White answers · 7.4 Automatic double · 7.5 More · 7.6 Home · 7.7 White offered a draw and you’re in check · 7.8 Looking back one move | Layout specification: Largest text sizes; Design values: Text sizes |
| Row 8: online matches (built later) | 8.1–8.9 | Online matches; Behaviour changes and decisions (feature Online matches) |
| Row 9: other phone heights | 9.1–9.3 on 375 × 667: your move, White doubles to 8, automatic double · 9.4–9.5 on 430 × 932: your move, White doubles to 8 · 9.6 on 375 × 667: White offered a draw and you’re in check · 9.7 on 375 × 667: looking back one move | Layout specification: Rules (other widths and heights); Behaviour changes and decisions |
| Row 10: Android at 200% text | 10.1 Your move, with the cube’s 48 dp touch area · 10.2 White doubles to 8 · 10.3 Pass-and-play: White answers · 10.4 Automatic double · 10.5 Home · 10.6 White offered a draw and you’re in check · 10.7 Looking back one move | Layout specification: Largest text sizes; Design values: Text sizes; Native differences |
| Row 11: states the app already has | 11.1–11.11 | State table (11.1–11.11); Design values: Board marks (check, 11.7–11.8) |
| 12.1 Home | Spec sheet | Layout specification: Home |
| 12.2 Screens outside a game | Spec sheet | Layout specification: Screens outside a game |
| 12.3 Board marks | Spec sheet | Design values: Board marks |
| 12.4 Artwork | Every artwork file | Assets, fonts and licences: Artwork files; Native differences (launch screen, app icon) |
| 12.5 The clock | Spec sheet | Layout specification: Rules; Online clocks: Showing the turn |
| 12.6 Previous move and Next move | Spec sheet | Layout specification: Rules and Largest text sizes; Move history |

## Behaviour changes and decisions

These changes alter behaviour, game rules or platform conventions. Feature names the piece of work each row waits on: Redesign (this design), Online draw offers, Match rule at 15, and Online matches (designed now, built later). Alasdair approved sixteen on 17 December and rejected the 500 ms delay; round three’s changes and proposals were approved the same day, with leaving an online match made a forfeit. Game rules among them: draw scoring, how long a draw offer stands, a draw that takes both players to 15, and, in online matches, colours and leaving between games.

Each change has a number. Refer to it as “Change 1”, “Change 2” and so on. New changes take the next number at the bottom of the table.

| No. | Change | Why | What it affects | Feature | Status |
| --- | --- | --- | --- | --- | --- |
| 1 | Online, answers arrive in their own row: the game actions sit right under your strip and pause in place; answers, Retry and the next steps after a game appear at the bottom. Two tap rules, no delay: a touch already down when a control appears doesn’t act on it, and the second tap of a double-tap that began on the screen before is ignored. | Replaces the 500 ms delay: a tap meant for Resign can’t land on a Take or Decline that has just appeared. | Online band layout (94 above, 158 below); input handling on every screen. | Redesign | Approved |
| 2 | At the largest text sizes the game actions stay as full buttons, stacked right under your strip; the headline and the answers follow below them. | Offer draw and Resign stay direct, for screen readers too, and nothing above them changes height, so they never move. | Largest-text layout. | Redesign | Approved |
| 3 | Every drawn game splits the stake: an agreed draw scores like two Stops, half the stake each. | One rule for every draw, simple to explain and to build. | Results; match score, which can end in ½. | Match rule at 15 | Approved |
| 4 | If one draw takes both players to 15 or more, the higher score wins the match; level scores play a next game. | Half-point draws can carry both players past 15 at once. | Match over (6.6), and online matches when they exist. | Match rule at 15 | Approved |
| 5 | An online draw offer stands until the other player answers, moves or doubles, then lapses. It can’t be withdrawn; after a decline or a lapse you can offer again once you’ve moved. | It matches chess: FIDE’s online regulations count a move as rejecting the offer, and play never stalls on a forgotten offer. | Online service; states 3.5–3.10. | Online draw offers | Approved |
| 6 | The launcher label is “Up to 11”; the full name stays in the stores and About. | A label under an icon fits about 10–12 characters; “Chess Up to 11” is 14 and gets cut short. | iOS display name, Android label. | Redesign | Approved |
| 7 | You double with the cube: double-tap it, or drag it onto the board. The Offer double button is removed. | The cube becomes the control; backgammon players read it without instructions. | Game actions row; the current iOS double-response placement and its reserved space; screen-reader actions; haptics. | Redesign | Approved |
| 8 | You answer with the buttons or with the cube: double-tap it or drag it to your strip to take, drag it back to the offerer to decline. | The answer happens on the object being offered. | Gesture handling while a double waits; screen-reader actions. | Redesign | Approved |
| 9 | The cube’s place shows who may double. At the start of an online game each phone shows it on its own player’s strip. The stake ladder and “only White can offer” lines are removed. | Less explaining; the place carries the rule, as in backgammon. | Online rendering per seat; copy. | Redesign | Approved |
| 10 | The board never moves: prompts use fixed bands above and below it, confirmations open over the board, promotion opens on the board. | A board that jumps when a prompt arrives feels wrong at the table. | Every game screen layout; the iOS double-response placement. | Redesign | Approved |
| 11 | Online draws become an offer and an answer (Offer draw). Pass-and-play keeps Agree draw with its confirmation. | Online, the other player has to agree. | Online service (a new request and answer); the online actions row. | Online draw offers | Approved |
| 12 | At the largest text sizes both bands stack below the board. | Keeps the whole board on the first screen and still never moves it. | Layout at accessibility text sizes. | Redesign | Approved |
| 13 | Home uses the app’s own visuals instead of standard native-only visuals. | One identity across platforms. | Home on iOS and Android. | Redesign | Approved |
| 14 | One fixed theme replaces Android dynamic colour. | One identity; heat must mean one thing. | Android theming. | Redesign | Approved |
| 15 | The app is renamed Chess Up to 11, with the CHESS / UP TO 11 wordmark. | The agreed name. | Home, launch screen, stores, launcher label (1.9). | Redesign | Approved |
| 16 | The local Automatic doubles switch moves into More. | Settings live in one place during a game. | Pass-and-play settings; the More sheet (6.9). | Redesign | Approved |
| 17 | Back is each platform’s own: on iOS the system back button with the previous screen’s name, on Android the top app bar’s up arrow; both tinted ink. | People already know it, and the system back gesture does the same thing. | The nav bar on every screen. | Redesign | Approved |
| 18 | Screen readers get a summary of the position, never the moves: “Black to move. White pawn on e4; every other piece on its starting square.” | The app keeps no move history. | The board’s accessibility label. | Redesign | Approved |
| 19 | Offline, nothing is queued: “Moves and offers wait until you reconnect” is removed. | A move or an offer needs the connection. | Offline (5.4). | Redesign | Approved |
| 20 | Help under More holds only About (5.7): the name, the version and the font licences. How the cube works is removed. | About is required for the licences; the cube is learned by using it. | More (5.6, 6.9); About (5.7). | Redesign | Approved |
| 21 | Android touch targets are 48 dp; the cube’s touch area grows to 48, its drawing doesn’t. | Android’s minimum touch target. | Android: game actions, the cube, the app bar. | Redesign | Approved |
| 22 | One haptic: a light impact when a cube gesture acts (a double, a take, a decline by drag). None for buttons, none for a drag let go elsewhere. | Three sources gave different lists; the feedback belongs to the cube. | Cube gestures on both platforms. | Redesign | Approved |
| 23 | Short screens: when the bands don’t fit round the full-width board (375 × 667 at default text), both stack below it as at the largest text sizes, and the screen never scrolls by itself. Tall screens: the band below keeps 158 and the extra height goes above. | Shrinking the board would take squares below the touch minimum; on tall phones the board and actions sit nearer the thumb. | Layout on other phone heights (row 9). | Redesign | Approved |
| 24 | Online matches show each player’s score on their own strip, and “Match to 15” as the title. | The ledger’s 140-high band would move the board on 390 × 844. | Online match screens (row 8). | Online matches | Approved |
| 25 | In an online match, colours swap each game. | Neither player keeps the first move. | Next game (8.6). | Online matches | Approved |
| 26 | Leaving an online match between games forfeits it: the other player wins the match and is told who left. A seat that expires between games counts the same as leaving. Going Home only keeps your seat. | A match can’t wait indefinitely for a player who has gone. | Leave match (8.8, 8.9); Away (8.5). | Online matches | Approved |
| 27 | Answer buttons ignore taps for their first 500 ms on screen. | Not going ahead: the app adds no input delay. | — | — | Rejected |
| 28 | Every online game, standalone or in a match, is timed: each player has 10 minutes a game. A clock runs only on its player’s move, once both have made a first move. Both stop while a double or an automatic double waits; a draw offer doesn’t stop them, and going offline doesn’t either. Running out loses the game at the current stake. Online, the clock takes the turn tag’s place (Online clocks). | Games finish in a known time and pace becomes part of the game. The strip has no room for a clock beside the tag. | Every online game screen with player strips: rows 2 to 5, their largest-text and other-height versions (rows 7, 9 and 10) and the online states in row 11; a new lost-on-time result beside 5.2 and 11.8–11.10; Offline (5.4) and Resume (1.4); online matches when they are built (8.2–8.7); the online game service. Not Pass-and-play. | Online clocks (#214) | Approved |
| 29 | Online draw offers, two changes to the approved rows. You can offer only on your own turn, once a turn. After a decline, you can offer again on your next turn, without having to move first. An offer still stands while play goes on, and there is no Queue move (Online draw offers). | One limit, once a turn, is the simplest rule, and an offer can’t arrive while the other player is making their move. | States 2.3 and 3.5–3.9; the draw-offer announcement; the online game service; Online clocks. Not Pass-and-play. | Online draw offers (#227) | Approved |
| 30 | On a full opponent’s strip online, the words give way first: “Ada is White” becomes “Ada” when it doesn’t fit on one line. If the name still needs more than two lines beside the captures, that strip’s captures hide. Screen readers still hear “Ada is White”. | A name, score, captures, clock and cube don’t all fit. A long name made the strip taller as pieces were taken, which moved the board. | The opponent’s strip on every online game screen, at every text size. Your strip and Pass-and-play don’t change. | Online clocks (#214) | Proposed |
| 31 | At text sizes where a strip’s score, captures and clock don’t all fit on one line, the captures have a line of their own under the score, there from the start of the game. | The images don’t show the score on the strip. With it, the three don’t fit at the largest sizes, and a line that appeared later would move the board. | Online game screens at the largest text sizes (row 7, and row 10 if it needs it): each strip is one line taller than drawn. On 375 × 667 the bottom of the board can start below the first screen. Not Pass-and-play. | Online clocks (#214) | Proposed |
| 32 | Online, two arrow buttons, Previous move and Next move, step the board through the current game’s moves while the game goes on around it. The last move’s two squares are shaded, as already drawn. Screen readers hear the moves too, which online replaces “a summary of the position, never the moves” in Change 18 (Move history). | A player who comes back can see the move they missed, and anyone can look over how the game got here. | Every online screen with a board: rows 2 to 5 and 8, their largest-text and other-height versions (rows 7, 9 and 10) and the online states in row 11; the board marks for the last move and a locked board (12.3); the board’s accessibility label and the Controls rules in Accessibility; the online game service, which starts keeping the moves. Not Pass-and-play. | Move history (#300) | Approved |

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
| Opponent’s strip | 192–240 | 238–286 | Colour, name, captures and material, clock (online) or tag (Pass-and-play), cube place |
| Board frame | 244–634 | 290–680 | 6 ink frame round a 378 board |
| Your strip | 638–686 | 684–732 | As the opponent’s |
| Band below | 686–844 (158) | 732–844 (112) | Online: actions row 694–738, answer row ending at 810. Pass-and-play: one row, actions or answers. 34 safe bottom included |

**Rules**

- The space left after the nav bar and the board group (252 on the reference phone) goes 94 above and 158 below online, so the band below holds two rows; Pass-and-play gives 140 above (with the ledger) and 112 below. On other screens each band is sized for the tallest state it ever holds at the current text size, and online the band below always keeps both rows.
- Online, two fixed rows below the board. The actions row sits 8 under your strip and never moves; while anything waits its actions pause in place. The answer row is bottom-aligned 34 above the screen edge and holds everything that comes to you: answers, Retry, the next steps after a game. The rows never overlap, so nothing new appears where a game action is. After a game only the two move arrows stay in the actions row.
- The actions row online, left to right: Offer draw, Resign, More, then Previous move and Next move joined with no gap (12.6). More is 52 wide and each arrow 44 (48 on Android); Offer draw and Resign share the rest 3 to 2, about 121 and 81 on a 390 screen (116 and 78 on Android); the gaps are 8. On that screen the arrows start at x 290 (282 on Android), and they stay there after a game. In Pass-and-play the row is three equal buttons and no arrows.
- Pass-and-play has one row: the actions sit 8 under your strip and answers replace them, bottom-aligned. A prompt there only ever follows your own tap on the cube or the board.
- The band above is bottom-aligned, 8 above the opponent’s strip. Side margin 12 in both bands and on the strips.
- The board frame runs the full screen width: 6 of ink on every side, a 2 ink rule inside, squares 46.75. Hinge marks 6 × 2 in 50% paper sit on both sides at the board’s middle.
- Strips are 48 high, 4 from the frame. Their last 40 always belong to the cube, empty or not.
- Cube on a strip: 40 square at x 338, 4 below the strip’s top. Cube offered: 36 square centred on the board’s centre (top-left x 177; y 421 online, 467 in Pass-and-play). Clock on a strip, online: 65 × 28 at x 265, 10 below the strip’s top, on both strips; NOT CONFIRMED or AWAY sits 8 to its left. If NOT CONFIRMED and the captures don’t both fit, the captures hide until it goes.
- Confirmation dialog: inset 24 from the screen edges, laid over the dimmed board, its top 104 below the frame’s top.
- More sheet: from the bottom edge, white, 2 ink top rule, over the screen washed in paper at 72%. Its lowest row opens About (5.7).
- Promotion picker: one square wide plus 4, four squares tall from the promotion square, over that file.
- Other widths: the board stays full width less the frame, squares = (screen width − 16) ÷ 8; margins and band rules unchanged. Other heights (row 9): the band below keeps its height and any extra goes to the band above, so on 430 × 932 the bands are 137 above and 158 below and the board, strips and actions sit lower. When the bands don’t fit round the board (375 × 667 at default text leaves 124 for the 252 they need), both stack below it exactly as at the largest text sizes, and the screen scrolls, never by itself: a question shows on the first screen as the dim wash and the offered cube, which can be answered by gesture. The board is never shrunk to fit; its squares would fall below the touch minimum.

**Largest text sizes** (Scoresheet screens row 7, iOS at AX5; row 10, Android at 200%; both 360 × 640)

- When either band’s tallest content no longer fits its band, both bands move below the board: nav bar, opponent’s strip, board, your strip, the two move arrows (online), the game actions, what’s happening, the answers. The screen scrolls; the board is 348 on a 360 screen and never shrinks further.
- The game actions stay as full-width buttons, at least 80 high (85 at AX5), stacked right under your strip: Offer draw, Resign, More online; Agree draw, Resign, More in Pass-and-play. Online the two move arrows come first, as a row of their own right under your strip: two half-width buttons as tall as the others, with triangles 30 wide at AX5 and 17 at 200%. Nothing above them changes height, so they never move and an answer never appears in their place. They pause in place while anything waits.
- A prompt’s headline then starts below the first screen of a 360 × 640 phone; the board’s dim wash and the cube landing in the centre show on it, and screen readers announce the prompt and read the headline first.
- The opponent’s strip always keeps a second 40 line for captures and its tag, so the first capture can’t push the board down. Online, your strip always has that line too, because each clock sits at the right of it. If NOT CONFIRMED doesn’t fit beside the clock, it’s left out: the headline already says it.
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

**Sizes**: tap target 44 minimum (48 dp on Android) · primary button 52 · answer button 64 minimum · frame edge 6 · board 378 · strip 48 · clock 65 × 28 · move arrows 44 each (48 dp on Android), triangle 16 · cube 40 on a strip, 36 in the centre · raised edge 3 · captured piece 22 (16 when more than eight).

**Spacing and edges**: 4, 8, 12, 16, 20, 24, 32; safe bottom 34. Borders 1, 1.5, 2; corners 2 on controls and the cube, square elsewhere. No shadows, gradients or blur: the only hard edges are the cube’s raised edge and its 3 paper halo in the centre.

**Board marks** (Scoresheet screens 12.3): all ink, never colour. Values at the reference board, squares 46.75; percentages scale with the square, rules don’t.

- Selected piece: an inset 3 ink ring round the square.
- Legal move: a dot 28% of the square, ink at 55%. Legal capture: a ring inset 5%, 3 wide, ink at 55%.
- Last move: both squares washed with ink at 10%, whoever moved. Online only. Castling washes the king’s two squares; the opening position has none.
- Unconfirmed move: a 2 dashed ink square inset 3, and NOT CONFIRMED on the strip.
- Check: the king’s square hatched at 135°, 2 lines of ink at 45% every 7, with a 2 inset ink rule; CHECK is the caption under the headline (11.7). A mated king keeps the hatch on the result (11.8).
- Locked board: paper at 30% over the whole board. The same wash shows while a player looks back at an earlier move.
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
| A single tap | Any time | Nothing. While you look back at an earlier move, it returns the board to the latest position |

Every gesture has a button or a screen-reader action that does the same (Accessibility).

## State table

The numbers match the Scoresheet screens page; online you play Black and your seat stays at the bottom. Back always goes up one level and never answers, resigns or cancels anything. Every online screen with a board also has Previous move and Next move; the table names them only where they change what a screen does.

| # | Screen | Shown when | Cube | What you can do → result |
| --- | --- | --- | --- | --- |
| 1.1 | Launch | Cold start | — | Opens Home |
| 1.2 | Home | Fresh launch; Back from a mode | — | The lockup over the modes (12.1) · Pass-and-play → saved match or a fresh board · Online play → 1.3, or 1.4 when you hold a seat |
| 1.3 | Join | Online play, no seat | — | Join game → 1.5 |
| 1.4 | Resume | Online play, seat held | — | Resume game → the screen you left, a waiting answer included · on your turn it says “Your move, and your clock is running.” |
| 1.5 | Joining | Join game tapped | — | Waits → 1.6 seated, 1.7 no answer, 1.8 refused |
| 1.6 | Waiting for an opponent | Seated, no opponent | — | Cancel waiting → seat given up, Home · Back keeps the seat |
| 1.7 | Join not confirmed | No answer from the service | — | Retry → the same request; never a second seat |
| 1.8 | Couldn’t join | The service refused; shows its own reason | — | Try again → 1.5 · Home |
| 2.1 | Your move | Your turn | On your strip, live when yours or free | Double-tap or drag the cube → 3.1 · tap a piece → 2.2 · Offer draw → 3.5 · Resign → 5.1 · More → 5.6 · Previous move → 2.8 |
| 2.2 | Piece selected | A piece with legal moves tapped | As 2.1 | Tap a destination → 2.4 · tap the piece again → 2.1 |
| 2.3 | Opponent’s move | Their turn | Flat | Offer draw paused until your turn · Resign · More |
| 2.4 | Sending your move | Move made | Flat | Actions paused → 2.3 when confirmed, 2.5 when not |
| 2.5 | Move not sent | No confirmation | Flat | Retry, in the answer row → 2.4 with the same move; actions paused |
| 2.6 | Promotion | A pawn reaches the last rank | Flat | Pick on the board → 2.4 · Cancel, in the answer row → pawn back, 2.1 |
| 2.7 | First moves | A new game, until both players have made their first move | As 2.1 or 2.3 | As 2.1 or 2.3, with both clocks stopped at 10:00. When the other player has already moved, the caption is CLOCKS START AFTER YOUR FIRST MOVE; the player who moves first sees no caption about clocks |
| 2.8 | Looking back | Previous move tapped, on your turn | Flat | The board is paler and one or more moves back; everything else is as 2.1, and your clock runs. Next move is filled · Previous move and Next move step one move · a quick tap that isn’t on a button, or Next move from one move back → 2.1 |
| 2.9 | Back at the opening position | Previous move, as far back as it goes | Flat | As 2.8, with Previous move paused and no last-move squares |
| 2.10 | Looking back on their turn | Previous move tapped, on their turn | Flat | As 2.3 with an earlier position. When they move, the headline and clocks change and the board stays where it is → 2.8; a double → 3.2, with the board back at the latest position |
| 2.11 | Where a tap returns | As 2.8. The green areas show where; they aren’t part of the screen | Flat | A quick tap in green → the latest position, and nothing else. Buttons do their own job; a paused button does nothing |
| 3.1 | You doubled, waiting | You doubled | Centre, dashed, next stake | Actions paused, More live → 3.4 if taken, 5.2 if declined |
| 3.2 | Answer a double | Opponent doubled | Centre, dashed, live for you | Actions paused in place; Take or cube gesture → 3.3 · Decline or drag back → result, you lose the old stake |
| 3.3 | You took | You took | Your strip, new stake | Opponent still moves → 2.3 |
| 3.4 | They took | Your double taken | Their strip, new stake | You move → 2.1 |
| 3.5 | You offered a draw | Offer draw tapped on your move | Yours, flat while your offer stands | Offer draw reads Draw offered, paused · move as usual → 3.6 · White accepts → 3.10 · declines before you move → 3.11 · Resign stays live |
| 3.6 | Your offer stands | Their move with your offer open | Unchanged | White accepts → 3.10 · declines → 3.8 · moves instead → 3.9, or 3.12 if that gives check · doubles instead → 3.2 |
| 3.7 | Answer a draw offer | Opponent offered and it’s your move | Unchanged, live if yours | Accept draw → 3.10 · Decline draw → play on · a move or a double declines it. Board stays live; Offer draw paused |
| 3.8 | Draw declined | Your offer declined after you moved | Unchanged | Play on; Offer draw paused until your next turn |
| 3.9 | Declined by their move | They moved instead of answering | As 2.1 | As 2.1, with DRAW DECLINED. as the caption until your next move; Offer draw is live again |
| 3.10 | Draw agreed | An offer accepted | Final stake | Game over: each gets half the stake · Join another game · Home |
| 3.11 | Declined before you moved | They declined and it’s still your move | Live again if yours or free | As 2.1, with DRAW DECLINED. as the caption; Offer draw paused until your next turn |
| 3.12 | Declined by a move that gives check | They moved instead of answering, and you’re in check | As 2.1 | As 3.9, with CHECK · DRAW DECLINED. as the caption; the king’s square hatched |
| 3.13 | Answer before they move | Opponent offered and hasn’t moved yet | Flat | Accept draw → 3.10 · Decline draw → 2.3 · they move → 3.7, or 3.14 if that gives check |
| 3.14 | Answer a draw offer in check | Opponent offered, then gave check | As 3.7 | As 3.7, with YOUR MOVE · CHECK as the caption; the king’s square hatched |
| 3.15 | Promotion with an offer open | Your pawn reaches the last rank while their offer stands | Flat | Pick on the board → 2.4, which declines the offer · Cancel, in the answer row → 3.7, or 3.14 if in check |
| 3.16 | A draw offer while you look back | The other player offers a draw while an earlier position shows | Flat | As 3.7, but the board stays on the earlier position · Accept draw and Decline draw work as usual · a quick tap that isn’t on a button → 3.7 |
| 4.1 | Automatic double | A milestone is reached (always on online) | Ringed where it sits | Continue or Stop, privately → 4.2 |
| 4.2 | After you answer | Your choice is in | Ringed | Actions paused; names only your choice → 4.3, 4.4 or 4.5 when both are in |
| 4.3 | Both continued | Both chose Continue | Doubled in place | Play on; who may double is unchanged |
| 4.4 | One stopped | One Continue, one Stop | Final stake | Game over: the one who continued wins the old stake · Join another game · Home |
| 4.5 | Both stopped | Both chose Stop | Final stake | Game over, a draw: each gets half the old stake · Join another game · Home |
| 5.1 | Confirm resign | Resign tapped | Flat | Dialog over the board: Resign → result · Keep playing → back. The arrows behind it are paused; Keep playing goes back to the position that was showing |
| 5.2 | Result: double declined | Your double declined | Final stake | Join another game · Home |
| 5.3 | Loading | Opening a saved game | — | Paused until the position is confirmed |
| 5.4 | Offline | Connection lost | Flat | Retry now, in the answer row; last confirmed position shown; nothing is queued · a running clock keeps counting; when it’s yours, the reason line is “Your clock is still running.” · at 0:00 → 5.8 |
| 5.5 | Game unavailable | The game ended or was closed | — | Join another game · Home |
| 5.6 | More | More tapped | Unchanged | Automatic doubles: always on online · About → 5.7 · Done or Back closes |
| 5.7 | About | About, from More | — | The lockup at 160, VERSION 1.0 (1), and a row per font with its licence (SIL Open Font License 1.1 and the copyright line); a row opens the full licence text · Back → More |
| 5.8 | Offline at 0:00 | The running clock reaches 0:00 while offline | Flat | As 5.4, with “The result comes when you reconnect.” and that clock outlined at 0:00. On reconnecting → 11.12, 11.13 or whatever result the game service gives |
| 5.9 | Offline, looking back | Previous move tapped while offline | Flat | As 5.4 with an earlier position; both arrows work with the moves already on the phone |
| 5.10 | Game over, looking back | Previous move tapped after a game | Final stake | The result stays above the board; the arrows are the only game actions left and work until the next game starts · a quick tap that isn’t on a button → the final position |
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
| 11.12 | Result: you ran out of time | Your clock reached 0:00 | Final stake | “White wins 4 points” · “You ran out of time.”; both clocks plain, at their final times · Join another game · Home |
| 11.13 | Result: they ran out of time | Their clock reached 0:00 | Final stake | “You win 4 points” · “White ran out of time.”; as 11.12 |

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
| 8.10 | Later in a game | Your turn, with captures on both strips | As 8.2; score, captures and clock on each strip |

## Online draw offers

Play goes on while an online draw offer stands (feature #227, Proposed). The criteria are online-game#C35, C36, C39, C46, C51, C52, C54–C58, C72 and C73 on #227’s branch.

**Offering**

- The player to move can offer a draw once a turn. It sends at once, with no confirmation.
- They then move as usual, and their move leaves the offer open. No move is queued.
- The offer can’t be withdrawn and has no time limit.
- While their offer is open they can resign at any time, on either player’s turn, but can’t double, and Offer draw is paused for both players.

**Answering**

- The other player can accept or decline at any time while the offer is open, before or after the offerer moves.
- Moving or doubling also declines it.
- Accepting ends the game on the current board, with half the stake each. It counts even if the offerer’s move arrived just before it, unless that move ended the game.
- If the offerer moves just as the other player declines, the move still counts.

**What closes an offer**

- If a move triggers an automatic double, the offer closes and only the automatic double is shown.
- Checkmate, any other end of the game, or leaving the match closes the offer, and that result stands.
- Going offline or closing the app leaves it open.
- The clock of the player to move keeps running while an offer is open (decided by Alasdair; Online clocks changes to match in #214).

**Wording**

- Offerer: “You offered a draw” under the turn headline, before and after they move.
- Other player: “White offered a draw.”, with the turn under it; Accept draw, “Draw: 2 points each”; Decline draw, “Play on”.
- Offerer, however it was declined: “Draw declined.” until their next move.

Draw offers are in every online game: standalone games and online matches (decided by Alasdair, 21 December). Pass-and-play keeps Agree draw.

**Open questions**

- For Design: how does the band show an offer together with whose turn it is and Check, and “Draw declined.” together with Check or a double to answer? Answered (Design): for the player answering, the offer is the headline and the turn is the caption: “White offered a draw.”, then “Your move”, or “Your move · Check” when in check. For the offerer, the turn is the headline and the caption is “You offered a draw”, then “Draw declined.” once it’s declined; when in check, Check comes first: “Check · Draw declined.” A double or automatic double to answer replaces the whole message, with no draw message, because it needs an answer first. The checked king’s square is hatched throughout.
- For Design: how does promotion’s Cancel share the answer row with Accept draw and Decline draw? Answered (Design): Cancel replaces Accept draw and Decline draw while the piece is being chosen. Cancelling brings them back, with the offer still open. Choosing a piece plays the move, which declines the offer.

## Online clocks

Every online game, standalone or in a match, gives each player 10 minutes on a clock (feature #214, Proposed). The online game service keeps the clocks; a phone only shows them. The criteria are online-game#C39 and C64–C71 on #214’s branch. C65, C66 and C69 there still have the old draw rule; they change to match once this section is approved.

**Starts, runs and stops**

- Every game, standalone or in a match to any target, starts both clocks at 10:00. No time is added per move, and none carries into the next game.
- No clock runs until both players have made their first move. Then only the clock of the player to move runs: a confirmed move stops the mover’s clock and starts the other’s. Accepted limitation, to change later: a player who never makes a first move holds the game indefinitely.
- Both clocks stop while a double or an automatic double waits for an answer. When play goes on, the clock of the player to move runs again from where it stopped. Accepted limitation, for now: a player can take as long as they like to answer a double or an automatic double.
- A draw offer doesn’t stop the clocks. While one is open, the clock of the player to move keeps running: the offerer’s until they move, then the other player’s. Tapping Decline draw changes neither clock; a move or a double that declines the offer works as it always does.
- No clock runs between games, or once a standalone game or a match is over. A finished board shows both clocks at their final values.

**Running out of time**

- When the running clock reaches zero, that player loses the game at the current stake, whatever material the opponent has left (on purpose, for now: in standard chess it would be a draw if the opponent couldn’t checkmate). A match then goes on, or ends, as after any other result.
- The service’s time decides. A move, double, draw offer, answer to a draw offer or resignation that reaches the service after zero isn’t applied, whichever player sent it: the game is lost on time instead. Network delay counts against the player to move.
- If time runs out while a draw offer is open, the player to move loses on time as usual, whoever made the offer. The offer closes, and both phones show the loss on time, without “Draw declined.” (Decided by Alasdair.)
- An acceptance that reaches the service before zero is a draw, even if a phone already shows 0:00. One that reaches it after zero is too late, and the loss on time stands: a player who accepts just after their own clock hits zero loses, and one who accepts just after the other player’s clock hits zero wins. (Decided by Alasdair.)
- Time can’t run out while a double or an automatic double waits: both clocks are stopped. If the move that would trigger an automatic double reaches the service after zero, the game is lost on time and no automatic double follows.
- Resigning scores as before, whatever time is left. Leave match concedes the match whatever the clocks show.

**Offline and reconnecting**

- Going offline, leaving the app, locking the phone or signing out never pauses a clock: the service’s clock keeps running.
- While offline or checking, the phone keeps counting the running clock down from the last confirmed time, beside the existing Last confirmed position state; there’s no PAUSED tag (decided by Alasdair, 21 December). At 0:00 it stops and waits for the service; it never shows a result on its own.
- On reconnecting, the phone shows the service’s times, which may differ a little from its own count. If the player ran out while away, the phone opens on the finished game with the loss on time.

**Showing the turn**

- Online, the clock replaces the YOUR MOVE and TO MOVE tags: the clock of the player to move is marked and the other’s isn’t, also while no clock runs (before both first moves, and while a double or an automatic double waits). While a draw offer is open, the mark stays with the player to move, whoever has to answer. On a finished board neither is marked. NOT CONFIRMED stays; PAUSED goes, because offline the clock is still running (decided by Alasdair, 21 December). The mark (12.5): filled while the clock runs, outlined while it’s stopped; an unmarked clock is plain.
- No sound, haptic or colour change for low time. Screen readers announce once, when your own clock reaches 1 minute left (lowTime); nothing for the opponent’s clock.

**Pass-and-play**

- No clock. Its tags and rules don’t change.

**Wording (proposed copy)**

| Key | Text | Where |
| --- | --- | --- |
| clock | {minutes}:{seconds} | Each player’s strip: minutes without a leading zero, seconds as two digits (10:00, 4:07, 0:00); no tenths |
| clockLabel | Your clock, {minutes} minutes {seconds} seconds left / {side}’s clock, {minutes} minutes {seconds} seconds left | Screen readers, read when the clock is focused and never announced as it ticks; “minute” and “second” for one; a part that is zero is left out: “Your clock, 10 minutes left” |
| reason | {side} ran out of time. / You ran out of time. | Reason line on the finished board |
| lowTime | 1 minute left on your clock. | Screen readers only, announced once per game when your own running clock reaches 1:00 |
| firstMove | Clocks start after your first move | Caption on your first move, once the other player has made theirs (2.7) |
| offline | Your clock is still running. | Reason line while offline, when your clock is running (5.4) |
| offlineZero | The result comes when you reconnect. | Reason line while offline, once the running clock is at 0:00 (5.8) |
| resume | Your move, and your clock is running. | Resume, on your turn, when your clock is running (1.4) |

**Open questions**

1. Offline: keep counting the running clock down while offline (proposed above), or freeze it at the last confirmed time until the phone reconnects? Answered: keep counting. It follows from Alasdair’s decisions on #214: the service’s clock never pauses, and a phone at 0:00 waits for the service. A frozen clock would show more time than is left.
2. Stalling: both clocks stop while a double or an automatic double waits, so a player can take as long as they like to answer one. Add a time limit on answering (for example 10 seconds) in this feature, or leave it as a follow-up after the playtest? Answered (Alasdair): a follow-up after the playtest; stalling on a double or an automatic double is an accepted limitation for now. Draw offers aren’t part of this: they don’t stop the clocks.
3. Doubles: instead of stopping both clocks while a double waits, run the answering player’s clock, and at an automatic double run each player’s clock until they have chosen. That answers question 2 without a separate time limit: no one can stall. Answered (Alasdair): not in this feature; see question 2. It stays an option for the follow-up.
4. Screen readers: with no announcement for low time, a VoiceOver or TalkBack player learns their time only by focusing the clock. Announce it once at 1 minute left, and once at 10 seconds? Answered (Alasdair): once, when your own clock reaches 1 minute left (lowTime). Nothing at 10 seconds, and nothing for the opponent’s clock.

## Move history

In an online game, a player can step the board back and forward through the moves while the game goes on (feature Move history, Approved). The latest position is the one after the last confirmed move; looking back means viewing any earlier one. The ticket number and the criteria follow with the spec.

**The last move**

- The two squares of the last confirmed move are shaded, whoever made it, with the last-move mark in Design values. The approved screens already draw it; neither app does yet.
- Castling shades the king’s two squares. The opening position has no shading.

**Stepping**

- Two arrow buttons near the board, Previous move and Next move, each step one move. Previous move goes as far back as the opening position.
- Only the current game’s moves are there. A finished game can be stepped through until the next one starts.
- Every tap acts at once and never waits for a piece to finish sliding, so a player can tap quickly through many moves.
- Pieces slide in both directions with the timing of a move. With Reduce Motion they appear on their squares.

**While looking back**

- Only the board goes back: its pieces, the last-move shading and the check mark. The headline, clocks, cube, captures, score and buttons stay current.
- The board has the locked-board wash and Next move is active. No words say that the player is looking back.
- Pieces and the cube are paused: a player moves and doubles only from the latest position. Offer draw, Resign, More, Accept draw and Decline draw work as usual.
- When the other player moves or offers a draw, the board stays where it is. The headline and clocks change as usual, so a player can see “Your move” with their clock running before they have seen the move.

**Returning to the latest position**

- Next move steps there, one move at a time. At the latest position it is paused.
- While looking back, a quick tap anywhere that isn’t a button returns to the latest position: the board, the pieces, the paused cube, the strips, the headline or empty space (decided by Alasdair, 23 December). That tap only returns: it doesn’t select or move a piece, or double. Buttons do their own job, and a paused button still does nothing. A drag, a scroll or a long press doesn’t return. Screen readers get the same as an action on the board, “Go to latest position”.
- The board returns by itself when a double or an automatic double arrives, and when the game or match ends in any way.
- It also returns whenever the player comes back to the board: after leaving the screen, switching apps, or closing and reopening the app. Where they were looking isn’t saved.

**When Previous move is paused**

- At the opening position, while a promotion piece is being chosen, while the player’s own move or double is unconfirmed, and while a double or an automatic double waits.
- Offline, both buttons work with the moves already on the phone.
- Stepping back clears a selected piece.

**Screen readers**

- Each step reads the last move of the position it lands on, then “Latest position.” when it gets there.
- The board’s summary describes the position shown and includes its last move.
- What is announced when the other player moves doesn’t change.

**Online game service**

- It keeps the current game’s moves and sends them to both phones. They go when the next game starts.

**Pass-and-play**

- Nothing changes: no buttons, no last-move shading, and screen readers still hear only the position.

**Left out on purpose**

- A list of moves or chess notation, a button that jumps to the latest position, and earlier games in the match.

**Wording (proposed copy)**

| Key | Text | Where |
| --- | --- | --- |
| previousMove | Previous move | Screen-reader name of the left arrow button |
| nextMove | Next move | Screen-reader name of the right arrow button |
| moveShown | {side} {piece}, {from} to {to}. | Screen readers, on each step: “White knight, g1 to f3.” The squares are the two that are shaded |
| openingPosition | Opening position. | Screen readers, on stepping back to the start, where there is no move to read |
| latestPosition | Latest position. | Screen readers, after moveShown, on stepping forward to the latest position |
| lastMove | Last move: {side} {piece}, {from} to {to}. | Screen readers, in the board’s summary; left out at the opening position |

**Open questions**

1. For Design: where do the two arrows go? They should be near the board, never move it, and never sit where an answer appears. Space is already tight: at 390 × 844 both apps stack the bands below the board today (#239). They also need a place at 375 × 667 (row 9) and at the largest text sizes (rows 7 and 10). Answered (Design): at the right end of the actions row, as a joined pair after More: Offer draw · Resign · More · Previous move | Next move. That row already sits right under your strip in every layout, including the stacked one (#239) and 375 × 667, so nothing moves and no answer ever appears there. Each arrow is 44 wide (48 on Android), More is 52, Offer draw and Resign share the rest 3 to 2, and the gaps are 8. This fits at 390, 375 and 360 wide with today’s labels, Draw offered included. At the largest text sizes the pair is a row of its own, two half-width buttons right under your strip, above Offer draw. On a finished game the other three actions go and the pair stays in the same place.
2. For Design: how do the arrows look different from the arrow that leaves the board, which also points left at the top of the same screen? Answered (Design): by shape, box and place. They are solid triangles in bordered buttons, side by side below the board; the way out is a thin line arrow or chevron with a word beside it and no box, at the top. While the player is looking back, Next move is filled ink, so the way forward stands out. When paused, an arrow is dashed like every other paused action.

## Motion and feedback

Motion is limited to the cube travelling and pieces sliding; nothing pulses or loops, and every cue also shows without motion. The only thing that counts down is a clock: its digits change in place once a second, with no animation.

| Trigger | Motion | Timing | Reduce Motion | Feedback |
| --- | --- | --- | --- | --- |
| A move | The piece slides to its square, also when stepping back or forward through earlier moves | 120 ms, ease-out | Appears on its square | — |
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
- Double-tap: two taps within 360 ms, moving less than 6 points. A single tap on the cube does nothing, except that while you look back at an earlier move it returns the board to the latest position. That tap never counts as the first half of a double-tap, so it can’t lead to a double.
- Drag: starts after 6 points of movement. Over the board means anywhere inside the board frame; to a strip means released within 24 points of it.
- Nothing new under a finger, by layout: online, anything that comes to you appears in the answer row, never where a game action is (Layout specification).
- A touch already down when a control appears doesn’t act on that control when it lifts. Both platforms’ standard buttons behave this way; keep it for custom controls.
- The second tap of a double-tap stays with the first: a tap within 360 ms and 24 points of a tap on a control that has since gone is ignored. This protects 6.3 → 6.4, where Black’s Continue and Stop appear straight after White answers, in the same place. A first tap on a new screen always counts.
- While a double or an automatic double waits, the other game actions pause in place; Back and More still work. A draw offer pauses only Offer draw.

## Accessibility

Every consequential action has a button, every cue shows without colour or motion, and a screen reader hears each prompt once, with nothing that discloses a private answer.

**Reading order** on a game screen: headline and its eyebrow, caption or reason → opponent’s strip → board → your strip → the actions, with the two move arrows in the order they appear, or answers. At the largest text sizes the headline sits below the board visually but keeps its place first in the reading order.

**Announcements and focus**

- A new prompt is announced once as it arrives, with its choices: “White doubles to 8. Take: play for 8. Decline: lose 4.” Focus moves to the headline.
- A draw offer: “White offered a draw. Your move. Accept draw: 2 points each. Decline draw: play on. A move or a double also declines it.” The turn is read as it stands: “White to move.” before they move, “Your move. Check.” in check. Focus stays where it was, because play goes on.
- After you answer, the new headline is announced. In an automatic double, “Waiting for White. You chose Continue.” names only your choice; both answers are announced together once both are in. In Pass-and-play, Black’s prompt is announced exactly as White’s was, so nothing hints at White’s answer.
- A half point reads as “half”: “White nine and a half.”
- The More sheet takes focus on its title; Done and Back close it and return focus to More. The Automatic doubles switch is a switch with its name and state.
- Unconfirmed, not sent, offline and refused states are each announced once as a status. Check is read with the headline: “Your move. Check.”

**Controls**

- The cube is a button labelled with its stake and owner: “Doubling cube at 8, on your side.” or “on White’s side.” online; “on White’s side” or “on Black’s side” in Pass-and-play; “Doubling cube at 8, in the middle of the board, offered.” when centred. Its actions are Offer double when it’s live, and Take and Decline while you answer. Activating it (VoiceOver or TalkBack double-tap, a switch, a keyboard) offers the double or takes, the same as the gesture.
- Take and Decline, Continue and Stop always exist as buttons; gestures are a shortcut, never the only way.
- The board is one element with a summary of the position it shows: “Board, Black at the bottom. White to move. Pawns on e4 and e5; every other piece on its starting square.” Online the summary ends with the last move, “Last move: Black pawn, e7 to e5.”, and while a player looks back the board has the action “Go to latest position”. In Pass-and-play it never names a move. Then one element per square: “e7, black pawn”, “e5, empty, legal move”, “e8, black king, in check”.
- Touch targets are 44 or larger on iOS and 48 dp or larger on Android. The cube on a strip is drawn at 40; its touch area is 44 (48 dp), centred, and nothing changes visually.

**Cues beyond colour**: offered = dashed border; live = raised edge; automatic double = second ring; stake = numeral plus six ticks; paused = dashed border and grey label; unconfirmed = dashed square and NOT CONFIRMED; clock = filled while it runs, outlined when it’s that player’s turn and it’s stopped, plain otherwise; looking back = Next move filled, the board paler and the cube flat.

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
| Move arrows, Previous move and Next move | Drawn in code: a solid triangle, 16 wide (12.6) | — | — |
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
