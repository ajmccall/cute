import SwiftUI

/// Text the design keeps at one size whatever the text size, drawn rather than laid out as a text view: the board's
/// coordinates and the cube's numeral. Both are decoration that screen readers already hear in their element's label,
/// so they are not text elements of their own.
struct FixedText: View {
    let text: String
    let style: TypeStyle
    let colour: Color

    var body: some View {
        let font = style.font(for: .large)
        let kerning = style.tracking * font.pointSize
        let measured = NSAttributedString(string: text, attributes: [.font: font, .kern: kerning]).size()
        Canvas { context, _ in
            context.draw(Text(verbatim: text).font(Font(font as CTFont)).tracking(kerning).foregroundColor(colour),
                         at: .zero, anchor: .topLeading)
        }
        .frame(width: measured.width.rounded(.up), height: measured.height.rounded(.up))
        .accessibilityHidden(true)
    }
}
