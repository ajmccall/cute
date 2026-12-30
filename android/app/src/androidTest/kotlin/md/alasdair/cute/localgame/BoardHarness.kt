package md.alasdair.cute.localgame

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpSize
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.runBlocking
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.localgame.data.FileGameRepository
import md.alasdair.cute.localgame.data.GameRecord
import md.alasdair.cute.ui.theme.CuteTheme

typealias BoardRule =
    AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>

/**
 * The running board over its own current game: a file in a new folder under the app's cache,
 * never the app's saved game. [relaunch] opens the same file again as a cold start does.
 */
class BoardHarness(private val rule: BoardRule) {
    val folder: File = File(
        InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
        "board-test-${UUID.randomUUID()}"
    ).apply { mkdirs() }
    val gameFile = File(folder, FileGameRepository.FILE_NAME)
    private var launches by mutableIntStateOf(0)

    /** Each haptic the board has given, in order. */
    val haptics = mutableListOf<HapticFeedbackType>()

    @Volatile private var mayUseDisk = CountDownLatch(0)

    /** Reads and saves run here, once [mayUseDisk] is counted down. */
    private val disk = object : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) =
            Dispatchers.IO.dispatch(context) {
                mayUseDisk.await(TIMEOUT, TimeUnit.MILLISECONDS)
                block.run()
            }
    }

    /** How many times the board has asked to go Home. */
    var homeTaps = 0
        private set

    fun seed(fen: String) = runBlocking {
        FileGameRepository(gameFile, Dispatchers.IO).save(GameRecord(positionFromFen(fen), null))
    }

    /**
     * Writes a version-4 save of a game in play at [fen], at one point, with [white]'s and
     * [black]'s captures as piece letters in the order taken, or `none`, and the totals in half
     * points.
     */
    fun saveWithCaptures(
        fen: String,
        white: String,
        black: String,
        whiteHalves: Int = 0,
        blackHalves: Int = 0
    ) = gameFile.writeText(
        "cute-game 4\n$fen\nplaying\n1\nEither\nanswered\n$whiteHalves\n$blackHalves\n" +
            "$white\n$black\n"
    )

    /**
     * Opens the board on the whole screen, or in a [viewport] of that size, as the space a
     * smaller phone leaves under its status bar and the nav bar, from the root's top-left.
     */
    fun launch(viewport: DpSize? = null) = show(viewport) {
        key(launches) {
            BoardRoute(
                viewModel = remember {
                    LocalGameViewModel(FileGameRepository(gameFile, disk))
                },
                onHome = { homeTaps++ }
            )
        }
    }

    /** Shows [screen], such as the online game's, as [launch] shows the board. */
    fun show(viewport: DpSize? = null, screen: @Composable () -> Unit) = rule.setContent {
        CuteTheme {
            CompositionLocalProvider(LocalHapticFeedback provides recorder) {
                Box(if (viewport == null) Modifier else Modifier.requiredSize(viewport)) {
                    screen()
                }
            }
        }
    }

    /** Holds back each save from now until [finishSaving]. */
    fun holdSaves() {
        mayUseDisk = CountDownLatch(1)
    }

    fun finishSaving() = mayUseDisk.countDown()

    /** Checks accessibility on every action, exempting only board-square touch-target size. */
    fun enableAccessibilityChecks() {
        rule.enableAccessibilityChecks(boardAccessibilityValidator())
    }

    private val recorder = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            haptics += hapticFeedbackType
        }
    }

    fun relaunch() {
        rule.runOnIdle { launches++ }
    }

    fun cleanUp() {
        folder.setWritable(true)
        gameFile.setReadable(true)
        folder.deleteRecursively()
    }

    fun square(name: String): SemanticsNodeInteraction = rule.onNodeWithTag("square-$name")

    fun tap(vararg squares: String) = squares.forEach { square(it).performClick() }

    fun tapText(text: String) = rule.onNodeWithText(text).performClick()

    /**
     * Waits, at most five seconds, for [text] to be on screen: saves run off the main thread.
     * Then the player has read it ([read]).
     */
    fun awaitText(text: String) {
        rule.waitUntil(TIMEOUT) {
            rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
        read()
    }

    /**
     * Lets a double-tap's time pass on the test's clock, which gives each tap its time, as it
     * passes while a player reads what has changed, or hands the phone over: the next tap in
     * the same place is a new tap, not the second of a double-tap (local-game#C32).
     */
    fun read() = rule.mainClock.advanceTimeBy(READ_MILLIS)

    /** The band above's heading: its headline as text, all of it as its description. */
    fun status(): SemanticsNodeInteraction = rule.onNodeWithTag("status")

    /**
     * Waits, at most five seconds, for the band above to read [spoken]: its eyebrow, headline
     * and caption or reason line, as a screen reader reads them.
     */
    fun awaitStatus(spoken: String) {
        rule.waitUntil(TIMEOUT) {
            rule.onAllNodes(hasTestTag("status") and hasContentDescription(spoken))
                .fetchSemanticsNodes().isNotEmpty()
        }
        read()
    }

    /** Taps the open confirmation's action: Resign, Agree draw or Start new match. */
    fun confirm() = rule.onNodeWithTag("confirm-action").performClick()

    /** Closes the open confirmation without changing anything. */
    fun keepPlaying() = tapText("Keep playing")

    /** Opens More from the band below. */
    /**
     * Opens More and waits, at most five seconds, for it to be there: it opens in a window of
     * its own, which can take a moment to attach on a busy device.
     */
    fun openMore() {
        tapText("More")
        rule.waitUntil(TIMEOUT) {
            rule.onAllNodes(hasTestTag("more")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** Closes More with Done. */
    fun closeMore() = tapText("Done")

    /** The Automatic doubles switch, in More, which must be open. */
    fun automaticDoubles(): SemanticsNodeInteraction = rule.onNodeWithText("Automatic doubles")

    /** Turns the Automatic doubles switch over in More, then closes More. */
    fun toggleAutomaticDoubles() {
        openMore()
        automaticDoubles().performClick()
        closeMore()
    }

    /** Turns Automatic doubles on in More and closes it once the switch has saved. */
    fun turnOnAutomaticDoubles() {
        openMore()
        automaticDoubles().performClick()
        awaitSwitchOn()
        closeMore()
    }

    /** Waits, at most five seconds, for the Automatic doubles switch in More to be on. */
    fun awaitSwitchOn() {
        rule.waitUntil(TIMEOUT) {
            rule.onAllNodes(hasText("Automatic doubles") and isOn())
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    /**
     * Waits, at most five seconds, for [responder]'s automatic-double prompt, proposing
     * [proposed] points.
     */
    fun awaitAutomaticChoice(responder: String, proposed: Int) {
        rule.waitUntil(TIMEOUT) {
            rule.onAllNodes(
                hasTestTag("status") and SemanticsMatcher("$responder's prompt") { node ->
                    node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
                        .any { spoken ->
                            spoken.startsWith("$responder, choose privately.") &&
                                "play for $proposed points" in spoken
                        }
                }
            ).fetchSemanticsNodes().isNotEmpty()
        }
        read()
    }

    /** Asks for a new match from More while a game is in play. */
    fun newMatchFromMore() {
        openMore()
        tapText("New match")
    }

    /** The doubling cube, wherever it is: on a strip or in the centre of the board. */
    fun cube(): SemanticsNodeInteraction = rule.onNodeWithTag("cube")

    /** Double-taps the cube, as a player offers or takes a double with it. */
    fun doubleTapCube() {
        cube().performScrollTo().performTouchInput { doubleClick() }
    }

    /** Offers a double as the side to move, by double-tapping the cube. */
    fun offer() = doubleTapCube()

    /** The centre, in the root, of the element tagged [tag], such as `board` or `strip-White`. */
    fun centreOf(tag: String): Offset =
        rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.center

    /**
     * Drags the cube from its centre and lets go at [point] in the root, moving in small steps
     * as a finger does.
     */
    fun dragCube(point: Offset) {
        val from = cube().performScrollTo().fetchSemanticsNode().boundsInRoot.center
        cube().performTouchInput {
            down(center)
            val step = (point - from) / DRAG_STEPS.toFloat()
            repeat(DRAG_STEPS) { moveBy(step) }
            up()
        }
    }

    /**
     * Drags the piece on [from] to [point] in the root, moving in small steps as a finger does,
     * and keeps the finger down there until [letGo].
     */
    fun holdPiece(from: String, point: Offset) {
        val start = centreOf("square-$from")
        square(from).performTouchInput {
            down(center)
            val step = (point - start) / DRAG_STEPS.toFloat()
            repeat(DRAG_STEPS) { moveBy(step) }
        }
        rule.waitForIdle()
    }

    fun holdPiece(from: String, over: String) = holdPiece(from, centreOf("square-$over"))

    /** Moves the finger that holds a piece to [point] in the root. */
    fun moveHeldPiece(point: Offset) {
        val board = rule.onNodeWithTag("board")
        val origin = board.fetchSemanticsNode().positionInRoot
        board.performTouchInput { moveTo(point - origin) }
        rule.waitForIdle()
    }

    fun moveHeldPiece(over: String) = moveHeldPiece(centreOf("square-$over"))

    /** Lifts the finger from where it holds a piece. */
    fun letGo() {
        rule.onNodeWithTag("board").performTouchInput { up() }
    }

    /** Drags the piece on [from] and lets go at [point] in the root. */
    fun dragPiece(from: String, point: Offset) {
        holdPiece(from, point)
        letGo()
    }

    fun dragPiece(from: String, to: String) = dragPiece(from, centreOf("square-$to"))

    /** Performs the cube's screen-reader action [label], as TalkBack's actions menu does. */
    fun performCubeAction(label: String) {
        val actions = cube().fetchSemanticsNode().config[SemanticsActions.CustomActions]
        rule.runOnUiThread { actions.single { it.label == label }.action() }
    }

    /** Asserts whether the cube offers a screen reader the action [label]. */
    fun assertCubeAction(label: String, present: Boolean = true) {
        cube().assert(
            SemanticsMatcher("cube action $label ${if (present) "present" else "absent"}") {
                val actions = it.config.getOrElse(SemanticsActions.CustomActions) { emptyList() }
                actions.any { action -> action.label == label } == present
            }
        )
    }

    fun assertSquare(name: String, label: String, state: String? = null) {
        square(name).assertContentDescriptionEquals(label)
        square(name).assert(
            if (state == null) {
                SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription)
            } else {
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state)
            }
        )
    }

    companion object {
        const val TIMEOUT = 5_000L

        /** Longer than a double-tap's time (design: Input timing). */
        private const val READ_MILLIS = 400L
        private const val DRAG_STEPS = 12
    }
}
