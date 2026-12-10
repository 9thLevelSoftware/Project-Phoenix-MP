package com.devil.phoenixproject.data.ble

internal enum class QueueHolder { MONITOR, DIAGNOSTIC, HEURISTIC, HEARTBEAT, WRITE, OTHER }
internal enum class MonitorPhase { WAITING_ADMISSION, AWAITING_RETURN, RETURNED_UNPUBLISHED, UNKNOWN }
internal enum class MetricOutcome { MALFORMED, STALE, REJECTED, NOT_EMITTED, PUBLISHED }
internal data class Observation(val marker: String, val uptimeMs: Long)
internal data class FirstFailedMonitor(
    val phase: MonitorPhase, val kind: String, val errorCategory: String?, val failureUptimeMs: Long,
    val scheduledUptimeMs: Long?, val admittedUptimeMs: Long?, val returnedUptimeMs: Long?,
    val publishedUptimeMs: Long?, val outcome: MetricOutcome?, val ownerAtFailure: QueueHolder?,
    val longestHolder: QueueHolder?, val overlapMs: Long?, val lastSuccessUptimeMs: Long?,
    val lastPublicationUptimeMs: Long?, val lifecycle: Observation?, val progress: Observation?,
)
internal data class ConnectionSetup(
    val invocationUptimeMs: Long, val nativeDidConnectUptimeMs: Long? = null,
    val nativeDiscoveryCompleteUptimeMs: Long? = null, val kableConnectedUptimeMs: Long? = null,
    val servicesEnumeratedUptimeMs: Long? = null, val readyGateUptimeMs: Long? = null,
) {
    private fun split(from: Long?, to: Long?) = if (from != null && to != null && to >= from) to - from else null
    val invocationToReadyMs get() = split(invocationUptimeMs, readyGateUptimeMs)
    override fun toString() = "setup(invocationUptimeMs=$invocationUptimeMs, nativeDidConnectUptimeMs=$nativeDidConnectUptimeMs, " +
        "nativeDiscoveryCompleteUptimeMs=$nativeDiscoveryCompleteUptimeMs, kableConnectedUptimeMs=$kableConnectedUptimeMs, " +
        "servicesEnumeratedUptimeMs=$servicesEnumeratedUptimeMs, readyGateUptimeMs=$readyGateUptimeMs, " +
        "invocationToConnectedMs=${split(invocationUptimeMs, kableConnectedUptimeMs)}, " +
        "connectedToServicesMs=${split(kableConnectedUptimeMs, servicesEnumeratedUptimeMs)}, " +
        "servicesToReadyMs=${split(servicesEnumeratedUptimeMs, readyGateUptimeMs)}, invocationToReadyMs=$invocationToReadyMs)"
}

/** Only accessed under the collector lock. Read identity is never exported. */
internal class MonitorFailureTrace(val token: Any, val start: Long) {
    var admitted: Long? = null
    var returned: Long? = null
    var publication: Long? = null
    var outcome: MetricOutcome? = null
    var longest: QueueHolder? = null
    var overlap: Long? = null
    var ambiguous = false
    fun cut(holder: QueueHolder?, since: Long, end: Long) {
        if (holder == null || admitted != null) return
        val duration = end - maxOf(start, since)
        if (duration > (overlap ?: 0)) { longest = holder; overlap = duration }
    }
    fun phase(at: Long): MonitorPhase {
        val a = admitted
        val r = returned
        return when {
            ambiguous || start > at || publication != null -> MonitorPhase.UNKNOWN
            a == null -> if (r == null) MonitorPhase.WAITING_ADMISSION else MonitorPhase.UNKNOWN
            a !in start..at -> MonitorPhase.UNKNOWN
            r == null -> MonitorPhase.AWAITING_RETURN
            r in a..at -> MonitorPhase.RETURNED_UNPUBLISHED
            else -> MonitorPhase.UNKNOWN
        }
    }
}
