import Testing
import CoreText
import UIKit
@testable import Cute

/// The design source's fonts and its one fixed paper theme (home#C11), as the app ships them.
@MainActor
struct DesignFoundationTests {
    /// Each text style's face, weight and size, at default text and at AX5, from the handoff's
    /// Design values (Type, and Text sizes: "iOS at AX5").
    @Test(arguments: [
        (TypeStyle.status, "Space Grotesk", 700, 32.0, 56.0),
        (.decision, "Space Grotesk", 700, 27, 48),
        (.option, "Space Grotesk", 700, 27, 48),
        (.button, "Space Grotesk", 700, 17, 53),
        (.answer, "Space Grotesk", 700, 18, 56),
        (.action, "Space Grotesk", 600, 15, 49),
        (.body, "Space Grotesk", 400, 16, 51),
        (.bodySmall, "Space Grotesk", 400, 15, 49),
        // A row's description in More and About: body-sm at 14, as the frames set it (46 at AX5, design 7.5).
        (.rowDescription, "Space Grotesk", 400, 14, 46),
        (.consequence, "Space Grotesk", 400, 13, 44),
        (.label, "IBM Plex Mono", 600, 12, 43),
        (.labelSmall, "IBM Plex Mono", 600, 11, 40),
        (.number, "IBM Plex Mono", 600, 17, 53),
    ] as [(TypeStyle, String, Int, Double, Double)])
    func typeStyleUsesBundledFaceAndFollowsDynamicType(_ style: TypeStyle, family: String, weight: Int,
                                                       size: Double, largest: Double) {
        let regular = style.font(for: .large)
        #expect(regular.familyName == family)
        #expect(Self.weight(of: regular) == weight)
        #expect(abs(regular.pointSize - size) < 0.5, "\(regular.pointSize)")
        let ax5 = style.font(for: .accessibilityExtraExtraExtraLarge)
        #expect(ax5.familyName == family)
        #expect(Self.weight(of: ax5) == weight)
        #expect(abs(ax5.pointSize - largest) < 1, "\(ax5.pointSize)")
    }

    /// The weight a face draws at: Space Grotesk is one variable font, IBM Plex Mono one file per weight.
    private static func weight(of font: UIFont) -> Int? {
        if let axes = CTFontCopyVariation(font as CTFont) as? [Int: Double], let wght = axes[0x7767_6874] {
            return Int(wght)
        }
        return ["IBMPlexMono": 400, "IBMPlexMono-Medm": 500, "IBMPlexMono-SmBld": 600, "IBMPlexMono-Bold": 700][font.fontName]
    }

    @Test(arguments: [
        ("SpaceGrotesk-OFL", "Copyright 2020 The Space Grotesk Project Authors"),
        ("IBMPlexMono-OFL", "Copyright © 2017 IBM Corp. with Reserved Font Name \"Plex\""),
    ])
    func fontLicenceShipsWithTheApp(_ file: String, copyright: String) throws {
        let url = try #require(Bundle.main.url(forResource: file, withExtension: "txt"))
        let text = try String(contentsOf: url, encoding: .utf8)
        #expect(text.hasPrefix(copyright))
        #expect(text.contains("SIL OPEN FONT LICENSE Version 1.1"))
    }

    /// Every appearance, contrast and their combination resolves each colour to the design's one value.
    @Test(arguments: [
        ("paper", 0xF7F6F2), ("white", 0xFFFFFF), ("ink", 0x111111), ("ink-soft", 0x3A3A37),
        ("ink-muted", 0x5E5E5A), ("disabled-ink", 0x6E6E69), ("disabled-rule", 0x8A8A84),
        ("board-light", 0xF1EEE6), ("board-dark", 0xCFCABD), ("heat-2", 0xF9D5C6), ("heat-6", 0xC2321C),
    ])
    func colourIgnoresAppearanceAndContrast(_ name: String, rgb: Int) throws {
        let colour = try #require(UIColor(named: name))
        for style in [UIUserInterfaceStyle.light, .dark] {
            for contrast in [UIAccessibilityContrast.normal, .high] {
                let traits = UITraitCollection { $0.userInterfaceStyle = style; $0.accessibilityContrast = contrast }
                #expect(hex(colour.resolvedColor(with: traits)) == rgb, "\(name) in \(style.rawValue)/\(contrast.rawValue)")
            }
        }
    }

    /// home#C9, the label under the icon.
    @Test func nameUnderTheIconIsUpTo11() {
        #expect(Bundle.main.object(forInfoDictionaryKey: "CFBundleDisplayName") as? String == "Up to 11")
    }

    private func hex(_ colour: UIColor) -> Int {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        colour.getRed(&r, green: &g, blue: &b, alpha: &a)
        return [r, g, b].reduce(0) { $0 << 8 | Int(($1 * 255).rounded()) }
    }
}
