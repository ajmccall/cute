import SwiftUI
import Testing
import UIKit
@testable import Cute

/// Looking back on the real board in a window: what a screen reader or a keyboard does there, which XCUITest can't, and
/// how the pieces slide, frame by frame.
@MainActor
@Suite(.serialized) struct OnlineMoveHistoryBoardTests {
    // MARK: Screen readers (online-game#C78, C83)

    @Test func theBoardOffersGoToLatestPositionOnlyWhileLookingBack() async throws {
        let (game, _, _) = try await openFixture("move-history-middle")
        let screen = try OnScreen(OnlineBoardScreen(game: game, playAgain: {}))
        func actions() async throws -> [UIAccessibilityCustomAction] {
            try await screen.element { $0.accessibilityLabel?.hasPrefix("Board, ") == true }.accessibilityCustomActions ?? []
        }
        #expect(try await actions().isEmpty)

        game.stepBack()
        game.stepBack()
        try await screen.settle()
        let action = try #require(try await actions().first)
        #expect(try await actions().map(\.name) == ["Go to latest position"])
        #expect(action.actionHandler?(action) == true)
        #expect(!game.isLookingBack)
        try await screen.settle()
        #expect(try await actions().isEmpty)
    }

    /// Activated with no finger on the screen, as VoiceOver and a keyboard do, an arrow steps once.
    @Test func activatingAnArrowStepsOnce() async throws {
        let (game, _, _) = try await openFixture("move-history-middle")
        let screen = try OnScreen(OnlineBoardScreen(game: game, playAgain: {}))
        func activate(_ name: String) async throws {
            let arrow = try await screen.element { $0.accessibilityLabel == name }
            #expect(arrow.accessibilityTraits.contains(.button))
            _ = arrow.accessibilityActivate()
            try await screen.settle()
        }
        #expect(game.movesShown == 8)
        for moves in [7, 6, 5] {
            try await activate("Previous move")
            #expect(game.movesShown == moves)
        }
        for moves in [6, 7, 8] {
            try await activate("Next move")
            #expect(game.movesShown == moves)
        }
        try await activate("Next move")
        #expect(game.movesShown == 8, "Next move is paused at the latest position")
    }

    /// 16 wide at the ordinary text size and 30 at AX5, the design's sizes, and never smaller or larger.
    @Test func theArrowsTriangleGrowsWithTheTextToTheDesignsSize() {
        #expect(MoveArrows.triangleSide(at: .large) == 16)
        #expect(MoveArrows.triangleSide(at: .accessibility5) == 30)
        let sides = DynamicTypeSize.allCases.map(MoveArrows.triangleSide)
        #expect(sides == sides.sorted() && sides.first == 16)
        #expect(MoveArrows.triangleSide(at: .accessibility1) < 22, "Not at once at the first accessibility size")
    }

    // MARK: The slide (online-game#C78; docs/design/handoff.md, Motion and feedback)

    /// Watched frame by frame: a step moves its piece for 120 ms, or with Reduce Motion shows it on its square at once.
    @Test(arguments: [false, true]) func aStepSlidesFor120msOrAppearsWithReduceMotion(reduceMotion: Bool) async throws {
        let (game, _, _) = try await openFixture("move-history-promotion")
        // Looking back already, so the board's wash doesn't change with these steps.
        game.stepBack()
        let screen = try OnScreen(OnlineBoardScreen(game: game, playAgain: {})
            .environment(\._accessibilityReduceMotion, reduceMotion))
        let board = try await screen.element { $0.accessibilityLabel?.hasPrefix("Board, ") == true }.accessibilityFrame
        try await screen.settle()

        // A busy Mac holds frames up, so a slide of the right length can measure long or short: step until one measures
        // right. While frames come on time, a slide of the wrong length never does. The last few milliseconds move a
        // piece too little to see.
        var slides: [Duration] = []
        for step in 0..<(reduceMotion ? 5 : 15) {
            let move = step.isMultiple(of: 2) ? game.stepBack : game.stepForward
            let changes = try await screen.changes(in: board, for: .milliseconds(400), after: move)
            if reduceMotion {
                #expect(changes.count == 1, "The board changes once: \(changes)")
            } else {
                let slide = (changes.last ?? .zero) - (changes.first ?? .zero)
                if slide >= .milliseconds(85) && slide <= .milliseconds(155) { return }
                slides.append(slide)
            }
        }
        if !reduceMotion { Issue.record("No slide took 120 ms: \(slides)") }
    }
}

/// A view on the phone's screen, in a window of its own, with its accessibility tree as a screen reader finds it.
@MainActor final class OnScreen {
    struct NoSuchElement: Error {}
    let window: UIWindow

    init(_ view: some View) throws {
        Self.enableAccessibility
        let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        window = UIWindow(windowScene: scene)
        window.rootViewController = UIHostingController(rootView: view)
        window.isHidden = false
        window.layoutIfNeeded()
    }

    isolated deinit {
        window.isHidden = true
        window.rootViewController = nil
    }

    /// SwiftUI builds its accessibility tree only once something has asked the phone for accessibility, as a screen
    /// reader does. Only a private call asks for it from inside the app. Test code only.
    private static let enableAccessibility: Void = {
        let library = dlopen("/usr/lib/libAccessibility.dylib", RTLD_NOW)
        guard let symbol = dlsym(library, "_AXSApplicationAccessibilitySetEnabled") else { return }
        unsafeBitCast(symbol, to: (@convention(c) (Bool) -> Void).self)(true)
    }()

    /// Lets the screen draw what has changed.
    func settle() async throws {
        try await Task.sleep(for: .milliseconds(200))
    }

    /// The one element that matches, waiting for it to appear.
    func element(_ matches: (NSObject) -> Bool) async throws -> NSObject {
        for _ in 0..<50 {
            if let found = Self.elements(in: window).first(where: matches) { return found }
            try await Task.sleep(for: .milliseconds(100))
        }
        throw NoSuchElement()
    }

    /// Does this, then watches a part of the screen frame by frame: when its picture changed, by the phone's clock.
    func changes(in part: CGRect, for duration: Duration, after act: () -> Void) async throws -> [Duration] {
        let film = Film(of: part, in: window)
        act()
        try await Task.sleep(for: duration)
        return film.stop()
    }

    /// Notes when each new picture appears.
    @MainActor private final class Film: NSObject {
        private let part: CGRect
        private let window: UIWindow
        private var link: CADisplayLink?
        private var last: Data?
        private var changes: [Duration] = []

        init(of part: CGRect, in window: UIWindow) {
            self.part = part
            self.window = window
            super.init()
            last = picture()
            link = CADisplayLink(target: self, selector: #selector(frame))
            link?.add(to: .main, forMode: .common)
        }

        func stop() -> [Duration] {
            link?.invalidate()
            return changes
        }

        @objc private func frame(_ link: CADisplayLink) {
            let now = picture()
            if now != last { changes.append(.seconds(link.timestamp)) }
            last = now
        }

        private func picture() -> Data? {
            let format = UIGraphicsImageRendererFormat()
            format.scale = 1
            let image = UIGraphicsImageRenderer(bounds: part, format: format).image { _ in
                window.drawHierarchy(in: window.bounds, afterScreenUpdates: false)
            }
            return image.cgImage?.dataProvider?.data as Data?
        }
    }

    private static func elements(in object: NSObject) -> [NSObject] {
        if object.isAccessibilityElement { return [object] }
        var children = object.accessibilityElements as? [NSObject] ?? []
        if children.isEmpty, let view = object as? UIView { children = view.subviews }
        return children.flatMap(elements)
    }
}
