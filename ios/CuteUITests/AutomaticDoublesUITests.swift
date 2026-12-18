import XCTest

/// Automatic doubles on the running board: local-game C18 to C29 through the Automatic doubles switch in More.
final class AutomaticDoublesUITests: XCTestCase {
    /// The band above while a side chooses privately at the given stake.
    private func choosing(_ side: String, stake: Int) -> String {
        "\(side), choose privately. Automatic double. If only one of you continues, they win \(stake) point\(stake == 1 ? "" : "s")."
    }

    /// Whether the switch in More is on, leaving More closed.
    @MainActor private func switchValue(_ board: BoardRobot) -> String? {
        board.openMore()
        let value = board.automaticDoubles.value as? String
        board.closeMore()
        return value
    }

    @MainActor func testPreAutomaticV4PendingOfferAndSubsequentDecision() throws {
        let board = BoardRobot()
        let seed = #"{"version":4,"position":"4k2r/8/8/8/8/8/4P3/R3K3 w - -","result":null,"stake":2,"nextDoubler":"white","doublePending":true,"whiteTotal":3,"blackTotal":2,"captures":{"white":[],"black":[]}}"#
        board.launch(seedFile: seed)
        board.expectStatus("Black to answer. White doubles to 4.")
        board.app.buttons["Take"].tap()
        board.expectStatus("White to move.")
        board.expectCube("Doubling cube at 4, on Black's side.")
        board.toggleAutomaticDoubles()
        board.tap("e2", "e4")
        board.expectStatus(choosing("White", stake: 4))
        board.launch()
        board.expectStatus(choosing("White", stake: 4))
        board.expectCube("Doubling cube at 4, on Black's side, about to double automatically.")
        try board.auditAccessibility()
    }

    @MainActor func testOpeningThenEndgameInSameGame() throws {
        let board = BoardRobot()
        board.launch(seed: "r3k2r/8/8/8/8/8/4P3/R2QK2R w - -")
        board.toggleAutomaticDoubles()
        board.tap("e2", "e4")
        board.expectStatus(choosing("White", stake: 1))
        board.app.buttons["Continue"].tap(); board.app.buttons["Continue"].tap()
        board.tap("a8", "a1")
        board.expectStatus(choosing("Black", stake: 2))
        board.expectSquare("a1", "a1, Black rook")
        board.app.buttons["Continue"].tap(); board.app.buttons["Continue"].tap()
        board.expectCube("Doubling cube at 4, free.")
        try board.auditAccessibility()
    }

    @MainActor func testPromotionTriggersAutomaticDecision() throws {
        let board = BoardRobot()
        board.launch(seed: "4k2r/P7/8/8/8/8/8/R3K3 w - -")
        board.toggleAutomaticDoubles()
        board.tap("a7", "a8")
        board.app.buttons["Knight"].tap()
        board.expectSquare("a8", "a8, White knight")
        board.expectStatus(choosing("White", stake: 1))
        try board.auditAccessibility()
    }

    @MainActor func testSwitchOffAfterAwardKeepsScore() throws {
        let board = BoardRobot()
        board.launch(seed: "4k2r/8/8/8/8/8/4P3/R3K3 w - -")
        board.toggleAutomaticDoubles()
        board.tap("e2", "e4")
        board.app.buttons["Continue"].tap(); board.app.buttons["Stop"].tap()
        let award = "Game over. White wins 1 point. Automatic double: White continued, Black stopped. White reaches 1 of 15."
        board.expectStatus(award)
        // More stays beside the next steps, so the switch can be changed before the next game.
        board.toggleAutomaticDoubles()
        board.expectStatus(award)
        board.expectLedger(white: "1 point", black: "0 points")
        board.launch()
        XCTAssertEqual(switchValue(board), "0")
        board.expectStatus(award)
        try board.auditAccessibility()
    }

    @MainActor func testEndgameRetiresOpeningAndPreservesVoluntaryOfferRights() throws {
        let board = BoardRobot()
        let fen = "4k2r/8/8/8/8/8/4P3/R3K3 w - -"
        board.launch(seedFile: DoublingUITests.savedGame(fen, stake: 2, nextDoubler: "white"))
        board.toggleAutomaticDoubles()
        board.tap("e2", "e4")
        board.expectStatus(choosing("White", stake: 2))
        try board.auditAccessibility()
        board.app.buttons["Continue"].tap(); board.app.buttons["Continue"].tap()
        board.expectStatus("Black to move.")
        board.expectCube("Doubling cube at 4, on White's side.")
        XCTAssertFalse(board.offerDouble.isEnabled)
        board.tap("h8", "h7")
        board.expectStatus("White to move.")
        XCTAssertTrue(board.offerDouble.isEnabled)
    }

