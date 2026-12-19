import XCTest

/// Pure policy seam used by `OutsideGame.ColumnAudit`, with no app, screenshots or UI actions.
final class ColumnAuditLedgerTests: XCTestCase {
    func testTextLetThroughOffScreenIsOwedUntilAPassAuditsItWhollyOnScreen() throws {
        var ledger = ColumnAuditLedger<String>()
        ledger.recordPass(whollyOnScreen: ["headline"], letThrough: ["Resume online match"])
        XCTAssertThrowsError(try ledger.requireComplete(), "audited only off screen so far")
        ledger.recordPass(whollyOnScreen: ["Resume online match"], letThrough: ["headline"])
        XCTAssertNoThrow(try ledger.requireComplete(), "each was audited whole in one of the two passes")
    }

    func testTextAcrossTheBottomEdgeThenUnderTheBarIsNeverAuditedWhole() {
        var ledger = ColumnAuditLedger<String>()
        ledger.recordPass(whollyOnScreen: ["headline"], letThrough: ["paragraph"])
        ledger.recordPass(whollyOnScreen: ["button"], letThrough: ["paragraph"])
        XCTAssertThrowsError(try ledger.requireComplete())
        XCTAssertEqual(ledger.unpaid, ["paragraph"])
    }

    func testTextAuditedWholeBeforeItIsLetThroughIsAlreadyPaid() throws {
        var ledger = ColumnAuditLedger<String>()
        ledger.recordPass(whollyOnScreen: ["headline"], letThrough: [])
        ledger.recordPass(whollyOnScreen: [], letThrough: ["headline"])
        XCTAssertNoThrow(try ledger.requireComplete())
    }
}
