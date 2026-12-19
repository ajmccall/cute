import SwiftUI
import Testing
import UIKit
@testable import Cute

/// When the game screen stacks its bands below the board (local-game#C35): only when the band above, the board group
/// and the band below, at the heights their contents need, can't fit the screen's height and the safe area under it.
/// Laid out for real in a window of a set size, with parts of known heights.
@MainActor
@Suite(.serialized) struct GameScreenLayoutTests {
    /// A 100-point band above, a 400-point board group (two 0-point strips round a 400-point board) and a 100-point
    /// band below: 600 points round the board.
    nonisolated private static let roundTheBoard: CGFloat = 600

    @Test(arguments: [(roundTheBoard, false), (roundTheBoard - 1, true)])
    func theBandsStackOnlyWhenTheyCantFitRoundTheBoard(height: CGFloat, stacks: Bool) async throws {
        let screen = Screen()
        try await screen.show(height: height, bottomSafeArea: 0)
        #expect(screen.arrangement == (stacks ? .stacked : .round), "at \(height)")
    }

    @Test func theBandBelowMayRunIntoTheSafeAreaUnderIt() async throws {
        let screen = Screen()
        try await screen.show(height: Self.roundTheBoard - 34, bottomSafeArea: 34)
        #expect(screen.arrangement == .round)
        try await screen.show(height: Self.roundTheBoard - 35, bottomSafeArea: 34)
        #expect(screen.arrangement == .stacked)
    }

    /// A screen first laid out taller, as before its navigation bar arrives, is measured again at its own height.
    @Test func aScreenThatShrinksAfterItsFirstLayoutStillStacksWhenTheBandsDontFit() async throws {
        let screen = Screen()
        try await screen.show(height: 700, bottomSafeArea: 0)
        #expect(screen.arrangement == .round)
        try await screen.show(height: Self.roundTheBoard - 1, bottomSafeArea: 0)
        #expect(screen.arrangement == .stacked)
        try await screen.show(height: Self.roundTheBoard, bottomSafeArea: 0)
        #expect(screen.arrangement == .round, "and goes back round the board once they fit")
    }

    /// The layout in a window of its own, recording which arrangement it last laid out.
    @MainActor private final class Screen {
        enum Arrangement { case round, stacked }
        private(set) var arrangement: Arrangement?
        private var window: UIWindow?
        private var host: UIHostingController<AnyView>?

        func show(height: CGFloat, bottomSafeArea: CGFloat) async throws {
            if host == nil {
                let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
                let window = UIWindow(windowScene: scene)
                let arena = CubeArena()
                let host = UIHostingController(rootView: AnyView(
                    GameScreenLayout(sideAtBottom: .white, arena: arena) {
                        Color.clear.frame(height: 100)
                    } strip: { _ in
                        Color.clear.frame(height: 0)
                    } board: { _ in
                        Color.clear.frame(width: 390, height: 400)
                    } below: {
                        Color.clear.frame(height: 100).onAppear { [weak self] in self?.arrangement = .round }
                    } actions: {
                        Color.clear.frame(height: 10).onAppear { [weak self] in self?.arrangement = .stacked }
                    } answers: {
                        EmptyView()
                    }
                ))
                window.rootViewController = host
                window.isHidden = false
                self.window = window
                self.host = host
            }
            // The group's spacing (Theme.space1 twice) is part of the board group. The window sits clear of the
            // home indicator, so the only bottom safe area is the one given here; the status bar's inset at the top
            // is added to the window, so the screen below it has the height given.
            let extra = 2 * Theme.space1
            host?.additionalSafeAreaInsets = UIEdgeInsets(top: 0, left: 0, bottom: bottomSafeArea, right: 0)
            for _ in 0..<10 {
                let top = window?.safeAreaInsets.top ?? 0
                window?.frame = CGRect(x: 0, y: 0, width: 390, height: top + height + extra + bottomSafeArea)
                window?.layoutIfNeeded()
                try await Task.sleep(for: .milliseconds(30))
            }
        }
    }
}
