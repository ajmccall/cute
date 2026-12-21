package md.alasdair.cute.game

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import md.alasdair.cute.ui.components.CapsLabel
import md.alasdair.cute.ui.components.focusInPlace
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * The band above the board as shown, and as a screen reader reads it: an [eyebrow], with the
 * [signal] square beside it while a decision waits for an answer, the [headline], its
 * [captions], a [reason] line, and captions [underReason], such as online readiness. With
 * [underApart], what is under the headline is read by itself, so that a change to it can be
 * announced without the headline.
 */
internal class BandAboveText(
    val eyebrow: String?,
    val signal: Boolean,
    val headline: Spoken,
    val captions: List<Spoken>,
    val reason: Spoken?,
    val underReason: List<Spoken> = emptyList(),
    val underApart: Boolean = false
) {
    /**
     * Eyebrow, headline, captions, reason line and the captions under it as one phrase, each
     * ending in one full stop unless it ends in an ellipsis.
     */
    val spoken: String get() = sentences(listOfNotNull(eyebrow) + headline.spoken + under)

    /** The same down to the captions, without the lines under them. */
    val spokenToCaptions: String get() =
        sentences(listOfNotNull(eyebrow) + headline.spoken + captions.map { it.spoken })

    /** What is under the headline, as one phrase. */
    val spokenUnder: String get() = sentences(under)

    private val under: List<String> get() =
        (captions + listOfNotNull(reason) + underReason).map { it.spoken }

    /** The headline as the board's summary names it. */
    val summaryHeadline: String get() = headline.spoken.removeSuffix(".")

    private fun sentences(parts: List<String>) = parts
        .map { it.removeSuffix(".") }
        .joinToString(" ") { if (it.endsWith("…")) it else "$it." }
}

/**
 * The band above's heading: what screen readers read as one heading, the [text]'s headline as
 * shown, and the [prompt], or else the band, as spoken, announced as it changes while
 * [announced]. When a prompt arrives, focus moves to it where it is, so the screen never scrolls
 * by itself (local-game#C35, C36); [promptOf] is what the prompt is about, and a new one moves
 * focus again, or null for one that leaves focus where it is, because play goes on beside it.
 */
@Composable
internal fun Modifier.bandHeading(
    text: BandAboveText,
    prompt: String?,
    promptOf: Any?,
    announced: Boolean
): Modifier {
    val focus = remember { FocusRequester() }
    val key = promptOf.takeIf { prompt != null }
    LaunchedEffect(key) { if (key != null) focus.requestFocus() }
    return this
        .focusRequester(focus)
        .focusInPlace()
        .testTag("status")
        .clearAndSetSemantics {
            this.text = AnnotatedString(text.headline.shown)
            contentDescription = prompt ?: text.spoken
            heading()
            if (announced) liveRegion = LiveRegionMode.Polite
        }
}

/**
 * The band above's content (design: GameScreen, above): an eyebrow, the headline in `status`
 * with its captions, reason line and the captions under it, bottom-aligned 8 above the top strip,
 * then [footer], such as Pass-and-play's ledger. The [heading] modifier goes on all but what is
 * read apart and the footer, which screen readers read as one heading, and those after it.
 * [stacked] below the game actions (local-game#C35), it starts at the top at its own height.
 * With [announcesUnder], changes to what is read apart are announced: never while the heading's
 * are, as the two would then say the same thing.
 */
@Composable
internal fun BandAboveContent(
    text: BandAboveText,
    modifier: Modifier = Modifier,
    heading: Modifier = Modifier,
    stacked: Boolean = false,
    announcesUnder: Boolean = false,
    footer: @Composable () -> Unit = {}
) {
    val colors = CuteTheme.colors
    val spacing = CuteTheme.spacing
    Column(
        if (stacked) {
            modifier.fillMaxWidth().padding(
                start = spacing.space3,
                end = spacing.space3,
                top = spacing.space4
            )
        } else {
            modifier.fillMaxSize().padding(
                start = spacing.space3,
                end = spacing.space3,
                bottom = spacing.space2
            )
        },
        verticalArrangement = if (stacked) Arrangement.Top else Arrangement.Bottom
    ) {
        Column(heading, verticalArrangement = Arrangement.spacedBy(LINE_GAP)) {
            text.eyebrow?.let { eyebrow ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.space2)
                ) {
                    if (text.signal) {
                        Box(
                            Modifier
                                .size(SIGNAL)
                                .background(colors.signal)
                                .border(CuteTheme.borders.rule, colors.ink)
                        )
                    }
                    CapsLabel(eyebrow)
                }
            }
            Column {
                Text(text.headline.shown, style = CuteTheme.type.status, color = colors.ink)
                if (!text.underApart) UnderHeadline(text)
            }
        }
        if (text.underApart) {
            Column(
                Modifier.testTag("status-captions").clearAndSetSemantics {
                    contentDescription = text.spokenUnder
                    if (announcesUnder) liveRegion = LiveRegionMode.Polite
                }
            ) { UnderHeadline(text) }
        }
        footer()
    }
}

/** The [text]'s captions, its reason line, then the captions under that. */
@Composable
private fun UnderHeadline(text: BandAboveText) {
    Captions(text.captions)
    text.reason?.let {
        Text(
            it.shown,
            Modifier.padding(top = CuteTheme.spacing.space1),
            style = CuteTheme.type.bodySm,
            color = CuteTheme.colors.inkSoft
        )
    }
    Captions(text.underReason)
}

/** Each of [captions] on a line of its own. */
@Composable
private fun Captions(captions: List<Spoken>) = captions.forEach {
    CapsLabel(
        it.shown,
        Modifier.padding(top = CuteTheme.spacing.space1),
        color = CuteTheme.colors.inkMuted
    )
}

/** Between the eyebrow and the headline (design: GameScreen, above). */
private val LINE_GAP = 6.dp

/** The signal square beside the eyebrow of a decision that waits (design: GameScreen). */
private val SIGNAL = 10.dp

@Preview(widthDp = 360, heightDp = 200)
@Composable
private fun BandAboveContentPreview() {
    CuteTheme {
        Box(Modifier.background(CuteTheme.colors.paper)) {
            BandAboveContent(
                BandAboveText(
                    eyebrow = "Black to answer",
                    signal = true,
                    headline = plain("White doubles to 4."),
                    captions = listOf(plain("Check")),
                    reason = null
                )
            )
        }
    }
}
