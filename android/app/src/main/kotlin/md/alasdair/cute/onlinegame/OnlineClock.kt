package md.alasdair.cute.onlinegame

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import md.alasdair.cute.R
import md.alasdair.cute.chess.Side
import md.alasdair.cute.game.sideName
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * [side]'s Clock on their strip in the game [gameId] (design: Clock), counting [clocks] down
 * once a second while it runs. Yours, at the [seat] on this phone, also tells screen readers
 * once a game that it has reached 1:00 (online-game#C71). [large] is its size at the largest
 * text sizes, on the strip's second line.
 */
@Composable
internal fun OnlineClock(
    clocks: Clocks,
    side: Side,
    seat: Side,
    look: ClockLook,
    gameId: String,
    large: Boolean,
    modifier: Modifier = Modifier
) {
    var seconds by remember(clocks, side) { mutableIntStateOf(clocks.secondsLeft(side)) }
    LaunchedEffect(clocks, side) {
        while (clocks.running == side && seconds > 0) {
            delay(clocks.left(side) - (seconds - 1).seconds)
            seconds = clocks.secondsLeft(side)
        }
    }
    Box(modifier) {
        Clock(
            seconds,
            look,
            label = clockLabel(seconds, side.takeIf { it != seat }),
            large = large,
            modifier = Modifier.testTag("clock-${side.name}")
        )
        if (side == seat) LowTimeNotice(clocks, seat, gameId)
    }
}

/** Whether the running Clock of these [clocks] has reached zero, as this phone counts it. */
@Composable
internal fun ranOut(clocks: Clocks): Boolean {
    var ranOut by remember(clocks) { mutableStateOf(clocks.ranOut) }
    LaunchedEffect(clocks) {
        val running = clocks.running ?: return@LaunchedEffect
        while (!ranOut) {
            delay(clocks.left(running))
            ranOut = clocks.ranOut
        }
    }
    return ranOut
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
    val style = CuteTheme.type.number
    val measurer = rememberTextMeasurer()
    val widest = remember(measurer, style) { measurer.measure(clockText(MAX_SECONDS), style) }
    val border = if (large) LARGE_BORDER else CuteTheme.borders.ruleStrong
    val digits = with(LocalDensity.current) { widest.size.width.toDp() }
    val width = maxOf(WIDTH, digits + (INSIDE + border) * 2)
    val time = clockText(seconds)
    val shownLabel = rememberUpdatedState(label)
    val shownTime = rememberUpdatedState(time)
    val readLabel = remember { ReadWhenAsked { shownLabel.value } }
    val readTime = remember { ReadWhenAsked { AnnotatedString(shownTime.value) } }
    Text(
        time,
        modifier
            .clearAndSetSemantics {
                this[SemanticsProperties.ContentDescription] = readLabel
                this[SemanticsProperties.Text] = readTime
            }
            .width(width)
            .heightIn(min = if (large) LARGE_HEIGHT else HEIGHT)
            .background(if (look == ClockLook.Filled) colors.ink else Color.Transparent)
            .border(border, if (look == ClockLook.Plain) Color.Transparent else colors.ink)
            .padding(horizontal = INSIDE + border)
            .wrapContentHeight(),
        color = if (look == ClockLook.Filled) colors.onInk else colors.ink,
        textAlign = TextAlign.End,
        maxLines = 1,
        style = style
    )
}

/**
 * The one value that [read] gives at the moment a screen reader asks. Words set anew each second
 * are reported as a change each second, and TalkBack says every change to the item it rests on
 * (online-game#C71). This stays the same list, so a tick has no change to report.
 */
private class ReadWhenAsked<T>(private val read: () -> T) : AbstractList<T>() {
    override val size = 1

    override fun get(index: Int) = read()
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
 * Tells screen readers alone, once in the game [gameId], that your own running Clock reached
 * 1:00 while the board was open: not on opening it already below, nor late, on a phone that
 * slept meanwhile (`lowTime`). The words then go, so they are never found beside another time.
 */
@Composable
private fun LowTimeNotice(clocks: Clocks, seat: Side, gameId: String) {
    var wasAbove by remember(gameId) { mutableStateOf(false) }
    var said by remember(gameId) { mutableStateOf(false) }
    var saying by remember(gameId) { mutableStateOf(false) }
    LaunchedEffect(clocks, seat, gameId) {
        val above = clocks.left(seat) - LOW_TIME
        if (above > Duration.ZERO) wasAbove = true
        if (said || !wasAbove || clocks.running != seat) return@LaunchedEffect
        delay(above)
        said = true
        saying = clocks.left(seat) > LOW_TIME - NOTICE
    }
    LaunchedEffect(saying) {
        if (saying) {
            delay(NOTICE)
            saying = false
        }
    }
    val words = stringResource(R.string.clock_low_time)
    // Always here, as only a live region that was there before announces what it now says.
    Box(
        Modifier.size(1.dp).semantics {
            liveRegion = LiveRegionMode.Polite
            if (saying) contentDescription = words else hideFromAccessibility()
        }
    )
}

/** The Clock's design values (design: Clock; handoff.md, Layout specification). */
private val WIDTH = 65.dp
private val HEIGHT = 28.dp
private val INSIDE = 5.dp
private val LARGE_HEIGHT = 40.dp
private val LARGE_BORDER = 3.dp

/** 10:00, a Player's whole time in one game. */
private const val MAX_SECONDS = 600

private val LOW_TIME = 1.minutes

/** How long the words of the notice stay for a screen reader to take. */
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
