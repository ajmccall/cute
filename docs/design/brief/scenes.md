# Comparison scenes

Use the same content and game state across all three design directions. Frames 2 and 3 are **Pass-and-play** so the comparison includes the Match score and a match-ending decline. The broader redesign and the selected direction's extension to other screens are Online-first.

## 1 — Home

Fresh launch, no previews, scores or Home-level Resume. In reading order:

1. **Cute**
2. **Chess Up To Eleven**
3. **Pass-and-play** — Two players on one phone. Play a match to 15 points.
4. **Online play** — Two players on separate phones using the same Wi-Fi.

Neither mode is selected. Both options must read as actionable.

## 2 — Active Pass-and-play

A saved match, early in a game just after `1. e4`. Standard opening position except White's e-pawn is now on e4. For tools that use FEN: `rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1`.

- **Black to move**, not in check; Black at the bottom (`h8` bottom left). No selected square or legal-move marks in this comparison frame. If showing interaction separately, selecting the black pawn at e7 offers e6 and e5.
- **Stake: 4 points**. Only Black has the right to offer and **Offer double** is available. This is a seeded position with the cube already at 4, not a record of how it got there.
- **Match score:** White 9 points, Black 11 points, first to 15. No captures and no Material advantage. Automatic doubles off in this sample. Resign, Agree draw and New match remain available via the design's game actions. No Next game while playing.

## 3 — Pending voluntary double

Black has just tapped **Offer double** in scene 2. The same position and current stake of 4 remain, but the board faces **White** (`a1` bottom left). It is still Black's chess turn; White is the responder. Display the same Match score. There are no board moves or game actions other than **Take** and **Decline**; Back still works.

- **White, answer the double.**
- **Take: play for 8 points.** Black still moves next, and White is the next player with the right to offer.
- **Decline: Black wins 4 points and the match.** Black reaches 15; White stays at 9. Show the consequence before the decision, not just in the result.

The current stake (4), proposed stake (8), and Match score (9–11 to 15) are different quantities. The supplied frames use equal Material and no captures; they should not show a Material bonus or imply there was a capture.
