import Foundation
import Testing
@testable import Cute

/// An online draw offer while play goes on (online-game#C51 to C58, C72 and C73): who may do what, what each phone
/// shows, and what an answer, a move or a lost reply does, from the contract's own replies.
@MainActor @Suite struct OnlineDrawTests {
    // MARK: Offering (online-game#C51)

    @Test func offeringSendsAtOnceAndLeavesTheOffererOnMoveOnTheSameBoard() async throws {
        let (game, service, store) = try await openFixture("lookup-playing")
        #expect(game.canOfferDraw)
        service.actionGame = try fixtureGame("draw-offered")

        await game.offerDraw()

        let sent = try #require(store.sent.last)
        #expect(sent.kind == "offerDraw")
        #expect(sent.expectedRevision == 1)
        #expect(sent.offerId == nil)
        #expect(game.position == .opening, "The offer moves no piece")
        #expect(game.pendingDraw?.offerer == .white)
        #expect(game.canMove)
        #expect(!game.canOfferDraw, "One offer a turn")
    }

    @Test func aDrawCannotBeOfferedOffTurnOrDuringEitherKindOfDouble() async throws {
        for name in ["draw-offer-moved", "draw-declined-by-double", "draw-closed-by-automatic"] {
            let (game, _, store) = try await openFixture(name)
            #expect(!game.canOfferDraw, "\(name)")
            #expect(!game.actions.offerDraw, "\(name)")
            await game.offerDraw()
            #expect(store.sent.isEmpty, "\(name)")
        }
    }

    // MARK: Playing on (online-game#C72, C35, C36, C46)

    @Test func withTheirOfferOpenTheOffererMovesAndResignsButCannotDoubleOrOfferAgain() async throws {
        let (game, service, store) = try await openFixture("draw-offered")
        #expect(game.actions == OnlineGame.GameActions(offerDraw: false, resign: true))
        #expect(!game.canOfferDouble)
        #expect(game.cube?.state == .held)
        #expect(game.cube?.control == CubeDisplay.Control.none)
        #expect(!game.canAnswerDraw, "Only the opponent answers")
        #expect(game.canLeaveMatch)
        #expect(!game.isBoardLocked)
        #expect(game.clock(on: .white)?.look == .outlined)

        service.actionGame = try fixtureGame("draw-offer-moved")
        await game.tapSquare(Square("g1")!)
        #expect(game.destinations == [Square("f3")!, Square("h3")!])
        await game.tapSquare(Square("f3")!)

        #expect(store.sent.map(\.kind) == ["move"], "The move is sent at once")
        #expect(game.position?.sideToMove == .black)
        #expect(game.pendingDraw?.offerer == .white, "The offer stays open on the new board")
        #expect(game.clock(on: .black)?.look == .outlined)
    }

    @Test func beforeTheOffererMovesTheRecipientCanOnlyAnswer() async throws {
        let (game, _, _) = try await openFixture("draw-recipient-read")
        #expect(game.canAnswerDraw)
        #expect(!game.canMove)
        #expect(game.actions == OnlineGame.GameActions(offerDraw: false, resign: true))
        #expect(!game.canOfferDouble)
        #expect(game.clock(on: .white)?.look == .outlined)
    }

    @Test func onTheirTurnTheRecipientCanAnswerMoveDoubleOrResignButNotOffer() async throws {
        let (game, _, _) = try await openFixture("draw-recipient-read-after-move")
        #expect(game.canAnswerDraw)
        #expect(game.canMove)
        #expect(game.canOfferDouble)
        #expect(game.cube?.state == .live)
        #expect(game.actions == OnlineGame.GameActions(offerDraw: false, resign: true))
        #expect(game.canLeaveMatch)
        #expect(!game.isBoardLocked)
        #expect(game.clock(on: .black)?.look == .outlined)
    }

    @Test func theOffererCanDoubleAgainOnceTheOfferIsDeclined() async throws {
        let (game, _, _) = try await openFixture("draw-declined-by-move-offerer-read")
        #expect(game.canOfferDouble)
        #expect(game.canOfferDraw, "On a later turn, they may also offer again")
    }

