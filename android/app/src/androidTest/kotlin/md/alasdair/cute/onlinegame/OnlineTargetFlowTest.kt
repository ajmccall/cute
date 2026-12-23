package md.alasdair.cute.onlinegame

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import md.alasdair.cute.CuteNavigation
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.onlinegame.data.OnlinePlayerRepository
import md.alasdair.cute.onlinegame.data.OnlineStatus
import md.alasdair.cute.onlinegame.data.SignedInGame
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Online play → board → Play again → fresh target choice flow over the real screens and
 * native navigation, with the service contract's own snapshots (online-game#C48, C59, C61).
 */
@RunWith(AndroidJUnit4::class)
class OnlineTargetFlowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)

    @Before fun enableAccessibilityChecks() = board.enableAccessibilityChecks()

    @After fun cleanup() = board.cleanUp()

    private fun fixtureResponse(name: String): JSONObject = JSONObject(
        InstrumentationRegistry.getInstrumentation().context.assets.open("$name.json")
            .bufferedReader().use { it.readText() }
    ).getJSONObject("response")

    private fun await(text: String) = rule.waitUntil(10_000) {
        rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun screen(repository: OnlinePlayerRepository) {
        rule.setContent {
            CuteTheme {
                CuteNavigation(
                    local = {},
                    online = { resume, chooseName, up ->
                        OnlineEntryRoute(
                            resume,
                            chooseName,
                            viewModel { OnlineEntryViewModel(repository) },
                            up
                        )
                    },
                    name = { done ->
                        OnlineNameRoute(done, viewModel { OnlineNameViewModel(repository) })
                    },
                    game = { backToEntry, chooseName, _ ->
                        OnlineGameRoute(
                            onHome = {},
                            onChangeName = chooseName,
                            onPlayAgain = backToEntry,
                            viewModel = viewModel { OnlineGameSeatViewModel(repository) },
                            gameViewModel = { matchId ->
                                viewModel(key = matchId) {
                                    OnlineGameViewModel(matchId, repository)
                                }
                            },
                            onSignedOut = backToEntry
                        )
                    }
                )
            }
        }
    }

    private fun tap(text: String) = rule.onNodeWithText(text).performScrollTo().performClick()

    private fun waitingAtSeven(): JSONObject =
        fixtureResponse("join-seven-waiting").also { response ->
            val game = response.getJSONObject("game")
            game.put("id", "new-game").put("seat", "white").put("state", "waiting")
            game.getJSONObject("match").put("id", "new-match")
            game.getJSONObject("names").put("white", "Ada").put("black", JSONObject.NULL)
        }

    @Test
    fun playAgainReturnsToAFresh15PointChoiceWithoutJoiningAndResumeIgnoresTheSelection() {
        val matchOver = fixtureResponse("lookup-match-over").also { response ->
            response.getJSONObject("game").getJSONObject("match").put("target", 3)
        }
        val waitingAtSeven = waitingAtSeven()
        val lookup = AtomicReference(matchOver)
        val joinBodies = mutableListOf<JSONObject>()
        val transport = ServiceTransport { method, url, _, body ->
            when {
                method == "GET" && url.endsWith("/v1/me/game") ->
                    HttpResponse(200, lookup.get().toString())
                method == "POST" && url.endsWith("/v1/me/joins") -> {
                    joinBodies += JSONObject(body!!)
                    lookup.set(waitingAtSeven)
                    HttpResponse(200, waitingAtSeven.toString())
                }
                else -> HttpResponse(500, "{}")
            }
        }
        val repository = onlinePlayerRepository(transport = transport)
        screen(repository)
        rule.onNodeWithText("Online play").performClick()

        await("Resume online match")
        rule.onNodeWithText("15 points").assertIsSelected()
        rule.onNodeWithText("Play").assertExists()
        assertTrue("the entry sends no join on its own", joinBodies.isEmpty())

        // Resume opens the finished match, ignoring the selection, without joining.
        rule.onNodeWithText("7 points").performClick()
        rule.onNodeWithText("Resume online match").performClick()
        await("Play again")
        rule.onNodeWithTag("title").assertTextEquals("Match to 3")
            .assertContentDescriptionEquals("Match to 3 points")
        assertTrue(joinBodies.isEmpty())

        // Play again returns to target choice with 15 selected and no join submitted.
        rule.onNodeWithText("Play again").performScrollTo().performClick()
        await("Resume online match")
        rule.onNodeWithText("15 points").assertIsSelected()
        rule.onNodeWithText("7 points").assertIsNotSelected()
        rule.onNodeWithText("Play").assertExists()
        assertTrue(joinBodies.isEmpty())

        // Choosing 7 and Play submits target 7 and opens the confirmed waiting screen at 7.
        rule.onNodeWithText("7 points").performClick()
        rule.onNodeWithText("Play").performClick()
        await("Waiting for an opponent")

        assertEquals(1, joinBodies.size)
        assertEquals(7, joinBodies.single().getInt("target"))
        rule.onNodeWithTag("title").assertTextEquals("Match to 7")
            .assertContentDescriptionEquals("Match to 7 points")
        rule.onNodeWithText("We’ll keep looking for up to 24 hours, even if you leave.")
            .assertExists()
        rule.onAllNodes(hasText("White", substring = true)).assertCountEquals(0)
        rule.onAllNodes(hasText("Black", substring = true)).assertCountEquals(0)
        rule.onNodeWithTag("board").assertDoesNotExist()
    }

    /** Online play stands in for a match that goes while it is open, and works as it always does. */
    @Test
    fun changeNameAndPlayWorkAfterTheMatchIsRemovedWhileItIsOpen() {
        val gone = "This match is no longer available."
        val lookup = AtomicReference(HttpResponse(200, "${fixtureResponse("lookup-waiting")}"))
        val transport = ServiceTransport { method, url, _, _ ->
            when {
                method == "GET" && url.endsWith("/v1/me/game") -> lookup.get()
                method == "PUT" && url.endsWith("/v1/me/name") ->
                    HttpResponse(200, """{"player":{"name":"Grace"},"game":null}""")
                method == "POST" && url.endsWith("/v1/me/joins") ->
                    HttpResponse(200, "${waitingAtSeven()}").also(lookup::set)
                else -> HttpResponse(500, "{}")
            }
        }
        screen(onlinePlayerRepository(transport = transport))
        openWaitingMatch()

        lookup.set(HttpResponse(410, """{"error":"gameRemoved"}"""))
        await(gone)

        // Back leaves the name as it was and returns to Online play, with a fresh target choice.
        tap("7 points")
        tap("Change name")
        await("Save name")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        await(gone)
        rule.onNodeWithText("Save name").assertDoesNotExist()
        rule.onNodeWithText("15 points").assertIsSelected()

        // So does saving a new one.
        tap("Change name")
        await("Save name")
        val field = rule.onNode(hasSetTextAction())
        field.assertTextContains("Ada")
        field.performTextReplacement("Grace")
        rule.onNodeWithText("Save name").performClick()
        await(gone)
        rule.onNodeWithText("Save name").assertDoesNotExist()

        tap("7 points")
        tap("Play")
        await("Waiting for an opponent")
        rule.onNodeWithTag("title").assertTextEquals("Match to 7")
    }

    /** A match joined on another phone while this one is in the background, after its own went. */
    @Test
    fun comingBackToTheAppAfterTheMatchIsRemovedOpensTheOneFoundSince() {
        val lookup = AtomicReference(HttpResponse(200, "${fixtureResponse("lookup-waiting")}"))
        val transport = ServiceTransport { method, url, _, _ ->
            when {
                method == "GET" && url.endsWith("/v1/me/game") -> lookup.get()
                else -> HttpResponse(500, "{}")
            }
        }
        screen(onlinePlayerRepository(transport = transport))
        openWaitingMatch()
        lookup.set(HttpResponse(410, """{"error":"gameRemoved"}"""))
        await("This match is no longer available.")

        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        lookup.set(HttpResponse(200, "${waitingAtSeven()}"))
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        await("Waiting for an opponent")
        rule.onNodeWithTag("title").assertTextEquals("Match to 7")
    }

    /** The answer is there before the screen has finished opening, as on a quick connection. */
    @Test
    fun openingOnlinePlayChecksTheMatchOnce() {
        val checks = AtomicInteger()
        val transport = ServiceTransport { method, url, _, _ ->
            if (method == "GET" && url.endsWith("/v1/me/game")) {
                checks.incrementAndGet()
                HttpResponse(200, "${fixtureResponse("lookup-waiting")}")
            } else {
                HttpResponse(500, "{}")
            }
        }
        screen(onlinePlayerRepository(transport = transport))
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Online play").performClick()
        rule.waitUntil(10_000) {
            rule.mainClock.advanceTimeByFrame()
            rule.onAllNodes(hasText("Resume online match")).fetchSemanticsNodes().isNotEmpty()
        }

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        await("Resume online match")
        assertEquals(1, checks.get())
    }

    /** A back swipe shows Online play behind the match before it has gone back (home#C12). */
    @Test
    fun aCancelledBackSwipeKeepsTheWaitingScreen() {
        val offline = AtomicBoolean()
        val answer = CountDownLatch(1)
        val transport = ServiceTransport { method, url, _, _ ->
            if (method == "GET" && url.endsWith("/v1/me/game")) {
                if (offline.get()) answer.await()
                HttpResponse(200, "${fixtureResponse("lookup-waiting")}")
            } else {
                HttpResponse(500, "{}")
            }
        }
        try {
            screen(onlinePlayerRepository(transport = transport))
            openWaitingMatch()
            offline.set(true)

            cancelABackSwipe()

            rule.onNodeWithText("Cancel waiting").assertExists()
        } finally {
            answer.countDown()
        }
    }

    @Test
    fun aCancelledBackSwipeWhileChoosingAFirstNameKeepsTheSignIn() {
        val transport = ServiceTransport { method, url, _, _ ->
            when {
                method == "PUT" && url.endsWith("/v1/me/name") ->
                    HttpResponse(200, """{"player":{"name":"Ada"},"game":null}""")
                method == "GET" && url.endsWith("/v1/me/game") ->
                    HttpResponse(200, """{"game":null}""")
                else -> HttpResponse(500, "{}")
            }
        }
        val signIns = MemorySignInStore(signedInPlayer(name = null, suggestedName = "Ada"))
        screen(onlinePlayerRepository(signIns = signIns, transport = transport))
        rule.onNodeWithText("Online play").performClick()
        await("Choose your name")

        cancelABackSwipe()
        tap("Save name")

        await("Play")
        assertEquals("Ada", signIns.load()?.name)
    }

    /** Online play is still on screen under the name screen, so it has never stopped. */
    @Test
    fun goingBackBeforeTheNameScreenHasOpenedLeavesOnlinePlayWorking() {
        val transport = ServiceTransport { method, url, _, _ ->
            when {
                method == "GET" && url.endsWith("/v1/me/game") ->
                    HttpResponse(200, """{"game":null}""")
                method == "POST" && url.endsWith("/v1/me/joins") ->
                    HttpResponse(200, "${waitingAtSeven()}")
                else -> HttpResponse(500, "{}")
            }
        }
        screen(onlinePlayerRepository(transport = transport))
        rule.onNodeWithText("Online play").performClick()
        await("Play")
        rule.onNodeWithText("Change name").performScrollTo()
        rule.waitForIdle()

        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Change name").performClick()
        rule.mainClock.advanceTimeBy(300)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        await("Play")
        tap("Play")

        await("Cancel waiting")
    }

    private fun cancelABackSwipe() {
        val back = rule.activity.onBackPressedDispatcher
        fun at(progress: Float) = BackEventCompat(0f, 0f, progress, BackEventCompat.EDGE_LEFT)
        rule.waitForIdle()
        rule.runOnUiThread { back.dispatchOnBackStarted(at(0f)) }
        rule.runOnUiThread { back.dispatchOnBackProgressed(at(0.4f)) }
        rule.waitForIdle()
        rule.runOnUiThread { back.dispatchOnBackCancelled() }
        rule.waitForIdle()
    }

    @Test
    fun signOutWorksAfterAWaitIsCancelled() {
        val transport = ServiceTransport { method, url, _, _ ->
            when {
                method == "GET" && url.endsWith("/v1/me/game") ->
                    HttpResponse(200, "${fixtureResponse("lookup-waiting")}")
                method == "POST" && url.endsWith("/v1/me/cancel-waiting") ->
                    HttpResponse(200, """{"outcome":"cancelled"}""")
                else -> HttpResponse(500, "{}")
            }
        }
        screen(onlinePlayerRepository(transport = transport))
        openWaitingMatch()

        // Paused until the match is current.
        val cancel = hasText("Cancel waiting") and isEnabled()
        rule.waitUntil(10_000) { rule.onAllNodes(cancel).fetchSemanticsNodes().isNotEmpty() }
        tap("Cancel waiting")
        await("Your waiting game was cancelled.")
        tap("Sign out")

        await("Sign in with Google")
        rule.onNodeWithText("Play").assertDoesNotExist()
    }

    /** The service hasn't answered yet, as on a poor connection. */
    @Test
    fun signOutWorksWhileTheMatchIsStillBeingChecked() {
        val answer = CountDownLatch(1)
        val transport = ServiceTransport { method, url, _, _ ->
            if (method == "GET" && url.endsWith("/v1/me/game")) {
                answer.await()
                HttpResponse(200, "${fixtureResponse("lookup-waiting")}")
            } else {
                HttpResponse(500, "{}")
            }
        }
        try {
            screen(onlinePlayerRepository(transport = transport))
            rule.onNodeWithText("Online play").performClick()
            await("Sign out")
            tap("Sign out")

            await("Sign in with Google")
        } finally {
            answer.countDown()
        }
        rule.waitForIdle()
        rule.onNodeWithText("Sign in with Google").assertExists()
        rule.onNodeWithText("Resume online match").assertDoesNotExist()
    }

    @Test
    fun aJoinConfirmedAfterComingBackToTheAppOpensItsMatch() =
        leaveTheAppDuringAJoin(confirmedWhileAway = false)

    @Test
    fun aJoinConfirmedWhileTheAppIsAwayOpensItsMatch() =
        leaveTheAppDuringAJoin(confirmedWhileAway = true)

    private fun leaveTheAppDuringAJoin(confirmedWhileAway: Boolean) {
        val asked = CountDownLatch(1)
        val answer = CountDownLatch(1)
        val transport = ServiceTransport { method, url, _, _ ->
            when {
                method == "GET" && url.endsWith("/v1/me/game") ->
                    HttpResponse(200, """{"game":null}""")
                method == "POST" && url.endsWith("/v1/me/joins") -> {
                    asked.countDown()
                    answer.await()
                    HttpResponse(200, "${waitingAtSeven()}")
                }
                else -> HttpResponse(500, "{}")
            }
        }
        val repository = onlinePlayerRepository(transport = transport)
        try {
            screen(repository)
            rule.onNodeWithText("Online play").performClick()
            await("Play")
            tap("Play")
            asked.await()

            rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            if (confirmedWhileAway) {
                answer.countDown()
                rule.waitUntil(10_000) {
                    val status = repository.status.value as? OnlineStatus.SignedIn
                    status?.game is SignedInGame.Active
                }
            }
            rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            rule.waitForIdle()
        } finally {
            answer.countDown()
        }

        await("Cancel waiting")
    }

    private fun openWaitingMatch() {
        rule.onNodeWithText("Online play").performClick()
        await("Resume online match")
        rule.onNodeWithText("Resume online match").performClick()
        await("Waiting for an opponent")
    }
}
