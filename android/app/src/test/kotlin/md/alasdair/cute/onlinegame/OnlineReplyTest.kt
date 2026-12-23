package md.alasdair.cute.onlinegame

import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.MatchScore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** A reply from the online game service, as the app's Game concepts. */
class OnlineReplyTest {
    @Test
    fun `each state is translated`() {
        val cases = listOf(
            "waiting" to Snapshot.State.Waiting,
            "playing" to Snapshot.State.Playing,
            "awaitingDouble" to Snapshot.State.AwaitingDouble,
            "betweenGames" to Snapshot.State.BetweenGames,
            "matchOver" to Snapshot.State.MatchOver
        )
        for ((name, state) in cases) {
            assertEquals(name, state, translate(PLAYING.copy(state = name)).game.state)
        }
    }

    @Test
    fun `each side is translated`() {
        for ((name, side) in listOf("white" to Side.White, "black" to Side.Black)) {
            val reply = translate(
                PLAYING.copy(nextDoubler = name, pendingDouble = WireDouble(name, name)),
                seat = name
            )
            assertEquals(side, reply.seat)
            assertEquals(side, reply.game.nextDoubler)
            assertEquals(PendingDouble(side, side), reply.game.pendingDouble)
        }
    }

    @Test
    fun `each result reason is translated`() {
        val cases = listOf(
            Triple("white", "checkmate", GameResult(Side.White, EndReason.Checkmate)),
            Triple("black", "resignation", GameResult(Side.Black, EndReason.Resignation)),
            Triple("white", "doubleDeclined", GameResult(Side.White, EndReason.DoubleDeclined)),
            Triple(null, "stalemate", GameResult(null, EndReason.Stalemate)),
            Triple(null, "insufficientMaterial", GameResult(null, EndReason.InsufficientMaterial))
        )
        for ((winner, reason, result) in cases) {
            val ended = PLAYING.copy(
                state = "betweenGames",
                result = WireResult(winner, reason, 2, 2)
            )
            assertEquals(reason, result, translate(ended).game.result)
        }
    }

    @Test
    fun `the award is the winner's whole stake or the same half to each side`() {
        val win = PLAYING.copy(result = WireResult("black", "checkmate", 0, 8))
        assertEquals(MatchScore(0, 8), translate(win).game.award)
        val draw = PLAYING.copy(result = WireResult(null, "stalemate", 1, 1))
        assertEquals(MatchScore(1, 1), translate(draw).game.award)
        assertNull(translate(PLAYING).game.result)
        assertNull(translate(PLAYING).game.award)
    }

    @Test
    fun `each captured piece kind is translated`() {
        val cases = listOf(
            "pawn" to PieceType.Pawn,
            "knight" to PieceType.Knight,
            "bishop" to PieceType.Bishop,
            "rook" to PieceType.Rook,
            "queen" to PieceType.Queen
        )
        for ((name, type) in cases) {
            val game =
                PLAYING.copy(whiteCaptures = listOf(name), blackCaptures = listOf(name, name))
            assertEquals(Captures(listOf(type), listOf(type, type)), translate(game).game.captures)
        }
    }

    @Test
    fun `each promotion piece kind is translated`() {
        val cases = listOf(
            "queen" to PieceType.Queen,
            "rook" to PieceType.Rook,
            "bishop" to PieceType.Bishop,
            "knight" to PieceType.Knight
        )
        for ((name, type) in cases) {
            val game = PLAYING.copy(legalMoves = listOf(WireMove("a7", "a8", name)))
            assertEquals(
                listOf(Move(Square.of("a7"), Square.of("a8"), type)),
                translate(game).game.legalMoves
            )
        }
    }

    @Test
    fun `the position and legal moves are translated`() {
        val reply = translate(PLAYING.copy(legalMoves = listOf(WireMove("e2", "e4", null))))
        assertEquals(Position.Opening, reply.game.position)
        assertEquals(listOf(Move(Square.of("e2"), Square.of("e4"))), reply.game.legalMoves)
        val waiting = PLAYING.copy(state = "waiting", fen = null, inCheck = null)
        assertNull(translate(waiting).game.position)
    }

