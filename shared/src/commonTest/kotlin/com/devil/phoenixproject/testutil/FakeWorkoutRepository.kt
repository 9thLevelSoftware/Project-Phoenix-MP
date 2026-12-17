package com.devil.phoenixproject.testutil

import com.devil.phoenixproject.data.repository.CompletedSetRepository
import com.devil.phoenixproject.data.repository.MAX_RECENT_EXERCISE_SESSIONS
import com.devil.phoenixproject.data.repository.RepMetricRepository
import com.devil.phoenixproject.data.repository.RoutineCsvImportConflictException
import com.devil.phoenixproject.data.repository.RoutineRecoveryItem
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.domain.model.BiomechanicsRepResult
import com.devil.phoenixproject.domain.model.CompletedSet
import com.devil.phoenixproject.domain.model.HrmBeatSample
import com.devil.phoenixproject.domain.model.PolarEcgSegment
import com.devil.phoenixproject.domain.model.PolarMetricSample
import com.devil.phoenixproject.domain.model.RepMetricData
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineGroup
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.onerepmax.WorkoutVelocityPoint
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map

/**
 * Fake WorkoutRepository for testing.
 * Provides in-memory storage for sessions, routines, and metrics.
 */
class FakeWorkoutRepository : WorkoutRepository {

    data class RecentCompletedRequest(
        val exerciseId: String,
        val profileId: String,
        val limit: Int,
    )

    /**
     * Issue #1162 final audit R5 hook: the observed recovery stream handed to
     * [observeRoutineRecoveries], keyed by the requested scope so UI tests can
     * control per-scope emissions (including late in-flight publications).
     */
    var routineRecoveryObserver: (profileId: String, portalUserId: String) -> Flow<List<RoutineRecoveryItem>> =
        { _, _ -> emptyFlow() }

    override fun observeRoutineRecoveries(
        profileId: String,
        portalUserId: String,
    ): Flow<List<RoutineRecoveryItem>> = routineRecoveryObserver(profileId, portalUserId)

    private val sessions = mutableMapOf<String, WorkoutSession>()
    private val routines = mutableMapOf<String, Routine>()

    /** Routine groups by id; the SQL repository keeps these outside the interface. */
    val routineGroups = mutableMapOf<String, RoutineGroup>()
    private val metrics = mutableMapOf<String, List<WorkoutMetric>>()

    private val _sessionsFlow = MutableStateFlow<List<WorkoutSession>>(emptyList())
    private val _routinesFlow = MutableStateFlow<List<Routine>>(emptyList())

    /**
     * The sibling fakes [commitCompletedSet] writes through. Production keeps
     * these tables in one database, so one repository can commit them together;
     * the harness wires the equivalent here.
     */
    var completedSetRepository: CompletedSetRepository? = null
    var repMetricRepository: RepMetricRepository? = null
    var biomechanicsRepository: FakeBiomechanicsRepository? = null

    val recentCompletedRequests = mutableListOf<RecentCompletedRequest>()
    var historyVisibleSessionQueryCount = 0
    val saveSessionAttempts = mutableListOf<WorkoutSession>()

    /**
     * Each non-empty metric list [commitCompletedSet] stored, in order.
     * Production replaces `MetricSample` rows inside that same transaction.
     */
    val committedMetricSnapshots = mutableListOf<Pair<String, List<WorkoutMetric>>>()
    var beforeSaveSession: suspend (WorkoutSession) -> Unit = {}
    var afterSaveSession: suspend (WorkoutSession) -> Unit = {}
    var recentCompletedFailure: Throwable? = null
    var mostRecentCompletedExerciseFailure: Throwable? = null

    // Test control methods
    fun addSession(session: WorkoutSession) {
        sessions[session.id] = session
        updateSessionsFlow()
    }

    fun addSessions(sessionList: List<WorkoutSession>) {
        sessionList.forEach { sessions[it.id] = it }
        updateSessionsFlow()
    }

    /**
     * Issue #591 follow-up test helper: snapshot every session the
     * fake holds, including zero-rep / ghost rows that the production
     * `getHistoryVisibleSessions` would filter out. Used by
     * `Issue591DeleteRoutineGroupTest` to assert the routine-group
     * delete cleans up hidden rows too.
     */
    fun allSessions(): List<WorkoutSession> = sessions.values.toList()

    /** Raw samples stored by [commitCompletedSet] for [sessionId]. */
    fun metricsForSession(sessionId: String): List<WorkoutMetric> = metrics[sessionId].orEmpty()

    fun addRoutine(routine: Routine) {
        routines[routine.id] = routine
        updateRoutinesFlow()
    }

