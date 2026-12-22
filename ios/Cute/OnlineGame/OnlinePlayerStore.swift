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

/// Everything this phone has saved for online play, read and written as one record. Nothing is shared across Players.
struct OnlinePlayerRecord: Codable {
    fileprivate struct Action: Codable {
        let playerKey: String
        let matchID: String
        let action: OnlineAction
    }
    fileprivate struct Cancellation: Codable {
        let playerKey: String
        let matchID: String
        let cancelID: String
    }

    fileprivate var signIn: OnlineSignIn?
    var pendingJoin: OnlinePendingJoin?
    fileprivate var pendingAction: Action?
    fileprivate var pendingCancellation: Cancellation?
}

/// Where the record is kept. It decides nothing about what may be saved: `OnlinePlayerStore` does.
protocol OnlinePlayerRecordStorage {
    func read() throws -> OnlinePlayerRecord?
    func write(_ record: OnlinePlayerRecord) throws
}

/// What a match may save for its own unresolved request. A scoped view of `OnlinePlayerStore` provides this.
protocol OnlinePendingStore {
    func load() throws -> OnlineAction?
    func save(_ action: OnlineAction) throws
    func clear(_ action: OnlineAction) throws
    func cancellation() throws -> String?
    func saveCancellation(_ id: String) throws
    func clearCancellation() throws
}

private struct PlayerScopedPendingStore: OnlinePendingStore {
    let store: OnlinePlayerStore
    let playerKey: String
    let matchID: String

    func load() throws -> OnlineAction? { try store.pendingAction(for: playerKey, matchID: matchID) }
    func save(_ action: OnlineAction) throws { try store.savePendingAction(action, for: playerKey, matchID: matchID) }
    func clear(_ action: OnlineAction) throws { try store.clearPendingAction(for: playerKey, matchID: matchID, actionID: action.actionId) }
    func cancellation() throws -> String? { try store.pendingCancellation(for: playerKey, matchID: matchID) }
    func saveCancellation(_ id: String) throws { try store.savePendingCancellation(id, for: playerKey, matchID: matchID) }
    func clearCancellation() throws { try store.clearPendingCancellation(for: playerKey, matchID: matchID) }
}

/// The rules for what this phone has saved for online play: its Player sign-in and that Player's pending requests.
struct OnlinePlayerStore {
    /// `anotherIsSaved`: a different request is still unresolved, and saving over it would lose it.
    enum Refusal: Error { case notSignedIn, notSaved, anotherIsSaved }
    private let storage: any OnlinePlayerRecordStorage

    init(storage: any OnlinePlayerRecordStorage) { self.storage = storage }

    /// A match's view of this store, limited to its own Player and match.
    func pendingStore(playerKey: String, matchID: String) -> any OnlinePendingStore {
        PlayerScopedPendingStore(store: self, playerKey: playerKey, matchID: matchID)
    }

    func signIn() throws -> OnlineSignIn? { try storage.read()?.signIn }

    /// Saves the sign-in, replacing the old token, and clears any pending request that belonged to another Player.
    func saveSignIn(_ signIn: OnlineSignIn) throws {
        var record = try storage.read() ?? OnlinePlayerRecord()
        if record.signIn?.playerKey != signIn.playerKey {
            record.pendingJoin = nil
            record.pendingAction = nil
            record.pendingCancellation = nil
        }
        record.signIn = signIn
        try storage.write(record)
    }

    /// Confirms the Player's name and clears any first-time name suggestion.
    func updateName(_ name: String, for playerKey: String) throws {
        try updateSignedIn(as: playerKey) { record in
            record.signIn?.name = name
            record.signIn?.suggestedName = nil
        }
    }

    /// Clears the saved sign-in. Pending requests stay scoped to their Player.
    func clearSignIn() throws {
        if var record = try storage.read() {
            record.signIn = nil
            try storage.write(record)
        }
    }

    func pendingJoin(for playerKey: String) throws -> OnlinePendingJoin? {
        guard let join = try storage.read()?.pendingJoin, join.playerKey == playerKey else { return nil }
        return join
    }

    func savePendingJoin(_ join: OnlinePendingJoin) throws {
        try updateSignedIn(as: join.playerKey) { record in
            if let existing = record.pendingJoin, existing.playerKey == join.playerKey, existing.joinID != join.joinID {
                throw Refusal.anotherIsSaved
            }
            record.pendingJoin = join
        }
    }

