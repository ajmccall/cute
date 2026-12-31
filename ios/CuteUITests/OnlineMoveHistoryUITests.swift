import XCTest

/// Looking back through an online game's moves (online-game#C77 to online-game#C84), with real touches and a scripted
/// service. The game is the design's: 1.e4 e5 2.Nf3, on Black's phone, on Black's turn.
final class OnlineMoveHistoryUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    static let afterNf3 = "rnbqkbnr/pppp1ppp/8/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 1 2"

    /// The design's game, with fields replaced.
    @MainActor static func game(_ overrides: [String: Any] = [:]) throws -> [String: Any] {
        try BoardRobot.onlineGame(seat: "black", [
            "revision": 4, "fen": afterNf3,
            "legalMoves": [["from": "b8", "to": "c6"], ["from": "g8", "to": "f6"], ["from": "d7", "to": "d6"]],
            "stake": 4, "nextDoubler": "black", "offerDrawAvailable": true,
        ].merging(overrides) { $1 })
    }

    /// The corner of a square, clear of its piece and coordinates.
    static let corner = CGVector(dx: 0.94, dy: 0.06)
    /// Inside an arrow's border, clear of its triangle.
    static let inside = CGVector(dx: 0.14, dy: 0.2)
    static let ink = "#111111", paper = "#F7F6F2"
    // Ink at 10% over a light and a dark square, as the design's own images have it.
    static let washedLight = "#DAD7D0", washedDark = "#BBB7AB"

    @MainActor func testTheArrowsStepTheBoardAndEverythingAroundItStaysCurrent() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.game())
        board.expectStatus("Your move.")
        board.expectColour(of: board.square("f3"), at: Self.corner, Self.washedLight, "f3, the last move's square", rounding: 1)
        board.expectColour(of: board.square("g1"), at: Self.corner, Self.washedDark, "g1, the last move's square", rounding: 1)
        XCTAssertTrue(board.summary.label.hasSuffix("Last move: White knight, g1 to f3."), board.summary.label)
        board.expectArrows(previous: true, next: false)
        board.expectColour(of: board.square("a4"), at: Self.corner, "#F1EEE6", "a4, a light square")
        board.expectColour(of: board.square("b4"), at: Self.corner, "#CFCABD", "b4, a dark square")
        board.expectColour(of: board.nextMove, at: Self.inside, Self.paper, "Next move at the latest position")
        let frame = board.boardFrame
        try board.auditAccessibility()

        board.previousMove.tap()
        board.expectSquare("g1", "g1, White knight")
        board.expectSquare("f3", "f3, Empty")
        board.expectAnnouncedOnce("Black pawn, e7 to e5.")
        XCTAssertTrue(board.summary.label.hasSuffix("Last move: Black pawn, e7 to e5."), board.summary.label)
        board.expectArrows(previous: true, next: true)
        // Looking back, the board is paler and Next move is filled.
        board.expectColour(of: board.square("a4"), at: Self.corner, "#F3F0EA", "a4, a paler light square")
        board.expectColour(of: board.square("b4"), at: Self.corner, "#DBD7CD", "b4, a paler dark square")
        board.expectColour(of: board.nextMove, at: Self.inside, Self.ink, "Next move, looking back")
        board.expectColour(of: board.previousMove, at: Self.inside, Self.paper, "Previous move, looking back")
        board.expectStatus("Your move.")
        XCTAssertTrue(board.app.buttons["Offer draw"].isEnabled)
        XCTAssertTrue(board.resign.isEnabled)
        XCTAssertTrue(board.moreButton.isEnabled)
        XCTAssertEqual(board.boardFrame, frame)
        try board.auditAccessibility()

        // Quick taps each count.
        try Self.tapQuickly(board.previousMove, times: 2)
        board.expectSquare("e2", "e2, White pawn")
        board.expectAnnouncedOnce("Opening position.")
        XCTAssertFalse(board.summary.label.contains("Last move"), board.summary.label)
        board.expectArrows(previous: false, next: true)
        try board.auditAccessibility()

        try Self.tapQuickly(board.nextMove, times: 3)
        board.expectSquare("f3", "f3, White knight")
        board.expectAnnouncedOnce("White knight, g1 to f3. Latest position.")
        board.expectArrows(previous: true, next: false)
        XCTAssertEqual(board.boardFrame, frame)
        board.expectSent([])
    }

    /// A 40-move game, as White, on White's turn.
    @MainActor private static func longGame() throws -> [String: Any] {
        let moves = "a2a3 a7a6 b2b3 b7b6 c2c3 c7c6 d2d3 d7d6 e2e3 e7e6 f2f3 f7f6 g2g3 g7g6 h2h3 h7h6 a3a4 a6a5 b3b4 b6b5 "
            + "c3c4 c6c5 d3d4 d6d5 e3e4 e6e5 f3f4 f6f5 g3g4 g6g5 g1f3 g8f6 f3g1 f6g8 b1c3 b8c6 c3b1 c6b8 h3h4 h6h5"
        return try BoardRobot.onlineGame(["revision": 41, "fen": "rnbqkbnr/8/8/pppppppp/PPPPPPPP/8/8/RNBQKBNR w KQkq - 0 21",
                                          "legalMoves": [["from": "a4", "to": "b5"]], "moveHistory": BoardRobot.history(moves)])
    }

    /// Ten taps one straight after another, about 65 ms each: twice as fast as a piece slides.
    @MainActor func testTapsFasterThanTheSlideEachStepOnce() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.longGame())
        board.expectStatus("Your move.")
        func expectLastMove(_ expected: String, _ message: String) {
            let shown = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label ENDSWITH %@", "Last move: \(expected)."),
                                                  object: board.summary)
            XCTAssertEqual(XCTWaiter.wait(for: [shown], timeout: BoardRobot.settleTimeout), .completed,
                           "\(message): \(board.summary.label)")
        }
        for round in 1...3 {
            board.previousMove.tap(withNumberOfTaps: 10, numberOfTouches: 1)
            // Each move of the game is different, so this is ten steps back and no other number.
            expectLastMove("Black pawn, g6 to g5", "ten taps back, round \(round)")
            board.nextMove.tap(withNumberOfTaps: 9, numberOfTouches: 1)
            expectLastMove("White pawn, h3 to h4", "nine taps forward, round \(round)")
            board.nextMove.tap()
            board.expectArrows(previous: true, next: false)
        }
        board.expectSent([])
        try board.auditAccessibility()
    }

    /// The same on a board that opens in place of the waiting screen, when an opponent joins.
    @MainActor func testEachArrowStepsOnceOnTheBoardThatReplacesTheWaitingScreen() throws {
        let board = BoardRobot()
        let waiting = try BoardRobot.onlineFixtureGame("lookup-waiting", [
            "seat": "black", "names": ["white": NSNull(), "black": "Ada"],
        ])
        // The opponent has joined and played by a later check of the game.
        try board.launchOnline(waiting, poll: Self.game(), afterLookups: 4,
                               opening: board.app.staticTexts["Waiting for an opponent"])
        board.expectStatus("Your move.")

        board.previousMove.tap()
        board.expectSquare("f3", "f3, Empty")
        board.expectSquare("e5", "e5, Black pawn")
        board.previousMove.tap()
        board.expectSquare("e5", "e5, Empty")
        board.expectSquare("e4", "e4, White pawn")
        board.nextMove.tap()
        board.expectSquare("e5", "e5, Black pawn")
        board.expectSquare("f3", "f3, Empty")
        board.expectSent([])
        try board.auditAccessibility()
    }

    /// A finger that holds an arrow steps once, when it lifts. One that slides off steps nothing, and one that scrolls
    /// the screen from an arrow only scrolls it.
    @MainActor func testAHeldArrowStepsOnceAndASlideOrAScrollFromItStepsNothing() throws {
        let board = BoardRobot()
        func steps() -> Int { board.announcements.count { $0.contains(" to ") } }
        func expectSteps(_ expected: Int, _ message: String) {
            Thread.sleep(forTimeInterval: 1)
            XCTAssertEqual(steps(), expected, "\(message): \(board.announcements)")
        }
        try board.launchOnline(Self.longGame())
        board.expectStatus("Your move.")
        board.previousMove.press(forDuration: 1)
        expectSteps(1, "Held for a second")
        let arrow = Fingers.centre(of: board.previousMove)
        try Fingers.drag([(arrow, CGPoint(x: arrow.x - 200, y: arrow.y))])
        expectSteps(1, "Slid off sideways")
        try board.auditAccessibility()

        // With the largest text the screen scrolls on every phone.
        board.app.launchArguments = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        try board.launchOnline(Self.longGame())
        board.expectStatus("Your move.")
        let before = steps()
        board.reveal([board.previousMove, board.nextMove])
        // A short scroll, then a long one.
        for distance in [40.0, 160] {
            let from = Fingers.centre(of: board.previousMove), top = board.previousMove.frame.minY
            try Fingers.drag([(from, CGPoint(x: from.x, y: from.y - distance))])
            expectSteps(before, "Scrolled \(distance)")
            XCTAssertLessThan(board.previousMove.frame.minY, top - distance / 3, "The screen scrolls from an arrow")
        }
        board.expectSent([])
    }

    // MARK: Going back to the latest position (online-game#C80)

    /// A quick tap anywhere below the nav bar that isn't a button goes back and does nothing else.
    @MainActor func testAQuickTapOnAnythingButAButtonOnlyGoesBackToTheLatestPosition() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.game())
        board.expectStatus("Your move.")
        let window = board.app.windows.firstMatch.frame
        let row = board.previousMove.frame
        let places: [(String, CGPoint)] = [
            ("an empty square", Fingers.centre(of: board.square("d4"))),
            ("a piece that could move", Fingers.centre(of: board.square("g8"))),
            ("the opponent's piece", Fingers.centre(of: board.square("g1"))),
            ("the frame", CGPoint(x: 3, y: board.boardFrame.midY)),
            ("the cube", Fingers.centre(of: board.cube)),
            ("your strip", Fingers.centre(of: board.clock("black"))),
            ("the opponent's strip", Fingers.centre(of: board.clock("white"))),
            ("the headline", CGPoint(x: 40, y: board.app.staticTexts["status"].frame.midY)),
            ("the empty space under the actions row", CGPoint(x: window.midX, y: row.maxY + 30)),
        ]
        for (name, point) in places {
            board.previousMove.tap()
            board.expectArrows(previous: true, next: true)
            XCTAssertEqual(board.square("f3").label, "f3, Empty")
            try Fingers.tap(at: point)
            board.expectArrows(previous: true, next: false)
            XCTAssertEqual(board.square("f3").label, "f3, White knight", name)
            board.expectLegalDestinations([])
        }

        // A double-tap on the cube doesn't double: its first tap only goes back.
        board.previousMove.tap()
        board.expectArrows(previous: true, next: true)
        let cube = Fingers.centre(of: board.cube)
        try Fingers.tap(at: cube)
        try Fingers.tap(at: cube)
        board.expectArrows(previous: true, next: false)
        board.expectSent([])
        board.expectHaptics(0)
        try board.auditAccessibility()
    }

    @MainActor func testAPausedButtonALongPressADragAndAScrollLeaveTheBoardWhereItIs() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.game(["offerDrawAvailable": false]))
        board.expectStatus("Your move.")
        let frame = board.boardFrame
        try Self.tapQuickly(board.previousMove, times: 3)
        board.expectArrows(previous: false, next: true)
        for paused in [board.previousMove, board.app.buttons["Offer draw"]] {
            XCTAssertFalse(paused.isEnabled)
            try Fingers.tap(at: Fingers.centre(of: paused))
        }
        try Fingers.play([Fingers.Touch(point: Fingers.centre(of: board.square("d4")), up: 0.8)])
        try Fingers.play([Fingers.Touch(point: Fingers.centre(of: board.clock("white")), up: 0.8)])
        // A drag from a piece that could move at the latest position lifts nothing, and never goes Back.
        board.dragPiece("g8", to: "f6")
        board.dragPiece("a7", to: "h7", velocity: .fast, holdingFor: 0)
        let short = Fingers.centre(of: board.square("g8"))
        try Fingers.drag([(from: short, to: CGPoint(x: short.x + 10, y: short.y))])
        board.app.swipeUp()
        board.app.swipeDown()
        board.expectArrows(previous: false, next: true)
        board.expectSquare("e2", "e2, White pawn")
        XCTAssertEqual(board.boardFrame, frame)
        board.expectSent([])
        try board.auditAccessibility()
    }

    // MARK: What arrives while looking back (online-game#C79, C81)

    /// White's turn after 1.e4 e5 2.Nf3 Nc6.
    @MainActor static func theirMove(_ overrides: [String: Any] = [:]) throws -> [String: Any] {
        try game(["revision": 5, "fen": "r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3",
                  "legalMoves": [[String: String]](), "offerDrawAvailable": false].merging(overrides) { $1 })
    }

    private static let afterBc4 = "r1bqkbnr/pppp1ppp/2n5/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R b KQkq - 3 3"

    @MainActor func testTheOpponentsMoveAndDrawOfferChangeEverythingButTheBoard() throws {
        let board = BoardRobot()
        let moved = try Self.game(["revision": 6, "fen": Self.afterBc4,
                                   "moveHistory": BoardRobot.history("e2e4 e7e5 g1f3 b8c6 f1c4")])
        let offered = moved.merging(["revision": 7, "offerDrawAvailable": false, "pendingDraw": [
            "offerId": "00000000-0000-4000-8000-000000000501", "offerer": "white", "responder": "black"]]) { $1 }
        let declined = moved.merging(["revision": 8]) { $1 }
        try board.launchOnline(Self.theirMove(), actions: ["declineDraw": declined], polls: [moved, offered], afterLookups: 4)
        board.expectStatus("White to move.")
        board.previousMove.tap()
        board.expectSquare("b8", "b8, Black knight")
        let before = board.announcements

        board.expectStatus("Your move.")
        board.expectSquare("c4", "c4, Empty")
        XCTAssertTrue(board.summary.label.hasSuffix("Last move: White knight, g1 to f3."), board.summary.label)
        board.expectStatus("White offered a draw. Your move. Or play on: a move or a double declines it.")
        board.expectSquare("b8", "b8, Black knight")
        // What is announced is what it would be at the latest position.
        XCTAssertEqual(Array(board.announcements.dropFirst(before.count)),
                       ["Your move.", "White offered a draw. Your move. Accept draw: 2 points each. Decline draw: play on. "
                        + "A move or a double also declines it."])
        try board.auditAccessibility()
        board.reveal([board.app.buttons["Decline draw"]])
        board.app.buttons["Decline draw"].tap()
        board.expectStatus("Your move.")
        board.expectSent(["declineDraw"])
        board.expectSquare("b8", "b8, Black knight")
        StackedScreen(board).scrollToTop()

        try Self.tapQuickly(board.nextMove, times: 2)
        board.expectSquare("c4", "c4, White bishop")
        board.expectAnnouncedOnce("White bishop, f1 to c4. Latest position.")
        board.expectArrows(previous: true, next: false)
        try board.auditAccessibility()
    }

    @MainActor func testADoubleAnAutomaticDoubleAndTheEndEachGoBackToTheLatestPosition() throws {
        let arrivals: [(String, [String: Any], String)] = [
            ("a double", try Self.theirMove(["revision": 6, "nextDoubler": "white", "state": "awaitingDouble",
                                             "pendingDouble": ["offerer": "white", "responder": "black"]]),
             "White doubles to 8."),
            ("an automatic double", try Self.theirMove(["revision": 6, "state": "awaitingAutomatic", "pendingAutomatic": [
                "decisionId": "decision-1", "currentStake": 4, "proposedStake": 8, "yourAnswer": NSNull()] as [String: Any]]),
             "Your choice is private. Automatic double. If only one of you continues, they win 4 points."),
            ("their resignation", try betweenGames(Self.theirMove(["revision": 6, "result": [
                "winner": "black", "reason": "resignation", "awardHalfPoints": ["white": 0, "black": 8]] as [String: Any]]),
                                                   award: ["white": 0, "black": 8]),
             "Game over. You win 4 points. White resigned."),
        ]
        for (name, arriving, status) in arrivals {
            let board = BoardRobot()
            try board.launchOnline(Self.theirMove(), poll: arriving, afterLookups: 4)
            board.expectStatus("White to move.")
            let frame = board.boardFrame
            board.previousMove.tap()
            board.expectSquare("b8", "b8, Black knight")
            board.expectStatus(status)
            board.expectSquare("c6", "c6, Black knight")
            // A double pauses both arrows. A finished game can be stepped through, by the arrows alone.
            board.expectArrows(previous: name == "their resignation", next: false)
            XCTAssertEqual(board.moreButton.exists, name != "their resignation", name)
            XCTAssertEqual(board.boardFrame, frame, name)
            try board.auditAccessibility()
        }
    }

    // MARK: A finished game (online-game#C36, C78)

    @MainActor func testAFinishedGameKeepsOnlyTheArrowsInTheirPlaceUntilTheNextGameStarts() throws {
        let board = BoardRobot()
        let mated = "rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3"
        let over = try betweenGames(Self.game(["fen": mated, "inCheck": true, "legalMoves": [[String: String]](), "result": [
            "winner": "black", "reason": "checkmate", "awardHalfPoints": ["white": 0, "black": 8]] as [String: Any]]),
                                    award: ["white": 0, "black": 8])
        var next = try BoardRobot.onlineFixtureGame("next-game-started", ["revision": 9])
        next["match"] = over["match"]
        var match = try XCTUnwrap(next["match"] as? [String: Any])
        match["ready"] = NSNull()
        next["match"] = match
        try board.launchOnline(Self.game(["revision": 3, "fen": "rnbqkbnr/pppp1ppp/8/4p3/6P1/5P2/PPPPP2P/RNBQKBNR b KQkq g3 0 2",
                                          "moveHistory": BoardRobot.history("f2f3 e7e5 g2g4"),
                                          "legalMoves": [["from": "d8", "to": "h4"]]]),
                               actions: ["move": over, "nextGame": next])
        board.expectStatus("Your move.")
        let frame = board.boardFrame, previous = board.previousMove.frame, next1 = board.nextMove.frame
        board.tap("d8", "h4")
        board.expectStatus("Game over. You win 4 points. Checkmate.")
        XCTAssertEqual(board.boardFrame, frame)
        XCTAssertEqual(board.previousMove.frame, previous)
        XCTAssertEqual(board.nextMove.frame, next1)
        for gone in ["Offer draw", "Resign", "More"] { XCTAssertFalse(board.app.buttons[gone].exists, gone) }
        board.expectValue(of: "e1", "In check")
        try board.auditAccessibility()

        board.previousMove.tap()
        board.expectSquare("h4", "h4, Empty")
        board.expectValue(of: "e1", "")
        board.expectStatus("Game over. You win 4 points. Checkmate.")
        // Where the game actions were is empty space now, so a tap there goes back.
        try Fingers.tap(at: CGPoint(x: 40, y: previous.midY))
        board.expectSquare("h4", "h4, Black queen")

        board.previousMove.tap()
        board.reveal([board.app.buttons["Next game"]])
        board.app.buttons["Next game"].tap()
        board.expectStatus("Your move.")
        StackedScreen(board).scrollToTop()
        board.expectArrows(previous: false, next: false)
        board.expectSquare("e2", "e2, White pawn")
        for back in ["Offer draw", "Resign", "More"] { XCTAssertTrue(board.app.buttons[back].exists, back) }
        XCTAssertFalse(board.summary.label.contains("Last move"), board.summary.label)
    }

    // MARK: What leaves the board where it is, and what doesn't (online-game#C81, C82)

    @MainActor func testMoreAndAConfirmationKeepTheEarlierPositionAndLeavingTheBoardDoesNot() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.game())
        board.expectStatus("Your move.")
        try Self.tapQuickly(board.previousMove, times: 2)
        board.expectAnnouncedOnce("White pawn, e2 to e4.")

        board.moreButton.tap()
        XCTAssertTrue(board.more.waitForExistence(timeout: BoardRobot.settleTimeout))
        try board.auditAccessibility()
        board.closeMore()
        board.expectArrows(previous: true, next: true)
        board.expectSquare("e5", "e5, Empty")

        board.resign.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))
        board.expectArrows(previous: false, next: false)
        // Under the confirmation nothing answers a tap.
        try Fingers.tap(at: Fingers.centre(of: board.clock("white")))
        try board.auditAccessibility()
        board.keepPlaying()
        board.expectArrows(previous: true, next: true)
        board.expectSquare("e5", "e5, Empty")

        XCUIDevice.shared.press(.home)
        board.app.activate()
        board.expectArrows(previous: true, next: false)
        board.expectSquare("f3", "f3, White knight")

        board.previousMove.tap()
        board.expectSquare("f3", "f3, Empty")
        board.app.navigationBars.buttons.firstMatch.tap()
        XCTAssertTrue(board.app.buttons["Resume online match"].waitForExistence(timeout: BoardRobot.settleTimeout))
        board.app.buttons["Resume online match"].tap()
        board.expectStatus("Your move.")
        board.expectSquare("f3", "f3, White knight")
        board.expectArrows(previous: true, next: false)
        board.expectSent([])
        try board.auditAccessibility()
    }

    /// Control Centre opened over the board makes the app inactive, but nobody has left it. (Notification Centre, once
    /// it is all the way down, puts the app in the background, as switching apps does.)
    @MainActor func testControlCentreOverTheBoardKeepsTheEarlierPosition() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.game())
        board.expectStatus("Your move.")
        board.previousMove.tap()
        board.expectSquare("f3", "f3, Empty")

        let screen = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        func drag(from start: CGVector, to end: CGVector) {
            screen.coordinate(withNormalizedOffset: start)
                .press(forDuration: 0.05, thenDragTo: screen.coordinate(withNormalizedOffset: end), withVelocity: .fast,
                       thenHoldForDuration: 0)
        }
        // From the top right corner, or on a phone with a Home button up from the bottom edge.
        let hasHomeButton = board.homeIndicatorHeight == 0
        let (edge, middle) = hasHomeButton ? (CGVector(dx: 0.5, dy: 0.999), CGVector(dx: 0.5, dy: 0.3))
            : (CGVector(dx: 0.95, dy: 0), CGVector(dx: 0.95, dy: 0.6))
        drag(from: edge, to: middle)
        // While it is inactive the app stops reading the game, which it checks again on return.
        board.expectStatus("Last confirmed position. Checking game…")
        Thread.sleep(forTimeInterval: 2)
        drag(from: hasHomeButton ? CGVector(dx: 0.5, dy: 0.02) : CGVector(dx: 0.5, dy: 0.995), to: CGVector(dx: 0.5, dy: 0.5))
        board.expectStatus("Your move.")
        board.expectArrows(previous: true, next: true)
        board.expectSquare("f3", "f3, Empty")
        try board.auditAccessibility()
    }

    @MainActor func testOfflineTheBoardStaysAndBothArrowsWork() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.game(), polls: ["offline"], afterLookups: 4)
        board.expectStatus("Your move.")
        board.previousMove.tap()
        board.expectSquare("f3", "f3, Empty")
        board.expectStatus("Last confirmed position. Can’t reach the game. Your clock is still running.")
        board.expectSquare("f3", "f3, Empty")
        board.previousMove.tap()
        board.expectSquare("e5", "e5, Empty")
        try Self.tapQuickly(board.nextMove, times: 2)
        board.expectArrows(previous: true, next: false)
        board.expectSquare("f3", "f3, White knight")
        board.previousMove.tap()
        board.reveal([board.app.buttons["Retry"]])
        board.app.buttons["Retry"].tap()
        board.expectStatus("Last confirmed position. Can’t reach the game. Your clock is still running.")
        StackedScreen(board).scrollToTop()
        board.expectSquare("f3", "f3, Empty")
        try board.auditAccessibility()
    }

    // MARK: Pausing while something of yours waits (online-game#C77, C82)

    @MainActor func testYourUnconfirmedMovePausesTheArrowsAndIsNotTheLastMove() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.game(), action: Self.theirMove(), environment: ["CUTE_UITEST_HOLD_ACTION": "1"])
        board.expectStatus("Your move.")
        // Stepping back clears a selected piece.
        board.tap("b8")
        board.expectValue(of: "b8", "Selected")
        board.previousMove.tap()
        board.nextMove.tap()
        board.expectLegalDestinations([])

        board.tap("b8", "c6")
        board.expectStatus("Checking your action…")
        board.expectValue(of: "c6", "Not confirmed")
        board.expectArrows(previous: false, next: false)
        XCTAssertTrue(board.summary.label.hasSuffix("Last move: White knight, g1 to f3."), board.summary.label)
        board.expectColour(of: board.square("f3"), at: Self.corner, Self.washedLight, "f3 is still the last move's", rounding: 1)
        board.expectStatus("White to move.")
        board.expectArrows(previous: true, next: false)
        XCTAssertTrue(board.summary.label.hasSuffix("Last move: Black knight, b8 to c6."), board.summary.label)
        try board.auditAccessibility()
    }

    /// Tapping Previous move with another finger while a piece is dragged puts the piece back and steps the board.
    @MainActor func testSteppingBackInMidDragPutsThePieceBackAndPlaysNothing() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.game())
        board.expectStatus("Your move.")
        try Fingers.dragHolding(from: Fingers.centre(of: board.square("g8")), to: Fingers.centre(of: board.square("f6")),
                                whileTapping: Fingers.centre(of: board.previousMove))
        board.expectArrows(previous: true, next: true)
        board.expectSquare("g8", "g8, Black knight")
        board.expectSquare("f3", "f3, Empty")
        board.expectSent([])
        try board.auditAccessibility()
    }

    // MARK: Pass-and-play (online-game#C77, C78, C84)

    @MainActor func testPassAndPlayHasNoArrowsNoMarkAndNoMovesInItsSummary() throws {
        let board = BoardRobot()
        board.launch()
        board.tap("e2", "e4")
        board.expectStatus("Black to move.")
        board.expectSquare("e4", "e4, White pawn")
        board.expectColour(of: board.square("e2"), at: Self.corner, "#F1EEE6", "e2, a light square")
        board.expectColour(of: board.square("e4"), at: Self.corner, "#F1EEE6", "e4, a light square")
        XCTAssertFalse(board.previousMove.exists || board.nextMove.exists)
        XCTAssertFalse(board.summary.label.contains("move:"), board.summary.label)
        for action in ["Agree draw", "Resign", "More"] { XCTAssertTrue(board.app.buttons[action].exists, action) }
        try board.auditAccessibility()
    }

    /// Quick taps with a finger's own gap between them, unlike `doubleTap()`, whose second starts as its first ends.
    @MainActor static func tapQuickly(_ button: XCUIElement, times: Int) throws {
        let centre = Fingers.centre(of: button)
        for _ in 0..<times { try Fingers.tap(at: centre) }
    }
}
