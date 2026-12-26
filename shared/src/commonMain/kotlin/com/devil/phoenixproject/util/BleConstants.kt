package com.devil.phoenixproject.util

import com.juul.kable.characteristicOf
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * BLE Constants - UUIDs and configuration values for trainer device communication
 * Nordic UART service UUIDs and trainer protocol constants.
 */
@Suppress("unused") // Protocol reference constants - many are kept for documentation
@OptIn(ExperimentalUuidApi::class)
object BleConstants {
    // Service UUIDs (String)
    const val NUS_SERVICE_UUID_STRING = "6e400001-b5a3-f393-e0a9-e50e24dcca9e"

    // Primary characteristic UUIDs
    const val NUS_RX_CHAR_UUID_STRING = "6e400002-b5a3-f393-e0a9-e50e24dcca9e"
    const val SAMPLE_CHAR_UUID_STRING = "90e991a6-c548-44ed-969b-eb541014eae3" // 28 bytes
    const val CABLE_LEFT_CHAR_UUID_STRING = "bc4344e9-8d63-4c89-8263-951e2d74f744" // 6 bytes
    const val CABLE_RIGHT_CHAR_UUID_STRING = "92ef83d6-8916-4921-8172-a9919bc82566" // 6 bytes
    const val REPS_CHAR_UUID_STRING = "8308f2a6-0875-4a94-a86f-5c5c5e1b068a" // 24 bytes notifiable
    const val MODE_CHAR_UUID_STRING = "67d0dae0-5bfc-4ea2-acc9-ac784dee7f29" // 4 bytes notifiable
    const val VERSION_CHAR_UUID_STRING = "74e994ac-0e80-4c02-9cd0-76cb31d3959b" // Variable
    const val WIFI_STATE_CHAR_UUID_STRING = "a7d06ce0-2e84-485f-9c25-3d4ba6fe7319" // 74 bytes
    const val HEURISTIC_CHAR_UUID_STRING = "c7b73007-b245-4503-a1ed-9e4e97eb9802" // Variable
    const val DIAGNOSTIC_CHAR_UUID_STRING = "5fa538ec-d041-42f6-bbd6-c30d475387b7" // Variable

    // Command IDs (machine protocol)
    object Commands {
        const val RESET_COMMAND: Byte = 0x0A // Reset/init - accepted by the device as a recovery stop
        const val ECHO_COMMAND: Byte = 0x4E // 32-byte packet (78 decimal)
        const val ACTIVATION_COMMAND: Byte = 0x04 // 96-byte packet
        const val DEFAULT_ROM_REP_COUNT: Byte = 3 // activation RepCounts.baseline and .adaptive
    }

    /**
     * Activation packet (0x04) byte layout — 96-byte frame.
     *
     * Layout:
     * - 0x30-0x3F: concentric activation phase
     * - 0x40-0x4F: eccentric activation phase
     * - 0x48-0x4F: eccentric-up ramp inside the eccentric activation phase
     * - 0x50-0x53: forceMin (0.0f)
     * - 0x54-0x57: forceMax (adjustedWeight + 10.0f — force ceiling)
     * - 0x58-0x5B: target weight (adjustedWeight — actual operating weight)
     * - 0x5C-0x5F: progression (progressionRegressionKg)
     *
     * Activation packets keep 0x48-0x4F as the mode profile's eccentric-up
     * ramp bytes. The active force fields live in the trailing block at 0x50-0x5F.
     */
    object ActivationPacket {
        const val SIZE = 96

        // Profile-tail offsets.
        const val OFFSET_ECC_UP_MIN_MMS = 0x48
        const val OFFSET_ECC_UP_MAX_MMS = 0x4A
        const val OFFSET_ECC_UP_RAMP = 0x4C

        // Force config block
        const val OFFSET_FORCE_MIN = 0x50 // 0.0f in activation packets
        const val OFFSET_FORCE_MAX = 0x54 // adjustedWeight + 10.0f (force ceiling)
        const val OFFSET_TARGET_WEIGHT = 0x58 // adjustedWeight (actual operating weight)
        const val OFFSET_PROGRESSION = 0x5C // progressionRegressionKg
    }

