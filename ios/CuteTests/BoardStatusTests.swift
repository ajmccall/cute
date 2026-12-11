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

    @Test func passAndPlayGivesTheSideToMoveAndCheck() throws {
        // 1. e4 f5 2. Qh5+
        let blackInCheck = "rnbqkbnr/ppppp1pp/8/5p1Q/4P3/8/PPPP1PPP/RNB1KBNR b KQkq -"

        let opening = try openGame(at: Position.opening.fen, in: TemporaryStorage())
        let check = try openGame(at: blackInCheck, in: TemporaryStorage())

        #expect(opening.status == .toMove(.white, inCheck: false))
        #expect(check.status == .toMove(.black, inCheck: true))
    }

    @Test func passAndPlayAsksTheResponderToAnswerADouble() throws {
        let game = try openGame(at: Position.opening.fen, in: TemporaryStorage())

        game.offerDouble()

        #expect(game.status == .answerDouble(responder: .black))
    }

    @Test func passAndPlayGivesAFinishedGamesResult() throws {
        let game = try openGame(at: Position.opening.fen, result: .draw(.agreement), in: TemporaryStorage())

        #expect(game.status == .finished(.draw(.agreement)))
    }

    @Test func onlineTheOffererWaitsForTheResponderWhoIsAskedToAnswer() {
        let game = Self.online(.awaitingDouble, pendingDouble: .init(offerer: .white, responder: .black))

        #expect(OnlineGameReply(seat: .white, game: game).status == .waitingForAnswer(responder: .black))
        #expect(OnlineGameReply(seat: .black, game: game).status == .answerDouble(responder: .black))
    }

    @Test func onlineAFinishedGameGivesItsResultToBothSeats() {
        let game = Self.online(.finished, result: .win(.black, .doubleDeclined))

        #expect(OnlineGameReply(seat: .white, game: game).status == .finished(.win(.black, .doubleDeclined)))
        #expect(OnlineGameReply(seat: .black, game: game).status == .finished(.win(.black, .doubleDeclined)))
    }

    /// Check is what the service says, not worked out on the phone.
    @Test func onlinePlayGivesTheSideToMoveAndTheServicesCheck() {
        let afterE4 = Position(fen: "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq -")!

        #expect(OnlineGameReply(seat: .white, game: Self.online(.playing, position: afterE4, inCheck: false)).status
                == .toMove(.black, inCheck: false))
        #expect(OnlineGameReply(seat: .white, game: Self.online(.playing, position: afterE4, inCheck: true)).status
                == .toMove(.black, inCheck: true))
    }

    @Test func onlineAGameWaitingForAnOpponentHasNoStatus() {
        #expect(OnlineGameReply(seat: .white, game: Self.online(.waiting, position: nil)).status == nil)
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
        OnlineSnapshot(id: "game-example", revision: 3, state: state, position: position, inCheck: inCheck,
                       captures: .empty, stake: 1, nextDoubler: nil, pendingDouble: pendingDouble, result: result,
                       award: nil, legalMoves: [])
    }
}
