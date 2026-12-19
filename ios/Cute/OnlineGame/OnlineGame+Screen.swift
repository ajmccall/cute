import Foundation

/// A strip's name as shown, and as screen readers read it.
nonisolated struct StripName: Equatable, Sendable {
    let text: String
    let spoken: String
}

extension BandAboveContent {
    /// The tallest band above the online board ever shows: an automatic double at the largest stake, a result after one,
    /// an offer waiting for the opponent, and a turn with its captions.
    static var onlineTallest: [BandAboveContent] {
        [
            BandAboveContent(eyebrow: OnlineBoardText.automaticPrivate, signal: true, headline: OnlineBoardText.automaticTitle,
                             reason: BoardText.automaticOnlyOne(stake: 32), spoken: ""),
            BandAboveContent(eyebrow: BoardText.gameOver, headline: BoardText.wins(.white, stake: 32),
                             reason: OnlineBoardText.reason(.win(.white, .automaticDouble), seat: .black), spoken: ""),
            BandAboveContent(headline: OnlineBoardText.waitingFor(.white), caption: OnlineBoardText.youDoubled(to: 64),
                             spoken: ""),
            BandAboveContent(headline: OnlineBoardText.toMove(.white),
                             caption: [BoardText.check, BoardText.took(.white, stake: 64)].joined(separator: "\n"),
                             spoken: ""),
        ]
    }
}

/// What the online game screen shows, derived from this phone's confirmed game and its connection: the band above,
/// the strips' names and tags, the cube, the two rows of the band below, and the board's marks and summary
/// (docs/schema/online-game.md, Screens and surfaces). Your seat is always at the bottom.
extension OnlineGame {
    /// The band below's answer row, under the actions row: what comes to you, or the next step (online-game#C36).
    enum AnswerRow: Hashable {
        /// Nothing comes to you now.
        case none
        /// Take and Decline, for the responder to a double.
        case doubleAnswers(take: AnswerContent, decline: AnswerContent)
        /// Continue and Stop, for a seat that hasn't answered an automatic double.
        case automaticAnswers(continue: AnswerContent, stop: AnswerContent)
        /// Cancel, keeping the pawn on its square.
        case cancelPromotion(Square)
        /// Retry, while the latest game can't be confirmed.
        case retry
        /// Between games: Next game while this Player isn't ready yet, and Leave match (online-game#C44, C47).
        case betweenGames(nextGame: Bool)
        /// Join another match and Home, once the match is over (online-game#C48).
        case nextSteps
    }

    /// What's happening, in the band above the board: the connection's status over the last confirmed board, a
    /// promotion, or the game's own status from this phone's point of view.
    var bandAbove: BandAboveContent {
        guard let reply, let position = reply.game.position else {
            return BandAboveContent(headline: "", spoken: "")
        }
        switch connection {
        case .disconnected:
            let eyebrow = OnlineBoardText.lastConfirmed
            return BandAboveContent(eyebrow: eyebrow, headline: OnlineBoardText.disconnected,
                                    spoken: BoardText.sentences([eyebrow, OnlineBoardText.disconnected]))
        case .unconfirmed:
            return Self.headlineOnly(OnlineBoardText.checkingAction)
        case .checking, .current, .unavailable:
            // A check on entry or return keeps the last confirmed status; the connection chip says Checking….
            break
        }
        if actionRejected { return Self.headlineOnly(OnlineBoardText.rejectedAction) }
        if promotionTarget != nil { return Self.headlineOnly(BoardText.promotionHeadline) }
        let game = reply.game
        let seat = reply.seat
        if game.state == .matchOver, let matchResult = game.match.result {
            return matchOverBand(matchResult, seat: seat)
        }
        if let result = game.result, let award = game.award {
            if game.state == .betweenGames, game.match.readiness?[seat] == true {
                // Once your Next game is confirmed, you wait for the other Player (online-game#C44).
                let headline = OnlineBoardText.waitingForOpponent
                let reason = OnlineBoardText.reason(result, seat: seat)
                return BandAboveContent(eyebrow: BoardText.gameOver, headline: headline, reason: reason,
                                        spoken: BoardText.sentences([BoardText.gameOver, headline, reason]))
            }
            return finishedBand(result, award: award, seat: seat)
        }
        if game.state == .awaitingAutomatic, let decision = game.pendingAutomatic {
            let eyebrow = OnlineBoardText.automaticPrivate
            if let answer = decision.yourAnswer {
                let headline = OnlineBoardText.waitingFor(seat.opponent)
                let caption = OnlineBoardText.ownChoice(answer)
                return BandAboveContent(eyebrow: eyebrow, signal: true, headline: headline, caption: caption,
                                        spoken: BoardText.sentences([eyebrow, headline, caption]))
            }
            let reason = BoardText.automaticOnlyOne(stake: decision.currentStake)
            return BandAboveContent(eyebrow: eyebrow, signal: true, headline: OnlineBoardText.automaticTitle,
                                    reason: reason,
                                    spoken: BoardText.sentences([eyebrow, OnlineBoardText.automaticTitle, reason]))
        }
        if game.state == .awaitingDouble, let offer = game.pendingDouble {
            if offer.offerer == seat {
                let headline = OnlineBoardText.waitingFor(offer.responder)
                let caption = OnlineBoardText.youDoubled(to: game.stake * 2)
                return BandAboveContent(headline: headline, caption: caption,
                                        spoken: BoardText.sentences([headline, caption]))
            }
            return Self.headlineOnly(BoardText.doubles(offerer: offer.offerer, to: game.stake * 2))
        }
        let headline = position.sideToMove == seat ? OnlineBoardText.yourMove : OnlineBoardText.toMove(position.sideToMove)
        let bothContinued = game.automaticOutcome?.outcome == .bothContinued ? OnlineBoardText.automaticBothContinued : nil
        let tookCaption: String? = took.map { OnlineBoardText.took($0.taker, stake: $0.stake, seat: seat) }
        let captions = [game.inCheck == true ? BoardText.check : nil, tookCaption, bothContinued].compactMap { $0 }
        return BandAboveContent(headline: headline,
                                caption: captions.isEmpty ? nil : captions.joined(separator: "\n"),
                                spoken: BoardText.sentences([headline] + captions))
    }

