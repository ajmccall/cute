import XCTest

/// More and About on the running board: local-game C19 (the switch only in More), C33 (More's sheet), C34 (About)
/// and home#C9 (the app's full name in About, never Cute).
final class MoreUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    /// The names home#C9 says no screen shows.
    static var oldName: NSPredicate {
        NSPredicate(format: "label CONTAINS[c] 'Cute' OR label CONTAINS[c] 'Chess Up To Eleven'")
    }

    // MARK: C33

    @MainActor
    func testMoreOpensOverTheBoardWithItsSectionsInOrderAndDoneChangesNothing() throws {
        let board = BoardRobot()
        board.launch()
        board.tap("e2", "e4")
        board.expectStatus("Black to move.")
        // C19: the switch is in More and nowhere else on the board.
        XCTAssertFalse(board.automaticDoubles.exists)

        // On a short phone the screen scrolls, and tapping More first scrolls it into view: the board's place is
        // read once More has been in view, then compared after More has opened and closed again.
        board.openMore()
        board.closeMore()
        let frame = board.boardFrame
        board.openMore()
        let more = board.more
        XCTAssertTrue(more.staticTexts["More"].exists)
        XCTAssertTrue(more.buttons["Done"].exists)
        // Settings, with the switch, its description and setting; This match, with New match, which asks first;
        // Help, with About as the row nearest the bottom edge.
        let rows = [more.staticTexts["Settings"], board.automaticDoubles, more.staticTexts["This match"],
                    more.buttons["New match"], more.staticTexts["Help"], more.buttons["About Chess Up to 11"]]
        for row in rows { XCTAssertTrue(row.exists, row.description) }
        for (upper, lower) in zip(rows, rows.dropFirst()) {
            XCTAssertLessThan(upper.frame.minY, lower.frame.minY, "\(upper.label) above \(lower.label)")
        }
        // Screen readers get one switch with its name and state; its description and OFF are drawn in the row
        // (evidence 6.9-more) and the description is its hint.
        XCTAssertEqual(board.automaticDoubles.value as? String, "0")
        XCTAssertEqual(board.automaticDoubles.label, "Automatic doubles")
        XCTAssertEqual(more.buttons["New match"].label, "New match, Asks first, then clears the score.")
        // The sheet rises from the bottom edge over the board, which stays where it was.
        let window = board.app.windows.firstMatch.frame
        XCTAssertGreaterThan(more.frame.minY, window.minY + 100, "a sheet, not a full screen, at the default size")
        XCTAssertEqual(more.frame.maxY, window.maxY, accuracy: 1)
        XCTAssertGreaterThanOrEqual(window.maxY - rows.last!.frame.maxY, 20, "About sits clear of the edge")
        XCTAssertLessThan(window.maxY - rows.last!.frame.maxY, 120, "About is the row nearest the bottom edge")
        // home#C9: no screen shows the name Cute.
        XCTAssertEqual(board.app.descendants(matching: .any).matching(Self.oldName).count, 0)
        board.attachScreenshot(named: "6.9-more", to: self)

        board.closeMore()
        XCTAssertFalse(more.exists)
        XCTAssertFalse(board.automaticDoubles.exists)
        board.expectStatus("Black to move.")
        board.expectSquare("e4", "e4, White pawn")
        XCTAssertEqual(board.boardFrame, frame)
        board.openMore()
        XCTAssertEqual(board.automaticDoubles.value as? String, "0", "Done changed nothing")
        // Audited last: the audit scrolls as it goes, the screen behind included on a short phone.
        try board.auditAccessibility()
    }

    /// Back, on iOS the swipe in from the leading edge, closes More without changing anything; a tap on the wash
    /// doesn't.
    @MainActor
    func testBackClosesMoreWithoutChangingAnything() throws {
        let board = BoardRobot()
        board.launch()
        board.tap("e2", "e4")
        board.openMore()
        board.app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.2)).tap()
        XCTAssertTrue(board.more.exists, "a tap on the wash leaves More open")

        let window = board.app.windows.firstMatch.frame
        let start = board.app.coordinate(withNormalizedOffset: .zero)
            .withOffset(CGVector(dx: 2, dy: board.more.frame.midY))
        start.press(forDuration: 0.05, thenDragTo: start.withOffset(CGVector(dx: window.width * 0.7, dy: 0)))
        XCTAssertTrue(board.more.waitForNonExistence(timeout: BoardRobot.settleTimeout))
        board.expectStatus("Black to move.")
        board.expectSquare("e4", "e4, White pawn")
        XCTAssertTrue(board.app.buttons["More"].exists)
        board.openMore()
        XCTAssertEqual(board.automaticDoubles.value as? String, "0")
    }

    // MARK: C34, home#C9

    @MainActor
    func testAboutShowsTheLockupVersionAndFontLicencesAndBackReturnsToMore() throws {
        let board = BoardRobot()
        board.launch()
        board.openMore()
        board.more.buttons["About Chess Up to 11"].tap()

        let app = board.app
        let heading = app.descendants(matching: .any)["Chess Up to 11"]
        XCTAssertTrue(heading.waitForExistence(timeout: BoardRobot.settleTimeout))
        XCTAssertTrue(app.navigationBars["About"].exists)
        // The lockup at 160, read as one heading.
        XCTAssertEqual(heading.frame.width, 160, accuracy: 0.5)
        let version = app.staticTexts.matching(NSPredicate(format: "label MATCHES %@", #"Version \d+(\.\d+)* \(\d+\)"#))
        XCTAssertEqual(version.count, 1, "Version {version} ({build})")
        XCTAssertTrue(app.staticTexts["Fonts"].exists)
        let grotesk = app.buttons["Space Grotesk"]
        let plex = app.buttons["IBM Plex Mono"]
        XCTAssertEqual(grotesk.label,
                       "Space Grotesk, SIL Open Font License 1.1. Copyright 2020 The Space Grotesk Project Authors")
        XCTAssertEqual(plex.label,
                       "IBM Plex Mono, SIL Open Font License 1.1. Copyright 2017 IBM Corp., with Reserved Font Name “Plex”")
        XCTAssertLessThan(heading.frame.maxY, version.firstMatch.frame.minY)
        XCTAssertLessThan(version.firstMatch.frame.maxY, grotesk.frame.minY)
        XCTAssertLessThan(grotesk.frame.minY, plex.frame.minY)
        // home#C9: the app's full name, never Cute.
        XCTAssertEqual(app.descendants(matching: .any).matching(Self.oldName).count, 0)
        try board.auditAccessibility()
        board.attachScreenshot(named: "5.7-about", to: self)

        // A row opens the licence's full text; Back returns to About, then to More.
        plex.tap()
        let licence = app.staticTexts["licence"]
        XCTAssertTrue(licence.waitForExistence(timeout: BoardRobot.settleTimeout))
        XCTAssertTrue(app.navigationBars["IBM Plex Mono"].exists)
        XCTAssertTrue(licence.label.hasPrefix("Copyright © 2017 IBM Corp. with Reserved Font Name \"Plex\""))
        XCTAssertTrue(licence.label.contains("SIL OPEN FONT LICENSE Version 1.1"))
        try board.auditAccessibility()
        board.attachScreenshot(named: "5.7-about-licence", to: self)
        app.navigationBars.buttons["About"].tap()
        XCTAssertTrue(grotesk.waitForExistence(timeout: BoardRobot.settleTimeout))
        grotesk.tap()
        XCTAssertTrue(licence.waitForExistence(timeout: BoardRobot.settleTimeout))
        XCTAssertTrue(licence.label.hasPrefix("Copyright 2020 The Space Grotesk Project Authors"))
        // Back by the edge swipe, as by the button.
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.5))
        start.press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.5)))
        XCTAssertTrue(grotesk.waitForExistence(timeout: BoardRobot.settleTimeout))
        app.navigationBars.buttons["More"].tap()
        XCTAssertTrue(board.automaticDoubles.waitForExistence(timeout: BoardRobot.settleTimeout))
        XCTAssertTrue(board.more.exists)
        board.closeMore()
        board.expectStatus("White to move.")
    }

    // MARK: Largest text size (design 7.5)

    /// At the largest text size More fills the screen: its sections scroll under the title and Done, which stay put,
    /// and the switch still turns over. About keeps the lockup at 160.
    @MainActor
    func testAtTheLargestTextSizeMoreFillsTheScreenAndScrollsUnderItsTitleAndDone() throws {
        let board = BoardRobot()
        board.app.launchArguments = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        board.launch()
        board.expectStatus("White to move.")
        board.reveal([board.app.buttons["More"]])
        board.openMore()
        let more = board.more
        let window = board.app.windows.firstMatch.frame
        XCTAssertLessThan(more.frame.minY, window.minY + 100, "More fills the screen")
        let done = more.buttons["Done"]
        XCTAssertTrue(done.isHittable)
        let doneFrame = done.frame
        board.attachScreenshot(named: "7.5-more", to: self)
        try board.auditAccessibility()

        board.automaticDoubles.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        XCTAssertEqual(board.automaticDoubles.value as? String, "1")
        let about = more.buttons["About Chess Up to 11"]
        for _ in 0..<8 where about.frame.maxY > window.maxY - 20 {
            more.swipeUp()
        }
        XCTAssertLessThanOrEqual(about.frame.maxY, window.maxY - 20, "the lowest row scrolls fully into view")
        XCTAssertEqual(done.frame, doneFrame, "Done stays where it was")
        XCTAssertTrue(done.isHittable)
        board.attachScreenshot(named: "7.5-more-scrolled", to: self)
        try board.auditAccessibility()

        about.tap()
        let heading = board.app.descendants(matching: .any)["Chess Up to 11"]
        XCTAssertTrue(heading.waitForExistence(timeout: BoardRobot.settleTimeout))
        XCTAssertEqual(heading.frame.width, 160, accuracy: 0.5)
        board.attachScreenshot(named: "5.7-about-largest", to: self)
        try board.auditAccessibility()
        board.app.navigationBars.buttons["More"].tap()
        XCTAssertTrue(done.waitForExistence(timeout: BoardRobot.settleTimeout))
        done.tap()
        XCTAssertTrue(more.waitForNonExistence(timeout: BoardRobot.settleTimeout))
        board.reveal([board.app.buttons["More"]])
        board.openMore()
        XCTAssertEqual(board.automaticDoubles.value as? String, "1", "the setting stays")
    }
}
