package com.devil.phoenixproject.domain.model

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** The profile is part of identity, as are the two distinct ID namespaces. */
sealed interface WorkoutExportKey {
    val profileId: String
    data class RoutineExecution(override val profileId: String, val id: String) : WorkoutExportKey
    data class StandaloneSession(override val profileId: String, val id: String) : WorkoutExportKey
}

internal fun WorkoutSession.exportKey(): WorkoutExportKey = routineSessionId?.let {
    WorkoutExportKey.RoutineExecution(profileId, it)
} ?: WorkoutExportKey.StandaloneSession(profileId, id)

// Material encodes a calendar date as UTC midnight, regardless of the request zone.
internal fun workoutExportPickerDate(token: Long): LocalDate =
    Instant.fromEpochMilliseconds(token).toLocalDateTime(TimeZone.UTC).date

internal fun LocalDate.toWorkoutExportPickerToken(): Long = atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()

data class WorkoutExportGroup(
    val key: WorkoutExportKey,
    val startTimestamp: Long,
    val rows: List<WorkoutSession>,
)

data class WorkoutExportSelection(
    val groups: List<WorkoutExportGroup>,
    val rows: List<WorkoutSession>,
)

sealed interface WorkoutExportDateResult {
    data object MissingDates : WorkoutExportDateResult
    data object ReversedDates : WorkoutExportDateResult
    data class Selected(val selection: WorkoutExportSelection) : WorkoutExportDateResult
}

/**
 * Snapshot of live rows returned by getAllSessions(profileId). The repository is responsible
 * for excluding tombstones; WorkoutSession does not carry deletion state. Rebuild this index
 * from a fresh repository read for confirmation, and separately validate request ownership.
 * The supplied zone must be captured when the selection request opens.
 */
class WorkoutExportIndex(
    val profileId: String,
    val zone: TimeZone,
    liveRows: List<WorkoutSession>,
) {
    private val rows = liveRows.filter { it.profileId == profileId }

    val groups: List<WorkoutExportGroup> = rows.groupBy(WorkoutSession::exportKey).map { (key, members) ->
        WorkoutExportGroup(key, members.minOf { it.timestamp }, members)
    }.sortedByDescending { it.startTimestamp }

    private val groupsByKey = groups.associateBy { it.key }

    private fun selection(selected: List<WorkoutExportGroup>): WorkoutExportSelection {
        val keys = selected.mapTo(mutableSetOf()) { it.key }
        return WorkoutExportSelection(selected, rows.filter { it.exportKey() in keys })
    }

    fun selectOne(key: WorkoutExportKey): WorkoutExportSelection {
        val group = groupsByKey[key]
        return WorkoutExportSelection(listOfNotNull(group), group?.rows.orEmpty())
    }

    /** Dates are calendar dates, never UTC picker-token instants. */
    fun selectDates(from: LocalDate?, through: LocalDate?): WorkoutExportDateResult {
        if (from == null || through == null) return WorkoutExportDateResult.MissingDates
        if (from > through) return WorkoutExportDateResult.ReversedDates
        val start = from.atStartOfDayIn(zone).toEpochMilliseconds()
        val end = through.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone).toEpochMilliseconds()
        return WorkoutExportDateResult.Selected(selection(groups.filter { it.startTimestamp >= start && it.startTimestamp < end }))
    }
}
