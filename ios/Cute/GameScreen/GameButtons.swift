import SwiftUI

/// The design system's Button (components/Button and AnswerButtons), in a game and outside one: primary in an ink
/// fill with its label in `button`, secondary in an ink outline with its label in `action`. Paused, while it can't be
/// used now, either keeps its place with a dashed `disabled-rule` outline and its label in `disabled-ink`. Pressed, a
/// primary lightens to `ink-soft` and a secondary takes a faint ink wash.
struct CuteButtonStyle: ButtonStyle {
    enum Kind { case primary, secondary }
    /// In a game's bands a button fills the height its row gives it, so buttons in a row are equally tall; outside a
    /// game it is padded as the design's full-width buttons are and keeps its own height.
    enum Placement { case band, outsideGame }

    var kind: Kind
    var minHeight: CGFloat = Theme.tapMin
    var placement: Placement = .band

    func makeBody(configuration: Configuration) -> some View {
        Styled(configuration: configuration, style: self)
    }

    private struct Styled: View {
        let configuration: Configuration
        let style: CuteButtonStyle
        @Environment(\.isEnabled) private var isEnabled

        var body: some View {
            let label = configuration.label
                .typeStyle(style.kind == .primary ? .button : .action)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
                .foregroundStyle(foreground)
            Group {
                switch style.placement {
                case .band:
                    label
                        .padding(Theme.space1)
                        .frame(maxWidth: .infinity, minHeight: style.minHeight, maxHeight: .infinity)
                case .outsideGame:
                    label
                        .padding(.vertical, Theme.space2)
                        .padding(.horizontal, Theme.space4)
                        .frame(maxWidth: .infinity, minHeight: style.minHeight)
                }
            }
            .background { background }
            .contentShape(Rectangle())
        }

        private var foreground: Color {
            guard isEnabled else { return Theme.disabledInk }
            return style.kind == .primary ? Theme.onInk : Theme.ink
        }

        @ViewBuilder private var background: some View {
            let shape = RoundedRectangle(cornerRadius: Theme.radiusSmall)
            if !isEnabled {
                shape.strokeBorder(Theme.disabledRule, style: StrokeStyle(lineWidth: Theme.rule, dash: [4, 3]))
            } else if style.kind == .primary {
                shape.fill(configuration.isPressed ? Theme.inkSoft : Theme.ink)
            } else {
                shape.fill(configuration.isPressed ? Theme.ink.opacity(0.08) : .clear)
                    .overlay(shape.strokeBorder(Theme.ink, lineWidth: Theme.rule))
            }
        }
    }
}

extension ButtonStyle where Self == CuteButtonStyle {
    /// An ink-filled button: the one next step.
    static var primaryAction: CuteButtonStyle { CuteButtonStyle(kind: .primary, minHeight: Theme.buttonHeight) }
    /// An outlined game action, paused in place while it can't be used.
    static var gameAction: CuteButtonStyle { CuteButtonStyle(kind: .secondary) }
    /// An outlined secondary choice at a primary button's height, such as New match beside Next game.
    static var secondaryAction: CuteButtonStyle { CuteButtonStyle(kind: .secondary, minHeight: Theme.buttonHeight) }
}

/// An answer to what the game asks: its label, and under it what choosing it does. Screen readers hear the label
/// and then the consequence.
struct AnswerButton: View {
    let answer: AnswerContent
    let action: () -> Void
    @Environment(\.isEnabled) private var isEnabled

    var body: some View {
        Button(action: action) {
            VStack(spacing: 3) {
                Text(answer.label)
                    .typeStyle(.answer)
                Text(answer.consequence)
                    .typeStyle(.consequence)
                    .foregroundStyle(isEnabled ? Theme.onInk.opacity(0.78) : Theme.disabledInk)
            }
            .padding(.vertical, Theme.space1)
        }
        .buttonStyle(CuteButtonStyle(kind: .primary, minHeight: Theme.answerHeight))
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
/// mode's own longest Decline, and stakes without point `units` where the mode shows them so.
struct TallestAnswers: View {
    let decline: String
    var units = true

    var body: some View {
        Group {
            ButtonRow {
                AnswerButton(answer: AnswerContent(label: CubeAction.take.name,
                                                   consequence: BoardText.takeConsequence(stake: 32, units: units))) {}
                AnswerButton(answer: AnswerContent(label: CubeAction.decline.name, consequence: decline)) {}
            }
            ButtonRow {
                AnswerButton(answer: AnswerContent(
                    label: String(localized: "Continue"),
                    consequence: BoardText.automaticContinueConsequence(stake: 32, units: units))) {}
                AnswerButton(answer: AnswerContent(
                    label: String(localized: "Stop"),
                    consequence: BoardText.automaticStopConsequence(stake: 32, spoken: false, units: units))) {}
            }
        }
        .hidden()
        .accessibilityHidden(true)
        .allowsHitTesting(false)
    }
}
