import Foundation
import Observation
import Security

/// The one owner of this phone's online play state: the signed-in Player, the name gate, and the Player's
/// current game, pending join and removals. Every secure write happens before its request is sent, and a stale
/// reply from an older sign-in never restores a view.
@Observable final class OnlineAccess {
    enum SignedOutNotice: Equatable {
        /// Confirmed invalid saved sign-in.
        case invalidSignIn
        /// Google sign-in did not succeed.
        case signInFailed
        /// The service could not be reached before a game was displayed.
        case serviceUnreachable
        /// The saved sign-in record could not be read; it is not discarded.
        case unreadable
    }

    enum GameRemoval: Equatable {
        case removed, expired, cancelled
    }

    enum PendingJoinStep: Equatable {
        case notSent, checking, noAnswer, couldNotSave, unreachable
    }

    enum NameError: Equatable {
        case taken, invalid, unreachable, unreadable
    }

    struct NameChoice: Equatable {
        let prefilled: String
        let currentName: String?
        let isInitial: Bool
    }

    enum GameState {
        case checking
        case none
        case pendingJoin(PendingJoinStep)
        case game(OnlineGame)
        case gone(GameRemoval)
        case unreachable
    }

    struct SignedIn {
        let name: String
        var game: GameState
        var outage: Bool
    }

    enum Status {
        case checkingSignIn
        /// The saved sign-in is kept, but the service could not be reached to check it.
        case signInUnreachable
        case signedOut(SignedOutNotice?)
        case signingIn
        case choosingName(NameChoice)
        case signedIn(SignedIn)
    }

    private struct PendingExchange {
        let endpoint: URL
        let idToken: String
        let nonce: String
    }

    private(set) var status: Status = .checkingSignIn
    private(set) var nameError: NameError?
    private(set) var savingName = false
    private let store: OnlinePlayerStore
    private let transport: any OnlineTransport
    private let address: any OnlineServerAddress
    private let google: any GoogleSignInProvider
    private var generation = 0
    private var pendingExchange: PendingExchange?
    private var renameReturn: SignedIn?

    init(store: OnlinePlayerStore, transport: any OnlineTransport,
         address: any OnlineServerAddress, google: any GoogleSignInProvider) {
        self.store = store
        self.transport = transport
        self.address = address
        self.google = google
    }

    // MARK: - Entry and sign-in

    /// Called when Online play appears, and on return to the app while it shows. Until a saved sign-in is confirmed,
    /// each appearance checks it; after that, each checks the Player's current game again while preserving what was
    /// already confirmed.
    func entryAppeared() async {
        switch status {
        case .checkingSignIn, .signInUnreachable: await open()
        case .signedIn: await refreshSignedIn()
        case .signedOut, .signingIn, .choosingName: break
        }
    }

    /// Reads the saved sign-in and checks it. A saved record that cannot be read is not treated as absent.
    func open() async {
        generation += 1
        let g = generation
        let saved: OnlineSignIn?
        do {
            saved = try store.signIn()
        } catch {
            guard g == generation else { return }
            status = .signedOut(.unreadable)
            return
        }
        guard g == generation else { return }
        guard let saved else {
            status = .signedOut(nil)
            return
        }
        let previous: SignedIn? = if case .signedIn(let signed) = status { signed } else { nil }
        if previous == nil { status = .checkingSignIn }
        await lookup(saved, previous: previous, generation: g, savedSignInCheck: true)
    }

    /// Foreground return to Online play re-checks the signed-in Player's game status.
    func foreground() async {
        if case .signedIn = status {
            await refreshSignedIn()
        }
    }

    private func refreshSignedIn() async {
        generation += 1
        let g = generation
        let saved: OnlineSignIn?
        do {
            saved = try store.signIn()
        } catch {
            guard g == generation else { return }
            status = .signedOut(.unreadable)
            return
        }
        guard g == generation else { return }
        guard let saved else {
            status = .signedOut(nil)
            return
        }
        if case .signedIn(let signed) = status, case .pendingJoin(.checking) = signed.game {
            // Its screen has gone and this check replaces it, so Resume sends the join again.
            status = .signedIn(SignedIn(name: signed.name, game: .pendingJoin(.notSent), outage: signed.outage))
        }
        let previous: SignedIn? = if case .signedIn(let signed) = status { signed } else { nil }
        await lookup(saved, previous: previous, generation: g, savedSignInCheck: false)
    }

