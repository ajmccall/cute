import XCTest

final class OnlineBoardUITests: XCTestCase {
    @MainActor func testWaitingPlayerSeesConfirmedTargetAndCanCancel() throws {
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
        XCTAssertEqual(app.navigationBars.staticTexts["matchTitle"].label, "Match to 15 points")
        XCTAssertEqual(app.staticTexts["waitingExplanation"].label,
                       "We’ll keep looking for up to 24 hours, even if you leave.")
        XCTAssertFalse(app.staticTexts["waitingIdentity"].exists)
        XCTAssertFalse(app.staticTexts["You are White"].exists, "Waiting never announces the assigned colour")
        XCTAssertFalse(app.staticTexts["Grace is Black"].exists, "A waiting snapshot exposes no prospective opponent")
        try app.performAccessibilityAudit()
        let cancel = app.buttons["Cancel waiting"]
        XCTAssertTrue(cancel.wait(for: \.isEnabled, toEqual: true, timeout: 10), "Cancel waiting is live once the game is current")
        cancel.tap()
        XCTAssertTrue(app.staticTexts["Your waiting game was cancelled."].waitForExistence(timeout: 10))
        XCTAssertTrue(app.descendants(matching: .any)["targetChoice"].waitForExistence(timeout: 10),
                      "After cancellation Online play offers a fresh target choice")
        XCTAssertTrue(app.buttons["target-15"].isSelected, "A fresh choice starts at 15")
        XCTAssertFalse(app.buttons["Cancel waiting"].exists, "The waiting screen has closed")
        try app.performAccessibilityAudit()
        app.buttons["Play"].tap()
        XCTAssertTrue(app.buttons["Cancel waiting"].waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertEqual(app.navigationBars.staticTexts["matchTitle"].label, "Match to 15 points")
        XCTAssertEqual(app.staticTexts["waitingExplanation"].label,
                       "We’ll keep looking for up to 24 hours, even if you leave.")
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
        XCTAssertTrue(app.descendants(matching: .any)["targetChoice"].exists)
        XCTAssertTrue(app.buttons["target-15"].isSelected)
        try app.performAccessibilityAudit()
        app.buttons["Play"].tap()
        XCTAssertTrue(app.staticTexts["Your move"].waitForExistence(timeout: 10), app.debugDescription)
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
        XCTAssertTrue(app.descendants(matching: .any)["targetChoice"].exists)
        XCTAssertTrue(app.buttons["target-15"].isSelected)
        try app.performAccessibilityAudit()
        app.buttons["Play"].tap()
        XCTAssertTrue(app.staticTexts["Your move"].waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertFalse(app.textFields["Invite"].exists)
    }

    // MARK: Headline and tags (online-game#C39)

    @MainActor func testTheHeadlineAndTagNameTheSideToMoveWithYourMoveOnYourTurn() throws {
        let board = BoardRobot()
        let moved = try BoardRobot.onlineGame(["revision": 2, "fen": Self.afterE4, "legalMoves": [[String: String]]()])
        try board.launchOnline(BoardRobot.onlineGame(), action: moved)
        board.expectStatus("Your move.")
        board.expectLabel(of: board.tag("white"), "Your move", "your tag")
        XCTAssertFalse(board.tag("black").exists)
        board.attachScreenshot(named: "2.1-your-move", to: self)
        try board.auditAccessibility()
        board.tap("e2", "e4")
        board.expectStatus("Black to move.")
        board.expectLabel(of: board.tag("black"), "To move", "the opponent's tag")
        XCTAssertFalse(board.tag("white").exists)
        board.attachScreenshot(named: "2.3-opponents-move", to: self)
        try board.auditAccessibility()
    }

    @MainActor func testCheckIsTheCaptionUnderTheHeadlineAndTheKingsSquareIsMarked() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(seat: "black", [
            "fen": "4k3/8/8/8/8/8/4r3/4K3 w - - 0 1", "inCheck": true, "legalMoves": [[String: String]](),
        ]))
        board.expectStatus("White to move. Check.")
        board.expectValue(of: "e1", "In check")
        board.expectLabel(of: board.tag("white"), "To move", "the opponent's tag")
        // Your seat at the bottom, the opponent's colour at the top.
        XCTAssertTrue(board.isAtBottom("Black"))
        board.attachScreenshot(named: "11.7-check", to: self)
        try board.auditAccessibility()
    }

