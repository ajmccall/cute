import CoreGraphics
import Testing
@testable import Cute

/// A piece in mid-drag (online-game#C74 to online-game#C76): which square the finger is over, which square is marked,
/// where the piece is drawn, and what letting go does. A UI test can't look at the screen while a finger is down.
@Suite struct PieceDragTests {
    /// Squares 40 points wide, from (0, 0) at the top left to (320, 320).
    private static let white = SquareGrid(sideAtBottom: .white, side: 40)
    private static let black = SquareGrid(sideAtBottom: .black, side: 40)

    /// The pawn on e2 with its legal destinations, and the finger here.
    private func pawn(at finger: CGPoint) -> PieceDrag {
        PieceDrag(from: Square("e2")!, piece: Piece(color: .white, kind: .pawn), finger: finger)
    }
    private let legal: Set<Square> = [Square("e3")!, Square("e4")!]

    @Test(arguments: [
        (CGPoint(x: 180, y: 180), "e4", "d5"),
        // The corners, and either side of the line between two squares.
        (CGPoint(x: 0, y: 0), "a8", "h1"),
        (CGPoint(x: 319.9, y: 319.9), "h1", "a8"),
        (CGPoint(x: 159.9, y: 160), "d4", "e5"),
        (CGPoint(x: 160, y: 159.9), "e5", "d4"),
        // Off the squares on each side.
        (CGPoint(x: -0.1, y: 180), nil, nil),
        (CGPoint(x: 320, y: 180), nil, nil),
        (CGPoint(x: 180, y: -0.1), nil, nil),
        (CGPoint(x: 180, y: 320), nil, nil),
    ])
    func aPointFallsOnTheSquareDrawnThere(point: CGPoint, whiteAtBottom: String?, blackAtBottom: String?) {
        #expect(Self.white.square(at: point)?.coordinate == whiteAtBottom)
        #expect(Self.black.square(at: point)?.coordinate == blackAtBottom)
    }

    @Test func aSquaresCentreIsInTheMiddleOfWhereItIsDrawn() {
        #expect(Self.white.centre(of: Square("e2")!) == CGPoint(x: 180, y: 260))
        #expect(Self.black.centre(of: Square("e2")!) == CGPoint(x: 140, y: 60))
    }

    @Test(arguments: [
        (CGPoint(x: 180, y: 180), "e4"),
        // Under the enlarged piece, which is drawn over e4, is not under the finger.
        (CGPoint(x: 180, y: 220), "e3"),
        // Its own square, an illegal one, and off the board.
        (CGPoint(x: 180, y: 260), nil),
        (CGPoint(x: 140, y: 180), nil),
        (CGPoint(x: 180, y: 400), nil),
    ])
    func onlyALegalDestinationUnderTheFingerIsMarked(finger: CGPoint, marked: String?) {
        #expect(pawn(at: finger).destination(on: Self.white, legal: legal)?.coordinate == marked)
    }

    @Test func thePieceIsDrawnOneSquareAboveTheFinger() {
        #expect(pawn(at: CGPoint(x: 175, y: 190)).centre(on: Self.white) == CGPoint(x: 175, y: 150))
    }

    @Test(arguments: [
        (CGPoint(x: 180, y: 180), PieceDrag.Outcome.move(Square("e4")!)),
        (CGPoint(x: 199, y: 279), .staySelected),
        (CGPoint(x: 180, y: 140), .cancelled),
        (CGPoint(x: 140, y: 260), .cancelled),
        (CGPoint(x: 180, y: 330), .cancelled),
    ])
    func lettingGoMovesToALegalDestinationStaysSelectedOnItsOwnSquareAndGoesBackElsewhere(
        finger: CGPoint, outcome: PieceDrag.Outcome) {
        #expect(pawn(at: finger).outcome(on: Self.white, legal: legal) == outcome)
    }

    /// The board can stop being playable with the piece still in the air: nothing is legal any more.
    @Test func withNothingLegalLettingGoAnywhereElseGoesBack() {
        #expect(pawn(at: CGPoint(x: 180, y: 180)).outcome(on: Self.white, legal: []) == .cancelled)
    }
}
