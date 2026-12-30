import Foundation
import Testing
@testable import Cute

/// The online draw wire seam: the contract's draw fields on a snapshot of a game still in play, and the draw
/// actions' fields.
@Suite struct OnlineDrawWireTests {
    @Test(arguments: ["draw-offered", "draw-recipient-read", "draw-offer-moved", "draw-recipient-read-after-move"])
    func anOpenOfferIsTheSameForBothSeatsBeforeAndAfterTheOffererMovesWithTheGameStillPlaying(name: String) throws {
        let game = try decoded(name).game
        #expect(game.state == .playing)
        #expect(game.pendingDraw == OnlineSnapshot.DrawOffer(offerId: "00000000-0000-4000-8000-000000000501",
                                                             offerer: .white, responder: .black))
        #expect(!game.offerDrawAvailable)
        #expect(!game.drawDeclined)
        #expect(game.legalMoves.isEmpty == (game.position?.sideToMove != game.seat),
                "The seat on move has its moves, whoever's offer is open")
    }

    @Test(arguments: [
        ("draw-declined-offerer-read", OnlineSnapshot.State.playing, false),
        ("draw-declined-by-move-offerer-read", .playing, true),
        ("draw-declined-by-double-offerer-read", .awaitingDouble, false),
    ])
    func theOffererIsToldOfEveryKindOfDecline(name: String, state: OnlineSnapshot.State, mayOffer: Bool) throws {
        let game = try decoded(name).game
        #expect(game.seat == .white)
        #expect(game.state == state)
        #expect(game.pendingDraw == nil)
        #expect(game.drawDeclined)
        #expect(game.offerDrawAvailable == mayOffer, "Whether a draw was declined doesn't say whether to offer again")
    }

    @Test(arguments: ["draw-declined", "draw-declined-by-move", "draw-declined-by-double", "draw-closed-by-automatic",
                      "draw-closed-by-checkmate", "draw-closed-by-resignation", "draw-concession"])
    func theOneWhoDeclinedAndAnyOtherCloseCarryNoOfferAndNoDecline(name: String) throws {
        let game = try decoded(name).game
        #expect(game.pendingDraw == nil)
        #expect(!game.drawDeclined)
    }

    @Test func anAgreedDrawIsOnTheOfferersMoveWithHalfTheStakeEach() throws {
        let reply = try decoded("draw-accepted")
        #expect(reply.game.state == .betweenGames)
        #expect(reply.game.pendingDraw == nil)
        #expect(reply.game.result == .draw(.agreement))
        #expect(reply.game.award == .split(1))
        #expect(reply.game.match[.white] == Points(halves: 1))
        #expect(reply.game.match[.black] == Points(halves: 1))
        #expect(reply.game.match.readiness == OnlineMatch.Readiness(white: false, black: false))
        #expect(reply.game.position == Position(fen: "rnbqkbnr/pppppppp/8/8/8/5N2/PPPPPPPP/RNBQKB1R b KQkq - 1 1"),
                "The draw is agreed on the board with White's move since offering")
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

    @Test(arguments: [
        (["pendingDraw": #"{"offerId": "", "offerer": "white", "responder": "black"}"#], "An answer names its offer"),
        (["pendingDraw": #"{"offerer": "white", "responder": "black"}"#], "An answer names its offer"),
        (["pendingDraw": #"{"offerId": "offer-1", "offerer": "red", "responder": "black"}"#], "An unknown colour"),
        (["state": "\"awaitingDouble\"", "pendingDraw": #"{"offerId": "offer-1", "offerer": "white", "responder": "black"}"#],
         "An offer is open only while the game is in play"),
    ] as [([String: String], Comment)])
    func rejectsADrawOfferItCantTranslate(changes: [String: String], reason: Comment) {
        #expect(throws: (any Error).self, reason) { try reply(changes) }
    }

    @Test func anOfferNamesOnlyItsGameAndAnAnswerNamesItsOffer() throws {
        let offer = OnlineAction(actionId: "0f0f7a3c-0d7a-4f0e-9a3c-1c0a5c4a1b12",
                                 gameId: "00000000-0000-4000-8000-000000000101", expectedRevision: 1,
                                 kind: "offerDraw", from: nil, to: nil, promotion: nil)
        #expect(Set(try fields(offer).keys) == ["actionId", "gameId", "expectedRevision", "kind"])

        for kind in ["acceptDraw", "declineDraw"] {
            let answer = OnlineAction(actionId: "0f0f7a3c-0d7a-4f0e-9a3c-1c0a5c4a1b15",
                                      gameId: "00000000-0000-4000-8000-000000000101", expectedRevision: 2,
                                      kind: kind, from: nil, to: nil, promotion: nil, offerId: "offer-1")
            let sent = try fields(answer)
            #expect(Set(sent.keys) == ["actionId", "gameId", "expectedRevision", "kind", "offerId"])
            #expect(sent["offerId"] as? String == "offer-1")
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
        "pendingDraw": "null", "offerDrawAvailable": "true", "drawDeclined": "false", "result": "null",
        "legalMoves": "[]", "moveHistory": "[]", "pendingAutomatic": "null", "automaticOutcome": "null",
        "clocks": #"{"remainingMs": {"white": 600000, "black": 600000}, "running": null}"#,
        "names": #"{"white": "Ada", "black": "Grace"}"#,
        "match": #"{"id":"match-1","target":15,"scoreHalfPoints":{"white":0,"black":0},"ready":null,"result":null}"#,
    ]
    game.merge(changes) { $1 }
    let body = "{" + game.map { "\(json($0.key)): \($0.value)" }.joined(separator: ", ") + "}"
    let data = Data(#"{"seat": \#(json(seat)), "game": \#(body)}"#.utf8)
    return try JSONDecoder().decode(OnlineGameReply.self, from: data)
}

private final class OnlineDrawWireFixtureBundle: NSObject {}
