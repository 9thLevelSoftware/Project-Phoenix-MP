package com.devil.phoenixproject.testutil

import com.devil.phoenixproject.domain.powerloss.RawMonitorBatch
import com.devil.phoenixproject.domain.powerloss.RawMonitorObservation

/**
 * Issue #1392 — builds a synthetic monitor read stream for the power-loss target: firmware
 * ticks, a host clock and per-cable position, signed velocity and load, as the BLE read journal
 * delivers them. Each read advances the host clock by [sampleIntervalMs] and the tick by one.
 */
internal class MonitorStreamBuilder(
    var pollEpoch: Long = 1L,
    startNs: Long = 0L,
    private val sampleIntervalMs: Long = 10L,
) {
    var nowNs: Long = startNs
        private set

    /** Tick of the last read; the next read uses `lastTicks + 1` unless told otherwise. */
    var lastTicks: Long = 0L

    private val pending = mutableListOf<RawMonitorObservation>()

    fun advanceMs(ms: Long) {
        nowNs += ms * NANOS_PER_MS
    }

    fun sample(
        velocityA: Float,
        positionA: Float,
        velocityB: Float = velocityA,
        positionB: Float = positionA,
        loadA: Float = DEFAULT_LOAD_KG,
        loadB: Float = loadA,
        ticks: Long = lastTicks + 1,
        hostGap: Boolean = false,
    ) {
        advanceMs(sampleIntervalMs)
        lastTicks = ticks
        pending += RawMonitorObservation(
            pollEpoch = pollEpoch,
            hostTimeNs = nowNs,
            kind = RawMonitorObservation.Kind.SAMPLE,
            hostGap = hostGap,
            ticks = ticks,
            positionAMm = positionA,
            positionBMm = positionB,
            velocityAMmS = velocityA,
            velocityBMmS = velocityB,
            loadAKg = loadA,
            loadBKg = loadB,
        )
    }

    /** A read that produced no usable packet (timeout, failure, malformed or cancelled). */
    fun missing() = failedRead(RawMonitorObservation.Kind.MISSING)

    /** A decoded packet the monitor processor clamped or rejected. */
    fun rejected() = failedRead(RawMonitorObservation.Kind.REJECTED)

    private fun failedRead(kind: RawMonitorObservation.Kind) {
        advanceMs(sampleIntervalMs)
        pending += RawMonitorObservation(pollEpoch = pollEpoch, hostTimeNs = nowNs, kind = kind)
    }

    /** Handles still at [positionA]/[positionB]. */
    fun rest(samples: Int = 3, positionA: Float = 0f, positionB: Float = positionA) {
        repeat(samples) { sample(velocityA = 0f, positionA = positionA, positionB = positionB) }
    }

    /**
     * One rep from the bottom: [concentricSamples] lifting reads rising evenly to [romAMm] /
     * [romBMm], a stop at the top, a clear reversal, the lowering and a rest at the bottom.
     * A cable with zero velocity and ROM stays still (single-cable work). [eccentricLoadKg]
     * is the load while lowering (Echo loads the lowering harder). [beforeTop] runs after
     * the lifting reads, before the stop at the top.
     */
    fun lift(
        velocityAMmS: Float = 500f,
        velocityBMmS: Float = velocityAMmS,
        romAMm: Float = 400f,
        romBMm: Float = romAMm,
        loadAKg: Float = DEFAULT_LOAD_KG,
        loadBKg: Float = loadAKg,
        concentricSamples: Int = 6,
        eccentricLoadKg: Float? = null,
        restSamples: Int = 3,
        beforeTop: MonitorStreamBuilder.() -> Unit = {},
    ) {
        require(concentricSamples >= 2)
        for (i in 0 until concentricSamples) {
            val fraction = i.toFloat() / (concentricSamples - 1)
            sample(
                velocityA = velocityAMmS,
                positionA = romAMm * fraction,
                velocityB = velocityBMmS,
                positionB = romBMm * fraction,
                loadA = loadAKg,
                loadB = loadBKg,
            )
        }
        beforeTop()
        lower(romAMm, romBMm, eccentricLoadKg ?: loadAKg, eccentricLoadKg ?: loadBKg, restSamples)
    }

    /** The stop at the top, a clear reversal, the lowering and a rest at the bottom. */
    fun lower(romAMm: Float, romBMm: Float, loadAKg: Float = DEFAULT_LOAD_KG, loadBKg: Float = loadAKg, restSamples: Int = 3) {
        val downA = if (romAMm > 0f) -LOWERING_VELOCITY_MM_S else 0f
        val downB = if (romBMm > 0f) -LOWERING_VELOCITY_MM_S else 0f
        sample(velocityA = 0f, positionA = romAMm, velocityB = 0f, positionB = romBMm, loadA = loadAKg, loadB = loadBKg)
        for (step in 1..LOWERING_STEPS) {
            val fraction = 1f - step.toFloat() / LOWERING_STEPS
            sample(
                velocityA = downA,
                positionA = romAMm * fraction,
                velocityB = downB,
                positionB = romBMm * fraction,
                loadA = loadAKg,
                loadB = loadBKg,
            )
        }
        rest(restSamples)
    }

    /** Returns and clears the reads built since the last drain. */
    fun drain(overflowed: Boolean = false): RawMonitorBatch = RawMonitorBatch(pending.toList(), overflowed).also { pending.clear() }

    companion object {
        const val DEFAULT_LOAD_KG = 20f
        const val LOWERING_VELOCITY_MM_S = 300f
        const val LOWERING_STEPS = 4
        const val NANOS_PER_MS = 1_000_000L

        /** MCP V1 of a lift at constant velocity: 9.81 / 1000 × Σ load × v (W). */
        fun mcpWatts(loadAKg: Float, velocityAMmS: Float, loadBKg: Float = loadAKg, velocityBMmS: Float = velocityAMmS): Float =
            9.81f / 1000f * (loadAKg * velocityAMmS + loadBKg * velocityBMmS)
    }
}
