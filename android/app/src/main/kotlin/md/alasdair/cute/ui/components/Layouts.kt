package md.alasdair.cute.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * Text in a `label` style, which the design sets in capitals: shown uppercase, and read as
 * [text] is written, so a screen reader doesn't spell it out.
 */
@Composable
fun CapsLabel(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = CuteTheme.type.label,
    color: Color = CuteTheme.colors.ink
) {
    Text(
        text.uppercase(LocalConfiguration.current.locales[0]),
        modifier.semantics { contentDescription = text },
        style = style,
        color = color
    )
}

/**
 * Lays out [content] at least as tall as the tallest of [templates] at the same width, so a
 * band keeps one height whatever it holds now (design: GameScreen). The templates are measured,
 * never drawn, and have no semantics.
 */
@Composable
fun TallestOf(
    templates: List<@Composable () -> Unit>,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    SubcomposeLayout(modifier) { constraints ->
        val loose = constraints.copy(minHeight = 0)
        val tallest = templates.mapIndexed { index, template ->
            subcompose("template-$index") {
                Box(Modifier.clearAndSetSemantics {}) { template() }
            }.maxOfOrNull { it.measure(loose).height } ?: 0
        }.maxOrNull() ?: 0
        val minHeight = maxOf(tallest, constraints.minHeight)
        val placeables = subcompose("content", content).map {
            it.measure(constraints.copy(minHeight = minHeight))
        }
        val height = maxOf(minHeight, placeables.maxOfOrNull { it.height } ?: 0)
        layout(constraints.maxWidth, height) {
            placeables.forEach { it.place(0, 0) }
        }
    }
}
