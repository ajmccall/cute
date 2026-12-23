# Design pull manifest

Pulled: 2026-12-22

These files are copies of three Claude artifacts. Each is private to Alasdair, so its link opens only for him. **Never edit the copies here:** change the artifacts, then pull again.

**What owns what.** The schema in `docs/schema/` owns behaviour: what players can do and the game rules. These files are the design reference: how it looks, lays out, moves and feels. Where the handoff describes a behaviour or rule that the schema lacks, it is a proposal until a schema change is approved through the feature process (see [Which of three visual directions should Cute pursue?](https://github.com/ajmccall/cute/issues/140)). Within the design, `handoff.md` wins over the screens and the prototype.

## Sources

| Artifact | Link | Id | Version |
| --- | --- | --- | --- |
| Handoff doc (Claude Doc) | https://claude.ai/artifact/NWAZ8myCkKnQaJLWtJVxhb | doc `ae225e7b-96f2-4d3a-8420-cf56abd650fe`, tab `cfc41d5b-63f8`, body node `6a552a02-7f04` | rev 150 |
| Design canvas | https://claude.ai/artifact/Jv1nMscPd2yH1Ve6HjLQxM | slug `9112424d-88af-4f1c-9097-e5bc29ce1a1e` | `1797924341-ffa8` |
| Design system | https://claude.ai/artifact/Q9j6yTtmTrj9YdGS5rAiTA | slug `bb7a1613-2f06-4f73-a71b-e3823f968669` | `1797924356-64cd` |

Alasdair gave both versions for this pull (the approved clock screens, #214), and both are the versions copied here.

## Errata

These corrections override the handoff where they differ. Alasdair approved them in [Can both native teams build from the approved design handoff?](https://github.com/ajmccall/cute/issues/150#issuecomment-7819457695) and [Pull and approve the round-three design handoff](https://github.com/ajmccall/cute/issues/158).

**None stands at rev 150.** The one raised against rev 132 is fixed: Online draw offers, Offering, now says that while their offer is open the offerer can resign "at any time, on either player's turn". The corrections raised against revs 36 and 23 are still fixed.

Rev 40 fixed the three corrections raised against rev 36:

1. **The five rows marked Proposed are approved.** All five rows in Behaviour changes and decisions now read Approved: the one haptic list, short and tall screens, the online match score on each strip with "Match to 15", colours swapping each game, and leaving an online match. The table's introduction says round three's changes and proposals were approved, and the open item asking for their approval is gone.
2. **Leaving an online match between games forfeits it.** The handoff now says so everywhere it said "ends it for both, with no winner": the behaviour-changes row, Online matches, 8.8 ("you forfeit and the other player wins the match") and 8.9 ("They left: you win"). A seat that expires between games counts the same as leaving. The Online matches feature still confirms the rule in the schema.
3. **Layout specification, More sheet:** it now reads "Its lowest row opens About (5.7)".

Rev 36 fixed the three corrections raised against rev 23:

- The behaviour-changes row for a draw taking both players to 15 now says "Match over (6.6), and online matches when they exist".
- The cube's Gestures table, double-tap and drag the cube: the "When" column now ends "and no draw offer of yours stands".
- State table 3.5: the cube now reads "flat while your offer stands".

**Approved rows with an old heading:** the Online clocks and Online draw offers sections still open "Proposed", but both rows in Behaviour changes and decisions are Approved. The Online clocks section also says C65, C66 and C69 have the old draw rule; the schema change that came with this pull updates them.

## How this pull was made

- **Handoff:** read from the doc body at rev 150 and converted to Markdown, the same way as the earlier copies: every paragraph that hasn't changed since rev 132 comes out identical to the last copy. Docs export returns the file only as inline base64, which can't be written to disk faithfully. One embedded diagram, "cube places · 5 places, 7 moves", is left as a placeholder line. The doc's open-items checklist is kept as `- [ ]` items. Open suggestions aren't part of the text: suggested insertions are left out and suggested deletions kept. On the next pull, read with `sinceRev: 150`.
- **Canvas:** `canvas.json`, `Prototype.dc.html`, and every frame on the two pages the handoff says to build from: Scoresheet screens (100 frames: `S-*`, `X-*`, `AN-*`, `H-*`, `O-*` and `SPEC-*`) and Prototype. The `AN-*` frames are row 10, Android at 200% text, which sits on Scoresheet screens, so they are included. `S-DrawLapsed` keeps its file name, but it is 3.9, Declined by their move.
- **Components:** `Board.dc.html`, `Cube.dc.html` and `Captures.dc.html`, the only `<dc-import>` targets in the pulled files. They import nothing further. Also `ds/chess-up-to-11/tokens.json`, the canvas's copy of the design-system tokens that `canvas.json` names. That copy is older than `system/tokens.json`.
- **Canvas images:** every `/_blob/` id the pulled files reference is saved as `assets/<id>.svg`, 36 in all. `Board.dc.html` and `Captures.dc.html` hold the ids for all three piece sets (a, b and c). The build frames draw only set c, whose 12 files are byte-identical to the design-system pieces. The canvas's other 12 assets aren't referenced by any pulled file, so they are skipped.
- **Skipped:** frames that belong only to the earlier-exploration pages: Directions (`A-*`, `B-*`, `C-*`, `Main`), Cube on the board (`K-*`), Cube bar options (`V-*`) and Cube in play (`P-*`). No build-page frame references them.
- **Runtime:** every frame loads `./support.js`, and the canvas page comes from the design tool's own runtime (`artifact-type/*`, `index.html`). These are the artifact type's files, not the designers', so they aren't copied. **The frames need the design tool's runtime to render**; open them in the canvas artifact. They also load Space Grotesk, IBM Plex Mono and other faces from Google Fonts.
- **Design system:** everything under `project/` is saved under `docs/design/system/`, including the Android resource XML under `assets/Android/res/` and `assets/Lockup/geometry.json`. The 141 uploaded assets that `design-system.json` names are saved under the group and file name it gives them: Brand 2, Lockup 5, iOS 12, Android 10, Pieces 12, Screens 100. The other 66 uploads are earlier exports of images since replaced, which nothing names, so they are skipped.
- **Screens, the benchmark images:** the design system's Screens group holds a PNG of every frame on Scoresheet screens, named by screen number and name as in the handoff's state table (`1.1-launch.png` … `12.5-spec-clock.png`), saved under `system/assets/Screens/` with the group's README. Compare builds against them. Each is at 2× the frame's size in points: 780 × 1688 for the 390 × 844 reference phone; rows 7 and 10 are 360 wide and as tall as their content, with a dashed line at the bottom of the first screen (640); row 9 is that phone's own width (9.6 has a dashed line at 667, the bottom of its first screen); the spec sheets are their own size. Per the README, the iOS back button's label (Home, Back) is drawn in a stand-in for the system font, so compare its size and place, not its letterforms, and no status bar is drawn: the top 54 points are left for it. Per the README, every online screen with player strips, and 12.5, was exported from canvas version `1797895190-4220`, which is older than the canvas pulled here; the others are from `1797544860-0fd5`, and their frames haven't changed since. Clock times and positions in the images are examples. The 100 PNGs take 17 MB.
- **Checking:** every file's sha256 is the one listed by `list_files` or `list_assets`, except `handoff.md`, which is generated. SVG assets come back from `read_asset` as text, so each was written and then checked against its listed sha256. The PNGs and the PDF were saved as binary and checked the same way. Files whose listed sha256 matched the last pull were kept, not fetched again; every kept file was hashed again too.
- **Couldn't fetch:** nothing. No sha256 mismatches.

**Changes since the last pull (21 December), all for online clocks (#214) unless noted:**

- **Handoff**, rev 132 to 150. Changed: Online clocks (approved: no PAUSED tag offline, the mark's three looks, four new wording rows), Overview, Behaviour changes and decisions (the clocks row, Approved), Layout specification (the clock's place and size), Design values (Sizes), State table (1.4, 5.4; new 2.7, 5.8, 8.10, 11.12 and 11.13), Online draw offers (resign on either turn, #227), Motion and feedback, and Accessibility (Cues beyond colour).
- **Canvas:** 6 frames added (`S-FirstMove` 2.7, `S-OfflineZero` 5.8, `O-LateGame` 8.10, `S-ResultYouTime` 11.12, `S-ResultTheyTime` 11.13 and `SPEC-Clock` 12.5), 60 files changed (`canvas.json`, `Prototype.dc.html`, `S-Resume` and every online frame with player strips), none removed. Its 36 images are unchanged.
- **Design system:** the Clock component and 6 images added (2.7, 5.8, 8.10, 11.12, 11.13 and 12.5), 58 images exported again, 6 other files changed (`README.md`, `design-system.json`, the Screens and GameScreen READMEs, and PlayerStrip's README and preview), none removed.
