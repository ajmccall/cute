#if DEBUG
import Foundation
import Security

extension UITestHarness {
    /// Debug builds only: chooses the online adapters `CuteApp` passes to `OnlineAccess`, from the launch
    /// environment. A UI test can give its scenario a Keychain account of its own, a saved Seat whose game the
    /// service's replies are scripted for, a scripted answer to a join, a failing save and a server address.
    /// With none of its keys set these are the adapters a debug build plays with. Release builds contain none of this.
    struct Online {
        /// The scenario's own Keychain account, in place of the app's.
        static let accountKey = "CUTE_UITEST_ONLINE_ACCOUNT"
        /// A game reply as JSON. The phone starts with a Seat in that game, held in memory, and the
        /// service answers every request from the keys below instead of the network.
        static let replyKey = "CUTE_UITEST_ONLINE_REPLY"
        /// With `replyKey`: the reply to an action, which becomes the game's state.
        static let moveReplyKey = "CUTE_UITEST_ONLINE_MOVE_REPLY"
        /// With `replyKey`: the game's state from the second read onwards.
        static let pollReplyKey = "CUTE_UITEST_ONLINE_POLL_REPLY"
        /// With `replyKey`, "1": the service says the game is removed.
        static let gameRemovedKey = "CUTE_UITEST_ONLINE_GAME_REMOVED"
        /// With `moveReplyKey`, "1": the reply to an action takes eight seconds.
        static let holdActionKey = "CUTE_UITEST_HOLD_ACTION"
        /// The HTTP status the service answers a join with, instead of the network. It also gives a
        /// new join a server address.
        static let joinStatusKey = "CUTE_UITEST_ONLINE_JOIN_STATUS"
        /// With `joinStatusKey` 200: the reply to the join, and to reads of the joined game.
        static let joinReplyKey = "CUTE_UITEST_ONLINE_JOIN_REPLY"
        /// With `joinStatusKey`, "1": reads of the joined game fail as if offline.
        static let getFailKey = "CUTE_UITEST_ONLINE_GET_FAIL"
        /// "1": saving a Pending join fails.
        static let joinSaveFailKey = "CUTE_UITEST_ONLINE_JOIN_SAVE_FAIL"
        /// The server address a new join is sent to, in place of the one saved through the checkpoint.
        static let endpointKey = "CUTE_UITEST_ONLINE_ENDPOINT"
        /// The Invite the join form starts with.
        static let inviteKey = "CUTE_UITEST_ONLINE_INVITE"

        private static let scriptedEndpoint = URL(string: "https://example.test")!
        private static let scriptedSeat = OnlineSeat(endpoint: scriptedEndpoint, gameID: "game-example", credential: "test-only")

        let environment: [String: String]

        var invite: String { environment[Self.inviteKey] ?? "" }

        func makeSeatStore() -> any OnlineSeatStore {
            if environment[Self.replyKey] != nil {
                return OnlineUITestSeatStore(seat: Self.scriptedSeat)
            }
            let store = KeychainOnlineSeatStore(account: environment[Self.accountKey] ?? "online-playtest")
            return environment[Self.joinSaveFailKey] == "1" ? OnlineUIJoinSaveFailingStore(wrapped: store) : store
        }

        func makeRoute() -> any OnlineServiceRoute {
            HTTPOnlineServiceRoute(transport: makeTransport())
        }

        func makeAddress(saved: SavedOnlineServerAddress) -> any OnlineServerAddress {
            if environment[Self.joinStatusKey] != nil {
                return OnlineUITestAddress(given: Self.scriptedEndpoint, operatorAddress: saved)
            }
            if let endpoint = environment[Self.endpointKey] {
                return OnlineUITestAddress(given: URL(string: endpoint), operatorAddress: saved)
            }
            return saved
        }

        private func makeTransport() -> any OnlineTransport {
            if let reply = environment[Self.replyKey] {
                return OnlineUITestTransport(
                    data: Data(reply.utf8),
                    move: environment[Self.moveReplyKey].map { Data($0.utf8) },
                    poll: environment[Self.pollReplyKey].map { Data($0.utf8) },
                    removed: environment[Self.gameRemovedKey],
                    holdsAction: environment[Self.holdActionKey] == "1",
                    cancellation: environment["CUTE_UITEST_ONLINE_CANCEL"])
            }
            if let status = environment[Self.joinStatusKey].flatMap(Int.init) {
                return OnlineUIJoinTransport(
                    status: status,
                    reply: environment[Self.joinReplyKey] ?? "{}",
                    failsReads: environment[Self.getFailKey] == "1",
                    removalCode: environment[Self.gameRemovedKey],
                    holdJoin: environment["CUTE_UITEST_HOLD_JOIN"] == "1",
                    succeedOnRetry: environment["CUTE_UITEST_JOIN_RETRY_SUCCEEDS"] == "1")
            }
            return URLSessionOnlineTransport()
        }
    }
}

