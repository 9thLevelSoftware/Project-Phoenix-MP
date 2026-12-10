package com.devil.phoenixproject.presentation.screen

import com.devil.phoenixproject.data.repository.AutoStopUiState
import com.devil.phoenixproject.domain.model.BiomechanicsRepResult
import com.devil.phoenixproject.domain.model.BodyweightVariantOption
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.DropPercentage
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RackItem
import com.devil.phoenixproject.domain.model.RackItemBehavior
import com.devil.phoenixproject.domain.model.RackLoadAdjustment
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.usecase.RepRanges
import com.devil.phoenixproject.presentation.manager.MachineTeardownState
import com.devil.phoenixproject.presentation.manager.RestActionIdentity
import com.devil.phoenixproject.presentation.manager.RestTransitionPlan

/**
 * UI State holder for WorkoutTab.
 * Consolidates all display-only state into a single immutable data class
 * to reduce parameter explosion and optimize recomposition.
 *
 * @property connectionState Current BLE connection status
 * @property workoutState Current workout lifecycle state
 * @property currentMetric Real-time workout metrics from machine
 * @property workoutParameters User-configured workout settings
 * @property repCount Current rep counts (warmup + working)
 * @property repRanges Detected min/max positions for rep counting
 * @property autoStopState Auto-stop countdown state for Just Lift mode
 * @property weightUnit User's preferred weight display unit
 * @property enableVideoPlayback Whether to show exercise demonstration images
 * @property loadedRoutine Currently loaded routine (null for single exercise)
 * @property currentExerciseIndex Index in routine's exercise list
 * @property currentSetIndex Index of current set (0-based) within current exercise
 * @property skippedExercises Indices of exercises user skipped
 * @property completedExercises Indices of completed exercises
 * @property autoplayEnabled Whether to auto-advance after set summary
 * @property canGoBack Whether user can navigate to previous exercise
 * @property canSkipForward Whether user can skip to next exercise
 * @property loadBaselineA Resting load for cable A, used as an activity threshold (engaged when load exceeds this baseline by more than 1 kg)
 * @property loadBaselineB Resting load for cable B, used as an activity threshold (engaged when load exceeds this baseline by more than 1 kg)
 * @property timedExerciseRemainingSeconds Countdown timer for timed exercises (null = not timed)
 * @property isCurrentExerciseBodyweight True when current exercise is bodyweight (no cable engagement)
 */
