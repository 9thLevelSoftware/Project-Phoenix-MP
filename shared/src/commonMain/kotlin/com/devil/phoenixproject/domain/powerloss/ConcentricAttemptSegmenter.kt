package com.devil.phoenixproject.domain.powerloss

import kotlin.math.max

/**
 * Issue #1392 — per-attempt sample source for the power-loss target.
 *
 * The trainer's monitor characteristic is polled continuously. Each read is journalled in order
 * (`data/ble/PowerMonitorAcquisition`), including failed, rejected and timed-out reads, and the
 * engine drains that journal into this segmenter as [RawMonitorObservation]s. The segmenter cuts
 * the stream into lifting (concentric) attempts and measures each one:
 *
 * - **Clock.** Firmware ticks order the samples. A tick that does not advance is a re-read of a
 *   packet already seen and is dropped; a tick that runs backwards inside an attempt marks it
 *   stale. A drop of more than half the 32-bit range is a counter wrap, treated as a
 *   discontinuity. Host time is only used for gaps and for the warm-up boundary.
 * - **Start.** An attempt starts when any cable's signed firmware velocity exceeds
 *   [startVelocityMmS]. A cable that starts moving forward later joins the open attempt.
 * - **Seal.** The attempt seals at the top turnaround: every engaged cable has stopped moving
 *   forward (velocity at or below 0) after positive progress, and then has clearly reversed,
 *   by lowering faster than [startVelocityMmS] or by dropping [turnaroundConfirmMm] below its
 *   peak. A forward surge before that confirmation (a sticking point) keeps the attempt open.
 *   Attempts whose largest cable rise is below [minAttemptDisplacementMm] are handle noise and
 *   are dropped without an ordinal.
 * - **MCP V1.** The arithmetic mean over the attempt's concentric samples of
 *   `9.81 / 1000 × Σ load × max(v, 0)` watts, loads in kg per cable and v in mm/s.
 * - **ROM.** Per cable, the largest rise in position during the attempt (mm).
 * - **Quality.** A sample gap, a failed or rejected read, a backwards tick, a dropped journal
 *   slice or a poll restart inside an attempt contaminates it: MCP and ROM become unavailable
 *   with the reason recorded. A loss is never computed from contaminated data. The same holds
 *   for an attempt that starts before the stream has shown the handles off a forward stroke
 *   since the last hole in it, because its real start may be in the hole.
 * - **Warm-up boundary.** Only attempts that start at least [warmupBoundaryUncertaintyMs] after
 *   the app observed warm-up completion are [AttemptPhase.WORKING]. Attempts starting within
 *   that margin either side of it are [AttemptPhase.UNCERTAIN]: they get a working ordinal but
 *   can never set the reference or qualify. Earlier attempts are [AttemptPhase.WARMUP].
 *
 * Pure and single-threaded; the caller serializes access.
 */
