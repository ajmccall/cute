Buttons: primary (ink fill), secondary (outline) and paused.

- **Secondary** is the game actions row, three equal columns right under your strip: Offer draw · Resign · More online; Agree draw · Resign · More in Pass-and-play. `rule` ink border, height `tap-min` (48 dp on Android), `radius-sm`, label in `action`. It never moves: what comes to you appears in the answer row below it. Every other secondary button (Keep playing, Leave match, Home) is `action` too.
- **Paused**: while anything waits, Offer draw and Resign take a dashed `disabled-rule` border and `disabled-ink` label and are `disabled`, in place. More stays live. While your draw offer stands, Offer draw reads "Draw offered", paused, and Resign stays live. Offer draw is also paused whenever the other player is to move, and for the rest of a turn in which you have already offered.
- **Primary**: `ink` fill, `on-ink` label in `button` (17/700), height `button-h`. Only when it's the one next step: Retry, Retry now, Join game. After a game, a primary and a secondary sit side by side in the answer row: Next game · New match, Join another game · Home. Outside a game the secondary goes under the primary.
- At the largest text sizes the labels grow (`action` 49, `button` 53 on iOS) and the buttons stack full width, game actions right under your strip.
- There's no Offer double button: you double with the cube. Answers to the game's questions are AnswerButtons.
- Consumer provides the labels and which are paused.
