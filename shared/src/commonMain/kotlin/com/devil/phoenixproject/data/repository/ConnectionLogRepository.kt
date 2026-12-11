package com.devil.phoenixproject.data.repository

import com.devil.phoenixproject.data.local.ConnectionLogEntity
import com.devil.phoenixproject.data.ble.BleFirstLossDiagnostics
import com.devil.phoenixproject.util.withPlatformLock
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * Log level for connection events.
 */
enum class LogLevel {
    DEBUG,
    INFO,
    WARNING,
    ERROR,
}

/**
 * Event types for connection logging.
 */
object LogEventType {
    const val SCAN_START = "SCAN_START"
    const val SCAN_STOP = "SCAN_STOP"
    const val DEVICE_FOUND = "DEVICE_FOUND"
    const val CONNECT_START = "CONNECT_START"
    const val CONNECT_SUCCESS = "CONNECT_SUCCESS"
    const val CONNECT_FAIL = "CONNECT_FAIL"
    const val CONNECT_ATTEMPT = "CONNECT_ATTEMPT"
    const val BLUETOOTH_STATE = "BLUETOOTH_STATE"
    const val DISCONNECT = "DISCONNECT"
    const val SERVICE_DISCOVERED = "SERVICE_DISCOVERED"
    const val CHARACTERISTIC_READ = "CHAR_READ"
    const val CHARACTERISTIC_WRITE = "CHAR_WRITE"
    const val NOTIFICATION = "NOTIFICATION"
    const val MTU_CHANGED = "MTU_CHANGED"
    const val ERROR = "ERROR"
    const val COMMAND_SENT = "COMMAND_SENT"
    const val COMMAND_RESPONSE = "COMMAND_RESPONSE"
    const val HEARTBEAT = "HEARTBEAT"
    const val REP_RECEIVED = "REP_RECEIVED"
    const val DIAGNOSTIC = "DIAGNOSTIC"
    const val WORKOUT_EXECUTION = "WORKOUT_EXECUTION"
    const val WORKOUT_TEARDOWN = "WORKOUT_TEARDOWN"
    const val WORKOUT_REP_REJECTED = "WORKOUT_REP_REJECTED"
    const val WORKOUT_AUDIO = "WORKOUT_AUDIO"
    const val WORKOUT_PERSISTENCE = "WORKOUT_PERSISTENCE"
    const val MACHINE_SAFETY = "MACHINE_SAFETY"
}

/**
 * Repository for managing BLE connection logs.
 * Singleton instance used by BLE manager and ViewModel.
 */
class ConnectionLogRepository {
    internal val firstLossDiagnostics = BleFirstLossDiagnostics()

    companion object {
        /** Maximum number of logs to keep in memory */
        const val MAX_LOGS = 1000

        /** Thread-safe singleton instance using lazy initialization */
        val instance: ConnectionLogRepository by lazy {
            ConnectionLogRepository()
        }
    }

    private val nextIdLock = Any()
    private var nextId = 1L

    private val _logs = MutableStateFlow<List<ConnectionLogEntity>>(emptyList())
    val logs: StateFlow<List<ConnectionLogEntity>> = _logs.asStateFlow()

    private val _isEnabled = MutableStateFlow(true)
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

    /**
     * Add a new log entry.
     */
    fun log(
        level: LogLevel,
        eventType: String,
        message: String,
        deviceName: String? = null,
        deviceAddress: String? = null,
        details: String? = null,
        tag: String? = null,
    ) {
        if (!_isEnabled.value) return

        val entryId = withPlatformLock(nextIdLock) { nextId++ }
        val entry = ConnectionLogEntity(
            id = entryId,
            timestamp = currentTimeMillis(),
            eventType = eventType,
            level = level.name,
            deviceAddress = deviceAddress,
            deviceName = deviceName,
            message = message,
            details = details,
            tag = tag,
        )

        _logs.update { currentLogs ->
            val newList = listOf(entry) + currentLogs
            if (newList.size > MAX_LOGS) {
                newList.take(MAX_LOGS)
            } else {
                newList
            }
        }
    }

