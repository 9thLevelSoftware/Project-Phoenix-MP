package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.testutil.DWSMTestHarness
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/**
 * The monitor collector appends every metric while the state is Active. The metric buffer
 * must therefore be cleared before Active is published, never after: a later clear discarded
 * the set's first samples, and on a busy multithreaded dispatcher a whole first rep, whose
 * biomechanics were then dropped ("no metrics for rep 1").
 */
class WorkoutStartMetricBufferTest {

    @Test
    fun `a metric collected the moment the set turns Active is kept`() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            advanceUntilIdle()
            harness.dwsm.updateWorkoutParameters(
                WorkoutParameters(
                    programMode = ProgramMode.OldSchool,
                    reps = 3,
                    warmupReps = 0,
                    weightPerCableKg = 25f,
                ),
            )
            advanceUntilIdle()

            val firstSample = WorkoutMetric(
                timestamp = 42L,
                loadA = 25f,
                loadB = 25f,
                positionA = 120f,
                positionB = 120f,
            )
            var delivered = false
            // Unconfined: this runs inline when the engine publishes Active, before the start
            // path continues, which is the window a late clear used to wipe.
            backgroundScope.launch(Dispatchers.Unconfined) {
                harness.coordinator.workoutState.collect { state ->
                    if (state is WorkoutState.Active && !delivered) {
                        delivered = true
                        harness.activeSessionEngine.handleMonitorMetric(firstSample)
                    }
                }
            }

            harness.dwsm.startWorkout(skipCountdown = true)
            advanceUntilIdle()

            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
            assertTrue(delivered, "the collector saw the set turn Active")
            assertTrue(
                harness.coordinator.collectedMetrics.snapshot().any { it.timestamp == firstSample.timestamp },
                "the first sample collected while Active survives the rest of the start path",
            )
        } finally {
            harness.cleanup()
        }
    }
}
