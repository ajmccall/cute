import Foundation
import Observation
import Security

@Observable final class OnlineAccess {
    private let store: KeychainOnlineSeatStore
    private(set) var game: OnlineGame?
    private(set) var seatUnreadable = false
    enum JoinStatus { case idle, checking, disconnected, invalid, saveFailed, removed }
    private(set) var joinStatus: JoinStatus = .idle
    private(set) var hasPendingJoin = false
    private var joining = false
    private let endpointDefaultsKey = "onlinePlaytestEndpoint"

    init(store: KeychainOnlineSeatStore? = nil) {
        #if DEBUG
        let account = ProcessInfo.processInfo.environment["CUTE_UITEST_ONLINE_ACCOUNT"] ?? "online-playtest"
        self.store = store ?? KeychainOnlineSeatStore(account: account)
        #else
        self.store = store ?? KeychainOnlineSeatStore()
        #endif
        #if DEBUG
        if let fixture = ProcessInfo.processInfo.environment["CUTE_UITEST_ONLINE_REPLY"] {
            let move = ProcessInfo.processInfo.environment["CUTE_UITEST_ONLINE_MOVE_REPLY"].map { Data($0.utf8) }
            let poll = ProcessInfo.processInfo.environment["CUTE_UITEST_ONLINE_POLL_REPLY"].map { Data($0.utf8) }
            if ProcessInfo.processInfo.environment["CUTE_UITEST_ONLINE_GAME_REMOVED"] == "1" {
                try? self.store.provision(OnlineSeat(endpoint: URL(string: "https://example.test")!, gameID: "game-example", credential: "test-only"))
            }
            game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: OnlineUITestTransport(data: Data(fixture.utf8), move: move, poll: poll)), gameID: "game-example", credential: "test-only", pendingStore: OnlineUITestPendingStore())
            return
        }
        #endif
        open()
    }

    func open(initialReply: OnlineGameReply? = nil) {
        do {
            hasPendingJoin = try store.pendingJoin() != nil
            guard let seat = try store.seat() else { game = nil; seatUnreadable = false; return }
            game = OnlineGame(service: service(for: seat.endpoint), gameID: seat.gameID, credential: seat.credential, pendingStore: store, initialReply: initialReply)
            seatUnreadable = false
        } catch { seatUnreadable = true }
    }

    func discardRemovedGame(_ removed: OnlineGame) -> Bool {
        guard game === removed, removed.connection == .unavailable else { return false }
        do {
            guard let seat = try store.seat(), removed.isSeat(seat) else { throw KeychainOnlineSeatStore.StoreError(status: errSecItemNotFound) }
            try store.removeSeat(seat)
            game = nil
            seatUnreadable = false
            return true
        } catch {
            seatUnreadable = true
            return false
        }
    }

    private func service(for endpoint: URL) -> OnlineService {
        #if DEBUG
        if let status = ProcessInfo.processInfo.environment["CUTE_UITEST_ONLINE_JOIN_STATUS"].flatMap(Int.init) {
            return OnlineService(baseURL: endpoint, transport: OnlineUIJoinTransport(status: status))
        }
        #endif
        return OnlineService(baseURL: endpoint, transport: URLSessionOnlineTransport())
    }

    func join(_ enteredInvite: String? = nil) async {
        guard !joining else { return }
        joining = true
        defer { joining = false }
        joinStatus = .checking
        do {
            let pending: OnlinePendingJoin
            if let existing = try store.pendingJoin() {
                pending = existing
            } else {
                guard let invite = enteredInvite?.trimmingCharacters(in: .whitespacesAndNewlines), !invite.isEmpty,
                      let endpoint = configuredEndpoint else { joinStatus = .disconnected; return }
                var bytes = [UInt8](repeating: 0, count: 32)
                guard SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes) == errSecSuccess else { joinStatus = .saveFailed; return }
                let credential = Data(bytes).base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
                pending = OnlinePendingJoin(endpoint: endpoint, invite: invite, credential: credential)
                do { try store.saveJoin(pending) } catch { joinStatus = .saveFailed; return }
                hasPendingJoin = true
            }
            let reply = try await service(for: pending.endpoint).join(invite: pending.invite, credential: pending.credential)
            guard reply.seat == "black", !reply.game.id.isEmpty, reply.game.revision >= 0,
                  ["playing", "awaitingDouble", "finished"].contains(reply.game.state),
                  reply.game.fen.flatMap(Position.init(fen:)) != nil else { throw OnlineServiceError.invalidResponse }
            try store.acceptJoin(OnlineSeat(endpoint: pending.endpoint, gameID: reply.game.id, credential: pending.credential))
            joinStatus = .idle
            open(initialReply: reply)
        } catch OnlineServiceError.server(let status, let code) where status == 410 && code == "gameRemoved" {
            do { try store.discardJoin(); hasPendingJoin = false; joinStatus = .removed }
            catch { joinStatus = .saveFailed }
        } catch OnlineServiceError.server(let status, let code) where status == 403 && code == "inviteUnavailable" {
            do { try store.discardJoin(); hasPendingJoin = false; joinStatus = .invalid }
            catch { joinStatus = .saveFailed }
        } catch {
            joinStatus = .disconnected
        }
    }

    private var configuredEndpoint: URL? {
        #if DEBUG
        if ProcessInfo.processInfo.environment["CUTE_UITEST_ONLINE_JOIN_STATUS"] != nil { return URL(string: "https://example.test") }
        if let endpoint = ProcessInfo.processInfo.environment["CUTE_UITEST_ONLINE_ENDPOINT"] { return URL(string: endpoint) }
        return endpointDefaults.string(forKey: endpointDefaultsKey).flatMap(URL.init(string:))
        #else
        return nil
        #endif
    }

    #if DEBUG
    private var endpointDefaults: UserDefaults {
        if let name = ProcessInfo.processInfo.environment["CUTE_UITEST_GAME_FILE"], let defaults = UserDefaults(suiteName: name) { return defaults }
        return .standard
    }
    var endpointConfiguration: String { endpointDefaults.string(forKey: endpointDefaultsKey) ?? "" }
    func configureEndpoint(_ value: String) -> Bool {
        let value = value.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let url = URL(string: value), let components = URLComponents(url: url, resolvingAgainstBaseURL: false),
              components.scheme?.lowercased() == "https", components.host != nil, components.user == nil,
              components.password == nil, components.query == nil, components.fragment == nil,
              components.path.isEmpty || components.path == "/" else { return false }
        endpointDefaults.set(value, forKey: endpointDefaultsKey)
        return true
    }

    func provision(_ seat: OnlineSeat) throws {
        try store.provision(seat)
        open()
    }
    #endif
}

