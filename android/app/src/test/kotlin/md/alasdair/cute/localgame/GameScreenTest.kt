package md.alasdair.cute.localgame

import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Piece
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.game.BoardPieces
import md.alasdair.cute.game.CubePlace
import md.alasdair.cute.game.CubeState
import md.alasdair.cute.game.CubeView
import md.alasdair.cute.game.PlacedPiece
import md.alasdair.cute.game.Took
import md.alasdair.cute.game.boardPieces
import md.alasdair.cute.localgame.data.AutomaticDecision
import md.alasdair.cute.localgame.data.DoublingCube
import md.alasdair.cute.localgame.data.GameRecord
import md.alasdair.cute.localgame.data.MatchScore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What the Pass-and-play game screen says, derived from the game alone: the band above the
 * board, the row below it, the cube's place and state, the checked king and the board's
 * summary (local-game, Interface text and Component roles).
 */
class GameScreenTest {
    @Test
    fun `while playing the band above names the side to move, with Check as its caption`() {
        assertEquals(
            BandAbove(headline = Headline.ToMove(Side.White)),
            screenOf(GameRecord.New).above
        )
        assertEquals(
            BandAbove(headline = Headline.ToMove(Side.Black), line = BandLine.Check),
            screenOf(GameRecord(positionFromFen(BLACK_IN_CHECK), result = null)).above
        )
    }

    @Test
    fun `after a take the taker and the new stake are a caption under the turn`() {
        val afterTake = GameRecord(Position.Opening, null, DoublingCube(2, Side.Black))
        val took = LocalGameUiState(saveStatus = SaveStatus.Idle, game = afterTake, took = true)

        assertEquals(
            BandAbove(headline = Headline.ToMove(Side.White), took = Took(Side.Black, 2)),
            GameScreen.of(took)?.above
        )
        assertEquals(BandAbove(headline = Headline.ToMove(Side.White)), screenOf(afterTake).above)
    }

    @Test
    fun `a double waiting names the responder in the eyebrow and the offer in the headline`() {
        val offered = GameRecord(
            positionFromFen(AFTER_E4),
            null,
            DoublingCube(stake = 4, nextDoubler = Side.Black, pending = true)
        )

        assertEquals(
            BandAbove(Eyebrow.ToAnswer(Side.White), Headline.Doubles(Side.Black, 8)),
            screenOf(offered).above
        )
    }

    @Test
    fun `an automatic double names each responder in turn, with who wins if only one continues`() {
        val first = GameRecord(
            Position.Opening,
            null,
            DoublingCube(stake = 2),
            automaticPending = AutomaticDecision()
        )
        val second = first.copy(automaticPending = AutomaticDecision(firstAnswer = false))

        assertEquals(
            BandAbove(
                Eyebrow.ChoosePrivately(Side.Black),
                Headline.AutomaticDouble,
                BandLine.OnlyOneWins(2)
            ),
            screenOf(first).above
        )
        assertEquals(
            BandAbove(
                Eyebrow.ChoosePrivately(Side.White),
                Headline.AutomaticDouble,
                BandLine.OnlyOneWins(2)
            ),
            screenOf(second).above
        )
    }

    @Test
    fun `a finished game says Game over, who won how many points, why, and their total`() {
        val mated = GameRecord(positionFromFen(FOOLS_MATE), null, DoublingCube(stake = 2))
            .copy(matchScore = MatchScore(whiteHalves = 18, blackHalves = 22))
            .ended(GameResult(Side.Black, EndReason.Checkmate))

        assertEquals(
            BandAbove(
                Eyebrow.GameOver,
                Headline.Wins(Side.Black, 2),
                BandLine.Reason(
                    EndReason.Checkmate,
                    winner = Side.Black,
                    reaches = Reaches(Side.Black, 26, match = false)
                )
            ),
            screenOf(mated).above
        )
    }

    @Test
    fun `a drawn game splits the stake, with no total reached`() {
        val drawn = GameRecord(Position.Opening, null, DoublingCube(stake = 1)).drawAgreed()

        assertEquals(
            BandAbove(
                Eyebrow.GameOver,
                Headline.Draw(1),
                BandLine.Reason(EndReason.Agreement, winner = null, reaches = null)
            ),
            screenOf(drawn).above
        )
    }

