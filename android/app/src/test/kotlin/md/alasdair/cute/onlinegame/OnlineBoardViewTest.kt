package md.alasdair.cute.onlinegame

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Piece
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.game.CubePlace
import md.alasdair.cute.game.CubeState
import md.alasdair.cute.game.CubeView
import md.alasdair.cute.game.Took
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.MatchScore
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
    private val time = TestTimeSource()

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
        val taken = snapshot(position = AFTER_E4, stake = 2, nextDoubler = Side.Black)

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
    fun `an offer puts the cube in the centre at the next stake, raised only to answer it`() {
        val offered = offered(stake = 4)

        assertEquals(
            CubeView(8, CubePlace.Centre, CubeState.Offered),
            viewOf(offered, Side.Black).cube
        )
        assertEquals(
            CubeView(8, CubePlace.Centre, CubeState.Waiting),
            viewOf(offered, Side.White).cube
        )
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
    fun `an offer lies flat for the player answering while they can't answer it`() {
        val waiting = CubeView(2, CubePlace.Centre, CubeState.Waiting)

        for (connection in listOf(
            Connection.Disconnected,
            Connection.ActionPending,
            Connection.Checking
        )) {
            assertEquals(waiting, viewOf(offered(), Side.Black, connection).cube)
        }
        assertEquals(waiting, viewOf(offered(), Side.Black).whileConfirming().cube)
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
        val check = snapshot(position = AFTER_E4, inCheck = true)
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
    fun `the Clock of the side to move is outlined until both Players have moved`() {
        for ((position, onMove) in listOf(
            Position.Opening to Side.White,
            AFTER_E4 to Side.Black
        )) {
            assertClockMarked(snapshot(position = position), onMove, ClockLook.Outlined)
        }
    }

    @Test
    fun `the Clock of the side to move is filled while it runs, whoever has to answer a draw`() {
        val blackToMove = snapshot(position = AFTER_E4).running(Side.Black)

        assertClockMarked(blackToMove, Side.Black, ClockLook.Filled)
        assertClockMarked(
            whiteOfferedDraw(AFTER_E4).running(Side.Black),
            Side.Black,
            ClockLook.Filled
        )
        assertClockMarked(whiteOfferedDraw().running(Side.White), Side.White, ClockLook.Filled)
    }

    @Test
    fun `the Clock of the side to move is outlined while a double or an automatic double waits`() {
        assertClockMarked(offered(), Side.White, ClockLook.Outlined)
        assertClockMarked(
            snapshot(
                state = Snapshot.State.AwaitingAutomatic,
                position = AFTER_E4,
                pendingAutomatic = PendingAutomatic("decision", 1, 2, null)
            ),
            Side.Black,
            ClockLook.Outlined
        )
    }

    @Test
    fun `a running Clock at zero is outlined until the service decides`() {
        val whiteToMove = snapshot().running(Side.White, left = 8.seconds)

        time += 8.seconds

        assertClockMarked(whiteToMove, Side.White, ClockLook.Outlined)
    }

    @Test
    fun `both Clocks are plain on a finished board`() {
        val lost = GameResult(Side.Black, EndReason.OutOfTime)
        for (game in listOf(finished(lost), matchOver(lost))) {
            for (seat in Side.entries) {
                assertEquals(ClockLook.Plain, viewOf(game, seat).yourClock)
                assertEquals(ClockLook.Plain, viewOf(game, seat).opponentClock)
            }
        }
    }

    @Test
    fun `a running Clock stays filled while the board isn't current`() {
        for (connection in listOf(
            Connection.Checking,
            Connection.Disconnected,
            Connection.ActionPending
        )) {
            assertClockMarked(
                snapshot().running(Side.White),
                Side.White,
                ClockLook.Filled,
                connection
            )
        }
    }

    @Test
    fun `Black is told that Clocks start after their first move, and White never is`() {
        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.YourMove,
                lines = listOf(OnlineLine.ClocksStartAfterYourMove)
            ),
            aboveOf(snapshot(position = AFTER_E4), Side.Black)
        )
        assertEquals(emptyList<OnlineLine>(), lines(snapshot(position = AFTER_E4), Side.White))
        for (seat in Side.entries) {
            assertEquals(emptyList<OnlineLine>(), lines(snapshot(), seat))
            // Both have moved: White's second move, then Black's.
            for (position in listOf(AFTER_E4_E5, AFTER_NF3)) {
                assertEquals(emptyList<OnlineLine>(), lines(snapshot(position = position), seat))
            }
        }
    }

    @Test
    fun `any other caption replaces the one about the first move`() {
        val first = snapshot(position = AFTER_E4, stake = 2, nextDoubler = Side.Black)
        val took = state(first, Side.Black).copy(took = Took(Side.Black, 2))
        assertEquals(
            listOf(OnlineLine.YouTook(2)),
            checkNotNull(OnlineBoardView.of(took)).above.lines
        )
        assertEquals(
            listOf(
                OnlineLine.DrawCaption(listOf(OnlineLine.Turn(OnlineHeadline.YourMove))),
                DrawHint.OrPlayOn
            ),
            lines(whiteOfferedDraw(AFTER_E4), Side.Black)
        )
    }

    @Test
    fun `offline says your Clock still runs, and at zero that the result comes later`() {
        val yours = snapshot().running(Side.White, left = 8.seconds)
        val offline = { game: Snapshot, seat: Side ->
            viewOf(game, seat, Connection.Disconnected).above
        }
        val nothingMore = OnlineAbove(OnlineEyebrow.LastConfirmed, OnlineHeadline.Disconnected)

        assertEquals(
            nothingMore.copy(lines = listOf(OnlineLine.YourClockRuns)),
            offline(yours, Side.White)
        )
        assertEquals(nothingMore, offline(yours, Side.Black))
        assertEquals(nothingMore, offline(snapshot(), Side.White))
        assertEquals(nothingMore, offline(offered(), Side.White))

        time += 8.seconds

        for (seat in Side.entries) {
            assertEquals(
                nothingMore.copy(lines = listOf(OnlineLine.ResultOnReconnecting)),
                offline(yours, seat)
            )
        }
    }

    /** The phone waits for the service, which alone decides (online-game#C69). */
    @Test
    fun `at zero the board, the cube, the game actions and draw answers pause`() {
        val offeredToBlack = whiteOfferedDraw(AFTER_E4).running(Side.Black, left = 1.seconds)
            .copy(offerDrawAvailable = true)
        val whitesTurn = snapshot().running(Side.White, left = 1.seconds)
        val before = viewOf(offeredToBlack, Side.Black)
        assertTrue(before.canMove && before.resignLive && before.answersLive)

        time += 1.seconds

        for ((game, seat) in listOf(
            offeredToBlack to Side.Black,
            offeredToBlack to Side.White,
            whitesTurn to Side.White,
            whitesTurn to Side.Black
        )) {
            val view = viewOf(game, seat)
            assertFalse(view.canMove)
            assertFalse(view.resignLive)
            assertFalse(view.offerDrawLive)
            assertEquals(CubeState.Held, view.cube.state)
            assertFalse(view.locked)
            // Only what the service decides waits for it: the moves so far can be looked at (C82).
            assertTrue(view.canStep)
        }
        val answers = viewOf(offeredToBlack, Side.Black)
        assertEquals(OnlineAnswers.Draw(1), answers.answers)
        assertFalse(answers.answersLive)
        // It shows no result, and Retry still works.
        assertEquals(OnlineHeadline.YourMove, viewOf(whitesTurn, Side.White).above.headline)
        assertTrue(viewOf(whitesTurn, Side.White, Connection.Disconnected).answersLive)
    }

    /** Not confirmed is the only tag: a Clock says whose move it is (online-game, tags). */
    @Test
    fun `your strip says Not confirmed only while your action is unconfirmed`() {
        for (seat in Side.entries) {
            assertTrue(viewOf(snapshot(), seat, Connection.ActionPending).notConfirmed)
            for (connection in listOf(
                Connection.Current,
                Connection.Checking,
                Connection.Disconnected
            )) {
                assertFalse(viewOf(snapshot(), seat, connection).notConfirmed)
            }
        }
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

    /** Offer draw acts only on your turn while the service says you may offer (C51). */
    @Test
    fun `Offer draw is live only on your current turn while this turn's offer is unused`() {
        val mayOffer = snapshot().copy(offerDrawAvailable = true)

        assertTrue(viewOf(mayOffer, Side.White).offerDrawLive)
        assertFalse(viewOf(mayOffer, Side.Black).offerDrawLive)
        assertFalse(viewOf(snapshot().copy(offerDrawAvailable = false), Side.White).offerDrawLive)
        assertFalse(viewOf(mayOffer, Side.White, Connection.Checking).offerDrawLive)
        assertFalse(viewOf(mayOffer, Side.White, promotion = Square.of("e8")).offerDrawLive)
        assertFalse(viewOf(offered().copy(offerDrawAvailable = true), Side.White).offerDrawLive)
    }

    @Test
    fun `Resign is live on either player's turn, and pauses while anything else waits`() {
        val automatic = snapshot(
            state = Snapshot.State.AwaitingAutomatic,
            pendingAutomatic = PendingAutomatic("decision", 1, 2, null)
        )
        val resigned = GameResult(Side.White, EndReason.Resignation)
        for (seat in Side.entries) {
            assertTrue(viewOf(snapshot(), seat).resignLive)
            assertTrue(viewOf(whiteOfferedDraw(), seat).resignLive)
            assertTrue(viewOf(whiteOfferedDraw(position = AFTER_E4), seat).resignLive)
            for (waiting in listOf(offered(), automatic, finished(resigned))) {
                assertFalse("${waiting.state} $seat", viewOf(waiting, seat).resignLive)
            }
            for (connection in Connection.entries - Connection.Current) {
                assertFalse(viewOf(snapshot(), seat, connection).resignLive)
            }
        }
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
        assertEquals(
            OnlineAnswers.BetweenGames(nextGame = true),
            viewOf(over, Side.White).answers
        )
        assertEquals(
            OnlineAnswers.NextSteps,
            viewOf(matchOver(GameResult(Side.Black, EndReason.Checkmate)), Side.White).answers
        )
    }

    /** Your total is on your strip at the bottom and the opponent's on theirs, whatever colour. */
    @Test
    fun `each strip holds its own Player's confirmed total, in half points`() {
        val scored = snapshot().let {
            it.copy(match = it.match.copy(score = MatchScore(whiteHalves = 22, blackHalves = 3)))
        }

        val black = viewOf(scored, Side.Black)
        assertEquals(3, black.yourTotal)
        assertEquals(22, black.opponentTotal)
        val white = viewOf(scored, Side.White)
        assertEquals(22, white.yourTotal)
        assertEquals(3, white.opponentTotal)
    }

    @Test
    fun `between games Next game goes once yours is confirmed, and Leave match stays`() {
        val oneReady = finished(GameResult(Side.Black, EndReason.Checkmate)).let {
            it.copy(match = it.match.copy(ready = MatchReadiness(white = true, black = false)))
        }

        assertEquals(
            OnlineAnswers.BetweenGames(nextGame = false),
            viewOf(oneReady, Side.White).answers
        )
        assertEquals(OnlineHeadline.WaitingReady, viewOf(oneReady, Side.White).above.headline)
        assertEquals(
            OnlineAnswers.BetweenGames(nextGame = true),
            viewOf(oneReady, Side.Black).answers
        )
        assertEquals(OnlineHeadline.YouWin(1), viewOf(oneReady, Side.Black).above.headline)
    }

    /**
     * Both Players' readiness is the caption under the result's reason line, by captured name,
     * the opponent's first, as their strip is above yours (online-game#C44, D3).
     */
    @Test
    fun `between games both Players' readiness is said under the reason, by name`() {
        val oneReady = finished(GameResult(Side.Black, EndReason.Checkmate)).let {
            it.copy(
                match = it.match.copy(ready = MatchReadiness(white = true, black = false)),
                names = SeatNames("Ada", "Grace")
            )
        }

        assertEquals(
            OnlineAbove(
                OnlineEyebrow.GameOver,
                OnlineHeadline.YouWin(1),
                listOf(
                    OnlineLine.Reason(EndReason.Checkmate, byYou = false),
                    OnlineLine.Readiness(
                        listOf(PlayerReady("Ada", true), PlayerReady("Grace", false))
                    )
                )
            ),
            aboveOf(oneReady, Side.Black)
        )
        assertEquals(
            OnlineLine.Readiness(listOf(PlayerReady("Grace", false), PlayerReady("Ada", true))),
            aboveOf(oneReady, Side.White).lines.last()
        )
        assertTrue(
            aboveOf(matchOver(GameResult(Side.Black, EndReason.Checkmate)), Side.White).lines
                .none { it is OnlineLine.Readiness }
        )
    }

    @Test
    fun `at match over the match result is the headline over the game's reason`() {
        val won = matchOver(
            GameResult(Side.Black, EndReason.Checkmate),
            MatchResult(Side.Black, MatchResult.Reason.TargetReached)
        )
        assertEquals(
            OnlineAbove(
                OnlineEyebrow.GameOver,
                OnlineHeadline.YouWonMatch,
                listOf(OnlineLine.Reason(EndReason.Checkmate, byYou = false))
            ),
            aboveOf(won, Side.Black)
        )
        assertEquals(OnlineHeadline.YouLostMatch, aboveOf(won, Side.White).headline)
        val drawn = matchOver(
            GameResult(null, EndReason.AgreedDraw),
            MatchResult(null, MatchResult.Reason.TargetReached)
        )
        assertEquals(OnlineHeadline.MatchDrawn, aboveOf(drawn, Side.White).headline)
    }

    @Test
    fun `a conceded match says who conceded, with no game over and no award`() {
        val conceded = matchOver(
            result = null,
            match = MatchResult(Side.White, MatchResult.Reason.Concession)
        )

        assertEquals(
            OnlineAbove(headline = OnlineHeadline.WonByConcession),
            aboveOf(conceded, Side.White)
        )
        assertEquals(
            OnlineAbove(headline = OnlineHeadline.LostByConcession),
            aboveOf(conceded, Side.Black)
        )
        assertEquals(OnlineAnswers.NextSteps, viewOf(conceded, Side.Black).answers)
    }

    @Test
    fun `an agreed draw is a finished game with its own reason`() {
        val agreed = finished(GameResult(null, EndReason.AgreedDraw), stake = 2)

        assertEquals(
            OnlineAbove(
                OnlineEyebrow.GameOver,
                OnlineHeadline.Draw(2),
                listOf(OnlineLine.Reason(EndReason.AgreedDraw, byYou = false), NEITHER_READY)
            ),
            aboveOf(agreed, Side.White)
        )
    }

    /**
     * The recipient sees the offer over whose turn it is, then Check, and answers in the answer
     * row, before and after the offerer moves (online-game#C39, C52).
     */
    @Test
    fun `the recipient sees the offer and the turn on one caption, and answers on either turn`() {
        val before = whiteOfferedDraw(stake = 4)
        val after = whiteOfferedDraw(position = AFTER_E4, inCheck = true, stake = 4)

        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.DrawOffered(Side.White),
                lines = listOf(
                    OnlineLine.DrawCaption(
                        listOf(OnlineLine.Turn(OnlineHeadline.ToMove(Side.White)))
                    ),
                    DrawHint.AnswerOrWait
                )
            ),
            aboveOf(before, Side.Black)
        )
        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.DrawOffered(Side.White),
                lines = listOf(
                    OnlineLine.DrawCaption(
                        listOf(OnlineLine.Turn(OnlineHeadline.YourMove), OnlineLine.Check)
                    ),
                    DrawHint.OrPlayOn
                )
            ),
            aboveOf(after, Side.Black)
        )
        for (offered in listOf(before, after)) {
            assertEquals(OnlineAnswers.Draw(4), viewOf(offered, Side.Black).answers)
            assertTrue(viewOf(offered, Side.Black).answersLive)
            assertFalse(viewOf(offered, Side.Black, Connection.ActionPending).answersLive)
            assertNull(viewOf(offered, Side.White).answers)
        }
    }

    /** The offerer keeps the turn headline, with Check before their offer (online-game#C52). */
    @Test
    fun `the offerer sees the turn, and that they offered a draw, before and after they move`() {
        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.YourMove,
                lines = listOf(
                    OnlineLine.DrawCaption(listOf(OnlineLine.YouOfferedDraw)),
                    DrawHint.StandsUntilAnswer
                )
            ),
            aboveOf(whiteOfferedDraw(), Side.White)
        )
        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.ToMove(Side.Black),
                lines = listOf(
                    OnlineLine.DrawCaption(listOf(OnlineLine.Check, OnlineLine.YouOfferedDraw)),
                    DrawHint.MoveDeclines
                )
            ),
            aboveOf(whiteOfferedDraw(position = AFTER_E4, inCheck = true), Side.White)
        )
    }

    /** One message at a time: a draw message shows instead (online-game#C24). */
    @Test
    fun `Both continued gives way to an open offer and to a decline, then returns`() {
        val bothContinued = AutomaticOutcome(
            2,
            AutomaticAnswer.Continue,
            AutomaticAnswer.Continue,
            AutomaticOutcome.Outcome.BothContinued
        )
        val lines = { game: Snapshot, seat: Side ->
            aboveOf(game.copy(automaticOutcome = bothContinued), seat).lines
        }

        assertEquals(
            listOf(
                OnlineLine.DrawCaption(listOf(OnlineLine.YouOfferedDraw)),
                DrawHint.StandsUntilAnswer
            ),
            lines(whiteOfferedDraw(stake = 2), Side.White)
        )
        assertEquals(
            listOf(
                OnlineLine.DrawCaption(
                    listOf(OnlineLine.Turn(OnlineHeadline.ToMove(Side.White)))
                ),
                DrawHint.AnswerOrWait
            ),
            lines(whiteOfferedDraw(stake = 2), Side.Black)
        )

        val declined = snapshot(stake = 2).copy(offerDrawAvailable = false)
        assertEquals(
            listOf(
                OnlineLine.DrawCaption(listOf(OnlineLine.DrawDeclined)),
                DrawHint.OfferAgainNextTurn
            ),
            lines(declined.copy(drawDeclined = true), Side.White)
        )
        assertEquals(listOf(OnlineLine.BothContinued), lines(declined, Side.Black))
        // Once the offerer has moved, on both phones.
        for (seat in Side.entries) {
            assertEquals(
                listOf(OnlineLine.BothContinued),
                lines(snapshot(position = AFTER_E4, stake = 2), seat)
            )
        }
    }

    /** Play goes on, but the offerer can't double (online-game#C35, C36, C46, C72). */
    @Test
    fun `under an open draw offer the seat on move plays on, and its offerer can't double`() {
        val onMove = mapOf(
            Side.White to whiteOfferedDraw(),
            Side.Black to whiteOfferedDraw(position = AFTER_E4)
        )
        for ((seat, offered) in onMove) {
            val mover = viewOf(offered, seat)
            assertTrue(mover.canMove)
            assertTrue(mover.resignLive)
            assertFalse(mover.offerDrawLive)
            assertEquals(seat == Side.White, mover.drawOfferOpen)
            assertFalse(mover.locked)
            val waiting = viewOf(offered, seat.opponent)
            assertFalse(waiting.canMove)
            assertEquals(seat == Side.Black, waiting.drawOfferOpen)
            assertFalse(waiting.locked)
        }
        assertEquals(CubeState.Held, viewOf(onMove.getValue(Side.White), Side.White).cube.state)
        assertEquals(CubeState.Live, viewOf(onMove.getValue(Side.Black), Side.Black).cube.state)
        assertFalse(viewOf(snapshot(), Side.White).drawOfferOpen)
    }

    @Test
    fun `choosing a promotion takes the answer row from the draw offer until it is cancelled`() {
        val offered = whiteOfferedDraw(position = AFTER_E4)
        val choosing = viewOf(offered, Side.Black, promotion = Square.of("a2"))

        assertEquals(OnlineAnswers.CancelPromotion(Square.of("a2")), choosing.answers)
        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.PromotePawn,
                lines = listOf(DrawHint.PromotionDeclines)
            ),
            choosing.above
        )
        assertFalse(choosing.resignLive)
        assertEquals(OnlineAnswers.Draw(1), viewOf(offered, Side.Black).answers)
        // Your own open offer isn't declined by your move.
        assertEquals(
            OnlineAbove(headline = OnlineHeadline.PromotePawn),
            viewOf(whiteOfferedDraw(), Side.White, promotion = Square.of("a7")).above
        )
    }

    /**
     * Told on either player's turn until they next move, with when they can offer again until
     * they can (online-game#C55).
     */
    @Test
    fun `after a decline the offerer sees that under the turn, with Check first`() {
        val beforeMoving = snapshot().copy(drawDeclined = true, offerDrawAvailable = false)
        val afterMoving = snapshot(position = AFTER_E4, inCheck = true)
            .copy(drawDeclined = true, offerDrawAvailable = false)
        val nextTurn = snapshot(inCheck = true)
            .copy(drawDeclined = true, offerDrawAvailable = true)

        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.YourMove,
                lines = listOf(
                    OnlineLine.DrawCaption(listOf(OnlineLine.DrawDeclined)),
                    DrawHint.OfferAgainNextTurn
                )
            ),
            aboveOf(beforeMoving, Side.White)
        )
        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.ToMove(Side.Black),
                lines = listOf(
                    OnlineLine.DrawCaption(listOf(OnlineLine.Check, OnlineLine.DrawDeclined)),
                    DrawHint.OfferAgainNextTurn
                )
            ),
            aboveOf(afterMoving, Side.White)
        )
        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.YourMove,
                lines = listOf(
                    OnlineLine.DrawCaption(listOf(OnlineLine.Check, OnlineLine.DrawDeclined))
                )
            ),
            aboveOf(nextTurn, Side.White)
        )
        assertEquals(
            OnlineAbove(headline = OnlineHeadline.YourMove),
            aboveOf(snapshot().copy(offerDrawAvailable = false), Side.White)
        )
    }

    /** `drawDeclined` stays true through a double and a take: theirs show first (C55, C73). */
    @Test
    fun `a double, a take and an automatic double each say theirs instead of the decline`() {
        val doubled = offered().copy(drawDeclined = true)
        assertEquals(
            OnlineAbove(headline = OnlineHeadline.Doubles(Side.White, 2)),
            aboveOf(doubled, Side.Black)
        )

        val taken = snapshot(position = AFTER_E4, stake = 2, nextDoubler = Side.White)
            .copy(drawDeclined = true, offerDrawAvailable = false)
        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.ToMove(Side.Black),
                lines = listOf(OnlineLine.YouTook(2))
            ),
            checkNotNull(
                OnlineBoardView.of(state(taken, Side.White).copy(took = Took(Side.White, 2)))
            ).above
        )
        assertEquals(
            listOf(
                OnlineLine.DrawCaption(listOf(OnlineLine.DrawDeclined)),
                DrawHint.OfferAgainNextTurn
            ),
            aboveOf(taken, Side.White).lines
        )

        val automatic = snapshot(
            state = Snapshot.State.AwaitingAutomatic,
            pendingAutomatic = PendingAutomatic("decision", 1, 2, null)
        ).copy(drawDeclined = true)
        for (seat in Side.entries) {
            assertEquals(
                OnlineAbove(
                    OnlineEyebrow.ChoiceIsPrivate,
                    OnlineHeadline.AutomaticDouble,
                    listOf(OnlineLine.OnlyOneWins(1))
                ),
                aboveOf(automatic, seat)
            )
        }
    }

    /** Neither a rejection nor the draw message hides the other (online-game#C38, C52, C55). */
    @Test
    fun `a rejected action is said with an open offer or a decline`() {
        val rejected = { game: Snapshot, seat: Side ->
            checkNotNull(
                OnlineBoardView.of(state(game, seat).copy(actionRejected = true))
            ).above
        }

        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.DrawOffered(Side.White),
                lines = listOf(
                    OnlineLine.Rejected,
                    OnlineLine.DrawCaption(
                        listOf(OnlineLine.Turn(OnlineHeadline.ToMove(Side.White)))
                    ),
                    DrawHint.AnswerOrWait
                )
            ),
            rejected(whiteOfferedDraw(), Side.Black)
        )
        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.Rejected,
                lines = listOf(
                    OnlineLine.DrawCaption(listOf(OnlineLine.DrawDeclined)),
                    DrawHint.OfferAgainNextTurn
                )
            ),
            rejected(
                snapshot().copy(drawDeclined = true, offerDrawAvailable = false),
                Side.White
            )
        )
    }

    @Test
    fun `Decline names the match when the offerer's award would end it`() {
        val nearTheEnd = offered(stake = 4).let {
            it.copy(match = it.match.copy(score = MatchScore(whiteHalves = 22)))
        }

        assertEquals(
            OnlineAnswers.Double(4, endsMatch = true),
            viewOf(nearTheEnd, Side.Black).answers
        )
        assertEquals(
            OnlineAnswers.Double(4, endsMatch = false),
            viewOf(offered(4), Side.Black).answers
        )
        assertTrue(nearTheEnd.awardEndsMatch(Side.White))
        assertFalse(nearTheEnd.awardEndsMatch(Side.Black))
    }

    @Test
    fun `Decline names the match using the confirmed target at every target`() {
        val cases = listOf(
            Triple(1, 0, true),
            Triple(3, 2, false),
            Triple(3, 4, true),
            Triple(7, 10, false),
            Triple(7, 12, true),
            Triple(15, 26, false),
            Triple(15, 28, true)
        )
        for ((target, whiteHalves, endsMatch) in cases) {
            val offered = offered(stake = 1).let {
                it.copy(
                    match = OnlineMatch(
                        "match-example",
                        target,
                        MatchScore(whiteHalves = whiteHalves, blackHalves = 0),
                        null,
                        null
                    )
                )
            }
            assertEquals(
                "target $target with $whiteHalves half points",
                OnlineAnswers.Double(1, endsMatch = endsMatch),
                viewOf(offered, Side.Black).answers
            )
            assertEquals(endsMatch, offered.awardEndsMatch(Side.White))
        }
    }

    @Test
    fun `at target one a stake one draw stays between games and a stake two draw ends it`() {
        val drawnAtOne = snapshot(
            state = Snapshot.State.BetweenGames,
            stake = 1,
            result = GameResult(null, EndReason.AgreedDraw),
            match = OnlineMatch(
                "match-one",
                1,
                MatchScore(whiteHalves = 1, blackHalves = 1),
                MatchReadiness(white = false, black = false),
                null
            )
        )
        val between = viewOf(drawnAtOne, Side.White)
        assertEquals(OnlineHeadline.Draw(1), between.above.headline)
        assertEquals(OnlineAnswers.BetweenGames(nextGame = true), between.answers)
        assertEquals(1, between.yourTotal)
        assertEquals(1, between.opponentTotal)

        val drawnMatch = snapshot(
            state = Snapshot.State.MatchOver,
            stake = 2,
            result = GameResult(null, EndReason.AgreedDraw),
            match = OnlineMatch(
                "match-one",
                1,
                MatchScore(whiteHalves = 2, blackHalves = 2),
                null,
                MatchResult(null, MatchResult.Reason.TargetReached)
            )
        )
        val over = viewOf(drawnMatch, Side.White)
        assertEquals(OnlineHeadline.MatchDrawn, over.above.headline)
        assertEquals(OnlineAnswers.NextSteps, over.answers)
        assertEquals(2, over.yourTotal)
        assertEquals(2, over.opponentTotal)
    }

    @Test
    fun `the confirmed target does not restrict doubling`() {
        val matchOne = OnlineMatch("match-one", 1, MatchScore.Zero, null, null)
        val atOne = snapshot(match = matchOne)
        assertEquals(CubeState.Live, viewOf(atOne, Side.White).cube.state)

        val offeredAtThirtyTwo = snapshot(
            state = Snapshot.State.AwaitingDouble,
            stake = 32,
            pendingDouble = PendingDouble(offerer = Side.White, responder = Side.Black),
            match = matchOne
        )
        assertEquals(
            CubeView(64, CubePlace.Centre, CubeState.Offered),
            viewOf(offeredAtThirtyTwo, Side.Black).cube
        )
    }

    @Test
    fun `an award past the target is shown in full`() {
        val beyond = snapshot(
            state = Snapshot.State.MatchOver,
            stake = 2,
            result = GameResult(Side.White, EndReason.Resignation),
            match = OnlineMatch(
                "match-one",
                1,
                MatchScore(whiteHalves = 4, blackHalves = 0),
                null,
                MatchResult(Side.White, MatchResult.Reason.TargetReached)
            )
        )

        val view = viewOf(beyond, Side.White)

        assertEquals(4, view.yourTotal)
        assertEquals(0, view.opponentTotal)
        assertEquals(OnlineHeadline.YouWonMatch, view.above.headline)
        assertTrue(beyond.awardEndsMatch(Side.White))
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
    fun `an unconfirmed action says Checking your action, Not confirmed, and marks its square`() {
        val move = Move(Square.of("e2"), Square.of("e4"))
        val game = snapshot().copy(legalMoves = listOf(move))
        val view = checkNotNull(
            OnlineBoardView.of(
                state(game, Side.White, Connection.ActionPending)
                    .copy(unconfirmedAction = MOVE_SENT)
            )
        )

        assertEquals(OnlineAbove(headline = OnlineHeadline.CheckingAction), view.above)
        assertTrue(view.notConfirmed)
        // The piece is shown on its new square, the only one marked.
        assertNull(view.shown.position[Square.of("e2")])
        assertEquals(Piece(Side.White, PieceType.Pawn), view.shown.position[Square.of("e4")])
        assertEquals(setOf(Square.of("e4")), view.unconfirmed)
        assertFalse(view.canMove)
        assertFalse(view.resignLive)
        assertNull(view.answers)
    }

    /** The moves so far can be looked at while any other action waits (online-game#C82). */
    @Test
    fun `the move arrows pause only while your own move or double is unconfirmed`() {
        val waitingFor = { action: OnlineAction ->
            checkNotNull(
                OnlineBoardView.of(
                    state(snapshot(), Side.White, Connection.ActionPending)
                        .copy(unconfirmedAction = action)
                )
            )
        }

        assertFalse(waitingFor(MOVE_SENT).canStep)
        assertFalse(waitingFor(sent("offerDouble")).canStep)
        for (other in listOf("offerDraw", "declineDraw", "resign")) {
            assertTrue(other, waitingFor(sent(other)).canStep)
        }
    }

    /** As on reopening the match after the service played the move and its reply was lost. */
    @Test
    fun `a saved move that the confirmed game already holds changes nothing on the board`() {
        val played = positionFromFen("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1")
        val view = checkNotNull(
            OnlineBoardView.of(
                state(snapshot(position = played), Side.White, Connection.ActionPending)
                    .copy(unconfirmedAction = MOVE_SENT)
            )
        )

        assertEquals(played, view.shown.position)
    }

    /** Disconnected with an action already sent, only the strip and the square say more (C38). */
    @Test
    fun `while disconnected an unconfirmed action keeps Not confirmed and its square's mark`() {
        val offline = state(snapshot(), Side.White, Connection.Disconnected)
        val waiting =
            checkNotNull(OnlineBoardView.of(offline.copy(unconfirmedAction = MOVE_SENT)))

        assertEquals(Position.Opening, waiting.shown.position)
        assertTrue(waiting.notConfirmed)
        assertEquals(setOf(Square.of("e4")), waiting.unconfirmed)
        val nothingSent = checkNotNull(OnlineBoardView.of(offline))
        assertFalse(nothingSent.notConfirmed)
        assertEquals(nothingSent.above, waiting.above)
        assertEquals(OnlineAnswers.Retry, waiting.answers)
        assertFalse(waiting.canMove)
        assertFalse(waiting.resignLive)
    }

    @Test
    fun `while disconnected the last confirmed position is labelled, with Retry`() {
        val view = viewOf(snapshot(), Side.White, Connection.Disconnected)

        assertEquals(
            OnlineAbove(OnlineEyebrow.LastConfirmed, OnlineHeadline.Disconnected),
            view.above
        )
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
        assertFalse(yours.notConfirmed)
        assertTrue(yours.canMove)
        // The refresh after it checks first, as any check does (online-game, checking).
        for (game in listOf(snapshot(), offered())) {
            assertEquals(
                OnlineAbove(OnlineEyebrow.LastConfirmed, OnlineHeadline.Checking),
                rejected(game, Side.White, Connection.Checking).above
            )
        }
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
                listOf(
                    OnlineLine.Rejected,
                    OnlineLine.Reason(EndReason.Checkmate, byYou = true),
                    NEITHER_READY
                )
            ),
            rejected(
                finished(GameResult(Side.Black, EndReason.Checkmate)),
                Side.White,
                Connection.Current
            ).above
        )
    }

    @Test
    fun `while a confirmation is open the game actions, the cube and the board wait`() {
        val view = viewOf(snapshot(), Side.White).whileConfirming()

        assertFalse(view.resignLive)
        assertFalse(view.offerDrawLive)
        assertFalse(view.canMove)
        assertTrue(view.locked)
        assertEquals(CubeState.Held, view.cube.state)
        assertNull(view.answers)
    }

    /** They pause where they are, as the game actions do (online-game#C36). */
    @Test
    fun `while a confirmation is open the answers to a draw offer stay, paused`() {
        for (position in listOf(Position.Opening, AFTER_E4)) {
            val open = viewOf(whiteOfferedDraw(position), Side.Black)
            assertTrue(open.answersLive)

            val confirming = open.whileConfirming()

            assertEquals(OnlineAnswers.Draw(1), confirming.answers)
            assertFalse(confirming.answersLive)
            assertEquals(open.above, confirming.above)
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

    private fun lines(game: Snapshot, seat: Side) = aboveOf(game, seat).lines

    private fun viewOf(
        game: Snapshot,
        seat: Side,
        connection: Connection = Connection.Current,
        promotion: Square? = null
    ): OnlineBoardView = checkNotNull(OnlineBoardView.of(state(game, seat, connection), promotion))

    private fun state(game: Snapshot, seat: Side, connection: Connection = Connection.Current) =
        OnlineGameState(
            game = game,
            seat = seat,
            connection = connection,
            unconfirmedAction = sent("resign").takeIf { connection == Connection.ActionPending }
        )

    private fun offered(stake: Int = 1) = snapshot(
        state = Snapshot.State.AwaitingDouble,
        stake = stake,
        pendingDouble = PendingDouble(offerer = Side.White, responder = Side.Black)
    )

    /** White offered a draw at [stake], and has moved since when Black is on move. */
    private fun whiteOfferedDraw(
        position: Position = Position.Opening,
        inCheck: Boolean = false,
        stake: Int = 1
    ) = snapshot(
        position = position,
        inCheck = inCheck,
        stake = stake,
        pendingDraw = PendingDraw("offer", offerer = Side.White, responder = Side.Black),
        offerDrawAvailable = false
    )

    /** A finished game between games, neither Player's Next game confirmed yet. */
    private fun finished(result: GameResult, stake: Int = 1) =
        snapshot(state = Snapshot.State.BetweenGames, stake = stake, result = result).let {
            it.copy(match = it.match.copy(ready = MatchReadiness(white = false, black = false)))
        }

    private fun matchOver(
        result: GameResult?,
        match: MatchResult = MatchResult(result?.winner, MatchResult.Reason.TargetReached)
    ) = snapshot(state = Snapshot.State.MatchOver, result = result).let {
        it.copy(match = it.match.copy(result = match))
    }

    private fun snapshot(
        state: Snapshot.State = Snapshot.State.Playing,
        position: Position = Position.Opening,
        inCheck: Boolean = false,
        stake: Int = 1,
        nextDoubler: Side? = null,
        pendingDouble: PendingDouble? = null,
        pendingDraw: PendingDraw? = null,
        result: GameResult? = null,
        pendingAutomatic: PendingAutomatic? = null,
        // As the service says on any turn whose offer is unused.
        offerDrawAvailable: Boolean = true,
        match: OnlineMatch = openingMatch("match-example")
    ) = Snapshot(
        id = "game-example",
        match = match,
        revision = 3,
        state = state,
        position = position,
        inCheck = inCheck,
        stake = stake,
        nextDoubler = nextDoubler,
        captures = Captures.None,
        legalMoves = emptyList(),
        pendingDouble = pendingDouble,
        pendingDraw = pendingDraw,
        result = result,
        pendingAutomatic = pendingAutomatic,
        offerDrawAvailable = offerDrawAvailable
    )

    /** This Game with [side]'s Clock running, [left] to go. */
    private fun Snapshot.running(side: Side, left: Duration = 9.minutes) = copy(
        clocks = Clocks(left, left, Clocks.Counting(side, time.markNow()))
    )

    /** On both phones, the Clock of [onMove] looks like [look] and the other is plain. */
    private fun assertClockMarked(
        game: Snapshot,
        onMove: Side,
        look: ClockLook,
        connection: Connection = Connection.Current
    ) {
        val mover = viewOf(game, onMove, connection)
        assertEquals(look, mover.yourClock)
        assertEquals(ClockLook.Plain, mover.opponentClock)
        val other = viewOf(game, onMove.opponent, connection)
        assertEquals(look, other.opponentClock)
        assertEquals(ClockLook.Plain, other.yourClock)
    }

    private companion object {
        /** An action of this phone's that the service hasn't confirmed. */
        fun sent(kind: String) = OnlineAction("action", 1, kind = kind, gameId = "game")

        val MOVE_SENT = sent("move").copy(from = "e2", to = "e4")

        /** Between games with no names captured, before either Player's Next game. */
        val NEITHER_READY =
            OnlineLine.Readiness(listOf(PlayerReady(null, false), PlayerReady(null, false)))
    }
}
