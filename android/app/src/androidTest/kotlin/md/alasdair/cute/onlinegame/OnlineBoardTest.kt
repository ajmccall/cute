package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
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
import kotlinx.coroutines.runBlocking
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.MatchScore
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

    private fun modelFor(transport: ServiceTransport): OnlineGameViewModel =
        onlineGameViewModel(transport = transport)

    private fun fixtureResponse(name: String): JSONObject = JSONObject(
        InstrumentationRegistry.getInstrumentation().context.assets.open(name)
            .bufferedReader().use { it.readText() }
    ).getJSONObject("response")

    /** A Game the service confirmed, at [fen], played for one point and White to move. */
    private fun snapshot(
        fen: String,
        state: Snapshot.State = Snapshot.State.Playing,
        revision: Long = 1,
        captures: Captures = Captures.None,
        legalMoves: List<Move> = emptyList(),
        pendingDouble: PendingDouble? = null
    ) = Snapshot(
        "game",
        OnlineMatch(
            "match",
            15,
            MatchScore.Zero,
            null,
            null
        ),
        revision, state, positionFromFen(fen), false, 1, null, captures, legalMoves,
        pendingDouble
    )

    private fun move(from: String, to: String, promotion: PieceType? = null) =
        Move(Square.of(from), Square.of(to), promotion)

    @Test
    fun waitingGameOffersExplicitCancellation() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val response = JSONObject(
            context.assets.open("lookup-playing.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        response.getJSONObject("game").put("state", "waiting")
        var cancelled = false
        val model =
            modelFor(ServiceTransport { _, _, _, _ -> HttpResponse(200, response.toString()) })
        rule.setContent { CuteTheme { OnlineGameScreen(model, onCancel = { cancelled = true }) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Cancel waiting"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Cancel waiting").performClick()
        assertTrue(cancelled)
    }

    @Test
    fun expiredWaitingGameIsExplainedAndCanBeReplaced() {
        val model = modelFor(
            ServiceTransport { _, _, _, _ ->
                HttpResponse(410, "{\"error\":\"gameExpired\"}")
            }
        )
        rule.setContent { CuteTheme { OnlineGameScreen(model) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Your waiting game expired."))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Join match").assertExists()
    }

    @Test
    fun confirmedJoinBoardRemainsVisibleWhenFirstRefreshFails() {
        val joined = fixtureResponse("join-matched.json")
        var timeouts = 0
        val repository = onlinePlayerRepository(
            transport = ServiceTransport { method, url, _, _ ->
                when {
                    method == "GET" && url.endsWith("/v1/me/game") ->
                        if (timeouts++ == 0) {
                            HttpResponse(200, "{\"game\":null}")
                        } else {
                            throw java.io.IOException("offline")
                        }
                    method == "POST" && url.endsWith("/v1/me/joins") ->
                        HttpResponse(200, joined.toString())
                    else -> HttpResponse(500, "{}")
                }
            }
        )
        runBlocking {
            repository.load()
            repository.matchmake()
        }
        val model = OnlineGameViewModel(FIXTURE_MATCH_ID, repository)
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
            context.assets.open("lookup-playing.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response").toString()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val requests = AtomicInteger()
        val transport = ServiceTransport { _, _, _, _ ->
            when (requests.incrementAndGet()) {
                1 -> HttpResponse(200, response)
                2 -> {
                    started.countDown()
                    release.await(10, TimeUnit.SECONDS)
                    HttpResponse(200, response)
                }
                else -> HttpResponse(410, "{\"error\":\"gameRemoved\"}")
            }
        }
        try {
            val model = modelFor(transport)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            rule.runOnUiThread { model.retry() }
            rule.waitUntil(5000) { model.uiState.value.connection == Connection.Removed }
            release.countDown()
            rule.waitUntil(5000) { requests.get() >= 3 }
            Thread.sleep(500)
            assertEquals(Connection.Removed, model.uiState.value.connection)
            rule.onNodeWithText("This match is no longer available.").assertExists()
            rule.onNodeWithTag("square-e2").assertDoesNotExist()
        } finally {
            release.countDown()
        }
    }

    @Test
    fun eligibleWhiteCanOfferDoubleWithoutChangingTheBoardBeforeConfirmation() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture = JSONObject(
            context.assets.open("lookup-playing.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        val submitted = java.util.concurrent.atomic.AtomicReference<String?>()
        val transport = ServiceTransport { method, _, _, body ->
            if (method == "POST") {
                submitted.set(body)
                throw java.io.IOException("reply lost")
            }
            HttpResponse(200, fixture.toString())
        }
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport)) } }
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
            context.assets.open("lookup-playing.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response").toString()
        val submitted = CountDownLatch(1)
        val release = CountDownLatch(1)
        val transport = ServiceTransport { method, _, _, _ ->
            if (method == "POST") {
                submitted.countDown()
                release.await(10, TimeUnit.SECONDS)
                throw java.io.IOException("reply lost")
            }
            HttpResponse(200, response)
        }
        try {
            val model = modelFor(transport)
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
            context.assets.open("lookup-playing.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        fixture.getJSONObject("game")
            .put("fen", "4r1k1/8/8/8/8/8/8/4K3 w - - 0 1")
            .put("inCheck", true)
        val submitted = java.util.concurrent.atomic.AtomicReference<String?>()
        val transport =
            ServiceTransport { method, _, _, body ->
                if (method == "POST") {
                    submitted.set(body)
                    throw java.io.IOException("reply lost")
                }
                HttpResponse(200, fixture.toString())
            }
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport)) } }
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
            context.assets.open("lookup-playing.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        fixture.getJSONObject("game").put("stake", 64)
        val transport = ServiceTransport { _, _, _, _ ->
            HttpResponse(200, fixture.toString())
        }
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport)) } }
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
            context.assets.open("lookup-playing.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        fixture.getJSONObject("game")
            .put("fen", "4k3/8/8/8/8/8/8/4K3 w - - 0 1")
            .put(
                "result",
                JSONObject().put("winner", JSONObject.NULL).put("reason", "insufficientMaterial")
                    .put("awardHalfPoints", JSONObject().put("white", 1).put("black", 1))
            )
        fixture.withFirstGameAward()
        val transport = ServiceTransport { _, _, _, _ ->
            HttpResponse(200, fixture.toString())
        }
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport)) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Draw · Insufficient material"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("status")
            .assertTextEquals("Draw · Insufficient material", "Each player earns ½ point.")
            .assertContentDescriptionEquals(
                "Draw · Insufficient material. Each player earns half a point."
            )
        rule.onNodeWithTag("square-e1").assertIsNotEnabled()
        rule.onNodeWithText("Offer double").assertDoesNotExist()
        rule.onNodeWithText("Next game").assertExists()
    }

    @Test
    fun openingBoardShowsTheConfirmedMatchScoreAndColours() {
        val fixture = fixtureResponse("lookup-playing.json")
        val transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, fixture.toString()) }
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport)) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(hasText("White to move")).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("You 0 points · Opponent 0 points · First to 15").assertExists()
        rule.onNodeWithText("Ada is White").assertExists()
        rule.onNodeWithText("You are White").assertDoesNotExist()
        rule.onNodeWithText("Grace is Black").assertExists()
        rule.onNodeWithText("Stake: 1 point").assertExists()
    }

    @Test
    fun nextGameConfirmsReadinessBeforeSwappingColoursAndKeepingThePlayersScore() {
        val lookup = java.util.concurrent.atomic.AtomicReference(
            fixtureResponse("lookup-between-games.json")
        )
        val transport = ServiceTransport { method, _, _, _ ->
            if (method == "POST") lookup.set(fixtureResponse("next-game-ready.json"))
            HttpResponse(200, lookup.get().toString())
        }
        val model = onlineGameViewModel(
            signIns = MemorySignInStore(signedInPlayer(name = "Ada Lovelace")),
            transport = transport
        )
        rule.setContent { CuteTheme { OnlineGameScreen(model) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(hasText("Next game")).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Ada not ready").assertExists()
        rule.onNodeWithText("Grace not ready").assertExists()
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
        rule.onNodeWithText("Next game").performScrollTo().performClick()
        rule.waitUntil(5000) {
            rule.onAllNodes(hasText("Ada ready")).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Ada not ready").assertDoesNotExist()
        rule.onNodeWithText("Grace not ready").assertExists()
        rule.onNodeWithText("Waiting for your opponent").assertExists()
        rule.onNodeWithText("Next game").assertDoesNotExist()
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()

        lookup.set(fixtureResponse("next-game-retry.json"))
        rule.waitUntil(6000) {
            rule.onAllNodes(hasText("Ada is Black")).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Grace is White").assertExists()
        rule.onNodeWithText("You 1 point · Opponent 0 points · First to 15").assertExists()
        rule.onNodeWithText("Stake: 1 point").assertExists()
        rule.onNodeWithText("Ada ready").assertDoesNotExist()
        rule.onNodeWithText("Grace not ready").assertDoesNotExist()
        rule.onNodeWithText("Next game").assertDoesNotExist()
        rule.onNodeWithTag("square-e2").assertContentDescriptionEquals("e2, White pawn")
    }

    @Test
    fun responderCanTakePendingDoubleWithoutMovingThePosition() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture = JSONObject(
            context.assets.open("lookup-playing.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        fixture.getJSONObject("game").put("seat", "black")
        fixture.getJSONObject("game").put("state", "awaitingDouble")
            .put("pendingDouble", JSONObject().put("offerer", "white").put("responder", "black"))
        val submitted = java.util.concurrent.atomic.AtomicReference<String?>()
        val transport =
            ServiceTransport { method, _, _, body ->
                if (method == "POST") {
                    submitted.set(body)
                    throw java.io.IOException("reply lost")
                }
                HttpResponse(200, fixture.toString())
            }
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport)) } }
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
            context.assets.open("lookup-playing.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        fixture.getJSONObject("game").put("state", "awaitingDouble")
            .put("pendingDouble", JSONObject().put("offerer", "white").put("responder", "black"))
        val submitted = java.util.concurrent.atomic.AtomicReference<String?>()
        val transport =
            ServiceTransport { method, _, _, body ->
                if (method == "POST") {
                    submitted.set(body)
                    throw java.io.IOException("reply lost")
                }
                HttpResponse(200, fixture.toString())
            }
        var model by mutableStateOf(modelFor(transport))
        rule.setContent { CuteTheme { OnlineGameScreen(model) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Waiting for Black to answer the double")
            )
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Take").assertDoesNotExist()
        rule.onNodeWithText("Decline").assertDoesNotExist()
        rule.onNodeWithText("Resign game").assertDoesNotExist()
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
        rule.runOnIdle {
            fixture.getJSONObject("game").put("seat", "black")
            model = modelFor(transport)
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
            context.assets.open("lookup-playing.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        fixture.getJSONObject("game").put(
            "result",
            JSONObject().put("winner", JSONObject.NULL).put("reason", "stalemate")
                .put("awardHalfPoints", JSONObject().put("white", 1).put("black", 1))
        )
        fixture.withFirstGameAward()
        val transport = ServiceTransport { _, _, _, _ ->
            HttpResponse(200, fixture.toString())
        }
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport)) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Draw · Stalemate"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Each player earns ½ point.").assertExists()
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
        rule.onNodeWithText("Offer double").assertDoesNotExist()
        rule.onNodeWithText("Next game").assertExists()
        rule.onNodeWithText("You ½ point · Opponent ½ point · First to 15")
            .assertContentDescriptionEquals(
                "You half a point · Opponent half a point · First to 15"
            )
        rule.onNodeWithText("Join another match").assertDoesNotExist()
    }

    @Test
    fun finishedBoardShowsResultAndAwardWithoutAnOfferRight() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture = JSONObject(
            context.assets.open("lookup-playing.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        fixture.getJSONObject("game")
            .put("fen", "rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3")
            .put("inCheck", true)
            .put("legalMoves", org.json.JSONArray())
            .put(
                "result",
                JSONObject().put("winner", "black").put("reason", "checkmate")
                    .put("awardHalfPoints", JSONObject().put("white", 0).put("black", 2))
            )
        fixture.withFirstGameAward()
        val transport = ServiceTransport { _, _, _, _ ->
            HttpResponse(200, fixture.toString())
        }
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport)) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Black wins · Checkmate"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Black earns 1 point.").assertExists()
        rule.onNodeWithText("Stake: 1 point").assertExists()
        // Offering is impossible once the Game has ended, so the board advertises no right to
        // offer beside the result, as the iOS board does.
        rule.onNodeWithText("Either player can offer").assertDoesNotExist()
        rule.onNodeWithText("Offer double").assertDoesNotExist()
        rule.onNodeWithText("Resign game").assertDoesNotExist()
        rule.onNodeWithTag("square-e8").assertIsNotEnabled()
    }

    @Test
    fun reachingTheTargetShowsTheMatchResultNotAnotherGame() {
        val lookup = java.util.concurrent.atomic.AtomicReference(
            fixtureResponse("lookup-playing.json")
        )
        val transport =
            ServiceTransport { _, _, _, _ -> HttpResponse(200, lookup.get().toString()) }
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport)) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(hasText("White to move")).fetchSemanticsNodes().isNotEmpty()
        }
        val final = fixtureResponse("lookup-between-games.json")
        val game = final.getJSONObject("game").put("state", "matchOver")
        game.getJSONObject("match")
            .put("ready", JSONObject.NULL)
            .put("scoreHalfPoints", JSONObject().put("white", 32).put("black", 1))
            .put("result", JSONObject().put("reason", "targetReached").put("winner", "white"))
        lookup.set(final)
        rule.waitUntil(5000) {
            rule.onAllNodes(hasText("You won the match")).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("You 16 points · Opponent ½ point · First to 15")
            .assertContentDescriptionEquals("You 16 points · Opponent half a point · First to 15")
        rule.onNodeWithText("Join another match").performScrollTo().assertExists()
        rule.onNodeWithText("Next game").assertDoesNotExist()
        rule.onNodeWithText("Leave match").assertDoesNotExist()
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
    }

    @Test
    fun resignationRequiresConfirmationAndCancelDoesNotSubmit() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture = JSONObject(
            context.assets.open("lookup-playing.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        val submitted = java.util.concurrent.atomic.AtomicReference<String?>()
        val transport =
            ServiceTransport { method, _, _, body ->
                if (method == "POST") {
                    submitted.set(body)
                    throw java.io.IOException("reply lost")
                }
                HttpResponse(200, fixture.toString())
            }
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport)) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("White to move"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Resign game").performScrollTo().performClick()
        rule.onNodeWithText("Resign this game? Your opponent earns 1 point.").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(null, submitted.get())
        rule.onNodeWithText("Resign game").performScrollTo().performClick()
        rule.onNodeWithText("Confirm").performClick()
        rule.waitUntil(5000) { submitted.get() != null }
        assertEquals("resign", JSONObject(submitted.get()!!).getString("kind"))
    }

    @Test
    fun confirmedResetExplainsRemovalAndOffersFreshJoin() {
        var joinRequested = false
        val transport = ServiceTransport { _, _, _, _ ->
            HttpResponse(410, "{\"error\":\"gameRemoved\"}")
        }
        rule.setContent {
            CuteTheme { OnlineGameScreen(modelFor(transport)) { joinRequested = true } }
        }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("This match is no longer available."))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Join match").performClick()
        rule.runOnIdle { assertTrue(joinRequested) }
    }

    @Test
    fun blackSeesItsCapturedNameAndColourWhileWaitingForAnOpponent() {
        val fixture = fixtureResponse("lookup-waiting.json")
        fixture.getJSONObject("game").put("seat", "black")
            .put("names", JSONObject().put("white", JSONObject.NULL).put("black", "Grace"))
        val transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, fixture.toString()) }
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport)) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(hasText("You are Black · Grace")).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Waiting for an opponent").assertExists()
        rule.onNodeWithText("Waiting for Black").assertDoesNotExist()
        rule.onNodeWithText("Ada is White").assertDoesNotExist()
    }

    @Test
    fun whiteSeesItsCapturedNameAndColourWhileWaitingForAnOpponent() {
        val fixture = fixtureResponse("lookup-waiting.json")
        val transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, fixture.toString()) }
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport)) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(hasText("Waiting for an opponent"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("You are White · Ada").assertExists()
        rule.onNodeWithText("You 0 points · Opponent 0 points · First to 15").assertDoesNotExist()
        rule.onNodeWithText("Ada is White").assertDoesNotExist()
        rule.onNodeWithText("You are White").assertDoesNotExist()
        rule.onNodeWithText("Waiting for Black").assertDoesNotExist()
        rule.onNodeWithText("Grace is Black").assertDoesNotExist()
    }

    @Test
    fun boardShowsTheOpponentsCapturedNameAndColourInPlayAndAfterTheFinish() {
        val fixture = fixtureResponse("lookup-playing.json")
        val transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, fixture.toString()) }
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport)) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(hasText("Grace is Black")).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("White to move").assertExists()

        fixture.getJSONObject("game").put("revision", 2).put(
            "result",
            JSONObject().put("winner", "white").put("reason", "resignation")
                .put("awardHalfPoints", JSONObject().put("white", 2).put("black", 0))
        )
        fixture.withFirstGameAward()
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitUntil(5000) {
            rule.onAllNodes(hasText("White wins · Resignation"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Grace is Black").assertExists()
    }

    @Test
    fun returningToForegroundDisablesMovesUntilRefreshConfirmsCurrentState() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture =
            JSONObject(
                context.assets.open("lookup-playing.json").bufferedReader().use {
                    it.readText()
                }
            )
        val reads = AtomicInteger()
        val refreshStarted = CountDownLatch(1)
        val release = CountDownLatch(1)
        val transport = ServiceTransport { _, _, _, _ ->
            if (reads.incrementAndGet() == 3) {
                refreshStarted.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
            HttpResponse(200, fixture.getJSONObject("response").toString())
        }
        try {
            val model = modelFor(transport)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(5000) { reads.get() >= 2 }
            rule.onNodeWithText("White to move").assertExists()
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
        val transport =
            ServiceTransport { method, _, _, _ ->
                if (method == "GET") {
                    HttpResponse(200, response("lookup-playing.json"))
                } else {
                    if (writes.incrementAndGet() == 1) throw java.io.IOException("reply lost")
                    HttpResponse(200, response("lost-reply-retry.json"))
                }
            }
        val model = modelFor(transport)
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
        val transport =
            ServiceTransport { method, _, _, body ->
                if (method == "GET") {
                    HttpResponse(200, response("lookup-playing.json"))
                } else {
                    submitted.add(body)
                    HttpResponse(200, response("move-accepted.json"))
                }
            }
        val actions = object : PendingActionStore {
            private var saved: SavedPendingAction? = null
            private var failClear = true
            override fun load() = saved
            override fun save(value: SavedPendingAction) {
                saved = value
            }
            override fun clear(pending: SavedPendingAction) {
                if (saved == pending && failClear) {
                    failClear = false
                    throw java.io.IOException("disk unavailable")
                }
                if (saved == pending) saved = null
            }
        }
        val model = onlineGameViewModel(
            signIns = MemorySignInStore(signedInPlayer()),
            transport = transport,
            actions = actions
        )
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
        assertEquals(null, actions.load())
    }

    @Test
    fun reopeningRetriesTheSamePersistedActionBeforeFetching() {
        val context = InstrumentationRegistry.getInstrumentation().context
        fun response(name: String) =
            JSONObject(context.assets.open(name).bufferedReader().use { it.readText() })
                .getJSONObject("response").toString()
        val submitted = java.util.Collections.synchronizedList(mutableListOf<String?>())
        val transport =
            ServiceTransport { method, _, _, body ->
                if (method == "GET") {
                    HttpResponse(200, response("lookup-playing.json"))
                } else {
                    submitted.add(body)
                    if (submitted.size == 1) throw java.io.IOException("reply lost")
                    HttpResponse(200, response("lost-reply-retry.json"))
                }
            }
        val signIns = MemorySignInStore(signedInPlayer())
        val actions = MemoryPendingActionStore()
        var model by mutableStateOf(
            onlineGameViewModel(signIns, transport, actions = actions)
        )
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
        val reopened = onlinePlayerRepository(
            signIns,
            MemoryRequestStore(),
            actions,
            transport
        )
        rule.runOnIdle {
            model = onlineGameViewModel(reopened)
        }
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Black to move")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(submitted[0], submitted[1])
        assertEquals(null, actions.load())
    }

    @Test
    fun failedPendingSaveNeverSendsTheMove() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture =
            JSONObject(
                context.assets.open("lookup-playing.json").bufferedReader().use {
                    it.readText()
                }
            )
        val writes = AtomicInteger()
        val transport =
            ServiceTransport { method, _, _, _ ->
                if (method == "POST") writes.incrementAndGet()
                HttpResponse(200, fixture.getJSONObject("response").toString())
            }
        val actions = object : PendingActionStore {
            override fun load(): SavedPendingAction? = null
            override fun save(value: SavedPendingAction): Unit =
                throw java.io.IOException("disk unavailable")
            override fun clear(pending: SavedPendingAction) = Unit
        }
        val model = onlineGameViewModel(
            signIns = MemorySignInStore(signedInPlayer()),
            transport = transport,
            actions = actions
        )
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
        val game = snapshot(
            "4k3/8/8/8/8/8/3Q4/4K3 w - - 0 1",
            state = Snapshot.State.AwaitingDouble,
            revision = 2,
            captures = Captures(
                listOf(PieceType.Pawn, PieceType.Pawn, PieceType.Knight),
                listOf(PieceType.Rook)
            ),
            pendingDouble = PendingDouble(Side.White, Side.Black)
        )
        rule.setContent { CuteTheme { OnlineBoard(game, Side.Black, true, {}) } }
        rule.onNodeWithTag("captures-White")
            .assertContentDescriptionEquals("Captured by White: 2 pawns, 1 knight")
        rule.onNodeWithTag("captures-Black")
            .assertContentDescriptionEquals("Captured by Black: 1 rook")
        rule.onNodeWithTag("advantage-White")
            .assertContentDescriptionEquals("White ahead by 9 in material")
    }

    @Test
    fun enPassantCommittedSnapshotShowsTheCapturedPawnAndAdvantage() {
        var game by mutableStateOf(snapshot("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 2"))
        rule.setContent { CuteTheme { OnlineBoard(game, Side.White, true, {}) } }
        rule.onNodeWithTag("advantage-White").assertDoesNotExist()
        rule.runOnIdle {
            game = game.copy(
                revision = 2,
                position = positionFromFen("4k3/8/3P4/8/8/8/8/4K3 b - - 0 2"),
                captures = Captures(white = listOf(PieceType.Pawn))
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
        var game by mutableStateOf(snapshot("4k3/8/8/8/8/8/3P4/4K3 w - - 0 1"))
        rule.setContent { CuteTheme { OnlineBoard(game, Side.White, true, {}) } }
        rule.onNodeWithTag(
            "captures-White"
        ).assertContentDescriptionEquals("Captured by White: none")
        rule.onNodeWithTag(
            "advantage-White"
        ).assertContentDescriptionEquals("White ahead by 1 in material")
        rule.runOnIdle {
            game = game.copy(
                revision = 2,
                position = positionFromFen("Q7/k7/8/8/8/8/8/4K3 b - - 0 1")
            )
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
                position = positionFromFen("k7/8/8/8/8/8/8/4K3 w - - 0 2"),
                captures = Captures(black = listOf(PieceType.Queen))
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
        val context = InstrumentationRegistry.getInstrumentation().context
        val response = JSONObject(
            context.assets.open("lookup-playing.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        response.getJSONObject("game").put("fen", "not a position")
        val transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, response.toString()) }
        val repository = onlinePlayerRepository(
            signIns = MemorySignInStore(signedInPlayer()),
            transport = transport
        )
        runBlocking { repository.load() }
        val model = OnlineGameViewModel(FIXTURE_MATCH_ID, repository)
        rule.setContent { CuteTheme { OnlineGameScreen(model) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Retry"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Couldn’t confirm the latest game state.").assertExists()
        rule.onNodeWithTag("board").assertDoesNotExist()
    }

    @Test
    fun staleActionIsExplainedAndRefreshedWithoutReplay() {
        val context = InstrumentationRegistry.getInstrumentation().context
        fun response(name: String) =
            JSONObject(context.assets.open(name).bufferedReader().use { it.readText() })
                .getJSONObject("response").toString()
        val writes = AtomicInteger()
        val transport =
            ServiceTransport { method, _, _, _ ->
                if (method == "GET") {
                    HttpResponse(
                        200,
                        response(
                            if (writes.get() ==
                                0
                            ) {
                                "lookup-playing.json"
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
        val model = modelFor(transport)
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
        val initial = response("lookup-playing.json")
        val moved = response("move-accepted.json")
        val submitted = java.util.Collections.synchronizedList(mutableListOf<String?>())
        val transport =
            ServiceTransport { method, _, _, body ->
                if (method == "GET") {
                    HttpResponse(200, initial)
                } else {
                    submitted.add(body)
                    if (submitted.size == 1) throw java.io.IOException("reply lost")
                    HttpResponse(200, moved)
                }
            }
        val model = modelFor(transport)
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
                context.assets.open("lookup-playing.json").bufferedReader().use {
                    it.readText()
                }
            )
        val reads = AtomicInteger()
        val transport = ServiceTransport { _, _, _, _ ->
            reads.incrementAndGet()
            HttpResponse(200, fixture.getJSONObject("response").toString())
        }
        val model = modelFor(transport)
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
        val initial = response("lookup-playing.json")
        val moved = response("move-accepted.json")
        val refreshStarted = CountDownLatch(1)
        val releaseOldRefresh = CountDownLatch(1)
        val reads = AtomicInteger()
        val transport =
            ServiceTransport { method, _, _, _ ->
                if (method == "POST") {
                    HttpResponse(200, moved)
                } else {
                    if (reads.incrementAndGet() == 3) {
                        refreshStarted.countDown()
                        releaseOldRefresh.await(10, TimeUnit.SECONDS)
                    }
                    HttpResponse(200, initial)
                }
            }
        try {
            val model = modelFor(transport)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(5000) { reads.get() >= 2 }
            rule.onNodeWithText("White to move").assertExists()
            rule.waitUntil(5000) { refreshStarted.count == 0L }
            rule.onNodeWithTag("square-e2").performClick()
            rule.onNodeWithTag("square-e4").performClick()
            rule.waitUntil(5000) {
                rule.onAllNodes(
                    androidx.compose.ui.test.hasText("Black to move")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            releaseOldRefresh.countDown()
            rule.waitUntil(5000) { reads.get() >= 4 }
            rule.onNodeWithText("Black to move").assertExists()
            rule.onNodeWithTag("square-e4").assertContentDescriptionEquals("e4, White pawn")
        } finally {
            releaseOldRefresh.countDown()
        }
    }

    @Test
    fun serverProvidedEnPassantIsOfferedAndIllegalTapDoesNotSubmit() {
        val game = snapshot(
            "7k/8/8/3pP3/8/8/8/7K w - d6 0 2",
            revision = 2,
            legalMoves = listOf(move("e5", "d6"))
        )
        var submitted: Move? = null
        rule.setContent { CuteTheme { OnlineBoard(game, Side.White, true, { submitted = it }) } }
        rule.onNodeWithTag("square-e5").performClick()
        rule.onNodeWithTag("square-e6").performClick()
        rule.runOnIdle { assertEquals(null, submitted) }
        rule.onNodeWithTag("square-e5").performClick()
        rule.onNodeWithTag("square-d6").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Legal destination")
        ).performClick()
        rule.runOnIdle { assertEquals(move("e5", "d6"), submitted) }
    }

    @Test
    fun serverProvidedCastlingDestinationsAreOffered() {
        val game = snapshot(
            "r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1",
            revision = 2,
            legalMoves = listOf(move("e1", "g1"), move("e1", "c1"))
        )
        var submitted: Move? = null
        rule.setContent { CuteTheme { OnlineBoard(game, Side.White, true, { submitted = it }) } }
        rule.onNodeWithTag("square-e1").performClick()
        rule.onNodeWithTag("square-c1").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Legal destination")
        )
        rule.onNodeWithTag("square-g1").performClick()
        rule.runOnIdle { assertEquals(move("e1", "g1"), submitted) }
    }

    @Test
    fun blackSeatStaysAtBottomAndCannotActOnWhitesTurn() {
        val game = snapshot(
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
            revision = 0,
            legalMoves = listOf(move("e2", "e4"))
        )
        var submitted: Move? = null
        rule.setContent { CuteTheme { OnlineBoard(game, Side.Black, true, { submitted = it }) } }
        val bottom = rule.onNodeWithTag("square-h8").fetchSemanticsNode().boundsInRoot
        val top = rule.onNodeWithTag("square-a1").fetchSemanticsNode().boundsInRoot
        assertTrue(bottom.top > top.top)
        assertTrue(bottom.left < top.left)
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
        rule.runOnIdle { assertEquals(null, submitted) }
    }

    /** As on the pass-and-play board: a heading, read out politely as it changes. */
    @Test
    fun statusIsAPoliteLiveHeading() {
        var game by mutableStateOf(snapshot("4k3/8/8/8/8/8/3P4/4K3 w - - 0 1"))
        rule.setContent { CuteTheme { OnlineBoard(game, Side.White, true, {}) } }
        rule.onNodeWithTag("status")
            .assertTextEquals("White to move")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Heading, Unit))
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
            )
        rule.runOnIdle {
            game = game.copy(
                revision = 2,
                position = positionFromFen("4k3/8/8/8/8/3P4/8/4K3 b - - 0 1")
            )
        }
        rule.onNodeWithTag("status").assertTextEquals("Black to move")
    }

    /** As on the pass-and-play board, the choices scroll so that each stays reachable. */
    @Test
    fun promotionChoicesScroll() {
        val game = snapshot(
            "7k/P7/8/8/8/8/8/7K w - - 0 1",
            legalMoves = listOf(PieceType.Queen, PieceType.Rook, PieceType.Bishop, PieceType.Knight)
                .map { move("a7", "a8", it) }
        )
        rule.setContent { CuteTheme { OnlineBoard(game, Side.White, true, {}) } }
        rule.onNodeWithTag("square-a7").performClick()
        rule.onNodeWithTag("square-a8").performClick()
        rule.onNode(hasScrollAction() and hasAnyDescendant(hasText("Knight"))).assertExists()
    }

    @Test
    fun promotionIsNotSubmittedUntilAChoiceAndCanBeCancelled() {
        val game = snapshot(
            "7k/P7/8/8/8/8/8/7K w - - 0 1",
            legalMoves = listOf(PieceType.Queen, PieceType.Rook, PieceType.Bishop, PieceType.Knight)
                .map { move("a7", "a8", it) }
        )
        var submitted: Move? = null
        rule.setContent { CuteTheme { OnlineBoard(game, Side.White, true, { submitted = it }) } }
        rule.onNodeWithTag("square-a7").performClick()
        rule.onNodeWithTag("square-a8").performClick()
        rule.onNodeWithText("Promote pawn").assertExists()
        rule.runOnIdle { assertEquals(null, submitted) }
        rule.onNodeWithText("Cancel").performClick()
        rule.runOnIdle { assertEquals(null, submitted) }
        rule.onNodeWithTag("square-a7").performClick()
        rule.onNodeWithTag("square-a8").performClick()
        rule.onNodeWithText("Knight").performClick()
        rule.runOnIdle { assertEquals(move("a7", "a8", PieceType.Knight), submitted) }
    }

    @Test
    fun selectingAndMovingUsesOnlyServerLegalDestinations() {
        val fixture = JSONObject(
            InstrumentationRegistry.getInstrumentation().context.assets.open(
                "lookup-playing.json"
            )
                .bufferedReader().use { it.readText() }
        )
        val client = OnlineServiceClient(
            "https://example.test",
            ServiceTransport { _, _, _, _ ->
                HttpResponse(200, fixture.getJSONObject("response").toString())
            }
        )
        val game = (client.lookup("player-token") as ServiceReply.Game).game
        var submitted: Move? = null
        rule.setContent {
            CuteTheme { OnlineBoard(game, Side.White, true, { submitted = it }) }
        }
        rule.onNodeWithText("White to move").assertExists()
        rule.onNodeWithTag(
            "square-e2"
        ).assertContentDescriptionEquals("e2, White pawn").performClick()
        rule.onNodeWithTag("square-e4").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Legal destination")
        ).performClick()
        rule.runOnIdle { assertEquals(move("e2", "e4"), submitted) }
    }
}
