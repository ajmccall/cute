package md.alasdair.cute.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * An answer to what the game asks (design: AnswerButtons): Material's [Button] restyled from the
 * tokens, `ink` and at least `answer-h` high, its [label] in `button` at 18 and its
 * [consequence] under it in `consequence`, `on-ink` at 78%. Neither answer is primary; each is
 * one button for screen readers, which read the consequence as [spoken]. Paused, when not
 * [enabled], it takes every button's paused look: no fill, a dashed `disabled-rule` border and its
 * words in `disabled-ink`. On a [TapSafeguarded] screen its taps are guarded.
 */
@Composable
fun AnswerButton(
    label: String,
    consequence: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    spoken: String = consequence
) {
    val colors = CuteTheme.colors
    val words = if (enabled) colors.onInk else colors.disabledInk
    Button(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = CuteTheme.sizes.answerH)
            .then(
                if (enabled) {
                    Modifier
                } else {
                    Modifier.outline(colors.disabledRule, CuteTheme.borders.rule, dashed = true)
                }
            )
            .tapGuarded(),
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.ink,
            contentColor = colors.onInk,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = colors.disabledInk
        ),
        elevation = null,
        contentPadding = PaddingValues(
            horizontal = ANSWER_PADDING,
            vertical = CuteTheme.spacing.space2
        )
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
        ) {
            Text(
                label,
                style = CuteTheme.type.answer,
                color = words,
                textAlign = TextAlign.Center
            )
            Text(
                consequence,
                if (spoken == consequence) {
                    Modifier
                } else {
                    Modifier.semantics { contentDescription = spoken }
                },
                style = CuteTheme.type.consequence,
                color = if (enabled) colors.onInk.copy(alpha = 0.78f) else words,
                textAlign = TextAlign.Center
            )
        }
    }
}

/** An answer button's padding at each side: narrow, so two fit a row on a small phone. */
private val ANSWER_PADDING = 6.dp

/** The design's dash, for a paused control or an unconfirmed square: 4 on, 3 off. */
fun Density.designDash(): PathEffect =
    PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))

/** An outline of this [shape] drawn inside the bounds, solid or dashed (design: paused). */
@Composable
fun Modifier.outline(
    color: Color,
    width: Dp,
    dashed: Boolean = false,
    shape: Shape = RoundedCornerShape(CuteTheme.radii.sm)
): Modifier = drawWithContent {
    drawContent()
    val stroke = width.toPx()
    val inside = Size(size.width - stroke, size.height - stroke)
    translate(stroke / 2, stroke / 2) {
        drawOutline(
            shape.createOutline(inside, layoutDirection, this),
            color,
            style = Stroke(width = stroke, pathEffect = if (dashed) designDash() else null)
        )
    }
}

@Preview
@Composable
private fun AnswerButtonPreview() {
    CuteTheme {
        Row(
            Modifier.background(CuteTheme.colors.paper).padding(CuteTheme.spacing.space3),
            horizontalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space2)
        ) {
            AnswerButton("Take", "Play for 8 points", {}, Modifier.weight(1f))
            AnswerButton("Decline", "Black wins 4 points", {}, Modifier.weight(1f), enabled = false)
        }
    }
}
