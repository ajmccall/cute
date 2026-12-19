import SwiftUI

/// More (components/MoreSheet; design 6.9 and 7.5; local-game#C33): settings and help during a game, the design's own
/// sheet rather than a system one (AGENTS.md, Deviations). White, with a strong ink rule along its top, it rises from
/// the bottom edge over the screen washed in paper; at the largest text sizes it fills the screen and its sections
/// scroll under the title and Done. Sections in order: Settings, what the mode adds (Pass-and-play's This match), and
/// Help, whose About Chess Up to 11 is the row nearest the bottom edge and pushes About within the sheet.
///
/// Present it in a `fullScreenCover`, shown and hidden with `showMore(_:_:)`, without the system's animation: the
/// sheet animates itself, and calls `close` once it has gone. Done, Back (the edge swipe) and the screen reader's
/// escape close it without changing anything; a tap on the wash does nothing.
struct MoreSheet<Settings: View, Match: View>: View {
    let close: () -> Void
    @ViewBuilder let settings: Settings
    /// The This match section's rows, given the sheet's own close: New match in Pass-and-play, Leave match online
    /// until the match is over; none once it is.
    let match: ((@escaping () -> Void) -> Match)?

    init(close: @escaping () -> Void, @ViewBuilder settings: () -> Settings,
         @ViewBuilder match: @escaping (_ close: @escaping () -> Void) -> Match) {
        self.close = close
        self.settings = settings()
        self.match = match
    }

    @State private var shown = false
    @State private var sheetHeight: CGFloat = 0
    @State private var screenHeight: CGFloat = 0
    @State private var safeBottom: CGFloat = 0
    /// Whether the sheet fills the screen, as at the largest text sizes, where it has no top edge to rule.
    private var fillsScreen: Bool { sheetHeight >= screenHeight - 0.5 }
    @AccessibilityFocusState private var titleFocused: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        NavigationStack {
            ZStack(alignment: .bottom) {
                Theme.paper.opacity(0.72)
                    .ignoresSafeArea()
                    .opacity(shown ? 1 : 0)
                    .accessibilityHidden(true)
                if shown {
                    BottomSheetPlacement { panel }
                        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { sheetHeight = $0 }
                        .transition(.move(edge: .bottom))
                }
            }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { screenHeight = $0 }
            .onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.bottom } action: { safeBottom = $0 }
            .simultaneousGesture(edgeSwipeBack)
            .containerBackground(.clear, for: .navigation)
            .navigationTitle(MoreText.title)
            .namedOnBack("More")
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(for: MoreDestination.self) { destination in
                switch destination {
                case .about: AboutScreen()
                case let .licence(font): FontLicenceScreen(font: font)
                }
            }
        }
        .presentationBackground(.clear)
        .onAppear {
            withAnimation(reduceMotion ? nil : .easeOut(duration: 0.2)) { shown = true }
        }
    }

    private var panel: some View {
        VStack(alignment: .leading, spacing: Theme.space4) {
            HStack(alignment: .center, spacing: Theme.space3) {
                Text(MoreText.title)
                    .typeStyle(.decision)
                    .foregroundStyle(Theme.ink)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityFocused($titleFocused)
                    .onAppear { titleFocused = true }
                Button(MoreText.done, action: dismiss)
                    .buttonStyle(CuteButtonStyle(kind: .secondary))
                    .frame(minWidth: 96)
                    .fixedSize()
            }
            ScrollView {
                VStack(alignment: .leading, spacing: Theme.space4) {
                    MoreSection(MoreText.settings) { settings }
                    if let match {
                        MoreSection(MoreText.thisMatch) { match(dismiss) }
                    }
                    MoreSection(MoreText.help) {
                        NavigationLink(value: MoreDestination.about) {
                            MoreRowLabel(title: MoreText.aboutRow) { ArrowGlyph() }
                        }
                        .buttonStyle(MoreRowStyle())
                    }
                }
            }
            .scrollBounceBehavior(.basedOnSize)
        }
        .padding(.horizontal, Theme.space3)
        .padding(.top, 14)
        // The lowest row ends 34 above the screen's edge on the reference phone, its home indicator's height; a phone
        // without one keeps 20 under it.
        .padding(.bottom, max(0, Theme.space5 - safeBottom))
        .background(alignment: .top) {
            Theme.white
                .overlay(alignment: .top) {
                    Rectangle().fill(Theme.ink).frame(height: Theme.ruleStrong).opacity(fillsScreen ? 0 : 1)
                }
                .ignoresSafeArea()
        }
        .accessibilityElement(children: .contain)
        .accessibilityAddTraits(.isModal)
        .accessibilityAction(.escape, dismiss)
        .accessibilityIdentifier("more")
    }

    /// Back on iOS: a swipe in from the leading edge closes the sheet, as it would go back a level.
    private var edgeSwipeBack: some Gesture {
        DragGesture(minimumDistance: 20, coordinateSpace: .global)
            .onEnded { drag in
                if drag.startLocation.x < 24, drag.translation.width > 80,
                   abs(drag.translation.height) < drag.translation.width {
                    dismiss()
                }
            }
    }

    private func dismiss() {
        guard shown else { return }
        if reduceMotion {
            shown = false
            close()
        } else {
            withAnimation(.easeIn(duration: 0.15)) { shown = false } completion: { close() }
        }
    }
}

