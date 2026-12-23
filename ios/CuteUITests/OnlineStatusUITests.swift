import XCTest

/// The online board while an action is unconfirmed, disconnected or rejected (online-game#C34, C38), and what the board
/// announces (online-game#C28, local-game#C36 through online-game#C40), driven through the real screens with a
/// scripted service.
final class OnlineStatusUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    private static let afterE4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1"

    /// White's e2–e4 as the service confirms it.
    @MainActor private func afterYourMove() throws -> [String: Any] {
        try BoardRobot.onlineGame(["revision": 2, "fen": Self.afterE4, "legalMoves": [[String: String]]()])
    }

    // MARK: Unconfirmed (online-game#C38)

    @MainActor func testAnUnconfirmedMoveIsMarkedNotConfirmedAndNeverShownAsPlayed() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(), action: afterYourMove(),
                               environment: ["CUTE_UITEST_HOLD_ACTION": "1"])
        board.expectStatus("Your move.")
        board.expectLabel(of: board.connectionChip, "Connected", "the connection chip")
        board.tap("e2", "e4")

        board.expectStatus("Checking your action…")
        board.expectLabel(of: board.tag("white"), "Not confirmed", "your tag")
        board.expectLabel(of: board.connectionChip, "Checking…", "the connection chip")
        // The move is marked on the board as not confirmed, and the pawn is still where it was.
        board.expectValue(of: "e4", "Not confirmed")
        board.expectSquare("e4", "e4, Empty")
        board.expectSquare("e2", "e2, White pawn")
        XCTAssertFalse(board.resign.isEnabled)
        XCTAssertFalse(board.cube.isEnabled)
        board.attachScreenshot(named: "2.4-sending-your-move", to: self)
        try board.auditAccessibility()
        board.expectAnnouncedOnce("Checking your action…")

        board.expectStatus("Black to move.")
        board.expectLabel(of: board.connectionChip, "Connected", "the connection chip")
        board.expectValue(of: "e4", "")
        board.expectSquare("e4", "e4, White pawn")
    }

    // MARK: Disconnected (online-game#C34, C38)

    @MainActor func testOfflineShowsTheLastConfirmedPositionPausedWithRetryInTheAnswerRow() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(), action: afterYourMove(),
                               environment: ["CUTE_UITEST_ONLINE_ACTION_RESULT": "offline"])
        board.expectStatus("Your move.")
        board.tap("e2", "e4")

        board.expectStatus("Last confirmed position. Couldn’t confirm the latest game state.")
        board.expectLabel(of: board.connectionChip, "Offline", "the connection chip")
        board.expectLabel(of: board.tag("white"), "Not confirmed", "your tag")
        XCTAssertFalse(board.tag("black").exists)
        board.expectSquare("e2", "e2, White pawn")
        // The move isn't resolved: it stays marked on its destination, and is never shown as played.
        board.expectValue(of: "e4", "Not confirmed")
        board.expectSquare("e4", "e4, Empty")
        // The cube and the game actions pause, the board isn't playable, and Retry is in the answer row.
        XCTAssertFalse(board.cube.isEnabled)
        XCTAssertFalse(board.resign.isEnabled)
        XCTAssertTrue(board.moreButton.isEnabled)
        let retry = board.app.buttons["Retry"]
        XCTAssertTrue(retry.waitForExistence(timeout: BoardRobot.settleTimeout))
        XCTAssertGreaterThan(retry.frame.minY, board.resign.frame.maxY, "Retry under the actions row")
        board.square("e2").tap()
        XCTAssertNotEqual(board.square("e2").value as? String, "Selected")
        // Announced once, though the board keeps checking every two seconds.
        board.expectAnnouncedOnce("Last confirmed position. Couldn’t confirm the latest game state.")
        board.attachScreenshot(named: "5.4-offline", to: self)
        try board.auditAccessibility()
    }

    // MARK: Rejected (online-game#C38)

    @MainActor func testARejectedMoveSaysActionNotAppliedWithThePositionAsItWas() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(), environment: ["CUTE_UITEST_ONLINE_ACTION_RESULT": "rejected"])
        board.expectStatus("Your move.")
        board.tap("e2", "e4")

        board.expectStatus("Action not applied.")
        board.expectSquare("e2", "e2, White pawn")
        board.expectSquare("e4", "e4, Empty")
        board.expectLabel(of: board.connectionChip, "Connected", "the connection chip")
        board.expectAnnouncedOnce("Action not applied.")
        board.attachScreenshot(named: "11.6-action-refused", to: self)
        try board.auditAccessibility()
        // Play goes on from the position as it was.
        XCTAssertTrue(board.resign.isEnabled)
        board.square("e2").tap()
        board.expectValue(of: "e2", "Selected")
    }

    // MARK: Announcements (online-game#C28, local-game#C36)

    @MainActor func testADoubleArrivingIsAnnouncedOnceWithItsChoices() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(seat: "black"), poll: BoardRobot.onlineGame(seat: "black", [
            "revision": 2, "state": "awaitingDouble", "legalMoves": [[String: String]](),
            "pendingDouble": ["offerer": "white", "responder": "black"],
        ]))
        board.expectStatus("White to move.")
        board.expectAnnouncedOnce("White doubles to 2. Take: play for 2 points. Decline: lose 1 point.")
    }

    @MainActor func testAnAutomaticDoubleArrivingIsAnnouncedOnceWithItsChoices() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(["fen": Self.afterE4, "legalMoves": [[String: String]]()]),
                               poll: automaticDecision(yourAnswer: nil))
        board.expectStatus("Black to move.")
        board.expectAnnouncedOnce("Your choice is private. Automatic double. If only one of you continues, they win "
            + "1 point. Continue: both continue: play for 2 points. Stop: both stop: draw, half a point each.")
    }

    @MainActor func testAfterYourAutomaticAnswerOnlyYourOwnChoiceIsAnnounced() throws {
        let board = BoardRobot()
        var answered = try automaticDecision(yourAnswer: "continue")
        answered["revision"] = 13
        try board.launchOnline(automaticDecision(yourAnswer: nil), action: answered)
        board.app.buttons["Continue"].tap()
        let waiting = "Your choice is private. Waiting for Black. You chose Continue. "
            + "If only one of you continues, they win 1 point."
        board.expectStatus(waiting)
        board.expectAnnouncedOnce(waiting)
        XCTAssertFalse(board.announcements.contains { $0.contains("Black chose") || $0.contains("Black continued") },
                       "\(board.announcements)")
    }

    @MainActor func testOnceBothHaveAnsweredBothChoicesAreAnnouncedTogether() throws {
        let board = BoardRobot()
        var continued = try automaticDecision(yourAnswer: nil)
        continued["revision"] = 14
        continued["state"] = "playing"
        continued["stake"] = 2
        continued["pendingAutomatic"] = NSNull()
        continued["automaticOutcome"] = ["decisionId": "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90",
                                         "currentStake": 1, "proposedStake": 2,
                                         "choices": ["white": "continue", "black": "continue"], "outcome": "bothContinued"]
        try board.launchOnline(automaticDecision(yourAnswer: "continue"), poll: continued)
        board.expectStatus("Your choice is private. Waiting for Black. You chose Continue. "
                           + "If only one of you continues, they win 1 point.")
        board.expectStatus("Black to move. Both continued.")
        board.expectAnnouncedOnce("Black to move. Both continued.")
    }

    /// The contract's live automatic decision on White's seat, with its answer as given.
    @MainActor private func automaticDecision(yourAnswer: String?) throws -> [String: Any] {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "automatic-triggered", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let response = try XCTUnwrap(fixture["response"] as? [String: Any])
        var game = try XCTUnwrap(response["game"] as? [String: Any])
        game["seat"] = "white"
        var automatic = try XCTUnwrap(game["pendingAutomatic"] as? [String: Any])
        automatic["yourAnswer"] = yourAnswer ?? NSNull()
        game["pendingAutomatic"] = automatic
        return game
    }
}
