import Foundation
import Testing
@testable import Cute

/// What the online board shows, derived from this phone's confirmed game: the band above, the strips' names and tags,
/// the cube's place and state, and the two rows below the board (docs/schema/online-game.md, C9, C10, C35, C36, C39).
@MainActor @Suite struct OnlineGameScreenTests {
    // MARK: Headline, and the Clock of the side to move (online-game#C39)

    @Test func yourTurnReadsYourMoveWithYourClockMarkedAndNoTag() async throws {
        let game = try await board()
        #expect(game.bandAbove.headline == "Your move")
        #expect(game.bandAbove.caption == nil)
        #expect(game.clock(on: .white)?.look == .outlined)
        #expect(game.clock(on: .black)?.look == .plain)
        #expect(game.tag(on: .white) == nil && game.tag(on: .black) == nil)
    }

    @Test func theOpponentsTurnNamesTheirColourWithTheirClockMarkedAndNoTag() async throws {
        let game = try await board(["fen": "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1",
                                    "legalMoves": [[String: String]]()])
        #expect(game.bandAbove.headline == "Black to move")
        #expect(game.clock(on: .black)?.look == .outlined)
        #expect(game.clock(on: .white)?.look == .plain)
        #expect(game.tag(on: .white) == nil && game.tag(on: .black) == nil)
    }

    @Test func checkIsTheCaptionUnderTheHeadlineAndReadWithIt() async throws {
        let game = try await board(seat: "black", ["fen": "4k3/8/8/8/8/8/4r3/4K3 w - - 0 1", "inCheck": true,
                                                   "legalMoves": [[String: String]]()])
        #expect(game.bandAbove.headline == "White to move")
        #expect(game.bandAbove.caption == "Check")
        #expect(game.bandAbove.spoken == "White to move. Check.")
        #expect(game.shown?.checkedKing == Square("e1"))
    }

    // MARK: Strips (online-game#C32)

    @Test func yourStripIsYouAndTheOpponentsCarriesTheirCapturedName() async throws {
        let game = try await board(seat: "black")
        #expect(game.stripName(.black) == StripName(text: "You", spoken: "You, Black, 0 points"))
        #expect(game.stripName(.white) == StripName(text: "Ada is White", alone: "Ada", spoken: "Ada is White, 0 points"))
    }

    // MARK: Match score (online-game#C42)

    @Test func eachPlayersTotalIsOnTheirOwnStripShownWithoutUnitsAndReadWithThem() async throws {
        var match = try #require(try screenSnapshot(seat: "black", [:])["match"] as? [String: Any])
        match["scoreHalfPoints"] = ["white": 19, "black": 1]
        let game = try await board(seat: "black", ["match": match])
        #expect(game.stripScore(.white) == "9½")
        #expect(game.stripScore(.black) == "½")
        #expect(game.stripName(.white).spoken == "Ada is White, 9 and a half points")
        #expect(game.stripName(.black).spoken == "You, Black, half a point")
    }

    @Test(arguments: [15, 7, 3, 1])
    func theTitleNamesTheMatchTarget(target: Int) async throws {
        let match = try match(target: target)
        let game = try await board(["match": match])
        #expect(game.title == "Match to \(target)")
        #expect(game.titleSpoken == OnlineBoardText.matchTitleSpoken(target: target))
    }

    @Test func theConfirmedTargetSurvivesTheNextGameAndColourSwap() async throws {
        let match = try match(target: 7, score: ["white": 2, "black": 0])
        let game = try await board(seat: "black", ["match": match, "revision": 16])
        #expect(game.title == "Match to 7")
        #expect(game.titleSpoken == "Match to 7 points")
        #expect(game.stripScore(.white) == "1")
        #expect(game.stripScore(.black) == "0")
    }

    // MARK: The cube's place on each phone (online-game#C35)

    @Test(arguments: ["white", "black"])
    func atTheStartEachPhoneShowsTheFreeCubeOnItsOwnStrip(seat: String) async throws {
        let game = try await board(seat: seat)
        let own: PieceColor = seat == "white" ? .white : .black
        let cube = try #require(game.cube)
        #expect(cube.place == .strip(own))
        #expect(cube.stake == 1)
        #expect(cube.label == "Doubling cube at 1, free.")
        // Live only for the seat whose turn it is: White moves first.
        #expect(cube.control == (own == .white ? .double : .none))
        #expect(cube.state == (own == .white ? .live : .held))
    }

    @Test func afterYourTakeTheCubeIsOnYourSideAndLiveOnYourTurn() async throws {
        let game = try await board(["stake": 2, "nextDoubler": "white"])
        let cube = try #require(game.cube)
        #expect(cube.place == .strip(.white))
        #expect(cube.label == "Doubling cube at 2, on your side.")
        #expect(cube.control == .double)
    }

    @Test func afterTheOpponentsTakeTheCubeIsOnTheirStripAndHeld() async throws {
        let game = try await board(["stake": 4, "nextDoubler": "black"])
        let cube = try #require(game.cube)
        #expect(cube.place == .strip(.black))
        #expect(cube.label == "Doubling cube at 4, on Black's side.")
        #expect(cube.state == .held)
        #expect(cube.control == .none)
    }

    @Test func atTheTopStakeTheCubeIsNeverLive() async throws {
        let game = try await board(["stake": 64])
        #expect(game.cube?.control == CubeDisplay.Control.none)
        #expect(game.cube?.state == .held)
    }

    @Test(arguments: [("white", true), ("black", false)])
    func whileAnOfferWaitsBothPhonesShowTheCubeInTheCentreAtTheNextStake(seat: String, offerer: Bool) async throws {
        let game = try await board(seat: seat, ["stake": 4, "state": "awaitingDouble",
                                                "pendingDouble": ["offerer": "white", "responder": "black"],
                                                "legalMoves": [[String: String]]()])
        let cube = try #require(game.cube)
        #expect(cube.place == .centre)
        #expect(cube.stake == 8)
        #expect(cube.state == .offered)
        #expect(cube.label == "Doubling cube at 8, in the middle of the board, offered.")
        // Live only for the responder, who answers with it.
        #expect(cube.control == (offerer ? .none : .answer(responder: .black, offerer: .white)))
    }

    @Test func theCubeIsNeverLiveWhileDisconnected() async throws {
        let (game, transport) = try await boardAndService()
        transport.failing = true
        await game.refresh()
        #expect(game.connection == .disconnected)
        #expect(game.cube?.place == .strip(.white))
        #expect(game.cube?.control == CubeDisplay.Control.none)
    }

    @Test func theFinishedBoardShowsTheFinalStakeOnTheWinnersStrip() async throws {
        let game = try await board(seat: "black", try betweenGames([
            "stake": 4, "legalMoves": [[String: String]](),
            "result": ["winner": "black", "reason": "doubleDeclined", "awardHalfPoints": ["white": 0, "black": 8]],
        ], award: ["white": 0, "black": 8]))
        let cube = try #require(game.cube)
        #expect(cube.place == .strip(.black))
        #expect(cube.stake == 4)
        #expect(cube.label == "Final stake 4, to you.")
        #expect(cube.control == .none)
    }

    // MARK: A double (online-game#C9, C10)

    private static let offered: [String: Any] = ["stake": 4, "state": "awaitingDouble",
                                                 "pendingDouble": ["offerer": "white", "responder": "black"],
                                                 "legalMoves": [[String: String]]()]

