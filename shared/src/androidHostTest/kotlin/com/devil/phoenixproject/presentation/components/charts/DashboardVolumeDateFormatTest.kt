package com.devil.phoenixproject.presentation.components.charts

import com.devil.phoenixproject.presentation.components.DashboardVolumePeriod
import com.devil.phoenixproject.presentation.components.formatDashboardBarLabel
import com.devil.phoenixproject.presentation.components.formatDashboardDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DashboardVolumeDateFormatTest {
    @Test fun formatsVisibleDatesUsingTheActiveLocale() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            assertEquals("Mar 1, 2025", formatDashboardDate("2025-03-01"))
            assertEquals("20", formatDashboardBarLabel("2025-03-20", DashboardVolumePeriod.WEEK))
            assertEquals("Mar 1", formatDashboardBarLabel("2025-03-01", DashboardVolumePeriod.MONTH))
            assertEquals("Mar", formatDashboardBarLabel("2025-03-01", DashboardVolumePeriod.YEAR))
            Locale.setDefault(Locale.FRANCE)
            assertEquals("1 mars 2025", formatDashboardDate("2025-03-01"))
            assertEquals("mars", formatDashboardBarLabel("2025-03-01", DashboardVolumePeriod.YEAR))
        } finally {
            Locale.setDefault(original)
        }
    }
}
