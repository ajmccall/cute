Each player's remaining time in an online game, on their own strip. It also marks the side to move, in place of the YOUR MOVE and TO MOVE tags online.

- `number` text (IBM Plex Mono 17/600) with tabular figures, `m:ss`: minutes without a leading zero, seconds as two digits (10:00, 4:07, 0:00). No tenths.
- Box 28px high, at least 64px wide, padding 0 6px, `rule` border in `ink`, square corners. The width never changes as it ticks.
- Side to move: `ink` fill, `on-ink` numerals. The other side: outlined, `ink` numerals on `paper`. The fill marks the side to move even while no clock runs: before both first moves, and while a double, an automatic double or a draw offer waits.
- On a finished board both are outlined and frozen; the one that ran out shows 0:00.
- On the strip: right before the cube's slot, 8px from it. NOT CONFIRMED and PAUSED tags sit to its left.
- At the largest text sizes it moves to the strip's second line, where the tag was, and scales with `number` (53 at AX5, 29 on Android at 200%).
- No colour, sound, haptic or motion for low time.
- Screen readers read “Your clock, 4 minutes 7 seconds left” or “White's clock, …” when it is focused, and never announce it as it ticks.
- Consumer provides the time and whether that side is to move. Not shown in Pass-and-play.
