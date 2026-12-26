package com.devil.phoenixproject.domain.analytics

import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.model.effectiveTotalVolumeKg
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime

enum class TotalVolumePeriod { WEEK, MONTH, YEAR }

data class TotalVolumeBucket(val startDate: LocalDate, val endDate: LocalDate, val volumeKg: Double, val workoutCount: Int)
data class TotalVolumeSeries(val startDate: LocalDate, val endDate: LocalDate, val buckets: List<TotalVolumeBucket>, val workoutCount: Int, val totalVolumeKg: Double)

/** Aggregates a replacement snapshot in local calendar time; never rounds or converts units. */
suspend fun buildTotalVolumeSeries(sessions: List<WorkoutSession>, period: TotalVolumePeriod, reference: Instant, zone: TimeZone): TotalVolumeSeries {
    val context = currentCoroutineContext()
    val today = reference.toLocalDateTime(zone).date
    val start = when (period) {
        TotalVolumePeriod.WEEK -> today.minus(6, DateTimeUnit.DAY)
        TotalVolumePeriod.MONTH -> LocalDate(today.year, today.monthNumber, 1)
        TotalVolumePeriod.YEAR -> LocalDate(today.year, 1, 1)
    }
    val starts = mutableListOf<LocalDate>()
    val ends = mutableListOf<LocalDate>()
    val dateToBucket = mutableMapOf<LocalDate, Int>()
    var date = start
    while (date <= today) {
        val newBucket = starts.isEmpty() || when (period) {
            TotalVolumePeriod.WEEK -> true
            TotalVolumePeriod.MONTH -> date.dayOfWeek.name == "MONDAY"
            TotalVolumePeriod.YEAR -> date.dayOfMonth == 1
        }
        if (newBucket) { starts.add(date); ends.add(date) } else ends[ends.lastIndex] = date
        dateToBucket[date] = starts.lastIndex
        date = date.plus(1, DateTimeUnit.DAY)
    }
    val volumes = DoubleArray(starts.size)
    val counts = IntArray(starts.size)
    val seen = mutableSetOf<String>()
    val startMillis = start.atStartOfDayIn(zone).toEpochMilliseconds()
    val endMillis = reference.toEpochMilliseconds()
    val iterator = sessions.iterator()
    while (iterator.hasNext()) {
        context.ensureActive()
        val session = iterator.next()
        if (!seen.add(session.id) || session.timestamp < startMillis || session.timestamp > endMillis) continue
        val localDate = Instant.fromEpochMilliseconds(session.timestamp).toLocalDateTime(zone).date
        val index = dateToBucket[localDate] ?: continue
        volumes[index] += session.effectiveTotalVolumeKg().toDouble()
        counts[index]++
    }
    val buckets = starts.indices.map { TotalVolumeBucket(starts[it], ends[it], volumes[it], counts[it]) }
    return TotalVolumeSeries(start, today, buckets, counts.sum(), volumes.sum())
}
