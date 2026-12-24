import Foundation
import Testing
@testable import Cute

/// A reply from the online game service, as the app's Game concepts. Each test changes one value of a valid
/// reply, written as the JSON the service sends.
@MainActor @Suite struct OnlineReplyTests {
    @Test(arguments: [
        ("waiting", OnlineSnapshot.State.waiting), ("playing", .playing),
        ("awaitingDouble", .awaitingDouble), ("awaitingAutomatic", .awaitingAutomatic),
        ("betweenGames", .betweenGames), ("matchOver", .matchOver),
    ])
    func translatesEachState(name: String, state: OnlineSnapshot.State) throws {
        #expect(try reply(["state": json(name)]).game.state == state)
    }

    @Test(arguments: [("white", PieceColor.white), ("black", .black)])
    func translatesEachColour(name: String, color: PieceColor) throws {
        let translated = try reply(seat: name, [
            "nextDoubler": json(name),
            "pendingDouble": #"{"offerer": "\#(name)", "responder": "\#(name)"}"#,
        ])
        #expect(translated.seat == color)
        #expect(translated.game.nextDoubler == color)
        #expect(translated.game.pendingDouble == OnlineSnapshot.DoubleOffer(offerer: color, responder: color))
    }

    @Test(arguments: [
        ("white" as String?, "checkmate", GameResult.win(.white, .checkmate)),
        ("black", "resignation", .win(.black, .resignation)),
        ("white", "doubleDeclined", .win(.white, .doubleDeclined)),
        (nil, "stalemate", .draw(.stalemate)),
        (nil, "insufficientMaterial", .draw(.insufficientMaterial)),
        (nil, "agreedDraw", .draw(.agreement)),
    ])
    func translatesEachResultReason(winner: String?, reason: String, result: GameResult) throws {
        let awards = winner == nil ? #"{"white": 2, "black": 2}"# : #"{"white": 4, "black": 4}"#
        let translated = try reply([
            "state": json("betweenGames"),
            "result": #"{"winner": \#(winner.map(json) ?? "null"), "reason": "\#(reason)", "awardHalfPoints": \#(awards)}"#,
        ])
        #expect(translated.game.result == result)
    }