    @MainActor func testCheckmatePrecedesAutomaticPromptAndBothStopCanDrawTheMatch() throws {
        let board = BoardRobot()
        board.launch(seed: "7k/8/5KQ1/8/8/8/8/8 w - -")
        XCTAssertEqual(switchValue(board), "0")
        board.toggleAutomaticDoubles()
        XCTAssertEqual(switchValue(board), "1", "The automatic-doubles setup must actually be enabled")
        board.tap("g6", "g7")
        board.expectStatus("Game over. White wins 1 point. Checkmate. White reaches 1 of 15.")
        XCTAssertFalse(board.app.buttons["Continue"].exists)
        try board.auditAccessibility()

        let seed = #"{"version": 3, "position": "4k2r/8/8/8/8/8/4P3/R3K3 w - -", "result": null, "stake": 2, "nextDoubler": "white", "doublePending": false, "whiteTotal": 14, "blackTotal": 14}"#
        board.launch(seedFile: seed)
        XCTAssertEqual(switchValue(board), "1", "The switch must remain enabled after relaunch")
        board.tap("e2", "e4")
        board.expectStatus(choosing("White", stake: 2))
        board.app.buttons["Stop"].tap(); board.app.buttons["Stop"].tap()
        board.expectStatus("Game over. Match drawn, 15 to 15. Automatic double: you both stopped.")
        board.expectCube("Final stake 2, shared: 1 point each.")
        XCTAssertFalse(board.app.buttons["More"].exists)
        try board.auditAccessibility()
        board.launch()
        board.expectStatus("Game over. Match drawn, 15 to 15. Automatic double: you both stopped.")
        XCTAssertFalse(board.app.buttons["More"].exists)
    }

    @MainActor func testOpeningMilestoneAndStakeCapOnRealBoard() throws {
        let board = BoardRobot()
        board.launch(seed: "r2qk2r/pppppppp/2n2n2/8/8/2N2N2/PPPPPPPP/R1BQKB1R w KQkq -")
        board.toggleAutomaticDoubles()
        XCTAssertEqual(switchValue(board), "1")
        board.tap("g2", "g3")
        board.expectStatus(choosing("White", stake: 1))
        XCTAssertEqual(board.app.buttons["Continue"].value as? String, "Both continue: play for 2 points")
        XCTAssertEqual(board.app.buttons["Stop"].value as? String, "Both stop: draw, half a point each")
        board.attachScreenshot(named: "home-C5-local-game-C25-opening-visible", to: self)
        try board.auditAccessibility()
        board.app.buttons["Continue"].tap(); board.app.buttons["Continue"].tap()
        board.tap("g7", "g6")
        board.expectStatus("White to move.")
        board.expectCube("Doubling cube at 2, free.")

        let fen = "4k2r/8/8/8/8/8/4P3/R3K3 w - -"
        board.launch(seedFile: DoublingUITests.savedGame(fen, stake: 32, nextDoubler: "white"))
        board.tap("e2", "e4")
        board.expectStatus(choosing("White", stake: 32))
        board.app.buttons["Continue"].tap(); board.app.buttons["Continue"].tap()
        board.expectStatus("Black to move.")
        board.expectCube("Doubling cube at 64, on White's side.")
        XCTAssertFalse(board.offerDouble.isEnabled)
        try board.auditAccessibility()

        board.launch(seedFile: DoublingUITests.savedGame(fen, stake: 64, nextDoubler: "white"))
        board.tap("e2", "e4")
        board.expectStatus("Black to move.")
        board.expectCube("Doubling cube at 64, on White's side.")
        XCTAssertFalse(board.app.buttons["Continue"].exists)
        try board.auditAccessibility()
    }

    @MainActor func testFailedSaveRestoresEachLastCommittedAutomaticStep() throws {
        for step in 0...2 {
            let board = BoardRobot()
            board.launch(seed: "4k2r/8/8/8/8/8/4P3/R3K3 w - -")
            board.toggleAutomaticDoubles()
            if step > 0 { board.tap("e2", "e4") }
            if step > 1 { board.app.buttons["Continue"].tap() }
            board.launch(fault: "write")
            if step == 0 { board.tap("e2", "e4") }
            else { board.app.buttons["Continue"].tap() }
            board.expectStatus("Change not saved.")
            XCTAssertTrue(board.app.buttons["retrySave"].exists)
            let status = step == 0 ? "White to move." : choosing(step == 1 ? "White" : "Black", stake: 1)
            board.launch()
            board.expectStatus(status)
            if step > 0 { XCTAssertTrue(board.isAtBottom(step == 1 ? "White" : "Black")) }
            try board.auditAccessibility()
        }
    }

