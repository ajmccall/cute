import SwiftUI

/// Previous move and Next move (design components/MoveArrows): two joined arrows, online only, that step the board
/// through this game's moves. Each is outlined while live and dashed while paused, and while the board looks back Next
/// move is filled, so the way forward stands out. They show no words; screen readers hear their names.
struct MoveArrows: View {
    let previousLive: Bool
    let nextLive: Bool
    let lookingBack: Bool
    let guarded: TapGuard
    let previous: () -> Void
    let next: () -> Void
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        HStack(spacing: 0) {
            arrow(OnlineBoardText.previousMove, live: previousLive, edge: .leading, action: previous)
            arrow(OnlineBoardText.nextMove, live: nextLive, edge: .trailing, filled: lookingBack, action: next)
        }
    }

    private func arrow(_ name: String, live: Bool, edge: HorizontalEdge, filled: Bool = false,
                       action: @escaping () -> Void) -> some View {
        Button(action: guarded.withoutAFinger(action)) {
            let side = Self.triangleSide(at: dynamicTypeSize)
            ZStack {
                // As tall as a game action's label, so the arrows are as tall as the buttons under them.
                Text(verbatim: "A").typeStyle(.action).hidden()
                Triangle(edge: edge).frame(width: side, height: side)
            }
        }
        .buttonStyle(ArrowStyle(edge: edge, filled: filled))
        .gesture(guarded.eachTap(action))
        .accessibilityLabel(name)
        .disabled(!live)
        .keepsItsTaps()
    }

    /// The triangle's size: it grows with a game action's label, to the design's size at AX5.
    static func triangleSide(at size: DynamicTypeSize) -> CGFloat {
        let label = { (size: DynamicTypeSize) in TypeStyle.action.font(for: UIContentSizeCategory(size)).pointSize }
        let growth = (label(size) - label(.large)) / (label(.accessibility5) - label(.large))
        return Theme.moveTriangle + max(0, growth) * (Theme.moveTriangleAX5 - Theme.moveTriangle)
    }

    /// A game action's look, rounded on the outer corners only: the two arrows are one pair.
    private struct ArrowStyle: ButtonStyle {
        let edge: HorizontalEdge
        let filled: Bool
        @Environment(\.isEnabled) private var isEnabled

        func makeBody(configuration: Configuration) -> some View {
            configuration.label
                .foregroundStyle(!isEnabled ? Theme.disabledInk : filled ? Theme.onInk : Theme.ink)
                .padding(Theme.space1)
                .frame(maxWidth: .infinity, minHeight: Theme.tapMin, maxHeight: .infinity)
                .background { background(isPressed: configuration.isPressed) }
                .contentShape(Rectangle())
        }

        @ViewBuilder private func background(isPressed: Bool) -> some View {
            let left = edge == .leading ? Theme.radiusSmall : 0, right = Theme.radiusSmall - left
            let shape = UnevenRoundedRectangle(topLeadingRadius: left, bottomLeadingRadius: left,
                                               bottomTrailingRadius: right, topTrailingRadius: right)
            if !isEnabled {
                shape.strokeBorder(Theme.disabledRule, style: StrokeStyle(lineWidth: Theme.rule, dash: [4, 3]))
            } else if filled {
                shape.fill(isPressed ? Theme.inkSoft : Theme.ink)
            } else {
                shape.fill(isPressed ? Theme.ink.opacity(0.08) : .clear)
                    .overlay(shape.strokeBorder(Theme.ink, lineWidth: Theme.rule))
            }
        }
    }

    /// The design's solid triangle, drawn on a 16 grid, pointing back or forward.
    private nonisolated struct Triangle: Shape {
        let edge: HorizontalEdge

        func path(in rect: CGRect) -> Path {
            let unit = rect.width / 16
            let base = edge == .leading ? 12.5 : 3.5, tip = edge == .leading ? 3.0 : 13.0
            return Path { path in
                path.move(to: CGPoint(x: base * unit, y: 2 * unit))
                path.addLine(to: CGPoint(x: base * unit, y: 14 * unit))
                path.addLine(to: CGPoint(x: tip * unit, y: 8 * unit))
                path.closeSubpath()
            }
        }
    }
}

/// The online actions row (online-game#C36; design components/Button): Offer draw, Resign and More, then the move
/// arrows at its right end. More is 52 wide and each arrow 44, and Offer draw and Resign share the rest 3 to 2. After a
/// game only the arrows are left, in the same place. Where the game actions are full-width buttons one under another,
/// the arrows are a row of their own above them.
struct OnlineActionsRow<OfferDraw: View, Resign: View, More: View>: View {
    /// Whether the game actions are there: not once a game or the match is over.
    let showsActions: Bool
    let offerDraw: OfferDraw
    let resign: Resign
    let more: More
    let arrows: MoveArrows
    @Environment(\.stacksBands) private var stacked
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        if stacked && dynamicTypeSize.isAccessibilitySize {
            VStack(spacing: Theme.space2) {
                arrows
                if showsActions { actions }
            }
            .fixedSize(horizontal: false, vertical: true)
        } else {
            Row(spacing: Theme.space2, more: Theme.moreWidth, arrows: 2 * Theme.tapMin) {
                // Their places are kept after a game, so the row keeps its height and the board above never moves.
                if showsActions { actions } else { actions.hidden() }
                arrows
            }
        }
    }

    private var actions: some View {
        Group {
            offerDraw
            resign
            more
        }
        .buttonStyle(.gameAction)
        .keepsItsTaps()
    }

    private struct Row: Layout {
        let spacing: CGFloat
        /// More's width, unless its word needs more.
        let more: CGFloat
        /// The pair's width.
        let arrows: CGFloat

        func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
            let widths = widths(in: proposal.width ?? 0, subviews)
            let height = zip(subviews, widths).map { $0.sizeThatFits(ProposedViewSize(width: $1, height: nil)).height }.max()
            return CGSize(width: proposal.width ?? 0, height: height ?? 0)
        }

        func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
            var x = bounds.minX
            for (subview, width) in zip(subviews, widths(in: bounds.width, subviews)) {
                subview.place(at: CGPoint(x: x, y: bounds.minY), proposal: ProposedViewSize(width: width, height: bounds.height))
                x += width + spacing
            }
        }

        /// Offer draw, Resign, More and the arrows. A larger text size widens More and Resign to their one word, and
        /// Offer draw, whose two words can wrap, gives up the width.
        private func widths(in width: CGFloat, _ subviews: Subviews) -> [CGFloat] {
            func label(_ index: Int) -> CGFloat { subviews[index].sizeThatFits(.unspecified).width }
            let more = max(more, label(2))
            let rest = width - arrows - more - 3 * spacing
            let resign = max(rest * 2 / 5, label(1))
            return [rest - resign, resign, more, arrows]
        }
    }
}

extension View {
    /// A button's own area takes every tap on it, also while it is paused, so that none goes on to the screen under it,
    /// where a tap returns the board to the latest position (online-game#C80).
    func keepsItsTaps() -> some View {
        contentShape(Rectangle()).gesture(TapGesture())
    }
}
