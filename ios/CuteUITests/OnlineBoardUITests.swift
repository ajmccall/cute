import XCTest

final class OnlineBoardUITests: XCTestCase {
    @MainActor func testWaitingPlayerSeesCapturedIdentityAndCanCancel() throws {
        let waiting = try fixtureReply("lookup-waiting")
        var fresh = try snapshot("join-waiting")
        var match = try XCTUnwrap(fresh["match"] as? [String: Any])
        match["id"] = "new-match"
        fresh["match"] = match
        fresh["id"] = "new-game"
        let joinWaiting: [String: Any] = ["seat": "white", "game": fresh]
        let app = XCUIApplication()
        app.launchEnvironment = [
            "CUTE_UITEST_GAME_FILE": "cancel-\(UUID().uuidString).json",
            "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
            "CUTE_UITEST_ONLINE_REPLY": try json(waiting),
            "CUTE_UITEST_ONLINE_CANCEL": "cancelled",
            "CUTE_UITEST_ONLINE_ENDPOINT": "https://example.test",
            "CUTE_UITEST_ONLINE_JOIN_STATUS": "200",
            "CUTE_UITEST_ONLINE_JOIN_REPLY": try json(joinWaiting),
        ]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["waitingIdentity"].label, "You are White · Ada")
        XCTAssertFalse(app.staticTexts["Grace is Black"].exists, "A waiting snapshot exposes no prospective opponent")
        try app.performAccessibilityAudit()
        app.buttons["Cancel waiting"].tap()
        XCTAssertTrue(app.staticTexts["Your waiting game was cancelled."].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["Join match"].exists)
        try app.performAccessibilityAudit()
        app.buttons["Join match"].tap()
        XCTAssertTrue(app.buttons["Cancel waiting"].waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertEqual(app.staticTexts["waitingIdentity"].label, "You are White · Ada")
    }

