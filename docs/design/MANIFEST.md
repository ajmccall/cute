# Design pull manifest

Pulled: 2026-12-17

These files are copies of three Claude artifacts. Each is private to Alasdair, so its link opens only for him. **Never edit the copies here:** change the artifacts, then pull again.

**What owns what.** The schema in `docs/schema/` owns behaviour: what players can do and the game rules. These files are the design reference: how it looks, lays out, moves and feels. Where the handoff describes a behaviour or rule that the schema lacks, it is a proposal until a schema change is approved through the feature process (see [Which of three visual directions should Cute pursue?](https://github.com/ajmccall/cute/issues/140)). Within the design, `handoff.md` wins over the screens and the prototype.

## Sources

| Artifact | Link | Id | Version |
| --- | --- | --- | --- |
| Handoff doc (Claude Doc) | https://claude.ai/artifact/NWAZ8myCkKnQaJLWtJVxhb | doc `ae225e7b-96f2-4d3a-8420-cf56abd650fe`, tab `cfc41d5b-63f8`, body node `6a552a02-7f04` | rev 23 |
| Design canvas | https://claude.ai/artifact/Jv1nMscPd2yH1Ve6HjLQxM | slug `9112424d-88af-4f1c-9097-e5bc29ce1a1e` | `1797536483-67d8` |
| Design system | https://claude.ai/artifact/Q9j6yTtmTrj9YdGS5rAiTA | slug `bb7a1613-2f06-4f73-a71b-e3823f968669` | `1797531501-993a` |

## How this pull was made

- **Handoff:** read from the doc body (rev 23) and converted to Markdown. Docs export returns the file only as inline base64, which can't be written to disk faithfully. One embedded diagram, "cube places · 5 places, 7 moves", is left as a placeholder line. On the next pull, read with `sinceRev: 23`.
- **Canvas:** `canvas.json`, `Prototype.dc.html` and every `S-*` and `X-*` frame. The earlier explorations are skipped: the A-, B-, C-, K-, V- and P- frames, Board, Cube, Captures and Main. The pulled files reference only 4 image blobs. Each is saved as `assets/<id>.svg`, and each is byte-identical to a design-system piece.
- **Design system:** everything under `project/` is saved under `docs/design/system/`, plus the 14 uploaded SVGs, named as in `design-system.json`.
- **Checking:** every file's sha256 is the one listed by `list_files` or `list_assets`, except `handoff.md`, which is generated. The SVGs were checked against `list_assets` after writing.
- **Couldn't fetch:** nothing.

## Files

| Saved as | Source | sha256 |
| --- | --- | --- |
| `docs/design/handoff.md` | doc rev 23 (converted) | `c190e2f5f0e232beaa37e5fced0727cfe4e27703c0487858fc0afaee556ee75d` (generated; compare the rev, not this) |
| `docs/design/canvas/Prototype.dc.html` | canvas `project/Prototype.dc.html` | `f1da40cff1f6dd365e8c87c18a1c6820d297c1134416cb4a9729b5e11e7d5568` |
| `docs/design/canvas/S-Answer.dc.html` | canvas `project/S-Answer.dc.html` | `3ea4b404650d056a7a4aeb82637c891397f6661eb127c668a5f8c4181e5f3f5c` |
| `docs/design/canvas/S-AutoAnswered.dc.html` | canvas `project/S-AutoAnswered.dc.html` | `a3d689cca755e2af79b876e8ee550ae9532dc73b6f4fd221ab94869dc0905435` |
| `docs/design/canvas/S-AutoBoth.dc.html` | canvas `project/S-AutoBoth.dc.html` | `cc57bbabee61e4ba43a220d635e9098add4aa838f677975191e602ebe29f582f` |
| `docs/design/canvas/S-AutoChoose.dc.html` | canvas `project/S-AutoChoose.dc.html` | `5072c20a4202f35c4bc6e06e23b4be2ba3354c302d821a8a006414a5563ca2ae` |
| `docs/design/canvas/S-AutoDraw.dc.html` | canvas `project/S-AutoDraw.dc.html` | `a109476859692a7a67767a24a22d03a7cb36334094e0ab1b8705679ba57343e0` |
| `docs/design/canvas/S-AutoResult.dc.html` | canvas `project/S-AutoResult.dc.html` | `1f90cbc820148fd1278c1fdfbb47e9ea7def16ec7da8a5173e1e7a6dbcd6381a` |
| `docs/design/canvas/S-DrawAnswer.dc.html` | canvas `project/S-DrawAnswer.dc.html` | `1fcddec0bdaf56a3f60cdf123373caa2ffb77ff90b18d4a06f1bafcfb3845673` |
| `docs/design/canvas/S-DrawDeclined.dc.html` | canvas `project/S-DrawDeclined.dc.html` | `de7dff67633633864bb97e79706570385c605d00be9f09578e0afd1746788f9a` |
| `docs/design/canvas/S-DrawLapsed.dc.html` | canvas `project/S-DrawLapsed.dc.html` | `d9764c5140e6850bff5bda979156447e1458d612b7d081c2e102b652a1ea58ff` |
| `docs/design/canvas/S-DrawResult.dc.html` | canvas `project/S-DrawResult.dc.html` | `3734dcb25c0a166f58cd8d8e0887d3c03b5b6e8daab686ebe172bcb101045c80` |
| `docs/design/canvas/S-DrawSent.dc.html` | canvas `project/S-DrawSent.dc.html` | `40b40dac99d708293f77c2123b8a4dd68b9be65290d795aaba358618a8115d80` |
| `docs/design/canvas/S-DrawWaiting.dc.html` | canvas `project/S-DrawWaiting.dc.html` | `35db486e002545b92c66a99cf9e0381fa89c2da3dee7cba6aee39b9aa05cb432` |
| `docs/design/canvas/S-Gone.dc.html` | canvas `project/S-Gone.dc.html` | `77707d28214e67733a6b01d75f6a49433c63b8ab78a4c8eb51d73cd4553585d0` |
| `docs/design/canvas/S-Home.dc.html` | canvas `project/S-Home.dc.html` | `cb6992531804f61de5c95869b5b3f4eecc1d2a1d9c52e395d336ffc83b05daeb` |
| `docs/design/canvas/S-Join.dc.html` | canvas `project/S-Join.dc.html` | `6dfd191372f3f72d02ca10037168da36e1ad15f0ca83e09f8962c721f5083740` |
| `docs/design/canvas/S-JoinRefused.dc.html` | canvas `project/S-JoinRefused.dc.html` | `9ce5f2c17fe925ab39198cffed0183b596a4b44885c278f80a78ec3835110123` |
| `docs/design/canvas/S-JoinUnreached.dc.html` | canvas `project/S-JoinUnreached.dc.html` | `155b74c18163ed6a56e9b8bd087b1861cbb7d41ddd08e7aaa79cb14e32947eda` |
| `docs/design/canvas/S-Joining.dc.html` | canvas `project/S-Joining.dc.html` | `4c648a6ea445f844189b9b51bed8625e651249a071926760260f46f41bdb9d0f` |
| `docs/design/canvas/S-Launch.dc.html` | canvas `project/S-Launch.dc.html` | `20a6db0a0c62f49de0ec8ed2971e9cff93133029070db8ec9451cd1ec068b6d8` |
| `docs/design/canvas/S-Loading.dc.html` | canvas `project/S-Loading.dc.html` | `fe15f5facb0e2af3a8355a45560ae6eff176d52086147989a570071c947afd21` |
| `docs/design/canvas/S-More.dc.html` | canvas `project/S-More.dc.html` | `ceaf3222f136e4755bef49800cd27707d3bcbd77465cfb9482ae82cd8e4cff36` |
| `docs/design/canvas/S-Name.dc.html` | canvas `project/S-Name.dc.html` | `3a7cde0ee0a45bc16844dc2cea3c21b0502972b20012ea59258769527e34d92d` |
| `docs/design/canvas/S-NotSent.dc.html` | canvas `project/S-NotSent.dc.html` | `978bdb894b1cdcbe4e12b1ee3d72501eb71ff15dccb470d35fdfefd75b18905d` |
| `docs/design/canvas/S-Offered.dc.html` | canvas `project/S-Offered.dc.html` | `1f1a6b802f20dacff97106d0eaba7e77ca9481c0c2d1ba1def70507450108788` |
| `docs/design/canvas/S-Offline.dc.html` | canvas `project/S-Offline.dc.html` | `d44bda1af4c1f003659c3790d574a002b1d15943d7f156bff7ae7e7cfc1bea41` |
| `docs/design/canvas/S-PPAutoBlack.dc.html` | canvas `project/S-PPAutoBlack.dc.html` | `3b6971afbdc3c59b218e3d15fa3e5dee3929e945a768fbba7a844e456662fcc8` |
| `docs/design/canvas/S-PPAutoDraw.dc.html` | canvas `project/S-PPAutoDraw.dc.html` | `c6c0cd75b94176182ac78caa8b8ed48f2eb78991bcd84e2ae1407643b667fa07` |
| `docs/design/canvas/S-PPAutoWhite.dc.html` | canvas `project/S-PPAutoWhite.dc.html` | `e495f91910c8da6513af00abd5857e43df43f2862cc7ae4e5d5cee422171a98a` |
| `docs/design/canvas/S-PPGameOver.dc.html` | canvas `project/S-PPGameOver.dc.html` | `03357b4ae76d2f3b66d9e3082bb2b192a2054ae3272cf96be0b70caa52549184` |
| `docs/design/canvas/S-PPMatchOver.dc.html` | canvas `project/S-PPMatchOver.dc.html` | `d53ef59c1a6c53179a002604652946862d4c91bdbabb4670fc29432f9d3d4beb` |
| `docs/design/canvas/S-PPMore.dc.html` | canvas `project/S-PPMore.dc.html` | `5b4033ced41b032bf503de3288b1e869b86d2007975d08fed838700f3cde41d9` |
| `docs/design/canvas/S-PPMove.dc.html` | canvas `project/S-PPMove.dc.html` | `aa824d0f4b8c725646dba42ee92ca4ff5eb0795fcd1f40f1a986ecb0bc1894b7` |
| `docs/design/canvas/S-PPNewMatch.dc.html` | canvas `project/S-PPNewMatch.dc.html` | `9275494e87dac25f33aaea3a84f4cf4dd0f1c411f79022a533e743d12d131524` |
| `docs/design/canvas/S-PPPending.dc.html` | canvas `project/S-PPPending.dc.html` | `6de973be5796ef3b66c03c9aa6a5aad5a3052321b2c458297efbf8dffffcae0b` |
| `docs/design/canvas/S-Promote.dc.html` | canvas `project/S-Promote.dc.html` | `86bd9ece346ff985cb508e7f9c9ca010fee3b7e1be6fa927c21689a8fec9b726` |
| `docs/design/canvas/S-ResignConfirm.dc.html` | canvas `project/S-ResignConfirm.dc.html` | `24a81ff59e6116eb154c3d8907ee1f6d251787174308f6d157b3ec81b048397d` |
| `docs/design/canvas/S-ResultWin.dc.html` | canvas `project/S-ResultWin.dc.html` | `1a74a5ce05fb56471489a1d7577e581dc72a19dc1b8f6460b3832bde1a5ba186` |
| `docs/design/canvas/S-Resume.dc.html` | canvas `project/S-Resume.dc.html` | `d56590ffa6219721fe0f9807c478136acfeefb337c36fb265aa2e6016159316c` |
| `docs/design/canvas/S-Select.dc.html` | canvas `project/S-Select.dc.html` | `1262e6d9c028425318a36c11289d13e1c92335139508ad403bdcb2df4774b727` |
| `docs/design/canvas/S-Sending.dc.html` | canvas `project/S-Sending.dc.html` | `5e5fa3c8fe4b76efd01d6e8cf1dfffa047de19bc3cee32bb8c349a8c493eac25` |
| `docs/design/canvas/S-Taken.dc.html` | canvas `project/S-Taken.dc.html` | `00d7eef1cce18562fe570a170fef3e007ee1de1c1740be240a1856e24fd3a209` |
| `docs/design/canvas/S-TheirMove.dc.html` | canvas `project/S-TheirMove.dc.html` | `00812683ed5a61fcbc83824ca49794b2c2c93a5f8fa5ebddcdabc025e9a8702e` |
| `docs/design/canvas/S-TheyTook.dc.html` | canvas `project/S-TheyTook.dc.html` | `9275cdd89b63167785e0fca4b3d91fd277e9e74a655e67e6d284860e57667df9` |
| `docs/design/canvas/S-Waiting.dc.html` | canvas `project/S-Waiting.dc.html` | `cb968149d263e480a77dadb02bc94af6d1d635dd3bc25f4dd29a6dd0ff0d8d28` |
| `docs/design/canvas/S-YourMove.dc.html` | canvas `project/S-YourMove.dc.html` | `1377672f3432b660d894c22ab4299e9ea028beeacc13ad9788a3ad791eca9d51` |
| `docs/design/canvas/X-Answer.dc.html` | canvas `project/X-Answer.dc.html` | `5ca452ed4b1da1d7959a43b8e15aedba00413e0c2101d56dac97e26b7f9c3535` |
| `docs/design/canvas/X-Auto.dc.html` | canvas `project/X-Auto.dc.html` | `7cc4827f3a7f1737dd38d71854993fd278e0799339c2f11c13a24fc1937d3015` |
| `docs/design/canvas/X-More.dc.html` | canvas `project/X-More.dc.html` | `5fe0f0d0d3f780db00add0ae3c5131f4ed97e2a89c2ee1d8da6d9968dc85961f` |
| `docs/design/canvas/X-PPAnswer.dc.html` | canvas `project/X-PPAnswer.dc.html` | `d4c709a6771bae5db02f5480ec14844b6c5603551c09760ff10c3453ae776ce7` |
| `docs/design/canvas/X-YourMove.dc.html` | canvas `project/X-YourMove.dc.html` | `c0518a8ff3ce41eba5c12cf96c0b5a954ddd2b0b55e0d13fe54867282d39b603` |
| `docs/design/canvas/canvas.json` | canvas `project/canvas.json` | `798409c6cb874fa51da4e6a71e011e886858e9dcb0e01e6119cd04f6e1b0eb13` |
| `docs/design/canvas/assets/2834f8388fc613f0ff2bdf894d241dd7.svg` | canvas asset `2834f8388fc613f0ff2bdf894d241dd7` (black bishop) | `4d5856096d41582694b646e22c09d342d95c78cee32cbc3934aef5e7527bca51` |
| `docs/design/canvas/assets/5db0f22a2b37b272c6efc4c41a0352cf.svg` | canvas asset `5db0f22a2b37b272c6efc4c41a0352cf` (black knight) | `775355c329e700aaac499b1b38b3e15bd886589b7740bdfd36955dd5002f87b2` |
| `docs/design/canvas/assets/e5ac05430510ca24b7129c9dbfdc6a5a.svg` | canvas asset `e5ac05430510ca24b7129c9dbfdc6a5a` (black queen) | `4b107d40932fed659f1abdb670bb52fe9bad5d6aa5fbcdbcd02d07b5a4ed878b` |
| `docs/design/canvas/assets/ec129b1f49a0e6add0e246fb2f59ea6f.svg` | canvas asset `ec129b1f49a0e6add0e246fb2f59ea6f` (black rook) | `f9e0d5e1ef48aba76238411eb036472840c669feae47cc49e4a509ef526064e8` |
| `docs/design/system/README.md` | design system `project/README.md` | `fef638556bdafae5305801e1303b85feabcb3bfd810032e3765996b9d96b19a5` |
| `docs/design/system/design-system.json` | design system `project/design-system.json` | `e293081ed5414ff41d81221ab7c6fb1f8ec03ecf0b3cc825b1ec66100fc006c6` |
| `docs/design/system/tokens.css` | design system `project/tokens.css` | `bab0a00f460760631551ec0e584128479838a36e7bd049f6b6aa7a8436d0d0d4` |
| `docs/design/system/tokens.json` | design system `project/tokens.json` | `b4aeda71ae328e6606cf4ccebb4a05cc817984782cdb139cda2d0b565c2b1bc1` |
| `docs/design/system/assets/Brand/README.md` | design system `project/assets/Brand/README.md` | `f9e9fc617831fd1a170fde4c86ab835b6f5d60913feb6a09ca060203700f3b46` |
| `docs/design/system/assets/Brand/app-icon.svg` | design-system asset `46020c491e2bebb9558cb18b90f8ec9f` | `d56d621c110efac33a559fec69fd4c936dbebf8df5c91f1cd12b1ab02614d2b0` |
| `docs/design/system/assets/Brand/mark.svg` | design-system asset `7373c1128f2c9e6d3f6831887682d105` | `2280d9909c857c0c3d29563ed608ad617f752f225fc145ecbade015b3717260c` |
| `docs/design/system/assets/Pieces/README.md` | design system `project/assets/Pieces/README.md` | `f465211c72db98fd6ab834878478e02ce95c713ff612f2be240744125a6f7d9e` |
| `docs/design/system/assets/Pieces/black-bishop.svg` | design-system asset `f9a03707c34a71576c387dc022d593a6` | `4d5856096d41582694b646e22c09d342d95c78cee32cbc3934aef5e7527bca51` |
| `docs/design/system/assets/Pieces/black-king.svg` | design-system asset `7da662fda8a3523bfaca2db5e9805a18` | `41addca53fa9f61f39bcb9e8ebe3a5c6849de580705daa6d4d95d97d75eb86a1` |
| `docs/design/system/assets/Pieces/black-knight.svg` | design-system asset `5cab68022fa3b393cd1b88565faa18e7` | `775355c329e700aaac499b1b38b3e15bd886589b7740bdfd36955dd5002f87b2` |
| `docs/design/system/assets/Pieces/black-pawn.svg` | design-system asset `1902b163963b150738177aebdd6461b5` | `bf3b9cc12b6a50f7dcdeacf3f2aa766d78044ef24175b5db5c021f5c230c5014` |
| `docs/design/system/assets/Pieces/black-queen.svg` | design-system asset `becb3edd5008a51c0c336d082f2bc376` | `4b107d40932fed659f1abdb670bb52fe9bad5d6aa5fbcdbcd02d07b5a4ed878b` |
| `docs/design/system/assets/Pieces/black-rook.svg` | design-system asset `7e17ae4d6285d787907901049afca2b1` | `f9e0d5e1ef48aba76238411eb036472840c669feae47cc49e4a509ef526064e8` |
| `docs/design/system/assets/Pieces/white-bishop.svg` | design-system asset `7d6bd44b254b874092fdde48d48227ca` | `fc6cde5adbbcd3111e69b0abbd6fca68c77a95a028ffc16671523e7b9aa79c60` |
| `docs/design/system/assets/Pieces/white-king.svg` | design-system asset `17767a6286b8ab1bc5d08604d28ef19e` | `0ed84d7a700a97ab8337e11329ae5461a40b68649d3aaea67cd35a4ccb821dc4` |
| `docs/design/system/assets/Pieces/white-knight.svg` | design-system asset `b6882f29303487fc2e975e761dfefa81` | `355a7634e449eb3a48aaafac403fc707b2c1556bf4f4a8de76c3165ac9ac3c69` |
| `docs/design/system/assets/Pieces/white-pawn.svg` | design-system asset `bd15514ee04679babd124f902fdcaefb` | `e1f8cfe443295da889cb0d5046f2215488d1a1e3032b3460528f83aea698c3bf` |
| `docs/design/system/assets/Pieces/white-queen.svg` | design-system asset `cef94efd83e3ed387c3b28d6c6487452` | `741f13f9b66e1f61e4f2c8f72407eb4b090664a379880a8dc4dcdb96a29117a5` |
| `docs/design/system/assets/Pieces/white-rook.svg` | design-system asset `4d8efee837e2ba2f62e71031025824f8` | `d1505850611a9e8060a8dc330a0800579fcbce1001f653976e68ad592a5db7c1` |
| `docs/design/system/components/AnswerButtons/README.md` | design system `project/components/AnswerButtons/README.md` | `63820b8a4e16283d5c7120152273457c1ca3becd25a90508f560d4e7eff6144d` |
| `docs/design/system/components/AnswerButtons/preview.html` | design system `project/components/AnswerButtons/preview.html` | `a9b4202ee5ff078ae3bcbc52fff7d2632b3fd0ebf39915f791faf97959e70e48` |
| `docs/design/system/components/Banner/README.md` | design system `project/components/Banner/README.md` | `7d62104b620b44b9773db9f82b9fe487841964779782339579d08eda5bc3ead9` |
| `docs/design/system/components/Banner/preview.html` | design system `project/components/Banner/preview.html` | `e678a085bd54c23b1290922baa8783abac1a3645213ca94568f9b8f2e3e8edf2` |
| `docs/design/system/components/Board/README.md` | design system `project/components/Board/README.md` | `6c15fc7cb010d79f867c29f5bcc77727ed53499419be908e93332f1a26bb2e98` |
| `docs/design/system/components/Board/preview.html` | design system `project/components/Board/preview.html` | `b1fd92b00121e50049132971b108150893e36891eb3e8f2e1c7ae146c59be60f` |
| `docs/design/system/components/Button/README.md` | design system `project/components/Button/README.md` | `9e56313e2c24935b75a30569bd1f338be0ac3029a79bb89e1e670d26aeba4162` |
| `docs/design/system/components/Button/preview.html` | design system `project/components/Button/preview.html` | `c2c581b0067ba21bb4ec546c28d45035fda9a50d76f05f8c3d2ea7fdc75f2028` |
| `docs/design/system/components/Captures/README.md` | design system `project/components/Captures/README.md` | `6a8b0b0220f221b355b5b2d6a91be4f5e380db9f489e7d6109a4fe8aa4ecf6f3` |
| `docs/design/system/components/Captures/preview.html` | design system `project/components/Captures/preview.html` | `3d62a733f3c3ef9b823f1adacf3a070d65e9c38cbef2edd05d08ebc3d4fd4cea` |
| `docs/design/system/components/ConfirmDialog/README.md` | design system `project/components/ConfirmDialog/README.md` | `bccfec549b36997bb114f4b5cabb00e88a3f391e9294471cbde8f4eb6f443877` |
| `docs/design/system/components/ConfirmDialog/preview.html` | design system `project/components/ConfirmDialog/preview.html` | `84110b0f361c1534f736416849afb90f03ead3c8f871db76da2505d4e5c0aea9` |
| `docs/design/system/components/ConnectionChip/README.md` | design system `project/components/ConnectionChip/README.md` | `5d4a087c28b779724637da460e8b46b024363ba07ff0c0d285f47f2ea37b02e0` |
| `docs/design/system/components/ConnectionChip/preview.html` | design system `project/components/ConnectionChip/preview.html` | `5490627a2cad0bf17d4e75ee2493806e61ba9d9ae607ec3627cdf52da0ac277d` |
| `docs/design/system/components/Cover/preview.html` | design system `project/components/Cover/preview.html` | `d1aa56a06472d4c669d29600edb6ca586f16db091eba9c14fa85def7b5420eea` |
| `docs/design/system/components/Cube/README.md` | design system `project/components/Cube/README.md` | `ae3505734dfa7ff1f7a730fe29ec4e25faf9505dbe79c75235f0970f75b1075f` |
| `docs/design/system/components/Cube/preview.html` | design system `project/components/Cube/preview.html` | `e339de14264aab37108c7d7a55fa8c99dff368b82597b5608bde8873fce5cdab` |
| `docs/design/system/components/GameScreen/README.md` | design system `project/components/GameScreen/README.md` | `df571b6436a6545824b214b1e815f48c617ec13ce9c9d9ebde7858c06e70e76f` |
| `docs/design/system/components/GameScreen/preview.html` | design system `project/components/GameScreen/preview.html` | `c599a8e8ca17a548925050cda13501e3c22913f414316891b9ddb9b573b83997` |
| `docs/design/system/components/Ledger/README.md` | design system `project/components/Ledger/README.md` | `fb46ac75b61bbca23a330d71ee6ff5b7e7bf8cdaaf49d0d5b35ad0c0eaeef362` |
| `docs/design/system/components/Ledger/preview.html` | design system `project/components/Ledger/preview.html` | `2e23dc07797c17f416d6f601dce92d76e821fa5916ae75527bb854a2b2a42f6c` |
| `docs/design/system/components/ModeOption/README.md` | design system `project/components/ModeOption/README.md` | `213f632dd33d7c04c516cfed2b4696d6a373585adc563040b499d1f0ff5b74b4` |
| `docs/design/system/components/ModeOption/preview.html` | design system `project/components/ModeOption/preview.html` | `a1d04cd4cb2548a47e7a73e126367bb6a92722b33e2a8d0ce290574104bb0dd6` |
| `docs/design/system/components/MoreSheet/README.md` | design system `project/components/MoreSheet/README.md` | `6b04c58b6b010fc56f0992a3ab57d75a98d5dbc7bd11498c748abfaa4f15cd9f` |
| `docs/design/system/components/MoreSheet/preview.html` | design system `project/components/MoreSheet/preview.html` | `acfb87e6391849d444f7eef2322a6891a9c4d8b5bf26ced87c82c71b72f9918e` |
| `docs/design/system/components/NavBar/README.md` | design system `project/components/NavBar/README.md` | `b0a9417294692005d86b620a18a612f284836fe4fdbf154f939d4edd3e4a4f40` |
| `docs/design/system/components/NavBar/preview.html` | design system `project/components/NavBar/preview.html` | `b1c90300c9a76519a4780f8b9f1a71f745762da4e6fa005380b840bd701285cc` |
| `docs/design/system/components/PlayerStrip/README.md` | design system `project/components/PlayerStrip/README.md` | `4b4294a81a28a0322e5b3065fb8f13ad284c655922b0cb93f144dcd92b6d0eee` |
| `docs/design/system/components/PlayerStrip/preview.html` | design system `project/components/PlayerStrip/preview.html` | `e7d0944d9f48f4539dd02e75fb66b1ba37ae69be3b976c508266a34e9a3b2a1c` |
| `docs/design/system/components/Wordmark/README.md` | design system `project/components/Wordmark/README.md` | `a43bb0a552a38e5e944a4d5db064b60fcb280085cc375e99d9f4529323ce90f8` |
| `docs/design/system/components/Wordmark/preview.html` | design system `project/components/Wordmark/preview.html` | `40a40a9f3581189e101533fcedc527c7f1d906377176ff75adae09e4c442f0a8` |

## Next pull

1. Call `list_files` and `list_assets` on the canvas and the design system. Fetch only the files and assets whose sha256 differs from this table, plus any new `S-*` or `X-*` frame or new design-system file.
2. Read the doc with `sinceRev` set to its saved rev and regenerate `handoff.md`.
3. Update this manifest. Summarise what changed since the last pull, and list anything that couldn't be fetched.
