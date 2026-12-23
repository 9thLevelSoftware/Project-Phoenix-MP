@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)
@file:Suppress("REDUNDANT_CALL_OF_CONVERSION_METHOD") // Identifier is Uuid on Apple.

package com.devil.phoenixproject.data.repository

import com.devil.phoenixproject.data.ble.CompositionAdvertisement
import com.devil.phoenixproject.data.ble.CompositionGattFake
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.isIosPlatform
import com.devil.phoenixproject.util.BleConstants
import com.devil.phoenixproject.util.BlePacketFactory
import com.devil.phoenixproject.util.CommandLimits
import com.juul.kable.Advertisement
import com.juul.kable.State
import com.juul.kable.WriteType
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * Real facade -> manager -> polling/queue -> Kable API double; no physical BLE claims.
 * Platform adapters supply their runtime fixture and inherit every portable test.
 */
abstract class KableGattCompositionContract {
    private val first = CompositionAdvertisement("00000000-0000-4000-8000-000000000001", "Vee_First", -20)
    private val chosen = CompositionAdvertisement("00000000-0000-4000-8000-000000000002", "Vee_Chosen", -70)

    private class Fixture(scope: TestScope, isIos: Boolean) {
        val advertisements = MutableSharedFlow<Advertisement>()
        val constructed = mutableListOf<Advertisement>()
        val peripherals = mutableListOf<CompositionGattFake>()
        var scanCollectors = 0
        var scanCleanupGate: CompletableDeferred<Unit>? = null
        var connectGate: CompletableDeferred<Unit>? = null
        var repsSubscriptionGate: CompletableDeferred<Unit>? = null
        var versionData: ByteArray = byteArrayOf()
        val bluetoothState = MutableSharedFlow<String>(replay = 1)
        private val dispatcher = StandardTestDispatcher(scope.testScheduler)
        val repository = KableBleRepository(
            dispatcher = dispatcher,
            advertisements = {
                flow {
                    scanCollectors++
                    try {
                        advertisements.collect { emit(it) }
                    } finally {
                        withContext(NonCancellable) { scanCleanupGate?.await() }
                        scanCollectors--
                    }
                }
            },
            createPeripheral = { advertisement ->
                constructed += advertisement
                CompositionGattFake(advertisement, dispatcher).also {
                    it.connectGate = connectGate
                    it.repsSubscriptionGate = repsSubscriptionGate
                    it.versionData = versionData
                    peripherals += it
                }
            },
            // Issue #1490: the polling-loss window runs on the test's virtual clock.
            monotonicNowMs = { scope.testScheduler.currentTime },
            bluetoothStates = { bluetoothState },
            isIos = isIos,
        )

        suspend fun close() {
            repository.shutdown()
            peripherals.forEach { it.close() }
        }
    }

    private suspend fun TestScope.withFixture(isIos: Boolean = isIosPlatform, block: suspend TestScope.(Fixture) -> Unit) {
        val fixture = Fixture(this, isIos)
        try {
            block(fixture)
        } finally {
            fixture.close()
            runCurrent()
        }
    }

    private suspend fun TestScope.discover(f: Fixture, vararg devices: Advertisement) {
        assertTrue(f.repository.startScanning().isSuccess)
        runCurrent()
        devices.forEach { f.advertisements.emit(it) }
        runCurrent()
    }

    private suspend fun TestScope.connectChosen(f: Fixture): CompositionGattFake {
        discover(f, first, chosen)
        val selection = f.repository.scannedDevices.value.single { it.address == chosen.identifier.toString() }
        assertTrue(f.repository.connect(selection).isSuccess)
        runCurrent()
        return f.peripherals.last()
    }

    private fun loadCommand(): ByteArray = BlePacketFactory.createProgramParams(
        WorkoutParameters(programMode = ProgramMode.OldSchool, reps = 10, weightPerCableKg = 20f),
        CommandLimits.V_FORM_MAX_WEIGHT_PER_CABLE_KG,
    )

    @Test
    fun `trainer version data reaches the exported connection log`() = runTest {
        withFixture { f ->
            f.versionData = ByteArray(102).also { bytes ->
                "leo".encodeToByteArray().copyInto(bytes, 0)
                val force = 100f.toRawBits()
                for (i in 0 until 4) bytes[60 + i] = (force ushr (8 * i)).toByte()
            }
            connectChosen(f)
            advanceTimeBy(1_000)
            runCurrent()

            val entry = ConnectionLogRepository.instance.logs.value.first { it.message == "Trainer version data" }
            assertEquals(LogEventType.DIAGNOSTIC, entry.eventType)
            val details = entry.details.orEmpty()
            assertTrue(details.startsWith("hardware=leo; firmware=?; maxForce=100.0;"), details)
            assertTrue(details.contains("size=102; raw="), details)
        }
    }

    @Test
    fun monitorSignalFormatIsReportedAndSurvivesPollRestart() = runTest {
        withFixture { f ->
            val peripheral = connectChosen(f)
            var tick = 0
            peripheral.monitorResponse = {
                ByteArray(26).also {
                    it[0] = (++tick).toByte()
                    it[6] = 90
                    it[8] = 100
                    it[12] = (-60).toByte()
                    it[13] = (-1).toByte()
                    it[14] = 55
                }
            }
            advanceTimeBy(250)
            val first = f.repository.powerMonitorSnapshot()
            assertTrue(tick >= 3 && first.completedReads >= 3)
            assertNotNull(first.epoch)
            assertEquals(true, first.signedVelocityFormat)
            assertEquals(true, f.repository.powerMonitorFeed()?.signedVelocityFormat)
            f.repository.startActiveWorkoutPolling()
            val next = f.repository.powerMonitorSnapshot()
            assertNotNull(next.epoch)
            assertTrue(first.epoch != next.epoch)
            assertEquals(true, next.signedVelocityFormat, "a poll restart keeps the known format")
            f.repository.stopPolling()
            assertEquals(null, f.repository.powerMonitorSnapshot().epoch)
        }
    }

    @Test
    fun scanIsDiscoveryOnlyAndStopCancelsScanner() = runTest {
        withFixture { f ->
            discover(f, first, chosen)
            assertEquals(listOf(first.identifier.toString(), chosen.identifier.toString()), f.repository.scannedDevices.value.map { it.address })
            assertEquals(ConnectionState.Scanning, f.repository.connectionState.value)
            assertTrue(f.constructed.isEmpty(), "Scanning must not even construct a Peripheral")
            assertTrue(f.repository.sendWorkoutCommand(loadCommand()).isFailure)
            assertTrue(f.peripherals.isEmpty())
            assertEquals(1, f.scanCollectors)
            f.repository.stopScanning()
            runCurrent()
            assertEquals(0, f.scanCollectors)
            assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
        }
    }

    @Test
    fun explicitSelectionConnectsChosenAdvertisementNotFirstOrStrongest() = runTest {
        withFixture { f ->
            val p = connectChosen(f)
            assertSame(chosen, f.constructed.single())
            assertEquals(1, p.connectCalls)
            assertEquals(chosen.identifier.toString(), assertIs<ConnectionState.Connected>(f.repository.connectionState.value).deviceAddress)
            assertEquals(0, f.scanCollectors)
            assertTrue(p.writes.isEmpty(), "Ready-up must not write a load command")
            assertNotNull(p.services.value)
            assertEquals("8308f2a6-0875-4a94-a86f-5c5c5e1b068a", p.observations.first().characteristicUuid.toString())
        }
    }

    @Test
    fun unknownSelectionFailsClosed() = runTest {
        withFixture { f ->
            discover(f, first)
            val unknown = ScannedDevice("Vee_Unknown", "00000000-0000-4000-8000-000000000099", -10)
            assertTrue(f.repository.connect(unknown).isFailure)
            assertEquals(ConnectionState.Scanning, f.repository.connectionState.value)
            assertTrue(f.constructed.isEmpty())
            assertTrue(f.repository.sendWorkoutCommand(loadCommand()).isFailure)
        }
    }

    @Test
    fun selectionFromPreviousScanFailsClosedAfterFreshScan() = runTest {
        withFixture { f ->
            discover(f, chosen)
            val stale = f.repository.scannedDevices.value.single()
            discover(f, first)
            assertTrue(f.repository.connect(stale).isFailure)
            assertTrue(f.constructed.isEmpty())
            assertEquals(ConnectionState.Scanning, f.repository.connectionState.value)
        }
    }

    @Test
    fun previousScanSelectionCannotClaimSameAddressInReplacementManualScan() = runTest {
        withFixture { f ->
            discover(f, chosen)
            val stale = f.repository.scannedDevices.value.single()
            discover(f, chosen)
            val current = f.repository.scannedDevices.value.single()

            assertTrue(f.repository.connect(stale).isFailure)
            assertEquals(ConnectionState.Scanning, f.repository.connectionState.value)
            assertTrue(f.constructed.isEmpty())
            assertTrue(f.repository.connect(current).isSuccess)
            assertSame(chosen, f.constructed.single())
        }
    }

    @Test
    fun removedAndRediscoveredCandidateCannotBeClaimedByOldSelection() = runTest {
        withFixture { f ->
            discover(f, chosen)
            val stale = f.repository.scannedDevices.value.single()
            f.advertisements.emit(CompositionAdvertisement(
                "00000000-0000-4000-8000-000000000002", "Other_Device",
            ))
            runCurrent()
            assertTrue(f.repository.scannedDevices.value.isEmpty())
            f.advertisements.emit(chosen)
            runCurrent()
            val current = f.repository.scannedDevices.value.single()
            assertTrue(f.repository.connect(stale).isFailure)
            assertTrue(f.constructed.isEmpty())
            assertTrue(f.repository.connect(current).isSuccess)
            assertSame(chosen, f.constructed.single())
        }
    }

    @Test
    fun selectionRemainsValidAfterSameScanAdvertisementRefresh() = runTest {
        withFixture { f ->
            discover(f, chosen)
            val selection = f.repository.scannedDevices.value.single()
            val refreshed = CompositionAdvertisement("00000000-0000-4000-8000-000000000002", "Vee_Chosen", -30)
            f.advertisements.emit(refreshed)
            runCurrent()
            assertTrue(f.repository.connect(selection).isSuccess)
            assertSame(refreshed, f.constructed.single())
        }
    }

    @Test
    fun previousScanSelectionCannotClaimSameAddressInReplacementAutomaticScan() = runTest {
        withFixture { f ->
            val candidate = CompositionAdvertisement(
                "00000000-0000-4000-8000-000000000010", null, peripheralName = "Vee_Cached",
            )
            discover(f, candidate)
            val stale = f.repository.scannedDevices.value.single()
            val scan = async { f.repository.scanAndConnect(5_000L) }
            try {
                runCurrent()
                f.advertisements.emit(candidate)
                runCurrent()
                val current = f.repository.scannedDevices.value.single()
                assertTrue(f.repository.connect(stale).isFailure)
                assertEquals(ConnectionState.Scanning, f.repository.connectionState.value)
                assertTrue(f.constructed.isEmpty())
                val selection = async { f.repository.connect(current) }
                assertTrue(selection.await().isSuccess)
                assertTrue(scan.await().isSuccess)
                assertSame(candidate, f.constructed.single())
            } finally {
                scan.cancelAndJoin()
            }
        }
    }

    @Test
    fun removedAndRediscoveredAutomaticCandidateRejectsOldSelection() = runTest {
        withFixture { f ->
            val candidate = CompositionAdvertisement(
                "00000000-0000-4000-8000-000000000010", null, peripheralName = "Vee_Cached",
            )
            val scan = async { f.repository.scanAndConnect(5_000L) }
            try {
                runCurrent()
                f.advertisements.emit(candidate)
                runCurrent()
                val stale = f.repository.scannedDevices.value.single()
                f.advertisements.emit(CompositionAdvertisement(
                    "00000000-0000-4000-8000-000000000010", "Other_Device",
                ))
                runCurrent()
                assertTrue(f.repository.scannedDevices.value.isEmpty())
                f.advertisements.emit(candidate)
                runCurrent()
                val current = f.repository.scannedDevices.value.single()
                assertTrue(f.repository.connect(stale).isFailure)
                assertEquals(ConnectionState.Scanning, f.repository.connectionState.value)
                assertTrue(f.constructed.isEmpty())
                val selection = async { f.repository.connect(current) }
                assertTrue(selection.await().isSuccess)
                assertTrue(scan.await().isSuccess)
                assertSame(candidate, f.constructed.single())
            } finally {
                scan.cancelAndJoin()
            }
        }
    }

