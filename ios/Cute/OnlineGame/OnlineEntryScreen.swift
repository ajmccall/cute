import SwiftUI

/// Online play (design 1.3 and 1.4; the sign-in states are best effort from 12.2): the headline, what the confirmed
/// status says, Change name and Sign out, and the one next step as the primary button at the bottom.
struct OnlineEntryScreen: View {
    let access: OnlineAccess
    @Environment(\.scenePhase) private var scenePhase
    @State private var showingName = false

    private var isChoosingName: Bool {
        if case .choosingName = access.status { return true }
        return false
    }

    var body: some View {
        OutsideGameScreen(String(localized: "Online play")) {
            content
        } buttons: {
            nextStep
        }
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

    // MARK: Body block

    @ViewBuilder private var content: some View {
        switch access.status {
        case .checkingSignIn, .choosingName:
            EmptyView()
        case .signInUnreachable:
            OutsideGameParagraph(String(localized: "Couldn’t reach the online game service."))
        case .signingIn:
            OutsideGameParagraph(String(localized: "Signing in…"))
        case .signedOut(let notice):
            if let notice { OutsideGameParagraph(SignedOutMessage.text(notice)) }
        case .signedIn(let signed):
            signedInContent(signed)
        }
    }

    @ViewBuilder private func signedInContent(_ signed: OnlineAccess.SignedIn) -> some View {
        if signed.outage {
            OutsideGameParagraph(String(localized: "Couldn’t reach the online game service."))
        }
        switch signed.game {
        case .game(let game):
            if let reply = game.reply { ResumeBlock(reply: reply) }
        case .gone(let removal):
            OutsideGameParagraph(Self.removalText(removal))
        case .checking, .unreachable, .pendingJoin, .none:
            EmptyView()
        }
        Button("Change name") {
            access.beginRename()
            showingName = true
        }
        .secondaryButton()
        Button("Sign out") { Task { await access.signOut() } }
            .secondaryButton()
    }

    // MARK: Bottom buttons

    @ViewBuilder private var nextStep: some View {
        switch access.status {
        case .checkingSignIn, .choosingName:
            EmptyView()
        case .signInUnreachable:
            Button("Retry") { Task { await access.retrySignIn() } }
                .primaryButton()
        case .signingIn:
            Button("Sign in with Google") {}
                .primaryButton()
                .disabled(true)
        case .signedOut(let notice):
            switch notice {
            case .serviceUnreachable:
                Button("Retry") { Task { await access.retrySignIn() } }
                    .primaryButton()
            case .unreadable:
                Button("Retry") { Task { await access.open() } }
                    .primaryButton()
            case .invalidSignIn, .signInFailed, nil:
                Button("Sign in with Google") { Task { await access.signInWithGoogle() } }
                    .primaryButton()
            }
        case .signedIn(let signed):
            signedInNextStep(signed)
        }
    }

    @ViewBuilder private func signedInNextStep(_ signed: OnlineAccess.SignedIn) -> some View {
        if signed.outage {
            Button("Retry") { Task { await access.foreground() } }
                .primaryButton()
        }
        switch signed.game {
        case .checking, .unreachable:
            EmptyView()
        case .game(let game):
            NavigationLink("Resume online game") { OnlineBoardScreen(game: game, access: access) }
                .primaryButton()
            if game.reply?.game.state == .finished, !signed.outage {
                NavigationLink("Join game") { OnlineJoinScreen(access: access) }
                    .secondaryButton()
            }
        case .pendingJoin:
            NavigationLink("Resume online game") { OnlineJoinScreen(access: access) }
                .primaryButton()
        case .none, .gone:
            if !signed.outage {
                NavigationLink("Join game") { OnlineJoinScreen(access: access) }
                    .primaryButton()
            }
        }
    }

    static func removalText(_ removal: OnlineAccess.GameRemoval) -> String {
        switch removal {
        case .expired: String(localized: "Your waiting game expired.")
        case .cancelled: String(localized: "Your waiting game was cancelled.")
        case .removed: String(localized: "This game is no longer available.")
        }
    }
}

/// The held seat on Resume (design 1.4): your colour, your captured name and colour, and the game's confirmed
/// status, read together as one element.
private struct ResumeBlock: View {
    let reply: OnlineGameReply

    var body: some View {
        OutsideGameRuledBlock {
            ColourSquare(side: reply.seat, size: Theme.cubeStrip)
            VStack(alignment: .leading, spacing: Theme.space1) {
                if let identity {
                    Text(identity)
                        .typeStyle(.label)
                        .foregroundStyle(Theme.ink)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityLabel(identity)
                }
                Text(status)
                    .typeStyle(.body)
                    .foregroundStyle(Theme.ink)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("resumeGame")
    }

    /// Your captured name and colour, as the waiting screen gives them.
    private var identity: String? {
        reply.game.names.name(for: reply.seat).map { OnlineBoardText.waitingIdentity(side: reply.seat, name: $0) }
    }

    /// What the board would say: whose turn, the double or the result; while waiting or deciding, that state.
    private var status: String {
        if let status = reply.status { return BoardText.status(status) }
        switch reply.game.state {
        case .waiting: return String(localized: "Waiting for an opponent")
        default: return OnlineBoardText.automaticTitle
        }
    }
}
