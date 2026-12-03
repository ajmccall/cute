import SwiftUI

struct OnlineJoinScreen: View {
    let access: OnlineAccess
    @State private var invite = ""
    @State private var showBoard = false

    init(access: OnlineAccess) {
        self.access = access
        #if DEBUG
        _invite = State(initialValue: ProcessInfo.processInfo.environment["CUTE_UITEST_ONLINE_INVITE"] ?? "")
        #endif
    }

    var body: some View {
        Group {
            if showBoard, let game = access.game {
                OnlineBoardScreen(game: game, access: access)
            } else {
                joinForm
            }
        }
    }

    private var joinForm: some View {
        Form {
            if !access.hasPendingJoin && access.joinStatus != .checking {
                TextField("Invite", text: $invite)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                Button("Join") { Task { await join(invite) } }
            }
            switch access.joinStatus {
            case .idle: EmptyView()
            case .checking: Text("Checking join…")
            case .invalid: Text("This invite can’t be used. Ask for a new one.")
            case .removed: Text("This game is no longer available.")
            case .disconnected:
                Text("Couldn’t confirm the latest game state.")
                Button("Retry") { Task { await join(access.hasPendingJoin ? nil : invite) } }
            case .saveFailed:
                Text("Couldn’t open your saved seat.")
                Button("Retry") { Task { await join(access.hasPendingJoin ? nil : invite) } }
            }
        }
        .tint(.primary)
        .navigationTitle("Join game")
        .task {
            if access.hasPendingJoin { await join(nil) }
        }
    }

    private func join(_ value: String?) async {
        await access.join(value)
        if access.hasPendingJoin || access.game != nil { invite = "" }
        if access.game != nil { showBoard = true }
    }
}
