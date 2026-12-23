import XCTest

/// An online match on the redesigned board (online-game#C41–C50): each Player's total on their strip and the target
/// in the title, readiness between games, Next game, Resign and Leave match asking first over the board, and Play
/// again at match over returning to the target choice. Ported from main's match checks onto the game screen.
final class OnlineMatchUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    @MainActor func testBothPlayersAreNotReadyOnTheFinishedBoardAndAfterReopening() throws {
        let board = BoardRobot()
        let game = try BoardRobot.onlineFixtureGame("lookup-between-games")
        try board.launchOnline(game)
        board.expectStatus("Game over. You win 1 point. Automatic double: you continued, Black stopped. "
                           + "Grace not ready, Ada not ready.")
        XCTAssertTrue(board.app.staticTexts["Grace not ready · Ada not ready"].exists, "Readiness as one caption")
        XCTAssertEqual(board.app.navigationBars.staticTexts["matchTitle"].label, "Match to 15 points")
        board.expectLabel(of: board.strip("white"), "You, White, 1 point", "your strip")
        board.expectLabel(of: board.strip("black"), "Grace is Black, 0 points", "the opponent's strip")
        let next = board.app.buttons["Next game"]
        XCTAssertTrue(next.exists && next.isEnabled)
        XCTAssertTrue(board.app.buttons["Leave match"].exists, "Leave match beside Next game")
        XCTAssertFalse(board.app.buttons["Resign"].isEnabled)
        XCTAssertFalse(board.app.buttons["Offer draw"].isEnabled)
        board.attachScreenshot(named: "online-game-C44-both-not-ready", to: self)
        try board.auditAccessibility()

