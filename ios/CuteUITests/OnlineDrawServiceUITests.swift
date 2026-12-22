import XCTest

/// Opt-in, against an isolated HTTPS service on a fresh database behind a proxy that can lose or hold the app's next
/// action (see ios/ONLINE-CHECKPOINT.md, Online draw and resignation device checks): the real app in both roles of the
/// Online draw offer, Online resignation on either turn, and Online draw interruption and concession scenarios.
final class OnlineDrawServiceUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    // MARK: Online draw offer

    @MainActor func testRealServiceDrawOffersInBothRoles() async throws {
        let match = try await ServiceMatch(name: "real-draw")
        let phone = match.phone, board = match.board, app = match.app
        let offerDraw = app.buttons["Offer draw"]
        let accept = app.buttons["Accept draw"], decline = app.buttons["Decline draw"]

        // Game 1: White offers on the opening turn, before and after moving; Black declines; then Black's own offer,
        // accepted before Black moves.
        match.open(as: "White")
        phone.waitStatus("Your move.")
        phone.reveal(offerDraw)
        offerDraw.tap()
        phone.waitStatus("Your move. You offered a draw. It stands until Black answers or moves.")
        XCTAssertFalse(board.confirmation.exists, "Nothing asks first")
        XCTAssertFalse(app.buttons["Draw offered"].isEnabled)
        XCTAssertFalse(board.cube.isEnabled)
        XCTAssertTrue(board.resign.isEnabled)
        try board.auditAccessibility()
        phone.capture("online-game-C51-C52-real-offerer", to: self)
        match.open(as: "Black", largest: true)
        phone.waitStatus("White offered a draw. White to move. Answer now, or wait for your move.")
        phone.capture("online-game-C52-C58-real-largest-recipient", to: self)
        XCTAssertTrue(board.resign.isEnabled)
        for answer in [accept, decline] {
            phone.reveal(answer)
            XCTAssertTrue(answer.isEnabled && answer.isHittable)
        }
        try board.auditAccessibility()
        phone.capture("online-game-C52-C58-real-largest-recipient-answers", to: self)
        match.open(as: "White", largest: true)
        phone.waitStatus("Your move. You offered a draw. It stands until Black answers or moves.")
        phone.move("e2", "e4")
        phone.waitStatus("Black to move. You offered a draw. If Black moves instead, that declines it.")
        phone.capture("online-game-C52-C72-real-largest-offerer-moved", to: self)
        match.open(as: "Black")
        phone.waitStatus("White offered a draw. Your move. Or play on: a move or a double declines it.")
        phone.tapSquare("e7")
        board.expectValue(of: "e7", "Selected")
        phone.capture("online-game-C52-C72-real-recipient-may-move", to: self)
        phone.reveal(decline)
        decline.tap()
        phone.waitStatus("Your move. Clocks start after your first move.")
        match.open(as: "White")
        phone.waitStatus("Black to move. Draw declined. You can offer again on your next turn.")
        phone.capture("online-game-C55-real-declined", to: self)
        try await match.act("move", as: "Black", ["from": "e7", "to": "e5"])
        phone.waitStatus("Your move. Draw declined.")
        // The next turn's offer, declined with a piece selected.
        phone.reveal(offerDraw)
        offerDraw.tap()
        phone.waitStatus("Your move. You offered a draw. It stands until Black answers or moves.")
        phone.tapSquare("g1")
        board.expectValue(of: "g1", "Selected")
        try await match.act("declineDraw", as: "Black")
        phone.waitStatus("Your move. Draw declined. You can offer again on your next turn.")
        board.expectValue(of: "g1", "Selected")
        phone.capture("online-game-C55-real-declined-keeps-the-selection", to: self)
        phone.tapSquare("f3")
        phone.waitStatus("Black to move.")
        try await match.act("offerDraw", as: "Black")
        phone.waitStatus("Black offered a draw. Black to move. Answer now, or wait for your move.")
        phone.reveal(accept)
        accept.tap()
        phone.waitStatus("Game over. Draw: half a point each. Draw agreed. \(match.readiness(first: "Black"))")
        phone.capture("online-game-C54-real-agreed-before-moving", to: self)
        try await match.expectScore(white: 1, black: 1)

        // Game 2, colours swapped: checks under each message, and declines by moving and by doubling.
        try await match.nextGame()
        match.open(as: "Black")
        phone.waitStatus("White to move.")
        try await match.play("e2e4 d7d5")
        try await match.act("offerDraw", as: "White")
        try await match.play("f1b5")
        phone.waitStatus("White offered a draw. Your move. Check. Or play on: a move or a double declines it.")
        phone.capture("online-game-C52-real-recipient-in-check", to: self)
        phone.move("c7", "c6")
        phone.waitStatus("White to move.")
        let declinedByMove = try await match.current("White")
        XCTAssertTrue(declinedByMove.drawDeclined)
        XCTAssertNil(declinedByMove.pendingDraw)
        try await match.act("offerDraw", as: "White")
        try await match.play("b5a4")
        phone.waitStatus("White offered a draw. Your move. Or play on: a move or a double declines it.")
        board.doubleTapCube()
        phone.waitStatus("Waiting for White. You doubled to 2.")
        match.open(as: "White")
        phone.waitStatus("Black doubles to 2.")
        phone.capture("online-game-C55-real-declined-by-a-double", to: self)
        phone.reveal(app.buttons["Take"])
        app.buttons["Take"].tap()
        phone.waitStatus("Black to move. You took 2.")
        try await match.play("g8f6")
        phone.waitStatus("Your move. Draw declined.")
        phone.capture("online-game-C55-real-declined-after-the-take", to: self)
        phone.reveal(offerDraw)
        offerDraw.tap()
        phone.waitStatus("Your move. You offered a draw. It stands until Black answers or moves.")
        phone.move("d2", "d3")
        phone.waitStatus("Black to move. You offered a draw. If Black moves instead, that declines it.")
        try await match.play("d8a5")
        phone.waitStatus("Your move. Check. Draw declined.")
        phone.capture("online-game-C55-real-declined-with-check", to: self)
        try await match.act("resign", as: "White")
        phone.waitStatus(containing: "Game over. Black wins 2 points. You resigned.")

        // Game 3: accepted at a stake of one, on the board with White's move.
        try await match.nextGame()
        match.open(as: "Black")
        try await match.act("offerDraw", as: "White")
        try await match.play("e2e4")
        phone.waitStatus("White offered a draw. Your move. Or play on: a move or a double declines it.")
        let before = try await match.current("White").match.scoreHalfPoints
        phone.reveal(accept)
        accept.tap()
        phone.waitStatus("Game over. Draw: half a point each. Draw agreed. \(match.readiness(first: "White"))")
        board.expectSquare("e4", "e4, White pawn")
        phone.capture("online-game-C54-real-agreed-with-the-offerers-move", to: self)
        try await match.expectScore(white: before["white"]! + 1, black: before["black"]! + 1)

        // Game 4: Black promotes with White's offer open, after first cancelling.
        try await match.nextGame()
        match.open(as: "Black")
        try await match.play("g1f3 a7a5 f3g1 a5a4 g1f3 a4a3 f3g1 a3b2")
        try await match.act("offerDraw", as: "White")
        try await match.play("g1f3")
        let toAnswer = "White offered a draw. Your move. Or play on: a move or a double declines it."
        phone.waitStatus(toAnswer)
        phone.move("b2", "a1")
        phone.waitStatus("Promote pawn. Choosing a piece declines the draw.")
        phone.capture("online-game-C36-real-promotion-with-an-offer-open", to: self)
        let cancel = app.buttons["Cancel: keep the pawn on b2"]
        phone.reveal(cancel)
        cancel.tap()
        phone.waitStatus(toAnswer)
        XCTAssertTrue(accept.exists && decline.exists)
        phone.move("b2", "a1")
        let knight = app.descendants(matching: .any)["promotion"].buttons["Knight"]
        XCTAssertTrue(knight.waitForExistence(timeout: 5))
        knight.tap()
        phone.waitStatus("White to move.")
        board.expectSquare("a1", "a1, Black knight")
        let declinedByPromotion = try await match.current("White")
        XCTAssertTrue(declinedByPromotion.drawDeclined)
        try await match.act("resign", as: "White")
        phone.waitStatus(containing: "Game over. You win 1 point.")

        // Game 5: White's move triggers an automatic double, which closes the offer.
        try await match.nextGame()
        match.open(as: "White")
        try await match.play("e2e4 e7e5 g1f3 g8f6 f1c4 b8c6 d2d3 f8c5")
        phone.waitStatus("Your move.")
        phone.reveal(offerDraw)
        offerDraw.tap()
        phone.waitStatus("Your move. You offered a draw. It stands until Black answers or moves.")
        phone.move("b1", "c3")
        phone.waitStatus("Your choice is private. Automatic double. If only one of you continues, they win 1 point.")
        XCTAssertTrue(app.buttons["Continue"].exists && app.buttons["Stop"].exists)
        XCTAssertFalse(board.resign.isEnabled)
        phone.capture("online-game-C73-real-automatic-double", to: self)
        let closed = try await match.current("White")
        XCTAssertNil(closed.pendingDraw)
        XCTAssertFalse(closed.drawDeclined)
        for side in ["White", "Black"] {
            try await match.act("answerAutomatic", as: side, ["decisionId": try XCTUnwrap(closed.pendingAutomatic?.decisionId),
                                                              "answer": "stop"])
        }
        phone.waitStatus(containing: "Game over. Draw: half a point each.")

        // Game 6: White's move is checkmate with the offer open, and that result stands.
        try await match.nextGame()
        match.open(as: "White")
        try await match.play("e2e4 e7e5 d1h5 b8c6 f1c4 g8f6")
        phone.waitStatus("Your move.")
        phone.reveal(offerDraw)
        offerDraw.tap()
        phone.waitStatus("Your move. You offered a draw. It stands until Black answers or moves.")
        phone.move("h5", "f7")
        phone.waitStatus(containing: "Game over. You win 1 point. Checkmate.")
        phone.capture("online-game-C73-real-checkmate-with-an-offer-open", to: self)
    }

    /// The draw offers that follow a take and both choosing Continue: one message shows at a time, on either phone.
    @MainActor func testRealServiceDrawOffersAfterATakeAndAfterBothContinue() async throws {
        let match = try await ServiceMatch(name: "real-draw-messages")
        let phone = match.phone, board = match.board, app = match.app
        let offerDraw = app.buttons["Offer draw"], decline = app.buttons["Decline draw"]

        // Game 1: Black takes, and White offers a draw on the same turn.
        match.open(as: "Black")
        phone.waitStatus("White to move.")
        try await match.act("offerDouble", as: "White")
        phone.waitStatus("White doubles to 2.")
        phone.reveal(app.buttons["Take"])
        app.buttons["Take"].tap()
        phone.waitStatus("White to move. You took 2.")
        try await match.act("offerDraw", as: "White")
        phone.waitStatus("White offered a draw. White to move. Answer now, or wait for your move.")
        phone.capture("online-game-C10-real-take-then-offer-recipient", to: self)
        phone.reveal(decline)
        decline.tap()
        phone.waitStatus("White to move.")
        phone.capture("online-game-C10-real-take-then-offer-then-decline-recipient", to: self)
        try await match.act("resign", as: "White")
        phone.waitStatus(containing: "Game over. You win 2 points.")

        // Game 2: the same from White's phone. The take doesn't come back with the decline.
        try await match.nextGame()
        match.open(as: "White")
        phone.waitStatus("Your move.")
        board.doubleTapCube()
        phone.waitStatus("Waiting for Black. You doubled to 2.")
        try await match.act("take", as: "Black")
        phone.waitStatus("Your move. Black took 2.")
        phone.capture("online-game-C10-real-take-offerer", to: self)
        phone.reveal(offerDraw)
        offerDraw.tap()
        phone.waitStatus("Your move. You offered a draw. It stands until Black answers or moves.")
        phone.capture("online-game-C10-real-take-then-offer-offerer", to: self)
        try await match.act("declineDraw", as: "Black")
        phone.waitStatus("Your move. Draw declined. You can offer again on your next turn.")
        phone.capture("online-game-C10-C55-real-take-then-offer-then-decline-offerer", to: self)
        XCTAssertEqual(board.announcements.filter { $0.contains("took") },
                       ["White to move. You took 2.", "Your move. Black took 2."])

        // Both then continue an automatic double: that message gives way to each offer, and returns after it.
        phone.move("e2", "e4")
        phone.waitStatus("Black to move.")
        try await match.play("e7e5 g1f3 g8f6 f1c4 b8c6 d2d3 f8c5 b1c3")
        try await match.continueAutomatic()
        phone.waitStatus("Black to move. Both continued.")
        try await match.act("offerDraw", as: "Black")
        phone.waitStatus("Black offered a draw. Black to move. Answer now, or wait for your move.")
        phone.capture("online-game-C24-real-both-continued-then-offer-recipient", to: self)
        try await match.play("d7d6")
        phone.waitStatus("Black offered a draw. Your move. Or play on: a move or a double declines it.")
        phone.reveal(decline)
        decline.tap()
        phone.waitStatus("Your move. Both continued.")
        phone.capture("online-game-C24-real-both-continued-returns", to: self)
        phone.reveal(offerDraw)
        offerDraw.tap()
        phone.waitStatus("Your move. You offered a draw. It stands until Black answers or moves.")
        phone.capture("online-game-C24-real-both-continued-then-offer-offerer", to: self)
        try await match.act("declineDraw", as: "Black")
        phone.waitStatus("Your move. Draw declined. You can offer again on your next turn.")
        phone.capture("online-game-C24-C55-real-both-continued-then-offer-then-decline", to: self)
        phone.move("a2", "a3")
        phone.waitStatus("Black to move. Both continued.")
    }

    // MARK: Online resignation on either turn

    @MainActor func testRealServiceResignationOnEitherTurn() async throws {
        let match = try await ServiceMatch(name: "real-resign")
        let phone = match.phone, board = match.board, app = match.app
        func ask(_ side: String) {
            phone.reveal(board.resign)
            board.resign.tap()
            XCTAssertTrue(board.confirmation.waitForExistence(timeout: BoardRobot.settleTimeout))
            XCTAssertTrue(board.confirmation.staticTexts["Resign as \(side)?"].exists)
        }

        // Game 1: on your own turn, after first cancelling.
        match.open(as: "White")
        phone.waitStatus("Your move.")
        ask("White")
        board.keepPlaying()
        phone.waitStatus("Your move.")
        try await match.expectState("playing")
        ask("White")
        board.confirm()
        phone.waitStatus(containing: "Game over. Black wins 1 point. You resigned.")
        try await match.expectScore(white: 0, black: 2)

        // Game 2: on the opponent's turn. Their move behind the confirmation leaves it open, and it counts.
        try await match.nextGame()
        match.open(as: "Black")
        phone.waitStatus("White to move.")
        ask("Black")
        phone.capture("online-game-C46-real-confirm-on-the-opponents-turn", to: self)
        try await match.play("e2e4")
        try await Task.sleep(for: .seconds(5))
        XCTAssertTrue(board.confirmation.exists, "White's move leaves the confirmation open")
        board.confirm()
        phone.waitStatus(containing: "Game over. White wins 1 point. You resigned.")
        board.expectSquare("e4", "e4, White pawn")
        phone.capture("online-game-C46-real-resigned-after-their-move", to: self)

        // Game 3: with your own offer open, on the opponent's turn, and with their move committed while it is on its way.
        try await match.nextGame()
        match.open(as: "White")
        phone.waitStatus("Your move.")
        phone.reveal(app.buttons["Offer draw"])
        app.buttons["Offer draw"].tap()
        phone.waitStatus("Your move. You offered a draw. It stands until Black answers or moves.")
        phone.move("e2", "e4")
        phone.waitStatus("Black to move. You offered a draw. If Black moves instead, that declines it.")
        ask("White")
        try await match.arm("hold", "resign")
        board.confirm()
        try await match.play("e7e5")
        phone.waitStatus(containing: "Game over. Black wins 1 point. You resigned.", timeout: 20)
        board.expectSquare("e5", "e5, Black pawn")

        // Game 4: with the opponent's offer open, on their turn.
        try await match.nextGame()
        match.open(as: "Black")
        try await match.act("offerDraw", as: "White")
        phone.waitStatus("White offered a draw. White to move. Answer now, or wait for your move.")
        ask("Black")
        board.confirm()
        phone.waitStatus(containing: "Game over. White wins 1 point. You resigned.")

        // Game 5: the opponent's double closes the confirmation, and is there to answer.
        try await match.nextGame()
        match.open(as: "White")
        phone.waitStatus("Your move.")
        phone.move("e2", "e4")
        phone.waitStatus("Black to move.")
        ask("White")
        try await match.act("offerDouble", as: "Black")
        XCTAssertTrue(board.confirmation.waitForNonExistence(timeout: 15), "The double closes it")
        phone.waitStatus("Black doubles to 2.")
        XCTAssertFalse(board.resign.isEnabled)
        phone.capture("online-game-C46-real-double-closes-the-confirmation", to: self)
        phone.reveal(app.buttons["Take"])
        app.buttons["Take"].tap()
        phone.waitStatus("Black to move. You took 2.")
        ask("White")
        board.confirm()
        phone.waitStatus(containing: "Game over. Black wins 2 points. You resigned.")

        // Game 6: their move triggers an automatic double, which closes it too.
        try await match.nextGame()
        match.open(as: "Black")
        try await match.play("e2e4 e7e5 g1f3 g8f6 f1c4 b8c6 d2d3 f8c5")
        phone.waitStatus("White to move.")
        ask("Black")
        try await match.play("b1c3")
        XCTAssertTrue(board.confirmation.waitForNonExistence(timeout: 15), "The automatic double closes it")
        phone.waitStatus("Your choice is private. Automatic double. If only one of you continues, they win 1 point.")
        XCTAssertFalse(board.resign.isEnabled)
        XCTAssertTrue(app.buttons["Continue"].exists && app.buttons["Stop"].exists)
        phone.capture("online-game-C46-real-automatic-double-closes-the-confirmation", to: self)
        try await match.expectState("awaitingAutomatic")
    }

    // MARK: Online draw interruption and concession

    @MainActor func testRealServiceDrawInterruptionAndConcession() async throws {
        let match = try await ServiceMatch(name: "real-interruption")
        let phone = match.phone, board = match.board, app = match.app
        let offerDraw = app.buttons["Offer draw"], accept = app.buttons["Accept draw"], retry = app.buttons["Retry"]
        /// The reply to what was just sent is lost, and Retry confirms the same action.
        func recover(_ status: String) {
            phone.waitStatus("Last confirmed position. Couldn’t confirm the latest game state.")
            phone.reveal(retry)
            retry.tap()
            phone.waitStatus(status)
        }

        // Game 1: the replies to the offer, the offerer's move and the acceptance are each lost, and the service
        // restarts on the same data each time.
        match.open(as: "White")
        phone.waitStatus("Your move.")
        let opening = try await match.current("White").revision
        try await match.arm("lose", "offerDraw")
        phone.reveal(offerDraw)
        offerDraw.tap()
        recover("Your move. You offered a draw. It stands until Black answers or moves.")
        try await match.expectRevision(opening + 1, "One offer")
        match.open(as: "Black")
        phone.waitStatus("White offered a draw. White to move. Answer now, or wait for your move.")
        match.open(as: "White")
        phone.waitStatus("Your move. You offered a draw. It stands until Black answers or moves.")
        try await match.arm("lose", "move")
        phone.move("e2", "e4")
        recover("Black to move. You offered a draw. If Black moves instead, that declines it.")
        try await match.expectRevision(opening + 2, "One move")
        phone.capture("online-game-C56-C57-real-offer-after-a-lost-move-reply", to: self)
        XCUIDevice.shared.press(.home)
        app.activate()
        phone.waitStatus("Black to move. You offered a draw. If Black moves instead, that declines it.")
        match.open(as: "Black")
        phone.waitStatus("White offered a draw. Your move. Or play on: a move or a double declines it.")
        try await match.arm("lose", "acceptDraw")
        phone.reveal(accept)
        accept.tap()
        recover("Game over. Draw: half a point each. Draw agreed. \(match.readiness(first: "White"))")
        try await match.expectRevision(opening + 3, "One draw")
        try await match.expectScore(white: 1, black: 1)

        // Game 2: accepted from a phone that hasn't shown the offerer's move.
        try await match.nextGame()
        match.open(as: "Black")
        phone.waitStatus("White to move.")
        try await match.act("offerDraw", as: "White")
        phone.waitStatus("White offered a draw. White to move. Answer now, or wait for your move.")
        let offered = try await match.current("White").revision
        phone.reveal(accept)
        try await match.arm("hold", "acceptDraw")
        accept.tap()
        try await match.play("d2d4")
        phone.waitStatus("Game over. Draw: half a point each. Draw agreed. \(match.readiness(first: "White"))", timeout: 20)
        board.expectSquare("d4", "d4, White pawn")
        phone.capture("online-game-C57-real-accepted-before-seeing-the-move", to: self)
        try await match.expectRevision(offered + 2, "One move and one draw")
        try await match.expectScore(white: 2, black: 2)

        // Game 3: declined while the offerer's move is on its way; then the recipient leaves with an offer open.
        try await match.nextGame()
        match.open(as: "White")
        phone.waitStatus("Your move.")
        phone.reveal(offerDraw)
        offerDraw.tap()
        phone.waitStatus("Your move. You offered a draw. It stands until Black answers or moves.")
        let sent = try await match.current("White").revision
        try await match.arm("hold", "move")
        phone.move("e2", "e4")
        try await match.act("declineDraw", as: "Black")
        phone.waitStatus("Black to move.", timeout: 20)
        board.expectSquare("e4", "e4, White pawn")
        let both = try await match.current("White")
        XCTAssertEqual(both.revision, sent + 2, "One decline and one move")
        XCTAssertFalse(both.drawDeclined)
        try await match.act("offerDraw", as: "Black")
        phone.waitStatus("Black offered a draw. Black to move. Answer now, or wait for your move.")
        let score = try await match.current("White").match.scoreHalfPoints
        phone.askToLeaveMatch()
        board.keepPlaying()
        phone.waitStatus("Black offered a draw. Black to move. Answer now, or wait for your move.")
        phone.askToLeaveMatch()
        board.confirm()
        phone.waitStatus("You conceded the match.")
        phone.capture("online-game-C56-real-recipient-leaves", to: self)
        try await match.expectConcession(by: "White", score: score)

        // Another match: the offerer leaves with their own offer open.
        try await match.join()
        match.open(as: "White")
        phone.waitStatus("Your move.")
        phone.reveal(offerDraw)
        offerDraw.tap()
        phone.waitStatus("Your move. You offered a draw. It stands until Black answers or moves.")
        phone.askToLeaveMatch()
        board.confirm()
        phone.waitStatus("You conceded the match.")
        phone.capture("online-game-C56-real-offerer-leaves", to: self)
        try await match.expectConcession(by: "White", score: ["white": 0, "black": 0])
    }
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
