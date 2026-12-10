import XCTest

final class OnlineBoardUITests: XCTestCase {
    @MainActor func testWaitingPlayerCanCancelAndSeeConfirmation() throws {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        var response = try XCTUnwrap(fixture["response"] as? [String: Any])
        var game = try XCTUnwrap(response["game"] as? [String: Any])
        game["state"] = "waiting"
        response["game"] = game
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "cancel-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: response), as: UTF8.self), "CUTE_UITEST_ONLINE_CANCEL": "cancelled", "CUTE_UITEST_ONLINE_ENDPOINT": "https://example.test"]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.buttons["Cancel waiting"].waitForExistence(timeout: 10))
        try app.performAccessibilityAudit()
        app.buttons["Cancel waiting"].tap()
        XCTAssertTrue(app.staticTexts["Your waiting game was cancelled."].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["Join game"].exists)
        try app.performAccessibilityAudit()
        app.buttons["Join game"].tap()
        XCTAssertTrue(app.buttons["Cancel waiting"].waitForExistence(timeout: 10), app.debugDescription)
    }

    @MainActor func testRemovedGameAllowsJoiningFreshGame() throws {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let response = try XCTUnwrap(fixture["response"])
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "removed-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: response), as: UTF8.self), "CUTE_UITEST_ONLINE_GAME_REMOVED": "1", "CUTE_UITEST_ONLINE_ACCOUNT": "removed-\(UUID().uuidString)", "CUTE_UITEST_ONLINE_ENDPOINT": "https://example.test"]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["This game is no longer available."].waitForExistence(timeout: 10))
        try app.performAccessibilityAudit()
        app.buttons["Join game"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertFalse(app.textFields["Invite"].exists)
    }

    @MainActor func testExpiredWaitingGameExplainsExpiryAndAllowsJoiningAgain() throws {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let response = try XCTUnwrap(fixture["response"])
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "expired-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: response), as: UTF8.self), "CUTE_UITEST_ONLINE_GAME_REMOVED": "expired", "CUTE_UITEST_ONLINE_ENDPOINT": "https://example.test"]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["Your waiting game expired."].waitForExistence(timeout: 10))
        try app.performAccessibilityAudit()
        app.buttons["Join game"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertFalse(app.textFields["Invite"].exists)
    }

    @MainActor func testFinishedDrawShowsAwardAndNoActions() throws {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        var response = try XCTUnwrap(fixture["response"] as? [String: Any])
        var game = try XCTUnwrap(response["game"] as? [String: Any])
        game["state"] = "finished"
        game["fen"] = "4k3/8/8/8/8/8/8/4K3 w - - 0 1"
        game["result"] = ["winner": NSNull(), "reason": "insufficientMaterial", "awardHalfPoints": ["white": 1, "black": 1]]
        game["legalMoves"] = []
        response["game"] = game
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "finished-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: response), as: UTF8.self)]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["Draw · Insufficient material"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Each player earns half a point."].exists)
        XCTAssertEqual(app.staticTexts["captures-white"].label, "Captured by White: none")
        XCTAssertEqual(app.staticTexts["captures-black"].label, "Captured by Black: none")
        XCTAssertFalse(app.buttons["Resign"].exists)
        XCTAssertFalse(app.buttons["Next game"].exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testOpeningOffersDoubleAndResignCanBeCancelled() throws {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let response = try XCTUnwrap(fixture["response"])
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "actions-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: response), as: UTF8.self)]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Either player can offer"].exists)
        app.swipeUp()
        XCTAssertTrue(app.buttons["Offer double"].exists)
        app.buttons["Resign"].tap()
        XCTAssertTrue(app.alerts["Resign as White?"].waitForExistence(timeout: 5))
        app.alerts.buttons["Cancel"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testConfirmedCapturesAndMaterialStayAtSeatEdges() throws {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        var response = try XCTUnwrap(fixture["response"] as? [String: Any])
        var game = try XCTUnwrap(response["game"] as? [String: Any])
        game["fen"] = "4k3/8/8/8/8/8/8/3QK3 w - - 0 1"
        game["captures"] = ["white": ["pawn", "pawn", "queen"], "black": []]
        game["legalMoves"] = []
        response["game"] = game
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "captures-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: response), as: UTF8.self)]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["captures-white"].label, "Captured by White: 2 pawns, 1 queen")
        XCTAssertEqual(app.staticTexts["advantage"].label, "White ahead by 9 in material")
        XCTAssertEqual(app.staticTexts["captures-black"].label, "Captured by Black: none")
        app.swipeUp()
        try app.performAccessibilityAudit()
    }

    @MainActor func testResponderSeesConsequencesAndCanTake() throws {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        var response = try XCTUnwrap(fixture["response"] as? [String: Any])
        response["seat"] = "black"
        var game = try XCTUnwrap(response["game"] as? [String: Any])
        game["state"] = "awaitingDouble"
        game["pendingDouble"] = ["offerer": "white", "responder": "black"]
        game["legalMoves"] = []
        response["game"] = game
        var acceptedGame = game
        acceptedGame["state"] = "playing"
        acceptedGame["revision"] = 1
        acceptedGame["stake"] = 2
        acceptedGame["nextDoubler"] = "black"
        acceptedGame["pendingDouble"] = NSNull()
        let accepted: [String: Any] = ["seat": "black", "acceptedRevision": 1, "game": acceptedGame]
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "response-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: response), as: UTF8.self), "CUTE_UITEST_ONLINE_MOVE_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: accepted), as: UTF8.self)]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["Black, answer the double"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Take: play for 2 points."].exists)
        XCTAssertTrue(app.staticTexts["Decline: White wins 1 point."].exists)
        XCTAssertTrue(app.buttons["Take"].exists)
        XCTAssertTrue(app.buttons["Decline"].exists)
        XCTAssertFalse(app.buttons["Resign"].exists)
        try app.performAccessibilityAudit()
        app.buttons["Take"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Stake: 2 points"].exists)
        XCTAssertTrue(app.staticTexts["Only Black can offer"].exists)
        XCTAssertFalse(app.buttons["Take"].exists)
    }

    @MainActor func testCheckStatusComesFromTheConfirmedSnapshot() throws {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        var response = try XCTUnwrap(fixture["response"] as? [String: Any])
        var game = try XCTUnwrap(response["game"] as? [String: Any])
        game["fen"] = "4k3/8/8/8/8/8/4r3/4K3 w - - 0 1"
        game["inCheck"] = true
        game["legalMoves"] = []
        response["game"] = game
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "check-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: response), as: UTF8.self)]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["White to move · Check"].waitForExistence(timeout: 10))
        try app.performAccessibilityAudit()
    }

    @MainActor func testPromotionCancelThenUnderpromotion() throws {
        let initialURL = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let initialFixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: initialURL)) as? [String: Any])
        var initial = try XCTUnwrap(initialFixture["response"] as? [String: Any])
        var game = try XCTUnwrap(initial["game"] as? [String: Any])
        game["fen"] = "4k3/P7/8/8/8/8/8/4K3 w - - 0 1"
        game["legalMoves"] = ["queen", "rook", "bishop", "knight"].map { ["from": "a7", "to": "a8", "promotion": $0] }
        initial["game"] = game
        let moveURL = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "move-accepted", withExtension: "json"))
        let moveFixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: moveURL)) as? [String: Any])
        var accepted = try XCTUnwrap(moveFixture["response"] as? [String: Any])
        var after = try XCTUnwrap(accepted["game"] as? [String: Any])
        after["fen"] = "N3k3/8/8/8/8/8/8/4K3 b - - 0 1"
        after["legalMoves"] = []
        accepted["game"] = after
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "promotion-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: initial), as: UTF8.self), "CUTE_UITEST_ONLINE_MOVE_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: accepted), as: UTF8.self)]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        app.buttons["square-a7"].tap(); app.buttons["square-a8"].tap()
        XCTAssertTrue(app.buttons["Knight"].waitForExistence(timeout: 5))
        app.buttons["Cancel"].tap()
        XCTAssertEqual(app.buttons["square-a7"].label, "a7, White pawn")
        app.buttons["square-a7"].tap(); app.buttons["square-a8"].tap()
        app.buttons["Knight"].tap()
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.buttons["square-a8"].label, "a8, White knight")
        try app.performAccessibilityAudit()
    }

    @MainActor func testPendingDoubleIsNotShownAsAnOrdinaryMove() throws {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        var response = try XCTUnwrap(fixture["response"] as? [String: Any])
        var game = try XCTUnwrap(response["game"] as? [String: Any])
        game["state"] = "awaitingDouble"
        game["pendingDouble"] = ["offerer": "white", "responder": "black"]
        game["legalMoves"] = []
        response["game"] = game
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "double-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: response), as: UTF8.self)]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["Waiting for Black to answer the double"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["captures-white"].label, "Captured by White: none")
        XCTAssertEqual(app.staticTexts["captures-black"].label, "Captured by Black: none")
        app.buttons["square-e2"].tap()
        XCTAssertNotEqual(app.buttons["square-e2"].value as? String, "Selected")
        try app.performAccessibilityAudit()
    }

    @MainActor func testVisibleBoardRefreshesFromTheService() throws {
        func response(_ name: String) throws -> String {
            let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: name, withExtension: "json"))
            let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
            return String(decoding: try JSONSerialization.data(withJSONObject: XCTUnwrap(fixture["response"])), as: UTF8.self)
        }
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "poll-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_REPLY": try response("preassigned-seat"), "CUTE_UITEST_ONLINE_POLL_REPLY": try response("move-accepted")]
        app.launch()
        app.staticTexts["Online play"].tap()
        app.buttons["Resume online game"].tap()
        // The first GET serves the opening; subsequent GETs serve e2-e4. Automation may
        // attach after a poll, so observing the transient White turn is not a requirement.
        // Entry alone cannot satisfy the latest-state assertions: with routine refresh
        // disabled they fail on the opening board (verified by the negative-control run).
        XCTAssertTrue(app.staticTexts["online-status"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 8))
        XCTAssertEqual(app.buttons["square-e4"].label, "e4, White pawn")
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, Empty")
        try app.performAccessibilityAudit()
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = "online-game-C7"
        screenshot.lifetime = .keepAlways
        add(screenshot)
    }

    @MainActor func testConfirmedOpeningShowsServerLegalMoves() throws {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let response = try XCTUnwrap(fixture["response"])
        let data = try JSONSerialization.data(withJSONObject: response)
        let moveURL = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "move-accepted", withExtension: "json"))
        let moveFixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: moveURL)) as? [String: Any])
        let moveData = try JSONSerialization.data(withJSONObject: XCTUnwrap(moveFixture["response"]))
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "online-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_REPLY": String(decoding: data, as: UTF8.self), "CUTE_UITEST_ONLINE_MOVE_REPLY": String(decoding: moveData, as: UTF8.self)]
        app.launch()
        let entry = app.staticTexts["Online play"]
        XCTAssertTrue(entry.waitForExistence(timeout: 10))
        entry.tap()
        app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        app.buttons["square-e2"].tap()
        XCTAssertEqual(app.buttons["square-e2"].value as? String, "Selected")
        XCTAssertEqual(app.buttons["square-e4"].value as? String, "Legal destination")
        try app.performAccessibilityAudit()
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = "online-game-C5"
        screenshot.lifetime = .keepAlways
        add(screenshot)
        app.buttons["square-e4"].tap()
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 10))
        XCTAssertGreaterThan(app.buttons["square-a1"].frame.midY, app.buttons["square-a8"].frame.midY)
        app.buttons["square-e7"].tap()
        XCTAssertNotEqual(app.buttons["square-e7"].value as? String, "Selected")
    }
}
