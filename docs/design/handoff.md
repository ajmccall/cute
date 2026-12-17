# Chess Up to 11 — design handoff

2026-12-17 · @Alasdair McCall

## Overview

This handoff specifies the Scoresheet design of Chess Up to 11 for portrait phones on iOS and Android, so both native teams can build it from the same written spec without looking at each other’s app.

The references it describes:

- Design canvas. Build from two pages: Scoresheet screens (44 screens, the name sheet 1.9, and 5 at the largest text size in row 7) and Prototype (scripted states; press Play). Cube in play still shows the cube’s model, but its band below the board is superseded. The other pages record earlier explorations.
- Design system: tokens, 16 components, the guide, the brand marks and the 12 pieces.

Two principles carry the design:

1. **The board never moves.** Within a mode it sits at the same height on every game screen. A prompt changes what the bands above and below it say, never where the board is.
2. **The cube is a piece you handle.** It sits on its owner’s strip. You offer it by sending it into the centre of the board, and the other player answers with buttons or with the cube itself.

The annotated references and the prototype illustrate this spec; they add no requirements of their own. Where they differ, this document wins.

## Behaviour changes and decisions

These changes alter behaviour, game rules or platform conventions. Alasdair approved sixteen on 17 December and rejected the 500 ms delay. Three change game rules: draw scoring, how long a draw offer stands, and a draw that takes both players to 15.

| Change | Why | What it affects | Status |
| --- | --- | --- | --- |
| Online, answers arrive in their own row: the game actions sit right under your strip and pause in place; answers, Retry and the next steps after a game appear at the bottom. Two tap rules, no delay: a touch already down when a control appears doesn’t act on it, and the second tap of a double-tap that began on the screen before is ignored. | Replaces the 500 ms delay: a tap meant for Resign can’t land on a Take or Decline that has just appeared. | Online band layout (94 above, 158 below); input handling on every screen. | Approved |
| At the largest text sizes the game actions stay as full buttons, stacked right under your strip; the headline and the answers follow below them. | Offer draw and Resign stay direct, for screen readers too, and nothing above them changes height, so they never move. | Largest-text layout. | Approved |
| Every drawn game splits the stake: an agreed draw scores like two Stops, half the stake each. | One rule for every draw, simple to explain and to build. | Results; match score, which can end in ½. | Approved |
| If one draw takes both players to 15 or more, the higher score wins the match; level scores play a next game. | Half-point draws can carry both players past 15 at once. | Match over (6.6); the service’s match rules. | Approved |
| An online draw offer stands until the other player answers, moves or doubles, then lapses. It can’t be withdrawn; after a decline or a lapse you can offer again once you’ve moved. | It matches chess: FIDE’s online regulations count a move as rejecting the offer, and play never stalls on a forgotten offer. | Online service; states 3.5–3.10. | Approved |
| The launcher label is “Up to 11”; the full name stays in the stores and About. | A label under an icon fits about 10–12 characters; “Chess Up to 11” is 14 and gets cut short. | iOS display name, Android label. | Approved |
| You double with the cube: double-tap it, or drag it onto the board. The Offer double button is removed. | The cube becomes the control; backgammon players read it without instructions. | Game actions row; the current iOS double-response placement and its reserved space; screen-reader actions; haptics. | Approved |
| You answer with the buttons or with the cube: double-tap it or drag it to your strip to take, drag it back to the offerer to decline. | The answer happens on the object being offered. | Gesture handling while a double waits; screen-reader actions. | Approved |
| The cube’s place shows who may double. At the start of an online game each phone shows it on its own player’s strip. The stake ladder and “only White can offer” lines are removed. | Less explaining; the place carries the rule, as in backgammon. | Online rendering per seat; copy. | Approved |
| The board never moves: prompts use fixed bands above and below it, confirmations open over the board, promotion opens on the board. | A board that jumps when a prompt arrives feels wrong at the table. | Every game screen layout; the iOS double-response placement. | Approved |
| Online draws become an offer and an answer (Offer draw). Pass-and-play keeps Agree draw with its confirmation. | Online, the other player has to agree. | Online service (a new request and answer); the online actions row. | Approved |
| At the largest text sizes both bands stack below the board. | Keeps the whole board on the first screen and still never moves it. | Layout at accessibility text sizes. | Approved |
| Home uses the app’s own visuals instead of standard native-only visuals. | One identity across platforms. | Home on iOS and Android. | Approved |
| One fixed theme replaces Android dynamic colour. | One identity; heat must mean one thing. | Android theming. | Approved |
| The app is renamed Chess Up to 11, with the CHESS / UP TO 11 wordmark. | The agreed name. | Home, launch screen, stores, launcher label (1.9). | Approved |
| The local Automatic doubles switch moves into More. | Settings live in one place during a game. | Pass-and-play settings; the More sheet (6.9). | Approved |
| Answer buttons ignore taps for their first 500 ms on screen. | Not going ahead: the app adds no input delay. | — | Rejected |

