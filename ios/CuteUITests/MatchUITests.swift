import XCTest

/// The match to 15 points on the running board: local-game C10 to C15, C39 for each result's band, and C5 for an
/// ending that can't be saved.
final class MatchUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    /// Black to move after 1. e4.
    static let afterE4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq -"

    /// A version 3 game file with the given cube and totals, for seeding with `launch(seedFile:)`.
    static func savedGame(_ fen: String = afterE4, result: String = "null", stake: Int = 1,
                          nextDoubler: String? = nil, white: Double, black: Double) -> String {
        let doubler = nextDoubler.map { #""\#($0)""# } ?? "null"
        return #"{"version": 3, "position": "\#(fen)", "result": \#(result), "stake": \#(stake), "nextDoubler": \#(doubler), "doublePending": false, "whiteTotal": \#(white), "blackTotal": \#(black)}"#
    }

    // MARK: C10, C39

    @MainActor
    func testTheLedgerShowsBothTotalsAndTheTargetInPlayDuringAResponseAndAfterTheEnd() throws {
        let board = BoardRobot()
        board.launch()
        board.expectLedger(white: "0 points", black: "0 points")
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C10", to: self)

        board.offerDouble.tap()
        board.expectStatus("Black to answer. White doubles to 2.")
        board.expectLedger(white: "0 points", black: "0 points")
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C10-response", to: self)

        board.app.buttons["Decline"].tap()
        board.expectStatus("Game over. White wins 1 point. Black declined the double. White reaches 1 of 15.")
        board.expectLedger(white: "1 point", black: "0 points")
        board.expectCube("Final stake 1, to White.")

        board.launch()
        board.expectStatus("Game over. White wins 1 point. Black declined the double. White reaches 1 of 15.")
        board.expectLedger(white: "1 point", black: "0 points")
    }

    // MARK: C10, C11, C39

    @MainActor
    func testADrawAtOnePointGivesHalfAPointEachAndNextGameStartsAtOnceKeepingTheTotals() throws {
        let board = BoardRobot()
        board.launch(seedFile: Self.savedGame(white: 3, black: 2))
        board.app.buttons["Agree draw"].tap()
        board.confirm()

        board.expectStatus("Game over. Draw: half a point each. Draw agreed.")
        // Shown as "3½" (GameScreenTests checks the text; the screenshot shows it), spoken in words.
        board.expectLedger(white: "3 and a half points", black: "2 and a half points")
        board.expectCube("Final stake 1, shared: half a point each.")
        XCTAssertTrue(board.app.buttons["Next game"].exists)
        XCTAssertTrue(board.app.buttons["New match"].exists)
        XCTAssertTrue(board.app.buttons["More"].exists)
        XCTAssertFalse(board.app.buttons["Resign"].exists)
        XCTAssertFalse(board.offerDouble.exists)
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C10-C11-draw", to: self)

        board.app.buttons["Next game"].tap()
        XCTAssertFalse(board.confirmation.waitForExistence(timeout: 1))
        board.expectStatus("White to move.")
        XCTAssertTrue(board.isAtBottom("White"))
        board.expectSquare("e2", "e2, White pawn")
        board.expectSquare("e4", "e4, Empty")
        board.expectCube("Doubling cube at 1, free.")
        XCTAssertTrue(board.offerDouble.isEnabled)
        XCTAssertFalse(board.app.buttons["Next game"].exists)
        board.expectLedger(white: "3 and a half points", black: "2 and a half points")
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C11", to: self)

        board.launch()
        board.expectStatus("White to move.")
        board.expectLedger(white: "3 and a half points", black: "2 and a half points")
    }

    @MainActor
    func testHalfAPointAloneIsSpokenInWords() throws {
        let board = BoardRobot()
        board.launch()
        board.app.buttons["Agree draw"].tap()
        board.confirm()

        board.expectLedger(white: "half a point", black: "half a point")
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C10-half", to: self)
    }

    // MARK: C12, C39

    @MainActor
    func testAWinThatReachesFifteenEndsTheMatchAndOffersOnlyNewMatchAndHome() throws {
        let board = BoardRobot()
        board.launch(seedFile: Self.savedGame(stake: 2, nextDoubler: "black", white: 13, black: 9))
        board.app.buttons["Resign"].tap()
        board.confirm()

        board.expectStatus("Game over. White wins the match. Black resigned. White reaches 15.")
        board.expectLedger(white: "15 points", black: "9 points")
        board.expectCube("Final stake 2, to White.")
        try expectNewMatchAndHomeAlone(board)
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C12-win", to: self)

        board.launch()
        board.expectStatus("Game over. White wins the match. Black resigned. White reaches 15.")
        try expectNewMatchAndHomeAlone(board)

        board.app.buttons["New match"].tap()
        XCTAssertFalse(board.confirmation.waitForExistence(timeout: 1))
        board.expectStatus("White to move.")
        board.expectSquare("e4", "e4, Empty")
        board.expectLedger(white: "0 points", black: "0 points")
        board.expectCube("Doubling cube at 1, free.")
    }

    @MainActor
    func testHomeAfterTheMatchGoesHomeAndKeepsTheResult() throws {
        let board = BoardRobot()
        board.launch(seedFile: Self.savedGame(stake: 2, nextDoubler: "black", white: 13, black: 9))
        board.app.buttons["Resign"].tap()
        board.confirm()
        // The band below's Home, not the system Back, which is named Home too.
        board.app.buttons.matching(NSPredicate(format: "label == %@ AND identifier != %@", "Home", "BackButton"))
            .firstMatch.tap()
        XCTAssertTrue(Home(board.app).lockup.waitForExistence(timeout: 10))
        board.app.staticTexts["Pass-and-play"].tap()
        board.expectStatus("Game over. White wins the match. Black resigned. White reaches 15.")
    }

    @MainActor
    func testASplitDrawPastFifteenIsWonByTheHigherTotalAndEqualTotalsDrawTheMatch() throws {
        let board = BoardRobot()
        board.launch(seedFile: Self.savedGame(stake: 4, nextDoubler: "black", white: 14.5, black: 13))
        board.app.buttons["Agree draw"].tap()
        board.confirm()
        // Shown as "16½" (GameScreenTests checks the text), spoken in words.
        board.expectStatus("Game over. White wins the match. Draw agreed. White reaches 16 and a half.")
        board.expectCube("Final stake 4, shared: 2 points each.")
        try expectNewMatchAndHomeAlone(board)
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C12-split-draw", to: self)

        board.launch(seedFile: Self.savedGame(stake: 4, nextDoubler: "black", white: 13, black: 13))
        board.app.buttons["Agree draw"].tap()
        board.confirm()
        board.expectStatus("Game over. Match drawn, 15 to 15. Draw agreed.")
        board.expectLedger(white: "15 points", black: "15 points")
        try expectNewMatchAndHomeAlone(board)
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C12-drawn", to: self)
    }

    /// In match over, New match and Home are the only actions and the board takes no move.
    @MainActor
    private func expectNewMatchAndHomeAlone(_ board: BoardRobot) throws {
        XCTAssertTrue(board.app.buttons["New match"].waitForExistence(timeout: 5))
        XCTAssertEqual(board.app.buttons.matching(NSPredicate(format: "label == %@", "Home")).count, 2,
                       "Home in the band below, beside the system Back")
        for action in ["Next game", "Resign", "Agree draw", "Offer double", "Take", "Decline", "More"] {
            XCTAssertFalse(board.app.buttons[action].exists, action)
        }
        board.tap("e7")
        board.expectValue(of: "e7", "")
        board.expectLegalDestinations([])
    }

    // MARK: C14, C12

    @MainActor
    func testWhenDecliningWouldReachFifteenTheResponseNamesTheMatchAndDecliningEndsIt() throws {
        let board = BoardRobot()
        board.launch(seedFile: Self.savedGame(stake: 4, nextDoubler: "black", white: 9, black: 11))
        board.offerDouble.tap()

        board.expectStatus("White to answer. Black doubles to 8.")
        XCTAssertEqual(board.app.buttons["Take"].value as? String, "Play for 8 points")
        XCTAssertEqual(board.app.buttons["Decline"].value as? String, "Black wins 4 points and the match")
        board.expectLedger(white: "9 points", black: "11 points")
        XCTAssertFalse(board.app.buttons["New match"].exists)
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C14", to: self)

        board.app.buttons["Decline"].tap()
        board.expectStatus("Game over. Black wins the match. White declined the double. Black reaches 15.")
        try expectNewMatchAndHomeAlone(board)
        board.attachScreenshot(named: "local-game-C12-decline", to: self)
    }

    @MainActor
    func testWhenDecliningWouldNotReachFifteenTheResponseLeavesTheMatchOut() throws {
        let board = BoardRobot()
        board.launch(seedFile: Self.savedGame(stake: 4, nextDoubler: "black", white: 9, black: 10.5))
        board.offerDouble.tap()
        XCTAssertTrue(board.app.buttons["Decline"].waitForExistence(timeout: 5))
        XCTAssertEqual(board.app.buttons["Decline"].value as? String, "Black wins 4 points")
        try board.auditAccessibility()
    }

    // MARK: C13

    @MainActor
    func testNewMatchAsksForConfirmationWhileTheMatchIsUnderWayAndIsUnavailableDuringAResponse() throws {
        let board = BoardRobot()
        board.launch(seedFile: Self.savedGame(stake: 2, nextDoubler: "black", white: 4, black: 6.5))
        board.expectStatus("Black to move.")
        try board.auditAccessibility()

        board.openMore()
        board.app.buttons["New match"].tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: 5))
        XCTAssertTrue(board.confirmation.staticTexts["Replace this match?"].exists)
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C13", to: self)
        board.keepPlaying()
        board.expectStatus("Black to move.")
        board.expectSquare("e4", "e4, White pawn")
        board.expectCube("Doubling cube at 2, on Black's side.")
        board.expectLedger(white: "4 points", black: "6 and a half points")

        // A finished game below the target: the match is still under way.
        board.app.buttons["Resign"].tap()
        board.confirm()
        board.expectStatus("Game over. White wins 2 points. Black resigned. White reaches 6 of 15.")
        board.app.buttons["New match"].tap()
        board.keepPlaying()
        board.expectStatus("Game over. White wins 2 points. Black resigned. White reaches 6 of 15.")
        board.expectLedger(white: "6 points", black: "6 and a half points")

        board.app.buttons["New match"].tap()
        board.confirm()
        board.expectStatus("White to move.")
        board.expectSquare("e4", "e4, Empty")
        board.expectCube("Doubling cube at 1, free.")
        board.expectLedger(white: "0 points", black: "0 points")

        board.offerDouble.tap()
        board.expectStatus("Black to answer. White doubles to 2.")
        XCTAssertFalse(board.app.buttons["New match"].exists)
        XCTAssertFalse(board.app.buttons["More"].exists)
    }

    // MARK: C15

    @MainActor
    func testGamesSavedBeforeMatchesOpenAsTheFirstGameOfAMatch() throws {
        let board = BoardRobot()

        // Ongoing: 0 to 0, played on, and Next game once it has finished.
        board.launch(seedFile: #"{"version": 1, "position": "\#(Self.afterE4)", "result": null}"#)
        board.expectStatus("Black to move.")
        board.expectLedger(white: "0 points", black: "0 points")
        try board.auditAccessibility()
        board.app.buttons["Resign"].tap()
        board.confirm()
        board.expectLedger(white: "1 point", black: "0 points")
        XCTAssertTrue(board.app.buttons["Next game"].exists)

        // Finished with a stake: its award is the match score.
        board.launch(seedFile: #"{"version": 2, "position": "\#(Self.afterE4)", "result": {"winner": "white", "reason": "resignation"}, "stake": 4, "nextDoubler": "white", "doublePending": false}"#)
        board.expectStatus("Game over. White wins 4 points. Black resigned. White reaches 4 of 15.")
        board.expectLedger(white: "4 points", black: "0 points")
        XCTAssertTrue(board.app.buttons["Next game"].exists)
        board.attachScreenshot(named: "local-game-C15-finished", to: self)

        // Finished with a stake over 15: the match is over.
        board.launch(seedFile: #"{"version": 2, "position": "\#(Self.afterE4)", "result": {"winner": "black", "reason": "doubleDeclined"}, "stake": 16, "nextDoubler": "black", "doublePending": false}"#)
        board.expectStatus("Game over. Black wins the match. White declined the double. Black reaches 16.")
        try expectNewMatchAndHomeAlone(board)
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C15-over", to: self)

        // Finished before the cube: no award, 0 to 0, and Next game.
        board.launch(seedFile: #"{"version": 1, "position": "4k3/8/8/8/8/8/8/R3K3 w - -", "result": {"winner": "black", "reason": "resignation"}}"#)
        board.expectStatus("Game over. Black wins. White resigned.")
        XCTAssertFalse(board.cube.exists)
        board.expectLedger(white: "0 points", black: "0 points")
        XCTAssertTrue(board.app.buttons["Next game"].exists)
    }

    // MARK: C5

    @MainActor
    func testAnEndingThatCannotBeSavedKeepsTheLastSavedGameAndTotals() throws {
        let board = BoardRobot()
        board.launch(seedFile: Self.savedGame(stake: 2, nextDoubler: "black", white: 13, black: 9), fault: "write")
        board.app.buttons["Resign"].tap()
        board.confirm()

        board.expectStatus("Change not saved.")
        XCTAssertTrue(board.app.buttons["retrySave"].exists)
        board.expectLedger(white: "13 points", black: "9 points")
        board.expectCube("Doubling cube at 2, on Black's side.")
        board.expectSquare("e4", "e4, White pawn")
        for action in ["Next game", "New match", "Resign", "Agree draw", "Offer double", "More"] {
            XCTAssertFalse(board.app.buttons[action].exists, action)
        }
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C5-ending", to: self)

        board.app.buttons["retrySave"].tap()
        board.expectStatus("Change not saved.")
        board.expectLedger(white: "13 points", black: "9 points")

        // With access restored, reopening shows the last saved game and totals.
        board.launch()
        board.expectStatus("Black to move.")
        board.expectLedger(white: "13 points", black: "9 points")
    }
}
