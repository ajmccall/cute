package md.alasdair.cute.more

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import md.alasdair.cute.R
import md.alasdair.cute.ui.components.ButtonKind
import md.alasdair.cute.ui.components.CapsLabel
import md.alasdair.cute.ui.components.CuteButton
import md.alasdair.cute.ui.components.CuteIcons
import md.alasdair.cute.ui.components.ScreenLayer
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * More (design: MoreSheet; local-game#C33): a `white` sheet from the bottom edge, with a
 * `rule-strong` top rule, over the whole screen washed in paper at 72%. Its title, More, and
 * Done; the mode's own sections ([sections]: Settings, and This match in Pass-and-play); then
 * Help, whose About Chess Up to 11 is the row nearest the bottom edge and opens About over it
 * (local-game#C34). When it doesn't fit, as at the largest text sizes, the sheet fills the
 * screen and scrolls.
 *
 * Screen readers start on the title. Done and Back call [onDone], and nothing else; Back from
 * About, or from a font's licence, goes back one page instead.
 */
@Composable
fun MoreSheet(
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    sections: @Composable ColumnScope.() -> Unit
) {
    var about by rememberSaveable { mutableStateOf(false) }
    var licence by rememberSaveable { mutableStateOf<BundledFont?>(null) }
    ScreenLayer(
        onDismissRequest = {
            when {
                licence != null -> licence = null
                about -> about = false
                else -> onDone()
            }
        }
    ) {
        val font = licence
        when {
            font != null -> FontLicenceScreen(font, onUp = { licence = null }, modifier)
            about -> AboutScreen(onUp = { about = false }, onFont = { licence = it }, modifier)
            else -> SheetPage(onDone, onAbout = { about = true }, modifier, sections)
        }
    }
}

@Composable
private fun SheetPage(
    onDone: () -> Unit,
    onAbout: () -> Unit,
    modifier: Modifier,
    sections: @Composable ColumnScope.() -> Unit
) {
    val colors = CuteTheme.colors
    val spacing = CuteTheme.spacing
    val rule = CuteTheme.borders.ruleStrong
    val title = stringResource(R.string.more)
    val titleFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { titleFocus.requestFocus() }
    Box(
        modifier
            .fillMaxSize()
            // The wash is in the layer's own window, so a tap on it reaches nothing under it,
            // and closes nothing: only Done and Back do (local-game#C33).
            .background(colors.paper.copy(alpha = 0.72f))
            .statusBarsPadding(),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(colors.white)
                .drawBehind {
                    drawRect(colors.ink, size = Size(size.width, rule.toPx()))
                }
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(
                    start = spacing.space3,
                    end = spacing.space3,
                    top = 14.dp,
                    bottom = spacing.space3
                )
                .testTag("more")
                .semantics { paneTitle = title },
            verticalArrangement = Arrangement.spacedBy(spacing.space4)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.space3)
            ) {
                Text(
                    title,
                    Modifier
                        .weight(1f)
                        .focusRequester(titleFocus)
                        .focusable()
                        .semantics { heading() }
                        .testTag("more-title"),
                    style = CuteTheme.type.decision,
                    color = colors.ink
                )
                CuteButton(
                    stringResource(R.string.done),
                    onDone,
                    Modifier.width(96.dp),
                    kind = ButtonKind.Secondary,
                    minHeight = CuteTheme.sizes.tapMin,
                    horizontalPadding = spacing.space2
                )
            }
            sections()
            MoreSection(stringResource(R.string.help)) {
                MoreRow(stringResource(R.string.about_row), onClick = onAbout)
            }
        }
    }
}

/**
 * A section of More: its caption in `label`, `ink-muted`, over a `rule-strong` rule, then its
 * rows.
 */
@Composable
fun MoreSection(
    caption: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = CuteTheme.colors
    val rule = CuteTheme.borders.ruleStrong
    Column(modifier) {
        CapsLabel(caption, Modifier.padding(bottom = rule), color = colors.inkMuted)
        Column(
            Modifier
                .fillMaxWidth()
                .drawBehind { drawRect(colors.ink, size = Size(size.width, rule.toPx())) }
                .padding(top = rule),
            content = content
        )
    }
}

