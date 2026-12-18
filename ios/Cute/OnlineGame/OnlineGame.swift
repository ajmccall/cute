import Foundation
import Observation

/// The one choice an automatic decision offers each seat, on the wire as `continue` or `stop`.
enum OnlineAutomaticAnswer: String, Sendable {
    case continuePlay = "continue"
    case stop = "stop"
}

/// A seat's view of confirmed service state. Chess authority stays with the service.
@Observable final class OnlineGame {
    enum Connection { case checking, current, unconfirmed, disconnected, unavailable }
    private let service: OnlineService
    let id: String
    private let playerToken: String
    private let pendingStore: any OnlinePendingStore
    private let onInvalidCredential: (@MainActor () -> Void)?
    private let onRemoved: (@MainActor (String?) -> Void)?
    private var busy = false
    private var lifecycleGeneration = 0
    private var visits = 0
    private(set) var reply: OnlineGameReply?
    private(set) var connection: Connection = .checking
    private(set) var expired = false
    private(set) var cancelled = false
    private(set) var selection: Square?
    private(set) var actionRejected = false
    private var hasUnresolvedAction: Bool
    private var promotionDestination: Square?
    private(set) var promotionChoices: [PieceKind] = []

    init(service: OnlineService, matchID: String, playerToken: String, pendingStore: any OnlinePendingStore,
         initialReply: OnlineGameReply? = nil, hasUnresolvedAction: Bool = false,
         onInvalidCredential: (@MainActor () -> Void)? = nil,
         onRemoved: (@MainActor (String?) -> Void)? = nil) {
        self.service = service
        self.id = matchID
        self.playerToken = playerToken
        self.pendingStore = pendingStore
        self.hasUnresolvedAction = hasUnresolvedAction
        self.onInvalidCredential = onInvalidCredential
        self.onRemoved = onRemoved
        if let initialReply { try? accept(initialReply) }
    }

    var position: Position? { reply?.game.position }
    var canMove: Bool {
        connection == .current && reply?.game.state == .playing && position?.sideToMove == reply?.seat
    }
    var canAnswerDouble: Bool {
        connection == .current && reply?.game.state == .awaitingDouble && reply?.game.pendingDouble?.responder == reply?.seat
    }

    /// The live automatic decision, which both seats answer independently of the turn.
    var pendingAutomatic: OnlineSnapshot.AutomaticDecision? { reply?.game.pendingAutomatic }

    /// The most recent resolved decision, which the board shows without an acknowledgement.
    var automaticOutcome: OnlineSnapshot.AutomaticOutcome? { reply?.game.automaticOutcome }

    /// A seat answers once per decision: its own confirmed answer replaces the choices with waiting.
    var canAnswerAutomatic: Bool {
        connection == .current && reply?.game.state == .awaitingAutomatic && pendingAutomatic?.yourAnswer == nil
    }

    var canResign: Bool { canMove }

    var canOfferDouble: Bool {
        guard canMove, let game = reply?.game, !game.isAtMaximumStake else { return false }
        return game.nextDoubler == nil || game.nextDoubler == game.seat
    }

    var canStartNextGame: Bool {
        guard connection == .current, let game = reply?.game, game.state == .betweenGames else { return false }
        return game.match.readiness?[game.seat] == false
    }

    var canLeaveMatch: Bool {
        guard connection == .current, let state = reply?.game.state else { return false }
        return state != .waiting && state != .matchOver
    }

    var canQueueFromEntry: Bool { !hasUnresolvedAction && reply?.game.state == .matchOver }
    var canJoinAnotherMatch: Bool { connection == .current && canQueueFromEntry }

    func answerAutomatic(_ answer: OnlineAutomaticAnswer) async {
        guard canAnswerAutomatic, let game = reply?.game, let decision = pendingAutomatic else { return }
        let action = OnlineAction(actionId: UUID().uuidString, gameId: game.id, expectedRevision: game.revision,
                                  kind: "answerAutomatic", from: nil, to: nil, promotion: nil,
                                  decisionId: decision.decisionId, answer: answer.rawValue)
        await waitForRefresh()
        guard canAnswerAutomatic, pendingAutomatic?.decisionId == decision.decisionId else { return }
        await submitAction(action)
    }

