package com.devil.phoenixproject.data.ble

import com.devil.phoenixproject.util.BleConstants
import com.devil.phoenixproject.util.Constants
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PowerMonitorAcquisitionTest {
    @Test
    fun pendingReadExpiresAtBoundaryWithoutANewPacket() {
        var now = 0L
        val monitor = PowerMonitorAcquisition(capacity = 1) { now }
        val epoch = monitor.begin()
        val first = assertNotNull(monitor.start(epoch))
        now = 99_999_999
        assertFalse(monitor.snapshot().hostOverdue)
        now++
        assertTrue(monitor.snapshot().hostOverdue)
        monitor.finish(first, MonitorReadQuality.TIMEOUT)
        assertTrue(monitor.drain().single().hostGap)
        monitor.finish(first, MonitorReadQuality.OBSERVED) // duplicate completion
        assertEquals(1L, monitor.snapshot().completedReads)
        monitor.finish(monitor.start(epoch), MonitorReadQuality.MALFORMED)
        monitor.finish(monitor.start(epoch), MonitorReadQuality.REJECTED)
        assertEquals(1L, monitor.snapshot().bufferOverflows)
        assertEquals(1L, monitor.snapshot().hostGaps)
        assertEquals(3L, monitor.snapshot().rejectedReads)
        assertNull(monitor.snapshot().signedVelocityFormat, "no decoded packet, no known format")
    }

    @Test
    fun replacementEpochRejectsLateCallbacksAndOldJobTeardown() {
        val monitor = PowerMonitorAcquisition()
        val old = monitor.begin()
        val abandoned = assertNotNull(monitor.start(old))
        monitor.stop()
        assertEquals(MonitorReadQuality.CANCELLED, monitor.drain().single().quality)
        val replacement = monitor.begin()
        val read = assertNotNull(monitor.start(replacement))
        monitor.finish(abandoned, MonitorReadQuality.OBSERVED)
        monitor.end(old)
        assertEquals(replacement, monitor.snapshot().epoch)
        assertEquals(0L, monitor.snapshot().completedReads)
        monitor.finish(read, MonitorReadQuality.READ_FAILURE)
        assertEquals(read, monitor.drain().single().token)
        assertEquals(1L, read.ordinal)
    }

    @Test
    fun clampingAndRejectionAreReportedWithoutChangingDisplayRecovery() {
        val processor = MonitorDataProcessor(timeProvider = { 42L })
        val packet = MonitorPacket(1, 5f, 4f, 2f, 3f, 0, 30, -90)
        val outcomes = mutableListOf<MonitorReadQuality>()
        val baseline = assertNotNull(processor.processObserved(packet) { outcomes.add(it) })
        assertEquals(packet.posA, baseline.positionA)
        val outsidePositionRange = BleConstants.Thresholds.MAX_POSITION + 1f
        val clamped = assertNotNull(processor.processObserved(packet.copy(posA = outsidePositionRange)) { outcomes.add(it) })
        assertEquals(baseline.positionA, clamped.positionA)
        val rejected = processor.processObserved(packet.copy(loadB = Constants.MAX_WEIGHT_PER_CABLE_KG + 1f)) { outcomes.add(it) }
        assertEquals(null, rejected)
        assertEquals(listOf(MonitorReadQuality.OBSERVED, MonitorReadQuality.CLAMPED, MonitorReadQuality.REJECTED), outcomes)
    }

    @Test
    fun signedVelocityFormatFollowsThePacketSizeAndSurvivesAPollRestart() {
        val monitor = PowerMonitorAcquisition()
        val packet = MonitorPacket(1, 5f, 4f, 2f, 3f, 0, 30, -90)
        val epoch = monitor.begin()
        assertNull(monitor.signedVelocityFormat)
        monitor.finish(monitor.start(epoch), MonitorReadQuality.OBSERVED, packet, packetBytes = 16)
        assertEquals(false, monitor.signedVelocityFormat, "a 16-byte packet has no signed velocity layout")
        monitor.finish(monitor.start(epoch), MonitorReadQuality.OBSERVED, packet, packetBytes = SIGNED_VELOCITY_MONITOR_PACKET_BYTES)
        assertEquals(true, monitor.signedVelocityFormat)
        // A failed read carries no payload and does not change the known format.
        monitor.finish(monitor.start(epoch), MonitorReadQuality.TIMEOUT)
        assertEquals(true, monitor.snapshot().signedVelocityFormat)
        monitor.begin()
        assertEquals(true, monitor.signedVelocityFormat, "a poll restart keeps the known format")
    }

    @Test
    fun drainBatchReportsDroppedReadsOnce() {
        var now = 0L
        val monitor = PowerMonitorAcquisition(capacity = 2) { now }
        val epoch = monitor.begin()
        repeat(3) {
            now += 10_000_000L
            monitor.finish(monitor.start(epoch), MonitorReadQuality.OBSERVED)
        }
        val first = monitor.drainBatch()
        assertEquals(listOf(2L, 3L), first.observations.map { it.token.ordinal }, "the oldest read was dropped")
        assertTrue(first.overflowed)
        val second = monitor.drainBatch()
        assertTrue(second.observations.isEmpty())
        assertFalse(second.overflowed, "the overflow is reported with the slice that followed it only")
        assertEquals(now, monitor.nowNs())
    }
}
