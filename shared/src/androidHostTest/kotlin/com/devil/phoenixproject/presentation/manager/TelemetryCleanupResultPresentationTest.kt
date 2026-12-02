package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.maintenance.CompactionResult
import com.devil.phoenixproject.data.maintenance.VacuumOutcome
import com.devil.phoenixproject.data.maintenance.VacuumSkipReason
import kotlin.test.Test
import kotlin.test.assertEquals

class TelemetryCleanupResultPresentationTest {
    private fun result(rows: Int = 0, stopped: Boolean = false, workout: Boolean = false) =
        CompactionResult(if (rows > 0) 1 else 0, rows, stopped, workout, null, null,
            VacuumOutcome.Skipped(VacuumSkipReason.NOT_REQUESTED))

    @Test fun earlyStopIsInterrupted() {
        assertEquals(CleanupResultKind.STOPPED, result(stopped = true).presentationKind())
    }
    @Test fun partialStopIsInterrupted() {
        assertEquals(CleanupResultKind.STOPPED, result(rows = 4, stopped = true).presentationKind())
    }
    @Test fun workoutAbortIsInterrupted() {
        assertEquals(CleanupResultKind.WORKOUT_ABORTED, result(workout = true).presentationKind())
    }
    @Test fun completedNoopIsClean() {
        assertEquals(CleanupResultKind.CLEAN, result().presentationKind())
    }
}
