import CoreGraphics
import Foundation

/// How taps on the cube are read (docs/design/handoff.md, Motion and feedback, Input timing): two taps make a
/// double-tap when the second ends within 360 ms of the first; a single tap does nothing. A touch that moves 6 points
/// is a drag, not a tap.
nonisolated struct CubeTouches {
    static let doubleTapInterval: TimeInterval = 0.36
    static let dragDistance: CGFloat = 6

    /// When the last tap ended, while it waits for a second.
    private var lastTap: Date?

    /// A tap ended: true when it completes a double-tap. A third tap starts a new pair.
    mutating func tapEnded(at time: Date) -> Bool {
        if let lastTap, time.timeIntervalSince(lastTap) <= Self.doubleTapInterval + 1e-9 {
            self.lastTap = nil
            return true
        }
        lastTap = time
        return false
    }

    /// Forgets a waiting tap, as a drag or a change of what the cube does must.
    mutating func reset() {
        lastTap = nil
    }
}

/// Where a drag of the cube may be let go to act: the board's frame and each colour's strip, in one coordinate space.
nonisolated struct CubeTargets: Equatable, Sendable {
    /// How far outside a strip's edge a drag let go still counts as on it.
    static let stripReach: CGFloat = 24

    var board: CGRect = .null
    var strips: [PieceColor: CGRect] = [:]

    /// Whether the point is inside the board's frame.
    func isOverBoard(_ point: CGPoint) -> Bool {
        !board.isNull && Self.contains(board, point)
    }

    /// Whether the point is on this colour's strip or within reach of its edge.
    func isOnStrip(_ side: PieceColor, _ point: CGPoint) -> Bool {
        guard let strip = strips[side], !strip.isNull else { return false }
        return Self.contains(strip.insetBy(dx: -Self.stripReach, dy: -Self.stripReach), point)
    }

    /// Edges included.
    private static func contains(_ rect: CGRect, _ point: CGPoint) -> Bool {
        point.x >= rect.minX && point.x <= rect.maxX && point.y >= rect.minY && point.y <= rect.maxY
    }
}

extension CubeDisplay.Control {
    /// What a double-tap on the cube does: doubles while live on its player's move, takes while answering.
    nonisolated var doubleTap: CubeAction? {
        switch self {
        case .none: nil
        case .double: .double
        case .answer: .take
        }
    }

    /// What letting go of a drag of the cube at this point does; nil when the cube goes back to its place.
    nonisolated func drop(at point: CGPoint, on targets: CubeTargets) -> CubeAction? {
        switch self {
        case .none:
            return nil
        case .double:
            return targets.isOverBoard(point) ? .double : nil
        case let .answer(responder, offerer):
            if targets.isOnStrip(responder, point) { return .take }
            if targets.isOnStrip(offerer, point) { return .decline }
            return nil
        }
    }
}
