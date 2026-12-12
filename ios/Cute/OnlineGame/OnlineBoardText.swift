import Foundation

/// The online board's interface text (docs/schema/online-game.md, Interface text): whose turn, a pending
/// voluntary double, the automatic decision and its resolution, and the final result. Stakes, sides, halves and
/// awards are formatted as the pass-and-play board formats them.
enum OnlineBoardText {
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
    static func automaticBothContinueEffect(stake: Int) -> String {
        let proposed = BoardText.points(stake * 2)
        return String(localized: "If both continue, play for \(proposed).")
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

    /// Whose turn it is, who answers a pending voluntary double, or the result and its reason.
    static func status(of snapshot: OnlineSnapshot, seat: String, position: Position) -> String {
        if let offer = snapshot.pendingDouble, let offerer = PieceColor(rawValue: offer.offerer),
           let responder = PieceColor(rawValue: offer.responder) {
            let side = BoardText.side(responder)
            return seat == offer.offerer
                ? String(localized: "Waiting for \(side) to answer the double")
                : String(localized: "\(side), answer the double")
        }
        if let result = snapshot.result {
            let reason = resultReason(result.reason)
            if let winner = result.winner.flatMap(PieceColor.init(rawValue:)) {
                let side = BoardText.side(winner)
                return String(localized: "\(side) wins · \(reason)")
            }
            return String(localized: "Draw · \(reason)")
        }
        let side = BoardText.side(position.sideToMove)
        return snapshot.inCheck == true ? String(localized: "\(side) to move · Check") : String(localized: "\(side) to move")
    }

    /// A result's reason, including the two an automatic decision can produce.
    static func resultReason(_ reason: String) -> String {
        switch reason {
        case "checkmate": String(localized: "Checkmate")
        case "stalemate": String(localized: "Stalemate")
        case "insufficientMaterial": String(localized: "Insufficient material")
        case "resignation": String(localized: "Resignation")
        case "doubleDeclined": String(localized: "Double declined")
        case "opponentStopped": String(localized: "Opponent stopped at automatic double")
        case "bothStopped": String(localized: "Both stopped at automatic double")
        default: String(localized: "Game finished")
        }
    }

    /// "{winner} earns {stake}." or "Each player earns {half stake}.", with half a point in words when spoken.
    static func award(_ result: OnlineSnapshot.Result, spoken: Bool) -> String {
        if let winner = result.winner.flatMap(PieceColor.init(rawValue:)) {
            let side = BoardText.side(winner)
            let halves = winner == .white ? result.awardHalfPoints.white : result.awardHalfPoints.black
            let points = BoardText.total(Points(halves: halves), spoken: spoken)
            return String(localized: "\(side) earns \(points).")
        }
        let points = BoardText.total(Points(halves: result.awardHalfPoints.white), spoken: spoken)
        return String(localized: "Each player earns \(points).")
    }
}
