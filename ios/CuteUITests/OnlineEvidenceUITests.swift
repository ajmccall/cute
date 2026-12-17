import XCTest

/// Online board evidence through the real screens with the contract's snapshots.
final class OnlineEvidenceUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    @MainActor func testHeldActionLabelsCachedBoardUntilConfirmed() throws {
        let before = try snapshot("lookup-playing")
        var after = before
        after["revision"] = 2
        after["fen"] = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1"
        after["legalMoves"] = [[String: String]]()
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "held-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_REPLY": try json(["game": before]),
                                 "CUTE_UITEST_ONLINE_MOVE_REPLY": try json(actionReply(after)),
                                 "CUTE_UITEST_HOLD_ACTION": "1"]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        app.buttons["square-e2"].tap(); app.buttons["square-e4"].tap()
        XCTAssertTrue(app.staticTexts["Checking your action…"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Last confirmed position"].exists)
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertFalse(app.buttons["Resign game"].exists)
        try app.performAccessibilityAudit()
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 15))
        XCTAssertFalse(app.staticTexts["Last confirmed position"].exists)
        XCTAssertEqual(app.buttons["square-e4"].label, "e4, White pawn")
        try app.performAccessibilityAudit()
    }

    @MainActor func testEnPassantAndPromotedCaptureOnBothSeatOrientations() throws {
        let initial = try snapshot("lookup-playing")
        var before = initial
        before["fen"] = "4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1"
        before["legalMoves"] = [["from": "e5", "to": "d6"]]
        var after = before
        after["revision"] = 2
        after["fen"] = "4k3/8/3P4/8/8/8/8/4K3 b - - 0 1"
        after["captures"] = ["white": ["pawn"], "black": []]
        after["legalMoves"] = [[String: String]]()
        var app = try open(before, accepted: actionReply(after))
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        app.buttons["square-e5"].tap(); app.buttons["square-d6"].tap()
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["captures-white"].label, "Captured by White: 1 pawn")
        XCTAssertEqual(app.staticTexts["advantage"].label, "White ahead by 1 in material")
        XCTAssertGreaterThan(app.buttons["square-a1"].frame.midY, app.buttons["square-a8"].frame.midY)
        let board = BoardRobot()
        board.reveal([app.staticTexts["captures-white"]])
        try board.auditAccessibility(); attach("online-game-C6-en-passant-white")
        app.terminate()

        var blackSeen = after
        blackSeen["seat"] = "black"
        app = try open(blackSeen)
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["captures-white"].label, "Captured by White: 1 pawn")
        XCTAssertEqual(app.staticTexts["advantage"].label, "White ahead by 1 in material")
        XCTAssertGreaterThan(app.buttons["square-a8"].frame.midY, app.buttons["square-a1"].frame.midY)
        try BoardRobot().auditAccessibility(); attach("online-game-C6-en-passant-black"); app.terminate()

        var beforeBlack = try snapshot("lookup-playing")
        beforeBlack["seat"] = "black"
        beforeBlack["names"] = ["white": "Ada", "black": "Grace"]
        beforeBlack["fen"] = "Qr2k3/8/8/8/8/8/8/4K3 b - - 0 1"
        beforeBlack["legalMoves"] = [["from": "b8", "to": "a8"]]
        var afterBlack = beforeBlack
        afterBlack["revision"] = 2
        afterBlack["fen"] = "r3k3/8/8/8/8/8/8/4K3 w - - 0 1"
        afterBlack["captures"] = ["white": [], "black": ["queen"]]
        afterBlack["legalMoves"] = [[String: String]]()
        app = try open(beforeBlack, accepted: actionReply(afterBlack))
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 10))
        app.buttons["square-b8"].tap(); app.buttons["square-a8"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["captures-black"].label, "Captured by Black: 1 queen")
        XCTAssertEqual(app.staticTexts["advantage"].label, "Black ahead by 5 in material")
        XCTAssertGreaterThan(app.buttons["square-a8"].frame.midY, app.buttons["square-a1"].frame.midY)
        board.reveal([app.staticTexts["captures-black"]])
        try board.auditAccessibility(); attach("online-game-C6-promoted-capture-black")
        app.terminate()

        var whiteSeen = afterBlack
        whiteSeen["seat"] = "white"
        whiteSeen["names"] = ["white": "Ada", "black": "Grace"]
        app = try open(whiteSeen)
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["captures-black"].label, "Captured by Black: 1 queen")
        XCTAssertEqual(app.staticTexts["advantage"].label, "Black ahead by 5 in material")
        XCTAssertGreaterThan(app.buttons["square-a1"].frame.midY, app.buttons["square-a8"].frame.midY)
        try BoardRobot().auditAccessibility(); app.terminate()
    }

    @MainActor func testPromotionWithoutCaptureChangesMaterial() throws {
        var game = try snapshot("lookup-playing")
        game["fen"] = "4k3/P7/8/8/8/8/8/4K3 w - - 0 1"
        game["legalMoves"] = [["from": "a7", "to": "a8", "promotion": "queen"]]
        var after = game
        after["revision"] = 2
        after["fen"] = "Q3k3/8/8/8/8/8/8/4K3 b - - 0 1"
        after["legalMoves"] = [[String: String]]()
        var app = try open(game, accepted: actionReply(after))
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["advantage"].label, "White ahead by 1 in material")
        app.buttons["square-a7"].tap(); app.buttons["square-a8"].tap(); app.buttons["Queen"].tap()
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["advantage"].label, "White ahead by 9 in material")
        XCTAssertEqual(app.staticTexts["captures-white"].label, "Captured by White: none")
        XCTAssertEqual(app.staticTexts["captures-black"].label, "Captured by Black: none")
        let board = BoardRobot()
        board.reveal([app.staticTexts["captures-white"], app.staticTexts["captures-black"]])
        try board.auditAccessibility(); attach("online-game-C6-promotion")
        app.terminate()

        var blackSeen = after
        blackSeen["seat"] = "black"
        blackSeen["names"] = ["white": "Ada", "black": "Grace"]
        app = try open(blackSeen)
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["advantage"].label, "White ahead by 9 in material")
        XCTAssertEqual(app.staticTexts["captures-white"].label, "Captured by White: none")
        XCTAssertGreaterThan(app.buttons["square-a8"].frame.midY, app.buttons["square-a1"].frame.midY)
        try BoardRobot().auditAccessibility()
    }

    @MainActor func testCubeEligibilityInCheckAtCapAndWrongSeat() throws {
        var game = try snapshot("lookup-playing")
        game["fen"] = "4k3/8/8/8/8/8/4r3/4K3 w - - 0 1"; game["inCheck"] = true
        game["legalMoves"] = [[String: String]]()
        var offered = game
        offered["revision"] = 2; offered["state"] = "awaitingDouble"
        offered["pendingDouble"] = ["offerer": "white", "responder": "black"]
        var app = try open(game, accepted: actionReply(offered))
        XCTAssertTrue(app.staticTexts["White to move · Check"].waitForExistence(timeout: 10))
        let board = BoardRobot()
        board.reveal([app.buttons["Offer double"]]); XCTAssertTrue(app.buttons["Offer double"].isEnabled)
        try board.auditAccessibility(); attach("online-game-C9-check")
        app.buttons["Offer double"].tap()
        XCTAssertTrue(app.staticTexts["Waiting for Black to answer the double"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Stake: 1 point"].exists)
        XCTAssertFalse(app.buttons["Take"].exists); XCTAssertFalse(app.buttons["Decline"].exists); XCTAssertFalse(app.buttons["Resign game"].exists)
        app.terminate()
        game["stake"] = 64
        app = try open(game)
        XCTAssertTrue(app.staticTexts["Maximum stake reached"].waitForExistence(timeout: 10))
        board.reveal([app.buttons["Offer double"]]); XCTAssertFalse(app.buttons["Offer double"].isEnabled)
        try board.auditAccessibility(); attach("online-game-C9-cap")
        app.terminate()
        game["stake"] = 2; game["nextDoubler"] = "black"
        app = try open(game)
        XCTAssertTrue(app.staticTexts["Only Black can offer"].waitForExistence(timeout: 10))
        board.reveal([app.buttons["Offer double"]]); XCTAssertFalse(app.buttons["Offer double"].isEnabled)
        try board.auditAccessibility(); app.terminate()
        game["stake"] = 1; game["nextDoubler"] = NSNull(); game["seat"] = "black"
        game["names"] = ["white": "Ada", "black": "Grace"]
        app = try open(game)
        XCTAssertTrue(app.staticTexts["White to move · Check"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Offer double"].exists); XCTAssertFalse(app.buttons["Resign game"].exists)
        try BoardRobot().auditAccessibility()
    }

    @MainActor func testFinalReasonsAndAwardsOnBothSeats() throws {
        for (reason, winner, expected, award, seat) in [
            ("checkmate", "black", "Black wins · Checkmate", "Black earns 1 point.", "white"),
            ("resignation", "white", "White wins · Resignation", "White earns 1 point.", "black"),
            ("stalemate", "", "Draw · Stalemate", "Each player earns half a point.", "white"),
            ("insufficientMaterial", "", "Draw · Insufficient material", "Each player earns half a point.", "black")
        ] {
            var game = try snapshot("lookup-playing")
            game["seat"] = seat
            game["names"] = ["white": "Ada", "black": "Grace"]
            game["state"] = "betweenGames"
            game["legalMoves"] = [[String: String]]()
            let awards: [String: Int] = winner.isEmpty ? ["white": 1, "black": 1] : (winner == "white" ? ["white": 2, "black": 0] : ["white": 0, "black": 2])
            game["result"] = ["winner": winner.isEmpty ? NSNull() : winner as Any, "reason": reason, "awardHalfPoints": awards]
            try setBetweenGames(&game, award: awards)
            let app = try open(game)
            XCTAssertTrue(app.staticTexts[expected].waitForExistence(timeout: 10))
            XCTAssertTrue(app.staticTexts[award].exists)
            XCTAssertFalse(app.buttons["Resign game"].exists); XCTAssertTrue(app.buttons["Next game"].exists)
            try app.performAccessibilityAudit(); attach("online-game-C11-\(reason)")
            app.terminate()
        }
    }

    @MainActor func testDeclineShowsFinalAwardAndFrozenBoard() throws {
        var game = try snapshot("lookup-playing")
        game["seat"] = "black"
        game["names"] = ["white": "Ada", "black": "Grace"]
        game["state"] = "awaitingDouble"
        game["pendingDouble"] = ["offerer": "white", "responder": "black"]
        game["legalMoves"] = [[String: String]]()
        var after = game
        after["revision"] = 2; after["state"] = "betweenGames"; after["pendingDouble"] = NSNull()
        after["result"] = ["winner": "white", "reason": "doubleDeclined", "awardHalfPoints": ["white": 2, "black": 0]]
        try setBetweenGames(&after, award: ["white": 2, "black": 0])
        let app = try open(game, accepted: actionReply(after))
        XCTAssertTrue(app.staticTexts["Black, answer the double"].waitForExistence(timeout: 10))
        app.buttons["Decline"].tap()
        XCTAssertTrue(app.staticTexts["White wins · Double declined"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["White earns 1 point."].exists)
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertFalse(app.buttons["Take"].exists); XCTAssertFalse(app.buttons["Resign game"].exists); XCTAssertTrue(app.buttons["Next game"].exists)
        XCTAssertFalse(app.staticTexts["Either player can offer"].exists)
        try app.performAccessibilityAudit(); attach("online-game-C10-C11-decline")
    }

    private func fixtureReply(_ name: String) throws -> [String: Any] {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: name, withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        return try XCTUnwrap(fixture["response"] as? [String: Any])
    }

    private func snapshot(_ name: String) throws -> [String: Any] {
        try XCTUnwrap(try fixtureReply(name)["game"] as? [String: Any])
    }

    private func actionReply(_ game: [String: Any]) -> [String: Any] {
        ["seat": game["seat"] as? String ?? "white",
         "acceptedRevision": game["revision"] ?? 0,
         "game": game]
    }

    @MainActor private func open(_ game: [String: Any], accepted: [String: Any]? = nil) throws -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "evidence-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_REPLY": try json(["game": game])]
        if let accepted { app.launchEnvironment["CUTE_UITEST_ONLINE_MOVE_REPLY"] = try json(accepted) }
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online match"].tap()
        return app
    }

    private func json(_ object: [String: Any]) throws -> String {
        String(decoding: try JSONSerialization.data(withJSONObject: object), as: UTF8.self)
    }

    private func attach(_ name: String) {
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = name; screenshot.lifetime = .keepAlways; add(screenshot)
    }
}