    @Test
    fun `match over gives the match result, with the winner's total reached`() {
        val declined = GameRecord(
            positionFromFen(AFTER_E4),
            null,
            DoublingCube(stake = 4, nextDoubler = Side.Black, pending = true),
            matchScore = MatchScore(whiteHalves = 18, blackHalves = 22)
        ).doubleDeclined()
        val drawnMatch = GameRecord(
            Position.Opening,
            null,
            DoublingCube(stake = 2),
            matchScore = MatchScore(28, 28)
        ).drawAgreed()

        assertEquals(
            BandAbove(
                Eyebrow.GameOver,
                Headline.WinsMatch(Side.Black),
                BandLine.Reason(
                    EndReason.DoubleDeclined,
                    winner = Side.Black,
                    reaches = Reaches(Side.Black, 30, match = true)
                )
            ),
            screenOf(declined).above
        )
        assertEquals(
            BandAbove(
                Eyebrow.GameOver,
                Headline.MatchDrawn(MatchScore(30, 30)),
                BandLine.Reason(EndReason.Agreement, winner = null, reaches = null)
            ),
            screenOf(drawnMatch).above
        )
    }

    @Test
    fun `a failed save is the headline over the last committed game, with Retry below`() {
        val state = LocalGameUiState(
            saveStatus = SaveStatus.GameNotSaved(GameRecord.New.resigned()),
            game = GameRecord.New
        )

        assertEquals(BandAbove(headline = Headline.ChangeNotSaved), GameScreen.of(state)?.above)
        assertEquals(BandBelow.Retry, GameScreen.of(state)?.below)
    }

    @Test
    fun `a promotion waiting asks for the piece, with Cancel below`() {
        val game = GameRecord(positionFromFen(PROMOTION), null)
        val state = LocalGameUiState(
            saveStatus = SaveStatus.Idle,
            game = game,
            promotion = Move(sq("b7"), sq("b8"))
        )

        assertEquals(BandAbove(headline = Headline.PromotePawn), GameScreen.of(state)?.above)
        assertEquals(BandBelow.CancelPromotion(sq("b7")), GameScreen.of(state)?.below)
    }

    @Test
    fun `the row below holds the game actions, or what replaces them`() {
        val offered = GameRecord(Position.Opening, null, DoublingCube(pending = true))
        val automatic = GameRecord(
            Position.Opening,
            null,
            DoublingCube(stake = 4),
            automaticPending = AutomaticDecision()
        )
        val finished = GameRecord.New.resigned()
        val matchOver = GameRecord.New.copy(matchScore = MatchScore(0, 28)).resigned()

        assertEquals(BandBelow.Actions, screenOf(GameRecord.New).below)
        assertEquals(
            BandBelow.DoubleAnswers(Side.White, stake = 1, declineEndsMatch = false),
            screenOf(offered).below
        )
        assertEquals(BandBelow.AutomaticAnswers(stake = 4), screenOf(automatic).below)
        assertEquals(BandBelow.NextSteps, screenOf(finished).below)
        assertEquals(BandBelow.MatchOverSteps, screenOf(matchOver).below)
    }

    @Test
    fun `the cube is free on the side to move's strip until a take, then on the taker's`() {
        val afterTake = GameRecord(
            positionFromFen(AFTER_E4),
            null,
            DoublingCube(stake = 2, nextDoubler = Side.White)
        )

        assertEquals(
            CubeView(1, CubePlace.Free(Side.White), CubeState.Live),
            screenOf(GameRecord.New).cube
        )
        assertEquals(
            CubeView(2, CubePlace.Owned(Side.White), CubeState.Held),
            screenOf(afterTake).cube
        )
        assertEquals(
            CubeView(2, CubePlace.Owned(Side.White), CubeState.Live),
            screenOf(afterTake.copy(position = Position.Opening)).cube
        )
    }

