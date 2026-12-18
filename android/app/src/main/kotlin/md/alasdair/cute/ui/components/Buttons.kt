package md.alasdair.cute.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * An answer to what the game asks (design: AnswerButtons): an `ink` button at least `answer-h`
 * high, its [label] in `button` at 18 and its [consequence] under it in `consequence`, `on-ink`
 * at 78%. Neither answer is primary; each is one button for screen readers. On a
 * [TapSafeguarded] screen its taps are guarded.
 */
@Composable
fun AnswerButton(
    label: String,
    consequence: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val colors = CuteTheme.colors
    Column(
        modifier
            .heightIn(min = CuteTheme.sizes.answerH)
            .background(if (enabled) colors.ink else colors.disabledInk, controlShape())
            .tapGuarded()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = CuteTheme.spacing.space2),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
    ) {
        Text(
            label,
            style = CuteTheme.type.answer,
            color = colors.onInk,
            textAlign = TextAlign.Center
        )
        Text(
            consequence,
            style = CuteTheme.type.consequence,
            color = colors.onInk.copy(alpha = 0.78f),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun controlShape() = RoundedCornerShape(CuteTheme.radii.sm)

/** A rectangular outline drawn inside the bounds, solid or dashed (design: paused). */
@Composable
fun Modifier.outline(color: Color, width: Dp, dashed: Boolean = false): Modifier {
    val radius = CuteTheme.radii.sm
    return drawWithContent {
        drawContent()
        val stroke = width.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(stroke / 2, stroke / 2),
            size = Size(size.width - stroke, size.height - stroke),
            cornerRadius = CornerRadius(radius.toPx()),
            style = Stroke(
                width = stroke,
                pathEffect = if (dashed) {
                    PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
                } else {
                    null
                }
            )
        )
    }
}

@Preview
@Composable
private fun AnswerButtonPreview() {
    CuteTheme {
        Row(
            Modifier.background(CuteTheme.colors.paper).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AnswerButton("Take", "Play for 8 points", {}, Modifier.weight(1f))
            AnswerButton("Decline", "Black wins 4 points", {}, Modifier.weight(1f))
        }
    }
}
