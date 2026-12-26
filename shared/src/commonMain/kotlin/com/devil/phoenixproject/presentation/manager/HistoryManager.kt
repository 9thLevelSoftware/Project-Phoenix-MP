package com.devil.phoenixproject.presentation.manager

import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.repository.PersonalRecordRepository
import com.devil.phoenixproject.data.repository.UserProfile
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.domain.model.PersonalRecord
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.model.effectiveTotalVolumeKg
import com.devil.phoenixproject.util.KmpLocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Sealed class hierarchy for workout history items.
 * Moved from MainViewModel during monolith decomposition.
 */
sealed class HistoryItem {
    abstract val timestamp: Long
}

data class SingleSessionHistoryItem(val session: WorkoutSession) : HistoryItem() {
    override val timestamp: Long = session.timestamp
}

data class GroupedRoutineHistoryItem(
    val routineSessionId: String,
    val routineName: String,
    val sessions: List<WorkoutSession>,
    val totalDuration: Long,
    val totalReps: Int,
    val exerciseCount: Int,
    override val timestamp: Long,
    val routineEffort: Int? = null,
) : HistoryItem()

/** LazyColumn key used by [HistoryTab]; prefixed by item type to avoid id/routineSessionId collisions. */
val HistoryItem.lazyColumnKey: String
    get() = when (this) {
        is SingleSessionHistoryItem -> "single:${session.id}"
        is GroupedRoutineHistoryItem -> "routine:$routineSessionId"
    }

internal fun filterRecentActivityHistoryForProfile(
    history: List<HistoryItem>,
    profileId: String,
): List<HistoryItem> =
    history.filter { item ->
        when (item) {
            is GroupedRoutineHistoryItem -> item.sessions.isNotEmpty() &&
                item.sessions.all { it.profileId == profileId }
            is SingleSessionHistoryItem -> item.session.profileId == profileId
        }
    }

/** Rechecks cached groups when the active profile changes, before the source flow catches up. */
internal fun filterGroupedHistoryForActiveProfile(
    activeProfile: Flow<UserProfile?>,
    groupedHistory: Flow<List<HistoryItem>>,
): Flow<List<HistoryItem>> =
    combine(activeProfile, groupedHistory) { profile, items ->
        filterRecentActivityHistoryForProfile(items, profile?.id ?: "default")
    }

private fun groupHistorySessions(sessions: List<WorkoutSession>, efforts: Map<String, Int>): List<HistoryItem> {
    val groupedByRoutine = sessions.filter { it.routineSessionId != null }
        .groupBy { it.routineSessionId!! }
        .map { (id, sessionList) ->
            val sortedSessions = sessionList.sortedBy { it.timestamp }
            val firstStart = sortedSessions.minOfOrNull { it.timestamp } ?: 0L
            val lastEnd = sortedSessions.maxOfOrNull { it.timestamp + it.duration } ?: firstStart
            GroupedRoutineHistoryItem(
                routineSessionId = id,
                routineName = sortedSessions.first().routineName ?: "Unnamed Routine",
                sessions = sortedSessions,
                // Use elapsed span (first set start -> last set end) so inter-set rest is included.
                totalDuration = (lastEnd - firstStart).coerceAtLeast(0L),
                totalReps = sessionList.sumOf { it.totalReps },
                exerciseCount = sessionList.mapNotNull { it.exerciseId }.distinct().count(),
                timestamp = sessionList.minOf { it.timestamp },
                routineEffort = efforts[id],
            )
        }
    val singleSessions = sessions.filter { it.routineSessionId == null }
        .map { SingleSessionHistoryItem(it) }
    return (groupedByRoutine + singleSessions).sortedByDescending { it.timestamp }
}

/**
 * Manages workout history and personal records display.
 * Extracted from MainViewModel — pure read-only computed flows.
 */
sealed interface FullHistoryState {
    val profileId: String
    data class Loading(override val profileId: String) : FullHistoryState
    data class Ready(override val profileId: String, val sessions: List<WorkoutSession>) : FullHistoryState
    data class Failed(override val profileId: String) : FullHistoryState
}

