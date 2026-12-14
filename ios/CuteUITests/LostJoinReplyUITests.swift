import XCTest

final class LostJoinReplyUITests: XCTestCase {
    @MainActor func testReopeningRecoversTheCommittedJoin() throws {
        guard let endpoint = ProcessInfo.processInfo.environment["CUTE_LOST_JOIN_ENDPOINT"] else {
            throw XCTSkip("Run scripts/check-lost-join ios to supply an isolated HTTPS service")
        }
        let app = XCUIApplication()
        let scenario = UUID().uuidString
        app.launchEnvironment = [
            "CUTE_UITEST_GAME_FILE": "lost-join-\(scenario).json",
            "CUTE_UITEST_ONLINE_ACCOUNT": "lost-join-\(scenario)",
            "CUTE_UITEST_ONLINE_ENDPOINT": endpoint,
        ]
        app.launch()
        app.staticTexts["Online play"].tap()
        app.buttons["Join game"].tap()
        XCTAssertTrue(app.staticTexts["Couldn’t confirm the latest game state."].waitForExistence(timeout: 20))
        XCTAssertTrue(app.buttons["Retry"].exists)
        XCTAssertFalse(app.staticTexts["Waiting for an opponent"].exists)
        try app.performAccessibilityAudit()

        app.terminate()
        app.launch()
        app.staticTexts["Online play"].tap()
        let resume = app.buttons["Resume online game"]
        XCTAssertTrue(resume.waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Join game"].exists)
        resume.tap()
        XCTAssertTrue(app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 20))
        XCTAssertTrue(app.buttons["Cancel waiting"].waitForExistence(timeout: 20))
        try app.performAccessibilityAudit()
    }
}
