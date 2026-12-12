package md.alasdair.cute.localgame

import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.localgame.data.AutomaticDecision
import md.alasdair.cute.localgame.data.DoublingCube
import md.alasdair.cute.localgame.data.GameRecord
import md.alasdair.cute.localgame.data.MatchScore
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Each pass-and-play Game transition on the Game model, from a given game to the game it saves.
 * Tests of what reaches the disk stay on the real store, through the board's ViewModel.
 */
class GameTransitionsTest {
    @Test
    fun `offering a double leaves it pending and changes nothing else`() {
        val game = GameRecord(Position.Opening, null, cube = DoublingCube(2, Side.White))
        assertEquals(
            GameRecord(Position.Opening, null, cube = DoublingCube(2, Side.White, pending = true)),
            game.doubleOffered()
        )
    }

    @Test
    fun `taking a double doubles the stake and gives the taker the next offer`() {
        val game = GameRecord(Position.Opening, null, cube = DoublingCube(2, Side.White, true))
        assertEquals(
            GameRecord(Position.Opening, null, cube = DoublingCube(4, Side.Black)),
            game.doubleTaken()
        )
    }

    @Test
    fun `resigning ends the game for the other side at the stake`() {
        val score = MatchScore(2, 6)
        for ((fen, winner, expected) in listOf(
            Triple(Position.OPENING_FEN, Side.Black, MatchScore(2, 10)),
            Triple(AFTER_E4, Side.White, MatchScore(6, 6))
        )) {
            val position = positionFromFen(fen)
            val game = GameRecord(position, null, cube = DoublingCube(2), matchScore = score)
            assertEquals(
                GameRecord(
                    position,
                    GameResult(winner, EndReason.Resignation),
                    cube = DoublingCube(2),
                    matchScore = expected
                ),
                game.resigned()
            )
        }
    }

    @Test
    fun `agreeing a draw splits the stake`() {
        val game = GameRecord(Position.Opening, null, cube = DoublingCube(4, Side.Black))
        assertEquals(
            GameRecord(
                Position.Opening,
                GameResult(null, EndReason.Agreement),
                cube = DoublingCube(4, Side.Black),
                matchScore = MatchScore(4, 4)
            ),
            game.drawAgreed()
        )
    }

    @Test
    fun `the mover answers an automatic double first, then the side to move`() {
        val position = positionFromFen(AFTER_E4)
        for ((pending, responder) in listOf<Pair<AutomaticDecision?, Side?>>(
            null to null,
            AutomaticDecision() to Side.White,
            AutomaticDecision(firstAnswer = true) to Side.Black,
            AutomaticDecision(firstAnswer = false) to Side.Black
        )) {
            val game = GameRecord(position, null, automaticPending = pending)
            assertEquals("pending $pending", responder, game.automaticResponder)
        }
    }

    @Test
    fun `each automatic answer saves the step or the outcome it leads to`() {
        val position = positionFromFen(AFTER_E4)
        val cube = DoublingCube(2, Side.Black)
        val score = MatchScore(2, 0)
        val awaiting = { first: Boolean? ->
            GameRecord(
                position,
                null,
                cube,
                matchScore = score,
                automaticPending = AutomaticDecision(first)
            )
        }
        val ended = { winner: Side?, reason: EndReason, total: MatchScore ->
            GameRecord(position, GameResult(winner, reason), cube, matchScore = total)
        }
        val doubled = GameRecord(position, null, DoublingCube(4, Side.Black), matchScore = score)
        for ((answers, expected) in listOf<Pair<Pair<Boolean?, Boolean>, GameRecord>>(
            (null to true) to awaiting(true),
            (null to false) to awaiting(false),
            (true to true) to doubled,
            (true to false) to ended(Side.White, EndReason.OpponentStopped, MatchScore(6, 0)),
            (false to true) to ended(Side.Black, EndReason.OpponentStopped, MatchScore(2, 4)),
            (false to false) to ended(null, EndReason.BothStopped, MatchScore(4, 2))
        )) {
            val (first, answer) = answers
            assertEquals("answers $answers", expected, awaiting(first).automaticAnswered(answer))
        }
    }

    @Test
    fun `the endgame milestone needs at most four pieces besides kings and pawns`() {
        for ((fen, triggers) in listOf(
            "r3k2r/8/8/8/8/8/4P3/R3K2R w - - 0 1" to true,
            "rn2k2r/8/8/8/8/8/4P3/R3K2R w - - 0 1" to false
        )) {
            val game = GameRecord(positionFromFen(fen), null, openingAvailable = false)
            val next = game.played(Move(sq("e2"), sq("e4")), automaticDoubles = true)
            assertEquals(fen, if (triggers) AutomaticDecision() else null, next.automaticPending)
            assertEquals(fen, !triggers, next.endgameAvailable)
        }
    }

    @Test
    fun `the opening milestone needs six knight and bishop starting squares cleared`() {
        for ((fen, triggers) in listOf(
            // Five cleared: b1, g1, c1, b8 and g8.
            "r1bqkb1r/pppppppp/2n2n2/8/2B5/2N2N2/PPPPPPPP/R2QKB1R w KQkq - 0 1" to false,
            // Six cleared: f1 too.
            "r1bqkb1r/pppppppp/2n2n2/8/2B1P3/2N2N2/PPPPBPPP/R2QK2R w KQkq - 0 1" to true,
            // A white knight on g1 holds it, whichever knight it was: five cleared.
            "r1bqkb1r/pppppppp/2n2n2/8/2B1P3/2N5/PPPPBPPP/R2QK1NR w KQkq - 0 1" to false
        )) {
            val game = GameRecord(positionFromFen(fen), null)
            val next = game.played(Move(sq("h2"), sq("h3")), automaticDoubles = true)
            assertEquals(fen, if (triggers) AutomaticDecision() else null, next.automaticPending)
            assertEquals(fen, !triggers, next.openingAvailable)
            assertEquals(fen, true, next.endgameAvailable)
        }
    }

    private companion object {
        /** White has just played e4 in an endgame; Black is to move. */
        const val AFTER_E4 = "4k3/8/8/8/4P3/8/8/4K2R b K - 0 1"
    }
}
