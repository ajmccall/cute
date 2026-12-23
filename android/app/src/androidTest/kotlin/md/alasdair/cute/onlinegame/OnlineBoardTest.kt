package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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
import md.alasdair.cute.DestinationWithUp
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

    /** Waits, at most five seconds, for the band above's headline to read [text]. */
    private fun awaitHeadline(text: String) = rule.waitUntil(5000) {
        rule.onAllNodes(hasTestTag("status") and hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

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
        rule.setContent {
            CuteTheme { OnlineGameScreen(model, onCancel = { cancelled = true }, onHome = {}) }
        }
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
        rule.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Your waiting game expired."))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Play again").assertExists()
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
            repository.matchmake(OnlineTarget.Fifteen)
        }
        val model = OnlineGameViewModel(FIXTURE_MATCH_ID, repository)
        rule.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
        rule.waitUntil(5000) { model.uiState.value.connection == Connection.Disconnected }
        board.status().assertTextEquals("Couldn’t confirm the latest game state.")
            .assert(hasContentDescription("Last confirmed position", substring = true))
        rule.onNodeWithTag("clock-White").assertExists()
        rule.onNodeWithContentDescription("Paused").assertDoesNotExist()
        rule.onNodeWithText("Retry").assertExists()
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
            rule.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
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
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport), onHome = {}) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Your move"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        board.doubleTapCube()
        rule.waitUntil(5000) { submitted.get() != null }
        assertEquals("offerDouble", JSONObject(submitted.get()!!).getString("kind"))
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Retry"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        board.cube().assertContentDescriptionEquals("Doubling cube at 1, free.")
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
            rule.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
            rule.waitUntil(5000) {
                rule.onAllNodes(androidx.compose.ui.test.hasText("Your move"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            board.doubleTapCube()
            rule.waitUntil(5000) { submitted.count == 0L }
            board.status().assertTextEquals("Checking your action…")
                .assertContentDescriptionEquals("Checking your action…")
            rule.onNodeWithContentDescription("Not confirmed").assertExists()
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()
            board.assertCubeAction("Offer double", present = false)
            rule.onNodeWithText("Resign").assertIsNotEnabled()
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
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport), onHome = {}) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(hasTestTag("status") and hasContentDescription("Your move. Check."))
                .fetchSemanticsNodes().isNotEmpty()
        }
        board.performCubeAction("Offer double")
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
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport), onHome = {}) } }
        awaitHeadline("Your move")
        board.cube().assertContentDescriptionEquals("Doubling cube at 64, free.")
        board.assertCubeAction("Offer double", present = false)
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
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport), onHome = {}) } }
        awaitHeadline("Draw: ½ point each")
        board.status().assertContentDescriptionEquals(
            "Game over. Draw: half a point each. Insufficient material. Grace not ready, Ada not ready."
        )
        rule.onNodeWithTag("square-e1").assertIsNotEnabled()
        board.cube()
            .assertContentDescriptionEquals("Final stake 1, shared: half a point each.")
        board.assertCubeAction("Offer double", present = false)
        rule.onNodeWithText("Next game").assertExists()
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
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport), onHome = {}) } }
        awaitHeadline("White doubles to 2.")
        rule.onNodeWithText("Play for 2 points").assertExists()
        rule.onNodeWithText("Lose 1 point").assertExists()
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
        rule.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(
                hasTestTag("status") and
                    hasContentDescription("Waiting for Black. You doubled to 2.")
            )
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Take").assertDoesNotExist()
        rule.onNodeWithText("Decline").assertDoesNotExist()
        rule.onNodeWithText("Resign").assertIsNotEnabled()
        board.assertCubeAction("Take", present = false)
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
        rule.runOnIdle {
            fixture.getJSONObject("game").put("seat", "black")
            model = modelFor(transport)
        }
        awaitHeadline("White doubles to 2.")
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
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport), onHome = {}) } }
        awaitHeadline("Draw: ½ point each")
        board.status().assertContentDescriptionEquals(
            "Game over. Draw: half a point each. Stalemate. Grace not ready, Ada not ready."
        )
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
        board.assertCubeAction("Offer double", present = false)
        rule.onNodeWithText("Next game").assertExists()
        rule.onNodeWithText("Play again").assertDoesNotExist()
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
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport), onHome = {}) } }
        awaitHeadline("Black wins 1 point")
        board.status().assertContentDescriptionEquals(
            "Game over. Black wins 1 point. Checkmate. Grace not ready, Ada not ready."
        )
        // The cube shows the final stake on the winner's strip, and can no longer be offered.
        board.cube().assertContentDescriptionEquals("Final stake 1, to Black.")
        board.assertCubeAction("Offer double", present = false)
        rule.onNodeWithText("Resign").assertIsNotEnabled()
        rule.onNodeWithTag("square-e8").assertIsNotEnabled()
    }

    /**
     * Each Player's confirmed total sits on their own strip after the name, without units, and
     * is read with the name and its units (online-game#C42).
     */
    @Test
    fun openingBoardShowsTheConfirmedMatchScoreAndColours() {
        val fixture = fixtureResponse("lookup-playing.json")
        val transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, fixture.toString()) }
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport), onHome = {}) } }
        awaitHeadline("Your move")

        rule.assertTotal(Side.White, "0", "You, White, 0 points")
        rule.assertTotal(Side.Black, "0", "Grace is Black, 0 points")
        rule.onNodeWithText("You are White").assertDoesNotExist()
    }

    /**
     * Between games both Players' readiness is the caption under the result's reason, by
     * captured name; your Next game makes the headline Waiting for your opponent, and once
     * both are ready the next game starts with the colours swapped and the totals kept
     * (online-game#C44, C45).
     */
    @Test
    fun nextGameConfirmsReadinessBeforeSwappingColoursAndKeepingThePlayersScore() {
        val lookup = java.util.concurrent.atomic.AtomicReference(
            fixtureResponse("lookup-between-games.json")
        )
        val transport = ServiceTransport { method, _, _, _ ->
            if (method == "POST") lookup.set(fixtureResponse("next-game-ready.json"))
            HttpResponse(200, lookup.get().toString())
        }
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport), onHome = {}) } }
        awaitHeadline("You win 1 point")
        board.status().assert(
            hasContentDescription(
                "Game over. You win 1 point. Automatic double: you continued, Black stopped. " +
                    "Grace not ready, Ada not ready."
            )
        )
        rule.assertTotal(Side.White, "1", "You, White, 1 point")
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()

        rule.onNodeWithText("Next game").performScrollTo().performClick()
        awaitHeadline("Waiting for your opponent")
        board.status().assert(
            hasContentDescription("Grace not ready, Ada ready.", substring = true)
        )
        rule.onNodeWithText("Next game").assertDoesNotExist()
        rule.onNodeWithText("Leave match").assertExists()
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()

        lookup.set(fixtureResponse("next-game-retry.json"))
        awaitHeadline("White to move")
        rule.assertTotal(Side.Black, "1", "You, Black, 1 point")
        rule.assertTotal(Side.White, "0", "Grace is White, 0 points")
        board.status().assert(hasContentDescription("White to move."))
        rule.onNodeWithText("Next game").assertDoesNotExist()
        rule.onNodeWithText("Leave match").assertDoesNotExist()
        rule.onNodeWithTag("square-e2").assertContentDescriptionEquals("e2, White pawn")
    }

    @Test
    fun reachingTheTargetShowsTheMatchResultNotAnotherGame() {
        val lookup = java.util.concurrent.atomic.AtomicReference(
            fixtureResponse("lookup-playing.json")
        )
        val transport =
            ServiceTransport { _, _, _, _ -> HttpResponse(200, lookup.get().toString()) }
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport), onHome = {}) } }
        awaitHeadline("Your move")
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
        rule.assertTotal(Side.White, "16", "You, White, 16 points")
        rule.assertTotal(Side.Black, "½", "Grace is Black, half a point")
        rule.onNodeWithText("Play again").performScrollTo().assertExists()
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
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport), onHome = {}) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Your move"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Resign").performScrollTo().performClick()
        rule.onNodeWithText("Resign as White?").assertExists()
        rule.onNodeWithText("Black wins 1 point and the game.").assertExists()
        rule.onNodeWithTag("keep-playing").performClick()
        rule.onNodeWithTag("confirmation").assertDoesNotExist()
        assertEquals(null, submitted.get())
        rule.onNodeWithText("Resign").performScrollTo().performClick()
        rule.onNodeWithTag("confirm-action").assertTextEquals("Resign").performClick()
        rule.waitUntil(5000) { submitted.get() != null }
        assertEquals("resign", JSONObject(submitted.get()!!).getString("kind"))
    }

    @Test
    fun confirmedResetExplainsRemovalAndOffersAFreshChoice() {
        var playedAgain = false
        val transport = ServiceTransport { _, _, _, _ ->
            HttpResponse(410, "{\"error\":\"gameRemoved\"}")
        }
        rule.setContent {
            CuteTheme {
                OnlineGameScreen(modelFor(transport), onPlayAgain = {
                    playedAgain = true
                }, onHome = {})
            }
        }
        rule.waitUntil(5000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("This match is no longer available."))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Play again").performClick()
        rule.runOnIdle { assertTrue(playedAgain) }
    }

    /**
     * C32: while waiting, the confirmed target, waiting message, explanation and Cancel
     * waiting show; neither the board nor the assigned colour is shown or announced.
     */
    @Test
    fun waitingShowsTheConfirmedTargetExplanationAndCancelWithoutColourOrBoard() {
        val fixture = fixtureResponse("lookup-waiting.json")
        fixture.getJSONObject("game").put("seat", "black")
            .put("names", JSONObject().put("white", JSONObject.NULL).put("black", "Grace"))
            .getJSONObject("match").put("target", 1)
        val transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, fixture.toString()) }
        rule.setContent {
            CuteTheme {
                DestinationWithUp(
                    onUp = {},
                    content = { OnlineGameScreen(modelFor(transport), onHome = {}) }
                )
            }
        }
        rule.waitUntil(5000) {
            rule.onAllNodes(hasText("Waiting for an opponent"))
                .fetchSemanticsNodes().isNotEmpty()
        }

        rule.onNodeWithTag("title").assertTextEquals("Match to 1")
            .assertContentDescriptionEquals("Match to 1 point")
        rule.onNodeWithText("Waiting for an opponent").assertExists()
        rule.onNodeWithText("We’ll keep looking for up to 24 hours, even if you leave.")
            .assertExists()
        rule.onNodeWithText("Cancel waiting").assertExists()
        rule.onNodeWithText("Grace", substring = true).assertDoesNotExist()
        rule.onAllNodes(hasText("Black", substring = true)).assertCountEquals(0)
        rule.onAllNodes(hasText("White", substring = true)).assertCountEquals(0)
        rule.onNodeWithText("You are Black").assertDoesNotExist()
        rule.onNodeWithTag("board").assertDoesNotExist()
        rule.onNodeWithText("Waiting for Black").assertDoesNotExist()
    }

    /** C62, C42: a target-one match shows its target and names the match in resign and decline. */
    @Test
    fun targetOneMatchDrivesTheTitleResignationAndDeclineConsequences() {
        val start = fixtureResponse("lookup-playing.json").also { response ->
            response.getJSONObject("game").getJSONObject("match").put("target", 1)
        }
        val offered = JSONObject(start.toString()).also { response ->
            response.getJSONObject("game")
                .put("seat", "black")
                .put("state", "awaitingDouble")
                .put("offerDrawAvailable", false)
                .put(
                    "pendingDouble",
                    JSONObject().put("offerer", "white").put("responder", "black")
                )
        }
        var current by mutableStateOf(start.toString())
        val transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, current) }
        val model = modelFor(transport)
        rule.setContent {
            CuteTheme {
                DestinationWithUp(
                    onUp = {},
                    content = { OnlineGameScreen(model, onHome = {}) }
                )
            }
        }
        awaitHeadline("Your move")
        rule.onNodeWithTag("title").assertTextEquals("Match to 1")
            .assertContentDescriptionEquals("Match to 1 point")
        rule.assertTotal(Side.White, "0", "You, White, 0 points")

        rule.onNodeWithText("Resign").performScrollTo().performClick()
        rule.onNodeWithText("Resign as White?").assertExists()
        rule.onNodeWithText("Black wins 1 point and the match.").assertExists()
        rule.onNodeWithTag("keep-playing").performClick()

        rule.runOnIdle {
            current = offered.toString()
            model.retry()
        }
        awaitHeadline("White doubles to 2.")
        rule.onNodeWithText("Play for 2 points").assertExists()
        rule.onNodeWithText("Lose 1 point and the match").assertExists()
        rule.onNodeWithTag("title").assertTextEquals("Match to 1")
    }

    /** C62: at seven points an award below the target loses the game and at it loses the match. */
    @Test
    fun targetSevenMatchDistinguishesALostGameFromALostMatch() {
        fun offeredAt(scoreHalfPointsWhite: Int) =
            fixtureResponse("lookup-playing.json").also { response ->
                response.getJSONObject("game")
                    .put("seat", "black")
                    .put("state", "awaitingDouble")
                    .put("offerDrawAvailable", false)
                    .put(
                        "pendingDouble",
                        JSONObject().put("offerer", "white").put("responder", "black")
                    )
                    .getJSONObject("match")
                    .put("target", 7)
                    .put(
                        "scoreHalfPoints",
                        JSONObject().put("white", scoreHalfPointsWhite).put("black", 0)
                    )
            }
        var current by mutableStateOf(offeredAt(10).toString())
        val transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, current) }
        val model = modelFor(transport)
        rule.setContent {
            CuteTheme {
                DestinationWithUp(
                    onUp = {},
                    content = { OnlineGameScreen(model, onHome = {}) }
                )
            }
        }
        awaitHeadline("White doubles to 2.")
        rule.onNodeWithTag("title").assertTextEquals("Match to 7").assertContentDescriptionEquals(
            "Match to 7 points"
        )
        rule.onNodeWithText("Lose 1 point").assertExists()
        rule.onNodeWithText("Lose 1 point and the match").assertDoesNotExist()

        rule.runOnIdle {
            current = offeredAt(12).toString()
            model.retry()
        }
        rule.waitUntil(5000) {
            rule.onAllNodes(hasText("Lose 1 point and the match"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Lose 1 point and the match").assertExists()
    }

    /**
     * C62, C43, C48: from 0–0 at target one, a draw at stake one stays between games at ½–½,
     * a draw at stake two draws the match at 1–1, and an award past the target shows in full.
     */
    @Test
    fun targetOneDrawsAndAnAwardPastTheTargetShowTheirFullOutcomes() {
        val between = fixtureResponse("lookup-between-games.json").also { response ->
            response.getJSONObject("game")
                .put("state", "betweenGames")
                .put(
                    "result",
                    JSONObject().put("winner", JSONObject.NULL).put("reason", "agreedDraw")
                        .put("awardHalfPoints", JSONObject().put("white", 1).put("black", 1))
                )
                .put("automaticOutcome", JSONObject.NULL)
                .getJSONObject("match")
                .put("target", 1)
                .put("scoreHalfPoints", JSONObject().put("white", 1).put("black", 1))
                .put("ready", JSONObject().put("white", false).put("black", false))
        }
        val drawn = fixtureResponse("lookup-match-over.json").also { response ->
            response.getJSONObject("game")
                .put("seat", "white")
                .put("state", "matchOver")
                .put("stake", 2)
                .put("names", JSONObject().put("white", "Ada").put("black", "Grace"))
                .put(
                    "result",
                    JSONObject().put("winner", JSONObject.NULL).put("reason", "agreedDraw")
                        .put("awardHalfPoints", JSONObject().put("white", 2).put("black", 2))
                )
                .getJSONObject("match")
                .put("target", 1)
                .put("scoreHalfPoints", JSONObject().put("white", 2).put("black", 2))
                .put(
                    "result",
                    JSONObject().put("winner", JSONObject.NULL).put("reason", "targetReached")
                )
        }
        val beyond = fixtureResponse("lookup-match-over.json").also { response ->
            response.getJSONObject("game")
                .put("seat", "white")
                .put("state", "matchOver")
                .put("stake", 2)
                .put("names", JSONObject().put("white", "Ada").put("black", "Grace"))
                .put(
                    "result",
                    JSONObject().put("winner", "white").put("reason", "resignation")
                        .put("awardHalfPoints", JSONObject().put("white", 4).put("black", 0))
                )
                .getJSONObject("match")
                .put("target", 1)
                .put("scoreHalfPoints", JSONObject().put("white", 4).put("black", 0))
                .put("result", JSONObject().put("winner", "white").put("reason", "targetReached"))
        }
        var current by mutableStateOf(between.toString())
        val transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, current) }
        val model = modelFor(transport)
        rule.setContent {
            CuteTheme {
                DestinationWithUp(
                    onUp = {},
                    content = { OnlineGameScreen(model, onHome = {}) }
                )
            }
        }
        awaitHeadline("Draw: ½ point each")
        rule.onNodeWithTag("title").assertTextEquals("Match to 1")
        rule.assertTotal(Side.White, "½", "You, White, half a point")
        rule.assertTotal(Side.Black, "½", "Grace is Black, half a point")
        rule.onNodeWithText("Next game").performScrollTo().assertExists()

        rule.runOnIdle {
            current = drawn.toString()
            model.retry()
        }
        awaitHeadline("Match drawn")
        rule.onNodeWithTag("title").assertTextEquals("Match to 1")
        rule.assertTotal(Side.White, "1", "You, White, 1 point")
        rule.assertTotal(Side.Black, "1", "Grace is Black, 1 point")
        rule.onNodeWithText("Next game").assertDoesNotExist()
        rule.onNodeWithText("Play again").performScrollTo().assertExists()

        rule.runOnIdle {
            current = beyond.toString()
            model.retry()
        }
        awaitHeadline("You won the match")
        rule.onNodeWithTag("title").assertTextEquals("Match to 1")
        rule.assertTotal(Side.White, "2", "You, White, 2 points")
        rule.assertTotal(Side.Black, "0", "Grace is Black, 0 points")
        rule.onNodeWithText("Play again").performScrollTo().assertExists()
        rule.onNodeWithText("Next game").assertDoesNotExist()
    }

    /** C61: the confirmed target and totals survive Next game and the colour swap. */
    @Test
    fun confirmedTargetSurvivesNextGameAndColourSwap() {
        fun atSeven(response: JSONObject) = response.also {
            it.getJSONObject("game").getJSONObject("match").put("target", 7)
        }
        val lookup = java.util.concurrent.atomic.AtomicReference(
            atSeven(fixtureResponse("lookup-between-games.json"))
        )
        val transport = ServiceTransport { method, _, _, _ ->
            if (method == "POST") lookup.set(atSeven(fixtureResponse("next-game-retry.json")))
            HttpResponse(200, lookup.get().toString())
        }
        val model = modelFor(transport)
        rule.setContent {
            CuteTheme {
                DestinationWithUp(
                    onUp = {},
                    content = { OnlineGameScreen(model, onHome = {}) }
                )
            }
        }
        awaitHeadline("You win 1 point")
        rule.onNodeWithTag("title").assertTextEquals("Match to 7")
            .assertContentDescriptionEquals("Match to 7 points")

        rule.onNodeWithText("Next game").performScrollTo().performClick()
        lookup.set(atSeven(fixtureResponse("next-game-retry.json")))
        awaitHeadline("White to move")

        rule.onNodeWithTag("title").assertTextEquals("Match to 7")
            .assertContentDescriptionEquals("Match to 7 points")
        rule.assertTotal(Side.Black, "1", "You, Black, 1 point")
        rule.assertTotal(Side.White, "0", "Grace is White, 0 points")
    }

    @Test
    fun boardShowsTheOpponentsCapturedNameAndColourInPlayAndAfterTheFinish() {
        val fixture = fixtureResponse("lookup-playing.json")
        val transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, fixture.toString()) }
        rule.setContent { CuteTheme { OnlineGameScreen(modelFor(transport), onHome = {}) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(hasContentDescription("Grace is Black, 0 points")).fetchSemanticsNodes()
                .isNotEmpty()
        }
        board.status().assertTextEquals("Your move")

        fixture.getJSONObject("game").put("revision", 2).put(
            "result",
            JSONObject().put("winner", "white").put("reason", "resignation")
                .put("awardHalfPoints", JSONObject().put("white", 2).put("black", 0))
        )
        fixture.withFirstGameAward()
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        awaitHeadline("You win 1 point")
        rule.onNodeWithContentDescription("Grace is Black, 0 points").assertExists()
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
            rule.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
            rule.waitUntil(5000) { reads.get() >= 2 }
            board.status().assertTextEquals("Your move")
            rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            rule.waitUntil(5000) { refreshStarted.count == 0L }
            board.status().assertTextEquals("Checking game…")
                .assert(hasContentDescription("Last confirmed position", substring = true))
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()
            release.countDown()
            rule.waitUntil(5000) {
                rule.onAllNodes(hasTestTag("status") and hasText("Checking game…"))
                    .fetchSemanticsNodes().isEmpty()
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
        rule.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Your move")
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
        rule.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Your move")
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
        rule.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Your move")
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
        rule.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Your move")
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
        rule.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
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
        rule.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Your move")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("square-e2").performClick()
        rule.onNodeWithTag("square-e4").performClick()
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Action not applied.")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        // The refreshed position, with the rejection still said above it.
        rule.waitUntil(5000) {
            rule.onAllNodes(hasTestTag("square-e4") and hasContentDescription("e4, White pawn"))
                .fetchSemanticsNodes().isNotEmpty()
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
        rule.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
        rule.waitUntil(5000) {
            rule.onAllNodes(
                androidx.compose.ui.test.hasText("Your move")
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
        rule.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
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
            rule.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
            rule.waitUntil(5000) { reads.get() >= 2 }
            board.status().assertTextEquals("Your move")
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
            rule.onAllNodes(hasTestTag("status") and hasText("Your move")).assertCountEquals(0)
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
            .assertTextEquals("Your move")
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

    /** As on the pass-and-play board, the four choices appear over the board. */
    @Test
    fun promotionChoicesAppearOverTheBoard() {
        val game = snapshot(
            "7k/P7/8/8/8/8/8/7K w - - 0 1",
            legalMoves = listOf(PieceType.Queen, PieceType.Rook, PieceType.Bishop, PieceType.Knight)
                .map { move("a7", "a8", it) }
        )
        rule.setContent { CuteTheme { OnlineBoard(game, Side.White, true, {}) } }
        rule.onNodeWithTag("square-a7").performClick()
        rule.onNodeWithTag("square-a8").performClick()
        rule.onNodeWithTag("promotion").assertExists()
        for (choice in listOf("Queen", "Rook", "Bishop", "Knight")) {
            rule.onNodeWithContentDescription(choice).assertExists()
        }
        board.status().assertTextEquals("Promote pawn")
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
        rule.onNodeWithText("Cancel: keep the pawn on a7").performClick()
        rule.runOnIdle { assertEquals(null, submitted) }
        rule.onNodeWithTag("promotion").assertDoesNotExist()
        rule.onNodeWithTag("square-a7").performClick()
        rule.onNodeWithTag("square-a8").performClick()
        rule.onNodeWithContentDescription("Knight").performClick()
        rule.runOnIdle { assertEquals(move("a7", "a8", PieceType.Knight), submitted) }
    }

    @Test
    fun backCancelsThePromotionChoiceAsCancelDoes() {
        val game = snapshot(
            "7k/P7/8/8/8/8/8/7K w - - 0 1",
            legalMoves = listOf(PieceType.Queen, PieceType.Rook, PieceType.Bishop, PieceType.Knight)
                .map { move("a7", "a8", it) }
        )
        var submitted: Move? = null
        rule.setContent { CuteTheme { OnlineBoard(game, Side.White, true, { submitted = it }) } }
        rule.onNodeWithTag("square-a7").performClick()
        rule.onNodeWithTag("square-a8").performClick()
        rule.onNodeWithTag("promotion").assertExists()
        androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            .pressBack()
        rule.onNodeWithTag("promotion").assertDoesNotExist()
        board.status().assertTextEquals("Your move")
        rule.runOnIdle { assertEquals(null, submitted) }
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
        board.status().assertTextEquals("Your move")
        rule.onNodeWithTag(
            "square-e2"
        ).assertContentDescriptionEquals("e2, White pawn").performClick()
        rule.onNodeWithTag("square-e4").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Legal destination")
        ).performClick()
        rule.runOnIdle { assertEquals(move("e2", "e4"), submitted) }
    }
}

/** The online board alone, from [seat]'s phone, current unless told otherwise. */
@Composable
private fun OnlineBoard(game: Snapshot, seat: Side, current: Boolean, onMove: (Move) -> Unit) =
    OnlineBoardScreen(
        OnlineGameState(
            game = game,
            seat = seat,
            connection = if (current) Connection.Current else Connection.Disconnected
        ),
        OnlineActions(onMove = onMove, onHome = {})
    )
