package com.devil.phoenixproject.presentation.powerloss

import com.devil.phoenixproject.domain.powerloss.McpQualityReason
import com.devil.phoenixproject.domain.powerloss.PowerCable
import com.devil.phoenixproject.domain.powerloss.PowerLossFallbackReason
import com.devil.phoenixproject.domain.powerloss.PowerLossHudState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Issue #1392 P5 — HUD pending-vs-completed identity, near-limit once-only state,
 * trusted short-ROM, invalid-power reasons, `Ending set…`, and SD6 readback
 * (`Power-loss target • 20%` / `Max 20 working reps` — never `9 / 12`).
 */
class PowerLossHudUiStateTest {

    private fun hud(
        attempt: Int = 9,
        completed: Int = 8,
        lastLoss: Float? = 16f,
        invalidReason: McpQualityReason? = null,
        lastValidAttempt: Int? = null,
        endingSet: Boolean = false,
        referenceEstablished: Boolean = true,
        nearLimitCueEmitted: Boolean = false,
        cableRom: Map<PowerCable, Float> = emptyMap(),
    ) = PowerLossHudState(
        powerActive = true,
        thresholdPercent = 20,
        nearLimitLossPercent = 15,
        maxWorkingReps = 20,
        savedNominalReps = 12,
        currentAttemptOrdinal = attempt,
        completedRepCount = completed,
        referenceEstablished = referenceEstablished,
        referenceWorkingOrdinal = 2,
        lastLossPercent = lastLoss,
        lastValidAttemptOrdinal = lastValidAttempt,
        invalidPowerReason = invalidReason,
        nearLimitCueEmitted = nearLimitCueEmitted,
        cableRomPercentOfReference = cableRom,
        endingSet = endingSet,
    )

    @Test
    fun `readback is the target and cap - never a nominal rep fraction`() {
        val ui = powerLossHudUi(hud(), latestPowerWatts = 252f, bestWatts = 300f)
        assertTrue(ui.visible)
        assertEquals("Power-loss target • 20%", ui.targetReadback.enOrNull())
        assertEquals("Max 20 working reps", ui.capReadback.enOrNull())
        assertTrue(ui.nominalRepFractionHidden, "Never `9 / 12` from nominal reps")
        assertEquals("Target 20% • cue from 15%", ui.thresholdLine.enOrNull())
        assertEquals("16%", ui.lossDisplay.en())
    }

    @Test
    fun `an unlimited set has no cap readback`() {
        val ui = powerLossHudUi(hud().copy(maxWorkingReps = null))
        assertNull(ui.capReadback)
    }

    @Test
    fun `pending attempt is never promoted to completed`() {
        val ui = powerLossHudUi(hud(attempt = 9, completed = 8))
        val line = ui.completedLine.enOrNull()
        assertEquals("8 completed reps • attempt 9 not confirmed complete", line)
        assertFalse(line.orEmpty().startsWith("9 completed"), "Completed count stays authoritative (actualReps)")
    }

    @Test
    fun `confirmed completed attempt renders the lifting-phase-complete line`() {
        val ui = powerLossHudUi(hud(attempt = 9, completed = 9))
        assertEquals("Working attempt 9 • lifting phase complete", ui.completedLine.enOrNull())
    }

    @Test
    fun `near limit state is once-only`() {
        val first = powerLossHudUi(hud(lastLoss = 16f, nearLimitCueEmitted = false))
        assertTrue(first.nearLimit)
        assertEquals("Near the power-loss target.", first.statusLine.enOrNull())
        assertFalse(first.nearLimitCueEmitted)

        val afterCue = powerLossHudUi(hud(lastLoss = 16f, nearLimitCueEmitted = true))
        assertTrue(afterCue.nearLimit, "Status may remain while the condition holds")
        assertTrue(afterCue.nearLimitCueEmitted, "No repeated cue")

        val atCue = powerLossHudUi(hud(lastLoss = 15f))
        assertTrue(atCue.nearLimit, "The cue threshold itself is near the limit")

        val below = powerLossHudUi(hud(lastLoss = 14f))
        assertFalse(below.nearLimit)
        assertEquals("Below target.", below.statusLine.enOrNull())
    }

