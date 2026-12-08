package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.powerloss.ExecutionTargetPlan
import com.devil.phoenixproject.domain.powerloss.McpQualityReason
import com.devil.phoenixproject.domain.powerloss.PowerCable
import com.devil.phoenixproject.domain.powerloss.PowerLossConfig
import com.devil.phoenixproject.domain.powerloss.PowerLossDecision
import com.devil.phoenixproject.domain.powerloss.PowerStopReason
import com.devil.phoenixproject.domain.powerloss.ProtocolRepBounds
import com.devil.phoenixproject.domain.powerloss.TargetMode
import com.devil.phoenixproject.testutil.MonitorStreamBuilder
import com.devil.phoenixproject.testutil.MonitorStreamBuilder.Companion.mcpWatts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Issue #1392 — [PowerLossSetController] on the monitor stream: warm-up and boundary attempts,
 * the decision sequence, the cap, contaminated attempts, the frozen cable mask and reset.
 */
class PowerLossSetControllerStreamTest {

    private val config = PowerLossConfig(
        targetMode = TargetMode.POWER,
        thresholdPercent = 20,
        maxWorkingReps = 20,
        requireTwoConsecutive = false,
        savedNominalReps = 12,
    )
    private val controller = PowerLossSetController()
    private val stream = MonitorStreamBuilder()

    private fun planFor(config: PowerLossConfig): ExecutionTargetPlan = requireNotNull(
        ExecutionTargetPlan.derive(
            config = config,
            bounds = ProtocolRepBounds(maxRepresentableWorkingReps = 254, protocolIdentityFinite = true),
            warmupSetCount = 0,
            now = 0L,
        ),
    )

    private val plan = planFor(config)

    /** Armed, warm-up observed complete, handles at rest for 200 ms. */
    private fun armWorking(armed: PowerLossConfig = config) {
        controller.arm(armed)
        controller.markWarmupComplete(stream.nowNs)
        stream.rest(20)
    }

    private fun drain(withPlan: ExecutionTargetPlan = plan): List<PowerLossDecision> =
        controller.acceptMonitorBatch(withPlan, stream.drain())

    private fun hud() = controller.hudState(completedRepCount = 0, endingSet = false)

    @Test
    fun `an unarmed controller ignores the stream`() {
        controller.markWarmupComplete(stream.nowNs)
        stream.rest(20)
        stream.lift()
        assertEquals(emptyList(), drain())
        assertFalse(hud().powerActive)
        assertNull(controller.buildEvidence("session", "set"))
    }

    @Test
    fun `warm-up attempts neither tally nor set the reference`() {
        controller.arm(config)
        stream.rest(20)
        stream.lift(velocityAMmS = 800f)
        stream.lift(velocityAMmS = 800f)
        assertEquals(emptyList(), drain())
        assertEquals(0, hud().currentAttemptOrdinal)
        assertFalse(hud().warmupComplete)
        assertFalse(controller.warmupMarked)

        controller.markWarmupComplete(stream.nowNs)
        assertTrue(controller.warmupMarked)
        stream.rest(20)
        stream.lift(velocityAMmS = 500f)
        stream.lift(velocityAMmS = 480f)
        assertEquals(listOf(PowerLossDecision.Continue, PowerLossDecision.Continue), drain())

        val hud = hud()
        assertEquals(2, hud.currentAttemptOrdinal)
        assertEquals(1, hud.referenceWorkingOrdinal, "The faster warm-up lifts never become the best rep")
        assertEquals(mcpWatts(20f, 500f), assertNotNull(hud.bestMcpWatts), 0.01f)
        assertTrue(hud.warmupComplete)
        val evidence = assertNotNull(controller.buildEvidence("session", "set"))
        assertEquals(listOf(1, 2), evidence.attempts.map { it.workingConcentricOrdinal })
    }

