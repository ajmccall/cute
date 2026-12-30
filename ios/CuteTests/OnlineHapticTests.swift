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

    /// A take, or your own double, never passes for their double.
    @Test func theirDoubleAndTheirAnswerToYoursEachGiveOne() async throws {
        let turn = try Self.after("e2e4 e7e5")
        let offered = turn.merging(["revision": 4, "state": "awaitingDouble", "pendingDouble": ["offerer": "white", "responder": "black"]]) { $1 }
        let taken = turn.merging(["revision": 5, "stake": 2, "nextDoubler": "black"]) { $1 }
        let declined = try Self.over(turn.merging(["revision": 5]) { $1 }, winner: "white", "doubleDeclined")
        #expect(try await haptics("black", from: turn, to: offered) == 1, "White doubles")
        #expect(try await haptics("white", from: turn, to: offered) == 0, "Your own double")
        #expect(try await haptics("white", from: offered, to: taken) == 1, "Black takes")
        #expect(try await haptics("black", from: offered, to: taken) == 0, "Your own take")
        #expect(try await haptics("white", from: offered, to: declined) == 1, "Black declines")
        #expect(try await haptics("black", from: offered, to: declined) == 0, "Your own decline")
        // Your double's reply was lost, so Retry brings the double and its answer together.
        #expect(try await haptics("white", from: turn, to: taken) == 1, "Black took")
        #expect(try await haptics("white", from: turn, to: declined) == 1, "Black declined")
    }

    /// A double can stop waiting because the opponent left.
    @Test func theirLeavingWhileYourDoubleWaitsGivesNone() async throws {
        let offered = try Self.after("e2e4 e7e5", [
            "revision": 4, "state": "awaitingDouble", "pendingDouble": ["offerer": "white", "responder": "black"]])
        let left = try Self.after("e2e4 e7e5", ["revision": 5, "state": "matchOver", "match": try Self.match([
            "ready": NSNull(), "result": ["winner": "white", "reason": "concession"]])])
        #expect(try await haptics("white", from: offered, to: left) == 0)
    }

    /// Seats swap and the moves start again, and the update that starts the next game can already hold its first move.
    @Test func theNextGameGivesOneOnlyForTheOpponentsFirstMove() async throws {
        let finished = try Self.over(Self.after("e2e4 e7e5 g1f3"), winner: "white", "resignation")
        let next: [String: Any] = ["id": "00000000-0000-4000-8000-000000000102", "seat": "black"]
        for (moves, expected) in [("", 0), ("e2e4", 1)] {
            let board = try await Board(finished)
            board.service.game = try Self.after(moves, next.merging(["revision": 9]) { $1 })
            await board.game.refresh(polling: true)
            #expect(board.game.reply?.game.id == next["id"] as? String)
            #expect(board.haptics == expected, "\(moves)")
        }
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

    /// The game over, between games.
    private static func over(_ game: [String: Any], winner: String, _ reason: String) throws -> [String: Any] {
        let award = ["white": winner == "white" ? 2 : 0, "black": winner == "black" ? 2 : 0]
        return game.merging([
            "state": "betweenGames", "legalMoves": [[String: String]](),
            "result": ["winner": winner, "reason": reason, "awardHalfPoints": award] as [String: Any],
            "match": try match(["scoreHalfPoints": award, "ready": ["white": false, "black": false]]),
        ]) { $1 }
    }

    /// The contract's match, with fields replaced.
    private static func match(_ overrides: [String: Any]) throws -> [String: Any] {
        try #require(fixtureGame("lookup-playing")["match"] as? [String: Any]).merging(overrides) { $1 }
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