private struct OnlineUITestAddress: OnlineServerAddress {
    /// What a new join is sent to in place of the saved address.
    let given: URL?
    let operatorAddress: SavedOnlineServerAddress

    func current() -> URL? { given }
    var saved: String { operatorAddress.saved }
    func save(_ address: String) { operatorAddress.save(address) }
}

final class OnlineUIJoinTransport: OnlineTransport {
    let status: Int
    let reply: String
    let failsReads: Bool
    let removalCode: String?
    let holdJoin: Bool
    let succeedOnRetry: Bool
    private var joins = 0
    private var firstJoinBody: Data?
    private var firstJoinAuthorization: String?

    init(status: Int, reply: String, failsReads: Bool, removalCode: String?, holdJoin: Bool, succeedOnRetry: Bool) {
        self.status = status; self.reply = reply; self.failsReads = failsReads
        self.removalCode = removalCode; self.holdJoin = holdJoin; self.succeedOnRetry = succeedOnRetry
    }

    private func sameJSONBody(_ left: Data?, _ right: Data?) -> Bool {
        guard let left, let right,
              let first = try? JSONSerialization.jsonObject(with: left) as? [String: String],
              let second = try? JSONSerialization.jsonObject(with: right) as? [String: String] else { return false }
        return first == second
    }

    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        if request.httpMethod == "GET", failsReads { throw URLError(.notConnectedToInternet) }
        if request.httpMethod == "POST" {
            joins += 1
            if joins == 1 {
                firstJoinBody = request.httpBody
                firstJoinAuthorization = request.value(forHTTPHeaderField: "Authorization")
            } else if succeedOnRetry && (!sameJSONBody(request.httpBody, firstJoinBody) || request.value(forHTTPHeaderField: "Authorization") != firstJoinAuthorization) {
                throw URLError(.badServerResponse)
            }
            if holdJoin {
                await Task.detached { try? await Task.sleep(for: .seconds(8)) }.value
                if joins > 1 { throw URLError(.badServerResponse) }
            }
        }
        let status = succeedOnRetry && (joins > 1 || request.httpMethod == "GET") ? 200 : status
        let body = status == 200 ? reply : (status == 410 ? (removalCode == "expired" ? #"{"error":"gameExpired"}"# : #"{"error":"gameRemoved"}"#) : #"{"error":"inviteUnavailable"}"#)
        return (Data(body.utf8), HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil)!)
    }
}

private final class OnlineUITestTransport: OnlineTransport {
    private var current: Data
    private let move: Data?
    private let poll: Data?
    private var removed: String?
    private let holdsAction: Bool
    private let cancellation: String?
    private var reads = 0
    private var cancelled = false

    init(data: Data, move: Data?, poll: Data?, removed: String?, holdsAction: Bool, cancellation: String?) {
        current = data
        self.move = move
        self.poll = poll
        self.removed = removed
        self.holdsAction = holdsAction
        self.cancellation = cancellation
    }

    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        if let removed {
            if request.url?.lastPathComponent == "associate" { self.removed = nil }
            let code = removed == "expired" ? "gameExpired" : "gameRemoved"
            let body = try JSONSerialization.data(withJSONObject: ["error": code])
            return (body, HTTPURLResponse(url: request.url!, statusCode: 410, httpVersion: nil, headerFields: nil)!)
        }
        if request.url?.lastPathComponent == "associate", cancelled {
            let body = Data(#"{"error":"gameCancelled"}"#.utf8)
            return (body, HTTPURLResponse(url: request.url!, statusCode: 410, httpVersion: nil, headerFields: nil)!)
        }
        if request.url?.lastPathComponent == "cancel-waiting", let cancellation {
            cancelled = cancellation == "cancelled"
            let body = try JSONSerialization.data(withJSONObject: ["outcome": cancellation])
            return (body, HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!)
        }
        let response: Data
        if request.httpMethod == "POST", let move {
            if holdsAction {
                try await Task.sleep(for: .seconds(8))
            }
            response = move
            try updateCurrent(move)
        } else {
            reads += 1
            if reads > 1, let poll { try updateCurrent(poll) }
            response = current
        }
        return (response, HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!)
    }

    private func updateCurrent(_ data: Data) throws {
        var object = try JSONSerialization.jsonObject(with: data) as! [String: Any]
        object.removeValue(forKey: "acceptedRevision")
        current = try JSONSerialization.data(withJSONObject: object)
    }
}

