import Foundation
import Observation
import Security

/// The one owner of what this phone holds for online play: its Seat, or its Pending join.
@Observable final class OnlineAccess {
    enum Status {
        /// The saved record has not been read yet.
        case checking
        case noSeat
        /// A new join was not sent, and the phone holds nothing.
        case joinNotSent(JoinProblem)
        case pendingJoin(PendingJoinStep)
        /// The service refused the Invite, and the Pending join is removed.
        case inviteRefused
        /// The service said the Invite's game is gone, and the Pending join is removed.
        case gameRemoved
        case gameExpired
        case seat(OnlineGame)
        /// The saved record cannot be read. It is not treated as absent.
        case cannotRead
    }

    enum JoinProblem {
        /// There was no Invite or no server address to send it to, or the saved record could not be read.
        case noAnswer
        /// The Pending join could not be saved.
        case couldNotSave
    }

    /// How far this launch has got with the Pending join.
    enum PendingJoinStep {
        /// Read from the saved record, and not sent in this launch.
        case notSent
        case checking
        /// Tried in this launch, and the service has not confirmed its outcome.
        case noAnswer
        /// The service settled the join, but the Pending join could not be removed.
        case couldNotSave
    }

    enum Discard {
        case discarded
        /// The game is not this phone's Seat, or the service has not said it is removed.
        case notRemoved
        /// The Seat could not be read or removed, so it is kept.
        case failed
    }

    private(set) var status: Status = .checking
    private let store: any OnlineSeatStore
    private let route: any OnlineServiceRoute
    private let address: any OnlineServerAddress
    private var joining = false

    init(store: any OnlineSeatStore, route: any OnlineServiceRoute, address: any OnlineServerAddress) {
        self.store = store
        self.route = route
        self.address = address
        open()
    }

    /// Reads what the phone has saved. A Pending join keeps the step this launch has reached with it.
    func open() {
        open(initialReply: nil)
    }

    private func open(initialReply: OnlineGameReply?) {
        do {
            let join = try store.pendingJoin()
            let matchmakingJoin = try store.matchmakingJoin()
            guard let seat = try store.seat() else {
                if join == nil && matchmakingJoin == nil {
                    status = .noSeat
                } else if case .pendingJoin = status {
                    // Already known: reading it again does not undo what this launch did with it.
                } else {
                    status = .pendingJoin(.notSent)
                }
                return
            }
            status = .seat(OnlineGame(service: route.service(at: seat.endpoint), gameID: seat.gameID, credential: seat.credential,
                                      pendingStore: store, initialReply: initialReply))
        } catch {
            status = .cannotRead
        }
    }

    /// Resume a legacy invite claim as saved; otherwise start or retry matchmaking.
    func startOrResumeJoin() async {
        do {
            if try store.pendingJoin() != nil {
                await join()
            } else {
                await matchmake()
            }
        } catch {
            status = .cannotRead
        }
    }

    /// Retry the exact durable matchmaking request; never send before the Keychain write succeeds.
    func matchmake() async {
        guard !joining else { return }
        if case .seat = status { return }
        joining = true
        defer { joining = false }
        let join: OnlineMatchmakingJoin
        do {
            guard try store.seat() == nil, try store.pendingJoin() == nil else { return }
            if let saved = try store.matchmakingJoin() {
                join = saved
            } else {
                guard let endpoint = address.current() else { status = .joinNotSent(.noAnswer); return }
                guard let installation = try store.installationSecret() ?? Self.newCredential(),
                      let credential = Self.newCredential() else { status = .joinNotSent(.couldNotSave); return }
                join = OnlineMatchmakingJoin(endpoint: endpoint, installation: installation,
                                             joinID: UUID().uuidString.lowercased(), credential: credential)
                try store.saveMatchmakingJoin(join)
            }
        } catch {
            status = .joinNotSent(.couldNotSave)
            return
        }
        status = .pendingJoin(.checking)
        let awaitResult = await route.matchmake(join)
        switch awaitResult {
        case .joined(let seat, let reply):
            guard ["white", "black"].contains(reply.seat), !reply.game.id.isEmpty,
                  reply.game.revision >= 0, ["waiting", "playing", "awaitingDouble", "finished"].contains(reply.game.state),
                  reply.game.fen.flatMap(Position.init(fen:)) != nil else {
                status = .pendingJoin(.noAnswer)
                return
            }
            do { try store.acceptMatchmakingJoin(seat) } catch { status = .pendingJoin(.couldNotSave); return }
            open(initialReply: reply)
        case .removed, .expired:
            do {
                try store.discardMatchmakingJoin()
                if case .expired = awaitResult { status = .gameExpired } else { status = .gameRemoved }
            }
            catch { status = .pendingJoin(.couldNotSave) }
        case .refused, .noAnswer:
            status = .pendingJoin(.noAnswer)
        }
    }

