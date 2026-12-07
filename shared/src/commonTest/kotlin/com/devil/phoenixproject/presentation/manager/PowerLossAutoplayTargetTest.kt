package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.powerloss.PowerLossConfig
import com.devil.phoenixproject.domain.powerloss.TargetMode
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.TestFixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * Issue #1392: every set runs the power-loss target of the routine exercise it belongs to. The
 * engine starts autoplay successors itself (summary → rest timer → next set or exercise) without
 * passing through Set Ready, so these tests drive that real path with fake BLE and check the
 * started set: its frozen plan, the PROGRAM rep byte and the runtime seam.
 */
class PowerLossAutoplayTargetTest {

    private val power = PowerLossConfig(
        targetMode = TargetMode.POWER,
        thresholdPercent = 25,
        maxWorkingReps = 20,
        savedNominalReps = 10,
    )

    private fun entry(
        id: String,
        order: Int,
        exercise: Exercise,
        setReps: List<Int?>,
        powerLoss: PowerLossConfig = PowerLossConfig.DEFAULT,
    ): RoutineExercise = RoutineExercise(
        id = id,
        // A cable accessory, so the set runs on the machine rather than as bodyweight entry.
        exercise = exercise.copy(equipment = "CABLE"),
        orderIndex = order,
        setReps = setReps,
        weightPerCableKg = 25f,
        setRestSeconds = setReps.map { 2 },
        programMode = ProgramMode.OldSchool,
        powerLoss = powerLoss,
    )

    private suspend fun TestScope.loadRoutine(harness: DWSMTestHarness, vararg exercises: RoutineExercise) {
        val routine = Routine(id = "power-loss-autoplay", name = "Power-loss autoplay", exercises = exercises.toList())
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()
        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()
    }

    private suspend fun TestScope.startFirstSet(harness: DWSMTestHarness): ExecutionLease {
        harness.fakeBleRepo.simulateConnect("Vee_Test")
        advanceUntilIdle()
        harness.dwsm.enterSetReady(0, 0)
        advanceUntilIdle()
        harness.dwsm.startWorkout(skipCountdown = true)
        advanceUntilIdle()
        assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
        return harness.activeSessionEngine.currentExecutionLeaseForTest()
    }

    /** Completes the active set and lets the summary auto-advance into the rest timer. */
    private suspend fun TestScope.completeActiveSetIntoRest(harness: DWSMTestHarness) {
        harness.coordinator._repCount.value = RepCount(
            warmupReps = 3,
            workingReps = 10,
            totalReps = 10,
            isWarmupComplete = true,
        )
        harness.activeSessionEngine.handleSetCompletion(
            harness.activeSessionEngine.currentExecutionLeaseForTest(),
            SetEndReason.TARGET_REPS_REACHED,
        )
        // The rest timer ticks forever, so advance by time rather than until idle.
        advanceTimeBy(1_000)
        assertIs<WorkoutState.SetSummary>(harness.coordinator.workoutState.value)
        advanceTimeBy(11_000)
        assertIs<WorkoutState.Resting>(harness.coordinator.workoutState.value)
    }

