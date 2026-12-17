The chessboard in its ink frame.

- The frame is `frame-edge` of `ink` on every side and runs the full screen width; the board inside is `board` (378px on a 390 screen) with a `rule-strong` inner rule. `frame-hinge` marks sit on both sides at the middle, where a folding board folds.
- Squares `board-light` / `board-dark`; coordinates mono 600 in `ink`, ranks top-left of the left column, files bottom-right of the bottom row. Pieces at 90% of a square.
- Online keeps your colour at the bottom; Pass-and-play faces whoever acts next or the named responder.
- The board never moves: within a mode it sits at the same height on every screen (GameScreen).
- Selection ring, legal-move dots, last-move wash, and a dashed square for an unconfirmed move: never colour alone.
- An offered cube sits on the board's centre, over the corners of d4, e4, d5 and e5, above the `board-dim` wash.
- Promotion opens on the board: a `white` picker with a `rule-strong` border over the promotion file, four squares tall from the promotion square (queen, rook, bishop, knight). Cancel sits in the band below the board.
- Locked: `board-dim`. Loading: the frame round a faded empty board, same size and place.
- Consumer provides the position, orientation, marks, lock state and any centre cube.
