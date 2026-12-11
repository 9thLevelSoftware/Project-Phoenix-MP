package com.devil.phoenixproject.data.ble

import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.repository.ConnectionLogRepository
import com.devil.phoenixproject.data.repository.LogEventType
import com.devil.phoenixproject.data.repository.ReconnectionRequest
import com.devil.phoenixproject.data.repository.ScannedDevice
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.elapsedRealtimeMillis
import com.devil.phoenixproject.util.BleConstants
import com.devil.phoenixproject.util.CommandLimits
import com.devil.phoenixproject.util.HardwareDetection
import com.devil.phoenixproject.util.WorkoutCommandValidator
import com.devil.phoenixproject.util.rethrowIfCancellation
import com.juul.kable.Advertisement
import com.juul.kable.Characteristic
import com.juul.kable.Peripheral
import com.juul.kable.Scanner
import com.juul.kable.State
import com.juul.kable.WriteType
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Manages the BLE connection lifecycle for Phoenix machines.
 *
 * Extracted from KableBleRepository (Phase 12) — owns the Peripheral reference exclusively.
 * All connection lifecycle code (scan, connect with retry, disconnect, auto-reconnect,
 * notification subscriptions, device readiness, command sending) lives here.
 *
 * Communicates with the facade (KableBleRepository) exclusively via callbacks.
 * Does NOT own any Flow/StateFlow declarations — those stay in the facade.
 *
 * @param scope Coroutine scope for launching background work
 * @param logRepo Connection log repository for user-visible BLE logs
 * @param bleQueue BLE operation queue for serialized read/write
 * @param pollingEngine Metric polling engine for 4 polling loops
 * @param discoMode Disco mode easter egg manager
 * @param handleDetector Handle state detection for auto-start
 * @param onConnectionStateChanged Callback when connection state changes
 * @param onScannedDevicesChanged Callback when scanned device list changes
 * @param onReconnectionRequested Callback when auto-reconnect should be attempted
 * @param onRepEventFromCharacteristic Callback for rep events from REPS characteristic
 * @param onDiagnosticData Callback for diagnostic snapshots from one-shot diagnostic reads
 */
private class ConnectionRequestSupersededException :
    IllegalStateException("Connection request superseded by explicit teardown")

internal fun hasRecognizedTrainerName(name: String?): Boolean =
    name != null && (
        name.startsWith("Vee_", ignoreCase = true) ||
            name.startsWith("VIT", ignoreCase = true) ||
            name.startsWith("Phoenix", ignoreCase = true)
        )

@OptIn(ExperimentalUuidApi::class)
internal fun matchesTrainerScanFilter(advertisement: Advertisement): Boolean {
    val name = advertisement.name
    if (name != null) {
        return hasRecognizedTrainerName(name)
    }
    val hasPhoenixServiceUuid = advertisement.uuids.any { uuid ->
        val uuidStr = uuid.toString().lowercase()
        uuidStr.startsWith("0000fef3") ||
            uuidStr == BleConstants.NUS_SERVICE_UUID_STRING
    }
    if (hasPhoenixServiceUuid) {
        return true
    }
    val fef3Uuid = try {
        Uuid.parse("0000fef3-0000-1000-8000-00805f9b34fb")
    } catch (_: Exception) {
        null
    } ?: return false
    val fef3Data = advertisement.serviceData(fef3Uuid)
    return fef3Data != null && fef3Data.isNotEmpty()
}

