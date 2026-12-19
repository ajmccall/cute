import XCTest

/// The online board's automatic decision and its resolution, driven through the real screens with a scripted
/// service whose replies are the contract's snapshots. The real-service checks for lost replies and restart are
/// in `OnlineRealServiceTests`.
final class OnlineAutomaticUITests: XCTestCase {
    @MainActor func testUnansweredDecisionShowsStakesConsequencesAndBothChoices() throws {
        let board = BoardRobot()
        try open(board, decision(seat: "white"))
        board.expectStatus("Your choice is private. Automatic double. If only one of you continues, they win 1 point.")
        board.expectCube("Doubling cube at 1, free, about to double automatically.")
        let continueButton = board.app.buttons["Continue"], stop = board.app.buttons["Stop"]
        XCTAssertEqual(continueButton.value as? String, "Both continue: play for 2 points")
        XCTAssertEqual(stop.value as? String, "Both stop: draw, half a point each")
        XCTAssertTrue(continueButton.isEnabled)
        XCTAssertTrue(stop.isEnabled)
        // The choices are in the answer row, under the paused actions; no other game action is possible.
        XCTAssertGreaterThan(continueButton.frame.minY, board.resign.frame.maxY)
        XCTAssertFalse(board.resign.isEnabled)
        XCTAssertFalse(board.cube.isEnabled)
        XCTAssertTrue(board.moreButton.isEnabled)
        XCTAssertFalse(board.app.buttons["Take"].exists)
        // Automatic doubles are on in every online game: there is no switch here.
        XCTAssertFalse(board.app.switches["Automatic doubles"].exists)
        // The triggering move's position, captures and material stay on the board, this seat at the bottom.
        board.expectSquare("c3", "c3, White knight")
        XCTAssertTrue(board.app.staticTexts["captures-white"].exists)
        XCTAssertTrue(board.app.staticTexts["captures-black"].exists)
        XCTAssertTrue(board.isAtBottom("White"))
        try board.auditAccessibility()
        capture("4.1-automatic-double")
    }

    @MainActor func testAConfirmedAnswerShowsOnlyThisSeatsChoiceWhileWaiting() throws {
        let board = BoardRobot()
        try open(board, decision(seat: "white"), answer: answered(seat: "white", choice: "continue"))
        board.app.buttons["Continue"].tap()
        board.expectStatus("Your choice is private. Waiting for Black. You chose Continue. "
                           + "If only one of you continues, they win 1 point.")
        XCTAssertFalse(board.app.buttons["Continue"].exists)
        XCTAssertFalse(board.app.buttons["Stop"].exists)
        XCTAssertFalse(board.app.staticTexts["Automatic double"].exists)
        XCTAssertFalse(board.resign.isEnabled)
        try board.auditAccessibility()
        capture("4.2-after-you-answer")
    }

    @MainActor func testBothContinueShowsBothContinuedAtTheNewStakeAndResumesPlay() throws {
        let board = BoardRobot()
        let continued = try resolution(seat: "white", white: "continue", black: "continue")
        try open(board, decision(seat: "white"), answer: continued)
        board.app.buttons["Continue"].tap()
        board.expectStatus("Black to move. Both continued.")
        board.expectCube("Doubling cube at 2, free.")
        XCTAssertFalse(board.app.staticTexts["Automatic double"].exists)
        XCTAssertFalse(board.app.buttons["Continue"].exists, "No acknowledgement step")
        board.expectSquare("c3", "c3, White knight")
        try board.auditAccessibility()
        capture("4.3-both-continued")
    }

    /// White stops and Black continues, from White's seat and then from Black's: the sole player choosing
    /// Continue wins at the old stake whichever seat answers first.
    @MainActor func testASingleContinueWinsTheOldStakeWhicheverSeatAnswersFirst() throws {
        let board = BoardRobot()
        for (seat, ownChoice, expected) in [
            ("white", "Stop", "Game over. Black wins 1 point. Automatic double: you stopped, Black continued. "
             + "Grace not ready, Ada not ready."),
            ("black", "Continue", "Game over. You win 1 point. Automatic double: you continued, White stopped. "
             + "Ada not ready, Grace not ready."),
        ] {
            try open(board, decision(seat: seat), answer: try resolution(seat: seat, white: "stop", black: "continue"))
            board.app.buttons[ownChoice].tap()
            board.expectStatus(expected)
            board.expectCube(seat == "black" ? "Final stake 1, to you." : "Final stake 1, to Black.")
            XCTAssertFalse(board.resign.isEnabled)
            XCTAssertTrue(board.app.buttons["Next game"].exists)
            try board.auditAccessibility()
            capture("4.4-one-stopped-\(seat)")
        }
    }