    // MARK: What each phone shows (online-game#C36, C39, C52, C55)

    @Test(arguments: [
        ("draw-offered", false, "Your move", "You offered a draw", "It stands until Black answers or moves."),
        ("draw-offer-moved", false, "Black to move", "You offered a draw", "If Black moves instead, that declines it."),
        ("draw-offered", true, "Your move", "Check · You offered a draw", "It stands until Black answers or moves."),
        ("draw-offer-moved", true, "Black to move", "Check · You offered a draw",
         "If Black moves instead, that declines it."),
        ("draw-declined-offerer-read", false, "Black to move", "Draw declined.", "You can offer again on your next turn."),
        ("draw-declined-by-move-offerer-read", false, "Your move", "Draw declined.", nil),
        ("draw-declined-by-move-offerer-read", true, "Your move", "Check · Draw declined.", nil),
    ])
    func theOfferersHeadlineIsTheTurnWithTheirOfferOrItsDeclineUnderIt(
        name: String, inCheck: Bool, headline: String, caption: String, line: String?
    ) async throws {
        let (game, _, _) = try await openFixture(name, ["inCheck": inCheck])
        #expect(game.bandAbove.headline == headline)
        #expect(game.bandAbove.caption == caption)
        #expect(game.bandAbove.reason == line)
        #expect(game.answerRow == .none, "Only the opponent answers, and the offer can't be withdrawn")
        #expect(game.offerDrawLabel == (name.hasPrefix("draw-offer") ? "Draw offered" : "Offer draw"))
    }

    @Test func aDeclineBeforeTheOffererMovesSaysWhenTheyCanOfferAgain() async throws {
        let game = try await board(Self.declinedBeforeMoving())
        #expect(game.bandAbove.headline == "Your move")
        #expect(game.bandAbove.caption == "Draw declined.")
        #expect(game.bandAbove.reason == "You can offer again on your next turn.")
        #expect(game.bandAbove.spoken == "Your move. Draw declined. You can offer again on your next turn.")
    }

