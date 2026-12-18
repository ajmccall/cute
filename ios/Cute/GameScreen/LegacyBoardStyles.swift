import SwiftUI

extension View {
    /// Stock bordered buttons in the primary colour, whose labels keep full text contrast. The online board still
    /// uses these until it takes the redesigned game screen.
    func gameActionStyle() -> some View {
        buttonStyle(.bordered).tint(.primary)
    }

    /// A rounded panel on the secondary background, inset from the screen's edges, for the online board until it
    /// takes the redesigned game screen.
    func panelStyle() -> some View {
        padding()
            .background(Color(.secondarySystemBackground), in: .rect(cornerRadius: 12))
            .padding(.horizontal)
    }
}
