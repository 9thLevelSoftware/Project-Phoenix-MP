package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.maintenance.CompactionResult
import com.devil.phoenixproject.data.maintenance.VacuumOutcome

internal enum class CleanupResultKind { STOPPED, WORKOUT_ABORTED, CLEAN, COMPLETED }

internal fun CompactionResult.presentationKind(): CleanupResultKind = when {
    abortedActiveWorkout -> CleanupResultKind.WORKOUT_ABORTED
    stoppedAfterSet -> CleanupResultKind.STOPPED
    rowsDeleted == 0 && vacuum !is VacuumOutcome.Ran -> CleanupResultKind.CLEAN
    else -> CleanupResultKind.COMPLETED
}
