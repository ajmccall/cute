import XCTest

/// Online board evidence through the real screens with the contract's snapshots.
final class OnlineEvidenceUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    @MainActor func testHeldActionLabelsCachedBoardUntilConfirmed() throws {
        let board = BoardRobot()
        let after = try BoardRobot.onlineGame(["revision": 2, "legalMoves": [[String: String]](),
                                               "fen": "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1"])
        try board.launchOnline(BoardRobot.onlineGame(), action: after, environment: ["CUTE_UITEST_HOLD_ACTION": "1"])
        board.expectStatus("Your move.")
        board.tap("e2", "e4")
        board.expectStatus("Checking your action…")
        board.expectLabel(of: board.tag("white"), "Not confirmed", "your tag")
        board.expectSquare("e2", "e2, White pawn")
        XCTAssertFalse(board.resign.isEnabled)
        XCTAssertFalse(board.cube.isEnabled)
        try board.auditAccessibility()
        board.expectStatus("Black to move.")
        XCTAssertFalse(board.app.staticTexts["Last confirmed position"].exists)
        board.expectSquare("e4", "e4, White pawn")
        try board.auditAccessibility()
    }

    @MainActor func testEnPassantAndPromotedCaptureOnBothSeatOrientations() throws {
        let board = BoardRobot()
        let before = try BoardRobot.onlineGame(["fen": "4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1",
                                                "legalMoves": [["from": "e5", "to": "d6"]]])
        var after = before
        after["revision"] = 2
        after["fen"] = "4k3/8/3P4/8/8/8/8/4K3 b - - 0 1"
        after["captures"] = ["white": ["pawn"], "black": [String]()]
        after["legalMoves"] = [[String: String]]()
        try board.launchOnline(before, action: after)
        board.expectStatus("Your move.")
        board.tap("e5", "d6")
        board.expectStatus("Black to move.")
        board.expectText("captures-white", "Captured by White: 1 pawn")
        board.expectText("advantage", "White ahead by 1 in material")
        XCTAssertTrue(board.isAtBottom("White"))
        try board.auditAccessibility(); attach("online-game-C6-en-passant-white")

        var blackSeen = after
        blackSeen["seat"] = "black"
        try board.launchOnline(blackSeen)
        board.expectStatus("Your move.")
        board.expectText("captures-white", "Captured by White: 1 pawn")
        board.expectText("advantage", "White ahead by 1 in material")
        XCTAssertTrue(board.isAtBottom("Black"))
        try board.auditAccessibility(); attach("online-game-C6-en-passant-black")

        let beforeBlack = try BoardRobot.onlineGame(seat: "black", ["fen": "Qr2k3/8/8/8/8/8/8/4K3 b - - 0 1",
                                                                    "legalMoves": [["from": "b8", "to": "a8"]]])
        var afterBlack = beforeBlack
        afterBlack["revision"] = 2
        afterBlack["fen"] = "r3k3/8/8/8/8/8/8/4K3 w - - 0 1"
        afterBlack["captures"] = ["white": [String](), "black": ["queen"]]
        afterBlack["legalMoves"] = [[String: String]]()
        try board.launchOnline(beforeBlack, action: afterBlack)
        board.expectStatus("Your move.")
        board.tap("b8", "a8")
        board.expectStatus("White to move.")
        board.expectText("captures-black", "Captured by Black: 1 queen")
        board.expectText("advantage", "Black ahead by 5 in material")
        XCTAssertTrue(board.isAtBottom("Black"))
        try board.auditAccessibility(); attach("online-game-C6-promoted-capture-black")

        var whiteSeen = afterBlack
        whiteSeen["seat"] = "white"
        try board.launchOnline(whiteSeen)
        board.expectStatus("Your move.")
        board.expectText("captures-black", "Captured by Black: 1 queen")
        board.expectText("advantage", "Black ahead by 5 in material")
        XCTAssertTrue(board.isAtBottom("White"))
        try board.auditAccessibility()
    }

    @MainActor func testPromotionWithoutCaptureChangesMaterial() throws {
        let board = BoardRobot()
        let game = try BoardRobot.onlineGame(["fen": "4k3/P7/8/8/8/8/8/4K3 w - - 0 1",
                                              "legalMoves": [["from": "a7", "to": "a8", "promotion": "queen"]]])
        var after = game
        after["revision"] = 2
        after["fen"] = "Q3k3/8/8/8/8/8/8/4K3 b - - 0 1"
        after["legalMoves"] = [[String: String]]()
        try board.launchOnline(game, action: after)
        board.expectStatus("Your move.")
        board.expectText("advantage", "White ahead by 1 in material")
        board.tap("a7", "a8"); board.app.buttons["Queen"].tap()
        board.expectStatus("Black to move.")
        board.expectText("advantage", "White ahead by 9 in material")
        board.expectText("captures-white", "Captured by White: none")
        board.expectText("captures-black", "Captured by Black: none")
        try board.auditAccessibility(); attach("online-game-C6-promotion")

        var blackSeen = after
        blackSeen["seat"] = "black"
        try board.launchOnline(blackSeen)
        board.expectStatus("Your move.")
        board.expectText("advantage", "White ahead by 9 in material")
        board.expectText("captures-white", "Captured by White: none")
        XCTAssertTrue(board.isAtBottom("Black"))
        try board.auditAccessibility()
    }

    @MainActor func testCubeEligibilityInCheckAtCapAndWrongSeat() throws {
        let board = BoardRobot()
        var game = try BoardRobot.onlineGame(["fen": "4k3/8/8/8/8/8/4r3/4K3 w - - 0 1", "inCheck": true,
                                              "legalMoves": [[String: String]]()])
        var offered = game
        offered["revision"] = 2; offered["state"] = "awaitingDouble"
        offered["pendingDouble"] = ["offerer": "white", "responder": "black"]
        try board.launchOnline(game, action: offered)
        board.expectStatus("Your move. Check.")
        XCTAssertTrue(board.cube.isEnabled, "In check the side to move may still double")
        try board.auditAccessibility(); attach("11.7-check-your-move")
        board.doubleTapCube()
        board.expectStatus("Waiting for Black. You doubled to 2.")
        board.expectCube("Doubling cube at 2, in the middle of the board, offered.")
        XCTAssertFalse(board.app.buttons["Take"].exists); XCTAssertFalse(board.app.buttons["Decline"].exists)
        XCTAssertFalse(board.resign.isEnabled)

        game["stake"] = 64; game["nextDoubler"] = "white"
        try board.launchOnline(game)
        board.expectStatus("Your move. Check.")
        board.expectCube("Doubling cube at 64, on your side.")
        XCTAssertFalse(board.cube.isEnabled)
        try board.auditAccessibility(); attach("online-game-C9-cap")

        game["stake"] = 2; game["nextDoubler"] = "black"
        try board.launchOnline(game)
        board.expectCube("Doubling cube at 2, on Black's side.")
        XCTAssertFalse(board.cube.isEnabled)
        try board.auditAccessibility()

        game["stake"] = 1; game["nextDoubler"] = NSNull(); game["seat"] = "black"
        try board.launchOnline(game)
        board.expectStatus("White to move. Check.")
        board.expectCube("Doubling cube at 1, free.")
        XCTAssertFalse(board.cube.isEnabled); XCTAssertFalse(board.resign.isEnabled)
        try board.auditAccessibility()
    }

    @MainActor func testFinalReasonsAndPointsOnBothSeats() throws {
        let board = BoardRobot()
        for (reason, winner, expected, seat) in [
            ("checkmate", "black", "Game over. Black wins 1 point. Checkmate.", "white"),
            ("resignation", "white", "Game over. White wins 1 point. You resigned.", "black"),
            ("resignation", "white", "Game over. You win 1 point. Black resigned.", "white"),
            ("stalemate", "", "Game over. Draw: half a point each. Stalemate.", "white"),
            ("insufficientMaterial", "", "Game over. Draw: half a point each. Insufficient material.", "black"),
        ] {
            let awards = winner.isEmpty ? ["white": 1, "black": 1]
                : (winner == "white" ? ["white": 2, "black": 0] : ["white": 0, "black": 2])
            try board.launchOnline(betweenGames(BoardRobot.onlineGame(seat: seat, [
                "legalMoves": [[String: String]](),
                "result": ["winner": winner.isEmpty ? NSNull() : winner as Any, "reason": reason, "awardHalfPoints": awards],
            ]), award: awards))
            board.expectStatus(expected + (seat == "white" ? " Grace not ready. Ada not ready." : " Ada not ready. Grace not ready."))
            XCTAssertFalse(board.resign.isEnabled); XCTAssertTrue(board.app.buttons["Next game"].exists)
            XCTAssertTrue(board.app.buttons["Leave match"].exists)
            try board.auditAccessibility(); attach("online-game-C11-\(reason)-\(seat)")
        }
    }

    @MainActor func testDeclineShowsFinalPointsAndFrozenBoard() throws {
        let board = BoardRobot()
        let game = try BoardRobot.onlineGame(seat: "black", ["state": "awaitingDouble", "legalMoves": [[String: String]](),
                                                             "pendingDouble": ["offerer": "white", "responder": "black"]])
        var after = game
        after["revision"] = 2; after["state"] = "betweenGames"; after["pendingDouble"] = NSNull()
        after["result"] = ["winner": "white", "reason": "doubleDeclined", "awardHalfPoints": ["white": 2, "black": 0]]
        try setBetweenGames(&after, award: ["white": 2, "black": 0])
        try board.launchOnline(game, action: after)
        board.expectStatus("White doubles to 2.")
        board.app.buttons["Decline"].tap()
        board.expectStatus("Game over. White wins 1 point. You declined the double. Ada not ready. Grace not ready.")
        board.expectCube("Final stake 1, to White.")
        board.expectSquare("e2", "e2, White pawn")
        XCTAssertFalse(board.app.buttons["Take"].exists); XCTAssertFalse(board.resign.isEnabled)
        XCTAssertTrue(board.app.buttons["Next game"].exists)
        try board.auditAccessibility(); attach("5.2-result-double-declined-black")
    }

    private func attach(_ name: String) {
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = name; screenshot.lifetime = .keepAlways; add(screenshot)
    }
}
