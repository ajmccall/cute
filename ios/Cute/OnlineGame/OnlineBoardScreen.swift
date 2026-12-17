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

struct OnlineNameScreen: View {
    let access: OnlineAccess
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""
    @State private var loaded = false
    @FocusState private var editingName: Bool

    private var choice: OnlineAccess.NameChoice? {
        if case .choosingName(let choice) = access.status { return choice }
        return nil
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                if let choice {
                    Text("Name")
                        .font(.headline)
                    TextField("Name", text: $text)
                        .textFieldStyle(.roundedBorder)
                        .textInputAutocapitalization(.words)
                        .focused($editingName)
                        .accessibilityLabel("Name")
                    Text("Use 1–20 characters, including at least one letter or number. Spaces, hyphens, apostrophes and full stops are allowed.")
                        .fixedSize(horizontal: false, vertical: true)
                    if let error = access.nameError {
                        VStack(alignment: .leading, spacing: 8) {
                            Text(Self.errorText(error))
                                .fixedSize(horizontal: false, vertical: true)
                            switch error {
                            case .unreachable, .unreadable:
                                Button("Retry") { Task { await access.saveName(text) } }
                            case .taken, .invalid:
                                EmptyView()
                            }
                        }
                    }
                    VStack(alignment: .leading, spacing: 12) {
                        Button("Save name") {
                            editingName = false
                            Task { await access.saveName(text) }
                        }
                        .disabled(access.savingName)
                        Button("Sign out") { Task { await access.signOut() } }
                    }
                    .buttonStyle(.bordered)
                    .tint(.primary)
                }
            }
            .font(.body)
            .padding()
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .tint(.primary)
        .navigationTitle(choice?.isInitial == true ? String(localized: "Choose your name") : String(localized: "Change name"))
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            if !loaded, let choice { text = choice.prefilled; loaded = true }
        }
        .onChange(of: choice == nil) { _, finished in
            if finished { dismiss() }
        }
        .onChange(of: access.nameError) { _, error in
            if let error { AccessibilityNotification.Announcement(Self.errorText(error)).post() }
        }
    }

    private static func errorText(_ error: OnlineAccess.NameError) -> String {
        switch error {
        case .taken: String(localized: "That name is taken.")
        case .invalid: String(localized: "Enter a name that follows the rules.")
        case .unreachable: String(localized: "Couldn’t reach the online game service.")
        case .unreadable: String(localized: "Couldn’t open your saved sign-in.")
        }
    }
}

/// Shown instead of game data once a check confirms the saved sign-in is invalid.
struct SignedOutMessage: View {
    let notice: OnlineAccess.SignedOutNotice

    var body: some View {
        Text(text)
    }

    private var text: String {
        switch notice {
        case .invalidSignIn: String(localized: "You’ve been signed out. Sign in again to continue.")
        case .signInFailed: String(localized: "Couldn’t sign in with Google. Try again.")
        case .serviceUnreachable: String(localized: "Couldn’t reach the online game service.")
        case .unreadable: String(localized: "Couldn’t open your saved sign-in.")
        }
    }
}

struct OnlineBoardScreen: View {
    let game: OnlineGame
    let access: OnlineAccess
    @Environment(\.scenePhase) private var scenePhase
    @State private var joiningFreshGame = false
    @State private var confirmingResignation = false

    var body: some View {
        Group {
            if let notice = access.signedOutNotice {
                SignedOutMessage(notice: notice)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                boardContent
            }
        }
        .navigationTitle("Online play")
        .navigationBarTitleDisplayMode(.inline)
    }