extension MoreSheet where Match == EmptyView {
    /// More with no This match section, as online once the match is over.
    init(close: @escaping () -> Void, @ViewBuilder settings: () -> Settings) {
        self.close = close
        self.settings = settings()
        self.match = nil
    }
}

/// Shows or hides More's `fullScreenCover` without the system's animation, since the sheet animates itself.
func showMore(_ isPresented: Binding<Bool>, _ shown: Bool) {
    withTransaction(\.disablesAnimations, true) { isPresented.wrappedValue = shown }
}

/// The screens pushed within More.
enum MoreDestination: Hashable {
    case about
    case licence(About.Font)
}

/// More's words (docs/schema/local-game.md, Interface text: moreTitle, done, sections, automaticDoubles, aboutRow).
enum MoreText {
    static let title = "More"
    static let done = "Done"
    static let settings = "Settings"
    static let thisMatch = "This match"
    static let help = "Help"
    static let automaticDoubles = "Automatic doubles"
    static let automaticDoublesDescription =
        "At set points in a game you both choose privately: continue at twice the stake, or stop."
    static let on = "On"
    static let off = "Off"
    static let newMatch = "New match"
    static let newMatchDescription = "Asks first, then clears the score."
    static let aboutRow = "About Chess Up to 11"
}

/// A section of More or About: its caption in `label` over a strong ink rule, then its rows with hairlines between.
struct MoreSection<Rows: View>: View {
    let caption: String
    @ViewBuilder let rows: Rows

    init(_ caption: String, @ViewBuilder rows: () -> Rows) {
        self.caption = caption
        self.rows = rows()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(caption)
                .typeStyle(.label)
                .foregroundStyle(Theme.inkMuted)
                .padding(.bottom, 2)
                .accessibilityLabel(caption)
                .accessibilityAddTraits(.isHeader)
            Rectangle().fill(Theme.ink).frame(height: Theme.ruleStrong)
            Group(subviews: rows) { subviews in
                ForEach(subviews.indices, id: \.self) { index in
                    if index > 0 {
                        Rectangle().fill(Theme.ink).frame(height: Theme.hairline)
                    }
                    subviews[index]
                }
            }
        }
    }
}

