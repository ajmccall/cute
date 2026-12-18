import XCTest

/// The online board's automatic decision and its resolution, driven through the real screens with a scripted
/// service whose replies are the contract's snapshots. The real-service checks for lost replies and restart are
/// in `OnlineRealServiceTests`.
final class OnlineAutomaticUITests: XCTestCase {
    @MainActor func testUnansweredDecisionShowsStakesConsequencesAndBothChoices() throws {
        let app = try open(decision(seat: "white"))
        XCTAssertTrue(app.staticTexts["Automatic double"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["automaticStake"].label, "Stake: 1 point")
        XCTAssertEqual(app.staticTexts["automaticQuestion"].label, "Continue for 2 points?")
        XCTAssertEqual(effects(app).label,
                       "If both continue, play for 2 points. If only one continues, they win 1 point. If both stop, it’s a draw and each earns half a point.")
        XCTAssertTrue(app.buttons["Continue"].isEnabled)
        XCTAssertTrue(app.buttons["Stop"].isEnabled)
        // At the largest text size the choices sit below the fold; scrolling reaches both of them.
        var swipes = 0
        while !(app.buttons["Continue"].isHittable && app.buttons["Stop"].isHittable) && swipes < 4 {
            app.swipeUp(); swipes += 1
        }
        XCTAssertTrue(app.buttons["Continue"].isHittable && app.buttons["Stop"].isHittable)
        for _ in 0..<swipes { app.swipeDown() }
        // No other game action is possible while the decision is pending.
        XCTAssertFalse(app.buttons["Offer double"].exists)
        XCTAssertFalse(app.buttons["Resign game"].exists)
        XCTAssertFalse(app.buttons["Take"].exists)
        XCTAssertFalse(app.staticTexts["Either player can offer"].exists)
        // Automatic doubles are on in every online game: there is no switch here, and the saved local match's
        // setting is not shown or changed by this screen.
        XCTAssertFalse(app.switches["Automatic doubles"].exists)
        // No move is legal while the decision waits, so VoiceOver is told no turn or check.
        XCTAssertFalse(app.staticTexts["online-status"].exists, "No turn is announced beside the decision")
        // The triggering move's position, captures and material stay on the board, this seat at the bottom.
        XCTAssertEqual(app.buttons["square-c3"].label, "c3, White knight")
        XCTAssertTrue(app.staticTexts["captures-white"].exists)
        XCTAssertTrue(app.staticTexts["captures-black"].exists)
        XCTAssertGreaterThan(app.buttons["square-a1"].frame.midY, app.buttons["square-a8"].frame.midY)
        try app.performAccessibilityAudit()
        capture(app, "online-game-C21-C28-decision")
    }

    @MainActor func testAConfirmedAnswerShowsOnlyThisSeatsChoiceWhileWaiting() throws {
        let app = try open(decision(seat: "white"), answer: answered(seat: "white", choice: "continue"))
        answer(app, "Continue")
        XCTAssertTrue(app.staticTexts["automaticOwnChoice"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["automaticOwnChoice"].label, "You chose Continue.")
        XCTAssertEqual(app.staticTexts["automaticWaiting"].label, "Waiting for your opponent to answer.")
        XCTAssertFalse(app.buttons["Continue"].exists)
        XCTAssertFalse(app.buttons["Stop"].exists)
        XCTAssertFalse(app.staticTexts["automaticQuestion"].exists)
        XCTAssertFalse(app.staticTexts["automaticChoices"].exists, "The other seat's choice is not revealed")
        XCTAssertEqual(effects(app).label,
                       "If both continue, play for 2 points. If only one continues, they win 1 point. If both stop, it’s a draw and each earns half a point.")
        try app.performAccessibilityAudit()
        capture(app, "online-game-C22-C23-own-answer")
    }

    @MainActor func testBothContinueShowsBothChoicesAtTheNewStakeAndResumesPlay() throws {
        let continued = try resolution(seat: "white", white: "continue", black: "continue")
        let app = try open(decision(seat: "white"), answer: continued)
        answer(app, "Continue")
        XCTAssertTrue(app.staticTexts["automaticChoices"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["automaticChoices"].label, "White chose Continue. Black chose Continue.")
        XCTAssertEqual(app.staticTexts["automaticContinued"].label, "Play continues for 2 points.")
        XCTAssertEqual(app.staticTexts["online-status"].label, "Black to move")
        XCTAssertFalse(app.staticTexts["Automatic double"].exists)
        XCTAssertFalse(app.buttons["Continue"].exists, "No acknowledgement step")
        XCTAssertEqual(app.buttons["square-c3"].label, "c3, White knight")
        try app.performAccessibilityAudit()
        capture(app, "online-game-C24-both-continue")
    }

    /// White stops and Black continues, from White's seat and then from Black's: the sole player choosing
    /// Continue wins at the old stake whichever seat answers first.
    @MainActor func testASingleContinueWinsTheOldStakeWhicheverSeatAnswersFirst() throws {
        for (seat, ownChoice) in [("white", "Stop"), ("black", "Continue")] {
            let app = try open(decision(seat: seat), answer: try resolution(seat: seat, white: "stop", black: "continue"))
            answer(app, ownChoice)
            XCTAssertTrue(app.staticTexts["Black wins · Opponent stopped at automatic double"].waitForExistence(timeout: 10))
            XCTAssertEqual(app.staticTexts["automaticChoices"].label, "White chose Stop. Black chose Continue.")
            XCTAssertTrue(app.staticTexts["Black earns 1 point."].exists, "The award is at the old stake")
            XCTAssertFalse(app.buttons["Offer double"].exists)
            XCTAssertFalse(app.buttons["Resign game"].exists)
            try app.performAccessibilityAudit()
            capture(app, "online-game-C24-\(seat)-answered-first")
            app.terminate()
        }
    }

    @MainActor func testBothStopDrawsAndAwardsHalfEach() throws {
        let app = try open(decision(seat: "black"), answer: try resolution(seat: "black", white: "stop", black: "stop"))
        answer(app, "Stop")
        XCTAssertTrue(app.staticTexts["Draw · Both stopped at automatic double"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Each player earns half a point."].exists)
        XCTAssertEqual(app.staticTexts["automaticChoices"].label, "White chose Stop. Black chose Stop.")
        XCTAssertFalse(app.staticTexts["automaticContinued"].exists)
        // This seat keeps its own colour at the bottom on the final board too.
        XCTAssertGreaterThan(app.buttons["square-a8"].frame.midY, app.buttons["square-a1"].frame.midY)
        try app.performAccessibilityAudit()
        capture(app, "online-game-C24-both-stopped-black")
    }

    @MainActor func testAnUnansweredDecisionSurvivesLeavingAndRelaunchAndNeverAnswersItself() throws {
        let app = try open(decision(seat: "white"))
        XCTAssertTrue(app.buttons["Stop"].waitForExistence(timeout: 10))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: 10), "Native back returns without answering")
        app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.buttons["Continue"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["automaticQuestion"].label, "Continue for 2 points?")
        app.terminate()
        // The answer this seat committed before quitting is what the reopened board shows, and only that.
        app.launchEnvironment["CUTE_UITEST_ONLINE_REPLY"] = json(try answered(seat: "white", choice: "stop"))
        app.launch()
        app.staticTexts["Online play"].tap(); app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["automaticOwnChoice"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["automaticOwnChoice"].label, "You chose Stop.")
        XCTAssertEqual(app.staticTexts["automaticWaiting"].label, "Waiting for your opponent to answer.")
        XCTAssertFalse(app.staticTexts["online-status"].exists, "Neither a result nor a move is announced yet")
        try app.performAccessibilityAudit()
        capture(app, "online-game-C27-reopened-own-answer")
    }

    /// The consequences, which are one accessibility element rather than three lines of text.
    private func effects(_ app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any).matching(identifier: "automaticEffects").firstMatch
    }

    /// Scroll the decision surface into view before answering: at the largest text size its choices sit below
    /// the fold, and `isHittable` is true for an element scrolled off screen (rule 8.6).
    @MainActor private func answer(_ app: XCUIApplication, _ choice: String) {
        let button = app.buttons[choice]
        XCTAssertTrue(button.waitForExistence(timeout: 10))
        var swipes = 0
        while !button.isHittable && swipes < 4 { app.swipeUp(); swipes += 1 }
        XCTAssertTrue(button.isHittable, "\(choice) is reachable at this text size")
        button.tap()
        // Return to the top so the audit sees the whole surface, not a panel scrolled off screen.
        for _ in 0..<swipes { app.swipeDown() }
    }

    @MainActor private func open(_ reply: [String: Any], answer: [String: Any]? = nil) throws -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "automatic-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_REPLY": json(reply)]
        if let answer { app.launchEnvironment["CUTE_UITEST_ONLINE_MOVE_REPLY"] = json(accepted(answer)) }
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online match"].tap()
        return app
    }

    private func capture(_ app: XCUIApplication, _ name: String) {
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = name; screenshot.lifetime = .keepAlways; add(screenshot)
    }

    /// An accepted action's reply: the seat-private snapshot with the revision the action committed.
    private func accepted(_ object: [String: Any]) -> [String: Any] {
        var reply = object
        if let game = reply["game"] as? [String: Any] { reply["acceptedRevision"] = game["revision"] }
        return reply
    }

    private func json(_ object: [String: Any]) -> String {
        String(decoding: (try? JSONSerialization.data(withJSONObject: object)) ?? Data(), as: UTF8.self)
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
