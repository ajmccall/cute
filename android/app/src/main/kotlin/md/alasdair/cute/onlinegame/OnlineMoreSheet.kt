package md.alasdair.cute.onlinegame

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import md.alasdair.cute.R
import md.alasdair.cute.more.MoreRow
import md.alasdair.cute.more.MoreSection
import md.alasdair.cute.more.MoreSheet
import md.alasdair.cute.more.MoreValueRow
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * More on the online board (design: MoreSheet, 5.6; online-game#C37): Settings, with Automatic
 * doubles shown as always on, with no switch; This match, with Leave match, which asks first,
 * while there is an [onLeaveMatch] (while the match isn't over), paused unless
 * [leaveMatchEnabled]; then Help, with About.
 */
@Composable
internal fun OnlineMoreSheet(
    onLeaveMatch: (() -> Unit)?,
    leaveMatchEnabled: Boolean,
    onDone: () -> Unit
) {
    MoreSheet(onDone) {
        MoreSection(stringResource(R.string.settings)) {
            MoreValueRow(
                stringResource(R.string.automatic_doubles),
                stringResource(R.string.online_automatic_doubles_description),
                stringResource(R.string.online_automatic_doubles_value)
            )
        }
        if (onLeaveMatch != null) {
            MoreSection(stringResource(R.string.this_match)) {
                MoreRow(
                    stringResource(R.string.online_leave_match),
                    description = stringResource(R.string.online_leave_match_description),
                    enabled = leaveMatchEnabled,
                    onClick = onLeaveMatch
                )
            }
        }
    }
}

@Preview
@Composable
private fun OnlineMoreSheetPreview() {
    CuteTheme { OnlineMoreSheet(onLeaveMatch = {}, leaveMatchEnabled = true, onDone = {}) }
}
