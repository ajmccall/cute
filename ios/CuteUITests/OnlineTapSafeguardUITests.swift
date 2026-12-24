import XCTest

/// The tap safeguard on the online board (online-game#C40 citing local-game#C32): a finger already down when a control
/// appears under it, as a double arriving from the other phone, doesn't act when it lifts, and the second tap of a
/// double-tap on a control that has gone doesn't act on what lies under it. Taps act at once.
final class OnlineTapSafeguardUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    /// White's double, waiting for Black's answer.
    private static var offeredByWhite: [String: Any] { [
        "revision": 2, "state": "awaitingDouble", "legalMoves": [[String: String]](),
        "pendingDouble": ["offerer": "white", "responder": "black"],
    ] }

    @MainActor func testAFingerDownWhereTakeArrivesDoesNotTakeWhenItLifts() throws {
        let board = BoardRobot()
        // Where Take lies once the double has arrived: the band below keeps its place in every state.
        try board.launchOnline(BoardRobot.onlineGame(seat: "black", Self.offeredByWhite))
        board.expectStatus("White doubles to 2.")
        // Stacked, on a short phone, Take lies below the first screen: both states are scrolled to their end.
        let screen = StackedScreen(board)
        if screen.isShortPhone { screen.scrollToEnd() }
        let take = Fingers.centre(of: board.app.buttons["Take"])
        XCTAssertTrue(screen.window.contains(take), "Take on screen")

        let taken = try BoardRobot.onlineGame(seat: "black", [
            "revision": 3, "stake": 2, "nextDoubler": "black", "legalMoves": [[String: String]](),
        ])
        // The double arrives a few checks of the game later, once a short phone has scrolled to its end.
        try board.launchOnline(BoardRobot.onlineGame(seat: "black"), action: taken,
                               poll: BoardRobot.onlineGame(seat: "black", Self.offeredByWhite),
                               afterLookups: screen.isShortPhone ? 6 : 2)
        board.expectStatus("White to move.")
        if screen.isShortPhone { screen.scrollToEnd() }
        XCTAssertFalse(board.app.buttons["Take"].exists, "the finger goes down before the double arrives")
        // The finger rests where Take will be while White's double arrives with the next check of the game.
        try Fingers.play([Fingers.Touch(point: take, up: screen.isShortPhone ? 9 : 5)])

        board.expectStatus("White doubles to 2.")
        Thread.sleep(forTimeInterval: 1)
        board.expectStatus("White doubles to 2.")
        XCTAssertTrue(board.app.buttons["Take"].exists)
        // A tap of Black's own takes at once.
        board.app.buttons["Take"].tap()
        board.expectStatus("White to move. You took 2.")
        try board.auditAccessibility()
    }

    @MainActor func testAFingerDownOnResignWhenTheOpponentTakesDoesNotResignWhenItLifts() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(Self.offeredByWhite),
                               poll: BoardRobot.onlineGame(["revision": 3, "stake": 2, "nextDoubler": "black"]))
        board.expectStatus("Waiting for Black. You doubled to 2.")
        board.reveal([board.resign])
        XCTAssertFalse(board.resign.isEnabled)
        // The finger rests on the paused Resign while Black's take arrives and Resign goes live under it.
        try Fingers.play([Fingers.Touch(point: Fingers.centre(of: board.resign), up: 5)])

        board.expectStatus("Your move. Black took 2.")
        XCTAssertTrue(board.resign.isEnabled)
        Thread.sleep(forTimeInterval: 1)
        XCTAssertFalse(board.confirmation.exists, "lifting the finger asked to resign")
        // A tap of its own acts at once.
        board.resign.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))
        try board.auditAccessibility()
    }

    @MainActor func testTheSecondTapOfADoubleTapOnKeepPlayingDoesNotSelectThePieceUnderIt() throws {
        let board = BoardRobot()
        try board.launchOnline(BoardRobot.onlineGame(["fen": "4k3/8/8/8/8/8/8/4K3 w - - 0 1",
                                                      "legalMoves": [["from": "e1", "to": "d1"]]]))
        board.expectStatus("Your move.")
        // Stacked, on a short phone, Resign lies below the first screen: both boards are scrolled to their end.
        let screen = StackedScreen(board)
        if screen.isShortPhone { screen.scrollToEnd() }
        // Squares aren't read while the confirmation is open over them, so the board's squares are measured first.
        let a8 = board.square("a8").frame, h1 = board.square("h1").frame
        board.resign.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))
        let keepPlaying = Fingers.centre(of: board.confirmation.buttons["Keep playing"])
        let file = Int((keepPlaying.x - a8.minX) / a8.width), rank = 7 - Int((keepPlaying.y - a8.minY) / a8.height)
        XCTAssertLessThan(keepPlaying.x, h1.maxX)
        let under = "\(Array("abcdefgh")[file])\(rank + 1)"
        try XCTSkipIf(rank == 0 || rank == 7, "Keep playing lies over a back rank")

        // The same screen with White's queen on the square under Keep playing.
        var ranks = ["4k3", "8", "8", "8", "8", "8", "8", "4K3"]
        ranks[7 - rank] = (file > 0 ? "\(file)" : "") + "Q" + (file < 7 ? "\(7 - file)" : "")
        try board.launchOnline(BoardRobot.onlineGame(["fen": ranks.joined(separator: "/") + " w - - 0 1",
                                                      "legalMoves": [["from": under, "to": "a1"]]]))
        board.expectSquare(under, "\(under), White queen")
        if screen.isShortPhone { screen.scrollToEnd() }
        XCTAssertEqual(board.square("a8").frame, a8, "the same place on the screen")
        board.resign.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))

        // A person's double-tap on Keep playing: the second tap lands on the queen once the confirmation has gone.
        try Fingers.tap(at: keepPlaying)
        try Fingers.tap(at: CGPoint(x: keepPlaying.x + 3, y: keepPlaying.y + 2))

        XCTAssertTrue(board.confirmation.waitForNonExistence(timeout: BoardRobot.settleTimeout))
        Thread.sleep(forTimeInterval: 1)
        board.expectValue(of: under, "")
        // A tap of its own selects at once.
        board.square(under).tap()
        board.expectValue(of: under, "Selected")
        try board.auditAccessibility()
    }

    /// The same double-tap while looking back: the second tap lands on the board under the confirmation, and doesn't
    /// take the board to the latest position (online-game#C82).
    @MainActor func testTheSecondTapOfADoubleTapOnKeepPlayingLeavesTheBoardLookingBack() throws {
        let board = BoardRobot()
        try board.launchOnline(OnlineMoveHistoryUITests.game())
        board.expectStatus("Your move.")
        let screen = StackedScreen(board)
        if screen.isShortPhone { screen.scrollToEnd() }
        board.previousMove.tap()
        board.expectSquare("f3", "f3, Empty")
        board.resign.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))
        let keepPlaying = Fingers.centre(of: board.confirmation.buttons["Keep playing"])

        try Fingers.tap(at: keepPlaying)
        try Fingers.tap(at: CGPoint(x: keepPlaying.x + 3, y: keepPlaying.y + 2))

        XCTAssertTrue(board.confirmation.waitForNonExistence(timeout: BoardRobot.settleTimeout))
        Thread.sleep(forTimeInterval: 1)
        board.expectArrows(previous: true, next: true)
        board.expectSquare("f3", "f3, Empty")
        // A tap of its own there goes back at once.
        try Fingers.tap(at: keepPlaying)
        board.expectArrows(previous: true, next: false)
        board.expectSquare("f3", "f3, White knight")
        board.expectSent([])
        try board.auditAccessibility()
    }
}
