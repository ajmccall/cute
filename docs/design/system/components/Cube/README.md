The doubling cube: a square showing the stake, filled with its heat, with six ticks that fill one per double.

- Sizes: `cube-strip` on a player strip, `cube-centre` when offered into the board. Numeral in `cube`, always 0.4 × the size; `rule-strong` ink border; `radius-sm`.
- Fill by stake: 1 `heat-0` · 2 `heat-1` · 4 `heat-2` · 8 `heat-3` · 16 `heat-4` · 32 `heat-5` · 64 `heat-6` (numeral `on-heat-6`). The ticks repeat the level without colour.
- **Where it sits says who may double:** on your strip, you; on your opponent's, them; at the start, either (each phone shows it on its own player's strip).
- States:
  - **held**: solid border, flat.
  - **live**: you can double now, or answer it now. It stands on a `cube-raise` ink edge.
  - **offered**: dashed border at the next stake, in the centre of the board with a 3px `paper` halo; live for the player who must answer.
  - **automatic double**: a second ink ring at 3px offset while both choose; then the stake turns in place.
- Gestures: double-tap a live cube, or drag it onto the board, to double. To answer: double-tap the centre cube or drag it to your strip to take; drag it back to the offerer's strip to decline. A light haptic tick on each.
- Motion: 200 ms between strip, centre and the taker's strip; 150 ms crossfade on a new stake. Reduce Motion: fade out, appear in place.
- Accessible name: "Doubling cube at 8, on your side." with actions Offer double, Take, Decline as they apply. Consumer provides the stake, place and state.