    @Test func theResponderIsAskedWithTakeAndDeclineAndTheirConsequencesInTheAnswerRow() async throws {
        let game = try await board(seat: "black", Self.offered)
        #expect(game.bandAbove.headline == "White doubles to 8.")
        #expect(game.bandAbove.eyebrow == nil)
        #expect(game.answerRow == .doubleAnswers(
            take: AnswerContent(label: "Take", consequence: "Play for 8 points"),
            decline: AnswerContent(label: "Decline", consequence: "Lose 4 points")))
        #expect(game.prompt == "White doubles to 8. Take: play for 8 points. Decline: lose 4 points.")
        #expect(!game.canResign)
        #expect(game.isBoardLocked)
    }

    @Test func declineSaysAndTheMatchWhenTheAwardWouldTakeTheOffererToTheTarget() async throws {
        var match = try #require(try screenSnapshot(seat: "white", [:])["match"] as? [String: Any])
        match["scoreHalfPoints"] = ["white": 0, "black": 26]
        let game = try await board(["revision": 2, "state": "awaitingDouble", "stake": 2, "legalMoves": [[String: String]](),
                                    "pendingDouble": ["offerer": "black", "responder": "white"], "match": match])
        guard case let .doubleAnswers(_, decline) = game.answerRow else {
            Issue.record("Expected Take and Decline")
            return
        }
        #expect(decline.consequence == "Lose 2 points and the match")
    }

    @Test(arguments: [
        (1, 0, "Lose 1 point and the match"),
        (3, 0, "Lose 1 point"),
        (3, 4, "Lose 1 point and the match"),
        (7, 11, "Lose 1 point"),
        (7, 12, "Lose 1 point and the match"),
        (15, 27, "Lose 1 point"),
        (15, 28, "Lose 1 point and the match"),
    ])
    func declineConsequenceUsesTheActualTarget(target: Int, blackHalfPoints: Int, consequence: String) async throws {
        let match = try match(target: target, score: ["white": 0, "black": blackHalfPoints])
        let game = try await board(seat: "white", ["revision": 2, "state": "awaitingDouble", "stake": 1,
                                                     "legalMoves": [[String: String]](),
                                                     "pendingDouble": ["offerer": "black", "responder": "white"],
                                                     "match": match])
        guard case let .doubleAnswers(_, decline) = game.answerRow else {
            Issue.record("Expected Take and Decline")
            return
        }
        #expect(decline.consequence == consequence)
    }

    @Test(arguments: [
        (1, 0, "Black wins 1 point and the match."),
        (3, 0, "Black wins 1 point and the game."),
        (3, 4, "Black wins 1 point and the match."),
        (7, 11, "Black wins 1 point and the game."),
        (7, 12, "Black wins 1 point and the match."),
        (15, 27, "Black wins 1 point and the game."),
        (15, 28, "Black wins 1 point and the match."),
    ])
    func resignConsequenceUsesTheActualTarget(target: Int, blackHalfPoints: Int, consequence: String) async throws {
        let match = try match(target: target, score: ["white": 0, "black": blackHalfPoints])
        let game = try await board(seat: "white", ["match": match])
        let snapshot = try #require(game.reply?.game)
        #expect(game.resignQuestion(snapshot).consequence == consequence)
    }

    @Test func theTargetDoesNotRestrictDoubling() async throws {
        let match = try match(target: 1)
        let atOne = try await board(["match": match])
        #expect(atOne.canOfferDouble)
        #expect(atOne.cube?.control == .double)
        let high = try await board(["match": match, "stake": 32])
        #expect(high.canOfferDouble)
        #expect(high.cube?.stake == 32)
        #expect(high.cube?.control == .double)
    }

    @Test func theOffererWaitsForTheResponderWithNothingToAnswer() async throws {
        let game = try await board(seat: "white", Self.offered)
        #expect(game.bandAbove.headline == "Waiting for Black")
        #expect(game.bandAbove.caption == "You doubled to 8")
        #expect(game.bandAbove.spoken == "Waiting for Black. You doubled to 8.")
        #expect(game.answerRow == .none)
        #expect(game.prompt == nil)
        #expect(!game.canResign)
        #expect(game.isBoardLocked)
        #expect(game.tag(on: .white) == nil)
    }

    @Test func afterTakingTheTakersPhoneSaysYouTookUntilTheNextMove() async throws {
        let (game, service) = try await boardAndService(seat: "black", Self.offered, action: [
            "revision": 2, "state": "playing", "stake": 8, "nextDoubler": "black", "pendingDouble": NSNull(),
        ])
        await game.answerDouble(take: true)
        #expect(game.bandAbove.headline == "White to move")
        #expect(game.bandAbove.caption == "You took 8")
        #expect(game.cube?.place == .strip(.black))
        #expect(game.cube?.label == "Doubling cube at 8, on your side.")
        // White moves: the caption lasts only until then, and Black's own first move has its own.
        var moved = service.game
        moved["revision"] = 3
        moved["fen"] = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1"
        service.game = moved
        await game.refresh(polling: true)
        #expect(game.bandAbove.headline == "Your move")
        #expect(game.bandAbove.caption == "Clocks start after your first move")
    }

    @Test func theOfferersPhoneSaysTheResponderTookOnItsNextRead() async throws {
        let (game, service) = try await boardAndService(seat: "white", Self.offered)
        var taken = service.game
        taken["revision"] = 2; taken["state"] = "playing"; taken["stake"] = 8
        taken["nextDoubler"] = "black"; taken["pendingDouble"] = NSNull()
        service.game = taken
        await game.refresh(polling: true)
        #expect(game.bandAbove.headline == "Your move")
        #expect(game.bandAbove.caption == "Black took 8")
        #expect(game.cube?.place == .strip(.black))
    }

    @Test func decliningFinishesTheGameWithTheOffererWinningTheOldStakeOnBothPhones() async throws {
        let declined = try betweenGames([
            "revision": 2, "pendingDouble": NSNull(),
            "result": ["winner": "white", "reason": "doubleDeclined", "awardHalfPoints": ["white": 8, "black": 0]],
        ], award: ["white": 8, "black": 0])
        let (responder, _) = try await boardAndService(seat: "black", Self.offered, action: declined)
        await responder.answerDouble(take: false)
        #expect(responder.bandAbove.eyebrow == "Game over")
        #expect(responder.bandAbove.headline == "White wins 4 points")
        #expect(responder.bandAbove.reason == "You declined the double.")
        #expect(responder.cube?.place == .strip(.white))
        #expect(responder.cube?.label == "Final stake 4, to White.")
        let offerer = try await board(seat: "white", Self.offered.merging(declined) { $1 })
        #expect(offerer.bandAbove.headline == "You win 4 points")
        #expect(offerer.bandAbove.reason == "Black declined your double.")
        #expect(offerer.cube?.place == .strip(.white))
    }

    // MARK: The band below (online-game#C36)

    @Test(arguments: ["white", "black"])
    func whilePlayingTheAnswerRowIsEmptyAndResignIsLiveOnEitherPlayersTurn(seat: String) async throws {
        let game = try await board(seat: seat, seat == "white" ? [:] : ["legalMoves": [[String: String]]()])
        #expect(game.answerRow == .none)
        #expect(game.canResign)
        #expect(game.actions.offerDraw == (seat == "white"), "Offer draw is only on your own turn")
    }

    @Test func promotionsCancelIsInTheAnswerRowAndResignPausesWhileItWaits() async throws {
        let game = try await board(["fen": "4k3/P7/8/8/8/8/8/4K3 w - - 0 1",
                                    "legalMoves": ["queen", "rook", "bishop", "knight"].map {
                                        ["from": "a7", "to": "a8", "promotion": $0] }])
        game.tap(Square("a7")!)
        await game.move(to: Square("a8")!)
        #expect(game.answerRow == .cancelPromotion(Square("a7")!))
        #expect(game.bandAbove.headline == "Promote pawn")
        #expect(!game.canResign)
        #expect(game.cube?.state == .held, "A double comes before a piece is moved")
        game.cancelPromotion()
        #expect(game.answerRow == .none)
        #expect(game.canResign)
    }

    // MARK: Confirmations over the board (online-game#C46, C47)

    @Test func resignAsksFirstWithTheGameOrTheMatchAsItsConsequence() async throws {
        let game = try await board()
        let snapshot = try #require(game.reply?.game)
        #expect(game.resignQuestion(snapshot) == ConfirmationContent(
            eyebrow: "Resign", question: "Resign as White?", consequence: "Black wins 1 point and the game.",
            action: "Resign", wayBack: "Keep playing"))

        var match = try #require(try screenSnapshot(seat: "white", [:])["match"] as? [String: Any])
        match["scoreHalfPoints"] = ["white": 0, "black": 28]
        let late = try await board(["match": match])
        #expect(late.resignQuestion(try #require(late.reply?.game)).consequence == "Black wins 1 point and the match.")
    }

    @Test func leaveMatchAsksFirstAndSaysYouLoseTheMatch() async throws {
        let game = try await board()
        #expect(game.leaveMatchQuestion == ConfirmationContent(
            eyebrow: "Leave match", question: "Leave this match?",
            consequence: "You will lose the match. No points are awarded for an unfinished game.",
            action: "Leave match", wayBack: "Keep playing"))
    }

    @Test func betweenGamesTheAnswerRowOffersNextGameAndLeaveMatchUntilYouAreReady() async throws {
        let stalemate: [String: Any] = ["legalMoves": [[String: String]](),
                                        "result": ["winner": NSNull(), "reason": "stalemate",
                                                   "awardHalfPoints": ["white": 1, "black": 1]]]
        let ready = try betweenGames(stalemate, award: ["white": 1, "black": 1], ready: ["white": true, "black": false])
        let (game, _) = try await boardAndService(try betweenGames(stalemate, award: ["white": 1, "black": 1]),
                                                  action: ready.merging(["revision": 2]) { $1 })
        #expect(game.answerRow == .betweenGames(nextGame: true))
        #expect(game.bandAbove.headline == "Draw: ½ point each")
        #expect(game.bandAbove.reason == "Stalemate.")
        #expect(!game.canResign)
        #expect(game.canStartNextGame)
        #expect(game.canLeaveMatch)
        await game.startNextGame()
        #expect(game.answerRow == .betweenGames(nextGame: false), "Next game goes once you're ready; Leave match stays")
        #expect(game.bandAbove.headline == "Waiting for your opponent")
        #expect(game.canLeaveMatch)
    }

    // MARK: Readiness between games (online-game#C44)

    @Test func betweenGamesBothPlayersReadinessIsTheCaptionUnderTheResultsReasonLine() async throws {
        let game = try await board(try betweenGames(Self.blackResigned, award: ["white": 2, "black": 0]))
        #expect(game.bandAbove.eyebrow == "Game over")
        #expect(game.bandAbove.headline == "You win 1 point")
        #expect(game.bandAbove.reason == "Black resigned.")
        #expect(game.bandAbove.note == "Grace not ready · Ada not ready")
        #expect(game.bandAbove.spoken == "Game over. You win 1 point. Black resigned. Grace not ready, Ada not ready.",
                "Read as one sentence, as it is one caption")
    }

    /// The result's headline and reason line for each way an online game ends, at the stake it was played for: a
    /// single Continue wins the old stake, and a half is spoken in words.
    @Test(arguments: [
        ("opponentStopped", "white", 2, 0, "You win 1 point", "Automatic double: you continued, Black stopped.",
         "You win 1 point"),
        ("bothStopped", "", 1, 1, "Draw: ½ point each", "Automatic double: you both stopped.",
         "Draw: half a point each"),
        ("agreedDraw", "", 1, 1, "Draw: ½ point each", "Draw agreed.", "Draw: half a point each"),
        ("checkmate", "black", 0, 2, "Black wins 1 point", "Checkmate.", "Black wins 1 point"),
        ("stalemate", "", 1, 1, "Draw: ½ point each", "Stalemate.", "Draw: half a point each"),
    ])
    func theResultNamesTheAwardAndHowTheGameEnded(reason: String, winner: String, white: Int, black: Int,
                                                  headline: String, reasonLine: String, spoken: String) async throws {
        let game = try await board(try betweenGames([
            "legalMoves": [[String: String]](),
            "result": ["winner": winner.isEmpty ? NSNull() : winner as Any, "reason": reason,
                       "awardHalfPoints": ["white": white, "black": black]],
        ], award: ["white": white, "black": black]))
        #expect(game.bandAbove.headline == headline)
        #expect(game.bandAbove.reason == reasonLine)
        #expect(game.bandAbove.spoken
                == "Game over. \(spoken). \(reasonLine) Grace not ready, Ada not ready.")
    }

    @Test func theOpponentsConfirmedReadinessIsShownByTheirCapturedName() async throws {
        let game = try await board(seat: "black", try betweenGames(Self.blackResigned, award: ["white": 2, "black": 0],
                                                                    ready: ["white": true, "black": false]))
        #expect(game.bandAbove.headline == "White wins 1 point")
        #expect(game.bandAbove.note == "Ada ready · Grace not ready", "The opponent first, as the strips are top to bottom")
        #expect(game.answerRow == .betweenGames(nextGame: true))
    }

    @Test func onceYourNextGameIsConfirmedOnlyTheHeadlineChangesToWaitForYourOpponent() async throws {
        let game = try await board(try betweenGames(Self.blackResigned, award: ["white": 2, "black": 0],
                                                    ready: ["white": true, "black": false]))
        #expect(game.bandAbove.eyebrow == "Game over")
        #expect(game.bandAbove.headline == "Waiting for your opponent")
        #expect(game.bandAbove.reason == "Black resigned.")
        #expect(game.bandAbove.note == "Grace not ready · Ada ready")
        #expect(game.bandAbove.spoken == "Game over. Waiting for your opponent. Black resigned. Grace not ready, Ada ready.")
        #expect(game.answerRow == .betweenGames(nextGame: false))
    }

    @Test func atMatchOverThereIsNoReadiness() async throws {
        let game = try await board(try matchOver(Self.blackResigned, winner: "white"))
        #expect(game.bandAbove.note == nil)
    }

    /// White's game won by Black's resignation, before its match state is set.
    private static let blackResigned: [String: Any] = [
        "legalMoves": [[String: String]](),
        "result": ["winner": "white", "reason": "resignation", "awardHalfPoints": ["white": 2, "black": 0]],
    ]

    @Test func theCompletedMatchOffersPlayAgainAndHomeInTheAnswerRow() async throws {
        let game = try await board(try matchOver(["legalMoves": [[String: String]](),
                                                  "result": ["winner": "white", "reason": "checkmate",
                                                             "awardHalfPoints": ["white": 2, "black": 0]]],
                                                 winner: "white"))
        #expect(game.answerRow == .nextSteps)
        #expect(game.bandAbove.eyebrow == "Game over")
        #expect(game.bandAbove.headline == "You won the match")
        #expect(game.bandAbove.reason == "Checkmate.")
        #expect(!game.canResign)
        #expect(!game.canLeaveMatch)
        #expect(game.canPlayAgain)
    }

    @Test func aOnePointMatchDrawAtStakeOneStaysBetweenGamesAtHalfPointEach() async throws {
        let match = try match(target: 1, score: ["white": 1, "black": 1], ready: ["white": false, "black": false])
        let game = try await board(["state": "betweenGames", "legalMoves": [[String: String]](), "match": match,
                                    "result": ["winner": NSNull(), "reason": "agreedDraw",
                                               "awardHalfPoints": ["white": 1, "black": 1]]])
        #expect(game.title == "Match to 1")
        #expect(game.bandAbove.headline == "Draw: ½ point each")
        #expect(game.bandAbove.reason == "Draw agreed.")
        #expect(game.answerRow == .betweenGames(nextGame: true))
        #expect(game.stripScore(.white) == "½")
        #expect(game.stripScore(.black) == "½")
        #expect(game.stripName(.white).spoken == "You, White, half a point")
        #expect(!game.canResign)
    }

    @Test func aOnePointMatchDrawAtStakeTwoEndsTheMatchAtOneEach() async throws {
        let match = try match(target: 1, score: ["white": 2, "black": 2], result: ["reason": "targetReached", "winner": NSNull()])
        let game = try await board(["state": "matchOver", "legalMoves": [[String: String]](), "match": match,
                                    "result": ["winner": NSNull(), "reason": "agreedDraw",
                                               "awardHalfPoints": ["white": 2, "black": 2]]])
        #expect(game.title == "Match to 1")
        #expect(game.bandAbove.headline == "Match drawn")
        #expect(game.bandAbove.reason == "Draw agreed.")
        #expect(game.answerRow == .nextSteps)
        #expect(game.canPlayAgain)
        #expect(game.stripScore(.white) == "1")
        #expect(game.stripScore(.black) == "1")
    }

    @Test func anAwardBeyondTheTargetIsShownInFull() async throws {
        let match = try match(target: 1, score: ["white": 0, "black": 8], result: ["reason": "targetReached", "winner": "black"])
        let game = try await board(["state": "matchOver", "legalMoves": [[String: String]](), "match": match,
                                    "result": ["winner": "black", "reason": "resignation",
                                               "awardHalfPoints": ["white": 0, "black": 8]]])
        #expect(game.title == "Match to 1")
        #expect(game.bandAbove.headline == "You lost the match")
        #expect(game.bandAbove.reason == "You resigned.")
        #expect(game.stripScore(.black) == "4")
        #expect(game.stripName(.black).spoken == "Grace is Black, 4 points")
    }

    @Test func aConcededMatchSaysSoWithNoGameOverOrAward() async throws {
        let conceded = try matchOver([:], winner: "black", concession: true)
        let winner = try await board(seat: "black", conceded)
        #expect(winner.bandAbove.headline == "You won by concession")
        #expect(winner.bandAbove.eyebrow == nil)
        #expect(winner.bandAbove.reason == nil)
        #expect(winner.answerRow == .nextSteps)
        let loser = try await board(seat: "white", conceded)
        #expect(loser.bandAbove.headline == "You conceded the match")
    }

    @Test func disconnectedTheAnswerRowHoldsRetryAndResignPauses() async throws {
        let (game, service) = try await boardAndService()
        service.failing = true
        await game.refresh()
        #expect(game.answerRow == .retry)
        #expect(!game.canResign)
    }

    // MARK: An unconfirmed move (online-game#C38)

    @Test func anUnconfirmedMoveIsShownOnItsNewSquareMarkedAsNotConfirmed() async throws {
        let (game, service) = try await boardAndService(action: [
            "revision": 2, "fen": "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1",
            "legalMoves": [[String: String]](),
        ])
        service.holdingActions = true
        game.tap(Square("e2")!)
        let move = Task { await game.move(to: Square("e4")!) }
        await service.actionArrived()
        #expect(game.connection == .unconfirmed)
        #expect(game.unconfirmedMove?.to == Square("e4")!)
        #expect(game.shown?.position[Square("e2")!] == nil)
        #expect(game.shown?.position[Square("e4")!] == Piece(color: .white, kind: .pawn))
        #expect(game.boardSummary == "Board, White at the bottom. Checking your action… White pawn on e4; "
                + "every other piece on its starting square.")
        #expect(game.position == .opening, "Only shown: the confirmed position is as it was")
        service.releaseAction()
        await move.value
        #expect(game.unconfirmedMove == nil)
        #expect(game.position?[Square("e4")!] == Piece(color: .white, kind: .pawn))
        #expect(game.shown?.position == game.position)
    }

    /// Castling with its rook, en passant without the captured pawn, a promoted piece, and out of check.
    @Test(arguments: [
        ("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1", Move(from: Square("e1")!, to: Square("c1")!), "r3k2r/8/8/8/8/8/8/2KR3R b kq -"),
        ("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1", Move(from: Square("e5")!, to: Square("d6")!), "4k3/8/3P4/8/8/8/8/4K3 b - -"),
        ("1n2k3/P7/8/8/8/8/8/4K3 w - - 0 1", Move(from: Square("a7")!, to: Square("b8")!, promotion: .knight), "1N2k3/8/8/8/8/8/8/4K3 b - -"),
        ("4k3/8/8/8/8/8/4r3/4K3 w - - 0 1", Move(from: Square("e1")!, to: Square("e2")!), "4k3/8/8/8/8/8/4K3/8 b - -"),
    ])
    func anUnconfirmedMoveShowsAllItMovesAndTakesButNoCheckOrCapture(fen: String, move: Move, shown: String) async throws {
        var legal = ["from": move.from.coordinate, "to": move.to.coordinate]
        legal["promotion"] = move.promotion?.rawValue
        let (game, service) = try await boardAndService(["fen": fen, "inCheck": fen.contains("4r3"), "legalMoves": [legal]])
        service.holdingActions = true
        game.tap(move.from)
        let sending = Task {
            await game.tapSquare(move.to)
            if let promotion = move.promotion { await game.choosePromotion(promotion) }
        }
        await service.actionArrived()
        #expect(game.shown?.position.fen == shown)
        #expect(game.unconfirmedMove?.to == move.to)
        #expect(game.shown?.checkedKing == nil, "No check mark until the reply")
        #expect(game.position == Position(fen: fen), "Captures and material go by the confirmed position")
        #expect(game.reply?.game.captures == .empty)
        service.releaseAction()
        await sending.value
    }

    @Test func offlineAnUnresolvedMoveStaysMarkedAndOnRetryIsCheckedAsYourAction() async throws {
        let (game, service) = try await boardAndService(action: [
            "revision": 2, "fen": "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1",
            "legalMoves": [[String: String]](),
        ])
        service.failing = true
        game.tap(Square("e2")!)
        await game.move(to: Square("e4")!)
        #expect(game.connection == .disconnected)
        #expect(game.unconfirmedMove?.to == Square("e4")!, "The move is still unresolved, so still marked")
        #expect(game.shown?.position == .opening, "The last confirmed position")
        #expect(game.bandAbove.headline == "Couldn’t confirm the latest game state.")
        #expect(game.tag(on: .white) == "Not confirmed", "The move was sent and is still unconfirmed")
        #expect(game.tag(on: .black) == nil)

        service.failing = false
        service.holdingActions = true
        let retry = Task { await game.refresh() }
        await service.actionArrived()
        #expect(game.connection == .unconfirmed, "Retry resends the saved action: it is checked as yours")
        #expect(game.shown?.position[Square("e4")!] == Piece(color: .white, kind: .pawn))
        #expect(game.bandAbove.headline == "Checking your action…")
        #expect(game.tag(on: .white) == "Not confirmed")
        #expect(game.unconfirmedMove?.to == Square("e4")!)
        service.releaseAction()
        await retry.value
        #expect(game.unconfirmedMove == nil)
        #expect(game.reply?.game.position?[Square("e4")!] == Piece(color: .white, kind: .pawn))
    }

    @Test func offlineAPollDoesNotResendTheUnresolvedMoveSoTheBoardStillSaysItCouldntConfirm() async throws {
        let (game, service) = try await boardAndService(action: [
            "revision": 2, "fen": "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1",
            "legalMoves": [[String: String]](),
        ])
        service.failing = true
        game.tap(Square("e2")!)
        await game.move(to: Square("e4")!)
        #expect(game.connection == .disconnected)
        let sent = service.actionsReceived

        // The service is reachable again, but only Enter, return or Retry checks the saved move (online-game#C38).
        service.failing = false
        await game.refresh(polling: true)
        await game.refresh(polling: true)
        #expect(service.actionsReceived == sent, "A poll doesn't resend the saved move")
        #expect(game.connection == .disconnected)
        #expect(game.bandAbove.headline == "Couldn’t confirm the latest game state.")
        #expect(game.tag(on: .white) == "Not confirmed", "The move was sent and is still unconfirmed")
        #expect(game.tag(on: .black) == nil)
        #expect(game.answerRow == .retry)
        #expect(game.unconfirmedMove?.to == Square("e4")!)
        #expect(game.reply?.game.position?[Square("e4")!] == nil, "Never shown as played")

        await game.refresh() // Retry
        #expect(service.actionsReceived == sent + 1, "Retry resends the saved move")
        #expect(game.connection == .current)
        #expect(game.unconfirmedMove == nil)
        #expect(game.reply?.game.position?[Square("e4")!] == Piece(color: .white, kind: .pawn))
    }

    @Test func reopeningWithASavedMoveChecksItAsYourActionWithItsSquareMarked() async throws {
        let store = ScreenPendingStore()
        let transport = ScreenTransport(game: try screenSnapshot(seat: "white", [:]))
        transport.actionGame = try screenSnapshot(seat: "white", [
            "revision": 2, "fen": "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1",
            "legalMoves": [[String: String]](),
        ])
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport),
                              matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat",
                              pendingStore: store)
        await game.refresh()
        // A move sent before the app closed, whose reply never came.
        try store.save(OnlineAction(actionId: "saved", gameId: try #require(transport.game["id"] as? String),
                                    expectedRevision: 1, kind: "move", from: "e2", to: "e4", promotion: nil))
        transport.holdingActions = true
        let reopen = Task { await game.refresh() }
        await transport.actionArrived()
        #expect(game.connection == .unconfirmed)
        #expect(game.bandAbove.headline == "Checking your action…")
        #expect(game.unconfirmedMove?.to == Square("e4")!)
        transport.releaseAction()
        await reopen.value
        #expect(game.unconfirmedMove == nil)
        #expect(game.connection == .current)
    }

    /// The reply was lost after the service had played the move, and the board has been read since: there is nothing to
    /// add to what is confirmed.
    @Test func reopeningAfterTheServicePlayedTheSavedMoveShowsTheConfirmedPosition() async throws {
        let store = ScreenPendingStore()
        // White's rook went a1 to a8, and Black's bishop has since taken its old square.
        let transport = ScreenTransport(game: try screenSnapshot(seat: "white", [
            "revision": 3, "fen": "R3k3/8/8/8/8/8/8/b3K3 w - - 0 2", "legalMoves": [["from": "a8", "to": "b8"]]]))
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport),
                              matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat",
                              pendingStore: store)
        await game.refresh()
        try store.save(OnlineAction(actionId: "saved", gameId: try #require(transport.game["id"] as? String),
                                    expectedRevision: 1, kind: "move", from: "a1", to: "a8", promotion: nil))
        transport.holdingActions = true
        let reopen = Task { await game.refresh() }
        await transport.actionArrived()
        #expect(game.connection == .unconfirmed)
        #expect(game.shown?.position.fen == "R3k3/8/8/8/8/8/8/b3K3 w - -")
        #expect(game.unconfirmedMove?.to == Square("a8")!)
        transport.releaseAction()
        await reopen.value
    }

    /// The board checks the service every two seconds, and a move waits for a check already on its way.
    @Test func aMoveMadeDuringARoutineCheckIsShownAtOnceAndSentAfterIt() async throws {
        let (game, service) = try await boardAndService(action: [
            "revision": 2, "fen": "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1",
            "legalMoves": [[String: String]](),
        ])
        service.holdingLookups = true
        let poll = Task { await game.refresh(polling: true) }
        await service.lookupArrived()
        game.tap(Square("e2")!)
        let move = Task { await game.tapSquare(Square("e4")!) }
        await Task.yield()
        #expect(game.shown?.position[Square("e4")!] == Piece(color: .white, kind: .pawn))
        #expect(game.unconfirmedMove?.to == Square("e4")!)
        #expect(game.selection == nil)
        #expect(game.connection == .unconfirmed)
        #expect(game.bandAbove.headline == "Checking your action…")
        #expect(game.tag(on: .white) == "Not confirmed")
        #expect(!game.canMove && !game.canResign && !game.canOfferDouble && !game.canOfferDraw, "One action at a time")
        #expect(service.actionsReceived == 0)
        service.releaseLookup()
        await poll.value
        await move.value
        #expect(service.actionsReceived == 1)
        #expect(game.position?[Square("e4")!] == Piece(color: .white, kind: .pawn))
        #expect(game.unconfirmedMove == nil)
    }

    /// The check is lost with a move waiting for it: the move still goes, once.
    @Test func aMoveMadeDuringARoutineCheckThatFailsIsStillSent() async throws {
        let (game, service, move) = try await moveWaitingForACheck()
        service.releaseLookup(.lost)
        await move.value
        #expect(service.actionsReceived == 1)
        #expect(game.connection == .current)
        #expect(game.position?[Square("e4")!] == Piece(color: .white, kind: .pawn))
        #expect(game.unconfirmedMove == nil)
    }

    /// The service can't be reached at all: the move is saved and sent once, and the board is offline as after any lost
    /// reply, until Retry sends the same action again.
    @Test func aMoveMadeDuringARoutineCheckIsKeptForRetryWhenNeitherGetsThrough() async throws {
        let (game, service, move) = try await moveWaitingForACheck()
        service.failing = true
        service.releaseLookup(.lost)
        await move.value
        #expect(service.actionBodies.count == 1)
        #expect(game.connection == .disconnected)
        #expect(game.shown?.position == .opening, "The last confirmed position")
        #expect(game.unconfirmedMove?.to == Square("e4")!)
        #expect(game.tag(on: .white) == "Not confirmed")
        #expect(game.bandAbove.headline == "Couldn’t confirm the latest game state.")
        #expect(game.answerRow == .retry)

        service.failing = false
        await game.refresh() // Retry
        #expect(service.actionsReceived == 1)
        let sent = try service.actionBodies.map { try #require(JSONSerialization.jsonObject(with: $0) as? NSDictionary) }
        #expect(sent.count == 2 && sent[0] == sent[1], "The same action")
        #expect(game.unconfirmedMove == nil)
        #expect(game.position?[Square("e4")!] == Piece(color: .white, kind: .pawn))
    }

    @Test func aMoveMadeDuringARoutineCheckThatFailsCanStillBeRejected() async throws {
        let (game, service, move) = try await moveWaitingForACheck()
        service.rejecting = true
        service.releaseLookup(.lost)
        await move.value
        #expect(service.actionsReceived == 1)
        #expect(game.connection == .current)
        #expect(game.bandAbove.headline == "Action not applied.")
        #expect(game.shown?.position == .opening)
        #expect(game.unconfirmedMove == nil)
    }

    @Test func aMoveMadeDuringARoutineCheckThatFindsTheMatchGoneIsNotSent() async throws {
        let (game, service, move) = try await moveWaitingForACheck()
        service.releaseLookup(.removed)
        await move.value
        #expect(service.actionBodies.isEmpty)
        #expect(game.connection == .unavailable)
        #expect(game.unconfirmedMove == nil)
    }

    @Test func aMoveMadeDuringARoutineCheckThatEndsTheGameGoesBackUnsent() async throws {
        let (game, service) = try await boardAndService()
        service.holdingLookups = true
        service.game = try screenSnapshot(seat: "white", try betweenGames(
            Self.blackResigned.merging(["revision": 2]) { $1 }, award: ["white": 2, "black": 0]))
        let poll = Task { await game.refresh(polling: true) }
        await service.lookupArrived()
        game.tap(Square("e2")!)
        let move = Task { await game.tapSquare(Square("e4")!) }
        await Task.yield()
        #expect(game.unconfirmedMove?.to == Square("e4")!)
        service.releaseLookup()
        await poll.value
        await move.value
        #expect(service.actionsReceived == 0)
        #expect(game.unconfirmedMove == nil)
        #expect(game.shown?.position == game.position)
        #expect(game.bandAbove.headline == "You win 1 point")
    }

    // MARK: Resume (online-game Screens: Online play with the confirmed game status)

    @Test func resumeShowsTheConfirmedGamesHeadlineFromThisPhonesPointOfView() async throws {
        #expect(try await board().resumeStatus == "Your move")
        #expect(try await board(seat: "black").resumeStatus == "White to move")
        let offered = try await board(seat: "black", ["revision": 2, "state": "awaitingDouble",
                                                      "legalMoves": [[String: String]](),
                                                      "pendingDouble": ["offerer": "white", "responder": "black"]])
        #expect(offered.resumeStatus == "White doubles to 2.")
        let finished = try await board(try betweenGames(Self.blackResigned, award: ["white": 2, "black": 0]))
        #expect(finished.resumeStatus == "You win 1 point")
        let waiting = try await board(["state": "waiting", "names": ["white": "Ada", "black": NSNull()],
                                       "legalMoves": [[String: String]]()])
        #expect(waiting.resumeStatus == "Waiting for an opponent")
    }

    @Test func resumeKeepsTheConfirmedStatusWhileTheGameIsChecked() async throws {
        let (game, service) = try await boardAndService()
        service.failing = true
        await game.refresh()
        #expect(game.resumeStatus == "Your move", "The last confirmed status, not the connection's")
    }

    // MARK: Checking the game (online-game#C8, C38)

    @Test func onEntryAndRetryTheBandSaysTheLastConfirmedPositionIsBeingChecked() async throws {
        let (game, service) = try await boardAndService()
        service.holdingLookups = true
        let check = Task { await game.refresh() }
        await service.lookupArrived()
        #expect(game.connection == .checking)
        #expect(game.bandAbove.eyebrow == "Last confirmed position")
        #expect(game.bandAbove.headline == "Checking game…")
        #expect(game.bandAbove.spoken == "Last confirmed position. Checking game…")
        #expect(game.tag(on: .white) == nil, "Only your own action is not confirmed")
        service.releaseLookup()
        await check.value
        #expect(game.bandAbove.headline == "Your move")
    }

    @Test func offlineYourStripIsTaggedOnlyWhileAnActionYouSentIsUnconfirmed() async throws {
        let (game, service) = try await boardAndService(seat: "black", Self.offered)
        service.failing = true
        await game.refresh(polling: true)
        #expect(game.connection == .disconnected)
        #expect(game.tag(on: .black) == nil, "Nothing was sent")

        service.failing = false
        await game.refresh(polling: true)
        service.failing = true
        await game.answerDouble(take: true)
        #expect(game.connection == .disconnected)
        #expect(game.tag(on: .black) == "Not confirmed", "Taking the double was sent")
        #expect(game.unconfirmedMove == nil)
        #expect(game.bandAbove.spoken == "Last confirmed position. Couldn’t confirm the latest game state.")
    }

    @Test func aDoubleWaitingForConfirmationMarksNoSquare() async throws {
        let (game, service) = try await boardAndService()
        service.holdingActions = true
        let offer = Task { await game.offerDouble() }
        await service.actionArrived()
        #expect(game.connection == .unconfirmed)
        #expect(game.unconfirmedMove == nil)
        service.releaseAction()
        await offer.value
    }

    // MARK: A rejected action (online-game#C38)

    @Test func aRejectedMoveSaysActionNotAppliedWithThePositionAsItWas() async throws {
        let (game, service) = try await boardAndService()
        service.rejecting = true
        game.tap(Square("e2")!)
        await game.move(to: Square("e4")!)
        #expect(game.bandAbove.headline == "Action not applied.")
        #expect(game.bandAbove.spoken == "Action not applied.")
        #expect(game.reply?.game.position?[Square("e2")!] == Piece(color: .white, kind: .pawn))
        #expect(game.connection == .current)
    }

    @Test func aRejectedActionIsALineOfItsOwnUnderTheResultKeepingItsReasonWhenTheRefreshLandsBetweenGames()
        async throws {
        let (game, service) = try await boardAndService()
        service.rejecting = true
        // Meanwhile the opponent resigned: the refresh lands on the finished game.
        service.game = try screenSnapshot(seat: "white", try betweenGames([
            "revision": 2, "legalMoves": [[String: String]](),
            "result": ["winner": "white", "reason": "resignation", "awardHalfPoints": ["white": 2, "black": 0]],
        ], award: ["white": 2, "black": 0]))
        game.tap(Square("e2")!)
        await game.move(to: Square("e4")!)
        #expect(game.reply?.game.revision == 2)
        #expect(game.bandAbove.eyebrow == "Game over")
        #expect(game.bandAbove.headline == "You win 1 point")
        #expect(game.bandAbove.caption == "Action not applied.")
        #expect(game.bandAbove.reason == "Black resigned.", "The result keeps its reason line (online-game#C11)")
        #expect(game.bandAbove.note == "Grace not ready · Ada not ready")
        #expect(game.bandAbove.spoken
                == "Game over. You win 1 point. Action not applied. Black resigned. Grace not ready, Ada not ready.")
        #expect(game.answerRow == .betweenGames(nextGame: true))
    }

    @Test func aRejectedActionIsAddedOverTheCaptionsOfTheStateTheRefreshLandsOn() async throws {
        let (game, service) = try await boardAndService()
        service.rejecting = true
        // Meanwhile this phone's double was confirmed elsewhere: the refresh lands on it, waiting for Black.
        service.game = try screenSnapshot(seat: "white", Self.offered.merging(["revision": 2]) { $1 })
        game.tap(Square("e2")!)
        await game.move(to: Square("e4")!)
        #expect(game.bandAbove.headline == "Waiting for Black")
        #expect(game.bandAbove.caption == "Action not applied.\nYou doubled to 8")
        #expect(game.bandAbove.spoken == "Waiting for Black. Action not applied. You doubled to 8.")
    }

    @Test func aRejectedActionIsACaptionUnderADoubleItLandsOnAndThePromptKeepsTheQuestion() async throws {
        let (game, service) = try await boardAndService()
        service.rejecting = true
        service.game = try screenSnapshot(seat: "white", [
            "revision": 2, "state": "awaitingDouble", "legalMoves": [[String: String]](),
            "pendingDouble": ["offerer": "black", "responder": "white"],
        ])
        game.tap(Square("e2")!)
        await game.move(to: Square("e4")!)
        #expect(game.bandAbove.headline == "Black doubles to 2.")
        #expect(game.bandAbove.caption == "Action not applied.")
        #expect(game.prompt?.hasPrefix("Black doubles to 2. Action not applied. Take: ") == true)
    }

    // MARK: Automatic double (online-game#C21)

    @Test func anUnansweredAutomaticDoubleIsPrivateWithItsReasonLineAndBothChoices() async throws {
        let game = try await board(Self.automatic(answered: nil))
        #expect(game.bandAbove.eyebrow == "Your choice is private")
        #expect(game.bandAbove.signal)
        #expect(game.bandAbove.headline == "Automatic double")
        #expect(game.bandAbove.reason == "If only one of you continues, they win 2 points.")
        #expect(game.answerRow == .automaticAnswers(
            continue: AnswerContent(label: "Continue", consequence: "Both continue: play for 4 points"),
            stop: AnswerContent(label: "Stop", consequence: "Both stop: draw, 1 point each")))
        #expect(game.prompt == "Your choice is private. Automatic double. If only one of you continues, they win 2 points. "
                + "Continue: both continue: play for 4 points. Stop: both stop: draw, 1 point each.")
        #expect(game.isBoardLocked)
    }

    @Test func afterAnsweringTheReasonLineStaysUnderYourChoiceWhileYouWait() async throws {
        let game = try await board(Self.automatic(answered: "continue"))
        #expect(game.bandAbove.eyebrow == "Your choice is private")
        #expect(game.bandAbove.headline == "Waiting for Black")
        #expect(game.bandAbove.caption == "You chose Continue")
        #expect(game.bandAbove.reason == "If only one of you continues, they win 2 points.")
        #expect(game.bandAbove.spoken == "Your choice is private. Waiting for Black. You chose Continue. "
                + "If only one of you continues, they win 2 points.")
        #expect(game.answerRow == .none)
    }

    @Test func bothContinuingIsTheCaptionUnderTheTurnWithTheCubeDoubled() async throws {
        let game = try await board(["stake": 4, "automaticOutcome": [
            "decisionId": "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90", "currentStake": 2, "proposedStake": 4,
            "choices": ["white": "continue", "black": "continue"], "outcome": "bothContinued"]])
        #expect(game.bandAbove.headline == "Your move")
        #expect(game.bandAbove.caption == "Both continued")
        #expect(game.cube?.stake == 4)
    }

    private static func automatic(answered: String?) -> [String: Any] {
        ["state": "awaitingAutomatic", "stake": 2, "legalMoves": [[String: String]](),
         "pendingAutomatic": ["decisionId": "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90", "currentStake": 2, "proposedStake": 4,
                              "yourAnswer": answered.map { $0 as Any } ?? NSNull()]]
    }

    // MARK: The band above keeps its height (local-game#C30 via online-game#C40)

    @Test func everyTallestBandTheOnlineBoardShowsIsAmongTheContentsItReserves() async throws {
        // Each tallest kind of band, by the lines it holds, is one the board's reserve lays out at least as long.
        func lines(_ band: BandAboveContent) -> [Bool] {
            [band.eyebrow != nil, band.caption != nil, band.reason != nil, band.note != nil]
        }
        func captionLines(_ band: BandAboveContent) -> Int {
            band.caption?.split(separator: "\n").count ?? 0
        }
        func isReserved(_ game: OnlineGame) -> Bool {
            let band = game.bandAbove
            return game.reservedBands.contains { reserved in
                lines(reserved) == lines(band) && reserved.headline.count >= band.headline.count
                    && captionLines(reserved) >= captionLines(band)
                    && (reserved.note?.count ?? 0) >= (band.note?.count ?? 0)
            }
        }
        let offline = try await openFixture("clock-draw-offer-open")
        offline.service.failing = true
        await offline.game.refresh()
        #expect(isReserved(offline.game), "Offline, with your Clock still running")
        let finished = try await board(try betweenGames(Self.blackResigned, award: ["white": 2, "black": 0]))
        #expect(isReserved(finished), "A result between games")
        let answered = try await board(Self.automatic(answered: "stop"))
        #expect(isReserved(answered), "An answered automatic double")
        let waiting = try await board(try betweenGames(Self.blackResigned, award: ["white": 2, "black": 0],
                                                       ready: ["white": true, "black": false]))
        #expect(isReserved(waiting), "Waiting for your opponent")
        let conceded = try await board(try matchOver([:], winner: "black", concession: true))
        #expect(isReserved(conceded), "A conceded match")
        // Your turn after Black took your double, in check and after both continued.
        let (turn, service) = try await boardAndService(seat: "white", Self.offered)
        service.game = try screenSnapshot(seat: "white", [
            "revision": 2, "stake": 8, "nextDoubler": "black", "inCheck": true,
            "automaticOutcome": ["decisionId": "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90", "currentStake": 4,
                                 "proposedStake": 8, "choices": ["white": "continue", "black": "continue"],
                                 "outcome": "bothContinued"],
        ])
        await turn.refresh(polling: true)
        #expect(turn.bandAbove.caption == "Check\nBlack took 8\nBoth continued")
        #expect(isReserved(turn), "A turn with all its captions")
        let offered = try await board([
            "inCheck": true, "pendingDraw": ["offerId": "offer-1", "offerer": "white", "responder": "black"]])
        #expect(offered.bandAbove.caption == "Check · You offered a draw")
        #expect(isReserved(offered), "Your own draw offer")
        let (toAnswer, refusing) = try await boardAndService(seat: "black", [
            "inCheck": true, "pendingDraw": ["offerId": "offer-1", "offerer": "white", "responder": "black"]])
        refusing.rejecting = true
        await toAnswer.answerDraw(accept: true)
        #expect(toAnswer.bandAbove.caption == "Action not applied.\nWhite to move · Check")
        #expect(isReserved(toAnswer), "A draw offer to answer, with a rejected action")
        // A rejected action between games: while you're ready, only Leave match can be sent, and whatever made it
        // stale ends the wait, so the notice never shows over Waiting for your opponent.
        let (rejected, rejecting) = try await boardAndService()
        rejecting.rejecting = true
        rejecting.game = try screenSnapshot(seat: "white", try betweenGames(
            Self.blackResigned.merging(["revision": 2]) { $1 }, award: ["white": 2, "black": 0],
            ready: ["white": false, "black": true]))
        rejected.tap(Square("e2")!)
        await rejected.move(to: Square("e4")!)
        #expect(rejected.bandAbove.caption == "Action not applied.")
        #expect(isReserved(rejected), "A rejected action between games")
    }

    // MARK: Helpers

    /// A board on this phone's seat, current with the service, from the contract's playing snapshot and overrides.
    private func board(seat: String = "white", _ overrides: [String: Any] = [:],
                       action: [String: Any]? = nil) async throws -> OnlineGame {
        try await boardAndService(seat: seat, overrides, action: action).game
    }

    /// The board and the service behind it, to change what the service says next.
    private func boardAndService(seat: String = "white", _ overrides: [String: Any] = [:],
                                 action: [String: Any]? = nil) async throws -> (game: OnlineGame, service: ScreenTransport) {
        let transport = ScreenTransport(game: try screenSnapshot(seat: seat, overrides))
        if let action { transport.actionGame = try screenSnapshot(seat: seat, overrides.merging(action) { $1 }) }
        let match = try #require(transport.game["match"] as? [String: Any])
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport),
                              matchID: try #require(match["id"] as? String), playerToken: "private-seat",
                              pendingStore: ScreenPendingStore())
        await game.refresh()
        return (game, transport)
    }

    /// White's e2 to e4, just made while a routine check is on its way.
    private func moveWaitingForACheck() async throws -> (game: OnlineGame, service: ScreenTransport, move: Task<Void, Never>) {
        let (game, service) = try await boardAndService(action: [
            "revision": 2, "fen": "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1",
            "legalMoves": [[String: String]](),
        ])
        service.holdingLookups = true
        Task { await game.refresh(polling: true) }
        await service.lookupArrived()
        game.tap(Square("e2")!)
        let move = Task { await game.tapSquare(Square("e4")!) }
        await Task.yield()
        #expect(game.unconfirmedMove?.to == Square("e4")!)
        #expect(service.actionsReceived == 0)
        return (game, service, move)
    }

    /// Overrides that end the game between games of the contract's match, with its award as the match score.
    private func betweenGames(_ overrides: [String: Any], award: [String: Int],
                              ready: [String: Bool] = ["white": false, "black": false]) throws -> [String: Any] {
        var match = try #require(try screenSnapshot(seat: "white", [:])["match"] as? [String: Any])
        match["scoreHalfPoints"] = award
        match["ready"] = ready
        match["result"] = NSNull()
        return overrides.merging(["state": "betweenGames", "match": match]) { $1 }
    }

    /// The contract's match object with its target and optional score, readiness and result replaced.
    private func match(target: Int, score: [String: Int]? = nil, ready: [String: Bool]? = nil,
                       result: [String: Any]? = nil) throws -> [String: Any] {
        var match = try #require(try screenSnapshot(seat: "white", [:])["match"] as? [String: Any])
        match["target"] = target
        if let score { match["scoreHalfPoints"] = score }
        if let ready { match["ready"] = ready }
        if let result { match["result"] = result }
        return match
    }

    /// Overrides that end the contract's match: the winner reaching the target, or by concession.
    private func matchOver(_ overrides: [String: Any], winner: String, concession: Bool = false) throws -> [String: Any] {
        var match = try #require(try screenSnapshot(seat: "white", [:])["match"] as? [String: Any])
        match["scoreHalfPoints"] = ["white": winner == "white" ? 30 : 0, "black": winner == "black" ? 30 : 0]
        match["ready"] = NSNull()
        match["result"] = ["reason": concession ? "concession" : "targetReached", "winner": winner]
        if concession { match["scoreHalfPoints"] = ["white": 0, "black": 0] }
        return overrides.merging(["state": "matchOver", "match": match]) { $1 }
    }
}