class HistoryManager(
    private val workoutRepository: WorkoutRepository,
    private val personalRecordRepository: PersonalRecordRepository,
    private val userProfileRepository: UserProfileRepository,
    private val scope: CoroutineScope,
) {
    private val _workoutHistory = MutableStateFlow<List<WorkoutSession>>(emptyList())
    val workoutHistory: StateFlow<List<WorkoutSession>> = _workoutHistory.asStateFlow()

    private val historyRetry = MutableStateFlow(0L)
    fun retryFullHistory() { historyRetry.value++ }

    private val history = MutableStateFlow<FullHistoryState>(FullHistoryState.Loading(userProfileRepository.activeProfile.value?.id ?: "default"))
    val fullHistoryState: StateFlow<FullHistoryState> = history.asStateFlow()

    /** Last loaded rows and the profile they belong to. Kept while nobody observes history, so a returning collector does not start empty. */
    private val loadedSessions = MutableStateFlow<Pair<String, List<WorkoutSession>>?>(null)
    private val _allWorkoutSessions = MutableStateFlow<List<WorkoutSession>>(emptyList())

    init {
        scope.launch {
            // History is read while either the full-history state or the workout-session list has a collector.
            val observed = combine(history.subscriptionCount, _allWorkoutSessions.subscriptionCount) { full, sessions -> full > 0 || sessions > 0 }
                .distinctUntilChanged()
            combine(userProfileRepository.activeProfile.map { it?.id ?: "default" }.distinctUntilChanged(), observed, historyRetry) { id, active, _ -> id to active }
                .flatMapLatest { (id, active) ->
                    kotlinx.coroutines.flow.flow<FullHistoryState> {
                        emit(FullHistoryState.Loading(id))
                        if (active) workoutRepository.getAllSessions(id).collect { emit(FullHistoryState.Ready(id, it)) }
                    }.catch { error ->
                        if (error is CancellationException) throw error
                        emit(FullHistoryState.Failed(id))
                    }
                }.collect { state ->
                    if (state.profileId == (userProfileRepository.activeProfile.value?.id ?: "default")) history.value = state
                    when (state) {
                        is FullHistoryState.Ready -> loadedSessions.value = state.profileId to state.sessions
                        is FullHistoryState.Failed -> loadedSessions.value = state.profileId to emptyList<WorkoutSession>()
                        // A reload for the same profile keeps the rows already shown; a different profile starts empty.
                        is FullHistoryState.Loading ->
                            if (loadedSessions.value?.first != state.profileId) loadedSessions.value = state.profileId to emptyList<WorkoutSession>()
                    }
                }
        }
        // Eagerly tracks the active profile, so rows from a previous profile are never handed out, even while unobserved.
        scope.launch {
            combine(userProfileRepository.activeProfile.map { it?.id ?: "default" }.distinctUntilChanged(), loadedSessions) { profileId, loaded ->
                if (loaded?.first == profileId) loaded.second else emptyList()
            }.collect { _allWorkoutSessions.value = it }
        }
    }

    val allWorkoutSessions: StateFlow<List<WorkoutSession>> = _allWorkoutSessions.asStateFlow()

    /** History visibility is derived from persisted reps or completed timed working sets. */
    val historyVisibleSessions: StateFlow<List<WorkoutSession>> =
        userProfileRepository.activeProfile.flatMapLatest { profile ->
            val profileId = profile?.id ?: "default"
            workoutRepository.getHistoryVisibleSessions(profileId).map { sessions ->
                sessions.filter { it.profileId == profileId }
            }
        }.stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    val groupedWorkoutHistory: StateFlow<List<HistoryItem>> =
        filterGroupedHistoryForActiveProfile(
            activeProfile = userProfileRepository.activeProfile,
            groupedHistory = userProfileRepository.activeProfile.flatMapLatest { profile ->
                val profileId = profile?.id ?: "default"
                val efforts = workoutRepository.observeRoutineEfforts(profileId).catch { e ->
                    Logger.e(e) { "Error loading routine effort history" }
                    emit(emptyMap())
                }
                combine(historyVisibleSessions, efforts) { sessions, ratings ->
                    groupHistorySessions(sessions.filter { it.profileId == profileId }, ratings)
                }
            },
        ).stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    /**
     * True until the first emission from [historyVisibleSessions], false thereafter.
     * Prevents [HistoryTab] from showing EmptyState before the initial DB query returns —
     * the DB flow emits once (even an empty list) to flip this flag, making it an
     * honest "not yet loaded" signal with no timers or artificial delays.
     */
    val isHistoryLoading: StateFlow<Boolean> =
        historyVisibleSessions
            .map { false }
            .stateIn(scope, SharingStarted.WhileSubscribed(5000), initialValue = true)

    val allPersonalRecords: StateFlow<List<PersonalRecord>> =
        userProfileRepository.activeProfile
            .flatMapLatest { profile ->
                val profileId = profile?.id ?: "default"
                Logger.d { "PR_DISPLAY: Loading PRs for profile=$profileId (activeProfile=${profile?.id ?: "NULL"})" }
                personalRecordRepository.getAllPRsGrouped(profileId).map { records ->
                    Logger.d { "PR_DISPLAY: Got ${records.size} grouped PRs for profile=$profileId" }
                    records
                }
            }
            .stateIn(
                scope = scope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList(),
            )

    /**
     * Calculate current workout streak (consecutive days with workouts).
     * Returns null if no workouts or streak is broken.
     */
    val workoutStreak: StateFlow<Int?> = historyVisibleSessions.map { sessions ->
        if (sessions.isEmpty()) {
            return@map null
        }

        // Get unique workout dates, sorted descending (most recent first)
        val workoutDates = sessions
            .map { KmpLocalDate.fromTimestamp(it.timestamp) }
            .distinctBy { it.toKey() }
            .sortedDescending()

        val today = KmpLocalDate.today()
        val lastWorkoutDate = workoutDates.first()

        // Check if streak is current (workout today or yesterday)
        if (lastWorkoutDate.isBefore(today.minusDays(1))) {
            return@map null // Streak broken - no workout today or yesterday
        }

        // Count consecutive days
        var streak = 1
        for (i in 1 until workoutDates.size) {
            val expected = workoutDates[i - 1].minusDays(1)
            if (workoutDates[i] == expected) {
                streak++
            } else {
                break // Found a gap
            }
        }
        streak
    }.stateIn(scope, SharingStarted.WhileSubscribed(5000), null)

    val progressPercentage: StateFlow<Int?> = historyVisibleSessions.map { sessions ->
        if (sessions.size < 2) return@map null
        val latest = sessions[0]
        val previous = sessions[1]
        val latestVol = latest.effectiveTotalVolumeKg()
        val prevVol = previous.effectiveTotalVolumeKg()
        if (prevVol <= 0f) return@map null
        ((latestVol - prevVol) / prevVol * 100).toInt()
    }.stateIn(scope, SharingStarted.WhileSubscribed(5000), null)

    init {
        // Load recent history (moved from MainViewModel init L483-487)
        // Re-subscribes automatically when active profile changes via flatMapLatest.
        // F-034: observe only the newest RECENT_HISTORY_LIMIT rows, not the whole history,
        // so each session write re-runs a LIMIT query instead of a full-history load.
        // CRITICAL: try-catch required — on Kotlin/Native (iOS), unhandled exceptions
        // in scope.launch call abort(), causing SIGABRT crash on launch.
        scope.launch {
            try {
                userProfileRepository.activeProfile
                    .flatMapLatest { profile ->
                        val profileId = profile?.id ?: "default"
                        workoutRepository.getRecentSessions(profileId, RECENT_HISTORY_LIMIT)
                    }
                    .collect { sessions ->
                        _workoutHistory.value = sessions.take(RECENT_HISTORY_LIMIT)
                    }
            } catch (e: Exception) {
                if (e is CancellationException) throw e // Never suppress coroutine cancellation
                Logger.e(e) {
                    "Error loading workout history in HistoryManager init"
                }
            }
        }
    }

    fun deleteWorkout(sessionId: String) {
        scope.launch { workoutRepository.deleteSession(sessionId) }
    }

    /**
     * Issue #591 follow-up (chatgpt-codex-connector P2): soft-delete
     * every WorkoutSession row belonging to this routine session so
     * the zero-rep / ghost rows hidden by `getHistoryVisibleSessions`
     * do not survive the History "Delete All Sets" affordance.
     */
    fun deleteRoutineWorkouts(profileId: String, routineSessionId: String) {
        scope.launch { workoutRepository.deleteSessionsByRoutineSessionId(profileId, routineSessionId) }
    }

    fun deleteAllWorkouts(profileId: String) {
        scope.launch { workoutRepository.deleteAllSessions(profileId) }
    }

    companion object {
        /** Rows exposed by [workoutHistory]. */
        const val RECENT_HISTORY_LIMIT = 20
    }
}
