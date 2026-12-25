package com.devil.phoenixproject.presentation.components

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSLocale

internal actual fun formatDashboardDate(isoDate: String): String {
    val date = LocalDate.parse(isoDate).atStartOfDayIn(TimeZone.currentSystemDefault())
    val formatter = NSDateFormatter().apply {
        dateStyle = NSDateFormatterMediumStyle
        timeStyle = NSDateFormatterNoStyle
    }
    return formatter.stringFromDate(NSDate(timeIntervalSinceReferenceDate = date.toEpochMilliseconds() / 1000.0 - 978307200.0))
}
