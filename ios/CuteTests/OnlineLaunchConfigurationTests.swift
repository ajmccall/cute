#if DEBUG
import Foundation
import Testing
@testable import Cute

@MainActor @Suite struct OnlineLaunchConfigurationTests {
    @Test(arguments: [
        ([String: String](), "https://127.0.0.1:18443"),
        (["CUTE_UITEST_ONLINE_ENDPOINT": "https://proxy.example:8443"], "https://proxy.example:8443"),
        (["CUTE_UITEST_ONLINE_GOOGLE": "success"], "https://example.test")
    ])
    func onlinePlayUsesTheConfiguredServiceUnlessATestOverridesIt(
        environment: [String: String], expectedAddress: String
    ) throws {
        try withBundle(configuredFor: "https://127.0.0.1:18443") { bundle in
            let address = UITestHarness.Online(environment: environment).makeAddress(bundle: bundle)
            #expect(address.current()?.absoluteString == expectedAddress)
        }
    }

    /// A local instance has a port of its own; the public address is a host name alone.
    @Test(arguments: [
        ("https://127.0.0.1:18443", "https://127.0.0.1:18443/v1/me/game"),
        ("https://play.example.test", "https://play.example.test/v1/me/game")
    ])
    func requestsGoToTheConfiguredAddressWithOrWithoutAPort(configured: String, expectedRequest: String) async throws {
        let address = try withBundle(configuredFor: configured) { bundle in
            try #require(ConfiguredOnlineServerAddress(bundle: bundle).current())
        }
        let transport = RecordingTransport(status: 200, body: Data(#"{"game":null}"#.utf8))
        let service = OnlineService(baseURL: address, transport: transport)
        #expect(try await service.lookupGame(playerToken: "player-token-example") == nil)
        #expect(transport.request?.url?.absoluteString == expectedRequest)
    }

    /// A bundle whose Info.plist has this service address, as the app's has the machine-local one.
    private func withBundle<Result>(configuredFor address: String, _ body: (Bundle) throws -> Result) throws -> Result {
        let folder = FileManager.default.temporaryDirectory.appending(path: "\(UUID()).bundle")
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: false)
        defer { try? FileManager.default.removeItem(at: folder) }
        let plist = try PropertyListEncoder().encode(["OnlineServerAddress": address])
        try plist.write(to: folder.appending(path: "Info.plist"))
        return try body(#require(Bundle(url: folder)))
    }
}
#endif
