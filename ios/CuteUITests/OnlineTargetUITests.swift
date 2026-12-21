import XCTest

/// Choosing a points target before Play, waiting at the confirmed target, Play again, and match consequences at
/// each target (online-game#C4, C32, C41–C43, C48, C59–C63).
final class OnlineTargetUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    /// online-game#C59: 15, 7, 3 and 1 points in order under "First to", 15 selected. Selecting replaces without
    /// submitting; only Play submits the chosen target.
    @MainActor func testSelectingATargetReplacesWithoutSubmittingAndOnlyPlaySubmitsIt() throws {
        let waiting = try waiting(target: 7, seat: "white", name: "Ada")
        let app = launch([
            "CUTE_UITEST_ONLINE_SEED_SIGN_IN": "1",
            "CUTE_UITEST_ONLINE_JOIN_STATUS": "200",
            "CUTE_UITEST_ONLINE_JOIN_EXPECT_TARGET": "7",
            "CUTE_UITEST_ONLINE_JOIN_REPLY": try json(joinReply(waiting)),
        ])
        let choice = app.descendants(matching: .any)["targetChoice"]
        XCTAssertTrue(choice.waitForExistence(timeout: 10))
        XCTAssertEqual(choice.label, "First to", "the single-choice group is identified for screen readers")
        XCTAssertTrue(app.buttons["target-15"].isSelected, "a fresh choice starts at 15")
        for (id, label) in [("target-15", "15 points"), ("target-7", "7 points"), ("target-3", "3 points"), ("target-1", "1 point")] {
            let option = app.buttons[id]
            XCTAssertTrue(option.exists)
            XCTAssertEqual(option.label, label)
        }
        attach("online-game-C59-C63-target-choice-default-15")

        // Changing the selection replaces it and never submits a join.
        for (id, target) in [("target-7", 7), ("target-3", 3), ("target-7", 7)] {
            app.buttons[id].tap()
            XCTAssertTrue(app.buttons[id].isSelected)
            XCTAssertFalse(app.buttons["target-15"].isSelected)
            XCTAssertFalse(app.staticTexts["Checking join…"].exists, "selecting never sends a join")
            XCTAssertFalse(app.staticTexts["Waiting for an opponent"].exists)
            XCTAssertEqual(app.buttons[id].label, target == 1 ? "1 point" : "\(target) points")
            attach("online-game-C59-target-\(target)-selected")
        }

        // Only Play submits: the scripted service accepts only target 7 and confirms it in the waiting game.
        app.buttons["Play"].tap()
        XCTAssertTrue(app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertEqual(app.navigationBars.staticTexts["matchTitle"].label, "Match to 7 points")
        XCTAssertEqual(app.staticTexts["waitingExplanation"].label,
                       "We’ll keep looking for up to 24 hours, even if you leave.")
        XCTAssertFalse(app.staticTexts["You are White"].exists)
        try app.performAccessibilityAudit()
        attach("online-game-C32-C41-C63-waiting-at-7")
    }

    /// online-game#C2, C41: Play at 7 pairs immediately when someone waits at 7, opening the standard game at 0–0
    /// with the confirmed target 7 in the title.
    @MainActor func testPlayAtSevenPairsAtTheStandardOpening() throws {
        let matched = try BoardRobot.onlineFixtureGame("join-seven-matched")
        let app = launch([
            "CUTE_UITEST_ONLINE_SEED_SIGN_IN": "1",
            "CUTE_UITEST_ONLINE_JOIN_STATUS": "200",
            "CUTE_UITEST_ONLINE_JOIN_EXPECT_TARGET": "7",
            "CUTE_UITEST_ONLINE_JOIN_REPLY": try json(["seat": "black", "game": matched]),
        ])
        XCTAssertTrue(app.buttons["target-7"].waitForExistence(timeout: 10))
        app.buttons["target-7"].tap()
        app.buttons["Play"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertEqual(app.navigationBars.staticTexts["matchTitle"].label, "Match to 7 points")
        XCTAssertEqual(app.staticTexts["strip-white"].label, "Cara is White, 0 points")
        XCTAssertEqual(app.staticTexts["strip-black"].label, "You, Black, 0 points")
        XCTAssertEqual(app.descendants(matching: .any)["cube"].label, "Doubling cube at 1, free.")
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        try app.performAccessibilityAudit()
        attach("online-game-C61-C63-seven-matched-opening")
    }

    /// online-game#C59, C61: leaving Online play before Play discards the choice, Resume uses the confirmed match's
    /// target rather than the selection, and returning offers 15 again.
    @MainActor func testResumeUsesTheConfirmedTargetAndLeavingDiscardsTheSelection() throws {
        var finished = try BoardRobot.onlineFixtureGame("lookup-match-over")
        var match = try XCTUnwrap(finished["match"] as? [String: Any])
        match["target"] = 7
        finished["match"] = match
        let app = launch([
            "CUTE_UITEST_ONLINE_REPLY": try json(["game": finished]),
            "CUTE_UITEST_ONLINE_JOIN_STATUS": "200",
            "CUTE_UITEST_ONLINE_JOIN_REPLY": try json(joinReply(try waiting(target: 7, seat: "white", name: "Ada"))),
        ])
        XCTAssertTrue(app.buttons["target-15"].waitForExistence(timeout: 10))
        app.buttons["target-3"].tap()
        XCTAssertTrue(app.buttons["target-3"].isSelected)
        app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["You won by concession."].waitForExistence(timeout: 10))
        XCTAssertEqual(app.navigationBars.staticTexts["matchTitle"].label, "Match to 7 points",
                       "Resume shows the match's confirmed target, not the local selection")
        XCTAssertFalse(app.staticTexts["Waiting for an opponent"].exists, "Resume does not start a join")
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["target-15"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["target-15"].isSelected, "returning to Online play offers 15 again")
        XCTAssertFalse(app.buttons["target-3"].isSelected)

        // Leaving Online play for Home before Play discards a changed selection too.
        app.buttons["target-1"].tap()
        XCTAssertTrue(app.buttons["target-1"].isSelected)
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(Home(app).lockup.waitForExistence(timeout: 10))
        app.staticTexts["Online play"].tap()
        XCTAssertTrue(app.buttons["target-15"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["target-15"].isSelected)
        XCTAssertFalse(app.buttons["target-1"].isSelected)

        // Leaving Online play for Change name discards a changed selection too (online-game#C59).
        app.buttons["target-3"].tap()
        XCTAssertTrue(app.buttons["target-3"].isSelected)
        app.buttons["Change name"].tap()
        XCTAssertTrue(OutsideGame(app).headline("Change name").waitForExistence(timeout: 10))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["target-15"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["target-15"].isSelected)
        XCTAssertFalse(app.buttons["target-3"].isSelected)
        try app.performAccessibilityAudit()
    }

    /// online-game#C4, C60, C61: a failed save sends nothing; an unanswered join keeps its selected target through
    /// Retry, relaunch and Resume, without offering another choice.
    @MainActor func testLostJoinReplyRetriesTheOriginalTargetAndSaveFailureSendsNothing() throws {
        let waiting = try waiting(target: 7, seat: "white", name: "Ada")
        let account = UUID().uuidString
        let app = launch([
            "CUTE_UITEST_ONLINE_ACCOUNT": account,
            "CUTE_UITEST_ONLINE_SEED_SIGN_IN": "1",
            "CUTE_UITEST_ONLINE_JOIN_STATUS": "503",
            "CUTE_UITEST_ONLINE_JOIN_EXPECT_TARGET": "7",
            "CUTE_UITEST_ONLINE_JOIN_SAVE_FAIL": "1",
        ])
        XCTAssertTrue(app.buttons["target-7"].waitForExistence(timeout: 10))
        app.buttons["target-7"].tap()
        app.buttons["Play"].tap()
        XCTAssertTrue(app.staticTexts["Couldn’t confirm the latest game state."].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["Retry"].exists)
        XCTAssertFalse(app.staticTexts["Waiting for an opponent"].exists, "a join that cannot be saved is not sent")
        XCTAssertFalse(app.staticTexts["Your move"].exists)
        try app.performAccessibilityAudit()
        app.terminate()

        // Without the save failure, the same choice is saved and an unanswered join stays pending.
        let secondAccount = UUID().uuidString
        let retry = launch([
            "CUTE_UITEST_ONLINE_ACCOUNT": secondAccount,
            "CUTE_UITEST_ONLINE_SEED_SIGN_IN": "1",
            "CUTE_UITEST_ONLINE_JOIN_STATUS": "503",
            "CUTE_UITEST_ONLINE_JOIN_EXPECT_TARGET": "7",
        ])
        retry.buttons["target-7"].tap()
        retry.buttons["Play"].tap()
        XCTAssertTrue(retry.buttons["Retry"].waitForExistence(timeout: 10))
        // Back on Online play, the unresolved join offers Resume only: no target choice or second search.
        retry.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(retry.buttons["Resume online match"].waitForExistence(timeout: 10))
        XCTAssertFalse(retry.descendants(matching: .any)["targetChoice"].exists)
        XCTAssertFalse(retry.buttons["Play"].exists)
        try retry.performAccessibilityAudit()
        retry.terminate()

        // Relaunch and Resume retry the saved join with its original target 7; the reply confirms 7.
        retry.launchEnvironment["CUTE_UITEST_ONLINE_JOIN_STATUS"] = "200"
        retry.launchEnvironment["CUTE_UITEST_ONLINE_JOIN_REPLY"] = try json(joinReply(waiting))
        retry.launch()
        retry.staticTexts["Online play"].tap()
        XCTAssertTrue(retry.buttons["Resume online match"].waitForExistence(timeout: 10))
        XCTAssertFalse(retry.descendants(matching: .any)["targetChoice"].exists)
        retry.buttons["Resume online match"].tap()
        XCTAssertTrue(retry.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 10), retry.debugDescription)
        XCTAssertEqual(retry.navigationBars.staticTexts["matchTitle"].label, "Match to 7 points")
        XCTAssertEqual(retry.staticTexts["waitingExplanation"].label,
                       "We’ll keep looking for up to 24 hours, even if you leave.")
        try retry.performAccessibilityAudit()
        attach("online-game-C60-C61-retried-original-target-7")
    }

    /// online-game#C59, C63: the target choices, selection state, waiting target, explanation and Play stay readable
    /// and reachable at the largest accessibility text size.
    @MainActor func testTargetChoiceAndPlayRemainReadableAndReachableAtTheLargestText() throws {
        let app = launch(["CUTE_UITEST_ONLINE_SEED_SIGN_IN": "1"], largestText: true)
        let choice = app.descendants(matching: .any)["targetChoice"]
        XCTAssertTrue(choice.waitForExistence(timeout: 10))
        XCTAssertEqual(choice.label, "First to")
        let screen = OutsideGame(app)
        let audit = screen.columnAudit()
        try audit.pass()
        let fifteen = app.buttons["target-15"]
        XCTAssertEqual(fifteen.label, "15 points")
        XCTAssertTrue(fifteen.isSelected)
        let play = app.buttons["Play"]
        screen.scroll(to: play)
        XCTAssertTrue(play.isHittable, "the column scrolls to Play")
        try audit.pass()
        try audit.requireComplete()
        attach("online-game-C63-target-choice-largest-text")
        // Changing the selection at the largest text keeps the selected state and still submits nothing.
        screen.scroll(to: app.buttons["target-1"])
        app.buttons["target-1"].tap()
        XCTAssertTrue(app.buttons["target-1"].isSelected)
        XCTAssertEqual(app.buttons["target-1"].label, "1 point")
        XCTAssertFalse(app.buttons["target-15"].isSelected)
        screen.scroll(to: play)
        XCTAssertTrue(play.isHittable)
        try audit.pass()
        try audit.requireComplete()
        attach("online-game-C59-C63-target-1-selected-largest-text")
    }

    /// online-game#C42, C62: the confirmed target is in the title with point units, and outcomes at target 1 and 7
    /// show totals, half points, awards beyond the target and consequences from the actual target.
    @MainActor func testTargetsAppearInTitleTotalsAndConsequences() throws {
        // One-point match drawn at stake 1 from 0–0: between games at ½–½, not over.
        var halfDraw = try BoardRobot.onlineFixtureGame("lookup-between-games")
        var halfMatch = try XCTUnwrap(halfDraw["match"] as? [String: Any])
        halfMatch["target"] = 1
        halfMatch["scoreHalfPoints"] = ["white": 1, "black": 1]
        halfMatch["ready"] = ["white": false, "black": false]
        halfMatch["result"] = NSNull()
        halfDraw["match"] = halfMatch
        halfDraw["result"] = ["winner": NSNull(), "reason": "agreedDraw", "awardHalfPoints": ["white": 1, "black": 1]]
        halfDraw["state"] = "betweenGames"
        let board = BoardRobot()
        try board.launchOnline(halfDraw)
        board.expectStatus("Game over. Draw: half a point each. Draw agreed. Grace not ready, Ada not ready.")
        XCTAssertEqual(board.app.navigationBars.staticTexts["matchTitle"].label, "Match to 1 point")
        board.expectLabel(of: board.strip("white"), "You, White, half a point", "your strip")
        board.expectLabel(of: board.strip("black"), "Grace is Black, half a point", "the opponent's strip")
        XCTAssertTrue(board.app.buttons["Next game"].exists)
        board.attachScreenshot(named: "online-game-C62-target-one-half-draw", to: self)
        try board.auditAccessibility()

        // One-point match drawn at stake 2 from 0–0: over at 1–1, with Play again and no Next game.
        var over = try BoardRobot.onlineFixtureGame("lookup-playing")
        var overMatch = try XCTUnwrap(over["match"] as? [String: Any])
        overMatch["target"] = 1
        overMatch["scoreHalfPoints"] = ["white": 2, "black": 2]
        overMatch["ready"] = NSNull()
        overMatch["result"] = ["winner": NSNull(), "reason": "targetReached"]
        over["match"] = overMatch
        over["state"] = "matchOver"
        over["result"] = ["winner": NSNull(), "reason": "agreedDraw", "awardHalfPoints": ["white": 2, "black": 2]]
        over["legalMoves"] = [[String: String]]()
        try board.launchOnline(over)
        board.expectStatus("Game over. Match drawn. Draw agreed.")
        XCTAssertEqual(board.app.navigationBars.staticTexts["matchTitle"].label, "Match to 1 point")
        board.expectLabel(of: board.strip("white"), "You, White, 1 point", "your strip")
        board.expectLabel(of: board.strip("black"), "Grace is Black, 1 point", "the opponent's strip")
        XCTAssertTrue(board.app.buttons["Play again"].exists)
        XCTAssertFalse(board.app.buttons["Next game"].exists)
        board.attachScreenshot(named: "online-game-C62-target-one-match-over", to: self)
        try board.auditAccessibility()

        // At target 1, losing a point at stake 1 loses the match too; the confirmed target 7 shows in the title.
        var atOne = try BoardRobot.onlineGame()
        var atOneMatch = try XCTUnwrap(atOne["match"] as? [String: Any])
        atOneMatch["target"] = 1
        atOne["match"] = atOneMatch
        try board.launchOnline(atOne)
        XCTAssertEqual(board.app.navigationBars.staticTexts["matchTitle"].label, "Match to 1 point")
        board.reveal([board.resign])
        board.resign.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))
        board.expectLabel(of: board.confirmation.staticTexts["consequence"], "Black wins 1 point and the match.",
                          "consequence")
        board.attachScreenshot(named: "online-game-C62-target-one-resign-consequence", to: self)
        board.keepPlaying()
        try board.auditAccessibility()

        var atSeven = try BoardRobot.onlineGame()
        var sevenMatch = try XCTUnwrap(atSeven["match"] as? [String: Any])
        sevenMatch["target"] = 7
        atSeven["match"] = sevenMatch
        try board.launchOnline(atSeven)
        XCTAssertEqual(board.app.navigationBars.staticTexts["matchTitle"].label, "Match to 7 points")
        board.attachScreenshot(named: "online-game-C62-C63-target-seven-title", to: self)
        try board.auditAccessibility()
    }

    /// online-game#C34: with a real transport pointed at an unreachable local service, the entry explains the outage,
    /// offers Retry, and offers neither Play nor the target choice.
    @MainActor func testUnreachableServiceExplainsOutageWithoutOfferingPlay() throws {
        let app = launch([
            "CUTE_UITEST_ONLINE_ENDPOINT": "https://127.0.0.1:9",
            "CUTE_UITEST_SERVICE_PLAYER_TOKEN": "unreachable-player-token",
            "CUTE_UITEST_SERVICE_PLAYER_NAME": "Ada",
        ])
        XCTAssertTrue(app.staticTexts["Couldn’t reach the online game service."].waitForExistence(timeout: 20),
                      app.debugDescription)
        XCTAssertTrue(app.buttons["Retry"].exists)
        XCTAssertFalse(app.buttons["Play"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["targetChoice"].exists)
        XCTAssertFalse(app.buttons["Resume online match"].exists)
        try app.performAccessibilityAudit()
        attach("online-game-C34-C59-real-unreachable-no-choice")
    }

    /// Opt-in, against an isolated local HTTPS service from this worktree and a proxy that drops Ada's first
    /// committed join reply (see ios/ONLINE-CHECKPOINT.md and docs/testing.md): choosing 7, losing the committed
    /// reply, retrying with the original target, waiting at 7, Grace joining at 7, the board, concession and Play
    /// again returning to a fresh 15 choice without joining.
    @MainActor func testRealServiceTargetChoiceLostReplyWaitingBoardAndPlayAgain() async throws {
        let env = ProcessInfo.processInfo.environment
        guard let endpoint = env["CUTE_TARGET_ENDPOINT"], let service = env["CUTE_TARGET_SERVICE_ENDPOINT"],
              let adaToken = env["CUTE_TARGET_ADA"], let graceToken = env["CUTE_TARGET_GRACE"] else {
            throw XCTSkip("Supply the isolated HTTPS target service, lost-reply proxy and two confirmed test Players")
        }
        let ada = ServicePlayer(name: "Ada", token: adaToken)
        let grace = ServicePlayer(name: "Grace", token: graceToken)
        let peer = ServicePeer(endpoint: try XCTUnwrap(URL(string: service)))
        let scenario = ServiceScenario(endpoint: endpoint, name: "cute-205-target")
        scenario.launch(as: ada)
        let app = scenario.app
        XCTAssertTrue(app.buttons["target-7"].waitForExistence(timeout: 20), app.debugDescription)
        XCTAssertTrue(app.buttons["target-15"].isSelected)
        app.buttons["target-7"].tap()
        app.buttons["Play"].tap()
        // The proxy drops the service's committed join reply: nothing is shown as waiting or joined.
        XCTAssertTrue(app.staticTexts["Couldn’t confirm the latest game state."].waitForExistence(timeout: 20),
                      app.debugDescription)
        XCTAssertTrue(app.buttons["Retry"].exists)
        XCTAssertFalse(app.staticTexts["Waiting for an opponent"].exists)
        try app.performAccessibilityAudit()
        attach("online-game-C60-C61-real-lost-join-reply")
        // Retry sends the identical saved join and target and confirms the waiting game at 7.
        app.buttons["Retry"].tap()
        XCTAssertTrue(app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 20), app.debugDescription)
        XCTAssertEqual(app.navigationBars.staticTexts["matchTitle"].label, "Match to 7 points")
        XCTAssertEqual(app.staticTexts["waitingExplanation"].label,
                       "We’ll keep looking for up to 24 hours, even if you leave.")
        XCTAssertFalse(app.staticTexts["You are White"].exists)
        XCTAssertFalse(app.staticTexts["You are Black"].exists)
        attach("online-game-C60-C61-C63-real-waiting-at-7")
        // Let the waiting screen's next read confirm the recovered Seat through the proxy.
        try await Task.sleep(for: .seconds(2.5))

        // Grace joins at 7 on the service directly; Ada's phone opens the confirmed board at the standard opening.
        let joined = try await peer.join(grace, target: 7)
        XCTAssertEqual(joined.match.target, 7)
        XCTAssertEqual(joined.state, "playing")
        let adaSeat = joined.seat == "white" ? "black" : "white"
        let adaSide = ServiceScenario.side(adaSeat), graceSide = ServiceScenario.side(joined.seat)
        XCTAssertTrue(app.staticTexts["status"].waitForExistence(timeout: 20), app.debugDescription)
        scenario.waitTurn("White", own: adaSide)
        XCTAssertEqual(app.navigationBars.staticTexts["matchTitle"].label, "Match to 7 points")
        scenario.expectStrips(own: adaSide, ownTotal: "0 points", opponent: "Grace", opponentTotal: "0 points")
        XCTAssertEqual(app.descendants(matching: .any)["cube"].label, "Doubling cube at 1, free.")
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        try app.performAccessibilityAudit()
        attach("online-game-C61-C63-real-seven-opening")

        // Ada concedes the match through More; the target 7 result stays on both sides.
        scenario.reveal(app.buttons["More"])
        app.buttons["More"].tap()
        let leave = app.buttons["Leave match"]
        XCTAssertTrue(leave.waitForExistence(timeout: 10))
        leave.tap()
        let confirmation = app.descendants(matching: .any)["confirmation"]
        XCTAssertTrue(confirmation.waitForExistence(timeout: 10))
        scenario.reveal(confirmation.buttons["Leave match"])
        confirmation.buttons["Leave match"].tap()
        let conceded = app.staticTexts["You conceded the match"]
        XCTAssertTrue(conceded.waitForExistence(timeout: 20), app.debugDescription)
        XCTAssertEqual(app.navigationBars.staticTexts["matchTitle"].label, "Match to 7 points")
        let graceAfter = try await peer.current(grace)
        XCTAssertEqual(graceAfter.state, "matchOver")
        XCTAssertEqual(graceAfter.match.result?.reason, "concession")
        XCTAssertEqual(graceAfter.match.target, 7)
        attach("online-game-C61-C62-real-seven-concession")

        // Play again returns to Online play with 15 selected and no join submitted.
        let again = app.buttons["Play again"]
        XCTAssertTrue(again.waitForExistence(timeout: 10))
        scenario.reveal(again)
        again.tap()
        XCTAssertTrue(app.descendants(matching: .any)["targetChoice"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["target-15"].isSelected)
        XCTAssertTrue(app.buttons["Play"].exists)
        XCTAssertFalse(app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 3))
        try app.performAccessibilityAudit()
        attach("online-game-C59-C61-real-play-again-fresh-15")
    }

    // MARK: Helpers

    @MainActor private func launch(_ environment: [String: String], largestText: Bool = false) -> XCUIApplication {
        let app = XCUIApplication()
        var environment = environment
        environment["CUTE_UITEST_GAME_FILE"] = "target-\(UUID().uuidString).json"
        if environment["CUTE_UITEST_ONLINE_ACCOUNT"] == nil {
            environment["CUTE_UITEST_ONLINE_ACCOUNT"] = UUID().uuidString
        }
        app.launchEnvironment = environment
        if largestText {
            app.launchArguments = StackedLayoutUITests.largestText
        }
        app.launch()
        XCTAssertTrue(Home(app).online.waitForExistence(timeout: 10))
        Home(app).online.tap()
        return app
    }

    @MainActor private func waiting(target: Int, seat: String, name: String) throws -> [String: Any] {
        var game = try BoardRobot.onlineFixtureGame("lookup-waiting")
        game["seat"] = seat
        let names: [String: Any] = ["white": seat == "white" ? name : NSNull(), "black": seat == "black" ? name : NSNull()]
        game["names"] = names
        var match = try XCTUnwrap(game["match"] as? [String: Any])
        match["target"] = target
        game["match"] = match
        return game
    }

    private func joinReply(_ game: [String: Any]) -> [String: Any] {
        ["seat": game["seat"] as? String ?? "white", "game": game]
    }

    private func json(_ object: [String: Any]) throws -> String {
        String(decoding: try JSONSerialization.data(withJSONObject: object), as: UTF8.self)
    }

    @MainActor private func attach(_ name: String) {
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = name; screenshot.lifetime = .keepAlways; add(screenshot)
    }
}