    @Test
    fun discoveredGattNotificationsReadsAndAcknowledgedWritesReachFacade() = runTest {
        withFixture { f ->
            val reps = mutableListOf<RepNotification>()
            val collector = backgroundScope.launch { f.repository.repEvents.collect { reps += it } }
            val p = connectChosen(f)
            advanceTimeBy(100)
            runCurrent()
            assertEquals(42L, f.repository.diagnostics.value?.runtimeSeconds)
            assertEquals(25, f.repository.diagnostics.value?.temperatures?.first())
            assertTrue(p.reads.any { it.characteristicUuid.toString() == "90e991a6-c548-44ed-969b-eb541014eae3" })
            val packet = ByteArray(24).also { it[0] = 4; it[4] = 3; it[20] = 3; it[22] = 10 }
            p.notifyReps(packet)
            runCurrent()
            assertEquals(4, reps.single().topCounter)
            assertEquals(3, reps.single().completeCounter)
            assertEquals(3, reps.single().repsSetCount)
            assertContentEquals(packet, reps.single().rawData)

            val command = loadCommand()
            assertTrue(f.repository.sendWorkoutCommand(command).isSuccess)
            val write = p.writes.single()
            assertEquals("6e400001-b5a3-f393-e0a9-e50e24dcca9e", write.characteristic.serviceUuid.toString())
            assertEquals("6e400002-b5a3-f393-e0a9-e50e24dcca9e", write.characteristic.characteristicUuid.toString())
            assertEquals(WriteType.WithResponse, write.type)
            assertContentEquals(command, write.bytes)
            assertEquals(1, p.maxConcurrentOperations, "Production queue must serialize polling reads and command writes")

            p.writeFailure = IllegalStateException("GATT write rejected")
            val failed = f.repository.sendWorkoutCommand(BlePacketFactory.createResetCommand())
            assertTrue(failed.isFailure)
            assertEquals("GATT write rejected", failed.exceptionOrNull()?.message)
            assertEquals(1, p.writes.size, "Failed write must not be reported as delivered")
            collector.cancel()
        }
    }

    @Test
    fun disconnectAndExplicitReconnectNeverReplayPriorLoad() = runTest {
        withFixture { f ->
            val p = connectChosen(f)
            assertTrue(f.repository.sendWorkoutCommand(loadCommand()).isSuccess)
            val requests = mutableListOf<ReconnectionRequest>()
            backgroundScope.launch { f.repository.reconnectionRequested.collect { requests += it } }
            runCurrent()
            f.repository.disconnect()
            runCurrent()
            assertEquals(1, p.disconnectCalls)
            assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
            assertTrue(f.repository.sendWorkoutCommand(loadCommand()).isFailure)
            assertTrue(requests.isEmpty(), "Explicit disconnect must not request automatic reconnection")
            val next = connectChosen(f)
            advanceTimeBy(2500)
            runCurrent()
            assertEquals(if (isIosPlatform) 0 else 1, next.writes.size, "Default heartbeat policy must survive reconnect")
            assertTrue(next.writes.all { it.bytes.contentEquals(byteArrayOf(0, 0, 0, 0)) }, "Only heartbeat no-op is allowed without an explicit command")
            assertEquals(1, p.writes.size, "Old connection must not receive a replay")
        }
    }

    @Test
    fun safetyRecoveryCleanupDoesNotSuppressLaterReconnect() = runTest {
        withFixture { f ->
            val requests = mutableListOf<ReconnectionRequest>()
            backgroundScope.launch { f.repository.reconnectionRequested.collect { requests += it } }
            val recovery = async {
                BleRepositoryMachineSafetyTransport(f.repository).connectMatchingTrainer(chosen.identifier.toString())
            }
            runCurrent()
            f.advertisements.emit(chosen)
            assertTrue(recovery.await().isSuccess)
            assertIs<ConnectionState.Connected>(f.repository.connectionState.value)
            f.peripherals.single().dropConnection()
            runCurrent()
            assertEquals(chosen.identifier.toString(), requests.single().deviceAddress)
        }
    }

    @Test
    fun oldDisconnectObserverOutlivingJoinCannotClearReplacement() = runTest {
        withFixture { f ->
            val old = connectChosen(f)
            discover(f, first)
            val selection = f.repository.scannedDevices.value.single()
            val requests = mutableListOf<ReconnectionRequest>()
            backgroundScope.launch { f.repository.reconnectionRequested.collect { requests += it } }
            val replacement = async(start = CoroutineStart.LAZY) { f.repository.connect(selection) }
            // This collector runs inline in the old observer, after it identified the drop.
            // Drive virtual time while its call stack is parked; no threads or sleeps needed.
            val inlineDispatcher = object : CoroutineDispatcher() {
                override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
            }
            val checkpoint = launch(inlineDispatcher) {
                ConnectionLogRepository.instance.logs.drop(1).first { entries ->
                    entries.firstOrNull()?.let { it.message == "Device disconnected" && it.deviceAddress == chosen.identifier.toString() } == true
                }
                replacement.start()
                runCurrent()
                assertFalse(replacement.isCompleted, "Entry cleanup must be joining the old observer")
                advanceTimeBy(BleConstants.GATT_OPERATION_TIMEOUT_MS)
                runCurrent()
                assertTrue(replacement.isCompleted, "Replacement must finish while the old observer is parked")
            }
            try {
                old.dropConnection()
                runCurrent()
                assertTrue(checkpoint.isCompleted, "The old observer must reach the checkpoint")
                assertTrue(replacement.await().isSuccess)
                val current = f.peripherals.last()
                assertEquals(first.identifier.toString(), assertIs<ConnectionState.Connected>(f.repository.connectionState.value).deviceAddress)
                assertTrue(current.activeObservations > 0)
                val command = loadCommand()
                assertTrue(f.repository.sendWorkoutCommand(command).isSuccess)
                assertTrue(current.writes.any { it.bytes.contentEquals(command) })
                assertTrue(requests.isEmpty())
                current.dropConnection()
                runCurrent()
                assertEquals(first.identifier.toString(), requests.single().deviceAddress)
            } finally {
                checkpoint.cancelAndJoin()
                replacement.cancelAndJoin()
            }
        }
    }

    @Test
    fun unexpectedDropRequestsReconnectButDoesNotConnectOrLoadByItself() = runTest {
        withFixture { f ->
            val requests = mutableListOf<ReconnectionRequest>()
            backgroundScope.launch { f.repository.reconnectionRequested.collect { requests += it } }
            val p = connectChosen(f)
            p.dropConnection()
            runCurrent()
            assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
            assertEquals(chosen.identifier.toString(), requests.single().deviceAddress)
            assertEquals(1, f.constructed.size)
            assertTrue(p.writes.isEmpty())
        }
    }

    @Test
    fun cancellingQueuedCommandDoesNotWriteAndReleasesQueueForNextCommand() = runTest {
        withFixture { f ->
            val p = connectChosen(f)
            p.readGate = CompletableDeferred()
            advanceTimeBy(100)
            runCurrent()
            assertEquals(1, p.activeOperations)
            val command = async { f.repository.sendWorkoutCommand(loadCommand()) }
            runCurrent()
            assertFalse(command.isCompleted)
            assertTrue(p.writes.isEmpty())
            command.cancelAndJoin()
            p.readGate!!.complete(Unit)
            runCurrent()
            assertTrue(f.repository.sendWorkoutCommand(BlePacketFactory.createResetCommand()).isSuccess)
            assertContentEquals(byteArrayOf(0x0A, 0, 0, 0), p.writes.single().bytes)
            assertEquals(1, p.maxConcurrentOperations)
        }
    }

    @Test
    fun callerCancellationDuringConnectCleansUpAndCannotPublishConnectedLater() = runTest {
        withFixture { f ->
            f.connectGate = CompletableDeferred()
            discover(f, chosen)
            val connect = async { f.repository.connect(f.repository.scannedDevices.value.single()) }
            runCurrent()
            val p = f.peripherals.single()
            assertEquals(ConnectionState.Connecting, f.repository.connectionState.value)
            connect.cancelAndJoin()
            runCurrent()
            assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
            assertEquals(1, p.disconnectCalls)
            assertTrue(f.repository.sendWorkoutCommand(loadCommand()).isFailure)
            advanceTimeBy(20000)
            runCurrent()
            assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
            assertTrue(p.writes.isEmpty())
        }
    }

    private suspend fun TestScope.assertConnectionUsefulThenDrops(
        f: Fixture,
        p: CompositionGattFake,
        selection: Advertisement,
    ) {
        assertEquals(selection.identifier.toString(), assertIs<ConnectionState.Connected>(f.repository.connectionState.value).deviceAddress)
        assertSame(selection, f.constructed.last())
        assertEquals(0, p.disconnectCalls)
        assertTrue(p.writes.isEmpty(), "Connecting must not replay any command")
        val reps = mutableListOf<RepNotification>()
        val requests = mutableListOf<ReconnectionRequest>()
        backgroundScope.launch { f.repository.repEvents.collect { reps += it } }
        backgroundScope.launch { f.repository.reconnectionRequested.collect { requests += it } }
        val monitorUuid = "90e991a6-c548-44ed-969b-eb541014eae3"
        val readsBefore = p.reads.count { it.characteristicUuid.toString() == monitorUuid }
        advanceTimeBy(100)
        runCurrent()
        assertTrue(p.reads.count { it.characteristicUuid.toString() == monitorUuid } > readsBefore)
        val packet = ByteArray(24).also { it[0] = 4; it[4] = 3; it[20] = 3; it[22] = 10 }
        p.notifyReps(packet)
        runCurrent()
        assertEquals(4, reps.single().topCounter)
        assertContentEquals(packet, reps.single().rawData)
        val reset = BlePacketFactory.createResetCommand()
        assertTrue(f.repository.sendWorkoutCommand(reset).isSuccess)
        val write = p.writes.single()
        assertEquals(WriteType.WithResponse, write.type)
        assertEquals("6e400002-b5a3-f393-e0a9-e50e24dcca9e", write.characteristic.characteristicUuid.toString())
        assertContentEquals(reset, write.bytes)
        assertEquals(selection.identifier.toString(), assertIs<ConnectionState.Connected>(f.repository.connectionState.value).deviceAddress)
        assertTrue(requests.isEmpty(), "Cancelled predecessor must not request reconnect")
        val constructedBeforeDrop = f.constructed.size
        p.dropConnection()
        runCurrent()
        assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
        assertEquals(selection.identifier.toString(), requests.single().deviceAddress)
        assertEquals(constructedBeforeDrop, f.constructed.size, "A reconnect request must not auto-connect or replay a load")
        assertEquals(1, p.writes.size)
    }

