/// Coverage, not an exemption, for a column audited in scrolled passes: text an audit let through because it wasn't
/// wholly between the bar and the screen's edge is owed an audit with it wholly there, which only a passed audit, in an
/// earlier or a later pass, can pay. No app identifiers belong in this policy.
struct ColumnAuditLedger<Identity: Hashable> {
    enum Failure: Error { case unaudited }

    private var owed: Set<Identity> = []
    private var auditedWhole: Set<Identity> = []

    /// Records one passed audit: the text wholly on screen while it ran, and the text it let through.
    mutating func recordPass(whollyOnScreen: Set<Identity>, letThrough: Set<Identity>) {
        auditedWhole.formUnion(whollyOnScreen)
        owed.formUnion(letThrough)
    }

    /// Text let through that no passed audit has seen wholly on screen.
    var unpaid: Set<Identity> { owed.subtracting(auditedWhole) }

    func requireComplete() throws {
        guard unpaid.isEmpty else { throw Failure.unaudited }
    }
}
