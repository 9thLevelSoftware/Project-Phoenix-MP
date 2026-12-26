package com.devil.phoenixproject.presentation.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExercisePickerFitTest {
    private val target = ExercisePickerFieldMetrics(120, 70, 35, 48, 70, listOf(60, 48, 60), 8)
    private val weight = ExercisePickerFieldMetrics(150, 100, 25, 48, 70, listOf(60, 48, 60), 8)

    @Test
    fun `row requires both independently allocated slots and preserves forced stacking`() {
        assertFalse(exercisePickersNeedStack(false, 318, 318, target, weight))
        assertTrue(exercisePickersNeedStack(false, 317, 317, target, weight))
        assertTrue(exercisePickersNeedStack(true, 1000, 1000, target, weight))
        assertTrue(exercisePickersNeedStack(false, 317, 318, weight, target))
    }

    @Test
    fun `inline controls detach one pixel below their measured budget`() {
        assertFalse(exercisePickerFieldFit(318, weight).detachActions)
        assertTrue(exercisePickerFieldFit(317, weight).detachActions)
    }

    @Test
    fun `unit splits one pixel below full label budget`() {
        assertFalse(exercisePickerFieldFit(150, weight).splitUnit)
        assertTrue(exercisePickerFieldFit(149, weight).splitUnit)
    }

    @Test
    fun `actions wrap in order at each measured boundary`() {
        assertEquals(listOf(3), exercisePickerFieldFit(168, weight).actionRows)
        assertEquals(listOf(2, 1), exercisePickerFieldFit(167, weight).actionRows)
        assertEquals(listOf(1, 1, 1), exercisePickerFieldFit(107, weight).actionRows)
    }

    @Test
    fun `full safe width required below split floor and failures remain visible`() {
        assertFalse(exercisePickerNeedsFullWidth(100, weight))
        assertTrue(exercisePickerNeedsFullWidth(99, weight))
        assertFalse(exercisePickerFieldFit(99, weight).fitsFloor)
    }
}