    func answerDouble(take: Bool) async {
        guard canAnswerDouble, let game = reply?.game else { return }
        await submitDisplayedAction(take ? "take" : "decline", game: game)
    }

    func resign(_ game: OnlineSnapshot) async {
        guard canResign else { return }
        await submitDisplayedAction("resign", game: game)
    }

    func offerDouble() async {
        guard canOfferDouble, let game = reply?.game else { return }
        await submitDisplayedAction("offerDouble", game: game)
    }

    func startNextGame() async {
        guard canStartNextGame, let game = reply?.game else { return }
        let action = makeAction("nextGame", game: game)
        await waitForRefresh()
        // The other Player becoming ready does not invalidate this Player's choice for this finished game.
        guard canStartNextGame else { return }
        await submitAction(action)
    }

    func leaveMatch(_ displayedGame: OnlineSnapshot) async {
        await waitForRefresh()
        guard !Task.isCancelled, canLeaveMatch, let currentGame = reply?.game else { return }
        guard currentGame.id == displayedGame.id else {
            actionRejected = true
            return
        }
        // A poll may advance the revision without changing the displayed decision. Bind only the first send;
        // recovery must keep the exact action saved by submitAction.
        await submitAction(makeAction("leaveMatch", game: currentGame))
    }

    private func makeAction(_ kind: String, game: OnlineSnapshot) -> OnlineAction {
        OnlineAction(actionId: UUID().uuidString, gameId: game.id, expectedRevision: game.revision,
                     kind: kind, from: nil, to: nil, promotion: nil)
    }

    private func submitDisplayedAction(_ kind: String, game: OnlineSnapshot) async {
        await waitForRefresh()
        // If a poll overtook the tap or confirmation, report a rejected action instead of applying it to
        // a different board. These game actions are tied to the displayed revision.
        guard connection == .current else { return }
        guard reply?.game.revision == game.revision, reply?.game.id == game.id else {
            actionRejected = true
            return
        }
        await submitAction(makeAction(kind, game: game))
    }

    var destinations: Set<Square> {
        guard canMove, let selection, let game = reply?.game else { return [] }
        return Set(game.legalMoves.filter { $0.from == selection }.map(\.to))
    }

    /// The board is visible and active for as long as this runs. It refreshes on entry, then
    /// polls every two seconds while the game is available, until it is cancelled, when it
    /// suspends the board. The view's `.task` owns it (iOS rule 2.5). A visit that a later one
    /// has already superseded leaves the board alone.
    func refreshWhileVisible(clock: some Clock<Duration> = ContinuousClock()) async {
        visits += 1
        let visit = visits
        defer { if visit == visits { suspend() } }
        await refresh()
        while true {
            do { try await clock.sleep(for: .seconds(2)) } catch { return }
            if connection != .unavailable { await refresh(polling: true) }
        }
    }

    /// Entry and foreground return require a fresh confirmation. Routine polls retain the current
    /// view so a player can select while the request is in flight.
    func refresh(polling: Bool = false) async {
        if polling {
            guard !busy else { return }
        } else {
            lifecycleGeneration += 1
            connection = .checking
            selection = nil
            cancelPromotion()
        }
        await waitForRefresh()
        guard !Task.isCancelled else { return }
        busy = true
        let generation = lifecycleGeneration
        defer { busy = false }
        do {
            if let cancellation = try pendingStore.cancellation() {
                try await sendCancellation(cancellation, generation: generation)
            } else if let pending = try pendingStore.load() {
                hasUnresolvedAction = true
                try await send(pending, generation: generation)
            } else {
                let next = try await currentGame()
                guard !Task.isCancelled, generation == lifecycleGeneration else { return }
                try accept(next)
                connection = .current
            }
        } catch OnlineServiceError.server(let status, let code) where status == 410 && Self.removalCodes.contains(code ?? "") {
            guard !Task.isCancelled, generation == lifecycleGeneration else { return }
            markRemoved(code)
        } catch OnlineServiceError.server(let status, let code) where status == 401 && code == "invalidCredential" {
            guard !Task.isCancelled, generation == lifecycleGeneration else { return }
            connection = .disconnected
            onInvalidCredential?()
        } catch {
            guard !Task.isCancelled, generation == lifecycleGeneration else { return }
            selection = nil
            cancelPromotion()
            connection = .disconnected
        }
    }

