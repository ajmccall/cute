import Foundation

/// The online board's interface text (docs/schema/online-game.md, Interface text), from this phone's point of view:
/// turn, double and result text names the opponent by colour and this phone's player as You, never by Player name.
/// Stakes, sides and halves are formatted as Pass-and-play formats them (`BoardText`).
enum OnlineBoardText {
    // MARK: Turn

    /// The headline on your turn.
    static var yourMove: String { String(localized: "Your move") }

    // MARK: Strips

    /// The tag on your strip while your action is unconfirmed.
    static var notConfirmedTag: String { String(localized: "Not confirmed") }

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

    /// Decline's consequence for the responder: "Lose {stake}", with point units, or "Lose {stake} and the match"
    /// when the award would take the offerer to the match's target.
    static func declineConsequence(stake: Int, endsMatch: Bool) -> String {
        let points = BoardText.points(stake)
        return endsMatch ? String(localized: "Lose \(points) and the match") : String(localized: "Lose \(points)")
    }

    /// The caption after a take, until the next move: "You took {stake}" or "{side} took {stake}".
    static func took(_ taker: PieceColor, stake: Int, seat: PieceColor) -> String {
        guard taker == seat else { return BoardText.took(taker, stake: stake) }
        return String(localized: "You took \(stake)")
    }

    // MARK: Automatic double

