package md.alasdair.cute.localgame

import md.alasdair.cute.R
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.localgame.data.AutomaticDecision
import md.alasdair.cute.localgame.data.DoublingCube
import md.alasdair.cute.localgame.data.GameRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The status both boards show, from values alone: which sentence each status takes and what
 * fills it (local-game and online-game, Interface text), and the pass-and-play board's status.
 */
class BoardStatusTest {
    @Test
    fun `each status has its sentence`() {
        val cases = listOf(
            BoardStatus.ToMove(Side.White, inCheck = false) to
                StatusSentence(R.string.turn, Side.White),
            BoardStatus.ToMove(Side.Black, inCheck = true) to
                StatusSentence(R.string.turn_check, Side.Black),
            BoardStatus.AnswerDouble(Side.Black) to
                StatusSentence(R.string.answer_double, Side.Black),
            BoardStatus.WaitingForAnswer(Side.White) to
                StatusSentence(R.string.online_wait_double, Side.White),
            BoardStatus.AnswerAutomaticDouble(Side.White, proposedStake = 4) to
                StatusSentence(R.string.automatic_response, Side.White, points = 4),
            finished(Side.Black, EndReason.Checkmate) to
                StatusSentence(R.string.win, Side.Black, R.string.reason_checkmate),
            finished(Side.White, EndReason.Resignation) to
                StatusSentence(R.string.win, Side.White, R.string.reason_resignation),
            finished(Side.White, EndReason.DoubleDeclined) to
                StatusSentence(R.string.win, Side.White, R.string.reason_double_declined),
            finished(Side.Black, EndReason.OpponentStopped) to
                StatusSentence(R.string.win, Side.Black, R.string.reason_opponent_stopped),
            finished(null, EndReason.Stalemate) to
                StatusSentence(R.string.draw, reason = R.string.reason_stalemate),
            finished(null, EndReason.InsufficientMaterial) to
                StatusSentence(R.string.draw, reason = R.string.reason_insufficient_material),
            finished(null, EndReason.Agreement) to
                StatusSentence(R.string.draw, reason = R.string.reason_agreement),
            finished(null, EndReason.AgreedDraw) to
                StatusSentence(R.string.draw, reason = R.string.reason_agreed_draw),
            finished(null, EndReason.BothStopped) to
                StatusSentence(R.string.draw, reason = R.string.reason_both_stopped)
        )
        for ((status, sentence) in cases) {
            assertEquals(status.toString(), sentence, statusSentence(status))
        }
    }

    @Test
    fun `pass-and-play gives the side to move and check`() {
        // 1. e4 f5 2. Qh5+
        val blackInCheck =
            positionFromFen("rnbqkbnr/ppppp1pp/8/5p1Q/4P3/8/PPPP1PPP/RNB1KBNR b KQkq - 1 2")

        assertEquals(BoardStatus.ToMove(Side.White, inCheck = false), statusOf(GameRecord.New))
        assertEquals(
            BoardStatus.ToMove(Side.Black, inCheck = true),
            statusOf(GameRecord(blackInCheck, result = null))
        )
    }

    @Test
    fun `pass-and-play asks the responder to answer a double`() {
        val offered = GameRecord(Position.Opening, null, DoublingCube(pending = true))

        assertEquals(BoardStatus.AnswerDouble(Side.Black), statusOf(offered))
    }

    @Test
    fun `pass-and-play asks each player in turn to answer an automatic double`() {
        val first = GameRecord(
            Position.Opening,
            null,
            DoublingCube(stake = 2),
            automaticPending = AutomaticDecision()
        )
        val second = first.copy(automaticPending = AutomaticDecision(firstAnswer = true))

        assertEquals(BoardStatus.AnswerAutomaticDouble(Side.Black, 4), statusOf(first))
        assertEquals(BoardStatus.AnswerAutomaticDouble(Side.White, 4), statusOf(second))
    }

    @Test
    fun `pass-and-play gives a finished game's result, and nothing without a game`() {
        val resigned = GameRecord(Position.Opening, GameResult(Side.Black, EndReason.Resignation))

        assertEquals(finished(Side.Black, EndReason.Resignation), statusOf(resigned))
        assertNull(LocalGameUiState(game = null).status)
    }

    private fun finished(winner: Side?, reason: EndReason) =
        BoardStatus.Finished(GameResult(winner, reason))

    private fun statusOf(game: GameRecord) = LocalGameUiState(game = game).status
}