class KableBleConnectionManager(
    private val scope: CoroutineScope,
    private val logRepo: ConnectionLogRepository,
    private val bleQueue: BleOperationQueue,
    private val pollingEngine: MetricPollingEngine,
    private val discoMode: DiscoMode,
    private val handleDetector: HandleStateDetector,
    // Callbacks for event routing to facade flows
    private val onConnectionStateChanged: (ConnectionState) -> Unit,
    private val onScannedDevicesChanged: (List<ScannedDevice>) -> Unit,
    private val onReconnectionRequested: (ReconnectionRequest) -> Unit,
    // Callbacks for notification data routing
    private val onRepEventFromCharacteristic: (ByteArray) -> Unit,
    private val onDiagnosticData: (DiagnosticPacket) -> Unit = {},
    // Construction-only seams: lifecycle and all GATT I/O still use Kable's API.
    private val advertisements: () -> Flow<Advertisement> = { Scanner {}.advertisements },
    private val createPeripheral: (Advertisement) -> Peripheral = { Peripheral(it) },
    private val isCompatibilityPath: () -> Boolean = { BleCompatibilityMode.isActive() },
    /** Issue #1490: phone Bluetooth power-state names for the log export (iOS only; empty elsewhere). */
    private val bluetoothStates: () -> Flow<String> = { emptyFlow() },
    private val monotonicNowMs: () -> Long = ::elapsedRealtimeMillis,
) {
    private val log = Logger.withTag("KableBleConnectionManager")

    companion object {
        /**
         * Issue #333: bounded retry for the workout CONFIG write on the small-MTU
         * compatibility path. Covers the transient "Write failed: Unknown"
         * (legacy writeCharacteristic() returned false — GATT momentarily busy)
         * seen on Pixel 6 Pro, which does NOT drop the connection.
         */
        internal const val CONFIG_WRITE_RETRY_COUNT = 2
        internal const val CONFIG_WRITE_RETRY_DELAY_MS = 250L
    }

    // -------------------------------------------------------------------------
    // Characteristic references from BleConstants
    // -------------------------------------------------------------------------
    private val txCharacteristic = BleConstants.txCharacteristic
    private val monitorCharacteristic = BleConstants.monitorCharacteristic
    private val repsCharacteristic = BleConstants.repsCharacteristic
    private val diagnosticCharacteristic = BleConstants.diagnosticCharacteristic
    private val heuristicCharacteristic = BleConstants.heuristicCharacteristic
    private val versionCharacteristic = BleConstants.versionCharacteristic
    private val modeCharacteristic = BleConstants.modeCharacteristic
    private val firmwareRevisionCharacteristic = BleConstants.firmwareRevisionCharacteristic

    // -------------------------------------------------------------------------
    // State variables (9 mutable fields + 1 map) — owned exclusively by this manager
    // -------------------------------------------------------------------------

    /**
     * THE central Peripheral reference — this manager owns it exclusively.
     * @Volatile: cleared by disconnect()/cancelConnection() on the caller's
     * dispatcher while the ready-up teardown guard reads it on [scope].
     */
    @Volatile
    private var peripheral: Peripheral? = null

    /** Public read-only accessor for the current Peripheral reference. */
    val currentPeripheral: Peripheral? get() = peripheral

    /** Discovered advertisements keyed by identifier for connection lookup. */
    private val advertisementLock = reentrantLock()
    private val discoveredAdvertisements = mutableMapOf<String, Advertisement>()
    // Candidate identities survive advertisement refreshes, but not removal or a new scan.
    // All access is protected by advertisementLock.
    private val candidateIdentities = mutableMapOf<String, Long>()
    private var nextCandidateIdentity = 0L

    private fun recordAdvertisement(id: String, advertisement: Advertisement): Long {
        val identity = if (discoveredAdvertisements.containsKey(id)) {
            candidateIdentities.getValue(id)
        } else {
            (++nextCandidateIdentity).also { candidateIdentities[id] = it }
        }
        discoveredAdvertisements[id] = advertisement
        return identity
    }

    private fun clearAdvertisements() {
        discoveredAdvertisements.clear()
        candidateIdentities.clear()
    }

    private fun removeAdvertisement(id: String): Advertisement? {
        candidateIdentities.remove(id)
        return discoveredAdvertisements.remove(id)
    }

    private class AutomaticScan {
        val selection = CompletableDeferred<Advertisement>()
        val result = CompletableDeferred<Result<Unit>>()
        var selectedAddress: String? = null
        var selectedCandidateIdentity: Long? = null
    }

    // Protected by advertisementLock; selection and named discovery have one winner.
    private var automaticScan: AutomaticScan? = null
    private var scanGeneration = 0L

    /**
     * Scan-stop summary that separates named trainers from nameless service-UUID matches, so
     * "Found 1 device" never means a far-away unrelated device advertising the vendor UUID.
     */
    private fun scanResultSummary(): String = advertisementLock.withLock {
        val named = discoveredAdvertisements.values.count { it.name != null }
        val unnamed = discoveredAdvertisements.size - named
        "Found $named named Phoenix device(s), $unnamed unnamed service-UUID match(es)"
    }

    // Serializes connect callers through their final cleanup, not public teardown:
    // disconnect/cancelConnection must still interrupt pending radio work.
    private val connectAdmission = Mutex()

    // Public teardown does not acquire admission. Atomic read/increment keeps
    // invalidation visible across caller dispatchers on JVM and Kotlin/Native.
    private val teardownEpoch = atomic(0L)

    /** Active scanning job reference. */
    @Volatile
    private var scanJob: Job? = null
    // Retain the real collector until its cleanup completes, even when ownership
    // moves to a placeholder, stop, or a connection handoff.
    private var scanCleanupJob: Job? = null

    /** Active state observer job — must be cancelled before launching a new one. */
    @Volatile
    private var stateObserverJob: Job? = null

    private val observerJobsLock = reentrantLock()
    @Volatile
    private var repsObserveJob: Job? = null
    @Volatile
    private var diagnosticVersionReadJob: Job? = null
    private val nonCriticalObserveJobs = mutableListOf<Job>()
    @Volatile
    private var postConfigDiagnosticJob: Job? = null

    /**
     * Issue #333 (v10 ready gate): job running onDeviceReady() for the current
     * connection attempt. App-level Connected is not published until it completes.
     * @Volatile for the same cross-dispatcher reassignment hazard as [readyGate].
     */
    @Volatile
    private var deviceReadyJob: Job? = null

    /**
     * Issue #333 (v10 ready gate): completed when ready-up finishes for the
     * current connection attempt. @Volatile because the connect retry loop
     * reassigns it on the caller's dispatcher while the state observer
     * coroutine reads it on [scope] — a stale read would complete the previous
     * attempt's gate and force a spurious initialization timeout. The ready-up
     * coroutine captures a snapshot of this field at launch so its completions
     * always target the attempt it was started for, never a later reassignment.
     */
    @Volatile
    private var readyGate = CompletableDeferred<Unit>()

    /**
     * Issue #333: compatibility mode resolved ONCE per connection, at ready-up.
     * The persisted setting can change while connected, but MTU/heartbeat/
     * diagnostic choreography was already chosen for the live GATT connection —
     * mixing modes mid-connection would, e.g., take the compat CONFIG branch on
     * a connection that still has the large MTU. Setting changes apply on the
     * next connection, matching the Settings UI wording.
     */
    @Volatile
    private var compatibilityPathActive = false

    /** Connected device name (for logging). */
    @Volatile
    private var connectedDeviceName: String = ""

    /** Connected device address (for logging). */
    @Volatile
    private var connectedDeviceAddress: String = ""

    /**
     * Flag to track explicit disconnect (to avoid auto-reconnect).
     * @Volatile: set by disconnect()/cancelConnection() on the caller's
     * dispatcher while the ready-up teardown guard reads it on [scope].
     */
    @Volatile
    private var isExplicitDisconnect = false

    /**
     * True once the physical link reached State.Connected for the current peripheral.
     * Used to distinguish initial State.Disconnected from a real drop during ready-up.
     */
    @Volatile
    private var hasPhysicalConnection = false

    /**
     * True only after onDeviceReady() and requireReadyAttempt() finish and Connected
     * is published. Drops before ready-up must NOT request auto-reconnect.
     */
    @Volatile
    private var wasReadyConnected = false

    /** Detected firmware version (from DIS or proprietary characteristic). */
    private var detectedFirmwareVersion: String? = null

    /** Negotiated MTU (for diagnostic logging). */
    @Volatile
    private var negotiatedMtu: Int? = null

    // -------------------------------------------------------------------------
    // Local state tracking for stopScanning guard
    // -------------------------------------------------------------------------

    /**
     * Tracks the last connection state reported via callback.
     * Used by stopScanning() to guard against resetting state when not scanning.
     */
    @Volatile
    private var lastReportedState: ConnectionState = ConnectionState.Disconnected

    private fun trackNonCriticalObserveJob(job: Job) {
        observerJobsLock.withLock {
            nonCriticalObserveJobs.removeAll { !it.isActive }
            nonCriticalObserveJobs.add(job)
        }
    }

    private fun cancelObserverAndDiagnosticJobs() {
        repsObserveJob?.cancel()
        repsObserveJob = null
        diagnosticVersionReadJob?.cancel()
        diagnosticVersionReadJob = null
        postConfigDiagnosticJob?.cancel()
        postConfigDiagnosticJob = null
        observerJobsLock.withLock {
            nonCriticalObserveJobs.forEach { it.cancel() }
            nonCriticalObserveJobs.clear()
        }
    }

    private class ScanReservation(val generation: Long, val placeholder: Job, val previous: Job?)

    private fun reserveScan(session: AutomaticScan?): ScanReservation = advertisementLock.withLock {
        val previous = scanCleanupJob
        scanJob?.cancel()
        automaticScan?.selection?.cancel()
        scanGeneration++
        val placeholder = Job()
        scanJob = placeholder
        automaticScan = session
        clearAdvertisements()
        onScannedDevicesChanged(emptyList())
        reportConnectionState(ConnectionState.Scanning)
        ScanReservation(scanGeneration, placeholder, previous)
    }

    private suspend fun awaitPreviousScan(reservation: ScanReservation) {
        try {
            reservation.previous?.cancelAndJoin()
        } catch (e: CancellationException) {
            advertisementLock.withLock {
                if (scanJob === reservation.placeholder) {
                    scanGeneration++
                    scanJob = null
                    automaticScan?.selection?.cancel()
                    automaticScan = null
                    clearAdvertisements()
                    onScannedDevicesChanged(emptyList())
                    reportConnectionState(ConnectionState.Disconnected)
                }
            }
            reservation.placeholder.cancel()
            throw e
        }
    }

    private fun registerScan(reservation: ScanReservation, job: Job): Boolean = advertisementLock.withLock {
        if (scanGeneration != reservation.generation || scanJob !== reservation.placeholder) {
            job.cancel()
            false
        } else {
            scanJob = job
            scanCleanupJob = job
            // Own cleanup for both running scans and lazy jobs cancelled before entry.
            // Do not disturb a selected automatic scan: its caller owns the handoff.
            job.invokeOnCompletion {
                advertisementLock.withLock {
                    val session = automaticScan
                    if (scanGeneration == reservation.generation && scanJob === job &&
                        (session == null || session.selectedAddress == null)
                    ) {
                        scanJob = null
                        scanGeneration++
                        session?.selection?.cancel()
                        automaticScan = null
                        clearAdvertisements()
                        onScannedDevicesChanged(emptyList())
                        if (lastReportedState == ConnectionState.Scanning) {
                            reportConnectionState(ConnectionState.Disconnected)
                        }
                    }
                }
            }
            reservation.placeholder.cancel()
            true
        }
    }

    private fun reportScanDisconnected(generation: Long) {
        advertisementLock.withLock {
            if (scanGeneration == generation && lastReportedState == ConnectionState.Scanning) {
                reportConnectionState(ConnectionState.Disconnected)
            }
        }
    }

    private suspend fun cancelActiveScanJob(
        onlyAutomatic: Boolean = false,
        reportStopped: Boolean = false,
        preserveConnected: Boolean = false,
    ): Long {
        val (previousScan, generation) = advertisementLock.withLock {
            if (onlyAutomatic && automaticScan == null) return scanGeneration
            // A successful manual handoff has already detached the scan. In particular,
            // safety recovery calls stopScanning in finally after connecting; do not
            // invalidate the live connection's generation in that case.
            if (preserveConnected && scanJob == null && automaticScan == null &&
                lastReportedState is ConnectionState.Connected
            ) return scanGeneration
            scanGeneration++
            if (reportStopped && lastReportedState == ConnectionState.Scanning) {
                reportConnectionState(ConnectionState.Disconnected)
            }
            clearAdvertisements()
            if (onlyAutomatic || reportStopped) onScannedDevicesChanged(emptyList())
            automaticScan?.selection?.cancel()
            automaticScan = null
            scanJob?.cancel()
            scanJob = null
            scanCleanupJob to scanGeneration
        }
        if (previousScan != null) {
            if (previousScan !== currentCoroutineContext()[Job]) {
                previousScan.cancelAndJoin()
            } else {
                previousScan.cancel()
            }
        }
        return generation
    }

    // -------------------------------------------------------------------------
    // Helper to update connection state via callback + local tracking
    // -------------------------------------------------------------------------
    private fun reportConnectionState(state: ConnectionState) {
        lastReportedState = state
        onConnectionStateChanged(state)
    }

    private fun clearConnectionState(clearScannedDevices: Boolean = false) {
        peripheral = null
        connectedDeviceName = ""
        connectedDeviceAddress = ""
        detectedFirmwareVersion = null
        negotiatedMtu = null
        hasPhysicalConnection = false
        wasReadyConnected = false
        compatibilityPathActive = false
        if (clearScannedDevices) {
            advertisementLock.withLock {
                clearAdvertisements()
            }
            onScannedDevicesChanged(emptyList())
        }
    }

    // -------------------------------------------------------------------------
    // 1. startScanning()
    // -------------------------------------------------------------------------

    suspend fun startScanning(): Result<Unit> {
        log.i { "Starting BLE scan for Phoenix devices" }
        logRepo.info(LogEventType.SCAN_START, "Starting BLE scan for Phoenix devices")

        return try {
            val reservation = reserveScan(null)
            awaitPreviousScan(reservation)

            // Track scanned devices locally for filtering logic
            var currentScannedDevices = emptyList<ScannedDevice>()

            val activeScan = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    withTimeoutOrNull(BleConstants.SCAN_TIMEOUT_MS) {
                        advertisements()
                            .onEach { advertisement ->
                                // Debug logging for all advertisements
                                log.d {
                                    "RAW ADV: name=${advertisement.name}, id=${advertisement.identifier}, uuids=${advertisement.uuids}, rssi=${advertisement.rssi}"
                                }
                            }
                            .filter { advertisement ->
                                val matched = hasRecognizedTrainerName(advertisement.name) ||
                                    (advertisement.name == null && hasRecognizedTrainerName(advertisement.peripheralName) &&
                                        advertisement.uuids.any { it.toString().equals(BleConstants.NUS_SERVICE_UUID_STRING, ignoreCase = true) })
                                if (!matched) {
                                    advertisementLock.withLock {
                                        if (scanGeneration == reservation.generation) {
                                            val id = advertisement.identifier.toString()
                                            if (removeAdvertisement(id) != null) {
                                                currentScannedDevices = currentScannedDevices.filterNot { it.address == id }
                                                onScannedDevicesChanged(currentScannedDevices)
                                            }
                                        }
                                    }
                                }
                                val name = advertisement.name
                                if (name != null) {
                                    if (matched) {
                                        log.i { "Found Phoenix by name: $name" }
                                    } else {
                                        log.d { "Ignoring device: $name (not Phoenix)" }
                                    }
                                } else if (matched) {
                                    log.i { "Found Phoenix by service UUID/data: ${advertisement.identifier}" }
                                }
                                matched
                            }
                            .onEach { advertisement ->
                                advertisementLock.withLock {
                                if (scanGeneration != reservation.generation) return@onEach
                                @Suppress("REDUNDANT_CALL_OF_CONVERSION_METHOD") // Needed for iOS where identifier is Uuid
                                val identifier = advertisement.identifier.toString()
                                val advertisedName = advertisement.name ?: advertisement.peripheralName
                                val name = advertisedName ?: return@onEach

                                val isNewDiscovery = !discoveredAdvertisements.containsKey(identifier)
                                val candidateIdentity = recordAdvertisement(identifier, advertisement)

                                // Only log if this is a new device
                                if (isNewDiscovery) {
                                    log.d { "Discovered device: $name ($identifier) RSSI: ${advertisement.rssi}" }
                                    logRepo.info(
                                        LogEventType.DEVICE_FOUND,
                                        "Found Phoenix device",
                                        name,
                                        identifier,
                                        "RSSI: ${advertisement.rssi} dBm",
                                    )
                                }

                                // Update scanned devices list
                                val device = ScannedDevice(
                                    name = name,
                                    address = identifier,
                                    rssi = advertisement.rssi,
                                    scanGeneration = candidateIdentity,
                                )
                                val devices = currentScannedDevices.toMutableList()

                                val existingIndex = devices.indexOfFirst { it.address == identifier }
                                if (existingIndex >= 0) {
                                    devices[existingIndex] = device
                                } else {
                                    devices.add(device)
                                }
                                val sorted = devices.sortedByDescending { it.rssi }
                                currentScannedDevices = sorted
                                onScannedDevicesChanged(sorted)
                                }
                            }
                            .catch { e ->
                                e.rethrowIfCancellation()
                                log.e { "Scan error: ${e.message}" }
                                logRepo.error(LogEventType.ERROR, "BLE scan failed", details = e.message)
                                // Return to Disconnected instead of Error for scan failures - user can retry
                                reportScanDisconnected(reservation.generation)
                            }
                            .collect {}
                    }
                    // withTimeoutOrNull returned null = timeout reached, auto-stop scan
                    if (lastReportedState == ConnectionState.Scanning) {
                        log.w { "Scan timeout reached (${BleConstants.SCAN_TIMEOUT_MS}ms)" }
                        logRepo.info(
                            LogEventType.SCAN_STOP,
                            "Scan auto-stopped after timeout",
                            details = "${scanResultSummary()} in ${BleConstants.SCAN_TIMEOUT_MS}ms",
                        )
                        reportScanDisconnected(reservation.generation)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.e(e) { "Scan error: ${e.message}" }
                    logRepo.error(LogEventType.ERROR, "BLE scan failed", details = e.message)
                    reportScanDisconnected(reservation.generation)
                }
            }

            if (!registerScan(reservation, activeScan)) {
                return Result.failure(IllegalStateException("Scan superseded"))
            }
            activeScan.start()
            Result.success(Unit)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            log.e { "Failed to start scanning: ${e.message}" }
            reportConnectionState(ConnectionState.Disconnected)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // 2. stopScanning()
    // -------------------------------------------------------------------------

    suspend fun stopScanning() {
        log.i { "Stopping BLE scan" }
        logRepo.info(
            LogEventType.SCAN_STOP,
            "BLE scan stopped",
            details = scanResultSummary(),
        )
        cancelActiveScanJob(reportStopped = true, preserveConnected = true)
    }

    /**
     * Terminal lifecycle cleanup for app/repository teardown.
     * Cancels background lifecycle jobs and clears connection-facing state.
     */
    suspend fun shutdown() {
        log.i { "Shutting down BLE connection manager" }
        teardownEpoch.incrementAndGet()
        isExplicitDisconnect = true
        pollingEngine.lossAttempt?.end()
        readyGate.completeExceptionally(ConnectionRequestSupersededException())
        deviceReadyJob?.cancel()
        deviceReadyJob = null

        cancelActiveScanJob()
        stateObserverJob?.cancel()
        stateObserverJob = null
        cancelObserverAndDiagnosticJobs()
        pollingEngine.stopAll()
        discoMode.shutdown()
        handleDetector.disable()
        handleDetector.reset()

        try {
            peripheral?.disconnect()
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            log.w { "Shutdown disconnect error (non-fatal): ${e.message}" }
        } finally {
            clearConnectionState(clearScannedDevices = true)
            reportConnectionState(ConnectionState.Disconnected)
        }
    }

    // -------------------------------------------------------------------------
    // 3. scanAndConnect()
    // -------------------------------------------------------------------------

    /**
     * Scan for first Phoenix device and connect immediately.
     * This is the simple flow matching parent repo behavior.
     */
    suspend fun scanAndConnect(timeoutMs: Long = 30000L): Result<Unit> {
        val session = AutomaticScan()
        val reservation = reserveScan(session)
        awaitPreviousScan(reservation)
        val generation = reservation.generation
        var sawAmbiguous = false
        val activeScan = scope.launch(start = CoroutineStart.LAZY) {
            try {
                advertisements().collect { adv ->
                    advertisementLock.withLock {
                        if (automaticScan !== session || session.selection.isCompleted) return@withLock
                        val id = adv.identifier.toString()
                        if (hasRecognizedTrainerName(adv.name)) {
                            session.selectedCandidateIdentity = recordAdvertisement(id, adv)
                            session.selectedAddress = id
                            session.selection.complete(adv)
                        } else if (adv.name == null && hasRecognizedTrainerName(adv.peripheralName) &&
                            adv.uuids.any { it.toString().equals(BleConstants.NUS_SERVICE_UUID_STRING, ignoreCase = true) }
                        ) {
                            recordAdvertisement(id, adv)
                            onScannedDevicesChanged(discoveredAdvertisements.values.map {
                                ScannedDevice(it.peripheralName ?: "Trainer", it.identifier.toString(), it.rssi, candidateIdentities.getValue(it.identifier.toString()))
                            })
                        } else {
                            if (hasRecognizedTrainerName(adv.peripheralName) ||
                                adv.uuids.any { it.toString().equals(BleConstants.NUS_SERVICE_UUID_STRING, ignoreCase = true) } ||
                                matchesTrainerScanFilter(adv)
                            ) sawAmbiguous = true
                            if (removeAdvertisement(id) != null) {
                                onScannedDevicesChanged(discoveredAdvertisements.values.map {
                                    ScannedDevice(it.peripheralName ?: "Trainer", it.identifier.toString(), it.rssi, candidateIdentities.getValue(it.identifier.toString()))
                                })
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                session.selection.cancel(e)
                throw e
            } catch (e: Exception) {
                session.selection.completeExceptionally(e)
            }
        }
        if (!registerScan(reservation, activeScan)) {
            return Result.failure(IllegalStateException("Scan superseded"))
        }
        activeScan.start()
        try {
            val advertisement = try {
                withTimeoutOrNull(timeoutMs) { session.selection.await() }
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                return Result.failure(IllegalStateException("Scan cancelled"))
            }
            if (advertisement == null) {
                reportScanDisconnected(generation)
                return Result.failure(IllegalStateException(
                    if (advertisementLock.withLock { sawAmbiguous || discoveredAdvertisements.isNotEmpty() })
                        "Devices seen, trainer not identified" else "No trainer found",
                ))
            }
            activeScan.cancelAndJoin()
            val id = advertisement.identifier.toString()
            val identity = advertisementLock.withLock { candidateIdentities[id] }
            val device = ScannedDevice(advertisement.name ?: advertisement.peripheralName ?: "Trainer", id, advertisement.rssi, identity)
            val result = connectDirect(device, generation, session)
            session.result.complete(result)
            return result
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            reportScanDisconnected(generation)
            return Result.failure(e)
        } finally {
            withContext(NonCancellable) {
                activeScan.cancelAndJoin()
                advertisementLock.withLock {
                    if (scanJob === activeScan) scanJob = null
                    if (automaticScan === session) {
                        automaticScan = null
                        clearAdvertisements()
                        onScannedDevicesChanged(emptyList())
                        if (scanGeneration == generation && lastReportedState == ConnectionState.Scanning) {
                            reportConnectionState(ConnectionState.Disconnected)
                        }
                    }
                }
                session.result.complete(Result.failure(IllegalStateException("Scan ended")))
            }
        }
    }

    // -------------------------------------------------------------------------
    // 4. connect()
    // -------------------------------------------------------------------------

    // Issue #1490: the phone's Bluetooth power state, so the export shows a stack reset directly.
    private val bluetoothStateLock = reentrantLock()
    private var bluetoothStateJob: Job? = null

    @Volatile
    private var lastBluetoothState: String? = null

    /** Started on the first connect, once permission is granted: an earlier iOS central could prompt. */
    private fun watchBluetoothState() = bluetoothStateLock.withLock {
        if (bluetoothStateJob != null) return@withLock
        bluetoothStateJob = scope.launch {
            try {
                bluetoothStates().collect { state ->
                    val previous = lastBluetoothState
                    if (state == previous) return@collect
                    lastBluetoothState = state
                    val message = if (previous == null) "Bluetooth state: $state" else "Bluetooth state changed: $previous -> $state"
                    if (state == "poweredOn") {
                        logRepo.info(LogEventType.BLUETOOTH_STATE, message)
                    } else {
                        logRepo.warning(LogEventType.BLUETOOTH_STATE, message)
                    }
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                log.w { "Bluetooth state watch stopped: ${e::class.simpleName}" }
            }
        }
    }

    /**
     * Issue #1490: one export entry per physical connect attempt, saying how far Kable got.
     * No device identifiers: the preceding CONNECT_START entry names the device.
     */
    private fun logConnectAttempt(attempt: Int, trace: ConnectAttemptTrace, error: Throwable? = null, timedOut: Boolean = false) {
        val stage = trace.furthest()
        val where = when (stage) {
            null -> "before link setup started"
            ConnectAttemptTrace.Stage.CONNECTED -> "during device initialization"
            else -> "during ${stage.label}"
        }
        val outcome = when {
            timedOut -> "timed out $where"
            error != null -> "failed $where"
            else -> "connected"
        }
        val message = "Connection attempt $attempt/${BleConstants.Timing.CONNECTION_RETRY_COUNT} $outcome"
        val details = trace.describe(monotonicNowMs()) +
            (error?.let { "; error=${it::class.simpleName}" } ?: "") +
            (lastBluetoothState?.let { "; bluetooth=$it" } ?: "")
        if (timedOut || error != null) {
            logRepo.warning(LogEventType.CONNECT_ATTEMPT, message, details = details)
        } else {
            logRepo.info(LogEventType.CONNECT_ATTEMPT, message, details = details)
        }
    }

    suspend fun connect(device: ScannedDevice): Result<Unit> {
        val selection = advertisementLock.withLock {
            automaticScan?.let { session ->
                if (device.scanGeneration != null && session.selectedAddress == device.address &&
                    session.selectedCandidateIdentity == device.scanGeneration
                ) return@withLock session
            }
            if (device.scanGeneration == null || device.scanGeneration != candidateIdentities[device.address]) {
                return Result.failure(IllegalStateException("Scan selection is no longer available"))
            }
            automaticScan?.let { session ->
                val advertisement = discoveredAdvertisements[device.address]
                if (advertisement != null && !session.selection.isCompleted) {
                    session.selectedAddress = device.address
                    session.selectedCandidateIdentity = device.scanGeneration
                    session.selection.complete(advertisement)
                }
                if (session.selectedAddress == device.address) session else null
            }
        }
        if (selection != null) return selection.result.await()
        val generation = advertisementLock.withLock {
            if (automaticScan != null || device.scanGeneration == null ||
                device.scanGeneration != candidateIdentities[device.address]) null else scanGeneration
        } ?: return Result.failure(IllegalStateException("Scan selection is no longer available"))
        return connectDirect(device, generation, null)
    }

    private suspend fun connectDirect(device: ScannedDevice, generation: Long, session: AutomaticScan?): Result<Unit> {
        val requestEpoch = teardownEpoch.value
        var admitted = false
        try {
            // Keep admission separately bounded at 15s: an owner may hold the
            // mutex through several physical/ready attempts and cleanup. Waiting
            // out that full budget would leave another UI request queued for over
            // a minute, so expire it promptly and let the user retry.
            val acquired = withTimeoutOrNull(BleConstants.CONNECTION_TIMEOUT_MS) {
                connectAdmission.lock()
                // Record ownership inside the timeout: cancellation can race its
                // return after lock acquisition, and finally must still unlock.
                admitted = true
                true
            } ?: false
            if (!acquired) {
                return Result.failure(
                    IllegalStateException("Another connection attempt is in progress. Please wait and try again."),
                )
            }
            currentCoroutineContext().ensureActive()
            if (requestEpoch != teardownEpoch.value) {
                return Result.failure(IllegalStateException("Connection request superseded by explicit teardown"))
            }
            // Claim the exact generation before any cleanup can disturb an existing connection.
            val claim = advertisementLock.withLock {
                val advertisement = discoveredAdvertisements[device.address]
                if (scanGeneration != generation || automaticScan !== session || advertisement == null ||
                    device.scanGeneration == null || device.scanGeneration != candidateIdentities[device.address]) {
                    null
                } else {
                    val job = scanJob
                    scanJob = null
                    clearAdvertisements()
                    onScannedDevicesChanged(emptyList())
                    advertisement to job
                }
            } ?: return Result.failure(IllegalStateException("Scan selection is no longer available"))
            try {
                claim.second?.cancelAndJoin()
            } catch (e: CancellationException) {
                advertisementLock.withLock {
                    // The claim detached this scan. Never clear a later reservation.
                    if (scanGeneration == generation && scanJob == null && automaticScan === session) {
                        scanGeneration++
                        automaticScan = null
                        clearAdvertisements()
                        onScannedDevicesChanged(emptyList())
                        if (lastReportedState == ConnectionState.Scanning) {
                            reportConnectionState(ConnectionState.Disconnected)
                        }
                    }
                }
                throw e
            }
            val stillCurrent = advertisementLock.withLock {
                scanGeneration == generation && automaticScan === session
            }
            if (!stillCurrent) return Result.failure(IllegalStateException("Scan selection is no longer available"))
            return connectAdmitted(device, requestEpoch, claim.first, generation, session)
        } finally {
            if (admitted) connectAdmission.unlock()
        }
    }

    private suspend fun connectAdmitted(
        device: ScannedDevice,
        requestEpoch: Long,
        advertisement: Advertisement,
        generation: Long,
        session: AutomaticScan?,
    ): Result<Unit> {
        var capturedAttemptPeripheral: Peripheral? = null
        watchBluetoothState()
        return try {
            log.i { "Connecting to device: ${device.name}" }
            logRepo.info(
                LogEventType.CONNECT_START,
                "Connecting to device",
                device.name,
                device.address,
            )

            // Entry cleanup can suspend too: keep it inside owned cancellation handling.
            cleanupExistingConnection()
            currentCoroutineContext().ensureActive()
            if (requestEpoch != teardownEpoch.value) {
                return Result.failure(IllegalStateException("Connection request superseded by explicit teardown"))
            }

            // Reserve publication atomically with scan replacement after entry cleanup.
            val attemptPeripheral = advertisementLock.withLock {
                if (requestEpoch != teardownEpoch.value || scanGeneration != generation || automaticScan !== session) {
                    return Result.failure(IllegalStateException("Connection request superseded"))
                }
                isExplicitDisconnect = false
                reportConnectionState(ConnectionState.Connecting)
                connectedDeviceName = device.name
                connectedDeviceAddress = device.address
                createPeripheral(advertisement).also {
                    capturedAttemptPeripheral = it
                    peripheral = it
                    pollingEngine.lossAttempt = logRepo.firstLossDiagnostics.beginAttempt()
                }
            }
            val lossAttempt = pollingEngine.lossAttempt

            // Settlement is bounded: an old observer may still be returning from a callback.
            readyGate = CompletableDeferred()

            // The observer is independently scoped; never consume a late old-peripheral event.
            stateObserverJob = attemptPeripheral.state
                .onEach { state ->
                    val observerContext = currentCoroutineContext()
                    observerContext.ensureActive()
                    if (peripheral !== attemptPeripheral) return@onEach
                    // Check the captured collector and peripheral under the same lock as replacement
                    // publication, immediately before committing any connection-scoped effects.
                    fun ownsConnection() = observerContext[Job]?.isActive == true &&
                        peripheral === attemptPeripheral && requestEpoch == teardownEpoch.value
                    when (state) {
                        is State.Connecting -> {
                            advertisementLock.withLock {
                                if (scanGeneration == generation && automaticScan === session &&
                                    ownsConnection()
                                ) reportConnectionState(ConnectionState.Connecting)
                            }
                        }

                        is State.Connected -> advertisementLock.withLock {
                            if (!ownsConnection()) return@onEach
                            // Physical link is up; ready-up still must complete before wasReadyConnected becomes true.
                            hasPhysicalConnection = true
                            log.i { "Connection established to ${device.name}" }
                            logRepo.info(
                                LogEventType.CONNECT_SUCCESS,
                                "Device connected successfully",
                                connectedDeviceName,
                                connectedDeviceAddress,
                            )
                            // Issue #333 (v10 ready gate): do not publish Connected until MTU,
                            // services, critical notifications, and baseline polling are
                            // initialized. The UI observes Connected and immediately restores
                            // the saved LED color scheme, so publishing early injects a
                            // 34-byte write directly into the ready-up GATT sequence.
                            if (deviceReadyJob == null && !readyGate.isCompleted) {
                                // Snapshot the gate for THIS attempt: the connect retry
                                // loop reassigns [readyGate] on the caller's dispatcher,
                                // so reading the field from inside the coroutine could
                                // complete/cancel a LATER attempt's gate (PR #621 review).
                                // complete/completeExceptionally/cancel are no-ops on an
                                // already-completed deferred, so no isCompleted guards.
                                val gate = readyGate
                                lossAttempt?.connected(gate)
                                deviceReadyJob = scope.launch {
                                    try {
                                        withTimeout(BleConstants.CONNECTION_TIMEOUT_MS) {
                                            onDeviceReady(attemptPeripheral, gate, lossAttempt)
                                        }
                                        // Check exact ownership AFTER ready-up suspensions,
                                        // including a ready job that outlived bounded cleanup.
                                        requireReadyAttempt(attemptPeripheral, gate)
                                        advertisementLock.withLock {
                                            if (scanGeneration != generation || automaticScan !== session ||
                                                requestEpoch != teardownEpoch.value || peripheral !== attemptPeripheral ||
                                                readyGate !== gate || isExplicitDisconnect
                                            ) throw ConnectionRequestSupersededException()
                                            wasReadyConnected = true
                                            lossAttempt?.ready(currentTimeMillis())
                                            reportConnectionState(
                                                ConnectionState.Connected(
                                                    deviceName = device.name,
                                                    deviceAddress = device.address,
                                                    hardwareModel = HardwareDetection.detectModel(device.name),
                                                ),
                                            )
                                            if (gate.complete(Unit)) lossAttempt?.gateReady(gate)
                                        }
                                    } catch (e: TimeoutCancellationException) {
                                        val failure = BleDeviceInitializationException(
                                            "Device initialization timeout after ${BleConstants.CONNECTION_TIMEOUT_MS}ms",
                                            e,
                                        )
                                        log.e(e) { failure.message ?: "Device initialization timeout" }
                                        logRepo.error(
                                            LogEventType.ERROR,
                                            "Device initialization timeout",
                                            connectedDeviceName,
                                            connectedDeviceAddress,
                                            failure.message,
                                        )
                                        gate.completeExceptionally(failure)
                                    } catch (e: CancellationException) {
                                        val failure = if (requestEpoch != teardownEpoch.value) {
                                            ConnectionRequestSupersededException()
                                        } else {
                                            BleDeviceInitializationException("Device initialization cancelled", e)
                                        }
                                        gate.completeExceptionally(failure)
                                        throw e
                                    } catch (e: Exception) {
                                        log.e(e) { "onDeviceReady failed: ${e.message}" }
                                        logRepo.error(
                                            LogEventType.ERROR,
                                            "Device initialization failed",
                                            connectedDeviceName,
                                            connectedDeviceAddress,
                                            e.message,
                                        )
                                        gate.completeExceptionally(
                                            BleDeviceInitializationException(
                                                "Device initialization failed: ${e.message}",
                                                e,
                                            ),
                                        )
                                    }
                                }
                            }
                        }

                        is State.Disconnecting -> {
                            log.d { "Disconnecting from device" }
                            logRepo.info(
                                LogEventType.DISCONNECT,
                                "Device disconnecting",
                                connectedDeviceName,
                                connectedDeviceAddress,
                            )
                        }

                        is State.Disconnected -> {
                            if (!hasPhysicalConnection) return@onEach // Initial state before connect().
                            val deviceName = device.name
                            val deviceAddress = device.address
                            // Status carries no identifiers: a fixed label or an integer platform code.
                            val disconnectStatus = state.status?.toString()
                            logRepo.info(
                                LogEventType.DISCONNECT,
                                if (disconnectStatus != null) "Device disconnected ($disconnectStatus)" else "Device disconnected",
                                deviceName,
                                deviceAddress,
                            )
                            val shouldRequestReconnect = advertisementLock.withLock {
                                if (!ownsConnection() || !hasPhysicalConnection) return@onEach
                                if (!isExplicitDisconnect) {
                                    lossAttempt?.loss(BleLossSource.PERIPHERAL, currentTimeMillis(), disconnectStatus)
                                }
                                val reconnect = wasReadyConnected && !isExplicitDisconnect && deviceAddress.isNotEmpty()
                                // Issue #333 (v10 ready gate): fail the gate so a connect
                                // attempt waiting on ready-up surfaces the disconnect
                                // instead of timing out.
                                if (!readyGate.isCompleted) {
                                    readyGate.completeExceptionally(
                                        BleDeviceInitializationException("Device disconnected during initialization"),
                                    )
                                }
                                deviceReadyJob?.cancel()
                                deviceReadyJob = null
                                cancelObserverAndDiagnosticJobs()

                                // Stop all polling jobs and disco mode
                                pollingEngine.stopAll()
                                discoMode.shutdown()
                                clearConnectionState()
                                if (lastReportedState != ConnectionState.Scanning) {
                                    reportConnectionState(ConnectionState.Disconnected)
                                }
                                reconnect && scanGeneration == generation
                            }

                            // Request auto-reconnect ONLY if:
                            // 1. Ready-up completed (wasReadyConnected)
                            // 2. This was NOT an explicit disconnect
                            // 3. We have a valid device address
                            if (shouldRequestReconnect) {
                                log.i { "Requesting auto-reconnect to $deviceName ($deviceAddress)" }
                                scope.launch {
                                    advertisementLock.withLock {
                                        if (teardownEpoch.value == requestEpoch && scanGeneration == generation &&
                                            !isExplicitDisconnect && peripheral == null
                                        ) {
                                            onReconnectionRequested(
                                                ReconnectionRequest(
                                                    deviceName = deviceName,
                                                    deviceAddress = deviceAddress,
                                                    reason = "unexpected_disconnect",
                                                    timestamp = currentTimeMillis(),
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                .launchIn(scope)

            // Connection with retry logic and timeout protection
            var lastException: Exception? = null
            for (attempt in 1..BleConstants.Timing.CONNECTION_RETRY_COUNT) {
                val trace = ConnectAttemptTrace(monotonicNowMs())
                val traceJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    attemptPeripheral.state.collect { trace.record(it, monotonicNowMs()) }
                }
                try {
                    if (requestEpoch != teardownEpoch.value) {
                        throw ConnectionRequestSupersededException()
                    }
                    log.d { "Connection attempt $attempt of ${BleConstants.Timing.CONNECTION_RETRY_COUNT}" }
                    val retryGate = CompletableDeferred<Unit>()
                    readyGate = retryGate
                    deviceReadyJob?.cancel()
                    deviceReadyJob = null

                    // Wrap connection in timeout to prevent zombie "Connecting" state
                    withTimeout(BleConstants.CONNECTION_TIMEOUT_MS) {
                        if (requestEpoch != teardownEpoch.value) {
                            throw ConnectionRequestSupersededException()
                        }
                        lossAttempt?.invocation(retryGate)
                        attemptPeripheral.connect()
                        log.i { "Connection initiated to ${device.name}, waiting for established state..." }

                        // Wait for connection to actually establish (state becomes Connected)
                        // The state observer will emit Connected when ready
                        val connected = attemptPeripheral.state.first { it is State.Connected }
                        // Record here too: the trace collector may not have run yet.
                        trace.record(connected, monotonicNowMs())
                        log.i { "Connection established to ${device.name}" }
                    }
                    logConnectAttempt(attempt, trace)

                    // Explicit teardown can finish while Kable's physical attempt
                    // remains suspended. Recheck before waiting on a ready gate that
                    // teardown may already have invalidated.
                    advertisementLock.withLock {
                        if (requestEpoch != teardownEpoch.value || scanGeneration != generation || automaticScan !== session) {
                            throw ConnectionRequestSupersededException()
                        }
                    }

                    // Issue #333 (v10 ready gate): connect() succeeding only means the
                    // physical link is up. Wait for ready-up (MTU path, services, critical
                    // notifications, polling) before reporting success to the caller.
                    awaitBleReadyGate(readyGate) {
                        deviceReadyJob?.cancel()
                        deviceReadyJob = null
                    }
                    advertisementLock.withLock {
                        if (requestEpoch != teardownEpoch.value || scanGeneration != generation || automaticScan !== session) {
                            throw ConnectionRequestSupersededException()
                        }
                        return Result.success(Unit)
                    }
                } catch (e: ConnectionRequestSupersededException) {
                    lastException = e
                    // Let failure cleanup disconnect the captured attempt inside its
                    // existing bounded NonCancellable settlement path.
                    break
                } catch (_: TimeoutCancellationException) {
                    lastException = Exception("Connection timeout after ${BleConstants.CONNECTION_TIMEOUT_MS}ms")
                    log.w { "Connection attempt $attempt timed out after ${BleConstants.CONNECTION_TIMEOUT_MS}ms" }
                    logConnectAttempt(attempt, trace, timedOut = true)
                    if (attempt < BleConstants.Timing.CONNECTION_RETRY_COUNT) {
                        if (requestEpoch != teardownEpoch.value) {
                            lastException = ConnectionRequestSupersededException()
                            break
                        }
                        // Finding [49]: disconnect before retry — Kable Peripheral may still be
                        // in State.Connecting after a timeout; a fresh connect() on a half-open
                        // Peripheral can wedge the GATT stack. Disconnect first to reset state.
                        try { attemptPeripheral.disconnect() } catch (e: Exception) { e.rethrowIfCancellation() }
                        if (requestEpoch != teardownEpoch.value) {
                            lastException = ConnectionRequestSupersededException()
                            break
                        }
                        delay(BleConstants.Timing.CONNECTION_RETRY_DELAY_MS)
                    }
                } catch (e: BleDeviceInitializationException) {
                    // Ready-up failed with a bounded, descriptive error — retrying the
                    // physical connection would repeat the same initialization failure.
                    lastException = e
                    log.w { "Connection attempt $attempt failed during device initialization: ${e.message}" }
                    logConnectAttempt(attempt, trace, error = e)
                    break
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    lastException = e
                    log.w { "Connection attempt $attempt failed: ${e.message}" }
                    logConnectAttempt(attempt, trace, error = e)
                    if (attempt < BleConstants.Timing.CONNECTION_RETRY_COUNT) {
                        if (requestEpoch != teardownEpoch.value) {
                            lastException = ConnectionRequestSupersededException()
                            break
                        }
                        // Finding [49]: disconnect before retry to ensure Kable Peripheral
                        // is not stuck in State.Connecting before the next connect() call.
                        try { attemptPeripheral.disconnect() } catch (e2: Exception) { e2.rethrowIfCancellation() }
                        if (requestEpoch != teardownEpoch.value) {
                            lastException = ConnectionRequestSupersededException()
                            break
                        }
                        delay(BleConstants.Timing.CONNECTION_RETRY_DELAY_MS)
                    }
                } finally {
                    traceJob.cancel()
                }
            }

            // Failure cleanup, like cancellation, must finish before admission releases.
            throw lastException ?: Exception("Connection failed after ${BleConstants.Timing.CONNECTION_RETRY_COUNT} attempts")
        } catch (e: CancellationException) {
            cleanupFailedConnection(capturedAttemptPeripheral, generation)
            throw e
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            cleanupFailedConnection(capturedAttemptPeripheral, generation)
            // A cancellation arriving during NonCancellable failure cleanup still propagates.
            currentCoroutineContext().ensureActive()
            log.e { "Connection failed: ${e.message}" }
            logRepo.error(
                LogEventType.CONNECT_FAIL,
                "Failed to connect to device",
                device.name,
                device.address,
                e.message,
            )
            Result.failure(e)
        }
    }

    /** Called only by the admitted connect caller; includes job settlement in the bound. */
    private suspend fun cleanupFailedConnection(attemptPeripheral: Peripheral?, generation: Long) {
        withContext(NonCancellable) {
            try {
                withTimeoutOrNull(BleConstants.GATT_OPERATION_TIMEOUT_MS) {
                    cleanupExistingConnection(attemptPeripheral)
                }
            } finally {
                advertisementLock.withLock {
                    val currentPeripheral = peripheral
                    if (attemptPeripheral == null || currentPeripheral == null || currentPeripheral === attemptPeripheral) {
                        clearConnectionState()
                        if (scanGeneration == generation) reportConnectionState(ConnectionState.Disconnected)
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // 5. onDeviceReady()
    // -------------------------------------------------------------------------

    /**
     * Called when the device is connected and ready.
     * Requests MTU, starts observing notifications, and starts heartbeat.
     */
    private suspend fun requireReadyAttempt(p: Peripheral, gate: CompletableDeferred<Unit>) {
        currentCoroutineContext().ensureActive()
        if (peripheral !== p || readyGate !== gate || isExplicitDisconnect) {
            throw BleDeviceInitializationException("Connection torn down during initialization")
        }
    }

    private suspend fun onDeviceReady(p: Peripheral, gate: CompletableDeferred<Unit>, lossAttempt: BleFirstLossDiagnostics.Attempt?) {
        requireReadyAttempt(p, gate)
        compatibilityPathActive = isCompatibilityPath()
        val useCompatibilityPath = compatibilityPathActive

        if (useCompatibilityPath) {
            // Issue #333: small-MTU compatibility path. Android 14+ coerces the FIRST
            // app-side requestMtu() to ATT MTU 517, and at 517 the 96-byte workout
            // CONFIG write goes out as a single large ATT PDU that wedges the
            // BCM4389 controller on Pixel 6/7 (write lane stuck busy → GATT 133 →
            // disconnect). Making NO MTU request keeps the default 23-byte MTU, so
            // large writes are chunked by the ATT long-write procedure instead —
            // a path these controllers handle reliably.
            negotiatedMtu = null
            log.i { "[#333 compat] Small-MTU compatibility path active (${BleCompatibilityMode.summary()})" }
            logRepo.info(
                LogEventType.MTU_CHANGED,
                "[#333 compat] Skipping requestMtu() (small-MTU compatibility path)",
                connectedDeviceName,
                connectedDeviceAddress,
                BleCompatibilityMode.summary(),
            )
            try {
                val maxWriteLength = p.maximumWriteValueLengthForType(WriteType.WithResponse)
                log.i { "[#333 compat] WithResponse max write length: $maxWriteLength bytes" }
                logRepo.debug(
                    LogEventType.MTU_CHANGED,
                    "[#333 compat] WithResponse max write length",
                    connectedDeviceName,
                    connectedDeviceAddress,
                    "$maxWriteLength bytes",
                )
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                log.w { "[#333 compat] Could not read WithResponse max write length: ${e.message}" }
            }
        } else {
            // Request High Connection Priority (Android only - via expect/actual extension)
            // Critical for maintaining ~20Hz polling rate without lag
            p.requestHighPriority()
            requireReadyAttempt(p, gate)

            // Request MTU negotiation (Android only - iOS handles automatically)
            // CRITICAL: Without MTU negotiation, BLE uses default 23-byte MTU (20 usable)
            // Phoenix commands require up to 96 bytes for activation frames
            val mtu = p.requestMtuIfSupported(BleConstants.Timing.DESIRED_MTU)
            requireReadyAttempt(p, gate)
            if (mtu != null) {
                negotiatedMtu = mtu
                log.i { "MTU negotiated: $mtu bytes (requested: ${BleConstants.Timing.DESIRED_MTU})" }
                logRepo.info(
                    LogEventType.MTU_CHANGED,
                    "MTU negotiated: $mtu bytes",
                    connectedDeviceName,
                    connectedDeviceAddress,
                )
            } else {
                // iOS returns null (handled by OS), or Android negotiation failed
                log.i { "MTU negotiation: using system default (iOS) or failed (Android)" }
                logRepo.debug(
                    LogEventType.MTU_CHANGED,
                    "MTU using system default",
                )
            }
        }

        requireReadyAttempt(p, gate)
        // Verify services are discovered and log GATT structure
        try {
            // p.services is a StateFlow<List<DiscoveredService>?> - access .value
            val servicesList = p.services.value
            if (servicesList != null) lossAttempt?.enumerated(gate)
            if (servicesList == null) {
                log.w { "No services discovered - device may not be fully ready" }
                logRepo.warning(
                    LogEventType.SERVICE_DISCOVERED,
                    "No services found after connection",
                    connectedDeviceName,
                    connectedDeviceAddress,
                )
            } else {
                // Log detailed GATT structure with characteristic properties
                log.i { "========== GATT SERVICE DISCOVERY ==========" }
                log.i { "Found ${servicesList.size} services" }
                servicesList.forEach { service ->
                    log.i { "  SERVICE: ${service.serviceUuid}" }
                    service.characteristics.forEach { char ->
                        // Properties.toString() shows the raw property flags value
                        log.i { "    CHAR: ${char.characteristicUuid} props=${char.properties}" }
                    }
                }
                log.i { "============================================" }

                // Check specifically for NUS TX characteristic (6e400002)
                val nusService = servicesList.find {
                    it.serviceUuid.toString().lowercase().contains("6e400001")
                }
                if (nusService != null) {
                    log.i { "NUS Service found: ${nusService.serviceUuid}" }
                    val txChar = nusService.characteristics.find {
                        it.characteristicUuid.toString().lowercase().contains("6e400002")
                    }
                    if (txChar != null) {
                        log.i { "NUS TX (6e400002) found, properties: ${txChar.properties}" }
                    } else {
                        log.e { "NUS TX characteristic (6e400002) NOT FOUND in NUS service!" }
                    }
                    val rxChar = nusService.characteristics.find {
                        it.characteristicUuid.toString().lowercase().contains("6e400003")
                    }
                    if (rxChar != null) {
                        log.i { "NUS RX (6e400003) found, properties: ${rxChar.properties}" }
                    } else {
                        log.e { "NUS RX characteristic (6e400003) NOT FOUND in NUS service!" }
                    }
                } else {
                    log.w { "NUS Service (6e400001) NOT FOUND - checking all services for NUS chars..." }
                    // Search all services for the TX/RX characteristics
                    servicesList.forEach { service ->
                        service.characteristics.forEach { char ->
                            val uuid = char.characteristicUuid.toString().lowercase()
                            if (uuid.contains("6e400002") || uuid.contains("6e400003")) {
                                log.i { "Found ${char.characteristicUuid} in service ${service.serviceUuid}, props=${char.properties}" }
                            }
                        }
                    }
                }

                logRepo.info(
                    LogEventType.SERVICE_DISCOVERED,
                    "GATT services discovered",
                    connectedDeviceName,
                    connectedDeviceAddress,
                    "Services: ${servicesList.size}",
                )
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            log.e { "Failed to enumerate services: ${e.message}" }
            logRepo.warning(
                LogEventType.SERVICE_DISCOVERED,
                "Failed to access services",
                connectedDeviceName,
                connectedDeviceAddress,
                e.message,
            )
        }

        if (useCompatibilityPath) {
            // Issue #333: on the compatibility path, request high priority only after
            // service discovery — matching the tested v14 choreography, which keeps
            // the ready-up window quiet until discovery completes.
            p.requestHighPriority()
            requireReadyAttempt(p, gate)
            log.i { "[#333 compat] High connection priority requested after service discovery" }
            logRepo.debug(
                LogEventType.SERVICE_DISCOVERED,
                "[#333 compat] High priority requested after service discovery",
                connectedDeviceName,
                connectedDeviceAddress,
            )
        }

        logRepo.info(
            LogEventType.SERVICE_DISCOVERED,
            if (useCompatibilityPath) {
                "[#333 compat] Device ready, starting notifications without heartbeat"
            } else {
                "Device ready, starting notifications and heartbeat"
            },
            connectedDeviceName,
            connectedDeviceAddress,
        )

        startObservingNotifications(p, gate)
    }

    // -------------------------------------------------------------------------
    // 6. startObservingNotifications()
    // -------------------------------------------------------------------------

    private suspend fun startObservingNotifications(p: Peripheral, gate: CompletableDeferred<Unit>) {
        requireReadyAttempt(p, gate)

        logRepo.info(
            LogEventType.NOTIFICATION,
            "Enabling BLE notifications and starting polling (matching parent repo)",
            connectedDeviceName,
            connectedDeviceAddress,
        )

        // NOTE: Standard NUS RX (6e400003) does NOT exist on Phoenix devices.
        // The device uses custom characteristics for notifications instead.
        // Skipping observation of non-existent rxCharacteristic to avoid errors.
        // Command responses (if any) come through device-specific characteristics.

        // ===== CRITICAL NOTIFICATION: REPS (rep counting) =====
        // RCA (2026-06-28): Kable issues the reps CCCD (descriptor) write when this
        // flow is first collected, OUTSIDE BleOperationQueue. If it races another
        // in-flight GATT op during setup it fails with ERROR_GATT_WRITE_REQUEST_BUSY
        // and the old code tore the subscription down permanently — rep counting was
        // silently dead until a manual Bluetooth toggle. We now (1) subscribe reps
        // FIRST and alone, and (2) retry/resubscribe on transient busy so it
        // self-heals. [repsReady] is released once the reps subscription settles —
        // either the CCCD write lands OR it permanently gives up — so the gated work
        // below never waits longer than necessary.
        val repsReady = CompletableDeferred<Unit>()
        repsObserveJob?.cancel()
        repsObserveJob = scope.launch {
            observeRepsWithRetry(p) { repsReady.complete(Unit) }
        }

        // ===== Everything else waits for the reps CCCD write to land (bounded) =====
        // Deferring the firmware reads, non-critical observes, and the polling read
        // flood until reps is subscribed gives the critical CCCD write a
        // contention-free window, so it normally succeeds on the first attempt.
        // Fail-open: if reps never subscribes we still start polling after a timeout.
        // Issue #333 (v10 ready gate): this runs inline (suspend) so the app-level
        // Connected state is not published until notifications + polling are up.
        withTimeoutOrNull(BleConstants.Timing.REPS_SUBSCRIBE_READY_TIMEOUT_MS) {
            repsReady.await()
        }
        requireReadyAttempt(p, gate)

        if (!compatibilityPathActive) {
            // Firmware/version reads (best effort, diagnostic only) — own coroutine so
            // their up-to-2s timeouts never delay polling start.
            diagnosticVersionReadJob?.cancel()
            diagnosticVersionReadJob = scope.launch {
                tryReadFirmwareVersion(p)
                tryReadPhoenixVersion(p)
            }
        } else {
            // Issue #333: the compatibility path stays quiet before ready-up —
            // best-effort reads must not compete with critical notification setup.
            log.i { "[#333 compat] Skipping pre-ready diagnostic version reads" }
            logRepo.debug(
                LogEventType.NOTIFICATION,
                "[#333 compat] Skipping pre-ready diagnostic version reads",
                connectedDeviceName,
                connectedDeviceAddress,
            )
        }

        // Non-critical notifications (logging only): VERSION + MODE.
        startNonCriticalObserve(p, versionCharacteristic, "VERSION")
        startNonCriticalObserve(p, modeCharacteristic, "MODE")

        // ===== POLLING (delegated to MetricPollingEngine) =====
        discoMode.stop()
        val includeHeartbeat = !compatibilityPathActive
        if (!includeHeartbeat) {
            logRepo.info(
                LogEventType.NOTIFICATION,
                "[#333 compat] BLE ready gate complete; starting polling without heartbeat",
                connectedDeviceName,
                connectedDeviceAddress,
            )
        }
        pollingEngine.startAll(p, includeHeartbeat = includeHeartbeat)
    }

    /**
     * Observe the REPS characteristic with bounded busy-retry and automatic
     * resubscribe (CRITICAL for rep counting).
     *
     * The reps notification CCCD (descriptor) write is performed by Kable's
     * [Peripheral.observe] flow on first collection, OUTSIDE [bleQueue], so it can
     * race other in-flight GATT operations during connection setup and fail with
     * Android `ERROR_GATT_WRITE_REQUEST_BUSY` ("WriteRequestBusy"). The previous
     * implementation caught that error once and let the flow complete, leaving reps
     * permanently unsubscribed for the whole session. This retries the subscription
     * (mirroring [BleOperationQueue.write]'s busy-retry) so a transient collision
     * self-heals instead of requiring the user to toggle Bluetooth.
     *
     * @param p the peripheral to observe; the loop exits if it is replaced/disconnected
     * @param onSettled invoked exactly once when the subscription settles — either the
     *   CCCD write succeeds OR retries are permanently exhausted. Lets the caller
     *   release work gated on the subscription without waiting for a timeout.
     */
    private suspend fun observeRepsWithRetry(p: Peripheral, onSettled: () -> Unit) {
        var attempt = 0
        while (peripheral === p) {
            try {
                log.i { "Starting REPS characteristic notifications (attempt ${attempt + 1})" }
                p.observe(repsCharacteristic) {
                    // onSubscription: CCCD write landed — reps notifications are live.
                    attempt = 0
                    onSettled()
                    log.i { "REPS notifications enabled" }
                }
                    .collect { data ->
                        log.d { "REPS notification received: ${data.size} bytes" }
                        onRepEventFromCharacteristic(data)
                    }
                // Flow completed without error — only happens on cancel/disconnect.
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Connection gone? Stop — a fresh connect() will resubscribe.
                if (peripheral !== p) {
                    log.d { "Reps observe stopped: peripheral replaced/disconnected" }
                    return
                }
                attempt++
                val transient = isTransientObservationError(e)
                log.e { "Reps observation error (attempt $attempt, transient=$transient): ${e.message}" }
                if (!transient || attempt >= BleConstants.Timing.REPS_SUBSCRIBE_MAX_ATTEMPTS) {
                    log.e { "Reps subscription failed permanently after $attempt attempt(s) — rep counting unavailable" }
                    logRepo.error(
                        LogEventType.ERROR,
                        "Rep counting unavailable — reconnect required",
                        connectedDeviceName,
                        connectedDeviceAddress,
                        "${e.message} (after $attempt attempt(s), transient=$transient)",
                    )
                    // Release the gate now so polling does not wait out the full
                    // REPS_SUBSCRIBE_READY_TIMEOUT_MS — there is nothing left to wait for.
                    onSettled()
                    return
                }
                logRepo.warning(
                    LogEventType.NOTIFICATION,
                    "Reps notification busy — retrying",
                    connectedDeviceName,
                    connectedDeviceAddress,
                    "${e.message} (attempt $attempt/${BleConstants.Timing.REPS_SUBSCRIBE_MAX_ATTEMPTS})",
                )
                delay(repsBackoffMs(attempt))
            }
        }
    }

    /**
     * Observe a non-critical (logging-only) notification characteristic. Failures
     * are logged at warn and never affect the connection — unlike reps, these are
     * not retried because no app behavior depends on them.
     */
    private fun startNonCriticalObserve(p: Peripheral, characteristic: Characteristic, label: String) {
        val job = scope.launch {
            try {
                log.d { "Starting $label characteristic notifications" }
                p.observe(characteristic)
                    .catch { e ->
                        e.rethrowIfCancellation()
                        log.w { "$label observation error (non-fatal): ${e.message}" }
                    }
                    .collect { data ->
                        log.d { "$label notification: ${data.size} bytes" }
                    }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                log.d { "$label notifications not available (expected): ${e.message}" }
            }
        }
        trackNonCriticalObserveJob(job)
    }

    /**
     * Exponential backoff (ms) for reps resubscribe attempts: 100, 200, 400, 800,
     * capped at [BleConstants.Timing.REPS_SUBSCRIBE_BACKOFF_MAX_MS].
     */
    internal fun repsBackoffMs(attempt: Int): Long =
        // coerceIn(0, 30) guards the shift amount: a stray large attempt can never
        // wrap the Long shift (Kotlin shifts mod 64); 30 bits is far beyond the cap.
        (BleConstants.Timing.REPS_SUBSCRIBE_BACKOFF_BASE_MS shl (attempt - 1).coerceIn(0, 30))
            .coerceAtMost(BleConstants.Timing.REPS_SUBSCRIBE_BACKOFF_MAX_MS)

    /**
     * Classify an observation/CCCD-write failure as transient (worth retrying).
     *
     * Defaults to transient so busy-variant messages we have not catalogued (the
     * exact failure mode behind the original bug) are still retried; only clear
     * disconnect/cancel signals are treated as permanent. Retries are bounded by
     * [BleConstants.Timing.REPS_SUBSCRIBE_MAX_ATTEMPTS], so an over-classification
     * costs at most a few short backoffs.
     */
    internal fun isTransientObservationError(e: Throwable): Boolean {
        val msg = e.message?.lowercase() ?: return true
        val permanentMarkers = listOf("not connected", "disconnected", "cancel")
        return permanentMarkers.none { msg.contains(it) }
    }

    // -------------------------------------------------------------------------
    // 7. tryReadFirmwareVersion()
    // -------------------------------------------------------------------------

    /**
     * Try to read firmware version from Device Information Service (DIS).
     * This is purely diagnostic - failures are logged but don't affect connection.
     */
    private suspend fun tryReadFirmwareVersion(p: Peripheral) {
        try {
            val data = withTimeoutOrNull(2000L) {
                bleQueue.read { p.read(firmwareRevisionCharacteristic) }
            }
            if (data != null && data.isNotEmpty()) {
                detectedFirmwareVersion = data.decodeToString().trim()
                log.i { "FIRMWARE VERSION: $detectedFirmwareVersion" }
                logRepo.info(
                    LogEventType.CONNECT_SUCCESS,
                    "Firmware version detected: $detectedFirmwareVersion",
                    connectedDeviceName,
                    connectedDeviceAddress,
                )
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            log.d { "Device Information Service not available (expected): ${e.message}" }
        }
    }

    // -------------------------------------------------------------------------
    // 8. tryReadPhoenixVersion()
    // -------------------------------------------------------------------------

    /**
     * Try to read proprietary Phoenix VERSION characteristic.
     * Contains hardware/firmware info in a proprietary format.
     */
    private suspend fun tryReadPhoenixVersion(p: Peripheral) {
        try {
            val data = withTimeoutOrNull(2000L) {
                bleQueue.read { p.read(versionCharacteristic) }
            }
            if (data != null && data.isNotEmpty()) {
                val hexString = data.joinToString(" ") { it.toHexString() }
                log.i { "Phoenix VERSION characteristic: ${data.size} bytes - $hexString" }
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            log.d { "Phoenix VERSION characteristic not readable (expected): ${e.message}" }
        }
    }

    // -------------------------------------------------------------------------
    // 9. disconnect()
    // -------------------------------------------------------------------------

    suspend fun disconnect() {
        log.i { "Disconnecting (explicit)" }
        // Revoke ownership atomically with reconnect publication.
        val disconnectingPeripheral = advertisementLock.withLock {
            teardownEpoch.incrementAndGet()
            isExplicitDisconnect = true
            pollingEngine.lossAttempt?.end()
            peripheral
        }

        // Issue #333: stop an in-flight ready-up so it cannot publish Connected
        // after this explicit teardown reports Disconnected.
        readyGate.completeExceptionally(ConnectionRequestSupersededException())
        deviceReadyJob?.cancel()
        deviceReadyJob = null
        cancelObserverAndDiagnosticJobs()

        // Cancel all polling jobs and disco mode
        pollingEngine.stopAll()
        discoMode.shutdown()

        var scanGenerationAtTeardown: Long? = null
        try {
            scanGenerationAtTeardown = cancelActiveScanJob(reportStopped = true)
        } finally {
            withContext(NonCancellable) {
                try {
                    withTimeoutOrNull(BleConstants.GATT_OPERATION_TIMEOUT_MS) { disconnectingPeripheral?.disconnect() }
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    log.e { "Disconnect error: ${e.message}" }
                } finally {
                    advertisementLock.withLock {
                        if (peripheral === disconnectingPeripheral) clearConnectionState()
                        if (scanGeneration == scanGenerationAtTeardown && peripheral == null) {
                            reportConnectionState(ConnectionState.Disconnected)
                        }
                    }
                }
            }
        }
    }

    /**
     * Handle an unexpected connection loss detected by polling (e.g. POLL-03 monitor timeout/error cap).
     * Emits [onReconnectionRequested] once (without setting [isExplicitDisconnect]) and shuts down
     * polling/observers/discoMode before disconnecting the peripheral so [State.Disconnected] does not double-emit.
     */
    /** Fixed labels only; Kable's Connected carries a scope and must not be stringified. */
    private fun linkStateLabel(state: State): String = when (state) {
        is State.Connecting -> "connecting"
        is State.Connected -> "connected"
        State.Disconnecting -> "disconnecting"
        is State.Disconnected -> "disconnected" + (state.status?.let { "($it)" } ?: "")
    }

    private data class LossContext(val name: String, val address: String, val ready: Boolean, val epoch: Long, val scanGeneration: Long)

    suspend fun handleUnexpectedConnectionLost(p: Peripheral, attempt: Any?, generation: Any, reason: String = "monitor_polling_timeout") {
        val notice = attempt as? PollingLossNotice ?: return
        val loss = advertisementLock.withLock {
            pollingEngine.withMonitorOwnership(generation) {
                if (peripheral !== p || pollingEngine.lossAttempt !== notice.attempt) return@withMonitorOwnership null
                val deviceName = connectedDeviceName
                val deviceAddress = connectedDeviceAddress
                val hadReadyConnection = wasReadyConnected
                val hadPhysical = hasPhysicalConnection
                if ((!hadReadyConnection && !hadPhysical) || isExplicitDisconnect) return@withMonitorOwnership null
                notice.snapshot?.let { notice.attempt?.accept(it, linkStateLabel(p.state.value)) }
                val lossEpoch = teardownEpoch.value

                log.w { "Unexpected connection lost ($reason) for $deviceName ($deviceAddress)" }
                logRepo.warning(
                    LogEventType.DISCONNECT,
                    "Unexpected connection lost: $reason",
                    deviceName,
                    deviceAddress,
                )

                if (!readyGate.isCompleted) {
                    readyGate.completeExceptionally(
                        BleDeviceInitializationException("Connection lost: $reason"),
                    )
                }
                deviceReadyJob?.cancel()
                deviceReadyJob = null
                cancelObserverAndDiagnosticJobs()
                pollingEngine.stopAll()
                discoMode.shutdown()

                clearConnectionState()
                reportConnectionState(ConnectionState.Disconnected)
                LossContext(deviceName, deviceAddress, hadReadyConnection, lossEpoch, scanGeneration)
            } ?: return
        }

        try {
            p.disconnect()
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            log.w { "Unexpected connection-lost disconnect error (non-fatal): ${e.message}" }
        }

        advertisementLock.withLock {
            if (loss.ready && loss.address.isNotEmpty() && teardownEpoch.value == loss.epoch &&
                !isExplicitDisconnect && peripheral == null && scanGeneration == loss.scanGeneration
            ) {
                onReconnectionRequested(
                    ReconnectionRequest(
                        deviceName = loss.name,
                        deviceAddress = loss.address,
                        reason = reason,
                        timestamp = currentTimeMillis(),
                    ),
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // 10. cancelConnection()
    // -------------------------------------------------------------------------

    suspend fun cancelConnection() {
        log.i { "Cancelling in-progress connection" }
        val disconnectingPeripheral = advertisementLock.withLock {
            teardownEpoch.incrementAndGet()
            isExplicitDisconnect = true
            pollingEngine.lossAttempt?.end()
            peripheral
        }
        // Issue #333: stop an in-flight ready-up so it cannot publish Connected
        // after this cancellation reports Disconnected.
        readyGate.completeExceptionally(ConnectionRequestSupersededException())
        deviceReadyJob?.cancel()
        deviceReadyJob = null
        cancelObserverAndDiagnosticJobs()
        pollingEngine.stopAll()
        discoMode.shutdown()
        var scanGenerationAtTeardown: Long? = null
        try {
            scanGenerationAtTeardown = cancelActiveScanJob(reportStopped = true)
        } finally {
            withContext(NonCancellable) {
                try {
                    withTimeoutOrNull(BleConstants.GATT_OPERATION_TIMEOUT_MS) { disconnectingPeripheral?.disconnect() }
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    log.e { "Cancel connection error: ${e.message}" }
                } finally {
                    advertisementLock.withLock {
                        if (peripheral === disconnectingPeripheral) clearConnectionState()
                        if (scanGeneration == scanGenerationAtTeardown && peripheral == null) {
                            reportConnectionState(ConnectionState.Disconnected)
                        }
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // 11. cleanupExistingConnection()
    // -------------------------------------------------------------------------

    /**
     * Clean up any existing connection before creating a new one.
     * Matches parent repo behavior to prevent "dangling GATT connections"
     * which cause issues on Android 16/Pixel 7.
     *
     * This is idempotent - safe to call even if no connection exists.
     */
    private suspend fun cleanupExistingConnection(attemptPeripheral: Peripheral? = null) {
        val currentPeripheral = peripheral
        if (attemptPeripheral != null && currentPeripheral != null && currentPeripheral !== attemptPeripheral) {
            // Admission normally prevents this, but exact-attempt failure cleanup must
            // never disconnect or clear a newer Peripheral if ownership changed.
            try {
                attemptPeripheral.disconnect()
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                log.w { "Cleanup disconnect error (non-fatal): ${e.message}" }
            }
            return
        }
        val existingPeripheral = attemptPeripheral ?: currentPeripheral
        val (observer, ready) = advertisementLock.withLock {
            val jobs = stateObserverJob to deviceReadyJob
            // Revoke both jobs before releasing the observer's ownership lock or suspending.
            readyGate = CompletableDeferred()
            stateObserverJob = null
            deviceReadyJob = null
            jobs.first?.cancel()
            jobs.second?.cancel()
            jobs
        }
        cancelObserverAndDiagnosticJobs()
        pollingEngine.stopAll()
        discoMode.shutdown()

        if (existingPeripheral != null) {
            log.d { "Cleaning up existing connection before new connection attempt" }
            logRepo.info(
                LogEventType.DISCONNECT,
                "Cleaning up existing connection (pre-connect)",
                connectedDeviceName,
                connectedDeviceAddress,
            )

            // Interrupt radio work before waiting for independent jobs to settle.
            try {
                isExplicitDisconnect = true
                existingPeripheral.disconnect()
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                log.w { "Cleanup disconnect error (non-fatal): ${e.message}" }
            }
        }

        // Only admitted connect callers reach this helper, never either joined job.
        // The cancellation/failure caller wraps ALL cleanup in the same 5s bound.
        withTimeoutOrNull(BleConstants.GATT_OPERATION_TIMEOUT_MS) {
            observer?.join()
            ready?.join()
        }
        if (peripheral === existingPeripheral) peripheral = null
        // The state observer was cancelled above, so the State.Disconnected
        // handler that normally resets this flag never runs. Left true, the
        // NEXT connect's observer would treat the new peripheral's initial
        // Disconnected emission as a real drop and tear the attempt down
        // before connect() is even called (PR #622 review).
        hasPhysicalConnection = false
        wasReadyConnected = false
        // Connection-scoped snapshot — don't leak the previous connection's
        // choreography into the next one (PR #621 review). onDeviceReady()
        // re-resolves it for the new connection.
        compatibilityPathActive = false
        // Note: Don't update _connectionState here - we're about to connect
        // and the Connecting state will be set by the caller
    }

    // -------------------------------------------------------------------------
    // 12. sendWorkoutCommand()
    // -------------------------------------------------------------------------

    suspend fun sendWorkoutCommand(command: ByteArray): Result<Unit> {
        val p = peripheral
        if (p == null) {
            log.w { "Not connected - cannot send command" }
            logRepo.warning(
                LogEventType.ERROR,
                "Cannot send command - not connected",
            )
            return Result.failure(IllegalStateException("Not connected"))
        }

        val maxWeightPerCableKg = CommandLimits.maxWeightPerCableKg(
            HardwareDetection.detectModel(connectedDeviceName),
        )
        WorkoutCommandValidator.validateFrame(command, maxWeightPerCableKg).onFailure { error ->
            log.e { "Rejected unvalidated BLE command: ${error.message}" }
            logRepo.error(
                LogEventType.ERROR,
                "Rejected invalid workout command",
                connectedDeviceName,
                connectedDeviceAddress,
                error.message,
            )
            return Result.failure(error)
        }

        val commandDetails = commandSummary(command)
        val commandHex = command.joinToString(" ") { it.toHexString() }
        log.d { "Sending $commandDetails to NUS TX" }
        log.d { "Command hex: $commandHex" }

        // Issue #222: Log queue state before acquiring for debugging
        log.d { "BLE queue locked: ${bleQueue.isLocked}, acquiring..." }

        val isEchoConfig = command.size == 32 && command[0] == 0x4E.toByte()
        val isProgramConfig = command.size == 96 && command[0] == 0x04.toByte()
        // Per-connection snapshot, NOT the live setting — see [compatibilityPathActive].
        val useCompatibilityPath = compatibilityPathActive

        if (useCompatibilityPath && isProgramConfig) {
            val maxWriteLength = try {
                p.maximumWriteValueLengthForType(WriteType.WithResponse).toString()
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                "unavailable (${e.message})"
            }
            log.i { "[#333 compat] CONFIG write starting: $commandDetails, maxWriteLength=$maxWriteLength" }
            logRepo.debug(
                LogEventType.CHARACTERISTIC_WRITE,
                "[#333 compat] CONFIG write starting",
                connectedDeviceName,
                connectedDeviceAddress,
                "$commandDetails; writeType=WithResponse; maxWriteLength=$maxWriteLength",
            )
        }

        val attemptStart = currentTimeMillis()
        var result = bleQueue.write(p, txCharacteristic, command, WriteType.WithResponse)

        // Issue #333: on the compatibility path the CONFIG long-write can fail
        // transiently at initiation ("Write failed: Unknown" = legacy
        // writeCharacteristic() returned false, GATT momentarily busy) WITHOUT
        // dropping the connection — observed on Pixel 6 Pro in v14 testing. A
        // short, bounded retry recovers it; the old wedged-lane failure mode
        // (GATT 133 + disconnect) is gone at small MTU, so retrying is safe.
        if (useCompatibilityPath && isProgramConfig) {
            var retriesLeft = CONFIG_WRITE_RETRY_COUNT
            while (result.isFailure && retriesLeft > 0 && peripheral === p) {
                val attempt = CONFIG_WRITE_RETRY_COUNT - retriesLeft + 1
                log.w {
                    "[#333 compat] CONFIG write failed (${result.exceptionOrNull()?.message}); " +
                        "retry $attempt of $CONFIG_WRITE_RETRY_COUNT in ${CONFIG_WRITE_RETRY_DELAY_MS}ms"
                }
                logRepo.warning(
                    LogEventType.CHARACTERISTIC_WRITE,
                    "[#333 compat] CONFIG write retry $attempt of $CONFIG_WRITE_RETRY_COUNT",
                    connectedDeviceName,
                    connectedDeviceAddress,
                    result.exceptionOrNull()?.message,
                )
                delay(CONFIG_WRITE_RETRY_DELAY_MS)
                result = bleQueue.write(p, txCharacteristic, command, WriteType.WithResponse)
                retriesLeft--
            }
        }

        if (result.isSuccess) {
            val elapsedMs = currentTimeMillis() - attemptStart
            log.d { "TX write ok: $commandDetails, type=WithResponse, elapsed=${elapsedMs}ms" }
            log.i { "Command sent via NUS TX: $commandDetails" }
            if (useCompatibilityPath && isProgramConfig) {
                log.i { "[#333 compat] CONFIG write succeeded, elapsed=${elapsedMs}ms" }
                logRepo.info(
                    LogEventType.COMMAND_SENT,
                    "[#333 compat] CONFIG write succeeded",
                    connectedDeviceName,
                    connectedDeviceAddress,
                    "$commandDetails; writeType=WithResponse; elapsed=${elapsedMs}ms",
                )
            }

            // Issue #222 v16 (optional): One-shot diagnostic read after CONFIG to catch early faults.
            // Issue #333: skipped on the compatibility path — post-CONFIG traffic stays quiet
            // so nothing races the pending long-write completion on BCM4389.
            if ((isEchoConfig || isProgramConfig) && !useCompatibilityPath) {
                val delayMs = if (isProgramConfig) 350L else 200L
                val attemptPeripheral = p
                postConfigDiagnosticJob?.cancel()
                postConfigDiagnosticJob = scope.launch {
                    delay(delayMs)
                    if (peripheral !== attemptPeripheral || isExplicitDisconnect) return@launch
                    try {
                        val data = withTimeoutOrNull(500L) {
                            bleQueue.read { attemptPeripheral.read(diagnosticCharacteristic) }
                        }
                        if (peripheral !== attemptPeripheral || isExplicitDisconnect) return@launch
                        if (data != null) {
                            log.d { "Post-CONFIG diagnostic read (${data.size} bytes)" }
                            parseDiagnosticData(data)
                        } else {
                            log.d { "Post-CONFIG diagnostic read timed out" }
                        }
                    } catch (e: Exception) {
                        e.rethrowIfCancellation()
                        log.w { "Post-CONFIG diagnostic read failed: ${e.message}" }
                    }
                }
            } else if (useCompatibilityPath && isProgramConfig) {
                log.i { "[#333 compat] Skipping post-CONFIG diagnostic read" }
                logRepo.debug(
                    LogEventType.CHARACTERISTIC_READ,
                    "[#333 compat] Skipped post-CONFIG diagnostic read",
                    connectedDeviceName,
                    connectedDeviceAddress,
                )
            }

            logRepo.debug(
                LogEventType.COMMAND_SENT,
                if (useCompatibilityPath && isProgramConfig) {
                    "Command sent (NUS TX, small-MTU compatibility path)"
                } else {
                    "Command sent (NUS TX)"
                },
                connectedDeviceName,
                connectedDeviceAddress,
                commandDetails,
            )
            return Result.success(Unit)
        } else {
            val ex = result.exceptionOrNull()
            log.e { "Failed to send $commandDetails after retries: ${ex?.message}" }
            if (useCompatibilityPath && isProgramConfig) {
                logRepo.error(
                    LogEventType.ERROR,
                    "[#333 compat] CONFIG write failed after retries",
                    connectedDeviceName,
                    connectedDeviceAddress,
                    "$commandDetails; error=${ex?.message}",
                )
            }
            logRepo.error(
                LogEventType.ERROR,
                "Failed to send command",
                connectedDeviceName,
                connectedDeviceAddress,
                "$commandDetails; error=${ex?.message}",
            )
            return Result.failure(ex ?: IllegalStateException("Unknown error"))
        }
    }

    /**
     * Issue #333: human-readable command summary for connection logs — size,
     * opcode, little-endian command id, first 8 bytes, and (for 96-byte CONFIG
     * packets) the eccentric-up ramp and force-config fields that matter when
     * debugging workout start.
     */
    private fun commandSummary(command: ByteArray): String {
        val opcode = command.firstOrNull()?.toInt()?.and(0xFF)
        val opcodeText = opcode?.let { "0x${it.toString(16).padStart(2, '0').uppercase()}" } ?: "n/a"
        val commandIdText = if (command.size >= 4) {
            ", commandIdLE=${getInt32LE(command, 0)}"
        } else {
            ""
        }
        val preview = command.take(8).joinToString(" ") { it.toHexString() }
        val configDetails = activationConfigSummary(command)
        return "Size: ${command.size} bytes, opcode=$opcodeText$commandIdText, first8=$preview$configDetails"
    }

    /**
     * Debug-only decode of a 96-byte activation frame. The eccentric-up ramp
     * written by [com.devil.phoenixproject.util.BlePacketFactory] is int16 min
     * at 0x48, int16 max at 0x4A, and a float ramp at 0x4C. Reading 0x48 as a
     * float consumes the max and prints neither velocity. Force-config floats
     * still start at 0x50.
     */
    internal fun activationConfigSummary(command: ByteArray): String {
        if (command.size < 96 || command[0] != 0x04.toByte()) {
            return ""
        }
        return ", eccUpMinMmS[0x48]=${getInt16LE(command, BleConstants.ActivationPacket.OFFSET_ECC_UP_MIN_MMS)}" +
            ", eccUpMaxMmS[0x4A]=${getInt16LE(command, BleConstants.ActivationPacket.OFFSET_ECC_UP_MAX_MMS)}" +
            ", eccUpRamp[0x4C]=${getFloatLE(command, BleConstants.ActivationPacket.OFFSET_ECC_UP_RAMP)}" +
            ", forceMin[0x50]=${getFloatLE(command, 0x50)}" +
            ", forceMax[0x54]=${getFloatLE(command, 0x54)}" +
            ", softMax[0x58]=${getFloatLE(command, 0x58)}" +
            ", increment[0x5C]=${getFloatLE(command, 0x5C)}"
    }

    // -------------------------------------------------------------------------
    // 14. parseDiagnosticData()
    // -------------------------------------------------------------------------

    /**
     * Parse diagnostic data from DIAGNOSTIC/PROPERTY characteristic.
     * Contains fault codes and temperature readings.
     *
     * Simplified version per [11-02] decision: no fault-change tracking.
     */
    internal fun parseDiagnosticData(bytes: ByteArray) {
        try {
            val packet = parseDiagnosticPacket(bytes) ?: return
            val timestampedPacket = packet.copy(receivedAtMillis = currentTimeMillis())
            onDiagnosticData(timestampedPacket)
            log.i { "DIAGNOSTIC: faults=${timestampedPacket.faultWords} temps=${timestampedPacket.temperatures}" }
            if (timestampedPacket.hasFaults) {
                log.w { "DIAGNOSTIC FAULTS DETECTED: ${timestampedPacket.faultWords}" }
            }
        } catch (e: Exception) {
            log.e { "Failed to parse diagnostic data: ${e.message}" }
        }
    }

    // -------------------------------------------------------------------------
    // Private utility
    // -------------------------------------------------------------------------

    /**
     * Get current time in milliseconds (KMP-compatible).
     */
    private fun currentTimeMillis(): Long = Clock.System.now().toEpochMilliseconds()
}
