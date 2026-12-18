package md.alasdair.cute.onlinegame

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import md.alasdair.cute.R
import md.alasdair.cute.ui.components.CapsLabel
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * The connection chip at the end of the online nav bar (design: ConnectionChip; online-game#C38):
 * CONNECTED beside a filled ink square, CHECKING… and OFFLINE beside an outlined one, in a
 * `rule` ink border at least 28 high. The word always carries the state, and screen readers
 * read it as written. It isn't announced: the band above says what changed.
 */
@Composable
fun ConnectionChip(state: ConnectionChipState, modifier: Modifier = Modifier) {
    val colors = CuteTheme.colors
    val shape = RoundedCornerShape(CuteTheme.radii.sm)
    val word = stringResource(
        when (state) {
            ConnectionChipState.Connected -> R.string.online_chip_connected
            ConnectionChipState.Checking -> R.string.online_chip_checking
            ConnectionChipState.Offline -> R.string.online_chip_offline
        }
    )
    Row(
        modifier
            .padding(end = CuteTheme.spacing.space3)
            .heightIn(min = 28.dp)
            .border(CuteTheme.borders.rule, colors.ink, shape)
            .padding(horizontal = CuteTheme.spacing.space2, vertical = 2.dp)
            .testTag("connection")
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(8.dp)
                .then(
                    if (state == ConnectionChipState.Connected) {
                        Modifier.background(colors.ink)
                    } else {
                        Modifier
                    }
                )
                .border(CuteTheme.borders.hairline, colors.ink)
        )
        CapsLabel(word, style = CuteTheme.type.labelSm)
    }
}

@Preview
@Composable
private fun ConnectionChipPreview() {
    CuteTheme {
        Column(
            Modifier.background(CuteTheme.colors.paper).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ConnectionChipState.entries.forEach { ConnectionChip(it) }
        }
    }
}
