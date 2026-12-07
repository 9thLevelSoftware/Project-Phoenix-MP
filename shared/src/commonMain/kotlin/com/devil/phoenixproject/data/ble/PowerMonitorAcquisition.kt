package com.devil.phoenixproject.data.ble

import com.devil.phoenixproject.domain.powerloss.ValidatedPairedSample
import kotlin.time.TimeSource
import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock

/**
 * Host diagnostics for the monitor read journal (issue #1392).
 *
 * [signedVelocityFormat] reports whether the latest decoded monitor packet used the current
 * 26-byte layout that carries signed per-cable firmware velocity: true/false once a packet has
 * been decoded, null before any. It is the only signal capability the power-loss target needs
 * and it is retained across poll epochs, so a poll restart does not hide a known format.
 */
class PowerMonitorSnapshot internal constructor(
    val epoch: Long? = null,
    val completedReads: Long = 0,
    val rejectedReads: Long = 0,
    val hostGaps: Long = 0,
    val bufferOverflows: Long = 0,
    val hostOverdue: Boolean = false,
    val lastReadQuality: MonitorReadQuality? = null,
    val signedVelocityFormat: Boolean? = null,
)

/**
 * Packet size of the current monitor layout with signed firmware velocity per cable
 * (see [parseMonitorPacket]). Shorter legacy packets cannot drive the power-loss target.
 */
const val SIGNED_VELOCITY_MONITOR_PACKET_BYTES: Int = 26

/**
 * Raw monitor read journal the power-loss target drains (issue #1392). Single consumer.
 * Every read outcome is kept in order, including failed and rejected reads, so a consumer can
 * tell a clean run of samples from one with holes in it.
 */
interface PowerMonitorFeed {
    /** See [PowerMonitorSnapshot.signedVelocityFormat]. */
    val signedVelocityFormat: Boolean?

    /** Current time on the clock that stamps [MonitorReadObservation.endNs]. */
    fun nowNs(): Long

    /** Returns and clears the journal, with whether it dropped reads since the last drain. */
    fun drainBatch(): MonitorReadBatch
}

/** One drained slice of the read journal. [overflowed] means older reads were dropped. */
class MonitorReadBatch(
    val observations: List<MonitorReadObservation>,
    val overflowed: Boolean,
)

enum class MonitorReadQuality { OBSERVED, CLAMPED, REJECTED, MALFORMED, TIMEOUT, READ_FAILURE, CANCELLED }

data class MonitorReadToken(val epoch: Long, val ordinal: Long, val startNs: Long)

/**
 * One read outcome. [packet] is the decoder's raw interpretation (pre-substitution, pre-EMA);
 * consumers must check [quality] before trusting it. [packetBytes] is the payload size, 0 when
 * no payload was decoded.
 */
data class MonitorReadObservation(
    val token: MonitorReadToken,
    val endNs: Long,
    val packet: MonitorPacket?,
    val statusPresent: Boolean,
    val quality: MonitorReadQuality,
    val hostGap: Boolean,
    val packetBytes: Int = 0,
)

private val monitorClockOrigin = TimeSource.Monotonic.markNow()

/** Bounded single-consumer read journal; lock linearizes reset, completion, drain and lease reads. */
internal class PowerMonitorAcquisition(
    private val capacity: Int = 128,
    private val clockNs: () -> Long = { monitorClockOrigin.elapsedNow().inWholeNanoseconds },
) : PowerMonitorFeed {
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
    private var overflowSinceDrain = false
    private var lastPacketBytes: Int? = null
    private val boundNs = ValidatedPairedSample.MAX_SAMPLE_GAP_MS * 1_000_000L

    fun begin(): Long = lock.withLock {
        closeEpoch()
        generation++
        epoch = generation
        startedAt = clockNs()
        lastEnd = null
        lastQuality = null
        completed = 0
        rejected = 0
        gaps = 0
        overflows = 0
        // Reads of the closed epoch are history: they cannot be mistaken for this epoch's.
        pending.clear()
        overflowSinceDrain = false
        generation
    }

    fun start(expected: Long): MonitorReadToken? = lock.withLock {
        if (epoch != expected || token != null) null else MonitorReadToken(expected, completed + 1, clockNs()).also { token = it }
    }

    fun finish(
        read: MonitorReadToken?,
        quality: MonitorReadQuality,
        packet: MonitorPacket? = null,
        statusPresent: Boolean = false,
        packetBytes: Int = 0,
    ): Unit = lock.withLock {
        if (read != null && token === read && epoch == read.epoch) record(read, quality, packet, statusPresent, packetBytes)
    }

    private fun record(
        read: MonitorReadToken,
        quality: MonitorReadQuality,
        packet: MonitorPacket?,
        statusPresent: Boolean,
        packetBytes: Int = 0,
    ) {
        val end = clockNs()
        val gap = end - (lastEnd ?: startedAt) >= boundNs || end - read.startNs >= boundNs
        if (gap) gaps++
        if (quality != MonitorReadQuality.OBSERVED) rejected++
        if (pending.size == capacity) {
            pending.removeFirst()
            overflows++
            overflowSinceDrain = true
        }
        if (packet != null && packetBytes > 0) lastPacketBytes = packetBytes
        pending.addLast(MonitorReadObservation(read, end, packet, statusPresent, quality, gap, packetBytes))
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
    fun drain(): List<MonitorReadObservation> = drainBatch().observations

    override fun drainBatch(): MonitorReadBatch = lock.withLock {
        MonitorReadBatch(pending.toList(), overflowSinceDrain).also {
            pending.clear()
            overflowSinceDrain = false
        }
    }

    override val signedVelocityFormat: Boolean?
        get() = lock.withLock { lastPacketBytes?.let { it >= SIGNED_VELOCITY_MONITOR_PACKET_BYTES } }

    override fun nowNs(): Long = clockNs()

    fun snapshot(): PowerMonitorSnapshot = lock.withLock {
        PowerMonitorSnapshot(epoch, completed, rejected, gaps, overflows,
            hostOverdue = epoch != null && clockNs() - (lastEnd ?: startedAt) >= boundNs,
            lastReadQuality = lastQuality,
            signedVelocityFormat = lastPacketBytes?.let { it >= SIGNED_VELOCITY_MONITOR_PACKET_BYTES })
    }
}
