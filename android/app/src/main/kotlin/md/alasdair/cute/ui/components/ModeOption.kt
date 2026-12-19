package md.alasdair.cute.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * Home's list of modes (design: ModeOption): a `rule-strong` ink rule, then [content], each
 * row a [ModeOption]. [label] names the list for screen readers.
 */
@Composable
fun ModeList(label: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().semantics { contentDescription = label }) {
        HorizontalDivider(thickness = CuteTheme.borders.ruleStrong, color = CuteTheme.colors.ink)
        content()
    }
}

/**
 * A Home row that opens a mode: its title in `option`, a description in `body` and `ink-soft`,
 * and a square forward arrow, with a `hairline` ink rule below. The whole row is one button;
 * it has no selected state. Padding 18 and 2, a 16 gap before the arrow and 6 between the
 * lines are the component's own (ModeOption README, Screens 12.1).
 */
@Composable
fun ModeOption(
    title: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = CuteTheme.colors
    val sizes = CuteTheme.sizes
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = sizes.modeRowMin)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(vertical = 18.dp, horizontal = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space4),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = CuteTheme.type.option, color = colors.ink)
                Text(description, style = CuteTheme.type.body, color = colors.inkSoft)
            }
            Box(
                Modifier
                    .size(sizes.modeArrow)
                    .border(CuteTheme.borders.ruleStrong, colors.ink),
                contentAlignment = Alignment.Center
            ) {
                Icon(CuteIcons.Forward, contentDescription = null, tint = colors.ink)
            }
        }
        HorizontalDivider(thickness = CuteTheme.borders.hairline, color = colors.ink)
    }
}

@Preview
@Composable
private fun ModeOptionPreview() {
    CuteTheme {
        ModeList("Choose how to play") {
            ModeOption("Pass-and-play", "Two players on one phone. Play a match to 15 points.", {})
            ModeOption("Online play", "Two players on separate phones using the same Wi-Fi.", {})
        }
    }
}