    /**
     * Convenience methods for different log levels.
     */
    fun debug(
        eventType: String,
        message: String,
        deviceName: String? = null,
        deviceAddress: String? = null,
        details: String? = null,
        tag: String? = null,
    ) {
        log(LogLevel.DEBUG, eventType, message, deviceName, deviceAddress, details, tag)
    }

    fun info(
        eventType: String,
        message: String,
        deviceName: String? = null,
        deviceAddress: String? = null,
        details: String? = null,
        tag: String? = null,
    ) {
        log(LogLevel.INFO, eventType, message, deviceName, deviceAddress, details, tag)
    }

    fun warning(
        eventType: String,
        message: String,
        deviceName: String? = null,
        deviceAddress: String? = null,
        details: String? = null,
        tag: String? = null,
    ) {
        log(LogLevel.WARNING, eventType, message, deviceName, deviceAddress, details, tag)
    }

    fun error(
        eventType: String,
        message: String,
        deviceName: String? = null,
        deviceAddress: String? = null,
        details: String? = null,
        tag: String? = null,
    ) {
        log(LogLevel.ERROR, eventType, message, deviceName, deviceAddress, details, tag)
    }

    /**
     * Clear all logs.
     */
    fun clearAll() {
        _logs.value = emptyList()
        firstLossDiagnostics.clear()
    }

    /**
     * Enable or disable logging.
     */
    fun setEnabled(enabled: Boolean) {
        firstLossDiagnostics.setEnabled(enabled)
        _isEnabled.value = enabled
    }

    /**
     * Export logs as a formatted string for sharing.
     */
    fun exportAsText(): String {
        val sb = StringBuilder()
        sb.appendLine("=== Connection Logs ===")
        sb.appendLine("Exported: ${formatTimestamp(currentTimeMillis())}")
        sb.appendLine("Total entries: ${_logs.value.size}")
        sb.appendLine("=== BLE first-loss diagnostics (up to 20) ===")
        // Local time lines the record up with the entries below; lossAt keeps millisecond precision.
        firstLossDiagnostics.export().forEach { record ->
            sb.appendLine("$record lossLocal=${formatTimestamp(record.lossAt)}")
        }
        sb.appendLine()

        _logs.value.forEach { log ->
            val tagStr = if (log.tag != null) " [${log.tag}]" else ""
            sb.appendLine("[${formatTimestamp(log.timestamp)}] [${log.level}]$tagStr ${log.eventType}")
            sb.appendLine("  ${log.message}")
            if (log.deviceName != null || log.deviceAddress != null) {
                sb.appendLine(
                    "  Device: ${log.deviceName ?: "Unknown"} (${log.deviceAddress ?: "N/A"})",
                )
            }
            if (log.details != null) {
                sb.appendLine("  Details: ${log.details}")
            }
            sb.appendLine()
        }

        return sb.toString()
    }

    /**
     * Get logs filtered by event type.
     */
    fun getLogsByEventType(eventType: String): List<ConnectionLogEntity> = _logs.value.filter { it.eventType == eventType }

    private fun formatTimestamp(timestamp: Long): String {
        // Use kotlinx-datetime for KMP-compatible formatting
        val instant = Instant.fromEpochMilliseconds(timestamp)
        val localDateTime = instant.toLocalDateTime(TimeZone.currentSystemDefault())
        return "${localDateTime.date} ${localDateTime.hour.toString().padStart(2, '0')}:" +
            "${localDateTime.minute.toString().padStart(2, '0')}:" +
            "${localDateTime.second.toString().padStart(
                2,
                '0',
            )}.${(timestamp % 1000).toString().padStart(3, '0')}"
    }

    private fun currentTimeMillis(): Long = Clock.System.now().toEpochMilliseconds()
}
