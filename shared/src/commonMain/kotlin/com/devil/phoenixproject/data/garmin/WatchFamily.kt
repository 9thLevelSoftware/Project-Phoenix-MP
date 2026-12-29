package com.devil.phoenixproject.data.garmin

/**
 * Which watch family drives the shared watch-controls path (issue #1549).
 *
 * Exactly one family is live at a time. The controller and its command path are shared;
 * only the transport differs. GARMIN is the shipped Connect IQ path (#1391 / #1407);
 * WEAR_OS is the Android-only Wear Data Layer path.
 */
enum class WatchFamily {
    GARMIN,
    WEAR_OS,
}

/** Stored watch family, or [WatchFamily.GARMIN] when missing or unknown. */
fun watchFamilyFromStorage(raw: String?): WatchFamily =
    WatchFamily.entries.firstOrNull { it.name == raw } ?: WatchFamily.GARMIN
