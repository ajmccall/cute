import XCTest

/// The haptics an online game gives (online-game#C86), on the running board with a scripted service. Dragged moves,
/// promotions, rejected moves and Retry are in `OnlineDragUITests`; a double, an automatic double and what arrives while
/// looking back in `OnlineMoveHistoryUITests`; the cube's own gestures and a take in `OnlineBoardUITests`.
final class OnlineHapticsUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    private static let afterE4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1"
    /// White's double waits for Black.
    private static var doubled: [String: Any] {
        ["revision": 2, "state": "awaitingDouble", "legalMoves": [[String: String]](),
         "pendingDouble": ["offerer": "white", "responder": "black"]]
    }

    @MainActor func testATappedMoveGivesOneAtOnceAndNoneWhenItIsConfirmed() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(), action: BoardRobot.onlineGame(["revision": 2, "fen": Self.afterE4]),
                               environment: ["CUTE_UITEST_HOLD_ACTION": "1"])
        board.expectStatus("Your move.")
        board.tap("e2")
        board.expectValue(of: "e2", "Selected")
        board.expectHaptics(0)
        board.tap("e4")
        board.expectHaptics(1)
        XCTAssertEqual(board.square("e4").value as? String, "Not confirmed", "the haptic came before the reply")
        board.expectStatus("Black to move.")
        board.expectHaptics(1)
        try board.auditAccessibility()
    }

    @MainActor func testTheirDeclineAndTheirMateEachGiveOneAndTheirLeavingNone() throws {
        func over(_ game: [String: Any], winner: String, _ reason: String) throws -> [String: Any] {
            let award = ["white": winner == "white" ? 2 : 0, "black": winner == "black" ? 2 : 0]
            return try betweenGames(BoardRobot.onlineGame(game.merging([
                "revision": 9, "legalMoves": [[String: String]](),
                "result": ["winner": winner, "reason": reason, "awardHalfPoints": award] as [String: Any],
            ]) { $1 }), award: award)
        }
        for (before, status, after, ending, haptics) in [
            (Self.doubled, "Waiting for Black. You doubled to 2.", try over([:], winner: "white", "doubleDeclined"),
             "Game over. You win 1 point. Black declined your double.", 1),
            (["revision": 4, "fen": "rnbqkbnr/pppp1ppp/8/4p3/6P1/5P2/PPPPP2P/RNBQKBNR b KQkq g3 0 2",
              "moveHistory": BoardRobot.history("f2f3 e7e5 g2g4")], "Black to move.",
             try over(["fen": "rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3", "inCheck": true],
                      winner: "black", "checkmate"),
             "Game over. Black wins 1 point. Checkmate.", 1),
            (Self.doubled, "Waiting for Black. You doubled to 2.",
             try matchOver(BoardRobot.onlineGame(["revision": 9]), winner: "white", concession: true),
             "You won by concession.", 0),
        ] {
            let board = BoardRobot()
            try board.launchOnline(BoardRobot.onlineGame(before), poll: after, afterLookups: 3)
            board.expectStatus(status)
            board.expectHaptics(0)
            board.expectStatus(ending)
            board.expectHaptics(haptics)
            try board.auditAccessibility()
        }
    }

    @MainActor func testAMoveMadeBeforeTheBoardOpensGivesNone() throws {
        let board = BoardRobot()
        // Online play reads the opening position, and the board White's move.
        try board.launchOnline(BoardRobot.onlineGame(seat: "black"),
                               poll: BoardRobot.onlineGame(seat: "black", ["revision": 2, "fen": Self.afterE4]), afterLookups: 1)
        board.expectStatus("Your move. Clocks start after your first move.")
        board.expectSquare("e4", "e4, White pawn")
        board.expectHaptics(0)
        try board.auditAccessibility()
    }

    @MainActor func testPuttingTheCubeBackAndTakingWithTheButtonGiveNone() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(seat: "black", Self.doubled), action: BoardRobot.onlineGame(seat: "black", [
            "revision": 3, "stake": 2, "nextDoubler": "black", "legalMoves": [[String: String]]()]))
        board.expectStatus("White doubles to 2.")
        // Let go over the headline, which isn't a place for it.
        board.dragCube(to: board.app.staticTexts["status"])
        board.expectSent([])
        board.app.buttons["Take"].tap()
        board.expectStatus("White to move. You took 2.")
        board.expectHaptics(0)
        try board.auditAccessibility()
    }

    // MARK: Against a real service

    /// Opt-in, with the service, proxy and Players of the draw checks (ios/ONLINE-CHECKPOINT.md): the Haptics, online
    /// scenario in `docs/scenarios.md`, with this phone's haptics counted from the start.
    @MainActor func testRealServiceEveryMoveAndTheCubeGiveOneAndNothingElseDoes() async throws {
        let match = try await ServiceMatch(name: "real-haptics")
        let phone = match.phone, board = match.board, app = match.app
        let back = app.navigationBars.buttons.firstMatch

        // Game 1, as White. A tapped move gives its haptic while it is still on its way.
        match.open(as: "White")
        phone.waitStatus("Your move.")
        try await match.arm("hold", "move")
        board.tap("e2", "e4")
        board.expectHaptics(1)
        XCTAssertEqual(board.square("e4").value as? String, "Not confirmed", "the haptic came before the reply")
        phone.waitStatus("Black to move.")
        try await match.play("e7e5")
        phone.waitStatus("Your move.")
        board.expectHaptics(2)

        // A drag put back, then one that moves.
        board.dragPiece("g1", to: "g5")
        board.expectSquare("g1", "g1, White knight")
        board.expectHaptics(2)
        board.dragPiece("g1", to: "f3")
        phone.waitStatus("Black to move.")
        board.expectHaptics(3)

        // Their move while this phone looks back, and the arrows.
        board.previousMove.tap()
        try await match.play("b8c6")
        phone.waitStatus("Your move.")
        board.expectSquare("f3", "f3, Empty")
        board.expectHaptics(4)
        try OnlineMoveHistoryUITests.tapQuickly(board.nextMove, times: 2)
        board.expectArrows(previous: true, next: false)

        // The reply is lost, and Retry counts the move once.
        try await match.arm("lose", "move")
        board.tap("f1", "c4")
        phone.waitStatus(containing: "Can’t reach the game.")
        phone.reveal(app.buttons["Retry"])
        app.buttons["Retry"].tap()
        phone.waitStatus("Black to move.")
        board.expectHaptics(5)

        // Their moves while this phone is in another app, and on another screen.
        XCUIDevice.shared.press(.home)
        try await match.play("g8f6")
        app.activate()
        phone.waitStatus("Your move.")
        board.expectHaptics(5)
        board.tap("d2", "d3")
        phone.waitStatus("Black to move.")
        board.expectHaptics(6)
        back.tap()
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: 12))
        try await match.play("f8c5")
        phone.resume()
        phone.waitStatus("Your move.")
        board.expectHaptics(6)

        // Your move triggers an automatic double, which both Players answer.
        board.tap("b1", "c3")
        phone.waitStatus(containing: "Automatic double.")
        phone.reveal(app.buttons["Continue"])
        app.buttons["Continue"].tap()
        phone.waitStatus(containing: "You chose Continue.")
        let decision = try await match.current("Black").pendingAutomatic?.decisionId
        try await match.act("answerAutomatic", as: "Black", ["decisionId": try XCTUnwrap(decision), "answer": "continue"])
        phone.waitStatus(containing: "Both continued.")
        board.expectHaptics(7)

        // Their double and your take, then your double and their take.
        try await match.act("offerDouble", as: "Black")
        phone.waitStatus("Black doubles to 4.")
        board.expectHaptics(8)
        board.doubleTapCube()
        phone.waitStatus(containing: "You took 4.")
        board.expectHaptics(9)
        try await match.play("d7d6")
        phone.waitStatus(containing: "Your move.")
        board.expectHaptics(10)
        board.doubleTapCube()
        phone.waitStatus(containing: "You doubled to 8.")
        board.expectHaptics(11)
        try await match.act("take", as: "Black")
        phone.waitStatus(containing: "Black took 8.")
        board.expectHaptics(12)

        // A draw offer and its answer.
        phone.reveal(app.buttons["Offer draw"])
        app.buttons["Offer draw"].tap()
        phone.waitStatus(containing: "You offered a draw.")
        try await match.act("declineDraw", as: "Black")
        phone.waitStatus(containing: "Draw declined.")
        board.expectHaptics(12)

        // Your resignation, and the next game starting.
        board.resign.tap()
        board.confirm()
        phone.waitStatus(containing: "You resigned.")
        app.terminate()
        try await match.nextGame()

        // Game 2, as Black, opened a move before Black promotes.
        try await match.play("g1f3 a7a5 f3g1 a5a4 g1f3 a4a3 f3g1 a3b2 g1f3")
        match.open(as: "Black")
        phone.waitStatus("Your move.")
        board.tap("b2", "a1")
        let promotion = app.descendants(matching: .any)["promotion"]
        XCTAssertTrue(promotion.waitForExistence(timeout: BoardRobot.settleTimeout))
        board.expectHaptics(12)
        app.buttons["Cancel: keep the pawn on b2"].tap()
        XCTAssertTrue(promotion.waitForNonExistence(timeout: BoardRobot.settleTimeout))
        board.tap("a1")
        promotion.buttons["Queen"].tap()
        phone.waitStatus("White to move.")
        board.expectHaptics(13)
        // Your double, and their decline.
        try await match.play("g2g3")
        phone.waitStatus("Your move.")
        board.expectHaptics(14)
        board.dragCube(to: board.square("d5"))
        phone.waitStatus(containing: "Waiting for White.")
        board.expectHaptics(15)
        try await match.act("decline", as: "White")
        phone.waitStatus(containing: "White declined your double.")
        board.expectHaptics(16)
        app.terminate()
        try await match.nextGame()

        // Game 3, as White: their move is mate.
        try await match.play("f2f3 e7e5 g2g4")
        match.open(as: "White")
        phone.waitStatus("Black to move.")
        try await match.play("d8h4")
        phone.waitStatus(containing: "Checkmate.")
        board.expectHaptics(17)
        app.terminate()
        try await match.nextGame()

        // Game 4, as Black: their move triggers an automatic double, then they leave.
        try await match.play("e2e4 e7e5 g1f3 g8f6 f1c4 b8c6 d2d3 f8c5")
        match.open(as: "Black")
        phone.waitStatus("White to move.")
        try await match.play("b1c3")
        phone.waitStatus(containing: "Automatic double.")
        board.expectHaptics(18)
        try await match.act("leaveMatch", as: "White")
        phone.waitStatus("You won by concession.")
        board.expectHaptics(18)
        try board.auditAccessibility()
    }
}
