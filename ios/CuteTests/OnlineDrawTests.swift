import Foundation
import Testing
@testable import Cute

/// The online board's draw offer, private queued move, recipient answer and leave flow, as the model sees the
/// contract's confirmed snapshots.
@MainActor @Suite struct OnlineDrawTests {
    private static let matchID = "00000000-0000-4000-8000-000000000201"

    @Test func ordinaryPlayOffersDrawWithoutChangingTheBoardAndShowsWaitingToTheOfferer() async throws {
        let transport = DrawTransport(body: try drawLookup("lookup-playing"))
        let store = DrawPendingStore()
        let game = try await openDraw(transport, store: store)
        #expect(game.canOfferDraw)
        #expect(game.canMove)
        #expect(game.canResign)
        #expect(game.canOfferDouble)

        transport.body = try drawActionReply(drawGame("draw-offered"))
        await game.offerDraw()
        let sent = try #require(store.sent.last)
        #expect(sent.kind == "offerDraw")
        #expect(sent.expectedRevision == 1)
        #expect(sent.from == nil && sent.to == nil && sent.promotion == nil)
        #expect(store.pending == nil)

        #expect(game.reply?.game.state == .awaitingDraw)
        #expect(game.reply?.game.position == .opening, "The offer does not move a piece")
        #expect(game.pendingDraw == OnlineSnapshot.DrawOffer(offerer: .white, responder: .black))
        #expect(!game.canMove)
        #expect(!game.canResign)
        #expect(!game.canOfferDouble)
        #expect(!game.canOfferDraw)
        #expect(!game.canAnswerDouble)
        #expect(!game.canAnswerDraw, "Only the opponent answers the offer")
        #expect(game.canLeaveMatch, "Leave match stays available during an open offer")
        #expect(game.canQueueMove, "The offerer may privately queue one move")
        #expect(game.destinations.isEmpty)
        game.tap(Square("g1")!)
        #expect(game.selection == Square("g1"))
        #expect(game.destinations == Set([Square("f3")!, Square("h3")!]))
        #expect(game.tag(on: .white) == nil && game.tag(on: .black) == nil,
                "No ordinary turn is announced while the offer waits")
        #expect(game.bandAbove.headline == "Waiting for Black", "No ordinary turn is announced while the offer waits")
        #expect(game.bandAbove.caption == "You offered a draw")
    }

    // MARK: The draw on the board (online-game#C51–C58)

    @Test func offerDrawIsAGameActionLiveOnlyOnYourTurnWhenTheServiceAllowsIt() async throws {
        let game = try await openDraw(DrawTransport(body: try drawLookup("lookup-playing")))
        #expect(game.actions == OnlineGame.GameActions(offerDraw: true, resign: true))
        let spent = try await openDraw(DrawTransport(body: try drawLookup(try declinedOfferer())))
        #expect(spent.actions == OnlineGame.GameActions(offerDraw: false, resign: true))
        let waiting = try await openDraw(DrawTransport(body: try drawLookup(drawGame("draw-offered"))))
        #expect(waiting.actions == OnlineGame.GameActions(offerDraw: false, resign: false),
                "While the offer waits, Offer draw and Resign pause in place")
    }

    @Test func theOffererWaitsWithTheirOfferAsTheCaptionAndNothingToAnswer() async throws {
        let game = try await openDraw(DrawTransport(body: try drawLookup(drawGame("draw-offered"))))
        #expect(game.bandAbove.headline == "Waiting for Black")
        #expect(game.bandAbove.caption == "You offered a draw")
        #expect(game.bandAbove.spoken == "Waiting for Black. You offered a draw.")
        #expect(game.answerRow == .none)
        #expect(game.prompt == nil)
        #expect(!game.isBoardLocked, "The offerer may still select a move to queue")
    }

    @Test func theOffererSeesTheirConfirmedQueuedMoveAsTheCaptionInstead() async throws {
        let game = try await openDraw(DrawTransport(body: try drawLookup(drawGame("draw-queued"))))
        #expect(game.bandAbove.headline == "Waiting for Black")
        #expect(game.bandAbove.caption == "Move queued: g1 to f3.")
        #expect(game.bandAbove.spoken == "Waiting for Black. Move queued: g1 to f3.")
        #expect(game.isBoardLocked, "The one queued move can't be replaced")
    }

    @Test func theRecipientIsAskedWithAcceptDrawAndDeclineDrawInTheAnswerRow() async throws {
        let game = try await openDraw(DrawTransport(body: try drawLookup(drawGame("draw-recipient-read"))))
        #expect(game.bandAbove.headline == "White offered a draw.")
        #expect(game.bandAbove.caption == nil, "The recipient never learns of a queued move")
        #expect(game.answerRow == .drawAnswers(
            accept: AnswerContent(label: "Accept draw", consequence: "Draw: ½ point each",
                                  spokenConsequence: "Draw: half a point each"),
            decline: AnswerContent(label: "Decline draw", consequence: "Play on")))
        #expect(game.prompt == "White offered a draw. Accept draw: draw: half a point each. Decline draw: play on.")
        #expect(game.isBoardLocked)
        #expect(game.tag(on: .white) == nil && game.tag(on: .black) == nil)
    }

    @Test func afterADeclineTheOffererSeesDrawDeclinedUnderTheirTurnUntilTheyMove() async throws {
        let game = try await openDraw(DrawTransport(body: try drawLookup(try declinedOfferer())))
        #expect(game.bandAbove.headline == "Your move")
        #expect(game.bandAbove.caption == "Draw declined.")
        #expect(game.bandAbove.spoken == "Your move. Draw declined.")
    }

    @Test func aLateQueueAfterADeclineExplainsYourMoveWasntPlayed() async throws {
        let transport = DrawTransport(body: try drawLookup(drawGame("draw-offered")))
        let game = try await openDraw(transport)
        game.tap(Square("g1")!)
        await game.move(to: Square("f3")!)
        let candidate = try #require(game.queueCandidate)
        transport.rejectActions = true
        transport.body = try drawLookup(try declinedOfferer())
        await game.confirmQueueMove(candidate)
        #expect(game.bandAbove.headline == "Your move")
        #expect(game.bandAbove.caption == "Draw declined. Your move wasn’t played.")
    }

    @Test func queueingAsksFirstOverTheBoardNamingTheMove() async throws {
        let game = try await openDraw(DrawTransport(body: try drawLookup(drawGame("draw-offered"))))
        game.tap(Square("g1")!)
        await game.move(to: Square("f3")!)
        let question = try #require(game.queueQuestion)
        #expect(question.eyebrow == "Queue move")
        #expect(question.question == "Queue g1 to f3?")
        #expect(question.consequence == "It will play if your opponent declines the draw. You can’t change it after queuing.")
        #expect(question.action == "Queue move")
        #expect(question.wayBack == "Cancel")
    }

    @Test func offeringIsNotPossibleOffTurnOrDuringEitherDouble() async throws {
        var offTurn = try drawGame("lookup-playing")
        offTurn["seat"] = "black"
        offTurn["offerDrawAvailable"] = false
        let transport = DrawTransport(body: try drawLookup(offTurn))
        let game = try await openDraw(transport)
        #expect(!game.canOfferDraw)
        await game.offerDraw()
        #expect(transport.postCount == 0)

        let awaitingDouble = try mutated(drawGame("lookup-playing")) { game in
            game["state"] = "awaitingDouble"
            game["pendingDouble"] = ["offerer": "black", "responder": "white"]
            game["offerDrawAvailable"] = false
            game["legalMoves"] = []
        }
        transport.body = try drawLookup(awaitingDouble)
        await game.refresh()
        #expect(!game.canOfferDraw)
        await game.offerDraw()
        #expect(transport.postCount == 0)

        let awaitingAutomatic = try mutated(drawGame("automatic-triggered")) { game in
            game["offerDrawAvailable"] = false
        }
        transport.body = try drawLookup(awaitingAutomatic)
        await game.refresh()
        #expect(!game.canOfferDraw)
        await game.offerDraw()
        #expect(transport.postCount == 0)
    }

    @Test func recipientCanOnlyAnswerAndAcceptingAwardsHalfTheStakeOnTheUnchangedBoard() async throws {
        let transport = DrawTransport(body: try drawLookup(drawGame("draw-recipient-read")))
        let store = DrawPendingStore()
        let game = try await openDraw(transport, store: store)
        #expect(game.reply?.seat == .black)
        #expect(game.reply?.game.position == .opening)
        #expect(game.pendingDraw == OnlineSnapshot.DrawOffer(offerer: .white, responder: .black))
        #expect(game.canAnswerDraw)
        #expect(!game.canQueueMove)
        #expect(!game.canMove)
        #expect(!game.canResign)
        #expect(!game.canOfferDouble)
        #expect(!game.canOfferDraw)
        #expect(game.canLeaveMatch)
        #expect(game.queuedMove == nil)
        game.tap(Square("e7")!)
        #expect(game.selection == nil, "The responder cannot select a move")
        #expect(game.destinations.isEmpty)
        // Reopen cleanly for acceptance: the recipient answers from the pre-queue revision.
        let acceptTransport = DrawTransport(body: try drawLookup(drawGame("draw-recipient-read")))
        let acceptStore = DrawPendingStore()
        let accepting = try await openDraw(acceptTransport, store: acceptStore)
        var accepted = try mutated(drawGame("draw-accepted")) { game in
            game["seat"] = "black"
            game["fen"] = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        }
        accepted["match"] = ["id": Self.matchID, "target": 15, "scoreHalfPoints": ["white": 1, "black": 1],
                             "ready": ["white": false, "black": false], "result": NSNull()]
        acceptTransport.body = try drawActionReply(accepted, acceptedRevision: 5)
        await accepting.answerDraw(accept: true)
        let sent = try #require(acceptStore.sent.last)
        #expect(sent.kind == "acceptDraw")
        #expect(sent.expectedRevision == 2, "Answering works from the unchanged pre-queue revision")
        #expect(acceptStore.pending == nil)
        #expect(accepting.reply?.game.state == .betweenGames)
        #expect(accepting.reply?.game.result == .draw(.agreement))
        #expect(accepting.reply?.game.award == .split(1))
        #expect(accepting.reply?.game.match[.white] == Points(halves: 1))
        #expect(accepting.reply?.game.match[.black] == Points(halves: 1))
        #expect(accepting.reply?.game.position == .opening, "The accepted draw is on the unchanged board")
        #expect(accepting.pendingDraw == nil)
        #expect(accepting.queuedMove == nil)
        #expect(!accepting.canAnswerDraw)
    }

    @Test func offererQueuesOneLegalMovePrivatelyOnlyAfterConfirming() async throws {
        let transport = DrawTransport(body: try drawLookup(drawGame("draw-offered")))
        let store = DrawPendingStore()
        let game = try await openDraw(transport, store: store)
        game.tap(Square("g1")!)
        await game.move(to: Square("f3")!)
        #expect(game.queueCandidate == Move(from: Square("g1")!, to: Square("f3")!))
        #expect(transport.postCount == 0, "Selecting is not yet queued")
        game.cancelQueueMove()
        #expect(game.queueCandidate == nil)
        #expect(game.selection == nil)
        #expect(transport.postCount == 0)

        game.tap(Square("g1")!)
        await game.move(to: Square("f3")!)
        let candidate = try #require(game.queueCandidate)
        transport.body = try drawActionReply(drawGame("draw-queued"), acceptedRevision: 2)
        await game.confirmQueueMove(candidate)
        let sent = try #require(store.sent.last)
        #expect(sent.kind == "queueMove")
        #expect(sent.from == "g1")
        #expect(sent.to == "f3")
        #expect(sent.promotion == nil)
        #expect(sent.expectedRevision == 2)
        #expect(store.pending == nil)
        #expect(game.queuedMove == Move(from: Square("g1")!, to: Square("f3")!))
        #expect(game.reply?.game.revision == 2, "The private queue keeps the shared revision")
        #expect(game.reply?.game.position == .opening, "The board is unchanged before a decline")
        #expect(!game.canQueueMove, "The one queued move cannot be replaced or cancelled")
        #expect(game.canLeaveMatch)
        game.tap(Square("e2")!)
        #expect(game.selection == nil)
        await game.confirmQueueMove(candidate)
        #expect(transport.postCount == 1, "A second queue is not sent")
    }

    @Test func aQueuedMoveRequiresAConfirmedPromotionPiece() async throws {
        var offered = try mutated(drawGame("draw-offered")) { game in
            game["fen"] = "4k3/P7/8/8/8/8/8/4K3 w - - 0 1"
            game["legalMoves"] = ["queen", "rook", "bishop", "knight"].map {
                ["from": "a7", "to": "a8", "promotion": $0]
            }
        }
        offered["inCheck"] = false
        let transport = DrawTransport(body: try drawLookup(offered))
        let store = DrawPendingStore()
        let game = try await openDraw(transport, store: store)
        game.tap(Square("a7")!)
        await game.move(to: Square("a8")!)
        #expect(game.promotionChoices == [.queen, .rook, .bishop, .knight])
        #expect(game.queueCandidate == nil)
        game.cancelPromotion()
        #expect(game.promotionChoices.isEmpty)
        #expect(game.queueCandidate == nil)
        #expect(transport.postCount == 0)

        game.tap(Square("a7")!)
        await game.move(to: Square("a8")!)
        game.prepareQueuePromotion(.knight)
        #expect(game.queueCandidate == Move(from: Square("a7")!, to: Square("a8")!, promotion: .knight))
        #expect(game.promotionChoices.isEmpty)
        var queued = try mutated(drawGame("draw-queued")) { game in
            game["fen"] = "4k3/P7/8/8/8/8/8/4K3 w - - 0 1"
            game["queuedMove"] = ["from": "a7", "to": "a8", "promotion": "knight"]
            game["legalMoves"] = []
        }
        queued["inCheck"] = false
        let candidate = try #require(game.queueCandidate)
        transport.body = try drawActionReply(queued, acceptedRevision: 2)
        await game.confirmQueueMove(candidate)
        let sent = try #require(store.sent.last)
        #expect(sent.kind == "queueMove")
        #expect(sent.from == "a7")
        #expect(sent.to == "a8")
        #expect(sent.promotion == "knight")
        #expect(game.queuedMove == Move(from: Square("a7")!, to: Square("a8")!, promotion: .knight))
    }

    @Test func anUnchangedRevisionPollCannotEraseTheOfferersConfirmedQueue() async throws {
        let transport = DrawTransport(body: try drawLookup(drawGame("draw-queued")))
        let game = try await openDraw(transport)
        #expect(game.queuedMove != nil)
        #expect(game.reply?.game.revision == 2)
        transport.body = try drawLookup(drawGame("draw-offered"))
        await game.refresh(polling: true)
        #expect(game.queuedMove == Move(from: Square("g1")!, to: Square("f3")!),
                "A pre-queue read at the same revision must not replace the confirmed private queue")
        #expect(game.reply?.game.revision == 2)
        transport.body = try drawLookup(drawGame("draw-queued"))
        await game.refresh(polling: true)
        #expect(game.queuedMove == Move(from: Square("g1")!, to: Square("f3")!))
    }

    @Test func anUnchangedRevisionQueueReceiptUpdatesTheOffererWithoutRegressingOtherState() async throws {
        let transport = DrawTransport(body: try drawLookup(drawGame("draw-offered")))
        let store = DrawPendingStore()
        let game = try await openDraw(transport, store: store)
        transport.body = try drawActionReply(drawGame("draw-queued"), acceptedRevision: 2)
        game.tap(Square("g1")!)
        await game.move(to: Square("f3")!)
        let candidate = try #require(game.queueCandidate)
        await game.confirmQueueMove(candidate)
        #expect(game.reply?.game.revision == 2)
        #expect(game.queuedMove != nil)
        transport.body = try drawLookup(drawGame("draw-accepted"))
        await game.refresh(polling: true)
        #expect(game.reply?.game.state == .betweenGames)
        #expect(game.queuedMove == nil, "A newer revision replaces the queued offer state")
        #expect(game.reply?.game.result == .draw(.agreement))
    }

    @Test func decliningWithoutAQueuedMoveLeavesTheOffererOnMoveAndSpentThisTurn() async throws {
        let declined = try declinedOfferer()
        let transport = DrawTransport(body: try drawLookup(declined))
        let game = try await openDraw(transport)
        #expect(game.reply?.game.state == .playing)
        #expect(game.position?.sideToMove == .white, "The offerer keeps the move")
        #expect(game.canMove)
        #expect(!game.canOfferDraw, "The turn's one offer is spent after a decline")
        #expect(game.drawDeclined)
        #expect(game.pendingDraw == nil)
        #expect(game.queuedMove == nil)
        #expect(game.reply?.game.result == nil)
        let before = try #require(game.position)
        await game.offerDraw()
        #expect(transport.postCount == 0, "A declined turn cannot offer again")
        #expect(game.position == before)
    }

    @Test func decliningWithAQueuedMovePlaysItOnceAndShowsNoDrawNotice() async throws {
        let transport = DrawTransport(body: try drawLookup(drawGame("draw-recipient-read")))
        let store = DrawPendingStore()
        let game = try await openDraw(transport, store: store)
        transport.body = try drawActionReply(drawGame("draw-declined"))
        await game.answerDraw(accept: false)
        let sent = try #require(store.sent.last)
        #expect(sent.kind == "declineDraw")
        #expect(sent.expectedRevision == 2)
        #expect(game.reply?.game.state == .playing)
        #expect(game.reply?.game.pendingDraw == nil)
        #expect(game.reply?.game.queuedMove == nil, "The recipient never sees the queued move")
        #expect(game.position == Position(fen: "rnbqkbnr/pppppppp/8/8/8/5N2/PPPPPPPP/RNBQKB1R b KQkq - 1 1"))
        #expect(game.reply?.game.stake == 1)
        #expect(game.reply?.game.match[.white] == Points(0))
        #expect(!game.drawDeclined, "A decline is not shown to the recipient as a notice")
        #expect(game.queuedMove == nil)
    }

    @Test func aDeclineThatTriggersAnAutomaticDoubleShowsTheDecisionSeparately() async throws {
        let transport = DrawTransport(body: try drawLookup(drawGame("draw-recipient-read")))
        let store = DrawPendingStore()
        let game = try await openDraw(transport, store: store)
        var triggered = try drawGame("automatic-triggered")
        triggered["seat"] = "black"
        triggered["names"] = ["white": "Ada", "black": "Grace"]
        transport.body = try drawActionReply(triggered, acceptedRevision: 3)
        await game.answerDraw(accept: false)
        #expect(store.sent.last?.kind == "declineDraw")
        #expect(game.reply?.game.state == .awaitingAutomatic)
        #expect(game.pendingAutomatic?.currentStake == 1)
        #expect(game.pendingAutomatic?.proposedStake == 2)
        #expect(game.canAnswerAutomatic)
        #expect(game.automaticOutcome == nil, "No draw-notice dismissal sits between decline and the decision")
        #expect(game.pendingDraw == nil)
        #expect(!game.drawDeclined)
        #expect(game.canLeaveMatch)
    }

    @Test func theDrawDeclinedNoticeOnlyDescribesTheOfferersSpentTurn() async throws {
        let playing = try await openDraw(DrawTransport(body: try drawLookup("lookup-playing")))
        #expect(!playing.drawDeclined)

        var opponentTurn = try mutated(drawGame("draw-offered")) { game in
            game["state"] = "playing"
            game["revision"] = 3
            game["pendingDraw"] = NSNull()
            game["queuedMove"] = NSNull()
            game["offerDrawAvailable"] = false
            game["fen"] = "rnbqkbnr/pppppppp/8/8/8/5N2/PPPPPPPP/RNBQKB1R b KQkq - 1 1"
        }
        opponentTurn["legalMoves"] = []
        let notOnMove = try await openDraw(DrawTransport(body: try drawLookup(opponentTurn)))
        #expect(notOnMove.reply?.game.position?.sideToMove == .black)
        #expect(!notOnMove.drawDeclined, "A spent offer is only a notice on the offerer's own turn")
    }

    @Test func leaveMatchDuringAnOpenOfferConcedesWithoutPlayingOrRevealingTheQueue() async throws {
        let transport = DrawTransport(body: try drawLookup(drawGame("draw-queued")))
        let store = DrawPendingStore()
        let game = try await openDraw(transport, store: store)
        let displayed = try #require(game.reply?.game)
        #expect(game.queuedMove != nil)
        var concession = try drawGame("draw-concession")
        concession["seat"] = "white"
        concession["names"] = ["white": "Ada", "black": "Grace"]
        concession["match"] = ["id": Self.matchID, "target": 15, "scoreHalfPoints": ["white": 0, "black": 0],
                               "ready": NSNull(), "result": ["winner": "black", "reason": "concession"]]
        transport.body = try drawActionReply(concession, acceptedRevision: 3)
        await game.leaveMatch(displayed)
        let sent = try #require(store.sent.last)
        #expect(sent.kind == "leaveMatch")
        #expect(sent.expectedRevision == 2, "The private queue did not advance the shared revision")
        #expect(game.reply?.game.state == .matchOver)
        #expect(game.reply?.game.result == nil, "No result or award for the unfinished game")
        #expect(game.reply?.game.match.result == .concession(winner: .black))
        #expect(game.pendingDraw == nil)
        #expect(game.queuedMove == nil, "Concession discards and does not reveal any queued move")
        #expect(game.reply?.game.position == .opening, "The last committed board is kept")
        #expect(!game.canLeaveMatch)
    }

    @Test func aQueueRejectedAfterTheOfferClosedRefreshesAndExplainsItWasNotPlayed() async throws {
        let transport = DrawTransport(body: try drawLookup(drawGame("draw-offered")))
        let store = DrawPendingStore()
        let game = try await openDraw(transport, store: store)
        game.tap(Square("g1")!)
        await game.move(to: Square("f3")!)
        let declined = try declinedOfferer()
        let candidate = try #require(game.queueCandidate)
        transport.rejectActions = true
        transport.body = try drawLookup(declined)
        await game.confirmQueueMove(candidate)
        let sent = try #require(store.sent.last)
        #expect(sent.kind == "queueMove")
        #expect(sent.from == "g1" && sent.to == "f3")
        #expect(store.pending == nil, "A rejected request is not retried against the newer state")
        #expect(game.connection == .current)
        #expect(game.reply?.game.revision == 3)
        #expect(game.position == .opening, "The late queued move was not played")
        #expect(game.canMove, "After a decline the offerer can still move normally")
        #expect(!game.canOfferDraw)
        #expect(game.drawDeclined)
        #expect(game.queueMoveTooLate)
        #expect(!game.actionRejected)
        #expect(transport.postCount == 1)
    }

    @Test func aQueueRejectedAfterAcceptanceUsesTheOrdinaryRejectedActionNotice() async throws {
        let transport = DrawTransport(body: try drawLookup(drawGame("draw-offered")))
        let store = DrawPendingStore()
        let game = try await openDraw(transport, store: store)
        game.tap(Square("g1")!)
        await game.move(to: Square("f3")!)
        let candidate = try #require(game.queueCandidate)
        transport.rejectActions = true
        transport.body = try drawActionReply(drawGame("draw-accepted"), acceptedRevision: 5)
        await game.confirmQueueMove(candidate)
        #expect(game.connection == .current)
        #expect(game.reply?.game.state == .betweenGames)
        #expect(game.actionRejected)
        #expect(!game.queueMoveTooLate, "The late-queue explanation belongs only to a decline where play continues")
        #expect(game.queuedMove == nil)
        #expect(game.position == Position(fen: "rnbqkbnr/pppppppp/8/8/8/5N2/PPPPPPPP/RNBQKB1R b KQkq - 1 1"))
    }

    @Test func targetReachedByAnAgreedDrawShowsTheMatchOverState() async throws {
        var accepted = try mutated(drawGame("draw-accepted")) { game in
            game["seat"] = "black"
            game["state"] = "matchOver"
            game["result"] = ["winner": NSNull(), "reason": "agreedDraw",
                              "awardHalfPoints": ["white": 2, "black": 2]]
            game["match"] = ["id": Self.matchID, "target": 15,
                             "scoreHalfPoints": ["white": 30, "black": 30],
                             "ready": NSNull(), "result": ["winner": NSNull(), "reason": "targetReached"]]
        }
        accepted["legalMoves"] = []
        let transport = DrawTransport(body: try drawLookup(drawGame("draw-recipient-read")))
        let game = try await openDraw(transport)
        transport.body = try drawActionReply(accepted, acceptedRevision: 5)
        await game.answerDraw(accept: true)
        #expect(game.reply?.game.state == .matchOver)
        #expect(game.reply?.game.result == .draw(.agreement))
        #expect(game.reply?.game.award == .split(2))
        #expect(game.reply?.game.match.result == .targetReached(winner: nil))
        #expect(!game.canStartNextGame)
        #expect(game.canJoinAnotherMatch)
    }

    @Test func reopeningRecoversTheConfirmedOfferAndPrivateQueueAcrossDisconnection() async throws {
        let transport = DrawTransport(body: try drawLookup(drawGame("draw-queued")))
        let store = DrawPendingStore()
        let game = try await openDraw(transport, store: store)
        #expect(game.queuedMove == Move(from: Square("g1")!, to: Square("f3")!))
        let before = try #require(game.reply)
        transport.failNextFetch = true
        await game.refresh()
        #expect(game.connection == .disconnected)
        #expect(game.reply?.game == before.game, "A disconnected board keeps the last confirmed offer and queue")
        #expect(game.reply?.seat == before.seat)
        #expect(game.queuedMove != nil)

        let reopened = try await openDraw(transport, store: store)
        #expect(reopened.connection == .current)
        #expect(reopened.pendingDraw == OnlineSnapshot.DrawOffer(offerer: .white, responder: .black))
        #expect(reopened.queuedMove == Move(from: Square("g1")!, to: Square("f3")!))
        #expect(reopened.reply?.game.position == .opening)
    }

    @Test(arguments: ["offerDraw", "queueMove", "acceptDraw", "declineDraw", "leaveMatch"])
    func aLostReplyRetriesTheExactSavedDrawRequestAfterReopening(kind: String) async throws {
        let setup = try lostActionSetup(kind)
        let transport = DrawTransport(body: try drawLookup(setup.initial))
        let store = DrawPendingStore()
        let service = OnlineService(baseURL: try #require(URL(string: "https://example.test")), transport: transport)
        let first = OnlineGame(service: service, matchID: Self.matchID, playerToken: "private-seat", pendingStore: store)
        await first.refresh()
        transport.failActions = true
        await setup.perform(first)
        #expect(first.connection == .disconnected)
        #expect(first.reply?.game.revision == setup.initialRevision,
                "An unconfirmed draw action is never shown as committed")
        let saved = try #require(store.pending)
        #expect(saved.kind == kind)
        let firstBody = try #require(transport.requests.last(where: { $0.httpMethod == "POST" })?.httpBody)

        transport.failActions = false
        transport.body = try drawActionReply(setup.confirmed, acceptedRevision: setup.confirmedRevision)
        let reopened = OnlineGame(service: service, matchID: Self.matchID, playerToken: "private-seat", pendingStore: store)
        await reopened.refresh()
        let bodies = transport.requests.filter { $0.httpMethod == "POST" }.compactMap(\.httpBody)
        #expect(bodies.count == 2)
        #expect(bodies.first == firstBody)
        #expect(bodies.last == firstBody, "The exact saved request is retried unchanged")
        #expect(store.pending == nil)
        #expect(reopened.connection == .current)
        #expect(reopened.reply?.game.state == setup.confirmedState)
        #expect(reopened.reply?.game.revision == setup.confirmedRevision)
    }
}

