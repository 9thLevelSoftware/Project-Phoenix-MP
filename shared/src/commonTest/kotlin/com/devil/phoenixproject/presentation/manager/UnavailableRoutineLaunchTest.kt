package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.RoutineLaunchOrigin
import com.devil.phoenixproject.domain.model.ScalingBasis
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.WorkoutStateFixtures
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class UnavailableRoutineLaunchTest {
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
            h.dwsm.loadRoutine(routine)
            runCurrent()
            assertNull(h.coordinator.loadedRoutine.value)
            h.dwsm.enterRoutineOverview(routine)
            runCurrent()
            assertIs<RoutineFlowState.NotInRoutine>(h.coordinator.routineFlowState.value)
            kotlin.test.assertFailsWith<RoutineFlowManager.RecoveryWeightsUnavailableException> {
                h.routineFlowManager.prepareRoutineForRecovery(routine, 0, 0, RoutineLaunchOrigin.DAILY_ROUTINES, null, null)
            }
            runCurrent()
            assertTrue(errors.any { it.contains("manual weight") })
            collector.cancel()
        } finally {
            h.cleanup()
        }
    }
}
