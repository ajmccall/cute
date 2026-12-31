import Foundation
import Testing
import UIKit
@testable import Cute

/// Which haptics an online game gives (online-game#C86), where they turn on what the service says and when it says it.
/// `OnlineHapticsUITests` checks them on the board, with real touches.
@MainActor @Suite struct OnlineHapticTests {
    // MARK: Your move

    @Test func aMoveThatWaitsForACheckGivesItsHapticBeforeTheWaitAndNoneOnceSent() async throws {
        let board = try await Board(Self.after("", seat: "white"))
        board.service.holdingLookups = true
        let check = Task { await board.game.refresh(polling: true) }
        await board.service.lookupArrived()
        board.service.actionGame = try Self.after("e2e4", seat: "white")

        board.game.tap(Square("e2")!)
        let move = Task.immediate { await board.game.tapSquare(Square("e4")!) }
        #expect(board.haptics == 1)
        #expect(board.service.actionsReceived == 0, "The move is still waiting")
        board.service.releaseLookup()
        await check.value
        await move.value
        #expect(board.game.reply?.game.moveHistory.count == 1, "Confirmed")
        #expect(board.haptics == 1)
    }

    /// Activated with no finger on the screen, as VoiceOver does, which XCUITest can't.
    @Test func aMoveMadeWithAScreenReaderGivesOne() async throws {
        let board = try await Board(Self.after(""))
        board.service.actionGame = try Self.after("e2e4")
        let screen = try OnScreen(OnlineBoardScreen(game: board.game, playAgain: {}))
        try await screen.settle()
        for square in ["e2", "e4"] {
            #expect(board.haptics == 0)
            _ = try await screen.element { $0.accessibilityLabel?.hasPrefix("\(square), ") == true }.accessibilityActivate()
            try await screen.settle()
        }
        #expect(board.game.reply?.game.moveHistory.count == 1)
        #expect(board.haptics == 1)
    }

    // MARK: The opponent

    @Test func anUpdateGivesOneOnlyForWhatTheOpponentDid() async throws {
        #expect(try await haptics("black", from: Self.after(""), to: Self.after("e2e4")) == 1)
        #expect(try await haptics("white", from: Self.after(""), to: Self.after("e2e4")) == 0, "Your own move")
    }

    /// How far White's double after 1. e4 e5 has got.
    enum WhitesDouble { case notOffered, offered, taken, declined }

    /// A take, or your own double, never passes for their double. If your double's reply was lost, Retry brings the
    /// double and its answer together.
    @Test(arguments: [
        ("black", .notOffered, .offered, 1, "White doubles"),
        ("white", .notOffered, .offered, 0, "Your own double"),
        ("white", .offered, .taken, 1, "Black takes"),
        ("black", .offered, .taken, 0, "Your own take"),
        ("white", .offered, .declined, 1, "Black declines"),
        ("black", .offered, .declined, 0, "Your own decline"),
        ("white", .notOffered, .taken, 1, "Black took, after a lost reply"),
        ("white", .notOffered, .declined, 1, "Black declined, after a lost reply"),
    ] as [(String, WhitesDouble, WhitesDouble, Int, String)])
    func theirDoubleAndTheirAnswerToYoursEachGiveOne(seat: String, from before: WhitesDouble, to after: WhitesDouble,
                                                     expected: Int, what: String) async throws {
        #expect(try await haptics(seat, from: Self.game(before), to: Self.game(after)) == expected, "\(what)")
    }

    /// A double can stop waiting because the opponent left.
    @Test func theirLeavingWhileYourDoubleWaitsGivesNone() async throws {
        let left = try matchOver(Self.after("e2e4 e7e5", ["revision": 5]), winner: "white", concession: true)
        #expect(try await haptics("white", from: Self.game(.offered), to: left) == 0)
    }

    /// Seats swap and the moves start again, and the update that starts the next game can already hold its first move.
    @Test(arguments: [("", 0), ("e2e4", 1)])
    func theNextGameGivesOneOnlyForTheOpponentsFirstMove(moves: String, expected: Int) async throws {
        let board = try await Board(Self.over(Self.after("e2e4 e7e5 g1f3"), winner: "white", "resignation"))
        let next = "00000000-0000-4000-8000-000000000102"
        board.service.game = try Self.after(moves, seat: "black", ["id": next, "revision": 9])
        await board.game.refresh(polling: true)
        #expect(board.game.reply?.game.id == next)
        #expect(board.haptics == expected)
    }