data class WorkoutUiState(
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val workoutState: WorkoutState = WorkoutState.Idle,
    val currentMetric: WorkoutMetric? = null,
    val currentHeuristicKgMax: Float = 0f, // Echo mode: actual measured force per cable (kg)
    val workoutParameters: WorkoutParameters = WorkoutParameters(
        programMode = ProgramMode.OldSchool,
        reps = 10,
    ),
    val repCount: RepCount = RepCount(),
    val repRanges: RepRanges? = null,
    val autoStopState: AutoStopUiState = AutoStopUiState(),
    val weightUnit: WeightUnit = WeightUnit.KG,
    val enableVideoPlayback: Boolean = true,
    val loadedRoutine: Routine? = null,
    val currentExerciseIndex: Int = 0,
    val currentSetIndex: Int = 0,
    val skippedExercises: Set<Int> = emptySet(),
    val completedExercises: Set<Int> = emptySet(),
    val autoplayEnabled: Boolean = false,
    val summaryCountdownSeconds: Int = 10, // Countdown duration for SetSummary auto-continue (0 = Manual: wait for the user)
    val canGoBack: Boolean = false,
    val canSkipForward: Boolean = false,
    val loadBaselineA: Float = 0f,
    val loadBaselineB: Float = 0f,
    val timedExerciseRemainingSeconds: Int? = null,
    val isCurrentExerciseBodyweight: Boolean = false,
    val latestRepQualityScore: Int? = null,
    val latestBiomechanicsResult: BiomechanicsRepResult? = null,
    // Issue #237: Motion-triggered set start hold progress (0.0-1.0, null = not active)
    val motionStartHoldProgress: Float? = null,
    // Issue #297, #228: Rest timer pause state for UI display
    val isRestPaused: Boolean = false,
    // Phase 35C: Variable warm-up set state for HUD display
    // -1 = not in warm-up phase, 0+ = current warm-up set index
    val currentWarmupSetIndex: Int = -1,
    // Issue #113: Just Lift visual rest countdown (null = not resting, 0 = done)
    val justLiftRestCountdown: Int? = null,
    // Issue #190: Exercise timer pause state for timed exercise controls
    val isExerciseTimerPaused: Boolean = false,
    // Issue #313: VBT velocity loss threshold for HUD visualization
    val vbtEnabled: Boolean = true,
    val velocityLossThresholdPercent: Int = 20,
    // Issue #266/#410: Configurable weight step from user preferences (kg)
    val weightStepKg: Float = 0.25f,
    val rackLoadAdjustment: RackLoadAdjustment = RackLoadAdjustment(),
    val rackItems: List<RackItem> = emptyList(),
    val activeRackItemIds: List<String> = emptyList(),
    val activeRackBehaviorOverrides: Map<String, RackItemBehavior> = emptyMap(),
    val machineTeardownState: MachineTeardownState = MachineTeardownState.Ready,
    val restTransitionPlan: RestTransitionPlan? = null,
    // Issue #850: newest-first IDs behind the Just Lift tagging picker's Recent chip
    val recentJustLiftExerciseIds: List<String> = emptyList(),
    // Issue #1018: terminal routine set summary (session query, not list position) —
    // drives the Complete Routine label and the Add Exercise entry point. Defaults false
    // so preview states stay non-terminal and the add button stays hidden.
    val isTerminalRoutineSummary: Boolean = false,
)

/**
 * Action callbacks for WorkoutTab.
 * Separates UI events from state to keep the composable clean
 * and make testing easier.
 */
interface WorkoutActions {
    /** Start BLE scanning for Phoenix machines */
    fun onScan()

    /** Estimated seconds for the given remaining routine; null hides the time on the progress line. */
    suspend fun estimateRemainingSeconds(remaining: Routine): Int? = null

    fun onRetryWorkoutTeardown()

    fun onReconnectWorkoutTeardown()

    /** Stop the current workout */
    fun onStopWorkout()

    /** Skip rest timer and proceed immediately */
    fun onSkipRest()

    fun onSkipRest(identity: RestActionIdentity) = onSkipRest()

    fun onAcceptDropSet(identity: RestActionIdentity, percentage: DropPercentage) {}

    fun onDeclineDropSet(identity: RestActionIdentity) {}

    /** Extend rest timer by given seconds (Issue #297, #228) */
    fun onExtendRest(seconds: Int)

    /** Toggle rest timer pause/resume (Issue #297, #228) */
    fun onToggleRestPause()

    /** Reset rest timer to original duration (Issue #297, #228) */
    fun onResetRest()

    /** Skip countdown and start workout immediately */
    fun onSkipCountdown()

    /** Proceed from set summary to next set/exercise */
    fun onProceedFromSummary()

    /** Log RPE (Rate of Perceived Exertion) for current set */
    fun onRpeLogged(rpe: Int)

    /** Reset state to start a new workout */
    fun onResetForNewWorkout()

    /** Advance to next exercise in routine */
    fun onStartNextExercise()

    /** Jump to specific exercise by index */
    fun onJumpToExercise(index: Int)

    /** Update workout parameters */
    fun onUpdateParameters(params: WorkoutParameters)

    /** Update the next set's runtime equipment selection. */
    fun onUpdateRackSelection(itemIds: List<String>)

    /** Update the next set's runtime equipment behavior overrides. */
    fun onUpdateRackBehaviorOverrides(overrides: Map<String, RackItemBehavior>)

    /** Convert kg to display unit */
    fun kgToDisplay(kg: Float, unit: WeightUnit): Float

    /** Convert display unit to kg */
    fun displayToKg(display: Float, unit: WeightUnit): Float

