import XCTest

/// The stacked game screen (local-game#C35, and online-game#C40 for the online board): at the largest accessibility
/// text size, and on a short phone at the default size, both bands stack below the full-width board, the game actions
/// right under the bottom strip, then the band above, then the answers. The screen scrolls, never by itself.
final class StackedLayoutUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    static let largestText = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]

    // MARK: Pass-and-play at the largest text size

    @MainActor
    func testAtTheLargestTextSizeBothBandsStackBelowTheFullWidthBoard() throws {
        let board = BoardRobot()
        board.app.launchArguments = Self.largestText
        board.launch(seedFile: MatchUITests.savedGame(white: 9, black: 11))
        board.expectStatus("Black to move.")

        let screen = StackedScreen(board)
        screen.expectBoardOnTheFirstScreen()
        screen.expectActionsUnderTheBottomStrip(["Agree draw", "Resign", "More"], fullWidthColumn: true)
        screen.expectBandAboveUnder(lastAction: "More", answers: [])
        try screen.expectHeadlineReadFirst()
        board.attachScreenshot(named: "7.1-your-move", to: self)
        try board.auditAccessibility()
    }

    @MainActor
    func testAtTheLargestTextSizeADoubleArrivesBelowTheFirstScreenAndNothingMovesOrScrolls() throws {
        let board = BoardRobot()
        board.app.launchArguments = Self.largestText
        board.launch(seedFile: MatchUITests.savedGame(white: 9, black: 11))
        board.expectStatus("Black to move.")
        try expectADoubleArrivesBelowTheFirstScreen(board, fullWidthColumn: true)
    }

    // MARK: Pass-and-play on a short phone

    @MainActor
    func testOnAShortPhoneBothBandsStackBelowTheFullWidthBoard() throws {
        let board = BoardRobot()
        board.launch(seedFile: MatchUITests.savedGame(white: 9, black: 11))
        try XCTSkipUnless(StackedScreen(board).isShortPhone, "needs a 375 × 667 phone, such as the iPhone SE")
        board.expectStatus("Black to move.")

        let screen = StackedScreen(board)
        screen.expectBoardOnTheFirstScreen()
        screen.expectActionsUnderTheBottomStrip(["Agree draw", "Resign", "More"], fullWidthColumn: false)
        screen.expectBandAboveUnder(lastAction: "More", answers: [])
        try screen.expectHeadlineReadFirst()
        board.attachScreenshot(named: "9.1-small-phone-your-move", to: self)
        try board.auditAccessibility()
    }

    @MainActor
    func testOnAShortPhoneADoubleArrivesBelowTheFirstScreenAndNothingMovesOrScrolls() throws {
        let board = BoardRobot()
        board.launch(seedFile: MatchUITests.savedGame(white: 9, black: 11))
        try XCTSkipUnless(StackedScreen(board).isShortPhone, "needs a 375 × 667 phone, such as the iPhone SE")
        board.expectStatus("Black to move.")
        try expectADoubleArrivesBelowTheFirstScreen(board, fullWidthColumn: false)
    }

    /// Black doubles from the stacked screen: the board, the strips and the actions stay where they were, the actions
    /// pause in place and More goes, and the prompt arrives below the first screen, which shows the locked board with
    /// the cube in its centre. The prompt is read first. Answering after scrolling to it doesn't scroll the screen.
    @MainActor
    private func expectADoubleArrivesBelowTheFirstScreen(_ board: BoardRobot, fullWidthColumn: Bool,
                                                        file: StaticString = #filePath, line: UInt = #line) throws {
        let screen = StackedScreen(board)
        let boardFrame = board.boardFrame
        let agreeDraw = board.app.buttons["Agree draw"].frame, resign = board.app.buttons["Resign"].frame

        board.doubleTapCube()
        board.expectStatus("White to answer. Black doubles to 2.", file: file, line: line)
        XCTAssertEqual(board.boardFrame, boardFrame, "the board moved or the screen scrolled", file: file, line: line)
        XCTAssertEqual(board.app.buttons["Agree draw"].frame, agreeDraw, "Agree draw moved", file: file, line: line)
        XCTAssertEqual(board.app.buttons["Resign"].frame, resign, "Resign moved", file: file, line: line)
        XCTAssertFalse(board.app.buttons["Agree draw"].isEnabled, file: file, line: line)
        XCTAssertFalse(board.app.buttons["Resign"].isEnabled, file: file, line: line)
        // More isn't shown while a doubling decision waits (local-game#C31).
        XCTAssertFalse(board.app.buttons["More"].exists, file: file, line: line)

        // The first screen shows the board, locked, with the offered cube in its centre; the prompt lies below it.
        screen.expectBoardOnTheFirstScreen(file: file, line: line)
        XCTAssertTrue(board.cubeIsInTheMiddleOfTheBoard, file: file, line: line)
        XCTAssertTrue(screen.firstScreen.contains(board.cube.frame), file: file, line: line)
        XCTAssertFalse(screen.firstScreen.contains(board.app.buttons["Take"].frame), "Take on the first screen",
                       file: file, line: line)
        screen.expectBandAboveUnder(lastAction: "Resign", answers: ["Take", "Decline"],
                                    fullWidthColumn: fullWidthColumn, file: file, line: line)
        try screen.expectHeadlineReadFirst(file: file, line: line)
        board.attachScreenshot(named: fullWidthColumn ? "7.3-pass-and-play-answer-first-screen"
                                   : "9.2-small-phone-answer-a-double-first-screen", to: self)

        try board.auditAccessibility()
        board.reveal([board.app.buttons["Take"]], file: file, line: line)
        board.attachScreenshot(named: fullWidthColumn ? "7.3-pass-and-play-answer" : "9.2-small-phone-answer-a-double",
                               to: self)
        let scrolled = board.boardFrame
        board.app.buttons["Take"].tap()
        board.expectStatus("Black to move. White took 2.", file: file, line: line)
        Thread.sleep(forTimeInterval: 0.5)
        XCTAssertEqual(board.boardFrame, scrolled, "the screen scrolled by itself", file: file, line: line)
        XCTAssertTrue(board.app.buttons["Agree draw"].isEnabled, file: file, line: line)
        XCTAssertTrue(board.app.buttons["More"].exists, file: file, line: line)
    }
}

