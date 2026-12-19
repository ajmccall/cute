import SwiftUI

/// The design system's buttons (components/Button and AnswerButtons): primary in an ink fill, secondary in an ink
/// outline, and paused, a dashed outline with a grey label, while a secondary button can't be used now.
struct GameButtonStyle: ButtonStyle {
    enum Kind { case primary, secondary }

    var kind: Kind
    var minHeight: CGFloat = Theme.tapMin

    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .typeStyle(kind == .primary ? .button : .action)
            .multilineTextAlignment(.center)
            .fixedSize(horizontal: false, vertical: true)
            .foregroundStyle(foreground)
            .padding(.horizontal, Theme.space1)
            .padding(.vertical, Theme.space1)
            // Fills the height a `ButtonRow` gives it, so buttons in a row are equally tall.
            .frame(maxWidth: .infinity, minHeight: minHeight, maxHeight: .infinity)
            .background { background(pressed: configuration.isPressed) }
            .contentShape(Rectangle())
    }

    private var foreground: Color {
        switch kind {
        case .primary: Theme.onInk
        case .secondary: isEnabled ? Theme.ink : Theme.disabledInk
        }
    }

    @ViewBuilder
    private func background(pressed: Bool) -> some View {
        let shape = RoundedRectangle(cornerRadius: Theme.radiusSmall)
        switch kind {
        case .primary:
            shape.fill(pressed ? Theme.inkSoft : Theme.ink)
        case .secondary:
            if isEnabled {
                shape.fill(pressed ? Theme.ink.opacity(0.08) : .clear)
                    .overlay(shape.strokeBorder(Theme.ink, lineWidth: Theme.rule))
            } else {
                shape.strokeBorder(Theme.disabledRule, style: StrokeStyle(lineWidth: Theme.rule, dash: [4, 3]))
            }
        }
    }
}

extension ButtonStyle where Self == GameButtonStyle {
    /// An ink-filled button: the one next step.
    static var primaryAction: GameButtonStyle { GameButtonStyle(kind: .primary, minHeight: Theme.buttonHeight) }
    /// An outlined game action, paused in place while it can't be used.
    static var gameAction: GameButtonStyle { GameButtonStyle(kind: .secondary) }
    /// An outlined secondary choice at a primary button's height, such as New match beside Next game.
    static var secondaryAction: GameButtonStyle { GameButtonStyle(kind: .secondary, minHeight: Theme.buttonHeight) }
}

/// An answer to what the game asks: its label, and under it what choosing it does. Screen readers hear the label
/// and then the consequence.
struct AnswerButton: View {
    let answer: AnswerContent
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: 3) {
                Text(answer.label)
                    .typeStyle(.answer)
                Text(answer.consequence)
                    .typeStyle(.consequence)
                    .foregroundStyle(Theme.onInk.opacity(0.78))
            }
            .padding(.vertical, Theme.space1)
        }
        .buttonStyle(GameButtonStyle(kind: .primary, minHeight: Theme.answerHeight))
        .accessibilityLabel(answer.label)
        .accessibilityValue(answer.spokenConsequence)
    }
}

/// Buttons side by side in equal columns, each as tall as the tallest, so one whose label wraps doesn't leave the
/// others short.
struct ButtonRow: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        // Ideally each column is as wide as the widest label needs, so `ViewThatFits` can tell whether the row fits.
        let width = proposal.width ?? idealWidth(subviews)
        return CGSize(width: width, height: rowHeight(width: width, subviews: subviews))
    }

    private func idealWidth(_ subviews: Subviews) -> CGFloat {
        let widest = subviews.map { $0.sizeThatFits(.unspecified).width }.max() ?? 0
        return widest * CGFloat(subviews.count) + spacing * CGFloat(max(subviews.count - 1, 0))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let column = columnWidth(bounds.width, count: subviews.count)
        let height = rowHeight(width: bounds.width, subviews: subviews)
        for (index, subview) in subviews.enumerated() {
            subview.place(at: CGPoint(x: bounds.minX + CGFloat(index) * (column + spacing), y: bounds.minY),
                          proposal: ProposedViewSize(width: column, height: height))
        }
    }

    private func columnWidth(_ width: CGFloat, count: Int) -> CGFloat {
        guard count > 0 else { return 0 }
        return (width - spacing * CGFloat(count - 1)) / CGFloat(count)
    }

    private func rowHeight(width: CGFloat, subviews: Subviews) -> CGFloat {
        let column = columnWidth(width, count: subviews.count)
        return subviews.map { $0.sizeThatFits(ProposedViewSize(width: column, height: nil)).height }.max() ?? 0
    }
}

/// A row of buttons in the band below the board: side by side in a `ButtonRow`, and, when the bands stack below the
/// board (local-game#C35), full width one under the other at accessibility text sizes, where side by side they would
/// wrap word by word.
struct BandButtons<Content: View>: View {
    @ViewBuilder let content: Content
    @Environment(\.stacksBands) private var stacked
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        if stacked && dynamicTypeSize.isAccessibilitySize {
            // Each as tall as its own label needs.
            VStack(spacing: Theme.space2) { content }
                .fixedSize(horizontal: false, vertical: true)
        } else {
            ButtonRow { content }
        }
    }
}

/// The tallest answers a band below holds, laid out but never shown, so the answer row keeps their height in every
/// state and the board above never moves: Take and Decline, and Continue and Stop, at the largest stake, with the
/// mode's own longest Decline.
struct TallestAnswers: View {
    let decline: String

    var body: some View {
        Group {
            ButtonRow {
                AnswerButton(answer: AnswerContent(label: "Take", consequence: BoardText.takeConsequence(stake: 32))) {}
                AnswerButton(answer: AnswerContent(label: "Decline", consequence: decline)) {}
            }
            ButtonRow {
                AnswerButton(answer: AnswerContent(
                    label: "Continue", consequence: BoardText.automaticContinueConsequence(stake: 32))) {}
                AnswerButton(answer: AnswerContent(
                    label: "Stop", consequence: BoardText.automaticStopConsequence(stake: 32, spoken: false))) {}
            }
        }
        .hidden()
        .accessibilityHidden(true)
        .allowsHitTesting(false)
    }
}
