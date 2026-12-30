package md.alasdair.cute.game

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import md.alasdair.cute.ui.theme.CuteTheme

/*
 * The game screen's stacked layout (local-game#C35; design: Layout specification, Largest text
 * sizes and other heights): when the bands can't fit round the full-width board, both go below
 * it, the game actions first, right under your strip, then the band above's content, then the
 * answers. The screen scrolls, never by itself, and the board is never shrunk.
 */

/**
 * Lays out [content] stacked or not: stacked when the game actions need [columns], or when the
 * tallest of each of the [bands] together don't fit in what the [viewport] leaves round the
 * full-width board and its two strips. The bands are measured at this width, never drawn.
 */
@Composable
internal fun StackWhenTight(
    viewport: Dp,
    columns: Boolean,
    bands: List<@Composable () -> Unit>,
    modifier: Modifier = Modifier,
    content: @Composable (stacked: Boolean) -> Unit
) {
    val strips = (CuteTheme.sizes.stripH + CuteTheme.spacing.space1) * 2
    SubcomposeLayout(modifier) { constraints ->
        val width = constraints.maxWidth
        val stacked = columns ||
            run {
                val fixed = Constraints(minWidth = width, maxWidth = width)
                val needed = bands.mapIndexed { index, band ->
                    subcompose("band-$index") { Box(Modifier.clearAndSetSemantics {}) { band() } }
                        .sumOf { it.measure(fixed).height }
                }.sum()
                // The board's frame is square, the screen's whole width.
                viewport.roundToPx() - width - strips.roundToPx() < needed
            }
        val placeables = subcompose("content") { content(stacked) }.map {
            it.measure(constraints)
        }
        layout(width, constraints.maxHeight) { placeables.forEach { it.place(0, 0) } }
    }
}

/**
 * Whether game actions labelled [labels] need a column of full-width buttons at this [width]:
 * when any label, at the current text size, can't fit on one line in a row of them.
 */
@Composable
internal fun actionsNeedColumn(labels: List<String>, width: Dp): Boolean {
    val spacing = CuteTheme.spacing
    val gaps = spacing.space3 * 2 + spacing.space2 * (labels.size - 1)
    val cell = (width - gaps) / labels.size
    return labels.any { actionWidth(it) > cell }
}

/** How wide an [ActionButton] is with its [label] on one line, at the current text size. */
@Composable
internal fun actionWidth(label: String): Dp {
    val measurer = rememberTextMeasurer()
    val text = measurer.measure(label, CuteTheme.type.action, softWrap = false, maxLines = 1)
    val inside = (CuteTheme.spacing.space1 + CuteTheme.borders.rule) * 2
    return with(LocalDensity.current) { text.size.width.toDp() } + inside
}

/**
 * Buttons as [columns], each full width, one under another, or as one row of equal cells as
 * tall as the tallest: each of [buttons] lays itself out with the modifier it is given.
 */
@Composable
internal fun ButtonGroup(
    columns: Boolean,
    buttons: List<@Composable (Modifier) -> Unit>,
    modifier: Modifier = Modifier
) {
    val gap = Arrangement.spacedBy(CuteTheme.spacing.space2)
    if (columns) {
        Column(modifier.fillMaxWidth(), verticalArrangement = gap) {
            buttons.forEach { it(Modifier.fillMaxWidth()) }
        }
    } else {
        Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = gap) {
            buttons.forEach { it(Modifier.weight(1f).fillMaxHeight()) }
        }
    }
}

@Preview(widthDp = 360)
@Composable
private fun ButtonGroupPreview() {
    CuteTheme {
        Column(
            Modifier.background(CuteTheme.colors.paper).padding(CuteTheme.spacing.space3),
            verticalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space4)
        ) {
            val buttons = listOf<@Composable (Modifier) -> Unit>(
                { modifier -> ActionButton("Agree draw", {}, modifier) },
                { modifier -> ActionButton("Resign", {}, modifier) },
                { modifier -> ActionButton("More", {}, modifier) }
            )
            ButtonGroup(columns = false, buttons)
            ButtonGroup(columns = true, buttons)
        }
    }
}