/**
 * A row of More or About that opens something: [title] in `button`, an optional [description]
 * in `body-sm`, `ink-soft`, and the forward arrow at the end, at least 56 high. One button for
 * screen readers. Paused unless [enabled].
 */
@Composable
fun MoreRow(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    RowFrame(
        modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        title,
        description,
        enabled
    ) {
        Icon(
            CuteIcons.Forward,
            contentDescription = null,
            Modifier.size(CuteTheme.spacing.space6),
            tint = if (enabled) CuteTheme.colors.ink else CuteTheme.colors.disabledInk
        )
    }
}

/**
 * A row with the design's square switch (design: MoreSheet), with ON or OFF written beside it.
 * Screen readers get one switch, the whole row, named by [title], with On or Off as its state.
 * Paused unless [enabled].
 */
@Composable
fun MoreSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = CuteTheme.colors
    val ink = if (enabled) colors.ink else colors.disabledInk
    val state = stringResource(if (checked) R.string.on else R.string.off)
    RowFrame(
        modifier
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .semantics { stateDescription = state },
        title,
        description,
        enabled
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space2)
        ) {
            // The row's state says it: the written word is for the eye only.
            CapsLabel(state, Modifier.clearAndSetSemantics {}, color = ink)
            SquareSwitch(checked, ink)
        }
    }
}

/**
 * The design's switch, drawn only (the row is the control): 56 × 32 in a `rule-strong` [ink]
 * border with `radius-sm` corners; on is an [ink] track with a 20 × 20 `paper` knob at the
 * right, off a `paper` track with an [ink] knob at the left, the knob 4 inside the border.
 * Material's Switch can't take this shape (a pill track, a round thumb), so it isn't used.
 */
@Composable
private fun SquareSwitch(checked: Boolean, ink: Color) {
    val paper = CuteTheme.colors.paper
    val shape = RoundedCornerShape(CuteTheme.radii.sm)
    val border = CuteTheme.borders.ruleStrong
    Box(
        Modifier
            .size(SWITCH_WIDTH, SWITCH_HEIGHT)
            .background(if (checked) ink else paper, shape)
            .border(border, ink, shape)
            .padding(border + CuteTheme.spacing.space1),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Box(Modifier.size(SWITCH_KNOB).background(if (checked) paper else ink))
    }
}

private val SWITCH_WIDTH = 56.dp
private val SWITCH_HEIGHT = 32.dp
private val SWITCH_KNOB = 20.dp

/**
 * A row that only says a setting's [value], with no control (design: MoreSheet, online): its
 * [title] and [description], then the value in `label`, `ink-soft`. Screen readers read the
 * three together.
 */
@Composable
fun MoreValueRow(title: String, description: String, value: String, modifier: Modifier = Modifier) {
    RowFrame(modifier.semantics(mergeDescendants = true) {}, title, description) {
        CapsLabel(value, color = CuteTheme.colors.inkSoft)
    }
}

/** A row of More or About is at least this high (design: MoreSheet). */
private val ROW_MIN = 56.dp

@Composable
private fun RowFrame(
    modifier: Modifier,
    title: String,
    description: String?,
    enabled: Boolean = true,
    end: @Composable () -> Unit
) {
    val colors = CuteTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = ROW_MIN)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space3)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                title,
                style = CuteTheme.type.button,
                color = if (enabled) colors.ink else colors.disabledInk
            )
            if (description != null) {
                Text(description, style = CuteTheme.type.bodySm, color = colors.inkSoft)
            }
        }
        end()
    }
}

@Preview
@Composable
private fun MoreSheetPreview() {
    CuteTheme {
        Box(Modifier.fillMaxSize().background(CuteTheme.colors.paper)) {
            MoreSheet(onDone = {}) {
                MoreSection(stringResource(R.string.settings)) {
                    MoreSwitchRow(
                        stringResource(R.string.automatic_doubles),
                        stringResource(R.string.automatic_doubles_description),
                        checked = false,
                        enabled = true,
                        onCheckedChange = {}
                    )
                }
            }
        }
    }
}
