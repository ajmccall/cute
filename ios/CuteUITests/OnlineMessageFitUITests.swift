import XCTest

/// Every online message above the board, and every answer row below it, in view at once at the default text size
/// (online-game#C85): the longest of each, at the highest stakes and with a 20-character Player name.
final class OnlineMessageFitUITests: XCTestCase {
    private static let toMove = "4k3/8/8/8/8/8/4r3/4K3 w - - 0 2"
    private static let noMoves = [[String: String]]()
    private static let longName = "Wilhelmina-Alexandra"
    private static let decision = "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90"

    override func setUp() { continueAfterFailure = true }

    @MainActor func testTurnsDoublesAndDrawOffersFitRoundTheBoard() throws {
        let board = Self.atDefaultTextSize()
        // Black takes White's double, in a game both continued earlier, with White in check.
        try board.launchOnline(
            Self.game(["state": "awaitingDouble", "pendingDouble": ["offerer": "white", "responder": "black"]]),
            poll: Self.game(["revision": 99, "stake": 64, "inCheck": true, "automaticOutcome": [
                "decisionId": Self.decision, "currentStake": 16, "proposedStake": 32,
                "choices": ["white": "continue", "black": "continue"], "outcome": "bothContinued"]]))
        try XCTSkipIf(Self.isTooShort(board), "a shorter phone stacks the bands below the board (local-game#C35)")
        XCTAssertTrue(board.app.staticTexts["Check · Black took 64 · Both continued"].waitForExistence(timeout: 10))
        try expectInView(board, "check-a-take-and-both-continued", "Your move. Check. Black took 64. Both continued.", last: "More")
        try expectFits(board, "double-to-answer", "Black doubles to 64.", last: "Decline", Self.game([
            "state": "awaitingDouble", "pendingDouble": ["offerer": "black", "responder": "white"]]))
        try expectFits(board, "draw-offer-in-check",
                       "Black offered a draw. Your move. Check. Or play on: a move or a double declines it.", last: "Decline draw",
                       Self.game(["inCheck": true, "offerDrawAvailable": false, "pendingDraw": [
                           "offerId": "00000000-0000-4000-8000-000000000501", "offerer": "black", "responder": "white"]]))
        try expectFits(board, "offline", "Last confirmed position. Can’t reach the game. Your clock is still running.",
                       last: "Retry", Self.game(), environment: ["CUTE_UITEST_ONLINE_POLL_REPLY": "offline"])
    }

    @MainActor func testAutomaticDoublesAndResultsFitRoundTheBoard() throws {
        let board = Self.atDefaultTextSize()
        try expectFits(board, "automatic-double",
                       "Your choice is private. Automatic double. If only one of you continues, they win 32 points.",
                       last: "Stop", Self.automatic(answered: NSNull()))
        try expectFits(board, "automatic-double-answered",
                       "Waiting for Black. You chose Continue. If only one of you continues, they win 32 points.",
                       last: "More", Self.automatic(answered: "continue"))
        try expectFits(board, "game-over-opponent-ready",
                       "Game over. \(Self.longName) ready. Black wins 32 points. Automatic double: you stopped, Black continued.",
                       last: "Leave match", Self.finished(ready: ["white": false, "black": true]))
        try expectFits(board, "waiting-for-the-next-game", "Game over. Waiting for Black. Automatic double: you stopped, Black continued.",
                       last: "Leave match", Self.finished(ready: ["white": true, "black": false]))
    }

    /// A resignation the service rejects, because the game has moved on to a result or to something to answer.
    @MainActor func testARejectedActionFitsOverWhatTheGameMovedOnTo() throws {
        let board = Self.atDefaultTextSize()
        let result = "Black wins 32 points. Automatic double: you stopped, Black continued."
        let movedOn: [(name: String, status: String, last: String, game: [String: Any])] = [
            ("a-result", result, "Leave match", try Self.finished(ready: ["white": false, "black": false])),
            ("an-automatic-double", "Automatic double. If only one of you continues, they win 32 points.", "Stop",
             try Self.automatic(answered: NSNull())),
            ("a-double", "Black doubles to 64. Action not applied.", "Decline",
             try Self.game(["state": "awaitingDouble", "pendingDouble": ["offerer": "black", "responder": "white"]])),
        ]
        for (name, status, last, game) in movedOn {
            try board.launchOnline(Self.game(), environment: [
                "CUTE_UITEST_ONLINE_REJECT_ACTIONS": #"["resign"]"#,
                "CUTE_UITEST_ONLINE_AFTER_REJECT_REPLY": try OnlineMatchUITests.json([
                    "game": game.merging(["revision": 99]) { $1 }])])
            try XCTSkipIf(Self.isTooShort(board), "a shorter phone stacks the bands below the board (local-game#C35)")
            board.resign.tap()
            board.confirmation.buttons["Resign"].tap()
            // Over an eyebrow it takes its place; the double has none, so it is the caption.
            try expectInView(board, "action-not-applied-over-\(name)",
                             name == "a-double" ? status : "Action not applied. \(status)", last: last)
        }
    }

