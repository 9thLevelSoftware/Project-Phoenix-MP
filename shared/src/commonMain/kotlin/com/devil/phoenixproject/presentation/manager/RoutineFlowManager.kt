package com.devil.phoenixproject.presentation.manager

import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.repository.ActiveProfileContext
import com.devil.phoenixproject.data.repository.EquipmentRackRepository
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.ManualResumeContinuation
import com.devil.phoenixproject.data.repository.SqlDelightWorkoutRepository
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.data.sync.SyncTriggerManager
import com.devil.phoenixproject.domain.model.AppliedRoutineModifier
import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RackItem
import com.devil.phoenixproject.domain.model.RackItemBehavior
import com.devil.phoenixproject.domain.model.RackLoadAdjustment
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.RoutineGroup
import com.devil.phoenixproject.domain.model.RoutineItem
import com.devil.phoenixproject.domain.model.RoutineLaunchOrigin
import com.devil.phoenixproject.domain.model.SessionBodyweightState
import com.devil.phoenixproject.domain.model.SetType
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.domain.model.generateUUID
import com.devil.phoenixproject.domain.usecase.ApplyEquipmentRackLoadUseCase
import com.devil.phoenixproject.domain.usecase.ApplyRoutineModifierUseCase
import com.devil.phoenixproject.domain.usecase.ResolveRoutineWeightsUseCase
import com.devil.phoenixproject.domain.usecase.RoutineSetWeightRequest
import com.devil.phoenixproject.domain.usecase.RoutineSetWeightResolver
import com.devil.phoenixproject.presentation.powerloss.powerLossExecutionConfig
import com.devil.phoenixproject.presentation.powerloss.powerLossRuntimeSettingsFor
import com.devil.phoenixproject.util.CommandLimits
import com.devil.phoenixproject.data.repository.RunStartSelection
import com.devil.phoenixproject.util.Constants
import com.devil.phoenixproject.util.rethrowIfCancellation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer

internal data class InMemoryRoutineProgressSnapshot(
    val loadedRoutine: Routine,
    val exerciseIndex: Int,
    val setIndex: Int,
    val routineSessionId: String?,
    val progressInfo: ResumableProgressInfo,
    val launchOrigin: RoutineLaunchOrigin,
    val cycleId: String?,
    val cycleDayNumber: Int?,
    val configurationInputEpoch: Long,
)

internal data class RoutineRackSelectionSnapshot(
    val itemIds: List<String>,
    val behaviorOverrides: Map<String, RackItemBehavior>,
    val adjustment: RackLoadAdjustment,
    val itemsJson: String,
)

internal data class RoutineRecoveryPreparation(
    val resolvedRoutine: Routine,
    val sourceExercise: RoutineExercise,
    val sourceExerciseIndex: Int,
    val sourceSetIndex: Int,
    val semanticSetType: SetType,
    val targetReps: Int?,
    val programmedBaseWeightPerCableKg: Float,
    val rackSelection: RoutineRackSelectionSnapshot,
    val launchOrigin: RoutineLaunchOrigin,
    val cycleId: String?,
    val cycleDayNumber: Int?,
    val startSelection: RunStartSelection? = null,
)

/**
 * Manages routine CRUD, exercise/set navigation, and superset navigation.
 *
 * Communication:
 * - Reads/writes all state through [coordinator] (WorkoutCoordinator)
 * - NEVER holds references to ActiveSessionEngine or DWSM
 * - For operations requiring BLE commands or startWorkout(), uses [WorkoutLifecycleDelegate]
 *
 * Scope: Receives the SAME CoroutineScope as DWSM for TestScope compatibility.
 */
data class RoutineWeightFailure(
    val routineId: String,
    val exerciseName: String,
    val basis: com.devil.phoenixproject.domain.model.ScalingBasis,
    val reason: String,
)

