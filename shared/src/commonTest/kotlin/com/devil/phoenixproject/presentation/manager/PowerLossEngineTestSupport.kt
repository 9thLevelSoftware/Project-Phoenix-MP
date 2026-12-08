package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.domain.powerloss.PowerLossConfig
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.TestFixtures
import com.devil.phoenixproject.util.Constants
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent

// Issue #1392 — shared driving helpers for engine tests of the power-loss target.

/** Starts a tracked cable set with [powerLoss] on bench press and returns its lease. */
internal suspend fun DWSMTestHarness.startPowerLossTestSet(
    targetReps: Int,
    powerLoss: PowerLossConfig,
    programMode: ProgramMode = ProgramMode.OldSchool,
    warmupReps: Int = Constants.DEFAULT_WARMUP_REPS,
): ExecutionLease {
    fakeExerciseRepo.addExercise(TestFixtures.benchPress)
    fakeBleRepo.simulateConnect("Vee_Test")
    dwsm.updateWorkoutParameters(
        WorkoutParameters(
            programMode = programMode,
            reps = targetReps,
            warmupReps = warmupReps,
            weightPerCableKg = 25f,
            useAutoStart = false,
            selectedExerciseId = TestFixtures.benchPress.id,
            powerLoss = powerLoss,
        ),
    )
    dwsm.startWorkout(skipCountdown = true)
    testScope.advanceUntilIdle()
    return activeSessionEngine.currentExecutionLeaseForTest()
}

/**
 * One monitor sample through the engine's metric path. The engine drains the power-loss stream
 * on every sample, so this delivers everything built on the source's stream since the last one.
 * The sample itself has the handles at rest, so no other auto-stop path engages.
 */
internal suspend fun DWSMTestHarness.pumpMonitorSample() {
    fakeBleRepo.emitMetric(nextRestingSample())
    testScope.runCurrent()
}

/**
 * Hands one monitor sample straight to the engine without running any coroutine, so a test can
 * observe the state the stop path committed before the completion work runs.
 */
internal fun DWSMTestHarness.deliverMonitorSampleWithoutRunning() {
    activeSessionEngine.handleMonitorMetric(nextRestingSample())
}

private fun DWSMTestHarness.nextRestingSample(): WorkoutMetric {
    val cutover = activeSessionEngine.currentExecutionLeaseOrNull()?.activationCutoverTimestampMs ?: 0L
    monitorSampleOffsetMs += 1
    return WorkoutMetric(
        timestamp = cutover + monitorSampleOffsetMs,
        loadA = 0f,
        loadB = 0f,
        positionA = 0f,
        positionB = 0f,
    )
}

private var monitorSampleOffsetMs = 0L

private var repPacketOffsetMs = 0L

/**
 * The machine reports its calibration reps, as it does at the start of every cable set: the app
 * forces [Constants.DEFAULT_WARMUP_REPS] warm-up reps for cable exercises, and the power-loss
 * target marks the end of the warm-up when the rep stream reports it complete.
 */
internal suspend fun DWSMTestHarness.completeMachineWarmup() {
    if (coordinator.repCount.value.isWarmupComplete) return
    val cutover = requireNotNull(activeSessionEngine.currentExecutionLeaseForTest().activationCutoverTimestampMs)
    for (warmupRep in 1..Constants.DEFAULT_WARMUP_REPS) {
        repPacketOffsetMs += 1
        fakeBleRepo.emitRepNotification(
            modernRepPacket(
                repsSetCount = 0,
                repsSetTotal = 0,
                timestamp = cutover + repPacketOffsetMs,
                topCounter = warmupRep,
                completeCounter = warmupRep,
                repsRomCount = warmupRep,
            ),
        )
        testScope.runCurrent()
    }
    check(coordinator.repCount.value.isWarmupComplete) { "The warm-up did not complete: ${coordinator.repCount.value}" }
}

/**
 * The machine reports working reps up to [workingReps], as it does when the handles return to the
 * bottom of each lift. The power-loss target decides at the top of a lift, so by the time it stops
 * a set the machine has counted every earlier lift but not the stopping one. A set the machine
 * counted no working reps for is not saved, so a test that expects a saved set must report them.
 */
internal suspend fun DWSMTestHarness.countMachineWorkingReps(workingReps: Int) {
    val lease = activeSessionEngine.currentExecutionLeaseForTest()
    val cutover = requireNotNull(lease.activationCutoverTimestampMs)
    val warmup = coordinator.repCount.value.warmupReps
    for (workingRep in coordinator.repCount.value.workingReps + 1..workingReps) {
        repPacketOffsetMs += 1
        fakeBleRepo.emitRepNotification(
            modernRepPacket(
                repsSetCount = workingRep,
                repsSetTotal = lease.effectiveWorkingRepTarget,
                timestamp = cutover + repPacketOffsetMs,
                topCounter = warmup + workingRep,
                completeCounter = warmup + workingRep,
                repsRomCount = warmup,
            ),
        )
        testScope.runCurrent()
    }
    check(coordinator.repCount.value.workingReps == workingReps) {
        "The machine did not count $workingReps working reps: ${coordinator.repCount.value}"
    }
}

/**
 * Completes the machine warm-up, lets the engine observe its end on the monitor path, then rests
 * past the warm-up boundary margin so the next lifts are working attempts.
 */
internal suspend fun DWSMTestHarness.beginWorkingAttempts(source: SyntheticPowerControlSource) {
    completeMachineWarmup()
    pumpMonitorSample()
    source.stream.rest(samples = 20)
}

internal suspend fun DWSMTestHarness.completedSetReasons(sessionId: String): List<SetEndReason> =
    fakeCompletedSetRepo.getCompletedSets(sessionId).map { it.setEndReason }
