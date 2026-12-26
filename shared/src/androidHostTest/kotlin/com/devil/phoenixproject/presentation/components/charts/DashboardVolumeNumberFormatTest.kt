package com.devil.phoenixproject.presentation.components.charts

import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.presentation.components.dashboardVolumeText
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Issue #1527 merge-gate fix: totals and bar values use the active locale's grouping and decimal marks.
 * A comma is the decimal mark in de/es/fr/it/nl, so 7,800 kg must never read as 7.8 kg there.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DashboardVolumeNumberFormatTest {
    @Test fun totalsUseEnglishGroupingAndDecimalMarks() = withLocale(Locale.US) {
        assertEquals("7,800 kg", dashboardVolumeText(7800.0, WeightUnit.KG, "kg"))
        assertEquals("7.5 kg", dashboardVolumeText(7.5, WeightUnit.KG, "kg"))
        assertEquals("0 kg", dashboardVolumeText(0.0, WeightUnit.KG, "kg"))
        assertEquals("2,204.6 lbs", dashboardVolumeText(1000.0, WeightUnit.LB, "lbs"))
    }

    @Test fun germanTotalsGroupThousandsWithDotsAndDecimalsWithCommas() = withLocale(Locale.GERMANY) {
        assertEquals("7.800 kg", dashboardVolumeText(7800.0, WeightUnit.KG, "kg"))
        assertEquals("7,5 kg", dashboardVolumeText(7.5, WeightUnit.KG, "kg"))
        assertEquals("12.345,6 kg", dashboardVolumeText(12345.6, WeightUnit.KG, "kg"))
    }

    @Test fun commaDecimalLocalesNeverReadThousandsAsDecimals() = withLocale(Locale.FRANCE) {
        val text = dashboardVolumeText(7800.0, WeightUnit.KG, "kg")
        assertFalse("French total misread as 7.8 kg: $text", text.startsWith("7,8"))
        assertTrue(text.endsWith(" kg"))
    }

    private fun withLocale(locale: Locale, block: () -> Unit) {
        val original = Locale.getDefault()
        Locale.setDefault(locale)
        try {
            block()
        } finally {
            Locale.setDefault(original)
        }
    }
}
