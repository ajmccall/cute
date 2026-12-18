import SwiftUI

/// Waiting for an opponent (design 1.6): the headline, your seat with your captured name and colour, and Cancel
/// waiting at the bottom, paused in place while the connection isn't current. No board and no prospective opponent.
struct OnlineWaitingScreen: View {
    let game: OnlineGame
    let reply: OnlineGameReply

    var body: some View {
        OutsideGameScreen(String(localized: "Waiting for an opponent")) {
            switch game.connection {
            case .checking:
                OutsideGameParagraph(String(localized: "Checking game…"))
            case .unconfirmed:
                OutsideGameParagraph(String(localized: "Checking your action…"))
            case .disconnected:
                OutsideGameNotice(String(localized: "Couldn’t confirm the latest game state."))
            case .current, .unavailable:
                EmptyView()
            }
            if game.actionRejected {
                OutsideGameParagraph(String(localized: "Action not applied."))
            }
            if let name = reply.game.names.name(for: reply.seat) {
                OutsideGameRuledBlock {
                    ColourSquare(side: reply.seat, size: Theme.cubeStrip)
                    Text(OnlineBoardText.waitingIdentity(side: reply.seat, name: name))
                        .typeStyle(.seat)
                        .foregroundStyle(Theme.ink)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("waitingIdentity")
                }
            }
        } buttons: {
            if game.connection == .disconnected {
                Button("Retry") { Task { await game.refresh() } }
                    .primaryButton()
            }
            Button("Cancel waiting") { Task { await game.cancelWaiting() } }
                .secondaryButton()
                .disabled(game.connection != .current)
        }
    }
}
