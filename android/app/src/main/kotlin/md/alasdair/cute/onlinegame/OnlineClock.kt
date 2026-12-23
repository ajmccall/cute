package md.alasdair.cute.onlinegame

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import md.alasdair.cute.R
import md.alasdair.cute.chess.Side
import md.alasdair.cute.game.sideName
import md.alasdair.cute.ui.components.QuietWords
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * What the open board shows of one game's Clocks, for the Player at [seat] on this phone. It
 * reads them together, once a second, so that the digits, the looks, the band's line and what
 * pauses at zero always agree (online-game#C64, C67, C69).
 */
@Stable
internal class OnlineClockState(clocks: Clocks, val seat: Side) {
    private var clocks by mutableStateOf(clocks)
    private var count by mutableStateOf(Count(clocks))
    private var lowTime by mutableStateOf(LowTime.OpenedBelow)

    /** Whether the running Clock has reached zero, as this phone counts it. */
    val ranOut by derivedStateOf { count.running?.let { secondsLeft(it) == 0 } ?: false }

    /** Whether your running Clock has reached 1:00 on the open board in this game. */
    val reachedLowTime get() = lowTime == LowTime.Reached

    fun secondsLeft(side: Side): Int = if (side == Side.White) count.white else count.black

    /** Shows [clocks], as the latest reply gave them. */
    fun show(clocks: Clocks) {
        if (clocks == this.clocks) return
        this.clocks = clocks
        count = Count(clocks)
    }

    /** Counts now, and then once a second for as long as a Clock runs. */
    suspend fun run() {
        countNow()
        val running = clocks.running ?: return
        while (!ranOut) {
            delay(clocks.left(running) - (secondsLeft(running) - 1).seconds)
            countNow()
        }
    }

    private fun countNow() {
        count = Count(clocks)
        val yours = secondsLeft(seat)
        if (yours > LOW_TIME) {
            if (lowTime == LowTime.OpenedBelow) lowTime = LowTime.Ahead
        } else if (lowTime == LowTime.Ahead && clocks.running == seat) {
            lowTime = if (yours > LOW_TIME - LATE) LowTime.Reached else LowTime.SleptThrough
        }
    }

    /** What each of the Clocks reads at the same moment. */
    private class Count(clocks: Clocks) {
        val running = clocks.running
        val white = clocks.secondsLeft(Side.White)
        val black = clocks.secondsLeft(Side.Black)
    }

    /** Your Clock against 1:00, which it passes on the open board once a game or not at all. */
    private enum class LowTime { OpenedBelow, Ahead, Reached, SleptThrough }

    private companion object {
        const val LOW_TIME = 60

        /** The seconds after which 1:00 is too late to tell, on a phone that slept meanwhile. */
        const val LATE = 5
    }
}

/** The state of [clocks] in the game [gameId], counted while the board is on the screen. */
@Composable
internal fun rememberOnlineClockState(
    clocks: Clocks,
    seat: Side,
    gameId: String
): OnlineClockState {
    val state = remember(gameId, seat) { OnlineClockState(clocks, seat) }
    state.show(clocks)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state, clocks, lifecycle) {
        // Delays stand still while the phone sleeps, so it counts again as the board comes back.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { state.run() }
    }
    return state
}

/**
 * [side]'s Clock on their strip (design: Clock), as [state] counts it down. Yours also tells
 * screen readers that it has reached 1:00 (`lowTime`), and the band's [newLine] when that alone
 * is new. [large] is its size at the largest text sizes, on the strip's second line.
 */
@Composable
internal fun OnlineClock(
    state: OnlineClockState,
    side: Side,
    look: ClockLook,
    newLine: String?,
    large: Boolean,
    modifier: Modifier = Modifier
) {
    val seconds = state.secondsLeft(side)
    Box(modifier) {
        Clock(
            seconds,
            look,
            label = clockLabel(seconds, side.takeIf { it != state.seat }),
            large = large,
            modifier = Modifier.testTag("clock-${side.name}")
        )
        if (side == state.seat) {
            Column {
                Notice(stringResource(R.string.clock_low_time).takeIf { state.reachedLowTime })
                Notice(newLine)
            }
        }
    }
}

