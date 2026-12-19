import XCTest

/// The doubling cube on the running board, the only doubling control: local-game C6 to C9 and C26 to C29, and C5
/// for a failed offer save.
final class DoublingUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    static let afterE4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq -"

    /// A version 2 game file with the given cube, for seeding with `launch(seedFile:)`.
    static func savedGame(_ fen: String, stake: Int, nextDoubler: String?, pending: Bool = false,
                          result: String = "null") -> String {
        let doubler = nextDoubler.map { #""\#($0)""# } ?? "null"
        return #"{"version": 2, "position": "\#(fen)", "result": \#(result), "stake": \#(stake), "nextDoubler": \#(doubler), "doublePending": \#(pending)}"#
    }

    // MARK: C6, C26, C27, C28, C29

    @MainActor
    func testAFreshMatchHasAFreeLiveCubeOnWhitesStripAsTheOnlyDoublingControl() throws {
        let board = BoardRobot()
        board.launch()

        board.expectStatus("White to move.")
        board.expectCube("Doubling cube at 1, free.")
        XCTAssertTrue(board.cubeIsOnStrip(of: "White"))
        XCTAssertTrue(board.isAtBottom("White"))
        XCTAssertEqual(board.cube.elementType, .button)
        XCTAssertTrue(board.cube.isEnabled)
        XCTAssertFalse(board.app.buttons["Offer double"].exists)
        // The cube's touch area is the platform's minimum, though it is drawn smaller.
        XCTAssertEqual(board.cube.frame.size, CGSize(width: 44, height: 44))
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C6-C26", to: self)

        // A single tap does nothing.
        board.cube.tap()
        Thread.sleep(forTimeInterval: 0.5)
        board.expectStatus("White to move.")
        board.expectCube("Doubling cube at 1, free.")

        // Let go on its own strip, or off the board: it goes back and nothing happens.
        board.dragCube(to: board.strip("White"))
        board.expectStatus("White to move.")
        XCTAssertTrue(board.cubeIsOnStrip(of: "White"))
        board.dragCube(to: board.app.staticTexts["status"])
        board.expectStatus("White to move.")
        XCTAssertTrue(board.cubeIsOnStrip(of: "White"))
        board.expectHaptics(0)

        // A double-tap doubles at once, with one light haptic.
        board.doubleTapCube()
        try expectBlackToAnswerAnOfferFromWhiteAtOnePoint(board)
        board.expectHaptics(1)
        XCTAssertTrue(board.cubeIsInTheMiddleOfTheBoard)
        XCTAssertTrue(board.cube.isEnabled)
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C7-C26-C28", to: self)

        // A double-tap on the centre cube takes, with one light haptic.
        board.doubleTapCube()
        board.expectStatus("White to move. Black took 2.")
        board.expectHaptics(2)
        XCTAssertTrue(board.isAtBottom("White"))
        board.expectCube("Doubling cube at 2, on Black's side.")
        XCTAssertTrue(board.cubeIsOnStrip(of: "Black"))
        XCTAssertFalse(board.cube.isEnabled)
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C8-C28", to: self)

        // Held for White: nothing it does acts.
        board.doubleTapCube()
        board.dragCube(to: board.square("e4"))
        board.expectStatus("White to move. Black took 2.")
        board.expectHaptics(2)

        // The caption lasts until the next move; then the cube is live on Black's turn.
        board.tap("e2", "e4")
        board.expectStatus("Black to move.")
        XCTAssertTrue(board.cubeIsOnStrip(of: "Black"))
        XCTAssertTrue(board.cube.isEnabled)
        board.doubleTapCube()
        board.expectStatus("White to answer. Black doubles to 4.")
        board.expectHaptics(3)
    }

    @MainActor
    func testDraggingALiveCubeOntoTheBoardDoubles() throws {
        let board = BoardRobot()
        board.launch()

        board.dragCube(to: board.square("d5"))
        try expectBlackToAnswerAnOfferFromWhiteAtOnePoint(board)
        board.expectHaptics(1)
    }

    @MainActor
    func testDraggingTheOfferedCubeToTheRespondersStripTakes() throws {
        let board = BoardRobot()
        board.launch()
        board.doubleTapCube()
        board.expectStatus("Black to answer. White doubles to 2.")

        // Let go back over the board: nothing happens.
        board.dragCube(to: board.square("b6"))
        board.expectStatus("Black to answer. White doubles to 2.")
        XCTAssertTrue(board.cubeIsInTheMiddleOfTheBoard)
        board.expectHaptics(1)

        board.dragCube(to: board.strip("Black"))
        board.expectStatus("White to move. Black took 2.")
        board.expectCube("Doubling cube at 2, on Black's side.")
        board.expectHaptics(2)
    }

    @MainActor
    func testDraggingTheOfferedCubeBackToTheOfferersStripDeclines() throws {
        let board = BoardRobot()
        board.launch()
        board.doubleTapCube()
        board.expectStatus("Black to answer. White doubles to 2.")

        board.dragCube(to: board.strip("White"))
        board.expectStatus("Game over. White wins 1 point. Black declined the double. White reaches 1 of 15.")
        board.expectCube("Final stake 1, to White.")
        board.expectHaptics(2)
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C9-C26-decline-by-drag", to: self)
    }

    @MainActor
    func testTheAnswerButtonsGiveNoHaptic() throws {
        let board = BoardRobot()
        board.launch()
        board.doubleTapCube()
        board.expectStatus("Black to answer. White doubles to 2.")
        board.app.buttons["Take"].tap()
        board.expectStatus("White to move. Black took 2.")

        board.launch(seedFile: Self.savedGame(Self.afterE4, stake: 1, nextDoubler: nil, pending: true))
        board.app.buttons["Decline"].tap()
        board.expectStatus("Game over. Black wins 1 point. White declined the double. Black reaches 1 of 15.")
        board.expectHaptics(1)
    }

    @MainActor
    func testAnOngoingGameSavedBeforeTheCubeOpensAtOnePoint() throws {
        let board = BoardRobot()
        board.launch(seedFile: #"{"version": 1, "position": "\#(Self.afterE4)", "result": null}"#)

        board.expectStatus("Black to move.")
        board.expectSquare("e4", "e4, White pawn")
        XCTAssertTrue(board.isAtBottom("Black"))
        board.expectCube("Doubling cube at 1, free.")
        XCTAssertTrue(board.cubeIsOnStrip(of: "Black"))
        XCTAssertTrue(board.cube.isEnabled)
        try board.auditAccessibility()
    }

    @MainActor
    func testTheCubeIsLiveInCheckButNeverAtSixtyFourPoints() throws {
        let board = BoardRobot()
        board.launch(seed: "R3k3/8/8/8/8/8/8/4K3 b - -")
        board.expectStatus("Black to move. Check.")
        XCTAssertTrue(board.cube.isEnabled)

        board.launch(seedFile: Self.savedGame(Self.afterE4, stake: 64, nextDoubler: "black"))
        board.expectCube("Doubling cube at 64, on Black's side.")
        XCTAssertTrue(board.cubeIsOnStrip(of: "Black"))
        XCTAssertFalse(board.cube.isEnabled)
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C6-C28-maximum", to: self)
        board.doubleTapCube()
        board.dragCube(to: board.square("d5"))
        Thread.sleep(forTimeInterval: 0.5)
        board.expectStatus("Black to move.")
        XCTAssertFalse(board.app.buttons["Take"].exists)
        board.expectHaptics(0)
    }

    // MARK: C7

    @MainActor
    func testTheOfferIsMadeAtOnceAndTheResponderAnswersEvenAfterReopening() throws {
        let board = BoardRobot()
        board.launch()
        board.tap("e2")

        // The double is made at once: no confirmation, and the selection is cleared.
        board.doubleTapCube()
        XCTAssertFalse(board.confirmation.waitForExistence(timeout: 1))
        try expectBlackToAnswerAnOfferFromWhiteAtOnePoint(board)
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C7", to: self)

        // Nothing but Take or Decline: the board takes no move.
        board.tap("e7", "e5")
        board.expectValue(of: "e7", "")
        board.expectSquare("e5", "e5, Empty")
        board.tap("e2", "e4")
        board.expectSquare("e4", "e4, Empty")

        board.launch()
        try expectBlackToAnswerAnOfferFromWhiteAtOnePoint(board)
        XCTAssertTrue(board.cube.isEnabled)
    }

    @MainActor
    func testAtTheLargestTextSizeTheResponseCanBeReadAndTaken() throws {
        try checkLargestTextResponse(taking: true)
    }

    @MainActor
    func testAtTheLargestTextSizeTheResponseCanBeReadAndDeclined() throws {
        try checkLargestTextResponse(taking: false)
    }

    @MainActor
    private func checkLargestTextResponse(taking: Bool) throws {
        let board = BoardRobot()
        board.app.launchArguments = [
            "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL",
        ]
        board.launch()
        board.expectStatus("White to move.")

        board.reveal([board.cube])
        board.doubleTapCube()
        try expectBlackToAnswerAnOfferFromWhiteAtOnePoint(board, stacked: true)
        // Reopening restores the decision.
        board.launch()
        try expectBlackToAnswerAnOfferFromWhiteAtOnePoint(board, stacked: true)
        let checkedEdgeText = [
            board.app.staticTexts["status"], board.app.staticTexts["matchScore"],
            board.app.staticTexts["captures-white"], board.app.staticTexts["captures-black"],
        ]
        board.expectLedger(white: "0 points", black: "0 points")
        board.expectText("captures-white", "Captured by White: none")
        board.expectText("captures-black", "Captured by Black: none")
        for text in checkedEdgeText {
            board.reveal([text])
            board.attachScreenshot(named: "doubling-largest-text-\(text.identifier)", to: self)
        }
        board.reveal([board.app.buttons["Take"], board.app.buttons["Decline"]])
        board.attachScreenshot(named: "doubling-largest-text-\(taking ? "take" : "decline")", to: self)
        try board.auditAccessibility(scrolledEdgeText: checkedEdgeText)
        board.app.buttons[taking ? "Take" : "Decline"].tap()
        if taking {
            board.expectStatus("White to move. Black took 2.")
            board.expectCube("Doubling cube at 2, on Black's side.")
        } else {
            board.expectStatus("Game over. White wins 1 point. Black declined the double. White reaches 1 of 15.")
        }
    }

    @MainActor
    private func expectBlackToAnswerAnOfferFromWhiteAtOnePoint(_ board: BoardRobot, stacked: Bool? = nil) throws {
        let stacked = stacked ?? StackedScreen(board).isShortPhone
        board.expectStatus("Black to answer. White doubles to 2.")
        XCTAssertTrue(board.isAtBottom("Black"))
        board.expectSquare("e2", "e2, White pawn")
        board.expectValue(of: "e2", "")
        // Named once, in the band above the board, and not again on the answers.
        for answer in [board.app.buttons["Take"], board.app.buttons["Decline"]] {
            XCTAssertFalse("\(answer.label) \(answer.value as? String ?? "")".contains("Black"))
        }
        board.expectCube("Doubling cube at 2, in the middle of the board, offered.")
        XCTAssertEqual(board.app.buttons["Take"].value as? String, "Play for 2 points")
        XCTAssertEqual(board.app.buttons["Decline"].value as? String, "White wins 1 point")
        // Stacked below the board, Agree draw and Resign stay where they are, paused (local-game#C35); otherwise the
        // answers replace them (local-game#C31).
        for action in stacked ? ["Resign", "Agree draw"] : [] {
            XCTAssertFalse(board.app.buttons[action].isEnabled, action)
        }
        for action in ["New match", "Next game", "Offer double", "More"] + (stacked ? [] : ["Resign", "Agree draw"]) {
            XCTAssertFalse(board.app.buttons[action].exists, action)
        }
    }

    // MARK: C8

    @MainActor
    func testTakingReturnsTheBoardToTheOffererAtTwiceTheStakeAndOnlyTheTakerMayRedouble() throws {
        let board = BoardRobot()
        board.launch(seed: Self.afterE4)
        board.doubleTapCube()
        board.expectStatus("White to answer. Black doubles to 2.")
        XCTAssertTrue(board.isAtBottom("White"))

        board.app.buttons["Take"].tap()
        board.expectStatus("Black to move. White took 2.")
        XCTAssertTrue(board.isAtBottom("Black"))
        board.expectCube("Doubling cube at 2, on White's side.")
        XCTAssertFalse(board.cube.isEnabled)
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C8", to: self)

        // The offerer moves from the same position.
        board.tap("e7", "e5")
        board.expectStatus("White to move.")
        board.expectSquare("e5", "e5, Black pawn")
        XCTAssertTrue(board.cube.isEnabled)

        board.doubleTapCube()
        board.expectStatus("Black to answer. White doubles to 4.")
        XCTAssertEqual(board.app.buttons["Take"].value as? String, "Play for 4 points")
        XCTAssertEqual(board.app.buttons["Decline"].value as? String, "White wins 2 points")
    }

    // MARK: C9

    @MainActor
    func testDecliningEndsTheGameWithTheOffererWinningTheOldStake() throws {
        let board = BoardRobot()
        board.launch()
        board.doubleTapCube()
        board.expectStatus("Black to answer. White doubles to 2.")

        board.app.buttons["Decline"].tap()
        board.expectStatus("Game over. White wins 1 point. Black declined the double. White reaches 1 of 15.")
        board.expectCube("Final stake 1, to White.")
        board.expectSquare("e2", "e2, White pawn")
        // Stacked below the board on a short phone, the game actions stay, paused (local-game#C35).
        if StackedScreen(board).isShortPhone {
            XCTAssertFalse(board.app.buttons["Resign"].isEnabled)
        } else {
            XCTAssertFalse(board.app.buttons["Resign"].exists)
        }
        XCTAssertFalse(board.cube.isEnabled)
        board.tap("e2")
        board.expectValue(of: "e2", "")
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C9", to: self)

        board.launch()
        board.expectStatus("Game over. White wins 1 point. Black declined the double. White reaches 1 of 15.")

        // The next game starts at one point.
        board.app.buttons["Next game"].tap()
        board.expectStatus("White to move.")
        board.expectCube("Doubling cube at 1, free.")
    }

    @MainActor
    func testAFinishedGameAwardsTheStakeOrSplitsItOnADraw() throws {
        let board = BoardRobot()

        // A draw at one point: half a point each, spoken in words.
        board.launch()
        board.app.buttons["Agree draw"].tap()
        board.confirm()
        // Shown as "½ point" (GameScreenTests checks the text; the screenshot shows it), spoken in words.
        board.expectStatus("Game over. Draw: half a point each. Draw agreed.")
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C9-draw", to: self)

        // A draw after a take splits two points.
        board.launch(seedFile: Self.savedGame("4k3/8/8/8/8/8/8/3rK3 w - -", stake: 2, nextDoubler: "black"))
        board.tap("e1", "d1")
        board.expectStatus("Game over. Draw: 1 point each. Insufficient material.")
        board.expectCube("Final stake 2, shared: 1 point each.")

        // A win after two takes pays four points.
        board.launch(seedFile: Self.savedGame("4k3/8/8/8/8/8/8/R3K3 w - -", stake: 4, nextDoubler: "white"))
        board.app.buttons["Resign"].tap()
        board.confirm()
        board.expectStatus("Game over. Black wins 4 points. White resigned. Black reaches 4 of 15.")
        board.expectCube("Final stake 4, to Black.")
    }

    @MainActor
    func testAFinishedGameSavedBeforeTheCubeKeepsItsResultWithoutAnAward() throws {
        let board = BoardRobot()
        board.launch(seedFile: #"{"version": 1, "position": "4k3/8/8/8/8/8/8/R3K3 w - -", "result": {"winner": "black", "reason": "resignation"}}"#)

        board.expectStatus("Game over. Black wins. White resigned.")
        XCTAssertFalse(board.cube.exists)
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C9-before-cube", to: self)
    }

    // MARK: C5

    @MainActor
    func testAnOfferOrAnswerThatCannotBeSavedKeepsTheLastSavedGame() throws {
        let board = BoardRobot()
        board.launch(fault: "write")
        board.doubleTapCube()
        board.expectStatus("Change not saved.")
        XCTAssertTrue(board.isAtBottom("White"))
        board.expectCube("Doubling cube at 1, free.")
        // Nothing was doubled, so no haptic, and the cube waits for Retry.
        board.expectHaptics(0)
        XCTAssertFalse(board.cube.isEnabled)
        XCTAssertFalse(board.app.buttons["Take"].exists)
        try board.auditAccessibility()
        board.attachScreenshot(named: "local-game-C5-offer", to: self)

        board.launch(seedFile: Self.savedGame(Self.afterE4, stake: 1, nextDoubler: nil, pending: true), fault: "write")
        board.expectStatus("White to answer. Black doubles to 2.")
        board.app.buttons["Take"].tap()
        board.expectStatus("Change not saved.")
        // Retry replaces the answers; the offer is still waiting on the board.
        XCTAssertTrue(board.isAtBottom("White"))
        board.expectCube("Doubling cube at 2, in the middle of the board, offered.")
        XCTAssertFalse(board.app.buttons["Decline"].exists)
        board.app.buttons["retrySave"].tap()
        board.expectStatus("Change not saved.")

        // With access restored, the offer is still waiting.
        board.launch()
        board.expectStatus("White to answer. Black doubles to 2.")
        board.app.buttons["Take"].tap()
        board.expectStatus("Black to move. White took 2.")
        board.expectCube("Doubling cube at 2, on White's side.")
    }
}