/// The contract's playing snapshot for a seat, with fields replaced.
@MainActor func screenSnapshot(seat: String, _ overrides: [String: Any]) throws -> [String: Any] {
    let url = try #require(Bundle(for: ScreenFixtureBundle.self).url(forResource: "lookup-playing", withExtension: "json"))
    let fixture = try #require(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    let response = try #require(fixture["response"] as? [String: Any])
    var game = try #require(response["game"] as? [String: Any])
    game["seat"] = seat
    for (key, value) in overrides { game[key] = value }
    return game
}

private final class ScreenFixtureBundle: NSObject {}

/// The service as the contract describes it: the Player's game on lookup and, for an action, the game it committed.
/// `failing` makes every request fail as if the phone were offline; `rejecting` refuses actions as stale.
@MainActor final class ScreenTransport: OnlineTransport {
    var game: [String: Any]
    var actionGame: [String: Any]?
    var failing = false
    var rejecting = false
    /// Actions wait for `releaseAction()` before they're answered.
    var holdingActions = false
    /// Lookups wait for `releaseLookup(_:)` before they're answered.
    var holdingLookups = false
    /// What becomes of a held lookup: answered as usual, lost on the way, or refused because the match is gone.
    enum LookupOutcome { case answered, lost, removed }
    /// Actions that reached the service.
    private(set) var actionsReceived = 0
    /// Every action's body as this phone sent it, including those lost offline.
    private(set) var actionBodies: [Data] = []
    private var held: CheckedContinuation<Void, Never>?
    private var arrival: CheckedContinuation<Void, Never>?
    private var heldLookup: CheckedContinuation<LookupOutcome, Never>?
    private var lookupArrival: CheckedContinuation<Void, Never>?

