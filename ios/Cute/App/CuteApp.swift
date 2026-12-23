import Foundation
import SwiftUI

@main
struct CuteApp: App {
    @State private var game: LocalGame
    @State private var online: OnlineAccess
    /// Replaced to take the navigation back to Home from anywhere below it.
    @State private var home = UUID()
    private let defaults: UserDefaults

    init() {
        Theme.styleSystemBars()
        #if DEBUG
        let defaults = ProcessInfo.processInfo.environment["CUTE_UITEST_GAME_FILE"]
            .flatMap { UserDefaults(suiteName: $0) } ?? .standard
        #else
        let defaults = UserDefaults.standard
        #endif
        self.defaults = defaults
        let game = LocalGame(store: Self.makeStore(), automaticDoublesEnabled: { defaults.bool(forKey: "automaticDoubles") })
        game.open()
        _game = State(initialValue: game)
        #if DEBUG
        let harness = UITestHarness.Online(environment: ProcessInfo.processInfo.environment)
        _online = State(initialValue: OnlineAccess(
            store: harness.makeStore(),
            transport: harness.makeTransport(),
            address: harness.makeAddress(),
            google: harness.makeGoogleSignIn()))
        #else
        _online = State(initialValue: OnlineAccess(
            store: OnlinePlayerStore(storage: KeychainOnlinePlayerStorage()),
            transport: URLSessionOnlineTransport(),
            address: ConfiguredOnlineServerAddress(),
            google: SystemGoogleSignInProvider()))
        #endif
    }

    var body: some Scene {
        WindowGroup {
            NavigationStack {
                HomeScreen(game: game, online: online)
            }
            .id(home)
            .environment(\.goHome, GoHome { home = UUID() })
            .fixedPaperTheme()
            .defaultAppStorage(defaults)
        }
    }

    /// The current game lives in one file in Application Support.
    private static func makeStore() -> GameStore {
        let folder = URL.applicationSupportDirectory
        #if DEBUG
        if let harness = UITestHarness(environment: ProcessInfo.processInfo.environment, folder: folder) {
            harness.takeTouchesWhenAsked()
            return harness.makeStore()
        }
        #endif
        return FileGameStore(fileURL: folder.appending(path: "CurrentGame.json"))
    }
}

/// Goes back to Home from a screen below it, as a game's Home button does.
struct GoHome {
    let action: @MainActor () -> Void

    @MainActor func callAsFunction() { action() }
}

extension EnvironmentValues {
    @Entry var goHome = GoHome {}
}
