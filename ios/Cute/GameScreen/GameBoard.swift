import SwiftUI

/// The chessboard in its ink frame (components/Board), full width: a 6 ink edge, a 2 ink rule inside, the squares with
/// their coordinates, pieces and marks, hinge marks at the middle of each side, the locked wash, and what sits on the
/// board: an offered cube in the centre and the promotion choice over its file.
///
/// Screen readers get the board's summary of the position first, then one element per square.
struct GameBoard: View {
    struct Promotion {
        let target: Square
        let color: PieceColor
        let choose: (PieceKind) -> Void
    }

    let position: Position
    let sideAtBottom: PieceColor
    let selection: Square?
    let destinations: Set<Square>
    let checked: Square?
    /// Where a move that hasn't been confirmed goes, marked as not confirmed (online only).
    var notConfirmed: Square? = nil
    let locked: Bool
    let summary: String
    let centreCube: CubeDisplay?
    /// Does what the cube asks; true when it was done.
    var performCube: (CubeAction) -> Bool = { _ in false }
    let promotion: Promotion?
    /// Whether squares take taps now; false while something sits over the board.
    let interactive: Bool
    let tap: (Square) -> Void

    /// The ink outside the squares: the frame's edge and the board's inner rule.
    static let inset = Theme.frameEdge + Theme.ruleStrong

    /// Rows top to bottom, each left to right, for the side whose pieces sit at the bottom.
    private var rows: [[Square]] {
        let ranks: [Int] = sideAtBottom == .white ? Array((0..<8).reversed()) : Array(0..<8)
        let files: [Int] = sideAtBottom == .white ? Array(0..<8) : Array((0..<8).reversed())
        return ranks.map { rank in files.map { Square(file: $0, rank: rank)! } }
    }

    var body: some View {
        GeometryReader { proxy in
            let width = proxy.size.width
            let square = (width - 2 * Self.inset) / 8
            ZStack(alignment: .topLeading) {
                // The frame carries the board's summary, read before the squares.
                Rectangle()
                    .fill(Theme.ink)
                    .accessibilityElement()
                    .accessibilityLabel(summary)
                    .accessibilityIdentifier("boardSummary")
                    .accessibilitySortPriority(2)
                hinges(width: width)
                squares(side: square)
                    .offset(x: Self.inset, y: Self.inset)
                    .allowsHitTesting(interactive)
                if locked {
                    Theme.boardDim
                        .frame(width: width - 2 * Theme.frameEdge, height: width - 2 * Theme.frameEdge)
                        .offset(x: Theme.frameEdge, y: Theme.frameEdge)
                        .allowsHitTesting(false)
                        .accessibilityHidden(true)
                        .transition(.opacity.animation(.linear(duration: 0.15)))
                }
                if let centreCube {
                    CubeControl(cube: centreCube, size: Theme.cubeCentre, perform: performCube)
                        .accessibilitySortPriority(1)
                        .position(x: width / 2, y: width / 2)
                }
                if let promotion {
                    picker(promotion, square: square)
                        .accessibilitySortPriority(1.5)
                }
            }
            .frame(width: width, height: width)
        }
        .aspectRatio(1, contentMode: .fit)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("board")
    }

    private func hinges(width: CGFloat) -> some View {
        ZStack(alignment: .topLeading) {
            Theme.frameHinge.frame(width: Theme.frameEdge, height: 2)
                .offset(x: 0, y: width / 2 - 1)
            Theme.frameHinge.frame(width: Theme.frameEdge, height: 2)
                .offset(x: width - Theme.frameEdge, y: width / 2 - 1)
        }
        .accessibilityHidden(true)
    }

    private func squares(side: CGFloat) -> some View {
        VStack(spacing: 0) {
            ForEach(Array(rows.enumerated()), id: \.offset) { rowIndex, row in
                HStack(spacing: 0) {
                    ForEach(Array(row.enumerated()), id: \.element) { columnIndex, square in
                        SquareCell(
                            square: square, piece: position[square], side: side,
                            isSelected: selection == square, isDestination: destinations.contains(square),
                            isChecked: checked == square, isNotConfirmed: notConfirmed == square,
                            rankLabel: columnIndex == 0 ? "\(square.rank + 1)" : nil,
                            fileLabel: rowIndex == 7 ? String(square.coordinate.prefix(1)) : nil
                        ) {
                            tap(square)
                        }
                    }
                }
            }
        }
    }

