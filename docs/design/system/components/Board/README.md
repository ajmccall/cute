The chessboard in its ink frame.

- The frame is `frame-edge` of `ink` on every side and runs the full screen width; the board inside is `board` (378px on a 390 screen) with a `rule-strong` inner rule. `frame-hinge` marks sit on both sides at the middle, where a folding board folds.
- Squares `board-light` / `board-dark`; coordinates IBM Plex Mono 600 in `ink` at the square ÷ 4.25 (11 on the reference board, never under 9), ranks top-left of the left column, files bottom-right of the bottom row. Pieces at 90% of a square.
- Online keeps your colour at the bottom; Pass-and-play faces whoever acts next or the named responder.
- The board never moves: within a mode it sits at the same height on every screen (GameScreen).
- Marks, all in `ink`, never colour:
  - selected: inset 3px ring;
  - legal move: a dot 28% of the square at 55%; legal capture: a ring inset 5%, 3px, at 55%;
  - last move: both squares washed at 10%;
  - unconfirmed: a 2px dashed square inset 3px;
  - check: the king's square hatched at 135° (45%, 2px lines 7px apart) with a 2px inset rule.
- Screen readers get one summary of the position, never a move list: "Black to move. White pawn on e4; every other piece on its starting square." The app keeps no move history.
- An offered cube sits on the board's centre, over the corners of d4, e4, d5 and e5, above the `board-dim` wash.
- Promotion opens on the board: a `white` picker with a `rule-strong` border over the promotion file, four squares tall from the promotion square (queen, rook, bishop, knight). Cancel sits in the band below the board.
- Locked: `board-dim`. Loading: the frame round a faded empty board, same size and place.
- Consumer provides the position, orientation, marks, lock state and any centre cube.
