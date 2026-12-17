import XCTest
import UIKit

final class HomeUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    @MainActor
    func testLargestTextChoicesHaveOrderedSpokenDescriptionsAndBothActivate() throws {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "home-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString]
        app.launchArguments = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch()
        let title = app.staticTexts["Cute"]
        let subtitle = app.staticTexts["Chess Up To Eleven"]
        let local = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Pass-and-play")).firstMatch
        let online = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Online play")).firstMatch
        XCTAssertTrue(title.waitForExistence(timeout: 10))
        XCTAssertLessThan(title.frame.minY, subtitle.frame.minY)
        XCTAssertLessThan(subtitle.frame.minY, local.frame.minY)
        XCTAssertLessThan(local.frame.minY, online.frame.minY)
        XCTAssertEqual(local.label, "Pass-and-play, Two players on one phone. Play a match to 15 points.")
        XCTAssertEqual(online.label, "Online play, Two players on separate phones using the same Wi-Fi.")
        XCTAssertFalse(local.isSelected); XCTAssertFalse(online.isSelected)
        XCTAssertEqual(app.buttons.count, 2)
        try app.performAccessibilityAudit()
        attach("home-C2-C6-C7-largest-top")
        app.swipeUp()
        XCTAssertTrue(online.isHittable)
        attach("home-C7-largest-online")
        online.tap()
        XCTAssertTrue(app.buttons["Sign in with Google"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Join match"].exists)
        XCTAssertFalse(app.buttons["Resume online match"].exists)
        attach("home-C4-C6-C7-largest-online-entry-back")
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.swipeDown()
        local.tap()
        XCTAssertTrue(app.staticTexts["status"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["Online play"].exists)
        attach("home-C3-C6-C7-largest-local-back")
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(title.waitForExistence(timeout: 10))
    }

    private func attach(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name; attachment.lifetime = .keepAlways; add(attachment)
    }

    @MainActor
    func testScoredMatchCaptureAndSettingSurviveOtherModeForegroundAndFreshLaunch() throws {
        let board = BoardRobot()
        board.launch(seedFile: #"{"version":4,"position":"rnbqkbnr/ppp1pppp/8/3P4/8/8/PPPP1PPP/RNBQKBNR b KQkq -","result":null,"stake":2,"nextDoubler":"black","doublePending":false,"whiteTotal":3.5,"blackTotal":2,"captures":{"white":["pawn"],"black":[]}}"#)
        board.app.swipeUp()
        board.app.switches["Automatic doubles"].tap()
        board.tap("g8", "f6")
        board.expectStatus("White to move")
        backgroundAndReturn(board.app)
        board.expectStatus("White to move")
        back(board.app, swipe: true)
        expectHome(board.app)
        backgroundAndReturn(board.app)
        expectHome(board.app)
        board.app.staticTexts["Online play"].tap()
        XCTAssertTrue(board.app.buttons["Sign in with Google"].waitForExistence(timeout: 10))
        backgroundAndReturn(board.app)
        XCTAssertTrue(board.app.buttons["Sign in with Google"].exists)
        back(board.app)
        board.app.staticTexts["Pass-and-play"].tap()
        checkScoredMatch(board)
        board.app.launchEnvironment.removeValue(forKey: "CUTE_UITEST_SEED_FILE")
        board.app.terminate(); board.app.launch()
        expectHome(board.app)
        board.app.staticTexts["Pass-and-play"].tap()
        checkScoredMatch(board)
        board.reveal([board.app.staticTexts["matchScore"], board.app.staticTexts["status"]])
        attach("home-C1-C3-C5-C8-local-game-C1-scored")
        try board.auditAccessibility()
    }

    @MainActor
    func testVoluntaryDoubleStaysPendingAcrossNativeBackOtherModeAndRelaunch() throws {
        let board = BoardRobot()
        board.launch(seedFile: DoublingUITests.savedGame("4k2r/8/8/8/8/8/4P3/R3K3 w - -", stake: 2, nextDoubler: "white"))
        board.offerDouble.tap()
        back(board.app, swipe: true)
        expectHome(board.app)
        board.app.staticTexts["Online play"].tap()
        back(board.app)
        board.app.staticTexts["Pass-and-play"].tap()
        board.expectStatus("Black, answer the double")
        board.expectText("stake", "Stake: 2 points")
        XCTAssertTrue(board.app.buttons["Take"].exists)
        XCTAssertTrue(board.app.buttons["Decline"].exists)
        board.app.launchEnvironment.removeValue(forKey: "CUTE_UITEST_SEED_FILE")
        board.app.terminate(); board.app.launch()
        expectHome(board.app)
        board.app.staticTexts["Pass-and-play"].tap()
        board.expectStatus("Black, answer the double")
        board.expectText("stake", "Stake: 2 points")
        board.expectSquare("e2", "e2, White pawn")
        XCTAssertTrue(board.isAtBottom("Black"))
        // Clear the disabled switch's label from the window edge without putting the score
        // underneath Back. The response, not the offscreen testing switch, is this viewport.
        let window = board.app.windows.firstMatch.frame
        let bar = board.app.navigationBars.firstMatch.frame
        let correction = max(0, board.app.staticTexts["Automatic doubles"].frame.maxY - window.maxY + 2)
        XCTAssertLessThanOrEqual(correction, board.app.staticTexts["matchScore"].frame.minY - bar.maxY)
        if correction > 0 {
            let start = board.app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            start.press(forDuration: 0.05, thenDragTo: start.withOffset(CGVector(dx: 0, dy: -correction - 12)),
                        withVelocity: .slow, thenHoldForDuration: 0.1)
        }
        board.reveal([board.app.staticTexts["matchScore"], board.app.staticTexts["status"],
                      board.app.staticTexts["takeEffect"], board.app.staticTexts["declineEffect"],
                      board.app.buttons["Take"], board.app.buttons["Decline"]])
        attach("home-C5-C6-voluntary-pending")
        try board.auditAccessibility()
    }

    @MainActor
    func testEachAutomaticAnswerStepSurvivesBackAndRelaunchWithoutRevealingFirstAnswer() throws {
        for firstAnswer in [nil, "Continue", "Stop"] as [String?] {
            let board = BoardRobot()
            board.launch(seed: "4k2r/8/8/8/8/8/4P3/R3K3 w - -")
            board.app.swipeUp()
            board.app.switches["Automatic doubles"].tap()
            board.tap("e2", "e4")
            if let firstAnswer { board.app.buttons[firstAnswer].tap() }
            let expected = firstAnswer == nil ? "White, continue at 2 points?" : "Black, continue at 2 points?"
            back(board.app, swipe: firstAnswer != nil)
            expectHome(board.app)
            board.app.staticTexts["Online play"].tap()
            back(board.app)
            board.app.staticTexts["Pass-and-play"].tap()
            board.expectStatus(expected)
            board.app.launchEnvironment.removeValue(forKey: "CUTE_UITEST_SEED_FEN")
            board.app.terminate(); board.app.launch()
            expectHome(board.app)
            board.app.staticTexts["Pass-and-play"].tap()
            board.expectStatus(expected)
            board.expectText("stake", "Stake: 1 point")
            board.expectSquare("e4", "e4, White pawn")
            board.expectText("automaticEffects", "If both continue, play for 2 points. If only one continues, they win 1 point. If both stop, it’s a draw and each earns half a point.")
            XCTAssertFalse(board.app.buttons["Continue"].isSelected)
            XCTAssertFalse(board.app.buttons["Stop"].isSelected)
            XCTAssertFalse(board.app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "chose")).firstMatch.exists)
            XCTAssertFalse(board.app.buttons["Take"].exists)
            XCTAssertFalse(board.app.buttons["New match"].exists)
            XCTAssertTrue(board.isAtBottom(firstAnswer == nil ? "White" : "Black"))
            try board.auditAccessibility()
            attach("home-C5-local-game-C25-\(firstAnswer ?? "first")")
            board.app.buttons["Continue"].tap()
            if firstAnswer == nil { board.app.buttons["Continue"].tap() }
            if firstAnswer == "Stop" {
                board.expectStatus("Black wins · Opponent stopped at automatic double")
                board.expectText("award", "Black earns 1 point.")
            } else {
                board.expectStatus("Black to move")
                board.expectText("stake", "Stake: 2 points")
            }
        }
    }

    @MainActor private func checkScoredMatch(_ board: BoardRobot) {
        board.expectStatus("White to move")
        board.expectSquare("f6", "f6, Black knight")
        board.expectSquare("d5", "d5, White pawn")
        board.expectText("matchScore", "White 3 and a half points · Black 2 points · first to 15 points")
        board.expectText("captures-white", "Captured by White: 1 pawn")
        board.expectText("captures-black", "Captured by Black: none")
        board.expectText("stake", "Stake: 2 points")
        board.expectText("doubleRight", "Only Black can offer")
        XCTAssertEqual(board.app.switches["Automatic doubles"].value as? String, "1")
    }

    @MainActor private func expectHome(_ app: XCUIApplication) {
        XCTAssertTrue(app.staticTexts["Cute"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Chess Up To Eleven"].exists)
        XCTAssertTrue(app.staticTexts["Pass-and-play"].exists)
        XCTAssertTrue(app.staticTexts["Online play"].exists)
        XCTAssertFalse(app.buttons["Resume online match"].exists)
        XCTAssertFalse(app.buttons["square-e2"].exists)
    }

    @MainActor private func backgroundAndReturn(_ app: XCUIApplication) {
        let window = app.windows.firstMatch
        let bar = app.navigationBars.firstMatch
        let back = bar.buttons.firstMatch
        let expectedWindow = window.frame
        let expectedBar = bar.exists ? bar.frame : nil
        let expectedBack = back.exists ? back.frame : nil
        let screens = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
            .map { $0.screen.bounds }
        guard let screen = screens.first, screens.allSatisfy({ $0 == screen }),
              !expectedWindow.isEmpty, expectedWindow == screen else {
            XCTFail("Cannot capture full-screen geometry before backgrounding: \(expectedWindow), screens=\(screens)")
            return
        }
        XCUIDevice.shared.press(.home)
        app.activate()

        // Existence and foreground state can precede the end of the system's inset
        // app-switch animation. Match native chrome as well as the window twice.
        var consecutiveMatches = 0
        var observed = ""
        let ready = NSPredicate { _, _ in
            MainActor.assumeIsolated {
                let windowFrame = window.frame
                let barFrame = bar.exists ? bar.frame : nil
                let backFrame = back.exists ? back.frame : nil
                let usableBack = expectedBack == nil || (back.exists && back.isHittable)
                observed = "window=\(windowFrame), bar=\(String(describing: barFrame)), back=\(String(describing: backFrame))"
                let matches = app.state == .runningForeground && windowFrame == expectedWindow
                    && barFrame == expectedBar && backFrame == expectedBack && usableBack
                consecutiveMatches = matches ? consecutiveMatches + 1 : 0
                return consecutiveMatches >= 2
            }
        }
        let result = XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: ready, object: app)], timeout: 10)
        print("Foreground geometry: expected window=\(expectedWindow), bar=\(String(describing: expectedBar)), back=\(String(describing: expectedBack)); observed \(observed)")
        XCTAssertEqual(result, .completed, "Foreground geometry did not settle: \(observed)")
        attach("home-foreground-settled-before-interaction")
    }

    @MainActor private func back(_ app: XCUIApplication, swipe: Bool = false) {
        if swipe {
            print("Before native edge: window=\(app.windows.firstMatch.frame), bar=\(app.navigationBars.firstMatch.frame), back=\(app.navigationBars.buttons.firstMatch.frame)")
            attach("home-before-native-edge")
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.5))
                .press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.5)))
        } else {
            app.navigationBars.buttons.element(boundBy: 0).tap()
        }
    }

    @MainActor
    func testLocalMoveSurvivesBackAndRelaunch() throws {
        let board = BoardRobot()
        let app = board.app
        app.launchEnvironment["CUTE_UITEST_GAME_FILE"] = board.gameFile
        app.launch()
        app.staticTexts["Pass-and-play"].tap()
        app.buttons["square-e2"].tap()
        app.buttons["square-e4"].tap()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.staticTexts["Online play"].waitForExistence(timeout: 10))
        app.staticTexts["Pass-and-play"].tap()
        XCTAssertEqual(app.buttons["square-e4"].label, "e4, White pawn")
        app.terminate()
        app.launch()
        XCTAssertTrue(app.staticTexts["Pass-and-play"].waitForExistence(timeout: 10))
        app.staticTexts["Pass-and-play"].tap()
        XCTAssertEqual(app.buttons["square-e4"].label, "e4, White pawn")
        board.reveal([app.buttons["New match"], app.buttons["Resign"], app.buttons["Agree draw"], app.buttons["Offer double"]])
        try app.performAccessibilityAudit()
    }

    @MainActor
    func testFreshLaunchShowsModeChoices() throws {
        let app = XCUIApplication()
        app.launchEnvironment["CUTE_UITEST_GAME_FILE"] = "uitest-\(UUID().uuidString).json"
        app.launch()
        XCTAssertTrue(app.staticTexts["Cute"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Chess Up To Eleven"].exists)
        XCTAssertTrue(app.staticTexts["Two players on one phone. Play a match to 15 points."].exists)
        XCTAssertTrue(app.staticTexts["Two players on separate phones using the same Wi-Fi."].exists)
        XCTAssertTrue(app.staticTexts["Pass-and-play"].exists)
        XCTAssertTrue(app.staticTexts["Online play"].exists)
        XCTAssertLessThan(app.staticTexts["Cute"].frame.minY, app.staticTexts["Chess Up To Eleven"].frame.minY)
        XCTAssertLessThan(app.staticTexts["Chess Up To Eleven"].frame.minY, app.staticTexts["Pass-and-play"].frame.minY)
        XCTAssertLessThan(app.staticTexts["Pass-and-play"].frame.minY, app.staticTexts["Online play"].frame.minY)
        try app.performAccessibilityAudit()
        attach("home-C1-C2-native-menu")
    }
}
