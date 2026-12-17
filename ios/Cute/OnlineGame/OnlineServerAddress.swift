import Foundation

/// Where online play finds the service. The operator sets the HTTPS address in the machine-local
/// `ios/Config/Local.xcconfig`; it reaches the app through Info.plist.
protocol OnlineServerAddress {
    /// The configured address, or nil when there is none or it is not an acceptable HTTPS address.
    func current() -> URL?
}

struct ConfiguredOnlineServerAddress: OnlineServerAddress {
    var bundle: Bundle = .main

    func current() -> URL? {
        guard let raw = bundle.object(forInfoDictionaryKey: "OnlineServerAddress") as? String else { return nil }
        let value = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let url = URL(string: value), OnlineService.accepts(url) else { return nil }
        return url
    }
}
