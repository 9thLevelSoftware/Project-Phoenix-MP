package com.devil.phoenixproject.data.ble

import com.juul.kable.GattRequestRejectedException
import com.devil.phoenixproject.domain.model.diagnosticUptimeMillis
import com.juul.kable.GattStatusException
import com.juul.kable.NotConnectedException
import com.juul.kable.UnmetRequirementException
import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock

internal enum class BleLossSource { POLLING, PERIPHERAL }

internal data class BleFirstLossRecord(
    val attemptId: Long,
    val source: BleLossSource,
    val timeouts: Int,
    val errors: Int,
    val errorCategory: String?,
    val readyAt: Long?,
    val lastSuccessAt: Long?,
    val lossAt: Long,
    /** Kable's State.Disconnected status (e.g. "Connection Limit Reached"); null for polling losses. */
    val disconnectStatus: String? = null,
    /** Kable's view of the link when polling gave up: tells a stalled read path from a dead link. */
    val linkStateAtLoss: String? = null,
    val firstFailedMonitor: FirstFailedMonitor? = null,
    val setup: ConnectionSetup? = null,
)

/** Bounded snapshots without device identifiers. First loss means first observed by this collector,
 * not necessarily the first physical event; polling and peripheral observations can race. */
internal class BleFirstLossDiagnostics(private val uptime: () -> Long = ::diagnosticUptimeMillis) {
    private val lock = reentrantLock()
    private var current: Attempt? = null
    private var enabled = true
    private var nextAttemptId = 0L
    private val records = mutableListOf<BleFirstLossRecord>()
    private var revision = 0L
    fun lifecycle(marker: String) = lock.withLock { current?.appMarker(marker, lifecycleTransition = true) }
    fun appProgress(marker: String) = lock.withLock { current?.appMarker(marker, lifecycleTransition = false) }

    internal data class PendingLoss(val attempt: Attempt, val record: BleFirstLossRecord, val revision: Long)

    fun beginAttempt(): Attempt = lock.withLock { current?.end(); Attempt(++nextAttemptId).also { current = it } }
    fun clear() = lock.withLock { revision++; records.clear(); current?.reset() }
    fun setEnabled(value: Boolean) = lock.withLock {
        if (enabled && !value) { revision++; current?.reset() }
        enabled = value
    }
    fun latest(): BleFirstLossRecord? = lock.withLock { if (enabled) current?.record else null }
    fun export(): List<BleFirstLossRecord> = lock.withLock { records.toList() }

