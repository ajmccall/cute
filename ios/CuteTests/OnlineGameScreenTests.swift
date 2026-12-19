import Foundation
import Testing
@testable import Cute

/// What the online board shows, derived from this phone's confirmed game: the band above, the strips' names and tags,
/// the cube's place and state, and the two rows below the board (docs/schema/online-game.md, C9, C10, C35, C36, C39).
@MainActor @Suite struct OnlineGameScreenTests {
    // MARK: Headline and tags (online-game#C39)

    @Test func yourTurnReadsYourMoveWithTheTagOnYourStrip() async throws {
        let game = try await board()
        #expect(game.bandAbove.headline == "Your move")
        #expect(game.bandAbove.caption == nil)
        #expect(game.tag(on: .white) == "Your move")
        #expect(game.tag(on: .black) == nil)
    }

    @Test func theOpponentsTurnNamesTheirColourWithToMoveOnTheirStrip() async throws {
        let game = try await board(["fen": "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1",
                                    "legalMoves": [[String: String]]()])
        #expect(game.bandAbove.headline == "Black to move")
        #expect(game.tag(on: .black) == "To move")
        #expect(game.tag(on: .white) == nil)
    }

    @Test func checkIsTheCaptionUnderTheHeadlineAndReadWithIt() async throws {
        let game = try await board(seat: "black", ["fen": "4k3/8/8/8/8/8/4r3/4K3 w - - 0 1", "inCheck": true,
                                                   "legalMoves": [[String: String]]()])
        #expect(game.bandAbove.headline == "White to move")
        #expect(game.bandAbove.caption == "Check")
        #expect(game.bandAbove.spoken == "White to move. Check.")
        #expect(game.checkedKing == Square("e1"))
    }

    // MARK: Strips (online-game#C32)

    @Test func yourStripIsYouAndTheOpponentsCarriesTheirCapturedName() async throws {
        let game = try await board(seat: "black")
        #expect(game.stripName(.black) == StripName(text: "You", spoken: "You, Black"))
        #expect(game.stripName(.white) == StripName(text: "Ada is White", spoken: "Ada is White"))
    }

    // MARK: The cube's place on each phone (online-game#C35)

    @Test(arguments: ["white", "black"])
    func atTheStartEachPhoneShowsTheFreeCubeOnItsOwnStrip(seat: String) async throws {
        let game = try await board(seat: seat)
        let own: PieceColor = seat == "white" ? .white : .black
        let cube = try #require(game.cube)
        #expect(cube.place == .strip(own))
        #expect(cube.stake == 1)
        #expect(cube.label == "Doubling cube at 1, free.")
        // Live only for the seat whose turn it is: White moves first.
        #expect(cube.control == (own == .white ? .double : .none))
        #expect(cube.state == (own == .white ? .live : .held))
    }

    @Test func afterYourTakeTheCubeIsOnYourSideAndLiveOnYourTurn() async throws {
        let game = try await board(["stake": 2, "nextDoubler": "white"])
        let cube = try #require(game.cube)
        #expect(cube.place == .strip(.white))
        #expect(cube.label == "Doubling cube at 2, on your side.")
        #expect(cube.control == .double)
    }

    @Test func afterTheOpponentsTakeTheCubeIsOnTheirStripAndHeld() async throws {
        let game = try await board(["stake": 4, "nextDoubler": "black"])
        let cube = try #require(game.cube)
        #expect(cube.place == .strip(.black))
        #expect(cube.label == "Doubling cube at 4, on Black's side.")
        #expect(cube.state == .held)
        #expect(cube.control == .none)
    }

    @Test func atTheTopStakeTheCubeIsNeverLive() async throws {
        let game = try await board(["stake": 64])
        #expect(game.cube?.control == CubeDisplay.Control.none)
        #expect(game.cube?.state == .held)
    }

    @Test(arguments: [("white", true), ("black", false)])
    func whileAnOfferWaitsBothPhonesShowTheCubeInTheCentreAtTheNextStake(seat: String, offerer: Bool) async throws {
        let game = try await board(seat: seat, ["stake": 4, "state": "awaitingDouble",
                                                "pendingDouble": ["offerer": "white", "responder": "black"],
                                                "legalMoves": [[String: String]]()])
        let cube = try #require(game.cube)
        #expect(cube.place == .centre)
        #expect(cube.stake == 8)
        #expect(cube.state == .offered)
        #expect(cube.label == "Doubling cube at 8, in the middle of the board, offered.")
        // Live only for the responder, who answers with it.
        #expect(cube.control == (offerer ? .none : .answer(responder: .black, offerer: .white)))
    }

