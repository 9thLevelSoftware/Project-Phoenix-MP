package com.devil.phoenixproject.presentation.powerloss

import com.devil.phoenixproject.domain.powerloss.PowerCable
import com.devil.phoenixproject.domain.powerloss.PowerLossAttemptRecord
import com.devil.phoenixproject.domain.powerloss.PowerLossSetSummaryFacts
import com.devil.phoenixproject.domain.powerloss.PowerStopReason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/**
 * Issue #1392 P5 — summary reason variants and SD6 headline/clarification rules.
 */
class PowerLossSummaryUiStateTest {

    /** ui-spec §6 representative fixture (SIMULATED): 9 attempts, best rep 2, stop 21%. */
    private val fixtureAttempts = listOf(
        PowerLossAttemptRecord(1, completed = true, mcpWatts = 285f, lossPercentAtDecision = 0f, referenceWorkingOrdinal = 1),
        PowerLossAttemptRecord(2, completed = true, mcpWatts = 300f, lossPercentAtDecision = 0f, referenceWorkingOrdinal = 2),
        PowerLossAttemptRecord(3, completed = true, mcpWatts = 294f, lossPercentAtDecision = 2f, referenceWorkingOrdinal = 2),
        PowerLossAttemptRecord(7, completed = true, mcpWatts = 252f, lossPercentAtDecision = 16f, referenceWorkingOrdinal = 2),
        PowerLossAttemptRecord(9, completed = false, mcpWatts = 237f, lossPercentAtDecision = 21f, referenceWorkingOrdinal = 2),
    )

    private fun facts(
        winner: PowerStopReason? = PowerStopReason.POWER_LOSS,
        stoppedAt: Int? = 9,
        completed: Int = 8,
        attempts: List<PowerLossAttemptRecord> = fixtureAttempts,
        lossAtStop: Float? = 21f,
        bestOrdinal: Int? = 2,
    ) = PowerLossSetSummaryFacts(
        winnerReason = winner,
        thresholdPercent = 20,
        maxWorkingReps = 20,
        requireTwoConsecutive = false,
        stoppedAtWorkingAttempt = stoppedAt,
        completedRepCount = completed,
        lossPercentAtStop = lossAtStop,
        bestWorkingOrdinal = bestOrdinal,
        shortRomObserved = false,
        powerLossObserved = true,
        attempts = attempts,
    )

    @Test
    fun `power-loss headline renders only with the SD6 clarification`() {
        val ui = powerLossSummaryUi(facts(), savedNominalReps = 12)
        assertEquals("Stopped at rep 9 — 21% power loss (best: rep 2)", ui.headline.enOrNull())
        assertEquals("8 completed reps • lifting attempt 9", ui.clarification.enOrNull())
        assertEquals(
            listOf("Stopped at rep 9 — 21% power loss (best: rep 2)", "8 completed reps • lifting attempt 9"),
            ui.headlineWithClarification?.map { it.en() },
            "The clarification renders adjacent to the headline, after it",
        )
        assertEquals("Target 20% • Max 20 working reps • Consecutive requirement off", ui.configLine.en())
        assertEquals("Saved reps: 12", ui.savedRepsHeader.en())
        assertEquals("Power-loss target active", ui.powerActiveBadge.enOrNull())
        assertEquals("Saved rep target: 12 (not used for this set)", ui.savedRepReadback.enOrNull())
        assertEquals(
            "Rep numbers here refer to working lifting attempts. The final attempt may not have a confirmed lowering phase.",
            ui.helpLine.en(),
        )
    }

    @Test
    fun `a power-loss stop without a best rep drops the best clause`() {
        val ui = powerLossSummaryUi(facts(bestOrdinal = null))
        assertEquals("Stopped at rep 9 — 21% power loss", ui.headline.enOrNull())
    }

    @Test
    fun `completed count is never promoted to the headline number`() {
        val ui = powerLossSummaryUi(facts(completed = 8, stoppedAt = 9))
        val clarification = ui.clarification.enOrNull().orEmpty()
        assertEquals("8 completed reps • lifting attempt 9", clarification)
        assertFalse(clarification.startsWith("9 completed"))
    }

