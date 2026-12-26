package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.AppliedRoutineModifier
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.RoutineLaunchOrigin
import com.devil.phoenixproject.domain.model.RoutineModifierType
import com.devil.phoenixproject.domain.model.ScalingBasis
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.WorkoutStateFixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class UnavailableRoutineLaunchTest {
    @Test
    fun overviewUnexpectedFailureIsRetryableAndNotWeightOrBleError() = runTest {
        val h = DWSMTestHarness(this)
        try {
            advanceUntilIdle()
            val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 1)
            val original = h.routineFlowManager.lifecycleDelegate
            h.routineFlowManager.lifecycleDelegate = object : RoutineFlowManager.WorkoutLifecycleDelegate by original {
                override fun mutateConfigurationInputsIf(candidateStillCurrent: () -> Boolean, block: () -> Unit): Boolean {
                    throw IllegalStateException("test failure")
                }
            }
            assertFalse(h.routineFlowManager.enterRoutineOverviewAsync(routine))
            assertNull(h.coordinator.routineWeightFailure.value)
            assertTrue(h.coordinator.routineOverviewFailure.value)
            h.routineFlowManager.lifecycleDelegate = original
            assertTrue(h.routineFlowManager.enterRoutineOverviewAsync(routine))
            assertFalse(h.coordinator.routineOverviewFailure.value)
        } finally { h.cleanup() }
    }

    @Test
    fun cycleResumeReportsUnavailableWeightsForThisRequest() = runTest {
        val h = DWSMTestHarness(this)
        try {
            advanceUntilIdle()
            val original = WorkoutStateFixtures.createTestRoutine(exerciseCount = 1)
            val bad = original.exercises.single().copy(usePercentOfPR = true, scalingBasis = ScalingBasis.ESTIMATED_1RM)
            val routine = original.copy(exercises = listOf(bad))
            assertFailsWith<RoutineFlowManager.RecoveryWeightsUnavailableException> {
                h.dwsm.loadRoutineFromCycleForResumeAsync(routine, "cycle", 1) { true }
            }
            assertNotNull(h.coordinator.routineWeightFailure.value)
        } finally { h.cleanup() }
    }

    @Test
    fun overviewCancellationPropagates() = runTest {
        val h = DWSMTestHarness(this)
        try {
            advanceUntilIdle()
            val original = h.routineFlowManager.lifecycleDelegate
            h.routineFlowManager.lifecycleDelegate = object : RoutineFlowManager.WorkoutLifecycleDelegate by original {
                override fun mutateConfigurationInputsIf(candidateStillCurrent: () -> Boolean, block: () -> Unit): Boolean {
                    throw kotlinx.coroutines.CancellationException("cancel")
                }
            }
            assertFailsWith<kotlinx.coroutines.CancellationException> {
                h.routineFlowManager.enterRoutineOverviewAsync(WorkoutStateFixtures.createTestRoutine(exerciseCount = 1))
            }
        } finally { h.cleanup() }
    }
    @Test
    fun identicalOverviewSupersededBeforePublicationReturnsFalse() = runTest {
        val h = DWSMTestHarness(this)
        try {
            advanceUntilIdle()
            val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 1)
            assertTrue(h.routineFlowManager.enterRoutineOverviewAsync(routine))
            val original = h.routineFlowManager.lifecycleDelegate
            var intercepted = false
            h.routineFlowManager.lifecycleDelegate = object : RoutineFlowManager.WorkoutLifecycleDelegate by original {
                override fun mutateConfigurationInputsIf(candidateStillCurrent: () -> Boolean, block: () -> Unit): Boolean {
                    if (!intercepted) {
                        intercepted = true
                        h.routineFlowManager.enterRoutineOverview(routine)
                    }
                    return original.mutateConfigurationInputsIf(candidateStillCurrent, block)
                }
            }
            assertFalse(h.routineFlowManager.enterRoutineOverviewAsync(routine))
            assertTrue(intercepted)
            runCurrent()
            assertIs<RoutineFlowState.Overview>(h.coordinator.routineFlowState.value)
        } finally { h.cleanup() }
    }

    @Test
    fun unavailableWeightBlocksLoadOverviewAndRecovery() = runTest {
        val h = DWSMTestHarness(this)
        try {
            advanceUntilIdle()
            val original = WorkoutStateFixtures.createTestRoutine()
            val bad = original.exercises.first().copy(
                usePercentOfPR = true, scalingBasis = ScalingBasis.ESTIMATED_1RM,
                weightPerCableKg = 42f,
            )
            val routine = original.copy(exercises = listOf(bad))
            val errors = mutableListOf<String>()
            val collector = launch { h.coordinator.bleErrorEvents.collect { errors.add(it) } }
            runCurrent()
            assertFalse(h.routineFlowManager.loadRoutineAsync(routine))
            assertNull(h.coordinator.loadedRoutine.value)
            val failure = assertNotNull(h.coordinator.routineWeightFailure.value)
            assertEquals(routine.id, failure.routineId)
            assertEquals(bad.exercise.name, failure.exerciseName)
            assertEquals(ScalingBasis.ESTIMATED_1RM, failure.basis)
            assertTrue(failure.reason.isNotBlank())
            runCurrent()
            assertTrue(errors.isEmpty(), "weight failure must not be reported as a BLE error")
            h.dwsm.loadRoutine(routine)
            runCurrent()
            assertNull(h.coordinator.loadedRoutine.value)
            h.dwsm.enterRoutineOverview(routine)
            runCurrent()
            assertIs<RoutineFlowState.NotInRoutine>(h.coordinator.routineFlowState.value)
            assertFailsWith<RoutineFlowManager.RecoveryWeightsUnavailableException> {
                h.routineFlowManager.prepareRoutineForRecovery(routine, 0, 0, RoutineLaunchOrigin.DAILY_ROUTINES, null, null)
            }
            collector.cancel()
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun failedNormalAndModifiedOverviewCanRetryAfterChangingToManualWeight() = runTest {
        for (modified in listOf(false, true)) {
            val h = DWSMTestHarness(this)
            try {
                advanceUntilIdle()
                val original = WorkoutStateFixtures.createTestRoutine(exerciseCount = 1)
                val exercise = original.exercises.single().copy(
                    usePercentOfPR = true, scalingBasis = ScalingBasis.ESTIMATED_1RM,
                    weightPerCableKg = 42f,
                )
                val routine = original.copy(exercises = listOf(exercise))
                val modifier = if (modified) AppliedRoutineModifier(RoutineModifierType.ACTIVE_RECOVERY, 50) else null
                assertFalse(h.routineFlowManager.enterRoutineOverviewAsync(routine, modifier))
                assertIs<RoutineFlowState.NotInRoutine>(h.coordinator.routineFlowState.value)
                assertEquals(routine.id, assertNotNull(h.coordinator.routineWeightFailure.value).routineId)
                val manual = routine.copy(exercises = listOf(exercise.copy(usePercentOfPR = false)))
                assertTrue(h.routineFlowManager.enterRoutineOverviewAsync(manual, modifier))
                val overview = assertIs<RoutineFlowState.Overview>(h.coordinator.routineFlowState.value)
                assertEquals(routine.id, overview.routine.id)
                assertNull(h.coordinator.routineWeightFailure.value)
            } finally {
                h.cleanup()
            }
        }
    }
}
