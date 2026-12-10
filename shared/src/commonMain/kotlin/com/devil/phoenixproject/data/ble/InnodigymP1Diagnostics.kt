package com.devil.phoenixproject.data.ble

import com.devil.phoenixproject.util.BleConstants
import com.devil.phoenixproject.util.rethrowIfCancellation
import com.juul.kable.Advertisement
import com.juul.kable.Peripheral
import com.juul.kable.WriteType
import com.juul.kable.characteristicOf
import com.juul.kable.notify
import com.juul.kable.writeWithoutResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

internal sealed interface InnodigymP1DiagnosticResult {
    data class Read(val snapshot: InnodigymP1Snapshot) : InnodigymP1DiagnosticResult
    data object BluetoothUnavailable : InnodigymP1DiagnosticResult
    data object NotFound : InnodigymP1DiagnosticResult
    data object ReadFailed : InnodigymP1DiagnosticResult
}

/** One-shot diagnostics with its own peripheral and no workout repository state. */
@OptIn(ExperimentalUuidApi::class)
internal class InnodigymP1Diagnostics(
    private val scanner: BleScannerCoordinator,
    private val bluetooth: BluetoothReadiness,
    private val createPeripheral: (Advertisement) -> Peripheral = { Peripheral(it) },
) {
    private val probeLock = Mutex()

    suspend fun probe(): InnodigymP1DiagnosticResult = probeLock.withLock {
        if (!bluetooth.isReady()) return InnodigymP1DiagnosticResult.BluetoothUnavailable

        try {
            val advertisement = withTimeoutOrNull(BleConstants.SCAN_TIMEOUT_MS) {
                scanner.advertisements().firstOrNull {
                    it.isConnectable != false && isInnodigymP1Max(
                        name = it.name ?: it.peripheralName,
                        advertisesVendorService = service in it.uuids,
                        manufacturerData = it.manufacturerData(COMPANY_ID),
                    )
                }
            } ?: return InnodigymP1DiagnosticResult.NotFound

            val peripheral = createPeripheral(advertisement)
            try {
                val snapshot = withTimeoutOrNull(BleConstants.CONNECTION_TIMEOUT_MS) {
                    val connectionScope = peripheral.connect()
                    // The observed 41-byte notification requires 44 bytes including ATT overhead.
                    // CoreBluetooth negotiates the MTU itself and has no explicit request API.
                    val mtu = peripheral.requestMtuIfSupported(64)
                    val payloadCapacity = mtu?.minus(ATT_OVERHEAD)
                        ?: peripheral.maximumWriteValueLengthForType(WriteType.WithoutResponse)
                    check(payloadCapacity >= LONGEST_CAPTURED_NOTIFICATION) {
                        "P1 Max notification exceeds the negotiated MTU"
                    }
                    peripheral.readSnapshot(connectionScope)
                }
                if (snapshot == null) InnodigymP1DiagnosticResult.ReadFailed
                else InnodigymP1DiagnosticResult.Read(snapshot)
            } finally {
                try {
                    withContext(NonCancellable) {
                        withTimeoutOrNull(BleConstants.GATT_OPERATION_TIMEOUT_MS) {
                            peripheral.disconnect()
                        }
                    }
                } finally {
                    peripheral.close()
                }
            }
        } catch (error: Exception) {
            error.rethrowIfCancellation()
            InnodigymP1DiagnosticResult.ReadFailed
        }
    }

    private suspend fun Peripheral.readSnapshot(connectionScope: CoroutineScope): InnodigymP1Snapshot {
        val characteristics = services.filterNotNull().first().single { it.serviceUuid == service }.characteristics
        check(characteristics.single { it.characteristicUuid == notifyCharacteristic }.properties.notify)
        // Match notifications by UUID even when CoreBluetooth supplies a different object.
        val notifications = characteristicOf(service = service, characteristic = notifyCharacteristic)
        val requests = characteristics.single {
            it.characteristicUuid == requestCharacteristic && it.properties.writeWithoutResponse
        }
        val subscribed = CompletableDeferred<Unit>()
        val responses = Channel<ByteArray>(Channel.BUFFERED)
        val observer = connectionScope.launch {
            try {
                observe(notifications, onSubscription = { subscribed.complete(Unit) }).collect {
                    responses.send(it)
                }
            } catch (error: Exception) {
                error.rethrowIfCancellation()
                responses.close(error)
                subscribed.completeExceptionally(error)
            } finally {
                responses.close()
                subscribed.completeExceptionally(IllegalStateException("P1 Max notification stream ended"))
            }
        }
        return try {
            subscribed.await()
            readInnodigymP1Snapshot(
                send = { write(requests, it, WriteType.WithoutResponse) },
                notifications = responses,
            )
        } finally {
            // Stop collecting without waiting for a potentially stalled GATT unsubscribe.
            // The caller disconnects the session and closes its peripheral next.
            observer.cancel()
        }
    }

    private companion object {
        const val COMPANY_ID = 0x912F
        const val ATT_OVERHEAD = 3
        const val LONGEST_CAPTURED_NOTIFICATION = 41
        val service = Uuid.parse("0000fff0-0000-1000-8000-00805f9b34fb")
        val notifyCharacteristic = Uuid.parse("0000fff1-0000-1000-8000-00805f9b34fb")
        val requestCharacteristic = Uuid.parse("0000fff2-0000-1000-8000-00805f9b34fb")
    }
}
