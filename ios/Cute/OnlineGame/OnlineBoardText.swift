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

    /// The opponent's captured name and colour, on their strip above the board.
    static func opponentIdentity(name: String, side: PieceColor) -> String {
        let side = BoardText.side(side)
        return String(localized: "\(name) is \(side)")
    }

    /// This phone's player on their own strip, below the board.
    static var you: String { String(localized: "You") }

    /// Your strip as a screen reader announces it: "You, White".
    static func youSpoken(side: PieceColor) -> String {
        let side = BoardText.side(side)
        return String(localized: "You, \(side)")
    }
}
