import XCTest

/// Online resignation on either Player's turn (online-game#C46, C36 and C73): the confirmation belongs to the game, so
/// a move or a draw offer that arrives behind it leaves it open, and a double or an automatic double closes it without
/// resigning.
final class OnlineResignUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    @MainActor func testTheConfirmationSurvivesTheOpponentsMoveAndTheResignationCounts() throws {
        let resigned = try OnlineMatchUITests.json(OnlineMatchUITests.accepted(
            BoardRobot.onlineFixtureGame("resign-sent-before-move")))
        let moved = try BoardRobot.onlineFixtureGame("move-accepted", ["seat": "black", "legalMoves": [["from": "e7", "to": "e5"]]])
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(seat: "black", ["legalMoves": [[String: String]]()]), poll: moved, environment: [
            "CUTE_UITEST_ONLINE_ACTION_REPLIES": "{\"resign\":\(resigned)}", "CUTE_UITEST_ONLINE_POLL_AFTER_LOOKUPS": "5",
        ])
        board.expectStatus("White to move.")
        askToResign(board)
        XCTAssertTrue(board.confirmation.staticTexts["Resign as Black?"].exists)
        XCTAssertEqual(board.confirmation.staticTexts["consequence"].label, "White wins 1 point and the game.")
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C46-confirm-on-the-opponents-turn", to: self)
        Thread.sleep(forTimeInterval: 12)
        XCTAssertTrue(board.confirmation.exists, "White's move left it open")
        // Cancelling changes nothing, and shows that the move had arrived.
        board.keepPlaying()
        board.expectStatus("Your move.")
        board.expectSquare("e4", "e4, White pawn")

        askToResign(board)
        board.confirm()
        board.expectStatus("Game over. White wins 1 point. You resigned. Ada not ready, Grace not ready.")
        board.expectSquare("e4", "e4, White pawn")
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C46-resigned", to: self)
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
                                   environment: ["CUTE_UITEST_ONLINE_POLL_AFTER_LOOKUPS": "5"])
            board.expectStatus("White to move.")
            askToResign(board)
            XCTAssertTrue(board.confirmation.waitForNonExistence(timeout: 30), name)
            board.expectStatus(status)
            XCTAssertFalse(board.resign.isEnabled, name)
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
}
