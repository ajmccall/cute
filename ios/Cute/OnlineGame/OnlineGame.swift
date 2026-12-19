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
    /// Where a move this phone has sent goes, until the service confirms or rejects it, across offline, Retry and
    /// reopening (online-game#C38).
    private var unresolvedMove: Square?
    private var promotionDestination: Square?
    private(set) var promotionChoices: [PieceKind] = []
    /// The take this phone saw commit, shown under the turn headline until the next move. Like Pass-and-play's, it
    /// is kept only in memory: the service's game doesn't say who last took.
    private(set) var took: (taker: PieceColor, stake: Int)?
    /// The offerer's complete legal move awaiting the Queue move confirmation. Nothing is sent until confirmed.
    private(set) var queueCandidate: Move?
    /// A queue request rejected because the recipient declined first, while this seat can still move normally.
    private(set) var queueMoveTooLate = false

    /// `previous` is this phone's earlier copy of the same match, read again on return to Online play: the new copy
    /// keeps the take it saw, until the next move (online-game#C10).
    init(service: OnlineService, matchID: String, playerToken: String, pendingStore: any OnlinePendingStore,
         initialReply: OnlineGameReply? = nil, previous: OnlineGame? = nil, hasUnresolvedAction: Bool = false,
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
        if let previous, previous.id == matchID, let earlier = previous.reply?.game, let now = reply?.game {
            // As if the earlier copy had read this reply: its take stays until the position changes.
            took = previous.took
            noteTake(from: earlier, to: now)
        }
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

    /// The square of a move this phone has sent and the service hasn't yet confirmed or rejected, marked as not
    /// confirmed on the board, which still shows the last confirmed position, offline too (online-game#C38). A queued
    /// move is private and not played, so it is never marked.
    var unconfirmedMove: Square? { unresolvedMove }

    /// Resign is live only on your turn while nothing waits, a promotion choice included.
    var canResign: Bool { canMove && promotionChoices.isEmpty }

    /// The square a pawn is promoting on, while its piece is being chosen.
    var promotionTarget: Square? { promotionChoices.isEmpty ? nil : promotionDestination }

    var canOfferDouble: Bool {
        guard canMove, let game = reply?.game, !game.isAtMaximumStake else { return false }
        return game.nextDoubler == nil || game.nextDoubler == game.seat
    }

    var pendingDraw: OnlineSnapshot.DrawOffer? { reply?.game.pendingDraw }

    /// The requesting seat's own confirmed queued move; always nil for the recipient.
    var queuedMove: Move? { reply?.game.queuedMove }

    var canOfferDraw: Bool {
        guard canMove, let game = reply?.game else { return false }
        return game.offerDrawAvailable
    }

    /// Only the opponent of the offerer answers a pending draw.
    var canAnswerDraw: Bool {
        guard connection == .current, let game = reply?.game, game.state == .awaitingDraw else { return false }
        return game.pendingDraw?.responder == game.seat
    }

    /// Only the offerer may privately queue one legal move while the offer is open.
    var canQueueMove: Bool {
        guard connection == .current, let game = reply?.game, game.state == .awaitingDraw else { return false }
        return game.pendingDraw?.offerer == game.seat && game.queuedMove == nil
    }

    /// The board accepts legal selection for an ordinary move or for the offerer's one queued move.
    var canSelectMove: Bool { queueCandidate == nil && (canMove || canQueueMove) }

    /// On the offerer's own turn in play, the service reports no draw offer available exactly after this
    /// turn's offer was declined without a queued move.
    var drawDeclined: Bool {
        guard let game = reply?.game, game.state == .playing, game.result == nil,
              game.position?.sideToMove == game.seat else { return false }
        return !game.offerDrawAvailable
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

    func offerDraw() async {
        guard canOfferDraw, let game = reply?.game else { return }
        await submitDisplayedAction("offerDraw", game: game)
    }

    func answerDraw(accept: Bool) async {
        guard canAnswerDraw, let game = reply?.game else { return }
        await submitDisplayedAction(accept ? "acceptDraw" : "declineDraw", game: game)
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
        guard canSelectMove, let selection, let game = reply?.game else { return [] }
        return Set(game.legalMoves.filter { $0.from == selection }.map(\.to))
    }

    /// The board is visible and active for as long as this runs. It refreshes on entry, then
    /// polls every two seconds while the game is available, until it is cancelled, when it
    /// suspends the board. A poll never resends a saved action; entry and return do. The view's
    /// `.task` owns it (iOS rule 2.5). A visit that a later one has already superseded leaves
    /// the board alone.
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
            clearPendingSelection()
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
                // Only entry, return and Retry check the saved action, so a poll leaves the board saying it couldn't
                // confirm (online-game Connection, #C38).
                guard !polling else { return }
                hasUnresolvedAction = true
                unresolvedMove = Self.destination(of: pending)
                // Resent, it is checked as this phone's action.
                connection = .unconfirmed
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
            clearPendingSelection()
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
        clearPendingSelection()
        if let action = try? pendingStore.load() { try? pendingStore.clear(action) }
        resolveAction()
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
            clearPendingSelection()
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
        clearPendingSelection()
    }

    /// Drop any in-progress selection, promotion choice or unconfirmed queued move.
    private func clearPendingSelection() {
        selection = nil
        cancelPromotion()
        queueCandidate = nil
    }

    func move(to square: Square) async {
        guard canSelectMove else { return }
        await waitForRefresh()
        guard !Task.isCancelled, !busy, canSelectMove, let from = selection, let game = reply?.game else { return }
        let moves = game.legalMoves.filter { $0.from == from && $0.to == square }
        guard !moves.isEmpty else { return }
        let promotions = Set(moves.compactMap(\.promotion))
        if !promotions.isEmpty {
            promotionDestination = square
            promotionChoices = PieceKind.promotionChoices.filter(promotions.contains)
            return
        }
        if canQueueMove {
            queueCandidate = Move(from: from, to: square)
            return
        }
        guard canMove else { return }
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

    /// The offerer completed a promotion choice while queueing: hold the complete move for confirmation.
    func prepareQueuePromotion(_ kind: PieceKind) {
        guard canQueueMove, queueCandidate == nil, promotionChoices.contains(kind), let from = selection,
              let to = promotionDestination else { return }
        cancelPromotion()
        queueCandidate = Move(from: from, to: to, promotion: kind)
    }

    func cancelQueueMove() {
        queueCandidate = nil
        selection = nil
    }

    /// Confirms the selected move captured by the dialog, whose dismissal may clear the candidate first.
    func confirmQueueMove(_ candidate: Move) async {
        await waitForRefresh()
        guard !Task.isCancelled, !busy, canQueueMove, let game = reply?.game else { return }
        guard game.legalMoves.contains(where: { $0.from == candidate.from && $0.to == candidate.to
                                               && $0.promotion == candidate.promotion }) else {
            cancelQueueMove()
            return
        }
        cancelQueueMove()
        await submitAction(OnlineAction(actionId: UUID().uuidString, gameId: game.id, expectedRevision: game.revision,
                                        kind: "queueMove", from: candidate.from.coordinate,
                                        to: candidate.to.coordinate, promotion: candidate.promotion?.rawValue))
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

    /// Where a move goes; nil for any other action.
    private static func destination(of action: OnlineAction) -> Square? {
        action.kind == "move" ? action.to.flatMap { Square($0) } : nil
    }

    /// The saved action has been confirmed, rejected or discarded.
    private func resolveAction() {
        hasUnresolvedAction = false
        unresolvedMove = nil
    }

    private func waitForRefresh() async {
        while busy && !Task.isCancelled {
            try? await Task.sleep(for: .milliseconds(10))
        }
    }

    private func clearNotices() {
        actionRejected = false
        queueMoveTooLate = false
    }

    private func submitAction(_ action: OnlineAction) async {
        guard !Task.isCancelled, !busy, connection == .current, reply?.game.id == action.gameId else { return }
        clearNotices()
        busy = true
        let generation = lifecycleGeneration
        defer { busy = false }
        do {
            try pendingStore.save(action)
            hasUnresolvedAction = true
            unresolvedMove = Self.destination(of: action)
            connection = .unconfirmed
            clearPendingSelection()
            try await send(action, generation: generation)
        } catch OnlineServiceError.server(let status, let code) where status == 410 && Self.removalCodes.contains(code ?? "") {
            guard generation == lifecycleGeneration else { return }
            markRemoved(code)
        } catch OnlineServiceError.server(let status, let code) where status == 401 && code == "invalidCredential" {
            guard generation == lifecycleGeneration else { return }
            clearPendingSelection()
            connection = .disconnected
            onInvalidCredential?()
        } catch {
            guard generation == lifecycleGeneration else { return }
            clearPendingSelection()
            connection = .disconnected
        }
    }

    private func send(_ action: OnlineAction, generation: Int) async throws {
        do {
            let response = try await service.submit(action, playerToken: playerToken)
            let next = OnlineGameReply(seat: response.seat, game: response.game)
            try validate(next)
            try pendingStore.clear(action)
            resolveAction()
            guard generation == lifecycleGeneration else { return }
            try accept(next)
            connection = .current
        } catch OnlineServiceError.server(let status, _) where status == 400 || status == 409 || status == 422 {
            try pendingStore.clear(action)
            resolveAction()
            actionRejected = true
            guard generation == lifecycleGeneration else { return }
            let next = try await currentGame()
            guard generation == lifecycleGeneration else { return }
            try accept(next)
            // Said over whatever the refresh shows, until a later change replaces it.
            actionRejected = true
            connection = .current
            if action.kind == "queueMove", canMove {
                // The recipient declined first; the offerer can still move, but the queued move never plays.
                actionRejected = false
                queueMoveTooLate = true
            }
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
        guard let current = reply else {
            noteTake(from: nil, to: next.game)
            reply = next
            actionRejected = false
            clearPendingSelection()
            return
        }
        if next.game.revision > current.game.revision {
            noteTake(from: current.game, to: next.game)
            reply = next
            actionRejected = false
            queueMoveTooLate = false
            clearPendingSelection()
        } else if next.game.revision == current.game.revision, next.game.id == current.game.id,
                  next.seat == current.seat, current.game.queuedMove == nil, next.game.queuedMove != nil {
            // A confirmed private queue commits without advancing the shared revision.
            reply = next
            clearPendingSelection()
        }
    }

    /// A pending offer answered with the stake doubled is a take; a changed position is a move, which ends it.
    private func noteTake(from previous: OnlineSnapshot?, to next: OnlineSnapshot) {
        if let previous, let offer = previous.pendingDouble, next.state == .playing, next.pendingDouble == nil,
           next.stake == previous.stake * 2 {
            took = (offer.responder, next.stake)
        } else if previous?.position != next.position {
            took = nil
        }
    }

    /// A tap on a square: one of the selection's legal destinations moves there, or holds the move for Queue move's
    /// confirmation while the offerer waits; any other square selects or clears.
    func tapSquare(_ square: Square) async {
        if destinations.contains(square) {
            await move(to: square)
        } else {
            tap(square)
        }
    }

    /// The piece chosen for a promoting pawn: the move is sent, or held for Queue move's confirmation while the
    /// offerer waits for a draw answer.
    func choosePromotion(_ kind: PieceKind) async {
        if canQueueMove {
            prepareQueuePromotion(kind)
        } else if let action = preparePromotion(kind) {
            await submitPreparedPromotion(action)
        }
    }

    func tap(_ square: Square) {
        guard canSelectMove, let game = reply?.game else { return }
        if game.legalMoves.contains(where: { $0.from == square }) {
            selection = square
        } else {
            selection = nil
        }
    }
}
