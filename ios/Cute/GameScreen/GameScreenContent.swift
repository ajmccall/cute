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
    /// The whole band as screen readers read it, halves in words.
    var spoken: String
}

/// One answer button: its label and, under it, what choosing it does.
nonisolated struct AnswerContent: Equatable, Sendable {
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

    let stake: Int
    let place: Place
    let state: State
    /// The cube's screen-reader label.
    let label: String
}