    /** Lets the 2 s rest run out; autoplay then starts the successor set. */
    private suspend fun TestScope.finishRest(harness: DWSMTestHarness, previous: ExecutionLease): ExecutionLease {
        advanceTimeBy(4_000)
        runCurrent()
        assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value, "autoplay starts the next set")
        val lease = harness.activeSessionEngine.currentExecutionLeaseForTest()
        assertNotEquals(previous.executionId, lease.executionId)
        return lease
    }

    @Test
    fun `autoplay from a power exercise into a rep exercise runs the rep target`() = runTest {
        val harness = DWSMTestHarness(this, powerLossControlSource = SyntheticPowerControlSource())
        try {
            loadRoutine(
                harness,
                entry("re-power", 0, TestFixtures.singleArmRow, listOf(10), powerLoss = power),
                entry("re-rep", 1, TestFixtures.benchPress, listOf(8)),
            )
            val first = startFirstSet(harness)
            assertEquals(TargetMode.POWER, assertNotNull(first.targetPlan).targetMode)
            assertEquals(23, harness.fakeBleRepo.programCommands.last().repsByte, "cap 20 plus warm-up 3")

            completeActiveSetIntoRest(harness)
            // Rest-timer path: the parameters and the seam already describe the next exercise.
            assertEquals(PowerLossConfig.DEFAULT, harness.coordinator.workoutParameters.value.powerLoss)
            assertEquals(TargetMode.REP_TARGET, harness.dwsm.powerLossRuntimeSettings.value.targetMode)

            val second = finishRest(harness, first)
            assertEquals(1, harness.coordinator._currentExerciseIndex.value)
            assertNotEquals(TargetMode.POWER, second.targetPlan?.targetMode)
            assertEquals(8, second.effectiveWorkingRepTarget)
            assertEquals(11, harness.fakeBleRepo.programCommands.last().repsByte, "nominal 8 plus warm-up 3")
            assertFalse(harness.coordinator.powerLossHud.value.powerActive)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `autoplay from a rep exercise into a power exercise arms the power target`() = runTest {
        val harness = DWSMTestHarness(this, powerLossControlSource = SyntheticPowerControlSource())
        try {
            loadRoutine(
                harness,
                entry("re-rep", 0, TestFixtures.singleArmRow, listOf(8)),
                entry("re-power", 1, TestFixtures.benchPress, listOf(10), powerLoss = power.copy(maxWorkingReps = 15)),
            )
            val first = startFirstSet(harness)
            assertNotEquals(TargetMode.POWER, first.targetPlan?.targetMode)
            assertEquals(11, harness.fakeBleRepo.programCommands.last().repsByte)

            completeActiveSetIntoRest(harness)
            assertEquals(TargetMode.POWER, harness.dwsm.powerLossRuntimeSettings.value.targetMode)

            val second = finishRest(harness, first)
            assertEquals(1, harness.coordinator._currentExerciseIndex.value)
            val plan = assertNotNull(second.targetPlan)
            assertEquals(TargetMode.POWER, plan.targetMode)
            assertEquals(15, plan.maxWorkingReps)
            assertEquals(15, second.effectiveWorkingRepTarget)
            assertEquals(18, harness.fakeBleRepo.programCommands.last().repsByte, "cap 15 plus warm-up 3")
            assertTrue(harness.coordinator.powerLossHud.value.powerActive)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `autoplay into the next set of a power exercise keeps its target and takes that set's reps`() = runTest {
        val harness = DWSMTestHarness(this, powerLossControlSource = SyntheticPowerControlSource())
        try {
            loadRoutine(
                harness,
                entry("re-power", 0, TestFixtures.benchPress, listOf(10, 8), powerLoss = power),
            )
            val first = startFirstSet(harness)
            assertEquals(10, assertNotNull(first.targetPlan).nominalReps)

            completeActiveSetIntoRest(harness)
            assertEquals(8, harness.dwsm.powerLossRuntimeSettings.value.savedNominalReps)

            val second = finishRest(harness, first)
            assertEquals(0, harness.coordinator._currentExerciseIndex.value)
            assertEquals(1, harness.coordinator._currentSetIndex.value)
            val plan = assertNotNull(second.targetPlan)
            assertEquals(TargetMode.POWER, plan.targetMode)
            assertEquals(20, plan.maxWorkingReps)
            assertEquals(8, plan.nominalReps, "the saved nominal is this set's rep target")
            assertEquals(23, harness.fakeBleRepo.programCommands.last().repsByte)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `a set started without republishing still runs its own exercise target`() = runTest {
        val harness = DWSMTestHarness(this, powerLossControlSource = SyntheticPowerControlSource())
        try {
            loadRoutine(
                harness,
                entry("re-power", 0, TestFixtures.benchPress, listOf(10), powerLoss = power),
            )
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            advanceUntilIdle()
            harness.dwsm.enterSetReady(0, 0)
            advanceUntilIdle()
            // A stale seam (for example a previous exercise's REP settings) is replaced at start.
            harness.coordinator.updatePowerLossSettings(PowerLossRuntimeSettings())
            harness.activeSessionEngine.startWorkout(skipCountdown = true)
            advanceUntilIdle()

            val lease = harness.activeSessionEngine.currentExecutionLeaseForTest()
            assertEquals(TargetMode.POWER, assertNotNull(lease.targetPlan).targetMode)
            assertEquals(TargetMode.POWER, harness.dwsm.powerLossRuntimeSettings.value.targetMode)
            assertEquals(10, harness.dwsm.powerLossRuntimeSettings.value.savedNominalReps)
        } finally {
            harness.cleanup()
        }
    }
}
