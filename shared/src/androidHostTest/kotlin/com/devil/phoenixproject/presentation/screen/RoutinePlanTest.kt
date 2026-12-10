package com.devil.phoenixproject.presentation.screen

import com.devil.phoenixproject.domain.model.Routine
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class RoutinePlanTest {
    private val today = LocalDate(2026, 12, 9)
    private fun routine(id: String, name: String = id) = Routine(id = id, name = name)

    @Test
    fun datedRoutinesSplitAroundTodayAndUndatedFormTheLibrary() {
        val routines = listOf(
            routine("nov18", "Full Body A (Nov 18)"),
            routine("dec9", "Full Body (Dec 9)"),
            routine("dec7", "Full Body Hard (Dec 7)"),
            routine("dec10", "Pull and Rope (Dec 10)"),
            routine("dec12", "Full Body (Dec 12)"),
            routine("mine", "Echo Basics"),
        )
        val dates = mapOf(
            "nov18" to LocalDate(2026, 11, 18),
            "dec9" to today,
            "dec7" to LocalDate(2026, 12, 7),
            "dec10" to LocalDate(2026, 12, 10),
            "dec12" to LocalDate(2026, 12, 12),
        )

        val plan = RoutinePlan.of(routines, dates, today)

        assertEquals(listOf("dec9"), plan.today.map { it.id })
        assertEquals(listOf("dec10", "dec12"), plan.upcoming.map { it.id })
        assertEquals(listOf("dec7", "nov18"), plan.past.map { it.id })
        assertEquals(listOf("mine"), plan.library.map { it.id })
    }

    @Test
    fun withoutDatesEverythingIsLibrary() {
        val routines = listOf(routine("a"), routine("b"))

        val plan = RoutinePlan.of(routines, emptyMap(), today)

        assertFalse(plan.isDated)
        assertEquals(routines, plan.library)
    }

    @Test
    fun formatsPlanDay() {
        assertEquals("Wed, Dec 9", formatPlanDay(today))
    }

    @Test
    fun weekMarksDoneLoggedMissedAndPlannedDays() {
        val dates = mapOf(
            "mon" to LocalDate(2026, 12, 7),
            "tue" to LocalDate(2026, 12, 8),
            "wed" to today,
            "thu" to LocalDate(2026, 12, 10),
            "fri" to LocalDate(2026, 12, 11),
        )
        val logged = mapOf(
            LocalDate(2026, 12, 7) to listOf(LoggedWorkout("mon", "Full Body Hard (Dec 7)")),
            // Tuesday's plan was skipped; Friday's routine was run on Thursday instead.
            LocalDate(2026, 12, 10) to listOf(LoggedWorkout("fri", "Full Body (Dec 11)")),
        )

        val week = planWeek(weekStartOf(today), today, dates, logged)

        assertEquals(LocalDate(2026, 12, 7), week.first().date)
        assertEquals(
            listOf(
                PlanDayStatus.DONE,
                PlanDayStatus.MISSED,
                PlanDayStatus.PLANNED,
                PlanDayStatus.LOGGED,
                PlanDayStatus.PLANNED,
                PlanDayStatus.NONE,
                PlanDayStatus.NONE,
            ),
            week.map { it.status },
        )
    }
}
