package md.alasdair.cute.onlinegame

import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in real service test; runs against a disposable preassigned game, never a player's game. */
@RunWith(AndroidJUnit4::class)
class OnlineRealServiceTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun lostOfferIsRetriedOnceThenTakeAndResignationAreConfirmed() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realServiceCube") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.filesDir.resolve("online-real-service-test.json")
        val json = try {
            JSONObject(file.readText())
        } finally {
            check(file.delete())
        }
        val seat =
            OnlineSeat(
                json.getString("baseUrl"),
                json.getString("gameId"),
                json.getString("credential")
            )
        val blackCredential = json.getString("blackCredential")
        val name = "online-real-cube-${UUID.randomUUID()}"
        val store = PreferencesOnlineSeatStore(
            context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
            context.dataDir.resolve("shared_prefs/$name.xml")
        )
        val real = HttpsServiceTransport()
        val drop = AtomicBoolean(true)
        val client =
            OnlineServiceClient(
                seat.baseUrl,
                ServiceTransport { method, url, credential, body ->
                    val reply = real.request(method, url, credential, body)
                    if (method == "POST" &&
                        drop.getAndSet(false)
                    ) {
                        throw IOException("reply dropped")
                    }
                    reply
                }
            )
        try {
            store.save(seat)
            val model = OnlineGameViewModel(client, seat, store)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("White to move")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Offer double").performScrollTo().performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Retry")).fetchSemanticsNodes().isNotEmpty()
            }
            val pending = requireNotNull(store.load()?.pending)
            assertEquals("offerDouble", pending.kind)
            rule.onNodeWithText("Retry").performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(
                    hasText("Waiting for Black to answer the double")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            val offered = client.getGame(seat.gameId, blackCredential) as ServiceReply.Game
            assertEquals(1L, offered.game.revision)
            assertEquals(PendingDouble("white", "black"), offered.game.pendingDouble)
            val taken = client.move(
                seat.gameId,
                blackCredential,
                MoveAction(UUID.randomUUID().toString(), 1, kind = "take")
            ) as ServiceReply.Game
            assertEquals(2, taken.game.stake)
            assertEquals("black", taken.game.nextDoubler)
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Only Black can offer")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Resign").performScrollTo().performClick()
            rule.onNodeWithText("Confirm").performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(
                    hasText("Black wins · Resignation")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            val final = client.getGame(seat.gameId, blackCredential) as ServiceReply.Game
            assertEquals(3L, final.game.revision)
            assertEquals(GameResult("black", "resignation", 0, 4), final.game.result)
            assertEquals(null, store.load()?.pending)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun pendingDoubleReopensAndDeclineFinishesForOldStake() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realServiceDecline") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.filesDir.resolve("online-real-service-test.json")
        val json = try {
            JSONObject(file.readText())
        } finally {
            check(file.delete())
        }
        val seat =
            OnlineSeat(
                json.getString("baseUrl"),
                json.getString("gameId"),
                json.getString("credential")
            )
        val blackCredential = json.getString("blackCredential")
        val name = "online-real-decline-${UUID.randomUUID()}"
        val store = PreferencesOnlineSeatStore(
            context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
            context.dataDir.resolve("shared_prefs/$name.xml")
        )
        val client = OnlineServiceClient(seat.baseUrl)
        try {
            store.save(seat)
            val offered = client.move(
                seat.gameId,
                seat.credential,
                MoveAction(UUID.randomUUID().toString(), 0, kind = "offerDouble")
            ) as ServiceReply.Game
            assertEquals(1L, offered.game.revision)
            var model by androidx.compose.runtime.mutableStateOf(
                OnlineGameViewModel(client, seat, store)
            )
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(10000) {
                rule.onAllNodes(
                    hasText("Waiting for Black to answer the double")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            rule.runOnIdle {
                model =
                    OnlineGameViewModel(client, requireNotNull(store.load()), store)
            }
            rule.waitUntil(10000) {
                rule.onAllNodes(
                    hasText("Waiting for Black to answer the double")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            val declined = client.move(
                seat.gameId,
                blackCredential,
                MoveAction(UUID.randomUUID().toString(), 1, kind = "decline")
            ) as ServiceReply.Game
            assertEquals(GameResult("white", "doubleDeclined", 2, 0), declined.game.result)
            rule.waitUntil(10000) {
                rule.onAllNodes(
                    hasText("White wins · Double declined")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            rule.runOnIdle {
                model =
                    OnlineGameViewModel(client, requireNotNull(store.load()), store)
            }
            rule.waitUntil(10000) {
                rule.onAllNodes(
                    hasText("White wins · Double declined")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()
            assertEquals(
                2L,
                (client.getGame(seat.gameId, seat.credential) as ServiceReply.Game).game.revision
            )
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun restartStageOneCommitWithoutDeliveringActionReply() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("realServiceRestart") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.filesDir.resolve("online-real-service-test.json")
        val json = try {
            JSONObject(file.readText())
        } finally {
            check(file.delete())
        }
        val seat =
            OnlineSeat(
                json.getString("baseUrl"),
                json.getString("gameId"),
                json.getString("credential")
            )
        val name = "online-action-restart"
        val store = PreferencesOnlineSeatStore(
            context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
            context.dataDir.resolve("shared_prefs/$name.xml")
        )
        check(store.load() == null)
        val action =
            MoveAction(UUID.randomUUID().toString(), 0, kind = args.getString("actionKind")!!)
        store.save(seat.copy(pending = action))
        val reply = OnlineServiceClient(seat.baseUrl).move(seat.gameId, seat.credential, action)
        assertTrue(reply is ServiceReply.Game && reply.game.revision == 1L)
        // Simulate loss after commit: do not resolve the saved action with the reply.
    }

    @Test
    fun restartStageTwoReopenAndResolveOriginalAction() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realServiceRestart") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "online-action-restart"
        val store = PreferencesOnlineSeatStore(
            context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
            context.dataDir.resolve("shared_prefs/$name.xml")
        )
        try {
            val seat = requireNotNull(store.load())
            val action = requireNotNull(seat.pending)
            val client = OnlineServiceClient(seat.baseUrl)
            val model = OnlineGameViewModel(client, seat, store)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            val expected = if (action.kind ==
                "resign"
            ) {
                "Black wins · Resignation"
            } else {
                "Waiting for Black to answer the double"
            }
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText(expected)).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(null, store.load()?.pending)
            val snapshot = client.getGame(seat.gameId, seat.credential) as ServiceReply.Game
            assertEquals(1L, snapshot.game.revision)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun resetSavedSeatAllowsFreshInviteWithoutReinstalling() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realServiceReset") == "true")
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val file = target.filesDir.resolve("online-real-service-test.json")
        val json = try {
            JSONObject(file.readText())
        } finally {
            check(file.delete())
        }
        val folder = target.noBackupFilesDir.resolve("online-reset-test-${UUID.randomUUID()}")
        check(folder.mkdir())
        val context = object : ContextWrapper(target) {
            override fun getFilesDir() = folder
            override fun getNoBackupFilesDir() = folder
        }
        folder.resolve(
            "online-endpoint.json"
        ).writeText(JSONObject().put("baseUrl", json.getString("baseUrl")).toString())
        val name = "online-reset-${UUID.randomUUID()}"
        val store = PreferencesOnlineSeatStore(
            target.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
            target.dataDir.resolve("shared_prefs/$name.xml")
        )
        try {
            val oldSeat =
                OnlineSeat(
                    json.getString("baseUrl"),
                    json.getString("oldGameId"),
                    json.getString("oldBlack")
                )
            store.save(oldSeat)
            val entry = OnlineEntryViewModel(context, store, Dispatchers.IO)
            val game = OnlineGameViewModel(OnlineServiceClient(oldSeat.baseUrl), oldSeat, store)
            rule.setContent {
                val state by entry.uiState.collectAsStateWithLifecycle()
                CuteTheme {
                    if (state is OnlineEntryState.Ready) {
                        OnlineGameScreen(game) { entry.removeConfirmedSeat(oldSeat) }
                    } else {
                        OnlineEntryScreen(state, {}, entry::retry, entry::join)
                    }
                }
            }
            rule.waitUntil(10000) {
                rule.onAllNodes(
                    hasText("This game is no longer available.")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Join game").performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Join game")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Join game").performClick()
            rule.onNodeWithText("Invite").performTextInput(json.getString("invite"))
            rule.onNodeWithText("Join").performClick()
            rule.waitUntil(10000) { entry.uiState.value is OnlineEntryState.Joined }
            val fresh = requireNotNull(store.load())
            assertEquals(json.getString("newGameId"), fresh.gameId)
            assertTrue(fresh.credential != oldSeat.credential)
            assertEquals(
                "black",
                (
                    OnlineServiceClient(
                        fresh.baseUrl
                    ).getGame(fresh.gameId, fresh.credential) as ServiceReply.Game
                    ).seat
            )
        } finally {
            target.deleteSharedPreferences(name)
            folder.deleteRecursively()
        }
    }

    @Test
    fun foolsMateShowsSameCheckmateAndFinalBoardToBothSeats() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realServiceMate") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.filesDir.resolve("online-real-service-test.json")
        val json = try {
            JSONObject(file.readText())
        } finally {
            check(file.delete())
        }
        val seat =
            OnlineSeat(
                json.getString("baseUrl"),
                json.getString("gameId"),
                json.getString("credential")
            )
        val black = json.getString("blackCredential")
        val name = "online-real-mate-${UUID.randomUUID()}"
        val store = PreferencesOnlineSeatStore(
            context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
            context.dataDir.resolve("shared_prefs/$name.xml")
        )
        val client = OnlineServiceClient(seat.baseUrl)
        try {
            store.save(seat)
            val moves =
                listOf(
                    Triple(seat.credential, "f2", "f3"),
                    Triple(black, "e7", "e5"),
                    Triple(seat.credential, "g2", "g4"),
                    Triple(black, "d8", "h4")
                )
            moves.forEachIndexed { revision, (credential, from, to) ->
                val reply = client.move(
                    seat.gameId,
                    credential,
                    MoveAction(UUID.randomUUID().toString(), revision.toLong(), from, to)
                )
                assertTrue(reply is ServiceReply.Game && reply.game.revision == revision + 1L)
            }
            val whiteState = (
                client.getGame(
                    seat.gameId,
                    seat.credential
                ) as ServiceReply.Game
                ).game
            val blackState = (client.getGame(seat.gameId, black) as ServiceReply.Game).game
            assertEquals(whiteState.fen, blackState.fen)
            assertEquals(GameResult("black", "checkmate", 0, 2), whiteState.result)
            assertEquals(whiteState.result, blackState.result)
            val model = OnlineGameViewModel(client, seat, store)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(10000) {
                rule.onAllNodes(
                    hasText("Black wins · Checkmate")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Black earns 1 point.").assertExists()
            rule.onNodeWithTag("square-h4").assertIsNotEnabled()
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun realCaptureAppearsBesideWhiteWithMaterialAdvantage() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realServiceCapture") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.filesDir.resolve("online-real-service-test.json")
        val json = try {
            JSONObject(file.readText())
        } finally {
            check(file.delete())
        }
        val seat =
            OnlineSeat(
                json.getString("baseUrl"),
                json.getString("gameId"),
                json.getString("credential")
            )
        val black = json.getString("blackCredential")
        val name = "online-real-capture-${UUID.randomUUID()}"
        val store = PreferencesOnlineSeatStore(
            context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
            context.dataDir.resolve("shared_prefs/$name.xml")
        )
        val client = OnlineServiceClient(seat.baseUrl)
        try {
            store.save(seat)
            val moves =
                listOf(
                    Triple(seat.credential, "e2", "e4"),
                    Triple(black, "d7", "d5"),
                    Triple(seat.credential, "e4", "d5")
                )
            moves.forEachIndexed { revision, (credential, from, to) ->
                val reply = client.move(
                    seat.gameId,
                    credential,
                    MoveAction(UUID.randomUUID().toString(), revision.toLong(), from, to)
                )
                assertTrue(reply is ServiceReply.Game && reply.game.revision == revision + 1L)
            }
            val whiteState = (
                client.getGame(
                    seat.gameId,
                    seat.credential
                ) as ServiceReply.Game
                ).game
            val blackState = (client.getGame(seat.gameId, black) as ServiceReply.Game).game
            assertEquals(listOf("pawn"), whiteState.whiteCaptures)
            assertEquals(whiteState.whiteCaptures, blackState.whiteCaptures)
            val model = OnlineGameViewModel(client, seat, store)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Black to move")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag(
                "captures-White"
            ).assertContentDescriptionEquals("Captured by White: 1 pawn")
            rule.onNodeWithTag(
                "advantage-White"
            ).assertContentDescriptionEquals("White ahead by 1 in material")
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun confirmedMoveSurvivesLostReplyAndWrongTurnIsRejected() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realServiceBoard") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.filesDir.resolve("online-real-service-test.json")
        assertTrue("Provision the private real-service test file", file.isFile)
        val contents = try {
            file.readText()
        } finally {
            check(file.delete())
        }
        val config = try {
            val json = JSONObject(contents)
            Pair(
                OnlineSeat(
                    json.getString("baseUrl"),
                    json.getString("gameId"),
                    json.getString("credential")
                ),
                json.getString("blackCredential")
            )
        } catch (_: Exception) {
            org.junit.Assert.fail("Invalid private real-service test configuration")
            return
        }
        val (seat, blackCredential) = config
        val name = "online-real-test-${UUID.randomUUID()}"
        val store =
            PreferencesOnlineSeatStore(
                context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
                context.dataDir.resolve("shared_prefs/$name.xml")
            )
        val real = HttpsServiceTransport()
        val drop = AtomicBoolean(true)
        val client =
            OnlineServiceClient(
                seat.baseUrl,
                ServiceTransport { method, url, credential, body ->
                    val reply = real.request(method, url, credential, body)
                    if (method == "POST" &&
                        drop.getAndSet(false)
                    ) {
                        throw IOException("reply deliberately dropped")
                    }
                    reply
                }
            )
        try {
            store.save(seat)
            val model = OnlineGameViewModel(client, seat, store)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("White to move")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("square-e2").performClick()
            rule.onNodeWithTag("square-e4").performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Retry")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Retry").performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Black to move")).fetchSemanticsNodes().isNotEmpty()
            }
            val current = client.getGame(seat.gameId, seat.credential) as ServiceReply.Game
            assertEquals(1L, current.game.revision)
            val wrong = client.move(
                seat.gameId,
                seat.credential,
                MoveAction(UUID.randomUUID().toString(), 1, "e7", "e5")
            )
            assertTrue(wrong is ServiceReply.Error && wrong.status == 422)
            val black = client.getGame(seat.gameId, blackCredential) as ServiceReply.Game
            assertEquals("black", black.seat)
            val reply = client.move(
                seat.gameId,
                blackCredential,
                MoveAction(UUID.randomUUID().toString(), 1, "e7", "e5")
            )
            assertTrue(reply is ServiceReply.Game && reply.game.revision == 2L)
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("White to move")).fetchSemanticsNodes().isNotEmpty()
            }
            val white = client.getGame(seat.gameId, seat.credential) as ServiceReply.Game
            assertEquals(2L, white.game.revision)
            assertEquals(null, store.load()?.pending)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
