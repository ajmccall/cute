A player's remaining time on their strip, online only. It also shows whose turn it is, in place of the YOUR MOVE and TO MOVE tags.

- **Three looks.** Filled (`ink`, `on-ink` digits): it's this player's turn and their time is running. Outlined (`rule-strong` ink border): it's this player's turn, but no clock runs, before both first moves or while a double or an automatic double waits. Plain: it isn't their turn, or the game is over; both clocks are then plain and show the final times.
- Looking back at earlier moves changes nothing: both clocks stay current and keep running.
- A draw offer changes nothing: the clock of the player to move stays filled, whoever has to answer.
- 65 × 28, `space-2` to the left of the cube's place on both strips, so the two times line up. Digits in `number`, right-aligned, 5px inside, square corners. 10:00 is the widest time and the width never changes. At the largest text sizes it's on the strip's second line, at the right: the digits follow `number` (53 on iOS at AX5, 29 on Android at 200%) and the border is 3px.
- Minutes without a leading zero, seconds as two digits: 10:00, 4:07, 0:00. No tenths.
- Low time changes nothing you can see, hear or feel. Digits change in place once a second, with no animation.
- Offline, the running clock keeps counting and stays filled. At 0:00 it stops and is outlined until the game decides.
- Accessible name: "Your clock, 8 minutes 42 seconds left"; "White's clock, 10 minutes left" (a part that is zero is left out). Read when focused, never announced as it ticks. "1 minute left on your clock." is announced once per game, for your own clock only.
- Consumer provides whose clock it is, the time, and which look. The online game service keeps the time; the phone only shows it.
