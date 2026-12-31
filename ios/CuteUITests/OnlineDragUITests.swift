import XCTest

/// Moving a piece by dragging it on the online board (online-game#C74 to online-game#C76), with real touches and a
/// scripted service that notes what it is sent, and the haptic each move gives (online-game#C86). What the board draws in mid-drag is in `PieceDragTests`: a UI test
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

    @MainActor func testDraggingAPieceToALegalSquareMovesItOnceWithOneHapticAndNoConfirmation() throws {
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
        board.expectHaptics(1)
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
            board.expectHaptics(1)
            try board.auditAccessibility()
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
        board.expectHaptics(0)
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
        XCTAssertTrue(picker.waitForExistence(timeout: BoardRobot.settleTimeout))
        board.expectHaptics(0)
        board.app.buttons["Knight"].tap()
        board.expectStatus("Black to move.")
        board.expectSquare("a8", "a8, White knight")
        board.expectSent(["move a7 a8 knight"])
        board.expectHaptics(1)
    }

    @MainActor func testOneFingerDragsAtATime() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.game("4k3/8/8/8/8/8/P6P/4K3 w - - 0 1", "a2a4 h2h4"),
                               environment: ["CUTE_UITEST_HOLD_ACTION": "1"])
        board.expectStatus("Your move.")
        func centre(_ square: String) -> CGPoint { Fingers.centre(of: board.square(square)) }
        try Fingers.drag([(from: centre("a2"), to: centre("a4")), (from: centre("h2"), to: centre("h4"))])
        // Either finger may be the first.
        board.expectStatus("Checking your action…")
        let first = board.square("a4").label == "a4, White pawn" ? "a" : "h"
        board.expectSquare("\(first)4", "\(first)4, White pawn")
        board.expectSent(["move \(first)2 \(first)4"])
        try board.auditAccessibility()
    }

    @MainActor func testOnlyAPieceThatCanMoveLifts() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.game(Self.pinned, Self.pinnedMoves))
        board.expectStatus("Your move.")
        board.tap("a2")
        // The pinned knight and an opponent's pawn, each dragged too far to be a tap: a2 stays selected.
        board.dragPiece("e2", to: "c3")
        board.dragPiece("h7", to: "h5")
        board.expectValue(of: "a2", "Selected")
        board.expectLegalDestinations(["a3", "a4"])
        board.expectSent([])

        try board.launchOnline(Self.after(Self.afterE4))
        board.expectStatus("Black to move.")
        board.dragPiece("d2", to: "d4")
        expectPutBack(board, "d2", "White pawn")
        try board.auditAccessibility()
    }

    /// Past the drag distance, within the square of a piece that can't lift: still a tap, as anywhere else.
    @MainActor func testATapThatSlidesOnAnOpponentsPieceStillCapturesIt() throws {
        let board = BoardRobot()
        try board.launchOnline(Self.game("4k3/8/8/3p4/4P3/8/8/4K3 w - - 0 1", "e4d5"),
                               action: Self.after("4k3/8/8/3P4/8/8/8/4K3 b - - 0 1"))
        board.expectStatus("Your move.")
        board.tap("e4")
        board.expectValue(of: "e4", "Selected")
        board.dragPiece("d5", to: board.square("d5").coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.5)))
        board.expectStatus("Black to move.")
        board.expectSquare("d5", "d5, White pawn")
        board.expectSent(["move e4 d5"])
        try board.auditAccessibility()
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
        board.expectHaptics(0)
        // The next drag works.
        board.dragPiece("e2", to: "e4")
        board.expectStatus("Black to move.")
        board.expectSent(["move e2 e4"])
        board.expectHaptics(1)
        try board.auditAccessibility()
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
        try board.auditAccessibility()
    }

    @MainActor func testLosingTheConnectionInMidDragPutsThePieceBackAndTheNextDragWorks() throws {
        let board = BoardRobot(), game = try BoardRobot.onlineGame()
        try board.launchOnline(game, action: Self.after(Self.afterE4), polls: ["offline", "offline", ["game": game]], afterLookups: 3)
        board.expectStatus("Your move.")
        // Held over a legal destination while the connection drops and comes back.
        board.dragPiece("e2", to: "e4", holdingFor: 9)
        board.expectAnnouncedOnce("Last confirmed position. Can’t reach the game.")
        board.expectStatus("Your move.")
        expectPutBack(board, "e2", "White pawn")
        board.dragPiece("e2", to: "e4")
        board.expectStatus("Black to move.")
        board.expectSent(["move e2 e4"])
        try board.auditAccessibility()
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
        try board.auditAccessibility()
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
        try board.auditAccessibility()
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
        try board.auditAccessibility()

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
        try board.auditAccessibility()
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
        // Given as the piece is let go, and not again with the reply.
        board.expectHaptics(1)
        XCTAssertEqual(board.square("e4").value as? String, "Not confirmed", "the haptic came before the reply")
        board.attachScreenshot(named: "online-game-C38-unconfirmed", to: self)
        try board.auditAccessibility()
        board.expectStatus("Black to move.")
        board.expectValue(of: "e4", "")
        board.expectSquare("e4", "e4, White pawn")
        board.expectHaptics(1)
    }

    @MainActor func testADraggedMoveThatIsRejectedOrOfflineShowsTheLastConfirmedPosition() throws {
        for (result, status, mark) in [
            ("rejected", "Action not applied.", ""),
            ("offline", "Last confirmed position. Can’t reach the game.", "Not confirmed"),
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
            if result == "offline" {
                board.app.buttons["Retry"].tap()
                board.expectSent(["move e2 e4", "move e2 e4"])
                board.expectStatus(status)
            }
            // The move's own, and none for its rejection or its Retry.
            board.expectHaptics(1)
            try board.auditAccessibility()
        }
    }

    // MARK: Against a real service

    /// Opt-in, with the service, proxy and Players of the draw checks (ios/ONLINE-CHECKPOINT.md).
    @MainActor func testRealServiceDraggedMovesCountOnceThroughALostReplyAnInterruptionAndAnOutage() async throws {
        let match = try await ServiceMatch(name: "real-drag")
        let phone = match.phone, board = match.board, retry = match.app.buttons["Retry"]
        let offline = "Last confirmed position. Can’t reach the game."
        match.open(as: "White")
        phone.waitStatus("Your move.")
        let opening = try await match.current("White").revision

        // The service plays the move and its reply is lost, as it restarts on the same data.
        try await match.arm("lose", "move")
        board.dragPiece("e2", to: "e4")
        phone.waitStatus(offline)
        board.expectSquare("e2", "e2, White pawn")
        board.expectSquare("e4", "e4, Empty")
        board.expectValue(of: "e4", "Not confirmed")
        try await match.expectRevision(opening + 1, "The service played it")
        phone.capture("online-game-C38-lost-reply-offline", to: self)
        phone.reveal(retry)
        retry.tap()
        phone.waitStatus("Black to move.")
        board.expectSquare("e4", "e4, White pawn")
        board.expectSquare("e2", "e2, Empty")
        board.expectValue(of: "e4", "")
        try await match.expectRevision(opening + 1, "One move")
        phone.capture("online-game-C38-lost-reply-retried", to: self)

        // Left while a dragged move is on its way, then relaunched: it is still one move.
        try await match.play("e7e5")
        phone.waitStatus("Your move.")
        try await match.arm("hold", "move")
        board.dragPiece("g1", to: "f3")
        phone.waitStatus("Checking your action…")
        board.expectSquare("f3", "f3, White knight")
        XCUIDevice.shared.press(.home)
        match.app.activate()
        phone.waitStatus("Black to move.", timeout: 25)
        board.expectSquare("f3", "f3, White knight")
        match.open(as: "White")
        phone.waitStatus("Black to move.")
        board.expectSquare("f3", "f3, White knight")
        try await match.expectRevision(opening + 3, "One move each")

        // With the service unreachable nothing lifts, and once it is back the next drag works.
        try await match.play("b8c6")
        phone.waitStatus("Your move.")
        try await match.connect(false)
        phone.waitStatus("\(offline) Your clock is still running.")
        board.dragPiece("d2", to: "d4")
        board.expectSquare("d2", "d2, White pawn")
        board.expectLegalDestinations([])
        try await match.connect(true)
        phone.waitStatus("Your move.")
        try await match.expectRevision(opening + 4, "Nothing sent")
        board.dragPiece("d2", to: "d4")
        phone.waitStatus("Black to move.")
        try await match.expectRevision(opening + 5, "One move")
        try board.auditAccessibility()
    }
}
