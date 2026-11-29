package com.devil.phoenixproject.data.ble

import com.devil.phoenixproject.util.BleConstants
import com.devil.phoenixproject.util.Constants
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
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
        assertFalse(monitor.snapshot().pairedSamplesValidated)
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
}