    @Test
    fun `the move history is translated, oldest first`() {
        val played = PLAYING.copy(
            moveHistory = listOf(
                WireMove("e2", "e4", null),
                WireMove("d7", "d5", null),
                WireMove("b7", "a8", "knight")
            )
        )
        assertEquals(
            listOf(
                Move(Square.of("e2"), Square.of("e4")),
                Move(Square.of("d7"), Square.of("d5")),
                Move(Square.of("b7"), Square.of("a8"), PieceType.Knight)
            ),
            translate(played).game.moveHistory
        )
        assertEquals(emptyList<Move>(), translate(PLAYING).game.moveHistory)
    }

    @Test
    fun `the stake cap is held`() {
        assertFalse(translate(PLAYING.copy(stake = 32)).game.atMaximumStake)
        assertTrue(translate(PLAYING.copy(stake = 64)).game.atMaximumStake)
    }

    @Test
    fun `each supported match target is translated and any other is rejected`() {
        for (target in listOf(15, 7, 3, 1)) {
            val match = OnlineReply.match("match-1", target, MatchScore.Zero, null, null, null)
            assertEquals(target, match.target)
        }
        for (target in listOf(0, 5, 10, 30)) {
            assertThrows("target $target", UntranslatableReplyException::class.java) {
                OnlineReply.match("match-1", target, MatchScore.Zero, null, null, null)
            }
        }
    }

    @Test
    fun `a reply with a value it can't translate is rejected`() {
        val untranslatable = listOf(
            "an unknown seat side" to { translate(PLAYING, seat = "red") },
            "an unknown state" to { translate(PLAYING.copy(state = "paused")) },
            "an unknown next doubler" to { translate(PLAYING.copy(nextDoubler = "red")) },
            "an unknown offerer" to {
                translate(PLAYING.copy(pendingDouble = WireDouble("red", "black")))
            },
            "an unknown responder" to {
                translate(PLAYING.copy(pendingDouble = WireDouble("white", "red")))
            },
            "an unknown reason" to {
                translate(PLAYING.copy(result = WireResult("white", "timeout", 2, 0)))
            },
            "an unknown winner" to {
                translate(PLAYING.copy(result = WireResult("red", "checkmate", 2, 0)))
            },
            "a draw reason with a winner" to {
                translate(PLAYING.copy(result = WireResult("white", "stalemate", 2, 0)))
            },
            "a win reason without a winner" to {
                translate(PLAYING.copy(result = WireResult(null, "checkmate", 1, 1)))
            },
            "a win award that isn't whole points" to {
                translate(PLAYING.copy(result = WireResult("white", "checkmate", 3, 0)))
            },
            "a negative award" to {
                translate(PLAYING.copy(result = WireResult("white", "checkmate", 2, -2)))
            },
            "a draw award that differs by side" to {
                translate(PLAYING.copy(result = WireResult(null, "stalemate", 1, 2)))
            },
            "an unknown captured piece kind" to {
                translate(PLAYING.copy(whiteCaptures = listOf("dragon")))
            },
            "a captured king" to { translate(PLAYING.copy(blackCaptures = listOf("king"))) },
            "an unknown promotion piece kind" to {
                translate(PLAYING.copy(legalMoves = listOf(WireMove("a7", "a8", "dragon"))))
            },
            "a promotion to a pawn" to {
                translate(PLAYING.copy(legalMoves = listOf(WireMove("a7", "a8", "pawn"))))
            },
            "a move from no square" to {
                translate(PLAYING.copy(legalMoves = listOf(WireMove("z9", "a8", null))))
            },
            "a past move to no square" to {
                translate(PLAYING.copy(moveHistory = listOf(WireMove("e2", "e9", null))))
            },
            "a position that isn't FEN" to { translate(PLAYING.copy(fen = "not a position")) },
            "no position once the game has started" to { translate(PLAYING.copy(fen = null)) },
            "an empty game ID" to { translate(PLAYING.copy(id = "")) },
            "a negative revision" to { translate(PLAYING.copy(revision = -1)) }
        )
        for ((case, reply) in untranslatable) {
            assertThrows(case, UntranslatableReplyException::class.java) { reply() }
        }
    }

    private fun translate(game: WireGame, seat: String = "white") =
        OnlineReply.game(seat, game, null)

    private companion object {
        /** A playing Game at the opening, White to move, as the service writes it. */
        val PLAYING = WireGame(
            "game-1", 3, "playing", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
            false, 1, null, emptyList(), emptyList(), emptyList(), moveHistory = emptyList(),
            clocks = STOPPED_CLOCKS,
            match = openingMatch("match-1")
        )
    }
}
