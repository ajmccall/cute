package md.alasdair.cute.onlinegame

import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.toFen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The automatic decision's answer, choices and outcome as the reply seam's own values. */
class OnlineReplyAutomaticTest {
    @Test
    fun `an answer is translated into the choice the contract names`() {
        val awaiting = snapshot(
            pendingAutomatic = WireAutomatic(DECISION, 1, 2, "continue")
        )

        assertEquals(AutomaticAnswer.Continue, awaiting.pendingAutomatic?.yourAnswer)
        assertEquals(1, awaiting.pendingAutomatic?.currentStake)
        assertEquals(2, awaiting.pendingAutomatic?.proposedStake)
        assertNull(
            snapshot(pendingAutomatic = WireAutomatic(DECISION, 1, 2, null))
                .pendingAutomatic?.yourAnswer
        )
        assertEquals(
            AutomaticAnswer.Stop,
            snapshot(pendingAutomatic = WireAutomatic(DECISION, 1, 2, "stop"))
                .pendingAutomatic?.yourAnswer
        )
    }

    @Test
    fun `both choices and the outcome are translated into the values they name`() {
        val resolved = snapshot(
            automaticOutcome = WireOutcome(
                DECISION,
                1,
                2,
                WireChoices("continue", "stop"),
                "whiteContinued"
            )
        )

        assertEquals(2, resolved.automaticOutcome?.proposedStake)
        assertEquals(AutomaticAnswer.Continue, resolved.automaticOutcome?.whiteChoice)
        assertEquals(AutomaticAnswer.Stop, resolved.automaticOutcome?.blackChoice)
        assertEquals(
            AutomaticOutcome.Outcome.WhiteContinued,
            resolved.automaticOutcome?.outcome
        )
    }

    @Test(expected = UntranslatableReplyException::class)
    fun `an unknown answer is an untranslatable reply`() {
        snapshot(pendingAutomatic = WireAutomatic(DECISION, 1, 2, "maybe"))
    }

    @Test(expected = UntranslatableReplyException::class)
    fun `an unknown choice is an untranslatable reply`() {
        snapshot(
            automaticOutcome = WireOutcome(
                DECISION,
                1,
                2,
                WireChoices("maybe", "stop"),
                "whiteContinued"
            )
        )
    }

    @Test(expected = UntranslatableReplyException::class)
    fun `an unknown outcome is an untranslatable reply`() {
        snapshot(
            automaticOutcome = WireOutcome(
                DECISION,
                1,
                2,
                WireChoices("continue", "stop"),
                "halfContinued"
            )
        )
    }

    private fun snapshot(
        pendingAutomatic: WireAutomatic? = null,
        automaticOutcome: WireOutcome? = null
    ) = OnlineReply.snapshot(
        WireGame(
            id = "game-example",
            revision = 3,
            state = "awaitingAutomatic",
            fen = Position.Opening.toFen(),
            inCheck = false,
            stake = 1,
            nextDoubler = null,
            whiteCaptures = emptyList(),
            blackCaptures = emptyList(),
            legalMoves = emptyList(),
            moveHistory = emptyList(),
            pendingAutomatic = pendingAutomatic,
            automaticOutcome = automaticOutcome,
            clocks = STOPPED_CLOCKS,
            match = openingMatch("match-1")
        )
    )

    private companion object {
        const val DECISION = "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90"
    }
}