    @Test(arguments: [
        ("draw-recipient-read", false, "White to move", "Answer now, or wait for your move.",
         "White offered a draw. White to move. Answer now, or wait for your move."),
        ("draw-recipient-read-after-move", false, "Your move", "Or play on: a move or a double declines it.",
         "White offered a draw. Your move. Or play on: a move or a double declines it."),
        ("draw-recipient-read", true, "White to move · Check", "Answer now, or wait for your move.",
         "White offered a draw. White to move. Check. Answer now, or wait for your move."),
        ("draw-recipient-read-after-move", true, "Your move · Check", "Or play on: a move or a double declines it.",
         "White offered a draw. Your move. Check. Or play on: a move or a double declines it."),
    ])
    func theRecipientsHeadlineIsTheOfferWithTheTurnUnderItAndBothAnswersInTheAnswerRow(
        name: String, inCheck: Bool, caption: String, line: String, spoken: String
    ) async throws {
        let (game, _, _) = try await openFixture(name, ["inCheck": inCheck])
        #expect(game.bandAbove.headline == "White offered a draw.")
        #expect(game.bandAbove.caption == caption)
        #expect(game.bandAbove.reason == line)
        #expect(game.bandAbove.spoken == spoken)
        #expect(game.offerDrawLabel == "Offer draw")
        #expect(game.answerRow == .drawAnswers(
            accept: AnswerContent(label: "Accept draw", consequence: "Draw: ½ point each",
                                  spokenConsequence: "Draw: half a point each"),
            decline: AnswerContent(label: "Decline draw", consequence: "Play on")))
    }

    @Test func acceptDrawNamesHalfTheCurrentStake() async throws {
        let (game, _, _) = try await openFixture("draw-recipient-read", ["stake": 4])
        guard case let .drawAnswers(accept, _) = game.answerRow else {
            Issue.record("Expected Accept draw and Decline draw, not \(game.answerRow)")
            return
        }
        #expect(accept.consequence == "Draw: 2 points each")
    }

    @Test func whileTheRecipientChoosesAPromotionCancelTakesTheAnswerRowAndTheAnswersReturn() async throws {
        let (game, _, _) = try await openFixture("draw-recipient-read-after-move", Self.blackPromotes)
        await game.tapSquare(Square("b2")!)
        await game.tapSquare(Square("a1")!)
        #expect(game.promotionTarget == Square("a1"))
        #expect(game.answerRow == .cancelPromotion(Square("b2")!))
        #expect(game.bandAbove.headline == "Promote pawn")
        #expect(game.bandAbove.caption == nil)
        #expect(game.bandAbove.reason == "Choosing a piece declines the draw.")
        #expect(game.cube?.state == .held, "Not once a piece is moved")
        #expect(!game.canResign)
        game.cancelPromotion()
        #expect(game.cube?.state == .live)
        #expect(game.bandAbove.headline == "White offered a draw.")
        #expect(game.canAnswerDraw)
        guard case .drawAnswers = game.answerRow else {
            Issue.record("Expected the answers to return, not \(game.answerRow)")
            return
        }
    }

    @Test func aDoubleAndThenATakeShowTheirOwnMessageBeforeDrawDeclinedComesBack() async throws {
        let (game, service, _) = try await openFixture("draw-declined-by-double-offerer-read")
        #expect(game.bandAbove.headline == "Black doubles to 2.")
        #expect(game.bandAbove.caption == nil)

        let taken: [String: Any] = ["state": "playing", "pendingDouble": NSNull(), "stake": 2, "nextDoubler": "white"]
        service.actionGame = try fixtureGame("draw-declined-by-double-offerer-read",
                                             taken.merging(["revision": 5]) { $1 })
        await game.answerDouble(take: true)
        #expect(game.bandAbove.headline == "Black to move")
        #expect(game.bandAbove.caption == "You took 2")

        service.game = try fixtureGame("draw-declined-by-move-offerer-read",
                                       ["revision": 6, "stake": 2, "nextDoubler": "white"])
        await game.refresh(polling: true)
        #expect(game.bandAbove.headline == "Your move")
        #expect(game.bandAbove.caption == "Draw declined.")

        service.actionGame = try fixtureGame("move-accepted", ["revision": 7])
        await game.tapSquare(Square("e2")!)
        await game.tapSquare(Square("e4")!)
        #expect(game.bandAbove.caption == nil, "Until they next move")
    }

    @Test func theOpponentsOwnOfferEndsDrawDeclined() async throws {
        let (game, service, _) = try await openFixture("draw-declined-offerer-read")
        #expect(game.bandAbove.caption == "Draw declined.")
        service.game = try fixtureGame("draw-offered-by-black", ["seat": "white", "legalMoves": [[String: String]]()])
        await game.refresh(polling: true)
        #expect(game.bandAbove.headline == "Black offered a draw.")
        #expect(game.bandAbove.caption == "Black to move")
        service.actionGame = try fixtureGame("draw-declined-before-move")
        await game.answerDraw(accept: false)
        #expect(game.bandAbove.headline == "Black to move")
        #expect(game.bandAbove.caption == nil)
    }

    @Test(arguments: [
        ("white", "Your move", "Black took 2", "Your move", "Draw declined."),
        ("black", "White to move", "You took 2", "White offered a draw.", nil),
    ])
    func aDrawOfferEndsATakesMessageForGood(
        seat: String, turn: String, took: String, offered: String, afterDecline: String?
    ) async throws {
        let (game, service, _) = try await openFixture("draw-offered", Self.whiteDoubles.merging(["seat": seat]) { $1 })
        for (after, headline, caption) in [
            (["revision": 2, "pendingDraw": NSNull()] as [String: Any], turn, took),
            (["revision": 3], offered, seat == "white" ? "You offered a draw" : "White to move"),
            (["revision": 4, "pendingDraw": NSNull(), "drawDeclined": seat == "white"], turn, afterDecline),
        ] as [([String: Any], String, String?)] {
            service.game = try fixtureGame("draw-offered", Self.blackTook.merging(["seat": seat]) { $1 }.merging(after) { $1 })
            await game.refresh(polling: true)
            #expect(game.bandAbove.headline == headline)
            #expect(game.bandAbove.caption == caption)
        }
    }

    @Test func aTakeDoesntCarryIntoTheNextGame() async throws {
        let (game, service, _) = try await openFixture("draw-offered", Self.whiteDoubles)
        for (name, after, caption) in [
            ("draw-offered", Self.blackTook.merging(["revision": 2, "pendingDraw": NSNull()]) { $1 }, "Black took 2"),
            ("draw-closed-by-resignation", ["seat": "white", "revision": 3, "fen": Self.opening], nil),
            ("next-game-started", ["seat": "white", "fen": Self.opening], nil),
        ] as [(String, [String: Any], String?)] {
            service.game = try fixtureGame(name, after)
            await game.refresh(polling: true)
            #expect(game.bandAbove.caption == caption, "\(name)")
        }
        #expect(game.bandAbove.headline == "Your move")
    }

    @Test(arguments: [
        ("white", ["You offered a draw", "Draw declined.", "Both continued"]),
        ("black", ["White to move", "Both continued", "Both continued"]),
    ])
    func bothContinuedGivesWayToADrawMessageAndReturnsAfterIt(seat: String, captions: [String]) async throws {
        let continued = Self.bothContinued.merging(["seat": seat]) { $1 }
        let (game, service, _) = try await openFixture("lookup-playing", continued)
        #expect(game.bandAbove.caption == "Both continued")
        // White offers, Black declines, and White moves.
        for (after, caption) in zip([
            try fixtureGame("draw-offered", continued),
            try fixtureGame("draw-declined", continued.merging(["revision": 3, "drawDeclined": seat == "white"]) { $1 }),
            try fixtureGame("move-accepted", continued.merging(["revision": 4]) { $1 }),
        ], captions) {
            service.game = after
            await game.refresh(polling: true)
            #expect(game.bandAbove.caption == caption)
            #expect(game.bandAbove.spoken.contains("Both continued") == (caption == "Both continued"))
        }
    }

    @Test(arguments: [
        ("draw-recipient-read-after-move", "White offered a draw.", "Action not applied. · Your move · Check",
         "Or play on: a move or a double declines it.",
         "White offered a draw. Action not applied. Your move. Check. Or play on: a move or a double declines it."),
        ("draw-offered", "Action not applied.", "Check · You offered a draw", "It stands until Black answers or moves.",
         "Action not applied. Check. You offered a draw. It stands until Black answers or moves."),
        ("draw-declined-offerer-read", "Action not applied.", "Check · Draw declined.", "You can offer again on your next turn.",
         "Action not applied. Check. Draw declined. You can offer again on your next turn."),
        ("draw-declined-by-move-offerer-read", "Action not applied.", "Check · Draw declined.", nil,
         "Action not applied. Check. Draw declined."),
    ])
    func aRejectedActionKeepsTheDrawMessage(
        name: String, headline: String, caption: String, line: String?, spoken: String
    ) async throws {
        let (game, service, _) = try await openFixture(name, ["inCheck": true])
        let answers = game.answerRow
        service.rejecting = true
        await game.resign(try #require(game.reply?.game))
        #expect(game.actionRejected)
        #expect(game.bandAbove.headline == headline)
        #expect(game.bandAbove.caption == caption)
        #expect(game.bandAbove.reason == line)
        #expect(game.bandAbove.spoken == spoken)
        #expect(game.answerRow == answers)
    }

    // MARK: Other ways an offer closes (online-game#C54, C73)

    @Test func aMoveThatTriggersAnAutomaticDoubleShowsOnlyTheDecision() async throws {
        let (game, service, _) = try await openFixture("draw-offered")
        service.actionGame = try fixtureGame("draw-closed-by-automatic")
        await game.tapSquare(Square("g1")!)
        await game.tapSquare(Square("f3")!)
        #expect(game.bandAbove.headline == "Automatic double")
        #expect(game.bandAbove.caption == nil)
        guard case .automaticAnswers = game.answerRow else {
            Issue.record("Expected Continue and Stop, not \(game.answerRow)")
            return
        }
    }

    @Test(arguments: [
        ("draw-accepted", "Draw: ½ point each", "Draw agreed."),
        ("draw-closed-by-checkmate", "You win 1 point", "Checkmate."),
        ("draw-closed-by-resignation", "White wins 1 point", "You resigned."),
    ])
    func aFinishedGameShowsItsOwnResultWithoutADrawMessage(name: String, headline: String, reason: String) async throws {
        let (game, _, _) = try await openFixture(name)
        #expect(game.bandAbove.eyebrow == "Game over")
        #expect(game.bandAbove.headline == headline)
        #expect(game.bandAbove.caption == nil)
        #expect(game.bandAbove.reason == reason)
        #expect(game.answerRow == .betweenGames(nextGame: true))
    }

    // MARK: Answering (online-game#C54, C55, C57)

    @Test(arguments: [(true, "acceptDraw", "draw-accepted"), (false, "declineDraw", "draw-declined")])
    func anAnswerNamesItsOfferAndCountsThoughTheBoardRefreshedWithTheOfferersMove(
        accept: Bool, kind: String, outcome: String
    ) async throws {
        let (game, service, store) = try await openFixture("draw-recipient-read")
        service.holdingLookups = true
        let poll = Task { await game.refresh(polling: true) }
        await service.lookupArrived()
        let answer = Task { await game.answerDraw(accept: accept) }
        await Task.yield()
        service.game = try fixtureGame("draw-recipient-read-after-move")
        service.actionGame = try fixtureGame(outcome)
        service.releaseLookup()
        await poll.value
        await answer.value

        let sent = try #require(store.sent.last)
        #expect(sent.kind == kind)
        #expect(sent.offerId == "00000000-0000-4000-8000-000000000501")
        #expect(!game.actionRejected)
        #expect(game.pendingDraw == nil)
        #expect(game.position == Position(fen: "rnbqkbnr/pppppppp/8/8/8/5N2/PPPPPPPP/RNBQKB1R b KQkq - 1 1"),
                "On the board with White's move")
    }

    @Test func acceptingAwardsHalfTheStakeToEachPlayer() async throws {
        let (game, service, _) = try await openFixture("draw-recipient-read-after-move")
        service.actionGame = try fixtureGame("draw-accepted")
        await game.answerDraw(accept: true)
        #expect(game.reply?.game.result == .draw(.agreement))
        #expect(game.stripScore(.white) == "½")
        #expect(game.stripScore(.black) == "½")
        #expect(!game.canAnswerDraw)
    }

    @Test func anAnswerToAnOfferTheRefreshShowsClosedIsNotSentAndSaysSo() async throws {
        let (game, service, store) = try await openFixture("draw-recipient-read")
        service.holdingLookups = true
        let poll = Task { await game.refresh(polling: true) }
        await service.lookupArrived()
        let answer = Task { await game.answerDraw(accept: true) }
        await Task.yield()
        service.game = try fixtureGame("draw-closed-by-automatic", ["seat": "black"])
        service.releaseLookup()
        await poll.value
        await answer.value
        #expect(store.sent.isEmpty)
        #expect(game.actionRejected)
        #expect(game.reply?.game.state == .awaitingAutomatic)
    }

    @Test func anAnswerTheServiceFindsTooLateChangesNothingAndIsNotSentAgain() async throws {
        let (game, service, store) = try await openFixture("draw-recipient-read")
        service.rejecting = true
        service.game = try fixtureGame("draw-closed-by-automatic", ["seat": "black"])
        await game.answerDraw(accept: true)
        #expect(game.reply?.game.state == .awaitingAutomatic)
        #expect(game.bandAbove.eyebrow == "Action not applied.")
        #expect(store.pending == nil)
        await game.refresh()
        #expect(store.sent.count == 1)
    }

    // MARK: A decline while the offerer plays on (online-game#C55, C57)

    @Test func aDeclineKeepsThePieceTheOffererHasSelected() async throws {
        let (game, service, store) = try await openFixture("draw-offered")
        await game.tapSquare(Square("g1")!)
        service.game = try Self.declinedBeforeMoving()
        await game.refresh(polling: true)
        #expect(game.bandAbove.caption == "Draw declined.")
        #expect(game.selection == Square("g1"))
        #expect(game.destinations == [Square("f3")!, Square("h3")!])
        #expect(game.canOfferDouble)
        #expect(!game.canOfferDraw, "Only on a later turn of theirs")

        await game.tapSquare(Square("f3")!)
        #expect(store.sent.last?.to == "f3")
    }

    @Test func aDeclineKeepsThePromotionTheOffererIsChoosing() async throws {
        let (game, service, store) = try await openFixture("draw-offered", Self.whitePromotes)
        await game.tapSquare(Square("a7")!)
        await game.tapSquare(Square("a8")!)
        service.game = try Self.declinedBeforeMoving(Self.whitePromotes)
        await game.refresh(polling: true)
        #expect(game.promotionTarget == Square("a8"))
        #expect(game.answerRow == .cancelPromotion(Square("a7")!))
        #expect(game.bandAbove.reason == nil, "Their own offer isn't theirs to decline")
        await game.choosePromotion(.knight)
        #expect(store.sent.last?.promotion == "knight")
    }

    @Test func aPieceChosenAsTheDeclineArrivesIsStillPlayed() async throws {
        let (game, service, store) = try await openFixture("draw-offered", Self.whitePromotes)
        await game.tapSquare(Square("a7")!)
        await game.tapSquare(Square("a8")!)
        service.holdingLookups = true
        let poll = Task { await game.refresh(polling: true) }
        await service.lookupArrived()
        let choice = Task { await game.choosePromotion(.queen) }
        await Task.yield()
        service.game = try Self.declinedBeforeMoving(Self.whitePromotes)
        service.releaseLookup()
        await poll.value
        await choice.value
        #expect(store.sent.last?.promotion == "queen")
        #expect(!game.actionRejected)
    }

    @Test func anAcceptedOfferEndsWhatTheOffererWasChoosing() async throws {
        let (game, service, _) = try await openFixture("draw-offered")
        await game.tapSquare(Square("g1")!)
        service.game = try fixtureGame("draw-accepted", ["seat": "white"])
        await game.refresh(polling: true)
        #expect(game.selection == nil)
        #expect(game.bandAbove.reason == "Draw agreed.")
    }

    // MARK: Leaving and lost replies (online-game#C56, C57)

    @Test func leavingTheMatchWithAnOfferOpenConcedesWithoutAnAward() async throws {
        let (game, service, store) = try await openFixture("draw-recipient-read")
        service.actionGame = try fixtureGame("draw-concession")
        await game.leaveMatch(try #require(game.reply?.game))
        #expect(store.sent.last?.kind == "leaveMatch")
        #expect(game.bandAbove.headline == "You conceded the match")
        #expect(game.reply?.game.result == nil)
        #expect(game.position == .opening)
    }

    @Test(arguments: ["draw-offered", "draw-offer-moved", "draw-recipient-read", "draw-recipient-read-after-move"])
    func disconnectionAndReopeningLeaveTheOfferAsLastConfirmed(name: String) async throws {
        let (game, service, store) = try await openFixture(name)
        let band = game.bandAbove
        service.failing = true
        await game.refresh(polling: true)
        #expect(game.connection == .disconnected)
        #expect(game.answerRow == .retry)
        #expect(!game.canAnswerDraw)
        service.failing = false
        #expect(try await reopen(service, store).bandAbove == band)
    }

    @Test(arguments: [
        ("offerDraw", "lookup-playing", "draw-offered"), ("move", "draw-offered", "draw-offer-moved"),
        ("acceptDraw", "draw-recipient-read", "draw-accepted"), ("declineDraw", "draw-recipient-read", "draw-declined"),
        ("leaveMatch", "draw-recipient-read", "draw-concession"),
    ])
    func aLostReplyIsShownAsUnconfirmedAndTheSameRequestIsRetriedOnReopening(
        kind: String, before: String, after: String
    ) async throws {
        let (game, service, store) = try await openFixture(before)
        let confirmed = game.reply?.game
        service.failing = true
        switch kind {
        case "offerDraw": await game.offerDraw()
        case "move":
            await game.tapSquare(Square("g1")!)
            await game.tapSquare(Square("f3")!)
        case "leaveMatch": await game.leaveMatch(try #require(confirmed))
        default: await game.answerDraw(accept: kind == "acceptDraw")
        }
        #expect(game.connection == .disconnected)
        #expect(game.reply?.game == confirmed, "Nothing is shown as done")
        let saved = try #require(store.pending)
        #expect(saved.kind == kind)

        service.failing = false
        service.actionGame = try fixtureGame(after)
        let reopened = try await reopen(service, store)
        #expect(service.actionBodies.count == 2)
        #expect(service.actionBodies.first == service.actionBodies.last, "The exact saved request")
        #expect(store.pending == nil)
        #expect(reopened.reply?.game.revision == service.game["revision"] as? Int)
    }

    // MARK: Announcements (online-game#C58)

    @Test func aNewOfferIsAnnouncedOnceWithItsChoicesThenOnlyTheTurnAndCheckAre() async throws {
        let (game, service, _) = try await openFixture("draw-recipient-read", Self.bothContinued)
        #expect(game.prompt == nil, "A prompt would move focus from the board")
        let offer = try #require(game.offerAnnouncement(alreadyAnnounced: nil))
        #expect(offer.text == "White offered a draw. White to move. Accept draw: half a point each. "
            + "Decline draw: play on. A move or a double also declines it.")

        service.game = try fixtureGame("draw-recipient-read-after-move", Self.bothContinued.merging(["inCheck": true]) { $1 })
        await game.refresh(polling: true)
        #expect(game.offerAnnouncement(alreadyAnnounced: offer.offerId)?.text == "Your move. Check.")
        #expect(game.offerAnnouncement(alreadyAnnounced: "an-earlier-offer")?.text
            == "White offered a draw. Your move. Check. Accept draw: half a point each. Decline draw: play on. "
            + "A move or a double also declines it.")
    }

    @Test func theOfferersOwnOfferIsNotAnnouncedAgainWhenTheTurnChanges() async throws {
        let (game, service, _) = try await openFixture("draw-offered", Self.bothContinued)
        let offer = try #require(game.offerAnnouncement(alreadyAnnounced: nil))
        #expect(offer.text == "Your move. You offered a draw. It stands until Black answers or moves.")
        service.actionGame = try fixtureGame("draw-offer-moved", Self.bothContinued.merging(["inCheck": true]) { $1 })
        await game.tapSquare(Square("g1")!)
        await game.tapSquare(Square("f3")!)
        #expect(game.offerAnnouncement(alreadyAnnounced: offer.offerId)?.text == "Black to move. Check.")
    }

    @Test(arguments: [
        ("draw-recipient-read", "White to move.",
         "White offered a draw. White to move. Accept draw: half a point each. Decline draw: play on. "
            + "A move or a double also declines it."),
        ("draw-offered", "Your move.", "Your move. You offered a draw. It stands until Black answers or moves."),
    ])
    func aRejectedActionIsSaidBeforeTheOfferOrTheTurn(name: String, turn: String, offer: String) async throws {
        let (game, service, _) = try await openFixture(name)
        let offerId = try #require(game.pendingDraw?.offerId)
        service.rejecting = true
        await game.resign(try #require(game.reply?.game))
        #expect(game.offerAnnouncement(alreadyAnnounced: nil)?.text == "Action not applied. \(offer)")
        #expect(game.offerAnnouncement(alreadyAnnounced: offerId)?.text == "Action not applied. \(turn)")
    }

    @Test func theOfferSaysNothingWhileTheBandShowsSomethingElse() async throws {
        let (game, service, _) = try await openFixture("draw-recipient-read-after-move", Self.blackPromotes)
        await game.tapSquare(Square("b2")!)
        await game.tapSquare(Square("a1")!)
        #expect(game.offerAnnouncement(alreadyAnnounced: nil) == nil, "Promote pawn")
        service.failing = true
        await game.refresh(polling: true)
        #expect(game.offerAnnouncement(alreadyAnnounced: nil) == nil, "Disconnected")
        let (declined, _, _) = try await openFixture("draw-declined-offerer-read")
        #expect(declined.offerAnnouncement(alreadyAnnounced: nil) == nil, "The band's own words are announced")
    }

    // MARK: Helpers

    /// White's view of the opening once Black has declined its offer before White moved.
    private static func declinedBeforeMoving(_ overrides: [String: Any] = [:]) throws -> [String: Any] {
        try fixtureGame("draw-offered", overrides.merging(["revision": 3, "pendingDraw": NSNull(), "drawDeclined": true]) { $1 })
    }

    private static let opening = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

    /// White's double waiting for Black, and the same game once Black has taken: `fixtureGame("draw-offered", …)`.
    private static let whiteDoubles: [String: Any] = [
        "revision": 1, "state": "awaitingDouble", "pendingDraw": NSNull(),
        "pendingDouble": ["offerer": "white", "responder": "black"],
    ]
    private static let blackTook: [String: Any] = ["stake": 2, "nextDoubler": "black"]

    /// The latest automatic double, which both Players continued.
    private static let bothContinued: [String: Any] = ["automaticOutcome": [
        "decisionId": "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90", "currentStake": 1, "proposedStake": 2,
        "choices": ["white": "continue", "black": "continue"], "outcome": "bothContinued"]]

    /// White, on move, with a pawn that promotes on a8.
    private static let whitePromotes: [String: Any] = [
        "fen": "4k3/P7/8/8/8/8/8/4K3 w - - 0 1",
        "legalMoves": ["queen", "rook", "bishop", "knight"].map { ["from": "a7", "to": "a8", "promotion": $0] },
    ]

    /// Black, on move, with a pawn that can take on a1 and promote there.
    private static let blackPromotes: [String: Any] = [
        "fen": "4k3/8/8/8/8/8/1p6/N3K3 b - - 0 1",
        "legalMoves": ["queen", "rook", "bishop", "knight"].map { ["from": "b2", "to": "a1", "promotion": $0] },
    ]

    /// A board showing this game, current with the service.
    private func board(_ game: [String: Any]) async throws -> OnlineGame {
        try await reopen(ScreenTransport(game: game), DrawPendingStore())
    }
}

