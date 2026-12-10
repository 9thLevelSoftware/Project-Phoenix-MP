package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.AppliedRoutineModifier
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.RoutineModifierType
import com.devil.phoenixproject.domain.model.RoutineLaunchOrigin
import com.devil.phoenixproject.domain.model.ScalingBasis
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.WorkoutStateFixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class RoutineReplacementSnapshotTest {
    @Test
    fun delayedReplacementCannotOverrideNewConfigurationOrClearSnapshot() = runTest {
        for (entry in 0..3) for (justLift in listOf(false, true)) {
            val h = DWSMTestHarness(this)
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            try {
                h.fakeBleRepo.simulateConnect("Vee_Test")
                val original = WorkoutStateFixtures.createTestRoutine(exerciseCount = 1, setsPerExercise = 2)
                original.exercises.forEach { h.fakeExerciseRepo.addExercise(it.exercise) }
                h.dwsm.loadRoutine(original)
                advanceUntilIdle()
                h.dwsm.enterSetReady(0, 0)
                h.dwsm.startWorkout(skipCountdown = true)
                advanceUntilIdle()
                h.coordinator._repCount.value = RepCount(warmupReps = 0, workingReps = 6, totalReps = 6, isWarmupComplete = true)
                h.activeSessionEngine.handleSetCompletion(h.activeSessionEngine.currentExecutionLeaseForTest(), SetEndReason.STALL_FAILURE)
                advanceTimeBy(11_000)
                runCurrent()
                val snapshot = assertNotNull(h.activeSessionEngine.activeRuntimeDocumentForTest())
                h.fakePRRepo.beforeGetBestWeightPRReturn = { _, _, _, _ -> entered.complete(Unit); release.await() }
                val candidate = original.copy(id = "delayed", exercises = listOf(original.exercises.first().copy(usePercentOfPR = true)))
                val asyncJob = if (entry == 1) async { h.routineFlowManager.loadRoutineAsync(candidate) } else null
                when (entry) {
                    0 -> h.dwsm.loadRoutine(candidate)
                    2 -> h.dwsm.enterRoutineOverview(candidate)
                    3 -> h.dwsm.enterRoutineOverview(candidate, AppliedRoutineModifier(RoutineModifierType.ACTIVE_RECOVERY, 50))
                }
                runCurrent()
                entered.await()
                if (justLift) h.activeSessionEngine.prepareForJustLift()
                else h.activeSessionEngine.updateWorkoutParameters(h.coordinator._workoutParameters.value.copy(weightPerCableKg = 37f))
                runCurrent()
                val params = h.coordinator._workoutParameters.value
                val flow = h.coordinator._routineFlowState.value
                val loaded = h.coordinator._loadedRoutine.value
                val persisted = h.fakeActiveWorkoutRuntimeRepository.committedDocument(snapshot.profileId, snapshot.routineSessionId)
                release.complete(Unit)
                runCurrent()
                asyncJob?.let { assertFalse(it.await()) }
                assertEquals(params, h.coordinator._workoutParameters.value, "params entry=$entry justLift=$justLift")
                assertEquals(flow, h.coordinator._routineFlowState.value, "flow entry=$entry justLift=$justLift")
                assertEquals(loaded, h.coordinator._loadedRoutine.value, "routine entry=$entry justLift=$justLift")
                assertEquals(persisted, h.fakeActiveWorkoutRuntimeRepository.committedDocument(snapshot.profileId, snapshot.routineSessionId), "snapshot entry=$entry justLift=$justLift")
            } finally { release.complete(Unit); h.cleanup() }
        }
    }

    @Test
    fun cancelledReplacementPreservesOverviewAndOrigin() = runTest {
        val h = DWSMTestHarness(this)
        try {
            val original = WorkoutStateFixtures.createTestRoutine()
            h.dwsm.enterRoutineOverview(original)
            advanceUntilIdle()
            h.coordinator.routineLaunchOrigin = RoutineLaunchOrigin.TRAINING_CYCLES
            val overview = h.coordinator._routineFlowState.value
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            h.fakePRRepo.beforeGetBestWeightPRReturn = { _, _, _, _ ->
                entered.complete(Unit)
                release.await()
            }
            val candidate = original.copy(exercises = listOf(original.exercises.first().copy(usePercentOfPR = true)))
            val job = async { h.routineFlowManager.loadRoutineAsync(candidate) }
            runCurrent()
            entered.await()
            job.cancelAndJoin()
            assertEquals(overview, h.coordinator._routineFlowState.value)
            assertEquals(RoutineLaunchOrigin.TRAINING_CYCLES, h.coordinator.routineLaunchOrigin)
        } finally { h.cleanup() }
    }

    @Test
    fun unavailableCycleReplacementKeepsOverviewAndCycleContext() = runTest {
        for (async in listOf(false, true)) {
            val h = DWSMTestHarness(this)
            try {
                val original = WorkoutStateFixtures.createTestRoutine()
                h.dwsm.enterRoutineOverview(original)
                advanceUntilIdle()
                val overview = h.coordinator._routineFlowState.value
                h.coordinator.routineLaunchOrigin = RoutineLaunchOrigin.TRAINING_CYCLES
                h.coordinator.activeCycleId = "old-cycle"
                h.coordinator.activeCycleDayNumber = 3
                val bad = original.copy(id = "bad-cycle", exercises = listOf(original.exercises.first().copy(usePercentOfPR = true, scalingBasis = ScalingBasis.ESTIMATED_1RM)))
                h.coordinator._routines.value = listOf(bad)
                if (async) {
                    assertFalse(h.activeSessionEngine.loadRoutineFromCycleAsync(bad.id, "new-cycle", 5))
                } else {
                    h.activeSessionEngine.loadRoutineFromCycle(bad.id, "new-cycle", 5)
                    runCurrent()
                }
                assertEquals(overview, h.coordinator._routineFlowState.value)
                assertEquals(RoutineLaunchOrigin.TRAINING_CYCLES, h.coordinator.routineLaunchOrigin)
                assertEquals("old-cycle", h.coordinator.activeCycleId)
                assertEquals(3, h.coordinator.activeCycleDayNumber)
            } finally { h.cleanup() }
        }
    }

    @Test
    fun failedOverviewRequestsReleasePendingReplacement() = runTest {
        for (failure in 0..2) for (modified in listOf(false, true)) {
            val h = DWSMTestHarness(this)
            try {
                val original = WorkoutStateFixtures.createTestRoutine()
                h.dwsm.enterRoutineOverview(original)
                advanceUntilIdle()
                val overview = h.coordinator._routineFlowState.value
                if (failure != 0) h.fakePRRepo.beforeGetBestWeightPRReturn = { _, _, _, _ ->
                    if (failure == 1) throw IllegalStateException("test failure")
                    else throw kotlinx.coroutines.CancellationException("test cancellation")
                }
                val bad = original.copy(exercises = listOf(original.exercises.first().copy(
                    usePercentOfPR = true,
                    scalingBasis = if (failure == 0) ScalingBasis.ESTIMATED_1RM else ScalingBasis.MAX_WEIGHT_PR,
                )))
                if (modified) h.dwsm.enterRoutineOverview(bad, AppliedRoutineModifier(RoutineModifierType.ACTIVE_RECOVERY, 50))
                else h.dwsm.enterRoutineOverview(bad)
                runCurrent()
                assertEquals(overview, h.coordinator._routineFlowState.value)
                assertFalse(h.routineFlowManager.hasCurrentRoutineReplacement(), "failure=$failure modified=$modified")
            } finally { h.cleanup() }
        }
    }

    @Test
    fun oldOverviewCompletionCannotClearNewPendingReplacement() = runTest {
        val h = DWSMTestHarness(this)
        val first = CompletableDeferred<Unit>()
        val second = CompletableDeferred<Unit>()
        var calls = 0
        try {
            val original = WorkoutStateFixtures.createTestRoutine()
            h.dwsm.enterRoutineOverview(original)
            advanceUntilIdle()
            h.fakePRRepo.beforeGetBestWeightPRReturn = { _, _, _, _ ->
                if (++calls == 1) first.await() else second.await()
            }
            val candidate = original.copy(exercises = listOf(original.exercises.first().copy(usePercentOfPR = true)))
            h.dwsm.enterRoutineOverview(candidate)
            runCurrent()
            h.dwsm.enterRoutineOverview(candidate)
            runCurrent()
            kotlin.test.assertEquals(2, calls)
            first.complete(Unit)
            runCurrent()
            kotlin.test.assertTrue(h.routineFlowManager.hasCurrentRoutineReplacement())
            second.complete(Unit)
            runCurrent()
            assertFalse(h.routineFlowManager.hasCurrentRoutineReplacement())
        } finally { first.complete(Unit); second.complete(Unit); h.cleanup() }
    }

    @Test
    fun unavailableReplacementPreservesOverviewAndCycleOrigin() = runTest {
        for (entry in 0..3) {
            val h = DWSMTestHarness(this)
            try {
                val original = WorkoutStateFixtures.createTestRoutine()
                h.dwsm.enterRoutineOverview(original)
                advanceUntilIdle()
                h.coordinator.routineLaunchOrigin = RoutineLaunchOrigin.TRAINING_CYCLES
                h.coordinator.activeCycleId = "old-cycle"
                h.coordinator.activeCycleDayNumber = 3
                val overview = h.coordinator._routineFlowState.value
                val bad = original.copy(exercises = listOf(original.exercises.first().copy(usePercentOfPR = true, scalingBasis = ScalingBasis.ESTIMATED_1RM)))
                when (entry) {
                    0 -> h.dwsm.loadRoutine(bad)
                    1 -> assertFalse(h.routineFlowManager.loadRoutineAsync(bad))
                    2 -> h.dwsm.enterRoutineOverview(bad)
                    3 -> h.dwsm.enterRoutineOverview(bad, AppliedRoutineModifier(RoutineModifierType.ACTIVE_RECOVERY, 50))
                }
                runCurrent()
                assertEquals(overview, h.coordinator._routineFlowState.value, "overview entry $entry")
                assertEquals(RoutineLaunchOrigin.TRAINING_CYCLES, h.coordinator.routineLaunchOrigin, "origin entry $entry")
                assertEquals("old-cycle", h.coordinator.activeCycleId)
                assertEquals(3, h.coordinator.activeCycleDayNumber)
            } finally { h.cleanup() }
        }
    }
    @Test
    fun unavailableReplacementPreservesActiveSnapshotForEveryEntryPoint() = runTest {
        for (entry in 0..3) {
            val h = DWSMTestHarness(this)
            try {
                h.fakeBleRepo.simulateConnect("Vee_Test")
                val original = WorkoutStateFixtures.createTestRoutine(exerciseCount = 1, setsPerExercise = 2)
                original.exercises.forEach { h.fakeExerciseRepo.addExercise(it.exercise) }
                h.dwsm.loadRoutine(original)
                advanceUntilIdle()
                h.dwsm.enterSetReady(0, 0)
                h.dwsm.startWorkout(skipCountdown = true)
                advanceUntilIdle()
                h.coordinator._repCount.value = RepCount(warmupReps = 0, workingReps = 6, totalReps = 6, isWarmupComplete = true)
                h.activeSessionEngine.handleSetCompletion(h.activeSessionEngine.currentExecutionLeaseForTest(), SetEndReason.STALL_FAILURE)
                advanceTimeBy(11_000)
                runCurrent()
                val snapshot = assertNotNull(h.activeSessionEngine.activeRuntimeDocumentForTest())
                val bad = original.copy(exercises = listOf(original.exercises.first().copy(usePercentOfPR = true, scalingBasis = ScalingBasis.ESTIMATED_1RM)))
                when (entry) {
                    0 -> h.dwsm.loadRoutine(bad)
                    1 -> assertFalse(h.routineFlowManager.loadRoutineAsync(bad))
                    2 -> h.dwsm.enterRoutineOverview(bad)
                    3 -> h.dwsm.enterRoutineOverview(bad, AppliedRoutineModifier(RoutineModifierType.ACTIVE_RECOVERY, 50))
                }
                runCurrent()
                assertEquals(snapshot, h.fakeActiveWorkoutRuntimeRepository.committedDocument(snapshot.profileId, snapshot.routineSessionId), "entry $entry")
                when (entry) {
                    0 -> h.dwsm.loadRoutine(original)
                    1 -> kotlin.test.assertTrue(h.routineFlowManager.loadRoutineAsync(original))
                    2 -> h.dwsm.enterRoutineOverview(original)
                    3 -> h.dwsm.enterRoutineOverview(original, AppliedRoutineModifier(RoutineModifierType.ACTIVE_RECOVERY, 50))
                }
                runCurrent()
                kotlin.test.assertNull(h.fakeActiveWorkoutRuntimeRepository.committedDocument(snapshot.profileId, snapshot.routineSessionId), "successful entry $entry cleans old snapshot")
            } finally { h.cleanup() }
        }
    }
}