    private fun updateSessionsFlow() {
        _sessionsFlow.value = sessions.values.sortedByDescending { it.timestamp }
    }

    private fun updateRoutinesFlow() {
        _routinesFlow.value = routines.values.toList()
    }

    // ========== WorkoutRepository interface implementation ==========

    override fun getAllSessions(profileId: String): Flow<List<WorkoutSession>> =
        _sessionsFlow.map { list -> list.filter { it.profileId == profileId } }

    // Issue #591: filter zero-rep / soft-deleted rows from Analytics view.
    // The Fake mirrors the SQL eligibility guard
    //   deletedAt IS NULL AND (workingReps > 0 OR totalReps > 0)
    // so unit tests using this fake exercise the same data the
    // production SqlDelightWorkoutRepository returns.
    override fun getHistoryVisibleSessions(profileId: String): Flow<List<WorkoutSession>> {
        historyVisibleSessionQueryCount++
        return _sessionsFlow.map { all ->
            all.filter { session ->
                // No deletedAt field on WorkoutSession today; when soft
                // delete lands, gate on it here too. For now the in-memory
                // fake never stores deleted rows, so only the profile and
                // positive-rep guards are required to match the SQL behavior.
                session.profileId == profileId &&
                    (session.workingReps > 0 || session.totalReps > 0)
            }
        }
    }

    override suspend fun getRecentCompletedSessionsForExercise(
        exerciseId: String,
        profileId: String,
        limit: Int,
    ): List<WorkoutSession> {
        require(exerciseId.isNotBlank())
        require(profileId.isNotBlank())
        require(limit in 1..MAX_RECENT_EXERCISE_SESSIONS)
        recentCompletedRequests += RecentCompletedRequest(exerciseId, profileId, limit)
        recentCompletedFailure?.let { throw it }
        return sessions.values
            .asSequence()
            .filter { it.profileId == profileId && it.exerciseId == exerciseId }
            .filter { it.workingReps > 0 || it.totalReps > 0 }
            .sortedWith(
                compareByDescending<WorkoutSession> { it.timestamp }
                    .thenByDescending { it.id },
            )
            .take(limit)
            .toList()
    }

    override suspend fun getMostRecentCompletedExerciseId(profileId: String): String? {
        require(profileId.isNotBlank())
        mostRecentCompletedExerciseFailure?.let { throw it }
        return sessions.values
            .asSequence()
            .filter { it.profileId == profileId }
            .filter { it.workingReps > 0 || it.totalReps > 0 }
            .filter { !it.exerciseId.isNullOrBlank() }
            .sortedWith(
                compareByDescending<WorkoutSession> { it.timestamp }
                    .thenByDescending { it.id },
            )
            .firstOrNull()
            ?.exerciseId
    }

    override suspend fun getSessionCountForExercise(exerciseId: String, profileId: String): Long =
        sessions.values.count { it.profileId == profileId && it.exerciseId == exerciseId }.toLong()

    override suspend fun saveSession(session: WorkoutSession) {
        saveSessionAttempts += session
        beforeSaveSession(session)
        sessions[session.id] = session
        updateSessionsFlow()
        afterSaveSession(session)
    }

    /**
     * In-memory stand-in for the production single transaction. It cannot be
     * atomic — the fakes are plain maps — so it keeps the production ORDER and
     * GUARDS instead, and reaches the sibling fakes through
     * [completedSetRepository] / [repMetricRepository] / [biomechanicsRepository]
     * so every existing assertion on them (and every injected failure hook)
     * still sees exactly what the step-by-step save produced. Metric samples
     * and rep biomechanics are replaced here, matching the SQL transaction.
     */
    /** Issue #1392: power-loss evidence committed with each set, per session, in commit order. */
    val committedPowerLossEvidence = mutableMapOf<String, MutableList<com.devil.phoenixproject.domain.powerloss.PowerLossSetEvidence>>()

    override suspend fun commitCompletedSet(
        session: WorkoutSession,
        metrics: List<WorkoutMetric>,
        completedSet: CompletedSet?,
        repMetrics: List<RepMetricData>,
        repBiomechanics: List<BiomechanicsRepResult>,
        powerLossEvidence: com.devil.phoenixproject.domain.powerloss.PowerLossSetEvidence?,
    ) {
        commitCompletedSet(session, metrics, completedSet, repMetrics, repBiomechanics)
        if (powerLossEvidence != null) {
            committedPowerLossEvidence.getOrPut(session.id) { mutableListOf() } += powerLossEvidence
        }
    }

    override suspend fun powerLossEvidenceForSession(
        sessionId: String,
    ): List<com.devil.phoenixproject.domain.powerloss.PowerLossSetEvidence> =
        committedPowerLossEvidence[sessionId].orEmpty().reversed()

