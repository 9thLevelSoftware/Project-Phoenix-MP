package com.devil.phoenixproject.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

class WorkoutExportSelection1534Test {
    private val zone = TimeZone.of("America/New_York")
    private fun row(id: String, time: String, routine: String? = null, profile: String = "p") =
        WorkoutSession(id = id, timestamp = Instant.parse(time).toEpochMilliseconds(), routineSessionId = routine, profileId = profile, routineName = "Same")

    @Test
    fun typedGroupsProfileAndOriginalOrder() {
        val rows = listOf(
            row("morning", "2024-03-10T06:00:00Z", "x"),
            row("x", "2024-03-10T07:00:00Z"),
            row("other", "2024-03-10T08:00:00Z", "x", "other"),
            row("later", "2024-03-11T05:00:00Z", "x"),
            row("evening", "2024-03-10T23:00:00Z", "second"),
        )
        val index = WorkoutExportIndex("p", zone, rows)
        assertEquals(listOf(WorkoutExportKey.RoutineExecution("p", "second"), WorkoutExportKey.StandaloneSession("p", "x"), WorkoutExportKey.RoutineExecution("p", "x")), index.groups.map { it.key })
        assertEquals(listOf(rows[0], rows[3]), index.selectOne(WorkoutExportKey.RoutineExecution("p", "x")).rows)
        assertEquals(listOf(rows[1]), index.selectOne(WorkoutExportKey.StandaloneSession("p", "x")).rows)
        assertEquals(listOf(rows[4]), index.selectOne(WorkoutExportKey.RoutineExecution("p", "second")).rows)
        assertEquals(emptyList(), index.selectOne(WorkoutExportKey.StandaloneSession("p", "missing")).rows)
        assertEquals(emptyList(), index.selectOne(WorkoutExportKey.RoutineExecution("other", "x")).rows)
        val day = assertIs<WorkoutExportDateResult.Selected>(index.selectDates(LocalDate(2024, 3, 10), LocalDate(2024, 3, 10)))
        assertEquals(listOf(rows[0], rows[1], rows[3], rows[4]), day.selection.rows)
        assertEquals(3, day.selection.groups.size)
    }

    @Test
    fun localDateBoundariesAcrossShortAndLongDays() {
        for ((day, start, end) in listOf(
            Triple(LocalDate(2024, 3, 10), "2024-03-10T05:00:00Z", "2024-03-11T04:00:00Z"),
            Triple(LocalDate(2024, 11, 3), "2024-11-03T04:00:00Z", "2024-11-04T05:00:00Z"),
            Triple(LocalDate(2024, 2, 29), "2024-02-29T05:00:00Z", "2024-03-01T05:00:00Z"),
        )) {
            val begin = Instant.parse(start).toEpochMilliseconds()
            val finish = Instant.parse(end).toEpochMilliseconds()
            val rows = listOf(begin - 1, begin, finish - 1, finish).mapIndexed { i, t -> WorkoutSession(id = "$i", timestamp = t, profileId = "p") }
            val result = assertIs<WorkoutExportDateResult.Selected>(WorkoutExportIndex("p", zone, rows).selectDates(day, day))
            assertEquals(listOf(rows[1], rows[2]), result.selection.rows)
        }
    }

    @Test
    fun pickerTokenIsACalendarDateEvenWestOfUtc() {
        val token = Instant.parse("2024-02-29T00:00:00Z").toEpochMilliseconds()
        val day = LocalDate(2024, 2, 29)
        assertEquals(day, workoutExportPickerDate(token))
        assertEquals(token, day.toWorkoutExportPickerToken())
    }

    @Test
    fun groupStartingBeforeRangeIsNotSplitByItsLaterMember() {
        val before = row("first", "2024-03-01T04:59:59Z", "routine")
        val after = row("second", "2024-03-01T05:00:00Z", "routine")
        val index = WorkoutExportIndex("p", zone, listOf(after, before))
        val march = LocalDate(2024, 3, 1)
        val leapDay = LocalDate(2024, 2, 29)
        assertEquals(emptyList(), assertIs<WorkoutExportDateResult.Selected>(index.selectDates(march, march)).selection.rows)
        assertEquals(listOf(after, before), assertIs<WorkoutExportDateResult.Selected>(index.selectDates(leapDay, leapDay)).selection.rows)
    }

    @Test
    fun invalidAndEmptyRangesAreExplicit() {
        val index = WorkoutExportIndex("p", zone, emptyList())
        val day = LocalDate(2024, 1, 1)
        assertEquals(WorkoutExportDateResult.MissingDates, index.selectDates(null, day))
        assertEquals(WorkoutExportDateResult.MissingDates, index.selectDates(day, null))
        assertEquals(WorkoutExportDateResult.ReversedDates, index.selectDates(day, LocalDate(2023, 12, 31)))
        assertEquals(emptyList(), assertIs<WorkoutExportDateResult.Selected>(index.selectDates(day, day)).selection.rows)
    }
}