        board.app.launchArguments = StackedLayoutUITests.largestText
        try board.launchOnline(game)
        board.expectStatus("Game over. You win 1 point. Automatic double: you continued, Black stopped. "
                           + "Grace not ready, Ada not ready.")
        // On a short phone the band is taller than the screen at this size: a person scrolls through it.
        board.reveal([board.app.staticTexts["You win 1 point"]])
        board.reveal([board.app.staticTexts["Grace not ready · Ada not ready"]])
        board.reveal([next])
        XCTAssertTrue(next.isHittable)
        board.attachScreenshot(named: "online-game-C44-largest-reopened-both-not-ready", to: self)
        try board.auditAccessibility()
    }

    @MainActor func testOwnHalfPointAndConfirmedReadinessStayOnTheFinishedBoard() throws {
        var game = try BoardRobot.onlineFixtureGame("next-game-ready")
        game["result"] = ["winner": NSNull(), "reason": "bothStopped", "awardHalfPoints": ["white": 1, "black": 1]]
        var outcome = try XCTUnwrap(game["automaticOutcome"] as? [String: Any])
        outcome["choices"] = ["white": "stop", "black": "stop"]
        outcome["outcome"] = "bothStopped"
        game["automaticOutcome"] = outcome
        var match = try XCTUnwrap(game["match"] as? [String: Any])
        match["scoreHalfPoints"] = ["white": 1, "black": 9]
        game["match"] = match
        let board = BoardRobot()
        for _ in 0..<2 {
            // Again after reopening: the confirmed readiness is the service's, not this phone's.
            try board.launchOnline(game)
            board.expectStatus("Game over. Waiting for your opponent. Automatic double: you both stopped. "
                               + "Grace not ready, Ada ready.")
            board.expectLabel(of: board.strip("white"), "You, White, half a point", "your strip")
            board.expectLabel(of: board.strip("black"), "Grace is Black, 4 and a half points", "the opponent's strip")
            XCTAssertFalse(board.app.buttons["Next game"].exists, "Next game goes once you're ready")
            XCTAssertTrue(board.app.buttons["Leave match"].exists)
            XCTAssertFalse(board.app.buttons["Play again"].exists)
            XCTAssertFalse(board.app.buttons["Resign"].isEnabled)
            try board.auditAccessibility()
        }
        board.attachScreenshot(named: "online-game-C42-C44-reopened-own-ready", to: self)
    }

    @MainActor func testLargestTextNextGameStartsAndResignConfirmationCanBeCancelled() throws {
        var finished = try BoardRobot.onlineFixtureGame("next-game-ready")
        finished["seat"] = "black" // Grace sees Ada already ready, and can start the next game.
        finished["names"] = ["white": "Ada Augusta Lovelace", "black": "Grace Murray Hopper"]
        var started = try BoardRobot.onlineFixtureGame("next-game-started")
        started["names"] = ["white": "Grace Murray Hopper", "black": "Ada Augusta Lovelace"]
        let board = BoardRobot()
        board.app.launchArguments = StackedLayoutUITests.largestText
        try board.launchOnline(finished, action: started)
        board.expectStatus("Game over. White wins 1 point. Automatic double: you stopped, White continued. "
                           + "Ada Augusta Lovelace ready, Grace Murray Hopper not ready.")
        let next = board.app.buttons["Next game"]
        // With these names the band can be taller than the screen at this size: a person scrolls through it.
        board.reveal([board.app.staticTexts["White wins 1 point"]])
        board.reveal([board.app.staticTexts["Ada Augusta Lovelace ready · Grace Murray Hopper not ready"]])
        board.reveal([next])
        XCTAssertTrue(next.isHittable)
        board.attachScreenshot(named: "online-game-C44-largest-opponent-ready", to: self)
        try board.auditAccessibility()
        board.reveal([next])
        next.tap()
        board.expectStatus("Your move.")
        XCTAssertFalse(next.exists)
        board.expectLabel(of: board.strip("white"), "You, White, 0 points", "your strip after the colours swap")
        board.expectLabel(of: board.strip("black"), "Ada Augusta Lovelace is Black, 1 point", "the opponent's strip")
        XCTAssertTrue(board.isAtBottom("White"))
        board.attachScreenshot(named: "largest-8.6-next-game-colours-swapped", to: self)

        board.reveal([board.resign])
        board.resign.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))
        XCTAssertTrue(board.confirmation.staticTexts["Resign as White?"].exists)
        board.expectLabel(of: board.confirmation.staticTexts["consequence"], "Black wins 1 point and the game.",
                          "consequence")
        board.attachScreenshot(named: "online-game-C46-largest-resign-confirmation", to: self)
        board.keepPlaying()
        board.expectStatus("Your move.")
    }

    @MainActor func testLargestTextLeaveMatchCanBeCancelledAndConfirmed() throws {
        var game = try BoardRobot.onlineFixtureGame("next-game-started")
        game["seat"] = "black" // Ada can leave even though Grace has the turn.
        let board = BoardRobot()
        board.app.launchArguments = StackedLayoutUITests.largestText
        try board.launchOnline(game, environment: [
            "CUTE_UITEST_ONLINE_ACTION_REPLIES": try Self.json(["leaveMatch": Self.accepted(
                BoardRobot.onlineFixtureGame("leave-match"))]),
        ])
        board.expectStatus("White to move.")
        board.reveal([board.moreButton])
        board.moreButton.tap()
        let leave = board.app.buttons["Leave match"]
        XCTAssertTrue(leave.waitForExistence(timeout: BoardRobot.settleTimeout))
        XCTAssertTrue(board.app.staticTexts["This match"].exists)
        board.attachScreenshot(named: "online-game-C37-C47-largest-more-leave-match", to: self)
        try board.auditAccessibility()
        leave.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout), "asks first, over the board")
        XCTAssertTrue(board.confirmation.staticTexts["Leave this match?"].exists)
        board.expectLabel(of: board.confirmation.staticTexts["consequence"],
                          "You will lose the match. No points are awarded for an unfinished game.", "consequence")
        board.attachScreenshot(named: "online-game-C47-largest-leave-confirmation", to: self)
        try board.auditAccessibility()
        board.reveal([board.confirmation.buttons["Keep playing"]])
        board.keepPlaying()
        board.expectStatus("White to move.")

        board.reveal([board.moreButton])
        board.moreButton.tap()
        XCTAssertTrue(leave.waitForExistence(timeout: BoardRobot.settleTimeout))
        leave.tap()
        board.reveal([board.confirmation.buttons["Leave match"]])
        board.confirm()
        board.expectStatus("You conceded the match.")
        board.reveal([board.app.buttons["Play again"]])
        XCTAssertTrue(board.app.buttons["Play again"].exists)
        XCTAssertTrue(board.app.buttons["Home"].exists)
        board.reveal([board.moreButton])
        board.moreButton.tap()
        XCTAssertTrue(board.more.waitForExistence(timeout: BoardRobot.settleTimeout))
        XCTAssertFalse(leave.exists, "No Leave match once the match is over")
        board.closeMore()
    }

    /// Offline, game actions pause (online-game#C38), so confirming then would do nothing.
    @MainActor func testLosingTheConnectionClosesTheLeaveMatchConfirmationWithoutLeaving() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(), afterLookups: 5,
                               environment: ["CUTE_UITEST_ONLINE_POLL_REPLY": "offline"])
        board.expectStatus("Your move.")
        askToLeaveMatch(board)
        board.expectStatus("Your move.")
        XCTAssertTrue(board.confirmation.waitForNonExistence(timeout: 30))
        board.expectStatus("Last confirmed position. Couldn’t confirm the latest game state.")
        XCTAssertTrue(board.app.buttons["Retry"].exists)
        board.attachScreenshot(named: "online-game-C38-offline-closes-the-leave-match-confirmation", to: self)
    }

    @MainActor func testAMoveADrawOfferOrItsAnswerLeavesTheLeaveMatchConfirmationOpen() throws {
        let waiting = try BoardRobot.onlineGame(seat: "black", ["legalMoves": [[String: String]]()])
        for (before, arriving, status) in [
            (waiting,
             try BoardRobot.onlineFixtureGame("move-accepted", ["seat": "black", "legalMoves": [["from": "e7", "to": "e5"]]]),
             "Your move. Clocks start after your first move."),
            (waiting,
             try BoardRobot.onlineFixtureGame("draw-recipient-read"),
             "White offered a draw. White to move. Answer now, or wait for your move."),
            (try BoardRobot.onlineFixtureGame("draw-offered-by-black"),
             try BoardRobot.onlineFixtureGame("draw-offered-by-black", ["revision": 6, "pendingDraw": NSNull(), "drawDeclined": true]),
             "Your move. Draw declined. You can offer again on your next turn."),
        ] {
            let board = BoardRobot()
            try board.launchOnline(before, poll: arriving, afterLookups: 5)
            askToLeaveMatch(board)
            XCTAssertNotEqual(board.app.staticTexts["status"].label, status, "It arrives behind the confirmation")
            let arrived = board.app.staticTexts.matching(NSPredicate(format: "identifier == 'status' AND label == %@", status))
            XCTAssertTrue(arrived.firstMatch.waitForExistence(timeout: 30), status)
            Thread.sleep(forTimeInterval: 1)
            XCTAssertTrue(board.confirmation.exists, "\(status) left the confirmation open")
        }
    }

    @MainActor func testLargestTextPlayAgainReturnsToTargetChoiceWithoutJoining() throws {
        var waiting = try BoardRobot.onlineFixtureGame("join-waiting")
        waiting["id"] = UUID().uuidString
        var match = try XCTUnwrap(waiting["match"] as? [String: Any])
        match["id"] = UUID().uuidString
        waiting["match"] = match
        let board = BoardRobot()
        board.app.launchArguments = StackedLayoutUITests.largestText
        try board.launchOnline(BoardRobot.onlineFixtureGame("lookup-match-over"), environment: [
            "CUTE_UITEST_ONLINE_JOIN_STATUS": "200",
            "CUTE_UITEST_ONLINE_JOIN_REPLY": try Self.json(["seat": "white", "game": waiting]),
        ])
        board.expectStatus("You won by concession.")
        let again = board.app.buttons["Play again"]
        board.reveal([board.app.staticTexts["status"]])
        board.reveal([again])
        XCTAssertTrue(again.isHittable)
        board.attachScreenshot(named: "online-game-C48-largest-play-again", to: self)
        try board.auditAccessibility()
        board.reveal([again])
        again.tap()
        // Play again returns to Online play's target choice with 15 selected and no join submitted.
        XCTAssertTrue(board.app.descendants(matching: .any)["targetChoice"].waitForExistence(timeout: BoardRobot.settleTimeout))
        let fifteen = board.app.buttons["target-15"]
        board.reveal([fifteen])
        XCTAssertTrue(fifteen.isSelected, "Play again returns with 15 selected")
        let play = board.app.buttons["Play"]
        board.reveal([play])
        XCTAssertTrue(play.isHittable)
        XCTAssertFalse(board.app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 2),
                       "Play again submits no join")
        board.attachScreenshot(named: "online-game-C48-C59-largest-target-choice", to: self)
        play.tap()
        XCTAssertTrue(board.app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: BoardRobot.settleTimeout))
        XCTAssertFalse(board.strip("white").exists)
    }

    // MARK: A real service

    /// Opt-in, against a disposable HTTPS service behind a proxy that loses Ada's first readiness reply (see
    /// ios/ONLINE-CHECKPOINT.md, Online match device checks): resignation, readiness across a restart, colours
    /// swapping, a concession during a double, rejoining, and a match reaching its target.
    @MainActor func testRealServiceResignationReadinessRestartAndConcessionRequeue() async throws {
        let env = ProcessInfo.processInfo.environment
        guard let endpoint = env["CUTE_MATCH_ENDPOINT"], let peerEndpoint = env["CUTE_MATCH_PEER_ENDPOINT"],
              let adaToken = env["CUTE_MATCH_ADA"], let graceToken = env["CUTE_MATCH_GRACE"] else {
            throw XCTSkip("Supply the disposable HTTPS match service and two confirmed test Players")
        }
        let ada = ServicePlayer(name: "Ada", token: adaToken)
        let grace = ServicePlayer(name: "Grace", token: graceToken)
        let peer = ServicePeer(endpoint: try XCTUnwrap(URL(string: peerEndpoint)))
        let phone = ServiceScenario(endpoint: endpoint, name: "real-match")
        let board = phone.board, app = phone.app

        phone.launch(as: ada)
        let join = app.buttons["Play"]
        XCTAssertTrue(join.waitForExistence(timeout: 10))
        join.tap()
        XCTAssertTrue(app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 10))
        let first = try await peer.join(grace)
        let adaWasWhite = first.seat == "black"
        let adaFirst = adaWasWhite ? "White" : "Black", graceFirst = adaWasWhite ? "Black" : "White"
        phone.waitTurn("White", own: adaFirst)
        phone.expectStrips(own: adaFirst, ownTotal: "0 points", opponent: "Grace", opponentTotal: "0 points")
        XCTAssertEqual(app.navigationBars.staticTexts["matchTitle"].label, "Match to 15 points")
        board.expectCube("Doubling cube at 1, free.")
        board.expectSquare("e2", "e2, White pawn")
        try board.auditAccessibility()
        phone.capture("online-game-C41-C42-real-opening", to: self)

        // White resigns, after first keeping playing.
        if !adaWasWhite { phone.launch(as: grace); phone.resume() }
        phone.waitTurn("White", own: "White")
        phone.reveal(board.resign)
        board.resign.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: 5))
        XCTAssertTrue(board.confirmation.staticTexts["Resign as White?"].exists)
        board.keepPlaying()
        phone.waitTurn("White", own: "White")
        board.resign.tap()
        board.confirm()
        phone.waitStatus(containing: "Game over. Black wins 1 point.")
        phone.expectStrips(own: "White", ownTotal: "0 points", opponent: adaWasWhite ? "Grace" : "Ada",
                           opponentTotal: "1 point")
        XCTAssertFalse(board.resign.isEnabled)
        XCTAssertFalse(app.buttons["Play again"].exists)
        try board.auditAccessibility()
        phone.capture("online-game-C43-C46-real-game-result", to: self)

        // The proxy loses Ada's first readiness reply after the service saves it and restarts the same store.
        // No retry can confirm that readiness until Grace has also chosen and a new game is available.
        if !adaWasWhite { phone.launch(as: ada); phone.resume() }
        let next = app.buttons["Next game"]
        phone.reveal(next)
        next.tap()
        phone.waitStatus(containing: "Couldn’t confirm the latest game state.")
        phone.waitStatus(containing: "Last confirmed position")
        XCTAssertFalse(phone.status.label.contains("Ada ready"))
        XCTAssertFalse(next.exists)
        try board.auditAccessibility()
        phone.capture("online-game-C49-real-readiness-unconfirmed", to: self)

        phone.launch(as: grace); phone.resume()
        phone.waitStatus(containing: "Ada ready")
        board.expectSquare("e2", "e2, White pawn")
        XCTAssertFalse(board.resign.isEnabled)
        try board.auditAccessibility()
        phone.capture("online-game-C44-C50-real-opponent-ready", to: self)
        let original = try await peer.current(grace)
        XCTAssertEqual(original.id, first.id)
        phone.reveal(next)
        next.tap()
        // The colours swap: Grace now has the other colour.
        phone.waitTurn("White", own: adaFirst)
        let swapped = try await peer.current(grace)
        XCTAssertNotEqual(swapped.id, first.id)
        XCTAssertEqual(swapped.match.id, first.match.id)
        XCTAssertNotEqual(swapped.seat, first.seat)
        phone.expectStrips(own: adaFirst, ownTotal: adaWasWhite ? "1 point" : "0 points",
                           opponent: "Ada", opponentTotal: adaWasWhite ? "0 points" : "1 point")

        phone.launch(as: ada); phone.resume()
        phone.waitTurn("White", own: graceFirst)
        board.expectCube("Doubling cube at 1, free.")
        phone.expectStrips(own: graceFirst, ownTotal: adaWasWhite ? "0 points" : "1 point",
                           opponent: "Grace", opponentTotal: adaWasWhite ? "1 point" : "0 points")
        XCTAssertTrue(board.isAtBottom(graceFirst), "Ada's new colour is at the bottom")
        try board.auditAccessibility()
        phone.capture("online-game-C45-C49-real-swapped-game", to: self)

        // Grace doubles on her turn; Ada leaves the match instead of answering, after first keeping playing.
        let graceNow = adaFirst
        if graceNow == "Black" { _ = try await peer.act("move", as: ada, fields: ["from": "e2", "to": "e4"]) }
        _ = try await peer.act("offerDouble", as: grace)
        let doubles = "\(graceNow) doubles to 2."
        phone.waitStatus(containing: doubles)
        XCTAssertTrue(app.buttons["Take"].exists)
        phone.askToLeaveMatch()
        board.keepPlaying()
        phone.waitStatus(containing: doubles)
        XCTAssertFalse(board.resign.isEnabled)
        phone.askToLeaveMatch()
        board.confirm()
        phone.waitStatus(containing: "You conceded the match")
        XCTAssertFalse(next.exists)
        XCTAssertFalse(app.buttons["Take"].exists)
        phone.launch(as: ada); phone.resume()
        phone.waitStatus(containing: "You conceded the match")
        let another = app.buttons["Play again"]
        try board.auditAccessibility()
        phone.reveal(another)
        another.tap()
        let play = app.buttons["Play"]
        XCTAssertTrue(play.waitForExistence(timeout: 10), "Play again returns to Online play")
        XCTAssertTrue(app.buttons["target-15"].isSelected, "15 is selected for a fresh choice")
        phone.reveal(play)
        play.tap()
        XCTAssertTrue(app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 10))

        phone.launch(as: grace); phone.resume()
        phone.waitStatus(containing: "You won by concession")
        phone.expectStrips(own: adaFirst, ownTotal: adaWasWhite ? "1 point" : "0 points",
                           opponent: "Ada", opponentTotal: adaWasWhite ? "0 points" : "1 point")
        board.expectSquare("e2", graceNow == "White" ? "e2, White pawn" : "e2, Empty")
        XCTAssertTrue(another.exists)
        XCTAssertFalse(next.exists)
        try board.auditAccessibility()
        phone.capture("online-game-C47-C48-C50-real-concession-after-requeue", to: self)

        // Grace rejoins and is paired with the waiting Ada; the stake grows to 16 and White resigns.
        phone.reveal(another)
        another.tap()
        let playAgain = app.buttons["Play"]
        XCTAssertTrue(playAgain.waitForExistence(timeout: 10), "Play again returns to Online play")
        phone.reveal(playAgain)
        playAgain.tap()
        let fresh = try await peer.current(grace)
        let graceSide = ServiceScenario.side(fresh.seat)
        phone.waitTurn("White", own: graceSide)
        phone.expectStrips(own: graceSide, ownTotal: "0 points", opponent: "Ada", opponentTotal: "0 points")
        let newWhite = fresh.seat == "white" ? grace : ada
        let newBlack = fresh.seat == "black" ? grace : ada
        for (actor, responder, from, to) in [(newWhite, newBlack, "g1", "f3"), (newBlack, newWhite, "g8", "f6"),
                                             (newWhite, newBlack, "f3", "g1"), (newBlack, newWhite, "f6", "g8")] {
            _ = try await peer.act("offerDouble", as: actor)
            _ = try await peer.act("take", as: responder)
            _ = try await peer.act("move", as: actor, fields: ["from": from, "to": to])
        }
        _ = try await peer.act("resign", as: newWhite)
        phone.waitStatus(containing: fresh.seat == "black" ? "You won the match" : "You lost the match")
        XCTAssertFalse(next.exists)
        XCTAssertTrue(another.exists)
        try board.auditAccessibility()
        phone.capture("online-game-C43-C48-real-target-reached", to: self)
    }

    // MARK: Helpers

    /// Opens More and taps Leave match, which asks first over the board.
    @MainActor private func askToLeaveMatch(_ board: BoardRobot, file: StaticString = #filePath, line: UInt = #line) {
        board.reveal([board.moreButton], file: file, line: line)
        board.moreButton.tap()
        let leave = board.app.buttons["Leave match"]
        XCTAssertTrue(leave.waitForExistence(timeout: BoardRobot.settleTimeout), file: file, line: line)
        leave.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout), file: file, line: line)
        XCTAssertTrue(board.confirmation.staticTexts["Leave this match?"].exists, file: file, line: line)
    }

    static func accepted(_ game: [String: Any]) -> [String: Any] {
        ["seat": game["seat"] as? String ?? "white", "acceptedRevision": game["revision"] ?? 0, "game": game]
    }

    static func json(_ object: [String: Any]) throws -> String {
        String(decoding: try JSONSerialization.data(withJSONObject: object), as: UTF8.self)
    }
}
