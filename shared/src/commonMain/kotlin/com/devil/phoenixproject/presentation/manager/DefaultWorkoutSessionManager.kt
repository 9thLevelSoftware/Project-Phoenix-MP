package com.devil.phoenixproject.presentation.manager

import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.data.integration.ExternalActivityRepository
import com.devil.phoenixproject.data.integration.HealthIntegration
import com.devil.phoenixproject.data.integration.IntegrationSyncCursorRepository
import com.devil.phoenixproject.data.preferences.PreferencesManager
import com.devil.phoenixproject.data.preferences.RecentJustLiftExerciseStore
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeLookupKey
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeRepository
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeResumeResult
import com.devil.phoenixproject.data.repository.ManualResumeContinuation
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeRowRevision
import com.devil.phoenixproject.data.repository.BleRepository
import com.devil.phoenixproject.data.repository.CompletedSetRepository
import com.devil.phoenixproject.data.repository.EquipmentRackRepository
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.PersonalRecordRepository
import com.devil.phoenixproject.data.repository.ProfileExerciseBaselineRepository
import com.devil.phoenixproject.data.repository.ProfileRecoveryActivityTracker
import com.devil.phoenixproject.data.repository.TrainingCycleRepository
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.data.sync.SyncTriggerManager
import com.devil.phoenixproject.domain.model.AppliedRoutineModifier
import com.devil.phoenixproject.domain.model.BodyweightVariantOption
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.DropSetConfiguration
import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.HapticEvent
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RackItemBehavior
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.RepCountTiming
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.RoutineLaunchOrigin
import com.devil.phoenixproject.domain.model.SessionBodyweightAction
import com.devil.phoenixproject.domain.model.SessionBodyweightState
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.domain.model.elapsedRealtimeMillis
import com.devil.phoenixproject.domain.usecase.ApplyEquipmentRackLoadUseCase
import com.devil.phoenixproject.domain.usecase.ApplyRoutineModifierUseCase
import com.devil.phoenixproject.domain.usecase.DropSetEligibilityPolicy
import com.devil.phoenixproject.domain.usecase.RecommendWeightAdjustmentUseCase
import com.devil.phoenixproject.domain.usecase.RegenerateFiveThreeOneRoutinesUseCase
import com.devil.phoenixproject.domain.usecase.RepCounterFromMachine
import com.devil.phoenixproject.domain.usecase.ResolveRoutineWeightsUseCase
import com.devil.phoenixproject.getPlatform
import com.devil.phoenixproject.presentation.powerloss.powerLossRuntimeSettingsFor
import com.devil.phoenixproject.util.DataBackupManager
import com.devil.phoenixproject.util.KmpUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// ===== Data classes that move with DefaultWorkoutSessionManager =====

/**
 * Data class for storing Just Lift session defaults.
 */
data class JustLiftDefaults(
    val weightPerCableKg: Float,
    val weightChangePerRep: Int, // In display units (kg or lbs based on user preference)
    val workoutModeId: Int, // 0=OldSchool, 1=Pump, 10=Echo
    val eccentricLoadPercentage: Int = 100,
    val echoLevelValue: Int = 1, // 0=Hard, 1=Harder, 2=Hardest, 3=Epic
    val stallDetectionEnabled: Boolean = true, // Stall detection auto-stop toggle
    val repCountTimingName: String = "TOP", // RepCountTiming enum name for persistence
    val restSeconds: Int = 60, // Rest timer between sets (0 = off, 5-300 in 5s increments)
) {
    /**
     * Convert stored mode ID to ProgramMode
     */
    fun toProgramMode(): ProgramMode = ProgramMode.fromModeValue(workoutModeId)

    /**
     * Get EccentricLoad from stored percentage
     */
    fun getEccentricLoad(): EccentricLoad = when (eccentricLoadPercentage) {
        0 -> EccentricLoad.LOAD_0
        50 -> EccentricLoad.LOAD_50
        75 -> EccentricLoad.LOAD_75
        100 -> EccentricLoad.LOAD_100
        110 -> EccentricLoad.LOAD_110
        120 -> EccentricLoad.LOAD_120
        130 -> EccentricLoad.LOAD_130
        140 -> EccentricLoad.LOAD_140
        150 -> EccentricLoad.LOAD_150
        else -> EccentricLoad.LOAD_100
    }

    /**
     * Get EchoLevel from stored value
     */
    fun getEchoLevel(): EchoLevel = EchoLevel.entries.getOrElse(echoLevelValue) { EchoLevel.HARDER }

    /**
     * Get RepCountTiming from stored name
     */
    fun getRepCountTiming(): RepCountTiming = try {
        RepCountTiming.valueOf(repCountTimingName)
    } catch (_: Exception) {
        RepCountTiming.TOP
    }
}

/**
 * Data class for resumable workout progress information.
 * Used to display progress in the Resume/Restart dialog.
 */
data class ResumableProgressInfo(
    val exerciseName: String,
    val currentSet: Int,
    val totalSets: Int,
    val currentExercise: Int,
    val totalExercises: Int,
)

internal fun isWorkoutRecoveryBlocking(state: WorkoutState): Boolean = when (state) {
    WorkoutState.Idle,
    WorkoutState.Completed,
    WorkoutState.RoutineComplete,
    is WorkoutState.Error,
    -> false
    else -> true
}

data class RoutineResumeManagerGeneration(
    val configurationInputEpoch: Long,
    val recoveryPublicationEpoch: Long,
)

sealed interface RoutineResumeHandle {
    val selectedProfileId: String
    val selectedRoutine: Routine
    val progressInfo: ResumableProgressInfo
    val launchOrigin: RoutineLaunchOrigin
    val cycleId: String?
    val cycleDayNumber: Int?
    val managerGeneration: RoutineResumeManagerGeneration

    data class InMemory(
        override val selectedProfileId: String,
        override val selectedRoutine: Routine,
        val activeRoutineSnapshot: Routine,
        override val progressInfo: ResumableProgressInfo,
        override val launchOrigin: RoutineLaunchOrigin,
        override val cycleId: String?,
        override val cycleDayNumber: Int?,
        override val managerGeneration: RoutineResumeManagerGeneration,
        val exerciseIndex: Int,
        val setIndex: Int,
        val routineSessionId: String?,
        val activeLaunchOrigin: RoutineLaunchOrigin,
        val activeCycleId: String?,
        val activeCycleDayNumber: Int?,
    ) : RoutineResumeHandle

    data class Persisted(
        override val selectedProfileId: String,
        override val selectedRoutine: Routine,
        val lookupKey: ActiveWorkoutRuntimeLookupKey,
        val rowRevision: ActiveWorkoutRuntimeRowRevision,
        override val progressInfo: ResumableProgressInfo,
        override val launchOrigin: RoutineLaunchOrigin,
        override val cycleId: String?,
        override val cycleDayNumber: Int?,
        override val managerGeneration: RoutineResumeManagerGeneration,
        val manualRecoveryCoordinates: RestTransitionPlan.Coordinates?,
    ) : RoutineResumeHandle
}

sealed interface RoutineResumeDiscovery {
    data object Missing : RoutineResumeDiscovery
    data object RetryableFailure : RoutineResumeDiscovery
    data object Superseded : RoutineResumeDiscovery
    data class Candidate(val handle: RoutineResumeHandle) : RoutineResumeDiscovery
}

sealed interface RoutineResumeDiscardResult {
    data object Discarded : RoutineResumeDiscardResult
    data object Missing : RoutineResumeDiscardResult
    data object RetryableFailure : RoutineResumeDiscardResult
    data object Superseded : RoutineResumeDiscardResult
}

/**
 * Event emitted when a training cycle day is completed after a workout.
 * Consumed by TrainingCyclesScreen to show completion feedback.
 */
data class CycleDayCompletionEvent(
    val dayNumber: Int,
    val dayName: String?,
    val isRotationComplete: Boolean,
    val rotationCount: Int,
    val newWeekNumber: Int? = null,
    val tmBumped: Boolean = false,
)

// ===== DefaultWorkoutSessionManager =====

/**
 * Orchestration layer for the workout system. Delegates to sub-managers:
 * - [WorkoutCoordinator]: Shared state bus (zero business logic)
 * - [RoutineFlowManager]: Routine CRUD, navigation, supersets
 * - [ActiveSessionEngine]: Workout lifecycle, BLE commands, auto-stop, rest timer, session persistence
 *
 * This class wires the sub-managers together and provides the public API consumed by MainViewModel.
 */
