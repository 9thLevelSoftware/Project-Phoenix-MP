package com.devil.phoenixproject.data.ble

import com.devil.phoenixproject.domain.powerloss.ValidatedPairedSample
import kotlin.time.TimeSource
import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock

/** Host diagnostics only. No released model/revision has a certified monitor contract. */
class PowerMonitorSnapshot internal constructor(
    val epoch: Long? = null,
    val completedReads: Long = 0,
    val rejectedReads: Long = 0,
    val hostGaps: Long = 0,
    val bufferOverflows: Long = 0,
    val hostOverdue: Boolean = false,
    val lastReadQuality: MonitorReadQuality? = null,
) {
    // Never infer sensor acquisition age, paired latch, or device continuity from host timing/ticks.
    val pairedSamplesValidated: Boolean get() = false
}

enum class MonitorReadQuality { OBSERVED, CLAMPED, REJECTED, MALFORMED, TIMEOUT, READ_FAILURE, CANCELLED }

internal data class MonitorReadToken(val epoch: Long, val ordinal: Long, val startNs: Long)

/** [packet] is the decoder's pre-substitution, pre-EMA interpretation, NOT a validated control input. */
internal data class MonitorReadObservation(
    val token: MonitorReadToken,
    val endNs: Long,
    val packet: MonitorPacket?,
    val statusPresent: Boolean,
    val quality: MonitorReadQuality,
    val hostGap: Boolean,
)

private val monitorClockOrigin = TimeSource.Monotonic.markNow()

/** Bounded single-consumer diagnostic journal; lock linearizes reset, completion, drain and lease reads. */
internal class PowerMonitorAcquisition(
    private val capacity: Int = 128,
    private val nowNs: () -> Long = { monitorClockOrigin.elapsedNow().inWholeNanoseconds },
) {
    init { require(capacity > 0) }
    private val lock = reentrantLock()
    private val pending = ArrayDeque<MonitorReadObservation>()
    private var generation = 0L
    private var epoch: Long? = null
    private var startedAt = 0L
    private var lastEnd: Long? = null
    private var lastQuality: MonitorReadQuality? = null
    private var token: MonitorReadToken? = null
    private var completed = 0L
    private var rejected = 0L
    private var gaps = 0L
    private var overflows = 0L
    private val boundNs = ValidatedPairedSample.MAX_SAMPLE_GAP_MS * 1_000_000L

    fun begin(): Long = lock.withLock {
        closeEpoch()
        generation++
        epoch = generation
        startedAt = nowNs()
        lastEnd = null
        lastQuality = null
        completed = 0
        rejected = 0
        gaps = 0
        overflows = 0
        pending.clear()
        generation
    }

    fun start(expected: Long): MonitorReadToken? = lock.withLock {
        if (epoch != expected || token != null) null else MonitorReadToken(expected, completed + 1, nowNs()).also { token = it }
    }

    fun finish(read: MonitorReadToken?, quality: MonitorReadQuality, packet: MonitorPacket? = null, statusPresent: Boolean = false): Unit = lock.withLock {
        if (read != null && token === read && epoch == read.epoch) record(read, quality, packet, statusPresent)
    }

    private fun record(read: MonitorReadToken, quality: MonitorReadQuality, packet: MonitorPacket?, statusPresent: Boolean) {
        val end = nowNs()
        val gap = end - (lastEnd ?: startedAt) >= boundNs || end - read.startNs >= boundNs
        if (gap) gaps++
        if (quality != MonitorReadQuality.OBSERVED) rejected++
        if (pending.size == capacity) {
            pending.removeFirst()
            overflows++
        }
        pending.addLast(MonitorReadObservation(read, end, packet, statusPresent, quality, gap))
        completed++
        token = null
        lastEnd = end
        lastQuality = quality
    }

    private fun closeEpoch() {
        token?.let { record(it, MonitorReadQuality.CANCELLED, null, false) }
        epoch = null
    }

    fun end(expected: Long): Unit = lock.withLock { if (epoch == expected) closeEpoch() }
    fun stop() = lock.withLock { closeEpoch() }
    fun drain(): List<MonitorReadObservation> = lock.withLock { pending.toList().also { pending.clear() } }

    fun snapshot(): PowerMonitorSnapshot = lock.withLock {
        PowerMonitorSnapshot(epoch, completed, rejected, gaps, overflows,
            hostOverdue = epoch != null && nowNs() - (lastEnd ?: startedAt) >= boundNs,
            lastReadQuality = lastQuality)
    }
}