extension StackedLayoutUITests {
    // MARK: The board never moves (local-game#C30) at the largest text size

    @MainActor
    func testAtTheLargestTextSizeTheBoardKeepsItsPlaceInEveryState() throws {
        let board = BoardRobot()
        board.app.launchArguments = Self.largestText
        // Every piece the position lacks was captured, so both strips are as crowded as they get, with a lead of 4.
        let white = #"["queen", "rook", "rook", "bishop", "bishop", "knight", "knight", "pawn", "pawn", "pawn", "pawn", "pawn", "pawn", "pawn", "pawn"]"#
        let black = #"["queen", "rook", "rook", "bishop", "knight", "knight", "pawn", "pawn", "pawn", "pawn", "pawn", "pawn", "pawn"]"#
        board.launch(seedFile: #"{"version": 4, "position": "\#(GameScreenUITests.promotionAndCheck)", "result": null, "stake": 2, "nextDoubler": "white", "doublePending": false, "whiteTotal": 9, "blackTotal": 11, "captures": {"white": \#(white), "black": \#(black)}}"#)
        board.expectStatus("White to move.")
        board.expectAdvantage("White ahead by 4 in material")
        let screen = StackedScreen(board)
        let frame = screen.boardFrame, resign = board.app.buttons["Resign"].frame
        board.reveal([board.app.buttons["Agree draw"]])
        board.attachScreenshot(named: "largest-text-strips-with-captures-and-lead", to: self)
        screen.scrollToTop()
        func expectSamePlace(_ state: String, file: StaticString = #filePath, line: UInt = #line) {
            screen.scrollToTop()
            XCTAssertEqual(screen.boardFrame, frame, state, file: file, line: line)
            XCTAssertEqual(board.app.buttons["Resign"].frame, resign, "Resign, \(state)", file: file, line: line)
        }

        board.tap("e7")
        expectSamePlace("selection")
        board.tap("e8")
        board.expectStatus("Promote pawn.")
        expectSamePlace("promotion")
        board.app.buttons["Cancel: keep the pawn on e7"].tap()
        expectSamePlace("promotion cancelled")

        board.app.buttons["Resign"].tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))
        // Laid over the board from near its top; taller than the board at this size, it scrolls within it.
        let dialog = board.confirmation.frame, under = screen.boardFrame
        XCTAssertTrue(dialog.minY >= under.minY && dialog.minY < under.midY && under.minX < dialog.minX
                      && dialog.maxX < under.maxX, "confirmation \(dialog) over the board \(under)")
        board.keepPlaying()
        expectSamePlace("after the confirmation")