    /// Retry after a service outage: resend the same exchange if one is waiting, otherwise re-check.
    func retrySignIn() async {
        if let exchange = pendingExchange {
            await sendExchange(exchange)
        } else if case .signedOut(.serviceUnreachable) = status {
            await signInWithGoogle()
        } else {
            await open()
        }
    }

    func signInWithGoogle() async {
        guard case .signedOut = status else { return }
        generation += 1
        let g = generation
        guard let endpoint = address.current() else {
            guard g == generation else { return }
            status = .signedOut(.serviceUnreachable)
            return
        }
        status = .signingIn
        let nonce = Self.newToken() ?? UUID().uuidString
        let idToken: String
        do {
            idToken = try await google.signIn(nonce: nonce)
        } catch GoogleSignInError.cancelled {
            guard g == generation else { return }
            status = .signedOut(nil)
            return
        } catch {
            guard g == generation else { return }
            status = .signedOut(.signInFailed)
            return
        }
        guard g == generation else { return }
        await sendExchange(PendingExchange(endpoint: endpoint, idToken: idToken, nonce: nonce), generation: g)
    }

    private func sendExchange(_ exchange: PendingExchange, generation parent: Int? = nil) async {
        if parent == nil { generation += 1 }
        let g = parent ?? generation
        status = .signingIn
        let service = OnlineService(baseURL: exchange.endpoint, transport: transport)
        do {
            let reply = try await service.createSession(idToken: exchange.idToken, nonce: exchange.nonce)
            guard g == generation else { return }
            await acceptSession(reply, exchange: exchange, generation: g)
        } catch OnlineServiceError.server(let httpStatus, let code) where httpStatus == 401 && code == "invalidCredential" {
            guard g == generation else { return }
            pendingExchange = nil
            status = .signedOut(.signInFailed)
        } catch {
            guard g == generation else { return }
            pendingExchange = exchange
            status = .signedOut(.serviceUnreachable)
        }
    }

    private func acceptSession(_ reply: OnlineSessionReply, exchange: PendingExchange, generation g: Int) async {
        let signIn = OnlineSignIn(endpoint: exchange.endpoint, playerToken: reply.playerToken,
                                  playerKey: Self.subject(fromIDToken: exchange.idToken) ?? "",
                                  name: reply.player.name,
                                  suggestedName: reply.player.name == nil ? reply.suggestedName : nil)
        do {
            try store.saveSignIn(signIn)
        } catch {
            guard g == generation else { return }
            status = .signedOut(.unreadable)
            return
        }
        pendingExchange = nil
        if let name = reply.player.name {
            let previous = SignedIn(name: name, game: .checking, outage: false)
            status = .signedIn(previous)
            await lookup(signIn, previous: previous, generation: g, savedSignInCheck: false)
        } else {
            nameError = nil
            status = .choosingName(initialNameChoice(for: signIn))
        }
    }

    // MARK: - Name

    func beginRename() {
        guard case .signedIn(let signed) = status else { return }
        generation += 1
        renameReturn = signed
        nameError = nil
        status = .choosingName(NameChoice(prefilled: signed.name, currentName: signed.name, isInitial: false))
    }

    /// Native back from the name screen. First-time back returns to the signed-out entry and clears the saved
    /// sign-in; a rename leaves the current name unchanged.
    func cancelNameChoice() {
        generation += 1
        nameError = nil
        savingName = false
        let wasInitial: Bool
        if case .choosingName(let choice) = status {
            wasInitial = choice.isInitial
        } else {
            wasInitial = true
        }
        if !wasInitial, let restore = renameReturn {
            renameReturn = nil
            status = .signedIn(restore)
        } else {
            renameReturn = nil
            try? store.clearSignIn()
            status = .signedOut(nil)
        }
    }

    func clearNameError() {
        nameError = nil
    }

