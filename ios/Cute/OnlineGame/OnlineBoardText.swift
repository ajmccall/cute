import Foundation

/// The online board's interface text (docs/schema/online-game.md, Interface text): whose turn, a pending
/// voluntary double, the automatic decision and its resolution, and the final result. Stakes, sides, halves and
/// awards are formatted as the pass-and-play board formats them.
enum OnlineBoardText {
    static func matchScore(_ match: OnlineMatch, seat: PieceColor, spoken: Bool) -> String {
        let yours = BoardText.total(match[seat], spoken: spoken)
        let opponent = BoardText.total(match[seat.opponent], spoken: spoken)
        let target = match.target
        if spoken {
            let targetPoints = BoardText.points(target)
            return String(localized: "You: \(yours). Opponent: \(opponent). First to \(targetPoints).")
        }
        return String(localized: "You \(yours) · Opponent \(opponent) · First to \(target)")
    }

    static func matchResult(_ result: OnlineMatch.Result, seat: PieceColor) -> String {
        switch result {
        case .targetReached(let winner):
            guard let winner else { return String(localized: "Match drawn") }
            return winner == seat ? String(localized: "You won the match") : String(localized: "You lost the match")
        case .concession(let winner):
            return winner == seat ? String(localized: "You won by concession") : String(localized: "You conceded the match")
        }
    }

    static func readiness(for player: String, isReady: Bool) -> String {
        if isReady { return String(localized: "\(player) ready") }
        return String(localized: "\(player) not ready")
    }

    static func confirmResignation(stake: Int) -> String {
        let points = BoardText.points(stake)
        return String(localized: "Your opponent earns \(points).")
    }

    static var automaticTitle: String { String(localized: "Automatic double") }

    /// The decision's question. The stake has not increased yet, so the current one is shown beside it.
    static func automaticQuestion(proposed: Int) -> String {
        let points = BoardText.points(proposed)
        return String(localized: "Continue for \(points)?")
    }

    static func choiceName(_ answer: OnlineAutomaticAnswer) -> String {
        switch answer {
        case .continuePlay: String(localized: "Continue")
        case .stop: String(localized: "Stop")
        }
    }

    static func ownChoice(_ answer: OnlineAutomaticAnswer) -> String {
        let choice = choiceName(answer)
        return String(localized: "You chose \(choice).")
    }

    /// Shown after this seat's answer is confirmed, and never naming the other seat's choice.
    static var automaticWaiting: String { String(localized: "Waiting for your opponent to answer.") }

    /// Both choices, which become public once both answers commit.
    static func automaticChoices(white: OnlineAutomaticAnswer, black: OnlineAutomaticAnswer) -> String {
        let whiteChoice = choiceName(white)
        let blackChoice = choiceName(black)
        return String(localized: "White chose \(whiteChoice). Black chose \(blackChoice).")
    }

    /// The schema's consequences as three sentences, so each wraps on its own at the largest text size. Joined
    /// with spaces they are the same explanation pass-and-play shows (`BoardText.automaticEffects`).
    static func automaticBothContinueEffect(proposed: Int) -> String {
        let points = BoardText.points(proposed)
        return String(localized: "If both continue, play for \(points).")
    }

    static func automaticOneContinuesEffect(stake: Int) -> String {
        let current = BoardText.points(stake)
        return String(localized: "If only one continues, they win \(current).")
    }

    static func automaticBothStopEffect(stake: Int, spoken: Bool) -> String {
        let half = BoardText.halfOf(stake, spoken: spoken)
        return String(localized: "If both stop, it’s a draw and each earns \(half).")
    }

    static func automaticContinued(stake: Int) -> String {
        let points = BoardText.points(stake)
        return String(localized: "Play continues for \(points).")
    }

    /// The waiting Seat's captured name and colour.
    static func waitingIdentity(side: PieceColor, name: String) -> String {
        let side = BoardText.side(side)
        return String(localized: "You are \(side) · \(name)")
    }

    /// A paired Player's captured name and current colour, above the board.
    static func playerIdentity(name: String, side: PieceColor) -> String {
        let side = BoardText.side(side)
        return String(localized: "\(name) is \(side)")
    }
}
