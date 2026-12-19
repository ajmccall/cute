package md.alasdair.cute.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.math.abs
import kotlin.math.roundToInt
import md.alasdair.cute.ui.theme.CuteColors
import md.alasdair.cute.ui.theme.CuteTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every paused button takes the design's one paused look: no fill, a dashed `disabled-rule`
 * border and its words in `disabled-ink` (design handoff: disabled-ink / disabled-rule,
 * "Paused actions, always with a dashed border").
 */
@RunWith(AndroidJUnit4::class)
class PausedButtonTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val colors = CuteColors()

    @Test
    fun aPausedAnswerLooksLikeEveryOtherPausedButton() {
        rule.setContent {
            CuteTheme {
                Column(
                    Modifier
                        .background(CuteTheme.colors.paper)
                        .padding(CuteTheme.spacing.space3),
                    verticalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space3)
                ) {
                    CuteButton(
                        "Resign",
                        {},
                        Modifier.width(200.dp).testTag(GAME_ACTION),
                        kind = ButtonKind.Secondary,
                        paused = true
                    )
                    AnswerButton(
                        "Take",
                        "Play for 8 points",
                        {},
                        Modifier.width(200.dp).testTag(ANSWER),
                        enabled = false
                    )
                }
            }
        }

        for (tag in listOf(GAME_ACTION, ANSWER)) {
            val pixels = rule.onNodeWithTag(tag).captureToImage().toPixelMap()
            val px = { dp: Float -> (dp * rule.density.density).roundToInt() }

            // No fill: the paper shows through inside the border, above the words.
            assertClose("$tag has no fill", colors.paper, pixels[pixels.width / 2, px(4f)])

            // A dashed border in disabled-rule: dashes and gaps along its top edge.
            val edge = (px(0f)..px(1f)).flatMap { y ->
                (px(8f) until pixels.width - px(8f)).map { x -> pixels[x, y] }
            }
            assertTrue("$tag has dashes", edge.any { it.isClose(colors.disabledRule) })
            assertTrue("$tag has gaps", edge.any { it.isClose(colors.paper) })

            // Its words in disabled-ink, the darkest thing drawn.
            assertClose("$tag's words", colors.disabledInk, pixels.darkest())
        }
    }

    private fun PixelMap.darkest(): Color {
        var darkest = Color.White
        for (y in 0 until height) {
            for (x in 0 until width) {
                val pixel = this[x, y]
                if (pixel.sum() < darkest.sum()) darkest = pixel
            }
        }
        return darkest
    }

    private fun Color.sum() = red + green + blue

    private fun Color.isClose(other: Color) =
        abs(red - other.red) < CLOSE &&
            abs(green - other.green) < CLOSE &&
            abs(blue - other.blue) < CLOSE

    private fun assertClose(message: String, expected: Color, actual: Color) =
        assertTrue("$message: expected $expected, was $actual", actual.isClose(expected))

    private companion object {
        const val GAME_ACTION = "game-action"
        const val ANSWER = "answer"

        /** Within about two steps of 255 in each channel, for the capture's rounding. */
        const val CLOSE = 0.01f
    }
}
