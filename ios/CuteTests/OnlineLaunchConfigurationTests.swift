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
        let folder = FileManager.default.temporaryDirectory.appending(path: "\(UUID()).bundle")
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: false)
        defer { try? FileManager.default.removeItem(at: folder) }
        let info = ["OnlineServerAddress": "https://127.0.0.1:18443"]
        let plist = try PropertyListEncoder().encode(info)
        try plist.write(to: folder.appending(path: "Info.plist"))
        let bundle = try #require(Bundle(url: folder))
        let address = UITestHarness.Online(environment: environment).makeAddress(bundle: bundle)
        #expect(address.current()?.absoluteString == expectedAddress)
    }
}
#endif