    static var automaticPrivate: String { String(localized: "Your choice is private") }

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
        case let .win(winner, .outOfTime) where winner != seat:
            return String(localized: "You ran out of time.")
        case .win(_, .checkmate), .win(_, .outOfTime), .draw:
            return BoardText.reason(result)
        }
    }

    // MARK: Next steps and More

    static var play: String { String(localized: "Play") }
    static var playAgain: String { String(localized: "Play again") }
    static var home: String { String(localized: "Home") }
    static var nextGame: String { String(localized: "Next game") }
    static var leaveMatch: String { String(localized: "Leave match") }
    /// Under Leave match in More's This match section.
    static var leaveMatchDescription: String { String(localized: "Asks first. You lose the match.") }
    /// More's Settings row, not a switch: its value and description.
    static var automaticAlwaysOn: String { String(localized: "Always on") }
    static var automaticAlwaysOnDescription: String { String(localized: "Always on in online games.") }

    // MARK: Match

    /// The target choice's group label and option labels with point units, in the schema's order (online-game#C59).
    static var firstTo: String { String(localized: "First to") }
    static func targetOption(_ target: OnlineTarget) -> String {
        BoardText.points(target.rawValue)
    }

    /// The board's title while waiting and on the board: "Match to {target}".
    static func matchTitle(target: Int) -> String {
        String(localized: "Match to \(target)")
    }

    /// The title as screen readers announce it, with point units: "Match to {target} points" (online-game#C42, C63).
    static func matchTitleSpoken(target: Int) -> String {
        let points = BoardText.points(target)
        return String(localized: "Match to \(points)")
    }

    /// The match result's headline at match over: by reaching the target, or by concession (online-game#C48).
    static func matchResult(_ result: OnlineMatch.Result, seat: PieceColor) -> String {
        switch result {
        case .targetReached(let winner):
            guard let winner else { return String(localized: "Match drawn") }
            return winner == seat ? String(localized: "You won the match") : String(localized: "You lost the match")
        case .concession(let winner):
            return winner == seat ? String(localized: "You won by concession") : String(localized: "You conceded the match")
        }
    }

    /// The waiting screen's headline, and Resume's status while a seat waits.
    static var waitingForAnOpponent: String { String(localized: "Waiting for an opponent") }

    /// The waiting screen's explanation of how long the search continues.
    static var waitingExplanation: String {
        String(localized: "We’ll keep looking for up to 24 hours, even if you leave.")
    }

    /// The headline between games once your Next game is confirmed.
    static var waitingForOpponent: String { String(localized: "Waiting for your opponent") }

    /// A Player's readiness between games, by captured name.
    static func readiness(for player: String, isReady: Bool) -> String {
        if isReady { return String(localized: "\(player) ready") }
        return String(localized: "\(player) not ready")
    }

    /// Leave match's confirmation: its question and consequence; the eyebrow and action are Leave match.
    static var confirmLeaveMatchQuestion: String { String(localized: "Leave this match?") }
    static var confirmLeaveMatchConsequence: String {
        String(localized: "You will lose the match. No points are awarded for an unfinished game.")
    }

    // MARK: Draw offer

    static var offerDrawAction: String { String(localized: "Offer draw") }
    /// Offer draw's label, paused, on the offerer's phone while their offer is open.
    static var drawOfferOpen: String { String(localized: "Draw offered") }
    static var acceptDrawAction: String { String(localized: "Accept draw") }
    static var declineDrawAction: String { String(localized: "Decline draw") }

    /// Who offered the draw: the recipient's headline.
    static func drawOffered(offerer: PieceColor) -> String {
        let side = BoardText.side(offerer)
        return String(localized: "\(side) offered a draw.")
    }

    /// The recipient's line under the offer, on the opponent's turn and on their own.
    static var drawOfferedHintTheirTurn: String { String(localized: "Answer now, or wait for your move.") }
    static var drawOfferedHintYourTurn: String { String(localized: "Or play on: a move or a double declines it.") }
    /// The end of a new offer's announcement.
    static var playingOnDeclines: String { String(localized: "A move or a double also declines it.") }
    /// Under the promotion headline while the opponent's offer is open.
    static var promotionDeclinesDraw: String { String(localized: "Choosing a piece declines the draw.") }

    /// The offerer's caption while their offer is open, before and after they move.
    static var youOfferedDraw: String { String(localized: "You offered a draw") }
    /// The offerer's line under it before they move, and after.
    static func youOfferedDrawHint(responder: PieceColor) -> String {
        let side = BoardText.side(responder)
        return String(localized: "It stands until \(side) answers or moves.")
    }
    static func youOfferedDrawHintMoved(responder: PieceColor) -> String {
        let side = BoardText.side(responder)
        return String(localized: "If \(side) moves instead, that declines it.")
    }

    /// Accept draw's consequence as a new offer's announcement reads it: "2 points each", "half a point each".
    static func halfEach(stake: Int) -> String {
        let half = BoardText.halfOf(stake, spoken: true)
        return String(localized: "\(half) each")
    }
    /// Decline draw's consequence.
    static var playOn: String { String(localized: "Play on") }

    /// The offerer's caption once their offer is declined, until they next move, and the line under it until they can
    /// offer again.
    static var drawDeclined: String { String(localized: "Draw declined.") }
    static var drawDeclinedHint: String { String(localized: "You can offer again on your next turn.") }

    // MARK: Clocks

    /// A Clock's time as its strip shows it: minutes, then seconds as two digits.
    static func clock(seconds: Int) -> String {
        "\(seconds / 60):" + (seconds % 60 < 10 ? "0" : "") + "\(seconds % 60)"
    }

    /// A Clock as screen readers read it: "Your clock, 8 minutes 42 seconds left", or the opponent's by colour. A part
    /// that is zero is left out, and no time at all is "0 seconds".
    static func clockSpoken(on side: PieceColor, seat: PieceColor, seconds: Int) -> String {
        let minutes = seconds / 60, rest = seconds % 60
        var parts: [String] = []
        if minutes > 0 { parts.append(minutes == 1 ? String(localized: "1 minute") : String(localized: "\(minutes) minutes")) }
        if rest > 0 || minutes == 0 {
            parts.append(rest == 1 ? String(localized: "1 second") : String(localized: "\(rest) seconds"))
        }
        let time = parts.joined(separator: " ")
        if side == seat { return String(localized: "Your clock, \(time) left") }
        let side = BoardText.side(side)
        return String(localized: "\(side)'s clock, \(time) left")
    }

    static var oneMinuteLeft: String { String(localized: "1 minute left on your clock.") }
    static var clocksStart: String { String(localized: "Clocks start after your first move") }
    static var yourClockStillRunning: String { String(localized: "Your clock is still running.") }
    static var resultWhenReconnected: String { String(localized: "The result comes when you reconnect.") }
    /// Resume's status in place of Your move, while your Clock runs.
    static var yourMoveClockRunning: String { String(localized: "Your move, and your clock is running.") }

    // MARK: Looking back

    static var previousMove: String { String(localized: "Previous move") }
    static var nextMove: String { String(localized: "Next move") }

    /// The last move of the position a step reaches, for screen readers: "White knight, g1 to f3."
    static func moveShown(_ move: OnlineGame.PlayedMove) -> String {
        let piece = BoardText.pieceName(move.piece), from = move.from.coordinate, to = move.to.coordinate
        return String(localized: "\(piece), \(from) to \(to).")
    }

    static var latestPosition: String { String(localized: "Latest position.") }
    static var openingPosition: String { String(localized: "Opening position.") }

    /// The end of the board's summary: "Last move: White knight, g1 to f3."
    static func lastMove(_ move: OnlineGame.PlayedMove) -> String {
        let piece = BoardText.pieceName(move.piece), from = move.from.coordinate, to = move.to.coordinate
        return String(localized: "Last move: \(piece), \(from) to \(to).")
    }

    static var goToLatest: String { String(localized: "Go to latest position") }

    // MARK: Connection

    static var lastConfirmed: String { String(localized: "Last confirmed position") }
    static var checking: String { String(localized: "Checking game…") }
    static var disconnected: String { String(localized: "Couldn’t confirm the latest game state.") }
    static var checkingAction: String { String(localized: "Checking your action…") }
    static var rejectedAction: String { String(localized: "Action not applied.") }
}
