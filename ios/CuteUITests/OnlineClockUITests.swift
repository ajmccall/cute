import XCTest

/// Each Player's Clock on the online board (online-game#C38, C39 and C64 to C71), driven through the real screens with a
/// scripted service. The screens the design draws are captured under their images' numbers (docs/design, 1.4, 2.1 to 2.7,
/// 3.2, 3.7, 4.1, 5.4, 5.8, 7.1, 8.10, 11.12 and 11.13), in each image's own position and from Black's phone.
final class OnlineClockUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    private static let afterE4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1"
    private static let afterNf3 = "rnbqkbnr/pppp1ppp/8/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 1 2"
    private static let afterNc6 = "r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3"
    private static let later = "r2qr1k1/pp2bppp/2p2n2/8/2BP4/2P2N2/PP1N2PP/R2QR1K1 b - - 3 15"
    private static let captures = ["white": ["pawn", "pawn", "knight", "bishop"], "black": ["pawn", "pawn", "bishop"]]

    /// Black's phone at the images' stake of 4, with the cube on Black's side and these times left, in seconds.
    @MainActor private static func game(_ fen: String, white: Int, black: Int, running: String?,
                                        _ overrides: [String: Any] = [:]) throws -> [String: Any] {
        let blackToMove = fen.contains(" b ")
        return try BoardRobot.onlineGame(seat: "black", [
            "revision": 20, "fen": fen, "stake": 4, "nextDoubler": "black", "offerDrawAvailable": blackToMove,
            "legalMoves": blackToMove ? [["from": "b8", "to": "c6"], ["from": "g8", "to": "f6"]] : [[String: String]](),
            "clocks": BoardRobot.clocks(white: white * 1000, black: black * 1000, running: running),
        ].merging(overrides) { $1 })
    }

    // MARK: The design's screens (online-game#C39, C64 to C68)

    @MainActor func testEveryClockScreenMatchesItsImageAndTheBoardNeverMoves() throws {
        let board = BoardRobot()
        var place: CGRect?
        /// Checks the words, both times and the board's place. A running Clock is given to its minute, as it counts.
        func expect(_ name: String, _ status: String, white: String, black: String,
                    file: StaticString = #filePath, line: UInt = #line) {
            board.expectStatus(status, file: file, line: line)
            for (side, time) in [("white", white), ("black", black)] {
                XCTAssertTrue(board.clock(side).label.hasPrefix(time), "\(name): \(board.clock(side).label)", file: file, line: line)
            }
            StackedScreen(board).scrollToTop()
            board.attachScreenshot(named: name, to: self)
            XCTAssertEqual(board.boardFrame, place ?? board.boardFrame, "\(name): the board moved", file: file, line: line)
            place = board.boardFrame
        }

        let yours = try Self.game(Self.afterNf3, white: 365, black: 523, running: "black")
        try board.launchOnline(yours, action: Self.game(Self.afterNc6, white: 365, black: 510, running: "white", ["revision": 21]),
                               environment: ["CUTE_UITEST_HOLD_ACTION": "1"])
        expect("2.1-your-move", "Your move.", white: "White's clock, 6 minutes 5 seconds left", black: "Your clock, 8 minutes 4")
        board.expectClocksAndNoTag()
        try board.auditAccessibility()
        board.tap("b8", "c6")
        expect("2.4-sending-your-move", "Checking your action…", white: "White's clock, 6 minutes 5 seconds left", black: "Your clock, 8 minutes")
        XCTAssertEqual(board.tag("black").label, "Not confirmed")
        XCTAssertFalse(board.tag("white").exists)
        expect("2.3-opponents-move", "White to move.", white: "White's clock, 6 minutes", black: "Your clock, 8 minutes 30 seconds left")
        board.expectClocksAndNoTag()

        // The move was sent, so it stays Not confirmed on the strip and its square while this phone is offline.
        try board.launchOnline(Self.game(Self.afterNf3, white: 365, black: 507, running: "black"),
                               environment: ["CUTE_UITEST_ONLINE_ACTION_RESULT": "offline"])
        board.expectStatus("Your move.")
        board.tap("b8", "c6")
        expect("2.5-move-not-sent", "Last confirmed position. Couldn’t confirm the latest game state. Your clock is still running.",
               white: "White's clock, 6 minutes 5 seconds left", black: "Your clock, 8 minutes")
        XCTAssertEqual(board.tag("black").label, "Not confirmed")
        XCTAssertFalse(board.tag("white").exists)
        board.expectValue(of: "c6", "Not confirmed")
        try board.auditAccessibility()

        try board.launchOnline(Self.game(Self.afterE4, white: 600, black: 600, running: nil, ["stake": 1, "nextDoubler": NSNull()]))
        expect("2.7-first-moves", "Your move. Clocks start after your first move.",
               white: "White's clock, 10 minutes left", black: "Your clock, 10 minutes left")
        board.expectClocksAndNoTag()

        try board.launchOnline(Self.game(Self.afterNc6, white: 352, black: 510, running: nil, [
            "state": "awaitingDouble", "nextDoubler": "white", "pendingDouble": ["offerer": "white", "responder": "black"]]))
        expect("3.2-answer-a-double", "White doubles to 8.",
               white: "White's clock, 5 minutes 52 seconds left", black: "Your clock, 8 minutes 30 seconds left")

        try board.launchOnline(Self.game(Self.afterNf3, white: 365, black: 523, running: "black", [
            "offerDrawAvailable": false,
            "pendingDraw": ["offerId": "00000000-0000-4000-8000-000000000501", "offerer": "white", "responder": "black"]]))
        expect("3.7-answer-a-draw-offer", "White offered a draw. Your move. Or play on: a move or a double declines it.",
               white: "White's clock, 6 minutes 5 seconds left", black: "Your clock, 8 minutes 4")

        try board.launchOnline(Self.game(Self.later.replacingOccurrences(of: " b ", with: " w "), white: 250, black: 187, running: nil, [
            "state": "awaitingAutomatic", "stake": 8, "nextDoubler": "white", "captures": Self.captures,
            "pendingAutomatic": ["decisionId": "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90", "currentStake": 8, "proposedStake": 16,
                                 "yourAnswer": NSNull()]]))
        expect("4.1-automatic-double", "Your choice is private. Automatic double. If only one of you continues, they win 8 points.",
               white: "White's clock, 4 minutes 10 seconds left", black: "Your clock, 3 minutes 7 seconds left")

        try board.launchOnline(Self.game(Self.afterNf3, white: 365, black: 495, running: "black"),
                               environment: ["CUTE_UITEST_ONLINE_POLL_REPLY": "offline"])
        expect("5.4-offline", "Last confirmed position. Couldn’t confirm the latest game state. Your clock is still running.",
               white: "White's clock, 6 minutes 5 seconds left", black: "Your clock, 8 minutes")
        board.expectClocksAndNoTag()
        try board.launchOnline(Self.game(Self.afterNf3, white: 365, black: 8, running: "black"),
                               environment: ["CUTE_UITEST_ONLINE_POLL_REPLY": "offline"])
        expect("5.8-offline-at-zero", "Last confirmed position. Couldn’t confirm the latest game state. The result comes when you reconnect.",
               white: "White's clock, 6 minutes 5 seconds left", black: "Your clock, 0 seconds left")
        try board.auditAccessibility()

        for (name, winner, status) in [
            ("11.12-result-you-ran-out-of-time", "white", "Game over. White wins 4 points. You ran out of time. Ada not ready, Grace not ready."),
            ("11.13-result-they-ran-out-of-time", "black", "Game over. You win 4 points. White ran out of time. Ada not ready, Grace not ready."),
        ] {
            let lost = winner == "white"
            let award = ["white": lost ? 8 : 0, "black": lost ? 0 : 8]
            try board.launchOnline(betweenGames(Self.game(lost ? Self.afterNf3 : Self.afterNc6, white: lost ? 138 : 0, black: lost ? 0 : 138,
                                                          running: nil, [
                "result": ["winner": winner, "reason": "outOfTime", "awardHalfPoints": award],
                "legalMoves": [[String: String]](), "offerDrawAvailable": false]), award: award))
            expect(name, status, white: "White's clock, \(lost ? "2 minutes 18" : "0") seconds left",
                   black: "Your clock, \(lost ? "0" : "2 minutes 18") seconds left")
            board.expectClocksAndNoTag()
        }

        try board.launchOnline(Self.inAMatch(yours.merging([
            "fen": Self.later, "captures": Self.captures, "clocks": BoardRobot.clocks(white: 365_000, black: 188_000, running: "black"),
        ]) { $1 }))
        expect("8.10-later-in-a-game", "Your move.", white: "White's clock, 6 minutes 5 seconds left", black: "Your clock, 3 minutes")
        try board.auditAccessibility()
    }

    /// The match score as image 8.10 has it: White 11, Black 9.
    @MainActor private static func inAMatch(_ game: [String: Any]) throws -> [String: Any] {
        var game = game
        var match = try XCTUnwrap(game["match"] as? [String: Any])
        match["scoreHalfPoints"] = ["white": 22, "black": 18]
        game["match"] = match
        return game
    }

    /// 1.4: Resume says that your Clock is running (online-game#C67).
    @MainActor func testResumeSaysYourClockIsRunning() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.game(Self.afterNf3, white: 365, black: 523, running: "black"))
        board.expectStatus("Your move.")
        board.app.navigationBars.buttons.firstMatch.tap()
        let held = board.app.descendants(matching: .any)["resumeGame"]
        XCTAssertTrue(held.waitForExistence(timeout: 10))
        XCTAssertEqual(held.label, "Your move, and your clock is running.")
        board.attachScreenshot(named: "1.4-resume", to: self)
        try board.app.performAccessibilityAudit()

        // At 0:00 by this phone's count it says so no longer.
        let last = BoardRobot()
        try last.launchOnline(Self.game(Self.afterNf3, white: 365, black: 9, running: "black"))
        last.app.navigationBars.buttons.firstMatch.tap()
        let ending = last.app.descendants(matching: .any)["resumeGame"]
        XCTAssertTrue(ending.waitForExistence(timeout: 10))
        last.expectLabel(of: ending, "Your move, and your clock is running.", "Resume")
        last.expectLabel(of: ending, "Your move", "Resume", within: 15)
    }

    // MARK: Largest text (online-game#C38, C71)

    /// 7.1, at the largest accessibility text size: each Clock is whole at the right of its strip's second line, and the
    /// board stays put with captures, a lead, a total and a half, and an unconfirmed move, whose tag is left out.
    @MainActor func testAtTheLargestTextEachClockIsWholeOnItsStripsSecondLine() throws {
        let board = BoardRobot()
        board.app.launchArguments = StackedLayoutUITests.largestText
        try board.launchOnline(Self.game(Self.afterNf3, white: 365, black: 523, running: "black"))
        board.expectStatus("Your move.")
        let screen = StackedScreen(board)
        screen.expectBoardOnTheFirstScreen()
        board.attachScreenshot(named: "7.1-your-move", to: self)
        let place = board.boardFrame, size = board.clock("white").frame.size
        // "Ada is White" doesn't fit on one line, so the strip shows Ada, and is still read in full (online-game#C32).
        XCTAssertEqual(board.strip("white").frame.height, board.strip("black").frame.height, accuracy: 1)
        XCTAssertEqual(board.strip("white").label, "Ada is White, 0 points")
        try board.auditAccessibility()

        var crowded = try Self.inAMatch(Self.game(Self.later, white: 600, black: 523, running: "black", [
            "captures": ["white": ["pawn", "pawn", "pawn", "pawn", "pawn", "knight", "knight", "bishop", "bishop", "rook", "queen"],
                         "black": ["pawn", "pawn", "bishop"]],
            "legalMoves": [["from": "f6", "to": "d5"]]]))
        var match = try XCTUnwrap(crowded["match"] as? [String: Any])
        match["scoreHalfPoints"] = ["white": 29, "black": 27]
        crowded["match"] = match
        try board.launchOnline(crowded, action: crowded.merging(["revision": 21]) { $1 }, environment: ["CUTE_UITEST_HOLD_ACTION": "1"])
        board.expectStatus("Your move.")
        StackedScreen(board).scrollToTop()
        func expectWhole(_ state: String) {
            XCTAssertEqual(board.boardFrame, place, "\(state): the board moved")
            for side in ["white", "black"] {
                XCTAssertEqual(board.clock(side).frame.size, size, "\(state): \(side)'s Clock")
                XCTAssertEqual(board.clock(side).frame.maxX, screen.window.maxX - 12, accuracy: 1, "\(state): \(side)'s Clock")
            }
            let captures = board.app.descendants(matching: .any)["captures-row-white"]
            XCTAssertLessThanOrEqual(captures.frame.maxX, board.clock("white").frame.minX, state)
        }
        expectWhole("Crowded strips")
        board.attachScreenshot(named: "7.1-crowded-strips", to: self)
        board.tap("f6", "d5")
        board.expectStatus("Checking your action…")
        XCTAssertFalse(board.tag("black").exists, "The headline says it")
        StackedScreen(board).scrollToTop()
        expectWhole("Not confirmed")
    }

    /// The numbers keep growing with the text at every accessibility size (iOS rule 5.1), however crowded the strip is, and
    /// neither they nor the first captures move the board or a Clock (local-game#C30).
    @MainActor func testACrowdedStripsNumbersGrowWithTheTextAndMoveNothing() throws {
        // White is a queen and a rook up.
        let ahead = "3r2k1/pp2bppp/2p2n2/8/2BP4/2P2N2/PP1N2PP/R2QR1K1 b - - 3 15"
        for (name, size) in [("AX1", "M"), ("AX2", "L"), ("AX3", "XL"), ("AX4", "XXL"), ("AX5", "XXXL")] {
            let board = BoardRobot()
            board.app.launchArguments = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibility\(size)"]
            try board.launchOnline(Self.game(Self.afterNf3, white: 600, black: 523, running: "black"))
            board.expectStatus("Your move.")
            StackedScreen(board).scrollToTop()
            let place = board.boardFrame, clocks = ["white", "black"].map { board.clock($0).frame }
            let lead = board.app.staticTexts["advantage"]

            // First alone on its strip, then beside a total and a half and 11 captured pieces.
            try board.launchOnline(Self.game(ahead, white: 600, black: 523, running: "black"))
            board.expectStatus("Your move.")
            StackedScreen(board).scrollToTop()
            let whole = lead.frame.size
            var crowded = try Self.game(ahead, white: 600, black: 523, running: "black", ["captures": [
                "white": ["pawn", "pawn", "pawn", "pawn", "pawn", "knight", "knight", "bishop", "bishop", "rook", "queen"],
                "black": ["pawn", "pawn", "bishop"]]])
            var match = try XCTUnwrap(crowded["match"] as? [String: Any])
            match["scoreHalfPoints"] = ["white": 29, "black": 27]
            crowded["match"] = match
            try board.launchOnline(crowded)
            board.expectStatus("Your move.")
            StackedScreen(board).scrollToTop()
            board.attachScreenshot(named: "crowded-strips-\(name)", to: self)
            XCTAssertEqual(lead.frame.width, whole.width, accuracy: 0.5, "\(name): the lead's text")
            XCTAssertEqual(lead.frame.height, whole.height, accuracy: 0.5, "\(name): the lead's text")
            XCTAssertLessThanOrEqual(lead.frame.maxX, clocks[0].minX, name)
            XCTAssertEqual(["white", "black"].map { board.clock($0).frame }, clocks, "\(name): a Clock moved")
            XCTAssertEqual(board.boardFrame, place, "\(name): the board moved")
        }
    }

    // MARK: The opponent's name beside the captures (online-game#C32)

    /// The opponent's strip with nothing captured, then up to every piece captured, with a two-digit lead and the cube: the
    /// name gives way first, then the captures do, and neither the board nor a Clock moves.
    @MainActor func testTheOpponentsNameThenTheirCapturesGiveWayAndNothingMoves() throws {
        let all = ["queen", "rook", "rook", "bishop", "bishop", "knight", "knight"] + Array(repeating: "pawn", count: 8)
        // The longest names the rules allow, in letters as wide as the strip's and wider, and a short one.
        let names = [("short", "Koa"), ("long", "Bartholomew Fitzroy-"), ("one-long-word", "Wilhelminaconstantia"),
                     ("wide", "春夏秋冬東西南北山川草木花鳥風月日星空海")]
        for size in ["L", "XXXL"] {
            for (kind, name) in names {
                let board = BoardRobot()
                board.app.launchArguments = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategory\(size)"]
                func open(_ fen: String, _ captures: [String: [String]]) throws {
                    var game = try Self.game(fen, white: 600, black: 523, running: "black", [
                        "captures": captures, "names": ["white": name, "black": "Grace"], "nextDoubler": "white"])
                    var match = try XCTUnwrap(game["match"] as? [String: Any])
                    match["scoreHalfPoints"] = ["white": 29, "black": 27]
                    game["match"] = match
                    try board.launchOnline(game)
                    board.expectStatus("Your move.")
                    StackedScreen(board).scrollToTop()
                    XCTAssertEqual(board.strip("white").label, "\(name) is White, 14 and a half points")
                }
                try open(Self.afterNf3, ["white": [], "black": []])
                let place = board.boardFrame, clocks = ["white", "black"].map { board.clock($0).frame }
                let alone = board.strip("white").frame
                var states = [("all", "6k1/8/8/8/8/8/PP3PPP/R2Q2K1 b - - 0 40", all)]
                if size == "L" {
                    states += [("one", Self.afterNf3, ["pawn"]),
                               ("some", "3r2k1/pp2bppp/2p2n2/8/2BP4/2P2N2/PP1N2PP/R2QR1K1 b - - 3 15", Array(all.prefix(5)))]
                }
                for (state, fen, taken) in states {
                    try open(fen, ["white": taken, "black": ["pawn"]])
                    let what = "\(kind) name, \(state) captured, \(size)"
                    board.attachScreenshot(named: "opponent-name-\(kind)-\(state)-\(size)", to: self)
                    XCTAssertEqual(board.boardFrame, place, "\(what): the board moved")
                    XCTAssertEqual(["white", "black"].map { board.clock($0).frame }, clocks, "\(what): a Clock moved")
                    let captures = board.app.descendants(matching: .any)["captures-row-white"], lead = board.app.staticTexts["advantage"]
                    if state == "one" {
                        XCTAssertTrue(captures.exists, "\(what): the name fits beside it on two lines")
                    } else {
                        XCTAssertEqual(captures.exists, lead.exists, "\(what): the pieces and the lead go together")
                    }
                    if captures.exists {
                        XCTAssertGreaterThanOrEqual(captures.frame.minX, board.strip("white").frame.maxX, what)
                        XCTAssertLessThanOrEqual(captures.frame.maxX, clocks[0].minX, what)
                    }
                    if kind == "short" {
                        XCTAssertTrue(captures.exists, what)
                        XCTAssertEqual(board.strip("white").frame.height, alone.height, accuracy: 0.5, "\(what): one line")
                    }
                    if kind == "wide", state == "all" { XCTAssertFalse(captures.exists, "\(what): the name would need a third line") }
                }
            }
        }
    }

    /// A short name keeps its captures, on your strip and the opponent's: the pieces overlap more to make room, and none
    /// runs under the lead or the Clock, also at the widest a strip gets.
    @MainActor func testOnACrowdedStripThePiecesStayClearOfTheLeadAndTheClock() throws {
        let eleven = ["queen", "rook", "bishop", "bishop", "knight", "knight"] + Array(repeating: "pawn", count: 5)
        let fifteen = ["queen", "rook", "rook", "bishop", "bishop", "knight", "knight"] + Array(repeating: "pawn", count: 8)
        for (side, strip) in [("black", "your-strip"), ("white", "short-opponent-name")] {
            for (name, size, half, captured, lead, fen) in [
                ("\(strip)-crowded", "L", 29, eleven, 17,
                 side == "white" ? "3r2k1/pp2bppp/2p2n2/8/2BP4/2P2N2/PP1N2PP/R2QR1K1 b - - 3 25"
                                 : "r2qr1k1/pp1n2pp/2p2n2/2bp4/8/2P2N2/PP2BPPP/3R2K1 b - - 3 25"),
                ("\(strip)-widest", "L", 79, fifteen, 39,
                 side == "white" ? "6k1/8/8/8/8/8/PPPPPPPP/RNBQKBNR b - - 0 40" : "rnbqkbnr/pppppppp/8/8/8/8/8/6K1 b - - 0 40"),
                ("\(strip)-widest-xxxl", "XXXL", 79, fifteen, 39,
                 side == "white" ? "6k1/8/8/8/8/8/PPPPPPPP/RNBQKBNR b - - 0 40" : "rnbqkbnr/pppppppp/8/8/8/8/8/6K1 b - - 0 40"),
            ] {
                let board = BoardRobot()
                board.app.launchArguments = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategory\(size)"]
                var game = try Self.game(fen, white: 600, black: 600, running: "black", [
                    "captures": ["white": side == "white" ? captured : ["pawn"], "black": side == "black" ? captured : ["pawn"]],
                    "names": ["white": "Koa", "black": "Grace"], "nextDoubler": side])
                var match = try XCTUnwrap(game["match"] as? [String: Any])
                match["scoreHalfPoints"] = ["white": half, "black": half]
                game["match"] = match
                try board.launchOnline(game)
                board.expectStatus("Your move.")
                board.expectAdvantage("\(side.capitalized) ahead by \(lead) in material")
                StackedScreen(board).scrollToTop()
                board.attachScreenshot(named: name, to: self)
                let pieces = board.app.staticTexts["captures-\(side)"].frame, advantage = board.app.staticTexts["advantage"].frame
                // One piece is 16 across: in less than that the last would run on past the row.
                XCTAssertGreaterThanOrEqual(pieces.width, 16, name)
                XCTAssertGreaterThanOrEqual(pieces.minX, board.strip(side).frame.maxX, name)
                XCTAssertLessThanOrEqual(pieces.maxX, advantage.minX, name)
                XCTAssertLessThanOrEqual(advantage.maxX, board.clock(side).frame.minX, name)
                XCTAssertLessThanOrEqual(board.clock(side).frame.maxX, board.cube.frame.minX, name)
                XCTAssertLessThanOrEqual(board.strip(side).frame.height, board.clock(side).frame.height + 1, "\(name): the name on one line")
            }
        }
    }

    // MARK: Not confirmed beside the captures (online-game#C38)

    @MainActor func testCapturesThatDontFitBesideNotConfirmedAreHiddenUntilItGoes() throws {
        let board = BoardRobot()
        let few = board.app.staticTexts["captures-black"]
        for (black, hidden) in [(["pawn"], false), (["pawn", "pawn", "pawn", "pawn", "knight", "knight", "bishop", "rook", "queen"], true)] {
            let game = try Self.game(Self.later, white: 365, black: 187, running: "black", [
                "captures": ["white": ["pawn"], "black": black], "legalMoves": [["from": "f6", "to": "d5"]]])
            try board.launchOnline(game, action: game.merging(["revision": 21]) { $1 }, environment: ["CUTE_UITEST_HOLD_ACTION": "1"])
            board.expectStatus("Your move.")
            XCTAssertTrue(few.exists)
            let clock = board.clock("black").frame
            board.tap("f6", "d5")
            board.expectStatus("Checking your action…")
            XCTAssertTrue(board.tag("black").exists)
            XCTAssertEqual(few.exists, !hidden, "\(black.count) captures beside Not confirmed")
            XCTAssertEqual(board.clock("black").frame, clock, "The Clock doesn't move")
            XCTAssertEqual(board.tag("black").frame.maxX, clock.minX - 8, accuracy: 1)
            XCTAssertTrue(board.app.staticTexts["captures-white"].exists)
            board.attachScreenshot(named: "12.5-not-confirmed-with-\(black.count)-captures", to: self)
            try board.auditAccessibility()
            board.expectStatus("Your move.")
            XCTAssertTrue(few.exists)
        }
    }

    // MARK: Counting down (online-game#C67, C69, C71)

    /// Offline with your own Clock running out: it counts down to 0:00 and stops there, and the wait for the result is
    /// announced without saying again that this phone is offline.
    @MainActor func testOfflineTheClockCountsDownTo000AndWaitsForTheResult() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.game(Self.afterNf3, white: 365, black: 12, running: "black"),
                               environment: ["CUTE_UITEST_ONLINE_POLL_REPLY": "offline"])
        board.expectStatus("Last confirmed position. Couldn’t confirm the latest game state. Your clock is still running.")
        board.expectLabel(of: board.clock("black"), "Your clock, 3 seconds left", "your Clock")
        board.expectLabel(of: board.clock("black"), "Your clock, 0 seconds left", "your Clock")
        board.expectStatus("Last confirmed position. Couldn’t confirm the latest game state. The result comes when you reconnect.")
        board.expectAnnouncedOnce("The result comes when you reconnect.")
        XCTAssertEqual(board.announcements.filter { $0.contains("Last confirmed position") },
                       ["Last confirmed position. Couldn’t confirm the latest game state. Your clock is still running."])
        XCTAssertFalse(board.announcements.contains { $0.contains("seconds") }, "The time isn't announced as it changes")
        XCTAssertFalse(board.cube.isEnabled || board.resign.isEnabled)
        XCTAssertTrue(board.moreButton.isEnabled && board.app.buttons["Retry"].isEnabled)
    }

    /// While connected, at 0:00 before the service has said more: the board, the cube, the game actions and the draw
    /// answers pause, an open Resign confirmation closes, and only leaving the match still works.
    @MainActor func testAt000WhileConnectedPlayPausesUntilTheResultComes() throws {
        let board = BoardRobot()
        let game = try Self.game(Self.afterNf3, white: 365, black: 9, running: "black", [
            "offerDrawAvailable": false,
            "pendingDraw": ["offerId": "00000000-0000-4000-8000-000000000501", "offerer": "white", "responder": "black"]])
        // The service still answers with time left until its own count is over.
        let late = game.merging(["clocks": BoardRobot.clocks(white: 365_000, black: 0, running: "black")]) { $1 }
        try board.launchOnline(game, poll: late, afterLookups: 3)
        board.expectStatus("White offered a draw. Your move. Or play on: a move or a double declines it.")
        XCTAssertTrue(board.app.buttons["Accept draw"].isEnabled)
        board.resign.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: 2))
        board.expectLabel(of: board.clock("black"), "Your clock, 0 seconds left", "your Clock")
        XCTAssertTrue(board.confirmation.waitForNonExistence(timeout: 5), "Resign is no longer possible")
        for name in ["Accept draw", "Decline draw", "Offer draw", "Resign"] {
            XCTAssertFalse(board.app.buttons[name].isEnabled, name)
        }
        XCTAssertFalse(board.cube.isEnabled)
        board.square("b8").tap()
        XCTAssertNotEqual(board.square("b8").value as? String, "Selected")
        board.expectStatus("White offered a draw. Your move. Or play on: a move or a double declines it.")
        board.attachScreenshot(named: "online-game-C69-zero-while-connected", to: self)
        try board.auditAccessibility()
        board.moreButton.tap()
        XCTAssertTrue(board.app.buttons["Leave match"].waitForExistence(timeout: 5))
        XCTAssertTrue(board.app.buttons["Leave match"].isEnabled)
    }

    @MainActor func testYourOwnClockReaching100IsAnnouncedOnce() throws {
        let board = BoardRobot()
        // Each reply gives the same time again, so the Clock passes 1:00 more than once.
        try board.launchOnline(Self.game(Self.afterNf3, white: 61, black: 61, running: "black"))
        board.expectStatus("Your move.")
        board.expectAnnouncedOnce("1 minute left on your clock.")

        let opponents = BoardRobot()
        try opponents.launchOnline(Self.game(Self.afterNc6, white: 61, black: 61, running: "white"))
        opponents.expectStatus("White to move.")
        opponents.expectLabel(of: opponents.clock("white"), "White's clock, 1 minute left", "the opponent's Clock")
        Thread.sleep(forTimeInterval: 2)
        XCTAssertEqual(opponents.announcements, ["White to move."], "Nothing for the opponent's Clock")
    }

    // MARK: Pass-and-play (online-game#C64)

    @MainActor func testPassAndPlayHasNoClockAndKeepsItsToMoveTag() {
        let board = BoardRobot()
        board.launch()
        board.expectStatus("White to move.")
        XCTAssertTrue(board.app.staticTexts["toMove"].exists)
        XCTAssertFalse(board.clock("white").exists || board.clock("black").exists)
        board.square("e2").tap()
        board.expectValue(of: "e2", "Selected")
        board.attachScreenshot(named: "pass-and-play-no-clock", to: self)
    }
}
