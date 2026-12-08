package com.devil.phoenixproject.presentation.powerloss

import com.devil.phoenixproject.domain.powerloss.PowerCable
import com.devil.phoenixproject.domain.powerloss.PowerLossAttemptRecord
import com.devil.phoenixproject.domain.powerloss.PowerLossSetEvidence
import com.devil.phoenixproject.domain.powerloss.SampleQualityMarkers
import com.devil.phoenixproject.domain.powerloss.TargetMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Issue #1392 P5 — history grouped + single-session views, attempt-only rows,
 * per-rep columns and missing-data semantics (`—` with reason, never fabricated
 * zeros; ui-spec §6).
 */
class PowerLossHistoryUiStateTest {

    private val evidence = PowerLossSetEvidence(
        sessionId = "session-1",
        setId = "set-1",
        targetMode = TargetMode.POWER,
        thresholdPercent = 20,
        maxWorkingReps = 20,
        requireTwoConsecutive = false,
        savedNominalReps = 12,
        activeCables = setOf(PowerCable.A, PowerCable.B),
        activeCableProvenance = "warmup",
        referenceWorkingOrdinal = 2,
        referenceMcpWatts = 300f,
        referenceRomAMm = 500f,
        referenceRomBMm = 500f,
        triggerWorkingOrdinal = 9,
        winnerReason = com.devil.phoenixproject.domain.powerloss.PowerStopReason.POWER_LOSS,
        shortRomObserved = false,
        powerLossObserved = true,
        lossPercentAtDecision = 21f,
        attempts = listOf(
            PowerLossAttemptRecord(1, completed = true, mcpWatts = 285f, lossPercentAtDecision = 0f, referenceWorkingOrdinal = 1),
            PowerLossAttemptRecord(2, completed = true, mcpWatts = 300f, lossPercentAtDecision = 0f, referenceWorkingOrdinal = 2),
            PowerLossAttemptRecord(
                9,
                completed = false,
                mcpWatts = 237f,
                lossPercentAtDecision = 21f,
                referenceWorkingOrdinal = 2,
                eccentricPowerWatts = null,
                quality = SampleQualityMarkers(),
            ),
        ),
    )

    @Test
    fun `single-session view keeps attempt-only trigger rows visible`() {
        val set = powerLossHistorySet(evidence)
        assertEquals(
            listOf(
                "Attempt 1 • 285 W • 0% • Completed",
                "Attempt 2 • 300 W • 0% • Completed • Best",
                "Attempt 9 • 237 W • 21% • Pending, not confirmed complete • Trigger • Near limit",
            ),
            set.coreRows.map { it.en() },
        )
        assertEquals(
            listOf("Working attempt 9 • trigger observation, no completed rep recorded"),
            set.triggerOnlyRows.map { it.en() },
        )
        assertEquals("Target 20% • Max 20 working reps • Consecutive requirement off", set.headerLine.en())
        assertEquals(
            "Detailed power data is stored on this device and is not synced to the portal.",
            set.disclosure.en(),
        )
    }

    @Test
    fun `attempt-only row shows pending status and trigger badge`() {
        val table = powerLossHistorySet(evidence).table
        val triggerRow = table.rows.first { it.ordinal == 9 }
        assertEquals("Attempt 9", triggerRow.attemptLabel.en())
        assertEquals("Pending, not confirmed complete", triggerRow.statusText.en())
        val badges = triggerRow.badges.map { it.en() }
        assertTrue(badges.contains("Trigger"), badges.toString())
        assertFalse(badges.contains("Best"), "Trigger 21% below best rep 2 is not Best")
    }

    @Test
    fun `missing data shows an em dash with a reason - never fabricated zeros`() {
        val table = powerLossHistorySet(evidence).table
        val triggerRow = table.rows.first { it.ordinal == 9 }
        // Interrupted lowering: no value and no detail line, never 0 W.
        assertNull(triggerRow.eccentricText)
        val details = triggerRow.detailLines.map { it.en() }
        assertFalse(details.any { it.startsWith("Lowering power") }, details.toString())
        // Unknown lifting time stays a dash.
        assertEquals("—", triggerRow.concentricText.en())
        assertTrue(details.contains("Lifting time: —"), details.toString())
    }

    @Test
    fun `true measured zero eccentric stays zero watts`() {
        val row = powerLossRepTable(
            attempts = listOf(
                PowerLossAttemptRecord(1, completed = true, mcpWatts = 285f, eccentricPowerWatts = 0f, lossPercentAtDecision = 0f),
            ),
            triggerOrdinal = null,
            bestWorkingOrdinal = 1,
            thresholdPercent = 20,
            nearLimitLossPercent = 15,
            activeCables = setOf(PowerCable.A, PowerCable.B),
        ).rows.single()
        assertEquals("0 W", row.eccentricText.enOrNull())
        assertTrue(row.detailLines.map { it.en() }.contains("Lowering power: 0 W"))
    }