    private var boardContent: some View {
        ScrollView {
            VStack(spacing: 16) {
                connectionStatus
                if game.actionRejected { Text("Action not applied.") }
                if let reply = game.reply {
                    if reply.game.state == .waiting {
                        Text("Waiting for an opponent")
                            .font(.title2.weight(.semibold))
                            .accessibilityAddTraits(.isHeader)
                        if let name = reply.game.names.name(for: reply.seat) {
                            Text(OnlineBoardText.waitingIdentity(side: reply.seat, name: name))
                                .font(.body)
                                .accessibilityIdentifier("waitingIdentity")
                        }
                        if game.connection == .current {
                            Button("Cancel waiting") { Task { await game.cancelWaiting() } }
                                .buttonStyle(.bordered).tint(.primary)
                        }
                    }
                    // A pending automatic decision shows both stakes in its own panel, and neither seat may offer.
                    if reply.game.state != .awaitingAutomatic {
                        Text(BoardText.stake(reply.game.stake))
                        if reply.game.state != .finished {
                            Text(BoardText.doubleRight(stake: reply.game.stake, nextDoubler: reply.game.nextDoubler))
                        }
                    }
                }
                if game.connection == .current, game.reply?.game.state == .finished {
                    Button("Join another game") { joiningFreshGame = true }
                        .buttonStyle(.bordered).tint(.primary)
                }
                if let reply = game.reply, let position = reply.game.position {
                    let snapshot = reply.game
                    // A pending automatic decision has no turn or check to report: its panel says what is at
                    // stake and what this seat chose, and announcing a move beside it would be untrue.
                    if let status = reply.status {
                        Text(BoardText.status(status))
                            .font(.title2.weight(.semibold))
                            .accessibilityAddTraits(.isHeader)
                            .accessibilityIdentifier("online-status")
                            .onChange(of: BoardText.announcement(status, award: snapshot.award)) { _, announcement in
                                AccessibilityNotification.Announcement(announcement).post()
                            }
                    }
                    if let award = snapshot.award {
                        Text(BoardText.award(award, spoken: false))
                            .font(.body)
                            .fixedSize(horizontal: false, vertical: true)
                            .accessibilityLabel(BoardText.award(award, spoken: true))
                    }
                    if let offer = snapshot.pendingDouble {
                        Text(BoardText.takeEffect(stake: snapshot.stake))
                        Text(BoardText.declineEffect(offerer: offer.offerer, stake: snapshot.stake, endsMatch: false))
                        if game.canAnswerDouble {
                            HStack {
                                Button("Take") { Task { await game.answerDouble(take: true) } }
                                Button("Decline") { Task { await game.answerDouble(take: false) } }
                            }
                            .buttonStyle(.bordered).tint(.primary)
                        }
                    }
                    if snapshot.state == .awaitingAutomatic, let decision = snapshot.pendingAutomatic {
                        AutomaticDecisionPanel(decision: decision, canAnswer: game.canAnswerAutomatic,
                                               answer: { answer in Task { await game.answerAutomatic(answer) } })
                    }
                    if snapshot.state != .waiting, let opponentName = snapshot.names.opponentName(of: reply.seat) {
                        Text(OnlineBoardText.opponentIdentity(name: opponentName, side: reply.seat.opponent))
                            .font(.headline)
                            .fixedSize(horizontal: false, vertical: true)
                            .accessibilityIdentifier("opponentIdentity")
                    }
                    let lead = MaterialLead(in: position)
                    CapturesView(side: reply.seat.opponent, captures: snapshot.captures, lead: lead)
                    BoardView(position: position, sideAtBottom: reply.seat, selection: game.selection,
                              destinations: game.destinations) { square in
                        if game.destinations.contains(square) {
                            Task { await game.move(to: square) }
                        } else { game.tap(square) }
                    }
                    CapturesView(side: reply.seat, captures: snapshot.captures, lead: lead)
                    // While the decision is pending no other game action is possible; its resolution stays
                    // readable beside the resumed or final board, without an acknowledgement.
                    if snapshot.state != .awaitingAutomatic, game.canResign {
                        VStack {
                            Button("Offer double") { Task { await game.offerDouble() } }
                                .foregroundStyle(.primary)
                                .disabled(!game.canOfferDouble)
                            Button("Resign") { confirmingResignation = true }
                        }
                        .font(.body)
                        .buttonStyle(.bordered).tint(.primary)
                        .padding(.horizontal)
                    }
                    if let outcome = snapshot.automaticOutcome {
                        AutomaticResolutionPanel(outcome: outcome)
                    }
                }
            }
            .padding(.vertical)
        }
        .navigationDestination(isPresented: $joiningFreshGame) { OnlineJoinScreen(access: access) }
        .task(id: scenePhase) {
            guard scenePhase == .active else { return }
            await game.refreshWhileVisible()
        }
        .alert(BoardText.confirmResign(game.position?.sideToMove ?? .white), isPresented: $confirmingResignation) {
            Button("Confirm", role: .destructive) { Task { await game.resign() } }
            Button("Cancel", role: .cancel) { }
        }
        .alert("Promote pawn", isPresented: Binding(get: { !game.promotionChoices.isEmpty }, set: { if !$0 { game.cancelPromotion() } })) {
            ForEach(game.promotionChoices, id: \.self) { kind in
                Button(BoardText.promotionChoice(kind)) {
                    if let action = game.preparePromotion(kind) {
                        Task { await game.submitPreparedPromotion(action) }
                    }
                }
            }
            Button("Cancel", role: .cancel) { game.cancelPromotion() }
        }
    }

