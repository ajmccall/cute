import SwiftUI

struct OnlineJoinScreen: View {
    let access: OnlineAccess
    @State private var board: OnlineGame?
    @State private var started = false
    @State private var previousMatchID: String?
    @Environment(\.scenePhase) private var scenePhase

    init(access: OnlineAccess, game: OnlineGame? = nil) {
        self.access = access
        _board = State(initialValue: game)
    }

    var body: some View {
        Group {
            if let notice = access.signedOutNotice {
                SignedOutMessage(notice: notice)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else if case .signedOut = access.status {
                EmptyView()
            } else if let board {
                OnlineBoardScreen(game: board) {
                    previousMatchID = board.id
                    started = false
                    self.board = nil
                }
                .id(board.id)
            } else {
                Form {
                    statusContent
                }
                .tint(.primary)
                .navigationTitle("Join match")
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
    }

    @ViewBuilder private var statusContent: some View {
        switch access.status {
        case .checkingSignIn, .signingIn, .choosingName:
            Text("Checking join…")
        case .signInUnreachable:
            Text("Couldn’t reach the online game service.")
            Button("Retry") { Task { await access.retrySignIn() } }
        case .signedOut:
            EmptyView()
        case .signedIn(let signed):
            switch signed.game {
            case .pendingJoin(.notSent), .pendingJoin(.checking), .checking, .none:
                Text("Checking join…")
            case .pendingJoin(.noAnswer), .pendingJoin(.couldNotSave):
                Text("Couldn’t confirm the latest game state.")
                Button("Retry") { Task { await join() } }
            case .pendingJoin(.unreachable), .unreachable:
                Text("Couldn’t reach the online game service.")
                Button("Retry") { Task { await join() } }
            case .game:
                Text("Checking join…")
            case .gone(let removal):
                Text(OnlineEntryScreen.removalText(removal))
                Button("Join match") { Task { await join() } }
            }
        }
    }

    private func join() async {
        await access.join()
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
