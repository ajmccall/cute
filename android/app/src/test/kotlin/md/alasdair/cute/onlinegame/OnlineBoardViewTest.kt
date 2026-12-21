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

    /**
     * A cached board is not presented as current (online-game, Checking or retry status): no
     * strip says whose move it is until the game is current again, only your strip's status.
     */
    @Test
    fun `a board that isn't current carries no turn tag`() {
        for (seat in Side.entries) {
            val checking = viewOf(snapshot(), seat, Connection.Checking)
            assertNull(checking.yourTag)
            assertNull(checking.opponentTag)

            val offline = viewOf(snapshot(), seat, Connection.Disconnected)
            assertEquals(StripTag.Paused, offline.yourTag)
            assertNull(offline.opponentTag)

            val unconfirmed = viewOf(snapshot(), seat, Connection.ActionPending)
            assertEquals(StripTag.NotConfirmed, unconfirmed.yourTag)
            assertNull(unconfirmed.opponentTag)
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
        assertFalse(
            checkNotNull(OnlineBoardView.of(state(mayOffer, Side.White), confirming = true))
                .offerDrawLive
        )
        assertFalse(viewOf(offered().copy(offerDrawAvailable = true), Side.White).offerDrawLive)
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

    /** No ordinary move is legal while a draw waits, so no turn or check is said. */
    @Test
    fun `a game awaiting a draw answer has no turn status`() {
        val offered = snapshot(
            state = Snapshot.State.AwaitingDraw,
            inCheck = true,
            pendingDraw = PendingDraw(offerer = Side.White, responder = Side.Black)
        )

        assertEquals(
            OnlineAbove(headline = OnlineHeadline.DrawOffered(Side.White)),
            aboveOf(offered, Side.Black)
        )
        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.WaitingFor(Side.Black),
                lines = listOf(OnlineLine.YouOfferedDraw)
            ),
            aboveOf(offered, Side.White)
        )
        assertFalse(viewOf(offered, Side.Black).canMove)
        assertNull(viewOf(offered, Side.White).yourTag)
    }

    /**
     * Only the offerer selects while the offer waits, to queue a move: the board isn't dimmed
     * for them until it is queued, and then the queued move is the caption under the waiting
     * headline, after You offered a draw (online-game#C53, D5).
     */
    @Test
    fun `the offerer may queue one move, said under the waiting headline once confirmed`() {
        val offered = drawOffered()
        val queued = offered.copy(queuedMove = G1_F3)

        assertTrue(viewOf(offered, Side.White).canMove)
        assertTrue(viewOf(offered, Side.White).queuing)
        assertFalse(viewOf(offered, Side.White).locked)
        assertFalse(viewOf(offered, Side.White, Connection.ActionPending).canMove)
        assertFalse(viewOf(offered, Side.White, promotion = Square.of("a8")).canMove)
        assertTrue(viewOf(offered, Side.White, promotion = Square.of("a8")).queuing)
        assertFalse(viewOf(offered, Side.Black).queuing)
        assertTrue(viewOf(offered, Side.Black).locked)
        assertFalse(viewOf(queued, Side.White).canMove)
        assertTrue(viewOf(queued, Side.White).locked)
        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.WaitingFor(Side.Black),
                // The queued move is the one caption, in place of You offered a draw.
                lines = listOf(OnlineLine.QueuedMove(G1_F3))
            ),
            aboveOf(queued, Side.White)
        )
        assertEquals(
            OnlineAbove(headline = OnlineHeadline.DrawOffered(Side.White)),
            aboveOf(queued, Side.Black)
        )
    }

    /**
     * Back on move after a declined offer, the offerer is told under their turn until they
     * move, and told when their queue came too late (online-game#C55, C57).
     */
    @Test
    fun `after a decline the offerer's turn says the draw was declined until they move`() {
        val declined = snapshot().copy(offerDrawAvailable = false)

        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.YourMove,
                lines = listOf(OnlineLine.DrawDeclined)
            ),
            aboveOf(declined, Side.White)
        )
        assertEquals(
            OnlineAbove(
                headline = OnlineHeadline.YourMove,
                lines = listOf(OnlineLine.QueueTooLate)
            ),
            checkNotNull(
                OnlineBoardView.of(state(declined, Side.White).copy(queueMoveTooLate = true))
            ).above
        )
        assertEquals(
            OnlineAbove(headline = OnlineHeadline.YourMove),
            aboveOf(snapshot().copy(offerDrawAvailable = true), Side.White)
        )
        assertEquals(
            OnlineAbove(headline = OnlineHeadline.ToMove(Side.White)),
            aboveOf(declined, Side.Black)
        )
    }

    /** Only the recipient answers, in the answer row, while current (online-game#C52). */
    @Test
    fun `the recipient gets Accept draw and Decline draw in the answer row, the offerer none`() {
        val offered = drawOffered(stake = 4)

        assertEquals(OnlineAnswers.Draw(4), viewOf(offered, Side.Black).answers)
        assertTrue(viewOf(offered, Side.Black).answersLive)
        assertFalse(viewOf(offered, Side.Black, Connection.ActionPending).answersLive)
        assertNull(viewOf(offered, Side.White).answers)
        assertTrue(viewOf(offered, Side.Black).locked)
        assertFalse(viewOf(offered, Side.Black).canMove)
        assertFalse(viewOf(offered, Side.Black).resignLive)
        assertEquals(CubeState.Held, viewOf(offered, Side.White).cube.state)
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
        val view = checkNotNull(
            OnlineBoardView.of(
                state(snapshot(), Side.White, Connection.ActionPending)
                    .copy(unconfirmedMove = move)
            )
        )

        assertEquals(OnlineAbove(headline = OnlineHeadline.CheckingAction), view.above)
        assertEquals(StripTag.NotConfirmed, view.yourTag)
        // The destination only, as the design draws it (2.4); the piece stays on its square.
        assertEquals(setOf(Square.of("e4")), view.unconfirmed)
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

    /** White offered a draw at [stake]; Black answers. */
    private fun drawOffered(stake: Int = 1) = snapshot(
        state = Snapshot.State.AwaitingDraw,
        stake = stake,
        pendingDraw = PendingDraw(offerer = Side.White, responder = Side.Black)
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

    private companion object {
        val G1_F3 = Move(Square.of("g1"), Square.of("f3"))

        /** Between games with no names captured, before either Player's Next game. */
        val NEITHER_READY =
            OnlineLine.Readiness(listOf(PlayerReady(null, false), PlayerReady(null, false)))

        val BLACK_TO_MOVE =
            positionFromFen("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1")
    }
}
