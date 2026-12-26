package com.devil.phoenixproject.presentation.components

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSLocale
import platform.Foundation.NSNumber
import platform.Foundation.NSNumberFormatter
import platform.Foundation.NSNumberFormatterDecimalStyle
import platform.Foundation.currentLocale

internal actual fun formatDashboardVolumeNumber(value: Double): String {
    val formatter = NSNumberFormatter().apply {
        numberStyle = NSNumberFormatterDecimalStyle
        minimumFractionDigits = 0uL
        maximumFractionDigits = 1uL
    }
    return formatter.stringFromNumber(NSNumber(double = value)) ?: value.toString()
}

internal actual fun formatDashboardDate(isoDate: String): String {
    val date = LocalDate.parse(isoDate).atStartOfDayIn(TimeZone.currentSystemDefault())
    val formatter = NSDateFormatter().apply {
        dateStyle = NSDateFormatterMediumStyle
        timeStyle = NSDateFormatterNoStyle
    }
    return formatter.stringFromDate(NSDate(timeIntervalSinceReferenceDate = date.toEpochMilliseconds() / 1000.0 - 978307200.0))
}

internal actual fun formatDashboardBarLabel(isoDate: String, period: DashboardVolumePeriod): String {
    val date = LocalDate.parse(isoDate).atStartOfDayIn(TimeZone.currentSystemDefault())
    val template = when (period) {
        DashboardVolumePeriod.WEEK -> "d"
        DashboardVolumePeriod.MONTH -> "MMMd"
        DashboardVolumePeriod.YEAR -> "MMM"
    }
    val pattern = NSDateFormatter.dateFormatFromTemplate(template, 0uL, NSLocale.currentLocale) ?: template
    val formatter = NSDateFormatter().apply { dateFormat = pattern }
    return formatter.stringFromDate(NSDate(timeIntervalSinceReferenceDate = date.toEpochMilliseconds() / 1000.0 - 978307200.0))
}
