import Foundation
import Observation

/// The Clocks as this phone counts them: the times in the service's latest reply, with the running one counted down
/// from when that reply arrived (docs/schema/online-game.md, Clocks). The service alone decides when a Player has run
/// out. They are apart from the game so that each second redraws only the strips' Clocks.
@Observable final class OnlineClocks {
    /// The time on this phone, which goes on while the phone sleeps and which changing its date doesn't move.
    @ObservationIgnored private let now: () -> Duration
    @ObservationIgnored private let sleep: (Duration) async throws -> Void
    @ObservationIgnored private var latest: OnlineSnapshot?
    /// When the latest reply's times arrived. A countdown starts again from each.
    private(set) var readAt: Duration = .zero
    /// The Seat whose Clock runs, if any.
    private(set) var running: PieceColor?
    /// The whole seconds each Player has left. Part seconds round up, so 0 is only when no time is left.
    private(set) var secondsLeft: [PieceColor: Int] = [:]
    /// The running Clock has reached 0:00 by this phone's count, and the service hasn't said more yet.
    private(set) var isAtZero = false {
        didSet { if isAtZero { reachedZero() } }
    }
    @ObservationIgnored var reachedZero: () -> Void = {}
    /// The last game in which this Player's own running Clock went from above 1:00 to 1:00 or below on the open board.
    private(set) var oneMinuteLeftIn: String?
    /// The game whose own Clock the open board has shown above 1:00.
    @ObservationIgnored private var aboveOneMinuteIn: String?

    init(clock: some Clock<Duration>) {
        let start = clock.now
        now = { start.duration(to: clock.now) }
        sleep = { try await clock.sleep(for: $0) }
    }

    /// Takes the times a reply gave.
    func read(_ game: OnlineSnapshot) {
        latest = game
        running = game.clocks.running
        readAt = now()
        count()
    }

    /// Counts the running Clock down each second until none runs, it has no time left, or this is cancelled. The screen
    /// that shows the game runs it, again from each reply: the open board, or Resume, where 1:00 isn't noted.
    func countDown(onBoard: Bool = true) async {
        if !onBoard { aboveOneMinuteIn = nil }
        count()
        if onBoard { noteOneMinuteLeft() }
        while let left = runningTimeLeft, left > .zero {
            let partSecond = Duration(secondsComponent: 0, attosecondsComponent: left.components.attoseconds)
            do { try await sleep(partSecond > .zero ? partSecond : .seconds(1)) } catch { return }
            count()
            if onBoard { noteOneMinuteLeft() }
        }
    }

    private func noteOneMinuteLeft() {
        guard let latest, let left = secondsLeft[latest.seat] else { return }
        if left > 60 {
            aboveOneMinuteIn = latest.id
        } else if left > 0, running == latest.seat, aboveOneMinuteIn == latest.id, oneMinuteLeftIn != latest.id {
            oneMinuteLeftIn = latest.id
        }
    }

    private var runningTimeLeft: Duration? {
        guard let clocks = latest?.clocks, let running else { return nil }
        return max(.zero, clocks[running] - (now() - readAt))
    }

    private func count() {
        guard let clocks = latest?.clocks else { return }
        for side in [PieceColor.white, .black] {
            let left = side == running ? runningTimeLeft ?? .zero : clocks[side]
            let (seconds, partSecond) = left.components
            secondsLeft[side] = Int(seconds) + (partSecond > 0 ? 1 : 0)
        }
        let atZero = runningTimeLeft == .zero
        if isAtZero != atZero { isAtZero = atZero }
    }
}
