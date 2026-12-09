import Foundation
import Testing
@testable import Cute

@MainActor @Suite struct OnlineSeatStoreTests {
    @Test func matchmakingRetriesThePersistedRequestAfterReopen() async throws {
        let account = UUID().uuidString
        let store = KeychainOnlineSeatStore(account: account)
        defer { try? store.removeForTesting() }
        let transport = MatchmakingFailureTransport()
        let route = HTTPOnlineServiceRoute(transport: transport)
        let address = MatchmakingAddress()
        let access = OnlineAccess(store: store, route: route, address: address)
        await access.matchmake()
        let stored = try store.matchmakingJoin()
        let saved = try #require(stored)
        #expect(transport.requests.count == 1)
        let reopened = OnlineAccess(store: store, route: route, address: address)
        await reopened.matchmake()
        #expect(transport.requests.count == 2)
        let first = try JSONSerialization.jsonObject(with: #require(transport.requests[0].httpBody)) as? [String: String]
        let second = try JSONSerialization.jsonObject(with: #require(transport.requests[1].httpBody)) as? [String: String]
        #expect(first == second)
        #expect(transport.requests[0].value(forHTTPHeaderField: "Authorization") == "Bearer \(saved.installation)")
        #expect(try store.matchmakingJoin() == saved)
    }

    @Test func matchmakingIdentityAndPendingJoinSurviveReopenAndSeatRemoval() throws {
        let account = UUID().uuidString
        let store = KeychainOnlineSeatStore(account: account)
        defer { try? store.removeForTesting() }
        let endpoint = URL(string: "https://example.test")!
        let join = OnlineMatchmakingJoin(endpoint: endpoint, installation: "installation-secret", joinID: UUID().uuidString, credential: "seat-secret")
        try store.saveMatchmakingJoin(join)
        let reopened = KeychainOnlineSeatStore(account: account)
        #expect(try reopened.matchmakingJoin() == join)
        let seat = OnlineSeat(endpoint: endpoint, gameID: "game", credential: join.credential)
        try reopened.acceptMatchmakingJoin(seat)
        #expect(try reopened.matchmakingJoin() == nil)
        #expect(try reopened.installationSecret() == join.installation)
        try reopened.removeSeat(seat)
        #expect(try reopened.installationSecret() == join.installation)
        #expect(try reopened.seat() == nil)
    }

    @Test func removingAConfirmedSeatCannotEraseADifferentSeat() throws {
        let store = KeychainOnlineSeatStore(account: UUID().uuidString)
        defer { try? store.removeForTesting() }
        let seat = OnlineSeat(endpoint: URL(string: "https://example.test")!, gameID: "old", credential: "old-credential")
        let other = OnlineSeat(endpoint: seat.endpoint, gameID: "new", credential: "new-credential")
        try store.provision(seat)
        let action = OnlineAction(actionId: UUID().uuidString, expectedRevision: 0, kind: "resign", from: nil, to: nil, promotion: nil)
        try store.save(action)
        #expect(throws: (any Error).self) { try store.removeSeat(other) }
        #expect(try store.seat() == seat)
        #expect(try store.load()?.actionId == action.actionId)
        try store.removeSeat(seat)
        #expect(try store.seat() == nil)
        try store.provision(other)
        #expect(try store.seat() == other)
    }

    @Test func removingASeatRemovesItsUnresolvedAction() throws {
        let store = KeychainOnlineSeatStore(account: UUID().uuidString)
        defer { try? store.removeForTesting() }
        let seat = OnlineSeat(endpoint: URL(string: "https://example.test")!, gameID: "old", credential: "old-credential")
        try store.provision(seat)
        try store.save(OnlineAction(actionId: UUID().uuidString, expectedRevision: 0, kind: "resign", from: nil, to: nil, promotion: nil))
        try store.removeSeat(seat)
        try store.provision(OnlineSeat(endpoint: seat.endpoint, gameID: "new", credential: "new-credential"))
        #expect(try store.load() == nil)
    }

    @Test func provisioningAndSecondActionCannotReplaceAnExistingPendingRequest() throws {
        let store = KeychainOnlineSeatStore(account: UUID().uuidString)
        defer { try? store.removeForTesting() }
        let seat = OnlineSeat(endpoint: URL(string: "https://example.test")!, gameID: "game-example", credential: "test-credential")
        try store.provision(seat)
        let action = OnlineAction(actionId: UUID().uuidString, expectedRevision: 0, kind: "move", from: "e2", to: "e4", promotion: nil)
        try store.save(action)
        #expect(throws: (any Error).self) { try store.provision(seat) }
        #expect(throws: (any Error).self) { try store.save(action) }
        #expect(try store.load()?.actionId == action.actionId)
        #expect(try store.seat() == seat)
    }

    @Test func pendingActionAndSeatSurviveReopening() throws {
        let account = UUID().uuidString
        let store = KeychainOnlineSeatStore(account: account)
        defer { try? store.removeForTesting() }
        let seat = OnlineSeat(endpoint: URL(string: "https://example.test")!, gameID: "game-example", credential: "test-credential")
        try store.provision(seat)
        let action = OnlineAction(actionId: UUID().uuidString, expectedRevision: 3, kind: "move", from: "e2", to: "e4", promotion: nil)
        try store.save(action)
        let reopened = KeychainOnlineSeatStore(account: account)
        #expect(try reopened.seat() == seat)
        #expect(try reopened.load()?.actionId == action.actionId)
        try reopened.clear()
        #expect(try reopened.load() == nil)
        #expect(try reopened.seat() == seat)
    }
}

private struct MatchmakingAddress: OnlineServerAddress {
    func current() -> URL? { URL(string: "https://example.test") }
    #if DEBUG
    var saved: String { "https://example.test" }
    func save(_ address: String) {}
    #endif
}

private final class MatchmakingFailureTransport: OnlineTransport {
    var requests: [URLRequest] = []
    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        requests.append(request)
        throw URLError(.timedOut)
    }
}
