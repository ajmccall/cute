package md.alasdair.cute.onlinegame

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import md.alasdair.cute.CuteNavigation
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.onlinegame.data.OnlineEndpointFile
import md.alasdair.cute.onlinegame.data.OnlineStoreModule
import md.alasdair.cute.onlinegame.data.PreassignedSeatFile
import md.alasdair.cute.ui.theme.CuteTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnlineEntryTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)

    @Before fun enableAccessibilityChecks() = board.enableAccessibilityChecks()

    @After fun cleanup() = board.cleanUp()

    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "online-entry-${UUID.randomUUID()}"
    private val folder = target.cacheDir.resolve(name).apply { mkdirs() }
    private val seats = PreferencesOnlineSeatStore(
        target.getSharedPreferences(name, Context.MODE_PRIVATE),
        target.dataDir.resolve("shared_prefs/$name.xml")
    )
    private val pendingJoins =
        SecurePendingJoinStore(folder.resolve("pending-join"), OnlineStoreModule.PENDING_JOIN_KEY)

    private val matchmaking = SecureMatchmakingStore(
        folder.resolve("matchmaking"),
        "online-entry-$name"
    )

    /** The app's stores and debug operator files in this test's folder. */
    private fun repository(transport: ServiceTransport = HttpsServiceTransport()) =
        onlineSeatRepository(
            seats,
            pendingJoins,
            transport,
            OnlineEndpointFile(folder.resolve("online-endpoint.json")),
            PreassignedSeatFile(folder.resolve("online-seat.json")),
            matchmaking
        )

    @After fun removeSavedData() {
        target.deleteSharedPreferences(name)
        folder.deleteRecursively()
    }

    @Test
    fun returningAfterRemovedSeatWasClearedOffersJoinInsteadOfStaleResume() {
        val seat = OnlineSeat("https://example.test", "old-game", "seat")
        seats.save(seat)
        val repository = repository(
            ServiceTransport { method, url, credential, _ ->
                check(method == "POST" && url == "https://example.test/v1/games/old-game/associate")
                check(credential == "seat")
                HttpResponse(410, "{\"error\":\"gameRemoved\"}")
            }
        )
        val entry = OnlineEntryViewModel(repository)
        val game = OnlineGameSeatViewModel(repository)
        rule.setContent {
            CuteTheme {
                CuteNavigation(
                    local = { Text("Local board") },
                    online = { resume, up -> OnlineEntryRoute(resume, entry, up) },
                    game = {
                        Button(onClick = { game.removeConfirmedSeat(seat) }) {
                            Text("Clear removed seat")
                        }
                    }
                )
            }
        }
        rule.onNodeWithText("Online play").performClick()
        rule.waitUntil(5000) { entry.uiState.value is OnlineEntryState.Ready }
        rule.onNodeWithText("Resume online game").performClick()
        rule.waitUntil(5000) { game.uiState.value is OnlineEntryState.Ready }
        rule.onNodeWithText("Clear removed seat").performClick()
        rule.waitUntil(5000) { game.uiState.value == OnlineEntryState.NoSeat }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Join game"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Resume online game").assertDoesNotExist()
    }

    @Test
    fun removedBoardJoinStartsMatchmakingWithOneTap() {
        val seat = OnlineSeat("https://example.test", "old-game", "seat")
        seats.save(seat)
        folder.resolve("online-endpoint.json").writeText("""{"baseUrl":"https://example.test"}""")
        val repository = repository(
            ServiceTransport { _, url, _, _ ->
                if (url.endsWith("/associate") || url.endsWith("/old-game")) {
                    HttpResponse(410, """{"error":"gameRemoved"}""")
                } else {
                    HttpResponse(503, "{}")
                }
            }
        )
        val destination = OnlineGameSeatViewModel(repository)
        rule.setContent {
            val state by destination.uiState.collectAsStateWithLifecycle()
            val current = (state as? OnlineEntryState.Ready)?.seat
            CuteTheme {
                if (current != null) {
                    val game = remember(current.gameId) {
                        OnlineGameViewModel(current.gameId, repository)
                    }
                    OnlineGameScreen(game, onJoinNew = { destination.joinAnother(current) })
                } else {
                    OnlineEntryScreen(state, {}, destination::retry, destination::matchmake)
                }
            }
        }
        rule.waitUntil(10000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("This game is no longer available."))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Join game").performClick()
        rule.waitUntil(10000) { destination.uiState.value == OnlineEntryState.JoinDisconnected }
        assertTrue(matchmaking.load()?.pending != null)
        rule.onNodeWithText("Join game").assertDoesNotExist()
    }

    @Test
    fun uncertainCancellationExplainsAndRetriesWithoutClaimingSuccess() {
        var retries = 0
        rule.setContent {
            CuteTheme { OnlineEntryScreen(OnlineEntryState.CancelDisconnected, {}, { retries++ }) }
        }
        rule.onNodeWithText("Cancellation is unconfirmed.").assertExists()
        rule.onNodeWithText("Your waiting game was cancelled.").assertDoesNotExist()
        rule.onNodeWithText("Retry").performClick()
        assertTrue(retries == 1)
    }

    @Test
    fun confirmedCancellationIsExplainedAndOffersJoin() {
        rule.setContent {
            CuteTheme { OnlineEntryScreen(OnlineEntryState.CancellationConfirmed, {}, {}) }
        }
        rule.onNodeWithText("Your waiting game was cancelled.").assertExists()
        rule.onNodeWithText("Join game").assertExists()
    }

    @Test
    fun invalidInviteIsExplainedWhenTheScreenOpensAfterRetry() {
        rule.setContent { CuteTheme { OnlineEntryScreen(OnlineEntryState.InvalidInvite, {}, {}) } }
        rule.onNodeWithText("This invite can’t be used. Ask for a new one.").assertExists()
        rule.onNodeWithText("Join game").assertExists()
    }

    @Test
    fun joinGameStartsWithoutAskingForAnInvite() {
        var submitted = false
        rule.setContent {
            CuteTheme { OnlineEntryScreen(OnlineEntryState.NoSeat, {}, {}, { submitted = true }) }
        }
        rule.onNodeWithText("Join game").performClick()
        rule.onNodeWithText("Invite").assertDoesNotExist()
        rule.runOnIdle { assertTrue(submitted) }
    }

    @Test
    fun failedConnectionRetainsSamePendingClaimAcrossReopen() {
        folder.resolve("online-endpoint.json").writeText("""{"baseUrl":"https://127.0.0.1:1"}""")
        val model = OnlineEntryViewModel(repository())
        rule.setContent {
            val state by model.uiState.collectAsStateWithLifecycle()
            CuteTheme { OnlineEntryScreen(state, {}, model::retry, model::matchmake) }
        }
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Join game")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Join game").performClick()
        rule.onNodeWithText("Invite").assertDoesNotExist()
        rule.waitUntil(10000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Retry")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        val pending = matchmaking.load()!!.pending!!
        val reopened = OnlineEntryViewModel(repository())
        rule.waitUntil(10000) { reopened.uiState.value == OnlineEntryState.PendingJoin }
        rule.runOnUiThread { reopened.retry() }
        rule.waitUntil(10000) { reopened.uiState.value == OnlineEntryState.JoinDisconnected }
        org.junit.Assert.assertEquals(pending, matchmaking.load()!!.pending)
    }

    @Test
    fun failedRecoveryPreservesBothPendingClaimAndPreviouslySavedSeat() {
        val pending = PendingJoin("https://127.0.0.1:1", "invite", "candidate")
        pendingJoins.save(pending)
        val seat = OnlineSeat(pending.baseUrl, "old-game", pending.credential)
        seats.save(seat)
        val model = OnlineEntryViewModel(repository())
        rule.setContent {
            val state by model.uiState.collectAsStateWithLifecycle()
            CuteTheme { OnlineEntryScreen(state, {}, model::retry, model::matchmake) }
        }
        rule.waitUntil(10000) { model.uiState.value == OnlineEntryState.PendingJoin }
        rule.onNodeWithText("Resume online game").performClick()
        rule.waitUntil(10000) { model.uiState.value == OnlineEntryState.JoinDisconnected }
        assertTrue(pending == pendingJoins.load())
        assertTrue(seat == seats.load())
        rule.runOnUiThread { model.retry() }
        rule.waitUntil(10000) { model.uiState.value == OnlineEntryState.JoinDisconnected }
        assertTrue(pending == pendingJoins.load())
        assertTrue(seat == seats.load())
    }

    @Test
    fun privateDebugProvisioningMakesASeatAvailableForResume() {
        folder.resolve("online-seat.json").writeText(
            """{"baseUrl":"https://example.test","gameId":"game-example","credential":"test-seat"}"""
        )
        val model = OnlineEntryViewModel(repository())
        rule.setContent {
            val state by model.uiState.collectAsStateWithLifecycle()
            CuteTheme { OnlineEntryScreen(state, {}, model::retry) }
        }
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Resume online game")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        org.junit.Assert.assertFalse(folder.resolve("online-seat.json").exists())
        org.junit.Assert.assertEquals("game-example", seats.load()?.gameId)
    }

    @Test
    fun unreadableSeatOffersRetryWithoutPretendingItIsAbsent() {
        var retried = false
        rule.setContent {
            CuteTheme {
                OnlineEntryScreen(OnlineEntryState.Unreadable, {}, {
                    retried =
                        true
                })
            }
        }
        rule.onNodeWithText("Couldn’t open your saved seat.").assertExists()
        rule.onNodeWithText("Retry").performClick()
        rule.runOnIdle { assertTrue(retried) }
    }

    @Test
    fun savedSeatOffersResumeWithoutShowingItsCredential() {
        var resumed = false
        val state = OnlineEntryState.Ready(
            OnlineSeat("https://example.test", "game", "private-token")
        )
        rule.setContent { CuteTheme { OnlineEntryScreen(state, { resumed = true }, {}) } }
        rule.onNodeWithText("private-token").assertDoesNotExist()
        rule.onNodeWithText("Resume online game").performClick()
        rule.runOnIdle { assertTrue(resumed) }
    }
}
