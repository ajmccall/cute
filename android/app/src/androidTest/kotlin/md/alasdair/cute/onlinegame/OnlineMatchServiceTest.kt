package md.alasdair.cute.onlinegame

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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

/** Run with check-online-match: real UI, real HTTPS service and a peer using the same wire client. */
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
            tap("Join match")
            await("Waiting for an opponent")
            val paired = client.matchmake(
                peer.playerToken,
                UUID.randomUUID().toString()
            ) as ServiceReply.Game
            await("You 0 points · Opponent 0 points · First to 15")
            val initial = lookup(client, first)
            await("Ada is ${initial.seat}")
            await("Stake: 1 point")
            if (initial.seat == Side.Black) {
                client.move(peer.playerToken, action(paired, "move").copy(from = "e2", to = "e4"))
                    as ServiceReply.Game
            }
            tap("Resign game")
            await("Resign this game? Your opponent earns 1 point.")
            tap("Cancel", scroll = false)
            assertEquals(Snapshot.State.Playing, lookup(client, first).game.state)

            transport.arm("resign")
            tap("Resign game")
            tap("Confirm", scroll = false)
            await("Last confirmed position")
            await("Retry")
            await("You 0 points · Opponent 0 points · First to 15")
            rule.onNodeWithText("Leave match").assertIsNotEnabled()
            val scored = lookup(client, first)
            assertEquals(Snapshot.State.BetweenGames, scored.game.state)
            rule.runOnIdle { repository = phone(first) }
            openEntry()
            tap("Resume online match")
            await("You 0 points · Opponent 1 point · First to 15")
            await("${initial.seat.opponent} wins · Resignation")
            transport.assertRetriedExactly()
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()
            rule.onNodeWithText("Join another match").assertDoesNotExist()
            assertVisible("Ada not ready", "Grace not ready")

            transport.arm("nextGame")
            tap("Next game")
            await("Retry")
            val firstReady = lookup(client, first)
            assertEquals(true, firstReady.game.match.ready?.of(initial.seat))
            assertVisible("Ada not ready", "Grace not ready")
            rule.onNodeWithText("Next game").assertIsNotEnabled()
            tap("Retry")
            assertVisible("Ada ready", "Grace not ready", "Waiting for your opponent")
            transport.assertRetriedExactly()
            rule.onNodeWithText("Next game").assertDoesNotExist()

            rule.runOnIdle { repository = phone(peer) }
            openEntry()
            tap("Resume online match")
            assertVisible("Ada ready", "Grace not ready", "Next game")
            rule.onNodeWithText("Waiting for your opponent").assertDoesNotExist()
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()

            rule.runOnIdle { repository = phone(first) }
            openEntry()
            tap("Resume online match")
            assertVisible("Ada ready", "Grace not ready", "Waiting for your opponent")
            rule.onNodeWithText("Next game").assertDoesNotExist()
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()

            val advanced = client.move(
                peer.playerToken,
                action(scored, "nextGame")
            ) as ServiceReply.Game
            assertNotEquals(scored.game.id, advanced.game.id)
            assertEquals(scored.game.match.id, advanced.game.match.id)
            await("Ada is ${initial.seat.opponent}")
            await("Grace is ${initial.seat}")
            await("You 0 points · Opponent 1 point · First to 15")
            await("Stake: 1 point")
            await("White to move")
            rule.onNodeWithTag("square-e2").assertContentDescriptionEquals("e2, White pawn")
            assertEquals(
                ServiceReply.Error(409, "staleRevision"),
                client.move(peer.playerToken, action(scored, "leaveMatch"))
            )

            tap("Leave match")
            await(
                "Leave this match? You will lose the match. " +
                    "No points are awarded for an unfinished game."
            )
            tap("Cancel", scroll = false)
            assertEquals(Snapshot.State.Playing, lookup(client, first).game.state)
            if (initial.seat == Side.White) {
                client.move(peer.playerToken, action(advanced, "offerDouble")) as ServiceReply.Game
                await("Black, answer the double")
            } else {
                tap("Offer double")
                await("Waiting for Black to answer the double")
            }
            rule.onNodeWithText("Resign game").assertDoesNotExist()
            transport.arm("leaveMatch")
            tap("Leave match")
            tap("Confirm", scroll = false)
            await("Retry")
            val over = lookup(client, first)
            assertEquals(Snapshot.State.MatchOver, over.game.state)
            assertEquals(null, over.game.result)
            assertEquals(advanced.game.match.score, over.game.match.score)
            assertEquals(advanced.game.position, over.game.position)
            tap("Retry")
            await("You conceded the match")
            transport.assertRetriedExactly()
            rule.onNodeWithText("Next game").assertDoesNotExist()
            tap("Join another match")
            await("Waiting for an opponent")
            assertNotEquals(over.game.match.id, lookup(client, first).game.match.id)

            rule.runOnIdle { repository = phone(peer) }
            openEntry()
            tap("Resume online match")
            await("You won by concession")
            await("You 1 point · Opponent 0 points · First to 15")
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()
            rule.onNodeWithText("Join another match").performScrollTo().assertExists()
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
            await("White to move")
            tap("Offer draw")
            await("Waiting for your opponent to answer the draw offer.")
            val offered = lookup(client, black)
            assertEquals(Snapshot.State.AwaitingDraw, offered.game.state)
            assertEquals(PendingDraw(Side.White, Side.Black), offered.game.pendingDraw)
            assertEquals(null, offered.game.queuedMove)
            assertEquals(Position.Opening, offered.game.position)

            rule.runOnIdle { repository = phone(black) }
            openEntry()
            tap("Resume online match")
            await("White offered a draw.")
            assertVisible("Each player earns ½ point.", "Accept draw", "Decline draw")
            rule.onNodeWithText("Move queued:").assertDoesNotExist()
            tap("Accept draw")
            await("Draw · Agreed draw")
            assertVisible(
                "Each player earns ½ point.",
                "You ½ point · Opponent ½ point · First to 15",
                "Next game"
            )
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
            await("Draw · Agreed draw")
            assertVisible("You ½ point · Opponent ½ point · First to 15")
            rule.onNodeWithText("Move queued:").assertDoesNotExist()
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
            await("White to move")
            tap("Offer draw")
            await("Waiting for your opponent to answer the draw offer.")

            rule.runOnIdle { repository = phone(black) }
            openEntry()
            tap("Resume online match")
            await("White offered a draw.")
            tap("Decline draw")
            await("White to move")
            rule.onNodeWithText("White offered a draw.").assertDoesNotExist()

            rule.runOnIdle { repository = phone(white) }
            openEntry()
            tap("Resume online match")
            await("Draw declined.")
            await("White to move")
            rule.onNodeWithText("Offer draw").assertDoesNotExist()
            rule.onNodeWithText("Offer double").assertExists()
            rule.onNodeWithTag("square-e2").performScrollTo().performClick()
            rule.onNodeWithTag("square-e4").performScrollTo().performClick()
            await("Black to move")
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
            await("White to move")
            tap("Offer draw")
            await("Waiting for your opponent to answer the draw offer.")
            rule.onNodeWithTag("square-g1").performScrollTo().performClick()
            rule.onNodeWithTag("square-f3").performScrollTo().performClick()
            rule.onNodeWithText("Queue move").performClick()
            await("Move queued: g1 to f3.")

            val offered = lookup(client, black)
            assertEquals(Snapshot.State.AwaitingDraw, offered.game.state)
            assertEquals(null, offered.game.queuedMove)
            assertEquals(emptyList<Move>(), offered.game.legalMoves)
            assertEquals(moveOf("g1", "f3"), lookup(client, white).game.queuedMove)

            rule.runOnIdle { repository = phone(black) }
            openEntry()
            tap("Resume online match")
            await("White offered a draw.")
            rule.onNodeWithText("Move queued:").assertDoesNotExist()
            tap("Decline draw")
            await("Black to move")
            rule.onNodeWithTag("square-f3")
                .assertContentDescriptionEquals("f3, White knight")
            rule.onNodeWithText("Move queued:").assertDoesNotExist()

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
            await("White to move")
            rule.onNodeWithTag("square-b7")
                .assertContentDescriptionEquals("b7, White pawn")
            tap("Offer draw")
            await("Waiting for your opponent to answer the draw offer.")
            rule.onNodeWithTag("square-b7").performScrollTo().performClick()
            rule.onNodeWithTag("square-a8").performScrollTo().performClick()
            rule.onNodeWithText("Promote pawn").assertExists()
            rule.onNodeWithText("Knight").performClick()
            rule.onNodeWithText("b7 to a8, Knight").assertExists()
            rule.onNodeWithText("Queue move").performClick()
            await("Move queued: b7 to a8, Knight.")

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
            await("Black to move")
            rule.onNodeWithTag("square-a8")
                .assertContentDescriptionEquals("a8, White knight")
            rule.onNodeWithTag("captures-White")
                .assertContentDescriptionEquals("Captured by White: 3 pawns, 1 rook")
            rule.onNodeWithText("Draw declined.").assertDoesNotExist()
            rule.onNodeWithText("Move queued:").assertDoesNotExist()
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
            await("White to move")
            tap("Offer draw")
            await("Waiting for your opponent to answer the draw offer.")
            rule.onNodeWithTag("square-c1").performScrollTo().performClick()
            rule.onNodeWithTag("square-g5").performScrollTo().performClick()
            rule.onNodeWithText("Queue move").performClick()
            await("Move queued: c1 to g5.")

            val declined = act(client, black, "declineDraw")
            assertEquals(Snapshot.State.AwaitingAutomatic, declined.game.state)
            assertEquals(1, declined.game.pendingAutomatic?.currentStake)
            assertEquals(2, declined.game.pendingAutomatic?.proposedStake)
            await("Automatic double")
            await("Continue for 2 points?")
            rule.onNodeWithText("Continue").performScrollTo().assertIsEnabled()
            rule.onNodeWithText("Stop").performScrollTo().assertIsEnabled()
            rule.onNodeWithText("Draw declined.").assertDoesNotExist()
            rule.onNodeWithText("Move queued:").assertDoesNotExist()
            rule.onNodeWithText("Accept draw").assertDoesNotExist()
            rule.onNodeWithText("Leave match").performScrollTo().assertIsEnabled()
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
            await("White to move")
            tap("Offer draw")
            await("Waiting for your opponent to answer the draw offer.")
            rule.onNodeWithTag("square-g1").performScrollTo().performClick()
            rule.onNodeWithTag("square-f3").performScrollTo().performClick()
            rule.onNodeWithText("Queue move").performClick()
            await("Move queued: g1 to f3.")

            rule.runOnIdle { repository = phone(black) }
            openEntry()
            tap("Resume online match")
            await("White offered a draw.")
            rule.onNodeWithText("Move queued:").assertDoesNotExist()
            tap("Leave match")
            await(
                "Leave this match? You will lose the match. " +
                    "No points are awarded for an unfinished game."
            )
            tap("Confirm", scroll = false)
            await("You conceded the match")
            rule.onNodeWithText("Move queued:").assertDoesNotExist()
            rule.onNodeWithText("White offered a draw.").assertDoesNotExist()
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
            await("You won by concession")
            rule.onNodeWithText("Move queued:").assertDoesNotExist()
            rule.onNodeWithText("Draw declined.").assertDoesNotExist()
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
            await("White to move")
            transport.arm("offerDraw")
            tap("Offer draw")
            await("Retry")
            tap("Retry")
            await("Waiting for your opponent to answer the draw offer.")
            transport.assertRetriedExactly()
            val offered = lookup(client, white)
            assertEquals(Snapshot.State.AwaitingDraw, offered.game.state)
            assertEquals(2L, offered.game.revision)

            transport.arm("queueMove")
            rule.onNodeWithTag("square-g1").performScrollTo().performClick()
            rule.onNodeWithTag("square-f3").performScrollTo().performClick()
            rule.onNodeWithText("Queue move").performClick()
            await("Retry")
            tap("Retry")
            await("Move queued: g1 to f3.")
            transport.assertRetriedExactly()
            assertEquals(moveOf("g1", "f3"), lookup(client, white).game.queuedMove)
            assertEquals(null, lookup(client, black).game.queuedMove)
            assertEquals(2L, lookup(client, black).game.revision)

            rule.runOnIdle { repository = phone(black) }
            openEntry()
            tap("Resume online match")
            await("White offered a draw.")
            rule.onNodeWithText("Move queued:").assertDoesNotExist()
            transport.arm("acceptDraw")
            tap("Accept draw")
            await("Retry")
            tap("Retry")
            await("Draw · Agreed draw")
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

    private fun pair(
        client: OnlineServiceClient,
        first: PlayerSignIn,
        second: PlayerSignIn
    ): Pair<PlayerSignIn, PlayerSignIn> {
        client.matchmake(first.playerToken, UUID.randomUUID().toString())
        client.matchmake(second.playerToken, UUID.randomUUID().toString())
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

    private fun assertVisible(vararg labels: String) {
        for (label in labels) {
            await(label)
            rule.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        }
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
        local = {},
        online = { resume, chooseName, up ->
            val entry = remember { OnlineEntryViewModel(repository) }
            OnlineEntryRoute(resume, chooseName, entry, up)
        },
        name = {},
        game = {
            val destination = remember { OnlineGameSeatViewModel(repository) }
            val state by destination.uiState.collectAsStateWithLifecycle()
            val matchId = (state as? OnlineEntryState.Ready)?.matchId
            if (matchId != null) {
                val model = remember(matchId) { OnlineGameViewModel(matchId, repository) }
                OnlineGameScreen(model, destination::cancelWaiting, destination::joinAnother)
            } else {
                OnlineEntryScreen(
                    state,
                    { destination.signIn() },
                    destination::retry,
                    destination::retry,
                    destination::matchmake,
                    onSignOut = destination::signOut
                )
            }
        }
    )
}
