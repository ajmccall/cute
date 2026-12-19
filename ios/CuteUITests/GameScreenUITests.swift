import XCTest

/// Pass-and-play's game screen in the redesign: local-game C30 (the board keeps its place), C31 (the band below's one
/// row), C36 (reading order), C37 (the board's summary) and C38 (check) on the running board.
final class GameScreenUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    /// White to move with a pawn one step from promotion and a bishop that can give check.
    static let promotionAndCheck = "7k/4P3/8/8/8/8/3B4/K7 w - -"

    // MARK: C30

    @MainActor
    func testTheBoardKeepsItsPlaceAndSizeInEveryState() throws {
        let board = BoardRobot()
        board.launch(seedFile: MatchUITests.savedGame(Self.promotionAndCheck, stake: 2, nextDoubler: "white",
                                                      white: 9, black: 11))
        board.expectStatus("White to move.")
        let frame = board.boardFrame
        XCTAssertEqual(frame.width, frame.height, accuracy: 0.5)
        XCTAssertEqual(frame.width, board.app.windows.firstMatch.frame.width, accuracy: 0.5)
        func expectSamePlace(_ state: String, file: StaticString = #filePath, line: UInt = #line) {
            // A tap on a control below the first screen scrolls to it, as a person would, on a short phone.
            StackedScreen(board).scrollToTop()
            XCTAssertEqual(board.boardFrame, frame, state, file: file, line: line)
        }

        board.tap("e7")
        expectSamePlace("selection")
        board.tap("e8")
        board.expectStatus("Promote pawn.")
        expectSamePlace("promotion")
        board.app.buttons["Cancel: keep the pawn on e7"].tap()

        board.app.buttons["Resign"].tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: 5))
        // The confirmation is modal, so the board isn't read while it is open: it lies over the board instead.
        XCTAssertTrue(board.boardFrame.contains(board.confirmation.frame), "confirmation over the board")
        board.keepPlaying()
        expectSamePlace("after the confirmation")

        // More is a sheet over the screen, which doesn't lay the screen out again.
        board.openMore()
        board.closeMore()
        expectSamePlace("after More")

        board.doubleTapCube()
        board.expectStatus("Black to answer. White doubles to 4.")
        expectSamePlace("pending double")
        board.app.buttons["Take"].tap()
        board.expectStatus("White to move. Black took 4.")
        expectSamePlace("after the take")

        // Check, as the side to move sees it.
        board.tap("d2", "c3")
        board.expectStatus("Black to move. Check.")
        expectSamePlace("check")

        board.app.buttons["Resign"].tap()
        board.confirm()
        board.expectStatus("Game over. White wins 4 points. Black resigned. White reaches 13 of 15.")
        expectSamePlace("game over")
    }

    @MainActor
    func testAnAutomaticDoubleAndAFailedSaveKeepTheBoardInPlace() throws {
        let board = BoardRobot()
        board.launch(seed: "4k2r/8/8/8/8/8/4P3/R3K3 w - -")
        let frame = board.boardFrame
        board.toggleAutomaticDoubles()
        board.tap("e2", "e4")
        board.expectStatus("White, choose privately. Automatic double. If only one of you continues, they win 1 point.")
        XCTAssertEqual(board.boardFrame, frame, "automatic double")
        board.app.buttons["Continue"].tap()
        board.app.buttons["Stop"].tap()
        board.expectStatus("Game over. White wins 1 point. Automatic double: White continued, Black stopped. White reaches 1 of 15.")
        StackedScreen(board).scrollToTop()
        XCTAssertEqual(board.boardFrame, frame, "game over")

        board.launch(fault: "write")
        board.app.buttons["Next game"].tap()
        board.expectStatus("Change not saved.")
        StackedScreen(board).scrollToTop()
        XCTAssertEqual(board.boardFrame, frame, "save failure")
    }

    // MARK: C31

    @MainActor
    func testTheBandBelowHoldsOneRowForEachState() throws {
        let board = BoardRobot()
        board.launch()
        // Stacked below the board, the actions stay and the answers follow the band above (StackedLayoutUITests).
        try XCTSkipIf(StackedScreen(board).isShortPhone, "a short phone stacks the bands below the board")
        let actions = ["Agree draw", "Resign", "More"]
        expectOneRow(board, actions)
        try board.auditAccessibility()

        board.doubleTapCube()
        expectOneRow(board, ["Take", "Decline"])
        for hidden in ["More", "Agree draw", "Resign", "New match"] {
            XCTAssertFalse(board.app.buttons[hidden].exists, hidden)
        }
        // Back still goes Home while the decision waits, and the decision waits on return.
        board.app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(Home(board.app).lockup.waitForExistence(timeout: 10))
        board.app.staticTexts["Pass-and-play"].tap()
        board.expectStatus("Black to answer. White doubles to 2.")

        board.app.buttons["Decline"].tap()
        // After a game, More stays beside Next game and New match.
        expectOneRow(board, ["Next game", "New match", "More"])
        board.openMore()
        XCTAssertTrue(board.automaticDoubles.isEnabled)
        board.closeMore()
        try board.auditAccessibility()
    }

    /// The row holds these buttons, in this order, side by side under the bottom strip.
    @MainActor
    private func expectOneRow(_ board: BoardRobot, _ labels: [String], file: StaticString = #filePath, line: UInt = #line) {
        let buttons = labels.map { board.app.buttons[$0] }
        for (label, button) in zip(labels, buttons) {
            XCTAssertTrue(button.waitForExistence(timeout: BoardRobot.settleTimeout), label, file: file, line: line)
        }
        let strip = board.app.descendants(matching: .any)["strip-\(board.isAtBottom("White") ? "white" : "black")"]
        for (left, right) in zip(buttons, buttons.dropFirst()) {
            XCTAssertEqual(left.frame.midY, right.frame.midY, accuracy: 1, "\(left.label) beside \(right.label)",
                           file: file, line: line)
            XCTAssertLessThan(left.frame.maxX, right.frame.minX, file: file, line: line)
        }
        XCTAssertGreaterThan(buttons[0].frame.minY, strip.frame.maxY, file: file, line: line)
    }

    // MARK: C36

    @MainActor
    func testScreenReadersReadTheBandAboveTheStripsAndBoardThenTheRow() throws {
        let board = BoardRobot()
        board.launch(seedFile: MatchUITests.savedGame(white: 9, black: 11))
        // Stacked below the board, the band above is still read first (StackedLayoutUITests).
        try XCTSkipIf(StackedScreen(board).isShortPhone, "a short phone stacks the bands below the board")
        board.expectStatus("Black to move.")
        // One snapshot of the whole tree, in the order screen readers walk it.
        func identifiers(_ snapshot: any XCUIElementSnapshot) -> [String] {
            [snapshot.identifier] + snapshot.children.flatMap(identifiers)
        }
        let order = identifiers(try board.app.snapshot())
        let expected = ["status", "matchScore", "strip-white", "boardSummary", "square-h1", "square-a8",
                        "strip-black"]
        let positions = expected.map { order.firstIndex(of: $0) }
        for (identifier, position) in zip(expected, positions) {
            XCTAssertNotNil(position, identifier)
        }
        let found = positions.compactMap { $0 }
        XCTAssertEqual(found, found.sorted(), "reading order \(expected) in \(order.filter { !$0.isEmpty })")
        // The bottom strip's To move tag is read with it, after the board; the cube, wherever it sits, after the
        // board's squares.
        XCTAssertGreaterThan(order.firstIndex(of: "toMove") ?? -1, found.last ?? .max, "toMove")
        XCTAssertGreaterThan(order.firstIndex(of: "cube") ?? -1, order.firstIndex(of: "square-a8") ?? .max, "cube")
        let resign = board.app.buttons["Resign"]
        XCTAssertGreaterThan(resign.frame.minY, board.boardFrame.maxY)
        XCTAssertLessThan(board.app.staticTexts["status"].frame.maxY, board.boardFrame.minY)
    }

    // MARK: C37

    @MainActor
    func testTheBoardGivesOneSummaryOfThePosition() throws {
        let board = BoardRobot()
        board.launch()
        let summary = board.app.descendants(matching: .any)["boardSummary"]
        XCTAssertTrue(summary.waitForExistence(timeout: 10))
        XCTAssertEqual(summary.label, "Board, White at the bottom. White to move. Every piece on its starting square.")

        board.tap("e2", "e4")
        board.expectLabel(of: summary,
                          "Board, Black at the bottom. Black to move. White pawn on e4; every other piece on its starting square.",
                          "boardSummary")
        board.expectSquare("e4", "e4, White pawn")
        try board.auditAccessibility()
    }

    // MARK: C38

    @MainActor
    func testCheckIsShownUnderTheTurnAndOnTheKingsSquare() throws {
        let board = BoardRobot()
        board.launch(seed: "R3k3/8/8/8/8/8/8/4K3 b - -")
        board.expectStatus("Black to move. Check.")
        board.expectValue(of: "e8", "In check")
        board.expectValue(of: "e1", "")
        // Stacked on a short phone (local-game#C35), the headline lies across the first screen's edge until scrolled.
        board.reveal([board.app.staticTexts["status"]])
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C38", to: self)

        board.tap("e8", "e7")
        board.expectStatus("White to move.")
        board.expectValue(of: "e7", "")
    }
}
