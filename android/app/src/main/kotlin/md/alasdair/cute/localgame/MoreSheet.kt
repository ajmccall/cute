package md.alasdair.cute.localgame

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import md.alasdair.cute.R
import md.alasdair.cute.ui.components.CapsLabel
import md.alasdair.cute.ui.components.SecondaryButton
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * More (design: MoreSheet), as far as this board needs it: a white sheet from the bottom edge
 * over the screen washed in paper, with the Automatic doubles switch and New match, which asks
 * first. Done and Back close it. Its descriptions, About and focus come with More (#186).
 */
@Composable
internal fun MoreSheet(
    automaticDoubles: Boolean,
    switchEnabled: Boolean,
    onAutomaticDoublesChanged: (Boolean) -> Unit,
    onNewMatch: () -> Unit,
    onDone: () -> Unit
) {
    val colors = CuteTheme.colors
    val title = stringResource(R.string.more)
    Box(
        Modifier
            .fillMaxSize()
            .background(colors.paper.copy(alpha = 0.72f))
            // The wash takes taps, so nothing under the sheet starts while it is open.
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDone
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(colors.white)
                .drawBehind {
                    drawRect(colors.ink, size = Size(size.width, 2.dp.toPx()))
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 34.dp)
                .testTag("more")
                .semantics { paneTitle = title },
            verticalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space4)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    Modifier.weight(1f).semantics { heading() },
                    style = CuteTheme.type.decision,
                    color = colors.ink
                )
                SecondaryButton(stringResource(R.string.done), onDone, Modifier.width(96.dp))
            }
            Section(stringResource(R.string.settings)) {
                SwitchRow(
                    stringResource(R.string.automatic_doubles),
                    automaticDoubles,
                    switchEnabled,
                    onAutomaticDoublesChanged
                )
            }
            Section(stringResource(R.string.this_match)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable(role = Role.Button, onClick = onNewMatch),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.new_match),
                        Modifier.weight(1f),
                        style = CuteTheme.type.button,
                        color = colors.ink
                    )
                    Text("→", style = CuteTheme.type.button, color = colors.ink)
                }
            }
        }
    }
}

@Composable
private fun Section(caption: String, content: @Composable () -> Unit) {
    val colors = CuteTheme.colors
    Column {
        CapsLabel(caption, Modifier.padding(bottom = 6.dp), color = colors.inkMuted)
        Box(
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRect(colors.ink, size = Size(size.width, 2.dp.toPx()))
                    drawRect(
                        colors.ink.copy(alpha = 0.18f),
                        Offset(0f, size.height - 1.dp.toPx()),
                        Size(size.width, 1.dp.toPx())
                    )
                }
        ) { content() }
    }
}

/** A row with the square switch (design: MoreSheet): ON or OFF written beside it. */
@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = CuteTheme.colors
    val ink = if (enabled) colors.ink else colors.disabledInk
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space2)
    ) {
        Text(label, Modifier.weight(1f), style = CuteTheme.type.button, color = ink)
        CapsLabel(stringResource(if (checked) R.string.on else R.string.off), color = ink)
        Box(
            Modifier
                .size(56.dp, 32.dp)
                .background(if (checked) ink else colors.paper)
                .border(CuteTheme.borders.ruleStrong, ink)
                .padding(5.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Box(Modifier.size(20.dp).background(if (checked) colors.paper else ink))
        }
    }
}