        board.openMore()
        board.closeMore()
        expectSamePlace("after More")

        screen.scrollToTop()
        board.reveal([board.cube])
        board.doubleTapCube()
        board.expectStatus("Black to answer. White doubles to 4.")
        expectSamePlace("pending double")
        board.app.buttons["Take"].tap()
        board.expectStatus("White to move. Black took 4.")
        expectSamePlace("after the take")

        // Moves turn the board and the To move tag between strips crowded with captures and a lead.
        board.tap("d2", "h6")
        board.expectStatus("Black to move.")
        expectSamePlace("Black to move")
        board.tap("h8", "g8")
        board.tap("h6", "g7")
        expectSamePlace("after a move")
        board.app.buttons["Resign"].tap()
        board.confirm()
        board.expectStatus("Game over. White wins 4 points. Black resigned. White reaches 13 of 15.")
        expectSamePlace("game over")
    }

    @MainActor
    func testAtTheLargestTextSizeAnAutomaticDoubleAndAFailedSaveKeepTheBoardInPlace() throws {
        let board = BoardRobot()
        board.app.launchArguments = Self.largestText
        board.launch(seed: "4k2r/8/8/8/8/8/4P3/R3K3 w - -")
        let screen = StackedScreen(board)
        let frame = screen.boardFrame
        board.toggleAutomaticDoubles()
        screen.scrollToTop()
        board.tap("e2", "e4")
        board.expectStatus("White, choose privately. Automatic double. If only one of you continues, they win 1 point.")
        XCTAssertEqual(screen.boardFrame, frame, "automatic double")
        XCTAssertFalse(screen.firstScreen.contains(board.app.buttons["Continue"].frame), "Continue on the first screen")
        board.app.buttons["Continue"].tap()
        board.handOver()
        board.app.buttons["Stop"].tap()
        board.expectStatus("Game over. White wins 1 point. Automatic double: White continued, Black stopped. White reaches 1 of 15.")
        screen.scrollToTop()
        XCTAssertEqual(screen.boardFrame, frame, "game over")

        board.launch(fault: "write")
        board.app.buttons["Next game"].tap()
        board.expectStatus("Change not saved.")
        screen.scrollToTop()
        XCTAssertEqual(screen.boardFrame, frame, "save failure")
        board.reveal([board.app.buttons["retrySave"]])
        board.attachScreenshot(named: "11.3-save-failure-largest-text", to: self)
    }
}

extension StackedLayoutUITests {
    // MARK: The online board (online-game#C40)

    @MainActor
    func testOnlineAtTheLargestTextSizeADoubleArrivesBelowTheActionsRowAndNothingMoves() throws {
        let board = BoardRobot()
        board.app.launchArguments = Self.largestText
        try expectAnOnlineDoubleArrivesBelowTheFirstScreen(board, fullWidthColumn: true)
    }

    @MainActor
    func testOnlineOnAShortPhoneADoubleArrivesBelowTheActionsRowAndNothingMoves() throws {
        let board = BoardRobot()
        try expectAnOnlineDoubleArrivesBelowTheFirstScreen(board, fullWidthColumn: false, shortPhone: true)
    }

