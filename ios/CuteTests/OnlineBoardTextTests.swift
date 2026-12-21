import Foundation
import Testing
@testable import Cute

/// The online board's interface text (docs/schema/online-game.md, Interface text): the opponent by colour and this
/// phone's player as You, never by Player name.
@Suite struct OnlineBoardTextTests {
    @Test func theTargetOptionsNamePointsInTheSchemasOrder() {
        #expect(OnlineTarget.allCases == [.fifteen, .seven, .three, .one])
        #expect(OnlineTarget.initial == .fifteen)
        #expect(OnlineTarget.allCases.map(OnlineBoardText.targetOption) == ["15 points", "7 points", "3 points", "1 point"])
    }

    @Test func thePlayAndWaitingCopyMatchesTheSchema() {
        #expect(OnlineBoardText.firstTo == "First to")
        #expect(OnlineBoardText.play == "Play")
        #expect(OnlineBoardText.playAgain == "Play again")
        #expect(OnlineBoardText.waitingForAnOpponent == "Waiting for an opponent")
        #expect(OnlineBoardText.waitingExplanation == "We’ll keep looking for up to 24 hours, even if you leave.")
    }

    @Test(arguments: [(15, "Match to 15", "Match to 15 points"), (7, "Match to 7", "Match to 7 points"),
                      (3, "Match to 3", "Match to 3 points"), (1, "Match to 1", "Match to 1 point")])
    func theMatchTitleNamesTheTargetAndIsSpokenWithPointUnits(target: Int, shown: String, spoken: String) {
        #expect(OnlineBoardText.matchTitle(target: target) == shown)
        #expect(OnlineBoardText.matchTitleSpoken(target: target) == spoken)
    }

    @Test func theOpponentIdentityNamesTheCapturedOpponentAndColour() {
        #expect(OnlineBoardText.opponentIdentity(name: "Grace", side: .black) == "Grace is Black")
        #expect(OnlineBoardText.opponentIdentity(name: "Ada", side: .white) == "Ada is White")
        #expect(OnlineBoardText.opponentIdentity(name: "Ada", side: .black) == "Ada is Black")
    }

    @Test(arguments: [
        (GameResult.win(.white, .resignation), PieceColor.white, "Black resigned."),
        (GameResult.win(.white, .resignation), PieceColor.black, "You resigned."),
        (GameResult.win(.black, .doubleDeclined), PieceColor.black, "White declined your double."),
        (GameResult.win(.black, .doubleDeclined), PieceColor.white, "You declined the double."),
        (GameResult.win(.white, .automaticDouble), PieceColor.white, "Automatic double: you continued, Black stopped."),
        (GameResult.win(.white, .automaticDouble), PieceColor.black, "Automatic double: you stopped, White continued."),
        (GameResult.draw(.automaticDouble), PieceColor.black, "Automatic double: you both stopped."),
        (GameResult.win(.black, .checkmate), PieceColor.white, "Checkmate."),
        (GameResult.draw(.stalemate), PieceColor.white, "Stalemate."),
        (GameResult.draw(.insufficientMaterial), PieceColor.black, "Insufficient material."),
        (GameResult.draw(.agreement), PieceColor.white, "Draw agreed."),
    ])
    func theReasonLineNamesTheOpponentByColourAndThisPlayerAsYou(result: GameResult, seat: PieceColor, text: String) {
        #expect(OnlineBoardText.reason(result, seat: seat) == text)
    }

    @Test func aCubeOnYourStripIsOnYourSideAndTheOpponentsOnTheirColoursSide() {
        #expect(OnlineBoardText.cube(stake: 8, owner: .black, seat: .black, free: false, automatic: false)
                == "Doubling cube at 8, on your side.")
        #expect(OnlineBoardText.cube(stake: 8, owner: .white, seat: .black, free: false, automatic: false)
                == "Doubling cube at 8, on White's side.")
        #expect(OnlineBoardText.cube(stake: 1, owner: .black, seat: .black, free: true, automatic: false)
                == "Doubling cube at 1, free.")
        #expect(OnlineBoardText.cube(stake: 2, owner: .white, seat: .white, free: false, automatic: true)
                == "Doubling cube at 2, on your side, about to double automatically.")
    }

    @Test func theTakeCaptionSaysYouForThisPhonesPlayer() {
        #expect(OnlineBoardText.took(.black, stake: 8, seat: .black) == "You took 8")
        #expect(OnlineBoardText.took(.black, stake: 8, seat: .white) == "Black took 8")
    }

    @Test func theMatchResultDistinguishesReachingTheTargetFromConcession() {
        #expect(OnlineBoardText.matchResult(.targetReached(winner: .white), seat: .white) == "You won the match")
        #expect(OnlineBoardText.matchResult(.targetReached(winner: .white), seat: .black) == "You lost the match")
        #expect(OnlineBoardText.matchResult(.targetReached(winner: nil), seat: .black) == "Match drawn")
        #expect(OnlineBoardText.matchResult(.concession(winner: .black), seat: .black) == "You won by concession")
        #expect(OnlineBoardText.matchResult(.concession(winner: .black), seat: .white) == "You conceded the match")
    }

    @Test func theDrawOfferCopyNamesTheSide() {
        #expect(OnlineBoardText.drawOffered(offerer: .white) == "White offered a draw.")
        #expect(OnlineBoardText.drawOffered(offerer: .black) == "Black offered a draw.")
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
        #expect(OnlineBoardText.moveDescription(promotion) == "a7 to a8, Knight")
        #expect(OnlineBoardText.queuedMove(promotion) == "Move queued: a7 to a8, Knight.")
        #expect(OnlineBoardText.queueMoveAction == "Queue move")
        #expect(OnlineBoardText.queueConfirmationEffect
                == "It will play if your opponent declines the draw. You can’t change it after queuing.")
    }
}
