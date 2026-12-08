package com.devil.phoenixproject.data.ble

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.devil.phoenixproject.data.repository.ConnectionLogRepository

class BleFirstLossDiagnosticsTest {
    @Test
    fun `superseding polling discards pending observation before peripheral loss`() {
        val diagnostics = BleFirstLossDiagnostics()
        val attempt = diagnostics.beginAttempt()
        val old = attempt.snapshot(10)!!
        attempt.discardPending()
        attempt.loss(BleLossSource.PERIPHERAL, 20)
        attempt.accept(old)
        assertEquals(BleLossSource.PERIPHERAL, diagnostics.latest()?.source)
        assertEquals(20, diagnostics.latest()?.lossAt)
    }

    @Test
    fun `peripheral observation before polling remains first`() {
        val diagnostics = BleFirstLossDiagnostics()
        val attempt = diagnostics.beginAttempt()
        attempt.loss(BleLossSource.PERIPHERAL, 10)
        assertNull(attempt.snapshot(20))
        assertEquals(BleLossSource.PERIPHERAL, diagnostics.latest()?.source)
    }

    @Test
    fun `pending polling snapshot is immutable and polling observation wins over later peripheral`() {
        val diagnostics = BleFirstLossDiagnostics()
        val attempt = diagnostics.beginAttempt()
        attempt.ready(10)
        attempt.success(20)
        attempt.timeout()
        attempt.error(IllegalArgumentException())
        val pending = attempt.snapshot(30)!!
        attempt.success(40)
        attempt.accept(pending)
        val record = diagnostics.latest()!!
        assertEquals(1, record.timeouts)
        assertEquals(1, record.errors)
        assertEquals("invalid_argument", record.errorCategory)
        assertEquals(10, record.readyAt)
        assertEquals(20, record.lastSuccessAt)
        assertEquals(30, record.lossAt)

        val next = diagnostics.beginAttempt()
        val laterPolling = next.snapshot(50)!!
        next.loss(BleLossSource.PERIPHERAL, 60)
        next.accept(laterPolling)
        assertEquals(BleLossSource.POLLING, diagnostics.latest()!!.source)
    }

    @Test
    fun `clear and disable invalidate pending polling snapshots`() {
        val diagnostics = BleFirstLossDiagnostics()
        val attempt = diagnostics.beginAttempt()
        val beforeClear = attempt.snapshot(1)!!
        diagnostics.clear()
        attempt.accept(beforeClear)
        assertNull(diagnostics.latest())
        val beforeDisable = attempt.snapshot(2)!!
        diagnostics.setEnabled(false)
        diagnostics.setEnabled(true)
        attempt.accept(beforeDisable)
        assertNull(diagnostics.latest())
    }
    @Test
    fun `settings clear and disable control diagnostics`() {
        val logs = ConnectionLogRepository()
        val attempt = logs.firstLossDiagnostics.beginAttempt()
        attempt.loss(BleLossSource.POLLING, 1)
        logs.clearAll()
        assertTrue(logs.firstLossDiagnostics.export().isEmpty())
        attempt.loss(BleLossSource.PERIPHERAL, 2)
        assertEquals(1, logs.firstLossDiagnostics.export().size)
        logs.clearAll()
        logs.setEnabled(false)
        logs.firstLossDiagnostics.beginAttempt().loss(BleLossSource.PERIPHERAL, 2)
        assertTrue(logs.firstLossDiagnostics.export().isEmpty())
        logs.setEnabled(true)
        logs.firstLossDiagnostics.beginAttempt().loss(BleLossSource.PERIPHERAL, 3)
        assertEquals(1, logs.firstLossDiagnostics.export().size)
    }

    @Test
    fun `clear keeps existing connection capable of recording a fresh loss`() {
        val logs = ConnectionLogRepository()
        val attempt = logs.firstLossDiagnostics.beginAttempt()
        attempt.ready(10)
        attempt.timeout()
        logs.clearAll()
        attempt.loss(BleLossSource.PERIPHERAL, 20)
        val record = logs.firstLossDiagnostics.latest()!!
        assertEquals(20, record.lossAt)
        assertEquals(0, record.timeouts)
        assertNull(record.readyAt)
    }

    @Test
    fun `reenabling records a fresh loss on the existing connection`() {
        val logs = ConnectionLogRepository()
        val attempt = logs.firstLossDiagnostics.beginAttempt()
        attempt.timeout()
        logs.setEnabled(false)
        attempt.loss(BleLossSource.POLLING, 10)
        logs.setEnabled(true)
        attempt.loss(BleLossSource.PERIPHERAL, 20)
        val record = logs.firstLossDiagnostics.latest()!!
        assertEquals(20, record.lossAt)
        assertEquals(0, record.timeouts)
    }

