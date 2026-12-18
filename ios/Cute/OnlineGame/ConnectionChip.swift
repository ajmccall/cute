import SwiftUI

/// Whether the online board is current, at the end of the nav bar (components/ConnectionChip; online-game, Connection
/// chip): Connected with a filled square, Checking… or Offline with an outlined one. The word always carries the state.
struct ConnectionChip: View {
    let connection: OnlineGame.Connection

    var body: some View {
        HStack(spacing: 6) {
            Rectangle()
                .fill(connection == .current ? Theme.ink : .clear)
                .overlay(Rectangle().strokeBorder(Theme.ink, lineWidth: Theme.rule))
                .frame(width: 8, height: 8)
                .accessibilityHidden(true)
            Text(Self.word(connection))
                .typeStyle(.label)
                .foregroundStyle(Theme.ink)
                .lineLimit(1)
                .fixedSize()
                .accessibilityLabel(Self.word(connection))
        }
        .padding(.horizontal, Theme.space2)
        .frame(minHeight: 28)
        .overlay(RoundedRectangle(cornerRadius: Theme.radiusSmall).strokeBorder(Theme.ink, lineWidth: Theme.rule))
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("connectionChip")
    }

    static func word(_ connection: OnlineGame.Connection) -> String {
        switch connection {
        case .current: String(localized: "Connected")
        case .checking, .unconfirmed: String(localized: "Checking…")
        case .disconnected, .unavailable: String(localized: "Offline")
        }
    }
}
