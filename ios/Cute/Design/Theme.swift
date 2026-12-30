import SwiftUI
import UIKit

/// The design system's tokens (`docs/design/system/tokens.json`), mapped into the app in this one place.
///
/// Colours are one-appearance colour sets in `Assets.xcassets/Theme`, named exactly as the tokens are: the app
/// has one fixed paper theme (`AGENTS.md`, Deviations), which `fixedPaperTheme()` also holds the system's own
/// controls to. Type styles are `TypeStyle`, applied with `typeStyle(_:)`. Every other token is a constant here.
enum Theme {
    // MARK: Colour

    static let paper = Color("paper")
    static let white = Color("white")
    static let ink = Color("ink")
    static let inkSoft = Color("ink-soft")
    static let inkMuted = Color("ink-muted")
    /// Text on an ink fill; consequence lines use it at 78%.
    static let onInk = paper
    static let ruleFaint = Color("rule-faint")
    static let disabledInk = Color("disabled-ink")
    static let disabledRule = Color("disabled-rule")
    static let boardLight = Color("board-light")
    static let boardDark = Color("board-dark")
    static let boardDim = Color("board-dim")
    static let frameHinge = Color("frame-hinge")
    /// The cube's fill by stake: 1, 2, 4, 8, 16, 32, 64.
    static let heat = (0...6).map { Color("heat-\($0)") }
    static let onHeat6 = white
    static let signal = heat[5]
    static let signalText = Color("signal-text")
    static let focus = ink

    // MARK: Spacing

    static let space1: CGFloat = 4
    static let space2: CGFloat = 8
    static let space3: CGFloat = 12
    static let space4: CGFloat = 16
    static let space5: CGFloat = 20
    static let space6: CGFloat = 24
    static let space8: CGFloat = 32
    static let safeBottom: CGFloat = 34

    // MARK: Radius and borders

    static let radiusNone: CGFloat = 0
    static let radiusSmall: CGFloat = 2
    static let hairline: CGFloat = 1
    static let rule: CGFloat = 1.5
    static let ruleStrong: CGFloat = 2

    // MARK: Sizes

    static let tapMin: CGFloat = 44
    static let buttonHeight: CGFloat = 52
    static let answerHeight: CGFloat = 64
    static let frameEdge: CGFloat = 6
    static let board: CGFloat = 378
    static let stripHeight: CGFloat = 48
    /// A Clock's height on a strip; at the largest text sizes it grows with its digits, and its border is heavier.
    static let clockHeight: CGFloat = 28
    static let clockBorderLargeText: CGFloat = 3
    static let cubeStrip: CGFloat = 40
    /// The cube on a strip at accessibility text sizes (design Largest text sizes: 52 at AX5).
    static let cubeStripLargeText: CGFloat = 52
    static let cubeCentre: CGFloat = 36
    static let cubeRaise: CGFloat = 3
    static let capturePiece: CGFloat = 22
    /// More on the online actions row; a larger text size widens it to its word.
    static let moreWidth: CGFloat = 52
    /// A move arrow's triangle at the ordinary text size, and at the largest, AX5.
    static let moveTriangle: CGFloat = 16
    static let moveTriangleAX5: CGFloat = 30
    /// The lockup artwork's size, which never follows the text size (`assets/Lockup/geometry.json`).
    static let lockup = CGSize(width: 250.99, height: 162.84)
}

