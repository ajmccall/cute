package md.alasdair.cute.onlinegame

import android.content.Context
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import md.alasdair.cute.CuteNavigation
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.toFen
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.localgame.boardAccessibilityValidator
import md.alasdair.cute.localgame.data.MatchScore
import md.alasdair.cute.onlinegame.data.OnlinePlayerRepository
import md.alasdair.cute.onlinegame.data.OnlineStatus
import md.alasdair.cute.onlinegame.data.SignedInGame
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Run with check-online-match: the redesigned online board, the real HTTPS service and a peer
 * using the same wire client. Each Player reads their own match total on their own strip, the
 * band above says the turn, offer, readiness and result, and Leave match is in More.
 */
@RunWith(AndroidJUnit4::class)
class OnlineMatchServiceTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun lostScoringAndReadinessRepliesRecoverAndPeerCanResumeConcessionAfterRequeue() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = context.filesDir.resolve("online-match-test.json")
        assumeTrue("Run check-online-match for the isolated HTTPS fixture", input.isFile)
        rule.enableAccessibilityChecks(boardAccessibilityValidator())
        val json = JSONObject(input.readText())
        val baseUrl = json.getString("baseUrl")
        val players = json.getJSONArray("players")
        fun player(index: Int): PlayerSignIn = players.getJSONObject(index).let {
            signedInPlayer(
                baseUrl,
                it.getString("playerKey"),
                it.getString("playerToken"),
                it.getString("name")
            )
        }
        val first = player(0)
        val peer = player(1)
        val client = OnlineServiceClient(baseUrl)
        val live = HttpsServiceTransport()
        val transport = DropAcceptedActionReply(live)
        val alias = "match-check-${UUID.randomUUID()}"
        val file = context.noBackupFilesDir.resolve(alias)
        val actions = SecurePendingActionStore(file, alias)
        fun phone(player: PlayerSignIn) = onlinePlayerRepository(
            signIns = MemorySignInStore(player),
            actions = actions,
            transport = transport
        )
        var repository by mutableStateOf(phone(first))
        try {
            rule.setContent {
                CuteTheme {
                    key(repository) { MatchTestNavigation(repository) }
                }
            }
            openEntry()
            tap("Play")
            await("Waiting for an opponent")
            val paired = client.matchmake(
                peer.playerToken,
                UUID.randomUUID().toString(),
                OnlineTarget.Fifteen
            ) as ServiceReply.Game
            val initial = lookup(client, first)
            awaitTotals(initial.seat, you = "0", opponent = "0")
            assertStrips(initial.seat, "Grace", you = "0 points", opponentTotal = "0 points")
            rule.onNodeWithTag("title").assertTextEquals("Match to 15")
            rule.onNodeWithTag("cube").assertContentDescriptionEquals("Doubling cube at 1, free.")
            if (initial.seat == Side.Black) {
                client.move(peer.playerToken, action(paired, "move").copy(from = "e2", to = "e4"))
                    as ServiceReply.Game
                awaitStatus("Your move. Clocks start after your first move.")
            } else {
                awaitStatus("Your move.")
            }
            tapAction("Resign")
            await("Resign as ${initial.seat}?")
            await("${initial.seat.opponent} wins 1 point and the game.")
            rule.onNodeWithTag("keep-playing").performClick()
            assertEquals(Snapshot.State.Playing, lookup(client, first).game.state)

            transport.arm("resign")
            tapAction("Resign")
            rule.onNodeWithTag("confirm-action").performClick()
            awaitStatus("Last confirmed position. Couldn’t confirm the latest game state.")
            answer("Retry").assertIsEnabled()
            awaitTotals(initial.seat, you = "0", opponent = "0")
            assertLeaveMatchPaused()
            val scored = lookup(client, first)
            assertEquals(Snapshot.State.BetweenGames, scored.game.state)
            rule.runOnIdle { repository = phone(first) }
            openEntry()
            tap("Resume online match")
            awaitStatus(
                "Game over. ${initial.seat.opponent} wins 1 point. You resigned. " +
                    "Grace not ready, Ada not ready."
            )
            awaitTotals(initial.seat, you = "0", opponent = "1")
            transport.assertRetriedExactly()
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()
            rule.onAllNodes(hasText("Play again")).assertCountEquals(0)

            transport.arm("nextGame")
            tapAnswer("Next game")
            await("Retry")
            val firstReady = lookup(client, first)
            assertEquals(true, firstReady.game.match.ready?.of(initial.seat))
            // Offline, the band above says only the last confirmed position (C38).
            awaitStatus("Last confirmed position. Couldn’t confirm the latest game state.")
            rule.onAllNodes(hasText("Next game")).assertCountEquals(0)
            tapAnswer("Retry")
            awaitStatus(
                "Game over. Waiting for your opponent. You resigned. Grace not ready, Ada ready."
            )
            transport.assertRetriedExactly()
            rule.onAllNodes(hasText("Next game")).assertCountEquals(0)

            rule.runOnIdle { repository = phone(peer) }
            openEntry()
            tap("Resume online match")
            awaitStatus(
                "Game over. You win 1 point. ${initial.seat} resigned. Ada ready, Grace not ready."
            )
            answer("Next game").assertIsEnabled()
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()

            rule.runOnIdle { repository = phone(first) }
            openEntry()
            tap("Resume online match")
            awaitStatus(
                "Game over. Waiting for your opponent. You resigned. Grace not ready, Ada ready."
            )
            rule.onAllNodes(hasText("Next game")).assertCountEquals(0)
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()

            val advanced = client.move(
                peer.playerToken,
                action(scored, "nextGame")
            ) as ServiceReply.Game
            assertNotEquals(scored.game.id, advanced.game.id)
            assertEquals(scored.game.match.id, advanced.game.match.id)
            val swapped = initial.seat.opponent
            awaitStatus(if (swapped == Side.White) "Your move." else "White to move.")
            awaitTotals(swapped, you = "0", opponent = "1")
            assertStrips(swapped, "Grace", you = "0 points", opponentTotal = "1 point")
            rule.onNodeWithTag("cube").assertContentDescriptionEquals("Doubling cube at 1, free.")
            rule.onNodeWithTag("square-e2").assertContentDescriptionEquals("e2, White pawn")
            assertEquals(
                ServiceReply.Error(409, "staleRevision"),
                client.move(peer.playerToken, action(scored, "leaveMatch"))
            )

            leaveMatchFromMore()
            await("Leave this match?")
            rule.onNodeWithTag("keep-playing").performClick()
            assertEquals(Snapshot.State.Playing, lookup(client, first).game.state)
            if (initial.seat == Side.White) {
                client.move(peer.playerToken, action(advanced, "offerDouble")) as ServiceReply.Game
                awaitStatus("White doubles to 2.", substring = true)
            } else {
                rule.onNodeWithTag("cube").performScrollTo().performTouchInput { doubleClick() }
                awaitStatus("Waiting for Black. You doubled to 2.")
            }
            action("Resign").assertIsNotEnabled()
            transport.arm("leaveMatch")
            leaveMatchFromMore()
            rule.onNodeWithTag("confirm-action").performClick()
            await("Retry")
            val over = lookup(client, first)
            assertEquals(Snapshot.State.MatchOver, over.game.state)
            assertEquals(null, over.game.result)
            assertEquals(advanced.game.match.score, over.game.match.score)
            assertEquals(advanced.game.position, over.game.position)
            tapAnswer("Retry")
            awaitStatus("You conceded the match", substring = true)
            transport.assertRetriedExactly()
            rule.onAllNodes(hasText("Next game")).assertCountEquals(0)
            tapAnswer("Play again")
            await("Play")
            rule.onAllNodes(hasText("Waiting for an opponent")).assertCountEquals(0)
            assertEquals(over.game.match.id, lookup(client, first).game.match.id)
            tap("Play")
            await("Waiting for an opponent")
            assertNotEquals(over.game.match.id, lookup(client, first).game.match.id)

            rule.runOnIdle { repository = phone(peer) }
            openEntry()
            tap("Resume online match")
            awaitStatus("You won by concession", substring = true)
            awaitTotals(initial.seat, you = "1", opponent = "0")
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()
            answer("Play again").assertIsEnabled()
        } finally {
            // Leave no waiting match behind for a later check to be matched into.
            runCatching { client.cancelWaiting(first.playerToken, UUID.randomUUID().toString()) }
            file.delete()
            KeyStore.getInstance("AndroidKeyStore").apply {
                load(null)
                deleteEntry(alias)
            }
        }
    }

    /** Accepted with the offerer's move on the board, half a point each, once (C52, C54). */
    @Test
    fun anOfferStaysOpenThroughTheOfferersMoveAndIsAcceptedOnThatBoard() = drawMatch(2) {
        on(white)
        awaitStatus("Your move.")
        tapAction("Offer draw")
        awaitStatus(YOU_OFFERED)
        assertEquals(Snapshot.State.Playing, lookup(client, black).game.state)

        on(black)
        awaitStatus(WHITE_OFFERS)
        play(client, white, "e2", "e4")
        awaitStatus("Your move.")
        assertReadApart("White offered a draw. Or play on: a move or a double declines it.")
        answer("Decline draw").assertIsEnabled()

        on(white)
        awaitStatus(YOU_OFFERED_AND_MOVED)
        on(black)
        awaitStatus(WHITE_OFFERED_AND_MOVED)
        tapAnswer("Accept draw")
        awaitStatus("Game over. Draw: half a point each. Draw agreed.", substring = true)
        awaitTotals(Side.Black, you = "½", opponent = "½")
        for (view in listOf(lookup(client, black), lookup(client, white))) {
            assertEquals(Snapshot.State.BetweenGames, view.game.state)
            assertEquals(GameResult(null, EndReason.AgreedDraw), view.game.result)
            assertEquals(MatchScore(1, 1), view.game.match.score)
            assertEquals(AFTER_E4, view.game.position?.toFen())
            assertEquals(null, view.game.pendingDraw)
        }

        on(white)
        awaitStatus("Game over. Draw: half a point each. Draw agreed.", substring = true)
        awaitTotals(Side.White, you = "½", opponent = "½")
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
    }

    /** Declined before they move, with a piece selected; they can offer on a later turn (C55). */
    @Test
    fun aDeclineKeepsTheOfferersPieceAndTheyOfferAgainOnlyNextTurn() = drawMatch(4) {
        on(white)
        awaitStatus("Your move.")
        tapAction("Offer draw")
        awaitStatus(YOU_OFFERED)
        tapSquare("e2")
        act(client, black, "declineDraw")
        awaitStatus("Your move. Draw declined. You can offer again on your next turn.")
        assertSelected("e2")
        action("Offer draw").assertIsNotEnabled()

        tapSquare("e4")
        awaitStatus("Black to move.")
        assertEquals(AFTER_E4, lookup(client, black).game.position?.toFen())
        play(client, black, "e7", "e5")
        awaitStatus("Your move.")
        tapAction("Offer draw")
        awaitStatus(YOU_OFFERED)
    }

    /** A move, then a double and its take, each decline, and the double says its own (C55). */
    @Test
    fun aMoveAndADoubleEachDeclineTheOffer() = drawMatch(6) {
        act(client, white, "offerDraw")
        play(client, white, "e2", "e4")
        on(black)
        awaitStatus(WHITE_OFFERED_AND_MOVED)
        tapSquare("e7")
        tapSquare("e5")
        awaitStatus("White to move.")

        on(white)
        awaitStatus("Your move. Draw declined.")
        tapAction("Offer draw")
        awaitStatus(YOU_OFFERED)
        rule.onNodeWithTag("cube").performScrollTo().performTouchInput { doubleClick() }
        rule.waitForIdle()
        assertEquals(Snapshot.State.Playing, lookup(client, black).game.state)
        tapSquare("g1")
        tapSquare("f3")
        awaitStatus("Black to move.")
        assertReadApart("You offered a draw. If Black moves instead, that declines it.")

        act(client, black, "offerDouble")
        awaitStatus("Black doubles to 2.", substring = true)
        assertNoDrawSaid()
        tapAnswer("Take")
        awaitStatus("Black to move. You took 2.")
        play(client, black, "b8", "c6")
        awaitStatus("Your move. Draw declined.")
        tapSquare("b1")
        tapSquare("c3")
        awaitStatus("Black to move.")
    }

    /** The take gives way to the offer, and doesn't come back after a decline (C10, C55). */
    @Test
    fun anOfferStraightAfterATakeEndsTheTakesMessage() = drawMatch(38) {
        on(white)
        awaitStatus("Your move.")
        act(client, white, "offerDouble")
        awaitStatus("Waiting for Black. You doubled to 2.")
        act(client, black, "take")
        awaitStatus("Your move. Black took 2.")
        tapAction("Offer draw")
        awaitStatus(YOU_OFFERED)
        act(client, black, "declineDraw")
        awaitStatus("Your move. Draw declined. You can offer again on your next turn.")
    }

    /** "Both continued" gives way to an offer and a decline on both phones, then returns (C24). */
    @Test
    fun anOfferAfterBothContinueReplacesThatWhileADrawMessageShows() = drawMatch(40) {
        playMoves("$BEFORE_AUTOMATIC c1g5")
        for (player in listOf(white, black)) {
            on(player)
            tapAnswer("Continue")
        }
        awaitStatus("Your move. Both continued.")
        tapAction("Offer draw")
        awaitStatus(YOU_OFFERED.replace("Black", "White"))

        on(white)
        awaitStatus(
            WHITE_OFFERS.replace("White", "Black").replace("half a point", "1 point")
        )
        tapAnswer("Decline draw")
        awaitStatus("Black to move. Both continued.")

        on(black)
        awaitStatus("Your move. Draw declined. You can offer again on your next turn.")
        tapSquare("a7")
        tapSquare("a6")
        awaitStatus("White to move. Both continued.")
    }

    @Test
    fun aDeclineKeepsThePromotionTheOffererIsChoosing() = drawMatch(8) {
        playMoves("e2e4 d7d5 e4d5 c7c6 d5c6 g8f6 c6b7 c8g4")
        on(white)
        awaitStatus("Your move.")
        tapAction("Offer draw")
        awaitStatus(YOU_OFFERED)
        tapSquare("b7")
        tapSquare("a8")
        awaitStatus("Promote pawn.")

        val declined = act(client, black, "declineDraw").game.revision
        rule.waitUntil(15_000) { repository.shownRevision() == declined }
        rule.onNodeWithTag("promotion").assertExists()
        rule.onNodeWithContentDescription("Knight").performClick()
        awaitStatus("Black to move.")
        rule.onNodeWithTag("square-a8").assertContentDescriptionEquals("a8, White knight")
    }

    /** The offer closes with the move, and only the automatic decision shows (C73). */
    @Test
    fun theOfferersMoveThatTriggersAnAutomaticDoubleClosesTheOffer() = drawMatch(10) {
        playMoves(BEFORE_AUTOMATIC)
        on(white)
        awaitStatus("Your move.")
        tapAction("Offer draw")
        awaitStatus(YOU_OFFERED)
        tapSquare("c1")
        tapSquare("g5")

        for (player in listOf(white, black)) {
            if (player == black) on(black)
            awaitStatus("Your choice is private. Automatic double.", substring = true)
            await("Both continue: play for 2 points")
            answer("Continue").assertIsEnabled()
            answer("Stop").assertIsEnabled()
            assertNoDrawSaid()
        }
        assertEquals(null, lookup(client, white).game.pendingDraw)
    }

    /** Checkmate stands, with no draw left to answer (C73). */
    @Test
    fun aCheckmateWhileAnOfferIsOpenStands() = drawMatch(12) {
        playMoves("f2f3 e7e5 g2g4")
        on(black)
        awaitStatus("Your move.")
        tapAction("Offer draw")
        awaitStatus(YOU_OFFERED.replace("Black", "White"))
        tapSquare("d8")
        tapSquare("h4")
        awaitStatus("Game over. You win 1 point. Checkmate.", substring = true)
        assertNoDrawSaid()
        on(white)
        awaitStatus("Game over. Black wins 1 point. Checkmate.", substring = true)
        assertNoDrawSaid()
        rule.onAllNodes(hasText("Accept draw", substring = true)).assertCountEquals(0)
    }

    @Test
    fun anOfferIsAcceptedBeforeTheOffererMoves() = drawMatch(22) {
        act(client, white, "offerDraw")
        on(black)
        awaitStatus(WHITE_OFFERS)
        tapAnswer("Accept draw")
        awaitStatus("Game over. Draw: half a point each. Draw agreed.", substring = true)
        assertEquals(MatchScore(1, 1), lookup(client, white).game.match.score)
        assertEquals(Position.Opening, lookup(client, white).game.position)
    }

    /** Check is said with the recipient's turn and with the offerer's decline (C39, C55). */
    @Test
    fun checkIsSaidWithAnOfferAndWithADecline() = drawMatch(24) {
        playMoves("e2e4 d7d5")
        act(client, white, "offerDraw")
        play(client, white, "f1", "b5")
        on(black)
        awaitStatus(WHITE_OFFERED_AND_MOVED.replace("Your move.", "Your move. Check."))
        tapSquare("c7")
        tapSquare("c6")
        awaitStatus("White to move.")

        act(client, white, "offerDraw")
        play(client, white, "d2", "d4")
        on(white)
        awaitStatus(YOU_OFFERED_AND_MOVED)
        play(client, black, "d8", "a5")
        awaitStatus("Your move. Check. Draw declined.")
    }

    /** Cancel brings the offer back, and choosing a piece declines it (C36, C55). */
    @Test
    fun theRecipientCancelsAPromotionThenPromotesWhichDeclines() = drawMatch(26) {
        playMoves("a2a3 e7e5 d2d4 e5d4 c2c3 d4c3 g1f3 c3b2")
        act(client, white, "offerDraw")
        play(client, white, "h2", "h3")
        on(black)
        awaitStatus(WHITE_OFFERED_AND_MOVED)
        tapSquare("b2")
        tapSquare("a1")
        awaitStatus("Promote pawn. Choosing a piece declines the draw.")
        rule.onAllNodes(hasText("Accept draw", substring = true)).assertCountEquals(0)
        tapAnswer("Cancel: keep the pawn on b2")
        awaitStatus("Your move.")
        assertReadApart("White offered a draw. Or play on: a move or a double declines it.")
        answer("Accept draw").assertIsEnabled()

        tapSquare("b2")
        tapSquare("a1")
        rule.onNodeWithContentDescription("Queen").performClick()
        awaitStatus("White to move.")
        rule.onNodeWithTag("square-a1").assertContentDescriptionEquals("a1, Black queen")
        on(white)
        awaitStatus("Your move. Draw declined.")
    }

    /** Asked on White's turn, White then moves, and the resignation still counts (C46). */
    @Test
    fun aResignationConfirmedAfterTheOpponentMovesCounts() = drawMatch(28) {
        on(black)
        awaitStatus("White to move.")
        tapAction("Resign")
        await("Resign as Black?")
        rule.onNodeWithTag("keep-playing").performClick()
        assertEquals(Snapshot.State.Playing, lookup(client, black).game.state)

        tapAction("Resign")
        await("Resign as Black?")
        val moved = play(client, white, "e2", "e4").game.revision
        rule.waitUntil(15_000) { repository.shownRevision() == moved }
        assertResigns(black)
        assertEquals(AFTER_E4, lookup(client, white).game.position?.toFen())
    }

    @Test
    fun theOffererResignsOnTheOpponentsTurnWithTheOfferOpen() = drawMatch(30) {
        act(client, white, "offerDraw")
        play(client, white, "e2", "e4")
        on(white)
        awaitStatus(YOU_OFFERED_AND_MOVED)
        tapAction("Resign")
        await("Resign as White?")
        assertResigns(white)
    }

    @Test
    fun theRecipientResignsOnTheOpponentsTurnWithTheOfferOpen() = drawMatch(32) {
        on(black)
        awaitStatus("White to move.")
        tapAction("Resign")
        await("Resign as Black?")
        val offered = act(client, white, "offerDraw").game.revision
        rule.waitUntil(15_000) { repository.shownRevision() == offered }
        assertResigns(black)
    }

    /** Confirms the open question on [loser]'s phone: the opponent wins the stake, once. */
    private fun DrawMatch.assertResigns(loser: PlayerSignIn) {
        val winner = if (loser == white) Side.Black else Side.White
        rule.onNodeWithTag("confirm-action").performClick()
        awaitStatus("Game over. $winner wins 1 point. You resigned.", substring = true)
        assertNoDrawSaid()
        for (view in listOf(lookup(client, white), lookup(client, black))) {
            assertEquals(GameResult(winner, EndReason.Resignation), view.game.result)
            assertEquals(
                if (winner == Side.White) MatchScore(2, 0) else MatchScore(0, 2),
                view.game.match.score
            )
        }
    }

    @Test
    fun aDoubleClosesTheResignQuestionWithoutResigning() = drawMatch(34) {
        on(black)
        awaitStatus("White to move.")
        tapAction("Resign")
        await("Resign as Black?")
        act(client, white, "offerDouble")
        awaitStatus("White doubles to 2.", substring = true)
        assertNotResigned("Take")
    }

    @Test
    fun anAutomaticDoubleClosesTheResignQuestionWithoutResigning() = drawMatch(36) {
        playMoves(BEFORE_AUTOMATIC)
        on(black)
        awaitStatus("White to move.")
        tapAction("Resign")
        await("Resign as Black?")
        play(client, white, "c1", "g5")
        awaitStatus("Your choice is private. Automatic double.", substring = true)
        assertNotResigned("Continue")
    }

    /** The question has gone, Resign waits, and the decision is there to answer with [label]. */
    private fun DrawMatch.assertNotResigned(label: String) {
        rule.onNodeWithTag("confirmation").assertDoesNotExist()
        action("Resign").assertIsNotEnabled()
        answer(label).assertIsEnabled()
        assertEquals(null, lookup(client, black).game.result)
    }

    @Test
    fun theRecipientLeavingTheMatchConcedesIt() = leavingConcedes(14) { black }

    @Test
    fun theOffererLeavingTheMatchConcedesIt() = leavingConcedes(16) { white }

    /** Leave match concedes without awarding the unfinished game, from either role (C56). */
    private fun leavingConcedes(pairAt: Int, leaver: DrawMatch.() -> PlayerSignIn) =
        drawMatch(pairAt) {
            act(client, white, "offerDraw")
            play(client, white, "e2", "e4")
            on(leaver())
            awaitStatus(
                if (leaver() == white) YOU_OFFERED_AND_MOVED else WHITE_OFFERED_AND_MOVED
            )
            leaveMatchFromMore()
            await("Leave this match?")
            rule.onNodeWithTag("confirm-action").performClick()
            awaitStatus("You conceded the match", substring = true)
            assertNoDrawSaid()
            for (view in listOf(lookup(client, white), lookup(client, black))) {
                assertEquals(Snapshot.State.MatchOver, view.game.state)
                assertEquals(null, view.game.result)
                assertEquals(MatchScore.Zero, view.game.match.score)
                assertEquals(null, view.game.pendingDraw)
            }

            on(if (leaver() == white) black else white)
            awaitStatus("You won by concession", substring = true)
            assertNoDrawSaid()
        }

    /** Each lost reply is retried exactly, and counts once (C57). */
    @Test
    fun lostOfferMoveAndAnswerRepliesRetryTheSameRequestOnce() {
        val transport = DropAcceptedActionReply(HttpsServiceTransport())
        drawMatch(18, transport) {
            on(white)
            awaitStatus("Your move.")
            transport.arm("offerDraw")
            tapAction("Offer draw")
            await("Retry")
            tapAnswer("Retry")
            awaitStatus(YOU_OFFERED)
            transport.assertRetriedExactly()
            val offered = lookup(client, white).game

            transport.arm("move")
            tapSquare("e2")
            tapSquare("e4")
            await("Retry")
            tapAnswer("Retry")
            awaitStatus("Black to move.")
            transport.assertRetriedExactly()
            val moved = lookup(client, white).game
            assertEquals(offered.revision + 1, moved.revision)
            assertEquals(offered.pendingDraw, moved.pendingDraw)

            on(black)
            awaitStatus(WHITE_OFFERED_AND_MOVED)
            transport.arm("acceptDraw")
            tapAnswer("Accept draw")
            await("Retry")
            tapAnswer("Retry")
            awaitStatus("Game over. Draw: half a point each. Draw agreed.", substring = true)
            transport.assertRetriedExactly()
            val over = lookup(client, white).game
            assertEquals(MatchScore(1, 1), over.match.score)
            assertEquals(moved.revision + 1, over.revision)
            assertEquals(AFTER_E4, over.position?.toFen())
        }
    }

    /**
     * A dragged move whose reply is lost counts once. Until Retry, the board shows the last
     * confirmed position with the move's new square marked as not confirmed (C38, C74).
     */
    @Test
    fun aLostReplyToADraggedMoveIsRetriedOnce_andTheBoardIsRightBeforeAndAfter() {
        val transport = DropAcceptedActionReply(HttpsServiceTransport())
        drawMatch(46, transport) {
            val board = BoardHarness(rule)
            on(white)
            awaitStatus("Your move.")
            val before = lookup(client, white).game

            transport.arm("move")
            board.dragPiece("e2", "e4")
            awaitStatus(OFFLINE, substring = true)
            board.assertSquare("e2", "e2, White pawn")
            board.assertSquare("e4", "e4, Empty", "Not confirmed")

            tapAnswer("Retry")
            awaitStatus("Black to move.")
            transport.assertRetriedExactly()
            board.assertSquare("e2", "e2, Empty")
            board.assertSquare("e4", "e4, White pawn")
            val moved = lookup(client, white).game
            assertEquals(before.revision + 1, moved.revision)
            assertEquals(AFTER_E4, moved.position?.toFen())

            play(client, black, "e7", "e5")
            awaitStatus("Your move.")
            board.dragPiece("g1", "f3")
            awaitStatus("Black to move.")
            assertEquals(moved.revision + 2, lookup(client, white).game.revision)
        }
    }

    /**
     * Neither phone needs the other's latest: a move sent before a decline is played once, and
     * an answer sent before the offerer's move still counts (C52, C55, C57).
     */
    @Test
    fun aMoveAndAnAnswerSentFromTheViewBeforeStillCountOnce() = drawMatch(20) {
        act(client, white, "offerDraw")
        val beforeDecline = lookup(client, white)
        act(client, black, "declineDraw")
        val played = client.move(
            white.playerToken,
            action(beforeDecline, "move").copy(from = "e2", to = "e4")
        ) as ServiceReply.Game
        assertEquals(AFTER_E4, played.game.position?.toFen())

        act(client, black, "offerDraw")
        val beforeMove = lookup(client, white)
        play(client, black, "e7", "e5")
        val accepted = client.move(
            white.playerToken,
            action(beforeMove, "acceptDraw")
                .copy(offerId = checkNotNull(beforeMove.game.pendingDraw).offerId)
        ) as ServiceReply.Game
        assertEquals(GameResult(null, EndReason.AgreedDraw), accepted.game.result)
        assertEquals(MatchScore(1, 1), accepted.game.match.score)
        assertEquals(accepted.game.position, lookup(client, black).game.position)
        on(black)
        awaitStatus("Game over. Draw: half a point each. Draw agreed.", substring = true)
        awaitTotals(Side.Black, you = "½", opponent = "½")
    }

    /**
     * No Clock runs until both have moved; then only that of the Player to move, switching on
     * each move. A double stops both, and a draw offer stops neither (C64 to C66).
     */
    @Test
    fun clocksStartAfterBothFirstMovesAndStopOnlyForDoubles() = drawMatch(42) {
        on(white)
        awaitStatus("Your move.")
        assertClocksStopped("10:00", "10:00")
        tapSquare("e2")
        tapSquare("e4")
        awaitStatus("Black to move.")
        assertClocksStopped("10:00", "10:00")

        on(black)
        awaitStatus("Your move. Clocks start after your first move.")
        tapSquare("e7")
        tapSquare("e5")
        awaitStatus("White to move.")
        awaitRunning(Side.White)
        clock(Side.Black).assertTextEquals("10:00")

        play(client, white, "g1", "f3")
        awaitStatus("Your move.")
        awaitRunning(Side.Black)

        act(client, black, "offerDraw")
        awaitStatus("Your move. You offered a draw.", substring = true)
        awaitRunning(Side.Black)
        act(client, white, "declineDraw")
        awaitStatus("Your move. Draw declined.", substring = true)
        awaitRunning(Side.Black)

        act(client, black, "offerDouble")
        awaitStatus("Waiting for White. You doubled to 2.")
        assertClocksStopped()
        act(client, white, "take")
        awaitStatus("Your move. White took 2.")
        awaitRunning(Side.Black)

        onEntry(black)
        await("Your move, and your clock is running.")
    }

    /** The Clock runs on from the time it had once the automatic double is settled (C66). */
    @Test
    fun anAutomaticDoubleStopsBothClocksUntilBothHaveChosen() = drawMatch(44) {
        playMoves("$BEFORE_AUTOMATIC c1g5")
        on(white)
        awaitStatus("Your choice is private. Automatic double.", substring = true)
        assertClocksStopped()
        tapAnswer("Continue")
        awaitStatus("Your choice is private. Waiting for Black.", substring = true)
        assertClocksStopped()
        act(client, black, "answerAutomatic")
        awaitStatus("Black to move. Both continued.")
        awaitRunning(Side.Black)
    }

    @Test
    fun whiteRunsOutOnTheOpenBoardAndTheNextGameStartsBothClocksAgain() = shortClockMatch(0) {
        playMoves("e2e4 e7e5")
        on(white)
        awaitStatus("Your move.")
        assertLossOnTime(loser = white)
        assertEquals(MatchScore(0, 2), lookup(client, white).game.match.score)
        awaitTotals(Side.White, you = "0", opponent = "1")

        on(black)
        awaitStatus("Game over. You win 1 point. White ran out of time.", substring = true)
        clock(Side.White).assertTextEquals("0:00")
        tapAnswer("Next game")
        awaitStatus("Game over. Waiting for your opponent.", substring = true)
        act(client, white, "nextGame")
        // The colours swap, and Black was at the bottom.
        awaitStatus("Your move.")
        assertClocksStopped(FULL_SHORT_CLOCK, FULL_SHORT_CLOCK)
    }

    /** With White's draw offer open, which closes without "Draw declined." (C68). */
    @Test
    fun blackRunsOutOnTheOpenBoardWithADrawOfferOpen() = shortClockMatch(2) {
        playMoves("e2e4 e7e5")
        act(client, white, "offerDraw")
        play(client, white, "g1", "f3")
        on(black)
        awaitStatus(WHITE_OFFERED_AND_MOVED)
        assertLossOnTime(loser = black)
        on(white)
        awaitStatus("Game over. You win 1 point. Black ran out of time.", substring = true)
        clock(Side.Black).assertTextEquals("0:00")
        assertNoDrawSaid()
    }

    /** The offerer runs out before they move, with their own offer open (C68). */
    @Test
    fun theOffererRunsOutWithTheirOwnDrawOfferOpen() = shortClockMatch(4) {
        playMoves("e2e4 e7e5")
        on(white)
        awaitStatus("Your move.")
        tapAction("Offer draw")
        awaitStatus(YOU_OFFERED)
        assertLossOnTime(loser = white)
    }

    @Test
    fun runningOutInTheBackgroundShowsTheLossOnComingBack() = shortClockMatch(6) {
        playMoves("e2e4 e7e5 g1f3")
        on(black)
        awaitStatus("Your move.")
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        awaitDecision(white)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        assertLossOnTime(loser = black)
    }

    /** Offline the Clock counts on, and at zero the phone shows no result of its own (C67). */
    @Test
    fun offlineTheClockCountsToZeroAndTheResultComesOnRetry() {
        val transport = LateTransport(HttpsServiceTransport())
        shortClockMatch(8, transport) {
            playMoves("e2e4 e7e5")
            for ((player, line) in listOf(black to "", white to " Your clock is still running.")) {
                transport.offline = false
                on(player)
                awaitRunning(Side.White)
                transport.offline = true
                awaitStatus(OFFLINE + line)
            }
            awaitStatus("$OFFLINE The result comes when you reconnect.", timeout = CLOCK_OUT)
            clock(Side.White).assertTextEquals("0:00")
            awaitDecision(black)
            awaitStatus("$OFFLINE The result comes when you reconnect.")
            transport.offline = false
            tapAnswer("Retry")
            assertLossOnTime(loser = white)
        }
    }

    @Test
    fun aMoveThatComesTooLateIsNotPlayed() = tooLate(10, sender = { white }) {
        tapSquare("g1")
        tapSquare("f3")
    }

    @Test
    fun aDoubleThatComesTooLateIsNotOffered() = tooLate(12, sender = { white }) {
        rule.onNodeWithTag("cube").performScrollTo().performTouchInput { doubleClick() }
    }

    @Test
    fun aResignationThatComesTooLateDoesNotCount() = tooLate(14, sender = { black }) {
        tapAction("Resign")
        rule.onNodeWithTag("confirm-action").performClick()
    }

    @Test
    fun acceptingADrawTooLateLeavesTheLossOnTime() =
        tooLate(16, sender = { black }, before = { act(client, white, "offerDraw") }) {
            tapAnswer("Accept draw")
        }

    /**
     * [send]s an action from [sender]'s phone while White's Clock runs, and lets it reach the
     * service only once White has run out: Black wins, once, and nothing says that the action
     * wasn't applied (C69, C70).
     */
    private fun tooLate(
        pairAt: Int,
        sender: DrawMatch.() -> PlayerSignIn,
        before: DrawMatch.() -> Unit = {},
        send: DrawMatch.() -> Unit
    ) {
        val transport = LateTransport(HttpsServiceTransport(), holdsActions = true)
        shortClockMatch(pairAt, transport) {
            playMoves("e2e4 e7e5")
            before()
            on(sender())
            awaitRunning(Side.White)
            send()
            awaitStatus("Checking your action…")
            val board = lookup(client, white).game.position
            awaitDecision(white)
            transport.release()
            if (sender() == white) {
                assertLossOnTime(loser = white)
            } else {
                awaitStatus("Game over. You win 1 point. White ran out of time.", substring = true)
            }
            rule.onAllNodes(hasContentDescription("Action not applied.", substring = true))
                .assertCountEquals(0)
            val over = lookup(client, white).game
            assertEquals(GameResult(Side.Black, EndReason.OutOfTime), over.result)
            assertEquals(MatchScore(0, 2), over.match.score)
            assertEquals(board, over.position)
        }
    }

    /** A move that counted, its reply lost until Black ran out, is played and won once (C70). */
    @Test
    fun aLostMoveReplyRetriedAfterTheLossOnTimeAwardsItOnce() {
        val transport = DropAcceptedActionReply(HttpsServiceTransport())
        shortClockMatch(18, transport) {
            playMoves("e2e4 e7e5")
            on(white)
            awaitRunning(Side.White)
            transport.arm("move")
            tapSquare("g1")
            tapSquare("f3")
            await("Retry")
            awaitDecision(black)
            tapAnswer("Retry")
            awaitStatus("Game over. You win 1 point. Black ran out of time.", substring = true)
            transport.assertRetriedExactly()
            assertEquals(MatchScore(2, 0), lookup(client, black).game.match.score)
        }
    }

    /** Waits, without a reading of its own, until the service has decided, as [player] sees it. */
    @Test
    fun whitesPhoneStepsThroughEveryMove() = stepsThroughEveryMove(48, Side.White, "e1g1")

    @Test
    fun blacksPhoneStepsThroughEveryMove() = stepsThroughEveryMove(50, Side.Black, "e8g8")

    /**
     * [side]'s phone plays its side of the contract's game, where the reply to the [lost] move
     * is lost and retried. It names each move as the last one, then steps back through them all
     * and forward again, and the other phone the same, opened later. After the game the moves
     * stay until the next one starts with none (online-game#C77, C78, C83, C84).
     */
    private fun stepsThroughEveryMove(pairAt: Int, side: Side, lost: String) {
        val transport = DropAcceptedActionReply(HttpsServiceTransport())
        drawMatch(pairAt, transport) {
            val board = BoardHarness(rule)
            val (you, opponent) = if (side == Side.White) white to black else black to white
            on(you)
            awaitStatus(if (side == Side.White) "Your move." else "White to move.")
            assertFalse("Last move" in boardSummary())
            assertArrows(previous = false, next = false)

            for ((ply, played) in PLIES.withIndex().drop(1)) {
                val (from, to) = played.move.chunked(2)
                if ((ply % 2 == 1) == (side == Side.White)) {
                    if (played.move == lost) transport.arm("move")
                    tapSquare(from)
                    tapSquare(to)
                    if (played.move.length > 4) {
                        rule.onNodeWithContentDescription("Knight").performClick()
                    }
                    if (played.move == lost) tapAnswer("Retry")
                } else {
                    val promotion = played.move.drop(4).ifEmpty { null }
                    act(client, opponent, "move", from, to, promotion)
                }
                awaitLastMove(played.spoken)
                assertEquals(played.placement, board.placement())
                if (played.move == lost) transport.assertRetriedExactly()
            }

            board.assertStepsThroughEveryMove()
            on(opponent)
            awaitLastMove(PLIES.last().spoken)
            board.assertStepsThroughEveryMove()

            on(you)
            awaitLastMove(PLIES.last().spoken)
            step("Previous move")
            act(client, opponent, "resign")
            awaitStatus("Game over. You win 1 point.", substring = true)
            for (label in listOf("Offer draw", "Resign", "More")) {
                action(label).assertDoesNotExist()
            }
            board.assertStepsThroughEveryMove()

            startNextGame(opponent)
            val yours = lookup(client, you).seat == Side.White
            awaitStatus(if (yours) "Your move." else "White to move.")
            assertFalse("Last move" in boardSummary())
            assertArrows(previous = false, next = false)
        }
    }

    /** From the latest position back to the opening one, and forward again. */
    private fun BoardHarness.assertStepsThroughEveryMove() {
        assertArrows(previous = true, next = false)
        for (ply in PLIES.indices.reversed().drop(1)) {
            step("Previous move")
            assertEquals(PLIES[ply].placement, placement())
        }
        assertArrows(previous = false, next = true)
        for (ply in PLIES.indices.drop(1)) {
            step("Next move")
            assertEquals(PLIES[ply].placement, placement())
        }
        assertArrows(previous = true, next = false)
    }

    /**
     * What the opponent does leaves the board where this phone's Player looks (C79), until a
     * draw, a double, a resignation or the end of the match brings it back (C81).
     */
    @Test
    fun theBoardStaysWhereThePlayerLooksUntilADoubleOrAnEnd() = drawMatch(52) {
        playMoves("e2e4 e7e5 g1f3")
        on(white)
        awaitStatus("Black to move.")
        lookBackTo("White pawn, e2 to e4.", steps = 2)
        act(client, black, "offerDraw")
        awaitStatus("Black offered a draw. Black to move.", substring = true)
        assertLookingBackAt("White pawn, e2 to e4.")
        play(client, black, "b8", "c6")
        awaitStatus("Your move.")
        assertReadApart("Black offered a draw. Or play on: a move or a double declines it.")
        assertLookingBackAt("White pawn, e2 to e4.")
        tapAnswer("Accept draw")
        awaitStatus("Game over. Draw: half a point each.", substring = true)
        assertAtTheLatest("Black knight, b8 to c6.")

        // The colours swap: this phone now plays Black.
        startNextGame(opponent = black)
        awaitStatus("White to move.")
        play(client, black, "e2", "e4")
        awaitStatus("Your move.", substring = true)
        tapSquare("e7")
        tapSquare("e5")
        awaitStatus("White to move.")
        lookBackTo("White pawn, e2 to e4.", steps = 1)
        act(client, black, "offerDouble")
        awaitStatus("White doubles to 2.", substring = true)
        assertAtTheLatest("Black pawn, e7 to e5.")
        assertArrows(previous = false, next = false)
        tapAnswer("Take")
        awaitStatus("White to move. You took 2.")
        lookBackTo("White pawn, e2 to e4.", steps = 1)
        act(client, black, "resign")
        awaitStatus("Game over. You win 2 points.", substring = true)
        assertAtTheLatest("Black pawn, e7 to e5.")

        startNextGame(opponent = black)
        awaitStatus("Your move.")
        tapSquare("d2")
        tapSquare("d4")
        awaitStatus("Black to move.")
        step("Previous move")
        act(client, black, "leaveMatch")
        awaitStatus("You won by concession", substring = true)
        assertAtTheLatest("White pawn, d2 to d4.")
    }

    @Test
    fun anAutomaticDoubleBringsTheBoardBack() = drawMatch(54) {
        playMoves(BEFORE_AUTOMATIC)
        on(black)
        awaitStatus("White to move.")
        lookBackTo("White pawn, d2 to d3.", steps = 1)
        play(client, white, "c1", "g5")
        awaitStatus("Your choice is private. Automatic double.", substring = true)
        assertAtTheLatest("White bishop, c1 to g5.")
        assertArrows(previous = false, next = false)
    }

    @Test
    fun aLossOnTimeBringsTheBoardBack() = shortClockMatch(20) {
        playMoves("e2e4 e7e5")
        on(black)
        awaitStatus("White to move.")
        lookBackTo("White pawn, e2 to e4.", steps = 1)
        awaitStatus(
            "Game over. You win 1 point. White ran out of time.",
            substring = true,
            timeout = CLOCK_OUT
        )
        assertAtTheLatest("Black pawn, e7 to e5.")
    }

    /** With no connection the moves on the phone can be stepped through, both ways (C82). */
    @Test
    fun offlineTheBoardStaysAndStepsBothWays() {
        val transport = LateTransport(HttpsServiceTransport())
        drawMatch(56, transport) {
            playMoves("e2e4 e7e5 g1f3")
            on(black)
            awaitStatus("Your move.")
            lookBackTo("Black pawn, e7 to e5.", steps = 1)
            transport.offline = true
            awaitStatus(OFFLINE, substring = true)
            assertLookingBackAt("Black pawn, e7 to e5.")
            step("Previous move")
            assertLookingBackAt("White pawn, e2 to e4.")
            step("Next move")
            step("Next move")
            assertAtTheLatest("White knight, g1 to f3.")
        }
    }

    private fun DrawMatch.startNextGame(opponent: PlayerSignIn) {
        // Next game can be where the last answer was, so a quick second tap isn't for it (C32).
        BoardHarness(rule).read()
        tapAnswer("Next game")
        awaitStatus("Game over. Waiting for your opponent.", substring = true)
        act(client, opponent, "nextGame")
    }

    private fun step(arrow: String) {
        rule.onNodeWithContentDescription(arrow).performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun lookBackTo(lastMove: String, steps: Int) {
        repeat(steps) { step("Previous move") }
        assertLookingBackAt(lastMove)
    }

    private fun assertLookingBackAt(lastMove: String) {
        assertTrue(boardSummary(), boardSummary().endsWith("Last move: $lastMove"))
        rule.onNodeWithContentDescription("Next move").assertIsEnabled()
    }

    private fun assertAtTheLatest(lastMove: String) {
        assertTrue(boardSummary(), boardSummary().endsWith("Last move: $lastMove"))
        rule.onNodeWithContentDescription("Next move").assertIsNotEnabled()
    }

    private fun assertArrows(previous: Boolean, next: Boolean) {
        for ((arrow, live) in listOf("Previous move" to previous, "Next move" to next)) {
            rule.onNodeWithContentDescription(arrow)
                .let { if (live) it.assertIsEnabled() else it.assertIsNotEnabled() }
        }
    }

    /** Waits for [lastMove] to be confirmed and named at the end of the board's summary. */
    private fun awaitLastMove(lastMove: String) = rule.waitUntil(15_000) {
        rule.onAllNodes(hasTestTag("board")).fetchSemanticsNodes().isNotEmpty() &&
            boardSummary().endsWith("Last move: $lastMove")
    }

    private fun boardSummary(): String = rule.onNodeWithTag("board").fetchSemanticsNode()
        .config[SemanticsProperties.ContentDescription].single()

    private fun DrawMatch.awaitDecision(player: PlayerSignIn) =
        rule.waitUntil(CLOCK_OUT) { lookup(client, player).game.result != null }

    /** [loser]'s phone shows their loss on time: Clock at zero, reason, and nothing of a draw. */
    private fun DrawMatch.assertLossOnTime(loser: PlayerSignIn) {
        val side = if (loser == white) Side.White else Side.Black
        awaitStatus(
            "Game over. ${side.opponent} wins 1 point. You ran out of time.",
            substring = true,
            timeout = CLOCK_OUT
        )
        clock(side).assertTextEquals("0:00")
            .assertContentDescriptionEquals("Your clock, 0 seconds left")
        assertNoDrawSaid()
    }

    private fun clock(side: Side) = rule.onNodeWithTag("clock-${side.name}")

    private fun clockText(side: Side): String = clock(side).fetchSemanticsNode()
        .config[SemanticsProperties.Text].joinToString { it.text }

    /** Waits for [side]'s Clock to count down by two seconds while the other keeps its time. */
    private fun awaitRunning(side: Side) {
        rule.waitUntil(15_000) {
            rule.onAllNodes(hasTestTag("clock-${side.name}")).fetchSemanticsNodes().isNotEmpty()
        }
        val seen = mutableSetOf(clockText(side))
        val other = clockText(side.opponent)
        rule.waitUntil(15_000) { seen.add(clockText(side)) && seen.size > 2 }
        assertEquals(other, clockText(side.opponent))
    }

    /** Neither Clock changes for two seconds; [white] and [black] are what they read, if given. */
    private fun assertClocksStopped(white: String? = null, black: String? = null) {
        val before = clockText(Side.White) to clockText(Side.Black)
        if (white != null) assertEquals(white, before.first)
        if (black != null) assertEquals(black, before.second)
        SystemClock.sleep(2_100)
        rule.waitForIdle()
        assertEquals(before, clockText(Side.White) to clockText(Side.Black))
    }

    /** One match on the real service, seen from either Player's phone. */
    private inner class DrawMatch(
        val client: OnlineServiceClient,
        val white: PlayerSignIn,
        val black: PlayerSignIn,
        private val phone: (PlayerSignIn) -> OnlinePlayerRepository
    ) {
        var repository by mutableStateOf(phone(white))
            private set

        /** Opens [player]'s phone and resumes the match on it. */
        fun on(player: PlayerSignIn) {
            onEntry(player)
            tap("Resume online match")
        }

        /** Opens [player]'s phone at Online play. */
        fun onEntry(player: PlayerSignIn) {
            rule.runOnIdle { repository = phone(player) }
            openEntry()
        }

        /** Plays [moves], such as `e2e4 e7e5`, through the service, White first. */
        fun playMoves(moves: String) = moves.split(" ").forEachIndexed { index, move ->
            val player = if (index % 2 == 0) white else black
            play(client, player, move.take(2), move.takeLast(2))
        }
    }

    /** [drawMatch] on the service that gives each Player [FULL_SHORT_CLOCK]. */
    private fun shortClockMatch(
        pairAt: Int,
        transport: ServiceTransport = HttpsServiceTransport(),
        check: DrawMatch.() -> Unit
    ) = drawMatch(pairAt, transport, shortClock = true, check)

    /** Runs [check] in a new match between the Players at [pairAt] and after it. */
    private fun drawMatch(
        pairAt: Int,
        transport: ServiceTransport = HttpsServiceTransport(),
        shortClock: Boolean = false,
        check: DrawMatch.() -> Unit
    ) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = context.filesDir.resolve("online-match-test.json")
        assumeTrue("Run check-online-match for the isolated HTTPS fixture", input.isFile)
        rule.enableAccessibilityChecks(boardAccessibilityValidator())
        val json = JSONObject(input.readText())
            .let { if (shortClock) it.getJSONObject("shortClock") else it }
        val players = testPlayers(json)
        val client = OnlineServiceClient(json.getString("baseUrl"))
        val (white, black) = pair(client, players[pairAt], players[pairAt + 1])
        val (actions, clean) = securePendingActions(context)
        val match = DrawMatch(client, white, black) { player ->
            onlinePlayerRepository(
                signIns = MemorySignInStore(player),
                actions = actions,
                transport = transport
            )
        }
        try {
            rule.setContent {
                CuteTheme { key(match.repository) { MatchTestNavigation(match.repository) } }
            }
            match.check()
        } finally {
            clean()
        }
    }

    private companion object {
        /** Moves after which White's bishop to g5 triggers the Opening milestone. */
        const val BEFORE_AUTOMATIC =
            "g1f3 g8f6 b1c3 b8c6 e2e4 e7e5 f1c4 d7d6 d2d3 h7h6"

        /** Both Players' whole time on the short-Clock service. */
        const val FULL_SHORT_CLOCK = "0:12"

        /** Long enough for a short Clock to run out and the phone to hear of it. */
        const val CLOCK_OUT = 30_000L
        const val OFFLINE =
            "Last confirmed position. Couldn’t confirm the latest game state."

        /** White's king's pawn opening, which the draw checks play. */
        const val AFTER_E4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1"
    }

    private fun pair(
        client: OnlineServiceClient,
        first: PlayerSignIn,
        second: PlayerSignIn
    ): Pair<PlayerSignIn, PlayerSignIn> {
        client.matchmake(first.playerToken, UUID.randomUUID().toString(), OnlineTarget.Fifteen)
        client.matchmake(second.playerToken, UUID.randomUUID().toString(), OnlineTarget.Fifteen)
        val firstSeat = lookup(client, first).seat
        return if (firstSeat == Side.White) first to second else second to first
    }

    private fun play(
        client: OnlineServiceClient,
        player: PlayerSignIn,
        from: String,
        to: String
    ): ServiceReply.Game = act(client, player, "move", from, to)

    private fun act(
        client: OnlineServiceClient,
        player: PlayerSignIn,
        kind: String,
        from: String = "",
        to: String = "",
        promotion: String? = null
    ): ServiceReply.Game {
        val view = lookup(client, player)
        return client.move(
            player.playerToken,
            OnlineAction(
                UUID.randomUUID().toString(),
                view.game.revision,
                from,
                to,
                promotion,
                kind = kind,
                gameId = view.game.id,
                offerId = view.game.pendingDraw?.offerId
                    ?.takeIf { kind == "acceptDraw" || kind == "declineDraw" },
                decisionId = view.game.pendingAutomatic?.decisionId
                    ?.takeIf { kind == "answerAutomatic" },
                answer = "continue".takeIf { kind == "answerAutomatic" }
            )
        ) as ServiceReply.Game
    }

    private fun tapSquare(name: String) {
        rule.onNodeWithTag("square-$name").performScrollTo().performClick()
    }

    private fun assertSelected(name: String) {
        rule.onNodeWithTag("square-$name").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Selected")
        )
    }

    /** The revision of the match this phone last read. */
    private fun OnlinePlayerRepository.shownRevision(): Long? =
        ((status.value as? OnlineStatus.SignedIn)?.game as? SignedInGame.Active)
            ?.snapshot?.revision

    private fun openEntry() {
        await("Online play")
        tap("Online play", scroll = false)
    }

    private fun await(text: String) {
        rule.waitUntil(15_000) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    /** Waits for the band above to read [spoken], whole or, with [substring], in part. */
    private fun awaitStatus(spoken: String, substring: Boolean = false, timeout: Long = 15_000) {
        rule.waitUntil(timeout) {
            rule.onAllNodes(hasTestTag("status")).fetchSemanticsNodes().any { node ->
                val said = node.config.getOrNull(SemanticsProperties.ContentDescription)
                    ?.joinToString().orEmpty()
                if (substring) spoken in said else said == spoken
            }
        }
    }

    /** Waits for [seat]'s strip and the opponent's to show these match totals. */
    private fun awaitTotals(seat: Side, you: String, opponent: String) {
        rule.waitUntil(15_000) {
            listOf(seat to you, seat.opponent to opponent).all { (side, total) ->
                rule.onAllNodes(hasTestTag("score-${side.name}") and hasText(total))
                    .fetchSemanticsNodes().isNotEmpty()
            }
        }
    }

    /** Each strip says its Player, colour and total: You at the bottom, [opponent] above. */
    private fun assertStrips(seat: Side, opponent: String, you: String, opponentTotal: String) {
        stripSays(seat, "You, $seat, $you")
        stripSays(seat.opponent, "$opponent is ${seat.opponent}, $opponentTotal")
    }

    private fun stripSays(side: Side, spoken: String) {
        rule.onNode(
            hasAnyAncestor(hasTestTag("strip-${side.name}")) and
                hasContentDescription(spoken)
        ).assertExists()
    }

    /** The line under an open draw offer, read apart from the heading, says [spoken]. */
    private fun assertReadApart(spoken: String) =
        rule.onNodeWithTag("status-apart").assertContentDescriptionEquals(spoken)

    /** Nothing on this phone says a draw offer or a declined one. */
    private fun assertNoDrawSaid() {
        for (text in listOf("offered a draw", "Draw declined")) {
            rule.onAllNodes(hasContentDescription(text, substring = true))
                .assertCountEquals(0)
            rule.onAllNodes(hasText(text, substring = true, ignoreCase = true))
                .assertCountEquals(0)
        }
    }

    private fun action(label: String) =
        rule.onNode(hasText(label) and hasAnyAncestor(hasTestTag("actions")))

    /** The answer row's button labelled [label]: the only control with that label. */
    private fun answer(label: String) = rule.onNode(
        hasText(label, substring = true) and hasClickAction() and
            !hasAnyAncestor(hasTestTag("actions"))
    )

    private fun inMore(label: String) =
        rule.onNode(hasText(label) and hasAnyAncestor(hasTestTag("more")))

    private fun tapAction(label: String) {
        await(label)
        action(label).performScrollTo().performClick()
    }

    private fun tapAnswer(label: String) {
        await(label)
        answer(label).performScrollTo().performClick()
    }

    private fun leaveMatchFromMore() {
        tapAction("More")
        inMore("Leave match").performClick()
    }

    /** Leave match pauses in More while the connection can't confirm it (C38, C47). */
    private fun assertLeaveMatchPaused() {
        tapAction("More")
        inMore("Leave match").assertIsNotEnabled()
        rule.onNodeWithText("Done").performClick()
    }

    private fun tap(text: String, scroll: Boolean = true) {
        await(text)
        val node = rule.onNodeWithText(text)
        if (scroll) node.performScrollTo()
        node.performClick()
    }

    private fun lookup(client: OnlineServiceClient, player: PlayerSignIn): ServiceReply.Game =
        client.lookup(player.playerToken) as ServiceReply.Game

    private fun action(view: ServiceReply.Game, kind: String) = OnlineAction(
        UUID.randomUUID().toString(),
        view.game.revision,
        kind = kind,
        gameId = view.game.id
    )
}