class RoutineFlowManager(
    val coordinator: WorkoutCoordinator,
    private val workoutRepository: WorkoutRepository,
    private val exerciseRepository: ExerciseRepository,
    private val resolveWeightsUseCase: ResolveRoutineWeightsUseCase,
    private val applyRoutineModifierUseCase: ApplyRoutineModifierUseCase,
    private val userProfileRepository: UserProfileRepository,
    private val equipmentRackRepository: EquipmentRackRepository,
    private val applyEquipmentRackLoadUseCase: ApplyEquipmentRackLoadUseCase,
    private val scope: CoroutineScope,
    private val syncTriggerManager: SyncTriggerManager? = null,
) {

    // Issue #534: Same JSON config as ActiveSessionEngine for serialising the resolved
    // rack items so the coordinator's `currentRackItemsJson` mirror matches across flows.
    private val rackJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * Delegate interface for operations that require BLE commands or workout lifecycle control.
     * Implemented by DefaultWorkoutSessionManager to bridge RoutineFlowManager back to DWSM
     * without creating a direct reference.
     */
    internal interface WorkoutLifecycleDelegate {
        /** Reset the rep counter state */
        fun resetRepCounter()

        /** Start a workout with optional countdown skip */
        fun startWorkout(skipCountdown: Boolean = false)

        /**
         * Complete machine teardown before a transition may navigate or start. False when the
         * request was refused, so [afterReady] will never run.
         */
        fun requestTeardownForTransition(
            expectedLease: ExecutionLease?,
            reason: TeardownReason,
            afterReady: () -> Unit,
        ): Boolean

        /** Whether this profile's outgoing execution still owns an in-flight reset. */
        fun hasOwnedResetTeardown(profileId: String): Boolean

        /** Lease captured by an asynchronous routine transition, if a set owns it. */
        fun currentExecutionLeaseOrNull(): ExecutionLease?

        /** Renew authority before an asynchronous routine transition mutates navigation. */
        fun isCurrentExecution(lease: ExecutionLease): Boolean

        /** Update workout parameters for internal manager transitions (no user-adjusted side-effects) */
        fun setWorkoutParametersInternal(params: WorkoutParameters)

        /** Atomically publishes command-authoritative in-memory routine state. */
        fun mutateConfigurationInputs(block: () -> Unit)

        /** Publishes one Resume-owned routine replacement only while its UI authority is exact. */
        fun mutateConfigurationInputsIf(
            candidateStillCurrent: () -> Boolean,
            block: () -> Unit,
        ): Boolean

        /** Captures one exact command-authoritative in-memory snapshot without mutation. */
        fun <T> captureConfigurationInputs(block: () -> T): ConfigurationInputCapture<T>

        /** Resolves the effective load retained for this exact routine-exercise occurrence. */
        fun resolveOccurrenceSetWeight(exercise: RoutineExercise, setIndex: Int): Float

        /** Capture persisted-runtime cleanup before routine completion mutates identity. */
        fun beginRoutineCompletedRuntimeCleanup()

        fun currentRoutineEffortRun(): RoutineEffortRun? = null

        /** Capture under the configuration guard; perform persistence after releasing it. */
        fun beginRoutineRun(): (() -> Unit)? = null

        /** Capture persisted-runtime cleanup before intentionally abandoning/replacing a routine. */
        fun beginRoutineAbandonmentRuntimeCleanup()

        /**
         * Issue #1018: rebind the cached terminal successor to the flat exercises index of a
         * session-appended exercise (ActiveSessionEngine.rebindTerminalSuccessor). Must commit
         * together with the routine append or not at all.
         */
        fun rebindTerminalSuccessor(newExerciseIndex: Int): Boolean

        /** Finalize a completed routine run through the unified session engine cleanup path. */
        fun completeRoutineRun(backupTag: String)

        /** Invalidate an execution lease consumed by skipping the final exercise. */
        fun invalidateSkippedExecutionLease(lease: ExecutionLease)

        /** Clear any active rest transition plan and runtime rest ownership when skipping an exercise. */
        fun clearRestTransitionForExerciseSkip()
    }

    /**
     * Lifecycle delegate for operations that need BLE/workout control.
     * Set by DWSM after construction.
     */
    internal lateinit var lifecycleDelegate: WorkoutLifecycleDelegate
    internal var routineEffortCompletion: RoutineEffortCompletion? = null

    private fun shouldPreserveRestEditedProgression(): Boolean = coordinator._userAdjustedWeightDuringRest &&
        (
            coordinator._workoutState.value is WorkoutState.Resting ||
                coordinator._workoutState.value is WorkoutState.SetSummary
            )

    private fun markExerciseSkipped(index: Int) {
        coordinator._skippedExercises.update { it + index }
        coordinator._completedExercises.update { it - index }
        coordinator._completedRoutineSetKeys.update { completed ->
            completed.filterNot { it.first == index }.toSet()
        }
    }

    private fun markExerciseCompleted(index: Int) {
        coordinator._completedExercises.update { it + index }
        coordinator._skippedExercises.update { it - index }
    }

    private fun markExerciseActive(index: Int) {
        coordinator._skippedExercises.update { it - index }
    }

    // ===== Init Block: Routine-Related Collectors =====
    // These were collectors #1 and #2 in DWSM's init block.
    // RoutineFlowManager is constructed before other sub-managers in DWSM,
    // so its init block runs first, preserving the original ordering.

    init {
        // Collector #1: Load routines (filter out cycle template routines)
        // Uses flatMapLatest on activeProfile to reactively update when the profile
        // changes — matches the pattern used by HistoryManager for sessions/PRs.
        // CRITICAL: try-catch required — on Kotlin/Native (iOS), unhandled exceptions
        // in scope.launch call abort(), causing SIGABRT crash on launch.
        // CRITICAL: retry on failure — if the DB is mid-migration or temporarily
        // inconsistent, the query may throw once and then succeed. Without retry
        // the collector dies permanently and routines are invisible forever (#324).
        scope.launch {
            var retryCount = 0
            val maxRetries = 3
            while (retryCount <= maxRetries) {
                try {
                    userProfileRepository.activeProfile
                        .flatMapLatest { profile ->
                            val profileId = profile?.id ?: "default"
                            Logger.d { "ROUTINE_LOAD: Subscribing to routines for profile=$profileId (attempt=${retryCount + 1})" }
                            workoutRepository.getAllRoutines(profileId = profileId)
                        }
                        .collect { routinesList ->
                            val filtered = routinesList.filter { !it.id.startsWith("cycle_routine_") }
                            Logger.d { "ROUTINE_LOAD: Got ${filtered.size} routines (${routinesList.size} total, filtered ${routinesList.size - filtered.size} cycle templates)" }
                            coordinator._routines.value = filtered
                        }
                    // collect() only returns when the flow completes (shouldn't happen
                    // for a SQLDelight reactive query), so break if it does.
                    break
                } catch (e: Exception) {
                    if (e is CancellationException) throw e // Never suppress coroutine cancellation
                    retryCount++
                    Logger.e(e) { "ROUTINE_LOAD: Error loading routines (attempt $retryCount/$maxRetries)" }
                    if (retryCount <= maxRetries) {
                        delay(1000L * retryCount) // Back off: 1s, 2s, 3s
                    }
                }
            }
            if (retryCount > maxRetries) {
                Logger.e { "ROUTINE_LOAD: All $maxRetries retries exhausted — routine list will remain empty until app restart" }
            }
        }

        // Collector #2: Import exercises if not already imported
        scope.launch {
            try {
                val result = exerciseRepository.importExercises()
                if (result.isSuccess) {
                    Logger.d { "Exercise library initialized" }
                } else {
                    Logger.e { "Failed to initialize exercise library: ${result.exceptionOrNull()?.message}" }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Logger.e(e) { "Error initializing exercise library" }
            }
        }

        // Collector #3: Load routine groups for active profile
        // Uses same retry-with-backoff pattern as Collector #1 — if the DB is
        // mid-migration when groups load, the collector would die permanently
        // and groups stay invisible until app restart.
        scope.launch {
            val repo = groupRepo
            if (repo == null) {
                Logger.e { "ROUTINE_GROUPS: Cannot load groups — groupRepo unavailable" }
                return@launch
            }
            var retryCount = 0
            val maxRetries = 3
            while (retryCount <= maxRetries) {
                try {
                    userProfileRepository.activeProfile
                        .flatMapLatest { profile ->
                            val profileId = profile?.id ?: "default"
                            Logger.d { "ROUTINE_GROUPS: Subscribing for profile=$profileId (attempt=${retryCount + 1})" }
                            repo.getAllRoutineGroups(profileId)
                        }
                        .collect { groups ->
                            Logger.d { "ROUTINE_GROUPS: Got ${groups.size} groups" }
                            coordinator._routineGroups.value = groups
                        }
                    break
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    retryCount++
                    Logger.e(e) { "ROUTINE_GROUPS: Error loading groups (attempt $retryCount/$maxRetries)" }
                    if (retryCount <= maxRetries) {
                        delay(1000L * retryCount) // Back off: 1s, 2s, 3s
                    }
                }
            }
            if (retryCount > maxRetries) {
                Logger.e { "ROUTINE_GROUPS: All $maxRetries retries exhausted — groups will remain empty until app restart" }
            }
        }
    }

    /**
     * Concrete repo access for RoutineGroup CRUD (groups are local-only, not on WorkoutRepository interface).
     * Safe cast: logs error if the underlying implementation changes.
     */
    private val groupRepo: SqlDelightWorkoutRepository?
        get() = (workoutRepository as? SqlDelightWorkoutRepository).also {
            if (it == null) {
                Logger.e { "ROUTINE_GROUPS: workoutRepository is not SqlDelightWorkoutRepository — group operations unavailable" }
            }
        }

    /**
     * Check if the current exercise is part of a superset.
     */
    internal fun isInSuperset(): Boolean = getCurrentExercise()?.supersetId != null

    // ===== Unified Navigation Logic =====

    /**
     * Determine the next step (Exercise Index, Set Index) in the workout sequence.
     */
    internal fun getNextStep(routine: Routine, currentExIndex: Int, currentSetIndex: Int): Pair<Int, Int>? {
        val currentExercise = routine.exercises.getOrNull(currentExIndex) ?: return null
        val skippedIndices = coordinator._skippedExercises.value

        // 1. Superset Logic - interleaved progression (A1 -> B1 -> A2 -> B2)
        if (currentExercise.supersetId != null) {
            val supersetExercises = routine.exercises
                .filter { it.supersetId == currentExercise.supersetId }
                .sortedBy { it.orderInSuperset }

            val currentSupersetPos = supersetExercises.indexOf(currentExercise)

            // A. Check for next exercise in the SAME set cycle
            for (i in (currentSupersetPos + 1) until supersetExercises.size) {
                val nextEx = supersetExercises[i]
                val nextExIndex = routine.exercises.indexOf(nextEx)
                if (nextExIndex !in skippedIndices && currentSetIndex < nextEx.setReps.size) {
                    return nextExIndex to currentSetIndex
                }
            }

            // B. Check for the NEXT set cycle - loop back to first exercise with next set
            val nextSetIndex = currentSetIndex + 1
            for (ex in supersetExercises) {
                val nextExIndex = routine.exercises.indexOf(ex)
                if (nextExIndex !in skippedIndices && nextSetIndex < ex.setReps.size) {
                    return nextExIndex to nextSetIndex
                }
            }

            // C. Superset Complete -> Move to next exercise after superset
            // Issue #334: Use display ordering (getItems) to find what comes after
            // this superset. This handles the case where superset members are
            // non-contiguous in the flat exercise list (e.g., when an exercise
            // was added to a superset and appended to the end of the list).
            val items = routine.getItems()
            val currentSupersetItemIdx = items.indexOfFirst { item ->
                item is RoutineItem.SupersetItem && item.superset.exercises.any {
                    it.supersetId == currentExercise.supersetId
                }
            }
            if (currentSupersetItemIdx >= 0) {
                for (i in (currentSupersetItemIdx + 1) until items.size) {
                    val nextExercises = when (val item = items[i]) {
                        is RoutineItem.Single -> listOf(item.exercise)

                        is RoutineItem.SupersetItem ->
                            item.superset.exercises.sortedBy { it.orderInSuperset }
                    }
                    for (nextEx in nextExercises) {
                        val nextExIndex = routine.exercises.indexOf(nextEx)
                        if (nextExIndex >= 0 && nextExIndex !in skippedIndices) {
                            return nextExIndex to 0
                        }
                    }
                }
            }
            return null
        }

        // 2. Standard Linear Logic
        if (currentExIndex !in skippedIndices && currentSetIndex < currentExercise.setReps.size - 1) {
            return currentExIndex to (currentSetIndex + 1)
        }

        // Issue #572 / #1394: when the current entry's setReps are exhausted, advance to
        // the next non-skipped entry. If that entry references the same physical exercise
        // as the current one (e.g. adjacent "Sumo Belt Squat 2x8 OldSchool" -> "Sumo Belt
        // Squat 1x8 TUT" entries that the user intends as a single logical movement), the
        // consumer (ActiveSessionEngine.startNextSetOrExercise) needs to know it's a
        // same-exercise continuation so it can defer a genuine configuration-transition
        // CONFIG frame (a fresh 0x04 on a mode change de-energises the cable) to an
        // explicit Start — while equivalent-settings duplicates auto-continue like any
        // other lift (Issue #1394).
        // We return the (nextExIndex, 0) pair unchanged so the existing navigation flow
        // is preserved; the same-exercise signal is computed in one place via
        // [isSameExercise] which [ActiveSessionEngine] consults directly.
        for (nextExIndex in (currentExIndex + 1) until routine.exercises.size) {
            if (nextExIndex !in skippedIndices) {
                return nextExIndex to 0
            }
        }

        return null
    }

    /**
     * Issue #572: detect whether two routine entries refer to the same physical exercise,
     * so adjacent same-name entries (e.g. "Sumo Belt Squat 2x8 OldSchool" followed by
     * "Sumo Belt Squat 1x8 TUT") can be treated as a single logical movement with
     * concatenated setReps and per-set programMode.
     *
     * Matching rules (mirrors the RCA's acceptance criteria):
     * - Names must match (case-sensitive, as stored).
     * - If both entries carry a non-null [Exercise.id], the ids must also match.
     * - If either id is null, the id check is skipped (legacy / unlinked exercises).
     */
    internal fun isSameExercise(a: RoutineExercise, b: RoutineExercise): Boolean {
        if (a.exercise.name != b.exercise.name) return false
        val aid = a.exercise.id
        val bid = b.exercise.id
        // When both ids are present, they must agree. When either is null, the name match
        // is the only signal we have, and that is sufficient.
        return aid == null || bid == null || aid == bid
    }

    /**
     * Determine the previous step (Exercise Index, Set Index) in the workout sequence.
     */
    private fun getPreviousStep(routine: Routine, currentExIndex: Int, currentSetIndex: Int): Pair<Int, Int>? {
        val currentExercise = routine.exercises.getOrNull(currentExIndex) ?: return null
        val skippedIndices = coordinator._skippedExercises.value

        // 1. Superset Logic - interleaved progression
        if (currentExercise.supersetId != null) {
            val supersetExercises = routine.exercises
                .filter { it.supersetId == currentExercise.supersetId }
                .sortedBy { it.orderInSuperset }

            val currentSupersetPos = supersetExercises.indexOf(currentExercise)

            // A. Check for previous exercise in SAME set cycle
            for (i in (currentSupersetPos - 1) downTo 0) {
                val prevEx = supersetExercises[i]
                val prevExIndex = routine.exercises.indexOf(prevEx)
                if (prevExIndex !in skippedIndices && currentSetIndex < prevEx.setReps.size) {
                    return prevExIndex to currentSetIndex
                }
            }

            // B. Check for PREVIOUS set cycle - find last exercise that has prevSetIndex
            val prevSetIndex = currentSetIndex - 1
            if (prevSetIndex >= 0) {
                for (i in supersetExercises.indices.reversed()) {
                    val prevEx = supersetExercises[i]
                    val prevExIndex = routine.exercises.indexOf(prevEx)
                    if (prevExIndex !in skippedIndices && prevSetIndex < prevEx.setReps.size) {
                        return prevExIndex to prevSetIndex
                    }
                }
            }

            // C. Start of Superset -> Go to previous exercise before superset
            // Issue #334: Use display ordering to handle non-contiguous superset members
            val items = routine.getItems()
            val currentSupersetItemIdx = items.indexOfFirst { item ->
                item is RoutineItem.SupersetItem && item.superset.exercises.any {
                    it.supersetId == currentExercise.supersetId
                }
            }
            if (currentSupersetItemIdx > 0) {
                for (i in (currentSupersetItemIdx - 1) downTo 0) {
                    val prevExercises = when (val item = items[i]) {
                        is RoutineItem.Single -> listOf(item.exercise)

                        is RoutineItem.SupersetItem ->
                            item.superset.exercises.sortedBy { it.orderInSuperset }
                    }
                    val lastEx = prevExercises.lastOrNull() ?: continue
                    val prevExIndex = routine.exercises.indexOf(lastEx)
                    if (prevExIndex >= 0 && prevExIndex !in skippedIndices) {
                        return prevExIndex to (lastEx.setReps.size - 1)
                    }
                }
            }
            return null
        }

        // 2. Standard Linear Logic
        if (currentExIndex !in skippedIndices && currentSetIndex > 0) {
            return currentExIndex to (currentSetIndex - 1)
        }

        for (prevExIndex in (currentExIndex - 1) downTo 0) {
            if (prevExIndex !in skippedIndices) {
                val prevEx = routine.exercises[prevExIndex]
                return prevExIndex to (prevEx.setReps.size - 1)
            }
        }

        return null
    }

    /**
     * Check if there is a next step in the routine from the given position.
     */
    fun hasNextStep(exerciseIndex: Int, setIndex: Int): Boolean {
        val routine = coordinator._loadedRoutine.value ?: return false
        return getNextStep(routine, exerciseIndex, setIndex) != null
    }

    /**
     * Check if there is a previous step in the routine from the given position.
     */
    fun hasPreviousStep(exerciseIndex: Int, setIndex: Int): Boolean {
        val routine = coordinator._loadedRoutine.value ?: return false
        return getPreviousStep(routine, exerciseIndex, setIndex) != null
    }

    /**
     * Calculate the name of the next exercise/set for display during rest.
     */
    internal fun calculateNextExerciseName(isSingleExercise: Boolean, currentExercise: RoutineExercise?, routine: Routine?): String {
        if (isSingleExercise || currentExercise == null) {
            return currentExercise?.exercise?.name ?: "Next Set"
        }

        if (routine == null) return "Next Set"

        // Use getNextStep for superset-aware navigation (fixes Issue #193)
        val nextStep = getNextStep(routine, coordinator._currentExerciseIndex.value, coordinator._currentSetIndex.value)
        if (nextStep == null) {
            return "Routine Complete"
        }

        val (nextExIndex, nextSetIndex) = nextStep
        val nextExercise = routine.exercises.getOrNull(nextExIndex)

        return if (nextExercise != null) {
            "${nextExercise.exercise.name} - Set ${nextSetIndex + 1}"
        } else {
            "Routine Complete"
        }
    }

    /**
     * Check if current exercise is the last one in the routine.
     */
    internal fun calculateIsLastExercise(isSingleExercise: Boolean, currentExercise: RoutineExercise?, routine: Routine?): Boolean {
        if (isSingleExercise) {
            return coordinator._currentSetIndex.value >= (currentExercise?.setReps?.size ?: 1) - 1
        }
        if (routine == null) return false
        return getNextStep(
            routine = routine,
            currentExIndex = coordinator._currentExerciseIndex.value,
            currentSetIndex = coordinator._currentSetIndex.value,
        ) == null
    }

    // ===== Issue #1018: session-only "Add Exercise" from the terminal set summary =====

    /**
     * Append one extra exercise to the **in-memory loaded routine** for the current workout
     * session only (the signed-off "Add Exercise" flow on the terminal set summary).
     *
     * Hard guards — refuses (one `Logger.d`, returns false) unless the user is on a real
     * routine's `SetSummary`, the routine is not a `temp_single_` / Just Lift session, the
     * routine flow is not `Complete`, and the current successor is null (live [getNextStep]
     * on the pre-append routine; the engine-cache half of the terminal check is the rebind
     * below). `DefaultWorkoutSessionManager` additionally refuses while
     * `proceedFromSummaryInProgress` is set.
     *
     * The row is normalized before write: a fresh `id` via [generateUUID] even if the editor
     * sheet returned one, `supersetId = null`, `orderInSuperset = 0`, and
     * `orderIndex = max(existing exercise.orderIndex, existing superset.orderIndex) + 1` so
     * [getNextStep]'s `exercises.indexOf` agrees with the flat index the rebind stores. It is
     * appended at the end (never inserted into the superset just finished) and no `Superset`
     * is created.
     *
     * The append and the `cachedTransitionNavigation.nextStep` successor rebind commit
     * together or not at all: the rebind runs first and, when it refuses (a non-null
     * successor is already cached), neither the routine nor the cache changes.
     *
     * Never calls [saveRoutine] / [updateRoutine] — the saved routine template is not
     * written. `currentRoutineId` / `currentRoutineSessionId` stay untouched and the loaded
     * routine keeps its original id, so per-set persistence, totals, sync and auto-backup
     * pick the extra sets up as ordinary session rows.
     */
    fun appendExerciseToActiveSession(exercise: RoutineExercise): Boolean {
        val workoutState = coordinator._workoutState.value
        if (workoutState !is WorkoutState.SetSummary) {
            Logger.d { "SESSION_APPEND: refused - workoutState is $workoutState, expected SetSummary" }
            return false
        }
        val routine = coordinator._loadedRoutine.value
        if (routine == null) {
            Logger.d { "SESSION_APPEND: refused - no loaded routine" }
            return false
        }
        if (routine.id.startsWith(DefaultWorkoutSessionManager.TEMP_SINGLE_EXERCISE_PREFIX)) {
            Logger.d { "SESSION_APPEND: refused - temporary single-exercise routine (${routine.id})" }
            return false
        }
        if (coordinator._workoutParameters.value.isJustLift) {
            Logger.d { "SESSION_APPEND: refused - Just Lift session" }
            return false
        }
        if (coordinator._routineFlowState.value is RoutineFlowState.Complete) {
            Logger.d { "SESSION_APPEND: refused - routine flow already Complete" }
            return false
        }
        val currentSuccessor = getNextStep(
            routine,
            coordinator._currentExerciseIndex.value,
            coordinator._currentSetIndex.value,
        )
        if (currentSuccessor != null) {
            Logger.d { "SESSION_APPEND: refused - current summary is not terminal (successor=$currentSuccessor)" }
            return false
        }

        val normalized = exercise.copy(
            id = generateUUID(),
            supersetId = null,
            orderInSuperset = 0,
            orderIndex = maxOf(
                routine.exercises.maxOfOrNull { it.orderIndex } ?: 0,
                routine.supersets.maxOfOrNull { it.orderIndex } ?: 0,
            ) + 1,
        )
        val updated = routine.copy(exercises = routine.exercises + normalized)

        // The cache rebind must land before the routine mutation is published, and both
        // commit together: a refused rebind leaves the cache and the routine untouched.
        if (!lifecycleDelegate.rebindTerminalSuccessor(updated.exercises.lastIndex)) {
            Logger.d { "SESSION_APPEND: refused - cached successor rebind rejected" }
            return false
        }
        lifecycleDelegate.mutateConfigurationInputs {
            coordinator._loadedRoutine.value = updated
        }
        Logger.d {
            "SESSION_APPEND: appended '${normalized.exercise.name}' " +
                "(flatIndex=${updated.exercises.lastIndex}, orderIndex=${normalized.orderIndex}) " +
                "for this session only; saved routine untouched"
        }
        return true
    }

    // ===== Routine CRUD =====

    fun getRoutineById(routineId: String): Routine? = coordinator._routines.value.find { it.id == routineId }

    fun saveRoutine(routine: Routine) {
        scope.launch {
            try {
                val activeProfileId = userProfileRepository.activeProfile.value?.id ?: "default"
                val routineWithProfile = routine.copy(profileId = activeProfileId)
                workoutRepository.saveRoutine(routineWithProfile)
                Logger.d { "ROUTINE_SAVE: Saved routine '${routineWithProfile.name}' (id=${routineWithProfile.id}, profileId=${routineWithProfile.profileId})" }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Logger.e(e) { "ROUTINE_SAVE: Failed to save routine '${routine.name}' (id=${routine.id}, profileId=${routine.profileId})" }
            }
        }
    }

    fun updateRoutine(routine: Routine) {
        scope.launch {
            try {
                val activeProfileId = userProfileRepository.activeProfile.value?.id ?: "default"
                val routineWithProfile = routine.copy(profileId = activeProfileId)
                workoutRepository.updateRoutine(routineWithProfile)
                Logger.d { "ROUTINE_SAVE: Updated routine '${routineWithProfile.name}' (id=${routineWithProfile.id}, profileId=${routineWithProfile.profileId})" }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Logger.e(e) { "ROUTINE_SAVE: Failed to update routine '${routine.name}' (id=${routine.id})" }
            }
        }
    }

    fun deleteRoutine(routineId: String) {
        scope.launch {
            try {
                workoutRepository.deleteRoutine(routineId)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Logger.e(e) { "ROUTINE_SAVE: Failed to delete routine (id=$routineId)" }
            }
        }
    }

    /**
     * Save a routine to a specific profile, bypassing active profile injection.
     * Used for cross-profile copy operations.
     */
    fun saveRoutineToProfile(routine: Routine, targetProfileId: String) {
        scope.launch {
            try {
                val routineWithProfile = routine.copy(profileId = targetProfileId)
                workoutRepository.saveRoutine(routineWithProfile)
                Logger.d { "ROUTINE_SAVE: Saved routine '${routine.name}' to profile $targetProfileId" }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Logger.e(e) { "ROUTINE_SAVE: Failed to save routine '${routine.name}' to profile $targetProfileId" }
            }
        }
    }

    /**
     * Move routines to a different profile (changes profile_id in-place).
     */
    fun moveRoutinesToProfile(routineIds: Set<String>, targetProfileId: String) {
        scope.launch {
            try {
                routineIds.forEach { id ->
                    workoutRepository.moveRoutineToProfile(id, targetProfileId)
                }
                Logger.d { "ROUTINE_MOVE: Moved ${routineIds.size} routines to profile $targetProfileId" }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Logger.e(e) { "ROUTINE_MOVE: Failed to move routines to profile $targetProfileId" }
            }
        }
    }

    /**
     * Batch delete multiple routines (for multi-select feature)
     */
    fun deleteRoutines(routineIds: Set<String>) {
        scope.launch {
            try {
                routineIds.forEach { id ->
                    workoutRepository.deleteRoutine(id)
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Logger.e(e) { "Failed to delete routines $routineIds" }
            }
        }
    }

    // ===== Routine Group CRUD =====

    fun createGroup(name: String) {
        scope.launch {
            try {
                val repo = groupRepo ?: return@launch
                val group = RoutineGroup(
                    id = generateUUID(),
                    name = name,
                    profileId = userProfileRepository.activeProfile.value?.id ?: "default",
                    orderIndex = coordinator._routineGroups.value.size,
                    createdAt = currentTimeMillis(),
                )
                repo.saveRoutineGroup(group)
                Logger.d { "ROUTINE_GROUPS: Created group '${group.name}' (${group.id})" }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Logger.e(e) { "ROUTINE_GROUPS: Failed to create group '$name'" }
            }
        }
    }

    fun renameGroup(groupId: String, newName: String) {
        scope.launch {
            try {
                val repo = groupRepo ?: return@launch
                val existing = coordinator._routineGroups.value.find { it.id == groupId } ?: return@launch
                repo.updateRoutineGroup(existing.copy(name = newName))
                Logger.d { "ROUTINE_GROUPS: Renamed group '$groupId' to '$newName'" }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Logger.e(e) { "ROUTINE_GROUPS: Failed to rename group '$groupId'" }
            }
        }
    }

    fun deleteGroup(groupId: String) {
        scope.launch {
            try {
                val repo = groupRepo ?: return@launch
                repo.deleteRoutineGroup(groupId)
                Logger.d { "ROUTINE_GROUPS: Deleted group '$groupId' (routines become ungrouped via ON DELETE SET NULL)" }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Logger.e(e) { "ROUTINE_GROUPS: Failed to delete group '$groupId'" }
            }
        }
    }

    fun moveRoutinesToGroup(routineIds: Set<String>, groupId: String?) {
        scope.launch {
            try {
                val repo = groupRepo ?: return@launch
                routineIds.forEach { id ->
                    repo.moveRoutineToGroup(id, groupId)
                }
                Logger.d { "ROUTINE_GROUPS: Moved ${routineIds.size} routine(s) to group=${groupId ?: "ungrouped"}" }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Logger.e(e) { "ROUTINE_GROUPS: Failed to move routines $routineIds to group=$groupId" }
            }
        }
    }

    // ===== Routine Loading =====

    /**
     * Resolve PR percentage weights to absolute values for all exercises in a routine.
     */
    private suspend fun resolveRoutineWeights(
        routine: Routine,
        publish: suspend (RoutineWeightFailure?) -> Boolean,
    ): Routine? {
        val resolvedExercises = routine.exercises.map { exercise ->
            if (exercise.usePercentOfPR) {
                val resolved = resolveWeightsUseCase(exercise, exercise.programMode, routine.profileId)
                if (!resolved.isAvailable) {
                    val message = "Cannot start ${exercise.exercise.name}: ${resolved.fallbackReason}. Add an estimated 1RM or edit the routine to use a manual weight."
                    Logger.w { message }
                    publish(RoutineWeightFailure(
                        routine.id, exercise.exercise.name, exercise.effectiveScalingBasis,
                        resolved.fallbackReason ?: "No scaling source is available",
                    ))
                    return null
                }
                if (resolved.fallbackReason != null) {
                    Logger.w { "PR weight fallback for ${exercise.exercise.name}: ${resolved.fallbackReason}" }
                } else if (resolved.isFromPR) {
                    Logger.d {
                        "Resolved ${exercise.exercise.name} weight from PR: ${resolved.percentOfPR}% of ${resolved.usedPR}kg = ${resolved.baseWeight}kg"
                    }
                }
                // Issue #357: Log per-set weights for debugging PR% scaling
                Logger.d(tag = "RoutineFlowManager") {
                    "Issue #357: ${exercise.exercise.name} resolved setWeights=${resolved.setWeights} (${resolved.setWeights.size} sets), " +
                        "setReps=${exercise.setReps} (${exercise.setReps.size} sets), baseWeight=${resolved.baseWeight}kg"
                }
                exercise.copy(
                    weightPerCableKg = resolved.baseWeight,
                    setWeightsPerCableKg = resolved.setWeights,
                )
            } else {
                exercise
            }
        }
        if (!publish(null)) return null
        return routine.copy(exercises = resolvedExercises)
    }

    private fun publishWeightFailureIfCurrent(
        stillCurrent: () -> Boolean,
        failure: RoutineWeightFailure?,
    ): Boolean = lifecycleDelegate.captureConfigurationInputs {
        if (!stillCurrent()) false else {
            coordinator._routineWeightFailure.value = failure
            true
        }
    }.value

    /** A valid recovery can be temporarily blocked by missing weight data, not corrupt. */
    internal class RecoveryWeightsUnavailableException : Exception()

    internal suspend fun prepareRoutineForRecovery(
        routine: Routine,
        exerciseIndex: Int,
        setIndex: Int,
        launchOrigin: RoutineLaunchOrigin,
        cycleId: String?,
        cycleDayNumber: Int?,
        publicationStillCurrent: suspend () -> Boolean = { true },
        publishWeightFailure: suspend (RoutineWeightFailure?) -> Boolean = { failure ->
            if (!publicationStillCurrent()) false else publishWeightFailureIfCurrent({ true }, failure)
        },
    ): RoutineRecoveryPreparation? {
        if (routine.exercises.isEmpty() || exerciseIndex < 0 || setIndex < 0) return null
        val resolvedRoutine = normalizeExerciseOrder(resolveRoutineWeights(routine, publishWeightFailure) ?: throw RecoveryWeightsUnavailableException())
        val exercise = resolvedRoutine.exercises.getOrNull(exerciseIndex) ?: return null
        if (setIndex !in exercise.setReps.indices) return null
        val programmedBaseWeightPerCableKg = RoutineSetWeightResolver(
            RoutineSetWeightRequest(
                exercise = exercise,
                setIndex = setIndex,
                currentPrKg = null,
            ),
        )
        if (!programmedBaseWeightPerCableKg.isFinite() || programmedBaseWeightPerCableKg < 0f) return null
        val configuredReps = exercise.setReps[setIndex]
        val semanticSetType = if (exercise.isAmrapSet(setIndex)) {
            SetType.AMRAP
        } else {
            SetType.STANDARD
        }
        val isTimedCable = !exercise.exercise.isBodyweight && exercise.executionTimedDurationSeconds != null
        val targetReps = configuredReps.takeUnless {
            semanticSetType == SetType.AMRAP || isTimedCable || exercise.exercise.isBodyweight
        }
        return RoutineRecoveryPreparation(
            resolvedRoutine = resolvedRoutine,
            sourceExercise = exercise,
            sourceExerciseIndex = exerciseIndex,
            sourceSetIndex = setIndex,
            semanticSetType = semanticSetType,
            targetReps = targetReps,
            programmedBaseWeightPerCableKg = programmedBaseWeightPerCableKg,
            rackSelection = resolveDefaultRackSelection(
                exercise = exercise,
                programmedWeightPerCableKg = programmedBaseWeightPerCableKg,
            ),
            launchOrigin = launchOrigin,
            cycleId = cycleId,
            cycleDayNumber = cycleDayNumber,
        )
    }

    /**
     * Issue #334: Normalize exercise ordering so superset members are contiguous.
     * Existing routines saved before the editor fix may have scattered superset
     * exercises in the flat list, which breaks getNextStep() Phase C navigation.
     * This heals the data at load time using the same getItems().flatMap pattern
     * the editor now uses.
     */
    private fun normalizeExerciseOrder(routine: Routine): Routine {
        val validSupersetIds = routine.supersets.mapTo(mutableSetOf()) { it.id }
        val reordered = routine.getItems().flatMap { item ->
            when (item) {
                is RoutineItem.Single -> {
                    val ex = item.exercise
                    listOf(
                        if (ex.supersetId != null && ex.supersetId !in validSupersetIds) {
                            ex.copy(supersetId = null, orderInSuperset = 0)
                        } else {
                            ex
                        },
                    )
                }

                is RoutineItem.SupersetItem ->
                    item.superset.exercises.sortedBy { it.orderInSuperset }
            }
        }
        // Fast path: skip copy if exercises (including healed superset references) already match
        if (reordered == routine.exercises) return routine

        Logger.w { "HEAL: Routine '${routine.name}' had non-contiguous or orphaned superset exercises — normalizing" }
        val reindexed = reordered.mapIndexed { index, ex -> ex.copy(orderIndex = index) }
        val normalizedSupersets = routine.supersets.mapNotNull { superset ->
            val minOrder = reindexed
                .filter { it.supersetId == superset.id }
                .minOfOrNull { it.orderIndex }
            minOrder?.let { superset.copy(orderIndex = it) }
        }
        return routine.copy(exercises = reindexed, supersets = normalizedSupersets)
    }

    /**
     * Internal function to load a routine after weights have been resolved.
     */
    private fun resetSessionBodyweightStateForRoutine(routine: Routine) {
        coordinator._sessionBodyweightState.value = SessionBodyweightState(
            routineHasBodyweight = routine.exercises.any { it.exercise.isBodyweight },
            promptHandled = false,
            sessionBodyWeightKg = null,
            lastAction = null,
        )
    }

    private fun clearSessionBodyweightState() {
        coordinator._sessionBodyweightState.value = SessionBodyweightState()
    }

    /**
     * Issue #1392 (P5 propagation, integration-model §4): copy the per-exercise
     * power-loss target config into the `coordinator.powerLossRuntimeSettings`
     * runtime seam wherever WorkoutParameters are generated — initial, next
     * set/exercise, adjusted/retry and transition paths. Unsupported timed and
     * bodyweight paths resolve to inert REP_TARGET; POWER never arms from an
     * unknown or excluded mode.
     */
    private fun publishPowerLossRuntimeSettings(exercise: RoutineExercise, savedNominalReps: Int?) {
        coordinator.updatePowerLossSettings(
            powerLossRuntimeSettingsFor(
                config = powerLossExecutionConfig(
                    config = exercise.powerLoss,
                    isTimed = exercise.duration != null,
                    isBodyweight = exercise.exercise.isBodyweight,
                ),
                mode = exercise.programMode,
                isJustLiftExecutionStyle = false,
                savedNominalReps = savedNominalReps,
            ),
        )
    }

    private fun loadRoutineInternal(
        routine: Routine,
        resumeLaunchOrigin: RoutineLaunchOrigin? = null,
        resumeCycleId: String? = null,
        resumeCycleDayNumber: Int? = null,
        continuation: ManualResumeContinuation? = null,
        publicationStillCurrent: (() -> Boolean)? = null,
    ): Boolean {
        val normalized = normalizeExerciseOrder(routine)
        // Load parameters from first exercise (matching parent repo behavior)
        val firstExercise = normalized.exercises.firstOrNull() ?: return false
        val rackSelection = resolveDefaultRackSelection(firstExercise)
        val firstSetReps = firstExercise.setReps.firstOrNull() // Can be null for AMRAP sets
        // Loading a routine starts a new logical run; never inherit an overlay from a prior session.
        val firstSetWeight = RoutineSetWeightResolver(
            RoutineSetWeightRequest(exercise = firstExercise, setIndex = 0, currentPrKg = null),
        )

        // Only bodyweight exercises should have warmupReps = 0
        val isFirstBodyweight = firstExercise.exercise.isBodyweight

        // Issue #203: Fallback to exercise-level isAMRAP flag for legacy ExerciseEditDialog compatibility.
        // Legacy "Last set AMRAP" applies only on the last set (set 0 when this exercise has one set).
        val firstIsAMRAP = firstExercise.isAmrapSet(0)

        val params = WorkoutParameters(
            programMode = firstExercise.programMode,
            echoLevel = firstExercise.getEchoLevelForSet(0),
            eccentricLoad = firstExercise.eccentricLoad,
            reps = firstSetReps ?: 0, // AMRAP sets have null reps, use 0 as placeholder
            weightPerCableKg = firstSetWeight,
            progressionRegressionKg = firstExercise.progressionKg,
            isJustLift = false, // CRITICAL: Routines are NOT just lift mode
            useAutoStart = false,
            stopAtTop = firstExercise.stopAtTop,
            warmupReps = if (isFirstBodyweight) 0 else Constants.DEFAULT_WARMUP_REPS,
            isAMRAP = firstIsAMRAP, // Issue #203: Check both per-set (null reps) and exercise-level flag
            selectedExerciseId = firstExercise.exercise.id,
            stallDetectionEnabled = firstExercise.stallDetectionEnabled,
            repCountTiming = firstExercise.repCountTiming,
            // Issue #1392 (P5 propagation): the generated parameters carry the
            // per-exercise power-loss target config (inert on timed/bodyweight).
            powerLoss = powerLossExecutionConfig(
                config = firstExercise.powerLoss,
                isTimed = firstExercise.duration != null,
                isBodyweight = isFirstBodyweight,
            ),
        )
        val hasVariableWarmups = firstExercise.warmupSets.isNotEmpty() && !isFirstBodyweight

        val publish: () -> Unit = {
            publishRoutineRunIdentity(normalized, continuation, cleanReplacedRun = publicationStillCurrent != null || coordinator.currentRoutineSessionId != null)
            if (resumeLaunchOrigin != null) {
                coordinator.routineLaunchOrigin = resumeLaunchOrigin
                if (continuation != null || resumeLaunchOrigin != RoutineLaunchOrigin.DAILY_ROUTINES) {
                    coordinator.activeCycleId = resumeCycleId
                    coordinator.activeCycleDayNumber = resumeCycleDayNumber
                }
            }
            if (coordinator._routineFlowState.value is RoutineFlowState.Overview) {
                coordinator._routineFlowState.value = RoutineFlowState.NotInRoutine
            }
            coordinator.clearActiveRackSelection()
            resetSessionBodyweightStateForRoutine(normalized)
            coordinator._loadedRoutine.value = normalized
            coordinator._currentExerciseIndex.value = 0
            coordinator._currentSetIndex.value = 0
            coordinator._skippedExercises.value = emptySet()
            coordinator._completedExercises.value = emptySet()
            coordinator._completedRoutineSetKeys.value = emptySet()
            coordinator._weightAdjustmentRecommendation.value = null
            coordinator.bodyweightSetsCompletedInRoutine = 0
            coordinator._selectedBodyweightVariants.value = emptyMap()
            coordinator.bodyweightCompletionVariantOverride = null
            coordinator.previousExerciseWasBodyweight = false
            coordinator._workoutState.value = WorkoutState.Idle
            publishRackSelection(rackSelection)
            coordinator._currentWarmupSetIndex.value = if (hasVariableWarmups) 0 else -1
            coordinator.preWarmupWorkingParameters = null
            coordinator._userAdjustedWeightDuringRest = false
            coordinator._workoutParameters.value = params.withPublishedRackSelection(
                coordinator._workoutParameters.value,
            )
            // Issue #1392 (P5 propagation): initial path — the first exercise's
            // power-loss target config seeds the runtime seam with the routine.
            publishPowerLossRuntimeSettings(
                firstExercise,
                savedNominalReps = if (firstIsAMRAP) null else firstSetReps ?: firstExercise.reps,
            )
        }
        val published = if (publicationStillCurrent == null) {
            lifecycleDelegate.mutateConfigurationInputs(publish)
            true
        } else {
            lifecycleDelegate.mutateConfigurationInputsIf(publicationStillCurrent) {
                pendingOverview = null
                publish()
            }
        }
        if (hasVariableWarmups) {
            Logger.d(tag = "RoutineFlowManager") { "Phase 35C: First exercise has ${firstExercise.warmupSets.size} warm-up sets" }
        }
        return published
    }

    /**
     * Issue #534: Pre-seed the rack snapshot for a routine exercise that is about to
     * enter the live-set (SetReady / PreSet) screen, AND recompute the
     * `currentRackLoadAdjustment` so that the live-set "Effective load" formula and the
     * `Enter bodyweight reps` modal both see the configured vest / counterweight mass
     * (previously only the active rack IDs were written, leaving the adjustment empty
     * and the body-weight effective load off by the vest mass).
     *
     * Uses the exercise's own `weightPerCableKg` as the adjustment's
     * `programmedWeightPerCableKg` input rather than the coordinator's currently stored
     * workout parameters. The coordinator mirror can still hold the PREVIOUS set's or
     * PREVIOUS routine's programmed weight during the SetReady-entry transition; passing
     * the exercise's weight keeps the adjustment consistent with what will be sent to
     * the BLE machine at `startWorkout` time.
     *
     * Mirrors the work done by [ActiveSessionEngine.updateActiveRackSelection] on the
     * mid-flow toggle path; this one runs at SetReady entry for every routine-driven
     * navigation (loadRoutine, enterSetReady, enterSetReadyWithAdjustments).
     */
    private fun resolveDefaultRackSelection(
        exercise: RoutineExercise,
        programmedWeightPerCableKg: Float = exercise.weightPerCableKg,
    ): RoutineRackSelectionSnapshot {
        val distinctIds = exercise.defaultRackItemIds
            .filter { it.isNotBlank() }
            .distinct()
        val resolvedItems = equipmentRackRepository.rackItems.value
            .filter { it.enabled && it.id in distinctIds }
        val physicalCableCount = exercise.exercise.preferredCableCount ?: 1
        val adjustment = applyEquipmentRackLoadUseCase.calculate(
            programmedWeightPerCableKg = programmedWeightPerCableKg,
            physicalCableCount = physicalCableCount,
            selectedItems = resolvedItems,
            isEchoMode = exercise.programMode is ProgramMode.Echo,
            validatorMinimumPerCableKg = Constants.DEFAULT_WEIGHT_INCREMENT_KG,
            behaviorOverrides = exercise.rackBehaviorOverrides,
        )
        val itemsJson = rackJson.encodeToString(
            ListSerializer(serializer<RackItem>()),
            resolvedItems,
        )
        return RoutineRackSelectionSnapshot(
            itemIds = distinctIds.toList(),
            behaviorOverrides = exercise.rackBehaviorOverrides.toMap(),
            adjustment = adjustment,
            itemsJson = itemsJson,
        )
    }

    private fun publishRackSelection(snapshot: RoutineRackSelectionSnapshot) {
        coordinator._activeRackBehaviorOverrides.value = snapshot.behaviorOverrides
        coordinator.setActiveRackSelection(
            itemIds = snapshot.itemIds,
            precomputedAdjustment = snapshot.adjustment,
            precomputedItemsJson = snapshot.itemsJson,
        )
    }

    private fun applyDefaultRackSelectionForExercise(exercise: RoutineExercise) {
        val snapshot = resolveDefaultRackSelection(exercise)
        lifecycleDelegate.mutateConfigurationInputs { publishRackSelection(snapshot) }
    }

    private fun WorkoutParameters.withPublishedRackSelection(published: WorkoutParameters): WorkoutParameters = copy(
        activeRackItemIds = published.activeRackItemIds,
        externalAddedLoadKg = published.externalAddedLoadKg,
        counterweightKg = published.counterweightKg,
    )

    private fun supersedeConfigurationInputIntent() {
        lifecycleDelegate.mutateConfigurationInputs { pendingOverview = null }
    }

    private class RoutineReplacementRequest(val epoch: Long)

    // Read/write only inside the configuration mutation guard that also accepts overview launches.
    private var pendingOverview: RoutineReplacementRequest? = null

    private fun beginRoutineReplacement(): RoutineReplacementRequest {
        routineEffortCompletion?.hide()
        lateinit var request: RoutineReplacementRequest
        lifecycleDelegate.mutateConfigurationInputs {
            request = RoutineReplacementRequest(lifecycleDelegate.captureConfigurationInputs { Unit }.configurationInputEpoch)
            pendingOverview = request
        }
        return request
    }

    // Called under the same guard as publication, so no newer input can interleave.
    private fun replacementIsCurrent(request: RoutineReplacementRequest): Boolean =
        pendingOverview === request &&
            lifecycleDelegate.captureConfigurationInputs { Unit }.configurationInputEpoch == request.epoch

    // Called while the configuration guard is held by retry recovery publication.
    internal fun hasCurrentRoutineReplacement(): Boolean =
        pendingOverview?.let(::replacementIsCurrent) == true

    private fun finishRoutineReplacement(request: RoutineReplacementRequest) {
        lifecycleDelegate.captureConfigurationInputs {
            if (pendingOverview === request) pendingOverview = null
        }
    }

    fun loadRoutine(routine: Routine) {
        if (routine.exercises.isEmpty()) {
            Logger.w { "Cannot load routine with no exercises" }
            return
        }
        val request = beginRoutineReplacement()

        scope.launch {
            try {
                val resolvedRoutine = resolveRoutineWeights(routine) { failure -> publishWeightFailureIfCurrent({ replacementIsCurrent(request) }, failure) } ?: return@launch
                currentCoroutineContext().ensureActive()
                loadRoutineInternal(resolvedRoutine, resumeLaunchOrigin = RoutineLaunchOrigin.DAILY_ROUTINES, publicationStillCurrent = { replacementIsCurrent(request) })
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Logger.e(e) { "Failed to load routine ${routine.id}" }
            }
        }.invokeOnCompletion { finishRoutineReplacement(request) }
    }

    /**
     * Issue #2 Fix: Suspend version of loadRoutine that completes only after routine
     * is fully loaded, including PR-based weight resolution.
     *
     * Use this when you need to ensure the routine is loaded before starting a workout,
     * e.g., in SingleExerciseScreen where ensureConnection might fire immediately.
     */
    suspend fun loadRoutineAsync(routine: Routine): Boolean {
        if (routine.exercises.isEmpty()) {
            Logger.w { "Cannot load routine with no exercises" }
            return false
        }
        val request = beginRoutineReplacement()

        try {
            val resolvedRoutine = resolveRoutineWeights(routine) { failure -> publishWeightFailureIfCurrent({ replacementIsCurrent(request) }, failure) } ?: return false
            currentCoroutineContext().ensureActive()
            return loadRoutineInternal(resolvedRoutine, resumeLaunchOrigin = RoutineLaunchOrigin.DAILY_ROUTINES, publicationStillCurrent = { replacementIsCurrent(request) })
        } finally {
            finishRoutineReplacement(request)
        }
    }

    internal suspend fun loadRoutineForResumeAsync(
        routine: Routine,
        launchOrigin: RoutineLaunchOrigin,
        cycleId: String?,
        cycleDayNumber: Int?,
        continuation: ManualResumeContinuation? = null,
        reportUnavailable: Boolean = false,
        publicationStillCurrent: () -> Boolean,
    ): Boolean {
        if (routine.exercises.isEmpty() || !publicationStillCurrent()) {
            return false
        }
        val epoch = continuation?.let { lifecycleDelegate.captureConfigurationInputs { Unit }.configurationInputEpoch }
        var unavailable = false
        val resolvedRoutine = resolveRoutineWeights(routine) { failure ->
            val published = publishWeightFailureIfCurrent(publicationStillCurrent, failure)
            if (published && failure != null) unavailable = true
            published
        } ?: run {
            if (unavailable && reportUnavailable) throw RecoveryWeightsUnavailableException()
            return false
        }
        currentCoroutineContext().ensureActive()
        return publicationStillCurrent() && loadRoutineInternal(
            routine = resolvedRoutine,
            resumeLaunchOrigin = launchOrigin,
            resumeCycleId = cycleId,
            resumeCycleDayNumber = cycleDayNumber,
            continuation = continuation,
            publicationStillCurrent = {
                publicationStillCurrent() && (continuation == null ||
                    (lifecycleDelegate.captureConfigurationInputs { Unit }.configurationInputEpoch == epoch &&
                        manualContinuationStillOwned(continuation, resolvedRoutine)))
            },
        )
    }

    // Called under the configuration guard, immediately before publishing routine and run together.
    private fun manualContinuationStillOwned(continuation: ManualResumeContinuation, routine: Routine): Boolean {
        val profile = userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready ?: return false
        val loaded = coordinator._loadedRoutine.value
        val sessionId = coordinator.currentRoutineSessionId
        val routineId = coordinator.currentRoutineId
        return continuation.profileId == profile.profile.id && continuation.profileId == routine.profileId &&
            continuation.routineId == routine.id && continuation.routineSessionId.isNotBlank() &&
            (sessionId == null || sessionId == continuation.routineSessionId) &&
            (routineId == null || routineId == continuation.routineId) &&
            (loaded == null || (loaded.id == routine.id && loaded.profileId == routine.profileId)) &&
            coordinator._workoutState.value == WorkoutState.Idle && !hasCurrentRoutineReplacement()
    }

    private fun publishRoutineRunIdentity(routine: Routine, continuation: ManualResumeContinuation?, cleanReplacedRun: Boolean = false) {
        // During RESET the outgoing run remains visible until guarded start assigns the
        // different routine a fresh session. A same-routine reload must still clear it.
        val outgoing = coordinator._loadedRoutine.value
        if (continuation == null && outgoing != null && outgoing.id == coordinator.currentRoutineId &&
            outgoing.id != routine.id && outgoing.profileId == routine.profileId &&
            lifecycleDelegate.hasOwnedResetTeardown(routine.profileId)
        ) return

        if (continuation == null && cleanReplacedRun) lifecycleDelegate.beginRoutineAbandonmentRuntimeCleanup()
        coordinator.currentRoutineId = continuation?.routineId
        coordinator.currentRoutineSessionId = continuation?.routineSessionId
        coordinator.currentRoutineName = if (continuation == null) null else routine.name
    }

    /**
     * Enter routine overview mode.
     */
    fun enterRoutineOverview(routine: Routine) = requestRoutineOverview(routine, null)

    /**
     * Enter routine overview with a one-shot launch modifier applied after PR% weights resolve.
     */
    fun enterRoutineOverview(routine: Routine, modifier: AppliedRoutineModifier) = requestRoutineOverview(routine, modifier)

    private fun requestRoutineOverview(routine: Routine, modifier: AppliedRoutineModifier?) {
        val request = beginRoutineReplacement()
        scope.launch {
            try {
                enterRoutineOverviewForRequest(routine, modifier, request)
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Logger.e(e) { "Failed to enter routine overview for ${routine.id}" }
            }
        }.invokeOnCompletion { finishRoutineReplacement(request) }
    }

    suspend fun enterRoutineOverviewAsync(routine: Routine, modifier: AppliedRoutineModifier? = null): Boolean {
        val request = beginRoutineReplacement()
        return try {
            lifecycleDelegate.captureConfigurationInputs {
                if (replacementIsCurrent(request)) coordinator._routineOverviewFailure.value = false
            }
            enterRoutineOverviewForRequest(routine, modifier, request)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Logger.e(e) { "Failed to enter routine overview for ${routine.id}" }
            lifecycleDelegate.captureConfigurationInputs {
                if (replacementIsCurrent(request)) coordinator._routineOverviewFailure.value = true
            }
            false
        } finally {
            finishRoutineReplacement(request)
        }
    }

    private suspend fun enterRoutineOverviewForRequest(routine: Routine, modifier: AppliedRoutineModifier?, request: RoutineReplacementRequest): Boolean {
        val resolvedRoutine = resolveRoutineWeights(routine) { failure -> publishWeightFailureIfCurrent({ replacementIsCurrent(request) }, failure) } ?: return false
        val adjustedRoutine = modifier?.let { applyRoutineModifierUseCase(resolvedRoutine, it, resolvedRoutine.profileId) } ?: resolvedRoutine
        currentCoroutineContext().ensureActive()
        if (!replacementIsCurrent(request)) return false
        return enterRoutineOverviewInternal(adjustedRoutine, request)
    }

    private fun enterRoutineOverviewInternal(routine: Routine, request: RoutineReplacementRequest): Boolean {
        val normalized = normalizeExerciseOrder(routine)
        // Issue #356: Initialize warm-up state for the first exercise
        val firstExercise = normalized.exercises.firstOrNull()
        val isFirstBodyweight = firstExercise?.exercise?.isBodyweight ?: false
        val warmupExercise = firstExercise?.takeIf { it.warmupSets.isNotEmpty() && !isFirstBodyweight }
        val accepted = lifecycleDelegate.mutateConfigurationInputsIf({ replacementIsCurrent(request) }) {
            pendingOverview = null
            lifecycleDelegate.beginRoutineAbandonmentRuntimeCleanup()
            coordinator.routineLaunchOrigin = RoutineLaunchOrigin.DAILY_ROUTINES
            publishRoutineRunIdentity(normalized, continuation = null)
            coordinator.activeCycleId = null
            coordinator.activeCycleDayNumber = null
            resetSessionBodyweightStateForRoutine(normalized)
            coordinator._loadedRoutine.value = normalized
            coordinator._currentExerciseIndex.value = 0
            coordinator._currentSetIndex.value = 0
            coordinator._skippedExercises.value = emptySet()
            coordinator._completedExercises.value = emptySet()
            coordinator._completedRoutineSetKeys.value = emptySet()
            coordinator._weightAdjustmentRecommendation.value = null
            coordinator._workoutState.value = WorkoutState.Idle
            coordinator._routineFlowState.value = RoutineFlowState.Overview(
                routine = normalized,
                selectedExerciseIndex = 0,
            )
            coordinator._currentWarmupSetIndex.value = if (warmupExercise != null) 0 else -1
            coordinator.preWarmupWorkingParameters = null
        }
        if (accepted) warmupExercise?.let { exercise ->
            Logger.d(tag = "RoutineFlowManager") { "Issue #356: Overview init warm-up for ${exercise.exercise.name}: ${exercise.warmupSets.size} sets" }
        }
        return accepted
    }

    // ===== SetReady Navigation =====

    /**
     * Seed rack selection for an exercise without navigating to SetReady.
     * Used by the autoplay exercise-advance path in [ActiveSessionEngine.startNextSetOrExercise].
     */
    fun seedRackSelectionForExercise(exerciseIndex: Int) {
        supersedeConfigurationInputIntent()
        val routine = coordinator._loadedRoutine.value ?: return
        val exercise = routine.exercises.getOrNull(exerciseIndex) ?: return
        applyDefaultRackSelectionForExercise(exercise)
    }

    /**
     * Enter set-ready state for specific exercise and set.
     *
     * @param reinitializeWarmups when true, set 0 restarts configured variable warm-ups
     * even if [exerciseIndex] is already the current exercise (navigator restart).
     */
    fun enterSetReady(exerciseIndex: Int, setIndex: Int, reinitializeWarmups: Boolean = false) {
        supersedeConfigurationInputIntent()
        val routine = coordinator._loadedRoutine.value ?: return
        val exercise = routine.exercises.getOrNull(exerciseIndex) ?: return
        val isNewExercise = exerciseIndex != coordinator._currentExerciseIndex.value
        val setWeight = lifecycleDelegate.resolveOccurrenceSetWeight(exercise, setIndex)
        val setReps = exercise.setReps.getOrNull(setIndex) ?: exercise.reps
        val initializeWarmups = (isNewExercise || reinitializeWarmups) && setIndex == 0
        publishSetReadyState(
            exercise = exercise,
            exerciseIndex = exerciseIndex,
            setIndex = setIndex,
            defaultWeight = setWeight,
            defaultReps = setReps,
            initializeWarmups = initializeWarmups,
            callerLabel = "enterSetReady",
        )
        // Issue #357: Log weight source for PR% debugging
        val weightFromList = exercise.setWeightsPerCableKg.getOrNull(setIndex)
        Logger.d(tag = "RoutineFlowManager") {
            "Issue #357: enterSetReady weight for set $setIndex: setWeightsPerCableKg[$setIndex]=$weightFromList, " +
                "fallback weightPerCableKg=${exercise.weightPerCableKg}, using=$setWeight, " +
                "usePercentOfPR=${exercise.usePercentOfPR}, setWeights.size=${exercise.setWeightsPerCableKg.size}"
        }
    }

    /**
     * Enter SetReady state with the overview screen's edits. A null Echo setting keeps the routine's value.
     */
    fun enterSetReadyWithAdjustments(
        exerciseIndex: Int,
        setIndex: Int,
        adjustedWeight: Float,
        adjustedReps: Int,
        adjustedEchoLevel: EchoLevel? = null,
        adjustedEccentricLoad: EccentricLoad? = null,
    ) {
        supersedeConfigurationInputIntent()
        val routine = coordinator._loadedRoutine.value ?: return
        val exercise = routine.exercises.getOrNull(exerciseIndex) ?: return
        val isNewExercise = exerciseIndex != coordinator._currentExerciseIndex.value
        publishSetReadyState(
            exercise = exercise,
            exerciseIndex = exerciseIndex,
            setIndex = setIndex,
            defaultWeight = adjustedWeight,
            defaultReps = adjustedReps,
            initializeWarmups = isNewExercise && setIndex == 0,
            callerLabel = "enterSetReadyWithAdjustments",
            adjustedEchoLevel = adjustedEchoLevel,
            adjustedEccentricLoad = adjustedEccentricLoad,
        )
    }

    internal fun launchOverviewExercise(
        expectedRoutine: Routine,
        exerciseIndex: Int,
        adjustedWeight: Float,
        adjustedReps: Int,
        adjustedEchoLevel: EchoLevel?,
        adjustedEccentricLoad: EccentricLoad?,
        autoStart: Boolean,
        machineConnected: () -> Boolean,
    ): Boolean {
        val exercise = expectedRoutine.exercises.getOrNull(exerciseIndex) ?: return false
        return publishSetReadyState(
            exercise, exerciseIndex, 0, adjustedWeight, adjustedReps,
            initializeWarmups = exerciseIndex != coordinator._currentExerciseIndex.value,
            callerLabel = "launchOverviewExercise",
            isOverviewStart = true,
            adjustedEchoLevel = adjustedEchoLevel,
            adjustedEccentricLoad = adjustedEccentricLoad,
        ) {
            val overview = coordinator._routineFlowState.value as? RoutineFlowState.Overview
            pendingOverview?.let(::replacementIsCurrent) != true && overview != null && machineConnected() && overview.routine === expectedRoutine &&
                coordinator._loadedRoutine.value == expectedRoutine &&
                exerciseIndex == (if (autoStart) 0 else overview.selectedExerciseIndex)
        }
    }

    internal fun publishRecoveredRunStart(
        preparation: RoutineRecoveryPreparation,
        commit: (() -> Unit) -> Boolean,
    ): Boolean = publishSetReadyState(
        exercise = preparation.sourceExercise,
        exerciseIndex = preparation.sourceExerciseIndex,
        setIndex = preparation.sourceSetIndex,
        defaultWeight = preparation.startSelection?.weightPerCableKg ?: preparation.programmedBaseWeightPerCableKg,
        defaultReps = preparation.startSelection?.reps ?: preparation.sourceExercise.setReps[preparation.sourceSetIndex] ?: preparation.sourceExercise.reps,
        restoredProgression = preparation.startSelection?.progressionKg,
        adjustedEchoLevel = preparation.startSelection?.echoLevel,
        adjustedEccentricLoad = preparation.startSelection?.eccentricLoad,
        initializeWarmups = preparation.sourceSetIndex == 0,
        callerLabel = "resumeRoutineStart",
        commitRecovery = { publish -> commit {
            coordinator._loadedRoutine.value = preparation.resolvedRoutine
            resetSessionBodyweightStateForRoutine(preparation.resolvedRoutine)
            coordinator._completedRoutineSetKeys.value = emptySet()
            coordinator._completedExercises.value = emptySet()
            coordinator._skippedExercises.value = emptySet()
            coordinator._workoutState.value = WorkoutState.Idle
            coordinator.routineLaunchOrigin = preparation.launchOrigin
            coordinator.activeCycleId = preparation.cycleId
            coordinator.activeCycleDayNumber = preparation.cycleDayNumber
            publish()
        } },
    )

    private fun publishSetReadyState(
        exercise: RoutineExercise,
        exerciseIndex: Int,
        setIndex: Int,
        defaultWeight: Float,
        defaultReps: Int,
        initializeWarmups: Boolean,
        callerLabel: String,
        adjustedEchoLevel: EchoLevel? = null,
        adjustedEccentricLoad: EccentricLoad? = null,
        commitRecovery: ((() -> Unit) -> Boolean)? = null,
        isOverviewStart: Boolean = false,
        restoredProgression: Float? = null,
        candidateStillCurrent: () -> Boolean = { true },
    ): Boolean {
        val rackSelection = resolveDefaultRackSelection(exercise)
        val preserveRestEditedProgression = shouldPreserveRestEditedProgression()
        val defaultProgressionKg = restoredProgression ?: if (preserveRestEditedProgression) {
            coordinator._workoutParameters.value.progressionRegressionKg
        } else {
            exercise.progressionKg
        }
        val routineDefaults = PartnerSetReadyValues(
            exerciseIndex = exerciseIndex,
            setIndex = setIndex,
            exerciseId = exercise.exercise.id,
            weightPerCableKg = defaultWeight,
            reps = defaultReps,
            progressionKg = defaultProgressionKg,
            echoLevel = adjustedEchoLevel ?: exercise.getEchoLevelForSet(setIndex),
            eccentricLoad = adjustedEccentricLoad ?: exercise.eccentricLoad,
        )
        // Issue #1428: in a partner workout SetReady opens with the values of the lifter whose
        // turn it is, so one person's weights never carry into the other's set. The overlay is
        // only a preview; the partner turn advances once the publish below is accepted.
        val partnerPolicy = coordinator.partnerPolicy
        val partnerValues = partnerPolicy?.overlaySetReady(routineDefaults) ?: routineDefaults
        val weight = partnerValues.weightPerCableKg
        val reps = partnerValues.reps
        val progressionKg = partnerValues.progressionKg
        val setEchoLevel = partnerValues.echoLevel
        val eccentricLoad = partnerValues.eccentricLoad
        val startsWarmups = initializeWarmups || partnerValues.reinitializeWarmups
        val readyState = RoutineFlowState.SetReady(
            exerciseIndex = exerciseIndex,
            setIndex = setIndex,
            adjustedWeight = weight,
            adjustedReps = reps,
            adjustedProgressionKg = progressionKg,
            echoLevel = if (exercise.programMode is ProgramMode.Echo) setEchoLevel else null,
            eccentricLoadPercent = if (exercise.programMode is ProgramMode.Echo) eccentricLoad.percentage else null,
        )
        val isSetAmrap = exercise.isAmrapSet(setIndex)
        val hasVariableWarmups = startsWarmups && exercise.warmupSets.isNotEmpty() && !exercise.exercise.isBodyweight
        val nextParams = coordinator._workoutParameters.value.copy(
            programMode = exercise.programMode,
            // The rest recovery document snapshots these parameters before cable start-up.
            // Never inherit calibration reps from the previous exercise or overview.
            warmupReps = if (exercise.exercise.isBodyweight) 0 else Constants.DEFAULT_WARMUP_REPS,
            weightPerCableKg = weight,
            reps = reps,
            echoLevel = setEchoLevel,
            eccentricLoad = eccentricLoad,
            selectedExerciseId = exercise.exercise.id,
            stallDetectionEnabled = exercise.stallDetectionEnabled,
            repCountTiming = exercise.repCountTiming,
            stopAtTop = exercise.stopAtTop,
            isAMRAP = isSetAmrap,
            progressionRegressionKg = progressionKg,
            isJustLift = false,
            useAutoStart = false,
            // Issue #1392 (P5 propagation): every generated WorkoutParameters
            // carries the per-exercise power-loss target config.
            powerLoss = powerLossExecutionConfig(
                config = exercise.powerLoss,
                isTimed = exercise.duration != null,
                isBodyweight = exercise.exercise.isBodyweight,
            ),
        )
        var persistStart: (() -> Unit)? = null
        val publish: () -> Unit = {
            coordinator._currentExerciseIndex.value = exerciseIndex
            coordinator._currentSetIndex.value = setIndex
            publishRackSelection(rackSelection)
            if (!preserveRestEditedProgression) {
                coordinator._userAdjustedWeightDuringRest = false
            }
            coordinator._routineFlowState.value = readyState
            if (startsWarmups) {
                coordinator._currentWarmupSetIndex.value = if (hasVariableWarmups) 0 else -1
            }
            coordinator.preWarmupWorkingParameters = null
            coordinator._workoutParameters.value = nextParams.withPublishedRackSelection(
                coordinator._workoutParameters.value,
            )
            val freshCycle = coordinator.routineLaunchOrigin == RoutineLaunchOrigin.TRAINING_CYCLES &&
                coordinator.currentRoutineSessionId.isNullOrBlank()
            if (commitRecovery == null && (isOverviewStart || freshCycle)) {
                persistStart = lifecycleDelegate.beginRoutineRun()
            }
            // Normal and adjusted set-ready paths both publish the effective rep target.
            publishPowerLossRuntimeSettings(
                exercise,
                savedNominalReps = if (isSetAmrap) null else reps,
            )
        }

        val accepted = commitRecovery?.invoke(publish) ?: lifecycleDelegate.mutateConfigurationInputsIf(candidateStillCurrent, publish)
        if (!accepted) return false
        persistStart?.invoke()
        partnerPolicy?.takeIf { it === coordinator.partnerPolicy }?.onSetReadyPublished(routineDefaults)
        Logger.d {
            "$callerLabel: exercise=${exercise.exercise.name}, set=$setIndex, isAMRAP=$isSetAmrap, stallDetection=${exercise.stallDetectionEnabled}"
        }
        if (hasVariableWarmups) {
            Logger.d(tag = "RoutineFlowManager") { "Issue #356: $callerLabel init warm-up for ${exercise.exercise.name}: ${exercise.warmupSets.size} sets" }
        }
        clearWeightRecommendationIfNotTarget(exercise.exercise.id, setIndex)
        return true
    }

    /**
     * Update weight in set-ready state.
     */
    fun updateSetReadyWeight(weight: Float) {
        supersedeConfigurationInputIntent()
        val state = coordinator._routineFlowState.value
        if (state is RoutineFlowState.SetReady) {
            val clampedWeight = weight.coerceIn(Constants.MIN_WEIGHT_KG, Constants.MAX_WEIGHT_PER_CABLE_KG)
            lifecycleDelegate.mutateConfigurationInputs {
                coordinator._routineFlowState.value = state.copy(adjustedWeight = clampedWeight)
                coordinator._workoutParameters.value = coordinator._workoutParameters.value.copy(weightPerCableKg = clampedWeight)
            }
        }
    }

    /**
     * Update reps in set-ready state.
     */
    fun updateSetReadyReps(reps: Int) {
        supersedeConfigurationInputIntent()
        val state = coordinator._routineFlowState.value
        if (state is RoutineFlowState.SetReady && reps >= 1) {
            lifecycleDelegate.mutateConfigurationInputs {
                coordinator._routineFlowState.value = state.copy(adjustedReps = reps)
                coordinator._workoutParameters.value = coordinator._workoutParameters.value.copy(reps = reps)
                // Issue #1392 (P5 propagation): transition path — the nominal rep
                // target changed, so the runtime seam's saved nominal follows it.
                coordinator._loadedRoutine.value
                    ?.exercises?.getOrNull(state.exerciseIndex)
                    ?.let { exercise ->
                        publishPowerLossRuntimeSettings(
                            exercise,
                            savedNominalReps = if (exercise.isAmrapSet(state.setIndex)) null else reps,
                        )
                    }
            }
        }
    }

    /**
     * Update per-rep progression/regression for the upcoming set only.
     * Stored internally in kg and intentionally does not mutate RoutineExercise defaults.
     */
    fun updateSetReadyProgressionKg(valueKg: Float) {
        supersedeConfigurationInputIntent()
        val state = coordinator._routineFlowState.value
        if (state is RoutineFlowState.SetReady) {
            val clampedValue = CommandLimits.clampProgressionKg(valueKg)
            lifecycleDelegate.mutateConfigurationInputs {
                coordinator._routineFlowState.value = state.copy(adjustedProgressionKg = clampedValue)
                coordinator._workoutParameters.value = coordinator._workoutParameters.value.copy(
                    progressionRegressionKg = clampedValue,
                )
            }
        }
    }

    /**
     * Update echo level in set-ready state for Echo mode.
     */
    fun updateSetReadyEchoLevel(level: EchoLevel) {
        supersedeConfigurationInputIntent()
        val state = coordinator._routineFlowState.value
        if (state is RoutineFlowState.SetReady) {
            lifecycleDelegate.mutateConfigurationInputs {
                coordinator._routineFlowState.value = state.copy(echoLevel = level)
                coordinator._workoutParameters.value = coordinator._workoutParameters.value.copy(echoLevel = level)
            }
        }
    }

    /**
     * Update eccentric load percentage in set-ready state for Echo mode.
     */
    fun updateSetReadyEccentricLoad(percent: Int) {
        supersedeConfigurationInputIntent()
        // Only the machine's own loads are stored, so the screen shows what is sent.
        val state = coordinator._routineFlowState.value
        if (state is RoutineFlowState.SetReady) {
            val load = EccentricLoad.nearest(percent)
            lifecycleDelegate.mutateConfigurationInputs {
                coordinator._routineFlowState.value = state.copy(eccentricLoadPercent = load.percentage)
                coordinator._workoutParameters.value = coordinator._workoutParameters.value.copy(eccentricLoad = load)
            }
        }
    }

    /**
     * Start the set from set-ready state.
     * Delegates BLE and workout lifecycle to DWSM via [WorkoutLifecycleDelegate].
     */
    fun startSetFromReady() {
        val state = coordinator._routineFlowState.value
        if (state !is RoutineFlowState.SetReady) return
        val workout = coordinator._workoutState.value
        if (workout is WorkoutState.Active || workout is WorkoutState.Countdown || coordinator.workoutJob?.isActive == true) return
        supersedeConfigurationInputIntent()

        // Full reset before starting to ensure no stale state
        coordinator._weightAdjustmentRecommendation.value = null
        lifecycleDelegate.resetRepCounter()
        coordinator._repCount.value = RepCount()
        coordinator._repRanges.value = null
        resetAutoStopState()

        // Apply the adjusted values to workout parameters
        // Issue #209: Explicitly set isJustLift=false as a safety net
        lifecycleDelegate.mutateConfigurationInputs {
            coordinator._workoutParameters.value = coordinator._workoutParameters.value.copy(
                weightPerCableKg = state.adjustedWeight,
                reps = state.adjustedReps,
                progressionRegressionKg = state.adjustedProgressionKg,
                isJustLift = false,
            )
        }

        // Start the workout directly (skip countdown since user already configured on SetReady)
        lifecycleDelegate.startWorkout(skipCountdown = true)
    }

    /**
     * Return to routine overview from set-ready.
     */
    fun returnToOverview() {
        val routine = coordinator._loadedRoutine.value ?: return
        coordinator._weightAdjustmentRecommendation.value = null
        coordinator._routineFlowState.value = RoutineFlowState.Overview(
            routine = routine,
            selectedExerciseIndex = coordinator._currentExerciseIndex.value,
        )
    }

    /**
     * Exit routine flow and return to routines list.
     *
     * IMPORTANT — routineLaunchOrigin ordering contract: callers MUST read
     * [com.devil.phoenixproject.presentation.viewmodel.MainViewModel.routineExitDestination]
     * BEFORE calling this function. exitRoutineFlow() clears routineLaunchOrigin to null,
     * so reading the destination afterwards always returns the default (DailyRoutines).
     */
    fun exitRoutineFlow() {
        routineEffortCompletion?.hide()
        lifecycleDelegate.beginRoutineAbandonmentRuntimeCleanup()
        lifecycleDelegate.mutateConfigurationInputs {
            pendingOverview = null
            coordinator._routineFlowState.value = RoutineFlowState.NotInRoutine
            coordinator._loadedRoutine.value = null
            clearSessionBodyweightState()
            coordinator._workoutState.value = WorkoutState.Idle
            coordinator._weightAdjustmentRecommendation.value = null
            coordinator.clearActiveRackSelection()
            coordinator.routineStartTime = 0
            coordinator.currentRoutineSessionId = null
            coordinator.currentRoutineName = null
            coordinator.currentRoutineId = null
            coordinator.routineAccumulatedCalories = 0f
            coordinator._completedRoutineSetKeys.value = emptySet()
            coordinator.preWarmupWorkingParameters = null
            coordinator.routineLaunchOrigin = null
        }
    }

    /**
     * Show routine complete screen.
     * Issue #355: Idempotent - ignores duplicate calls if already complete.
     */
    fun showRoutineComplete() {
        // Issue #355: Idempotency - don't re-trigger navigation if already complete
        if (coordinator._routineFlowState.value is RoutineFlowState.Complete) {
            Logger.d(tag = "RoutineFlowManager") { "showRoutineComplete: already complete, ignoring duplicate call" }
            return
        }
        val routine = coordinator._loadedRoutine.value
        val routineSessionId = coordinator.currentRoutineSessionId
        val capturedRun = lifecycleDelegate.currentRoutineEffortRun()?.takeIf { it.run == routineSessionId }
        val effortRun = capturedRun?.takeIf {
            it.mode == com.devil.phoenixproject.data.preferences.RoutineEffortMode.AT_END &&
                coordinator.partnerPolicy == null && !coordinator._workoutParameters.value.isJustLift
        }
        val effortCompletion = routineEffortCompletion
        effortCompletion?.hide()
        val completedAtMs = currentTimeMillis()
        if (routine != null && routineSessionId != null) {
            val profileId = capturedRun?.owner ?: userProfileRepository.activeProfile.value?.id ?: routine.profileId ?: "default"
            // Capture all writer inputs before cleanup, including the original completion time.
            if (effortRun != null && effortCompletion != null) {
                effortCompletion.open(effortRun.owner, effortRun.run) {
                    workoutRepository.markRoutineWorkoutComplete(profileId, routineSessionId, completedAtMs)
                    // Sync is a consequence of the commit, not a condition of its success.
                    scope.launch { syncTriggerManager?.onWorkoutCompleted() }
                }
            } else {
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        workoutRepository.markRoutineWorkoutComplete(profileId, routineSessionId, completedAtMs)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        Logger.e(error) { "Failed to save routine completion for portal sync" }
                        return@launch
                    }
                    syncTriggerManager?.onWorkoutCompleted()
                }
            }
        }
        lifecycleDelegate.beginRoutineCompletedRuntimeCleanup()
        supersedeConfigurationInputIntent()
        if (routine == null) return
        val skippedIndices = coordinator._skippedExercises.value
        val completedSetKeys = coordinator._completedRoutineSetKeys.value
            .filterNot { it.first in skippedIndices }
            .toSet()
        val completedExerciseIndices = (
            (coordinator._completedExercises.value - skippedIndices) +
                completedSetKeys.map { it.first }.toSet()
            ).filter { it in routine.exercises.indices }
            .toSet()
        val completedSetCount = completedSetKeys.size.takeIf { it > 0 }
            ?: completedExerciseIndices.sumOf { index -> routine.exercises.getOrNull(index)?.setReps?.size ?: 0 }
        // Issue #195: Use coordinator.routineStartTime (set on first set) for total duration
        val duration = if (coordinator.routineStartTime > 0) {
            completedAtMs - coordinator.routineStartTime
        } else {
            0L
        }
        lifecycleDelegate.mutateConfigurationInputs {
            coordinator._weightAdjustmentRecommendation.value = null
            clearSessionBodyweightState()
            coordinator._routineFlowState.value = RoutineFlowState.Complete(
                routineName = routine.name,
                totalSets = completedSetCount,
                totalExercises = completedExerciseIndices.size,
                totalDurationMs = duration,
            )
        }
    }

    fun clearLoadedRoutine() {
        routineEffortCompletion?.hide()
        lifecycleDelegate.beginRoutineAbandonmentRuntimeCleanup()
        clearCycleContext()
        lifecycleDelegate.mutateConfigurationInputs {
            pendingOverview = null
            coordinator._loadedRoutine.value = null
            clearSessionBodyweightState()
            coordinator.clearActiveRackSelection()
            coordinator._weightAdjustmentRecommendation.value = null
            coordinator.routineStartTime = 0
            coordinator.currentRoutineSessionId = null
            coordinator.currentRoutineName = null
            coordinator.currentRoutineId = null
            coordinator.routineAccumulatedCalories = 0f
            coordinator._completedRoutineSetKeys.value = emptySet()
            coordinator.preWarmupWorkingParameters = null
        }
    }

    private fun clearWeightRecommendationIfNotTarget(exerciseId: String?, setIndex: Int) {
        val recommendation = coordinator._weightAdjustmentRecommendation.value ?: return
        if (recommendation.targetExerciseId != exerciseId || recommendation.targetSetIndex != setIndex) {
            coordinator._weightAdjustmentRecommendation.value = null
        }
    }

    // ===== Exercise Navigation =====

    /**
     * Navigate to specific exercise in overview carousel.
     */
    fun selectExerciseInOverview(index: Int) {
        val state = coordinator._routineFlowState.value
        if (state is RoutineFlowState.Overview && index in state.routine.exercises.indices) {
            coordinator._routineFlowState.compareAndSet(state, state.copy(selectedExerciseIndex = index))
        }
    }

    fun advanceToNextExercise() {
        val routine = coordinator._loadedRoutine.value ?: return
        val currentExIndex = coordinator._currentExerciseIndex.value
        val currentExercise = routine.exercises.getOrNull(currentExIndex) ?: return
        // Pass the last set index so getNextStep treats all sets as complete
        // and advances to the next exercise (respecting superset grouping and skips).
        val lastSetIndex = (currentExercise.setReps.size - 1).coerceAtLeast(0)
        val next = getNextStep(routine, currentExIndex, currentSetIndex = lastSetIndex)
        if (next != null) {
            jumpToExercise(next.first)
        }
    }

    /**
     * Navigate to a specific exercise in the routine.
     * Uses [WorkoutLifecycleDelegate] for BLE stop commands before navigation.
     */
    fun jumpToExercise(index: Int) {
        jumpToExerciseInternal(index, preserveSkipStatus = false)
    }

    private fun jumpToExerciseInternal(
        index: Int,
        preserveSkipStatus: Boolean,
        targetSetIndex: Int = 0,
        reinitializeWarmups: Boolean = true,
    ) {
        val routine = coordinator._loadedRoutine.value ?: return
        if (index < 0 || index >= routine.exercises.size) return

        // Issue #125: Block exercise navigation during Active state
        if (coordinator._workoutState.value is WorkoutState.Active) {
            Logger.w(tag = "RoutineFlowManager") { "Cannot jump to exercise $index while workout is Active - stop workout first" }
            scope.launch {
                coordinator._userFeedbackEvents.emit("Stop the current set first")
            }
            return
        }

        // Save current exercise progress unless caller already marked the exercise skipped.
        if (!preserveSkipStatus) {
            val currentRepCount = coordinator._repCount.value
            if (currentRepCount.workingReps > 0 && coordinator._workoutState.value !is WorkoutState.Completed) {
                markExerciseCompleted(coordinator._currentExerciseIndex.value)
                Logger.d(tag = "RoutineFlowManager") {
                    "Saving progress for exercise ${coordinator._currentExerciseIndex.value}: ${currentRepCount.workingReps} reps"
                }
            } else if (coordinator._workoutState.value !is WorkoutState.Completed) {
                markExerciseSkipped(coordinator._currentExerciseIndex.value)
                Logger.d(tag = "RoutineFlowManager") { "Skipping exercise ${coordinator._currentExerciseIndex.value}" }
            }
        }

        // Cancel any active timers
        coordinator.restTimerJob?.cancel()
        coordinator.bodyweightTimerJob?.cancel()
        coordinator._timedExerciseRemainingSeconds.value = null
        resetAutoStopState()

        val transitionLease = lifecycleDelegate.currentExecutionLeaseOrNull()
        lifecycleDelegate.requestTeardownForTransition(transitionLease, TeardownReason.EXERCISE_JUMP) transition@{
            if (transitionLease != null && !lifecycleDelegate.isCurrentExecution(transitionLease)) {
                return@transition
            }
            if (transitionLease == null && lifecycleDelegate.currentExecutionLeaseOrNull() != null) {
                return@transition
            }
            lifecycleDelegate.clearRestTransitionForExerciseSkip()
            lifecycleDelegate.mutateConfigurationInputs {
                markExerciseActive(index)
                coordinator._userAdjustedWeightDuringRest = false
                coordinator._repCount.value = RepCount()
                coordinator._workoutState.value = WorkoutState.Idle
            }
            lifecycleDelegate.resetRepCounter()
            enterSetReady(index, targetSetIndex, reinitializeWarmups = reinitializeWarmups)
            Logger.i(tag = "RoutineFlowManager") { "Jumped to exercise $index set $targetSetIndex; entered Set Ready (waiting for START)" }
        }
    }

    /**
     * Skip the current exercise and move to the next one, or complete the routine
     * when skipping the final remaining exercise.
     */
    fun skipCurrentExercise() {
        val routine = coordinator._loadedRoutine.value ?: return
        if (coordinator._workoutState.value is WorkoutState.Active) {
            Logger.w(tag = "RoutineFlowManager") { "Cannot skip exercise while workout is Active - stop workout first" }
            scope.launch {
                coordinator._userFeedbackEvents.emit("Stop the current set first")
            }
            return
        }
        val currentExIndex = coordinator._currentExerciseIndex.value
        val currentSetIndex = coordinator._currentSetIndex.value
        // Mark as skipped first so getNextStep skips past the current exercise
        // when looking for the next navigable exercise.
        markExerciseSkipped(currentExIndex)
        val next = getNextStep(routine, currentExIndex, currentSetIndex)
        if (next != null) {
            jumpToExerciseInternal(
                index = next.first,
                preserveSkipStatus = true,
                targetSetIndex = next.second,
                reinitializeWarmups = next.second == 0,
            )
            return
        }

        coordinator.restTimerJob?.cancel()
        coordinator.bodyweightTimerJob?.cancel()
        coordinator._timedExerciseRemainingSeconds.value = null
        resetAutoStopState()

        val transitionLease = lifecycleDelegate.currentExecutionLeaseOrNull()
        lifecycleDelegate.requestTeardownForTransition(transitionLease, TeardownReason.SKIP_EXERCISE) transition@{
            if (transitionLease != null && !lifecycleDelegate.isCurrentExecution(transitionLease)) {
                return@transition
            }
            if (transitionLease == null && lifecycleDelegate.currentExecutionLeaseOrNull() != null) {
                return@transition
            }
            lifecycleDelegate.completeRoutineRun("skip-final-exercise")
            transitionLease?.let(lifecycleDelegate::invalidateSkippedExecutionLease)
        }
    }

    /**
     * Mark current exercise as skipped and move to the next routine step in SetReady.
     * Returns true when a next step exists, false when routine is complete.
     */
    fun skipCurrentExerciseAndEnterNextStep(): Boolean {
        val routine = coordinator._loadedRoutine.value ?: return false
        val currentExIndex = coordinator._currentExerciseIndex.value
        val currentSetIndex = coordinator._currentSetIndex.value

        markExerciseSkipped(currentExIndex)

        val nextStep = getNextStep(routine, currentExIndex, currentSetIndex) ?: return false
        val (nextExIdx, nextSetIdx) = nextStep
        lifecycleDelegate.clearRestTransitionForExerciseSkip()
        enterSetReady(nextExIdx, nextSetIdx)
        return true
    }

    /**
     * Go back to the previous exercise in the routine (display order).
     *
     * Unlike advanceToNextExercise/skipCurrentExercise which follow
     * superset-interleaved set progression, this is a simple "previous
     * in display order" navigation. Uses getItems() for ordering so
     * non-contiguous superset members are handled correctly.
     */
    fun goToPreviousExercise() {
        val routine = coordinator._loadedRoutine.value ?: return
        val currentExIndex = coordinator._currentExerciseIndex.value
        val currentExercise = routine.exercises.getOrNull(currentExIndex) ?: return

        // Build display-order list and find the previous exercise
        val displayOrder = routine.getItems().flatMap { item ->
            when (item) {
                is RoutineItem.Single -> listOf(item.exercise)

                is RoutineItem.SupersetItem ->
                    item.superset.exercises.sortedBy { it.orderInSuperset }
            }
        }
        val currentDisplayIdx = displayOrder.indexOf(currentExercise)
        if (currentDisplayIdx > 0) {
            val prevExercise = displayOrder[currentDisplayIdx - 1]
            val prevFlatIdx = routine.exercises.indexOf(prevExercise)
            if (prevFlatIdx >= 0) {
                jumpToExercise(prevFlatIdx)
            }
        }
    }

    fun canGoBack(): Boolean = coordinator._loadedRoutine.value != null && coordinator._currentExerciseIndex.value > 0

    fun canSkipForward(): Boolean {
        val routine = coordinator._loadedRoutine.value ?: return false
        return coordinator._currentExerciseIndex.value < routine.exercises.size - 1
    }

    /**
     * Navigate to previous set/exercise in set-ready.
     */
    fun setReadyPrev() {
        val state = coordinator._routineFlowState.value
        if (state !is RoutineFlowState.SetReady) return
        val routine = coordinator._loadedRoutine.value ?: return

        getPreviousStep(routine, state.exerciseIndex, state.setIndex)?.let { (exIdx, setIdx) ->
            enterSetReady(exIdx, setIdx)
        }
    }

    /**
     * Issue #1428: finish the routine from SetReady when the last pending turn of the final
     * step is skipped. Returns false (doing nothing) when a successor step exists or a set is
     * running.
     */
    fun finishRoutineFromSetReady(): Boolean {
        val state = coordinator._routineFlowState.value as? RoutineFlowState.SetReady ?: return false
        val routine = coordinator._loadedRoutine.value ?: return false
        val workout = coordinator._workoutState.value
        if (workout is WorkoutState.Active || workout is WorkoutState.Countdown || coordinator.workoutJob?.isActive == true) {
            return false
        }
        if (getNextStep(routine, state.exerciseIndex, state.setIndex) != null) return false
        supersedeConfigurationInputIntent()
        coordinator.restTimerJob?.cancel()
        coordinator.bodyweightTimerJob?.cancel()
        coordinator._timedExerciseRemainingSeconds.value = null
        resetAutoStopState()

        val transitionLease = lifecycleDelegate.currentExecutionLeaseOrNull()
        // A refused teardown request never runs the completion: report it, so the caller does
        // not treat the routine as finished.
        return lifecycleDelegate.requestTeardownForTransition(transitionLease, TeardownReason.SKIP_EXERCISE) transition@{
            if (transitionLease != null && !lifecycleDelegate.isCurrentExecution(transitionLease)) {
                return@transition
            }
            if (transitionLease == null && lifecycleDelegate.currentExecutionLeaseOrNull() != null) {
                return@transition
            }
            lifecycleDelegate.completeRoutineRun("partner-skip-final-turn")
            transitionLease?.let(lifecycleDelegate::invalidateSkippedExecutionLease)
        }
    }

    /**
     * Skip to next set/exercise in set-ready.
     */
    fun setReadySkip() {
        val state = coordinator._routineFlowState.value
        if (state !is RoutineFlowState.SetReady) return
        val routine = coordinator._loadedRoutine.value ?: return

        getNextStep(routine, state.exerciseIndex, state.setIndex)?.let { (exIdx, setIdx) ->
            enterSetReady(exIdx, setIdx)
        }
    }

    // ===== State Query Helpers =====

    fun getCurrentExercise(): RoutineExercise? {
        val routine = coordinator._loadedRoutine.value ?: return null
        return routine.exercises.getOrNull(coordinator._currentExerciseIndex.value)
    }

    /**
     * Check if there's resumable progress for a specific routine.
     */
    fun hasResumableProgress(routineId: String): Boolean {
        val loaded = coordinator._loadedRoutine.value ?: return false
        if (loaded.id != routineId) return false
        if (coordinator._currentSetIndex.value > 0 || coordinator._currentExerciseIndex.value > 0) {
            val exercise = loaded.exercises.getOrNull(coordinator._currentExerciseIndex.value) ?: return false
            return coordinator._currentSetIndex.value < exercise.setReps.size
        }
        return false
    }

    internal fun captureResumableProgress(
        routineId: String,
        profileId: String,
    ): InMemoryRoutineProgressSnapshot? {
        val capture = lifecycleDelegate.captureConfigurationInputs {
            val loaded = coordinator._loadedRoutine.value
                ?.takeIf { it.id == routineId && it.profileId == profileId }
                ?: return@captureConfigurationInputs null
            val exerciseIndex = coordinator._currentExerciseIndex.value
            val setIndex = coordinator._currentSetIndex.value
            if (exerciseIndex == 0 &&
                setIndex == 0 &&
                lifecycleDelegate.currentExecutionLeaseOrNull() == null
            ) {
                return@captureConfigurationInputs null
            }
            val exercise = loaded.exercises.getOrNull(exerciseIndex)
                ?: return@captureConfigurationInputs null
            if (setIndex !in exercise.setReps.indices) return@captureConfigurationInputs null
            val launchOrigin = coordinator.routineLaunchOrigin
                ?: return@captureConfigurationInputs null
            InMemoryRoutineProgressSnapshot(
                loadedRoutine = loaded,
                exerciseIndex = exerciseIndex,
                setIndex = setIndex,
                routineSessionId = coordinator.currentRoutineSessionId,
                progressInfo = ResumableProgressInfo(
                    exerciseName = exercise.exercise.displayName,
                    currentSet = setIndex + 1,
                    totalSets = exercise.setReps.size,
                    currentExercise = exerciseIndex + 1,
                    totalExercises = loaded.exercises.size,
                ),
                launchOrigin = launchOrigin,
                cycleId = coordinator.activeCycleId,
                cycleDayNumber = coordinator.activeCycleDayNumber,
                configurationInputEpoch = -1L,
            )
        }
        return capture.value?.copy(configurationInputEpoch = capture.configurationInputEpoch)
    }

    /**
     * Log RPE (Rate of Perceived Exertion) for the current set.
     */
    fun logRpeForCurrentSet(rpe: Int) {
        coordinator._currentSetRpe.value = rpe
        Logger.d(tag = "RoutineFlowManager") { "RPE logged for current set: $rpe" }
    }

    // ===== Shared Helpers =====

    /**
     * Fully reset auto-stop state for a new workout/set.
     * F7 (stall-detection audit): delegates to the coordinator's single reset —
     * the previous hand-copied list here could not clear the (then engine-private)
     * verbal-cue defer deadline.
     */
    private fun resetAutoStopState() = coordinator.resetAutoStopState()

    /**
     * Clear the active cycle context (e.g., when starting a non-cycle workout).
     */
    fun clearCycleContext() {
        lifecycleDelegate.mutateConfigurationInputs {
            coordinator.activeCycleId = null
            coordinator.activeCycleDayNumber = null
        }
    }
}

/**
 * Check if current workout is in single exercise mode.
 *
 * Top-level function accessible to both RoutineFlowManager and DWSM/ActiveSessionEngine.
 */
internal fun isSingleExerciseMode(coordinator: WorkoutCoordinator): Boolean {
    val routine = coordinator._loadedRoutine.value
    return routine == null || routine.id.startsWith(DefaultWorkoutSessionManager.TEMP_SINGLE_EXERCISE_PREFIX)
}