    // Connection timeouts
    const val CONNECTION_TIMEOUT_MS = 15000L
    const val GATT_OPERATION_TIMEOUT_MS = 5000L
    const val SCAN_TIMEOUT_MS = 30000L

    // -------------------------------------------------------------------------
    // UUID vals (parsed from string constants for Kable usage)
    // -------------------------------------------------------------------------

    // Primary Service UUID
    val NUS_SERVICE_UUID = Uuid.parse(NUS_SERVICE_UUID_STRING)

    // Primary Characteristic UUIDs
    val NUS_TX_UUID = Uuid.parse(NUS_RX_CHAR_UUID_STRING) // Write to device (app TX = device RX, hence NUS_RX_CHAR_UUID_STRING for 6e400002)
    val MONITOR_UUID = Uuid.parse(SAMPLE_CHAR_UUID_STRING)
    val REPS_UUID = Uuid.parse(REPS_CHAR_UUID_STRING)

    // Additional Characteristic UUIDs (complete protocol coverage)
    val DIAGNOSTIC_UUID = Uuid.parse(DIAGNOSTIC_CHAR_UUID_STRING)
    val HEURISTIC_UUID = Uuid.parse(HEURISTIC_CHAR_UUID_STRING)
    val VERSION_UUID = Uuid.parse(VERSION_CHAR_UUID_STRING)
    val MODE_UUID = Uuid.parse(MODE_CHAR_UUID_STRING)

    // Device Information Service (DIS) - standard BLE service for firmware version
    val DIS_SERVICE_UUID = Uuid.parse("0000180a-0000-1000-8000-00805f9b34fb")
    val FIRMWARE_REVISION_UUID = Uuid.parse("00002a26-0000-1000-8000-00805f9b34fb")

    // -------------------------------------------------------------------------
    // Timing constants
    // -------------------------------------------------------------------------
    object Timing {
        const val CONNECTION_RETRY_COUNT = 3
        const val CONNECTION_RETRY_DELAY_MS = 1500L // Android BLE needs 1-2s between GATT retries
        const val DESIRED_MTU = 247 // Match parent repo (needs 100+ for 96-byte program frames)
        const val HEARTBEAT_INTERVAL_MS = 2000L
        const val HEARTBEAT_READ_TIMEOUT_MS = 1500L
        const val DELOAD_EVENT_DEBOUNCE_MS = 2000L
        const val DIAGNOSTIC_POLL_INTERVAL_MS = 500L // Keep-alive polling (matching parent)
        const val HEURISTIC_POLL_INTERVAL_MS = 250L // Force telemetry polling (4Hz - matching parent repo)
        const val DIAGNOSTIC_LOG_EVERY = 20L // Log diagnostic poll success every N reads
        const val STATE_TRANSITION_DWELL_MS = 200L
        const val WAITING_FOR_REST_TIMEOUT_MS = 3000L
        const val MAX_CONSECUTIVE_TIMEOUTS = 5

        /**
         * Issue #1490: monitor polling is declared lost only after [MAX_CONSECUTIVE_TIMEOUTS]
         * consecutive failures AND this long without one successful read. Five timeouts take
         * about as long (5 x [HEARTBEAT_READ_TIMEOUT_MS] plus retry gaps), which was the budget
         * before 1.1.2. Since then fast read errors also count, so without this floor a burst of
         * errors while the phone's radio re-arranges for other devices (earbuds) made the app
         * drop the trainer itself within a second.
         */
        const val MONITOR_LOSS_WINDOW_MS = 7_500L

        // Reps notification subscription resilience.
        // RCA (2026-06-28): the reps CCCD (descriptor) write is issued by Kable's
        // observe() flow OUTSIDE BleOperationQueue, so it can race other in-flight
        // GATT operations during the connection-setup burst and fail with Android
        // ERROR_GATT_WRITE_REQUEST_BUSY ("WriteRequestBusy"). The failure was caught
        // once and the subscription torn down permanently — rep counting was silently
        // dead for the whole session until the user toggled Bluetooth (forcing a
        // reconnect that re-rolled the race). These bound an automatic busy-retry /
        // resubscribe so the failure self-heals.
        const val REPS_SUBSCRIBE_MAX_ATTEMPTS = 5
        const val REPS_SUBSCRIBE_BACKOFF_BASE_MS = 100L // 100, 200, 400, 800 (capped)
        const val REPS_SUBSCRIBE_BACKOFF_MAX_MS = 800L
        const val REPS_SUBSCRIBE_READY_TIMEOUT_MS = 2000L // fail-open gate for polling/non-critical observes
    }

