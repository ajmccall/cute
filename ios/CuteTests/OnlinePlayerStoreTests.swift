import Foundation
import Testing
@testable import Cute

/// The real device-only Keychain record for online play, each test in its own account.
@MainActor @Suite struct OnlinePlayerStoreTests {
    private let endpoint = URL(string: "https://example.test")!

    private func uniqueAccount() -> String { "player-store-\(UUID().uuidString)" }

    @Test func signInSurvivesReopeningAndSignOutClearsOnlyTheSignIn() throws {
        let account = uniqueAccount()
        let storage = KeychainOnlinePlayerStorage(account: account)
        let store = OnlinePlayerStore(storage: storage)
        defer { try? storage.removeForTesting() }
        let signIn = OnlineSignIn(endpoint: endpoint, playerToken: "player-token", playerKey: "google-sub", name: "Ada")
        try store.saveSignIn(signIn)
        let reopened = OnlinePlayerStore(storage: KeychainOnlinePlayerStorage(account: account))
        #expect(try reopened.signIn() == signIn)
        try reopened.updateName("Ada Lovelace", for: "google-sub")
        #expect(try reopened.signIn()?.name == "Ada Lovelace")
        let join = OnlinePendingJoin(playerKey: "google-sub", endpoint: endpoint, joinID: UUID().uuidString, target: .seven)
        try reopened.savePendingJoin(join)
        try reopened.clearSignIn()
        #expect(try reopened.signIn() == nil)
        #expect(try reopened.pendingJoin(for: "google-sub") == join, "Signing out does not discard the Player's pending join")
    }

    @Test func aFirstTimeNameSuggestionSurvivesReopeningAndClearsOnceTheNameIsSaved() throws {
        let account = uniqueAccount()
        let storage = KeychainOnlinePlayerStorage(account: account)
        let store = OnlinePlayerStore(storage: storage)
        defer { try? storage.removeForTesting() }
        let unnamed = OnlineSignIn(endpoint: endpoint, playerToken: "player-token", playerKey: "google-sub",
                                   name: nil, suggestedName: "Ada")
        try store.saveSignIn(unnamed)
        #expect(try OnlinePlayerStore(storage: KeychainOnlinePlayerStorage(account: account)).signIn() == unnamed)
        #expect(try store.signIn()?.suggestedName == "Ada")
        try store.updateName("Ada", for: "google-sub")
        let confirmed = try #require(try store.signIn())
        #expect(confirmed.name == "Ada")
        #expect(confirmed.suggestedName == nil, "A confirmed name clears the first-time suggestion")
    }

    @Test func aDifferentPlayersSignInClearsTheOldPlayersPendingRequests() throws {
        let storage = KeychainOnlinePlayerStorage(account: uniqueAccount())
        let store = OnlinePlayerStore(storage: storage)
        defer { try? storage.removeForTesting() }
        let ada = OnlineSignIn(endpoint: endpoint, playerToken: "ada-token", playerKey: "ada-sub", name: "Ada")
        try store.saveSignIn(ada)
        try store.savePendingJoin(OnlinePendingJoin(playerKey: "ada-sub", endpoint: endpoint, joinID: UUID().uuidString, target: .one))
        try store.savePendingAction(OnlineAction(actionId: UUID().uuidString, gameId: "game-1", expectedRevision: 1, kind: "resign", from: nil, to: nil, promotion: nil), for: "ada-sub", matchID: "match-1")

        let grace = OnlineSignIn(endpoint: endpoint, playerToken: "grace-token", playerKey: "grace-sub", name: "Grace")
        try store.saveSignIn(grace)
        #expect(try store.signIn() == grace)
        #expect(try store.pendingJoin(for: "ada-sub") == nil)
        #expect(try store.pendingAction(for: "ada-sub", matchID: "match-1") == nil)

        try store.saveSignIn(ada)
        try store.savePendingCancellation("cancel-1", for: "ada-sub", matchID: "match-2")
        try store.saveSignIn(grace)
        #expect(try store.signIn() == grace)
        #expect(try store.pendingCancellation(for: "ada-sub", matchID: "match-2") == nil)
    }

