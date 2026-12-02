import SwiftUI

struct OnlineEntryScreen: View {
    let access: OnlineAccess
    #if DEBUG
    @State private var showingCheckpoint = false
    #endif
    var body: some View {
        List {
            if let game = access.game {
                NavigationLink("Resume online game") { OnlineBoardScreen(game: game) }
            } else if access.seatUnreadable {
                Text("Couldn’t open your saved seat.")
                Button("Retry") { access.open() }
            } else if access.hasPendingJoin {
                NavigationLink("Resume online game") { OnlineJoinScreen(access: access) }
            } else {
                NavigationLink("Join game") { OnlineJoinScreen(access: access) }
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
    @Environment(\.scenePhase) private var scenePhase

    private var rows: [[Square]] {
        let white = game.reply?.seat != "black"
        let ranks = white ? Array((0..<8).reversed()) : Array(0..<8)
        let files = white ? Array(0..<8) : Array((0..<8).reversed())
        return ranks.map { rank in files.map { Square(file: $0, rank: rank)! } }
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                connectionStatus
                if game.actionRejected { Text("Action not applied.") }
                if let reply = game.reply { Text(BoardText.stake(reply.game.stake)) }
                if let position = game.position {
                    Text(boardStatus(position))
                        .font(.title2.weight(.semibold))
                        .accessibilityIdentifier("online-status")
                    Grid(horizontalSpacing: 0, verticalSpacing: 0) {
                        ForEach(rows, id: \.self) { row in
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
                } else if game.reply?.game.state == "waiting" {
                    Text("Waiting for Black")
                }
            }
            .padding(.vertical)
        }
        .navigationTitle("Online play")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: scenePhase) {
            guard scenePhase == .active else { game.suspend(); return }
            await OnlineRefreshLoop(game: game, clock: TwoSecondOnlinePollingClock()).run()
        }
        .onDisappear { game.suspend() }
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

    private func boardStatus(_ position: Position) -> String {
        if let offer = game.reply?.game.pendingDouble, let responder = PieceColor(rawValue: offer.responder) {
            let side = BoardText.side(responder)
            return game.reply?.seat == offer.offerer
                ? String(localized: "Waiting for \(side) to answer the double")
                : String(localized: "\(side), answer the double")
        }
        if let result = game.reply?.game.result {
            let reason = switch result.reason {
            case "checkmate": String(localized: "Checkmate")
            case "stalemate": String(localized: "Stalemate")
            case "insufficientMaterial": String(localized: "Insufficient material")
            case "resignation": String(localized: "Resignation")
            case "doubleDeclined": String(localized: "Double declined")
            default: String(localized: "Game finished")
            }
            if let winner = result.winner.flatMap(PieceColor.init(rawValue:)) {
                let side = BoardText.side(winner)
                return String(localized: "\(side) wins · \(reason)")
            }
            return String(localized: "Draw · \(reason)")
        }
        let side = BoardText.side(position.sideToMove)
        return game.reply?.game.inCheck == true ? String(localized: "\(side) to move · Check") : String(localized: "\(side) to move")
    }

    @ViewBuilder private var connectionStatus: some View {
        switch game.connection {
        case .checking: Text("Checking game…")
        case .unconfirmed: Text("Checking your action…")
        case .current: EmptyView()
        case .disconnected:
            VStack {
                Text("Couldn’t confirm the latest game state.")
                if game.position != nil { Text("Last confirmed position") }
                Button("Retry") { Task { await game.refresh() } }
            }
        }
    }
}
