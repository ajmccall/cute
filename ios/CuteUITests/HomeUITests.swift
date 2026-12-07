import XCTest

final class HomeUITests: XCTestCase {
    @MainActor
    func testFreshLaunchShowsModeChoices() throws {
        let app = XCUIApplication()
        app.launchEnvironment["CUTE_UITEST_GAME_FILE"] = "uitest-\(UUID().uuidString).json"
        app.launch()
        XCTAssertTrue(app.staticTexts["Cute"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Chess Up To Eleven"].exists)
        XCTAssertTrue(app.staticTexts["Two players on one phone. Play a match to 15 points."].exists)
        XCTAssertTrue(app.staticTexts["Two players on separate phones using the same Wi-Fi."].exists)
        XCTAssertTrue(app.staticTexts["Pass-and-play"].exists)
        XCTAssertTrue(app.staticTexts["Online play"].exists)
        try app.performAccessibilityAudit()
    }
}
