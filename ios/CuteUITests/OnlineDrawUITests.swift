import XCTest

/// Online draw offers while play goes on (online-game#C51 to C58, C72 and C73): the offer on each phone before and
/// after the offerer moves, each way of declining, and the ways an offer closes without one. Driven through the real
/// screens with the contract's snapshots; `OnlineDrawScreensUITests` compares the screens with the design.
final class OnlineDrawUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    // MARK: The offerer

    @MainActor func testTheOffererOffersAndMovesWithTheOfferStillOpen() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineFixtureGame("lookup-playing"), actions: [
            "offerDraw": BoardRobot.onlineFixtureGame("draw-offered"),
            "move": BoardRobot.onlineFixtureGame("draw-offer-moved"),
        ])
        board.expectStatus("Your move.")
        XCTAssertTrue(board.cube.isEnabled)
        let offerDraw = board.app.buttons["Offer draw"]
        board.reveal([offerDraw])
        XCTAssertTrue(offerDraw.isEnabled)
        offerDraw.tap()

        board.expectStatus("Your move. You offered a draw. It stands until Black answers or moves.")
        XCTAssertFalse(board.confirmation.exists, "Offering asks nothing first")
        XCTAssertFalse(board.app.buttons["Accept draw"].exists, "Only the recipient answers")
        XCTAssertFalse(board.app.buttons["Decline draw"].exists)
        XCTAssertFalse(offerDraw.exists, "The paused action says the offer is open")
        XCTAssertFalse(board.app.buttons["Draw offered"].isEnabled)
        XCTAssertFalse(board.cube.isEnabled, "The offerer can't double until the offer closes")
        XCTAssertTrue(board.resign.isEnabled)
        XCTAssertTrue(board.moreButton.isEnabled)
        board.expectLabel(of: board.tag("white"), "Your move", "your tag")
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C51-C52-offerer-before-moving", to: self)

        board.tap("g1")
        board.expectValue(of: "g1", "Selected")
        board.expectLegalDestinations(["f3", "h3"])
        board.tap("f3")
        board.expectStatus("Black to move. You offered a draw. If Black moves instead, that declines it.")
        XCTAssertFalse(board.confirmation.exists, "The move is played at once")
        board.expectSquare("f3", "f3, White knight")
        board.expectSquare("g1", "g1, Empty")
        board.expectLabel(of: board.tag("black"), "To move", "their tag")
        board.expectAnnouncedOnce("Black to move.")
        XCTAssertEqual(board.announcements.filter { $0.contains("offered a draw") }, ["Your move. You offered a draw. It stands until Black answers or moves."],
                       "The offer isn't announced again when the turn changes")
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C52-C72-offerer-after-moving", to: self)
    }

    @MainActor func testADeclineKeepsTheOfferersSelectionAndSaysSoUntilTheyMove() throws {
        let board = BoardRobot()
        let moved = try BoardRobot.onlineFixtureGame("draw-offer-moved", ["revision": 4, "pendingDraw": NSNull()])
        try board.launchOnline(BoardRobot.onlineFixtureGame("draw-offered"), actions: ["move": moved],
                               poll: Self.declinedBeforeMoving(), afterLookups: 5)
        board.expectStatus("Your move. You offered a draw. It stands until Black answers or moves.")
        board.tap("g1")
        board.expectValue(of: "g1", "Selected")
        board.expectStatus("Your move. Draw declined. You can offer again on your next turn.")
        board.expectValue(of: "g1", "Selected")
        board.expectValue(of: "f3", "Legal destination")
        board.expectAnnouncedOnce("Your move. Draw declined. You can offer again on your next turn.")
        XCTAssertFalse(board.app.buttons["Offer draw"].isEnabled, "Only on a later turn of theirs")
        XCTAssertTrue(board.cube.isEnabled, "They may double again")
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C55-declined-with-a-piece-selected", to: self)
        board.tap("f3")
        board.expectStatus("Black to move.")
    }

    @MainActor func testADeclineKeepsTheOfferersPromotionChoice() throws {
        let board = BoardRobot()
        let promoted = try Self.declinedBeforeMoving(Self.whitePromotes.merging([
            "revision": 4, "fen": "N3k3/8/8/8/8/8/8/4K3 b - - 0 1", "legalMoves": [[String: String]](),
            "drawDeclined": false,
        ]) { $1 })
        try board.launchOnline(BoardRobot.onlineFixtureGame("draw-offered", Self.whitePromotes), actions: ["move": promoted],
                               poll: Self.declinedBeforeMoving(Self.whitePromotes), afterLookups: 5)
        board.expectStatus("Your move. You offered a draw. It stands until Black answers or moves.")
        board.tap("a7", "a8")
        board.expectStatus("Promote pawn.")
        board.attachScreenshot(named: "online-game-C55-offerer-promotion-with-offer-open", to: self)
        // The decline arrives behind the choice, which stays open.
        XCTAssertFalse(board.app.buttons["Draw offered"].isEnabled)
        XCTAssertTrue(board.app.buttons["Offer draw"].waitForExistence(timeout: 20), "the offer has closed")
        board.expectStatus("Promote pawn.")
        let knight = board.app.descendants(matching: .any)["promotion"].buttons["Knight"]
        XCTAssertTrue(knight.waitForExistence(timeout: BoardRobot.settleTimeout))
        knight.tap()
        board.expectStatus("Black to move.")
        board.expectSquare("a8", "a8, White knight")
    }

    @MainActor func testCheckIsReadWithTheOfferAndWithItsDecline() throws {
        let board = BoardRobot()
        let offererChecked: [String: Any] = [
            "fen": "rnbqk1nr/pppp1ppp/4p3/8/1bPP4/8/PP2PPPP/RNBQKBNR w KQkq - 1 3", "inCheck": true,
            "legalMoves": [["from": "b1", "to": "c3"], ["from": "b1", "to": "d2"], ["from": "c1", "to": "d2"]],
        ]
        try board.launchOnline(BoardRobot.onlineFixtureGame("draw-offered", offererChecked))
        board.expectStatus("Your move. Check. You offered a draw. It stands until Black answers or moves.")
        XCTAssertTrue(board.app.staticTexts["Check · You offered a draw"].exists)
        board.expectValue(of: "e1", "In check")
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C52-offerer-in-check", to: self)

        try board.launchOnline(Self.declinedBeforeMoving(offererChecked))
        board.expectStatus("Your move. Check. Draw declined. You can offer again on your next turn.")
        XCTAssertTrue(board.app.staticTexts["Check · Draw declined."].exists)
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C55-declined-in-check", to: self)

        try board.launchOnline(BoardRobot.onlineFixtureGame("draw-recipient-read-after-move", [
            "fen": "rnbqkbnr/ppp2ppp/3p4/1B2p3/4P3/2N5/PPPP1PPP/R1BQK1NR b KQkq - 1 3", "inCheck": true,
            "legalMoves": [["from": "c7", "to": "c6"], ["from": "b8", "to": "c6"], ["from": "c8", "to": "d7"]],
        ]))
        board.expectStatus("White offered a draw. Your move. Check. Or play on: a move or a double declines it.")
        XCTAssertTrue(board.app.staticTexts["Your move · Check"].exists)
        board.expectValue(of: "e8", "In check")
        XCTAssertTrue(board.app.buttons["Accept draw"].isEnabled)
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C52-recipient-in-check", to: self)
    }

    @MainActor func testBlacksDoubleAndWhitesTakeShowTheirOwnMessagesOverDrawDeclined() throws {
        let taken = try BoardRobot.onlineFixtureGame("draw-declined-offerer-read",
                                                     ["revision": 5, "stake": 2, "nextDoubler": "white"])
        let blackMoved = try BoardRobot.onlineFixtureGame("draw-declined-by-move-offerer-read",
                                                          ["revision": 6, "stake": 2, "nextDoubler": "white"])
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineFixtureGame("draw-declined-by-double-offerer-read"), actions: ["take": taken],
                               poll: blackMoved, afterLookups: 7)
        board.expectStatus("Black doubles to 2.")
        board.attachScreenshot(named: "online-game-C55-declined-by-doubling", to: self)
        let take = board.app.buttons["Take"]
        board.reveal([take])
        take.tap()
        board.expectStatus("Black to move. You took 2.")
        expectation(for: NSPredicate(format: "label == %@", "Your move. Draw declined."), evaluatedWith: board.app.staticTexts["status"])
        waitForExpectations(timeout: 30)
        XCTAssertTrue(board.app.buttons["Offer draw"].isEnabled, "They may offer again on a later turn")
        board.attachScreenshot(named: "online-game-C55-declined-after-the-take", to: self)
    }

    @MainActor func testAMoveThatTriggersAnAutomaticDoubleShowsOnlyTheDecision() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineFixtureGame("draw-offered"),
                               actions: ["move": BoardRobot.onlineFixtureGame("draw-closed-by-automatic")])
        board.expectStatus("Your move. You offered a draw. It stands until Black answers or moves.")
        board.tap("g1", "f3")
        board.expectStatus("Your choice is private. Automatic double. If only one of you continues, they win 1 point.")
        XCTAssertTrue(board.app.buttons["Continue"].exists && board.app.buttons["Stop"].exists)
        XCTAssertFalse(board.app.buttons["Offer draw"].isEnabled)
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C73-automatic-double-closes-the-offer", to: self)
    }

    // MARK: The recipient

    @MainActor func testTheRecipientCanAnswerBeforeAndAfterTheOffererMoves() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineFixtureGame("draw-recipient-read"),
                               poll: BoardRobot.onlineFixtureGame("draw-recipient-read-after-move"), afterLookups: 6)
        board.expectStatus("White offered a draw. White to move. Answer now, or wait for your move.")
        let accept = board.app.buttons["Accept draw"], decline = board.app.buttons["Decline draw"]
        XCTAssertEqual(accept.value as? String, "Draw: half a point each")
        XCTAssertEqual(decline.value as? String, "Play on")
        XCTAssertTrue(board.app.staticTexts["Draw: ½ point each"].exists)
        XCTAssertTrue(accept.isEnabled && decline.isEnabled)
        XCTAssertFalse(board.app.buttons["Offer draw"].isEnabled)
        XCTAssertFalse(board.cube.isEnabled)
        XCTAssertTrue(board.resign.isEnabled, "On the opponent's turn too")
        board.expectLabel(of: board.tag("white"), "To move", "their tag")
        board.tap("e7")
        XCTAssertNotEqual(board.square("e7").value as? String, "Selected", "Not their turn")
        board.attachScreenshot(named: "online-game-C52-recipient-before-the-offerer-moves", to: self)

        board.expectStatus("White offered a draw. Your move. Or play on: a move or a double declines it.")
        board.expectSquare("f3", "f3, White knight")
        XCTAssertTrue(accept.isEnabled && decline.isEnabled)
        XCTAssertTrue(board.cube.isEnabled)
        XCTAssertFalse(board.app.buttons["Offer draw"].isEnabled, "Not while an offer is open")
        board.expectLabel(of: board.tag("black"), "Your move", "your tag")
        board.tap("e7")
        board.expectValue(of: "e7", "Selected")
        board.expectAnnouncedOnce("Your move.")
        XCTAssertEqual(board.announcements.filter { $0.contains("offered a draw") },
                       ["White offered a draw. White to move. Accept draw: half a point each. "
                        + "Decline draw: play on. A move or a double also declines it."],
                       "A new offer is announced once, with its choices")
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C52-C72-recipient-after-the-offerer-moves", to: self)
    }

    @MainActor func testAcceptingAwardsHalfTheStakeOnTheBoardWithTheOfferersMove() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineFixtureGame("draw-recipient-read-after-move"),
                               actions: ["acceptDraw": BoardRobot.onlineFixtureGame("draw-accepted")])
        board.expectStatus("White offered a draw. Your move. Or play on: a move or a double declines it.")
        let accept = board.app.buttons["Accept draw"]
        board.reveal([accept, board.app.buttons["Decline draw"]])
        accept.tap()
        board.expectStatus("Game over. Draw: half a point each. Draw agreed. Ada not ready, Grace not ready.")
        board.expectLabel(of: board.strip("black"), "You, Black, half a point", "your strip")
        board.expectLabel(of: board.strip("white"), "Ada is White, half a point", "the opponent's strip")
        board.expectSquare("f3", "f3, White knight")
        XCTAssertTrue(board.app.buttons["Next game"].exists)
        XCTAssertFalse(accept.exists)
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C54-agreed-draw", to: self)
    }

    @MainActor func testAgreedDrawThatReachesTheTargetShowsTheMatchOverState() throws {
        let acceptedGame = try BoardRobot.onlineFixtureGame("draw-accepted", [
            "state": "matchOver", "stake": 2,
            "result": ["winner": NSNull(), "reason": "agreedDraw", "awardHalfPoints": ["white": 2, "black": 2]],
            "match": ["id": "00000000-0000-4000-8000-000000000201", "target": 15,
                      "scoreHalfPoints": ["white": 30, "black": 30], "ready": NSNull(),
                      "result": ["winner": NSNull(), "reason": "targetReached"]],
        ])
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineFixtureGame("draw-recipient-read"), actions: ["acceptDraw": acceptedGame])
        let accept = board.app.buttons["Accept draw"]
        XCTAssertTrue(accept.waitForExistence(timeout: BoardRobot.settleTimeout))
        board.reveal([accept])
        accept.tap()
        board.expectStatus("Game over. Match drawn. Draw agreed.")
        board.expectLabel(of: board.strip("black"), "You, Black, 15 points", "your strip")
        board.expectLabel(of: board.strip("white"), "Ada is White, 15 points", "the opponent's strip")
        XCTAssertTrue(board.app.buttons["Play again"].exists)
        XCTAssertFalse(board.app.buttons["Next game"].exists)
        XCTAssertFalse(board.app.buttons["Leave match"].exists)
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C54-agreed-draw-match-over", to: self)
    }

    @MainActor func testDeclineDrawMovingAndDoublingEachDeclineForTheRecipient() throws {
        let decline: (BoardRobot) -> XCUIElement = { $0.app.buttons["Decline draw"] }
        func open() throws -> BoardRobot {
            let board = BoardRobot()
            try board.launchOnline(BoardRobot.onlineFixtureGame("draw-recipient-read-after-move"), actions: [
                "declineDraw": BoardRobot.onlineFixtureGame("draw-declined"),
                "move": BoardRobot.onlineFixtureGame("draw-declined-by-move"),
                "offerDouble": BoardRobot.onlineFixtureGame("draw-declined-by-double"),
            ])
            board.expectStatus("White offered a draw. Your move. Or play on: a move or a double declines it.")
            return board
        }
        let declining = try open()
        declining.reveal([decline(declining)])
        decline(declining).tap()
        declining.expectStatus("Your move.")
        XCTAssertFalse(decline(declining).exists)
        XCTAssertTrue(declining.app.buttons["Offer draw"].isEnabled, "It is now the recipient's own turn to offer")

        let moving = try open()
        moving.tap("e7", "e5")
        moving.expectStatus("White to move.")
        moving.expectSquare("e5", "e5, Black pawn")
        XCTAssertFalse(decline(moving).exists)

        let doubling = try open()
        doubling.doubleTapCube()
        doubling.expectStatus("Waiting for White. You doubled to 2.")
        XCTAssertFalse(decline(doubling).exists)
    }

    @MainActor func testPromotionsCancelTakesTheAnswersPlaceAndTheyReturn() throws {
        let promotion: [String: Any] = [
            "fen": "4k3/8/8/8/8/8/1p6/N3K3 b - - 0 1", "inCheck": false,
            "legalMoves": ["queen", "rook", "bishop", "knight"].map { ["from": "b2", "to": "a1", "promotion": $0] },
        ]
        let promoted = try BoardRobot.onlineFixtureGame("draw-declined-by-move", [
            "fen": "4k3/8/8/8/8/8/8/n3K3 w - - 0 2", "legalMoves": [[String: String]]()])
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineFixtureGame("draw-recipient-read-after-move", promotion),
                               actions: ["move": promoted])
        board.expectStatus("White offered a draw. Your move. Or play on: a move or a double declines it.")
        let accept = board.app.buttons["Accept draw"], decline = board.app.buttons["Decline draw"]
        board.tap("b2", "a1")
        board.expectStatus("Promote pawn. Choosing a piece declines the draw.")
        let cancel = board.app.buttons["Cancel: keep the pawn on b2"]
        XCTAssertTrue(cancel.waitForExistence(timeout: BoardRobot.settleTimeout))
        XCTAssertFalse(accept.exists)
        XCTAssertFalse(decline.exists)
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C36-recipient-promotion-with-offer-open", to: self)
        cancel.tap()
        board.expectStatus("White offered a draw. Your move. Or play on: a move or a double declines it.")
        XCTAssertTrue(accept.isEnabled && decline.isEnabled)
        board.expectSquare("b2", "b2, Black pawn")
        XCTAssertEqual(board.announcements.filter { $0.contains("offered a draw") }.count, 1)

        board.tap("b2", "a1")
        let knight = board.app.descendants(matching: .any)["promotion"].buttons["Knight"]
        XCTAssertTrue(knight.waitForExistence(timeout: BoardRobot.settleTimeout))
        knight.tap()
        board.expectStatus("White to move.")
        board.expectSquare("a1", "a1, Black knight")
        XCTAssertFalse(accept.exists)
    }

    @MainActor func testAnAnswerThatArrivesTooLateChangesNothing() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineFixtureGame("draw-recipient-read"), environment: [
            "CUTE_UITEST_ONLINE_REJECT_ACTIONS": #"["acceptDraw"]"#,
            "CUTE_UITEST_ONLINE_AFTER_REJECT_REPLY": try OnlineMatchUITests.json([
                "game": BoardRobot.onlineFixtureGame("draw-closed-by-automatic", ["seat": "black"])]),
        ])
        let accept = board.app.buttons["Accept draw"]
        XCTAssertTrue(accept.waitForExistence(timeout: BoardRobot.settleTimeout))
        board.reveal([accept])
        accept.tap()
        board.expectStatus("Your choice is private. Automatic double. Action not applied. "
                           + "If only one of you continues, they win 1 point.")
        board.expectLabel(of: board.strip("black"), "You, Black, 0 points", "your strip")
        XCTAssertFalse(accept.exists)
        board.attachScreenshot(named: "online-game-C57-late-answer", to: self)
    }

    // MARK: One message at a time (online-game#C10, C24, C38)

    @MainActor func testADrawOfferEndsATakesMessageForTheTaker() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineFixtureGame("draw-recipient-read", [
            "state": "awaitingDouble", "pendingDraw": NSNull(), "pendingDouble": ["offerer": "white", "responder": "black"]]),
                               actions: ["take": Self.taken(["revision": 3, "pendingDraw": NSNull()]),
                                         "declineDraw": Self.taken(["revision": 5, "pendingDraw": NSNull()])],
                               poll: Self.taken(["revision": 4]), afterLookups: 8)
        board.expectStatus("White doubles to 2.")
        board.reveal([board.app.buttons["Take"]])
        board.app.buttons["Take"].tap()
        board.expectStatus("White to move. You took 2.")
        XCTAssertTrue(board.app.buttons["Decline draw"].waitForExistence(timeout: 30))
        board.expectStatus("White offered a draw. White to move. Answer now, or wait for your move.")
        board.attachScreenshot(named: "online-game-C10-take-then-offer-recipient", to: self)
        board.reveal([board.app.buttons["Decline draw"]])
        board.app.buttons["Decline draw"].tap()
        board.expectStatus("White to move.")
        StackedScreen(board).scrollToTop()
        board.attachScreenshot(named: "online-game-C10-take-then-offer-then-decline-recipient", to: self)
        XCTAssertEqual(board.announcements.filter { $0.contains("took") }, ["White to move. You took 2."])
    }

    @MainActor func testBothContinuedGivesWayToADrawOfferOnEachPhone() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineFixtureGame("lookup-playing", Self.bothContinued),
                               actions: ["offerDraw": BoardRobot.onlineFixtureGame("draw-offered", Self.bothContinued),
                                         "move": BoardRobot.onlineFixtureGame("draw-offer-moved", Self.bothContinued)])
        board.expectStatus("Your move. Both continued.")
        board.reveal([board.app.buttons["Offer draw"]])
        board.app.buttons["Offer draw"].tap()
        board.expectStatus("Your move. You offered a draw. It stands until Black answers or moves.")
        StackedScreen(board).scrollToTop()
        board.attachScreenshot(named: "online-game-C24-both-continued-then-offer-offerer", to: self)
        board.tap("g1", "f3")
        board.expectStatus("Black to move. You offered a draw. If Black moves instead, that declines it.")
        board.expectAnnouncedOnce("Black to move.")
        XCTAssertEqual(board.announcements.filter { $0.contains("Both continued") }, ["Your move. Both continued."])

        try board.launchOnline(BoardRobot.onlineFixtureGame("draw-recipient-read", Self.bothContinued),
                               actions: ["declineDraw": BoardRobot.onlineFixtureGame("draw-recipient-read", Self.bothContinued
                                   .merging(["revision": 3, "pendingDraw": NSNull()]) { $1 })])
        board.expectStatus("White offered a draw. White to move. Answer now, or wait for your move.")
        board.attachScreenshot(named: "online-game-C24-both-continued-then-offer-recipient", to: self)
        board.reveal([board.app.buttons["Decline draw"]])
        board.app.buttons["Decline draw"].tap()
        board.expectStatus("White to move. Both continued.")
        StackedScreen(board).scrollToTop()
        board.attachScreenshot(named: "online-game-C24-both-continued-returns-after-the-decline", to: self)
    }

    @MainActor func testARejectedActionKeepsEachDrawMessageWithTheBoardInPlace() throws {
        for (name, game, move, status, announced) in [
            ("recipient", try BoardRobot.onlineFixtureGame("draw-recipient-read-after-move"), ["e7", "e5"],
             "White offered a draw. Action not applied. Your move. Or play on: a move or a double declines it.",
             "Action not applied. Your move."),
            ("offerer", try BoardRobot.onlineFixtureGame("draw-offered"), ["g1", "f3"],
             "Action not applied. You offered a draw. It stands until Black answers or moves.",
             "Action not applied. Your move."),
            ("declined", try Self.declinedBeforeMoving(), ["g1", "f3"],
             "Action not applied. Draw declined. You can offer again on your next turn.",
             "Action not applied. Draw declined. You can offer again on your next turn."),
        ] {
            let board = BoardRobot()
            try board.launchOnline(game, environment: ["CUTE_UITEST_ONLINE_ACTION_RESULT": "rejected"])
            let frame = board.boardFrame
            for square in move { board.tap(square) }
            board.expectStatus(status)
            XCTAssertEqual(board.app.buttons["Accept draw"].exists, name == "recipient")
            board.expectAnnouncedOnce(announced)
            StackedScreen(board).scrollToTop()
            XCTAssertEqual(board.boardFrame, frame, "\(name): the board moved")
            board.attachScreenshot(named: "online-game-C38-rejected-\(name)", to: self)
            try board.auditAccessibility()
        }
    }

    @MainActor func testAnOfferThatArrivesWithARejectedActionIsStillAnnouncedInFull() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(seat: "black", ["legalMoves": [[String: String]]()]), environment: [
            "CUTE_UITEST_ONLINE_REJECT_ACTIONS": #"["resign"]"#,
            "CUTE_UITEST_ONLINE_AFTER_REJECT_REPLY": try OnlineMatchUITests.json([
                "game": BoardRobot.onlineFixtureGame("draw-recipient-read")]),
        ])
        board.expectStatus("White to move.")
        board.reveal([board.resign])
        board.resign.tap()
        board.confirm()
        board.expectStatus("White offered a draw. Action not applied. White to move. Answer now, or wait for your move.")
        board.expectAnnouncedOnce("Action not applied. White offered a draw. White to move. Accept draw: half a point each. "
                                  + "Decline draw: play on. A move or a double also declines it.")
        StackedScreen(board).scrollToTop()
        board.attachScreenshot(named: "online-game-C38-C58-rejected-with-a-new-offer", to: self)
    }

    /// Returning to the app isn't opening the board again.
    @MainActor func testAnOpenOfferIsAnnouncedInFullEachTimeTheBoardOpens() throws {
        for (fixture, offer, turn) in [
            ("draw-offered", "Your move. You offered a draw. It stands until Black answers or moves.", "Your move."),
            ("draw-recipient-read", "White offered a draw. White to move. Accept draw: half a point each. "
                + "Decline draw: play on. A move or a double also declines it.", "White to move."),
        ] {
            let board = BoardRobot(), app = board.app
            try board.launchOnline(BoardRobot.onlineFixtureGame(fixture))
            board.expectAnnouncedOnce(offer)
            app.navigationBars.buttons.element(boundBy: 0).tap()
            let resume = app.buttons["Resume online match"]
            XCTAssertTrue(resume.waitForExistence(timeout: BoardRobot.settleTimeout))
            resume.tap()
            XCTAssertTrue(app.staticTexts["status"].waitForExistence(timeout: BoardRobot.settleTimeout))
            board.expectAnnounced(offer, times: 2)
            XCUIDevice.shared.press(.home)
            app.activate()
            board.expectAnnouncedOnce(turn)
            board.expectAnnounced(offer, times: 2)
        }
    }

    // MARK: Leaving, and the largest text (online-game#C56, C58)

    @MainActor func testLeaveMatchDuringAnOpenOfferConcedesWithoutAnAward() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineFixtureGame("draw-recipient-read"),
                               actions: ["leaveMatch": BoardRobot.onlineFixtureGame("draw-concession")])
        board.expectStatus("White offered a draw. White to move. Answer now, or wait for your move.")
        board.reveal([board.moreButton])
        board.moreButton.tap()
        let leave = board.app.buttons["Leave match"]
        XCTAssertTrue(leave.waitForExistence(timeout: BoardRobot.settleTimeout))
        leave.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))
        XCTAssertFalse(board.app.buttons["Accept draw"].isEnabled, "The answers pause while it asks")
        board.keepPlaying()
        board.expectStatus("White offered a draw. White to move. Answer now, or wait for your move.")
        board.moreButton.tap()
        XCTAssertTrue(leave.waitForExistence(timeout: BoardRobot.settleTimeout))
        leave.tap()
        board.confirm()
        board.expectStatus("You conceded the match.")
        board.expectSquare("e2", "e2, White pawn")
        board.expectLabel(of: board.strip("black"), "You, Black, 0 points", "your strip")
        board.expectLabel(of: board.strip("white"), "Ada is White, 0 points", "the opponent's strip")
        XCTAssertTrue(board.app.buttons["Play again"].exists)
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C56-leave-match-concession", to: self)
    }

    @MainActor func testLargestTextDrawControlsAndStatusRemainReadableAndReachable() throws {
        let board = BoardRobot()
        board.app.launchArguments = StackedLayoutUITests.largestText
        let status = board.app.staticTexts["status"], offerDraw = board.app.buttons["Offer draw"]
        let accept = board.app.buttons["Accept draw"], decline = board.app.buttons["Decline draw"]

        try board.launchOnline(BoardRobot.onlineFixtureGame("lookup-playing"))
        board.expectStatus("Your move.")
        board.reveal([offerDraw])
        XCTAssertTrue(offerDraw.isEnabled && offerDraw.isHittable)
        board.attachScreenshot(named: "online-game-C58-largest-offer-draw", to: self)

        let messages: [(String, [String: Any], String)] = [
            ("offerer-before-moving", try BoardRobot.onlineFixtureGame("draw-offered"), "Your move. You offered a draw. It stands until Black answers or moves."),
            ("offerer-after-moving", try BoardRobot.onlineFixtureGame("draw-offer-moved"),
             "Black to move. You offered a draw. If Black moves instead, that declines it."),
            ("declined", try Self.declinedBeforeMoving(),
             "Your move. Draw declined. You can offer again on your next turn."),
        ]
        for (name, game, says) in messages {
            try board.launchOnline(game)
            board.expectStatus(says)
            try board.auditAccessibility()
            board.reveal([status])
            board.attachScreenshot(named: "online-game-C58-largest-\(name)", to: self)
        }

        for (name, fixture, says) in [
            ("before-the-offerer-moves", "draw-recipient-read", "White offered a draw. White to move. Answer now, or wait for your move."),
            ("after-the-offerer-moves", "draw-recipient-read-after-move", "White offered a draw. Your move. Or play on: a move or a double declines it."),
        ] {
            try board.launchOnline(BoardRobot.onlineFixtureGame(fixture))
            board.expectStatus(says)
            board.reveal([status])
            board.attachScreenshot(named: "online-game-C58-largest-recipient-\(name)", to: self)
            board.reveal([accept])
            XCTAssertTrue(accept.isEnabled && accept.isHittable)
            board.reveal([decline])
            XCTAssertTrue(decline.isEnabled && decline.isHittable)
            board.attachScreenshot(named: "online-game-C58-largest-recipient-\(name)-answers", to: self)
            try board.auditAccessibility()
        }
    }

    // MARK: Helpers

    /// White's view once Black has declined its offer before White moved.
    @MainActor private static func declinedBeforeMoving(_ overrides: [String: Any] = [:]) throws -> [String: Any] {
        try BoardRobot.onlineFixtureGame("draw-offered", ["revision": 3, "pendingDraw": NSNull(), "drawDeclined": true]
            .merging(overrides) { $1 })
    }

    /// Black's view once it has taken White's double, with White's draw offer open unless overridden.
    @MainActor private static func taken(_ overrides: [String: Any]) throws -> [String: Any] {
        try BoardRobot.onlineFixtureGame("draw-recipient-read", ["stake": 2, "nextDoubler": "black"].merging(overrides) { $1 })
    }

    /// The latest automatic double, which both Players continued.
    @MainActor private static let bothContinued: [String: Any] = ["stake": 2, "automaticOutcome": [
        "decisionId": "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90", "currentStake": 1, "proposedStake": 2,
        "choices": ["white": "continue", "black": "continue"], "outcome": "bothContinued"]]

    /// White, on move, with a pawn that promotes on a8.
    @MainActor private static let whitePromotes: [String: Any] = [
        "fen": "4k3/P7/8/8/8/8/8/4K3 w - - 0 1", "inCheck": false,
        "legalMoves": ["queen", "rook", "bishop", "knight"].map { ["from": "a7", "to": "a8", "promotion": $0] },
    ]
}
