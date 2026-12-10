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
        app.buttons["Join game"].tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.textFields["Invite"].exists)
        try app.performAccessibilityAudit()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["Resume online game"].waitForExistence(timeout: 10))
    }

    @MainActor func testExpiredPendingJoinExplainsExpiryAndAllowsJoiningAgain() throws {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "expired-join-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_JOIN_STATUS": "503"]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Join game"].tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        app.terminate()
        app.launchEnvironment["CUTE_UITEST_ONLINE_JOIN_STATUS"] = "410"
        app.launchEnvironment["CUTE_UITEST_ONLINE_GAME_REMOVED"] = "expired"
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["Your waiting game expired."].waitForExistence(timeout: 10))
        try app.performAccessibilityAudit()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["Join game"].waitForExistence(timeout: 10))
    }

    @MainActor func testSuccessfulJoinShowsWaitingAndAssignedColour() throws {
        var reply = try initialReply()
        reply["seat"] = "black"
        var game = try XCTUnwrap(reply["game"] as? [String: Any])
        game["state"] = "waiting"
        game["legalMoves"] = []
        reply["game"] = game
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "waiting-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_JOIN_STATUS": "200",
                                 "CUTE_UITEST_ONLINE_JOIN_REPLY": try json(reply)]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Join game"].tap()
        XCTAssertTrue(app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["You are Black"].exists)
        XCTAssertGreaterThan(app.buttons["square-a8"].frame.midY, app.buttons["square-a1"].frame.midY)
        try app.performAccessibilityAudit()
    }

    @MainActor
    func testWaitingLiveFinalAndPendingDoubleKeepTheirSeatThroughHomeAndFreshLaunch() throws {
        for state in ["waiting", "playing", "finished", "awaitingDouble"] {
            var reply = try initialReply()
            var game = try XCTUnwrap(reply["game"] as? [String: Any])
            game["state"] = state
            if state == "waiting" {
                game["fen"] = NSNull(); game["inCheck"] = NSNull(); game["legalMoves"] = []
            } else if state == "finished" {
                game["result"] = ["winner": "black", "reason": "resignation", "awardHalfPoints": ["white": 0, "black": 2]]
                game["legalMoves"] = []
            } else if state == "awaitingDouble" {
                reply["seat"] = "black"
                game["pendingDouble"] = ["offerer": "white", "responder": "black"]
                game["legalMoves"] = []
            }
            reply["game"] = game
            let app = XCUIApplication()
            app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "home-online-\(UUID().uuidString).json",
                                     "CUTE_UITEST_ONLINE_REPLY": try json(reply)]
            app.launch()
            expectHome(app)
            app.staticTexts["Online play"].tap()
            XCTAssertTrue(app.buttons["Resume online game"].waitForExistence(timeout: 10))
            XCTAssertFalse(app.textFields["Invite"].exists)
            XCTAssertFalse(app.buttons["square-e2"].exists)
            app.buttons["Resume online game"].tap()
            let status = state == "waiting" ? "Waiting for Black" : state == "finished" ? "Black wins · Resignation" : state == "awaitingDouble" ? "Black, answer the double" : "White to move"
            XCTAssertTrue(app.staticTexts[status].waitForExistence(timeout: 10))
            XCUIDevice.shared.press(.home); app.activate()
            XCTAssertTrue(app.staticTexts[status].waitForExistence(timeout: 10))
            try app.performAccessibilityAudit()
            attach("home-C1-C4-C5-online-game-C12-\(state)")
            back(app, swipe: true)
            XCTAssertTrue(app.buttons["Resume online game"].waitForExistence(timeout: 10))
            XCTAssertFalse(app.staticTexts["Cute"].exists, "Board Back goes one level, not directly Home")
            back(app)
            expectHome(app)
            app.staticTexts["Pass-and-play"].tap()
            XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
            XCTAssertFalse(app.buttons["Take"].exists)
            back(app)
            app.terminate(); app.launch()
            expectHome(app)
            app.staticTexts["Online play"].tap()
            app.buttons["Resume online game"].tap()
            XCTAssertTrue(app.staticTexts[status].waitForExistence(timeout: 10))
            if state == "awaitingDouble" {
                XCTAssertTrue(app.buttons["Take"].exists); XCTAssertTrue(app.buttons["Decline"].exists)
                XCTAssertFalse(app.buttons["Resign"].exists)
                XCTAssertGreaterThan(app.buttons["square-a8"].frame.midY, app.buttons["square-a1"].frame.midY)
            }
            if state == "finished" {
                XCTAssertTrue(app.staticTexts["Black earns 1 point."].exists)
                XCTAssertFalse(app.buttons["Resign"].exists)
            }
            try app.performAccessibilityAudit()
            app.terminate()
        }
    }

    @MainActor
    func testPendingJoinSurvivesBackOtherModeAndRelaunchThenChecksOriginalClaim() throws {
        var reply = try initialReply(); reply["seat"] = "black"
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "home-join-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_JOIN_STATUS": "503",
                                 "CUTE_UITEST_ONLINE_INVITE": "test-only-invite",
                                 "CUTE_UITEST_ONLINE_JOIN_REPLY": try json(reply)]
        app.launch(); expectHome(app)
        app.staticTexts["Online play"].tap(); app.buttons["Join game"].tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        back(app, swipe: true)
        XCTAssertTrue(app.buttons["Resume online game"].waitForExistence(timeout: 10))
        back(app); expectHome(app)
        app.staticTexts["Pass-and-play"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        back(app)
        app.staticTexts["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.textFields["Invite"].exists)
        try app.performAccessibilityAudit(); attach("home-C4-C5-C8-online-game-C4-pending-join")
        app.terminate(); app.launchEnvironment["CUTE_UITEST_ONLINE_JOIN_STATUS"] = "200"
        app.launchEnvironment.removeValue(forKey: "CUTE_UITEST_ONLINE_INVITE")
        app.launch(); expectHome(app)
        app.staticTexts["Online play"].tap()
        XCTAssertTrue(app.buttons["Resume online game"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["White to move"].waitForExistence(timeout: 3),
                       "A reachable pending join must not bypass the entry before Resume")
        XCUIDevice.shared.press(.home); app.activate()
        XCTAssertTrue(app.buttons["Resume online game"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["square-e2"].exists)
        app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.textFields["Invite"].exists)
        XCTAssertGreaterThan(app.buttons["square-a8"].frame.midY, app.buttons["square-a1"].frame.midY)
        try app.performAccessibilityAudit()
    }

    @MainActor
    func testUnresolvedActionIsCheckedAfterBackThroughHomeInsteadOfBeingReplaced() throws {
        let reply = try initialReply()
        var game = try XCTUnwrap(reply["game"] as? [String: Any])
        game["revision"] = 1
        game["fen"] = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1"
        game["legalMoves"] = []
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "home-action-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_REPLY": try json(reply),
                                 "CUTE_UITEST_ONLINE_MOVE_REPLY": try json(["seat": "white", "acceptedRevision": 1, "game": game]),
                                 "CUTE_UITEST_HOLD_ACTION": "1"]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        app.buttons["square-e2"].tap(); app.buttons["square-e4"].tap()
        XCTAssertTrue(app.staticTexts["Checking your action…"].waitForExistence(timeout: 5))
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        back(app); back(app); expectHome(app)
        app.staticTexts["Online play"].tap(); app.buttons["Resume online game"].tap()
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 25))
        XCTAssertEqual(app.buttons["square-e4"].label, "e4, White pawn")
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, Empty")
        XCTAssertFalse(app.staticTexts["Last confirmed position"].exists)
        try app.performAccessibilityAudit(); attach("home-C5-online-game-C8-action-return")
    }

    private func initialReply() throws -> [String: Any] {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "preassigned-seat", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        return try XCTUnwrap(fixture["response"] as? [String: Any])
    }

    private func json(_ object: [String: Any]) throws -> String {
        String(decoding: try JSONSerialization.data(withJSONObject: object), as: UTF8.self)
    }

    @MainActor private func expectHome(_ app: XCUIApplication) {
        XCTAssertTrue(app.staticTexts["Cute"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Pass-and-play"].exists)
        XCTAssertTrue(app.staticTexts["Online play"].exists)
        XCTAssertFalse(app.buttons["Resume online game"].exists)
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
