package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.repository.AutoStopUiState
import com.devil.phoenixproject.data.repository.HandleState
import com.devil.phoenixproject.domain.model.BiomechanicsRepResult
import com.devil.phoenixproject.domain.model.BodyweightVariantOption
import com.devil.phoenixproject.domain.model.HapticEvent
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RackItemBehavior
import com.devil.phoenixproject.domain.model.RackLoadAdjustment
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.RepMetricData
import com.devil.phoenixproject.domain.model.RepQualityScore
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.RoutineGroup
import com.devil.phoenixproject.domain.model.RoutineLaunchOrigin
import com.devil.phoenixproject.domain.model.SessionBodyweightState
import com.devil.phoenixproject.domain.model.WeightAdjustmentRecommendation
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.premium.BiomechanicsEngine
import com.devil.phoenixproject.domain.premium.RepQualityScorer
import com.devil.phoenixproject.util.withPlatformLock
import kotlin.concurrent.Volatile
import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine

/**
 * Append-only buffer for the samples collected during a single set.
 *
 * [append] is O(1). The live-set BLE path appends a sample on every monitor poll,
 * so the copy-on-append `MutableStateFlow<List<T>>` this replaces made a set
 * quadratic in its own sample count (a long Just Lift set allocates and copies
 * the whole list thousands of times). Nothing ever observed those flows as
 * flows — every reader took `.value` — so the flow machinery is gone with them.
 *
 * **Threading: the lock is required, not optional — do not remove it.** [append]
 * and [clear] run on the engine's `scope` (the ViewModel's main dispatcher), but
 * [snapshot] is also reached from `Dispatchers.Default` on a shipped path, while
 * that main-thread collector is still appending:
 *
 * `ActiveSessionEngine.processBiomechanicsForRep` → `scope.launch(biomechanicsDispatcher)`
 * → `evaluateLatestVbtResult` → (VBT auto-end on velocity loss)
 * `handleSetCompletion(lease, VBT_AUTO_END)` → `captureExitSnapshot` →
 * `buildExitSnapshot`, which snapshots **both** buffers with no dispatcher switch
 * in between. (`processBiomechanicsForRep` snapshots before its own `launch`; the
 * VBT continuation does not.)
 *
 * Without the lock that is a real data race on the live rep-scoring path: an
 * unsynchronised `ArrayList` loses concurrent appends outright and hands the
 * reader a torn or null-padded copy. `CollectedMetricsBufferConcurrencyTest`
 * (androidHostTest) fails on both counts if `withLock` is deleted. Uncontended
 * the lock still costs far less than the per-sample copy it replaces.
 *
 * [snapshot] returns a private copy, so a caller may hold and iterate it while
 * the collector keeps appending.
 *
 * [size] and [isEmpty] exist for logging and test assertions; the live path only
 * uses [append], [snapshot] and [clear].
 */
internal class CollectedMetricsBuffer<T> {
    private val lock = reentrantLock()
    private val items = ArrayList<T>() // guarded by lock

    val size: Int get() = lock.withLock { items.size }

    fun isEmpty(): Boolean = lock.withLock { items.isEmpty() }

    fun append(item: T) {
        lock.withLock { items.add(item) }
    }

    fun snapshot(): List<T> = lock.withLock {
        if (items.isEmpty()) emptyList() else ArrayList(items)
    }

    fun clear() {
        lock.withLock { items.clear() }
    }
}

internal data class VbtRuntimeSettings(
    val enabled: Boolean = true,
    val velocityLossThresholdPercent: Float = 20f,
    val autoEndOnVelocityLoss: Boolean = false,
)

/**
 * Shared state bus for all workout state. Contains zero business logic methods —
 * only state fields, public getters, and companion constants.
 *
 * Sub-managers (RoutineFlowManager, ActiveSessionEngine) will read/write state
 * through this coordinator's `internal` fields. The ViewModel layer reads state
 * through the public `StateFlow` getters.
 */
