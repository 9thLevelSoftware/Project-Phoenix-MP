package com.devil.phoenixproject.data.integration.fitnesshub

import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.integration.CsvExporter
import com.devil.phoenixproject.data.repository.ActiveProfileContext
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.data.telemetry.Span
import com.devil.phoenixproject.data.telemetry.Tracing
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.russhwolf.settings.Settings
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime

enum class FitnessHubWindow { RECENT, ALL }

data class FitnessHubStatus(
    val configured: Boolean = false,
    val lastSuccessMs: Long? = null,
    val consecutiveFailures: Int = 0,
    val lastError: String? = null,
    val sending: Boolean = false,
)

/**
 * Pushes whole days of Strong-format CSV (lb, Pacific time) to the fitness hub. The hub upserts by
 * workout name + first set time, so re-sending a window is idempotent and doubles as the retry.
 */
class FitnessHubSync(
    private val config: FitnessHubConfig?,
    private val client: FitnessHubClient,
    private val workoutRepository: WorkoutRepository,
    private val userProfileRepository: UserProfileRepository,
    private val settings: Settings,
    private val nowMs: () -> Long = ::currentTimeMillis,
) {
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _status = MutableStateFlow(loadStatus())
    val status: StateFlow<FitnessHubStatus> = _status.asStateFlow()

    /** Foreground/workout-complete trigger: full history until the first success, then the last 7 days. */
    suspend fun syncAutomatically() {
        val profileId = activeProfileId() ?: return
        if (config == null) return
        mutex.withLock {
            val window = if (settings.getBoolean(backfillKey(profileId), false)) FitnessHubWindow.RECENT else FitnessHubWindow.ALL
            push(config, profileId, window)
        }
    }

    /** Fire-and-forget for callers that must not wait on the hub. */
    fun syncInBackground() {
        scope.launch { syncAutomatically() }
    }

    /** For the Settings button: the send outlives the screen that started it. */
    fun resendInBackground(window: FitnessHubWindow) {
        scope.launch { resend(window) }
    }

    suspend fun resend(window: FitnessHubWindow) {
        val profileId = activeProfileId() ?: return
        if (config == null) return
        mutex.withLock { push(config, profileId, window) }
    }

    private suspend fun push(config: FitnessHubConfig, profileId: String, window: FitnessHubWindow) {
        setStatus(_status.value.copy(sending = true))
        var span: Span? = null
        try {
            val windowStartMs = recentWindowStartMs()
            val sessions = workoutRepository.getAllSessions(profileId).first()
                .filter { it.workingReps > 0 || it.totalReps > 0 }
                .filter { window == FitnessHubWindow.ALL || it.timestamp >= windowStartMs }
                .sortedBy { it.timestamp }
            if (sessions.isEmpty()) {
                setStatus(_status.value.copy(sending = false))
                return
            }
            span = Tracing.start("fitness_hub.push", attributes = mapOf("window" to window.name, "sessions" to sessions.size))
            val csv = withContext(Dispatchers.Default) {
                CsvExporter.generateStrongCsv(sessions, WeightUnit.LB, HUB_TIME_ZONE)
            }
            client.importWorkouts(config, csv)
            if (window == FitnessHubWindow.ALL) settings.putBoolean(backfillKey(profileId), true)
            setStatus(FitnessHubStatus(configured = true, lastSuccessMs = nowMs(), consecutiveFailures = 0))
        } catch (e: CancellationException) {
            setStatus(_status.value.copy(sending = false))
            throw e
        } catch (e: Exception) {
            val message = (e as? FitnessHubException)?.failure?.message ?: "Hub send failed"
            Logger.w(e) { "Fitness hub push failed: $message" }
            span?.fail(message)
            setStatus(
                _status.value.copy(
                    sending = false,
                    consecutiveFailures = _status.value.consecutiveFailures + 1,
                    lastError = message,
                ),
            )
        } finally {
            span?.end()
        }
    }

    private fun recentWindowStartMs(): Long =
        Instant.fromEpochMilliseconds(nowMs()).toLocalDateTime(HUB_TIME_ZONE).date
            .minus(RECENT_DAYS - 1, DateTimeUnit.DAY)
            .atStartOfDayIn(HUB_TIME_ZONE)
            .toEpochMilliseconds()

    private fun setStatus(status: FitnessHubStatus) {
        _status.value = status
        settings.putLong(KEY_LAST_SUCCESS, status.lastSuccessMs ?: 0L)
        settings.putInt(KEY_FAILURES, status.consecutiveFailures)
        settings.putString(KEY_LAST_ERROR, status.lastError.orEmpty())
    }

    private fun loadStatus() = FitnessHubStatus(
        configured = config != null,
        lastSuccessMs = settings.getLong(KEY_LAST_SUCCESS, 0L).takeIf { it > 0 },
        consecutiveFailures = settings.getInt(KEY_FAILURES, 0),
        lastError = settings.getString(KEY_LAST_ERROR, "").ifEmpty { null },
    )

    private fun activeProfileId(): String? =
        (userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready)?.profile?.id

    private fun backfillKey(profileId: String) = "fitness_hub_backfilled_$profileId"

    companion object {
        val HUB_TIME_ZONE: TimeZone = TimeZone.of("America/Los_Angeles")
        const val RECENT_DAYS = 7
        const val KEY_LAST_SUCCESS = "fitness_hub_last_success_ms"
        const val KEY_FAILURES = "fitness_hub_consecutive_failures"
        const val KEY_LAST_ERROR = "fitness_hub_last_error"
    }
}
