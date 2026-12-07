package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.ble.MonitorReadQuality
import com.devil.phoenixproject.data.ble.PowerMonitorFeed
import com.devil.phoenixproject.data.repository.BleRepository
import com.devil.phoenixproject.domain.powerloss.RawMonitorBatch
import com.devil.phoenixproject.domain.powerloss.RawMonitorObservation

/**
 * Issue #1392 — the engine's view of the trainer's monitor stream for the power-loss target.
 * Session-scoped and independent of UI configuration and display telemetry.
 */
interface PowerLossControlSource {
    /**
     * Whether the connected trainer's monitor packets carry signed per-cable firmware velocity
     * (the current 26-byte layout). Read once at set start; a POWER set without it runs to its
     * rep target and says why.
     */
    fun signalAvailable(): Boolean

    /** Current time on the clock that stamps [RawMonitorObservation.hostTimeNs]. */
    fun nowNs(): Long

    /** Returns and clears the monitor reads journalled since the previous drain, in order. */
    fun drainObservations(): RawMonitorBatch
}

/** Production source: the repository's monitor read journal. */
internal class RepositoryPowerLossControlSource(private val repository: BleRepository) : PowerLossControlSource {
    private val feed: PowerMonitorFeed? get() = repository.powerMonitorFeed()

    override fun signalAvailable(): Boolean = feed?.signedVelocityFormat == true

    override fun nowNs(): Long = feed?.nowNs() ?: 0L

    override fun drainObservations(): RawMonitorBatch {
        val batch = feed?.drainBatch() ?: return RawMonitorBatch.EMPTY
        return RawMonitorBatch(
            observations = batch.observations.map { read ->
                val packet = read.packet
                val kind = when {
                    packet == null -> RawMonitorObservation.Kind.MISSING
                    read.quality == MonitorReadQuality.OBSERVED -> RawMonitorObservation.Kind.SAMPLE
                    read.quality == MonitorReadQuality.CLAMPED || read.quality == MonitorReadQuality.REJECTED ->
                        RawMonitorObservation.Kind.REJECTED
                    else -> RawMonitorObservation.Kind.MISSING
                }
                RawMonitorObservation(
                    pollEpoch = read.token.epoch,
                    hostTimeNs = read.endNs,
                    kind = kind,
                    hostGap = read.hostGap,
                    ticks = packet?.ticks ?: 0L,
                    positionAMm = packet?.posA ?: 0f,
                    positionBMm = packet?.posB ?: 0f,
                    velocityAMmS = packet?.firmwareVelA?.toFloat() ?: 0f,
                    velocityBMmS = packet?.firmwareVelB?.toFloat() ?: 0f,
                    loadAKg = packet?.loadA ?: 0f,
                    loadBKg = packet?.loadB ?: 0f,
                )
            },
            overflowed = batch.overflowed,
        )
    }
}
