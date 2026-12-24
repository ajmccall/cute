import XCTest

/// The online board as the game screen of Local game from this phone's point of view (online-game#C40): the board
/// keeps its place (local-game#C30), the reading order (C36), check on a mated king (C38), More and About
/// (online-game#C37, local-game#C33, C34), results with Play again and Home (online-game#C11), and Both
/// continued kept until the next automatic decision (online-game#C24).
final class OnlineGameScreenUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    private static let afterE4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1"
    private static let noMoves = [[String: String]]()

    // MARK: The board never moves (local-game#C30)

    @MainActor func testTheBoardKeepsItsPlaceAndSizeInEveryOnlineState() throws {
        try expectTheBoardKeepsItsPlace(BoardRobot())
    }

    @MainActor func testAtTheLargestTextSizeTheBoardKeepsItsPlaceInEveryOnlineState() throws {
        let board = BoardRobot()
        board.app.launchArguments = StackedLayoutUITests.largestText
        try expectTheBoardKeepsItsPlace(board)
    }

    /// Steps through every online state, from launches on the same phone and text size, and reads the board's frame
    /// in each from the top of the screen.
    @MainActor private func expectTheBoardKeepsItsPlace(_ board: BoardRobot) throws {
        try board.launchOnline(BoardRobot.onlineGame(), action: BoardRobot.onlineGame([
            "revision": 2, "fen": Self.afterE4, "legalMoves": Self.noMoves,
        ]), environment: ["CUTE_UITEST_HOLD_ACTION": "1"])
        board.expectStatus("Your move.")
        let screen = StackedScreen(board)
        let frame = board.boardFrame
        XCTAssertEqual(frame.width, board.app.windows.firstMatch.frame.width, accuracy: 0.5, "full width")
        func expectSamePlace(_ state: String, file: StaticString = #filePath, line: UInt = #line) {
            screen.scrollToTop()
            XCTAssertEqual(board.boardFrame, frame, state, file: file, line: line)
        }

        board.tap("e2")
        board.expectValue(of: "e2", "Selected")
        expectSamePlace("piece selected")
        board.reveal([board.resign])
        // The board isn't read while the confirmation is open over it, so it is measured first.
        let shown = board.boardFrame
        board.resign.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))
        // Over the board: from within its top half, or, taller than the board at the largest sizes, running on from it.
        let dialog = board.confirmation.frame
        XCTAssertTrue(dialog.minY >= shown.minY && dialog.minY < shown.midY && dialog.minX >= shown.minX
                      && dialog.maxX <= shown.maxX, "the confirmation \(dialog) over the board \(shown)")
        board.keepPlaying()
        expectSamePlace("after the confirmation")
        board.reveal([board.moreButton])
        board.moreButton.tap()
        XCTAssertTrue(board.more.waitForExistence(timeout: BoardRobot.settleTimeout))
        board.closeMore()
        expectSamePlace("after More")
        board.tap("e2", "e4")
        board.expectStatus("Checking your action…")
        expectSamePlace("unconfirmed move")
        let size = board.app.launchArguments.isEmpty ? "default" : "largest"
        board.attachScreenshot(named: "\(size)-2.4-sending-your-move-destination-marked", to: self)
        board.expectStatus("Black to move.")
        expectSamePlace("opponent's move")

        let states: [(String, [String: Any], String)] = [
            ("you doubled", try BoardRobot.onlineGame(Self.offered), "Waiting for Black. You doubled to 2."),
            ("a double to answer", try BoardRobot.onlineGame(seat: "black", Self.offered), "White doubles to 2."),
            ("check", try BoardRobot.onlineGame(seat: "black", ["fen": "4k3/8/8/8/8/8/4r3/4K3 w - - 0 1",
                                                                "inCheck": true, "legalMoves": Self.noMoves]),
             "White to move. Check."),
            ("automatic double", try Self.automaticDecision(yourAnswer: nil),
             "Your choice is private. Automatic double. If only one of you continues, they win 1 point."),
            ("automatic double answered", try Self.automaticDecision(yourAnswer: "stop"),
             "Waiting for Black. You chose Stop. If only one of you continues, they win 1 point."),
            ("draw offered", try BoardRobot.onlineFixtureGame("draw-offered"), "Your move. You offered a draw. It stands until Black answers or moves."),
            ("draw offered, after moving", try BoardRobot.onlineFixtureGame("draw-offer-moved"),
             "Black to move. You offered a draw. If Black moves instead, that declines it."),
            ("a draw to answer", try BoardRobot.onlineFixtureGame("draw-recipient-read"),
             "White offered a draw. White to move. Answer now, or wait for your move."),
            ("draw declined", try BoardRobot.onlineFixtureGame("draw-declined-offerer-read"),
             "Black to move. Draw declined. You can offer again on your next turn."),
            ("a draw to answer in check", try BoardRobot.onlineFixtureGame("draw-recipient-read-after-move", ["inCheck": true]),
             "White offered a draw. Your move. Check. Or play on: a move or a double declines it."),
            ("between games", try betweenGames(Self.blackResigned(), award: ["white": 2, "black": 0]),
             "Game over. You win 1 point. Black resigned."),
            ("waiting for the next game", try Self.readyForNextGame(),
             "Game over. Waiting for Black. Black resigned."),
            ("match over", try matchOver(Self.blackResigned(), winner: "white"),
             "Game over. You won the match. Black resigned."),
            ("match conceded", try matchOver(BoardRobot.onlineGame(), winner: "black", concession: true),
             "You conceded the match."),
            ("opponent conceded", try matchOver(BoardRobot.onlineGame(), winner: "white", concession: true),
             "You won by concession."),
        ]
        // The design's reference screen each state is captured as, for comparing by eye.
        let reference = ["between games": "8.3-game-over-match-goes-on",
                         "waiting for the next game": "8.4-waiting-for-the-next-game", "match over": "8.7-match-over",
                         "opponent conceded": "8.9-they-left-you-win"]
        for (state, game, status) in states {
            try board.launchOnline(game)
            board.expectStatus(status)
            expectSamePlace(state)
            if let name = reference[state] { board.attachScreenshot(named: "\(size)-\(name)", to: self) }
        }

        try board.launchOnline(BoardRobot.onlineGame(["fen": "4k3/P7/8/8/8/8/8/4K3 w - - 0 1", "legalMoves":
            ["queen", "rook", "bishop", "knight"].map { ["from": "a7", "to": "a8", "promotion": $0] }]))
        board.tap("a7", "a8")
        board.expectStatus("Promote pawn.")
        expectSamePlace("promotion")

        try board.launchOnline(BoardRobot.onlineGame(), environment: ["CUTE_UITEST_ONLINE_ACTION_RESULT": "offline"])
        board.tap("e2", "e4")
        board.expectStatus("Last confirmed position. Can’t reach the game.")
        expectSamePlace("offline")

        try board.launchOnline(BoardRobot.onlineGame(), environment: ["CUTE_UITEST_ONLINE_ACTION_RESULT": "rejected"])
        board.tap("e2", "e4")
        board.expectStatus("Action not applied.")
        expectSamePlace("action not applied")
    }

    /// White's game won by Black's resignation, before its match state is set.
    @MainActor private static func blackResigned() throws -> [String: Any] {
        try BoardRobot.onlineGame(["legalMoves": noMoves, "clocks": unequalClocks,
                                   "result": ["winner": "white", "reason": "resignation",
                                              "awardHalfPoints": ["white": 2, "black": 0]]])
    }

    /// A finished game's Clocks, told apart: on a short phone the accessibility audit scrolls back to a Clock left
    /// partly off the screen, which it finds by what it says.
    @MainActor private static var unequalClocks: [String: Any] {
        BoardRobot.clocks(white: 540_000, black: 480_000, running: nil)
    }

    /// Between games, once your Next game is confirmed and the opponent's isn't.
    @MainActor private static func readyForNextGame() throws -> [String: Any] {
        var game = try betweenGames(blackResigned(), award: ["white": 2, "black": 0])
        var match = try XCTUnwrap(game["match"] as? [String: Any])
        match["ready"] = ["white": true, "black": false]
        game["match"] = match
        return game
    }

    // MARK: Reading order (local-game#C36)

    @MainActor func testScreenReadersReadTheBandAboveTheStripsAndBoardThenTheActionsThenTheAnswers() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(seat: "black", Self.offered))
        board.expectStatus("White doubles to 2.")
        func names(_ snapshot: any XCUIElementSnapshot) -> [String] {
            let name = snapshot.identifier.isEmpty && snapshot.elementType == .button ? snapshot.label
                : snapshot.identifier
            return [name] + snapshot.children.flatMap(names)
        }
        let order = names(try board.app.snapshot())
        let expected = ["status", "strip-white", "boardSummary", "square-a1", "strip-black", "Offer draw", "Resign",
                        "More", "Take", "Decline"]
        let positions = expected.map { order.firstIndex(of: $0) }
        for (name, position) in zip(expected, positions) {
            XCTAssertNotNil(position, name)
        }
        let found = positions.compactMap { $0 }
        XCTAssertEqual(found, found.sorted(), "reading order \(expected) in \(order.filter { !$0.isEmpty })")
    }

    // MARK: Check on the result (local-game#C38)

    @MainActor func testAMatedKingKeepsItsCheckMarkOnTheResult() throws {
        let board = BoardRobot()
        try board.launchOnline(betweenGames(BoardRobot.onlineGame([
            "fen": "R3k3/8/4K3/8/8/8/8/8 b - - 0 1", "legalMoves": Self.noMoves,
            "result": ["winner": "white", "reason": "checkmate", "awardHalfPoints": ["white": 2, "black": 0]],
        ]), award: ["white": 2, "black": 0]))
        board.expectStatus("Game over. You win 1 point. Checkmate.")
        board.expectValue(of: "e8", "In check")
        board.expectCube("Final stake 1, to you.")
        board.reveal([board.app.staticTexts["status"]])
        board.attachScreenshot(named: "11.8-result-checkmate", to: self)
        try board.auditAccessibility()
    }

    // MARK: Results (online-game#C11)

    @MainActor func testHomeOnTheFinishedBoardGoesHome() throws {
        let board = BoardRobot()
        try board.launchOnline(matchOver(BoardRobot.onlineGame(seat: "black", [
            "legalMoves": Self.noMoves, "clocks": Self.unequalClocks,
            "result": ["winner": "black", "reason": "resignation", "awardHalfPoints": ["white": 0, "black": 2]],
        ]), winner: "black"))
        board.expectStatus("Game over. You won the match. White resigned.")
        let join = board.app.buttons["Play again"], home = board.app.buttons["Home"]
        board.reveal([join, home])
        XCTAssertGreaterThan(join.frame.minY, board.resign.frame.maxY, "in the answer row, under the actions")
        XCTAssertFalse(board.resign.isEnabled)
        board.attachScreenshot(named: "11.10-result-they-resigned", to: self)
        try board.auditAccessibility()
        home.tap()
        XCTAssertTrue(Home(board.app).lockup.waitForExistence(timeout: BoardRobot.settleTimeout), "Home")
        XCTAssertFalse(board.app.staticTexts["status"].exists)
    }

    // MARK: Between games (online-game#C44, C47)

    @MainActor func testBetweenGamesNextGameWaitsForTheOpponentAndLeaveMatchAsksOverTheBoard() throws {
        let board = BoardRobot()
        try board.launchOnline(betweenGames(Self.blackResigned(), award: ["white": 2, "black": 0]),
                               action: Self.readyForNextGame().merging(["revision": 2]) { $1 })
        board.expectStatus("Game over. You win 1 point. Black resigned.")
        let next = board.app.buttons["Next game"], leave = board.app.buttons["Leave match"]
        board.reveal([next, leave])
        XCTAssertGreaterThan(next.frame.minY, board.resign.frame.maxY, "in the answer row, under the actions")
        XCTAssertFalse(board.resign.isEnabled)
        let leaveFrame = leave.frame
        leave.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))
        XCTAssertTrue(board.confirmation.staticTexts["Leave this match?"].exists)
        XCTAssertTrue(board.confirmation.buttons["Leave match"].exists)
        XCTAssertEqual(board.confirmation.staticTexts["consequence"].label,
                       "You will lose the match. No points are awarded for an unfinished game.")
        XCTAssertLessThan(board.confirmation.frame.maxY, leaveFrame.minY, "Over the board, not where Leave match was")
        try board.auditAccessibility()
        board.keepPlaying()
        board.expectStatus("Game over. You win 1 point. Black resigned.")
        board.handOver()
        next.tap()
        board.expectStatus("Game over. Waiting for Black. Black resigned.")
        XCTAssertFalse(board.app.buttons["Next game"].exists)
        XCTAssertTrue(board.app.buttons["Leave match"].wait(for: \.isEnabled, toEqual: true,
                                                            timeout: BoardRobot.settleTimeout), "Leave match stays live")
        try board.auditAccessibility()
    }

    // MARK: Both continued (online-game#C24)

    @MainActor func testBothContinuedStaysUnderTheTurnUntilTheNextAutomaticDecisionIncludingOnReturn() throws {
        let board = BoardRobot()
        let continued = try Self.bothContinued(revision: 14, fen: nil)
        let blackMoved = try Self.bothContinued(
            revision: 15, fen: "r1bqkb1r/1ppppp2/p1n2np1/6Bp/8/2NPPN2/PPP1BPPP/R2QK2R w KQkq h6 0 7")
        try board.launchOnline(continued, poll: blackMoved)
        board.expectStatus("Black to move. Both continued.")
        board.expectCube("Doubling cube at 2, free.")
        // The next move keeps it, and so does coming back to the board.
        board.expectStatus("Your move. Both continued.")
        try board.launchOnline(blackMoved)
        board.expectStatus("Your move. Both continued.")
        // The next automatic decision replaces it.
        var next = try Self.automaticDecision(yourAnswer: nil)
        next["revision"] = 20
        next["stake"] = 2
        next["automaticOutcome"] = blackMoved["automaticOutcome"]
        next["pendingAutomatic"] = (next["pendingAutomatic"] as? [String: Any] ?? [:])
            .merging(["decisionId": "0a7c4a51-0b3f-4f6e-8a3a-6f2b1c9d8e70", "currentStake": 2, "proposedStake": 4]) { $1 }
        try board.launchOnline(next)
        board.expectStatus("Your choice is private. Automatic double. If only one of you continues, they win 2 points.")
        XCTAssertFalse(board.app.staticTexts["Both continued"].exists)
    }

    // MARK: More and About (online-game#C37, local-game#C33, C34)

    @MainActor func testMoreShowsAutomaticDoublesAlwaysOnAndAboutWithNoSwitch() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame())
        board.expectStatus("Your move.")
        let frame = board.boardFrame
        openMore(board)
        let more = board.more
        XCTAssertTrue(more.staticTexts["More"].exists)
        XCTAssertTrue(more.buttons["Done"].exists)
        // Settings, with Automatic doubles shown as always on and no switch; This match, with Leave match; Help, with
        // About as the row nearest the bottom edge.
        let rows = [more.staticTexts["Settings"], Self.alwaysOn(board), more.staticTexts["This match"],
                    more.buttons["Leave match"], more.staticTexts["Help"], more.buttons["About Chess Up to 11"]]
        for row in rows { XCTAssertTrue(row.exists, row.description) }
        for (upper, lower) in zip(rows, rows.dropFirst()) {
            XCTAssertLessThan(upper.frame.minY, lower.frame.minY, "\(upper.label) above \(lower.label)")
        }
        XCTAssertEqual(more.switches.count, 0, "no switch")
        XCTAssertFalse(more.buttons["New match"].exists)
        let window = board.app.windows.firstMatch.frame
        XCTAssertEqual(more.frame.maxY, window.maxY, accuracy: 1)
        XCTAssertLessThan(window.maxY - rows.last!.frame.maxY, 120, "About is the row nearest the bottom edge")
        XCTAssertEqual(board.app.descendants(matching: .any).matching(MoreUITests.oldName).count, 0)
        board.attachScreenshot(named: "5.6-more", to: self)
        try board.auditAccessibility()

        // About, then Back to More, then Done: nothing has changed.
        more.buttons["About Chess Up to 11"].tap()
        let heading = board.app.descendants(matching: .any)["Chess Up to 11"]
        XCTAssertTrue(heading.waitForExistence(timeout: BoardRobot.settleTimeout))
        XCTAssertTrue(board.app.buttons["Space Grotesk"].exists)
        XCTAssertTrue(board.app.buttons["IBM Plex Mono"].exists)
        board.attachScreenshot(named: "5.7-about", to: self)
        board.app.navigationBars.buttons["More"].tap()
        XCTAssertTrue(Self.alwaysOn(board).waitForExistence(timeout: BoardRobot.settleTimeout))
        board.closeMore()
        board.expectStatus("Your move.")
        XCTAssertEqual(board.boardFrame, frame)
    }

    @MainActor func testWhileADoubleWaitsMoreOpensWithNothingToChange() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(Self.offered))
        board.expectStatus("Waiting for Black. You doubled to 2.")
        XCTAssertTrue(board.moreButton.isEnabled)
        openMore(board)
        // The rule is on in every online game, so there is no switch to change while the decision waits.
        XCTAssertTrue(Self.alwaysOn(board).exists)
        XCTAssertEqual(board.more.switches.count, 0)
        board.closeMore()
        board.expectStatus("Waiting for Black. You doubled to 2.")
        XCTAssertFalse(board.more.exists)
    }

    @MainActor private func openMore(_ board: BoardRobot, file: StaticString = #filePath, line: UInt = #line) {
        board.reveal([board.moreButton])
        board.moreButton.tap()
        XCTAssertTrue(board.more.waitForExistence(timeout: BoardRobot.settleTimeout), "More", file: file, line: line)
        XCTAssertTrue(Self.alwaysOn(board).waitForExistence(timeout: BoardRobot.settleTimeout), file: file, line: line)
    }

    /// More's Settings row online, as screen readers read it: its name, its description and its setting, written out
    /// with no switch.
    @MainActor private static func alwaysOn(_ board: BoardRobot) -> XCUIElement {
        board.more.staticTexts["Automatic doubles, Always on in online games., Always on"]
    }

    // MARK: Fixtures

    /// White's double, waiting for Black's answer.
    private static var offered: [String: Any] {
        ["revision": 2, "state": "awaitingDouble", "legalMoves": noMoves,
         "pendingDouble": ["offerer": "white", "responder": "black"]]
    }

    /// The contract's live automatic decision on White's seat, with its answer as given.
    @MainActor private static func automaticDecision(yourAnswer: String?) throws -> [String: Any] {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "automatic-triggered", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let response = try XCTUnwrap(fixture["response"] as? [String: Any])
        var game = try XCTUnwrap(response["game"] as? [String: Any])
        game["seat"] = "white"
        var automatic = try XCTUnwrap(game["pendingAutomatic"] as? [String: Any])
        automatic["yourAnswer"] = yourAnswer ?? NSNull()
        game["pendingAutomatic"] = automatic
        return game
    }

    /// Play after both seats continued the contract's automatic decision, at the doubled stake.
    @MainActor private static func bothContinued(revision: Int, fen: String?) throws -> [String: Any] {
        var game = try automaticDecision(yourAnswer: nil)
        game["revision"] = revision
        game["state"] = "playing"
        game["stake"] = 2
        game["pendingAutomatic"] = NSNull()
        game["offerDrawAvailable"] = true
        game["automaticOutcome"] = ["decisionId": "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90",
                                    "currentStake": 1, "proposedStake": 2,
                                    "choices": ["white": "continue", "black": "continue"], "outcome": "bothContinued"]
        if let fen {
            game["fen"] = fen
            game["legalMoves"] = noMoves
        }
        return game
    }
}