    /// White runs out of time, on White's phone and on Black's.
    @Test(arguments: ["white", "black"])
    func aLossOnTimeGivesNone(seat: String) async throws {
        let lost = try Self.over(Self.after("e2e4 e7e5", ["revision": 4]), winner: "black", "outOfTime")
        #expect(try await haptics(seat, from: Self.after("e2e4 e7e5"), to: lost) == 0)
    }

    @Test func yourOwnResignationGivesNone() async throws {
        let board = try await Board(Self.after("e2e4 e7e5"))
        board.service.actionGame = try Self.over(Self.after("e2e4 e7e5", ["revision": 4]), winner: "black", "resignation")
        await board.game.resign(try #require(board.game.reply?.game))
        #expect(board.game.reply?.game.state == .betweenGames, "Confirmed")
        #expect(board.haptics == 0)
    }

    @Test func aReplyThatIsntNewerGivesNone() async throws {
        let board = try await Board(Self.after("e2e4 e7e5 g1f3", seat: "black"))
        for moves in ["e2e4", "e2e4 e7e5 g1f3", "e2e4 e7e5 g1f3"] {
            board.service.game = try Self.after(moves, seat: "black")
            await board.game.refresh(polling: true)
        }
        #expect(board.haptics == 0)
    }

    // MARK: Entry, return and Retry

    @Test func whatHappenedWhileThePlayerWasAwayGivesNone() async throws {
        // Their move was made between Online play's check and the board's.
        let board = try await Board(ScreenTransport(game: Self.after("e2e4", seat: "black")), lastRead: Self.after("", seat: "black"))
        #expect(board.haptics == 0)

        board.game.boardWasLeft()
        board.service.game = try Self.after("e2e4 e7e5 g1f3", seat: "black")
        await board.game.refresh()
        #expect(board.game.reply?.game.moveHistory.count == 3)
        #expect(board.haptics == 0, "Returned")
        board.service.game = try Self.after("e2e4 e7e5 g1f3 b8c6 f1c4", seat: "black")
        await board.game.refresh(polling: true)
        #expect(board.haptics == 1, "Back on the board")
    }

    /// The late reply holds only your move, so it isn't where the board opens again.
    @Test func theirMoveWhileThePlayerIsAwayGivesNoneWhenYoursStillWaitsForItsReplyOnReturn() async throws {
        let board = try await Board(Self.after(""))
        board.service.holdingActions = true
        board.service.actionGame = try Self.after("e2e4")
        board.game.tap(Square("e2")!)
        let move = Task { await board.game.tapSquare(Square("e4")!) }
        await board.service.actionArrived()
        #expect(board.haptics == 1, "Your move")

        board.game.boardWasLeft()
        board.service.holdingLookups = true
        let back = Task.immediate { await board.game.refresh() }
        board.service.releaseAction()
        await move.value
        await board.service.lookupArrived()
        board.service.game = try Self.after("e2e4 e7e5")
        board.service.releaseLookup()
        await back.value
        #expect(board.game.reply?.game.moveHistory.count == 2)
        #expect(board.haptics == 1, "Returned")
    }

    /// An app that is only inactive, as under Control Centre, stops reading the game, but nobody has left it.
    @Test func theirMoveWhileTheAppIsInactiveGivesOneOnceItIsRead() async throws {
        let board = try await Board(Self.after("", seat: "black")), clock = TestClock()
        for moves in ["", "e2e4"] {
            board.service.game = try Self.after(moves, seat: "black")
            let active = Task { await board.game.refreshWhileVisible(clock: clock) }
            while clock.sleepers == 0 { await Task.yield() }
            active.cancel()
            await active.value
        }
        #expect(board.haptics == 1)
    }

    @Test func retryOnTheOpenBoardGivesOneForTheirMoveAndNoneForYours() async throws {
        let board = try await Board(Self.after("e2e4 e7e5"))
        board.service.failing = true
        board.game.tap(Square("g1")!)
        await board.game.tapSquare(Square("f3")!)
        #expect(board.game.connection == .disconnected)
        #expect(board.haptics == 1, "Your move")

        // The service played it and Black has answered.
        board.service.failing = false
        board.service.actionGame = try Self.after("e2e4 e7e5 g1f3 b8c6")
        await board.game.refresh()
        #expect(board.game.reply?.game.moveHistory.count == 4)
        #expect(board.haptics == 2)
    }

    @Test func aSavedMoveSentAgainOnEntryGivesNone() async throws {
        let board = try await Board(Self.after("e2e4 e7e5"))
        board.service.failing = true
        board.game.tap(Square("g1")!)
        await board.game.tapSquare(Square("f3")!)
        board.service.failing = false
        board.service.actionGame = try Self.after("e2e4 e7e5 g1f3 b8c6")

        let reopened = try await Board(board.service, board.store, lastRead: Self.after("e2e4 e7e5"))
        #expect(reopened.game.reply?.game.moveHistory.count == 4)
        #expect(reopened.haptics == 0)
    }

    /// The board opens only once an opponent is found, so a move they have made by then is where it starts.
    @Test func theBoardOpeningAfterTheWaitGivesNone() async throws {
        #expect(try await haptics("black", from: Self.after("", ["revision": 0, "state": "waiting"]), to: Self.after("e2e4")) == 0)
    }

    /// How many haptics an open board gives when an update takes it from one state to another.
    private func haptics(_ seat: String, from before: [String: Any], to after: [String: Any]) async throws -> Int {
        let board = try await Board(before.merging(["seat": seat]) { $1 })
        #expect(board.haptics == 0, "Opening the board gives none")
        board.service.game = after.merging(["seat": seat]) { $1 }
        await board.game.refresh(polling: true)
        #expect(board.game.reply?.game.revision == after["revision"] as? Int)
        return board.haptics
    }

    private static func game(_ double: WhitesDouble) throws -> [String: Any] {
        switch double {
        case .notOffered: try after("e2e4 e7e5")
        case .offered: try after("e2e4 e7e5", ["revision": 4, "state": "awaitingDouble",
                                               "pendingDouble": ["offerer": "white", "responder": "black"]])
        case .taken: try after("e2e4 e7e5", ["revision": 5, "stake": 2, "nextDoubler": "black"])
        case .declined: try over(after("e2e4 e7e5", ["revision": 5]), winner: "white", "doubleDeclined")
        }
    }

    /// The game over, between games.
    private static func over(_ game: [String: Any], winner: String, _ reason: String) throws -> [String: Any] {
        let award = ["white": winner == "white" ? 2 : 0, "black": winner == "black" ? 2 : 0]
        return try betweenGames(game.merging([
            "legalMoves": [[String: String]](),
            "result": ["winner": winner, "reason": reason, "awardHalfPoints": award] as [String: Any],
        ]) { $1 }, award: award)
    }

    /// The contract's game after these moves, each a revision, with fields replaced.
    private static func after(_ moves: String, seat: String = "white",
                              _ overrides: [String: Any] = [:]) throws -> [String: Any] {
        let made = moves.split(separator: " ").map { Move(from: Square(String($0.prefix(2)))!, to: Square(String($0.suffix(2)))!) }
        let position = made.reduce(Position.opening) { $0.applying($1) }
        return try fixtureGame("lookup-playing", [
            "seat": seat, "revision": 1 + made.count, "fen": position.fen,
            "moveHistory": made.map { ["from": $0.from.coordinate, "to": $0.to.coordinate] },
        ].merging(overrides) { $1 })
    }
}

/// An online board open on a game, and the haptics it has given.
@MainActor private final class Board {
    let service: ScreenTransport
    let store: DrawPendingStore
    private(set) var game: OnlineGame!
    private(set) var haptics = 0

    convenience init(_ game: [String: Any]) async throws {
        try await self.init(ScreenTransport(game: game), lastRead: game)
    }

    /// `lastRead` is the game as Online play read it before opening the board.
    init(_ service: ScreenTransport, _ store: DrawPendingStore = DrawPendingStore(), lastRead: [String: Any]) async throws {
        self.service = service
        self.store = store
        let read = try JSONDecoder().decode(OnlineSnapshot.self, from: JSONSerialization.data(withJSONObject: lastRead))
        game = try await reopen(service, store, initialReply: OnlineGameReply(seat: read.seat, game: read)) { [unowned self] in
            haptics += 1
        }
    }
}