    func saveName(_ entered: String) async {
        guard !savingName, case .choosingName(let choice) = status else { return }
        let saved: OnlineSignIn?
        do {
            saved = try store.signIn()
        } catch {
            nameError = .unreadable
            return
        }
        guard let signIn = saved else {
            status = .signedOut(nil)
            return
        }
        generation += 1
        let g = generation
        savingName = true
        nameError = nil
        defer { if g == generation { savingName = false } }
        let service = OnlineService(baseURL: signIn.endpoint, transport: transport)
        do {
            let reply = try await service.saveName(entered, playerToken: signIn.playerToken)
            guard g == generation else { return }
            let name = reply.player.name
            do {
                try store.updateName(name, for: signIn.playerKey)
            } catch {
                guard g == generation else { return }
                nameError = .unreadable
                return
            }
            var updated = signIn
            updated.name = name
            updated.suggestedName = nil
            let previousGame: GameState = choice.isInitial ? .checking : (renameReturn?.game ?? .checking)
            let previous = SignedIn(name: name, game: previousGame, outage: false)
            renameReturn = nil
            savingName = false
            status = .signedIn(previous)
            await lookup(updated, previous: previous, generation: g, savedSignInCheck: false)
        } catch OnlineServiceError.server(let httpStatus, let code) where httpStatus == 409 && code == "nameTaken" {
            guard g == generation else { return }
            nameError = .taken
        } catch OnlineServiceError.server(let httpStatus, let code) where httpStatus == 422 && code == "invalidName" {
            guard g == generation else { return }
            nameError = .invalid
        } catch OnlineServiceError.server(let httpStatus, _) where httpStatus == 400 {
            guard g == generation else { return }
            nameError = .invalid
        } catch OnlineServiceError.server(let httpStatus, let code) where httpStatus == 401 && code == "invalidCredential" {
            guard g == generation else { return }
            invalidateSignIn()
        } catch {
            guard g == generation else { return }
            nameError = .unreachable
        }
    }

    // MARK: - Sign out

    /// Clears the saved sign-in at once, even offline; the service sign-out is best-effort and changes no game.
    func signOut() async {
        generation += 1
        let g = generation
        let saved = try? store.signIn()
        do {
            try store.clearSignIn()
        } catch {
            guard g == generation else { return }
            status = .signedOut(.unreadable)
            return
        }
        guard g == generation else { return }
        pendingExchange = nil
        nameError = nil
        renameReturn = nil
        savingName = false
        status = .signedOut(nil)
        google.signOut()
        if let saved {
            let service = OnlineService(baseURL: saved.endpoint, transport: transport)
            try? await service.signOut(playerToken: saved.playerToken)
        }
    }

    private func invalidateSignIn() {
        generation += 1
        try? store.clearSignIn()
        pendingExchange = nil
        nameError = nil
        renameReturn = nil
        savingName = false
        status = .signedOut(.invalidSignIn)
    }

    // MARK: - Game lookup

    /// The first-time name screen, prefilled with the suggestion saved at Player creation if there was one.
    private func initialNameChoice(for signIn: OnlineSignIn) -> NameChoice {
        NameChoice(prefilled: signIn.suggestedName ?? "", currentName: nil, isInitial: true)
    }

    private func lookup(_ signIn: OnlineSignIn, previous: SignedIn?, generation g: Int, savedSignInCheck: Bool) async {
        let service = OnlineService(baseURL: signIn.endpoint, transport: transport)
        do {
            let snapshot = try await service.lookupGame(playerToken: signIn.playerToken)
            guard g == generation else { return }
            var confirmedSignIn = signIn
            let name: String
            if let savedName = signIn.name {
                name = savedName
            } else if let snapshot, let own = snapshot.names.name(for: snapshot.seat) {
                name = own
                confirmedSignIn.name = own
                confirmedSignIn.suggestedName = nil
                try? store.updateName(own, for: signIn.playerKey)
            } else {
                nameError = nil
                status = .choosingName(initialNameChoice(for: signIn))
                return
            }
            let gameState: GameState
            if try store.pendingJoin(for: signIn.playerKey) != nil {
                // Lookup can still return the previous completed match while a requeue is unresolved.
                gameState = .pendingJoin(previousPendingStep(previous))
            } else if let snapshot {
                let earlier: OnlineGame? = if case .game(let game) = previous?.game { game } else { nil }
                gameState = .game(try makeGame(snapshot, signIn: confirmedSignIn, previous: earlier))
            } else {
                gameState = .none
            }
            status = .signedIn(SignedIn(name: name, game: gameState, outage: false))
        } catch OnlineServiceError.server(let httpStatus, let code) where httpStatus == 401 && code == "invalidCredential" {
            guard g == generation else { return }
            invalidateSignIn()
        } catch OnlineServiceError.server(let httpStatus, let code) where httpStatus == 422 && code == "actionNotAllowed" {
            guard g == generation else { return }
            nameError = nil
            status = .choosingName(initialNameChoice(for: signIn))
        } catch OnlineServiceError.server(let httpStatus, let code) where httpStatus == 410 {
            guard g == generation else { return }
            let removal = Self.removal(code)
            if let savedName = signIn.name {
                do {
                    let pending = try store.pendingJoin(for: signIn.playerKey)
                    if pending == nil { try store.clearPendingGameRequests(for: signIn.playerKey) }
                    let state: GameState = pending == nil ? .gone(removal) : .pendingJoin(previousPendingStep(previous))
                    status = .signedIn(SignedIn(name: savedName, game: state, outage: false))
                } catch {
                    status = .signedIn(SignedIn(name: savedName, game: previous?.game ?? .unreachable, outage: true))
                }
            } else {
                nameError = nil
                status = .choosingName(initialNameChoice(for: signIn))
            }
        } catch {
            // Leaving the screen cancels its check, which says nothing about the service; coming back checks again.
            guard g == generation, !Task.isCancelled else { return }
            if let previous {
                status = .signedIn(SignedIn(name: previous.name, game: previous.game, outage: true))
            } else if savedSignInCheck {
                status = .signInUnreachable
            } else {
                status = .signedOut(.serviceUnreachable)
            }
        }
    }

