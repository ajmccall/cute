import Foundation

/// Where a new join finds the online game service.
protocol OnlineServerAddress {
    /// The address a new join is sent to, or nil when there is none.
    func current() -> URL?
    #if DEBUG
    /// The address an operator saved, as they typed it, or "" when none is saved.
    var saved: String { get }
    /// Saves the operator's address.
    func save(_ address: String)
    #endif
}

#if DEBUG
/// Debug builds only: the address an operator saves through the connection checkpoint.
struct SavedOnlineServerAddress: OnlineServerAddress {
    let defaults: UserDefaults
    private let key = "onlinePlaytestEndpoint"

    var saved: String { defaults.string(forKey: key) ?? "" }
    func current() -> URL? { defaults.string(forKey: key).flatMap(URL.init(string:)) }
    func save(_ address: String) { defaults.set(address, forKey: key) }
}
#else
/// A release build has no server address, so it cannot start a join.
struct NoOnlineServerAddress: OnlineServerAddress {
    func current() -> URL? { nil }
}
#endif
