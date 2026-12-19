import SwiftUI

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
    static let fontsCaption = "Fonts"

    static let fonts = [
        Font(name: "Space Grotesk",
             licence: "SIL Open Font License 1.1. Copyright 2020 The Space Grotesk Project Authors",
             file: "SpaceGrotesk-OFL"),
        Font(name: "IBM Plex Mono",
             licence: "SIL Open Font License 1.1. Copyright 2017 IBM Corp., with Reserved Font Name “Plex”",
             file: "IBMPlexMono-OFL"),
    ]

    /// A licence file's text with each hard-wrapped paragraph run on into one line, to wrap to the screen. Blank
    /// lines, rules of dashes, and headings (lines with no lower-case letter) keep their own lines.
    static func runOn(_ text: String) -> String {
        func standsAlone(_ line: Substring) -> Bool {
            line.isEmpty || line.allSatisfy { $0 == "-" } || !line.contains(where: \.isLowercase)
        }
        var result = ""
        var previous: Substring?
        for line in text.split(separator: "\n", omittingEmptySubsequences: false) {
            if let previous {
                result += standsAlone(previous) || standsAlone(line) ? "\n" : " "
            }
            result += line
            previous = line
        }
        return result
    }

    /// "Version {version} ({build})", from the app's Info.plist.
    static func version(info: [String: Any]? = Bundle.main.infoDictionary) -> String {
        let version = info?["CFBundleShortVersionString"] as? String ?? ""
        let build = info?["CFBundleVersion"] as? String ?? ""
        return "Version \(version) (\(build))"
    }
}

/// About (design 5.7; local-game#C34), pushed from More's lowest row: the lockup at 160, read as the heading "Chess Up
/// to 11", the version and build, and under Fonts a row per bundled family with its licence line, which pushes the
/// licence's full text. Back returns to More.
struct AboutScreen: View {
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Lockup(width: 160)
                    .padding(.top, Theme.space6)
                let version = About.version()
                Text(version)
                    .typeStyle(.label)
                    .foregroundStyle(Theme.inkMuted)
                    .accessibilityLabel(version)
                    .padding(.top, Theme.space5)
                MoreSection(About.fontsCaption) {
                    ForEach(About.fonts, id: \.self) { font in
                        NavigationLink(value: MoreDestination.licence(font)) {
                            MoreRowLabel(title: font.name, description: font.licence) { ArrowGlyph() }
                        }
                        .buttonStyle(MoreRowStyle())
                        .accessibilityIdentifier(font.name)
                    }
                }
                .padding(.top, 28)
            }
            .padding(.horizontal, Theme.space5)
            .padding(.bottom, Theme.space6)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .scrollBounceBehavior(.basedOnSize)
        .background(Theme.paper)
        .navigationTitle(About.title)
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(Theme.paper, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
        .namedOnBack("About")
    }
}

/// A font's licence in full, pushed from its row in About (no design: built from About's type and margins). Its title
/// is the font's name; Back returns to About.
struct FontLicenceScreen: View {
    let font: About.Font

    var body: some View {
        ScrollView {
            Text(font.fullText.map(About.runOn) ?? font.licence)
                .typeStyle(.bodySmall)
                .foregroundStyle(Theme.ink)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, Theme.space5)
                .padding(.vertical, Theme.space6)
                .accessibilityIdentifier("licence")
        }
        .background(Theme.paper)
        .navigationTitle(font.name)
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(Theme.paper, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
    }
}
