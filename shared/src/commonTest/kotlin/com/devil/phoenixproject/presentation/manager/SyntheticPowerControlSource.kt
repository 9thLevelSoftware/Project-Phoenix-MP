package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.powerloss.RawMonitorBatch
import com.devil.phoenixproject.testutil.MonitorStreamBuilder

/**
 * Test-only monitor source for the power-loss target: a [MonitorStreamBuilder] stream the engine
 * drains exactly as it drains the BLE read journal. [signal] is what the trainer reports about
 * the signed-velocity packet layout; [signalReads] counts how often the engine asked.
 */
internal class SyntheticPowerControlSource(
    var signal: Boolean = true,
    val stream: MonitorStreamBuilder = MonitorStreamBuilder(),
) : PowerLossControlSource {
    var signalReads: Int = 0
        private set

    /** Batches drained so far, including empty ones. */
    var drains: Int = 0
        private set

    override fun signalAvailable(): Boolean {
        signalReads++
        return signal
    }

    override fun nowNs(): Long = stream.nowNs

    override fun drainObservations(): RawMonitorBatch {
        drains++
        return stream.drain()
    }
}
