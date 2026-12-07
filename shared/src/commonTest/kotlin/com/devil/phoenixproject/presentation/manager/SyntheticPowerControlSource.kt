package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.powerloss.ValidatedPairedSample

/** Test-only producer: each tick latches both cables, on one virtual clock, without a queue. */
internal class SyntheticPowerControlSource(
    private val forwardVelocity: (Int) -> Float? = { 500f },
) : PowerLossControlSource {
    override fun authorizedForLease(): Boolean {
        // Sample synchronously at the lease boundary. This contract describes only this producer.
        val preflight = pairs("preflight", 0, 500f)
        val now = preflight.last().monotonicTimestampMs
        return preflight.size >= ValidatedPairedSample.MIN_SAMPLES &&
            preflight.all {
                !it.quality.contaminated && now - it.monotonicTimestampMs in 0L until ValidatedPairedSample.MAX_SAMPLE_GAP_MS
            } &&
            preflight.zipWithNext().all { (a, b) -> b.deviceTicks == a.deviceTicks + 1 }
    }

    override fun samplesForRep(executionId: Long, repNumber: Int): List<ValidatedPairedSample> =
        forwardVelocity(repNumber)?.let { pairs(executionId.toString(), repNumber, it) }.orEmpty()

    private fun pairs(execution: String, ordinal: Int, forward: Float): List<ValidatedPairedSample> =
        List(4) { i ->
            val velocity = if (i < 2) forward else -200f
            val position = if (i == 1 || i == 2) 100f else 0f
            val tick = ordinal * 4L + i
            ValidatedPairedSample(
                executionId = execution, windowOrdinal = ordinal,
                loadAKg = 20f, loadBKg = 20f,
                velocityAMmS = velocity, velocityBMmS = velocity,
                positionAMm = position, positionBMm = position,
                deviceTicks = tick, monotonicTimestampMs = tick * 10L,
            )
        }
}