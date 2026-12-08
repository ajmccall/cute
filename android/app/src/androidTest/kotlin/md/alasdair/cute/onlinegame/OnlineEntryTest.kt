package md.alasdair.cute.onlinegame

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import md.alasdair.cute.CuteNavigation
import md.alasdair.cute.localgame.BoardHarness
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

    @Test
    fun returningAfterRemovedSeatWasClearedOffersJoinInsteadOfStaleResume() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = target.cacheDir.resolve("entry-return-${UUID.randomUUID()}").apply { mkdirs() }
        val name = "entry-return-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getFilesDir() = folder
            override fun getNoBackupFilesDir() = folder
        }
        val store = PreferencesOnlineSeatStore(
            target.getSharedPreferences(name, Context.MODE_PRIVATE),
            target.dataDir.resolve("shared_prefs/$name.xml")
        )
        val seat = OnlineSeat("https://example.test", "old-game", "seat")
        try {
            store.save(seat)
            val entry = OnlineEntryViewModel(context, store, Dispatchers.IO)
            val gameEntry = OnlineEntryViewModel(context, store, Dispatchers.IO)
            rule.setContent {
                CuteTheme {
                    CuteNavigation(
                        local = { Text("Local board") },
                        online = { resume, up -> OnlineEntryRoute(resume, entry, up) },
                        game = {
                            Button(onClick = { gameEntry.removeConfirmedSeat(seat) }) {
                                Text("Clear removed seat")
                            }
                        }
                    )
                }
            }
            rule.onNodeWithText("Online play").performClick()
            rule.waitUntil(5000) { entry.uiState.value is OnlineEntryState.Ready }
            rule.onNodeWithText("Resume online game").performClick()
            rule.waitUntil(5000) { gameEntry.uiState.value is OnlineEntryState.Ready }
            rule.onNodeWithText("Clear removed seat").performClick()
            rule.waitUntil(5000) { gameEntry.uiState.value == OnlineEntryState.NoSeat }
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.waitUntil(5000) {
                rule.onAllNodes(androidx.compose.ui.test.hasText("Join game"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Resume online game").assertDoesNotExist()
        } finally {
            target.deleteSharedPreferences(name)
            folder.deleteRecursively()
        }
    }

    @Test
    fun invalidInviteIsExplainedWhenTheScreenOpensAfterRetry() {
        rule.setContent { CuteTheme { OnlineEntryScreen(OnlineEntryState.InvalidInvite, {}, {}) } }
        rule.onNodeWithText("This invite can’t be used. Ask for a new one.").assertExists()
        rule.onNodeWithText("Join game").assertExists()
    }

    @Test
    fun inviteIsNotClaimedUntilJoinIsTapped() {
        var submitted: String? = null
        rule.setContent {
            CuteTheme { OnlineEntryScreen(OnlineEntryState.NoSeat, {}, {}, { submitted = it }) }
        }
        rule.onNodeWithText("Join game").performClick()
        rule.onNodeWithText("Invite").performTextInput("private-invite")
        rule.runOnIdle { org.junit.Assert.assertNull(submitted) }
        rule.onNodeWithText("Join").performClick()
        rule.runOnIdle { org.junit.Assert.assertEquals("private-invite", submitted) }
    }

    @Test
    fun failedConnectionRetainsSamePendingClaimAcrossReopen() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = target.cacheDir.resolve("join-${UUID.randomUUID()}").apply { mkdirs() }
        val name = "join-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getFilesDir() = folder
            override fun getNoBackupFilesDir() = folder
        }
        try {
            folder.resolve(
                "online-endpoint.json"
            ).writeText("""{"baseUrl":"https://127.0.0.1:1"}""")
            val store = PreferencesOnlineSeatStore(
                target.getSharedPreferences(name, Context.MODE_PRIVATE),
                target.dataDir.resolve("shared_prefs/$name.xml")
            )
            val model = OnlineEntryViewModel(context, store, Dispatchers.IO)
            rule.setContent {
                val state by model.uiState.collectAsStateWithLifecycle()
                CuteTheme { OnlineEntryScreen(state, {}, model::retry, model::join) }
            }
            rule.waitUntil(5000) {
                rule.onAllNodes(
                    androidx.compose.ui.test.hasText("Join game")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Join game").performClick()
            rule.onNodeWithText("Invite").performTextInput("invite")
            rule.onNodeWithText("Join").performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(
                    androidx.compose.ui.test.hasText("Retry")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            val pending = SecurePendingJoinStore(
                folder.resolve("pending-join"),
                "cute-pending-join"
            ).load()!!
            org.junit.Assert.assertEquals("invite", pending.invite)
            val reopened = OnlineEntryViewModel(context, store, Dispatchers.IO)
            rule.waitUntil(10000) { reopened.uiState.value == OnlineEntryState.PendingJoin }
            rule.runOnUiThread { reopened.retry() }
            rule.waitUntil(10000) { reopened.uiState.value == OnlineEntryState.JoinDisconnected }
            org.junit.Assert.assertEquals(
                pending,
                SecurePendingJoinStore(folder.resolve("pending-join"), "cute-pending-join").load()
            )
        } finally {
            target.deleteSharedPreferences(name)
            folder.deleteRecursively()
        }
    }

    @Test
    fun failedRecoveryPreservesBothPendingClaimAndPreviouslySavedSeat() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = target.cacheDir.resolve("join-${UUID.randomUUID()}").apply { mkdirs() }
        val name = "join-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getFilesDir() = folder
            override fun getNoBackupFilesDir() = folder
        }
        try {
            val pending = PendingJoin("https://127.0.0.1:1", "invite", "candidate")
            val pendingStore =
                SecurePendingJoinStore(folder.resolve("pending-join"), "cute-pending-join")
            pendingStore.save(pending)
            val store = PreferencesOnlineSeatStore(
                target.getSharedPreferences(name, Context.MODE_PRIVATE),
                target.dataDir.resolve("shared_prefs/$name.xml")
            )
            val seat = OnlineSeat(pending.baseUrl, "old-game", pending.credential)
            store.save(seat)
            val model = OnlineEntryViewModel(context, store, Dispatchers.IO)
            rule.setContent {
                val state by model.uiState.collectAsStateWithLifecycle()
                CuteTheme { OnlineEntryScreen(state, {}, model::retry, model::join) }
            }
            rule.waitUntil(10000) { model.uiState.value == OnlineEntryState.PendingJoin }
            rule.onNodeWithText("Resume online game").performClick()
            rule.waitUntil(10000) { model.uiState.value == OnlineEntryState.JoinDisconnected }
            assertTrue(pending == pendingStore.load())
            assertTrue(seat == store.load())
            rule.runOnUiThread { model.retry() }
            rule.waitUntil(10000) { model.uiState.value == OnlineEntryState.JoinDisconnected }
            assertTrue(pending == pendingStore.load())
            assertTrue(seat == store.load())
        } finally {
            target.deleteSharedPreferences(name)
            folder.deleteRecursively()
        }
    }

    @Test
    fun privateDebugProvisioningMakesASeatAvailableForResume() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = target.cacheDir.resolve("online-entry-${UUID.randomUUID()}").apply { mkdirs() }
        val name = "online-entry-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getFilesDir() = folder
        }
        try {
            folder.resolve("online-seat.json").writeText(
                """{"baseUrl":"https://example.test","gameId":"game-example","credential":"test-seat"}"""
            )
            val store =
                PreferencesOnlineSeatStore(
                    target.getSharedPreferences(name, Context.MODE_PRIVATE),
                    target.dataDir.resolve("shared_prefs/$name.xml")
                )
            val model = OnlineEntryViewModel(context, store, Dispatchers.IO)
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
            org.junit.Assert.assertEquals("game-example", store.load()?.gameId)
        } finally {
            target.deleteSharedPreferences(name)
            folder.deleteRecursively()
        }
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
