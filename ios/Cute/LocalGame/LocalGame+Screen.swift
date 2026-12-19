import Foundation

/// What the Pass-and-play game screen shows, derived from the committed game: the band above, the one row of the band
/// below, the cube, and the board's marks and summary (docs/schema/local-game.md, Screens and surfaces).
extension BandAboveContent {
    /// The tallest band above Pass-and-play ever shows: a private automatic double, a pending offer at the largest
    /// stake, and a win below 15 after an automatic double, whose reason line is the longest.
    static var passAndPlayTallest: [BandAboveContent] {
        [
            BandAboveContent(eyebrow: BoardText.automaticChoose(responder: .white), signal: true,
                             headline: BoardText.automaticTitle, reason: BoardText.automaticOnlyOne(stake: 32),
                             spoken: ""),
            BandAboveContent(eyebrow: BoardText.responseEyebrow(responder: .white), signal: true,
                             headline: BoardText.doubles(offerer: .black, to: 64), spoken: ""),
            BandAboveContent(eyebrow: BoardText.gameOver, headline: BoardText.wins(.white, stake: 32),
                             reason: BoardText.reason(.win(.white, .automaticDouble)) + " "
                                 + BoardText.reaches(.white, total: 14.5, spoken: false),
                             spoken: ""),
        ]
    }
}

extension LocalGame {
    /// Resign's confirmation over the board: the consequence says "and the match" when the stake would take the
    /// winner to 15.
    var resignQuestion: ConfirmationContent {
        let loser = position.sideToMove
        let winner = loser.opponent
        let stake = self.stake ?? 1
        return ConfirmationContent(
            eyebrow: BoardText.resignEyebrow, question: BoardText.confirmResign(loser),
            consequence: BoardText.resignConsequence(winner: winner, stake: stake,
                                                     endsMatch: matchScore[winner] + Points(stake) >= MatchScore.target),
            action: BoardText.resignEyebrow)
    }

    /// The band below's one row: the game actions, or what replaces them (local-game#C31).
    enum BandBelow: Hashable {
        /// Whether the row is the actions while playing, which sit just under the strip; every other row sits at the
        /// bottom of the band.
        var isActions: Bool {
            if case .actions = self { true } else { false }
        }

        /// Agree draw, Resign and More. The cube is the only doubling control.
        case actions
        /// Take and Decline.
        case doubleAnswers(take: AnswerContent, decline: AnswerContent)
        /// Continue and Stop.
        case automaticAnswers(continue: AnswerContent, stop: AnswerContent)
        /// Cancel, keeping the pawn on its square.
        case cancelPromotion(Square)
        /// Retry the change that wasn't saved.
        case retry
        /// Next game and New match, with More beside them.
        case nextSteps
        /// New match and Home.
        case matchOverSteps
    }

    var bandAbove: BandAboveContent {
        if hasUnsavedChange {
            return BandAboveContent(headline: BoardText.writeFailure, spoken: BoardText.writeFailure)
        }
        if let result {
            return finishedBand(result)
        }
        if isAwaitingAutomaticResponse, let stake {
            let eyebrow = BoardText.automaticChoose(responder: automaticResponder)
            let reason = BoardText.automaticOnlyOne(stake: stake)
            return BandAboveContent(eyebrow: eyebrow, signal: true, headline: BoardText.automaticTitle, reason: reason,
                                    spoken: BoardText.sentences([eyebrow, BoardText.automaticTitle, reason]))
        }
        if isAwaitingDoubleResponse, let stake {
            let eyebrow = BoardText.responseEyebrow(responder: responder)
            let headline = BoardText.doubles(offerer: position.sideToMove, to: stake * 2)
            return BandAboveContent(eyebrow: eyebrow, signal: true, headline: headline,
                                    spoken: BoardText.sentences([eyebrow, headline]))
        }
        if isChoosingPromotion {
            return BandAboveContent(headline: BoardText.promotionHeadline,
                                    spoken: BoardText.sentences([BoardText.promotionHeadline]))
        }
        let headline = BoardText.toMove(position.sideToMove)
        let captions = [isInCheck ? BoardText.check : nil, took.map { BoardText.took($0.taker, stake: $0.stake) }]
            .compactMap { $0 }
        return BandAboveContent(headline: headline,
                                caption: captions.isEmpty ? nil : captions.joined(separator: "\n"),
                                spoken: BoardText.sentences([headline] + captions))
    }