    @Test func theSamePlayersNewestSignInKeepsTheirPendingJoin() throws {
        let storage = KeychainOnlinePlayerStorage(account: uniqueAccount())
        let store = OnlinePlayerStore(storage: storage)
        defer { try? storage.removeForTesting() }
        try store.saveSignIn(OnlineSignIn(endpoint: endpoint, playerToken: "old-token", playerKey: "ada-sub", name: "Ada"))
        let join = OnlinePendingJoin(playerKey: "ada-sub", endpoint: endpoint, joinID: UUID().uuidString, target: .one)
        try store.savePendingJoin(join)
        try store.saveSignIn(OnlineSignIn(endpoint: endpoint, playerToken: "new-token", playerKey: "ada-sub", name: "Ada"))
        #expect(try store.signIn()?.playerToken == "new-token")
        #expect(try store.pendingJoin(for: "ada-sub") == join)
    }

    @Test func pendingJoinIsSavedOnceAndClearedOnlyByItsOwnID() throws {
        let storage = KeychainOnlinePlayerStorage(account: uniqueAccount())
        let store = OnlinePlayerStore(storage: storage)
        defer { try? storage.removeForTesting() }
        try store.saveSignIn(OnlineSignIn(endpoint: endpoint, playerToken: "token", playerKey: "ada-sub", name: "Ada"))
        let join = OnlinePendingJoin(playerKey: "ada-sub", endpoint: endpoint, joinID: "join-1", target: .three)
        try store.savePendingJoin(join)
        #expect(try store.pendingJoin(for: "ada-sub") == join)
        #expect(try store.pendingJoin(for: "grace-sub") == nil)
        #expect(throws: (any Error).self) { try store.clearPendingJoin(for: "ada-sub", joinID: "join-2") }
        try store.savePendingJoin(join)
        try store.clearPendingJoin(for: "ada-sub", joinID: "join-1")
        #expect(try store.pendingJoin(for: "ada-sub") == nil)
    }

