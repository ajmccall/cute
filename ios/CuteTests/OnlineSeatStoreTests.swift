import Foundation
import Testing
@testable import Cute

@MainActor @Suite struct OnlineSeatStoreTests {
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
