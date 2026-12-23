package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Collections
import kotlin.math.roundToInt
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.ui.theme.CuteColors
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The online board's cube, strips, headline and band below from each phone's point of view
 * (online-game#C6, C9, C10, C35, C36, C39), over the shared contract's own fixtures with the
 * service's reply to each action.
 */
@RunWith(AndroidJUnit4::class)
class OnlineCubeBoardTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)
    private val haptics = Collections.synchronizedList(mutableListOf<HapticFeedbackType>())
    private val posted = Collections.synchronizedList(mutableListOf<JSONObject>())
    private var homeTaps = 0

    @Before fun enableAccessibilityChecks() = board.enableAccessibilityChecks()

    @After fun cleanup() = board.cleanUp()

    @Test
    fun eachPhoneStartsWithAFreeCubeAtOneOnItsOwnStripAndTheHeadlineFromItsSide() {
        show(playing(Side.Black))

        awaitHeadline("White to move")
        rule.onAllNodesWithTag("cube").assertCountEquals(1)
        board.cube().assertContentDescriptionEquals("Doubling cube at 1, free.")
        assertInside("cube", "strip-Black")
        assertBelow("strip-Black", "board")
        // Not this seat's turn: the cube can't be offered, but Resign is live (C46).
        board.assertCubeAction("Offer double", present = false)
        rule.onNodeWithText("Resign").assertIsEnabled()
        assertNoTags()
    }

    @Test
    fun yourTurnSaysYourMoveAndTheCubeOnYourStripIsLive() {
        show(playing(Side.White))

        awaitHeadline("Your move")
        assertInside("cube", "strip-White")
        assertBelow("strip-White", "board")
        board.assertCubeAction("Offer double")
        board.cube().assertHasClickAction()
        assertNoTags()
        rule.onNodeWithText("Resign").assertIsEnabled()
    }

    @Test
    fun checkSitsUnderTheHeadlineOnEitherPhone() {
        val inCheck = playing(Side.Black).also {
            it.put("fen", "4r1k1/8/8/8/8/8/8/4K3 w - - 0 1").put("inCheck", true)
                .put("legalMoves", JSONArray())
        }
        show(inCheck)

        board.awaitStatus("White to move. Check.")
        board.status().assertTextEquals("White to move")
    }

    @Test
    fun doubleTappingTheLiveCubeOffersWithOneHapticAndBothPhonesShowTheOfferInTheCentre() {
        val game = playing(Side.White)
        show(game) { action ->
            assertEquals("offerDouble", action.getString("kind"))
            offered(game)
        }
        awaitHeadline("Your move")

        board.doubleTapCube()

        board.awaitStatus("Waiting for Black. You doubled to 2.")
        assertEquals(listOf(HapticFeedbackType.Confirm), haptics.toList())
        board.cube().assertContentDescriptionEquals(
            "Doubling cube at 2, in the middle of the board, offered."
        )
        assertInside("cube", "board")
        // Only the responder answers; the offerer can't move, resign, offer again or withdraw.
        board.assertCubeAction("Take", present = false)
        board.assertCubeAction("Offer double", present = false)
        rule.onNodeWithText("Take").assertDoesNotExist()
        rule.onNodeWithText("Resign").assertIsNotEnabled()
        board.square("e2").assertIsNotEnabled()
        assertNoTags()
    }

    @Test
    fun draggingTheLiveCubeOntoTheBoardOffers() {
        val game = playing(Side.White)
        show(game) { offered(game) }
        awaitHeadline("Your move")

        board.dragCube(board.centreOf("board"))

        board.awaitStatus("Waiting for Black. You doubled to 2.")
        assertEquals("offerDouble", posted.single().getString("kind"))
        assertEquals(listOf(HapticFeedbackType.Confirm), haptics.toList())
    }

    @Test
    fun theCubeGoesBackWhenTheConnectionDropsMidDragAndDragsAgainOnReconnecting() {
        val game = playing(Side.White)
        val model = show(game) { offered(game) }
        awaitHeadline("Your move")
        disconnect(model)
        val atHome = listOf("cube", "board").map(::picture)
        reconnect(model)

        holdCubeOverBoard()
        assertFalse("the cube follows the finger", atHome[0].contentEquals(picture("cube")))
        disconnect(model)

        assertTrue("the cube is on its strip", atHome[0].contentEquals(picture("cube")))
        assertTrue("nothing is over the board", atHome[1].contentEquals(picture("board")))
        board.cube().performTouchInput { up() }
        rule.waitForIdle()
        assertTrue("nothing was offered", posted.isEmpty())
        assertTrue("no haptic", haptics.isEmpty())

        reconnect(model)
        board.dragCube(board.centreOf("board"))
        board.awaitStatus("Waiting for Black. You doubled to 2.")
    }

    /** As when Android takes the drag as a back swipe, which the player then cancels. */
    @Test
    fun theCubeGoesBackWhenAndroidCancelsTheDragAndTheNextDragOffers() {
        val game = playing(Side.White)
        show(game) { offered(game) }
        awaitHeadline("Your move")
        rule.waitForIdle()
        val atHome = listOf("cube", "board").map(::picture)

        holdCubeOverBoard()
        board.cube().performTouchInput { cancel() }
        rule.waitForIdle()

        assertTrue("the cube is on its strip", atHome[0].contentEquals(picture("cube")))
        assertTrue("nothing is over the board", atHome[1].contentEquals(picture("board")))
        assertTrue("nothing was offered", posted.isEmpty())
        assertTrue("no haptic", haptics.isEmpty())

        board.dragCube(board.centreOf("board"))
        board.awaitStatus("Waiting for Black. You doubled to 2.")
    }

    /** Drags the cube to the middle of the board and keeps the finger down. */
    private fun holdCubeOverBoard() {
        val overBoard = board.centreOf("board") - board.centreOf("cube")
        board.cube().performTouchInput {
            down(center)
            repeat(10) { moveBy(overBoard / 10f) }
        }
        rule.waitForIdle()
    }

    private fun disconnect(model: OnlineGameViewModel) {
        failing = true
        rule.runOnIdle { model.retry() }
        awaitHeadline("Couldn’t confirm the latest game state.")
        rule.waitForIdle()
    }

    private fun reconnect(model: OnlineGameViewModel) {
        failing = false
        rule.runOnIdle { model.retry() }
        awaitHeadline("Your move")
        rule.waitForIdle()
    }

    /** What is drawn where the element tagged [tag] is, including anything over it. */
    private fun picture(tag: String): IntArray =
        rule.onNodeWithTag(tag).captureToImage().toPixelMap().buffer

    @Test
    fun theResponderSeesTheOfferWithTakeAndDeclineInTheAnswerRowAndOnTheCube() {
        show(offered(playing(Side.Black)))

        awaitHeadline("White doubles to 2.")
        rule.onNodeWithText("Play for 2 points").assertExists()
        rule.onNodeWithText("Lose 1 point").assertExists()
        board.cube().assertContentDescriptionEquals(
            "Doubling cube at 2, in the middle of the board, offered."
        )
        board.assertCubeAction("Take")
        board.assertCubeAction("Decline")
        rule.onNodeWithText("Resign").assertIsNotEnabled()
        assertBelow("Take", "actions")
        assertBelow("Decline", "actions")
    }

    @Test
    fun theOfferedCubeLiesFlatForThePlayerWhoDoubled() {
        show(offered(playing(Side.White)))
        board.awaitStatus("Waiting for Black. You doubled to 2.")

        assertFalse("raised", offeredCubeIsRaised())
    }

    @Test
    fun theOfferedCubeStandsOnItsRaisedEdgeForThePlayerAnswering() {
        show(offered(playing(Side.Black)))
        awaitHeadline("White doubles to 2.")

        assertTrue("raised", offeredCubeIsRaised())
    }

    @Test
    fun theOfferedCubeLiesFlatWhileOfflineAndIsRaisedAgainOnReconnecting() {
        val model = show(offered(playing(Side.Black)))
        awaitHeadline("White doubles to 2.")

        failing = true
        rule.runOnIdle { model.retry() }
        awaitHeadline("Couldn’t confirm the latest game state.")
        assertFalse("raised offline", offeredCubeIsRaised())

        failing = false
        rule.runOnIdle { model.retry() }
        awaitHeadline("White doubles to 2.")
        assertTrue("raised", offeredCubeIsRaised())
    }

    /** Whether the cube in the centre stands on its 3 dp ink edge, under its 3 dp paper halo. */
    private fun offeredCubeIsRaised(): Boolean {
        val pixels = rule.onNodeWithTag("board").captureToImage().toPixelMap()
        val cube = bounds("cube").translate(-bounds("board").topLeft)
        val below = { dp: Float ->
            val y = cube.bottom + dp * rule.density.density
            pixels[cube.center.x.roundToInt(), y.roundToInt()]
        }
        assertEquals("the halo", CuteColors().paper, below(1.5f))
        return below(4.5f) == CuteColors().ink
    }

    @Test
    fun draggingTheOfferedCubeToYourStripTakesItWithOneHaptic() {
        val game = offered(playing(Side.Black))
        show(game) { action ->
            assertEquals("take", action.getString("kind"))
            taken(game)
        }
        awaitHeadline("White doubles to 2.")

        board.dragCube(board.centreOf("strip-Black"))

        board.awaitStatus("White to move. You took 2.")
        assertEquals(listOf(HapticFeedbackType.Confirm), haptics.toList())
        board.cube().assertContentDescriptionEquals("Doubling cube at 2, on your side.")
        assertInside("cube", "strip-Black")
        board.assertCubeAction("Offer double", present = false)
    }

    @Test
    fun draggingTheOfferedCubeBackToTheOffererDeclinesIt() {
        val game = offered(playing(Side.Black))
        show(game) { declined(game) }
        awaitHeadline("White doubles to 2.")

        board.dragCube(board.centreOf("strip-White"))

        board.awaitStatus(
            "Game over. White wins 1 point. You declined the double. " +
                "Ada not ready, Grace not ready."
        )
        assertEquals("decline", posted.single().getString("kind"))
        board.cube().assertContentDescriptionEquals("Final stake 1, to White.")
        assertInside("cube", "strip-White")
    }

    @Test
    fun theOfferedCubesScreenReaderActionDeclines() {
        val game = offered(playing(Side.Black))
        show(game) { action ->
            if (action.getString("kind") == "take") taken(game) else declined(game)
        }
        awaitHeadline("White doubles to 2.")

        board.performCubeAction("Decline")

        board.awaitStatus(
            "Game over. White wins 1 point. You declined the double. " +
                "Ada not ready, Grace not ready."
        )
        assertEquals("decline", posted.single().getString("kind"))
    }

    @Test
    fun theOffererSeesTheTakeOnTheTakersStripAfterARefresh() {
        val game = offered(playing(Side.White))
        val model = show(game)
        board.awaitStatus("Waiting for Black. You doubled to 2.")

        current = taken(game)
        rule.runOnIdle { model.retry() }

        board.awaitStatus("Your move. Black took 2.")
        board.cube().assertContentDescriptionEquals("Doubling cube at 2, on Black's side.")
        assertInside("cube", "strip-Black")
        assertBelow("board", "strip-Black")
        // Only the taker may offer next.
        board.assertCubeAction("Offer double", present = false)
        board.square("e2").assertIsEnabled()
    }

    @Test
    fun theMatchOverBoardOffersJoinAnotherMatchAndHomeInTheAnswerRow() {
        show(endingTheMatch(declined(offered(playing(Side.White)))))

        board.awaitStatus("Game over. You won the match. Black declined your double.")
        board.cube().assertContentDescriptionEquals("Final stake 1, to you.")
        assertInside("cube", "strip-White")
        rule.onNodeWithText("Resign").assertIsNotEnabled()
        rule.onNodeWithText("More").assertIsEnabled()
        assertBelow("Play again", "actions")
        rule.onNodeWithText("Home").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(1, homeTaps) }
    }

    @Test
    fun retryWaitsInTheAnswerRowWhileTheGameCantBeConfirmed() {
        val game = playing(Side.White)
        val model = show(game)
        awaitHeadline("Your move")

        failing = true
        rule.runOnIdle { model.retry() }

        awaitHeadline("Couldn’t confirm the latest game state.")
        assertNoTags()
        board.assertCubeAction("Offer double", present = false)
        rule.onNodeWithText("Resign").assertIsNotEnabled()
        assertBelow("Retry", "actions")
    }

    @Test
    fun backStillLeavesWhileAnOfferWaitsForYourAnswer() {
        show(offered(playing(Side.Black)))
        awaitHeadline("White doubles to 2.")
        var backs = 0
        rule.runOnUiThread {
            rule.activity.onBackPressedDispatcher.addCallback(
                object : androidx.activity.OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() {
                        backs++
                    }
                }
            )
        }

        md.alasdair.cute.nativeBackGesture()

        rule.waitUntil(BoardHarness.TIMEOUT) { backs == 1 }
    }

    @Test
    fun moreStillOpensWhileAnOfferWaitsForYourAnswer() {
        show(offered(playing(Side.Black)))
        awaitHeadline("White doubles to 2.")

        rule.onNodeWithText("More").performScrollTo().performClick()

        rule.onNodeWithTag("more-title").assertExists()
        rule.onNodeWithText("Done").performClick()
        rule.onNodeWithTag("more-title").assertDoesNotExist()
        rule.onNodeWithText("Take").assertExists()
    }

    @Test
    fun capturesSitOnTheCapturingColoursStripsInPlayDuringADoubleAndAtTheEnd() {
        val game = playing(Side.Black).put(
            "captures",
            JSONObject().put("white", JSONArray().put("pawn").put("pawn").put("knight"))
                .put("black", JSONArray().put("rook"))
        )
        val model = show(offered(game))
        awaitHeadline("White doubles to 2.")
        assertCaptures()

        current = declined(offered(game))
        rule.runOnIdle { model.retry() }
        awaitHeadline("White wins 1 point")
        assertCaptures()
    }

    private fun assertCaptures() {
        rule.onNode(hasTestTag("captures-White") and hasAnyAncestor(hasTestTag("strip-White")))
            .assertContentDescriptionEquals("Captured by White: 2 pawns, 1 knight")
        rule.onNode(hasTestTag("captures-Black") and hasAnyAncestor(hasTestTag("strip-Black")))
            .assertContentDescriptionEquals("Captured by Black: 1 rook")
    }

    /** What the service holds now, as [seat]'s phone reads it. */
    private var current: JSONObject = JSONObject()

    /** Whether the service can't be reached. */
    @Volatile private var failing = false

    /**
     * Shows the online game screen over a service holding [game], which answers each action
     * by holding what [react] makes of it.
     */
    private fun show(
        game: JSONObject,
        react: (JSONObject) -> JSONObject = { current }
    ): OnlineGameViewModel {
        current = game
        val transport = ServiceTransport { method, _, _, body ->
            if (failing) throw java.io.IOException("offline")
            if (method == "POST") {
                val action = JSONObject(body!!)
                posted += action
                current = react(action)
                HttpResponse(
                    200,
                    JSONObject().put("seat", current.getString("seat"))
                        .put("acceptedRevision", current.getLong("revision"))
                        .put("game", current).toString()
                )
            } else {
                HttpResponse(200, JSONObject().put("game", current).toString())
            }
        }
        val model = onlineGameViewModel(transport = transport)
        val recorder = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                haptics += hapticFeedbackType
            }
        }
        rule.setContent {
            CuteTheme {
                CompositionLocalProvider(LocalHapticFeedback provides recorder) {
                    OnlineGameScreen(model, onHome = { homeTaps++ })
                }
            }
        }
        rule.waitUntil(BoardHarness.TIMEOUT) {
            rule.onAllNodes(hasTestTag("status")).fetchSemanticsNodes().isNotEmpty()
        }
        return model
    }

    /** The opening position, White to move at one point, as [seat]'s phone reads it. */
    private fun playing(seat: Side): JSONObject = JSONObject(
        InstrumentationRegistry.getInstrumentation().context.assets.open("lookup-playing.json")
            .bufferedReader().use { it.readText() }
    ).getJSONObject("response").getJSONObject("game")
        .put("seat", seat.name.lowercase())
        .also { if (seat == Side.Black) it.put("legalMoves", JSONArray()) }

    /** [game] with White's double pending for Black to answer. */
    private fun offered(game: JSONObject) = JSONObject(game.toString())
        .put("revision", game.getLong("revision") + 1)
        .put("state", "awaitingDouble")
        .put("pendingDouble", JSONObject().put("offerer", "white").put("responder", "black"))

    /** [game] after Black took White's double: two points, White still to move. */
    private fun taken(game: JSONObject) = JSONObject(game.toString())
        .put("revision", game.getLong("revision") + 1)
        .put("state", "playing")
        .put("stake", game.getInt("stake") * 2)
        .put("nextDoubler", "black")
        .put("pendingDouble", JSONObject.NULL)

    /**
     * [game] after Black declined White's double: White wins the old stake, and the match waits
     * for both Players' Next game.
     */
    private fun declined(game: JSONObject) = JSONObject(game.toString())
        .put("revision", game.getLong("revision") + 1)
        .put("state", "betweenGames")
        .put("pendingDouble", JSONObject.NULL)
        .put("legalMoves", JSONArray())
        .put(
            "result",
            JSONObject().put("winner", "white").put("reason", "doubleDeclined")
                .put("awardHalfPoints", JSONObject().put("white", 2).put("black", 0))
        )
        .also {
            it.getJSONObject("match")
                .put("ready", JSONObject().put("white", false).put("black", false))
                .put("scoreHalfPoints", JSONObject().put("white", 2).put("black", 0))
        }

    /** The [finished] game took White to 15: the match is over, and White won it. */
    private fun endingTheMatch(finished: JSONObject) = JSONObject(finished.toString())
        .put("state", "matchOver")
        .also {
            it.getJSONObject("match")
                .put("ready", JSONObject.NULL)
                .put("scoreHalfPoints", JSONObject().put("white", 30).put("black", 0))
                .put("result", JSONObject().put("winner", "white").put("reason", "targetReached"))
        }

    /** Waits, at most five seconds, for the band above's headline to read [text]. */
    private fun awaitHeadline(text: String) = rule.waitUntil(BoardHarness.TIMEOUT) {
        rule.onAllNodes(hasTestTag("status") and hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    /** A Clock marks the side to move, so no strip has a turn tag, nor Paused offline (C39). */
    private fun assertNoTags() {
        for (side in Side.entries) {
            rule.onNodeWithTag("clock-${side.name}").assertExists()
            for (text in listOf("Your move", "To move", "Paused")) {
                rule.onNode(
                    hasContentDescription(text) and
                        hasAnyAncestor(hasTestTag("strip-${side.name}"))
                ).assertDoesNotExist()
            }
        }
    }

    private fun bounds(tagOrText: String): Rect {
        val tagged = rule.onAllNodes(hasTestTag(tagOrText)).fetchSemanticsNodes()
        val node = tagged.singleOrNull()
            ?: rule.onNodeWithText(tagOrText).fetchSemanticsNode()
        return node.boundsInRoot
    }

    private fun assertInside(inner: String, outer: String) {
        val centre = bounds(inner).center
        assertTrue("$inner inside $outer", bounds(outer).contains(centre))
    }

    private fun assertBelow(lower: String, upper: String) {
        assertTrue("$lower below $upper", bounds(lower).top >= bounds(upper).bottom - 0.5f)
    }
}