    private static let removalCodes: Set<String> = ["gameRemoved", "gameExpired", "gameCancelled"]

    /// The Player's current game as this board's snapshot.
    private func currentGame() async throws -> OnlineGameReply {
        let snapshot = try await service.lookupGame(playerToken: playerToken)
        guard let snapshot else { throw OnlineServiceError.invalidResponse }
        return OnlineGameReply(seat: snapshot.seat, game: snapshot)
    }

    /// Cancellation is an explicit durable request, never implied by leaving the screen.
    func cancelWaiting() async {
        await waitForRefresh()
        guard !Task.isCancelled, !busy, connection == .current, reply?.game.state == .waiting else { return }
        busy = true
        let generation = lifecycleGeneration
        defer { busy = false }
        do {
            let id: String
            if let saved = try pendingStore.cancellation() {
                id = saved
            } else {
                id = UUID().uuidString.lowercased()
                try pendingStore.saveCancellation(id)
            }
            connection = .unconfirmed
            try await sendCancellation(id, generation: generation)
        } catch OnlineServiceError.server(let status, let code) where status == 410 && Self.removalCodes.contains(code ?? "") {
            guard !Task.isCancelled, generation == lifecycleGeneration else { return }
            markRemoved(code)
        } catch OnlineServiceError.server(let status, let code) where status == 401 && code == "invalidCredential" {
            guard !Task.isCancelled, generation == lifecycleGeneration else { return }
            connection = .disconnected
            onInvalidCredential?()
        } catch {
            guard generation == lifecycleGeneration else { return }
            connection = .disconnected
        }
    }

    private func markRemoved(_ code: String?) {
        expired = code == "gameExpired"
        cancelled = code == "gameCancelled"
        reply = nil
        selection = nil
        cancelPromotion()
        if let action = try? pendingStore.load() { try? pendingStore.clear(action) }
        hasUnresolvedAction = false
        try? pendingStore.clearCancellation()
        connection = .unavailable
        onRemoved?(code)
    }

    private func sendCancellation(_ id: String, generation: Int) async throws {
        let result = try await service.cancelWaiting(cancelID: id, playerToken: playerToken)
        switch result.outcome {
        case "cancelled":
            guard !Task.isCancelled, generation == lifecycleGeneration else { return }
            cancelled = true
            reply = nil
            selection = nil
            cancelPromotion()
            try? pendingStore.clearCancellation()
            connection = .unavailable
            onRemoved?("gameCancelled")
        case "matched":
            guard let seat = result.seat, let game = result.game, game.state != .waiting
            else { throw OnlineServiceError.invalidResponse }
            let next = OnlineGameReply(seat: seat, game: game)
            try validate(next)
            try pendingStore.clearCancellation()
            guard generation == lifecycleGeneration else { return }
            try accept(next)
            connection = .current
        default: throw OnlineServiceError.invalidResponse
        }
    }

    /// Invalidate in-flight foreground reads when the board stops being visible and active.
    private func suspend() {
        lifecycleGeneration += 1
        connection = .checking
        selection = nil
        cancelPromotion()
    }

    func move(to square: Square) async {
        guard canMove else { return }
        await waitForRefresh()
        guard !Task.isCancelled, !busy, canMove, let from = selection, let game = reply?.game else { return }
        let moves = game.legalMoves.filter { $0.from == from && $0.to == square }
        guard !moves.isEmpty else { return }
        let promotions = Set(moves.compactMap(\.promotion))
        if !promotions.isEmpty {
            promotionDestination = square
            promotionChoices = PieceKind.promotionChoices.filter(promotions.contains)
            return
        }
        await submitAction(OnlineAction(actionId: UUID().uuidString, gameId: game.id, expectedRevision: game.revision,
                                        kind: "move", from: from.coordinate, to: square.coordinate, promotion: nil))
    }

