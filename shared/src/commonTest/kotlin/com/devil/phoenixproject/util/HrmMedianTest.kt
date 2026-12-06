package com.devil.phoenixproject.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HrmMedianTest {
    @Test
    fun medianOfOddEvenAndEmpty() {
        assertEquals(64, HrmTelemetryUtils.medianBpm(listOf(90, 61, 64)))
        assertEquals(68, HrmTelemetryUtils.medianBpm(listOf(70, 61, 65, 90)))
        assertNull(HrmTelemetryUtils.medianBpm(emptyList()))
    }
}