    private static func headlineOnly(_ headline: String) -> BandAboveContent {
        BandAboveContent(headline: headline, spoken: BoardText.sentences([headline]))
    }

    /// Game over, the points from this phone's point of view, and how it ended.
    private func finishedBand(_ result: GameResult, award: PointAward, seat: PieceColor) -> BandAboveContent {
        let headline: String
        let spokenHeadline: String
        switch award {
        case let .win(winner, stake):
            headline = winner == seat ? OnlineBoardText.youWin(stake) : BoardText.wins(winner, stake: stake)
            spokenHeadline = headline
        case let .split(stake):
            headline = BoardText.drawEach(stake: stake, spoken: false)
            spokenHeadline = BoardText.drawEach(stake: stake, spoken: true)
        }
        let reason = OnlineBoardText.reason(result, seat: seat)
        return BandAboveContent(eyebrow: BoardText.gameOver, headline: headline, reason: reason,
                                spoken: BoardText.sentences([BoardText.gameOver, spokenHeadline, reason]))
    }

    /// The match's result from this phone's point of view (online-game#C48): after a finished game, Game over, the
    /// match result and the game's reason line; by concession, the concession alone, with no game award.
    private func matchOverBand(_ matchResult: OnlineMatch.Result, seat: PieceColor) -> BandAboveContent {
        let headline = OnlineBoardText.matchResult(matchResult, seat: seat)
        if case .concession = matchResult { return Self.headlineOnly(headline) }
        guard let result = reply?.game.result else { return Self.headlineOnly(headline) }
        let reason = OnlineBoardText.reason(result, seat: seat)
        return BandAboveContent(eyebrow: BoardText.gameOver, headline: headline, reason: reason,
                                spoken: BoardText.sentences([BoardText.gameOver, headline, reason]))
    }

    /// The answer row: Retry while the game can't be confirmed, Cancel while a promotion is chosen, then what the
    /// game asks this seat, or the next steps once it has ended.
    var answerRow: AnswerRow {
        guard let reply, reply.game.position != nil else { return .none }
        let game = reply.game
        if connection == .disconnected { return .retry }
        if promotionTarget != nil, let selection { return .cancelPromotion(selection) }
        if game.state == .matchOver { return .nextSteps }
        if game.state == .betweenGames { return .betweenGames(nextGame: game.match.readiness?[reply.seat] == false) }
        if game.state == .awaitingDouble, let offer = game.pendingDouble, offer.responder == reply.seat {
            return .doubleAnswers(
                take: AnswerContent(label: String(localized: "Take"), consequence: BoardText.takeConsequence(stake: game.stake)),
                decline: AnswerContent(label: String(localized: "Decline"),
                                       consequence: OnlineBoardText.declineConsequence(stake: game.stake)))
        }
        if let decision = game.pendingAutomatic, decision.yourAnswer == nil {
            let stake = decision.currentStake
            return .automaticAnswers(
                continue: AnswerContent(label: OnlineBoardText.choiceName(.continuePlay),
                                        consequence: BoardText.automaticContinueConsequence(stake: stake)),
                stop: AnswerContent(label: OnlineBoardText.choiceName(.stop),
                                    consequence: BoardText.automaticStopConsequence(stake: stake, spoken: false),
                                    spokenConsequence: BoardText.automaticStopConsequence(stake: stake, spoken: true)))
        }
        return .none
    }

