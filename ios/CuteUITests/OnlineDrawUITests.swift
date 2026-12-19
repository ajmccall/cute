import XCTest

/// The online draw offer on the redesigned board (online-game#C51–C58): Offer draw in the actions row, the offerer's
/// waiting band and private queued move with Queue move asking first over the board, the recipient's Accept draw and
/// Decline draw in the answer row, decline, late queues, and Leave match during an open offer. Driven through the
/// real screens with the contract's snapshots; ported from main's draw checks onto the game screen.
final class OnlineDrawUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    @MainActor func testOffererOffersDrawThenPrivatelyQueuesOneMoveAfterConfirmation() throws {
        let board = BoardRobot()
        try launch(board, BoardRobot.onlineFixtureGame("lookup-playing"), actions: [
            "offerDraw": BoardRobot.onlineFixtureGame("draw-offered"),
            "queueMove": BoardRobot.onlineFixtureGame("draw-queued"),
        ])
        board.expectStatus("Your move.")
        let offerDraw = board.app.buttons["Offer draw"]
        board.reveal([offerDraw])
        XCTAssertTrue(offerDraw.isEnabled)
        offerDraw.tap()

        board.expectStatus("Waiting for Black. You offered a draw.")
        XCTAssertFalse(board.app.buttons["Accept draw"].exists, "Only the recipient answers")
        XCTAssertFalse(board.app.buttons["Decline draw"].exists)
        XCTAssertFalse(offerDraw.isEnabled, "Offer draw pauses in place while the offer waits")
        XCTAssertFalse(board.resign.isEnabled, "Resign pauses in place while the offer waits")
        XCTAssertTrue(board.moreButton.isEnabled)
        XCTAssertFalse(board.tag("white").exists, "No ordinary turn is announced while the offer waits")
        board.expectSquare("e2", "e2, White pawn")
        board.expectSquare("g1", "g1, White knight")
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C51-C52-C53-offerer-waiting", to: self)

