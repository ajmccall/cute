package md.alasdair.cute.onlinegame

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import md.alasdair.cute.chess.Side

/**
 * Checks that [side]'s strip shows its Player's match total as [shown], after the name, and
 * says it as [spoken], with the name.
 */
internal fun ComposeTestRule.assertTotal(side: Side, shown: String, spoken: String) {
    onNodeWithTag("score-${side.name}").assertTextEquals(shown)
    onNode(hasAnyAncestor(hasTestTag("strip-${side.name}")) and hasContentDescription(spoken))
        .assertExists()
}