class DefaultWorkoutSessionManager(
    private val bleRepository: BleRepository,
    private val workoutRepository: WorkoutRepository,
    private val exerciseRepository: ExerciseRepository,
    private val personalRecordRepository: PersonalRecordRepository,
    private val profileExerciseBaselineRepository: ProfileExerciseBaselineRepository,
    private val repCounter: RepCounterFromMachine,
    private val preferencesManager: PreferencesManager,
    private val gamificationManager: GamificationManager,
    private val trainingCycleRepository: TrainingCycleRepository,
    private val completedSetRepository: CompletedSetRepository,
    private val activeWorkoutRuntimeRepository: ActiveWorkoutRuntimeRepository,
    private val dropSetEligibilityPolicy: DropSetEligibilityPolicy,
    private val dropSetConfigurationProvider: (RoutineExercise) -> DropSetConfiguration = { exercise ->
        DropSetConfiguration(
            enabled = exercise.dropSetEnabled,
            minimumWeightPerCableKg = exercise.dropSetMinWeightKg,
        )
    },
    private val transitionIdGenerator: () -> String = KmpUtils::randomUUID,
    private val offerIdGenerator: () -> String = KmpUtils::randomUUID,
    private val syncTriggerManager: SyncTriggerManager?,
    private val resolveWeightsUseCase: ResolveRoutineWeightsUseCase,
    private val applyRoutineModifierUseCase: ApplyRoutineModifierUseCase,
    private val recommendWeightAdjustmentUseCase: RecommendWeightAdjustmentUseCase,
    private val equipmentRackRepository: EquipmentRackRepository,
    private val applyEquipmentRackLoadUseCase: ApplyEquipmentRackLoadUseCase,
    private val settingsManager: SettingsManager,
    private val dataBackupManager: DataBackupManager? = null,
    private val userProfileRepository: UserProfileRepository,
    private val healthIntegration: HealthIntegration? = null,
    private val externalActivityRepository: ExternalActivityRepository? = null,
    private val workoutServiceController: WorkoutServiceController,
    private val healthExportCursorRepository: IntegrationSyncCursorRepository? = null,
    private val scope: CoroutineScope,
    private val machineSafetyCoordinator: MachineSafetyCoordinator? = null,
    private val profileRecoveryActivityTracker: ProfileRecoveryActivityTracker? = null,
    private val hrmBleManager: HrmBleManager? = null,
    private val onRoutineBoundary: () -> Unit = { hrmBleManager?.requestRoutineBoundaryReconnect() },
    private val recentJustLiftExerciseStore: RecentJustLiftExerciseStore? = null,
    private val biomechanicsDispatcher: CoroutineDispatcher = Dispatchers.Default,
    powerLossControlSource: PowerLossControlSource? = null,
    private val oldSchoolFastLoadPolicy: OldSchoolFastLoadPolicy = OldSchoolFastLoadPolicy(false),
    private val biomechanicsRepProcessor: BiomechanicsRepProcessor = BiomechanicsRepProcessor.Default,
    private val beforeVbtCommit: (executionId: Long, sessionId: String, repNumber: Int) -> Unit = { _, _, _ -> },
    private val afterVbtDecisionCommit: (executionId: Long, sessionId: String, repNumber: Int) -> Unit = { _, _, _ -> },
    private val afterCompletionClaim: (executionId: Long, sessionId: String, reason: SetEndReason) -> Unit = { _, _, _ -> },
    private val beforeBodyweightCompletionClaim: (executionId: Long, sessionId: String) -> Unit = { _, _ -> },
    private val afterBodyweightCompletionConsume: (executionId: Long, sessionId: String) -> Unit = { _, _ -> },
    private val afterResetInvalidation: (executionId: Long, sessionId: String) -> Unit = { _, _ -> },
    private val afterExecutionBegin: (outgoingExecutionId: Long?, executionId: Long) -> Unit = { _, _ -> },
    private val elapsedRealtimeProvider: () -> Long = ::elapsedRealtimeMillis,
    private val wallClockMillisProvider: () -> Long = ::currentTimeMillis,
    private val _hapticEvents: MutableSharedFlow<HapticEvent> = MutableSharedFlow(
        extraBufferCapacity = 32,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.SUSPEND,
    ),
) : WorkoutStateProvider {
    /** Test seam for proving transition-owned successor lookup behavior. */
    internal var restTransitionNavigationLookupsForTest: Int = 0

    /** Test seam for ordering assertions around durable transition consumption. */
    internal var restTransitionNavigationLookupObserverForTest: (() -> Unit)? = null

    private val isIosPlatform = getPlatform().name.startsWith("iOS")

    /**
     * Issue #1226: host tests cannot construct an iOS platform; this override lets them
     * arm the manager-level summary auto-advance fallback (DefaultWorkoutSessionManager's
     * `scope.launch` collector) and prove it stays inert at a terminal summary.
     */
    internal var isIosPlatformOverrideForTest: Boolean? = null

    /**
     * Manager-level summary auto-advance decision (iOS fallback; on other platforms the
     * job is never armed). Issue #1226: inert at a real routine's terminal summary — one
     * of the three auto-advance schedulers (engine delay, Compose countdown, this job)
     * that must not fire there. An explicit user tap still proceeds via the no-args
     * [proceedFromSummary].
     */
    internal fun shouldAutoAdvanceSummaryInManager(
        summaryCountdownSeconds: Int,
        isIos: Boolean = isIosPlatformOverrideForTest ?: isIosPlatform,
    ): Boolean {
        val params = coordinator._workoutParameters.value
        // Issue #1391: no summary auto-advance while a remote set-control operation
        // owns the no-autostart authority window.
        return isIos &&
            summaryCountdownSeconds > 0 &&
            !params.isJustLift &&
            !params.isAMRAP &&
            !activeSessionEngine.isRemoteSetControlHoldActive() &&
            !activeSessionEngine.isTerminalRoutineStep()
    }
    private var summaryAutoAdvanceJob: Job? = null

    /**
     * Issue #1018: holds EVERY summary auto-advance path for the current summary while the
     * Add Exercise flow is open. Set by [cancelSummaryAutoAdvance] before any dialog opens,
     * cleared when a fresh summary is emitted (StateFlow never re-emits an equal
     * `SetSummary`, so the hold sticks for this summary). This covers not only the
     * manager-level [summaryAutoAdvanceJob] but also the engine's Issue #320 auto-advance
     * (`ActiveSessionEngine` calls `flowDelegate.proceedFromSummary(completion)` after the
     * summary delay) — without holding that path, waiting past the old countdown completes
     * the routine while the picker or sheet is open, violating acceptance criterion 7.
     */
    private var summaryAutoAdvanceHeld = false

    private data class WorkoutServiceInputs(
        val workoutState: WorkoutState,
        val justLiftRestCountdown: Int?,
        val loadedRoutine: Routine?,
        val currentExerciseIndex: Int,
        val currentSetIndex: Int,
    )

    // ===== Coordinator: Shared state bus for all workout state =====
    val coordinator = run {
        val prefs = settingsManager.userPreferences.value
        WorkoutCoordinator(
            _hapticEvents = _hapticEvents,
            vbtEnabled = prefs.vbtEnabled,
            velocityLossThresholdPercent = prefs.velocityLossThresholdPercent.toFloat(),
            autoEndOnVelocityLoss = prefs.autoEndOnVelocityLoss,
        )
    }

    // ===== RoutineFlowManager: Handles routine CRUD, navigation, superset logic =====
    val routineFlowManager = RoutineFlowManager(
        coordinator = coordinator,
        workoutRepository = workoutRepository,
        exerciseRepository = exerciseRepository,
        resolveWeightsUseCase = resolveWeightsUseCase,
        applyRoutineModifierUseCase = applyRoutineModifierUseCase,
        userProfileRepository = userProfileRepository,
        equipmentRackRepository = equipmentRackRepository,
        applyEquipmentRackLoadUseCase = applyEquipmentRackLoadUseCase,
        scope = scope,
        syncTriggerManager = syncTriggerManager,
    ).also { rfm ->
        rfm.lifecycleDelegate = object : RoutineFlowManager.WorkoutLifecycleDelegate {
            override fun resetRepCounter() {
                repCounter.reset()
            }
            override fun startWorkout(skipCountdown: Boolean) {
                this@DefaultWorkoutSessionManager.startWorkout(skipCountdown = skipCountdown)
            }
            override fun requestTeardownForTransition(
                expectedLease: ExecutionLease?,
                reason: TeardownReason,
                afterReady: () -> Unit,
            ): Boolean = activeSessionEngine.requestTeardownForTransition(expectedLease, reason, afterReady)
            override fun hasOwnedResetTeardown(profileId: String): Boolean = activeSessionEngine.hasOwnedResetTeardown(profileId)
            override fun currentExecutionLeaseOrNull(): ExecutionLease? = activeSessionEngine.currentExecutionLeaseOrNull()
            override fun isCurrentExecution(lease: ExecutionLease): Boolean = activeSessionEngine.isCurrentExecution(lease)
            override fun setWorkoutParametersInternal(params: WorkoutParameters) {
                this@DefaultWorkoutSessionManager.setWorkoutParametersInternal(params)
            }
            override fun mutateConfigurationInputs(block: () -> Unit) {
                activeSessionEngine.mutateConfigurationInputs(block)
            }
            override fun mutateConfigurationInputsIf(
                candidateStillCurrent: () -> Boolean,
                block: () -> Unit,
            ): Boolean = activeSessionEngine.mutateConfigurationInputsIf(candidateStillCurrent, block)
            override fun <T> captureConfigurationInputs(block: () -> T): ConfigurationInputCapture<T> = activeSessionEngine.captureConfigurationInputs(block)
            override fun resolveOccurrenceSetWeight(exercise: RoutineExercise, setIndex: Int): Float = activeSessionEngine.resolveOccurrenceSetWeight(exercise, setIndex)
            override fun beginRoutineCompletedRuntimeCleanup() = activeSessionEngine.beginRoutineCompletedRuntimeCleanup()
            override fun currentRoutineEffortRun() = activeSessionEngine.routineEffortRun.value.value
            override fun beginRoutineRun() = activeSessionEngine.beginRoutineRun()
            override fun beginRoutineAbandonmentRuntimeCleanup() = activeSessionEngine.beginRoutineAbandonmentRuntimeCleanup()
            override fun rebindTerminalSuccessor(newExerciseIndex: Int): Boolean = activeSessionEngine.rebindTerminalSuccessor(newExerciseIndex)
            override fun completeRoutineRun(backupTag: String) = activeSessionEngine.completeRoutineRun(backupTag = backupTag)
            override fun invalidateSkippedExecutionLease(lease: ExecutionLease) = activeSessionEngine.invalidateSkippedExecutionLease(lease)
            override fun clearRestTransitionForExerciseSkip() = activeSessionEngine.clearRestTransitionForExerciseSkip()
        }
    }

    // ===== ActiveSessionEngine: Handles workout lifecycle, BLE, auto-stop, rest timer =====
    val activeSessionEngine = ActiveSessionEngine(
        coordinator = coordinator,
        bleRepository = bleRepository,
        workoutRepository = workoutRepository,
        exerciseRepository = exerciseRepository,
        repCounter = repCounter,
        preferencesManager = preferencesManager,
        gamificationManager = gamificationManager,
        trainingCycleRepository = trainingCycleRepository,
        completedSetRepository = completedSetRepository,
        activeWorkoutRuntimeRepository = activeWorkoutRuntimeRepository,
        dropSetEligibilityPolicy = dropSetEligibilityPolicy,
        dropSetConfigurationProvider = dropSetConfigurationProvider,
        transitionIdGenerator = transitionIdGenerator,
        offerIdGenerator = offerIdGenerator,
        syncTriggerManager = syncTriggerManager,
        recommendWeightAdjustmentUseCase = recommendWeightAdjustmentUseCase,
        equipmentRackRepository = equipmentRackRepository,
        applyEquipmentRackLoadUseCase = applyEquipmentRackLoadUseCase,
        settingsManager = settingsManager,
        userProfileRepository = userProfileRepository,
        scope = scope,
        machineSafetyCoordinator = machineSafetyCoordinator,
        biomechanicsDispatcher = biomechanicsDispatcher,
        biomechanicsRepProcessor = biomechanicsRepProcessor,
        powerLossControlSource = powerLossControlSource ?: RepositoryPowerLossControlSource(bleRepository),
        oldSchoolFastLoadPolicy = oldSchoolFastLoadPolicy,
        beforeVbtCommit = beforeVbtCommit,
        afterVbtDecisionCommit = afterVbtDecisionCommit,
        afterCompletionClaim = afterCompletionClaim,
        beforeBodyweightCompletionClaim = beforeBodyweightCompletionClaim,
        afterBodyweightCompletionConsume = afterBodyweightCompletionConsume,
        afterResetInvalidation = afterResetInvalidation,
        afterExecutionBegin = afterExecutionBegin,
        regenerateFiveThreeOneUseCase = RegenerateFiveThreeOneRoutinesUseCase(
            trainingCycleRepository = trainingCycleRepository,
            workoutRepository = workoutRepository,
            baselineRepository = profileExerciseBaselineRepository,
        ),
        dataBackupManager = dataBackupManager,
        healthIntegration = healthIntegration,
        externalActivityRepository = externalActivityRepository,
        healthExportCursorRepository = healthExportCursorRepository,
        elapsedRealtimeProvider = elapsedRealtimeProvider,
        wallClockMillisProvider = wallClockMillisProvider,
        hrmBleManager = hrmBleManager,
        onAcceptedRoutineSetStart = ::requestRoutineBoundary,
    )

    companion object {
        /** Prefix for temporary single exercise routines to identify them for cleanup */
        const val TEMP_SINGLE_EXERCISE_PREFIX = "temp_single_"
    }

    init {
        Logger.d("DefaultWorkoutSessionManager initialized")
        // Collectors #1-2 run in RoutineFlowManager (constructed first).
        // Collectors #3-8 run in ActiveSessionEngine (constructed second).
        // Construction order preserves original collector ordering.

        // Wire ActiveSessionEngine's flow delegate to RoutineFlowManager.
        // Done in init block (not .also) so `this` is DefaultWorkoutSessionManager,
        // which has access to RoutineFlowManager's internal members.
        activeSessionEngine.flowDelegate = object : ActiveSessionEngine.WorkoutFlowDelegate {
            override fun hasCurrentRoutineReplacement(): Boolean = routineFlowManager.hasCurrentRoutineReplacement()
            override fun loadRoutine(routine: Routine) = routineFlowManager.loadRoutine(routine)
            override suspend fun loadRoutineAsync(routine: Routine): Boolean = routineFlowManager.loadRoutineAsync(routine)
            override suspend fun loadRoutineForResumeAsync(
                routine: Routine,
                launchOrigin: RoutineLaunchOrigin,
                cycleId: String?,
                cycleDayNumber: Int?,
                reportUnavailable: Boolean,
                publicationStillCurrent: () -> Boolean,
            ): Boolean = routineFlowManager.loadRoutineForResumeAsync(
                routine = routine,
                launchOrigin = launchOrigin,
                cycleId = cycleId,
                cycleDayNumber = cycleDayNumber,
                publicationStillCurrent = publicationStillCurrent,
                reportUnavailable = reportUnavailable,
            )
            override fun publishRecoveredRunStart(preparation: RoutineRecoveryPreparation, commit: (() -> Unit) -> Boolean) =
                routineFlowManager.publishRecoveredRunStart(preparation, commit)

            override suspend fun prepareRoutineForRecovery(
                routine: Routine,
                exerciseIndex: Int,
                setIndex: Int,
                launchOrigin: RoutineLaunchOrigin,
                cycleId: String?,
                cycleDayNumber: Int?,
                publicationStillCurrent: suspend () -> Boolean,
                publishWeightFailure: suspend (RoutineWeightFailure?) -> Boolean,
            ): RoutineRecoveryPreparation? = routineFlowManager.prepareRoutineForRecovery(
                routine = routine,
                exerciseIndex = exerciseIndex,
                setIndex = setIndex,
                launchOrigin = launchOrigin,
                cycleId = cycleId,
                cycleDayNumber = cycleDayNumber,
                publicationStillCurrent = publicationStillCurrent,
                publishWeightFailure = publishWeightFailure,
            )
            override fun enterSetReady(exerciseIndex: Int, setIndex: Int) = routineFlowManager.enterSetReady(exerciseIndex, setIndex)
            override fun enterSetReadyWithAdjustments(exerciseIndex: Int, setIndex: Int, adjustedWeight: Float, adjustedReps: Int) = routineFlowManager.enterSetReadyWithAdjustments(exerciseIndex, setIndex, adjustedWeight, adjustedReps)
            override fun skipCurrentExerciseAndEnterNextStep(): Boolean = routineFlowManager.skipCurrentExerciseAndEnterNextStep()
            override fun showRoutineComplete() = routineFlowManager.showRoutineComplete()
            override fun getCurrentExercise(): RoutineExercise? = routineFlowManager.getCurrentExercise()
            override fun getNextStepForRecovery(routine: Routine, exerciseIndex: Int, setIndex: Int): Pair<Int, Int>? =
                successorStep(routine, exerciseIndex, setIndex)
            override fun getRoutineNextStep(routine: Routine, exerciseIndex: Int, setIndex: Int): Pair<Int, Int>? =
                routineFlowManager.getNextStep(routine, exerciseIndex, setIndex)
            override fun getNextStep(routine: Routine, exerciseIndex: Int, setIndex: Int): Pair<Int, Int>? {
                restTransitionNavigationLookupsForTest++
                restTransitionNavigationLookupObserverForTest?.invoke()
                return successorStep(routine, exerciseIndex, setIndex)
            }
            override fun isSameExercise(a: RoutineExercise, b: RoutineExercise): Boolean = routineFlowManager.isSameExercise(a, b)
            override fun isInSuperset(): Boolean = routineFlowManager.isInSuperset()
            override fun calculateNextExerciseName(
                isSingleExercise: Boolean,
                currentExercise: RoutineExercise?,
                routine: Routine?,
            ): String = routineFlowManager.calculateNextExerciseName(isSingleExercise, currentExercise, routine)
            override fun calculateIsLastExercise(isSingleExercise: Boolean, currentExercise: RoutineExercise?, routine: Routine?): Boolean = routineFlowManager.calculateIsLastExercise(isSingleExercise, currentExercise, routine)
            override fun clearCycleContext() = routineFlowManager.clearCycleContext()
            override fun seedRackSelectionForExercise(exerciseIndex: Int) = routineFlowManager.seedRackSelectionForExercise(exerciseIndex)
            override fun proceedFromSummary(completion: SetExecutionCompletion) = this@DefaultWorkoutSessionManager.proceedFromSummary(completion)
        }

        scope.launch {
            try {
                coordinator.workoutState.collect { state ->
                    profileRecoveryActivityTracker?.setWorkoutActive(
                        isWorkoutRecoveryBlocking(state),
                    )
                }
            } finally {
                profileRecoveryActivityTracker?.setWorkoutActive(false)
            }
        }

        if (hrmBleManager != null) {
            scope.launch {
                try {
                    coordinator.workoutState.collect { state ->
                        when (state) {
                            is WorkoutState.Resting -> {
                                hrmBleManager.updateSessionPhase("REST")
                            }
                            is WorkoutState.Active -> {
                                val repCount = coordinator.repCount.value
                                val phase = if (repCount.warmupReps > 0 && !repCount.isWarmupComplete) "WARMUP" else "WORKING_SET"
                                hrmBleManager.updateSessionPhase(phase)
                            }
                            is WorkoutState.Completed, WorkoutState.RoutineComplete -> {
                                // Issue #1428: no cool-down for a set whose lifter did not wear the strap.
                                if (hrmBleManager.isConnected.value && coordinator.lastCapturedSetRecordedHeartRate) {
                                    hrmBleManager.endSessionRecording()
                                }
                            }
                            is WorkoutState.SetSummary -> {
                                hrmBleManager.updateSessionPhase("REST")
                            }
                            is WorkoutState.Idle -> {
                                if (!hrmBleManager.isCooldownActive.value &&
                                    coordinator.routineFlowState.value !is RoutineFlowState.Complete) {
                                    hrmBleManager.discardActiveRecording()
                                }
                            }
                            else -> {}
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Logger.e(e) { "Error in Polar session phase collector" }
                }
            }

            scope.launch {
                try {
                    coordinator.routineFlowState.collect { flowState ->
                        if (flowState is RoutineFlowState.Complete) {
                            // Issue #1428: see the workout-state collector above.
                            if (hrmBleManager.isConnected.value && coordinator.lastCapturedSetRecordedHeartRate) {
                                hrmBleManager.endSessionRecording()
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Logger.e(e) { "Error in Polar routine flow collector" }
                }
            }
        }

        scope.launch {
            try {
                settingsManager.userPreferences
                    .map { prefs ->
                        VbtRuntimeSettings(
                            enabled = prefs.vbtEnabled,
                            velocityLossThresholdPercent = prefs.velocityLossThresholdPercent.toFloat(),
                            autoEndOnVelocityLoss = prefs.autoEndOnVelocityLoss,
                        )
                    }
                    .distinctUntilChanged()
                    .collect { runtime ->
                        coordinator.updateVbtSettings(
                            vbtEnabled = runtime.enabled,
                            thresholdPercent = runtime.velocityLossThresholdPercent,
                            autoEnd = runtime.autoEndOnVelocityLoss,
                        )
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.e(e) { "Error in VBT settings collector" }
            }
        }

        // Manager-level summary auto-advance so countdown continues even when UI is backgrounded.
        // try-catch required — on Kotlin/Native (iOS), unhandled exceptions in scope.launch
        // call abort(), causing SIGABRT crash.
        scope.launch {
            try {
                coordinator.workoutState.collect { state ->
                    summaryAutoAdvanceJob?.cancel()
                    summaryAutoAdvanceJob = null
                    // Issue #1018: a fresh summary gets a fresh countdown — the Add Exercise
                    // hold applies only to the summary it was set on.
                    summaryAutoAdvanceHeld = false

                    if (state !is WorkoutState.SetSummary) return@collect

                    val summaryCountdownSeconds = settingsManager.userPreferences.value.summaryCountdownSeconds
                    val shouldAutoAdvanceInManager = shouldAutoAdvanceSummaryInManager(summaryCountdownSeconds)

                    if (!shouldAutoAdvanceInManager) return@collect

                    val lease = activeSessionEngine.currentExecutionLeaseOrNull() ?: return@collect

                    summaryAutoAdvanceJob = scope.launch {
                        if (!activeSessionEngine.isCurrentExecution(lease)) return@launch
                        delay(summaryCountdownSeconds * 1000L)
                        if (activeSessionEngine.isCurrentExecution(lease) &&
                            coordinator._workoutState.value is WorkoutState.SetSummary
                        ) {
                            Logger.d { "Summary auto-advance fallback fired - proceeding from summary in manager scope" }
                            proceedFromSummary()
                        }
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Logger.e(e) { "Error in summary auto-advance collector" }
            }
        }

        scope.launch {
            try {
                val serviceInputsFlow = combine(
                    coordinator.workoutState,
                    coordinator.justLiftRestCountdown,
                    coordinator.loadedRoutine,
                    coordinator.currentExerciseIndex,
                    coordinator.currentSetIndex,
                ) { workoutState, justLiftRestCountdown, loadedRoutine, currentExerciseIndex, currentSetIndex ->
                    WorkoutServiceInputs(
                        workoutState = workoutState,
                        justLiftRestCountdown = justLiftRestCountdown,
                        loadedRoutine = loadedRoutine,
                        currentExerciseIndex = currentExerciseIndex,
                        currentSetIndex = currentSetIndex,
                    )
                }

                combine(
                    serviceInputsFlow,
                    coordinator.workoutParameters,
                    coordinator.repCount,
                ) { inputs, params, repCount ->
                    buildWorkoutServiceSnapshot(
                        inputs = inputs,
                        params = params,
                        repCount = repCount,
                    )
                }
                    .distinctUntilChanged()
                    .collect { snapshot ->
                        if (snapshot == null) {
                            workoutServiceController.stop()
                        } else {
                            workoutServiceController.showOrUpdate(snapshot)
                        }
                    }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Logger.e(e) { "Error in workout foreground service collector" }
            }
        }
    }

    suspend fun tagJustLiftSessionExercise(sessionId: String, exercise: Exercise, isAmrap: Boolean) {
        val exerciseId = exercise.id
        if (exerciseId.isNullOrBlank()) {
            Logger.w { "Cannot tag Just Lift session $sessionId with exercise '${exercise.name}' because it has no ID" }
            return
        }

        val session = workoutRepository.getSession(sessionId)
        if (session == null) {
            Logger.w { "Cannot tag Just Lift session $sessionId because the saved session was not found" }
            return
        }
        if (!session.isJustLift) {
            Logger.w { "Ignoring Just Lift tag request for non-Just Lift session $sessionId" }
            return
        }

        val previousExerciseId = session.exerciseId?.takeIf { it.isNotBlank() }
        val isRetaggingDifferentExercise = previousExerciseId != null && previousExerciseId != exerciseId
        workoutRepository.updateSessionExerciseTag(sessionId, exerciseId, exercise.name)
        val taggedSession = session.copy(exerciseId = exerciseId, exerciseName = exercise.name)
        val completedSet = completedSetRepository.ensureCompletedSetForTaggedJustLift(taggedSession, isAmrap)

        if (completedSet != null && completedSet.actualReps > 0 && !isRetaggingDifferentExercise) {
            personalRecordRepository.updatePRsIfBetter(
                exerciseId = exerciseId,
                weightPRWeightPerCableKg = taggedSession.weightPerCableKg,
                volumePRWeightPerCableKg = taggedSession.weightPerCableKg,
                reps = completedSet.actualReps,
                workoutMode = taggedSession.mode,
                // F-021: GamificationManager skips Just Lift, so this is the ONLY
                // path that creates a PR for a Just Lift session. It must stamp the
                // PR with the session's own timestamp like every other completion
                // site, or the portal push key "$exerciseId:$timestamp" can never
                // match it back. Backdating cannot drop the row from a delta push:
                // updatePRFromLocalLift + insertPRIgnore leaves updatedAt NULL and
                // selectPRsModifiedSince matches "updatedAt IS NULL".
                timestamp = taggedSession.timestamp,
                profileId = taggedSession.profileId,
                cableCount = taggedSession.displayMultiplier,
            ).onFailure { error ->
                Logger.e(error) { "Failed to update PRs while tagging Just Lift session $sessionId" }
            }
            // F-058: is_pr follows the COMBINED weight/volume records. It is DERIVED from
            // the stored records (one set by this session's own timestamp), not from
            // updatePRsIfBetter's "broken" list: after a failed mark, a retried tag finds
            // the PR already stored, reports nothing broken, and would never repair the
            // flag (codex 4081634368). Isolated like the post-commit effects (8e6ca7d3):
            // a failed flag write must not skip the sync trigger and feedback below.
            try {
                if (!completedSet.isPr && isSessionOwnPr(taggedSession, exerciseId)) {
                    completedSetRepository.markAsPr(completedSet.id)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Logger.e(error) { "Failed to mark the PR flag while tagging Just Lift session $sessionId" }
            }
        } else if (completedSet != null && completedSet.actualReps > 0) {
            // codex 4080812739: a retag skips PR evaluation for the new exercise, so a
            // flag set by the previous exercise's PR is now false. Clear it, or history
            // shows a PR for this exercise with no record behind it. The previous
            // exercise's PR row itself stays: it was genuinely achieved, and sync links
            // a PR to its session by exerciseId + timestamp, which no longer matches
            // this retagged session, so the portal row loses its session link.
            if (isRetaggingDifferentExercise && completedSet.isPr) {
                completedSetRepository.clearPr(completedSet.id)
            }
            Logger.i {
                "Skipping PR update for Just Lift session $sessionId retag from $previousExerciseId to $exerciseId"
            }
        }

        val currentState = coordinator._workoutState.value
        if (currentState is WorkoutState.SetSummary && currentState.sessionId == sessionId) {
            coordinator._workoutState.value = currentState.copy(
                taggedExerciseId = exerciseId,
                taggedExerciseName = exercise.name,
            )
        }

        // #850: feeds the Recent chip on the tagging picker. Device-local and best effort:
        // the tag above is already stored, so a settings failure must not undo or hide it.
        try {
            recentJustLiftExerciseStore?.record(taggedSession.profileId, exerciseId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Logger.e(error) { "Failed to record $exerciseId as a recent Just Lift exercise" }
        }

        syncTriggerManager?.onWorkoutCompleted()
        coordinator._userFeedbackEvents.emit("Tagged ${exercise.name}")
    }

    /**
     * #972: remove the exercise label from a completed Just Lift session.
     *
     * Contract (integration-model §3.3): the lift, its completed set, and any
     * personal-record rows are kept — only the label columns become SQL NULL.
     * Unlike [tagJustLiftSessionExercise] this never marks the workout component
     * dirty: the single `local_sync_generation` bump inside
     * `clearSessionExerciseTag` is the whole dirty mark, so a clear bumps the
     * generation by exactly 1.
     */
    suspend fun clearJustLiftSessionExercise(sessionId: String) {
        val session = workoutRepository.getSession(sessionId)
        if (session == null) {
            Logger.w { "Cannot clear Just Lift label for session $sessionId because the saved session was not found" }
            return
        }
        if (!session.isJustLift) {
            Logger.w { "Ignoring Just Lift label clear request for non-Just Lift session $sessionId" }
            return
        }

        val hasLabel = !session.exerciseId.isNullOrBlank() || !session.exerciseName.isNullOrBlank()
        if (!hasLabel) {
            // Already unlabeled: no write, no generation bump, no feedback.
            return
        }

        workoutRepository.clearSessionExerciseTag(sessionId)

        // The completed set row and any PersonalRecord rows are kept. Only the
        // derived is_pr flag goes: it pointed at the cleared label's exercise.
        try {
            completedSetRepository.getCompletedSets(sessionId)
                .filter { it.isPr }
                .forEach { completedSetRepository.clearPr(it.id) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Logger.e(error) { "Failed to clear the PR flag while clearing the label of Just Lift session $sessionId" }
        }

        val currentState = coordinator._workoutState.value
        if (currentState is WorkoutState.SetSummary && currentState.sessionId == sessionId) {
            coordinator._workoutState.value = currentState.copy(
                taggedExerciseId = null,
                taggedExerciseName = null,
            )
        }

        // No recentJustLiftExerciseStore.record: a cleared label is not an exercise choice.

        syncTriggerManager?.onWorkoutCompleted()
        coordinator._userFeedbackEvents.emit("Removed exercise label")
    }

    /** True when a stored COMBINED weight or volume PR was set by [session] itself. */
    private suspend fun isSessionOwnPr(session: WorkoutSession, exerciseId: String): Boolean =
        listOfNotNull(
            personalRecordRepository.getWeightPR(exerciseId, session.mode, session.profileId),
            personalRecordRepository.getVolumePR(exerciseId, session.mode, session.profileId),
        ).any { it.timestamp == session.timestamp }

    fun clearCycleDayCompletionEvent() {
        coordinator._cycleDayCompletionEvent.value = null
    }

    // ===== WorkoutStateProvider Implementation =====

    override val isWorkoutActiveForConnectionAlert: Boolean
        get() {
            val state = coordinator._workoutState.value
            if (state !is WorkoutState.Active &&
                state !is WorkoutState.Countdown &&
                state !is WorkoutState.Resting
            ) {
                return false
            }
            // Issue #693: Suppress connection alerts for bodyweight-only workouts.
            // When all exercises in the loaded routine are bodyweight, the Phoenix
            // trainer is not needed and its auto-power-off should not interrupt the user.
            val routine = coordinator._loadedRoutine.value
            return !(routine != null && routine.exercises.isNotEmpty() &&
                routine.exercises.all { it.exercise.isBodyweight })
        }

    override val isWorkoutMidSet: Boolean
        get() = coordinator._workoutState.value is WorkoutState.Active

    private fun buildWorkoutServiceSnapshot(
        inputs: WorkoutServiceInputs,
        params: WorkoutParameters,
        repCount: RepCount,
    ): WorkoutServiceSnapshot? {
        val currentExercise = inputs.loadedRoutine?.exercises?.getOrNull(inputs.currentExerciseIndex)
        val currentExerciseName = currentExercise?.exercise?.displayName ?: currentExercise?.exercise?.name
        val defaultSetNumber = currentExercise?.let { inputs.currentSetIndex + 1 }
        val defaultTotalSets = currentExercise?.setReps?.size

        return when (val state = inputs.workoutState) {
            is WorkoutState.Idle -> {
                val remaining = inputs.justLiftRestCountdown
                if (remaining == null || remaining <= 0) {
                    null
                } else {
                    WorkoutServiceSnapshot(
                        phase = WorkoutServicePhase.JUST_LIFT_REST,
                        workoutModeName = params.programMode.displayName,
                        exerciseName = currentExerciseName,
                        currentSet = defaultSetNumber,
                        totalSets = defaultTotalSets,
                        completedReps = repCount.totalReps.takeIf { it > 0 },
                        targetReps = params.reps.takeIf { it > 0 },
                        secondsRemaining = remaining,
                    )
                }
            }

            is WorkoutState.Initializing -> WorkoutServiceSnapshot(
                phase = WorkoutServicePhase.INITIALIZING,
                workoutModeName = params.programMode.displayName,
                exerciseName = currentExerciseName,
                currentSet = defaultSetNumber,
                totalSets = defaultTotalSets,
                targetReps = params.reps.takeIf { it > 0 },
            )

            is WorkoutState.Countdown -> WorkoutServiceSnapshot(
                phase = WorkoutServicePhase.COUNTDOWN,
                workoutModeName = params.programMode.displayName,
                exerciseName = currentExerciseName,
                currentSet = defaultSetNumber,
                totalSets = defaultTotalSets,
                targetReps = params.reps.takeIf { it > 0 },
                secondsRemaining = state.secondsRemaining,
            )

            is WorkoutState.Active -> WorkoutServiceSnapshot(
                phase = WorkoutServicePhase.ACTIVE,
                workoutModeName = params.programMode.displayName,
                exerciseName = currentExerciseName,
                currentSet = defaultSetNumber,
                totalSets = defaultTotalSets,
                completedReps = repCount.totalReps.takeIf { it > 0 },
                targetReps = params.reps.takeIf { it > 0 },
            )

            is WorkoutState.SetSummary -> WorkoutServiceSnapshot(
                phase = WorkoutServicePhase.SET_SUMMARY,
                workoutModeName = params.programMode.displayName,
                exerciseName = currentExerciseName,
                currentSet = defaultSetNumber,
                totalSets = defaultTotalSets,
                completedReps = state.repCount.takeIf { it > 0 },
                targetReps = params.reps.takeIf { it > 0 },
            )

            is WorkoutState.BodyweightRepEntry -> WorkoutServiceSnapshot(
                phase = WorkoutServicePhase.SET_SUMMARY,
                workoutModeName = WorkoutServiceProtocol.WORKOUT_MODE_BODYWEIGHT,
                exerciseName = state.exerciseName,
                currentSet = state.currentSet,
                totalSets = state.totalSets,
                targetReps = state.plannedReps.takeIf { it > 0 },
            )

            is WorkoutState.Resting -> WorkoutServiceSnapshot(
                phase = WorkoutServicePhase.RESTING,
                workoutModeName = params.programMode.displayName,
                exerciseName = currentExerciseName,
                nextExerciseName = state.nextExerciseName.takeIf { it.isNotBlank() },
                currentSet = state.currentSet,
                totalSets = state.totalSets,
                targetReps = params.reps.takeIf { it > 0 },
                secondsRemaining = state.restSecondsRemaining,
            )

            is WorkoutState.Paused -> WorkoutServiceSnapshot(
                phase = WorkoutServicePhase.PAUSED,
                workoutModeName = params.programMode.displayName,
                exerciseName = currentExerciseName,
                currentSet = defaultSetNumber,
                totalSets = defaultTotalSets,
                completedReps = repCount.totalReps.takeIf { it > 0 },
                targetReps = params.reps.takeIf { it > 0 },
            )

            else -> null
        }
    }

    // ===== Routine CRUD — delegated to RoutineFlowManager =====

    fun getRoutineById(routineId: String): Routine? = routineFlowManager.getRoutineById(routineId)
    fun saveRoutine(routine: Routine) = routineFlowManager.saveRoutine(routine)
    fun updateRoutine(routine: Routine) = routineFlowManager.updateRoutine(routine)
    fun deleteRoutine(routineId: String) = routineFlowManager.deleteRoutine(routineId)
    fun deleteRoutines(routineIds: Set<String>) = routineFlowManager.deleteRoutines(routineIds)
    fun moveRoutinesToProfile(routineIds: Set<String>, targetProfileId: String) = routineFlowManager.moveRoutinesToProfile(routineIds, targetProfileId)
    fun saveRoutineToProfile(routine: Routine, targetProfileId: String) = routineFlowManager.saveRoutineToProfile(routine, targetProfileId)

    // Routine Group CRUD
    fun createGroup(name: String) = routineFlowManager.createGroup(name)
    fun renameGroup(groupId: String, newName: String) = routineFlowManager.renameGroup(groupId, newName)
    fun deleteGroup(groupId: String) = routineFlowManager.deleteGroup(groupId)
    fun moveRoutinesToGroup(routineIds: Set<String>, groupId: String?) = routineFlowManager.moveRoutinesToGroup(routineIds, groupId)

    fun loadRoutine(routine: Routine) = routineFlowManager.loadRoutine(routine)

    /** Issue #2 Fix: Suspend version that completes after routine is fully loaded */
    suspend fun loadRoutineAsync(routine: Routine) = routineFlowManager.loadRoutineAsync(routine)
    internal suspend fun loadRoutineForResumeAsync(
        routine: Routine,
        continuation: ManualResumeContinuation? = null,
        publicationStillCurrent: () -> Boolean,
    ) = routineFlowManager.loadRoutineForResumeAsync(
        routine = routine,
        launchOrigin = RoutineLaunchOrigin.DAILY_ROUTINES,
        cycleId = null,
        cycleDayNumber = null,
        continuation = continuation,
        reportUnavailable = true,
        publicationStillCurrent = publicationStillCurrent,
    )
    suspend fun enterRoutineOverviewAsync(routine: Routine, modifier: AppliedRoutineModifier? = null) = routineFlowManager.enterRoutineOverviewAsync(routine, modifier)
    fun enterRoutineOverview(routine: Routine) = routineFlowManager.enterRoutineOverview(routine)
    fun enterRoutineOverview(routine: Routine, modifier: AppliedRoutineModifier) = routineFlowManager.enterRoutineOverview(routine, modifier)

    // ===== SetReady Navigation — delegated to RoutineFlowManager =====

    // The sensor manager owns asynchronous work. Never couple it to the machine or recording job.
    private fun requestRoutineBoundary() {
        try {
            onRoutineBoundary()
        } catch (error: Exception) {
            Logger.w(error) { "Routine HR check could not be requested" }
        }
    }

    fun launchOverviewExercise(
        expectedRoutine: Routine,
        exerciseIndex: Int,
        adjustedWeight: Float,
        adjustedReps: Int,
        adjustedEchoLevel: EchoLevel? = null,
        adjustedEccentricLoad: EccentricLoad? = null,
        autoStart: Boolean = false,
    ): Boolean {
        val accepted = routineFlowManager.launchOverviewExercise(
            expectedRoutine, exerciseIndex, adjustedWeight, adjustedReps, adjustedEchoLevel, adjustedEccentricLoad, autoStart,
        ) { bleRepository.connectionState.value is ConnectionState.Connected }
        if (accepted && !expectedRoutine.id.startsWith(TEMP_SINGLE_EXERCISE_PREFIX)) requestRoutineBoundary()
        return accepted
    }

    fun selectExerciseInOverview(index: Int) = routineFlowManager.selectExerciseInOverview(index)
    fun enterSetReady(exerciseIndex: Int, setIndex: Int, reinitializeWarmups: Boolean = false) = routineFlowManager.enterSetReady(exerciseIndex, setIndex, reinitializeWarmups)
    fun enterSetReadyWithAdjustments(
        exerciseIndex: Int,
        setIndex: Int,
        adjustedWeight: Float,
        adjustedReps: Int,
        adjustedEchoLevel: EchoLevel? = null,
        adjustedEccentricLoad: EccentricLoad? = null,
    ) = routineFlowManager.enterSetReadyWithAdjustments(
        exerciseIndex,
        setIndex,
        adjustedWeight,
        adjustedReps,
        adjustedEchoLevel,
        adjustedEccentricLoad,
    )
    fun updateSetReadyWeight(weight: Float) = routineFlowManager.updateSetReadyWeight(weight)
    fun updateSetReadyReps(reps: Int) = routineFlowManager.updateSetReadyReps(reps)
    fun updateSetReadyProgressionKg(valueKg: Float) = routineFlowManager.updateSetReadyProgressionKg(valueKg)
    fun updateSetReadyEchoLevel(level: EchoLevel) = routineFlowManager.updateSetReadyEchoLevel(level)
    fun updateSetReadyEccentricLoad(percent: Int) = routineFlowManager.updateSetReadyEccentricLoad(percent)
    fun startSetFromReady() = routineFlowManager.startSetFromReady()
    fun returnToOverview() = routineFlowManager.returnToOverview()
    fun exitRoutineFlow() = routineFlowManager.exitRoutineFlow()
    fun showRoutineComplete() = routineFlowManager.showRoutineComplete()
    fun clearLoadedRoutine() = routineFlowManager.clearLoadedRoutine()

    // ===== Exercise Navigation — delegated to RoutineFlowManager =====

    fun getCurrentExercise(): RoutineExercise? = routineFlowManager.getCurrentExercise()
    fun hasResumableProgress(routineId: String): Boolean = routineFlowManager.hasResumableProgress(routineId)
    fun advanceToNextExercise() = routineFlowManager.advanceToNextExercise()
    fun jumpToExercise(index: Int) = routineFlowManager.jumpToExercise(index)
    fun skipCurrentExercise() = routineFlowManager.skipCurrentExercise()
    fun goToPreviousExercise() = routineFlowManager.goToPreviousExercise()
    fun canGoBack(): Boolean = routineFlowManager.canGoBack()
    fun canSkipForward(): Boolean = routineFlowManager.canSkipForward()
    fun logRpeForCurrentSet(rpe: Int) = routineFlowManager.logRpeForCurrentSet(rpe)
    fun setReadyPrev() = routineFlowManager.setReadyPrev()
    fun setReadySkip() = routineFlowManager.setReadySkip()

    /** Issue #1428: finish the routine from the final step's SetReady (a skipped last turn). */
    fun finishRoutineFromSetReady(): Boolean = routineFlowManager.finishRoutineFromSetReady()

    /**
     * Issue #1428: the step that follows ([exerciseIndex], [setIndex]). A partner workout
     * repeats the same step while another lifter still has a turn on it; everything else is
     * the routine's own superset-aware order.
     */
    private fun successorStep(routine: Routine, exerciseIndex: Int, setIndex: Int): Pair<Int, Int>? {
        if (coordinator.partnerPolicy?.repeatsStep(exerciseIndex, setIndex) == true) {
            return exerciseIndex to setIndex
        }
        return routineFlowManager.getNextStep(routine, exerciseIndex, setIndex)
    }

    // ===== Step Navigation — delegated to RoutineFlowManager =====

    fun hasNextStep(exerciseIndex: Int, setIndex: Int): Boolean = routineFlowManager.hasNextStep(exerciseIndex, setIndex)
    fun hasPreviousStep(exerciseIndex: Int, setIndex: Int): Boolean = routineFlowManager.hasPreviousStep(exerciseIndex, setIndex)

    fun applyWeightRecommendation() {
        val recommendation = coordinator._weightAdjustmentRecommendation.value ?: return
        if (coordinator._workoutState.value is WorkoutState.Active ||
            coordinator._workoutState.value is WorkoutState.Countdown ||
            coordinator._workoutState.value is WorkoutState.Initializing
        ) {
            Logger.w { "applyWeightRecommendation: rejected while workout state is ${coordinator._workoutState.value}" }
            return
        }

        val setReady = coordinator._routineFlowState.value as? RoutineFlowState.SetReady ?: return
        val routine = coordinator._loadedRoutine.value ?: return
        val targetExercise = routine.exercises.getOrNull(setReady.exerciseIndex)
        val matchesTarget =
            targetExercise?.exercise?.id == recommendation.targetExerciseId &&
                setReady.setIndex == recommendation.targetSetIndex

        if (!matchesTarget) {
            coordinator._weightAdjustmentRecommendation.value = null
            return
        }

        routineFlowManager.updateSetReadyWeight(recommendation.recommendedWeightKgPerCable)
        coordinator._weightAdjustmentRecommendation.value = null
    }

    fun dismissWeightRecommendation() {
        coordinator._weightAdjustmentRecommendation.value = null
    }

    // ===== Workout Lifecycle — delegated to ActiveSessionEngine =====

    fun resetForNewWorkout() = activeSessionEngine.resetForNewWorkout()

    // ===== Issue #1392 — power-loss runtime propagation (P5, integration-model §4) =====

    /** Runtime seam passthrough (issue #1392): `coordinator.powerLossRuntimeSettings`. */
    internal val powerLossRuntimeSettings: StateFlow<PowerLossRuntimeSettings> = coordinator.powerLossRuntimeSettings

    /** Runtime seam passthrough for callers holding an already-derived settings object. */
    internal fun updatePowerLossSettings(settings: PowerLossRuntimeSettings) =
        coordinator.updatePowerLossSettings(settings)

    /**
     * Copy the per-exercise power-loss target config carried by [params] into the
     * `coordinator.powerLossRuntimeSettings` runtime seam. Called on the initial,
     * next set/exercise, adjusted/retry and transition parameter paths so POWER
     * arms only from explicit per-exercise config behind the capability gate;
     * unknown or excluded modes resolve to inert REP_TARGET.
     */
    internal fun publishPowerLossRuntimeSettingsFrom(params: WorkoutParameters) {
        val config = params.powerLoss
        coordinator.updatePowerLossSettings(
            powerLossRuntimeSettingsFor(
                config = config,
                mode = params.programMode,
                isJustLiftExecutionStyle = params.isJustLift,
                savedNominalReps = config.savedNominalReps ?: params.reps.takeIf { it >= 1 },
            ),
        )
    }

    fun updateWorkoutParameters(params: WorkoutParameters) {
        publishPowerLossRuntimeSettingsFrom(params)
        activeSessionEngine.updateWorkoutParameters(params)
    }
    val oldSchoolFastLoadReview get() = activeSessionEngine.oldSchoolFastLoadReview
    fun armOldSchoolFastLoad() = activeSessionEngine.armOldSchoolFastLoad()
    fun cancelOldSchoolFastLoad(token: Long? = null) = activeSessionEngine.cancelOldSchoolFastLoad(token)
    fun confirmOldSchoolFastLoad(token: Long): Boolean {
        val tracker = profileRecoveryActivityTracker
        if (tracker?.setWorkoutActive(true) == false) return false
        val started = try {
            activeSessionEngine.confirmOldSchoolFastLoad(token)
        } catch (error: Throwable) {
            tracker?.setWorkoutActive(isWorkoutRecoveryBlocking(coordinator._workoutState.value))
            throw error
        }
        if (!isWorkoutRecoveryBlocking(coordinator._workoutState.value)) tracker?.setWorkoutActive(false)
        return started
    }
    fun setWorkoutParametersInternal(params: WorkoutParameters) = activeSessionEngine.setWorkoutParametersInternal(params)
    fun updateActiveRackSelection(itemIds: List<String>) = activeSessionEngine.updateActiveRackSelection(itemIds)
    fun updateActiveRackBehaviorOverrides(
        overrides: Map<String, RackItemBehavior>,
    ) = activeSessionEngine.updateActiveRackBehaviorOverrides(overrides)
    fun updateLoadedRoutineRackBehaviorOverrides(
        updatedRoutine: Routine,
        overrides: Map<String, RackItemBehavior>,
    ) = activeSessionEngine.updateLoadedRoutineRackBehaviorOverrides(updatedRoutine, overrides)
    internal fun supersedeConfigurationInputIntent() = activeSessionEngine.supersedeConfigurationInputIntent()
    internal fun beginConfigurationInputMutation(): ConfigurationInputMutationToken = activeSessionEngine.beginConfigurationInputMutation()
    internal fun endConfigurationInputMutation(token: ConfigurationInputMutationToken) = activeSessionEngine.endConfigurationInputMutation(token)
    fun clearActiveRackSelection() = activeSessionEngine.clearActiveRackSelection()
    fun startWorkout(skipCountdown: Boolean = false, isJustLiftMode: Boolean = false) {
        val tracker = profileRecoveryActivityTracker
        if (tracker?.setWorkoutActive(true) == false) return
        try {
            // Issue #1392 (P5 propagation): initial path — the runtime seam is
            // re-published from the current parameters before execution starts.
            publishPowerLossRuntimeSettingsFrom(coordinator._workoutParameters.value)
            activeSessionEngine.startWorkout(skipCountdown, isJustLiftMode)
        } catch (error: Throwable) {
            tracker?.setWorkoutActive(isWorkoutRecoveryBlocking(coordinator._workoutState.value))
            throw error
        }
        if (!isWorkoutRecoveryBlocking(coordinator._workoutState.value)) {
            tracker?.setWorkoutActive(false)
        }
    }
    fun skipCountdown() = activeSessionEngine.skipCountdown()
    fun stopWorkout(exitingWorkout: Boolean = false) = activeSessionEngine.stopWorkout(exitingWorkout)
    val machineTeardownState: StateFlow<MachineTeardownState>
        get() = activeSessionEngine.machineTeardownState
    fun retryMachineTeardown() = activeSessionEngine.retryMachineTeardown()
    fun reconnectWorkoutTeardown(bleConnectionManager: BleConnectionManager) {
        if (machineTeardownState.value !is MachineTeardownState.RecoveryRequired) return
        bleConnectionManager.reconnectForWorkoutRecovery(
            onConnected = ::retryMachineTeardown,
            onFailed = {},
        )
    }

    // Issue #627: Read-only exposure of the stop guard. It is armed by stop entry points.
    // A successful Stop Set deliberately keeps it armed until startWorkout() begins the retry,
    // preventing Idle navigation from racing SetReady. Failures, completed-rep delegation,
    // skipped exercises, and warm-up transitions release it on their own paths.
    val isStoppingWorkout: Boolean get() = coordinator.stopWorkoutInProgress.value

    fun stopAndReturnToSetReady() = activeSessionEngine.stopAndReturnToSetReady()
    fun stopAndSkipCurrentExercise() = activeSessionEngine.stopAndSkipCurrentExercise()
    // ===== Weight Adjustment — delegated to ActiveSessionEngine =====

    fun adjustWeight(newWeightKg: Float, sendToMachine: Boolean = true) = activeSessionEngine.adjustWeight(newWeightKg, sendToMachine)
    suspend fun getLastWeightForExercise(exerciseId: String): Float? = activeSessionEngine.getLastWeightForExercise(exerciseId)

    // ===== Just Lift — delegated to ActiveSessionEngine =====

    fun enableHandleDetection() = activeSessionEngine.enableHandleDetection()
    fun prepareForJustLift() = activeSessionEngine.prepareForJustLift()
    suspend fun getJustLiftDefaults(): JustLiftDefaults = activeSessionEngine.getJustLiftDefaults()
    suspend fun getSingleExerciseDefaults(exerciseId: String) = activeSessionEngine.getSingleExerciseDefaults(exerciseId)

    // ===== Training Cycles — delegated to ActiveSessionEngine =====

    fun loadRoutineFromCycle(routineId: String, cycleId: String, dayNumber: Int) = activeSessionEngine.loadRoutineFromCycle(routineId, cycleId, dayNumber)
    suspend fun loadRoutineFromCycleAsync(routineId: String, cycleId: String, dayNumber: Int) = activeSessionEngine.loadRoutineFromCycleAsync(routineId, cycleId, dayNumber)
    internal suspend fun loadRoutineFromCycleForResumeAsync(
        routine: Routine,
        cycleId: String,
        dayNumber: Int,
        continuation: ManualResumeContinuation? = null,
        publicationStillCurrent: () -> Boolean,
    ): Boolean {
        if (continuation == null) return activeSessionEngine.loadRoutineFromCycleForResumeAsync(
            routine, cycleId, dayNumber, publicationStillCurrent,
        )
        if (cycleId.isBlank() || dayNumber <= 0) return false
        return routineFlowManager.loadRoutineForResumeAsync(
            routine = routine,
            launchOrigin = RoutineLaunchOrigin.TRAINING_CYCLES,
            cycleId = cycleId,
            cycleDayNumber = dayNumber,
            continuation = continuation,
            reportUnavailable = true,
            publicationStillCurrent = publicationStillCurrent,
        )
    }
    fun clearCycleContext() = activeSessionEngine.clearCycleContext()

    // ===== Rest/Flow Control — delegated to ActiveSessionEngine =====

    fun skipRest() = activeSessionEngine.skipRest()
    fun applyRestTransition(command: RestTransitionCommand) = activeSessionEngine.applyRestTransition(command)
    suspend fun discoverRoutineResume(
        routine: Routine,
        launchOrigin: RoutineLaunchOrigin,
        cycleId: String? = null,
        cycleDayNumber: Int? = null,
    ): RoutineResumeDiscovery = activeSessionEngine.discoverRoutineResume(
        routine = routine,
        inMemoryProgress = userProfileRepository.activeProfile.value?.id
            ?.let { profileId -> routineFlowManager.captureResumableProgress(routine.id, profileId) },
        launchOrigin = launchOrigin,
        cycleId = cycleId,
        cycleDayNumber = cycleDayNumber,
    )
    suspend fun resumeRoutine(handle: RoutineResumeHandle): ActiveWorkoutRuntimeResumeResult = when (handle) {
        is RoutineResumeHandle.InMemory -> activeSessionEngine.resumeInMemoryRoutine(handle)
        is RoutineResumeHandle.Persisted -> activeSessionEngine.resumeRoutine(handle)
    }
    fun isRoutineResumeHandleCurrent(handle: RoutineResumeHandle.InMemory): Boolean = activeSessionEngine.isRoutineResumeHandleCurrent(handle)
    suspend fun discardRoutineResume(handle: RoutineResumeHandle): RoutineResumeDiscardResult = when (handle) {
        is RoutineResumeHandle.InMemory -> activeSessionEngine.discardInMemoryRoutine(handle)
        is RoutineResumeHandle.Persisted -> activeSessionEngine.discardRoutineResume(handle)
    }
    internal val restTransitionPlan: StateFlow<RestTransitionPlan?> get() = coordinator.restTransitionPlan
    internal suspend fun applyRestTransitionAwait(command: RestTransitionCommand): RestTransitionReduction = activeSessionEngine.applyRestTransitionAwait(command)
    fun extendRestTime(seconds: Int) = activeSessionEngine.extendRestTime(seconds)
    fun toggleRestPause() = activeSessionEngine.toggleRestPause()
    fun resetRestTimer() = activeSessionEngine.resetRestTimer()

    // ===== Exercise Timer Controls — delegated to ActiveSessionEngine =====

    fun pauseExerciseTimer() = activeSessionEngine.pauseExerciseTimer()
    fun resumeExerciseTimer() = activeSessionEngine.resumeExerciseTimer()
    fun resetExerciseTimer() = activeSessionEngine.resetExerciseTimer()

    // ===== Bodyweight Variant / Completion Entry — delegated to ActiveSessionEngine =====

    val selectedBodyweightVariants: StateFlow<Map<String, BodyweightVariantOption>>
        get() = coordinator.selectedBodyweightVariants

    fun bodyweightVariantKey(exercise: RoutineExercise): String = activeSessionEngine.bodyweightVariantKey(exercise)
    fun selectBodyweightVariant(exerciseKey: String, variant: BodyweightVariantOption) = activeSessionEngine.selectBodyweightVariant(exerciseKey, variant)
    fun confirmBodyweightSetResult(reps: Int, variant: BodyweightVariantOption) = activeSessionEngine.confirmBodyweightSetResult(reps, variant)

    // ===== Session bodyweight prompt (Issue #600) =====

    val sessionBodyweightState: StateFlow<SessionBodyweightState>
        get() = coordinator.sessionBodyweightState

    fun resolvedBodyWeightKg(): Float = coordinator._sessionBodyweightState.value.sessionBodyWeightKg?.takeIf { it > 0f }
        ?: settingsManager.userPreferences.value.bodyWeightKg

    fun confirmSessionBodyWeight(weightKg: Float? = null, saveToProfile: Boolean = false) {
        val current = coordinator._sessionBodyweightState.value
        if (weightKg == null) {
            coordinator._sessionBodyweightState.value = current.copy(
                promptHandled = true,
                sessionBodyWeightKg = null,
                lastAction = SessionBodyweightAction.CONFIRMED_STORED,
            )
            return
        }

        val clamped = weightKg.coerceIn(20f, 300f)
        coordinator._sessionBodyweightState.value = current.copy(
            promptHandled = true,
            sessionBodyWeightKg = clamped,
            lastAction = if (saveToProfile) {
                SessionBodyweightAction.EDITED_AND_SAVED_TO_PROFILE
            } else {
                SessionBodyweightAction.EDITED_FOR_SESSION
            },
        )
        if (saveToProfile) {
            settingsManager.setBodyWeightKg(clamped)
        }
    }

    fun skipSessionBodyWeightPrompt() {
        val current = coordinator._sessionBodyweightState.value
        coordinator._sessionBodyweightState.value = current.copy(
            promptHandled = true,
            sessionBodyWeightKg = null,
            lastAction = SessionBodyweightAction.SKIPPED,
        )
    }

    // ===== Issue #1018: session-only "Add Exercise" from the terminal set summary =====

    /**
     * Append one extra exercise to the active session's in-memory routine and rebind the
     * cached terminal successor, refusing while a summary proceed is already in flight so a
     * proceed that has passed the cache read cannot race a late rebind.
     * Session-only: the saved routine template is never written (see
     * [RoutineFlowManager.appendExerciseToActiveSession]).
     */
    fun appendExerciseToActiveSession(exercise: RoutineExercise): Boolean {
        if (coordinator.proceedFromSummaryInProgress.value) {
            Logger.d { "SESSION_APPEND: refused - proceedFromSummary already in progress" }
            return false
        }
        return routineFlowManager.appendExerciseToActiveSession(exercise)
    }

    /**
     * Cancel the manager-level summary auto-advance countdown and hold every remaining
     * auto-advance path for the current summary. Opening the Add Exercise flow calls this
     * before any dialog opens; dismissing the dialogs must not restart any countdown (the
     * collector restarts the job only when `workoutState` emits, and a StateFlow never
     * re-emits an equal `SetSummary`). An explicit user tap (the no-args
     * [proceedFromSummary]) still proceeds.
     */
    fun cancelSummaryAutoAdvance() {
        summaryAutoAdvanceJob?.cancel()
        summaryAutoAdvanceJob = null
        summaryAutoAdvanceHeld = true
    }

    /**
     * Issue #1018: true only for a real routine's terminal set summary — the entry point for
     * Add Exercise and the switch for the Complete Routine label. Terminal is the session
     * query (`getNextStep == null`, or the cached successor when the current plan's cache
     * exists), never list position: a routine that ends in a superset whose members are not
     * the last flat-list entries is terminal earlier than `currentExerciseIndex >= size - 1`.
     *
     * False for Just Lift, `temp_single_` routines, non-`SetSummary` states and a
     * `RoutineFlowState.Complete` flow.
     *
     * Issue #1226: the inputs minus the `SetSummary` state check live in
     * [ActiveSessionEngine.isTerminalRoutineStep] so the summary hold can gate the
     * pre-publish decision in `handleSetCompletion`, where the state is not `SetSummary` yet.
     */
    fun isTerminalRoutineSummary(): Boolean {
        return coordinator._workoutState.value is WorkoutState.SetSummary && activeSessionEngine.isTerminalRoutineStep()
    }

    // ===== Orchestration: proceedFromSummary (cross-cutting, stays in DWSM) =====

    /**
     * Proceed from set summary to next step.
     * This is orchestration: reads both routine state AND workout state to decide the next action.
     * Stays in DWSM because it coordinates between RoutineFlowManager and ActiveSessionEngine.
     */
    fun proceedFromSummary() {
        val lease = activeSessionEngine.currentExecutionLeaseOrNull()
        val completion = lease?.let(activeSessionEngine::claimedCompletion)
        proceedFromSummaryFor(lease, completion)
    }

    internal fun proceedFromSummary(completion: SetExecutionCompletion) {
        // Issue #1018: this overload is the engine's summary auto-advance entry
        // (ActiveSessionEngine's Issue #320 path via WorkoutFlowDelegate). While the Add
        // Exercise flow holds the summary, no auto-advance may proceed from it.
        // Issue #1391: likewise while a remote set-control operation owns its window —
        // that operation performs its own prepare-only successor planning.
        if (summaryAutoAdvanceHeld || activeSessionEngine.isRemoteSetControlHoldActive()) {
            Logger.d { "proceedFromSummary: engine summary auto-advance held" }
            return
        }
        proceedFromSummaryFor(completion.lease, completion)
    }

    private fun proceedFromSummaryFor(
        expectedLease: ExecutionLease?,
        completion: SetExecutionCompletion? = null,
    ) {
        if (expectedLease != null && !activeSessionEngine.isCurrentExecution(expectedLease)) return
        // Issue #355: Atomic guard to prevent duplicate calls on iOS.
        // When app foregrounds, both manager-level fallback AND UI-level countdown can fire,
        // causing duplicate navigation to RoutineComplete screen.
        if (!coordinator.proceedFromSummaryInProgress.compareAndSet(expect = false, update = true)) {
            Logger.d { "proceedFromSummary: already in progress, ignoring duplicate call" }
            return
        }
        scope.launch {
            try {
                if (expectedLease != null && !activeSessionEngine.isCurrentExecution(expectedLease)) {
                    return@launch
                }
                if (coordinator._workoutState.value !is WorkoutState.SetSummary) {
                    Logger.d { "proceedFromSummary: ignored because current state is ${coordinator._workoutState.value}" }
                    return@launch
                }

                summaryAutoAdvanceJob?.cancel()
                summaryAutoAdvanceJob = null

                val routine = coordinator._loadedRoutine.value
                val autoplay = activeSessionEngine.effectiveAutoplay()

                // Issue #209: If we have a loaded routine, force isJustLift = false
                val isJustLift = if (routine != null) {
                    activeSessionEngine.setWorkoutParametersInternal(
                        coordinator._workoutParameters.value.copy(isJustLift = false),
                    )
                    false
                } else {
                    coordinator._workoutParameters.value.isJustLift
                }

                Logger.d { "proceedFromSummary: routine=${routine?.name ?: "NULL"}, isJustLift=$isJustLift, autoplay=$autoplay" }
                Logger.d {
                    "  currentExerciseIndex=${coordinator._currentExerciseIndex.value}, currentSetIndex=${coordinator._currentSetIndex.value}"
                }

                // A routine completion owns an immutable rest transition.  Install and
                // durably publish that plan before any completion/finality/navigation
                // lookup, including the manual (autoplay-off) summary path.
                if (routine != null && !isJustLift && completion?.routineIdentity != null) {
                    val currentExercise = routine.exercises.getOrNull(coordinator._currentExerciseIndex.value)
                    val isLastSetOfExercise = coordinator._currentSetIndex.value >=
                        (currentExercise?.setReps?.size ?: 1) - 1
                    val summary = coordinator._workoutState.value as? WorkoutState.SetSummary
                    val completedWorkingReps = summary?.workingReps ?: 0
                    if (isLastSetOfExercise && completedWorkingReps > 0) {
                        val currentExerciseIndex = coordinator._currentExerciseIndex.value
                        coordinator._completedExercises.value = coordinator._completedExercises.value + currentExerciseIndex
                        coordinator._skippedExercises.value = coordinator._skippedExercises.value - currentExerciseIndex
                    }
                    coordinator._currentSetRpe.value = null
                    activeSessionEngine.startRestTimer(completion)
                    return@launch
                }

                // Check if routine is complete (for routine mode, not Just Lift)
                if (routine != null && !isJustLift) {
                    val currentExercise = routine.exercises.getOrNull(coordinator._currentExerciseIndex.value)
                    val isLastSetOfExercise = coordinator._currentSetIndex.value >= (currentExercise?.setReps?.size ?: 1) - 1

                    // Mark exercise as completed if this was the last set of THIS exercise and it has valid working reps.
                    val summary = coordinator._workoutState.value as? WorkoutState.SetSummary
                    val completedWorkingReps = summary?.workingReps ?: 0
                    if (isLastSetOfExercise && completedWorkingReps > 0) {
                        val currentExerciseIndex = coordinator._currentExerciseIndex.value
                        coordinator._completedExercises.value = coordinator._completedExercises.value + currentExerciseIndex
                        coordinator._skippedExercises.value = coordinator._skippedExercises.value - currentExerciseIndex
                    }

                    // Check if there are ANY more steps using superset-aware navigation
                    restTransitionNavigationLookupsForTest++
                    val nextStep = successorStep(
                        routine,
                        coordinator._currentExerciseIndex.value,
                        coordinator._currentSetIndex.value,
                    )

                    // If no more steps in the entire routine, show completion screen
                    if (nextStep == null) {
                        Logger.d { "proceedFromSummary: No more steps - showing routine complete" }
                        activeSessionEngine.completeRoutineRun(backupTag = "routine-complete-manual")
                        return@launch
                    }

                    // Autoplay OFF: go directly to SetReady for manual control (no rest timer)
                    if (!autoplay) {
                        Logger.d { "proceedFromSummary: Autoplay OFF - going to SetReady for next step" }
                        val (nextExIdx, nextSetIdx) = nextStep

                        // Get next exercise and update parameters
                        val nextExercise = routine.exercises[nextExIdx]
                        val nextSetWeight = activeSessionEngine.resolveOccurrenceSetWeight(nextExercise, nextSetIdx)
                        val nextSetReps = nextExercise.setReps.getOrNull(nextSetIdx)
                        val isNextSetLastSet = nextSetIdx >= nextExercise.setReps.size - 1
                        val nextIsAMRAP = nextSetReps == null || (nextExercise.isAMRAP && isNextSetLastSet)

                        activeSessionEngine.mutateConfigurationInputs {
                            coordinator._currentExerciseIndex.value = nextExIdx
                            coordinator._currentSetIndex.value = nextSetIdx
                            coordinator._currentSetRpe.value = null
                            coordinator._workoutParameters.value = coordinator._workoutParameters.value.copy(
                                weightPerCableKg = nextSetWeight,
                                reps = nextSetReps ?: 0,
                                programMode = nextExercise.programMode,
                                echoLevel = nextExercise.getEchoLevelForSet(nextSetIdx),
                                eccentricLoad = nextExercise.eccentricLoad,
                                progressionRegressionKg = nextExercise.progressionKg,
                                selectedExerciseId = nextExercise.exercise.id,
                                isAMRAP = nextIsAMRAP,
                                stallDetectionEnabled = nextExercise.stallDetectionEnabled,
                                stopAtTop = nextExercise.stopAtTop,
                                repCountTiming = nextExercise.repCountTiming,
                            )
                        }
                        Logger.d {
                            "proceedFromSummary: Issue #203 - Updated params for next set: ${nextExercise.exercise.name}, setIdx=$nextSetIdx, isAMRAP=$nextIsAMRAP"
                        }

                        // Reset counters for next set
                        repCounter.resetCountsOnly()
                        activeSessionEngine.resetAutoStopState()

                        // Issue #656: clear workoutState so the ActiveWorkoutScreen nav gate
                        // unmounts SetSummary and routes to SetReady.
                        coordinator._workoutState.value = WorkoutState.Idle
                        enterSetReady(nextExIdx, nextSetIdx)
                        return@launch
                    }
                }

                // Check if there are more sets or exercises remaining (for rest timer logic)
                val hasMoreSets = routine?.let {
                    val currentExercise = it.exercises.getOrNull(coordinator._currentExerciseIndex.value)
                    val isAMRAPExercise = currentExercise?.isAMRAP == true

                    isAMRAPExercise || currentExercise != null && coordinator._currentSetIndex.value < currentExercise.setReps.size - 1 // AMRAP always has "more sets" - user decides when to move on
                } ?: false

                val hasMoreExercises = routine?.let {
                    coordinator._currentExerciseIndex.value < it.exercises.size - 1
                } ?: false

                // Single Exercise mode (not Just Lift, includes temp routines from SingleExerciseScreen)
                val isSingleExercise = isSingleExerciseMode(coordinator) && !isJustLift
                // Show rest timer if autoplay ON and more sets/exercises remaining
                val shouldShowRestTimer = (hasMoreSets || hasMoreExercises) && !isJustLift

                Logger.d { "proceedFromSummary: hasMoreSets=$hasMoreSets, hasMoreExercises=$hasMoreExercises" }
                Logger.d { "  isSingleExercise=$isSingleExercise, shouldShowRestTimer=$shouldShowRestTimer" }

                // Clear RPE for next set
                coordinator._currentSetRpe.value = null

                // Show rest timer if there are more sets/exercises (autoplay ON path)
                if (shouldShowRestTimer) {
                    Logger.d { "proceedFromSummary: Starting rest timer..." }
                    if (expectedLease != null) {
                        completion?.let(activeSessionEngine::startRestTimer)
                            ?: activeSessionEngine.startRestTimer(expectedLease)
                    } else {
                        activeSessionEngine.startRestTimer()
                    }
                } else {
                    Logger.d { "proceedFromSummary: No rest timer - marking as completed/idle" }
                    repCounter.reset()
                    activeSessionEngine.resetAutoStopState()

                    // Manual Just Lift dismissal must use the completed lease so it
                    // performs presentation-only cleanup rather than a second RESET.
                    if (isJustLift) {
                        Logger.d { "Just Lift mode: Dismissing completed summary" }
                        val completed = completion ?: run {
                            Logger.w { "proceedFromSummary: manual Just Lift dismissal skipped because no completion is claimed" }
                            return@launch
                        }
                        if (!activeSessionEngine.dismissCompletedJustLiftSummary(
                                completion = completed,
                                restSeconds = coordinator._workoutParameters.value.justLiftRestSeconds,
                            )
                        ) return@launch

                    } else {
                        coordinator._workoutState.value = WorkoutState.Completed
                    }
                }
            } finally {
                coordinator.proceedFromSummaryInProgress.value = false
            }
        }
    }

    // ===== Issue #1391 Phase 1 (packet B1): bounded remote set-control seam =====

    /**
     * Issue #1391 (packets B1/B2): canonical `executionId:sessionId` identity of the
     * live set execution, for remote-control command anchoring. Manager-level accessor;
     * watch-side controllers never touch the engine directly.
     */
    fun currentRemoteExecutionIdentityOrNull(): String? =
        activeSessionEngine.currentExecutionLeaseOrNull()?.let(::executionIdentityOf)

    /**
     * Watch-driven set control: ends the CURRENT set exactly once through the
     * EXISTING manual-completion machinery and prepares the successor WITHOUT
     * starting it, returning an honest typed receipt observed from the commit
     * path — never from UI-state polling.
     *
     * Sequence: reserve the current execution + no-autostart authority ->
     * invoke the existing manual-completion path -> immutable completion/profile
     * facts are captured and finalized exactly once by that path -> teardown is
     * initiated independently of the save -> the exact successful commit (or an
     * explicit no-save decision) is observed -> teardown Ready is awaited ->
     * context/authority is revalidated -> normal next-target planning prepares
     * the successor without starting it. Handle auto-start, summary auto-advance
     * and any queued successor start are suppressed for the whole window.
     *
     * Semantics:
     * - `expectedExecutionIdentity` must match the live execution's
     *   `executionId:sessionId` exactly; on any mismatch the operation returns
     *   terminal [RemoteSetControlTerminal.SUPERSEDED] without mutating.
     * - persistence is [RemotePersistenceOutcome.SUCCEEDED] only when the exact
     *   commit was observed, [RemotePersistenceOutcome.NOT_REQUIRED] only for an
     *   explicit no-save decision, and a save still stuck at the end of the
     *   result window stays [RemotePersistenceOutcome.PENDING] with a FAILED
     *   terminal that blocks the next start (as does a FAILED commit).
     * - `SetSummary` publication is never treated as a receipt.
     * - [RemoteCompletionDecision] is the phone-equivalent save/discard
     *   attribution: real routines with working reps save and advance
     *   (SAVED_AND_ADVANCED); temp_single_*, zero-working-reps and warmup sets
     *   follow the phone's discard-and-retry behavior (DISCARDED_AND_RETRIED).
     */
    override suspend fun endCurrentSetAndPrepareNext(expectedExecutionIdentity: String): RemoteSetControlReceipt {
        val operationId = KmpUtils.randomUUID()
        val observedAtEntry = activeSessionEngine.currentExecutionLeaseOrNull()?.let(::executionIdentityOf)
        if (coordinator.partnerPolicy != null) {
            // Issue #1428: turns, per-lifter loads and the swap gate are phone-only, so a
            // remote end-set never mutates a partner workout.
            return RemoteSetControlReceipt(
                operationId = operationId,
                expectedExecutionIdentity = expectedExecutionIdentity,
                observedExecutionIdentity = observedAtEntry,
                completionDecision = RemoteCompletionDecision.NO_COMPLETION,
                persistence = RemotePersistenceOutcome.NOT_REQUIRED,
                teardownState = RemoteTeardownState.READY,
                terminal = RemoteSetControlTerminal.PHONE_INPUT_REQUIRED,
            )
        }
        val reservation = when (
            val reserve = activeSessionEngine.reserveRemoteSetControl(expectedExecutionIdentity, operationId)
        ) {
            ActiveSessionEngine.RemoteSetControlReserveResult.Superseded -> {
                return RemoteSetControlReceipt(
                    operationId = operationId,
                    expectedExecutionIdentity = expectedExecutionIdentity,
                    observedExecutionIdentity = observedAtEntry,
                    completionDecision = RemoteCompletionDecision.NO_COMPLETION,
                    persistence = RemotePersistenceOutcome.NOT_REQUIRED,
                    teardownState = RemoteTeardownState.READY,
                    terminal = RemoteSetControlTerminal.SUPERSEDED,
                )
            }
            ActiveSessionEngine.RemoteSetControlReserveResult.PhoneInputPending -> {
                return RemoteSetControlReceipt(
                    operationId = operationId,
                    expectedExecutionIdentity = expectedExecutionIdentity,
                    observedExecutionIdentity = observedAtEntry,
                    completionDecision = RemoteCompletionDecision.NO_COMPLETION,
                    persistence = RemotePersistenceOutcome.NOT_REQUIRED,
                    teardownState = RemoteTeardownState.READY,
                    terminal = RemoteSetControlTerminal.PHONE_INPUT_REQUIRED,
                )
            }
            is ActiveSessionEngine.RemoteSetControlReserveResult.Reserved -> reserve.reservation
        }
        return try {
            runRemoteSetControlOperation(reservation)
        } finally {
            activeSessionEngine.releaseRemoteSetControl(reservation)
            activeSessionEngine.clearRemoteObservationSignals(reservation.lease.sessionId)
        }
    }

    private suspend fun runRemoteSetControlOperation(
        reservation: RemoteSetControlReservation,
    ): RemoteSetControlReceipt {
        val sessionId = reservation.lease.sessionId

        // The EXISTING manual-completion path: claim-bound, exactly one transition.
        activeSessionEngine.invokeRemoteManualCompletion(reservation)

        // Observe the exact commit outcome (or an explicit no-save decision) from
        // the commit path's own ledger, inside the bounded result window.
        val commitOutcome = if (reservation.route == RemoteCompletionRoute.SAVE_AND_ADVANCE) {
            activeSessionEngine.awaitRemoteSetCommitOutcome(sessionId)
        } else {
            null
        }

        // Await the machine teardown reaching Ready (or an explicit recovery
        // requirement) — teardown is initiated independently of the save.
        val teardownSettled = withTimeoutOrNull(REMOTE_SET_CONTROL_RESULT_WINDOW_MS) {
            machineTeardownState.first { state ->
                state is MachineTeardownState.Ready || state is MachineTeardownState.RecoveryRequired
            }
        }
        val teardownReady = teardownSettled is MachineTeardownState.Ready

        // Let the existing completion pipeline finish its own presentation so it
        // cannot race the prepare-only planning below.
        withTimeoutOrNull(REMOTE_SET_CONTROL_RESULT_WINDOW_MS) {
            activeSessionEngine.remotePresentationSettled(sessionId).await()
        }

        val bodyweightPromptPending = activeSessionEngine.isRemoteBodyweightPromptPending(reservation.lease)
        val persistenceStatus = activeSessionEngine.remotePersistenceOutcome(sessionId)
        val persistence = when {
            commitOutcome != null -> commitOutcome
            reservation.route != RemoteCompletionRoute.SAVE_AND_ADVANCE -> RemotePersistenceOutcome.NOT_REQUIRED
            bodyweightPromptPending -> RemotePersistenceOutcome.PENDING
            persistenceStatus != RemotePersistenceOutcome.NOT_REQUIRED -> persistenceStatus
            // The save route claimed a completion but the commit path decided
            // nothing yet: unresolved at result-window end.
            else -> RemotePersistenceOutcome.PENDING
        }

        // Revalidate context/authority before mutating anything further.
        val currentLease = activeSessionEngine.currentExecutionLeaseOrNull()
        val noForeignExecution = currentLease == null ||
            executionIdentityOf(currentLease) == reservation.expectedExecutionIdentity
        val contextStillCurrent = activeSessionEngine.isRemoteSetControlReservationCurrent(reservation) &&
            noForeignExecution &&
            coordinator.currentRoutineSessionId == reservation.routineSessionIdAtReserve &&
            coordinator.currentRoutineId == reservation.routineIdAtReserve

        val isJustLiftCompletion = reservation.completion.isJustLift
        val saveClaimed = reservation.route == RemoteCompletionRoute.SAVE_AND_ADVANCE &&
            persistence != RemotePersistenceOutcome.NOT_REQUIRED

        val terminal = when {
            !contextStillCurrent -> RemoteSetControlTerminal.SUPERSEDED
            !teardownReady -> RemoteSetControlTerminal.FAILED
            persistence == RemotePersistenceOutcome.FAILED -> RemoteSetControlTerminal.FAILED
            persistence == RemotePersistenceOutcome.PENDING && !bodyweightPromptPending ->
                RemoteSetControlTerminal.FAILED
            bodyweightPromptPending -> RemoteSetControlTerminal.PHONE_INPUT_REQUIRED
            isJustLiftCompletion && reservation.route == RemoteCompletionRoute.SAVE_AND_ADVANCE ->
                // The completion path clears the Just Lift selection: the phone must
                // re-select before a successor exists. Never fabricate a target.
                RemoteSetControlTerminal.PHONE_INPUT_REQUIRED
            reservation.route == RemoteCompletionRoute.DISCARD_AND_RETRY ->
                // The discard path already prepared the retry in SetReady (or left
                // Just Lift Idle with its selection intact).
                RemoteSetControlTerminal.PREPARED
            else -> prepareSuccessorForRemoteControl(reservation)
        }

        val completionDecision = when {
            // A deferred bodyweight save owns no completion decision yet: the rep-entry
            // dialog completes (and saves) the set later, so SAVED_AND_ADVANCED would
            // misreport a save that has not happened (frozen receipt semantics:
            // NO_COMPLETION = "no completion decision was reached").
            saveClaimed && !bodyweightPromptPending && terminal != RemoteSetControlTerminal.SUPERSEDED ->
                RemoteCompletionDecision.SAVED_AND_ADVANCED
            reservation.route == RemoteCompletionRoute.DISCARD_AND_RETRY ->
                RemoteCompletionDecision.DISCARDED_AND_RETRIED
            else -> RemoteCompletionDecision.NO_COMPLETION
        }

        return RemoteSetControlReceipt(
            operationId = reservation.operationId,
            expectedExecutionIdentity = reservation.expectedExecutionIdentity,
            observedExecutionIdentity = reservation.expectedExecutionIdentity,
            completionDecision = completionDecision,
            persistence = persistence,
            teardownState = if (teardownReady) RemoteTeardownState.READY else RemoteTeardownState.PENDING,
            terminal = terminal,
        )
    }

    /**
     * Normal next-target planning, prepare-only: resolves the routine's next step
     * exactly as the phone's continue path does and prepares it in SetReady
     * WITHOUT starting it (auto-start stays suppressed by the operation's hold).
     * No target is ever fabricated: a Just Lift / no-routine flow and a rest-owned
     * transition return their honest terminals instead.
     */
    private fun prepareSuccessorForRemoteControl(
        reservation: RemoteSetControlReservation,
    ): RemoteSetControlTerminal {
        val state = coordinator._workoutState.value
        val plan = coordinator._restTransitionPlan.value
        if (state is WorkoutState.Resting ||
            plan is RestTransitionPlan.UnresolvedDropOffer ||
            plan is RestTransitionPlan.AcceptedRetry
        ) {
            // A rest/offer owns the transition: no successor is prepared here.
            return RemoteSetControlTerminal.COMPLETE
        }
        val routine = coordinator._loadedRoutine.value
            ?: return RemoteSetControlTerminal.PHONE_INPUT_REQUIRED
        val currentExercise = routine.exercises.getOrNull(coordinator._currentExerciseIndex.value)
        val completedWorkingReps = reservation.completion.actualReps
        val isLastSetOfExercise = coordinator._currentSetIndex.value >= (currentExercise?.setReps?.size ?: 1) - 1
        if (isLastSetOfExercise && completedWorkingReps > 0) {
            val currentExerciseIndex = coordinator._currentExerciseIndex.value
            coordinator._completedExercises.value = coordinator._completedExercises.value + currentExerciseIndex
            coordinator._skippedExercises.value = coordinator._skippedExercises.value - currentExerciseIndex
        }
        coordinator._currentSetRpe.value = null

        restTransitionNavigationLookupsForTest++
        val nextStep = successorStep(
            routine,
            coordinator._currentExerciseIndex.value,
            coordinator._currentSetIndex.value,
        )
        if (nextStep == null) {
            activeSessionEngine.completeRoutineRun(backupTag = "remote-set-complete")
            return RemoteSetControlTerminal.COMPLETE
        }

        // Prepare-only successor: exactly the phone's manual-control SetReady
        // preparation, without any start.
        val (nextExIdx, nextSetIdx) = nextStep
        val nextExercise = routine.exercises[nextExIdx]
        val nextSetWeight = activeSessionEngine.resolveOccurrenceSetWeight(nextExercise, nextSetIdx)
        val nextSetReps = nextExercise.setReps.getOrNull(nextSetIdx)
        val isNextSetLastSet = nextSetIdx >= nextExercise.setReps.size - 1
        val nextIsAMRAP = nextSetReps == null || (nextExercise.isAMRAP && isNextSetLastSet)

        activeSessionEngine.mutateConfigurationInputs {
            coordinator._currentExerciseIndex.value = nextExIdx
            coordinator._currentSetIndex.value = nextSetIdx
            coordinator._currentSetRpe.value = null
            coordinator._workoutParameters.value = coordinator._workoutParameters.value.copy(
                weightPerCableKg = nextSetWeight,
                reps = nextSetReps ?: 0,
                programMode = nextExercise.programMode,
                echoLevel = nextExercise.echoLevel,
                eccentricLoad = nextExercise.eccentricLoad,
                progressionRegressionKg = nextExercise.progressionKg,
                selectedExerciseId = nextExercise.exercise.id,
                isAMRAP = nextIsAMRAP,
                stallDetectionEnabled = nextExercise.stallDetectionEnabled,
                stopAtTop = nextExercise.stopAtTop,
                repCountTiming = nextExercise.repCountTiming,
            )
        }
        repCounter.resetCountsOnly()
        activeSessionEngine.resetAutoStopState()
        coordinator._workoutState.value = WorkoutState.Idle
        enterSetReady(nextExIdx, nextSetIdx)
        return RemoteSetControlTerminal.PREPARED
    }

    // ===== Cleanup =====

    fun cleanup() {
        summaryAutoAdvanceJob?.cancel()
        activeSessionEngine.cleanup()
        workoutServiceController.stop()
    }
}
