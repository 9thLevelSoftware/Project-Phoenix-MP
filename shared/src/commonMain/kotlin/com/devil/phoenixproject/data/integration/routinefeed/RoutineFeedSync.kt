package com.devil.phoenixproject.data.integration.routinefeed

import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.repository.ActiveProfileContext
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.domain.csv.RoutineCsvCodec
import com.devil.phoenixproject.domain.csv.RoutineCsvImportMode
import com.devil.phoenixproject.domain.csv.RoutineCsvImportPlanner
import com.devil.phoenixproject.domain.csv.RoutineCsvParseResult
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.russhwolf.settings.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Last finished check of the feed. [lastError] is null after a check that reached GitHub. */
data class RoutineFeedStatus(
    val configured: Boolean = false,
    val lastCheckMs: Long? = null,
    val routinesUpdated: Int = 0,
    /** Files still in the feed, unchanged since they were rejected (invalid, too large or unmatched). */
    val rejectedFiles: Int = 0,
    val lastError: RoutineFeedError? = null,
    val syncing: Boolean = false,
)

enum class RoutineFeedError { OFFLINE_OR_GITHUB, CONFIGURATION, FAILED }

class RoutineFeedSync(
    private val config: RoutineFeedConfig?,
    private val client: RoutineFeedClient,
    private val workoutRepository: WorkoutRepository,
    private val exerciseRepository: ExerciseRepository,
    private val userProfileRepository: UserProfileRepository,
    private val settings: Settings,
    private val nowMs: () -> Long = ::currentTimeMillis,
) {
    private val mutex = Mutex()
    private val planner = RoutineCsvImportPlanner()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _status = MutableStateFlow(loadStatus())
    val status: StateFlow<RoutineFeedStatus> = _status.asStateFlow()

    /** For the Settings button: the check outlives the screen that started it. */
    fun syncInBackground() {
        scope.launch { syncOnce() }
    }

    suspend fun syncOnce() {
        val config = config ?: return
        val profileId = activeProfileId() ?: return
        if (!mutex.tryLock()) return
        _status.value = _status.value.copy(syncing = true)
        var updated = 0
        var rejectedCount = _status.value.rejectedFiles
        var error: RoutineFeedError? = null
        var finished = false
        try {
            val recorded = Json.decodeFromString<Map<String, Map<String, String>>>(settings.getString(SETTINGS_KEY, "{}"))
            val shaByPath = recorded[profileId].orEmpty().toMutableMap()
            val recordedRejected = Json.decodeFromString<Map<String, Map<String, String>>>(settings.getString(REJECTED_KEY, "{}"))
            val listing = client.list(config)
            // A rejected file stays rejected until it changes or leaves the feed.
            val rejectedByPath = recordedRejected[profileId].orEmpty()
                .filter { (path, sha) -> listing.any { it.path == path && it.sha == sha } }
                .toMutableMap()
            // Builds before rejection tracking recorded SHAs without an outcome. Re-check those
            // files once, classify only, so an earlier rejection isn't reported as up to date.
            val classified = settings.getString(CLASSIFIED_KEY, "").split(',').filter { it.isNotEmpty() }.toSet()
            val legacyUnclassified = profileId !in classified
            val pending = listing.filter { shaByPath[it.path] != it.sha || legacyUnclassified }.sortedBy { it.name }
            val fetched = pending.map { entry ->
                val content = try {
                    client.fetch(config, entry)
                } catch (e: RoutineFeedFailure) {
                    if (e.kind != RoutineFeedFailureKind.TOO_LARGE) throw e
                    Logger.w { "Routine feed ${entry.name}: CSV exceeds the import size limit" }
                    null
                }
                entry to content
            }
            for ((entry, content) in fetched) {
                if (activeProfileId() != profileId) return
                val classifyOnly = shaByPath[entry.path] == entry.sha
                var imported = false
                if (content != null) {
                    when (val parsed = RoutineCsvCodec.parse(content)) {
                        is RoutineCsvParseResult.Invalid -> Logger.w { "Routine feed ${entry.name}: ${parsed.issues}" }
                        is RoutineCsvParseResult.Parsed -> {
                            val plan = planner.plan(
                                drafts = parsed.routines,
                                mode = RoutineCsvImportMode.OVERWRITE_MATCHING,
                                profileId = profileId,
                                existingRoutines = workoutRepository.getRoutineHeaders(profileId),
                                existingGroups = workoutRepository.getRoutineGroupsSnapshot(profileId),
                                exerciseLibrary = exerciseRepository.getAllExercises().first(),
                                nowMs = currentTimeMillis(),
                            )
                            if (activeProfileId() != profileId) return
                            if (plan.warnings.isNotEmpty()) {
                                Logger.w { "Routine feed ${entry.name}: ${plan.warnings}" }
                            }
                            if (plan.canCommit && classifyOnly) {
                                imported = true
                            } else if (plan.canCommit) {
                                workoutRepository.commitRoutineCsvImport(
                                    profileId = profileId,
                                    newGroups = plan.newGroups,
                                    routines = plan.writes,
                                    overwriteRoutineIds = plan.overwriteRoutineIds,
                                )
                                updated += plan.writes.size
                                imported = true
                            } else {
                                Logger.w { "Routine feed ${entry.name}: ${plan.issues}" }
                            }
                        }
                    }
                }
                if (imported) rejectedByPath.remove(entry.path) else rejectedByPath[entry.path] = entry.sha
                shaByPath[entry.path] = entry.sha
                // Outcome first: if the SHA write fails, the file is simply processed again next time.
                settings.putString(REJECTED_KEY, Json.encodeToString(recordedRejected + (profileId to rejectedByPath.toMap())))
                settings.putString(SETTINGS_KEY, Json.encodeToString(recorded + (profileId to shaByPath.toMap())))
            }
            // Only a complete pass marks the profile classified; an interrupted one runs again.
            settings.putString(REJECTED_KEY, Json.encodeToString(recordedRejected + (profileId to rejectedByPath.toMap())))
            if (legacyUnclassified) settings.putString(CLASSIFIED_KEY, (classified + profileId).joinToString(","))
            rejectedCount = rejectedByPath.size
            finished = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: RoutineFeedFailure) {
            Logger.w { "Routine feed stopped: ${e.kind}" }
            error = if (e.kind == RoutineFeedFailureKind.CONFIGURATION) RoutineFeedError.CONFIGURATION else RoutineFeedError.OFFLINE_OR_GITHUB
            finished = true
        } catch (e: Exception) {
            Logger.w(e) { "Routine feed stopped before completion" }
            error = RoutineFeedError.FAILED
            finished = true
        } finally {
            try {
                // A profile switch mid-run is not a result; keep the previous one on screen.
                _status.value = if (finished) recordStatus(updated, rejectedCount, error) else _status.value.copy(syncing = false)
            } finally {
                mutex.unlock()
            }
        }
    }

    private fun recordStatus(updated: Int, rejected: Int, error: RoutineFeedError?): RoutineFeedStatus {
        val status = RoutineFeedStatus(
            configured = true,
            lastCheckMs = nowMs(),
            routinesUpdated = updated,
            rejectedFiles = rejected,
            lastError = error,
        )
        try {
            settings.putLong(KEY_LAST_CHECK, status.lastCheckMs ?: 0L)
            settings.putInt(KEY_UPDATED, updated)
            settings.putInt(KEY_REJECTED, rejected)
            settings.putString(KEY_ERROR, error?.name.orEmpty())
        } catch (e: Exception) {
            // The on-screen status still updates; only a relaunch would show the older one.
            Logger.w(e) { "Routine feed status not saved" }
        }
        return status
    }

    private fun loadStatus() = RoutineFeedStatus(
        configured = config != null,
        lastCheckMs = settings.getLong(KEY_LAST_CHECK, 0L).takeIf { it > 0 },
        routinesUpdated = settings.getInt(KEY_UPDATED, 0),
        rejectedFiles = settings.getInt(KEY_REJECTED, 0),
        lastError = settings.getString(KEY_ERROR, "").let { name -> RoutineFeedError.entries.firstOrNull { it.name == name } },
    )

    private fun activeProfileId(): String? =
        (userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready)?.profile?.id

    companion object {
        const val SETTINGS_KEY = "routine_feed_imported_sha_by_path"
        const val KEY_LAST_CHECK = "routine_feed_last_check_ms"
        const val KEY_UPDATED = "routine_feed_last_routines_updated"
        const val KEY_ERROR = "routine_feed_last_error"
        const val KEY_REJECTED = "routine_feed_last_rejected_files"
        const val REJECTED_KEY = "routine_feed_rejected_sha_by_path"
        const val CLASSIFIED_KEY = "routine_feed_rejections_classified_profiles"
    }
}
