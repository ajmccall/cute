import XCTest

/// More and About on the running board: local-game C19 (the switch only in More), C33 (More's sheet), C34 (About)
/// and home#C9 (the app's full name in About, never Cute).
final class MoreUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    // MARK: C33

    @MainActor
    func testMoreOpensOverTheBoardWithItsSectionsInOrderAndDoneChangesNothing() throws {
        let board = BoardRobot()
        board.launch()
        board.tap("e2", "e4")
        board.expectStatus("Black to move.")
        let frame = board.boardFrame
        // C19: the switch is in More and nowhere else on the board.
        XCTAssertFalse(board.automaticDoubles.exists)

        board.openMore()
        let more = board.more
        XCTAssertTrue(more.staticTexts["More"].exists)
        XCTAssertTrue(more.buttons["Done"].exists)
        // Settings, with the switch, its description and setting; This match, with New match, which asks first;
        // Help, with About as the row nearest the bottom edge.
        let rows = [more.staticTexts["Settings"], board.automaticDoubles, more.staticTexts["This match"],
                    more.buttons["New match"], more.staticTexts["Help"], more.buttons["About Chess Up to 11"]]
        for row in rows { XCTAssertTrue(row.exists, row.description) }
        for (upper, lower) in zip(rows, rows.dropFirst()) {
            XCTAssertLessThan(upper.frame.minY, lower.frame.minY, "\(upper.label) above \(lower.label)")
        }
        // Screen readers get one switch with its name and state; its description and OFF are drawn in the row
        // (evidence 6.9-more) and the description is its hint.
        XCTAssertEqual(board.automaticDoubles.value as? String, "0")
        XCTAssertEqual(board.automaticDoubles.label, "Automatic doubles")
        XCTAssertEqual(more.buttons["New match"].label, "New match, Asks first, then clears the score.")
        // The sheet rises from the bottom edge over the board, which stays where it was.
        let window = board.app.windows.firstMatch.frame
        XCTAssertGreaterThan(more.frame.minY, window.minY + 100, "a sheet, not a full screen, at the default size")
        XCTAssertEqual(more.frame.maxY, window.maxY, accuracy: 1)
        XCTAssertGreaterThan(window.maxY - rows.last!.frame.maxY, 34 - 1, "About sits above the home indicator")
        XCTAssertLessThan(window.maxY - rows.last!.frame.maxY, 120, "About is the row nearest the bottom edge")
        try board.auditAccessibility()
        board.attachScreenshot(named: "6.9-more", to: self)

        board.closeMore()
        XCTAssertFalse(more.exists)
        XCTAssertFalse(board.automaticDoubles.exists)
        board.expectStatus("Black to move.")
        board.expectSquare("e4", "e4, White pawn")
        XCTAssertEqual(board.boardFrame, frame)
        board.openMore()
        XCTAssertEqual(board.automaticDoubles.value as? String, "0", "Done changed nothing")
    }
}
