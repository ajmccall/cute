import XCTest

/// Pass-and-play's automatic double asked of each player in turn (local-game#C22), and the tap safeguard without
/// delay (local-game#C32): the second tap of White's fast double-tap doesn't answer for Black, and a finger already down
/// when Black's prompt appears doesn't answer it.
final class TapSafeguardUITests: XCTestCase {
    /// One move, e2–e4, from an automatic double at a stake of one.
    private let oneMoveFromAMilestone = "4k2r/8/8/8/8/8/4P3/R3K3 w - -"

    /// The band above while a side chooses privately at a stake of one.
    private func choosing(_ side: String) -> String {
        "\(side), choose privately. Automatic double. If only one of you continues, they win 1 point."
    }

    /// Plays the move that triggers the automatic double, with the switch on: White's prompt is showing.
    @MainActor private func whitesPrompt() -> BoardRobot {
        let board = BoardRobot()
        board.launch(seed: oneMoveFromAMilestone)
        board.toggleAutomaticDoubles()
        board.tap("e2", "e4")
        board.expectStatus(choosing("White"))
        // Fingers touch points on the screen: on a stacked screen (local-game#C35) the choices lie below the first one.
        board.reveal([board.app.buttons["Continue"], board.app.buttons["Stop"]])
        return board
    }

    /// Long past a double-tap, Black's prompt is still waiting for Black.
    @MainActor private func expectBlackStillToChoose(_ board: BoardRobot, file: StaticString = #filePath,
                                                     line: UInt = #line) {
        board.expectStatus(choosing("Black"), file: file, line: line)
        Thread.sleep(forTimeInterval: 1)
        board.expectStatus(choosing("Black"), file: file, line: line)
    }

    // MARK: C32

    @MainActor func testTheSecondTapOfWhitesFastDoubleTapDoesNotAnswerForBlack() throws {
        let board = whitesPrompt()
        let continuing = Fingers.centre(of: board.app.buttons["Continue"])

        // A person's double-tap: the second tap a few points from the first, after Black's Continue has appeared.
        try Fingers.tap(at: continuing)
        try Fingers.tap(at: CGPoint(x: continuing.x + 3, y: continuing.y + 2))

        expectBlackStillToChoose(board)
        // Black's own first tap answers.
        board.app.buttons["Stop"].tap()
        board.expectStatus("Game over. White wins 1 point. Automatic double: White continued, Black stopped. "
            + "White reaches 1 of 15.")
        try board.auditAccessibility()
    }

    @MainActor func testATouchAlreadyDownWhenBlacksPromptAppearsDoesNotAnswerForBlack() throws {
        let board = whitesPrompt()

        // A finger rests on Stop while another taps Continue for White; Black's Stop appears under the first.
        try Fingers.play([
            Fingers.Touch(point: Fingers.centre(of: board.app.buttons["Stop"]), up: 0.8),
            Fingers.Touch(point: Fingers.centre(of: board.app.buttons["Continue"]), up: 0.05),
        ])

        expectBlackStillToChoose(board)
        // Black's own first tap answers.
        board.app.buttons["Continue"].tap()
        board.expectStatus("Black to move.")
        try board.auditAccessibility()
    }