    @Test
    fun cancellationDuringReplacementEntryCleanupClearsConnectedState() = runTest {
        withFixture { f ->
            discover(f, first)
            val firstSelection = f.repository.scannedDevices.value.single()
            assertTrue(f.repository.connect(firstSelection).isSuccess)
            runCurrent()
            val old = f.peripherals.single()
            assertEquals(first.identifier.toString(), assertIs<ConnectionState.Connected>(f.repository.connectionState.value).deviceAddress)
            assertEquals(1, old.connectCalls)
            discover(f, chosen)
            val chosenSelection = f.repository.scannedDevices.value.single()
            val states = mutableListOf<ConnectionState>()
            val requests = mutableListOf<ReconnectionRequest>()
            backgroundScope.launch { f.repository.connectionState.collect { states += it } }
            backgroundScope.launch { f.repository.reconnectionRequested.collect { requests += it } }
            runCurrent()
            val cleanupReturn = CompletableDeferred<Unit>()
            old.disconnectReturnGate = cleanupReturn
            var propagatedCancellation: CancellationException? = null
            val replacement = async {
                try {
                    f.repository.connect(chosenSelection)
                } catch (e: CancellationException) {
                    propagatedCancellation = e
                    throw e
                }
            }
            try {
                runCurrent()
                assertEquals(1, old.disconnectCalls, "Replacement must be in entry cleanup of the ready first connection")
                assertFalse(replacement.isCompleted)
                assertEquals(listOf<Advertisement>(first), f.constructed, "Entry cleanup must finish before constructing a replacement")
                assertEquals(1, f.peripherals.size)
                states.clear()
                replacement.cancelAndJoin()
                runCurrent()
                assertTrue(replacement.isCancelled)
                assertNotNull(propagatedCancellation, "Facade connect must throw cancellation, not return a Result")
                assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value, "Cancelled entry cleanup must not leave stale Connected")
                assertTrue(f.repository.sendWorkoutCommand(loadCommand()).isFailure)
                cleanupReturn.complete(Unit)
                advanceTimeBy(20000)
                runCurrent()
                assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
                assertTrue(states.none { it is ConnectionState.Connected }, "Cancelled replacement must not publish Connected later")
                assertTrue(requests.isEmpty(), "Entry cleanup cancellation must not request reconnect")
                assertEquals(listOf<Advertisement>(first), f.constructed)
                assertEquals(1, f.peripherals.size)
                assertTrue(old.writes.isEmpty())

                discover(f, chosen)
                assertTrue(f.repository.connect(f.repository.scannedDevices.value.single()).isSuccess)
                runCurrent()
                assertEquals(listOf<Advertisement>(first, chosen), f.constructed)
                assertConnectionUsefulThenDrops(f, f.peripherals.last(), chosen)
                assertTrue(old.writes.isEmpty(), "Explicit RESET must reach chosen, never the old connection")
            } finally {
                cleanupReturn.complete(Unit)
                replacement.cancelAndJoin()
            }
        }
    }

    @Test
    fun cancelledConnectCannotTearDownQueuedReplacement() = runTest {
        withFixture { f ->
            discover(f, first)
            val firstSelection = f.repository.scannedDevices.value.single()
            f.connectGate = CompletableDeferred()
            val a = async { f.repository.connect(firstSelection) }
            runCurrent()
            val old = f.peripherals.single()
            assertEquals(ConnectionState.Connecting, f.repository.connectionState.value)
            discover(f, chosen)
            val chosenSelection = f.repository.scannedDevices.value.single()
            f.connectGate = null
            val b = async { f.repository.connect(chosenSelection) }
            // Queue B BEFORE A's cancelled continuation, without yielding. Explicit
            // caller cancellation avoids depending on the double's disconnect semantics.
            a.cancel()
            try {
                runCurrent()
                a.join()
                assertTrue(a.isCancelled)
                assertEquals(2, f.peripherals.size)
                val replacement = f.peripherals.last()
                assertEquals(0, replacement.disconnectCalls, "A's cancellation must not disconnect B")
                assertTrue(b.await().isSuccess)
                assertEquals(1, old.disconnectCalls)
                assertConnectionUsefulThenDrops(f, replacement, chosen)
                assertTrue(old.writes.isEmpty(), "RESET must reach B, never A")
            } finally {
                a.cancelAndJoin()
                b.cancelAndJoin()
            }
        }
    }

    @Test
    fun replacementWaitsForCancelledConnectCleanupToFinish() = runTest {
        withFixture { f ->
            discover(f, first)
            val firstSelection = f.repository.scannedDevices.value.single()
            f.connectGate = CompletableDeferred()
            val a = async { f.repository.connect(firstSelection) }
            runCurrent()
            val old = f.peripherals.single()
            val cleanupReturn = CompletableDeferred<Unit>()
            old.disconnectReturnGate = cleanupReturn
            a.cancel()
            runCurrent()
            assertEquals(1, old.disconnectCalls)
            assertFalse(a.isCompleted, "A must be parked inside NonCancellable cleanup")
            discover(f, chosen)
            val chosenSelection = f.repository.scannedDevices.value.single()
            f.connectGate = null
            val b = async { f.repository.connect(chosenSelection) }
            try {
                runCurrent()
                assertEquals(1, f.peripherals.size, "B must wait until A's cleanup returns")
                assertFalse(b.isCompleted)
                assertFalse(f.repository.connectionState.value is ConnectionState.Connected)
                cleanupReturn.complete(Unit)
                a.join()
                assertTrue(a.isCancelled)
                assertTrue(b.await().isSuccess)
                runCurrent()
                assertConnectionUsefulThenDrops(f, f.peripherals.last(), chosen)
                assertTrue(old.writes.isEmpty())
            } finally {
                cleanupReturn.complete(Unit)
                a.cancelAndJoin()
                b.cancelAndJoin()
            }
        }
    }

    @Test
    fun cancellingWaitingConnectDoesNotAffectAdmissionOwner() = runTest {
        withFixture { f ->
            discover(f, first)
            f.connectGate = CompletableDeferred()
            val prior = async { f.repository.connect(f.repository.scannedDevices.value.single()) }
            runCurrent()
            val priorPeripheral = f.peripherals.single()
            val cleanup = CompletableDeferred<Unit>()
            priorPeripheral.disconnectReturnGate = cleanup
            prior.cancel()
            runCurrent()
            discover(f, first, chosen)
            val firstSelection = f.repository.scannedDevices.value.single { it.address == first.identifier.toString() }
            val chosenSelection = f.repository.scannedDevices.value.single { it.address == chosen.identifier.toString() }
            val physicalConnect = CompletableDeferred<Unit>()
            f.connectGate = physicalConnect
            val a = async { f.repository.connect(firstSelection) }
            val waiter = async { f.repository.connect(chosenSelection) }
            try {
                runCurrent()
                assertFalse(a.isCompleted)
                assertFalse(waiter.isCompleted)
                cleanup.complete(Unit)
                prior.join()
                runCurrent()
                val owner = f.peripherals.last()
                assertEquals(2, f.peripherals.size)
                assertFalse(waiter.isCompleted)
                waiter.cancelAndJoin()
                runCurrent()
                assertTrue(waiter.isCancelled)
                assertEquals(2, f.peripherals.size, "Cancelled waiter must not construct a peripheral")
                assertEquals(0, owner.disconnectCalls, "Cancelled waiter must not clean the admission owner")
                assertFalse(a.isCompleted)
                assertEquals(ConnectionState.Connecting, f.repository.connectionState.value)
                physicalConnect.complete(Unit)
                assertTrue(a.await().isSuccess)
                runCurrent()
                assertConnectionUsefulThenDrops(f, owner, first)
            } finally {
                cleanup.complete(Unit)
                physicalConnect.complete(Unit)
                prior.cancelAndJoin()
                a.cancelAndJoin()
                waiter.cancelAndJoin()
            }
        }
    }

    @Test
    fun cancelledConnectCleanupReleasesAdmissionAfterFiveSecondBound() = runTest {
        withFixture { f ->
            discover(f, first)
            val firstSelection = f.repository.scannedDevices.value.single()
            f.connectGate = CompletableDeferred()
            val a = async { f.repository.connect(firstSelection) }
            runCurrent()
            val old = f.peripherals.single()
            val cleanupReturn = CompletableDeferred<Unit>()
            old.disconnectReturnGate = cleanupReturn
            a.cancel()
            runCurrent()
            discover(f, chosen)
            val chosenSelection = f.repository.scannedDevices.value.single()
            f.connectGate = null
            val b = async { f.repository.connect(chosenSelection) }
            try {
                runCurrent()
                advanceTimeBy(4999)
                runCurrent()
                assertFalse(a.isCompleted)
                assertFalse(b.isCompleted)
                assertEquals(1, f.peripherals.size)
                advanceTimeBy(1)
                runCurrent()
                assertTrue(a.isCompleted, "Cancellation cleanup must retain its 5-second bound")
                assertTrue(a.isCancelled)
                assertTrue(b.await().isSuccess)
                cleanupReturn.complete(Unit)
                runCurrent()
                assertConnectionUsefulThenDrops(f, f.peripherals.last(), chosen)
                assertTrue(old.writes.isEmpty())
            } finally {
                cleanupReturn.complete(Unit)
                a.cancelAndJoin()
                b.cancelAndJoin()
            }
        }
    }

    @Test
    fun explicitDisconnectInvalidatesQueuedConnect() = runTest {
        assertExplicitTeardownInvalidatesQueuedConnect(cancel = false)
    }

    @Test
    fun explicitCancelInvalidatesQueuedConnect() = runTest {
        assertExplicitTeardownInvalidatesQueuedConnect(cancel = true)
    }

    private suspend fun TestScope.assertExplicitTeardownInvalidatesQueuedConnect(cancel: Boolean) {
        withFixture { f ->
            discover(f, first)
            val firstSelection = f.repository.scannedDevices.value.single()
            f.connectGate = CompletableDeferred()
            val owner = async { f.repository.connect(firstSelection) }
            runCurrent()
            val old = f.peripherals.single()
            discover(f, chosen)
            val chosenSelection = f.repository.scannedDevices.value.single()
            f.connectGate = null
            val waiter = async { f.repository.connect(chosenSelection) }
            val states = mutableListOf<ConnectionState>()
            val requests = mutableListOf<ReconnectionRequest>()
            backgroundScope.launch { f.repository.connectionState.collect { states += it } }
            backgroundScope.launch { f.repository.reconnectionRequested.collect { requests += it } }
            try {
                runCurrent()
                assertFalse(owner.isCompleted)
                assertFalse(waiter.isCompleted)
                assertEquals(listOf<Advertisement>(first), f.constructed)
                if (cancel) f.repository.cancelConnection() else f.repository.disconnect()
                runCurrent()
                assertTrue(owner.isCancelled, "Explicit teardown must interrupt the pending physical connect")
                assertEquals(listOf<Advertisement>(first), f.constructed, "Pre-teardown waiter must never construct a Peripheral")
                assertTrue(waiter.await().isFailure, "Queued request must fail instead of undoing explicit teardown")
                advanceTimeBy(BleConstants.CONNECTION_TIMEOUT_MS)
                runCurrent()
                assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
                assertTrue(states.none { it is ConnectionState.Connected })
                assertTrue(requests.isEmpty())
                assertTrue(old.writes.isEmpty())
                assertTrue(f.repository.sendWorkoutCommand(loadCommand()).isFailure)

                discover(f, chosen)
                assertTrue(f.repository.connect(f.repository.scannedDevices.value.single()).isSuccess, "Only a fresh explicit request may connect")
                runCurrent()
                assertEquals(listOf<Advertisement>(first, chosen), f.constructed)
                assertConnectionUsefulThenDrops(f, f.peripherals.last(), chosen)
            } finally {
                owner.cancelAndJoin()
                waiter.cancelAndJoin()
            }
        }
    }

    @Test
    fun explicitDisconnectInvalidatesAdmittedReplacementAfterEntryCleanup() = runTest {
        assertTeardownInvalidatesReplacementAfterEntryCleanup(cancel = false)
    }

    @Test
    fun explicitCancelInvalidatesAdmittedReplacementAfterEntryCleanup() = runTest {
        assertTeardownInvalidatesReplacementAfterEntryCleanup(cancel = true)
    }

    private suspend fun TestScope.assertTeardownInvalidatesReplacementAfterEntryCleanup(cancel: Boolean) {
        withFixture { f ->
            discover(f, first)
            val firstSelection = f.repository.scannedDevices.value.single()
            assertTrue(f.repository.connect(firstSelection).isSuccess)
            runCurrent()
            val old = f.peripherals.single()
            assertEquals(first.identifier.toString(), assertIs<ConnectionState.Connected>(f.repository.connectionState.value).deviceAddress)

            discover(f, chosen)
            val chosenSelection = f.repository.scannedDevices.value.single()
            val states = mutableListOf<ConnectionState>()
            val requests = mutableListOf<ReconnectionRequest>()
            backgroundScope.launch { f.repository.connectionState.collect { states += it } }
            backgroundScope.launch { f.repository.reconnectionRequested.collect { requests += it } }
            runCurrent()
            val cleanupReturn = CompletableDeferred<Unit>()
            old.disconnectReturnGate = cleanupReturn
            val replacement = async { f.repository.connect(chosenSelection) }
            try {
                runCurrent()
                assertEquals(1, old.disconnectCalls, "Replacement must be admitted and parked in old-peripheral cleanup")
                assertFalse(replacement.isCompleted)
                assertEquals(listOf<Advertisement>(first), f.constructed)
                states.clear()

                if (cancel) f.repository.cancelConnection() else f.repository.disconnect()
                runCurrent()
                assertEquals(2, old.disconnectCalls, "Public teardown must complete its own old-peripheral disconnect")
                assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
                assertFalse(replacement.isCompleted, "Teardown returns while admitted entry cleanup remains parked")
                assertEquals(listOf<Advertisement>(first), f.constructed)

                cleanupReturn.complete(Unit)
                val staleResult = replacement.await()
                assertTrue(staleResult.isFailure, "Teardown must invalidate a replacement already admitted in cleanup")
                runCurrent()
                assertEquals(listOf<Advertisement>(first), f.constructed, "Invalidated replacement must not construct a Peripheral")
                assertEquals(1, old.connectCalls)
                assertTrue(states.none { it is ConnectionState.Connected }, "Stale replacement must not republish Connected")
                assertTrue(requests.isEmpty(), "Explicit teardown and stale cleanup must not request reconnect")
                assertTrue(f.repository.sendWorkoutCommand(loadCommand()).isFailure)

                discover(f, chosen)
                assertTrue(f.repository.connect(f.repository.scannedDevices.value.single()).isSuccess, "A genuinely fresh request must remain admissible")
                runCurrent()
                assertEquals(listOf<Advertisement>(first, chosen), f.constructed)
                assertConnectionUsefulThenDrops(f, f.peripherals.last(), chosen)
                assertTrue(old.writes.isEmpty(), "Fresh RESET must reach only the chosen peripheral")
            } finally {
                cleanupReturn.complete(Unit)
                replacement.cancelAndJoin()
            }
        }
    }

    @Test
    fun freshConnectAfterDisconnectWaitsForCleanupWhileStaleWaiterIsRejected() = runTest {
        assertFreshConnectAfterTeardownDuringCleanup(cancel = false)
    }

    @Test
    fun freshConnectAfterCancelWaitsForCleanupWhileStaleWaiterIsRejected() = runTest {
        assertFreshConnectAfterTeardownDuringCleanup(cancel = true)
    }

    private suspend fun TestScope.assertFreshConnectAfterTeardownDuringCleanup(cancel: Boolean) {
        withFixture { f ->
            discover(f, first)
            val firstSelection = f.repository.scannedDevices.value.single()
            f.connectGate = CompletableDeferred()
            val owner = async { f.repository.connect(firstSelection) }
            runCurrent()
            val old = f.peripherals.single()
            val cleanupReturn = CompletableDeferred<Unit>()
            old.disconnectReturnGate = cleanupReturn
            owner.cancel()
            runCurrent()
            assertEquals(1, old.disconnectCalls)
            assertFalse(owner.isCompleted, "Cancelled owner must still hold admission during noncancellable cleanup")
            discover(f, chosen)
            val chosenSelection = f.repository.scannedDevices.value.single()
            f.connectGate = null
            val stale = async { f.repository.connect(chosenSelection) }
            runCurrent()
            assertFalse(stale.isCompleted)
            if (cancel) f.repository.cancelConnection() else f.repository.disconnect()
            discover(f, chosen)
            val freshSelection = f.repository.scannedDevices.value.single()
            val fresh = async { f.repository.connect(freshSelection) }
            try {
                runCurrent()
                assertFalse(owner.isCompleted)
                assertFalse(fresh.isCompleted, "Post-teardown request must still wait for the old owner's cleanup")
                assertEquals(listOf<Advertisement>(first), f.constructed)
                cleanupReturn.complete(Unit)
                owner.join()
                assertTrue(stale.await().isFailure, "Teardown must invalidate requests queued before it, not after it")
                assertTrue(fresh.await().isSuccess)
                runCurrent()
                assertEquals(listOf<Advertisement>(first, chosen), f.constructed, "Only the fresh request may construct a Peripheral")
                assertConnectionUsefulThenDrops(f, f.peripherals.last(), chosen)
                assertTrue(old.writes.isEmpty())
            } finally {
                cleanupReturn.complete(Unit)
                owner.cancelAndJoin()
                stale.cancelAndJoin()
                fresh.cancelAndJoin()
            }
        }
    }

    @Test
    fun explicitDisconnectSupersedesInFlightConnectThatReturnsLate() = runTest {
        withFixture { f ->
            discover(f, chosen)
            val selection = f.repository.scannedDevices.value.single()
            val physicalConnect = CompletableDeferred<Unit>()
            f.connectGate = physicalConnect
            val owner = async { f.repository.connect(selection) }
            try {
                runCurrent()
                val p = f.peripherals.single()
                p.cancelConnectGateOnDisconnect = false
                assertEquals(1, p.connectCalls)

                f.repository.disconnect()
                runCurrent()
                assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
                assertFalse(owner.isCompleted, "The fake transport keeps the physical attempt in flight")

                physicalConnect.complete(Unit)
                runCurrent()
                assertTrue(owner.isCompleted, "A superseded physical completion must fail without waiting for the ready timeout")
                assertTrue(owner.await().isFailure)
                assertEquals(1, p.connectCalls, "A stale physical completion must not retry")
                assertEquals(2, p.disconnectCalls, "The late physical connection must be torn down after explicit disconnect")
                assertIs<State.Disconnected>(p.state.value)
                assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
            } finally {
                physicalConnect.complete(Unit)
                owner.cancelAndJoin()
            }
        }
    }

    @Test
    fun cancellationDuringSupersededPeripheralCleanupDisconnectsExactAttemptBeforeAdmissionRelease() = runTest {
        withFixture { f ->
            discover(f, first)
            val firstSelection = f.repository.scannedDevices.value.single()
            val physicalConnect = CompletableDeferred<Unit>()
            f.connectGate = physicalConnect
            val owner = async { f.repository.connect(firstSelection) }
            var supersededDisconnectGate: CompletableDeferred<Unit>? = null
            var fresh: kotlinx.coroutines.Job? = null
            try {
                runCurrent()
                val p = f.peripherals.single()
                p.cancelConnectGateOnDisconnect = false
                val supersededDisconnect = CompletableDeferred<Unit>()
                supersededDisconnectGate = supersededDisconnect
                p.disconnectGateOnCalls = setOf(2)
                p.disconnectGate = supersededDisconnect

                f.repository.disconnect()
                runCurrent()
                assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
                physicalConnect.complete(Unit)
                runCurrent()
                assertEquals(2, p.disconnectCalls, "Late P must enter its exact-peripheral superseded cleanup")
                assertFalse(owner.isCompleted, "The superseded disconnect barrier must hold the admitted owner")
                assertIs<State.Connected>(p.state.value)

                owner.cancel()
                runCurrent()
                assertFalse(owner.isCompleted, "Captured-P cleanup must remain inside the NonCancellable admission lease")
                discover(f, chosen)
                val chosenSelection = f.repository.scannedDevices.value.single()
                val freshConnect = async { f.repository.connect(chosenSelection) }
                fresh = freshConnect
                runCurrent()
                assertFalse(freshConnect.isCompleted, "B must wait until exact-P cleanup settles")
                assertEquals(listOf<Advertisement>(first), f.constructed, "B must not be constructed during P cleanup")

                supersededDisconnect.complete(Unit)
                runCurrent()
                assertTrue(owner.isCompleted, "The owner must settle only after P cleanup finishes")
                assertTrue(owner.isCancelled, "Caller cancellation must still propagate after cleanup settles")
                assertEquals(2, p.disconnectCalls, "NonCancellable cleanup must disconnect captured P")
                assertIs<State.Disconnected>(p.state.value, "Captured P must be disconnected before admission is released")

                f.connectGate = null
                assertTrue(freshConnect.await().isSuccess, "B may connect after P cleanup settles")
                runCurrent()
                assertEquals(listOf<Advertisement>(first, chosen), f.constructed)
                assertEquals(2, p.disconnectCalls, "B connection must not clean P again")
                assertEquals(1, f.peripherals.last().connectCalls, "B must connect only after P's cleanup is done")
            } finally {
                physicalConnect.complete(Unit)
                supersededDisconnectGate?.complete(Unit)
                owner.cancelAndJoin()
                fresh?.cancelAndJoin()
            }
        }
    }

    @Test
    fun disconnectAfterReadyGateCompletionRejectsSupersededConnectResult() = runTest {
        withFixture { f ->
            discover(f, chosen)
            val selection = f.repository.scannedDevices.value.single()
            val physicalConnect = CompletableDeferred<Unit>()
            f.connectGate = physicalConnect
            val owner = async { f.repository.connect(selection) }
            try {
                runCurrent()
                val p = f.peripherals.single()
                var teardownRanAfterReady = false
                p.afterRepsSubscription = {
                    backgroundScope.launch {
                        teardownRanAfterReady = f.repository.connectionState.value is ConnectionState.Connected
                        f.repository.disconnect()
                    }
                }

                physicalConnect.complete(Unit)
                runCurrent()
                assertTrue(teardownRanAfterReady, "The deterministic fake must tear down after ready-up published Connected")
                assertTrue(owner.isCompleted, "The connect caller must settle after post-ready teardown")
                assertTrue(owner.await().isFailure, "A completed ready gate cannot make a superseded connect succeed")
                assertEquals(1, p.connectCalls)
                assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
            } finally {
                physicalConnect.complete(Unit)
                owner.cancelAndJoin()
            }
        }
    }

    @Test
    fun teardownDuringFailedConnectCleanupSkipsRetryDelay() = runTest {
        withFixture { f ->
            discover(f, chosen)
            val selection = f.repository.scannedDevices.value.single()
            val physicalConnect = CompletableDeferred<Unit>()
            f.connectGate = physicalConnect
            val owner = async { f.repository.connect(selection) }
            var retryCleanupGate: CompletableDeferred<Unit>? = null
            try {
                runCurrent()
                val p = f.peripherals.single()
                val retryCleanupReturn = CompletableDeferred<Unit>()
                retryCleanupGate = retryCleanupReturn
                p.disconnectReturnGate = retryCleanupReturn

                physicalConnect.completeExceptionally(IllegalStateException("controlled physical-connect failure"))
                runCurrent()
                assertEquals(1, p.connectCalls)
                assertEquals(1, p.disconnectCalls, "The failed attempt must be parked in retry cleanup")
                assertFalse(owner.isCompleted)

                f.repository.disconnect()
                runCurrent()
                assertEquals(2, p.disconnectCalls)
                assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)

                retryCleanupReturn.complete(Unit)
                runCurrent()
                assertTrue(owner.isCompleted, "A superseded failure must not enter the retry delay")
                assertEquals(
                    "Connection request superseded by explicit teardown",
                    owner.await().exceptionOrNull()?.message,
                )
                assertEquals(1, p.connectCalls, "Teardown during retry cleanup must prevent the next physical attempt")
                assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
            } finally {
                physicalConnect.completeExceptionally(IllegalStateException("Test cleanup released pending physical connect"))
                retryCleanupGate?.complete(Unit)
                owner.cancelAndJoin()
            }
        }
    }

    @Test
    fun admissionWaitTimesOutWithoutCleaningOwnerAndDoesNotRunLater() = runTest {
        withFixture { f ->
            discover(f, first)
            val firstSelection = f.repository.scannedDevices.value.single()
            assertTrue(f.repository.connect(firstSelection).isSuccess)
            runCurrent()
            val old = f.peripherals.single()
            val cleanupReturn = CompletableDeferred<Unit>()
            old.disconnectReturnGate = cleanupReturn
            // Hold a real replacement inside entry cleanup, beyond the admission
            // bound, without depending on its independent physical-connect retry timer.
            discover(f, chosen)
            val chosenSelection = f.repository.scannedDevices.value.single()
            val owner = async { f.repository.connect(chosenSelection) }
            runCurrent()
            assertEquals(1, old.disconnectCalls)
            assertFalse(owner.isCompleted)
            discover(f, first)
            val waiterSelection = f.repository.scannedDevices.value.single()
            val stateBeforeWait = f.repository.connectionState.value
            val waiter = async { f.repository.connect(waiterSelection) }
            try {
                runCurrent()
                advanceTimeBy(BleConstants.CONNECTION_TIMEOUT_MS - 1)
                runCurrent()
                assertFalse(waiter.isCompleted, "Admission should wait up to the existing connection timeout")
                advanceTimeBy(1)
                runCurrent()
                assertTrue(waiter.isCompleted, "Admission must time out at the existing connection timeout")
                assertTrue(waiter.await().isFailure)
                assertEquals(
                    "Another connection attempt is in progress. Please wait and try again.",
                    waiter.await().exceptionOrNull()?.message,
                    "Admission rejection must be suitable for the user-facing connection error",
                )
                assertFalse(owner.isCompleted, "Wait timeout must not cancel the admitted owner")
                assertEquals(1, old.disconnectCalls, "Wait timeout must not run connection cleanup")
                assertEquals(stateBeforeWait, f.repository.connectionState.value, "Wait timeout owns no connection-state publication")
                assertEquals(listOf<Advertisement>(first), f.constructed)
                cleanupReturn.complete(Unit)
                assertTrue(owner.await().isFailure, "Replacing the scan supersedes the owner parked in entry cleanup")
                runCurrent()
                assertEquals(listOf<Advertisement>(first), f.constructed, "Neither superseded owner nor expired waiter may construct a peripheral")
                assertTrue(f.repository.connect(waiterSelection).isSuccess, "Timeout must not leak the admission mutex")
                runCurrent()
                assertEquals(listOf<Advertisement>(first, first), f.constructed)
                assertConnectionUsefulThenDrops(f, f.peripherals.last(), first)
            } finally {
                cleanupReturn.complete(Unit)
                owner.cancelAndJoin()
                waiter.cancelAndJoin()
            }
        }
    }

    @Test
    fun shutdownCancelsProductionPollingAndObservationCollectors() = runTest {
        withFixture { f ->
            val p = connectChosen(f)
            advanceTimeBy(100)
            runCurrent()
            assertEquals(3, p.activeObservations)
            f.repository.shutdown()
            runCurrent()
            val reads = p.reads.size
            val writes = p.writes.size
            advanceTimeBy(5000)
            runCurrent()
            assertEquals(0, p.activeObservations)
            assertEquals(0, p.activeOperations)
            assertEquals(reads, p.reads.size)
            assertEquals(writes, p.writes.size)
            assertTrue(f.repository.scannedDevices.value.isEmpty())
            assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
        }
    }

    @Test
    fun iosHeartbeatCannotBlockMonitorOrStopAcrossPollingRestarts() = runTest {
        withFixture(isIos = true) { f ->
            val requests = mutableListOf<ReconnectionRequest>()
            backgroundScope.launch { f.repository.reconnectionRequested.collect { requests += it } }
            var metrics = 0
            backgroundScope.launch { f.repository.metricsFlow.collect { metrics++ } }
            val p = connectChosen(f)
            p.heartbeatAckGate = CompletableDeferred()
            advanceTimeBy(3_000)
            val before = metrics
            assertTrue(before > 0)
            advanceTimeBy(9_000)
            runCurrent()
            assertIs<ConnectionState.Connected>(f.repository.connectionState.value, "A missing heartbeat ack must not starve monitor reads")
            assertTrue(metrics > before)
            assertTrue(p.reads.contains(BleConstants.diagnosticCharacteristic))
            assertTrue(p.reads.contains(BleConstants.heuristicCharacteristic))
            assertTrue(p.observations.contains(BleConstants.repsCharacteristic))
            assertTrue(f.repository.stopWorkout().isSuccess)
            f.repository.startActiveWorkoutPolling()
            val atRestart = metrics
            advanceTimeBy(12_000)
            runCurrent()
            assertTrue(metrics > atRestart)
            assertIs<ConnectionState.Connected>(f.repository.connectionState.value)
            assertTrue(requests.isEmpty())
            assertEquals(0, p.disconnectCalls)
            assertContentEquals(BlePacketFactory.createResetCommand(), p.writes.single().bytes)
        }
    }

    @Test
    fun iosEarlyPollingRestartCannotBypassConnectionSetup() = runTest {
        withFixture(isIos = true) { f ->
            discover(f, chosen)
            f.connectGate = CompletableDeferred()
            val owner = async { f.repository.connect(f.repository.scannedDevices.value.single()) }
            runCurrent()
            val p = f.peripherals.single()
            p.connectReturnGate = CompletableDeferred()
            try {
                f.connectGate!!.complete(Unit)
                runCurrent()
                assertIs<State.Connected>(p.state.value)
                f.repository.startActiveWorkoutPolling()
                advanceTimeBy(BleConstants.Timing.HEARTBEAT_INTERVAL_MS + 500)
                runCurrent()
                assertTrue(p.writes.isEmpty(), "A restart before setup must not start the heartbeat")
                assertTrue(p.reads.isEmpty(), "A restart before setup must not start polling")
                p.connectReturnGate!!.complete(Unit)
                assertTrue(owner.await().isSuccess)
                advanceTimeBy(2_500)
                runCurrent()
                assertTrue(p.reads.contains(BleConstants.monitorCharacteristic))
                assertTrue(p.writes.isEmpty())
            } finally {
                owner.cancelAndJoin()
            }
        }
    }

    @Test
    fun justLiftHandleRequestDuringSetupSurvivesUntilReady() = runTest {
        withFixture(isIos = true) { f ->
            discover(f, chosen)
            f.repsSubscriptionGate = CompletableDeferred()
            val owner = async { f.repository.connect(f.repository.scannedDevices.value.single()) }
            runCurrent()
            val p = f.peripherals.single()
            try {
                assertIs<ConnectionState.Connecting>(f.repository.connectionState.value)
                f.repository.startActiveWorkoutPolling()
                advanceTimeBy(50)
                assertTrue(p.reads.isEmpty(), "Workout restart must wait for setup")
                // Just Lift may debounce the next enable call if readiness follows within 500 ms.
                f.repository.enableHandleDetection(true)
                runCurrent()
                f.repsSubscriptionGate!!.complete(Unit)
                assertTrue(owner.await().isSuccess)
                p.monitorData[5] = 2 // left position 512 mm
                advanceTimeBy(200)
                assertTrue(f.repository.handleDetection.value.leftDetected)
                assertTrue(f.repository.stopWorkout().isSuccess)
                f.repository.startActiveWorkoutPolling()
                advanceTimeBy(2_500)
                assertContentEquals(BlePacketFactory.createResetCommand(), p.writes.single().bytes)
            } finally {
                owner.cancelAndJoin()
            }
        }
    }

    @Test
    fun timedOutConnectCannotStartSetupOrInvalidateTheNextRetry() = runTest {
        withFixture { f ->
            val requests = mutableListOf<ReconnectionRequest>()
            backgroundScope.launch { f.repository.reconnectionRequested.collect { requests += it } }
            discover(f, chosen)
            f.connectGate = CompletableDeferred()
            val owner = async { f.repository.connect(f.repository.scannedDevices.value.single()) }
            runCurrent()
            val p = f.peripherals.single()
            p.connectReturnGate = CompletableDeferred()
            p.disconnectGateOnCalls = setOf(1)
            p.disconnectGate = CompletableDeferred()
            try {
                // The first scope becomes visible just before the caller loses the timeout race.
                advanceTimeBy(BleConstants.CONNECTION_TIMEOUT_MS - 100)
                f.connectGate!!.complete(Unit)
                runCurrent()
                val firstLink = assertIs<State.Connected>(p.state.value)
                advanceTimeBy(100)
                runCurrent()
                assertEquals(1, p.disconnectCalls)
                assertTrue(p.observations.isEmpty(), "Unclaimed Connected must not start notification setup")
                assertTrue(p.reads.isEmpty())
                assertIs<ConnectionState.Connecting>(f.repository.connectionState.value)
                p.connectReturnGate = null
                p.disconnectGate!!.complete(Unit)
                runCurrent()
                // A delayed state notification from the retired scope during retry backoff.
                p.state.value = firstLink
                runCurrent()
                assertTrue(p.observations.isEmpty())
                assertIs<ConnectionState.Connecting>(f.repository.connectionState.value)
                p.connectGate = CompletableDeferred()
                advanceTimeBy(BleConstants.Timing.CONNECTION_RETRY_DELAY_MS)
                advanceTimeBy(250)
                p.connectGate!!.complete(Unit)
                runCurrent()
                assertTrue(owner.await().isSuccess)
                assertEquals(2, p.connectCalls)
                val attempt = ConnectionLogRepository.instance.logs.value.first { it.eventType == LogEventType.CONNECT_ATTEMPT }
                assertTrue(attempt.details.orEmpty().contains("connected=+250ms"), "Retired scope must not appear in the retry trace")
                assertEquals(1, p.observations.count { it == BleConstants.repsCharacteristic })
                assertIs<ConnectionState.Connected>(f.repository.connectionState.value)
                assertTrue(requests.isEmpty())
                assertTrue(p.writes.isEmpty())
                p.dropConnection()
                runCurrent()
                assertEquals(chosen.identifier.toString(), requests.single().deviceAddress)
            } finally {
                p.disconnectGate!!.complete(Unit)
                owner.cancelAndJoin()
            }
        }
    }

    @Test
    fun returnedScopeMustStillOwnTheLiveLinkBeforeSetup() = runTest {
        withFixture { f ->
            discover(f, chosen)
            f.connectGate = CompletableDeferred()
            val owner = async { f.repository.connect(f.repository.scannedDevices.value.single()) }
            runCurrent()
            val p = f.peripherals.single()
            p.connectReturnGate = CompletableDeferred()
            f.connectGate!!.complete(Unit)
            runCurrent()
            // A different active scope is visible by the time the original call returns.
            p.state.value = State.Connected(p.scope)
            p.connectReturnGate!!.complete(Unit)
            runCurrent()
            assertTrue(owner.isCompleted, "Fail immediately without waiting out another timeout")
            assertTrue(owner.await().isFailure)
            assertEquals(1, p.connectCalls)
            assertTrue(p.observations.isEmpty())
            assertTrue(p.reads.isEmpty())
            assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
        }
    }

    @Test
    fun monitorTimeoutDisconnectEmitsReconnectionRequest() = runTest {
        withFixture { f ->
            val requests = mutableListOf<ReconnectionRequest>()
            backgroundScope.launch { f.repository.reconnectionRequested.collect { requests += it } }
            val p = connectChosen(f)
            p.readGate = CompletableDeferred()

            advanceTimeBy(10_000L)
            runCurrent()

            assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
            assertEquals(1, requests.size)
            assertEquals(chosen.identifier.toString(), requests.single().deviceAddress)
            assertEquals("monitor_polling_timeout", requests.single().reason)
            assertEquals(1, p.disconnectCalls)
        }
    }

    @Test
    fun monitorNonTimeoutGattErrorsAreBoundedAndEmitSingleReconnectionRequest() = runTest {
        withFixture { f ->
            val requests = mutableListOf<ReconnectionRequest>()
            backgroundScope.launch { f.repository.reconnectionRequested.collect { requests += it } }
            val p = connectChosen(f)
            p.monitorReadFailure = IllegalStateException("GATT read failed")

            // Issue #1490: fast errors alone no longer drop the trainer inside the loss window.
            advanceTimeBy(2_000L)
            runCurrent()
            assertTrue(f.repository.connectionState.value is ConnectionState.Connected)
            assertTrue(requests.isEmpty())
            assertEquals(0, p.disconnectCalls)

            // Sustained failure past MONITOR_LOSS_WINDOW_MS since the last good read is a loss.
            advanceTimeBy(6_000L)
            runCurrent()

            assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
            assertEquals(1, requests.size)
            assertEquals("monitor_polling_timeout", requests.single().reason)
            assertEquals(1, p.disconnectCalls)

            val readsAtDisconnect = p.reads.size
            advanceTimeBy(2_000L)
            runCurrent()
            assertEquals(readsAtDisconnect, p.reads.size)
        }
    }

    @Test
    fun unvalidatedOverLimitOrMalformedFrameIsRejectedBeforeGattWrite() = runTest {
        withFixture { f ->
            discover(f, first)
            val selection = f.repository.scannedDevices.value.single()
            assertTrue(f.repository.connect(selection).isSuccess)
            runCurrent()
            val p = f.peripherals.single()

            fun patchFloatLE(frame: ByteArray, offset: Int, value: Float) {
                val bits = value.toRawBits()
                frame[offset] = (bits and 0xFF).toByte()
                frame[offset + 1] = ((bits ushr 8) and 0xFF).toByte()
                frame[offset + 2] = ((bits ushr 16) and 0xFF).toByte()
                frame[offset + 3] = ((bits ushr 24) and 0xFF).toByte()
            }

            // Every model is capped at 100 kg/cable; 110 kg must be rejected before GATT write.
            val overWeightFrame = BlePacketFactory.createProgramParams(
                WorkoutParameters(ProgramMode.OldSchool, reps = 8, weightPerCableKg = 110f),
                maxWeightPerCableKg = 110f,
            )
            assertTrue(f.repository.sendWorkoutCommand(overWeightFrame).isFailure)
            assertTrue(p.writes.isEmpty())

            val validBase = BlePacketFactory.createProgramParams(
                WorkoutParameters(ProgramMode.OldSchool, reps = 8, weightPerCableKg = 100f),
                CommandLimits.V_FORM_MAX_WEIGHT_PER_CABLE_KG,
            )
            val overProgressionFrame = validBase.copyOf().also {
                patchFloatLE(it, BleConstants.ActivationPacket.OFFSET_PROGRESSION, 10f)
            }
            assertTrue(f.repository.sendWorkoutCommand(overProgressionFrame).isFailure)
            assertTrue(p.writes.isEmpty())

            val nanWeightFrame = validBase.copyOf().also {
                patchFloatLE(it, BleConstants.ActivationPacket.OFFSET_TARGET_WEIGHT, Float.NaN)
            }
            assertTrue(f.repository.sendWorkoutCommand(nanWeightFrame).isFailure)
            assertTrue(p.writes.isEmpty())

            assertTrue(f.repository.sendWorkoutCommand(byteArrayOf(0x04, 0, 0, 0)).isFailure)
            assertTrue(f.repository.sendWorkoutCommand(byteArrayOf(0x7F, 0, 0, 0)).isFailure)
            val overEchoFrame = BlePacketFactory.createEchoControl(
                level = EchoLevel.HARD,
                warmupReps = 2,
                targetReps = 8,
                eccentricPct = 150,
            ).also {
                it[0x08] = 200.toByte()
                it[0x09] = 0
            }
            assertTrue(f.repository.sendWorkoutCommand(overEchoFrame).isFailure)
            assertTrue(p.writes.isEmpty())

            assertTrue(f.repository.sendWorkoutCommand(validBase).isSuccess)
            assertEquals(1, p.writes.size)
        }
    }

    @Test
    fun disconnectDuringOnDeviceReadyReturnsResultFailure() = runTest {
        assertTeardownDuringOnDeviceReadyReturnsResultFailure(cancel = false)
    }

    @Test
    fun cancelConnectionDuringOnDeviceReadyReturnsResultFailure() = runTest {
        assertTeardownDuringOnDeviceReadyReturnsResultFailure(cancel = true)
    }

    private suspend fun TestScope.assertTeardownDuringOnDeviceReadyReturnsResultFailure(cancel: Boolean) {
        withFixture { f ->
            discover(f, chosen)
            val selection = f.repository.scannedDevices.value.single()
            val requests = mutableListOf<ReconnectionRequest>()
            backgroundScope.launch { f.repository.reconnectionRequested.collect { requests += it } }
            val repsGate = CompletableDeferred<Unit>()
            f.repsSubscriptionGate = repsGate

            val owner = async { f.repository.connect(selection) }
            try {
                runCurrent()
                assertFalse(owner.isCompleted)
                if (cancel) f.repository.cancelConnection() else f.repository.disconnect()
                runCurrent()

                assertTrue(owner.isCompleted)
                assertFalse(owner.isCancelled, "Teardown during onDeviceReady must not leak CancellationException out of connect()")
                assertTrue(owner.await().isFailure)
                assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
                assertTrue(requests.isEmpty())
            } finally {
                repsGate.complete(Unit)
                owner.cancelAndJoin()
            }
        }
    }

    @Test
    fun phoenixPrefixDeviceHasDiscoveryParity() = runTest {
        withFixture { f ->
            val unnamed = CompositionAdvertisement(
                id = "00000000-0000-4000-8000-000000000010",
                name = null,
                rssi = -30,
                uuids = listOf(BleConstants.NUS_SERVICE_UUID),
            )
            val phoenixNamed = CompositionAdvertisement(
                id = "00000000-0000-4000-8000-000000000011",
                name = "Phoenix_Test",
                rssi = -50,
                uuids = listOf(BleConstants.NUS_SERVICE_UUID),
            )
            val unnamedLater = CompositionAdvertisement(
                id = "00000000-0000-4000-8000-000000000012",
                name = null,
                rssi = -10,
                uuids = listOf(BleConstants.NUS_SERVICE_UUID),
            )

            discover(f, unnamed)
            assertTrue(f.repository.scannedDevices.value.isEmpty())

            f.advertisements.emit(phoenixNamed)
            runCurrent()
            assertEquals(listOf("Phoenix_Test"), f.repository.scannedDevices.value.map { it.name })

            f.advertisements.emit(unnamedLater)
            runCurrent()
            assertEquals(listOf("Phoenix_Test"), f.repository.scannedDevices.value.map { it.name })

            f.repository.stopScanning()
            runCurrent()

            val scanConnect = async { f.repository.scanAndConnect(5_000L) }
            try {
                runCurrent()
                f.advertisements.emit(phoenixNamed)
                runCurrent()
                assertTrue(scanConnect.await().isSuccess)
                val state = assertIs<ConnectionState.Connected>(f.repository.connectionState.value)
                assertEquals("Phoenix_Test", state.deviceName)
            } finally {
                scanConnect.cancelAndJoin()
            }
        }
    }

    @Test
    fun manualScanQualifiesCurrentAdvertisementAndRetainsNamedDevices() = runTest {
        withFixture { f ->
            val id = "00000000-0000-4000-8000-000000000010"
            val qualified = CompositionAdvertisement(id, null, peripheralName = "Vee_Cached")
            discover(f, first, qualified)
            assertEquals(setOf("Vee_First", "Vee_Cached"), f.repository.scannedDevices.value.map { it.name }.toSet())
            val stale = f.repository.scannedDevices.value.single { it.address == id }
            f.advertisements.emit(CompositionAdvertisement(id, null, uuids = emptyList(), peripheralName = "Vee_Cached"))
            f.advertisements.emit(CompositionAdvertisement("00000000-0000-4000-8000-000000000011", null, peripheralName = "Other"))
            runCurrent()
            assertEquals(listOf("Vee_First"), f.repository.scannedDevices.value.map { it.name })
            assertTrue(f.repository.connect(stale).isFailure)
            assertTrue(f.constructed.isEmpty())
            val named = f.repository.scannedDevices.value.single()
            assertTrue(f.repository.connect(named).isSuccess)
            assertSame(first, f.constructed.single())
        }
    }

    @Test
    fun manualScanQualifiedCachedNameConnectsOnlyAfterSelection() = runTest {
        withFixture { f ->
            val candidate = CompositionAdvertisement("00000000-0000-4000-8000-000000000010", null, peripheralName = "Vee_Cached")
            discover(f, candidate)
            assertTrue(f.constructed.isEmpty())
            val selection = f.repository.scannedDevices.value.single()
            assertEquals("Vee_Cached", selection.name)
            assertTrue(f.repository.connect(selection).isSuccess)
            assertSame(candidate, f.constructed.single())
        }
    }

    @Test
    fun oldConnectedPeripheralDisconnectDoesNotOverwriteReplacementScan() = runTest {
        withFixture { f ->
            val old = connectChosen(f)
            assertTrue(f.repository.startScanning().isSuccess)
            runCurrent()
            old.dropConnection()
            runCurrent()
            assertEquals(ConnectionState.Scanning, f.repository.connectionState.value)
            assertEquals(1, f.scanCollectors)
            f.advertisements.emit(first)
            runCurrent()
            assertEquals(listOf("Vee_First"), f.repository.scannedDevices.value.map { it.name })
        }
    }

    @Test
    fun autoScanOffersQualifiedCachedNameWithoutConnecting() = runTest {
        withFixture { f ->
            val candidate = CompositionAdvertisement(
                id = "00000000-0000-4000-8000-000000000010",
                name = null,
                peripheralName = "Vee_Chosen",
            )
            val scan = async { f.repository.scanAndConnect(5_000L) }
            try {
                runCurrent()
                f.advertisements.emit(candidate)
                runCurrent()
                assertEquals(listOf(candidate.identifier.toString()), f.repository.scannedDevices.value.map { it.address })
                assertEquals("Vee_Chosen", f.repository.scannedDevices.value.single().name)
                assertTrue(f.constructed.isEmpty())
                assertFalse(scan.isCompleted)
            } finally {
                scan.cancelAndJoin()
            }
        }
    }

    @Test
    fun cachedNameSelectionWaitsForReadinessAndDoesNotDoubleConnectOnLateName() = runTest {
        withFixture { f ->
            val candidate = CompositionAdvertisement("00000000-0000-4000-8000-000000000010", null, peripheralName = "Vee_Chosen")
            val gate = CompletableDeferred<Unit>()
            f.repsSubscriptionGate = gate
            val scan = async { f.repository.scanAndConnect(5_000L) }
            try {
                runCurrent()
                f.advertisements.emit(candidate)
                runCurrent()
                val device = f.repository.scannedDevices.value.single()
                val selection = async { f.repository.connect(device) }
                runCurrent()
                assertEquals(1, f.constructed.size)
                assertSame(candidate, f.constructed.single())
                assertFalse(selection.isCompleted)
                assertFalse(scan.isCompleted)
                assertFalse(f.repository.connectionState.value is ConnectionState.Connected)
                assertTrue(f.peripherals.single().writes.isEmpty())
                f.advertisements.emit(CompositionAdvertisement("00000000-0000-4000-8000-000000000010", "Vee_Chosen"))
                runCurrent()
                assertEquals(1, f.constructed.size)
                gate.complete(Unit)
                assertTrue(selection.await().isSuccess)
                assertTrue(scan.await().isSuccess)
                assertEquals(candidate.identifier.toString(), assertIs<ConnectionState.Connected>(f.repository.connectionState.value).deviceAddress)
                assertEquals(1, f.constructed.size)
                assertTrue(f.peripherals.single().writes.isEmpty())
            } finally {
                gate.complete(Unit)
                scan.cancelAndJoin()
            }
        }
    }

    @Test
    fun lateNamedAdvertisementAndTapShareOneConnection() = runTest {
        withFixture { f ->
            val id = "00000000-0000-4000-8000-000000000010"
            val gate = CompletableDeferred<Unit>()
            f.repsSubscriptionGate = gate
            val scan = async { f.repository.scanAndConnect(5_000L) }
            try {
                runCurrent()
                f.advertisements.emit(CompositionAdvertisement(id, null, peripheralName = "Vee_Chosen"))
                runCurrent()
                val device = f.repository.scannedDevices.value.single()
                f.advertisements.emit(CompositionAdvertisement(id, "Vee_Chosen"))
                runCurrent()
                val selection = async { f.repository.connect(device) }
                runCurrent()
                assertFalse(selection.isCompleted)
                assertEquals(1, f.constructed.size)
                gate.complete(Unit)
                assertTrue(scan.await().isSuccess)
                assertTrue(selection.await().isSuccess)
                assertEquals(1, f.constructed.size)
            } finally {
                gate.complete(Unit)
                scan.cancelAndJoin()
            }
        }
    }

    @Test
    fun staleSameAddressCannotJoinClaimedAutomaticConnection() = runTest {
        withFixture { f ->
            val id = "00000000-0000-4000-8000-000000000010"
            val candidate = CompositionAdvertisement(id, null, peripheralName = "Vee_Chosen")
            discover(f, candidate)
            val stale = f.repository.scannedDevices.value.single()
            val gate = CompletableDeferred<Unit>()
            f.repsSubscriptionGate = gate
            val scan = async { f.repository.scanAndConnect(5_000L) }
            try {
                runCurrent()
                f.advertisements.emit(candidate)
                runCurrent()
                val current = f.repository.scannedDevices.value.single()
                f.advertisements.emit(CompositionAdvertisement(id, "Vee_Chosen"))
                runCurrent()
                assertEquals(1, f.constructed.size)
                assertTrue(f.repository.connect(stale).isFailure)
                val selection = async { f.repository.connect(current) }
                runCurrent()
                assertFalse(selection.isCompleted)
                gate.complete(Unit)
                assertTrue(scan.await().isSuccess)
                assertTrue(selection.await().isSuccess)
                assertEquals(1, f.constructed.size)
            } finally {
                gate.complete(Unit)
                scan.cancelAndJoin()
            }
        }
    }

    @Test
    fun autoScanRejectsUnqualifiedAdvertisementsAndDistinguishesEmpty() = runTest {
        withFixture { f ->
            val scan = async { f.repository.scanAndConnect(1000) }
            runCurrent()
            f.advertisements.emit(CompositionAdvertisement("00000000-0000-4000-8000-000000000020", null, uuids = emptyList(), peripheralName = "Vee_Cached"))
            f.advertisements.emit(CompositionAdvertisement("00000000-0000-4000-8000-000000000021", "Other", peripheralName = "Vee_Cached"))
            f.advertisements.emit(CompositionAdvertisement("00000000-0000-4000-8000-000000000022", null, peripheralName = "Other"))
            runCurrent()
            assertTrue(f.repository.scannedDevices.value.isEmpty())
            assertTrue(f.constructed.isEmpty())
            advanceTimeBy(1000)
            runCurrent()
            assertEquals("Devices seen, trainer not identified", scan.await().exceptionOrNull()?.message)
        }
        withFixture { f ->
            val scan = async { f.repository.scanAndConnect(1000) }
            runCurrent()
            advanceTimeBy(1000)
            runCurrent()
            assertEquals("No trainer found", scan.await().exceptionOrNull()?.message)
            assertTrue(f.constructed.isEmpty())
        }
    }

    @Test
    fun successfulManualSelectionCannotBeReused() = runTest {
        withFixture { f ->
            discover(f, chosen)
            val selection = f.repository.scannedDevices.value.single()
            assertTrue(f.repository.connect(selection).isSuccess)
            assertTrue(f.repository.connect(selection).isFailure)
            assertEquals(listOf<Advertisement>(chosen), f.constructed)
            assertEquals(chosen.identifier.toString(), assertIs<ConnectionState.Connected>(f.repository.connectionState.value).deviceAddress)
        }
    }

    @Test
    fun timedOutManualScanSelectionCannotBeReused() = runTest {
        withFixture { f ->
            discover(f, chosen)
            val selection = f.repository.scannedDevices.value.single()
            advanceTimeBy(BleConstants.SCAN_TIMEOUT_MS)
            runCurrent()
            assertTrue(f.repository.connect(selection).isFailure)
            assertTrue(f.constructed.isEmpty())
        }
    }

    @Test
    fun claimedManualSelectionInvalidatesOtherDiscoveredDevices() = runTest {
        withFixture { f ->
            discover(f, first, chosen)
            val devices = f.repository.scannedDevices.value
            val selected = devices.single { it.address == first.identifier.toString() }
            val stale = devices.single { it.address == chosen.identifier.toString() }
            assertTrue(f.repository.connect(selected).isSuccess)
            assertTrue(f.repository.connect(stale).isFailure)
            assertEquals(listOf<Advertisement>(first), f.constructed)
        }
    }

    @Test
    fun stoppingManualScanClearsVisibleDevices() = runTest {
        withFixture { f ->
            discover(f, first, chosen)
            assertEquals(2, f.repository.scannedDevices.value.size)
            f.repository.stopScanning()
            assertTrue(f.repository.scannedDevices.value.isEmpty())
        }
    }

    @Test
    fun claimedConnectionIsRejectedWhenNewScanStartsDuringCleanup() = runTest {
        withFixture { f ->
            discover(f, first)
            val selection = f.repository.scannedDevices.value.single()
            val cleanup = CompletableDeferred<Unit>()
            f.scanCleanupGate = cleanup
            val connection = async { f.repository.connect(selection) }
            runCurrent()
            val replacement = async { f.repository.startScanning() }
            try {
                runCurrent()
                assertFalse(connection.isCompleted)
                assertFalse(replacement.isCompleted)
                assertEquals(1, f.scanCollectors)
                cleanup.complete(Unit)
                runCurrent()
                assertTrue(replacement.await().isSuccess)
                assertTrue(connection.await().isFailure)
                assertTrue(f.constructed.isEmpty())
                assertEquals(1, f.scanCollectors)
                assertEquals(ConnectionState.Scanning, f.repository.connectionState.value)
            } finally {
                cleanup.complete(Unit)
                connection.cancelAndJoin()
                replacement.cancelAndJoin()
            }
        }
    }

    @Test
    fun stoppedManualScanRejectsItsOldSelection() = runTest {
        withFixture { f ->
            discover(f, chosen)
            val selection = f.repository.scannedDevices.value.single()
            f.repository.stopScanning()
            assertTrue(f.repository.connect(selection).isFailure)
            assertTrue(f.constructed.isEmpty())
        }
    }

    @Test
    fun staleManualSelectionDoesNotStopReplacementScan() = runTest {
        withFixture { f ->
            discover(f, chosen)
            val stale = f.repository.scannedDevices.value.single()
            f.repository.stopScanning()
            assertTrue(f.repository.startScanning().isSuccess)
            runCurrent()
            assertTrue(f.repository.connect(stale).isFailure)
            runCurrent()
            assertEquals(1, f.scanCollectors)
            assertEquals(ConnectionState.Scanning, f.repository.connectionState.value)
            assertTrue(f.constructed.isEmpty())
        }
    }

    @Test
    fun cancelInvalidatesPendingAutomaticScanRegistration() = runTest {
        withFixture { f ->
            discover(f, first)
            val cleanup = CompletableDeferred<Unit>()
            f.scanCleanupGate = cleanup
            val pending = async { f.repository.scanAndConnect(5_000L) }
            var teardown: kotlinx.coroutines.Deferred<Unit>? = null
            try {
                runCurrent()
                assertFalse(pending.isCompleted)
                val cancel = async { f.repository.cancelConnection() }
                teardown = cancel
                runCurrent()
                assertFalse(cancel.isCompleted, "Cancellation must wait for scanner cleanup")
                cleanup.complete(Unit)
                cancel.await()
                runCurrent()
                assertTrue(pending.await().isFailure)
                assertEquals(0, f.scanCollectors)
                assertTrue(f.constructed.isEmpty())
                assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
            } finally {
                cleanup.complete(Unit)
                pending.cancelAndJoin()
                teardown?.cancelAndJoin()
            }
        }
    }

    @Test
    fun stopInvalidatesPendingScanRegistration() = runTest {
        for (automatic in listOf(false, true)) {
            withFixture { f ->
                discover(f, first)
                val cleanup = CompletableDeferred<Unit>()
                f.scanCleanupGate = cleanup
                val pending = async {
                    if (automatic) f.repository.scanAndConnect(5_000L) else f.repository.startScanning()
                }
                var teardown: kotlinx.coroutines.Deferred<Unit>? = null
                try {
                    runCurrent()
                    assertFalse(pending.isCompleted)
                    val stop = async { f.repository.stopScanning() }
                    teardown = stop
                    runCurrent()
                    assertFalse(stop.isCompleted, "Stop must wait for scanner cleanup")
                    cleanup.complete(Unit)
                    stop.await()
                    runCurrent()
                    assertTrue(pending.await().isFailure)
                    assertEquals(0, f.scanCollectors)
                    assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
                    assertTrue(f.constructed.isEmpty())
                } finally {
                    cleanup.complete(Unit)
                    pending.cancelAndJoin()
                    teardown?.cancelAndJoin()
                }
            }
        }
    }

    @Test
    fun supersededStartsCannotRegisterAfterReplacementOrStop() = runTest {
        for (automatic in listOf(false, true)) {
            for (stopReplacement in listOf(false, true)) {
                withFixture { f ->
                    discover(f, first)
                    val cleanup = CompletableDeferred<Unit>()
                    f.scanCleanupGate = cleanup
                    val pending = async {
                        if (automatic) f.repository.scanAndConnect(5_000L) else f.repository.startScanning()
                    }
                    try {
                        runCurrent()
                        assertFalse(pending.isCompleted)
                        val replacement = async { f.repository.startScanning() }
                        runCurrent()
                        assertFalse(replacement.isCompleted)
                        assertEquals(1, f.scanCollectors)
                        val stop = if (stopReplacement) async { f.repository.stopScanning() } else null
                        runCurrent()
                        cleanup.complete(Unit)
                        stop?.join()
                        runCurrent()
                        assertTrue(pending.await().isFailure)
                        assertEquals(!stopReplacement, replacement.await().isSuccess)
                        if (!stopReplacement) {
                            f.advertisements.emit(chosen)
                            runCurrent()
                            assertEquals(1, f.scanCollectors)
                            assertEquals(listOf(chosen.identifier.toString()), f.repository.scannedDevices.value.map { it.address })
                            assertEquals(ConnectionState.Scanning, f.repository.connectionState.value)
                        } else {
                            assertEquals(0, f.scanCollectors)
                            assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
                        }
                        assertTrue(f.constructed.isEmpty())
                    } finally {
                        cleanup.complete(Unit)
                        pending.cancelAndJoin()
                    }
                }
            }
        }
    }

    @Test
    fun cancelledAdmittedHandoffClearsDetachedScanWithoutTouchingReplacement() = runTest {
        for (replace in listOf(false, true)) {
            withFixture { f ->
                discover(f, first, chosen)
                val selection = f.repository.scannedDevices.value.first { it.address == first.identifier.toString() }
                val cleanup = CompletableDeferred<Unit>()
                f.scanCleanupGate = cleanup
                val request = async { f.repository.connect(selection) }
                try {
                    runCurrent()
                    assertFalse(request.isCompleted, "Admitted handoff must wait for scanner cleanup")
                    val replacement = if (replace) async { f.repository.startScanning() } else null
                    runCurrent()
                    if (replacement != null) assertFalse(replacement.isCompleted)
                    request.cancelAndJoin()
                    assertTrue(request.isCancelled, "Caller cancellation must propagate")
                    assertTrue(f.constructed.isEmpty())
                    if (replace) {
                        assertEquals(ConnectionState.Scanning, f.repository.connectionState.value)
                        assertTrue(f.repository.scannedDevices.value.isEmpty())
                    } else {
                        assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
                        assertTrue(f.repository.scannedDevices.value.isEmpty())
                        assertTrue(f.repository.connect(selection).isFailure)
                    }
                    cleanup.complete(Unit)
                    runCurrent()
                    if (replacement != null) {
                        assertTrue(replacement.await().isSuccess)
                        f.advertisements.emit(chosen)
                        runCurrent()
                    }
                    assertEquals(if (replace) 1 else 0, f.scanCollectors)
                    if (replace) {
                        assertEquals(ConnectionState.Scanning, f.repository.connectionState.value)
                        assertEquals(listOf(chosen.identifier.toString()), f.repository.scannedDevices.value.map { it.address })
                    }
                } finally {
                    cleanup.complete(Unit)
                    request.cancelAndJoin()
                }
            }
        }
    }

    @Test
    fun cancelledAutomaticHandoffClearsScanningState() = runTest {
        withFixture { f ->
            val cleanup = CompletableDeferred<Unit>()
            f.scanCleanupGate = cleanup
            val scan = async { f.repository.scanAndConnect(5_000L) }
            try {
                runCurrent()
                f.advertisements.emit(first)
                runCurrent()
                assertFalse(scan.isCompleted)
                assertEquals(1, f.scanCollectors)
                scan.cancel()
                cleanup.complete(Unit)
                scan.join()
                runCurrent()
                assertTrue(scan.isCancelled)
                assertEquals(0, f.scanCollectors)
                assertTrue(f.constructed.isEmpty())
                assertTrue(f.repository.scannedDevices.value.isEmpty())
                assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
            } finally {
                cleanup.complete(Unit)
                scan.cancelAndJoin()
            }
        }
    }

    @Test
    fun replacementScanDuringEntryCleanupRejectsOldSelection() = runTest {
        withFixture { f ->
            val old = connectChosen(f)
            discover(f, first)
            val selection = f.repository.scannedDevices.value.single()
            val gate = CompletableDeferred<Unit>()
            old.disconnectGateOnCalls = setOf(old.disconnectCalls + 1)
            old.disconnectGate = gate
            val request = async { f.repository.connect(selection) }
            try {
                runCurrent()
                assertFalse(request.isCompleted)
                assertTrue(f.repository.startScanning().isSuccess)
                runCurrent()
                f.advertisements.emit(chosen)
                runCurrent()
                gate.complete(Unit)
                assertTrue(request.await().isFailure)
                runCurrent()
                assertEquals(listOf<Advertisement>(chosen), f.constructed)
                assertEquals(ConnectionState.Scanning, f.repository.connectionState.value)
                assertEquals(listOf(chosen.identifier.toString()), f.repository.scannedDevices.value.map { it.address })
            } finally {
                gate.complete(Unit)
                request.cancelAndJoin()
            }
        }
    }

    @Test
    fun cancelledEntryCleanupDoesNotOverwriteReplacementScan() = runTest {
        withFixture { f ->
            val old = connectChosen(f)
            discover(f, first)
            val selection = f.repository.scannedDevices.value.single()
            val gate = CompletableDeferred<Unit>()
            old.disconnectGateOnCalls = setOf(old.disconnectCalls + 1)
            old.disconnectGate = gate
            val request = async { f.repository.connect(selection) }
            try {
                runCurrent()
                assertFalse(request.isCompleted)
                assertTrue(f.repository.startScanning().isSuccess)
                runCurrent()
                f.advertisements.emit(chosen)
                runCurrent()
                request.cancelAndJoin()
                assertTrue(request.isCancelled)
                assertEquals(ConnectionState.Scanning, f.repository.connectionState.value)
                assertEquals(listOf(chosen.identifier.toString()), f.repository.scannedDevices.value.map { it.address })
            } finally {
                gate.complete(Unit)
                request.cancelAndJoin()
            }
        }
    }

    @Test
    fun teardownRevokesOldConnectionBeforeWaitingForAutomaticScanCleanup() = runTest {
        for (cancel in listOf(false, true)) {
            withFixture { f ->
                val old = connectChosen(f)
                assertTrue(old.activeObservations > 0)
                val cleanup = CompletableDeferred<Unit>()
                val disconnectGate = CompletableDeferred<Unit>()
                old.disconnectGateOnCalls = setOf(old.disconnectCalls + 1)
                old.disconnectGate = disconnectGate
                f.scanCleanupGate = cleanup
                val scan = async { f.repository.scanAndConnect(5_000L) }
                var teardown: kotlinx.coroutines.Deferred<Unit>? = null
                try {
                    runCurrent()
                    assertEquals(1, f.scanCollectors)
                    teardown = async {
                        if (cancel) f.repository.cancelConnection() else f.repository.disconnect()
                    }
                    runCurrent()
                    assertFalse(teardown.isCompleted, "Teardown must join scanner cleanup")
                    assertEquals(0, old.activeObservations, "Old observers must be revoked before the scan join")
                    cleanup.complete(Unit)
                    runCurrent()
                    assertFalse(teardown.isCompleted, "Old peripheral disconnect must be parked")
                    scan.await()
                    f.scanCleanupGate = null
                    discover(f, first)
                    assertTrue(f.repository.connect(f.repository.scannedDevices.value.single()).isSuccess)
                    runCurrent()
                    val replacement = f.peripherals.last()
                    disconnectGate.complete(Unit)
                    teardown.await()
                    runCurrent()
                    assertEquals(0, replacement.disconnectCalls)
                    assertIs<ConnectionState.Connected>(f.repository.connectionState.value)
                    assertTrue(replacement.activeObservations > 0)
                } finally {
                    cleanup.complete(Unit)
                    disconnectGate.complete(Unit)
                    scan.cancelAndJoin()
                    teardown?.cancelAndJoin()
                }
            }
        }
    }

    @Test
    fun teardownCannotPublishDisconnectedOverReplacementScan() = runTest {
        for (cancel in listOf(false, true)) {
            withFixture { f ->
                val old = connectChosen(f)
                val gate = CompletableDeferred<Unit>()
                old.disconnectGateOnCalls = setOf(old.disconnectCalls + 1)
                old.disconnectGate = gate
                val teardown = async {
                    if (cancel) f.repository.cancelConnection() else f.repository.disconnect()
                }
                try {
                    runCurrent()
                    assertFalse(teardown.isCompleted)
                    assertTrue(f.repository.startScanning().isSuccess)
                    runCurrent()
                    f.advertisements.emit(first)
                    runCurrent()
                    gate.complete(Unit)
                    teardown.join()
                    assertEquals(ConnectionState.Scanning, f.repository.connectionState.value)
                    assertEquals(listOf(first.identifier.toString()), f.repository.scannedDevices.value.map { it.address })
                } finally {
                    gate.complete(Unit)
                    teardown.cancelAndJoin()
                }
            }
        }
    }

    @Test
    fun oldStopCannotPublishDisconnectedOverReplacementScan() = runTest {
        withFixture { f ->
            discover(f, first)
            val cleanup = CompletableDeferred<Unit>()
            f.scanCleanupGate = cleanup
            val stop = async { f.repository.stopScanning() }
            try {
                runCurrent()
                assertFalse(stop.isCompleted, "Old scanner cleanup must be parked")
                val replacement = async { f.repository.startScanning() }
                runCurrent()
                assertFalse(replacement.isCompleted)
                assertEquals(1, f.scanCollectors)
                cleanup.complete(Unit)
                stop.join()
                runCurrent()
                assertTrue(replacement.await().isSuccess)
                f.advertisements.emit(chosen)
                runCurrent()
                assertEquals(ConnectionState.Scanning, f.repository.connectionState.value)
                assertEquals(1, f.scanCollectors)
                assertEquals(listOf(chosen.identifier.toString()), f.repository.scannedDevices.value.map { it.address })
            } finally {
                cleanup.complete(Unit)
                stop.cancelAndJoin()
            }
        }
    }

    @Test
    fun replacementScanDuringPhysicalConnectCannotPublishOldConnection() = runTest {
        withFixture { f ->
            discover(f, first)
            val selection = f.repository.scannedDevices.value.single()
            val gate = CompletableDeferred<Unit>()
            f.connectGate = gate
            val owner = async { f.repository.connect(selection) }
            try {
                runCurrent()
                val old = f.peripherals.single()
                discover(f, chosen)
                gate.complete(Unit)
                runCurrent()
                assertTrue(owner.await().isFailure)
                assertEquals(1, old.disconnectCalls)
                assertFalse(f.repository.connectionState.value is ConnectionState.Connected)
                assertEquals(chosen.identifier.toString(), f.repository.scannedDevices.value.single().address)
            } finally {
                gate.complete(Unit)
                owner.cancelAndJoin()
            }
        }
    }

    @Test
    fun replacementScanDuringReadyUpCannotPublishOldConnection() = runTest {
        withFixture { f ->
            discover(f, first)
            val selection = f.repository.scannedDevices.value.single()
            val gate = CompletableDeferred<Unit>()
            f.repsSubscriptionGate = gate
            val owner = async { f.repository.connect(selection) }
            try {
                runCurrent()
                val old = f.peripherals.single()
                assertFalse(owner.isCompleted, "Ready-up must be parked at notification subscription")
                discover(f, chosen)
                gate.complete(Unit)
                runCurrent()
                assertTrue(owner.await().isFailure)
                assertEquals(1, old.disconnectCalls)
                assertFalse(f.repository.connectionState.value is ConnectionState.Connected)
                assertEquals(chosen.identifier.toString(), f.repository.scannedDevices.value.single().address)
            } finally {
                gate.complete(Unit)
                owner.cancelAndJoin()
            }
        }
    }

    @Test
    fun cancelledTeardownStillDisconnectsAfterScannerCleanup() = runTest {
        for (cancel in listOf(false, true)) {
            withFixture { f ->
                val old = connectChosen(f)
                val gate = CompletableDeferred<Unit>()
                f.scanCleanupGate = gate
                discover(f, first)
                val teardown = async {
                    if (cancel) f.repository.cancelConnection() else f.repository.disconnect()
                }
                try {
                    runCurrent()
                    assertFalse(teardown.isCompleted)
                    teardown.cancel()
                    runCurrent()
                    gate.complete(Unit)
                    teardown.join()
                    runCurrent()
                    assertTrue(teardown.isCancelled)
                    assertEquals(1, old.disconnectCalls)
                    assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
                } finally {
                    gate.complete(Unit)
                    teardown.cancelAndJoin()
                }
            }
        }
    }

    @Test
    fun stoppedAutomaticSelectionWaitingForAdmissionCannotReplaceOwner() = runTest {
        withFixture { f ->
            discover(f, first)
            val ownerDevice = f.repository.scannedDevices.value.single()
            val gate = CompletableDeferred<Unit>()
            f.connectGate = gate
            val owner = async { f.repository.connect(ownerDevice) }
            var scan: kotlinx.coroutines.Deferred<Result<Unit>>? = null
            try {
                runCurrent()
                assertEquals(1, f.constructed.size)
                f.connectGate = null
                scan = async { f.repository.scanAndConnect(5_000L) }
                runCurrent()
                f.advertisements.emit(chosen)
                runCurrent()
                assertFalse(scan.isCompleted)
                f.repository.stopScanning()
                gate.complete(Unit)
                assertTrue(owner.await().isFailure, "A replacement scan supersedes an unfinished owner even when stopped")
                assertTrue(scan.await().isFailure)
                assertEquals(listOf<Advertisement>(first), f.constructed)
                assertEquals(1, f.peripherals.single().disconnectCalls)
                assertFalse(f.repository.connectionState.value is ConnectionState.Connected)
            } finally {
                gate.complete(Unit)
                scan?.cancelAndJoin()
                owner.cancelAndJoin()
            }
        }
    }

    @Test
    fun unrelatedTrafficDoesNotChangeEmptyAutoScanResult() = runTest {
        withFixture { f ->
            val scan = async { f.repository.scanAndConnect(1000) }
            runCurrent()
            f.advertisements.emit(CompositionAdvertisement("00000000-0000-4000-8000-000000000040", "Headphones", uuids = emptyList()))
            runCurrent()
            advanceTimeBy(1000)
            runCurrent()
            assertEquals("No trainer found", scan.await().exceptionOrNull()?.message)
        }
    }

    @Test
    fun explicitTeardownStopsManualScanAndInvalidatesSelection() = runTest {
        for (cancel in listOf(false, true)) {
            withFixture { f ->
                discover(f, chosen)
                val selection = f.repository.scannedDevices.value.single()
                assertEquals(1, f.scanCollectors)
                if (cancel) f.repository.cancelConnection() else f.repository.disconnect()
                runCurrent()
                assertEquals(0, f.scanCollectors)
                assertTrue(f.repository.scannedDevices.value.isEmpty())
                assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
                assertTrue(f.repository.connect(selection).isFailure)
                f.advertisements.emit(chosen)
                runCurrent()
                assertTrue(f.constructed.isEmpty())
                assertTrue(f.repository.scannedDevices.value.isEmpty())
            }
        }
    }

    @Test
    fun disconnectStopsAutomaticScanBeforeLaterAdvertisement() = runTest {
        assertExplicitTeardownStopsAutomaticScan(cancel = false)
    }

    @Test
    fun cancelConnectionStopsAutomaticScanBeforeLaterAdvertisement() = runTest {
        assertExplicitTeardownStopsAutomaticScan(cancel = true)
    }

    private suspend fun TestScope.assertExplicitTeardownStopsAutomaticScan(cancel: Boolean) {
        withFixture { f ->
            val scan = async { f.repository.scanAndConnect(5_000L) }
            try {
                runCurrent()
                assertEquals(1, f.scanCollectors)
                val candidate = CompositionAdvertisement(
                    "00000000-0000-4000-8000-000000000010", null, peripheralName = "Vee_Cached",
                )
                f.advertisements.emit(candidate)
                runCurrent()
                assertEquals(1, f.repository.scannedDevices.value.size)
                if (cancel) f.repository.cancelConnection() else f.repository.disconnect()
                runCurrent()
                assertTrue(f.repository.scannedDevices.value.isEmpty())
                assertEquals(0, f.scanCollectors)
                assertTrue(scan.isCompleted)
                assertTrue(scan.await().isFailure)
                f.advertisements.emit(chosen)
                runCurrent()
                assertTrue(f.constructed.isEmpty())
                assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
            } finally {
                scan.cancelAndJoin()
            }
        }
    }

    @Test
    fun stopScanningCancelsInFlightScanAndConnect() = runTest {
        withFixture { f ->
            val scanConnect = async { f.repository.scanAndConnect(5_000L) }
            try {
                runCurrent()
                assertEquals(1, f.scanCollectors)
                assertEquals(ConnectionState.Scanning, f.repository.connectionState.value)

                f.repository.stopScanning()
                runCurrent()

                assertEquals(0, f.scanCollectors)
                assertTrue(scanConnect.isCompleted)
                assertFalse(scanConnect.isCancelled)
                assertTrue(scanConnect.await().isFailure)
                assertEquals(ConnectionState.Disconnected, f.repository.connectionState.value)
            } finally {
                scanConnect.cancelAndJoin()
            }
        }
    }

    @Test
    fun initialDropMidReadyUpFailsWithoutReconnectionRequest() = runTest {
        withFixture { f ->
            discover(f, chosen)
            val selection = f.repository.scannedDevices.value.single()
            val requests = mutableListOf<ReconnectionRequest>()
            backgroundScope.launch { f.repository.reconnectionRequested.collect { requests += it } }
            val repsGate = CompletableDeferred<Unit>()
            f.repsSubscriptionGate = repsGate

            val owner = async { f.repository.connect(selection) }
            try {
                runCurrent()
                val p = f.peripherals.single()
                assertFalse(owner.isCompleted)

                p.dropConnection()
                runCurrent()

                assertTrue(owner.isCompleted)
                assertTrue(owner.await().isFailure)
                assertTrue(requests.isEmpty(), "Drop before ready-up completes must not request reconnect")
                assertEquals(0, p.activeObservations)
            } finally {
                repsGate.complete(Unit)
                owner.cancelAndJoin()
            }
        }
    }

    @Test
    fun disconnectCancelsObserverRetryAndNonCriticalObserverJobs() = runTest {
        withFixture { f ->
            val p = connectChosen(f)
            advanceTimeBy(100)
            runCurrent()
            assertEquals(3, p.activeObservations)

            f.repository.disconnect()
            runCurrent()
            val readsAtDisconnect = p.reads.size
            val writesAtDisconnect = p.writes.size
            advanceTimeBy(5_000L)
            runCurrent()

            assertEquals(0, p.activeObservations)
            assertEquals(readsAtDisconnect, p.reads.size)
            assertEquals(writesAtDisconnect, p.writes.size)
        }
    }

    @Test
    fun discoModeStopsOnUnexpectedDisconnectAndExplicitDisconnect() = runTest {
        withFixture { f ->
            val p1 = connectChosen(f)
            f.repository.startDiscoMode()
            runCurrent()
            assertTrue(f.repository.discoModeActive.value)
            val writesBeforeDrop = p1.writes.size

            p1.dropConnection()
            runCurrent()
            assertFalse(f.repository.discoModeActive.value)
            advanceTimeBy(600L)
            runCurrent()
            assertEquals(writesBeforeDrop, p1.writes.size)

            val p2 = connectChosen(f)
            f.repository.startDiscoMode()
            runCurrent()
            assertTrue(f.repository.discoModeActive.value)
            val writesBeforeDisconnect = p2.writes.size

            f.repository.disconnect()
            runCurrent()
            assertFalse(f.repository.discoModeActive.value)
            advanceTimeBy(600L)
            runCurrent()
            assertEquals(writesBeforeDisconnect, p2.writes.size)
        }
    }

    @Test
    fun connectAttemptsAndBluetoothStateReachTheLogExport() = runTest {
        withFixture { f ->
            val logs = ConnectionLogRepository.instance.logs
            val before = logs.value.firstOrNull()?.id ?: 0L
            fun exported(type: String) = logs.value.filter { it.id > before && it.eventType == type }.reversed()

            f.bluetoothState.emit("poweredOn")
            discover(f, chosen)
            f.connectGate = CompletableDeferred()
            val result = async { f.repository.connect(f.repository.scannedDevices.value.single()) }
            runCurrent()
            val p = f.peripherals.single()
            p.cancelConnectGateOnDisconnect = false

            // Issue #1490: the first attempt never gets past link setup (CoreBluetooth never connects).
            advanceTimeBy(BleConstants.CONNECTION_TIMEOUT_MS)
            runCurrent()
            val timedOut = exported(LogEventType.CONNECT_ATTEMPT).single()
            assertEquals("WARNING", timedOut.level)
            assertEquals("Connection attempt 1/3 timed out during link setup", timedOut.message)
            assertEquals(
                "link=+0ms; services=-; observes=-; connected=-; elapsedMs=15000; bluetooth=poweredOn",
                timedOut.details,
            )
            assertEquals(null, timedOut.deviceAddress, "Attempt entries carry no device identifier")

            // A stack reset is recorded as it happens, and later attempts report the current state.
            f.bluetoothState.emit("resetting")
            runCurrent()
            f.bluetoothState.emit("poweredOn")
            advanceTimeBy(BleConstants.Timing.CONNECTION_RETRY_DELAY_MS)
            runCurrent()
            advanceTimeBy(250L)
            f.connectGate?.complete(Unit)
            runCurrent()
            assertTrue(result.await().isSuccess)

            val connected = exported(LogEventType.CONNECT_ATTEMPT).last()
            assertEquals("INFO", connected.level)
            assertEquals("Connection attempt 2/3 connected", connected.message)
            assertEquals(
                "link=+0ms; services=-; observes=-; connected=+250ms; elapsedMs=250; bluetooth=poweredOn",
                connected.details,
            )
            assertEquals(
                listOf(
                    "INFO" to "Bluetooth state: poweredOn",
                    "WARNING" to "Bluetooth state changed: poweredOn -> resetting",
                    "INFO" to "Bluetooth state changed: resetting -> poweredOn",
                ),
                exported(LogEventType.BLUETOOTH_STATE).map { it.level to it.message },
            )
        }
    }
}
