package md.alasdair.cute.localgame

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import md.alasdair.cute.R
import md.alasdair.cute.more.MoreRow
import md.alasdair.cute.more.MoreSection
import md.alasdair.cute.more.MoreSheet
import md.alasdair.cute.more.MoreSwitchRow
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * Pass-and-play's More (design: MoreSheet, 6.9; local-game#C33): Settings, with the Automatic
 * doubles switch, which is nowhere else (C19), paused unless [switchEnabled]; This match, with
 * New match, which asks first (C13); then Help, with About.
 */
@Composable
internal fun PassAndPlayMoreSheet(
    automaticDoubles: Boolean,
    switchEnabled: Boolean,
    onAutomaticDoublesChanged: (Boolean) -> Unit,
    onNewMatch: () -> Unit,
    onDone: () -> Unit
) {
    MoreSheet(onDone) {
        MoreSection(stringResource(R.string.settings)) {
            MoreSwitchRow(
                stringResource(R.string.automatic_doubles),
                stringResource(R.string.automatic_doubles_description),
                checked = automaticDoubles,
                enabled = switchEnabled,
                onCheckedChange = onAutomaticDoublesChanged
            )
        }
        MoreSection(stringResource(R.string.this_match)) {
            MoreRow(
                stringResource(R.string.new_match),
                description = stringResource(R.string.new_match_description),
                onClick = onNewMatch
            )
        }
    }
}

@Preview
@Composable
private fun PassAndPlayMoreSheetPreview() {
    CuteTheme {
        PassAndPlayMoreSheet(
            automaticDoubles = false,
            switchEnabled = true,
            onAutomaticDoublesChanged = {},
            onNewMatch = {},
            onDone = {}
        )
    }
}
