/// How a finished game ended.
nonisolated enum GameResult: Equatable, Sendable {
    case win(PieceColor, WinReason)
    case draw(DrawReason)
}

nonisolated enum WinReason: String, Codable, Sendable {
    case checkmate, resignation, doubleDeclined, automaticDouble
    /// The loser's Clock reached zero, in an online game only.
    case outOfTime
}

nonisolated enum DrawReason: String, Codable, Sendable {
    case stalemate, insufficientMaterial, agreement, automaticDouble
}

/// The points a finished game awards for its stake.
nonisolated enum PointAward: Equatable, Sendable {
    /// The winner earns the whole stake.
    case win(PieceColor, Int)
    /// A draw: each player earns half of this stake.
    case split(Int)
}