    @Test func theCubeIsNeverLiveWhileDisconnected() async throws {
        let (game, transport) = try await boardAndService()
        transport.failing = true
        await game.refresh()
        #expect(game.connection == .disconnected)
        #expect(game.cube?.place == .strip(.white))
        #expect(game.cube?.control == CubeDisplay.Control.none)
    }

    @Test func theFinishedBoardShowsTheFinalStakeOnTheWinnersStrip() async throws {
        let game = try await board(seat: "black", try betweenGames([
            "stake": 4, "legalMoves": [[String: String]](),
            "result": ["winner": "black", "reason": "doubleDeclined", "awardHalfPoints": ["white": 0, "black": 8]],
        ], award: ["white": 0, "black": 8]))
        let cube = try #require(game.cube)
        #expect(cube.place == .strip(.black))
        #expect(cube.stake == 4)
        #expect(cube.label == "Final stake 4, to you.")
        #expect(cube.control == .none)
    }

    // MARK: A double (online-game#C9, C10)

    private static let offered: [String: Any] = ["stake": 4, "state": "awaitingDouble",
                                                 "pendingDouble": ["offerer": "white", "responder": "black"],
                                                 "legalMoves": [[String: String]]()]

    @Test func theResponderIsAskedWithTakeAndDeclineAndTheirConsequencesInTheAnswerRow() async throws {
        let game = try await board(seat: "black", Self.offered)
        #expect(game.bandAbove.headline == "White doubles to 8.")
        #expect(game.bandAbove.eyebrow == nil)
        #expect(game.answerRow == .doubleAnswers(
            take: AnswerContent(label: "Take", consequence: "Play for 8 points"),
            decline: AnswerContent(label: "Decline", consequence: "Lose 4 points")))
        #expect(game.prompt == "White doubles to 8. Take: play for 8 points. Decline: lose 4 points.")
        #expect(!game.canResign)
        #expect(game.isBoardLocked)
    }

    @Test func theOffererWaitsForTheResponderWithNothingToAnswer() async throws {
        let game = try await board(seat: "white", Self.offered)
        #expect(game.bandAbove.headline == "Waiting for Black")
        #expect(game.bandAbove.caption == "You doubled to 8")
        #expect(game.bandAbove.spoken == "Waiting for Black. You doubled to 8.")
        #expect(game.answerRow == .none)
        #expect(game.prompt == nil)
        #expect(!game.canResign)
        #expect(game.isBoardLocked)
        #expect(game.tag(on: .white) == nil)
    }

    @Test func afterTakingTheTakersPhoneSaysYouTookUntilTheNextMove() async throws {
        let (game, service) = try await boardAndService(seat: "black", Self.offered, action: [
            "revision": 2, "state": "playing", "stake": 8, "nextDoubler": "black", "pendingDouble": NSNull(),
        ])
        await game.answerDouble(take: true)
        #expect(game.bandAbove.headline == "White to move")
        #expect(game.bandAbove.caption == "You took 8")
        #expect(game.cube?.place == .strip(.black))
        #expect(game.cube?.label == "Doubling cube at 8, on your side.")
        // White moves: the caption lasts only until then.
        var moved = service.game
        moved["revision"] = 3
        moved["fen"] = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1"
        service.game = moved
        await game.refresh(polling: true)
        #expect(game.bandAbove.headline == "Your move")
        #expect(game.bandAbove.caption == nil)
    }

    @Test func theOfferersPhoneSaysTheResponderTookOnItsNextRead() async throws {
        let (game, service) = try await boardAndService(seat: "white", Self.offered)
        var taken = service.game
        taken["revision"] = 2; taken["state"] = "playing"; taken["stake"] = 8
        taken["nextDoubler"] = "black"; taken["pendingDouble"] = NSNull()
        service.game = taken
        await game.refresh(polling: true)
        #expect(game.bandAbove.headline == "Your move")
        #expect(game.bandAbove.caption == "Black took 8")
        #expect(game.cube?.place == .strip(.black))
    }

    @Test func decliningFinishesTheGameWithTheOffererWinningTheOldStakeOnBothPhones() async throws {
        let declined = try betweenGames([
            "revision": 2, "pendingDouble": NSNull(),
            "result": ["winner": "white", "reason": "doubleDeclined", "awardHalfPoints": ["white": 8, "black": 0]],
        ], award: ["white": 8, "black": 0])
        let (responder, _) = try await boardAndService(seat: "black", Self.offered, action: declined)
        await responder.answerDouble(take: false)
        #expect(responder.bandAbove.eyebrow == "Game over")
        #expect(responder.bandAbove.headline == "White wins 4 points")
        #expect(responder.bandAbove.reason == "You declined the double.")
        #expect(responder.cube?.place == .strip(.white))
        #expect(responder.cube?.label == "Final stake 4, to White.")
        let offerer = try await board(seat: "white", Self.offered.merging(declined) { $1 })
        #expect(offerer.bandAbove.headline == "You win 4 points")
        #expect(offerer.bandAbove.reason == "Black declined your double.")
        #expect(offerer.cube?.place == .strip(.white))
    }

    // MARK: The band below (online-game#C36)

    @Test func whilePlayingTheAnswerRowIsEmptyAndResignIsLiveOnlyOnYourTurn() async throws {
        let yours = try await board(seat: "white")
        #expect(yours.answerRow == .none)
        #expect(yours.canResign)
        let theirs = try await board(seat: "black")
        #expect(theirs.answerRow == .none)
        #expect(!theirs.canResign)
    }

    @Test func promotionsCancelIsInTheAnswerRowAndResignPausesWhileItWaits() async throws {
        let game = try await board(["fen": "4k3/P7/8/8/8/8/8/4K3 w - - 0 1",
                                    "legalMoves": ["queen", "rook", "bishop", "knight"].map {
                                        ["from": "a7", "to": "a8", "promotion": $0] }])
        game.tap(Square("a7")!)
        await game.move(to: Square("a8")!)
        #expect(game.answerRow == .cancelPromotion(Square("a7")!))
        #expect(game.bandAbove.headline == "Promote pawn")
        #expect(!game.canResign)
        game.cancelPromotion()
        #expect(game.answerRow == .none)
        #expect(game.canResign)
    }

    @Test func betweenGamesTheAnswerRowOffersNextGameAndLeaveMatchUntilYouAreReady() async throws {
        let stalemate: [String: Any] = ["legalMoves": [[String: String]](),
                                        "result": ["winner": NSNull(), "reason": "stalemate",
                                                   "awardHalfPoints": ["white": 1, "black": 1]]]
        let ready = try betweenGames(stalemate, award: ["white": 1, "black": 1], ready: ["white": true, "black": false])
        let (game, _) = try await boardAndService(try betweenGames(stalemate, award: ["white": 1, "black": 1]),
                                                  action: ready.merging(["revision": 2]) { $1 })
        #expect(game.answerRow == .betweenGames(nextGame: true))
        #expect(game.bandAbove.headline == "Draw: ½ point each")
        #expect(game.bandAbove.reason == "Stalemate.")
        #expect(!game.canResign)
        #expect(game.canStartNextGame)
        #expect(game.canLeaveMatch)
        await game.startNextGame()
        #expect(game.answerRow == .betweenGames(nextGame: false), "Next game goes once you're ready; Leave match stays")
        #expect(game.bandAbove.eyebrow == "Game over")
        #expect(game.bandAbove.headline == "Waiting for your opponent")
        #expect(game.bandAbove.reason == "Stalemate.")
        #expect(game.canLeaveMatch)
    }

    @Test func theCompletedMatchOffersJoinAnotherMatchAndHomeInTheAnswerRow() async throws {
        let game = try await board(try matchOver(["legalMoves": [[String: String]](),
                                                  "result": ["winner": "white", "reason": "checkmate",
                                                             "awardHalfPoints": ["white": 2, "black": 0]]],
                                                 winner: "white"))
        #expect(game.answerRow == .nextSteps)
        #expect(game.bandAbove.eyebrow == "Game over")
        #expect(game.bandAbove.headline == "You won the match")
        #expect(game.bandAbove.reason == "Checkmate.")
        #expect(!game.canResign)
        #expect(!game.canLeaveMatch)
        #expect(game.canJoinAnotherMatch)
    }

    @Test func aConcededMatchSaysSoWithNoGameOverOrAward() async throws {
        let conceded = try matchOver([:], winner: "black", concession: true)
        let winner = try await board(seat: "black", conceded)
        #expect(winner.bandAbove.headline == "You won by concession")
        #expect(winner.bandAbove.eyebrow == nil)
        #expect(winner.bandAbove.reason == nil)
        #expect(winner.answerRow == .nextSteps)
        let loser = try await board(seat: "white", conceded)
        #expect(loser.bandAbove.headline == "You conceded the match")
    }

    @Test func disconnectedTheAnswerRowHoldsRetryAndResignPauses() async throws {
        let (game, service) = try await boardAndService()
        service.failing = true
        await game.refresh()
        #expect(game.answerRow == .retry)
        #expect(!game.canResign)
    }

    // MARK: An unconfirmed move (online-game#C38)

    @Test func anUnconfirmedMoveIsMarkedOnItsSquareAndNeverShownAsPlayed() async throws {
        let (game, service) = try await boardAndService(action: [
            "revision": 2, "fen": "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1",
            "legalMoves": [[String: String]](),
        ])
        service.holdingActions = true
        game.tap(Square("e2")!)
        let move = Task { await game.move(to: Square("e4")!) }
        await service.actionArrived()
        #expect(game.connection == .unconfirmed)
        #expect(game.unconfirmedMove == Square("e4")!)
        #expect(game.reply?.game.position?[Square("e2")!] == Piece(color: .white, kind: .pawn))
        #expect(game.reply?.game.position?[Square("e4")!] == nil)
        service.releaseAction()
        await move.value
        #expect(game.unconfirmedMove == nil)
        #expect(game.reply?.game.position?[Square("e4")!] == Piece(color: .white, kind: .pawn))
    }

    @Test func offlineTheMoveIsNoLongerMarked() async throws {
        let (game, service) = try await boardAndService()
        service.failing = true
        game.tap(Square("e2")!)
        await game.move(to: Square("e4")!)
        #expect(game.connection == .disconnected)
        #expect(game.unconfirmedMove == nil)
    }

    @Test func aDoubleWaitingForConfirmationMarksNoSquare() async throws {
        let (game, service) = try await boardAndService()
        service.holdingActions = true
        let offer = Task { await game.offerDouble() }
        await service.actionArrived()
        #expect(game.connection == .unconfirmed)
        #expect(game.unconfirmedMove == nil)
        service.releaseAction()
        await offer.value
    }

    // MARK: A rejected action (online-game#C38)

    @Test func aRejectedMoveSaysActionNotAppliedWithThePositionAsItWas() async throws {
        let (game, service) = try await boardAndService()
        service.rejecting = true
        game.tap(Square("e2")!)
        await game.move(to: Square("e4")!)
        #expect(game.bandAbove.headline == "Action not applied.")
        #expect(game.bandAbove.spoken == "Action not applied.")
        #expect(game.reply?.game.position?[Square("e2")!] == Piece(color: .white, kind: .pawn))
        #expect(game.connection == .current)
    }

    @Test func aRejectedMoveSaysActionNotAppliedWhateverStateTheRefreshLandsIn() async throws {
        let (game, service) = try await boardAndService()
        service.rejecting = true
        // Meanwhile the opponent resigned: the refresh lands on the finished game.
        service.game = try screenSnapshot(seat: "white", try betweenGames([
            "revision": 2, "legalMoves": [[String: String]](),
            "result": ["winner": "white", "reason": "resignation", "awardHalfPoints": ["white": 2, "black": 0]],
        ], award: ["white": 2, "black": 0]))
        game.tap(Square("e2")!)
        await game.move(to: Square("e4")!)
        #expect(game.reply?.game.revision == 2)
        #expect(game.bandAbove.headline == "Action not applied.")
        #expect(game.answerRow == .betweenGames(nextGame: true))
    }

    // MARK: Helpers

    /// A board on this phone's seat, current with the service, from the contract's playing snapshot and overrides.
    private func board(seat: String = "white", _ overrides: [String: Any] = [:],
                       action: [String: Any]? = nil) async throws -> OnlineGame {
        try await boardAndService(seat: seat, overrides, action: action).game
    }

    /// The board and the service behind it, to change what the service says next.
    private func boardAndService(seat: String = "white", _ overrides: [String: Any] = [:],
                                 action: [String: Any]? = nil) async throws -> (game: OnlineGame, service: ScreenTransport) {
        let transport = ScreenTransport(game: try screenSnapshot(seat: seat, overrides))
        if let action { transport.actionGame = try screenSnapshot(seat: seat, overrides.merging(action) { $1 }) }
        let match = try #require(transport.game["match"] as? [String: Any])
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport),
                              matchID: try #require(match["id"] as? String), playerToken: "private-seat",
                              pendingStore: ScreenPendingStore())
        await game.refresh()
        return (game, transport)
    }

    /// Overrides that end the game between games of the contract's match, with its award as the match score.
    private func betweenGames(_ overrides: [String: Any], award: [String: Int],
                              ready: [String: Bool] = ["white": false, "black": false]) throws -> [String: Any] {
        var match = try #require(try screenSnapshot(seat: "white", [:])["match"] as? [String: Any])
        match["scoreHalfPoints"] = award
        match["ready"] = ready
        match["result"] = NSNull()
        return overrides.merging(["state": "betweenGames", "match": match]) { $1 }
    }

    /// Overrides that end the contract's match: the winner reaching the target, or by concession.
    private func matchOver(_ overrides: [String: Any], winner: String, concession: Bool = false) throws -> [String: Any] {
        var match = try #require(try screenSnapshot(seat: "white", [:])["match"] as? [String: Any])
        match["scoreHalfPoints"] = ["white": winner == "white" ? 30 : 0, "black": winner == "black" ? 30 : 0]
        match["ready"] = NSNull()
        match["result"] = ["reason": concession ? "concession" : "targetReached", "winner": winner]
        if concession { match["scoreHalfPoints"] = ["white": 0, "black": 0] }
        return overrides.merging(["state": "matchOver", "match": match]) { $1 }
    }
}

