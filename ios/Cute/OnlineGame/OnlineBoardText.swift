import Foundation

/// The online board's interface text (docs/schema/online-game.md, Interface text), from this phone's point of view:
/// turn, double and result text names the opponent by colour and this phone's player as You, never by Player name.
/// Stakes, sides and halves are formatted as Pass-and-play formats them (`BoardText`).
enum OnlineBoardText {
    // MARK: Turn

    /// The headline on your turn.
    static var yourMove: String { String(localized: "Your move") }

    /// The headline on the opponent's turn: "{side} to move".
    static func toMove(_ side: PieceColor) -> String { BoardText.toMove(side) }

    // MARK: Strips

    /// The tag on your strip on your turn.
    static var yourMoveTag: String { String(localized: "Your move") }
    /// The tag on your strip while your action is unconfirmed.
    static var notConfirmedTag: String { String(localized: "Not confirmed") }
    /// The tag on your strip while disconnected.
    static var pausedTag: String { String(localized: "Paused") }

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

    // MARK: Cube

    /// The cube's label by its place, with "your side" for this phone's player: "Doubling cube at {stake}, on your
    /// side.", "… on {side}'s side." or "… free.", with ", about to double automatically" while a decision waits.
    static func cube(stake: Int, owner: PieceColor, seat: PieceColor, free: Bool, automatic: Bool) -> String {
        guard !free, owner == seat else {
            return BoardText.cube(stake: stake, place: .strip(owner), free: free, automatic: automatic)
        }
        return automatic
            ? String(localized: "Doubling cube at \(stake), on your side, about to double automatically.")
            : String(localized: "Doubling cube at \(stake), on your side.")
    }

    /// The cube's label once the game has ended: "Final stake {stake}, to you.", "… to {side}." or shared.
    static func cubeFinal(stake: Int, winner: PieceColor?, seat: PieceColor) -> String {
        guard winner == seat else { return BoardText.cubeFinal(stake: stake, winner: winner) }
        return String(localized: "Final stake \(stake), to you.")
    }

    // MARK: A double

    /// The offerer's headline: "Waiting for {responder}"; also the automatic double's after your answer.
    static func waitingFor(_ side: PieceColor) -> String {
        let side = BoardText.side(side)
        return String(localized: "Waiting for \(side)")
    }

    /// The offerer's caption: "You doubled to {next stake}", without point units.
    static func youDoubled(to nextStake: Int) -> String {
        String(localized: "You doubled to \(nextStake)")
    }

    /// Decline's consequence for the responder: "Lose {stake}", with point units.
    static func declineConsequence(stake: Int) -> String {
        let points = BoardText.points(stake)
        return String(localized: "Lose \(points)")
    }

    /// The caption after a take, until the next move: "You took {stake}" or "{side} took {stake}".
    static func took(_ taker: PieceColor, stake: Int, seat: PieceColor) -> String {
        guard taker == seat else { return BoardText.took(taker, stake: stake) }
        return String(localized: "You took \(stake)")
    }

    // MARK: Automatic double

    static var automaticPrivate: String { String(localized: "Your choice is private") }
    static var automaticTitle: String { String(localized: "Automatic double") }

    static func choiceName(_ answer: OnlineAutomaticAnswer) -> String {
        switch answer {
        case .continuePlay: String(localized: "Continue")
        case .stop: String(localized: "Stop")
        }
    }

    /// The caption after your answer is confirmed: "You chose {choice}". Never the opponent's.
    static func ownChoice(_ answer: OnlineAutomaticAnswer) -> String {
        let choice = choiceName(answer)
        return String(localized: "You chose \(choice)")
    }

    /// The caption under the turn headline once both continued, until the next automatic decision.
    static var automaticBothContinued: String { String(localized: "Both continued") }

    // MARK: Result

    /// "You win {stake}", with point units.
    static func youWin(_ stake: Int) -> String {
        let points = BoardText.points(stake)
        return String(localized: "You win \(points)")
    }

    /// The reason line under the result's headline, naming the opponent by colour and this phone's player as you.
    static func reason(_ result: GameResult, seat: PieceColor) -> String {
        let opponent = BoardText.side(seat.opponent)
        switch result {
        case let .win(winner, .resignation):
            return winner == seat ? String(localized: "\(opponent) resigned.") : String(localized: "You resigned.")
        case let .win(winner, .doubleDeclined):
            return winner == seat
                ? String(localized: "\(opponent) declined your double.")
                : String(localized: "You declined the double.")
        case let .win(winner, .automaticDouble):
            return winner == seat
                ? String(localized: "Automatic double: you continued, \(opponent) stopped.")
                : String(localized: "Automatic double: you stopped, \(opponent) continued.")
        case .win(_, .checkmate), .draw:
            return BoardText.reason(result)
        }
    }

    // MARK: Next steps and More

    static var joinAnother: String { String(localized: "Join another game") }
    static var home: String { String(localized: "Home") }
    /// More's Settings row, not a switch: its value and description.
    static var automaticAlwaysOn: String { String(localized: "Always on") }
    static var automaticAlwaysOnDescription: String { String(localized: "Always on in online games.") }

    // MARK: Connection

    static var lastConfirmed: String { String(localized: "Last confirmed position") }
    static var disconnected: String { String(localized: "Couldn’t confirm the latest game state.") }
    static var checkingAction: String { String(localized: "Checking your action…") }
    static var rejectedAction: String { String(localized: "Action not applied.") }
}
