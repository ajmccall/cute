import Foundation

/// The four fixed whole-point targets Online play offers, in the schema's order (online-game#C59). Every fresh
/// choice starts at 15; the service confirms the chosen target in snapshots from waiting through completion.
enum OnlineTarget: Int, CaseIterable, Codable, Hashable, Sendable {
    case fifteen = 15
    case seven = 7
    case three = 3
    case one = 1

    /// The target selected whenever Play is freshly offered (online-game#C59).
    static let initial = OnlineTarget.fifteen
}