/// The contract's playing snapshot for a seat, with fields replaced.
@MainActor func screenSnapshot(seat: String, _ overrides: [String: Any]) throws -> [String: Any] {
    let url = try #require(Bundle(for: ScreenFixtureBundle.self).url(forResource: "lookup-playing", withExtension: "json"))
    let fixture = try #require(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    let response = try #require(fixture["response"] as? [String: Any])
    var game = try #require(response["game"] as? [String: Any])
    game["seat"] = seat
    for (key, value) in overrides { game[key] = value }
    return game
}

private final class ScreenFixtureBundle: NSObject {}

/// The service as the contract describes it: the Player's game on lookup and, for an action, the game it committed.
/// `failing` makes every request fail as if the phone were offline; `rejecting` refuses actions as stale.
@MainActor final class ScreenTransport: OnlineTransport {
    var game: [String: Any]
    var actionGame: [String: Any]?
    var failing = false
    var rejecting = false
    /// Actions wait for `releaseAction()` before they're answered.
    var holdingActions = false
    private var held: CheckedContinuation<Void, Never>?
    private var arrival: CheckedContinuation<Void, Never>?

    init(game: [String: Any]) { self.game = game }

    /// Returns once a held action has reached the service.
    func actionArrived() async {
        if held != nil { return }
        await withCheckedContinuation { arrival = $0 }
    }