        board.tap("g1")
        board.expectValue(of: "g1", "Selected")
        board.expectValue(of: "f3", "Legal destination")
        board.tap("f3")
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout), "Queue move asks first")
        XCTAssertTrue(board.confirmation.staticTexts["Queue g1 to f3?"].exists)
        board.expectLabel(of: board.confirmation.staticTexts["consequence"],
                          "It will play if your opponent declines the draw. You can’t change it after queuing.",
                          "consequence")
        XCTAssertTrue(board.confirmation.buttons["Queue move"].exists)
        board.attachScreenshot(named: "online-game-C53-queue-confirmation", to: self)
        board.confirmation.buttons["Cancel"].tap()
        XCTAssertTrue(board.confirmation.waitForNonExistence(timeout: BoardRobot.settleTimeout))
        board.expectStatus("Waiting for Black. You offered a draw.")
        board.expectSquare("g1", "g1, White knight")

        board.tap("g1", "f3")
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))
        board.confirmation.buttons["Queue move"].tap()
        board.expectStatus("Waiting for Black. Move queued: g1 to f3.")
        board.expectAnnouncedOnce("Waiting for Black. Move queued: g1 to f3.")
        board.expectSquare("g1", "g1, White knight")
        board.expectSquare("f3", "f3, Empty")
        board.tap("g1")
        XCTAssertNotEqual(board.square("g1").value as? String, "Selected", "The one queued move can't be replaced")
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C52-C53-queued", to: self)
    }

    @MainActor func testOffererQueuesAPromotionOnlyAfterChoosingItsPieceAndConfirming() throws {
        var offered = try BoardRobot.onlineFixtureGame("draw-offered")
        offered["fen"] = "4k3/P7/8/8/8/8/8/4K3 w - - 0 1"
        offered["inCheck"] = false
        offered["legalMoves"] = ["queen", "rook", "bishop", "knight"].map { ["from": "a7", "to": "a8", "promotion": $0] }
        var queued = offered
        queued["queuedMove"] = ["from": "a7", "to": "a8", "promotion": "knight"]
        queued["legalMoves"] = [[String: String]]()
        let board = BoardRobot()
        try launch(board, offered, actions: ["queueMove": queued])
        board.expectStatus("Waiting for Black. You offered a draw.")
        board.tap("a7", "a8")
        board.expectStatus("Promote pawn.")
        let cancel = board.app.buttons["Cancel: keep the pawn on a7"]
        XCTAssertTrue(cancel.waitForExistence(timeout: BoardRobot.settleTimeout))
        cancel.tap()
        board.expectStatus("Waiting for Black. You offered a draw.")
        board.expectSquare("a7", "a7, White pawn")
        XCTAssertFalse(board.confirmation.exists, "Cancelling the promotion queues nothing")

        board.tap("a7", "a8")
        let knight = board.app.descendants(matching: .any)["promotion"].buttons["Knight"]
        XCTAssertTrue(knight.waitForExistence(timeout: BoardRobot.settleTimeout))
        knight.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))
        XCTAssertTrue(board.confirmation.staticTexts["Queue a7 to a8, Knight?"].exists)
        board.confirmation.buttons["Queue move"].tap()
        board.expectStatus("Waiting for Black. Move queued: a7 to a8, Knight.")
        board.expectSquare("a7", "a7, White pawn")
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C53-queued-promotion", to: self)
    }

    @MainActor func testRecipientAnswersWithAcceptDrawAndSeesTheHalfPointAward() throws {
        var acceptedDraw = try BoardRobot.onlineFixtureGame("draw-accepted")
        acceptedDraw["seat"] = "black"
        acceptedDraw["fen"] = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        let board = BoardRobot()
        try launch(board, BoardRobot.onlineFixtureGame("draw-recipient-read"), actions: ["acceptDraw": acceptedDraw])
        board.expectStatus("White offered a draw.")
        let accept = board.app.buttons["Accept draw"]
        let decline = board.app.buttons["Decline draw"]
        XCTAssertEqual(accept.value as? String, "Draw: half a point each")
        XCTAssertEqual(decline.value as? String, "Play on")
        XCTAssertTrue(board.app.staticTexts["Draw: ½ point each"].exists)
        board.expectAnnouncedOnce("White offered a draw. Accept draw: draw: half a point each. Decline draw: play on.")
        board.reveal([accept, decline])
        XCTAssertTrue(accept.isHittable && decline.isHittable)
        XCTAssertFalse(board.app.buttons["Offer draw"].isEnabled)
        XCTAssertFalse(board.resign.isEnabled)
        XCTAssertFalse(board.app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "Move queued")).firstMatch
            .exists, "The recipient never learns about a queue")
        board.expectSquare("e2", "e2, White pawn")
        board.tap("e7")
        XCTAssertNotEqual(board.square("e7").value as? String, "Selected", "The recipient can't move")
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C52-C58-recipient-answer", to: self)

        accept.tap()
        board.expectStatus("Game over. Draw: half a point each. Draw agreed. Ada not ready. Grace not ready.")
        board.expectLabel(of: board.strip("black"), "You, Black, half a point", "your strip")
        board.expectLabel(of: board.strip("white"), "Ada is White, half a point", "the opponent's strip")
        XCTAssertTrue(board.app.buttons["Next game"].exists)
        XCTAssertFalse(accept.exists)
        XCTAssertFalse(decline.exists)
        board.expectSquare("e2", "e2, White pawn")
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C54-agreed-draw", to: self)
    }

    @MainActor func testAgreedDrawThatReachesTheTargetShowsTheMatchOverState() throws {
        var acceptedGame = try BoardRobot.onlineFixtureGame("draw-accepted")
        acceptedGame["seat"] = "black"
        acceptedGame["state"] = "matchOver"
        acceptedGame["stake"] = 2
        acceptedGame["fen"] = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        acceptedGame["result"] = ["winner": NSNull(), "reason": "agreedDraw", "awardHalfPoints": ["white": 2, "black": 2]]
        acceptedGame["match"] = ["id": "00000000-0000-4000-8000-000000000201", "target": 15,
                                 "scoreHalfPoints": ["white": 30, "black": 30], "ready": NSNull(),
                                 "result": ["winner": NSNull(), "reason": "targetReached"]]
        let board = BoardRobot()
        try launch(board, BoardRobot.onlineFixtureGame("draw-recipient-read"), actions: ["acceptDraw": acceptedGame])
        let accept = board.app.buttons["Accept draw"]
        XCTAssertTrue(accept.waitForExistence(timeout: BoardRobot.settleTimeout))
        board.reveal([accept])
        accept.tap()
        board.expectStatus("Game over. Match drawn. Draw agreed.")
        board.expectLabel(of: board.strip("black"), "You, Black, 15 points", "your strip")
        board.expectLabel(of: board.strip("white"), "Ada is White, 15 points", "the opponent's strip")
        XCTAssertTrue(board.app.buttons["Join another match"].exists)
        XCTAssertFalse(board.app.buttons["Next game"].exists)
        XCTAssertFalse(board.app.buttons["Leave match"].exists)
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C54-agreed-draw-match-over", to: self)
    }

    @MainActor func testDeclineWithoutAQueueLeavesTheOffererOnMoveWithTheOfferSpent() throws {
        var declined = try BoardRobot.onlineFixtureGame("lookup-playing")
        declined["revision"] = 3
        declined["offerDrawAvailable"] = false
        var moved = try BoardRobot.onlineFixtureGame("move-accepted")
        moved["revision"] = 4
        let board = BoardRobot()
        try launch(board, declined, actions: ["move": moved])
        board.expectStatus("Your move. Draw declined.")
        let offerDraw = board.app.buttons["Offer draw"]
        board.reveal([offerDraw])
        XCTAssertFalse(offerDraw.isEnabled, "The turn's one offer is spent after a decline")
        XCTAssertTrue(board.resign.isEnabled)
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C55-draw-declined", to: self)

        board.tap("e2")
        board.expectValue(of: "e2", "Selected")
        board.tap("e4")
        board.expectStatus("Black to move.")
    }

    @MainActor func testLateQueueRejectedAfterDeclineRefreshesAndExplainsItWasNotPlayed() throws {
        var declined = try BoardRobot.onlineFixtureGame("draw-offered")
        declined["state"] = "playing"
        declined["revision"] = 3
        declined["pendingDraw"] = NSNull()
        declined["queuedMove"] = NSNull()
        declined["offerDrawAvailable"] = false
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineFixtureGame("draw-offered"), environment: [
            "CUTE_UITEST_ONLINE_REJECT_ACTIONS": #"["queueMove"]"#,
            "CUTE_UITEST_ONLINE_AFTER_REJECT_REPLY": try OnlineMatchUITests.json(["game": declined]),
        ])
        board.expectStatus("Waiting for Black. You offered a draw.")
        board.tap("g1", "f3")
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))
        board.confirmation.buttons["Queue move"].tap()

        board.expectStatus("Your move. Draw declined. Your move wasn’t played.")
        board.expectAnnouncedOnce("Your move. Draw declined. Your move wasn’t played.")
        board.expectSquare("e2", "e2, White pawn")
        board.expectSquare("g1", "g1, White knight")
        let offerDraw = board.app.buttons["Offer draw"]
        board.reveal([offerDraw])
        XCTAssertFalse(offerDraw.isEnabled, "The declined draw still spends this turn's offer")
        board.tap("e2")
        board.expectValue(of: "e2", "Selected")
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C57-late-queue-rejected", to: self)
    }

    @MainActor func testDeclineWithAQueuedMovePlaysItAndAnAutomaticDoubleAppearsSeparately() throws {
        var automatic = try BoardRobot.onlineFixtureGame("automatic-triggered")
        automatic["seat"] = "black"
        automatic["names"] = ["white": "Ada", "black": "Grace"]
        let board = BoardRobot()
        try launch(board, BoardRobot.onlineFixtureGame("draw-recipient-read"), actions: ["declineDraw": automatic])
        let decline = board.app.buttons["Decline draw"]
        XCTAssertTrue(decline.waitForExistence(timeout: BoardRobot.settleTimeout))
        board.reveal([decline])
        decline.tap()
        board.expectStatus("Your choice is private. Automatic double. If only one of you continues, they win 1 point.")
        XCTAssertTrue(board.app.buttons["Continue"].exists && board.app.buttons["Stop"].exists)
        XCTAssertFalse(board.app.buttons["Accept draw"].exists)
        XCTAssertFalse(board.app.buttons["Offer draw"].isEnabled)
        XCTAssertFalse(board.resign.isEnabled)
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C55-decline-automatic-double", to: self)

        let played = BoardRobot()
        try launch(played, BoardRobot.onlineFixtureGame("draw-recipient-read"),
                   actions: ["declineDraw": BoardRobot.onlineFixtureGame("draw-declined")])
        let declineAgain = played.app.buttons["Decline draw"]
        XCTAssertTrue(declineAgain.waitForExistence(timeout: BoardRobot.settleTimeout))
        played.reveal([declineAgain])
        declineAgain.tap()
        played.expectStatus("Your move.")
        played.expectSquare("f3", "f3, White knight")
        played.expectSquare("g1", "g1, Empty")
        let offerDraw = played.app.buttons["Offer draw"]
        played.reveal([offerDraw])
        XCTAssertTrue(offerDraw.isEnabled, "It is now the recipient's own turn")
    }

    @MainActor func testLeaveMatchDuringAnOpenOfferConcedesWithoutPlayingTheQueuedMove() throws {
        var concession = try BoardRobot.onlineFixtureGame("draw-concession")
        concession["seat"] = "white"
        var match = try XCTUnwrap(concession["match"] as? [String: Any])
        match["result"] = ["winner": "black", "reason": "concession"]
        concession["match"] = match
        let board = BoardRobot()
        try launch(board, BoardRobot.onlineFixtureGame("draw-queued"), actions: ["leaveMatch": concession])
        board.expectStatus("Waiting for Black. Move queued: g1 to f3.")
        board.reveal([board.moreButton])
        board.moreButton.tap()
        let leave = board.app.buttons["Leave match"]
        XCTAssertTrue(leave.waitForExistence(timeout: BoardRobot.settleTimeout))
        leave.tap()
        board.keepPlaying()
        board.expectStatus("Waiting for Black. Move queued: g1 to f3.")
        board.moreButton.tap()
        XCTAssertTrue(leave.waitForExistence(timeout: BoardRobot.settleTimeout))
        leave.tap()
        board.confirm()
        board.expectStatus("You conceded the match.")
        board.expectSquare("e2", "e2, White pawn")
        board.expectSquare("g1", "g1, White knight")
        board.expectLabel(of: board.strip("white"), "You, White, 0 points", "your strip")
        board.expectLabel(of: board.strip("black"), "Grace is Black, 0 points", "the opponent's strip")
        XCTAssertTrue(board.app.buttons["Join another match"].exists)
        try board.auditAccessibility()
        board.attachScreenshot(named: "online-game-C56-C57-leave-match-concession", to: self)
    }

    @MainActor func testLargestTextDrawControlsAndStatusRemainReadableAndReachable() throws {
        // The recipient: the offer and both answers.
        let recipient = BoardRobot()
        recipient.app.launchArguments = StackedLayoutUITests.largestText
        try recipient.launchOnline(BoardRobot.onlineFixtureGame("draw-recipient-read"))
        recipient.expectStatus("White offered a draw.")
        let accept = recipient.app.buttons["Accept draw"]
        let decline = recipient.app.buttons["Decline draw"]
        recipient.reveal([recipient.app.staticTexts["status"]])
        recipient.reveal([accept, decline])
        XCTAssertTrue(accept.isHittable && decline.isHittable)
        try recipient.auditAccessibility()
        recipient.attachScreenshot(named: "online-game-C58-largest-recipient", to: self)

        // The offerer: waiting status, and Queue move's confirmation and its controls.
        let offerer = BoardRobot()
        offerer.app.launchArguments = StackedLayoutUITests.largestText
        try launch(offerer, BoardRobot.onlineFixtureGame("draw-offered"),
                   actions: ["queueMove": BoardRobot.onlineFixtureGame("draw-queued")])
        offerer.expectStatus("Waiting for Black. You offered a draw.")
        offerer.reveal([offerer.app.staticTexts["status"]])
        try offerer.auditAccessibility()
        offerer.attachScreenshot(named: "online-game-C58-largest-offerer-waiting", to: self)
        offerer.tap("g1", "f3")
        XCTAssertTrue(offerer.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))
        let queue = offerer.confirmation.buttons["Queue move"]
        let cancel = offerer.confirmation.buttons["Cancel"]
        // At the largest text the confirmation scrolls within the board, as a person scrolls it.
        for _ in 0..<4 where !queue.isHittable { offerer.confirmation.swipeUp() }
        XCTAssertTrue(queue.isHittable)
        for _ in 0..<4 where !cancel.isHittable { offerer.confirmation.swipeUp() }
        XCTAssertTrue(cancel.isHittable)
        offerer.attachScreenshot(named: "online-game-C58-largest-queue-confirmation", to: self)
        try offerer.auditAccessibility()
        cancel.tap()

        // Offer draw itself on an eligible turn.
        let playing = BoardRobot()
        playing.app.launchArguments = StackedLayoutUITests.largestText
        try playing.launchOnline(BoardRobot.onlineFixtureGame("lookup-playing"))
        playing.expectStatus("Your move.")
        let offerDraw = playing.app.buttons["Offer draw"]
        playing.reveal([offerDraw])
        XCTAssertTrue(offerDraw.isEnabled && offerDraw.isHittable)
        try playing.auditAccessibility()
        playing.attachScreenshot(named: "online-game-C58-largest-offer-draw", to: self)
    }

    // MARK: A real service

    /// Opt-in, against an isolated HTTPS service behind a proxy that drops Ada's first successful queueMove reply
    /// (see ios/ONLINE-CHECKPOINT.md, Online draw device checks): the real app as both Players through an offer with a
    /// lost queue reply, declines, an agreed draw, a queued promotion, an automatic double after a decline, and a
    /// concession with a move still queued.
    @MainActor func testRealServiceDrawOfferQueueDeclineAcceptAutomaticAndConcession() async throws {
        let env = ProcessInfo.processInfo.environment
        guard let endpoint = env["CUTE_DRAW_ENDPOINT"], let peerEndpoint = env["CUTE_DRAW_PEER_ENDPOINT"],
              let adaToken = env["CUTE_DRAW_ADA"], let graceToken = env["CUTE_DRAW_GRACE"] else {
            throw XCTSkip("Supply the isolated HTTPS draw service and two confirmed test Players")
        }
        let ada = ServicePlayer(name: "Ada", token: adaToken)
        let grace = ServicePlayer(name: "Grace", token: graceToken)
        let peer = ServicePeer(endpoint: try XCTUnwrap(URL(string: peerEndpoint)))
        let phone = ServiceScenario(endpoint: endpoint, name: "real-draw")
        let board = phone.board, app = phone.app
        let offerDraw = app.buttons["Offer draw"]
        func queue(_ text: String) {
            XCTAssertTrue(board.confirmation.waitForExistence(timeout: 5), "Queue move asks first")
            XCTAssertTrue(board.confirmation.staticTexts["Queue \(text)?"].exists)
            board.confirmation.buttons["Queue move"].tap()
        }
        func offer(waitingFor responder: String) {
            phone.reveal(offerDraw)
            offerDraw.tap()
            phone.waitStatus(containing: "Waiting for \(responder). You offered a draw.")
        }
        func expectNo(_ text: String, _ message: String = "") {
            XCTAssertFalse(phone.status.label.contains(text), "\(message) \(phone.status.label)")
        }

        // MARK: Game 1 - Ada offers and privately queues with a lost reply; Grace declines in her app.

        phone.launch(as: ada)
        let join = app.buttons["Join match"]
        XCTAssertTrue(join.waitForExistence(timeout: 15))
        join.tap()
        XCTAssertTrue(app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 15))
        let graceFirst = try await peer.join(grace)
        let adaSeat1 = graceFirst.seat == "white" ? "black" : "white"
        let graceSeat1 = graceFirst.seat
        let ada1 = ServiceScenario.side(adaSeat1), grace1 = ServiceScenario.side(graceSeat1)
        phone.waitTurn("White", own: ada1)
        phone.expectStrips(own: ada1, ownTotal: "0 points", opponent: "Grace", opponentTotal: "0 points")
        if adaSeat1 == "black" {
            _ = try await peer.act("move", as: grace, fields: ["from": "e2", "to": "e4"])
            phone.waitTurn("Black", own: ada1)
        }
        offer(waitingFor: grace1)
        XCTAssertFalse(offerDraw.isEnabled, "Offer draw pauses while the offer stands")
        let offerRead = try await peer.current(grace)
        XCTAssertEqual(offerRead.state, "awaitingDraw")
        XCTAssertEqual(offerRead.pendingDraw?.offerer, adaSeat1)
        XCTAssertEqual(offerRead.pendingDraw?.responder, graceSeat1)
        XCTAssertNil(offerRead.queuedMove)
        XCTAssertEqual(offerRead.offerDrawAvailable, false)
        try board.auditAccessibility()
        phone.capture("online-game-C51-C52-real-offer-waiting", to: self)

        let queueFrom = adaSeat1 == "white" ? "g1" : "g8"
        let queueTo = adaSeat1 == "white" ? "f3" : "f6"
        let fromLabel = phone.square(queueFrom).label
        phone.move(queueFrom, queueTo)
        queue("\(queueFrom) to \(queueTo)")
        phone.waitStatus(containing: "Couldn’t confirm the latest game state.", timeout: 8)
        phone.waitStatus(containing: "Last confirmed position")
        expectNo("Move queued", "An unconfirmed queue is not shown as committed.")
        XCTAssertEqual(phone.square(queueFrom).label, fromLabel)
        let unconfirmedRead = try await peer.current(grace)
        XCTAssertEqual(unconfirmedRead.revision, offerRead.revision)
        XCTAssertEqual(unconfirmedRead.state, "awaitingDraw")
        XCTAssertNil(unconfirmedRead.queuedMove)

        // Reopen the app at the largest text size: the saved queue request is retried once and shown privately.
        phone.launch(as: ada, largest: true)
        phone.resume()
        phone.waitStatus(containing: "Waiting for \(grace1). Move queued: \(queueFrom) to \(queueTo).")
        XCTAssertEqual(phone.square(queueFrom).label, fromLabel, "The queued move is private and not yet played")
        try board.auditAccessibility()
        phone.capture("online-game-C53-C57-real-largest-queued-recovered", to: self)
        let queuedRead = try await peer.current(grace)
        XCTAssertEqual(queuedRead.revision, offerRead.revision, "The private queue keeps the shared revision")
        XCTAssertNil(queuedRead.queuedMove)
        XCTAssertEqual(queuedRead.state, "awaitingDraw")

        // Grace's app shows the recipient's band and answers at the largest text size, and declines.
        phone.launch(as: grace, largest: true)
        phone.resume()
        phone.waitStatus(containing: "\(ada1) offered a draw.")
        let accept = app.buttons["Accept draw"], decline = app.buttons["Decline draw"]
        phone.reveal(accept)
        XCTAssertTrue(decline.exists)
        expectNo("Move queued", "The recipient never learns whether a move is queued.")
        XCTAssertFalse(offerDraw.isEnabled)
        XCTAssertFalse(board.resign.isEnabled)
        XCTAssertTrue(board.moreButton.isEnabled, "Leave match stays in More")
        try board.auditAccessibility()
        phone.capture("online-game-C52-C58-real-largest-recipient", to: self)
        phone.reveal(decline)
        decline.tap()
        phone.waitTurn(grace1, own: grace1)
        XCTAssertEqual(phone.square(queueTo).label, "\(queueTo), \(ada1) knight")
        expectNo("Draw declined")
        expectNo("Move queued")
        let graceOpen = adaSeat1 == "white" ? ("e7", "e5") : ("d2", "d4")
        phone.move(graceOpen.0, graceOpen.1)
        phone.waitTurn(ada1, own: grace1)

        // Ada returns; the queued move played once with no declined notice, and Ada moves normally.
        phone.launch(as: ada)
        phone.resume()
        phone.waitTurn(ada1, own: ada1)
        expectNo("Draw declined")
        expectNo("Move queued")
        let adaOpen = adaSeat1 == "white" ? ("e2", "e4") : ("d7", "d5")
        phone.move(adaOpen.0, adaOpen.1)
        phone.waitTurn(grace1, own: ada1)

        // Grace offers; Ada declines with no queue, leaving Grace on move with this turn's offer spent.
        phone.launch(as: grace)
        phone.resume()
        phone.waitTurn(grace1, own: grace1)
        offer(waitingFor: ada1)
        let beforeDecline = try await peer.current(grace)
        XCTAssertEqual(beforeDecline.state, "awaitingDraw")

        phone.launch(as: ada)
        phone.resume()
        phone.waitStatus(containing: "\(grace1) offered a draw.")
        expectNo("Move queued")
        phone.reveal(decline)
        decline.tap()
        phone.waitTurn(grace1, own: ada1)
        expectNo("Draw declined", "Only the offerer sees the declined notice.")
        let afterDecline = try await peer.current(grace)
        XCTAssertEqual(afterDecline.state, "playing")
        XCTAssertEqual(afterDecline.offerDrawAvailable, false, "The declined turn's offer is spent")
        XCTAssertNil(afterDecline.pendingDraw)
        XCTAssertEqual(afterDecline.fen, beforeDecline.fen, "Declining without a queue changes nothing")
        let graceReply = adaSeat1 == "white" ? ("b8", "c6") : ("g1", "f3")
        _ = try await peer.act("move", as: grace, fields: ["from": graceReply.0, "to": graceReply.1])
        phone.waitTurn(ada1, own: ada1)
        let adaReply = adaSeat1 == "white" ? ("d2", "d4") : ("b8", "c6")
        phone.move(adaReply.0, adaReply.1)
        phone.waitTurn(grace1, own: ada1)
        _ = try await peer.act("offerDraw", as: grace)
        phone.waitStatus(containing: "\(grace1) offered a draw.")
        phone.reveal(accept)
        accept.tap()
        phone.waitStatus(containing: "Draw: half a point each. Draw agreed.")
        phone.expectStrips(own: ada1, ownTotal: "half a point", opponent: "Grace", opponentTotal: "half a point")
        let next = app.buttons["Next game"]
        XCTAssertTrue(next.waitForExistence(timeout: 10))
        XCTAssertFalse(accept.exists)
        try board.auditAccessibility()
        phone.capture("online-game-C54-C58-real-agreed-draw", to: self)
        let agreed = try await peer.current(grace)
        XCTAssertEqual(agreed.state, "betweenGames")
        XCTAssertEqual(agreed.result?.reason, "agreedDraw")
        XCTAssertEqual(agreed.match.scoreHalfPoints["white"], 1)
        XCTAssertEqual(agreed.match.scoreHalfPoints["black"], 1)

        // MARK: Game 2 - a promotion choice queued privately and played once on decline; Grace resigns.

        phone.reveal(next)
        next.tap()
        _ = try await peer.act("nextGame", as: grace)
        let adaSeat2 = adaSeat1 == "white" ? "black" : "white"
        let ada2 = ServiceScenario.side(adaSeat2), grace2 = ServiceScenario.side(graceSeat1 == "white" ? "black" : "white")
        phone.waitTurn("White", own: ada2)
        phone.expectStrips(own: ada2, ownTotal: "half a point", opponent: "Grace", opponentTotal: "half a point")
        let steps: [(String, String, Bool)] = adaSeat2 == "white"
            ? [("a2", "a4", true), ("g8", "f6", false), ("a4", "a5", true), ("f6", "g8", false),
               ("a5", "a6", true), ("g8", "f6", false), ("a6", "b7", true), ("f6", "g8", false)]
            : [("g1", "f3", false), ("a7", "a5", true), ("f3", "g1", false), ("a5", "a4", true),
               ("g1", "f3", false), ("a4", "a3", true), ("f3", "g1", false), ("a3", "b2", true),
               ("g1", "f3", false)]
        for (from, to, isAda) in steps {
            if isAda {
                phone.move(from, to)
            } else {
                _ = try await peer.act("move", as: grace, fields: ["from": from, "to": to])
            }
            phone.waitTurn(isAda ? grace2 : ada2, own: ada2)
        }
        let promotionFrom = adaSeat2 == "white" ? "b7" : "b2"
        let promotionTo = adaSeat2 == "white" ? "a8" : "a1"
        offer(waitingFor: grace2)
        let promoOfferRead = try await peer.current(grace)
        XCTAssertNil(promoOfferRead.queuedMove)
        phone.move(promotionFrom, promotionTo)
        let knight = app.descendants(matching: .any)["promotion"].buttons["Knight"]
        XCTAssertTrue(knight.waitForExistence(timeout: 5), "The promotion choice opens on the board")
        knight.tap()
        let promotionText = "\(promotionFrom) to \(promotionTo), Knight"
        queue(promotionText)
        phone.waitStatus(containing: "Move queued: \(promotionText).")
        let promoQueued = try await peer.current(grace)
        XCTAssertEqual(promoQueued.revision, promoOfferRead.revision)
        XCTAssertNil(promoQueued.queuedMove)
        _ = try await peer.act("declineDraw", as: grace)
        phone.waitTurn(grace2, own: ada2)
        XCTAssertEqual(phone.square(promotionTo).label, "\(promotionTo), \(ada2) knight")
        expectNo("Move queued")
        expectNo("Draw declined")
        expectNo("Automatic double")
        try board.auditAccessibility()
        phone.capture("online-game-C53-C55-real-promotion-played", to: self)
        _ = try await peer.act("resign", as: grace)
        phone.waitStatus(containing: "Game over. You win 1 point.")
        phone.expectStrips(own: ada2, ownTotal: "1 and a half points", opponent: "Grace", opponentTotal: "half a point")
        XCTAssertTrue(next.waitForExistence(timeout: 10))

        // MARK: Game 3 - a declined queued move triggers the automatic double separately; concession.

        phone.reveal(next)
        next.tap()
        _ = try await peer.act("nextGame", as: grace)
        let ada3 = ada1, grace3 = grace1
        phone.waitTurn("White", own: ada3)
        phone.expectStrips(own: ada3, ownTotal: "1 and a half points", opponent: "Grace", opponentTotal: "half a point")
        let opening: [(String, String, Bool)] = adaSeat1 == "white"
            ? [("e2", "e4", true), ("g8", "f6", false), ("g1", "f3", true), ("b8", "c6", false),
               ("d2", "d4", true), ("a7", "a6", false), ("c1", "g5", true), ("a6", "a5", false),
               ("f1", "b5", true), ("a5", "a4", false)]
            : [("e2", "e4", false), ("g8", "f6", true), ("g1", "f3", false), ("b8", "c6", true),
               ("d2", "d4", false), ("d7", "d5", true), ("c1", "g5", false), ("e7", "e5", true),
               ("h2", "h3", false), ("f8", "c5", true), ("h3", "h4", false)]
        for (from, to, isAda) in opening {
            if isAda {
                phone.move(from, to)
            } else {
                _ = try await peer.act("move", as: grace, fields: ["from": from, "to": to])
            }
            phone.waitTurn(isAda ? grace3 : ada3, own: ada3)
        }
        let firstQueue = adaSeat1 == "white" ? ("b1", "c3") : ("c8", "d7")
        offer(waitingFor: grace3)
        phone.move(firstQueue.0, firstQueue.1)
        queue("\(firstQueue.0) to \(firstQueue.1)")
        phone.waitStatus(containing: "Move queued: \(firstQueue.0) to \(firstQueue.1).")
        _ = try await peer.act("declineDraw", as: grace)
        phone.waitStatus(containing: "Automatic double")
        expectNo("Draw declined", "No draw notice sits between decline and the double.")
        expectNo("Move queued")
        XCTAssertTrue(app.buttons["Continue"].exists && app.buttons["Stop"].exists)
        XCTAssertFalse(accept.exists)
        try board.auditAccessibility()
        phone.capture("online-game-C55-real-automatic-after-draw-decline", to: self)
        phone.reveal(app.buttons["Continue"])
        app.buttons["Continue"].tap()
        let decision = try await peer.current(grace)
        let decisionId = try XCTUnwrap(decision.pendingAutomatic?.decisionId)
        _ = try await peer.act("answerAutomatic", as: grace, fields: ["decisionId": decisionId, "answer": "continue"])
        phone.waitTurn(grace3, own: ada3)
        XCTAssertTrue(board.cube.label.contains("at 2"), board.cube.label)
        let graceMove = adaSeat1 == "white" ? ("e7", "e5") : ("a2", "a3")
        _ = try await peer.act("move", as: grace, fields: ["from": graceMove.0, "to": graceMove.1])
        phone.waitTurn(ada3, own: ada3)
        let secondQueue = adaSeat1 == "white" ? ("h2", "h3") : ("h7", "h6")
        offer(waitingFor: grace3)
        let queuedFromLabel = phone.square(secondQueue.0).label
        phone.move(secondQueue.0, secondQueue.1)
        queue("\(secondQueue.0) to \(secondQueue.1)")
        phone.waitStatus(containing: "Move queued: \(secondQueue.0) to \(secondQueue.1).")
        let beforeConcession = try await peer.current(grace)
        XCTAssertNil(beforeConcession.queuedMove)
        XCTAssertEqual(beforeConcession.state, "awaitingDraw")

        phone.askToLeaveMatch()
        board.confirm()
        phone.waitStatus(containing: "You conceded the match")
        expectNo("Move queued")
        expectNo("offered a draw")
        expectNo("half a point each", "No award for an unfinished game.")
        phone.expectStrips(own: ada3, ownTotal: "1 and a half points", opponent: "Grace", opponentTotal: "half a point")
        XCTAssertEqual(phone.square(secondQueue.0).label, queuedFromLabel, "The queued move did not play")
        XCTAssertEqual(phone.square(secondQueue.1).label, "\(secondQueue.1), Empty")
        let afterConcession = try await peer.current(grace)
        XCTAssertEqual(afterConcession.state, "matchOver")
        XCTAssertNil(afterConcession.result, "A conceded unfinished game has no result or award")
        XCTAssertEqual(afterConcession.match.result?.reason, "concession")
        XCTAssertEqual(afterConcession.match.result?.winner, graceSeat1)
        XCTAssertNil(afterConcession.queuedMove)
        XCTAssertNil(afterConcession.pendingDraw)
        XCTAssertEqual(afterConcession.fen, beforeConcession.fen)
        XCTAssertEqual(afterConcession.match.scoreHalfPoints, beforeConcession.match.scoreHalfPoints)
        XCTAssertTrue(app.buttons["Join another match"].exists)
        try board.auditAccessibility()
        phone.capture("online-game-C56-C57-real-concession", to: self)
    }

    // MARK: Helpers

    /// Launches on a held seat's board, with the game each action kind commits.
    @MainActor private func launch(_ board: BoardRobot, _ game: [String: Any],
                                   actions: [String: [String: Any]] = [:]) throws {
        try board.launchOnline(game, environment: [
            "CUTE_UITEST_ONLINE_ACTION_REPLIES": try OnlineMatchUITests.json(actions.mapValues(OnlineMatchUITests.accepted)),
        ])
    }
}
