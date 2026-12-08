package com.devil.phoenixproject.data.ble

import com.juul.kable.GattRequestRejectedException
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
)

/** Bounded snapshots without device identifiers. First loss means first observed by this collector,
 * not necessarily the first physical event; polling and peripheral observations can race. */
internal class BleFirstLossDiagnostics {
    private val lock = reentrantLock()
    private var current: Attempt? = null
    private var enabled = true
    private var nextAttemptId = 0L
    private val records = mutableListOf<BleFirstLossRecord>()
    private var revision = 0L

    internal data class PendingLoss(val attempt: Attempt, val record: BleFirstLossRecord, val revision: Long)

    fun beginAttempt(): Attempt = lock.withLock { Attempt(++nextAttemptId).also { current = it } }
    fun clear() = lock.withLock { revision++; records.clear(); current?.reset() }
    fun setEnabled(value: Boolean) = lock.withLock {
        if (enabled && !value) { revision++; current?.reset() }
        enabled = value
    }
    fun latest(): BleFirstLossRecord? = lock.withLock { if (enabled) current?.record else null }
    fun export(): List<BleFirstLossRecord> = lock.withLock { records.toList() }

    inner class Attempt(private val id: Long) {
        private var readyAt: Long? = null
        private var lastSuccessAt: Long? = null
        private var timeouts = 0
        private var errors = 0
        private var category: String? = null
        private var pending: PendingLoss? = null
        internal var record: BleFirstLossRecord? = null
            private set

        internal fun reset() {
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
            if (enabled && current === this && record == null) { lastSuccessAt = at; timeouts = 0; errors = 0; category = null }
        }
        fun resetStreak() = lock.withLock {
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
            if (!enabled || current !== this || record != null) null
            else PendingLoss(this, BleFirstLossRecord(id, BleLossSource.POLLING, timeouts, errors, category, readyAt, lastSuccessAt, at), revision).also { pending = it }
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
            if (record == null && enabled && current === this) {
                record = pending?.record?.copy(disconnectStatus = disconnectStatus)
                    ?: BleFirstLossRecord(id, source, timeouts, errors, category, readyAt, lastSuccessAt, at, disconnectStatus)
                pending = null
                records.add(record!!)
                if (records.size > 20) records.removeAt(0)
            }
        }
    }
}
