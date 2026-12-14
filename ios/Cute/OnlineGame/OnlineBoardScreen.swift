import SwiftUI

struct OnlineEntryScreen: View {
    let access: OnlineAccess
    #if DEBUG
    @State private var showingCheckpoint = false
    #endif
    var body: some View {
        List {
            switch access.status {
            case .seat(let game):
                NavigationLink("Resume online game") { OnlineBoardScreen(game: game, access: access) }
            case .cannotRead:
                Text("Couldn’t open your saved seat.")
                Button("Retry") { access.open() }
            case .pendingJoin:
                NavigationLink("Resume online game") { OnlineJoinScreen(access: access) }
            case .noSeat, .joinNotSent, .inviteRefused, .gameRemoved, .gameExpired:
                NavigationLink("Join game") { OnlineJoinScreen(access: access) }
            case .checking:
                EmptyView()
            }
            #if DEBUG
            Button("Connection checkpoint") { showingCheckpoint = true }
                .foregroundStyle(.primary)
            #endif
        }
        #if DEBUG
        .fullScreenCover(isPresented: $showingCheckpoint) { OnlineCheckpointView(access: access) }
        #endif
        .navigationTitle("Online play")
    }
}

struct OnlineBoardScreen: View {
    let game: OnlineGame
    let access: OnlineAccess
    @Environment(\.scenePhase) private var scenePhase
    @State private var joiningFreshGame = false
    @State private var discardFailed = false
    @State private var confirmingResignation = false

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                connectionStatus
                if game.actionRejected { Text("Action not applied.") }
                if let reply = game.reply {
                    if reply.game.state == .waiting {
                        Text("Waiting for an opponent")
                        if reply.seat == .white { Text("You are White") }
                        else { Text("You are Black") }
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
                    Button("Join another game") {
                        Task {
                            await access.joinAfterFinished(game)
                            if case .noSeat = access.status { discardFailed = false; joiningFreshGame = true }
                            else { discardFailed = true }
                        }
                    }.buttonStyle(.bordered).tint(.primary)
                    if discardFailed { Text("Couldn’t confirm the latest game state. Try again.") }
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
                } else if game.reply?.game.state == .waiting {
                    Text("Waiting for Black")
                }
            }
            .padding(.vertical)
        }
        .navigationTitle("Online play")
        .navigationDestination(isPresented: $joiningFreshGame) { OnlineJoinScreen(access: access) }
        .navigationBarTitleDisplayMode(.inline)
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
                Button("Join game") {
                    Task {
                        switch await access.releaseRemovedGame(game) {
                        case .discarded:
                            discardFailed = false
                            joiningFreshGame = true
                        case .failed: discardFailed = true
                        case .notRemoved: break
                        }
                    }
                }
                .buttonStyle(.bordered).tint(.primary)
                if discardFailed { Text("Couldn’t open your saved seat.") }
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
