package md.alasdair.cute.onlinegame

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import md.alasdair.cute.R
import md.alasdair.cute.more.MoreSection
import md.alasdair.cute.more.MoreSheet
import md.alasdair.cute.more.MoreValueRow
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * More on the online board (design: MoreSheet, 5.6; online-game#C37): Settings, with Automatic
 * doubles shown as always on, with no switch, then Help, with About. No This match section.
 */
@Composable
internal fun OnlineMoreSheet(onDone: () -> Unit) {
    MoreSheet(onDone) {
        MoreSection(stringResource(R.string.settings)) {
            MoreValueRow(
                stringResource(R.string.automatic_doubles),
                stringResource(R.string.online_automatic_doubles_description),
                stringResource(R.string.online_automatic_doubles_value)
            )
        }
    }
}

@Preview
@Composable
private fun OnlineMoreSheetPreview() {
    CuteTheme { OnlineMoreSheet(onDone = {}) }
}
