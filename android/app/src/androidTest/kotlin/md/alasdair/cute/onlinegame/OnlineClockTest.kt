package md.alasdair.cute.onlinegame

import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.onlinegame.OnlineScreenStates.RESIGNATION_SENT
import md.alasdair.cute.onlinegame.OnlineScreenStates.theirMove
import md.alasdair.cute.onlinegame.OnlineScreenStates.theyOfferedDraw
import md.alasdair.cute.onlinegame.OnlineScreenStates.withClocks
import md.alasdair.cute.onlinegame.OnlineScreenStates.yourMove
import md.alasdair.cute.ui.theme.CuteColors
import md.alasdair.cute.ui.theme.CuteTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Each Player's Clock on the online board, from White's phone (online-game#C64 to C71; design:
 * Clock), counted down by a time source this test controls.
 */
@RunWith(AndroidJUnit4::class)
class OnlineClockTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)
    private val time = TestTimeSource()
    private var state by mutableStateOf(OnlineGameState())
    private val moves = mutableListOf<Move>()

    @Before fun checkAccessibility() = board.enableAccessibilityChecks()

    @After fun cleanUp() = board.cleanUp()

    @Test
    fun c64_eachClockIsOnItsOwnPlayersStrip_leftOfTheCubesPlace_inTheDesignsSize() {
        launch(yourMove().withClocks(Clocks.Full))

        for (side in Side.entries) {
            clock(side).assertTextEquals("10:00")
            val strip = bounds(rule.onNodeWithTag("strip-${side.name}"))
            val clock = bounds(clock(side))
            assertEquals("width", px(65f), clock.width, px(1f))
            assertEquals("height", px(28f), clock.height, px(1f))
            // The cube's place of 40 ends the strip, with 8 before it.
            assertEquals("left of the cube", strip.right - px(40f + 8f), clock.right, 1f)
            assertEquals("in the strip's middle", strip.center.y, clock.center.y, 1f)
        }
    }

    @Test
    fun c67_c71_theRunningClockCountsDownOnceASecond_andEachIsReadAsText() {
        launch(yourMove().withClocks(whiteRunning(left = 522.seconds)))
        clock(Side.White).assertTextEquals("8:42")
            .assertContentDescriptionEquals("Your clock, 8 minutes 42 seconds left")

        pass(1.seconds)
        clock(Side.White).assertTextEquals("8:41")
        pass(40.seconds)
        clock(Side.White).assertTextEquals("8:01")
            .assertContentDescriptionEquals("Your clock, 8 minutes 1 second left")
        pass(61.seconds)
        clock(Side.White).assertTextEquals("7:00")
            .assertContentDescriptionEquals("Your clock, 7 minutes left")

        clock(Side.Black).assertTextEquals("1:09")
            .assertContentDescriptionEquals("Black's clock, 1 minute 9 seconds left")
        // Read on focus, never announced as it ticks.
        clock(Side.White).assert(notALiveRegion())
        clock(Side.Black).assert(notALiveRegion())
    }

    /** The phone waits for the service at zero, whoever's Clock it is (online-game#C69). */
    @Test
    fun c69_atZeroTheClockStopsAndTheBoardTheGameActionsAndTheChosenPiecePause() {
        launch(yourMove().withClocks(whiteRunning(left = 2.seconds)))
        board.square("e2").performClick()
        board.square("e2").assert(hasStateDescription("Selected"))

        pass(2.seconds)

        clock(Side.White).assertTextEquals("0:00")
            .assertContentDescriptionEquals("Your clock, 0 seconds left")
        board.square("e2").assertIsNotEnabled().assert(!hasStateDescription("Selected"))
        for (action in listOf("Offer draw", "Resign")) action(action).assertIsNotEnabled()
        action("More").assertIsEnabled()
        board.status().assertTextEquals("Your move")
        pass(5.seconds)
        clock(Side.White).assertTextEquals("0:00")
    }

    @Test
    fun c75_atZeroAHeldPieceGoesBackAndLettingGoPlaysNothing() {
        launch(yourMove().withClocks(whiteRunning(left = 5.seconds)))
        board.holdPiece("e2", over = "e4")
        rule.onNodeWithTag("dragged-piece").assertExists()

        pass(5.seconds)

        clock(Side.White).assertTextEquals("0:00")
        rule.onNodeWithTag("dragged-piece").assertDoesNotExist()
        board.assertSquare("e2", "e2, White pawn")
        board.assertSquare("e4", "e4, Empty")
        board.letGo()
        rule.waitForIdle()
        assertEquals(emptyList<Move>(), moves)

        // The next game, say: the board can be played again.
        show(yourMove().withClocks(whiteRunning(left = 5.minutes)))
        board.dragPiece("e2", "e4")
        rule.runOnIdle { assertEquals(listOf(Move(Square.of("e2"), Square.of("e4"))), moves) }
    }

    @Test
    fun c69_atZeroOnTheirClock_theDrawAnswersPause() {
        launch(theyOfferedDraw().withClocks(blackRunning(left = 1.seconds)))
        rule.onNode(hasText("Accept draw", substring = true)).assertIsEnabled()

        pass(1.seconds)

        clock(Side.Black).assertTextEquals("0:00")
        for (answer in listOf("Accept draw", "Decline draw")) {
            rule.onNode(hasText(answer, substring = true)).assertIsNotEnabled()
        }
    }

    @Test
    fun c67_offlineTheRunningClockCountsOn_andAtZeroTheResultComesOnReconnecting() {
        val offline = yourMove().withClocks(whiteRunning(left = 3.seconds))
            .copy(connection = Connection.Disconnected)
        launch(offline)
        board.awaitStatus("$OFFLINE Your clock is still running.")

        pass(3.seconds)

        clock(Side.White).assertTextEquals("0:00")
        board.awaitStatus("$OFFLINE $RESULT_LATER")
    }

    /** The phone's delays stand still while it sleeps, though time goes on. */
    @Test
    fun c67_c69_whenThePhoneWakesPastZero_theClockTheBandAndThePausedBoardAgreeAtOnce() =
        assertAllAtZeroAfter {
            rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            time += 5.minutes
            rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            rule.waitForIdle()
        }

    @Test
    fun c67_c69_whenTheDelaysFallBehind_theClockTheBandAndThePausedBoardAgreeInASecond() =
        assertAllAtZeroAfter {
            time += 5.minutes
            pass(1.seconds)
        }

    /** Your Clock of 3:00, online and then offline, with all it changes as it is after [sleep]. */
    private fun assertAllAtZeroAfter(sleep: () -> Unit) {
        launch(yourMove().withClocks(whiteRunning(left = 3.minutes)))
        assertTrue("it runs", isFilled(Side.White))
        sleep()
        clock(Side.White).assertTextEquals("0:00")
        assertFalse("it has stopped", isFilled(Side.White))
        board.square("e2").assertIsNotEnabled()
        action("Resign").assertIsNotEnabled()

        show(
            yourMove().withClocks(whiteRunning(left = 3.minutes))
                .copy(connection = Connection.Disconnected)
        )
        board.awaitStatus("$OFFLINE Your clock is still running.")
        assertTrue("it runs", isFilled(Side.White))
        sleep()
        clock(Side.White).assertTextEquals("0:00")
        assertFalse("it has stopped", isFilled(Side.White))
        board.awaitStatus("$OFFLINE $RESULT_LATER")
    }

    /** The status is announced once: at zero its last line alone is new (online-game#C38). */
    @Test
    fun c38_c67_atZeroOffline_onlyTheNewLineIsAnnounced() {
        connectScreenReader()
        val yours = yourMove().withClocks(whiteRunning(left = 3.seconds))
        launch(yours)
        rule.turnOnScreenReader()

        assertEquals(
            listOf("$OFFLINE Your clock is still running."),
            announcedDuring { show(yours.copy(connection = Connection.Disconnected)) }
        )
        assertEquals(emptyList<String>(), announcedDuring { pass(2.seconds) })
        assertEquals(listOf(RESULT_LATER), announcedDuring { pass(1.seconds) })
        assertTrue("read whole on focus", "$OFFLINE $RESULT_LATER" in wordsOnScreen())

        // Their Clock has no line until then.
        val theirs = theirMove().withClocks(blackRunning(left = 3.seconds))
            .let { it.copy(game = it.game?.copy(id = "next-game")) }
        show(theirs)
        assertEquals(
            listOf(OFFLINE),
            announcedDuring { show(theirs.copy(connection = Connection.Disconnected)) }
        )
        assertEquals(listOf(RESULT_LATER), announcedDuring { pass(3.seconds) })
        assertTrue("read whole on focus", "$OFFLINE $RESULT_LATER" in wordsOnScreen())

        // Going offline at zero, the line is part of the status.
        show(theirs)
        assertEquals(
            listOf("$OFFLINE $RESULT_LATER"),
            announcedDuring { show(theirs.copy(connection = Connection.Disconnected)) }
        )
    }

    /** Your captures give way to Not confirmed only while both can't fit (online-game#C38). */
    @Test
    fun c38_notConfirmedSitsLeftOfYourClock_andCapturesThatDontFitBesideItHide() {
        val moved = yourMove().withClocks(whiteRunning(left = 9.minutes))
        launch(moved, PHONE)
        val clock = bounds(clock(Side.White))
        captures().assertIsDisplayed()

        show(
            moved.copy(
                connection = Connection.ActionPending,
                unconfirmedAction = RESIGNATION_SENT
            )
        )
        val tag = bounds(notConfirmed())
        assertTrue("the tag is left of the Clock", tag.right <= clock.left)
        assertTrue("one capture fits", bounds(captures()).right <= tag.left)

        val many = moved.copy(
            game = moved.game?.copy(
                captures = Captures(white = List(6) { PieceType.Pawn }, black = emptyList())
            )
        )
        show(many.copy(connection = Connection.ActionPending, unconfirmedAction = RESIGNATION_SENT))
        captures().assertIsNotDisplayed()
        notConfirmed().assertIsDisplayed()
        assertEquals("the Clock never moves", clock, bounds(clock(Side.White)))

        show(many)
        captures().assertIsDisplayed()
        notConfirmed().assertDoesNotExist()
        assertEquals("the Clock never moves", clock, bounds(clock(Side.White)))
    }

    @Test
    fun c71_oneMinuteLeftIsAnnouncedOnceAGame_onlyForYourOwnRunningClock() {
        connectScreenReader()
        launch(yourMove().withClocks(whiteRunning(left = 62.seconds)))
        rule.turnOnScreenReader()

        assertEquals(emptyList<String>(), announcedDuring { pass(1.seconds) })
        assertEquals(listOf(ONE_MINUTE), announcedDuring { pass(1.seconds) })
        assertEquals(emptyList<String>(), announcedDuring { pass(20.seconds) })
        // A reply that puts the Clock back over a minute doesn't say it again.
        show(yourMove().withClocks(whiteRunning(left = 61.seconds)))
        assertEquals(emptyList<String>(), announcedDuring { pass(3.seconds) })

        // The next game says it again.
        val next = yourMove().withClocks(whiteRunning(left = 61.seconds))
        show(next.copy(game = next.game?.copy(id = "next-game")))
        assertEquals(listOf(ONE_MINUTE), announcedDuring { pass(1.seconds) })
    }

    @Test
    fun c71_theirMinuteIsNotAnnounced_norIsYoursOnOpeningTheBoardBelowIt() {
        connectScreenReader()
        launch(theirMove().withClocks(blackRunning(left = 61.seconds)))
        rule.turnOnScreenReader()
        assertEquals(emptyList<String>(), announcedDuring { pass(3.seconds) })

        val below = yourMove().withClocks(whiteRunning(left = 59.seconds))
        assertEquals(
            emptyList<String>(),
            announcedDuring {
                show(below.copy(game = below.game?.copy(id = "opened-late")))
                pass(3.seconds)
            }.filter { it == ONE_MINUTE }
        )
    }

    @Test
    fun c71_oneMinuteThatPassedWhileThePhoneSleptIsNotAnnounced() {
        connectScreenReader()
        launch(yourMove().withClocks(whiteRunning(left = 90.seconds)))
        rule.turnOnScreenReader()

        time += 50.seconds
        assertEquals(emptyList<String>(), announcedDuring { pass(5.seconds) })
        clock(Side.White).assertTextEquals("0:35")
    }

    /** TalkBack, resting on the running Clock, repeats every change that is reported to it. */
    @Test
    fun c71_aTickIsNotReportedAsAChange_andAScreenReaderReadsTheTimeAsItIsNow() {
        connectScreenReader()
        launch(yourMove().withClocks(whiteRunning(left = 522.seconds)))
        rule.turnOnScreenReader()

        val reported = changesReportedDuring({ "clock," in "${it.contentDescription}" }) {
            repeat(3) { pass(1.seconds) }
        }

        assertEquals(emptyList<String>(), reported)
        assertEquals(
            listOf(
                "Black's clock, 1 minute 9 seconds left",
                "Your clock, 8 minutes 39 seconds left"
            ),
            wordsOnScreen().filter { "clock," in it }
        )
    }

    private fun launch(initial: OnlineGameState, viewport: DpSize? = null) {
        state = initial
        rule.setContent {
            CuteTheme {
                Box(
                    if (viewport == null) {
                        Modifier.fillMaxSize()
                    } else {
                        Modifier.requiredSize(viewport)
                    }
                ) {
                    OnlineBoardScreen(state, OnlineActions(onMove = { moves += it }, onHome = {}))
                }
            }
        }
        rule.waitForIdle()
    }

    private fun show(next: OnlineGameState) {
        rule.runOnUiThread { state = next }
        rule.waitForIdle()
    }

    /** Lets [duration] pass, on the Clocks' time and on the delays that wait for it. */
    private fun pass(duration: Duration) {
        time += duration
        rule.mainClock.advanceTimeBy(duration.inWholeMilliseconds)
        rule.waitForIdle()
    }

    private fun whiteRunning(left: Duration) =
        Clocks(left, 69.seconds, Clocks.Counting(Side.White, time.markNow()))

    private fun blackRunning(left: Duration) =
        Clocks(9.minutes, left, Clocks.Counting(Side.Black, time.markNow()))

    private fun clock(side: Side) = rule.onNodeWithTag("clock-${side.name}")

    /** Whether [side]'s Clock is filled with ink, as it is while it runs, at its left edge. */
    private fun isFilled(side: Side): Boolean {
        val shown = clock(side).captureToImage().toPixelMap()
        return shown[px(3.5f).toInt(), shown.height / 2] == CuteColors().ink
    }

    private fun captures() = rule.onNodeWithTag("captures-White")

    private fun notConfirmed() = rule.onNode(
        hasContentDescription("Not confirmed") and hasAnyAncestor(hasTestTag("strip-White"))
    )

    private fun action(label: String) =
        rule.onNode(hasText(label) and hasAnyAncestor(hasTestTag("actions")))

    /** What a screen reader finds to read on the screen now. */
    private fun wordsOnScreen(): List<String> =
        wordsOf(InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow)

    /** What a screen reader finds to read in [item] and all that it holds, in order. */
    private fun wordsOf(item: AccessibilityNodeInfo): List<String> =
        listOfNotNull(item.contentDescription?.toString()) +
            (0 until item.childCount).mapNotNull { item.getChild(it) }.flatMap { wordsOf(it) }

    private fun notALiveRegion() = SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion)

    private fun bounds(node: SemanticsNodeInteraction): Rect = node.fetchSemanticsNode().let {
        Rect(it.positionInRoot, it.size.toSize())
    }

    private fun px(dp: Float) = with(rule.density) { dp.dp.toPx() }

    private companion object {
        const val OFFLINE = "Last confirmed position. Couldn’t confirm the latest game state."
        const val RESULT_LATER = "The result comes when you reconnect."
        const val ONE_MINUTE = "1 minute left on your clock."
        val PHONE = DpSize(390.dp, 844.dp)
    }
}