/// The initial reply, the action to send and the confirmed snapshot after its lost reply.
private struct LostDrawAction {
    let initial: [String: Any]
    let confirmed: [String: Any]
    let initialRevision: Int
    let confirmedRevision: Int
    let confirmedState: OnlineSnapshot.State
    let perform: @MainActor (OnlineGame) async -> Void
}

@MainActor
private func lostActionSetup(_ kind: String) throws -> LostDrawAction {
    switch kind {
    case "offerDraw":
        let initial = try drawGame("lookup-playing")
        let confirmed = try drawGame("draw-offered")
        return LostDrawAction(initial: initial, confirmed: confirmed, initialRevision: 1, confirmedRevision: 2,
                              confirmedState: .awaitingDraw) { game in await game.offerDraw() }
    case "queueMove":
        let initial = try drawGame("draw-offered")
        let confirmed = try drawGame("draw-queued")
        return LostDrawAction(initial: initial, confirmed: confirmed, initialRevision: 2, confirmedRevision: 2,
                              confirmedState: .awaitingDraw) { game in
            game.tap(Square("g1")!)
            await game.move(to: Square("f3")!)
            await game.confirmQueueMove(Move(from: Square("g1")!, to: Square("f3")!))
        }
    case "acceptDraw":
        let initial = try drawGame("draw-recipient-read")
        var confirmed = try mutated(drawGame("draw-accepted")) { game in
            game["seat"] = "black"
        }
        confirmed["fen"] = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        return LostDrawAction(initial: initial, confirmed: confirmed, initialRevision: 2, confirmedRevision: 5,
                              confirmedState: .betweenGames) { game in await game.answerDraw(accept: true) }
    case "declineDraw":
        let initial = try drawGame("draw-recipient-read")
        let confirmed = try drawGame("draw-declined")
        return LostDrawAction(initial: initial, confirmed: confirmed, initialRevision: 2, confirmedRevision: 3,
                              confirmedState: .playing) { game in await game.answerDraw(accept: false) }
    default:
        let initial = try drawGame("draw-queued")
        var confirmed = try drawGame("draw-concession")
        confirmed["seat"] = "white"
        confirmed["match"] = ["id": "00000000-0000-4000-8000-000000000201", "target": 15,
                              "scoreHalfPoints": ["white": 0, "black": 0],
                              "ready": NSNull(), "result": ["winner": "black", "reason": "concession"]]
        return LostDrawAction(initial: initial, confirmed: confirmed, initialRevision: 2, confirmedRevision: 3,
                              confirmedState: .matchOver) { game in
            await game.leaveMatch(try! #require(game.reply?.game))
        }
    }
}

/// The offerer's view after the recipient declined with no queued move: same turn, offer spent this turn.
private func declinedOfferer() throws -> [String: Any] {
    var game = try mutated(drawGame("draw-offered")) { game in
        game["state"] = "playing"
        game["revision"] = 3
        game["pendingDraw"] = NSNull()
        game["queuedMove"] = NSNull()
        game["offerDrawAvailable"] = false
        game["legalMoves"] = []
    }
    game["legalMoves"] = []
    return game
}

private func openDraw(_ transport: DrawTransport, store: DrawPendingStore = DrawPendingStore()) async throws -> OnlineGame {
    let service = OnlineService(baseURL: try #require(URL(string: "https://example.test")), transport: transport)
    let game = OnlineGame(service: service, matchID: "00000000-0000-4000-8000-000000000201",
                          playerToken: "private-seat", pendingStore: store)
    await game.refresh()
    return game
}

private final class DrawFixtureBundle: NSObject {}

private func drawResponse(_ name: String) throws -> [String: Any] {
    let url = try #require(Bundle(for: DrawFixtureBundle.self).url(forResource: name, withExtension: "json"))
    let fixture = try #require(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    return try #require(fixture["response"] as? [String: Any])
}

private func drawGame(_ name: String) throws -> [String: Any] {
    try #require(try drawResponse(name)["game"] as? [String: Any])
}

private func mutated(_ game: [String: Any], _ change: (inout [String: Any]) -> Void) throws -> [String: Any] {
    var copy = game
    change(&copy)
    return copy
}

private func drawLookup(_ name: String) throws -> Data {
    try drawLookup(try drawGame(name))
}

private func drawLookup(_ game: [String: Any]) throws -> Data {
    try JSONSerialization.data(withJSONObject: ["game": game])
}

private func drawActionReply(_ game: [String: Any], acceptedRevision: Int? = nil) throws -> Data {
    let seat = try #require(game["seat"] as? String)
    let revision = try #require(game["revision"] as? Int)
    return try JSONSerialization.data(withJSONObject: [
        "seat": seat, "acceptedRevision": acceptedRevision ?? revision, "game": game,
    ])
}

private final class DrawTransport: OnlineTransport {
    var body: Data
    var requests: [URLRequest] = []
    var failActions = false
    var rejectActions = false
    var failNextFetch = false
    init(body: Data) { self.body = body }

    var postCount: Int { requests.count(where: { $0.httpMethod == "POST" }) }

    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        requests.append(request)
        if failNextFetch && request.httpMethod == "GET" {
            failNextFetch = false
            throw URLError(.notConnectedToInternet)
        }
        if failActions && request.httpMethod == "POST" { throw URLError(.timedOut) }
        let rejected = rejectActions && request.httpMethod == "POST"
        return (rejected ? Data(#"{"error":"staleRevision"}"#.utf8) : body,
                HTTPURLResponse(url: request.url!, statusCode: rejected ? 409 : 200, httpVersion: nil,
                                headerFields: nil)!)
    }
}

private final class DrawPendingStore: OnlinePendingStore {
    private(set) var pending: OnlineAction?
    private(set) var sent: [OnlineAction] = []
    private var cancellationID: String?
    func load() throws -> OnlineAction? { pending }
    func save(_ action: OnlineAction) throws { pending = action; sent.append(action) }
    func clear(_ action: OnlineAction) throws { if pending == action { pending = nil } }
    func cancellation() throws -> String? { cancellationID }
    func saveCancellation(_ id: String) throws { cancellationID = id }
    func clearCancellation() throws { cancellationID = nil }
}
