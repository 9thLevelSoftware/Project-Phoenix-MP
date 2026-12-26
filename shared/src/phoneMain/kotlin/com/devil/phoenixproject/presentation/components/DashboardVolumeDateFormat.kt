package com.devil.phoenixproject.presentation.components

internal expect fun formatDashboardDate(isoDate: String): String

/** Short bar label that fits a 402 dp phone column: day number (Week), "Mar 3" (Month), short month (Year). */
internal expect fun formatDashboardBarLabel(isoDate: String, period: DashboardVolumePeriod): String
