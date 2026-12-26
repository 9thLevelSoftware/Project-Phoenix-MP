@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package com.devil.phoenixproject.data.ble

import com.devil.phoenixproject.util.BleConstants
import com.juul.kable.Advertisement
import com.juul.kable.Characteristic
import com.juul.kable.Descriptor
import com.juul.kable.DiscoveredCharacteristic
import com.juul.kable.DiscoveredDescriptor
import com.juul.kable.DiscoveredService
import com.juul.kable.Identifier
import com.juul.kable.ManufacturerData
import com.juul.kable.Peripheral
import com.juul.kable.State
import com.juul.kable.WriteType
import kotlin.uuid.Uuid
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onSubscription

/** Kable API double, not a simulated radio, CoreBluetooth stack, or trainer firmware. */
internal class CompositionAdvertisement(
    id: String = "00000000-0000-0000-0000-001122334455",
    override val name: String? = "Vee_Composition",
    override val rssi: Int = -45,
    override val uuids: List<Uuid> = listOf(BleConstants.NUS_SERVICE_UUID),
    override val peripheralName: String? = name,
) : Advertisement {
    // Identifier is Uuid on Apple and String on Android. Validate UUIDs on both,
    // but do not call Android's MAC validator: this is not a radio advertisement.
    private val uuid: Any = Uuid.parse(id)
    @Suppress("USELESS_CAST")
    override val identifier: Identifier = if (uuid is Identifier) uuid else id as Identifier
    override val isConnectable: Boolean = true
    override val txPower: Int? = null

    override val manufacturerData: ManufacturerData? = null
    override fun serviceData(uuid: Uuid): ByteArray? = null
    override fun manufacturerData(companyIdentifierCode: Int): ByteArray? = null
}

