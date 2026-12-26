package com.devil.phoenixproject.util

/**
 * Issue #1400 F1 metric-unit contract versions for the per-row `metric_unit_version`
 * marker and for versioned persisted in-flight state (completion journal, exit snapshot).
 *
 * - [METRIC_UNIT_VERSION_LEGACY]: values carry the pre-#1400 cm / cm-s scale while
 *   being labelled mm / mm-s.
 * - [METRIC_UNIT_VERSION_MM]: values are true mm / mm-s (raw firmware units).
 */
const val METRIC_UNIT_VERSION_LEGACY: Int = 1

const val METRIC_UNIT_VERSION_MM: Int = 2

/**
 * Wire value for a row's own stored marker (portal `metric_unit_version`).
 * Only the two known values are sent; anything else is unknown and omitted (null).
 */
fun metricUnitVersionWire(stored: Int?): Int? =
    stored?.takeIf { it == METRIC_UNIT_VERSION_LEGACY || it == METRIC_UNIT_VERSION_MM }

/**
 * Wire value for the telemetry (curve) samples of a RepMetric row, given that row's stored
 * marker. A proven legacy row (stored 1) has never been rescaled, so its curves are legacy.
 * A stored 2 does not prove the curves: migration 65 rescaled the scalar columns only, so
 * a migrated row's curves may still be at the legacy scale. Those samples stay unmarked.
 */
fun telemetryMetricUnitVersionWire(repStored: Int?): Int? =
    repStored?.takeIf { it == METRIC_UNIT_VERSION_LEGACY }
