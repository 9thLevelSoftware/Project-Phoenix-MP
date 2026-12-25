package com.devil.phoenixproject.data.ble

import com.devil.phoenixproject.util.BleConstants
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.CoroutineContext

/**
 * Tests for MetricPollingEngine job lifecycle and timeout handling using [CompositionGattFake].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MetricPollingEngineTest {

    @Test
    fun `raw read outcomes are ordered and unsupported even with prompt signed pairs`() = runTest {
        withConnectedEngine { engine, fake ->
            var tick = 0
            fake.monitorResponse = {
                ByteArray(16).also { bytes ->
                    bytes[0] = (++tick).toByte()
                    bytes[6] = tick.toByte()
                    bytes[12] = (-32).toByte()
                    bytes[13] = (-1).toByte()
                }
            }
            engine.startMonitorPolling(fake)
            advanceTimeBy(35)
            val reads = engine.powerMonitor.drain()
            assertEquals(listOf(1, 2, 3), reads.map { it.packet?.firmwareVelA })
            assertTrue(reads.all { it.packet?.firmwareVelB == -32 && !it.statusPresent })
            assertEquals(false, engine.powerMonitor.snapshot().signedVelocityFormat, "16-byte packets carry no signed velocity layout")
            fake.monitorReadFailure = IllegalStateException("read failed")
            advanceTimeBy(15)
            assertEquals(MonitorReadQuality.READ_FAILURE, engine.powerMonitor.drain().single().quality)
            engine.stopAll()
            assertNull(engine.powerMonitor.snapshot().epoch)
        }
    }

    @Test
    fun `26-byte monitor packets report the signed velocity format`() = runTest {
        withConnectedEngine { engine, fake ->
            var tick = 0
            fake.monitorResponse = {
                ByteArray(SIGNED_VELOCITY_MONITOR_PACKET_BYTES).also { bytes ->
                    bytes[0] = (++tick).toByte()
                    bytes[12] = 40
                }
            }
            engine.startMonitorPolling(fake)
            advanceTimeBy(35)
            assertTrue(engine.powerMonitor.drainBatch().observations.isNotEmpty())
            assertEquals(true, engine.powerMonitor.signedVelocityFormat)
            engine.stopAll()
            assertEquals(true, engine.powerMonitor.snapshot().signedVelocityFormat, "the known format outlives the poll")
        }
    }

    @Test
    fun `auxiliary polls leave a monitor turn within the freshness window`() = runTest {
        withConnectedEngine { engine, fake ->
            fake.operationDelayMs = 35L
            fake.virtualTimeMs = { testScheduler.currentTime }
            var tick = 0
            fake.monitorResponse = {
                ByteArray(SIGNED_VELOCITY_MONITOR_PACKET_BYTES).also { bytes ->
                    bytes[0] = (++tick).toByte()
                    bytes[12] = 40
                }
            }

            engine.startAll(fake)
            advanceTimeBy(1_500L)
            runCurrent()

            assertTrue(engine.diagnosticPollCount > 0, "diagnostic polling must continue")
            assertTrue(fake.reads.count { it == BleConstants.heuristicCharacteristic } > 0, "heuristic polling must continue")
            assertTrue(fake.monitorReadTimes.size > 8, "monitor polling must continue")
            val largestGap = fake.monitorReadTimes.zipWithNext().maxOf { (left, right) -> right - left }
            assertTrue(largestGap <= 100L, "monitor freshness gap was ${largestGap}ms")
        }
    }

    @Test
    fun `stop during monitor dispatch cannot leave an unowned polling job`() = runTest {
        val delegate = StandardTestDispatcher(testScheduler)
        var onDispatch: (() -> Unit)? = null
        val dispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                onDispatch?.also { onDispatch = null; it() }
                delegate.dispatch(context, block)
            }
        }
        val (engine, scope) = createTestEngine(dispatcher)
        val fake = CompositionGattFake(CompositionAdvertisement(), delegate)
        fake.connect()
        runCurrent()
        try {
            onDispatch = { engine.stopAll() }
            engine.startMonitorPolling(fake)
            runCurrent()
            assertFalse(engine.isJobActive(MetricPollingEngine.PollingType.MONITOR))
        } finally {
            engine.stopAll()
            fake.close()
            scope.cancel()
        }
    }

    private fun createTestEngine(
        dispatcher: CoroutineDispatcher,
        onConnectionLost: suspend () -> Unit = {},
        onDiagnosticData: (DiagnosticPacket) -> Unit = {},
        onMetric: (com.devil.phoenixproject.domain.model.WorkoutMetric) -> Unit = {},
        monotonicNowMs: () -> Long = { 0L },
        publish: Boolean = true,
    ): Pair<MetricPollingEngine, CoroutineScope> {
        val testScope = CoroutineScope(SupervisorJob() + dispatcher)
        val engine = MetricPollingEngine(
            scope = testScope,
            bleQueue = BleOperationQueue(),
            monitorProcessor = MonitorDataProcessor(),
            handleDetector = HandleStateDetector(),
            onMetricEmit = { onMetric(it); publish },
            onHeuristicData = {},
            onConnectionLost = { _, notice, _ ->
                (notice as? PollingLossNotice)?.let { pending -> pending.snapshot?.let { pending.attempt?.accept(it) } }
                onConnectionLost()
            },
            onDiagnosticData = onDiagnosticData,
            isDebugBuild = { false },
            monotonicNowMs = monotonicNowMs,
        )
        return engine to testScope
    }

    private suspend fun TestScope.withConnectedEngine(
        onConnectionLost: suspend () -> Unit = {},
        onDiagnosticData: (DiagnosticPacket) -> Unit = {},
        onMetric: (com.devil.phoenixproject.domain.model.WorkoutMetric) -> Unit = {},
        publish: Boolean = true,
        block: suspend (MetricPollingEngine, CompositionGattFake) -> Unit,
    ) {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val (engine, testScope) = createTestEngine(
            dispatcher = dispatcher,
            onConnectionLost = onConnectionLost,
            onDiagnosticData = onDiagnosticData,
            onMetric = onMetric,
            publish = publish,
            // Virtual time drives the #1490 loss window exactly like the read timeouts.
            monotonicNowMs = { testScheduler.currentTime },
        )
        val fake = CompositionGattFake(CompositionAdvertisement(), dispatcher)
        fake.connect()
        runCurrent()
        try {
            block(engine, fake)
        } finally {
            engine.stopAll()
            fake.close()
            testScope.cancel()
            runCurrent()
        }
    }

    // =========================================================================
    // Job Lifecycle Tests (4 tests)
    // =========================================================================

    @Test
    fun `startAll starts all 4 polling jobs`() = runTest {
        withConnectedEngine { engine, fake ->
            engine.startAll(fake)
            runCurrent()

            assertTrue(
                engine.isJobActive(MetricPollingEngine.PollingType.MONITOR),
                "Monitor job should be active",
            )
            assertTrue(
                engine.isJobActive(MetricPollingEngine.PollingType.DIAGNOSTIC),
                "Diagnostic job should be active",
            )
            assertTrue(
                engine.isJobActive(MetricPollingEngine.PollingType.HEURISTIC),
                "Heuristic job should be active",
            )
            assertTrue(
                engine.isJobActive(MetricPollingEngine.PollingType.HEARTBEAT),
                "Heartbeat job should be active",
            )
        }
    }

    @Test
    fun `stopAll cancels all 4 polling jobs`() = runTest {
        withConnectedEngine { engine, fake ->
            engine.startAll(fake)
            runCurrent()

            engine.stopAll()
            runCurrent()

            assertFalse(
                engine.isJobActive(MetricPollingEngine.PollingType.MONITOR),
                "Monitor job should be cancelled",
            )
            assertFalse(
                engine.isJobActive(MetricPollingEngine.PollingType.DIAGNOSTIC),
                "Diagnostic job should be cancelled",
            )
            assertFalse(
                engine.isJobActive(MetricPollingEngine.PollingType.HEURISTIC),
                "Heuristic job should be cancelled",
            )
            assertFalse(
                engine.isJobActive(MetricPollingEngine.PollingType.HEARTBEAT),
                "Heartbeat job should be cancelled",
            )
        }
    }

    @Test
    fun `stopAll resets diagnostic counters`() = runTest {
        withConnectedEngine { engine, fake ->
            engine.startAll(fake)
            advanceTimeBy(100)
            runCurrent()
            assertTrue(
                engine.diagnosticPollCount > 0,
                "diagnosticPollCount should be > 0 before stopAll",
            )
            assertNotNull(engine.lastDiagnosticFaults, "lastDiagnosticFaults should be populated")

            engine.stopAll()

            assertEquals(0L, engine.diagnosticPollCount, "diagnosticPollCount should be reset to 0")
            assertNull(engine.lastDiagnosticFaults, "lastDiagnosticFaults should be null")
        }
    }

    @Test
    fun `startMonitorPolling cancels previous job before starting new`() = runTest {
        withConnectedEngine { engine, fake ->
            engine.startMonitorPolling(fake)
            advanceTimeBy(50)
            runCurrent()
            assertTrue(
                engine.isJobActive(MetricPollingEngine.PollingType.MONITOR),
                "First monitor job should be active",
            )
            val readsBeforeRestart = fake.reads.size

            engine.startMonitorPolling(fake)
            advanceTimeBy(50)
            runCurrent()
            assertTrue(
                engine.isJobActive(MetricPollingEngine.PollingType.MONITOR),
                "New monitor job should be active",
            )
            assertTrue(fake.reads.size > readsBeforeRestart, "Restarted monitor job should keep polling")
        }
    }

    // =========================================================================
    // Conditional Restart (5 tests)
    // =========================================================================

    @Test
    fun `restartAll starts monitor unconditionally`() = runTest {
        withConnectedEngine { engine, fake ->
            assertFalse(engine.isJobActive(MetricPollingEngine.PollingType.MONITOR))

            engine.restartAll(fake)
            runCurrent()

            assertTrue(
                engine.isJobActive(MetricPollingEngine.PollingType.MONITOR),
                "Monitor job should be started",
            )
        }
    }

    @Test
    fun `restartAll skips diagnostic if already active`() = runTest {
        withConnectedEngine { engine, fake ->
            engine.startAll(fake)
            advanceTimeBy(100)
            runCurrent()

            assertTrue(
                engine.isJobActive(MetricPollingEngine.PollingType.DIAGNOSTIC),
                "Diagnostic should be active before restart",
            )
            val countBeforeRestart = engine.diagnosticPollCount
            assertTrue(countBeforeRestart >= 1L)

            engine.restartAll(fake)
            runCurrent()

            assertTrue(
                engine.isJobActive(MetricPollingEngine.PollingType.DIAGNOSTIC),
                "Diagnostic should still be active",
            )
            assertTrue(
                engine.diagnosticPollCount >= countBeforeRestart,
                "restartAll must not reset diagnosticPollCount by restarting an active diagnostic loop",
            )
        }
    }

    @Test
    fun `restartAll restarts diagnostic if not active`() = runTest {
        withConnectedEngine { engine, fake ->
            engine.startAll(fake)
            runCurrent()
            engine.stopAll()
            runCurrent()
            assertFalse(
                engine.isJobActive(MetricPollingEngine.PollingType.DIAGNOSTIC),
                "Diagnostic should be inactive",
            )

            engine.restartAll(fake)
            runCurrent()

            assertTrue(
                engine.isJobActive(MetricPollingEngine.PollingType.DIAGNOSTIC),
                "Diagnostic should be restarted",
            )
        }
    }

    @Test
    fun `restartAll skips heartbeat if already active`() = runTest {
        withConnectedEngine { engine, fake ->
            engine.startAll(fake)
            advanceTimeBy(2_100L)
            runCurrent()

            assertTrue(
                engine.isJobActive(MetricPollingEngine.PollingType.HEARTBEAT),
                "Heartbeat should be active before restart",
            )
            assertEquals(
                1,
                fake.writes.count { it.characteristic == BleConstants.txCharacteristic },
                "First heartbeat should have fired at ~2010ms",
            )

            engine.restartAll(fake)
            advanceTimeBy(1_950L)
            runCurrent()

            assertTrue(
                engine.isJobActive(MetricPollingEngine.PollingType.HEARTBEAT),
                "Heartbeat should still be active",
            )
            assertEquals(
                2,
                fake.writes.count { it.characteristic == BleConstants.txCharacteristic },
                "Existing heartbeat cadence should continue without resetting the 2000ms timer",
            )
        }
    }

    @Test
    fun `restartAll restarts heartbeat if not active`() = runTest {
        withConnectedEngine { engine, fake ->
            engine.startAll(fake)
            runCurrent()
            engine.stopAll()
            runCurrent()
            assertFalse(
                engine.isJobActive(MetricPollingEngine.PollingType.HEARTBEAT),
                "Heartbeat should be inactive",
            )

            engine.restartAll(fake)
            runCurrent()

            assertTrue(
                engine.isJobActive(MetricPollingEngine.PollingType.HEARTBEAT),
                "Heartbeat should be restarted",
            )
        }
    }

    // =========================================================================
    // Timeout Disconnect - POLL-03 (3 tests)
    // =========================================================================

    @Test
    fun `queued loss from old monitor does not fire after restart on same peripheral`() = runTest {
        var losses = 0
        withConnectedEngine(onConnectionLost = { losses++ }) { engine, fake ->
            val diagnostics = BleFirstLossDiagnostics()
            val attempt = diagnostics.beginAttempt()
            engine.lossAttempt = attempt
            fake.readGate = CompletableDeferred()
            engine.startMonitorPolling(fake)
            // Enter the fifth read; its timeout is already queued at t=7700.
            advanceTimeBy(6201)
            runCurrent()
            launch {
                delay(1499)
                engine.startMonitorPolling(fake)
                attempt.loss(BleLossSource.PERIPHERAL, 7701)
            }
            runCurrent() // queue restart after the fifth timeout, before its loss callback
            advanceTimeBy(1499)
            runCurrent()
            assertEquals(BleLossSource.PERIPHERAL, diagnostics.latest()?.source)
            assertEquals(0, losses, "A restarted monitor owns the connection, not the queued old loss")
            assertTrue(engine.isJobActive(MetricPollingEngine.PollingType.MONITOR))
        }
    }

    @Test
    fun `consecutive timeouts trigger disconnect after MAX_CONSECUTIVE_TIMEOUTS`() = runTest {
        var connectionLostCalled = false
        withConnectedEngine(onConnectionLost = { connectionLostCalled = true }) { engine, fake ->
            val diagnostics = BleFirstLossDiagnostics()
            engine.lossAttempt = diagnostics.beginAttempt()
            fake.readGate = CompletableDeferred()
            engine.startMonitorPolling(fake)

            advanceTimeBy(7_700L)
            runCurrent()

            assertTrue(
                connectionLostCalled,
                "onConnectionLost should be called after MAX_CONSECUTIVE_TIMEOUTS",
            )
            assertEquals(BleLossSource.POLLING, diagnostics.latest()?.source)
            assertEquals(MonitorPhase.AWAITING_RETURN, diagnostics.latest()?.firstFailedMonitor?.phase)
            assertEquals(5, diagnostics.latest()?.timeouts)
            assertEquals(0, diagnostics.latest()?.errors)
        }
    }

    @Test
    fun `successful read resets consecutive timeout counter`() = runTest {
        var connectionLostCalled = false
        withConnectedEngine(onConnectionLost = { connectionLostCalled = true }) { engine, fake ->
            fake.readGate = CompletableDeferred()
            engine.startMonitorPolling(fake)

            // 4 timeouts (MAX - 1), then enter the 5th read waiting on readGate.
            advanceTimeBy(4 * 1550L + 50L)
            runCurrent()
            assertFalse(connectionLostCalled, "onConnectionLost should NOT fire before MAX_CONSECUTIVE_TIMEOUTS")

            // Complete the in-flight read cleanly and arm a fresh gate for subsequent reads.
            val nextGate = CompletableDeferred<Unit>()
            val completedGate = fake.readGate!!
            fake.readGate = nextGate
            completedGate.complete(Unit)
            runCurrent()

            // 4 more timeouts (still below threshold because the successful read reset the counter).
            advanceTimeBy(4 * 1550L)
            runCurrent()

            assertFalse(
                connectionLostCalled,
                "onConnectionLost should NOT fire - counter was reset by successful read",
            )
        }
    }

    @Test
    fun `timeout counter does not trigger at MAX minus 1`() = runTest {
        var connectionLostCalled = false
        withConnectedEngine(onConnectionLost = { connectionLostCalled = true }) { engine, fake ->
            fake.readGate = CompletableDeferred()
            engine.startMonitorPolling(fake)

            advanceTimeBy(4 * 1550L)
            runCurrent()

            assertFalse(connectionLostCalled, "onConnectionLost should NOT fire at MAX-1")
        }
    }

    @Test
    fun `mixed timeouts and errors report the real monitor streak`() = runTest {
        var losses = 0
        withConnectedEngine(onConnectionLost = { losses++ }) { engine, fake ->
            val diagnostics = BleFirstLossDiagnostics()
            engine.lossAttempt = diagnostics.beginAttempt()
            fake.readGate = CompletableDeferred()
            engine.startMonitorPolling(fake)
            advanceTimeBy(3101)
            fake.monitorReadFailure = IllegalStateException("private address")
            advanceTimeBy(300)
            runCurrent()
            // Issue #1490: five fast failures alone no longer drop the trainer.
            assertEquals(0, losses)
            // Still no successful read once the loss window has passed: the streak is lost.
            advanceTimeBy(4_300)
            runCurrent()
            assertEquals(1, losses)
            val loss = assertNotNull(diagnostics.latest())
            assertEquals(2, loss.timeouts)
            assertTrue(loss.errors > 3, "errors kept counting through the window: ${loss.errors}")
            assertEquals("other", loss.errorCategory)
            assertFalse(loss.toString().contains("private"))
        }
    }

    @Test
    fun `fast read errors that recover keep the trainer and only sustained silence drops it`() = runTest {
        // Issue #1490: while the phone's radio re-arranges for earbuds, monitor reads can fail
        // fast for a moment. Before this fix five such errors dropped the trainer in ~300 ms.
        var losses = 0
        withConnectedEngine(onConnectionLost = { losses++ }) { engine, fake ->
            fake.monitorReadFailure = IllegalStateException("gatt busy")
            engine.startMonitorPolling(fake)
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(0, losses, "a one-second error burst must not drop the trainer")

            fake.monitorReadFailure = null
            advanceTimeBy(500)
            runCurrent()
            assertEquals(0, losses)
            assertTrue(engine.isJobActive(MetricPollingEngine.PollingType.MONITOR))

            // The window restarts at the last successful read (t~1500), not at polling start.
            fake.monitorReadFailure = IllegalStateException("gatt busy")
            advanceTimeBy(7_300)
            runCurrent()
            assertEquals(0, losses, "still inside the window since the last successful read")
            advanceTimeBy(400)
            runCurrent()
            assertEquals(1, losses, "sustained failure past the window is a loss")
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(1, losses, "the loss is reported once")
        }
    }

    @Test
    fun `a refused publication counts as a good read but not a published sample`() = runTest {
        var offers = 0
        withConnectedEngine(onMetric = { offers++ }, publish = false) { engine, fake ->
            val d = BleFirstLossDiagnostics { testScheduler.currentTime }
            val a = d.beginAttempt(); engine.lossAttempt = a
            fake.monitorData = monitorPacket(10L)
            engine.startMonitorPolling(fake); advanceTimeBy(100); runCurrent()
            assertTrue(offers > 0); assertNull(d.latest()); assertNull(a.snapshot(100)!!.record.firstFailedMonitor)
            a.discardPending(); fake.readGate = CompletableDeferred(); advanceTimeBy(8_000); runCurrent()
            val r = d.export().single(); val failure = assertNotNull(r.firstFailedMonitor)
            assertEquals(5, r.timeouts); assertEquals(0, r.errors)
            assertNotNull(failure.lastSuccessUptimeMs); assertNull(failure.lastPublicationUptimeMs)
            assertEquals("NOT_EMITTED", failure.progress?.marker)
        }
    }

    @Test
    fun `an older monitor sample from a late read is not published`() = runTest {
        // Issue #1490 trace: a read that timed out completed later and answered a newer read
        // with its old sample. The link is alive, but the old sample must not be republished.
        val emitted = mutableListOf<Long>()
        withConnectedEngine(onMetric = { emitted += it.ticks }) { engine, fake ->
            var gate = CompletableDeferred<Unit>()
            fake.readGate = gate
            engine.startMonitorPolling(fake)
            advanceTimeBy(20)
            runCurrent()
            for (ticks in listOf(100L, 50L, 200L)) {
                fake.monitorData = monitorPacket(ticks)
                val released = gate
                gate = CompletableDeferred()
                fake.readGate = gate
                released.complete(Unit)
                advanceTimeBy(20)
                runCurrent()
            }
            assertEquals(listOf(100L, 200L), emitted)
        }
    }

    @Test
    fun `monitor tick order rejects older samples and survives wrap and a new timeline`() {
        val order = MonitorTickOrder()
        assertTrue(order.accept(1_000L))
        assertTrue(order.accept(1_000L), "the same sample read twice still passes")
        assertFalse(order.accept(999L), "an older sample is stale")
        assertTrue(order.accept(1_001L))

        // The 32-bit counter wraps: zero follows 0xFFFFFFFF.
        val wrapping = MonitorTickOrder()
        assertTrue(wrapping.accept(0xFFFF_FFF0L))
        assertTrue(wrapping.accept(5L))
        assertFalse(wrapping.accept(0xFFFF_FFF8L))

        // A run of older samples is a new firmware timeline, not a late read: resync to it.
        val restarted = MonitorTickOrder()
        assertTrue(restarted.accept(50_000L))
        assertFalse(restarted.accept(10L))
        assertFalse(restarted.accept(20L))
        assertTrue(restarted.accept(30L))
        assertTrue(restarted.accept(40L))
        assertFalse(restarted.accept(35L))
    }

    private fun monitorPacket(ticks: Long): ByteArray = ByteArray(16).also { bytes ->
        bytes[0] = (ticks and 0xFF).toByte()
        bytes[1] = ((ticks shr 8) and 0xFF).toByte()
        bytes[2] = ((ticks shr 16) and 0xFF).toByte()
        bytes[3] = ((ticks shr 24) and 0xFF).toByte()
    }

    @Test
    fun `parseDiagnosticData emits parsed diagnostic packet`() = runTest {
        var emitted: DiagnosticPacket? = null
        val dispatcher = StandardTestDispatcher(testScheduler)
        val (engine, testScope) = createTestEngine(
            dispatcher = dispatcher,
            onDiagnosticData = { packet -> emitted = packet },
        )
        try {
            val data = ByteArray(18)
            data[0] = 0x2A
            data[4] = 0x04
            data[12] = 25

            engine.parseDiagnosticData(data)

            val packet = emitted
            assertTrue(packet != null, "Diagnostic packet should be emitted")
            assertEquals(42L, packet.runtimeSeconds)
            assertEquals(4, packet.faultWords[0])
            assertEquals(25, packet.temperatures[0])
            assertTrue(packet.receivedAtMillis > 0L)
        } finally {
            testScope.cancel()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `startMonitorPolling forAutoStart followed synchronously by handleDetector disable keeps handleDetector disabled`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val handleDetector = HandleStateDetector()
        val engine = MetricPollingEngine(
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            bleQueue = BleOperationQueue(),
            monitorProcessor = MonitorDataProcessor(),
            handleDetector = handleDetector,
            onMetricEmit = { true },
            onHeuristicData = {},
            onConnectionLost = { _, _, _ -> },
            isDebugBuild = { false },
            // Host tests have no android.os.SystemClock; use the scheduler's virtual time.
            monotonicNowMs = { testScheduler.currentTime },
        )
        val fake = CompositionGattFake(CompositionAdvertisement(), dispatcher)

        engine.startMonitorPolling(fake, forAutoStart = true)
        handleDetector.disable()
        runCurrent()

        assertFalse(
            handleDetector.isEnabled,
            "Deferred startMonitorPolling(forAutoStart=true) must not re-enable handleDetector after synchronous disable()",
        )

        engine.stopAll()
        runCurrent()
    }
}
