package md.alasdair.cute.onlinegame

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.localgame.MainDispatcherRule
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.MatchScore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The draw offer, private queued move and answer as this Seat's actions and state. */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineDrawOffersTest {
    @get:Rule val main = MainDispatcherRule()

    private val phone = OnlinePhone(StandardTestDispatcher(main.dispatcher.scheduler))

    @Test
    fun `offering a draw sends the displayed revision and game id`() = runTest {
        val game = open(playing(Side.White, offerDrawAvailable = true))
        phone.service.actAnswer = { offered(Side.White) }

        game.offerDraw()
        advanceUntilIdle()

        val sent = phone.service.acts.single().action
        assertEquals("offerDraw", sent.kind)
        assertEquals(REVISION, sent.expectedRevision)
        assertEquals("game-1", sent.gameId)
        assertEquals(Snapshot.State.AwaitingDraw, game.uiState.value.game?.state)
        assertEquals(PendingDraw(Side.White, Side.Black), game.uiState.value.game?.pendingDraw)
        assertEquals(Connection.Current, game.uiState.value.connection)
    }

    @Test
    fun `only the seat on move with an available offer can offer a draw`() = runTest {
        val cases = listOf(
            playing(Side.White, offerDrawAvailable = false),
            playing(Side.Black, offerDrawAvailable = false),
            reply(
                Side.White,
                Snapshot.State.AwaitingDouble,
                pendingDouble = PendingDouble(Side.White, Side.Black)
            ),
            reply(Side.White, Snapshot.State.AwaitingAutomatic),
            offered(Side.White),
            reply(Side.White, Snapshot.State.BetweenGames),
            reply(Side.White, Snapshot.State.MatchOver)
        )
        for (case in cases) {
            phone.service.acts.clear()
            val game = open(case)
            game.offerDraw()
            advanceUntilIdle()
            assertEquals(
                case.game.state.toString(),
                emptyList<OnlineAction>(),
                phone.service.acts.map {
                    it.action
                }
            )
        }
    }

    @Test
    fun `the offerer queues one legal move with its promotion and no one else can`() = runTest {
        val game = open(
            offered(
                Side.White,
                legalMoves = listOf(
                    move("g1", "f3"),
                    move("a7", "a8", PieceType.Knight)
                )
            )
        )
        game.queueMove(move("g1", "f3"))
        advanceUntilIdle()
        val sent = phone.service.acts.single().action
        assertEquals("queueMove", sent.kind)
        assertEquals("g1", sent.from)
        assertEquals("f3", sent.to)
        assertNull(sent.promotion)
        assertEquals(REVISION, sent.expectedRevision)
        assertEquals("game-1", sent.gameId)

        phone.service.acts.clear()
        val promoting = open(
            offered(Side.White, legalMoves = listOf(move("a7", "a8", PieceType.Knight)))
        )
        promoting.queueMove(move("a7", "a8", PieceType.Knight))
        advanceUntilIdle()
        assertEquals("knight", phone.service.acts.single().action.promotion)

        phone.service.acts.clear()
        val queued = open(offered(Side.White, queued = move("g1", "f3")))
        queued.queueMove(move("g1", "f3"))
        advanceUntilIdle()
        assertEquals(emptyList<OnlineAction>(), phone.service.acts.map { it.action })

        phone.service.acts.clear()
        val illegal = open(offered(Side.White, legalMoves = listOf(move("g1", "f3"))))
        illegal.queueMove(move("e2", "e4"))
        advanceUntilIdle()
        assertEquals(emptyList<OnlineAction>(), phone.service.acts.map { it.action })

        phone.service.acts.clear()
        val responder = open(offered(Side.Black))
        responder.queueMove(move("e7", "e5"))
        advanceUntilIdle()
        assertEquals(emptyList<OnlineAction>(), phone.service.acts.map { it.action })
    }

    @Test
    fun `only the responder can accept or decline the open offer`() = runTest {
        val offerer = open(offered(Side.White))
        offerer.acceptDraw()
        offerer.declineDraw()
        advanceUntilIdle()
        assertEquals(emptyList<OnlineAction>(), phone.service.acts.map { it.action })

        val responder = open(offered(Side.Black))
        responder.acceptDraw()
        advanceUntilIdle()
        assertEquals("acceptDraw", phone.service.acts.single().action.kind)
        assertEquals(REVISION, phone.service.acts.single().action.expectedRevision)

        phone.service.acts.clear()
        val declining = open(offered(Side.Black))
        declining.declineDraw()
        advanceUntilIdle()
        assertEquals("declineDraw", phone.service.acts.single().action.kind)
        assertEquals(REVISION, phone.service.acts.single().action.expectedRevision)
    }

    @Test
    fun `no ordinary game action is possible while a draw answer waits`() = runTest {
        for (seat in listOf(Side.White, Side.Black)) {
            phone.service.acts.clear()
            val game = open(offered(seat, legalMoves = listOf(move("g1", "f3"))))
            game.move(move("g1", "f3"))
            game.offerDouble()
            game.resign()
            game.offerDraw()
            game.answerDouble(true)
            game.answerDouble(false)
            game.answerAutomatic(true)
            game.nextGame()
            advanceUntilIdle()
            assertEquals(seat.name, emptyList<OnlineAction>(), phone.service.acts.map { it.action })
        }
    }

    @Test
    fun `leave match stays available while the draw answer waits`() = runTest {
        val game = open(offered(Side.White, queued = move("g1", "f3")))
        game.leaveMatch()
        advanceUntilIdle()

        assertEquals("leaveMatch", phone.service.acts.single().action.kind)
        assertTrue(offered(Side.White).game.canLeaveMatch)
    }

    @Test
    fun `a lost queued move reply is retried exactly as saved without losing the queue`() =
        runTest {
            val game = open(offered(Side.White, legalMoves = listOf(move("g1", "f3"))))
            phone.service.actAnswer = { ServiceReply.Uncertain }

            game.queueMove(move("g1", "f3"))
            advanceUntilIdle()
            assertEquals(Connection.Disconnected, game.uiState.value.connection)
            assertNull(game.uiState.value.game?.queuedMove)
            game.retry()
            advanceUntilIdle()

            assertEquals(2, phone.service.acts.size)
            assertEquals(phone.service.acts[0].action, phone.service.acts[1].action)
            assertEquals("queueMove", phone.service.acts[0].action.kind)
            assertEquals(1, phone.service.acts.map { it.action.actionId }.distinct().size)
        }

    @Test
    fun `a saved queued move is sent on reopen and shown from its receipt`() = runTest {
        val queue = OnlineAction(
            "saved-queue",
            REVISION,
            "g1",
            "f3",
            kind = "queueMove",
            gameId = "game-1"
        )
        phone.signIns.saved = SIGN_IN
        phone.actions.saved = SavedPendingAction(PLAYER_KEY, queue)
        phone.service.lookupAnswer =
            { _, _ -> offered(Side.White, legalMoves = listOf(move("g1", "f3"))) }
        phone.service.actAnswer =
            {
                offered(
                    Side.White,
                    queued = move("g1", "f3"),
                    legalMoves = emptyList(),
                    revision = REVISION
                )
            }
        val online = phone.launch().also { it.load() }

        val game = OnlineGameViewModel("game-1", online)
        assertEquals(Connection.ActionPending, game.uiState.value.connection)
        advanceUntilIdle()

        assertEquals(listOf(queue), phone.service.acts.map { it.action })
        assertNull(phone.actions.saved)
        assertEquals(Connection.Current, game.uiState.value.connection)
        assertEquals(move("g1", "f3"), game.uiState.value.game?.queuedMove)
    }

    @Test
    fun `a queued move cannot be replaced by a pre-queue reply at the same revision`() = runTest {
        val game = open(offered(Side.White, queued = move("g1", "f3"), legalMoves = emptyList()))
        assertEquals(move("g1", "f3"), game.uiState.value.game?.queuedMove)

        phone.service.lookupAnswer = { _, _ -> offered(Side.White) }
        game.refresh()
        advanceUntilIdle()

        assertEquals(move("g1", "f3"), game.uiState.value.game?.queuedMove)
        assertEquals(emptyList<Move>(), game.uiState.value.game?.legalMoves)
    }

    @Test
    fun `a rejected late queue explains it was not played when the offer was declined`() = runTest {
        val game = open(offered(Side.White, legalMoves = listOf(move("g1", "f3"))))
        phone.service.actAnswer = { ServiceReply.Error(409, "staleRevision") }
        phone.service.lookupAnswer = { _, _ ->
            playing(Side.White, offerDrawAvailable = false, revision = 8)
        }

        game.queueMove(move("g1", "f3"))
        advanceUntilIdle()

        assertEquals(Connection.Current, game.uiState.value.connection)
        assertTrue(game.uiState.value.queueMoveTooLate)
        assertFalse(game.uiState.value.actionRejected)
        assertEquals(Snapshot.State.Playing, game.uiState.value.game?.state)
        assertFalse(game.uiState.value.game!!.offerDrawAvailable)
    }

    @Test
    fun `a late queue after an accepted draw keeps the existing rejection notice`() = runTest {
        val game = open(offered(Side.White, legalMoves = listOf(move("g1", "f3"))))
        phone.service.actAnswer = { ServiceReply.Error(409, "staleRevision") }
        phone.service.lookupAnswer = { _, _ ->
            reply(
                Side.White,
                Snapshot.State.BetweenGames,
                revision = 8,
                result = GameResult(null, EndReason.AgreedDraw),
                award = MatchScore(1, 1),
                match = openingMatch(
                    "game-1"
                ).copy(score = MatchScore(1, 1), ready = MatchReadiness(false, false))
            )
        }

        game.queueMove(move("g1", "f3"))
        advanceUntilIdle()

        assertEquals(Connection.Current, game.uiState.value.connection)
        assertTrue(game.uiState.value.actionRejected)
        assertFalse(game.uiState.value.queueMoveTooLate)
        assertEquals(GameResult(null, EndReason.AgreedDraw), game.uiState.value.game?.result)
    }

    @Test
    fun `a lost answer reply retries the same accept and never sends it twice`() = runTest {
        val game = open(offered(Side.Black))
        phone.service.actAnswer = { ServiceReply.Uncertain }

        game.acceptDraw()
        advanceUntilIdle()
        assertEquals(Connection.Disconnected, game.uiState.value.connection)
        game.retry()
        advanceUntilIdle()

        assertEquals(2, phone.service.acts.size)
        assertEquals(phone.service.acts[0].action, phone.service.acts[1].action)
        assertEquals("acceptDraw", phone.service.acts[0].action.kind)
    }

    private suspend fun TestScope.open(reply: ServiceReply.Game): OnlineGameViewModel {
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

    private fun playing(seat: Side, offerDrawAvailable: Boolean, revision: Long = REVISION) = reply(
        seat,
        Snapshot.State.Playing,
        revision = revision,
        position = if (seat == Side.White) Position.Opening else afterE4(),
        offerDrawAvailable = offerDrawAvailable
    )

    private fun offered(
        seat: Side,
        queued: Move? = null,
        legalMoves: List<Move> = if (seat == Side.White &&
            queued == null
        ) {
            listOf(move("g1", "f3"))
        } else {
            emptyList()
        },
        revision: Long = REVISION
    ) = reply(
        seat,
        Snapshot.State.AwaitingDraw,
        revision = revision,
        legalMoves = legalMoves,
        pendingDraw = PendingDraw(Side.White, Side.Black),
        queuedMove = queued,
        offerDrawAvailable = false
    )

    private fun reply(
        seat: Side,
        state: Snapshot.State,
        revision: Long = REVISION,
        position: Position = Position.Opening,
        legalMoves: List<Move> = emptyList(),
        pendingDouble: PendingDouble? = null,
        pendingDraw: PendingDraw? = null,
        queuedMove: Move? = null,
        offerDrawAvailable: Boolean = false,
        result: GameResult? = null,
        award: MatchScore? = null,
        match: OnlineMatch = openingMatch("game-1")
    ) = ServiceReply.Game(
        seat,
        Snapshot(
            "game-1",
            match,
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
            queuedMove = queuedMove,
            offerDrawAvailable = offerDrawAvailable,
            result = result,
            award = award,
            names = SeatNames("Ada", "Grace")
        ),
        null
    )

    private fun move(from: String, to: String, promotion: PieceType? = null) =
        Move(Square.of(from), Square.of(to), promotion)

    private fun afterE4() = md.alasdair.cute.chess.positionFromFen(
        "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1"
    )

    private companion object {
        const val REVISION = 7L
    }
}
