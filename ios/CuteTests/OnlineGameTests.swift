import Foundation
import Testing
@testable import Cute

@MainActor @Suite struct OnlineGameTests {
    @Test func moveTappedDuringAnUnchangedPollIsNotLost() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("preassigned-seat"))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: store)
        await game.refresh()
        game.tap(Square("e2")!)
        transport.holdFetch = true
        let polling = Task { await game.refresh() }
        while transport.fetchGate == nil { await Task.yield() }
        #expect(game.connection == .current)
        #expect(game.destinations.contains(Square("e4")!))
        let move = Task { await game.move(to: Square("e4")!) }
        await Task.yield()
        transport.body = try fixtureResponse("move-accepted")
        transport.fetchGate?.resume()
        await polling.value
        await move.value
        #expect(transport.requests.filter { $0.httpMethod == "POST" }.count == 1)
        #expect(game.reply?.game.revision == 1)
    }

    @Test func aWrongTurnSeatCannotSelectEvenIfTheReplyContainsMoves() async throws {
        var response = try #require(JSONSerialization.jsonObject(with: fixtureResponse("preassigned-seat")) as? [String: Any])
        response["seat"] = "black"
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: response))
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        game.tap(Square("e2")!)
        #expect(game.selection == nil)
        #expect(game.destinations.isEmpty)
    }

    @Test(arguments: [
        ("4k3/8/8/8/8/8/8/4K2R w K - 0 1", "e1", "g1"),
        ("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1", "e5", "d6")
    ])
    func specialMovePreviewsComeFromTheService(fen: String, from: String, to: String) async throws {
        var response = try #require(JSONSerialization.jsonObject(with: fixtureResponse("preassigned-seat")) as? [String: Any])
        var snapshot = try #require(response["game"] as? [String: Any])
        snapshot["fen"] = fen
        snapshot["legalMoves"] = [["from": from, "to": to]]
        response["game"] = snapshot
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: response))
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        game.tap(try #require(Square(from)))
        #expect(game.destinations == [try #require(Square(to))])
    }

    @Test func aSnapshotForAnotherGameCannotBecomeTheConfirmedBoard() async throws {
        var response = try #require(JSONSerialization.jsonObject(with: fixtureResponse("preassigned-seat")) as? [String: Any])
        var snapshot = try #require(response["game"] as? [String: Any])
        snapshot["id"] = "different-game"
        response["game"] = snapshot
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: response))
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        #expect(game.reply == nil)
        #expect(game.connection == .disconnected)
    }

    @Test func refreshingAnUnchangedRevisionPreservesAnInProgressSelection() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("preassigned-seat"))
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        game.tap(Square("e2")!)
        await game.refresh()
        #expect(game.selection == Square("e2"))
        #expect(game.destinations.contains(Square("e4")!))
    }

    @Test func failedPendingSaveDoesNotSendTheMove() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("preassigned-seat"))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: store)
        await game.refresh()
        game.tap(Square("e2")!)
        store.failSave = true
        await game.move(to: Square("e4")!)
        #expect(transport.requests.count == 1)
        #expect(store.pending == nil)
        #expect(game.reply?.game.revision == 0)
        #expect(game.connection == .disconnected)
    }

    @Test func lostReplyRetriesTheSameSavedActionAfterReopening() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("preassigned-seat"))
        let store = PendingTestStore()
        let service = OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport)
        let first = OnlineGame(service: service, gameID: "game-example", credential: "private-seat", pendingStore: store)
        await first.refresh()
        first.tap(Square("e2")!)
        transport.failActions = true
        await first.move(to: Square("e4")!)
        #expect(first.reply?.game.revision == 0)
        #expect(first.connection == .disconnected)
        let pending = try #require(store.pending)
        transport.failActions = false
        transport.body = try fixtureResponse("lost-reply-retry")
        let reopened = OnlineGame(service: service, gameID: "game-example", credential: "private-seat", pendingStore: store)
        await reopened.refresh()
        let sentBodies = transport.requests.filter { $0.httpMethod == "POST" }.compactMap(\.httpBody)
        #expect(sentBodies.count == 2)
        #expect(sentBodies.first == sentBodies.last)
        #expect(store.savedActions.first?.actionId == pending.actionId)
        #expect(store.pending == nil)
        #expect(reopened.reply?.game.revision == 1)
    }

    @Test func promotionCanBeCancelledWithoutSubmitting() async throws {
        var reply = try #require(JSONSerialization.jsonObject(with: fixtureResponse("preassigned-seat")) as? [String: Any])
        var snapshot = try #require(reply["game"] as? [String: Any])
        snapshot["fen"] = "4k3/P7/8/8/8/8/8/4K3 w - - 0 1"
        snapshot["legalMoves"] = ["queen", "rook", "bishop", "knight"].map { ["from": "a7", "to": "a8", "promotion": $0] }
        reply["game"] = snapshot
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: reply))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: store)
        await game.refresh()
        game.tap(Square("a7")!)
        await game.move(to: Square("a8")!)
        #expect(game.promotionChoices == [.queen, .rook, .bishop, .knight])
        game.cancelPromotion()
        #expect(game.promotionChoices.isEmpty)
        #expect(store.pending == nil)
        #expect(transport.requests.count == 1)
        #expect(game.position?[Square("a7")!]?.kind == .pawn)
        game.tap(Square("a7")!)
        await game.move(to: Square("a8")!)
        let action = try #require(game.preparePromotion(.knight))
        game.cancelPromotion() // The dialog may dismiss before its async submission starts.
        transport.body = try fixtureResponse("move-accepted")
        await game.submitPreparedPromotion(action)
        #expect(store.savedActions.first?.promotion == "knight")
    }

    @Test func staleMoveIsNotRetriedAgainstANewerRevision() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("preassigned-seat"))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: store)
        await game.refresh()
        game.tap(Square("e2")!)
        transport.body = try fixtureResponse("move-accepted")
        transport.rejectActions = true
        await game.move(to: Square("e4")!)
        #expect(store.pending == nil)
        #expect(game.reply?.game.revision == 1)
        #expect(transport.requests.filter { $0.httpMethod == "POST" }.count == 1)
        #expect(game.actionRejected)
    }

    @Test func movingSendsOnlyAStoredIntentAndShowsTheConfirmedReply() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("preassigned-seat"))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: store)
        await game.refresh()
        game.tap(Square("e2")!)
        transport.body = try fixtureResponse("move-accepted")
        await game.move(to: Square("e4")!)
        #expect(transport.requests.last?.httpMethod == "POST")
        #expect(store.savedActions.count == 1)
        #expect(store.savedActions.first?.expectedRevision == 0)
        #expect(store.pending == nil)
        #expect(game.reply?.game.revision == 1)
        #expect(game.position?[Square("e4")!]?.kind == .pawn)
    }

    @Test func olderRefreshDoesNotReplaceConfirmedNewerRevision() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("move-accepted"))
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        transport.body = try fixtureResponse("preassigned-seat")
        await game.refresh()
        #expect(game.reply?.game.revision == 1)
        #expect(game.position?.sideToMove == .black)
        game.tap(Square("e7")!)
        #expect(game.selection == nil)
    }

    @Test func confirmedOpeningShowsOnlyServerLegalDestinations() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("preassigned-seat"))
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        game.tap(Square("e2")!)
        #expect(game.selection == Square("e2"))
        #expect(game.destinations == Set([Square("e3")!, Square("e4")!]))
        #expect(game.position == .opening)
    }
}