    override suspend fun commitCompletedSet(
        session: WorkoutSession,
        metrics: List<WorkoutMetric>,
        completedSet: CompletedSet?,
        repMetrics: List<RepMetricData>,
        repBiomechanics: List<BiomechanicsRepResult>,
    ) {
        if (getSession(session.id) == null) {
            saveSession(session)
        }
        if (metrics.isNotEmpty()) {
            committedMetricSnapshots += session.id to metrics.toList()
            this.metrics[session.id] = metrics.toList()
        }
        val completedSetRepo = completedSetRepository
        if (completedSet != null && completedSetRepo != null) {
            val fakeRepo = completedSetRepo as? FakeCompletedSetRepository
                ?: error("FakeWorkoutRepository.commitCompletedSet inserts into FakeCompletedSetRepository only")
            val alreadySaved = fakeRepo.getCompletedSets(session.id)
                .any { it.id == completedSet.id }
            if (!alreadySaved) {
                fakeRepo.insertCompletedSet(completedSet)
            }
        }
        repMetricRepository?.let { repo ->
            repo.deleteRepMetrics(session.id)
            if (repMetrics.isNotEmpty()) repo.saveRepMetrics(session.id, repMetrics)
        }
        biomechanicsRepository?.replaceForSession(session.id, repBiomechanics)
    }

    override suspend fun updateSessionExerciseTag(sessionId: String, exerciseId: String, exerciseName: String) {
        sessions[sessionId]?.let { session ->
            sessions[sessionId] = session.copy(
                exerciseId = exerciseId,
                exerciseName = exerciseName,
            )
            updateSessionsFlow()
        }
    }

    /** #972: each [clearSessionExerciseTag] write, in order. Empty means no write happened. */
    val clearSessionExerciseTagCalls = mutableListOf<String>()

    override suspend fun clearSessionExerciseTag(sessionId: String) {
        clearSessionExerciseTagCalls += sessionId
        sessions[sessionId]?.let { session ->
            sessions[sessionId] = session.copy(
                exerciseId = null,
                exerciseName = null,
            )
            updateSessionsFlow()
        }
    }

    override suspend fun deleteSession(sessionId: String) {
        sessions.remove(sessionId)
        metrics.remove(sessionId)
        updateSessionsFlow()
    }

    override suspend fun discardSessionInternal(sessionId: String) {
        sessions.remove(sessionId)
        metrics.remove(sessionId)
        updateSessionsFlow()
    }

    override suspend fun deleteAllSessions(profileId: String) {
        val matchingIds = sessions.values.filter { it.profileId == profileId }.map { it.id }
        matchingIds.forEach { id ->
            sessions.remove(id)
            metrics.remove(id)
        }
        updateSessionsFlow()
    }

    override suspend fun deleteSessionsByRoutineSessionId(profileId: String, routineSessionId: String) {
        // Issue #591 follow-up: remove every session belonging to the
        // routine session id, including any zero-rep / ghost rows that
        // `getHistoryVisibleSessions` would have filtered out. Mirrors
        // the production soft-delete intent (zero-rep cleanup at the
        // group level) without the SQL deletedAt bookkeeping the
        // production repository maintains.
        val matchingIds = sessions.entries
            .filter { (_, session) ->
                session.profileId == profileId && session.routineSessionId == routineSessionId
            }
            .map { it.key }
        matchingIds.forEach { id ->
            sessions.remove(id)
            metrics.remove(id)
        }
        updateSessionsFlow()
    }

    override fun getRecentSessions(profileId: String, limit: Int): Flow<List<WorkoutSession>> =
        _sessionsFlow.map { list -> list.filter { it.profileId == profileId }.take(limit) }

    override suspend fun getLastWeightForExercise(profileId: String, exerciseId: String): Float? = _sessionsFlow.value
        .filter { it.profileId == profileId && it.exerciseId == exerciseId }
        .maxByOrNull { it.timestamp }
        ?.weightPerCableKg

    override suspend fun getSession(sessionId: String): WorkoutSession? = sessions[sessionId]

    override suspend fun hasManualResumeSource(
        profileId: String,
        routineId: String,
        stableSessionId: String,
        key: com.devil.phoenixproject.domain.model.LogicalSetKey,
        attemptNumber: Int,
    ): Boolean {
        val session = sessions[stableSessionId] ?: return false
        return session.profileId == profileId && session.routineId == routineId &&
            session.routineSessionId == key.routineSessionId &&
            completedSetRepository?.isAttemptDurable(stableSessionId, key, attemptNumber) == true
    }