private fun testPlayers(json: JSONObject): List<PlayerSignIn> {
    val players = json.getJSONArray("players")
    return (0 until players.length()).map { index ->
        players.getJSONObject(index).let {
            signedInPlayer(
                json.getString("baseUrl"),
                it.getString("playerKey"),
                it.getString("playerToken"),
                it.getString("name")
            )
        }
    }
}

private fun securePendingActions(context: Context): Pair<SecurePendingActionStore, () -> Unit> {
    val alias = "draw-match-check-${UUID.randomUUID()}"
    val file = context.noBackupFilesDir.resolve(alias)
    return SecurePendingActionStore(file, alias) to {
        file.delete()
        KeyStore.getInstance("AndroidKeyStore").apply {
            load(null)
            deleteEntry(alias)
        }
    }
}

/** Lose a reply only after normal TLS and the real service have confirmed its commit. */
private class DropAcceptedActionReply(private val live: ServiceTransport) : ServiceTransport {
    @Volatile private var kind: String? = null

    @Volatile private var dropped: String? = null

    @Volatile private var retry: String? = null

    fun arm(kind: String) {
        dropped = null
        retry = null
        this.kind = kind
    }

    fun assertRetriedExactly() {
        check(dropped != null && dropped == retry) { "The original action was not retried" }
    }