private func fixtureResponse(_ name: String) throws -> Data {
    let url = try #require(Bundle(for: OnlineFixtureBundle.self).url(forResource: name, withExtension: "json"))
    let object = try #require(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    return try JSONSerialization.data(withJSONObject: #require(object["response"]))
}
private final class OnlineFixtureBundle: NSObject {}
private final class OnlineGameTestTransport: OnlineTransport {
    var body: Data
    var requests: [URLRequest] = []
    var rejectActions = false
    var failActions = false
    var holdFetch = false
    var fetchGate: CheckedContinuation<Void, Never>?
    init(body: Data) { self.body = body }
    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        requests.append(request)
        if failActions && request.httpMethod == "POST" { throw URLError(.timedOut) }
        let captured = body
        if holdFetch && request.httpMethod != "POST" {
            holdFetch = false
            await withCheckedContinuation { fetchGate = $0 }
        }
        let rejected = rejectActions && request.httpMethod == "POST"
        return (rejected ? Data(#"{"error":"staleRevision"}"#.utf8) : captured, HTTPURLResponse(url: request.url!, statusCode: rejected ? 409 : 200, httpVersion: nil, headerFields: nil)!)
    }
}
private final class PendingTestStore: OnlinePendingStore {
    var pending: OnlineAction?
    var savedActions: [OnlineAction] = []
    var failSave = false
    func load() throws -> OnlineAction? { pending }
    func save(_ action: OnlineAction) throws {
        if failSave { throw URLError(.cannotWriteToFile) }
        savedActions.append(action); pending = action
    }
    func clear() throws { pending = nil }
}
