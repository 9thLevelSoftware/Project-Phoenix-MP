package com.devil.phoenixproject.presentation.components

import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.presentation.components.charts.ComboChartPoint
import com.devil.phoenixproject.presentation.components.charts.formatAxisTick
import com.devil.phoenixproject.presentation.components.charts.niceAxisTicks
import com.devil.phoenixproject.util.KmpUtils
import kotlin.test.Test
import kotlin.test.assertEquals

/** UX-30: the Volume vs Intensity chart has labelled scales and dated sessions. */
class UxUnitsVolumeChartTest {

    @Test
    fun `volume axis starts at zero on round steps that cover the tallest bar`() {
        assertEquals(listOf(0f, 2500f, 5000f, 7500f, 10000f), niceAxisTicks(0f, 9_200f))
        assertEquals(listOf(0f, 500f, 1000f, 1500f, 2000f), niceAxisTicks(0f, 1_900f))
        assertEquals(listOf(0f, 1f, 2f, 3f, 4f), niceAxisTicks(0f, 0f), "an all-zero series still gets a scale")
    }

    @Test
    fun `weight axis spans the line range on round steps`() {
        assertEquals(listOf(40f, 45f, 50f, 55f, 60f), niceAxisTicks(42.5f, 57.5f))
        assertEquals(listOf(80f, 100f, 120f, 140f, 160f), niceAxisTicks(88.2f, 154.3f))
    }

    @Test
    fun `ticks always cover the data`() {
        val ranges = listOf(0f to 1f, 0f to 99f, 12.3f to 12.4f, 37f to 241f, 0f to 48_000f, 99.9f to 100.1f)
        ranges.forEach { (min, max) ->
            val ticks = niceAxisTicks(min, max)
            assertEquals(5, ticks.size, "$min..$max")
            assertEquals(true, ticks.first() <= min && ticks.last() >= max, "$min..$max -> $ticks")
        }
    }

    @Test
    fun `tick labels on a near-flat weight range are distinct`() {
        listOf(12.3f to 12.4f, 88.2f to 88.4f, 99.9f to 100.1f).forEach { (min, max) ->
            val labels = niceAxisTicks(min, max).map(::formatAxisTick)
            assertEquals(labels.size, labels.toSet().size, "$min..$max -> $labels")
        }
    }

    @Test
    fun `tick text is short and shows thousands as k`() {
        assertEquals("0", formatAxisTick(0f))
        assertEquals("2.5", formatAxisTick(2.5f))
        assertEquals("140", formatAxisTick(140f))
        assertEquals("7.5k", formatAxisTick(7_500f))
        assertEquals("10k", formatAxisTick(10_000f))
    }

    @Test
    fun `points are dated in the display unit with max weight per cable`() {
        val noonUtcNov3 = 1_793_707_200_000L
        val day = 86_400_000L
        val sessions = listOf(
            WorkoutSession(id = "b", timestamp = noonUtcNov3 + day, mode = "OldSchool", weightPerCableKg = 50f, totalReps = 10, totalVolumeKg = 1_000f, heaviestLiftKg = 50f),
            WorkoutSession(id = "a", timestamp = noonUtcNov3, mode = "OldSchool", weightPerCableKg = 40f, totalReps = 10, totalVolumeKg = 800f, heaviestLiftKg = 40f),
            WorkoutSession(id = "echo-unmeasured", timestamp = noonUtcNov3 + 2 * day, mode = "Echo", weightPerCableKg = 5f, heaviestLiftKg = 0f),
        )

        val nov3 = KmpUtils.formatTimestamp(noonUtcNov3, "MMM d")
        val nov4 = KmpUtils.formatTimestamp(noonUtcNov3 + day, "MMM d")
        assertEquals(
            listOf(ComboChartPoint(nov3, 800f, 40f), ComboChartPoint(nov4, 1_000f, 50f)),
            volumeVsIntensityPoints(sessions, WeightUnit.KG),
        )
        val pounds = volumeVsIntensityPoints(sessions, WeightUnit.LB)
        assertEquals(listOf(nov3, nov4), pounds.map { it.label })
        assertEquals(88.18f, pounds.first().line, 0.01f)
        assertEquals(1_763.7f, pounds.first().column, 0.1f)
    }
}
