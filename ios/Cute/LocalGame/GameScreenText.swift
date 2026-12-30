import Foundation

/// The redesigned game screen's interface text (docs/schema/local-game.md, Interface text), from the String Catalog.
/// The words are the schema's; where a text is spoken differently from how it is shown, `spoken` says which.
extension BoardText {
    // MARK: Band above

    static func toMove(_ color: PieceColor) -> String {
        let side = side(color)
        return String(localized: "\(side) to move")
    }

    static var check: String { String(localized: "Check") }

    static func responseEyebrow(responder: PieceColor) -> String {
        let responder = side(responder)
        return String(localized: "\(responder) to answer")
    }

    /// "{offerer} doubles to {next stake}.", without point units.
    static func doubles(offerer: PieceColor, to nextStake: Int) -> String {
        let offerer = side(offerer)
        return String(localized: "\(offerer) doubles to \(nextStake).")
    }

    static func automaticChoose(responder: PieceColor) -> String {
        let responder = side(responder)
        return String(localized: "\(responder), choose privately")
    }

    static var automaticTitle: String { String(localized: "Automatic double") }

    static func automaticOnlyOne(stake: Int) -> String {
        let points = points(stake)
        return String(localized: "If only one of you continues, they win \(points).")
    }

    static var gameOver: String { String(localized: "Game over") }

    /// "{winner} wins {stake}", with point units.
    static func wins(_ winner: PieceColor, stake: Int) -> String {
        let side = side(winner)
        let points = points(stake)
        return String(localized: "\(side) wins \(points)")
    }

    /// "Draw: {half stake} each", with point units: "Draw: ½ point each", spoken "Draw: half a point each".
    static func drawEach(stake: Int, spoken: Bool) -> String {
        let half = halfOf(stake, spoken: spoken)
        return String(localized: "Draw: \(half) each")
    }

    /// A game finished before the cube has no stake, so no points: "{winner} wins" or "Draw".
    static func winsWithoutStake(_ winner: PieceColor) -> String {
        let side = side(winner)
        return String(localized: "\(side) wins")
    }

    static var drawWithoutStake: String { String(localized: "Draw") }

    /// How a game ended, as the reason line under the result's headline.
    static func reason(_ result: GameResult) -> String {
        switch result {
        case .win(_, .checkmate): return String(localized: "Checkmate.")
        case .draw(.stalemate): return String(localized: "Stalemate.")
        case .draw(.insufficientMaterial): return String(localized: "Insufficient material.")
        case let .win(winner, .resignation):
            let loser = side(winner.opponent)
            return String(localized: "\(loser) resigned.")
        case let .win(winner, .doubleDeclined):
            let loser = side(winner.opponent)
            return String(localized: "\(loser) declined the double.")
        case .draw(.agreement): return String(localized: "Draw agreed.")
        case let .win(winner, .automaticDouble):
            let winnerSide = side(winner)
            let loser = side(winner.opponent)
            return String(localized: "Automatic double: \(winnerSide) continued, \(loser) stopped.")
        case .draw(.automaticDouble): return String(localized: "Automatic double: you both stopped.")
        case let .win(winner, .outOfTime):
            let loser = side(winner.opponent)
            return String(localized: "\(loser) ran out of time.")
        }
    }

    /// "{winner} reaches {winner's total} of 15.", the total without units.
    static func reaches(_ winner: PieceColor, total: Points, spoken: Bool) -> String {
        let side = side(winner)
        let total = bareTotal(total, spoken: spoken)
        let target = MatchScore.target.whole
        return String(localized: "\(side) reaches \(total) of \(target).")
    }

    /// "{match winner} reaches {match winner's total}.", the total without units.
    static func reachesMatch(_ winner: PieceColor, total: Points, spoken: Bool) -> String {
        let side = side(winner)
        let total = bareTotal(total, spoken: spoken)
        return String(localized: "\(side) reaches \(total).")
    }

    static func matchWin(_ winner: PieceColor) -> String {
        let side = side(winner)
        return String(localized: "\(side) wins the match")
    }

    static func matchDrawn(_ total: Points, spoken: Bool) -> String {
        let total = bareTotal(total, spoken: spoken)
        return String(localized: "Match drawn, \(total) to \(total)")
    }

    static var promotionHeadline: String { String(localized: "Promote pawn") }

    static func promotionCancel(keeping square: Square) -> String {
        let coordinate = square.coordinate
        return String(localized: "Cancel: keep the pawn on \(coordinate)")
    }

