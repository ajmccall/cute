import Foundation

/// Waiting is injected so lifecycle cancellation can be tested without wall-clock sleeps.
protocol OnlinePollingClock {
    func wait() async
}

struct TwoSecondOnlinePollingClock: OnlinePollingClock {
    func wait() async { try? await Task.sleep(for: .seconds(2)) }
}

/// Owned by the board's SwiftUI task: cancellation stops it on background or departure.
struct OnlineRefreshLoop {
    let game: OnlineGame
    let clock: any OnlinePollingClock

    func run() async {
        await game.refresh()
        while !Task.isCancelled && game.connection != .unavailable {
            await clock.wait()
            guard !Task.isCancelled else { return }
            await game.refresh(polling: true)
        }
    }
}
