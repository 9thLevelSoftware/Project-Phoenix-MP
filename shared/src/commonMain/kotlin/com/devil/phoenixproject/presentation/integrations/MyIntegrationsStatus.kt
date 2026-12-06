package com.devil.phoenixproject.presentation.integrations

import com.devil.phoenixproject.data.integration.WatchCompanionState
import com.devil.phoenixproject.data.integration.fitnesshub.FitnessHubStatus
import com.devil.phoenixproject.data.integration.routinefeed.RoutineFeedError
import com.devil.phoenixproject.data.integration.routinefeed.RoutineFeedStatus
import com.devil.phoenixproject.domain.model.ConnectionStatus
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.number
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

enum class StatusTone { OK, NEUTRAL, WARNING, ERROR }

data class StatusLine(val text: String, val tone: StatusTone)

/** One-line status for each of the personal-build integrations on the Settings tab. */
object MyIntegrationsStatus {
    private val notSetUp = StatusLine("Not set up", StatusTone.NEUTRAL)

    fun fitnessHub(status: FitnessHubStatus, nowMs: Long, zone: TimeZone): StatusLine = when {
        !status.configured -> notSetUp
        status.sending -> StatusLine("Sending…", StatusTone.NEUTRAL)
        // Same threshold as the Integrations card: one offline open stays quiet.
        status.consecutiveFailures >= 2 && status.lastError != null ->
            StatusLine("Failing: ${status.lastError}", StatusTone.ERROR)
        status.lastSuccessMs != null -> StatusLine("Sent ${whenText(status.lastSuccessMs, nowMs, zone)}", StatusTone.OK)
        else -> StatusLine("Not sent yet", StatusTone.NEUTRAL)
    }

    fun routineFeed(status: RoutineFeedStatus, nowMs: Long, zone: TimeZone): StatusLine {
        if (!status.configured) return notSetUp
        if (status.syncing) return StatusLine("Checking…", StatusTone.NEUTRAL)
        val checkedAt = status.lastCheckMs ?: return StatusLine("Not checked yet", StatusTone.NEUTRAL)
        val at = whenText(checkedAt, nowMs, zone)
        return when (status.lastError) {
            RoutineFeedError.CONFIGURATION -> StatusLine("GitHub rejected the token or repo", StatusTone.ERROR)
            RoutineFeedError.OFFLINE_OR_GITHUB -> StatusLine("Couldn't reach GitHub $at", StatusTone.WARNING)
            RoutineFeedError.FAILED -> StatusLine("Sync failed $at", StatusTone.ERROR)
            null if status.rejectedFiles == 1 -> StatusLine("Checked $at · 1 file couldn't be imported", StatusTone.WARNING)
            null if status.rejectedFiles > 1 ->
                StatusLine("Checked $at · ${status.rejectedFiles} files couldn't be imported", StatusTone.WARNING)
            null -> when (status.routinesUpdated) {
                0 -> StatusLine("Checked $at · up to date", StatusTone.OK)
                1 -> StatusLine("Checked $at · 1 routine updated", StatusTone.OK)
                else -> StatusLine("Checked $at · ${status.routinesUpdated} routines updated", StatusTone.OK)
            }
        }
    }

    /** [hasWritePermission] is null until the platform has answered. */
    fun health(connection: ConnectionStatus?, hasWritePermission: Boolean?): StatusLine = when {
        connection == ConnectionStatus.ERROR -> StatusLine("Needs attention", StatusTone.WARNING)
        connection != ConnectionStatus.CONNECTED -> StatusLine("Off", StatusTone.NEUTRAL)
        hasWritePermission == null -> StatusLine("Checking…", StatusTone.NEUTRAL)
        hasWritePermission == false -> StatusLine("On · permission missing", StatusTone.WARNING)
        else -> StatusLine("On · workouts saved to Health", StatusTone.OK)
    }

    /** Null hides the row (a device that cannot pair a watch). */
    fun watch(state: WatchCompanionState): StatusLine? = when (state) {
        WatchCompanionState.UNSUPPORTED -> null
        WatchCompanionState.CHECKING -> StatusLine("Checking…", StatusTone.NEUTRAL)
        WatchCompanionState.UNAVAILABLE -> StatusLine("Couldn't check the watch", StatusTone.WARNING)
        WatchCompanionState.NO_WATCH -> StatusLine("No watch paired", StatusTone.NEUTRAL)
        WatchCompanionState.APP_NOT_INSTALLED -> StatusLine("Paired · Phoenix not installed on watch", StatusTone.WARNING)
        WatchCompanionState.READY -> StatusLine("Paired · starts with each workout", StatusTone.OK)
    }

    internal fun whenText(ms: Long, nowMs: Long, zone: TimeZone): String {
        val ageMs = nowMs - ms
        if (ageMs in 0 until 60_000L) return "just now"
        if (ageMs in 60_000L until 3_600_000L) return "${ageMs / 60_000L} min ago"
        val then = Instant.fromEpochMilliseconds(ms).toLocalDateTime(zone)
        val today = Instant.fromEpochMilliseconds(nowMs).toLocalDateTime(zone).date
        val clock = clockText(then.hour, then.minute)
        return when (then.date) {
            today -> "today $clock"
            today.minus(1, DateTimeUnit.DAY) -> "yesterday $clock"
            else -> "${MONTHS[then.month.number - 1]} ${then.day}"
        }
    }

    private fun clockText(hour: Int, minute: Int): String {
        val h12 = if (hour % 12 == 0) 12 else hour % 12
        val suffix = if (hour < 12) "AM" else "PM"
        return "$h12:${minute.toString().padStart(2, '0')} $suffix"
    }

    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
}
