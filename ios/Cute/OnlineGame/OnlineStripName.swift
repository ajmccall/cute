import SwiftUI

/// The name on a player strip online (online-game#C32; design system PlayerStrip): the colour square, then the
/// opponent's captured name and colour, or You, in `label`. A name too long for the strip's first line wraps onto
/// its second and is never cut short. The strip's last 40 stay free for the cube.
struct OnlineStripName: View {
    let side: PieceColor
    let text: String
    let spoken: String
    let identifier: String

    /// The opponent's strip, above the board: "{name} is {side}".
    static func opponent(name: String, side: PieceColor) -> OnlineStripName {
        let identity = OnlineBoardText.opponentIdentity(name: name, side: side)
        return OnlineStripName(side: side, text: identity, spoken: identity, identifier: "opponentIdentity")
    }

    /// Your strip, below the board: You, read as "You, {side}".
    static func you(side: PieceColor) -> OnlineStripName {
        OnlineStripName(side: side, text: OnlineBoardText.you, spoken: OnlineBoardText.youSpoken(side: side),
                        identifier: "yourIdentity")
    }

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: Theme.space2) {
            ColourSquare(side: side, size: 10)
                .alignmentGuide(.firstTextBaseline) { $0[.bottom] - 1 }
            Text(text)
                .typeStyle(.label)
                .foregroundStyle(Theme.ink)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityLabel(spoken)
                .accessibilityIdentifier(identifier)
        }
        .padding(.leading, Theme.space3)
        .padding(.trailing, Theme.space3 + Theme.cubeStrip + Theme.space2)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
