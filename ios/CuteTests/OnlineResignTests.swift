import Foundation
import Testing
@testable import Cute

/// Online resignation on either Player's turn (online-game#C46, C36 and C73): it belongs to its game, so whatever
/// arrives while a Player is confirming doesn't make it out of date, except what ends or pauses the game.
@MainActor @Suite struct OnlineResignTests {
    @Test(arguments: [
        ("lookup-playing", "white"), ("lookup-playing", "black"),
        ("draw-offered", "white"), ("draw-offer-moved", "white"),
        ("draw-recipient-read", "black"), ("draw-recipient-read-after-move", "black"),
    ])
    func resignIsLiveOnEitherTurnAndWithADrawOfferOpen(name: String, seat: String) async throws {
        let (game, _, _) = try await open(name, ["seat": seat])
        #expect(game.canResign)
    }

    @Test(arguments: ["draw-declined-by-double", "draw-declined-by-double-offerer-read", "draw-closed-by-automatic",
                      "draw-accepted", "draw-concession"])
    func resignPausesWhileADoubleWaitsAndOnceTheGameHasEnded(name: String) async throws {
        let (game, _, _) = try await open(name)
        #expect(!game.canResign)
    }

    @Test func resigningOnTheOpponentsTurnFinishesTheGameWithoutAMove() async throws {
        let (game, service, store) = try await open("lookup-playing", ["seat": "black", "legalMoves": [[String: String]]()])
        service.actionGame = try fixtureGame("resign-on-opponents-turn")
        await game.resign(try #require(game.reply?.game))
        #expect(store.sent.last?.kind == "resign")
        #expect(game.bandAbove.headline == "White wins 1 point")
        #expect(game.bandAbove.reason == "You resigned.")
        #expect(game.position == .opening)
    }

    @Test(arguments: [
        ("lookup-playing", "move-accepted"),
        ("draw-recipient-read", "draw-recipient-read-after-move"),
        ("lookup-playing", "draw-recipient-read"),
        ("draw-offered-by-black", "draw-declined"),
    ])
    func aMoveAnOfferOrAnAnswerThatArrivesWhileConfirmingDoesntStopTheResignation(before: String, after: String) async throws {
        let (game, service, store) = try await open(before, ["seat": "black"])
        let asked = try #require(game.reply?.game)
        service.game = try fixtureGame(after, ["seat": "black", "revision": asked.revision + 1])
        await game.refresh(polling: true)
        #expect(game.reply?.game.revision == asked.revision + 1)
        service.actionGame = try fixtureGame("resign-sent-before-move", ["revision": asked.revision + 2])

        await game.resign(asked)

        #expect(store.sent.map(\.kind) == ["resign"])
        #expect(!game.actionRejected)
        #expect(game.bandAbove.reason == "You resigned.")
    }

    @Test(arguments: ["draw-declined-by-double", "draw-closed-by-automatic", "draw-accepted"])
    func aDoubleAnAutomaticDoubleOrTheEndThatArrivesFirstLeavesNothingResigned(after: String) async throws {
        let (game, service, store) = try await open("draw-offered")
        let asked = try #require(game.reply?.game)
        service.game = try fixtureGame(after, ["seat": "white"])
        await game.refresh(polling: true)
        await game.resign(asked)
        #expect(store.sent.isEmpty)
        #expect(game.reply?.game.revision == service.game["revision"] as? Int)
    }

    @Test func aResignationTheServiceFindsTooLateChangesNothing() async throws {
        let (game, service, store) = try await open("draw-offer-moved")
        service.rejecting = true
        service.game = try fixtureGame("draw-declined-by-double-offerer-read")
        await game.resign(try #require(game.reply?.game))
        #expect(game.reply?.game.state == .awaitingDouble)
        #expect(game.bandAbove.caption == "Action not applied.")
        #expect(store.pending == nil)
    }

    private func open(_ name: String, _ overrides: [String: Any] = [:]) async throws
        -> (game: OnlineGame, service: ScreenTransport, store: DrawPendingStore) {
        let service = ScreenTransport(game: try fixtureGame(name, overrides))
        let store = DrawPendingStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: service),
                              matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat",
                              pendingStore: store)
        await game.refresh()
        return (game, service, store)
    }
}