    // MARK: Helpers

    @MainActor private static func atDefaultTextSize() -> BoardRobot {
        let board = BoardRobot()
        board.app.launchArguments = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryL"]
        return board
    }

    @MainActor private func expectFits(_ board: BoardRobot, _ name: String, _ status: String, last: String, _ game: [String: Any],
                                       environment: [String: String] = [:], file: StaticString = #filePath, line: UInt = #line) throws {
        try board.launchOnline(game, environment: environment)
        try XCTSkipIf(Self.isTooShort(board), "a shorter phone stacks the bands below the board (local-game#C35)")
        try expectInView(board, name, status, last: last, file: file, line: line)
    }

    /// The message ends above the opponent's strip, and the last button ends on the screen, clear of its bottom edge,
    /// before anything is scrolled.
    @MainActor private func expectInView(_ board: BoardRobot, _ name: String, _ status: String, last: String,
                                         file: StaticString = #filePath, line: UInt = #line) throws {
        board.expectStatus(status, file: file, line: line)
        let window = board.app.windows.firstMatch.frame, bar = board.app.navigationBars.firstMatch.frame
        let message = board.app.staticTexts["status"].frame, button = board.app.buttons[last].frame
        XCTAssertGreaterThanOrEqual(message.minY, bar.maxY, "\(name): under the nav bar", file: file, line: line)
        XCTAssertLessThanOrEqual(message.maxY, board.strip("Black").frame.minY, "\(name): above the board", file: file, line: line)
        XCTAssertGreaterThanOrEqual(window.maxY - button.maxY, 16, "\(name): \(last) clear of the bottom edge", file: file, line: line)
        let frames = XCTAttachment(string: "\(name): window \(window.size), message \(message.minY)-\(message.maxY), nav bar to "
                                   + "\(bar.maxY), \(last) ends \(window.maxY - button.maxY) above the bottom edge")
        frames.name = "frames-\(name)"
        frames.lifetime = .keepAlways
        add(frames)
        board.attachScreenshot(named: "online-game-C85-\(name)", to: self)
        try board.auditAccessibility()
    }

    /// Shorter or narrower than 390 × 844, the smallest iPhone the messages fit on.
    @MainActor private static func isTooShort(_ board: BoardRobot) -> Bool {
        let window = board.app.windows.firstMatch.frame
        return window.width < 390 || window.height < 844
    }

    @MainActor private static func game(_ overrides: [String: Any] = [:]) throws -> [String: Any] {
        try BoardRobot.onlineGame(["fen": toMove, "legalMoves": noMoves, "stake": 32, "nextDoubler": "black",
                                   "names": ["white": "Ada", "black": longName]].merging(overrides) { $1 })
    }

    @MainActor private static func automatic(answered: Any) throws -> [String: Any] {
        try game(["state": "awaitingAutomatic", "offerDrawAvailable": false, "pendingAutomatic": [
            "decisionId": decision, "currentStake": 32, "proposedStake": 64, "yourAnswer": answered]])
    }

    /// Black's game, won as the only one to continue, in a match to 15 that a smaller award leaves unfinished.
    @MainActor private static func finished(ready: [String: Bool]) throws -> [String: Any] {
        var game = try betweenGames(game(["offerDrawAvailable": false, "result": [
            "winner": "black", "reason": "opponentStopped", "awardHalfPoints": ["white": 0, "black": 64]]]),
                                    award: ["white": 0, "black": 20])
        var match = try XCTUnwrap(game["match"] as? [String: Any])
        match["ready"] = ready
        game["match"] = match
        return game
    }
}