    @Test
    fun `per-rep columns carry attempt mcp loss reference rom con-ecc and status`() {
        val row = powerLossRepTable(
            attempts = listOf(
                PowerLossAttemptRecord(
                    workingConcentricOrdinal = 3,
                    completed = true,
                    mcpWatts = 294f,
                    lossPercentAtDecision = 2f,
                    referenceWorkingOrdinal = 2,
                    romAMm = 500f,
                    romBMm = 500f,
                    romAPercentOfReference = 100f,
                    romBPercentOfReference = 100f,
                    romTrustworthy = true,
                    concentricDurationMs = 820L,
                    eccentricPowerWatts = 210f,
                    eccentricDurationMs = 1100L,
                ),
            ),
            triggerOrdinal = null,
            bestWorkingOrdinal = 2,
            thresholdPercent = 20,
            nearLimitLossPercent = 15,
            activeCables = setOf(PowerCable.A, PowerCable.B),
        ).rows.single()
        assertEquals("Attempt 3", row.attemptLabel.en())
        assertEquals("294 W", row.mcpText.en())
        assertEquals("2%", row.lossAtDecisionText.en())
        assertEquals("rep 2", row.referenceAtDecisionText.en())
        assertEquals("500 mm • 100% of reference", row.romAText.en())
        assertEquals("500 mm • 100% of reference", row.romBText.en())
        assertEquals("0.8 s", row.concentricText.en())
        assertEquals("210 W", row.eccentricText.enOrNull())
        assertEquals("Completed", row.statusText.en())
        assertEquals("Attempt 3 • 294 W • 2% • Completed", row.coreLine.en())
        assertEquals(
            listOf(
                "Reference at decision: rep 2",
                "Range, cable A: 500 mm • 100% of reference",
                "Range, cable B: 500 mm • 100% of reference",
                "Lifting time: 0.8 s",
                "Lowering power: 210 W",
                "Status: Completed",
            ),
            row.detailLines.map { it.en() },
        )
    }

    @Test
    fun `untrusted rom and inactive cables use their explicit labels`() {
        val row = powerLossRepTable(
            attempts = listOf(
                PowerLossAttemptRecord(
                    workingConcentricOrdinal = 1,
                    completed = true,
                    mcpWatts = 285f,
                    lossPercentAtDecision = 0f,
                    romAMm = 480f,
                    romAPercentOfReference = null,
                    romTrustworthy = false,
                ),
            ),
            triggerOrdinal = null,
            bestWorkingOrdinal = 1,
            thresholdPercent = 20,
            nearLimitLossPercent = 15,
            activeCables = setOf(PowerCable.A),
        ).rows.single()
        assertEquals("480 mm • Unavailable, reference not established", row.romAText.en())
        assertEquals("Not active", row.romBText.en())
    }

    @Test
    fun `invalid power row carries the quality reason and invalid badge`() {
        val row = powerLossRepTable(
            attempts = listOf(
                PowerLossAttemptRecord(
                    workingConcentricOrdinal = 6,
                    completed = true,
                    mcpWatts = null,
                    lossPercentAtDecision = null,
                    quality = SampleQualityMarkers(gapBefore = true),
                ),
            ),
            triggerOrdinal = null,
            bestWorkingOrdinal = null,
            thresholdPercent = 20,
            nearLimitLossPercent = 15,
            activeCables = setOf(PowerCable.A, PowerCable.B),
        ).rows.single()
        assertEquals("—", row.mcpText.en())
        assertEquals("—", row.lossAtDecisionText.en())
        assertEquals("sample gap", row.mcpMissingReason.enOrNull())
        assertTrue(row.badges.map { it.en() }.contains("Invalid"))
        assertTrue(row.detailLines.map { it.en() }.contains("Data quality: sample gap"))
    }

    @Test
    fun `best and near-limit are text badges not color only`() {
        val table = powerLossRepTable(
            attempts = listOf(
                PowerLossAttemptRecord(2, completed = true, mcpWatts = 300f, lossPercentAtDecision = 0f, referenceWorkingOrdinal = 2),
                PowerLossAttemptRecord(7, completed = true, mcpWatts = 252f, lossPercentAtDecision = 16f, referenceWorkingOrdinal = 2),
            ),
            triggerOrdinal = null,
            bestWorkingOrdinal = 2,
            thresholdPercent = 20,
            nearLimitLossPercent = 15,
            activeCables = setOf(PowerCable.A, PowerCable.B),
        )
        assertEquals(listOf("Best"), table.rows[0].badges.map { it.en() })
        assertEquals(listOf("Near limit"), table.rows[1].badges.map { it.en() })
        assertEquals("Mean concentric power (MCP) in watts", table.caption.en())
    }

    @Test
    fun `grouped view aggregates sessions without dropping attempt rows`() {
        val second = evidence.copy(sessionId = "session-2", setId = "set-2", triggerWorkingOrdinal = 5)
        val grouped = listOf(evidence, second).map { powerLossHistorySet(it) }
        assertEquals(2, grouped.size)
        grouped.forEach { set ->
            assertTrue(set.table.rows.isNotEmpty())
            assertTrue(set.coreRows.size == set.table.rows.size)
        }
    }
}
