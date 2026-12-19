package md.alasdair.cute.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * A screen outside a game (design: Screens outside a game, 12.2): one [headline] in `status`,
 * 8 below the nav bar at x 16; the [body] 8 below it, its paragraphs 12 apart; and the
 * [buttons] at the bottom, 10 apart. The whole column scrolls when it doesn't fit, as at the
 * largest text sizes: nothing is pinned. [headlineModifier] goes on the headline.
 */
@Composable
fun OutsideGameScreen(
    headline: String,
    modifier: Modifier = Modifier,
    headlineModifier: Modifier = Modifier,
    buttons: @Composable ColumnScope.() -> Unit = {},
    body: @Composable ColumnScope.() -> Unit = {}
) {
    val spacing = CuteTheme.spacing
    BoxWithConstraints(modifier.fillMaxSize().safeDrawingPadding()) {
        val viewport = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Column(
                Modifier
                    .heightIn(min = viewport)
                    .padding(horizontal = spacing.space4)
                    .padding(top = spacing.space2, bottom = spacing.space4)
            ) {
                Text(
                    headline,
                    headlineModifier.fillMaxWidth().semantics { heading() },
                    style = CuteTheme.type.status,
                    color = CuteTheme.colors.ink
                )
                Spacer(Modifier.height(spacing.space2))
                Column(verticalArrangement = Arrangement.spacedBy(spacing.space3), content = body)
                Spacer(Modifier.weight(1f).heightIn(min = spacing.space6))
                Column(verticalArrangement = Arrangement.spacedBy(BUTTON_GAP), content = buttons)
            }
        }
    }
}

/** The buttons' gap outside a game (design: Screens outside a game, 12.2). */
private val BUTTON_GAP = 10.dp

/** A body paragraph outside a game: `body` in `ink-soft`. */
@Composable
fun BodyText(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = CuteTheme.type.body, color = CuteTheme.colors.inkSoft)
}

/**
 * The block between rules outside a game, as Waiting for an opponent and Resume draw it: a
 * `rule-strong` ink rule above, [content], and a `hairline` ink rule below.
 */
@Composable
fun RuledBlock(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = CuteTheme.colors
    val borders = CuteTheme.borders
    Column(
        modifier
            .fillMaxWidth()
            .drawBehind {
                drawRect(colors.ink, size = Size(size.width, borders.ruleStrong.toPx()))
                val hairline = borders.hairline.toPx()
                drawRect(
                    colors.ink,
                    topLeft = Offset(0f, size.height - hairline),
                    size = Size(size.width, hairline)
                )
            }
            .padding(vertical = CuteTheme.spacing.space4)
    ) { content() }
}

/**
 * The design's Banner: a white, ruled notice outside the game screen for a request that may
 * not have arrived. [title] is in `banner`, `status` at 24, and is announced once, as a status.
 */
@Composable
fun Banner(title: String, modifier: Modifier = Modifier) {
    val colors = CuteTheme.colors
    Text(
        title,
        modifier
            .fillMaxWidth()
            .background(colors.white)
            .border(CuteTheme.borders.ruleStrong, colors.ink)
            .padding(CuteTheme.spacing.space4)
            .semantics { liveRegion = LiveRegionMode.Polite },
        style = CuteTheme.type.banner,
        color = colors.ink
    )
}

/** The design's two buttons: the one next step, and a second choice or a game action. */
enum class ButtonKind { Primary, Secondary }

/**
 * A button as wide as its place (design: Button): Material's [Button] restyled from the tokens,
 * at least [minHeight] high: 52 outside a game, the 48 dp touch target for a game action in a
 * row. [ButtonKind.Primary] is ink with its label in `button`; [ButtonKind.Secondary] is an ink
 * outline with its label in `action`. A [paused] button keeps its place with a dashed border
 * and its label in `disabled-ink`, and carries the waiting [status] in `label` beside its
 * label, such as "Checking join…", which screen readers hear as its state. A narrow button in
 * a row takes a smaller [horizontalPadding]. On a [TapSafeguarded] screen its taps are guarded.
 */
@Composable
fun CuteButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Primary,
    paused: Boolean = false,
    status: String? = null,
    minHeight: Dp = CuteTheme.sizes.buttonH,
    horizontalPadding: Dp = CuteTheme.spacing.space4
) {
    val colors = CuteTheme.colors
    val primary = kind == ButtonKind.Primary
    val labelColor = when {
        paused -> colors.disabledInk
        primary -> colors.onInk
        else -> colors.ink
    }
    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .then(
                if (paused) {
                    Modifier.outline(colors.disabledRule, CuteTheme.borders.rule, dashed = true)
                } else {
                    Modifier
                }
            )
            .tapGuarded()
            .semantics { if (status != null) stateDescription = status },
        enabled = !paused,
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) colors.ink else Color.Transparent,
            contentColor = labelColor,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = labelColor
        ),
        elevation = null,
        border = if (primary || paused) null else BorderStroke(CuteTheme.borders.rule, colors.ink),
        contentPadding = PaddingValues(
            horizontal = horizontalPadding,
            vertical = CuteTheme.spacing.space2
        )
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(
                CuteTheme.spacing.space2,
                Alignment.CenterHorizontally
            ),
            verticalArrangement = Arrangement.Center,
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text,
                style = if (primary) CuteTheme.type.button else CuteTheme.type.action,
                color = labelColor
            )
            if (status != null) {
                Text(
                    status.uppercase(),
                    Modifier.clearAndSetSemantics {},
                    style = CuteTheme.type.label,
                    color = labelColor
                )
            }
        }
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun OutsideGameScreenPreview() {
    CuteTheme {
        OutsideGameScreen(
            headline = "Online play",
            buttons = {
                CuteButton("Join match", {}, paused = true, status = "Checking join…")
                CuteButton("Sign out", {}, kind = ButtonKind.Secondary)
            }
        ) {
            BodyText("Couldn’t reach the online game service.")
            Banner("Couldn’t reach the online game service.")
        }
    }
}
