package md.alasdair.cute.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import md.alasdair.cute.R
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * The Chess Up to 11 lockup (design: Wordmark): artwork, never live text, so it keeps its size
 * at every text size. Screen readers read it as one heading, "Chess Up to 11" (home#C2).
 * Home shows it at its own size; About at 160 wide.
 */
@Composable
fun Lockup(modifier: Modifier = Modifier, width: Dp = CuteTheme.sizes.lockupWidth) {
    val sizes = CuteTheme.sizes
    val title = stringResource(R.string.home_title)
    Image(
        painterResource(R.drawable.lockup),
        contentDescription = title,
        modifier = modifier
            .size(width, sizes.lockupHeight * (width / sizes.lockupWidth))
            .semantics { heading() }
    )
}

@Preview
@Composable
private fun LockupPreview() {
    CuteTheme { Lockup() }
}
