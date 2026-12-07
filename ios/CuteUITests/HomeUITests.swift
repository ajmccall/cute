import XCTest

final class HomeUITests: XCTestCase {
    @MainActor
    func testLocalMoveSurvivesBackAndRelaunch() throws {
        let app = XCUIApplication()
        app.launchEnvironment["CUTE_UITEST_GAME_FILE"] = "uitest-\(UUID().uuidString).json"
        app.launch()
        app.staticTexts["Pass-and-play"].tap()
        app.buttons["square-e2"].tap()
        app.buttons["square-e4"].tap()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.staticTexts["Online play"].waitForExistence(timeout: 10))
        app.staticTexts["Pass-and-play"].tap()
        XCTAssertEqual(app.buttons["square-e4"].label, "e4, White pawn")
        app.terminate()
        app.launch()
        XCTAssertTrue(app.staticTexts["Pass-and-play"].waitForExistence(timeout: 10))
        app.staticTexts["Pass-and-play"].tap()
        XCTAssertEqual(app.buttons["square-e4"].label, "e4, White pawn")
        try app.performAccessibilityAudit()
    }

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