    private func previousPendingStep(_ previous: SignedIn?) -> PendingJoinStep {
        if case .pendingJoin(let step) = previous?.game {
            switch step {
            case .noAnswer, .couldNotSave, .unreachable: return step
            case .notSent, .checking: return .notSent
            }
        }
        return .notSent
    }

    private static func removal(_ code: String?) -> GameRemoval {
        switch code {
        case "gameExpired": .expired
        case "gameCancelled": .cancelled
        default: .removed
        }
    }

    private func clearRemovedGameRequests(playerKey: String) {
        if let pending = try? store.pendingJoin(for: playerKey) {
            try? store.clearPendingJoin(for: playerKey, joinID: pending.joinID)
        }
        try? store.clearPendingGameRequests(for: playerKey)
    }

    private func makeGame(_ snapshot: OnlineSnapshot, signIn: OnlineSignIn,
                          previous: OnlineGame? = nil) throws -> OnlineGame {
        let service = OnlineService(baseURL: signIn.endpoint, transport: transport)
        let reply = OnlineGameReply(seat: snapshot.seat, game: snapshot)
        let matchID = snapshot.match.id
        let pendingStore = store.pendingStore(playerKey: signIn.playerKey, matchID: matchID)
        return OnlineGame(service: service, matchID: matchID, playerToken: signIn.playerToken,
                          pendingStore: pendingStore, initialReply: reply, previous: previous,
                          hasUnresolvedAction: try pendingStore.load() != nil,
                          onInvalidCredential: { [weak self] in self?.invalidCredential(for: signIn) },
                          onRemoved: { [weak self] code in
                              self?.gameRemoved(matchID: matchID, signIn: signIn, code: code)
                          })
    }

    /// Whether the Player is still signed in as `signIn`. A board can be older than the latest check, when Resume is
    /// tapped while Online play is still checking, so what it reports counts until the sign-in changes.
    private func isCurrent(_ signIn: OnlineSignIn) -> Bool {
        (try? store.signIn())?.playerToken == signIn.playerToken
    }

    private func invalidCredential(for signIn: OnlineSignIn) {
        guard isCurrent(signIn) else { return }
        invalidateSignIn()
    }

    private func gameRemoved(matchID: String, signIn: OnlineSignIn, code: String?) {
        guard isCurrent(signIn), case .signedIn(let signed) = status else { return }
        guard case .game(let game) = signed.game, game.id == matchID else { return }
        // A check still running asked before the match went.
        generation += 1
        clearRemovedGameRequests(playerKey: signIn.playerKey)
        status = .signedIn(SignedIn(name: signed.name, game: .gone(Self.removal(code)), outage: false))
    }

    // MARK: - Join and pending join

    /// Whether a saved pending join exists to confirm, so a retry must use `retryJoin()`.
    var hasSavedPendingJoin: Bool {
        guard case .signedIn(let signed) = status, case .pendingJoin(let step) = signed.game else {
            return false
        }
        return step != .couldNotSave
    }

    /// Joins matchmaking for a fresh selected target, saving the pending join and target before sending it; if it
    /// cannot be saved, nothing is sent. A fresh join never replaces a saved pending join; retry that instead.
    func join(target: OnlineTarget) async {
        await sendJoin(freshTarget: target)
    }

    /// Retries the Player's saved pending join with its original target unchanged. Does nothing without one.
    func retryJoin() async {
        await sendJoin(freshTarget: nil)
    }

