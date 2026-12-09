import Foundation
import SwiftUI

@main
struct CuteApp: App {
    @State private var game: LocalGame
    @State private var online: OnlineAccess
    private let defaults: UserDefaults
    private let onlineInviteDraft: String

    init() {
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
            store: harness.makeSeatStore(),
            route: harness.makeRoute(),
            address: harness.makeAddress(saved: SavedOnlineServerAddress(defaults: defaults))))
        onlineInviteDraft = harness.invite
        #else
        _online = State(initialValue: OnlineAccess(
            store: KeychainOnlineSeatStore(),
            route: HTTPOnlineServiceRoute(transport: URLSessionOnlineTransport()),
            address: NoOnlineServerAddress()))
        onlineInviteDraft = ""
        #endif
    }

    var body: some Scene {
        WindowGroup {
            NavigationStack {
                HomeScreen(game: game, online: online)
            }
            .defaultAppStorage(defaults)
            .environment(\.onlineInviteDraft, onlineInviteDraft)
        }
    }

    /// The current game lives in one file in Application Support.
    private static func makeStore() -> GameStore {
        let folder = URL.applicationSupportDirectory
        #if DEBUG
        if let harness = UITestHarness(environment: ProcessInfo.processInfo.environment, folder: folder) {
            return harness.makeStore()
        }
        #endif
        return FileGameStore(fileURL: folder.appending(path: "CurrentGame.json"))
    }
}