    override suspend fun getSessionsForRoutineSession(
        profileId: String,
        routineSessionId: String,
    ): List<WorkoutSession> = sessions.values
        .filter {
            it.profileId == profileId &&
                it.routineSessionId == routineSessionId &&
                (it.workingReps > 0 || it.totalReps > 0)
        }
        .sortedBy { it.timestamp }

    override suspend fun getCompletedHealthExportCandidates(profileId: String): List<WorkoutSession> = sessions.values
        .filter { it.profileId == profileId && (it.workingReps > 0 || it.totalReps > 0) }
        .sortedBy { it.timestamp }

    override fun getAllRoutines(profileId: String): Flow<List<Routine>> =
        _routinesFlow.map { list -> list.filter { it.profileId == profileId } }

    override suspend fun saveRoutine(routine: Routine) {
        routines[routine.id] = routine
        updateRoutinesFlow()
    }

    override suspend fun updateRoutine(routine: Routine) {
        routines[routine.id] = routine
        updateRoutinesFlow()
    }

    override suspend fun deleteRoutine(routineId: String) {
        routines.remove(routineId)
        updateRoutinesFlow()
    }

    override suspend fun moveRoutineToProfile(routineId: String, targetProfileId: String) {
        routines[routineId]?.let { routine ->
            routines[routineId] = routine.copy(profileId = targetProfileId)
            updateRoutinesFlow()
        }
    }

    override suspend fun getRoutineById(routineId: String): Routine? = routines[routineId]

    override suspend fun getRoutineHeaders(profileId: String): List<Routine> =
        routines.values.filter { it.profileId == profileId }.map { it.copy(exercises = emptyList(), supersets = emptyList()) }

    override suspend fun getRoutineGroupsSnapshot(profileId: String): List<RoutineGroup> =
        routineGroups.values.filter { it.profileId == profileId }.sortedBy { it.orderIndex }

    override suspend fun commitRoutineCsvImport(
        profileId: String,
        newGroups: List<RoutineGroup>,
        routines: List<Routine>,
        overwriteRoutineIds: Set<String>,
    ) {
        for (routineId in overwriteRoutineIds) {
            if (this.routines[routineId]?.profileId != profileId) throw RoutineCsvImportConflictException(routineId)
        }
        newGroups.forEach { routineGroups[it.id] = it.copy(profileId = profileId) }
        routines.forEach { this.routines[it.id] = it.copy(profileId = profileId) }
        updateRoutinesFlow()
    }

    override suspend fun getAverageSetDurationMs(exerciseId: String, profileId: String): Long? = null

    override suspend fun getRecentSessionsSync(profileId: String, limit: Int): List<WorkoutSession> =
        sessions.values
            .filter { it.profileId == profileId }
            .sortedByDescending { it.timestamp }
            .take(limit)

    override suspend fun getVelocityPointsForExercise(
        exerciseId: String,
        profileId: String,
        sinceTimestampMs: Long,
    ): List<WorkoutVelocityPoint> = sessions.values
        .filter { s ->
            s.exerciseId == exerciseId &&
                s.profileId == profileId &&
                s.timestamp >= sinceTimestampMs &&
                s.avgMcvMmS != null &&
                s.workingReps > 0
        }
        .sortedByDescending { it.timestamp }
        .map { s ->
            WorkoutVelocityPoint(
                loadPerCableKg = s.workingAvgWeightKg ?: s.weightPerCableKg,
                mcvMmS = s.avgMcvMmS ?: 0f, // non-null guaranteed by the avgMcvMmS != null filter above
                timestampMs = s.timestamp,
                workingReps = s.workingReps,
            )
        }

    override suspend fun getExerciseIdsWithVelocityData(profileId: String): List<String> = sessions.values
        .filter { s ->
            s.profileId == profileId &&
                s.avgMcvMmS != null &&
                s.workingReps > 0 &&
                s.exerciseId != null
        }
        .map { it.exerciseId!! }
        .distinct()

    var polarBeatSamplesBySession: (String) -> List<HrmBeatSample> = { emptyList() }
    override suspend fun getPolarBeatSamplesBySession(sessionId: String): List<HrmBeatSample> =
        polarBeatSamplesBySession(sessionId)

    var polarEcgSegmentsBySession: (String) -> List<PolarEcgSegment> = { emptyList() }
    override suspend fun getPolarEcgSegmentsBySession(sessionId: String): List<PolarEcgSegment> =
        polarEcgSegmentsBySession(sessionId)

    var metricSamplesBySession: (String) -> List<PolarMetricSample> = { emptyList() }
    override suspend fun getMetricSamplesBySession(sessionId: String): List<PolarMetricSample> =
        metricSamplesBySession(sessionId)
}
