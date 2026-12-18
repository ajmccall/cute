package md.alasdair.cute.onlinegame

import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.game.CubePlace
import md.alasdair.cute.game.CubeState
import md.alasdair.cute.game.CubeView
import md.alasdair.cute.game.Took
import md.alasdair.cute.localgame.data.Captures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the online game screen says on one phone, derived from the Game the service confirmed,
 * this phone's Seat and the connection (online-game, Screens and surfaces and Interface text).
 */
class OnlineBoardViewTest {
    @Test
    fun `at the start each phone shows the cube at 1, free, on its own strip, live on its turn`() {
        val start = snapshot()

        assertEquals(
            CubeView(1, CubePlace.Free(Side.White), CubeState.Live),
            viewOf(start, Side.White).cube
        )
        assertEquals(
            CubeView(1, CubePlace.Free(Side.Black), CubeState.Held),
            viewOf(start, Side.Black).cube
        )
    }

    @Test
    fun `after a take both phones show the cube on the taker's strip, live only for the taker`() {
        val taken = snapshot(position = BLACK_TO_MOVE, stake = 2, nextDoubler = Side.Black)

        assertEquals(
            CubeView(2, CubePlace.Owned(Side.Black), CubeState.Live),
            viewOf(taken, Side.Black).cube
        )
        assertEquals(
            CubeView(2, CubePlace.Owned(Side.Black), CubeState.Held),
            viewOf(taken, Side.White).cube
        )
        val takerWaits = snapshot(stake = 2, nextDoubler = Side.Black)
        assertEquals(CubeState.Held, viewOf(takerWaits, Side.Black).cube.state)
    }

    @Test
    fun `while an offer waits both phones show the cube in the centre at the next stake`() {
        val offered = offered(stake = 4)

        for (seat in Side.entries) {
            assertEquals(
                CubeView(8, CubePlace.Centre, CubeState.Offered),
                viewOf(offered, seat).cube
            )
        }
        assertTrue(viewOf(offered, Side.Black).cubeAnswers)
        assertFalse(viewOf(offered, Side.White).cubeAnswers)
    }

    @Test
    fun `the cube is never live at 64, nor while disconnected or an action is unconfirmed`() {
        val start = snapshot()

        assertEquals(CubeState.Held, viewOf(snapshot(stake = 64), Side.White).cube.state)
        for (connection in listOf(
            Connection.Disconnected,
            Connection.ActionPending,
            Connection.Checking
        )) {
            assertEquals(CubeState.Held, viewOf(start, Side.White, connection).cube.state)
            assertFalse(viewOf(offered(), Side.Black, connection).cubeAnswers)
        }
    }

    @Test
    fun `an automatic decision rings the cube where it sits`() {
        val automatic = snapshot(
            state = Snapshot.State.AwaitingAutomatic,
            stake = 2,
            nextDoubler = Side.Black,
            pendingAutomatic = PendingAutomatic("decision", 2, 4, null)
        )

        assertEquals(
            CubeView(2, CubePlace.Owned(Side.Black), CubeState.Automatic),
            viewOf(automatic, Side.White).cube
        )
    }

    @Test
    fun `a finished game shows the final stake on the winner's strip`() {
        val declined = finished(GameResult(Side.White, EndReason.DoubleDeclined), stake = 4)

        assertEquals(
            CubeView(4, CubePlace.Final(Side.White, Side.White), CubeState.Held),
            viewOf(declined, Side.Black).cube
        )
    }