    /// The choice of piece, one square wide and four tall from the promotion square, over its file.
    private func picker(_ promotion: Promotion, square: CGFloat) -> some View {
        let column = CGFloat(sideAtBottom == .white ? promotion.target.file : 7 - promotion.target.file)
        let row = sideAtBottom == .white ? 7 - promotion.target.rank : promotion.target.rank
        // Down from the top edge, or up from the bottom edge, so the choice nearest the square is the queen.
        let fromTop = row < 4
        let kinds = fromTop ? PieceKind.promotionChoices : PieceKind.promotionChoices.reversed()
        let top = CGFloat(fromTop ? row : row - 3)
        return VStack(spacing: 0) {
            ForEach(Array(kinds.enumerated()), id: \.element) { index, kind in
                Button {
                    promotion.choose(kind)
                } label: {
                    Image(PieceImage.name(Piece(color: promotion.color, kind: kind)))
                        .resizable()
                        .frame(width: square * 0.88, height: square * 0.88)
                        .frame(width: square, height: square)
                        .background(Theme.white)
                        .contentShape(Rectangle())
                }
                .buttonStyle(PressedWash())
                .accessibilityLabel(BoardText.promotionChoice(kind))
                if index < 3 {
                    Theme.ink.opacity(0.2).frame(width: square, height: 1)
                }
            }
        }
        .padding(Theme.ruleStrong)
        .background(Theme.white)
        .overlay(Rectangle().strokeBorder(Theme.ink, lineWidth: Theme.ruleStrong))
        .offset(x: Self.inset + column * square - Theme.ruleStrong, y: Self.inset + top * square - Theme.ruleStrong)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("promotion")
    }
}

/// One square: its colour, any piece, and its marks, all in ink, never colour alone.
private struct SquareCell: View {
    let square: Square
    let piece: Piece?
    let side: CGFloat
    let isSelected: Bool
    let isDestination: Bool
    let isChecked: Bool
    let isNotConfirmed: Bool
    let rankLabel: String?
    let fileLabel: String?
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            ZStack {
                Rectangle().fill(square.isLight ? Theme.boardLight : Theme.boardDark)
                if isChecked { CheckHatch() }
                if let piece {
                    Image(PieceImage.name(piece))
                        .resizable()
                        .frame(width: side * 0.9, height: side * 0.9)
                }
                if isSelected {
                    Rectangle().strokeBorder(Theme.ink, lineWidth: 3)
                }
                if isNotConfirmed {
                    // Board marks: a 2 dashed ink square, inset 3.
                    Rectangle().strokeBorder(Theme.ink, style: StrokeStyle(lineWidth: Theme.ruleStrong, dash: [4, 3]))
                        .padding(3)
                }
                if isDestination {
                    if piece == nil {
                        Circle().fill(Theme.ink.opacity(0.55))
                            .frame(width: side * 0.28, height: side * 0.28)
                    } else {
                        Circle().strokeBorder(Theme.ink.opacity(0.55), lineWidth: 3)
                            .padding(side * 0.05)
                    }
                }
                coordinates
            }
            .frame(width: side, height: side)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressedWash(enabled: false))
        .accessibilityLabel(Text(BoardText.squareLabel(square, occupant: piece)))
        .accessibilityValue(accessibilityState)
        .accessibilityIdentifier("square-\(square.coordinate)")
    }

    /// Ranks top-left of the left column, files bottom-right of the bottom row, in ink.
    @ViewBuilder
    private var coordinates: some View {
        let style = TypeStyle(.mono, max(9, (side / 4.25).rounded()), 1, 600, .caption2, scales: false)
        ZStack {
            if let rankLabel {
                FixedText(text: rankLabel, style: style, colour: Theme.ink)
                    .padding(.top, 2).padding(.leading, 3)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            }
            if let fileLabel {
                FixedText(text: fileLabel, style: style, colour: Theme.ink)
                    .padding(.bottom, 2).padding(.trailing, 3)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
            }
        }
        .accessibilityHidden(true)
    }

    private var accessibilityState: Text {
        if isSelected { return Text("Selected") }
        if isDestination { return Text("Legal destination") }
        if isChecked { return Text(BoardText.inCheck) }
        if isNotConfirmed { return Text("Not confirmed") }
        return Text(verbatim: "")
    }
}

/// The checked king's square: hatched at 135°, 2 lines of ink at 45% every 7, inside a 2 ink rule.
private struct CheckHatch: View {
    var body: some View {
        Canvas { context, size in
            let spacing: CGFloat = 7 * 2.squareRoot()
            var path = Path()
            var x = -size.height
            while x < size.width {
                path.move(to: CGPoint(x: x, y: size.height))
                path.addLine(to: CGPoint(x: x + size.height, y: 0))
                x += spacing
            }
            context.stroke(path, with: .color(Theme.ink.opacity(0.45)), lineWidth: 2)
        }
        .clipped()
        .overlay(Rectangle().strokeBorder(Theme.ink, lineWidth: Theme.ruleStrong))
    }
}

/// A plain button that shows no pressed state on the board's squares, or a faint ink wash on the promotion choices.
struct PressedWash: ButtonStyle {
    var enabled = true

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .overlay(enabled && configuration.isPressed ? Theme.ink.opacity(0.08) : .clear)
    }
}

/// The design's piece artwork, by colour and kind (assets/Pieces).
enum PieceImage {
    static func name(_ piece: Piece) -> String {
        "\(piece.color.rawValue)-\(piece.kind.rawValue)"
    }
}
