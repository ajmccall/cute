import XCTest

/// The online draw offer, private queued move, recipient answer and leave flow, driven through the real screens
/// with the contract's snapshots. The real-service checks are in `testRealServiceDraw...`.
final class OnlineDrawUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    @MainActor func testOffererOffersDrawThenPrivatelyQueuesOneMoveAfterConfirmation() throws {
        let offered = try fixtureGame("draw-offered")
        let queued = try fixtureGame("draw-queued")
        let app = try open(["game": try fixtureGame("lookup-playing")], actions: [
            "offerDraw": accepted(offered),
            "queueMove": accepted(queued),
        ])
        let robot = BoardRobot()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        let offerDraw = app.buttons["Offer draw"]
        robot.reveal([offerDraw])
        XCTAssertTrue(offerDraw.isEnabled)
        offerDraw.tap()

        let offeredText = app.staticTexts["drawOffered"]
        XCTAssertTrue(offeredText.waitForExistence(timeout: 10))
        XCTAssertEqual(offeredText.label, "White offered a draw.")
        XCTAssertEqual(app.staticTexts["drawWaiting"].label, "Waiting for your opponent to answer the draw offer.")
        XCTAssertFalse(app.staticTexts["queuedMove"].exists)
        XCTAssertFalse(app.staticTexts["Each player earns half a point."].exists,
                       "Only the recipient sees the award on acceptance")
        XCTAssertFalse(app.buttons["Accept draw"].exists, "Only the recipient answers")
        XCTAssertFalse(app.buttons["Decline draw"].exists)
        XCTAssertFalse(app.buttons["Offer draw"].exists)
        XCTAssertFalse(app.buttons["Offer double"].exists)
        XCTAssertFalse(app.buttons["Resign game"].exists)
        XCTAssertTrue(app.buttons["Leave match"].exists)
        XCTAssertFalse(app.staticTexts["online-status"].exists, "No ordinary turn is announced while waiting")
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertEqual(app.buttons["square-g1"].label, "g1, White knight")
        XCTAssertFalse(app.staticTexts["Move queued: g1 to f3."].exists, "Queuing requires confirmation")
        try app.performAccessibilityAudit()
        capture(app, "online-game-C51-C52-C53-offerer-waiting")

        let g1 = app.buttons["square-g1"]
        let f3 = app.buttons["square-f3"]
        robot.reveal([g1, f3])
        g1.tap()
        XCTAssertEqual(g1.value as? String, "Selected")
        XCTAssertEqual(f3.value as? String, "Legal destination")
        f3.tap()
        let confirmation = app.alerts["Queue this move?"]
        XCTAssertTrue(confirmation.waitForExistence(timeout: 5))
        XCTAssertTrue(confirmation.staticTexts.matching(
            NSPredicate(format: "label CONTAINS %@", "g1 to f3")).firstMatch.exists)
        XCTAssertTrue(confirmation.staticTexts.matching(
            NSPredicate(format: "label CONTAINS %@",
                        "It will play if your opponent declines the draw. You can’t change it after queuing.")
        ).firstMatch.exists)
        XCTAssertTrue(confirmation.buttons["Queue move"].exists)
        capture(app, "online-game-C53-queue-confirmation")
        confirmation.buttons["Cancel"].tap()
        XCTAssertFalse(app.staticTexts["queuedMove"].exists, "Cancelling the confirmation queues nothing")
        XCTAssertEqual(app.buttons["square-g1"].label, "g1, White knight")

