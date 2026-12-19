package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import md.alasdair.cute.CuteNavigation
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.onlinegame.data.GoogleSignInResult
import md.alasdair.cute.onlinegame.data.OnlineStoreModule
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    private val signIns = SecurePlayerSignInStore(
        folder.resolve(OnlineStoreModule.SIGN_IN_FILE),
        "online-entry-sign-in-$name"
    )
    private val requests = SecurePendingRequestStore(
        folder.resolve(OnlineStoreModule.PENDING_REQUEST_FILE),
        "online-entry-request-$name"
    )
    private val actions = SecurePendingActionStore(
        folder.resolve(OnlineStoreModule.PENDING_ACTION_FILE),
        "online-entry-action-$name"
    )
    private val google = FakeGoogleSignIn()

    @After fun removeSavedData() {
        folder.deleteRecursively()
        cleanupKey("online-entry-sign-in-$name")
        cleanupKey("online-entry-request-$name")
        cleanupKey("online-entry-action-$name")
    }

    private fun cleanupKey(alias: String) {
        java.security.KeyStore.getInstance("AndroidKeyStore").apply {
            load(null)
            deleteEntry(alias)
        }
    }

    private fun repository(transport: ServiceTransport) = onlinePlayerRepository(
        signIns,
        requests,
        actions,
        transport,
        TestAddress,
        google
    )

    private fun fixture(name: String): String = JSONObject(
        InstrumentationRegistry.getInstrumentation().context.assets.open("$name.json")
            .bufferedReader().use { it.readText() }
    ).getJSONObject("response").toString()

    private fun screen(
        repository: md.alasdair.cute.onlinegame.data.OnlinePlayerRepository,
        transport: ServiceTransport
    ) {
        val entry = OnlineEntryViewModel(repository)
        rule.setContent {
            CuteTheme {
                CuteNavigation(
                    local = {},
                    online = { resume, chooseName, up ->
                        OnlineEntryRoute(resume, chooseName, entry, up)
                    },
                    name = { done ->
                        val model: OnlineNameViewModel = viewModel(
                            factory = object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                                    OnlineNameViewModel(repository) as T
                            }
                        )
                        OnlineNameRoute(done, model)
                    },
                    game = { _, _ -> androidx.compose.material3.Text("Game destination") }
                )
            }
        }
    }

    private fun await(text: String) = rule.waitUntil(10_000) {
        rule.onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun signedOutEntryOffersOnlyGoogleSignInAndCancellationReturnsToIt() {
        google.result = GoogleSignInResult.Cancelled
        screen(repository(Unreachable), Unreachable)
        rule.onNodeWithText("Online play").performClick()
        await("Sign in with Google")
        rule.onNodeWithText("Join match").assertDoesNotExist()
        rule.onNodeWithText("Resume online match").assertDoesNotExist()

        rule.onNodeWithText("Sign in with Google").performClick()

        await("Sign in with Google")
        rule.onNodeWithText("Signing in…").assertDoesNotExist()
        assertEquals(1, google.calls)
    }

    @Test
    fun googleFailureShowsTheFailureAndAllowsAnotherAttempt() {
        google.result = GoogleSignInResult.Failed
        screen(repository(Unreachable), Unreachable)
        rule.onNodeWithText("Online play").performClick()
        await("Sign in with Google")

        rule.onNodeWithText("Sign in with Google").performClick()

        await("Couldn’t sign in with Google. Try again.")
        rule.onNodeWithText("Sign in with Google").assertExists()
    }

    @Test
    fun firstSignInPrefillsSuggestionAndKeepsInputOnTakenAndInvalidNames() {
        google.result = GoogleSignInResult.SignedIn(googleIdToken())
        val transport = ServiceTransport { method, url, _, body ->
            when {
                method == "POST" && url.endsWith("/v1/sessions") ->
                    HttpResponse(200, fixture("session-created"))
                method == "PUT" && url.endsWith("/v1/me/name") ->
                    when (JSONObject(body!!).getString("name")) {
                        "GRACE" -> HttpResponse(409, """{"error":"nameTaken"}""")
                        "Ada 😀" -> HttpResponse(422, """{"error":"invalidName"}""")
                        else -> HttpResponse(200, """{"player":{"name":"Ada"},"game":null}""")
                    }
                method == "GET" && url.endsWith("/v1/me/game") ->
                    HttpResponse(200, """{"game":null}""")
                else -> HttpResponse(500, "{}")
            }
        }
        screen(repository(transport), transport)
        rule.onNodeWithText("Online play").performClick()
        await("Sign in with Google")

        rule.onNodeWithText("Sign in with Google").performClick()

        await("Choose your name")
        rule.onNodeWithText(
            "Use 1–20 characters, including at least one letter or number. " +
                "Spaces, hyphens, apostrophes and full stops are allowed."
        ).assertExists()
        val textField = rule.onNode(hasSetTextAction())
        textField.assertTextContains("Ada")
        textField.performTextClearance()
        textField.performTextInput("GRACE")
        rule.onNodeWithText("Save name").performClick()
        await("That name is taken.")
        textField.assertTextContains("GRACE")

        textField.performTextClearance()
        textField.performTextInput("Ada 😀")
        rule.onNodeWithText("Save name").performClick()
        await("Enter a name that follows the rules.")
        textField.assertTextContains("Ada 😀")
    }

    @Test
    fun freshInstallSignInOfAnExistingNamedPlayerOpensResumeForItsGame() {
        google.result = GoogleSignInResult.SignedIn(googleIdToken())
        val transport = ServiceTransport { method, url, _, _ ->
            when {
                method == "POST" && url.endsWith("/v1/sessions") -> HttpResponse(
                    200,
                    JSONObject()
                        .put("playerToken", "player-token")
                        .put("player", JSONObject().put("name", "Ada"))
                        .put("suggestedName", JSONObject.NULL)
                        .put("game", JSONObject.NULL)
                        .toString()
                )
                method == "GET" && url.endsWith("/v1/me/game") ->
                    HttpResponse(200, fixture("lookup-playing"))
                else -> HttpResponse(500, "{}")
            }
        }
        screen(repository(transport), transport)
        rule.onNodeWithText("Online play").performClick()
        await("Sign in with Google")

        rule.onNodeWithText("Sign in with Google").performClick()

        await("Resume online match")
        rule.onNodeWithText("Sign in with Google").assertDoesNotExist()
        assertEquals("player-token", signIns.load()?.playerToken)
    }

    @Test
    fun exchangeOutageKeepsTheIdTokenForRetryAndNeverOffersJoin() {
        google.result = GoogleSignInResult.SignedIn(googleIdToken())
        var fail = true
        var calls = 0
        val transport = ServiceTransport { method, url, _, _ ->
            when {
                method == "POST" && url.endsWith("/v1/sessions") -> {
                    calls++
                    if (fail) throw java.io.IOException("offline")
                    HttpResponse(200, fixture("session-created"))
                }
                else -> HttpResponse(200, """{"game":null}""")
            }
        }
        screen(repository(transport), transport)
        rule.onNodeWithText("Online play").performClick()
        await("Sign in with Google")

        rule.onNodeWithText("Sign in with Google").performClick()

        await("Couldn’t reach the online game service.")
        rule.onNodeWithText("Join match").assertDoesNotExist()
        rule.onNodeWithText("Resume online match").assertDoesNotExist()
        assertNull(signIns.load())

        fail = false
        rule.onNodeWithText("Retry").performClick()

        await("Choose your name")
        assertEquals(2, calls)
    }

    @Test
    fun acceptedNameReturnsToOnlinePlayWithJoinGameAndSignOut() {
        google.result = GoogleSignInResult.SignedIn(googleIdToken())
        val transport = ServiceTransport { method, url, _, _ ->
            when {
                url.endsWith("/v1/sessions") -> HttpResponse(200, fixture("session-created"))
                url.endsWith("/v1/me/name") ->
                    HttpResponse(200, """{"player":{"name":"Ada"},"game":null}""")
                url.endsWith("/v1/me/game") -> HttpResponse(200, """{"game":null}""")
                else -> HttpResponse(500, "{}")
            }
        }
        screen(repository(transport), transport)
        rule.onNodeWithText("Online play").performClick()
        await("Sign in with Google")
        rule.onNodeWithText("Sign in with Google").performClick()
        await("Choose your name")

        rule.onNodeWithText("Save name").performClick()

        await("Join match")
        rule.onNodeWithText("Change name").assertExists()
        rule.onNodeWithText("Sign out").assertExists()
        rule.onNodeWithText("Sign in with Google").assertDoesNotExist()
        assertEquals("Ada", signIns.load()?.name)
    }

    @Test
    fun backingOutOfFirstTimeNameChoiceReturnsToSignedOutEntry() {
        google.result = GoogleSignInResult.SignedIn(googleIdToken())
        val transport = ServiceTransport { _, url, _, _ ->
            if (url.endsWith("/v1/sessions")) {
                HttpResponse(200, fixture("session-created"))
            } else {
                HttpResponse(200, """{"game":null}""")
            }
        }
        screen(repository(transport), transport)
        rule.onNodeWithText("Online play").performClick()
        await("Sign in with Google")
        rule.onNodeWithText("Sign in with Google").performClick()
        await("Choose your name")

        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

        await("Sign in with Google")
        rule.onNodeWithText("Join match").assertDoesNotExist()
        rule.onNodeWithText("Resume online match").assertDoesNotExist()
        rule.waitUntil(5_000) { runCatching { signIns.load() }.getOrNull() == null }
    }

    @Test
    fun savedValidSignInReopensWithoutGooglePromptAndShowsResume() {
        signIns.save(signedInPlayer())
        val transport = ServiceTransport { method, url, _, _ ->
            if (method == "GET" && url.endsWith("/v1/me/game")) {
                HttpResponse(200, fixture("lookup-playing"))
            } else {
                HttpResponse(500, "{}")
            }
        }
        screen(repository(transport), transport)
        rule.onNodeWithText("Online play").performClick()

        await("Resume online match")
        rule.onNodeWithText("Sign in with Google").assertDoesNotExist()
        assertEquals(0, google.calls)
    }

    @Test
    fun changeNameIsPrefilledAndKeepsInputOnRejection() {
        signIns.save(signedInPlayer(name = "Ada"))
        val transport = ServiceTransport { method, url, _, _ ->
            when {
                method == "GET" && url.endsWith("/v1/me/game") ->
                    HttpResponse(200, fixture("lookup-playing"))
                method == "PUT" && url.endsWith("/v1/me/name") ->
                    HttpResponse(409, """{"error":"nameTaken"}""")
                else -> HttpResponse(500, "{}")
            }
        }
        screen(repository(transport), transport)
        rule.onNodeWithText("Online play").performClick()
        await("Resume online match")

        rule.onNodeWithText("Change name").performClick()
        await("Save name")
        val textField = rule.onNode(hasSetTextAction())
        textField.assertTextContains("Ada")
        textField.performTextClearance()
        textField.performTextInput("Grace")
        rule.onNodeWithText("Save name").performClick()
        await("That name is taken.")
        textField.assertTextContains("Grace")
    }

    @Test
    fun signOutClearsTheSignInEvenWhenTheServiceIsUnreachable() {
        signIns.save(signedInPlayer())
        screen(repository(Unreachable), Unreachable)
        rule.onNodeWithText("Online play").performClick()

        await("Couldn’t reach the online game service.")
        rule.onNodeWithText("Sign out").performClick()

        await("Sign in with Google")
        assertNull(signIns.load())
        rule.onNodeWithText("Resume online match").assertDoesNotExist()
    }

    @Test
    fun confirmedInvalidSavedSignInShowsTheSignedOutMessageAndHidesGame() {
        signIns.save(signedInPlayer())
        val transport = ServiceTransport { _, _, _, _ ->
            HttpResponse(401, """{"error":"invalidCredential"}""")
        }
        screen(repository(transport), transport)
        rule.onNodeWithText("Online play").performClick()

        await("You’ve been signed out. Sign in again to continue.")
        rule.onNodeWithText("Sign in with Google").assertExists()
        rule.onNodeWithText("Join match").assertDoesNotExist()
        assertNull(signIns.load())
    }

    @Test
    fun outageOffersRetryAndNeverOffersJoinBeforeConfirmation() {
        signIns.save(signedInPlayer())
        var fail = true
        val transport = ServiceTransport { _, url, _, _ ->
            if (fail) throw java.io.IOException("offline")
            if (url.endsWith("/v1/me/game")) {
                HttpResponse(200, """{"game":null}""")
            } else {
                HttpResponse(500, "{}")
            }
        }
        screen(repository(transport), transport)
        rule.onNodeWithText("Online play").performClick()
        await("Couldn’t reach the online game service.")
        rule.onNodeWithText("Join match").assertDoesNotExist()
        rule.onNodeWithText("Sign in with Google").assertDoesNotExist()

        fail = false
        rule.onNodeWithText("Retry").performClick()

        await("Join match")
        assertTrue(signIns.load() != null)
    }

    @Test
    fun confirmedExpiredWaitIsExplainedAndJoinStartsMatchmaking() {
        signIns.save(signedInPlayer())
        val joinId = UUID.fromString("00000000-0000-4000-8000-000000000001").toString()
        val transport = ServiceTransport { method, url, _, _ ->
            when {
                method == "GET" && url.endsWith("/v1/me/game") ->
                    HttpResponse(410, """{"error":"gameExpired"}""")
                method == "POST" && url.endsWith("/v1/me/joins") ->
                    HttpResponse(200, fixture("join-waiting").replace(FIXTURE_GAME_ID, "game-new"))
                else -> HttpResponse(500, "{}")
            }
        }
        val repository = repository(transport)
        screen(repository, transport)
        rule.onNodeWithText("Online play").performClick()

        await("Your waiting game expired.")
        rule.onNodeWithText("Join match").performClick()
        await("Game destination")

        val status = repository.status.value as
            md.alasdair.cute.onlinegame.data.OnlineStatus.SignedIn
        assertEquals(
            "game-new",
            (status.game as md.alasdair.cute.onlinegame.data.SignedInGame.Active).snapshot.id
        )
        assertTrue(joinId.isNotBlank())
    }

    @Test
    fun confirmedRemovalIsExplainedAndAllowsAFreshJoin() {
        signIns.save(signedInPlayer())
        val transport = ServiceTransport { method, url, _, _ ->
            if (method == "GET" && url.endsWith("/v1/me/game")) {
                HttpResponse(410, """{"error":"gameRemoved"}""")
            } else {
                HttpResponse(500, "{}")
            }
        }
        screen(repository(transport), transport)
        rule.onNodeWithText("Online play").performClick()

        await("This match is no longer available.")
        rule.onNodeWithText("Join match").assertExists()
    }

    @Test
    fun unconfirmedCancellationNeverClaimsSuccessAndRetriesTheSameRequest() {
        signIns.save(signedInPlayer())
        val cancelId = UUID.fromString("00000000-0000-4000-8000-000000000004").toString()
        requests.save(
            PendingRequest(
                TEST_PLAYER_KEY,
                "https://example.test",
                PendingRequestKind.Cancel,
                cancelId
            )
        )
        val sentIds = java.util.Collections.synchronizedList(mutableListOf<String>())
        var attempts = 0
        val transport = ServiceTransport { method, url, _, body ->
            when {
                method == "GET" && url.endsWith("/v1/me/game") ->
                    HttpResponse(200, fixture("lookup-waiting"))
                method == "POST" && url.endsWith("/v1/me/cancel-waiting") -> {
                    sentIds += JSONObject(body!!).getString("cancelId")
                    attempts++
                    if (attempts == 1) {
                        throw java.io.IOException("reply lost")
                    }
                    HttpResponse(200, """{"outcome":"cancelled"}""")
                }
                else -> HttpResponse(500, "{}")
            }
        }
        screen(repository(transport), transport)
        rule.onNodeWithText("Online play").performClick()

        await("Cancellation is unconfirmed.")
        rule.onNodeWithText("Your waiting game was cancelled.").assertDoesNotExist()
        rule.onNodeWithText("Retry").performClick()

        rule.waitUntil(10_000) {
            attempts == 1 &&
                rule.onAllNodes(androidx.compose.ui.test.hasText("Retry"))
                    .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Your waiting game was cancelled.").assertDoesNotExist()
        rule.onNodeWithText("Retry").performClick()

        await("Your waiting game was cancelled.")
        rule.onNodeWithText("Join match").assertExists()
        assertEquals(listOf(cancelId, cancelId), sentIds)
        assertNull(requests.load())
    }
}
