import XCTest

/// The screens that look back through a game's moves, as the design draws them (docs/design, screens 2.1, 2.8 to 2.10,
/// 3.16, 5.9, 5.10, 7.8, 8.3 and 9.7), in each image's own position and from Black's phone. Each is captured under its
/// image's name, for comparing by eye.
final class OnlineMoveHistoryScreensUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    @MainActor private static func clocks(_ white: Int, _ black: Int, running: String?) -> [String: Any] {
        BoardRobot.clocks(white: white * 1000, black: black * 1000, running: running)
    }

    /// The arrows step back this many moves, and the screen is captured as it then is.
    @MainActor private func capture(_ name: String, _ game: [String: Any], status: String, back: Int, polls: [Any] = [],
                                    previous: Bool = true, place: inout CGRect?) throws {
        let board = BoardRobot()
        try board.launchOnline(game, polls: polls)
        board.expectStatus(status)
        for _ in 0..<back { board.previousMove.tap() }
        board.expectArrows(previous: previous, next: back > 0)
        StackedScreen(board).scrollToTop()
        board.attachScreenshot(named: name, to: self)
        XCTAssertEqual(board.boardFrame, place ?? board.boardFrame, "\(name): the board moved")
        place = board.boardFrame
        expectTheRow(board, name)
        try board.auditAccessibility()
    }

    /// The arrows are a joined pair of 44s at the right end of the actions row, in the same place on every screen.
    @MainActor private func expectTheRow(_ board: BoardRobot, _ name: String) {
        let window = board.app.windows.firstMatch.frame
        let previous = board.previousMove.frame, next = board.nextMove.frame
        XCTAssertEqual(next.maxX, window.maxX - 12, accuracy: 0.5, name)
        XCTAssertEqual(previous.maxX, next.minX, accuracy: 0.5, name)
        for arrow in [previous, next] {
            XCTAssertEqual(arrow.width, 44, accuracy: 0.5, name)
            XCTAssertEqual(arrow.height, 44, accuracy: 0.5, name)
        }
        guard board.moreButton.exists else { return }
        let offer = board.app.buttons["Offer draw"].frame, resign = board.resign.frame, more = board.moreButton.frame
        XCTAssertEqual(more.width, 52, accuracy: 0.5, name)
        XCTAssertEqual(previous.minX - more.maxX, 8, accuracy: 0.5, name)
        XCTAssertEqual(offer.width / resign.width, 1.5, accuracy: 0.02, name)
        XCTAssertEqual(offer.minX, 12, accuracy: 0.5, name)
        XCTAssertTrue([offer, resign, more, previous].allSatisfy { $0.minY == next.minY }, name)
    }

    @MainActor func testEveryScreenThatLooksBackIsAsItsImageAndNothingMoves() throws {
        let yours = try OnlineMoveHistoryUITests.game(["clocks": Self.clocks(365, 523, running: "black")])
        var place: CGRect?
        try capture("2.1-your-move", yours, status: "Your move.", back: 0, place: &place)
        try capture("2.8-looking-back", yours, status: "Your move.", back: 1, place: &place)
        try capture("2.9-back-at-the-opening-position", yours, status: "Your move.", back: 3, previous: false, place: &place)
        try capture("2.10-looking-back-on-their-move",
                    OnlineMoveHistoryUITests.theirMove(["clocks": Self.clocks(366, 510, running: "white")]),
                    status: "White to move.", back: 1, place: &place)
        try capture("3.16-draw-offer-while-looking-back", yours.merging(["offerDrawAvailable": false, "pendingDraw": [
            "offerId": "00000000-0000-4000-8000-000000000501", "offerer": "white", "responder": "black"]]) { $1 },
                    status: "White offered a draw. Your move. Or play on: a move or a double declines it.", back: 1, place: &place)
        try capture("5.9-offline-looking-back", yours.merging(["clocks": Self.clocks(365, 495, running: "black")]) { $1 },
                    status: "Last confirmed position. Couldn’t confirm the latest game state. Your clock is still running.",
                    back: 1, polls: ["offline"], place: &place)
        let over = try betweenGames(OnlineMoveHistoryUITests.game([
            "fen": "rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3", "inCheck": true,
            "legalMoves": [[String: String]](), "offerDrawAvailable": false, "clocks": Self.clocks(495, 542, running: nil),
            "result": ["winner": "black", "reason": "checkmate", "awardHalfPoints": ["white": 0, "black": 8]] as [String: Any],
        ]), award: ["white": 22, "black": 26])
        let result = "Game over. You win 4 points. Checkmate. Ada not ready, Grace not ready."
        try capture("8.3-game-over-match-goes-on", over, status: result, back: 0, place: &place)
        try capture("5.10-game-over-looking-back", over, status: result, back: 1, place: &place)
    }

    /// 7.8, at the largest accessibility text size: the arrows are a row of their own, first under your strip, two
    /// halves as tall as the game actions under them.
    @MainActor func testAtTheLargestTextTheArrowsAreARowOfTheirOwnUnderYourStrip() throws {
        let board = BoardRobot()
        board.app.launchArguments = StackedLayoutUITests.largestText
        let game = try OnlineMoveHistoryUITests.game(["clocks": Self.clocks(365, 523, running: "black")])
        try board.launchOnline(game)
        board.expectStatus("Your move.")
        let frame = board.boardFrame
        board.reveal([board.previousMove])
        let previous = board.previousMove.frame, next = board.nextMove.frame, offer = board.app.buttons["Offer draw"].frame
        XCTAssertEqual(previous.width, next.width, accuracy: 0.5)
        XCTAssertEqual(previous.minX, offer.minX, accuracy: 0.5)
        XCTAssertEqual(next.maxX, offer.maxX, accuracy: 0.5)
        XCTAssertEqual(previous.height, offer.height, accuracy: 0.5)
        XCTAssertEqual(offer.minY - previous.maxY, 8, accuracy: 0.5)
        XCTAssertGreaterThanOrEqual(previous.minY, board.clock("black").frame.maxY)
        board.previousMove.tap()
        board.expectArrows(previous: true, next: true)
        board.attachScreenshot(named: "7.8-looking-back-actions", to: self)
        StackedScreen(board).scrollToTop()
        XCTAssertEqual(board.boardFrame, frame)
        board.attachScreenshot(named: "7.8-looking-back-first-screen", to: self)
        board.reveal([board.app.staticTexts["status"]])
        board.attachScreenshot(named: "7.8-looking-back-headline", to: self)
        // The audit steps through the text sizes, which takes the page back to its top. Starting there keeps every
        // text where the audit measured it.
        StackedScreen(board).scrollToTop()
        try board.auditAccessibility()
    }

    /// 9.7, on a 375 × 667 phone: the arrows share the actions row.
    @MainActor func testOnAShortPhoneTheArrowsShareTheActionsRow() throws {
        let board = BoardRobot()
        try board.launchOnline(OnlineMoveHistoryUITests.game(["clocks": Self.clocks(365, 523, running: "black")]))
        try XCTSkipUnless(StackedScreen(board).isShortPhone, "needs a 375 × 667 phone, such as the iPhone SE")
        board.expectStatus("Your move.")
        let frame = board.boardFrame
        board.previousMove.tap()
        board.expectArrows(previous: true, next: true)
        expectTheRow(board, "9.7")
        XCTAssertEqual(board.boardFrame, frame)
        board.attachScreenshot(named: "9.7-small-phone-looking-back", to: self)
        try board.auditAccessibility()
    }

    /// At every ordinary text size the arrows share the row, never narrower or cut off, and no label is cut off.
    @MainActor func testAtTheLargestOrdinaryTextTheArrowsStillShareTheRow() throws {
        let board = BoardRobot()
        board.app.launchArguments = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryXXXL"]
        try board.launchOnline(OnlineMoveHistoryUITests.game())
        board.expectStatus("Your move.")
        let previous = board.previousMove.frame, next = board.nextMove.frame, more = board.moreButton.frame
        XCTAssertEqual(previous.width, 44, accuracy: 0.5)
        XCTAssertEqual(next.width, 44, accuracy: 0.5)
        XCTAssertEqual(next.maxX, board.app.windows.firstMatch.frame.maxX - 12, accuracy: 0.5)
        XCTAssertTrue([board.app.buttons["Offer draw"].frame, board.resign.frame, more, next].allSatisfy {
            $0.minY == previous.minY && $0.height == previous.height
        })
        board.attachScreenshot(named: "largest-ordinary-text-actions-row", to: self)
        try board.auditAccessibility()
    }
}