    @Test
    fun `an attempt on the warm-up boundary gets an ordinal but never the reference`() {
        controller.arm(config)
        stream.rest(20)
        controller.markWarmupComplete(stream.nowNs)
        stream.lift(velocityAMmS = 800f)
        assertEquals(listOf(PowerLossDecision.Continue), drain())
        val afterBoundary = hud()
        assertEquals(1, afterBoundary.currentAttemptOrdinal)
        assertFalse(afterBoundary.referenceEstablished)
        assertEquals(McpQualityReason.WARMUP_BOUNDARY_UNCERTAIN, afterBoundary.invalidPowerReason)

        stream.rest(20)
        stream.lift(velocityAMmS = 500f)
        stream.lift(velocityAMmS = 480f)
        assertEquals(2, drain().size)
        assertEquals(3, hud().currentAttemptOrdinal)
        assertEquals(2, hud().referenceWorkingOrdinal)

        val boundary = assertNotNull(controller.buildEvidence("session", "set")).attempts.first()
        assertEquals(1, boundary.workingConcentricOrdinal)
        assertNull(boundary.mcpWatts)
        assertTrue(boundary.quality.phaseUncertain)
        assertFalse(boundary.romTrustworthy)
    }

    @Test
    fun `power loss stops once and later attempts decide nothing`() {
        armWorking()
        listOf(500f, 480f, 450f, 380f).forEach { stream.lift(velocityAMmS = it) }
        val decisions = drain()
        assertEquals(List(3) { PowerLossDecision.Continue }, decisions.take(3))
        val stop = assertIs<PowerLossDecision.Stop>(decisions.last())
        assertEquals(PowerStopReason.POWER_LOSS, stop.reason)
        assertEquals(24f, assertNotNull(stop.lossPercentAtDecision), 0.01f)
        assertEquals(1, stop.referenceWorkingOrdinal)
        assertTrue(stop.powerLossQualified)
        assertFalse(stop.shortRomQualified)

        stream.lift(velocityAMmS = 300f)
        assertEquals(listOf(PowerLossDecision.Continue), drain(), "The set is already ending")

        val evidence = assertNotNull(controller.buildEvidence("session", "set"))
        assertEquals(PowerStopReason.POWER_LOSS, evidence.winnerReason)
        assertEquals(4, evidence.triggerWorkingOrdinal)
        assertEquals(1, evidence.referenceWorkingOrdinal)
        assertEquals(20, evidence.thresholdPercent)
        val summary = assertNotNull(controller.buildSummaryFacts(completedRepCount = 3))
        assertEquals(4, summary.stoppedAtWorkingAttempt)
        assertEquals(1, summary.bestWorkingOrdinal)
        assertEquals(24f, assertNotNull(summary.lossPercentAtStop), 0.01f)
    }

    @Test
    fun `the near-limit warning comes once per set`() {
        armWorking()
        listOf(500f, 420f, 410f).forEach { stream.lift(velocityAMmS = it) }
        val decisions = drain()
        assertEquals(PowerLossDecision.Continue, decisions[0])
        val warning = assertIs<PowerLossDecision.NearLimitWarning>(decisions[1])
        assertEquals(16f, warning.lossPercent, 0.01f)
        assertEquals(1, warning.referenceWorkingOrdinal)
        assertEquals(PowerLossDecision.Continue, decisions[2], "18% is past the cue but the cue already played")

        assertTrue(controller.consumeNearLimitCue())
        assertFalse(controller.consumeNearLimitCue())
        assertTrue(hud().nearLimitCueEmitted)
    }

