package com.devil.phoenixproject.presentation.components

internal expect fun formatDashboardDate(isoDate: String): String

/** Short bar label that fits a 402 dp phone column: day number (Week), "Mar 3" (Month), short month (Year). */
internal expect fun formatDashboardBarLabel(isoDate: String, period: DashboardVolumePeriod): String

/** Formats a value already rounded to at most one decimal with the active locale's grouping and decimal marks (e.g. 7800.0 -> "7,800" en, "7.800" de). */
internal expect fun formatDashboardVolumeNumber(value: Double): String
