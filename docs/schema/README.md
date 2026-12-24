# App schema

Chess Up to 11 (codename Cute) pairs chess with a doubling cube. Two people can play on one phone, or use two phones for the private online playtest.

## Features

- [Home](home.md): choose Pass-and-play or Online play on launch, without replacing either saved game; the app's name, launch, one fixed theme and native Back.
- [Local game](local-game.md): play and resume a pass-and-play match to 15 points, game by game, and raise each game's point stake by handling the doubling cube, seeing each player's captures and material advantage; the game screen both modes share, with More and About.
- [Online game](online-game.md): sign in with Google, choose a Player name, and join or resume a match to 15, 7, 3 or 1 point on two phones using the same Wi‑Fi, with 10 minutes on each Player's Clock every game, voluntary and private automatic doubles, colours swapping between games, and stepping back through the current game's moves.

## Navigation

| Destination | Kind | Owned by |
|---|---|---|
| Home | root | [Home](home.md) |
| Board | from Home, Pass-and-play | [Local game](local-game.md) |
| Online play | from Home, Online play | [Online game](online-game.md) |

## Conventions

- **The design source.** `docs/design/` owns how every screen looks and lays out, and defines the measures the criteria leave to it, such as how close two taps make a double-tap. The schema names the parts of a game screen by role: the band above the board (an eyebrow, the headline, and a caption or reason line), the player strips, the board, and the band below (the game actions and the answers).
- **Casing.** Interface text gives eyebrows, captions, strip tags and the connection chip in sentence case. The design sets them in capitals; screen readers announce them as words, as written here.
- **Point units.** “Include point units” means “1 point”, “4 points” and “½ point”. A stake that names the cube, such as “doubles to 8” or “Doubling cube at 8”, has none.