    @MainActor func testTheSecondTapOfADoubleTapOnTakeDoesNotActOnTheGameActionThatReplacesIt() throws {
        let board = BoardRobot()
        board.launch(seed: oneMoveFromAMilestone)
        let agreeDraw = board.app.buttons["Agree draw"].frame
        board.doubleTapCube()
        board.expectStatus("Black to answer. White doubles to 2.")
        let both: CGRect
        if board.app.buttons["Agree draw"].exists {
            // Stacked below the board (local-game#C35), Agree draw stays where it was, paused, and Take lies below the
            // band above, where nothing takes its place.
            board.reveal([board.app.buttons["Take"]])
            both = board.app.buttons["Take"].frame
            XCTAssertFalse(both.intersects(board.app.buttons["Agree draw"].frame), "Take where Agree draw is")
        } else {
            // Where Take and, once it has gone, Agree draw both lie.
            both = board.app.buttons["Take"].frame.intersection(agreeDraw)
            XCTAssertFalse(both.isNull, "Take and Agree draw share no place")
        }

        try Fingers.tap(at: CGPoint(x: both.midX, y: both.midY))
        try Fingers.tap(at: CGPoint(x: both.midX + 3, y: both.midY + 2))

        board.expectStatus("White to move. Black took 2.")
        Thread.sleep(forTimeInterval: 1)
        XCTAssertFalse(board.confirmation.exists, "the second tap asked to agree a draw")
        // A tap of its own acts at once.
        board.app.buttons["Agree draw"].tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))
        try board.auditAccessibility()
    }

    // MARK: C22

    /// What Black sees and hears of their prompt once White has answered: the screen from the bar to the band below,
    /// and what screen readers read.
    private struct Prompt: Equatable {
        let image: Data
        let status: String
        let cube: String
        let summary: String
        let answers: [String]
    }

    @MainActor private func blacksPrompt(afterWhite answer: String) throws -> Prompt {
        let board = whitesPrompt()
        let place = [board.app.buttons["Continue"].frame, board.app.buttons["Stop"].frame,
                     board.app.descendants(matching: .any)["board"].frame]
        board.attachScreenshot(named: "local-game-C22-white-privately", to: self)
        board.app.buttons[answer].tap()
        board.expectStatus(choosing("Black"))
        // The board's wash and any travel of the cube have long finished.
        Thread.sleep(forTimeInterval: 1)
        // Straight after White's answer, in the same place, facing Black.
        XCTAssertEqual([board.app.buttons["Continue"].frame, board.app.buttons["Stop"].frame,
                        board.app.descendants(matching: .any)["board"].frame], place)
        XCTAssertTrue(board.isAtBottom("Black"))

        let top = board.app.navigationBars.firstMatch.frame.maxY
        let bottom = board.app.buttons["Stop"].frame.maxY + 8
        let screenshot = XCUIScreen.main.screenshot()
        let attachment = XCTAttachment(screenshot: screenshot)
        attachment.name = "local-game-C22-black-after-white-\(answer.lowercased())"
        attachment.lifetime = .keepAlways
        add(attachment)
        let image = try XCTUnwrap(screenshot.image.cgImage)
        let scale = CGFloat(image.width) / screenshot.image.size.width
        let crop = try XCTUnwrap(image.cropping(to: CGRect(x: 0, y: top * scale, width: CGFloat(image.width),
                                                           height: (bottom - top) * scale)))
        let pixels = try XCTUnwrap(crop.dataProvider?.data as Data?)
        let answers = ["Continue", "Stop"].map { name in
            let button = board.app.buttons[name]
            return "\(button.label): \(button.value as? String ?? "")"
        }
        return Prompt(image: pixels, status: board.app.staticTexts["status"].label, cube: board.cube.label,
                      summary: board.app.descendants(matching: .any)["boardSummary"].label, answers: answers)
    }

    @MainActor func testBlacksPromptLooksAndReadsTheSameWhicheverAnswerWhiteGave() throws {
        let afterContinue = try blacksPrompt(afterWhite: "Continue")
        let afterStop = try blacksPrompt(afterWhite: "Stop")

        XCTAssertEqual(afterContinue.status, afterStop.status)
        XCTAssertEqual(afterContinue.cube, afterStop.cube)
        XCTAssertEqual(afterContinue.summary, afterStop.summary)
        XCTAssertEqual(afterContinue.answers, afterStop.answers)
        XCTAssertEqual(afterContinue.answers, ["Continue: Both continue: play for 2 points",
                                               "Stop: Both stop: draw, half a point each"])
        XCTAssertTrue(afterContinue.image == afterStop.image, "Black's prompt is drawn differently")
        try BoardRobot().auditAccessibility()
    }
}
