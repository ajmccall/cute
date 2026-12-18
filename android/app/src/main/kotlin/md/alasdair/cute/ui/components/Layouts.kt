package md.alasdair.cute.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.semantics.requestFocus
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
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

/**
 * Makes this element focusable, for screen readers and keys, where it is: unlike `focusable()`,
 * taking focus never scrolls it into view, so the screen never scrolls by itself when the app
 * moves focus to it (local-game#C35).
 */
fun Modifier.focusInPlace(): Modifier = this then FocusInPlaceElement

private data object FocusInPlaceElement : ModifierNodeElement<FocusInPlaceNode>() {
    override fun create() = FocusInPlaceNode()

    override fun update(node: FocusInPlaceNode) = Unit

    override fun InspectorInfo.inspectableProperties() {
        name = "focusInPlace"
    }
}

private class FocusInPlaceNode :
    DelegatingNode(),
    SemanticsModifierNode {
    private var focused = false
    private val target = delegate(FocusTargetModifierNode(onFocusChange = ::onFocusChange))

    private fun onFocusChange(previous: FocusState, current: FocusState) {
        if (current.isFocused != focused) {
            focused = current.isFocused
            invalidateSemantics()
        }
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        focused = this@FocusInPlaceNode.focused
        requestFocus { target.requestFocus() }
    }
}

@Preview(widthDp = 360)
@Composable
private fun TallestOfPreview() {
    CuteTheme {
        TallestOf(
            templates = listOf { Text("One\nTwo\nThree", style = CuteTheme.type.body) },
            Modifier.background(CuteTheme.colors.paper)
        ) {
            Text("As tall as three lines", style = CuteTheme.type.body)
        }
    }
}