    /// What is announced once when a question comes to this seat, with its choices; nil while none waits.
    var prompt: String? {
        let answers: [AnswerContent]
        switch answerRow {
        case let .doubleAnswers(take, decline): answers = [take, decline]
        case let .automaticAnswers(continuing, stop): answers = [continuing, stop]
        default: return nil
        }
        return BoardText.prompt(band: bandAbove.spoken, answers: answers.map { ($0.label, $0.spokenConsequence) })
    }

    /// The board shows as locked, and accepts no moves, while either kind of doubling decision waits.
    var isBoardLocked: Bool {
        reply?.game.state == .awaitingDouble || reply?.game.state == .awaitingAutomatic
    }

    /// The board's one summary for screen readers, your seat at the bottom.
    var boardSummary: String {
        guard let reply, let position = reply.game.position else { return "" }
        return BoardText.boardSummary(position, sideAtBottom: reply.seat, headline: bandAbove.headline)
    }

    /// The tag on a side's strip: Your move on yours and To move on the opponent's, by turn.
    /// Not confirmed on yours while your action is unconfirmed, and Paused while disconnected.
    /// Every tag a strip can show: To move on the opponent's; Your move, Not confirmed or Paused on yours.
    static func tags(on side: PieceColor, seat: PieceColor) -> [String] {
        side == seat ? [OnlineBoardText.yourMoveTag, OnlineBoardText.notConfirmedTag, OnlineBoardText.pausedTag]
            : [BoardText.toMoveTag]
    }

    func tag(on side: PieceColor) -> String? {
        guard let reply else { return nil }
        switch connection {
        case .unconfirmed: return side == reply.seat ? OnlineBoardText.notConfirmedTag : nil
        case .disconnected: return side == reply.seat ? OnlineBoardText.pausedTag : nil
        case .checking, .current, .unavailable: break
        }
        guard reply.game.state == .playing, reply.game.position?.sideToMove == side else { return nil }
        return side == reply.seat ? OnlineBoardText.yourMoveTag : BoardText.toMoveTag
    }

    /// Your strip is You, read "You, {side}"; the opponent's carries their captured name and colour.
    func stripName(_ side: PieceColor) -> StripName {
        guard let reply else { return StripName(text: BoardText.side(side), spoken: BoardText.side(side)) }
        if side == reply.seat {
            return StripName(text: OnlineBoardText.you, spoken: OnlineBoardText.youSpoken(side: side))
        }
        guard let name = reply.game.names.name(for: side) else {
            return StripName(text: BoardText.side(side), spoken: BoardText.side(side))
        }
        let identity = OnlineBoardText.opponentIdentity(name: name, side: side)
        return StripName(text: identity, spoken: identity)
    }

    /// The cube on this phone, from the committed cube (online-game#C35): before the first take free on your own strip,
    /// after a take on the taker's, in the centre at the next stake while an offer waits, and at the final stake once
    /// the game has ended, on the winner's strip after a win. Live only while this seat may double on its turn or is
    /// answering an offer, and never while the connection isn't current.
    var cube: CubeDisplay? {
        guard let reply, reply.game.position != nil else { return nil }
        let game = reply.game
        let owner = game.nextDoubler ?? reply.seat
        if let result = game.result {
            let winner: PieceColor? = if case let .win(winner, _) = result { winner } else { nil }
            return CubeDisplay(stake: game.stake, place: .strip(winner ?? owner), state: .held,
                               label: OnlineBoardText.cubeFinal(stake: game.stake, winner: winner, seat: reply.seat))
        }
        if game.state == .awaitingDouble, let offer = game.pendingDouble {
            let next = game.stake * 2
            return CubeDisplay(stake: next, place: .centre, state: .offered,
                               label: BoardText.cube(stake: next, place: .centre, free: false, automatic: false),
                               control: canAnswerDouble ? .answer(responder: offer.responder, offerer: offer.offerer) : .none)
        }
        let automatic = game.state == .awaitingAutomatic
        let state: CubeDisplay.State = automatic ? .automatic : (canOfferDouble ? .live : .held)
        return CubeDisplay(stake: game.stake, place: .strip(owner), state: state,
                           label: OnlineBoardText.cube(stake: game.stake, owner: owner, seat: reply.seat,
                                                       free: game.nextDoubler == nil, automatic: automatic),
                           control: canOfferDouble ? .double : .none)
    }

    /// The king's square marked In check: the side to move's while the service says it is in check, and a mated
    /// king's on the result.
    var checkedKing: Square? {
        guard let game = reply?.game, let position = game.position else { return nil }
        switch game.result {
        case nil:
            guard game.inCheck == true else { return nil }
        case .win(_, .checkmate)?:
            break
        default:
            return nil
        }
        return position.pieces.first { $0.value == Piece(color: position.sideToMove, kind: .king) }?.key
    }
}