class ConcentricAttemptSegmenter(
    private val startVelocityMmS: Float = START_VELOCITY_MM_S,
    private val minAttemptDisplacementMm: Float = MIN_ATTEMPT_DISPLACEMENT_MM,
    private val turnaroundConfirmMm: Float = TURNAROUND_CONFIRM_MM,
    private val warmupBoundaryUncertaintyMs: Long = WARMUP_BOUNDARY_UNCERTAINTY_MS,
) {
    private var epoch: Long? = null
    private var lastTicks: Long? = null
    private var warmupCompleteAtNs: Long? = null
    private var open: OpenAttempt? = null

    /**
     * True until a sample without forward movement arrives after a hole in the stream (and at
     * the start): an attempt that starts meanwhile may have started inside the hole.
     */
    private var awaitingRest = true

    /** Monitor reads dropped because their firmware tick did not advance. */
    var staleReadsDropped: Int = 0
        private set

    /** Attempts dropped because no cable rose far enough to be a lift. */
    var noiseAttemptsDropped: Int = 0
        private set

    /** Host time at which the app observed warm-up completion, or null before then. */
    val warmupObservedAtNs: Long? get() = warmupCompleteAtNs

    /** Records the first observation of warm-up completion; later calls are ignored. */
    fun markWarmupComplete(hostNs: Long) {
        if (warmupCompleteAtNs == null) warmupCompleteAtNs = hostNs
    }

    fun reset() {
        epoch = null
        lastTicks = null
        warmupCompleteAtNs = null
        open = null
        awaitingRest = true
        staleReadsDropped = 0
        noiseAttemptsDropped = 0
    }

    /** Feeds one drained journal slice in order; returns the attempts it sealed, in order. */
    fun accept(batch: RawMonitorBatch): List<ConcentricAttempt> {
        val sealed = mutableListOf<ConcentricAttempt>()
        if (batch.overflowed) {
            // Reads were dropped before this slice: nothing spanning the hole can be trusted.
            open?.overflowed = true
            lastTicks = null
            awaitingRest = true
        }
        for (observation in batch.observations) {
            accept(observation)?.let { sealed += it }
        }
        return sealed
    }

    private fun accept(observation: RawMonitorObservation): ConcentricAttempt? {
        val current = open
        if (epoch != observation.pollEpoch) {
            // A poll restart: the previous epoch's continuity ends here.
            if (epoch != null) current?.gap = true
            epoch = observation.pollEpoch
            lastTicks = null
            awaitingRest = true
        }
        when (observation.kind) {
            RawMonitorObservation.Kind.MISSING -> {
                current?.gap = true
                awaitingRest = true
                return null
            }
            RawMonitorObservation.Kind.REJECTED -> {
                current?.rejected = true
                awaitingRest = true
                return null
            }
            RawMonitorObservation.Kind.SAMPLE -> Unit
        }
        val previousTicks = lastTicks
        if (previousTicks != null && observation.ticks <= previousTicks) {
            if (previousTicks - observation.ticks > TICK_WRAP_THRESHOLD) {
                // Firmware counter wrapped: accept, but the attempt spans a discontinuity.
                current?.gap = true
                awaitingRest = true
            } else {
                staleReadsDropped++
                if (observation.ticks < previousTicks) current?.stale = true
                return null
            }
        }
        lastTicks = observation.ticks
        if (observation.hostGap) {
            current?.gap = true
            awaitingRest = true
        }

        if (current == null) {
            val forward = forwardCables(observation)
            if (forward.isEmpty()) {
                awaitingRest = false
            } else {
                open = OpenAttempt(observation, forward).also { it.gap = awaitingRest }
            }
            return null
        }
        return current.advance(observation)
    }

    private fun forwardCables(observation: RawMonitorObservation): Set<PowerCable> = buildSet {
        if (observation.velocityAMmS > startVelocityMmS) add(PowerCable.A)
        if (observation.velocityBMmS > startVelocityMmS) add(PowerCable.B)
    }

    private fun classify(startNs: Long): AttemptPhase {
        val mark = warmupCompleteAtNs ?: return AttemptPhase.WARMUP
        val marginNs = warmupBoundaryUncertaintyMs * NANOS_PER_MILLI
        val delta = startNs - mark
        return when {
            delta <= -marginNs -> AttemptPhase.WARMUP
            delta < marginNs -> AttemptPhase.UNCERTAIN
            else -> AttemptPhase.WORKING
        }
    }

    private inner class OpenAttempt(start: RawMonitorObservation, engagedAtStart: Set<PowerCable>) {
        val startNs = start.hostTimeNs
        val startTicks = start.ticks
        val pollEpoch = start.pollEpoch
        val engaged = engagedAtStart.toMutableSet()
        private val runningMin = floatArrayOf(start.positionAMm, start.positionBMm)
        private val peak = floatArrayOf(start.positionAMm, start.positionBMm)
        private val maxRise = floatArrayOf(0f, 0f)
        private var powerSumWatts = 0.0
        private var concentricSamples = 0
        private var turnaroundSeen = false
        var gap = false
        var stale = false
        var rejected = false
        var overflowed = false

        init {
            addConcentric(start)
        }

        fun advance(observation: RawMonitorObservation): ConcentricAttempt? {
            val forward = forwardCables(observation)
            trackPositions(observation)
            if (!engaged.containsAll(forward)) {
                // A cable that starts lifting while the attempt is open joins it.
                engaged += forward
                turnaroundSeen = false
            }
            val stillLifting = engaged.any { velocityOf(observation, it) > 0f }
            if (!turnaroundSeen) {
                if (stillLifting) {
                    addConcentric(observation)
                    return null
                }
                turnaroundSeen = true
            } else if (engaged.any { velocityOf(observation, it) > startVelocityMmS }) {
                // Forward again before the reversal was confirmed: a sticking point, not the top.
                turnaroundSeen = false
                addConcentric(observation)
                return null
            }
            if (!reversalConfirmed(observation)) return null
            open = null
            return seal(observation)
        }

        private fun reversalConfirmed(observation: RawMonitorObservation): Boolean = engaged.all { cable ->
            velocityOf(observation, cable) < -startVelocityMmS ||
                peak[cable.ordinal] - positionOf(observation, cable) >= turnaroundConfirmMm
        }

        private fun addConcentric(observation: RawMonitorObservation) {
            val a = observation.loadAKg * max(observation.velocityAMmS, 0f)
            val b = observation.loadBKg * max(observation.velocityBMmS, 0f)
            powerSumWatts += ValidatedPairedSample.GRAVITY_PER_MMS_TO_W.toDouble() * (a + b).toDouble()
            concentricSamples++
        }

        private fun trackPositions(observation: RawMonitorObservation) {
            for (cable in PowerCable.entries) {
                val i = cable.ordinal
                val position = positionOf(observation, cable)
                if (position < runningMin[i]) runningMin[i] = position
                if (position > peak[i]) peak[i] = position
                val rise = position - runningMin[i]
                if (rise > maxRise[i]) maxRise[i] = rise
            }
        }

        private fun seal(end: RawMonitorObservation): ConcentricAttempt? {
            if (maxRise.max() < minAttemptDisplacementMm) {
                noiseAttemptsDropped++
                return null
            }
            val quality = SampleQualityMarkers(
                rejected = rejected,
                stale = stale,
                gapBefore = gap || overflowed,
            )
            val mcp = when {
                overflowed -> McpComputation.unavailable(McpQualityReason.BUFFER_OVERFLOW, concentricSamples)
                gap -> McpComputation.unavailable(McpQualityReason.SAMPLE_GAP, concentricSamples)
                stale -> McpComputation.unavailable(McpQualityReason.STALE_DATA, concentricSamples)
                rejected -> McpComputation.unavailable(McpQualityReason.REJECTED_SAMPLE, concentricSamples)
                concentricSamples < ValidatedPairedSample.MIN_SAMPLES ->
                    McpComputation.unavailable(McpQualityReason.INSUFFICIENT_SAMPLES, concentricSamples)
                else -> McpComputation(
                    mcpWatts = (powerSumWatts / concentricSamples).toFloat(),
                    qualityReason = null,
                    sampleCount = concentricSamples,
                )
            }
            val trusted = !quality.contaminated
            return ConcentricAttempt(
                pollEpoch = pollEpoch,
                phase = classify(startNs),
                startHostNs = startNs,
                sealHostNs = end.hostTimeNs,
                startTicks = startTicks,
                sealTicks = end.ticks,
                mcp = mcp,
                romAMm = maxRise[PowerCable.A.ordinal].takeIf { trusted },
                romBMm = maxRise[PowerCable.B.ordinal].takeIf { trusted },
                engagedCables = engaged.toSet(),
                liftingCables = PowerCable.entries
                    .filter { maxRise[it.ordinal] >= minAttemptDisplacementMm }
                    .toSet(),
                quality = quality,
            )
        }
    }

    companion object {
        /** Forward velocity that starts an attempt (mm/s). */
        const val START_VELOCITY_MM_S = 10f

        /** Smallest cable rise that counts as a lifting attempt rather than handle noise (mm). */
        const val MIN_ATTEMPT_DISPLACEMENT_MM = 50f

        /** Drop below the peak that confirms the top turnaround (mm). */
        const val TURNAROUND_CONFIRM_MM = 15f

        /** Attempts starting this close to the observed warm-up completion are uncertain (ms). */
        const val WARMUP_BOUNDARY_UNCERTAINTY_MS = 150L

        /** A tick drop larger than this is a 32-bit counter wrap, not a stale read. */
        const val TICK_WRAP_THRESHOLD = 0x8000_0000L

        private const val NANOS_PER_MILLI = 1_000_000L

        private fun velocityOf(observation: RawMonitorObservation, cable: PowerCable): Float = when (cable) {
            PowerCable.A -> observation.velocityAMmS
            PowerCable.B -> observation.velocityBMmS
        }

        private fun positionOf(observation: RawMonitorObservation, cable: PowerCable): Float = when (cable) {
            PowerCable.A -> observation.positionAMm
            PowerCable.B -> observation.positionBMm
        }
    }
}

