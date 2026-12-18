package md.alasdair.cute.more

import androidx.annotation.RawRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import md.alasdair.cute.BuildConfig
import md.alasdair.cute.R
import md.alasdair.cute.ui.components.CapsLabel
import md.alasdair.cute.ui.components.CuteTopAppBar
import md.alasdair.cute.ui.components.Lockup
import md.alasdair.cute.ui.theme.CuteTheme

/** A font the app bundles, with its licence line and the licence's full text. */
enum class BundledFont(
    @param:StringRes val title: Int,
    @param:StringRes val licenceLine: Int,
    @param:RawRes val licenceText: Int
) {
    SpaceGrotesk(
        R.string.font_space_grotesk,
        R.string.licence_space_grotesk,
        R.raw.space_grotesk_license
    ),
    IbmPlexMono(
        R.string.font_ibm_plex_mono,
        R.string.licence_ibm_plex_mono,
        R.raw.ibm_plex_mono_license
    )
}

/**
 * About (design: About, 5.7; local-game#C34): under the top app bar's About, the lockup at 160
 * wide, read as the heading "Chess Up to 11"; the version and build; then Fonts, a row per
 * bundled font with its licence line, which opens the licence's full text.
 */
@Composable
fun AboutScreen(onUp: () -> Unit, onFont: (BundledFont) -> Unit, modifier: Modifier = Modifier) {
    val spacing = CuteTheme.spacing
    val title = stringResource(R.string.about_title)
    Page(title, onUp, modifier.testTag("about")) {
        Lockup(Modifier.padding(top = spacing.space6), width = 160.dp)
        CapsLabel(
            stringResource(R.string.version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
            Modifier.padding(top = spacing.space5),
            color = CuteTheme.colors.inkMuted
        )
        Column(Modifier.padding(top = 28.dp)) {
            MoreSection(stringResource(R.string.fonts)) {
                BundledFont.entries.forEachIndexed { index, font ->
                    if (index > 0) {
                        HorizontalDivider(
                            thickness = CuteTheme.borders.hairline,
                            color = CuteTheme.colors.ink
                        )
                    }
                    MoreRow(
                        stringResource(font.title),
                        description = stringResource(font.licenceLine),
                        onClick = { onFont(font) }
                    )
                }
            }
        }
    }
}

/**
 * A font's licence, in full (local-game#C34). No design draws it: built from About's page, its
 * headings in `label` like a section's caption, its paragraphs in `body`, and its lines of
 * dashes as rules. Back returns to About.
 */
@Composable
fun FontLicenceScreen(font: BundledFont, onUp: () -> Unit, modifier: Modifier = Modifier) {
    val resources = LocalResources.current
    val blocks = remember(font) {
        licenceBlocks(
            resources.openRawResource(font.licenceText).bufferedReader().use { it.readText() }
        )
    }
    val colors = CuteTheme.colors
    Page(stringResource(font.title), onUp, modifier) {
        Column(
            Modifier.padding(top = CuteTheme.spacing.space6).testTag("licence"),
            verticalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space3)
        ) {
            blocks.forEach { block ->
                when (block) {
                    LicenceBlock.Rule -> HorizontalDivider(
                        thickness = CuteTheme.borders.ruleStrong,
                        color = colors.ink
                    )
                    is LicenceBlock.Heading -> CapsLabel(block.text, color = colors.inkMuted)
                    is LicenceBlock.Paragraph ->
                        Text(block.text, style = CuteTheme.type.body, color = colors.ink)
                }
            }
        }
    }
}

private sealed interface LicenceBlock {
    data object Rule : LicenceBlock

    data class Heading(val text: String) : LicenceBlock

    data class Paragraph(val text: String) : LicenceBlock
}

/**
 * A licence's plain text as blocks that wrap to the screen: its hard line breaks joined within
 * each paragraph, a line of dashes as a rule, and a paragraph's first line in capitals, such as
 * PREAMBLE, as a heading of its own. The words are kept as written.
 */
private fun licenceBlocks(text: String): List<LicenceBlock> {
    val blocks = mutableListOf<LicenceBlock>()
    var paragraph: String? = null
    fun endParagraph() {
        paragraph?.let { blocks += LicenceBlock.Paragraph(it) }
        paragraph = null
    }
    for (line in text.lines().map { it.trim() }) {
        val opening = paragraph == null && blocks.lastOrNull() !is LicenceBlock.Heading
        when {
            line.isEmpty() -> endParagraph()
            line.all { it == '-' } -> {
                endParagraph()
                blocks += LicenceBlock.Rule
            }
            opening && line.any(Char::isLetter) && line.none(Char::isLowerCase) ->
                blocks += LicenceBlock.Heading(line)
            else -> paragraph = paragraph?.let { "$it $line" } ?: line
        }
    }
    endParagraph()
    return blocks
}

/** A page over More: the top app bar with [title] and its up arrow, then [content], scrolling. */
@Composable
private fun Page(
    title: String,
    onUp: () -> Unit,
    modifier: Modifier,
    content: @Composable () -> Unit
) {
    Column(
        modifier
            .fillMaxSize()
            .background(CuteTheme.colors.paper)
            .semantics { paneTitle = title }
    ) {
        CuteTopAppBar(
            onUp = onUp,
            title = { Text(title, Modifier.semantics { heading() }) }
        )
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(
                    start = CuteTheme.spacing.space5,
                    end = CuteTheme.spacing.space5,
                    bottom = CuteTheme.spacing.space6
                )
        ) { content() }
    }
}

@Preview
@Composable
private fun AboutScreenPreview() {
    CuteTheme { AboutScreen(onUp = {}, onFont = {}) }
}

@Preview
@Composable
private fun FontLicenceScreenPreview() {
    CuteTheme { FontLicenceScreen(BundledFont.IbmPlexMono, onUp = {}) }
}
