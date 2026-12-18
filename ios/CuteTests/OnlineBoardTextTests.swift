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
        #expect(reply.status.map { BoardText.status($0, online: true) } == "Black, answer the double")
    }

    @Test(arguments: [
        ("opponentStopped", "white", 2, 0, "White wins · Opponent stopped at automatic double"),
        ("bothStopped", "", 1, 1, "Draw · Both stopped at automatic double"),
        ("agreedDraw", "", 1, 1, "Draw · Agreed draw"),
        ("checkmate", "black", 2, 0, "Black wins · Checkmate"),
        ("stalemate", "", 1, 1, "Draw · Stalemate"),
    ])
    func theFinalStatusNamesTheResultAndReason(reason: String, winner: String, white: Int, black: Int,
                                               expected: String) throws {
        let reply = OnlineGameReply(seat: .white, game: try finished(reason: reason, winner: winner,
                                                                    white: white, black: black))
        #expect(reply.status.map { BoardText.status($0, online: true) } == expected)
    }

    @Test func theLocalBoardKeepsItsOwnAgreedDrawWording() {
        #expect(BoardText.status(.finished(.draw(.agreement))) == "Draw · Agreement")
        #expect(BoardText.status(.finished(.draw(.agreement)), online: true) == "Draw · Agreed draw")
        #expect(BoardText.announcement(.finished(.draw(.agreement)), award: .split(1), online: true)
                == "Draw · Agreed draw\nEach player earns half a point.")
    }

    @Test func theDrawOfferCopyNamesTheSideAndTheOfferersWaitingStatus() {
        #expect(OnlineBoardText.drawOffered(offerer: .white) == "White offered a draw.")
        #expect(OnlineBoardText.drawOffered(offerer: .black) == "Black offered a draw.")
        #expect(OnlineBoardText.drawWaiting == "Waiting for your opponent to answer the draw offer.")
        #expect(OnlineBoardText.offerDrawAction == "Offer draw")
        #expect(OnlineBoardText.acceptDrawAction == "Accept draw")
        #expect(OnlineBoardText.declineDrawAction == "Decline draw")
        #expect(OnlineBoardText.drawDeclined == "Draw declined.")
        #expect(OnlineBoardText.queueMoveTooLate == "Draw declined. Your move wasn’t played.")
    }

    @Test func theQueuedMoveCopyIdentifiesSquaresAndAnyPromotion() {
        let move = Move(from: Square("g1")!, to: Square("f3")!)
        #expect(OnlineBoardText.moveDescription(move) == "g1 to f3")
        #expect(OnlineBoardText.queuedMove(move) == "Move queued: g1 to f3.")
        let promotion = Move(from: Square("a7")!, to: Square("a8")!, promotion: .knight)
        #expect(OnlineBoardText.moveDescription(promotion) == "a7 to a8, promote to knight")
        #expect(OnlineBoardText.queuedMove(promotion) == "Move queued: a7 to a8, promote to knight.")
        #expect(OnlineBoardText.queueMoveAction == "Queue move")
        #expect(OnlineBoardText.queueConfirmationTitle == "Queue this move?")
        #expect(OnlineBoardText.queueConfirmationEffect
                == "It will play if your opponent declines the draw. You can’t change it after queuing.")
        #expect(OnlineBoardText.queueConfirmationMessage(move)
                == "g1 to f3\nIt will play if your opponent declines the draw. You can’t change it after queuing.")
    }

    @Test func announcementsCarryTheOfferAwardQueueAndAgreedResultAsText() throws {
        let offered = OnlineGameReply(seat: .white, game: try snapshot([
            "state": "awaitingDraw", "pendingDraw": ["offerer": "white", "responder": "black"],
            "legalMoves": [],
        ]))
        #expect(OnlineBoardText.drawOfferAnnouncement(offered)
                == "White offered a draw.\nWaiting for your opponent to answer the draw offer.")
        #expect(OnlineBoardText.queuedMoveAnnouncement(offered) == nil)

        let recipient = OnlineGameReply(seat: .black, game: try snapshot([
            "state": "awaitingDraw", "pendingDraw": ["offerer": "white", "responder": "black"],
            "legalMoves": [],
        ]))
        #expect(OnlineBoardText.drawOfferAnnouncement(recipient)
                == "White offered a draw.\nEach player earns half a point.")

        let queued = OnlineGameReply(seat: .white, game: try snapshot([
            "state": "awaitingDraw", "pendingDraw": ["offerer": "white", "responder": "black"],
            "queuedMove": ["from": "g1", "to": "f3"], "legalMoves": [],
        ]))
        #expect(OnlineBoardText.queuedMoveAnnouncement(queued) == "Move queued: g1 to f3.")
        #expect(OnlineBoardText.drawOfferAnnouncement(queued)
                == "White offered a draw.\nWaiting for your opponent to answer the draw offer.")

        let accepted = OnlineGameReply(seat: .white, game: try finished(reason: "agreedDraw", winner: "",
                                                                        white: 1, black: 1))
        #expect(OnlineBoardText.drawOfferAnnouncement(accepted) == nil)
        #expect(OnlineBoardText.statusAnnouncement(accepted)
                == "Draw · Agreed draw\nEach player earns half a point.")
        #expect(OnlineBoardText.statusAnnouncement(offered) == nil, "No ordinary turn is announced while waiting")
        let moved = OnlineGameReply(seat: .white, game: try snapshot([
            "state": "playing", "offerDrawAvailable": true, "legalMoves": [],
            "fen": "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
        ]))
        #expect(OnlineBoardText.statusAnnouncement(moved) == "White to move")

        let declined = OnlineGameReply(seat: .white, game: try snapshot([
            "state": "playing", "offerDrawAvailable": false, "legalMoves": [],
            "fen": "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
        ]))
        #expect(OnlineBoardText.drawOfferAnnouncement(declined) == "Draw declined.")
        #expect(OnlineBoardText.drawOfferAnnouncement(OnlineGameReply(seat: .white, game: try snapshot())) == nil)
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
