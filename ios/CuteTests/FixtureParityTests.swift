import Foundation
import Testing

/// The iOS test bundles keep copies of the contract fixtures so a simulator bundle can read them.
/// This check keeps both copies identical to `server/contract/fixtures`, which both apps share.
@Suite struct FixtureParityTests {
    private static let repoRoot = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent()
        .deletingLastPathComponent()
        .deletingLastPathComponent()
    private static let sharedFolder = repoRoot.appending(path: "server/contract/fixtures")

    @Test(arguments: ["CuteTests/Fixtures", "CuteUITests/Fixtures"])
    func iosFixturesMatchTheSharedContractFixtures(folder: String) throws {
        let shared = try Self.contents(of: Self.sharedFolder)
        try #require(!shared.isEmpty, "The shared contract fixtures must exist at \(Self.sharedFolder.path)")
        let copy = try Self.contents(of: Self.repoRoot.appending(path: "ios/\(folder)"))
        #expect(copy.keys.sorted() == shared.keys.sorted(),
                "\(folder) must have exactly the shared contract fixture filenames")
        for name in shared.keys.sorted() {
            #expect(copy[name] == shared[name],
                    "\(folder)/\(name) must match server/contract/fixtures/\(name)")
        }
    }

    private static func contents(of folder: URL) throws -> [String: Data] {
        let urls = try FileManager.default.contentsOfDirectory(
            at: folder, includingPropertiesForKeys: [.isRegularFileKey])
        var files: [String: Data] = [:]
        for url in urls where try url.resourceValues(forKeys: [.isRegularFileKey]).isRegularFile == true {
            files[url.lastPathComponent] = try Data(contentsOf: url)
        }
        return files
    }
}