    static var retry: String { String(localized: "Retry") }
    static var writeFailure: String { String(localized: "Change not saved.") }
    static var readFailure: String { String(localized: "Couldn’t open the saved game.") }

    // MARK: Ledger

    static var ledgerTarget: String { String(localized: "Match to") }

    /// A total as the ledger shows it, without units: "9", "4½", "½".
    static func ledgerValue(_ total: Points) -> String {
        bareTotal(total, spoken: false)
    }

    /// The ledger read as one phrase, with units: "Match to 15 points. White 9 points, Black 11 points."
    static func ledgerSpoken(_ score: MatchScore) -> String {
        let target = points(MatchScore.target.whole)
        let white = total(score.white, spoken: true)
        let black = total(score.black, spoken: true)
        return String(localized: "Match to \(target). White \(white), Black \(black).")
    }

    // MARK: Answers

    /// A whole stake on an answer button: with point units, unless `units` is false, as the online answers to a double
    /// and an automatic double show it.
    static func stake(_ stake: Int, units: Bool) -> String { units ? points(stake) : "\(stake)" }

    /// "Play for {doubled stake}".
    static func takeConsequence(stake: Int, units: Bool = true) -> String {
        let doubled = Self.stake(stake * 2, units: units)
        return String(localized: "Play for \(doubled)")
    }

    /// "{offerer} wins {stake}", or "… and the match" when the decline takes the offerer to 15 or more.
    static func declineConsequence(offerer: PieceColor, stake: Int, endsMatch: Bool) -> String {
        let side = side(offerer)
        let points = points(stake)
        return endsMatch
            ? String(localized: "\(side) wins \(points) and the match")
            : String(localized: "\(side) wins \(points)")
    }

    static func automaticContinueConsequence(stake: Int, units: Bool = true) -> String {
        let proposed = Self.stake(stake * 2, units: units)
        return String(localized: "Both continue: play for \(proposed)")
    }

    static func automaticStopConsequence(stake: Int, spoken: Bool, units: Bool = true) -> String {
        let half = units ? halfOf(stake, spoken: spoken) : bareTotal(Points(halves: stake), spoken: spoken)
        return String(localized: "Both stop: draw, \(half) each")
    }

    /// "{band above}. {first answer}: {its consequence}. {second answer}: {its consequence}.", announced once when
    /// a decision is shown.
    static func prompt(band: String, answers: [(label: String, consequence: String)]) -> String {
        let choices = answers.map { answer in
            "\(answer.label): \(sentenceTail(answer.consequence))."
        }
        return ([band] + choices).joined(separator: " ")
    }

    /// A consequence read after "Take:" or "Continue:", starting in lower case unless it starts with a side's name.
    private static func sentenceTail(_ text: String) -> String {
        let names = PieceColor.allCases.map(side)
        guard let first = text.first, !names.contains(where: text.hasPrefix) else { return text }
        return first.lowercased() + text.dropFirst()
    }

    /// Text read as sentences one after another: each part ends with a full stop.
    static func sentences(_ parts: [String]) -> String {
        parts.map { part in
            guard let last = part.last, !".?!…".contains(last) else { return part }
            return part + "."
        }
        .joined(separator: " ")
    }

    // MARK: Cube

    /// "Doubling cube at {stake}, on {side}'s side.", "… free." or "… in the middle of the board, offered.", with
    /// ", about to double automatically" before the full stop while an automatic decision is pending.
    static func cube(stake: Int, place: CubeDisplay.Place, free: Bool, automatic: Bool) -> String {
        let whereItIs: String
        switch place {
        case .centre:
            whereItIs = String(localized: "in the middle of the board, offered")
        case let .strip(color):
            let owner = side(color)
            whereItIs = free ? String(localized: "free") : String(localized: "on \(owner)'s side")
        }
        return automatic
            ? String(localized: "Doubling cube at \(stake), \(whereItIs), about to double automatically.")
            : String(localized: "Doubling cube at \(stake), \(whereItIs).")
    }

    /// "Double-tap, or drag it onto the board, to double to {next stake}.": the cube's hint while live.
    static func cubeHint(nextStake: Int) -> String {
        String(localized: "Double-tap, or drag it onto the board, to double to \(nextStake).")
    }

    /// The cube's hint while its player answers an offer.
    static func cubeAnswerHint(offerer: PieceColor) -> String {
        let offerer = side(offerer)
        return String(localized: "Double-tap the cube, or drag it to your strip, to take. Drag it back to \(offerer) to decline.")
    }