    @Test func pendingJoinCannotBeSavedWithoutThatPlayersSignIn() throws {
        let storage = KeychainOnlinePlayerStorage(account: uniqueAccount())
        let store = OnlinePlayerStore(storage: storage)
        defer { try? storage.removeForTesting() }
        #expect(throws: (any Error).self) {
            try store.savePendingJoin(OnlinePendingJoin(playerKey: "ada-sub", endpoint: endpoint, joinID: "join-1", target: .three))
        }
        #expect(try store.pendingJoin(for: "ada-sub") == nil)
    }

    @Test func pendingActionAndCancellationAreScopedToPlayerAndMatch() throws {
        let storage = KeychainOnlinePlayerStorage(account: uniqueAccount())
        let store = OnlinePlayerStore(storage: storage)
        defer { try? storage.removeForTesting() }
        try store.saveSignIn(OnlineSignIn(endpoint: endpoint, playerToken: "token", playerKey: "ada-sub", name: "Ada"))
        let action = OnlineAction(actionId: UUID().uuidString, gameId: "game-1", expectedRevision: 3, kind: "move", from: "e2", to: "e4", promotion: nil)
        try store.savePendingAction(action, for: "ada-sub", matchID: "match-1")
        #expect(try store.pendingAction(for: "ada-sub", matchID: "match-1")?.actionId == action.actionId)
        #expect(try store.pendingAction(for: "ada-sub", matchID: "match-2") == nil)
        #expect(try store.pendingAction(for: "grace-sub", matchID: "match-1") == nil)
        let second = OnlineAction(actionId: UUID().uuidString, gameId: "game-1", expectedRevision: 3, kind: "resign", from: nil, to: nil, promotion: nil)
        #expect(throws: (any Error).self) { try store.savePendingAction(second, for: "ada-sub", matchID: "match-1") }
        try store.clearPendingAction(for: "ada-sub", matchID: "match-2", actionID: action.actionId)
        try store.clearPendingAction(for: "ada-sub", matchID: "match-1", actionID: second.actionId)
        #expect(try store.pendingAction(for: "ada-sub", matchID: "match-1") == action)
        try store.clearPendingAction(for: "ada-sub", matchID: "match-1", actionID: action.actionId)
        #expect(try store.pendingAction(for: "ada-sub", matchID: "match-1") == nil)

        try store.savePendingCancellation("cancel-1", for: "ada-sub", matchID: "match-2")
        #expect(try store.pendingCancellation(for: "ada-sub", matchID: "match-2") == "cancel-1")
        #expect(try store.pendingCancellation(for: "ada-sub", matchID: "match-1") == nil)
        #expect(throws: (any Error).self) { try store.savePendingCancellation("cancel-2", for: "ada-sub", matchID: "match-2") }
        try store.clearPendingCancellation(for: "ada-sub", matchID: "match-2")
        #expect(try store.pendingCancellation(for: "ada-sub", matchID: "match-2") == nil)
    }

    @Test func aNewMatchsRequestReplacesTheOldMatchsPendingRequest() throws {
        let storage = KeychainOnlinePlayerStorage(account: uniqueAccount())
        let store = OnlinePlayerStore(storage: storage)
        defer { try? storage.removeForTesting() }
        try store.saveSignIn(OnlineSignIn(endpoint: endpoint, playerToken: "token", playerKey: "ada-sub", name: "Ada"))
        let oldAction = OnlineAction(actionId: UUID().uuidString, gameId: "game-1", expectedRevision: 1, kind: "resign", from: nil, to: nil, promotion: nil)
        try store.savePendingAction(oldAction, for: "ada-sub", matchID: "match-1")
        try store.savePendingCancellation("cancel-2", for: "ada-sub", matchID: "match-2")
        #expect(try store.pendingAction(for: "ada-sub", matchID: "match-1") == nil)
        #expect(try store.pendingCancellation(for: "ada-sub", matchID: "match-2") == "cancel-2")

        let newAction = OnlineAction(actionId: UUID().uuidString, gameId: "game-1", expectedRevision: 0, kind: "move", from: "e2", to: "e4", promotion: nil)
        try store.savePendingAction(newAction, for: "ada-sub", matchID: "match-3")
        #expect(try store.pendingCancellation(for: "ada-sub", matchID: "match-2") == nil)
        #expect(try store.pendingAction(for: "ada-sub", matchID: "match-3")?.actionId == newAction.actionId)

        try store.clearPendingGameRequests(for: "ada-sub")
        #expect(try store.pendingAction(for: "ada-sub", matchID: "match-3") == nil)
    }

    @Test func anActionAndACancellationForOneMatchAreNeverBothSaved() throws {
        let storage = KeychainOnlinePlayerStorage(account: uniqueAccount())
        let store = OnlinePlayerStore(storage: storage)
        defer { try? storage.removeForTesting() }
        try store.saveSignIn(OnlineSignIn(endpoint: endpoint, playerToken: "token", playerKey: "ada-sub", name: "Ada"))
        let action = OnlineAction(actionId: UUID().uuidString, gameId: "game-1", expectedRevision: 1, kind: "resign", from: nil, to: nil, promotion: nil)
        try store.savePendingAction(action, for: "ada-sub", matchID: "match-1")
        #expect(throws: OnlinePlayerStore.Refusal.anotherIsSaved) { try store.savePendingCancellation("cancel-1", for: "ada-sub", matchID: "match-1") }
        #expect(try store.pendingAction(for: "ada-sub", matchID: "match-1") == action)
        #expect(try store.pendingCancellation(for: "ada-sub", matchID: "match-1") == nil)

        try store.clearPendingGameRequests(for: "ada-sub")
        try store.savePendingCancellation("cancel-1", for: "ada-sub", matchID: "match-1")
        #expect(throws: OnlinePlayerStore.Refusal.anotherIsSaved) { try store.savePendingAction(action, for: "ada-sub", matchID: "match-1") }
        #expect(try store.pendingCancellation(for: "ada-sub", matchID: "match-1") == "cancel-1")
        #expect(try store.pendingAction(for: "ada-sub", matchID: "match-1") == nil)
    }

    /// The JSON is what the app saved before the rules and the Keychain were separated (#250).
    @Test func aRecordSavedByAnEarlierBuildStillLoads() throws {
        let withAction = #"""
        {"signIn": {"playerKey": "ada-sub", "endpoint": "https://example.test:8443", "name": "Ada", "playerToken": "player-token"},
         "pendingJoin": {"playerKey": "ada-sub", "endpoint": "https://example.test:8443", "target": 7, "joinID": "join-1"},
         "pendingAction": {"playerKey": "ada-sub", "action": {"to": "e8", "gameId": "game-1", "from": "e7", "promotion": "queen", "kind": "move", "actionId": "action-1", "expectedRevision": 3}, "matchID": "match-1"}}
        """#
        let withCancellation = #"""
        {"signIn": {"suggestedName": "Ada", "playerKey": "ada-sub", "endpoint": "https://example.test:8443", "playerToken": "player-token"},
         "pendingJoin": {"joinID": "join-1", "playerKey": "ada-sub", "endpoint": "https://example.test:8443", "target": 7},
         "pendingCancellation": {"matchID": "match-1", "cancelID": "cancel-1", "playerKey": "ada-sub"}}
        """#
        let storage = KeychainOnlinePlayerStorage(account: uniqueAccount())
        let store = OnlinePlayerStore(storage: storage)
        defer { try? storage.removeForTesting() }
        let address = try #require(URL(string: "https://example.test:8443"))
        let join = OnlinePendingJoin(playerKey: "ada-sub", endpoint: address, joinID: "join-1", target: .seven)

        try storage.write(JSONDecoder().decode(OnlinePlayerRecord.self, from: Data(withAction.utf8)))
        #expect(try store.signIn() == OnlineSignIn(endpoint: address, playerToken: "player-token", playerKey: "ada-sub", name: "Ada"))
        #expect(try store.pendingJoin(for: "ada-sub") == join)
        #expect(try store.pendingAction(for: "ada-sub", matchID: "match-1") == OnlineAction(
            actionId: "action-1", gameId: "game-1", expectedRevision: 3, kind: "move", from: "e7", to: "e8", promotion: "queen"))

        try storage.write(JSONDecoder().decode(OnlinePlayerRecord.self, from: Data(withCancellation.utf8)))
        #expect(try store.signIn() == OnlineSignIn(endpoint: address, playerToken: "player-token", playerKey: "ada-sub", name: nil, suggestedName: "Ada"))
        #expect(try store.pendingJoin(for: "ada-sub") == join)
        #expect(try store.pendingCancellation(for: "ada-sub", matchID: "match-1") == "cancel-1")
    }

    @Test func clearingGameRequestsLeavesAnotherPlayersRequestAlone() throws {
        let storage = KeychainOnlinePlayerStorage(account: uniqueAccount())
        let store = OnlinePlayerStore(storage: storage)
        defer { try? storage.removeForTesting() }
        try store.saveSignIn(OnlineSignIn(endpoint: endpoint, playerToken: "token", playerKey: "ada-sub", name: "Ada"))
        try store.savePendingJoin(OnlinePendingJoin(playerKey: "ada-sub", endpoint: endpoint, joinID: "join-1", target: .three))
        try store.savePendingAction(OnlineAction(actionId: UUID().uuidString, gameId: "game-1", expectedRevision: 1, kind: "resign", from: nil, to: nil, promotion: nil), for: "ada-sub", matchID: "match-1")
        try store.clearPendingGameRequests(for: "grace-sub")
        #expect(try store.pendingAction(for: "ada-sub", matchID: "match-1") != nil)
        #expect(try store.pendingJoin(for: "ada-sub")?.joinID == "join-1")
    }

    @Test func scopedPendingStoreKeepsAMatchsRequestsUnderItsOwnPlayer() throws {
        let storage = KeychainOnlinePlayerStorage(account: uniqueAccount())
        let store = OnlinePlayerStore(storage: storage)
        defer { try? storage.removeForTesting() }
        try store.saveSignIn(OnlineSignIn(endpoint: endpoint, playerToken: "token", playerKey: "ada-sub", name: "Ada"))
        let scoped = store.pendingStore(playerKey: "ada-sub", matchID: "match-1")
        let action = OnlineAction(actionId: UUID().uuidString, gameId: "game-1", expectedRevision: 0, kind: "resign", from: nil, to: nil, promotion: nil)
        try scoped.save(action)
        #expect(try scoped.load()?.actionId == action.actionId)
        #expect(try store.pendingStore(playerKey: "ada-sub", matchID: "match-2").load() == nil)
        try scoped.clear(action)
        #expect(try scoped.load() == nil)
    }
}
