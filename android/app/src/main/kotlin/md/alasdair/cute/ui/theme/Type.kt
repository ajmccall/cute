package md.alasdair.cute.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import md.alasdair.cute.R

/*
 * The design's two families, bundled with the app under the SIL Open Font License 1.1, whose
 * texts About shows: res/raw/space_grotesk_license.txt and ibm_plex_mono_license.txt.
 * Space Grotesk 2.0.0 is its variable font, so each weight is a variation; IBM Plex Mono 2.5.0
 * is its four static weights, 400 to 700.
 */

private fun spaceGrotesk(weight: Int) = Font(
    R.font.space_grotesk,
    FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight))
)

/** `display`: words. */
val SpaceGrotesk = FontFamily(
    spaceGrotesk(400),
    spaceGrotesk(500),
    spaceGrotesk(600),
    spaceGrotesk(700)
)

/** `mono`: numbers and labels. */
val IbmPlexMono = FontFamily(
    Font(R.font.ibm_plex_mono_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_mono_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_mono_semibold, FontWeight.SemiBold),
    Font(R.font.ibm_plex_mono_bold, FontWeight.Bold)
)

private fun style(
    family: FontFamily,
    size: Int,
    lineHeight: Double,
    weight: Int,
    letterSpacing: Double = 0.0
) = TextStyle(
    fontFamily = family,
    fontSize = size.sp,
    lineHeight = lineHeight.em,
    fontWeight = FontWeight(weight),
    letterSpacing = letterSpacing.em
)

/** tokens.json `type.groups`, size / line height / weight / letter spacing. */
fun cuteType() = CuteType(
    status = style(SpaceGrotesk, 32, 1.1, 700, -0.02),
    banner = style(SpaceGrotesk, 24, 1.1, 700, -0.02),
    decision = style(SpaceGrotesk, 27, 1.1, 700, -0.02),
    option = style(SpaceGrotesk, 27, 1.1, 700, -0.01),
    button = style(SpaceGrotesk, 17, 1.2, 700),
    answer = style(SpaceGrotesk, 18, 1.2, 700),
    action = style(SpaceGrotesk, 15, 1.2, 600),
    body = style(SpaceGrotesk, 16, 1.4, 400),
    bodySm = style(SpaceGrotesk, 15, 1.35, 400),
    consequence = style(SpaceGrotesk, 13, 1.25, 400),
    label = style(IbmPlexMono, 12, 1.2, 600, 0.06),
    labelSm = style(IbmPlexMono, 11, 1.2, 600, 0.06),
    number = style(IbmPlexMono, 17, 1.1, 600),
    cube = style(IbmPlexMono, 16, 0.9, 600, -0.02)
)