    @Test
    fun `zero loss is never near the limit even with a zero cue threshold`() {
        val ui = powerLossHudUi(hud(lastLoss = 0f).copy(thresholdPercent = 5, nearLimitLossPercent = 0))
        assertFalse(ui.nearLimit)
    }

    @Test
    fun `warmup and no-baseline states show dashes and separate copy`() {
        val warmup = powerLossHudUi(hud(lastLoss = null), warmupActive = true)
        assertEquals("Warm-up. Building the movement reference.", warmup.statusLine.enOrNull())
        assertEquals("Warm-ups do not set the best power.", warmup.warmupNote.enOrNull())
        assertEquals("—", warmup.lossDisplay.en())

        val noBaseline = powerLossHudUi(hud(lastLoss = null, referenceEstablished = false), bestWatts = 300f)
        assertEquals("Waiting for valid lifting power.", noBaseline.statusLine.enOrNull())
        assertEquals("Best: —", noBaseline.bestLine.enOrNull(), "No best before the reference exists")
    }

    @Test
    fun `trusted short rom renders the cable fragment with missing power`() {
        val ui = powerLossHudUi(
            hud(
                lastLoss = null,
                invalidReason = McpQualityReason.SAMPLE_GAP,
                cableRom = mapOf(PowerCable.B to 80f, PowerCable.A to 82f),
            ),
        )
        assertEquals(
            "Short range of motion • Cable A: 82% of reference • Cable B: 80% of reference",
            ui.shortRomLine.enOrNull(),
        )
        // Missing power is `—`, never a converted ROM deficit.
        assertEquals("—", ui.lossDisplay.en())
    }

    @Test
    fun `range at exactly 85 percent of the reference is not short`() {
        val ui = powerLossHudUi(hud(cableRom = mapOf(PowerCable.A to 85f, PowerCable.B to 100f)))
        assertNull(ui.shortRomLine)
    }

    @Test
    fun `invalid power shows the reason and the last valid attempt separately`() {
        val ui = powerLossHudUi(
            hud(lastLoss = null, invalidReason = McpQualityReason.STALE_DATA, lastValidAttempt = 6),
        )
        assertEquals("Power unavailable: stale data.", ui.invalidPowerLine.enOrNull())
        assertEquals("Last valid: attempt 6", ui.lastValidLine.enOrNull())
        assertEquals("The max-reps limit and manual stop stay active.", ui.capAndStopActive.en())
        assertEquals("Power unavailable: stale data.", ui.statusLine.enOrNull())
    }

    @Test
    fun `every quality reason has its own wording`() {
        val reasons = McpQualityReason.entries.map { PowerLossUiCopy.qualityReason(it).en() }
        assertEquals(reasons.size, reasons.toSet().size, reasons.toString())
        assertEquals("readings dropped", PowerLossUiCopy.qualityReason(McpQualityReason.BUFFER_OVERFLOW).en())
        assertEquals(
            "started as the warm-up ended",
            PowerLossUiCopy.qualityReason(McpQualityReason.WARMUP_BOUNDARY_UNCERTAIN).en(),
        )
    }

    @Test
    fun `committed ending set is distinct from the completed transition`() {
        val ui = powerLossHudUi(hud(endingSet = true))
        assertEquals("Ending set…", ui.endingLine.enOrNull())
        assertEquals("Ending set…", ui.statusLine.enOrNull())
    }

    @Test
    fun `interrupted sets say the reference was reset`() {
        val ui = powerLossHudUi(hud(), interrupted = true)
        assertEquals(
            "This set was interrupted. Restart the set to build a new reference.",
            ui.statusLine.enOrNull(),
        )
        assertEquals("Power reference reset.", ui.referenceResetLine.enOrNull())
    }

