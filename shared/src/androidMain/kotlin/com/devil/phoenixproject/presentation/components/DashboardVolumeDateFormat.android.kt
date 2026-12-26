package com.devil.phoenixproject.presentation.components

import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

internal actual fun formatDashboardVolumeNumber(value: Double): String =
    NumberFormat.getNumberInstance(Locale.getDefault()).apply {
        minimumFractionDigits = 0
        maximumFractionDigits = 1
    }.format(value)

internal actual fun formatDashboardDate(isoDate: String): String =
    LocalDate.parse(isoDate).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault()))

internal actual fun formatDashboardBarLabel(isoDate: String, period: DashboardVolumePeriod): String {
    val date = LocalDate.parse(isoDate)
    val locale = Locale.getDefault()
    return when (period) {
        DashboardVolumePeriod.WEEK -> date.dayOfMonth.toString()
        DashboardVolumePeriod.MONTH -> date.format(DateTimeFormatter.ofPattern("MMM d", locale))
        DashboardVolumePeriod.YEAR -> date.format(DateTimeFormatter.ofPattern("MMM", locale))
    }
}
