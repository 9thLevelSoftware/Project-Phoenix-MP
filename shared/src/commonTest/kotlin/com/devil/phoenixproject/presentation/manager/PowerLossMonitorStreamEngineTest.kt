package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.repository.HandleState
import com.devil.phoenixproject.domain.model.HapticEvent
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RepEvent
import com.devil.phoenixproject.domain.model.RepType
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.powerloss.PowerLossConfig
import com.devil.phoenixproject.domain.powerloss.PowerLossFallbackReason
import com.devil.phoenixproject.domain.powerloss.PowerStopReason
import com.devil.phoenixproject.domain.powerloss.TargetMode
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.MonitorStreamBuilder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * Issue #1392 — the power-loss target end to end on the production engine path: a synthetic
 * monitor stream (firmware ticks, per-cable position, signed velocity and load) goes through the
 * engine's metric handler, the set's controller seals lifting attempts, the policy decides at
 * seal time, and a stop ends the set through the one-winner completion. Only transport and
 * storage are fake (DWSMTestHarness).
 */
class PowerLossMonitorStreamEngineTest {

    private fun power(
        threshold: Int = 20,
        cap: Int = 20,
        nominal: Int? = 12,
        requireTwoConsecutive: Boolean = false,
    ) = PowerLossConfig(
        targetMode = TargetMode.POWER,
        thresholdPercent = threshold,
        maxWorkingReps = cap,
        requireTwoConsecutive = requireTwoConsecutive,
        savedNominalReps = nominal,
    )

    private val referenceWatts = MonitorStreamBuilder.mcpWatts(loadAKg = 20f, velocityAMmS = 500f)

