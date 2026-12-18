import Foundation

/// What About says (docs/schema/local-game.md, Interface text: version, fonts and licences): the app's version and
/// build, and the two bundled font families, each with its licence line and the licence's full text.
enum About {
    struct Font: Hashable {
        let name: String
        let licence: String
        /// The licence's file in the app bundle, without its `.txt`.
        let file: String

        /// The licence's full text, as the app ships it.
        var fullText: String? {
            Bundle.main.url(forResource: file, withExtension: "txt")
                .flatMap { try? String(contentsOf: $0, encoding: .utf8) }
        }
    }

    static let title = "About"

    static let fonts = [
        Font(name: "Space Grotesk",
             licence: "SIL Open Font License 1.1. Copyright 2020 The Space Grotesk Project Authors",
             file: "SpaceGrotesk-OFL"),
        Font(name: "IBM Plex Mono",
             licence: "SIL Open Font License 1.1. Copyright 2017 IBM Corp., with Reserved Font Name “Plex”",
             file: "IBMPlexMono-OFL"),
    ]

    /// "Version {version} ({build})", from the app's Info.plist.
    static func version(info: [String: Any]? = Bundle.main.infoDictionary) -> String {
        let version = info?["CFBundleShortVersionString"] as? String ?? ""
        let build = info?["CFBundleVersion"] as? String ?? ""
        return "Version \(version) (\(build))"
    }
}