    @Test
    fun `two-consecutive streak shows the qualifying count`() {
        val ui = powerLossHudUi(hud(lastLoss = 22f), qualifyingCount = 1)
        assertEquals("Qualifying attempts: 1 of 2", ui.statusLine.enOrNull())
    }

    @Test
    fun `first valid attempt carries the monitoring note`() {
        val ui = powerLossHudUi(hud(attempt = 1, completed = 1, lastLoss = 0f))
        assertEquals("Monitoring starts with the second working attempt.", ui.statusLine.enOrNull())
        assertEquals("0%", ui.lossDisplay.en())
    }

    @Test
    fun `rep panel lines show watts and dashes for missing data`() {
        val ui = powerLossHudUi(hud(), latestPowerWatts = null, bestWatts = null)
        assertEquals("Latest lifting power: —", ui.latestPowerLine.enOrNull())
        assertEquals("Best: —", ui.bestLine.enOrNull())

        val filled = powerLossHudUi(hud(), latestPowerWatts = 252f, bestWatts = 300f)
        assertEquals("Latest lifting power: 252 W", filled.latestPowerLine.enOrNull())
        assertEquals("Best: rep 2 • 300 W", filled.bestLine.enOrNull())
    }

    @Test
    fun `rep set with power inactive renders nothing`() {
        val ui = powerLossHudUi(PowerLossHudState(powerActive = false))
        assertFalse(ui.visible)
        assertNull(ui.fallbackNotice)
        assertNull(ui.statusLine)
    }

    @Test
    fun `a saved power target that falls back says why`() {
        val expected = mapOf(
            PowerLossFallbackReason.SIGNAL_UNAVAILABLE to
                "The trainer is not reporting the velocity data the power-loss target needs. This set ends at its rep target.",
            PowerLossFallbackReason.MODE_NOT_SUPPORTED to
                "The power-loss target does not run in this mode or set type. This set ends at its rep target.",
            PowerLossFallbackReason.PLAN_REJECTED to
                "The max-reps limit does not fit this set. This set ends at its rep target.",
        )
        expected.forEach { (reason, text) ->
            val ui = powerLossHudUi(PowerLossHudState(powerActive = false, fallbackReason = reason))
            assertFalse(ui.visible, "$reason")
            assertEquals(text, ui.fallbackNotice.enOrNull())
        }
        assertEquals("Power-Loss Target Off", PowerLossUiCopy.HUD_FALLBACK_TITLE.en())
    }

    @Test
    fun `locked note states the target is not editable from active-set UI`() {
        val ui = powerLossHudUi(hud())
        assertEquals("Target locked for this set. Edit it before the next set.", ui.lockedNote.en())
        assertEquals("Target locked for this set.", PowerLossUiCopy.TARGET_LOCKED_SHORT.en())
    }

    @Test
    fun `E04 uncertain ROM reference shows the limited state and note`() {
        val ui = powerLossHudUi(hud(attempt = 1, completed = 0, lastLoss = 0f), referenceRomUncertain = true)
        assertEquals("Initial movement reference limited.", ui.statusLine.enOrNull())
        assertEquals(
            "Range checks may be limited until a trustworthy reference is available.",
            ui.referenceLimitedNote.enOrNull(),
        )
    }

    @Test
    fun `trusted reference keeps the normal states without the limited note`() {
        val ui = powerLossHudUi(hud(attempt = 3, completed = 3, lastLoss = 5f), referenceRomUncertain = false)
        assertEquals("Below target.", ui.statusLine.enOrNull())
        assertNull(ui.referenceLimitedNote)
    }

    @Test
    fun `near-limit warning outranks the uncertain reference status`() {
        val ui = powerLossHudUi(hud(attempt = 3, completed = 3, lastLoss = 16f), referenceRomUncertain = true)
        assertEquals("Near the power-loss target.", ui.statusLine.enOrNull())
        assertEquals(
            "Range checks may be limited until a trustworthy reference is available.",
            ui.referenceLimitedNote.enOrNull(),
            "The caveat note stays visible even when the status line carries the warning",
        )
    }
}
