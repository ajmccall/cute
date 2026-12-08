import XCTest

final class OnlineCheckpointUITests: XCTestCase {
    @MainActor func testEnteringSeatDoesNotOfferToSaveItInPasswords() throws {
        let board = BoardRobot(); board.launch(); let app = board.app
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.staticTexts["Online play"].tap(); app.buttons["Connection checkpoint"].tap()
        let endpoint = app.textFields["HTTPS endpoint"]
        XCTAssertTrue(endpoint.waitForExistence(timeout: 10))
        endpoint.tap(); endpoint.typeText("https://example.test:8443")
        let id = app.textFields["Game ID"]; id.tap(); id.typeText("test-game-id")
        let secret = app.secureTextFields["Seat credential"]; secret.tap(); secret.typeText("temporary-seat-secret")
        app.buttons["Cancel"].tap()
        XCTAssertFalse(app.buttons["Not Now"].waitForExistence(timeout: 5), "Seat credentials must not be offered to the Passwords app")
        XCTAssertTrue(app.buttons["Connection checkpoint"].waitForExistence(timeout: 5))
        try app.performAccessibilityAudit()
    }

    @MainActor func testCheckpointCredentialsAreNotSavedWhenLeaving() throws {
        let board = BoardRobot()
        board.launch()
        let app = board.app
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.staticTexts["Online play"].tap()
        let entry = app.buttons["Connection checkpoint"]
        XCTAssertTrue(entry.waitForExistence(timeout: 10))
        entry.tap()
        let secret = app.secureTextFields["Seat credential"]
        XCTAssertTrue(secret.waitForExistence(timeout: 10))
        app.swipeUp()
        app.buttons["Check authenticated connection"].tap()
        XCTAssertTrue(app.staticTexts["Connection could not be confirmed."].waitForExistence(timeout: 5))
        try app.performAccessibilityAudit()
        secret.tap()
        secret.typeText("temporary-secret")
        app.buttons["Cancel"].tap()
        entry.tap()
        XCTAssertTrue(secret.waitForExistence(timeout: 10))
        XCTAssertEqual(secret.value as? String ?? "", "")
        app.swipeUp()
        app.swipeUp()
        try app.performAccessibilityAudit()
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = "connection-checkpoint"
        screenshot.lifetime = .keepAlways
        add(screenshot)
        app.buttons["Cancel"].tap()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.staticTexts["Pass-and-play"].tap()
        board.expectStatus("White to move")
    }
}
