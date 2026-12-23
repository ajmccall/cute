import XCTest

/// Home navigation exercised through the existing server-reply and secure-record launch fixtures.
final class HomeOnlineUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    @MainActor func testJoinStartsMatchmakingWithoutAnInvite() throws {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "matchmaking-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_JOIN_STATUS": "503"]
        app.launch()
        app.staticTexts["Online play"].tap()
        app.buttons["Play"].tap()
        XCTAssertTrue(app.staticTexts["Couldn’t confirm the latest game state."].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["Retry"].exists)
        XCTAssertFalse(app.textFields["Invite"].exists)
        try app.performAccessibilityAudit()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Play"].exists)
    }

    @MainActor func testExpiredPendingJoinExplainsExpiryAndAllowsJoiningAgain() throws {
        let fresh = try playing(id: "game-2")
        let app = XCUIApplication()
        let account = UUID().uuidString
        let gameFile = "expired-join-\(UUID().uuidString).json"
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": gameFile,
                                 "CUTE_UITEST_ONLINE_ACCOUNT": account,
                                 "CUTE_UITEST_ONLINE_EXPIRED_JOIN_RECEIPT": account,
                                 "CUTE_UITEST_ONLINE_JOIN_STATUS": "503"]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Play"].tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        app.terminate()
        app.launchEnvironment["CUTE_UITEST_ONLINE_JOIN_STATUS"] = "200"
        app.launchEnvironment["CUTE_UITEST_ONLINE_GAME_REMOVED"] = "expired"
        app.launchEnvironment["CUTE_UITEST_ONLINE_JOIN_REPLY"] = try json(joinReply(fresh))
        app.launch(); app.staticTexts["Online play"].tap()
        let resume = app.buttons["Resume online match"]
        XCTAssertTrue(resume.waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["Your waiting game expired."].exists, "Lookup may describe the previous match")
        resume.tap()
        // The scripted service returns expiry only for the original join ID and a board only for a distinct ID.
        XCTAssertTrue(app.staticTexts["Your waiting game expired."].waitForExistence(timeout: 10))
        XCTAssertTrue(app.descendants(matching: .any)["targetChoice"].waitForExistence(timeout: 10),
                      "After expiry Online play offers a fresh target choice")
        XCTAssertTrue(app.buttons["target-15"].isSelected, "A fresh choice starts at 15")
        try app.performAccessibilityAudit()
        app.buttons["Play"].tap()
        XCTAssertTrue(app.staticTexts["Your move"].waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertFalse(app.textFields["Invite"].exists)
    }

    @MainActor func testSuccessfulJoinShowsWaitingTargetAndExplanationWithoutColour() throws {
        let waiting = try waiting(seat: "black")
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "waiting-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_JOIN_STATUS": "200",
                                 "CUTE_UITEST_ONLINE_JOIN_REPLY": try json(joinReply(waiting))]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Play"].tap()
        XCTAssertTrue(app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.navigationBars.staticTexts["matchTitle"].label, "Match to 15 points")
        XCTAssertEqual(app.staticTexts["waitingExplanation"].label,
                       "We’ll keep looking for up to 24 hours, even if you leave.")
        XCTAssertFalse(app.staticTexts["waitingIdentity"].exists)
        XCTAssertFalse(app.staticTexts["You are Black"].exists, "Waiting never announces the assigned colour")
        XCTAssertFalse(app.staticTexts["strip-white"].exists, "Waiting exposes no prospective opponent")
        XCTAssertFalse(app.buttons["square-a8"].exists, "Waiting is a screen outside a game, with no board")
        try app.performAccessibilityAudit()
    }

    @MainActor
    func testWaitingAndLiveKeepTheirSeatThroughHomeAndFreshLaunch() throws {
        for state in ["waiting", "playing"] { try verifyPersistentState(state) }
    }

    @MainActor
    func testFinishedAndPendingDoubleKeepTheirSeatThroughHomeAndFreshLaunch() throws {
        for state in ["matchOver", "awaitingDouble"] { try verifyPersistentState(state) }
    }

    @MainActor private func verifyPersistentState(_ state: String) throws {
        let game = try snapshot(for: state)
        let reply: [String: Any] = ["game": game]
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "home-online-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_REPLY": try json(reply)]
        app.launch()
        expectHome(app)
        app.staticTexts["Online play"].tap()
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Sign in with Google"].exists)
        XCTAssertEqual(app.buttons["Play"].exists, state == "matchOver",
                       "Only a completed match offers Play again")
        XCTAssertEqual(app.descendants(matching: .any)["targetChoice"].exists, state == "matchOver",
                       "The target choice is offered only when Play is available")
        XCTAssertFalse(app.textFields["Invite"].exists)
        XCTAssertFalse(app.buttons["square-e2"].exists)
        app.buttons["Resume online match"].tap()
        let status = state == "waiting" ? "Waiting for an opponent"
            : state == "matchOver" ? "You lost the match"
            : state == "awaitingDouble" ? "White doubles to 2." : "Your move"
        XCTAssertTrue(app.staticTexts[status].waitForExistence(timeout: 10))
        if state == "waiting" {
            XCTAssertEqual(app.navigationBars.staticTexts["matchTitle"].label, "Match to 15 points")
            XCTAssertTrue(app.staticTexts["waitingExplanation"].exists)
            XCTAssertFalse(app.staticTexts["waitingIdentity"].exists)
        } else {
            let opponent = app.staticTexts[state == "awaitingDouble" ? "strip-white" : "strip-black"]
            XCTAssertTrue(opponent.label.hasPrefix(state == "awaitingDouble" ? "Grace is White, " : "Grace is Black, "),
                          opponent.label)
        }
        XCUIDevice.shared.press(.home); app.activate()
        XCTAssertTrue(app.staticTexts[status].waitForExistence(timeout: 10))
        try BoardRobot().auditAccessibility()
        attach("home-C1-C4-C5-online-game-C12-\(state)")
        back(app, swipe: true)
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: 10))
        XCTAssertFalse(Home(app).lockup.exists, "Board Back goes one level, not directly Home")
        back(app)
        expectHome(app)
        app.staticTexts["Pass-and-play"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Take"].exists)
        back(app)
        app.terminate(); app.launch()
        expectHome(app)
        app.staticTexts["Online play"].tap()
        app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts[status].waitForExistence(timeout: 10))
        if state == "awaitingDouble" {
            XCTAssertTrue(app.buttons["Take"].exists); XCTAssertTrue(app.buttons["Decline"].exists)
            XCTAssertFalse(app.buttons["Resign"].isEnabled)
            XCTAssertGreaterThan(app.buttons["square-a8"].frame.midY, app.buttons["square-a1"].frame.midY)
        }
        if state == "matchOver" {
            XCTAssertTrue(app.staticTexts["You resigned."].exists)
            XCTAssertFalse(app.buttons["Resign"].isEnabled)
        }
        try BoardRobot().auditAccessibility()
        app.terminate()
    }

    @MainActor
    func testPlayAgainReturnsToTargetChoiceWithFifteenSelectedAndNoJoin() throws {
        let finished = try snapshot(for: "matchOver")
        var fresh = try playing(id: "game-2", seat: "black")
        var freshMatch = try XCTUnwrap(fresh["match"] as? [String: Any])
        freshMatch["id"] = "match-2"
        fresh["match"] = freshMatch
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "finished-join-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_REPLY": try json(["game": finished]),
                                 "CUTE_UITEST_ONLINE_JOIN_STATUS": "200",
                                 "CUTE_UITEST_ONLINE_JOIN_REPLY": try json(joinReply(fresh))]
        app.launch()
        app.staticTexts["Online play"].tap()
        XCTAssertTrue(app.buttons["Play"].waitForExistence(timeout: 10))
        app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["You lost the match"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["Play again"].waitForExistence(timeout: 10))
        try app.performAccessibilityAudit()
        app.buttons["Play again"].tap()
        XCTAssertTrue(OutsideGame(app).headline("Online play").waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertTrue(app.buttons["Resume online match"].exists, "The final result stays available on Resume")
        XCTAssertTrue(app.descendants(matching: .any)["targetChoice"].exists, "Online play offers a fresh choice")
        XCTAssertTrue(app.buttons["target-15"].isSelected, "Play again returns with 15 selected")
        XCTAssertTrue(app.buttons["Play"].exists)
        XCTAssertFalse(app.staticTexts["White to move"].waitForExistence(timeout: 3), "Play again submits no join")
        XCTAssertFalse(app.buttons["square-e2"].exists)
        XCTAssertFalse(app.textFields["Invite"].exists)
        try app.performAccessibilityAudit()
        attach("online-game-C48-C59-play-again-target-choice")
        app.buttons["Play"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertFalse(app.staticTexts["You lost the match"].exists)
    }

    @MainActor
    func testPendingJoinSurvivesBackOtherModeAndRelaunchThenChecksOriginalClaim() throws {
        let matched = try snapshot("join-matched")
        let app = XCUIApplication()
        let account = UUID().uuidString
        let gameFile = "home-join-\(UUID().uuidString).json"
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": gameFile,
                                 "CUTE_UITEST_ONLINE_ACCOUNT": account,
                                 "CUTE_UITEST_ONLINE_JOIN_STATUS": "503",
                                 "CUTE_UITEST_ONLINE_JOIN_REPLY": try json(joinReply(matched))]
        app.launch(); expectHome(app)
        app.staticTexts["Online play"].tap(); app.buttons["Play"].tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        back(app, swipe: true)
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: 10))
        back(app); expectHome(app)
        app.staticTexts["Pass-and-play"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        back(app)
        app.staticTexts["Online play"].tap(); app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.textFields["Invite"].exists)
        try app.performAccessibilityAudit(); attach("home-C4-C5-C8-online-game-C4-pending-join")
        app.terminate()
        app.launchEnvironment["CUTE_UITEST_ONLINE_JOIN_STATUS"] = "200"
        app.launch(); expectHome(app)
        app.staticTexts["Online play"].tap()
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["White to move"].waitForExistence(timeout: 3),
                       "A reachable pending join must not bypass the entry before Resume")
        XCUIDevice.shared.press(.home); app.activate()
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["square-e2"].exists)
        app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.textFields["Invite"].exists)
        XCTAssertGreaterThan(app.buttons["square-a8"].frame.midY, app.buttons["square-a1"].frame.midY)
        try app.performAccessibilityAudit()
    }

    @MainActor
    func testUnresolvedActionIsCheckedAfterBackThroughHomeInsteadOfBeingReplaced() throws {
        let initial = try fixtureReply("lookup-playing")
        let accepted = try fixtureReply("move-accepted")
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "home-action-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_REPLY": try json(initial),
                                 "CUTE_UITEST_ONLINE_MOVE_REPLY": try json(accepted),
                                 "CUTE_UITEST_HOLD_ACTION": "1"]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["Your move"].waitForExistence(timeout: 10))
        app.buttons["square-e2"].tap(); app.buttons["square-e4"].tap()
        XCTAssertTrue(app.staticTexts["Checking your action…"].waitForExistence(timeout: 5))
        XCTAssertEqual(app.buttons["square-e4"].label, "e4, White pawn")
        XCTAssertEqual(app.buttons["square-e4"].value as? String, "Not confirmed")
        back(app); back(app); expectHome(app)
        app.staticTexts["Online play"].tap(); app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 25))
        XCTAssertEqual(app.buttons["square-e4"].label, "e4, White pawn")
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, Empty")
        XCTAssertFalse(app.staticTexts["Last confirmed position"].exists)
        try app.performAccessibilityAudit(); attach("home-C5-online-game-C8-action-return")
    }

    private func fixtureReply(_ name: String) throws -> [String: Any] {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: name, withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        return try XCTUnwrap(fixture["response"] as? [String: Any])
    }

    private func snapshot(_ name: String) throws -> [String: Any] {
        try XCTUnwrap(try fixtureReply(name)["game"] as? [String: Any])
    }

    private func playing(id: String = "game-example", seat: String = "white") throws -> [String: Any] {
        var game = try snapshot("lookup-playing")
        game["id"] = id
        game["seat"] = seat
        game["names"] = seat == "black" ? ["white": "Grace", "black": "Ada"] : ["white": "Ada", "black": "Grace"]
        return game
    }

    private func waiting(seat: String) throws -> [String: Any] {
        var game = try snapshot("lookup-waiting")
        game["seat"] = seat
        game["names"] = seat == "black" ? ["white": NSNull(), "black": "Ada"] : ["white": "Ada", "black": NSNull()]
        return game
    }

    private func snapshot(for state: String) throws -> [String: Any] {
        switch state {
        case "waiting":
            return try waiting(seat: "white")
        case "matchOver":
            var game = try snapshot("lookup-playing")
            game["state"] = "matchOver"
            var match = try XCTUnwrap(game["match"] as? [String: Any])
            match["scoreHalfPoints"] = ["white": 0, "black": 30]
            match["result"] = ["reason": "targetReached", "winner": "black"]
            game["match"] = match
            game["result"] = ["winner": "black", "reason": "resignation", "awardHalfPoints": ["white": 0, "black": 2]]
            game["legalMoves"] = [[String: String]]()
            return game
        case "awaitingDouble":
            var game = try playing(seat: "black")
            game["state"] = "awaitingDouble"
            game["pendingDouble"] = ["offerer": "white", "responder": "black"]
            game["legalMoves"] = [[String: String]]()
            return game
        default:
            return try snapshot("lookup-playing")
        }
    }

    private func joinReply(_ game: [String: Any]) -> [String: Any] {
        ["seat": game["seat"] as? String ?? "white", "game": game]
    }

    private func json(_ object: [String: Any]) throws -> String {
        String(decoding: try JSONSerialization.data(withJSONObject: object), as: UTF8.self)
    }

    @MainActor private func expectHome(_ app: XCUIApplication) {
        XCTAssertTrue(Home(app).lockup.waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Pass-and-play"].exists)
        XCTAssertTrue(app.staticTexts["Online play"].exists)
        XCTAssertFalse(app.buttons["Resume online match"].exists)
        XCTAssertFalse(app.buttons["square-e2"].exists)
    }

    @MainActor private func back(_ app: XCUIApplication, swipe: Bool = false) {
        if swipe {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.5))
                .press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.5)))
        } else { app.navigationBars.buttons.element(boundBy: 0).tap() }
    }

    private func attach(_ name: String) {
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = name; screenshot.lifetime = .keepAlways; add(screenshot)
    }
}
