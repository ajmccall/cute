The strip above and below the board: colour square, name, captures with the material lead, the turn tag, and the cube's place.

- Height `strip-h`, side margin `space-3`, `label` text. Colour square 10px (`white` or `ink` fill, 2px `ink` border).
- The last 40px always belong to the cube (`cube-strip`), empty or not, so nothing shifts when the cube arrives or leaves. While you drag it away, a dashed `disabled-rule` outline stays in the slot.
- Online the players are YOU and the opponent's colour, with no role words: the headline above the board says what each is doing.
- **Online matches (built later):** each player's match score follows the name, in `number`, after a `rule` and 8 of space: YOU │ 13. The board doesn't move to make room for it.
- Tags in `ink` with `on-ink`: TO MOVE (YOUR MOVE online), NOT CONFIRMED, PAUSED.
- **Online clocks (#214):** online, each strip holds that player's Clock right before the cube's slot, and the clock replaces the YOUR MOVE and TO MOVE tags: the side to move has the filled clock. NOT CONFIRMED and PAUSED stay, to the clock's left. See Clock.
- Captures stay on the capturing colour's strip when the board turns.
- At the largest text sizes the strip takes two lines: colour, name and cube; then captures and tag (online, the clock). The opponent's strip keeps its second line even when empty, so the board below it doesn't move. The cube grows to 52px.
- Consumer provides colour, name, captures, lead, tag, clock and the cube.
