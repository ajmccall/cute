import XCTest

final class OnlineMatchUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    @MainActor func testBothPlayersAreNotReadyOnTheFinishedBoardAndAfterReopening() throws {
        let board = BoardRobot()
        let app = board.app
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": board.gameFile,
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_REPLY": try json(fixtureReply("lookup-between-games"))]
        let ada = app.staticTexts["Ada not ready"]
        let grace = app.staticTexts["Grace not ready"]
        let next = app.buttons["Next game"]

        app.launch()
        try resume(app)
        XCTAssertTrue(ada.waitForExistence(timeout: 10))
        XCTAssertTrue(grace.exists)
        XCTAssertTrue(next.exists)
        XCTAssertFalse(app.staticTexts["Waiting for your opponent"].exists)
        attach("online-game-C44-both-not-ready")
        try app.performAccessibilityAudit()

        app.terminate()
        app.launchArguments = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch()
        try resume(app)
        XCTAssertTrue(ada.waitForExistence(timeout: 10))
        XCTAssertTrue(grace.exists)
        XCTAssertTrue(next.exists)
        board.reveal([ada, grace, next])
        attach("online-game-C44-largest-reopened-both-not-ready")
        try board.auditAccessibility()
    }

    @MainActor func testOwnHalfPointAndConfirmedReadinessStayOnTheFinishedBoard() throws {
        var game = try fixtureGame("next-game-ready")
        game["result"] = ["winner": NSNull(), "reason": "bothStopped", "awardHalfPoints": ["white": 1, "black": 1]]
        var outcome = try XCTUnwrap(game["automaticOutcome"] as? [String: Any])
        outcome["choices"] = ["white": "stop", "black": "stop"]
        outcome["outcome"] = "bothStopped"
        game["automaticOutcome"] = outcome
        var match = try XCTUnwrap(game["match"] as? [String: Any])
        match["scoreHalfPoints"] = ["white": 1, "black": 9]
        game["match"] = match
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "online-match-\(UUID()).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_REPLY": try json(["game": game])]
        app.launch()
        try resume(app)
        let ready = app.staticTexts["Ada ready"]
        let notReady = app.staticTexts["Grace not ready"]
        let waiting = app.staticTexts["Waiting for your opponent"]
        XCTAssertTrue(ready.waitForExistence(timeout: 10))
        XCTAssertTrue(notReady.exists)
        XCTAssertTrue(waiting.exists)
        XCTAssertEqual(app.staticTexts["onlineMatchScore"].label,
                       "You: half a point. Opponent: 4 and a half points. First to 15 points.")
        XCTAssertEqual(app.staticTexts["onlineOwnColour"].label, "Ada is White")
        XCTAssertEqual(app.staticTexts["opponentIdentity"].label, "Grace is Black")
        XCTAssertFalse(app.buttons["Next game"].exists)
        XCTAssertFalse(app.buttons["Resign game"].exists)
        XCTAssertFalse(app.buttons["Join another match"].exists)
        try app.performAccessibilityAudit()
        app.terminate()
        app.launch()
        try resume(app)
        XCTAssertTrue(ready.waitForExistence(timeout: 10))
        XCTAssertTrue(notReady.exists)
        XCTAssertTrue(waiting.exists)
        XCTAssertFalse(app.buttons["Next game"].exists)
        attach("online-game-C42-C44-reopened-own-ready")
        try app.performAccessibilityAudit()
    }

    @MainActor func testLargestTextNextGameStartsAndResignConfirmationCanBeCancelled() throws {
        var finished = try fixtureGame("next-game-ready")
        finished["seat"] = "black" // Grace sees Ada already ready, and can start the next game.
        finished["names"] = ["white": "Ada Augusta Lovelace", "black": "Grace Murray Hopper"]
        var startedReply = try fixtureReply("next-game-started")
        var started = try XCTUnwrap(startedReply["game"] as? [String: Any])
        started["names"] = ["white": "Grace Murray Hopper", "black": "Ada Augusta Lovelace"]
        startedReply["game"] = started
        let board = try launchLargestMatch(game: finished, script: [
            "CUTE_UITEST_ONLINE_MOVE_REPLY": try json(startedReply),
        ])
        let app = board.app
        let ready = app.staticTexts["Ada Augusta Lovelace ready"]
        let notReady = app.staticTexts["Grace Murray Hopper not ready"]
        let next = app.buttons["Next game"]
        XCTAssertTrue(next.waitForExistence(timeout: 10))
        XCTAssertTrue(ready.exists)
        XCTAssertTrue(notReady.exists)
        XCTAssertFalse(app.staticTexts["Waiting for your opponent"].exists)
        board.reveal([ready, notReady, next])
        attach("online-game-C44-largest-opponent-ready")
        try board.auditAccessibility()
        board.reveal([next]); next.tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertFalse(next.exists)
        XCTAssertFalse(ready.exists)
        XCTAssertFalse(notReady.exists)
        XCTAssertEqual(app.staticTexts["onlineOwnColour"].label, "Grace Murray Hopper is White")

        let resign = app.buttons["Resign game"]
        board.reveal([resign]); resign.tap()
        let alert = app.alerts["Resign this game?"]
        XCTAssertTrue(alert.waitForExistence(timeout: 5))
        attach("online-game-C46-largest-resign-confirmation")
        alert.buttons["Cancel"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].exists)
    }

    @MainActor func testLargestTextLeaveMatchCanBeCancelledAndConfirmed() throws {
        var game = try fixtureGame("next-game-started")
        game["seat"] = "black" // Ada can leave even though Grace has the turn.
        let board = try launchLargestMatch(game: game, script: [
            "CUTE_UITEST_ONLINE_MOVE_REPLY": try json(fixtureReply("leave-match")),
        ])
        let app = board.app
        let leave = app.buttons["Leave match"]
        XCTAssertTrue(leave.waitForExistence(timeout: 10))
        board.reveal([leave])
        attach("online-game-C47-largest-leave-match")
        try board.auditAccessibility()
        board.reveal([leave]); leave.tap()
        let alert = app.alerts["Leave this match?"]
        XCTAssertTrue(alert.waitForExistence(timeout: 5))
        attach("online-game-C47-largest-leave-confirmation")
        let message = alert.staticTexts["You will lose the match. No points are awarded for an unfinished game."]
        XCTAssertTrue(message.exists)
        let initialTop = message.frame.minY
        let start = alert.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.43))
        let end = alert.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.27))
        start.press(forDuration: 0.05, thenDragTo: end, withVelocity: .slow, thenHoldForDuration: 0.1)
        attach("online-game-C47-largest-leave-confirmation-scrolled")
        XCTAssertLessThan(message.frame.minY, initialTop, "The warning scrolls without hiding the controls")
        alert.buttons["Cancel"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].exists)
        board.reveal([leave]); leave.tap()
        alert.buttons["Confirm"].tap()
        board.expectText("onlineMatchResult", "You conceded the match")
        XCTAssertFalse(leave.exists)
    }

    @MainActor func testLargestTextJoinAnotherMatchEntersTheQueue() throws {
        var waiting = try fixtureGame("join-waiting")
        waiting["id"] = UUID().uuidString
        var match = try XCTUnwrap(waiting["match"] as? [String: Any])
        match["id"] = UUID().uuidString
        waiting["match"] = match
        let board = try launchLargestMatch(game: fixtureGame("lookup-match-over"), script: [
            "CUTE_UITEST_ONLINE_JOIN_STATUS": "200",
            "CUTE_UITEST_ONLINE_JOIN_REPLY": try json(["seat": "white", "game": waiting]),
        ])
        let app = board.app
        let result = app.staticTexts["onlineMatchResult"]
        let another = app.buttons["Join another match"]
        XCTAssertTrue(another.waitForExistence(timeout: 10))
        board.reveal([result, another])
        attach("online-game-C48-largest-join-another-match")
        try board.auditAccessibility()
        board.reveal([another]); another.tap()
        XCTAssertTrue(app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["onlineMatchScore"].exists)
        XCTAssertFalse(app.staticTexts["onlineOwnColour"].exists)
    }

    /// Only authentication setup/fault injection are controlled by the runner; all match changes go through
    /// the real HTTPS service. Both Players use this simulator with separate saved sign-ins.
    @MainActor func testRealServiceResignationReadinessRestartAndConcessionRequeue() async throws {
        let env = ProcessInfo.processInfo.environment
        guard let endpoint = env["CUTE_MATCH_ENDPOINT"], let peerEndpoint = env["CUTE_MATCH_PEER_ENDPOINT"],
              let adaToken = env["CUTE_MATCH_ADA"], let graceToken = env["CUTE_MATCH_GRACE"] else {
            throw XCTSkip("Supply the disposable HTTPS match service and two confirmed test Players")
        }
        let ada = Player(name: "Ada", token: adaToken)
        let grace = Player(name: "Grace", token: graceToken)
        let peer = Peer(endpoint: try XCTUnwrap(URL(string: peerEndpoint)))
        let app = XCUIApplication()
        let scenario = UUID().uuidString
        func launch(as player: Player) {
            if app.state != .notRunning { app.terminate() }
            app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "real-match-\(scenario).json",
                                     "CUTE_UITEST_ONLINE_ACCOUNT": "real-match-\(scenario)-\(player.name)",
                                     "CUTE_UITEST_ONLINE_ENDPOINT": endpoint,
                                     "CUTE_UITEST_SERVICE_PLAYER_TOKEN": player.token,
                                     "CUTE_UITEST_SERVICE_PLAYER_NAME": player.name]
            app.launch()
        }

        launch(as: ada)
        app.staticTexts["Online play"].tap()
        let join = app.buttons["Join match"]
        XCTAssertTrue(join.waitForExistence(timeout: 10))
        join.tap()
        XCTAssertTrue(app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 10))
        let first = try await peer.join(grace)
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["onlineMatchScore"].label, score("0 points", "0 points"))
        XCTAssertTrue(app.staticTexts["Stake: 1 point"].exists)
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        let adaWasWhite = first.seat == "black"
        XCTAssertEqual(app.staticTexts["onlineOwnColour"].label, adaWasWhite ? "Ada is White" : "Ada is Black")
        try BoardRobot().auditAccessibility()
        attach("online-game-C41-C42-real-opening")

        if !adaWasWhite { launch(as: grace); try resume(app) }
        try reveal(app.buttons["Resign game"], in: app)
        app.buttons["Resign game"].tap()
        XCTAssertTrue(app.alerts["Resign this game?"].waitForExistence(timeout: 5))
        app.alerts.buttons["Cancel"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].exists)
        app.buttons["Resign game"].tap()
        app.alerts.buttons["Confirm"].tap()
        XCTAssertTrue(app.staticTexts["Black wins · Resignation"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Black earns 1 point."].exists)
        XCTAssertEqual(app.staticTexts["onlineMatchScore"].label, score("0 points", "1 point"))
        XCTAssertFalse(app.buttons["Resign game"].exists)
        XCTAssertFalse(app.buttons["Join another match"].exists)
        try BoardRobot().auditAccessibility()
        attach("online-game-C43-C46-real-game-result")

        // The proxy loses Ada's first readiness reply after the service saves it and restarts the same store.
        // No retry can confirm that readiness until Grace has also chosen and a new game is available.
        if !adaWasWhite { launch(as: ada); try resume(app) }
        let next = app.buttons["Next game"]
        XCTAssertTrue(next.waitForExistence(timeout: 10)); next.tap()
        XCTAssertTrue(app.staticTexts["Couldn’t confirm the latest game state."].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Last confirmed position"].exists)
        XCTAssertFalse(app.staticTexts["Ada ready"].exists)
        XCTAssertFalse(next.exists)
        try BoardRobot().auditAccessibility()
        attach("online-game-C49-real-readiness-unconfirmed")

        launch(as: grace); try resume(app)
        XCTAssertTrue(app.staticTexts["Ada ready"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertFalse(app.buttons["Resign game"].exists)
        try BoardRobot().auditAccessibility()
        attach("online-game-C44-C50-real-opponent-ready")
        let original = try await peer.current(grace)
        XCTAssertEqual(original.id, first.id)
        XCTAssertTrue(next.exists); next.tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        let swapped = try await peer.current(grace)
        XCTAssertNotEqual(swapped.id, first.id)
        XCTAssertEqual(swapped.match.id, first.match.id)
        XCTAssertNotEqual(swapped.seat, first.seat)
        XCTAssertEqual(app.staticTexts["onlineMatchScore"].label, adaWasWhite ? score("1 point", "0 points") : score("0 points", "1 point"))

        launch(as: ada); try resume(app)
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Either player can offer"].exists)
        XCTAssertTrue(app.staticTexts["Stake: 1 point"].exists)
        XCTAssertEqual(app.staticTexts["opponentIdentity"].label, adaWasWhite ? "Grace is White" : "Grace is Black")
        let ownColour = app.staticTexts["onlineOwnColour"]
        XCTAssertEqual(ownColour.label, adaWasWhite ? "Ada is Black" : "Ada is White")
        XCTAssertEqual(app.staticTexts["onlineMatchScore"].label, adaWasWhite ? score("0 points", "1 point") : score("1 point", "0 points"))
        let bottom = app.buttons[adaWasWhite ? "square-a8" : "square-a1"]
        let top = app.buttons[adaWasWhite ? "square-a1" : "square-a8"]
        XCTAssertGreaterThan(bottom.frame.midY, top.frame.midY)
        try BoardRobot().auditAccessibility()
        attach("online-game-C45-C49-real-swapped-game")

        let white = adaWasWhite ? grace : ada
        _ = try await peer.act("offerDouble", as: white)
        XCTAssertTrue(app.staticTexts["Take: play for 2 points."].waitForExistence(timeout: 10))
        try reveal(app.buttons["Leave match"], in: app)
        app.buttons["Leave match"].tap()
        XCTAssertTrue(app.alerts["Leave this match?"].waitForExistence(timeout: 5))
        app.alerts.buttons["Cancel"].tap()
        XCTAssertTrue(app.staticTexts["Take: play for 2 points."].exists)
        XCTAssertFalse(app.buttons["Resign game"].exists)
        app.buttons["Leave match"].tap()
        app.alerts.buttons["Confirm"].tap()
        let conceded = app.staticTexts["onlineMatchResult"]
        XCTAssertTrue(conceded.waitForExistence(timeout: 10)); XCTAssertEqual(conceded.label, "You conceded the match")
        XCTAssertFalse(next.exists)
        XCTAssertFalse(app.staticTexts["Take: play for 2 points."].exists)
        // Reopen on the stable, persisted result before auditing; the previous board was scrolled to Leave.
        launch(as: ada); try resume(app)
        XCTAssertTrue(conceded.waitForExistence(timeout: 10)); XCTAssertEqual(conceded.label, "You conceded the match")
        let another = app.buttons["Join another match"]
        try BoardRobot().auditAccessibility()
        another.tap()
        XCTAssertTrue(app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 10))

        launch(as: grace); try resume(app)
        XCTAssertTrue(conceded.waitForExistence(timeout: 10)); XCTAssertEqual(conceded.label, "You won by concession")
        XCTAssertEqual(app.staticTexts["onlineMatchScore"].label, adaWasWhite ? score("1 point", "0 points") : score("0 points", "1 point"))
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertTrue(another.exists)
        XCTAssertFalse(next.exists)
        XCTAssertFalse(app.staticTexts["White to move"].exists)
        try BoardRobot().auditAccessibility()
        attach("online-game-C47-C48-C50-real-concession-after-requeue")

        another.tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["onlineMatchScore"].label, score("0 points", "0 points"))
        let fresh = try await peer.current(grace)
        let newWhite = fresh.seat == "white" ? grace : ada
        let newBlack = fresh.seat == "black" ? grace : ada
        for (actor, responder, from, to) in [(newWhite, newBlack, "g1", "f3"), (newBlack, newWhite, "g8", "f6"),
                                             (newWhite, newBlack, "f3", "g1"), (newBlack, newWhite, "f6", "g8")] {
            _ = try await peer.act("offerDouble", as: actor)
            _ = try await peer.act("take", as: responder)
            _ = try await peer.act("move", as: actor, fields: ["from": from, "to": to])
        }
        _ = try await peer.act("resign", as: newWhite)
        XCTAssertTrue(conceded.waitForExistence(timeout: 10))
        XCTAssertEqual(conceded.label, fresh.seat == "black" ? "You won the match" : "You lost the match")
        XCTAssertTrue(app.staticTexts["Black earns 16 points."].exists)
        XCTAssertFalse(next.exists)
        XCTAssertTrue(another.exists)
        try BoardRobot().auditAccessibility()
        attach("online-game-C43-C48-real-target-reached")
    }

    private func fixtureReply(_ name: String) throws -> [String: Any] {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: name, withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        return try XCTUnwrap(fixture["response"] as? [String: Any])
    }

    private func fixtureGame(_ name: String) throws -> [String: Any] {
        try XCTUnwrap(fixtureReply(name)["game"] as? [String: Any])
    }

    @MainActor private func launchLargestMatch(game: [String: Any], script: [String: String]) throws -> BoardRobot {
        let board = BoardRobot()
        let app = board.app
        app.launchArguments = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        app.launchEnvironment = script
        app.launchEnvironment["CUTE_UITEST_GAME_FILE"] = board.gameFile
        app.launchEnvironment["CUTE_UITEST_ONLINE_ACCOUNT"] = UUID().uuidString
        app.launchEnvironment["CUTE_UITEST_ONLINE_REPLY"] = try json(["game": game])
        app.launch()
        try resume(app)
        return board
    }

    @MainActor private func resume(_ app: XCUIApplication) throws {
        app.staticTexts["Online play"].tap()
        let resume = app.buttons["Resume online match"]
        XCTAssertTrue(resume.waitForExistence(timeout: 10))
        resume.tap()
    }

    @MainActor private func reveal(_ element: XCUIElement, in app: XCUIApplication) throws {
        for _ in 0..<4 where !element.isHittable { app.swipeUp() }
        XCTAssertTrue(element.isHittable)
    }

    private func json(_ object: [String: Any]) throws -> String {
        String(decoding: try JSONSerialization.data(withJSONObject: object), as: UTF8.self)
    }

    private func score(_ yours: String, _ opponent: String) -> String {
        "You: \(yours). Opponent: \(opponent). First to 15 points."
    }

    @MainActor private func attach(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}

private struct Player {
    let name: String
    let token: String
}

/// The other Player uses the public HTTPS contract; the app uses its ordinary network transport.
@MainActor private struct Peer {
    struct Game: Decodable {
        struct Match: Decodable { let id: String }
        let id: String
        let revision: Int
        let seat: String
        let match: Match
    }
    private struct Reply: Decodable { let game: Game }
    let endpoint: URL

    func join(_ player: Player) async throws -> Game {
        try await request("v1/me/joins", as: player, body: ["joinId": UUID().uuidString])
    }

    func current(_ player: Player) async throws -> Game { try await request("v1/me/game", as: player) }

    func act(_ kind: String, as player: Player, fields: [String: String] = [:]) async throws -> Game {
        let game = try await current(player)
        var body = fields as [String: Any]
        body["kind"] = kind
        body["actionId"] = UUID().uuidString
        body["gameId"] = game.id
        body["expectedRevision"] = game.revision
        return try await request("v1/me/game/actions", as: player, body: body)
    }

    private func request(_ path: String, as player: Player, body: [String: Any]? = nil) async throws -> Game {
        var request = URLRequest(url: endpoint.appending(path: path))
        request.setValue("Bearer \(player.token)", forHTTPHeaderField: "Authorization")
        if let body {
            request.httpMethod = "POST"
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = try JSONSerialization.data(withJSONObject: body)
        }
        let (data, response) = try await URLSession.shared.data(for: request)
        let status = try XCTUnwrap((response as? HTTPURLResponse)?.statusCode)
        XCTAssertEqual(status, 200, "Peer request failed: \(path)")
        return try JSONDecoder().decode(Reply.self, from: data).game
    }
}
