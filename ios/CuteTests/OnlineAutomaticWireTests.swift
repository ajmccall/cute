import Foundation
import Testing
@testable import Cute

/// The online automatic-double wire seam: what the contract's snapshot carries for one seat and what the
/// answer action puts on the wire.
@Suite struct OnlineAutomaticWireTests {
    @Test func aLiveDecisionCarriesThisSeatsAnswerOnly() async throws {
        let own = try decoded("automatic-first-answer")
        #expect(own.game.state == .awaitingAutomatic)
        #expect(own.game.pendingAutomatic?.decisionId == "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90")
        #expect(own.game.pendingAutomatic?.currentStake == 1)
        #expect(own.game.pendingAutomatic?.proposedStake == 2)
        #expect(own.game.pendingAutomatic?.yourAnswer == .continuePlay)
        #expect(own.game.automaticOutcome == nil)

        let opponent = try decoded("automatic-opponent-read")
        #expect(opponent.seat == .black)
        #expect(opponent.game.pendingAutomatic?.yourAnswer == nil)
        let fields = try #require(JSONSerialization.jsonObject(with: read("automatic-opponent-read")) as? [String: Any])
        let text = String(decoding: try JSONSerialization.data(withJSONObject: fields), as: UTF8.self)
        #expect(!text.contains("continue"), "Another seat's answer is never in this seat's snapshot")
        #expect(!text.contains("automaticOutcome\":{"), "No outcome is disclosed before both answers commit")
    }

    @Test func aResolutionCarriesBothChoicesAndTheOutcome() async throws {
        let reply = try decoded("automatic-resolution")
        #expect(reply.game.automaticOutcome?.choices.white == .continuePlay)
        #expect(reply.game.automaticOutcome?.choices.black == .stop)
        #expect(reply.game.automaticOutcome?.outcome == .whiteContinued)
        #expect(reply.game.pendingAutomatic == nil)
        #expect(reply.game.result == .win(.white, .automaticDouble))
        #expect(reply.game.award == .win(.white, 1))
    }

    @Test func anAnswerActionCarriesOnlyTheContractsFields() async throws {
        let transport = WireTransport(body: try accepted(try read("automatic-first-answer")))
        let service = OnlineService(baseURL: try #require(URL(string: "https://example.test")), transport: transport)
        let action = OnlineAction(actionId: "0f0f7a3c-0d7a-4f0e-9a3c-1c0a5c4a1b12", gameId: "00000000-0000-4000-8000-000000000101", expectedRevision: 11,
                                  kind: "answerAutomatic", from: nil, to: nil, promotion: nil,
                                  decisionId: "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90", answer: "continue")
        _ = try await service.submit(action, playerToken: "private-seat")
        let body = try #require(transport.request?.httpBody)
        let sent = try #require(JSONSerialization.jsonObject(with: body) as? [String: Any])
        #expect(Set(sent.keys) == ["actionId", "gameId", "expectedRevision", "kind", "decisionId", "answer"])
        #expect(sent["kind"] as? String == "answerAutomatic")
        #expect(sent["decisionId"] as? String == "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90")
        #expect(sent["answer"] as? String == "continue")
    }

    @Test func anOrdinaryActionCarriesNoDecisionFields() throws {
        let action = OnlineAction(actionId: "0f0f7a3c-0d7a-4f0e-9a3c-1c0a5c4a1b11", gameId: "00000000-0000-4000-8000-000000000101", expectedRevision: 10,
                                  kind: "move", from: "f1", to: "e2", promotion: nil)
        let sent = try #require(JSONSerialization.jsonObject(with: JSONEncoder().encode(action)) as? [String: Any])
        #expect(Set(sent.keys) == ["actionId", "gameId", "expectedRevision", "kind", "from", "to"])
    }
}

private func read(_ name: String) throws -> Data {
    let url = try #require(Bundle(for: OnlineWireFixtureBundle.self).url(forResource: name, withExtension: "json"))
    let fixture = try #require(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    return try JSONSerialization.data(withJSONObject: #require(fixture["response"]))
}

/// An accepted action's reply: the seat-private snapshot with the revision the answer committed.
private func accepted(_ reply: Data) throws -> Data {
    var object = try #require(JSONSerialization.jsonObject(with: reply) as? [String: Any])
    let game = try #require(object["game"] as? [String: Any])
    object["acceptedRevision"] = game["revision"]
    return try JSONSerialization.data(withJSONObject: object)
}

private func decoded(_ name: String) throws -> OnlineGameReply {
    let data = try read(name)
    if let reply = try? JSONDecoder().decode(OnlineGameReply.self, from: data) { return reply }
    let lookup = try JSONDecoder().decode(OnlineGameLookup.self, from: data)
    let game = try #require(lookup.game)
    return OnlineGameReply(seat: game.seat, game: game)
}

private final class OnlineWireFixtureBundle: NSObject {}

private final class WireTransport: OnlineTransport {
    let body: Data
    private(set) var request: URLRequest?
    init(body: Data) { self.body = body }
    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        self.request = request
        return (body, HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!)
    }
}
