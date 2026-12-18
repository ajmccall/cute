import SwiftUI

/// A screen outside a game (design 12.2, handoff Layout specification: Screens outside a game): one headline in
/// `status`, 8 below the bar at x 16; the body block 8 below it, its parts 12 apart; and the buttons at the bottom,
/// 40 above the screen's edge, 10 apart. At the largest text sizes the column scrolls and nothing is pinned.
struct OutsideGameScreen<Content: View, Buttons: View>: View {
    let headline: String?
    @ViewBuilder let content: () -> Content
    @ViewBuilder let buttons: () -> Buttons

    init(_ headline: String?, @ViewBuilder content: @escaping () -> Content,
         @ViewBuilder buttons: @escaping () -> Buttons) {
        self.headline = headline
        self.content = content
        self.buttons = buttons
    }

    /// The buttons end 40 above the screen's edge, the home indicator's 34 included.
    static var bottomMargin: CGFloat { 40 }

    var body: some View {
        GeometryReader { screen in
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    if let headline {
                        Text(headline)
                            .typeStyle(.status)
                            .foregroundStyle(Theme.ink)
                            .fixedSize(horizontal: false, vertical: true)
                            .accessibilityAddTraits(.isHeader)
                            .accessibilityIdentifier("headline")
                            .padding(.bottom, Theme.space2)
                    }
                    VStack(alignment: .leading, spacing: Theme.space3) {
                        content()
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    Spacer(minLength: Theme.space6)
                    VStack(spacing: 10) {
                        buttons()
                    }
                }
                .padding(.top, Theme.space2)
                .padding(.horizontal, Theme.space4)
                .padding(.bottom, Self.bottomMargin)
                .frame(maxWidth: .infinity, minHeight: screen.size.height, alignment: .topLeading)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
        .ignoresSafeArea(.container, edges: .bottom)
        .background(Theme.paper)
        .navigationBarTitleDisplayMode(.inline)
    }
}

extension OutsideGameScreen where Buttons == EmptyView {
    init(_ headline: String?, @ViewBuilder content: @escaping () -> Content) {
        self.init(headline, content: content, buttons: { EmptyView() })
    }
}

/// A paragraph of a screen outside a game: `body` in ink-soft, wrapping at every text size.
struct OutsideGameParagraph: View {
    let text: String
    init(_ text: String) { self.text = text }

    var body: some View {
        Text(text)
            .typeStyle(.body)
            .foregroundStyle(Theme.inkSoft)
            .fixedSize(horizontal: false, vertical: true)
    }
}

/// The white, ruled notice for a request that may not have arrived (design system Banner, 1.7): its title in
/// `status` at 24, announced once as a status message.
struct OutsideGameNotice: View {
    let title: String
    init(_ title: String) { self.title = title }

    var body: some View {
        Text(title)
            .typeStyle(.noticeTitle)
            .foregroundStyle(Theme.ink)
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityIdentifier("notice")
            .padding(.vertical, Theme.space3)
            .padding(.horizontal, 14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Theme.white)
            .border(Theme.ink, width: Theme.ruleStrong)
            .onAppear { AccessibilityNotification.Announcement(title).post() }
    }
}

/// A block between a strong rule above and a hairline below (the seat on 1.6, the game on 1.4).
struct OutsideGameRuledBlock<Content: View>: View {
    @ViewBuilder let content: () -> Content

    var body: some View {
        HStack(spacing: Theme.space3) {
            content()
        }
        .padding(.vertical, Theme.space3)
        .frame(maxWidth: .infinity, alignment: .leading)
        .overlay(alignment: .top) { Rectangle().fill(Theme.ink).frame(height: Theme.ruleStrong) }
        .overlay(alignment: .bottom) { Rectangle().fill(Theme.ink).frame(height: Theme.hairline) }
    }
}

/// A player's colour as the design draws it: an ink square for Black, a white one with an ink rule for White.
/// Decorative: the colour is always also given in words.
struct ColourSquare: View {
    let side: PieceColor
    let size: CGFloat

    var body: some View {
        Rectangle()
            .fill(side == .black ? Theme.ink : Theme.white)
            .overlay { Rectangle().strokeBorder(Theme.ink, lineWidth: Theme.ruleStrong) }
            .frame(width: size, height: size)
            .accessibilityHidden(true)
    }
}

/// The design's buttons outside a game (design system Button): the primary, an ink fill with its label in
/// `button`; the secondary, an ink outline with its label in `action`; both 52 high and full width. A disabled
/// button is paused in place: a dashed rule and its label in disabled ink.
struct OutsideGameButtonStyle: ButtonStyle {
    enum Kind { case primary, secondary }
    let kind: Kind

    func makeBody(configuration: Configuration) -> some View {
        Styled(configuration: configuration, kind: kind)
    }

    private struct Styled: View {
        let configuration: Configuration
        let kind: Kind
        @Environment(\.isEnabled) private var isEnabled

        var body: some View {
            configuration.label
                .typeStyle(kind == .primary ? .button : .action)
                .multilineTextAlignment(.center)
            .foregroundStyle(foreground)
            .padding(.vertical, Theme.space2)
            .padding(.horizontal, Theme.space4)
            .frame(maxWidth: .infinity, minHeight: Theme.buttonHeight)
            .background(fill, in: RoundedRectangle(cornerRadius: Theme.radiusSmall))
            .overlay {
                if !isEnabled {
                    RoundedRectangle(cornerRadius: Theme.radiusSmall)
                        .strokeBorder(Theme.disabledRule, style: StrokeStyle(lineWidth: Theme.ruleStrong, dash: [6, 4]))
                } else if kind == .secondary {
                    RoundedRectangle(cornerRadius: Theme.radiusSmall)
                        .strokeBorder(Theme.ink, lineWidth: Theme.rule)
                }
            }
            .contentShape(Rectangle())
        }

        private var foreground: Color {
            guard isEnabled else { return Theme.disabledInk }
            switch kind {
            case .primary: return Theme.onInk
            case .secondary: return configuration.isPressed ? Theme.onInk : Theme.ink
            }
        }

        private var fill: Color {
            guard isEnabled else { return .clear }
            switch kind {
            case .primary: return configuration.isPressed ? Theme.inkSoft : Theme.ink
            case .secondary: return configuration.isPressed ? Theme.ink : .clear
            }
        }
    }
}

extension View {
    /// The primary button outside a game: the one next step.
    func primaryButton() -> some View {
        buttonStyle(OutsideGameButtonStyle(kind: .primary))
    }

    /// A second choice outside a game.
    func secondaryButton() -> some View {
        buttonStyle(OutsideGameButtonStyle(kind: .secondary))
    }
}
