package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.testutil.DWSMTestHarness
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlin.test.assertNotNull

internal suspend fun DWSMTestHarness.finishHeldRoutine() {
    val held = assertNotNull(dwsm.finalRestDecision.value)
    kotlin.test.assertEquals(FinalRestPhase.HELD, held.phase)
    kotlin.test.assertTrue(dwsm.continueFinalRest(held))
}

internal suspend fun DWSMTestHarness.acceptFinalExercise(row: RoutineExercise): Boolean {
    val held = dwsm.finalRestDecision.value ?: return false
    if (!dwsm.beginFinalRestEdit(held)) return false
    return dwsm.confirmFinalRestEdit(assertNotNull(dwsm.finalRestDecision.value), row)
}

internal suspend fun DWSMTestHarness.completeIntoFinalRest() {
    coordinator._repCount.value = RepCount(warmupReps = 0, workingReps = 8, totalReps = 8, isWarmupComplete = true)
    activeSessionEngine.handleSetCompletion(activeSessionEngine.currentExecutionLeaseForTest(), SetEndReason.TARGET_REPS_REACHED)
    testScope.advanceTimeBy(1_000)
    testScope.runCurrent()
    (coordinator.workoutState.value as? WorkoutState.BodyweightRepEntry)?.let { entry ->
        dwsm.confirmBodyweightSetResult(8, entry.selectedVariant)
        testScope.runCurrent()
    }
    dwsm.proceedFromSummary()
    testScope.runCurrent()
    assertNotNull(dwsm.finalRestDecision.value)
}

internal suspend fun DWSMTestHarness.enterFinalRest(routine: Routine, exerciseIndex: Int, setIndex: Int) {
    fakeBleRepo.simulateConnect("Vee_Test")
    setActiveSummaryCountdownSeconds(0)
    routine.exercises.forEach { fakeExerciseRepo.addExercise(it.exercise) }
    dwsm.loadRoutine(routine)
    testScope.runCurrent()
    dwsm.enterSetReady(exerciseIndex, setIndex)
    dwsm.startWorkout(skipCountdown = true)
    testScope.advanceTimeBy(1_000)
    testScope.runCurrent()
    completeIntoFinalRest()
}