    @Test
    fun `an offered cube is in the centre at the next stake, and is never live at 64`() {
        val offered = GameRecord(Position.Opening, null, DoublingCube(stake = 4, pending = true))
        val top = GameRecord(Position.Opening, null, DoublingCube(64, nextDoubler = Side.White))

        assertEquals(CubeView(8, CubePlace.Centre, CubeState.Offered), screenOf(offered).cube)
        assertEquals(
            CubeView(64, CubePlace.Owned(Side.White), CubeState.Held),
            screenOf(top).cube
        )
    }

    @Test
    fun `an automatic double rings the cube where it sits`() {
        val automatic = GameRecord(
            Position.Opening,
            null,
            DoublingCube(stake = 4, nextDoubler = Side.Black),
            automaticPending = AutomaticDecision()
        )

        assertEquals(
            CubeView(4, CubePlace.Owned(Side.Black), CubeState.Automatic),
            screenOf(automatic).cube
        )
    }

    @Test
    fun `a finished game's cube shows the final stake, on the winner's strip after a win`() {
        val won = GameRecord(Position.Opening, null, DoublingCube(stake = 4, Side.White))
            .resigned()
        val drawn = GameRecord(Position.Opening, null, DoublingCube(stake = 4, Side.Black))
            .drawAgreed()
        val beforeTheCube = GameRecord(
            Position.Opening,
            GameResult(Side.White, EndReason.Checkmate),
            DoublingCube(stake = null)
        )

        assertEquals(
            CubeView(4, CubePlace.Final(Side.Black, winner = Side.Black), CubeState.Held),
            screenOf(won).cube
        )
        assertEquals(
            CubeView(4, CubePlace.Final(Side.Black, winner = null), CubeState.Held),
            screenOf(drawn).cube
        )
        assertNull(screenOf(beforeTheCube).cube)
    }

    @Test
    fun `the checked king is marked, and a mated king keeps the mark on the result`() {
        val mated = GameRecord(positionFromFen(FOOLS_MATE), null)
            .ended(GameResult(Side.Black, EndReason.Checkmate))

        assertEquals(sq("e8"), screenOf(GameRecord(positionFromFen(BLACK_IN_CHECK), null)).check)
        assertEquals(sq("e1"), screenOf(mated).check)
        assertNull(screenOf(GameRecord.New).check)
    }

    @Test
    fun `the summary names pieces off their starting squares until a capture or promotion`() {
        val e4 = positionFromFen(AFTER_E4)
        val afterCapture = positionFromFen("4k3/8/8/8/8/8/4P3/4K2R w K - 0 1")
        // Every piece still on the board, but a white pawn has become a second queen.
        val promoted = positionFromFen("rnbqkbnr/pppppppp/8/8/Q7/8/PPPPPPP1/RNBQKBNR b kq - 0 1")

        assertEquals(BoardPieces.Moved(emptyList()), boardPieces(Position.Opening))
        assertEquals(
            BoardPieces.Moved(listOf(PlacedPiece(Piece(Side.White, PieceType.Pawn), sq("e4")))),
            boardPieces(e4)
        )
        assertEquals(
            BoardPieces.All(
                listOf(
                    PlacedPiece(Piece(Side.White, PieceType.King), sq("e1")),
                    PlacedPiece(Piece(Side.White, PieceType.Rook), sq("h1")),
                    PlacedPiece(Piece(Side.White, PieceType.Pawn), sq("e2")),
                    PlacedPiece(Piece(Side.Black, PieceType.King), sq("e8"))
                )
            ),
            boardPieces(afterCapture)
        )
        assertEquals(BoardPieces.All::class, boardPieces(promoted)::class)
    }

    private fun screenOf(game: GameRecord): GameScreen =
        checkNotNull(GameScreen.of(LocalGameUiState(saveStatus = SaveStatus.Idle, game = game)))

    companion object {
        const val AFTER_E4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1"
        const val BLACK_IN_CHECK = "rnbqkbnr/ppppp1pp/8/5p1Q/4P3/8/PPPP1PPP/RNB1KBNR b KQkq - 1 2"
        const val FOOLS_MATE = "rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3"
        const val PROMOTION = "4k3/1P5p/8/8/8/8/8/4K3 w - - 0 1"
    }
}
