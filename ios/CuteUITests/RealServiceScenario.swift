import XCTest

/// A disposable, confirmed test Player on a real service.
struct ServicePlayer {
    let name: String
    let token: String
}

/// The other Player uses the public HTTPS contract; the app uses its ordinary network transport.
@MainActor struct ServicePeer {
    struct Game: Decodable, Equatable {
        struct Match: Decodable, Equatable {
            struct Result: Decodable, Equatable {
                let winner: String?
                let reason: String
            }
            let id: String
            let target: Int
            let scoreHalfPoints: [String: Int]
            let result: Result?
        }
        struct Draw: Decodable, Equatable { let offerId: String; let offerer: String; let responder: String }
        struct PendingAutomatic: Decodable, Equatable {
            let decisionId: String
            let currentStake: Int
            let proposedStake: Int
            let yourAnswer: String?
        }
        struct Result: Decodable, Equatable {
            let winner: String?
            let reason: String
            let awardHalfPoints: [String: Int]
        }
        struct Clocks: Decodable, Equatable { let remainingMs: [String: Int]; let running: String? }
        let id: String
        let revision: Int
        let seat: String
        let state: String
        let fen: String?
        let stake: Int
        let offerDrawAvailable: Bool
        let pendingDraw: Draw?
        let drawDeclined: Bool
        let pendingAutomatic: PendingAutomatic?
        let result: Result?
        let clocks: Clocks
        let match: Match
    }
    private struct Envelope: Decodable { let game: Game }
    let endpoint: URL

    func join(_ player: ServicePlayer, target: Int = 15) async throws -> Game {
        try await request("v1/me/joins", as: player, body: ["joinId": UUID().uuidString, "target": target])
    }

    func current(_ player: ServicePlayer) async throws -> Game {
        try await request("v1/me/game", as: player)
    }

    func act(_ kind: String, as player: ServicePlayer, fields: [String: String] = [:]) async throws -> Game {
        try await request("v1/me/game/actions", as: player, body: action(kind, for: current(player), fields: fields))
    }

    /// The service's status for an action made for `game`, an earlier reply.
    func status(of kind: String, as player: ServicePlayer, for game: Game, fields: [String: String] = [:]) async throws -> Int {
        try await reply("v1/me/game/actions", as: player, body: action(kind, for: game, fields: fields)).status
    }

    private func action(_ kind: String, for game: Game, fields: [String: String]) -> [String: Any] {
        var body = fields as [String: Any]
        body["kind"] = kind
        body["actionId"] = UUID().uuidString
        body["gameId"] = game.id
        body["expectedRevision"] = game.revision
        // An answer names the offer it answers.
        if ["acceptDraw", "declineDraw"].contains(kind), body["offerId"] == nil { body["offerId"] = game.pendingDraw?.offerId }
        return body
    }

    private func request(_ path: String, as player: ServicePlayer, body: [String: Any]? = nil) async throws -> Game {
        let (data, status) = try await reply(path, as: player, body: body)
        XCTAssertEqual(status, 200, "Peer request failed: \(path)")
        return try JSONDecoder().decode(Envelope.self, from: data).game
    }

    private func reply(_ path: String, as player: ServicePlayer, body: [String: Any]?) async throws -> (data: Data, status: Int) {
        var request = URLRequest(url: endpoint.appending(path: path))
        request.setValue("Bearer \(player.token)", forHTTPHeaderField: "Authorization")
        if let body {
            request.httpMethod = "POST"
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = try JSONSerialization.data(withJSONObject: body)
        }
        let (data, response) = try await URLSession.shared.data(for: request)
        return (data, try XCTUnwrap((response as? HTTPURLResponse)?.statusCode))
    }
}

/// The app as one Player of a real-service scenario on the redesigned board: launched signed in as either Player,
/// with the band above read through the status text and each Player's colour and total through the strips.
@MainActor struct ServiceScenario {
    let board = BoardRobot()
    let endpoint: String
    let name: String
    private let scenario = UUID().uuidString
    var app: XCUIApplication { board.app }

    init(endpoint: String, name: String) {
        self.endpoint = endpoint
        self.name = name
    }