    @MainActor
    func testOnlineAtTheLargestTextSizeAnAutomaticDoublesChoicesFollowTheBandAboveBelowThePausedActions() throws {
        let board = BoardRobot()
        board.app.launchArguments = Self.largestText
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "automatic-triggered", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let response = try XCTUnwrap(fixture["response"] as? [String: Any])
        var game = try XCTUnwrap(response["game"] as? [String: Any])
        var automatic = try XCTUnwrap(game["pendingAutomatic"] as? [String: Any])
        automatic["yourAnswer"] = NSNull()
        game["pendingAutomatic"] = automatic
        try board.launchOnline(game)
        board.expectStatus("Your choice is private. Automatic double. If only one of you continues, they win 1 point.")

        let screen = StackedScreen(board)
        screen.expectBoardOnTheFirstScreen(onlineAtTheLargestText: true)
        screen.expectActionsUnderTheBottomStrip(["Resign", "More"], fullWidthColumn: true)
        XCTAssertFalse(board.resign.isEnabled)
        XCTAssertTrue(board.moreButton.isEnabled)
        screen.expectBandAboveUnder(lastAction: "More", answers: ["Continue", "Stop"], fullWidthColumn: true)
        XCTAssertFalse(screen.firstScreen.contains(board.app.buttons["Continue"].frame), "Continue on the first screen")
        try screen.expectHeadlineReadFirst()
        board.attachScreenshot(named: "7.4-automatic-double-first-screen", to: self)
        try board.auditAccessibility()
        board.reveal([board.app.buttons["Continue"]])
        board.attachScreenshot(named: "7.4-automatic-double", to: self)
    }

    /// On Black's turn-less phone, White's double arrives with the next refresh: the board, your strip and the actions
    /// row stay where they were, and the answers arrive below the band above, under the first screen.
    @MainActor
    private func expectAnOnlineDoubleArrivesBelowTheFirstScreen(_ board: BoardRobot, fullWidthColumn: Bool,
                                                               shortPhone: Bool = false,
                                                               file: StaticString = #filePath,
                                                               line: UInt = #line) throws {
        let offered = try BoardRobot.onlineGame(seat: "black", [
            "revision": 2, "state": "awaitingDouble", "legalMoves": [[String: String]](),
            "pendingDouble": ["offerer": "white", "responder": "black"],
        ])
        try board.launchOnline(BoardRobot.onlineGame(seat: "black"), poll: offered)
        let screen = StackedScreen(board)
        if shortPhone {
            try XCTSkipUnless(screen.isShortPhone, "needs a 375 × 667 phone, such as the iPhone SE")
        }
        board.expectStatus("White to move.", file: file, line: line)
        screen.expectBoardOnTheFirstScreen(onlineAtTheLargestText: fullWidthColumn, file: file, line: line)
        screen.expectActionsUnderTheBottomStrip(["Resign", "More"], fullWidthColumn: fullWidthColumn,
                                                file: file, line: line)
        screen.expectBandAboveUnder(lastAction: "More", answers: [], file: file, line: line)
        try screen.expectHeadlineReadFirst(file: file, line: line)
        board.attachScreenshot(named: fullWidthColumn ? "7.1-online-opponents-move" : "9.1-small-phone-opponents-move",
                               to: self)
        let boardFrame = board.boardFrame
        let resign = board.resign.frame, more = board.moreButton.frame

        XCTAssertTrue(board.app.buttons["Take"].waitForExistence(timeout: BoardRobot.settleTimeout),
                      file: file, line: line)
        board.expectStatus("White doubles to 2.", file: file, line: line)
        XCTAssertEqual(board.boardFrame, boardFrame, "the board moved or the screen scrolled", file: file, line: line)
        XCTAssertEqual(board.resign.frame, resign, "Resign moved", file: file, line: line)
        XCTAssertEqual(board.moreButton.frame, more, "More moved", file: file, line: line)
        XCTAssertFalse(board.resign.isEnabled, file: file, line: line)
        XCTAssertTrue(board.moreButton.isEnabled, file: file, line: line)
        screen.expectBoardOnTheFirstScreen(onlineAtTheLargestText: fullWidthColumn, file: file, line: line)
        XCTAssertTrue(board.cubeIsInTheMiddleOfTheBoard, file: file, line: line)
        XCTAssertTrue(screen.firstScreen.contains(board.cube.frame), file: file, line: line)
        XCTAssertFalse(screen.firstScreen.contains(board.app.buttons["Take"].frame), "Take on the first screen",
                       file: file, line: line)
        screen.expectBandAboveUnder(lastAction: "More", answers: ["Take", "Decline"], fullWidthColumn: fullWidthColumn,
                                    file: file, line: line)
        try screen.expectHeadlineReadFirst(file: file, line: line)
        board.attachScreenshot(named: fullWidthColumn ? "7.2-answer-a-double-first-screen"
                                   : "9.2-small-phone-answer-a-double-online-first-screen", to: self)
        try board.auditAccessibility()
        board.reveal([board.app.buttons["Take"]], file: file, line: line)
        board.attachScreenshot(named: fullWidthColumn ? "7.2-answer-a-double" : "9.2-small-phone-answer-a-double-online",
                               to: self)
    }
}

