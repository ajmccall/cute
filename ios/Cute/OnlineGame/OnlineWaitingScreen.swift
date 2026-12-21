import SwiftUI

/// Waiting for an opponent (online-game#C32): the headline, how long the search continues, and Cancel waiting at
/// the bottom, paused in place while the connection isn't current. The confirmed target is the navigation title.
/// No board, assigned colour, captured name or prospective opponent is shown or announced before pairing.
struct OnlineWaitingScreen: View {
    let game: OnlineGame

    var body: some View {
        OutsideGameScreen(OnlineBoardText.waitingForAnOpponent) {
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
            OutsideGameParagraph(OnlineBoardText.waitingExplanation)
                .accessibilityIdentifier("waitingExplanation")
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
