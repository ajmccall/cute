import SwiftUI

extension EnvironmentValues {
    /// The Invite the join form starts with: empty, unless the app is given one to offer.
    @Entry var onlineInviteDraft = ""
}

struct OnlineJoinScreen: View {
    let access: OnlineAccess
    @Environment(\.onlineInviteDraft) private var inviteDraft

    var body: some View {
        OnlineJoinForm(access: access, invite: inviteDraft)
    }
}

private struct OnlineJoinForm: View {
    let access: OnlineAccess
    @State private var invite: String
    @State private var showBoard = false

    init(access: OnlineAccess, invite: String) {
        self.access = access
        _invite = State(initialValue: invite)
    }

    var body: some View {
        Group {
            if showBoard, case .seat(let game) = access.status {
                OnlineBoardScreen(game: game, access: access)
            } else {
                joinForm
            }
        }
    }

    private var joinForm: some View {
        Form {
            if offersInviteEntry {
                TextField("Invite", text: $invite)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                Button("Join") { Task { await join(invite) } }
            }
            switch access.status {
            case .checking, .noSeat, .seat, .cannotRead, .pendingJoin(.notSent):
                EmptyView()
            case .pendingJoin(.checking):
                Text("Checking join…")
            case .inviteRefused:
                Text("This invite can’t be used. Ask for a new one.")
            case .gameRemoved:
                Text("This game is no longer available.")
            case .joinNotSent(.noAnswer), .pendingJoin(.noAnswer):
                Text("Couldn’t confirm the latest game state.")
                Button("Retry") { Task { await retry() } }
            case .joinNotSent(.couldNotSave), .pendingJoin(.couldNotSave):
                Text("Couldn’t open your saved seat.")
                Button("Retry") { Task { await retry() } }
            }
        }
        .tint(.primary)
        .navigationTitle("Join game")
        .task {
            if case .pendingJoin = access.status { await join(nil) }
        }
    }

    /// The Invite is asked for only while the phone is known to hold no Pending join.
    private var offersInviteEntry: Bool {
        switch access.status {
        case .noSeat, .joinNotSent, .inviteRefused, .gameRemoved, .seat: true
        case .checking, .pendingJoin, .cannotRead: false
        }
    }

    /// A Pending join is sent again as it was saved; otherwise the Invite in the form starts a new join.
    private func retry() async {
        if case .pendingJoin = access.status { await join(nil) } else { await join(invite) }
    }

    private func join(_ value: String?) async {
        await access.join(value)
        switch access.status {
        case .pendingJoin, .cannotRead:
            invite = ""
        case .seat:
            invite = ""
            showBoard = true
        case .checking, .noSeat, .joinNotSent, .inviteRefused, .gameRemoved:
            break
        }
    }
}