    @Test
    fun `a near-limit cue that could not play is offered again on the next attempt past it`() {
        armWorking()
        listOf(500f, 420f).forEach { stream.lift(velocityAMmS = it) }
        assertIs<PowerLossDecision.NearLimitWarning>(drain()[1])
        assertTrue(controller.consumeNearLimitCue())
        // Another alert still held the speaker, so the cue never reached the user.
        controller.releaseNearLimitCue()
        assertFalse(hud().nearLimitCueEmitted)

        stream.lift(velocityAMmS = 410f)
        val again = assertIs<PowerLossDecision.NearLimitWarning>(drain().single())
        assertEquals(18f, again.lossPercent, 0.01f)
        assertTrue(controller.consumeNearLimitCue())
        assertTrue(hud().nearLimitCueEmitted)

        stream.lift(velocityAMmS = 405f)
        assertEquals(listOf<PowerLossDecision>(PowerLossDecision.Continue), drain(), "Once played, the cue stays played")
    }

    @Test
    fun `range at exactly 85 percent of the reference is not short - below it ends the set`() {
        armWorking()
        stream.lift(romAMm = 400f)
        stream.lift(romAMm = 400f)
        stream.lift(romAMm = 340f)
        assertEquals(List(3) { PowerLossDecision.Continue }, drain())
        assertEquals(85f, assertNotNull(hud().cableRomPercentOfReference[PowerCable.A]), 0.01f)

        stream.lift(romAMm = 339f)
        val stop = assertIs<PowerLossDecision.Stop>(drain().single())
        assertEquals(PowerStopReason.SHORT_ROM, stop.reason)
        assertTrue(stop.shortRomQualified)
        assertFalse(stop.powerLossQualified)
        assertTrue(assertNotNull(controller.buildEvidence("session", "set")).shortRomObserved)
    }

    @Test
    fun `the cap stops on its attempt even when no power was measured`() {
        val capped = config.copy(maxWorkingReps = 3)
        armWorking(capped)
        repeat(3) { stream.lift { missing() } }
        val decisions = drain(planFor(capped))
        assertEquals(listOf(PowerLossDecision.Continue, PowerLossDecision.Continue), decisions.take(2))
        assertEquals(PowerStopReason.MAX_REPS_BACKSTOP, assertIs<PowerLossDecision.Stop>(decisions[2]).reason)
    }

    @Test
    fun `a contaminated attempt is recorded with its reason and never compared`() {
        armWorking()
        stream.lift(velocityAMmS = 500f)
        stream.lift(velocityAMmS = 200f) { missing() }
        assertEquals(List(2) { PowerLossDecision.Continue }, drain(), "A 60% drop in contaminated data stops nothing")

        val hud = hud()
        assertEquals(McpQualityReason.SAMPLE_GAP, hud.invalidPowerReason)
        assertEquals(1, hud.lastValidAttemptOrdinal)
        assertEquals(2, hud.currentAttemptOrdinal)
        val gapAttempt = assertNotNull(controller.buildEvidence("session", "set")).attempts[1]
        assertNull(gapAttempt.mcpWatts)
        assertNull(gapAttempt.lossPercentAtDecision)
        assertTrue(gapAttempt.quality.gapBefore)
    }

    @Test
    fun `single-cable work freezes the cable mask from the reference attempt`() {
        armWorking()
        stream.lift(velocityBMmS = 0f, romBMm = 0f)
        stream.lift(velocityBMmS = 0f, romBMm = 0f)
        assertEquals(2, drain().size)
        val evidence = assertNotNull(controller.buildEvidence("session", "set"))
        assertEquals(setOf(PowerCable.A), evidence.activeCables)
        assertEquals("concentric-rise:reference-attempt", evidence.activeCableProvenance)
        assertEquals(mcpWatts(20f, 500f, 20f, 0f), assertNotNull(evidence.referenceMcpWatts), 0.01f)
    }

    @Test
    fun `reset clears the set`() {
        armWorking()
        stream.lift()
        stream.lift()
        assertEquals(2, drain().size)

        controller.reset()
        assertFalse(controller.warmupMarked)
        assertFalse(hud().powerActive)
        assertEquals(0, hud().currentAttemptOrdinal)
        assertNull(controller.buildEvidence("session", "set"))
        assertNull(controller.buildSummaryFacts(completedRepCount = 0))
    }
}