    func releaseAction() {
        held?.resume()
        held = nil
    }

    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        if failing { throw URLError(.notConnectedToInternet) }
        if holdingActions, request.httpMethod == "POST" {
            await withCheckedContinuation { continuation in
                held = continuation
                arrival?.resume()
                arrival = nil
            }
        }
        let seat = game["seat"] as? String ?? "white"
        let body: [String: Any]
        var status = 200
        if request.httpMethod == "POST" {
            if rejecting {
                status = 409
                body = ["error": "staleRevision"]
            } else {
                let committed = actionGame ?? game
                game = committed
                body = ["seat": seat, "acceptedRevision": committed["revision"] ?? 0, "game": committed]
            }
        } else {
            body = ["game": game]
        }
        return (try JSONSerialization.data(withJSONObject: body),
                HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil)!)
    }
}

final class ScreenPendingStore: OnlinePendingStore {
    private var pending: OnlineAction?
    private var cancellationID: String?
    func cancellation() throws -> String? { cancellationID }
    func saveCancellation(_ id: String) throws { cancellationID = id }
    func clearCancellation() throws { cancellationID = nil }
    func load() throws -> OnlineAction? { pending }
    func save(_ action: OnlineAction) throws { pending = action }
    func clear(_ action: OnlineAction) throws { if pending?.actionId == action.actionId { pending = nil } }
}
