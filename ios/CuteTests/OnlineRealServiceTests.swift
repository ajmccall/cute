import Foundation
import Testing
@testable import Cute

/// Opt-in, isolated HTTPS service fixture; contains secrets and must never be committed.
@MainActor @Suite struct OnlineRealServiceTests {
    @Test(.enabled(if: Bundle(for: RealFixtureBundle.self).url(forResource: "real-decline", withExtension: "json") != nil))
    func declineFinishesAtOldStakeForBothSeats() async throws {
        let (service, id, white, black) = try realService("real-decline")
        let offerer = OnlineGame(service: service, gameID: id, credential: white, pendingStore: RealPendingStore())
        let responder = OnlineGame(service: service, gameID: id, credential: black, pendingStore: RealPendingStore())
        await offerer.refresh()
        await offerer.offerDouble()
        await responder.refresh()
        #expect(responder.canAnswerDouble)
        await responder.answerDouble(take: false)
        #expect(responder.reply?.game.result?.reason == "doubleDeclined")
        #expect(responder.reply?.game.result?.winner == "white")
        #expect(responder.reply?.game.result?.awardHalfPoints.white == 2)
        #expect(responder.position == .opening)
        let reopened = OnlineGame(service: service, gameID: id, credential: white, pendingStore: RealPendingStore())
        await reopened.refresh()
        #expect(reopened.reply?.game.result?.reason == "doubleDeclined")
        #expect(!reopened.canResign)
        #expect(!reopened.canOfferDouble)
    }

    @Test(.enabled(if: Bundle(for: RealFixtureBundle.self).url(forResource: "real-mate", withExtension: "json") != nil))
    func foolsMateFinishesOnBothSeats() async throws {
        let (service, id, white, black) = try realService("real-mate")
        let first = OnlineGame(service: service, gameID: id, credential: white, pendingStore: RealPendingStore())
        let second = OnlineGame(service: service, gameID: id, credential: black, pendingStore: RealPendingStore())
        for (game, from, to) in [(first, "f2", "f3"), (second, "e7", "e5"), (first, "g2", "g4"), (second, "d8", "h4")] {
            await game.refresh()
            game.tap(try #require(Square(from)))
            await game.move(to: try #require(Square(to)))
            #expect(game.connection == .current)
        }
        #expect(second.reply?.game.result?.reason == "checkmate")
        #expect(second.reply?.game.result?.winner == "black")
        await first.refresh()
        #expect(first.reply?.game.result?.reason == "checkmate")
        #expect(first.reply?.game.result?.awardHalfPoints.black == 2)
        #expect(!first.canResign)
    }

    @Test(.enabled(if: Bundle(for: RealFixtureBundle.self).url(forResource: "real-cube", withExtension: "json") != nil))
    func lostDoubleIsRecoveredAndBothSeatsSeeTakeAndResignation() async throws {
        let url = try #require(Bundle(for: RealFixtureBundle.self).url(forResource: "real-cube", withExtension: "json"))
        let fixture = try #require(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: String])
        let endpointString = try #require(fixture["endpoint"])
        let endpoint = try #require(URL(string: endpointString))
        let id = try #require(fixture["id"]), white = try #require(fixture["white"]), black = try #require(fixture["black"])
        let transport = DropCommittedAction()
        let service = OnlineService(baseURL: endpoint, transport: transport)
        let pending = RealPendingStore()
        let first = OnlineGame(service: service, gameID: id, credential: white, pendingStore: pending)
        await first.refresh()
        #expect(first.connection == .current)
        #expect(first.canOfferDouble)
        await first.offerDouble()
        #expect(first.connection == .disconnected)
        #expect(first.reply?.game.pendingDouble == nil)
        let savedAction = try pending.load()
        let action = try #require(savedAction)
        #expect(action.kind == "offerDouble")
        let blackGame = OnlineGame(service: service, gameID: id, credential: black, pendingStore: RealPendingStore())
        await blackGame.refresh()
        #expect(blackGame.canAnswerDouble)
        let reopened = OnlineGame(service: service, gameID: id, credential: white, pendingStore: pending)
        await reopened.refresh()
        #expect(reopened.reply?.game.revision == 1)
        #expect(reopened.reply?.game.pendingDouble?.responder == "black")
        #expect(try pending.load() == nil)
        await blackGame.answerDouble(take: true)
        #expect(blackGame.reply?.game.stake == 2)
        #expect(blackGame.reply?.game.nextDoubler == "black")
        #expect(blackGame.position?.sideToMove == .white)
        await reopened.refresh()
        #expect(reopened.reply?.game.revision == 2)
        #expect(!reopened.canOfferDouble)
        await reopened.resign()
        #expect(reopened.reply?.game.result?.reason == "resignation")
        #expect(reopened.reply?.game.result?.winner == "black")
        await blackGame.refresh()
        #expect(blackGame.reply?.game.result?.awardHalfPoints.black == 4)
        #expect(blackGame.reply?.game.revision == 3)
    }
}

private func realService(_ name: String) throws -> (OnlineService, String, String, String) {
    let url = try #require(Bundle(for: RealFixtureBundle.self).url(forResource: name, withExtension: "json"))
    let fixture = try #require(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: String])
    let endpoint = try #require(fixture["endpoint"])
    return (OnlineService(baseURL: try #require(URL(string: endpoint)), transport: URLSessionOnlineTransport()),
            try #require(fixture["id"]), try #require(fixture["white"]), try #require(fixture["black"]))
}

private final class RealFixtureBundle: NSObject {}
private final class DropCommittedAction: OnlineTransport {
    private var drop = true
    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        let response = try await URLSessionOnlineTransport().send(request)
        if drop && request.httpMethod == "POST" && response.1.statusCode == 200 {
            drop = false
            throw URLError(.networkConnectionLost)
        }
        return response
    }
}
private final class RealPendingStore: OnlinePendingStore {
    private var action: OnlineAction?
    func load() throws -> OnlineAction? { action }
    func save(_ action: OnlineAction) throws { self.action = action }
    func clear() throws { action = nil }
}
