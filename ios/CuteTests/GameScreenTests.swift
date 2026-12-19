import Foundation
import Testing
@testable import Cute

/// What Pass-and-play's redesigned game screen says, derived from the saved game (docs/schema/local-game.md,
/// Interface text and Component roles): the band above, the band below's one row, the cube, the checked king and the
/// board's summary.
@MainActor
@Suite struct GameScreenTests {
    private func open(_ saved: SavedGame, in storage: TemporaryStorage) throws -> LocalGame {
        try storage.store.save(saved)
        let game = LocalGame(store: storage.store)
        game.open()
        return game
    }

    private func saved(_ fen: String = Position.opening.fen, stake: Int = 1, nextDoubler: PieceColor? = nil,
                       pending: Bool = false, white: Points = 0, black: Points = 0) throws -> SavedGame {
        var saved = SavedGame(position: try #require(Position(fen: fen)), result: nil)
        saved.cube = SavedGame.Cube(stake: stake, nextDoubler: nextDoubler, doublePending: pending)
        saved.matchScore = MatchScore(white: white, black: black)
        return saved
    }

    // MARK: C38, C3

    @Test func playingNamesTheSideToMoveAndCheckUnderIt() throws {
        let storage = try TemporaryStorage()
        // 1. e4 f5 2. Qh5+
        let game = try open(saved("rnbqkbnr/ppppp1pp/8/5p1Q/4P3/8/PPPP1PPP/RNB1KBNR b KQkq -"), in: storage)

        #expect(game.bandAbove == BandAboveContent(headline: "Black to move", caption: "Check",
                                                   spoken: "Black to move. Check."))
        #expect(game.checkedKing == Square("e8"))
        #expect(game.bandBelow == .actions)
        #expect(game.prompt == nil)
        #expect(!game.isBoardLocked)
    }

    @Test func resignAsksFirstWithTheGameOrTheMatchAsItsConsequence() throws {
        let storage = try TemporaryStorage()
        let early = try open(saved(stake: 2), in: storage)
        #expect(early.resignQuestion == ConfirmationContent(
            eyebrow: "Resign", question: "Resign as White?", consequence: "Black wins 2 points and the game.",
            action: "Resign"))
        let late = try open(saved(stake: 2, black: 13), in: try TemporaryStorage())
        #expect(late.resignQuestion.consequence == "Black wins 2 points and the match.")
    }

    @Test func aMatedKingKeepsItsMarkOnTheResult() throws {
        let storage = try TemporaryStorage()
        // Fool's mate, Black to play Qh4#.
        let game = try open(saved("rnbqkbnr/pppp1ppp/8/4p3/6P1/5P2/PPPPP2P/RNBQKBNR b KQkq -"), in: storage)
        game.tap(Square("d8")!)
        game.tap(Square("h4")!)

        #expect(game.checkedKing == Square("e1"))
    }

    @Test func aResignedKingInCheckIsNotMarked() throws {
        let storage = try TemporaryStorage()
        let game = try open(saved("rnbqkbnr/ppppp1pp/8/5p1Q/4P3/8/PPPP1PPP/RNB1KBNR b KQkq -"), in: storage)
        game.resign()

        #expect(game.checkedKing == nil)
    }

    // MARK: C39, C11, C12

    @Test func aWinBelow15SaysGameOverThePointsAndHowFarTheWinnerHasReached() throws {
        let storage = try TemporaryStorage()
        let game = try open(saved("rnbqkbnr/pppp1ppp/8/4p3/6P1/5P2/PPPPP2P/RNBQKBNR b KQkq -", stake: 2,
                                  nextDoubler: .white, white: 9, black: 11), in: storage)
        game.tap(Square("d8")!)
        game.tap(Square("h4")!)

        #expect(game.bandAbove == BandAboveContent(
            eyebrow: "Game over", headline: "Black wins 2 points", reason: "Checkmate. Black reaches 13 of 15.",
            spoken: "Game over. Black wins 2 points. Checkmate. Black reaches 13 of 15."))
        #expect(game.bandBelow == .nextSteps)
        #expect(game.cube == CubeDisplay(stake: 2, place: .strip(.black), state: .held, label: "Final stake 2, to Black."))
    }

    @Test func aDrawSharesTheStakeWithHalvesSpokenInWords() throws {
        let storage = try TemporaryStorage()
        let game = try open(saved(white: 3, black: 4), in: storage)
        game.agreeDraw()

        #expect(game.bandAbove == BandAboveContent(
            eyebrow: "Game over", headline: "Draw: ½ point each", reason: "Draw agreed.",
            spoken: "Game over. Draw: half a point each. Draw agreed."))
        #expect(game.cube == CubeDisplay(stake: 1, place: .strip(.white), state: .held,
                                         label: "Final stake 1, shared: half a point each."))
    }

    @Test(arguments: [
        (GameResult.win(.white, .resignation), "Black resigned."),
        (.win(.black, .doubleDeclined), "White declined the double."),
        (.win(.white, .automaticDouble), "Automatic double: White continued, Black stopped."),
        (.draw(.automaticDouble), "Automatic double: you both stopped."),
        (.draw(.stalemate), "Stalemate."),
        (.draw(.insufficientMaterial), "Insufficient material."),
        (.win(.black, .checkmate), "Checkmate."),
        (.draw(.agreement), "Draw agreed."),
    ])
    func eachEndingHasItsReason(result: GameResult, reason: String) {
        #expect(BoardText.reason(result) == reason)
    }

    @Test func matchOverNamesTheMatchWinnerAndOffersNewMatchAndHome() throws {
        let storage = try TemporaryStorage()
        let game = try open(saved(stake: 4, nextDoubler: .white, pending: true, white: 11, black: 9), in: storage)
        game.declineDouble()

        #expect(game.isMatchOver)
        #expect(game.bandAbove == BandAboveContent(
            eyebrow: "Game over", headline: "White wins the match",
            reason: "Black declined the double. White reaches 15.",
            spoken: "Game over. White wins the match. Black declined the double. White reaches 15."))
        #expect(game.bandBelow == .matchOverSteps)
        #expect(game.cube?.place == .strip(.white))
    }

    @Test func aDrawnMatchGivesBothTotals() throws {
        let storage = try TemporaryStorage()
        let game = try open(saved(stake: 2, nextDoubler: .black, white: 14, black: 14), in: storage)
        game.agreeDraw()

        #expect(game.bandAbove.headline == "Match drawn, 15 to 15")
        #expect(game.bandAbove.reason == "Draw agreed.")
    }

    // MARK: C7, C14, C36

    @Test func aPendingOfferNamesTheResponderAndPutsTakeAndDeclineInTheRow() throws {
        let storage = try TemporaryStorage()
        let game = try open(saved("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq -", stake: 4,
                                  nextDoubler: .black, white: 9, black: 11), in: storage)
        game.offerDouble()

        #expect(game.bandAbove == BandAboveContent(eyebrow: "White to answer", signal: true,
                                                   headline: "Black doubles to 8.",
                                                   spoken: "White to answer. Black doubles to 8."))
        #expect(game.bandBelow == .doubleAnswers(
            take: AnswerContent(label: "Take", consequence: "Play for 8 points"),
            decline: AnswerContent(label: "Decline", consequence: "Black wins 4 points and the match")))
        #expect(game.prompt == "White to answer. Black doubles to 8. Take: play for 8 points. "
            + "Decline: Black wins 4 points and the match.")
        #expect(game.isBoardLocked)
        #expect(game.cube == CubeDisplay(stake: 8, place: .centre, state: .offered,
                                         label: "Doubling cube at 8, in the middle of the board, offered.",
                                         control: .answer(responder: .white, offerer: .black)))
    }

    @Test func anAutomaticDoubleAsksEachPlayerPrivatelyTheSameWay() throws {
        let storage = try TemporaryStorage()
        var pending = try saved("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq -")
        pending.automaticPending = true
        pending.openingMilestoneUsed = true
        let game = try open(pending, in: storage)

        let white = BandAboveContent(eyebrow: "White, choose privately", signal: true, headline: "Automatic double",
                                     reason: "If only one of you continues, they win 1 point.",
                                     spoken: "White, choose privately. Automatic double. If only one of you continues, they win 1 point.")
        #expect(game.bandAbove == white)
        #expect(game.bandBelow == .automaticAnswers(
            continue: AnswerContent(label: "Continue", consequence: "Both continue: play for 2 points"),
            stop: AnswerContent(label: "Stop", consequence: "Both stop: draw, ½ point each",
                                spokenConsequence: "Both stop: draw, half a point each")))
        #expect(game.cube == CubeDisplay(stake: 1, place: .strip(.black), state: .automatic,
                                         label: "Doubling cube at 1, free, about to double automatically."))
        let whitePrompt = game.prompt

        game.answerAutomatic(continuePlaying: false)
        #expect(game.bandAbove.eyebrow == "Black, choose privately")
        #expect(game.prompt == whitePrompt?.replacingOccurrences(of: "White,", with: "Black,"))
    }

    @Test func blacksAutomaticPromptIsTheSameWhicheverAnswerWhiteGave() throws {
        var pending = try saved("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq -")
        pending.automaticPending = true
        pending.openingMilestoneUsed = true
        let continueStorage = try TemporaryStorage(), stopStorage = try TemporaryStorage()
        let afterContinue = try open(pending, in: continueStorage)
        let afterStop = try open(pending, in: stopStorage)

        afterContinue.answerAutomatic(continuePlaying: true)
        afterStop.answerAutomatic(continuePlaying: false)

        #expect(afterContinue.bandAbove.spoken
            == "Black, choose privately. Automatic double. If only one of you continues, they win 1 point.")
        #expect(afterContinue.bandAbove == afterStop.bandAbove)
        #expect(afterContinue.bandBelow == afterStop.bandBelow)
        #expect(afterContinue.prompt == afterStop.prompt)
        #expect(afterContinue.cube == afterStop.cube)
        #expect(afterContinue.sideAtBottom == .black && afterStop.sideAtBottom == .black)
        #expect(afterContinue.boardSummary == afterStop.boardSummary)
    }

    // MARK: C6 place, C31

    @Test func theCubeIsFreeWithTheSideToMoveThenWithTheTaker() throws {
        let storage = try TemporaryStorage()
        let game = try open(saved(), in: storage)

        #expect(game.cube == CubeDisplay(stake: 1, place: .strip(.white), state: .live,
                                         label: "Doubling cube at 1, free.", control: .double))
        game.offerDouble()
        game.takeDouble()
        #expect(game.cube == CubeDisplay(stake: 2, place: .strip(.black), state: .held,
                                         label: "Doubling cube at 2, on Black's side."))
    }

    // MARK: C8

    @Test func afterATakeTheTakerIsNamedUnderTheTurnHeadlineUntilTheNextMove() throws {
        let storage = try TemporaryStorage()
        let game = try open(saved("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq -"), in: storage)
        game.offerDouble()
        game.takeDouble()

        #expect(game.bandAbove == BandAboveContent(headline: "Black to move", caption: "White took 2",
                                                   spoken: "Black to move. White took 2."))
        game.tap(Square("e7")!)
        game.tap(Square("e5")!)
        #expect(game.bandAbove == BandAboveContent(headline: "White to move", spoken: "White to move."))
    }

    @Test func aTakeInCheckIsReadAfterTheCheck() throws {
        let storage = try TemporaryStorage()
        // 1. e4 f5 2. Qh5+: Black, in check, doubles and White takes.
        let game = try open(saved("rnbqkbnr/ppppp1pp/8/5p1Q/4P3/8/PPPP1PPP/RNB1KBNR b KQkq -", stake: 2,
                                  nextDoubler: .black), in: storage)
        game.offerDouble()
        game.takeDouble()

        #expect(game.bandAbove == BandAboveContent(headline: "Black to move", caption: "Check\nWhite took 4",
                                                   spoken: "Black to move. Check. White took 4."))
    }

    @Test func aDeclineOrANewGameNamesNoTaker() throws {
        let storage = try TemporaryStorage()
        let game = try open(saved(), in: storage)
        game.offerDouble()
        game.takeDouble()
        game.newMatch()
        #expect(game.bandAbove.caption == nil)

        game.offerDouble()
        game.declineDouble()
        #expect(game.bandAbove.caption == nil)
    }

    @Test func promotionReplacesTheRowWithCancelKeepingThePawn() throws {
        let storage = try TemporaryStorage()
        let game = try open(saved("3r3k/4P3/8/8/8/8/8/K7 w - -"), in: storage)
        game.tap(Square("e7")!)
        game.tap(Square("e8")!)

        #expect(game.bandAbove.headline == "Promote pawn")
        #expect(game.bandBelow == .cancelPromotion(Square("e7")!))
        #expect(BoardText.promotionCancel(keeping: Square("e7")!) == "Cancel: keep the pawn on e7")
    }

    // MARK: C5

    @Test func aFailedSaveSaysChangeNotSavedAndOffersRetryAlone() throws {
        let storage = try TemporaryStorage()
        let game = try open(saved(), in: storage)
        try FileManager.default.setAttributes([.posixPermissions: 0o555], ofItemAtPath: storage.folder.path)
        game.tap(Square("e2")!)
        game.tap(Square("e4")!)

        #expect(game.bandAbove == BandAboveContent(headline: "Change not saved.", spoken: "Change not saved."))
        #expect(game.bandBelow == .retry)
        #expect(game.position == .opening)
    }

    // MARK: C10, C37

    @Test(arguments: [
        (Points(9), Points(11), "Match to 15 points. White 9 points, Black 11 points."),
        (Points(9.5), Points(0.5), "Match to 15 points. White 9 and a half points, Black half a point."),
        (Points(0), Points(1), "Match to 15 points. White 0 points, Black 1 point."),
    ])
    func theLedgerIsReadAsOnePhraseWithUnits(white: Points, black: Points, spoken: String) {
        #expect(BoardText.ledgerSpoken(MatchScore(white: white, black: black)) == spoken)
    }

    @Test(arguments: [(Points(9), "9"), (Points(4.5), "4½"), (Points(0.5), "½")])
    func theLedgerShowsHalvesAsAGlyph(total: Points, shown: String) {
        #expect(BoardText.ledgerValue(total) == shown)
    }

    @Test func theSummaryNamesMovedPiecesThenEveryOtherOnItsStartingSquare() throws {
        let afterE4 = try #require(Position(fen: "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq -"))
        #expect(BoardText.boardSummary(afterE4, sideAtBottom: .black, headline: "Black to move")
            == "Board, Black at the bottom. Black to move. White pawn on e4; every other piece on its starting square.")
        #expect(BoardText.boardSummary(.opening, sideAtBottom: .white, headline: "White to move")
            == "Board, White at the bottom. White to move. Every piece on its starting square.")
    }

    @Test func afterACaptureTheSummaryNamesEveryPieceWhitesThenBlacks() throws {
        let position = try #require(Position(fen: "4k3/8/8/8/3p4/8/4P3/4K3 w - -"))
        #expect(BoardText.boardSummary(position, sideAtBottom: .white, headline: "Black doubles to 8.")
            == "Board, White at the bottom. Black doubles to 8. White king on e1; White pawn on e2; Black king on e8; Black pawn on d4.")
    }
}
