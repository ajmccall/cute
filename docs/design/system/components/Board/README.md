The chessboard in its ink frame.

- The frame is `frame-edge` of `ink` on every side and runs the full screen width; the board inside is `board` (378px on a 390 screen) with a `rule-strong` inner rule. `frame-hinge` marks sit on both sides at the middle, where a folding board folds.
- Squares `board-light` / `board-dark`; coordinates IBM Plex Mono 600 in `ink` at the square ÷ 4.25 (11 on the reference board, never under 9), ranks top-left of the left column, files bottom-right of the bottom row. Pieces at 90% of a square.
- Online keeps your colour at the bottom; Pass-and-play faces whoever acts next or the named responder.
- The board never moves: within a mode it sits at the same height on every screen (GameScreen).
- Marks, all in `ink`, never colour:
  - selected: inset 3px ring;
  - legal move: a dot 28% of the square at 55%; legal capture: a ring inset 5%, 3px, at 55%;
  - last move, online only: both squares washed at 10%, whoever moved (castling: the king's two squares; none at the opening position);
  - unconfirmed: a 2px dashed square inset 3px;
  - check: the king's square hatched at 135° (45%, 2px lines 7px apart) with a 2px inset rule.
- Screen readers get one summary of the position shown: "Black to move. White pawn on e4; every other piece on its starting square." Online it ends with the last move: "Last move: White pawn, e2 to e4." In Pass-and-play it never names a move. There is no list of moves.
- Online the MoveArrows step the board through this game's moves. While it shows an earlier position it takes `board-dim`, its pieces don't respond, and a quick tap returns to the latest position (as an action for screen readers: "Go to latest position").
- An offered cube sits on the board's centre, over the corners of d4, e4, d5 and e5, above the `board-dim` wash.
- Promotion opens on the board: a `white` picker with a `rule-strong` border over the promotion file, four squares tall from the promotion square (queen, rook, bishop, knight). Cancel sits in the band below the board.
- Locked: `board-dim`. Loading: the frame round a faded empty board, same size and place.
- Consumer provides the position, orientation, marks, lock state and any centre cube.