/// What a person sees of the stacked game screen: where its parts lie, from the top of the scroll down.
@MainActor
struct StackedScreen {
    let board: BoardRobot
    var app: XCUIApplication { board.app }

    init(_ board: BoardRobot) {
        self.board = board
    }

    var window: CGRect { app.windows.firstMatch.frame }

    /// A phone no taller than the iPhone SE's 667 points.
    var isShortPhone: Bool { window.height <= 667 }

    /// The first screen: under the navigation bar and above the screen's bottom edge.
    var firstScreen: CGRect {
        let top = app.navigationBars.firstMatch.frame.maxY
        return CGRect(x: window.minX, y: top, width: window.width, height: window.maxY - top)
    }

    var boardFrame: CGRect { app.descendants(matching: .any)["board"].frame }

    /// Scrolls back to the top of the screen, as a person does, with drags clear of the board's middle.
    func scrollToTop() {
        for _ in 0..<6 {
            let before = boardFrame
            let start = app.coordinate(withNormalizedOffset: .zero)
                .withOffset(CGVector(dx: BoardRobot.scrollX(in: window), dy: window.height * 0.3))
            start.press(forDuration: 0.05, thenDragTo: start.withOffset(CGVector(dx: 0, dy: window.height * 0.6)),
                        withVelocity: .fast, thenHoldForDuration: 0.3)
            if boardFrame == before { return }
        }
    }

    /// Scrolls on to the screen's end, where the band below is, as a person does, with drags clear of the board's
    /// middle. The board never moves between states, so each state scrolled to its end puts every control in the
    /// same place on the screen.
    func scrollToEnd() {
        for _ in 0..<6 {
            let before = boardFrame
            let start = app.coordinate(withNormalizedOffset: .zero)
                .withOffset(CGVector(dx: BoardRobot.scrollX(in: window), dy: window.height * 0.9))
            start.press(forDuration: 0.05, thenDragTo: start.withOffset(CGVector(dx: 0, dy: -window.height * 0.6)),
                        withVelocity: .fast, thenHoldForDuration: 0.3)
            if boardFrame == before { return }
        }
    }

    /// The whole board, at the screen's full width, lies on the first screen. The exception is a short phone at the
    /// largest text size online, where the opponent's captures have a line of their own above the board: there the first
    /// screen holds the board to well past its centre, where an offered cube lands.
    func expectBoardOnTheFirstScreen(onlineAtTheLargestText: Bool = false,
                                     file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertEqual(boardFrame.width, window.width, accuracy: 0.5, "full width", file: file, line: line)
        if onlineAtTheLargestText && isShortPhone {
            let shown = firstScreen.intersection(boardFrame).height / boardFrame.height
            XCTAssertGreaterThan(shown, 0.8, "board \(boardFrame) on \(firstScreen)", file: file, line: line)
            return
        }
        XCTAssertTrue(firstScreen.contains(boardFrame), "board \(boardFrame) on \(firstScreen)", file: file, line: line)
    }

