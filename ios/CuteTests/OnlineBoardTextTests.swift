import Foundation
import Testing
@testable import Cute

/// The online board's interface text (docs/schema/online-game.md, Interface text): the opponent by colour and this
/// phone's player as You, never by Player name.
@Suite struct OnlineBoardTextTests {
    @Test func theWaitingIdentityNamesTheCapturedSeatAndColour() {
        #expect(OnlineBoardText.waitingIdentity(side: .white, name: "Ada") == "You are White · Ada")
        #expect(OnlineBoardText.waitingIdentity(side: .black, name: "Grace") == "You are Black · Grace")
    }

    @Test func theOpponentIdentityNamesTheCapturedOpponentAndColour() {
        #expect(OnlineBoardText.opponentIdentity(name: "Grace", side: .black) == "Grace is Black")
        #expect(OnlineBoardText.opponentIdentity(name: "Ada", side: .white) == "Ada is White")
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
}
