import Foundation
import Testing
@testable import Cute

/// Online automatic doubles as the board's model sees them: the service's committed decision, this seat's own
/// answer, and the resolution both seats receive. The milestone itself is the service's to evaluate.
@MainActor @Suite struct OnlineAutomaticTests {
    @Test func triggeredMoveShowsTheDecisionAndBlocksEveryOtherGameAction() async throws {
        let game = try await opened("automatic-triggered")
        #expect(game.reply?.game.state == .awaitingAutomatic)
        #expect(game.pendingAutomatic?.currentStake == 1)
        #expect(game.pendingAutomatic?.proposedStake == 2)
        #expect(game.pendingAutomatic?.yourAnswer == nil)
        #expect(game.canAnswerAutomatic)
        #expect(!game.canMove)
        #expect(!game.canResign)
        #expect(!game.canOfferDouble)
        #expect(!game.canAnswerDouble)
        #expect(game.automaticOutcome == nil)
        #expect(game.position != nil, "The triggering position stays on the board")
        #expect(game.reply?.game.captures.white.isEmpty == true)
    }

    @Test(arguments: [OnlineAutomaticAnswer.continuePlay, OnlineAutomaticAnswer.stop])
    func answeringSendsTheDecisionIdentityAndShowsOnlyThisSeatsChoice(answer: OnlineAutomaticAnswer) async throws {
        let transport = try Transport(body: read("automatic-triggered"))
        let store = AutomaticPendingStore()
        let game = try await opened(transport, store: store)
        transport.body = try action(answerReply(answer))
        await game.answerAutomatic(answer)
        let sent = try #require(store.sent.last)
        #expect(sent.kind == "answerAutomatic")
        #expect(sent.decisionId == "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90")
        #expect(sent.answer == answer.rawValue)
        #expect(sent.expectedRevision == 12)
        #expect(store.pending == nil)
        #expect(game.pendingAutomatic?.yourAnswer == answer)
        #expect(!game.canAnswerAutomatic, "A confirmed answer replaces the choices")
        #expect(game.automaticOutcome == nil, "Nothing resolves before the other seat answers")
        #expect(game.reply?.game.state == .awaitingAutomatic)
    }

    @Test func anOpponentsAnswerLeavesThisSeatsChoiceOpen() async throws {
        let game = try await opened("automatic-opponent-read")
        #expect(game.reply?.seat == .black)
        #expect(game.pendingAutomatic?.yourAnswer == nil)
        #expect(game.canAnswerAutomatic, "The opponent answering does not make this seat re-open anything")
        #expect(game.automaticOutcome == nil)
        #expect(game.reply?.game.result == nil)
    }

    @Test func bothContinueResumesTheSamePositionAtDoubleTheStake() async throws {
        let transport = try Transport(body: read("automatic-triggered"))
        let store = AutomaticPendingStore()
        let game = try await opened(transport, store: store)
        transport.body = try action(continuedReply())
        await game.answerAutomatic(.continuePlay)
        #expect(game.reply?.game.state == .playing)
        #expect(game.reply?.game.stake == 2)
        #expect(game.reply?.game.nextDoubler == nil, "The voluntary right is unchanged")
        #expect(game.position?.sideToMove == .black, "The side to move after the triggering move keeps the turn")
        #expect(game.automaticOutcome?.choices.white == .continuePlay)
        #expect(game.automaticOutcome?.choices.black == .continuePlay)
        #expect(game.automaticOutcome?.outcome == .bothContinued)
        #expect(game.pendingAutomatic == nil)
        #expect(!game.canMove, "White answered; Black is to move")
        #expect(game.connection == .current)
    }

    @Test(arguments: [("continue", "stop", "white"), ("stop", "continue", "black"), ("stop", "stop", nil)])
    func aStopResolvesAtTheOldStakeWithBothChoices(white: String, black: String, winner: String?) async throws {
        let transport = try Transport(body: read("automatic-triggered"))
        let game = try await opened(transport, store: AutomaticPendingStore())
        transport.body = try action(resolutionReply(white: white, black: black))
        await game.answerAutomatic(.continuePlay)
        #expect(game.reply?.game.state == .betweenGames)
        // A sole continuing seat wins the old stake as an opponent-stopped automatic double; two stops draw.
        let ending = winner.map { GameResult.win($0 == "white" ? .white : .black, .automaticDouble) }
            ?? .draw(.automaticDouble)
        #expect(game.reply?.game.result == ending)
        #expect(game.reply?.game.stake == 1, "The award is at the old stake")
        #expect(game.automaticOutcome?.choices.white == OnlineAutomaticAnswer(rawValue: white))
        #expect(game.automaticOutcome?.choices.black == OnlineAutomaticAnswer(rawValue: black))
        #expect(game.position != nil, "The position stays on the final board")
        #expect(!game.canResign)
        #expect(!game.canOfferDouble)
    }

