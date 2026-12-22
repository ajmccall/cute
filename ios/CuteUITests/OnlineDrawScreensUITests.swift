import XCTest

/// The draw offer screens as the design draws them (docs/design, screens 2.3, 3.3, 3.5 to 3.15, 4.3, 7.7 and 9.6), in
/// each image's own position and from Black's phone: the words, which buttons are live, the cube and the tags
/// (online-game#C35, C36, C39, C52, C55), with the board in one place throughout (local-game#C30). Each screen is
/// captured under its image's name, for comparing by eye.
final class OnlineDrawScreensUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    private static let afterE5 = "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2"
    private static let afterE4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1"
    private static let afterNf3 = "rnbqkbnr/pppp1ppp/8/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 1 2"
    private static let checked = "rnbqkbnr/ppp1pppp/8/1B1p4/4P3/8/PPPP1PPP/RNBQK1NR b KQkq - 1 2"

    /// What one screen shows. The offer action is Offer draw unless it says otherwise.
    private struct Screen {
        let name: String
        let game: [String: Any]
        let status: String
        var offer = "Offer draw"
        var offerLive = false
        var resignLive = true
        var cubeLive = false
        /// The strip with the turn's tag.
        var tagged: String? = "white"
        var answers: [String] = []
    }

    @MainActor func testEveryDrawOfferScreenMatchesItsImageAndTheBoardNeverMoves() throws {
        let yourOffer: [String: Any] = ["pendingDraw": Self.offer(by: "black")]
        let theirOffer: [String: Any] = ["pendingDraw": Self.offer(by: "white")]
        let answers = ["Accept draw", "Decline draw"]
        let screens = [
            Screen(name: "2.3-opponents-move", game: try Self.game(Self.afterE5), status: "White to move."),
            Screen(name: "3.5-you-offered-a-draw", game: try Self.game(Self.afterE4, yourOffer),
                   status: "Your move. You offered a draw. It stands until White answers or moves.",
                   offer: "Draw offered", tagged: "black"),
            Screen(name: "3.6-your-offer-stands", game: try Self.game(Self.afterE5, yourOffer),
                   status: "White to move. You offered a draw. If White moves instead, that declines it.",
                   offer: "Draw offered"),
            Screen(name: "3.7-answer-a-draw-offer", game: try Self.game(Self.afterNf3, theirOffer),
                   status: "White offered a draw. Your move. Or play on: a move or a double declines it.",
                   cubeLive: true, tagged: "black", answers: answers),
            Screen(name: "3.8-draw-declined", game: try Self.game(Self.afterE5, ["drawDeclined": true]),
                   status: "White to move. Draw declined. You can offer again on your next turn."),
            Screen(name: "3.9-declined-by-their-move",
                   game: try Self.game(Self.afterNf3, ["drawDeclined": true, "offerDrawAvailable": true]),
                   status: "Your move. Draw declined.", offerLive: true, cubeLive: true, tagged: "black"),
            Screen(name: "3.10-draw-agreed", game: try betweenGames(Self.game(Self.afterE5, [
                "result": ["winner": NSNull(), "reason": "agreedDraw", "awardHalfPoints": ["white": 4, "black": 4]],
            ]), award: ["white": 4, "black": 4]),
                   status: "Game over. Draw: 2 points each. Draw agreed. Ada not ready, Grace not ready.",
                   resignLive: false, tagged: nil, answers: ["Next game", "Leave match"]),
            Screen(name: "3.11-declined-before-you-moved", game: try Self.game(Self.afterE4, ["drawDeclined": true]),
                   status: "Your move. Draw declined. You can offer again on your next turn.",
                   cubeLive: true, tagged: "black"),
            Screen(name: "3.12-declined-with-check",
                   game: try Self.game(Self.checked, ["inCheck": true, "drawDeclined": true, "offerDrawAvailable": true]),
                   status: "Your move. Check. Draw declined.", offerLive: true, cubeLive: true, tagged: "black"),
            Screen(name: "3.13-answer-before-their-move", game: try Self.game(Self.afterE5, theirOffer),
                   status: "White offered a draw. White to move. Answer now, or wait for your move.", answers: answers),
            Screen(name: "3.14-answer-a-draw-offer-in-check",
                   game: try Self.game(Self.checked, theirOffer.merging(["inCheck": true]) { $1 }),
                   status: "White offered a draw. Your move. Check. Or play on: a move or a double declines it.",
                   cubeLive: true, tagged: "black", answers: answers),
            Screen(name: "4.3-both-continued", game: try Self.game("r2qr1k1/pp2bppp/2p2n2/8/2BP4/2P2N2/PP1N2PP/R2QR1K1 w - - 4 16", [
                "stake": 16, "nextDoubler": "white",
                "captures": ["white": ["pawn", "pawn", "knight", "bishop"], "black": ["pawn", "pawn", "bishop"]],
                "automaticOutcome": ["decisionId": "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90", "currentStake": 8, "proposedStake": 16,
                                     "choices": ["white": "continue", "black": "continue"], "outcome": "bothContinued"],
            ]), status: "White to move. Both continued."),
        ]
        let board = BoardRobot()
        var place: CGRect?
        for screen in screens {
            try board.launchOnline(screen.game)
            expect(screen, on: board, place: &place)
        }

        // 3.3: White's double of 4, taken.
        try board.launchOnline(Self.game(Self.afterE5, ["stake": 4, "nextDoubler": "white", "state": "awaitingDouble",
                                                       "pendingDouble": ["offerer": "white", "responder": "black"]]),
                               action: Self.game(Self.afterE5, ["revision": 21, "stake": 8]))
        board.expectStatus("White doubles to 8.")
        board.reveal([board.app.buttons["Take"]])
        board.app.buttons["Take"].tap()
        expect(Screen(name: "3.3-you-took", game: [:], status: "White to move. You took 8."), on: board, place: &place)

        // 3.15: the pawn on b2 promoting with White's offer open.
        try board.launchOnline(Self.game("r5k1/5ppp/8/8/8/8/1p3PPP/R5K1 b - - 0 30", theirOffer.merging([
            "legalMoves": ["queen", "rook", "bishop", "knight"].map { ["from": "b2", "to": "b1", "promotion": $0] },
            "captures": ["white": Array(repeating: "pawn", count: 4) + ["knight", "knight", "bishop", "bishop", "rook", "queen"],
                         "black": Array(repeating: "pawn", count: 5) + ["knight", "knight", "bishop", "bishop", "rook", "queen"]],
        ]) { $1 }))
        board.tap("b2", "b1")
        expect(Screen(name: "3.15-promotion-with-an-offer-open", game: [:],
                      status: "Promote pawn. Choosing a piece declines the draw.", resignLive: false, tagged: "black",
                      answers: ["Cancel: keep the pawn on b2"]), on: board, place: &place)
    }

    /// 7.7, at the largest accessibility text size.
    @MainActor func testAtTheLargestTextADrawOfferInCheckStacksUnderTheBoard() throws {
        let board = BoardRobot()
        board.app.launchArguments = StackedLayoutUITests.largestText
        try expectAnOfferInCheckStacks(on: board, named: "7.7-answer-a-draw-offer-in-check", fullWidthColumn: true)
    }

    /// 9.6, on a 375 × 667 phone.
    @MainActor func testOnAShortPhoneADrawOfferInCheckStacksUnderTheBoard() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.game(Self.checked))
        try XCTSkipUnless(StackedScreen(board).isShortPhone, "needs a 375 × 667 phone, such as the iPhone SE")
        try expectAnOfferInCheckStacks(on: board, named: "9.6-small-phone-answer-a-draw-offer-in-check", fullWidthColumn: false)
    }

    @MainActor private func expectAnOfferInCheckStacks(on board: BoardRobot, named name: String, fullWidthColumn: Bool) throws {
        try board.launchOnline(Self.game(Self.checked, ["inCheck": true, "pendingDraw": Self.offer(by: "white")]))
        board.expectStatus("White offered a draw. Your move. Check. Or play on: a move or a double declines it.")
        let screen = StackedScreen(board)
        screen.expectBoardOnTheFirstScreen()
        screen.expectActionsUnderTheBottomStrip(["Offer draw", "Resign", "More"], fullWidthColumn: fullWidthColumn)
        screen.expectBandAboveUnder(lastAction: "More", answers: ["Accept draw", "Decline draw"], fullWidthColumn: fullWidthColumn)
        XCTAssertFalse(board.app.buttons["Offer draw"].isEnabled)
        XCTAssertTrue(board.resign.isEnabled)
        XCTAssertTrue(board.cube.isEnabled)
        board.expectValue(of: "e8", "In check")
        board.attachScreenshot(named: "\(name)-first-screen", to: self)
        // On a short phone at the largest text size the band is taller than the screen, and scrolls.
        if !(screen.isShortPhone && fullWidthColumn) {
            board.reveal([board.app.staticTexts["status"]])
            board.attachScreenshot(named: "\(name)-band", to: self)
        }
        for answer in ["Accept draw", "Decline draw"] {
            let button = board.app.buttons[answer]
            board.reveal([button])
            XCTAssertTrue(button.isEnabled && button.isHittable, answer)
        }
        board.attachScreenshot(named: "\(name)-answers", to: self)
        try board.auditAccessibility()
    }

    @MainActor private func expect(_ screen: Screen, on board: BoardRobot, place: inout CGRect?,
                                   file: StaticString = #filePath, line: UInt = #line) {
        board.expectStatus(screen.status, file: file, line: line)
        StackedScreen(board).scrollToTop()
        board.attachScreenshot(named: screen.name, to: self)
        let frame = board.boardFrame
        XCTAssertEqual(frame, place ?? frame, "\(screen.name): the board moved", file: file, line: line)
        place = frame
        if screen.answers.first != "Next game" {
            XCTAssertEqual(board.app.buttons[screen.offer].isEnabled, screen.offerLive, "\(screen.name): \(screen.offer)",
                           file: file, line: line)
        }
        XCTAssertEqual(board.resign.isEnabled, screen.resignLive, "\(screen.name): Resign", file: file, line: line)
        XCTAssertTrue(board.moreButton.isEnabled, "\(screen.name): More", file: file, line: line)
        XCTAssertEqual(board.cube.isEnabled, screen.cubeLive, "\(screen.name): the cube", file: file, line: line)
        for strip in ["white", "black"] {
            XCTAssertEqual(board.tag(strip).exists, screen.tagged == strip, "\(screen.name): \(strip)'s tag", file: file, line: line)
        }
        for answer in ["Accept draw", "Decline draw"] where !screen.answers.contains(answer) {
            XCTAssertFalse(board.app.buttons[answer].exists, "\(screen.name): \(answer)", file: file, line: line)
        }
        for answer in screen.answers {
            XCTAssertTrue(board.app.buttons[answer].isEnabled, "\(screen.name): \(answer)", file: file, line: line)
        }
        if screen.answers.isEmpty { return }
        // Below the first screen where the bands stack.
        board.reveal(screen.answers.map { board.app.buttons[$0] }, file: file, line: line)
        if board.boardFrame != frame { board.attachScreenshot(named: "\(screen.name)-answers", to: self) }
    }

    /// Black's phone at the images' stake of 4, with Black next to double and no draw offer to make.
    @MainActor private static func game(_ fen: String, _ overrides: [String: Any] = [:]) throws -> [String: Any] {
        let blackToMove = fen.contains(" b ")
        return try BoardRobot.onlineGame(seat: "black", [
            "revision": 20, "fen": fen, "stake": 4, "nextDoubler": "black", "offerDrawAvailable": false,
            "legalMoves": blackToMove ? [["from": "g8", "to": "f6"]] : [[String: String]](),
        ].merging(overrides) { $1 })
    }

    private static func offer(by side: String) -> [String: Any] {
        ["offerId": "00000000-0000-4000-8000-000000000501", "offerer": side, "responder": side == "white" ? "black" : "white"]
    }
}
