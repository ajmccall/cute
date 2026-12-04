import XCTest

final class OnlineEvidenceUITests: XCTestCase {
    @MainActor func testRealServiceDisconnectKeepsLastConfirmedBoardUntilRetry() throws {
        guard let url = Bundle(for: Self.self).url(forResource: "real-ui-disconnect", withExtension: "json") else {
            throw XCTSkip("Requires a private real-service disconnect fixture and trusted CA")
        }
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: String])
        let endpoint = try XCTUnwrap(fixture["endpoint"]), id = try XCTUnwrap(fixture["id"]), credential = try XCTUnwrap(fixture["white"])
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "disconnect-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString]
        app.launch(); app.swipeUp(); app.buttons["Online play"].tap(); app.buttons["Connection checkpoint"].tap()
        let endpointField = app.textFields["HTTPS endpoint"]
        XCTAssertTrue(endpointField.waitForExistence(timeout: 10)); endpointField.tap(); endpointField.typeText(endpoint)
        let idField = app.textFields["Game ID"]; idField.tap(); idField.typeText(id)
        let secret = app.secureTextFields["Seat credential"]; secret.tap(); secret.typeText(credential)
        app.swipeUp(); app.buttons["Check authenticated connection"].tap()
        XCTAssertTrue(app.staticTexts["Authenticated: White, revision 0"].waitForExistence(timeout: 15))
        app.buttons["Save preassigned seat"].tap()
        XCTAssertTrue(app.staticTexts["Preassigned seat saved."].waitForExistence(timeout: 5))
        app.buttons["Cancel"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        attach("online-game-C8-current") // The external service supervisor stops on this marker.
        XCTAssertTrue(app.staticTexts["Couldn’t confirm the latest game state."].waitForExistence(timeout: 30))
        XCTAssertTrue(app.staticTexts["Last confirmed position"].exists)
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        app.buttons["square-e2"].tap()
        XCTAssertNotEqual(app.buttons["square-e2"].value as? String, "Selected")
        try app.performAccessibilityAudit(); attach("online-game-C8-disconnected")
        XCTAssertTrue(app.buttons["Retry"].exists)
        app.buttons["Retry"].tap() // The supervisor restarts the same service and database on this marker.
        XCTAssertTrue(app.staticTexts["Last confirmed position"].waitForNonExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts["White to move"].exists)
        XCTAssertTrue(app.buttons["Offer double"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.buttons["Offer double"].isEnabled)
        try app.performAccessibilityAudit()
    }

    @MainActor func testRealServiceResetThenJoinFreshInviteInProductionUI() throws {
        guard let url = Bundle(for: Self.self).url(forResource: "real-ui-reset", withExtension: "json") else {
            throw XCTSkip("Requires a private real-service reset fixture and trusted CA")
        }
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: String])
        let endpoint = try XCTUnwrap(fixture["endpoint"]), id = try XCTUnwrap(fixture["oldId"])
        let credential = try XCTUnwrap(fixture["oldBlack"]), invite = try XCTUnwrap(fixture["invite"])
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "real-reset-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString, "CUTE_UITEST_ONLINE_ENDPOINT": endpoint, "CUTE_UITEST_ONLINE_INVITE": invite]
        app.launch(); app.swipeUp(); app.buttons["Online play"].tap(); app.buttons["Connection checkpoint"].tap()
        let endpointField = app.textFields["HTTPS endpoint"]
        XCTAssertTrue(endpointField.waitForExistence(timeout: 10)); endpointField.tap(); endpointField.typeText(endpoint)
        let idField = app.textFields["Game ID"]; idField.tap(); idField.typeText(id)
        let secret = app.secureTextFields["Seat credential"]; secret.tap(); secret.typeText(credential)
        app.swipeUp(); app.buttons["Check authenticated connection"].tap()
        XCTAssertTrue(app.staticTexts["Authenticated: Black, revision 0"].waitForExistence(timeout: 15))
        app.buttons["Save preassigned seat"].tap()
        XCTAssertTrue(app.staticTexts["Preassigned seat saved."].waitForExistence(timeout: 5))
        app.buttons["Cancel"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["This game is no longer available."].waitForExistence(timeout: 35))
        try app.performAccessibilityAudit(); attach("online-game-C12-removed")
        app.buttons["Join game"].tap(); XCTAssertTrue(app.buttons["Join"].waitForExistence(timeout: 5)); app.buttons["Join"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 15))
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertGreaterThan(app.buttons["square-a8"].frame.midY, app.buttons["square-a1"].frame.midY)
        try app.performAccessibilityAudit(); attach("online-game-C12-fresh-join")
        app.terminate(); app.launch(); app.swipeUp(); app.buttons["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 15))
        try app.performAccessibilityAudit()
    }

    private func initialReply() throws -> [String: Any] {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        return try XCTUnwrap(fixture["response"] as? [String: Any])
    }

    @MainActor private func open(_ reply: [String: Any], accepted: [String: Any]? = nil) throws -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "evidence-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: reply), as: UTF8.self)]
        if let accepted { app.launchEnvironment["CUTE_UITEST_ONLINE_MOVE_REPLY"] = String(decoding: try JSONSerialization.data(withJSONObject: accepted), as: UTF8.self) }
        app.launch(); app.swipeUp(); app.buttons["Online play"].tap(); app.buttons["Resume online game"].tap()
        return app
    }

    private func attach(_ name: String) {
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = name; screenshot.lifetime = .keepAlways; add(screenshot)
    }

    @MainActor func testHeldActionLabelsCachedBoardUntilConfirmed() throws {
        let reply = try initialReply()
        var game = try XCTUnwrap(reply["game"] as? [String: Any])
        game["revision"] = 1; game["fen"] = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1"; game["legalMoves"] = []
        let accepted: [String: Any] = ["seat": "white", "acceptedRevision": 1, "game": game]
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "held-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: reply), as: UTF8.self), "CUTE_UITEST_ONLINE_MOVE_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: accepted), as: UTF8.self), "CUTE_UITEST_HOLD_ACTION": "1"]
        app.launch(); app.swipeUp(); app.buttons["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        app.buttons["square-e2"].tap(); app.buttons["square-e4"].tap()
        XCTAssertTrue(app.staticTexts["Checking your action…"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Last confirmed position"].exists)
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertFalse(app.buttons["Resign"].exists)
        try app.performAccessibilityAudit()
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 15))
        XCTAssertFalse(app.staticTexts["Last confirmed position"].exists)
        XCTAssertEqual(app.buttons["square-e4"].label, "e4, White pawn")
        try app.performAccessibilityAudit()
    }

    @MainActor func testEnPassantAndPromotedCaptureOnBothSeatOrientations() throws {
        var response = try initialReply()
        var before = try XCTUnwrap(response["game"] as? [String: Any])
        before["fen"] = "4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1"
        before["legalMoves"] = [["from": "e5", "to": "d6"]]
        response["game"] = before
        var after = before
        after["revision"] = 1; after["fen"] = "4k3/8/3P4/8/8/8/8/4K3 b - - 0 1"
        after["captures"] = ["white": ["pawn"], "black": []]; after["legalMoves"] = []
        let accepted: [String: Any] = ["seat": "white", "acceptedRevision": 1, "game": after]
        var app = try open(response, accepted: accepted)
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        app.buttons["square-e5"].tap(); app.buttons["square-d6"].tap()
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["captures-white"].label, "Captured by White: 1 pawn")
        XCTAssertEqual(app.staticTexts["advantage"].label, "White ahead by 1 in material")
        XCTAssertGreaterThan(app.buttons["square-a1"].frame.midY, app.buttons["square-a8"].frame.midY)
        app.swipeUp(); try app.performAccessibilityAudit(); attach("online-game-C6-en-passant-white")
        app.terminate()
        app = try open(["seat": "black", "game": after])
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["captures-white"].label, "Captured by White: 1 pawn")
        XCTAssertEqual(app.staticTexts["advantage"].label, "White ahead by 1 in material")
        XCTAssertGreaterThan(app.buttons["square-a8"].frame.midY, app.buttons["square-a1"].frame.midY)
        try app.performAccessibilityAudit(); app.terminate()

        response["seat"] = "black"
        before["fen"] = "Qr2k3/8/8/8/8/8/8/4K3 b - - 0 1"
        before["legalMoves"] = [["from": "b8", "to": "a8"]]
        before["captures"] = ["white": [], "black": []]
        response["game"] = before
        after = before; after["revision"] = 1; after["fen"] = "r3k3/8/8/8/8/8/8/4K3 w - - 0 1"
        after["captures"] = ["white": [], "black": ["queen"]]; after["legalMoves"] = []
        app = try open(response, accepted: ["seat": "black", "acceptedRevision": 1, "game": after])
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 10))
        app.buttons["square-b8"].tap(); app.buttons["square-a8"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["captures-black"].label, "Captured by Black: 1 queen")
        XCTAssertEqual(app.staticTexts["advantage"].label, "Black ahead by 5 in material")
        XCTAssertGreaterThan(app.buttons["square-a8"].frame.midY, app.buttons["square-a1"].frame.midY)
        app.swipeUp(); try app.performAccessibilityAudit(); attach("online-game-C6-promoted-capture-black")
        app.terminate()
        app = try open(["seat": "white", "game": after])
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["captures-black"].label, "Captured by Black: 1 queen")
        XCTAssertEqual(app.staticTexts["advantage"].label, "Black ahead by 5 in material")
        XCTAssertGreaterThan(app.buttons["square-a1"].frame.midY, app.buttons["square-a8"].frame.midY)
        try app.performAccessibilityAudit()
    }

    @MainActor func testPromotionWithoutCaptureChangesMaterial() throws {
        var reply = try initialReply(); var game = try XCTUnwrap(reply["game"] as? [String: Any])
        game["fen"] = "4k3/P7/8/8/8/8/8/4K3 w - - 0 1"
        game["legalMoves"] = [["from": "a7", "to": "a8", "promotion": "queen"]]
        reply["game"] = game
        var after = game; after["revision"] = 1; after["fen"] = "Q3k3/8/8/8/8/8/8/4K3 b - - 0 1"; after["legalMoves"] = []
        var app = try open(reply, accepted: ["seat": "white", "acceptedRevision": 1, "game": after])
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["advantage"].label, "White ahead by 1 in material")
        app.buttons["square-a7"].tap(); app.buttons["square-a8"].tap(); app.buttons["Queen"].tap()
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["advantage"].label, "White ahead by 9 in material")
        XCTAssertEqual(app.staticTexts["captures-white"].label, "Captured by White: none")
        XCTAssertEqual(app.staticTexts["captures-black"].label, "Captured by Black: none")
        app.swipeUp(); try app.performAccessibilityAudit(); attach("online-game-C6-promotion")
        app.terminate()
        app = try open(["seat": "black", "game": after])
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["advantage"].label, "White ahead by 9 in material")
        XCTAssertEqual(app.staticTexts["captures-white"].label, "Captured by White: none")
        XCTAssertGreaterThan(app.buttons["square-a8"].frame.midY, app.buttons["square-a1"].frame.midY)
        try app.performAccessibilityAudit()
    }

    @MainActor func testCubeEligibilityInCheckAtCapAndWrongSeat() throws {
        var reply = try initialReply(); var game = try XCTUnwrap(reply["game"] as? [String: Any])
        game["fen"] = "4k3/8/8/8/8/8/4r3/4K3 w - - 0 1"; game["inCheck"] = true; game["legalMoves"] = []
        reply["game"] = game
        var offered = game; offered["revision"] = 1; offered["state"] = "awaitingDouble"; offered["pendingDouble"] = ["offerer": "white", "responder": "black"]
        var app = try open(reply, accepted: ["seat": "white", "acceptedRevision": 1, "game": offered])
        XCTAssertTrue(app.staticTexts["White to move · Check"].waitForExistence(timeout: 10))
        app.swipeUp(); XCTAssertTrue(app.buttons["Offer double"].isEnabled)
        try app.performAccessibilityAudit(); attach("online-game-C9-check")
        app.buttons["Offer double"].tap()
        XCTAssertTrue(app.staticTexts["Waiting for Black to answer the double"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Stake: 1 point"].exists)
        XCTAssertFalse(app.buttons["Take"].exists); XCTAssertFalse(app.buttons["Decline"].exists); XCTAssertFalse(app.buttons["Resign"].exists)
        app.terminate()
        game["stake"] = 64; reply["game"] = game
        app = try open(reply)
        XCTAssertTrue(app.staticTexts["Maximum stake reached"].waitForExistence(timeout: 10))
        app.swipeUp(); XCTAssertFalse(app.buttons["Offer double"].isEnabled)
        try app.performAccessibilityAudit(); attach("online-game-C9-cap")
        app.terminate()
        game["stake"] = 2; game["nextDoubler"] = "black"; reply["game"] = game
        app = try open(reply)
        XCTAssertTrue(app.staticTexts["Only Black can offer"].waitForExistence(timeout: 10))
        app.swipeUp(); XCTAssertFalse(app.buttons["Offer double"].isEnabled)
        try app.performAccessibilityAudit(); app.terminate()
        game["stake"] = 1; game["nextDoubler"] = NSNull(); reply["game"] = game; reply["seat"] = "black"
        app = try open(reply)
        XCTAssertTrue(app.staticTexts["White to move · Check"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Offer double"].exists); XCTAssertFalse(app.buttons["Resign"].exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testFinalReasonsAndAwardsOnBothSeats() throws {
        for (reason, winner, expected, award, seat) in [
            ("checkmate", "black", "Black wins · Checkmate", "Black earns 1 point.", "white"),
            ("resignation", "white", "White wins · Resignation", "White earns 1 point.", "black"),
            ("stalemate", "", "Draw · Stalemate", "Each player earns half a point.", "white"),
            ("insufficientMaterial", "", "Draw · Insufficient material", "Each player earns half a point.", "black")
        ] {
            var reply = try initialReply(); reply["seat"] = seat
            var game = try XCTUnwrap(reply["game"] as? [String: Any])
            game["state"] = "finished"; game["legalMoves"] = []
            let awards: [String: Int] = winner.isEmpty ? ["white": 1, "black": 1] : (winner == "white" ? ["white": 2, "black": 0] : ["white": 0, "black": 2])
            game["result"] = ["winner": winner.isEmpty ? NSNull() : winner as Any, "reason": reason, "awardHalfPoints": awards]
            reply["game"] = game
            let app = try open(reply)
            XCTAssertTrue(app.staticTexts[expected].waitForExistence(timeout: 10))
            XCTAssertTrue(app.staticTexts[award].exists)
            XCTAssertFalse(app.buttons["Resign"].exists); XCTAssertFalse(app.buttons["Next game"].exists)
            try app.performAccessibilityAudit(); attach("online-game-C11-\(reason)")
            app.terminate()
        }
    }

    @MainActor func testDeclineShowsFinalAwardAndFrozenBoard() throws {
        var reply = try initialReply(); reply["seat"] = "black"
        var game = try XCTUnwrap(reply["game"] as? [String: Any])
        game["state"] = "awaitingDouble"; game["pendingDouble"] = ["offerer": "white", "responder": "black"]; game["legalMoves"] = []
        reply["game"] = game
        var after = game; after["revision"] = 1; after["state"] = "finished"; after["pendingDouble"] = NSNull()
        after["result"] = ["winner": "white", "reason": "doubleDeclined", "awardHalfPoints": ["white": 2, "black": 0]]
        let app = try open(reply, accepted: ["seat": "black", "acceptedRevision": 1, "game": after])
        XCTAssertTrue(app.staticTexts["Black, answer the double"].waitForExistence(timeout: 10))
        app.buttons["Decline"].tap()
        XCTAssertTrue(app.staticTexts["White wins · Double declined"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["White earns 1 point."].exists)
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertFalse(app.buttons["Take"].exists); XCTAssertFalse(app.buttons["Resign"].exists); XCTAssertFalse(app.buttons["Next game"].exists)
        XCTAssertFalse(app.staticTexts["Either player can offer"].exists)
        try app.performAccessibilityAudit(); attach("online-game-C10-C11-decline")
    }
}
