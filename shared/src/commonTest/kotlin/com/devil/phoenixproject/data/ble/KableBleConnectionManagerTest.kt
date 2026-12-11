package com.devil.phoenixproject.data.ble

import com.devil.phoenixproject.data.repository.ConnectionLogRepository
import com.devil.phoenixproject.data.repository.ReconnectionRequest
import com.devil.phoenixproject.data.repository.ScannedDevice
import com.devil.phoenixproject.domain.model.ConnectionState
import com.juul.kable.Advertisement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * Tests for KableBleConnectionManager callback routing and state management.
 */
class KableBleConnectionManagerTest {

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `new scan during polling loss disconnect suppresses stale reconnect`() = pollingLossReconnect(newScan = true)

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `polling loss reconnects when lifecycle remains owned`() = pollingLossReconnect(newScan = false)

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `restarted monitor suppresses queued polling diagnostic`() = pollingLossReconnect(newScan = false, restartMonitor = true)

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `peripheral loss while polling loss callback is queued reconnects once`() =
        pollingLossReconnect(newScan = false, peripheralDuringCallback = true)

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `independent peripheral loss records its own origin and reconnects once`() =
        pollingLossReconnect(newScan = false, independentPeripheral = true)

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `timeout polling loss tears down and reconnects once`() =
        pollingLossReconnect(newScan = false, fault = "timeout")

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `mixed polling loss tears down and reconnects once`() =
        pollingLossReconnect(newScan = false, fault = "mixed")

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun pollingLossReconnect(
        newScan: Boolean,
        restartMonitor: Boolean = false,
        peripheralDuringCallback: Boolean = false,
        independentPeripheral: Boolean = false,
        fault: String = "exception",
    ) = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val advertisement = CompositionAdvertisement()
        val fake = CompositionGattFake(advertisement, dispatcher)
        val requests = mutableListOf<ReconnectionRequest>()
        var devices = emptyList<ScannedDevice>()
        var state: ConnectionState = ConnectionState.Disconnected
        val stateChanges = mutableListOf<ConnectionState>()
        lateinit var manager: KableBleConnectionManager
        val callbackGate = CompletableDeferred<Unit>()
        val callbackEntered = CompletableDeferred<Unit>()
        val diagnostics = ConnectionLogRepository.instance.firstLossDiagnostics
        diagnostics.clear()
        val engine = MetricPollingEngine(
            scope = scope, bleQueue = BleOperationQueue(), monitorProcessor = MonitorDataProcessor(),
            handleDetector = HandleStateDetector(), onMetricEmit = { true }, onHeuristicData = {},
            onConnectionLost = { p, attempt, generation ->
                callbackEntered.complete(Unit)
                if (restartMonitor || peripheralDuringCallback) callbackGate.await()
                manager.handleUnexpectedConnectionLost(p, attempt, generation)
            },
            isDebugBuild = { false },
            // Issue #1490: the polling-loss window runs on virtual time like the read timeouts.
            monotonicNowMs = { testScheduler.currentTime },
        )
        manager = KableBleConnectionManager(
            scope = scope, logRepo = ConnectionLogRepository.instance, bleQueue = BleOperationQueue(),
            pollingEngine = engine, discoMode = DiscoMode(scope = scope, sendCommand = { Result.success(Unit) }),
            handleDetector = HandleStateDetector(), onConnectionStateChanged = { state = it; stateChanges.add(it) },
            onScannedDevicesChanged = { devices = it }, onReconnectionRequested = { requests.add(it) },
            onRepEventFromCharacteristic = {}, advertisements = { flow { emit(advertisement); awaitCancellation() } },
            createPeripheral = { fake }, isCompatibilityPath = { false },
            // The connect-attempt trace needs a clock; SystemClock is not mocked on the Android host.
            monotonicNowMs = { testScheduler.currentTime },
        )
        try {
            manager.startScanning()
            runCurrent()
            val connecting = async { manager.connect(devices.single()) }
            advanceTimeBy(5000)
            runCurrent()
            assertTrue(connecting.await().isSuccess)
            assertTrue(state is ConnectionState.Connected)
            stateChanges.clear()
            if (independentPeripheral) {
                fake.dropConnection()
                runCurrent()
                val loss = diagnostics.export().single()
                assertEquals(BleLossSource.PERIPHERAL, loss.source)
                assertNull(loss.firstFailedMonitor)
                val setup = kotlin.test.assertNotNull(loss.setup)
                kotlin.test.assertNotNull(setup.kableConnectedUptimeMs)
                kotlin.test.assertNotNull(setup.servicesEnumeratedUptimeMs)
                kotlin.test.assertNotNull(setup.invocationToReadyMs)
                assertNull(setup.nativeDidConnectUptimeMs)
                assertEquals(0, loss.errors)
                assertEquals(0, loss.timeouts)
                assertEquals(1, stateChanges.count { it is ConnectionState.Disconnected })
                assertEquals(1, requests.size)
                assertFalse(callbackEntered.isCompleted)
                return@runTest
            }
            fake.disconnectReturnGate = CompletableDeferred()
            when (fault) {
                "timeout" -> {
                    fake.readGate = CompletableDeferred()
                    advanceTimeBy(8_000)
                }
                "mixed" -> {
                    fake.readGate = CompletableDeferred()
                    advanceTimeBy(3_101)
                    fake.monitorReadFailure = IllegalStateException("monitor failure")
                    // Issue #1490: errors count toward the streak, but the loss waits for
                    // MONITOR_LOSS_WINDOW_MS since the last successful read (before the timeouts).
                    advanceTimeBy(1_000)
                    runCurrent()
                    assertFalse(callbackEntered.isCompleted, "fast errors inside the window must not drop the trainer")
                    advanceTimeBy(3_600)
                }
                else -> {
                    fake.monitorReadFailure = IllegalStateException("monitor failure")
                    advanceTimeBy(1_000)
                    runCurrent()
                    assertFalse(callbackEntered.isCompleted, "fast errors inside the window must not drop the trainer")
                    advanceTimeBy(6_700)
                }
            }
            runCurrent()
            assertTrue(callbackEntered.isCompleted)
            if (peripheralDuringCallback) {
                fake.dropConnection()
                runCurrent()
                callbackGate.complete(Unit)
                runCurrent()
                assertEquals(1, diagnostics.export().size)
                assertEquals(BleLossSource.POLLING, diagnostics.export().single().source)
                kotlin.test.assertNotNull(diagnostics.export().single().firstFailedMonitor)
                // Errors keep arriving every retry gap until the loss window closes (#1490).
                assertTrue(diagnostics.export().single().errors >= 5)
                assertEquals(1, stateChanges.count { it is ConnectionState.Disconnected })
                assertEquals(1, requests.size)
                return@runTest
            }
            if (restartMonitor) {
                fake.monitorReadFailure = null
                engine.startMonitorPolling(fake)
                callbackGate.complete(Unit)
                runCurrent()
                assertTrue(diagnostics.export().isEmpty(), "stale callback must not record loss")
                assertEquals(0, fake.disconnectCalls)
                return@runTest
            }
            assertEquals(BleLossSource.POLLING, diagnostics.latest()?.source)
            val loss = diagnostics.export().single()
            assertTrue(loss.timeouts + loss.errors >= 5)
            when (fault) {
                "timeout" -> {
                    assertEquals(5, loss.timeouts)
                    assertEquals(0, loss.errors)
                }
                // Issue #1490: errors kept counting until the loss window closed.
                "mixed" -> {
                    assertEquals(2, loss.timeouts)
                    assertTrue(loss.errors > 3, "errors: ${loss.errors}")
                }
                else -> {
                    assertEquals(0, loss.timeouts)
                    assertTrue(loss.errors >= 5, "errors: ${loss.errors}")
                }
            }
            assertEquals(1, stateChanges.count { it is ConnectionState.Disconnected })
            assertEquals(1, fake.disconnectCalls)
            assertTrue(requests.isEmpty())
            if (newScan) {
                manager.startScanning()
                runCurrent()
            }
            fake.disconnectReturnGate!!.complete(Unit)
            runCurrent()
            assertEquals(1, diagnostics.export().size)
            assertEquals(1, stateChanges.count { it is ConnectionState.Disconnected })
            assertEquals(if (newScan) 0 else 1, requests.size)
        } finally {
            scope.cancel()
            fake.close()
        }
    }

    /**
     * Create a test manager with tracking callbacks.
     * Returns the manager, tracker, and scope for asserting callback invocations.
     */
    private fun createTestManager(
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        advertisements: () -> Flow<Advertisement> = { emptyFlow() },
    ): Triple<KableBleConnectionManager, CallbackTracker, CoroutineScope> {
        val tracker = CallbackTracker()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val manager = KableBleConnectionManager(
            scope = scope,
            logRepo = ConnectionLogRepository.instance,
            bleQueue = BleOperationQueue(),
            pollingEngine = MetricPollingEngine(
                scope = scope,
                bleQueue = BleOperationQueue(),
                monitorProcessor = MonitorDataProcessor(),
                handleDetector = HandleStateDetector(),
                onMetricEmit = { true },
                onHeuristicData = {},
                onConnectionLost = { _, _, _ -> },
            ),
            discoMode = DiscoMode(scope = scope, sendCommand = { Result.success(Unit) }),
            handleDetector = HandleStateDetector(),
            onConnectionStateChanged = { state -> tracker.connectionStates.add(state) },
            onScannedDevicesChanged = { devices -> tracker.scannedDevicesUpdates.add(devices) },
            onReconnectionRequested = { request -> tracker.reconnectionRequests.add(request) },
            onRepEventFromCharacteristic = { data -> tracker.repEventsFromChar.add(data) },
            onDiagnosticData = { packet -> tracker.diagnostics.add(packet) },
            advertisements = advertisements,
        )
        return Triple(manager, tracker, scope)
    }

    /** Tracks callback invocations for assertions. */
    private class CallbackTracker {
        val connectionStates = mutableListOf<ConnectionState>()
        val scannedDevicesUpdates = mutableListOf<List<ScannedDevice>>()
        val reconnectionRequests = mutableListOf<ReconnectionRequest>()
        val repEventsFromChar = mutableListOf<ByteArray>()
        val diagnostics = mutableListOf<DiagnosticPacket>()
    }

    @Test
    fun `cancelled scope clears lazy discovery scan without entering collector`() = runTest {
        var entered = false
        val (manager, tracker, scope) = createTestManager(StandardTestDispatcher(testScheduler)) {
            flow { entered = true; awaitCancellation() }
        }
        scope.cancel()
        manager.startScanning()
        runCurrent()
        assertFalse(entered)
        assertEquals(ConnectionState.Disconnected, tracker.connectionStates.last())
        assertTrue(tracker.scannedDevicesUpdates.last().isEmpty())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `cancelling scope during manual discovery clears results and disconnects`() = runTest {
        var activeCollectors = 0
        val (manager, tracker, scope) = createTestManager(StandardTestDispatcher(testScheduler)) {
            flow {
                activeCollectors++
                try {
                    emit(CompositionAdvertisement(name = "Vee_Test"))
                    awaitCancellation()
                } finally {
                    activeCollectors--
                }
            }
        }
        try {
            assertTrue(manager.startScanning().isSuccess)
            runCurrent()
            assertEquals(1, activeCollectors)
            assertEquals(ConnectionState.Scanning, tracker.connectionStates.last())
            assertTrue(tracker.scannedDevicesUpdates.last().isNotEmpty())

            scope.cancel()
            runCurrent()

            assertEquals(0, activeCollectors)
            assertTrue(tracker.scannedDevicesUpdates.last().isEmpty())
            assertEquals(ConnectionState.Disconnected, tracker.connectionStates.last())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `cancelled scope resolves lazy automatic scan without waiting for timeout`() = runTest {
        var entered = false
        val (manager, tracker, scope) = createTestManager(StandardTestDispatcher(testScheduler)) {
            flow { entered = true; awaitCancellation() }
        }
        scope.cancel()
        val scan = async { manager.scanAndConnect(60_000L) }
        runCurrent()
        assertTrue(scan.isCompleted, "A collector cancelled before entry must resolve selection")
        assertTrue(scan.await().isFailure)
        assertFalse(entered)
        assertEquals(ConnectionState.Disconnected, tracker.connectionStates.last())
        assertTrue(tracker.scannedDevicesUpdates.last().isEmpty())
    }

    // =========================================================================
    // Initial State (1 test)
    // =========================================================================

    @Test
    fun `currentPeripheral is null after construction`() = runTest {
        val (manager, _) = createTestManager()
        assertNull(manager.currentPeripheral, "currentPeripheral should be null after construction")
    }

    // =========================================================================
    // Disconnect State Cleanup (2 tests)
    // =========================================================================

    @Test
    fun `disconnect sets currentPeripheral to null`() = runTest {
        val (manager, _) = createTestManager()

        // Peripheral starts null, disconnect should keep it null safely
        manager.disconnect()

        assertNull(manager.currentPeripheral, "currentPeripheral should be null after disconnect")
    }

    @Test
    fun `disconnect fires onConnectionStateChanged with Disconnected`() = runTest {
        val (manager, tracker) = createTestManager()

        manager.disconnect()

        assertTrue(
            tracker.connectionStates.isNotEmpty(),
            "onConnectionStateChanged should be called",
        )
        assertEquals(
            ConnectionState.Disconnected,
            tracker.connectionStates.last(),
            "Last state should be Disconnected",
        )
    }

    // =========================================================================
    // parseDiagnosticData Safety (2 tests)
    // =========================================================================

    @Test
    fun `parseDiagnosticData does not throw on empty byte array`() = runTest {
        val (manager, _) = createTestManager()

        // Should not throw - empty data is handled gracefully
        manager.parseDiagnosticData(byteArrayOf())
        // If we reach here, no exception was thrown
    }

    @Test
    fun `parseDiagnosticData does not throw on short data`() = runTest {
        val (manager, _) = createTestManager()

        // Should not throw - short data returns null from parseDiagnosticPacket
        manager.parseDiagnosticData(byteArrayOf(0x01, 0x02))
        // If we reach here, no exception was thrown
    }

    @Test
    fun `parseDiagnosticData routes parsed packet to callback`() = runTest {
        val (manager, tracker) = createTestManager()
        val data = ByteArray(18)
        data[0] = 0x2A
        data[4] = 0x04
        data[12] = 25

        manager.parseDiagnosticData(data)

        assertEquals(1, tracker.diagnostics.size)
        val packet = tracker.diagnostics.single()
        assertEquals(42L, packet.runtimeSeconds)
        assertEquals(4, packet.faultWords[0])
        assertEquals(25, packet.temperatures[0])
        assertTrue(packet.receivedAtMillis > 0L)
    }

    // =========================================================================
    // cancelConnection State Cleanup (2 tests)
    // =========================================================================

    @Test
    fun `cancelConnection sets currentPeripheral to null`() = runTest {
        val (manager, _) = createTestManager()

        manager.cancelConnection()

        assertNull(
            manager.currentPeripheral,
            "currentPeripheral should be null after cancelConnection",
        )
    }

    @Test
    fun `cancelConnection fires onConnectionStateChanged with Disconnected`() = runTest {
        val (manager, tracker) = createTestManager()

        manager.cancelConnection()

        assertTrue(
            tracker.connectionStates.isNotEmpty(),
            "onConnectionStateChanged should be called",
        )
        assertEquals(
            ConnectionState.Disconnected,
            tracker.connectionStates.last(),
            "Last state should be Disconnected",
        )
    }

    // =========================================================================
    // Reps subscription resilience (RCA 2026-06-28: WriteRequestBusy)
    // =========================================================================

    @Test
    fun `isTransientObservationError treats busy and GATT errors as transient`() {
        val (manager, _) = createTestManager()
        // The exact failure from the field log:
        assertTrue(manager.isTransientObservationError(Exception("Write failed: WriteRequestBusy")))
        assertTrue(manager.isTransientObservationError(Exception("GATT error status 133")))
        assertTrue(manager.isTransientObservationError(Exception("device busy")))
    }

    @Test
    fun `isTransientObservationError treats null message as transient by default`() {
        val (manager, _) = createTestManager()
        assertTrue(manager.isTransientObservationError(RuntimeException()))
    }

    @Test
    fun `isTransientObservationError treats disconnect and cancel as permanent`() {
        val (manager, _) = createTestManager()
        assertFalse(manager.isTransientObservationError(Exception("Peripheral is not connected")))
        assertFalse(manager.isTransientObservationError(Exception("Disconnected from device")))
        assertFalse(manager.isTransientObservationError(Exception("operation was cancelled")))
    }

    @Test
    fun `repsBackoffMs grows exponentially then caps`() {
        val (manager, _) = createTestManager()
        assertEquals(100L, manager.repsBackoffMs(1))
        assertEquals(200L, manager.repsBackoffMs(2))
        assertEquals(400L, manager.repsBackoffMs(3))
        assertEquals(800L, manager.repsBackoffMs(4))
        assertEquals(800L, manager.repsBackoffMs(5)) // capped
        assertEquals(800L, manager.repsBackoffMs(10)) // still capped, no overflow
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `shutdown cancels active scan collector and clears scan state`() = runTest {
        var activeCollectors = 0
        val dispatcher = StandardTestDispatcher(testScheduler)
        val (manager, tracker, scope) = createTestManager(
            dispatcher = dispatcher,
            advertisements = {
                flow {
                    activeCollectors++
                    try {
                        emit(CompositionAdvertisement(name = "Vee_Test"))
                        awaitCancellation()
                    } finally {
                        activeCollectors--
                    }
                }
            },
        )
        try {
            manager.startScanning()
            runCurrent()

            assertEquals(1, activeCollectors)
            assertEquals(ConnectionState.Scanning, tracker.connectionStates.last())
            assertTrue(tracker.scannedDevicesUpdates.last().isNotEmpty())

            manager.shutdown()
            runCurrent()

            assertEquals(0, activeCollectors)
            assertEquals(emptyList(), tracker.scannedDevicesUpdates.last())
            assertEquals(ConnectionState.Disconnected, tracker.connectionStates.last())
        } finally {
            scope.cancel()
        }
    }

    // =========================================================================
    // Activation CONFIG summary (log decode only)
    // =========================================================================

    @Test
    fun `activation summary reads eccentric-up min and max as int16 and ramp as float`() {
        val (manager, _) = createTestManager()
        val command = ByteArray(96)
        command[0] = 0x04
        // Same layout BlePacketFactory writes: int16 min, int16 max, float ramp.
        // A float read at 0x48 would swallow the max and hide both velocities.
        putInt16LE(command, 0x48, -260)
        putInt16LE(command, 0x4A, -110)
        putFloatLE(command, 0x4C, 1.0f)
        putFloatLE(command, 0x50, 0.0f)
        putFloatLE(command, 0x54, 50.0f)
        putFloatLE(command, 0x58, 40.0f)
        putFloatLE(command, 0x5C, 3.0f)

        val summary = manager.activationConfigSummary(command)

        assertTrue(summary.contains("eccUpMinMmS[0x48]=-260"), summary)
        assertTrue(summary.contains("eccUpMaxMmS[0x4A]=-110"), summary)
        assertTrue(summary.contains("eccUpRamp[0x4C]=1.0"), summary)
        assertTrue(summary.contains("forceMin[0x50]=0.0"), summary)
        assertTrue(summary.contains("forceMax[0x54]=50.0"), summary)
        assertTrue(summary.contains("softMax[0x58]=40.0"), summary)
        assertTrue(summary.contains("increment[0x5C]=3.0"), summary)
        assertFalse(summary.contains("profileTail"), summary)
    }

    @Test
    fun `activation summary stays empty unless the frame is a 96-byte activation command`() {
        val (manager, _) = createTestManager()
        val shortActivation = ByteArray(95)
        shortActivation[0] = 0x04
        val otherOpcode = ByteArray(96)
        otherOpcode[0] = 0x0A

        assertEquals("", manager.activationConfigSummary(shortActivation))
        assertEquals("", manager.activationConfigSummary(otherOpcode))
    }

    private fun putInt16LE(buffer: ByteArray, offset: Int, value: Int) {
        buffer[offset] = (value and 0xFF).toByte()
        buffer[offset + 1] = ((value shr 8) and 0xFF).toByte()
    }

    private fun putFloatLE(buffer: ByteArray, offset: Int, value: Float) {
        val bits = value.toRawBits()
        buffer[offset] = (bits and 0xFF).toByte()
        buffer[offset + 1] = ((bits shr 8) and 0xFF).toByte()
        buffer[offset + 2] = ((bits shr 16) and 0xFF).toByte()
        buffer[offset + 3] = ((bits shr 24) and 0xFF).toByte()
    }
}