    @Test
    fun `short-rom variant keeps the trigger attempt and measured facts`() {
        val trigger = PowerLossAttemptRecord(
            workingConcentricOrdinal = 9,
            completed = false,
            romAMm = 410f,
            romBMm = 500f,
            romAPercentOfReference = 82f,
            romBPercentOfReference = 100f,
            romTrustworthy = true,
            shortRom = true,
        )
        val ui = powerLossSummaryUi(facts(winner = PowerStopReason.SHORT_ROM, attempts = listOf(trigger)))
        assertEquals("Stopped at attempt 9 — short range of motion", ui.headline.enOrNull())
        assertEquals("8 completed reps • lifting attempt 9", ui.clarification.enOrNull())
        assertEquals(
            "Cable A: 82% of reference • Cable B: 100% of reference",
            ui.secondaryLine.enOrNull(),
        )
        // ROM deficit never becomes a measured loss.
        val row = ui.table.rows.single()
        assertEquals("—", row.mcpText.en())
        assertEquals("—", row.lossAtDecisionText.en())
        assertEquals(
            "Short range of motion: Qualified (trusted short range)",
            row.detailLines.last().en(),
        )
    }

    @Test
    fun `max-reps backstop never implies fatigue`() {
        val ui = powerLossSummaryUi(
            facts(
                winner = PowerStopReason.MAX_REPS_BACKSTOP,
                stoppedAt = 20,
                completed = 20,
                attempts = emptyList(),
                lossAtStop = 18f,
            ),
        )
        val headline = ui.headline.enOrNull().orEmpty()
        assertEquals("Stopped at 20 working reps — max-reps limit", headline)
        assertFalse(headline.contains("power loss"), "Cap stop must not imply a fatigue cause")
        assertEquals("Loss at stop: 18% (measured, not the stop cause).", ui.secondaryLine.enOrNull())
    }

    @Test
    fun `manual stop shows observations not a causal headline`() {
        val ui = powerLossSummaryUi(facts(winner = null, stoppedAt = null), endedManually = true)
        assertEquals("Set stopped manually.", ui.headline.enOrNull())
        assertNull(ui.clarification)
        assertEquals(fixtureAttempts.size, ui.table.rows.size, "Observations stay visible")

        val otherEnd = powerLossSummaryUi(facts(winner = null, stoppedAt = null), endedManually = false)
        assertNull(otherEnd.headline, "Safety and other ends keep their own heading")
        assertNull(otherEnd.headlineWithClarification)
    }

    @Test
    fun `legacy set without evidence shows the unavailable line`() {
        val ui = powerLossSummaryUi(
            facts(winner = null, stoppedAt = null, attempts = emptyList()),
        )
        assertNull(ui.headline)
        assertEquals("Power-loss details are unavailable for this set.", ui.unavailableLine.enOrNull())
        assertNull(ui.powerActiveBadge)
        assertNull(ui.savedRepReadback)
    }

    @Test
    fun `first row zero loss is relative to its own decision-time reference`() {
        val ui = powerLossSummaryUi(facts())
        val firstRow = ui.table.rows.first()
        assertEquals("0%", firstRow.lossAtDecisionText.en())
        assertEquals(
            "rep 1",
            firstRow.referenceAtDecisionText.en(),
            "Row 1's reference-at-decision is its own ordinal, not the final best",
        )
        val laterRow = ui.table.rows.first { it.ordinal == 7 }
        assertEquals("rep 2", laterRow.referenceAtDecisionText.en())
        assertEquals(listOf("Near limit"), laterRow.badges.map { it.en() })
    }

    @Test
    fun `single-cable sets mark the idle cable as not active`() {
        val ui = powerLossSummaryUi(facts(), activeCables = setOf(PowerCable.B))
        ui.table.rows.forEach { row ->
            assertEquals("Not active", row.romAText.en())
        }
    }

    @Test
    fun `variants are mutually exclusive`() {
        assertEquals(PowerLossSummaryVariant.POWER_LOSS, powerLossSummaryVariant(facts()))
        assertEquals(
            PowerLossSummaryVariant.SHORT_ROM,
            powerLossSummaryVariant(facts(winner = PowerStopReason.SHORT_ROM)),
        )
        assertEquals(
            PowerLossSummaryVariant.MAX_REPS_BACKSTOP,
            powerLossSummaryVariant(facts(winner = PowerStopReason.MAX_REPS_BACKSTOP)),
        )
        assertEquals(PowerLossSummaryVariant.MANUAL, powerLossSummaryVariant(facts(winner = null)))
        assertEquals(
            PowerLossSummaryVariant.LEGACY_UNAVAILABLE,
            powerLossSummaryVariant(facts(winner = null, attempts = emptyList())),
        )
    }

    @Test
    fun `summary disclosure keeps the local-data boundary`() {
        val ui = powerLossSummaryUi(facts())
        assertEquals(
            "Detailed power data is stored on this device and is not synced to the portal.",
            ui.disclosure.en(),
        )
    }
}
