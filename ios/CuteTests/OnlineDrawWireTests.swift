import Foundation
import Testing
@testable import Cute

/// The online draw wire seam: the contract's draw fields on a snapshot, the update that commits a private
/// queued move without advancing the shared revision, and the draw actions' fields.
@Suite struct OnlineDrawWireTests {
    @Test func anOpenOfferCarriesTheSharedOfferAndTheOfferersLegalMoves() throws {
        let reply = try decoded("draw-offered")
        #expect(reply.game.state == .awaitingDraw)
        #expect(reply.game.revision == 2)
        #expect(reply.game.pendingDraw == OnlineSnapshot.DrawOffer(offerer: .white, responder: .black))
        #expect(reply.game.queuedMove == nil)
        #expect(reply.game.offerDrawAvailable == false)
        #expect(reply.game.legalMoves.contains(Move(from: Square("g1")!, to: Square("f3")!)))
        #expect(reply.game.position == .opening, "The offer leaves the committed board unchanged")
    }

    @Test func aConfirmedQueueIsPrivateToTheOffererAndKeepsTheSharedRevision() throws {
        let queued = try decoded("draw-queued")
        #expect(queued.game.revision == 2)
        #expect(queued.game.queuedMove == Move(from: Square("g1")!, to: Square("f3")!))
        #expect(queued.game.legalMoves.isEmpty, "The offerer queues at most one move")

        let recipient = try decoded("draw-recipient-read")
        #expect(recipient.seat == .black)
        #expect(recipient.game.revision == queued.game.revision)
        #expect(recipient.game.pendingDraw == queued.game.pendingDraw)
        #expect(recipient.game.queuedMove == nil)
        #expect(recipient.game.legalMoves.isEmpty)
        #expect(recipient.game.position == queued.game.position)
        let raw = String(decoding: try read("draw-recipient-read"), as: UTF8.self)
        #expect(!raw.contains("f3"), "A recipient's reply cannot disclose the queued destination")
    }

    @Test func aQueuedPromotionKeepsItsChosenPiece() throws {
        let data = try mutated(gameIn("draw-queued")) { game in
            game["queuedMove"] = ["from": "a7", "to": "a8", "promotion": "knight"]
        }
        let reply = try JSONDecoder().decode(OnlineGameReply.self, from: data)
        #expect(reply.game.queuedMove == Move(from: Square("a7")!, to: Square("a8")!, promotion: .knight))
    }