    @MainActor func testRemovedGameAllowsJoiningFreshGame() throws {
        let reply = try fixtureReply("lookup-playing")
        let fresh = try playing(seat: "white", id: "game-2")
        let joinReply: [String: Any] = ["seat": "white", "game": fresh]
        let app = XCUIApplication()
        app.launchEnvironment = [
            "CUTE_UITEST_GAME_FILE": "removed-\(UUID().uuidString).json",
            "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
            "CUTE_UITEST_ONLINE_REPLY": try json(reply),
            "CUTE_UITEST_ONLINE_GAME_REMOVED": "1",
            "CUTE_UITEST_ONLINE_ENDPOINT": "https://example.test",
            "CUTE_UITEST_ONLINE_JOIN_STATUS": "200",
            "CUTE_UITEST_ONLINE_JOIN_REPLY": try json(joinReply),
        ]
        app.launch(); app.staticTexts["Online play"].tap()
        XCTAssertTrue(app.staticTexts["This match is no longer available."].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Resume online match"].exists)
        try app.performAccessibilityAudit()
        app.buttons["Join match"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertFalse(app.textFields["Invite"].exists)
    }

    @MainActor func testExpiredWaitingGameExplainsExpiryAndAllowsJoiningAgain() throws {
        let reply = try fixtureReply("lookup-waiting")
        let fresh = try playing(seat: "white", id: "game-2")
        let joinReply: [String: Any] = ["seat": "white", "game": fresh]
        let app = XCUIApplication()
        app.launchEnvironment = [
            "CUTE_UITEST_GAME_FILE": "expired-\(UUID().uuidString).json",
            "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
            "CUTE_UITEST_ONLINE_REPLY": try json(reply),
            "CUTE_UITEST_ONLINE_GAME_REMOVED": "expired",
            "CUTE_UITEST_ONLINE_ENDPOINT": "https://example.test",
            "CUTE_UITEST_ONLINE_JOIN_STATUS": "200",
            "CUTE_UITEST_ONLINE_JOIN_REPLY": try json(joinReply),
        ]
        app.launch(); app.staticTexts["Online play"].tap()
        XCTAssertTrue(app.staticTexts["Your waiting game expired."].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Resume online match"].exists)
        try app.performAccessibilityAudit()
        app.buttons["Join match"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertFalse(app.textFields["Invite"].exists)
    }

    @MainActor func testFinishedDrawShowsNamesAwardAndNoActions() throws {
        var game = try snapshot("lookup-playing")
        game["state"] = "betweenGames"
        game["fen"] = "4k3/8/8/8/8/8/8/4K3 w - - 0 1"
        game["result"] = ["winner": NSNull(), "reason": "insufficientMaterial", "awardHalfPoints": ["white": 1, "black": 1]]
        try setBetweenGames(&game, award: ["white": 1, "black": 1])
        game["legalMoves"] = [[String: String]]()
        let app = XCUIApplication()
        app.launchEnvironment = [
            "CUTE_UITEST_GAME_FILE": "finished-\(UUID().uuidString).json",
            "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
            "CUTE_UITEST_ONLINE_REPLY": try json(["game": game]),
        ]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["Draw · Insufficient material"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Each player earns half a point."].exists)
        XCTAssertEqual(app.staticTexts["opponentIdentity"].label, "Grace is Black")
        XCTAssertEqual(app.staticTexts["captures-white"].label, "Captured by White: none")
        XCTAssertEqual(app.staticTexts["captures-black"].label, "Captured by Black: none")
        XCTAssertFalse(app.buttons["Resign game"].exists)
        XCTAssertTrue(app.buttons["Next game"].exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testOpeningOffersDoubleAndResignCanBeCancelled() throws {
        let reply = try fixtureReply("lookup-playing")
        let app = XCUIApplication()
        app.launchEnvironment = [
            "CUTE_UITEST_GAME_FILE": "actions-\(UUID().uuidString).json",
            "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
            "CUTE_UITEST_ONLINE_REPLY": try json(reply),
        ]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["opponentIdentity"].label, "Grace is Black")
        XCTAssertTrue(app.staticTexts["Either player can offer"].exists)
        let robot = BoardRobot()
        robot.reveal([app.buttons["Offer double"], app.buttons["Resign game"]])
        XCTAssertTrue(app.buttons["Offer double"].exists)
        app.buttons["Resign game"].tap()
        XCTAssertTrue(app.alerts["Resign this game?"].waitForExistence(timeout: 5))
        app.alerts.buttons["Cancel"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].exists)
        try BoardRobot().auditAccessibility()
    }

    @MainActor func testConfirmedCapturesAndMaterialStayAtSeatEdges() throws {
        var game = try snapshot("lookup-playing")
        game["fen"] = "4k3/8/8/8/8/8/8/3QK3 w - - 0 1"
        game["captures"] = ["white": ["pawn", "pawn", "queen"], "black": []]
        game["legalMoves"] = [[String: String]]()
        let app = XCUIApplication()
        app.launchEnvironment = [
            "CUTE_UITEST_GAME_FILE": "captures-\(UUID().uuidString).json",
            "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
            "CUTE_UITEST_ONLINE_REPLY": try json(["game": game]),
        ]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["captures-white"].label, "Captured by White: 2 pawns, 1 queen")
        XCTAssertEqual(app.staticTexts["advantage"].label, "White ahead by 9 in material")
        XCTAssertEqual(app.staticTexts["captures-black"].label, "Captured by Black: none")
        let robot = BoardRobot()
        robot.reveal([app.staticTexts["captures-white"], app.staticTexts["captures-black"]])
        try robot.auditAccessibility()
    }

    @MainActor func testResponderSeesOpponentNameConsequencesAndCanTake() throws {
        var game = try snapshot("lookup-playing")
        game["seat"] = "black"
        game["state"] = "awaitingDouble"
        game["pendingDouble"] = ["offerer": "white", "responder": "black"]
        game["legalMoves"] = [[String: String]]()
        var acceptedGame = game
        acceptedGame["state"] = "playing"
        acceptedGame["revision"] = 2
        acceptedGame["stake"] = 2
        acceptedGame["nextDoubler"] = "black"
        acceptedGame["pendingDouble"] = NSNull()
        let accepted: [String: Any] = ["seat": "black", "acceptedRevision": 2, "game": acceptedGame]
        let app = XCUIApplication()
        app.launchEnvironment = [
            "CUTE_UITEST_GAME_FILE": "response-\(UUID().uuidString).json",
            "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
            "CUTE_UITEST_ONLINE_REPLY": try json(["seat": "black", "game": game]),
            "CUTE_UITEST_ONLINE_MOVE_REPLY": try json(accepted),
        ]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["Black, answer the double"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["opponentIdentity"].label, "Ada is White")
        XCTAssertTrue(app.staticTexts["Take: play for 2 points."].exists)
        XCTAssertTrue(app.staticTexts["Decline: White wins 1 point."].exists)
        XCTAssertTrue(app.buttons["Take"].exists)
        XCTAssertTrue(app.buttons["Decline"].exists)
        XCTAssertFalse(app.buttons["Resign game"].exists)
        try app.performAccessibilityAudit()
        app.buttons["Take"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Stake: 2 points"].exists)
        XCTAssertTrue(app.staticTexts["Only Black can offer"].exists)
        XCTAssertFalse(app.buttons["Take"].exists)
    }

    @MainActor func testCheckStatusComesFromTheConfirmedSnapshot() throws {
        var game = try snapshot("lookup-playing")
        game["fen"] = "4k3/8/8/8/8/8/4r3/4K3 w - - 0 1"
        game["inCheck"] = true
        game["legalMoves"] = [[String: String]]()
        let app = XCUIApplication()
        app.launchEnvironment = [
            "CUTE_UITEST_GAME_FILE": "check-\(UUID().uuidString).json",
            "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
            "CUTE_UITEST_ONLINE_REPLY": try json(["game": game]),
        ]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["White to move · Check"].waitForExistence(timeout: 10))
        try app.performAccessibilityAudit()
    }

    @MainActor func testPromotionCancelThenUnderpromotion() throws {
        var game = try snapshot("lookup-playing")
        game["fen"] = "4k3/P7/8/8/8/8/8/4K3 w - - 0 1"
        game["legalMoves"] = ["queen", "rook", "bishop", "knight"].map { ["from": "a7", "to": "a8", "promotion": $0] }
        var acceptedGame = game
        acceptedGame["revision"] = 2
        acceptedGame["fen"] = "N3k3/8/8/8/8/8/8/4K3 b - - 0 1"
        acceptedGame["legalMoves"] = [[String: String]]()
        let accepted: [String: Any] = ["seat": "white", "acceptedRevision": 2, "game": acceptedGame]
        let app = XCUIApplication()
        app.launchEnvironment = [
            "CUTE_UITEST_GAME_FILE": "promotion-\(UUID().uuidString).json",
            "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
            "CUTE_UITEST_ONLINE_REPLY": try json(["game": game]),
            "CUTE_UITEST_ONLINE_MOVE_REPLY": try json(accepted),
        ]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        app.buttons["square-a7"].tap(); app.buttons["square-a8"].tap()
        XCTAssertTrue(app.buttons["Knight"].waitForExistence(timeout: 5))
        app.buttons["Cancel"].tap()
        XCTAssertEqual(app.buttons["square-a7"].label, "a7, White pawn")
        app.buttons["square-a7"].tap(); app.buttons["square-a8"].tap()
        app.buttons["Knight"].tap()
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.buttons["square-a8"].label, "a8, White knight")
        try app.performAccessibilityAudit()
    }

    @MainActor func testPendingDoubleIsNotShownAsAnOrdinaryMove() throws {
        var game = try snapshot("lookup-playing")
        game["state"] = "awaitingDouble"
        game["pendingDouble"] = ["offerer": "white", "responder": "black"]
        game["legalMoves"] = [[String: String]]()
        let app = XCUIApplication()
        app.launchEnvironment = [
            "CUTE_UITEST_GAME_FILE": "double-\(UUID().uuidString).json",
            "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
            "CUTE_UITEST_ONLINE_REPLY": try json(["game": game]),
        ]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["Waiting for Black to answer the double"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["opponentIdentity"].label, "Grace is Black")
        XCTAssertEqual(app.staticTexts["captures-white"].label, "Captured by White: none")
        XCTAssertEqual(app.staticTexts["captures-black"].label, "Captured by Black: none")
        app.buttons["square-e2"].tap()
        XCTAssertNotEqual(app.buttons["square-e2"].value as? String, "Selected")
        try app.performAccessibilityAudit()
    }

    @MainActor func testVisibleBoardRefreshesFromTheService() throws {
        let app = XCUIApplication()
        app.launchEnvironment = [
            "CUTE_UITEST_GAME_FILE": "poll-\(UUID().uuidString).json",
            "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
            "CUTE_UITEST_ONLINE_REPLY": try json(fixtureReply("lookup-playing")),
            "CUTE_UITEST_ONLINE_POLL_REPLY": try json(fixtureReply("move-accepted")),
        ]
        app.launch()
        app.staticTexts["Online play"].tap()
        app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["online-status"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 8))
        XCTAssertEqual(app.buttons["square-e4"].label, "e4, White pawn")
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, Empty")
        try app.performAccessibilityAudit()
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = "online-game-C7"
        screenshot.lifetime = .keepAlways
        add(screenshot)
    }

    @MainActor func testConfirmedOpeningShowsServerLegalMoves() throws {
        let app = XCUIApplication()
        app.launchEnvironment = [
            "CUTE_UITEST_GAME_FILE": "online-\(UUID().uuidString).json",
            "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
            "CUTE_UITEST_ONLINE_REPLY": try json(fixtureReply("lookup-playing")),
            "CUTE_UITEST_ONLINE_MOVE_REPLY": try json(fixtureReply("move-accepted")),
        ]
        app.launch()
        let entry = app.staticTexts["Online play"]
        XCTAssertTrue(entry.waitForExistence(timeout: 10))
        entry.tap()
        app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        app.buttons["square-e2"].tap()
        XCTAssertEqual(app.buttons["square-e2"].value as? String, "Selected")
        XCTAssertEqual(app.buttons["square-e4"].value as? String, "Legal destination")
        try BoardRobot().auditAccessibility()
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = "online-game-C5"
        screenshot.lifetime = .keepAlways
        add(screenshot)
        app.buttons["square-e4"].tap()
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 10))
        XCTAssertGreaterThan(app.buttons["square-a1"].frame.midY, app.buttons["square-a8"].frame.midY)
        app.buttons["square-e7"].tap()
        XCTAssertNotEqual(app.buttons["square-e7"].value as? String, "Selected")
    }

    private func fixtureReply(_ name: String) throws -> [String: Any] {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: name, withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        return try XCTUnwrap(fixture["response"] as? [String: Any])
    }

    private func snapshot(_ name: String) throws -> [String: Any] {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: name, withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let response = try XCTUnwrap(fixture["response"] as? [String: Any])
        return try XCTUnwrap(response["game"] as? [String: Any])
    }

    private func playing(seat: String, id: String) throws -> [String: Any] {
        var game = try snapshot("lookup-playing")
        game["id"] = id
        game["seat"] = seat
        return game
    }

    private func json(_ object: [String: Any]) throws -> String {
        String(decoding: try JSONSerialization.data(withJSONObject: object), as: UTF8.self)
    }
}