    @Test func aLostAnswerReplyRetriesTheSameRequestOnce() async throws {
        let transport = try Transport(body: read("automatic-triggered"))
        let store = AutomaticPendingStore()
        let service = OnlineService(baseURL: try #require(URL(string: "https://example.test")), transport: transport)
        let first = OnlineGame(service: service, matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await first.refresh()
        #expect(first.canAnswerAutomatic)
        transport.failActions = true
        await first.answerAutomatic(.stop)
        #expect(first.connection == .disconnected)
        #expect(first.pendingAutomatic?.yourAnswer == nil, "An unconfirmed answer is not shown as committed")
        #expect(first.reply?.game.state == .awaitingAutomatic)
        let saved = try #require(store.pending)
        transport.failActions = false
        transport.body = try action(read("automatic-first-answer"))
        let reopened = OnlineGame(service: service, matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await reopened.refresh()
        let bodies = transport.requests.filter { $0.httpMethod == "POST" }.compactMap(\.httpBody)
        #expect(bodies.count == 2)
        #expect(bodies.first == bodies.last, "The original request is retried unchanged")
        #expect(store.sent.last?.actionId == saved.actionId)
        #expect(store.pending == nil)
        #expect(reopened.pendingAutomatic?.yourAnswer == .continuePlay)
        #expect(reopened.connection == .current)
    }

    @Test func aLostResolvingAnswerRecoversTheResolutionAfterReopening() async throws {
        let transport = try Transport(body: read("automatic-triggered"))
        let store = AutomaticPendingStore()
        let service = OnlineService(baseURL: try #require(URL(string: "https://example.test")), transport: transport)
        let first = OnlineGame(service: service, matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await first.refresh()
        transport.failActions = true
        await first.answerAutomatic(.continuePlay)
        #expect(first.reply?.game.result == nil)
        transport.failActions = false
        transport.body = try action(read("automatic-resolution"))
        let reopened = OnlineGame(service: service, matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await reopened.refresh()
        let bodies = transport.requests.filter { $0.httpMethod == "POST" }.compactMap(\.httpBody)
        #expect(bodies.count == 2)
        #expect(bodies.first == bodies.last)
        #expect(reopened.reply?.game.result == .win(.white, .automaticDouble))
        #expect(reopened.reply?.game.award == .win(.white, 1), "Awarded at the old stake")
        #expect(reopened.automaticOutcome?.outcome == .whiteContinued)
        #expect(store.pending == nil)
    }

    @Test func anAnswerToAnOlderDecisionIsRejectedAndTheBoardRefreshes() async throws {
        let transport = try Transport(body: read("automatic-triggered"))
        let store = AutomaticPendingStore()
        let game = try await opened(transport, store: store)
        transport.rejectActions = true
        transport.body = try continuedReply()
        await game.answerAutomatic(.continuePlay)
        #expect(store.pending == nil, "A rejected request is not retried against a newer position")
        #expect(game.actionRejected)
        #expect(game.pendingAutomatic == nil)
        #expect(game.reply?.game.state == .playing)
        #expect(game.automaticOutcome?.outcome == .bothContinued)
    }

    @Test func aSeatThatHasAnsweredCannotAnswerTwice() async throws {
        let transport = try Transport(body: read("automatic-first-answer"))
        let store = AutomaticPendingStore()
        let game = try await opened(transport, store: store)
        #expect(game.pendingAutomatic?.yourAnswer == .continuePlay)
        #expect(!game.canAnswerAutomatic)
        await game.answerAutomatic(.stop)
        #expect(transport.requests.filter { $0.httpMethod == "POST" }.isEmpty)
        #expect(store.pending == nil)
    }

    @Test func anOlderReplyNeverReplacesANewerResolvedView() async throws {
        let transport = try Transport(body: try continuedReply())
        let game = try await opened(transport, store: AutomaticPendingStore())
        #expect(game.reply?.game.stake == 2)
        transport.body = try read("automatic-triggered")
        await game.refresh()
        #expect(game.reply?.game.state == .playing)
        #expect(game.reply?.game.stake == 2)
        #expect(game.automaticOutcome?.outcome == .bothContinued)
    }

    @Test func answeringIsNotOfferedOnceTheDecisionHasResolved() async throws {
        let transport = try Transport(body: read("automatic-triggered"))
        let store = AutomaticPendingStore()
        let game = try await opened(transport, store: store)
        transport.body = try continuedReply()
        await game.refresh(polling: true)
        #expect(!game.canAnswerAutomatic)
        await game.answerAutomatic(.stop)
        #expect(store.pending == nil)
        #expect(transport.requests.filter { $0.httpMethod == "POST" }.isEmpty)
    }
}

private func read(_ name: String) throws -> Data {
    let url = try #require(Bundle(for: AutomaticFixtureBundle.self).url(forResource: name, withExtension: "json"))
    let fixture = try #require(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    return try JSONSerialization.data(withJSONObject: #require(fixture["response"]))
}

/// An accepted action's reply: the contract's snapshot plus the revision the action committed.
private func action(_ reply: Data) throws -> Data {
    var object = try #require(JSONSerialization.jsonObject(with: reply) as? [String: Any])
    let game = try #require(object["game"] as? [String: Any])
    object["acceptedRevision"] = game["revision"]
    return try JSONSerialization.data(withJSONObject: object)
}

private func opened(_ name: String) async throws -> OnlineGame {
    try await opened(try Transport(body: read(name)), store: AutomaticPendingStore())
}

private func opened(_ transport: Transport, store: AutomaticPendingStore) async throws -> OnlineGame {
    let service = OnlineService(baseURL: try #require(URL(string: "https://example.test")), transport: transport)
    let game = OnlineGame(service: service, matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
    await game.refresh()
    return game
}

/// The live decision as a seat that has answered reads it, with the choice swapped for the one under test.
private func answerReply(_ answer: OnlineAutomaticAnswer) throws -> Data {
    var reply = try #require(JSONSerialization.jsonObject(with: read("automatic-first-answer")) as? [String: Any])
    var game = try #require(reply["game"] as? [String: Any])
    var decision = try #require(game["pendingAutomatic"] as? [String: Any])
    decision["yourAnswer"] = answer.rawValue
    game["pendingAutomatic"] = decision
    reply["game"] = game
    return try JSONSerialization.data(withJSONObject: reply)
}

/// Both seats continued: the contract's decision resolves to play at twice the old stake.
private func continuedReply() throws -> Data {
    var reply = try #require(JSONSerialization.jsonObject(with: read("automatic-triggered")) as? [String: Any])
    reply["seat"] = "white"
    var game = try #require(reply["game"] as? [String: Any])
    game["seat"] = "white"
    game["state"] = "playing"
    game["revision"] = 13
    game["stake"] = 2
    game["pendingAutomatic"] = NSNull()
    game["automaticOutcome"] = [
        "decisionId": "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90",
        "currentStake": 1, "proposedStake": 2,
        "choices": ["white": "continue", "black": "continue"], "outcome": "bothContinued",
    ]
    reply["game"] = game
    reply["acceptedRevision"] = 13
    return try JSONSerialization.data(withJSONObject: reply)
}

/// The resolved decision: both choices, the outcome, and either the doubled stake or the final result.
private func resolutionReply(white: String, black: String) throws -> Data {
    let continued = white == "continue" && black == "continue"
    let outcome = switch (white, black) {
    case ("continue", "continue"): "bothContinued"
    case ("continue", _): "whiteContinued"
    case (_, "continue"): "blackContinued"
    default: "bothStopped"
    }
    var reply = try #require(JSONSerialization.jsonObject(with: continued ? continuedReply() : read("automatic-resolution")) as? [String: Any])
    reply["seat"] = "white"
    var game = try #require(reply["game"] as? [String: Any])
    game["seat"] = "white"
    var resolution = try #require(game["automaticOutcome"] as? [String: Any])
    resolution["choices"] = ["white": white, "black": black]
    resolution["outcome"] = outcome
    game["automaticOutcome"] = resolution
    if !continued {
        switch outcome {
        case "whiteContinued": game["result"] = ["winner": "white", "reason": "opponentStopped", "awardHalfPoints": ["white": 2, "black": 0]]
        case "blackContinued": game["result"] = ["winner": "black", "reason": "opponentStopped", "awardHalfPoints": ["white": 0, "black": 2]]
        default: game["result"] = ["winner": NSNull(), "reason": "bothStopped", "awardHalfPoints": ["white": 1, "black": 1]]
        }
    }
    reply["game"] = game
    return try JSONSerialization.data(withJSONObject: reply)
}

private final class AutomaticFixtureBundle: NSObject {}

private final class Transport: OnlineTransport {
    var body: Data
    var requests: [URLRequest] = []
    var failActions = false
    var rejectActions = false
    init(body: Data) { self.body = body }
    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        requests.append(request)
        if failActions && request.httpMethod == "POST" { throw URLError(.timedOut) }
        let rejected = rejectActions && request.httpMethod == "POST"
        return (rejected ? Data(#"{"error":"staleRevision"}"#.utf8) : body,
                HTTPURLResponse(url: request.url!, statusCode: rejected ? 409 : 200, httpVersion: nil, headerFields: nil)!)
    }
}

private final class AutomaticPendingStore: OnlinePendingStore {
    private(set) var pending: OnlineAction?
    private(set) var sent: [OnlineAction] = []
    private var cancellationID: String?
    func load() throws -> OnlineAction? { pending }
    func save(_ action: OnlineAction) throws { pending = action; sent.append(action) }
    func clear(_ action: OnlineAction) throws { if pending == action { pending = nil } }
    func cancellation() throws -> String? { cancellationID }
    func saveCancellation(_ id: String) throws { cancellationID = id }
    func clearCancellation() throws { cancellationID = nil }
}
