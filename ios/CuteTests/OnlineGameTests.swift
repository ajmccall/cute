import Foundation
import Testing
@testable import Cute

@MainActor @Suite struct OnlineGameTests {
    @Test func uncertainCancellationRetriesSameRequestAndShowsMatchedGame() async throws {
        var response = try #require(JSONSerialization.jsonObject(with: fixtureResponse("preassigned-seat")) as? [String: Any])
        var waiting = try #require(response["game"] as? [String: Any])
        waiting["state"] = "waiting"
        response["game"] = waiting
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: response))
        let store = PendingTestStore()
        let service = OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport)
        let first = OnlineGame(service: service, gameID: "game-example", credential: "private-seat", pendingStore: store)
        await first.refresh()
        transport.failActions = true
        await first.cancelWaiting()
        #expect(first.connection == .disconnected)
        #expect(store.cancellationID != nil)
        transport.failActions = false
        waiting["state"] = "playing"
        waiting["revision"] = 1
        transport.body = try JSONSerialization.data(withJSONObject: ["outcome": "matched", "seat": "white", "game": waiting])
        let reopened = OnlineGame(service: service, gameID: "game-example", credential: "private-seat", pendingStore: store)
        await reopened.refresh()
        let posts = transport.requests.filter { $0.httpMethod == "POST" }
        #expect(posts.count == 2)
        #expect(posts.first?.httpBody == posts.last?.httpBody)
        #expect(reopened.connection == .current)
        #expect(reopened.reply?.game.state == "playing")
        #expect(store.cancellationID == nil)
    }

    @Test(arguments: ["gameExpired", "gameRemoved"])
    func cancellationReceivesDefinitiveRemoval(code: String) async throws {
        var response = try #require(JSONSerialization.jsonObject(with: fixtureResponse("preassigned-seat")) as? [String: Any])
        var snapshot = try #require(response["game"] as? [String: Any])
        snapshot["state"] = "waiting"
        response["game"] = snapshot
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: response))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: store)
        await game.refresh()
        transport.removalCode = code
        await game.cancelWaiting()
        #expect(game.connection == .unavailable)
        #expect(game.expired == (code == "gameExpired"))
        #expect(game.position == nil)
    }

    @Test func cancellationConfirmsItsOwnOutcome() async throws {
        var response = try #require(JSONSerialization.jsonObject(with: fixtureResponse("preassigned-seat")) as? [String: Any])
        var snapshot = try #require(response["game"] as? [String: Any])
        snapshot["state"] = "waiting"
        response["game"] = snapshot
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: response))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: store)
        await game.refresh()
        transport.body = Data(#"{"outcome":"cancelled"}"#.utf8)
        await game.cancelWaiting()
        #expect(game.connection == .unavailable)
        #expect(game.cancelled)
        #expect(store.cancellationID != nil)
    }

    @Test func lostResignationIsNotShownAsAFinalResult() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("preassigned-seat"))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: store)
        await game.refresh()
        #expect(game.canResign)
        transport.failActions = true
        await game.resign()
        #expect(game.reply?.game.result == nil)
        #expect(game.connection == .disconnected)
        #expect(store.pending?.kind == "resign")
        #expect(!game.canResign)
    }

    @Test func resetIsDistinguishedFromAnUnavailableConnection() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("preassigned-seat"))
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        transport.removed = true
        await game.refresh()
        #expect(game.connection == .unavailable)
        #expect(game.position == nil)
    }

    @Test func expiredWaitingGameIsDistinguishedFromConnectionFailure() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("preassigned-seat"))
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        transport.removalCode = "gameExpired"
        await game.refresh()
        #expect(game.connection == .unavailable)
        #expect(game.expired)
        #expect(game.position == nil)
    }

    @Test(arguments: ["take", "decline"])
    func responderSubmitsOnlyAnUnchangedPendingDouble(kind: String) async throws {
        var response = try #require(JSONSerialization.jsonObject(with: fixtureResponse("preassigned-seat")) as? [String: Any])
        response["seat"] = "black"
        var snapshot = try #require(response["game"] as? [String: Any])
        snapshot["state"] = "awaitingDouble"
        snapshot["pendingDouble"] = ["offerer": "white", "responder": "black"]
        response["game"] = snapshot
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: response))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: store)
        await game.refresh()
        #expect(game.canAnswerDouble)
        #expect(!game.canResign)
        transport.failActions = true
        await game.answerDouble(take: kind == "take")
        #expect(store.pending?.kind == kind)
        #expect(store.pending?.expectedRevision == 0)
        #expect(game.reply?.game.state == "awaitingDouble")
        #expect(!game.canAnswerDouble)
    }

    @Test func openingDoubleIsSavedAndNotShownUntilConfirmed() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("preassigned-seat"))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: store)
        await game.refresh()
        #expect(game.canOfferDouble)
        transport.failActions = true
        await game.offerDouble()
        #expect(store.pending?.kind == "offerDouble")
        #expect(game.reply?.game.pendingDouble == nil)
        #expect(game.connection == .disconnected)
        #expect(!game.canOfferDouble)
    }

    @Test func foregroundRefreshShowsCheckingAndBlocksActionsUntilCurrent() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("preassigned-seat"))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: store)
        await game.refresh()
        game.tap(Square("e2")!)
        transport.holdFetch = true
        let foreground = Task { await game.refresh() }
        while transport.fetchGate == nil { await Task.yield() }
        #expect(game.connection == .checking)
        #expect(game.position == .opening)
        #expect(game.destinations.isEmpty)
        game.tap(Square("e2")!)
        #expect(game.selection == nil)
        let move = Task { await game.move(to: Square("e4")!) }
        await Task.yield()
        transport.fetchGate?.resume()
        await foreground.value
        await move.value
        #expect(game.connection == .current)
        #expect(transport.requests.filter { $0.httpMethod == "POST" }.isEmpty)
    }

    @Test func cancelledOldPollCannotMakeAForegroundRefreshCurrent() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("preassigned-seat"))
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        transport.holdFetch = true
        let oldPoll = Task { await game.refresh(polling: true) }
        while transport.fetchGate == nil { await Task.yield() }
        let oldGate = try #require(transport.fetchGate)
        transport.fetchGate = nil
        oldPoll.cancel()
        game.suspend()
        let foreground = Task { await game.refresh() }
        await Task.yield()
        #expect(game.connection == .checking)
        transport.body = try fixtureResponse("move-accepted")
        transport.holdFetch = true
        oldGate.resume()
        await oldPoll.value
        while transport.fetchGate == nil { await Task.yield() }
        #expect(game.connection == .checking)
        #expect(game.reply?.game.revision == 0)
        transport.fetchGate?.resume()
        await foreground.value
        #expect(game.connection == .current)
        #expect(game.reply?.game.revision == 1)
    }

    @Test func acceptedActionDuringBackgroundCannotBypassForegroundCheck() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("preassigned-seat"))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: store)
        await game.refresh()
        game.tap(Square("e2")!)
        transport.body = try fixtureResponse("move-accepted")
        transport.holdAction = true
        let move = Task { await game.move(to: Square("e4")!) }
        while transport.actionGate == nil { await Task.yield() }
        #expect(game.connection == .unconfirmed)
        game.suspend()
        transport.holdFetch = true
        let foreground = Task { await game.refresh() }
        await Task.yield()
        transport.actionGate?.resume()
        await move.value
        while transport.fetchGate == nil { await Task.yield() }
        #expect(store.pending == nil)
        #expect(game.connection == .checking)
        #expect(game.reply?.game.revision == 0)
        transport.fetchGate?.resume()
        await foreground.value
        #expect(game.connection == .current)
        #expect(game.reply?.game.revision == 1)
        #expect(transport.requests.filter { $0.httpMethod == "POST" }.count == 1)
    }

    @Test(arguments: ["background", "leave board"])
    func pollingStopsWhenTheVisibleActiveTaskEndsAndRestartsOnReturn(reason: String) async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("preassigned-seat"))
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: PendingTestStore())
        let clock = TestPollClock()
        let loop = OnlineRefreshLoop(game: game, clock: clock)
        let active = Task { await loop.run() }
        while clock.waitCount < 1 { await Task.yield() }
        #expect(transport.requests.count == 1)
        clock.advance()
        while clock.waitCount < 2 { await Task.yield() }
        #expect(transport.requests.count == 2)
        active.cancel()
        game.suspend()
        clock.advance()
        await active.value
        #expect(game.connection == .checking)
        #expect(transport.requests.count == 2, "No further request after \(reason)")
        let returned = Task { await loop.run() }
        while clock.waitCount < 3 { await Task.yield() }
        #expect(transport.requests.count == 3)
        returned.cancel()
        clock.advance()
        await returned.value
        #expect(transport.requests.count == 3)
    }

    @Test func moveTappedDuringAnUnchangedPollIsNotLost() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("preassigned-seat"))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), gameID: "game-example", credential: "private-seat", pendingStore: store)
        await game.refresh()
        game.tap(Square("e2")!)
        transport.holdFetch = true
        let polling = Task { await game.refresh(polling: true) }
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
        await game.refresh(polling: true)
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
    var removed = false
    var removalCode: String?
    var failActions = false
    var holdFetch = false
    var holdAction = false
    var fetchGate: CheckedContinuation<Void, Never>?
    var actionGate: CheckedContinuation<Void, Never>?
    init(body: Data) { self.body = body }
    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        requests.append(request)
        if removed || removalCode != nil {
            let body = try JSONSerialization.data(withJSONObject: ["error": removalCode ?? "gameRemoved"])
            return (body, HTTPURLResponse(url: request.url!, statusCode: 410, httpVersion: nil, headerFields: nil)!)
        }
        if failActions && request.httpMethod == "POST" { throw URLError(.timedOut) }
        let captured = body
        if holdFetch && request.httpMethod != "POST" {
            holdFetch = false
            await withCheckedContinuation { fetchGate = $0 }
        }
        if holdAction && request.httpMethod == "POST" {
            holdAction = false
            await withCheckedContinuation { actionGate = $0 }
        }
        let rejected = rejectActions && request.httpMethod == "POST"
        return (rejected ? Data(#"{"error":"staleRevision"}"#.utf8) : captured, HTTPURLResponse(url: request.url!, statusCode: rejected ? 409 : 200, httpVersion: nil, headerFields: nil)!)
    }
}
private final class TestPollClock: OnlinePollingClock {
    var waitCount = 0
    private var gate: CheckedContinuation<Void, Never>?
    func wait() async {
        waitCount += 1
        await withCheckedContinuation { gate = $0 }
    }
    func advance() { let pending = gate; gate = nil; pending?.resume() }
}
private final class PendingTestStore: OnlinePendingStore {
    var pending: OnlineAction?
    var cancellationID: String?
    func cancellation() throws -> String? { cancellationID }
    func saveCancellation(_ id: String) throws { cancellationID = id }
    func clearCancellation() throws { cancellationID = nil }
    var savedActions: [OnlineAction] = []
    var failSave = false
    func load() throws -> OnlineAction? { pending }
    func save(_ action: OnlineAction) throws {
        if failSave { throw URLError(.cannotWriteToFile) }
        savedActions.append(action); pending = action
    }
    func clear() throws { pending = nil }
}
