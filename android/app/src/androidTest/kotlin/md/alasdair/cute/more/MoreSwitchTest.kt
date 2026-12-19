package md.alasdair.cute.more

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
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
 * More's switch is the design's square switch (design: MoreSheet): 56 × 32 with a `rule-strong`
 * border and square corners; on is an `ink` track with a 20 × 20 `paper` knob at the right, off
 * a `paper` track with an `ink` knob at the left, each knob 4 inside the border. Paused, its
 * `ink` is `disabled-ink`. Screen readers get one switch, the row, with its name and state.
 */
@RunWith(AndroidJUnit4::class)
class MoreSwitchTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val colors = CuteColors()

    @Test
    fun theSwitchIsTheDesignsSquareSwitch_onOffAndPaused() {
        var toggled by mutableStateOf(false)
        rule.setContent {
            CuteTheme {
                Column(
                    Modifier
                        .background(CuteTheme.colors.white)
                        .padding(CuteTheme.spacing.space3)
                ) {
                    var checked by remember { mutableStateOf(false) }
                    SwitchRow(OFF, checked = checked, enabled = true) {
                        checked = it
                        toggled = it
                    }
                    SwitchRow(ON, checked = true, enabled = true)
                    SwitchRow(PAUSED_OFF, checked = false, enabled = false)
                    SwitchRow(PAUSED_ON, checked = true, enabled = false)
                }
            }
        }

        assertSwitch(OFF, on = false, ink = colors.ink)
        assertSwitch(ON, on = true, ink = colors.ink)
        assertSwitch(PAUSED_OFF, on = false, ink = colors.disabledInk)
        assertSwitch(PAUSED_ON, on = true, ink = colors.disabledInk)

        // One switch for screen readers, the row: its name, its state, and the row's whole height
        // to tap (at least the 48 dp minimum).
        rule.onNodeWithTag(OFF)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Off"))
            .assertTextEquals(TITLE, DESCRIPTION, includeEditableText = false)
            .assertIsOff()
            .assertIsEnabled()
            .performClick()
        rule.waitForIdle()
        assertTrue("Tapping the row turns it on", toggled)
        rule.onNodeWithTag(OFF)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "On"))
            .assertIsOn()
        rule.onNodeWithTag(PAUSED_ON).assertIsOn().assertIsNotEnabled()
        val height = rule.onNodeWithTag(ON).fetchSemanticsNode().size.height
        assertTrue("48 dp to tap", height >= 48 * rule.density.density)
    }

    @Composable
    private fun SwitchRow(
        tag: String,
        checked: Boolean,
        enabled: Boolean,
        onChange: (Boolean) -> Unit = {}
    ) {
        MoreSwitchRow(
            TITLE,
            DESCRIPTION,
            checked = checked,
            enabled = enabled,
            onCheckedChange = onChange,
            modifier = Modifier.width(320.dp).testTag(tag)
        )
    }

    /**
     * The switch sits at the end of its row, centred: reads its pixels in dp from its own top
     * left corner. [on] says where the knob is; [ink] is the border's colour, and the knob's or
     * the track's.
     */
    private fun assertSwitch(tag: String, on: Boolean, ink: Color) {
        val pixels = rule.onNodeWithTag(tag).captureToImage().toPixelMap()
        val density = rule.density.density
        val left = pixels.width - (WIDTH * density).roundToInt()
        val top = (pixels.height - (HEIGHT * density).roundToInt()) / 2
        val at = { x: Float, y: Float ->
            pixels[left + (x * density).roundToInt(), top + (y * density).roundToInt()]
        }
        val knob = if (on) colors.paper else ink
        val track = if (on) ink else colors.paper
        val knobLeft = if (on) 30f else 6f

        // 56 × 32: the sheet's white just outside it, its border just inside.
        assertClose("$tag: white left of it", colors.white, at(-2f, 16f))
        assertClose("$tag: white above it", colors.white, at(28f, -2f))
        assertClose("$tag: white below it", colors.white, at(28f, HEIGHT + 2f))
        assertClose("$tag: left border", ink, at(1f, 16f))
        assertClose("$tag: right border", ink, at(WIDTH - 1f, 16f))
        // Square corners, not a pill's.
        for ((x, y) in listOf(
            1f to 1f,
            WIDTH - 1f to 1f,
            1f to HEIGHT - 1f,
            WIDTH - 1f to HEIGHT - 1f
        )) {
            assertClose("$tag: square corner at $x, $y", ink, at(x, y))
        }
        // A square knob, 20 × 20, 4 inside the border, its corners filled too.
        for ((x, y) in listOf(10f to 16f, 1f to 1f, 19f to 1f, 1f to 19f, 19f to 19f)) {
            assertClose("$tag: knob at $x, $y", knob, at(knobLeft + x, 6f + y))
        }
        // The track round it: in the gap to the border, and where the knob isn't.
        assertClose("$tag: track above the knob", track, at(knobLeft + 10f, 4f))
        assertClose("$tag: track left of the knob", track, at(knobLeft - 2f, 16f))
        assertClose("$tag: track right of the knob", track, at(knobLeft + 22f, 16f))
        assertClose("$tag: track where the knob isn't", track, at(if (on) 16f else 40f, 16f))
    }

    private fun Color.isClose(other: Color) = abs(red - other.red) < CLOSE &&
        abs(green - other.green) < CLOSE &&
        abs(blue - other.blue) < CLOSE

    private fun assertClose(message: String, expected: Color, actual: Color) =
        assertTrue("$message: expected $expected, was $actual", actual.isClose(expected))

    private companion object {
        const val TITLE = "Automatic doubles"
        const val DESCRIPTION = "At set points in a game you both choose privately."
        const val OFF = "off"
        const val ON = "on"
        const val PAUSED_OFF = "paused-off"
        const val PAUSED_ON = "paused-on"
        const val WIDTH = 56f
        const val HEIGHT = 32f

        /** Within about two steps of 255 in each channel, for the capture's rounding. */
        const val CLOSE = 0.01f
    }
}
