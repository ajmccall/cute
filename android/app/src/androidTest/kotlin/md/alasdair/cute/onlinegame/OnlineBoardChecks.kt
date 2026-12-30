package md.alasdair.cute.onlinegame

import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CopyOnWriteArrayList
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.BoardHarness

/**
 * Checks that [side]'s strip shows its Player's match total as [shown], after the name, and
 * says it as [spoken], with the name.
 */
internal fun ComposeTestRule.assertTotal(side: Side, shown: String, spoken: String) {
    onNodeWithTag("score-${side.name}").assertTextEquals(shown)
    onNode(hasAnyAncestor(hasTestTag("strip-${side.name}")) and hasContentDescription(spoken))
        .assertExists()
}

/** Connects a screen reader's route to this device, which switches its accessibility on. */
internal fun connectScreenReader() {
    InstrumentationRegistry.getInstrumentation().uiAutomation
}

/** Sends the screen shown now, and every change to it, to a screen reader. */
@OptIn(ExperimentalComposeUiApi::class)
internal fun ComposeTestRule.turnOnScreenReader() {
    InstrumentationRegistry.getInstrumentation().uiAutomation
        .waitForIdle(IDLE_MILLIS, BoardHarness.TIMEOUT)
    val root = checkNotNull(onRoot().fetchSemanticsNode().root)
    runOnUiThread { root.forceAccessibilityForTesting(true) }
}

/**
 * What a screen reader is told to say while [change] happens: the words of each live region
 * that a change is reported for, once for each time they change.
 */
internal fun announcedDuring(change: () -> Unit): List<String> =
    changesReportedDuring({ it.liveRegion != View.ACCESSIBILITY_LIVE_REGION_NONE }, change)

/**
 * The words of each item that [counts], once for each time a change to it is reported to a
 * screen reader while [change] happens. One that rests on the item says them.
 */
internal fun changesReportedDuring(
    counts: (AccessibilityNodeInfo) -> Boolean,
    change: () -> Unit
): List<String> {
    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    automation.waitForIdle(IDLE_MILLIS, BoardHarness.TIMEOUT)
    val said = CopyOnWriteArrayList<String>()
    automation.setOnAccessibilityEventListener { event ->
        val source = event.source
            .takeIf { event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED }
        if (source != null && counts(source)) {
            val words = source.contentDescription?.toString()
            if (words != null && words != said.lastOrNull()) said += words
        }
    }
    try {
        change()
        automation.waitForIdle(IDLE_MILLIS, BoardHarness.TIMEOUT)
    } finally {
        automation.setOnAccessibilityEventListener(null)
    }
    return said.toList()
}

private const val IDLE_MILLIS = 500L
