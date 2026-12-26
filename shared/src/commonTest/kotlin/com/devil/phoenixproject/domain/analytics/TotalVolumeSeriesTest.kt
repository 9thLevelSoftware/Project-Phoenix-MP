package com.devil.phoenixproject.domain.analytics

import com.devil.phoenixproject.domain.model.WorkoutSession
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

class TotalVolumeSeriesTest {
    @Test
    fun aggregationStopsWhenCoroutineIsCancelled() = kotlinx.coroutines.test.runTest {
        val job = kotlinx.coroutines.Job()
        var visited = 0
        val rows = object : AbstractList<WorkoutSession>() {
            override val size = 2
            override fun get(index: Int): WorkoutSession {
                visited++
                if (index == 0) job.cancel()
                return WorkoutSession(id = "$index", timestamp = 0, totalVolumeKg = 1f)
            }
        }
        kotlin.test.assertFailsWith<kotlinx.coroutines.CancellationException> {
            kotlinx.coroutines.withContext(job) {
                buildTotalVolumeSeries(rows, TotalVolumePeriod.YEAR, Instant.fromEpochMilliseconds(0), TimeZone.UTC)
            }
        }
        assertEquals(1, visited)
    }

    @Test
    fun calendarBoundariesAndLegacyVolumes() = kotlinx.coroutines.test.runTest {
        val zone = TimeZone.of("America/New_York")
        val now = Instant.parse("2024-03-10T16:00:00Z")
        val rows = listOf(
            WorkoutSession(id = "before", timestamp = Instant.parse("2024-03-04T04:59:59Z").toEpochMilliseconds(), totalVolumeKg = 100f),
            WorkoutSession(id = "start", timestamp = Instant.parse("2024-03-04T05:00:00Z").toEpochMilliseconds(), weightPerCableKg = 2f, totalReps = 3, cableCount = 2),
            WorkoutSession(id = "same", timestamp = Instant.parse("2024-03-04T05:00:00Z").toEpochMilliseconds(), weightPerCableKg = 2f, totalReps = 3, cableCount = null),
            WorkoutSession(id = "zero", timestamp = Instant.parse("2024-03-10T16:00:00Z").toEpochMilliseconds(), totalVolumeKg = 0f, weightPerCableKg = 50f, totalReps = 3),
            WorkoutSession(id = "later", timestamp = Instant.parse("2024-03-10T16:00:01Z").toEpochMilliseconds(), totalVolumeKg = 100f),
        )
        val result = buildTotalVolumeSeries(rows, TotalVolumePeriod.WEEK, now, zone)
        assertEquals(LocalDate(2024, 3, 4), result.startDate)
        assertEquals(listOf(18.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0), result.buckets.map { it.volumeKg })
        assertEquals(3, result.workoutCount)
        assertEquals(result.buckets.sumOf { it.volumeKg }, result.totalVolumeKg)
    }

    @Test
    fun leapDayAndYearHaveOnlyElapsedBuckets() = kotlinx.coroutines.test.runTest {
        val now = Instant.parse("2024-02-29T23:00:00Z")
        val month = buildTotalVolumeSeries(emptyList(), TotalVolumePeriod.MONTH, now, TimeZone.UTC)
        assertEquals(LocalDate(2024, 2, 29), month.endDate)
        val year = buildTotalVolumeSeries(emptyList(), TotalVolumePeriod.YEAR, now, TimeZone.UTC)
        assertEquals(listOf(LocalDate(2024, 1, 1), LocalDate(2024, 2, 1)), year.buckets.map { it.startDate })
        assertEquals(0, year.workoutCount)
        val jan = buildTotalVolumeSeries(emptyList(), TotalVolumePeriod.YEAR, Instant.parse("2025-01-01T00:00:00Z"), TimeZone.UTC)
        assertEquals(1, jan.buckets.size)
    }

    @Test
    fun monthIncludesSixClippedWeeksAndDeduplicatesIds() = kotlinx.coroutines.test.runTest {
        val now = Instant.parse("2025-03-31T12:00:00Z")
        val rows = listOf(
            WorkoutSession(id = "a", timestamp = Instant.parse("2025-03-01T00:00:00Z").toEpochMilliseconds(), totalVolumeKg = 1f),
            WorkoutSession(id = "a", timestamp = Instant.parse("2025-03-01T00:00:00Z").toEpochMilliseconds(), totalVolumeKg = 1f),
            WorkoutSession(id = "b", timestamp = Instant.parse("2025-03-31T12:00:00Z").toEpochMilliseconds(), totalVolumeKg = 2f),
            WorkoutSession(id = "future", timestamp = Instant.parse("2025-03-31T12:00:01Z").toEpochMilliseconds(), totalVolumeKg = 99f),
        )
        val result = buildTotalVolumeSeries(rows, TotalVolumePeriod.MONTH, now, TimeZone.UTC)
        assertEquals(6, result.buckets.size)
        assertEquals(LocalDate(2025, 3, 1), result.buckets.first().startDate)
        assertEquals(LocalDate(2025, 3, 31), result.buckets.last().endDate)
        assertEquals(listOf(1.0, 0.0, 0.0, 0.0, 0.0, 2.0), result.buckets.map { it.volumeKg })
        assertEquals(2, result.workoutCount)
        assertEquals(3.0, result.totalVolumeKg)
    }
}
