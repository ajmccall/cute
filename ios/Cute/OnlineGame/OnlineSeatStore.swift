import Foundation
import Security

struct OnlineSeat: Codable, Equatable {
    let endpoint: URL
    let gameID: String
    let credential: String
}

struct OnlinePendingJoin: Codable {
    let endpoint: URL
    let invite: String
    let credential: String
}

struct OnlineMatchmakingJoin: Codable, Equatable {
    let endpoint: URL
    let installation: String
    let joinID: String
    let credential: String
}

/// What this phone has saved for online play: its Seat with that Seat's unresolved action, or its
/// Pending join, never both.
protocol OnlineSeatStore: OnlinePendingStore {
    func saveInstallationSecret(_ secret: String) throws
    func discardMatchmakingJoin() throws
    func installationSecret() throws -> String?
    func matchmakingJoin() throws -> OnlineMatchmakingJoin?
    func saveMatchmakingJoin(_ join: OnlineMatchmakingJoin) throws
    func acceptMatchmakingJoin(_ seat: OnlineSeat) throws
    func seat() throws -> OnlineSeat?
    func pendingJoin() throws -> OnlinePendingJoin?
    /// Saves a Pending join. Fails when anything is already saved.
    func saveJoin(_ join: OnlinePendingJoin) throws
    /// Saves the Seat the Pending join became and removes that Pending join, in one write.
    func acceptJoin(_ seat: OnlineSeat) throws
    /// Removes the Pending join.
    func discardJoin() throws
    /// Saves a Seat issued outside the app. Fails when anything is already saved.
    func provision(_ seat: OnlineSeat) throws
    /// Removes this Seat, and its unresolved action with it.
    func removeSeat(_ seat: OnlineSeat) throws
}

// Older test and provisioning stores cannot silently accept matchmaking records.
extension OnlineSeatStore {
    func saveInstallationSecret(_ secret: String) throws { throw KeychainOnlineSeatStore.StoreError(status: errSecUnimplemented) }
    func discardMatchmakingJoin() throws { throw KeychainOnlineSeatStore.StoreError(status: errSecUnimplemented) }
    func installationSecret() throws -> String? { throw KeychainOnlineSeatStore.StoreError(status: errSecUnimplemented) }
    func matchmakingJoin() throws -> OnlineMatchmakingJoin? { nil }
    func saveMatchmakingJoin(_ join: OnlineMatchmakingJoin) throws { throw KeychainOnlineSeatStore.StoreError(status: errSecUnimplemented) }
    func acceptMatchmakingJoin(_ seat: OnlineSeat) throws { throw KeychainOnlineSeatStore.StoreError(status: errSecUnimplemented) }
}

/// One private record keeps the seat and its unresolved action together, separate from the local match.
struct KeychainOnlineSeatStore: OnlineSeatStore {
    private struct Record: Codable {
        var seat: OnlineSeat?
        var pending: OnlineAction?
        var join: OnlinePendingJoin?
        var installation: String? = nil
        var matchmakingJoin: OnlineMatchmakingJoin? = nil
        var cancellation: String? = nil
    }
    struct StoreError: Error { let status: OSStatus }
    private let account: String

    init(account: String = "online-playtest") { self.account = account }

    private var query: [String: Any] {
        [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: "md.alasdair.cute.online-seat",
         kSecAttrAccount as String: account]
    }

    func saveInstallationSecret(_ secret: String) throws {
        guard var record = try read(), record.seat != nil,
              record.installation == nil || record.installation == secret else { throw StoreError(status: errSecDuplicateItem) }
        record.installation = secret
        try update(record)
    }

    func discardMatchmakingJoin() throws {
        guard var record = try read(), record.matchmakingJoin != nil, record.seat == nil else { throw StoreError(status: errSecItemNotFound) }
        record.matchmakingJoin = nil
        try update(record)
    }

    func installationSecret() throws -> String? { try read()?.installation }
    func matchmakingJoin() throws -> OnlineMatchmakingJoin? { try read()?.matchmakingJoin }