/// A row's title in `button` and any description under it in `rowDescription`, with what ends the row: an arrow, a
/// value or a switch. At least 56 high. At accessibility text sizes what ends the row goes under the description, so
/// the words keep the width.
struct MoreRowLabel<Trailing: View>: View {
    let title: String
    var description: String?
    /// Whether what ends the row moves under the description at accessibility sizes; an arrow stays at the end.
    var stacksTrailing = false
    @ViewBuilder let trailing: Trailing
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let stacked = stacksTrailing && dynamicTypeSize.isAccessibilitySize
        let layout = stacked ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.space2))
            : AnyLayout(HStackLayout(alignment: .center, spacing: Theme.space3))
        layout {
            VStack(alignment: .leading, spacing: 3) {
                Text(title).typeStyle(.button).foregroundStyle(Theme.ink)
                if let description {
                    Text(description).typeStyle(.rowDescription).foregroundStyle(Theme.inkSoft)
                }
            }
            .multilineTextAlignment(.leading)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            trailing
        }
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
        .contentShape(Rectangle())
    }
}

/// A pressed row takes a faint ink wash, as a pressed outlined button does.
struct MoreRowStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .background(configuration.isPressed ? Theme.ink.opacity(0.08) : .clear)
    }
}

/// More's Automatic doubles row: the switch with its name, its description and its setting, written ON or OFF beside
/// the design's square switch. The whole row turns it over. Screen readers get one switch named Automatic doubles, with
/// its state, and the description as its hint. Paused, with a dashed rule, while it can't be changed.
struct AutomaticDoublesSwitch: View {
    @Binding var isOn: Bool

    var body: some View {
        Button { isOn.toggle() } label: {
            MoreRowLabel(title: MoreText.automaticDoubles, description: MoreText.automaticDoublesDescription,
                         stacksTrailing: true) {
                SquareSwitch(isOn: isOn)
            }
        }
        .buttonStyle(MoreRowStyle())
        .accessibilityRepresentation {
            Toggle(MoreText.automaticDoubles, isOn: $isOn)
        }
        .accessibilityHint(MoreText.automaticDoublesDescription)
    }
}

/// The design's switch: 56 × 32 and square, with a strong ink rule; on, an ink track with a paper knob at the right;
/// off, an ink knob at the left on the sheet's white (the design's paper track there is read by the accessibility
/// audit as faint text on white). ON or OFF is written beside it.
private struct SquareSwitch: View {
    let isOn: Bool
    @Environment(\.isEnabled) private var isEnabled

    var body: some View {
        HStack(spacing: Theme.space2) {
            Text(isOn ? MoreText.on : MoreText.off)
                .typeStyle(.label)
                .foregroundStyle(isEnabled ? Theme.ink : Theme.disabledInk)
            ZStack(alignment: isOn ? .trailing : .leading) {
                let shape = RoundedRectangle(cornerRadius: Theme.radiusSmall)
                if isEnabled {
                    shape.fill(isOn ? Theme.ink : Theme.white)
                        .overlay(shape.strokeBorder(Theme.ink, lineWidth: Theme.ruleStrong))
                } else {
                    shape.fill(Theme.paper)
                        .overlay(shape.strokeBorder(Theme.disabledRule,
                                                    style: StrokeStyle(lineWidth: Theme.ruleStrong, dash: [4, 3])))
                }
                Rectangle()
                    .fill(isEnabled ? (isOn ? Theme.paper : Theme.ink) : Theme.disabledRule)
                    .frame(width: 20, height: 20)
                    .padding(6)
            }
            .frame(width: 56, height: 32)
        }
        .fixedSize()
    }
}

/// Places its one view at the bottom, as tall as it would like up to the height there is: a sheet that grows to fill
/// the screen and no further, whereupon what scrolls inside it scrolls.
private struct BottomSheetPlacement: Layout {
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? 0
        let ideal = subviews.first?.sizeThatFits(ProposedViewSize(width: width, height: nil)).height ?? 0
        return CGSize(width: width, height: min(ideal, proposal.height ?? ideal))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        subviews.first?.place(at: CGPoint(x: bounds.minX, y: bounds.maxY), anchor: .bottomLeading,
                              proposal: ProposedViewSize(width: bounds.width, height: bounds.height))
    }
}