    @Test
    fun `declining lifting power ends the set with POWER_LOSS exactly once`() = runTest {
        var claims = 0
        val source = SyntheticPowerControlSource()
        val harness = DWSMTestHarness(
            this,
            powerLossControlSource = source,
            afterCompletionClaim = { _, _, _ -> claims += 1 },
        )
        try {
            harness.setActiveSummaryCountdownSeconds(0)
            val lease = harness.startPowerLossTestSet(targetReps = 12, powerLoss = power())
            assertEquals(TargetMode.POWER, assertNotNull(lease.targetPlan).targetMode)

            harness.beginWorkingAttempts(source)
            // Attempt 1 is the best; 2 and 3 stay under 20% loss; attempt 4 loses 24%.
            listOf(500f, 480f, 450f, 380f).forEach { source.stream.lift(velocityAMmS = it) }
            // The machine has counted the lifts before the stopping one.
            harness.countMachineWorkingReps(3)
            harness.pumpMonitorSample()

            // More, weaker attempts after the stop decide nothing.
            source.stream.lift(velocityAMmS = 300f)
            source.stream.lift(velocityAMmS = 250f)
            harness.pumpMonitorSample()
            advanceUntilIdle()

            assertEquals(1, claims, "exactly one completion claim")
            assertEquals(listOf(SetEndReason.POWER_LOSS), harness.completedSetReasons(lease.sessionId))
            assertEquals(1, harness.fakeBleRepo.stopWorkoutCallCount, "exactly one device stop")

            val summary = assertIs<WorkoutState.SetSummary>(harness.coordinator.workoutState.value)
            val facts = assertNotNull(summary.powerLoss)
            assertEquals(PowerStopReason.POWER_LOSS, facts.winnerReason)
            assertEquals(4, facts.stoppedAtWorkingAttempt)
            assertEquals(1, facts.bestWorkingOrdinal)
            assertEquals(24f, assertNotNull(facts.lossPercentAtStop), 0.01f)
            assertEquals(listOf(1, 2, 3, 4), facts.attempts.take(4).map { it.workingConcentricOrdinal })
            assertEquals(referenceWatts, assertNotNull(facts.attempts.first().mcpWatts), 0.01f)

            // Local evidence: per-attempt MCP, loss and ROM; per-set threshold, trigger and best.
            val evidence = harness.fakeWorkoutRepo.committedPowerLossEvidence[lease.sessionId].orEmpty().single()
            assertEquals(20, evidence.thresholdPercent)
            assertEquals(4, evidence.triggerWorkingOrdinal)
            assertEquals(1, evidence.referenceWorkingOrdinal)
            assertEquals(PowerStopReason.POWER_LOSS, evidence.winnerReason)
            val trigger = evidence.attempts.single { it.workingConcentricOrdinal == 4 }
            assertEquals(400f, assertNotNull(trigger.romAMm), 0.01f)
            assertEquals(24f, assertNotNull(trigger.lossPercentAtDecision), 0.01f)
            assertTrue(trigger.powerLossQualified)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `a loss read after a manual stop claimed the set never becomes its stop cause`() = runTest {
        val source = SyntheticPowerControlSource()
        lateinit var harness: DWSMTestHarness
        harness = DWSMTestHarness(
            this,
            powerLossControlSource = source,
            afterCompletionClaim = { _, _, reason ->
                // The monitor read that would seal a 24% loss lands just after the stop claimed the set.
                if (reason == SetEndReason.USER_STOPPED) harness.deliverMonitorSampleWithoutRunning()
            },
        )
        try {
            harness.setActiveSummaryCountdownSeconds(0)
            val lease = harness.startPowerLossTestSet(targetReps = 12, powerLoss = power())
            harness.beginWorkingAttempts(source)
            listOf(500f, 480f, 450f).forEach { source.stream.lift(velocityAMmS = it) }
            harness.countMachineWorkingReps(3)
            harness.pumpMonitorSample()
            // The fourth lift loses 24%, but the user stops before its reads are drained.
            source.stream.lift(velocityAMmS = 380f)
            harness.activeSessionEngine.handleSetCompletion(lease, SetEndReason.USER_STOPPED)
            runCurrent()
            advanceUntilIdle()

            assertEquals(listOf(SetEndReason.USER_STOPPED), harness.completedSetReasons(lease.sessionId))
            val summary = assertIs<WorkoutState.SetSummary>(harness.coordinator.workoutState.value)
            val facts = assertNotNull(summary.powerLoss)
            assertNull(facts.winnerReason, "A manual stop has no power-loss winner")
            assertNull(facts.stoppedAtWorkingAttempt)
            assertNull(facts.lossPercentAtStop)
            assertEquals(listOf(1, 2, 3), facts.attempts.map { it.workingConcentricOrdinal })
            val evidence = harness.fakeWorkoutRepo.committedPowerLossEvidence[lease.sessionId].orEmpty().single()
            assertNull(evidence.winnerReason)
            assertNull(evidence.triggerWorkingOrdinal)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `the near-limit cue fires once per set`() = runTest {
        val source = SyntheticPowerControlSource()
        val harness = DWSMTestHarness(this, powerLossControlSource = source)
        val collected = mutableListOf<HapticEvent>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            harness.coordinator.hapticEvents.toList(collected)
        }
        try {
            harness.startPowerLossTestSet(targetReps = 12, powerLoss = power(threshold = 20))
            harness.beginWorkingAttempts(source)
            // 16% and 18% loss are both at or past the 15% cue but below the 20% target.
            listOf(500f, 420f, 410f).forEach { source.stream.lift(velocityAMmS = it) }
            harness.pumpMonitorSample()
            source.stream.lift(velocityAMmS = 415f)
            harness.pumpMonitorSample()
            advanceUntilIdle()

            assertEquals(1, collected.count { it is HapticEvent.POWER_NEAR_LIMIT }, "one cue per set")
            val hud = harness.coordinator.powerLossHud.value
            assertTrue(hud.nearLimitCueEmitted)
            assertEquals(4, hud.currentAttemptOrdinal)
            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
        } finally {
            job.cancel()
            harness.cleanup()
        }
    }

    @Test
    fun `two consecutive qualifying attempts are required when the option is on`() = runTest {
        val source = SyntheticPowerControlSource()
        val harness = DWSMTestHarness(this, powerLossControlSource = source)
        try {
            harness.setActiveSummaryCountdownSeconds(0)
            val lease = harness.startPowerLossTestSet(
                targetReps = 12,
                powerLoss = power(threshold = 20, requireTwoConsecutive = true),
            )
            harness.beginWorkingAttempts(source)
            // 30% on attempt 2 alone does not stop; attempt 3 recovers and resets the streak.
            listOf(500f, 350f, 480f, 350f).forEach { source.stream.lift(velocityAMmS = it) }
            harness.countMachineWorkingReps(4)
            harness.pumpMonitorSample()
            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
            assertEquals(1, harness.coordinator.powerLossHud.value.qualifyingCount)

            source.stream.lift(velocityAMmS = 340f)
            harness.pumpMonitorSample()
            advanceUntilIdle()
            assertEquals(listOf(SetEndReason.POWER_LOSS), harness.completedSetReasons(lease.sessionId))
            val summary = assertIs<WorkoutState.SetSummary>(harness.coordinator.workoutState.value)
            assertEquals(5, assertNotNull(summary.powerLoss).stoppedAtWorkingAttempt)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `a short lift ends the set with SHORT_ROM`() = runTest {
        val source = SyntheticPowerControlSource()
        val harness = DWSMTestHarness(this, powerLossControlSource = source)
        try {
            val lease = harness.startPowerLossTestSet(targetReps = 12, powerLoss = power())
            harness.beginWorkingAttempts(source)
            source.stream.lift(romAMm = 400f)
            source.stream.lift(romAMm = 400f)
            // 340 mm is exactly 85% of the reference: not short.
            source.stream.lift(romAMm = 340f)
            harness.countMachineWorkingReps(3)
            harness.pumpMonitorSample()
            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value, "equality is not short")
            source.stream.lift(romAMm = 300f)
            harness.pumpMonitorSample()
            advanceUntilIdle()
            assertEquals(listOf(SetEndReason.SHORT_ROM), harness.completedSetReasons(lease.sessionId))
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `warm-up lifts never set the reference or count as working attempts`() = runTest {
        val source = SyntheticPowerControlSource()
        val harness = DWSMTestHarness(this, powerLossControlSource = source)
        try {
            val lease = harness.startPowerLossTestSet(targetReps = 12, powerLoss = power(), warmupReps = 3)
            // Hard warm-up pulls while the machine is still counting the warm-up.
            source.stream.rest(samples = 20)
            repeat(3) { source.stream.lift(velocityAMmS = 800f) }
            harness.pumpMonitorSample()
            assertEquals(0, harness.coordinator.powerLossHud.value.currentAttemptOrdinal)
            assertFalse(harness.coordinator.powerLossHud.value.warmupComplete)

            // The machine reports the warm-up done; working lifts follow after a pause.
            val cutover = assertNotNull(lease.activationCutoverTimestampMs)
            harness.fakeBleRepo.setHandleState(HandleState.Moving)
            runCurrent()
            for (warmupRep in 1..3) {
                harness.fakeBleRepo.emitRepNotification(
                    harness.modernRepPacket(
                        repsSetCount = 0,
                        repsSetTotal = 20,
                        timestamp = cutover + warmupRep,
                        topCounter = warmupRep,
                        completeCounter = warmupRep,
                        repsRomCount = warmupRep,
                    ),
                )
                runCurrent()
            }
            assertTrue(harness.coordinator.repCount.value.isWarmupComplete)
            harness.beginWorkingAttempts(source)

            // Working lifts at 62% of the warm-up speed: measured against each other, not the
            // warm-up, so there is no loss and the set continues.
            repeat(3) { source.stream.lift(velocityAMmS = 500f) }
            harness.pumpMonitorSample()
            val hud = harness.coordinator.powerLossHud.value
            assertTrue(hud.warmupComplete)
            assertEquals(3, hud.currentAttemptOrdinal, "only working attempts are numbered")
            assertEquals(1, hud.referenceWorkingOrdinal)
            assertEquals(referenceWatts, assertNotNull(hud.bestMcpWatts), 0.01f)
            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `an attempt at the warm-up boundary never sets the reference`() = runTest {
        val source = SyntheticPowerControlSource()
        val harness = DWSMTestHarness(this, powerLossControlSource = source)
        try {
            harness.startPowerLossTestSet(targetReps = 12, powerLoss = power())
            // The rep stream reports the warm-up done now; a strong lift starts 10 ms later.
            harness.completeMachineWarmup()
            assertTrue(harness.coordinator.powerLossHud.value.warmupComplete)
            source.stream.lift(velocityAMmS = 800f)
            source.stream.rest(samples = 20)
            source.stream.lift(velocityAMmS = 500f)
            source.stream.lift(velocityAMmS = 480f)
            harness.pumpMonitorSample()

            val hud = harness.coordinator.powerLossHud.value
            assertEquals(3, hud.currentAttemptOrdinal, "the uncertain attempt keeps its ordinal")
            assertEquals(2, hud.referenceWorkingOrdinal, "the reference is the first certain attempt")
            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value, "no loss against the boundary lift")
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `rep target sets never read the power stream and end at the rep target`() = runTest {
        val source = SyntheticPowerControlSource()
        val harness = DWSMTestHarness(this, powerLossControlSource = source)
        try {
            harness.setActiveSummaryCountdownSeconds(0)
            val lease = harness.startPowerLossTestSet(targetReps = 8, powerLoss = PowerLossConfig.DEFAULT)
            assertEquals(11, harness.fakeBleRepo.programCommands.last().repsByte, "nominal 8 plus warm-up 3")
            source.stream.rest(samples = 20)
            source.stream.lift(velocityAMmS = 500f)
            source.stream.lift(velocityAMmS = 200f)
            harness.pumpMonitorSample()
            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
            assertEquals(0, source.signalReads)
            assertEquals(0, source.drains)

            harness.repCounter.onRepEvent?.invoke(RepEvent(type = RepType.WORKOUT_COMPLETE, warmupCount = 3, workingCount = 8))
            runCurrent()
            advanceUntilIdle()
            assertEquals(listOf(SetEndReason.TARGET_REPS_REACHED), harness.completedSetReasons(lease.sessionId))
            val summary = assertIs<WorkoutState.SetSummary>(harness.coordinator.workoutState.value)
            assertNull(summary.powerLoss, "no power block for a rep target set")
            assertTrue(harness.fakeWorkoutRepo.committedPowerLossEvidence[lease.sessionId].isNullOrEmpty())
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `without signed velocity packets a power set runs to its rep target and says why`() = runTest {
        val source = SyntheticPowerControlSource(signal = false)
        val harness = DWSMTestHarness(this, powerLossControlSource = source)
        try {
            val lease = harness.startPowerLossTestSet(targetReps = 12, powerLoss = power(cap = 20, nominal = 12))
            assertEquals(TargetMode.REP_TARGET, assertNotNull(lease.targetPlan).targetMode)
            assertEquals(PowerLossFallbackReason.SIGNAL_UNAVAILABLE, lease.powerFallbackReason)
            assertEquals(15, harness.fakeBleRepo.programCommands.last().repsByte, "the nominal 12 plus warm-up 3")
            val hud = harness.coordinator.powerLossHud.value
            assertFalse(hud.powerActive)
            assertEquals(PowerLossFallbackReason.SIGNAL_UNAVAILABLE, hud.fallbackReason)
            assertEquals(1, source.signalReads)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `echo sets measure lifting power only`() = runTest {
        val source = SyntheticPowerControlSource()
        val harness = DWSMTestHarness(this, powerLossControlSource = source)
        try {
            val lease = harness.startPowerLossTestSet(targetReps = 12, powerLoss = power(), programMode = ProgramMode.Echo)
            assertEquals(TargetMode.POWER, assertNotNull(lease.targetPlan).targetMode)
            harness.beginWorkingAttempts(source)
            // Echo loads the lowering harder; only the lifting phase counts.
            source.stream.lift(velocityAMmS = 500f, eccentricLoadKg = 40f)
            harness.pumpMonitorSample()
            assertEquals(referenceWatts, assertNotNull(harness.coordinator.powerLossHud.value.bestMcpWatts), 0.01f)
        } finally {
            harness.cleanup()
        }
    }
}