    /** Format weight with unit */
    fun formatWeight(weight: Float, unit: WeightUnit): String

    /** Tag an already-saved Just Lift session from the set summary. */
    suspend fun onTagJustLiftSessionExercise(sessionId: String, exercise: Exercise, isAmrap: Boolean)

    /** #972: remove the exercise label from an already-saved Just Lift session. */
    suspend fun onClearJustLiftSessionExercise(sessionId: String)

    /** Pause the exercise timer for timed exercises (Issue #190) */
    fun onPauseExerciseTimer()

    /** Resume the exercise timer for timed exercises (Issue #190) */
    fun onResumeExerciseTimer()

    /** Reset the exercise timer to original duration (Issue #190) */
    fun onResetExerciseTimer()

    /** Confirm performed reps for a timed bodyweight set. */
    fun onConfirmBodyweightSetResult(reps: Int, variant: BodyweightVariantOption)

    /**
     * Issue #1018: append one extra exercise to the current session's in-memory routine from
     * the terminal set summary. Session-only — never writes the saved routine template.
     * Returns false when the append is refused (non-terminal summary, Just Lift, temp
     * single-exercise, a proceed already in flight, or a rejected successor rebind).
     */
    fun onAppendExerciseToActiveSession(exercise: RoutineExercise): Boolean = false

    /** Issue #1018: hold the manager-level summary auto-advance before the add flow opens. */
    fun onCancelSummaryAutoAdvance() {}

    /**
     * Swap routine exercise [exerciseIndex] to [replacement] for the rest of this workout; null
     * swaps back to the prescribed exercise. Session only. Returns false when refused.
     */
    fun onSwapExercise(exerciseIndex: Int, replacement: Exercise?): Boolean = false

    /** Whether routine exercise [exerciseIndex] can be swapped right now (hides Swap when not). */
    fun canSwapExercise(exerciseIndex: Int): Boolean = false

    /** The swap picker opened (true) or closed: while open, rest autoplay waits at 0. */
    fun onSwapPickerOpenChanged(open: Boolean) {}
}

/**
 * Creates WorkoutActions implementation that delegates to provided lambdas.
 * Used to bridge between ViewModel and composable.
 */
