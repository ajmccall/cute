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

    /// An action screen readers find on the board's summary.
    struct SummaryAction {
        let label: String
        let perform: () -> Void
    }

    /// Dragging a piece (online-game#C74): which pieces can be lifted, and what a drag asks the game to do.
    struct Dragging {
        /// The squares with a piece that can move now; none while the player can't move. None lifts while the squares
        /// don't take touches.
        let movable: Set<Square>
        /// The selected piece's legal destinations at this moment, which can be newer than those drawn.
        let destinations: () -> Set<Square>
        let select: (Square) -> Void
        let move: (Square) -> Void
        let clearSelection: () -> Void
    }

    let position: Position
    let sideAtBottom: PieceColor
    let selection: Square?
    let destinations: Set<Square>
    let checked: Square?
    /// Where a move that hasn't been confirmed goes, marked as not confirmed (online only).
    var notConfirmed: Square? = nil
    /// The two squares of the last move (online only).
    var lastMove: [Square] = []
    /// The pieces the last step through the moves slides to their squares (online only).
    var slide: PieceSlide? = nil
    /// While the board looks back at an earlier position (online only) its squares take no taps: a tap on them is the
    /// screen's, which goes to the latest position.
    var isLookingBack = false
    /// What screen readers can do from the board's summary (online only).
    var summaryAction: SummaryAction? = nil
    let locked: Bool
    let summary: String
    let centreCube: CubeDisplay?
    /// Does what the cube asks; true when it was done.
    var performCube: (CubeAction) -> Bool = { _ in false }
    let promotion: Promotion?
    /// Whether squares take touches now; false while something sits over the board.
    let interactive: Bool
    let tap: (Square) -> Void
    let dragging: Dragging

    /// The piece in the air under a finger, or on its way back to its square.
    @State private var drag: PieceDrag?
    @State private var isGoingBack = false
    /// The last step whose pieces have finished sliding.
    @State private var slid: Int?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    /// The step sliding now; with Reduce Motion the pieces are on their squares at once.
    private var sliding: PieceSlide? { slide?.step == slid || reduceMotion ? nil : slide }
    private var isDragging: Bool { drag != nil && !isGoingBack }
    private var movable: Set<Square> { interactive ? dragging.movable : [] }

    /// The ink outside the squares: the frame's edge and the board's inner rule.
    static let inset = Theme.frameEdge + Theme.ruleStrong

    var body: some View {
        GeometryReader { proxy in
            let width = proxy.size.width
            let square = (width - 2 * Self.inset) / 8
            let grid = SquareGrid(sideAtBottom: sideAtBottom, side: square)
            ZStack(alignment: .topLeading) {
                // The frame carries the board's summary, read before the squares.
                Rectangle()
                    .fill(Theme.ink)
                    .accessibilityElement()
                    .accessibilityLabel(summary)
                    .accessibilityActions {
                        if let summaryAction { Button(summaryAction.label, action: summaryAction.perform) }
                    }
                    .accessibilityIdentifier("boardSummary")
                    .accessibilitySortPriority(2)
                hinges(width: width)
                squares(on: grid)
                    .allowsHitTesting(!isLookingBack)
                    .contentShape(Rectangle())
                    .gesture(PieceDragGesture(grid: grid, occupied: Set(position.pieces.keys), movable: movable) {
                        dragged($0, on: grid)
                    })
                    .offset(x: Self.inset, y: Self.inset)
                    .allowsHitTesting(interactive)
                if let sliding {
                    SlidingPieces(slide: sliding, position: position, grid: grid) { slid = sliding.step }
                        .id(sliding.step)
                }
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
                if let drag { lifted(drag, on: grid) }
            }
            .frame(width: width, height: width)
        }
        .onChange(of: movable) { _, movable in
            if isDragging, let drag, !movable.contains(drag.from) { putBack(keepingSelection: false) }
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

    // MARK: Dragging a piece

    private func dragged(_ phase: PieceDragGesture.Phase, on grid: SquareGrid) {
        switch phase {
        case let .lifted(square, finger):
            guard movable.contains(square), let piece = position[square] else { return }
            dragging.select(square)
            isGoingBack = false
            drag = PieceDrag(from: square, piece: piece, finger: finger)
        case let .moved(finger):
            if isDragging { drag?.finger = finger }
        case let .letGo(finger):
            // Nothing to let go once the piece has been put back in mid-drag.
            guard isDragging, var drag else { return }
            drag.finger = finger
            switch drag.outcome(on: grid, legal: dragging.destinations()) {
            case let .move(square):
                self.drag = nil
                dragging.move(square)
            case .staySelected: putBack(keepingSelection: true)
            case .cancelled: putBack(keepingSelection: false)
            }
        case .cancelled:
            if isDragging { putBack(keepingSelection: false) }
        }
    }

    /// The lifted piece returns to its square, over 200 ms or at once with Reduce Motion, and nothing is played.
    private func putBack(keepingSelection: Bool) {
        if !keepingSelection { dragging.clearSelection() }
        guard !UIAccessibility.isReduceMotionEnabled else {
            drag = nil
            return
        }
        withAnimation(.easeInOut(duration: 0.2)) {
            isGoingBack = true
        } completion: {
            if isGoingBack { drag = nil }
            isGoingBack = false
        }
    }

    /// The piece in the air: twice its size, over everything on the board and the strips.
    private func lifted(_ drag: PieceDrag, on grid: SquareGrid) -> some View {
        let centre = isGoingBack ? grid.centre(of: drag.from) : drag.centre(on: grid)
        let size = grid.side * SquareCell.pieceSize * (isGoingBack ? 1 : 2)
        return Image(PieceImage.name(drag.piece))
            .resizable()
            .frame(width: size, height: size)
            .position(x: Self.inset + centre.x, y: Self.inset + centre.y)
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }

    private func squares(on grid: SquareGrid) -> some View {
        let underFinger = isDragging ? drag?.destination(on: grid, legal: destinations) : nil
        return VStack(spacing: 0) {
            ForEach(Array(grid.rows.enumerated()), id: \.offset) { rowIndex, row in
                HStack(spacing: 0) {
                    ForEach(Array(row.enumerated()), id: \.element) { columnIndex, square in
                        SquareCell(
                            square: square, piece: position[square], side: grid.side,
                            isInTheAir: drag?.from == square || sliding?.pieces.contains { $0.to == square } == true,
                            isSelected: selection == square, isUnderFinger: underFinger == square,
                            isDestination: destinations.contains(square), isLastMove: lastMove.contains(square),
                            isChecked: checked == square, isNotConfirmed: notConfirmed == square,
                            rankLabel: columnIndex == 0 ? "\(square.rank + 1)" : nil,
                            fileLabel: rowIndex == 7 ? String(square.coordinate.prefix(1)) : nil
                        ) {
                            // Another finger can't choose a square while one holds a piece.
                            if !isDragging { tap(square) }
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

/// The pieces one step through the game's moves slides, each from where it was to where the board shows it now.
nonisolated struct PieceSlide: Equatable, Sendable {
    /// Which step it is, so that the same step taken again slides again.
    let step: Int
    let pieces: [Move]
}

/// The pieces one step slides, from where they were to their squares, over 120 ms and easing out (handoff, Motion and
/// feedback).
private struct SlidingPieces: View {
    let slide: PieceSlide
    let position: Position
    let grid: SquareGrid
    let ended: () -> Void
    @State private var arrived = false

    var body: some View {
        let size = grid.side * SquareCell.pieceSize
        ZStack(alignment: .topLeading) {
            ForEach(slide.pieces, id: \.self) { move in
                if let piece = position[move.to] {
                    let centre = grid.centre(of: arrived ? move.to : move.from)
                    Image(PieceImage.name(piece))
                        .resizable()
                        .frame(width: size, height: size)
                        .position(x: GameBoard.inset + centre.x, y: GameBoard.inset + centre.y)
                }
            }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .onAppear {
            withAnimation(.easeOut(duration: 0.12)) { arrived = true } completion: { ended() }
        }
    }
}

/// One square: its colour, any piece, and its marks, all in ink, never colour alone.
private struct SquareCell: View {
    let square: Square
    let piece: Piece?
    let side: CGFloat
    /// Its piece is dragged or sliding, so it is drawn empty.
    let isInTheAir: Bool
    let isSelected: Bool
    /// Letting go of the piece being dragged would move it here.
    let isUnderFinger: Bool
    let isDestination: Bool
    let isLastMove: Bool
    let isChecked: Bool
    let isNotConfirmed: Bool
    let rankLabel: String?
    let fileLabel: String?
    let action: () -> Void

    /// A piece's size on its square.
    static let pieceSize: CGFloat = 0.9

    var body: some View {
        Button(action: action) {
            ZStack {
                Rectangle().fill(square.isLight ? Theme.boardLight : Theme.boardDark)
                if isLastMove { Theme.ink.opacity(0.1) }
                if isChecked { CheckHatch() }
                if let piece, !isInTheAir {
                    Image(PieceImage.name(piece))
                        .resizable()
                        .frame(width: side * Self.pieceSize, height: side * Self.pieceSize)
                }
                if isSelected || isUnderFinger {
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