    func cancelPromotion() {
        promotionDestination = nil
        promotionChoices = []
    }

    func preparePromotion(_ kind: PieceKind) -> OnlineAction? {
        guard canMove, promotionChoices.contains(kind), let from = selection,
              let to = promotionDestination, let game = reply?.game else { return nil }
        cancelPromotion()
        return OnlineAction(actionId: UUID().uuidString, gameId: game.id, expectedRevision: game.revision,
                            kind: "move", from: from.coordinate, to: to.coordinate, promotion: kind.rawValue)
    }

    func submitPreparedPromotion(_ action: OnlineAction) async {
        guard canMove else { return }
        await waitForRefresh()
        guard !Task.isCancelled, !busy, canMove, let game = reply?.game, game.revision == action.expectedRevision,
              game.legalMoves.contains(where: { $0.from.coordinate == action.from && $0.to.coordinate == action.to
                                                && $0.promotion?.rawValue == action.promotion }),
              action.kind == "move", action.promotion != nil else { return }
        await submitAction(action)
    }

    private func waitForRefresh() async {
        while busy && !Task.isCancelled {
            try? await Task.sleep(for: .milliseconds(10))
        }
    }

    private func submitAction(_ action: OnlineAction) async {
        guard !Task.isCancelled, !busy, connection == .current, reply?.game.id == action.gameId else { return }
        actionRejected = false
        busy = true
        let generation = lifecycleGeneration
        defer { busy = false }
        do {
            try pendingStore.save(action)
            hasUnresolvedAction = true
            connection = .unconfirmed
            selection = nil
            try await send(action, generation: generation)
        } catch OnlineServiceError.server(let status, let code) where status == 410 && Self.removalCodes.contains(code ?? "") {
            guard generation == lifecycleGeneration else { return }
            markRemoved(code)
        } catch OnlineServiceError.server(let status, let code) where status == 401 && code == "invalidCredential" {
            guard generation == lifecycleGeneration else { return }
            selection = nil
            connection = .disconnected
            onInvalidCredential?()
        } catch {
            guard generation == lifecycleGeneration else { return }
            selection = nil
            connection = .disconnected
        }
    }

    private func send(_ action: OnlineAction, generation: Int) async throws {
        do {
            let response = try await service.submit(action, playerToken: playerToken)
            let next = OnlineGameReply(seat: response.seat, game: response.game)
            try validate(next)
            try pendingStore.clear(action)
            hasUnresolvedAction = false
            guard generation == lifecycleGeneration else { return }
            try accept(next)
            connection = .current
        } catch OnlineServiceError.server(let status, _) where status == 400 || status == 409 || status == 422 {
            try pendingStore.clear(action)
            hasUnresolvedAction = false
            actionRejected = true
            guard generation == lifecycleGeneration else { return }
            let next = try await currentGame()
            guard generation == lifecycleGeneration else { return }
            try accept(next)
            connection = .current
        }
    }

    /// Revisions can advance to another game and seat within this match, but not to a prior match's receipt.
    private func validate(_ next: OnlineGameReply) throws {
        guard next.game.match.id == id else { throw OnlineServiceError.invalidResponse }
        if let current = reply, next.game.id == current.game.id, next.seat != current.seat {
            throw OnlineServiceError.invalidResponse
        }
    }

    private func accept(_ next: OnlineGameReply) throws {
        try validate(next)
        if reply == nil || next.game.revision > reply!.game.revision {
            reply = next
            selection = nil
            cancelPromotion()
        }
    }

    func tap(_ square: Square) {
        guard canMove, let game = reply?.game else { return }
        if game.legalMoves.contains(where: { $0.from == square }) {
            selection = square
        } else {
            selection = nil
        }
    }
}
