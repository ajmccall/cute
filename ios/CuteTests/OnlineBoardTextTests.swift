import Foundation
import Testing
@testable import Cute

/// The online board's interface text (docs/schema/online-game.md, Interface text), including the automatic
/// decision and its resolution.
@Suite struct OnlineBoardTextTests {
    private func snapshot(_ overrides: [String: Any] = [:]) throws -> OnlineSnapshot {
        let url = try #require(Bundle(for: OnlineTextFixtureBundle.self).url(forResource: "automatic-triggered", withExtension: "json"))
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
        let sentences = [OnlineBoardText.automaticBothContinueEffect(proposed: 4),
                         OnlineBoardText.automaticOneContinuesEffect(stake: 2),
                         OnlineBoardText.automaticBothStopEffect(stake: 2, spoken: false)]
        #expect(sentences.joined(separator: " ") == BoardText.automaticEffects(stake: 2, spoken: false))
        #expect(OnlineBoardText.automaticBothStopEffect(stake: 1, spoken: true)
                == "If both stop, it’s a draw and each earns half a point.")
    }

    @Test func bothContinuingShowsTheNewStakeInPoints() {
        #expect(OnlineBoardText.automaticContinued(stake: 2) == "Play continues for 2 points.")
    }

    /// No move is legal while the decision waits, so the board announces no turn beside it.
    @Test func theWaitingIdentityNamesTheCapturedSeatAndColour() {
        #expect(OnlineBoardText.waitingIdentity(side: .white, name: "Ada") == "You are White · Ada")
        #expect(OnlineBoardText.waitingIdentity(side: .black, name: "Grace") == "You are Black · Grace")
    }

    @Test func pairedPlayerIdentitiesUseCapturedNamesAndCurrentColours() {
        #expect(OnlineBoardText.playerIdentity(name: "Grace", side: .black) == "Grace is Black")
        #expect(OnlineBoardText.playerIdentity(name: "Ada", side: .white) == "Ada is White")
        #expect(OnlineBoardText.playerIdentity(name: "Ada", side: .black) == "Ada is Black")
    }

    @Test func theStatusIsSuppressedDuringAPendingAutomaticDecision() throws {
        let reply = OnlineGameReply(seat: .white, game: try snapshot())
        #expect(reply.game.state == .awaitingAutomatic)
        #expect(reply.status == nil)
    }

    @Test func theStatusNamesTheResponderDuringAVoluntaryDouble() throws {
        let reply = OnlineGameReply(seat: .black, game: try snapshot(
            ["state": "awaitingDouble", "pendingDouble": ["offerer": "white", "responder": "black"]]
        ))
        #expect(reply.status == .answerDouble(responder: .black))
        #expect(reply.status.map(BoardText.status) == "Black, answer the double")
    }

    @Test(arguments: [
        ("opponentStopped", "white", 2, 0, "White wins · Opponent stopped at automatic double"),
        ("bothStopped", "", 1, 1, "Draw · Both stopped at automatic double"),
        ("checkmate", "black", 2, 0, "Black wins · Checkmate"),
        ("stalemate", "", 1, 1, "Draw · Stalemate"),
    ])
    func theFinalStatusNamesTheResultAndReason(reason: String, winner: String, white: Int, black: Int,
                                               expected: String) throws {
        let reply = OnlineGameReply(seat: .white, game: try finished(reason: reason, winner: winner,
                                                                    white: white, black: black))
        #expect(reply.status.map(BoardText.status) == expected)
    }

    @Test func theAwardNamesTheOldStakeAndSpeaksAHalfInWords() throws {
        let win = try #require(finished(reason: "opponentStopped", winner: "white", white: 2, black: 0).award)
        #expect(win == .win(.white, 1), "Awarded at the old stake")
        #expect(BoardText.award(win, spoken: false) == "White earns 1 point.")
        let draw = try #require(finished(reason: "bothStopped", winner: "", white: 1, black: 1).award)
        #expect(draw == .split(1))
        #expect(BoardText.award(draw, spoken: false) == "Each player earns ½ point.")
        #expect(BoardText.award(draw, spoken: true) == "Each player earns half a point.")
    }

    private func finished(reason: String, winner: String, white: Int, black: Int) throws -> OnlineSnapshot {
        try snapshot(["state": "betweenGames",
                      "match": ["id": "match-1", "target": 15, "scoreHalfPoints": ["white": white, "black": black],
                                "ready": ["white": false, "black": false], "result": NSNull()],
                      "result": ["winner": winner.isEmpty ? NSNull() : winner as Any, "reason": reason,
                                 "awardHalfPoints": ["white": white, "black": black]]])
    }
}

private final class OnlineTextFixtureBundle: NSObject {}
