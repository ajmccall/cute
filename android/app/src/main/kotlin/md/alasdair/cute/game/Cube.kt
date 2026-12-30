package md.alasdair.cute.game

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import md.alasdair.cute.ui.components.outline
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * The doubling cube as drawn (design: Cube): a square of [size] filled with its [stake]'s heat,
 * the stake as its numeral, and six ticks that fill one per double, so the stake reads without
 * colour. Its [state] reads without colour too: held is flat, live stands on a raised ink edge,
 * offered has a dashed border inside a paper halo, raised while this phone can answer it and flat
 * while it can't, and an automatic double adds a second ring.
 * It draws no semantics: the caller names it.
 */
@Composable
fun Cube(stake: Int, state: CubeState, size: Dp, modifier: Modifier = Modifier) {
    val colors = CuteTheme.colors
    val level = heatLevel(stake)
    val content = if (level == 6) colors.onHeat6 else colors.ink
    val radius = CuteTheme.radii.sm
    val raise = CuteTheme.sizes.cubeRaise
    val offered = state == CubeState.Offered || state == CubeState.Waiting
    // The numeral follows the cube's size, never the font scale.
    val numeral = with(LocalDensity.current) { (size * 0.4f).toSp() }
    Box(
        modifier
            .size(size)
            .clearAndSetSemantics {}
            .drawBehind {
                val r = CornerRadius(radius.toPx())
                val edge = raise.toPx()
                val halo = 3.dp.toPx()
                when (state) {
                    CubeState.Live -> drawRoundRect(
                        colors.ink,
                        topLeft = Offset(0f, edge),
                        size = this.size,
                        cornerRadius = r
                    )
                    CubeState.Offered, CubeState.Waiting -> {
                        val around =
                            Size(this.size.width + 2 * halo, this.size.height + 2 * halo)
                        if (state == CubeState.Offered) {
                            drawRoundRect(
                                colors.ink,
                                topLeft = Offset(-halo, -halo + edge),
                                size = around,
                                cornerRadius = r
                            )
                        }
                        drawRoundRect(
                            colors.paper,
                            topLeft = Offset(-halo, -halo),
                            size = around,
                            cornerRadius = r
                        )
                    }
                    CubeState.Automatic -> {
                        val ring = 2.dp.toPx()
                        val out = halo + ring / 2
                        drawRect(
                            colors.ink,
                            topLeft = Offset(-out, -out),
                            size = Size(this.size.width + 2 * out, this.size.height + 2 * out),
                            style = Stroke(ring)
                        )
                    }
                    CubeState.Held -> Unit
                }
            }
            .background(colors.heat[level], RoundedCornerShape(radius))
            .outline(colors.ink, CuteTheme.borders.ruleStrong, dashed = offered),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                stake.toString(),
                style = CuteTheme.type.cube.copy(fontSize = numeral),
                color = content,
                textAlign = TextAlign.Center
            )
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(6) { tick ->
                    Box(
                        Modifier
                            .size(3.dp, 2.dp)
                            .background(if (tick < level) content else colors.ruleFaint)
                    )
                }
            }
        }
    }
}

/** heat-0 … heat-6: the number of doubles that took the stake from 1 to [stake]. */
private fun heatLevel(stake: Int): Int =
    (31 - Integer.numberOfLeadingZeros(stake.coerceAtLeast(1))).coerceIn(0, 6)

@Preview
@Composable
private fun CubePreview() {
    CuteTheme {
        Row(
            Modifier.background(CuteTheme.colors.paper).padding(CuteTheme.spacing.space3),
            horizontalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space4)
        ) {
            Cube(1, CubeState.Live, 40.dp)
            Cube(4, CubeState.Held, 40.dp)
            Cube(8, CubeState.Offered, 36.dp)
            Cube(8, CubeState.Waiting, 36.dp)
            Cube(16, CubeState.Automatic, 40.dp)
            Cube(64, CubeState.Held, 40.dp)
        }
    }
}
