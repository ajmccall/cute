import Foundation
import Security

/// The signed-in Player this phone remembers. The token is the only credential; `playerKey` is the provider
/// subject from the ID token, used only to keep one Player's pending requests away from another's.
struct OnlineSignIn: Codable, Equatable {
    let endpoint: URL
    let playerToken: String
    let playerKey: String
    var name: String?
    /// The first-time name suggestion from Player creation, kept only until the Player confirms a name.
    var suggestedName: String? = nil
}

/// A Player's saved join request and chosen target, written before it is sent and retried unchanged.
struct OnlinePendingJoin: Codable, Equatable {
    let playerKey: String
    let endpoint: URL
    let joinID: String
    let target: OnlineTarget
}

private struct OnlinePendingCancellation: Codable, Equatable {
    let playerKey: String
    let matchID: String
    let cancelID: String
}

private struct OnlinePendingAction: Codable, Equatable {
    let playerKey: String
    let matchID: String
    let action: OnlineAction
}

/// What a game may save for its own unresolved request. A scoped view of `OnlinePlayerStore` provides this.
protocol OnlinePendingStore {
    func load() throws -> OnlineAction?
    func save(_ action: OnlineAction) throws
    func clear(_ action: OnlineAction) throws
    func cancellation() throws -> String?
    func saveCancellation(_ id: String) throws
    func clearCancellation() throws
}

/// What this phone has saved securely for online play: its Player sign-in and that Player's pending requests.
/// Nothing is shared across Players.
protocol OnlinePlayerStore {
    func signIn() throws -> OnlineSignIn?
    /// Saves the sign-in, replacing the old token, and clears any pending request that belonged to another Player.
    func saveSignIn(_ signIn: OnlineSignIn) throws
    /// Confirms the Player's name and clears any first-time name suggestion.
    func updateName(_ name: String, for playerKey: String) throws
    /// Clears the saved sign-in. Pending requests stay scoped to their Player.
    func clearSignIn() throws
    func pendingJoin(for playerKey: String) throws -> OnlinePendingJoin?
    func savePendingJoin(_ join: OnlinePendingJoin) throws
    func clearPendingJoin(for playerKey: String, joinID: String) throws
    func pendingAction(for playerKey: String, matchID: String) throws -> OnlineAction?
    func savePendingAction(_ action: OnlineAction, for playerKey: String, matchID: String) throws
    func clearPendingAction(for playerKey: String, matchID: String, actionID: String) throws
    func pendingCancellation(for playerKey: String, matchID: String) throws -> String?
    func savePendingCancellation(_ id: String, for playerKey: String, matchID: String) throws
    func clearPendingCancellation(for playerKey: String, matchID: String) throws
    /// Clears any pending action or cancellation for this Player, whichever game it belonged to.
    func clearPendingGameRequests(for playerKey: String) throws
}

extension OnlinePlayerStore {
    /// A game's view of this store, limited to its own Player and game.
    func pendingStore(playerKey: String, matchID: String) -> any OnlinePendingStore {
        PlayerScopedPendingStore(store: self, playerKey: playerKey, matchID: matchID)
    }
}

private struct PlayerScopedPendingStore: OnlinePendingStore {
    let store: any OnlinePlayerStore
    let playerKey: String
    let matchID: String

    func load() throws -> OnlineAction? { try store.pendingAction(for: playerKey, matchID: matchID) }
    func save(_ action: OnlineAction) throws { try store.savePendingAction(action, for: playerKey, matchID: matchID) }
    func clear(_ action: OnlineAction) throws { try store.clearPendingAction(for: playerKey, matchID: matchID, actionID: action.actionId) }
    func cancellation() throws -> String? { try store.pendingCancellation(for: playerKey, matchID: matchID) }
    func saveCancellation(_ id: String) throws { try store.savePendingCancellation(id, for: playerKey, matchID: matchID) }
    func clearCancellation() throws { try store.clearPendingCancellation(for: playerKey, matchID: matchID) }
}

/// One device-only Keychain record holds the sign-in and its Player-scoped pending requests together,
/// separate from the local match.
struct KeychainOnlinePlayerStore: OnlinePlayerStore {
    private struct Record: Codable {
        var signIn: OnlineSignIn?
        var pendingJoin: OnlinePendingJoin?
        var pendingAction: OnlinePendingAction?
        var pendingCancellation: OnlinePendingCancellation?
    }
    struct StoreError: Error { let status: OSStatus }
    private let account: String

    init(account: String = "online-playtest") { self.account = account }

    private var query: [String: Any] {
        [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: "md.alasdair.cute.online-player",
         kSecAttrAccount as String: account]
    }

    func signIn() throws -> OnlineSignIn? { try read()?.signIn }

    func saveSignIn(_ signIn: OnlineSignIn) throws {
        var record = try read() ?? Record()
        if record.signIn?.playerKey != signIn.playerKey {
            record.pendingJoin = nil
            record.pendingAction = nil
            record.pendingCancellation = nil
        }
        record.signIn = signIn
        try write(record)
    }

    func updateName(_ name: String, for playerKey: String) throws {
        guard var record = try read(), record.signIn?.playerKey == playerKey else {
            throw StoreError(status: errSecItemNotFound)
        }
        record.signIn?.name = name
        record.signIn?.suggestedName = nil
        try write(record)
    }

