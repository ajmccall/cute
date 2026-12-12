import Foundation
import Testing
@testable import Cute

/// The online board's interface text (docs/schema/online-game.md, Interface text), including the automatic
/// decision and its resolution.
@Suite struct OnlineBoardTextTests {
    private func snapshot(_ overrides: [String: Any] = [:]) throws -> OnlineSnapshot {
        let url = try #require(Bundle(for: OnlineTextFixtureBundle.self).url(forResource: "automatic-decision", withExtension: "json"))
        let fixture = try #require(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        var reply = try #require(fixture["response"] as? [String: Any])
        var game = try #require(reply["game"] as? [String: Any])
        for (key, value) in overrides { game[key] = value }
        reply["game"] = game
        return try JSONDecoder().decode(OnlineGameReply.self, from: JSONSerialization.data(withJSONObject: reply)).game
    }

    @Test func theDecisionUsesTheGenericTitle() {
        #expect(OnlineBoardText.automaticTitle == "Automatic double")
    }
    @Test func theQuestionNamesTheProposedStakeInPoints() {
        #expect(OnlineBoardText.automaticQuestion(proposed: 2) == "Continue for 2 points?")
    }
    @Test func aConfirmedAnswerIsShownAsThisSeatsChoice() {
        #expect(OnlineBoardText.ownChoice(.continuePlay) == "You chose Continue.")
        #expect(OnlineBoardText.ownChoice(.stop) == "You chose Stop.")
    }
    @Test func waitingNeverNamesTheOpponentsChoice() {
        #expect(OnlineBoardText.automaticWaiting == "Waiting for your opponent to answer.")
    }

    @Test(arguments: [("continue", "continue"), ("continue", "stop"), ("stop", "continue"), ("stop", "stop")])
    func theResolutionNamesBothChoices(white: String, black: String) throws {
        let white = try #require(OnlineAutomaticAnswer(rawValue: white))
        let black = try #require(OnlineAutomaticAnswer(rawValue: black))
        let text = OnlineBoardText.automaticChoices(white: white, black: black)
        #expect(text == "White chose \(OnlineBoardText.choiceName(white)). Black chose \(OnlineBoardText.choiceName(black)).")
    }

    @Test func theThreeConsequenceSentencesAreTheSchemasOneExplanation() {
        let sentences = [OnlineBoardText.automaticBothContinueEffect(stake: 2),
                         OnlineBoardText.automaticOneContinuesEffect(stake: 2),
                         OnlineBoardText.automaticBothStopEffect(stake: 2, spoken: false)]
        #expect(sentences.joined(separator: " ") == BoardText.automaticEffects(stake: 2, spoken: false))
        #expect(OnlineBoardText.automaticBothStopEffect(stake: 1, spoken: true)
                == "If both stop, it’s a draw and each earns half a point.")
    }

    @Test func bothContinuingShowsTheNewStakeInPoints() {
        #expect(OnlineBoardText.automaticContinued(stake: 2) == "Play continues for 2 points.")
    }

    @Test func theStatusKeepsTheTurnDuringAPendingAutomaticDecision() throws {
        let game = try snapshot()
        let fen = try #require(game.fen)
        let position = try #require(Position(fen: fen))
        #expect(OnlineBoardText.status(of: game, seat: "white", position: position) == "Black to move")
    }

    @Test func theStatusNamesTheResponderDuringAVoluntaryDouble() throws {
        let game = try snapshot(["state": "awaitingDouble", "pendingDouble": ["offerer": "white", "responder": "black"]])
        let fen = try #require(game.fen)
        let position = try #require(Position(fen: fen))
        #expect(OnlineBoardText.status(of: game, seat: "black", position: position) == "Black, answer the double")
    }

    @Test(arguments: [
        ("opponentStopped", "white", "White wins · Opponent stopped at automatic double"),
        ("bothStopped", "", "Draw · Both stopped at automatic double"),
        ("checkmate", "black", "Black wins · Checkmate"),
        ("stalemate", "", "Draw · Stalemate")
    ])
    func theFinalStatusNamesTheResultAndReason(reason: String, winner: String, expected: String) throws {
        let game = try snapshot(["state": "finished",
                                 "result": ["winner": winner.isEmpty ? NSNull() : winner as Any, "reason": reason,
                                            "awardHalfPoints": ["white": 2, "black": 0]]])
        let fen = try #require(game.fen)
        let position = try #require(Position(fen: fen))
        #expect(OnlineBoardText.status(of: game, seat: "white", position: position) == expected)
    }

    @Test func theAwardNamesTheOldStakeAndSpeaksAHalfInWords() {
        let win = OnlineSnapshot.Result(winner: "white", reason: "opponentStopped", awardHalfPoints: .init(white: 2, black: 0))
        #expect(OnlineBoardText.award(win, spoken: false) == "White earns 1 point.")
        let draw = OnlineSnapshot.Result(winner: nil, reason: "bothStopped", awardHalfPoints: .init(white: 1, black: 1))
        #expect(OnlineBoardText.award(draw, spoken: false) == "Each player earns ½ point.")
        #expect(OnlineBoardText.award(draw, spoken: true) == "Each player earns half a point.")
    }
}

private final class OnlineTextFixtureBundle: NSObject {}
