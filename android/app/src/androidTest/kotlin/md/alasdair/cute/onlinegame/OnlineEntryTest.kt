package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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

    /** A waiting join reply at [target] for [gameId]. */
    private fun waitingJoin(target: Int, gameId: String): String =
        JSONObject(fixture("join-waiting")).also {
            it.getJSONObject("game").put("id", gameId).getJSONObject("match").put("target", target)
        }.toString()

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
        rule.onNodeWithText("Play").assertDoesNotExist()
        rule.onNodeWithText("Resume online match").assertDoesNotExist()
        rule.onNodeWithContentDescription("First to").assertDoesNotExist()
        rule.onNodeWithText("15 points").assertDoesNotExist()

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
        rule.onNodeWithText("Play").assertDoesNotExist()
        rule.onNodeWithText("Resume online match").assertDoesNotExist()
        rule.onNodeWithContentDescription("First to").assertDoesNotExist()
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

        await("Play")
        rule.onNodeWithText("Change name").assertExists()
        rule.onNodeWithText("Sign out").assertExists()
        rule.onNodeWithText("Sign in with Google").assertDoesNotExist()
        rule.onNodeWithContentDescription("First to").assertIsDisplayed()
        rule.onNodeWithText("15 points").assertIsSelected()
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
        rule.onNodeWithText("Play").assertDoesNotExist()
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
        rule.onNodeWithText("Play").assertDoesNotExist()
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
        rule.onNodeWithText("Play").assertDoesNotExist()
        rule.onNodeWithText("Sign in with Google").assertDoesNotExist()

        fail = false
        rule.onNodeWithText("Retry").performClick()

        await("Play")
        rule.onNodeWithText("15 points").assertIsSelected()
        assertTrue(signIns.load() != null)
    }

    @Test
    fun targetChoiceDefaultsTo15OffersAllFourInOrderAndOnlyPlaySubmits() {
        signIns.save(signedInPlayer())
        val joinBodies = java.util.Collections.synchronizedList(mutableListOf<JSONObject>())
        val transport = ServiceTransport { method, url, _, body ->
            when {
                method == "GET" && url.endsWith("/v1/me/game") ->
                    HttpResponse(200, """{"game":null}""")
                method == "POST" && url.endsWith("/v1/me/joins") -> {
                    val sent = JSONObject(body!!)
                    val saved = requests.load()
                    assertEquals(saved?.requestId, sent.getString("joinId"))
                    assertEquals(OnlineTarget.Three, saved?.target)
                    joinBodies += sent
                    HttpResponse(200, waitingJoin(3, "game-three"))
                }
                else -> HttpResponse(500, "{}")
            }
        }
        val repository = repository(transport)
        screen(repository, transport)
        rule.onNodeWithText("Online play").performClick()
        await("Play")

        rule.onNodeWithContentDescription("First to").assertIsDisplayed()
        val options = listOf("15 points", "7 points", "3 points", "1 point")
        val tops = options.map {
            rule.onNodeWithText(it).assertIsDisplayed().getBoundsInRoot().top
        }
        assertEquals("options in 15, 7, 3, 1 order", tops.sorted(), tops)
        rule.onNodeWithText("15 points").assertIsSelected()
        for (other in options.drop(1)) rule.onNodeWithText(other).assertIsNotSelected()

        rule.onNodeWithText("7 points").performClick()
        rule.onNodeWithText("7 points").assertIsSelected()
        rule.onNodeWithText("15 points").assertIsNotSelected()
        rule.onNodeWithText("3 points").performClick()
        rule.runOnIdle { assertTrue("selection alone submits nothing", joinBodies.isEmpty()) }

        rule.onNodeWithText("Play").performClick()
        await("Game destination")

        assertEquals(1, joinBodies.size)
        assertEquals(3, joinBodies.single().getInt("target"))
        assertNull(requests.load())
        val active = (
            repository.status.value as
                md.alasdair.cute.onlinegame.data.OnlineStatus.SignedIn
            )
            .game as md.alasdair.cute.onlinegame.data.SignedInGame.Active
        assertEquals("game-three", active.snapshot.id)
        assertEquals(3, active.snapshot.match.target)
    }

    @Test
    fun aPendingJoinReopenedOffersResumeAndReplaysItsSavedTargetIgnoringTheSelection() {
        signIns.save(signedInPlayer())
        val joinId = UUID.fromString("00000000-0000-4000-8000-000000000005").toString()
        requests.save(
            PendingRequest(
                TEST_PLAYER_KEY,
                "https://example.test",
                PendingRequestKind.Join,
                joinId,
                OnlineTarget.Seven
            )
        )
        val joinBodies = java.util.Collections.synchronizedList(mutableListOf<JSONObject>())
        val transport = ServiceTransport { method, url, _, body ->
            when {
                method == "GET" && url.endsWith("/v1/me/game") ->
                    HttpResponse(200, """{"game":null}""")
                method == "POST" && url.endsWith("/v1/me/joins") -> {
                    joinBodies += JSONObject(body!!)
                    HttpResponse(200, waitingJoin(7, "game-seven"))
                }
                else -> HttpResponse(500, "{}")
            }
        }
        val repository = repository(transport)
        screen(repository, transport)
        rule.onNodeWithText("Online play").performClick()

        await("Resume online match")
        rule.onNodeWithText("Play").assertDoesNotExist()
        rule.onNodeWithContentDescription("First to").assertDoesNotExist()
        assertTrue(joinBodies.isEmpty())

        rule.onNodeWithText("Resume online match").performClick()
        await("Game destination")

        val sent = joinBodies.single()
        assertEquals(joinId, sent.getString("joinId"))
        assertEquals(7, sent.getInt("target"))
        assertNull(requests.load())
    }

    @Test
    fun aJoinWhoseReplyIsLostRetriesTheSameTargetAndRecoversTheWaitingMatch() {
        signIns.save(signedInPlayer())
        val joinBodies = java.util.Collections.synchronizedList(mutableListOf<JSONObject>())
        var attempts = 0
        val transport = ServiceTransport { method, url, _, body ->
            when {
                method == "GET" && url.endsWith("/v1/me/game") ->
                    HttpResponse(200, """{"game":null}""")
                method == "POST" && url.endsWith("/v1/me/joins") -> {
                    joinBodies += JSONObject(body!!)
                    attempts++
                    if (attempts == 1) throw java.io.IOException("reply lost")
                    HttpResponse(200, waitingJoin(7, "game-seven"))
                }
                else -> HttpResponse(500, "{}")
            }
        }
        val repository = repository(transport)
        screen(repository, transport)
        rule.onNodeWithText("Online play").performClick()
        await("Play")
        rule.onNodeWithText("7 points").performClick()
        rule.onNodeWithText("Play").performClick()

        await("Couldn’t reach the online game service.")
        rule.onNodeWithText("Waiting for an opponent").assertDoesNotExist()
        rule.onNodeWithText("Play").assertDoesNotExist()
        val saved = requests.load()
        assertEquals(OnlineTarget.Seven, saved?.target)

        rule.onNodeWithText("Retry").performClick()
        await("Game destination")

        assertEquals(2, joinBodies.size)
        assertEquals(joinBodies[0].toString(), joinBodies[1].toString())
        assertEquals(7, joinBodies[1].getInt("target"))
        assertNull(requests.load())
        val active = (
            repository.status.value as
                md.alasdair.cute.onlinegame.data.OnlineStatus.SignedIn
            )
            .game as md.alasdair.cute.onlinegame.data.SignedInGame.Active
        assertEquals(7, active.snapshot.match.target)
    }

    @Test
    fun leavingOnlinePlayBeforePlayDiscardsTheTargetChoice() {
        signIns.save(signedInPlayer())
        val transport = ServiceTransport { method, url, _, _ ->
            if (method == "GET" && url.endsWith("/v1/me/game")) {
                HttpResponse(200, """{"game":null}""")
            } else {
                HttpResponse(500, "{}")
            }
        }
        screen(repository(transport), transport)
        rule.onNodeWithText("Online play").performClick()
        await("Play")
        rule.onNodeWithText("7 points").performClick()
        rule.onNodeWithText("7 points").assertIsSelected()

        rule.onNodeWithContentDescription("Navigate up").performClick()
        rule.onNodeWithText("Online play").performClick()
        await("Play")

        rule.onNodeWithText("15 points").assertIsSelected()
    }

    @Test
    fun confirmedExpiredWaitIsExplainedAndJoinStartsMatchmaking() {
        signIns.save(signedInPlayer())
        val sent = java.util.Collections.synchronizedList(mutableListOf<JSONObject>())
        val transport = ServiceTransport { method, url, _, body ->
            when {
                method == "GET" && url.endsWith("/v1/me/game") ->
                    HttpResponse(410, """{"error":"gameExpired"}""")
                method == "POST" && url.endsWith("/v1/me/joins") -> {
                    sent += JSONObject(body!!)
                    HttpResponse(200, waitingJoin(7, "game-seven"))
                }
                else -> HttpResponse(500, "{}")
            }
        }
        val repository = repository(transport)
        screen(repository, transport)
        rule.onNodeWithText("Online play").performClick()

        await("Your waiting game expired.")
        rule.onNodeWithText("15 points").assertIsSelected()
        rule.onNodeWithText("7 points").performClick()
        rule.runOnIdle { assertTrue("choosing sends nothing", sent.isEmpty()) }
        rule.onNodeWithText("Play").performClick()
        await("Game destination")

        assertEquals(7, sent.single().getInt("target"))
        assertEquals(
            UUID.fromString(sent.single().getString("joinId")).toString(),
            sent.single().getString("joinId")
        )
        val status = repository.status.value as
            md.alasdair.cute.onlinegame.data.OnlineStatus.SignedIn
        assertEquals(
            "game-seven",
            (status.game as md.alasdair.cute.onlinegame.data.SignedInGame.Active).snapshot.id
        )
        assertEquals(
            7,
            (status.game as md.alasdair.cute.onlinegame.data.SignedInGame.Active)
                .snapshot.match.target
        )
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
        rule.onNodeWithText("Play").assertExists()
        rule.onNodeWithText("15 points").assertIsSelected()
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
        rule.onNodeWithText("Play").assertExists()
        rule.onNodeWithText("15 points").assertIsSelected()
        assertEquals(listOf(cancelId, cancelId), sentIds)
        assertNull(requests.load())
    }
}