#if DEBUG
private struct OnlineUIJoinTransport: OnlineTransport {
    let status: Int
    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        if request.httpMethod == "GET", ProcessInfo.processInfo.environment["CUTE_UITEST_ONLINE_GET_FAIL"] == "1" { throw URLError(.notConnectedToInternet) }
        let body = status == 200 ? (ProcessInfo.processInfo.environment["CUTE_UITEST_ONLINE_JOIN_REPLY"] ?? "{}") : (status == 410 ? #"{"error":"gameRemoved"}"# : #"{"error":"inviteUnavailable"}"#)
        return (Data(body.utf8), HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil)!)
    }
}
private final class OnlineUITestTransport: OnlineTransport {
    private var current: Data
    private let move: Data?
    private let poll: Data?
    private var reads = 0
    init(data: Data, move: Data?, poll: Data?) { current = data; self.move = move; self.poll = poll }
    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        if ProcessInfo.processInfo.environment["CUTE_UITEST_ONLINE_GAME_REMOVED"] == "1" {
            return (Data(#"{"error":"gameRemoved"}"#.utf8), HTTPURLResponse(url: request.url!, statusCode: 410, httpVersion: nil, headerFields: nil)!)
        }
        let response: Data
        if request.httpMethod == "POST", let move {
            if ProcessInfo.processInfo.environment["CUTE_UITEST_HOLD_ACTION"] == "1" {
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
private final class OnlineUITestPendingStore: OnlinePendingStore {
    private var pending: OnlineAction?
    func load() throws -> OnlineAction? { pending }
    func save(_ action: OnlineAction) throws { pending = action }
    func clear() throws { pending = nil }
}
#endif
