import Foundation

/// What the band above the board says (docs/design GameScreen): an eyebrow, the headline, and a caption or reason line
/// when needed. Either mode derives it from its game; the band draws it.
nonisolated struct BandAboveContent: Equatable, Sendable {
    var eyebrow: String?
    /// The signal square before the eyebrow, while a question waits for the player it names.
    var signal = false
    var headline: String
    /// A short caption in the label style under the headline, such as "Check".
    var caption: String?
    /// A reason line under the headline, such as "Checkmate. Black reaches 13 of 15."
    var reason: String?
    /// A caption in the label style under the reason line, such as the Players' readiness between online games.
    var note: String?
    /// The whole band as screen readers read it, halves in words.
    var spoken: String
}

/// A confirmation over the board (local-game#C33's dialogs, and the online board's): its eyebrow, the question, what
/// confirming does, the action's label and the way back.
nonisolated struct ConfirmationContent: Equatable, Sendable {
    let eyebrow: String
    let question: String
    let consequence: String
    /// The consequence as screen readers read it, halves in words.
    let spokenConsequence: String
    let action: String
    let wayBack: String

    @MainActor init(eyebrow: String, question: String, consequence: String, spokenConsequence: String? = nil,
                    action: String, wayBack: String? = nil) {
        self.eyebrow = eyebrow
        self.question = question
        self.consequence = consequence
        self.spokenConsequence = spokenConsequence ?? consequence
        self.action = action
        self.wayBack = wayBack ?? BoardText.keepPlaying
    }
}

extension ConfirmationContent {
    /// Resign's confirmation over the board, in both modes (local-game#C33, online-game#C46): the consequence says
    /// "and the match" when the stake would take the winner, with their total, to the match's target.
    @MainActor static func resignation(by loser: PieceColor, stake: Int, winnerTotal: Points,
                                       target: Points) -> ConfirmationContent {
        let endsMatch = Points.awardEndsMatch(total: winnerTotal, stake: stake, target: target)
        return ConfirmationContent(
            eyebrow: BoardText.resignEyebrow, question: BoardText.confirmResign(loser),
            consequence: BoardText.resignConsequence(winner: loser.opponent, stake: stake, endsMatch: endsMatch),
            action: BoardText.resignEyebrow)
    }
}

/// One answer button: its label and, under it, what choosing it does.
nonisolated struct AnswerContent: Hashable, Sendable {
    let label: String
    let consequence: String
    /// The consequence as screen readers read it, halves in words.
    let spokenConsequence: String

    init(label: String, consequence: String, spokenConsequence: String? = nil) {
        self.label = label
        self.consequence = consequence
        self.spokenConsequence = spokenConsequence ?? consequence
    }
}

/// A Player's Clock as their strip shows it online (components/Clock): the time, how it is marked, and its
/// screen-reader label. The mark says whose turn it is, in place of a turn tag.
nonisolated struct ClockContent: Equatable, Sendable {
    enum Look: Equatable, Sendable {
        /// It is this Player's turn and their time is running.
        case filled
        /// It is this Player's turn, but their time is stopped.
        case outlined
        /// It isn't this Player's turn, or the game is over.
        case plain
    }

    let time: String
    let look: Look
    let label: String
}

/// The doubling cube as the board shows it: its stake, where it sits and its state (local-game Data).
nonisolated struct CubeDisplay: Equatable, Sendable {
    enum Place: Equatable, Sendable {
        /// At the end of a colour's strip.
        case strip(PieceColor)
        /// In the centre of the board, offered at the next stake.
        case centre
    }

    enum State: Equatable, Sendable {
        /// Flat, with a solid border: nobody can act on it now.
        case held
        /// On a raised edge: its player may double now.
        case live
        /// Dashed, in the centre: an offer waits.
        case offered
        /// Ringed: an automatic double is being decided.
        case automatic
    }

    /// What the cube lets the player holding the phone do with it now (local-game, The cube as the control).
    enum Control: Equatable, Sendable {
        /// Nothing: every gesture and activation leaves it where it is.
        case none
        /// Live on its player's move: a double-tap, or a drag let go over the board, doubles.
        case double
        /// Offered, live for the responder: a double-tap, or a drag let go on the responder's strip, takes; a drag
        /// let go on the offerer's strip declines.
        case answer(responder: PieceColor, offerer: PieceColor)
    }

    let stake: Int
    let place: Place
    let state: State
    /// The cube's screen-reader label.
    let label: String
    var control: Control = .none

    /// The cube paused, like the game actions, while a confirmation is open over the board.
    func paused(_ paused: Bool) -> CubeDisplay {
        guard paused else { return self }
        var cube = self
        cube.control = .none
        return cube
    }

    /// The screen-reader actions, in order: Offer double while live on its player's move, Take and Decline while
    /// answering.
    var actions: [CubeAction] {
        switch control {
        case .none: []
        case .double: [.double]
        case .answer: [.take, .decline]
        }
    }

    /// What activating the cube does, the same as a double-tap: offer while live, take while answering.
    var activation: CubeAction? { actions.first }

    /// The screen-reader hint while the cube can be used.
    @MainActor var hint: String? {
        switch control {
        case .none: nil
        case .double: BoardText.cubeHint(nextStake: stake * 2)
        case let .answer(_, offerer): BoardText.cubeAnswerHint(offerer: offerer)
        }
    }
}

/// What the cube does when a gesture or a screen-reader action on it acts.
nonisolated enum CubeAction: Equatable, Sendable {
    case double, take, decline

    /// The screen-reader action's name.
    var name: String {
        switch self {
        case .double: String(localized: "Offer double")
        case .take: String(localized: "Take")
        case .decline: String(localized: "Decline")
        }
    }
}