    @Test func anAgreedDrawAwardsHalfTheStakeAndUpdatesTheMatchScore() throws {
        let reply = try decoded("draw-accepted")
        #expect(reply.game.state == .betweenGames)
        #expect(reply.game.pendingDraw == nil)
        #expect(reply.game.queuedMove == nil)
        #expect(reply.game.result == .draw(.agreement))
        #expect(reply.game.award == .split(1))
        #expect(reply.game.match[.white] == Points(halves: 1))
        #expect(reply.game.match[.black] == Points(halves: 1))
        #expect(reply.game.match.readiness == OnlineMatch.Readiness(white: false, black: false))
        #expect(reply.game.position == Position(fen: "rnbqkbnr/pppppppp/8/8/8/5N2/PPPPPPPP/RNBQKB1R b KQkq - 1 1"),
                "The accepted draw is on the unchanged board")
    }

    @Test func anAgreedDrawAtAHigherStakeAwardsItsHalfToEachPlayer() throws {
        let data = try mutated(gameIn("draw-accepted")) { game in
            game["stake"] = 4
            game["result"] = ["winner": NSNull(), "reason": "agreedDraw",
                              "awardHalfPoints": ["white": 4, "black": 4]]
            var match = game["match"] as! [String: Any]
            match["scoreHalfPoints"] = ["white": 9, "black": 5]
            game["match"] = match
        }
        let reply = try JSONDecoder().decode(OnlineGameReply.self, from: data)
        #expect(reply.game.award == .split(4))
        #expect(reply.game.match[.white] == Points(halves: 9))
        #expect(reply.game.match[.black] == Points(halves: 5))
    }

    @Test func aDeclineWithoutAQueuedMoveLeavesTheOffererOnMoveWithoutAnotherOffer() throws {
        let reply = try decoded("draw-declined")
        #expect(reply.seat == .black)
        #expect(reply.game.state == .playing)
        #expect(reply.game.pendingDraw == nil)
        #expect(reply.game.queuedMove == nil)
        #expect(reply.game.result == nil)
        #expect(reply.game.nextDoubler == nil)

        // The offerer's view of a decline with no queued move: same turn, and this turn's offer is spent.
        let offerer = try JSONDecoder().decode(OnlineGameReply.self, from: try mutated(gameIn("draw-offered")) { game in
            game["state"] = "playing"
            game["revision"] = 3
            game["pendingDraw"] = NSNull()
            game["queuedMove"] = NSNull()
            game["offerDrawAvailable"] = false
            game["legalMoves"] = []
        })
        #expect(offerer.game.position?.sideToMove == .white)
        #expect(offerer.game.offerDrawAvailable == false)
    }

    @Test func concessionDuringAnOpenOfferAwardsNothingAndDisclosesNoQueue() throws {
        let reply = try decoded("draw-concession")
        #expect(reply.game.state == .matchOver)
        #expect(reply.game.result == nil)
        #expect(reply.game.pendingDraw == nil)
        #expect(reply.game.queuedMove == nil)
        #expect(reply.game.match.result == .concession(winner: .white))
        let raw = String(decoding: try read("draw-concession"), as: UTF8.self)
        #expect(!raw.contains("f3"))
    }

    @Test func translatesTheDrawOfferAndQueueFieldsAndRejectsADisclosedQueue() throws {
        let offered = try reply([
            "state": json("awaitingDraw"),
            "pendingDraw": #"{"offerer": "white", "responder": "black"}"#,
            "offerDrawAvailable": "false",
        ])
        #expect(offered.game.pendingDraw == OnlineSnapshot.DrawOffer(offerer: .white, responder: .black))
        #expect(try reply(["offerDrawAvailable": "true"]).game.offerDrawAvailable)

        #expect(throws: OnlineServiceError.self) {
            try reply(seat: "black", ["state": json("awaitingDraw"),
                                      "pendingDraw": #"{"offerer": "white", "responder": "black"}"#,
                                      "queuedMove": #"{"from": "g1", "to": "f3"}"#])
        }
        #expect(throws: OnlineServiceError.self) {
            try reply(seat: "black", ["state": json("awaitingDraw"),
                                      "pendingDraw": #"{"offerer": "white", "responder": "black"}"#,
                                      "queuedMove": #"{"from": "g1", "to": "f3"}"#,
                                      "offerDrawAvailable": "false"])
        }
        #expect(throws: OnlineServiceError.self) {
            try reply(["pendingDraw": #"{"offerer": "white", "responder": "black"}"#])
        }
        #expect(throws: OnlineServiceError.self) {
            try reply(["state": json("awaitingDraw"), "pendingDraw": "null", "offerDrawAvailable": "false"])
        }
        #expect(throws: OnlineServiceError.self) {
            try reply(["queuedMove": #"{"from": "g1", "to": "f3"}"#])
        }
        #expect(throws: OnlineServiceError.self) {
            try reply(["state": json("awaitingDraw"), "pendingDraw": #"{"offerer": "red", "responder": "black"}"#])
        }
    }

    @Test func drawActionsCarryOnlyTheContractsFields() throws {
        let offer = OnlineAction(actionId: "0f0f7a3c-0d7a-4f0e-9a3c-1c0a5c4a1b12",
                                 gameId: "00000000-0000-4000-8000-000000000101", expectedRevision: 1,
                                 kind: "offerDraw", from: nil, to: nil, promotion: nil)
        #expect(Set(try fields(offer).keys) == ["actionId", "gameId", "expectedRevision", "kind"])

        let queued = OnlineAction(actionId: "0f0f7a3c-0d7a-4f0e-9a3c-1c0a5c4a1b13",
                                  gameId: "00000000-0000-4000-8000-000000000101", expectedRevision: 2,
                                  kind: "queueMove", from: "a7", to: "a8", promotion: "knight")
        let sent = try fields(queued)
        #expect(Set(sent.keys) == ["actionId", "gameId", "expectedRevision", "kind", "from", "to", "promotion"])
        #expect(sent["kind"] as? String == "queueMove")
        #expect(sent["promotion"] as? String == "knight")

        let plainQueue = OnlineAction(actionId: "0f0f7a3c-0d7a-4f0e-9a3c-1c0a5c4a1b14",
                                      gameId: "00000000-0000-4000-8000-000000000101", expectedRevision: 2,
                                      kind: "queueMove", from: "g1", to: "f3", promotion: nil)
        #expect(Set(try fields(plainQueue).keys) == ["actionId", "gameId", "expectedRevision", "kind", "from", "to"])

        for kind in ["acceptDraw", "declineDraw"] {
            let answer = OnlineAction(actionId: "0f0f7a3c-0d7a-4f0e-9a3c-1c0a5c4a1b15",
                                      gameId: "00000000-0000-4000-8000-000000000101", expectedRevision: 2,
                                      kind: kind, from: nil, to: nil, promotion: nil)
            #expect(Set(try fields(answer).keys) == ["actionId", "gameId", "expectedRevision", "kind"])
        }
    }
}

private func fields(_ action: OnlineAction) throws -> [String: Any] {
    try #require(JSONSerialization.jsonObject(with: JSONEncoder().encode(action)) as? [String: Any])
}

private func read(_ name: String) throws -> Data {
    let url = try #require(Bundle(for: OnlineDrawWireFixtureBundle.self).url(forResource: name, withExtension: "json"))
    let fixture = try #require(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    return try JSONSerialization.data(withJSONObject: #require(fixture["response"]))
}

/// The fixture's game object as mutable JSON.
private func gameIn(_ name: String) throws -> [String: Any] {
    let object = try #require(JSONSerialization.jsonObject(with: read(name)) as? [String: Any])
    return try #require(object["game"] as? [String: Any])
}

/// A copy of `game` with its top-level values changed, as the reply the response's seat would read.
private func mutated(_ game: [String: Any], _ change: (inout [String: Any]) -> Void) throws -> Data {
    var copy = game
    change(&copy)
    let seat = copy["seat"] as? String ?? "white"
    return try JSONSerialization.data(withJSONObject: ["seat": seat, "game": copy])
}

private func decoded(_ name: String) throws -> OnlineGameReply {
    let data = try read(name)
    if let reply = try? JSONDecoder().decode(OnlineGameReply.self, from: data) { return reply }
    let lookup = try JSONDecoder().decode(OnlineGameLookup.self, from: data)
    let game = try #require(lookup.game)
    return OnlineGameReply(seat: game.seat, game: game)
}

private func json(_ text: String) -> String { "\"\(text)\"" }

/// A playing game at the opening with each of `changes` replacing a value by its JSON.
private func reply(seat: String = "white", _ changes: [String: String] = [:]) throws -> OnlineGameReply {
    var game: [String: String] = [
        "id": json("game-1"), "revision": "3", "seat": json(seat), "state": json("playing"),
        "fen": json("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"), "inCheck": "false",
        "captures": #"{"white": [], "black": []}"#, "stake": "1", "nextDoubler": "null", "pendingDouble": "null",
        "pendingDraw": "null", "queuedMove": "null", "offerDrawAvailable": "true", "result": "null",
        "legalMoves": "[]", "pendingAutomatic": "null", "automaticOutcome": "null",
        "names": #"{"white": "Ada", "black": "Grace"}"#,
        "match": #"{"id":"match-1","target":15,"scoreHalfPoints":{"white":0,"black":0},"ready":null,"result":null}"#,
    ]
    game.merge(changes) { $1 }
    let body = "{" + game.map { "\(json($0.key)): \($0.value)" }.joined(separator: ", ") + "}"
    let data = Data(#"{"seat": \#(json(seat)), "game": \#(body)}"#.utf8)
    return try JSONDecoder().decode(OnlineGameReply.self, from: data)
}

private final class OnlineDrawWireFixtureBundle: NSObject {}