    func saveMatchmakingJoin(_ join: OnlineMatchmakingJoin) throws {
        if var record = try read() {
            guard record.seat == nil, record.join == nil, record.matchmakingJoin == nil,
                  record.installation == nil || record.installation == join.installation else {
                throw StoreError(status: errSecDuplicateItem)
            }
            record.installation = join.installation
            record.matchmakingJoin = join
            try update(record)
        } else {
            var attributes = query
            attributes[kSecValueData as String] = try JSONEncoder().encode(Record(seat: nil, pending: nil, join: nil, installation: join.installation, matchmakingJoin: join))
            attributes[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
            let status = SecItemAdd(attributes as CFDictionary, nil)
            guard status == errSecSuccess else { throw StoreError(status: status) }
        }
    }

    func acceptMatchmakingJoin(_ seat: OnlineSeat) throws {
        guard var record = try read(), let join = record.matchmakingJoin, record.seat == nil,
              seat.endpoint == join.endpoint, seat.credential == join.credential else {
            throw StoreError(status: errSecItemNotFound)
        }
        record.seat = seat
        record.matchmakingJoin = nil
        try update(record)
    }

    func seat() throws -> OnlineSeat? { try read()?.seat }
    func pendingJoin() throws -> OnlinePendingJoin? { try read()?.join }
    func load() throws -> OnlineAction? { try read()?.pending }

    func saveJoin(_ join: OnlinePendingJoin) throws {
        var attributes = query
        attributes[kSecValueData as String] = try JSONEncoder().encode(Record(seat: nil, pending: nil, join: join))
        attributes[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        let status = SecItemAdd(attributes as CFDictionary, nil)
        guard status == errSecSuccess else { throw StoreError(status: status) }
    }

    func acceptJoin(_ seat: OnlineSeat) throws {
        guard let record = try read(), record.join != nil, record.seat == nil else { throw StoreError(status: errSecItemNotFound) }
        try update(Record(seat: seat, pending: nil, join: nil))
    }

    func discardJoin() throws {
        guard let record = try read(), record.join != nil, record.seat == nil else { throw StoreError(status: errSecItemNotFound) }
        let status = SecItemDelete(query as CFDictionary)
        guard status == errSecSuccess else { throw StoreError(status: status) }
    }

    /// Provisioning cannot replace a saved seat, including one with an unresolved action.
    func provision(_ seat: OnlineSeat) throws {
        var attributes = query
        attributes[kSecValueData as String] = try JSONEncoder().encode(Record(seat: seat, pending: nil, join: nil))
        attributes[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        let status = SecItemAdd(attributes as CFDictionary, nil)
        guard status == errSecSuccess else { throw StoreError(status: status) }
    }

    /// Called only after the service confirms this specific seat's game was removed.
    func removeSeat(_ seat: OnlineSeat) throws {
        guard let record = try read(), record.seat == seat, record.join == nil else { throw StoreError(status: errSecItemNotFound) }
        if record.installation != nil {
            var retained = record
            retained.seat = nil
            retained.pending = nil
            retained.cancellation = nil
            try update(retained)
        } else {
            let status = SecItemDelete(query as CFDictionary)
            guard status == errSecSuccess else { throw StoreError(status: status) }
        }
    }

    func cancellation() throws -> String? { try read()?.cancellation }

    func saveCancellation(_ id: String) throws {
        guard var record = try read(), record.seat != nil, record.pending == nil,
              record.cancellation == nil else { throw StoreError(status: errSecDuplicateItem) }
        record.cancellation = id
        try update(record)
    }

    func clearCancellation() throws {
        guard var record = try read(), record.seat != nil, record.cancellation != nil else {
            throw StoreError(status: errSecItemNotFound)
        }
        record.cancellation = nil
        try update(record)
    }

    func save(_ action: OnlineAction) throws {
        guard var record = try read() else { throw StoreError(status: errSecItemNotFound) }
        guard record.pending == nil, record.cancellation == nil else { throw StoreError(status: errSecDuplicateItem) }
        record.pending = action
        try update(record)
    }

    func clear() throws {
        guard var record = try read() else { throw StoreError(status: errSecItemNotFound) }
        record.pending = nil
        try update(record)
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

    private func update(_ record: Record) throws {
        let data = try JSONEncoder().encode(record)
        let status = SecItemUpdate(query as CFDictionary, [kSecValueData as String: data] as CFDictionary)
        guard status == errSecSuccess else { throw StoreError(status: status) }
    }

    #if DEBUG
    func removeForTesting() throws {
        let status = SecItemDelete(query as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw StoreError(status: status) }
    }
    #endif
}
