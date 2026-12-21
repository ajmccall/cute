import XCTest

/// Matchmaking joins driven through the real screens with the contract's snapshots.
final class OnlineJoinUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    @MainActor func testReturningWhileJoinIsInFlightShowsTheSettledBoard() throws {
        let matched = try snapshot("join-matched")
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "lifecycle-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_JOIN_STATUS": "200",
                                 "CUTE_UITEST_HOLD_JOIN": "1",
                                 "CUTE_UITEST_ONLINE_JOIN_REPLY": try json(joinReply(matched))]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Play"].tap()
        XCTAssertTrue(app.staticTexts["Checking join…"].waitForExistence(timeout: 5))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 20), app.debugDescription)
        XCTAssertFalse(app.textFields["Invite"].exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testForegroundRetriesUnconfirmedPendingJoin() throws {
        let matched = try snapshot("join-matched")
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "foreground-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_JOIN_STATUS": "503",
                                 "CUTE_UITEST_JOIN_RETRY_SUCCEEDS": "1",
                                 "CUTE_UITEST_ONLINE_JOIN_REPLY": try json(joinReply(matched))]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Play"].tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        XCUIDevice.shared.press(.home); app.activate()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 15), app.debugDescription)
        try app.performAccessibilityAudit()
    }

    @MainActor func testRemovedPendingMatchmakingCanBeReplaced() throws {
        let fresh = try playing(id: "game-2")
        let app = XCUIApplication()
        let account = UUID().uuidString
        let gameFile = "removed-join-\(UUID().uuidString).json"
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": gameFile,
                                 "CUTE_UITEST_ONLINE_ACCOUNT": account,
                                 "CUTE_UITEST_ONLINE_JOIN_STATUS": "503"]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Play"].tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        app.terminate()
        app.launchEnvironment["CUTE_UITEST_ONLINE_JOIN_STATUS"] = "410"
        app.launch(); app.staticTexts["Online play"].tap()
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: 10))
        app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["This match is no longer available."].waitForExistence(timeout: 10))
        XCTAssertTrue(app.descendants(matching: .any)["targetChoice"].waitForExistence(timeout: 10),
                      "Removal returns to Online play's fresh target choice")
        XCTAssertTrue(app.buttons["Play"].exists)
        try app.performAccessibilityAudit()
        app.terminate()
        app.launchEnvironment["CUTE_UITEST_ONLINE_JOIN_STATUS"] = "200"
        app.launchEnvironment["CUTE_UITEST_ONLINE_JOIN_REPLY"] = try json(joinReply(fresh))
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Play"].tap()
        XCTAssertTrue(app.staticTexts["Your move"].waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertFalse(app.textFields["Invite"].exists)
    }

    @MainActor func testJoiningDoesNotAlterSavedLocalMatch() throws {
        let join = try fixtureReply("join-matched")
        let gameFile = "separate-\(UUID().uuidString).json"
        let board = BoardRobot()
        let app = board.app
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": gameFile,
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_JOIN_STATUS": "200",
                                 "CUTE_UITEST_ONLINE_JOIN_REPLY": try json(join)]
        app.launch(); app.staticTexts["Pass-and-play"].tap(); app.buttons["square-e2"].tap(); app.buttons["square-e4"].tap()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.staticTexts["Online play"].tap(); app.buttons["Play"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.textFields["Invite"].exists)
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.staticTexts["Pass-and-play"].tap()
        XCTAssertEqual(app.buttons["square-e4"].label, "e4, White pawn")
        app.terminate(); app.launch(); app.staticTexts["Pass-and-play"].tap()
        XCTAssertEqual(app.buttons["square-e4"].label, "e4, White pawn")
        board.reveal([app.buttons["More"], app.buttons["Resign"], app.buttons["Agree draw"], board.cube])
        try board.auditAccessibility()
    }

    @MainActor func testJoinedBoardRemainsVisibleWhenFirstRefreshFails() throws {
        let playing = try playing(id: "game-2")
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "join-offline-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_JOIN_STATUS": "200",
                                 "CUTE_UITEST_ONLINE_GET_FAIL": "1",
                                 "CUTE_UITEST_ONLINE_JOIN_REPLY": try json(joinReply(playing))]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Play"].tap()
        XCTAssertTrue(app.staticTexts["Last confirmed position"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertFalse(app.descendants(matching: .any)["cube"].isEnabled)
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: 10))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(Home(app).lockup.waitForExistence(timeout: 10))
        app.staticTexts["Pass-and-play"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.staticTexts["Online play"].tap(); app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["Last confirmed position"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Couldn’t confirm the latest game state."].waitForExistence(timeout: 10))
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        app.buttons["square-e2"].tap()
        XCTAssertNotEqual(app.buttons["square-e2"].value as? String, "Selected")
        XCTAssertFalse(app.descendants(matching: .any)["cube"].isEnabled)
        XCTAssertTrue(app.buttons["Retry"].exists)
        try app.performAccessibilityAudit()
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = "home-C5-C8-online-game-C8-C34-disconnected-return"
        screenshot.lifetime = .keepAlways; add(screenshot)
    }

    @MainActor func testWhiteWaitsThenSeesOpeningWhenBlackJoins() throws {
        let waiting = try fixtureReply("lookup-waiting")
        let playing = try fixtureReply("lookup-playing")
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "waiting-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_REPLY": try json(waiting),
                                 "CUTE_UITEST_ONLINE_POLL_REPLY": try json(playing)]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.navigationBars.staticTexts["matchTitle"].label, "Match to 15 points")
        XCTAssertTrue(app.staticTexts["waitingExplanation"].exists)
        XCTAssertFalse(app.staticTexts["waitingIdentity"].exists)
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = "online-game-C2-C32-waiting"; screenshot.lifetime = .keepAlways; add(screenshot)
        XCTAssertTrue(app.staticTexts["Your move"].waitForExistence(timeout: 8))
        XCTAssertEqual(app.descendants(matching: .any)["cube"].label, "Doubling cube at 1, free.")
        XCTAssertEqual(app.staticTexts["strip-black"].label, "Grace is Black, 0 points")
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        try BoardRobot().auditAccessibility()
    }

    @MainActor func testCannotSavePendingJoinDoesNotEnterGame() throws {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "join-save-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_JOIN_STATUS": "200",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_JOIN_SAVE_FAIL": "1"]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Play"].tap()
        XCTAssertTrue(app.staticTexts["Couldn’t confirm the latest game state."].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["Retry"].exists)
        XCTAssertFalse(app.staticTexts["Your move"].exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testUnconfirmedMatchmakingResumesAfterRelaunch() throws {
        let matched = try snapshot("join-matched")
        let app = XCUIApplication()
        let account = UUID().uuidString
        let gameFile = "join-\(UUID().uuidString).json"
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": gameFile,
                                 "CUTE_UITEST_ONLINE_ACCOUNT": account,
                                 "CUTE_UITEST_ONLINE_JOIN_STATUS": "503",
                                 "CUTE_UITEST_ONLINE_JOIN_REPLY": try json(joinReply(matched))]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Play"].tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.textFields["Invite"].exists)
        app.terminate(); app.launchEnvironment["CUTE_UITEST_ONLINE_JOIN_STATUS"] = "200"; app.launch()
        app.staticTexts["Online play"].tap()
        let resume = app.buttons["Resume online match"]
        XCTAssertTrue(resume.waitForExistence(timeout: 10)); resume.tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.textFields["Invite"].exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testRejectedMatchmakingDoesNotGrantSeat() throws {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "rejected-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_JOIN_STATUS": "403",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Play"].tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Couldn’t confirm the latest game state."].exists)
        XCTAssertFalse(app.staticTexts["Your move"].exists)
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Play"].exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testMatchmakingRequiresExplicitJoin() throws {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "explicit-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_JOIN_STATUS": "503"]
        app.launch(); app.staticTexts["Online play"].tap()
        let joinGame = app.buttons["Play"]
        XCTAssertTrue(joinGame.waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Resume online match"].exists)
        XCTAssertFalse(app.staticTexts["Checking join…"].exists)
        try app.performAccessibilityAudit()
        joinGame.tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.textFields["Invite"].exists)
    }

    private func fixtureReply(_ name: String) throws -> [String: Any] {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: name, withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        return try XCTUnwrap(fixture["response"] as? [String: Any])
    }

    private func snapshot(_ name: String) throws -> [String: Any] {
        try XCTUnwrap(try fixtureReply(name)["game"] as? [String: Any])
    }

    private func playing(id: String, seat: String = "white") throws -> [String: Any] {
        var game = try snapshot("lookup-playing")
        game["id"] = id
        game["seat"] = seat
        game["names"] = seat == "black" ? ["white": "Grace", "black": "Ada"] : ["white": "Ada", "black": "Grace"]
        return game
    }

    private func joinReply(_ game: [String: Any]) -> [String: Any] {
        ["seat": game["seat"] as? String ?? "white", "game": game]
    }

    private func json(_ object: [String: Any]) throws -> String {
        String(decoding: try JSONSerialization.data(withJSONObject: object), as: UTF8.self)
    }
}
