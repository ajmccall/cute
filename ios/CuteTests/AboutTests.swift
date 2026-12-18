import Foundation
import Testing
@testable import Cute

/// What About says (docs/schema/local-game.md, Interface text: version, fonts and licences; local-game#C34).
@MainActor
struct AboutTests {
    @Test func versionReadsTheAppsVersionAndBuild() {
        let info: [String: Any] = ["CFBundleShortVersionString": "1.0", "CFBundleVersion": "1"]
        #expect(About.version(info: info) == "Version 1.0 (1)")
        #expect(About.version(info: ["CFBundleShortVersionString": "0.1", "CFBundleVersion": "27"]) == "Version 0.1 (27)")
    }

    @Test func fontsAreSpaceGroteskThenIBMPlexMonoWithTheirLicenceLines() {
        #expect(About.fonts.map(\.name) == ["Space Grotesk", "IBM Plex Mono"])
        #expect(About.fonts.map(\.licence) == [
            "SIL Open Font License 1.1. Copyright 2020 The Space Grotesk Project Authors",
            "SIL Open Font License 1.1. Copyright 2017 IBM Corp., with Reserved Font Name “Plex”",
        ])
    }

    /// A row opens the licence's full text, as the app ships it.
    @Test func eachFontOpensItsFullLicenceText() throws {
        let texts = try About.fonts.map { try #require($0.fullText) }
        #expect(texts[0].hasPrefix("Copyright 2020 The Space Grotesk Project Authors"))
        #expect(texts[1].hasPrefix("Copyright © 2017 IBM Corp. with Reserved Font Name \"Plex\""))
        for text in texts {
            #expect(text.contains("SIL OPEN FONT LICENSE Version 1.1"))
        }
    }
}