    func clearPendingJoin(for playerKey: String, joinID: String) throws {
        try updateExisting { record in
            guard let pending = record.pendingJoin,
                  pending.playerKey == playerKey, pending.joinID == joinID else {
                throw Refusal.notSaved
            }
            record.pendingJoin = nil
        }
    }

    func pendingAction(for playerKey: String, matchID: String) throws -> OnlineAction? {
        guard let pending = try storage.read()?.pendingAction, pending.playerKey == playerKey, pending.matchID == matchID else {
            return nil
        }
        return pending.action
    }

    func savePendingAction(_ action: OnlineAction, for playerKey: String, matchID: String) throws {
        try updateSignedIn(as: playerKey) { record in
            if let pending = record.pendingCancellation, pending.playerKey == playerKey {
                guard pending.matchID != matchID else { throw Refusal.anotherIsSaved }
                record.pendingCancellation = nil
            }
            if let existing = record.pendingAction, existing.playerKey == playerKey,
               existing.matchID == matchID, existing.action.actionId != action.actionId {
                throw Refusal.anotherIsSaved
            }
            record.pendingAction = OnlinePlayerRecord.Action(playerKey: playerKey, matchID: matchID, action: action)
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
        guard let pending = try storage.read()?.pendingCancellation,
              pending.playerKey == playerKey, pending.matchID == matchID else { return nil }
        return pending.cancelID
    }

    func savePendingCancellation(_ id: String, for playerKey: String, matchID: String) throws {
        try updateSignedIn(as: playerKey) { record in
            if let pending = record.pendingAction, pending.playerKey == playerKey {
                guard pending.matchID != matchID else { throw Refusal.anotherIsSaved }
                record.pendingAction = nil
            }
            if let existing = record.pendingCancellation, existing.playerKey == playerKey,
               existing.matchID == matchID, existing.cancelID != id {
                throw Refusal.anotherIsSaved
            }
            record.pendingCancellation = OnlinePlayerRecord.Cancellation(playerKey: playerKey, matchID: matchID, cancelID: id)
        }
    }

    func clearPendingCancellation(for playerKey: String, matchID: String) throws {
        try updateExisting { record in
            guard let pending = record.pendingCancellation,
                  pending.playerKey == playerKey, pending.matchID == matchID else {
                throw Refusal.notSaved
            }
            record.pendingCancellation = nil
        }
    }

    /// Clears any pending action or cancellation for this Player, whichever match it belonged to.
    func clearPendingGameRequests(for playerKey: String) throws {
        guard var record = try storage.read() else { return }
        if record.pendingAction?.playerKey == playerKey { record.pendingAction = nil }
        if record.pendingCancellation?.playerKey == playerKey { record.pendingCancellation = nil }
        try storage.write(record)
    }

    private func updateExisting(_ body: (inout OnlinePlayerRecord) throws -> Void) throws {
        guard var record = try storage.read() else { throw Refusal.notSaved }
        try body(&record)
        try storage.write(record)
    }

    private func updateSignedIn(as playerKey: String, _ body: (inout OnlinePlayerRecord) throws -> Void) throws {
        guard var record = try storage.read(), record.signIn?.playerKey == playerKey else {
            throw Refusal.notSignedIn
        }
        try body(&record)
        try storage.write(record)
    }
}

/// One device-only Keychain item holds the record, separate from the local match.
struct KeychainOnlinePlayerStorage: OnlinePlayerRecordStorage {
    struct StoreError: Error { let status: OSStatus }
    private let account: String

    init(account: String = "online-playtest") { self.account = account }

    private var query: [String: Any] {
        [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: "md.alasdair.cute.online-player",
         kSecAttrAccount as String: account]
    }

    func read() throws -> OnlinePlayerRecord? {
        var request = query
        request[kSecReturnData as String] = true
        request[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        let status = SecItemCopyMatching(request as CFDictionary, &result)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess else { throw StoreError(status: status) }
        guard let data = result as? Data else { throw StoreError(status: errSecDecode) }
        return try JSONDecoder().decode(OnlinePlayerRecord.self, from: data)
    }

    func write(_ record: OnlinePlayerRecord) throws {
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