    /// Launches signed in as the Player, on their own current-game file, and opens Online play.
    func launch(as player: ServicePlayer, largest: Bool = false) {
        if app.state != .notRunning { app.terminate() }
        app.launchArguments = largest ? StackedLayoutUITests.largestText : []
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "\(name)-\(scenario)-\(player.name).json",
                                 "CUTE_UITEST_ANNOUNCEMENTS_FILE": board.announcementsFile,
                                 "CUTE_UITEST_ONLINE_ACCOUNT": "\(name)-\(scenario)-\(player.name)",
                                 "CUTE_UITEST_ONLINE_ENDPOINT": endpoint,
                                 "CUTE_UITEST_SERVICE_PLAYER_TOKEN": player.token,
                                 "CUTE_UITEST_SERVICE_PLAYER_NAME": player.name]
        app.launch()
        let entry = app.staticTexts["Online play"]
        XCTAssertTrue(entry.waitForExistence(timeout: 10))
        entry.tap()
    }

    /// Resumes the held match's board.
    func resume() {
        let button = app.buttons["Resume online match"]
        XCTAssertTrue(button.waitForExistence(timeout: 12))
        button.tap()
        XCTAssertTrue(status.waitForExistence(timeout: 12), "the online board")
    }

    /// The band above as screen readers read it.
    var status: XCUIElement { app.staticTexts["status"] }

    /// Waits until the band above says this, as part of what it reads.
    func waitStatus(containing text: String, timeout: TimeInterval = 15,
                    file: StaticString = #filePath, line: UInt = #line) {
        let predicate = NSPredicate(format: "label CONTAINS %@", text)
        let found = XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: predicate, object: status)],
                                   timeout: timeout) == .completed
        XCTAssertTrue(found, "Expected the band to say \"\(text)\"; it says \"\(status.exists ? status.label : "nothing")\"",
                      file: file, line: line)
    }

    /// Waits until the band above says exactly this.
    func waitStatus(_ text: String, timeout: TimeInterval = 15, file: StaticString = #filePath, line: UInt = #line) {
        let found = XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: NSPredicate(format: "label == %@", text),
                                                                   object: status)], timeout: timeout) == .completed
        XCTAssertTrue(found, "Expected the band to say \"\(text)\"; it says \"\(status.exists ? status.label : "nothing")\"",
                      file: file, line: line)
    }

    /// Waits for a side's turn as this phone says it: Your move on this phone's own turn, "{side} to move" otherwise.
    func waitTurn(_ side: String, own: String, file: StaticString = #filePath, line: UInt = #line) {
        waitStatus(containing: side == own ? "Your move" : "\(side) to move", file: file, line: line)
    }

    /// This phone's strip, "You, {side}, {total}", and the opponent's, "{name} is {side}, {total}".
    func expectStrips(own: String, ownTotal: String, opponent: String, opponentTotal: String,
                      file: StaticString = #filePath, line: UInt = #line) {
        let other = own == "White" ? "Black" : "White"
        board.expectLabel(of: board.strip(own), "You, \(own), \(ownTotal)", "your strip", file: file, line: line)
        board.expectLabel(of: board.strip(other), "\(opponent) is \(other), \(opponentTotal)", "the opponent's strip",
                          file: file, line: line)
    }

    func square(_ coordinate: String) -> XCUIElement { board.square(coordinate) }

    /// Scrolls the element into view, waiting for it first.
    func reveal(_ element: XCUIElement) {
        if !element.exists { XCTAssertTrue(element.waitForExistence(timeout: 12), "Missing \(element)") }
        board.reveal([element])
    }

    func tapSquare(_ coordinate: String) {
        reveal(square(coordinate))
        square(coordinate).tap()
    }

    func move(_ from: String, _ to: String) {
        tapSquare(from)
        tapSquare(to)
    }

    /// Opens More and asks to leave the match, which asks first over the board.
    func askToLeaveMatch() {
        reveal(board.moreButton)
        board.moreButton.tap()
        let leave = app.buttons["Leave match"]
        XCTAssertTrue(leave.waitForExistence(timeout: BoardRobot.settleTimeout), "Leave match in More")
        leave.tap()
        XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout), "asks first")
        XCTAssertTrue(board.confirmation.staticTexts["Leave this match?"].exists)
    }

    func capture(_ name: String, to testCase: XCTestCase) {
        board.attachScreenshot(named: name, to: testCase)
    }

    static func side(_ seat: String) -> String { seat == "white" ? "White" : "Black" }
}

/// A match between the two test Players: the app as whichever Player holds the colour asked for, and the other through
/// the public contract. The colours swap each game.
@MainActor final class ServiceMatch {
    let phone: ServiceScenario
    var board: BoardRobot { phone.board }
    var app: XCUIApplication { phone.app }
    private let peer: ServicePeer
    private let proxy: URL
    private let players: [ServicePlayer]
    private var sides: [String: ServicePlayer] = [:]

    /// `inputs` starts the environment variables that give the service, its proxy and the Players' tokens.
    init(name: String, inputs: String = "CUTE_DRAW") async throws {
        let env = ProcessInfo.processInfo.environment
        guard let endpoint = env["\(inputs)_ENDPOINT"], let peerEndpoint = env["\(inputs)_PEER_ENDPOINT"],
              let ada = env["\(inputs)_ADA"], let grace = env["\(inputs)_GRACE"] else {
            throw XCTSkip("Supply the isolated HTTPS service, its proxy and two confirmed test Players")
        }
        phone = ServiceScenario(endpoint: endpoint, name: name)
        proxy = try XCTUnwrap(URL(string: endpoint))
        peer = ServicePeer(endpoint: try XCTUnwrap(URL(string: peerEndpoint)))
        players = [ServicePlayer(name: "Ada", token: ada), ServicePlayer(name: "Grace", token: grace)]
        try await join()
    }

