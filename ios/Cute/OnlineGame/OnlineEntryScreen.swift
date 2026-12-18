import SwiftUI

struct OnlineEntryScreen: View {
    let access: OnlineAccess
    @Environment(\.scenePhase) private var scenePhase
    @State private var showingName = false

    private var isChoosingName: Bool {
        if case .choosingName = access.status { return true }
        return false
    }

    var body: some View {
        List {
            content
        }
        .tint(.primary)
        .navigationTitle("Online play")
        .namedOnBack("Online play")
        .navigationDestination(isPresented: $showingName) { OnlineNameScreen(access: access) }
        .task(id: scenePhase) {
            guard scenePhase == .active else { return }
            await access.entryAppeared()
        }
        .onAppear { if isChoosingName { showingName = true } }
        .onChange(of: isChoosingName) { _, choosing in
            if choosing { showingName = true }
            else if showingName { showingName = false }
        }
        .onChange(of: showingName) { _, showing in
            if !showing, isChoosingName { access.cancelNameChoice() }
        }
    }

    @ViewBuilder private var content: some View {
        switch access.status {
        case .checkingSignIn, .choosingName:
            EmptyView()
        case .signInUnreachable:
            Text("Couldn’t reach the online game service.")
            Button("Retry") { Task { await access.retrySignIn() } }
        case .signingIn:
            Text("Signing in…")
        case .signedOut(let notice):
            signedOutContent(notice)
        case .signedIn(let signed):
            signedInContent(signed)
        }
    }

    @ViewBuilder private func signedOutContent(_ notice: OnlineAccess.SignedOutNotice?) -> some View {
        switch notice {
        case .invalidSignIn:
            Text("You’ve been signed out. Sign in again to continue.")
        case .signInFailed:
            Text("Couldn’t sign in with Google. Try again.")
        case .serviceUnreachable:
            Text("Couldn’t reach the online game service.")
        case .unreadable:
            Text("Couldn’t open your saved sign-in.")
        case nil:
            EmptyView()
        }
        switch notice {
        case .serviceUnreachable:
            Button("Retry") { Task { await access.retrySignIn() } }
        case .unreadable:
            Button("Retry") { Task { await access.open() } }
        case .invalidSignIn, .signInFailed, nil:
            Button("Sign in with Google") { Task { await access.signInWithGoogle() } }
        }
    }

    @ViewBuilder private func signedInContent(_ signed: OnlineAccess.SignedIn) -> some View {
        if signed.outage {
            Text("Couldn’t reach the online game service.")
            Button("Retry") { Task { await access.foreground() } }
        }
        switch signed.game {
        case .checking, .unreachable:
            EmptyView()
        case .game(let game):
            NavigationLink("Resume online game") { OnlineBoardScreen(game: game, access: access) }
            if game.reply?.game.state == .finished, !signed.outage {
                NavigationLink("Join game") { OnlineJoinScreen(access: access) }
            }
        case .pendingJoin:
            NavigationLink("Resume online game") { OnlineJoinScreen(access: access) }
        case .none:
            if !signed.outage {
                NavigationLink("Join game") { OnlineJoinScreen(access: access) }
            }
        case .gone(let removal):
            Text(Self.removalText(removal))
            if !signed.outage {
                NavigationLink("Join game") { OnlineJoinScreen(access: access) }
            }
        }
        Button("Change name") {
            access.beginRename()
            showingName = true
        }
        Button("Sign out") { Task { await access.signOut() } }
    }

    static func removalText(_ removal: OnlineAccess.GameRemoval) -> String {
        switch removal {
        case .expired: String(localized: "Your waiting game expired.")
        case .cancelled: String(localized: "Your waiting game was cancelled.")
        case .removed: String(localized: "This game is no longer available.")
        }
    }
}
