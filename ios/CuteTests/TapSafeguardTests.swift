import CoreGraphics
import Foundation
import SwiftUI
import Testing
import UIKit
@testable import Cute

/// The tap safeguard without delay (local-game#C32; docs/design/handoff.md, Input timing): which taps act. Times are
/// seconds, places points in the window.
@Suite struct TapSafeguardTests {
    private let whitesAnswers = TapRules.Controls()
    private let blacksAnswers = TapRules.Controls()
    private let continuePoint = CGPoint(x: 100, y: 760)

    private func tap(_ began: TimeInterval, _ ended: TimeInterval, at location: CGPoint) -> TapRules.Touch {
        TapRules.Touch(began: began, ended: ended, location: location)
    }

    /// White's answers shown at 1 s and Continue tapped, lifting at 2 s; then Black's answers in their place at once.
    private func afterWhiteAnswers() -> TapRules {
        var rules = TapRules()
        rules.appeared(whitesAnswers, at: 1)
        let acted = rules.tap(on: whitesAnswers, by: tap(1.92, 2, at: continuePoint))
        #expect(acted)
        rules.went(whitesAnswers)
        rules.appeared(blacksAnswers, at: 2.016)
        return rules
    }

    @Test func theSecondTapOfADoubleTapOnControlsThatHaveGoneIsIgnored() {
        var rules = afterWhiteAnswers()
        let acted = rules.tap(on: blacksAnswers, by: tap(2.12, 2.2, at: CGPoint(x: 110, y: 765)))
        #expect(!acted)
    }

    @Test(arguments: [
        // Black's own first tap, on Stop, beside where White tapped Continue.
        (CGPoint(x: 287, y: 760), 2.2, true),
        // 24 points from White's tap and 360 ms after it, the edges of a double-tap: still its second tap.
        (CGPoint(x: 124, y: 760), 2.2, false),
        (CGPoint(x: 100, y: 760), 2.36, false),
        // Just beyond them.
        (CGPoint(x: 125, y: 760), 2.2, true),
        // Black's own first tap on Continue, after a double-tap's 360 ms.
        (CGPoint(x: 100, y: 760), 2.4, true),
    ])
    func onlyATapWithin360msAnd24PointsIsTheSecondTap(location: CGPoint, ended: TimeInterval, acts: Bool) {
        var rules = afterWhiteAnswers()
        let acted = rules.tap(on: blacksAnswers, by: tap(ended - 0.08, ended, at: location))
        #expect(acted == acts)
    }

    @Test func aDoubleTapOnControlsThatStayActsTwice() {
        var rules = TapRules()
        rules.appeared(whitesAnswers, at: 1)
        let first = rules.tap(on: whitesAnswers, by: tap(1.92, 2, at: continuePoint))
        let second = rules.tap(on: whitesAnswers, by: tap(2.12, 2.2, at: continuePoint))
        #expect(first && second)
    }

    @Test func aTouchAlreadyDownWhenTheControlsAppearedDoesNotActOnThem() {
        var rules = TapRules()
        rules.appeared(blacksAnswers, at: 2)
        let held = rules.tap(on: blacksAnswers, by: tap(1.5, 2.5, at: continuePoint))
        let fresh = rules.tap(on: blacksAnswers, by: tap(2.6, 2.7, at: continuePoint))
        #expect(!held)
        #expect(fresh)
    }

    @Test func aScreenReaderActivationActsWhenever() {
        var rules = afterWhiteAnswers()
        let acted = rules.tap(on: blacksAnswers, by: nil)
        #expect(acted)
    }

    @Test func aFirstTapOnANewScreenActsAtOnce() {
        var rules = TapRules()
        rules.appeared(whitesAnswers, at: 1)
        let acted = rules.tap(on: whitesAnswers, by: tap(1.01, 1.05, at: continuePoint))
        #expect(acted)
    }