    @MainActor func testSwitchCanBeEnabledDuringExistingGameAfterVoluntaryTake() throws {
        let board = BoardRobot()
        board.launch(seed: "4k2r/8/8/8/8/8/4P3/R3K3 w - -")
        XCTAssertEqual(switchValue(board), "0")
        board.offerDouble.tap()
        // While a doubling decision waits, More isn't shown.
        XCTAssertFalse(board.app.buttons["More"].exists)
        board.app.buttons["Take"].tap()
        board.tap("e2", "e4")
        board.expectStatus("Black to move.")
        board.expectCube("Doubling cube at 2, on Black's side.")
        board.toggleAutomaticDoubles()
        board.tap("h8", "h7")
        board.expectStatus(choosing("Black", stake: 2))
        board.expectCube("Doubling cube at 2, on Black's side, about to double automatically.")
        try board.auditAccessibility()
    }

    @MainActor func testStoppingOutcomesOnRealBoard() throws {
        for (first, second, status) in [
            ("Continue", "Stop", "Game over. White wins 1 point. Automatic double: White continued, Black stopped. White reaches 1 of 15."),
            ("Stop", "Continue", "Game over. Black wins 1 point. Automatic double: Black continued, White stopped. Black reaches 1 of 15."),
            ("Stop", "Stop", "Game over. Draw: half a point each. Automatic double: you both stopped."),
        ] {
            let board = BoardRobot()
            board.launch(seed: "4k2r/8/8/8/8/8/4P3/R3K3 w - -")
            board.toggleAutomaticDoubles()
            board.tap("e2", "e4")
            board.expectStatus(choosing("White", stake: 1))
            board.app.buttons[first].tap()
            board.expectStatus(choosing("Black", stake: 1))
            board.app.buttons[second].tap()
            board.expectStatus(status)
            board.launch()
            board.expectStatus(status)
            try board.auditAccessibility()
        }
    }

    @MainActor func testSwitchEnablesDecisionOnRealBoard() throws {
        let board = BoardRobot()
        board.launch(seed: "4k2r/8/8/8/8/8/4P3/R3K3 w - -")
        XCTAssertEqual(switchValue(board), "0")
        board.toggleAutomaticDoubles()
        board.tap("e2", "e4")
        board.expectStatus(choosing("White", stake: 1))
        XCTAssertEqual(board.app.buttons["Continue"].value as? String, "Both continue: play for 2 points")
        XCTAssertEqual(board.app.buttons["Stop"].value as? String, "Both stop: draw, half a point each")
        board.attachScreenshot(named: "automatic-first-prompt", to: self)
        XCTAssertTrue(board.isAtBottom("White"))
        for action in ["Offer double", "Resign", "Agree draw", "New match", "More"] {
            XCTAssertFalse(board.app.buttons[action].exists, action)
        }
        board.tap("h8", "h7")
        board.expectSquare("h8", "h8, Black rook")
        try board.auditAccessibility()
        board.launch()
        board.expectStatus(choosing("White", stake: 1))
        board.app.buttons["Continue"].tap()
        // Black's prompt is exactly White's, naming no one's answer.
        board.expectStatus(choosing("Black", stake: 1))
        XCTAssertEqual(board.app.buttons["Continue"].value as? String, "Both continue: play for 2 points")
        XCTAssertFalse(board.app.staticTexts.matching(NSPredicate(format: "label CONTAINS[c] %@", "chose")).firstMatch.exists)
        XCTAssertTrue(board.isAtBottom("Black"))
        board.launch()
        board.expectStatus(choosing("Black", stake: 1))
        board.app.buttons["Continue"].tap()
        board.expectStatus("Black to move.")
        board.expectCube("Doubling cube at 2, free.")
        board.launch()
        board.expectStatus("Black to move.")
        board.expectCube("Doubling cube at 2, free.")
        XCTAssertEqual(switchValue(board), "1")
        board.attachScreenshot(named: "automatic-continued", to: self)
    }
}