    @Test
    fun `the headline is Your move on your turn and the side to move otherwise, with Check`() {
        assertEquals(
            OnlineAbove(headline = OnlineHeadline.YourMove),
            aboveOf(snapshot(), Side.White)
        )
        assertEquals(
            OnlineAbove(headline = OnlineHeadline.ToMove(Side.White)),
            aboveOf(snapshot(), Side.Black)
        )
        val check = snapshot(position = BLACK_TO_MOVE, inCheck = true)
        assertEquals(
            OnlineAbove(headline = OnlineHeadline.YourMove, lines = listOf(OnlineLine.Check)),
            aboveOf(check, Side.Black)
        )
        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.ToMove(Side.Black),
                lines = listOf(OnlineLine.Check)
            ),
            aboveOf(check, Side.White)
        )
    }

    @Test
    fun `the strip of the side to move carries Your move or To move`() {
        val whiteToMove = viewOf(snapshot(), Side.White)
        assertEquals(StripTag.YourMove, whiteToMove.yourTag)
        assertNull(whiteToMove.opponentTag)

        val blackToMove = viewOf(snapshot(), Side.Black)
        assertNull(blackToMove.yourTag)
        assertEquals(StripTag.ToMove, blackToMove.opponentTag)

        val offeredView = viewOf(offered(), Side.Black)
        assertNull(offeredView.yourTag)
        assertNull(offeredView.opponentTag)
    }

    @Test
    fun `the responder is told of the offer and the offerer waits for the responder`() {
        val offered = offered(stake = 4)

        assertEquals(
            OnlineAbove(headline = OnlineHeadline.Doubles(Side.White, 8)),
            aboveOf(offered, Side.Black)
        )
        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.WaitingFor(Side.Black),
                lines = listOf(OnlineLine.YouDoubled(8))
            ),
            aboveOf(offered, Side.White)
        )
    }

    @Test
    fun `after a take the taker reads You took and the offerer reads who took`() {
        val taken = snapshot(stake = 2, nextDoubler = Side.Black)
        val state = { seat: Side -> state(taken, seat).copy(took = Took(Side.Black, 2)) }

        assertEquals(
            listOf(OnlineLine.YouTook(2)),
            OnlineBoardView.of(state(Side.Black))?.above?.lines
        )
        assertEquals(
            listOf(OnlineLine.Took(Side.Black, 2)),
            OnlineBoardView.of(state(Side.White))?.above?.lines
        )
    }

    @Test
    fun `only the responder gets Take and Decline in the answer row, live while current`() {
        val offered = offered(stake = 4)

        assertEquals(OnlineAnswers.Double(4), viewOf(offered, Side.Black).answers)
        assertTrue(viewOf(offered, Side.Black).answersLive)
        assertNull(viewOf(offered, Side.White).answers)
        assertFalse(viewOf(offered, Side.Black, Connection.ActionPending).answersLive)
    }

    @Test
    fun `Resign is live only on your turn while nothing waits`() {
        assertTrue(viewOf(snapshot(), Side.White).resignLive)
        assertFalse(viewOf(snapshot(), Side.Black).resignLive)
        assertFalse(viewOf(offered(), Side.White).resignLive)
        assertFalse(viewOf(offered(), Side.Black).resignLive)
        assertFalse(viewOf(snapshot(), Side.White, Connection.ActionPending).resignLive)
        assertFalse(viewOf(snapshot(), Side.White, Connection.Disconnected).resignLive)
        assertFalse(viewOf(snapshot(), Side.White, promotion = Square.of("a8")).resignLive)
    }

    @Test
    fun `everything that comes to you is in the answer row`() {
        val automatic = snapshot(
            state = Snapshot.State.AwaitingAutomatic,
            pendingAutomatic = PendingAutomatic("decision", 1, 2, null)
        )
        assertEquals(OnlineAnswers.Automatic(1, 2), viewOf(automatic, Side.White).answers)
        val answered = automatic.copy(
            pendingAutomatic = PendingAutomatic("decision", 1, 2, AutomaticAnswer.Stop)
        )
        assertNull(viewOf(answered, Side.White).answers)
        assertEquals(
            OnlineAnswers.Retry,
            viewOf(snapshot(), Side.White, Connection.Disconnected).answers
        )
        assertEquals(
            OnlineAnswers.CancelPromotion(Square.of("a7")),
            viewOf(snapshot(), Side.White, promotion = Square.of("a7")).answers
        )
        val over = finished(GameResult(Side.Black, EndReason.Checkmate))
        assertEquals(OnlineAnswers.NextSteps, viewOf(over, Side.White).answers)
    }

    @Test
    fun `the board is locked while a decision waits and playable only on your current turn`() {
        assertTrue(viewOf(offered(), Side.White).locked)
        assertFalse(viewOf(snapshot(), Side.White).locked)
        assertTrue(viewOf(snapshot(), Side.White).canMove)
        assertFalse(viewOf(snapshot(), Side.Black).canMove)
        assertFalse(viewOf(snapshot(), Side.White, Connection.Checking).canMove)
    }

    @Test
    fun `an unconfirmed action says Checking your action and Not confirmed, and marks the move`() {
        val move = Move(Square.of("e2"), Square.of("e4"))
        val view = checkNotNull(
            OnlineBoardView.of(
                state(snapshot(), Side.White, Connection.ActionPending)
                    .copy(unconfirmedMove = move)
            )
        )

        assertEquals(OnlineAbove(headline = OnlineHeadline.CheckingAction), view.above)
        assertEquals(StripTag.NotConfirmed, view.yourTag)
        assertEquals(setOf(Square.of("e2"), Square.of("e4")), view.unconfirmed)
        assertFalse(view.canMove)
        assertFalse(view.resignLive)
        assertNull(view.answers)
    }

    @Test
    fun `while disconnected the last confirmed position is labelled, Paused, with Retry`() {
        val view = viewOf(snapshot(), Side.White, Connection.Disconnected)

        assertEquals(
            OnlineAbove(OnlineEyebrow.LastConfirmed, OnlineHeadline.Disconnected),
            view.above
        )
        assertEquals(StripTag.Paused, view.yourTag)
        assertEquals(OnlineAnswers.Retry, view.answers)
        assertEquals(CubeState.Held, view.cube.state)
        assertFalse(view.canMove)
    }

    @Test
    fun `a rejected action says Action not applied over the position, whatever comes next`() {
        val rejected = { game: Snapshot, seat: Side, connection: Connection ->
            checkNotNull(
                OnlineBoardView.of(state(game, seat, connection).copy(actionRejected = true))
            )
        }

        val yours = rejected(snapshot(), Side.White, Connection.Current)
        assertEquals(OnlineAbove(headline = OnlineHeadline.Rejected), yours.above)
        assertEquals(StripTag.YourMove, yours.yourTag)
        assertTrue(yours.canMove)
        assertEquals(
            OnlineAbove(headline = OnlineHeadline.Rejected),
            rejected(snapshot(), Side.White, Connection.Checking).above
        )
        // What now comes to you keeps its headline, and the rejection is said under it.
        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.Doubles(Side.White, 2),
                lines = listOf(OnlineLine.Rejected)
            ),
            rejected(offered(), Side.Black, Connection.Current).above
        )
        assertEquals(
            OnlineAbove(
                OnlineEyebrow.GameOver,
                OnlineHeadline.Wins(Side.Black, 1),
                listOf(OnlineLine.Rejected, OnlineLine.Reason(EndReason.Checkmate, byYou = true))
            ),
            rejected(
                finished(GameResult(Side.Black, EndReason.Checkmate)),
                Side.White,
                Connection.Current
            ).above
        )
    }

    @Test
    fun `while the resign confirmation is open the game actions, the cube and the board wait`() {
        val view = checkNotNull(
            OnlineBoardView.of(state(snapshot(), Side.White), confirming = true)
        )

        assertFalse(view.resignLive)
        assertFalse(view.canMove)
        assertTrue(view.locked)
        assertEquals(CubeState.Held, view.cube.state)
        assertNull(view.answers)
    }

    @Test
    fun `the screen while confirming is the open screen with everything paused`() {
        val games = listOf(
            snapshot(),
            snapshot(position = BLACK_TO_MOVE, stake = 2, nextDoubler = Side.Black),
            offered(stake = 4),
            finished(GameResult(Side.White, EndReason.Resignation)),
            snapshot(
                state = Snapshot.State.AwaitingAutomatic,
                pendingAutomatic = PendingAutomatic("decision", 2, 4, null)
            )
        )
        for (game in games) {
            for (seat in Side.entries) {
                for (connection in listOf(Connection.Current, Connection.Disconnected)) {
                    val state = state(game, seat, connection)
                    assertEquals(
                        OnlineBoardView.of(state, confirming = true),
                        OnlineBoardView.of(state)?.whileConfirming()
                    )
                }
            }
        }
    }

    @Test
    fun `the chip says Connected, Checking or Offline, and nothing once the game is gone`() {
        assertEquals(ConnectionChipState.Connected, Connection.Current.chip())
        assertEquals(ConnectionChipState.Checking, Connection.Checking.chip())
        assertEquals(ConnectionChipState.Checking, Connection.ActionPending.chip())
        assertEquals(ConnectionChipState.Offline, Connection.Disconnected.chip())
        for (gone in listOf(
            Connection.Removed,
            Connection.Expired,
            Connection.Cancelled,
            Connection.SignedOut
        )) {
            assertNull(gone.chip())
        }
    }

    private fun aboveOf(game: Snapshot, seat: Side) = viewOf(game, seat).above

    private fun viewOf(
        game: Snapshot,
        seat: Side,
        connection: Connection = Connection.Current,
        promotion: Square? = null
    ): OnlineBoardView = checkNotNull(OnlineBoardView.of(state(game, seat, connection), promotion))

    private fun state(game: Snapshot, seat: Side, connection: Connection = Connection.Current) =
        OnlineGameState(game = game, seat = seat, connection = connection)

    private fun offered(stake: Int = 1) = snapshot(
        state = Snapshot.State.AwaitingDouble,
        stake = stake,
        pendingDouble = PendingDouble(offerer = Side.White, responder = Side.Black)
    )

    private fun finished(result: GameResult, stake: Int = 1) =
        snapshot(state = Snapshot.State.Finished, stake = stake, result = result)

    private fun snapshot(
        state: Snapshot.State = Snapshot.State.Playing,
        position: Position = Position.Opening,
        inCheck: Boolean = false,
        stake: Int = 1,
        nextDoubler: Side? = null,
        pendingDouble: PendingDouble? = null,
        result: GameResult? = null,
        pendingAutomatic: PendingAutomatic? = null
    ) = Snapshot(
        id = "game-example",
        revision = 3,
        state = state,
        position = position,
        inCheck = inCheck,
        stake = stake,
        nextDoubler = nextDoubler,
        captures = Captures.None,
        legalMoves = emptyList(),
        pendingDouble = pendingDouble,
        result = result,
        pendingAutomatic = pendingAutomatic
    )

    private companion object {
        val BLACK_TO_MOVE =
            positionFromFen("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1")
    }
}