    @Test func aControlThatStaysIgnoresOnlyTheSecondTapAfterControlsThatWent() {
        var rules = afterWhiteAnswers()
        // A square under where the gone control was: the double-tap's second tap is ignored, a later tap acts.
        let second = rules.tap(on: nil, by: tap(2.1, 2.15, at: continuePoint))
        let later = rules.tap(on: nil, by: tap(2.5, 2.55, at: continuePoint))
        #expect(!second)
        #expect(later)
    }

    @Test func aTapOnAControlThatStaysIsNotTheFirstTapOfADoubleTap() {
        var rules = TapRules()
        let promotion = TapRules.Controls()
        // A tap on a square opens the promotion choice under the finger: the square stays, so the choice acts.
        let square = rules.tap(on: nil, by: tap(3, 3.05, at: continuePoint))
        rules.appeared(promotion, at: 3.06)
        let choice = rules.tap(on: promotion, by: tap(3.2, 3.25, at: continuePoint))
        #expect(square && choice)
    }

    /// Only a quick tap goes back to the latest position (online-game#C80): not a long press, a drag or a scroll.
    @Test(arguments: [(0.08, 0, true), (0.49, 5.9, true), (0.5, 0, false), (0.08, 6, false), (0.3, 40, false)])
    func aTapIsQuickUnlessItIsHeldOrMoves(held: TimeInterval, travelled: CGFloat, quick: Bool) {
        var touch = tap(1, 1 + held, at: continuePoint)
        touch.travelled = travelled
        #expect(touch.isQuickTap == quick)
    }
}

/// The safeguard on the real screens in a window: it sees no touch, and so guards nothing, unless its watcher is on the
/// window.
@MainActor
@Suite(.serialized) struct TapSafeguardWindowTests {
    /// The board can open in place of the waiting screen, when an opponent joins, or of Retry, when the service answers
    /// again (online-game#C40, citing local-game#C32).
    @Test(arguments: [true, false]) func theOnlineBoardIsWatchedWhenItReplacesWhatWasThere(waiting: Bool) async throws {
        let service = ScreenTransport(game: try fixtureGame("lookup-waiting"))
        service.failing = !waiting
        let game = try await reopen(service, DrawPendingStore())
        let screen = try OnScreen(NavigationStack { OnlineBoardScreen(game: game, playAgain: {}) })
        _ = try await screen.element { $0.accessibilityLabel == (waiting ? "Cancel waiting" : "Retry") }
        #expect(watchers(on: screen) == 1)

        service.game = try fixtureGame("lookup-playing")
        service.failing = false
        await game.refresh()
        try await expectWatchedBoard(on: screen)
    }

    /// Pass-and-play's board opens in place of the message that the saved game couldn't be read.
    @Test func passAndPlaysBoardIsWatchedWhenItReplacesAGameThatCouldNotBeRead() async throws {
        let storage = try TemporaryStorage()
        try Data("not json".utf8).write(to: storage.fileURL)
        let game = LocalGame(store: storage.store)
        game.open()
        let screen = try OnScreen(NavigationStack { BoardScreen(game: game) })
        _ = try await screen.element { $0.accessibilityLabel == "New match" }
        #expect(watchers(on: screen) == 1)

        game.newMatch()
        try await expectWatchedBoard(on: screen)
    }

    private func watchers(on screen: OnScreen) -> Int {
        screen.window.gestureRecognizers?.count { $0 is TouchWatcher } ?? 0
    }

    /// The board is on the screen and watched, and no longer watched once its screen has gone.
    private func expectWatchedBoard(on screen: OnScreen) async throws {
        _ = try await screen.element { $0.accessibilityLabel?.hasPrefix("Board, ") == true }
        // What was there leaves the window up to about 0.3 s after the board arrives.
        try await Task.sleep(for: .seconds(1))
        #expect(watchers(on: screen) == 1)
        screen.window.rootViewController = nil
        try await screen.settle()
        #expect(watchers(on: screen) == 0)
    }
}
