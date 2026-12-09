import SwiftUI

extension EnvironmentValues {
    @Entry var onlineInviteDraft = ""
}

struct OnlineJoinScreen: View {
    let access: OnlineAccess
    @State private var showBoard = false

    var body: some View {
        Group {
            if showBoard, case .seat(let game) = access.status {
                OnlineBoardScreen(game: game, access: access)
            } else {
                Form {
                    switch access.status {
                    case .checking, .noSeat, .seat, .pendingJoin(.notSent), .pendingJoin(.checking):
                        Text("Checking join…")
                    case .inviteRefused:
                        Text("This invite can’t be used. Ask for a new one.")
                    case .gameExpired:
                        Text("Your waiting game expired.")
                    case .gameRemoved:
                        Text("This game is no longer available.")
                    case .joinNotSent(.noAnswer), .pendingJoin(.noAnswer):
                        Text("Couldn’t confirm the latest game state.")
                        Button("Retry") { Task { await join() } }
                    case .joinNotSent(.couldNotSave), .pendingJoin(.couldNotSave), .cannotRead:
                        Text("Couldn’t open your saved seat.")
                        Button("Retry") { Task { await join() } }
                    }
                }
                .tint(.primary)
                .navigationTitle("Join game")
                .task { await join() }
            }
        }
    }

    private func join() async {
        await access.startOrResumeJoin()
        if case .seat = access.status { showBoard = true }
    }
}
