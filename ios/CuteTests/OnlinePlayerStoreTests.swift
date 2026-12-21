import Foundation
import Testing
@testable import Cute

/// The real device-only Keychain record for online play, each test in its own account.
@MainActor @Suite struct OnlinePlayerStoreTests {
    private let endpoint = URL(string: "https://example.test")!

    private func uniqueAccount() -> String { "player-store-\(UUID().uuidString)" }

    @Test func signInSurvivesReopeningAndSignOutClearsOnlyTheSignIn() throws {
        let account = uniqueAccount()
        let store = KeychainOnlinePlayerStore(account: account)
        defer { try? store.removeForTesting() }
        let signIn = OnlineSignIn(endpoint: endpoint, playerToken: "player-token", playerKey: "google-sub", name: "Ada")
        try store.saveSignIn(signIn)
        let reopened = KeychainOnlinePlayerStore(account: account)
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
        let store = KeychainOnlinePlayerStore(account: account)
        defer { try? store.removeForTesting() }
        let unnamed = OnlineSignIn(endpoint: endpoint, playerToken: "player-token", playerKey: "google-sub",
                                   name: nil, suggestedName: "Ada")
        try store.saveSignIn(unnamed)
        #expect(try KeychainOnlinePlayerStore(account: account).signIn() == unnamed)
        #expect(try store.signIn()?.suggestedName == "Ada")
        try store.updateName("Ada", for: "google-sub")
        let confirmed = try #require(try store.signIn())
        #expect(confirmed.name == "Ada")
        #expect(confirmed.suggestedName == nil, "A confirmed name clears the first-time suggestion")
    }

    @Test func aDifferentPlayersSignInClearsTheOldPlayersPendingRequests() throws {
        let store = KeychainOnlinePlayerStore(account: uniqueAccount())
        defer { try? store.removeForTesting() }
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
        let store = KeychainOnlinePlayerStore(account: uniqueAccount())
        defer { try? store.removeForTesting() }
        try store.saveSignIn(OnlineSignIn(endpoint: endpoint, playerToken: "old-token", playerKey: "ada-sub", name: "Ada"))
        let join = OnlinePendingJoin(playerKey: "ada-sub", endpoint: endpoint, joinID: UUID().uuidString, target: .one)
        try store.savePendingJoin(join)
        try store.saveSignIn(OnlineSignIn(endpoint: endpoint, playerToken: "new-token", playerKey: "ada-sub", name: "Ada"))
        #expect(try store.signIn()?.playerToken == "new-token")
        #expect(try store.pendingJoin(for: "ada-sub") == join)
    }

    @Test func pendingJoinIsSavedOnceAndClearedOnlyByItsOwnID() throws {
        let store = KeychainOnlinePlayerStore(account: uniqueAccount())
        defer { try? store.removeForTesting() }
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
        let store = KeychainOnlinePlayerStore(account: uniqueAccount())
        defer { try? store.removeForTesting() }
        #expect(throws: (any Error).self) {
            try store.savePendingJoin(OnlinePendingJoin(playerKey: "ada-sub", endpoint: endpoint, joinID: "join-1", target: .three))
        }
        #expect(try store.pendingJoin(for: "ada-sub") == nil)
    }

    @Test func pendingActionAndCancellationAreScopedToPlayerAndMatch() throws {
        let store = KeychainOnlinePlayerStore(account: uniqueAccount())
        defer { try? store.removeForTesting() }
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
        let store = KeychainOnlinePlayerStore(account: uniqueAccount())
        defer { try? store.removeForTesting() }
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

    @Test func clearingGameRequestsLeavesAnotherPlayersRequestAlone() throws {
        let store = KeychainOnlinePlayerStore(account: uniqueAccount())
        defer { try? store.removeForTesting() }
        try store.saveSignIn(OnlineSignIn(endpoint: endpoint, playerToken: "token", playerKey: "ada-sub", name: "Ada"))
        try store.savePendingJoin(OnlinePendingJoin(playerKey: "ada-sub", endpoint: endpoint, joinID: "join-1", target: .three))
        try store.savePendingAction(OnlineAction(actionId: UUID().uuidString, gameId: "game-1", expectedRevision: 1, kind: "resign", from: nil, to: nil, promotion: nil), for: "ada-sub", matchID: "match-1")
        try store.clearPendingGameRequests(for: "grace-sub")
        #expect(try store.pendingAction(for: "ada-sub", matchID: "match-1") != nil)
        #expect(try store.pendingJoin(for: "ada-sub")?.joinID == "join-1")
    }

    @Test func scopedPendingStoreKeepsAMatchsRequestsUnderItsOwnPlayer() throws {
        let store = KeychainOnlinePlayerStore(account: uniqueAccount())
        defer { try? store.removeForTesting() }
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
