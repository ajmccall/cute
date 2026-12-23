The strip above and below the board: colour square, name, captures with the material lead, the clock (online) or the turn tag (Pass-and-play), and the cube's place.

- Height `strip-h`, side margin `space-3`, `label` text. Colour square 10px (`white` or `ink` fill, 2px `ink` border).
- The last 40px always belong to the cube (`cube-strip`), empty or not, so nothing shifts when the cube arrives or leaves. While you drag it away, a dashed `disabled-rule` outline stays in the slot.
- Online the players are YOU and the opponent's colour, with no role words: the headline above the board says what each is doing.
- **Online matches (built later):** each player's match score follows the name, in `number`, after a `rule` and 8 of space: YOU │ 13. The board doesn't move to make room for it.
- **Online, a Clock** sits just left of the cube's place on both strips and shows whose turn it is. There is no YOUR MOVE or TO MOVE tag online.
- Tags in `ink` with `on-ink`: TO MOVE in Pass-and-play; NOT CONFIRMED and, between games in a match, AWAY online, to the left of the clock. If NOT CONFIRMED and the captures don't both fit, the captures hide until it goes.
- Captures stay on the capturing colour's strip when the board turns.
- At the largest text sizes the strip takes two lines: colour, name and cube; then captures, tag and clock. Online both strips always have the second line, because the clock is on it; in Pass-and-play the opponent's strip keeps it even when empty. So the board and the actions never move. If NOT CONFIRMED doesn't fit beside the clock, it's left out: the headline already says it. The cube grows to 52px.
- Consumer provides colour, name, captures, lead, clock or tag, and the cube.
