package md.alasdair.cute.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Every token of the design system (Tokens.kt). The cube, board, strips and other custom
 * components read it through [CuteTheme]; Material's own components read [MaterialTheme], which
 * [CuteTheme] builds from the same tokens.
 */
val LocalCuteTokens = staticCompositionLocalOf { Paper }

/** The one theme's tokens. */
private val Paper = CuteTokens()
private val PaperColorScheme = Paper.materialColors()
private val PaperTypography = Paper.type.materialTypography()
private val PaperShapes = Paper.radii.materialShapes()

/**
 * The app's one theme, paper (AGENTS.md, Android design system and Deviations). It extends
 * [MaterialTheme] with the design's tokens and never follows the phone's dark theme or dynamic
 * colour (home#C11), so it takes no appearance parameter.
 */
@Composable
fun CuteTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalCuteTokens provides Paper) {
        MaterialTheme(
            colorScheme = PaperColorScheme,
            typography = PaperTypography,
            shapes = PaperShapes,
            content = content
        )
    }
}

/** The tokens inside [CuteTheme], read as `CuteTheme.colors.ink`, like `MaterialTheme`. */
object CuteTheme {
    val colors: CuteColors
        @Composable @ReadOnlyComposable
        get() = LocalCuteTokens.current.colors
    val type: CuteType
        @Composable @ReadOnlyComposable
        get() = LocalCuteTokens.current.type
    val spacing: CuteSpacing
        @Composable @ReadOnlyComposable
        get() = LocalCuteTokens.current.spacing
    val borders: CuteBorders
        @Composable @ReadOnlyComposable
        get() = LocalCuteTokens.current.borders
    val radii: CuteRadii
        @Composable @ReadOnlyComposable
        get() = LocalCuteTokens.current.radii
    val sizes: CuteSizes
        @Composable @ReadOnlyComposable
        get() = LocalCuteTokens.current.sizes
}

/**
 * Material's colour roles in paper and ink. Material components restyled from the tokens
 * (dialogs, sheets, switches, buttons) pick these up; the only colour is the cube's heat, which
 * no Material role carries.
 */
private fun CuteTokens.materialColors() = with(colors) {
    lightColorScheme(
        primary = ink,
        onPrimary = onInk,
        primaryContainer = white,
        onPrimaryContainer = ink,
        inversePrimary = paper,
        secondary = inkSoft,
        onSecondary = onInk,
        secondaryContainer = white,
        onSecondaryContainer = ink,
        tertiary = inkMuted,
        onTertiary = onInk,
        tertiaryContainer = white,
        onTertiaryContainer = ink,
        background = paper,
        onBackground = ink,
        surface = paper,
        onSurface = ink,
        surfaceVariant = boardLight,
        onSurfaceVariant = inkSoft,
        surfaceTint = paper,
        inverseSurface = ink,
        inverseOnSurface = paper,
        error = signalText,
        onError = white,
        errorContainer = white,
        onErrorContainer = ink,
        outline = ink,
        outlineVariant = disabledRule,
        scrim = ink,
        surfaceBright = white,
        surfaceDim = boardLight,
        surfaceContainerLowest = white,
        surfaceContainerLow = white,
        surfaceContainer = white,
        surfaceContainerHigh = white,
        surfaceContainerHighest = white
    )
}

/** Material's type roles from the design's styles, for Material components and older screens. */
private fun CuteType.materialTypography() = Typography(
    displayLarge = status,
    displayMedium = status,
    displaySmall = status,
    headlineLarge = status,
    headlineMedium = decision,
    headlineSmall = decision,
    titleLarge = button,
    titleMedium = button,
    titleSmall = action,
    bodyLarge = body,
    bodyMedium = bodySm,
    bodySmall = consequence,
    labelLarge = action,
    labelMedium = label,
    labelSmall = labelSm
)

/** `radius-sm` on controls; `radius-none` on dialogs and sheets (Material's extra large). */
private fun CuteRadii.materialShapes() = Shapes(
    extraSmall = RoundedCornerShape(sm),
    small = RoundedCornerShape(sm),
    medium = RoundedCornerShape(sm),
    large = RoundedCornerShape(sm),
    extraLarge = RoundedCornerShape(none)
)
