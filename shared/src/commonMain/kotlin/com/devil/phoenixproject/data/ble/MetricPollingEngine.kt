package com.devil.phoenixproject.data.ble

import co.touchlab.kermit.Logger
import com.devil.phoenixproject.domain.model.HeuristicStatistics
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.domain.model.elapsedRealtimeMillis
import com.devil.phoenixproject.util.BleConstants
import com.devil.phoenixproject.util.DeviceInfo
import com.devil.phoenixproject.util.rethrowIfCancellation
import com.juul.kable.Peripheral
import kotlin.concurrent.Volatile
import com.juul.kable.WriteType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Manages the 4 BLE polling loops and their lifecycle for MetricPollingEngine extraction (Phase 11).
 *
 * Polling loops:
 * - Monitor: no fixed delay on success; BLE response time rate-limits (~10-20ms)
 * - Diagnostic: 2Hz (500ms interval) for keep-alive and fault detection
 * - Heuristic: 4Hz (250ms interval) for force telemetry
 * - Heartbeat: 0.5Hz (2000ms interval) for connection keep-alive
 *
 * Each loop has an independent Job. [restartAll] always restarts monitor polling and
 * restarts diagnostic, heuristic, and heartbeat only when they are not already active.
 * [stopAll] cancels every loop.
 *
 * Timeout disconnect (POLL-03): After [BleConstants.Timing.MAX_CONSECUTIVE_TIMEOUTS] consecutive
 * monitor read failures (timeouts or errors) that also span at least
 * [BleConstants.Timing.MONITOR_LOSS_WINDOW_MS] without a successful read (issue #1490),
 * [onConnectionLost] is invoked to trigger a full disconnect.
 */
internal data class PollingLossNotice(
    val attempt: BleFirstLossDiagnostics.Attempt?,
    val snapshot: BleFirstLossDiagnostics.PendingLoss?,
)

class MetricPollingEngine(
    private val scope: CoroutineScope,
    private val bleQueue: BleOperationQueue,
    private val monitorProcessor: MonitorDataProcessor,
    private val handleDetector: HandleStateDetector,
    private val onMetricEmit: (WorkoutMetric) -> Boolean,
    private val onHeuristicData: (HeuristicStatistics) -> Unit,
    private val onConnectionLost: suspend (Peripheral, Any?, Any) -> Unit,
    private val onDiagnosticData: (DiagnosticPacket) -> Unit = {},
    private val isDebugBuild: () -> Boolean = { DeviceInfo.isDebugBuild },
    /** Monotonic milliseconds for the polling-loss window (issue #1490). */
    private val monotonicNowMs: () -> Long = ::elapsedRealtimeMillis,
) {
    private val log = Logger.withTag("MetricPollingEngine")
    internal val powerMonitor = PowerMonitorAcquisition()
    private val monitorOwnershipLock = reentrantLock()
    private var monitorGeneration: Any? = null

    internal fun <T> withMonitorOwnership(generation: Any, block: () -> T): T? =
        monitorOwnershipLock.withLock {
            if (monitorGeneration !== generation) null else block()
        }

    private var currentLossAttempt: BleFirstLossDiagnostics.Attempt? = null
    internal var lossAttempt: BleFirstLossDiagnostics.Attempt?
        get() = monitorOwnershipLock.withLock { currentLossAttempt }
        set(value) = monitorOwnershipLock.withLock { currentLossAttempt = value; bleQueue.attempt = value }

    // Characteristic references from BleConstants
    private val txCharacteristic = BleConstants.txCharacteristic
    private val monitorCharacteristic = BleConstants.monitorCharacteristic
    private val diagnosticCharacteristic = BleConstants.diagnosticCharacteristic
    private val heuristicCharacteristic = BleConstants.heuristicCharacteristic

    // Job references — each loop is started and cancelled independently.
    private var monitorPollingJob: Job? = null
    private var diagnosticPollingJob: Job? = null
    private var heuristicPollingJob: Job? = null
    private var heartbeatJob: Job? = null

    // Serialize auxiliary admission before the shared read gate so diagnostic and heuristic
    // polls cannot both queue ahead of a waiting monitor. Both gates are held only for a read,
    // never during the interval delay; the monitor can take its turn between auxiliary reads.
    private val pollingReadGate = Mutex()
    private val auxiliaryReadMutex = Mutex()

    // Monitor polling mutex — prevents concurrent monitor loops
    private val monitorPollingMutex = Mutex()

    // Diagnostic state
    internal var diagnosticPollCount: Long = 0
        private set
    internal var lastDiagnosticFaults: List<Int>? = null
        private set

    // Timeout tracking for POLL-03
    private var consecutiveTimeouts = 0

    /** Polling loop type for test job state inspection. */
    enum class PollingType { MONITOR, DIAGNOSTIC, HEURISTIC, HEARTBEAT }

    /** Test helper: check if a specific polling job is active. */
    internal fun isJobActive(type: PollingType): Boolean = when (type) {
        PollingType.MONITOR -> monitorPollingJob?.isActive == true
        PollingType.DIAGNOSTIC -> diagnosticPollingJob?.isActive == true
        PollingType.HEURISTIC -> heuristicPollingJob?.isActive == true
        PollingType.HEARTBEAT -> heartbeatJob?.isActive == true
    }

    // ===== Public API =====

    /**
     * Issues #333 and #1490: heartbeat inclusion decided once per connection by
     * [startAll] (from platform and compatibility mode). Restart
     * paths consult this instead of the live setting so a mid-connection
     * settings change cannot resurrect (or kill) the heartbeat until the next
     * connection.
     */
    @Volatile
    private var includeHeartbeatForSession = true

    /**
     * Start all polling loops. Called from startObservingNotifications().
     *
     * Issue #333: on the small-MTU compatibility path the GATT heartbeat is
     * suppressed — BLE link-layer keepalive happens at the connection interval,
     * and the firmware does not require a GATT-level heartbeat.
     */
    fun startAll(peripheral: Peripheral, includeHeartbeat: Boolean = true) {
        log.i { "Starting polling loops (includeHeartbeat=$includeHeartbeat)" }
        includeHeartbeatForSession = includeHeartbeat
        startMonitorPolling(peripheral)
        startDiagnosticPolling(peripheral)
        startHeuristicPolling(peripheral)
        if (includeHeartbeat) {
            startHeartbeat(peripheral)
        } else {
            cancelHeartbeat()
            log.i { "Heartbeat loop disabled; skipping TX read and no-op write" }
        }
    }


    /**
     * Start monitor polling loop for real-time position/load data.
     *
     * Monitor characteristic MUST be polled (not notified). Uses Mutex to prevent
     * concurrent monitor loops. NO fixed delay on success — BLE response time
     * naturally rate-limits (~10-20ms).
     *
     * @param forAutoStart If true, enables handle detection for Just Lift auto-start.
     */
    fun startMonitorPolling(peripheral: Peripheral, forAutoStart: Boolean = false) {
        val generation = Any()
        val startDisableEpoch = if (forAutoStart) handleDetector.currentDisableEpoch() else 0L

        val (previous, job) = monitorOwnershipLock.withLock {
            val attempt = lossAttempt
            attempt?.discardPending()
            val previous = monitorPollingJob
            monitorGeneration = generation
            attempt?.monitor(generation)
            attempt?.resetStreak()
            // Issue #1392: each polling generation journals its reads under a new epoch. Opening
            // it closes the previous one, so the outgoing loop's late reads are never recorded.
            val epoch = powerMonitor.begin()
            val job = scope.launch(start = CoroutineStart.LAZY) {
            // Mutex ensures only one polling loop runs at a time.
            // Do NOT add `if (mutex.isLocked) return` — causes race condition (pitfall #4).
            monitorPollingMutex.withLock {
                // Reset monitor processing state for new session inside the mutex so
                // an outgoing polling iteration cannot race resetForNewSession() or enable().
                val previousCount = monitorProcessor.notificationCount
                monitorProcessor.resetForNewSession()
                log.i { "Monitor processor reset (previous session: $previousCount notifications)" }

                if (forAutoStart && handleDetector.enableIfUnchanged(autoStart = true, expectedDisableEpoch = startDisableEpoch)) {
                    log.i {
                        "Monitor polling for AUTO-START - waiting for handles at rest (pos < ${BleConstants.Thresholds.HANDLE_REST_THRESHOLD}mm), vel threshold=${BleConstants.Thresholds.AUTO_START_VELOCITY_THRESHOLD}mm/s"
                    }
                }

                var failCount = 0
                var successCount = 0L
                // Issue #1490: the loss window runs from the last successful read; the start
                // of this generation counts as one, so a failing first read still gets it.
                var lastSuccessAtMs = monotonicNowMs()
                val tickOrder = MonitorTickOrder()

                consecutiveTimeouts = 0
                log.i {
                    "Starting SEQUENTIAL monitor polling (timeout=${BleConstants.Timing.HEARTBEAT_READ_TIMEOUT_MS}ms, forAutoStart=$forAutoStart)"
                }

                // Auto-start packet capture in debug builds for hardware validation
                if (isDebugBuild() && !BlePacketCapture.isCapturing) {
                    BlePacketCapture.startCapture(desc = "auto-capture on monitor poll start")
                    log.i { "BlePacketCapture auto-started (debug build). Use adb logcat | grep CAPTURE_HEX to view." }
                }

                // Ownership precedes the collector lock; failure, threshold check and
                // reservation are indivisible relative to peripheral-loss capture.
                fun recordFailure(read: MonitorReadToken, revision: Long?, error: Throwable?): Pair<Boolean, PollingLossNotice?>? =
                    withMonitorOwnership(generation) {
                        fun observe(): Pair<Boolean, PollingLossNotice?> {
                            val observer = attempt?.takeIf { revision != null && it.readRevision(generation) == revision }
                            if (error == null) {
                                observer?.timeout()
                                consecutiveTimeouts++
                            } else {
                                observer?.error(error)
                                failCount++
                            }
                            observer?.freeze(read, error)
                            val reached = consecutiveTimeouts + failCount >= BleConstants.Timing.MAX_CONSECUTIVE_TIMEOUTS &&
                                monotonicNowMs() - lastSuccessAtMs >= BleConstants.Timing.MONITOR_LOSS_WINDOW_MS
                            return reached to if (reached) PollingLossNotice(attempt, observer?.snapshot(currentTimeMillis())) else null
                        }
                        if (attempt != null) attempt.observePolling { observe() } else observe()
                    }

                try {
                    while (isActive) {
                        val read = powerMonitor.start(epoch) ?: return@withLock
                        val revision = attempt?.readRevision(generation)
                        try {
                            val data = withTimeoutOrNull(BleConstants.Timing.HEARTBEAT_READ_TIMEOUT_MS) {
                                pollingReadGate.withLock {
                                    bleQueue.monitorRead(attempt, generation, read, revision) { peripheral.read(monitorCharacteristic) }
                                }
                            }

                            if (data != null) {
                                attempt?.observedSuccess(read, currentTimeMillis())
                                successCount++
                                consecutiveTimeouts = 0
                                lastSuccessAtMs = monotonicNowMs()
                                if (successCount == 1L || successCount % 500 == 0L) {
                                    log.i { "Monitor poll SUCCESS #$successCount, data size: ${data.size}" }
                                }
                                parseMonitorData(data, read, tickOrder, attempt)
                                failCount = 0
                                // NO DELAY on success — BLE response time naturally rate-limits
                            } else {
                                powerMonitor.finish(read, MonitorReadQuality.TIMEOUT)
                                val (reached, notice) = recordFailure(read, revision, null) ?: return@withLock
                                if (consecutiveTimeouts <= 3 || consecutiveTimeouts % 10 == 0) {
                                    log.w {
                                        "Monitor read timed out (${BleConstants.Timing.HEARTBEAT_READ_TIMEOUT_MS}ms) - consecutive: $consecutiveTimeouts"
                                    }
                                }
                                if (reached) {
                                    log.e { "Too many consecutive monitor failures (timeouts=$consecutiveTimeouts, errors=$failCount), triggering connection lost" }
                                    scope.launch {
                                        if (withMonitorOwnership(generation) { true } == true) {
                                            onConnectionLost(peripheral, notice, generation)
                                        }
                                    }
                                    return@withLock
                                }
                                delay(50)
                            }
                        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                            kotlinx.coroutines.currentCoroutineContext().ensureActive()
                            powerMonitor.finish(read, MonitorReadQuality.TIMEOUT)
                            val (reached, notice) = recordFailure(read, revision, null) ?: return@withLock
                            log.w { "Monitor read timeout exception - consecutive: $consecutiveTimeouts" }
                            if (reached) {
                                log.e { "Too many consecutive monitor failures (timeouts=$consecutiveTimeouts, errors=$failCount), triggering connection lost" }
                                scope.launch {
                                    if (withMonitorOwnership(generation) { true } == true) {
                                        onConnectionLost(peripheral, notice, generation)
                                    }
                                }
                                return@withLock
                            }
                            delay(50)
                        } catch (e: Exception) {
                            powerMonitor.finish(read, if (e is kotlinx.coroutines.CancellationException) MonitorReadQuality.CANCELLED else MonitorReadQuality.READ_FAILURE)
                            e.rethrowIfCancellation()
                            val (reached, notice) = recordFailure(read, revision, e) ?: return@withLock
                            if (failCount <= 5 || failCount % 50 == 0) {
                                // Class name only: exception messages can carry peripheral identifiers.
                                log.w { "Monitor poll FAILED #$failCount: ${e::class.simpleName}" }
                            }
                            if (reached) {
                                log.e { "Too many consecutive monitor failures (timeouts=$consecutiveTimeouts, errors=$failCount), triggering connection lost" }
                                scope.launch {
                                    if (withMonitorOwnership(generation) { true } == true) {
                                        onConnectionLost(peripheral, notice, generation)
                                    }
                                }
                                return@withLock
                            }
                            delay(50)
                        } finally {
                            attempt?.retire(read)
                        }
                    }
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    log.e { "Monitor polling stopped: ${e.message}" }
                }
                log.i { "Monitor polling ended (reads: $successCount, failures: $failCount, timeouts: $consecutiveTimeouts)" }
            }
            }
            job.invokeOnCompletion { withMonitorOwnership(generation) { attempt?.monitor(null) }; powerMonitor.end(epoch) }
            monitorPollingJob = job
            previous to job
        }
        previous?.cancel()
        job.start()
    }

    /**
     * Poll DIAGNOSTIC characteristic every 500ms for keep-alive and health monitoring.
     */
    fun startDiagnosticPolling(peripheral: Peripheral) {
        diagnosticPollingJob?.cancel()
        diagnosticPollingJob = scope.launch {
            log.d { "Starting SEQUENTIAL diagnostic polling (${BleConstants.Timing.DIAGNOSTIC_POLL_INTERVAL_MS}ms interval)" }
            var successfulReads = 0L
            var failedReads = 0L
            diagnosticPollCount = 0
            lastDiagnosticFaults = null

            while (isActive) {
                try {
                    val data = withTimeoutOrNull(BleConstants.Timing.HEARTBEAT_READ_TIMEOUT_MS) {
                        withAuxiliaryRead {
                            bleQueue.tracked(QueueHolder.DIAGNOSTIC) { peripheral.read(diagnosticCharacteristic) }
                        }
                    }

                    if (data != null) {
                        successfulReads++
                        diagnosticPollCount++
                        if (diagnosticPollCount == 1L || diagnosticPollCount % BleConstants.Timing.DIAGNOSTIC_LOG_EVERY == 0L) {
                            log.d { "Diagnostic poll #$diagnosticPollCount (bytes=${data.size}, failed=$failedReads)" }
                        }
                        parseDiagnosticData(data)
                    } else {
                        failedReads++
                    }

                    delay(BleConstants.Timing.DIAGNOSTIC_POLL_INTERVAL_MS)
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    failedReads++
                    if (failedReads <= 5 || failedReads % 20 == 0L) {
                        log.w { "Diagnostic poll failed #$failedReads: ${e.message}" }
                    }
                    delay(BleConstants.Timing.DIAGNOSTIC_POLL_INTERVAL_MS)
                }
            }
            log.d { "Diagnostic polling ended (success: $successfulReads, failed: $failedReads)" }
        }
    }

    /**
     * Poll HEURISTIC characteristic every 250ms (4Hz) for force telemetry.
     */
    fun startHeuristicPolling(peripheral: Peripheral) {
        heuristicPollingJob?.cancel()
        heuristicPollingJob = scope.launch {
            log.d { "Starting SEQUENTIAL heuristic polling (${BleConstants.Timing.HEURISTIC_POLL_INTERVAL_MS}ms interval / 4Hz)" }
            var successfulReads = 0L
            var failedReads = 0L

            while (isActive) {
                try {
                    val data = withTimeoutOrNull(BleConstants.Timing.HEARTBEAT_READ_TIMEOUT_MS) {
                        withAuxiliaryRead {
                            bleQueue.tracked(QueueHolder.HEURISTIC) { peripheral.read(heuristicCharacteristic) }
                        }
                    }

                    if (data != null && data.isNotEmpty()) {
                        successfulReads++
                        if (successfulReads % 100 == 0L) {
                            log.v { "Heuristic poll #$successfulReads (failed: $failedReads)" }
                        }
                        parseHeuristicData(data)
                    } else {
                        failedReads++
                        if (failedReads <= 3) {
                            log.v { "Heuristic read returned null/empty" }
                        }
                    }

                    delay(BleConstants.Timing.HEURISTIC_POLL_INTERVAL_MS)
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    failedReads++
                    if (failedReads <= 5 || failedReads % 50 == 0L) {
                        log.w { "Heuristic poll failed #$failedReads: ${e.message}" }
                    }
                    delay(BleConstants.Timing.HEURISTIC_POLL_INTERVAL_MS)
                }
            }
            log.d { "Heuristic polling ended (success: $successfulReads, failed: $failedReads)" }
        }
    }

    /**
     * Start heartbeat to keep BLE connection alive.
     * Read-then-write pattern: tries to read TX characteristic first, falls back to no-op write.
     * Issue #222 v15.1: V-Form requires WriteType.WithResponse.
     */
    fun startHeartbeat(peripheral: Peripheral) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            log.d {
                "Starting BLE heartbeat (interval=${BleConstants.Timing.HEARTBEAT_INTERVAL_MS}ms, read timeout=${BleConstants.Timing.HEARTBEAT_READ_TIMEOUT_MS}ms)"
            }
            while (isActive) {
                delay(BleConstants.Timing.HEARTBEAT_INTERVAL_MS)

                val readSucceeded = try {
                    withTimeoutOrNull(BleConstants.Timing.HEARTBEAT_READ_TIMEOUT_MS) {
                        performHeartbeatRead(peripheral)
                    } ?: false
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    log.e { "Heartbeat read attempt crashed: ${e.message}" }
                    false
                }

                if (!readSucceeded) {
                    sendHeartbeatNoOp(peripheral)
                }
            }
        }
    }

    private fun cancelHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = null
    }

    /**
     * Stop ALL polling loops and reset diagnostic state.
     * Maps to KableBleRepository.stopPolling().
     */
    fun stopAll() {
        powerMonitor.stop()
        val timestamp = currentTimeMillis()
        log.d { "STOP_DEBUG: [$timestamp] stopAll() called" }
        log.d {
            "STOP_DEBUG: Job states before cancel - monitor=${monitorPollingJob?.isActive}, " +
                "diagnostic=${diagnosticPollingJob?.isActive}, heuristic=${heuristicPollingJob?.isActive}, " +
                "heartbeat=${heartbeatJob?.isActive}"
        }

        val monitorToCancel = monitorOwnershipLock.withLock {
            monitorGeneration = null
            lossAttempt?.monitor(null)
            lossAttempt?.discardPending()
            monitorPollingJob.also { monitorPollingJob = null }
        }
        monitorToCancel?.cancel()
        diagnosticPollingJob?.cancel()
        heuristicPollingJob?.cancel()
        heartbeatJob?.cancel()

        diagnosticPollingJob = null
        heuristicPollingJob = null
        heartbeatJob = null
        diagnosticPollCount = 0
        lastDiagnosticFaults = null
        consecutiveTimeouts = 0

        // Log workout analysis once both extremes have left their unset sentinels.
        if (handleDetector.hasObservedPositionRange()) {
            log.i { "========== WORKOUT ANALYSIS ==========" }
            log.i { "Position range: min=${handleDetector.minPositionSeen}, max=${handleDetector.maxPositionSeen}" }
            log.i { "Detection thresholds (auto-start mode uses lower velocity):" }
            log.i {
                "  Handle grab: pos > ${BleConstants.Thresholds.HANDLE_GRABBED_THRESHOLD} + velocity > ${if (handleDetector.isAutoStartMode) BleConstants.Thresholds.AUTO_START_VELOCITY_THRESHOLD else BleConstants.Thresholds.VELOCITY_THRESHOLD}${if (handleDetector.isAutoStartMode) " (auto-start)" else ""}"
            }
            log.i { "  Handle release: pos < ${BleConstants.Thresholds.HANDLE_REST_THRESHOLD}" }
            log.i { "======================================" }
        }

        // Auto-stop packet capture when polling ends
        if (BlePacketCapture.isCapturing) {
            BlePacketCapture.stopCapture()
        }

        val afterCancel = currentTimeMillis()
        log.d { "STOP_DEBUG: [$afterCancel] Jobs cancelled (took ${afterCancel - timestamp}ms)" }
    }

    /**
     * Restart all polling loops with conditional restart for non-monitor loops.
     * Monitor is always restarted. Others are only restarted if not already active.
     * Maps to KableBleRepository.startActiveWorkoutPolling().
     */
    fun restartAll(peripheral: Peripheral) {
        log.i { "Restarting all polling loops" }
        log.d {
            "Issue #222 v16: Polling job states before restart - " +
                "monitor=${monitorPollingJob?.isActive}, " +
                "diagnostic=${diagnosticPollingJob?.isActive}, " +
                "heuristic=${heuristicPollingJob?.isActive}, " +
                "heartbeat=${heartbeatJob?.isActive}"
        }

        // Always restart monitor (forAutoStart=false for active workout)
        startMonitorPolling(peripheral, forAutoStart = false)

        // Conditionally restart others only if not already running
        if (diagnosticPollingJob?.isActive != true) {
            log.d { "Issue #222 v16: Restarting diagnostic polling" }
            startDiagnosticPolling(peripheral)
        }
        if (heartbeatJob?.isActive != true && includeHeartbeatForSession) {
            log.d { "Issue #222 v16: Restarting heartbeat" }
            startHeartbeat(peripheral)
        }
        if (heuristicPollingJob?.isActive != true) {
            log.d { "Issue #222 v16: Restarting heuristic polling" }
            startHeuristicPolling(peripheral)
        }
    }

    // ===== Private helpers =====

    private suspend fun <T> withAuxiliaryRead(block: suspend () -> T): T =
        auxiliaryReadMutex.withLock {
            pollingReadGate.withLock { block() }
        }

    /**
     * Parse monitor data by delegating to MonitorDataProcessor and HandleStateDetector.
     * Processing pipeline: read -> parse -> process -> detect -> emit.
     */
    private fun parseMonitorData(data: ByteArray, read: MonitorReadToken, tickOrder: MonitorTickOrder, attempt: BleFirstLossDiagnostics.Attempt?) {
        // Hardware validation: capture raw bytes for protocol analysis (debug builds only)
        BlePacketCapture.onPacket(data)

        val packet = parseMonitorPacket(data)
        if (packet == null) {
            attempt?.outcome(read, MetricOutcome.MALFORMED)
            powerMonitor.finish(read, MonitorReadQuality.MALFORMED)
            log.w { "Monitor data too short: ${data.size} bytes" }
            return
        }
        // Issue #1490: the read still proved the link alive, but an older sample than the
        // one already published must not be published again.
        if (!tickOrder.accept(packet.ticks)) {
            attempt?.outcome(read, MetricOutcome.STALE)
            // Issue #1392: journalled as rejected, so the power-loss target never measures from it.
            powerMonitor.finish(read, MonitorReadQuality.REJECTED)
            log.w { "Dropped stale monitor sample (ticks=${packet.ticks})" }
            return
        }

        try {
            val metric = monitorProcessor.processObserved(packet) { quality ->
                powerMonitor.finish(read, quality, packet, statusPresent = data.size >= 18, packetBytes = data.size)
            } ?: run { attempt?.outcome(read, MetricOutcome.REJECTED); return }
            handleDetector.processMetric(metric)
            val published = onMetricEmit(metric)
            attempt?.outcome(read, if (published) MetricOutcome.PUBLISHED else MetricOutcome.NOT_EMITTED)
        } catch (e: Exception) {
            log.e { "Error parsing monitor data: ${e.message}" }
            attempt?.outcome(read, MetricOutcome.REJECTED)
            powerMonitor.finish(read, MonitorReadQuality.REJECTED)
        }
    }

    /**
     * Parse diagnostic data — detect fault changes and log.
     */
    internal fun parseDiagnosticData(bytes: ByteArray) {
        try {
            val packet = parseDiagnosticPacket(bytes) ?: return
            val timestampedPacket = packet.copy(receivedAtMillis = currentTimeMillis())
            onDiagnosticData(timestampedPacket)

            val faultSnapshot = timestampedPacket.faultWords
            val faultsChanged = lastDiagnosticFaults == null || lastDiagnosticFaults != faultSnapshot
            if (faultsChanged) {
                log.i { "DIAGNOSTIC update: faults=$faultSnapshot temps=${timestampedPacket.temperatures}" }
                lastDiagnosticFaults = faultSnapshot
            }

            if (timestampedPacket.hasFaults) {
                log.w { "DIAGNOSTIC FAULTS DETECTED: ${timestampedPacket.faultWords}" }
            }
        } catch (e: Exception) {
            log.e { "Failed to parse diagnostic data: ${e.message}" }
        }
    }

    /**
     * Parse heuristic data and emit to callback.
     */
    private fun parseHeuristicData(bytes: ByteArray) {
        try {
            val stats = parseHeuristicPacket(bytes, timestamp = currentTimeMillis()) ?: return
            onHeuristicData(stats)
        } catch (e: Exception) {
            log.v { "Failed to parse heuristic data: ${e.message}" }
        }
    }

    /**
     * Perform heartbeat read (TX characteristic). Typically fails because TX is write-only,
     * which triggers the no-op write fallback. Returns true if read succeeded.
     */
    private suspend fun performHeartbeatRead(peripheral: Peripheral): Boolean = try {
        bleQueue.tracked(QueueHolder.HEARTBEAT) { peripheral.read(txCharacteristic) }
        log.v { "Heartbeat read succeeded (TX char)" }
        true
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        log.d { "Heartbeat read failed (expected): ${e.message}" }
        false
    }

    /**
     * Send heartbeat no-op write as fallback when read fails.
     * Issue #222 v15.1: V-Form requires WriteType.WithResponse.
     */
    private suspend fun sendHeartbeatNoOp(peripheral: Peripheral) {
        try {
            bleQueue.writeSimple(peripheral, txCharacteristic, BleConstants.HEARTBEAT_NO_OP, WriteType.WithResponse)
            log.v { "Heartbeat no-op write sent" }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            log.w { "Heartbeat no-op write failed: ${e.message}" }
        }
    }
}

/**
 * Issue #1490: orders monitor samples by firmware ticks within one polling generation.
 *
 * A read that timed out can still complete later and answer a newer read with its older
 * sample. Such a sample is rejected. The same sample read twice (equal ticks) still passes,
 * as before. Comparison is modulo 2^32, so the 32-bit tick counter may wrap. If
 * [RESYNC_AFTER] samples in a row are older, the firmware has started a new timeline (a
 * stale callback is a single late sample, never a run), so the order resyncs to it rather
 * than drop live data.
 */
internal class MonitorTickOrder {
    private var last: Long? = null
    private var consecutiveRejected = 0

    fun accept(ticks: Long): Boolean {
        val previous = last
        if (previous != null) {
            val delta = (ticks - previous) and TICK_MASK
            if (delta >= HALF_RANGE && ++consecutiveRejected < RESYNC_AFTER) return false
        }
        consecutiveRejected = 0
        last = ticks and TICK_MASK
        return true
    }

    private companion object {
        const val TICK_MASK = 0xFFFF_FFFFL
        const val HALF_RANGE = 0x8000_0000L
        const val RESYNC_AFTER = 3
    }
}
