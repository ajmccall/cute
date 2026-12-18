import SwiftUI

/// Join game (design 1.5 and 1.7): while the join is checked, Join game pauses in place; a join that may not have
/// arrived shows the white notice with Retry. Once a game is confirmed, this screen becomes its waiting screen or board.
struct OnlineJoinScreen: View {
    let access: OnlineAccess
    @State private var showBoard = false
    @State private var started = false
    @State private var startedGameID: String?
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        Group {
            if let notice = access.signedOutNotice {
                SignedOutMessage(notice: notice)
            } else if case .signedOut = access.status {
                EmptyView()
            } else if showBoard, let game = access.signedInGame {
                OnlineBoardScreen(game: game, access: access)
            } else {
                OutsideGameScreen(String(localized: "Join game")) {
                    statusContent
                } buttons: {
                    nextStep
                }
                .task {
                    if !started {
                        startedGameID = access.signedInGame?.id
                        started = true
                    }
                    await join()
                }
                .onChange(of: scenePhase) { _, phase in
                    guard phase == .active else { return }
                    retryPendingJoin()
                }
            }
        }
        .onChange(of: access.signedInGame?.id) { _, id in
            guard let id, id != startedGameID, access.signedInGame != nil else { return }
            showBoard = true
        }
    }

    private enum Step {
        case checking
        /// A join that may not have arrived, or one that couldn't be saved before sending.
        case notConfirmed
        case unreachable(retrySignIn: Bool)
        case gone(OnlineAccess.GameRemoval)
        case none
    }

    private var step: Step {
        switch access.status {
        case .checkingSignIn, .signingIn, .choosingName:
            return .checking
        case .signInUnreachable:
            return .unreachable(retrySignIn: true)
        case .signedOut:
            return .none
        case .signedIn(let signed):
            switch signed.game {
            case .pendingJoin(.notSent), .pendingJoin(.checking), .checking, .none, .game:
                return .checking
            case .pendingJoin(.noAnswer), .pendingJoin(.couldNotSave):
                return .notConfirmed
            case .pendingJoin(.unreachable), .unreachable:
                return .unreachable(retrySignIn: false)
            case .gone(let removal):
                return .gone(removal)
            }
        }
    }

    @ViewBuilder private var statusContent: some View {
        switch step {
        case .checking:
            OutsideGameParagraph(String(localized: "Checking join…"))
        case .notConfirmed:
            OutsideGameNotice(String(localized: "Couldn’t confirm the latest game state."))
        case .unreachable(retrySignIn: false):
            OutsideGameNotice(String(localized: "Couldn’t reach the online game service."))
        case .unreachable(retrySignIn: true):
            OutsideGameParagraph(String(localized: "Couldn’t reach the online game service."))
        case .gone(let removal):
            OutsideGameParagraph(OnlineEntryScreen.removalText(removal))
        case .none:
            EmptyView()
        }
    }

    @ViewBuilder private var nextStep: some View {
        switch step {
        case .checking:
            Button("Join game") {}
                .primaryButton()
                .disabled(true)
        case .notConfirmed, .unreachable(retrySignIn: false):
            Button("Retry") { Task { await join() } }
                .primaryButton()
        case .unreachable(retrySignIn: true):
            Button("Retry") { Task { await access.retrySignIn() } }
                .primaryButton()
        case .gone:
            Button("Join game") { Task { await join() } }
                .primaryButton()
        case .none:
            EmptyView()
        }
    }

    private func join() async {
        await access.join()
        if let game = access.signedInGame, game.id != startedGameID {
            showBoard = true
        }
    }

    private func retryPendingJoin() {
        guard case .signedIn(let signed) = access.status,
              case .pendingJoin(let step) = signed.game else { return }
        switch step {
        case .notSent, .noAnswer, .couldNotSave, .unreachable:
            Task { await join() }
        case .checking:
            break
        }
    }
}
