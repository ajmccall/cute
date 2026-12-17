How every game screen is laid out, so the board never moves.

- Top to bottom: nav bar · band above the board · opponent's strip · board in its frame · your strip · band below the board.
- **Above: what's happening.** The headline in `status`, with an eyebrow (WHITE TO ANSWER, YOUR CHOICE IS PRIVATE, GAME OVER, LAST CONFIRMED POSITION), a caption (WHITE TOOK 8) or a reason line when needed, and the one-line ledger in Pass-and-play. Bottom-aligned onto the opponent's strip.
- **Below: what you can do.** Online, two fixed rows: the actions row right under your strip (paused in place while anything waits), and the answer row at the bottom, where everything that comes to you appears: the AnswerButtons, Retry, the next steps after a game. Nothing ever appears where a game action is. Pass-and-play has one row; there the answers replace the actions, because a prompt only follows your own tap on the cube or the board.
- The bands take their height from the screen and the text size, sized for the tallest state they ever hold, never from what they hold now. Reference phone: 94 above and 158 below online, 140 and 112 in Pass-and-play. A prompt arriving changes what they say, never where the board is. With very large text the screen scrolls; the board never shrinks.
- No input delay. A touch already down when a control appears doesn't act on it, and the second tap of a double-tap that started on the screen before is ignored (360 ms, 24 points).
- Confirmations open as a ConfirmDialog over the dimmed board. Promotion opens on the board.
- At the largest text sizes both bands stack below the board and the opponent's strip keeps a second line for captures and tags. The game actions stay as full-width buttons right under your strip, then the headline, then the answers. Nothing above the board or above the actions ever changes height, so neither moves.
- Reading order: headline, then the strips and board, then the actions; a new prompt is announced once.
