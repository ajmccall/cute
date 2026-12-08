import XCTest

/// docs/scenarios.md, Failed save/read: local-game C5 on the running board, with failures injected by launch setup.
final class FailedSaveReadUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    static let saved = "rnbqkbnr/pppppppp/8/8/8/5N2/PPPPPPPP/RNBQKB1R b KQkq -"

    @MainActor private func roundTripThroughHomeAndOnline(_ app: XCUIApplication) {
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.staticTexts["Cute"].waitForExistence(timeout: 10))
        app.staticTexts["Online play"].tap()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.staticTexts["Pass-and-play"].tap()
    }

    @MainActor
    func testAFailedSaveKeepsTheLastSavedGame() throws {
        let board = BoardRobot()
        board.launch(seed: Self.saved, fault: "write")

        board.tap("e7", "e5")
        XCTAssertTrue(board.app.staticTexts["Change not saved."].waitForExistence(timeout: 5))
        XCTAssertTrue(board.app.buttons["retrySave"].exists)
        board.expectStatus("Black to move")
        board.expectSquare("e7", "e7, Black pawn")
        board.expectSquare("e5", "e5, Empty")
        board.reveal([board.app.staticTexts["writeFailureNotice"], board.app.buttons["retrySave"], board.app.buttons["New match"]])
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C5-save", to: self)
        roundTripThroughHomeAndOnline(board.app)
        board.expectStatus("Black to move")
        board.expectSquare("e7", "e7, Black pawn")
        board.expectSquare("e5", "e5, Empty")
        XCTAssertTrue(board.app.staticTexts["Change not saved."].exists)

        // Retrying while saving still fails keeps the notice and the saved position.
        board.app.buttons["retrySave"].tap()
        XCTAssertTrue(board.app.staticTexts["Change not saved."].exists)
        board.expectSquare("e5", "e5, Empty")

        // With access restored, reopening shows the last saved position.
        board.launch()
        XCTAssertFalse(board.app.staticTexts["Change not saved."].exists)
        board.expectStatus("Black to move")
        board.expectSquare("f3", "f3, White knight")
        board.expectSquare("e7", "e7, Black pawn")
    }

    @MainActor
    func testAFailedReadShowsNoFreshGameUntilTheSavedGameOpens() throws {
        let board = BoardRobot()
        board.launch(seed: Self.saved)
        board.launch(fault: "read")

        XCTAssertTrue(board.app.staticTexts["Couldn’t open the saved game."].waitForExistence(timeout: 5))
        XCTAssertTrue(board.app.buttons["retryRead"].exists)
        XCTAssertFalse(board.app.buttons["square-e2"].exists)
        XCTAssertFalse(board.app.staticTexts["status"].exists)
        XCTAssertTrue(board.app.buttons["New match"].exists)
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C5-read", to: self)
        roundTripThroughHomeAndOnline(board.app)
        XCTAssertTrue(board.app.staticTexts["Couldn’t open the saved game."].exists)
        XCTAssertFalse(board.app.staticTexts["status"].exists)
        XCTAssertFalse(board.app.buttons["square-e2"].exists)

        board.app.buttons["retryRead"].tap()
        XCTAssertTrue(board.app.staticTexts["Couldn’t open the saved game."].exists)

        board.launch()
        board.expectStatus("Black to move")
        board.expectSquare("f3", "f3, White knight")
    }

    @MainActor
    func testAfterAFailedReadNewMatchReplacesTheSavedGameOnlyOnConfirmation() throws {
        let board = BoardRobot()
        board.launch(seed: Self.saved)
        board.launch(fault: "read")
        let notice = board.app.staticTexts["Couldn’t open the saved game."]
        XCTAssertTrue(notice.waitForExistence(timeout: 5))

        board.app.buttons["New match"].tap()
        let alert = board.app.alerts["Replace this match?"]
        XCTAssertTrue(alert.waitForExistence(timeout: 5))
        alert.buttons["Cancel"].tap()
        XCTAssertTrue(notice.exists)

        board.app.buttons["New match"].tap()
        XCTAssertTrue(alert.waitForExistence(timeout: 5))
        alert.buttons["Confirm"].tap()
        board.expectStatus("White to move")
        board.expectSquare("g1", "g1, White knight")
        try board.auditAccessibility()

        board.launch()
        board.expectStatus("White to move")
        board.expectSquare("f3", "f3, Empty")
    }

    @MainActor
    func testWhenNewMatchCannotBeSavedAfterAFailedReadNoBoardIsShownAndBothFailuresAreIdentified() throws {
        let board = BoardRobot()
        board.launch(seed: Self.saved)
        board.launch(fault: "read,write")
        let readNotice = board.app.staticTexts["Couldn’t open the saved game."]
        XCTAssertTrue(readNotice.waitForExistence(timeout: 5))

        board.app.buttons["New match"].tap()
        let alert = board.app.alerts["Replace this match?"]
        XCTAssertTrue(alert.waitForExistence(timeout: 5))
        alert.buttons["Confirm"].tap()

        let writeNotice = board.app.staticTexts["Change not saved."]
        XCTAssertTrue(writeNotice.waitForExistence(timeout: 5))
        XCTAssertTrue(readNotice.exists)
        XCTAssertTrue(board.app.buttons["retrySave"].exists)
        XCTAssertTrue(board.app.buttons["retryRead"].exists)
        XCTAssertFalse(board.app.buttons["square-e2"].exists)
        XCTAssertFalse(board.app.staticTexts["status"].exists)
        XCTAssertFalse(board.app.buttons["Resign"].exists)
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C5-read-then-save", to: self)

        board.app.buttons["retrySave"].tap()
        XCTAssertTrue(writeNotice.exists)
        XCTAssertTrue(readNotice.exists)
        XCTAssertFalse(board.app.buttons["square-e2"].exists)

        // With access restored, the saved game was never replaced.
        board.launch()
        board.expectStatus("Black to move")
        board.expectSquare("f3", "f3, White knight")
    }
}
