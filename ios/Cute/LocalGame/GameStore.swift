import Foundation

/// The one current game a device keeps: its committed position, any result, the doubling cube and each colour's
/// captures, saved together with the match score so a game's result and its award are written in one save.
nonisolated struct SavedGame: Equatable, Sendable {
    /// The stake and voluntary offer right, saved as one part of the current game.
    struct Cube: Equatable, Sendable {
        static let maximumStake = 64
        static let stakes: Set<Int> = [1, 2, 4, 8, 16, 32, maximumStake]

        /// Nil only in a game finished before the cube.
        var stake: Int? = 1
        /// The last taker alone may offer next; nil before the first take.
        var nextDoubler: PieceColor? = nil
        /// The side to move has offered and is waiting for the other side.
        var doublePending = false

        func sideToMoveMayOffer(_ sideToMove: PieceColor) -> Bool {
            guard let stake else { return false }
            return stake < Self.maximumStake && (nextDoubler == nil || nextDoubler == sideToMove)
        }

        func hasValidStakeAndRight(requireTaker: Bool) -> Bool {
            guard let stake, Self.stakes.contains(stake) else { return false }
            return requireTaker ? ((stake == 1) == (nextDoubler == nil)) : (stake != 1 || nextDoubler == nil)
        }
    }

    var position: Position
    var result: GameResult?
    var cube: Cube = Cube()
    /// White's and Black's totals in this match, including this game's award once it has finished.
    var matchScore: MatchScore = .zero
    /// The opponent's pieces each colour has captured in this game, saved with the move that captured each.
    var captures: Captures = .empty

    var openingMilestoneUsed = false
    var endgameMilestoneUsed = false
    var automaticPending = false
    var firstAutomaticAnswer: Bool? = nil

    /// The first game of a new match: the opening position at one point, at no points each and nothing captured.
    static let opening = SavedGame(position: .opening, result: nil)

    /// What the game awards once finished: nothing while it is played, or for a game finished before the cube.
    var award: PointAward? {
        guard let stake = cube.stake else { return nil }
        return switch result {
        case let .win(winner, _): .win(winner, stake)
        case .draw: .split(stake)
        case nil: nil
        }
    }

    /// The game ended with this result, and its award added to the match score, as one change.
    func ending(with result: GameResult) -> SavedGame {
        var ended = self
        ended.result = result
        ended.cube.doublePending = false
        if let award = ended.award { ended.matchScore = matchScore.adding(award) }
        return ended
    }

    /// Whether the side to move is entitled to offer a double: below the maximum stake, and either before
    /// the first take or as the side that took the last double.
    var sideToMoveMayOffer: Bool {
        cube.sideToMoveMayOffer(position.sideToMove)
    }
}

/// Keeps the current game. Errors mean the game couldn't be read or the change wasn't saved.
protocol GameStore {
    /// The saved game, or nil when none has been saved yet.
    func load() throws -> SavedGame?
    func save(_ game: SavedGame) throws
}

/// The current game as a small JSON file, replaced atomically on each save.
nonisolated struct FileGameStore: GameStore {
    let fileURL: URL

    func load() throws -> SavedGame? {
        let data: Data
        do {
            data = try Data(contentsOf: fileURL)
        } catch CocoaError.fileReadNoSuchFile {
            return nil
        }
        return try JSONDecoder().decode(SavedGame.self, from: data)
    }

    func save(_ game: SavedGame) throws {
        try FileManager.default.createDirectory(
            at: fileURL.deletingLastPathComponent(), withIntermediateDirectories: true)
        try JSONEncoder().encode(game).write(to: fileURL, options: .atomic)
    }
}