internal class CompositionGattFake(
    advertisement: Advertisement,
    dispatcher: CoroutineDispatcher,
) : Peripheral {
    override val scope = CoroutineScope(SupervisorJob() + dispatcher)
    override val identifier: Identifier = advertisement.identifier
    override val name: String? = advertisement.name
    override val state = MutableStateFlow<State>(State.Disconnected())
    override val services = MutableStateFlow<List<DiscoveredService>?>(null)
    private var connectionScope: CoroutineScope? = null
    private val dispatcher = dispatcher

    var connectGate: CompletableDeferred<Unit>? = null
    // Kable can expose Connected before the awaiting caller receives its connection scope.
    var connectReturnGate: CompletableDeferred<Unit>? = null
    var cancelConnectGateOnDisconnect = true
    var repsSubscriptionGate: CompletableDeferred<Unit>? = null
    var afterRepsSubscription: (() -> Unit)? = null
    // Optional pre-physical-disconnect barrier for exact call(s).
    var disconnectGateOnCalls: Set<Int> = emptySet()
    var disconnectGate: CompletableDeferred<Unit>? = null
    // Optional first-call return barrier: physical teardown has already completed.
    var disconnectReturnGate: CompletableDeferred<Unit>? = null
    var readGate: CompletableDeferred<Unit>? = null
    var monitorReadFailure: Exception? = null
    var monitorData: ByteArray = ByteArray(16)
    // Issue #1392: tests that need a per-read sequence replace this; by default each read
    // returns a copy of [monitorData].
    var monitorResponse: () -> ByteArray = { monitorData.copyOf() }
    var operationDelayMs: Long = 10L
    var monitorReadTimes = mutableListOf<Long>()
    var virtualTimeMs: () -> Long = { 0L }
    var versionData: ByteArray = byteArrayOf()
    var writeFailure: Exception? = null
    var heartbeatAckGate: CompletableDeferred<Unit>? = null

    /** Optional authoritative service-discovery override (SD2 enumeration tests). */
    var profileOverride: List<DiscoveredService>? = null
    var connectCalls = 0
    var disconnectCalls = 0
    var activeObservations = 0
    var activeOperations = 0
    var maxConcurrentOperations = 0
    val reads = mutableListOf<Characteristic>()
    val observations = mutableListOf<Characteristic>()
    val writes = mutableListOf<Write>()
    private val notifications = mutableMapOf<Uuid, MutableSharedFlow<ByteArray>>()

    data class Write(val characteristic: Characteristic, val bytes: ByteArray, val type: WriteType)

    private class GattCharacteristic(
        source: Characteristic,
        flags: Int,
    ) : DiscoveredCharacteristic {
        override val serviceUuid = source.serviceUuid
        override val characteristicUuid = source.characteristicUuid
        override val properties = Characteristic.Properties(flags)
        override val descriptors = emptyList<DiscoveredDescriptor>()
    }

    private val profile = listOf(
        GattCharacteristic(BleConstants.txCharacteristic, 0x08),
        GattCharacteristic(BleConstants.monitorCharacteristic, 0x02),
        GattCharacteristic(BleConstants.diagnosticCharacteristic, 0x02),
        GattCharacteristic(BleConstants.heuristicCharacteristic, 0x02),
        GattCharacteristic(BleConstants.repsCharacteristic, 0x10),
        GattCharacteristic(BleConstants.versionCharacteristic, 0x12),
        GattCharacteristic(BleConstants.modeCharacteristic, 0x10),
        GattCharacteristic(BleConstants.firmwareRevisionCharacteristic, 0x02),
        // Standard Heart Rate (0x180D/0x2A37), Battery (0x180F/0x2A19) and Polar
        // PMD (FB005C80) services — the generic-HRM fixture surface (issue #1359).
        GattCharacteristic(BleConstants.Hrm.hrMeasurementCharacteristic, 0x10),
        GattCharacteristic(BleConstants.Hrm.batteryLevelCharacteristic, 0x12),
        GattCharacteristic(BleConstants.PolarPmd.pmdControlPointCharacteristic, 0x18),
        GattCharacteristic(BleConstants.PolarPmd.pmdDataCharacteristic, 0x10),
    ).groupBy { it.serviceUuid }.map { (uuid, chars) ->
        object : DiscoveredService {
            override val serviceUuid = uuid
            override val characteristics: List<DiscoveredCharacteristic> = chars
        }
    }

    override suspend fun connect(): CoroutineScope {
        connectCalls++
        state.value = State.Connecting.Bluetooth
        connectGate?.await()
        val connected = CoroutineScope(SupervisorJob() + dispatcher)
        connectionScope = connected
        services.value = profileOverride ?: profile
        state.value = State.Connected(connected)
        connectReturnGate?.await()
        return connected
    }

    override suspend fun disconnect() {
        disconnectCalls++
        if (disconnectCalls in disconnectGateOnCalls) disconnectGate?.await()
        if (cancelConnectGateOnDisconnect) connectGate?.cancel()
        dropConnection()
        if (disconnectCalls == 1) disconnectReturnGate?.await()
    }

    fun dropConnection() {
        connectionScope?.cancel()
        connectionScope = null
        services.value = null
        state.value = State.Disconnected()
    }

    override fun close() {
        dropConnection()
        scope.cancel()
    }

    override suspend fun maximumWriteValueLengthForType(writeType: WriteType): Int = 512
    override suspend fun rssi(): Int = -45

    private fun requireCharacteristic(characteristic: Characteristic, flag: Int) {
        check(state.value is State.Connected) { "Not connected" }
        val found = services.value.orEmpty().flatMap { it.characteristics }.any {
            it.serviceUuid == characteristic.serviceUuid &&
                it.characteristicUuid == characteristic.characteristicUuid &&
                it.properties.value and flag != 0
        }
        check(found) { "Characteristic or required property not discovered: $characteristic" }
    }

    private suspend fun <T> operation(block: suspend () -> T): T {
        activeOperations++
        maxConcurrentOperations = maxOf(maxConcurrentOperations, activeOperations)
        return try {
            // Successful monitor reads have no production delay; emulate asynchronous GATT I/O.
            delay(operationDelayMs)
            block()
        } finally {
            activeOperations--
        }
    }

    override suspend fun read(characteristic: Characteristic): ByteArray {
        requireCharacteristic(characteristic, 0x02)
        reads += characteristic
        return operation {
            when (characteristic.characteristicUuid) {
                BleConstants.MONITOR_UUID -> {
                    monitorReadFailure?.let { throw it }
                    readGate?.await()
                    monitorReadTimes += virtualTimeMs()
                    monitorResponse()
                }
                BleConstants.DIAGNOSTIC_UUID -> ByteArray(18).also {
                    it[0] = 42
                    it[12] = 25
                }
                BleConstants.VERSION_UUID -> versionData.copyOf()
                BleConstants.FIRMWARE_REVISION_UUID -> "composition-fixture".encodeToByteArray()
                BleConstants.Hrm.BATTERY_LEVEL_UUID -> byteArrayOf(87)
                else -> byteArrayOf()
            }
        }
    }

    override suspend fun write(characteristic: Characteristic, data: ByteArray, writeType: WriteType) {
        requireCharacteristic(characteristic, if (writeType == WriteType.WithResponse) 0x08 else 0x04)
        operation {
            writeFailure?.let { throw it }
            if (characteristic == BleConstants.txCharacteristic && data.contentEquals(BleConstants.HEARTBEAT_NO_OP)) {
                heartbeatAckGate?.await()
            }
            writes += Write(characteristic, data.copyOf(), writeType)
        }
    }

    override fun observe(characteristic: Characteristic, onSubscription: suspend () -> Unit): Flow<ByteArray> = flow {
        requireCharacteristic(characteristic, 0x10)
        observations += characteristic
        activeObservations++
        try {
            // Kable observe flows survive disconnect and wait for a later reconnect.
            emitAll(
                notifications.getOrPut(characteristic.characteristicUuid) { MutableSharedFlow() }
                    .onSubscription {
                        if (characteristic.characteristicUuid == BleConstants.REPS_UUID) {
                            repsSubscriptionGate?.await()
                        }
                        onSubscription()
                        if (characteristic.characteristicUuid == BleConstants.REPS_UUID) {
                            afterRepsSubscription?.invoke()
                        }
                    }
                    .filter { state.value is State.Connected },
            )
        } finally {
            activeObservations--
        }
    }

    suspend fun notifyReps(bytes: ByteArray) {
        notifications.getValue(BleConstants.REPS_UUID).emit(bytes)
    }

    /** Deliver a notification for any observed characteristic (HR 0x2A37, battery, PMD data, ...). */
    suspend fun notify(characteristic: Characteristic, bytes: ByteArray) {
        notifications.getOrPut(characteristic.characteristicUuid) { MutableSharedFlow() }.emit(bytes)
    }

    override suspend fun read(descriptor: Descriptor): ByteArray = error("Unexpected descriptor read")
    override suspend fun write(descriptor: Descriptor, data: ByteArray): Unit = error("Unexpected descriptor write")
}

/**
 * Build a discovered-service entry for authoritative service-enumeration tests
 * (SD2 ABSENT derivation). Properties flag 0x12 = read + notify, sufficient for
 * the manager's probe calls.
 */
internal fun fakeDiscoveredService(serviceUuid: Uuid, characteristicUuids: List<Uuid>): DiscoveredService =
    object : DiscoveredService {
        override val serviceUuid = serviceUuid
        override val characteristics: List<DiscoveredCharacteristic> = characteristicUuids.map { charUuid ->
            object : DiscoveredCharacteristic {
                override val serviceUuid = serviceUuid
                override val characteristicUuid = charUuid
                override val properties = Characteristic.Properties(0x12)
                override val descriptors = emptyList<DiscoveredDescriptor>()
            }
        }
    }