/// A board showing a contract fixture's game, current with the service, with the actions it saves recorded.
@MainActor func openFixture(_ name: String, _ overrides: [String: Any] = [:],
                            clock: some Clock<Duration> = ContinuousClock()) async throws
    -> (game: OnlineGame, service: ScreenTransport, store: DrawPendingStore) {
    let service = ScreenTransport(game: try fixtureGame(name, overrides))
    let store = DrawPendingStore()
    return (try await reopen(service, store, clock: clock), service, store)
}

/// The match's board as a fresh launch opens it, from what the service and this phone's store hold.
@MainActor func reopen(_ service: ScreenTransport, _ store: DrawPendingStore, initialReply: OnlineGameReply? = nil,
                       clock: some Clock<Duration> = ContinuousClock(),
                       giveHaptic: @escaping @MainActor () -> Void = {}) async throws -> OnlineGame {
    let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: service),
                          matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat",
                          pendingStore: store, initialReply: initialReply, giveHaptic: giveHaptic, clock: clock)
    await game.refresh()
    return game
}

private final class DrawFixtureBundle: NSObject {}

/// The game in a contract fixture's reply, with fields replaced.
func fixtureGame(_ name: String, _ overrides: [String: Any] = [:]) throws -> [String: Any] {
    let url = try #require(Bundle(for: DrawFixtureBundle.self).url(forResource: name, withExtension: "json"))
    let fixture = try #require(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    let response = try #require(fixture["response"] as? [String: Any])
    return try #require(response["game"] as? [String: Any]).merging(overrides) { $1 }
}

final class DrawPendingStore: OnlinePendingStore {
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
