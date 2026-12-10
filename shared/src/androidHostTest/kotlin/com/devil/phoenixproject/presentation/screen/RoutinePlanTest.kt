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
}
