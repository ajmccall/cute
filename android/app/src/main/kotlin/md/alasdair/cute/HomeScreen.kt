package md.alasdair.cute

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import md.alasdair.cute.ui.components.Lockup
import md.alasdair.cute.ui.components.ModeList
import md.alasdair.cute.ui.components.ModeOption
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * Home (home#C2, C6, C7; design 12.1): the lockup at the side margin, centred between the
 * status bar and the mode list, which sits 40 above the screen edge, safe area included. When
 * the text is too large for one screen the column scrolls and the lockup keeps its size.
 */
@Composable
fun HomeScreen(onLocal: () -> Unit, onOnline: () -> Unit, modifier: Modifier = Modifier) {
    val spacing = CuteTheme.spacing
    Surface(modifier.fillMaxSize(), color = CuteTheme.colors.paper) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                        )
                    )
                    .padding(horizontal = spacing.space5)
            ) {
                Spacer(Modifier.height(spacing.space8))
                Spacer(Modifier.weight(1f))
                Lockup()
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.height(spacing.space8))
                ModeList(stringResource(R.string.home_modes)) {
                    ModeOption(
                        stringResource(R.string.home_local),
                        stringResource(R.string.home_local_description),
                        onLocal
                    )
                    ModeOption(
                        stringResource(R.string.online_play),
                        stringResource(R.string.home_online_description),
                        onOnline
                    )
                }
                // 40 above the screen edge: the safe area (34, or the navigation bar's inset
                // where that is taller) and 6.
                Spacer(
                    Modifier.windowInsetsBottomHeight(
                        WindowInsets.safeDrawing.union(WindowInsets(bottom = spacing.safeBottom))
                    )
                )
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Preview
@Composable
private fun HomeScreenPreview() {
    CuteTheme { HomeScreen({}, {}) }
}