    override fun request(
        method: String,
        url: String,
        credential: String?,
        body: String?
    ): HttpResponse {
        val reply = live.request(method, url, credential, body)
        if (reply.status == 200 &&
            url.endsWith("/actions") &&
            body != null &&
            JSONObject(body).getString("kind") == kind
        ) {
            if (dropped == null) {
                dropped = body
                throw IOException("Test lost the successful action reply")
            }
            retry = body
        }
        return reply
    }
}

/** A connection that can be lost, and that can hold actions back until they come too late. */
private class LateTransport(
    private val live: ServiceTransport,
    private val holdsActions: Boolean = false
) : ServiceTransport {
    @Volatile var offline = false
    private val released = CountDownLatch(1)

    fun release() = released.countDown()

    override fun request(
        method: String,
        url: String,
        credential: String?,
        body: String?
    ): HttpResponse {
        if (offline) throw IOException("Test has no connection")
        if (holdsActions && url.endsWith("/actions")) {
            check(released.await(60, TimeUnit.SECONDS)) { "The action was never let go" }
        }
        return live.request(method, url, credential, body)
    }
}

@androidx.compose.runtime.Composable
private fun MatchTestNavigation(repository: OnlinePlayerRepository) {
    CuteNavigation(
        local = { _ -> },
        online = { resume, chooseName, up ->
            val entry = remember { OnlineEntryViewModel(repository) }
            OnlineEntryRoute(resume, chooseName, entry, up)
        },
        name = {},
        game = { backToEntry, _, _ ->
            val destination = remember { OnlineGameSeatViewModel(repository) }
            val state by destination.uiState.collectAsStateWithLifecycle()
            val matchId = (state as? OnlineEntryState.Ready)?.matchId
            if (matchId != null) {
                val model = remember(matchId) { OnlineGameViewModel(matchId, repository) }
                OnlineGameScreen(
                    model,
                    onHome = {},
                    onCancel = destination::cancelWaiting,
                    onPlayAgain = backToEntry
                )
            } else {
                OnlineEntryScreen(
                    state,
                    { destination.signIn() },
                    destination::retry,
                    destination::retry,
                    destination::matchmake,
                    onSelectTarget = destination::selectTarget,
                    onSignOut = destination::signOut
                )
            }
        }
    )
}