    @MainActor func testTheBoardSummaryIsFromThisPhonesPointOfView() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(seat: "black"))
        let summary = board.app.descendants(matching: .any)["boardSummary"]
        XCTAssertTrue(summary.waitForExistence(timeout: BoardRobot.settleTimeout))
        board.expectLabel(of: summary, "Board, Black at the bottom. White to move. Every piece on its starting square.",
                          "boardSummary")
    }

    // MARK: The cube on each phone (online-game#C35)

    @MainActor func testEachPhoneShowsTheFreeCubeOnItsOwnStripAndNoneOnTheOpponents() throws {
        for (seat, colour, opponent, live) in [("white", "White", "Black", true), ("black", "Black", "White", false)] {
            let board = BoardRobot()
            try board.launchOnline(BoardRobot.onlineGame(seat: seat))
            board.expectCube("Doubling cube at 1, free.")
            XCTAssertTrue(board.cubeIsOnStrip(of: colour), "\(seat)'s own strip holds the cube")
            XCTAssertEqual(board.app.descendants(matching: .any).matching(identifier: "cube").count, 1,
                           "No cube on \(opponent)'s strip")
            // Live only for the seat whose turn it is.
            XCTAssertEqual(board.cube.isEnabled, live)
            board.app.terminate()
        }
    }

    @MainActor func testTheCubeIsNeverLiveAtTheTopStakeOrOnTheOpponentsSide() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(["stake": 64, "nextDoubler": "white"]))
        board.expectCube("Doubling cube at 64, on your side.")
        XCTAssertFalse(board.cube.isEnabled)
        try board.launchOnline(BoardRobot.onlineGame(["stake": 2, "nextDoubler": "black"]))
        board.expectCube("Doubling cube at 2, on Black's side.")
        XCTAssertTrue(board.cubeIsOnStrip(of: "Black"))
        XCTAssertFalse(board.cube.isEnabled)
    }

    // MARK: Doubling with the cube (online-game#C9)

    @MainActor func testDoubleTappingTheCubeInCheckOffersAtOnceAndTheOffererWaits() throws {
        let board = BoardRobot()
        let inCheck: [String: Any] = ["fen": "4k3/8/8/8/8/8/4r3/4K3 w - - 0 1", "inCheck": true,
                                      "legalMoves": [["from": "e1", "to": "d1"]]]
        let offered = try BoardRobot.onlineGame(inCheck.merging(Self.offeredBy("white")) { $1 })
        try board.launchOnline(BoardRobot.onlineGame(inCheck), action: offered)
        board.expectStatus("Your move. Check.")
        board.doubleTapCube()
        board.expectStatus("Waiting for Black. You doubled to 2.")
        board.expectCube("Doubling cube at 2, in the middle of the board, offered.")
        XCTAssertTrue(board.cubeIsInTheMiddleOfTheBoard)
        board.expectHaptics(1)
        // Neither seat can move, resign, offer again or answer while the offer waits; More stays live.
        XCTAssertFalse(board.cube.isEnabled)
        XCTAssertFalse(board.resign.isEnabled)
        XCTAssertTrue(board.moreButton.isEnabled)
        XCTAssertFalse(board.app.buttons["Take"].exists)
        XCTAssertFalse(board.app.buttons["Decline"].exists)
        board.square("e1").tap()
        board.expectValue(of: "e1", "In check")
        board.attachScreenshot(named: "3.1-you-doubled-waiting", to: self)
        try board.auditAccessibility()
    }

    @MainActor func testDraggingTheCubeOntoTheBoardOffersTheDouble() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(), action: BoardRobot.onlineGame(Self.offeredBy("white")))
        board.dragCube(to: board.square("d5"))
        board.expectStatus("Waiting for Black. You doubled to 2.")
        board.expectHaptics(1)
    }

    @MainActor func testTheResponderAnswersInTheAnswerRowBelowThePausedActions() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(seat: "black", Self.offeredBy("white")))
        board.expectStatus("White doubles to 2.")
        let take = board.app.buttons["Take"], decline = board.app.buttons["Decline"]
        XCTAssertEqual(take.value as? String, "Play for 2 points")
        XCTAssertEqual(decline.value as? String, "Lose 1 point")
        board.expectCube("Doubling cube at 2, in the middle of the board, offered.")
        XCTAssertTrue(board.cube.isEnabled, "The offered cube is live for the responder")
        XCTAssertFalse(board.resign.isEnabled)
        XCTAssertTrue(board.moreButton.isEnabled)
        // The answers are in their own row under the actions, never where a game action is.
        XCTAssertGreaterThan(take.frame.minY, board.resign.frame.maxY)
        XCTAssertGreaterThan(decline.frame.minY, board.moreButton.frame.maxY)
        board.attachScreenshot(named: "3.2-answer-a-double", to: self)
        try board.auditAccessibility()
    }

    // MARK: Taking and declining (online-game#C10)

    @MainActor func testTakingWithTheCubePutsItOnYourStripAndSaysYouTookUntilTheNextMove() throws {
        let board = BoardRobot()
        let offered = try BoardRobot.onlineGame(seat: "black", Self.offeredBy("white"))
        let taken = try BoardRobot.onlineGame(seat: "black", [
            "revision": 3, "stake": 2, "nextDoubler": "black", "legalMoves": [[String: String]](),
        ])
        try board.launchOnline(offered, action: taken)
        board.expectStatus("White doubles to 2.")
        board.doubleTapCube()
        board.expectStatus("White to move. You took 2.")
        board.expectCube("Doubling cube at 2, on your side.")
        XCTAssertTrue(board.cubeIsOnStrip(of: "Black"))
        XCTAssertFalse(board.cube.isEnabled, "The taker may double only on a turn of theirs")
        board.expectHaptics(1)
        board.attachScreenshot(named: "3.3-you-took", to: self)
        try board.auditAccessibility()
    }

    /// The take stays under the turn through Back to Online play, Back to Home and Resume (it lasts until the next
    /// move): going back reads the game again from the service, which doesn't say who last took.
    @MainActor func testYouTookStaysThroughBackHomeAndResume() throws {
        let board = BoardRobot()
        let offered = try BoardRobot.onlineGame(seat: "black", Self.offeredBy("white"))
        let taken = try BoardRobot.onlineGame(seat: "black", [
            "revision": 3, "stake": 2, "nextDoubler": "black", "legalMoves": [[String: String]](),
        ])
        try board.launchOnline(offered, action: taken)
        board.expectStatus("White doubles to 2.")
        board.doubleTapCube()
        board.expectStatus("White to move. You took 2.")
        let app = board.app
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: BoardRobot.settleTimeout))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.staticTexts["Online play"].waitForExistence(timeout: BoardRobot.settleTimeout))
        app.staticTexts["Online play"].tap()
        app.buttons["Resume online match"].tap()
        board.expectStatus("White to move. You took 2.")
        try board.auditAccessibility()
    }

    @MainActor func testTheOfferersPhoneSeesTheTakeOnItsNextRefresh() throws {
        let board = BoardRobot()
        let taken = try BoardRobot.onlineGame(["revision": 3, "stake": 2, "nextDoubler": "black"])
        try board.launchOnline(BoardRobot.onlineGame(Self.offeredBy("white")), poll: taken)
        board.expectStatus("Waiting for Black. You doubled to 2.")
        XCTAssertTrue(board.app.staticTexts["Black took 2"].waitForExistence(timeout: 10))
        board.expectStatus("Your move. Black took 2.")
        board.expectCube("Doubling cube at 2, on Black's side.")
        XCTAssertTrue(board.cubeIsOnStrip(of: "Black"))
        board.attachScreenshot(named: "3.4-they-took", to: self)
        try board.auditAccessibility()
    }

    @MainActor func testDecliningByDraggingTheCubeBackFinishesTheGameAtTheOldStake() throws {
        let board = BoardRobot()
        let offered = try BoardRobot.onlineGame(seat: "black", Self.offeredBy("white").merging(["stake": 4]) { $1 })
        let declined = try betweenGames(BoardRobot.onlineGame(seat: "black", [
            "revision": 3, "stake": 4, "legalMoves": [[String: String]](),
            "result": ["winner": "white", "reason": "doubleDeclined", "awardHalfPoints": ["white": 8, "black": 0]],
        ]), award: ["white": 8, "black": 0])
        try board.launchOnline(offered, action: declined)
        board.expectStatus("White doubles to 8.")
        board.dragCube(to: board.strip("White"))
        board.expectStatus("Game over. White wins 4 points. You declined the double. Ada not ready, Grace not ready.")
        board.expectCube("Final stake 4, to White.")
        XCTAssertTrue(board.cubeIsOnStrip(of: "White"))
        board.expectHaptics(1)
        // The finished board takes no game actions; the match's next steps are in the answer row.
        XCTAssertFalse(board.resign.isEnabled)
        XCTAssertGreaterThan(board.app.buttons["Next game"].frame.minY, board.resign.frame.maxY)
        XCTAssertTrue(board.app.buttons["Leave match"].exists)
        try board.auditAccessibility()
    }

    @MainActor func testTheOfferersPhoneShowsTheDeclineAsAWin() throws {
        let board = BoardRobot()
        try board.launchOnline(betweenGames(BoardRobot.onlineGame([
            "stake": 4, "legalMoves": [[String: String]](),
            "result": ["winner": "white", "reason": "doubleDeclined", "awardHalfPoints": ["white": 8, "black": 0]],
        ]), award: ["white": 8, "black": 0]))
        board.expectStatus("Game over. You win 4 points. Black declined your double. Grace not ready, Ada not ready.")
        board.expectCube("Final stake 4, to you.")
        XCTAssertTrue(board.cubeIsOnStrip(of: "White"))
        board.attachScreenshot(named: "5.2-result-double-declined-white", to: self)
        try board.auditAccessibility()
    }

    // MARK: The band below (online-game#C36)

    @MainActor func testTheActionsRowNeverMovesAndPausesResignInPlaceWhileAnythingWaits() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(), action: BoardRobot.onlineGame(Self.offeredBy("white")))
        board.expectStatus("Your move.")
        let resign = board.resign.frame, more = board.moreButton.frame
        let boardFrame = board.app.descendants(matching: .any)["board"].frame
        XCTAssertTrue(board.resign.isEnabled)
        board.doubleTapCube()
        board.expectStatus("Waiting for Black. You doubled to 2.")
        XCTAssertEqual(board.resign.frame, resign)
        XCTAssertEqual(board.moreButton.frame, more)
        XCTAssertEqual(board.app.descendants(matching: .any)["board"].frame, boardFrame)
        XCTAssertFalse(board.resign.isEnabled)
        // More stays live, and opens over the board without changing anything.
        board.moreButton.tap()
        XCTAssertTrue(board.more.waitForExistence(timeout: BoardRobot.settleTimeout))
        board.closeMore()
        board.expectStatus("Waiting for Black. You doubled to 2.")
    }

    @MainActor func testResignAsksOverTheBoardAndKeepPlayingChangesNothing() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame())
        board.expectStatus("Your move.")
        let resign = board.resign.frame
        board.resign.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))
        XCTAssertTrue(board.confirmation.staticTexts["Resign as White?"].exists)
        XCTAssertEqual(board.confirmation.staticTexts["consequence"].label, "Black wins 1 point and the game.")
        XCTAssertLessThan(board.confirmation.frame.maxY, resign.minY, "Over the board, not where Resign was")
        board.attachScreenshot(named: "5.1-confirm-resign", to: self)
        try board.auditAccessibility()
        board.keepPlaying()
        board.expectStatus("Your move.")
        XCTAssertTrue(board.resign.isEnabled)
    }

    @MainActor func testOnTheOpponentsTurnResignIsLiveOfferDrawPausesAndTheAnswerRowIsEmpty() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(seat: "black"))
        board.expectStatus("White to move.")
        XCTAssertTrue(board.resign.isEnabled)
        XCTAssertFalse(board.app.buttons["Offer draw"].isEnabled)
        XCTAssertTrue(board.moreButton.isEnabled)
        XCTAssertFalse(board.app.buttons["Take"].exists)
        XCTAssertFalse(board.app.buttons["Retry"].exists)
        XCTAssertFalse(board.app.buttons["Play again"].exists)
    }

    @MainActor func testPromotionOpensOnTheBoardWithCancelInTheAnswerRow() throws {
        let board = BoardRobot()
        let promoting = try BoardRobot.onlineGame(["fen": "4k3/P7/8/8/8/8/8/4K3 w - - 0 1", "legalMoves":
            ["queen", "rook", "bishop", "knight"].map { ["from": "a7", "to": "a8", "promotion": $0] }])
        let promoted = try BoardRobot.onlineGame(["revision": 2, "fen": "N3k3/8/8/8/8/8/8/4K3 b - - 0 1",
                                                  "legalMoves": [[String: String]]()])
        try board.launchOnline(promoting, action: promoted)
        board.expectStatus("Your move.")
        board.tap("a7", "a8")
        board.expectStatus("Promote pawn.")
        let cancel = board.app.buttons["Cancel: keep the pawn on a7"]
        XCTAssertTrue(cancel.waitForExistence(timeout: BoardRobot.settleTimeout))
        XCTAssertGreaterThan(cancel.frame.minY, board.resign.frame.maxY)
        XCTAssertFalse(board.resign.isEnabled)
        board.attachScreenshot(named: "2.6-promotion", to: self)
        cancel.tap()
        board.expectValue(of: "a7", "Selected")
        board.expectSquare("a7", "a7, White pawn")
        board.square("a8").tap()
        board.expectStatus("Promote pawn.")
        board.square("e4").tap()
        board.app.buttons["Knight"].tap()
        board.expectStatus("Black to move.")
        board.expectSquare("a8", "a8, White knight")
        try board.auditAccessibility()
    }

    /// Design 2.6 and 3.15: the board takes the dim wash behind the choice, and the choices don't.
    /// The images round a dimmed light square down to #F3F0E9; iOS rounds the same wash to #F3F0EA.
    @MainActor func testTheBoardIsDimmedOnlyWhileAPromotionPieceIsChosen() throws {
        func promotions(_ from: String, _ to: String) -> [[String: String]] {
            ["queen", "rook", "bishop", "knight"].map { ["from": from, "to": to, "promotion": $0] }
        }
        for (name, promoting, promoted, pawn, target) in [
            ("no offer open",
             try BoardRobot.onlineGame(["fen": "4k3/P7/8/8/8/8/8/4K3 w - - 0 1", "legalMoves": promotions("a7", "a8")]),
             try BoardRobot.onlineGame(["revision": 2, "fen": "N3k3/8/8/8/8/8/8/4K3 b - - 0 1", "legalMoves": [[String: String]]()]),
             "a7", "a8"),
            ("a draw offer open",
             try BoardRobot.onlineFixtureGame("draw-recipient-read-after-move", [
                "fen": "4k3/8/8/8/8/8/1p6/N3K3 b - - 0 1", "inCheck": false, "legalMoves": promotions("b2", "a1")]),
             try BoardRobot.onlineFixtureGame("draw-declined-by-move", [
                "fen": "4k3/8/8/8/8/8/8/n3K3 w - - 0 2", "legalMoves": [[String: String]]()]),
             "b2", "a1"),
        ] {
            let board = BoardRobot()
            try board.launchOnline(promoting, actions: ["move": promoted])
            let knight = board.app.descendants(matching: .any)["promotion"].buttons["Knight"]
            func expectBoard(light: String, dark: String, _ state: String, line: UInt = #line) {
                board.expectColour(of: board.square("e4"), light, "\(name), \(state): a light square", line: line)
                board.expectColour(of: board.square("d4"), dark, "\(name), \(state): a dark square", line: line)
            }
            expectBoard(light: "#F1EEE6", dark: "#CFCABD", "before")

            board.tap(pawn, target)
            XCTAssertTrue(knight.waitForExistence(timeout: BoardRobot.settleTimeout), name)
            expectBoard(light: "#F3F0EA", dark: "#DBD7CD", "choosing")
            board.expectColour(of: knight, at: CGVector(dx: 0.03, dy: 0.5), "#FFFFFF", "\(name): the choice")
            board.app.buttons["Cancel: keep the pawn on \(pawn)"].tap()
            expectBoard(light: "#F1EEE6", dark: "#CFCABD", "cancelled")

            board.tap(target)
            XCTAssertTrue(knight.waitForExistence(timeout: BoardRobot.settleTimeout), name)
            expectBoard(light: "#F3F0EA", dark: "#DBD7CD", "choosing again")
            knight.tap()
            XCTAssertTrue(knight.waitForNonExistence(timeout: BoardRobot.settleTimeout), name)
            expectBoard(light: "#F1EEE6", dark: "#CFCABD", "chosen")
        }
    }

    // MARK: Captures, refresh and moves

    @MainActor func testFinishedDrawShowsNamesAwardAndNoGameActions() throws {
        let board = BoardRobot()
        try board.launchOnline(betweenGames(BoardRobot.onlineGame([
            "fen": "4k3/8/8/8/8/8/8/4K3 w - - 0 1", "legalMoves": [[String: String]](),
            "result": ["winner": NSNull(), "reason": "insufficientMaterial", "awardHalfPoints": ["white": 1, "black": 1]],
        ]), award: ["white": 1, "black": 1]))
        board.expectStatus("Game over. Draw: half a point each. Insufficient material. Grace not ready, Ada not ready.")
        board.expectText("strip-black", "Grace is Black, half a point")
        board.expectText("strip-white", "You, White, half a point")
        board.expectText("captures-white", "Captured by White: none")
        board.expectText("captures-black", "Captured by Black: none")
        XCTAssertFalse(board.resign.isEnabled)
        XCTAssertTrue(board.app.buttons["Next game"].exists)
        try board.auditAccessibility()
    }

    @MainActor func testConfirmedCapturesAndMaterialStayAtSeatEdges() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame([
            "fen": "4k3/8/8/8/8/8/8/3QK3 w - - 0 1", "legalMoves": [[String: String]](),
            "captures": ["white": ["pawn", "pawn", "queen"], "black": [String]()],
        ]))
        board.expectStatus("Your move.")
        board.expectText("captures-white", "Captured by White: 2 pawns, 1 queen")
        board.expectText("advantage", "White ahead by 9 in material")
        board.expectText("captures-black", "Captured by Black: none")
        // Each colour's captures sit on its own strip: yours below the board, the opponent's above.
        let boardFrame = board.app.descendants(matching: .any)["board"].frame
        XCTAssertGreaterThan(board.app.staticTexts["captures-white"].frame.minY, boardFrame.maxY)
        XCTAssertLessThan(board.app.staticTexts["captures-black"].frame.maxY, boardFrame.minY)
        try board.auditAccessibility()
    }

    @MainActor func testVisibleBoardRefreshesFromTheService() throws {
        let board = BoardRobot()
        // The board opens at the opening, and a later check brings the opponent's view of the next position.
        try board.launchOnline(BoardRobot.onlineGame(), poll: try fixtureReply("move-accepted")["game"] as? [String: Any])
        board.expectStatus("Black to move.")
        board.expectSquare("e4", "e4, White pawn")
        board.expectSquare("e2", "e2, Empty")
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C7", to: self)
    }

    @MainActor func testConfirmedOpeningShowsServerLegalMoves() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(), action: fixtureReply("move-accepted")["game"] as? [String: Any])
        board.expectStatus("Your move.")
        board.square("e2").tap()
        board.expectValue(of: "e2", "Selected")
        board.expectValue(of: "e4", "Legal destination")
        try board.auditAccessibility()
        board.attachScreenshot(named: "2.2-piece-selected", to: self)
        board.square("e4").tap()
        board.expectStatus("Black to move.")
        XCTAssertTrue(board.isAtBottom("White"))
        board.square("e7").tap()
        XCTAssertNotEqual(board.square("e7").value as? String, "Selected")
    }

    /// A voluntary double the given colour offered, waiting for the other's answer.
    private static func offeredBy(_ offerer: String) -> [String: Any] {
        ["revision": 2, "state": "awaitingDouble", "legalMoves": [[String: String]](),
         "pendingDouble": ["offerer": offerer, "responder": offerer == "white" ? "black" : "white"]]
    }

    private static let afterE4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1"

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