    @MainActor func testBothStopDrawsAndAwardsHalfEach() throws {
        let board = BoardRobot()
        try open(board, decision(seat: "black"), answer: try resolution(seat: "black", white: "stop", black: "stop"))
        board.app.buttons["Stop"].tap()
        board.expectStatus("Game over. Draw: half a point each. Automatic double: you both stopped. "
                           + "Ada not ready, Grace not ready.")
        XCTAssertFalse(board.app.staticTexts["Both continued"].exists)
        // This seat keeps its own colour at the bottom on the final board too.
        XCTAssertTrue(board.isAtBottom("Black"))
        try board.auditAccessibility()
        capture("4.5-both-stopped")
    }

    @MainActor func testAnUnansweredDecisionSurvivesLeavingAndRelaunchAndNeverAnswersItself() throws {
        let board = BoardRobot()
        let app = board.app
        try open(board, decision(seat: "white"))
        XCTAssertTrue(app.buttons["Stop"].waitForExistence(timeout: 10))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: 10), "Native back returns without answering")
        app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.buttons["Continue"].waitForExistence(timeout: 10))
        board.expectStatus("Your choice is private. Automatic double. If only one of you continues, they win 1 point.")
        // The answer this seat committed before quitting is what the reopened board shows, and only that.
        try open(board, answered(seat: "white", choice: "stop"))
        board.expectStatus("Your choice is private. Waiting for Black. You chose Stop. "
                           + "If only one of you continues, they win 1 point.")
        XCTAssertFalse(app.buttons["Continue"].exists)
        try board.auditAccessibility()
        capture("online-game-C27-reopened-own-answer")
    }

    @MainActor private func open(_ board: BoardRobot, _ reply: [String: Any], answer: [String: Any]? = nil) throws {
        let game = try XCTUnwrap(reply["game"] as? [String: Any])
        try board.launchOnline(game, action: try answer.map { try XCTUnwrap($0["game"] as? [String: Any]) })
    }

    private func capture(_ name: String) {
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = name; screenshot.lifetime = .keepAlways; add(screenshot)
    }

    private func base() throws -> [String: Any] {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "automatic-triggered", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        return try XCTUnwrap(fixture["response"] as? [String: Any])
    }

    /// The live decision as one seat reads it, with its own answer still open.
    private func decision(seat: String) throws -> [String: Any] {
        var reply = try base()
        reply["seat"] = seat
        var game = try XCTUnwrap(reply["game"] as? [String: Any])
        game["seat"] = seat
        var automatic = try XCTUnwrap(game["pendingAutomatic"] as? [String: Any])
        automatic["yourAnswer"] = NSNull()
        game["pendingAutomatic"] = automatic
        reply["game"] = game
        return reply
    }

    /// The same decision after this seat's answer committed: its own choice, still awaiting the other seat's.
    private func answered(seat: String, choice: String) throws -> [String: Any] {
        var reply = try decision(seat: seat)
        var game = try XCTUnwrap(reply["game"] as? [String: Any])
        var automatic = try XCTUnwrap(game["pendingAutomatic"] as? [String: Any])
        automatic["yourAnswer"] = choice
        game["pendingAutomatic"] = automatic
        game["revision"] = 13
        reply["game"] = game
        return reply
    }

    /// The resolved decision: both choices and either the doubled stake or the final result at the old stake.
    private func resolution(seat: String, white: String, black: String) throws -> [String: Any] {
        let continued = white == "continue" && black == "continue"
        var reply = try decision(seat: seat)
        var game = try XCTUnwrap(reply["game"] as? [String: Any])
        let outcome = switch (white, black) {
        case ("continue", "continue"): "bothContinued"
        case ("continue", _): "whiteContinued"
        case (_, "continue"): "blackContinued"
        default: "bothStopped"
        }
        game["revision"] = 14
        game["state"] = continued ? "playing" : "betweenGames"
        game["stake"] = continued ? 2 : 1
        game["pendingAutomatic"] = NSNull()
        game["automaticOutcome"] = ["decisionId": "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90",
                                    "currentStake": 1, "proposedStake": 2,
                                    "choices": ["white": white, "black": black], "outcome": outcome]
        if !continued {
            game["result"] = switch outcome {
            case "whiteContinued": ["winner": "white", "reason": "opponentStopped", "awardHalfPoints": ["white": 2, "black": 0]]
            case "blackContinued": ["winner": "black", "reason": "opponentStopped", "awardHalfPoints": ["white": 0, "black": 2]]
            default: ["winner": NSNull(), "reason": "bothStopped", "awardHalfPoints": ["white": 1, "black": 1]]
            }
            let result = try XCTUnwrap(game["result"] as? [String: Any])
            try setBetweenGames(&game, award: XCTUnwrap(result["awardHalfPoints"] as? [String: Int]))
        }
        reply["game"] = game
        return reply
    }
}
