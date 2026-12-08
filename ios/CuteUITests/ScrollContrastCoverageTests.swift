import XCTest

/// Pure policy seam used by BoardRobot, with no app, screenshots or UI actions.
final class ScrollContrastCoverageTests: XCTestCase {
    func testOnlyCroppedKnownElementsCanDeferAndMustBeRechecked() throws {
        var coverage = ScrollContrastCoverage<String>()
        XCTAssertFalse(coverage.deferContrast(on: "readable", visibility: .full))
        XCTAssertFalse(coverage.deferContrast(on: "unknown bounds", visibility: .unknown))
        XCTAssertFalse(coverage.deferContrast(on: nil, visibility: .cropped))
        XCTAssertTrue(coverage.deferContrast(on: "edge", visibility: .cropped))
        XCTAssertThrowsError(try coverage.requireComplete())
        XCTAssertEqual(try coverage.nextRecheck(), "edge")
        XCTAssertThrowsError(try coverage.recordRecheck(of: "edge", visibility: .cropped, passed: true))
        XCTAssertThrowsError(try coverage.recordRecheck(of: "edge", visibility: .full, passed: false))
        XCTAssertThrowsError(try coverage.requireComplete())
        try coverage.recordRecheck(of: "edge", visibility: .full, passed: true)
        try coverage.requireComplete()
        // Scrolling it away again doesn't erase its actual full-visibility coverage.
        XCTAssertTrue(coverage.deferContrast(on: "edge", visibility: .cropped))
        XCTAssertNil(try coverage.nextRecheck())
        // But a new fully visible failure still fails, even on a previously covered element.
        XCTAssertFalse(coverage.deferContrast(on: "edge", visibility: .full))
    }

    func testUnknownAndExactVisibilityBoundariesFailClosed() {
        typealias Policy = ScrollContrastCoverage<String>
        let viewport = CGRect(x: 0, y: 116, width: 402, height: 724)
        XCTAssertEqual(Policy.visibility(of: viewport, in: viewport), .full)
        XCTAssertEqual(Policy.visibility(of: CGRect(x: 0, y: 116, width: 30, height: 20), in: viewport), .full)
        XCTAssertEqual(Policy.visibility(of: CGRect(x: 0, y: 820, width: 30, height: 20), in: viewport), .full)
        XCTAssertEqual(Policy.visibility(of: CGRect(x: 0, y: 115.9, width: 30, height: 20), in: viewport), .cropped)
        XCTAssertEqual(Policy.visibility(of: CGRect(x: 0, y: 820.1, width: 30, height: 20), in: viewport), .cropped)
        XCTAssertEqual(Policy.visibility(of: CGRect(x: -1, y: 120, width: 30, height: 20), in: viewport), .cropped)
        XCTAssertEqual(Policy.visibility(of: CGRect(x: 0, y: 900, width: 30, height: 20), in: viewport), .cropped)
        for frame in [CGRect.zero, .null, .infinite, CGRect(x: 0, y: 0, width: CGFloat.nan, height: 20)] {
            XCTAssertEqual(Policy.visibility(of: frame, in: viewport), .unknown)
        }
        XCTAssertEqual(Policy.visibility(of: viewport, in: nil), .unknown)
        XCTAssertNil(Policy.viewport(window: viewport, scroll: viewport, safeArea: nil, navigationBars: []))
        XCTAssertNil(Policy.viewport(window: viewport, scroll: .zero, safeArea: viewport, navigationBars: []))
        XCTAssertEqual(Policy.viewport(window: viewport, scroll: CGRect(x: 10, y: 200, width: 300, height: 500),
                                      safeArea: viewport, navigationBars: []),
                       CGRect(x: 10, y: 200, width: 300, height: 500))
    }

    func testRechecksHaveABudgetAndNeverDropUnrevealedDebt() throws {
        var coverage = ScrollContrastCoverage<String>(maximumRechecks: 1)
        XCTAssertTrue(coverage.deferContrast(on: "first", visibility: .cropped))
        XCTAssertTrue(coverage.deferContrast(on: "second", visibility: .cropped))
        XCTAssertEqual(try coverage.nextRecheck(), "first")
        XCTAssertThrowsError(try coverage.recordRecheck(of: "first", visibility: .unknown, passed: true))
        try coverage.recordRecheck(of: "first", visibility: .full, passed: true)
        XCTAssertThrowsError(try coverage.nextRecheck())
        XCTAssertThrowsError(try coverage.requireComplete())
    }

    func testViewportUsesScrollBoundsAndNavigationOcclusion() {
        let viewport = ScrollContrastCoverage<String>.viewport(
            window: CGRect(x: 0, y: 0, width: 402, height: 874),
            scroll: CGRect(x: 0, y: 0, width: 402, height: 874),
            safeArea: CGRect(x: 0, y: 62, width: 402, height: 778),
            navigationBars: [CGRect(x: 0, y: 62, width: 402, height: 54)])
        XCTAssertEqual(viewport, CGRect(x: 0, y: 116, width: 402, height: 724))
        XCTAssertEqual(ScrollContrastCoverage<String>.visibility(
            of: CGRect(x: 32, y: 86, width: 107, height: 21), in: viewport), .cropped)
        XCTAssertEqual(ScrollContrastCoverage<String>.visibility(
            of: CGRect(x: 146, y: 830, width: 111, height: 34), in: viewport), .cropped)
    }
}