    @Test func translatesTheAwardToTheWinnerOrEachPlayer() throws {
        let win = try reply(["result": #"{"winner": "black", "reason": "checkmate", "awardHalfPoints": {"white": 0, "black": 8}}"#])
        #expect(win.game.award == .win(.black, 4))
        let draw = try reply(["result": #"{"winner": null, "reason": "stalemate", "awardHalfPoints": {"white": 1, "black": 1}}"#])
        #expect(draw.game.award == .split(1))
        #expect(try reply().game.result == nil)
        #expect(try reply().game.award == nil)
    }

    @Test(arguments: [
        ("pawn", PieceKind.pawn), ("knight", .knight), ("bishop", .bishop), ("rook", .rook), ("queen", .queen),
    ])
    func translatesEachCapturedPieceKind(name: String, kind: PieceKind) throws {
        let translated = try reply(["captures": #"{"white": ["\#(name)"], "black": ["\#(name)", "\#(name)"]}"#])
        #expect(translated.game.captures == Captures(white: [kind], black: [kind, kind]))
    }

    @Test(arguments: [("queen", PieceKind.queen), ("rook", .rook), ("bishop", .bishop), ("knight", .knight)])
    func translatesEachPromotionPieceKind(name: String, kind: PieceKind) throws {
        let translated = try reply(["legalMoves": #"[{"from": "a7", "to": "a8", "promotion": "\#(name)"}]"#])
        #expect(translated.game.legalMoves == [Move(from: Square("a7")!, to: Square("a8")!, promotion: kind)])
    }

    @Test func translatesTheMovesOfTheGameSoFar() throws {
        let translated = try reply(["moveHistory": #"[{"from": "e2", "to": "e4", "promotion": null}, {"from": "a7", "to": "a8", "promotion": "knight"}]"#])
        #expect(translated.game.moveHistory == [Move(from: Square("e2")!, to: Square("e4")!),
                                                Move(from: Square("a7")!, to: Square("a8")!, promotion: .knight)])
        #expect(try reply().game.moveHistory.isEmpty)
    }

    @Test func translatesThePositionAndLegalMoves() throws {
        let translated = try reply(["legalMoves": #"[{"from": "e2", "to": "e4"}]"#])
        #expect(translated.game.position == .opening)
        #expect(translated.game.legalMoves == [Move(from: Square("e2")!, to: Square("e4")!)])
        let waiting = try reply(["state": json("waiting"), "fen": "null", "inCheck": "null"])
        #expect(waiting.game.position == nil)
    }

    @Test func translatesTheAutomaticAnswerAndItsStakes() throws {
        let answered = try reply(["state": json("awaitingAutomatic"),
                                  "pendingAutomatic": #"{"decisionId": "decision-1", "currentStake": 1, "proposedStake": 2, "yourAnswer": "continue"}"#])
        #expect(answered.game.pendingAutomatic?.yourAnswer == .continuePlay)
        #expect(answered.game.pendingAutomatic?.currentStake == 1)
        #expect(answered.game.pendingAutomatic?.proposedStake == 2)
        let unanswered = try reply(["state": json("awaitingAutomatic"),
                                    "pendingAutomatic": #"{"decisionId": "decision-1", "currentStake": 1, "proposedStake": 2, "yourAnswer": null}"#])
        #expect(unanswered.game.pendingAutomatic?.yourAnswer == nil)
    }

    @Test func translatesBothChoicesAndTheOutcomesResolution() throws {
        let resolved = try reply(["automaticOutcome": #"{"decisionId": "decision-1", "currentStake": 1, "proposedStake": 2, "choices": {"white": "continue", "black": "stop"}, "outcome": "whiteContinued"}"#])
        #expect(resolved.game.automaticOutcome?.choices.white == .continuePlay)
        #expect(resolved.game.automaticOutcome?.choices.black == .stop)
        #expect(resolved.game.automaticOutcome?.proposedStake == 2)
        #expect(resolved.game.automaticOutcome?.outcome == .whiteContinued)
    }

    @Test(arguments: [
        ("bothContinued", OnlineSnapshot.AutomaticOutcome.Outcome.bothContinued),
        ("whiteContinued", .whiteContinued), ("blackContinued", .blackContinued),
        ("bothStopped", .bothStopped),
    ])
    func translatesEachAutomaticOutcome(name: String, outcome: OnlineSnapshot.AutomaticOutcome.Outcome) throws {
        let resolved = try reply(["automaticOutcome": #"{"decisionId": "decision-1", "currentStake": 1, "proposedStake": 2, "choices": {"white": "stop", "black": "continue"}, "outcome": "\#(name)"}"#])
        #expect(resolved.game.automaticOutcome?.outcome == outcome)
    }

    @Test func holdsTheStakeCap() throws {
        #expect(try reply(["stake": "32"]).game.isAtMaximumStake == false)
        #expect(try reply(["stake": "64"]).game.isAtMaximumStake == true)
    }

    @Test(arguments: [15, 7, 3, 1])
    func translatesEachSupportedMatchTarget(target: Int) throws {
        let match = #"{"id":"match-1","target":\#(target),"scoreHalfPoints":{"white":0,"black":0},"ready":null,"result":null}"#
        let translated = try reply(["match": match])
        #expect(translated.game.match.target == target)
    }

    @Test(arguments: [0, 2, 4, 5, 8, 11, 16, 30])
    func rejectsAnUnsupportedMatchTarget(target: Int) {
        let match = #"{"id":"match-1","target":\#(target),"scoreHalfPoints":{"white":0,"black":0},"ready":null,"result":null}"#
        #expect(throws: OnlineServiceError.self) { try reply(["match": match]) }
    }

    @Test(arguments: [
        Untranslatable("an unknown seat colour", seat: "red"),
        Untranslatable("an unknown state", ["state": json("paused")]),
        Untranslatable("an unknown next doubler", ["nextDoubler": json("red")]),
        Untranslatable("an unknown offerer", ["pendingDouble": #"{"offerer": "red", "responder": "black"}"#]),
        Untranslatable("an unknown responder", ["pendingDouble": #"{"offerer": "white", "responder": "red"}"#]),
        Untranslatable("an unknown reason", ["result": #"{"winner": "white", "reason": "timeout", "awardHalfPoints": {"white": 2, "black": 0}}"#]),
        Untranslatable("an unknown winner", ["result": #"{"winner": "red", "reason": "checkmate", "awardHalfPoints": {"white": 2, "black": 0}}"#]),
        Untranslatable("a draw reason with a winner", ["result": #"{"winner": "white", "reason": "stalemate", "awardHalfPoints": {"white": 2, "black": 0}}"#]),
        Untranslatable("a win reason without a winner", ["result": #"{"winner": null, "reason": "checkmate", "awardHalfPoints": {"white": 1, "black": 1}}"#]),
        Untranslatable("a win award that isn't whole points", ["result": #"{"winner": "white", "reason": "checkmate", "awardHalfPoints": {"white": 3, "black": 0}}"#]),
        Untranslatable("a negative award", ["result": #"{"winner": "white", "reason": "checkmate", "awardHalfPoints": {"white": 2, "black": -2}}"#]),
        Untranslatable("a draw award that differs by colour", ["result": #"{"winner": null, "reason": "stalemate", "awardHalfPoints": {"white": 1, "black": 2}}"#]),
        Untranslatable("an unknown automatic answer", [
            "state": json("awaitingAutomatic"),
            "pendingAutomatic": #"{"decisionId": "decision-1", "currentStake": 1, "proposedStake": 2, "yourAnswer": "maybe"}"#,
        ]),
        Untranslatable("an unknown white choice", [
            "automaticOutcome": #"{"decisionId": "decision-1", "currentStake": 1, "proposedStake": 2, "choices": {"white": "maybe", "black": "stop"}, "outcome": "whiteContinued"}"#,
        ]),
        Untranslatable("an unknown black choice", [
            "automaticOutcome": #"{"decisionId": "decision-1", "currentStake": 1, "proposedStake": 2, "choices": {"white": "continue", "black": "maybe"}, "outcome": "whiteContinued"}"#,
        ]),
        Untranslatable("an unknown automatic outcome", [
            "automaticOutcome": #"{"decisionId": "decision-1", "currentStake": 1, "proposedStake": 2, "choices": {"white": "continue", "black": "stop"}, "outcome": "halfContinued"}"#,
        ]),
        Untranslatable("an unknown captured piece kind", ["captures": #"{"white": ["dragon"], "black": []}"#]),
        Untranslatable("a captured king", ["captures": #"{"white": [], "black": ["king"]}"#]),
        Untranslatable("an unknown promotion piece kind", ["legalMoves": #"[{"from": "a7", "to": "a8", "promotion": "dragon"}]"#]),
        Untranslatable("a promotion to a pawn", ["legalMoves": #"[{"from": "a7", "to": "a8", "promotion": "pawn"}]"#]),
        Untranslatable("a move from no square", ["legalMoves": #"[{"from": "z9", "to": "a8"}]"#]),
        Untranslatable("a move made from no square", ["moveHistory": #"[{"from": "z9", "to": "a8", "promotion": null}]"#]),
        Untranslatable("a position that isn't FEN", ["fen": json("not a position")]),
        Untranslatable("no position once the game has started", ["fen": "null"]),
        Untranslatable("an unknown running Clock", ["clocks": #"{"remainingMs": {"white": 1, "black": 1}, "running": "red"}"#]),
        Untranslatable("a negative time", ["clocks": #"{"remainingMs": {"white": -1, "black": 1}, "running": null}"#]),
        Untranslatable("an empty game ID", ["id": json("")]),
        Untranslatable("a negative revision", ["revision": "-1"]),
    ])
    func rejectsAReplyItCannotTranslate(_ untranslatable: Untranslatable) {
        #expect(throws: OnlineServiceError.self) { try reply(seat: untranslatable.seat, untranslatable.changes) }
    }

    @Test func translatesTheRequestingSeatAndCapturedNames() throws {
        let translated = try reply(seat: "black", ["names": #"{"white": "Ada", "black": "Grace"}"#])
        #expect(translated.seat == .black)
        #expect(translated.game.seat == .black)
        #expect(translated.game.names.name(for: .white) == "Ada")
        #expect(translated.game.names.name(for: .black) == "Grace")
        #expect(translated.game.names.opponentName(of: .black) == "Ada")
        let waiting = try reply(["state": json("waiting"), "names": #"{"white": "Ada", "black": null}"#])
        #expect(waiting.game.names.name(for: .white) == "Ada")
        #expect(waiting.game.names.name(for: .black) == nil)
    }

    @Test func aReplyWhoseWrapperSeatDiffersFromTheSnapshotIsInvalid() {
        #expect(throws: OnlineServiceError.self) {
            try JSONDecoder().decode(OnlineGameReply.self, from: Data(#"{"seat": "black", "game": \#(gameJSON(seat: "white"))}"#.utf8))
        }
    }

    @Test func translatesTheSessionRepliesAndAbsence() throws {
        let created = try JSONDecoder().decode(OnlineSessionReply.self, from: Data(#"{"playerToken": "token", "player": {"name": null}, "suggestedName": "Ada", "game": null}"#.utf8))
        #expect(created.playerToken == "token")
        #expect(created.player.name == nil)
        #expect(created.suggestedName == "Ada")
        let named = try JSONDecoder().decode(OnlineNameReply.self, from: Data(#"{"player": {"name": "Ada"}, "game": null}"#.utf8))
        #expect(named.player.name == "Ada")
        let absent = try JSONDecoder().decode(OnlineGameLookup.self, from: Data(#"{"game": null}"#.utf8))
        #expect(absent.game == nil)
        #expect(throws: OnlineServiceError.self) {
            try JSONDecoder().decode(OnlineSessionReply.self, from: Data(#"{"playerToken": "", "player": {"name": null}, "suggestedName": null, "game": null}"#.utf8))
        }
    }

    @Test func translatesTheSeatOfActionAndCancellationReplies() throws {
        let action = try JSONDecoder().decode(OnlineActionReply.self, from: Data(#"{"acceptedRevision": 3, "seat": "white", "game": \#(gameJSON())}"#.utf8))
        #expect(action.seat == .white)
        let matched = try JSONDecoder().decode(OnlineCancellationReply.self, from: Data(#"{"outcome": "matched", "seat": "white", "game": \#(gameJSON())}"#.utf8))
        #expect(matched.seat == .white)
        #expect(matched.game?.state == .playing)
        let cancelled = try JSONDecoder().decode(OnlineCancellationReply.self, from: Data(#"{"outcome": "cancelled"}"#.utf8))
        #expect(cancelled.seat == nil)
        #expect(throws: OnlineServiceError.self) {
            try JSONDecoder().decode(OnlineActionReply.self, from: Data(#"{"acceptedRevision": 3, "seat": "red", "game": \#(gameJSON())}"#.utf8))
        }
    }
}

/// A valid reply with one value the app can't translate. Its cases are built outside the suite's actor to make
/// each test's arguments, so it and the JSON helper stay nonisolated.
nonisolated struct Untranslatable: Sendable, CustomTestStringConvertible {
    let testDescription: String
    let seat: String
    let changes: [String: String]

    init(_ description: String, seat: String = "white", _ changes: [String: String] = [:]) {
        testDescription = description
        self.seat = seat
        self.changes = changes
    }
}

private nonisolated func json(_ text: String) -> String { "\"\(text)\"" }

/// A playing game at the opening, White to move, with each of `changes` replacing a value by its JSON.
private func gameJSON(seat: String = "white", _ changes: [String: String] = [:]) -> String {
    var game = [
        "id": json("game-1"), "revision": "3", "seat": json(seat), "state": json("playing"),
        "fen": json("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"), "inCheck": "false",
        "captures": #"{"white": [], "black": []}"#, "stake": "1", "nextDoubler": "null", "pendingDouble": "null",
        "pendingDraw": "null", "offerDrawAvailable": "false", "drawDeclined": "false",
        "result": "null", "legalMoves": "[]", "moveHistory": "[]", "pendingAutomatic": "null", "automaticOutcome": "null",
        "clocks": #"{"remainingMs": {"white": 600000, "black": 600000}, "running": null}"#,
        "names": #"{"white": "Ada", "black": "Grace"}"#,
    ]
    game.merge(changes) { $1 }
    let ready = game["state"] == json("betweenGames") ? #"{"white":false,"black":false}"# : "null"
    let result = game["state"] == json("matchOver") ? #"{"reason":"concession","winner":"white"}"# : "null"
    game["match"] = changes["match"] ?? #"{"id":"match-1","target":15,"scoreHalfPoints":{"white":0,"black":0},"ready":\#(ready),"result":\#(result)}"#
    return "{" + game.map { "\(json($0.key)): \($0.value)" }.joined(separator: ", ") + "}"
}

private func replyData(seat: String = "white", _ changes: [String: String] = [:]) -> Data {
    Data(#"{"seat": \#(json(seat)), "game": \#(gameJSON(seat: seat, changes))}"#.utf8)
}

private func reply(seat: String = "white", _ changes: [String: String] = [:]) throws -> OnlineGameReply {
    try JSONDecoder().decode(OnlineGameReply.self, from: replyData(seat: seat, changes))
}
