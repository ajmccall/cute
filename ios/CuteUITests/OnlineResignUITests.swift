import XCTest

/// Online resignation on either Player's turn (online-game#C46, C36, C38 and C73): the confirmation belongs to the
/// game, so a move, a draw offer or its answer that arrives behind it leaves it open, and a double, an automatic double,
/// the end of the game or losing the connection closes it without resigning.
final class OnlineResignUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    @MainActor func testTheConfirmationSurvivesTheOpponentsMoveAndTheResignationCounts() throws {
        let moved = try BoardRobot.onlineFixtureGame("move-accepted", ["seat": "black", "legalMoves": [["from": "e7", "to": "e5"]]])
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(seat: "black", ["legalMoves": [[String: String]]()]),
                               actions: ["resign": BoardRobot.onlineFixtureGame("resign-sent-before-move")],
                               poll: moved, afterLookups: 5)
        board.expectStatus("White to move.")
        askToResign(board)
        board.expectStatus("White to move.")
        XCTAssertTrue(board.confirmation.staticTexts["Resign as Black?"].exists)
        XCTAssertEqual(board.confirmation.staticTexts["consequence"].label, "White wins 1 point and the game.")
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C46-confirm-on-the-opponents-turn", to: self)
        expectConfirmationOpen(on: board, afterStatusBecomes: "Your move. Clocks start after your first move.")
        // Cancelling changes nothing.
        board.keepPlaying()
        board.expectStatus("Your move. Clocks start after your first move.")
        board.expectSquare("e4", "e4, White pawn")

        askToResign(board)
        board.confirm()
        board.expectStatus("Game over. White wins 1 point. You resigned. Ada not ready, Grace not ready.")
        board.expectSquare("e4", "e4, White pawn")
    }

    @MainActor func testADrawOfferOrItsAnswerLeavesTheConfirmationOpen() throws {
        for (before, arriving, status) in [
            (try BoardRobot.onlineGame(seat: "black", ["legalMoves": [[String: String]]()]),
             try BoardRobot.onlineFixtureGame("draw-recipient-read"),
             "White offered a draw. White to move. Answer now, or wait for your move."),
            (try BoardRobot.onlineFixtureGame("draw-offered-by-black"),
             try BoardRobot.onlineFixtureGame("draw-offered-by-black", ["revision": 6, "pendingDraw": NSNull(), "drawDeclined": true]),
             "Your move. Draw declined. You can offer again on your next turn."),
        ] {
            let board = BoardRobot()
            try board.launchOnline(before, poll: arriving, afterLookups: 4)
            askToResign(board)
            XCTAssertNotEqual(board.app.staticTexts["status"].label, status, "It arrives behind the confirmation")
            expectConfirmationOpen(on: board, afterStatusBecomes: status)
        }
    }

    /// Offline, game actions pause (online-game#C38), so confirming then would do nothing.
    @MainActor func testLosingTheConnectionClosesTheConfirmationWithoutResigning() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(), afterLookups: 4,
                               environment: ["CUTE_UITEST_ONLINE_POLL_REPLY": "offline"])
        board.expectStatus("Your move.")
        askToResign(board)
        XCTAssertTrue(board.confirmation.waitForNonExistence(timeout: 30))
        board.expectStatus("Last confirmed position. Couldn’t confirm the latest game state.")
        XCTAssertFalse(board.resign.isEnabled)
        board.attachScreenshot(named: "online-game-C46-offline-closes-the-confirmation", to: self)
    }

    @MainActor func testADoubleAnAutomaticDoubleOrTheEndOfTheGameClosesTheConfirmationWithoutResigning() throws {
        for (name, arriving, status) in [
            ("a double", try BoardRobot.onlineGame(seat: "black", [
                "revision": 2, "state": "awaitingDouble", "legalMoves": [[String: String]](),
                "pendingDouble": ["offerer": "white", "responder": "black"]]), "White doubles to 2."),
            ("an automatic double", try BoardRobot.onlineFixtureGame("draw-closed-by-automatic", ["seat": "black"]),
             "Your choice is private. Automatic double. If only one of you continues, they win 1 point."),
            ("the opponent resigning", try BoardRobot.onlineFixtureGame("resign-on-opponents-turn", [
                "seat": "black", "result": ["winner": "black", "reason": "resignation", "awardHalfPoints": ["white": 0, "black": 2]]]),
             "Game over. You win 1 point. White resigned. Ada not ready, Grace not ready."),
        ] {
            let board = BoardRobot()
            try board.launchOnline(BoardRobot.onlineGame(seat: "black", ["legalMoves": [[String: String]]()]), poll: arriving,
                                   afterLookups: 5)
            board.expectStatus("White to move.")
            askToResign(board)
            XCTAssertTrue(board.confirmation.waitForNonExistence(timeout: 30), name)
            board.expectStatus(status)
            if name == "the opponent resigning" { board.expectNoGameActions(name) } else { XCTAssertFalse(board.resign.isEnabled, name) }
        }
    }

    @MainActor func testWithADrawOfferOpenFromEitherSideResignIsLiveAndAsksFirst() throws {
        for (fixture, side) in [("draw-offered", "White"), ("draw-offer-moved", "White"), ("draw-recipient-read", "Black"),
                                ("draw-recipient-read-after-move", "Black")] {
            let board = BoardRobot()
            try board.launchOnline(BoardRobot.onlineFixtureGame(fixture))
            askToResign(board)
            XCTAssertTrue(board.confirmation.staticTexts["Resign as \(side)?"].exists, fixture)
            board.keepPlaying()
            XCTAssertTrue(board.resign.isEnabled, fixture)
        }
    }

    @MainActor private func askToResign(_ board: BoardRobot, file: StaticString = #filePath, line: UInt = #line) {
        board.reveal([board.resign], file: file, line: line)
        board.resign.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout), file: file, line: line)
    }

    /// Waits for what arrives to show behind the open confirmation, and checks that it left the confirmation open.
    @MainActor private func expectConfirmationOpen(on board: BoardRobot, afterStatusBecomes status: String,
                                                   file: StaticString = #filePath, line: UInt = #line) {
        let arrived = board.app.staticTexts.matching(NSPredicate(format: "identifier == 'status' AND label == %@", status))
        XCTAssertTrue(arrived.firstMatch.waitForExistence(timeout: 30), status, file: file, line: line)
        Thread.sleep(forTimeInterval: 1)
        XCTAssertTrue(board.confirmation.exists, "\(status) left the confirmation open", file: file, line: line)
    }
}