    func clearSignIn() throws {
        if var record = try read() {
            record.signIn = nil
            try write(record)
        }
    }

    func pendingJoin(for playerKey: String) throws -> OnlinePendingJoin? {
        guard let join = try read()?.pendingJoin, join.playerKey == playerKey else { return nil }
        return join
    }

    func savePendingJoin(_ join: OnlinePendingJoin) throws {
        try updateSignedIn(as: join.playerKey) { record in
            if let existing = record.pendingJoin, existing.playerKey == join.playerKey, existing.joinID != join.joinID {
                throw StoreError(status: errSecDuplicateItem)
            }
            record.pendingJoin = join
        }
    }

    func clearPendingJoin(for playerKey: String, joinID: String) throws {
        try updateExisting { record in
            guard let pending = record.pendingJoin,
                  pending.playerKey == playerKey, pending.joinID == joinID else {
                throw StoreError(status: errSecItemNotFound)
            }
            record.pendingJoin = nil
        }
    }

    func pendingAction(for playerKey: String, matchID: String) throws -> OnlineAction? {
        guard let pending = try read()?.pendingAction, pending.playerKey == playerKey, pending.matchID == matchID else {
            return nil
        }
        return pending.action
    }

    func savePendingAction(_ action: OnlineAction, for playerKey: String, matchID: String) throws {
        try updateSignedIn(as: playerKey) { record in
            if let pending = record.pendingCancellation, pending.playerKey == playerKey {
                guard pending.matchID != matchID else { throw StoreError(status: errSecDuplicateItem) }
                record.pendingCancellation = nil
            }
            if let existing = record.pendingAction, existing.playerKey == playerKey,
               existing.matchID == matchID, existing.action.actionId != action.actionId {
                throw StoreError(status: errSecDuplicateItem)
            }
            record.pendingAction = OnlinePendingAction(playerKey: playerKey, matchID: matchID, action: action)
        }
    }

    func clearPendingAction(for playerKey: String, matchID: String, actionID: String) throws {
        try updateExisting { record in
            guard let pending = record.pendingAction, pending.playerKey == playerKey,
                  pending.matchID == matchID, pending.action.actionId == actionID else { return }
            record.pendingAction = nil
        }
    }

    func pendingCancellation(for playerKey: String, matchID: String) throws -> String? {
        guard let pending = try read()?.pendingCancellation,
              pending.playerKey == playerKey, pending.matchID == matchID else { return nil }
        return pending.cancelID
    }

    func savePendingCancellation(_ id: String, for playerKey: String, matchID: String) throws {
        try updateSignedIn(as: playerKey) { record in
            if let pending = record.pendingAction, pending.playerKey == playerKey {
                guard pending.matchID != matchID else { throw StoreError(status: errSecDuplicateItem) }
                record.pendingAction = nil
            }
            if let existing = record.pendingCancellation, existing.playerKey == playerKey,
               existing.matchID == matchID, existing.cancelID != id {
                throw StoreError(status: errSecDuplicateItem)
            }
            record.pendingCancellation = OnlinePendingCancellation(playerKey: playerKey, matchID: matchID, cancelID: id)
        }
    }

    func clearPendingCancellation(for playerKey: String, matchID: String) throws {
        try updateExisting { record in
            guard let pending = record.pendingCancellation,
                  pending.playerKey == playerKey, pending.matchID == matchID else {
                throw StoreError(status: errSecItemNotFound)
            }
            record.pendingCancellation = nil
        }
    }

    func clearPendingGameRequests(for playerKey: String) throws {
        guard var record = try read() else { return }
        if record.pendingAction?.playerKey == playerKey { record.pendingAction = nil }
        if record.pendingCancellation?.playerKey == playerKey { record.pendingCancellation = nil }
        try write(record)
    }

    private func updateExisting(_ body: (inout Record) throws -> Void) throws {
        guard var record = try read() else { throw StoreError(status: errSecItemNotFound) }
        try body(&record)
        try write(record)
    }

    private func updateSignedIn(as playerKey: String, _ body: (inout Record) throws -> Void) throws {
        guard var record = try read(), record.signIn?.playerKey == playerKey else {
            throw StoreError(status: errSecNotAvailable)
        }
        try body(&record)
        try write(record)
    }

    private func read() throws -> Record? {
        var request = query
        request[kSecReturnData as String] = true
        request[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        let status = SecItemCopyMatching(request as CFDictionary, &result)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess else { throw StoreError(status: status) }
        guard let data = result as? Data else { throw StoreError(status: errSecDecode) }
        return try JSONDecoder().decode(Record.self, from: data)
    }

    private func write(_ record: Record) throws {
        let data = try JSONEncoder().encode(record)
        let status = SecItemUpdate(query as CFDictionary, [kSecValueData as String: data] as CFDictionary)
        if status == errSecItemNotFound {
            var attributes = query
            attributes[kSecValueData as String] = data
            attributes[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
            let added = SecItemAdd(attributes as CFDictionary, nil)
            guard added == errSecSuccess else { throw StoreError(status: added) }
        } else if status != errSecSuccess {
            throw StoreError(status: status)
        }
    }

    #if DEBUG
    func removeForTesting() throws {
        let status = SecItemDelete(query as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw StoreError(status: status) }
    }
    #endif
}
