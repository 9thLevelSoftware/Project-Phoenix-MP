package com.devil.phoenixproject.data.ble

import com.devil.phoenixproject.domain.model.HrMeasurement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HrmExternalHeartRateTest {

    @Test
    fun `external heart rate is live and recorded into the session summary`() {
        val manager = HrmBleManager()
        manager.startSessionRecording("session-1")

        manager.onExternalHeartRate(100)
        manager.onExternalHeartRate(120)

        assertTrue(manager.isExternalHeartRateActive.value)
        assertEquals(120, manager.hrMeasurement.value?.hr)
        val summary = manager.freezeSessionRecording("session-1")
        assertEquals(110, summary?.avgHeartRateBpm)
        assertEquals(120, summary?.maxHeartRateBpm)
        assertEquals(100, summary?.minHeartRateBpm)
    }

    @Test
    fun `external heart rate is ignored while a strap is connected`() {
        val manager = HrmBleManager()
        manager.setConnectedForTesting(true)

        manager.onExternalHeartRate(130)

        assertFalse(manager.isExternalHeartRateActive.value)
        assertNull(manager.hrMeasurement.value)
    }

    @Test
    fun `clearing external heart rate removes the live value`() {
        val manager = HrmBleManager()
        manager.onExternalHeartRate(90)

        manager.clearExternalHeartRate()

        assertFalse(manager.isExternalHeartRateActive.value)
        assertNull(manager.hrMeasurement.value)
    }

    @Test
    fun `non-positive external heart rate is ignored`() {
        val manager = HrmBleManager()

        manager.onExternalHeartRate(0)

        assertFalse(manager.isExternalHeartRateActive.value)
        assertNull(manager.hrMeasurement.value)
    }

    @Test
    fun `a stale strap packet does not end a cooldown fed by external heart rate`() {
        var now = 100_000L
        val manager = HrmBleManager(timeSource = { now })
        // A strap delivered a packet, then disconnected; the watch takes over.
        manager.processRrIntervals(HrMeasurement(hr = 150, contactDetected = true, rrIntervalsMs = emptyList()))
        now += 5_000L
        manager.startSessionRecording("watch-cooldown", "WORKING_SET")
        manager.onExternalHeartRate(150)
        manager.endSessionRecording("watch-cooldown")
        assertTrue(manager.isCooldownActive.value)

        now += 1_000L
        manager.onExternalHeartRate(140)
        manager.checkPacketAbsenceTimeout(now)

        assertTrue(manager.isCooldownActive.value)
        assertEquals(140, manager.hrMeasurement.value?.hr)
    }

    @Test
    fun `the baseline is the median heart rate of the last minute before the first set`() {
        var now = 0L
        val manager = HrmBleManager(timeSource = { now })
        manager.startBaseline()
        manager.onExternalHeartRate(160) // more than a minute before the first set: left out
        now = 30_000L
        listOf(70, 64, 61, 90).forEach {
            now += 10_000L
            manager.onExternalHeartRate(it)
        }

        manager.endBaseline()
        manager.onExternalHeartRate(150) // after the first set: left out

        assertEquals(67, manager.baselineHeartRate.value)
        manager.startSessionRecording("set-1")
        assertEquals(67, manager.freezeSessionRecording("set-1")?.baselineHeartRateBpm)
    }

    @Test
    fun `no heart rate before the first set gives no baseline`() {
        val manager = HrmBleManager()
        manager.startBaseline()
        manager.endBaseline()
        assertNull(manager.baselineHeartRate.value)
    }

    @Test
    fun `a watch-fed cooldown survives the gaps between watch samples`() {
        var now = 0L
        val manager = HrmBleManager(timeSource = { now })
        manager.startSessionRecording("set-1")
        manager.onExternalHeartRate(150)
        manager.freezeSessionRecording("set-1")
        manager.triggerCooldown("set-1")
        assertTrue(manager.isCooldownActive.value)

        now = 5_000L
        manager.checkPacketAbsenceTimeout(now)
        assertTrue(manager.isCooldownActive.value, "a watch reports every few seconds")

        now = 16_000L
        manager.checkPacketAbsenceTimeout(now)
        assertFalse(manager.isCooldownActive.value, "15 s of silence ends the cooldown")
        manager.cancelCooldown()
    }

    @Test
    fun `a fresh reading when the workout starts seeds the baseline for a quick first set`() {
        var now = 0L
        val manager = HrmBleManager(timeSource = { now })
        manager.onExternalHeartRate(72)
        now = 2_000L

        manager.startBaseline()
        manager.endBaseline()

        assertEquals(72, manager.baselineHeartRate.value)
    }
}