class WorkoutCoordinator(
    internal val _hapticEvents: MutableSharedFlow<HapticEvent> = MutableSharedFlow(
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.SUSPEND,
    ),
    vbtEnabled: Boolean = true,
    velocityLossThresholdPercent: Float = 20f,
    autoEndOnVelocityLoss: Boolean = false,
) {
    internal val _restTransitionPlan = MutableStateFlow<RestTransitionPlan?>(null)
    internal val restTransitionPlan: StateFlow<RestTransitionPlan?> = _restTransitionPlan.asStateFlow()

    companion object {
        /** Position-based auto-stop duration in seconds (handles in danger zone and released) */
        const val AUTO_STOP_DURATION_SECONDS = 2.5f

        /** Velocity-based stall detection duration in seconds (Issue #204, #214) */
        const val STALL_DURATION_SECONDS = 5.0f

        /**
         * Two-tier velocity hysteresis for stall detection (Issue #204, #216)
         * Hysteresis prevents the stall timer toggling near the threshold:
         * - Below LOW (<25): start/continue stall timer (user is stopped)
         * - Above HIGH (>100): reset stall timer (user is clearly moving)
         * - Between LOW and HIGH (>=25 and <=100): maintain current state (hysteresis band)
         */
        const val STALL_VELOCITY_LOW = 25.0 // Below this = definitely stalled (mm/s)
        const val STALL_VELOCITY_HIGH = 100.0 // Above this = definitely moving (mm/s)

        /** Minimum position to consider handles "in use" for stall detection (mm) */
        const val STALL_MIN_POSITION = 100.0

        /** Position threshold to consider handle at rest (aligned with BLE handle detector). */
        const val HANDLE_REST_THRESHOLD = 50.0

        /** Minimum position range to consider "meaningful" for auto-stop detection (in mm) */
        const val MIN_RANGE_THRESHOLD = 500f

        /** Issue #204: Startup grace period for AMRAP exercises (ms)
         * Prevents auto-stop from triggering before user has time to grab handles
         * when transitioning from a normal rep-based exercise to an AMRAP exercise.
         */
        const val AMRAP_STARTUP_GRACE_MS = 8000L

        /**
         * Issue #712 / F-070: bounded auto-end fallback for a set with no rep target
         * (AMRAP / Just Lift) whose warm-up reps the machine never reported.
         *
         * Every auto-stop path is gated on warm-up completion, so such a set cannot end
         * by itself at all — the user's only exit is Stop Set, with no cue explaining why.
         * Once real movement has been seen and the handles have then been continuously at
         * rest for this long, the set ends on its own. 10 s is the owner's decision: far
         * longer than any pause inside a rep, so it can never end a set still being worked.
         */
        const val AMRAP_WARMUP_FALLBACK_MS = 10_000L
    }

    // ===== BLE Error Events =====
    // One-way error flow: DWSM/ActiveSessionEngine emits, BleConnectionManager collects.
    // Replaces the circular lateinit var dependency between DWSM and BleConnectionManager.
    internal val _bleErrorEvents = MutableSharedFlow<String>(
        extraBufferCapacity = 5,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val bleErrorEvents: SharedFlow<String> = _bleErrorEvents.asSharedFlow()

    // ===== Haptic & Feedback Events =====

    val hapticEvents: SharedFlow<HapticEvent> = _hapticEvents.asSharedFlow()

    // Issue #172: User feedback events for navigation/UI messages
    internal val _userFeedbackEvents = MutableSharedFlow<String>(
        extraBufferCapacity = 5,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val userFeedbackEvents: SharedFlow<String> = _userFeedbackEvents.asSharedFlow()

    // Issue #1360: typed completion events for rest-timer controls (+30s, pause, reset).
    // Internal contract: delivered only after the durable commit/ownership revalidation/
    // publication outcome of the command is known, never on enqueue.
    internal val _restControlOutcomes = MutableSharedFlow<RestControlCompletion>(
        extraBufferCapacity = 5,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    internal val restControlOutcomes: SharedFlow<RestControlCompletion> = _restControlOutcomes.asSharedFlow()

    // KD-9: the "command was capped" notice. This is state, not an event, because the
    // screen that shows it is often not composed yet when the command is sent: Just Lift
    // skips the countdown and only navigates to ActiveWorkoutScreen once the state turns
    // Active, so a replay-0 SharedFlow emission would be dropped. The arriving screen
    // drains it with consumeCommandLimitNotice().
    internal val _commandLimitNotice = MutableStateFlow<String?>(null)
    val commandLimitNotice: StateFlow<String?> = _commandLimitNotice

    fun consumeCommandLimitNotice() {
        _commandLimitNotice.value = null
    }

    /**
     * F-040: the stable session id of a completion whose commit failed, or null.
     *
     * A drainable StateFlow rather than a one-shot event, because the commit can
     * fail after teardown has already moved the UI on, and a replay-0 emission
     * to a screen that is not composed yet is simply dropped. The screen that
     * shows the failure drains it (back to null) once it has offered Retry, so
     * the offer is made exactly once.
     */
    internal val _workoutSaveFailureSessionId = MutableStateFlow<String?>(null)
    val workoutSaveFailureSessionId: StateFlow<String?> = _workoutSaveFailureSessionId.asStateFlow()

    /**
     * The same offer as [workoutSaveFailureSessionId], but every publication is a
     * DISTINCT value (the attempt number increases). A Retry that fails again
     * re-offers the same session id; a StateFlow of just the id conflates that
     * into "unchanged" and a collector keyed on it never re-runs, so the second
     * failure is never shown (codex 4081208485). The UI keys on this instead.
     */
    val workoutSaveFailureOffer: StateFlow<WorkoutSaveFailureOffer?> get() = _workoutSaveFailureOffer.asStateFlow()
    private val _workoutSaveFailureOffer = MutableStateFlow<WorkoutSaveFailureOffer?>(null)

    // Every failed commit still waiting for the user, oldest first. Only the head is
    // published; draining it publishes the next, so a second failure raised while the
    // first offer is on screen is never lost (codex 4080104672).
    private val saveFailureLock = Any()
    private val pendingSaveFailures = LinkedHashSet<String>()
    private var saveFailureOfferAttempt = 0L

    /** Queue [sessionId]'s failed commit and publish it if no other offer is showing. */
    internal fun offerWorkoutSaveFailure(sessionId: String) = withPlatformLock(saveFailureLock) {
        pendingSaveFailures.add(sessionId)
        if (_workoutSaveFailureSessionId.value == null) publishSaveFailure(pendingSaveFailures.first())
    }

    /**
     * Drop [sessionId]'s offer (its save succeeded, was retried, or was dismissed) and,
     * if it was the one on screen, publish the next queued failure. A different
     * session's visible offer is left intact.
     */
    internal fun withdrawWorkoutSaveFailure(sessionId: String) = withPlatformLock(saveFailureLock) {
        pendingSaveFailures.remove(sessionId)
        if (_workoutSaveFailureSessionId.value == sessionId) publishSaveFailure(pendingSaveFailures.firstOrNull())
    }

    // Caller holds saveFailureLock.
    private fun publishSaveFailure(sessionId: String?) {
        _workoutSaveFailureSessionId.value = sessionId
        _workoutSaveFailureOffer.value = sessionId?.let {
            WorkoutSaveFailureOffer(sessionId = it, attempt = ++saveFailureOfferAttempt)
        }
    }

    // ===== Workout State =====

    internal val _workoutState = MutableStateFlow<WorkoutState>(WorkoutState.Idle)
    val workoutState: StateFlow<WorkoutState> = _workoutState.asStateFlow()

    // ===== Just Lift Rest Timer (Issue #113) =====

    // Visual-only "egg timer" countdown displayed while user rests between Just Lift sets.
    // null = no timer active, 0+ = seconds remaining. Picking up handles cancels it.
    internal val _justLiftRestCountdown = MutableStateFlow<Int?>(null)
    val justLiftRestCountdown: StateFlow<Int?> = _justLiftRestCountdown.asStateFlow()
    internal var justLiftRestTimerJob: Job? = null

    @Volatile
    internal var justLiftRestDeadlineElapsedRealtimeMs: Long? = null

    /**
     * Returns true if a workout is currently in progress (not idle or completed).
     * Use this to prevent actions that shouldn't happen during active workouts,
     * such as editing routines (Issue #130).
     */
    val isWorkoutActive: Boolean
        get() {
            val state = _workoutState.value
            return state !is WorkoutState.Idle && state !is WorkoutState.Completed
        }

    // ===== Routine Flow State =====

    internal val _routineOverviewFailure = MutableStateFlow(false)
    val routineOverviewFailure = _routineOverviewFailure.asStateFlow()
    internal val _routineWeightFailure = MutableStateFlow<RoutineWeightFailure?>(null)
    val routineWeightFailure = _routineWeightFailure.asStateFlow()

    internal val _routineFlowState = MutableStateFlow<RoutineFlowState>(RoutineFlowState.NotInRoutine)
    val routineFlowState: StateFlow<RoutineFlowState> = _routineFlowState.asStateFlow()

    /**
     * Tracks which screen launched the current routine (DAILY_ROUTINES or TRAINING_CYCLES).
     *
     * Lifecycle:
     * - Set to DAILY_ROUTINES by RoutineFlowManager.loadRoutine / loadRoutineAsync (daily path).
     * - Set to DAILY_ROUTINES by RoutineFlowManager.enterRoutineOverview (overview entry path).
     * - Set to TRAINING_CYCLES by ActiveSessionEngine.loadRoutineFromCycle /
     *   loadRoutineFromCycleAsync (cycle path) — written AFTER the flowDelegate call so it
     *   overwrites the DAILY_ROUTINES set by RoutineFlowManager.
     * - Cleared (null) in RoutineFlowManager.exitRoutineFlow() AND in
     *   ActiveSessionEngine.stopWorkout(exitingWorkout=true) — safe because callers read
     *   routineExitDestination() before calling stopWorkout.
     * - NOT cleared in updateCycleProgressIfNeeded() — the activeCycleId lifecycle is separate.
     */
    @Volatile
    internal var routineLaunchOrigin: RoutineLaunchOrigin? = null

    // Issue #600: once-per-session bodyweight prompt and resolved session override.
    internal val _sessionBodyweightState = MutableStateFlow(SessionBodyweightState())
    val sessionBodyweightState: StateFlow<SessionBodyweightState> = _sessionBodyweightState.asStateFlow()

    /**
     * Issue #348: Session-scoped workout detection for wake lock.
     * Returns true when the user is anywhere in an active workout session,
     * including between sets on the SetReady screen during routines.
     * Unlike [isWorkoutActive], this covers the full session lifecycle:
     * - Active workout states (Initializing, Countdown, Active, Resting, SetSummary)
     * - Between-set routine states (SetReady screen where workoutState is Idle)
     * - Just Lift visual rest countdown where workoutState is Idle between sets
     */
    val isInWorkoutSession = combine(
        _workoutState,
        _routineFlowState,
        _justLiftRestCountdown,
    ) { ws, rfs, restCountdown -> inWorkoutSession(ws, rfs, restCountdown) }

    /**
     * The current value of [isInWorkoutSession], read synchronously. A profile switch
     * re-checks this after it acquires the profile mutation barrier, where no
     * collector is running (codex 4081312853).
     */
    fun isInWorkoutSessionNow(): Boolean =
        inWorkoutSession(_workoutState.value, _routineFlowState.value, _justLiftRestCountdown.value)

    private fun inWorkoutSession(
        ws: WorkoutState,
        rfs: RoutineFlowState,
        restCountdown: Int?,
    ): Boolean {
        val workoutInProgress = ws !is WorkoutState.Idle && ws !is WorkoutState.Completed
        val betweenRoutineSets = rfs is RoutineFlowState.SetReady
        val betweenJustLiftSets = ws is WorkoutState.Idle && (restCountdown ?: 0) > 0
        return workoutInProgress || betweenRoutineSets || betweenJustLiftSets
    }

    // ===== Metrics State =====

    internal val _currentMetric = MutableStateFlow<WorkoutMetric?>(null)
    val currentMetric: StateFlow<WorkoutMetric?> = _currentMetric.asStateFlow()

    // Current heuristic force (kgMax per cable) for Echo mode live display
    // This is the actual measured force from the device's force telemetry
    internal val _currentHeuristicKgMax = MutableStateFlow(0f)
    val currentHeuristicKgMax: StateFlow<Float> = _currentHeuristicKgMax.asStateFlow()
    internal var maxHeuristicKgMax = 0f // Track session maximum for history recording

    // Load baseline tracking (Issue: Base tension subtraction)
    // The machine exerts ~4kg base tension on cables even at rest. This baseline is
    // captured when workout starts (handles at rest) and subtracted to show actual user effort.
    internal val _loadBaselineA = MutableStateFlow(0f)
    internal val _loadBaselineB = MutableStateFlow(0f)
    val loadBaselineA: StateFlow<Float> = _loadBaselineA.asStateFlow()
    val loadBaselineB: StateFlow<Float> = _loadBaselineB.asStateFlow()

    // ===== Motion Start State (Issue #237) =====

    // Progress of cable-hold for motion-triggered set start (0.0 = no hold, 1.0 = complete)
    // Null means motion start is not active (feature disabled or not in countdown)
    internal val _motionStartHoldProgress = MutableStateFlow<Float?>(null)
    val motionStartHoldProgress: StateFlow<Float?> = _motionStartHoldProgress.asStateFlow()

    // ===== Workout Parameters =====

    internal val _workoutParameters = MutableStateFlow(
        WorkoutParameters(
            programMode = ProgramMode.OldSchool,
            reps = 10,
            weightPerCableKg = 10f,
            progressionRegressionKg = 0f,
            isJustLift = false,
            stopAtTop = false,
            warmupReps = 3,
        ),
    )
    val workoutParameters: StateFlow<WorkoutParameters> = _workoutParameters.asStateFlow()

    internal val _activeRackItemIds = MutableStateFlow<List<String>>(emptyList())
    val activeRackItemIds: StateFlow<List<String>> = _activeRackItemIds.asStateFlow()

    internal val _activeRackBehaviorOverrides = MutableStateFlow<Map<String, RackItemBehavior>>(emptyMap())
    val activeRackBehaviorOverrides: StateFlow<Map<String, RackItemBehavior>> = _activeRackBehaviorOverrides.asStateFlow()

    /**
     * Rack-load adjustment for the current set. Machine-facing counterweight
     * math uses physical cable count, while display code decides separately
     * whether to show per-cable load or an explicit total helper.
     */
    internal val _currentRackLoadAdjustment = MutableStateFlow(RackLoadAdjustment())
    val currentRackLoadAdjustment: StateFlow<RackLoadAdjustment> = _currentRackLoadAdjustment.asStateFlow()

    internal var currentRackItemsJson: String = "[]"

    /**
     * Update the active rack selection AND, when a precomputed adjustment is supplied,
     * the [currentRackLoadAdjustment] + [WorkoutParameters.externalAddedLoadKg] /
     * [WorkoutParameters.counterweightKg] mirror fields.
     *
     * Callers that already computed the adjustment (e.g. via
     * [com.devil.phoenixproject.domain.usecase.ApplyEquipmentRackLoadUseCase.calculate])
     * should pass it as [precomputedAdjustment] so that [ActiveSessionEngine.applyBodyweightVolume]
     * and the live-set "Effective load" formulas see the vest/counterweight mass.
     *
     * [precomputedItemsJson] is the JSON-encoded list of resolved [com.devil.phoenixproject.domain.model.RackItem]s
     * — the engine owns encoding (so it can reuse its existing `rackJson` instance) and passes
     * the resulting string here. The coordinator does not need to know the JSON shape.
     */
    internal fun setActiveRackSelection(
        itemIds: List<String>,
        precomputedAdjustment: RackLoadAdjustment? = null,
        precomputedItemsJson: String? = null,
    ) {
        val distinctIds = itemIds.filter { it.isNotBlank() }.distinct()
        _activeRackItemIds.value = distinctIds
        val currentParams = _workoutParameters.value
        val effectiveAdjustment = precomputedAdjustment ?: _currentRackLoadAdjustment.value
        if (precomputedAdjustment != null) {
            _currentRackLoadAdjustment.value = precomputedAdjustment
        }
        if (precomputedItemsJson != null) {
            currentRackItemsJson = precomputedItemsJson
        }
        _workoutParameters.value = currentParams.copy(
            activeRackItemIds = distinctIds,
            externalAddedLoadKg = effectiveAdjustment.externalAddedLoadKg,
            counterweightKg = effectiveAdjustment.counterweightKg,
        )
    }

    internal fun clearActiveRackSelection() {
        _activeRackItemIds.value = emptyList()
        _activeRackBehaviorOverrides.value = emptyMap()
        _currentRackLoadAdjustment.value = RackLoadAdjustment()
        currentRackItemsJson = "[]"
        _workoutParameters.value = _workoutParameters.value.copy(
            activeRackItemIds = emptyList(),
            externalAddedLoadKg = 0f,
            counterweightKg = 0f,
        )
    }

    // Issue #108: Track if user manually adjusted weight during rest period
    // When true, preserve user's weight instead of reloading from exercise preset
    internal var _userAdjustedWeightDuringRest = false

    // Deferred mid-set weight change: applied at next set start since sending a full
    // REGULAR_COMMAND mid-set faults the machine (BLE exercise packet lifecycle).
    @Volatile
    internal var pendingWeightChangeKg: Float? = null

    // ===== Rep Counting =====

    internal val _repCount = MutableStateFlow(RepCount())
    val repCount: StateFlow<RepCount> = _repCount.asStateFlow()

    // Issue #192: Timed exercise countdown - remaining seconds for duration-based exercises
    // null = not a timed exercise or timer not running, positive = seconds remaining
    internal val _timedExerciseRemainingSeconds = MutableStateFlow<Int?>(null)
    val timedExerciseRemainingSeconds: StateFlow<Int?> = _timedExerciseRemainingSeconds.asStateFlow()

    internal val _repRanges = MutableStateFlow<com.devil.phoenixproject.domain.usecase.RepRanges?>(null)
    val repRanges: StateFlow<com.devil.phoenixproject.domain.usecase.RepRanges?> = _repRanges.asStateFlow()

    // ===== Auto-Stop State =====

    internal val _autoStopState = MutableStateFlow(AutoStopUiState())
    val autoStopState: StateFlow<AutoStopUiState> = _autoStopState.asStateFlow()

    internal val _autoStartCountdown = MutableStateFlow<Int?>(null)
    val autoStartCountdown: StateFlow<Int?> = _autoStartCountdown.asStateFlow()

    // ===== Routine State =====

    internal val _routines = MutableStateFlow<List<Routine>>(emptyList())
    val routines: StateFlow<List<Routine>> = _routines.asStateFlow()

    internal val _routineGroups = MutableStateFlow<List<RoutineGroup>>(emptyList())
    val routineGroups: StateFlow<List<RoutineGroup>> = _routineGroups.asStateFlow()

    internal val _loadedRoutine = MutableStateFlow<Routine?>(null)
    val loadedRoutine: StateFlow<Routine?> = _loadedRoutine.asStateFlow()

    internal val _currentExerciseIndex = MutableStateFlow(0)
    val currentExerciseIndex: StateFlow<Int> = _currentExerciseIndex.asStateFlow()

    internal val _currentSetIndex = MutableStateFlow(0)
    val currentSetIndex: StateFlow<Int> = _currentSetIndex.asStateFlow()

    // Track skipped and completed exercise indices for routine navigation
    internal val _skippedExercises = MutableStateFlow<Set<Int>>(emptySet())
    val skippedExercises: StateFlow<Set<Int>> = _skippedExercises.asStateFlow()

    internal val _completedExercises = MutableStateFlow<Set<Int>>(emptySet())
    val completedExercises: StateFlow<Set<Int>> = _completedExercises.asStateFlow()

    /** Completed routine working-set positions, keyed by exercise index to set index. */
    internal val _completedRoutineSetKeys = MutableStateFlow<Set<Pair<Int, Int>>>(emptySet())

    // RPE tracking for current set (Phase 2: Training Cycles)
    internal val _currentSetRpe = MutableStateFlow<Int?>(null)

    // Issue #424: Runtime-only suggestion for the next Set Ready screen.
    internal val _weightAdjustmentRecommendation = MutableStateFlow<WeightAdjustmentRecommendation?>(null)
    val weightAdjustmentRecommendation: StateFlow<WeightAdjustmentRecommendation?> = _weightAdjustmentRecommendation.asStateFlow()

    // ===== Variable Warm-up Sets (Phase 35C: Issue #30) =====
    // Tracks which variable warm-up set we're currently executing.
    // -1 = not in warm-up phase (executing working sets).
    // 0+ = index into RoutineExercise.warmupSets list.
    internal val _currentWarmupSetIndex = MutableStateFlow(-1)
    val currentWarmupSetIndex: StateFlow<Int> = _currentWarmupSetIndex.asStateFlow()
    internal var preWarmupWorkingParameters: WorkoutParameters? = null

    // ===== Session Tracking =====

    internal var currentSessionId: String? = null
    internal var workoutStartTime: Long = 0
    internal var warmupCompleteTimeMs: Long = 0 // Issue #252: Exclude warmup time from duration
    internal var routineStartTime: Long = 0 // Issue #195: Track routine start separately from per-set start
    internal val collectedMetrics = CollectedMetricsBuffer<WorkoutMetric>()

    // C3: rep processing and set completion iterate a private snapshot() copy while the
    // collector keeps appending, and buildExitSnapshot reads BOTH buffers off the main
    // dispatcher on the VBT auto-end path — CollectedMetricsBuffer's lock is what makes
    // that safe. See its KDoc before touching it.
    internal val setRepMetrics = CollectedMetricsBuffer<RepMetricData>()

    internal val _finalRestDecision = MutableStateFlow<FinalRestDecision?>(null)
    val finalRestDecision = _finalRestDecision.asStateFlow()
    internal var currentRoutineSessionId: String? = null
        set(value) {
            if (field != value) _finalRestDecision.value = null
            field = value
        }
    internal var currentRoutineName: String? = null
    internal var currentRoutineId: String? = null

    /**
     * Issue #1428: the active partner workout, or null for ordinary solo training. Set and
     * cleared only by the partner session controller; read by the engine on every set.
     */
    internal var partnerPolicy: PartnerSetPolicy?
        get() = _partnerPolicy.value
        set(value) {
            _partnerPolicy.value = value
        }

    private val _partnerPolicy = MutableStateFlow<PartnerSetPolicy?>(null)

    /** Issue #1428: emits when a partner workout begins or ends; Garmin controls observe it. */
    internal val partnerPolicyFlow: StateFlow<PartnerSetPolicy?> = _partnerPolicy.asStateFlow()

    /**
     * Issue #1428: false when the last captured set belonged to someone who does not wear the
     * heart-rate strap, so the end-of-routine cool-down is not attached to their session.
     */
    @Volatile
    internal var lastCapturedSetRecordedHeartRate: Boolean = true

    /** Issue #395: Accumulated calories across all sets in current routine for aggregate health write. */
    internal var routineAccumulatedCalories: Float = 0f

    // Training Cycle context for tracking cycle progress when workout completes
    internal var activeCycleId: String? = null
    internal var activeCycleDayNumber: Int? = null

    // Cycle day completion event for UI feedback
    internal val _cycleDayCompletionEvent = MutableStateFlow<CycleDayCompletionEvent?>(null)
    val cycleDayCompletionEvent: StateFlow<CycleDayCompletionEvent?> = _cycleDayCompletionEvent.asStateFlow()

    // ===== Auto-Stop Internal State =====
    // These fields are accessed from multiple coroutines (metric collection, auto-stop timer,
    // UI-driven stop/skip). @Volatile ensures cross-coroutine visibility.

    @Volatile
    internal var autoStopStartTime: Long? = null

    @Volatile
    internal var autoStopTriggered = false

    @Volatile
    internal var autoStopStopRequested = false

    // C1: Guard to prevent duplicate stopWorkout() calls creating duplicate sessions
    // Uses MutableStateFlow for thread-safe compareAndSet across KMP targets
    internal val stopWorkoutInProgress = MutableStateFlow(false)

    // Issue #355: Guard to prevent duplicate proceedFromSummary() calls on iOS
    // When app foregrounds, both manager-level fallback AND UI-level countdown can fire
    internal val proceedFromSummaryInProgress = MutableStateFlow(false)
    internal var currentHandleState: HandleState = HandleState.WaitingForRest

    // Velocity-based stall detection state (Issue #204, #214)
    @Volatile
    internal var stallStartTime: Long? = null

    @Volatile
    internal var isCurrentlyStalled = false

    // F4 (stall-detection audit): true when the stall countdown was armed by a
    // firmware DELOAD_OCCURRED (genuine cable release — must survive handles
    // returning to rest); false when armed by the velocity hysteresis (racked
    // handles must cancel it).
    @Volatile
    internal var stallArmedByDeload = false

    // Issue #649: defer position/stall auto-stop until the verbal-cue + short
    // transition window elapses, or a completed working rep clears it. The
    // deadline (@Volatile Long) is the single source of truth — 0L means no
    // defer. checkVelocityThreshold() arms it on Dispatchers.Default;
    // checkAutoStop() reads it on the metrics thread. @Volatile is required so
    // the metrics thread never sees a stale old deadline across a thread switch.
    // F7 (stall-detection audit): lives on the coordinator so BOTH managers'
    // reset paths (ActiveSessionEngine and RoutineFlowManager) clear it via
    // resetAutoStopState() below.
    @Volatile
    internal var deferAutoStopDeadlineMs = 0L

    // Issue #712 / F-070: state for the warm-up auto-end fallback of a set with no rep
    // target. It is maintained on every Active metric sample INDEPENDENTLY of the warm-up
    // gate, because the gated countdowns (autoStopStartTime, stallStartTime) are cleared
    // on every sample while the gate is shut and so can never measure this window.

    /**
     * Sample-clock timestamp at which the handles last settled to rest; 0L = not at rest.
     * On the metric clock (WorkoutMetric.timestamp), which is the same wall clock in
     * production and the only one a test can drive.
     */
    @Volatile
    internal var handlesAtRestSinceMs: Long = 0L

    /**
     * True once this set has shown real movement — a counted or pending rep, or a position
     * range past MIN_RANGE_THRESHOLD, observed on a sample with the handles off the rack.
     * Never cleared mid-set: the fallback must not end a set the user never started.
     */
    @Volatile
    internal var observedSetMovement: Boolean = false

    /**
     * True while the warm-up fallback's conditions all hold. Recomputed on every sample and
     * deliberately NOT latched: one sample with the handles off the rack closes it again.
     */
    @Volatile
    internal var amrapWarmupFallbackOpen: Boolean = false

    /**
     * Fully reset auto-stop / stall / defer state for a new workout or set.
     *
     * F7 (stall-detection audit): single source of truth — previously
     * ActiveSessionEngine and RoutineFlowManager each maintained a hand-copied
     * reset list, and the RFM copy could not clear the (then engine-private)
     * defer deadline.
     */
    internal fun resetAutoStopState() {
        autoStopStartTime = null
        autoStopTriggered = false
        autoStopStopRequested = false
        stallStartTime = null
        isCurrentlyStalled = false
        stallArmedByDeload = false
        deferAutoStopDeadlineMs = 0L
        handlesAtRestSinceMs = 0L
        observedSetMovement = false
        amrapWarmupFallbackOpen = false
        _autoStopState.value = AutoStopUiState()
    }

    // ===== Exercise Timer Control State (Issue #190: Pause/Resume/Reset for timed exercises) =====

    internal val _isExerciseTimerPaused = MutableStateFlow(false)
    val isExerciseTimerPaused: StateFlow<Boolean> = _isExerciseTimerPaused.asStateFlow()

    // Original duration for the current timed exercise (seconds), used for reset functionality
    internal var exerciseTimerOriginalDuration: Int = 0

    // ===== Rest Timer Control State (Issue #297, #228) =====

    internal val _isRestPaused = MutableStateFlow(false)
    val isRestPaused: StateFlow<Boolean> = _isRestPaused.asStateFlow()

    // Original rest duration (including extensions) for reset functionality
    internal val _restOriginalDuration = MutableStateFlow(0)
    val restOriginalDuration: StateFlow<Int> = _restOriginalDuration.asStateFlow()

    // Derived remaining seconds shown in the UI. The live countdown source of truth is the
    // monotonic deadline below so background suspension can catch up correctly.
    internal val _restSecondsRemaining = MutableStateFlow(0)

    @Volatile
    internal var restDeadlineElapsedRealtimeMs: Long? = null

    // ===== Job Tracking =====

    internal var monitorDataCollectionJob: Job? = null
    internal var autoStartJob: Job? = null
    internal var restTimerJob: Job? = null
    internal var bodyweightTimerJob: Job? = null

    // Issue #222 diagnostic: Track bodyweight sets completed in this routine
    internal var bodyweightSetsCompletedInRoutine: Int = 0

    // Issue #427: Runtime-only selected bodyweight variant per exercise. This keeps SetReady
    // and post-timer rep entry in sync without changing persisted workout schema.
    internal val _selectedBodyweightVariants = MutableStateFlow<Map<String, BodyweightVariantOption>>(emptyMap())
    val selectedBodyweightVariants: StateFlow<Map<String, BodyweightVariantOption>> = _selectedBodyweightVariants.asStateFlow()
    internal var bodyweightCompletionVariantOverride: BodyweightVariantOption? = null

    // Issue #222 v8: Track if previous exercise was bodyweight (for StopPacket on transition)
    internal var previousExerciseWasBodyweight: Boolean = false
    internal var repEventsCollectionJob: Job? = null
    internal var workoutJob: Job? = null

    // Flag to skip countdown - checked in countdown loop
    // H3: @Volatile ensures cross-coroutine visibility for countdown skip checks
    @Volatile
    internal var skipCountdownRequested: Boolean = false

    // Track if current workout is duration-based (timed exercise) to show countdown timer
    internal var isCurrentWorkoutTimed: Boolean = false

    // Track if current exercise is a timed CABLE exercise (not bodyweight) for auto-stop via handle release.
    // Kept in StateFlow-backed storage for consistent visibility across collectors/coroutines.
    internal val _isCurrentTimedCableExercise = MutableStateFlow(false)
    internal var isCurrentTimedCableExercise: Boolean
        get() = _isCurrentTimedCableExercise.value
        set(value) {
            _isCurrentTimedCableExercise.value = value
        }

    // Track if current exercise is bodyweight to skip rep processing (no cable engagement)
    internal val _isCurrentExerciseBodyweight = MutableStateFlow(false)
    val isCurrentExerciseBodyweight: StateFlow<Boolean> = _isCurrentExerciseBodyweight.asStateFlow()

    // Idempotency tracking for handle detection (iOS autostart race condition fix)
    // Prevents duplicate enableHandleDetection() calls from resetting state machine mid-grab
    internal var handleDetectionEnabledTimestamp: Long = 0L
    internal val HANDLE_DETECTION_DEBOUNCE_MS = 500L

    // ===== Rep Quality Scoring =====

    /**
     * Per-rep quality scorer. Stateful - accumulates baselines within a set.
     * Reset between sets via ActiveSessionEngine.
     */
    val repQualityScorer = RepQualityScorer()

    /**
     * Latest rep quality score for HUD display.
     * Null when no score available (start of set, free tier, etc.).
     */
    internal val _latestRepQuality = MutableStateFlow<RepQualityScore?>(null)
    val latestRepQuality: StateFlow<RepQualityScore?> = _latestRepQuality.asStateFlow()

    // ===== Biomechanics Engine =====

    private val _vbtRuntimeSettings = MutableStateFlow(
        VbtRuntimeSettings(
            enabled = vbtEnabled,
            velocityLossThresholdPercent = velocityLossThresholdPercent,
            autoEndOnVelocityLoss = autoEndOnVelocityLoss,
        ),
    )
    internal val vbtRuntimeSettings: StateFlow<VbtRuntimeSettings> =
        _vbtRuntimeSettings.asStateFlow()

    internal val autoEndOnVelocityLoss: Boolean
        get() = _vbtRuntimeSettings.value.autoEndOnVelocityLoss

    /**
     * Biomechanics analysis engine for VBT, force curve, and asymmetry analysis.
     * Processes each rep's MetricSamples and exposes results via StateFlow.
     * Reset between sets via ActiveSessionEngine.
     */
    private val biomechanicsLock = Any()
    private val _latestBiomechanicsResult = MutableStateFlow<BiomechanicsRepResult?>(null)
    var biomechanicsEngine = BiomechanicsEngine(velocityLossThresholdPercent)
        private set

    internal fun installBiomechanicsEngine(engine: BiomechanicsEngine) = withPlatformLock(biomechanicsLock) {
        biomechanicsEngine = engine
        _latestBiomechanicsResult.value = null
    }

    internal fun publishBiomechanicsResult(
        engine: BiomechanicsEngine,
        result: BiomechanicsRepResult,
    ): Boolean = withPlatformLock(biomechanicsLock) {
        if (biomechanicsEngine !== engine) return@withPlatformLock false
        _latestBiomechanicsResult.value = result
        true
    }

    internal fun resetBiomechanicsEngine(engine: BiomechanicsEngine = biomechanicsEngine): Boolean = withPlatformLock(biomechanicsLock) {
        if (biomechanicsEngine !== engine) return@withPlatformLock false
        engine.reset()
        _latestBiomechanicsResult.value = null
        true
    }

    internal fun detachBiomechanicsEngine(
        expected: BiomechanicsEngine,
        replacement: BiomechanicsEngine,
    ): Boolean = withPlatformLock(biomechanicsLock) {
        if (biomechanicsEngine !== expected) return@withPlatformLock false
        biomechanicsEngine = replacement
        _latestBiomechanicsResult.value = null
        true
    }

    internal fun updateVbtSettings(
        vbtEnabled: Boolean,
        thresholdPercent: Float,
        autoEnd: Boolean,
    ) {
        require(thresholdPercent in 10f..50f)
        withPlatformLock(biomechanicsLock) {
            biomechanicsEngine.updateVelocityLossThresholdPercent(thresholdPercent)
            _vbtRuntimeSettings.value = VbtRuntimeSettings(
                enabled = vbtEnabled,
                velocityLossThresholdPercent = thresholdPercent,
                autoEndOnVelocityLoss = autoEnd,
            )
        }
    }

    // ===== Power-loss autostop runtime (issue #1392) =====

    private val _powerLossRuntimeSettings = MutableStateFlow(PowerLossRuntimeSettings())
    internal val powerLossRuntimeSettings: StateFlow<PowerLossRuntimeSettings> =
        _powerLossRuntimeSettings.asStateFlow()

    // Issue #1392 (P3 → P5): live power-loss HUD facts. Updated per working rep
    // and at the committed `Ending set…` transition; default is inert (POWER off).
    private val _powerLossHud =
        MutableStateFlow(com.devil.phoenixproject.domain.powerloss.PowerLossHudState())
    internal val powerLossHud: StateFlow<com.devil.phoenixproject.domain.powerloss.PowerLossHudState> =
        _powerLossHud.asStateFlow()

    internal fun setPowerLossHud(state: com.devil.phoenixproject.domain.powerloss.PowerLossHudState) {
        _powerLossHud.value = state
    }

    internal fun updatePowerLossSettings(settings: PowerLossRuntimeSettings) {
        _powerLossRuntimeSettings.value = settings
    }

    /**
     * Rep boundary timestamps for MetricSample segmentation.
     * Each entry marks the completion timestamp of a rep, enabling per-rep metric extraction.
     * Cleared at set completion and workout reset.
     */
    // C3: Thread-safe via MutableStateFlow snapshot
    internal val repBoundaryTimestamps = MutableStateFlow<List<Long>>(emptyList())

    /**
     * Issue #1400 (F2): sample-clock time of the last warmup-only rep notification in the
     * current set (0 = none observed). Working rep 1 starts here when no sample-based warmup
     * mark exists. Cleared with [repBoundaryTimestamps].
     */
    @Volatile
    internal var warmupRepEventSampleMs: Long = 0L

    /**
     * Latest biomechanics result for HUD display.
     * Stable across the per-execution biomechanics engines installed by ActiveSessionEngine.
     */
    val latestBiomechanicsResult: StateFlow<BiomechanicsRepResult?> =
        _latestBiomechanicsResult.asStateFlow()
}

/** One published save-failure offer; [attempt] makes every publication distinct. */
data class WorkoutSaveFailureOffer(val sessionId: String, val attempt: Long)