    func join(_ enteredInvite: String? = nil) async {
        guard !joining else { return }
        if case .seat = status { return }
        joining = true
        defer { joining = false }
        let before = status
        let saved: OnlinePendingJoin?
        do {
            saved = try store.pendingJoin()
        } catch {
            // Not treated as absent: nothing is saved over the record, and nothing is sent.
            switch before {
            case .pendingJoin: status = .pendingJoin(.noAnswer)
            case .cannotRead: break
            case .checking, .noSeat, .joinNotSent, .inviteRefused, .gameRemoved, .gameExpired, .seat: status = .joinNotSent(.noAnswer)
            }
            return
        }
        let join: OnlinePendingJoin
        if let saved {
            join = saved
        } else {
            guard let invite = enteredInvite?.trimmingCharacters(in: .whitespacesAndNewlines), !invite.isEmpty,
                  let endpoint = address.current() else { status = .joinNotSent(.noAnswer); return }
            guard let credential = Self.newCredential() else { status = .joinNotSent(.couldNotSave); return }
            join = OnlinePendingJoin(endpoint: endpoint, invite: invite, credential: credential)
            do { try store.saveJoin(join) } catch { status = .joinNotSent(.couldNotSave); return }
        }
        status = .pendingJoin(.checking)
        switch await route.join(join) {
        case .joined(let seat, let reply):
            guard Self.isBlacksSeatInAStartedGame(reply) else { status = .pendingJoin(.noAnswer); return }
            do { try store.acceptJoin(seat) } catch { status = .pendingJoin(.noAnswer); return }
            open(initialReply: reply)
        case .refused:
            discardJoin(settledAs: .inviteRefused)
        case .removed:
            discardJoin(settledAs: .gameRemoved)
        case .expired:
            discardJoin(settledAs: .gameExpired)
        case .noAnswer:
            status = .pendingJoin(.noAnswer)
        }
    }

    /// The service settled the join without a Seat, so the Pending join is removed. If it cannot be, it is kept.
    private func discardJoin(settledAs settled: Status) {
        do {
            try store.discardJoin()
            status = settled
        } catch {
            status = .pendingJoin(.couldNotSave)
        }
    }

    /// An Invite gives Black's Seat in a game that has started. Any other reply settles nothing.
    private static func isBlacksSeatInAStartedGame(_ reply: OnlineGameReply) -> Bool {
        reply.seat == "black" && !reply.game.id.isEmpty && reply.game.revision >= 0
            && ["playing", "awaitingDouble", "finished"].contains(reply.game.state)
            && reply.game.fen.flatMap(Position.init(fen:)) != nil
    }

    /// A Seat credential of this phone's own making: 32 random bytes, as unpadded base64url.
    private static func newCredential() -> String? {
        var bytes = [UInt8](repeating: 0, count: 32)
        guard SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes) == errSecSuccess else { return nil }
        return Data(bytes).base64EncodedString()
            .replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
    }

    /// Retain the old seat until association is confirmed, including after an uncertain reply.
    func joinAfterFinished(_ game: OnlineGame) async {
        guard case .seat(let held) = status, held === game, game.connection == .current,
              game.reply?.game.state == "finished", !joining else { return }
        joining = true
        defer { joining = false }
        guard await resolveAssociationAndRemove(game, allowFinished: true) else { return }
        status = .noSeat
    }

    func releaseRemovedGame(_ game: OnlineGame) async -> Discard {
        guard case .seat(let held) = status, held === game, game.connection == .unavailable, !joining else { return .notRemoved }
        joining = true
        defer { joining = false }
        guard await resolveAssociationAndRemove(game, allowFinished: false) else { return .failed }
        status = .noSeat
        return .discarded
    }

    private func resolveAssociationAndRemove(_ game: OnlineGame, allowFinished: Bool) async -> Bool {
        do {
            guard let seat = try store.seat(), game.isSeat(seat) else { return false }
            let installation: String
            if let saved = try store.installationSecret() { installation = saved }
            else {
                guard let generated = Self.newCredential() else { return false }
                try store.saveInstallationSecret(generated)
                installation = generated
            }
            do {
                let reply = try await route.service(at: seat.endpoint).associate(gameID: seat.gameID, credential: seat.credential, installation: installation)
                guard allowFinished, reply.game.id == seat.gameID, reply.game.state == "finished" else { return false }
            } catch OnlineServiceError.server(let status, let code) where status == 410 && ["gameRemoved", "gameExpired", "gameCancelled"].contains(code) {
                // Authenticated removal settles association without discarding the installation identity.
            }
            try store.removeSeat(seat)
            return true
        } catch { return false }
    }

    func discardRemovedGame(_ removed: OnlineGame) -> Discard {
        guard case .seat(let game) = status, game === removed, removed.connection == .unavailable else { return .notRemoved }
        do {
            guard let seat = try store.seat(), removed.isSeat(seat) else { return .failed }
            try store.removeSeat(seat)
            status = .noSeat
            return .discarded
        } catch {
            return .failed
        }
    }

    #if DEBUG
    /// Debug builds only: the server address an operator saved through the connection checkpoint.
    var endpointConfiguration: String { address.saved }

    func configureEndpoint(_ value: String) -> Bool {
        let value = value.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let url = URL(string: value), OnlineService.accepts(url) else { return false }
        address.save(value)
        return true
    }

    /// Debug builds only: installs a Seat an operator provisioned. It cannot replace what the phone already holds.
    func provision(_ seat: OnlineSeat) throws {
        try store.provision(seat)
        open()
    }
    #endif
}
