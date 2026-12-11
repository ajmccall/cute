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

    /// The board from `seat`'s side: its own pieces nearest the player.
    private func rows(for seat: PieceColor) -> [[Square]] {
        let white = seat == .white
        let ranks = white ? Array((0..<8).reversed()) : Array(0..<8)
        let files = white ? Array(0..<8) : Array((0..<8).reversed())
        return ranks.map { rank in files.map { Square(file: $0, rank: rank)! } }
    }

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
                    Text(BoardText.stake(reply.game.stake))
                    if reply.game.state != .finished {
                        if reply.game.isAtMaximumStake {
                            Text("Maximum stake reached")
                        } else if let doubler = reply.game.nextDoubler {
                            let side = BoardText.side(doubler)
                            Text("Only \(side) can offer")
                        } else {
                            Text("Either player can offer")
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
                    Text(boardStatus(snapshot, seat: reply.seat, position: position))
                        .font(.title2.weight(.semibold))
                        .accessibilityIdentifier("online-status")
                    if let award = snapshot.award {
                        Text(Self.award(award, spoken: false))
                            .font(.body)
                            .fixedSize(horizontal: false, vertical: true)
                            .accessibilityLabel(Self.award(award, spoken: true))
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
                    let seat = reply.seat
                    let captures = snapshot.captures
                    let lead = MaterialLead(in: position)
                    CapturesView(side: seat.opponent, captures: captures, lead: lead)
                    Grid(horizontalSpacing: 0, verticalSpacing: 0) {
                        ForEach(rows(for: seat), id: \.self) { row in
                            GridRow {
                                ForEach(row, id: \.self) { square in
                                    SquareView(square: square, piece: position[square], isSelected: game.selection == square, isDestination: game.destinations.contains(square)) {
                                        if game.destinations.contains(square) {
                                            Task { await game.move(to: square) }
                                        } else { game.tap(square) }
                                    }
                                }
                            }
                        }
                    }
                    .aspectRatio(1, contentMode: .fit)
                    .accessibilityElement(children: .contain)
                    .accessibilityLabel("Chessboard")
                    .accessibilityIdentifier("online-board")
                    CapturesView(side: seat, captures: captures, lead: lead)
                    if game.canResign {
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
            guard scenePhase == .active else { game.suspend(); return }
            await OnlineRefreshLoop(game: game, clock: TwoSecondOnlinePollingClock()).run()
        }
        .onDisappear { game.suspend() }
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

    private static func award(_ award: PointAward, spoken: Bool) -> String {
        switch award {
        case .win(let winner, let stake):
            let side = BoardText.side(winner)
            let points = BoardText.total(Points(stake), spoken: spoken)
            return String(localized: "\(side) earns \(points).")
        case .split(let stake):
            let points = BoardText.total(Points(halves: stake), spoken: spoken)
            return String(localized: "Each player earns \(points).")
        }
    }

    private func boardStatus(_ snapshot: OnlineSnapshot, seat: PieceColor, position: Position) -> String {
        if let offer = snapshot.pendingDouble {
            let side = BoardText.side(offer.responder)
            return seat == offer.offerer
                ? String(localized: "Waiting for \(side) to answer the double")
                : String(localized: "\(side), answer the double")
        }
        switch snapshot.result {
        case .win(let winner, let reason):
            let side = BoardText.side(winner)
            let reason = switch reason {
            case .checkmate: String(localized: "Checkmate")
            case .resignation: String(localized: "Resignation")
            case .doubleDeclined: String(localized: "Double declined")
            case .automaticDouble: String(localized: "Opponent stopped at automatic double")
            }
            return String(localized: "\(side) wins · \(reason)")
        case .draw(let reason):
            let reason = switch reason {
            case .stalemate: String(localized: "Stalemate")
            case .insufficientMaterial: String(localized: "Insufficient material")
            case .agreement: String(localized: "Agreement")
            case .automaticDouble: String(localized: "Both stopped at automatic double")
            }
            return String(localized: "Draw · \(reason)")
        case nil:
            let side = BoardText.side(position.sideToMove)
            return snapshot.inCheck == true ? String(localized: "\(side) to move · Check") : String(localized: "\(side) to move")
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
