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
    private let giveHaptic: @MainActor () -> Void
    private var busy = false
    private var lifecycleGeneration = 0
    private var visits = 0
    private(set) var reply: OnlineGameReply?
    /// The service has confirmed a game for the board since the player last opened it, so whatever a newer state brings
    /// has only just happened (online-game#C86). Still false on the waiting screen, which isn't the board.
    private var boardConfirmedSinceOpening = false
    /// The Clocks, from the latest reply at the revision shown.
    let clocks: OnlineClocks
    /// A move or a double waiting to be sent is already unconfirmed (online-game#C38).
    var connection: Connection { waitingMove == nil && !waitingDouble ? link : .unconfirmed }
    /// How the last request left the connection.
    private var link: Connection = .checking
    private(set) var expired = false
    private(set) var cancelled = false
    private(set) var selection: Square?
    private(set) var actionRejected = false
    /// An action this phone sent isn't confirmed or rejected yet, across offline, Retry and reopening.
    private(set) var hasUnresolvedAction: Bool
    /// The action this phone has sent, once read from the store, until the service confirms or rejects it, across
    /// offline, Retry and reopening (online-game#C38).
    private var unresolvedAction: OnlineAction?
    /// A move just made that waits for a routine check already on its way before it is sent, even if that check fails.
    /// Only a check that ends the turn, or leaving the board, drops it unsent.
    private var waitingMove: Move?
    /// A double just offered waits for that check too, and is sent or dropped as a move is.
    private var waitingDouble = false
    private var promotionDestination: Square?
    private(set) var promotionChoices: [PieceKind] = []
    /// The take this phone saw commit, shown under the turn headline until the next move or draw offer. Like
    /// Pass-and-play's, it is kept only in memory: the service's game doesn't say who last took.
    private(set) var took: (taker: PieceColor, stake: Int)?

    /// An earlier position of the current game (online-game, Looking back). It counts its moves from the start of the
    /// game, so a move that arrives doesn't shift it.
    struct EarlierPosition: Equatable {
        let moves: Int
        /// Rebuilt by playing those moves from the opening. Only to be seen: nothing is decided from it.
        let position: Position
    }

    /// The position the board shows while the player looks back; nil at the latest position.
    private(set) var lookingBack: EarlierPosition?
    /// How many steps the board has taken with Previous move and Next move, so that each is announced.
    private(set) var stepsTaken = 0
    /// The pieces the last step slides; nil once the board has gone straight back to the latest position.
    private(set) var slide: PieceSlide?

    /// `previous` is this phone's earlier copy of the same match, read again on return to Online play: the new copy
    /// keeps the take it saw, until the next move or draw offer (online-game#C10).
    init(service: OnlineService, matchID: String, playerToken: String, pendingStore: any OnlinePendingStore,
         initialReply: OnlineGameReply? = nil, previous: OnlineGame? = nil, hasUnresolvedAction: Bool = false,
         onInvalidCredential: (@MainActor () -> Void)? = nil,
         onRemoved: (@MainActor (String?) -> Void)? = nil,
         giveHaptic: @escaping @MainActor () -> Void = GameHaptic.give,
         clock: some Clock<Duration> = ContinuousClock()) {
        self.service = service
        self.id = matchID
        self.playerToken = playerToken
        self.pendingStore = pendingStore
        self.hasUnresolvedAction = hasUnresolvedAction
        self.onInvalidCredential = onInvalidCredential
        self.onRemoved = onRemoved
        self.giveHaptic = giveHaptic
        clocks = OnlineClocks(clock: clock)
        clocks.reachedZero = { [weak self] in
            // A move already made still goes, for the service to decide (online-game#C69).
            self?.selection = nil
            self?.cancelPromotion()
        }
        if let initialReply { try? accept(initialReply) }
        boardConfirmedSinceOpening = false
        if let previous, previous.id == matchID, let earlier = previous.reply?.game, let now = reply?.game {
            // As if the earlier copy had read this reply.
            took = previous.took
            noteTake(from: earlier, to: now)
        }
    }

    /// The latest position, after the last confirmed move. Everything goes by it but the board, which shows `shown`.
    var position: Position? { reply?.game.position }
    private var isYourTurn: Bool {
        isInPlay && position?.sideToMove == reply?.seat
    }
    /// Pieces and the cube are played only at the latest position (online-game#C79).
    var canMove: Bool { isYourTurn && !isLookingBack }
    /// Play goes on, as far as this phone knows. Once the running Clock is at 0:00 here, everything but leaving the
    /// match waits for the service's result (online-game#C69).
    private var isInPlay: Bool {
        connection == .current && reply?.game.state == .playing && !clocks.isAtZero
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

    /// A move the service hasn't yet confirmed or rejected, whose new square the board marks as not confirmed, offline
    /// too (online-game#C38).
    var unconfirmedMove: Move? { waitingMove ?? unresolvedAction.flatMap(Self.move) }

    /// Resign is live on either Player's turn while nothing waits, a promotion choice included (online-game#C46).
    var canResign: Bool {
        isInPlay && promotionChoices.isEmpty
    }

    /// The square a pawn is promoting on, while its piece is being chosen.
    var promotionTarget: Square? { promotionChoices.isEmpty ? nil : promotionDestination }

    /// Never while this seat's own draw offer is open (online-game#C35, C72), nor once a pawn is being promoted.
    var canOfferDouble: Bool {
        guard canMove, promotionChoices.isEmpty, let game = reply?.game, !game.isAtMaximumStake,
              game.pendingDraw?.offerer != game.seat else { return false }
        return game.nextDoubler == nil || game.nextDoubler == game.seat
    }

    var pendingDraw: OnlineSnapshot.DrawOffer? { reply?.game.pendingDraw }

    var canOfferDraw: Bool {
        guard isYourTurn, let game = reply?.game else { return false }
        return game.offerDrawAvailable
    }

    /// Only the opponent of the offerer answers an open draw offer, on either seat's turn.
    var canAnswerDraw: Bool {
        guard isInPlay, let offer = pendingDraw else { return false }
        return offer.responder == reply?.seat
    }

    /// What a draw offer has to say on this phone; `OnlineDrawContent` says how it reads.
    enum DrawMessage: Equatable {
        /// The opponent's offer is open: this seat may answer, or on its own turn play on.
        case toAnswer(offerer: PieceColor, yourTurn: Bool)
        /// This seat's own offer is open, before and after it moves.
        case offered(responder: PieceColor, moved: Bool)
        /// This seat's own offer was declined, and it hasn't moved since.
        case declined(mayOfferAgain: Bool)
    }

    /// The draw message to show, from the service's confirmed state (online-game#C52, C55, C73). A double to answer and
    /// an automatic double show their own message instead, and so does a take after the decline while its message lasts.
    var drawMessage: DrawMessage? {
        guard let game = reply?.game, game.state == .playing else { return nil }
        if let offer = game.pendingDraw {
            let yourTurn = game.position?.sideToMove == game.seat
            return offer.responder == game.seat ? .toAnswer(offerer: offer.offerer, yourTurn: yourTurn)
                : .offered(responder: offer.responder, moved: !yourTurn)
        }
        return game.drawDeclined && took == nil ? .declined(mayOfferAgain: game.offerDrawAvailable) : nil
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
    var canPlayAgain: Bool { connection == .current && canQueueFromEntry }

    func answerAutomatic(_ answer: OnlineAutomaticAnswer) async {
        guard canAnswerAutomatic, let game = reply?.game, let decision = pendingAutomatic else { return }
        let action = OnlineAction(actionId: UUID().uuidString, gameId: game.id, expectedRevision: game.revision,
                                  kind: OnlineAction.Kind.answerAutomatic, from: nil, to: nil, promotion: nil,
                                  decisionId: decision.decisionId, answer: answer.rawValue)
        await waitForRefresh()
        guard canAnswerAutomatic, pendingAutomatic?.decisionId == decision.decisionId else { return }
        await submitAction(action)
    }

    func answerDouble(take: Bool) async {
        guard canAnswerDouble, let game = reply?.game else { return }
        await submitDisplayedAction(take ? OnlineAction.Kind.take : OnlineAction.Kind.decline, game: game)
    }

    /// A resignation belongs to the game it was confirmed for: the opponent's move, draw offer or answer meanwhile
    /// doesn't stop it, but a double, an automatic double or the end of the game does (online-game#C46).
    func resign(_ displayedGame: OnlineSnapshot) async {
        await submit(OnlineAction.Kind.resign, for: displayedGame, while: { canResign })
    }

    func offerDouble() async {
        guard canOfferDouble, let game = reply?.game else { return }
        let generation = lifecycleGeneration
        waitingDouble = true
        await waitForRefresh()
        waitingDouble = false
        guard generation == lifecycleGeneration else { return }
        await submitDisplayedAction(OnlineAction.Kind.offerDouble, game: game)
    }

    func offerDraw() async {
        guard canOfferDraw, let game = reply?.game else { return }
        await submitDisplayedAction(OnlineAction.Kind.offerDraw, game: game)
    }

    /// The answer is to its offer, so the offerer moving meanwhile doesn't invalidate it (online-game#C57).
    func answerDraw(accept: Bool) async {
        guard canAnswerDraw, let game = reply?.game, let offer = pendingDraw else { return }
        var action = makeAction(accept ? OnlineAction.Kind.acceptDraw : OnlineAction.Kind.declineDraw, game: game)
        action.offerId = offer.offerId
        await submitAction(action, ifStill: { pendingDraw?.offerId == offer.offerId })
    }

    func startNextGame() async {
        guard canStartNextGame, let game = reply?.game else { return }
        let action = makeAction(OnlineAction.Kind.nextGame, game: game)
        await waitForRefresh()
        // The other Player becoming ready does not invalidate this Player's choice for this finished game.
        guard canStartNextGame else { return }
        await submitAction(action)
    }

    func leaveMatch(_ displayedGame: OnlineSnapshot) async {
        await submit(OnlineAction.Kind.leaveMatch, for: displayedGame, while: { canLeaveMatch })
    }

    /// Sends an action confirmed for a game rather than for the board it was confirmed over: a poll may have advanced
    /// the revision since. Bind only the first send; recovery must keep the exact action saved by submitAction.
    private func submit(_ kind: String, for displayedGame: OnlineSnapshot, while allowed: () -> Bool) async {
        await waitForRefresh()
        guard !Task.isCancelled, allowed(), let currentGame = reply?.game else { return }
        guard currentGame.id == displayedGame.id else {
            actionRejected = true
            return
        }
        await submitAction(makeAction(kind, game: currentGame))
    }

    private func makeAction(_ kind: String, game: OnlineSnapshot) -> OnlineAction {
        OnlineAction(actionId: UUID().uuidString, gameId: game.id, expectedRevision: game.revision,
                     kind: kind, from: nil, to: nil, promotion: nil)
    }

    /// These game actions are tied to the displayed revision.
    private func submitDisplayedAction(_ kind: String, game: OnlineSnapshot) async {
        await submitAction(makeAction(kind, game: game), ifStill: {
            reply?.game.revision == game.revision && reply?.game.id == game.id
        })
    }

    /// The game shown was lost on time, so an action that didn't count was only too late: the board shows the loss and
    /// no rejection (online-game#C69).
    private var endedOnTime: Bool {
        if case .win(_, .outOfTime) = reply?.game.result { true } else { false }
    }

    /// If a poll overtook the tap, report a rejected action instead of applying it to a different board.
    private func submitAction(_ action: OnlineAction, ifStill stands: () -> Bool) async {
        await waitForRefresh()
        guard connection == .current else { return }
        guard stands() else {
            actionRejected = !endedOnTime
            return
        }
        await submitAction(action)
    }

    /// The squares with a piece this seat can move now, which a drag can lift (online-game#C74).
    var movableSquares: Set<Square> {
        guard canMove, promotionChoices.isEmpty, let game = reply?.game else { return [] }
        return Set(game.legalMoves.map(\.from))
    }

    var destinations: Set<Square> {
        guard canMove, let selection, let game = reply?.game else { return [] }
        return Set(game.legalMoves.filter { $0.from == selection }.map(\.to))
    }

    /// The board is visible and active for as long as this runs. It refreshes on entry, then
    /// polls every two seconds while the game is available, until it is cancelled, when it
    /// suspends the board. A poll never resends a saved action or cancellation; entry and return do. The view's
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
            link = .checking
            clearPendingSelection()
        }
        await waitForRefresh()
        guard !Task.isCancelled else { return }
        busy = true
        let generation = lifecycleGeneration
        defer { busy = false }
        do {
            if let cancellation = try pendingStore.cancellation() {
                // Only entry, return and Retry check the saved cancellation, as with a saved action below.
                guard !polling else { return }
                try await sendCancellation(cancellation, generation: generation)
            } else if let pending = try pendingStore.load() {
                // Only entry, return and Retry check the saved action, so a poll leaves the board saying it couldn't
                // confirm (online-game Connection, #C38).
                guard !polling else { return }
                hasUnresolvedAction = true
                unresolvedAction = pending
                // Resent, it is checked as this phone's action.
                link = .unconfirmed
                try await send(pending, generation: generation)
            } else {
                let next = try await currentGame()
                guard !Task.isCancelled, generation == lifecycleGeneration else { return }
                try accept(next)
                link = .current
            }
        } catch OnlineServiceError.server(let status, let code) where status == 410 && Self.removalCodes.contains(code ?? "") {
            guard !Task.isCancelled, generation == lifecycleGeneration else { return }
            markRemoved(code)
        } catch OnlineServiceError.server(let status, let code) where status == 401 && code == "invalidCredential" {
            guard !Task.isCancelled, generation == lifecycleGeneration else { return }
            link = .disconnected
            onInvalidCredential?()
        } catch {
            guard !Task.isCancelled, generation == lifecycleGeneration else { return }
            // A move or a double waiting for this check still goes, and shows whether the service can be reached.
            guard waitingMove == nil && !waitingDouble else { return }
            clearPendingSelection()
            link = .disconnected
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
            link = .unconfirmed
            try await sendCancellation(id, generation: generation)
        } catch OnlineServiceError.server(let status, let code) where status == 410 && Self.removalCodes.contains(code ?? "") {
            guard !Task.isCancelled, generation == lifecycleGeneration else { return }
            markRemoved(code)
        } catch OnlineServiceError.server(let status, let code) where status == 401 && code == "invalidCredential" {
            guard !Task.isCancelled, generation == lifecycleGeneration else { return }
            link = .disconnected
            onInvalidCredential?()
        } catch {
            guard generation == lifecycleGeneration else { return }
            link = .disconnected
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
        link = .unavailable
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
            link = .unavailable
            onRemoved?("gameCancelled")
        case "matched":
            guard let seat = result.seat, let game = result.game, game.state != .waiting
            else { throw OnlineServiceError.invalidResponse }
            let next = OnlineGameReply(seat: seat, game: game)
            try validate(next)
            try pendingStore.clearCancellation()
            guard generation == lifecycleGeneration else { return }
            try accept(next)
            link = .current
        default: throw OnlineServiceError.invalidResponse
        }
    }

    /// Invalidate in-flight foreground reads when the board stops being visible and active.
    private func suspend() {
        lifecycleGeneration += 1
        link = .checking
        clearPendingSelection()
    }

    /// Drop any in-progress selection or promotion choice, and a move or a double not sent yet.
    func clearPendingSelection() {
        selection = nil
        cancelPromotion()
        waitingMove = nil
        waitingDouble = false
    }

    func move(to square: Square) async {
        guard canMove, let from = selection, let game = reply?.game else { return }
        let moves = game.legalMoves.filter { $0.from == from && $0.to == square }
        guard let move = moves.first else { return }
        let promotions = Set(moves.compactMap(\.promotion))
        if !promotions.isEmpty {
            promotionDestination = square
            promotionChoices = PieceKind.promotionChoices.filter(promotions.contains)
            return
        }
        await send(move)
    }

    /// Sends a move, which shows on its new square from now, and gives its haptic at once (online-game#C86).
    private func send(_ move: Move) async {
        clearPendingSelection()
        waitingMove = move
        giveHaptic()
        await waitForRefresh()
        guard let move = waitingMove, let game = reply?.game else { return }
        waitingMove = nil
        await submitAction(OnlineAction(actionId: UUID().uuidString, gameId: game.id, expectedRevision: game.revision,
                                        kind: OnlineAction.Kind.move, from: move.from.coordinate, to: move.to.coordinate,
                                        promotion: move.promotion?.rawValue))
    }

    func cancelPromotion() {
        promotionDestination = nil
        promotionChoices = []
    }

    /// The move an action makes; nil for any other action.
    private static func move(of action: OnlineAction) -> Move? {
        guard action.kind == OnlineAction.Kind.move, let from = action.from.flatMap({ Square($0) }),
              let to = action.to.flatMap({ Square($0) }) else { return nil }
        return Move(from: from, to: to, promotion: action.promotion.flatMap(PieceKind.init(rawValue:)))
    }

    /// The saved action has been confirmed, rejected or discarded.
    private func resolveAction() {
        hasUnresolvedAction = false
        unresolvedAction = nil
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
            unresolvedAction = action
            link = .unconfirmed
            clearPendingSelection()
            try await send(action, generation: generation)
        } catch OnlineServiceError.server(let status, let code) where status == 410 && Self.removalCodes.contains(code ?? "") {
            guard generation == lifecycleGeneration else { return }
            markRemoved(code)
        } catch OnlineServiceError.server(let status, let code) where status == 401 && code == "invalidCredential" {
            guard generation == lifecycleGeneration else { return }
            clearPendingSelection()
            link = .disconnected
            onInvalidCredential?()
        } catch {
            guard generation == lifecycleGeneration else { return }
            clearPendingSelection()
            link = .disconnected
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
            link = .current
        } catch OnlineServiceError.server(let status, _) where status == 400 || status == 409 || status == 422 {
            try pendingStore.clear(action)
            resolveAction()
            actionRejected = true
            guard generation == lifecycleGeneration else { return }
            let next = try await currentGame()
            guard generation == lifecycleGeneration else { return }
            try accept(next)
            // Said over whatever the refresh shows, until a later change replaces it.
            actionRejected = !endedOnTime
            link = .current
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
        let wasConfirmedSinceOpening = boardConfirmedSinceOpening
        boardConfirmedSinceOpening = next.game.state != .waiting
        guard let current = reply else {
            noteTake(from: nil, to: next.game)
            reply = next
            clocks.read(next.game)
            actionRejected = false
            clearPendingSelection()
            return
        }
        // A reply at the same revision has nothing new but its times; an older one has nothing to say.
        guard next.game.revision >= current.game.revision else { return }
        clocks.read(next.game)
        if next.game.revision > current.game.revision {
            noteTake(from: current.game, to: next.game)
            reply = next
            actionRejected = false
            if wasConfirmedSinceOpening, Self.opponentPlayed(from: current.game, to: next.game) { giveHaptic() }
            // A double or an automatic double to see, the end of the game or match, or the next game
            // (online-game#C81). Anything else leaves the board where the player is looking.
            if next.game.id != current.game.id || next.game.state != current.game.state { returnToLatest() }
            if !Self.isSameTurn(current.game, next.game) { clearPendingSelection() }
        }
    }

    /// Whether a newer state brings the opponent's move, their double, or their take or decline of this seat's double
    /// (online-game#C86).
    private static func opponentPlayed(from previous: OnlineSnapshot, to next: OnlineSnapshot) -> Bool {
        let opponent = next.seat.opponent
        // The next game has everything still to happen.
        let earlier = previous.id == next.id ? previous : nil
        // White makes every other move, from the first.
        let newMoves = next.moveHistory.indices.dropFirst(earlier?.moveHistory.count ?? 0)
        let moved = newMoves.contains { ($0.isMultiple(of: 2) ? PieceColor.white : .black) == opponent }
        let doubled = earlier?.pendingDouble == nil && next.pendingDouble?.offerer == opponent
        // Only a take gives a player the cube.
        let took = earlier?.nextDoubler != opponent && next.nextDoubler == opponent
        let declined = earlier?.result == nil && next.result == .win(next.seat, .doubleDeclined)
        return moved || doubled || took || declined
    }

    /// Whether play stands exactly where it did, so the piece or promotion being chosen still holds: only this seat's
    /// draw offer was declined (online-game#C55).
    private static func isSameTurn(_ previous: OnlineSnapshot, _ next: OnlineSnapshot) -> Bool {
        previous.id == next.id && previous.state == .playing && next.state == .playing
            && previous.position == next.position && previous.legalMoves == next.legalMoves
    }

    /// A pending double answered with the stake doubled is a take. The next game, a draw offer or a move, which
    /// changes the position, ends it (online-game#C10).
    private func noteTake(from previous: OnlineSnapshot?, to next: OnlineSnapshot) {
        if previous?.id != next.id || next.pendingDraw != nil {
            took = nil
        } else if let previous, let offer = previous.pendingDouble, next.state == .playing, next.pendingDouble == nil,
                  next.stake == previous.stake * 2 {
            took = (offer.responder, next.stake)
        } else if previous?.position != next.position {
            took = nil
        }
    }

    /// A tap on a square: one of the selection's legal destinations moves there; any other square selects or clears.
    /// While a promotion piece is being chosen the board waits: only a piece or Cancel ends the choice.
    func tapSquare(_ square: Square) async {
        guard promotionChoices.isEmpty else { return }
        if destinations.contains(square) {
            await move(to: square)
        } else {
            tap(square)
        }
    }

    /// Sends the move with the piece chosen for a promoting pawn.
    func choosePromotion(_ kind: PieceKind) async {
        guard canMove, promotionChoices.contains(kind), let from = selection, let to = promotionDestination else { return }
        await send(Move(from: from, to: to, promotion: kind))
    }

    // MARK: Looking back

    var isLookingBack: Bool { lookingBack != nil }

    /// How many of the current game's moves have been made in the position the board shows.
    var movesShown: Int { lookingBack?.moves ?? reply?.game.moveHistory.count ?? 0 }

    /// Previous move and Next move work while nothing waits for this phone's own move or double to be confirmed, for a
    /// promotion piece, or for an answer to a double or an automatic double (online-game#C82). They use the moves
    /// already on this phone, so they work offline too.
    private var canStep: Bool {
        promotionChoices.isEmpty && unconfirmedMove == nil && !waitingDouble && unresolvedAction?.kind != OnlineAction.Kind.offerDouble
            && reply?.game.state != .awaitingDouble && reply?.game.state != .awaitingAutomatic
    }

    var canStepBack: Bool { canStep && movesShown > 0 }

    var canStepForward: Bool { canStep && isLookingBack }

    /// Previous move: shows the position one move earlier.
    func stepBack() {
        guard canStepBack else { return }
        clearPendingSelection()
        step(to: movesShown - 1)
    }

    /// Next move: shows the position one move later, up to the latest one.
    func stepForward() {
        guard canStepForward else { return }
        step(to: movesShown + 1)
    }

    /// Shows the latest position, and does nothing else.
    func returnToLatest() {
        lookingBack = nil
        slide = nil
    }

    /// The player left the board, for another screen or app: it opens again at the latest position (online-game#C81), and
    /// what happened meanwhile gives no haptic (online-game#C86).
    func boardWasLeft() {
        returnToLatest()
        boardConfirmedSinceOpening = false
    }

    private func step(to moves: Int) {
        guard let history = reply?.game.moveHistory else { return }
        func position(after moves: Int) -> Position { history.prefix(moves).reduce(.opening) { $0.applying($1) } }
        // The move between the two positions, played or taken back.
        let isBack = moves < movesShown
        let earlier = min(moves, movesShown)
        let pieces = position(after: earlier).piecesMoved(by: history[earlier])
        stepsTaken += 1
        slide = PieceSlide(step: stepsTaken, pieces: isBack ? pieces.map { Move(from: $0.to, to: $0.from) } : pieces)
        lookingBack = moves == history.count ? nil : EarlierPosition(moves: moves, position: position(after: moves))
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
