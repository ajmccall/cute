package md.alasdair.cute.localgame

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AutomaticDoublesBoardTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)

    @Before fun checkAccessibility() = board.enableAccessibilityChecks()

    @After fun cleanUp() = board.cleanUp()

    @Test fun failedMoveDisablesSwitchUntilRetry() {
        board.launch()
        board.awaitText("White to move")
        board.folder.setWritable(false)
        try {
            board.tap("e2", "e4")
            board.awaitText("Change not saved.")
            rule.onNodeWithText("More").assertDoesNotExist()
            board.folder.setWritable(true)
            rule.onNodeWithText("Retry").performScrollTo().performClick()
            board.awaitText("Black to move")
            board.openMore()
            board.automaticDoubles().assertIsEnabled()
        } finally {
            board.folder.setWritable(true)
        }
    }

    @Test fun failedSwitchDisablesGameActionsUntilRetry() {
        board.launch()
        board.awaitText("White to move")
        board.folder.setWritable(false)
        try {
            board.openMore()
            board.automaticDoubles().performClick()
            board.awaitText("Change not saved.")
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()
            listOf("New match", "Offer double", "More").forEach {
                rule.onNodeWithText(it).assertDoesNotExist()
            }
            board.folder.setWritable(true)
            rule.onNodeWithText("Retry").performScrollTo().performClick()
            awaitSwitchOn()
            board.closeMore()
            rule.onNodeWithTag("square-e2").assertIsEnabled()
        } finally {
            board.folder.setWritable(true)
        }
    }

    @Test fun failedFirstAnswerReopensAtTheFirstPrompt() {
        board.seed("4k3/8/8/8/8/8/4P3/4K2R w K - 0 1")
        board.launch()
        board.awaitText("White to move")
        turnOnAutomaticDoubles()
        board.tap("e2", "e4")
        awaitChoice("White", proposed = 2)
        board.folder.setWritable(false)
        try {
            rule.onNodeWithText("Continue").performScrollTo().performClick()
            board.awaitText("Change not saved.")
            board.relaunch()
            awaitChoice("White", proposed = 2)
        } finally {
            board.folder.setWritable(true)
        }
    }

    @Test fun stoppedFirstAnswerSurvivesReopeningWithoutBeingRevealed() {
        board.seed("4k3/8/8/8/8/8/4P3/4K2R w K - 0 1")
        board.launch()
        board.awaitText("White to move")
        turnOnAutomaticDoubles()
        board.tap("e2", "e4")
        awaitChoice("White", proposed = 2)
        rule.onNodeWithText("Automatic doubles").assertDoesNotExist()
        rule.onNodeWithText("Stop").performScrollTo().performClick()
        awaitChoice("Black", proposed = 2)
        board.relaunch()
        awaitChoice("Black", proposed = 2)
        rule.onNodeWithText("White stopped").assertDoesNotExist()
        rule.onNodeWithText("Continue").performScrollTo().performClick()
        board.awaitStatus(
            "Game over. Black wins 1 point. Automatic double: Black continued, White stopped. " +
                "Black reaches 1 of 15."
        )
        rule.onNodeWithTag("matchScore").assertTextEquals("Match to 15 · White 0 · Black 1")
        board.relaunch()
        board.awaitText("Black wins 1 point")
        board.toggleAutomaticDoubles()
        rule.onNodeWithTag("matchScore").assertTextEquals("Match to 15 · White 0 · Black 1")
        board.relaunch()
        board.awaitText("Black wins 1 point")
        rule.onNodeWithTag("matchScore").assertTextEquals("Match to 15 · White 0 · Black 1")
    }

    @Test fun bothStopAtFourteenAllDrawsTheMatchAndSurvivesReopening() {
        board.gameFile.writeText(
            "cute-game 4\n4k3/8/8/8/8/8/4P3/4K2R w K - 0 1\n" +
                "playing\n2\nWhite\nanswered\n28\n28\nnone\nnone\n"
        )
        board.launch()
        board.awaitText("White to move")
        turnOnAutomaticDoubles()
        board.tap("e2", "e4")
        awaitChoice("White", proposed = 4)
        rule.onNodeWithText("Stop").performScrollTo().performClick()
        awaitChoice("Black", proposed = 4)
        rule.onNodeWithText("Stop").performScrollTo().performClick()
        board.awaitStatus(
            "Game over. Match drawn, 15 to 15. Automatic double: you both stopped."
        )
        rule.onNodeWithTag("matchScore").assertTextEquals("Match to 15 · White 15 · Black 15")
        board.relaunch()
        board.awaitText("Match drawn, 15 to 15")
    }

    @Test fun qualifyingMoveAtCapDoesNotPrompt() {
        board.gameFile.writeText(
            "cute-game 4\n4k3/8/8/8/8/8/4P3/4K2R w K - 0 1\n" +
                "playing\n64\nBlack\nanswered\n0\n0\nnone\nnone\n"
        )
        board.launch()
        board.awaitText("White to move")
        turnOnAutomaticDoubles()
        board.tap("e2", "e4")
        board.awaitText("Black to move")
        awaitStake(64)
        rule.onNodeWithText("Continue").assertDoesNotExist()
        board.relaunch()
        board.awaitText("Black to move")
        rule.onNodeWithText("Continue").assertDoesNotExist()
    }

    @Test fun automaticDoubleAtThirtyTwoReachesCapAndPersists() {
        board.gameFile.writeText(
            "cute-game 4\n4k3/8/8/8/8/8/4P3/4K2R w K - 0 1\n" +
                "playing\n32\nBlack\nanswered\n0\n0\nnone\nnone\n"
        )
        board.launch()
        board.awaitText("White to move")
        turnOnAutomaticDoubles()
        board.tap("e2", "e4")
        awaitChoice("White", proposed = 64)
        rule.onNodeWithText("Continue").performScrollTo().performClick()
        awaitChoice("Black", proposed = 64)
        rule.onNodeWithText("Continue").performScrollTo().performClick()
        board.awaitText("Black to move")
        awaitStake(64)
        board.relaunch()
        awaitStake(64)
        board.tap("e8", "d7")
        board.awaitText("White to move")
        rule.onNodeWithText("Continue").assertDoesNotExist()
    }

    @Test fun failedResolutionReopensAtSecondAnswerWithoutAward() {
        board.seed("4k3/8/8/8/8/8/4P3/4K2R w K - 0 1")
        board.launch()
        board.awaitText("White to move")
        turnOnAutomaticDoubles()
        board.tap("e2", "e4")
        awaitChoice("White", proposed = 2)
        rule.onNodeWithText("Continue").performScrollTo().performClick()
        awaitChoice("Black", proposed = 2)
        board.folder.setWritable(false)
        try {
            rule.onNodeWithText("Stop").performScrollTo().performClick()
            board.awaitText("Change not saved.")
            board.relaunch()
            awaitChoice("Black", proposed = 2)
            rule.onNodeWithText("White wins 1 point").assertDoesNotExist()
        } finally {
            board.folder.setWritable(true)
        }
        rule.onNodeWithText("Stop").performScrollTo().performClick()
        board.awaitStatus(
            "Game over. White wins 1 point. Automatic double: White continued, Black stopped. " +
                "White reaches 1 of 15."
        )
        rule.onNodeWithTag("matchScore").assertTextEquals("Match to 15 · White 1 · Black 0")
        board.relaunch()
        board.awaitText("White wins 1 point")
    }

    @Test fun failedTriggeringMoveReopensTheLastCommittedPosition() {
        board.seed("4k3/8/8/8/8/8/4P3/4K2R w K - 0 1")
        board.launch()
        board.awaitText("White to move")
        turnOnAutomaticDoubles()
        board.folder.setWritable(false)
        try {
            board.tap("e2", "e4")
            board.awaitText("Change not saved.")
            board.assertSquare("e2", "e2, White pawn")
            board.relaunch()
            board.awaitText("White to move")
            board.assertSquare("e2", "e2, White pawn")
            rule.onNodeWithText("Continue").assertDoesNotExist()
        } finally {
            board.folder.setWritable(true)
        }
    }

    @Test fun movePromptsBothPlayersAndResumesAtTwiceTheStake() {
        board.seed("4k3/8/8/8/8/8/4P3/4K2R w K - 0 1")
        board.launch()
        board.awaitText("White to move")
        turnOnAutomaticDoubles()
        board.tap("e2", "e4")
        awaitChoice("White", proposed = 2)
        assertAutomaticExplanation("White")
        assertTrue(
            board.square("a1").fetchSemanticsNode().boundsInRoot.top >
                board.square("h8").fetchSemanticsNode().boundsInRoot.top
        )
        board.square("e4").assertIsNotEnabled()
        listOf("New match", "Offer double", "Resign", "Agree draw", "More")
            .forEach { rule.onNodeWithText(it).assertDoesNotExist() }
        rule.onNodeWithText("Continue").performScrollTo().performClick()
        awaitChoice("Black", proposed = 2)
        assertAutomaticExplanation("Black")
        assertTrue(
            board.square("h8").fetchSemanticsNode().boundsInRoot.top >
                board.square("a1").fetchSemanticsNode().boundsInRoot.top
        )
        board.square("e4").assertIsNotEnabled()
        rule.onNodeWithText("Continue").performScrollTo().performClick()
        board.awaitText("Black to move")
        board.assertSquare("e4", "e4, White pawn")
        awaitStake(2)
        board.relaunch()
        board.awaitText("Black to move")
        board.tap("e8", "d7")
        board.awaitText("White to move")
        rule.onNodeWithText("Continue").assertDoesNotExist()
    }

    @Test fun switchStartsOffAndSurvivesReopening() {
        board.launch()
        board.awaitText("White to move")
        board.openMore()
        board.automaticDoubles().assertIsOff().performClick()
        awaitSwitchOn()
        board.relaunch()
        board.awaitText("White to move")
        board.openMore()
        board.automaticDoubles().assertIsOn()
    }

    @Test fun voluntaryTakeWhileOffThenEnableChecksOnlyTheNextMoveAndKeepsRight() {
        board.seed("4k3/8/8/8/8/8/4P3/4K2R w K - 0 1")
        board.launch()
        board.awaitText("White to move")
        rule.onNodeWithText("Offer double").performScrollTo().performClick()
        board.awaitText("White doubles to 2.")
        rule.onNodeWithText("Take").performScrollTo().performClick()
        board.awaitText("White to move")
        board.tap("e2", "e4")
        board.awaitText("Black to move")
        rule.onNodeWithText("Continue").assertDoesNotExist()
        turnOnAutomaticDoubles()
        rule.onNodeWithText("Continue").assertDoesNotExist()
        board.tap("e8", "d7")
        awaitChoice("Black", proposed = 4)
        board.relaunch()
        awaitChoice("Black", proposed = 4)
        rule.onNodeWithText("Continue").performScrollTo().performClick()
        awaitChoice("White", proposed = 4)
        rule.onNodeWithText("Continue").performScrollTo().performClick()
        board.awaitText("White to move")
        cube().assertContentDescriptionEquals("Doubling cube at 4, on Black's side.")
        rule.onNodeWithText("Offer double").performScrollTo().assertIsNotEnabled()
        board.toggleAutomaticDoubles()
        cube().assertContentDescriptionEquals("Doubling cube at 4, on Black's side.")
        board.tap("e1", "d1")
        board.awaitText("Black to move")
        rule.onNodeWithText("Offer double").performScrollTo().assertIsEnabled()
        board.relaunch()
        board.awaitText("Black to move")
        cube().assertContentDescriptionEquals("Doubling cube at 4, on Black's side.")
    }

    @Test fun openingMilestoneTriggersOnceAtSixClearedSquares() {
        board.seed("r1bqkb1r/pppppppp/2n2n2/8/2B5/2N2N2/PPPPPPPP/R2QKB1R w KQkq - 0 1")
        board.launch()
        board.awaitText("White to move")
        turnOnAutomaticDoubles()
        board.tap("e2", "e4")
        board.awaitText("Black to move")
        rule.onNodeWithText("Continue").assertDoesNotExist()
        board.tap("e7", "e5")
        board.awaitText("White to move")
        board.tap("f1", "e2")
        awaitChoice("White", proposed = 2)
        rule.onNodeWithText("Continue").performScrollTo().performClick()
        awaitChoice("Black", proposed = 2)
        rule.onNodeWithText("Continue").performScrollTo().performClick()
        board.awaitText("Black to move")
        board.relaunch()
        board.awaitText("Black to move")
        board.tap("g7", "g6")
        board.awaitText("White to move")
        rule.onNodeWithText("Continue").assertDoesNotExist()
    }

    @Test fun promotionIsUncommittedUntilChoiceAndThenTriggers() {
        board.seed("4k3/1P5p/8/8/8/8/8/4K3 w - - 0 1")
        board.launch()
        board.awaitText("White to move")
        turnOnAutomaticDoubles()
        board.tap("b7", "b8")
        board.tapText("Cancel: keep the pawn on b7")
        board.assertSquare("b7", "b7, White pawn", "Selected")
        rule.onNodeWithText("Continue").assertDoesNotExist()
        board.tap("b8")
        rule.onNodeWithContentDescription("Rook").performClick()
        awaitChoice("White", proposed = 2)
        board.assertSquare("b8", "b8, White rook")
        board.relaunch()
        awaitChoice("White", proposed = 2)
        board.assertSquare("b8", "b8, White rook")
    }

    @Test fun promotedPieceCountsUntilCapturedAtEndgameThreshold() {
        board.gameFile.writeText(
            "cute-game 5\nr3k2r/1P6/8/8/8/8/8/R3K2R w KQkq - 0 1\n" +
                "playing\n1\nEither\nanswered\n0\n0\nnone\nnone\nfalse\ntrue\nnone\n"
        )
        board.launch()
        board.awaitText("White to move")
        turnOnAutomaticDoubles()
        board.tap("b7", "b8")
        rule.onNodeWithContentDescription("Knight").performClick()
        board.awaitText("Black to move")
        rule.onNodeWithText("Continue").assertDoesNotExist()
        board.tap("a8", "b8")
        awaitChoice("Black", proposed = 2)
        board.assertSquare("b8", "b8, Black rook")
        board.relaunch()
        awaitChoice("Black", proposed = 2)
    }

    @Test fun failedResolutionCanBeRetriedWithoutDuplicatingAward() {
        board.seed("4k3/8/8/8/8/8/4P3/4K2R w K - 0 1")
        board.launch()
        board.awaitText("White to move")
        turnOnAutomaticDoubles()
        board.tap("e2", "e4")
        awaitChoice("White", proposed = 2)
        rule.onNodeWithText("Continue").performScrollTo().performClick()
        awaitChoice("Black", proposed = 2)
        board.folder.setWritable(false)
        try {
            rule.onNodeWithText("Stop").performScrollTo().performClick()
            board.awaitText("Change not saved.")
            rule.onNodeWithText("Continue").assertDoesNotExist()
            rule.onNodeWithTag("matchScore").assertTextEquals("Match to 15 · White 0 · Black 0")
        } finally {
            board.folder.setWritable(true)
        }
        rule.onNodeWithText("Retry").performScrollTo().performClick()
        board.awaitText("White wins 1 point")
        rule.onNodeWithTag("matchScore").assertTextEquals("Match to 15 · White 1 · Black 0")
        board.relaunch()
        board.awaitText("White wins 1 point")
        rule.onNodeWithTag("matchScore").assertTextEquals("Match to 15 · White 1 · Black 0")
    }

    @Test fun failedTriggeringMoveCanBeRetriedAsOneCommittedDecision() {
        board.seed("4k3/8/8/8/8/8/4P3/4K2R w K - 0 1")
        board.launch()
        board.awaitText("White to move")
        turnOnAutomaticDoubles()
        board.folder.setWritable(false)
        try {
            board.tap("e2", "e4")
            board.awaitText("Change not saved.")
            board.assertSquare("e2", "e2, White pawn")
            rule.onNodeWithText("Continue").assertDoesNotExist()
        } finally {
            board.folder.setWritable(true)
        }
        rule.onNodeWithText("Retry").performScrollTo().performClick()
        awaitChoice("White", proposed = 2)
        board.assertSquare("e4", "e4, White pawn")
        board.relaunch()
        awaitChoice("White", proposed = 2)
        board.assertSquare("e4", "e4, White pawn")
    }

    @Test fun failedFirstAnswerCanRetryAndSurviveReopening() {
        board.seed("4k3/8/8/8/8/8/4P3/4K2R w K - 0 1")
        board.launch()
        board.awaitText("White to move")
        turnOnAutomaticDoubles()
        board.tap("e2", "e4")
        awaitChoice("White", proposed = 2)
        board.folder.setWritable(false)
        try {
            rule.onNodeWithText("Stop").performScrollTo().performClick()
            board.awaitText("Change not saved.")
            rule.onNodeWithText("Continue").assertDoesNotExist()
        } finally {
            board.folder.setWritable(true)
        }
        rule.onNodeWithText("Retry").performScrollTo().performClick()
        awaitChoice("Black", proposed = 2)
        board.relaunch()
        awaitChoice("Black", proposed = 2)
        rule.onNodeWithText("White stopped").assertDoesNotExist()
    }

    @Test fun legacyPendingOfferReopensAndTakeDoesNotTriggerUntilMove() {
        board.gameFile.writeText(
            "cute-game 4\n4k3/8/8/8/8/8/4P3/4K2R w K - 0 1\n" +
                "playing\n2\nWhite\npending\n4\n6\nnone\nnone\n"
        )
        board.launch()
        board.awaitText("White doubles to 4.")
        board.assertSquare("e2", "e2, White pawn")
        rule.onNodeWithTag("matchScore").assertTextEquals("Match to 15 · White 2 · Black 3")
        rule.onNodeWithText("Take").performScrollTo().performClick()
        board.awaitText("White to move")
        cube().assertContentDescriptionEquals("Doubling cube at 4, on Black's side.")
        turnOnAutomaticDoubles()
        rule.onNodeWithText("Continue").assertDoesNotExist()
        board.tap("e2", "e4")
        awaitChoice("White", proposed = 8)
        board.relaunch()
        awaitChoice("White", proposed = 8)
    }

    @Test fun voluntaryTakeWithSwitchOnDoesNotItselfTriggerAQualifyingPosition() {
        board.seed("4k3/8/8/8/8/8/4P3/4K2R w K - 0 1")
        board.launch()
        board.awaitText("White to move")
        turnOnAutomaticDoubles()
        rule.onNodeWithText("Offer double").performScrollTo().performClick()
        board.awaitText("White doubles to 2.")
        rule.onNodeWithText("Take").performScrollTo().performClick()
        board.awaitText("White to move")
        rule.onNodeWithText("Continue").assertDoesNotExist()
        board.tap("e2", "e4")
        awaitChoice("White", proposed = 4)
        rule.onNodeWithText("Continue").performScrollTo().performClick()
        awaitChoice("Black", proposed = 4)
        rule.onNodeWithText("Continue").performScrollTo().performClick()
        board.awaitText("Black to move")
        cube().assertContentDescriptionEquals("Doubling cube at 4, on Black's side.")
        rule.onNodeWithText("Offer double").performScrollTo().assertIsEnabled()
    }

    @Test fun finishedLegacySaveKeepsPositionResultStakeAndMatchScore() {
        board.gameFile.writeText(
            "cute-game 4\n4k3/8/8/8/4P3/8/8/4K2R b K e3 0 1\n" +
                "White Resignation\n2\nBlack\nanswered\n8\n6\nnone\nnone\n"
        )
        board.launch()
        board.awaitStatus("Game over. White wins 2 points. Black resigned. White reaches 4 of 15.")
        board.assertSquare("e4", "e4, White pawn")
        rule.onNodeWithTag("matchScore").assertTextEquals("Match to 15 · White 4 · Black 3")
        board.relaunch()
        board.awaitText("White wins 2 points")
        rule.onNodeWithTag("matchScore").assertTextEquals("Match to 15 · White 4 · Black 3")
    }

    @Test fun checkmateWinsInsteadOfTriggeringAnAutomaticDecision() {
        board.seed("7k/5K2/6Q1/8/8/8/8/8 w - - 0 1")
        board.launch()
        board.awaitText("White to move")
        turnOnAutomaticDoubles()
        board.tap("g6", "g7")
        board.awaitStatus("Game over. White wins 1 point. Checkmate. White reaches 1 of 15.")
        rule.onNodeWithText("Continue").assertDoesNotExist()
        board.relaunch()
        board.awaitText("White wins 1 point")
    }

    /** The prompt explains the choices and their consequences, at a stake of 1. */
    private fun assertAutomaticExplanation(responder: String) {
        board.status().assertTextEquals("Automatic double")
        board.status().assertContentDescriptionEquals(
            "$responder, choose privately. Automatic double. " +
                "If only one of you continues, they win 1 point. " +
                "Continue: both continue: play for 2 points. " +
                "Stop: both stop: draw, half a point each."
        )
        cube().assertContentDescriptionEquals(
            "Doubling cube at 1, free, about to double automatically."
        )
        rule.onNodeWithText("Both continue: play for 2 points").assertExists()
        rule.onNodeWithText("Both stop: draw, ½ point each").assertExists()
        rule.onNodeWithTag("confirmation").assertDoesNotExist()
    }

    /** Waits for [responder]'s automatic double prompt, proposing [proposed] points. */
    private fun awaitChoice(responder: String, proposed: Int) {
        rule.waitUntil(BoardHarness.TIMEOUT) {
            rule.onAllNodes(
                hasTestTag("status") and descriptionWhere { spoken ->
                    spoken.startsWith("$responder, choose privately.") &&
                        "play for $proposed points" in spoken
                }
            ).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** Waits for the cube to show a stake of [stake]. */
    private fun awaitStake(stake: Int) {
        rule.waitUntil(BoardHarness.TIMEOUT) {
            rule.onAllNodes(
                hasTestTag("cube") and descriptionWhere {
                    it.startsWith("Doubling cube at $stake,")
                }
            ).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun descriptionWhere(predicate: (String) -> Boolean) =
        SemanticsMatcher("description") { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                .any(predicate)
        }

    private fun cube() = rule.onNodeWithTag("cube")

    /** Turns Automatic doubles on in More and closes it once the switch has saved. */
    private fun turnOnAutomaticDoubles() {
        board.openMore()
        board.automaticDoubles().performClick()
        awaitSwitchOn()
        board.closeMore()
    }

    private fun awaitSwitchOn() {
        rule.waitUntil(BoardHarness.TIMEOUT) {
            rule.onAllNodes(hasText("Automatic doubles") and isOn())
                .fetchSemanticsNodes().isNotEmpty()
        }
    }
}
