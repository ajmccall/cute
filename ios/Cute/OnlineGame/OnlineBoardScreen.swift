import SwiftUI

struct OnlineBoardScreen: View {
    let game: OnlineGame
    @Environment(\.scenePhase) private var scenePhase
    let joinMatch: () -> Void
    @State private var resignation: OnlineSnapshot?
    @State private var leavingMatch: OnlineSnapshot?

    var body: some View {
        boardContent
            .navigationTitle("Online play")
            .navigationBarTitleDisplayMode(.inline)
    }

    private var boardContent: some View {
        ScrollView {
            VStack(spacing: 16) {
                connectionStatus
                if game.actionRejected { Text("Action not applied.") }
                if game.queueMoveTooLate {
                    Text(OnlineBoardText.queueMoveTooLate)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("queueMoveTooLate")
                }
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
                        if reply.game.state == .playing || reply.game.state == .awaitingDouble || reply.game.state == .waiting {
                            Text(BoardText.doubleRight(stake: reply.game.stake, nextDoubler: reply.game.nextDoubler))
                        }
                    }
                }
                if let reply = game.reply, let position = reply.game.position {
                    let snapshot = reply.game
                    if snapshot.state != .waiting {
                        Text(OnlineBoardText.matchScore(snapshot.match, seat: reply.seat, spoken: false))
                            .fixedSize(horizontal: false, vertical: true)
                            .accessibilityLabel(OnlineBoardText.matchScore(snapshot.match, seat: reply.seat, spoken: true))
                            .accessibilityIdentifier("onlineMatchScore")
                        matchStatus(reply)
                    }
                    // A pending automatic decision has no turn or check to report: its panel says what is at
                    // stake and what this seat chose, and announcing a move beside it would be untrue.
                    if let status = reply.status {
                        Text(BoardText.status(status, online: true))
                            .font(.title2.weight(.semibold))
                            .accessibilityAddTraits(.isHeader)
                            .accessibilityIdentifier("online-status")
                    }
                    if snapshot.state == .playing, game.drawDeclined, !game.queueMoveTooLate {
                        Text(OnlineBoardText.drawDeclined)
                            .font(.body)
                            .fixedSize(horizontal: false, vertical: true)
                            .accessibilityIdentifier("drawDeclined")
                    }
                    if let award = snapshot.award {
                        Text(BoardText.award(award, spoken: false))
                            .font(.body)
                            .fixedSize(horizontal: false, vertical: true)
                            .accessibilityLabel(BoardText.award(award, spoken: true))
                    }
                    if snapshot.state == .awaitingDouble, let offer = snapshot.pendingDouble {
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
                    if snapshot.state == .awaitingDraw, let draw = snapshot.pendingDraw {
                        DrawOfferPanel(reply: reply, draw: draw, game: game)
                    }
                    if snapshot.state != .waiting { playerColours(reply) }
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
                    if game.canResign {
                        VStack {
                            Button(OnlineBoardText.offerDrawAction) { Task { await game.offerDraw() } }
                                .foregroundStyle(.primary)
                                .disabled(!game.canOfferDraw)
                            Button("Offer double") { Task { await game.offerDouble() } }
                                .foregroundStyle(.primary)
                                .disabled(!game.canOfferDouble)
                            Button { resignation = snapshot } label: {
                                Text("Resign game").frame(minHeight: 44)
                            }
                        }
                        .font(.body)
                        .buttonStyle(.bordered).tint(.primary)
                        .padding(.horizontal)
                    }
                    if game.canLeaveMatch {
                        Button { leavingMatch = snapshot } label: {
                            Text("Leave match").frame(minHeight: 44)
                        }
                        .gameActionStyle()
                    }
                    if let outcome = snapshot.automaticOutcome {
                        AutomaticResolutionPanel(outcome: outcome)
                    }
                }
            }
            .padding(.vertical)
        }
        .onChange(of: game.reply?.game.match.result) { _, result in
            if let result, let seat = game.reply?.seat {
                AccessibilityNotification.Announcement(OnlineBoardText.matchResult(result, seat: seat)).post()
            }
        }
        .onChange(of: OnlineBoardText.statusAnnouncement(game.reply)) { _, text in
            if let text { AccessibilityNotification.Announcement(text).post() }
        }
        .onChange(of: OnlineBoardText.drawOfferAnnouncement(game.reply)) { _, text in
            if let text { AccessibilityNotification.Announcement(text).post() }
        }
        .onChange(of: OnlineBoardText.queuedMoveAnnouncement(game.reply)) { _, text in
            if let text { AccessibilityNotification.Announcement(text).post() }
        }
        .onChange(of: game.queueMoveTooLate) { _, tooLate in
            if tooLate { AccessibilityNotification.Announcement(OnlineBoardText.queueMoveTooLate).post() }
        }
        .task(id: scenePhase) {
            guard scenePhase == .active else { return }
            await game.refreshWhileVisible()
        }
        .alert("Resign this game?", isPresented: presenting($resignation), presenting: resignation) { snapshot in
            Button("Confirm", role: .destructive) { Task { await game.resign(snapshot) } }
            Button("Cancel", role: .cancel) { }
        } message: { snapshot in
            Text(OnlineBoardText.confirmResignation(stake: snapshot.stake))
        }
        .alert("Leave this match?", isPresented: presenting($leavingMatch), presenting: leavingMatch) { snapshot in
            Button("Confirm", role: .destructive) { Task { await game.leaveMatch(snapshot) } }
            Button("Cancel", role: .cancel) { }
        } message: { _ in
            Text("You will lose the match. No points are awarded for an unfinished game.")
        }
        .alert("Promote pawn", isPresented: Binding(get: { !game.promotionChoices.isEmpty }, set: { if !$0 { game.cancelPromotion() } })) {
            ForEach(game.promotionChoices, id: \.self) { kind in
                Button(BoardText.promotionChoice(kind)) {
                    if game.canQueueMove {
                        game.prepareQueuePromotion(kind)
                    } else if let action = game.preparePromotion(kind) {
                        Task { await game.submitPreparedPromotion(action) }
                    }
                }
            }
            Button("Cancel", role: .cancel) { game.cancelPromotion() }
        }
        .alert(OnlineBoardText.queueConfirmationTitle,
               isPresented: Binding(get: { game.queueCandidate != nil },
                                    set: { if !$0 { game.cancelQueueMove() } }),
               presenting: game.queueCandidate) { move in
            Button(OnlineBoardText.queueMoveAction) { Task { await game.confirmQueueMove(move) } }
            Button("Cancel", role: .cancel) { game.cancelQueueMove() }
        } message: { move in
            Text(OnlineBoardText.queueConfirmationMessage(move))
        }
    }

    private func presenting(_ snapshot: Binding<OnlineSnapshot?>) -> Binding<Bool> {
        Binding(get: { snapshot.wrappedValue != nil }, set: { if !$0 { snapshot.wrappedValue = nil } })
    }

    @ViewBuilder private func matchStatus(_ reply: OnlineGameReply) -> some View {
        let match = reply.game.match
        if let result = match.result {
            Text(OnlineBoardText.matchResult(result, seat: reply.seat))
                .font(.headline)
                .foregroundStyle(.primary)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
                .accessibilityIdentifier("onlineMatchResult")
            if game.canJoinAnotherMatch {
                Button(action: joinMatch) {
                    Text("Join another match").frame(minHeight: 44)
                }
                .gameActionStyle()
            }
        } else if let readiness = match.readiness {
            VStack {
                ForEach([reply.seat, reply.seat.opponent], id: \.self) { side in
                    if let name = reply.game.names.name(for: side) {
                        Text(OnlineBoardText.readiness(for: name, isReady: readiness[side]))
                            .fixedSize(horizontal: false, vertical: true)
                            .padding(.horizontal)
                    }
                }
                if readiness[reply.seat] {
                    Text("Waiting for your opponent")
                } else if game.canStartNextGame {
                    Button { Task { await game.startNextGame() } } label: {
                        Text("Next game").frame(minHeight: 44)
                    }
                    .gameActionStyle()
                }
            }
        }
    }

    private func playerColours(_ reply: OnlineGameReply) -> some View {
        VStack(spacing: 4) {
            if let name = reply.game.names.name(for: reply.seat) {
                Text(OnlineBoardText.playerIdentity(name: name, side: reply.seat))
                    .accessibilityIdentifier("onlineOwnColour")
            }
            if let name = reply.game.names.opponentName(of: reply.seat) {
                Text(OnlineBoardText.playerIdentity(name: name, side: reply.seat.opponent))
                    .accessibilityIdentifier("opponentIdentity")
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .padding(.horizontal)
        .font(.headline)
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
                else { Text("This match is no longer available.") }
                Button("Join match", action: joinMatch)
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

/// The open draw offer: the shared offer and its offerer's waiting status, or the recipient's award and explicit
/// Accept draw / Decline draw answers. The offerer's confirmed queue is shown only on the offerer's screen.
private struct DrawOfferPanel: View {
    let reply: OnlineGameReply
    let draw: OnlineSnapshot.DrawOffer
    let game: OnlineGame

    private var isOfferer: Bool { draw.offerer == reply.seat }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(OnlineBoardText.drawOffered(offerer: draw.offerer))
                .font(.headline)
                .accessibilityAddTraits(.isHeader)
                .accessibilityIdentifier("drawOffered")
            if isOfferer {
                Text(OnlineBoardText.drawWaiting)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("drawWaiting")
                if let queued = reply.game.queuedMove {
                    Text(OnlineBoardText.queuedMove(queued))
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("queuedMove")
                }
            } else {
                Text(BoardText.award(.split(reply.game.stake), spoken: false))
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityLabel(BoardText.award(.split(reply.game.stake), spoken: true))
                    .accessibilityIdentifier("drawAward")
                if game.canAnswerDraw {
                    HStack(spacing: 12) {
                        Button(OnlineBoardText.acceptDrawAction) { Task { await game.answerDraw(accept: true) } }
                        Button(OnlineBoardText.declineDrawAction) { Task { await game.answerDraw(accept: false) } }
                    }
                    .gameActionStyle()
                }
            }
        }
        .font(.body)
        .fixedSize(horizontal: false, vertical: true)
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