        g1.tap()
        f3.tap()
        XCTAssertTrue(confirmation.waitForExistence(timeout: 5))
        confirmation.buttons["Queue move"].tap()
        let queuedText = app.staticTexts["queuedMove"]
        XCTAssertTrue(queuedText.waitForExistence(timeout: 10))
        XCTAssertEqual(queuedText.label, "Move queued: g1 to f3.")
        XCTAssertEqual(app.staticTexts["drawWaiting"].label, "Waiting for your opponent to answer the draw offer.")
        XCTAssertEqual(app.buttons["square-g1"].label, "g1, White knight", "The queued move does not play yet")
        XCTAssertEqual(app.buttons["square-f3"].label, "f3, Empty")
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        XCTAssertFalse(app.buttons["Accept draw"].exists)
        app.buttons["square-g1"].tap()
        XCTAssertNotEqual(app.buttons["square-g1"].value as? String, "Selected",
                          "The one queued move cannot be selected or replaced")
        try app.performAccessibilityAudit()
        capture(app, "online-game-C52-C53-queued")
    }

    @MainActor func testOffererQueuesAPromotionOnlyAfterChoosingItsPieceAndConfirming() throws {
        var offered = try fixtureGame("draw-offered")
        offered["fen"] = "4k3/P7/8/8/8/8/8/4K3 w - - 0 1"
        offered["inCheck"] = false
        offered["legalMoves"] = ["queen", "rook", "bishop", "knight"].map {
            ["from": "a7", "to": "a8", "promotion": $0]
        }
        var queued = offered
        queued["queuedMove"] = ["from": "a7", "to": "a8", "promotion": "knight"]
        queued["legalMoves"] = []
        let app = try open(["game": offered], actions: ["queueMove": accepted(queued)])
        let robot = BoardRobot()
        let a7 = app.buttons["square-a7"]
        let a8 = app.buttons["square-a8"]
        XCTAssertTrue(a7.waitForExistence(timeout: 10))
        robot.reveal([a7, a8])
        a7.tap(); a8.tap()
        let promote = app.alerts["Promote pawn"]
        XCTAssertTrue(promote.waitForExistence(timeout: 5))
        promote.buttons["Cancel"].tap()
        XCTAssertEqual(a7.label, "a7, White pawn")
        XCTAssertFalse(app.alerts["Queue this move?"].exists, "Cancelling the promotion queues nothing")

        a7.tap(); a8.tap()
        XCTAssertTrue(promote.waitForExistence(timeout: 5))
        promote.buttons["Knight"].tap()
        let confirmation = app.alerts["Queue this move?"]
        XCTAssertTrue(confirmation.waitForExistence(timeout: 5))
        XCTAssertTrue(confirmation.staticTexts.matching(
            NSPredicate(format: "label CONTAINS %@", "a7 to a8, promote to knight")).firstMatch.exists)
        confirmation.buttons["Queue move"].tap()
        let queuedText = app.staticTexts["queuedMove"]
        XCTAssertTrue(queuedText.waitForExistence(timeout: 10))
        XCTAssertEqual(queuedText.label, "Move queued: a7 to a8, promote to knight.")
        XCTAssertEqual(app.buttons["square-a7"].label, "a7, White pawn",
                       "The promotion does not play before a decline")
        try app.performAccessibilityAudit()
        capture(app, "online-game-C53-queued-promotion")
    }

    @MainActor func testRecipientAnswersWithAcceptDrawAndSeesTheHalfPointAward() throws {
        var offered = try fixtureGame("draw-offered")
        offered["seat"] = "black"
        offered["legalMoves"] = []
        var acceptedDraw = try fixtureGame("draw-accepted")
        acceptedDraw["seat"] = "black"
        acceptedDraw["fen"] = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        acceptedDraw["match"] = ["id": "00000000-0000-4000-8000-000000000201", "target": 15,
                                 "scoreHalfPoints": ["white": 1, "black": 1],
                                 "ready": ["white": false, "black": false], "result": NSNull()]
        let app = try open(["game": offered], actions: ["acceptDraw": accepted(acceptedDraw)])
        let robot = BoardRobot()
        XCTAssertTrue(app.staticTexts["drawOffered"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["drawOffered"].label, "White offered a draw.")
        XCTAssertEqual(app.staticTexts["drawAward"].label, "Each player earns half a point.")
        let accept = app.buttons["Accept draw"]
        let decline = app.buttons["Decline draw"]
        robot.reveal([app.staticTexts["drawOffered"], app.staticTexts["drawAward"], accept, decline])
        XCTAssertTrue(accept.isHittable && decline.isHittable)
        XCTAssertFalse(app.buttons["Offer draw"].exists)
        XCTAssertFalse(app.buttons["Offer double"].exists)
        XCTAssertFalse(app.buttons["Resign game"].exists)
        XCTAssertTrue(app.buttons["Leave match"].exists)
        XCTAssertFalse(app.staticTexts["queuedMove"].exists, "The recipient never learns about a queue")
        XCTAssertFalse(app.staticTexts["online-status"].exists)
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        try app.performAccessibilityAudit()
        capture(app, "online-game-C52-C58-recipient-answer")

        accept.tap()
        XCTAssertTrue(app.staticTexts["Draw · Agreed draw"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Each player earns half a point."].exists)
        XCTAssertEqual(app.staticTexts["onlineMatchScore"].label,
                       "You: half a point. Opponent: half a point. First to 15 points.")
        XCTAssertTrue(app.buttons["Next game"].exists)
        XCTAssertFalse(app.buttons["Accept draw"].exists)
        XCTAssertFalse(app.buttons["Decline draw"].exists)
        XCTAssertFalse(app.buttons["Resign game"].exists)
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn", "The agreed draw is on the unchanged board")
        try app.performAccessibilityAudit()
        capture(app, "online-game-C54-agreed-draw")
    }

    @MainActor func testAgreedDrawThatReachesTheTargetShowsTheMatchOverState() throws {
        var offered = try fixtureGame("draw-offered")
        offered["seat"] = "black"
        offered["legalMoves"] = []
        var acceptedGame = try fixtureGame("draw-accepted")
        acceptedGame["seat"] = "black"
        acceptedGame["state"] = "matchOver"
        acceptedGame["stake"] = 2
        acceptedGame["fen"] = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        acceptedGame["result"] = ["winner": NSNull(), "reason": "agreedDraw",
                                  "awardHalfPoints": ["white": 2, "black": 2]]
        acceptedGame["match"] = ["id": "00000000-0000-4000-8000-000000000201", "target": 15,
                                 "scoreHalfPoints": ["white": 30, "black": 30], "ready": NSNull(),
                                 "result": ["winner": NSNull(), "reason": "targetReached"]]
        let app = try open(["game": offered], actions: ["acceptDraw": accepted(acceptedGame)])
        let robot = BoardRobot()
        XCTAssertTrue(app.buttons["Accept draw"].waitForExistence(timeout: 10))
        robot.reveal([app.buttons["Accept draw"]])
        app.buttons["Accept draw"].tap()
        XCTAssertTrue(app.staticTexts["Draw · Agreed draw"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Each player earns 1 point."].exists)
        XCTAssertEqual(app.staticTexts["onlineMatchScore"].label,
                       "You: 15 points. Opponent: 15 points. First to 15 points.")
        XCTAssertEqual(app.staticTexts["onlineMatchResult"].label, "Match drawn")
        XCTAssertTrue(app.buttons["Join another match"].exists)
        XCTAssertFalse(app.buttons["Next game"].exists)
        XCTAssertFalse(app.buttons["Leave match"].exists)
        try BoardRobot().auditAccessibility()
        capture(app, "online-game-C54-agreed-draw-match-over")
    }

    @MainActor func testDeclineWithoutAQueueLeavesTheOffererOnMoveWithTheOfferSpent() throws {
        var declined = try fixtureGame("lookup-playing")
        declined["revision"] = 3
        declined["offerDrawAvailable"] = false
        var moved = try fixtureGame("move-accepted")
        moved["revision"] = 4
        let app = try open(["game": declined], actions: ["move": accepted(moved)])
        let robot = BoardRobot()
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["drawDeclined"].label, "Draw declined.")
        let offerDraw = app.buttons["Offer draw"]
        robot.reveal([offerDraw])
        XCTAssertFalse(offerDraw.isEnabled, "The turn's one offer is spent after a decline")
        XCTAssertTrue(app.staticTexts["queuedMove"].exists == false)
        try app.performAccessibilityAudit()
        capture(app, "online-game-C55-draw-declined")

        let e2 = app.buttons["square-e2"]
        let e4 = app.buttons["square-e4"]
        robot.reveal([e2, e4])
        e2.tap()
        XCTAssertEqual(e2.value as? String, "Selected")
        e4.tap()
        XCTAssertTrue(app.staticTexts["Black to move"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["drawDeclined"].exists, "The declined notice leaves once play moves on")
    }

    @MainActor func testLateQueueRejectedAfterDeclineRefreshesAndExplainsItWasNotPlayed() throws {
        var declined = try fixtureGame("draw-offered")
        declined["state"] = "playing"
        declined["revision"] = 3
        declined["pendingDraw"] = NSNull()
        declined["queuedMove"] = NSNull()
        declined["offerDrawAvailable"] = false
        let app = XCUIApplication()
        try launch(app, reply: ["game": try fixtureGame("draw-offered")], scripts: [
            "CUTE_UITEST_ONLINE_REJECT_ACTIONS": #"["queueMove"]"#,
            "CUTE_UITEST_ONLINE_AFTER_REJECT_REPLY": try json(["game": declined]),
        ])
        let robot = BoardRobot()
        let g1 = app.buttons["square-g1"]
        let f3 = app.buttons["square-f3"]
        XCTAssertTrue(g1.waitForExistence(timeout: 10))
        robot.reveal([g1, f3])
        g1.tap(); f3.tap()
        let confirmation = app.alerts["Queue this move?"]
        XCTAssertTrue(confirmation.waitForExistence(timeout: 5))
        confirmation.buttons["Queue move"].tap()

        let notice = app.staticTexts["queueMoveTooLate"]
        XCTAssertTrue(notice.waitForExistence(timeout: 10))
        XCTAssertEqual(notice.label, "Draw declined. Your move wasn’t played.")
        XCTAssertFalse(app.staticTexts["drawDeclined"].exists, "Only one decline notice shows")
        XCTAssertFalse(app.staticTexts["Action not applied."].exists)
        XCTAssertTrue(app.staticTexts["White to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn", "The late queued move did not play")
        XCTAssertEqual(app.buttons["square-g1"].label, "g1, White knight")
        XCTAssertFalse(app.staticTexts["queuedMove"].exists)
        let offerDraw = app.buttons["Offer draw"]
        robot.reveal([offerDraw])
        XCTAssertFalse(offerDraw.isEnabled, "The declined draw still spends this turn's offer")
        robot.reveal([app.buttons["square-e2"]])
        app.buttons["square-e2"].tap()
        XCTAssertEqual(app.buttons["square-e2"].value as? String, "Selected", "Normal play continues")
        try BoardRobot().auditAccessibility()
        capture(app, "online-game-C57-late-queue-rejected")
    }

    @MainActor func testDeclineWithAQueuedMovePlaysItAndAnAutomaticDoubleAppearsSeparately() throws {
        let offered = try fixtureGame("draw-recipient-read")
        var automatic = try fixtureGame("automatic-triggered")
        automatic["seat"] = "black"
        automatic["names"] = ["white": "Ada", "black": "Grace"]
        let app = try open(["game": offered], actions: ["declineDraw": accepted(automatic)])
        let robot = BoardRobot()
        XCTAssertTrue(app.buttons["Decline draw"].waitForExistence(timeout: 10))
        robot.reveal([app.buttons["Accept draw"], app.buttons["Decline draw"]])
        app.buttons["Decline draw"].tap()
        XCTAssertTrue(app.staticTexts["Automatic double"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["automaticQuestion"].label, "Continue for 2 points?")
        XCTAssertTrue(app.buttons["Continue"].exists && app.buttons["Stop"].exists)
        XCTAssertFalse(app.staticTexts["drawDeclined"].exists, "No draw notice blocks the automatic decision")
        XCTAssertFalse(app.buttons["Accept draw"].exists)
        XCTAssertFalse(app.buttons["Decline draw"].exists)
        XCTAssertFalse(app.buttons["Offer draw"].exists)
        XCTAssertFalse(app.buttons["Resign game"].exists)
        XCTAssertTrue(app.buttons["Leave match"].exists)
        XCTAssertFalse(app.staticTexts["queuedMove"].exists)
        try app.performAccessibilityAudit()
        capture(app, "online-game-C55-decline-automatic-double")

        app.terminate()
        let declined = try fixtureGame("draw-declined")
        let moved = try open(["game": offered], actions: ["declineDraw": accepted(declined)])
        let movedRobot = BoardRobot()
        XCTAssertTrue(moved.buttons["Decline draw"].waitForExistence(timeout: 10))
        movedRobot.reveal([moved.buttons["Decline draw"]])
        moved.buttons["Decline draw"].tap()
        XCTAssertTrue(moved.staticTexts["Black to move"].waitForExistence(timeout: 10))
        XCTAssertEqual(moved.buttons["square-f3"].label, "f3, White knight")
        XCTAssertEqual(moved.buttons["square-g1"].label, "g1, Empty")
        XCTAssertFalse(moved.staticTexts["drawDeclined"].exists)
        XCTAssertFalse(moved.staticTexts["queuedMove"].exists)
        XCTAssertTrue(moved.buttons["Offer draw"].isEnabled, "It is now the recipient's own turn")
        XCTAssertTrue(moved.buttons["Offer draw"].exists)
    }

    @MainActor func testLeaveMatchDuringAnOpenOfferConcedesWithoutPlayingTheQueuedMove() throws {
        var concession = try fixtureGame("draw-concession")
        concession["seat"] = "white"
        concession["names"] = ["white": "Ada", "black": "Grace"]
        var match = try XCTUnwrap(concession["match"] as? [String: Any])
        match["result"] = ["winner": "black", "reason": "concession"]
        concession["match"] = match
        let app = try open(["game": try fixtureGame("draw-queued")], actions: ["leaveMatch": accepted(concession)])
        let robot = BoardRobot()
        XCTAssertTrue(app.staticTexts["queuedMove"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["queuedMove"].label, "Move queued: g1 to f3.")
        let leave = app.buttons["Leave match"]
        robot.reveal([leave])
        leave.tap()
        let alert = app.alerts["Leave this match?"]
        XCTAssertTrue(alert.waitForExistence(timeout: 5))
        XCTAssertTrue(alert.staticTexts["You will lose the match. No points are awarded for an unfinished game."].exists)
        alert.buttons["Cancel"].tap()
        XCTAssertTrue(app.staticTexts["queuedMove"].exists, "Cancelling changes nothing")
        leave.tap()
        XCTAssertTrue(alert.waitForExistence(timeout: 5))
        alert.buttons["Confirm"].tap()
        XCTAssertTrue(app.staticTexts["onlineMatchResult"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["onlineMatchResult"].label, "You conceded the match")
        XCTAssertFalse(app.staticTexts["queuedMove"].exists)
        XCTAssertFalse(app.staticTexts["drawOffered"].exists)
        XCTAssertFalse(app.staticTexts["Each player earns half a point."].exists, "No award for an unfinished game")
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn", "The queued move was not played")
        XCTAssertEqual(app.buttons["square-g1"].label, "g1, White knight")
        XCTAssertFalse(app.buttons["Leave match"].exists)
        XCTAssertEqual(app.staticTexts["onlineMatchScore"].label,
                       "You: 0 points. Opponent: 0 points. First to 15 points.")
        // Return to the top of the final board so the result is clear of the scroll-edge effect before auditing.
        app.swipeDown(); app.swipeDown()
        XCTAssertTrue(app.staticTexts["onlineMatchResult"].exists)
        try BoardRobot().auditAccessibility()
        capture(app, "online-game-C56-C57-leave-match-concession")
    }

    @MainActor func testLargestTextDrawControlsAndStatusRemainReadableAndReachable() throws {
        // Recipient: the offer, its award and both answers.
        var offered = try fixtureGame("draw-offered")
        offered["seat"] = "black"
        offered["legalMoves"] = []
        let recipient = BoardRobot()
        recipient.app.launchArguments = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        try launch(recipient.app, reply: ["game": offered])
        let offeredText = recipient.app.staticTexts["drawOffered"]
        XCTAssertTrue(offeredText.waitForExistence(timeout: 10))
        let award = recipient.app.staticTexts["drawAward"]
        let accept = recipient.app.buttons["Accept draw"]
        let decline = recipient.app.buttons["Decline draw"]
        recipient.reveal([offeredText, award, accept, decline])
        XCTAssertEqual(award.label, "Each player earns half a point.")
        XCTAssertTrue(accept.isHittable && decline.isHittable)
        try recipient.auditAccessibility()
        capture(recipient.app, "online-game-C58-largest-recipient")
        recipient.app.terminate()

        // Offerer: waiting status, queue selection, confirmation and its controls.
        let offeredByOwn = try fixtureGame("draw-offered")
        let queued = try fixtureGame("draw-queued")
        let offerer = BoardRobot()
        offerer.app.launchArguments = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        try launch(offerer.app, reply: ["game": offeredByOwn],
                   actions: ["queueMove": accepted(queued)])
        XCTAssertTrue(offerer.app.staticTexts["drawOffered"].waitForExistence(timeout: 10))
        let waiting = offerer.app.staticTexts["drawWaiting"]
        let leave = offerer.app.buttons["Leave match"]
        offerer.reveal([offerer.app.staticTexts["drawOffered"], waiting])
        try offerer.auditAccessibility()
        capture(offerer.app, "online-game-C58-largest-offerer-waiting")
        let g1 = offerer.app.buttons["square-g1"]
        let f3 = offerer.app.buttons["square-f3"]
        offerer.reveal([g1, f3])
        g1.tap(); f3.tap()
        let confirmation = offerer.app.alerts["Queue this move?"]
        XCTAssertTrue(confirmation.waitForExistence(timeout: 5))
        XCTAssertTrue(confirmation.buttons["Queue move"].isHittable)
        XCTAssertTrue(confirmation.buttons["Cancel"].isHittable)
        capture(offerer.app, "online-game-C58-largest-queue-confirmation")
        confirmation.buttons["Cancel"].tap()
        offerer.app.terminate()

        // Offer draw itself on an eligible turn.
        let playing = BoardRobot()
        playing.app.launchArguments = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        try launch(playing.app, reply: try fixtureResponse("lookup-playing"))
        XCTAssertTrue(playing.app.staticTexts["White to move"].waitForExistence(timeout: 10))
        let offerDraw = playing.app.buttons["Offer draw"]
        try playing.auditAccessibility()
        playing.reveal([offerDraw])
        XCTAssertTrue(offerDraw.isEnabled && offerDraw.isHittable)
        capture(playing.app, "online-game-C58-largest-offer-draw")
        _ = leave
    }

    /// Real HTTPS service device check: both Players are confirmed test identities seeded by the runner. The
    /// app is driven as Ada and as Grace against the isolated service, through a proxy that loses the first
    /// private queue reply. Covers both roles, decline with and without a queue, acceptance, promotion,
    /// automatic-double handoff, concession and reopening/recovery at the largest text size.
    @MainActor func testRealServiceDrawOfferQueueDeclineAcceptAutomaticAndConcession() async throws {
        let env = ProcessInfo.processInfo.environment
        guard let endpoint = env["CUTE_DRAW_ENDPOINT"], let peerEndpoint = env["CUTE_DRAW_PEER_ENDPOINT"],
              let adaToken = env["CUTE_DRAW_ADA"], let graceToken = env["CUTE_DRAW_GRACE"] else {
            throw XCTSkip("Supply the isolated HTTPS draw service and two confirmed test Players")
        }
        let ada = DrawPlayer(name: "Ada", token: adaToken)
        let grace = DrawPlayer(name: "Grace", token: graceToken)
        let peer = DrawPeer(endpoint: try XCTUnwrap(URL(string: peerEndpoint)))
        let app = XCUIApplication()
        let robot = BoardRobot()
        let scenario = UUID().uuidString

        func launch(as player: DrawPlayer, largest: Bool = false) {
            if app.state != .notRunning { app.terminate() }
            app.launchArguments = largest
                ? ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] : []
            app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "real-draw-\(scenario)-\(player.name).json",
                                     "CUTE_UITEST_ONLINE_ACCOUNT": "real-draw-\(scenario)-\(player.name)",
                                     "CUTE_UITEST_ONLINE_ENDPOINT": endpoint,
                                     "CUTE_UITEST_SERVICE_PLAYER_TOKEN": player.token,
                                     "CUTE_UITEST_SERVICE_PLAYER_NAME": player.name]
            app.launch()
            let entry = app.staticTexts["Online play"]
            XCTAssertTrue(entry.waitForExistence(timeout: 10))
            entry.tap()
        }
        func resume() {
            let button = app.buttons["Resume online match"]
            XCTAssertTrue(button.waitForExistence(timeout: 12))
            button.tap()
        }
        func reveal(_ element: XCUIElement) {
            if !element.exists { XCTAssertTrue(element.waitForExistence(timeout: 12)) }
            robot.reveal([element])
        }
        func square(_ coordinate: String) -> XCUIElement { app.buttons["square-\(coordinate)"] }
        func tapSquare(_ coordinate: String) {
            let element = square(coordinate)
            reveal(element)
            element.tap()
        }
        func move(_ from: String, _ to: String) {
            tapSquare(from)
            tapSquare(to)
        }
        func waitTurn(_ side: String) {
            XCTAssertTrue(app.staticTexts["\(side) to move"].waitForExistence(timeout: 15),
                          "Expected \(side) to move; status: \(app.staticTexts["online-status"].exists ? app.staticTexts["online-status"].label : "none")")
        }
        func waitText(_ identifier: String, _ expected: String) {
            let element = app.staticTexts[identifier]
            XCTAssertTrue(element.waitForExistence(timeout: 15), "No \(identifier)")
            XCTAssertEqual(element.label, expected)
        }
        func sideName(_ seat: String) -> String { seat == "white" ? "White" : "Black" }
        func waitFor(_ element: XCUIElement, timeout: TimeInterval = 15) {
            XCTAssertTrue(element.waitForExistence(timeout: timeout), "Missing \(element)")
        }

        // MARK: Game 1 - Ada offers and privately queues with a lost reply; Grace declines in her app.

        launch(as: ada)
        let join = app.buttons["Join match"]
        waitFor(join)
        join.tap()
        waitFor(app.staticTexts["Waiting for an opponent"])
        let graceFirst = try await peer.join(grace)
        let adaSeat1 = graceFirst.seat == "white" ? "black" : "white"
        let graceSeat1 = graceFirst.seat
        waitFor(app.staticTexts["onlineOwnColour"])
        XCTAssertEqual(app.staticTexts["onlineOwnColour"].label, "Ada is \(sideName(adaSeat1))")
        waitTurn("White")
        if adaSeat1 == "black" {
            _ = try await peer.act("move", as: grace, fields: ["from": "e2", "to": "e4"])
            waitTurn("Black")
        }
        let offerDraw = app.buttons["Offer draw"]
        reveal(offerDraw)
        offerDraw.tap()
        waitText("drawOffered", "\(sideName(adaSeat1)) offered a draw.")
        XCTAssertEqual(app.staticTexts["drawWaiting"].label, "Waiting for your opponent to answer the draw offer.")
        XCTAssertFalse(app.staticTexts["online-status"].exists)
        let offerRead = try await peer.current(grace)
        XCTAssertEqual(offerRead.state, "awaitingDraw")
        XCTAssertEqual(offerRead.pendingDraw?.offerer, adaSeat1)
        XCTAssertEqual(offerRead.pendingDraw?.responder, graceSeat1)
        XCTAssertNil(offerRead.queuedMove)
        XCTAssertEqual(offerRead.offerDrawAvailable, false)
        try BoardRobot().auditAccessibility()
        capture(app, "online-game-C51-C52-real-offer-waiting")

        let queueFrom = adaSeat1 == "white" ? "g1" : "g8"
        let queueTo = adaSeat1 == "white" ? "f3" : "f6"
        let fromLabel = square(queueFrom).label
        tapSquare(queueFrom)
        tapSquare(queueTo)
        let confirmation = app.alerts["Queue this move?"]
        waitFor(confirmation, timeout: 5)
        XCTAssertTrue(confirmation.staticTexts.matching(
            NSPredicate(format: "label CONTAINS %@", "\(queueFrom) to \(queueTo)")).firstMatch.exists)
        confirmation.buttons["Queue move"].tap()
        waitFor(app.staticTexts["Couldn’t confirm the latest game state."], timeout: 8)
        XCTAssertTrue(app.staticTexts["Last confirmed position"].exists)
        XCTAssertFalse(app.staticTexts["queuedMove"].exists, "An unconfirmed queue is not shown as committed")
        XCTAssertEqual(square(queueFrom).label, fromLabel)
        let unconfirmedRead = try await peer.current(grace)
        XCTAssertEqual(unconfirmedRead.revision, offerRead.revision)
        XCTAssertEqual(unconfirmedRead.state, "awaitingDraw")
        XCTAssertNil(unconfirmedRead.queuedMove)

        // Reopen the app at the largest text size: the saved queue request is retried once and shown privately.
        launch(as: ada, largest: true)
        resume()
        waitText("queuedMove", "Move queued: \(queueFrom) to \(queueTo).")
        XCTAssertEqual(app.staticTexts["drawOffered"].label, "\(sideName(adaSeat1)) offered a draw.")
        XCTAssertEqual(app.staticTexts["drawWaiting"].label, "Waiting for your opponent to answer the draw offer.")
        XCTAssertEqual(square(queueFrom).label, fromLabel, "The queued move is private and not yet played")
        try BoardRobot().auditAccessibility()
        capture(app, "online-game-C53-C57-real-largest-queued-recovered")
        let queuedRead = try await peer.current(grace)
        XCTAssertEqual(queuedRead.revision, offerRead.revision, "The private queue keeps the shared revision")
        XCTAssertNil(queuedRead.queuedMove)
        XCTAssertEqual(queuedRead.state, "awaitingDraw")

        // Grace's app shows the recipient view at the largest text size and explicitly declines.
        launch(as: grace, largest: true)
        resume()
        waitText("drawOffered", "\(sideName(adaSeat1)) offered a draw.")
        XCTAssertEqual(app.staticTexts["drawAward"].label, "Each player earns half a point.")
        let accept = app.buttons["Accept draw"]
        reveal(accept)
        XCTAssertTrue(app.buttons["Decline draw"].exists)
        XCTAssertFalse(app.staticTexts["queuedMove"].exists, "The recipient never learns whether a move is queued")
        XCTAssertFalse(app.buttons["Offer draw"].exists)
        XCTAssertFalse(app.buttons["Offer double"].exists)
        XCTAssertFalse(app.buttons["Resign game"].exists)
        XCTAssertTrue(app.buttons["Leave match"].exists)
        try BoardRobot().auditAccessibility()
        capture(app, "online-game-C52-C58-real-largest-recipient")
        app.buttons["Decline draw"].tap()
        waitTurn(sideName(graceSeat1))
        XCTAssertEqual(square(queueTo).label, "\(queueTo), \(sideName(adaSeat1)) knight")
        XCTAssertFalse(app.staticTexts["drawDeclined"].exists)
        XCTAssertFalse(app.staticTexts["queuedMove"].exists)
        let graceOpen = adaSeat1 == "white" ? ("e7", "e5") : ("d2", "d4")
        move(graceOpen.0, graceOpen.1)
        waitTurn(sideName(adaSeat1))

        // Ada returns; the queued move played once with no declined notice, and Ada moves normally.
        launch(as: ada)
        resume()
        waitTurn(sideName(adaSeat1))
        XCTAssertFalse(app.staticTexts["drawDeclined"].exists)
        XCTAssertFalse(app.staticTexts["queuedMove"].exists)
        let adaOpen = adaSeat1 == "white" ? ("e2", "e4") : ("d7", "d5")
        move(adaOpen.0, adaOpen.1)
        waitTurn(sideName(graceSeat1))

        // Grace offers; Ada declines with no queue, leaving Grace on move with this turn's offer spent.
        launch(as: grace)
        resume()
        waitTurn(sideName(graceSeat1))
        let graceOffer = app.buttons["Offer draw"]
        reveal(graceOffer)
        graceOffer.tap()
        waitText("drawOffered", "\(sideName(graceSeat1)) offered a draw.")
        let beforeDecline = try await peer.current(grace)
        XCTAssertEqual(beforeDecline.state, "awaitingDraw")

        launch(as: ada)
        resume()
        waitFor(app.buttons["Decline draw"])
        XCTAssertEqual(app.staticTexts["drawAward"].label, "Each player earns half a point.")
        XCTAssertFalse(app.staticTexts["queuedMove"].exists)
        app.buttons["Decline draw"].tap()
        waitTurn(sideName(graceSeat1))
        XCTAssertFalse(app.staticTexts["drawDeclined"].exists, "Only the offerer sees the declined notice")
        let afterDecline = try await peer.current(grace)
        XCTAssertEqual(afterDecline.state, "playing")
        XCTAssertEqual(afterDecline.offerDrawAvailable, false, "The declined turn's offer is spent")
        XCTAssertNil(afterDecline.pendingDraw)
        XCTAssertEqual(afterDecline.fen, beforeDecline.fen, "Declining without a queue changes nothing")
        let graceReply = adaSeat1 == "white" ? ("b8", "c6") : ("g1", "f3")
        _ = try await peer.act("move", as: grace, fields: ["from": graceReply.0, "to": graceReply.1])
        waitTurn(sideName(adaSeat1))
        let adaReply = adaSeat1 == "white" ? ("d2", "d4") : ("b8", "c6")
        move(adaReply.0, adaReply.1)
        waitTurn(sideName(graceSeat1))
        _ = try await peer.act("offerDraw", as: grace)
        waitFor(app.buttons["Accept draw"])
        XCTAssertEqual(app.staticTexts["drawAward"].label, "Each player earns half a point.")
        app.buttons["Accept draw"].tap()
        waitFor(app.staticTexts["Draw · Agreed draw"])
        XCTAssertTrue(app.staticTexts["Each player earns half a point."].exists)
        XCTAssertEqual(app.staticTexts["onlineMatchScore"].label,
                       "You: half a point. Opponent: half a point. First to 15 points.")
        XCTAssertTrue(app.buttons["Next game"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Accept draw"].exists)
        try BoardRobot().auditAccessibility()
        capture(app, "online-game-C54-C58-real-agreed-draw")
        let agreed = try await peer.current(grace)
        XCTAssertEqual(agreed.state, "betweenGames")
        XCTAssertEqual(agreed.result?.reason, "agreedDraw")
        XCTAssertEqual(agreed.match.scoreHalfPoints["white"], 1)
        XCTAssertEqual(agreed.match.scoreHalfPoints["black"], 1)

        // MARK: Game 2 - promotion choice queued privately and played once on decline; Grace resigns.

        app.buttons["Next game"].tap()
        _ = try await peer.act("nextGame", as: grace)
        waitTurn("White")
        let adaSeat2 = adaSeat1 == "white" ? "black" : "white"
        let graceSeat2 = adaSeat2 == "white" ? "black" : "white"
        XCTAssertEqual(app.staticTexts["onlineOwnColour"].label, "Ada is \(sideName(adaSeat2))")
        let promotionFrom: String
        let promotionTo: String
        if adaSeat2 == "white" {
            move("a2", "a4"); waitTurn("Black")
            _ = try await peer.act("move", as: grace, fields: ["from": "g8", "to": "f6"]); waitTurn("White")
            move("a4", "a5"); waitTurn("Black")
            _ = try await peer.act("move", as: grace, fields: ["from": "f6", "to": "g8"]); waitTurn("White")
            move("a5", "a6"); waitTurn("Black")
            _ = try await peer.act("move", as: grace, fields: ["from": "g8", "to": "f6"]); waitTurn("White")
            move("a6", "b7"); waitTurn("Black")
            _ = try await peer.act("move", as: grace, fields: ["from": "f6", "to": "g8"]); waitTurn("White")
            promotionFrom = "b7"; promotionTo = "a8"
        } else {
            _ = try await peer.act("move", as: grace, fields: ["from": "g1", "to": "f3"]); waitTurn("Black")
            move("a7", "a5"); waitTurn("White")
            _ = try await peer.act("move", as: grace, fields: ["from": "f3", "to": "g1"]); waitTurn("Black")
            move("a5", "a4"); waitTurn("White")
            _ = try await peer.act("move", as: grace, fields: ["from": "g1", "to": "f3"]); waitTurn("Black")
            move("a4", "a3"); waitTurn("White")
            _ = try await peer.act("move", as: grace, fields: ["from": "f3", "to": "g1"]); waitTurn("Black")
            move("a3", "b2"); waitTurn("White")
            _ = try await peer.act("move", as: grace, fields: ["from": "g1", "to": "f3"]); waitTurn("Black")
            promotionFrom = "b2"; promotionTo = "a1"
        }
        let promotionOffer = app.buttons["Offer draw"]
        reveal(promotionOffer)
        promotionOffer.tap()
        waitText("drawOffered", "\(sideName(adaSeat2)) offered a draw.")
        let promoOfferRead = try await peer.current(grace)
        XCTAssertNil(promoOfferRead.queuedMove)
        tapSquare(promotionFrom)
        tapSquare(promotionTo)
        let promote = app.alerts["Promote pawn"]
        waitFor(promote, timeout: 5)
        promote.buttons["Knight"].tap()
        let queueConfirm = app.alerts["Queue this move?"]
        waitFor(queueConfirm, timeout: 5)
        let promotionText = "\(promotionFrom) to \(promotionTo), promote to knight"
        XCTAssertTrue(queueConfirm.staticTexts.matching(
            NSPredicate(format: "label CONTAINS %@", promotionText)).firstMatch.exists)
        queueConfirm.buttons["Queue move"].tap()
        waitText("queuedMove", "Move queued: \(promotionText).")
        let promoQueued = try await peer.current(grace)
        XCTAssertEqual(promoQueued.revision, promoOfferRead.revision)
        XCTAssertNil(promoQueued.queuedMove)
        _ = try await peer.act("declineDraw", as: grace)
        waitTurn(sideName(graceSeat2))
        XCTAssertEqual(square(promotionTo).label, "\(promotionTo), \(sideName(adaSeat2)) knight")
        XCTAssertFalse(app.staticTexts["queuedMove"].exists)
        XCTAssertFalse(app.staticTexts["drawDeclined"].exists)
        XCTAssertFalse(app.staticTexts["Automatic double"].exists)
        try BoardRobot().auditAccessibility()
        capture(app, "online-game-C53-C55-real-promotion-played")
        _ = try await peer.act("resign", as: grace)
        waitFor(app.staticTexts["\(sideName(adaSeat2)) wins · Resignation"])
        XCTAssertTrue(app.staticTexts["\(sideName(adaSeat2)) earns 1 point."].exists)
        XCTAssertEqual(app.staticTexts["onlineMatchScore"].label,
                       "You: 1 and a half points. Opponent: half a point. First to 15 points.")
        waitFor(app.buttons["Next game"])

        // MARK: Game 3 - a declined queued move triggers the automatic double separately; concession.

        app.buttons["Next game"].tap()
        _ = try await peer.act("nextGame", as: grace)
        waitTurn("White")
        let adaSeat3 = adaSeat1
        let graceSeat3 = graceSeat1
        XCTAssertEqual(app.staticTexts["onlineOwnColour"].label, "Ada is \(sideName(adaSeat3))")
        var concessionQueue: (from: String, to: String, fromLabel: String, toLabel: String)?
        var queuedConcessionGame: DrawPeer.Game?
        if adaSeat3 == "white" {
            move("e2", "e4"); waitTurn("Black")
            _ = try await peer.act("move", as: grace, fields: ["from": "g8", "to": "f6"]); waitTurn("White")
            move("g1", "f3"); waitTurn("Black")
            _ = try await peer.act("move", as: grace, fields: ["from": "b8", "to": "c6"]); waitTurn("White")
            move("d2", "d4"); waitTurn("Black")
            _ = try await peer.act("move", as: grace, fields: ["from": "a7", "to": "a6"]); waitTurn("White")
            move("c1", "g5"); waitTurn("Black")
            _ = try await peer.act("move", as: grace, fields: ["from": "a6", "to": "a5"]); waitTurn("White")
            move("f1", "b5"); waitTurn("Black")
            _ = try await peer.act("move", as: grace, fields: ["from": "a5", "to": "a4"]); waitTurn("White")
            reveal(app.buttons["Offer draw"]); app.buttons["Offer draw"].tap()
            waitText("drawOffered", "White offered a draw.")
            tapSquare("b1"); tapSquare("c3")
            let queue = app.alerts["Queue this move?"]
            waitFor(queue, timeout: 5)
            queue.buttons["Queue move"].tap()
            waitText("queuedMove", "Move queued: b1 to c3.")
            _ = try await peer.act("declineDraw", as: grace)
            waitFor(app.staticTexts["Automatic double"])
            XCTAssertEqual(app.staticTexts["automaticQuestion"].label, "Continue for 2 points?")
            XCTAssertFalse(app.staticTexts["drawDeclined"].exists, "No draw notice sits between decline and the double")
            XCTAssertFalse(app.staticTexts["queuedMove"].exists)
            XCTAssertTrue(app.buttons["Continue"].exists && app.buttons["Stop"].exists)
            XCTAssertFalse(app.buttons["Accept draw"].exists)
            XCTAssertTrue(app.buttons["Leave match"].exists)
            try BoardRobot().auditAccessibility()
            capture(app, "online-game-C55-real-automatic-after-draw-decline")
            reveal(app.buttons["Continue"]); app.buttons["Continue"].tap()
            let decision = try await peer.current(grace)
            let decisionId = try XCTUnwrap(decision.pendingAutomatic?.decisionId)
            _ = try await peer.act("answerAutomatic", as: grace, fields: ["decisionId": decisionId, "answer": "continue"])
            waitTurn("Black")
            XCTAssertTrue(app.staticTexts["Stake: 2 points"].waitForExistence(timeout: 10))
            _ = try await peer.act("move", as: grace, fields: ["from": "e7", "to": "e5"])
            waitTurn("White")
            reveal(app.buttons["Offer draw"]); app.buttons["Offer draw"].tap()
            waitText("drawOffered", "White offered a draw.")
            let fromLabel = square("h2").label
            tapSquare("h2"); tapSquare("h3")
            let queue2 = app.alerts["Queue this move?"]
            waitFor(queue2, timeout: 5)
            queue2.buttons["Queue move"].tap()
            waitText("queuedMove", "Move queued: h2 to h3.")
            let snapshot = try await peer.current(grace)
            XCTAssertNil(snapshot.queuedMove)
            XCTAssertEqual(snapshot.state, "awaitingDraw")
            queuedConcessionGame = snapshot
            concessionQueue = ("h2", "h3", fromLabel, "h3, Empty")
        } else {
            _ = try await peer.act("move", as: grace, fields: ["from": "e2", "to": "e4"]); waitTurn("Black")
            move("g8", "f6"); waitTurn("White")
            _ = try await peer.act("move", as: grace, fields: ["from": "g1", "to": "f3"]); waitTurn("Black")
            move("b8", "c6"); waitTurn("White")
            _ = try await peer.act("move", as: grace, fields: ["from": "d2", "to": "d4"]); waitTurn("Black")
            move("d7", "d5"); waitTurn("White")
            _ = try await peer.act("move", as: grace, fields: ["from": "c1", "to": "g5"]); waitTurn("Black")
            move("e7", "e5"); waitTurn("White")
            _ = try await peer.act("move", as: grace, fields: ["from": "h2", "to": "h3"]); waitTurn("Black")
            move("f8", "c5"); waitTurn("White")
            _ = try await peer.act("move", as: grace, fields: ["from": "h3", "to": "h4"]); waitTurn("Black")
            reveal(app.buttons["Offer draw"]); app.buttons["Offer draw"].tap()
            waitText("drawOffered", "Black offered a draw.")
            tapSquare("c8"); tapSquare("d7")
            let queue = app.alerts["Queue this move?"]
            waitFor(queue, timeout: 5)
            queue.buttons["Queue move"].tap()
            waitText("queuedMove", "Move queued: c8 to d7.")
            _ = try await peer.act("declineDraw", as: grace)
            waitFor(app.staticTexts["Automatic double"])
            XCTAssertEqual(app.staticTexts["automaticQuestion"].label, "Continue for 2 points?")
            XCTAssertFalse(app.staticTexts["drawDeclined"].exists, "No draw notice sits between decline and the double")
            XCTAssertFalse(app.staticTexts["queuedMove"].exists)
            XCTAssertTrue(app.buttons["Continue"].exists && app.buttons["Stop"].exists)
            XCTAssertFalse(app.buttons["Accept draw"].exists)
            XCTAssertTrue(app.buttons["Leave match"].exists)
            try BoardRobot().auditAccessibility()
            capture(app, "online-game-C55-real-automatic-after-draw-decline")
            reveal(app.buttons["Continue"]); app.buttons["Continue"].tap()
            let decision = try await peer.current(grace)
            let decisionId = try XCTUnwrap(decision.pendingAutomatic?.decisionId)
            _ = try await peer.act("answerAutomatic", as: grace, fields: ["decisionId": decisionId, "answer": "continue"])
            waitTurn("White")
            XCTAssertTrue(app.staticTexts["Stake: 2 points"].waitForExistence(timeout: 10))
            _ = try await peer.act("move", as: grace, fields: ["from": "a2", "to": "a3"])
            waitTurn("Black")
            reveal(app.buttons["Offer draw"]); app.buttons["Offer draw"].tap()
            waitText("drawOffered", "Black offered a draw.")
            let fromLabel = square("h7").label
            tapSquare("h7"); tapSquare("h6")
            let queue2 = app.alerts["Queue this move?"]
            waitFor(queue2, timeout: 5)
            queue2.buttons["Queue move"].tap()
            waitText("queuedMove", "Move queued: h7 to h6.")
            let snapshot = try await peer.current(grace)
            XCTAssertNil(snapshot.queuedMove)
            XCTAssertEqual(snapshot.state, "awaitingDraw")
            queuedConcessionGame = snapshot
            concessionQueue = ("h7", "h6", fromLabel, "h6, Empty")
        }

        let leave = app.buttons["Leave match"]
        reveal(leave)
        leave.tap()
        let leaveAlert = app.alerts["Leave this match?"]
        waitFor(leaveAlert, timeout: 5)
        leaveAlert.buttons["Confirm"].tap()
        waitFor(app.staticTexts["onlineMatchResult"])
        XCTAssertEqual(app.staticTexts["onlineMatchResult"].label, "You conceded the match")
        XCTAssertFalse(app.staticTexts["queuedMove"].exists)
        XCTAssertFalse(app.staticTexts["drawOffered"].exists)
        XCTAssertFalse(app.staticTexts["Each player earns half a point."].exists, "No award for an unfinished game")
        XCTAssertEqual(app.staticTexts["onlineMatchScore"].label,
                       "You: 1 and a half points. Opponent: half a point. First to 15 points.")
        let queued = try XCTUnwrap(concessionQueue)
        XCTAssertEqual(square(queued.from).label, queued.fromLabel, "The queued move did not play")
        XCTAssertEqual(square(queued.to).label, queued.toLabel)
        let beforeConcession = try XCTUnwrap(queuedConcessionGame)
        let afterConcession = try await peer.current(grace)
        XCTAssertEqual(afterConcession.state, "matchOver")
        XCTAssertNil(afterConcession.result, "A conceded unfinished game has no result or award")
        XCTAssertEqual(afterConcession.match.result?.reason, "concession")
        XCTAssertEqual(afterConcession.match.result?.winner, graceSeat3)
        XCTAssertNil(afterConcession.queuedMove)
        XCTAssertNil(afterConcession.pendingDraw)
        XCTAssertEqual(afterConcession.fen, beforeConcession.fen)
        XCTAssertEqual(afterConcession.match.scoreHalfPoints, beforeConcession.match.scoreHalfPoints)
        XCTAssertTrue(app.buttons["Join another match"].exists)
        app.swipeDown(); app.swipeDown()
        try BoardRobot().auditAccessibility()
        capture(app, "online-game-C56-C57-real-concession")
    }

    // MARK: - Helpers

    @MainActor private func open(_ reply: [String: Any], actions: [String: [String: Any]] = [:]) throws -> XCUIApplication {
        let app = XCUIApplication()
        try launch(app, reply: reply, actions: actions)
        return app
    }

    @MainActor private func launch(_ app: XCUIApplication, reply: [String: Any],
                                   actions: [String: [String: Any]] = [:],
                                   scripts: [String: String] = [:]) throws {
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "draw-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_REPLY": try json(reply)]
        if !actions.isEmpty {
            app.launchEnvironment["CUTE_UITEST_ONLINE_ACTION_REPLIES"] = try json(actions)
        }
        app.launchEnvironment.merge(scripts) { _, new in new }
        app.launch()
        app.staticTexts["Online play"].tap()
        let resume = app.buttons["Resume online match"]
        XCTAssertTrue(resume.waitForExistence(timeout: 10))
        resume.tap()
    }

    private func fixtureResponse(_ name: String) throws -> [String: Any] {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: name, withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        return try XCTUnwrap(fixture["response"] as? [String: Any])
    }

    private func fixtureGame(_ name: String) throws -> [String: Any] {
        try XCTUnwrap(try fixtureResponse(name)["game"] as? [String: Any])
    }

    private func accepted(_ game: [String: Any]) -> [String: Any] {
        ["seat": game["seat"] as? String ?? "white", "acceptedRevision": game["revision"] ?? 0, "game": game]
    }

    private func json(_ object: [String: Any]) throws -> String {
        String(decoding: try JSONSerialization.data(withJSONObject: object), as: UTF8.self)
    }

    @MainActor private func capture(_ app: XCUIApplication, _ name: String) {
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = name
        screenshot.lifetime = .keepAlways
        add(screenshot)
    }
}

private struct DrawPlayer {
    let name: String
    let token: String
}

/// The other Player uses the public HTTPS contract; the app uses its ordinary network transport.
@MainActor private struct DrawPeer {
    struct Game: Decodable, Equatable {
        struct Match: Decodable, Equatable {
            struct Result: Decodable, Equatable {
                let winner: String?
                let reason: String
            }
            let id: String
            let scoreHalfPoints: [String: Int]
            let result: Result?
        }
        struct Draw: Decodable, Equatable { let offerer: String; let responder: String }
        struct PendingAutomatic: Decodable, Equatable {
            let decisionId: String
            let currentStake: Int
            let proposedStake: Int
            let yourAnswer: String?
        }
        struct Result: Decodable, Equatable {
            let winner: String?
            let reason: String
            let awardHalfPoints: [String: Int]
        }
        let id: String
        let revision: Int
        let seat: String
        let state: String
        let fen: String?
        let stake: Int
        let offerDrawAvailable: Bool
        let pendingDraw: Draw?
        let queuedMove: [String: String]?
        let pendingAutomatic: PendingAutomatic?
        let result: Result?
        let match: Match
    }
    private struct Envelope: Decodable { let game: Game }
    let endpoint: URL

    func join(_ player: DrawPlayer) async throws -> Game {
        try await request("v1/me/joins", as: player, body: ["joinId": UUID().uuidString])
    }

    func current(_ player: DrawPlayer) async throws -> Game {
        try await request("v1/me/game", as: player)
    }

    func act(_ kind: String, as player: DrawPlayer, fields: [String: String] = [:]) async throws -> Game {
        let game = try await current(player)
        var body = fields as [String: Any]
        body["kind"] = kind
        body["actionId"] = UUID().uuidString
        body["gameId"] = game.id
        body["expectedRevision"] = game.revision
        return try await request("v1/me/game/actions", as: player, body: body)
    }

    private func request(_ path: String, as player: DrawPlayer, body: [String: Any]? = nil) async throws -> Game {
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
        return try JSONDecoder().decode(Envelope.self, from: data).game
    }
}
