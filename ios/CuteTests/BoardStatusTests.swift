import Foundation
import Testing
@testable import Cute

/// The status sentence both boards show, from values alone (docs/schema/local-game.md and online-game.md,
/// Interface text).
@Suite struct BoardStatusTests {
    @Test(arguments: [
        (BoardStatus.toMove(.white, inCheck: false), "White to move"),
        (.toMove(.black, inCheck: true), "Black to move · Check"),
        (.answerDouble(responder: .black), "Black, answer the double"),
        (.waitingForAnswer(responder: .white), "Waiting for White to answer the double"),
        (.answerAutomaticDouble(responder: .white, proposedStake: 4), "White, continue at 4 points?"),
        (.finished(.win(.black, .checkmate)), "Black wins · Checkmate"),
        (.finished(.win(.white, .resignation)), "White wins · Resignation"),
        (.finished(.win(.white, .doubleDeclined)), "White wins · Double declined"),
        (.finished(.win(.black, .automaticDouble)), "Black wins · Opponent stopped at automatic double"),
        (.finished(.draw(.stalemate)), "Draw · Stalemate"),
        (.finished(.draw(.insufficientMaterial)), "Draw · Insufficient material"),
        (.finished(.draw(.agreement)), "Draw · Agreement"),
        (.finished(.draw(.automaticDouble)), "Draw · Both stopped at automatic double"),
    ])
    func statusSentence(status: BoardStatus, text: String) {
        #expect(BoardText.status(status) == text)
    }

    @Test(arguments: [
        (Position.opening.fen, BoardStatus.toMove(.white, inCheck: false)),
        // 1. e4 f5 2. Qh5+
        ("rnbqkbnr/ppppp1pp/8/5p1Q/4P3/8/PPPP1PPP/RNB1KBNR b KQkq -", .toMove(.black, inCheck: true)),
    ])
    func passAndPlayGivesTheSideToMoveAndCheck(fen: String, status: BoardStatus) throws {
        let storage = try TemporaryStorage()
        let game = try openGame(at: fen, in: storage)

        #expect(game.status == status)
    }

    @Test func passAndPlayAsksTheResponderToAnswerADouble() throws {
        let storage = try TemporaryStorage()
        let game = try openGame(at: Position.opening.fen, in: storage)

        game.offerDouble()

        #expect(game.status == .answerDouble(responder: .black))
    }

    @Test func passAndPlayGivesAFinishedGamesResult() throws {
        let storage = try TemporaryStorage()
        let game = try openGame(at: Position.opening.fen, result: .draw(.agreement), in: storage)

        #expect(game.status == .finished(.draw(.agreement)))
    }

    @Test func onlineTheOffererWaitsForTheResponderWhoIsAskedToAnswer() {
        let game = Self.online(.awaitingDouble, pendingDouble: .init(offerer: .white, responder: .black))

        #expect(OnlineGameReply(seat: .white, game: game).status == .waitingForAnswer(responder: .black))
        #expect(OnlineGameReply(seat: .black, game: game).status == .answerDouble(responder: .black))
    }

    @Test func onlineAFinishedGameGivesItsResultToBothSeats() {
        let game = Self.online(.betweenGames, result: .win(.black, .doubleDeclined))

        #expect(OnlineGameReply(seat: .white, game: game).status == .finished(.win(.black, .doubleDeclined)))
        #expect(OnlineGameReply(seat: .black, game: game).status == .finished(.win(.black, .doubleDeclined)))
    }

    /// Check is what the service says, not worked out on the phone.
    @Test(arguments: [false, true])
    func onlinePlayGivesTheSideToMoveAndTheServicesCheck(inCheck: Bool) {
        let afterE4 = Position(fen: "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq -")!
        let game = Self.online(.playing, position: afterE4, inCheck: inCheck)

        #expect(OnlineGameReply(seat: .white, game: game).status == .toMove(.black, inCheck: inCheck))
    }

    @Test func onlineAGameWaitingForAnOpponentHasNoStatus() {
        #expect(OnlineGameReply(seat: .white, game: Self.online(.waiting, position: nil)).status == nil)
    }

    /// Neither seat can move while an automatic decision waits, so no turn or check is announced beside it.
    @Test(arguments: [PieceColor.white, PieceColor.black])
    func onlineAPendingAutomaticDecisionHasNoStatus(seat: PieceColor) {
        #expect(OnlineGameReply(seat: seat, game: Self.online(.awaitingAutomatic, inCheck: true)).status == nil)
    }

    @Test(arguments: [
        (1 as Int?, nil as PieceColor?, "Either player can offer"),
        (2, .white, "Only White can offer"),
        (32, .black, "Only Black can offer"),
        (64, .black, "Maximum stake reached"),
        (64, nil, "Maximum stake reached"),
        (nil, nil, "Either player can offer"),
    ])
    func rightToOffer(stake: Int?, nextDoubler: PieceColor?, text: String) {
        #expect(BoardText.doubleRight(stake: stake, nextDoubler: nextDoubler) == text)
    }

    private static func online(_ state: OnlineSnapshot.State, position: Position? = .opening, inCheck: Bool? = false,
                               pendingDouble: OnlineSnapshot.DoubleOffer? = nil,
                               result: GameResult? = nil) -> OnlineSnapshot {
        OnlineSnapshot(id: "game-example", match: .init(id: "match-example", target: 15, white: 0, black: 0,
                                                       readiness: nil, result: nil), revision: 3, seat: .white, state: state, position: position, inCheck: inCheck,
                       captures: .empty, stake: 1, nextDoubler: nil, pendingDouble: pendingDouble,
                       pendingDraw: nil, queuedMove: nil, offerDrawAvailable: false, result: result,
                       award: nil, legalMoves: [], pendingAutomatic: nil, automaticOutcome: nil,
                       names: .init(white: "Ada", black: "Grace"))
    }
}
