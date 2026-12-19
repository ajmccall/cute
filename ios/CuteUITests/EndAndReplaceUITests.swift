import XCTest

/// docs/scenarios.md, End and replace: local-game C4, C13 and C39 on the running board, with confirmations that open
/// over the board (C30).
final class EndAndReplaceUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    @MainActor
    func testFoolsMateFreezesTheBoardThroughRelaunchAndNextGameNeedsNoConfirmation() throws {
        let board = BoardRobot()
        board.launch()

        board.tap("f2", "f3", "e7", "e5", "g2", "g4", "d8", "h4")
        board.expectStatus("Game over. Black wins 1 point. Checkmate. Black reaches 1 of 15.")
        board.expectSquare("h4", "h4, Black queen")
        // The mated king keeps its mark on the result (C38).
        board.expectValue(of: "e1", "In check")
        board.expectCube("Final stake 1, to Black.")
        XCTAssertFalse(board.app.buttons["Resign"].exists)
        XCTAssertFalse(board.app.buttons["Agree draw"].exists)
        board.tap("e2")
        board.expectValue(of: "e2", "")
        board.expectLegalDestinations([])
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C4-checkmate", to: self)

        board.launch()
        board.expectStatus("Game over. Black wins 1 point. Checkmate. Black reaches 1 of 15.")
        board.expectSquare("h4", "h4, Black queen")
        board.expectValue(of: "e1", "In check")

        board.app.buttons["Next game"].tap()
        XCTAssertFalse(board.confirmation.waitForExistence(timeout: 1))
        board.expectStatus("White to move.")
        board.expectSquare("h4", "h4, Empty")
        board.expectSquare("d8", "d8, Black queen")
    }

    @MainActor
    func testSeededAutomaticDraws() throws {
        let board = BoardRobot()

        board.launch(seed: "7k/4Q3/6K1/8/8/8/8/8 w - -")
        board.tap("e7", "f7")
        board.expectStatus("Game over. Draw: half a point each. Stalemate.")

        board.launch(seed: "4k3/8/8/8/8/8/8/N2rK3 w - -")
        board.tap("e1", "d1")
        board.expectStatus("Game over. Draw: half a point each. Insufficient material.")
        try board.auditAccessibility()

        // Two knights against a king is not a draw.
        board.launch(seed: "4k3/8/8/8/8/8/8/NN1rK3 w - -")
        board.tap("e1", "d1")
        board.expectStatus("Black to move.")
    }

    @MainActor
    func testResignationKeepPlayingThenConfirm() throws {
        let board = BoardRobot()
        board.launch()
        board.tap("e2", "e4")
        let boardFrame = board.boardFrame

        board.app.buttons["Resign"].tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: 5))
        XCTAssertTrue(board.confirmation.staticTexts["Resign as Black?"].exists)
        XCTAssertTrue(board.confirmation.staticTexts["White wins 1 point and the game."].exists)
        // Over the board. While it is open, screen readers reach only the confirmation, not the board.
        XCTAssertTrue(boardFrame.contains(board.confirmation.frame))
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C4-resign-confirmation", to: self)
        board.keepPlaying()
        board.expectStatus("Black to move.")
        XCTAssertFalse(board.confirmation.exists)
        XCTAssertEqual(board.boardFrame, boardFrame)

        board.app.buttons["Resign"].tap()
        board.confirm()
        board.expectStatus("Game over. White wins 1 point. Black resigned. White reaches 1 of 15.")
        XCTAssertEqual(board.boardFrame, boardFrame)
        board.tap("e7")
        board.expectValue(of: "e7", "")
        board.attachScreenshot(named: "local-game-C4-resignation", to: self)
    }

    @MainActor
    func testAgreedDrawKeepPlayingThenConfirm() throws {
        let board = BoardRobot()
        board.launch()

        board.app.buttons["Agree draw"].tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: 5))
        XCTAssertTrue(board.confirmation.staticTexts["Do both players agree to a draw?"].exists)
        try board.auditAccessibility()
        board.keepPlaying()
        board.expectStatus("White to move.")

        board.app.buttons["Agree draw"].tap()
        board.confirm()
        board.expectStatus("Game over. Draw: half a point each. Draw agreed.")
        try board.auditAccessibility()
    }

    @MainActor
    func testReplacingAMatchUnderWayNeedsConfirmation() throws {
        let board = BoardRobot()
        board.launch()
        board.tap("e2", "e4")
        try board.auditAccessibility()

        board.openMore()
        board.app.buttons["New match"].tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: 5))
        XCTAssertTrue(board.confirmation.staticTexts["Replace this match?"].exists)
        board.attachScreenshot(named: "local-game-C4-replace", to: self)
        board.keepPlaying()
        board.expectStatus("Black to move.")
        board.expectSquare("e4", "e4, White pawn")

        board.openMore()
        board.app.buttons["New match"].tap()
        board.confirm()
        board.expectStatus("White to move.")
        board.expectSquare("e4", "e4, Empty")
        board.expectSquare("e2", "e2, White pawn")
    }
}