    private func sendJoin(freshTarget: OnlineTarget?) async {
        guard case .signedIn(let signed) = status else { return }
        // A join already saved is still saved when the record can't be read, so the next retry resolves it.
        let storeFailure: PendingJoinStep = hasSavedPendingJoin ? .noAnswer : .couldNotSave
        let saved: OnlineSignIn?
        do {
            saved = try store.signIn()
        } catch {
            status = .signedIn(SignedIn(name: signed.name, game: .pendingJoin(storeFailure), outage: false))
            return
        }
        guard let signIn = saved else {
            status = .signedOut(nil)
            return
        }
        let join: OnlinePendingJoin
        let retrying: Bool
        do {
            if let pending = try store.pendingJoin(for: signIn.playerKey) {
                guard freshTarget == nil else { return }
                if case .pendingJoin(.checking) = signed.game { return }
                join = pending
                retrying = true
            } else {
                guard !signed.outage, let target = freshTarget else { return }
                switch signed.game {
                case .none, .gone, .pendingJoin(.couldNotSave): break
                case .game(let game) where game.canQueueFromEntry: break
                default: return
                }
                join = OnlinePendingJoin(playerKey: signIn.playerKey, endpoint: signIn.endpoint,
                                         joinID: UUID().uuidString.lowercased(), target: target)
                retrying = false
                try store.savePendingJoin(join)
            }
        } catch {
            status = .signedIn(SignedIn(name: signed.name, game: .pendingJoin(storeFailure), outage: false))
            return
        }
        generation += 1
        let g = generation
        status = .signedIn(SignedIn(name: signed.name, game: .pendingJoin(.checking), outage: false))
        let service = OnlineService(baseURL: join.endpoint, transport: transport)
        do {
            let joined: OnlineSnapshot?
            do {
                joined = try await service.join(joinID: join.joinID, target: join.target,
                                                playerToken: signIn.playerToken).game
            } catch OnlineServiceError.server(let httpStatus, let code) where httpStatus == 409 && code == "activeGame" {
                // The Player is already in a match. The join stays saved until the lookup below finds that match, so
                // Retry still works if the lookup fails.
                joined = nil
            }
            let snapshot: OnlineSnapshot
            if let joined, !retrying {
                snapshot = joined
            } else {
                // A join receipt can refer to an older match. The current lookup takes precedence across matches.
                guard let current = try await service.lookupGame(playerToken: signIn.playerToken) else {
                    throw OnlineServiceError.invalidResponse
                }
                if let joined, joined.match.id == current.match.id, joined.revision >= current.revision {
                    snapshot = joined
                } else {
                    snapshot = current
                }
            }
            guard g == generation else { return }
            let game = try makeGame(snapshot, signIn: signIn)
            try store.clearPendingJoin(for: signIn.playerKey, joinID: join.joinID)
            status = .signedIn(SignedIn(name: signed.name, game: .game(game), outage: false))
        } catch OnlineServiceError.server(let httpStatus, let code) where httpStatus == 401 && code == "invalidCredential" {
            guard g == generation else { return }
            invalidateSignIn()
        } catch OnlineServiceError.server(let httpStatus, let code) where httpStatus == 410 {
            guard g == generation else { return }
            try? store.clearPendingJoin(for: signIn.playerKey, joinID: join.joinID)
            status = .signedIn(SignedIn(name: signed.name, game: .gone(Self.removal(code)), outage: false))
        } catch {
            guard g == generation else { return }
            status = .signedIn(SignedIn(name: signed.name, game: .pendingJoin(.noAnswer), outage: false))
        }
    }

    // MARK: - Views' convenience

    var signedOutNotice: SignedOutNotice? {
        if case .signedOut(let notice) = status { notice } else { nil }
    }

    var signedInGame: OnlineGame? {
        if case .signedIn(let signed) = status, case .game(let game) = signed.game { game } else { nil }
    }

    var signedInName: String? {
        if case .signedIn(let signed) = status { signed.name } else { nil }
    }

    // MARK: - Identity helpers

    /// 32 random bytes as unpadded base64url: a Player token, exchange nonce, join ID or cancellation ID.
    static func newToken() -> String? {
        var bytes = [UInt8](repeating: 0, count: 32)
        guard SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes) == errSecSuccess else { return nil }
        return Data(bytes).base64EncodedString()
            .replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
    }

    /// The Google subject claim, used only as this phone's local key for Player-scoped pending requests.
    static func subject(fromIDToken token: String) -> String? {
        let parts = token.split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count >= 2 else { return nil }
        var base64 = String(parts[1]).replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        while base64.count % 4 != 0 { base64.append("=") }
        guard let data = Data(base64Encoded: base64),
              let payload = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let subject = payload["sub"] as? String, !subject.isEmpty else { return nil }
        return subject
    }
}