/**
 * One monitor read as the power-loss target sees it: a pure projection of the BLE read journal.
 * Loads are kg per cable, positions mm, velocities the trainer's signed firmware velocity in mm/s
 * (positive while the cable is pulled out). Values are meaningful only for [Kind.SAMPLE].
 */
data class RawMonitorObservation(
    val pollEpoch: Long,
    /** Read completion on the host monotonic clock (ns). */
    val hostTimeNs: Long,
    val kind: Kind,
    /** The read finished at or beyond the freshness bound after the previous one. */
    val hostGap: Boolean = false,
    val ticks: Long = 0L,
    val positionAMm: Float = 0f,
    val positionBMm: Float = 0f,
    val velocityAMmS: Float = 0f,
    val velocityBMmS: Float = 0f,
    val loadAKg: Float = 0f,
    val loadBKg: Float = 0f,
) {
    enum class Kind {
        /** A decoded packet that passed the monitor processor unchanged. */
        SAMPLE,

        /** A decoded packet the monitor processor clamped or rejected. */
        REJECTED,

        /** No usable packet: timeout, read failure, malformed payload or cancelled read. */
        MISSING,
    }
}

/** One drained slice of the monitor journal. [overflowed]: reads were dropped before it. */
data class RawMonitorBatch(
    val observations: List<RawMonitorObservation>,
    val overflowed: Boolean = false,
) {
    companion object {
        val EMPTY = RawMonitorBatch(emptyList())
    }
}

/** Where an attempt sits relative to the observed end of the warm-up. */
enum class AttemptPhase { WARMUP, UNCERTAIN, WORKING }

/** One sealed lifting attempt with its MCP V1 measurement and per-cable ROM. */
data class ConcentricAttempt(
    val pollEpoch: Long,
    val phase: AttemptPhase,
    val startHostNs: Long,
    val sealHostNs: Long,
    val startTicks: Long,
    val sealTicks: Long,
    val mcp: McpComputation,
    /** Largest rise of cable A in mm, or null when the attempt was contaminated. */
    val romAMm: Float?,
    /** Largest rise of cable B in mm, or null when the attempt was contaminated. */
    val romBMm: Float?,
    /** Cables that moved forward past the start threshold during the attempt. */
    val engagedCables: Set<PowerCable>,
    /** Cables whose rise reached the minimum attempt displacement. */
    val liftingCables: Set<PowerCable>,
    val quality: SampleQualityMarkers,
) {
    val concentricDurationMs: Long get() = (sealHostNs - startHostNs) / 1_000_000L

    fun romFor(cable: PowerCable): Float? = when (cable) {
        PowerCable.A -> romAMm
        PowerCable.B -> romBMm
    }
}
