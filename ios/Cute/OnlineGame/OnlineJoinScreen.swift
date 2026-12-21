import SwiftUI

/// Matchmaking and the Player's match (design 1.5 and 1.7): while the join is checked, Play pauses in place; a
/// join that may not have arrived shows the white notice with Retry. Once a game is confirmed, this screen becomes
/// its waiting screen or board. A confirmed cancellation, expiry or removal returns to Online play's fresh target
/// choice (online-game#C61); Play again at match over does the same (online-game#C48).
struct OnlineJoinScreen: View {
    let access: OnlineAccess
    let target: OnlineTarget?
    let onReturn: () -> Void
    @State private var board: OnlineGame?
    @State private var started = false
    @State private var previousMatchID: String?
    @Environment(\.scenePhase) private var scenePhase

    init(access: OnlineAccess, game: OnlineGame? = nil, target: OnlineTarget? = nil, onReturn: @escaping () -> Void) {
        self.access = access
        self.target = target
        self.onReturn = onReturn
        _board = State(initialValue: game)
    }

    private var isGone: Bool {
        if case .signedIn(let signed) = access.status, case .gone = signed.game { return true }
        return false
    }

    var body: some View {
        Group {
            if let notice = access.signedOutNotice {
                SignedOutMessage(notice: notice)
            } else if case .signedOut = access.status {
                EmptyView()
            } else if let board {
                OnlineBoardScreen(game: board, playAgain: onReturn)
                    .id(board.id)
            } else {
                OutsideGameScreen(String(localized: "Online play")) {
                    statusContent
                } buttons: {
                    nextStep
                }
                .task {
                    if !started {
                        previousMatchID = access.signedInGame?.id ?? previousMatchID
                        started = true
                        await join()
                    }
                }
                .onChange(of: scenePhase) { _, phase in
                    guard phase == .active else { return }
                    retryPendingJoin()
                }
            }
        }
        .onChange(of: access.signedInGame?.id) { _, id in
            guard let id, id != previousMatchID, board == nil else { return }
            board = access.signedInGame
        }
        .onChange(of: isGone) { _, gone in
            if gone { onReturn() }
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
            Button(OnlineBoardText.play) {}
                .primaryButton()
                .disabled(true)
        case .notConfirmed, .unreachable(retrySignIn: false):
            Button("Retry") { Task { await join() } }
                .primaryButton()
        case .unreachable(retrySignIn: true):
            Button("Retry") { Task { await access.retrySignIn() } }
                .primaryButton()
        case .gone, .none:
            EmptyView()
        }
    }

    private func join() async {
        if let target, !access.hasSavedPendingJoin {
            await access.join(target: target)
        } else {
            await access.retryJoin()
        }
        if let game = access.signedInGame, game.id != previousMatchID {
            board = game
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