    private func finishedBand(_ result: GameResult) -> BandAboveContent {
        let reason = BoardText.reason(result)
        if isMatchOver {
            let leader = matchScore.leader
            let headline = leader.map(BoardText.matchWin) ?? BoardText.matchDrawn(matchScore.white, spoken: false)
            let spokenHeadline = leader.map(BoardText.matchWin) ?? BoardText.matchDrawn(matchScore.white, spoken: true)
            let reaches = leader.map { BoardText.reachesMatch($0, total: matchScore[$0], spoken: false) }
            let spokenReaches = leader.map { BoardText.reachesMatch($0, total: matchScore[$0], spoken: true) }
            return BandAboveContent(
                eyebrow: BoardText.gameOver, headline: headline,
                reason: ([reason] + [reaches].compactMap { $0 }).joined(separator: " "),
                spoken: BoardText.sentences([BoardText.gameOver, spokenHeadline, reason] + [spokenReaches].compactMap { $0 }))
        }
        let headline: String
        let spokenHeadline: String
        var reaches: String?
        var spokenReaches: String?
        switch (result, stake) {
        case let (.win(winner, _), stake?):
            headline = BoardText.wins(winner, stake: stake)
            spokenHeadline = headline
            reaches = BoardText.reaches(winner, total: matchScore[winner], spoken: false)
            spokenReaches = BoardText.reaches(winner, total: matchScore[winner], spoken: true)
        case let (.draw, stake?):
            headline = BoardText.drawEach(stake: stake, spoken: false)
            spokenHeadline = BoardText.drawEach(stake: stake, spoken: true)
        case let (.win(winner, _), nil):
            // A game finished before the cube has no stake, so it awards no points.
            headline = BoardText.winsWithoutStake(winner)
            spokenHeadline = headline
        case (.draw, nil):
            headline = BoardText.drawWithoutStake
            spokenHeadline = headline
        }
        return BandAboveContent(
            eyebrow: BoardText.gameOver, headline: headline,
            reason: ([reason] + [reaches].compactMap { $0 }).joined(separator: " "),
            spoken: BoardText.sentences([BoardText.gameOver, spokenHeadline, reason] + [spokenReaches].compactMap { $0 }))
    }

    var bandBelow: BandBelow {
        if hasUnsavedChange { return .retry }
        if isMatchOver { return .matchOverSteps }
        if result != nil { return .nextSteps }
        if isAwaitingAutomaticResponse, let stake {
            return .automaticAnswers(
                continue: AnswerContent(label: String(localized: "Continue"),
                                        consequence: BoardText.automaticContinueConsequence(stake: stake)),
                stop: AnswerContent(label: String(localized: "Stop"),
                                    consequence: BoardText.automaticStopConsequence(stake: stake, spoken: false),
                                    spokenConsequence: BoardText.automaticStopConsequence(stake: stake, spoken: true)))
        }
        if isAwaitingDoubleResponse, let stake {
            return .doubleAnswers(
                take: AnswerContent(label: String(localized: "Take"), consequence: BoardText.takeConsequence(stake: stake)),
                decline: AnswerContent(label: String(localized: "Decline"), consequence: BoardText.declineConsequence(
                    offerer: position.sideToMove, stake: stake, endsMatch: declineEndsMatch)))
        }
        if isChoosingPromotion, let selection { return .cancelPromotion(selection) }
        return .actions
    }

    /// What is announced once when a decision is shown, with its choices; nil while none waits.
    var prompt: String? {
        let answers: [AnswerContent]
        switch bandBelow {
        case let .doubleAnswers(take, decline): answers = [take, decline]
        case let .automaticAnswers(continuing, stop): answers = [continuing, stop]
        default: return nil
        }
        return BoardText.prompt(band: bandAbove.spoken,
                                answers: answers.map { ($0.label, $0.spokenConsequence) })
    }

    /// The cube's stake, place and state; nil for a game finished before the cube, which has no stake.
    var cube: CubeDisplay? {
        guard !couldNotReadSavedGame, let stake else { return nil }
        // Before the first take the cube is free and sits with the side to move; after it, with the taker.
        let owner = nextDoubler ?? position.sideToMove
        if let result {
            let winner: PieceColor? = if case let .win(winner, _) = result { winner } else { nil }
            return CubeDisplay(stake: stake, place: .strip(winner ?? owner), state: .held,
                               label: BoardText.cubeFinal(stake: stake, winner: winner))
        }
        if isAwaitingDoubleResponse {
            // Pass-and-play's board faces the responder, so the offered cube is always live for them.
            return CubeDisplay(stake: stake * 2, place: .centre, state: .offered,
                               label: BoardText.cube(stake: stake * 2, place: .centre, free: false, automatic: false),
                               control: hasUnsavedChange ? .none : .answer(responder: responder, offerer: position.sideToMove))
        }
        // Until a failed change is saved, Retry is all that can be done.
        let live = canOfferDouble && !hasUnsavedChange
        let state: CubeDisplay.State = isAwaitingAutomaticResponse ? .automatic : (live ? .live : .held)
        return CubeDisplay(stake: stake, place: .strip(owner), state: state,
                           label: BoardText.cube(stake: stake, place: .strip(owner), free: nextDoubler == nil,
                                                 automatic: isAwaitingAutomaticResponse),
                           control: live ? .double : .none)
    }

    /// The king's square marked In check: the side to move's while it is in check, and a mated king's on the result.
    var checkedKing: Square? {
        switch result {
        case nil, .win(_, .checkmate)?: break
        default: return nil
        }
        guard position.isInCheck(position.sideToMove) else { return nil }
        return position.pieces.first { $0.value == Piece(color: position.sideToMove, kind: .king) }?.key
    }

    /// The board shows as locked, and accepts no moves, while either kind of doubling decision waits.
    var isBoardLocked: Bool { isAwaitingDoubleResponse || isAwaitingAutomaticResponse }

    /// The board's one summary for screen readers.
    var boardSummary: String {
        BoardText.boardSummary(position, sideAtBottom: sideAtBottom, headline: bandAbove.headline)
    }
}
