import Foundation
import Observation

@Observable final class OnlineAccess {
    private let store: KeychainOnlineSeatStore
    private(set) var game: OnlineGame?
    private(set) var seatUnreadable = false

    init(store: KeychainOnlineSeatStore = KeychainOnlineSeatStore()) {
        self.store = store
        #if DEBUG
        if let fixture = ProcessInfo.processInfo.environment["CUTE_UITEST_ONLINE_REPLY"] {
            let move = ProcessInfo.processInfo.environment["CUTE_UITEST_ONLINE_MOVE_REPLY"].map { Data($0.utf8) }
            let poll = ProcessInfo.processInfo.environment["CUTE_UITEST_ONLINE_POLL_REPLY"].map { Data($0.utf8) }
            game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: OnlineUITestTransport(data: Data(fixture.utf8), move: move, poll: poll)), gameID: "game-example", credential: "test-only", pendingStore: OnlineUITestPendingStore())
            return
        }
        #endif
        open()
    }

    func open() {
        do {
            guard let seat = try store.seat() else { game = nil; return }
            game = OnlineGame(service: OnlineService(baseURL: seat.endpoint, transport: URLSessionOnlineTransport()), gameID: seat.gameID, credential: seat.credential, pendingStore: store)
            seatUnreadable = false
        } catch { seatUnreadable = true }
    }

    #if DEBUG
    func provision(_ seat: OnlineSeat) throws {
        try store.provision(seat)
        open()
    }
    #endif
}

#if DEBUG
private final class OnlineUITestTransport: OnlineTransport {
    private var current: Data
    private let move: Data?
    private let poll: Data?
    private var reads = 0
    init(data: Data, move: Data?, poll: Data?) { current = data; self.move = move; self.poll = poll }
    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        let response: Data
        if request.httpMethod == "POST", let move {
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
