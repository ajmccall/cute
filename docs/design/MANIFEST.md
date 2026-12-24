# Design pull manifest

Pulled: 2026-12-23

These files are copies of three Claude artifacts. Each is private to Alasdair, so its link opens only for him. **Never edit the copies here:** change the artifacts, then pull again.

**What owns what.** The schema in `docs/schema/` owns behaviour: what players can do and the game rules. These files are the design reference: how it looks, lays out, moves and feels. Where the handoff describes a behaviour or rule that the schema lacks, it is a proposal until a schema change is approved through the feature process (see [Which of three visual directions should Cute pursue?](https://github.com/ajmccall/cute/issues/140)). Within the design, `handoff.md` wins over the screens and the prototype.

## Sources

| Artifact | Link | Id | Version |
| --- | --- | --- | --- |
| Handoff doc (Claude Doc) | https://claude.ai/artifact/NWAZ8myCkKnQaJLWtJVxhb | doc `ae225e7b-96f2-4d3a-8420-cf56abd650fe`, tab `cfc41d5b-63f8`, body node `6a552a02-7f04` | rev 223 |
| Design canvas | https://claude.ai/artifact/Jv1nMscPd2yH1Ve6HjLQxM | slug `9112424d-88af-4f1c-9097-e5bc29ce1a1e` | `1798039152-78c5` |
| Design system | https://claude.ai/artifact/Q9j6yTtmTrj9YdGS5rAiTA | slug `bb7a1613-2f06-4f73-a71b-e3823f968669` | `1798043908-e6a4` |

Alasdair gave the versions for this pull (the approved Move history rules and screens, #300): canvas `1798039152-78c5`, design system `1798039491-3a1a` and the handoff at rev 221 or later. The canvas is the version he gave. The design system isn't: only the live version can be read, and it had moved on twice. `1798039492-0c68` was published one second after the version he gave, and `1798043908-e6a4`, the version copied here, came 74 minutes later. The file lists of those last two differ only in `artifact-type/app.js`, which is the artifact type's own file and isn't copied, so every design file is the same in both. The version he gave couldn't be compared.

## Errata

These corrections override the handoff where they differ. Alasdair approved them in [Can both native teams build from the approved design handoff?](https://github.com/ajmccall/cute/issues/150#issuecomment-7819457695) and [Pull and approve the round-three design handoff](https://github.com/ajmccall/cute/issues/158).

**None stands at rev 223.** The one raised against rev 132 is still fixed: Online draw offers, Offering, now says that while their offer is open the offerer can resign "at any time, on either player's turn". The corrections raised against revs 36 and 23 are still fixed.

Rev 40 fixed the three corrections raised against rev 36:

1. **The five rows marked Proposed are approved.** All five rows in Behaviour changes and decisions now read Approved: the one haptic list, short and tall screens, the online match score on each strip with "Match to 15", colours swapping each game, and leaving an online match. The table's introduction says round three's changes and proposals were approved, and the open item asking for their approval is gone.
2. **Leaving an online match between games forfeits it.** The handoff now says so everywhere it said "ends it for both, with no winner": the behaviour-changes row, Online matches, 8.8 ("you forfeit and the other player wins the match") and 8.9 ("They left: you win"). A seat that expires between games counts the same as leaving. The Online matches feature still confirms the rule in the schema.
3. **Layout specification, More sheet:** it now reads "Its lowest row opens About (5.7)".

Rev 36 fixed the three corrections raised against rev 23:

- The behaviour-changes row for a draw taking both players to 15 now says "Match over (6.6), and online matches when they exist".
- The cube's Gestures table, double-tap and drag the cube: the "When" column now ends "and no draw offer of yours stands".
- State table 3.5: the cube now reads "flat while your offer stands".

**Approved rows with an old heading:** the Online clocks and Online draw offers sections still open "Proposed", but both rows in Behaviour changes and decisions are Approved. The Online clocks section also says C65, C66 and C69 have the old draw rule; the schema has since been updated for the new rule (#214). The Move history section opens "Approved", as its row does.

## How this pull was made

- **Handoff:** read from the doc body at rev 223 and converted to Markdown, the same way as the earlier copies: every paragraph that hasn't changed since rev 150 comes out identical to the last copy. In Behaviour changes and decisions, the 29 older rows gained only their number. Docs export returns the file only as inline base64, which can't be written to disk faithfully. One embedded diagram, "cube places · 5 places, 7 moves", is left as a placeholder line. The doc's open-items checklist is kept as `- [ ]` items. Open suggestions aren't part of the text: suggested insertions are left out and suggested deletions kept. On the next pull, read with `sinceRev: 223`.
- **Canvas:** `canvas.json`, `Prototype.dc.html`, and every frame on the two pages the handoff says to build from: Scoresheet screens (111 frames: `S-*`, `M-*`, `X-*`, `AN-*`, `H-*`, `O-*` and `SPEC-*`) and Prototype. The `M-*` frames are Move history, spread over rows 2, 3, 5, 7, 9, 10 and 12. The `AN-*` frames are row 10, Android at 200% text, which sits on Scoresheet screens, so they are included. `S-DrawLapsed` keeps its file name, but it is 3.9, Declined by their move.
- **Components:** `Board.dc.html`, `Cube.dc.html` and `Captures.dc.html`, the only `<dc-import>` targets in the pulled files. They import nothing further. Also `ds/chess-up-to-11/tokens.json`, the canvas's copy of the design-system tokens that `canvas.json` names. That copy is older than `system/tokens.json`.
- **Canvas images:** every `/_blob/` id the pulled files reference is saved as `assets/<id>.svg`, 36 in all. `Board.dc.html` and `Captures.dc.html` hold the ids for all three piece sets (a, b and c). The build frames draw only set c, whose 12 files are byte-identical to the design-system pieces. The canvas's other 12 assets aren't referenced by any pulled file, so they are skipped.
- **Skipped:** frames that belong only to the earlier-exploration pages: Directions (`A-*`, `B-*`, `C-*`, `Main`), Cube on the board (`K-*`), Cube bar options (`V-*`) and Cube in play (`P-*`). No build-page frame references them.
- **Runtime:** every frame loads `./support.js`, and the canvas page comes from the design tool's own runtime (`artifact-type/*`, `index.html`). These are the artifact type's files, not the designers', so they aren't copied. **The frames need the design tool's runtime to render**; open them in the canvas artifact. They also load Space Grotesk, IBM Plex Mono and other faces from Google Fonts.
- **Design system:** everything under `project/` is saved under `docs/design/system/`, including the Android resource XML under `assets/Android/res/` and `assets/Lockup/geometry.json`. The 152 uploaded assets that `design-system.json` names are saved under the group and file name it gives them: Brand 2, Lockup 5, iOS 12, Android 10, Pieces 12, Screens 111. The other 130 uploads are earlier exports of images since replaced, which nothing names, so they are skipped.
- **Screens, the benchmark images:** the design system's Screens group holds a PNG of every frame on Scoresheet screens, named by screen number and name as in the handoff's state table (`1.1-launch.png` … `12.6-spec-move-arrows.png`), saved under `system/assets/Screens/` with the group's README. Compare builds against them. Each is at 2× the frame's size in points: 780 × 1688 for the 390 × 844 reference phone; rows 7 and 10 are 360 wide and as tall as their content, with a dashed line at the bottom of the first screen (640); row 9 is that phone's own width (9.6 and 9.7 have a dashed line at 667, the bottom of the first screen); the spec sheets are their own size. Per the README, the iOS back button's label (Home, Back) is drawn in a stand-in for the system font, so compare its size and place, not its letterforms, and no status bar is drawn: the top 54 points are left for it. Per the README, every online screen with a board, the board marks (12.3) and the move arrows (12.6) were exported from canvas version `1798039152-78c5`, the version pulled here; 1.4 and 12.5 haven't changed since `1797895190-4220`, and the others since `1797544860-0fd5`. The `S-More` frame did change, but its image (5.6) didn't need to: the sheet covers the arrows. Clock times in the images are examples, and the green areas in 2.11 aren't part of the screen. The 111 PNGs take 19 MB.
- **Checking:** every file's sha256 is the one listed by `list_files` or `list_assets`, except `handoff.md`, which is generated. The canvas and design-system text files and the PNGs were saved straight to disk and checked before and after copying. SVG assets come back from `read_asset` as text, so a changed one is written and then checked the same way; none changed in this pull, and neither did the PDF. Files whose listed sha256 matched the last pull were kept, not fetched again; every kept file was hashed again too.
- **Couldn't fetch:** nothing. No sha256 mismatches.

**Changes since the last pull (22 December), for Move history (#300) unless noted:**

- **Handoff**, rev 150 to 223. Added: the Move history section. Changed: How these design documents change (rows are numbered), Overview (17 components; 7.8, 9.7, 10.7 and 12.6), Behaviour changes and decisions (a first column, No., 1 to 32; Change 32, Approved; Changes 30 and 31, both for online clocks (#214) and still Proposed), Layout specification (Rules and Largest text sizes: the arrows' place and size), Design values (Sizes, Board marks), The cube (a single tap while looking back), State table (its introduction, 2.1 and 5.1; new 2.8 to 2.11, 3.16, 5.9 and 5.10), Motion and feedback, Accessibility (Reading order, Controls, Cues beyond colour) and Assets (the move arrows).
- **Canvas:** 11 frames added (`M-Back` 2.8, `M-Opening` 2.9, `M-BackTheirs` 2.10, `M-Tap` 2.11, `M-BackDraw` 3.16, `M-Offline` 5.9, `M-OverBack` 5.10, `M-iOS` 7.8, `M-Small` 9.7, `M-Android` 10.7 and `M-Look` 12.6), 66 files changed (`canvas.json`, `Prototype.dc.html`, `SPEC-BoardMarks` and every online frame with a board except `X-More` (7.5), where the sheet covers it), none removed. Its 36 images are unchanged.
- **Design system:** the MoveArrows component and 11 images added (one for each new frame), 63 images exported again, 10 other files changed (`README.md`, `design-system.json`, the Screens, Board, Button, Clock, Cube and GameScreen READMEs, and Button's and GameScreen's previews), none removed.