    @ViewBuilder private var connectionStatus: some View {
        switch game.connection {
        case .checking, .unconfirmed:
            VStack {
                if game.connection == .checking { Text("Checking game…") }
                else { Text("Checking your action…") }
                if game.position != nil { Text("Last confirmed position") }
            }
        case .current: EmptyView()
        case .unavailable:
            VStack {
                if game.cancelled { Text("Your waiting game was cancelled.") }
                else if game.expired { Text("Your waiting game expired.") }
                else { Text("This game is no longer available.") }
                Button("Join game") { joiningFreshGame = true }
                    .buttonStyle(.bordered).tint(.primary)
            }
        case .disconnected:
            VStack {
                Text("Couldn’t confirm the latest game state.")
                if game.position != nil { Text("Last confirmed position") }
                Button("Retry") { Task { await game.refresh() } }
                    .buttonStyle(.bordered).tint(.primary)
            }
        }
    }
}

/// The automatic decision: its title, both stakes, the same consequences for both seats, and Continue / Stop
/// for a seat that has not answered. A confirmed answer replaces the choices with this seat's own choice and a
/// wait that never names the other seat's.
private struct AutomaticDecisionPanel: View {
    let decision: OnlineSnapshot.AutomaticDecision
    let canAnswer: Bool
    let answer: (OnlineAutomaticAnswer) -> Void

    private var confirmed: OnlineAutomaticAnswer? { decision.yourAnswer }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(OnlineBoardText.automaticTitle)
                .font(.headline)
                .accessibilityAddTraits(.isHeader)
                .accessibilityIdentifier("automaticTitle")
            Text(BoardText.stake(decision.currentStake))
                .accessibilityIdentifier("automaticStake")
            if let confirmed {
                Text(OnlineBoardText.ownChoice(confirmed))
                    .accessibilityIdentifier("automaticOwnChoice")
                Text(OnlineBoardText.automaticWaiting)
                    .accessibilityIdentifier("automaticWaiting")
            } else {
                Text(OnlineBoardText.automaticQuestion(proposed: decision.proposedStake))
                    .accessibilityIdentifier("automaticQuestion")
            }
            // The same explanation for both seats, one sentence to a line so it wraps rather than shrinking at
            // the largest text size, and one element so VoiceOver reads it with the half in words.
            VStack(alignment: .leading, spacing: 4) {
                Text(OnlineBoardText.automaticBothContinueEffect(proposed: decision.proposedStake))
                Text(OnlineBoardText.automaticOneContinuesEffect(stake: decision.currentStake))
                Text(OnlineBoardText.automaticBothStopEffect(stake: decision.currentStake, spoken: false))
            }
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(BoardText.automaticEffects(stake: decision.currentStake, spoken: true))
            .accessibilityIdentifier("automaticEffects")
            if canAnswer {
                HStack(spacing: 12) {
                    Button(OnlineBoardText.choiceName(.continuePlay)) { answer(.continuePlay) }
                    Button(OnlineBoardText.choiceName(.stop)) { answer(.stop) }
                }
                .gameActionStyle()
            }
        }
        .font(.body)
        .frame(maxWidth: .infinity, alignment: .leading)
        .panelStyle()
    }
}

/// The resolved decision: both choices and, when both continued, the stake play has resumed at. The final result
/// and its award are the board's own status beside it; nothing here needs dismissing.
private struct AutomaticResolutionPanel: View {
    let outcome: OnlineSnapshot.AutomaticOutcome

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(OnlineBoardText.automaticChoices(white: outcome.choices.white, black: outcome.choices.black))
                .accessibilityIdentifier("automaticChoices")
            if outcome.outcome == .bothContinued {
                Text(OnlineBoardText.automaticContinued(stake: outcome.proposedStake))
                    .accessibilityIdentifier("automaticContinued")
            }
        }
        .font(.body)
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: .infinity, alignment: .leading)
        .panelStyle()
    }
}