/// A type style from the design system: its face, size, line height, weight and letter spacing, and the
/// iOS text style whose Dynamic Type ratio it grows by (handoff, Design values: Text sizes).
nonisolated struct TypeStyle: Sendable {
    enum Family: Sendable { case display, mono }

    let family: Family
    let size: CGFloat
    /// Line height as a multiple of the size.
    let lineHeight: CGFloat
    let weight: Int
    /// Letter spacing in em.
    let tracking: CGFloat
    let textStyle: UIFont.TextStyle
    let uppercase: Bool
    /// False for the few styles that keep their size: the nav bar title and the cube's numeral.
    let scales: Bool

    init(_ family: Family, _ size: CGFloat, _ lineHeight: CGFloat, _ weight: Int, tracking: CGFloat = 0,
         _ textStyle: UIFont.TextStyle, uppercase: Bool = false, scales: Bool = true) {
        self.family = family; self.size = size; self.lineHeight = lineHeight; self.weight = weight
        self.tracking = tracking; self.textStyle = textStyle; self.uppercase = uppercase; self.scales = scales
    }

    static let status = TypeStyle(.display, 32, 1.1, 700, tracking: -0.02, .largeTitle)
    static let decision = TypeStyle(.display, 27, 1.1, 700, tracking: -0.02, .largeTitle)
    static let option = TypeStyle(.display, 27, 1.1, 700, tracking: -0.01, .largeTitle)
    static let button = TypeStyle(.display, 17, 1.2, 700, .headline)
    /// `button` at 18, on the answer buttons.
    static let answer = TypeStyle(.display, 18, 1.2, 700, .headline)
    /// `button` as the nav bar title, which keeps its size as system bars do.
    static let navigationTitle = TypeStyle(.display, 17, 1.2, 700, .headline, scales: false)
    static let action = TypeStyle(.display, 15, 1.2, 600, .subheadline)
    static let body = TypeStyle(.display, 16, 1.4, 400, .callout)
    static let bodySmall = TypeStyle(.display, 15, 1.35, 400, .subheadline)
    /// `body-sm` at 14, under a row's title in More and About, as the frames set it.
    static let rowDescription = TypeStyle(.display, 14, 1.35, 400, .subheadline)
    static let consequence = TypeStyle(.display, 13, 1.25, 400, .footnote)
    static let label = TypeStyle(.mono, 12, 1.2, 600, tracking: 0.06, .caption1, uppercase: true)
    static let labelSmall = TypeStyle(.mono, 11, 1.2, 600, tracking: 0.06, .caption2, uppercase: true)
    static let number = TypeStyle(.mono, 17, 1.1, 600, .headline)
    /// `status` at 24, the title of the white notice outside a game (design system Banner).
    static let noticeTitle = TypeStyle(.display, 24, 1.1, 700, tracking: -0.01, .largeTitle)
    /// The seat line on Waiting for an opponent (design 1.6): 22 / 700, growing as Title 2 does.
    static let seat = TypeStyle(.display, 22, 1.2, 700, .title2)
    /// The cube's numeral: 0.4 × the cube's side, following the cube rather than the text size.
    static func cube(side: CGFloat) -> TypeStyle {
        TypeStyle(.mono, side * 0.4, 0.9, 600, tracking: -0.02, .body, scales: false)
    }

    /// The face at this style's size for a text size.
    /// The style grows by its text style's own ratio at that text size, as the handoff's sizes do (status: 32 at
    /// Large, 56 at AX5). `UIFontMetrics` on iOS 27 grows large sizes by less than their text style does.
    func font(for category: UIContentSizeCategory) -> UIFont {
        guard scales else { return Self.face(family, weight: weight, size: size) }
        let pointSize = { UIFont.preferredFont(forTextStyle: textStyle, compatibleWith: UITraitCollection(preferredContentSizeCategory: $0)).pointSize }
        let scaled = (size * pointSize(category) / pointSize(.large)).rounded()
        return Self.face(family, weight: weight, size: scaled)
    }

    /// Space Grotesk ships as its one variable font, whose weight axis gives 600, which it has no file for;
    /// IBM Plex Mono ships as a file per weight.
    private static func face(_ family: Family, weight: Int, size: CGFloat) -> UIFont {
        switch family {
        case .display:
            let variation = UIFontDescriptor.AttributeName(rawValue: kCTFontVariationAttribute as String)
            let descriptor = UIFontDescriptor(fontAttributes: [.name: "SpaceGrotesk-Light", variation: [0x7767_6874: weight]])
            return UIFont(descriptor: descriptor, size: size)
        case .mono:
            let name = [400: "IBMPlexMono", 500: "IBMPlexMono-Medm", 600: "IBMPlexMono-SmBld"][weight] ?? "IBMPlexMono-Bold"
            return UIFont(name: name, size: size) ?? .monospacedSystemFont(ofSize: size, weight: .semibold)
        }
    }
}

private struct TypeStyleModifier: ViewModifier {
    let style: TypeStyle
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    func body(content: Content) -> some View {
        let font = style.font(for: UIContentSizeCategory(dynamicTypeSize))
        content
            .font(Font(font as CTFont))
            .tracking(style.tracking * font.pointSize)
            .lineSpacing(max(0, style.lineHeight * font.pointSize - font.lineHeight))
            .textCase(style.uppercase ? .uppercase : nil)
    }
}

extension View {
    /// Sets text in one of the design system's type styles, grown by the person's text size.
    func typeStyle(_ style: TypeStyle) -> some View {
        modifier(TypeStyleModifier(style: style))
    }
}

extension Theme {
    /// Sets the system bars' own text in the design's type, before any bar exists: the nav bar title in `button`,
    /// in ink, at a size that never changes, as system bars keep theirs.
    static func styleSystemBars() {
        UINavigationBar.appearance().titleTextAttributes = [
            .font: TypeStyle.navigationTitle.font(for: .large),
            .foregroundColor: UIColor(named: "ink") ?? .label,
        ]
    }
}

extension View {
    /// The app's one fixed paper theme (home#C11): the light appearance at normal contrast whatever the device's
    /// settings, so the system's own bars, sheets and controls stay as the design draws them too, with ink Back.
    func fixedPaperTheme() -> some View {
        preferredColorScheme(.light)
            .tint(Theme.ink)
            .background(NormalContrastOverride())
    }
}

/// Holds the window at normal contrast. SwiftUI can't set the increased-contrast trait, only read it.
private struct NormalContrastOverride: UIViewRepresentable {
    func makeUIView(context: Context) -> WindowTraitView { WindowTraitView() }
    func updateUIView(_ view: WindowTraitView, context: Context) {}

    final class WindowTraitView: UIView {
        override func didMoveToWindow() {
            super.didMoveToWindow()
            window?.traitOverrides.accessibilityContrast = .normal
        }
    }
}

extension View {
    /// Names this screen on the system Back of the screen pushed over it ("‹ Home"), as home#C12 and the design
    /// draw it. On iOS 26 and later a SwiftUI stack otherwise shows the chevron alone.
    func namedOnBack(_ title: LocalizedStringResource) -> some View {
        background(BackTitle(title: String(localized: title)).frame(width: 0, height: 0).accessibilityHidden(true))
    }
}

private struct BackTitle: UIViewControllerRepresentable {
    let title: String

    func makeUIViewController(context: Context) -> Controller { Controller(title: title) }
    func updateUIViewController(_ controller: Controller, context: Context) {}

    final class Controller: UIViewController {
        private let backTitle: String
        init(title: String) { backTitle = title; super.init(nibName: nil, bundle: nil) }
        required init?(coder: NSCoder) { fatalError("Not used") }

        override func viewWillAppear(_ animated: Bool) {
            super.viewWillAppear(animated)
            var screen: UIViewController? = self
            while let current = screen, !(current.parent is UINavigationController) { screen = current.parent }
            screen?.navigationItem.backButtonDisplayMode = .default
            screen?.navigationItem.backButtonTitle = backTitle
        }
    }
}