/// The scripted game's Seat and its unresolved action, held in memory for one launch.
private final class OnlineUITestSeatStore: OnlineSeatStore {
    struct NothingToChange: Error {}
    private var held: OnlineSeat?
    private var join: OnlinePendingJoin?
    private var matchmaking: OnlineMatchmakingJoin?
    private var installation: String?
    private var pending: OnlineAction?
    private var cancellationID: String?
    func cancellation() throws -> String? { cancellationID }
    func saveCancellation(_ id: String) throws { cancellationID = id }
    func clearCancellation() throws { cancellationID = nil }

    init(seat: OnlineSeat) { held = seat }

    func installationSecret() throws -> String? { installation }
    func saveInstallationSecret(_ secret: String) throws {
        guard held != nil, installation == nil || installation == secret else { throw NothingToChange() }
        installation = secret
    }
    func matchmakingJoin() throws -> OnlineMatchmakingJoin? { matchmaking }
    func saveMatchmakingJoin(_ join: OnlineMatchmakingJoin) throws {
        guard held == nil, self.join == nil, matchmaking == nil,
              installation == nil || installation == join.installation else { throw NothingToChange() }
        installation = join.installation
        matchmaking = join
    }
    func acceptMatchmakingJoin(_ seat: OnlineSeat) throws {
        guard held == nil, let join = matchmaking, seat.endpoint == join.endpoint,
              seat.credential == join.credential else { throw NothingToChange() }
        held = seat
        matchmaking = nil
    }
    func discardMatchmakingJoin() throws {
        guard held == nil, matchmaking != nil else { throw NothingToChange() }
        matchmaking = nil
    }

    func seat() throws -> OnlineSeat? { held }
    func pendingJoin() throws -> OnlinePendingJoin? { join }
    func load() throws -> OnlineAction? { pending }
    func save(_ action: OnlineAction) throws { pending = action }
    func clear() throws { pending = nil }

    func saveJoin(_ join: OnlinePendingJoin) throws {
        guard held == nil, self.join == nil, matchmaking == nil else { throw NothingToChange() }
        self.join = join
    }

    func acceptJoin(_ seat: OnlineSeat) throws {
        guard join != nil, held == nil else { throw NothingToChange() }
        held = seat
        join = nil
        pending = nil
    }

    func discardJoin() throws {
        guard join != nil, held == nil else { throw NothingToChange() }
        join = nil
    }

    func provision(_ seat: OnlineSeat) throws {
        guard held == nil, join == nil, matchmaking == nil else { throw NothingToChange() }
        held = seat
    }

    func removeSeat(_ seat: OnlineSeat) throws {
        guard held == seat, join == nil else { throw NothingToChange() }
        held = nil
        pending = nil
        cancellationID = nil
    }
}

/// The phone's own record, except that a Pending join cannot be saved.
private struct OnlineUIJoinSaveFailingStore: OnlineSeatStore {
    let wrapped: KeychainOnlineSeatStore

    func saveJoin(_ join: OnlinePendingJoin) throws {
        throw KeychainOnlineSeatStore.StoreError(status: errSecNotAvailable)
    }

    func installationSecret() throws -> String? { try wrapped.installationSecret() }
    func saveInstallationSecret(_ secret: String) throws { try wrapped.saveInstallationSecret(secret) }
    func matchmakingJoin() throws -> OnlineMatchmakingJoin? { try wrapped.matchmakingJoin() }
    func saveMatchmakingJoin(_ join: OnlineMatchmakingJoin) throws {
        throw KeychainOnlineSeatStore.StoreError(status: errSecNotAvailable)
    }
    func acceptMatchmakingJoin(_ seat: OnlineSeat) throws { try wrapped.acceptMatchmakingJoin(seat) }
    func discardMatchmakingJoin() throws { try wrapped.discardMatchmakingJoin() }
    func cancellation() throws -> String? { try wrapped.cancellation() }
    func saveCancellation(_ id: String) throws { try wrapped.saveCancellation(id) }
    func clearCancellation() throws { try wrapped.clearCancellation() }
    func seat() throws -> OnlineSeat? { try wrapped.seat() }
    func pendingJoin() throws -> OnlinePendingJoin? { try wrapped.pendingJoin() }
    func acceptJoin(_ seat: OnlineSeat) throws { try wrapped.acceptJoin(seat) }
    func discardJoin() throws { try wrapped.discardJoin() }
    func provision(_ seat: OnlineSeat) throws { try wrapped.provision(seat) }
    func removeSeat(_ seat: OnlineSeat) throws { try wrapped.removeSeat(seat) }
    func load() throws -> OnlineAction? { try wrapped.load() }
    func save(_ action: OnlineAction) throws { try wrapped.save(action) }
    func clear() throws { try wrapped.clear() }
}
#endif