Source for the draw-offer rule: [FIDE Online Chess Regulations, Article 5.3](https://handbook.fide.com/chapter/OnlineChessRegulations).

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
- Strips are 48 high, 4 from the frame. Their last 40 always belong to the cube, empty or not.
- Cube on a strip: 40 square at x 338, 4 below the strip’s top. Cube offered: 36 square centred on the board’s centre (top-left x 177; y 421 online, 467 in Pass-and-play).
- Confirmation dialog: inset 24 from the screen edges, laid over the dimmed board, its top 104 below the frame’s top.
- More sheet: from the bottom edge, white, 2 ink top rule, over the screen washed in paper at 72%. Its lowest rows only open help.
- Promotion picker: one square wide plus 4, four squares tall from the promotion square, over that file.
- Other widths: the board stays full width less the frame, squares = (screen width − 16) ÷ 8; margins and band rules unchanged.

**Largest text sizes** (Scoresheet screens row 7, 360 × 640)

- When either band’s tallest content no longer fits its band, both bands move below the board: nav bar, opponent’s strip, board, your strip, the game actions, what’s happening, the answers. The screen scrolls; the board is 348 on a 360 screen and never shrinks further.
- The game actions stay as full-width buttons, 80 high, stacked right under your strip: Offer draw, Resign, More online; Agree draw, Resign, More in Pass-and-play. Nothing above them changes height, so they never move and an answer never appears in their place. They pause in place while anything waits.
- A prompt’s headline then starts below the first screen of a 360 × 640 phone; the board’s dim wash and the cube landing in the centre show on it, and screen readers announce the prompt and read the headline first.
- The opponent’s strip always keeps a second 40 line for captures and its tag, so the first capture can’t push the board down.
- Reference sizes: headline 50, reason 40, buttons 46, consequences 38, labels 30, cube on a strip 52. Answers stack full width below the headline.
- The nav bar title keeps its standard size, as system bars do.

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
| button | Space Grotesk | 17 / 1.2 / 700 (18 on answers) | Buttons, nav title |
| body | Space Grotesk | 16 / 1.4 / 400 | Join, Home, dialogs |
| body-sm | Space Grotesk | 15 / 1.35 / 400 | Reason line |
| consequence | Space Grotesk | 13 / 1.25 / 400 | Outcome under an answer’s label |
| label | IBM Plex Mono | 12 / 1.2 / 600, 0.06em, uppercase | Strip names, tags, eyebrows, captions |
| label-sm | IBM Plex Mono | 11 / 1.2 / 600, 0.06em, uppercase | Ledger captions |
| number | IBM Plex Mono | 17 / 1.1 / 600 | Match score values |
| cube | IBM Plex Mono | 0.4 × cube size / 0.9 / 600 | Cube numeral |

**Sizes**: tap target 44 minimum · primary button 52 · answer button 64 minimum · frame edge 6 · board 378 · strip 48 · cube 40 on a strip, 36 in the centre · raised edge 3 · captured piece 22 (16 when more than eight).

**Spacing and edges**: 4, 8, 12, 16, 20, 24, 32; safe bottom 34. Borders 1, 1.5, 2; corners 2 on controls and the cube, square elsewhere. No shadows, gradients or blur: the only hard edges are the cube’s raised edge and its 3 paper halo in the centre.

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
| Double-tap the cube | It’s yours or free, on your move, before you move a piece | Doubles to the next stake; the cube goes to the centre |
| Drag it onto the board | As above | As above |
| Release a drag anywhere else | — | The cube returns to its strip; nothing happens |
| Double-tap the centre cube | You’re answering | Take |
| Drag the centre cube to your strip | You’re answering | Take |
| Drag it back to the offerer’s strip | You’re answering | Decline |
| A single tap | Any time | Nothing |

Every gesture has a button or a screen-reader action that does the same (Accessibility).

## State table

The numbers match the Scoresheet screens page; online you play Black and your seat stays at the bottom. Back always goes up one level and never answers, resigns or cancels anything.

| # | Screen | Shown when | Cube | What you can do → result |
| --- | --- | --- | --- | --- |
| 1.1 | Launch | Cold start | — | Opens Home |
| 1.2 | Home | Fresh launch; Back from a mode | — | The CHESS / UP TO 11 wordmark over the modes · Pass-and-play → saved match or a fresh board · Online play → 1.3, or 1.4 when you hold a seat |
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
| 3.5 | You offered a draw | Offer draw tapped on your move | Yours, flat until your next move | Offer draw reads Draw offered, paused · move as usual → 3.6 · White accepts → 3.10 · declines → 3.8 |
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
| 5.4 | Offline | Connection lost | Flat, PAUSED tag | Retry now, in the answer row; last confirmed position shown |
| 5.5 | Game unavailable | The game ended or was closed | — | Join another game · Home |
| 5.6 | More | More tapped | Unchanged | Automatic doubles: always on online · help · Done or Back closes |
| 6.1 | Pass-and-play: to move (scene 2) | Black to move, holds the cube | Black’s strip, live | As 2.1; a move turns the board to the next player · Agree draw (asks first) · More → 6.9 |
| 6.2 | Pass-and-play: answer (scene 3) | Black doubled | Centre; board faces White | Take → board back to Black, cube on White’s strip · Decline → 6.6 when it ends the match |
| 6.3 | Automatic double: White privately | Milestone; board faces White | Ringed | Continue or Stop → 6.4 at once: no handover screen, nothing about White’s answer |
| 6.4 | Automatic double: Black privately | Straight after White answers; board faces Black | Ringed | Looks the same whatever White chose, also after leaving and returning · Continue or Stop → both answers and the result shown together |
| 6.5 | Game over, match goes on | A game ends below 15 | Winner’s strip | Next game · New match (asks first, 6.7) |
| 6.6 | Match over | A player reaches 15; if one draw takes both there, the higher score wins and level scores play a next game | Winner’s strip | New match · Home |
| 6.7 | Confirm new match | New match, from More or after a game | Flat | Start new match · Keep playing |
| 6.8 | Both stopped | Both chose Stop | Final stake | A draw: half the old stake each to the match score (½ each at a stake of 1) · Next game · New match |
| 6.9 | More | More tapped | Unchanged | Automatic doubles switch · New match (asks first) · help · Done or Back closes |

The compact, largest-text versions (row 7) are the same states. In Pass-and-play, a cube either player may use sits on the strip of whoever is to move.

## Motion and feedback

Motion is limited to the cube travelling and pieces sliding; nothing pulses, counts down or loops, and every cue also shows without motion.

| Trigger | Motion | Timing | Reduce Motion | Feedback |
| --- | --- | --- | --- | --- |
| A move | The piece slides to its square | 120 ms, ease-out | Appears on its square | — |
| Double (double-tap) | Cube travels from the strip to the centre; numeral and heat change on arrival | 200 ms, ease; 150 ms crossfade | Fades out (130 ms) and appears in the centre | Light haptic on the second tap |
| Double (drag) | Cube follows the finger; released over the board it settles in the centre | Follows input; 120 ms settle | Settles instantly | Light haptic on release |
| Drag released elsewhere | Cube returns to the strip | 200 ms, ease | Returns instantly | — |
| Take | Cube travels from the centre to the taker’s strip | 200 ms, ease | Fades and appears on the strip | Light haptic |
| Decline | Cube travels back to the offerer’s strip, then the result shows | 200 ms, ease | Fades and appears | — |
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
- Unconfirmed, not sent, offline and refused states are each announced once as a status.

**Controls**

- The cube is a button labelled with its stake and place: “Doubling cube at 8, on your side.” Its actions are Offer double when it’s live, and Take and Decline while you answer. Activating it (VoiceOver or TalkBack double-tap, a switch, a keyboard) offers the double or takes, the same as the gesture.
- Take and Decline, Continue and Stop always exist as buttons; gestures are a shortcut, never the only way.
- The board is one element with a summary (“Board, Black at the bottom. After 1. e4 e5, White to move.”) and one element per square: “e7, black pawn”, “e5, empty, legal move”.
- Touch targets are 44 or larger; the cube on a strip is 40 plus its 4 margin.

**Cues beyond colour**: offered = dashed border; live = raised edge; automatic double = second ring; stake = numeral plus six ticks; paused = dashed border and grey label; unconfirmed = dashed square and NOT CONFIRMED.

**Text size and contrast**: text follows the system size to the largest accessibility size; nothing truncates; the screen scrolls instead. Text contrast is 4.8:1 or more on paper (Design values).

The prototype illustrates these rules but doesn’t establish native screen-reader behaviour; each team verifies it on device.

## Native differences

The screens, values and rules are the same on both platforms; the differences below are where each platform’s own systems carry them.

| Area | iOS | Android |
| --- | --- | --- |
| Back | The nav bar’s back button and the edge swipe | The nav bar’s back button and system back (predictive back where available) |
| Top and bottom insets | Status bar and home indicator safe areas (54 and 34 on the reference phone) | Edge-to-edge with system bar insets; the 34 bottom becomes the gesture or button bar inset |
| Haptic on double and take | Light impact feedback | Confirm haptic constant, with a tick fallback on older versions |
| Reduce Motion | The system Reduce Motion setting | “Remove animations” (animator duration scale 0) |
| Text size | Dynamic Type, including the five accessibility sizes | Font scale, up to 200% on recent versions |
| Cube actions for screen readers | VoiceOver custom actions | TalkBack custom accessibility actions |
| Drag | A pan gesture that yields to the system edge gestures | Pointer input that yields to system gesture insets |
| Theme | Fixed paper theme; ignores Dark Mode | Fixed paper theme; ignores dark theme and dynamic colour (approved) |
| Fonts | Space Grotesk and IBM Plex Mono bundled | Same fonts bundled |
| Confirmations | In-app dialog over the board, not a system alert; full-width sheet at the largest text sizes | Same |
| More | In-app sheet from the bottom edge, not a system action sheet; full screen at the largest text sizes | Same |
| Name under the icon | Display name “Up to 11”; App Store name “Chess Up to 11” | App label “Up to 11”; Play listing title “Chess Up to 11” |
| Launch screen | A launch screen with the mark and wordmark centred on paper (1.1) | The system splash screen: the mark as the icon on a paper background; the wordmark can only be its branding image at the bottom |
| App icon | The 1024 icon; the system rounds the corners | An adaptive icon: the mark on a paper background layer, inside the safe zone |

The brief’s tracked items: the current iOS double-response placement and its reserved space are replaced by the band below the board; Home’s standard native-only visuals and Android dynamic colour are replaced as approved under Behaviour changes and decisions.

## Assets, fonts and licences

Everything ships from the design system as vector source; the only third-party assets are two open-licence font families.

| Asset | Source | Format | Licence |
| --- | --- | --- | --- |
| Space Grotesk, 400–700 | [Space Grotesk project](https://github.com/floriankarsten/space-grotesk) | Bundled font files | SIL Open Font License 1.1 |
| IBM Plex Mono, 400–700 | [IBM Plex](https://www.fontsquirrel.com/license/ibm-plex) | Bundled font files | SIL Open Font License 1.1, Reserved Font Name “Plex”: rename it if you modify the files |
| 12 pieces, Staunton style | Design system, assets/Pieces | SVG, 100 × 100 viewBox, no text | Drawn for this project |
| Mark and app icon | Design system, assets/Brand | SVG; the icon is 1024 square, corners left to the platform | Drawn for this project |
| Cube, board, frame | Drawn in code from the tokens | — | — |
| Back and forward arrows | Inline line icons, 2.2–2.4 strokes on a 20 grid | SVG | Drawn for this project |

- Convert the SVGs to each platform’s vector format (an asset catalogue vector on iOS, vector drawables on Android) and compare them against the design system’s previews.
- Pieces are drawn at 90% of a square; captured pieces at 22, the same type overlapping by 45%.
- No pictures or emoji appear in the game.

## Open items

Six items remain before build, two of them parked; none blocks the final walkthrough.

- [ ] When a change to the Automatic doubles switch takes effect: the switch keeps today’s behaviour; only its place moves.
- [ ] Help under More (How the cube works, About Chess Up to 11) isn’t designed.
- [ ] The point where the largest-text layout takes over: the rule is when a band’s tallest content no longer fits; each team confirms it on device against the Dynamic Type and font-scale steps.
- [ ] Screen-reader behaviour: verified on device by each team; the prototype can’t establish it.
- [ ] A setting to put the cube at the left end of the strips: parked.
- [ ] Coins instead of points: parked.
