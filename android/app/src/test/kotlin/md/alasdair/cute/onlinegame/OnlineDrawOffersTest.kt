package md.alasdair.cute.onlinegame

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.localgame.MainDispatcherRule
import md.alasdair.cute.localgame.data.Captures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The draw offer, its answer and the play that goes on beside it, as this Seat's actions. */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineDrawOffersTest {
    @get:Rule val main = MainDispatcherRule()

    private val phone = OnlinePhone(StandardTestDispatcher(main.dispatcher.scheduler))

    @Test
    fun `offering a draw sends the displayed revision and game id`() = runTest {
        val game = open(playing(Side.White, offerDrawAvailable = true))
        phone.service.actAnswer = { whiteOffered(Side.White) }

        game.offerDraw()
        advanceUntilIdle()

        val sent = phone.service.acts.single().action
        assertEquals("offerDraw", sent.kind)
        assertEquals(REVISION, sent.expectedRevision)
        assertEquals("game-1", sent.gameId)
        assertEquals(OFFER, game.uiState.value.game?.pendingDraw)
        assertEquals(Connection.Current, game.uiState.value.connection)
    }

    @Test
    fun `only the seat on move with an available offer can offer a draw`() = runTest {
        val cases = listOf(
            playing(Side.White, offerDrawAvailable = false),
            playing(Side.Black, offerDrawAvailable = true),
            reply(
                Side.White,
                Snapshot.State.AwaitingDouble,
                pendingDouble = PendingDouble(Side.White, Side.Black)
            ),
            reply(Side.White, Snapshot.State.AwaitingAutomatic),
            whiteOffered(Side.White),
            reply(Side.White, Snapshot.State.BetweenGames),
            reply(Side.White, Snapshot.State.MatchOver)
        )
        for (case in cases) {
            val game = open(case)
            game.offerDraw()
            advanceUntilIdle()
            assertEquals(case.game.state.toString(), emptyList<String>(), sentKinds())
        }
    }

    @Test
    fun `the responder answers that offer by its identity, on either player's turn`() = runTest {
        for (position in listOf(Position.Opening, AFTER_E4)) {
            val accepting = open(whiteOffered(Side.Black, position))
            accepting.acceptDraw()
            advanceUntilIdle()
            val accepted = phone.service.acts.single().action
            assertEquals("acceptDraw", accepted.kind)
            assertEquals("offer-1", accepted.offerId)
            assertEquals(REVISION, accepted.expectedRevision)

            val declining = open(whiteOffered(Side.Black, position))
            declining.declineDraw()
            advanceUntilIdle()
            val declined = phone.service.acts.single().action
            assertEquals("declineDraw", declined.kind)
            assertEquals("offer-1", declined.offerId)
        }
    }

    @Test
    fun `the offerer can't answer its own offer, and no one can without one`() = runTest {
        for (case in listOf(whiteOffered(Side.White), playing(Side.Black, false))) {
            val game = open(case)
            game.acceptDraw()
            game.declineDraw()
            advanceUntilIdle()
            assertEquals(emptyList<String>(), sentKinds())
        }
    }

    @Test
    fun `the offerer moves as usual and its offer stays open`() = runTest {
        val e4 = move("e2", "e4")
        val game = open(whiteOffered(Side.White, legalMoves = listOf(e4)))
        phone.service.actAnswer = { whiteOffered(Side.White, AFTER_E4, revision = REVISION + 1) }

        game.move(e4)
        advanceUntilIdle()

        assertEquals(listOf("move"), sentKinds())
        assertEquals(AFTER_E4, game.uiState.value.game?.position)
        assertEquals(OFFER, game.uiState.value.game?.pendingDraw)
    }

    @Test
    fun `the responder on its turn can move or double`() = runTest {
        val e5 = move("e7", "e5")
        val offered = whiteOffered(Side.Black, AFTER_E4, legalMoves = listOf(e5))
        val actions = mapOf<String, (OnlineGameViewModel) -> Unit>(
            "move" to { it.move(e5) },
            "offerDouble" to { it.offerDouble() }
        )
        for ((kind, act) in actions) {
            act(open(offered))
            advanceUntilIdle()
            assertEquals(listOf(kind), sentKinds())
        }
    }

    @Test
    fun `the offerer on its turn can't double`() = runTest {
        open(whiteOffered(Side.White)).offerDouble()
        advanceUntilIdle()

        assertEquals(emptyList<String>(), sentKinds())
    }

    @Test
    fun `either seat can resign on either player's turn, whether or not an offer is open`() =
        runTest {
            for (seat in Side.entries) {
                val cases = listOf(
                    playing(seat, offerDrawAvailable = false),
                    whiteOffered(seat),
                    whiteOffered(seat, AFTER_E4)
                )
                for (case in cases) {
                    open(case).resign()
                    advanceUntilIdle()
                    val sent = phone.service.acts.single().action
                    assertEquals("resign", sent.kind)
                    assertEquals("game-1", sent.gameId)
                }
            }
        }

    @Test
    fun `no one can resign while a double waits or once the game is over`() = runTest {
        val states = Snapshot.State.entries - Snapshot.State.Playing
        for (state in states) {
            for (seat in Side.entries) {
                open(reply(seat, state)).resign()
                advanceUntilIdle()
                assertEquals("$state $seat", emptyList<String>(), sentKinds())
            }
        }
    }

    /** A double committed first: it is there to answer, and nothing was resigned (C46). */
    @Test
    fun `a resignation that arrives after a double is said as not applied, over the double`() =
        runTest {
            val game = open(playing(Side.Black, offerDrawAvailable = false))
            val doubled = reply(
                Side.Black,
                Snapshot.State.AwaitingDouble,
                REVISION + 1,
                pendingDouble = PendingDouble(Side.White, Side.Black)
            )
            phone.service.actAnswer = { ServiceReply.Error(422, "actionNotAllowed") }
            phone.service.lookupAnswer = { _, _ -> doubled }

            game.resign()
            advanceUntilIdle()

            assertTrue(game.uiState.value.actionRejected)
            assertEquals(doubled.game, game.uiState.value.game)
            assertNull(phone.actions.saved)
        }

    @Test
    fun `out of turn an open offer allows neither seat a move or a double`() = runTest {
        val cases = listOf(
            whiteOffered(Side.Black, legalMoves = listOf(move("e7", "e5"))),
            whiteOffered(Side.White, AFTER_E4, legalMoves = listOf(move("e2", "e4")))
        )
        for (case in cases) {
            val game = open(case)
            game.move(case.game.legalMoves.single())
            game.offerDouble()
            advanceUntilIdle()
            assertEquals(case.seat.name, emptyList<String>(), sentKinds())
        }
    }

    @Test
    fun `either seat can leave the match while an offer is open`() = runTest {
        for (seat in Side.entries) {
            open(whiteOffered(seat)).leaveMatch()
            advanceUntilIdle()
            assertEquals(listOf("leaveMatch"), sentKinds())
        }
    }

    @Test
    fun `a lost answer reply retries the same answer to the same offer`() = runTest {
        val game = open(whiteOffered(Side.Black))
        phone.service.actAnswer = { ServiceReply.Uncertain }

        game.acceptDraw()
        advanceUntilIdle()
        assertEquals(Connection.Disconnected, game.uiState.value.connection)
        game.retry()
        advanceUntilIdle()

        assertEquals(2, phone.service.acts.size)
        assertEquals(phone.service.acts[0].action, phone.service.acts[1].action)
        assertEquals("offer-1", phone.service.acts[1].action.offerId)
    }

    /** The offer closed before the answer arrived: it changes nothing (online-game#C57). */
    @Test
    fun `an answer to an offer that has closed is said as not applied, over the latest game`() =
        runTest {
            val game = open(whiteOffered(Side.Black))
            val closed = reply(Side.Black, Snapshot.State.AwaitingAutomatic, REVISION + 1)
            phone.service.actAnswer = { ServiceReply.Error(409, "staleRevision") }
            phone.service.lookupAnswer = { _, _ -> closed }

            game.acceptDraw()
            advanceUntilIdle()

            assertEquals(1, phone.service.acts.size)
            assertTrue(game.uiState.value.actionRejected)
            assertEquals(closed.game, game.uiState.value.game)
            assertNull(phone.actions.saved)
        }

    private fun sentKinds() = phone.service.acts.map { it.action.kind }

    private suspend fun TestScope.open(reply: ServiceReply.Game): OnlineGameViewModel {
        phone.service.acts.clear()
        phone.signIns.saved = SIGN_IN
        phone.actions.saved = null
        phone.service.lookupAnswer = { _, _ -> reply }
        phone.service.actAnswer = { reply }
        val online = phone.launch().also { it.load() }
        return OnlineGameViewModel(reply.game.match.id, online).also {
            it.refresh()
            advanceUntilIdle()
        }
    }

    /** White is on move, with no offer open. */
    private fun playing(seat: Side, offerDrawAvailable: Boolean) =
        reply(seat, Snapshot.State.Playing, offerDrawAvailable = offerDrawAvailable)

    /** White has offered a draw, on [seat]'s phone, with White or Black on move. */
    private fun whiteOffered(
        seat: Side,
        position: Position = Position.Opening,
        legalMoves: List<Move> = emptyList(),
        revision: Long = REVISION
    ) = reply(seat, Snapshot.State.Playing, revision, position, legalMoves, pendingDraw = OFFER)

    private fun reply(
        seat: Side,
        state: Snapshot.State,
        revision: Long = REVISION,
        position: Position = Position.Opening,
        legalMoves: List<Move> = emptyList(),
        pendingDouble: PendingDouble? = null,
        pendingDraw: PendingDraw? = null,
        offerDrawAvailable: Boolean = false
    ) = ServiceReply.Game(
        seat,
        Snapshot(
            "game-1",
            openingMatch("game-1"),
            revision,
            state,
            position,
            false,
            1,
            null,
            Captures.None,
            legalMoves,
            pendingDouble = pendingDouble,
            pendingDraw = pendingDraw,
            offerDrawAvailable = offerDrawAvailable,
            names = SeatNames("Ada", "Grace")
        ),
        null
    )

    private fun move(from: String, to: String) = Move(Square.of(from), Square.of(to))

    private companion object {
        const val REVISION = 7L
        val OFFER = PendingDraw("offer-1", offerer = Side.White, responder = Side.Black)
        val AFTER_E4 =
            positionFromFen("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1")
    }
}
