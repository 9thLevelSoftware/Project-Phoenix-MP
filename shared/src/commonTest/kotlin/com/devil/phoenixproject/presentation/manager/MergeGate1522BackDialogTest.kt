package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.*
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.WorkoutStateFixtures
import kotlin.test.*
import kotlinx.coroutines.test.*

/** The three actions ActiveWorkoutScreen's Back dialog runs while the final rest is held. */
internal class MergeGate1522BackDialogTest {
    private fun atFinalRest(upNext: Boolean, enabled: Boolean = true, body: suspend TestScope.(DWSMTestHarness) -> Unit) = runTest {
        val h = DWSMTestHarness(this, finalRestAddExerciseEnabled = enabled)
        try {
            val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 1, setsPerExercise = 1, weightKg = 25f)
            h.enterFinalRest(routine, 0, 0)
            if (upNext) assertTrue(h.acceptFinalExercise(routine.exercises.last().copy(setReps = listOf(8, 6, 4))))
            body(h)
        } finally { h.cleanup() }
    }

    private suspend fun TestScope.settle() { advanceTimeBy(5_000); runCurrent() }

    @Test fun backEndWorkoutEndsHeldRest() = atFinalRest(false) { h ->
        h.dwsm.stopWorkout(exitingWorkout = true); settle()
        assertFalse(h.coordinator.workoutState.value is WorkoutState.Resting, "still ${h.coordinator.workoutState.value}")
    }

    @Test fun backEndWorkoutEndsUpNextRest() = atFinalRest(true) { h ->
        h.dwsm.stopWorkout(exitingWorkout = true); settle()
        assertFalse(h.coordinator.workoutState.value is WorkoutState.Resting, "still ${h.coordinator.workoutState.value}")
    }

    private suspend fun TestScope.assertStartable(h: DWSMTestHarness) {
        val flow = h.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.SetReady>(flow)
        h.dwsm.startSetFromReady(); settle()
        assertFalse(h.coordinator.workoutState.value is WorkoutState.Idle,
            "START did nothing: decision=${h.dwsm.finalRestDecision.value} flow=$flow")
    }

    // The terminal held rest has no set left to stop: Stop Set is not offered there and the engine ignores it.
    @Test fun backStopSetAtTerminalHeldRestIsIgnored() = atFinalRest(false) { h ->
        val held = assertNotNull(h.dwsm.finalRestDecision.value)
        h.dwsm.stopAndReturnToSetReady(); settle()
        assertIs<WorkoutState.Resting>(h.coordinator.workoutState.value)
        assertEquals(held, h.dwsm.finalRestDecision.value)
    }

    @Test fun backSkipExerciseAtUpNextThenStartRunsTheAddedSet() = atFinalRest(true) { h ->
        h.dwsm.stopAndSkipCurrentExercise(); settle(); assertStartable(h)
    }

    // ----- controls: the same dialog actions at an ordinary between-set rest -----
    private fun atOrdinaryRest(terminal: Boolean = false, body: suspend TestScope.(DWSMTestHarness) -> Unit) = runTest {
        val h = DWSMTestHarness(this, finalRestAddExerciseEnabled = !terminal)
        try {
            val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = if (terminal) 1 else 2, setsPerExercise = if (terminal) 1 else 2, weightKg = 25f)
            h.fakeBleRepo.simulateConnect("Vee_Test")
            h.setActiveSummaryCountdownSeconds(5)
            routine.exercises.forEach { h.fakeExerciseRepo.addExercise(it.exercise) }
            h.dwsm.loadRoutine(routine); runCurrent()
            h.dwsm.enterSetReady(0, 0)
            h.dwsm.startWorkout(skipCountdown = true); advanceTimeBy(1_000); runCurrent()
            h.coordinator._repCount.value = RepCount(warmupReps = 0, workingReps = 8, totalReps = 8, isWarmupComplete = true)
            h.activeSessionEngine.handleSetCompletion(h.activeSessionEngine.currentExecutionLeaseForTest(), SetEndReason.TARGET_REPS_REACHED)
            advanceTimeBy(1_000); runCurrent()
            h.dwsm.proceedFromSummary(); runCurrent()
            assertIs<WorkoutState.Resting>(h.coordinator.workoutState.value)
            assertNull(h.dwsm.finalRestDecision.value)
            body(h)
        } finally { h.cleanup() }
    }

    @Test fun controlEndWorkoutAtOrdinaryRest() = atOrdinaryRest { h ->
        h.dwsm.stopWorkout(exitingWorkout = true); settle()
        assertFalse(h.coordinator.workoutState.value is WorkoutState.Resting)
    }

    @Test fun controlStopSetAtOrdinaryRest() = atOrdinaryRest { h ->
        h.dwsm.stopAndReturnToSetReady(); settle(); assertStartable(h)
    }

    @Test fun controlSkipExerciseAtOrdinaryRest() = atOrdinaryRest { h ->
        h.dwsm.stopAndSkipCurrentExercise(); settle(); assertStartable(h)
    }

    @Test fun controlEndWorkoutAtFinalRestWithoutHold() = atOrdinaryRest(terminal = true) { h ->
        h.dwsm.stopWorkout(exitingWorkout = true); settle()
        assertFalse(h.coordinator.workoutState.value is WorkoutState.Resting)
    }

    @Test fun controlStopSetAtFinalRestWithoutHold() = atOrdinaryRest(terminal = true) { h ->
        h.dwsm.stopAndReturnToSetReady(); settle(); assertStartable(h)
    }

    @Test fun runWithNoSavedSetsDoesNotReportALostSave() = runTest {
        // Same answer production exportRoutine gives for a run without rows.
        val backup = object : com.devil.phoenixproject.util.DataBackupManager by com.devil.phoenixproject.testutil.FakeDataBackupManager() {
            override suspend fun exportRoutine(routineSessionId: String, profileId: String): Result<String> =
                Result.failure(IllegalArgumentException("No sessions found for routine: $routineSessionId"))
        }
        val h = DWSMTestHarness(this, dataBackupManager = backup, finalRestAddExerciseEnabled = true)
        try {
            h.fakePrefsManager.setAutoBackupEnabled(true)
            val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 1, setsPerExercise = 1, weightKg = 25f)
            h.fakeBleRepo.simulateConnect("Vee_Test")
            routine.exercises.forEach { h.fakeExerciseRepo.addExercise(it.exercise) }
            h.dwsm.loadRoutine(routine); runCurrent()
            h.dwsm.enterSetReady(0, 0)
            h.dwsm.startWorkout(skipCountdown = true); advanceTimeBy(1_000); runCurrent()
            h.dwsm.stopAndSkipCurrentExercise(); settle()
            assertIs<RoutineFlowState.Complete>(h.coordinator.routineFlowState.value)
            println("SAVED=" + h.fakeWorkoutRepo.getAllSessions("default"))
            assertNull(h.coordinator.workoutSaveFailureOffer.value, "false 'Workout data couldn't be saved' offer")
        } finally { h.cleanup() }
    }
}
