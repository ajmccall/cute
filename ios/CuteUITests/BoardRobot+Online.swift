import XCTest

/// The online board, driven as a player does through the real screens, with a scripted service whose replies are the
/// contract's snapshots (server/contract/fixtures).
extension BoardRobot {
    /// The moves to the opening positions these scenarios start from, by their pieces.
    private static let openings = [
        "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR": "e2e4",
        "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR": "e2e4 e7e5",
        "rnbqkbnr/pppp1ppp/8/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R": "e2e4 e7e5 g1f3",
        "r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R": "e2e4 e7e5 g1f3 b8c6",
        "rnbqkbnr/ppp1pppp/8/1B1p4/4P3/8/PPPP1PPP/RNBQK1NR": "e2e4 d7d5 f1b5",
        "rnbqkbnr/ppp2ppp/3p4/1B2p3/4P3/2N5/PPPP1PPP/R1BQK1NR": "e2e4 e7e5 b1c3 d7d6 f1b5",
        "rnbqk1nr/pppp1ppp/4p3/8/1bPP4/8/PP2PPPP/RNBQKBNR": "d2d4 e7e6 c2c4 f8b4",
        "rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR": "f2f3 e7e5 g2g4 d8h4",
    ]

    /// The contract's playing snapshot as one seat reads it, with fields replaced. As the service has it, the Clock of
    /// the side to move runs once Black has moved, while play goes on, and the moves made lead to the position, except
    /// to a made-up position, which has none.
    static func onlineGame(seat: String = "white", _ overrides: [String: Any] = [:]) throws -> [String: Any] {
        let url = try XCTUnwrap(Bundle(for: OnlineFixtureBundle.self).url(forResource: "lookup-playing", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let response = try XCTUnwrap(fixture["response"] as? [String: Any])
        var game = try XCTUnwrap(response["game"] as? [String: Any])
        game["seat"] = seat
        for (key, value) in overrides { game[key] = value }
        if overrides["moveHistory"] == nil, let pieces = (game["fen"] as? String)?.prefix(while: { $0 != " " }),
           let moves = openings[String(pieces)] {
            game["moveHistory"] = history(moves)
        }
        if overrides["clocks"] == nil, let fen = game["fen"] as? String {
            let runs = game["state"] as? String == "playing" && !fen.hasPrefix("rnbqkbnr/pppppppp/")
            game["clocks"] = clocks(white: 600_000, black: 600_000, running: runs ? (fen.contains(" w ") ? "white" : "black") : nil)
        }
        return game
    }

    /// The Clocks as a snapshot carries them, in milliseconds.
    static func clocks(white: Int, black: Int, running: String?) -> [String: Any] {
        ["remainingMs": ["white": white, "black": black], "running": running.map { $0 as Any } ?? NSNull()]
    }

    /// The moves made in a game as a snapshot carries them, from moves such as "e2e4" or "b7a8knight".
    static func history(_ moves: String) -> [[String: Any]] {
        moves.split(separator: " ").map { move in
            let squares = ["from": String(move.prefix(2)), "to": String(move.dropFirst(2).prefix(2))]
            return move.count > 4 ? squares.merging(["promotion": String(move.dropFirst(4))]) { $1 } : squares
        }
    }

    /// A contract fixture's game, as its lookup or action reply carries it.
    static func onlineFixtureGame(_ name: String, _ overrides: [String: Any] = [:]) throws -> [String: Any] {
        let url = try XCTUnwrap(Bundle(for: OnlineFixtureBundle.self).url(forResource: name, withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let response = try XCTUnwrap(fixture["response"] as? [String: Any])
        var game = try XCTUnwrap(response["game"] as? [String: Any])
        for (key, value) in overrides { game[key] = value }
        return game
    }

    /// Launches on a held seat and resumes its board: `game` is what the service says on lookup, `action` the game an
    /// action commits, `actions` the game each kind of action commits, and `poll` what lookups say after the first few,
    /// or `polls` what each of them says in turn, a game or "offline". Returns once the board shows, or `opening`, what
    /// the match opens on instead.
    func launchOnline(_ game: [String: Any], action: [String: Any]? = nil, actions: [String: [String: Any]] = [:],
                      poll: [String: Any]? = nil, polls: [Any] = [], afterLookups: Int = 2, opening: XCUIElement? = nil,
                      environment: [String: String] = [:]) throws {
        app.terminate()
        var launch = ["CUTE_UITEST_GAME_FILE": gameFile, "CUTE_UITEST_HAPTICS_FILE": hapticsFile,
                      "CUTE_UITEST_ANNOUNCEMENTS_FILE": announcementsFile, "CUTE_UITEST_ONLINE_ACTIONS_FILE": actionsFile,
                      "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                      "CUTE_UITEST_ONLINE_POLL_AFTER_LOOKUPS": "\(afterLookups)",
                      "CUTE_UITEST_ONLINE_REPLY": try Self.json(["game": game])]
        if let action { launch["CUTE_UITEST_ONLINE_MOVE_REPLY"] = try Self.json(OnlineMatchUITests.accepted(action)) }
        if !actions.isEmpty {
            launch["CUTE_UITEST_ONLINE_ACTION_REPLIES"] = try Self.json(actions.mapValues(OnlineMatchUITests.accepted))
        }
        if let poll { launch["CUTE_UITEST_ONLINE_POLL_REPLY"] = try Self.json(["game": poll]) }
        if !polls.isEmpty {
            launch["CUTE_UITEST_ONLINE_POLL_REPLY"] = String(decoding: try JSONSerialization.data(withJSONObject: polls), as: UTF8.self)
        }
        app.launchEnvironment = launch.merging(environment) { $1 }
        app.launch()
        app.staticTexts["Online play"].tap()
        app.buttons["Resume online match"].tap()
        let opened = opening ?? app.staticTexts["status"]
        XCTAssertTrue(opened.waitForExistence(timeout: Self.settleTimeout), "the online board, or what it opens on")
    }

    /// The actions the scripted service has been sent in this scenario, such as "move e2 e4": waits for these, then
    /// checks for a while that there are no more.
    func expectSent(_ expected: [String], file: StaticString = #filePath, line: UInt = #line) {
        func sent() -> [String] {
            ((try? String(contentsOfFile: actionsFile, encoding: .utf8)) ?? "").split(separator: "\n").map(String.init)
        }
        let deadline = Date(timeIntervalSinceNow: Self.settleTimeout)
        while sent().count < expected.count, Date() < deadline { Thread.sleep(forTimeInterval: 0.1) }
        Thread.sleep(forTimeInterval: 0.5)
        XCTAssertEqual(sent(), expected, "actions sent", file: file, line: line)
    }

    /// The tag on a colour's strip: Not confirmed, or none.
    func tag(_ color: String) -> XCUIElement {
        app.staticTexts["tag-\(color.lowercased())"]
    }

    /// The Clock on a colour's strip.
    func clock(_ color: String) -> XCUIElement {
        app.staticTexts["clock-\(color.lowercased())"]
    }

    /// Both strips show a Clock and neither has a tag: the Clocks say whose turn it is (online-game#C39).
    func expectClocksAndNoTag(file: StaticString = #filePath, line: UInt = #line) {
        for side in ["white", "black"] {
            XCTAssertTrue(clock(side).exists, "\(side)'s Clock", file: file, line: line)
            XCTAssertFalse(tag(side).exists, "\(side)'s tag", file: file, line: line)
        }
    }

    var resign: XCUIElement { app.buttons["Resign"] }
    /// The connection chip at the end of the nav bar: Connected, Checking… or Offline.
    var connectionChip: XCUIElement { app.descendants(matching: .any)["connectionChip"] }
    var moreButton: XCUIElement { app.buttons["More"] }
    /// The board's one summary for screen readers.
    var summary: XCUIElement { app.descendants(matching: .any)["boardSummary"] }
    var previousMove: XCUIElement { app.buttons["Previous move"] }
    var nextMove: XCUIElement { app.buttons["Next move"] }

    /// A finished board has no game actions, only the arrows (online-game#C36).
    func expectNoGameActions(_ message: String = "", file: StaticString = #filePath, line: UInt = #line) {
        for action in ["Offer draw", "Resign", "More"] {
            XCTAssertFalse(app.buttons[action].exists, "\(message) \(action)", file: file, line: line)
        }
        XCTAssertTrue(previousMove.exists && nextMove.exists, "\(message) the arrows", file: file, line: line)
    }

    /// Which arrows are live now, and so whether the board is at the opening, between, or at the latest position.
    func expectArrows(previous: Bool, next: Bool, file: StaticString = #filePath, line: UInt = #line) {
        let live = NSPredicate { _, _ in self.previousMove.isEnabled == previous && self.nextMove.isEnabled == next }
        let settled = XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: live, object: nil)], timeout: Self.settleTimeout)
        XCTAssertEqual(settled, .completed, "Previous move \(previousMove.isEnabled), Next move \(nextMove.isEnabled)",
                       file: file, line: line)
    }

    private static func json(_ object: [String: Any]) throws -> String {
        String(decoding: try JSONSerialization.data(withJSONObject: object), as: UTF8.self)
    }
}

private final class OnlineFixtureBundle: NSObject {}
