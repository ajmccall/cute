import CoreGraphics

/// The board's squares as they are drawn, each `side` points wide, from the top left corner of the top left one.
nonisolated struct SquareGrid: Equatable, Sendable {
    /// The side whose pieces sit at the bottom.
    let sideAtBottom: PieceColor
    let side: CGFloat

    /// Rows top to bottom, each left to right.
    var rows: [[Square]] {
        let ranks: [Int] = sideAtBottom == .white ? Array((0..<8).reversed()) : Array(0..<8)
        let files: [Int] = sideAtBottom == .white ? Array(0..<8) : Array((0..<8).reversed())
        return ranks.map { rank in files.map { Square(file: $0, rank: rank)! } }
    }

    /// The square this point falls on; nil off the board.
    func square(at point: CGPoint) -> Square? {
        let column = Int((point.x / side).rounded(.down)), row = Int((point.y / side).rounded(.down))
        guard (0..<8).contains(column), (0..<8).contains(row) else { return nil }
        return rows[row][column]
    }

    func centre(of square: Square) -> CGPoint {
        let column = sideAtBottom == .white ? square.file : 7 - square.file
        let row = sideAtBottom == .white ? 7 - square.rank : square.rank
        return CGPoint(x: (CGFloat(column) + 0.5) * side, y: (CGFloat(row) + 0.5) * side)
    }
}

/// A piece in mid-drag, with the finger where it is among the board's squares (docs/schema/online-game.md, Dragging a
/// piece). The square under the finger counts, wherever the piece is drawn.
nonisolated struct PieceDrag: Equatable, Sendable {
    let from: Square
    let piece: Piece
    var finger: CGPoint

    /// What comes of letting go of the piece.
    enum Outcome: Equatable, Sendable {
        case move(Square)
        /// Back on its own square, still selected.
        case staySelected
        /// Back on its own square, with the selection cleared.
        case cancelled
    }

    /// The square to mark: the one under the finger, only while letting go there would make a move.
    func destination(on grid: SquareGrid, legal: Set<Square>) -> Square? {
        grid.square(at: finger).flatMap { legal.contains($0) ? $0 : nil }
    }

    func outcome(on grid: SquareGrid, legal: Set<Square>) -> Outcome {
        if let destination = destination(on: grid, legal: legal) { return .move(destination) }
        return grid.square(at: finger) == from ? .staySelected : .cancelled
    }

    /// Where the lifted piece is drawn: clear of the finger, one square above it.
    func centre(on grid: SquareGrid) -> CGPoint {
        CGPoint(x: finger.x, y: finger.y - grid.side)
    }
}
