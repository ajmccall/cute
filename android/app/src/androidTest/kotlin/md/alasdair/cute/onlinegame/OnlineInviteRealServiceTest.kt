package md.alasdair.cute.onlinegame

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import md.alasdair.cute.CuteNavigation
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.data.FileGameRepository
import md.alasdair.cute.localgame.data.GameRecord
import md.alasdair.cute.localgame.data.MatchScore
import md.alasdair.cute.onlinegame.data.OnlineEndpointFile
import md.alasdair.cute.onlinegame.data.OnlineStoreModule
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnlineInviteRealServiceTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun candidateCredential(): String = android.util.Base64.encodeToString(
        ByteArray(32).also { java.security.SecureRandom().nextBytes(it) },
        android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or
            android.util.Base64.NO_PADDING
    )

    @Test
    fun homePendingJoinWaitsForResumeBeforeClaimingReachableInvite() {
        pendingJoinWaitsForResume(committed = false)
    }

    @Test
    fun homeCommittedPendingJoinWaitsForResumeThenRecoversOriginalSeat() {
        pendingJoinWaitsForResume(committed = true)
    }

    /** A Pending join store of the test's own, under the app's key. */
    private fun pendingJoinStore(folder: java.io.File) = SecurePendingJoinStore(
        folder.resolve("pending-join"),
        OnlineStoreModule.PENDING_JOIN_KEY
    )

    private fun pendingJoinWaitsForResume(committed: Boolean) {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realInvite") == "true")
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val input = target.filesDir.resolve("invite-test.json")
        val config = JSONObject(input.readText())
        check(input.delete())
        val folder = target.cacheDir.resolve("home-join-${UUID.randomUUID()}").apply { mkdirs() }
        val name = "home-join-${UUID.randomUUID()}"
        val pending = PendingJoin(
            config.getString("baseUrl"),
            config.getString("invite"),
            candidateCredential()
        )
        val pendingStore = pendingJoinStore(folder)
        val store = PreferencesOnlineSeatStore(
            target.getSharedPreferences(name, Context.MODE_PRIVATE),
            target.dataDir.resolve("shared_prefs/$name.xml")
        )
        val repository = onlineSeatRepository(store, pendingStore, HttpsServiceTransport())
        val client = OnlineServiceClient(pending.baseUrl)
        val id = config.getString("gameId")
        val white = config.getString("white")
        fun await(text: String) = rule.waitUntil(10_000) {
            rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
        try {
            pendingStore.save(pending)
            if (committed) {
                assertTrue(
                    client.join(pending.invite, pending.credential) is ServiceReply.Game
                )
            }
            rule.setContent {
                CuteTheme {
                    CuteNavigation(
                        local = {},
                        online = { resume, up ->
                            val entry = remember { OnlineEntryViewModel(repository) }
                            OnlineEntryRoute(resume, entry, up)
                        },
                        game = {
                            val game = remember {
                                OnlineGameViewModel(
                                    requireNotNull(store.load()).gameId,
                                    repository
                                )
                            }
                            OnlineGameScreen(game)
                        }
                    )
                }
            }
            repeat(2) {
                rule.onNodeWithText("Online play").performClick()
                rule.waitUntil(10_000) {
                    rule.onAllNodes(
                        hasText("Resume online game")
                    ).fetchSemanticsNodes().isNotEmpty() ||
                        rule.onAllNodes(hasText("White to move")).fetchSemanticsNodes().isNotEmpty()
                }
                rule.onNodeWithText("Resume online game").assertExists()
                rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
                rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
                rule.onNodeWithText("Resume online game").assertExists()
                rule.onNodeWithText("Invite").assertDoesNotExist()
                rule.onNodeWithText("White to move").assertDoesNotExist()
                assertEquals(pending, pendingStore.load())
                assertEquals(null, store.load())
                val before = client.getGame(id, white) as ServiceReply.Game
                assertEquals(
                    if (committed) Snapshot.State.Playing else Snapshot.State.Waiting,
                    before.game.state
                )
                assertEquals(if (committed) 1L else 0L, before.game.revision)
                rule.onNodeWithText("Up").assertDoesNotExist()
                if (it == 0) rule.onNodeWithContentDescription("Navigate up").performClick()
            }
            rule.onNodeWithText("Resume online game").performClick()
            await("White to move")
            rule.onNodeWithText("Invite").assertDoesNotExist()
            assertEquals(OnlineSeat(pending.baseUrl, id, pending.credential), store.load())
            assertEquals(null, pendingStore.load())
            assertEquals(1L, (client.getGame(id, white) as ServiceReply.Game).game.revision)
            assertEquals(
                1L,
                (client.join(pending.invite, pending.credential) as ServiceReply.Game).game.revision
            )
            assertEquals(
                ServiceReply.Error(403, "inviteUnavailable"),
                client.join(pending.invite, candidateCredential())
            )
        } finally {
            target.deleteSharedPreferences(name)
            folder.deleteRecursively()
        }
    }

    @Test
    fun advancedServiceClockRejectsUnclaimedExpiredInvite() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realInviteRestart") == "true")
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val input = target.filesDir.resolve("restart-test.json")
        val config = JSONObject(input.readText())
        check(input.delete())
        assertTrue(config.getLong("advancedNow") > config.getLong("expires"))
        val client = OnlineServiceClient(config.getString("baseUrl"))
        assertEquals(
            ServiceReply.Error(403, "inviteUnavailable"),
            client.join(config.getString("invite"), candidateCredential())
        )
        assertEquals(
            Snapshot.State.Waiting,
            (
                client.getGame(
                    config.getString("gameId"),
                    config.getString("white")
                ) as ServiceReply.Game
                ).game.state
        )
    }

    @Test
    fun restartStageOneCommitWithoutDeliveringReply() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realInviteRestart") == "true")
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val input = target.filesDir.resolve("restart-test.json")
        val config = JSONObject(input.readText())
        check(input.delete())
        val folder = target.noBackupFilesDir.resolve("restart-evidence")
        check(!folder.exists() && folder.mkdir())
        val pending = PendingJoin(
            config.getString("baseUrl"),
            config.getString("invite"),
            candidateCredential()
        )
        pendingJoinStore(folder).save(pending)
        val reply = OnlineServiceClient(pending.baseUrl).join(pending.invite, pending.credential)
        assertTrue(reply is ServiceReply.Game && reply.game.revision == 1L)
        // The test intentionally leaves the pending record and does not deliver the reply to UI.
    }

    @Test
    fun removedPendingJoinExplainsResetAndAllowsFreshJoin() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realInviteRestart") == "true")
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val input = target.filesDir.resolve("restart-test.json")
        val config = JSONObject(input.readText())
        check(input.delete())
        val folder = target.noBackupFilesDir.resolve("restart-evidence")
        val name = "restart-evidence"
        val file = target.dataDir.resolve("shared_prefs/$name.xml")
        check(!file.exists())
        try {
            val pendingStore = pendingJoinStore(folder)
            val pending = pendingStore.load()!!
            val store =
                PreferencesOnlineSeatStore(
                    target.getSharedPreferences(name, Context.MODE_PRIVATE),
                    file
                )
            // Optionally model a crash after saving the seat but before pending cleanup.
            if (InstrumentationRegistry.getArguments().getString("cachedSeat") == "true") {
                store.save(
                    OnlineSeat(pending.baseUrl, config.getString("oldGameId"), pending.credential)
                )
            }
            folder.resolve(
                "online-endpoint.json"
            ).writeText(JSONObject().put("baseUrl", pending.baseUrl).toString())
            val model = OnlineEntryViewModel(
                onlineSeatRepository(
                    store,
                    pendingStore,
                    HttpsServiceTransport(),
                    OnlineEndpointFile(folder.resolve("online-endpoint.json"))
                )
            )
            rule.setContent {
                val state by model.uiState.collectAsStateWithLifecycle()
                CuteTheme { OnlineEntryScreen(state, {}, model::retry, model::matchmake) }
            }
            rule.waitUntil(10_000) {
                rule.onAllNodes(hasText("Resume online game")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Resume online game").performClick()
            rule.waitUntil(10_000) {
                rule.onAllNodes(
                    hasText("This game is no longer available.")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(pending, pendingJoinStore(folder).load())
            rule.onNodeWithText("Join game").performClick()
            rule.waitUntil(10_000) {
                rule.onAllNodes(hasText("Invite")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Invite").performTextInput(config.getString("invite"))
            rule.onNodeWithText("Join").performClick()
            rule.waitUntil(10_000) { model.uiState.value is OnlineEntryState.Joined }
            val seat = store.load()!!
            assertEquals(config.getString("gameId"), seat.gameId)
            assertTrue(seat.credential != pending.credential)
            assertEquals(
                Side.Black,
                (
                    OnlineServiceClient(
                        pending.baseUrl
                    ).getGame(seat.gameId, seat.credential) as ServiceReply.Game
                    ).seat
            )
        } finally {
            target.deleteSharedPreferences(name)
            folder.deleteRecursively()
        }
    }

    @Test
    fun restartStageTwoReopenAfterExpiry() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realInviteRestart") == "true")
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val input = target.filesDir.resolve("restart-test.json")
        val config = JSONObject(input.readText())
        check(input.delete())
        assertTrue(config.getLong("advancedNow") > config.getLong("expires"))
        val folder = target.noBackupFilesDir.resolve("restart-evidence")
        val name = "restart-evidence"
        val file = target.dataDir.resolve("shared_prefs/$name.xml")
        check(!file.exists())
        try {
            val pendingStore = pendingJoinStore(folder)
            val pending = pendingStore.load()!!
            val client = OnlineServiceClient(pending.baseUrl)
            val store = PreferencesOnlineSeatStore(
                target.getSharedPreferences(name, Context.MODE_PRIVATE),
                file
            )
            val reopened = OnlineEntryViewModel(
                onlineSeatRepository(store, pendingStore, HttpsServiceTransport())
            )
            resumePending(reopened)
            rule.waitUntil(10_000) { reopened.uiState.value is OnlineEntryState.Joined }
            assertEquals(pending.credential, store.load()!!.credential)
            val white = client.getGame(
                config.getString("gameId"),
                config.getString("white")
            ) as ServiceReply.Game
            assertEquals(1L, white.game.revision)
            assertEquals(
                ServiceReply.Error(403, "inviteUnavailable"),
                client.join(pending.invite, candidateCredential())
            )
            assertEquals(null, pendingJoinStore(folder).load())
        } finally {
            target.deleteSharedPreferences(name)
            folder.deleteRecursively()
        }
    }

    private fun resumePending(model: OnlineEntryViewModel) {
        rule.setContent {
            val state by model.uiState.collectAsStateWithLifecycle()
            CuteTheme { OnlineEntryScreen(state, {}, model::retry, model::matchmake) }
        }
        rule.waitUntil(10_000) {
            rule.onAllNodes(hasText("Resume online game")).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Resume online game").performClick()
    }

    @Test
    fun pendingRecordFailureDoesNotSubmitClaim() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realInvite") == "true")
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val input = target.filesDir.resolve("invite-test.json")
        val config = JSONObject(input.readText())
        check(input.delete())
        val base = config.getString("baseUrl")
        val id = config.getString("gameId")
        val white = config.getString("white")
        val invite = config.getString("invite")
        val folder = target.cacheDir.resolve("invite-${UUID.randomUUID()}").apply { mkdirs() }
        val name = "invite-${UUID.randomUUID()}"
        try {
            folder.resolve(
                "online-endpoint.json"
            ).writeText(JSONObject().put("baseUrl", base).toString())
            val store = PreferencesOnlineSeatStore(
                target.getSharedPreferences(name, Context.MODE_PRIVATE),
                target.dataDir.resolve("shared_prefs/$name.xml")
            )
            val model = OnlineEntryViewModel(
                onlineSeatRepository(
                    store,
                    pendingJoinStore(folder),
                    HttpsServiceTransport(),
                    OnlineEndpointFile(folder.resolve("online-endpoint.json"))
                )
            )
            rule.setContent {
                val state by model.uiState.collectAsStateWithLifecycle()
                CuteTheme { OnlineEntryScreen(state, {}, model::retry, model::matchmake) }
            }
            rule.waitUntil(5000) {
                rule.onAllNodes(hasText("Join game")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Join game").performClick()
            rule.onNodeWithText("Invite").performTextInput(invite)
            folder.resolve("pending-join").mkdir()
            rule.onNodeWithText("Join").performClick()
            rule.waitUntil(5000) { model.uiState.value == OnlineEntryState.Unreadable }
            assertEquals(
                Snapshot.State.Waiting,
                (OnlineServiceClient(base).getGame(id, white) as ServiceReply.Game).game.state
            )
        } finally {
            target.deleteSharedPreferences(name)
            folder.deleteRecursively()
        }
    }

    @Test
    fun committedJoinWithLostReplyIsRecoveredAfterReopen() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realInvite") == "true")
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val input = target.filesDir.resolve("invite-test.json")
        val config = JSONObject(input.readText())
        check(input.delete())
        val base = config.getString("baseUrl")
        val id = config.getString("gameId")
        val white = config.getString("white")
        val invite = config.getString("invite")
        val credential = candidateCredential()
        val folder = target.cacheDir.resolve("invite-${UUID.randomUUID()}").apply { mkdirs() }
        val name = "invite-${UUID.randomUUID()}"
        try {
            val pending = PendingJoin(base, invite, credential)
            val pendingStore = pendingJoinStore(folder)
            pendingStore.save(pending)
            val client = OnlineServiceClient(base)
            assertEquals(
                Snapshot.State.Waiting,
                (client.getGame(id, white) as ServiceReply.Game).game.state
            )
            assertTrue(client.join(invite, credential) is ServiceReply.Game) // Reply lost to UI.
            val store = PreferencesOnlineSeatStore(
                target.getSharedPreferences(name, Context.MODE_PRIVATE),
                target.dataDir.resolve("shared_prefs/$name.xml")
            )
            val reopened = OnlineEntryViewModel(
                onlineSeatRepository(store, pendingStore, HttpsServiceTransport())
            )
            resumePending(reopened)
            rule.waitUntil(10000) { reopened.uiState.value is OnlineEntryState.Joined }
            assertEquals(credential, store.load()!!.credential)
            assertEquals(1L, (client.getGame(id, white) as ServiceReply.Game).game.revision)
            assertEquals(null, pendingJoinStore(folder).load())
        } finally {
            target.deleteSharedPreferences(name)
            folder.deleteRecursively()
        }
    }

    @Test
    fun pastedInviteStartsOneGameAndCannotBeClaimedTwice() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realInvite") == "true")
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val input = target.filesDir.resolve("invite-test.json")
        val config = JSONObject(input.readText())
        check(input.delete())
        val base = config.getString("baseUrl")
        val id = config.getString("gameId")
        val white = config.getString("white")
        val invite = config.getString("invite")
        val oldInvite = config.getString("oldInvite")
        val client = OnlineServiceClient(base)
        val localFile = target.filesDir.resolve(FileGameRepository.FILE_NAME)
        val endpoint = target.filesDir.resolve("online-endpoint.json")
        val pending = target.noBackupFilesDir.resolve(OnlineStoreModule.PENDING_JOIN_FILE)
        val name = OnlineStoreModule.PREFERENCES_NAME
        val preferenceFile = target.dataDir.resolve("shared_prefs/$name.xml")
        check(
            !localFile.exists() &&
                !endpoint.exists() &&
                !pending.exists() &&
                !preferenceFile.exists()
        )
        val expected = GameRecord.New.copy(
            cube = GameRecord.New.cube.copy(stake = 2),
            matchScore = MatchScore(5, 3)
        )
        try {
            runBlocking { FileGameRepository(localFile, Dispatchers.IO).save(expected) }
            endpoint.writeText(JSONObject().put("baseUrl", base).toString())
            val store = PreferencesOnlineSeatStore(
                target.getSharedPreferences(name, Context.MODE_PRIVATE),
                preferenceFile
            )
            val waiting = client.getGame(id, white) as ServiceReply.Game
            assertEquals(Snapshot.State.Waiting, waiting.game.state)
            val model = OnlineEntryViewModel(
                onlineSeatRepository(
                    store,
                    SecurePendingJoinStore(pending, OnlineStoreModule.PENDING_JOIN_KEY),
                    HttpsServiceTransport(),
                    OnlineEndpointFile(endpoint)
                )
            )
            rule.setContent {
                val state by model.uiState.collectAsStateWithLifecycle()
                CuteTheme { OnlineEntryScreen(state, {}, model::retry, model::matchmake) }
            }
            rule.waitUntil(5000) {
                rule.onAllNodes(hasText("Join game")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Join game").performClick()
            rule.onNodeWithText("Invite").performTextInput(oldInvite)
            assertEquals(
                Snapshot.State.Waiting,
                (client.getGame(id, white) as ServiceReply.Game).game.state
            )
            rule.onNodeWithText("Join").performClick()
            rule.waitUntil(10000) { model.uiState.value == OnlineEntryState.InvalidInvite }
            rule.onNodeWithText("This invite can’t be used. Ask for a new one.").assertExists()
            assertEquals(
                Snapshot.State.Waiting,
                (client.getGame(id, white) as ServiceReply.Game).game.state
            )
            rule.onNodeWithText("Invite").performTextClearance()
            rule.onNodeWithText("Invite").performTextInput(invite)
            rule.onNodeWithText("Join").performClick()
            rule.waitUntil(10000) { model.uiState.value is OnlineEntryState.Joined }
            val saved = store.load()!!
            val started = client.getGame(id, white) as ServiceReply.Game
            assertEquals(Snapshot.State.Playing, started.game.state)
            assertEquals(1L, started.game.revision)
            assertEquals(
                Side.Black,
                (client.getGame(id, saved.credential) as ServiceReply.Game).seat
            )
            val other = candidateCredential()
            assertEquals(ServiceReply.Error(403, "inviteUnavailable"), client.join(invite, other))
            assertEquals(ServiceReply.Error(401, "invalidCredential"), client.getGame(id, other))
            assertEquals(
                1L,
                (client.join(invite, saved.credential) as ServiceReply.Game).game.revision
            )
            assertEquals(
                expected,
                runBlocking {
                    FileGameRepository(localFile, Dispatchers.IO).load()
                }
            )
        } finally {
            target.deleteSharedPreferences(name)
            endpoint.delete()
            pending.delete()
            localFile.delete()
        }
    }
}
