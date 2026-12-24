package md.alasdair.cute.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * The design system's tokens, mapped into the app in this one place.
 *
 * Source: docs/design/system/tokens.json (the design's guide is docs/design/system/README.md).
 * Each value keeps the token's name, in camel case. Components read them through
 * `CuteTheme.colors`, `.type`, `.spacing`, `.borders`, `.radii` and `.sizes`; Material's own
 * components read the same values through the `MaterialTheme` that Theme.kt builds from these.
 * There is one theme, paper: nothing here follows the phone's dark theme, contrast or dynamic
 * colour (home#C11).
 */

/** tokens.json `color`. Alpha tokens are written as #AARRGGBB. */
@Immutable
data class CuteColors(
    val paper: Color = Color(0xFFF7F6F2),
    val white: Color = Color(0xFFFFFFFF),
    val ink: Color = Color(0xFF111111),
    val inkSoft: Color = Color(0xFF3A3A37),
    val inkMuted: Color = Color(0xFF5E5E5A),
    val onInk: Color = paper,
    val ruleFaint: Color = Color(0x2E111111),
    val disabledInk: Color = Color(0xFF6E6E69),
    val disabledRule: Color = Color(0xFF8A8A84),
    val boardLight: Color = Color(0xFFF1EEE6),
    val boardDark: Color = Color(0xFFCFCABD),
    val boardDim: Color = Color(0x4DF7F6F2),
    val frameHinge: Color = Color(0x80F7F6F2),
    /** heat-0 … heat-6: the cube's fill at stakes 1, 2, 4, 8, 16, 32 and 64, in that order. */
    val heat: List<Color> = listOf(
        Color(0xFFFFFFFF),
        Color(0xFFFCEDE6),
        Color(0xFFF9D5C6),
        Color(0xFFF2AE95),
        Color(0xFFE9805F),
        Color(0xFFDD5539),
        Color(0xFFC2321C)
    ),
    val onHeat6: Color = white,
    val signal: Color = heat[5],
    val signalText: Color = Color(0xFFB33A21),
    val focus: Color = ink
)

/**
 * tokens.json `type`: one style per design role. Sizes are in sp, so each grows with the
 * system font scale, nonlinearly to 200% as Android's own table does. The `label` styles are
 * uppercase in the design: callers pass uppercase text. Two roles don't follow the font scale:
 * the lockup (artwork, never live text) and `cube`, whose numeral is 0.4 × the cube's size in
 * dp (convert with `Dp.toSp()` at the call site so it doesn't scale).
 */
@Immutable
data class CuteType(
    val status: TextStyle,
    /** `status` at 24, on a Banner outside the game screen. */
    val banner: TextStyle,
    val decision: TextStyle,
    val option: TextStyle,
    val button: TextStyle,
    /** `button` at 18 on the answer buttons. */
    val answer: TextStyle,
    val action: TextStyle,
    val body: TextStyle,
    val bodySm: TextStyle,
    val consequence: TextStyle,
    val label: TextStyle,
    val labelSm: TextStyle,
    val number: TextStyle,
    val cube: TextStyle
)

/** tokens.json `spacing`. */
@Immutable
data class CuteSpacing(
    val space1: Dp = 4.dp,
    val space2: Dp = 8.dp,
    val space3: Dp = 12.dp,
    val space4: Dp = 16.dp,
    val space5: Dp = 20.dp,
    val space6: Dp = 24.dp,
    val space8: Dp = 32.dp,
    /** iOS's home indicator; on Android the navigation bar inset takes its place. */
    val safeBottom: Dp = 34.dp
)

/** tokens.json `border`. */
@Immutable
data class CuteBorders(val hairline: Dp = 1.dp, val rule: Dp = 1.5.dp, val ruleStrong: Dp = 2.dp)

/** tokens.json `radius`: the system is square. */
@Immutable
data class CuteRadii(val none: Dp = 0.dp, val sm: Dp = 2.dp)

/** tokens.json `size`, with Android's own values where the design gives them. */
@Immutable
data class CuteSizes(
    /** 44 on iOS; 48 dp on Android (rule 5.2). The touch area grows, the drawing doesn't. */
    val tapMin: Dp = 48.dp,
    /** The top app bar on Android (design: NavBar). */
    val navBar: Dp = 56.dp,
    val buttonH: Dp = 52.dp,
    val answerH: Dp = 64.dp,
    /** More in the online actions row, beside the move arrows. */
    val moreWidth: Dp = 52.dp,
    val frameEdge: Dp = 6.dp,
    /** The board on the 390-wide reference phone; elsewhere the screen width less the frame. */
    val board: Dp = 378.dp,
    val stripH: Dp = 48.dp,
    /** An online Clock, no narrower than this and wider only for larger digits. */
    val clockWidth: Dp = 65.dp,
    val clockHeight: Dp = 28.dp,
    /** Between a Clock's border and its digits. */
    val clockInset: Dp = 5.dp,
    /** A Clock on the strip's second line, at the largest text sizes. */
    val clockLargeHeight: Dp = 40.dp,
    val clockLargeBorder: Dp = 3.dp,
    val cubeStrip: Dp = 40.dp,
    val cubeCentre: Dp = 36.dp,
    val cubeRaise: Dp = 3.dp,
    val capturePiece: Dp = 22.dp,
    /** A captured piece when more than eight are shown. */
    val capturePieceSmall: Dp = 16.dp,
    /** The lockup artwork (assets/Lockup/lockup.svg), the same at every text size. */
    val lockupWidth: Dp = 250.99.dp,
    val lockupHeight: Dp = 162.84.dp,
    /** The forward arrow's square on a Home mode row. */
    val modeArrow: Dp = 44.dp,
    /** A Home mode row's minimum height. */
    val modeRowMin: Dp = 120.dp
)

/** Every token, as `CuteTheme` provides it. */
@Immutable
data class CuteTokens(
    val colors: CuteColors = CuteColors(),
    val type: CuteType = cuteType(),
    val spacing: CuteSpacing = CuteSpacing(),
    val borders: CuteBorders = CuteBorders(),
    val radii: CuteRadii = CuteRadii(),
    val sizes: CuteSizes = CuteSizes()
)
