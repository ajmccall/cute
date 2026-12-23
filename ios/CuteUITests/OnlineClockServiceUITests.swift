import XCTest

/// Opt-in, against an isolated HTTPS service on a fresh database behind a proxy that can cut this phone off, or lose or
/// hold its next action (see ios/ONLINE-CHECKPOINT.md, Online clock device checks): the real app in both roles of the
/// Online clocks scenario. Each check says how long the service's Clocks must be.
final class OnlineClockServiceUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    private static let offline = "Last confirmed position. Couldn’t confirm the latest game state."

    /// Clocks of 600 seconds, as in play: they start, switch and stop as the rules say, as each colour.
    @MainActor func testRealServiceClocksStartSwitchAndStopInBothRoles() async throws {
        let match = try await ServiceMatch(name: "real-clocks", inputs: "CUTE_CLOCK")
        let phone = match.phone, board = match.board, app = match.app
        let full = "10 minutes left"

        // Game 1: neither runs until both first moves, and only White's phone says nothing about Clocks.
        match.open(as: "White")
        phone.waitStatus("Your move.")
        await expectStill(board, white: "Your clock, \(full)", black: "Black's clock, \(full)")
        phone.move("e2", "e4")
        phone.waitStatus("Black to move.")
        await expectStill(board, white: "Your clock, \(full)", black: "Black's clock, \(full)")
        match.open(as: "Black")
        phone.waitStatus("Your move. Clocks start after your first move.")
        await expectStill(board, white: "White's clock, \(full)", black: "Your clock, \(full)")
        phone.capture("online-game-C65-real-first-moves", to: self)
        phone.move("e7", "e5")
        phone.waitStatus("White to move.")
        await expectRunning(board, "white")
        XCTAssertEqual(board.clock("black").label, "Your clock, \(full)")
        phone.capture("online-game-C64-real-their-clock-runs", to: self)
        try await match.play("g1f3")
        phone.waitStatus("Your move.")
        await expectRunning(board, "black")
        phone.capture("online-game-C64-real-your-clock-runs", to: self)
        phone.launch(as: match.player("Black"))
        XCTAssertTrue(app.staticTexts["Your move, and your clock is running."].waitForExistence(timeout: 12))
        phone.capture("online-game-C67-real-resume", to: self)
        phone.resume()

        // A double stops both, and a take has the same Clock run on from the time it had.
        board.doubleTapCube()
        phone.waitStatus("Waiting for White. You doubled to 2.")
        let doubled = try await match.current("Black").clocks
        XCTAssertNil(doubled.running)
        await expectStill(board, white: board.clock("white").label, black: board.clock("black").label)
        phone.capture("online-game-C66-real-stopped-by-your-double", to: self)
        try await match.act("take", as: "White")
        phone.waitStatus("Your move. White took 2.")
        try await expectRunsOn(match, "black", from: doubled)
        await expectRunning(board, "black")

        // A draw offer stops nothing, before and after the offerer moves, and declining changes neither Clock.
        phone.reveal(app.buttons["Offer draw"])
        app.buttons["Offer draw"].tap()
        phone.waitStatus("Your move. You offered a draw. It stands until White answers or moves.")
        await expectRunning(board, "black")
        phone.move("b8", "c6")
        phone.waitStatus("White to move. You offered a draw. If White moves instead, that declines it.")
        await expectRunning(board, "white")
        match.open(as: "White")
        phone.waitStatus("Black offered a draw. Your move. Or play on: a move or a double declines it.")
        await expectRunning(board, "white")
        phone.capture("online-game-C66-real-your-clock-runs-with-their-offer-open", to: self)
        let offered = try await match.current("White").clocks
        phone.reveal(app.buttons["Decline draw"])
        app.buttons["Decline draw"].tap()
        phone.waitStatus("Your move.")
        try await expectRunsOn(match, "white", from: offered)
        await expectRunning(board, "white")
        try await match.act("resign", as: "Black")
        phone.waitStatus(containing: "Game over. You win 2 points. Black resigned.")

        // Game 2 starts afresh. The opponent's double, then an automatic double, stop both on this phone too.
        try await match.nextGame()
        match.open(as: "White")
        phone.waitStatus("Your move.")
        await expectStill(board, white: "Your clock, \(full)", black: "Black's clock, \(full)")
        try await match.play("e2e4 e7e5 g1f3")
        phone.waitStatus("Black to move.")
        try await match.act("offerDouble", as: "Black")
        phone.waitStatus("Black doubles to 2.")
        let offeredDouble = try await match.current("White").clocks
        await expectStill(board, white: board.clock("white").label, black: board.clock("black").label)
        phone.capture("online-game-C66-real-stopped-by-their-double", to: self)
        phone.reveal(app.buttons["Take"])
        app.buttons["Take"].tap()
        phone.waitStatus("Black to move. You took 2.")
        try await expectRunsOn(match, "black", from: offeredDouble)
        try await match.play("g8f6 f1c4 b8c6 d2d3 f8c5 b1c3")
        phone.waitStatus(containing: "Your choice is private. Automatic double.")
        let stopped = try await match.current("White").clocks
        XCTAssertNil(stopped.running)
        await expectStill(board, white: board.clock("white").label, black: board.clock("black").label)
        phone.capture("online-game-C66-real-stopped-by-an-automatic-double", to: self)
        try await match.continueAutomatic()
        phone.waitStatus("Black to move. Both continued.")
        try await expectRunsOn(match, "black", from: stopped)
        await expectRunning(board, "black")

        // At the largest text size.
        match.open(as: "Black", largest: true)
        phone.waitStatus("Your move. Both continued.")
        await expectRunning(board, "black")
        phone.capture("online-game-C71-real-largest", to: self)
        try board.auditAccessibility()
    }

    /// Clocks of 30 seconds, with this phone on the board, in the background and offline as one runs out, as each colour,
    /// and with a draw offer open from each side.
    @MainActor func testRealServiceALossOnTimeOnTheBoardInTheBackgroundAndOffline() async throws {
        let match = try await ServiceMatch(name: "real-loss", inputs: "CUTE_CLOCK")
        let phone = match.phone, board = match.board, app = match.app
        var score = ["Ada": 0, "Grace": 0]
        /// One award of one point, no draw message and that Clock at 0:00, on this phone and then on the other.
        func expectLoss(of loser: String, seenBy side: String, file: StaticString = #filePath, line: UInt = #line) async throws {
            let winner = loser == "White" ? "Black" : "White"
            for viewer in [side, side == "White" ? "Black" : "White"] {
                if viewer != side { match.open(as: viewer) }
                phone.waitStatus("Game over. \(viewer == winner ? "You win" : "\(winner) wins") 1 point. "
                    + "\(viewer == loser ? "You" : loser) ran out of time. \(match.readiness(first: viewer == "White" ? "Black" : "White"))",
                                 timeout: 45, file: file, line: line)
                board.expectLabel(of: board.clock(loser), "\(viewer == loser ? "Your" : "\(loser)'s") clock, 0 seconds left",
                                  "the Clock that ran out", file: file, line: line)
                board.expectClocksAndNoTag(file: file, line: line)
                XCTAssertFalse(board.announcements.contains { $0.contains("Draw declined") }, file: file, line: line)
                phone.capture("online-game-C68-real-\(loser)-ran-out-seen-by-\(viewer)-\(score.values.reduce(0, +))", to: self)
            }
            score[match.player(winner).name, default: 0] += 2
            try await match.expectScore(white: score[match.player("White").name]!, black: score[match.player("Black").name]!,
                                        file: file, line: line)
        }

        // Game 1: Black's, with Black's phone on the board.
        match.open(as: "Black")
        try await match.play("e2e4 e7e5 g1f3")
        phone.waitStatus("Your move.")
        try await expectLoss(of: "Black", seenBy: "Black")

        // Game 2: White's, with White's phone on the board and White's own draw offer open.
        try await match.nextGame()
        match.open(as: "White")
        try await match.play("e2e4 e7e5")
        phone.waitStatus("Your move.")
        phone.reveal(app.buttons["Offer draw"])
        app.buttons["Offer draw"].tap()
        phone.waitStatus("Your move. You offered a draw. It stands until Black answers or moves.")
        try await expectLoss(of: "White", seenBy: "White")

        // Game 3: Black's, in the background, with White's draw offer open.
        try await match.nextGame()
        match.open(as: "Black")
        try await match.play("e2e4 e7e5")
        try await match.act("offerDraw", as: "White")
        try await match.play("g1f3")
        phone.waitStatus("White offered a draw. Your move. Or play on: a move or a double declines it.")
        XCUIDevice.shared.press(.home)
        try await Task.sleep(for: .seconds(33))
        app.activate()
        try await expectLoss(of: "Black", seenBy: "Black")

        // Game 4: White's, offline. This phone counts on to 0:00 and shows no result until it is back.
        try await match.nextGame()
        match.open(as: "White")
        try await match.play("e2e4 e7e5")
        phone.waitStatus("Your move.")
        try await match.connect(false)
        phone.waitStatus("\(Self.offline) Your clock is still running.")
        await expectRunning(board, "white")
        phone.capture("online-game-C67-real-offline", to: self)
        phone.waitStatus("\(Self.offline) The result comes when you reconnect.", timeout: 40)
        XCTAssertEqual(board.clock("white").label, "Your clock, 0 seconds left")
        try await Task.sleep(for: .seconds(3))
        phone.waitStatus("\(Self.offline) The result comes when you reconnect.")
        phone.capture("online-game-C67-real-offline-at-zero", to: self)
        try await match.connect(true)
        try await expectLoss(of: "White", seenBy: "White")

        // Game 5: White's again, on the opponent's phone, which is offline as it runs out.
        try await match.nextGame()
        match.open(as: "Black")
        try await match.play("e2e4 e7e5")
        phone.waitStatus("White to move.")
        try await match.connect(false)
        phone.waitStatus(Self.offline)
        phone.waitStatus("\(Self.offline) The result comes when you reconnect.", timeout: 40)
        try await match.connect(true)
        try await expectLoss(of: "White", seenBy: "Black")

        // The next game starts afresh, on the board as it is: White's phone was open last, and is now Black's.
        try await match.nextGame()
        phone.waitStatus("White to move.")
        await expectStill(board, white: "White's clock, 30 seconds left", black: "Your clock, 30 seconds left")
    }

    /// Clocks of 20 seconds: what this phone sends just before zero and the service gets after it isn't applied, from
    /// either Player, and shows as the loss and not a rejected action.
    @MainActor func testRealServiceWhatArrivesAfterZeroIsNotApplied() async throws {
        let match = try await ServiceMatch(name: "real-late", inputs: "CUTE_CLOCK")
        let phone = match.phone, board = match.board, app = match.app
        var lost = ["Ada": 0, "Grace": 0]
        /// Taps once this Clock is nearly out, with the action held on its way until after zero.
        func late(_ kind: String, on clock: String, then tap: () -> Void) async throws {
            try await match.arm("hold", kind)
            var left = 60
            while left > 6 {
                left = Int(board.clock(clock).label.split(separator: " ").first { Int($0) != nil } ?? "") ?? 0
            }
            tap()
            phone.waitStatus("Checking your action…", timeout: 3)
        }
        func expectLoss(of loser: String, own: String, position: String, _ occupant: String,
                        file: StaticString = #filePath, line: UInt = #line) async throws {
            let winner = loser == "White" ? "Black" : "White"
            phone.waitStatus("Game over. \(own == winner ? "You win" : "\(winner) wins") 1 point. "
                + "\(own == loser ? "You" : loser) ran out of time. \(match.readiness(first: own == "White" ? "Black" : "White"))",
                             timeout: 30, file: file, line: line)
            board.expectSquare(position, "\(position), \(occupant)", file: file, line: line)
            XCTAssertFalse(board.announcements.contains { $0.contains("Action not applied") }, file: file, line: line)
            lost[match.player(loser).name, default: 0] += 2
            try await match.expectScore(white: lost[match.player("Black").name]!, black: lost[match.player("White").name]!,
                                        file: file, line: line)
        }

        // Game 1: a move.
        match.open(as: "White")
        try await match.play("e2e4 e7e5")
        phone.waitStatus("Your move.")
        phone.tapSquare("g1")
        try await late("move", on: "white") { board.square("f3").tap() }
        try await expectLoss(of: "White", own: "White", position: "f3", "Empty")
        phone.capture("online-game-C69-real-late-move", to: self)

        // Game 2: a double.
        try await match.nextGame()
        match.open(as: "Black")
        try await match.play("e2e4 e7e5 g1f3")
        phone.waitStatus("Your move.")
        try await late("offerDouble", on: "black") { board.doubleTapCube() }
        try await expectLoss(of: "Black", own: "Black", position: "f3", "White knight")
        let doubled = try await match.current("Black")
        XCTAssertEqual(doubled.stake, 1)

        // Game 3: a resignation from the Player whose Clock isn't running.
        try await match.nextGame()
        match.open(as: "Black")
        try await match.play("e2e4 e7e5")
        phone.waitStatus("White to move.")
        phone.reveal(board.resign)
        board.resign.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: 3))
        let resign = board.confirmation.buttons["Resign"]
        try await late("resign", on: "white") { resign.tap() }
        try await expectLoss(of: "White", own: "Black", position: "e5", "Black pawn")
        phone.capture("online-game-C69-real-late-resignation", to: self)

        // Game 4: accepting a draw, on your own Clock.
        try await match.nextGame()
        match.open(as: "Black")
        try await match.play("e2e4 e7e5")
        try await match.act("offerDraw", as: "White")
        try await match.play("g1f3")
        phone.waitStatus("White offered a draw. Your move. Or play on: a move or a double declines it.")
        phone.reveal(app.buttons["Accept draw"])
        try await late("acceptDraw", on: "black") { app.buttons["Accept draw"].tap() }
        try await expectLoss(of: "Black", own: "Black", position: "f3", "White knight")
        phone.capture("online-game-C69-real-late-acceptance", to: self)

        // Game 5: the other Player's late move, double, resignation and draw offer, made for the board before zero.
        try await match.nextGame()
        match.open(as: "Black")
        try await match.play("e2e4 e7e5")
        phone.waitStatus("White to move.")
        let before = try await match.current("White")
        try await expectLoss(of: "White", own: "Black", position: "e4", "White pawn")
        let move = try await match.status(of: "move", as: "White", for: before, ["from": "g1", "to": "f3"])
        let double = try await match.status(of: "offerDouble", as: "White", for: before)
        let offer = try await match.status(of: "offerDraw", as: "White", for: before)
        let resignation = try await match.status(of: "resign", as: "White", for: before)
        XCTAssertEqual([move, double, offer, resignation], [409, 409, 409, 422])
        let after = try await match.current("White")
        XCTAssertEqual(after.result?.reason, "outOfTime")
        XCTAssertEqual(after.clocks.remainingMs["white"], 0)

        // Game 6: the reply to an accepted offer is lost, the service restarts, and time runs out before Retry sends the
        // same offer again: one award, and no time added.
        try await match.nextGame()
        match.open(as: "White")
        try await match.play("e2e4 e7e5")
        phone.waitStatus("Your move.")
        phone.reveal(app.buttons["Offer draw"])
        try await match.arm("lose", "offerDraw")
        app.buttons["Offer draw"].tap()
        phone.waitStatus("\(Self.offline) Your clock is still running.")
        phone.waitStatus("\(Self.offline) The result comes when you reconnect.", timeout: 30)
        try await Task.sleep(for: .seconds(1))
        phone.reveal(app.buttons["Retry"])
        app.buttons["Retry"].tap()
        try await expectLoss(of: "White", own: "White", position: "e4", "White pawn")
        let recovered = try await match.current("White")
        XCTAssertEqual(recovered.clocks.remainingMs["white"], 0)
        XCTAssertGreaterThan(try XCTUnwrap(recovered.clocks.remainingMs["black"]), 17_000)
        phone.capture("online-game-C70-real-lost-reply-around-zero", to: self)
    }

    /// Clocks of 75 seconds: your own reaching 1:00 is announced once, and the opponent's isn't.
    @MainActor func testRealServiceOneMinuteLeftIsAnnouncedOnceForYourOwnClockOnly() async throws {
        let match = try await ServiceMatch(name: "real-minute", inputs: "CUTE_CLOCK")
        let phone = match.phone, board = match.board
        match.open(as: "Black")
        try await match.play("e2e4 e7e5")
        phone.waitStatus("White to move.")
        board.expectLabel(of: board.clock("white"), "White's clock, 1 minute 5 seconds left", "White's Clock", within: 20)
        try await Task.sleep(for: .seconds(8))
        XCTAssertFalse(board.announcements.contains { $0.contains("minute") }, "\(board.announcements)")
        try await match.play("g1f3")
        phone.waitStatus("Your move.")
        board.expectLabel(of: board.clock("black"), "Your clock, 57 seconds left", "your Clock", within: 30)
        board.expectAnnouncedOnce("1 minute left on your clock.")
        XCTAssertFalse(board.announcements.contains { $0.contains("seconds") }, "\(board.announcements)")
    }

    // MARK: Reading the Clocks

    /// Neither Clock changes for three seconds, longer than the board's own refresh.
    @MainActor private func expectStill(_ board: BoardRobot, white: String, black: String,
                                        file: StaticString = #filePath, line: UInt = #line) async {
        for _ in 0..<2 {
            XCTAssertEqual(board.clock("white").label, white, file: file, line: line)
            XCTAssertEqual(board.clock("black").label, black, file: file, line: line)
            try? await Task.sleep(for: .seconds(3))
        }
    }

    /// Only this side's Clock counts down.
    @MainActor private func expectRunning(_ board: BoardRobot, _ side: String,
                                          file: StaticString = #filePath, line: UInt = #line) async {
        let other = side == "white" ? "black" : "white"
        let before = board.clock(side).label, still = board.clock(other).label
        try? await Task.sleep(for: .seconds(2.5))
        XCTAssertNotEqual(board.clock(side).label, before, "\(side)'s Clock runs", file: file, line: line)
        XCTAssertEqual(board.clock(other).label, still, "\(other)'s Clock doesn't", file: file, line: line)
    }

    /// The service has this side's Clock running on from the time it had, and the other's unchanged.
    @MainActor private func expectRunsOn(_ match: ServiceMatch, _ side: String, from before: ServicePeer.Game.Clocks,
                                         file: StaticString = #filePath, line: UInt = #line) async throws {
        let now = try await match.current("White").clocks
        let other = side == "white" ? "black" : "white"
        XCTAssertEqual(now.running, side, file: file, line: line)
        XCTAssertEqual(now.remainingMs[other], before.remainingMs[other], file: file, line: line)
        XCTAssertLessThan(now.remainingMs[side]!, before.remainingMs[side]!, file: file, line: line)
        XCTAssertGreaterThan(now.remainingMs[side]!, before.remainingMs[side]! - 15_000, file: file, line: line)
    }
}