    /// Both Players join a fresh match.
    func join() async throws {
        _ = try await peer.join(players[0])
        let second = try await peer.join(players[1])
        sides = second.seat == "white" ? ["White": players[1], "Black": players[0]] : ["White": players[0], "Black": players[1]]
    }

    /// Both Players choose Next game, and swap colours.
    func nextGame() async throws {
        for player in players { _ = try await peer.act("nextGame", as: player) }
        sides = ["White": sides["Black"]!, "Black": sides["White"]!]
        let game = try await current("White")
        XCTAssertEqual(game.seat, "white")
        XCTAssertEqual(game.state, "playing")
    }

    /// Opens the app's board as this colour's Player.
    func open(as side: String, largest: Bool = false) {
        phone.launch(as: sides[side]!, largest: largest)
        phone.resume()
    }

    /// Who holds this colour now.
    func player(_ side: String) -> ServicePlayer { sides[side]! }

    func current(_ side: String) async throws -> ServicePeer.Game { try await peer.current(sides[side]!) }

    func act(_ kind: String, as side: String, _ fields: [String: String] = [:]) async throws {
        _ = try await peer.act(kind, as: sides[side]!, fields: fields)
    }

    /// Both Players answer the automatic double with Continue.
    func continueAutomatic() async throws {
        let game = try await current("White")
        let decision = try XCTUnwrap(game.pendingAutomatic?.decisionId)
        for side in ["White", "Black"] {
            try await act("answerAutomatic", as: side, ["decisionId": decision, "answer": "continue"])
        }
    }

    /// Plays moves such as "e2e4 e7e5" for the side to move, straight to the service.
    func play(_ moves: String) async throws {
        for move in moves.split(separator: " ") {
            let side = try await current("White").fen?.contains(" w ") == true ? "White" : "Black"
            try await act("move", as: side, ["from": String(move.prefix(2)), "to": String(move.suffix(2))])
        }
    }

    /// Has the proxy lose the reply to the app's next action of this kind and restart the service, or hold it for a
    /// few seconds on its way.
    func arm(_ what: String, _ kind: String) async throws {
        try await tellProxy(["do": what, "kind": kind])
    }

    /// Has the proxy drop everything the app sends, as if the phone were offline, or forward it again.
    func connect(_ connected: Bool) async throws {
        try await tellProxy(["do": connected ? "online" : "offline"])
    }

    private func tellProxy(_ order: [String: String]) async throws {
        var request = URLRequest(url: proxy.appending(path: "proxy"))
        request.httpMethod = "POST"
        request.httpBody = try JSONSerialization.data(withJSONObject: order)
        let (_, response) = try await URLSession.shared.data(for: request)
        XCTAssertEqual((response as? HTTPURLResponse)?.statusCode, 204)
    }

    /// Sends an action made for `game`, an earlier reply, and returns the service's status for it.
    func status(of kind: String, as side: String, for game: ServicePeer.Game, _ fields: [String: String] = [:]) async throws -> Int {
        try await peer.status(of: kind, as: sides[side]!, for: game, fields: fields)
    }

    /// "{name} not ready, {name} not ready.", the opponent first.
    func readiness(first side: String) -> String {
        "\(sides[side]!.name) not ready, \(sides[side == "White" ? "Black" : "White"]!.name) not ready."
    }

    func expectRevision(_ expected: Int, _ what: String, file: StaticString = #filePath, line: UInt = #line) async throws {
        let game = try await current("White")
        XCTAssertEqual(game.revision, expected, what, file: file, line: line)
    }

    func expectState(_ expected: String, file: StaticString = #filePath, line: UInt = #line) async throws {
        let game = try await current("White")
        XCTAssertEqual(game.state, expected, file: file, line: line)
    }

    func expectScore(white: Int, black: Int, file: StaticString = #filePath, line: UInt = #line) async throws {
        let game = try await current("White")
        XCTAssertEqual(game.match.scoreHalfPoints, ["white": white, "black": black], file: file, line: line)
    }

    func expectConcession(by side: String, score: [String: Int], file: StaticString = #filePath, line: UInt = #line) async throws {
        let game = try await current(side)
        XCTAssertEqual(game.state, "matchOver", file: file, line: line)
        XCTAssertNil(game.result, "No award for an unfinished game", file: file, line: line)
        XCTAssertNil(game.pendingDraw, file: file, line: line)
        XCTAssertEqual(game.match.result?.reason, "concession", file: file, line: line)
        XCTAssertEqual(game.match.result?.winner, side == "White" ? "black" : "white", file: file, line: line)
        XCTAssertEqual(game.match.scoreHalfPoints, score, file: file, line: line)
    }
}
