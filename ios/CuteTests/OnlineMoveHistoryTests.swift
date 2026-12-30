import Foundation
import Testing
@testable import Cute

/// Looking back through an online game's moves (docs/schema/online-game.md, Looking back), from the contract's own
/// fixtures: what the board shows at each step, and when it goes back to the latest position.
@MainActor @Suite struct OnlineMoveHistoryTests {
    // MARK: The last move

    @Test(arguments: [
        ("lookup-playing", nil as String?),
        ("move-accepted", "White pawn, e2 to e4."),
        ("move-history-middle", "Black bishop, f8 to g7."),
        ("move-history-castling", "White king, e1 to g1."),
        ("move-history-en-passant", "White pawn, d5 to c6."),
        ("move-history-promotion", "White pawn, b7 to a8."),
        ("lookup-between-games", "White bishop, f1 to e2."),
    ])
    func marksAndNamesTheLastConfirmedMove(fixture: String, last: String?) async throws {
        let (game, _, _) = try await openFixture(fixture)
        let lastMove = game.shown?.lastMove
        #expect(lastMove.map(OnlineBoardText.moveShown) == last)
        if let last { #expect(game.boardSummary.hasSuffix(" Last move: \(last)")) }
        else { #expect(!game.boardSummary.contains("Last move")) }
    }

    // MARK: Stepping

    /// Positions to compare against come from the service's own fixtures of the same game, as pieces and side to move:
    /// a FEN names an en passant square only when a capture there is legal, so it isn't compared as text.
    @Test func stepsBackToTheOpeningAndForwardThroughEveryKindOfMove() async throws {
        let (game, _, _) = try await openFixture("move-history-promotion")
        let latest = try #require(game.shown)
        #expect(!game.canStepForward)
        var seen: [String] = []
        while game.canStepBack {
            game.stepBack()
            seen.append(try #require(game.stepAnnouncement))
            if let after = Self.fixtures[game.movesShown] {
                let fen = try #require(try fixtureGame(after)["fen"] as? String)
                let service = try #require(Position(fen: fen))
                let shown = try #require(game.shown?.position)
                #expect(shown.pieces == service.pieces, "After \(game.movesShown) moves")
                #expect(shown.sideToMove == service.sideToMove)
            }
        }
        #expect(seen == [
            "Black pawn, h7 to h6.", "White pawn, c6 to b7.", "Black king, e8 to g8.", "White pawn, d5 to c6.",
            "Black pawn, c7 to c5.", "White king, e1 to g1.", "Black bishop, f8 to g7.", "White bishop, f1 to e2.",
            "Black pawn, g7 to g6.", "White knight, g1 to f3.", "Black knight, g8 to f6.", "White pawn, e4 to d5.",
            "Black pawn, d7 to d5.", "White pawn, e2 to e4.", "Opening position.",
        ])
        #expect(game.movesShown == 0)
        #expect(game.shown?.position == .opening)
        #expect(game.shown?.lastMove == nil)
        #expect(!game.boardSummary.contains("Last move"))

        for announcement in seen.dropLast().reversed() {
            game.stepForward()
            #expect(game.stepAnnouncement == announcement)
            #expect(game.isLookingBack)
        }
        game.stepForward()
        #expect(game.stepAnnouncement == "White pawn, b7 to a8. Latest position.")
        #expect(!game.isLookingBack)
        #expect(!game.canStepForward)
        #expect(game.shown == latest)
    }

    /// Pieces slide only as a step's own move, in both directions; castling slides the king and the rook.
    @Test func aStepSlidesThePiecesItsMoveCarries() async throws {
        let (game, _, _) = try await openFixture("move-history-castling")
        #expect(game.slide == nil, "The board opens with every piece on its square")
        game.stepBack()
        #expect(game.slide == PieceSlide(step: 1, pieces: [Self.move("g1e1"), Self.move("f1h1")]))
        game.stepBack()
        #expect(game.slide == PieceSlide(step: 2, pieces: [Self.move("g7f8")]))
        game.stepForward()
        #expect(game.slide == PieceSlide(step: 3, pieces: [Self.move("f8g7")]))
        game.stepForward()
        #expect(game.slide == PieceSlide(step: 4, pieces: [Self.move("e1g1"), Self.move("h1f1")]))
        game.stepBack()
        game.returnToLatest()
        #expect(game.slide == nil, "Going straight back to the latest position slides nothing")
    }

    private static func move(_ squares: String) -> Move {
        Move(from: Square(String(squares.prefix(2)))!, to: Square(String(squares.suffix(2)))!)
    }

    @Test func anEarlierPositionHasItsOwnCheckMark() async throws {
        // 1.e4 f5 2.Qh5+ g6: Black was in check one move ago, and White isn't now.
        let (game, _, _) = try await openFixture("move-accepted", Self.inPlay([
            "e2e4", "f7f5", "d1h5", "g7g6",
        ], fen: "rnbqkbnr/ppppp2p/6p1/5p1Q/4P3/8/PPPP1PPP/RNB1KBNR w KQkq - 0 3"))
        #expect(game.shown?.checkedKing == nil)
        game.stepBack()
        #expect(game.shown?.checkedKing == Square("e8")!)
        game.stepBack()
        #expect(game.shown?.checkedKing == nil)
    }

    // MARK: While looking back

    @Test func onlyTheBoardGoesBackAndNoPieceOrCubeCanBePlayed() async throws {
        let (game, service, _) = try await openFixture("move-history-middle", [
            "seat": "white", "offerDrawAvailable": true, "legalMoves": [["from": "e1", "to": "g1"]],
            "captures": ["white": ["pawn"], "black": [String]()],
        ])
        game.tap(Square("e1")!)
        #expect(game.selection == Square("e1")!)
        #expect(game.cube?.control == .double)
        let band = game.bandAbove, name = game.stripName(.white), clock = game.clock(on: .white)

        game.stepBack()
        #expect(game.selection == nil, "Stepping back clears a selected piece")
        #expect(game.bandAbove == band)
        #expect(game.stripName(.white) == name)
        #expect(game.clock(on: .white) == clock)
        #expect(game.cube?.stake == 1)
        #expect(game.cube?.state == .held)
        #expect(game.cube?.control == CubeDisplay.Control.none)
        #expect(!game.canOfferDouble)
        #expect(game.movableSquares.isEmpty)
        await game.tapSquare(Square("e1")!)
        #expect(game.selection == nil)
        #expect(game.destinations.isEmpty)
        await game.offerDouble()
        #expect(service.actionsReceived == 0)

        #expect(game.actions == OnlineGame.GameActions(offerDraw: true, resign: true))
        await game.offerDraw()
        #expect(service.actionsReceived == 1)
        #expect(game.movesShown == 7, "Offering a draw leaves the board where it is")

        game.returnToLatest()
        #expect(!game.isLookingBack)
        #expect(game.selection == nil)
        #expect(game.cube?.control == .double)
        #expect(game.movableSquares == [Square("e1")!])
    }

    /// Looking back at the position before the last of White's eight moves, on Black's phone, on White's turn.
    private func lookingBack() async throws -> (game: OnlineGame, service: ScreenTransport, store: DrawPendingStore) {
        let opened = try await openFixture("move-history-middle")
        opened.game.stepBack()
        #expect(opened.game.movesShown == 7)
        return opened
    }

    @Test func aMoveOrADrawOfferLeavesTheBoardWhereItIs() async throws {
        let (game, service, _) = try await lookingBack()
        let shown = game.shown
        #expect(game.bandAbove.headline == "White to move")

        service.game = try fixtureGame("move-history-castling", ["seat": "black"])
        await game.refresh(polling: true)
        #expect(game.bandAbove.headline == "Your move", "Everything around the board is current")
        #expect(game.shown == shown)
        #expect(game.movesShown == 7)

        let offer = ["offerId": "offer-1", "offerer": "white", "responder": "black"]
        service.game = try fixtureGame("move-history-castling", ["seat": "black", "revision": 11, "pendingDraw": offer])
        await game.refresh(polling: true)
        #expect(game.bandAbove.headline == "White offered a draw.")
        #expect(game.canAnswerDraw)
        #expect(game.shown == shown)

        service.actionGame = try fixtureGame("move-history-castling", ["seat": "black", "revision": 12])
        await game.answerDraw(accept: false)
        #expect(service.actionsReceived == 1)
        #expect(game.shown == shown)

        game.stepForward()
        #expect(game.isLookingBack, "The latest position is now two moves on")
        game.stepForward()
        #expect(!game.isLookingBack)
        #expect(game.stepAnnouncement == "White king, e1 to g1. Latest position.")
    }

    @Test(arguments: [
        ("double", ["state": "awaitingDouble", "pendingDouble": ["offerer": "white", "responder": "black"]] as [String: any Sendable]),
        ("automatic double", ["state": "awaitingAutomatic", "pendingAutomatic": [
            "decisionId": "decision-1", "currentStake": 1, "proposedStake": 2, "yourAnswer": NSNull(),
        ] as [String: any Sendable]]),
        ("game over", ["state": "betweenGames", "result": [
            "winner": "black", "reason": "resignation", "awardHalfPoints": ["white": 0, "black": 2],
        ] as [String: any Sendable]]),
        ("match over", ["state": "matchOver"]),
        ("next game", ["id": "00000000-0000-4000-8000-000000000102", "moveHistory": [[String: String]]()]),
    ])
    func aDecisionTheEndOrTheNextGameReturnsToTheLatestPosition(what: String, arriving: [String: any Sendable]) async throws {
        let (game, service, _) = try await lookingBack()
        var next = try fixtureGame("move-history-middle", ["revision": 20].merging(arriving) { $1 })
        var match = try #require(next["match"] as? [String: Any])
        if what == "game over" { match["ready"] = ["white": false, "black": false] }
        if what == "match over" { match["result"] = ["winner": "black", "reason": "concession"] }
        next["match"] = match
        service.game = next
        await game.refresh(polling: true)
        #expect(game.reply?.game.revision == 20)
        #expect(!game.isLookingBack)
    }

    @Test func aFinishedGameCanBeSteppedThroughUntilTheNextOneStarts() async throws {
        let (game, service, _) = try await openFixture("lookup-between-games")
        while game.canStepBack { game.stepBack() }
        #expect(game.shown?.position == .opening)
        #expect(game.bandAbove.eyebrow == "Game over", "The result stays")
        game.stepForward()
        var match = try #require(service.game["match"] as? [String: Any])
        match["ready"] = ["white": false, "black": true]
        service.game["match"] = match
        service.game["revision"] = 15
        await game.refresh(polling: true)
        #expect(game.reply?.game.match.readiness?.black == true)
        #expect(game.movesShown == 1, "The other Player being ready leaves the board where it is")

        service.game = try fixtureGame("next-game-started")
        await game.refresh(polling: true)
        #expect(!game.isLookingBack)
        #expect(game.movesShown == 0)
        #expect(!game.canStepBack, "The next game has no moves, and the last game's can't be reached")
        #expect(!game.canStepForward)
    }

    /// Which happens behind Notification Centre too; `OnlineMoveHistoryUITests` leaves the board and the app.
    @Test func noLongerReadingTheGameKeepsTheBoardWhereItIs() async throws {
        let (game, _, _) = try await openFixture("move-history-middle")
        let visit = Task { await game.refreshWhileVisible() }
        while game.connection != .current { await Task.yield() }
        game.stepBack()
        #expect(game.isLookingBack)
        visit.cancel()
        await visit.value
        #expect(game.connection == .checking)
        #expect(game.isLookingBack)
    }

    @Test func losingTheConnectionAndRetryKeepTheBoardWhereItIs() async throws {
        let (game, service, _) = try await lookingBack()
        let shown = game.shown
        service.failing = true
        await game.refresh(polling: true)
        #expect(game.connection == .disconnected)
        #expect(game.shown == shown)
        game.stepBack()
        #expect(game.movesShown == 6, "The arrows work with the moves on the phone")
        game.stepForward()
        await game.refresh()
        #expect(game.connection == .disconnected)
        #expect(game.shown == shown)
        service.failing = false
        await game.refresh()
        #expect(game.connection == .current)
        #expect(game.shown == shown)
    }

    // MARK: Pausing

    /// White to move after eight moves, with a legal move.
    private static let whiteToMove: [String: Any] = ["seat": "white", "offerDrawAvailable": true,
                                                     "legalMoves": [["from": "e1", "to": "g1"]]]

    @Test(arguments: [("move", true), ("offerDouble", true), ("offerDraw", false)])
    func onlyAnUnconfirmedMoveOrDoublePausesTheArrows(kind: String, pauses: Bool) async throws {
        let (game, service, _) = try await openFixture("move-history-middle", Self.whiteToMove)
        #expect(game.canStepBack)
        #expect(!game.canStepForward)
        service.holdingActions = true
        let action = Task {
            switch kind {
            case "move":
                game.tap(Square("e1")!)
                await game.tapSquare(Square("g1")!)
            case "offerDouble": await game.offerDouble()
            default: await game.offerDraw()
            }
        }
        await service.actionArrived()
        #expect(game.connection == .unconfirmed)
        #expect(game.canStepBack != pauses)
        game.stepBack()
        #expect(game.isLookingBack != pauses)
        #expect(game.canStepForward != pauses)
        #expect(game.shown?.lastMove?.to != Square("g1")!, "An unconfirmed move isn't the last move")
        if kind == "move" {
            #expect(game.shown?.lastMove?.to == Square("g7")!)
            #expect(game.shown?.notConfirmed == Square("g1")!)
        }

        // Its reply is lost, so it stays unconfirmed while the phone is offline.
        service.failing = true
        service.releaseAction()
        action.cancel()
        await action.value
        await game.refresh()
        #expect(game.connection == .disconnected)
        #expect(game.canStepForward != pauses)
        #expect((game.canStepBack && game.canStepForward) != pauses)
    }

    /// A double made while a routine check is on its way waits for that check, and pauses the arrows from the tap on. It is
    /// sent once, even if the check is lost.
    @Test(arguments: [false, true]) func aDoubleWaitingForARoutineCheckPausesTheArrowsAtOnce(checkIsLost: Bool) async throws {
        let (game, service, _, double) = try await doubleWaitingForACheck()
        #expect(!game.canStepBack)
        game.stepBack()
        #expect(!game.isLookingBack)
        #expect(service.actionsReceived == 0)

        service.releaseLookup(checkIsLost ? .lost : .answered)
        await double.value
        #expect(service.actionsReceived == 1)
        #expect(game.connection == .current)
        #expect(game.canStepBack)
    }

    /// The service can't be reached at all: the double is saved and sent once, and the board is offline as after any lost
    /// reply, until Retry sends the same action again.
    @Test func aDoubleWaitingForARoutineCheckIsKeptForRetryWhenNeitherGetsThrough() async throws {
        let (game, service, store, double) = try await doubleWaitingForACheck()
        service.failing = true
        service.releaseLookup(.lost)
        await double.value
        #expect(service.actionBodies.count == 1)
        #expect(store.pending?.kind == "offerDouble")
        #expect(game.connection == .disconnected)
        #expect(game.tag(on: .white) == "Not confirmed")
        #expect(game.answerRow == .retry)
        #expect(!game.canStepBack && !game.canOfferDouble)

        service.failing = false
        await game.refresh() // Retry
        #expect(service.actionsReceived == 1)
        #expect(store.sent.count == 1, "Not a second double")
        let sent = try service.actionBodies.map { try #require(JSONSerialization.jsonObject(with: $0) as? NSDictionary) }
        #expect(sent.count == 2 && sent[0] == sent[1], "The same action")
        #expect(store.pending == nil)
        #expect(game.connection == .current)
        #expect(game.canStepBack)
    }

    @Test func aDoubleWaitingForARoutineCheckThatEndsTheTurnIsNotSent() async throws {
        let (game, service, store, double) = try await doubleWaitingForACheck()
        service.game = try fixtureGame("move-history-middle", ["seat": "white", "revision": 1_000])
        service.releaseLookup()
        await double.value
        #expect(store.sent.isEmpty)
        #expect(game.connection == .current)
        #expect(game.canStepBack)
    }

    /// The player leaves the board and comes back while the double still waits. The check on return says how the board
    /// stands, whether or not it gets through.
    @Test(arguments: [false, true]) func aDoubleWaitingForARoutineCheckIsNotSentAfterLeavingTheBoard(offline: Bool) async throws {
        let (game, service, store, double) = try await doubleWaitingForACheck()
        let entry = Task.immediate { await game.refresh() }
        #expect(game.connection == .checking, "Checking the game, not the double")
        service.failing = offline
        service.releaseLookup(.lost)
        await double.value
        await entry.value
        #expect(store.sent.isEmpty)
        #expect(game.connection == (offline ? .disconnected : .current))
        #expect(game.canStepBack)
    }

    /// White's double, just made while a routine check is on its way.
    private func doubleWaitingForACheck() async throws
        -> (game: OnlineGame, service: ScreenTransport, store: DrawPendingStore, double: Task<Void, Never>) {
        let (game, service, store) = try await openFixture("move-history-middle", Self.whiteToMove)
        service.holdingLookups = true
        Task { await game.refresh(polling: true) }
        await service.lookupArrived()
        let double = Task.immediate { await game.offerDouble() }
        #expect(game.connection == .unconfirmed)
        return (game, service, store, double)
    }

    @Test func choosingAPromotionPausesTheArrows() async throws {
        let (game, _, _) = try await openFixture("move-history-middle", [
            "seat": "white", "legalMoves": ["queen", "rook", "bishop", "knight"].map { ["from": "d5", "to": "d6", "promotion": $0] },
        ])
        game.tap(Square("d5")!)
        await game.tapSquare(Square("d6")!)
        #expect(!game.promotionChoices.isEmpty)
        #expect(!game.canStepBack)
        game.cancelPromotion()
        #expect(game.canStepBack)
    }

    @Test(arguments: [
        ["state": "awaitingDouble", "pendingDouble": ["offerer": "white", "responder": "black"]] as [String: any Sendable],
        ["state": "awaitingAutomatic", "pendingAutomatic": [
            "decisionId": "decision-1", "currentStake": 1, "proposedStake": 2, "yourAnswer": NSNull(),
        ] as [String: any Sendable]],
    ])
    func aWaitingDoublePausesTheArrows(waiting: [String: any Sendable]) async throws {
        let (game, _, _) = try await openFixture("move-history-middle", waiting)
        #expect(!game.canStepBack)
        game.stepBack()
        #expect(!game.isLookingBack)
    }

    /// Overrides that make a fixture's game these moves, and the position after them.
    private static func inPlay(_ moves: [String], fen: String) -> [String: Any] {
        ["fen": fen, "moveHistory": moves.map {
            ["from": String($0.prefix(2)), "to": String($0.dropFirst(2).prefix(2))]
        }]
    }

    /// The contract's fixtures of the game `move-history-promotion` ends, by how many of its moves have been made.
    private static let fixtures = [1: "move-accepted", 8: "move-history-middle", 9: "move-history-castling",
                                   11: "move-history-en-passant"]
}