    init(game: [String: Any]) { self.game = game }

    /// Returns once a held action has reached the service.
    func actionArrived() async {
        if held != nil { return }
        await withCheckedContinuation { arrival = $0 }
    }

    func releaseAction() {
        held?.resume()
        held = nil
    }

    /// Returns once a held lookup has reached the service.
    func lookupArrived() async {
        if heldLookup != nil { return }
        await withCheckedContinuation { lookupArrival = $0 }
    }

    func releaseLookup(_ outcome: LookupOutcome = .answered) {
        holdingLookups = false
        heldLookup?.resume(returning: outcome)
        heldLookup = nil
    }

    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        if request.httpMethod == "POST", let body = request.httpBody { actionBodies.append(body) }
        if failing { throw URLError(.notConnectedToInternet) }
        if request.httpMethod == "POST" { actionsReceived += 1 }
        if holdingLookups, request.httpMethod == "GET" {
            let outcome = await withCheckedContinuation { continuation in
                heldLookup = continuation
                lookupArrival?.resume()
                lookupArrival = nil
            }
            switch outcome {
            case .answered: break
            case .lost: throw URLError(.timedOut)
            case .removed:
                return (Data(#"{"error":"gameRemoved"}"#.utf8),
                        HTTPURLResponse(url: request.url!, statusCode: 410, httpVersion: nil, headerFields: nil)!)
            }
        }
        if holdingActions, request.httpMethod == "POST" {
            await withCheckedContinuation { continuation in
                held = continuation
                arrival?.resume()
                arrival = nil
            }
        }
        let seat = game["seat"] as? String ?? "white"
        let body: [String: Any]
        var status = 200
        if request.httpMethod == "POST" {
            if rejecting {
                status = 409
                body = ["error": "staleRevision"]
            } else {
                let committed = actionGame ?? game
                game = committed
                body = ["seat": seat, "acceptedRevision": committed["revision"] ?? 0, "game": committed]
            }
        } else {
            body = ["game": game]
        }
        return (try JSONSerialization.data(withJSONObject: body),
                HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil)!)
    }
}

final class ScreenPendingStore: OnlinePendingStore {
    private var pending: OnlineAction?
    private var cancellationID: String?
    func cancellation() throws -> String? { cancellationID }
    func saveCancellation(_ id: String) throws { cancellationID = id }
    func clearCancellation() throws { cancellationID = nil }
    func load() throws -> OnlineAction? { pending }
    func save(_ action: OnlineAction) throws { pending = action }
    func clear(_ action: OnlineAction) throws { if pending?.actionId == action.actionId { pending = nil } }
}
