import XCTest

/// The online board, driven as a player does through the real screens, with a scripted service whose replies are the
/// contract's snapshots (server/contract/fixtures).
extension BoardRobot {
    /// The contract's playing snapshot as one seat reads it, with fields replaced. As the service has it, the Clock of
    /// the side to move runs once Black has moved, while play goes on. The Clocks never say the same: on a short phone
    /// the accessibility audit scrolls back to a Clock left partly off the screen, which it finds by what it says.
    static func onlineGame(seat: String = "white", _ overrides: [String: Any] = [:]) throws -> [String: Any] {
        let url = try XCTUnwrap(Bundle(for: OnlineFixtureBundle.self).url(forResource: "lookup-playing", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let response = try XCTUnwrap(fixture["response"] as? [String: Any])
        var game = try XCTUnwrap(response["game"] as? [String: Any])
        game["seat"] = seat
        for (key, value) in overrides { game[key] = value }
        if overrides["clocks"] == nil, let fen = game["fen"] as? String {
            let runs = game["state"] as? String == "playing" && !fen.hasPrefix("rnbqkbnr/pppppppp/")
            game["clocks"] = clocks(white: 600_000, black: 540_000, running: runs ? (fen.contains(" w ") ? "white" : "black") : nil)
        }
        return game
    }

    /// The Clocks as a snapshot carries them, in milliseconds.
    static func clocks(white: Int, black: Int, running: String?) -> [String: Any] {
        ["remainingMs": ["white": white, "black": black], "running": running.map { $0 as Any } ?? NSNull()]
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
    /// or `polls` what each of them says in turn, a game or "offline".
    func launchOnline(_ game: [String: Any], action: [String: Any]? = nil, actions: [String: [String: Any]] = [:],
                      poll: [String: Any]? = nil, polls: [Any] = [], afterLookups: Int = 2, environment: [String: String] = [:]) throws {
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
        XCTAssertTrue(app.staticTexts["status"].waitForExistence(timeout: Self.settleTimeout), "the online board")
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

    private static func json(_ object: [String: Any]) throws -> String {
        String(decoding: try JSONSerialization.data(withJSONObject: object), as: UTF8.self)
    }
}

private final class OnlineFixtureBundle: NSObject {}