    @Test
    fun `records have distinct locally generated attempt identifiers`() {
        val diagnostics = BleFirstLossDiagnostics()
        diagnostics.beginAttempt().loss(BleLossSource.POLLING, 1)
        diagnostics.beginAttempt().loss(BleLossSource.PERIPHERAL, 2)
        val records = diagnostics.export()
        assertTrue(records[0].attemptId != records[1].attemptId)
    }
    @Test
    fun `first observed loss wins even when later observation has earlier timestamp`() {
        val diagnostics = BleFirstLossDiagnostics()
        val attempt = diagnostics.beginAttempt()
        attempt.loss(BleLossSource.PERIPHERAL, 20)
        attempt.loss(BleLossSource.POLLING, 10)
        assertEquals(BleLossSource.PERIPHERAL, diagnostics.latest()?.source)
        assertEquals(20, diagnostics.latest()?.lossAt)
    }

    @Test
    fun `settings log export retains only bounded sanitized snapshots`() {
        val logs = ConnectionLogRepository()
        repeat(25) { index ->
            logs.firstLossDiagnostics.beginAttempt().apply {
                error(IllegalStateException("device-secret"))
                loss(BleLossSource.PERIPHERAL, index.toLong())
            }
        }
        val export = logs.exportAsText()
        assertEquals(20, logs.firstLossDiagnostics.export().size)
        assertTrue(export.contains("source=PERIPHERAL"))
        assertTrue(!export.contains("device-secret"))
    }
    @Test
    fun `mixed failures preserve first loss and sanitize error`() {
        val diagnostics = BleFirstLossDiagnostics()
        val attempt = diagnostics.beginAttempt()
        attempt.ready(10)
        attempt.success(20)
        attempt.timeout()
        attempt.error(IllegalStateException("secret device address"))
        attempt.timeout()
        attempt.error(RuntimeException("secret"))
        attempt.timeout()
        attempt.loss(BleLossSource.POLLING, 30)
        attempt.loss(BleLossSource.PERIPHERAL, 40)
        val record = diagnostics.latest()!!
        assertEquals(BleLossSource.POLLING, record.source)
        assertEquals(3, record.timeouts)
        assertEquals(2, record.errors)
        assertEquals("other", record.errorCategory)
        assertEquals(10, record.readyAt)
        assertEquals(20, record.lastSuccessAt)
        assertEquals(30, record.lossAt)
        assertTrue(!record.toString().contains("secret"))
    }

    @Test
    fun `success resets streak and peripheral loss wins`() {
        val diagnostics = BleFirstLossDiagnostics()
        val attempt = diagnostics.beginAttempt()
        attempt.timeout()
        attempt.error(Exception())
        attempt.success(5)
        attempt.loss(BleLossSource.PERIPHERAL, 6)
        attempt.timeout()
        attempt.loss(BleLossSource.POLLING, 7)
        assertEquals(0, diagnostics.latest()!!.timeouts)
        assertEquals(0, diagnostics.latest()!!.errors)
        assertEquals(BleLossSource.PERIPHERAL, diagnostics.latest()!!.source)
        diagnostics.beginAttempt()
        assertNull(diagnostics.latest())
    }

    @Test
    fun `peripheral loss keeps the disconnect status`() {
        val diagnostics = BleFirstLossDiagnostics()
        diagnostics.beginAttempt().loss(BleLossSource.PERIPHERAL, 10, "Connection Limit Reached")
        assertEquals("Connection Limit Reached", diagnostics.latest()?.disconnectStatus)
    }

    @Test
    fun `peripheral status is attached to a pending polling observation`() {
        val diagnostics = BleFirstLossDiagnostics()
        val attempt = diagnostics.beginAttempt()
        attempt.timeout()
        attempt.snapshot(10)!!
        attempt.loss(BleLossSource.PERIPHERAL, 20, "Timeout")
        val record = diagnostics.latest()!!
        assertEquals(BleLossSource.POLLING, record.source)
        assertEquals(10, record.lossAt)
        assertEquals("Timeout", record.disconnectStatus)
    }

    @Test
    fun `kable failures get their own categories`() {
        val diagnostics = BleFirstLossDiagnostics()
        val attempt = diagnostics.beginAttempt()
        attempt.error(com.juul.kable.NotConnectedException("peripheral 00:11:22"))
        attempt.loss(BleLossSource.POLLING, 1)
        assertEquals("not_connected", diagnostics.latest()?.errorCategory)
    }

    @Test
    fun `accepted polling loss keeps the link state`() {
        val diagnostics = BleFirstLossDiagnostics()
        val attempt = diagnostics.beginAttempt()
        repeat(5) { attempt.timeout() }
        val pending = attempt.snapshot(10)!!
        attempt.accept(pending, "connected")
        val record = diagnostics.latest()!!
        assertEquals(BleLossSource.POLLING, record.source)
        assertEquals("connected", record.linkStateAtLoss)
    }
}
