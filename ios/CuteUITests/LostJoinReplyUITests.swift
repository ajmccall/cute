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
        app.buttons["Sign in with Google"].tap()
        XCTAssertTrue(OutsideGame(app).headline("Choose your name").waitForExistence(timeout: 120))
        XCTAssertTrue(app.buttons["Save name"].waitForExistence(timeout: 10))
        app.buttons["Save name"].tap()
        XCTAssertTrue(app.buttons["Join match"].waitForExistence(timeout: 20))
        app.buttons["Join match"].tap()
        XCTAssertTrue(app.staticTexts["Couldn’t confirm the latest game state."].waitForExistence(timeout: 20))
        XCTAssertTrue(app.buttons["Retry"].exists)
        XCTAssertFalse(app.staticTexts["Waiting for an opponent"].exists)
        try app.performAccessibilityAudit()

        // Retrying sends the identical saved join, which the proxy forwards after dropping the first reply.
        app.buttons["Retry"].tap()
        XCTAssertTrue(app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 20))
        XCTAssertTrue(app.buttons["Cancel waiting"].waitForExistence(timeout: 20))
        try app.performAccessibilityAudit()

        app.terminate()
        app.launch()
        app.staticTexts["Online play"].tap()
        let resume = app.buttons["Resume online match"]
        XCTAssertTrue(resume.waitForExistence(timeout: 20))
        XCTAssertFalse(app.buttons["Join match"].exists)
        resume.tap()
        XCTAssertTrue(app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 20))
        XCTAssertTrue(app.buttons["Cancel waiting"].waitForExistence(timeout: 20))
        try app.performAccessibilityAudit()
    }
}