    /// The game actions sit right under the bottom strip, in order: full-width buttons one under the other at the
    /// largest text size, or side by side across the screen.
    func expectActionsUnderTheBottomStrip(_ labels: [String], fullWidthColumn: Bool,
                                          file: StaticString = #filePath, line: UInt = #line) {
        let buttons = labels.map { app.buttons[$0] }
        for (label, button) in zip(labels, buttons) {
            XCTAssertTrue(button.waitForExistence(timeout: BoardRobot.settleTimeout), label, file: file, line: line)
        }
        let bottomStrip = board.strip(board.isAtBottom("White") ? "White" : "Black").frame
        XCTAssertGreaterThan(bottomStrip.minY, boardFrame.maxY, "bottom strip under the board", file: file, line: line)
        XCTAssertGreaterThan(buttons[0].frame.minY, bottomStrip.maxY, file: file, line: line)
        for (upper, lower) in zip(buttons, buttons.dropFirst()) {
            if fullWidthColumn {
                XCTAssertGreaterThan(lower.frame.minY, upper.frame.maxY, "\(upper.label) above \(lower.label)",
                                     file: file, line: line)
            } else {
                XCTAssertEqual(upper.frame.midY, lower.frame.midY, accuracy: 1, "\(upper.label) beside \(lower.label)",
                               file: file, line: line)
                XCTAssertLessThan(upper.frame.maxX, lower.frame.minX, file: file, line: line)
            }
        }
        if fullWidthColumn {
            for button in buttons {
                XCTAssertEqual(button.frame.width, window.width - 24, accuracy: 1, "\(button.label) full width",
                               file: file, line: line)
            }
        }
    }

    /// The band above follows the actions, its headline, then the match score in Pass-and-play, then the answers.
    func expectBandAboveUnder(lastAction: String, answers: [String], fullWidthColumn: Bool = false,
                              file: StaticString = #filePath, line: UInt = #line) {
        let status = app.staticTexts["status"].frame
        XCTAssertGreaterThan(status.minY, app.buttons[lastAction].frame.maxY, "headline under the actions",
                             file: file, line: line)
        var above = status
        let score = app.staticTexts["matchScore"]
        if score.exists {
            XCTAssertGreaterThan(score.frame.minY, status.maxY, "match score under the headline", file: file, line: line)
            above = score.frame
        }
        let buttons = answers.map { app.buttons[$0] }
        for button in buttons {
            XCTAssertGreaterThan(button.frame.minY, above.maxY, "\(button.label) under the band above",
                                 file: file, line: line)
        }
        for (upper, lower) in zip(buttons, buttons.dropFirst()) {
            if fullWidthColumn {
                XCTAssertGreaterThan(lower.frame.minY, upper.frame.maxY, file: file, line: line)
                XCTAssertEqual(upper.frame.width, window.width - 24, accuracy: 1, file: file, line: line)
            } else {
                XCTAssertEqual(upper.frame.midY, lower.frame.midY, accuracy: 1, file: file, line: line)
            }
        }
    }

    /// Screen readers read the band above first, then the top strip, the board and the bottom strip, then the actions,
    /// though the band is drawn below them.
    func expectHeadlineReadFirst(file: StaticString = #filePath, line: UInt = #line) throws {
        func names(_ snapshot: any XCUIElementSnapshot) -> [String] {
            let name = snapshot.identifier.isEmpty && snapshot.elementType == .button ? snapshot.label
                : snapshot.identifier
            return [name] + snapshot.children.flatMap(names)
        }
        let order = names(try app.snapshot())
        let top = board.isAtBottom("White") ? "strip-black" : "strip-white"
        let bottom = board.isAtBottom("White") ? "strip-white" : "strip-black"
        let expected = ["status", top, "boardSummary", bottom, "Resign"]
        let positions = expected.map { order.firstIndex(of: $0) }
        for (name, position) in zip(expected, positions) {
            XCTAssertNotNil(position, name, file: file, line: line)
        }
        let found = positions.compactMap { $0 }
        XCTAssertEqual(found, found.sorted(), "reading order \(expected) in \(order.filter { !$0.isEmpty })",
                       file: file, line: line)
    }
}