    inner class Attempt(private val id: Long) {
        private var generation: Any? = null
        private var read: MonitorFailureTrace? = null
        private var first: FirstFailedMonitor? = null
        private var owner: QueueHolder? = null
        private var ownerSince = 0L
        private var lastRead: Long? = null
        private var lastPublication: Long? = null
        private var lifecycle: Observation? = null
        private var progress: Observation? = null
        private var gate: Any? = null
        private var setup: ConnectionSetup? = null
        private var ended = false
        private fun live() = !ended && enabled && current === this && record == null
        internal fun appMarker(marker: String, lifecycleTransition: Boolean) {
            if (!live()) return
            val observed = Observation(marker, uptime())
            progress = observed
            if (lifecycleTransition) lifecycle = observed
        }
        fun end() = lock.withLock {
            ended = true; monitor(null); gate = null; setup = null; lifecycle = null; owner = null; pending = null
        }
        fun readRevision(key: Any): Long? = lock.withLock { revision.takeIf { key === generation && live() } }
        fun invocation(key: Any) = lock.withLock {
            if (live()) {
                if (gate != null) { monitor(null); resetStreak(); pending = null; readyAt = null; lastSuccessAt = null }
                gate = key
                setup = ConnectionSetup(uptime())
            }
        }
        fun connected(key: Any) = lock.withLock { if (live() && gate === key && setup?.kableConnectedUptimeMs == null) setup = setup?.copy(kableConnectedUptimeMs = uptime()) }
        fun enumerated(key: Any) = lock.withLock { if (live() && gate === key) setup = setup?.copy(servicesEnumeratedUptimeMs = uptime()) }
        fun gateReady(key: Any) = lock.withLock { if (live() && gate === key) setup = setup?.copy(readyGateUptimeMs = uptime()) }
        fun monitor(key: Any?) = lock.withLock { generation = key; read = null; first = null; lastRead = null; lastPublication = null; progress = null }
        fun schedule(key: Any, token: Any, expectedRevision: Long?, queueLocked: () -> Boolean = { false }) = lock.withLock {
            if (live() && key === generation && revision == expectedRevision) {
                read = MonitorFailureTrace(token, uptime()).also {
                    // A holder may predate this attempt or a settings clear. Never assign its overlap to another operation.
                    it.ambiguous = owner == null && queueLocked()
                }
            }
        }
        fun enter(holder: QueueHolder, token: Any?) = lock.withLock {
            if (live()) {
                val now = uptime()
                if (owner != null) read?.ambiguous = true
                read?.cut(owner, ownerSince, now)
                owner = holder; ownerSince = now
                if (token != null && read?.token === token) {
                    if (read?.admitted != null || holder != QueueHolder.MONITOR) read?.ambiguous = true
                    read?.admitted = now
                }
            }
        }
        fun leave() = lock.withLock { read?.cut(owner, ownerSince, uptime()); owner = null }
        fun returned(token: Any) = lock.withLock {
            if (read?.token === token) {
                if (read?.returned != null || owner != QueueHolder.MONITOR) read?.ambiguous = true
                read?.returned = uptime()
            }
        }
        fun observedSuccess(token: Any, at: Long) = lock.withLock {
            if (read?.token === token && live()) { success(at); lastRead = uptime(); progress = Observation("read_success", lastRead!!) }
        }
        fun outcome(token: Any, result: MetricOutcome) = lock.withLock {
            if (read?.token === token && live()) {
                val now = uptime()
                read?.outcome = result; progress = Observation(result.name, now)
                if (result == MetricOutcome.PUBLISHED) { lastPublication = now; read?.publication = now }
            }
        }
        fun retire(token: Any) = lock.withLock { if (read?.token === token) read = null }
        fun freeze(token: Any, error: Throwable?) = lock.withLock {
            if (!live() || first != null) return@withLock
            val r = read?.takeIf { it.token === token }
            val at = uptime()
            r?.cut(owner, ownerSince, at)
            first = FirstFailedMonitor(r?.phase(at) ?: MonitorPhase.UNKNOWN, if (error == null) "timeout" else "error", category.takeIf { error != null }, at,
                r?.start, r?.admitted, r?.returned, r?.publication, r?.outcome, owner, r?.longest, r?.overlap, lastRead, lastPublication, lifecycle, progress)
        }
        private var readyAt: Long? = null
        private var lastSuccessAt: Long? = null
        private var timeouts = 0
        private var errors = 0
        private var category: String? = null
        private var pending: PendingLoss? = null
        internal var record: BleFirstLossRecord? = null
            private set

        internal fun reset() {
            monitor(generation); lifecycle = null; owner = null; gate = null; setup = null
            readyAt = null
            lastSuccessAt = null
            timeouts = 0
            errors = 0
            category = null
            record = null
            pending = null
        }

        fun ready(at: Long) = lock.withLock { if (enabled && current === this && record == null) readyAt = at }
        fun success(at: Long) = lock.withLock {
            first = null
            if (enabled && current === this && record == null) { lastSuccessAt = at; timeouts = 0; errors = 0; category = null }
        }
        fun resetStreak() = lock.withLock {
            first = null; read = null
            if (enabled && current === this && record == null) { timeouts = 0; errors = 0; category = null }
        }
        // When combined with monitor ownership, acquire ownership before this lock.
        fun <T> observePolling(block: () -> T): T = lock.withLock(block)
        fun timeout() = lock.withLock { if (enabled && current === this && record == null) timeouts++ }
        fun error(error: Throwable) = lock.withLock {
            if (enabled && current === this && record == null) {
                errors++
                category = when {
                    error is NotConnectedException -> "not_connected"
                    error is GattStatusException -> "gatt_status_${error.status}"
                    error is GattRequestRejectedException -> "gatt_rejected"
                    error is UnmetRequirementException -> "unmet_requirement"
                    error::class.simpleName == "SecurityException" -> "security"
                    error is IllegalArgumentException -> "invalid_argument"
                    else -> "other"
                }
            }
        }
        fun snapshot(at: Long): PendingLoss? = lock.withLock {
            if (!live()) null
            else PendingLoss(this, BleFirstLossRecord(id, BleLossSource.POLLING, timeouts, errors, category, readyAt, lastSuccessAt, at, firstFailedMonitor = first, setup = setup), revision).also { pending = it }
        }
        fun accept(snapshot: PendingLoss, linkState: String? = null) = lock.withLock {
            if (snapshot.attempt === this && snapshot.revision == revision && pending === snapshot && record == null && enabled && current === this) {
                pending = null
                val accepted = snapshot.record.copy(linkStateAtLoss = linkState)
                record = accepted
                records.add(accepted)
                if (records.size > 20) records.removeAt(0)
            }
        }
        fun discardPending() = lock.withLock { pending = null }
        fun loss(source: BleLossSource, at: Long, disconnectStatus: String? = null) = lock.withLock {
            if (live()) {
                record = pending?.record?.copy(disconnectStatus = disconnectStatus)
                    ?: BleFirstLossRecord(id, source, timeouts, errors, category, readyAt, lastSuccessAt, at, disconnectStatus, firstFailedMonitor = first, setup = setup)
                pending = null
                records.add(record!!)
                if (records.size > 20) records.removeAt(0)
            }
        }
    }
}
