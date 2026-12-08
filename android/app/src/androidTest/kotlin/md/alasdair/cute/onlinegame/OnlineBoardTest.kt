package md.alasdair.cute.onlinegame

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnlineBoardTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)

    @Before fun enableAccessibilityChecks() = board.enableAccessibilityChecks()

    @After fun cleanup() = board.cleanUp()

    private fun modelFor(client: OnlineServiceClient): OnlineGameViewModel {
        val initial = OnlineSeat("https://example.test", "game-example", "seat")
        val store = object : OnlineSeatStore {
            override fun clearRemoved(baseUrl: String, credential: String) = Unit
            var saved = initial
            override fun load() = saved
            override fun save(seat: OnlineSeat) {
                saved = seat
            }
        }
        return OnlineGameViewModel(client, initial, store)
    }

    @Test
    fun confirmedJoinBoardRemainsVisibleWhenFirstRefreshFails() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val response = JSONObject(
            context.assets.open("preassigned-seat.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response").put("seat", "black").toString()
        val joinReply = OnlineServiceClient(
            "https://example.test",
            ServiceTransport { _, _, _, _ -> HttpResponse(200, response) }
        ).getGame("game-example", "seat") as ServiceReply.Game
        val client = OnlineServiceClient(
            "https://example.test",
            ServiceTransport { _, _, _, _ -> throw java.io.IOException("offline") }
        )
        val seat = OnlineSeat("https://example.test", "game-example", "seat")
        val store = object : OnlineSeatStore {
            override fun clearRemoved(baseUrl: String, credential: String) = Unit
            override fun load() = seat
            override fun save(seat: OnlineSeat) = Unit
        }
        val model = OnlineGameViewModel(client, seat, store, initialReply = joinReply)
        rule.setContent { CuteTheme { OnlineGameScreen(model) } }
        rule.waitUntil(5000) { model.uiState.value.connection == Connection.Disconnected }
        rule.onNodeWithText("Last confirmed position").assertExists()
        rule.onNodeWithText("White to move").assertExists()
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
    }

    @Test
    fun confirmedRemovalCannotBeUndoneByAnOlderSuccessfulRead() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val response = JSONObject(
            context.assets.open("preassigned-seat.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response").toString()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val requests = AtomicInteger()
        val client = OnlineServiceClient(
            "https://example.test",
            ServiceTransport { _, _, _, _ ->
                if (requests.incrementAndGet() == 1) {
                    started.countDown()
                    release.await(10, TimeUnit.SECONDS)
                    HttpResponse(200, response)
                } else {
                    HttpResponse(410, "{\"error\":\"gameRemoved\"}")
                }
            }
        )
        try {
            val model = modelFor(client)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            rule.runOnUiThread { model.retry() }
            rule.waitUntil(5000) { model.uiState.value.connection == Connection.Removed }
            release.countDown()
            rule.waitUntil(5000) { requests.get() >= 2 }
            Thread.sleep(500)
            assertEquals(Connection.Removed, model.uiState.value.connection)
            rule.onNodeWithText("This game is no longer available.").assertExists()
            rule.onNodeWithTag("square-e2").assertDoesNotExist()
        } finally {
            release.countDown()
        }
    }

    @Test
    fun eligibleWhiteCanOfferDoubleWithoutChangingTheBoardBeforeConfirmation() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture = JSONObject(
            context.assets.open("preassigned-seat.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        val submitted = java.util.concurrent.atomic.AtomicReference<String?>()
        val client = OnlineServiceClient(
            "https://example.test",
            ServiceTransport { method, _, _, body ->
                if (method == "POST") {
                    submitted.set(body)
                    throw java.io.IOException("reply lost")
                }
                HttpResponse(200, fixture.toString())
            }
        )
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(client)) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("White to move"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Offer double").performClick()
        rule.waitUntil(5000) { submitted.get() != null }
        assertEquals("offerDouble", JSONObject(submitted.get()!!).getString("kind"))
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Retry"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("White to move").assertExists()
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
    }

    @Test
    fun unresolvedActionLabelsCachedBoardAndDisablesActions() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val response = JSONObject(
            context.assets.open("preassigned-seat.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response").toString()
        val submitted = CountDownLatch(1)
        val release = CountDownLatch(1)
        val client = OnlineServiceClient(
            "https://example.test",
            ServiceTransport { method, _, _, _ ->
                if (method == "POST") {
                    submitted.countDown()
                    release.await(10, TimeUnit.SECONDS)
                    throw java.io.IOException("reply lost")
                }
                HttpResponse(200, response)
            }
        )
        try {
            val model = modelFor(client)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(5000) {
                rule.onAllNodes(androidx.compose.ui.test.hasText("White to move"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Offer double").performClick()
            rule.waitUntil(5000) { submitted.count == 0L }
            rule.onNodeWithText("Checking your action…").assertExists()
            rule.onNodeWithText("Last confirmed position").assertExists()
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()
            rule.onNodeWithText("Offer double").assertIsNotEnabled()
        } finally {
            release.countDown()
        }
    }

    @Test
    fun eligibleSeatCanOfferWhileInCheck() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture = JSONObject(
            context.assets.open("preassigned-seat.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        fixture.getJSONObject("game")
            .put("fen", "4r1k1/8/8/8/8/8/8/4K3 w - - 0 1")
            .put("inCheck", true)
        val submitted = java.util.concurrent.atomic.AtomicReference<String?>()
        val client =
            OnlineServiceClient(
                "https://example.test",
                ServiceTransport { method, _, _, body ->
                    if (method == "POST") {
                        submitted.set(body)
                        throw java.io.IOException("reply lost")
                    }
                    HttpResponse(200, fixture.toString())
                }
            )
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(client)) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("White to move · Check"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Offer double").performScrollTo().performClick()
        rule.waitUntil(5000) { submitted.get() != null }
        assertEquals("offerDouble", JSONObject(submitted.get()!!).getString("kind"))
    }

    @Test
    fun maximumStakeNeverOffersAnotherDouble() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture = JSONObject(
            context.assets.open("preassigned-seat.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        fixture.getJSONObject("game").put("stake", 64)
        val client = OnlineServiceClient(
            "https://example.test",
            ServiceTransport { _, _, _, _ ->
                HttpResponse(200, fixture.toString())
            }
        )
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(client)) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Maximum stake reached"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Stake: 64 points").assertExists()
        rule.onNodeWithText("Offer double").assertDoesNotExist()
    }

    @Test
    fun insufficientMaterialShowsFrozenDrawAndHalfPoint() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture = JSONObject(
            context.assets.open("preassigned-seat.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        fixture.getJSONObject("game")
            .put("state", "finished")
            .put("fen", "4k3/8/8/8/8/8/8/4K3 w - - 0 1")
            .put(
                "result",
                JSONObject().put("winner", JSONObject.NULL).put("reason", "insufficientMaterial")
                    .put("awardHalfPoints", JSONObject().put("white", 1).put("black", 1))
            )
        val client = OnlineServiceClient(
            "https://example.test",
            ServiceTransport { _, _, _, _ ->
                HttpResponse(200, fixture.toString())
            }
        )
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(client)) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Draw · Insufficient material"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Each player earns ½ point.")
            .assertContentDescriptionEquals("Each player earns half a point.")
        rule.onNodeWithTag("square-e1").assertIsNotEnabled()
        rule.onNodeWithText("Offer double").assertDoesNotExist()
        rule.onNodeWithText("Next game").assertDoesNotExist()
    }

    @Test
    fun responderCanTakePendingDoubleWithoutMovingThePosition() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture = JSONObject(
            context.assets.open("preassigned-seat.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        fixture.put("seat", "black")
        fixture.getJSONObject("game").put("state", "awaitingDouble")
            .put("pendingDouble", JSONObject().put("offerer", "white").put("responder", "black"))
        val submitted = java.util.concurrent.atomic.AtomicReference<String?>()
        val client =
            OnlineServiceClient(
                "https://example.test",
                ServiceTransport { method, _, _, body ->
                    if (method == "POST") {
                        submitted.set(body)
                        throw java.io.IOException("reply lost")
                    }
                    HttpResponse(200, fixture.toString())
                }
            )
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(client)) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Black, answer the double"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Take: play for 2 points.").assertExists()
        rule.onNodeWithText("Decline: White wins 1 point.").assertExists()
        rule.onNodeWithText("Take").performClick()
        rule.waitUntil(5000) { submitted.get() != null }
        assertEquals("take", JSONObject(submitted.get()!!).getString("kind"))
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
    }

    @Test
    fun responderCanDeclineButOffererCannotAnswer() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture = JSONObject(
            context.assets.open("preassigned-seat.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        fixture.getJSONObject("game").put("state", "awaitingDouble")
            .put("pendingDouble", JSONObject().put("offerer", "white").put("responder", "black"))
        val submitted = java.util.concurrent.atomic.AtomicReference<String?>()
        val client =
            OnlineServiceClient(
                "https://example.test",
                ServiceTransport { method, _, _, body ->
                    if (method == "POST") {
                        submitted.set(body)
                        throw java.io.IOException("reply lost")
                    }
                    HttpResponse(200, fixture.toString())
                }
            )
        var model by mutableStateOf(modelFor(client))
        rule.setContent { CuteTheme { OnlineGameScreen(model) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Waiting for Black to answer the double")
            )
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Take").assertDoesNotExist()
        rule.onNodeWithText("Decline").assertDoesNotExist()
        rule.onNodeWithText("Resign").assertDoesNotExist()
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
        rule.runOnIdle {
            fixture.put("seat", "black")
            model = modelFor(client)
        }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Black, answer the double"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Decline").performScrollTo().performClick()
        rule.waitUntil(5000) { submitted.get() != null }
        assertEquals("decline", JSONObject(submitted.get()!!).getString("kind"))
    }

    @Test
    fun finishedDrawShowsReasonAndHalfPointAndFreezesBoard() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture = JSONObject(
            context.assets.open("preassigned-seat.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        fixture.getJSONObject("game").put("state", "finished").put(
            "result",
            JSONObject().put("winner", JSONObject.NULL).put("reason", "stalemate")
                .put("awardHalfPoints", JSONObject().put("white", 1).put("black", 1))
        )
        val client = OnlineServiceClient(
            "https://example.test",
            ServiceTransport { _, _, _, _ ->
                HttpResponse(200, fixture.toString())
            }
        )
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(client)) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Draw · Stalemate"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Each player earns ½ point.").assertExists()
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
        rule.onNodeWithText("Offer double").assertDoesNotExist()
        rule.onNodeWithText("Next game").assertDoesNotExist()
    }

    @Test
    fun resignationRequiresConfirmationAndCancelDoesNotSubmit() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture = JSONObject(
            context.assets.open("preassigned-seat.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        val submitted = java.util.concurrent.atomic.AtomicReference<String?>()
        val client =
            OnlineServiceClient(
                "https://example.test",
                ServiceTransport { method, _, _, body ->
                    if (method == "POST") {
                        submitted.set(body)
                        throw java.io.IOException("reply lost")
                    }
                    HttpResponse(200, fixture.toString())
                }
            )
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(client)) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("White to move"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Resign").performScrollTo().performClick()
        rule.onNodeWithText("Resign as White?").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(null, submitted.get())
        rule.onNodeWithText("Resign").performScrollTo().performClick()
        rule.onNodeWithText("Confirm").performClick()
        rule.waitUntil(5000) { submitted.get() != null }
        assertEquals("resign", JSONObject(submitted.get()!!).getString("kind"))
    }

    @Test
    fun confirmedResetExplainsRemovalAndOffersFreshJoin() {
        var joinRequested = false
        val client = OnlineServiceClient(
            "https://example.test",
            ServiceTransport { _, _, _, _ ->
                HttpResponse(410, "{\"error\":\"gameRemoved\"}")
            }
        )
        rule.setContent {
            CuteTheme { OnlineGameScreen(modelFor(client)) { joinRequested = true } }
        }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("This game is no longer available."))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Join game").performClick()
        rule.runOnIdle { assertTrue(joinRequested) }
    }

    @Test
    fun whiteSeesWaitingUntilBlackJoins() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture = JSONObject(
            context.assets.open("preassigned-seat.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        fixture.getJSONObject("game").put("state", "waiting").put("fen", JSONObject.NULL)
            .put("inCheck", JSONObject.NULL).put("legalMoves", org.json.JSONArray())
        val client = OnlineServiceClient(
            "https://example.test",
            ServiceTransport { _, _, _, _ -> HttpResponse(200, fixture.toString()) }
        )
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(client)) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Waiting for Black"))
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun returningToForegroundDisablesMovesUntilRefreshConfirmsCurrentState() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture =
            JSONObject(
                context.assets.open("preassigned-seat.json").bufferedReader().use {
                    it.readText()
                }
            )
        val reads = AtomicInteger()
        val refreshStarted = CountDownLatch(1)
        val release = CountDownLatch(1)
        val client = OnlineServiceClient(
            "https://example.test",
            ServiceTransport { _, _, _, _ ->
                if (reads.incrementAndGet() == 2) {
                    refreshStarted.countDown()
                    release.await(10, TimeUnit.SECONDS)
                }
                HttpResponse(200, fixture.getJSONObject("response").toString())
            }
        )
        try {
            val model = modelFor(client)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(5000) {
                rule.onAllNodes(
                    androidx.compose.ui.test.hasText("White to move")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            rule.waitUntil(5000) { refreshStarted.count == 0L }
            rule.onNodeWithText("Checking game…").assertExists()
            rule.onNodeWithText("Last confirmed position").assertExists()
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()
            release.countDown()
            rule.waitUntil(5000) {
                rule.onAllNodes(
                    androidx.compose.ui.test.hasText("Checking game…")
                ).fetchSemanticsNodes().isEmpty()
            }
        } finally {
            release.countDown()
        }
    }

    @Test
    fun returningToForegroundChecksAnUnconfirmedAction() {
        val context = InstrumentationRegistry.getInstrumentation().context
        fun response(name: String) =
            JSONObject(context.assets.open(name).bufferedReader().use { it.readText() })
                .getJSONObject("response").toString()
        val writes = AtomicInteger()
        val client =
            OnlineServiceClient(
                "https://example.test",
                ServiceTransport { method, _, _, _ ->
                    if (method == "GET") {
                        HttpResponse(200, response("preassigned-seat.json"))
                    } else {
                        if (writes.incrementAndGet() == 1) throw java.io.IOException("reply lost")
                        HttpResponse(200, response("lost-reply-retry.json"))
                    }
                }
            )
        val model = modelFor(client)
        rule.setContent { CuteTheme { OnlineGameScreen(model) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("White to move")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("square-e2").performClick()
        rule.onNodeWithTag("square-e4").performClick()
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Retry")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Black to move")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(2, writes.get())
    }

    @Test
    fun failedResolutionSaveKeepsTheActionUnconfirmedAndRetriesIt() {
        val context = InstrumentationRegistry.getInstrumentation().context
        fun response(name: String) =
            JSONObject(context.assets.open(name).bufferedReader().use { it.readText() })
                .getJSONObject("response").toString()
        val submitted = java.util.Collections.synchronizedList(mutableListOf<String?>())
        val client =
            OnlineServiceClient(
                "https://example.test",
                ServiceTransport { method, _, _, body ->
                    if (method == "GET") {
                        HttpResponse(200, response("preassigned-seat.json"))
                    } else {
                        submitted.add(body)
                        HttpResponse(200, response("move-accepted.json"))
                    }
                }
            )
        val seat = OnlineSeat("https://example.test", "game-example", "seat")
        val store = object : OnlineSeatStore {
            override fun clearRemoved(baseUrl: String, credential: String) = Unit
            var saved = seat
            var failClear = true
            override fun load() = saved
            override fun save(seat: OnlineSeat) {
                if (seat.pending == null && failClear) {
                    failClear = false
                    throw java.io.IOException("disk unavailable")
                }
                saved = seat
            }
        }
        val model = OnlineGameViewModel(client, seat, store)
        rule.setContent { CuteTheme { OnlineGameScreen(model) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("White to move")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("square-e2").performClick()
        rule.onNodeWithTag("square-e4").performClick()
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Retry")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag(
            "square-e2"
        ).assertContentDescriptionEquals("e2, White pawn").assertIsNotEnabled()
        rule.onNodeWithText("Retry").performClick()
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Black to move")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(submitted[0], submitted[1])
        assertEquals(null, store.load().pending)
    }

    @Test
    fun reopeningRetriesTheSamePersistedActionBeforeFetching() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        fun response(name: String) =
            JSONObject(assets.open(name).bufferedReader().use { it.readText() })
                .getJSONObject("response").toString()
        val submitted = java.util.Collections.synchronizedList(mutableListOf<String?>())
        val client =
            OnlineServiceClient(
                "https://example.test",
                ServiceTransport { method, _, _, body ->
                    if (method == "GET") {
                        HttpResponse(200, response("preassigned-seat.json"))
                    } else {
                        submitted.add(body)
                        if (submitted.size == 1) throw java.io.IOException("reply lost")
                        HttpResponse(200, response("lost-reply-retry.json"))
                    }
                }
            )
        val name = "online-board-test-${java.util.UUID.randomUUID()}"
        try {
            val store =
                PreferencesOnlineSeatStore(
                    context.getSharedPreferences(name, Context.MODE_PRIVATE),
                    context.dataDir.resolve("shared_prefs/$name.xml")
                )
            val seat = OnlineSeat("https://example.test", "game-example", "seat")
            store.save(seat)
            var model by mutableStateOf(OnlineGameViewModel(client, seat, store))
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(5000) {
                rule.onAllNodes(
                    androidx.compose.ui.test.hasText("White to move")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("square-e2").performClick()
            rule.onNodeWithTag("square-e4").performClick()
            rule.waitUntil(5000) {
                rule.onAllNodes(
                    androidx.compose.ui.test.hasText("Retry")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            rule.runOnIdle {
                model =
                    OnlineGameViewModel(client, requireNotNull(store.load()), store)
            }
            rule.waitUntil(5000) {
                rule.onAllNodes(
                    androidx.compose.ui.test.hasText("Black to move")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(submitted[0], submitted[1])
            assertEquals(null, store.load()?.pending)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun failedPendingSaveNeverSendsTheMove() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture =
            JSONObject(
                context.assets.open("preassigned-seat.json").bufferedReader().use {
                    it.readText()
                }
            )
        val writes = AtomicInteger()
        val client =
            OnlineServiceClient(
                "https://example.test",
                ServiceTransport { method, _, _, _ ->
                    if (method == "POST") writes.incrementAndGet()
                    HttpResponse(200, fixture.getJSONObject("response").toString())
                }
            )
        val store = object : OnlineSeatStore {
            override fun clearRemoved(baseUrl: String, credential: String) = Unit
            override fun load() = OnlineSeat("https://example.test", "game-example", "seat")
            override fun save(seat: OnlineSeat): Unit =
                throw java.io.IOException("disk unavailable")
        }
        val model = OnlineGameViewModel(client, store.load(), store)
        rule.setContent { CuteTheme { OnlineGameScreen(model) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("White to move")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("square-e2").performClick()
        rule.onNodeWithTag("square-e4").performClick()
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Retry")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(0, writes.get())
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
    }

    @Test
    fun capturesAndMaterialUseConfirmedPositionDuringPendingDouble() {
        val game = Snapshot(
            "game", 2, "awaitingDouble", "4k3/8/8/8/8/8/3Q4/4K3 w - - 0 1", false,
            1, null, listOf("pawn", "pawn", "knight"), listOf("rook"), emptyList(),
            PendingDouble("white", "black")
        )
        rule.setContent { CuteTheme { OnlineBoard(game, "black", true, {}) } }
        rule.onNodeWithTag("captures-White")
            .assertContentDescriptionEquals("Captured by White: 2 pawns, 1 knight")
        rule.onNodeWithTag("captures-Black")
            .assertContentDescriptionEquals("Captured by Black: 1 rook")
        rule.onNodeWithTag("advantage-White")
            .assertContentDescriptionEquals("White ahead by 9 in material")
    }

    @Test
    fun enPassantCommittedSnapshotShowsTheCapturedPawnAndAdvantage() {
        var game by mutableStateOf(
            Snapshot(
                "game", 1, "playing", "4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 2", false,
                1, null, emptyList(), emptyList(), emptyList()
            )
        )
        rule.setContent { CuteTheme { OnlineBoard(game, "white", true, {}) } }
        rule.onNodeWithTag("advantage-White").assertDoesNotExist()
        rule.runOnIdle {
            game = game.copy(
                revision = 2,
                fen = "4k3/8/3P4/8/8/8/8/4K3 b - - 0 2",
                whiteCaptures = listOf("pawn")
            )
        }
        rule.onNodeWithTag(
            "captures-White"
        ).assertContentDescriptionEquals("Captured by White: 1 pawn")
        rule.onNodeWithTag(
            "advantage-White"
        ).assertContentDescriptionEquals("White ahead by 1 in material")
    }

    @Test
    fun promotionChangesMaterialWithoutCaptureAndCapturedPromotionKeepsItsKind() {
        var game by mutableStateOf(
            Snapshot(
                "game", 1, "playing", "4k3/8/8/8/8/8/3P4/4K3 w - - 0 1", false,
                1, null, emptyList(), emptyList(), emptyList()
            )
        )
        rule.setContent { CuteTheme { OnlineBoard(game, "white", true, {}) } }
        rule.onNodeWithTag(
            "captures-White"
        ).assertContentDescriptionEquals("Captured by White: none")
        rule.onNodeWithTag(
            "advantage-White"
        ).assertContentDescriptionEquals("White ahead by 1 in material")
        rule.runOnIdle {
            game = game.copy(revision = 2, fen = "Q7/k7/8/8/8/8/8/4K3 b - - 0 1")
        }
        rule.onNodeWithTag(
            "captures-White"
        ).assertContentDescriptionEquals("Captured by White: none")
        rule.onNodeWithTag(
            "advantage-White"
        ).assertContentDescriptionEquals("White ahead by 9 in material")
        rule.runOnIdle {
            game = game.copy(
                revision = 3,
                fen = "k7/8/8/8/8/8/8/4K3 w - - 0 2",
                blackCaptures = listOf("queen")
            )
        }
        rule.onNodeWithTag(
            "captures-Black"
        ).assertContentDescriptionEquals("Captured by Black: 1 queen")
        rule.onNodeWithTag("advantage-White").assertDoesNotExist()
        rule.onNodeWithTag("advantage-Black").assertDoesNotExist()
    }

    @Test
    fun malformedServerPositionDoesNotCrashOrShowAPlayableBoard() {
        val game =
            Snapshot(
                "bad", 0, "playing", "not a position", false, 1, null,
                emptyList(), emptyList(), emptyList()
            )
        rule.setContent { CuteTheme { OnlineBoard(game, "white", true, {}) } }
        rule.onNodeWithText("Couldn’t confirm the latest game state.").assertExists()
        rule.onNodeWithTag("board").assertDoesNotExist()
    }

    @Test
    fun staleActionIsExplainedAndRefreshedWithoutReplay() {
        val context = InstrumentationRegistry.getInstrumentation().context
        fun response(name: String) =
            JSONObject(context.assets.open(name).bufferedReader().use { it.readText() })
                .getJSONObject("response").toString()
        val reads = AtomicInteger()
        val writes = AtomicInteger()
        val client =
            OnlineServiceClient(
                "https://example.test",
                ServiceTransport { method, _, _, _ ->
                    if (method == "GET") {
                        HttpResponse(
                            200,
                            response(
                                if (reads.incrementAndGet() ==
                                    1
                                ) {
                                    "preassigned-seat.json"
                                } else {
                                    "move-accepted.json"
                                }
                            )
                        )
                    } else {
                        writes.incrementAndGet()
                        HttpResponse(409, response("stale-revision.json"))
                    }
                }
            )
        val model = modelFor(client)
        rule.setContent { CuteTheme { OnlineGameScreen(model) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("White to move")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("square-e2").performClick()
        rule.onNodeWithTag("square-e4").performClick()
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Action not applied.")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Black to move")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(1, writes.get())
    }

    @Test
    fun lostMoveReplyLeavesBoardUnchangedAndRetryRepeatsSameAction() {
        val context = InstrumentationRegistry.getInstrumentation().context
        fun response(name: String) =
            JSONObject(context.assets.open(name).bufferedReader().use { it.readText() })
                .getJSONObject("response").toString()
        val initial = response("preassigned-seat.json")
        val moved = response("move-accepted.json")
        val submitted = java.util.Collections.synchronizedList(mutableListOf<String?>())
        val client =
            OnlineServiceClient(
                "https://example.test",
                ServiceTransport { method, _, _, body ->
                    if (method == "GET") {
                        HttpResponse(200, initial)
                    } else {
                        submitted.add(body)
                        if (submitted.size == 1) throw java.io.IOException("reply lost")
                        HttpResponse(200, moved)
                    }
                }
            )
        val model = modelFor(client)
        rule.setContent { CuteTheme { OnlineGameScreen(model) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("White to move")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("square-e2").performClick()
        rule.onNodeWithTag("square-e4").performClick()
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Retry")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag(
            "square-e2"
        ).assertContentDescriptionEquals("e2, White pawn").assertIsNotEnabled()
        rule.onNodeWithText("Retry").performClick()
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Black to move")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        rule.runOnIdle { assertEquals(submitted[0], submitted[1]) }
    }

    @Test
    fun leavingForegroundStopsRefreshAndReturningChecksAgain() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture =
            JSONObject(
                context.assets.open("preassigned-seat.json").bufferedReader().use {
                    it.readText()
                }
            )
        val reads = AtomicInteger()
        val client = OnlineServiceClient(
            "https://example.test",
            ServiceTransport { _, _, _, _ ->
                reads.incrementAndGet()
                HttpResponse(200, fixture.getJSONObject("response").toString())
            }
        )
        val model = modelFor(client)
        rule.setContent { CuteTheme { OnlineGameScreen(model) } }
        rule.waitUntil(5000) { reads.get() >= 1 }
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        val stoppedAt = reads.get()
        Thread.sleep(2500)
        assertEquals(stoppedAt, reads.get())
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitUntil(5000) { reads.get() > stoppedAt }
    }

    @Test
    fun olderRefreshCannotReplaceConfirmedMove() {
        val context = InstrumentationRegistry.getInstrumentation().context
        fun response(name: String) =
            JSONObject(context.assets.open(name).bufferedReader().use { it.readText() })
                .getJSONObject("response").toString()
        val initial = response("preassigned-seat.json")
        val moved = response("move-accepted.json")
        val refreshStarted = CountDownLatch(1)
        val releaseOldRefresh = CountDownLatch(1)
        val reads = AtomicInteger()
        val client =
            OnlineServiceClient(
                "https://example.test",
                ServiceTransport { method, _, _, _ ->
                    if (method == "POST") {
                        HttpResponse(200, moved)
                    } else {
                        if (reads.incrementAndGet() > 1) {
                            refreshStarted.countDown()
                            releaseOldRefresh.await(10, TimeUnit.SECONDS)
                        }
                        HttpResponse(200, initial)
                    }
                }
            )
        try {
            val model = modelFor(client)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(5000) { reads.get() >= 1 }
            rule.waitUntil(5000) { refreshStarted.count == 0L }
            rule.onNodeWithTag("square-e2").performClick()
            rule.onNodeWithTag("square-e4").performClick()
            rule.waitUntil(5000) {
                rule.onAllNodes(
                    androidx.compose.ui.test.hasText("Black to move")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            releaseOldRefresh.countDown()
            rule.waitUntil(5000) { reads.get() >= 3 }
            rule.onNodeWithText("Black to move").assertExists()
            rule.onNodeWithTag("square-e4").assertContentDescriptionEquals("e4, White pawn")
        } finally {
            releaseOldRefresh.countDown()
        }
    }

    @Test
    fun serverProvidedEnPassantIsOfferedAndIllegalTapDoesNotSubmit() {
        val game = Snapshot(
            "en-passant", 2, "playing", "7k/8/8/3pP3/8/8/8/7K w - d6 0 2", false,
            1, null, emptyList(), emptyList(), listOf(LegalMove("e5", "d6", null))
        )
        var submitted: LegalMove? = null
        rule.setContent { CuteTheme { OnlineBoard(game, "white", true, { submitted = it }) } }
        rule.onNodeWithTag("square-e5").performClick()
        rule.onNodeWithTag("square-e6").performClick()
        rule.runOnIdle { assertEquals(null, submitted) }
        rule.onNodeWithTag("square-e5").performClick()
        rule.onNodeWithTag("square-d6").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Legal destination")
        ).performClick()
        rule.runOnIdle { assertEquals(LegalMove("e5", "d6", null), submitted) }
    }

    @Test
    fun serverProvidedCastlingDestinationsAreOffered() {
        val game = Snapshot(
            "castle", 2, "playing", "r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1", false,
            1, null, emptyList(), emptyList(),
            listOf(LegalMove("e1", "g1", null), LegalMove("e1", "c1", null))
        )
        var submitted: LegalMove? = null
        rule.setContent { CuteTheme { OnlineBoard(game, "white", true, { submitted = it }) } }
        rule.onNodeWithTag("square-e1").performClick()
        rule.onNodeWithTag("square-c1").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Legal destination")
        )
        rule.onNodeWithTag("square-g1").performClick()
        rule.runOnIdle { assertEquals(LegalMove("e1", "g1", null), submitted) }
    }

    @Test
    fun blackSeatStaysAtBottomAndCannotActOnWhitesTurn() {
        val game = Snapshot(
            "opening", 0, "playing", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
            false, 1, null, emptyList(), emptyList(), listOf(LegalMove("e2", "e4", null))
        )
        var submitted: LegalMove? = null
        rule.setContent { CuteTheme { OnlineBoard(game, "black", true, { submitted = it }) } }
        val bottom = rule.onNodeWithTag("square-h8").fetchSemanticsNode().boundsInRoot
        val top = rule.onNodeWithTag("square-a1").fetchSemanticsNode().boundsInRoot
        assertTrue(bottom.top > top.top)
        assertTrue(bottom.left < top.left)
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
        rule.runOnIdle { assertEquals(null, submitted) }
    }

    @Test
    fun promotionIsNotSubmittedUntilAChoiceAndCanBeCancelled() {
        val game = Snapshot(
            "promotion", 1, "playing", "7k/P7/8/8/8/8/8/7K w - - 0 1", false,
            1, null, emptyList(), emptyList(),
            listOf("queen", "rook", "bishop", "knight").map { LegalMove("a7", "a8", it) }
        )
        var submitted: LegalMove? = null
        rule.setContent { CuteTheme { OnlineBoard(game, "white", true, { submitted = it }) } }
        rule.onNodeWithTag("square-a7").performClick()
        rule.onNodeWithTag("square-a8").performClick()
        rule.onNodeWithText("Promote pawn").assertExists()
        rule.runOnIdle { assertEquals(null, submitted) }
        rule.onNodeWithText("Cancel").performClick()
        rule.runOnIdle { assertEquals(null, submitted) }
        rule.onNodeWithTag("square-a7").performClick()
        rule.onNodeWithTag("square-a8").performClick()
        rule.onNodeWithText("Knight").performClick()
        rule.runOnIdle { assertEquals(LegalMove("a7", "a8", "knight"), submitted) }
    }

    @Test
    fun selectingAndMovingUsesOnlyServerLegalDestinations() {
        val fixture = JSONObject(
            InstrumentationRegistry.getInstrumentation().context.assets.open(
                "preassigned-seat.json"
            )
                .bufferedReader().use { it.readText() }
        )
        val client = OnlineServiceClient(
            "https://example.test",
            ServiceTransport { _, _, _, _ ->
                HttpResponse(200, fixture.getJSONObject("response").toString())
            }
        )
        val game = (client.getGame("game-example", "seat") as ServiceReply.Game).game
        var submitted: LegalMove? = null
        rule.setContent {
            CuteTheme { OnlineBoard(game, "white", true, { submitted = it }) }
        }
        rule.onNodeWithText("White to move").assertExists()
        rule.onNodeWithTag(
            "square-e2"
        ).assertContentDescriptionEquals("e2, White pawn").performClick()
        rule.onNodeWithTag("square-e4").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Legal destination")
        ).performClick()
        rule.runOnIdle { assertEquals(LegalMove("e2", "e4", null), submitted) }
    }
}
