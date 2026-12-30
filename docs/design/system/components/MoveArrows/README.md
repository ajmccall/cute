Previous move and Next move: two joined arrows that step the board through this game's moves, online only.

- At the right end of the actions row, after More. Two buttons with no gap between them, each `tap-min` square (48 dp on Android), `rule` ink border, `radius-sm` on the outer corners only. Inside, a solid 16px triangle. They never move, and no answer ever appears there.
- **Looks.** Live: outline. Paused: dashed `disabled-rule` border and `disabled-ink` triangle, like every paused action. **While looking back, Next move is filled** (`ink`, `on-ink`), so the way forward stands out.
- Each tap steps one move and acts at once, so quick taps all count. Previous move goes back as far as the opening position; Next move stops at the latest one.
- Next move is paused at the latest position. Previous move is paused at the opening position. Both are paused while a double or an automatic double waits, while your own move or double is unconfirmed, while a promotion piece is being chosen, and behind a confirmation.
- Offline both work with the moves already on the phone.
- A finished game keeps the pair in the same place, without Offer draw, Resign and More, until the next game starts.
- **There is no button back to the latest position:** a quick tap anywhere that isn't a button returns there.
- At the largest text sizes the pair is a row of its own right under your strip, above Offer draw: two half-width buttons as tall as the game actions, with a triangle 30px wide on iOS at AX5 and 17px on Android at 200%.
- They mustn't look like Back, which is a thin line with a word beside it, unboxed, at the top.
- Accessible names: "Previous move", "Next move". Each step reads the move it lands on, "White knight, g1 to f3.", then "Latest position." on arriving there, or "Opening position." at the start.
- Consumer provides which arrows are live, and whether the board is looking back.
