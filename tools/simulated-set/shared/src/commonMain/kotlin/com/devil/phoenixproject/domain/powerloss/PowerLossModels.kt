package com.devil.phoenixproject.domain.powerloss

enum class PreviewScenario { POWER_LOSS, SHORT_RANGE, MISSING_POWER }

data class PreviewRep(
    val ordinal: Int,
    val watts: Double?,
    val bestOrdinal: Int?,
    val lossPercent: Double?,
    val warning: Boolean,
    val wouldStopReason: String?,
)

internal enum class Cable { A, B }
internal enum class Phase { CONCENTRIC, ECCENTRIC }

/** Identity is assigned by the fixture, never inferred from arrival times. */
internal class RunGeneration
internal data class RepKey(val generation: RunGeneration, val ordinal: Int, val warmup: Boolean)
internal data class CableReading(val kg: Double, val mmPerSecond: Double)
internal data class PairedSample(
    val key: RepKey,
    val tick: Int,
    val phase: Phase,
    val a: CableReading?,
    val b: CableReading?,
)

/** Keys identify active cables; a null distance means its ROM is untrusted. */
internal data class Observation(val key: RepKey, val watts: Double?, val romMm: Map<Cable, Double?>)
