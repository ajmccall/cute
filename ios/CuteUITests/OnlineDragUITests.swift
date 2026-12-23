import XCTest

/// Moving a piece by dragging it on the online board (online-game#C74 to online-game#C76), with real touches and a
/// scripted service that notes what it is sent. What the board draws in mid-drag is in `PieceDragTests`: a UI test
/// can't look while a finger is down.
final class OnlineDragUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    private static let afterE4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1"
    /// White's king with a pinned knight on e2, and pawns to move.
    private static let pinned = "4r1k1/7p/8/8/8/8/P3N3/4K3 w - - 0 1"
    private static let pinnedMoves = "a2a3 a2a4 e1d1 e1f1 e1d2 e1f2"

    /// White's phone in a position with these legal moves, such as "e2e4" or "a7a8queen".
    @MainActor private static func game(_ fen: String, _ moves: String, _ overrides: [String: Any] = [:]) throws -> [String: Any] {
        try BoardRobot.onlineGame(["fen": fen, "legalMoves": moves.split(separator: " ").map { move in
            var legal = ["from": String(move.prefix(2)), "to": String(move.dropFirst(2).prefix(2))]
            if move.count > 4 { legal["promotion"] = String(move.dropFirst(4)) }
            return legal
        }].merging(overrides) { $1 })
    }

    /// The position after White's move, which is Black's to play.
    @MainActor private static func after(_ fen: String) throws -> [String: Any] {
        try game(fen, "", ["revision": 2])
    }

    /// The piece is back, with nothing selected and nothing sent.
    @MainActor private func expectPutBack(_ board: BoardRobot, _ coordinate: String, _ label: String,
                                          file: StaticString = #filePath, line: UInt = #line) {
        board.expectSquare(coordinate, "\(coordinate), \(label)", file: file, line: line)
        board.expectValue(of: coordinate, "", file: file, line: line)
        board.expectLegalDestinations([], file: file, line: line)
        board.expectSent([], file: file, line: line)
    }

    // MARK: Moving (online-game#C74)

    @MainActor func testDraggingAPieceToALegalSquareMovesItOnceWithNoConfirmationOrHaptic() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(), action: Self.after(Self.afterE4))
        board.expectStatus("Your move.")
        // The drag selects its own piece in place of the one selected before.
        board.tap("d2")
        board.expectValue(of: "d2", "Selected")
        board.dragPiece("e2", to: "e4")
        XCTAssertFalse(board.confirmation.exists)
        board.expectStatus("Black to move.")
        board.expectSquare("e4", "e4, White pawn")
        board.expectSquare("e2", "e2, Empty")
        board.expectSent(["move e2 e4"])
        board.expectHaptics(0)
        try board.auditAccessibility()
    }

    @MainActor func testDraggingCapturesCastlesAndTakesEnPassantEachWithOneMove() throws {
        for (before, move, after, shown) in [
            ("4k3/8/8/3p4/4P3/8/8/4K3 w - - 0 1", "e4d5", "4k3/8/8/3P4/8/8/8/4K3 b - - 0 1",
             ["d5": "White pawn", "e4": "Empty"]),
            ("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1", "e1g1", "r3k2r/8/8/8/8/8/8/R4RK1 b kq - 1 1",
             ["g1": "White king", "f1": "White rook", "h1": "Empty"]),
            ("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1", "e5d6", "4k3/8/3P4/8/8/8/8/4K3 b - - 0 1",
             ["d6": "White pawn", "d5": "Empty"]),
        ] {
            let board = BoardRobot(), from = String(move.prefix(2)), to = String(move.suffix(2))
            try board.launchOnline(Self.game(before, move), action: Self.after(after))
            board.expectStatus("Your move.")
            board.dragPiece(from, to: to)
            board.expectStatus("Black to move.")
            for (square, label) in shown { board.expectSquare(square, "\(square), \(label)") }
            board.expectSent(["move \(from) \(to)"])
        }
    }

    @MainActor func testDraggingAPawnToPromoteOpensTheChoiceWhichCancelsOrMovesOnce() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.game("4k3/P7/8/8/8/8/8/4K3 w - - 0 1", "a7a8queen a7a8rook a7a8bishop a7a8knight e1e2"),
                               action: Self.after("N3k3/8/8/8/8/8/8/4K3 b - - 0 1"))
        board.expectStatus("Your move.")
        board.dragPiece("a7", to: "a8")
        let picker = board.app.descendants(matching: .any)["promotion"]
        XCTAssertTrue(picker.waitForExistence(timeout: BoardRobot.settleTimeout))
        board.expectSent([])
        try board.auditAccessibility()
        // Nothing lifts while the choice is open.
        board.dragPiece("e1", to: "e2")
        XCTAssertTrue(picker.exists)
        board.app.buttons["Cancel: keep the pawn on a7"].tap()
        board.expectStatus("Your move.")
        board.expectSquare("a7", "a7, White pawn")
        board.expectValue(of: "a7", "Selected")
        board.expectSent([])

        board.dragPiece("a7", to: "a8")
        board.app.buttons["Knight"].tap()
        board.expectStatus("Black to move.")
        board.expectSquare("a8", "a8, White knight")
        board.expectSent(["move a7 a8 knight"])
    }

    @MainActor func testOneFingerDragsAtATime() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.game(Self.pinned, "a2a4 h2h4", ["fen": "4k3/8/8/8/8/8/P6P/4K3 w - - 0 1"]),
                               environment: ["CUTE_UITEST_HOLD_ACTION": "1"])
        board.expectStatus("Your move.")
        func centre(_ square: String) -> CGPoint { Fingers.centre(of: board.square(square)) }
        try Fingers.drag([(from: centre("a2"), to: centre("a4")), (from: centre("h2"), to: centre("h4"))])
        // Either finger may be the first.
        board.expectStatus("Checking your action…")
        let first = board.square("a4").label == "a4, White pawn" ? "a" : "h"
        board.expectSquare("\(first)4", "\(first)4, White pawn")
        board.expectSent(["move \(first)2 \(first)4"])
    }

    @MainActor func testOnlyAPieceThatCanMoveLifts() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.game(Self.pinned, Self.pinnedMoves))
        board.expectStatus("Your move.")
        board.tap("a2")
        // The pinned knight and an opponent's pawn: a2 stays selected.
        board.dragPiece("e2", to: "c3")
        board.dragPiece("h7", to: "h6")
        board.expectValue(of: "a2", "Selected")
        board.expectLegalDestinations(["a3", "a4"])
        board.expectSent([])

        try board.launchOnline(Self.after(Self.afterE4))
        board.expectStatus("Black to move.")
        board.dragPiece("d2", to: "d4")
        expectPutBack(board, "d2", "White pawn")
    }

    // MARK: Putting back (online-game#C75)

    @MainActor func testLettingGoAnywhereElsePutsThePieceBackAndClearsTheSelection() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(), action: Self.after(Self.afterE4))
        board.expectStatus("Your move.")
        // An illegal square, one of White's own pieces, and off the board on the strip below.
        board.dragPiece("e2", to: "e5")
        expectPutBack(board, "e2", "White pawn")
        board.dragPiece("e2", to: "d1")
        expectPutBack(board, "e2", "White pawn")
        board.dragPiece("e2", to: board.square("e1").coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 1.8)))
        expectPutBack(board, "e2", "White pawn")
        board.expectStatus("Your move.")
        // The next drag works.
        board.dragPiece("e2", to: "e4")
        board.expectStatus("Black to move.")
        board.expectSent(["move e2 e4"])
        board.expectHaptics(0)
    }

    @MainActor func testLettingGoOnItsOwnSquareKeepsThePieceSelectedAndATapThenMovesIt() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(), action: Self.after(Self.afterE4))
        board.expectStatus("Your move.")
        // Past the drag distance, still within the square.
        board.dragPiece("e2", to: board.square("e2").coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.8)))
        board.expectValue(of: "e2", "Selected")
        board.expectLegalDestinations(["e3", "e4"])
        board.expectSent([])
        board.tap("e4")
        board.expectStatus("Black to move.")
        board.expectSent(["move e2 e4"])
    }

    @MainActor func testLosingTheConnectionInMidDragPutsThePieceBackAndTheNextDragWorks() throws {
        let board = BoardRobot(), game = try BoardRobot.onlineGame()
        try board.launchOnline(game, action: Self.after(Self.afterE4), polls: ["offline", "offline", ["game": game]], afterLookups: 3)
        board.expectStatus("Your move.")
        // Held over a legal destination while the connection drops and comes back.
        board.dragPiece("e2", to: "e4", holdingFor: 9)
        board.expectAnnouncedOnce("Last confirmed position. Couldn’t confirm the latest game state.")
        board.expectStatus("Your move.")
        expectPutBack(board, "e2", "White pawn")
        board.dragPiece("e2", to: "e4")
        board.expectStatus("Black to move.")
        board.expectSent(["move e2 e4"])
    }

    @MainActor func testTheClockReachingZeroInMidDragPutsThePieceBackAndTheNextDragWorks() throws {
        func game(white: Int) throws -> [String: Any] {
            try Self.game(Self.pinned, Self.pinnedMoves,
                          ["clocks": BoardRobot.clocks(white: white, black: 600_000, running: "white")])
        }
        let board = BoardRobot(), whole = try game(white: 600_000)
        try board.launchOnline(whole, action: Self.after("4r1k1/7p/8/8/P7/8/4N3/4K3 b - a3 0 1"),
                               polls: [["game": game(white: 700)], ["game": whole]], afterLookups: 3)
        board.expectStatus("Your move.")
        board.dragPiece("a2", to: "a4", holdingFor: 9)
        board.expectStatus("Your move.")
        expectPutBack(board, "a2", "White pawn")
        board.dragPiece("a2", to: "a4")
        board.expectStatus("Black to move.")
        board.expectSent(["move a2 a4"])
    }

    @MainActor func testTheSystemTakingTheTouchPutsThePieceBackAndTheNextDragWorks() throws {
        let board = BoardRobot(), takeTouches = NSTemporaryDirectory() + "uitest-take-touches-\(UUID().uuidString)"
        try board.launchOnline(BoardRobot.onlineGame(), action: Self.after(Self.afterE4),
                               environment: ["CUTE_UITEST_TAKE_TOUCHES_FILE": takeTouches])
        board.expectStatus("Your move.")
        DispatchQueue.global().asyncAfter(deadline: .now() + 3) {
            FileManager.default.createFile(atPath: takeTouches, contents: nil)
        }
        // Held over a legal destination while the touch is taken, and until well after.
        board.dragPiece("e2", to: "e4", holdingFor: 6)
        XCTAssertTrue(FileManager.default.fileExists(atPath: takeTouches))
        board.expectStatus("Your move.")
        expectPutBack(board, "e2", "White pawn")
        board.dragPiece("e2", to: "e4")
        board.expectStatus("Black to move.")
        board.expectSent(["move e2 e4"])
    }

    // MARK: Going Back (online-game#C76)

    @MainActor func testDraggingAPieceToTheRightNeverGoesBackButTheSwipeFromTheEdgeDoes() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.game(Self.pinned, Self.pinnedMoves))
        board.expectStatus("Your move.")
        // A piece that can move, and a pinned one that can't.
        board.dragPiece("a2", to: "h2", velocity: .fast)
        board.dragPiece("e2", to: "h2", velocity: .fast)
        XCTAssertFalse(board.app.staticTexts["Online play"].waitForExistence(timeout: 2))
        board.expectStatus("Your move.")
        expectPutBack(board, "a2", "White pawn")

        // From the edge of the screen, beside a2.
        let row = board.square("a2").frame.midY, window = board.app.windows.firstMatch
        let edge = window.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 1, dy: row))
        edge.press(forDuration: 0.05, thenDragTo: edge.withOffset(CGVector(dx: 330, dy: 0)), withVelocity: .fast,
                   thenHoldForDuration: 0)
        XCTAssertTrue(board.app.staticTexts["Online play"].waitForExistence(timeout: BoardRobot.settleTimeout), "Back")
        board.expectSent([])
    }

    // MARK: Scrolling (online-game#C76)

    @MainActor func testWhereTheScreenScrollsADragFromAPieceThatCanLiftMovesItAndAnyOtherScrolls() throws {
        let board = BoardRobot()
        board.app.launchArguments = StackedLayoutUITests.largestText
        try board.launchOnline(Self.game(Self.pinned, Self.pinnedMoves), action: Self.after("4r1k1/7p/8/8/P7/8/4N3/4K3 b - a3 0 1"))
        board.expectStatus("Your move.")
        let top = board.boardFrame.minY
        // From an empty square, and from the pinned knight.
        for square in ["d4", "e2"] {
            board.square(square).coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
                .press(forDuration: 0.05, thenDragTo: board.square("d8").coordinate(withNormalizedOffset: .zero))
            XCTAssertLessThan(board.boardFrame.minY, top - 20, "scrolled from \(square)")
            StackedScreen(board).scrollToTop()
        }
        let place = board.boardFrame
        board.dragPiece("a2", to: "a4")
        board.expectStatus("Black to move.")
        XCTAssertEqual(board.boardFrame, place, "Moving the piece didn't scroll")
        board.expectSent(["move a2 a4"])
    }

    // MARK: Unconfirmed (online-game#C38)

    @MainActor func testADraggedMoveStaysOnItsNewSquareNotConfirmedUntilTheReply() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(), action: Self.after(Self.afterE4),
                               environment: ["CUTE_UITEST_HOLD_ACTION": "1"])
        board.expectStatus("Your move.")
        board.dragPiece("e2", to: "e4")
        board.expectStatus("Checking your action…")
        board.expectSquare("e4", "e4, White pawn")
        board.expectValue(of: "e4", "Not confirmed")
        board.expectSquare("e2", "e2, Empty")
        board.attachScreenshot(named: "online-game-C38-unconfirmed", to: self)
        try board.auditAccessibility()
        board.expectStatus("Black to move.")
        board.expectValue(of: "e4", "")
        board.expectSquare("e4", "e4, White pawn")
    }

    @MainActor func testADraggedMoveThatIsRejectedOrOfflineShowsTheLastConfirmedPosition() throws {
        for (result, status, mark) in [
            ("rejected", "Action not applied.", ""),
            ("offline", "Last confirmed position. Couldn’t confirm the latest game state.", "Not confirmed"),
        ] {
            let board = BoardRobot()
            try board.launchOnline(BoardRobot.onlineGame(), action: Self.after(Self.afterE4),
                                   environment: ["CUTE_UITEST_ONLINE_ACTION_RESULT": result])
            board.expectStatus("Your move.")
            board.dragPiece("e2", to: "e4")
            board.expectStatus(status)
            board.expectSquare("e2", "e2, White pawn")
            board.expectSquare("e4", "e4, Empty")
            board.expectValue(of: "e4", mark)
        }
    }
}
