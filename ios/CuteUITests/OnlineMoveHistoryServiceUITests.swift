import XCTest

/// Opt-in, against an isolated HTTPS service on a fresh database behind the draw checks' proxy (see
/// ios/ONLINE-CHECKPOINT.md, Online move history device checks): the real app as each colour of the Online move history
/// scenario.
final class OnlineMoveHistoryServiceUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    private static let offline = "Last confirmed position. Couldn’t confirm the latest game state."

    /// A capture, en passant, a promotion and castling, with the squares each position is known by.
    private struct Ply {
        let move: String
        let spoken: String
        let shows: [String]
    }
    private static let opening = [
        Ply(move: "e2e4", spoken: "White pawn, e2 to e4", shows: ["e4, White pawn", "e2, Empty"]),
        Ply(move: "g8f6", spoken: "Black knight, g8 to f6", shows: ["f6, Black knight", "g8, Empty"]),
        Ply(move: "e4e5", spoken: "White pawn, e4 to e5", shows: ["e5, White pawn", "e4, Empty"]),
        Ply(move: "d7d5", spoken: "Black pawn, d7 to d5", shows: ["d5, Black pawn", "d7, Empty"]),
        Ply(move: "e5d6", spoken: "White pawn, e5 to d6", shows: ["d6, White pawn", "d5, Empty", "e5, Empty"]),
        Ply(move: "e7e5", spoken: "Black pawn, e7 to e5", shows: ["e5, Black pawn", "e7, Empty"]),
        Ply(move: "d6c7", spoken: "White pawn, d6 to c7", shows: ["c7, White pawn", "d6, Empty"]),
        Ply(move: "f8d6", spoken: "Black bishop, f8 to d6", shows: ["d6, Black bishop", "f8, Empty"]),
        Ply(move: "c7b8", spoken: "White pawn, c7 to b8", shows: ["b8, White queen", "c7, Empty"]),
        Ply(move: "e8g8", spoken: "Black king, e8 to g8", shows: ["g8, Black king", "f8, Black rook", "e8, Empty", "h8, Empty"]),
    ]

    @MainActor func testRealServiceEachMoveIsMarkedAndSteppedThroughAsEachColour() async throws {
        let match = try await ServiceMatch(name: "real-moves")
        for own in ["White", "Black"] {
            try await lookBackThroughAGame(match, own: own)
            if own == "White" { try await match.nextGame() }
        }
    }

    @MainActor private func lookBackThroughAGame(_ match: ServiceMatch, own: String) async throws {
        let phone = match.phone, board = match.board, app = match.app, other = own == "White" ? "Black" : "White"
        match.open(as: own)
        phone.waitTurn("White", own: own)
        expectShown(board, ply: 0, "as \(own)")
        board.expectArrows(previous: false, next: false)

        // Every move is marked, whoever made it: the king's two squares for castling.
        for (index, ply) in Self.opening.enumerated() {
            let from = String(ply.move.prefix(2)), to = String(ply.move.suffix(2)), promotes = ply.move == "c7b8"
            if (index % 2 == 0) == (own == "White") {
                phone.move(from, to)
                if promotes {
                    board.expectArrows(previous: false, next: false)
                    app.descendants(matching: .any)["promotion"].buttons["Queen"].tap()
                }
            } else {
                try await match.act("move", as: other, ["from": from, "to": to].merging(promotes ? ["promotion": "queen"] : [:]) { $1 })
            }
            expectShown(board, ply: index + 1, "as \(own)")
            board.expectArrows(previous: true, next: false)
        }
        phone.capture("online-game-C82-real-castled-as-\(own)", to: self)

        // Quick taps to the opening position, each counted, then forward one at a time.
        let count = Self.opening.count
        try OnlineMoveHistoryUITests.tapQuickly(board.previousMove, times: count - 1)
        board.expectArrows(previous: true, next: true)
        expectShown(board, ply: 1, "stepped back as \(own)")
        board.previousMove.tap()
        board.expectArrows(previous: false, next: true)
        expectShown(board, ply: 0, "stepped back as \(own)")
        expectLastAnnounced(board, "Opening position.")
        for index in 1...count {
            board.nextMove.tap()
            expectShown(board, ply: index, "stepped forward as \(own)")
        }
        expectLastAnnounced(board, "\(Self.opening[count - 1].spoken). Latest position.")
        board.expectArrows(previous: true, next: false)

        // Looking back, a tap on a piece or on the cube only goes back, and the Clock runs on.
        let revision = try await match.current(own).revision
        for tapped in [board.square("d2"), board.square("d6"), board.cube] {
            board.previousMove.tap()
            expectShown(board, ply: count - 1, "as \(own)")
            tapped.tap()
            expectShown(board, ply: count, "as \(own)")
            board.expectLegalDestinations([])
        }
        board.previousMove.tap()
        let clock = board.clock("white").label
        try await Task.sleep(for: .seconds(2))
        XCTAssertNotEqual(board.clock("white").label, clock, "White's Clock runs on")
        try await match.expectRevision(revision, "Nothing sent")
        expectShown(board, ply: count - 1, "as \(own)")

        // In the background while looking back and missing a move: it opens on the latest position, with that move marked.
        if own == "Black" {
            XCUIDevice.shared.press(.home)
            try await match.play("d2d3")
            app.activate()
            phone.waitStatus("Your move.")
        } else {
            board.nextMove.tap()
            phone.move("d2", "d3")
            phone.waitStatus("Black to move.")
            board.previousMove.tap()
            XCUIDevice.shared.press(.home)
            try await match.play("a7a6")
            app.activate()
            phone.waitStatus("Your move.")
        }
        expectLastMove(board, own == "Black" ? "White pawn, d2 to d3" : "Black pawn, a7 to a6", "missed as \(own)")
        board.expectArrows(previous: true, next: false)

        // Relaunched while looking back, the same.
        board.previousMove.tap()
        match.open(as: own)
        phone.waitStatus("Your move.")
        expectLastMove(board, own == "Black" ? "White pawn, d2 to d3" : "Black pawn, a7 to a6", "relaunched as \(own)")

        // Your own move isn't the last one, and both arrows pause, until it's confirmed.
        let mine = own == "Black" ? ("a7", "a6", "Black pawn, a7 to a6") : ("a2", "a3", "White pawn, a2 to a3")
        let before = own == "Black" ? "White pawn, d2 to d3" : "Black pawn, a7 to a6"
        try await match.arm("lose", "move")
        phone.move(mine.0, mine.1)
        phone.waitStatus(containing: Self.offline)
        expectLastMove(board, before, "unconfirmed as \(own)")
        board.expectArrows(previous: false, next: false)
        phone.reveal(app.buttons["Retry"])
        app.buttons["Retry"].tap()
        phone.waitStatus("\(other) to move.")
        expectLastMove(board, mine.2, "confirmed as \(own)")
        let moved = try await match.current(own).revision

        // Offline both arrows work on the moves already on the phone, and the board stays where it is throughout.
        board.previousMove.tap()
        expectLastMove(board, before, "as \(own)")
        try await match.connect(false)
        phone.waitStatus(containing: Self.offline)
        expectLastMove(board, before, "offline as \(own)")
        board.previousMove.tap()
        board.nextMove.tap()
        board.nextMove.tap()
        board.expectArrows(previous: true, next: false)
        expectLastMove(board, mine.2, "offline as \(own)")
        board.previousMove.tap()
        phone.capture("online-game-C78-real-offline-as-\(own)", to: self)
        try await match.connect(true)
        phone.waitStatus("\(other) to move.")
        expectLastMove(board, before, "back online as \(own)")
        try await match.expectRevision(moved, "The move counts once")

        // Their draw offer, their move and your answer change everything but the board.
        try await match.act("offerDraw", as: other)
        phone.waitStatus("\(other) offered a draw. \(other) to move. Answer now, or wait for your move.")
        expectLastMove(board, before, "offered as \(own)")
        try await match.play(own == "Black" ? "h2h3" : "h7h6")
        phone.waitStatus("\(other) offered a draw. Your move. Or play on: a move or a double declines it.")
        expectLastMove(board, before, "their move as \(own)")
        phone.capture("3.16-real-draw-offer-while-looking-back-as-\(own)", to: self)
        phone.reveal(app.buttons["Decline draw"])
        app.buttons["Decline draw"].tap()
        phone.waitStatus("Your move.")
        expectLastMove(board, before, "declined as \(own)")

        // Keep playing goes back to the position shown. Resign ends the game, at the latest position, with only the arrows.
        phone.reveal(board.resign)
        board.resign.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))
        board.expectArrows(previous: false, next: false)
        board.keepPlaying()
        expectLastMove(board, before, "kept playing as \(own)")
        board.resign.tap()
        board.confirm()
        phone.waitStatus(containing: "Game over. \(other) wins 1 point. You resigned.")
        let last = own == "Black" ? "White pawn, h2 to h3" : "Black pawn, h7 to h6"
        expectLastMove(board, last, "finished as \(own)")
        board.expectNoGameActions()
        board.expectArrows(previous: true, next: false)
        board.previousMove.tap()
        expectLastMove(board, mine.2, "finished, looking back as \(own)")
        phone.capture("5.10-real-game-over-looking-back-as-\(own)", to: self)
        board.strip(other).tap()
        expectLastMove(board, last, "finished as \(own)")
        try board.auditAccessibility()
    }

    /// Everything that brings the board back by itself, then the next game's clean start.
    @MainActor func testRealServiceDoublesResultsAndLeavingBringTheBoardBack() async throws {
        let match = try await ServiceMatch(name: "real-arrivals")
        let phone = match.phone, board = match.board, app = match.app

        // Game 1, as White: a double, then their resignation.
        match.open(as: "White")
        try await match.play("e2e4")
        phone.waitStatus("Black to move.")
        board.previousMove.tap()
        board.expectSquare("e2", "e2, White pawn")
        try await match.act("offerDouble", as: "Black")
        phone.waitStatus("Black doubles to 2.")
        board.expectSquare("e4", "e4, White pawn")
        board.expectArrows(previous: false, next: false)
        phone.reveal(app.buttons["Take"])
        app.buttons["Take"].tap()
        phone.waitStatus("Black to move. You took 2.")
        board.previousMove.tap()
        board.expectSquare("e2", "e2, White pawn")
        try await match.act("resign", as: "Black")
        phone.waitStatus(containing: "Game over. You win 2 points. Black resigned.")
        board.expectSquare("e4", "e4, White pawn")
        board.expectNoGameActions()

        // Game 2, as Black: the next game starts with no moves and no mark, even from an earlier position. An automatic
        // double, then an accepted draw.
        match.open(as: "Black")
        phone.waitStatus(containing: "Game over. White wins 2 points.")
        try await match.nextGame()
        phone.waitStatus("Your move.")
        board.expectArrows(previous: false, next: false)
        XCTAssertFalse(board.summary.label.contains("Last move"), board.summary.label)
        match.open(as: "Black")
        try await match.play("e2e4 e7e5 g1f3 g8f6 f1c4 b8c6 d2d3 f8c5")
        phone.waitStatus("White to move.")
        expectLastMove(board, "Black bishop, f8 to c5", "before the automatic double")
        board.previousMove.tap()
        try await match.play("b1c3")
        phone.waitStatus("Your choice is private. Automatic double. If only one of you continues, they win 1 point.")
        expectLastMove(board, "White knight, b1 to c3", "the automatic double")
        board.expectArrows(previous: false, next: false)
        try await match.continueAutomatic()
        phone.waitStatus(containing: "Your move.")
        phone.reveal(app.buttons["Offer draw"])
        app.buttons["Offer draw"].tap()
        phone.waitStatus(containing: "You offered a draw.")
        board.expectArrows(previous: true, next: false)
        board.previousMove.tap()
        expectLastMove(board, "Black bishop, f8 to c5", "with your offer open")
        try await match.act("acceptDraw", as: "White")
        phone.waitStatus(containing: "Draw agreed.")
        expectLastMove(board, "White knight, b1 to c3", "the draw")
        board.expectNoGameActions()

        // Game 3, as White: they leave the match.
        try await match.nextGame()
        match.open(as: "White")
        try await match.play("e2e4 e7e5")
        phone.waitStatus("Your move.")
        expectLastMove(board, "Black pawn, e7 to e5", "before they leave")
        board.previousMove.tap()
        try await match.act("leaveMatch", as: "Black")
        phone.waitStatus("You won by concession.")
        expectLastMove(board, "Black pawn, e7 to e5", "they left")
        board.expectNoGameActions()
        board.expectArrows(previous: true, next: false)
        try board.auditAccessibility()
    }

    /// With Clocks of 20 seconds: a loss on time, your own and then theirs, brings the board back.
    @MainActor func testRealServiceALossOnTimeBringsTheBoardBackAsEachColour() async throws {
        try XCTSkipUnless(ProcessInfo.processInfo.environment["CUTE_SHORT_CLOCK"] == "1", "needs the short-clock service")
        let match = try await ServiceMatch(name: "real-loss-looking-back")
        for own in ["White", "Black"] {
            match.open(as: own)
            try await match.play("e2e4 e7e5")
            match.phone.waitStatus(own == "White" ? "Your move." : "White to move.")
            expectLastMove(match.board, "Black pawn, e7 to e5", "as \(own)")
            match.board.previousMove.tap()
            expectLastMove(match.board, "White pawn, e2 to e4", "as \(own)")
            match.phone.waitStatus(containing: "\(own == "White" ? "You" : "White") ran out of time.", timeout: 40)
            expectLastMove(match.board, "Black pawn, e7 to e5", "the loss as \(own)")
            match.board.expectNoGameActions()
            match.phone.capture("online-game-C81-real-loss-on-time-as-\(own)", to: self)
            try match.board.auditAccessibility()
            if own == "White" { try await match.nextGame() }
        }
    }

    // MARK: Reading the board

    /// The position after this many moves: its squares, its mark and its summary.
    @MainActor private func expectShown(_ board: BoardRobot, ply: Int, _ message: String,
                                        file: StaticString = #filePath, line: UInt = #line) {
        guard ply > 0 else {
            for start in ["e2, White pawn", "g8, Black knight", "d7, Black pawn", "b8, Black knight", "h8, Black rook"] {
                board.expectSquare(String(start.prefix(2)), start, file: file, line: line)
            }
            XCTAssertFalse(board.summary.label.contains("Last move"), "\(message): \(board.summary.label)", file: file, line: line)
            return
        }
        let made = Self.opening[ply - 1]
        for square in made.shows { board.expectSquare(String(square.prefix(2)), square, file: file, line: line) }
        expectLastMove(board, made.spoken, message, file: file, line: line)
        for square in [String(made.move.prefix(2)), String(made.move.suffix(2))] {
            let isDark = (Int(square.utf8.first!) - 96 + Int(String(square.last!))!) % 2 == 0
            // While looking back the locked board's wash is over them too.
            board.expectColour(of: board.square(square), at: OnlineMoveHistoryUITests.corner,
                               board.nextMove.isEnabled ? (isDark ? "#CDC9C0" : "#E3E1DA")
                                   : isDark ? OnlineMoveHistoryUITests.washedDark : OnlineMoveHistoryUITests.washedLight,
                               "\(square) after \(made.spoken), \(message)", rounding: 2, file: file, line: line)
        }
    }

    @MainActor private func expectLastAnnounced(_ board: BoardRobot, _ expected: String,
                                                file: StaticString = #filePath, line: UInt = #line) {
        let deadline = Date.now.addingTimeInterval(BoardRobot.settleTimeout)
        while board.announcements.last != expected, Date.now < deadline { Thread.sleep(forTimeInterval: 0.1) }
        XCTAssertEqual(board.announcements.last, expected, file: file, line: line)
    }

    @MainActor private func expectLastMove(_ board: BoardRobot, _ spoken: String, _ message: String,
                                           file: StaticString = #filePath, line: UInt = #line) {
        let expected = NSPredicate(format: "label ENDSWITH %@", "Last move: \(spoken).")
        let found = XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: expected, object: board.summary)], timeout: 12)
        XCTAssertEqual(found, .completed, "\(message): \(board.summary.label)", file: file, line: line)
    }
}
