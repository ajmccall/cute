package md.alasdair.cute.onlinegame

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.security.KeyStore
import java.util.UUID
import md.alasdair.cute.CuteNavigation
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.toFen
import md.alasdair.cute.localgame.boardAccessibilityValidator
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.MatchScore
import md.alasdair.cute.onlinegame.data.OnlinePlayerRepository
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
            }
            awaitStatus("Your move.")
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

    @Test
    fun drawOfferAcceptanceWorksFromBothSeatsOnTheRealService() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = context.filesDir.resolve("online-match-test.json")
        assumeTrue("Run check-online-match for the isolated HTTPS fixture", input.isFile)
        rule.enableAccessibilityChecks(boardAccessibilityValidator())
        val json = JSONObject(input.readText())
        val baseUrl = json.getString("baseUrl")
        val players = testPlayers(json)
        val client = OnlineServiceClient(baseUrl)
        val (white, black) = pair(client, players[2], players[3])
        val (actions, clean) = securePendingActions(context)
        val live = HttpsServiceTransport()
        fun phone(player: PlayerSignIn) = onlinePlayerRepository(
            signIns = MemorySignInStore(player),
            actions = actions,
            transport = live
        )
        var repository by mutableStateOf(phone(white))
        try {
            rule.setContent {
                CuteTheme {
                    key(repository) { MatchTestNavigation(repository) }
                }
            }
            openEntry()
            tap("Resume online match")
            awaitStatus("Your move.")
            tapAction("Offer draw")
            awaitStatus(OFFERED)
            val offered = lookup(client, black)
            assertEquals(Snapshot.State.AwaitingDraw, offered.game.state)
            assertEquals(PendingDraw(Side.White, Side.Black), offered.game.pendingDraw)
            assertEquals(null, offered.game.queuedMove)
            assertEquals(Position.Opening, offered.game.position)

            rule.runOnIdle { repository = phone(black) }
            openEntry()
            tap("Resume online match")
            awaitStatus(ANSWER)
            answer("Accept draw").assertIsEnabled()
            answer("Decline draw").assertIsEnabled()
            assertNoQueueSaid()
            tapAnswer("Accept draw")
            awaitStatus("Game over. Draw: half a point each. Draw agreed.", substring = true)
            awaitTotals(Side.Black, you = "½", opponent = "½")
            answer("Next game").assertIsEnabled()
            val acceptedForBlack = lookup(client, black)
            val acceptedForWhite = lookup(client, white)
            for (view in listOf(acceptedForBlack, acceptedForWhite)) {
                assertEquals(Snapshot.State.BetweenGames, view.game.state)
                assertEquals(GameResult(null, EndReason.AgreedDraw), view.game.result)
                assertEquals(MatchScore(1, 1), view.game.award)
                assertEquals(MatchScore(1, 1), view.game.match.score)
                assertEquals(Position.Opening, view.game.position)
                assertEquals(Captures.None, view.game.captures)
                assertEquals(null, view.game.queuedMove)
                assertEquals(null, view.game.pendingDraw)
            }

            rule.runOnIdle { repository = phone(white) }
            openEntry()
            tap("Resume online match")
            awaitStatus("Game over. Draw: half a point each. Draw agreed.", substring = true)
            awaitTotals(Side.White, you = "½", opponent = "½")
            assertNoQueueSaid()
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()
        } finally {
            clean()
        }
    }

    @Test
    fun declineWithoutAQueueLeavesOffererOnMoveAndCannotOfferAgainThatTurn() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = context.filesDir.resolve("online-match-test.json")
        assumeTrue("Run check-online-match for the isolated HTTPS fixture", input.isFile)
        rule.enableAccessibilityChecks(boardAccessibilityValidator())
        val json = JSONObject(input.readText())
        val baseUrl = json.getString("baseUrl")
        val players = testPlayers(json)
        val client = OnlineServiceClient(baseUrl)
        val (white, black) = pair(client, players[4], players[5])
        val (actions, clean) = securePendingActions(context)
        val live = HttpsServiceTransport()
        fun phone(player: PlayerSignIn) = onlinePlayerRepository(
            signIns = MemorySignInStore(player),
            actions = actions,
            transport = live
        )
        var repository by mutableStateOf(phone(white))
        try {
            rule.setContent {
                CuteTheme {
                    key(repository) { MatchTestNavigation(repository) }
                }
            }
            openEntry()
            tap("Resume online match")
            awaitStatus("Your move.")
            tapAction("Offer draw")
            awaitStatus(OFFERED)

            rule.runOnIdle { repository = phone(black) }
            openEntry()
            tap("Resume online match")
            awaitStatus(ANSWER)
            tapAnswer("Decline draw")
            awaitStatus("White to move.")

            rule.runOnIdle { repository = phone(white) }
            openEntry()
            tap("Resume online match")
            awaitStatus("Your move. Draw declined.")
            action("Offer draw").assertIsNotEnabled()
            rule.onNodeWithTag("cube").assertContentDescriptionEquals("Doubling cube at 1, free.")
            rule.onNodeWithTag("square-e2").performScrollTo().performClick()
            rule.onNodeWithTag("square-e4").performScrollTo().performClick()
            awaitStatus("Black to move.")
            val moved = lookup(client, white)
            assertEquals(Snapshot.State.Playing, moved.game.state)
            assertEquals(null, moved.game.pendingDraw)
            assertEquals(null, moved.game.queuedMove)
            assertEquals(Side.Black, moved.game.position?.sideToMove)
            assertEquals(false, moved.game.offerDrawAvailable)
        } finally {
            clean()
        }
    }

    @Test
    fun declineWithAQueuedMovePlaysItOnceOnTheRealService() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = context.filesDir.resolve("online-match-test.json")
        assumeTrue("Run check-online-match for the isolated HTTPS fixture", input.isFile)
        rule.enableAccessibilityChecks(boardAccessibilityValidator())
        val json = JSONObject(input.readText())
        val baseUrl = json.getString("baseUrl")
        val players = testPlayers(json)
        val client = OnlineServiceClient(baseUrl)
        val (white, black) = pair(client, players[6], players[7])
        val (actions, clean) = securePendingActions(context)
        val live = HttpsServiceTransport()
        fun phone(player: PlayerSignIn) = onlinePlayerRepository(
            signIns = MemorySignInStore(player),
            actions = actions,
            transport = live
        )
        var repository by mutableStateOf(phone(white))
        try {
            rule.setContent {
                CuteTheme {
                    key(repository) { MatchTestNavigation(repository) }
                }
            }
            openEntry()
            tap("Resume online match")
            awaitStatus("Your move.")
            tapAction("Offer draw")
            awaitStatus(OFFERED)
            rule.onNodeWithTag("square-g1").performScrollTo().performClick()
            rule.onNodeWithTag("square-f3").performScrollTo().performClick()
            await("Queue g1 to f3?")
            rule.onNodeWithTag("confirm-action").performClick()
            awaitStatus("$WAITING Move queued: g1 to f3.")

            val offered = lookup(client, black)
            assertEquals(Snapshot.State.AwaitingDraw, offered.game.state)
            assertEquals(null, offered.game.queuedMove)
            assertEquals(emptyList<Move>(), offered.game.legalMoves)
            assertEquals(moveOf("g1", "f3"), lookup(client, white).game.queuedMove)

            rule.runOnIdle { repository = phone(black) }
            openEntry()
            tap("Resume online match")
            awaitStatus(ANSWER)
            assertNoQueueSaid()
            tapAnswer("Decline draw")
            awaitStatus("Your move.")
            rule.onNodeWithTag("square-f3")
                .assertContentDescriptionEquals("f3, White knight")
            assertNoQueueSaid()

            val played = lookup(client, white)
            assertEquals(Snapshot.State.Playing, played.game.state)
            assertEquals(null, played.game.pendingDraw)
            assertEquals(null, played.game.queuedMove)
            assertEquals(Side.Black, played.game.position?.sideToMove)
            assertEquals(
                "rnbqkbnr/pppppppp/8/8/8/5N2/PPPPPPPP/RNBQKB1R b KQkq - 1 1",
                played.game.position?.toFen()
            )
        } finally {
            clean()
        }
    }

    @Test
    fun queuedPromotionPlaysOnlyOnDeclineOnTheRealService() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = context.filesDir.resolve("online-match-test.json")
        assumeTrue("Run check-online-match for the isolated HTTPS fixture", input.isFile)
        rule.enableAccessibilityChecks(boardAccessibilityValidator())
        val json = JSONObject(input.readText())
        val baseUrl = json.getString("baseUrl")
        val players = testPlayers(json)
        val client = OnlineServiceClient(baseUrl)
        val (white, black) = pair(client, players[8], players[9])
        val (actions, clean) = securePendingActions(context)
        val live = HttpsServiceTransport()
        fun phone(player: PlayerSignIn) = onlinePlayerRepository(
            signIns = MemorySignInStore(player),
            actions = actions,
            transport = live
        )
        try {
            play(client, white, "e2", "e4")
            play(client, black, "d7", "d5")
            play(client, white, "e4", "d5")
            play(client, black, "c7", "c6")
            play(client, white, "d5", "c6")
            play(client, black, "g8", "f6")
            play(client, white, "c6", "b7")
            play(client, black, "c8", "g4")
            var repository by mutableStateOf(phone(white))
            rule.setContent {
                CuteTheme {
                    key(repository) { MatchTestNavigation(repository) }
                }
            }
            openEntry()
            tap("Resume online match")
            awaitStatus("Your move.")
            rule.onNodeWithTag("square-b7")
                .assertContentDescriptionEquals("b7, White pawn")
            tapAction("Offer draw")
            awaitStatus(OFFERED)
            rule.onNodeWithTag("square-b7").performScrollTo().performClick()
            rule.onNodeWithTag("square-a8").performScrollTo().performClick()
            rule.onNodeWithTag("promotion").assertExists()
            rule.onNodeWithContentDescription("Knight").performClick()
            await("Queue b7 to a8, Knight?")
            rule.onNodeWithTag("confirm-action").performClick()
            awaitStatus("$WAITING Move queued: b7 to a8, Knight.")

            val offered = lookup(client, black)
            assertEquals(null, offered.game.queuedMove)
            assertEquals(emptyList<Move>(), offered.game.legalMoves)
            assertEquals(
                Move(Square.of("b7"), Square.of("a8"), PieceType.Knight),
                lookup(client, white).game.queuedMove
            )

            val declined = act(client, black, "declineDraw")
            assertEquals(Snapshot.State.Playing, declined.game.state)
            assertEquals(Side.Black, declined.game.position?.sideToMove)
            awaitStatus("Black to move.")
            rule.onNodeWithTag("square-a8")
                .assertContentDescriptionEquals("a8, White knight")
            rule.onNodeWithTag("captures-White")
                .assertContentDescriptionEquals("Captured by White: 3 pawns, 1 rook")
            assertNoQueueSaid()
        } finally {
            clean()
        }
    }

    @Test
    fun declineWithAQueuedMoveTriggersTheAutomaticDoubleSeparately() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = context.filesDir.resolve("online-match-test.json")
        assumeTrue("Run check-online-match for the isolated HTTPS fixture", input.isFile)
        rule.enableAccessibilityChecks(boardAccessibilityValidator())
        val json = JSONObject(input.readText())
        val baseUrl = json.getString("baseUrl")
        val players = testPlayers(json)
        val client = OnlineServiceClient(baseUrl)
        val (white, black) = pair(client, players[10], players[11])
        val (actions, clean) = securePendingActions(context)
        val live = HttpsServiceTransport()
        fun phone(player: PlayerSignIn) = onlinePlayerRepository(
            signIns = MemorySignInStore(player),
            actions = actions,
            transport = live
        )
        try {
            play(client, white, "g1", "f3")
            play(client, black, "g8", "f6")
            play(client, white, "b1", "c3")
            play(client, black, "b8", "c6")
            play(client, white, "e2", "e4")
            play(client, black, "e7", "e5")
            play(client, white, "f1", "c4")
            play(client, black, "d7", "d6")
            play(client, white, "d2", "d3")
            play(client, black, "h7", "h6")
            var repository by mutableStateOf(phone(white))
            rule.setContent {
                CuteTheme {
                    key(repository) { MatchTestNavigation(repository) }
                }
            }
            openEntry()
            tap("Resume online match")
            awaitStatus("Your move.")
            tapAction("Offer draw")
            awaitStatus(OFFERED)
            rule.onNodeWithTag("square-c1").performScrollTo().performClick()
            rule.onNodeWithTag("square-g5").performScrollTo().performClick()
            await("Queue c1 to g5?")
            rule.onNodeWithTag("confirm-action").performClick()
            awaitStatus("$WAITING Move queued: c1 to g5.")

            val declined = act(client, black, "declineDraw")
            assertEquals(Snapshot.State.AwaitingAutomatic, declined.game.state)
            assertEquals(1, declined.game.pendingAutomatic?.currentStake)
            assertEquals(2, declined.game.pendingAutomatic?.proposedStake)
            awaitStatus("Your choice is private. Automatic double.", substring = true)
            await("Both continue: play for 2 points")
            answer("Continue").assertIsEnabled()
            answer("Stop").assertIsEnabled()
            assertNoQueueSaid()
            rule.onAllNodes(hasText("Accept draw", substring = true)).assertCountEquals(0)
            tapAction("More")
            inMore("Leave match").assertIsEnabled()
            rule.onNodeWithText("Done").performClick()
            rule.onNodeWithTag("square-e7").assertIsNotEnabled()
        } finally {
            clean()
        }
    }

    @Test
    fun leaveMatchDuringADrawOfferConcedesWithoutPlayingOrRevealingTheQueue() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = context.filesDir.resolve("online-match-test.json")
        assumeTrue("Run check-online-match for the isolated HTTPS fixture", input.isFile)
        rule.enableAccessibilityChecks(boardAccessibilityValidator())
        val json = JSONObject(input.readText())
        val baseUrl = json.getString("baseUrl")
        val players = testPlayers(json)
        val client = OnlineServiceClient(baseUrl)
        val (white, black) = pair(client, players[12], players[13])
        val (actions, clean) = securePendingActions(context)
        val live = HttpsServiceTransport()
        fun phone(player: PlayerSignIn) = onlinePlayerRepository(
            signIns = MemorySignInStore(player),
            actions = actions,
            transport = live
        )
        var repository by mutableStateOf(phone(white))
        try {
            rule.setContent {
                CuteTheme {
                    key(repository) { MatchTestNavigation(repository) }
                }
            }
            openEntry()
            tap("Resume online match")
            awaitStatus("Your move.")
            tapAction("Offer draw")
            awaitStatus(OFFERED)
            rule.onNodeWithTag("square-g1").performScrollTo().performClick()
            rule.onNodeWithTag("square-f3").performScrollTo().performClick()
            await("Queue g1 to f3?")
            rule.onNodeWithTag("confirm-action").performClick()
            awaitStatus("$WAITING Move queued: g1 to f3.")

            rule.runOnIdle { repository = phone(black) }
            openEntry()
            tap("Resume online match")
            awaitStatus(ANSWER)
            assertNoQueueSaid()
            leaveMatchFromMore()
            await("Leave this match?")
            rule.onNodeWithTag("confirm-action").performClick()
            awaitStatus("You conceded the match", substring = true)
            assertNoQueueSaid()
            rule.onAllNodes(hasText("offered a draw", substring = true)).assertCountEquals(0)
            val overForWhite = lookup(client, white)
            val overForBlack = lookup(client, black)
            for (view in listOf(overForWhite, overForBlack)) {
                assertEquals(Snapshot.State.MatchOver, view.game.state)
                assertEquals(null, view.game.result)
                assertEquals(null, view.game.award)
                assertEquals(MatchScore.Zero, view.game.match.score)
                assertEquals(Position.Opening, view.game.position)
                assertEquals(null, view.game.queuedMove)
                assertEquals(null, view.game.pendingDraw)
            }
            assertEquals(
                MatchResult(Side.White, MatchResult.Reason.Concession),
                overForWhite.game.match.result
            )

            rule.runOnIdle { repository = phone(white) }
            openEntry()
            tap("Resume online match")
            awaitStatus("You won by concession", substring = true)
            assertNoQueueSaid()
        } finally {
            clean()
        }
    }

    @Test
    fun lostDrawOfferQueueAndAnswerRepliesRetryTheSameRequestOnce() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = context.filesDir.resolve("online-match-test.json")
        assumeTrue("Run check-online-match for the isolated HTTPS fixture", input.isFile)
        rule.enableAccessibilityChecks(boardAccessibilityValidator())
        val json = JSONObject(input.readText())
        val baseUrl = json.getString("baseUrl")
        val players = testPlayers(json)
        val client = OnlineServiceClient(baseUrl)
        val (white, black) = pair(client, players[14], players[15])
        val (actions, clean) = securePendingActions(context)
        val transport = DropAcceptedActionReply(HttpsServiceTransport())
        fun phone(player: PlayerSignIn) = onlinePlayerRepository(
            signIns = MemorySignInStore(player),
            actions = actions,
            transport = transport
        )
        var repository by mutableStateOf(phone(white))
        try {
            rule.setContent {
                CuteTheme {
                    key(repository) { MatchTestNavigation(repository) }
                }
            }
            openEntry()
            tap("Resume online match")
            awaitStatus("Your move.")
            transport.arm("offerDraw")
            tapAction("Offer draw")
            await("Retry")
            tapAnswer("Retry")
            awaitStatus(OFFERED)
            transport.assertRetriedExactly()
            val offered = lookup(client, white)
            assertEquals(Snapshot.State.AwaitingDraw, offered.game.state)
            assertEquals(2L, offered.game.revision)

            transport.arm("queueMove")
            rule.onNodeWithTag("square-g1").performScrollTo().performClick()
            rule.onNodeWithTag("square-f3").performScrollTo().performClick()
            rule.onNodeWithTag("confirm-action").performClick()
            await("Retry")
            tapAnswer("Retry")
            awaitStatus("$WAITING Move queued: g1 to f3.")
            transport.assertRetriedExactly()
            assertEquals(moveOf("g1", "f3"), lookup(client, white).game.queuedMove)
            assertEquals(null, lookup(client, black).game.queuedMove)
            assertEquals(2L, lookup(client, black).game.revision)

            rule.runOnIdle { repository = phone(black) }
            openEntry()
            tap("Resume online match")
            awaitStatus(ANSWER)
            assertNoQueueSaid()
            transport.arm("acceptDraw")
            tapAnswer("Accept draw")
            await("Retry")
            tapAnswer("Retry")
            awaitStatus("Game over. Draw: half a point each. Draw agreed.", substring = true)
            transport.assertRetriedExactly()
            for (view in listOf(lookup(client, white), lookup(client, black))) {
                assertEquals(Snapshot.State.BetweenGames, view.game.state)
                assertEquals(GameResult(null, EndReason.AgreedDraw), view.game.result)
                assertEquals(MatchScore(1, 1), view.game.match.score)
                assertEquals(Position.Opening, view.game.position)
                assertEquals(null, view.game.queuedMove)
            }
        } finally {
            clean()
        }
    }

    private companion object {
        /** What White's phone says once its draw offer is open. */
        const val OFFERED = "Waiting for Black. You offered a draw."

        /** White's headline while its offer waits; a queued move is the caption under it. */
        const val WAITING = "Waiting for Black."

        /** What Black's phone says to answer White's offer, at a stake of one. */
        const val ANSWER =
            "White offered a draw. Accept draw: draw: half a point each. Decline draw: play on."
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
                gameId = view.game.id
            )
        ) as ServiceReply.Game
    }

    private fun moveOf(from: String, to: String) = Move(Square.of(from), Square.of(to))

    private fun openEntry() {
        await("Online play")
        tap("Online play", scroll = false)
    }

    private fun await(text: String) {
        rule.waitUntil(15_000) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    /** Waits for the band above to read [spoken], whole or, with [substring], in part. */
    private fun awaitStatus(spoken: String, substring: Boolean = false) {
        rule.waitUntil(15_000) {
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

    /** Nothing on this phone says a queued move or a declined draw. */
    private fun assertNoQueueSaid() {
        for (text in listOf("Move queued", "Draw declined")) {
            rule.onAllNodes(
                hasContentDescription(text, substring = true)
            ).assertCountEquals(0)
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

@androidx.compose.runtime.Composable
private fun MatchTestNavigation(repository: OnlinePlayerRepository) {
    CuteNavigation(
        local = { _ -> },
        online = { resume, chooseName, up ->
            val entry = remember { OnlineEntryViewModel(repository) }
            OnlineEntryRoute(resume, chooseName, entry, up)
        },
        name = {},
        game = { backToEntry, _ ->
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