    // -------------------------------------------------------------------------
    // Threshold constants
    // -------------------------------------------------------------------------
    object Thresholds {
        // Handle detection thresholds (from parent repo - proven working)
        // Position values are in mm (raw firmware = mm since issue #1400), so thresholds are in mm.
        // The pre-#1400 values were tuned against cm-scaled data and are scaled x10 here so
        // control behavior is numerically identical on the corrected scale.
        const val HANDLE_GRABBED_THRESHOLD = 80.0 // Position > 80.0mm = handles grabbed
        const val HANDLE_REST_THRESHOLD = 50.0 // Position < 50.0mm = handles at rest

        // Velocity is in mm/s (raw firmware velocity since issue #1400)
        const val VELOCITY_THRESHOLD = 500.0 // Velocity > 500 mm/s = significant movement
        const val AUTO_START_VELOCITY_THRESHOLD = 200.0 // Lower threshold for auto-start grab detection

        // Velocity smoothing (Issue #204, #214)
        // EMA alpha: 0.3 = balanced smoothing (faster response during direction changes)
        const val VELOCITY_SMOOTHING_ALPHA = 0.3

        // Sample validation
        const val MIN_POSITION = -10000 // Valid position range
        const val MAX_POSITION = 10000 // Valid position range

        // Sanity bound for MEASURED load, not a weight limit. A program frame sends
        // forceMax = target + 10 kg of headroom, so a 100 kg set may read up to 110 kg.
        const val MAX_MEASURED_LOAD_PER_CABLE_KG = 110f
        const val POSITION_JUMP_THRESHOLD = 200.0f // Max allowed position change between samples (mm)

        // Handle state hysteresis - Issue #176: Dynamic baseline threshold for overhead pulley setups
        const val GRAB_DELTA_THRESHOLD = 100.0 // Position change (mm) to detect grab
        const val RELEASE_DELTA_THRESHOLD = 50.0 // Position must return within 50mm of baseline
    }

    // -------------------------------------------------------------------------
    // Heartbeat no-op command
    // -------------------------------------------------------------------------
    private val HEARTBEAT_NO_OP_BYTES = byteArrayOf(0x00, 0x00, 0x00, 0x00)
    val HEARTBEAT_NO_OP: ByteArray get() = HEARTBEAT_NO_OP_BYTES.copyOf()

    // -------------------------------------------------------------------------
    // Pre-built Kable characteristic references
    // -------------------------------------------------------------------------
    val txCharacteristic = characteristicOf(service = NUS_SERVICE_UUID, characteristic = NUS_TX_UUID)
    val monitorCharacteristic = characteristicOf(service = NUS_SERVICE_UUID, characteristic = MONITOR_UUID)
    val repsCharacteristic = characteristicOf(service = NUS_SERVICE_UUID, characteristic = REPS_UUID)
    val diagnosticCharacteristic = characteristicOf(service = NUS_SERVICE_UUID, characteristic = DIAGNOSTIC_UUID)
    val heuristicCharacteristic = characteristicOf(service = NUS_SERVICE_UUID, characteristic = HEURISTIC_UUID)
    val versionCharacteristic = characteristicOf(service = NUS_SERVICE_UUID, characteristic = VERSION_UUID)
    val modeCharacteristic = characteristicOf(service = NUS_SERVICE_UUID, characteristic = MODE_UUID)
    val firmwareRevisionCharacteristic = characteristicOf(service = DIS_SERVICE_UUID, characteristic = FIRMWARE_REVISION_UUID)

    // -------------------------------------------------------------------------
    // Standard Bluetooth SIG Heart Rate / Battery GATT constants (vendor-neutral)
    // -------------------------------------------------------------------------
    object Hrm {
        const val HR_SERVICE_UUID_STRING = "0000180d-0000-1000-8000-00805f9b34fb"
        const val HR_MEASUREMENT_CHAR_UUID_STRING = "00002a37-0000-1000-8000-00805f9b34fb"
        const val BATTERY_SERVICE_UUID_STRING = "0000180f-0000-1000-8000-00805f9b34fb"
        const val BATTERY_LEVEL_CHAR_UUID_STRING = "00002a19-0000-1000-8000-00805f9b34fb"