    /// "{taker} took {stake}": the caption under the turn headline after a take, until the next move.
    static func took(_ taker: PieceColor, stake: Int) -> String {
        let taker = side(taker)
        return String(localized: "\(taker) took \(stake)")
    }

    /// "Final stake {stake}, to {winner}." or "Final stake {stake}, shared: {half stake} each.", the share spoken.
    static func cubeFinal(stake: Int, winner: PieceColor?) -> String {
        guard let winner else {
            let half = halfOf(stake, spoken: true)
            return String(localized: "Final stake \(stake), shared: \(half) each.")
        }
        let side = side(winner)
        return String(localized: "Final stake \(stake), to \(side).")
    }

    // MARK: Strips

    static var toMoveTag: String { String(localized: "To move") }

    // MARK: Confirmations

    static var resignEyebrow: String { String(localized: "Resign") }

    /// "{winner} wins {stake} and the game." or "… and the match.", with point units.
    static func resignConsequence(winner: PieceColor, stake: Int, endsMatch: Bool) -> String {
        let side = side(winner)
        let points = points(stake)
        return endsMatch
            ? String(localized: "\(side) wins \(points) and the match.")
            : String(localized: "\(side) wins \(points) and the game.")
    }

    static var drawEyebrow: String { String(localized: "Agree draw") }
    static var drawQuestion: String { String(localized: "Do both players agree to a draw?") }

    /// "You each get {half stake}, half the stake of {stake}.", with point units on the share.
    static func drawConsequence(stake: Int, spoken: Bool) -> String {
        let half = halfOf(stake, spoken: spoken)
        return String(localized: "You each get \(half), half the stake of \(stake).")
    }

    static var replaceEyebrow: String { String(localized: "New match") }
    static var replaceQuestion: String { String(localized: "Replace this match?") }

    /// "This match ends without a winner, and the score of White {White total}, Black {Black total} is cleared."
    static func replaceConsequence(_ score: MatchScore, spoken: Bool) -> String {
        let white = bareTotal(score.white, spoken: spoken)
        let black = bareTotal(score.black, spoken: spoken)
        return String(localized: "This match ends without a winner, and the score of White \(white), Black \(black) is cleared.")
    }

    static var replaceAction: String { String(localized: "Start new match") }
    static var keepPlaying: String { String(localized: "Keep playing") }

    // MARK: Board

    /// "Board, {side} at the bottom. {headline}. {pieces}." Pieces names each piece off a starting square of its
    /// colour and kind, then "every other piece on its starting square", while nothing has been captured or promoted;
    /// after that, every piece on the board, White's then Black's. Never a move.
    static func boardSummary(_ position: Position, sideAtBottom: PieceColor, headline: String) -> String {
        let side = side(sideAtBottom)
        let opening = Position.opening.pieces
        let order: [PieceKind] = [.king, .queen, .rook, .bishop, .knight, .pawn]
        func sorted(_ pieces: [(Square, Piece)]) -> [(Square, Piece)] {
            pieces.sorted { lhs, rhs in
                let left = (lhs.1.color == .white ? 0 : 1, order.firstIndex(of: lhs.1.kind) ?? 0, lhs.0.rank, lhs.0.file)
                let right = (rhs.1.color == .white ? 0 : 1, order.firstIndex(of: rhs.1.kind) ?? 0, rhs.0.rank, rhs.0.file)
                return left < right
            }
        }
        func named(_ pieces: [(Square, Piece)]) -> [String] {
            sorted(pieces).map { square, piece in
                let name = pieceName(piece)
                let coordinate = square.coordinate
                return String(localized: "\(name) on \(coordinate)")
            }
        }
        let onBoard = position.pieces.map { ($0.key, $0.value) }
        let kindsAsAtStart = PieceColor.allCases.allSatisfy { color in
            PieceKind.allCases.allSatisfy { kind in
                onBoard.count { $0.1 == Piece(color: color, kind: kind) }
                    == opening.values.count { $0 == Piece(color: color, kind: kind) }
            }
        }
        let pieces: String
        if kindsAsAtStart {
            let moved = onBoard.filter { opening[$0.0] != $0.1 }
            pieces = moved.isEmpty
                ? String(localized: "Every piece on its starting square")
                : (named(moved) + [String(localized: "every other piece on its starting square")]).joined(separator: "; ")
        } else {
            pieces = named(onBoard).joined(separator: "; ")
        }
        return sentences([String(localized: "Board, \(side) at the bottom"), headline, pieces])
    }

    static var inCheck: String { String(localized: "In check") }
}
