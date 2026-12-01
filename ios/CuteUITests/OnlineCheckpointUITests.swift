import XCTest

final class OnlineCheckpointUITests: XCTestCase {
    @MainActor func testCheckpointCredentialsAreNotSavedWhenLeaving() throws {
        let board = BoardRobot()
        board.launch()
        let app = board.app
        app.swipeUp()
        let entry = app.buttons["Connection checkpoint"]
        XCTAssertTrue(entry.waitForExistence(timeout: 10))
        entry.tap()
        let secret = app.secureTextFields["Seat credential"]
        XCTAssertTrue(secret.waitForExistence(timeout: 10))
        secret.tap()
        secret.typeText("temporary-secret")
        app.buttons["Close"].tap()
        entry.tap()
        XCTAssertTrue(secret.waitForExistence(timeout: 10))
        XCTAssertEqual(secret.value as? String ?? "", "")
        try app.performAccessibilityAudit()
        app.buttons["Close"].tap()
        board.expectStatus("White to move")
    }
}
