import SwiftUI

/// Online play (design 1.3 and 1.4; the sign-in states are best effort from 12.2): the headline, what the confirmed
/// status says, the target choice whenever Play is available, Change name and Sign out, and the one next step at the
/// bottom. Play submits the selected target; Resume opens the confirmed match or checks a pending join.
struct OnlineEntryScreen: View {
    let access: OnlineAccess
    @Environment(\.scenePhase) private var scenePhase
    @State private var showingName = false
    @State private var chosenTarget = OnlineTarget.initial
    @State private var destination: Destination?

    private enum Destination: Hashable {
        case play(OnlineTarget)
        case resumeGame
        case resumePending
    }

    private var isChoosingName: Bool {
        if case .choosingName = access.status { return true }
        return false
    }

    /// Whether a signed-in Player is offered Play and the target choice: no outage, and the match absent, over or
    /// gone with no join or cancellation unresolved (online-game#C59, C61).
    private static func canPlay(_ signed: OnlineAccess.SignedIn) -> Bool {
        guard !signed.outage else { return false }
        switch signed.game {
        case .none, .gone: return true
        case .game(let game): return game.canQueueFromEntry
        case .checking, .unreachable, .pendingJoin: return false
        }
    }

    private var canPlay: Bool {
        guard case .signedIn(let signed) = access.status else { return false }
        return Self.canPlay(signed)
    }

    var body: some View {
        OutsideGameScreen(String(localized: "Online play")) {
            content
        } buttons: {
            nextStep
        }
        .namedOnBack("Online play")
        .navigationDestination(isPresented: $showingName) { OnlineNameScreen(access: access) }
        .navigationDestination(item: $destination) { destination in
            switch destination {
            case .play(let target):
                OnlineJoinScreen(access: access, target: target, onReturn: returnToPlay)
            case .resumeGame:
                OnlineJoinScreen(access: access, game: access.signedInGame, onReturn: returnToPlay)
            case .resumePending:
                OnlineJoinScreen(access: access, onReturn: returnToPlay)
            }
        }
        .task(id: scenePhase) {
            guard scenePhase == .active else { return }
            await access.entryAppeared()
        }
        .onChange(of: scenePhase) { _, phase in
            if phase != .active { chosenTarget = .initial }
        }
        .onChange(of: canPlay) { _, can in
            if can { chosenTarget = .initial }
        }
        .onAppear { if isChoosingName { showingName = true } }
        .onChange(of: isChoosingName) { _, choosing in
            if choosing { showingName = true }
            else if showingName { showingName = false }
        }
        .onChange(of: showingName) { _, showing in
            if showing { chosenTarget = .initial }
            else if isChoosingName { access.cancelNameChoice() }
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
            ResumeBlock(game: game)
        case .gone(let removal):
            OutsideGameParagraph(Self.removalText(removal))
        case .checking, .unreachable, .pendingJoin, .none:
            EmptyView()
        }
        if canPlay {
            OnlineTargetChoice(selection: $chosenTarget)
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
        case .game:
            Button("Resume online match") { open(.resumeGame) }
                .primaryButton()
            if Self.canPlay(signed) {
                Button(OnlineBoardText.play) { open(.play(chosenTarget)) }
                    .secondaryButton()
            }
        case .pendingJoin:
            Button("Resume online match") { open(.resumePending) }
                .primaryButton()
        case .none, .gone:
            if Self.canPlay(signed) {
                Button(OnlineBoardText.play) { open(.play(chosenTarget)) }
                    .primaryButton()
            }
        }
    }

    /// Leaves Online play for a pushed destination, discarding any selection not yet submitted (online-game#C59).
    private func open(_ destination: Destination) {
        chosenTarget = .initial
        self.destination = destination
    }

    /// Returns to Online play with a fresh choice, after Play again or a confirmed cancellation, expiry or removal.
    private func returnToPlay() {
        chosenTarget = .initial
        destination = nil
    }

    static func removalText(_ removal: OnlineAccess.GameRemoval) -> String {
        switch removal {
        case .expired: String(localized: "Your waiting game expired.")
        case .cancelled: String(localized: "Your waiting game was cancelled.")
        case .removed: String(localized: "This match is no longer available.")
        }
    }
}

/// The held seat on Resume (design 1.4): your colour beside the confirmed game's status, read as one element. Before
/// pairing, no assigned colour is shown or announced (online-game#C32): a waiting match shows only its status.
private struct ResumeBlock: View {
    let game: OnlineGame

    var body: some View {
        if let reply = game.reply, let status = game.resumeStatus {
            OutsideGameRuledBlock {
                if reply.game.state != .waiting {
                    ColourSquare(side: reply.seat, size: Theme.cubeStrip)
                }
                Text(status)
                    .typeStyle(.seat)
                    .foregroundStyle(Theme.ink)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("resumeGame")
            .background(ClockCountdown(clocks: game.clocks, onBoard: false))
        }
    }
}