fun workoutActions(
    onScan: () -> Unit,
    onRetryWorkoutTeardown: () -> Unit = {},
    onReconnectWorkoutTeardown: () -> Unit = {},
    onStopWorkout: () -> Unit,
    onSkipRest: () -> Unit,
    onSkipRestWithIdentity: (RestActionIdentity) -> Unit = { onSkipRest() },
    onAcceptDropSetAction: (RestActionIdentity, DropPercentage) -> Unit = { _, _ -> },
    onDeclineDropSetAction: (RestActionIdentity) -> Unit = {},
    onExtendRest: (Int) -> Unit = {},
    onToggleRestPause: () -> Unit = {},
    onResetRest: () -> Unit = {},
    onSkipCountdown: () -> Unit,
    onProceedFromSummary: () -> Unit,
    onRpeLogged: (Int) -> Unit,
    onResetForNewWorkout: () -> Unit,
    onStartNextExercise: () -> Unit,
    onJumpToExercise: (Int) -> Unit,
    onUpdateParameters: (WorkoutParameters) -> Unit,
    onUpdateRackSelection: (List<String>) -> Unit = {},
    onUpdateRackBehaviorOverrides: (Map<String, RackItemBehavior>) -> Unit = {},
    kgToDisplay: (Float, WeightUnit) -> Float,
    displayToKg: (Float, WeightUnit) -> Float,
    formatWeight: (Float, WeightUnit) -> String,
    onTagJustLiftSessionExercise: suspend (String, Exercise, Boolean) -> Unit = { _, _, _ -> },
    onClearJustLiftSessionExercise: suspend (String) -> Unit = {},
    onPauseExerciseTimer: () -> Unit = {},
    onResumeExerciseTimer: () -> Unit = {},
    onResetExerciseTimer: () -> Unit = {},
    onConfirmBodyweightSetResult: (Int, BodyweightVariantOption) -> Unit = { _, _ -> },
    onAppendExerciseToActiveSession: (RoutineExercise) -> Boolean = { false },
    onCancelSummaryAutoAdvance: () -> Unit = {},
    onSwapExercise: (Int, Exercise?) -> Boolean = { _, _ -> false },
    canSwapExercise: (Int) -> Boolean = { false },
    onSwapPickerOpenChanged: (Boolean) -> Unit = {},
    estimateRemainingSeconds: suspend (Routine) -> Int? = { null },
): WorkoutActions = object : WorkoutActions {
    override fun onScan() = onScan()
    override suspend fun estimateRemainingSeconds(remaining: Routine) = estimateRemainingSeconds(remaining)
    override fun onRetryWorkoutTeardown() = onRetryWorkoutTeardown()
    override fun onReconnectWorkoutTeardown() = onReconnectWorkoutTeardown()
    override fun onStopWorkout() = onStopWorkout()
    override fun onSkipRest() = onSkipRest()
    override fun onSkipRest(identity: RestActionIdentity) = onSkipRestWithIdentity(identity)
    override fun onAcceptDropSet(identity: RestActionIdentity, percentage: DropPercentage) = onAcceptDropSetAction(identity, percentage)
    override fun onDeclineDropSet(identity: RestActionIdentity) = onDeclineDropSetAction(identity)
    override fun onExtendRest(seconds: Int) = onExtendRest(seconds)
    override fun onToggleRestPause() = onToggleRestPause()
    override fun onResetRest() = onResetRest()
    override fun onSkipCountdown() = onSkipCountdown()
    override fun onProceedFromSummary() = onProceedFromSummary()
    override fun onRpeLogged(rpe: Int) = onRpeLogged(rpe)
    override fun onResetForNewWorkout() = onResetForNewWorkout()
    override fun onStartNextExercise() = onStartNextExercise()
    override fun onJumpToExercise(index: Int) = onJumpToExercise(index)
    override fun onUpdateParameters(params: WorkoutParameters) = onUpdateParameters(params)
    override fun onUpdateRackSelection(itemIds: List<String>) = onUpdateRackSelection(itemIds)
    override fun onUpdateRackBehaviorOverrides(overrides: Map<String, RackItemBehavior>) = onUpdateRackBehaviorOverrides(overrides)
    override fun kgToDisplay(kg: Float, unit: WeightUnit) = kgToDisplay(kg, unit)
    override fun displayToKg(display: Float, unit: WeightUnit) = displayToKg(display, unit)
    override fun formatWeight(weight: Float, unit: WeightUnit) = formatWeight(weight, unit)
    override suspend fun onTagJustLiftSessionExercise(sessionId: String, exercise: Exercise, isAmrap: Boolean) = onTagJustLiftSessionExercise(sessionId, exercise, isAmrap)
    override suspend fun onClearJustLiftSessionExercise(sessionId: String) = onClearJustLiftSessionExercise(sessionId)
    override fun onPauseExerciseTimer() = onPauseExerciseTimer()
    override fun onResumeExerciseTimer() = onResumeExerciseTimer()
    override fun onResetExerciseTimer() = onResetExerciseTimer()
    override fun onConfirmBodyweightSetResult(reps: Int, variant: BodyweightVariantOption) = onConfirmBodyweightSetResult(reps, variant)
    override fun onAppendExerciseToActiveSession(exercise: RoutineExercise) = onAppendExerciseToActiveSession(exercise)
    override fun onCancelSummaryAutoAdvance() = onCancelSummaryAutoAdvance()
    override fun onSwapExercise(exerciseIndex: Int, replacement: Exercise?) = onSwapExercise(exerciseIndex, replacement)
    override fun canSwapExercise(exerciseIndex: Int) = canSwapExercise(exerciseIndex)
    override fun onSwapPickerOpenChanged(open: Boolean) = onSwapPickerOpenChanged(open)
}
