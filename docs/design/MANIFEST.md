# Design pull manifest

Pulled: 2026-12-17

These files are copies of three Claude artifacts. Each is private to Alasdair, so its link opens only for him. **Never edit the copies here:** change the artifacts, then pull again.

**What owns what.** The schema in `docs/schema/` owns behaviour: what players can do and the game rules. These files are the design reference: how it looks, lays out, moves and feels. Where the handoff describes a behaviour or rule that the schema lacks, it is a proposal until a schema change is approved through the feature process (see [Which of three visual directions should Cute pursue?](https://github.com/ajmccall/cute/issues/140)). Within the design, `handoff.md` wins over the screens and the prototype.

## Sources

| Artifact | Link | Id | Version |
| --- | --- | --- | --- |
| Handoff doc (Claude Doc) | https://claude.ai/artifact/NWAZ8myCkKnQaJLWtJVxhb | doc `ae225e7b-96f2-4d3a-8420-cf56abd650fe`, tab `cfc41d5b-63f8`, body node `6a552a02-7f04` | rev 36 |
| Design canvas | https://claude.ai/artifact/Jv1nMscPd2yH1Ve6HjLQxM | slug `9112424d-88af-4f1c-9097-e5bc29ce1a1e` | `1797542091-966a` |
| Design system | https://claude.ai/artifact/Q9j6yTtmTrj9YdGS5rAiTA | slug `bb7a1613-2f06-4f73-a71b-e3823f968669` | `1797542089-b123` |

## Errata

These corrections override the handoff where they differ. Alasdair approved them in [Can both native teams build from the approved design handoff?](https://github.com/ajmccall/cute/issues/150#issuecomment-7819457695) and [Pull and approve the round-three design handoff](https://github.com/ajmccall/cute/issues/158).

**At rev 36:**

1. **The five rows marked Proposed are approved.** The rows are:
   - the one haptic list;
   - short and tall screens;
   - the online match score on each strip with "Match to 15";
   - colours swapping each game;
   - leaving an online match.

   The leaving row is approved with the change in item 2.
2. **Leaving an online match between games forfeits it.** The other player wins the match, and a seat that expires between games counts the same as leaving. This replaces "ends it for both, with no winner", wherever the handoff says it: the behaviour-changes table, Online matches, 8.8 and 8.9. It is the design's working rule, and the Online matches feature confirms it in the schema.
3. **Layout specification, More sheet:** "Its lowest rows only open help" should read "Its lowest row opens About (5.7)". Help holds only About.

Rev 36 fixed the three corrections raised against rev 23:

- The behaviour-changes row for a draw taking both players to 15 now says "Match over (6.6), and online matches when they exist".
- The cube's Gestures table, double-tap and drag the cube: the "When" column now ends "and no draw offer of yours stands".
- State table 3.5: the cube now reads "flat while your offer stands".

## How this pull was made

- **Handoff:** read from the doc body at rev 36 and converted to Markdown, the same way as the round-two copy. Docs export returns the file only as inline base64, which can't be written to disk faithfully. One embedded diagram, "cube places · 5 places, 7 moves", is left as a placeholder line. The doc's open-items checklist is kept as `- [ ]` items. On the next pull, read with `sinceRev: 36`.
- **Canvas:** `canvas.json`, `Prototype.dc.html`, and every frame on the two pages the handoff says to build from: Scoresheet screens (86 frames: `S-*`, `X-*`, and the new `AN-*`, `H-*`, `O-*` and `SPEC-*`) and Prototype. The `AN-*` frames are row 10, Android at 200% text, which sits on Scoresheet screens, so they are included.
- **Components are now included.** The round-two pull missed the components the frames import. This pull adds `Board.dc.html`, `Cube.dc.html` and `Captures.dc.html`, the only `<dc-import>` targets in the pulled files. They import nothing further. It also adds `ds/chess-up-to-11/tokens.json`, the canvas's copy of the design-system tokens that `canvas.json` names. That copy is older than `system/tokens.json`.
- **Canvas images:** every `/_blob/` id the pulled files reference is saved as `assets/<id>.svg`, 36 in all. `Board.dc.html` and `Captures.dc.html` hold the ids for all three piece sets (a, b and c). The build frames draw only set c, whose 12 files are byte-identical to the design-system pieces. The canvas's other 12 assets aren't referenced by any pulled file, so they are skipped.
- **Skipped:** frames that belong only to the earlier-exploration pages: Directions (`A-*`, `B-*`, `C-*`, `Main`), Cube on the board (`K-*`), Cube bar options (`V-*`) and Cube in play (`P-*`). No build-page frame references them.
- **Runtime:** every frame loads `./support.js`, and the canvas page comes from the design tool's own runtime (`artifact-type/*`, `index.html`). These are the artifact type's files, not the designers', so they aren't copied. **The frames need the design tool's runtime to render**; open them in the canvas artifact. They also load Space Grotesk, IBM Plex Mono and other faces from Google Fonts.
- **Design system:** everything under `project/` is saved under `docs/design/system/`, including the Android resource XML under `assets/Android/res/` and `assets/Lockup/geometry.json`. All 41 uploaded assets are saved under the group and file name that `design-system.json` gives them: Brand 2, Lockup 5, iOS 10, Android 10, Pieces 12. No round-two file was removed from the design system.
- **Checking:** every file's sha256 is the one listed by `list_files` or `list_assets`, except `handoff.md`, which is generated. SVG assets come back from `read_asset` as text, so each was written and then checked against its listed sha256. The PNGs and the PDF were saved as binary and checked the same way. Round-two copies whose sha256 hadn't changed were kept.
- **Couldn't fetch:** nothing. No sha256 mismatches.

**Changes since round two:** canvas 72 files added, 52 changed, 4 unchanged, none removed. Design system 36 added, 18 changed, 33 unchanged, none removed. The handoff moved from rev 23 to rev 36.

## Files

| Saved as | Source | sha256 |
| --- | --- | --- |
| `docs/design/handoff.md` | doc rev 36 (converted) | `0619362be568a53c59a76787b1a68e12243fac37a4791790eb8ac3bfd0d5825b` (generated; compare the rev, not this) |
| `docs/design/canvas/AN-Answer.dc.html` | canvas `project/AN-Answer.dc.html` | `61ae0749132eb5c28128dda9c86e4cfb0e705945d10a5147f1ae58e69895a55f` |
| `docs/design/canvas/AN-Auto.dc.html` | canvas `project/AN-Auto.dc.html` | `66a0901ec30dd9a173d23d911af8fb1947c26e69d7a4928d652c810b2703bc0b` |
| `docs/design/canvas/AN-Home.dc.html` | canvas `project/AN-Home.dc.html` | `14cec7ee1f1c0b3136afb9f656c98ae84e8eb9b4cc95774df2b05e16101d5691` |
| `docs/design/canvas/AN-PPAnswer.dc.html` | canvas `project/AN-PPAnswer.dc.html` | `6f5d25d3e0fb9bea34d714f652983dae068d2d2ecca3bff80b0b46e7180c959d` |
| `docs/design/canvas/AN-YourMove.dc.html` | canvas `project/AN-YourMove.dc.html` | `81f463fe56f89e2af73c77468fcde49807cfdf23b15f05da8974d9817be028de` |
| `docs/design/canvas/assets/0209900ce84cf0ad4861eb17fca509c8.svg` | canvas asset `0209900ce84cf0ad4861eb17fca509c8` (set c white pawn) | `e1f8cfe443295da889cb0d5046f2215488d1a1e3032b3460528f83aea698c3bf` |
| `docs/design/canvas/assets/0574ba9216292ee8d37b492ec990d40b.svg` | canvas asset `0574ba9216292ee8d37b492ec990d40b` (set a black queen) | `77fe5ac82f993bd90cc4b4ec9a0467b0177eb784444c25c1e07fe733a8dc329f` |
| `docs/design/canvas/assets/0b17b86e6d8a08507be8a48141668cbf.svg` | canvas asset `0b17b86e6d8a08507be8a48141668cbf` (set c white rook) | `d1505850611a9e8060a8dc330a0800579fcbce1001f653976e68ad592a5db7c1` |
| `docs/design/canvas/assets/107c135bf68e68089ffc5b71ff2ba5b9.svg` | canvas asset `107c135bf68e68089ffc5b71ff2ba5b9` (set b white king) | `df8612f452b46001b87a68b52b5d1eea32bc36729ec2faf2bd2dea716ab06658` |
| `docs/design/canvas/assets/2834f8388fc613f0ff2bdf894d241dd7.svg` | canvas asset `2834f8388fc613f0ff2bdf894d241dd7` (set c black bishop) | `4d5856096d41582694b646e22c09d342d95c78cee32cbc3934aef5e7527bca51` |
| `docs/design/canvas/assets/32a88851af0fac63e62b3f8ecb683932.svg` | canvas asset `32a88851af0fac63e62b3f8ecb683932` (set a white queen) | `17d2023a194d99d4ff33ea8e64a8393c905a62c401d994d5c78ffb6c0672ce31` |
| `docs/design/canvas/assets/39ab0cd2f122d658ff07dc70ebc4c1d1.svg` | canvas asset `39ab0cd2f122d658ff07dc70ebc4c1d1` (set a black rook) | `e9c1dc677ebd995ff75b924cc5e871dc003c49f833ef783295ee7480c7467c7b` |
| `docs/design/canvas/assets/3a90e7e7738b7bbc121aea68e3472bbe.svg` | canvas asset `3a90e7e7738b7bbc121aea68e3472bbe` (set b white knight) | `501fd3087e00695aca41ab389bd587706591d820054de1d05e9f9fd7037f8e29` |
| `docs/design/canvas/assets/42697141efeca71f6215a108c718e02e.svg` | canvas asset `42697141efeca71f6215a108c718e02e` (set c black pawn) | `bf3b9cc12b6a50f7dcdeacf3f2aa766d78044ef24175b5db5c021f5c230c5014` |
| `docs/design/canvas/assets/4867254eeac7fbde519e5aa456f8564a.svg` | canvas asset `4867254eeac7fbde519e5aa456f8564a` (set a black bishop) | `7c749dc2af2d1446ef9ae70acf164d451aeea7e5954f6bb796b952e1c1b2ccb4` |
| `docs/design/canvas/assets/4b3910f7b413eaf7b11fceed07e5e3fa.svg` | canvas asset `4b3910f7b413eaf7b11fceed07e5e3fa` (set b white pawn) | `317d9eac128fc2cbef6d758f7875f4f819ae613d6daf5bbfda1680ec9b94f91a` |
| `docs/design/canvas/assets/4b61c5f0db7451abe23ebf45cd2ad770.svg` | canvas asset `4b61c5f0db7451abe23ebf45cd2ad770` (set b white rook) | `eaf41d4a465fdcede36c95f8948383a6a2bf1ac0b50a7c139aa9afc3e6f109ed` |
| `docs/design/canvas/assets/5369c515229f6cbfbd67f922a8e114dc.svg` | canvas asset `5369c515229f6cbfbd67f922a8e114dc` (set b black bishop) | `adaa080de2d405f3dd3dc3de9a399568acf507f45b83655556fc501363630888` |
| `docs/design/canvas/assets/53c1268386f289c2c1f2cfc603e36cbb.svg` | canvas asset `53c1268386f289c2c1f2cfc603e36cbb` (set c white king) | `0ed84d7a700a97ab8337e11329ae5461a40b68649d3aaea67cd35a4ccb821dc4` |
| `docs/design/canvas/assets/5db0f22a2b37b272c6efc4c41a0352cf.svg` | canvas asset `5db0f22a2b37b272c6efc4c41a0352cf` (set c black knight) | `775355c329e700aaac499b1b38b3e15bd886589b7740bdfd36955dd5002f87b2` |
| `docs/design/canvas/assets/6b799978bd60af7668acee12fb391f6c.svg` | canvas asset `6b799978bd60af7668acee12fb391f6c` (set c white queen) | `741f13f9b66e1f61e4f2c8f72407eb4b090664a379880a8dc4dcdb96a29117a5` |
| `docs/design/canvas/assets/7043100d7ba70b503c791007a047e327.svg` | canvas asset `7043100d7ba70b503c791007a047e327` (set b white bishop) | `5a96bef2fd47e92241519419bf3dca0279a3c7148909d6af56539b07c457b398` |
| `docs/design/canvas/assets/7fac4ea30b73ba8a91813e7299b96086.svg` | canvas asset `7fac4ea30b73ba8a91813e7299b96086` (set c black king) | `41addca53fa9f61f39bcb9e8ebe3a5c6849de580705daa6d4d95d97d75eb86a1` |
| `docs/design/canvas/assets/82e703b74f01e7ad36975566915c0b78.svg` | canvas asset `82e703b74f01e7ad36975566915c0b78` (set a white bishop) | `ba810acdc06dfe4b135eeb5ca56849d91a0f14b2b3e70b6a5c4b56594dc223a1` |
| `docs/design/canvas/assets/8ac63cde4c33b4f291bc971496d1b5b8.svg` | canvas asset `8ac63cde4c33b4f291bc971496d1b5b8` (set c white bishop) | `fc6cde5adbbcd3111e69b0abbd6fca68c77a95a028ffc16671523e7b9aa79c60` |
| `docs/design/canvas/assets/8cc8c61cae72d59076f31bd0240b4cc5.svg` | canvas asset `8cc8c61cae72d59076f31bd0240b4cc5` (set b black queen) | `b0f3306afe1cabac32b9f073569d05613d615ab71875166b229eed458bd0d940` |
| `docs/design/canvas/assets/a25c27d835b09b9a6788ff3e20dcbcc7.svg` | canvas asset `a25c27d835b09b9a6788ff3e20dcbcc7` (set a black pawn) | `e2f8172ff48b72f96a252446be7f7c218cd9c2071a4f2d0cba69c9b72283d324` |
| `docs/design/canvas/assets/b67f0c68e69cccd814aca8dcae6b8a4c.svg` | canvas asset `b67f0c68e69cccd814aca8dcae6b8a4c` (set b black pawn) | `f64c44c4c63b6ed9dd4a0ff0636ca779063e1192ebf2b6186a8658f287e646a8` |
| `docs/design/canvas/assets/ba8b43a771155b81776d8b9d646ba0a0.svg` | canvas asset `ba8b43a771155b81776d8b9d646ba0a0` (set a black knight) | `7d5d659987e3b3b9a3eaba81f9709cc1562681b21c8280e44afab55fb5a98a8e` |
| `docs/design/canvas/assets/c1c055e4abcda17df840affd574d5514.svg` | canvas asset `c1c055e4abcda17df840affd574d5514` (set c white knight) | `355a7634e449eb3a48aaafac403fc707b2c1556bf4f4a8de76c3165ac9ac3c69` |
| `docs/design/canvas/assets/c3ebf7778d5ec47cb9af9c6cb5616436.svg` | canvas asset `c3ebf7778d5ec47cb9af9c6cb5616436` (set a white rook) | `46ce3be155155f22de2b4936fb1b2d11c3262325c7a78f6f01511a8e5e76e9fc` |
| `docs/design/canvas/assets/e08f920829381ebc6b4209403f121b8b.svg` | canvas asset `e08f920829381ebc6b4209403f121b8b` (set b white queen) | `d63bf05911879713035f052343d4812e35708496ac2927ac614a7b52c28ed0df` |
| `docs/design/canvas/assets/e5ac05430510ca24b7129c9dbfdc6a5a.svg` | canvas asset `e5ac05430510ca24b7129c9dbfdc6a5a` (set c black queen) | `4b107d40932fed659f1abdb670bb52fe9bad5d6aa5fbcdbcd02d07b5a4ed878b` |
| `docs/design/canvas/assets/e5e409b1fce82fb78155a684e9001763.svg` | canvas asset `e5e409b1fce82fb78155a684e9001763` (set a white knight) | `7ed1652692800aaa29f51f6fe979fe6d3f71965349cf765f331ad07fa36e01e0` |
| `docs/design/canvas/assets/e770036dd3f37351fcb7aa49b5fd697e.svg` | canvas asset `e770036dd3f37351fcb7aa49b5fd697e` (set a white king) | `1300771b15ed2fae7fa6b22418665d60c89556982697d60255b616cbc50a9993` |
| `docs/design/canvas/assets/e7fba79e000dba7d3dbdb21e9890e1c0.svg` | canvas asset `e7fba79e000dba7d3dbdb21e9890e1c0` (set b black knight) | `901cdabe4b1d15f5aab8b1f3dfcb43246709ce21adc66c9cfb96b626e5524bd7` |
| `docs/design/canvas/assets/ec129b1f49a0e6add0e246fb2f59ea6f.svg` | canvas asset `ec129b1f49a0e6add0e246fb2f59ea6f` (set c black rook) | `f9e0d5e1ef48aba76238411eb036472840c669feae47cc49e4a509ef526064e8` |
| `docs/design/canvas/assets/ec44a877fa6e0f75a30e7611d154e5c4.svg` | canvas asset `ec44a877fa6e0f75a30e7611d154e5c4` (set b black king) | `fc086a29e4cf73bfab0defefd5202e5a6c2289d6621495f0a010e1d5df9c4401` |
| `docs/design/canvas/assets/ed0ab5b0c0e79a46481f541980d6d529.svg` | canvas asset `ed0ab5b0c0e79a46481f541980d6d529` (set a white pawn) | `fe5809a8e5cbb8e3b682d54ddc54cf9dae1b5bb524781fab93851527b0a40f54` |
| `docs/design/canvas/assets/f67b40e3d1def43007e20ee7c1422cfc.svg` | canvas asset `f67b40e3d1def43007e20ee7c1422cfc` (set a black king) | `ecd95e60a7b9ce8d4d58b469e31430659cc11db4dfa4f9dd870f9cfc83a05a48` |
| `docs/design/canvas/assets/ff14285ab9adafd99e53ef01060285b1.svg` | canvas asset `ff14285ab9adafd99e53ef01060285b1` (set b black rook) | `f8fc5f572372747a195266d7bcfc2d04101ae482eda03cf324c11f6cbc13b28f` |
| `docs/design/canvas/Board.dc.html` | canvas `project/Board.dc.html` | `f7e442d460386313fcddbc4913709cb0e8d5823579da221526f5e8b71711f750` |
| `docs/design/canvas/canvas.json` | canvas `project/canvas.json` | `9f1ec138242eb98ed3ddd23b3b66ad73fa31cc6b1255c4eeee4d77058887c21b` |
| `docs/design/canvas/Captures.dc.html` | canvas `project/Captures.dc.html` | `061ebb07c7a28fee5c78995a7ff780b95cf97cde9153700208d8c92449d92d7e` |
| `docs/design/canvas/Cube.dc.html` | canvas `project/Cube.dc.html` | `6f9e8bd7163b97db64df9d4a41ad51406414f946c4610192cb8ef3639a17f794` |
| `docs/design/canvas/ds/chess-up-to-11/tokens.json` | canvas `project/ds/chess-up-to-11/tokens.json` | `b4aeda71ae328e6606cf4ccebb4a05cc817984782cdb139cda2d0b565c2b1bc1` |
| `docs/design/canvas/H-Small-Answer.dc.html` | canvas `project/H-Small-Answer.dc.html` | `6cdc1b78e5157bb5269919ba0ce2d739621a505626f3703e572414a52b25ea81` |
| `docs/design/canvas/H-Small-Auto.dc.html` | canvas `project/H-Small-Auto.dc.html` | `3690cbd50804fd48ac85fd1dfd29f503567a1d36ca5cc199da7082616a077a9a` |
| `docs/design/canvas/H-Small-YourMove.dc.html` | canvas `project/H-Small-YourMove.dc.html` | `f66ddcf29bba1cfc3571c8bf85d5adef71fa8799f63a9dc61f9752175e58ae47` |
| `docs/design/canvas/H-Tall-Answer.dc.html` | canvas `project/H-Tall-Answer.dc.html` | `9054b40d0f765557deb2b24bae0485bbeb9de3de14939bc11ca64825df15dbe1` |
| `docs/design/canvas/H-Tall-YourMove.dc.html` | canvas `project/H-Tall-YourMove.dc.html` | `03bba5f512edfdb08231c18dacaf76876815548384faa88d1f697aefc9e8f47c` |
| `docs/design/canvas/O-Away.dc.html` | canvas `project/O-Away.dc.html` | `74c2a6bb10d529d56c04353cddc33d0850ef4c742003ee5e52e581f0d1a2a366` |
| `docs/design/canvas/O-GameOver.dc.html` | canvas `project/O-GameOver.dc.html` | `0b47d769679f28e4acfff6cc9450332c2bab9909883c7b0a0e6a56cc0968b44f` |
| `docs/design/canvas/O-Join.dc.html` | canvas `project/O-Join.dc.html` | `7857388b59fc842e0dbc9566fa111c4593ec9944b040c526c7ecf35a906748b0` |
| `docs/design/canvas/O-LeaveConfirm.dc.html` | canvas `project/O-LeaveConfirm.dc.html` | `55425364887381c742f04c7ab1f61ca764d060a39c9e1a59d27f2516c6d5e7a8` |
| `docs/design/canvas/O-MatchOver.dc.html` | canvas `project/O-MatchOver.dc.html` | `c08fa90022097ad4fe851f70431c6fd49206e1853a9e6d1444004b7165a1398f` |
| `docs/design/canvas/O-NextStart.dc.html` | canvas `project/O-NextStart.dc.html` | `c25fddc26c08bc1a545f3136d551988cb7523bd9a7abf761c4751cb993a82e62` |
| `docs/design/canvas/O-NextWaiting.dc.html` | canvas `project/O-NextWaiting.dc.html` | `59e9e95293a97ae4bbeaba8f8a3bdbe4f27a136e87428a5990574b0db17e4b0b` |
| `docs/design/canvas/O-TheyLeft.dc.html` | canvas `project/O-TheyLeft.dc.html` | `12aaeadb7c94936abe8ad98c17e10ea5648bed931e3fbb154bd4ec48c696565a` |
| `docs/design/canvas/O-YourMove.dc.html` | canvas `project/O-YourMove.dc.html` | `ac5cbcb0c06f53a229ed031467b88409aa203a7d537eef1741ef03bb5753f541` |
| `docs/design/canvas/Prototype.dc.html` | canvas `project/Prototype.dc.html` | `a69fe19f6652bdde40e39516347e45b3fa438a4bd52d8df0fe69ad9805952ad6` |
| `docs/design/canvas/S-About.dc.html` | canvas `project/S-About.dc.html` | `83825e1eb1b67bc4ba12f52ba9a50236f2da931d0e2192698de1487b71fc5997` |
| `docs/design/canvas/S-Answer.dc.html` | canvas `project/S-Answer.dc.html` | `a896208a1a5921a1df42a51e27ae139eb117bbd84bde7bf4f3801c1e787244c9` |
| `docs/design/canvas/S-AutoAnswered.dc.html` | canvas `project/S-AutoAnswered.dc.html` | `845fdf3c6bd82b144181b2712c1a8d0840b6dc0e225330f5ce74c19005a08750` |
| `docs/design/canvas/S-AutoBoth.dc.html` | canvas `project/S-AutoBoth.dc.html` | `a2cf606fc68a9d804395de8502faf536c03006ef05646d70ac53a647dd4c58cf` |
| `docs/design/canvas/S-AutoChoose.dc.html` | canvas `project/S-AutoChoose.dc.html` | `8afc19f00738c1a8a7269ce131c7d13ee83b9e2fb397c5814a6e331c62aa7f82` |
| `docs/design/canvas/S-AutoDraw.dc.html` | canvas `project/S-AutoDraw.dc.html` | `f692d766ae1a62b95e11aff70d0213026e9009140e8a206f4fdb11f42b1b3bd4` |
| `docs/design/canvas/S-AutoResult.dc.html` | canvas `project/S-AutoResult.dc.html` | `7c5b0767a77b35f08014455de109feadd65190e74cdd2cac5ec987991feee8ff` |
| `docs/design/canvas/S-CancelUnconfirmed.dc.html` | canvas `project/S-CancelUnconfirmed.dc.html` | `75104bad9504f283dcf30f675b7981b3084f9cb44d352dbb0eae0c18f4602bf9` |
| `docs/design/canvas/S-Check.dc.html` | canvas `project/S-Check.dc.html` | `64addce2fe9bc7b5b7e2dba430e4b4ed0353aaeb7e7be781f2eca2b133d85933` |
| `docs/design/canvas/S-DrawAnswer.dc.html` | canvas `project/S-DrawAnswer.dc.html` | `5ef1379e40b6962e3203aa4f0d0b73f03eb401d3ff73bbb31d3fcb7a9ad173f2` |
| `docs/design/canvas/S-DrawDeclined.dc.html` | canvas `project/S-DrawDeclined.dc.html` | `9a3439cdf1a69df7b2029448a03b5d1eeba0dc87640c0b5da2fef47def569e49` |
| `docs/design/canvas/S-DrawLapsed.dc.html` | canvas `project/S-DrawLapsed.dc.html` | `24e38099047135974a27ebb83a3502f35bfd042f30bce23e12703310e63e2bc5` |
| `docs/design/canvas/S-DrawResult.dc.html` | canvas `project/S-DrawResult.dc.html` | `1ed99e9855d30261524c4f658ff9ab800c06dfcbc2affe563a3da878c0e590d1` |
| `docs/design/canvas/S-DrawSent.dc.html` | canvas `project/S-DrawSent.dc.html` | `70fa647c1c073de33c8974b596efd22d7fb377c370d8b6443d11eaf6327be970` |
| `docs/design/canvas/S-DrawWaiting.dc.html` | canvas `project/S-DrawWaiting.dc.html` | `82f2de654fff34d952e7bbe440c7f1001056bf252740911656b9319b5d4dce49` |
| `docs/design/canvas/S-Gone.dc.html` | canvas `project/S-Gone.dc.html` | `dad7ceb31d4eda88dc36b69b937d67eb5491dbe731ec9f1a962a0e168539291c` |
| `docs/design/canvas/S-Home.dc.html` | canvas `project/S-Home.dc.html` | `2fb87b940253ec9fdf5ff71b1d9b108694357d8d4e317dcf340f4001580f93b2` |
| `docs/design/canvas/S-Join.dc.html` | canvas `project/S-Join.dc.html` | `972b1beb798b0349b692d52e0c99a67f186fa0ac75d70d6790f208fef4715a6d` |
| `docs/design/canvas/S-Joining.dc.html` | canvas `project/S-Joining.dc.html` | `4e108d9eab6ba8f464e496d0cd6d697cd0dc9754e29fb829517e97e472608049` |
| `docs/design/canvas/S-JoinRefused.dc.html` | canvas `project/S-JoinRefused.dc.html` | `80ace20b67c428b05d632376e42b1eb9ef716abe0a74ce7908ccb98ea9b6e8e9` |
| `docs/design/canvas/S-JoinUnreached.dc.html` | canvas `project/S-JoinUnreached.dc.html` | `e20633ee065399884b5b328b12c174a35e9d82443bd0a0cd0d4653fc8c008b3a` |
| `docs/design/canvas/S-Launch.dc.html` | canvas `project/S-Launch.dc.html` | `38a1d8f738cd8f7056e0cecc3f2ca39bee1a8cc3c843487fbefd2d98a2259684` |
| `docs/design/canvas/S-Loading.dc.html` | canvas `project/S-Loading.dc.html` | `c627dd9eb9239b1702d8db57e592cfb2aaeac0a48953a643618d5f13a922667c` |
| `docs/design/canvas/S-More.dc.html` | canvas `project/S-More.dc.html` | `f0069da2cc8697751fd0884909bb9f4aacf4cb02af85302d981327b079f71343` |
| `docs/design/canvas/S-Name.dc.html` | canvas `project/S-Name.dc.html` | `f9c34e7a4903529ea2f2ceeac3ef3218c31ccf1031957df693b1110fddfc5d8a` |
| `docs/design/canvas/S-NotSent.dc.html` | canvas `project/S-NotSent.dc.html` | `74ecd39d9d827c8e31d18cfe02e24c5168f17189e3fb29711ea7784dd41b7ef6` |
| `docs/design/canvas/S-Offered.dc.html` | canvas `project/S-Offered.dc.html` | `bfa4801106799fe31e0c0e05e3999c07b2a3cecf56be8050aa804944d9022555` |
| `docs/design/canvas/S-Offline.dc.html` | canvas `project/S-Offline.dc.html` | `be93fc0a05d91caa3d51c7d5424e67d7e3e4403df62c32a3543472c2432813c5` |
| `docs/design/canvas/S-PPAgree.dc.html` | canvas `project/S-PPAgree.dc.html` | `67401b7acf4015be2aefac528fa8da71aafde5f5a58619ea6d7dcc04af34f570` |
| `docs/design/canvas/S-PPAutoBlack.dc.html` | canvas `project/S-PPAutoBlack.dc.html` | `f7ed53a84aff727e24a71997a559c20abb93e85e8449a4544d22e5a4955074c7` |
| `docs/design/canvas/S-PPAutoDraw.dc.html` | canvas `project/S-PPAutoDraw.dc.html` | `81ee319c07070a41a765f367514c7b61f69396a2e2e132440ea0e2e88bc2a1af` |
| `docs/design/canvas/S-PPAutoWhite.dc.html` | canvas `project/S-PPAutoWhite.dc.html` | `bafb003907811fa04a36eb3838e0897f8fbf515a37276e05b4bf62bd12f95acb` |
| `docs/design/canvas/S-PPGameOver.dc.html` | canvas `project/S-PPGameOver.dc.html` | `630d03f9e3e6dcd2dbbdfcff1572ebe48f20ee4086a3aafe5244041299474c42` |
| `docs/design/canvas/S-PPMatchOver.dc.html` | canvas `project/S-PPMatchOver.dc.html` | `4d5909c1c23fc229f3aba6946eaaaed029c863eec91e2358b5367da2a0ee3c1f` |
| `docs/design/canvas/S-PPMore.dc.html` | canvas `project/S-PPMore.dc.html` | `70e344262ffb4cb3e8eb162fe0acf78213d8fa0763f1ca81a66a407910b65e01` |
| `docs/design/canvas/S-PPMove.dc.html` | canvas `project/S-PPMove.dc.html` | `24103ef9674a50d83bee5db8b5fc9b086ae1f9bd14bf48f7271a2e332df24e80` |
| `docs/design/canvas/S-PPNewMatch.dc.html` | canvas `project/S-PPNewMatch.dc.html` | `3484dd127b0c11a9c1aa9f108c9ff7c0a65bcc5c5ba33bf7ccba968d8d12a40b` |
| `docs/design/canvas/S-PPPending.dc.html` | canvas `project/S-PPPending.dc.html` | `58a2d9730b38e02197b7821a7bed098e28f04e177193e0491e501162f8c9de00` |
| `docs/design/canvas/S-PPReadFailed.dc.html` | canvas `project/S-PPReadFailed.dc.html` | `b57f5b3b3f014bafefd7d032b8e560bbfdcbed07193540c294a611a83c360abf` |
| `docs/design/canvas/S-PPSaveFailed.dc.html` | canvas `project/S-PPSaveFailed.dc.html` | `a35bce7a89317009b7cc636c8b5eb61d83604b4724c6106585b1265f0cbe38f1` |
| `docs/design/canvas/S-Promote.dc.html` | canvas `project/S-Promote.dc.html` | `15435f7750f0b2144a73554b528c3202c208994b1c5aee43b1d97eef656ad7b6` |
| `docs/design/canvas/S-Rejected.dc.html` | canvas `project/S-Rejected.dc.html` | `45dc002276f9fca5183d8c3a152260191d0b2f030806da672324522099c61f22` |
| `docs/design/canvas/S-ResignConfirm.dc.html` | canvas `project/S-ResignConfirm.dc.html` | `de2030c1bbc424ad844bba9f12bba1973b971ae20ee263537bbe864925632790` |
| `docs/design/canvas/S-ResultMate.dc.html` | canvas `project/S-ResultMate.dc.html` | `89ca7c3498288f470a0637bf13aa8549f19fbb4e2bb1d9e6455dffaa87ccdc93` |
| `docs/design/canvas/S-ResultResigned.dc.html` | canvas `project/S-ResultResigned.dc.html` | `85269ff7666cd8acf050684cbb77de2cb874f6e1446880b715756e920dde9e0c` |
| `docs/design/canvas/S-ResultStalemate.dc.html` | canvas `project/S-ResultStalemate.dc.html` | `7f991a6cef9c8eacc8dbb01fe82b3c57037abf6e01412d3c1265d22bbd2f007d` |
| `docs/design/canvas/S-ResultWin.dc.html` | canvas `project/S-ResultWin.dc.html` | `db60b031e68870e539c6c2febb86508361cd968e190a0d0afd0af70c1d7d5cce` |
| `docs/design/canvas/S-Resume.dc.html` | canvas `project/S-Resume.dc.html` | `6acb3afb64716b6d487340f072b18039713a4cf8d78b3fae3a88e304e6f47966` |
| `docs/design/canvas/S-SeatExpired.dc.html` | canvas `project/S-SeatExpired.dc.html` | `6cd28b1817435c8e819d040676e6f138828f9a1bceb73e79ea9b4b873ce9c976` |
| `docs/design/canvas/S-SeatUnread.dc.html` | canvas `project/S-SeatUnread.dc.html` | `c2bfdc2f8019e37c189a50bab76bb59e4028caef357c5d558de9815e4df94d2d` |
| `docs/design/canvas/S-Select.dc.html` | canvas `project/S-Select.dc.html` | `da3e14c2d198150d0eab046df1a183fbdcd7556fa557260dbe231de74dc45b23` |
| `docs/design/canvas/S-Sending.dc.html` | canvas `project/S-Sending.dc.html` | `01a87f47939d4b8afb89976c40f2f57e08445c58e47ebf08a0239d6577700f35` |
| `docs/design/canvas/S-Taken.dc.html` | canvas `project/S-Taken.dc.html` | `41c86ec743dbd88971333b48e74a049ad63ba791701e65c1ba0fd6819f891cac` |
| `docs/design/canvas/S-TheirMove.dc.html` | canvas `project/S-TheirMove.dc.html` | `365df094eb2b30012ebfeff2ed40d2d001af5f8493db6da64a64537fe9ce9603` |
| `docs/design/canvas/S-TheyTook.dc.html` | canvas `project/S-TheyTook.dc.html` | `ec3eda36c201484eba3d0662e55a033684a24e7b6e6ecfd839481dd9c02fe246` |
| `docs/design/canvas/S-Waiting.dc.html` | canvas `project/S-Waiting.dc.html` | `c5f7d6530cc7a160e62a9b86ee7da886296e7475971156534b311de5d06c03ab` |
| `docs/design/canvas/S-YourMove.dc.html` | canvas `project/S-YourMove.dc.html` | `37755c0cd32cd7f45c56dcfd72835d51427435bd3fdfa3836cc01cf7a40f5308` |
| `docs/design/canvas/SPEC-Artwork.dc.html` | canvas `project/SPEC-Artwork.dc.html` | `93d24d0262ac7be7c7eb4ec9307eca24934410459b07cb5538981014c9488a09` |
| `docs/design/canvas/SPEC-BoardMarks.dc.html` | canvas `project/SPEC-BoardMarks.dc.html` | `1f0a1574862cd60cba843ea70397b718b865d18105a0da0f63dba5086312c820` |
| `docs/design/canvas/SPEC-Home.dc.html` | canvas `project/SPEC-Home.dc.html` | `88ace1ffba3b907d979c9a89f52242047bb37b45a369384c3abf0c89c6499f79` |
| `docs/design/canvas/SPEC-Outside.dc.html` | canvas `project/SPEC-Outside.dc.html` | `b9b888042d063799fc3ffe76158c0eb7ba29122241dd80b62ce9886c8e82847d` |
| `docs/design/canvas/X-Answer.dc.html` | canvas `project/X-Answer.dc.html` | `23e9517cefe527c438bfdb3b80258425fe422e054350df6975d32cbe7b36216e` |
| `docs/design/canvas/X-Auto.dc.html` | canvas `project/X-Auto.dc.html` | `6851599e0b1eb6665fb5efd8c60e6fa75f281eb1adb8d00449ac74219db28924` |
| `docs/design/canvas/X-Home.dc.html` | canvas `project/X-Home.dc.html` | `f4886c1e13a2f75a33edd63a657f1f46edbbc39c500472299408943d8f3904b0` |
| `docs/design/canvas/X-More.dc.html` | canvas `project/X-More.dc.html` | `9d04aa38de690c7262c2b23a70a5f8f9e2e2ac5decaf76071c94df3db7a047e1` |
| `docs/design/canvas/X-PPAnswer.dc.html` | canvas `project/X-PPAnswer.dc.html` | `1ce6e57ef6304c48c9c65c3efb14e16b3bced4324ab7b6693bb462b971551872` |
| `docs/design/canvas/X-YourMove.dc.html` | canvas `project/X-YourMove.dc.html` | `efb0ee6d8327575585d2fdf8706232dd0bc587ee6c519dd1b4ac7c814fa54fe0` |
| `docs/design/system/assets/Android/ic_launcher_background.svg` | design-system asset `e7eb616d93bbcd2eb187dbbbfb73a4e8` | `1c15460b377ba832fe30bebd9913f481375f0c1c1148cde3965101d36f72ca73` |
| `docs/design/system/assets/Android/ic_launcher_foreground.svg` | design-system asset `6133d0adbae4e5947ec71216868e1142` | `d46bdadfd2b7b6935c91f5ec07c94d685d1176157b0f49d8eeb4f203f24cf8cc` |
| `docs/design/system/assets/Android/ic_launcher_monochrome.svg` | design-system asset `82e690ebce64aecef8b42c93e570c988` | `7e5af089d1338eb191f519a7bcf7e4c224c5e15832c6a201be4b93f355ab4a03` |
| `docs/design/system/assets/Android/README.md` | design system `project/assets/Android/README.md` | `3a96205a0bb66b700a3f6e3ca50a511cbd7e14f3c9309384cc8530986a07e3c5` |
| `docs/design/system/assets/Android/res/drawable/ic_launcher_foreground.xml` | design system `project/assets/Android/res/drawable/ic_launcher_foreground.xml` | `50c43c7cd810b468b176cf1dbaa1462220f1554d45cb8ed92770325d9eb1ecf7` |
| `docs/design/system/assets/Android/res/drawable/ic_launcher_monochrome.xml` | design system `project/assets/Android/res/drawable/ic_launcher_monochrome.xml` | `21135ca321c31367ab041299b66f6470f9ebc3c3494ff0a93f559e73166d6338` |
| `docs/design/system/assets/Android/res/drawable/splash_icon.xml` | design system `project/assets/Android/res/drawable/splash_icon.xml` | `50aa9369b0b5187ddc961347c56fe01208c557d808e3785da573da5c592cf58d` |
| `docs/design/system/assets/Android/res/mipmap-anydpi-v26/ic_launcher.xml` | design system `project/assets/Android/res/mipmap-anydpi-v26/ic_launcher.xml` | `7769a3ef5c565f3499c54d2ba6f22d390c14ce081fe3dab20b06ab323699643c` |
| `docs/design/system/assets/Android/res/values/ic_launcher_colors.xml` | design system `project/assets/Android/res/values/ic_launcher_colors.xml` | `9509fe0d66f751b178f5c47905b24da2bbf2daefb3151f7f5bf93f47b6e51400` |
| `docs/design/system/assets/Android/splash_branding-hdpi.png` | design-system asset `6e1ed3d2cddbf52731913a2277ffc9c9` | `c2fa9e67aaa408d093ad2a50fdd6d3260b43684747f8e025b4ab9d673fe3cd72` |
| `docs/design/system/assets/Android/splash_branding-mdpi.png` | design-system asset `d5bc5807e1d02714fe3c744c049bbc4b` | `f2899bb680adc34d8c508c8a849e77b69790bc05ef4f38325627652b11cfb02c` |
| `docs/design/system/assets/Android/splash_branding-xhdpi.png` | design-system asset `3f53857c5334389b47c10b49b883fd04` | `ed64bf92977940760aa8a158d6f46ab5b5627b2584dbd869a68ebb5ba9c65634` |
| `docs/design/system/assets/Android/splash_branding-xxhdpi.png` | design-system asset `409fb53a4f752dfb61256aec0e6e83f7` | `2ba3eafff09ac95170e51c2e24f048a82f074b7aece78d647f8f1289c6771ab1` |
| `docs/design/system/assets/Android/splash_branding-xxxhdpi.png` | design-system asset `9c70a7620dd3b10d96f83c298b353bfa` | `9940c4be749214ca2af8907a0e2fbc8d8ea783d7de9a7ffdf44dcf50bb8b1bd4` |
| `docs/design/system/assets/Android/splash_branding.svg` | design-system asset `16e2a3734b51fe91705a9b648a82601a` | `220cd4f1c521fe4864d5f82be33b055b13bc9d3c309e005910f994128963f34b` |
| `docs/design/system/assets/Android/splash_icon.svg` | design-system asset `9b1ff1483b670a8069836c1b58cb6a99` | `be0ba560f5bdd1c23bb2ddb6170c0084c615e53f9f5a741f7ce67e3f4e0fb14c` |
| `docs/design/system/assets/Brand/app-icon.svg` | design-system asset `46020c491e2bebb9558cb18b90f8ec9f` | `d56d621c110efac33a559fec69fd4c936dbebf8df5c91f1cd12b1ab02614d2b0` |
| `docs/design/system/assets/Brand/mark.svg` | design-system asset `7373c1128f2c9e6d3f6831887682d105` | `2280d9909c857c0c3d29563ed608ad617f752f225fc145ecbade015b3717260c` |
| `docs/design/system/assets/Brand/README.md` | design system `project/assets/Brand/README.md` | `f9e9fc617831fd1a170fde4c86ab835b6f5d60913feb6a09ca060203700f3b46` |
| `docs/design/system/assets/iOS/AppIcon-1024.png` | design-system asset `0cf9c243116116ad667b4e296d03c165` | `232b9bca3893ac8afc266cfcfb9659c12eda2aa848cb63b0126636d38c651bdc` |
| `docs/design/system/assets/iOS/AppIcon-1024.svg` | design-system asset `39d8d7f620e4acd334f1cf09ae1f399a` | `eb974b166f90d6c634a1ceaef6f0214659aef3e8ba2b07d7d0fa14b70a111506` |
| `docs/design/system/assets/iOS/IconComposer-01-numeral.svg` | design-system asset `3468cc0a1fc8e75086f7195f6a6d25d0` | `b5799c85c63118f6b383a3e17e563f415cd64a01c960e7a6f11f3e894860996e` |
| `docs/design/system/assets/iOS/IconComposer-02-front.svg` | design-system asset `84003223af2de054970b585683acd9d3` | `798805d047d8a6ebd207c8b6b754ba9049b951aa976c5e7a56946ea1677c882d` |
| `docs/design/system/assets/iOS/IconComposer-03-back-rule.svg` | design-system asset `0977e40712e1dd20d01473fe3beff407` | `b8242247ba752598dff1051223d0669ebebbd1f502fe84500efbd0d68e58dd9a` |
| `docs/design/system/assets/iOS/IconComposer-04-back-fill.svg` | design-system asset `5017dbb520d0b91c521a1d81c476f6db` | `e5785ca21d844400030e89f5fc9c29e8a0729ce996ceb6699c5621919c4d3985` |
| `docs/design/system/assets/iOS/IconComposer-background.svg` | design-system asset `7e2a467186ff6d0b2f642d95d7b98e64` | `d2e76bc9e770093d44f1d1c36652d577cfcc86f1e606085f52bd0d6b2980b6f4` |
| `docs/design/system/assets/iOS/LaunchLockup.pdf` | design-system asset `2314013e9b6cddcc08b470c081ee6ec9` | `1010d925e135b1411525564f0e5d292023c2e7f029cb896f7b4bd07b0a8ab40f` |
| `docs/design/system/assets/iOS/LaunchLockup.png` | design-system asset `562fea2d2a275f3b98965a684f2e889e` | `eafcbe3bf3ec0db0aafd7d43d203b58649c09b15b0ad0941f83b3634ccca66a3` |
| `docs/design/system/assets/iOS/LaunchLockup.svg` | design-system asset `0840df73f31d508116abc237cfa79d25` | `380d42d4b4b89eb98c81e41b834226b6d6ba9af3984dc2932be1325606c75e7e` |
| `docs/design/system/assets/iOS/LaunchLockup@2x.png` | design-system asset `2377ba4aeef4caa08399f01c590abef6` | `2ff48e9b44c90dc1db5ca37aefb9d2b767a7d11b9d183df70fcc5483ac2af7b0` |
| `docs/design/system/assets/iOS/LaunchLockup@3x.png` | design-system asset `0bc3bd698fe624e60a43fe35d3353d6d` | `4b911dd949254082355a14a8f0797f5095cdea24a320b52475e7ed5844a428e4` |
| `docs/design/system/assets/iOS/README.md` | design system `project/assets/iOS/README.md` | `a6123eadaef15f8f5ac66ce3776ee0f926786ca005c5af0db392d03e5a2f45e7` |
| `docs/design/system/assets/Lockup/geometry.json` | design system `project/assets/Lockup/geometry.json` | `cbdb3850057bdcf52cd87baa374968928c5a5ac30e98813cf5cc6485fbcdc0d5` |
| `docs/design/system/assets/Lockup/lockup.png` | design-system asset `5923f1d59a184c7611e87437e53258db` | `a542e78189c4c9f3219c7b4c2362604bd3385eda0bc5358ce78bb73397d426bc` |
| `docs/design/system/assets/Lockup/lockup.svg` | design-system asset `5eb0d16729451986f27e60f266fc117a` | `77778762f0d9f00ff2dd9beebdfb27fa947316cbc95e30f6b3b4bdb6cfd13886` |
| `docs/design/system/assets/Lockup/lockup@2x.png` | design-system asset `06685d3caf23ff741932e11427f387fa` | `53e0da965d74028b9f4e6a86c220cd5c1ead53447da17058aa19500dd9b50f10` |
| `docs/design/system/assets/Lockup/lockup@3x.png` | design-system asset `aac932d33895dfa13dadc5a029a2dd13` | `9625a6af6e53776ced4c8f9f4d677091f5ca51800da7a16176b592efa5c55ac0` |
| `docs/design/system/assets/Lockup/README.md` | design system `project/assets/Lockup/README.md` | `ceb21b84ce2127383c81682a2c7bf1071256837a009b84c5c2c4e77c16938e78` |
| `docs/design/system/assets/Lockup/wordmark.svg` | design-system asset `122c7aa06d41b2921cf9dedffe3aa630` | `9907485394944089f685a32bbe7218b038e7304620632903f50b4c96ddf7f679` |
| `docs/design/system/assets/Pieces/black-bishop.svg` | design-system asset `f9a03707c34a71576c387dc022d593a6` | `4d5856096d41582694b646e22c09d342d95c78cee32cbc3934aef5e7527bca51` |
| `docs/design/system/assets/Pieces/black-king.svg` | design-system asset `7da662fda8a3523bfaca2db5e9805a18` | `41addca53fa9f61f39bcb9e8ebe3a5c6849de580705daa6d4d95d97d75eb86a1` |
| `docs/design/system/assets/Pieces/black-knight.svg` | design-system asset `5cab68022fa3b393cd1b88565faa18e7` | `775355c329e700aaac499b1b38b3e15bd886589b7740bdfd36955dd5002f87b2` |
| `docs/design/system/assets/Pieces/black-pawn.svg` | design-system asset `1902b163963b150738177aebdd6461b5` | `bf3b9cc12b6a50f7dcdeacf3f2aa766d78044ef24175b5db5c021f5c230c5014` |
| `docs/design/system/assets/Pieces/black-queen.svg` | design-system asset `becb3edd5008a51c0c336d082f2bc376` | `4b107d40932fed659f1abdb670bb52fe9bad5d6aa5fbcdbcd02d07b5a4ed878b` |
| `docs/design/system/assets/Pieces/black-rook.svg` | design-system asset `7e17ae4d6285d787907901049afca2b1` | `f9e0d5e1ef48aba76238411eb036472840c669feae47cc49e4a509ef526064e8` |
| `docs/design/system/assets/Pieces/README.md` | design system `project/assets/Pieces/README.md` | `f465211c72db98fd6ab834878478e02ce95c713ff612f2be240744125a6f7d9e` |
| `docs/design/system/assets/Pieces/white-bishop.svg` | design-system asset `7d6bd44b254b874092fdde48d48227ca` | `fc6cde5adbbcd3111e69b0abbd6fca68c77a95a028ffc16671523e7b9aa79c60` |
| `docs/design/system/assets/Pieces/white-king.svg` | design-system asset `17767a6286b8ab1bc5d08604d28ef19e` | `0ed84d7a700a97ab8337e11329ae5461a40b68649d3aaea67cd35a4ccb821dc4` |
| `docs/design/system/assets/Pieces/white-knight.svg` | design-system asset `b6882f29303487fc2e975e761dfefa81` | `355a7634e449eb3a48aaafac403fc707b2c1556bf4f4a8de76c3165ac9ac3c69` |
| `docs/design/system/assets/Pieces/white-pawn.svg` | design-system asset `bd15514ee04679babd124f902fdcaefb` | `e1f8cfe443295da889cb0d5046f2215488d1a1e3032b3460528f83aea698c3bf` |
| `docs/design/system/assets/Pieces/white-queen.svg` | design-system asset `cef94efd83e3ed387c3b28d6c6487452` | `741f13f9b66e1f61e4f2c8f72407eb4b090664a379880a8dc4dcdb96a29117a5` |
| `docs/design/system/assets/Pieces/white-rook.svg` | design-system asset `4d8efee837e2ba2f62e71031025824f8` | `d1505850611a9e8060a8dc330a0800579fcbce1001f653976e68ad592a5db7c1` |
| `docs/design/system/components/AnswerButtons/preview.html` | design system `project/components/AnswerButtons/preview.html` | `a9b4202ee5ff078ae3bcbc52fff7d2632b3fd0ebf39915f791faf97959e70e48` |
| `docs/design/system/components/AnswerButtons/README.md` | design system `project/components/AnswerButtons/README.md` | `63820b8a4e16283d5c7120152273457c1ca3becd25a90508f560d4e7eff6144d` |
| `docs/design/system/components/Banner/preview.html` | design system `project/components/Banner/preview.html` | `e678a085bd54c23b1290922baa8783abac1a3645213ca94568f9b8f2e3e8edf2` |
| `docs/design/system/components/Banner/README.md` | design system `project/components/Banner/README.md` | `7d62104b620b44b9773db9f82b9fe487841964779782339579d08eda5bc3ead9` |
| `docs/design/system/components/Board/preview.html` | design system `project/components/Board/preview.html` | `0cc6213018d2beed106ed091cdccf743fd04f0047e8efb9b4329d36d3518e338` |
| `docs/design/system/components/Board/README.md` | design system `project/components/Board/README.md` | `5c25ab86fb4ca387963b4d695910b112e5dd635624e2aaf11fa8457631d88542` |
| `docs/design/system/components/Button/preview.html` | design system `project/components/Button/preview.html` | `c2c581b0067ba21bb4ec546c28d45035fda9a50d76f05f8c3d2ea7fdc75f2028` |
| `docs/design/system/components/Button/README.md` | design system `project/components/Button/README.md` | `cf786a457144fa703f2b619fc1fa99c2084bc4698f23ccd3da27d8f886ed73ba` |
| `docs/design/system/components/Captures/preview.html` | design system `project/components/Captures/preview.html` | `3d62a733f3c3ef9b823f1adacf3a070d65e9c38cbef2edd05d08ebc3d4fd4cea` |
| `docs/design/system/components/Captures/README.md` | design system `project/components/Captures/README.md` | `6a8b0b0220f221b355b5b2d6a91be4f5e380db9f489e7d6109a4fe8aa4ecf6f3` |
| `docs/design/system/components/ConfirmDialog/preview.html` | design system `project/components/ConfirmDialog/preview.html` | `84110b0f361c1534f736416849afb90f03ead3c8f871db76da2505d4e5c0aea9` |
| `docs/design/system/components/ConfirmDialog/README.md` | design system `project/components/ConfirmDialog/README.md` | `9e7d567a1a9f4a88d71499bbae0dfea233925a1fd5de8526d3a901dc729dcb80` |
| `docs/design/system/components/ConnectionChip/preview.html` | design system `project/components/ConnectionChip/preview.html` | `5490627a2cad0bf17d4e75ee2493806e61ba9d9ae607ec3627cdf52da0ac277d` |
| `docs/design/system/components/ConnectionChip/README.md` | design system `project/components/ConnectionChip/README.md` | `5d4a087c28b779724637da460e8b46b024363ba07ff0c0d285f47f2ea37b02e0` |
| `docs/design/system/components/Cover/preview.html` | design system `project/components/Cover/preview.html` | `d1aa56a06472d4c669d29600edb6ca586f16db091eba9c14fa85def7b5420eea` |
| `docs/design/system/components/Cube/preview.html` | design system `project/components/Cube/preview.html` | `e339de14264aab37108c7d7a55fa8c99dff368b82597b5608bde8873fce5cdab` |
| `docs/design/system/components/Cube/README.md` | design system `project/components/Cube/README.md` | `60651c4faa0198f38be41d425aa06a122581885c44b58f96d903379114d2eeaf` |
| `docs/design/system/components/GameScreen/preview.html` | design system `project/components/GameScreen/preview.html` | `c599a8e8ca17a548925050cda13501e3c22913f414316891b9ddb9b573b83997` |
| `docs/design/system/components/GameScreen/README.md` | design system `project/components/GameScreen/README.md` | `e9d75e2aa6c16544d79882941b7b7fc6bc449094b71eda7c87c3de055b8feb15` |
| `docs/design/system/components/Ledger/preview.html` | design system `project/components/Ledger/preview.html` | `2e23dc07797c17f416d6f601dce92d76e821fa5916ae75527bb854a2b2a42f6c` |
| `docs/design/system/components/Ledger/README.md` | design system `project/components/Ledger/README.md` | `fb46ac75b61bbca23a330d71ee6ff5b7e7bf8cdaaf49d0d5b35ad0c0eaeef362` |
| `docs/design/system/components/ModeOption/preview.html` | design system `project/components/ModeOption/preview.html` | `a1d04cd4cb2548a47e7a73e126367bb6a92722b33e2a8d0ce290574104bb0dd6` |
| `docs/design/system/components/ModeOption/README.md` | design system `project/components/ModeOption/README.md` | `213f632dd33d7c04c516cfed2b4696d6a373585adc563040b499d1f0ff5b74b4` |
| `docs/design/system/components/MoreSheet/preview.html` | design system `project/components/MoreSheet/preview.html` | `bf8f713214287306e0b5e409c8a21b817eedb908ca17fd6faacb60e65832226b` |
| `docs/design/system/components/MoreSheet/README.md` | design system `project/components/MoreSheet/README.md` | `56fa988e42a267fab733a1cd908da38f9e42cf40f38669455bfb7638116519d9` |
| `docs/design/system/components/NavBar/preview.html` | design system `project/components/NavBar/preview.html` | `4648c3c593bcd57ae5c80dd21ec891f6e8ebfe069e9569c235acd9b6ddc2cefb` |
| `docs/design/system/components/NavBar/README.md` | design system `project/components/NavBar/README.md` | `43a8ecf31b616782db8de64d281bd3b5b8b5c82b8af045088652bdd4695d894b` |
| `docs/design/system/components/PlayerStrip/preview.html` | design system `project/components/PlayerStrip/preview.html` | `d6e2b73e8a717c2db90a30f7cdc4d17233a35cdaa535d9e3aefdbdd790379e6e` |
| `docs/design/system/components/PlayerStrip/README.md` | design system `project/components/PlayerStrip/README.md` | `944e4084a887bb2de9b73c1e7c112a09b33247ea05887003fd4dbd6d23d3218b` |
| `docs/design/system/components/Wordmark/preview.html` | design system `project/components/Wordmark/preview.html` | `3865fff0da9d54ab887f1187ed998a14876b0e9125867db8798fb6dc6a789bcf` |
| `docs/design/system/components/Wordmark/README.md` | design system `project/components/Wordmark/README.md` | `8a11be610a6886c8c03c74fb4e7b320a3296cb04709dd111fc33b4a07ad846f7` |
| `docs/design/system/design-system.json` | design system `project/design-system.json` | `5efd3a0029a472fa288f9d21b08a9dbf1f9200c88f67fe84905fde11e95c238f` |
| `docs/design/system/README.md` | design system `project/README.md` | `357fdbe4e5b5b8306f8b35d1334a05adce06c22f092dd18ab576319270c1a60b` |
| `docs/design/system/tokens.css` | design system `project/tokens.css` | `fbe300e7d613735f01b47fef002bbab8fc05fbb4694a241ab75937f4b55866bd` |
| `docs/design/system/tokens.json` | design system `project/tokens.json` | `b2c5a7c3bd1c64abe58cfee023c19b45b4d5358ce469db8ab998d96948934b81` |

## Next pull

1. Call `list_files` and `list_assets` on the canvas and the design system. Fetch only the files and assets whose sha256 differs from this table, plus any new file on the build pages, anything they import or reference, and any new design-system file.
2. Read the doc with `sinceRev` set to its saved rev and regenerate `handoff.md`.
3. Recheck each erratum against the new handoff, and drop the ones it fixes.
4. Update this manifest. Summarise what changed since the last pull, and list anything that couldn't be fetched.
