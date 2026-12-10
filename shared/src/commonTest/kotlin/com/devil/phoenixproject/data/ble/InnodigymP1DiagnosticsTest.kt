@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class, com.juul.kable.ExperimentalApi::class)

package com.devil.phoenixproject.data.ble

import com.juul.kable.Advertisement
import com.juul.kable.Characteristic
import com.juul.kable.DiscoveredCharacteristic
import com.juul.kable.DiscoveredDescriptor
import com.juul.kable.DiscoveredService
import com.juul.kable.Peripheral
import com.juul.kable.WriteType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class InnodigymP1DiagnosticsTest {
    private val service = Uuid.parse("0000fff0-0000-1000-8000-00805f9b34fb")
    private val notify = Uuid.parse("0000fff1-0000-1000-8000-00805f9b34fb")
    private val request = Uuid.parse("0000fff2-0000-1000-8000-00805f9b34fb")
    private val advertisement = object : Advertisement by CompositionAdvertisement(name = "P1 Max", uuids = listOf(service)) {
        override fun manufacturerData(companyIdentifierCode: Int): ByteArray? =
            "001f00a85dc3".hexToByteArray().takeIf { companyIdentifierCode == 0x912F }
    }

    @Test
    fun waitsForSubscriptionAndDisconnectsBeforeStalledObserverTeardown() = runTest {
        val fake = CompositionGattFake(advertisement, StandardTestDispatcher(testScheduler))
        fake.profileOverride = listOf(profile())
        val subscriptionGate = CompletableDeferred<Unit>()
        val disconnected = CompletableDeferred<Unit>()
        val sent = Channel<String>(Channel.UNLIMITED)
        val peripheral = object : Peripheral by fake {
            override fun observe(characteristic: Characteristic, onSubscription: suspend () -> Unit): Flow<ByteArray> = flow {
                assertEquals(service, characteristic.serviceUuid)
                assertEquals(notify, characteristic.characteristicUuid)
                // Apple may deliver a different platform object for the FFF1 callback.
                assertFalse(characteristic is DiscoveredCharacteristic)
                try {
                    subscriptionGate.await()
                    onSubscription()
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) { disconnected.await() }
                }
            }

            override suspend fun write(characteristic: Characteristic, data: ByteArray, writeType: WriteType) {
                assertEquals(request, characteristic.characteristicUuid)
                assertEquals(WriteType.WithoutResponse, writeType)
                sent.send(data.toHexString())
            }

            override suspend fun disconnect() {
                disconnected.complete(Unit)
                fake.disconnect()
            }
        }
        val scanner = BleScannerCoordinator(backgroundScope) { flowOf(advertisement) }
        val service = InnodigymP1Diagnostics(scanner, BluetoothReadiness { true }) { peripheral }
        val probe = async { service.probe() }
        runCurrent()
        assertEquals(1, fake.connectCalls)
        assertTrue(sent.tryReceive().isFailure)

        subscriptionGate.complete(Unit)
        runCurrent()
        assertEquals("f507000126d8fa", sent.tryReceive().getOrThrow())

        probe.cancelAndJoin()
        assertEquals(1, fake.disconnectCalls)
        assertFalse(fake.scope.isActive)
        assertTrue(sent.tryReceive().isFailure)
    }

    @Test
    fun incompatibleGattProfileDisconnectsWithoutWriting() = runTest {
        val fake = CompositionGattFake(advertisement, StandardTestDispatcher(testScheduler))
        fake.profileOverride = listOf(profile(writeProperties = 0x08))
        val scanner = BleScannerCoordinator(backgroundScope) { flowOf(advertisement) }
        val service = InnodigymP1Diagnostics(scanner, BluetoothReadiness { true }) { fake }

        assertIs<InnodigymP1DiagnosticResult.ReadFailed>(service.probe())
        assertTrue(fake.writes.isEmpty())
        assertTrue(fake.observations.isEmpty())
        assertEquals(1, fake.disconnectCalls)
        assertFalse(fake.scope.isActive)
    }

    @Test
    fun peripheralLossDuringReadReturnsFailureAndReleasesPeripheral() = runTest {
        val fake = CompositionGattFake(advertisement, StandardTestDispatcher(testScheduler))
        fake.profileOverride = listOf(profile())
        val peripheral = object : Peripheral by fake {
            override suspend fun write(characteristic: Characteristic, data: ByteArray, writeType: WriteType) {
                fake.dropConnection()
            }
        }
        val scanner = BleScannerCoordinator(backgroundScope) { flowOf(advertisement) }
        val diagnostics = InnodigymP1Diagnostics(scanner, BluetoothReadiness { true }) { peripheral }

        assertIs<InnodigymP1DiagnosticResult.ReadFailed>(diagnostics.probe())
        assertFalse(fake.scope.isActive)
    }

    @Test
    fun insufficientAttPayloadDisconnectsWithoutWriting() = runTest {
        val fake = CompositionGattFake(advertisement, StandardTestDispatcher(testScheduler))
        fake.profileOverride = listOf(profile())
        val peripheral = object : Peripheral by fake {
            override suspend fun maximumWriteValueLengthForType(writeType: WriteType): Int = 20
        }
        val scanner = BleScannerCoordinator(backgroundScope) { flowOf(advertisement) }
        val diagnostics = InnodigymP1Diagnostics(scanner, BluetoothReadiness { true }) { peripheral }

        assertIs<InnodigymP1DiagnosticResult.ReadFailed>(diagnostics.probe())
        assertTrue(fake.writes.isEmpty())
        assertEquals(1, fake.disconnectCalls)
        assertFalse(fake.scope.isActive)
    }

    private fun profile(writeProperties: Int = 0x04): DiscoveredService =
        object : DiscoveredService {
            override val serviceUuid = service
            override val characteristics = listOf(
                characteristic(notify, 0x10),
                characteristic(request, writeProperties),
            )
        }

    private fun characteristic(uuid: Uuid, flags: Int): DiscoveredCharacteristic =
        object : DiscoveredCharacteristic {
            override val serviceUuid = service
            override val characteristicUuid = uuid
            override val properties = Characteristic.Properties(flags)
            override val descriptors = emptyList<DiscoveredDescriptor>()
        }
}
