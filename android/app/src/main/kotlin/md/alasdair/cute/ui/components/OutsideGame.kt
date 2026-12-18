package md.alasdair.cute.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * A screen outside a game (design: Screens outside a game, 12.2): one [headline] in `status`,
 * 8 below the nav bar at x 16; the [body] 8 below it, its paragraphs 12 apart; and the
 * [buttons] at the bottom, 10 apart. The whole column scrolls when it doesn't fit, as at the
 * largest text sizes: nothing is pinned.
 */
@Composable
fun OutsideGameScreen(
    headline: String,
    modifier: Modifier = Modifier,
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
                    Modifier.fillMaxWidth().semantics { heading() },
                    style = CuteTheme.type.status,
                    color = CuteTheme.colors.ink
                )
                Spacer(Modifier.height(spacing.space2))
                Column(verticalArrangement = Arrangement.spacedBy(spacing.space3), content = body)
                Spacer(Modifier.weight(1f).heightIn(min = spacing.space6))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = buttons)
            }
        }
    }
}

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
 * not have arrived. [title] is in `status` at 24 and is announced once, as a status.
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
        style = CuteTheme.type.status.copy(fontSize = 24.sp),
        color = colors.ink
    )
}

/** The design's two buttons: the one next step, and a second choice or a game action. */
enum class ButtonKind { Primary, Secondary }

/**
 * A button as wide as its place (design: Button), at least [minHeight] high: 52 outside a game,
 * the 48 dp touch target for a game action in a row. [ButtonKind.Primary] is ink with its label
 * in `button`; [ButtonKind.Secondary] is an ink outline with its label in `action`. A [paused]
 * button keeps its place with a dashed border and its label in `disabled-ink`, and carries the
 * waiting [status] in `label` beside its label, such as "Checking join…", which screen readers
 * hear as its state. A narrow button in a row takes a smaller [horizontalPadding]. On a
 * [TapSafeguarded] screen its taps are guarded.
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
    val borders = CuteTheme.borders
    val radius = CuteTheme.radii.sm
    val shape = RoundedCornerShape(radius)
    val labelStyle = if (kind ==
        ButtonKind.Primary
    ) {
        CuteTheme.type.button
    } else {
        CuteTheme.type.action
    }
    val labelColor = when {
        paused -> colors.disabledInk
        kind == ButtonKind.Primary -> colors.onInk
        else -> colors.ink
    }
    val surface = when {
        paused -> Modifier.drawBehind {
            val stroke = borders.rule.toPx()
            drawRoundRect(
                colors.disabledRule,
                topLeft = Offset(stroke / 2, stroke / 2),
                size = Size(size.width - stroke, size.height - stroke),
                cornerRadius = CornerRadius(radius.toPx()),
                style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
            )
        }
        kind == ButtonKind.Primary -> Modifier.background(colors.ink, shape)
        else -> Modifier.border(borders.rule, colors.ink, shape)
    }
    FlowRow(
        modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .then(surface)
            .tapGuarded()
            .clickable(enabled = !paused, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                if (status != null) stateDescription = status
                if (paused) disabled()
            }
            .padding(horizontal = horizontalPadding, vertical = CuteTheme.spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(
            CuteTheme.spacing.space2,
            Alignment.CenterHorizontally
        ),
        verticalArrangement = Arrangement.Center,
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text,
            style = labelStyle,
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

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun OutsideGameScreenPreview() {
    CuteTheme {
        OutsideGameScreen(
            headline = "Online play",
            buttons = {
                CuteButton("Join game", {}, paused = true, status = "Checking join…")
                CuteButton("Sign out", {}, kind = ButtonKind.Secondary)
            }
        ) {
            BodyText("Couldn’t reach the online game service.")
            Banner("Couldn’t reach the online game service.")
        }
    }
}