        val HR_SERVICE_UUID = Uuid.parse(HR_SERVICE_UUID_STRING)
        val HR_MEASUREMENT_UUID = Uuid.parse(HR_MEASUREMENT_CHAR_UUID_STRING)
        val BATTERY_SERVICE_UUID = Uuid.parse(BATTERY_SERVICE_UUID_STRING)
        val BATTERY_LEVEL_UUID = Uuid.parse(BATTERY_LEVEL_CHAR_UUID_STRING)

        val hrMeasurementCharacteristic = characteristicOf(service = HR_SERVICE_UUID, characteristic = HR_MEASUREMENT_UUID)
        val batteryLevelCharacteristic = characteristicOf(service = BATTERY_SERVICE_UUID, characteristic = BATTERY_LEVEL_UUID)
    }

    // -------------------------------------------------------------------------
    // Polar PMD (Measurement Data) GATT constants & commands — Polar-specific
    // -------------------------------------------------------------------------
    object PolarPmd {
        const val PMD_SERVICE_UUID_STRING = "fb005c80-02e7-f387-1cad-8acd2d8df0c8"
        const val PMD_CONTROL_POINT_CHAR_UUID_STRING = "fb005c81-02e7-f387-1cad-8acd2d8df0c8"
        const val PMD_DATA_CHAR_UUID_STRING = "fb005c82-02e7-f387-1cad-8acd2d8df0c8"

        val PMD_SERVICE_UUID = Uuid.parse(PMD_SERVICE_UUID_STRING)
        val PMD_CONTROL_POINT_UUID = Uuid.parse(PMD_CONTROL_POINT_CHAR_UUID_STRING)
        val PMD_DATA_UUID = Uuid.parse(PMD_DATA_CHAR_UUID_STRING)

        val pmdControlPointCharacteristic = characteristicOf(service = PMD_SERVICE_UUID, characteristic = PMD_CONTROL_POINT_UUID)
        val pmdDataCharacteristic = characteristicOf(service = PMD_SERVICE_UUID, characteristic = PMD_DATA_UUID)

        const val DESIRED_PMD_MTU = 232

        private object Commands {
            val START_ECG = byteArrayOf(0x02, 0x00, 0x00, 0x01, 0x82.toByte(), 0x00, 0x01, 0x01, 0x0E, 0x00)
            val START_ACC = byteArrayOf(0x02, 0x02, 0x02, 0x01, 0x08, 0x00, 0x00, 0x01, 0x32, 0x00, 0x01, 0x01, 0x10, 0x00)
            val START_ACC_ASCENDING = byteArrayOf(0x02, 0x02, 0x00, 0x01, 0x32, 0x00, 0x01, 0x01, 0x10, 0x00, 0x02, 0x01, 0x08, 0x00)
            val START_ACC_FALLBACK_25HZ = byteArrayOf(0x02, 0x02, 0x00, 0x01, 0x19, 0x00, 0x01, 0x01, 0x10, 0x00, 0x02, 0x01, 0x02, 0x00)
            val STOP_ECG = byteArrayOf(0x03, 0x00)
            val STOP_ACC = byteArrayOf(0x03, 0x02)
        }

        val PMD_START_ECG_CMD: ByteArray get() = Commands.START_ECG.copyOf()
        val PMD_START_ACC_CMD: ByteArray get() = Commands.START_ACC.copyOf()
        val PMD_START_ACC_ASCENDING_CMD: ByteArray get() = Commands.START_ACC_ASCENDING.copyOf()
        val PMD_START_ACC_FALLBACK_25HZ_CMD: ByteArray get() = Commands.START_ACC_FALLBACK_25HZ.copyOf()
        val PMD_STOP_ECG_CMD: ByteArray get() = Commands.STOP_ECG.copyOf()
        val PMD_STOP_ACC_CMD: ByteArray get() = Commands.STOP_ACC.copyOf()
    }
}

