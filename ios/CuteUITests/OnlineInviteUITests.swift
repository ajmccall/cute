import XCTest

final class OnlineInviteUITests: XCTestCase {
    @MainActor func testReturningWhileJoinIsInFlightShowsTheSettledBoard() throws {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let reply = try XCTUnwrap(fixture["response"] as? [String: Any])
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "lifecycle-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString, "CUTE_UITEST_ONLINE_JOIN_STATUS": "200", "CUTE_UITEST_HOLD_JOIN": "1", "CUTE_UITEST_ONLINE_JOIN_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: reply), as: UTF8.self)]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Join game"].tap()
        XCTAssertTrue(app.staticTexts["Checking join…"].waitForExistence(timeout: 5))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 20))
        try app.performAccessibilityAudit()
    }

    @MainActor func testForegroundRetriesUnconfirmedPendingJoin() throws {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let reply = try XCTUnwrap(fixture["response"] as? [String: Any])
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "foreground-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString, "CUTE_UITEST_ONLINE_JOIN_STATUS": "503", "CUTE_UITEST_JOIN_RETRY_SUCCEEDS": "1", "CUTE_UITEST_ONLINE_JOIN_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: reply), as: UTF8.self)]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Join game"].tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        XCUIDevice.shared.press(.home); app.activate()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 15))
        try app.performAccessibilityAudit()
    }

    @MainActor func testRemovedPendingMatchmakingCanBeReplaced() throws {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "removed-join-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_JOIN_STATUS": "503", "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString, "CUTE_UITEST_ONLINE_INVITE": "private-invite"]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Join game"].tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        app.terminate(); app.launchEnvironment["CUTE_UITEST_ONLINE_JOIN_STATUS"] = "410"; app.launch()
        app.staticTexts["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["This game is no longer available."].waitForExistence(timeout: 10))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["Join game"].waitForExistence(timeout: 10))
        try app.performAccessibilityAudit()
        app.terminate()
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let reply = try XCTUnwrap(fixture["response"] as? [String: Any])
        app.launchEnvironment["CUTE_UITEST_ONLINE_JOIN_STATUS"] = "200"
        app.launchEnvironment["CUTE_UITEST_ONLINE_JOIN_REPLY"] = String(decoding: try JSONSerialization.data(withJSONObject: reply), as: UTF8.self)
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Join game"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
    }

    @MainActor func testRealServiceRejectsReplacedInviteAndAcceptsReplacement() throws {
        guard let url = Bundle(for: Self.self).url(forResource: "real-replacement", withExtension: "json") else {
            throw XCTSkip("Requires the private real-service fixture and trusted test CA")
        }
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: String])
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "replacement-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString, "CUTE_UITEST_ONLINE_ENDPOINT": try XCTUnwrap(fixture["endpoint"]), "CUTE_UITEST_ONLINE_INVITE": try XCTUnwrap(fixture["oldInvite"])]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Join game"].tap(); app.buttons["Join"].tap()
        XCTAssertTrue(app.staticTexts["This invite can’t be used. Ask for a new one."].waitForExistence(timeout: 10))
        app.terminate(); app.launchEnvironment["CUTE_UITEST_ONLINE_INVITE"] = try XCTUnwrap(fixture["newInvite"]); app.launch()
        app.staticTexts["Online play"].tap(); app.buttons["Join game"].tap(); app.buttons["Join"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts["Stake: 1 point"].exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testRealServiceJoinSurvivesSaveFailureAndLostReply() throws {
        guard let url = Bundle(for: Self.self).url(forResource: "real-invite", withExtension: "json") else {
            throw XCTSkip("Requires the private real-service fixture and trusted test CA")
        }
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: String])
        let endpoint = try XCTUnwrap(fixture["endpoint"]), invite = try XCTUnwrap(fixture["invite"])
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "real-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString, "CUTE_UITEST_ONLINE_ENDPOINT": endpoint, "CUTE_UITEST_ONLINE_INVITE": invite, "CUTE_UITEST_ONLINE_JOIN_SAVE_FAIL": "1"]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Join game"].tap()
        XCTAssertTrue(app.buttons["Join"].waitForExistence(timeout: 10)); app.buttons["Join"].tap()
        XCTAssertTrue(app.staticTexts["Couldn’t open your saved seat."].waitForExistence(timeout: 10))
        app.terminate(); app.launchEnvironment.removeValue(forKey: "CUTE_UITEST_ONLINE_JOIN_SAVE_FAIL"); app.launch()
        app.staticTexts["Online play"].tap(); app.buttons["Join game"].tap(); app.buttons["Join"].tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 15))
        app.terminate(); app.launchEnvironment.removeValue(forKey: "CUTE_UITEST_ONLINE_INVITE"); app.launch()
        XCTAssertTrue(app.staticTexts["Cute"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Resume online game"].exists)
        app.staticTexts["Online play"].tap()
        XCTAssertTrue(app.buttons["Resume online game"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["White to move"].waitForExistence(timeout: 3),
                       "Even an accepted, reachable claim waits on the entry for explicit Resume")
        app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 15))
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        app.terminate(); app.launch()
        XCTAssertTrue(app.staticTexts["Cute"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Two players on separate phones using the same Wi-Fi."].exists)
        XCTAssertFalse(app.buttons["Resume online game"].exists)
        app.staticTexts["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 15))
        try app.performAccessibilityAudit()
    }

    @MainActor func testJoiningDoesNotAlterSavedLocalMatch() throws {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        var response = try XCTUnwrap(fixture["response"] as? [String: Any]); response["seat"] = "black"
        let board = BoardRobot()
        let app = board.app
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "separate-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_JOIN_STATUS": "200", "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString, "CUTE_UITEST_ONLINE_JOIN_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: response), as: UTF8.self)]
        app.launch(); app.staticTexts["Pass-and-play"].tap(); app.buttons["square-e2"].tap(); app.buttons["square-e4"].tap()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.staticTexts["Online play"].tap(); app.buttons["Join game"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["Resume online game"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.textFields["Invite"].exists)
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.staticTexts["Pass-and-play"].tap()
        XCTAssertEqual(app.buttons["square-e4"].label, "e4, White pawn")
        app.terminate(); app.launch(); app.staticTexts["Pass-and-play"].tap()
        XCTAssertEqual(app.buttons["square-e4"].label, "e4, White pawn")
        board.reveal([app.buttons["New match"], app.buttons["Resign"], app.buttons["Agree draw"], app.buttons["Offer double"]])
        try app.performAccessibilityAudit()
    }

    @MainActor func testJoinedBoardRemainsVisibleWhenFirstRefreshFails() throws {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        var response = try XCTUnwrap(fixture["response"] as? [String: Any]); response["seat"] = "black"
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "join-offline-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_JOIN_STATUS": "200", "CUTE_UITEST_ONLINE_GET_FAIL": "1", "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString, "CUTE_UITEST_ONLINE_JOIN_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: response), as: UTF8.self)]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Join game"].tap()
        XCTAssertTrue(app.staticTexts["Last confirmed position"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertFalse(app.buttons["Offer double"].exists)
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["Resume online game"].waitForExistence(timeout: 10))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.staticTexts["Cute"].waitForExistence(timeout: 10))
        app.staticTexts["Pass-and-play"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.staticTexts["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["Last confirmed position"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Couldn’t confirm the latest game state."].waitForExistence(timeout: 10))
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        app.buttons["square-e2"].tap()
        XCTAssertNotEqual(app.buttons["square-e2"].value as? String, "Selected")
        XCTAssertFalse(app.buttons["Offer double"].exists)
        try app.performAccessibilityAudit()
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = "home-C5-C8-online-game-C8-disconnected-return"
        screenshot.lifetime = .keepAlways; add(screenshot)
    }

    @MainActor func testWhiteWaitsThenSeesOpeningWhenBlackJoins() throws {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let playing = try XCTUnwrap(fixture["response"] as? [String: Any])
        var waiting = playing
        var game = try XCTUnwrap(waiting["game"] as? [String: Any])
        game["state"] = "waiting"; game["fen"] = NSNull(); game["inCheck"] = NSNull(); game["legalMoves"] = []
        waiting["game"] = game
        var next = playing
        var started = try XCTUnwrap(next["game"] as? [String: Any]); started["revision"] = 1; next["game"] = started
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "waiting-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: waiting), as: UTF8.self), "CUTE_UITEST_ONLINE_POLL_REPLY": String(decoding: try JSONSerialization.data(withJSONObject: next), as: UTF8.self)]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["Waiting for Black"].waitForExistence(timeout: 10))
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = "online-game-C2-waiting"; screenshot.lifetime = .keepAlways; add(screenshot)
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 8))
        XCTAssertTrue(app.staticTexts["Stake: 1 point"].exists)
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        try app.performAccessibilityAudit()
    }

    @MainActor func testOperatorCanConfigureEndpointWithoutSeat() throws {
        let board = BoardRobot(); board.launch(); let app = board.app
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.staticTexts["Online play"].tap(); app.buttons["Connection checkpoint"].tap()
        let endpoint = app.textFields["HTTPS endpoint"]
        XCTAssertTrue(endpoint.waitForExistence(timeout: 10))
        endpoint.tap(); endpoint.typeText("https://example.test:8443")
        app.buttons["Save endpoint"].tap()
        XCTAssertTrue(app.staticTexts["Endpoint saved."].waitForExistence(timeout: 5))
        app.buttons["Cancel"].tap(); app.buttons["Connection checkpoint"].tap()
        XCTAssertEqual(endpoint.value as? String, "https://example.test:8443")
        app.buttons["Cancel"].tap()
        try app.performAccessibilityAudit()
    }

    @MainActor func testCannotSavePendingJoinDoesNotEnterGame() throws {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "join-save-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_JOIN_STATUS": "200", "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString, "CUTE_UITEST_ONLINE_JOIN_SAVE_FAIL": "1"]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Join game"].tap()
        XCTAssertTrue(app.staticTexts["Couldn’t open your saved seat."].waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["White to move"].exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testUnconfirmedMatchmakingResumesAfterRelaunch() throws {
        let fixtureURL = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: fixtureURL)) as? [String: Any])
        var response = try XCTUnwrap(fixture["response"] as? [String: Any])
        response["seat"] = "black"
        let data = try JSONSerialization.data(withJSONObject: response)
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "join-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_JOIN_STATUS": "503", "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString, "CUTE_UITEST_ONLINE_JOIN_REPLY": String(decoding: data, as: UTF8.self)]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Join game"].tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.textFields["Invite"].exists)
        app.terminate(); app.launchEnvironment["CUTE_UITEST_ONLINE_JOIN_STATUS"] = "200"; app.launch()
        app.staticTexts["Online play"].tap()
        let resume = app.buttons["Resume online game"]
        XCTAssertTrue(resume.waitForExistence(timeout: 10)); resume.tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.textFields["Invite"].exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testRejectedMatchmakingDoesNotGrantSeat() throws {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "rejected-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_JOIN_STATUS": "403", "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Join game"].tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Couldn’t confirm the latest game state."].exists)
        XCTAssertFalse(app.staticTexts["White to move"].exists)
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["Resume online game"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Join game"].exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testMatchmakingRequiresExplicitJoin() throws {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "explicit-\(UUID().uuidString).json", "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString, "CUTE_UITEST_ONLINE_JOIN_STATUS": "503"]
        app.launch(); app.staticTexts["Online play"].tap()
        let joinGame = app.buttons["Join game"]
        XCTAssertTrue(joinGame.waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Resume online game"].exists)
        XCTAssertFalse(app.staticTexts["Checking join…"].exists)
        try app.performAccessibilityAudit()
        joinGame.tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.textFields["Invite"].exists)
    }
}