/**
 * The Clock as the design draws it: [seconds] as m:ss in one of its three looks, always as wide
 * as 10:00, its widest time, needs, read as [label] when a screen reader asks and never
 * announced as it changes.
 */
@Composable
private fun Clock(
    seconds: Int,
    look: ClockLook,
    label: String,
    large: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = CuteTheme.colors
    val sizes = CuteTheme.sizes
    val style = CuteTheme.type.number
    val measurer = rememberTextMeasurer()
    val widest = remember(measurer, style) { measurer.measure(clockText(MAX_SECONDS), style) }
    val border = if (large) sizes.clockLargeBorder else CuteTheme.borders.ruleStrong
    val digits = with(LocalDensity.current) { widest.size.width.toDp() }
    val width = maxOf(sizes.clockWidth, digits + (sizes.clockInset + border) * 2)
    val time = clockText(seconds)
    Text(
        time,
        modifier
            // Words set anew each second would be said each second by TalkBack, resting on it.
            .clearAndSetSemantics {
                this[SemanticsProperties.ContentDescription] = QuietWords(label)
                this[SemanticsProperties.Text] = QuietWords(AnnotatedString(time))
            }
            .width(width)
            .heightIn(min = if (large) sizes.clockLargeHeight else sizes.clockHeight)
            .background(if (look == ClockLook.Filled) colors.ink else Color.Transparent)
            .border(border, if (look == ClockLook.Plain) Color.Transparent else colors.ink)
            .padding(horizontal = sizes.clockInset + border)
            .wrapContentHeight(),
        color = if (look == ClockLook.Filled) colors.onInk else colors.ink,
        textAlign = TextAlign.End,
        maxLines = 1,
        style = style
    )
}

/** `clock`: minutes without a leading zero and seconds as two digits. */
private fun clockText(seconds: Int) = "${seconds / 60}:${"${seconds % 60}".padStart(2, '0')}"

/** `clockLabel`: yours, or that of the [opponent]'s colour, leaving out a part that is zero. */
@Composable
private fun clockLabel(seconds: Int, opponent: Side?): String {
    val minutes = seconds / 60
    val rest = seconds % 60
    val parts = listOfNotNull(
        minutes.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.clock_minutes, it, it) },
        rest.takeIf { it > 0 || minutes == 0 }
            ?.let { pluralStringResource(R.plurals.clock_seconds, it, it) }
    )
    val left = parts.joinToString(" ")
    return if (opponent == null) {
        stringResource(R.string.clock_yours, left)
    } else {
        stringResource(R.string.clock_theirs, sideName(opponent), left)
    }
}

/**
 * Tells screen readers alone these [words] once, as they come. They then go, so that they are
 * never found beside a later time.
 */
@Composable
private fun Notice(words: String?) {
    var saying by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(words) {
        saying = words
        delay(NOTICE)
        saying = null
    }
    val said = saying
    // Always here, as only a live region that was there before announces what it now says.
    Box(
        Modifier.size(1.dp).semantics {
            liveRegion = LiveRegionMode.Polite
            if (said != null) contentDescription = said else hideFromAccessibility()
        }
    )
}

/** 10:00, a Player's whole time in one game. */
private const val MAX_SECONDS = 600

/** How long the words of a notice stay for a screen reader to take. */
private val NOTICE = 5.seconds

@Preview
@Composable
private fun ClockPreview() {
    CuteTheme {
        Row(
            Modifier.background(CuteTheme.colors.paper).padding(CuteTheme.spacing.space3),
            horizontalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space2),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ClockLook.entries.forEach { Clock(522, it, label = "", large = false) }
            Clock(MAX_SECONDS, ClockLook.Filled, label = "", large = true)
        }
    }
}
