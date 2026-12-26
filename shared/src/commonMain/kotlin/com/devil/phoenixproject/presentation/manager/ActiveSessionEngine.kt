package com.devil.phoenixproject.presentation.manager

import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.data.integration.ExternalActivityRepository
import com.devil.phoenixproject.data.integration.HealthExportMarkers
import com.devil.phoenixproject.data.integration.HealthIntegration
import com.devil.phoenixproject.data.integration.HealthWorkoutExportBuilder
import com.devil.phoenixproject.data.integration.IntegrationSyncCursorRepository
import com.devil.phoenixproject.data.preferences.PreferencesManager
import com.devil.phoenixproject.data.preferences.toDocument
import com.devil.phoenixproject.data.preferences.toLegacySingleExerciseDefaults
import com.devil.phoenixproject.data.repository.ActiveProfileContext
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeDiscoveryResult
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeDocument
import com.devil.phoenixproject.data.repository.WorkoutExtensionPhase
import com.devil.phoenixproject.data.repository.WorkoutExtensionSnapshot
import com.devil.phoenixproject.data.repository.effectiveRoutineForRecovery
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeLoadResult
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeLookupKey
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeRepository
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeResumeResult
import com.devil.phoenixproject.data.repository.RoutineRunStartDocument
import com.devil.phoenixproject.data.repository.RunStartSelection
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeRowRevision
import com.devil.phoenixproject.data.repository.ManualResumeContinuation
import com.devil.phoenixproject.data.repository.AutoStopUiState
import com.devil.phoenixproject.data.repository.BleRepository
import com.devil.phoenixproject.data.repository.CompletedSetRepository
import com.devil.phoenixproject.data.repository.ConnectionLogRepository
import com.devil.phoenixproject.data.repository.EquipmentRackRepository
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.HandleState
import com.devil.phoenixproject.data.repository.LogEventType
import com.devil.phoenixproject.data.repository.MachineSafetyWorkoutKind
import com.devil.phoenixproject.data.repository.ProfileContextUnavailableException
import com.devil.phoenixproject.data.repository.ProfileEquipmentRackRepository
import com.devil.phoenixproject.data.repository.RepNotification
import com.devil.phoenixproject.data.repository.RestoredTeardownSeedSnapshot
import com.devil.phoenixproject.data.repository.StaleProfileContextException
import com.devil.phoenixproject.data.repository.ActiveCycleAction
import com.devil.phoenixproject.data.repository.TrainingCycleRepository
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.data.sync.SyncTriggerManager
import com.devil.phoenixproject.domain.model.ActiveRackSelection
import com.devil.phoenixproject.domain.model.BiomechanicsRepResult
import com.devil.phoenixproject.domain.model.BiomechanicsSetSummary
import com.devil.phoenixproject.domain.model.BodyweightVariantOption
import com.devil.phoenixproject.domain.model.CompletedSet
import com.devil.phoenixproject.domain.model.SessionTiming
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.ConnectionStatus
import com.devil.phoenixproject.domain.model.DropPercentage
import com.devil.phoenixproject.domain.model.DropSetCandidateResolution
import com.devil.phoenixproject.domain.model.DropSetConfiguration
import com.devil.phoenixproject.domain.model.DropSetEligibilityResult
import com.devil.phoenixproject.domain.model.DropSetIneligibleReason
import com.devil.phoenixproject.domain.model.ExerciseLoadOverlay
import com.devil.phoenixproject.domain.model.FiveThreeOneRoutineDetector
import com.devil.phoenixproject.domain.model.HapticEvent
import com.devil.phoenixproject.domain.model.IntegrationProvider
import com.devil.phoenixproject.domain.model.JustLiftDefaultsDocument
import com.devil.phoenixproject.domain.model.LogicalSetKey
import com.devil.phoenixproject.domain.model.PlannedSetAttemptState
import com.devil.phoenixproject.domain.model.ProfileSectionMetadata
import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RackItem
import com.devil.phoenixproject.domain.model.RackItemBehavior
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.RepCountTiming
import com.devil.phoenixproject.domain.model.RepEvent
import com.devil.phoenixproject.domain.model.PAIRED_CABLE_POWER_METHOD
import com.devil.phoenixproject.domain.model.RepMetricData
import com.devil.phoenixproject.domain.model.RepType
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExecutionIdentity
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.RoutineItem
import com.devil.phoenixproject.domain.model.RoutineLaunchOrigin
import com.devil.phoenixproject.domain.model.SessionBodyweightState
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.SetQualitySummary
import com.devil.phoenixproject.domain.model.SetType
import com.devil.phoenixproject.domain.model.SingleExerciseDefaultsDocument
import com.devil.phoenixproject.domain.model.TrainingCycle
import com.devil.phoenixproject.domain.model.UserPreferences
import com.devil.phoenixproject.domain.model.WeightAdjustmentInput
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.domain.model.elapsedRealtimeMillis
import com.devil.phoenixproject.domain.model.generateUUID
import com.devil.phoenixproject.domain.premium.BiomechanicsEngine
import com.devil.phoenixproject.domain.premium.reachedCommandedLoadForAggregates
import com.devil.phoenixproject.domain.replay.RepBoundaryDetector
import com.devil.phoenixproject.domain.usecase.ApplyEquipmentRackLoadUseCase
import com.devil.phoenixproject.domain.usecase.BodyweightVolumeCalculator
import com.devil.phoenixproject.domain.usecase.DropSetCandidateRequest
import com.devil.phoenixproject.domain.usecase.DropSetCandidateResolver
import com.devil.phoenixproject.domain.usecase.DropSetEligibilityPolicy
import com.devil.phoenixproject.domain.usecase.DropSetEligibilityRequest
import com.devil.phoenixproject.domain.usecase.EchoAchievedLoadResolver
import com.devil.phoenixproject.domain.usecase.RecommendWeightAdjustmentUseCase
import com.devil.phoenixproject.domain.usecase.RegenerateFiveThreeOneRoutinesUseCase
import com.devil.phoenixproject.domain.usecase.RepCounterFromMachine
import com.devil.phoenixproject.domain.usecase.RoutineSetWeightRequest
import com.devil.phoenixproject.domain.usecase.RoutineSetWeightResolver
import com.devil.phoenixproject.getPlatform
import com.devil.phoenixproject.util.BleConstants
import com.devil.phoenixproject.util.BlePacketFactory
import com.devil.phoenixproject.util.CommandLimits
import com.devil.phoenixproject.util.isNoSessionsForRoutineFailure
import com.devil.phoenixproject.util.Constants
import com.devil.phoenixproject.util.withPlatformLock
import com.devil.phoenixproject.util.DataBackupManager
import com.devil.phoenixproject.util.KmpUtils
import com.devil.phoenixproject.util.WorkoutCommandValidator
import com.devil.phoenixproject.domain.powerloss.ExecutionTargetPlan
import com.devil.phoenixproject.domain.powerloss.PowerLossConfig
import com.devil.phoenixproject.domain.powerloss.PowerLossDecision
import com.devil.phoenixproject.domain.powerloss.PowerLossHudState
import com.devil.phoenixproject.domain.powerloss.TargetMode
import com.devil.phoenixproject.presentation.powerloss.powerLossExecutionConfigFor
import com.devil.phoenixproject.presentation.powerloss.powerLossRuntimeSettingsForRoutineSet
import com.devil.phoenixproject.util.rethrowIfCancellation
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

internal fun UserPreferences.verbalEncouragementEventOrNull(): HapticEvent.VERBAL_ENCOURAGEMENT? {
    if (!beepsEnabled || !verbalEncouragementEnabled) return null
    val effectiveVulgar = vulgarModeEnabled && adultsOnlyConfirmed
    val effectiveDominatrix = effectiveVulgar &&
        dominatrixModeUnlocked && dominatrixModeActive
    return HapticEvent.VERBAL_ENCOURAGEMENT(
        vulgarTier = vulgarTier,
        dominatrixMode = effectiveDominatrix,
        vulgarMode = effectiveVulgar,
    )
}

/**
 * Issue #1394: the machine-configuration settings a set start CONFIGs on the trainer —
 * program mode plus the Echo level and eccentric load carried by the Echo (0x4E) frame.
 *
 * Two snapshots of this triple answer "does this entry boundary change what the
 * machine is configured to do?": the OUTGOING execution's applied configuration
 * (frozen at command-capture time — never the mutable coordinator block, which rest
 * screen edits can overwrite) and the fully RESOLVED successor configuration (entry
 * defaults + per-set Echo values + rest overrides).
 */
internal data class AppliedMachineConfiguration(
    val programMode: ProgramMode,
    val echoLevel: EchoLevel,
    val eccentricLoad: EccentricLoad,
)

/**
 * Issue #1394: does this transition require a deferred, explicitly started successor
 * CONFIG (the Issue #572 manual Start gate), or are the resolved settings equivalent
 * to what the trainer is already running?
 *
 * Adjacent-duplicate IDENTITY alone must not answer this question. Manual readiness
 * is preserved only for real configuration transitions and for the conservative case
 * where the outgoing applied configuration cannot be established ([outgoingApplied]
 * is null), because there is no proof the successor would re-CONFIG the same mode.
 */
internal fun requiresExplicitConfigurationTransition(
    outgoingApplied: AppliedMachineConfiguration?,
    destination: AppliedMachineConfiguration,
): Boolean {
    if (outgoingApplied == null) return true
    return outgoingApplied != destination
}

data class BiomechanicsRepInput(
    val repNumber: Int,
    val concentricMetrics: List<WorkoutMetric>,
    val allRepMetrics: List<WorkoutMetric>,
    val timestamp: Long,
    /** Issue #1400: false keeps this rep out of set-level velocity aggregates and the loss baseline. */
    val aggregateEligible: Boolean = true,
)

fun interface BiomechanicsRepProcessor {
    suspend fun process(
        engine: BiomechanicsEngine,
        input: BiomechanicsRepInput,
    ): BiomechanicsRepResult

    companion object {
        val Default = BiomechanicsRepProcessor { engine, input ->
            engine.processRep(
                repNumber = input.repNumber,
                concentricMetrics = input.concentricMetrics,
                allRepMetrics = input.allRepMetrics,
                timestamp = input.timestamp,
                aggregateEligible = input.aggregateEligible,
            )
        }
    }
}

private class ExecutionBiomechanicsContext(
    val lease: ExecutionLease,
    val engine: BiomechanicsEngine,
    var velocityThresholdAlertEmitted: Boolean = false,
    var verbalEncouragementEmitted: Boolean = false,
    var consecutiveThresholdReps: Int = 0,
    val powerLoss: PowerLossSetController = PowerLossSetController(),
    val activeRepJobs: BiomechanicsRepJobs = BiomechanicsRepJobs(),
)

private data class PendingTeardownReadyContinuation(
    val lease: ExecutionLease,
    val callback: () -> Unit,
)

private data class ResetMachineTeardownOwner(
    val id: Long,
    val lease: ExecutionLease,
)

private data class ExternalCommandInputStamp(
    val profileId: String,
    val profileRackItems: List<RackItem>,
    val profileRackMetadata: ProfileSectionMetadata,
    val repositoryRackItems: List<RackItem>,
)

private data class QueuedStartCandidate(
    val profileId: String,
    val loadedRoutineId: String?,
    val routineId: String?,
    val routineSessionId: String?,
    val routineName: String?,
    val cycleId: String?,
    val cycleDayNumber: Int?,
    val routineExercise: RoutineExercise?,
    val selectedExerciseId: String?,
    val exerciseIndex: Int,
    val setIndex: Int,
    val warmupSetIndex: Int,
    val requiresMachine: Boolean,
    val workoutParameters: WorkoutParameters,
    val activeRackItemIds: List<String>,
    val activeRackBehaviorOverrides: Map<String, RackItemBehavior>,
    val externalCommandInputStamp: ExternalCommandInputStamp,
)

private data class PendingResetStart(
    val owner: ResetMachineTeardownOwner,
    val successorToken: NoCurrentSuccessorToken,
    val candidate: QueuedStartCandidate,
    val skipCountdown: Boolean,
    val isJustLiftMode: Boolean,
)

private data class DeferredMachineConfigurationTeardown(
    val lease: ExecutionLease,
    val reason: TeardownReason,
    val attempt: Int,
    val afterReady: (() -> Unit)?,
)

private data class PersistedRestTimerOwner(
    val transitionId: String,
    val sourceExecutionId: String,
    val job: Job,
    var navigationParametersPublished: Boolean = false,
)

private data class PersistedRestTimerClaim(
    val previousJob: Job?,
)

private data class PersistedRestTimerActionAuthority(
    val timerJob: Job,
    val transitionId: String,
    val sourceExecutionId: String,
    val plan: RestTransitionPlan,
    val documentVersion: Long,
    val deadlineEpochMs: Long?,
    val isPaused: Boolean,
    val requiresExpiredDeadline: Boolean,
)

private data class AuthorizedPersistedRestTimerAction(
    val command: RestTransitionCommand.SkipRest,
    val authority: PersistedRestTimerActionAuthority,
)

private data class RestTransitionApplicationResult(
    val reduction: RestTransitionReduction,
    val normalTransitionConsumed: Boolean,
)

private data class RestoredRuntimeOwner(
    val handle: RoutineResumeHandle.Persisted,
    val document: ActiveWorkoutRuntimeDocument,
    val documentVersion: Long,
    val guardOwner: RestoredRuntimeOwnerToken,
    val sourceContext: RestoredRetrySourceContext,
    val rackBehaviorOverrides: Map<String, RackItemBehavior>,
    val externalCommandInputStamp: ExternalCommandInputStamp,
)

private data class RestoredRestTimerOwner(
    val guardOwner: RestoredRuntimeOwnerToken,
    val document: ActiveWorkoutRuntimeDocument,
    val documentVersion: Long,
    val transitionId: String,
    val sourceExecutionId: String,
    // Shared only by control revisions and expiry of this exact restored timer.
    val controlLineage: Any = Any(),
    val monotonicDeadlineElapsedRealtimeMs: Long?,
    val job: Job?,
)

private data class RestoredRestTimerPublication(
    val jobToStart: Job?,
    val jobsToCancel: List<Job>,
)

private sealed interface RestoredRestTimerMutation {
    data class Extend(val seconds: Int) : RestoredRestTimerMutation
    data object TogglePause : RestoredRestTimerMutation
    data object Reset : RestoredRestTimerMutation
}

private data class RestoredNormalDispatch(
    val owner: RestoredRuntimeOwner,
    val plan: RestTransitionPlan.NormalAdvance,
    val routine: Routine,
    val exerciseIndex: Int,
    val setIndex: Int,
)

private data class RestoredActionApplication(
    val reduction: RestTransitionReduction,
    val normalDispatch: RestoredNormalDispatch? = null,
    val acceptedOwner: RestoredRuntimeOwner? = null,
)

private data class PendingRuntimeResume(
    val handle: RoutineResumeHandle.Persisted,
    val externalCommandInputStamp: ExternalCommandInputStamp,
    val result: CompletableDeferred<ActiveWorkoutRuntimeResumeResult>,
)

internal enum class RuntimeCleanupReason {
    ROUTINE_COMPLETED,
    END_WORKOUT,
    EXPLICIT_RESTART,
    PROFILE_CHANGED,
    IDENTITY_MISMATCH,
    INVALID_DOCUMENT,
    DISCARD_RECOVERY,
}

private enum class RuntimeCleanupPlanVariant { NONE, NORMAL, UNRESOLVED, ACCEPTED, DECLINED }

private sealed interface RuntimeCleanupSource {
    data class ActiveDocument(
        val engineVersion: Long,
        val sourceExecutionId: String,
        val sourceStableSessionId: String,
    ) : RuntimeCleanupSource

    data class PendingInitialReplace(val candidateToken: Long) : RuntimeCleanupSource

    data class PendingEngineReplace(
        val candidateToken: Long,
        val expectedPublishedEngineVersion: Long?,
    ) : RuntimeCleanupSource

    data class RestoredOwner(
        val owner: RestoredRuntimeOwnerToken,
        val engineVersion: Long,
    ) : RuntimeCleanupSource

    data class ColdHandle(
        val rowRevision: com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeRowRevision,
    ) : RuntimeCleanupSource
}

private data class RuntimeCleanupCandidate(
    val document: ActiveWorkoutRuntimeDocument,
    val source: RuntimeCleanupSource,
)

private data class PendingRuntimeReplaceCandidate(
    val candidateToken: Long,
    val document: ActiveWorkoutRuntimeDocument,
    val origin: RuntimeCleanupCandidate,
    val expectedPublishedEngineVersion: Long?,
)

private data class RuntimeCleanupTarget(
    val reason: RuntimeCleanupReason,
    val lookupKey: ActiveWorkoutRuntimeLookupKey,
    val initialRowRevision: com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeRowRevision?,
    val expectedDocument: ActiveWorkoutRuntimeDocument?,
    val source: RuntimeCleanupSource,
    val planVariant: RuntimeCleanupPlanVariant,
    val exitPresentation: Boolean,
)

// A missing row is not proof that this invocation deleted the discovered revision.
private enum class RuntimeCleanupResult { CLEARED, DELETED_EXACT, RETRYABLE_FAILURE, SUPERSEDED }

private data class RuntimeCleanupDetachedEffects(
    val completeNavigationFollower: (() -> Unit)? = null,
    val jobs: List<Job> = emptyList(),
)

private data class CompletedNoLeasePresentation(
    val loadedRoutine: Routine,
    val routineId: String?,
    val routineSessionId: String?,
    val workoutState: WorkoutState,
    val routineFlowState: RoutineFlowState.Complete,
)

private sealed interface RuntimeHydrationValidation {
    data class Valid(
        val document: ActiveWorkoutRuntimeDocument,
        val preparation: RoutineRecoveryPreparation,
        val sourceContext: RestoredRetrySourceContext,
    ) : RuntimeHydrationValidation

    data object Invalid : RuntimeHydrationValidation
    data object RetryableFailure : RuntimeHydrationValidation
}

private data class PlanOwnedRestPresentation(
    val documentVersion: Long,
    val remainingSeconds: Int,
    val originalDurationSeconds: Int,
    val isPaused: Boolean,
    val restingState: WorkoutState.Resting,
    val navigationParameters: WorkoutParameters?,
)

private data class AcceptedRetryPermission(
    val transitionId: String,
    val sourceExecutionId: String,
    val documentVersion: Long,
    val source: AcceptedRetryPermissionSource,
)

private sealed interface AcceptedRetryPermissionSource {
    data object Manual : AcceptedRetryPermissionSource

    data class Timer(
        val ownerJob: Job,
        val deadlineEpochMs: Long?,
    ) : AcceptedRetryPermissionSource

    data class Restored(
        val owner: RestoredRuntimeOwnerToken,
    ) : AcceptedRetryPermissionSource
}

private data class AcceptedRetryGateSnapshot(
    val gate: RetryPersistenceGate,
    val document: ActiveWorkoutRuntimeDocument,
    val documentVersion: Long,
    val plan: RestTransitionPlan.AcceptedRetry,
    val permission: AcceptedRetryPermission?,
    val expectedSource: ExecutionLease?,
    val restoredOwner: RestoredRuntimeOwner?,
    val completion: SetExecutionCompletion?,
    val commandTemplate: WorkoutParameters,
    val recoveryPublicationEpoch: Long,
    val configurationInputEpoch: Long,
    val externalCommandInputStamp: ExternalCommandInputStamp,
)

private data class AcceptedRetryStartClaim(
    val token: String,
    val transitionId: String,
    val sourceStableSessionId: String,
    val sourceExecutionId: String,
    val attemptNumber: Int,
)

private data class RetryStartRequest(
    val startClaim: AcceptedRetryStartClaim? = null,
    val expectedSource: ExecutionLease?,
    val restoredOwnerToken: RestoredRuntimeOwnerToken? = null,
    val sourceStableSessionId: String,
    val sourceAttemptNumber: Int,
    val requiresLivePersistedClaim: Boolean,
    val runtimeDocumentVersion: Long,
    val recoveryPublicationEpoch: Long,
    val configurationInputEpoch: Long,
    val externalCommandInputStamp: ExternalCommandInputStamp?,
    val profileId: String,
    val routineId: String,
    val routineSessionId: String,
    val routineExerciseId: String,
    val logicalSetKey: LogicalSetKey,
    val plannedSetId: String?,
    val plannedTargetReps: Int?,
    val plannedTargetWeightKg: Float?,
    val exerciseIndex: Int,
    val setIndex: Int,
    val attemptNumber: Int,
    val acceptedDropCount: Int,
    val percentage: DropPercentage,
    val sourceConfiguredStartWeightPerCableKg: Float,
    val sourceCommandTemplate: WorkoutParameters,
    val sourceIsTimed: Boolean,
    val sourceIsBodyweight: Boolean,
    val sourceIsCableExercise: Boolean,
    val sourcePhysicalCableCount: Int?,
    val occurrenceMultiplier: Float,
    val expectedWeightPerCableKg: Float,
    val programmedBaseWeightPerCableKg: Float,
    val params: WorkoutParameters,
    val rackBehaviorOverrides: Map<String, RackItemBehavior>,
)

private sealed interface RetryGateCapture {
    data class Ready(val snapshot: AcceptedRetryGateSnapshot) : RetryGateCapture
    data object Wait : RetryGateCapture
    data class FailClosed(
        val plan: RestTransitionPlan.AcceptedRetry,
        val documentVersion: Long,
        val authority: RetryFailClosedAuthority,
    ) : RetryGateCapture
}

private sealed interface RetryFailClosedAuthority {
    val recoveryPublicationEpoch: Long

    data class Live(
        val source: ExecutionLease,
        override val recoveryPublicationEpoch: Long,
    ) : RetryFailClosedAuthority

    data class Restored(
        val owner: RestoredRuntimeOwnerToken,
        override val recoveryPublicationEpoch: Long,
    ) : RetryFailClosedAuthority
}

private sealed interface RetryRequestBuildResult {
    data class Ready(val request: RetryStartRequest) : RetryRequestBuildResult
    data class FailClosed(val recovery: RetryStartRequest?) : RetryRequestBuildResult
    data object Wait : RetryRequestBuildResult
}

/**
 * Issue #869: longest Set Summary waits for its set's commit. A normal commit takes well
 * under a second; past this bound the summary is shown and the save carries on.
 */
internal const val SUMMARY_COMMIT_WAIT_MS = 5_000L

/**
 * Handles all workout lifecycle logic: start/stop, rep processing, auto-stop,
 * BLE commands, rest timer, session persistence, weight adjustment, Just Lift,
 * and training cycles.
 *
 * Communication:
 * - Reads/writes all state through [coordinator] (WorkoutCoordinator)
 * - NEVER holds references to RoutineFlowManager
 * - For operations requiring routine navigation, uses [WorkoutFlowDelegate]
 *
 * Scope: Receives the SAME CoroutineScope as DWSM for TestScope compatibility.
 */
class ActiveSessionEngine(
    val coordinator: WorkoutCoordinator,
    // Issue #1522: only phone surfaces that can offer Add Exercise on final rest hold
    // the terminal rest. TV and every other surface keep normal immediate completion.
    private val finalRestAddExerciseEnabled: Boolean = false,
    private val bleRepository: BleRepository,
    private val workoutRepository: WorkoutRepository,
    private val exerciseRepository: ExerciseRepository,
    private val repCounter: RepCounterFromMachine,
    private val preferencesManager: PreferencesManager,
    private val gamificationManager: GamificationManager,
    private val trainingCycleRepository: TrainingCycleRepository,
    private val completedSetRepository: CompletedSetRepository,
    private val activeWorkoutRuntimeRepository: ActiveWorkoutRuntimeRepository,
    private val dropSetEligibilityPolicy: DropSetEligibilityPolicy,
    private val dropSetConfigurationProvider: (RoutineExercise) -> DropSetConfiguration,
    private val transitionIdGenerator: () -> String,
    private val offerIdGenerator: () -> String,
    private val syncTriggerManager: SyncTriggerManager?,
    private val recommendWeightAdjustmentUseCase: RecommendWeightAdjustmentUseCase,
    private val equipmentRackRepository: EquipmentRackRepository,
    private val applyEquipmentRackLoadUseCase: ApplyEquipmentRackLoadUseCase,
    private val settingsManager: SettingsManager,
    private val userProfileRepository: UserProfileRepository,
    private val scope: CoroutineScope,
    private val machineSafetyCoordinator: MachineSafetyCoordinator? = null,
    private val biomechanicsDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val powerLossControlSource: PowerLossControlSource = RepositoryPowerLossControlSource(bleRepository),
    private val oldSchoolFastLoadPolicy: OldSchoolFastLoadPolicy = OldSchoolFastLoadPolicy(false),
    private val biomechanicsRepProcessor: BiomechanicsRepProcessor = BiomechanicsRepProcessor.Default,
    private val beforeVbtCommit: (executionId: Long, sessionId: String, repNumber: Int) -> Unit = { _, _, _ -> },
    private val afterVbtDecisionCommit: (executionId: Long, sessionId: String, repNumber: Int) -> Unit = { _, _, _ -> },
    private val afterCompletionClaim: (executionId: Long, sessionId: String, reason: SetEndReason) -> Unit = { _, _, _ -> },
    private val beforeBodyweightCompletionClaim: (executionId: Long, sessionId: String) -> Unit = { _, _ -> },
    private val afterBodyweightCompletionConsume: (executionId: Long, sessionId: String) -> Unit = { _, _ -> },
    private val afterResetInvalidation: (executionId: Long, sessionId: String) -> Unit = { _, _ -> },
    private val afterExecutionBegin: (outgoingExecutionId: Long?, executionId: Long) -> Unit = { _, _ -> },
    private val regenerateFiveThreeOneUseCase: RegenerateFiveThreeOneRoutinesUseCase? = null,
    private val dataBackupManager: DataBackupManager? = null,
    private val healthIntegration: HealthIntegration? = null,
    private val externalActivityRepository: ExternalActivityRepository? = null,
    private val healthExportCursorRepository: IntegrationSyncCursorRepository? = null,
    private val elapsedRealtimeProvider: () -> Long = ::elapsedRealtimeMillis,
    private val wallClockMillisProvider: () -> Long = ::currentTimeMillis,
    private val hrmBleManager: HrmBleManager? = null,
    private val onAcceptedRoutineSetStart: () -> Unit = {},
) {
    private val oldSchoolFastLoadAdmission = OldSchoolFastLoadAdmission()
    private var oldSchoolFastLoadConnectionGeneration = 0L
    private var oldSchoolFastLoadTrainerAddress: String? = null
    val oldSchoolFastLoadReview = oldSchoolFastLoadAdmission.review

    /**
     * Ends Fast load consent when the trainer goes away or is a different one. The connection
     * StateFlow conflates, so a quick swap can arrive as Connected(A) -> Connected(B) with no gap;
     * the start path therefore also calls this directly before it relies on the consent.
     */
    private fun observeOldSchoolFastLoadConnection(state: ConnectionState = bleRepository.connectionState.value) {
        val address = (state as? ConnectionState.Connected)?.deviceAddress
        val previous = oldSchoolFastLoadTrainerAddress
        if (address != null) oldSchoolFastLoadTrainerAddress = address
        if (address != null && (previous == null || previous == address)) return
        oldSchoolFastLoadConnectionGeneration++
        oldSchoolFastLoadAdmission.updateConnectionGeneration(oldSchoolFastLoadConnectionGeneration)
        oldSchoolFastLoadAdmission.cancelReview()
    }

    /** Fast-load write fence: consent is one-set and bound to the connection that confirmed it. */
    private fun requireOldSchoolFastLoadConsent(admissionId: Long?) {
        if (admissionId == null) return
        observeOldSchoolFastLoadConnection()
        check(!oldSchoolFastLoadAdmission.isRevoked(admissionId)) {
            "the trainer connection changed, so the Fast load set was not started"
        }
    }

    fun armOldSchoolFastLoad(): OldSchoolFastLoadReview? {
        if (!oldSchoolFastLoadPolicy.enabled) return null
        val params = coordinator._workoutParameters.value
        if (!params.isJustLift || params.programMode !is ProgramMode.OldSchool) return null
        if (bleRepository.connectionState.value !is ConnectionState.Connected) return null
        if (coordinator._workoutState.value !is WorkoutState.Idle) return null
        observeOldSchoolFastLoadConnection()
        oldSchoolFastLoadAdmission.updateConnectionGeneration(oldSchoolFastLoadConnectionGeneration)
        val review = oldSchoolFastLoadAdmission.arm(params) ?: return null
        // The review owns the next start: drop a running countdown and any start still queued
        // behind the previous set's reset, which would otherwise run underneath it.
        cancelAutoStartTimer()
        executionGuard.supersedeQueuedSuccessors()
        supersedePendingResetStart()
        return review
    }

    fun cancelOldSchoolFastLoad(token: Long? = null) {
        oldSchoolFastLoadAdmission.cancelReview(token)
    }

    fun confirmOldSchoolFastLoad(token: Long): Boolean {
        if (!oldSchoolFastLoadPolicy.enabled || isRemoteSetControlHoldActive()) return false
        if (coordinator.finalRestDecision.value != null || coordinator.currentRoutineSessionId in finishRetries.value) return false
        observeOldSchoolFastLoadConnection()
        val current = coordinator._workoutParameters.value
        if (!current.isJustLift || current.programMode !is ProgramMode.OldSchool ||
            bleRepository.connectionState.value !is ConnectionState.Connected ||
            coordinator._workoutState.value !is WorkoutState.Idle ||
            coordinator._restTransitionPlan.value != null || acceptedRetryStartClaim.value != null ||
            executionGuard.machineTeardownState.value !is MachineTeardownState.Ready
        ) {
            oldSchoolFastLoadAdmission.cancelReview(token)
            return false
        }
        val reservation = oldSchoolFastLoadAdmission.confirm(token, current, oldSchoolFastLoadConnectionGeneration) ?: return false
        val started = startWorkoutInternal(
            skipCountdown = true,
            isJustLiftMode = true,
            retryRequest = null,
            queuedSuccessorToken = null,
            queuedStartCandidate = null,
            autoStartReadyCue = false,
            oldSchoolFastLoad = true,
            oldSchoolFastLoadSnapshot = current,
            oldSchoolFastLoadAdmissionId = reservation,
        )
        if (started == null) oldSchoolFastLoadAdmission.finish(reservation)
        return started != null
    }

    private data class PendingRestRackSelection(
        val itemIds: List<String>,
        val behaviorOverrides: Map<String, RackItemBehavior> = emptyMap(),
    )

    /** Rest edits target the resolved upcoming routine entry while the completed entry remains current. */
    private val pendingRestRackSelections = mutableMapOf<Pair<Int, Int>, PendingRestRackSelection>()

    internal suspend fun discoverRoutineResume(
        routine: Routine,
        inMemoryProgress: InMemoryRoutineProgressSnapshot?,
        launchOrigin: RoutineLaunchOrigin,
        cycleId: String?,
        cycleDayNumber: Int?,
    ): RoutineResumeDiscovery {
        val readyProfile = userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready
            ?: return RoutineResumeDiscovery.Superseded
        if (routine.profileId != readyProfile.profile.id) return RoutineResumeDiscovery.Superseded
        if (launchOrigin == RoutineLaunchOrigin.TRAINING_CYCLES &&
            (cycleId.isNullOrBlank() || cycleDayNumber == null || cycleDayNumber <= 0)
        ) {
            return RoutineResumeDiscovery.Superseded
        }
        val generation = captureRoutineResumeGeneration()
        if (inMemoryProgress != null) {
            if (inMemoryProgress.loadedRoutine.id != routine.id ||
                inMemoryProgress.loadedRoutine.profileId != readyProfile.profile.id ||
                inMemoryProgress.configurationInputEpoch != generation.configurationInputEpoch
            ) {
                return RoutineResumeDiscovery.Superseded
            }
            return RoutineResumeDiscovery.Candidate(
                RoutineResumeHandle.InMemory(
                    selectedProfileId = readyProfile.profile.id,
                    selectedRoutine = routine,
                    activeRoutineSnapshot = inMemoryProgress.loadedRoutine,
                    progressInfo = inMemoryProgress.progressInfo,
                    launchOrigin = launchOrigin,
                    cycleId = cycleId,
                    cycleDayNumber = cycleDayNumber,
                    managerGeneration = generation,
                    exerciseIndex = inMemoryProgress.exerciseIndex,
                    setIndex = inMemoryProgress.setIndex,
                    routineSessionId = inMemoryProgress.routineSessionId,
                    activeLaunchOrigin = inMemoryProgress.launchOrigin,
                    activeCycleId = inMemoryProgress.cycleId,
                    activeCycleDayNumber = inMemoryProgress.cycleDayNumber,
                ),
            )
        }
        val discovery = try {
            activeWorkoutRuntimeRepository.discover(readyProfile.profile.id, routine.id)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return RoutineResumeDiscovery.RetryableFailure
        }
        currentCoroutineContext().ensureActive()
        val currentProfile = userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready
        if (currentProfile?.profile?.id != readyProfile.profile.id ||
            captureRoutineResumeGeneration() != generation
        ) {
            return RoutineResumeDiscovery.Superseded
        }
        val found = discovery as? ActiveWorkoutRuntimeDiscoveryResult.Found
            ?: return RoutineResumeDiscovery.Missing
        val rowRevision: com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeRowRevision
        val progressInfo: ResumableProgressInfo
        val manualRecoveryCoordinates: RestTransitionPlan.Coordinates?
        when (val loadResult = found.loadResult) {
            ActiveWorkoutRuntimeLoadResult.Missing -> return RoutineResumeDiscovery.Missing

            is ActiveWorkoutRuntimeLoadResult.Started -> {
                val start = loadResult.document
                rowRevision = loadResult.rowRevision
                manualRecoveryCoordinates = validatedManualRecoveryCoordinates(routine, start.routineExerciseId, start.sourceExerciseIndex, start.sourceSetIndex)
                progressInfo = persistedProgressInfo(routine, manualRecoveryCoordinates)
            }

            is ActiveWorkoutRuntimeLoadResult.Loaded -> {
                rowRevision = loadResult.rowRevision
                val effective = loadResult.document.effectiveRoutineForRecovery(routine) ?: return RoutineResumeDiscovery.Missing
                manualRecoveryCoordinates = validatedManualRecoveryCoordinates(
                    routine = effective,
                    routineExerciseId = loadResult.document.routineExerciseId,
                    exerciseIndex = loadResult.document.sourceExerciseIndex,
                    setIndex = loadResult.document.sourceSetIndex,
                )
                progressInfo = persistedProgressInfo(effective, manualRecoveryCoordinates)
            }

            is ActiveWorkoutRuntimeLoadResult.Rejected -> {
                val attribution = loadResult.attribution
                    ?: return RoutineResumeDiscovery.Missing
                rowRevision = loadResult.rowRevision
                manualRecoveryCoordinates = validatedManualRecoveryCoordinates(
                    routine = routine,
                    routineExerciseId = attribution.routineExerciseId,
                    exerciseIndex = attribution.sourceExerciseIndex,
                    setIndex = attribution.sourceSetIndex,
                )
                progressInfo = persistedProgressInfo(routine, manualRecoveryCoordinates)
            }
        }
        return RoutineResumeDiscovery.Candidate(
            RoutineResumeHandle.Persisted(
                selectedProfileId = readyProfile.profile.id,
                selectedRoutine = routine,
                lookupKey = found.lookupKey,
                rowRevision = rowRevision,
                progressInfo = progressInfo,
                launchOrigin = launchOrigin,
                cycleId = cycleId,
                cycleDayNumber = cycleDayNumber,
                managerGeneration = generation,
                manualRecoveryCoordinates = manualRecoveryCoordinates,
            ),
        )
    }

    private fun inMemoryRoutineHandleIsCurrent(handle: RoutineResumeHandle.InMemory): Boolean {
        val profile = userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready
            ?: return false
        return handle.selectedProfileId == profile.profile.id &&
            handle.selectedRoutine.profileId == profile.profile.id &&
            handle.activeRoutineSnapshot.profileId == profile.profile.id &&
            captureRoutineResumeGeneration() == handle.managerGeneration &&
            coordinator._loadedRoutine.value == handle.activeRoutineSnapshot &&
            coordinator.currentRoutineSessionId == handle.routineSessionId &&
            coordinator._currentExerciseIndex.value == handle.exerciseIndex &&
            coordinator._currentSetIndex.value == handle.setIndex &&
            coordinator.routineLaunchOrigin == handle.activeLaunchOrigin &&
            coordinator.activeCycleId == handle.activeCycleId &&
            coordinator.activeCycleDayNumber == handle.activeCycleDayNumber
    }

    internal fun resumeInMemoryRoutine(
        handle: RoutineResumeHandle.InMemory,
    ): ActiveWorkoutRuntimeResumeResult = if (inMemoryRoutineHandleIsCurrent(handle)) {
        ActiveWorkoutRuntimeResumeResult.Missing
    } else {
        ActiveWorkoutRuntimeResumeResult.Superseded
    }

    internal fun isRoutineResumeHandleCurrent(
        handle: RoutineResumeHandle.InMemory,
    ): Boolean = inMemoryRoutineHandleIsCurrent(handle)

    internal fun discardInMemoryRoutine(
        handle: RoutineResumeHandle.InMemory,
    ): RoutineResumeDiscardResult = if (inMemoryRoutineHandleIsCurrent(handle)) {
        RoutineResumeDiscardResult.Missing
    } else {
        RoutineResumeDiscardResult.Superseded
    }

    private fun captureRoutineResumeGeneration() = RoutineResumeManagerGeneration(
        configurationInputEpoch = executionGuard.captureConfigurationInputEpoch(),
        recoveryPublicationEpoch = executionGuard.captureRecoveryPublicationEpoch(),
    )

    private fun validatedManualRecoveryCoordinates(
        routine: Routine,
        routineExerciseId: String?,
        exerciseIndex: Int?,
        setIndex: Int?,
    ): RestTransitionPlan.Coordinates? {
        if (routineExerciseId == null || exerciseIndex == null || setIndex == null) return null
        val orderedExercises = routine.getItems().flatMap { item ->
            when (item) {
                is RoutineItem.Single -> listOf(item.exercise)
                is RoutineItem.SupersetItem -> item.superset.exercises
            }
        }
        val exercise = orderedExercises.getOrNull(exerciseIndex) ?: return null
        if (exercise.id != routineExerciseId || setIndex !in exercise.setReps.indices) return null
        return RestTransitionPlan.Coordinates(exerciseIndex, setIndex)
    }

    private fun persistedProgressInfo(
        routine: Routine,
        coordinates: RestTransitionPlan.Coordinates?,
    ): ResumableProgressInfo {
        val exercise = coordinates?.let { coordinate ->
            routine.getItems().flatMap { item ->
                when (item) {
                    is RoutineItem.Single -> listOf(item.exercise)
                    is RoutineItem.SupersetItem -> item.superset.exercises
                }
            }.getOrNull(coordinate.exerciseIndex)
        }
        return ResumableProgressInfo(
            exerciseName = exercise?.exercise?.displayName.orEmpty(),
            currentSet = coordinates?.setIndex?.plus(1) ?: 0,
            totalSets = exercise?.setReps?.size ?: 0,
            currentExercise = coordinates?.exerciseIndex?.plus(1) ?: 0,
            totalExercises = routine.exercises.size,
        )
    }

    internal suspend fun resumeRoutine(
        handle: RoutineResumeHandle.Persisted,
    ): ActiveWorkoutRuntimeResumeResult {
        pendingColdRuntimeCleanupTarget(handle)?.let { target ->
            if (target.reason == RuntimeCleanupReason.DISCARD_RECOVERY) {
                return ActiveWorkoutRuntimeResumeResult.RetryableFailure
            }
        }
        val externalCommandInputStamp = captureExternalCommandInputStamp()
            ?: return ActiveWorkoutRuntimeResumeResult.RetryableFailure
        var leadsAttempt = false
        var supersededPending: PendingRuntimeResume? = null
        val pending = runtimeResumeMutex.withLock {
            pendingRuntimeResume?.takeIf { it.handle == handle } ?: PendingRuntimeResume(
                handle = handle,
                externalCommandInputStamp = externalCommandInputStamp,
                result = CompletableDeferred(),
            ).also {
                supersededPending = pendingRuntimeResume
                pendingRuntimeResume = it
                leadsAttempt = true
            }
        }
        supersededPending?.result?.complete(ActiveWorkoutRuntimeResumeResult.Superseded)
        if (!leadsAttempt) return pending.result.await()
        afterRuntimeResumeSelectionForTest?.invoke(handle)

        try {
            val existingOwner = restTransitionMutex.withLock {
                restoredRuntimeOwner?.takeIf { owner ->
                    owner.handle == handle &&
                        owner.document == activeRuntimeDocument &&
                        coordinator._restTransitionPlan.value == owner.document.restTransitionPlan &&
                        pending.externalCommandInputStamp == owner.externalCommandInputStamp &&
                        hasRestoredOwnerContextAuthority(owner, owner.document)
                }
            }
            val resumed = if (existingOwner != null) {
                ActiveWorkoutRuntimeResumeResult.RestoredRest
            } else {
                resumePersistedRoutine(handle, pending)
            }
            pending.result.complete(resumed)
            return pending.result.await()
        } catch (error: CancellationException) {
            pending.result.completeExceptionally(error)
            throw error
        } catch (error: Throwable) {
            pending.result.completeExceptionally(error)
            throw error
        } finally {
            withContext(NonCancellable) {
                runtimeResumeMutex.withLock {
                    if (pendingRuntimeResume === pending) pendingRuntimeResume = null
                }
            }
        }
    }

    private suspend fun resumePersistedRoutine(
        handle: RoutineResumeHandle.Persisted,
        pending: PendingRuntimeResume,
    ): ActiveWorkoutRuntimeResumeResult {
        if (!runtimeResumeAuthorityIsCurrent(handle, pending)) {
            return ActiveWorkoutRuntimeResumeResult.Superseded
        }

        val loaded = try {
            activeWorkoutRuntimeRepository.load(
                profileId = handle.lookupKey.profileId,
                routineSessionId = handle.lookupKey.routineSessionId,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return ActiveWorkoutRuntimeResumeResult.RetryableFailure
        }
        currentCoroutineContext().ensureActive()
        if (!runtimeResumeAuthorityIsCurrent(handle, pending)) return ActiveWorkoutRuntimeResumeResult.Superseded

        val document = when (loaded) {
            is ActiveWorkoutRuntimeLoadResult.Started -> return resumeRunStart(handle, pending, loaded)
            ActiveWorkoutRuntimeLoadResult.Missing -> return ActiveWorkoutRuntimeResumeResult.Missing

            is ActiveWorkoutRuntimeLoadResult.Rejected -> {
                if (loaded.rowRevision != handle.rowRevision) {
                    return ActiveWorkoutRuntimeResumeResult.Superseded
                }
                return deleteInvalidDiscoveredRuntime(handle, pending)
            }

            is ActiveWorkoutRuntimeLoadResult.Loaded -> {
                if (loaded.rowRevision != handle.rowRevision) {
                    return ActiveWorkoutRuntimeResumeResult.Superseded
                }
                pendingTrackedRuntimeCleanupTarget(handle, loaded.document)?.let { target ->
                    val cleanupResult = clearActiveWorkoutRuntime(target)
                    currentCoroutineContext().ensureActive()
                    if (!runtimeResumeAuthorityIsCurrent(handle, pending)) {
                        return ActiveWorkoutRuntimeResumeResult.Superseded
                    }
                    return when (cleanupResult) {
                        RuntimeCleanupResult.CLEARED, RuntimeCleanupResult.DELETED_EXACT -> ActiveWorkoutRuntimeResumeResult.Missing

                        RuntimeCleanupResult.RETRYABLE_FAILURE ->
                            ActiveWorkoutRuntimeResumeResult.RetryableFailure

                        RuntimeCleanupResult.SUPERSEDED -> ActiveWorkoutRuntimeResumeResult.Superseded
                    }
                }
                loaded.document
            }
        }

        if (!runtimeResumeAuthorityIsCurrent(handle, pending)) {
            return ActiveWorkoutRuntimeResumeResult.Superseded
        }
        val source = validateRuntimeEnvelopeBeforePreparation(document, handle)
            ?: return deleteInvalidDiscoveredRuntime(handle, pending)
        val preparation = try {
            recoveryPreparationCallsForTest++
            flowDelegate?.prepareRoutineForRecovery(
                routine = handle.selectedRoutine,
                runtime = document,
                exerciseIndex = document.sourceExerciseIndex,
                setIndex = document.sourceSetIndex,
                launchOrigin = handle.launchOrigin,
                // Issue #1494: the run's own cycle identity wins over the entry point's, so a
                // cycle run resumed from Daily Routines still credits its day.
                cycleId = document.cycleId ?: handle.cycleId,
                cycleDayNumber = if (document.cycleId != null) document.cycleDayNumber else handle.cycleDayNumber,
                publicationStillCurrent = { runtimeResumeAuthorityIsCurrent(handle, pending) },
                publishWeightFailure = { failure -> publishRecoveryWeightFailure(handle, pending, failure) },
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: RoutineFlowManager.RecoveryWeightsUnavailableException) {
            currentCoroutineContext().ensureActive()
            return if (runtimeResumeAuthorityIsCurrent(handle, pending)) {
                ActiveWorkoutRuntimeResumeResult.RetryableFailure
            } else {
                ActiveWorkoutRuntimeResumeResult.Superseded
            }
        } catch (_: Exception) {
            return ActiveWorkoutRuntimeResumeResult.RetryableFailure
        } ?: return deleteInvalidDiscoveredRuntime(handle, pending)
        currentCoroutineContext().ensureActive()
        if (!runtimeResumeAuthorityIsCurrent(handle, pending)) return ActiveWorkoutRuntimeResumeResult.Superseded

        if (!validateRuntimePreparationStructure(document, preparation)) {
            return deleteInvalidDiscoveredRuntime(handle, pending)
        }

        val plannedSets = try {
            completedSetRepository.getPlannedSets(document.routineExerciseId)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return ActiveWorkoutRuntimeResumeResult.RetryableFailure
        }
        currentCoroutineContext().ensureActive()
        if (!runtimeResumeAuthorityIsCurrent(handle, pending)) return ActiveWorkoutRuntimeResumeResult.Superseded

        if (!validateRuntimeSourceAndOptionalPlan(document, preparation, source, plannedSets)) {
            return deleteInvalidDiscoveredRuntime(handle, pending)
        }

        // Navigation has already consumed the rest plan. Only history grouping can survive;
        // this branch never enters the restored-runtime publication path below.
        val plan = document.restTransitionPlan ?: return deleteInvalidDiscoveredRuntime(handle, pending, document)

        val durable = try {
            completedSetRepository.isAttemptDurable(
                stableSessionId = document.sourceStableSessionId,
                key = document.logicalSetKey,
                attemptNumber = document.sourceAttemptNumber,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return ActiveWorkoutRuntimeResumeResult.RetryableFailure
        }
        currentCoroutineContext().ensureActive()
        if (!runtimeResumeAuthorityIsCurrent(handle, pending)) return ActiveWorkoutRuntimeResumeResult.Superseded
        if (!durable) return deleteInvalidDiscoveredRuntime(handle, pending)
        if (!runtimeResumeAuthorityIsCurrent(handle, pending)) return ActiveWorkoutRuntimeResumeResult.Superseded

        if (!validateRuntimeCurrentAuthority(document, preparation, source) ||
            !planMatchesRestoredDocument(plan, document, source, preparation)
        ) {
            return deleteInvalidDiscoveredRuntime(handle, pending)
        }
        val validation = RuntimeHydrationValidation.Valid(document, preparation, source)
        val restRackSelection = try {
            resolveRestoredRestRackSelection(
                preparation,
                { runtimeResumeAuthorityIsCurrent(handle, pending) },
                { failure -> publishRecoveryWeightFailure(handle, pending, failure) },
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return ActiveWorkoutRuntimeResumeResult.RetryableFailure
        }
        currentCoroutineContext().ensureActive()
        if (!runtimeResumeAuthorityIsCurrent(handle, pending)) return ActiveWorkoutRuntimeResumeResult.Superseded

        var restoredOwner: RestoredRuntimeOwner? = null
        var restoredTimerPublication: RestoredRestTimerPublication? = null
        val publicationResult = try {
            restTransitionMutex.withLock {
                val currentRestoredOwner = restoredRuntimeOwner
                if (currentRestoredOwner?.handle == handle &&
                    currentRestoredOwner.document == document &&
                    activeRuntimeDocument == document &&
                    coordinator._restTransitionPlan.value == document.restTransitionPlan &&
                    pending.externalCommandInputStamp == currentRestoredOwner.externalCommandInputStamp &&
                    hasRestoredOwnerContextAuthority(currentRestoredOwner, document)
                ) {
                    return@withLock ActiveWorkoutRuntimeResumeResult.RestoredRest
                }
                if (!runtimeResumeAuthorityIsCurrent(handle, pending)) {
                    return@withLock ActiveWorkoutRuntimeResumeResult.Superseded
                }
                val finalLoad = activeWorkoutRuntimeRepository.load(
                    profileId = handle.lookupKey.profileId,
                    routineSessionId = handle.lookupKey.routineSessionId,
                ) as? ActiveWorkoutRuntimeLoadResult.Loaded
                    ?: return@withLock ActiveWorkoutRuntimeResumeResult.Superseded
                currentCoroutineContext().ensureActive()
                if (!runtimeResumeAuthorityIsCurrent(handle, pending)) {
                    return@withLock ActiveWorkoutRuntimeResumeResult.Superseded
                }
                if (finalLoad.rowRevision != handle.rowRevision || finalLoad.document != document) {
                    return@withLock ActiveWorkoutRuntimeResumeResult.Superseded
                }
                val publicationClaim = executionGuard.beginRecoveryPublication(
                    expectedLease = null,
                    expectedSupersessionEpoch = handle.managerGeneration.recoveryPublicationEpoch,
                    allowNoCurrentAfterOwnedInvalidation = false,
                ) ?: return@withLock ActiveWorkoutRuntimeResumeResult.Superseded
                val guardOwner = executionGuard.commitRestoredRuntimePublication(
                    claim = publicationClaim,
                    seed = document.teardownSeed.toRestoredTeardownSeed(),
                    expectedConfigurationInputEpoch = handle.managerGeneration.configurationInputEpoch,
                ) { owner ->
                    restoredTimerPublication = publishRestoredRuntime(
                        handle = handle,
                        validation = validation,
                        restRackSelection = restRackSelection,
                        guardOwner = owner,
                        externalCommandInputStamp = pending.externalCommandInputStamp,
                    )
                    restoredOwner = restoredRuntimeOwner
                } ?: return@withLock ActiveWorkoutRuntimeResumeResult.Superseded
                check(restoredOwner?.guardOwner == guardOwner)
                ActiveWorkoutRuntimeResumeResult.RestoredRest
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return ActiveWorkoutRuntimeResumeResult.RetryableFailure
        }

        if (publicationResult is ActiveWorkoutRuntimeResumeResult.RestoredRest) {
            restoredTimerPublication?.jobsToCancel?.forEach { it.cancel() }
            restoredTimerPublication?.jobToStart?.let(::startRestoredRestTimerIfOwned)
            restoredOwner?.takeIf { it.guardOwner.seed.requiresMachine }
                ?.guardOwner
                ?.let(::launchRestoredMachineTeardownReset)
        }
        return publicationResult
    }

    private suspend fun resumeRunStart(
        handle: RoutineResumeHandle.Persisted,
        pending: PendingRuntimeResume,
        loaded: ActiveWorkoutRuntimeLoadResult.Started,
    ): ActiveWorkoutRuntimeResumeResult {
        val start = loaded.document
        if (loaded.rowRevision != handle.rowRevision) return ActiveWorkoutRuntimeResumeResult.Superseded
        if (start.profileId != handle.selectedProfileId || start.routineId != handle.selectedRoutine.id ||
            start.routineSessionId != handle.lookupKey.routineSessionId || handle.manualRecoveryCoordinates == null
        ) return deleteInvalidDiscoveredRuntime(handle, pending)
        val flow = flowDelegate ?: return ActiveWorkoutRuntimeResumeResult.RetryableFailure
        return try {
            val preparation = flow.prepareRoutineForRecovery(
                routine = handle.selectedRoutine,
                exerciseIndex = start.sourceExerciseIndex,
                setIndex = start.sourceSetIndex,
                launchOrigin = handle.launchOrigin,
                cycleId = start.cycleId,
                cycleDayNumber = start.cycleDayNumber,
                publicationStillCurrent = { runtimeResumeAuthorityIsCurrent(handle, pending) },
                publishWeightFailure = { failure -> publishRecoveryWeightFailure(handle, pending, failure) },
            )
            currentCoroutineContext().ensureActive()
            if (!runtimeResumeAuthorityIsCurrent(handle, pending)) return ActiveWorkoutRuntimeResumeResult.Superseded
            if (preparation == null || preparation.sourceExercise.id != start.routineExerciseId ||
                (start.selection?.reps == 0 && !preparation.sourceExercise.isAmrapSet(start.sourceSetIndex) && preparation.sourceExercise.duration == null)) {
                return deleteInvalidDiscoveredRuntime(handle, pending)
            }
            restTransitionMutex.withLock {
                val current = activeWorkoutRuntimeRepository.load(start.profileId, start.routineSessionId)
                currentCoroutineContext().ensureActive()
                if (current != loaded || !runtimeResumeAuthorityIsCurrent(handle, pending)) {
                    return@withLock ActiveWorkoutRuntimeResumeResult.Superseded
                }
                val published = flow.publishRecoveredRunStart(preparation.copy(startSelection = start.selection)) { publish ->
                    val claim = executionGuard.beginRecoveryPublication(null, handle.managerGeneration.recoveryPublicationEpoch, false)
                        ?: return@publishRecoveredRunStart false
                    executionGuard.commitRecoveryPublication(claim, {
                        routineResumeHandleIsCurrent(handle) && coordinator.partnerPolicy == null &&
                            captureExternalCommandInputStamp() == pending.externalCommandInputStamp
                    }) {
                        publish()
                        coordinator.currentRoutineId = start.routineId
                        coordinator.currentRoutineName = preparation.resolvedRoutine.name
                        coordinator.currentRoutineSessionId = start.routineSessionId
                        routineEffortRun.restore(start.profileId, start.routineSessionId, start.routineEffortMode)
                        activeRunStart.value = RunStartCheckpoint(start, loaded.rowRevision)
                        executionGuard.supersedeRecoveryPublication()
                    }
                }
                if (published) ActiveWorkoutRuntimeResumeResult.RestoredSetReady else ActiveWorkoutRuntimeResumeResult.Superseded
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            ActiveWorkoutRuntimeResumeResult.RetryableFailure
        }
    }

    private fun routineResumeHandleProfileIsCurrent(handle: RoutineResumeHandle.Persisted): Boolean {
        val profile = userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready
            ?: return false
        return handle.selectedProfileId == profile.profile.id &&
            handle.lookupKey.profileId == profile.profile.id &&
            handle.selectedRoutine.profileId == profile.profile.id
    }

    private fun routineResumeHandleIsCurrent(handle: RoutineResumeHandle.Persisted): Boolean = routineResumeHandleProfileIsCurrent(handle) &&
        captureRoutineResumeGeneration() == handle.managerGeneration

    private suspend fun runtimeResumeAttemptIsCurrent(pending: PendingRuntimeResume): Boolean = runtimeResumeMutex.withLock { pendingRuntimeResume === pending }

    private suspend fun runtimeResumeAuthorityIsCurrent(
        handle: RoutineResumeHandle.Persisted,
        pending: PendingRuntimeResume,
    ): Boolean = routineResumeHandleIsCurrent(handle) &&
        runtimeResumeAttemptIsCurrent(pending) &&
        captureExternalCommandInputStamp() == pending.externalCommandInputStamp

    private suspend fun publishRecoveryWeightFailure(
        handle: RoutineResumeHandle.Persisted,
        pending: PendingRuntimeResume,
        failure: RoutineWeightFailure?,
    ): Boolean = runtimeResumeMutex.withLock {
        if (pendingRuntimeResume !== pending) return@withLock false
        executionGuard.captureConfigurationInputs {
            if (!routineResumeHandleIsCurrent(handle) ||
                captureExternalCommandInputStamp() != pending.externalCommandInputStamp
            ) false else {
                coordinator._routineWeightFailure.value = failure
                true
            }
        }.value
    }

    private fun pendingColdRuntimeCleanupTarget(
        handle: RoutineResumeHandle.Persisted,
    ): RuntimeCleanupTarget? = pendingRuntimeCleanupRef.value.firstOrNull { target ->
        target.lookupKey == handle.lookupKey &&
            target.initialRowRevision == handle.rowRevision &&
            (target.source as? RuntimeCleanupSource.ColdHandle)?.rowRevision == handle.rowRevision
    }

    private fun pendingTrackedRuntimeCleanupTarget(
        handle: RoutineResumeHandle.Persisted,
        document: ActiveWorkoutRuntimeDocument,
    ): RuntimeCleanupTarget? = pendingRuntimeCleanupRef.value.firstOrNull { target ->
        target.source !is RuntimeCleanupSource.ColdHandle &&
            target.lookupKey == handle.lookupKey &&
            target.expectedDocument == document
    }

    internal suspend fun discardRoutineResume(
        handle: RoutineResumeHandle.Persisted,
    ): RoutineResumeDiscardResult {
        val existingTarget = pendingColdRuntimeCleanupTarget(handle)
        if (existingTarget != null) {
            if (!routineResumeHandleProfileIsCurrent(handle)) return RoutineResumeDiscardResult.Superseded
            return when (clearActiveWorkoutRuntime(existingTarget)) {
                RuntimeCleanupResult.CLEARED, RuntimeCleanupResult.DELETED_EXACT -> RoutineResumeDiscardResult.Discarded
                RuntimeCleanupResult.RETRYABLE_FAILURE -> RoutineResumeDiscardResult.RetryableFailure
                RuntimeCleanupResult.SUPERSEDED -> RoutineResumeDiscardResult.Superseded
            }
        }
        if (!routineResumeHandleIsCurrent(handle)) return RoutineResumeDiscardResult.Superseded
        val loaded = try {
            activeWorkoutRuntimeRepository.load(
                profileId = handle.lookupKey.profileId,
                routineSessionId = handle.lookupKey.routineSessionId,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return RoutineResumeDiscardResult.RetryableFailure
        }
        currentCoroutineContext().ensureActive()
        if (!routineResumeHandleIsCurrent(handle)) return RoutineResumeDiscardResult.Superseded
        when (loaded) {
            ActiveWorkoutRuntimeLoadResult.Missing -> return RoutineResumeDiscardResult.Missing
            is ActiveWorkoutRuntimeLoadResult.Started ->
                if (loaded.rowRevision != handle.rowRevision) return RoutineResumeDiscardResult.Superseded

            is ActiveWorkoutRuntimeLoadResult.Loaded ->
                if (loaded.rowRevision != handle.rowRevision) return RoutineResumeDiscardResult.Superseded

            is ActiveWorkoutRuntimeLoadResult.Rejected ->
                if (loaded.rowRevision != handle.rowRevision) return RoutineResumeDiscardResult.Superseded
        }
        if (loaded is ActiveWorkoutRuntimeLoadResult.Loaded) {
            pendingTrackedRuntimeCleanupTarget(handle, loaded.document)?.let { target ->
                return when (clearActiveWorkoutRuntime(target)) {
                    RuntimeCleanupResult.CLEARED, RuntimeCleanupResult.DELETED_EXACT -> RoutineResumeDiscardResult.Discarded
                    RuntimeCleanupResult.RETRYABLE_FAILURE -> RoutineResumeDiscardResult.RetryableFailure
                    RuntimeCleanupResult.SUPERSEDED -> RoutineResumeDiscardResult.Superseded
                }
            }
        }
        val candidate = captureColdRuntimeCleanupTarget(
            handle = handle,
            loadResult = loaded,
            reason = RuntimeCleanupReason.DISCARD_RECOVERY,
        )
        val installed = installRuntimeCleanupIntent(candidate)
            ?: pendingRuntimeCleanupRef.value.firstOrNull { target ->
                sameRuntimeCleanupTargetIdentity(target, candidate)
            }
            ?: return RoutineResumeDiscardResult.Superseded
        val supersededPending = runtimeResumeMutex.withLock {
            pendingRuntimeResume.also { pendingRuntimeResume = null }
        }
        supersededPending?.result?.complete(ActiveWorkoutRuntimeResumeResult.Superseded)
        executionGuard.supersedeRecoveryPublication()
        executionGuard.supersedeQueuedSuccessors()
        supersedePendingResetStart()
        return when (clearActiveWorkoutRuntime(installed)) {
            RuntimeCleanupResult.CLEARED, RuntimeCleanupResult.DELETED_EXACT -> RoutineResumeDiscardResult.Discarded
            RuntimeCleanupResult.RETRYABLE_FAILURE -> RoutineResumeDiscardResult.RetryableFailure
            RuntimeCleanupResult.SUPERSEDED -> RoutineResumeDiscardResult.Superseded
        }
    }

    private suspend fun deleteInvalidDiscoveredRuntime(
        handle: RoutineResumeHandle.Persisted,
        pending: PendingRuntimeResume,
        planlessSource: ActiveWorkoutRuntimeDocument? = null,
    ): ActiveWorkoutRuntimeResumeResult = try {
        if (!runtimeResumeAuthorityIsCurrent(handle, pending)) {
            return ActiveWorkoutRuntimeResumeResult.Superseded
        }
        val existingTarget = pendingColdRuntimeCleanupTarget(handle)
        if (existingTarget?.reason == RuntimeCleanupReason.DISCARD_RECOVERY) {
            return ActiveWorkoutRuntimeResumeResult.RetryableFailure
        }
        val verifiedSource = planlessSource?.takeIf { source ->
            handle.manualRecoveryCoordinates == RestTransitionPlan.Coordinates(source.sourceExerciseIndex, source.sourceSetIndex) &&
                workoutRepository.hasManualResumeSource(
                    profileId = source.profileId,
                    routineId = source.routineId,
                    stableSessionId = source.sourceStableSessionId,
                    key = source.logicalSetKey,
                    attemptNumber = source.sourceAttemptNumber,
                )
        }
        currentCoroutineContext().ensureActive()
        if (!runtimeResumeAuthorityIsCurrent(handle, pending)) return ActiveWorkoutRuntimeResumeResult.Superseded
        val target = existingTarget ?: run {
            val current = activeWorkoutRuntimeRepository.load(
                profileId = handle.lookupKey.profileId,
                routineSessionId = handle.lookupKey.routineSessionId,
            )
            currentCoroutineContext().ensureActive()
            if (!runtimeResumeAuthorityIsCurrent(handle, pending)) {
                return ActiveWorkoutRuntimeResumeResult.Superseded
            }
            val currentRevision = when (current) {
                is ActiveWorkoutRuntimeLoadResult.Started -> current.rowRevision
                ActiveWorkoutRuntimeLoadResult.Missing -> return ActiveWorkoutRuntimeResumeResult.Missing
                is ActiveWorkoutRuntimeLoadResult.Loaded -> current.rowRevision
                is ActiveWorkoutRuntimeLoadResult.Rejected -> current.rowRevision
            }
            if (currentRevision != handle.rowRevision) {
                return ActiveWorkoutRuntimeResumeResult.Superseded
            }
            val candidate = captureColdRuntimeCleanupTarget(
                handle = handle,
                loadResult = current,
                reason = RuntimeCleanupReason.INVALID_DOCUMENT,
            )
            installRuntimeCleanupIntent(candidate)
                ?: pendingRuntimeCleanupRef.value.firstOrNull { cleanupTarget ->
                    sameRuntimeCleanupTargetIdentity(cleanupTarget, candidate)
                }
                ?: return ActiveWorkoutRuntimeResumeResult.Superseded
        }
        when (clearActiveWorkoutRuntime(target)) {
            RuntimeCleanupResult.CLEARED -> ActiveWorkoutRuntimeResumeResult.Missing
            RuntimeCleanupResult.DELETED_EXACT -> {
                if (!runtimeResumeAuthorityIsCurrent(handle, pending)) return ActiveWorkoutRuntimeResumeResult.Superseded
                handle.manualRecoveryCoordinates?.let { coordinates ->
                    ActiveWorkoutRuntimeResumeResult.ManualSetReady(
                        exerciseIndex = coordinates.exerciseIndex,
                        setIndex = coordinates.setIndex,
                        continuation = verifiedSource?.let { source ->
                            ManualResumeContinuation(
                                source.profileId, source.routineId, source.routineSessionId,
                            )
                        },
                    )
                } ?: ActiveWorkoutRuntimeResumeResult.FreshStart
            }

            RuntimeCleanupResult.RETRYABLE_FAILURE -> ActiveWorkoutRuntimeResumeResult.RetryableFailure

            RuntimeCleanupResult.SUPERSEDED -> ActiveWorkoutRuntimeResumeResult.Superseded
        }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        ActiveWorkoutRuntimeResumeResult.RetryableFailure
    }

    private fun validateRuntimeSourceAndOptionalPlan(
        document: ActiveWorkoutRuntimeDocument,
        preparation: RoutineRecoveryPreparation,
        source: RestoredRetrySourceContext,
        plannedSets: List<com.devil.phoenixproject.domain.model.PlannedSet>,
    ): Boolean {
        val coordinatePlans = plannedSets.filter { it.setNumber == document.sourceSetIndex }
        if (coordinatePlans.size > 1) return false
        val plannedSet = coordinatePlans.singleOrNull()
        val plannedSetMatches = if (document.plannedSetId == null) {
            plannedSet == null &&
                document.logicalSetKey.setKind == preparation.semanticSetType &&
                source.targetReps == preparation.targetReps &&
                source.isAmrap == (preparation.semanticSetType == SetType.AMRAP)
        } else {
            plannedSet?.id == document.plannedSetId &&
                plannedSet.routineExerciseId == document.routineExerciseId &&
                plannedSet.setType == document.logicalSetKey.setKind &&
                plannedSetTargetMatchesSourceCommand(plannedSet, source) &&
                source.targetReps == plannedSet.executionTargetReps(source) &&
                source.isAmrap == (plannedSet.setType == SetType.AMRAP) &&
                sameNullableMachineWeight(plannedSet.targetWeightKg, source.programmedBaseWeightPerCableKg)
        }
        if (!plannedSetMatches) {
            return false
        }

        val plan = document.restTransitionPlan ?: return true // Manual grouping only; never hydrate without a plan.
        return planMatchesRestoredDocumentStructure(plan, document, source)
    }

    private fun validateRuntimeEnvelopeBeforePreparation(
        document: ActiveWorkoutRuntimeDocument,
        handle: RoutineResumeHandle.Persisted,
    ): RestoredRetrySourceContext? {
        val source = try {
            document.sourceAuthority.toRestoredRetrySourceContext()
        } catch (_: Exception) {
            return null
        }
        if (handle.lookupKey.profileId != document.profileId ||
            handle.lookupKey.routineSessionId != document.routineSessionId ||
            handle.selectedProfileId != document.profileId ||
            handle.selectedRoutine.id != document.routineId ||
            handle.selectedRoutine.profileId != document.profileId ||
            document.logicalSetKey.routineSessionId != document.routineSessionId ||
            document.logicalSetKey.routineExerciseId != document.routineExerciseId ||
            document.logicalSetKey.setIndex != document.sourceSetIndex ||
            source.routineIdentity != document.sourceAuthority.routineIdentity ||
            source.routineIdentity.profileId != document.profileId ||
            source.routineIdentity.routineId != document.routineId ||
            source.routineIdentity.routineSessionId != document.routineSessionId ||
            source.routineIdentity.routineExerciseId != document.routineExerciseId ||
            source.routineIdentity.logicalSetKey != document.logicalSetKey ||
            source.routineIdentity.plannedSetId != document.plannedSetId ||
            source.routineIdentity.exerciseIndex != document.sourceExerciseIndex ||
            source.routineIdentity.setIndex != document.sourceSetIndex ||
            source.sourceStableSessionId != document.sourceStableSessionId ||
            source.sourceExecutionId != document.sourceExecutionId ||
            source.attemptNumber != document.sourceAttemptNumber ||
            source.plannedSetType != document.logicalSetKey.setKind ||
            document.teardownSeed.sourceExecutionId.toString() != document.sourceExecutionId ||
            document.teardownSeed.sourceStableSessionId != document.sourceStableSessionId ||
            document.teardownSeed.profileId != document.profileId ||
            document.teardownSeed.requiresMachine != source.isCableExercise ||
            source.isCableExercise == source.isBodyweight
        ) {
            return null
        }
        return source
    }

    private fun validateRuntimePreparationStructure(
        document: ActiveWorkoutRuntimeDocument,
        preparation: RoutineRecoveryPreparation,
    ): Boolean {
        val routine = preparation.resolvedRoutine
        val exercise = preparation.sourceExercise
        if (routine.id != document.routineId ||
            routine.profileId != document.profileId ||
            preparation.sourceExerciseIndex != document.sourceExerciseIndex ||
            preparation.sourceSetIndex != document.sourceSetIndex ||
            routine.exercises.getOrNull(document.sourceExerciseIndex) !== exercise ||
            exercise.id != document.routineExerciseId ||
            document.sourceSetIndex !in exercise.setReps.indices
        ) {
            return false
        }

        if (document.exerciseLoadOverlays.groupingBy { it.routineExerciseId }.eachCount().values.any { it != 1 } ||
            document.attemptStates.groupingBy { it.logicalSetKey }.eachCount().values.any { it != 1 } ||
            document.exerciseLoadOverlays.any { overlay -> routine.exercises.count { it.id == overlay.routineExerciseId } != 1 } ||
            document.attemptStates.any { state ->
                val stateExercise = routine.exercises.singleOrNull {
                    it.id == state.logicalSetKey.routineExerciseId
                }
                state.logicalSetKey.routineSessionId != document.routineSessionId ||
                    stateExercise == null ||
                    state.logicalSetKey.setIndex !in stateExercise.setReps.indices ||
                    (
                        state.logicalSetKey != document.logicalSetKey &&
                            semanticSetType(stateExercise, state.logicalSetKey.setIndex) != state.logicalSetKey.setKind
                        )
            }
        ) {
            return false
        }
        return true
    }

    private fun validateRuntimeCurrentAuthority(
        document: ActiveWorkoutRuntimeDocument,
        preparation: RoutineRecoveryPreparation,
        source: RestoredRetrySourceContext,
    ): Boolean {
        val exercise = preparation.sourceExercise
        return source.isCableExercise != source.isBodyweight &&
            source.programMode == exercise.programMode &&
            sameMachineWeight(source.programmedBaseWeightPerCableKg, preparation.programmedBaseWeightPerCableKg) &&
            !source.isWarmup &&
            !source.isJustLift &&
            source.isEcho == (exercise.programMode == ProgramMode.Echo) &&
            source.isTimed == (exercise.executionTimedDurationSeconds != null) &&
            source.isBodyweight == exercise.exercise.isBodyweight &&
            source.isCableExercise == !exercise.exercise.isBodyweight &&
            source.physicalCableCount == exercise.exercise.preferredCableCount &&
            sourceCommandMatchesPreparation(source, preparation) &&
            document.restTransitionPlan != null
    }

    private fun plannedSetTargetMatchesSourceCommand(
        plannedSet: com.devil.phoenixproject.domain.model.PlannedSet,
        source: RestoredRetrySourceContext,
    ): Boolean = when (plannedSet.setType) {
        SetType.AMRAP -> plannedSet.targetReps == null
        else -> plannedSet.targetReps == source.commandTemplate.reps
    }

    private fun com.devil.phoenixproject.domain.model.PlannedSet.executionTargetReps(
        source: RestoredRetrySourceContext,
    ): Int? = targetReps.takeUnless {
        setType == SetType.AMRAP || source.isTimed || source.isBodyweight
    }

    private fun sourceCommandMatchesPreparation(
        source: RestoredRetrySourceContext,
        preparation: RoutineRecoveryPreparation,
    ): Boolean {
        val exercise = preparation.sourceExercise
        val template = source.commandTemplate
        val expectedAmrap = preparation.semanticSetType == SetType.AMRAP
        val expectedReps = exercise.setReps.getOrNull(preparation.sourceSetIndex) ?: exercise.reps
        val expectedWarmupReps = if (source.isBodyweight) 0 else Constants.DEFAULT_WARMUP_REPS
        return template.programMode == exercise.programMode &&
            template.reps == expectedReps &&
            template.echoLevel == exercise.getEchoLevelForSet(preparation.sourceSetIndex) &&
            template.eccentricLoad == exercise.eccentricLoad &&
            sameMachineWeight(template.progressionRegressionKg, exercise.progressionKg) &&
            template.selectedExerciseId == exercise.exercise.id &&
            template.stopAtTop == exercise.stopAtTop &&
            template.stallDetectionEnabled == exercise.stallDetectionEnabled &&
            template.repCountTiming == exercise.repCountTiming &&
            template.isAMRAP == expectedAmrap &&
            !template.isJustLift &&
            !template.useAutoStart &&
            template.warmupReps == expectedWarmupReps &&
            template.activeRackItemIds == preparation.rackSelection.itemIds &&
            sameMachineWeight(template.externalAddedLoadKg, preparation.rackSelection.adjustment.externalAddedLoadKg) &&
            sameMachineWeight(template.counterweightKg, preparation.rackSelection.adjustment.counterweightKg) &&
            sameMachineWeight(template.weightPerCableKg, source.configuredStartWeightPerCableKg) &&
            sameMachineWeight(source.progressionKg, template.progressionRegressionKg)
    }

    private fun planMatchesRestoredDocument(
        plan: RestTransitionPlan,
        document: ActiveWorkoutRuntimeDocument,
        source: RestoredRetrySourceContext,
        preparation: RoutineRecoveryPreparation,
    ): Boolean {
        if (!planMatchesRestoredDocumentStructure(plan, document, source)) {
            return false
        }
        return when (plan) {
            is RestTransitionPlan.NormalAdvance,
            is RestTransitionPlan.Declined,
            -> true

            is RestTransitionPlan.UnresolvedDropOffer ->
                unresolvedPlanMatchesCurrentEligibilityPolicy(plan, document, source, preparation)

            is RestTransitionPlan.AcceptedRetry -> retryCandidateMatchesCurrentPolicy(
                exercise = preparation.sourceExercise,
                percentage = plan.percentage,
                sourceConfiguredStartWeightPerCableKg = source.configuredStartWeightPerCableKg,
                programmedBaseWeightPerCableKg = source.programmedBaseWeightPerCableKg,
                sourceCommandTemplate = source.commandTemplate,
                expectedWeightPerCableKg = plan.resolvedWeightPerCableKg,
                expectedMultiplier = plan.resultingExerciseMultiplier,
            )
        }
    }

    private fun planMatchesRestoredDocumentStructure(
        plan: RestTransitionPlan,
        document: ActiveWorkoutRuntimeDocument,
        source: RestoredRetrySourceContext,
    ): Boolean {
        if (plan.sourceExecutionId != document.sourceExecutionId ||
            plan.logicalSetKey != document.logicalSetKey ||
            plan.actionIdentity().plannedSetId != document.plannedSetId
        ) {
            return false
        }
        val coordinates = RestTransitionPlan.Coordinates(document.sourceExerciseIndex, document.sourceSetIndex)
        val sourceState = document.attemptStates.singleOrNull { it.logicalSetKey == document.logicalSetKey }
            ?: return false
        return when (plan) {
            is RestTransitionPlan.NormalAdvance ->
                plan.sourceCoordinates == coordinates &&
                    plan.restDurationSeconds == document.originalRestDurationSeconds &&
                    sourceState.nextAttemptNumber == source.attemptNumber + 1 &&
                    sourceState.acceptedDropCount == source.acceptedDropCount

            is RestTransitionPlan.UnresolvedDropOffer ->
                plan.normalAdvance.sourceCoordinates == coordinates &&
                    plan.normalAdvance.restDurationSeconds == document.originalRestDurationSeconds &&
                    sourceState.nextAttemptNumber == source.attemptNumber + 1 &&
                    sourceState.acceptedDropCount == source.acceptedDropCount

            is RestTransitionPlan.Declined ->
                source.reason == SetEndReason.STALL_FAILURE &&
                    plan.normalAdvance.sourceCoordinates == coordinates &&
                    plan.normalAdvance.restDurationSeconds == document.originalRestDurationSeconds &&
                    sourceState.nextAttemptNumber == source.attemptNumber + 1 &&
                    sourceState.acceptedDropCount == source.acceptedDropCount

            is RestTransitionPlan.AcceptedRetry -> {
                val sourceOverlay = document.exerciseLoadOverlays.singleOrNull {
                    it.routineExerciseId == document.routineExerciseId
                }
                source.reason == SetEndReason.STALL_FAILURE &&
                    plan.sourceCoordinates == coordinates &&
                    plan.nextAttemptNumber == source.attemptNumber + 1 &&
                    sourceState.nextAttemptNumber == plan.nextAttemptNumber + 1 &&
                    sourceState.acceptedDropCount == source.acceptedDropCount + 1 &&
                    sourceState.acceptedDropCount in 1..2 &&
                    sourceOverlay != null &&
                    sameMachineWeight(sourceOverlay.multiplier, plan.resultingExerciseMultiplier)
            }
        }
    }

    private fun unresolvedPlanMatchesCurrentEligibilityPolicy(
        plan: RestTransitionPlan.UnresolvedDropOffer,
        document: ActiveWorkoutRuntimeDocument,
        source: RestoredRetrySourceContext,
        preparation: RoutineRecoveryPreparation,
    ): Boolean = try {
        val completion = SetExecutionCompletion(
            lease = ExecutionLease(
                executionId = document.teardownSeed.sourceExecutionId,
                sessionId = source.sourceStableSessionId,
                profileId = source.profileId,
                requiresMachine = document.teardownSeed.requiresMachine,
                workingRepTarget = if (source.isBodyweight || (source.isTimed && source.isCableExercise)) {
                    0
                } else {
                    source.commandTemplate.reps
                },
                isBodyweight = source.isBodyweight,
                isJustLift = source.isJustLift,
                isAmrap = source.isAmrap,
                isTimedCable = source.isTimed && source.isCableExercise,
            ),
            reason = source.reason,
            routineIdentity = source.routineIdentity,
            attemptNumber = source.attemptNumber,
            acceptedDropCount = source.acceptedDropCount,
            plannedSetType = source.plannedSetType,
            programMode = source.programMode,
            programmedBaseWeightPerCableKg = source.programmedBaseWeightPerCableKg,
            configuredStartWeightPerCableKg = source.configuredStartWeightPerCableKg,
            progressionKg = source.progressionKg,
            actualReps = source.actualReps,
            targetReps = source.targetReps,
            isWarmup = source.isWarmup,
            isEcho = source.isEcho,
            isJustLift = source.isJustLift,
            isBodyweight = source.isBodyweight,
            isTimed = source.isTimed,
            isAmrap = source.isAmrap,
            isCableExercise = source.isCableExercise,
            physicalCableCount = source.physicalCableCount,
            logicalPreRackCommandTemplate = source.commandTemplate,
        )
        val eligibility = dropSetEligibilityPolicy.evaluate(
            DropSetEligibilityRequest(
                offerId = plan.offerId,
                completion = completion,
                configuration = dropSetConfigurationProvider(preparation.sourceExercise),
                expectedLiveIdentity = source.routineIdentity,
                commandTemplate = source.commandTemplate,
            ),
        )
        buildRestTransitionPlan(plan.normalAdvance, eligibility) == plan
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        false
    }

    private suspend fun resolveRestoredRestRackSelection(
        preparation: RoutineRecoveryPreparation,
        publicationStillCurrent: suspend () -> Boolean,
        publishWeightFailure: suspend (RoutineWeightFailure?) -> Boolean,
    ): RoutineRackSelectionSnapshot {
        val nextStep = flowDelegate?.getNextStepForRecovery(
            preparation.resolvedRoutine,
            preparation.sourceExerciseIndex,
            preparation.sourceSetIndex,
        ) ?: return preparation.rackSelection
        val nextExercise = preparation.resolvedRoutine.exercises.getOrNull(nextStep.first)
            ?: return preparation.rackSelection
        if (nextExercise.exercise.isBodyweight) return preparation.rackSelection
        return flowDelegate?.prepareRoutineForRecovery(
            routine = preparation.resolvedRoutine,
            exerciseIndex = nextStep.first,
            setIndex = nextStep.second,
            launchOrigin = preparation.launchOrigin,
            cycleId = preparation.cycleId,
            cycleDayNumber = preparation.cycleDayNumber,
            publicationStillCurrent = publicationStillCurrent,
            publishWeightFailure = publishWeightFailure,
        )?.rackSelection ?: preparation.rackSelection
    }

    private fun publishRestoredRuntime(
        handle: RoutineResumeHandle.Persisted,
        validation: RuntimeHydrationValidation.Valid,
        restRackSelection: RoutineRackSelectionSnapshot,
        guardOwner: RestoredRuntimeOwnerToken,
        externalCommandInputStamp: ExternalCommandInputStamp,
    ): RestoredRestTimerPublication {
        beforeRestoredRuntimeOwnerPublicationForTest?.invoke()
        val document = validation.document
        val preparation = validation.preparation
        val source = validation.sourceContext
        val remainingSeconds = RestDeadlineCalculator.remainingSeconds(document, wallClockMillisProvider())
        val plan = requireNotNull(document.restTransitionPlan)
        val monotonicDeadline = if (!document.isRestPaused && remainingSeconds > 0) {
            saturatingAddMilliseconds(
                baseMs = elapsedRealtimeProvider(),
                durationMs = remainingSeconds.toLong() * 1_000L,
            )
        } else {
            null
        }
        val timerJob = monotonicDeadline?.let {
            createRestoredRestTimerJob(
                guardOwner = guardOwner,
                transitionId = plan.transitionId,
                sourceExecutionId = plan.sourceExecutionId,
            )
        }

        val legacyBodyweightTimerJob = coordinator.bodyweightTimerJob
        coordinator.bodyweightTimerJob = null
        coordinator._skippedExercises.value = emptySet()
        coordinator._completedExercises.value = emptySet()
        coordinator._completedRoutineSetKeys.value = emptySet()
        coordinator._weightAdjustmentRecommendation.value = null
        coordinator._sessionBodyweightState.value = SessionBodyweightState(
            routineHasBodyweight = preparation.resolvedRoutine.exercises.any { it.exercise.isBodyweight },
        )
        coordinator.bodyweightSetsCompletedInRoutine = 0
        coordinator._selectedBodyweightVariants.value = emptyMap()
        coordinator.bodyweightCompletionVariantOverride = null
        coordinator.previousExerciseWasBodyweight = false
        coordinator.routineStartTime = 0L
        coordinator.routineAccumulatedCalories = 0f
        coordinator.currentSessionId = null
        coordinator.workoutStartTime = 0L
        coordinator.warmupCompleteTimeMs = 0L
        coordinator.collectedMetrics.clear()
        coordinator.setRepMetrics.clear()
        coordinator._currentSetRpe.value = null
        coordinator._userAdjustedWeightDuringRest = false
        coordinator.pendingWeightChangeKg = null

        coordinator._loadedRoutine.value = preparation.resolvedRoutine
        coordinator._currentExerciseIndex.value = document.sourceExerciseIndex
        coordinator._currentSetIndex.value = document.sourceSetIndex
        coordinator._currentWarmupSetIndex.value = -1
        coordinator.currentRoutineId = document.routineId
        coordinator.currentRoutineName = preparation.resolvedRoutine.name
        coordinator.currentRoutineSessionId = document.routineSessionId
        coordinator.routineLaunchOrigin = preparation.launchOrigin
        coordinator.activeCycleId = preparation.cycleId
        coordinator.activeCycleDayNumber = preparation.cycleDayNumber
        coordinator._workoutParameters.value = source.commandTemplate
        coordinator.setActiveRackSelection(
            itemIds = restRackSelection.itemIds,
            precomputedAdjustment = restRackSelection.adjustment,
            precomputedItemsJson = restRackSelection.itemsJson,
        )
        coordinator._activeRackBehaviorOverrides.value = restRackSelection.behaviorOverrides
        setActiveRuntimeDocument(document)
        coordinator._restTransitionPlan.value = document.restTransitionPlan
        acceptedRetryPermission = null
        persistedRestTimerOwner = null
        val legacyTimerJob = coordinator.restTimerJob
        coordinator.restTimerJob = null
        coordinator.restDeadlineElapsedRealtimeMs = null
        coordinator._isRestPaused.value = document.isRestPaused
        coordinator._restOriginalDuration.value = document.originalRestDurationSeconds
        coordinator._restSecondsRemaining.value = remainingSeconds
        restoredRuntimeOwner = RestoredRuntimeOwner(
            handle = handle,
            document = document,
            documentVersion = activeRuntimeDocumentVersion,
            guardOwner = guardOwner,
            sourceContext = source,
            rackBehaviorOverrides = restRackSelection.behaviorOverrides.toMap(),
            externalCommandInputStamp = externalCommandInputStamp,
        )
        val replacedRestoredTimer = replaceRestoredRestTimerOwner(
            RestoredRestTimerOwner(
                guardOwner = guardOwner,
                document = document,
                documentVersion = activeRuntimeDocumentVersion,
                transitionId = plan.transitionId,
                sourceExecutionId = plan.sourceExecutionId,
                monotonicDeadlineElapsedRealtimeMs = monotonicDeadline,
                job = timerJob,
            ),
        )
        restoredTeardownRetryOwner = guardOwner
        publishHeldDecision(document)
        val upNext = preparation.resolvedRoutine.exercises.lastOrNull()?.takeIf { document.heldPhase() == FinalRestPhase.UP_NEXT }
        coordinator._workoutState.value = WorkoutState.Resting(
            restSecondsRemaining = remainingSeconds,
            nextExerciseName = (upNext ?: preparation.sourceExercise).exercise.displayName,
            isLastExercise = document.heldPhase() == FinalRestPhase.HELD,
            currentSet = if (upNext != null) 0 else document.sourceSetIndex + 1,
            totalSets = (upNext ?: preparation.sourceExercise).setReps.size,
            nextExerciseIndex = if (upNext != null) preparation.resolvedRoutine.exercises.lastIndex else document.sourceExerciseIndex,
        )
        beforeRestoredRoutineFlowPublicationForTest?.invoke()
        coordinator._routineFlowState.value = RoutineFlowState.SetReady(
            exerciseIndex = document.sourceExerciseIndex,
            setIndex = document.sourceSetIndex,
            adjustedWeight = source.commandTemplate.weightPerCableKg,
            adjustedReps = source.commandTemplate.reps,
            adjustedProgressionKg = source.commandTemplate.progressionRegressionKg,
            echoLevel = source.commandTemplate.echoLevel,
            eccentricLoadPercent = source.commandTemplate.eccentricLoad.percentage,
        )
        return RestoredRestTimerPublication(
            jobToStart = timerJob,
            jobsToCancel = listOfNotNull(
                legacyTimerJob,
                legacyBodyweightTimerJob,
                replacedRestoredTimer?.job,
            )
                .distinct(),
        )
    }

    private fun RestoredTeardownSeedSnapshot.toRestoredTeardownSeed() = RestoredTeardownSeed(
        sourceExecutionId = sourceExecutionId,
        sourceStableSessionId = sourceStableSessionId,
        profileId = profileId,
        requiresMachine = requiresMachine,
    )

    private val rackJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val connectionLogRepository = ConnectionLogRepository.instance
    internal val executionGuard = WorkoutExecutionGuard(::logExecutionEvent)
    private var executionContext: WorkoutExecutionContext? = null

    /**
     * Issue #1494: the cycle day the current routine run's saved terminal set credits. Complete
     * Routine skips its own attempt for that run and day, so a run makes one credit attempt.
     */
    private var terminalRoutineCycleCredit: RoutineCycleCreditKey? = null
    private val bodyweightCompletionGate = BodyweightCompletionGate()
    private val biomechanicsContext = atomic<ExecutionBiomechanicsContext?>(null)
    @Volatile
    private var deferringWorkoutCompleteForRepNotification = false
    @Volatile
    private var deferredWorkoutCompleteEvent: Pair<ExecutionLease, RepEvent>? = null
    private val pendingTeardownReadyContinuation = atomic<PendingTeardownReadyContinuation?>(null)
    private val deferredMachineConfigurationTeardown = atomic<DeferredMachineConfigurationTeardown?>(null)
    private val resetMachineTeardownOwnerSequence = atomic(0L)
    private val resetMachineTeardownOwner = atomic<ResetMachineTeardownOwner?>(null)
    private val pendingResetStart = atomic<PendingResetStart?>(null)
    private val exitSnapshotStore = WorkoutExitSnapshotStore()

    // Issue #869: one commit signal per in-flight session save, completed once the set's
    // transaction has settled (committed or failed), so Set Summary can wait for it.
    private val setCommitSignals = atomic<Map<String, CompletableDeferred<Unit>>>(emptyMap())

    // Issue #1428: sessions of partner and guest sets started in this process. Such a set takes
    // the routine owner's next attempt number on its step without writing an owner row there.
    private val nonOwnerAttemptSourceSessionIds = MutableStateFlow<Set<String>>(emptySet())
    private val restTransitionMutex = Mutex()
    private val runCommits = MutableStateFlow<Map<Pair<String, String>, RoutineCommitBarrier>>(emptyMap())
    private val postSaveDrain = MutableStateFlow<Map<Pair<String, String>, CompletableDeferred<Unit>>>(emptyMap())
    private val finishRetries = MutableStateFlow<Map<String, () -> Unit>>(emptyMap())
    private val legacySaveRetries = MutableStateFlow<Map<String, suspend () -> Unit>>(emptyMap())
    // An unknown write is not a refusal: retain the original candidate, including its row ID,
    // and fence timer/control rewrites until exact read-back resolves ownership.
    private var uncertainDecision: Pair<FinalRestDecision, ActiveWorkoutRuntimeDocument>? = null

    private fun commitBarrier(owner: String, run: String): RoutineCommitBarrier {
        val key = owner to run
        while (true) {
            val current = runCommits.value
            current[key]?.let { return it }
            val barrier = RoutineCommitBarrier(owner, run)
            if (runCommits.compareAndSet(current, current + (key to barrier))) return barrier
        }
    }

    private fun ActiveWorkoutRuntimeDocument.heldPhase() = when (extension?.phase) {
        WorkoutExtensionPhase.HELD -> FinalRestPhase.HELD
        WorkoutExtensionPhase.UP_NEXT -> FinalRestPhase.UP_NEXT
        else -> null
    }

    private fun publishHeldDecision(document: ActiveWorkoutRuntimeDocument) {
        val phase = document.heldPhase() ?: return
        coordinator._finalRestDecision.value = FinalRestDecision(document.routineSessionId, requireNotNull(document.extension).generation, phase)
    }

    /** Called only under the transition mutex; presentation alone never grants authority. */
    private fun decisionDocument(expected: FinalRestDecision): ActiveWorkoutRuntimeDocument? {
        val document = activeRuntimeDocument ?: return null
        val plan = coordinator._restTransitionPlan.value ?: return null
        val routine = coordinator._loadedRoutine.value ?: return null
        if (coordinator.finalRestDecision.value != expected || expected.runId != document.routineSessionId ||
            coordinator._workoutState.value !is WorkoutState.Resting || coordinator._routineFlowState.value is RoutineFlowState.Complete ||
            expected.runId in finishRetries.value || coordinator.stopWorkoutInProgress.value || document.heldPhase() == null) return null
        val authorized = executionGuard.currentLease?.let { hasRestTransitionAuthority(document, plan, it) }
            ?: restoredRuntimeOwner?.let { hasRestoredRestTransitionAuthority(it, document, plan) } ?: false
        if (!authorized) return null
        val delegate = flowDelegate ?: return null
        val successor = delegate.getNextStepForRecovery(routine, document.sourceExerciseIndex, document.sourceSetIndex)
        if (expected.phase == FinalRestPhase.UP_NEXT) {
            if (document.heldPhase() != FinalRestPhase.UP_NEXT || successor != (routine.exercises.lastIndex to 0) ||
                routine.exercises.last().id != document.extension?.rows?.lastOrNull()?.id) return null
        } else if (document.heldPhase() != FinalRestPhase.HELD || successor != null || !isTerminalRoutineStep()) return null
        return document
    }

    internal suspend fun beginFinalRestEdit(expected: FinalRestDecision): Boolean = restTransitionMutex.withLock {
        if (uncertainDecision?.first == expected) return@withLock false
        if (expected.phase != FinalRestPhase.HELD || decisionDocument(expected) == null) return@withLock false
        coordinator._finalRestDecision.value = expected.copy(phase = FinalRestPhase.EDITING)
        true
    }

    internal suspend fun cancelFinalRestEdit(expected: FinalRestDecision): Boolean = restTransitionMutex.withLock {
        if (uncertainDecision?.first == expected) return@withLock false
        if (expected.phase != FinalRestPhase.EDITING || decisionDocument(expected) == null) return@withLock false
        coordinator._finalRestDecision.value = expected.copy(generation = expected.generation + 1, phase = FinalRestPhase.HELD)
        true
    }

    /** Keep checkpoint and publication together even if the picker coroutine leaves composition. */
    private suspend fun commitDecision(expected: FinalRestDecision, prior: ActiveWorkoutRuntimeDocument, updated: ActiveWorkoutRuntimeDocument): Boolean {
        val plan = prior.restTransitionPlan ?: return false
        val version = activeRuntimeDocumentVersion
        val restored = restoredRuntimeOwner
        val uncertain = uncertainDecision?.takeIf { it.first == expected }
        if (uncertain != null && uncertain.second != updated) return false
        if (uncertain != null || !replaceRuntimeDocument(updated)) {
            when (runtimeDocumentCommitStatus(updated, prior)) {
                RuntimeDocumentCommitStatus.COMMITTED -> uncertainDecision = null
                RuntimeDocumentCommitStatus.UNCHANGED_PRIOR -> { uncertainDecision = null; return false }
                else -> { uncertainDecision = expected to updated; return false }
            }
        }
        if (decisionDocument(expected) != prior || activeRuntimeDocumentVersion != version) return false
        if (restored != null) {
            if (reconcileRestoredDocumentCommitLocked(restored, prior, version, plan, updated) == null) return false
        } else {
            setActiveRuntimeDocument(updated)
            coordinator._restTransitionPlan.value = updated.restTransitionPlan
        }
        return true
    }

    internal suspend fun confirmFinalRestEdit(expected: FinalRestDecision, exercise: RoutineExercise): Boolean = restTransitionMutex.withLock {
        val document = decisionDocument(expected) ?: return@withLock false
        if (expected.phase != FinalRestPhase.EDITING) return@withLock false
        val routine = coordinator._loadedRoutine.value ?: return@withLock false
        val pending = uncertainDecision?.takeIf { it.first == expected }?.second
        if (pending != null && pending.heldPhase() != FinalRestPhase.UP_NEXT) return@withLock false
        val row = pending?.extension?.rows?.lastOrNull() ?: routine.standaloneExtensionRow(exercise)
        val updated = try {
            pending ?: document.copy(extension = WorkoutExtensionSnapshot(expected.generation + 1, WorkoutExtensionPhase.UP_NEXT, document.extension!!.rows + row))
        } catch (_: IllegalArgumentException) { return@withLock false }
        val index = routine.exercises.size
        val extended = routine.copy(exercises = routine.exercises + row)
        if (flowDelegate?.getNextStepForRecovery(extended, document.sourceExerciseIndex, document.sourceSetIndex) != (index to 0)) return@withLock false
        withContext(NonCancellable) {
            if (!commitDecision(expected, document, updated)) return@withContext false
            val plan = requireNotNull(document.restTransitionPlan)
            cachedTransitionNavigation = CachedTransitionNavigation(plan.transitionId, plan.sourceExecutionId, index to 0, document.cycleId, document.cycleDayNumber)
            coordinator._loadedRoutine.value = extended
            coordinator._userAdjustedWeightDuringRest = false
            persistedRestTimerOwner?.navigationParametersPublished = false
            val rest = coordinator._workoutState.value as WorkoutState.Resting
            coordinator._workoutState.value = rest.copy(nextExerciseIndex = index, nextExerciseName = row.exercise.displayName,
                isLastExercise = false, currentSet = 0, totalSets = row.setReps.size, isSupersetTransition = false, supersetLabel = null)
            publishHeldDecision(updated)
            refreshActivePlanOwnedRestPresentationLocked()
            true
        }
    }

    internal suspend fun consumeFinalRest(expected: FinalRestDecision, end: Boolean): Boolean = restTransitionMutex.withLock {
        val document = decisionDocument(expected) ?: return@withLock false
        if (!end && expected.phase == FinalRestPhase.EDITING) return@withLock false
        val plan = requireNotNull(document.restTransitionPlan)
        val lease = executionGuard.currentLease
        val next = !end && expected.phase == FinalRestPhase.UP_NEXT
        // Continue bypasses the durable write, so it must explicitly respect an
        // ambiguous End. Only retrying that End can reconcile its checkpoint.
        if (next && uncertainDecision?.first == expected) return@withLock false
        val routine = coordinator._loadedRoutine.value ?: return@withLock false
        val cleared = document.copy(restTransitionPlan = null, extension = document.extension?.takeIf { it.rows.isNotEmpty() }?.copy(phase = WorkoutExtensionPhase.IN_PROGRESS))
        withContext(NonCancellable) {
            if (next) {
                // Keep UP_NEXT on disk until the next completed source is checkpointed. A
                // crash before its first set commits must return to manual readiness.
                setActiveRuntimeDocument(cleared)
                coordinator._restTransitionPlan.value = null
            } else if (!commitDecision(expected, document, cleared)) return@withContext false
            coordinator._finalRestDecision.value = null
            coordinator.restTimerJob?.cancel()
            coordinator.restTimerJob = null
            restoredRuntimeOwner?.let { revokeRestoredActionAuthorityLocked(it.guardOwner) }
            if (!next) {
                completeRoutineRun(expectedProfileId = document.profileId, backupTag = "routine-complete-final-rest")
            } else if (lease != null) {
                startNextSetOrExerciseFor(lease, CachedTransitionNavigation(plan.transitionId, plan.sourceExecutionId, routine.exercises.lastIndex to 0, document.cycleId, document.cycleDayNumber), explicitStart = true)
            } else {
                coordinator._workoutState.value = WorkoutState.Idle
                flowDelegate?.enterSetReady(routine.exercises.lastIndex, 0)
            }
            true
        }
    }
    private val runtimeResumeMutex = Mutex()
    private var pendingRuntimeResume: PendingRuntimeResume? = null
    private val pendingRuntimeCleanupRef = atomic<List<RuntimeCleanupTarget>>(emptyList())
    private val stopWorkoutCleanupTargetRef = atomic<RuntimeCleanupTarget?>(null)
    private val runtimeCleanupCandidateRef = atomic<RuntimeCleanupCandidate?>(null)
    private val pendingInitialRuntimeCandidateSequence = atomic(0L)
    private val pendingRuntimeReplaceCandidateRef = atomic<PendingRuntimeReplaceCandidate?>(null)
    private val pendingRuntimeReplaceCandidateSequence = atomic(0L)
    private val restoredRuntimeOwnerRef = atomic<RestoredRuntimeOwner?>(null)
    private var restoredRuntimeOwner: RestoredRuntimeOwner?
        get() = restoredRuntimeOwnerRef.value
        set(value) {
            restoredRuntimeOwnerRef.value = value
        }
    private val restoredTeardownRetryOwnerRef = atomic<RestoredRuntimeOwnerToken?>(null)
    private var restoredTeardownRetryOwner: RestoredRuntimeOwnerToken?
        get() = restoredTeardownRetryOwnerRef.value
        set(value) {
            restoredTeardownRetryOwnerRef.value = value
        }
    internal val routineEffortRun = RoutineEffortRunSnapshot()
    internal fun isRoutineEffortRunCurrent(run: RoutineEffortRun): Boolean =
        coordinator.currentRoutineSessionId == run.run && coordinator._loadedRoutine.value?.profileId == run.owner
    private data class RunStartCheckpoint(val document: RoutineRunStartDocument, val revision: ActiveWorkoutRuntimeRowRevision? = null)
    private val activeRunStart = atomic<RunStartCheckpoint?>(null)
    private val runStartWriteMutex = Mutex()
    private var activeRuntimeDocument: ActiveWorkoutRuntimeDocument? = null
    private var activeRuntimeDocumentVersion: Long = 0L
    private var pendingInitialRestRuntimeDocument: ActiveWorkoutRuntimeDocument? = null
    private data class CachedTransitionNavigation(
        val transitionId: String,
        val sourceExecutionId: String,
        val nextStep: Pair<Int, Int>?,
        val cycleId: String?,
        val cycleDayNumber: Int?,
    )
    private data class PendingTransitionNavigation(
        val transitionId: String,
        val sourceExecutionId: String,
        val result: CompletableDeferred<CachedTransitionNavigation?>,
    )
    private data class TransitionNavigationResolutionContext(
        val routine: Routine,
        val exerciseIndex: Int,
        val setIndex: Int,
        val cycleId: String?,
        val cycleDayNumber: Int?,
    )
    private var cachedTransitionNavigation: CachedTransitionNavigation? = null
    private var pendingTransitionNavigation: PendingTransitionNavigation? = null
    private var persistedRestTimerOwner: PersistedRestTimerOwner? = null
    private val restoredRestTimerOwnerRef = atomic<RestoredRestTimerOwner?>(null)
    private val acceptedRetryPermissionRef = atomic<AcceptedRetryPermission?>(null)
    private var acceptedRetryPermission: AcceptedRetryPermission?
        get() = acceptedRetryPermissionRef.value
        set(value) {
            acceptedRetryPermissionRef.value = value
        }
    private val acceptedRetryStartClaim = atomic<AcceptedRetryStartClaim?>(null)
    private val dropSetCandidateResolver = DropSetCandidateResolver()

    /**
     * Apply a UI rest action only after verifying the current lease, full routine
     * identity, and durable runtime envelope.  Accepted retries deliberately stop
     * here: this task records the decision; a later orchestration task owns retry
     * activation and machine configuration.
     */
    internal fun applyRestTransition(command: RestTransitionCommand) {
        scope.launch {
            applyRestTransitionAwait(command)
        }
    }

    /** Structured command seam for callers that need the reducer/persistence outcome. */
    internal suspend fun applyRestTransitionAwait(command: RestTransitionCommand): RestTransitionReduction = applyRestTransitionAwait(command, timerAuthority = null).reduction

    private suspend fun applyRestTransitionAwait(
        command: RestTransitionCommand,
        timerAuthority: PersistedRestTimerActionAuthority?,
    ): RestTransitionApplicationResult {
        val recoveryPublicationEpoch = executionGuard.captureRecoveryPublicationEpoch()
        var acceptedRetryToFailClosed: Triple<RestTransitionPlan.AcceptedRetry, Long, RetryFailClosedAuthority>? = null
        var restoredActionApplied = false
        var restoredNormalDispatch: RestoredNormalDispatch? = null
        var restoredAcceptedOwner: RestoredRuntimeOwner? = null
        val reduction = restTransitionMutex.withLock {
            if (activeRuntimeDocument?.heldPhase() != null) return@withLock RestTransitionReduction.NoOp(RestTransitionNoOpReason.AUTHORITY_CHANGED)
            val lease = executionGuard.currentLease
            if (lease == null) {
                if (timerAuthority != null) {
                    return@withLock RestTransitionReduction.NoOp(RestTransitionNoOpReason.AUTHORITY_CHANGED)
                }
                val restored = applyRestoredActionLocked(command)
                restoredActionApplied = restored.reduction is RestTransitionReduction.Changed ||
                    restored.normalDispatch != null ||
                    restored.acceptedOwner != null
                restoredNormalDispatch = restored.normalDispatch
                restoredAcceptedOwner = restored.acceptedOwner
                return@withLock restored.reduction
            }
            val plan = coordinator._restTransitionPlan.value
                ?: return@withLock RestTransitionReduction.NoOp(RestTransitionNoOpReason.NO_CURRENT_PLAN)
            val document = activeRuntimeDocument
                ?: return@withLock RestTransitionReduction.NoOp(RestTransitionNoOpReason.AUTHORITY_CHANGED)
            if (timerAuthority != null &&
                !hasPersistedRestTimerActionAuthorityLocked(timerAuthority, document, plan, lease)
            ) {
                return@withLock RestTransitionReduction.NoOp(RestTransitionNoOpReason.AUTHORITY_CHANGED)
            }
            if (!hasRestTransitionAuthority(document, plan, lease)) {
                if (plan is RestTransitionPlan.AcceptedRetry &&
                    command is RestTransitionCommand.SkipRest &&
                    command.identity == plan.actionIdentity() &&
                    leaseMatchesRetrySource(lease, document) &&
                    !liveRestTransitionIsTerminallySuperseded(document) &&
                    liveRestTransitionProfileIsCurrent(document)
                ) {
                    acceptedRetryToFailClosed = Triple(
                        plan,
                        activeRuntimeDocumentVersion,
                        RetryFailClosedAuthority.Live(lease, recoveryPublicationEpoch),
                    )
                }
                return@withLock RestTransitionReduction.NoOp(RestTransitionNoOpReason.LIVE_IDENTITY_MISMATCH)
            }
            if (command is RestTransitionCommand.Accept &&
                (
                    document.attemptStates.groupingBy { it.logicalSetKey }.eachCount().values.any { it != 1 } ||
                        document.exerciseLoadOverlays.groupingBy { it.routineExerciseId }.eachCount().values.any { it != 1 }
                    )
            ) {
                return@withLock RestTransitionReduction.NoOp(RestTransitionNoOpReason.AUTHORITY_CHANGED)
            }

            val reduced = reduceRestTransition(
                RestTransitionReducerState(
                    plan = plan,
                    currentSourceExecutionId = lease.executionId.toString(),
                    attemptStates = document.attemptStates,
                ),
                command,
            )
            if (reduced is RestTransitionReduction.PendingAcceptedRetry) {
                acceptedRetryPermission = AcceptedRetryPermission(
                    transitionId = plan.transitionId,
                    sourceExecutionId = plan.sourceExecutionId,
                    documentVersion = activeRuntimeDocumentVersion,
                    source = timerAuthority?.let {
                        AcceptedRetryPermissionSource.Timer(
                            ownerJob = it.timerJob,
                            deadlineEpochMs = it.deadlineEpochMs,
                        )
                    } ?: AcceptedRetryPermissionSource.Manual,
                )
                return@withLock reduced
            }
            val changed = reduced as? RestTransitionReduction.Changed ?: return@withLock reduced
            val acceptedOverlay = (changed.plan as? RestTransitionPlan.AcceptedRetry)?.let {
                ExerciseLoadOverlay(
                    routineExerciseId = document.routineExerciseId,
                    multiplier = it.resultingExerciseMultiplier,
                )
            }
            val updatedDocument = document.copy(
                restTransitionPlan = changed.plan,
                attemptStates = canonicalAttemptStates(changed.attemptStates ?: document.attemptStates),
                exerciseLoadOverlays = acceptedOverlay?.let { overlay ->
                    canonicalOverlays(
                        document.exerciseLoadOverlays.filterNot {
                            it.routineExerciseId == overlay.routineExerciseId
                        } + overlay,
                    )
                } ?: canonicalOverlays(document.exerciseLoadOverlays),
            )
            if (!replaceRuntimeDocument(updatedDocument)) {
                return@withLock RestTransitionReduction.NoOp(RestTransitionNoOpReason.PERSISTENCE_FAILURE)
            }
            if (!hasRestTransitionAuthority(updatedDocument, changed.plan, lease)) {
                return@withLock RestTransitionReduction.NoOp(RestTransitionNoOpReason.AUTHORITY_CHANGED)
            }
            setActiveRuntimeDocument(updatedDocument)
            coordinator._restTransitionPlan.value = changed.plan
            acceptedRetryPermission = if (
                changed.plan is RestTransitionPlan.AcceptedRetry &&
                effectiveAutoplay() &&
                !updatedDocument.isRestPaused &&
                RestDeadlineCalculator.remainingSeconds(updatedDocument, wallClockMillisProvider()) <= 0
            ) {
                persistedRestTimerOwner?.takeIf { owner ->
                    owner.transitionId == changed.plan.transitionId &&
                        owner.sourceExecutionId == changed.plan.sourceExecutionId &&
                        owner.job.isActive &&
                        coordinator.restTimerJob === owner.job
                }?.let { owner ->
                    AcceptedRetryPermission(
                        transitionId = changed.plan.transitionId,
                        sourceExecutionId = changed.plan.sourceExecutionId,
                        documentVersion = activeRuntimeDocumentVersion,
                        source = AcceptedRetryPermissionSource.Timer(
                            ownerJob = owner.job,
                            deadlineEpochMs = updatedDocument.restDeadlineEpochMs,
                        ),
                    )
                }
            } else {
                null
            }
            changed
        }
        acceptedRetryToFailClosed?.let { (plan, documentVersion, authority) ->
            failAcceptedRetryClosed(plan, documentVersion, authority)
        }

        if (reduction is RestTransitionReduction.PendingAcceptedRetry) {
            beforeAcceptedRetryGateCaptureForTest?.invoke()
        }
        val acceptedRetryStarted = restoredAcceptedOwner?.let { owner ->
            tryStartCurrentAcceptedRetryRestored(owner.guardOwner)
        } ?: if (restoredActionApplied) {
            false
        } else {
            when (reduction) {
                is RestTransitionReduction.PendingAcceptedRetry,
                is RestTransitionReduction.Changed,
                -> tryStartCurrentAcceptedRetryLive()

                else -> false
            }
        }

        val restoredNormalConsumed = restoredNormalDispatch?.let { dispatch ->
            beforeRestoredNormalDispatchForTest?.invoke()
            dispatchRestoredNormalAdvance(dispatch)
        } ?: false
        val normalTransitionConsumed = when (reduction) {
            // A decline closes only the offer.  The captured normal transition stays
            // in rest until its timer or an identity-bearing Skip Rest dispatches it.
            is RestTransitionReduction.Changed -> {
                if (!restoredActionApplied) {
                    (reduction.plan as? RestTransitionPlan.Declined)?.let { declined ->
                        resolveNavigationOnce(declined.normalAdvance)
                    }
                }
                false
            }

            is RestTransitionReduction.DispatchNormal -> if (restoredNormalDispatch != null) {
                restoredNormalConsumed
            } else if (timerAuthority == null) {
                consumeNormalTransitionAndDispatch(reduction.plan)
                false
            } else {
                consumeNormalTransitionAndDispatchAwait(reduction.plan, timerAuthority)
            }

            is RestTransitionReduction.NoOp -> if (reduction.reason == RestTransitionNoOpReason.PERSISTENCE_FAILURE) {
                coordinator._userFeedbackEvents.emit("Unable to update rest transition. Please try again.")
                false
            } else {
                false
            }

            is RestTransitionReduction.PendingAcceptedRetry -> acceptedRetryStarted
        }
        return RestTransitionApplicationResult(
            reduction = reduction,
            normalTransitionConsumed = normalTransitionConsumed,
        )
    }

    private suspend fun applyRestoredActionLocked(
        command: RestTransitionCommand,
    ): RestoredActionApplication {
        val owner = restoredRuntimeOwner
            ?: return RestoredActionApplication(RestTransitionReduction.NoOp(RestTransitionNoOpReason.AUTHORITY_CHANGED))
        val document = activeRuntimeDocument
            ?: return RestoredActionApplication(
                RestTransitionReduction.NoOp(RestTransitionNoOpReason.AUTHORITY_CHANGED),
            ).also {
                revokeRestoredActionAuthorityLocked(owner.guardOwner)
            }
        val plan = coordinator._restTransitionPlan.value
            ?: return RestoredActionApplication(RestTransitionReduction.NoOp(RestTransitionNoOpReason.NO_CURRENT_PLAN))
        if (!hasRestoredRestTransitionAuthority(owner, document, plan)) {
            afterRestoredActionProfileAuthorityFailureForTest?.invoke()
            val retainAuthority = hasRestoredRestTransitionAuthorityIgnoringReadyProfile(owner, document, plan) &&
                restoredOwnerContextCanBeRetainedAfterAuthorityFailure(owner, document)
            if (!retainAuthority) {
                revokeRestoredActionAuthorityLocked(owner.guardOwner)
            }
            return RestoredActionApplication(RestTransitionReduction.NoOp(RestTransitionNoOpReason.AUTHORITY_CHANGED))
        }
        if (command is RestTransitionCommand.Accept &&
            (
                document.attemptStates.groupingBy { it.logicalSetKey }.eachCount().values.any { it != 1 } ||
                    document.exerciseLoadOverlays.groupingBy { it.routineExerciseId }.eachCount().values.any { it != 1 }
                )
        ) {
            return RestoredActionApplication(RestTransitionReduction.NoOp(RestTransitionNoOpReason.AUTHORITY_CHANGED))
        }

        val reduced = reduceRestTransition(
            RestTransitionReducerState(
                plan = plan,
                currentSourceExecutionId = document.sourceExecutionId,
                attemptStates = document.attemptStates,
            ),
            command,
        )
        if (reduced is RestTransitionReduction.PendingAcceptedRetry) {
            acceptedRetryPermission = AcceptedRetryPermission(
                transitionId = plan.transitionId,
                sourceExecutionId = plan.sourceExecutionId,
                documentVersion = activeRuntimeDocumentVersion,
                source = AcceptedRetryPermissionSource.Restored(owner.guardOwner),
            )
            return RestoredActionApplication(
                reduction = reduced,
                acceptedOwner = owner,
            )
        }
        if (reduced is RestTransitionReduction.DispatchNormal) {
            val routine = coordinator._loadedRoutine.value
                ?: return RestoredActionApplication(
                    RestTransitionReduction.NoOp(RestTransitionNoOpReason.AUTHORITY_CHANGED),
                ).also {
                    revokeRestoredActionAuthorityLocked(owner.guardOwner)
                }
            val clearedDocument = document.copy(restTransitionPlan = null)
            val priorDocumentVersion = activeRuntimeDocumentVersion
            try {
                if (!replaceRuntimeDocument(clearedDocument)) {
                    return RestoredActionApplication(RestTransitionReduction.NoOp(RestTransitionNoOpReason.PERSISTENCE_FAILURE))
                }
            } catch (error: CancellationException) {
                when (runtimeDocumentCommitStatus(clearedDocument, document)) {
                    RuntimeDocumentCommitStatus.COMMITTED -> try {
                        withContext(NonCancellable) {
                            val reconciledOwner = reconcileRestoredDocumentCommitLocked(
                                owner = owner,
                                priorDocument = document,
                                priorDocumentVersion = priorDocumentVersion,
                                priorPlan = plan,
                                committedDocument = clearedDocument,
                            )
                            if (reconciledOwner != null) {
                                dispatchRestoredNormalAdvanceLocked(
                                    RestoredNormalDispatch(
                                        owner = reconciledOwner,
                                        plan = reduced.plan,
                                        routine = routine,
                                        exerciseIndex = document.sourceExerciseIndex,
                                        setIndex = document.sourceSetIndex,
                                    ),
                                )
                            }
                        }
                    } catch (_: Throwable) {
                        retireRestoredActionAuthorityPreservingCancellation(owner.guardOwner)
                    }

                    RuntimeDocumentCommitStatus.UNCHANGED_PRIOR -> Unit

                    RuntimeDocumentCommitStatus.DIVERGED,
                    RuntimeDocumentCommitStatus.UNKNOWN,
                    ->
                        retireRestoredActionAuthorityPreservingCancellation(owner.guardOwner)
                }
                throw error
            }
            val updatedOwner = reconcileRestoredDocumentCommitLocked(
                owner = owner,
                priorDocument = document,
                priorDocumentVersion = priorDocumentVersion,
                priorPlan = plan,
                committedDocument = clearedDocument,
            ) ?: return RestoredActionApplication(
                RestTransitionReduction.NoOp(RestTransitionNoOpReason.AUTHORITY_CHANGED),
            )
            return RestoredActionApplication(
                reduction = reduced,
                normalDispatch = RestoredNormalDispatch(
                    owner = updatedOwner,
                    plan = reduced.plan,
                    routine = routine,
                    exerciseIndex = document.sourceExerciseIndex,
                    setIndex = document.sourceSetIndex,
                ),
            )
        }
        val changed = reduced as? RestTransitionReduction.Changed
            ?: return RestoredActionApplication(reduced)
        val acceptedOverlay = (changed.plan as? RestTransitionPlan.AcceptedRetry)?.let {
            ExerciseLoadOverlay(
                routineExerciseId = document.routineExerciseId,
                multiplier = it.resultingExerciseMultiplier,
            )
        }
        val updatedDocument = document.copy(
            restTransitionPlan = changed.plan,
            attemptStates = canonicalAttemptStates(changed.attemptStates ?: document.attemptStates),
            exerciseLoadOverlays = acceptedOverlay?.let { overlay ->
                canonicalOverlays(
                    document.exerciseLoadOverlays.filterNot {
                        it.routineExerciseId == overlay.routineExerciseId
                    } + overlay,
                )
            } ?: canonicalOverlays(document.exerciseLoadOverlays),
        )
        val priorDocumentVersion = activeRuntimeDocumentVersion
        try {
            if (!replaceRuntimeDocument(updatedDocument)) {
                return RestoredActionApplication(RestTransitionReduction.NoOp(RestTransitionNoOpReason.PERSISTENCE_FAILURE))
            }
        } catch (error: CancellationException) {
            when (runtimeDocumentCommitStatus(updatedDocument, document)) {
                RuntimeDocumentCommitStatus.COMMITTED -> try {
                    withContext(NonCancellable) {
                        reconcileRestoredDocumentCommitLocked(
                            owner = owner,
                            priorDocument = document,
                            priorDocumentVersion = priorDocumentVersion,
                            priorPlan = plan,
                            committedDocument = updatedDocument,
                        )
                    }
                } catch (_: Throwable) {
                    retireRestoredActionAuthorityPreservingCancellation(owner.guardOwner)
                }

                RuntimeDocumentCommitStatus.UNCHANGED_PRIOR -> Unit

                RuntimeDocumentCommitStatus.DIVERGED,
                RuntimeDocumentCommitStatus.UNKNOWN,
                ->
                    retireRestoredActionAuthorityPreservingCancellation(owner.guardOwner)
            }
            throw error
        }
        val updatedOwner = reconcileRestoredDocumentCommitLocked(
            owner = owner,
            priorDocument = document,
            priorDocumentVersion = priorDocumentVersion,
            priorPlan = plan,
            committedDocument = updatedDocument,
        ) ?: return RestoredActionApplication(
            RestTransitionReduction.NoOp(RestTransitionNoOpReason.AUTHORITY_CHANGED),
        )
        if (!hasRestoredRestTransitionAuthority(updatedOwner, updatedDocument, changed.plan)) {
            revokeRestoredActionAuthorityLocked(updatedOwner.guardOwner)
            return RestoredActionApplication(RestTransitionReduction.NoOp(RestTransitionNoOpReason.AUTHORITY_CHANGED))
        }
        return RestoredActionApplication(changed)
    }

    private fun reconcileRestoredDocumentCommitLocked(
        owner: RestoredRuntimeOwner,
        priorDocument: ActiveWorkoutRuntimeDocument,
        priorDocumentVersion: Long,
        priorPlan: RestTransitionPlan,
        committedDocument: ActiveWorkoutRuntimeDocument,
    ): RestoredRuntimeOwner? {
        if (activeRuntimeDocument != priorDocument ||
            activeRuntimeDocumentVersion != priorDocumentVersion ||
            coordinator._restTransitionPlan.value != priorPlan ||
            restoredRuntimeOwner != owner
        ) {
            if (restoredRuntimeOwner == owner) {
                revokeRestoredActionAuthorityLocked(owner.guardOwner)
            }
            return null
        }
        val retainActionOwner = hasRestoredRestTransitionAuthority(owner, priorDocument, priorPlan)
        setActiveRuntimeDocument(committedDocument)
        coordinator._restTransitionPlan.value = committedDocument.restTransitionPlan
        acceptedRetryPermission = null
        persistedRestTimerOwner = null
        coordinator.restTimerJob = null
        val restoredTimerJobToCancel = reconcileRestoredRestTimerDocumentLocked(
            owner = owner.guardOwner,
            priorDocument = priorDocument,
            priorDocumentVersion = priorDocumentVersion,
            committedDocument = committedDocument,
            committedDocumentVersion = activeRuntimeDocumentVersion,
            retainOwner = retainActionOwner,
        )
        val updatedOwner = if (retainActionOwner) {
            owner.copy(
                document = committedDocument,
                documentVersion = activeRuntimeDocumentVersion,
            )
        } else {
            null
        }
        restoredRuntimeOwner = updatedOwner
        if (updatedOwner == null) {
            revokeRestoredActionAuthorityLocked(owner.guardOwner)
        }
        restoredTimerJobToCancel?.cancel()
        return updatedOwner
    }

    private fun revokeRestoredActionAuthorityLocked(owner: RestoredRuntimeOwnerToken) {
        executionGuard.revokeRestoredRuntime(owner)
        clearRestoredRuntimeOwnerIfOwned(owner)
        if (executionGuard.machineTeardownState.value is MachineTeardownState.Ready) {
            clearRestoredTeardownRetryOwnerIfOwned(owner)
        }
        clearRestoredAcceptedRetryPermissionIfOwned(owner)
        detachRestoredRestTimerIfOwned(owner)?.cancel()
    }

    private fun clearRestoredRuntimeOwnerIfOwned(owner: RestoredRuntimeOwnerToken) {
        while (true) {
            val current = restoredRuntimeOwnerRef.value
            if (current?.guardOwner != owner) return
            beforeRestoredOwnerCompareAndClearForTest?.invoke(owner)
            if (restoredRuntimeOwnerRef.compareAndSet(current, null)) return
        }
    }

    private fun clearRestoredAcceptedRetryPermissionIfOwned(owner: RestoredRuntimeOwnerToken) {
        while (true) {
            val current = acceptedRetryPermissionRef.value ?: return
            if ((current.source as? AcceptedRetryPermissionSource.Restored)?.owner != owner) return
            if (acceptedRetryPermissionRef.compareAndSet(current, null)) return
        }
    }

    private fun clearRestoredTeardownRetryOwnerIfOwned(owner: RestoredRuntimeOwnerToken) {
        while (true) {
            val current = restoredTeardownRetryOwnerRef.value ?: return
            if (current != owner) return
            if (restoredTeardownRetryOwnerRef.compareAndSet(current, null)) return
        }
    }

    private fun replaceRestoredRestTimerOwner(
        replacement: RestoredRestTimerOwner,
    ): RestoredRestTimerOwner? {
        while (true) {
            val current = restoredRestTimerOwnerRef.value
            if (restoredRestTimerOwnerRef.compareAndSet(current, replacement)) return current
        }
    }

    private fun detachRestoredRestTimerIfOwned(owner: RestoredRuntimeOwnerToken): Job? {
        while (true) {
            val current = restoredRestTimerOwnerRef.value ?: return null
            if (current.guardOwner != owner) return null
            beforeRestoredRestTimerOwnerCompareAndClearForTest?.invoke(owner)
            if (restoredRestTimerOwnerRef.compareAndSet(current, null)) return current.job
        }
    }

    private fun detachRestoredRestTimerIfExact(owner: RestoredRestTimerOwner): Job? {
        if (restoredRestTimerOwnerRef.value !== owner) return null
        beforeRestoredRestTimerOwnerCompareAndClearForTest?.invoke(owner.guardOwner)
        return if (restoredRestTimerOwnerRef.compareAndSet(owner, null)) owner.job else null
    }

    private fun reconcileRestoredRestTimerDocumentLocked(
        owner: RestoredRuntimeOwnerToken,
        priorDocument: ActiveWorkoutRuntimeDocument,
        priorDocumentVersion: Long,
        committedDocument: ActiveWorkoutRuntimeDocument,
        committedDocumentVersion: Long,
        retainOwner: Boolean,
    ): Job? {
        while (true) {
            val current = restoredRestTimerOwnerRef.value ?: return null
            if (current.guardOwner != owner ||
                current.document != priorDocument ||
                current.documentVersion != priorDocumentVersion
            ) {
                return null
            }
            val committedPlan = committedDocument.restTransitionPlan
            val replacement = committedPlan?.takeIf {
                retainOwner &&
                    it.transitionId == current.transitionId &&
                    it.sourceExecutionId == current.sourceExecutionId
            }?.let {
                current.copy(
                    document = committedDocument,
                    documentVersion = committedDocumentVersion,
                    controlLineage = Any(),
                )
            }
            if (restoredRestTimerOwnerRef.compareAndSet(current, replacement)) {
                return if (replacement == null) current.job else null
            }
        }
    }

    private fun clearRestoredRestTimerIfOwned(
        owner: RestoredRuntimeOwnerToken,
        timerJob: Job,
    ): Boolean {
        while (true) {
            val current = restoredRestTimerOwnerRef.value ?: return false
            if (current.guardOwner != owner || current.job !== timerJob) return false
            if (restoredRestTimerOwnerRef.compareAndSet(current, null)) return true
        }
    }

    private fun startRestoredRestTimerIfOwned(timerJob: Job) {
        val owner = restoredRestTimerOwnerRef.value
        if (owner?.job === timerJob && executionGuard.isRestoredRuntimeCurrent(owner.guardOwner)) {
            timerJob.start()
        } else {
            timerJob.cancel()
        }
    }

    private fun createRestoredRestTimerJob(
        guardOwner: RestoredRuntimeOwnerToken,
        transitionId: String,
        sourceExecutionId: String,
    ): Job {
        lateinit var timerJob: Job
        timerJob = scope.launch(start = CoroutineStart.LAZY) {
            runRestoredRestTimer(
                guardOwner = guardOwner,
                transitionId = transitionId,
                sourceExecutionId = sourceExecutionId,
                timerJob = timerJob,
            )
        }
        return timerJob
    }

    private suspend fun runRestoredRestTimer(
        guardOwner: RestoredRuntimeOwnerToken,
        transitionId: String,
        sourceExecutionId: String,
        timerJob: Job,
    ) {
        try {
            while (true) {
                // delay observes cancellation even if it arrived between ticks, so cleanup runs.
                delay(100L)
                val owner = restoredRestTimerOwnerRef.value?.takeIf { current ->
                    current.guardOwner == guardOwner &&
                        current.transitionId == transitionId &&
                        current.sourceExecutionId == sourceExecutionId &&
                        current.job === timerJob
                } ?: return
                val deadline = owner.monotonicDeadlineElapsedRealtimeMs ?: return
                val remainingSeconds = computeRemainingSeconds(deadline)
                beforeRestoredRestTimerTickPublishForTest?.invoke(owner.guardOwner, remainingSeconds)
                if (!publishRestoredRestTimerTick(owner, remainingSeconds)) {
                    afterRestoredRestTimerProfileAuthorityFailureForTest?.invoke()
                    restTransitionMutex.withLock {
                        if (restoredRestTimerOwnerRef.value === owner &&
                            !restoredTimerPresentationCanBeRetainedAfterAuthorityFailure(owner) &&
                            restoredRestTimerOwnerRef.compareAndSet(owner, null)
                        ) {
                            revokeRestoredActionAuthorityLocked(owner.guardOwner)
                            return
                        }
                    }
                    continue
                }
                if (remainingSeconds <= 0) {
                    afterRestoredRestTimerZeroPublishForTest?.invoke(owner.guardOwner)
                    // Serialize expiry with durable control commits and their guarded publication.
                    // The exact-owner CAS still prevents an old tick detaching a migrated timer.
                    val expired = restTransitionMutex.withLock {
                        !timerJob.isCancelled && restoredRestTimerOwnerRef.compareAndSet(
                            owner,
                            owner.copy(monotonicDeadlineElapsedRealtimeMs = null, job = null),
                        )
                    }
                    if (expired) {
                        return
                    }
                    val migratedOwner = restoredRestTimerOwnerRef.value
                    if (migratedOwner?.guardOwner == guardOwner &&
                        migratedOwner.transitionId == transitionId &&
                        migratedOwner.sourceExecutionId == sourceExecutionId &&
                        migratedOwner.job === timerJob &&
                        migratedOwner.monotonicDeadlineElapsedRealtimeMs != null
                    ) {
                        continue
                    }
                    return
                }
            }
        } catch (error: CancellationException) {
            // Do not remove an owner between a control's final validation and publication CAS.
            withContext(NonCancellable) {
                restTransitionMutex.withLock { clearRestoredRestTimerIfOwned(guardOwner, timerJob) }
            }
            throw error
        }
    }

    private suspend fun publishRestoredRestTimerTick(
        owner: RestoredRestTimerOwner,
        remainingSeconds: Int,
    ): Boolean = restTransitionMutex.withLock {
        executionGuard.commitRestoredTimerPublication(
            owner = owner.guardOwner,
            candidateStillCurrent = {
                restoredRestTimerOwnerRef.value === owner &&
                    restoredTimerPresentationIsCurrent(owner)
            },
        ) {
            coordinator._restSecondsRemaining.value = remainingSeconds
            val resting = coordinator._workoutState.value as WorkoutState.Resting
            coordinator._workoutState.value = resting.copy(restSecondsRemaining = remainingSeconds)
        }
    }

    private fun restoredTimerPresentationIsCurrent(owner: RestoredRestTimerOwner): Boolean {
        val restoredOwner = restoredRuntimeOwner ?: return false
        val document = activeRuntimeDocument ?: return false
        val plan = coordinator._restTransitionPlan.value ?: return false
        return restoredOwner.guardOwner == owner.guardOwner &&
            restoredOwner.document == owner.document &&
            restoredOwner.documentVersion == owner.documentVersion &&
            document == owner.document &&
            activeRuntimeDocumentVersion == owner.documentVersion &&
            plan.transitionId == owner.transitionId &&
            plan.sourceExecutionId == owner.sourceExecutionId &&
            !document.isRestPaused &&
            coordinator._workoutState.value is WorkoutState.Resting &&
            hasRestoredOwnerContextAuthority(restoredOwner, document)
    }

    private fun restoredTimerPresentationCanBeRetainedAfterAuthorityFailure(
        owner: RestoredRestTimerOwner,
    ): Boolean {
        val restoredOwner = restoredRuntimeOwner ?: return false
        val document = activeRuntimeDocument ?: return false
        val plan = coordinator._restTransitionPlan.value ?: return false
        return restoredOwner.guardOwner == owner.guardOwner &&
            restoredOwner.document == owner.document &&
            restoredOwner.documentVersion == owner.documentVersion &&
            document == owner.document &&
            activeRuntimeDocumentVersion == owner.documentVersion &&
            plan.transitionId == owner.transitionId &&
            plan.sourceExecutionId == owner.sourceExecutionId &&
            !document.isRestPaused &&
            coordinator._workoutState.value is WorkoutState.Resting &&
            restoredOwnerContextCanBeRetainedAfterAuthorityFailure(restoredOwner, document)
    }

    private suspend fun dispatchRestoredNormalAdvance(dispatch: RestoredNormalDispatch): Boolean = restTransitionMutex.withLock { dispatchRestoredNormalAdvanceLocked(dispatch) }

    private fun dispatchRestoredNormalAdvanceLocked(dispatch: RestoredNormalDispatch): Boolean {
        val owner = restoredRuntimeOwner ?: return false.also {
            revokeRestoredActionAuthorityLocked(dispatch.owner.guardOwner)
        }
        val document = activeRuntimeDocument ?: return false.also {
            revokeRestoredActionAuthorityLocked(dispatch.owner.guardOwner)
        }
        if (owner != dispatch.owner ||
            document.restTransitionPlan != null ||
            coordinator._restTransitionPlan.value != null ||
            document.sourceExerciseIndex != dispatch.exerciseIndex ||
            document.sourceSetIndex != dispatch.setIndex ||
            !hasRestoredOwnerContextAuthority(owner, document)
        ) {
            revokeRestoredActionAuthorityLocked(dispatch.owner.guardOwner)
            return false
        }

        val nextStep = try {
            flowDelegate?.getNextStep(
                dispatch.routine,
                dispatch.exerciseIndex,
                dispatch.setIndex,
            )
        } catch (error: Throwable) {
            revokeRestoredActionAuthorityLocked(owner.guardOwner)
            throw error
        }
        if (restoredRuntimeOwner != owner ||
            activeRuntimeDocument != document ||
            activeRuntimeDocumentVersion != owner.documentVersion ||
            coordinator._restTransitionPlan.value != null ||
            !hasRestoredOwnerContextAuthority(owner, document)
        ) {
            revokeRestoredActionAuthorityLocked(owner.guardOwner)
            return false
        }
        revokeRestoredActionAuthorityLocked(owner.guardOwner)
        coordinator._isRestPaused.value = false
        coordinator.restTimerJob?.cancel()
        coordinator.restTimerJob = null
        if (nextStep == null) {
            completeRoutineRun(expectedProfileId = document.profileId, backupTag = "routine-complete-restored")
        } else {
            coordinator._workoutState.value = WorkoutState.Idle
            flowDelegate?.enterSetReady(nextStep.first, nextStep.second)
        }
        return true
    }

    private fun hasPersistedRestTimerActionAuthorityLocked(
        authority: PersistedRestTimerActionAuthority,
        document: ActiveWorkoutRuntimeDocument,
        plan: RestTransitionPlan,
        lease: ExecutionLease,
    ): Boolean {
        val owner = persistedRestTimerOwner ?: return false
        if (owner.job !== authority.timerJob ||
            !owner.job.isActive ||
            coordinator.restTimerJob !== authority.timerJob ||
            owner.transitionId != authority.transitionId ||
            owner.sourceExecutionId != authority.sourceExecutionId ||
            activeRuntimeDocumentVersion != authority.documentVersion ||
            plan != authority.plan ||
            document.restDeadlineEpochMs != authority.deadlineEpochMs ||
            document.isRestPaused != authority.isPaused ||
            !hasRestTransitionAuthority(document, plan, lease)
        ) {
            return false
        }
        return !authority.requiresExpiredDeadline ||
            (!document.isRestPaused && RestDeadlineCalculator.remainingSeconds(document, wallClockMillisProvider()) <= 0)
    }

    private fun hasPersistedRestTimerDispatchAuthorityLocked(
        authority: PersistedRestTimerActionAuthority,
        plan: RestTransitionPlan.NormalAdvance,
        clearedDocumentVersion: Long,
    ): Boolean {
        val owner = persistedRestTimerOwner ?: return false
        val lease = executionGuard.currentLease ?: return false
        val document = activeRuntimeDocument ?: return false
        return owner.job === authority.timerJob &&
            owner.job.isActive &&
            coordinator.restTimerJob === authority.timerJob &&
            owner.transitionId == authority.transitionId &&
            owner.sourceExecutionId == authority.sourceExecutionId &&
            plan.transitionId == authority.transitionId &&
            plan.sourceExecutionId == authority.sourceExecutionId &&
            activeRuntimeDocumentVersion == clearedDocumentVersion &&
            document.restTransitionPlan == null &&
            executionGuard.isCurrent(lease) &&
            lease.executionId.toString() == authority.sourceExecutionId &&
            coordinator.currentRoutineId == document.routineId &&
            coordinator.currentRoutineSessionId == document.routineSessionId &&
            coordinator._currentExerciseIndex.value == document.sourceExerciseIndex &&
            coordinator._currentSetIndex.value == document.sourceSetIndex
    }

    private fun consumeNormalTransitionAndDispatch(plan: RestTransitionPlan.NormalAdvance) {
        scope.launch {
            consumeNormalTransitionAndDispatchAwait(plan, timerAuthority = null)
        }
    }

    private suspend fun consumeNormalTransitionAndDispatchAwait(
        plan: RestTransitionPlan.NormalAdvance,
        timerAuthority: PersistedRestTimerActionAuthority?,
    ): Boolean {
        val cachedNavigation = resolveNavigationOnce(plan) ?: return false
        val clearedDocumentVersion = restTransitionMutex.withLock {
            val lease = executionGuard.currentLease ?: return@withLock null
            val document = activeRuntimeDocument ?: return@withLock null
            if (document.heldPhase() != null) return@withLock null
            val currentPlan = coordinator._restTransitionPlan.value
            if (currentPlan !is RestTransitionPlan.NormalAdvance && currentPlan !is RestTransitionPlan.Declined) {
                return@withLock null
            }
            if (currentPlan.transitionId != plan.transitionId || !hasRestTransitionAuthority(document, currentPlan, lease)) {
                return@withLock null
            }
            if (timerAuthority != null &&
                !hasPersistedRestTimerActionAuthorityLocked(timerAuthority, document, currentPlan, lease)
            ) {
                return@withLock null
            }
            val cleared = document.copy(restTransitionPlan = null)
            if (!replaceRuntimeDocument(cleared)) return@withLock null
            if (timerAuthority != null &&
                !hasPersistedRestTimerActionAuthorityLocked(timerAuthority, document, currentPlan, lease)
            ) {
                return@withLock null
            }
            if (!executionGuard.isCurrent(lease) ||
                coordinator.currentRoutineId != cleared.routineId ||
                coordinator.currentRoutineSessionId != cleared.routineSessionId ||
                coordinator._currentExerciseIndex.value != cleared.sourceExerciseIndex ||
                coordinator._currentSetIndex.value != cleared.sourceSetIndex
            ) {
                return@withLock null
            }
            setActiveRuntimeDocument(cleared)
            coordinator._restTransitionPlan.value = null
            activeRuntimeDocumentVersion
        } ?: return false
        afterDurableRestPlanClearForTest?.invoke()
        if (timerAuthority != null) {
            val canDispatch = restTransitionMutex.withLock {
                hasPersistedRestTimerDispatchAuthorityLocked(timerAuthority, plan, clearedDocumentVersion)
            }
            if (!canDispatch) return false
        }
        dispatchNormalAdvance(plan, cachedNavigation)
        return true
    }

    private fun dispatchNormalAdvance(
        plan: RestTransitionPlan.NormalAdvance,
        cachedNavigation: CachedTransitionNavigation,
    ) {
        val lease = executionGuard.currentLease ?: return
        if (plan.sourceExecutionId != lease.executionId.toString()) return
        if (coordinator._restTransitionPlan.value != null) return
        if (cachedNavigation.transitionId != plan.transitionId || cachedNavigation.sourceExecutionId != plan.sourceExecutionId) return
        coordinator._isRestPaused.value = false
        coordinator.restTimerJob?.cancel()
        coordinator.restTimerJob = null
        if (isSingleExerciseMode(coordinator)) {
            advanceToNextSetInSingleExercise(lease)
        } else {
            startNextSetOrExerciseFor(lease, cachedNavigation)
        }
    }

    /** Resolve exactly once, only after the transition plan has been durably installed. */
    private suspend fun resolveNavigationOnce(plan: RestTransitionPlan.NormalAdvance): CachedTransitionNavigation? {
        beforeRestTransitionNavigationClaimForTest?.invoke()
        var ownsResolution = false
        var resolutionContext: TransitionNavigationResolutionContext? = null
        val pending = restTransitionMutex.withLock {
            val lease = executionGuard.currentLease ?: return@withLock null
            val document = activeRuntimeDocument ?: return@withLock null
            val currentPlan = coordinator._restTransitionPlan.value
            val authoritativePlan = when (currentPlan) {
                plan -> currentPlan
                is RestTransitionPlan.Declined -> currentPlan.takeIf { it.normalAdvance == plan }
                else -> null
            } ?: return@withLock null
            if (!hasRestTransitionAuthority(document, authoritativePlan, lease)) return@withLock null

            onRestTransitionNavigationCacheReadForTest?.invoke()
            cachedTransitionNavigation
                ?.takeIf { it.transitionId == plan.transitionId && it.sourceExecutionId == plan.sourceExecutionId }
                ?.let { return it }
            onRestTransitionNavigationContextReadForTest?.invoke()
            val routine = coordinator._loadedRoutine.value ?: return@withLock null
            resolutionContext = TransitionNavigationResolutionContext(
                routine = routine,
                exerciseIndex = plan.sourceCoordinates.exerciseIndex,
                setIndex = plan.sourceCoordinates.setIndex,
                cycleId = coordinator.activeCycleId,
                cycleDayNumber = coordinator.activeCycleDayNumber,
            )
            pendingTransitionNavigation
                ?.takeIf { it.transitionId == plan.transitionId && it.sourceExecutionId == plan.sourceExecutionId }
                ?: PendingTransitionNavigation(
                    transitionId = plan.transitionId,
                    sourceExecutionId = plan.sourceExecutionId,
                    result = CompletableDeferred(),
                ).also {
                    pendingTransitionNavigation = it
                    ownsResolution = true
                }
        }
        if (pending == null) return null
        if (!ownsResolution) return pending.result.await()

        return try {
            beforeRestTransitionNavigationResolutionForTest?.invoke()
            val context = requireNotNull(resolutionContext)
            val resolved = CachedTransitionNavigation(
                transitionId = plan.transitionId,
                sourceExecutionId = plan.sourceExecutionId,
                nextStep = flowDelegate?.getNextStep(
                    context.routine,
                    context.exerciseIndex,
                    context.setIndex,
                ),
                cycleId = context.cycleId,
                cycleDayNumber = context.cycleDayNumber,
            )
            afterRestTransitionNavigationResolutionForTest?.invoke()
            withContext(NonCancellable) {
                restTransitionMutex.withLock {
                    val lease = executionGuard.currentLease
                    val document = activeRuntimeDocument
                    val currentPlan = coordinator._restTransitionPlan.value
                    val authoritativePlan = when (currentPlan) {
                        plan -> currentPlan
                        is RestTransitionPlan.Declined -> currentPlan.takeIf { it.normalAdvance == plan }
                        else -> null
                    }
                    val canPublish = pendingTransitionNavigation === pending &&
                        lease != null &&
                        document != null &&
                        authoritativePlan != null &&
                        hasRestTransitionAuthority(document, authoritativePlan, lease)
                    if (canPublish) {
                        cachedTransitionNavigation = resolved
                        pendingTransitionNavigation = null
                        pending.result.complete(resolved)
                        refreshActivePlanOwnedRestPresentationLocked()
                    } else {
                        if (pendingTransitionNavigation === pending) pendingTransitionNavigation = null
                        pending.result.complete(null)
                    }
                }
                pending.result.await()
            }
        } catch (error: Throwable) {
            withContext(NonCancellable) {
                restTransitionMutex.withLock {
                    if (pendingTransitionNavigation === pending) pendingTransitionNavigation = null
                    pending.result.completeExceptionally(error)
                }
            }
            throw error
        }
    }

    private fun hasRestTransitionAuthority(
        document: ActiveWorkoutRuntimeDocument,
        plan: RestTransitionPlan,
        lease: ExecutionLease,
    ): Boolean = liveRestTransitionProfileIsCurrent(document) &&
        hasRestTransitionAuthorityIgnoringReadyProfile(document, plan, lease)

    private fun hasRestTransitionAuthorityIgnoringReadyProfile(
        document: ActiveWorkoutRuntimeDocument,
        plan: RestTransitionPlan,
        lease: ExecutionLease,
    ): Boolean {
        if (liveRestTransitionIsTerminallySuperseded(document) ||
            !executionGuard.isCurrent(lease) ||
            document.sourceExecutionId != lease.executionId.toString() ||
            document.sourceStableSessionId != lease.sessionId ||
            document.profileId != lease.profileId ||
            document.restTransitionPlan != plan ||
            document.logicalSetKey != plan.logicalSetKey ||
            document.plannedSetId != plan.actionIdentity().plannedSetId
        ) {
            return false
        }
        val routine = coordinator._loadedRoutine.value ?: return false
        val sourceExercise = routine.exercises.getOrNull(document.sourceExerciseIndex) ?: return false
        return routine.profileId == document.profileId &&
            coordinator.currentRoutineId == document.routineId &&
            coordinator.currentRoutineSessionId == document.routineSessionId &&
            coordinator._currentExerciseIndex.value == document.sourceExerciseIndex &&
            coordinator._currentSetIndex.value == document.sourceSetIndex &&
            sourceExercise.id == document.routineExerciseId
    }

    private fun liveRestTransitionProfileIsCurrent(document: ActiveWorkoutRuntimeDocument): Boolean = (userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready)
        ?.profile
        ?.id == document.profileId

    private fun liveRestTransitionIsTerminallySuperseded(
        document: ActiveWorkoutRuntimeDocument,
    ): Boolean {
        val readyProfile = userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready
        return (readyProfile != null && readyProfile.profile.id != document.profileId) ||
            runtimeCleanupFencesLiveDocument(document)
    }

    private fun runtimeCleanupFencesLiveDocument(document: ActiveWorkoutRuntimeDocument): Boolean {
        val currentDocumentVersion = activeRuntimeDocumentVersion
        return pendingRuntimeCleanupRef.value.any { target ->
            target.expectedDocument == document &&
                when (val source = target.source) {
                    is RuntimeCleanupSource.ActiveDocument ->
                        source.engineVersion == currentDocumentVersion

                    is RuntimeCleanupSource.RestoredOwner ->
                        source.engineVersion == currentDocumentVersion

                    is RuntimeCleanupSource.PendingEngineReplace ->
                        source.expectedPublishedEngineVersion == currentDocumentVersion ||
                            source.expectedPublishedEngineVersion == currentDocumentVersion + 1L

                    is RuntimeCleanupSource.PendingInitialReplace ->
                        pendingInitialRestRuntimeDocument === document

                    is RuntimeCleanupSource.ColdHandle -> false
                }
        }
    }

    private fun hasRestoredRestTransitionAuthority(
        owner: RestoredRuntimeOwner,
        document: ActiveWorkoutRuntimeDocument,
        plan: RestTransitionPlan,
    ): Boolean = hasRestoredRestTransitionAuthorityIgnoringReadyProfile(owner, document, plan) &&
        hasRestoredOwnerContextAuthority(owner, document)

    private fun hasRestoredRestTransitionAuthorityIgnoringReadyProfile(
        owner: RestoredRuntimeOwner,
        document: ActiveWorkoutRuntimeDocument,
        plan: RestTransitionPlan,
    ): Boolean = document.restTransitionPlan == plan &&
        document.logicalSetKey == plan.logicalSetKey &&
        document.plannedSetId == plan.actionIdentity().plannedSetId &&
        hasRestoredOwnerContextAuthorityIgnoringReadyProfile(owner, document)

    private fun hasRestoredOwnerContextAuthority(
        owner: RestoredRuntimeOwner,
        document: ActiveWorkoutRuntimeDocument,
    ): Boolean {
        if (!hasRestoredOwnerContextAuthorityIgnoringReadyProfile(owner, document) ||
            captureExternalCommandInputStamp() != owner.externalCommandInputStamp
        ) {
            return false
        }
        val readyProfile = userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready
            ?: return false
        return readyProfile.profile.id == document.profileId
    }

    // A failed authority read under Switching may be followed immediately by Ready for the
    // same profile. Retain only while every non-profile identity remains exact; a stable
    // external-input mismatch or a definitively different Ready profile still revokes.
    private fun restoredOwnerContextCanBeRetainedAfterAuthorityFailure(
        owner: RestoredRuntimeOwner,
        document: ActiveWorkoutRuntimeDocument,
    ): Boolean {
        val profileContext = userProfileRepository.activeProfileContext.value
        val profileMayStillMatch = when (profileContext) {
            is ActiveProfileContext.Switching -> true
            is ActiveProfileContext.Ready -> profileContext.profile.id == document.profileId
        }
        if (!profileMayStillMatch) return false
        if (profileContext is ActiveProfileContext.Ready) {
            val currentStamp = captureExternalCommandInputStamp()
            if (currentStamp != null && currentStamp != owner.externalCommandInputStamp) return false
        }
        return hasRestoredOwnerContextAuthorityIgnoringReadyProfile(owner, document)
    }

    private fun hasRestoredOwnerContextAuthorityIgnoringReadyProfile(
        owner: RestoredRuntimeOwner,
        document: ActiveWorkoutRuntimeDocument,
    ): Boolean {
        if (restoredRuntimeOwner != owner ||
            owner.document != document ||
            owner.documentVersion != activeRuntimeDocumentVersion ||
            activeRuntimeDocument != document ||
            executionGuard.currentLease != null ||
            !executionGuard.isRestoredRuntimeCurrent(owner.guardOwner)
        ) {
            return false
        }
        val routine = coordinator._loadedRoutine.value ?: return false
        val sourceExercise = routine.exercises.getOrNull(document.sourceExerciseIndex) ?: return false
        return routine.profileId == document.profileId &&
            routine.id == document.routineId &&
            coordinator.currentRoutineId == document.routineId &&
            coordinator.currentRoutineSessionId == document.routineSessionId &&
            coordinator._currentExerciseIndex.value == document.sourceExerciseIndex &&
            coordinator._currentSetIndex.value == document.sourceSetIndex &&
            sourceExercise.id == document.routineExerciseId
    }

    private suspend fun tryStartCurrentAcceptedRetryLive(): Boolean {
        val sourceStableSessionId = restTransitionMutex.withLock {
            val plan = coordinator._restTransitionPlan.value as? RestTransitionPlan.AcceptedRetry
                ?: return@withLock null
            val document = activeRuntimeDocument ?: return@withLock null
            if (document.restTransitionPlan != plan) return@withLock null
            document.sourceStableSessionId
        } ?: return false
        return tryStartAcceptedRetry(RetryPersistenceGate.Live(sourceStableSessionId))
    }

    private suspend fun tryStartCurrentAcceptedRetryRestored(
        expectedOwner: RestoredRuntimeOwnerToken,
    ): Boolean {
        val gate = restTransitionMutex.withLock {
            val owner = restoredRuntimeOwner
                ?.takeIf { it.guardOwner == expectedOwner }
                ?: return@withLock null
            val plan = coordinator._restTransitionPlan.value as? RestTransitionPlan.AcceptedRetry
                ?: return@withLock null
            val document = activeRuntimeDocument ?: return@withLock null
            val permission = acceptedRetryPermission ?: return@withLock null
            if (owner.document != document ||
                owner.documentVersion != activeRuntimeDocumentVersion ||
                document.restTransitionPlan != plan ||
                permission.source != AcceptedRetryPermissionSource.Restored(expectedOwner) ||
                !hasAcceptedRetryPermissionAuthorityLocked(permission, document, plan)
            ) {
                return@withLock null
            }
            RetryPersistenceGate.Restored(
                sourceStableSessionId = document.sourceStableSessionId,
                actionIdentity = plan.actionIdentity(),
                sourceContext = owner.sourceContext,
            )
        } ?: return false
        return tryStartAcceptedRetry(gate)
    }

    /**
     * Runs the one idempotent durability/readiness gate used by live and restored
     * accepted retries. Repository work deliberately happens outside the rest
     * document mutex and outside [WorkoutExecutionGuard]'s platform locks.
     */
    internal suspend fun tryStartAcceptedRetry(gate: RetryPersistenceGate): Boolean {
        val recoveryPublicationEpoch = executionGuard.captureRecoveryPublicationEpoch()
        val configurationInputEpoch = executionGuard.captureConfigurationInputEpoch()
        val externalCommandInputStamp = captureExternalCommandInputStamp() ?: return false
        val capture = restTransitionMutex.withLock {
            captureAcceptedRetryGateLocked(
                gate,
                recoveryPublicationEpoch,
                configurationInputEpoch,
                externalCommandInputStamp,
            )
        }
        val snapshot = when (capture) {
            is RetryGateCapture.Ready -> capture.snapshot

            RetryGateCapture.Wait -> return false

            is RetryGateCapture.FailClosed -> {
                failAcceptedRetryClosed(capture.plan, capture.documentVersion, capture.authority)
                return false
            }
        }

        if (gate is RetryPersistenceGate.Live &&
            executionGuard.persistenceClaimStatus(gate.sourceStableSessionId) != PersistenceClaimStatus.PERSISTED
        ) {
            return false
        }
        currentCoroutineContext().ensureActive()
        val durable = try {
            completedSetRepository.isAttemptDurable(
                stableSessionId = gate.sourceStableSessionId,
                key = snapshot.plan.logicalSetKey,
                attemptNumber = snapshot.document.sourceAttemptNumber,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Logger.w(error) { "Accepted retry durable-source read failed before plan consumption" }
            return false
        }
        currentCoroutineContext().ensureActive()
        if (!durable) {
            if (gate is RetryPersistenceGate.Restored ||
                (
                    gate is RetryPersistenceGate.Live &&
                        executionGuard.persistenceClaimStatus(gate.sourceStableSessionId) == PersistenceClaimStatus.PERSISTED
                    )
            ) {
                failAcceptedRetryClosed(snapshot.plan, snapshot.documentVersion, snapshot.failClosedAuthority())
            }
            return false
        }

        val plannedSets = try {
            completedSetRepository.getPlannedSets(snapshot.document.routineExerciseId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Logger.w(error) { "Accepted retry planned-set read failed before plan consumption" }
            return false
        }
        currentCoroutineContext().ensureActive()
        beforeAcceptedRetryPlanConsumeForTest?.invoke()
        currentCoroutineContext().ensureActive()
        if (gate is RetryPersistenceGate.Live &&
            executionGuard.persistenceClaimStatus(gate.sourceStableSessionId) != PersistenceClaimStatus.PERSISTED
        ) {
            return false
        }
        val durableBeforeConsume = try {
            completedSetRepository.isAttemptDurable(
                stableSessionId = gate.sourceStableSessionId,
                key = snapshot.plan.logicalSetKey,
                attemptNumber = snapshot.document.sourceAttemptNumber,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Logger.w(error) { "Accepted retry durable-source recheck failed before plan consumption" }
            return false
        }
        currentCoroutineContext().ensureActive()
        if (!durableBeforeConsume) {
            failAcceptedRetryClosed(snapshot.plan, snapshot.documentVersion, snapshot.failClosedAuthority())
            return false
        }
        if (gate is RetryPersistenceGate.Live &&
            executionGuard.persistenceClaimStatus(gate.sourceStableSessionId) != PersistenceClaimStatus.PERSISTED
        ) {
            return false
        }
        val buildResult = try {
            restTransitionMutex.withLock {
                buildAndConsumeRetryStartRequestLocked(snapshot, plannedSets)
            }
        } catch (error: CancellationException) {
            val clearedDocument = snapshot.document.copy(restTransitionPlan = null)
            when (runtimeDocumentCommitStatus(clearedDocument, snapshot.document)) {
                RuntimeDocumentCommitStatus.COMMITTED -> try {
                    withContext(NonCancellable) {
                        val recovery = restTransitionMutex.withLock {
                            snapshot.restoredOwner?.let { owner ->
                                reconcileRestoredDocumentCommitLocked(
                                    owner = owner,
                                    priorDocument = snapshot.document,
                                    priorDocumentVersion = snapshot.documentVersion,
                                    priorPlan = snapshot.plan,
                                    committedDocument = clearedDocument,
                                )?.let { reconciledOwner ->
                                    buildFailClosedRetryStartRequest(
                                        document = clearedDocument,
                                        plan = snapshot.plan,
                                        authority = snapshot.failClosedAuthority(),
                                        expectedSource = null,
                                        restoredOwner = reconciledOwner,
                                    )
                                }
                            } ?: if (snapshot.gate is RetryPersistenceGate.Live) {
                                failAcceptedRetryClosedLocked(
                                    snapshot.plan,
                                    snapshot.documentVersion,
                                    snapshot.failClosedAuthority(),
                                )
                            } else {
                                null
                            }
                        }
                        recovery?.let { enterManualRetryRecovery(it, expectedLease = it.expectedSource) }
                    }
                } catch (_: Throwable) {
                    snapshot.restoredOwner?.let { owner ->
                        retireRestoredActionAuthorityPreservingCancellation(owner.guardOwner)
                    }
                }

                RuntimeDocumentCommitStatus.UNCHANGED_PRIOR -> Unit

                RuntimeDocumentCommitStatus.DIVERGED,
                RuntimeDocumentCommitStatus.UNKNOWN,
                -> snapshot.restoredOwner?.let { owner ->
                    retireRestoredActionAuthorityPreservingCancellation(owner.guardOwner)
                }
            }
            throw error
        }
        val request = when (buildResult) {
            is RetryRequestBuildResult.Ready -> buildResult.request

            is RetryRequestBuildResult.FailClosed -> {
                buildResult.recovery?.let { enterManualRetryRecovery(it, expectedLease = it.expectedSource) }
                return false
            }

            RetryRequestBuildResult.Wait -> return false
        }
        try {
            afterAcceptedRetryPlanConsumedForTest?.invoke()
            currentCoroutineContext().ensureActive()
            if (!hasRetryPersistenceAuthority(request)) {
                enterManualRetryRecovery(request, expectedLease = request.expectedSource)
                return false
            }
        } catch (error: CancellationException) {
            try {
                enterManualRetryRecovery(request, expectedLease = request.expectedSource)
            } catch (_: Throwable) {
                releaseManualRetryRecoveryAuthority(request)
            }
            throw error
        } catch (error: Exception) {
            Logger.e(error) { "Accepted retry dispatch failed after its plan was consumed" }
            enterManualRetryRecovery(request, expectedLease = request.expectedSource)
            return false
        }

        val lease = startWorkoutInternal(
            skipCountdown = true,
            isJustLiftMode = false,
            retryRequest = request,
        )
        if (lease == null) {
            enterManualRetryRecovery(request, expectedLease = request.expectedSource)
            return false
        }
        return true
    }

    private fun captureAcceptedRetryGateLocked(
        gate: RetryPersistenceGate,
        recoveryPublicationEpoch: Long,
        configurationInputEpoch: Long,
        externalCommandInputStamp: ExternalCommandInputStamp,
    ): RetryGateCapture {
        if (acceptedRetryStartClaim.value != null) return RetryGateCapture.Wait
        val plan = coordinator._restTransitionPlan.value as? RestTransitionPlan.AcceptedRetry
            ?: return RetryGateCapture.Wait
        val document = activeRuntimeDocument
            ?: return RetryGateCapture.Wait
        val restoredOwner = when (gate) {
            is RetryPersistenceGate.Live -> null

            is RetryPersistenceGate.Restored ->
                restoredRuntimeOwner
                    ?.takeIf { owner ->
                        owner.document == document &&
                            owner.documentVersion == activeRuntimeDocumentVersion &&
                            owner.sourceContext == gate.sourceContext &&
                            owner.guardOwner.configurationInputEpoch == configurationInputEpoch &&
                            owner.guardOwner.recoverySupersessionEpoch == recoveryPublicationEpoch
                    }
                    ?: return RetryGateCapture.Wait
        }
        val permission = when (gate) {
            is RetryPersistenceGate.Live -> {
                val livePermission = acceptedRetryPermission ?: return RetryGateCapture.Wait
                if (!hasAcceptedRetryPermissionAuthorityLocked(livePermission, document, plan)) {
                    acceptedRetryPermission = null
                    return RetryGateCapture.Wait
                }
                livePermission
            }

            is RetryPersistenceGate.Restored -> {
                if (gate.actionIdentity != plan.actionIdentity()) return RetryGateCapture.Wait
                val owner = requireNotNull(restoredOwner)
                val restoredPermission = acceptedRetryPermission ?: return RetryGateCapture.Wait
                if (restoredPermission.source != AcceptedRetryPermissionSource.Restored(owner.guardOwner) ||
                    !hasAcceptedRetryPermissionAuthorityLocked(restoredPermission, document, plan)
                ) {
                    acceptedRetryPermission = null
                    return RetryGateCapture.Wait
                }
                restoredPermission
            }
        }
        val expectedSource = when (gate) {
            is RetryPersistenceGate.Live ->
                executionGuard.currentLease
                    ?.takeIf { leaseMatchesRetrySource(it, document) }
                    ?: return RetryGateCapture.Wait

            is RetryPersistenceGate.Restored -> {
                if (executionGuard.currentLease != null) return RetryGateCapture.Wait
                null
            }
        }
        val completion = expectedSource?.let(executionGuard::claimedCompletion)
        val commandTemplate = when (gate) {
            is RetryPersistenceGate.Live ->
                completion?.logicalPreRackCommandTemplate
                    ?: return RetryGateCapture.Wait

            is RetryPersistenceGate.Restored -> gate.sourceContext.commandTemplate
        }
        val snapshot = AcceptedRetryGateSnapshot(
            gate = gate,
            document = document,
            documentVersion = activeRuntimeDocumentVersion,
            plan = plan,
            permission = permission,
            expectedSource = expectedSource,
            restoredOwner = restoredOwner,
            completion = completion,
            commandTemplate = commandTemplate,
            recoveryPublicationEpoch = recoveryPublicationEpoch,
            configurationInputEpoch = configurationInputEpoch,
            externalCommandInputStamp = externalCommandInputStamp,
        )
        if (gate is RetryPersistenceGate.Restored &&
            !hasRestoredRetryExternalAuthority(snapshot)
        ) {
            val owner = requireNotNull(restoredOwner)
            revokeRestoredActionAuthorityLocked(owner.guardOwner)
            return RetryGateCapture.Wait
        }
        if (!hasAcceptedRetrySnapshotAuthorityLocked(snapshot, requireTeardownReady = false)) {
            return RetryGateCapture.FailClosed(
                plan,
                activeRuntimeDocumentVersion,
                snapshot.failClosedAuthority(),
            )
        }
        val teardownReady = when (gate) {
            is RetryPersistenceGate.Live -> executionGuard.machineTeardownState.value is MachineTeardownState.Ready
            is RetryPersistenceGate.Restored -> executionGuard.isRestoredTeardownReady(requireNotNull(restoredOwner).guardOwner)
        }
        if (!teardownReady) {
            return RetryGateCapture.Wait
        }
        return RetryGateCapture.Ready(snapshot)
    }

    private fun hasRestoredRetryExternalAuthority(snapshot: AcceptedRetryGateSnapshot): Boolean {
        val owner = snapshot.restoredOwner ?: return false
        val readyProfile = userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready
            ?: return false
        return readyProfile.profile.id == snapshot.document.profileId &&
            snapshot.externalCommandInputStamp.profileId == snapshot.document.profileId &&
            captureExternalCommandInputStamp() == snapshot.externalCommandInputStamp &&
            executionGuard.isRestoredRuntimeCurrent(owner.guardOwner)
    }

    private fun AcceptedRetryGateSnapshot.failClosedAuthority(): RetryFailClosedAuthority = when (gate) {
        is RetryPersistenceGate.Live -> RetryFailClosedAuthority.Live(
            requireNotNull(expectedSource),
            recoveryPublicationEpoch,
        )

        is RetryPersistenceGate.Restored -> RetryFailClosedAuthority.Restored(
            owner = requireNotNull(restoredOwner).guardOwner,
            recoveryPublicationEpoch = recoveryPublicationEpoch,
        )
    }

    private fun leaseMatchesRetrySource(
        lease: ExecutionLease,
        document: ActiveWorkoutRuntimeDocument,
    ): Boolean = lease.sessionId == document.sourceStableSessionId &&
        lease.executionId.toString() == document.sourceExecutionId &&
        lease.profileId == document.profileId

    private fun hasAcceptedRetryPermissionAuthorityLocked(
        permission: AcceptedRetryPermission,
        document: ActiveWorkoutRuntimeDocument,
        plan: RestTransitionPlan.AcceptedRetry,
    ): Boolean {
        if (permission.documentVersion != activeRuntimeDocumentVersion ||
            permission.transitionId != plan.transitionId ||
            permission.sourceExecutionId != plan.sourceExecutionId
        ) {
            return false
        }
        return when (val permissionSource = permission.source) {
            AcceptedRetryPermissionSource.Manual -> true

            is AcceptedRetryPermissionSource.Timer -> {
                val owner = persistedRestTimerOwner ?: return false
                owner.job === permissionSource.ownerJob &&
                    owner.job.isActive &&
                    coordinator.restTimerJob === owner.job &&
                    owner.transitionId == plan.transitionId &&
                    owner.sourceExecutionId == plan.sourceExecutionId &&
                    document.restDeadlineEpochMs == permissionSource.deadlineEpochMs &&
                    !document.isRestPaused &&
                    RestDeadlineCalculator.remainingSeconds(document, wallClockMillisProvider()) <= 0
            }

            is AcceptedRetryPermissionSource.Restored -> {
                val owner = restoredRuntimeOwner ?: return false
                owner.guardOwner == permissionSource.owner &&
                    owner.document == document &&
                    owner.documentVersion == activeRuntimeDocumentVersion &&
                    executionGuard.isRestoredRuntimeCurrent(permissionSource.owner)
            }
        }
    }

    private fun hasAcceptedRetrySnapshotAuthorityLocked(
        snapshot: AcceptedRetryGateSnapshot,
        requireTeardownReady: Boolean,
    ): Boolean {
        val document = activeRuntimeDocument ?: return false
        val plan = coordinator._restTransitionPlan.value as? RestTransitionPlan.AcceptedRetry ?: return false
        if (activeRuntimeDocumentVersion != snapshot.documentVersion ||
            document != snapshot.document ||
            plan != snapshot.plan ||
            document.restTransitionPlan != plan ||
            document.sourceStableSessionId != snapshot.gate.sourceStableSessionId ||
            document.sourceExecutionId != plan.sourceExecutionId ||
            document.sourceAttemptNumber + 1 != plan.nextAttemptNumber ||
            document.logicalSetKey != plan.logicalSetKey ||
            document.plannedSetId != plan.plannedSetId ||
            document.sourceExerciseIndex != plan.sourceCoordinates.exerciseIndex ||
            document.sourceSetIndex != plan.sourceCoordinates.setIndex ||
            coordinator.currentRoutineId != document.routineId ||
            coordinator.currentRoutineSessionId != document.routineSessionId ||
            coordinator._currentExerciseIndex.value != document.sourceExerciseIndex ||
            coordinator._currentSetIndex.value != document.sourceSetIndex ||
            coordinator._workoutState.value !is WorkoutState.Resting
        ) {
            return false
        }
        val readyProfile = userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready ?: return false
        if (readyProfile.profile.id != document.profileId ||
            captureExternalCommandInputStamp() != snapshot.externalCommandInputStamp
        ) {
            return false
        }
        val routine = coordinator._loadedRoutine.value ?: return false
        val routineExercise = routine.exercises.getOrNull(document.sourceExerciseIndex) ?: return false
        if (routine.id != document.routineId || routineExercise.id != document.routineExerciseId) return false

        val matchingStates = document.attemptStates.filter { it.logicalSetKey == plan.logicalSetKey }
        if (matchingStates.size != 1 ||
            document.attemptStates.groupingBy { it.logicalSetKey }.eachCount().values.any { it != 1 }
        ) {
            return false
        }
        val attemptState = matchingStates.single()
        if (attemptState.nextAttemptNumber != plan.nextAttemptNumber + 1 ||
            attemptState.acceptedDropCount !in 1..2
        ) {
            return false
        }
        val occurrenceOverlays = document.exerciseLoadOverlays.filter {
            it.routineExerciseId == document.routineExerciseId
        }
        if (occurrenceOverlays.size != 1 ||
            document.exerciseLoadOverlays.groupingBy { it.routineExerciseId }.eachCount().values.any { it != 1 } ||
            !sameMachineWeight(occurrenceOverlays.single().multiplier, plan.resultingExerciseMultiplier)
        ) {
            return false
        }

        when (snapshot.gate) {
            is RetryPersistenceGate.Live -> {
                val permission = acceptedRetryPermission ?: return false
                val source = snapshot.expectedSource ?: return false
                val completion = snapshot.completion ?: return false
                if (snapshot.restoredOwner != null ||
                    snapshot.permission != permission ||
                    permission.documentVersion != snapshot.documentVersion ||
                    permission.transitionId != plan.transitionId ||
                    permission.sourceExecutionId != plan.sourceExecutionId ||
                    !hasAcceptedRetryPermissionAuthorityLocked(permission, document, plan) ||
                    !executionGuard.isCurrent(source) ||
                    source.sessionId != document.sourceStableSessionId ||
                    source.executionId.toString() != document.sourceExecutionId ||
                    source.profileId != document.profileId ||
                    completion.lease != source ||
                    completion.reason != SetEndReason.STALL_FAILURE ||
                    completion.routineIdentity != reconstructLiveRoutineIdentity(document, plan) ||
                    completion.attemptNumber != document.sourceAttemptNumber ||
                    plan.nextAttemptNumber != completion.attemptNumber + 1 ||
                    attemptState.acceptedDropCount != completion.acceptedDropCount + 1
                ) {
                    return false
                }
            }

            is RetryPersistenceGate.Restored -> {
                val gate = snapshot.gate
                val context = gate.sourceContext
                val owner = snapshot.restoredOwner ?: return false
                val currentOwner = restoredRuntimeOwner ?: return false
                val permission = acceptedRetryPermission ?: return false
                if (currentOwner != owner ||
                    owner.document != document ||
                    owner.documentVersion != snapshot.documentVersion ||
                    owner.sourceContext != context ||
                    snapshot.permission != permission ||
                    permission.source != AcceptedRetryPermissionSource.Restored(owner.guardOwner) ||
                    !hasAcceptedRetryPermissionAuthorityLocked(permission, document, plan) ||
                    snapshot.configurationInputEpoch != owner.guardOwner.configurationInputEpoch ||
                    snapshot.recoveryPublicationEpoch != owner.guardOwner.recoverySupersessionEpoch ||
                    !executionGuard.isRestoredRuntimeCurrent(owner.guardOwner) ||
                    gate.actionIdentity != plan.actionIdentity() ||
                    executionGuard.currentLease != null ||
                    snapshot.expectedSource != null ||
                    context.sourceStableSessionId != document.sourceStableSessionId ||
                    context.sourceExecutionId != document.sourceExecutionId ||
                    context.profileId != document.profileId ||
                    context.routineIdentity != reconstructLiveRoutineIdentity(document, plan) ||
                    context.reason != SetEndReason.STALL_FAILURE ||
                    context.attemptNumber != document.sourceAttemptNumber ||
                    plan.nextAttemptNumber != context.attemptNumber + 1 ||
                    attemptState.acceptedDropCount != context.acceptedDropCount + 1 ||
                    context.plannedSetType != plan.logicalSetKey.setKind
                ) {
                    return false
                }
            }
        }
        if (!requireTeardownReady) return true
        return when (snapshot.gate) {
            is RetryPersistenceGate.Live -> executionGuard.machineTeardownState.value is MachineTeardownState.Ready

            is RetryPersistenceGate.Restored -> executionGuard.isRestoredTeardownReady(
                requireNotNull(snapshot.restoredOwner).guardOwner,
            )
        }
    }

    private fun reconstructLiveRoutineIdentity(
        document: ActiveWorkoutRuntimeDocument,
        plan: RestTransitionPlan.AcceptedRetry,
    ): RoutineExecutionIdentity? {
        val routine = coordinator._loadedRoutine.value ?: return null
        val exercise = routine.exercises.getOrNull(document.sourceExerciseIndex) ?: return null
        return RoutineExecutionIdentity(
            profileId = document.profileId,
            routineId = routine.id,
            routineSessionId = requireNotNull(coordinator.currentRoutineSessionId),
            routineExerciseId = exercise.id,
            logicalSetKey = plan.logicalSetKey,
            plannedSetId = plan.plannedSetId,
            exerciseIndex = document.sourceExerciseIndex,
            setIndex = document.sourceSetIndex,
        )
    }

    private suspend fun buildAndConsumeRetryStartRequestLocked(
        snapshot: AcceptedRetryGateSnapshot,
        plannedSets: List<com.devil.phoenixproject.domain.model.PlannedSet>,
    ): RetryRequestBuildResult {
        if (!hasAcceptedRetrySnapshotAuthorityLocked(snapshot, requireTeardownReady = true)) {
            return RetryRequestBuildResult.Wait
        }
        if (snapshot.gate is RetryPersistenceGate.Live &&
            executionGuard.persistenceClaimStatus(snapshot.gate.sourceStableSessionId) != PersistenceClaimStatus.PERSISTED
        ) {
            return RetryRequestBuildResult.Wait
        }
        val document = snapshot.document
        val plan = snapshot.plan
        val routine = coordinator._loadedRoutine.value ?: return RetryRequestBuildResult.Wait
        val exercise = routine.exercises.getOrNull(document.sourceExerciseIndex) ?: return RetryRequestBuildResult.Wait
        val coordinatePlans = plannedSets.filter { it.setNumber == document.sourceSetIndex }
        if (coordinatePlans.size > 1) {
            return RetryRequestBuildResult.FailClosed(
                failAcceptedRetryClosedLocked(plan, snapshot.documentVersion, snapshot.failClosedAuthority()),
            )
        }
        val plannedSet = coordinatePlans.singleOrNull()
        if (plannedSet?.id != plan.plannedSetId ||
            plannedSet?.routineExerciseId?.let { it != document.routineExerciseId } == true ||
            plannedSet?.setType?.let { it != plan.logicalSetKey.setKind } == true ||
            (plannedSet == null && semanticSetType(exercise, document.sourceSetIndex) != plan.logicalSetKey.setKind)
        ) {
            return RetryRequestBuildResult.FailClosed(
                failAcceptedRetryClosedLocked(plan, snapshot.documentVersion, snapshot.failClosedAuthority()),
            )
        }
        val programmedBase = RoutineSetWeightResolver(
            RoutineSetWeightRequest(
                exercise = exercise,
                setIndex = document.sourceSetIndex,
                currentPrKg = null,
                occurrenceMultiplier = 1f,
                manualAdjustmentPerCableKg = null,
            ),
        )
        val resolvedRetryWeight = RoutineSetWeightResolver(
            RoutineSetWeightRequest(
                exercise = exercise,
                setIndex = document.sourceSetIndex,
                currentPrKg = null,
                occurrenceMultiplier = plan.resultingExerciseMultiplier,
                manualAdjustmentPerCableKg = null,
            ),
        )
        val capturedProgrammedBase = snapshot.completion?.programmedBaseWeightPerCableKg
            ?: (snapshot.gate as? RetryPersistenceGate.Restored)
                ?.sourceContext
                ?.programmedBaseWeightPerCableKg
            ?: return RetryRequestBuildResult.FailClosed(
                failAcceptedRetryClosedLocked(plan, snapshot.documentVersion, snapshot.failClosedAuthority()),
            )
        val sourceTargetReps = snapshot.completion?.targetReps
            ?: (snapshot.gate as? RetryPersistenceGate.Restored)?.sourceContext?.targetReps
        if (plannedSet != null &&
            (
                plannedSet.targetReps != sourceTargetReps ||
                    plannedSet.targetWeightKg == null ||
                    !sameMachineWeight(plannedSet.targetWeightKg, capturedProgrammedBase)
                )
        ) {
            return RetryRequestBuildResult.FailClosed(
                failAcceptedRetryClosedLocked(plan, snapshot.documentVersion, snapshot.failClosedAuthority()),
            )
        }
        val sourceConfiguredStart = snapshot.completion?.configuredStartWeightPerCableKg
            ?: (snapshot.gate as? RetryPersistenceGate.Restored)
                ?.sourceContext
                ?.configuredStartWeightPerCableKg
            ?: return RetryRequestBuildResult.FailClosed(
                failAcceptedRetryClosedLocked(plan, snapshot.documentVersion, snapshot.failClosedAuthority()),
            )
        if (!sameMachineWeight(programmedBase, capturedProgrammedBase) ||
            !sameMachineWeight(resolvedRetryWeight, plan.resolvedWeightPerCableKg) ||
            !retryCandidateMatchesCurrentPolicy(
                exercise = exercise,
                percentage = plan.percentage,
                sourceConfiguredStartWeightPerCableKg = sourceConfiguredStart,
                programmedBaseWeightPerCableKg = capturedProgrammedBase,
                sourceCommandTemplate = snapshot.commandTemplate,
                expectedWeightPerCableKg = plan.resolvedWeightPerCableKg,
                expectedMultiplier = plan.resultingExerciseMultiplier,
            )
        ) {
            return RetryRequestBuildResult.FailClosed(
                failAcceptedRetryClosedLocked(plan, snapshot.documentVersion, snapshot.failClosedAuthority()),
            )
        }
        if (!capturedRetryCommandMatchesExercise(snapshot, exercise)) {
            return RetryRequestBuildResult.FailClosed(
                failAcceptedRetryClosedLocked(plan, snapshot.documentVersion, snapshot.failClosedAuthority()),
            )
        }
        val params = snapshot.commandTemplate.copy(weightPerCableKg = resolvedRetryWeight)
        if (validateWorkoutCommand(params).isFailure) {
            return RetryRequestBuildResult.FailClosed(
                failAcceptedRetryClosedLocked(plan, snapshot.documentVersion, snapshot.failClosedAuthority()),
            )
        }

        val cleared = document.copy(restTransitionPlan = null)
        if (!replaceRuntimeDocument(cleared)) return RetryRequestBuildResult.Wait
        if (!hasAcceptedRetrySnapshotAuthorityLocked(snapshot, requireTeardownReady = true)) {
            snapshot.restoredOwner?.let { owner ->
                reconcileRestoredDocumentCommitLocked(
                    owner = owner,
                    priorDocument = document,
                    priorDocumentVersion = snapshot.documentVersion,
                    priorPlan = plan,
                    committedDocument = cleared,
                )
            }
            return RetryRequestBuildResult.Wait
        }
        val startClaim = AcceptedRetryStartClaim(
            token = KmpUtils.randomUUID(),
            transitionId = plan.transitionId,
            sourceStableSessionId = document.sourceStableSessionId,
            sourceExecutionId = document.sourceExecutionId,
            attemptNumber = plan.nextAttemptNumber,
        )
        if (!acceptedRetryStartClaim.compareAndSet(null, startClaim)) {
            return RetryRequestBuildResult.Wait
        }
        setActiveRuntimeDocument(cleared)
        val clearedRestoredOwner = snapshot.restoredOwner?.copy(
            document = cleared,
            documentVersion = activeRuntimeDocumentVersion,
        )
        if (clearedRestoredOwner != null) {
            restoredRuntimeOwner = clearedRestoredOwner
        }
        coordinator._restTransitionPlan.value = null
        acceptedRetryPermission = null
        persistedRestTimerOwner = null
        coordinator.restTimerJob = null
        clearedRestoredOwner
            ?.guardOwner
            ?.let(::detachRestoredRestTimerIfOwned)
            ?.cancel()
        return RetryRequestBuildResult.Ready(
            RetryStartRequest(
                startClaim = startClaim,
                expectedSource = snapshot.expectedSource,
                restoredOwnerToken = clearedRestoredOwner?.guardOwner,
                sourceStableSessionId = document.sourceStableSessionId,
                sourceAttemptNumber = document.sourceAttemptNumber,
                requiresLivePersistedClaim = snapshot.gate is RetryPersistenceGate.Live,
                runtimeDocumentVersion = activeRuntimeDocumentVersion,
                recoveryPublicationEpoch = snapshot.recoveryPublicationEpoch,
                configurationInputEpoch = snapshot.configurationInputEpoch,
                externalCommandInputStamp = snapshot.externalCommandInputStamp,
                profileId = document.profileId,
                routineId = document.routineId,
                routineSessionId = document.routineSessionId,
                routineExerciseId = document.routineExerciseId,
                logicalSetKey = document.logicalSetKey,
                plannedSetId = document.plannedSetId,
                plannedTargetReps = plannedSet?.targetReps,
                plannedTargetWeightKg = plannedSet?.targetWeightKg,
                exerciseIndex = document.sourceExerciseIndex,
                setIndex = document.sourceSetIndex,
                attemptNumber = plan.nextAttemptNumber,
                acceptedDropCount = document.attemptStates.single { it.logicalSetKey == plan.logicalSetKey }.acceptedDropCount,
                percentage = plan.percentage,
                sourceConfiguredStartWeightPerCableKg = sourceConfiguredStart,
                sourceCommandTemplate = snapshot.commandTemplate,
                sourceIsTimed = snapshot.completion?.isTimed
                    ?: (snapshot.gate as RetryPersistenceGate.Restored).sourceContext.isTimed,
                sourceIsBodyweight = snapshot.completion?.isBodyweight
                    ?: (snapshot.gate as RetryPersistenceGate.Restored).sourceContext.isBodyweight,
                sourceIsCableExercise = snapshot.completion?.isCableExercise
                    ?: (snapshot.gate as RetryPersistenceGate.Restored).sourceContext.isCableExercise,
                sourcePhysicalCableCount = snapshot.completion?.physicalCableCount
                    ?: (snapshot.gate as? RetryPersistenceGate.Restored)?.sourceContext?.physicalCableCount,
                occurrenceMultiplier = plan.resultingExerciseMultiplier,
                expectedWeightPerCableKg = plan.resolvedWeightPerCableKg,
                programmedBaseWeightPerCableKg = programmedBase,
                params = params,
                rackBehaviorOverrides = snapshot.restoredOwner?.rackBehaviorOverrides
                    ?: coordinator._activeRackBehaviorOverrides.value.toMap(),
            ),
        )
    }

    private fun capturedRetryCommandMatchesExercise(
        snapshot: AcceptedRetryGateSnapshot,
        exercise: RoutineExercise,
    ): Boolean {
        val template = snapshot.commandTemplate
        val setIndex = snapshot.document.sourceSetIndex
        val setKind = snapshot.plan.logicalSetKey.setKind
        val expectedReps = exercise.setReps.getOrNull(setIndex) ?: exercise.reps
        val expectedAmrap = semanticSetType(exercise, setIndex) == SetType.AMRAP
        val isTimed = exercise.executionTimedDurationSeconds != null
        val isBodyweight = exercise.exercise.isBodyweight
        val isCableExercise = !isBodyweight
        if (template.programMode != exercise.programMode ||
            template.reps != expectedReps ||
            template.echoLevel != exercise.getEchoLevelForSet(setIndex) ||
            template.eccentricLoad != exercise.eccentricLoad ||
            !sameMachineWeight(template.progressionRegressionKg, exercise.progressionKg) ||
            template.selectedExerciseId != exercise.exercise.id ||
            template.stopAtTop != exercise.stopAtTop ||
            template.stallDetectionEnabled != exercise.stallDetectionEnabled ||
            template.repCountTiming != exercise.repCountTiming ||
            template.isAMRAP != expectedAmrap ||
            expectedAmrap != (setKind == SetType.AMRAP) ||
            template.isJustLift ||
            template.useAutoStart ||
            template.warmupReps != Constants.DEFAULT_WARMUP_REPS
        ) {
            return false
        }
        val sourceMatches = snapshot.completion?.let { completion ->
            completion.programMode == template.programMode &&
                completion.plannedSetType == setKind &&
                completion.targetReps == (if (expectedAmrap) null else template.reps) &&
                !completion.isWarmup &&
                !completion.isEcho &&
                !completion.isJustLift &&
                !completion.isBodyweight &&
                completion.isBodyweight == isBodyweight &&
                !completion.isTimed &&
                completion.isTimed == isTimed &&
                completion.isAmrap == expectedAmrap &&
                completion.isCableExercise &&
                completion.isCableExercise == isCableExercise &&
                completion.physicalCableCount == exercise.exercise.preferredCableCount &&
                sameMachineWeight(completion.configuredStartWeightPerCableKg, template.weightPerCableKg) &&
                sameMachineWeight(completion.progressionKg, template.progressionRegressionKg)
        } ?: (snapshot.gate as? RetryPersistenceGate.Restored)?.sourceContext?.let { context ->
            context.commandTemplate == template &&
                context.programMode == template.programMode &&
                context.plannedSetType == setKind &&
                context.targetReps == (if (expectedAmrap) null else template.reps) &&
                !context.isWarmup &&
                !context.isEcho &&
                !context.isJustLift &&
                !context.isBodyweight &&
                context.isBodyweight == isBodyweight &&
                !context.isTimed &&
                context.isTimed == isTimed &&
                context.isAmrap == expectedAmrap &&
                context.isCableExercise &&
                context.isCableExercise == isCableExercise &&
                context.physicalCableCount == exercise.exercise.preferredCableCount &&
                sameMachineWeight(context.configuredStartWeightPerCableKg, template.weightPerCableKg) &&
                sameMachineWeight(context.progressionKg, template.progressionRegressionKg)
        }
        return sourceMatches == true
    }

    private fun retryCandidateMatchesCurrentPolicy(
        exercise: RoutineExercise,
        percentage: DropPercentage,
        sourceConfiguredStartWeightPerCableKg: Float,
        programmedBaseWeightPerCableKg: Float,
        sourceCommandTemplate: WorkoutParameters,
        expectedWeightPerCableKg: Float,
        expectedMultiplier: Float,
    ): Boolean {
        if (sourceCommandTemplate.programMode != ProgramMode.OldSchool ||
            sourceCommandTemplate.isJustLift ||
            sourceCommandTemplate.useAutoStart ||
            sourceCommandTemplate.isEchoMode ||
            sourceCommandTemplate.warmupReps != Constants.DEFAULT_WARMUP_REPS
        ) {
            return false
        }
        val configuration = try {
            dropSetConfigurationProvider(exercise)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return false
        }
        val minimum = configuration.minimumWeightPerCableKg
        if (!configuration.enabled || minimum == null) return false
        val resolution = dropSetCandidateResolver.resolve(
            DropSetCandidateRequest(
                percentage = percentage,
                failedConfiguredStartWeightPerCableKg = sourceConfiguredStartWeightPerCableKg,
                programmedBaseWeightPerCableKg = programmedBaseWeightPerCableKg,
                minimumWeightPerCableKg = minimum,
                commandTemplate = sourceCommandTemplate,
            ),
        ) as? DropSetCandidateResolution.Valid ?: return false
        return sameMachineWeight(resolution.candidate.resolvedWeightPerCableKg, expectedWeightPerCableKg) &&
            sameMachineWeight(resolution.candidate.resultingExerciseMultiplier, expectedMultiplier) &&
            expectedWeightPerCableKg < sourceConfiguredStartWeightPerCableKg
    }

    private fun validateResolvedWorkoutCommand(
        params: WorkoutParameters,
        isJustLiftMode: Boolean,
        maxWeightPerCableKg: Float,
        // Issue #1392 (SD4): validation agrees with the ONE frozen plan when present.
        targetPlan: ExecutionTargetPlan? = null,
    ): Result<Unit> = if (params.isEchoMode) {
        WorkoutCommandValidator.validateEchoControl(
            level = params.echoLevel,
            warmupReps = params.warmupReps,
            targetReps = params.reps,
            isJustLift = isJustLiftMode || params.isJustLift,
            isAMRAP = params.isAMRAP,
            eccentricPct = params.eccentricLoad.percentage,
            targetPlan = targetPlan,
        )
    } else {
        WorkoutCommandValidator.validateProgramParams(params, maxWeightPerCableKg, targetPlan)
    }

    private fun validateWorkoutCommand(params: WorkoutParameters): Result<Unit> {
        // Feasibility gate for a drop-set retry candidate, not the send itself. It uses the
        // highest STORABLE weight so an over-ceiling stored routine is not fail-closed out
        // of a retry it is otherwise allowed to start; the send site applies the connected
        // model's ceiling after CommandLimits.resolve has clamped.
        return validateResolvedWorkoutCommand(
            params = params,
            isJustLiftMode = false,
            maxWeightPerCableKg = Constants.LEGACY_MAX_STORED_WEIGHT_PER_CABLE_KG,
        )
    }

    private suspend fun failAcceptedRetryClosed(
        plan: RestTransitionPlan.AcceptedRetry,
        documentVersion: Long,
        authority: RetryFailClosedAuthority,
    ) {
        val request = restTransitionMutex.withLock {
            failAcceptedRetryClosedLocked(plan, documentVersion, authority)
        }
        request?.let { enterManualRetryRecovery(it, expectedLease = it.expectedSource) }
    }

    private suspend fun failAcceptedRetryClosedLocked(
        plan: RestTransitionPlan.AcceptedRetry,
        documentVersion: Long,
        authority: RetryFailClosedAuthority,
    ): RetryStartRequest? {
        val document = activeRuntimeDocument ?: return null
        if (activeRuntimeDocumentVersion != documentVersion ||
            coordinator._restTransitionPlan.value != plan ||
            document.restTransitionPlan != plan
        ) {
            return null
        }
        var restoredOwner: RestoredRuntimeOwner? = null
        val expectedSource = when (authority) {
            is RetryFailClosedAuthority.Live -> authority.source.takeIf {
                executionGuard.isCurrent(it) && leaseMatchesRetrySource(it, document)
            } ?: return null

            is RetryFailClosedAuthority.Restored -> {
                val owner = restoredRuntimeOwner
                if (owner == null ||
                    owner.guardOwner != authority.owner ||
                    owner.document != document ||
                    owner.documentVersion != documentVersion ||
                    executionGuard.currentLease != null ||
                    !executionGuard.isRestoredRuntimeCurrent(authority.owner)
                ) {
                    return null
                }
                restoredOwner = owner
                null
            }
        }
        val cleared = document.copy(restTransitionPlan = null)
        if (!replaceRuntimeDocument(cleared)) return null
        setActiveRuntimeDocument(cleared)
        restoredOwner = restoredOwner?.copy(
            document = cleared,
            documentVersion = activeRuntimeDocumentVersion,
        )
        restoredOwner?.let { restoredRuntimeOwner = it }
        coordinator._restTransitionPlan.value = null
        acceptedRetryPermission = null
        persistedRestTimerOwner = null
        coordinator.restTimerJob = null
        return buildFailClosedRetryStartRequest(
            document = cleared,
            plan = plan,
            authority = authority,
            expectedSource = expectedSource,
            restoredOwner = restoredOwner,
        )
    }

    private fun buildFailClosedRetryStartRequest(
        document: ActiveWorkoutRuntimeDocument,
        plan: RestTransitionPlan.AcceptedRetry,
        authority: RetryFailClosedAuthority,
        expectedSource: ExecutionLease?,
        restoredOwner: RestoredRuntimeOwner?,
    ): RetryStartRequest = RetryStartRequest(
        expectedSource = expectedSource,
        restoredOwnerToken = restoredOwner?.guardOwner,
        sourceStableSessionId = document.sourceStableSessionId,
        sourceAttemptNumber = document.sourceAttemptNumber,
        requiresLivePersistedClaim = authority is RetryFailClosedAuthority.Live,
        runtimeDocumentVersion = activeRuntimeDocumentVersion,
        recoveryPublicationEpoch = authority.recoveryPublicationEpoch,
        configurationInputEpoch = restoredOwner?.guardOwner?.configurationInputEpoch ?: -1L,
        externalCommandInputStamp = restoredOwner?.externalCommandInputStamp
            ?: captureExternalCommandInputStamp(),
        profileId = document.profileId,
        routineId = document.routineId,
        routineSessionId = document.routineSessionId,
        routineExerciseId = document.routineExerciseId,
        logicalSetKey = document.logicalSetKey,
        plannedSetId = document.plannedSetId,
        plannedTargetReps = null,
        plannedTargetWeightKg = null,
        exerciseIndex = document.sourceExerciseIndex,
        setIndex = document.sourceSetIndex,
        attemptNumber = plan.nextAttemptNumber,
        acceptedDropCount = document.attemptStates.firstOrNull { it.logicalSetKey == plan.logicalSetKey }?.acceptedDropCount ?: 0,
        percentage = plan.percentage,
        sourceConfiguredStartWeightPerCableKg = restoredOwner?.sourceContext?.configuredStartWeightPerCableKg
            ?: coordinator._workoutParameters.value.weightPerCableKg,
        sourceCommandTemplate = restoredOwner?.sourceContext?.commandTemplate
            ?: coordinator._workoutParameters.value,
        sourceIsTimed = restoredOwner?.sourceContext?.isTimed ?: false,
        sourceIsBodyweight = restoredOwner?.sourceContext?.isBodyweight ?: false,
        sourceIsCableExercise = restoredOwner?.sourceContext?.isCableExercise ?: true,
        sourcePhysicalCableCount = restoredOwner?.sourceContext?.physicalCableCount
            ?: coordinator._loadedRoutine.value
                ?.exercises
                ?.getOrNull(document.sourceExerciseIndex)
                ?.exercise
                ?.preferredCableCount,
        occurrenceMultiplier = plan.resultingExerciseMultiplier,
        expectedWeightPerCableKg = plan.resolvedWeightPerCableKg,
        programmedBaseWeightPerCableKg = plan.resolvedWeightPerCableKg / plan.resultingExerciseMultiplier,
        params = (restoredOwner?.sourceContext?.commandTemplate ?: coordinator._workoutParameters.value).copy(
            weightPerCableKg = plan.resolvedWeightPerCableKg,
        ),
        rackBehaviorOverrides = restoredOwner?.rackBehaviorOverrides
            ?: coordinator._activeRackBehaviorOverrides.value.toMap(),
    )

    private fun enterManualRetryRecovery(
        request: RetryStartRequest,
        expectedLease: ExecutionLease?,
        allowNoCurrentAfterOwnedInvalidation: Boolean = false,
    ) {
        val restoredOwnerToken = request.restoredOwnerToken.takeIf { expectedLease == null }
        if (restoredOwnerToken != null &&
            (
                !executionGuard.isRestoredRuntimeCurrent(restoredOwnerToken) ||
                    !restoredManualRecoveryPresentationIsCurrent(request)
                )
        ) {
            releaseManualRetryRecoveryAuthority(request)
            return
        }
        val current = executionGuard.currentLease
        if (expectedLease == null && current != null) {
            releaseManualRetryRecoveryAuthority(request)
            return
        }
        if (expectedLease != null) {
            if (current == null && !allowNoCurrentAfterOwnedInvalidation) {
                releaseManualRetryRecoveryAuthority(request)
                return
            }
            if (current != null && !current.sameExecutionAs(expectedLease)) {
                releaseManualRetryRecoveryAuthority(request)
                return
            }
        }
        beforeManualRetryRecoveryPublishForTest?.invoke()
        val publicationClaim = executionGuard.beginRecoveryPublication(
            expectedLease = expectedLease,
            expectedSupersessionEpoch = request.recoveryPublicationEpoch,
            allowNoCurrentAfterOwnedInvalidation = allowNoCurrentAfterOwnedInvalidation,
            expectedRestoredOwner = restoredOwnerToken,
        )
        if (publicationClaim == null) {
            releaseManualRetryRecoveryAuthority(request)
            return
        }
        try {
            afterManualRetryRecoveryClaimForTest?.invoke()
            executionGuard.commitRecoveryPublication(
                claim = publicationClaim,
                candidateStillCurrent = {
                    flowDelegate?.hasCurrentRoutineReplacement() != true &&
                        (restoredOwnerToken == null || restoredManualRecoveryPresentationIsCurrent(request))
                },
            ) {
                beforeManualRetryRecoveryCommitForTest?.invoke(request.params, request.rackBehaviorOverrides)
                coordinator._workoutParameters.value = request.params
                coordinator._activeRackBehaviorOverrides.value = request.rackBehaviorOverrides
                coordinator._workoutState.value = WorkoutState.Idle
                flowDelegate?.enterSetReady(request.exerciseIndex, request.setIndex)
            }
        } finally {
            releaseManualRetryRecoveryAuthority(request)
        }
    }

    private fun releaseManualRetryRecoveryAuthority(request: RetryStartRequest) {
        request.restoredOwnerToken?.let { owner ->
            revokeRestoredActionAuthorityLocked(owner)
        }
        clearAcceptedRetryStartClaim(request)
    }

    private fun restoredManualRecoveryPresentationIsCurrent(request: RetryStartRequest): Boolean {
        val ownerToken = request.restoredOwnerToken ?: return false
        val owner = restoredRuntimeOwner ?: return false
        val document = activeRuntimeDocument ?: return false
        val stamp = request.externalCommandInputStamp ?: return false
        val readyProfile = userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready
            ?: return false
        val routine = coordinator._loadedRoutine.value ?: return false
        val sourceExercise = routine.exercises.getOrNull(request.exerciseIndex) ?: return false
        return owner.guardOwner == ownerToken &&
            owner.document == document &&
            owner.documentVersion == request.runtimeDocumentVersion &&
            activeRuntimeDocumentVersion == request.runtimeDocumentVersion &&
            document.restTransitionPlan == null &&
            coordinator._restTransitionPlan.value == null &&
            coordinator._workoutState.value is WorkoutState.Resting &&
            (request.startClaim == null || ownsAcceptedRetryStartClaim(request)) &&
            readyProfile.profile.id == request.profileId &&
            stamp == owner.externalCommandInputStamp &&
            captureExternalCommandInputStamp() == stamp &&
            document.profileId == request.profileId &&
            document.routineId == request.routineId &&
            document.routineSessionId == request.routineSessionId &&
            document.routineExerciseId == request.routineExerciseId &&
            document.sourceStableSessionId == request.sourceStableSessionId &&
            document.logicalSetKey == request.logicalSetKey &&
            document.plannedSetId == request.plannedSetId &&
            document.sourceExerciseIndex == request.exerciseIndex &&
            document.sourceSetIndex == request.setIndex &&
            routine.profileId == request.profileId &&
            routine.id == request.routineId &&
            coordinator.currentRoutineId == request.routineId &&
            coordinator.currentRoutineSessionId == request.routineSessionId &&
            coordinator._currentExerciseIndex.value == request.exerciseIndex &&
            coordinator._currentSetIndex.value == request.setIndex &&
            sourceExercise.id == request.routineExerciseId
    }

    private fun failRetryStartAndRecover(
        request: RetryStartRequest,
        lease: ExecutionLease,
        priorWorkoutState: WorkoutState,
    ) {
        val invalidatedOwnedLease = failStart(lease, priorWorkoutState)
        enterManualRetryRecovery(
            request = request,
            expectedLease = lease,
            allowNoCurrentAfterOwnedInvalidation = invalidatedOwnedLease,
        )
    }

    private fun abortRetryStartBeforeConfig(
        request: RetryStartRequest,
        lease: ExecutionLease,
        priorWorkoutState: WorkoutState,
    ) {
        val teardown = executionGuard.machineTeardownState.value
        val teardownOwnsLease = when (teardown) {
            is MachineTeardownState.TearingDown -> teardown.executionId == lease.executionId
            is MachineTeardownState.RecoveryRequired -> teardown.executionId == lease.executionId
            MachineTeardownState.Ready -> false
        }
        if (teardownOwnsLease) {
            clearAcceptedRetryStartClaim(request)
        } else {
            failRetryStartAndRecover(request, lease, priorWorkoutState)
        }
    }

    private fun recoverRetryStartAfterConfigAttempt(
        request: RetryStartRequest,
        lease: ExecutionLease,
        priorWorkoutState: WorkoutState,
    ): Boolean {
        val teardownStarted = requestTeardownForTransition(lease, TeardownReason.RECOVERY) {
            failRetryStartAndRecover(request, lease, priorWorkoutState)
        }
        if (!teardownStarted) clearAcceptedRetryStartClaim(request)
        return teardownStarted
    }

    private fun ownsAcceptedRetryStartClaim(request: RetryStartRequest): Boolean {
        val claim = request.startClaim ?: return false
        return acceptedRetryStartClaim.value === claim
    }

    private fun clearAcceptedRetryStartClaim(request: RetryStartRequest) {
        request.startClaim?.let { acceptedRetryStartClaim.compareAndSet(it, null) }
    }

    private fun sameMachineWeight(first: Float, second: Float): Boolean = abs(first - second) < 0.001f

    private fun semanticSetType(exercise: RoutineExercise, setIndex: Int): SetType = when {
        exercise.setReps.getOrNull(setIndex) == null -> SetType.AMRAP
        exercise.isAMRAP && setIndex == exercise.setReps.lastIndex -> SetType.AMRAP
        else -> SetType.STANDARD
    }

    private fun retryRackCommandMatches(
        request: RetryStartRequest,
        capturedRackParams: WorkoutParameters,
        bleParams: WorkoutParameters,
        physicalCableCount: Int,
    ): Boolean {
        val activeIds = coordinator._activeRackItemIds.value
        val behaviorOverrides = coordinator._activeRackBehaviorOverrides.value
        if (activeIds != request.params.activeRackItemIds ||
            behaviorOverrides != request.rackBehaviorOverrides
        ) {
            return false
        }
        val selectedItems = equipmentRackRepository.rackItems.value
            .filter { it.enabled && it.id in activeIds }
        if (capturedRackParams.activeRackItemIds != request.params.activeRackItemIds ||
            !sameMachineWeight(capturedRackParams.externalAddedLoadKg, request.params.externalAddedLoadKg) ||
            !sameMachineWeight(capturedRackParams.counterweightKg, request.params.counterweightKg)
        ) {
            return false
        }
        val expectedAdjustment = applyEquipmentRackLoadUseCase.calculate(
            programmedWeightPerCableKg = request.expectedWeightPerCableKg,
            physicalCableCount = physicalCableCount,
            selectedItems = selectedItems,
            isEchoMode = request.params.isEchoMode,
            validatorMinimumPerCableKg = validatorSafeMinimum(request.params),
            behaviorOverrides = behaviorOverrides,
        )
        val cableCount = physicalCableCount.coerceIn(1, 2)
        val unclampedMachineWeight = request.expectedWeightPerCableKg -
            (expectedAdjustment.counterweightKg / cableCount)
        if (!request.params.isEchoMode &&
            !sameMachineWeight(unclampedMachineWeight, expectedAdjustment.adjustedMachineWeightPerCableKg)
        ) {
            return false
        }
        val expectedMachineWeight = if (request.params.isEchoMode) {
            request.expectedWeightPerCableKg
        } else {
            expectedAdjustment.adjustedMachineWeightPerCableKg
        }
        return bleParams.activeRackItemIds == request.params.activeRackItemIds &&
            sameMachineWeight(bleParams.externalAddedLoadKg, expectedAdjustment.externalAddedLoadKg) &&
            sameMachineWeight(bleParams.counterweightKg, expectedAdjustment.counterweightKg) &&
            sameMachineWeight(bleParams.weightPerCableKg, expectedMachineWeight)
    }

    private fun retryStartStillAuthorizedLocked(
        request: RetryStartRequest,
        lease: ExecutionLease,
        exercise: RoutineExercise?,
        plannedSets: List<com.devil.phoenixproject.domain.model.PlannedSet>,
    ): Boolean {
        val document = activeRuntimeDocument ?: return false
        val state = coordinator._workoutState.value
        if (!ownsAcceptedRetryStartClaim(request) ||
            !executionGuard.isCurrent(lease) ||
            captureExternalCommandInputStamp() != request.externalCommandInputStamp ||
            executionGuard.machineTeardownState.value !is MachineTeardownState.Ready ||
            activeRuntimeDocumentVersion != request.runtimeDocumentVersion ||
            document.restTransitionPlan != null ||
            coordinator._restTransitionPlan.value != null ||
            acceptedRetryPermission != null ||
            document.profileId != request.profileId ||
            document.routineId != request.routineId ||
            document.routineSessionId != request.routineSessionId ||
            document.routineExerciseId != request.routineExerciseId ||
            document.sourceStableSessionId != request.sourceStableSessionId ||
            document.logicalSetKey != request.logicalSetKey ||
            document.plannedSetId != request.plannedSetId ||
            document.sourceExerciseIndex != request.exerciseIndex ||
            document.sourceSetIndex != request.setIndex ||
            coordinator.currentRoutineId != request.routineId ||
            coordinator.currentRoutineSessionId != request.routineSessionId ||
            coordinator._currentExerciseIndex.value != request.exerciseIndex ||
            coordinator._currentSetIndex.value != request.setIndex ||
            coordinator._currentWarmupSetIndex.value >= 0 ||
            (state !is WorkoutState.Initializing && state !is WorkoutState.Countdown)
        ) {
            return false
        }
        val readyProfile = userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready ?: return false
        val routine = coordinator._loadedRoutine.value ?: return false
        if (readyProfile.profile.id != request.profileId ||
            routine.id != request.routineId ||
            exercise == null ||
            exercise.id != request.routineExerciseId ||
            routine.exercises.getOrNull(request.exerciseIndex) !== exercise
        ) {
            return false
        }
        val coordinatePlans = plannedSets.filter { it.setNumber == request.setIndex }
        if (coordinatePlans.size > 1) return false
        val plannedSet = coordinatePlans.singleOrNull()
        if (plannedSet?.id != request.plannedSetId ||
            plannedSet?.routineExerciseId?.let { it != request.routineExerciseId } == true ||
            plannedSet?.setType?.let { it != request.logicalSetKey.setKind } == true ||
            plannedSet?.targetReps != request.plannedTargetReps ||
            !sameNullableMachineWeight(plannedSet?.targetWeightKg, request.plannedTargetWeightKg) ||
            (plannedSet == null && semanticSetType(exercise, request.setIndex) != request.logicalSetKey.setKind)
        ) {
            return false
        }
        val attemptStates = document.attemptStates.filter { it.logicalSetKey == request.logicalSetKey }
        if (attemptStates.size != 1 ||
            attemptStates.single().nextAttemptNumber != request.attemptNumber + 1 ||
            attemptStates.single().acceptedDropCount != request.acceptedDropCount ||
            document.attemptStates.groupingBy { it.logicalSetKey }.eachCount().values.any { it != 1 }
        ) {
            return false
        }
        val overlays = document.exerciseLoadOverlays.filter { it.routineExerciseId == request.routineExerciseId }
        if (overlays.size != 1 ||
            !sameMachineWeight(overlays.single().multiplier, request.occurrenceMultiplier) ||
            document.exerciseLoadOverlays.groupingBy { it.routineExerciseId }.eachCount().values.any { it != 1 }
        ) {
            return false
        }
        val freshBase = RoutineSetWeightResolver(
            RoutineSetWeightRequest(exercise, request.setIndex, currentPrKg = null),
        )
        val freshRetryWeight = RoutineSetWeightResolver(
            RoutineSetWeightRequest(
                exercise = exercise,
                setIndex = request.setIndex,
                currentPrKg = null,
                occurrenceMultiplier = request.occurrenceMultiplier,
            ),
        )
        return sameMachineWeight(freshBase, request.programmedBaseWeightPerCableKg) &&
            sameMachineWeight(freshRetryWeight, request.expectedWeightPerCableKg) &&
            sameMachineWeight(request.params.weightPerCableKg, request.expectedWeightPerCableKg) &&
            retryCandidateMatchesCurrentPolicy(
                exercise = exercise,
                percentage = request.percentage,
                sourceConfiguredStartWeightPerCableKg = request.sourceConfiguredStartWeightPerCableKg,
                programmedBaseWeightPerCableKg = request.programmedBaseWeightPerCableKg,
                sourceCommandTemplate = request.sourceCommandTemplate,
                expectedWeightPerCableKg = request.expectedWeightPerCableKg,
                expectedMultiplier = request.occurrenceMultiplier,
            ) &&
            retryCommandMatchesCurrentExercise(request, exercise)
    }

    /** Called only while the guard holds its teardown lock; do not re-enter the guard here. */
    private fun restoredRetryCandidateStillCurrent(request: RetryStartRequest): Boolean {
        val token = request.restoredOwnerToken ?: return false
        val owner = restoredRuntimeOwner ?: return false
        val document = activeRuntimeDocument ?: return false
        return owner.guardOwner == token &&
            owner.document == document &&
            owner.documentVersion == activeRuntimeDocumentVersion &&
            document.restTransitionPlan == null &&
            coordinator._restTransitionPlan.value == null &&
            acceptedRetryPermission == null &&
            ownsAcceptedRetryStartClaim(request) &&
            document.profileId == request.profileId &&
            document.routineId == request.routineId &&
            document.routineSessionId == request.routineSessionId &&
            document.routineExerciseId == request.routineExerciseId &&
            document.sourceStableSessionId == request.sourceStableSessionId &&
            document.logicalSetKey == request.logicalSetKey &&
            document.plannedSetId == request.plannedSetId &&
            document.sourceExerciseIndex == request.exerciseIndex &&
            document.sourceSetIndex == request.setIndex &&
            coordinator.currentRoutineId == request.routineId &&
            coordinator.currentRoutineSessionId == request.routineSessionId &&
            coordinator._currentExerciseIndex.value == request.exerciseIndex &&
            coordinator._currentSetIndex.value == request.setIndex &&
            coordinator._workoutState.value is WorkoutState.Resting
    }

    private fun retryCommandMatchesCurrentExercise(
        request: RetryStartRequest,
        exercise: RoutineExercise,
    ): Boolean {
        val expectedAmrap = semanticSetType(exercise, request.setIndex) == SetType.AMRAP
        val expectedReps = exercise.setReps.getOrNull(request.setIndex) ?: exercise.reps
        val isTimed = exercise.executionTimedDurationSeconds != null
        val isBodyweight = exercise.exercise.isBodyweight
        return request.sourceIsTimed == isTimed &&
            request.sourceIsBodyweight == isBodyweight &&
            request.sourceIsCableExercise == !isBodyweight &&
            request.sourcePhysicalCableCount == exercise.exercise.preferredCableCount &&
            request.params.programMode == exercise.programMode &&
            request.params.reps == expectedReps &&
            request.params.echoLevel == exercise.getEchoLevelForSet(request.setIndex) &&
            request.params.eccentricLoad == exercise.eccentricLoad &&
            sameMachineWeight(request.params.progressionRegressionKg, exercise.progressionKg) &&
            request.params.selectedExerciseId == exercise.exercise.id &&
            request.params.stopAtTop == exercise.stopAtTop &&
            request.params.stallDetectionEnabled == exercise.stallDetectionEnabled &&
            request.params.repCountTiming == exercise.repCountTiming &&
            request.params.isAMRAP == expectedAmrap &&
            request.params.isJustLift.not() &&
            request.params.useAutoStart.not() &&
            request.params.warmupReps == Constants.DEFAULT_WARMUP_REPS
    }

    private fun sameNullableMachineWeight(first: Float?, second: Float?): Boolean = when {
        first == null -> second == null
        second == null -> false
        else -> sameMachineWeight(first, second)
    }

    private suspend fun hasRetryPersistenceAuthority(request: RetryStartRequest): Boolean {
        if (!ownsAcceptedRetryStartClaim(request) ||
            (
                request.requiresLivePersistedClaim &&
                    executionGuard.persistenceClaimStatus(request.sourceStableSessionId) != PersistenceClaimStatus.PERSISTED
                )
        ) {
            return false
        }
        currentCoroutineContext().ensureActive()
        val durable = completedSetRepository.isAttemptDurable(
            stableSessionId = request.sourceStableSessionId,
            key = request.logicalSetKey,
            attemptNumber = request.sourceAttemptNumber,
        )
        currentCoroutineContext().ensureActive()
        return ownsAcceptedRetryStartClaim(request) &&
            durable &&
            (
                !request.requiresLivePersistedClaim ||
                    executionGuard.persistenceClaimStatus(request.sourceStableSessionId) == PersistenceClaimStatus.PERSISTED
                )
    }

    private suspend fun replaceRuntimeDocument(document: ActiveWorkoutRuntimeDocument): Boolean {
        if (uncertainDecision?.first?.runId == document.routineSessionId) return false
        val pendingReplace = runtimeCleanupCandidateRef.value
            ?.takeIf { origin -> origin.document != document }
            ?.let { origin ->
                val originEngineVersion = when (val source = origin.source) {
                    is RuntimeCleanupSource.ActiveDocument -> source.engineVersion

                    is RuntimeCleanupSource.RestoredOwner -> source.engineVersion

                    is RuntimeCleanupSource.PendingEngineReplace -> source.expectedPublishedEngineVersion

                    is RuntimeCleanupSource.PendingInitialReplace,
                    is RuntimeCleanupSource.ColdHandle,
                    -> null
                }
                PendingRuntimeReplaceCandidate(
                    candidateToken = pendingRuntimeReplaceCandidateSequence.incrementAndGet(),
                    document = document,
                    origin = origin,
                    expectedPublishedEngineVersion = originEngineVersion?.plus(1L),
                )
            }
            ?.takeIf { candidate -> pendingRuntimeReplaceCandidateRef.compareAndSet(null, candidate) }
        if (pendingReplace != null) {
            handoffPendingRuntimeReplaceToCleanup(pendingReplace)
        }
        return try {
            activeWorkoutRuntimeRepository.replace(document.profileId, document.routineSessionId, document)
            true
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            false
        } finally {
            if (pendingReplace != null) {
                pendingRuntimeReplaceCandidateRef.compareAndSet(pendingReplace, null)
            }
        }
    }

    private enum class RuntimeDocumentCommitStatus { COMMITTED, UNCHANGED_PRIOR, DIVERGED, UNKNOWN }

    private suspend fun runtimeDocumentCommitStatus(
        candidate: ActiveWorkoutRuntimeDocument,
        prior: ActiveWorkoutRuntimeDocument,
    ): RuntimeDocumentCommitStatus = withContext(NonCancellable) {
        try {
            val loaded = activeWorkoutRuntimeRepository.load(
                profileId = candidate.profileId,
                routineSessionId = candidate.routineSessionId,
            ) as? ActiveWorkoutRuntimeLoadResult.Loaded
            when (loaded?.document) {
                candidate -> RuntimeDocumentCommitStatus.COMMITTED
                prior -> RuntimeDocumentCommitStatus.UNCHANGED_PRIOR
                else -> RuntimeDocumentCommitStatus.DIVERGED
            }
        } catch (_: Throwable) {
            RuntimeDocumentCommitStatus.UNKNOWN
        }
    }

    private fun retireRestoredActionAuthorityPreservingCancellation(owner: RestoredRuntimeOwnerToken) {
        try {
            revokeRestoredActionAuthorityLocked(owner)
        } catch (_: Throwable) {
            // Best-effort retirement must never replace the causal cancellation.
        }
    }

    private fun setActiveRuntimeDocument(document: ActiveWorkoutRuntimeDocument) {
        activeRunStart.value?.let { start ->
            if (start.document.routineSessionId == document.routineSessionId && start.document.profileId == document.profileId) {
                activeRunStart.compareAndSet(start, null)
            }
        }
        activeRuntimeDocument = document
        routineEffortRun.restore(document.profileId, document.routineSessionId, document.routineEffortMode)
        activeRuntimeDocumentVersion++
        runtimeCleanupCandidateRef.value = RuntimeCleanupCandidate(
            document = document,
            source = RuntimeCleanupSource.ActiveDocument(
                engineVersion = activeRuntimeDocumentVersion,
                sourceExecutionId = document.sourceExecutionId,
                sourceStableSessionId = document.sourceStableSessionId,
            ),
        )
    }

    private fun canonicalAttemptStates(states: List<PlannedSetAttemptState>): List<PlannedSetAttemptState> = states.associateBy { it.logicalSetKey }.values.toList()

    private fun canonicalOverlays(overlays: List<ExerciseLoadOverlay>): List<ExerciseLoadOverlay> = overlays.associateBy { it.routineExerciseId }.values.toList()

    private fun ActiveWorkoutRuntimeDocument.matchesRoutineIdentity(
        profileId: String,
        routineId: String?,
        routineSessionId: String?,
    ): Boolean = this.profileId == profileId &&
        this.routineId == routineId &&
        this.routineSessionId == routineSessionId

    internal fun occurrenceLoadMultiplier(routineExerciseId: String): Float {
        val document = activeRuntimeDocument ?: return 1f
        val profile = (userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready)?.profile ?: return 1f
        val routine = coordinator._loadedRoutine.value ?: return 1f
        val routineId = coordinator.currentRoutineId ?: return 1f
        val routineSessionId = coordinator.currentRoutineSessionId ?: return 1f
        if (
            !document.matchesRoutineIdentity(profile.id, routineId, routineSessionId) ||
            routine.id != routineId ||
            routine.exercises.count { it.id == routineExerciseId } != 1 ||
            document.exerciseLoadOverlays.map { it.routineExerciseId }.distinct().size !=
            document.exerciseLoadOverlays.size
        ) {
            return 1f
        }
        return document.exerciseLoadOverlays
            .singleOrNull { it.routineExerciseId == routineExerciseId }
            ?.multiplier
            ?: 1f
    }

    internal fun resolveOccurrenceSetWeight(exercise: RoutineExercise, setIndex: Int): Float = RoutineSetWeightResolver(
        RoutineSetWeightRequest(
            exercise = exercise,
            setIndex = setIndex,
            currentPrKg = null,
            occurrenceMultiplier = occurrenceLoadMultiplier(exercise.id),
        ),
    )
    private val repFreshnessGate: RepNotificationFreshnessGate
        get() = executionGuard.repFreshnessGate

    val machineTeardownState: StateFlow<MachineTeardownState>
        get() = executionGuard.machineTeardownState

    internal fun currentExecutionLeaseForTest(): ExecutionLease = requireNotNull(executionGuard.currentLease)

    internal fun currentExecutionLeaseOrNull(): ExecutionLease? = executionGuard.currentLease

    /**
     * Issue #1394 merge-gate rework: test-only mirror of the production execution-facts
     * invalidation (the reset flow's `executionContext = null` after `executionGuard.invalidate`).
     * Used to prove the duplicate-boundary transition fails conservatively to manual readiness
     * when the outgoing applied configuration cannot be established — through the real
     * summary/rest transition seam, not the predicate alone.
     */
    internal fun clearExecutionFactsForTest() {
        executionContext = null
    }

    /**
     * Issue #1394 merge-gate rework: test-only read of the current execution's frozen
     * command-capture facts, used to assert the exact command inputs (reps, weights,
     * progression, rack snapshot, warmup, AMRAP) a set start captured for the trainer.
     */
    internal fun executionFactsForTest(): SetExecutionActivationFacts? = executionContext?.completionFacts

    internal fun claimedCompletion(lease: ExecutionLease): SetExecutionCompletion? = executionGuard.claimedCompletion(lease)

    internal var completionJobAttachCountForTest: Int = 0
        private set
    internal var lastInitialRestPlanInstallResultForTest: InitialRestPlanInstallResult? = null
        private set
    internal var afterDurableRestPlanClearForTest: (suspend () -> Unit)? = null
    internal var afterAcceptedRetryPlanConsumedForTest: (suspend () -> Unit)? = null
    internal var beforeAcceptedRetryGateCaptureForTest: (suspend () -> Unit)? = null
    internal var beforeAcceptedRetryPlanConsumeForTest: (suspend () -> Unit)? = null
    internal var beforeAcceptedRetryConfigAuthorityForTest: (suspend () -> Unit)? = null
    internal var afterAcceptedRetryFinalAuthorityForTest: (suspend () -> Unit)? = null
    internal var afterAcceptedRetryConfigSentForTest: (suspend () -> Unit)? = null
    internal var afterAcceptedRetryActivatedForTest: (suspend () -> Unit)? = null
    internal var beforeManualRetryRecoveryPublishForTest: (() -> Unit)? = null
    internal var afterManualRetryRecoveryClaimForTest: (() -> Unit)? = null
    internal var beforeManualRetryRecoveryCommitForTest: ((WorkoutParameters, Map<String, RackItemBehavior>) -> Unit)? = null
    internal var beforeRestoredNormalDispatchForTest: (() -> Unit)? = null
    internal var beforeRestoredOwnerCompareAndClearForTest: ((RestoredRuntimeOwnerToken) -> Unit)? = null
    internal var afterRestoredActionProfileAuthorityFailureForTest: (suspend () -> Unit)? = null
    internal var beforeRestoredRestTimerTickPublishForTest: (suspend (RestoredRuntimeOwnerToken, Int) -> Unit)? = null
    internal var afterRestoredRestTimerProfileAuthorityFailureForTest: (suspend () -> Unit)? = null
    internal var afterRestoredRestTimerZeroPublishForTest: (suspend (RestoredRuntimeOwnerToken) -> Unit)? = null
    internal var beforeRestoredRestTimerOwnerCompareAndClearForTest: ((RestoredRuntimeOwnerToken) -> Unit)? = null
    internal var afterRestoredRestTimerControlCaptureForTest: (suspend () -> Unit)? = null
    internal var afterCleanupDisposalBoundaryForTest: (() -> Unit)? = null
    internal var beforeCleanupGuardCloseForTest: (() -> Unit)? = null

    internal fun clearAcceptedRetryStartClaimForTest(): Boolean {
        val claim = acceptedRetryStartClaim.value ?: return false
        return acceptedRetryStartClaim.compareAndSet(claim, null)
    }
    internal var pendingResetStartInterceptorForTest: ((resume: () -> Unit) -> Unit)? = null
    internal var beforeExecutionBeginForTest: (() -> Unit)? = null
    internal var beforeQueuedSuccessorMachineConfigurationForTest: (() -> Unit)? = null
    internal var beforeMachineConfigurationClaimForTest: (suspend () -> Unit)? = null
    internal var beforeRestTransitionNavigationClaimForTest: (suspend () -> Unit)? = null
    internal var beforeRestTransitionNavigationResolutionForTest: (suspend () -> Unit)? = null
    internal var afterRestTransitionNavigationResolutionForTest: (suspend () -> Unit)? = null
    internal var onRestTransitionNavigationCacheReadForTest: (() -> Unit)? = null
    internal var onRestTransitionNavigationContextReadForTest: (() -> Unit)? = null
    internal var afterPersistedRestTimerClaimForTest: (suspend () -> Unit)? = null
    internal var beforePersistedRestTimerTickPublishForTest: (suspend () -> Unit)? = null
    internal var afterPersistedRestTimerProfileAuthorityFailureForTest: (suspend () -> Unit)? = null
    internal var beforePersistedRestTimerActionForTest: (suspend () -> Unit)? = null
    internal var afterPersistedRestTimerActionAuthorizationForTest: (suspend () -> Unit)? = null
    internal var afterResetCleanupTokenCaptureForTest: (() -> Unit)? = null
    internal var afterJustLiftResetPresentationForTest: (() -> Unit)? = null
    internal var recoveryPreparationCallsForTest: Int = 0
    internal var afterRuntimeResumeSelectionForTest: (suspend (RoutineResumeHandle.Persisted) -> Unit)? = null
    internal var beforeRestoredRuntimeOwnerPublicationForTest: (() -> Unit)? = null
    internal var beforeRestoredRoutineFlowPublicationForTest: (() -> Unit)? = null

    internal suspend fun resolveRestTransitionNavigationForTest(plan: RestTransitionPlan.NormalAdvance): Boolean = resolveNavigationOnce(plan) != null

    /**
     * Issue #1018: immutable view of the cached transition navigation for tests and the
     * terminal-summary predicate. `resolveRestTransitionNavigationForTest` returns only a
     * Boolean and cannot assert a successor rebind.
     */
    internal data class CachedTransitionNavigationSnapshot(
        val transitionId: String,
        val sourceExecutionId: String,
        val nextStep: Pair<Int, Int>?,
    )

    internal fun cachedTransitionNavigationSnapshot(): CachedTransitionNavigationSnapshot? =
        cachedTransitionNavigation?.let { cached ->
            CachedTransitionNavigationSnapshot(
                transitionId = cached.transitionId,
                sourceExecutionId = cached.sourceExecutionId,
                nextStep = cached.nextStep,
            )
        }

    /**
     * Issue #1428: the user's autoplay setting, except during a partner workout, where every
     * turn hands over through SetReady and starts on an explicit tap.
     */
    internal fun effectiveAutoplay(): Boolean =
        settingsManager.autoplayEnabled.value && coordinator.partnerPolicy?.suppressesAutoplay != true

    /**
     * Issue #1226: true while the session sits on a real loaded routine's terminal step —
     * the same inputs as [DefaultWorkoutSessionManager.isTerminalRoutineSummary] minus the
     * `SetSummary` state check. That state check cannot gate the pre-publish decision in
     * [handleSetCompletion]: the state is not `SetSummary` yet when the hold is decided.
     *
     * Successor source matches the predicate exactly: the cached transition snapshot's
     * `nextStep` when that cache belongs to the current rest-transition plan, else the live
     * successor query ([WorkoutFlowDelegate.getNextStepForRecovery] — the same
     * `RoutineFlowManager.getNextStep` the predicate uses, deliberately without the
     * action-navigation observation). Never flat-list position: a routine that ends in a
     * superset is terminal before its last flat-list entry.
     *
     * False for Just Lift, `temp_single_` routines and a `RoutineFlowState.Complete` flow,
     * so those sessions keep their existing summary behaviour (no hold exemption).
     */
    internal fun isTerminalRoutineStep(): Boolean {
        val routine = coordinator._loadedRoutine.value ?: return false
        // A missing successor is not evidence of a terminal set when the cursor is invalid.
        val currentExercise = routine.exercises.getOrNull(coordinator._currentExerciseIndex.value) ?: return false
        if (coordinator._currentSetIndex.value !in currentExercise.setReps.indices) return false
        if (routine.id.startsWith(DefaultWorkoutSessionManager.TEMP_SINGLE_EXERCISE_PREFIX)) return false
        if (coordinator._workoutParameters.value.isJustLift) return false
        if (coordinator._routineFlowState.value is RoutineFlowState.Complete) return false
        val delegate = flowDelegate ?: return false
        val cache = cachedTransitionNavigationSnapshot()
        val currentPlan = coordinator._restTransitionPlan.value
        val cacheMatchesCurrentPlan = cache != null &&
            currentPlan != null &&
            cache.transitionId == currentPlan.transitionId &&
            cache.sourceExecutionId == currentPlan.sourceExecutionId
        return if (cacheMatchesCurrentPlan) {
            cache.nextStep == null
        } else {
            delegate.getNextStepForRecovery(
                routine,
                coordinator._currentExerciseIndex.value,
                coordinator._currentSetIndex.value,
            ) == null
        }
    }

    internal fun activeRuntimeDocumentForTest(): ActiveWorkoutRuntimeDocument? = activeRuntimeDocument

    internal fun currentRestoredRuntimeOwnerForTest(): RestoredRuntimeOwnerToken? = restoredRuntimeOwner?.guardOwner

    internal fun currentRestoredAcceptedRetryPermissionOwnerForTest(): RestoredRuntimeOwnerToken? = (acceptedRetryPermission?.source as? AcceptedRetryPermissionSource.Restored)?.owner

    internal fun currentRestoredRestTimerOwnerForTest(): RestoredRuntimeOwnerToken? = restoredRestTimerOwnerRef.value?.guardOwner

    internal fun currentRestoredRestTimerJobForTest(): Job? = restoredRestTimerOwnerRef.value?.job

    internal fun currentRestoredRestTimerDeadlineElapsedRealtimeMsForTest(): Long? = restoredRestTimerOwnerRef.value?.monotonicDeadlineElapsedRealtimeMs

    internal fun mutateActiveRuntimeDocumentForTest(
        transform: (ActiveWorkoutRuntimeDocument) -> ActiveWorkoutRuntimeDocument,
    ) {
        val updated = transform(requireNotNull(activeRuntimeDocument))
        setActiveRuntimeDocument(updated)
        coordinator._restTransitionPlan.value = updated.restTransitionPlan
    }

    internal fun hasRetainedWorkoutExitSnapshotForTest(sessionId: String): Boolean = exitSnapshotStore.findBySessionId(sessionId) != null

    internal fun hasPendingTeardownReadyContinuationForTest(lease: ExecutionLease): Boolean = pendingTeardownReadyContinuation.value?.lease?.sameExecutionAs(lease) == true ||
        pendingResetStart.value?.owner?.lease?.sameExecutionAs(lease) == true

    internal fun discardTeardownReadyContinuationForTest(lease: ExecutionLease) {
        discardTeardownReadyContinuation(lease)
    }

    private val dangerZoneCountdownGate = DangerZoneCountdownGate()

    internal fun primeDangerZoneCountdownForTest(lease: ExecutionLease, startTimeMs: Long) {
        if (!executionGuard.isCurrent(lease)) return
        dangerZoneCountdownGate.tryPrime(lease, startTimeMs)
        if (!executionGuard.isCurrent(lease)) {
            dangerZoneCountdownGate.clear(lease)
        }
    }

    private fun consumeDangerZoneCountdownOverride(lease: ExecutionLease): Long? = dangerZoneCountdownGate.consume(lease)

    private fun clearDangerZoneCountdownOverride(lease: ExecutionLease) {
        dangerZoneCountdownGate.clear(lease)
    }

    private fun ExecutionLease.sameExecutionAs(other: ExecutionLease): Boolean = executionId == other.executionId && sessionId == other.sessionId

    private fun installBiomechanicsContext(lease: ExecutionLease): Boolean {
        val context = ExecutionBiomechanicsContext(
            lease = lease,
            engine = BiomechanicsEngine(
                coordinator.vbtRuntimeSettings.value.velocityLossThresholdPercent,
            ),
        )
        // Issue #1392: arm the power-loss target with the config frozen for this set, and drop
        // monitor reads journalled before it so no earlier movement can be measured as an attempt.
        val powerConfig = powerLossConfigFor(lease)
        if (powerConfig != null) {
            context.powerLoss.arm(powerConfig)
            powerLossControlSource.drainObservations()
        }
        val initialHud = when {
            powerConfig != null -> context.powerLoss.hudState(completedRepCount = 0, endingSet = false)
            lease.powerFallbackReason != null -> PowerLossHudState(fallbackReason = lease.powerFallbackReason)
            else -> PowerLossHudState()
        }
        return executionGuard.commitIfCurrent(lease) {
            biomechanicsContext.value = context
            coordinator.installBiomechanicsEngine(context.engine)
            // Issue #1392 SD6 set-boundary rule: the live power panel belongs to
            // exactly one set. Installing a new set's context starts its HUD
            // clean — a frozen `Ending set…`/attempt panel from the previous set
            // must never render under the next set's headers.
            coordinator.setPowerLossHud(initialHud)
        }
    }

    /**
     * Issue #1392: the power-loss config for [lease], or null when the set's frozen plan is not
     * POWER. Threshold and streak facts come from the per-exercise runtime config; the cap,
     * saved nominal and warm-up bound are the frozen plan's, so HUD, policy and evidence read
     * the same facts the packet, counter and freshness gate used (SD3/SD4).
     */
    private fun powerLossConfigFor(lease: ExecutionLease): PowerLossConfig? {
        val plan = lease.targetPlan?.takeIf { it.targetMode == TargetMode.POWER } ?: return null
        val runtime = coordinator.powerLossRuntimeSettings.value
        return runtime.toConfig().copy(
            targetMode = plan.targetMode,
            maxWorkingReps = plan.maxWorkingReps ?: runtime.maxWorkingReps,
            savedNominalReps = plan.nominalReps,
        )
    }

    private fun biomechanicsContextFor(lease: ExecutionLease): ExecutionBiomechanicsContext? = biomechanicsContext.value?.takeIf { it.lease.sameExecutionAs(lease) }

    private fun resetBiomechanicsContext(lease: ExecutionLease) {
        val context = biomechanicsContextFor(lease) ?: return
        val resetWhileCurrent = executionGuard.commitIfCurrent(lease) {
            if (biomechanicsContext.value === context) {
                context.velocityThresholdAlertEmitted = false
                context.verbalEncouragementEmitted = false
                context.consecutiveThresholdReps = 0
                context.powerLoss.reset()
                coordinator.resetBiomechanicsEngine(context.engine)
                // SD6: clear the live power panel at set teardown so the frozen
                // `Ending set…`/attempt facts end with the completed transition
                // and never leak into the next set's HUD.
                coordinator.setPowerLossHud(PowerLossHudState())
            }
        }
        if (!resetWhileCurrent) {
            // The engine is execution-local. An identity-checked reset cannot touch a newer engine.
            context.velocityThresholdAlertEmitted = false
            context.verbalEncouragementEmitted = false
            context.consecutiveThresholdReps = 0
            context.powerLoss.reset()
            coordinator.resetBiomechanicsEngine(context.engine)
            // The coordinator HUD is shared across executions: clear it only when
            // no newer set's context owns it (same identity rule as above).
            if (biomechanicsContext.value === context) {
                coordinator.setPowerLossHud(PowerLossHudState())
            }
        }
    }

    private fun detachBiomechanicsContext(lease: ExecutionLease) {
        val context = biomechanicsContextFor(lease) ?: return
        if (!biomechanicsContext.compareAndSet(context, null)) return
        coordinator.detachBiomechanicsEngine(
            expected = context.engine,
            replacement = BiomechanicsEngine(
                coordinator.vbtRuntimeSettings.value.velocityLossThresholdPercent,
            ),
        )
    }

    private fun hasActiveBiomechanicsJobs(lease: ExecutionLease): Boolean =
        biomechanicsContextFor(lease)?.activeRepJobs?.hasUnfinishedJobs() == true

    private suspend fun awaitBiomechanicsJobs(lease: ExecutionLease) {
        biomechanicsContextFor(lease)?.activeRepJobs?.awaitCompletion()
    }

    private fun dispatchWorkoutComplete(eventLease: ExecutionLease, event: RepEvent) {
        if (executionGuard.isCurrent(eventLease) && coordinator._workoutState.value is WorkoutState.Active) {
            // Issue #703: Merge the counter flush with any already-published or
            // event-carried count so a lagging StateFlow cannot persist N-1, and a
            // lagging counter cannot clobber a completed count of N.
            coordinator._repCount.value = mergedWorkoutCompleteRepCount(
                published = coordinator._repCount.value,
                counter = repCounter.getRepCount(),
                event = event,
            )
            Logger.d("WORKOUT_COMPLETE event received - triggering immediate set completion")
            handleSetCompletion(eventLease, repTargetEndReason(eventLease))
        }
    }

    // A POWER set's rep counter only reaches its max-reps backstop, never a nominal rep target,
    // whether the machine frame carries the cap (finite identity) or the app enforces it.
    private fun repTargetEndReason(lease: ExecutionLease): SetEndReason =
        if (lease.targetPlan?.targetMode == TargetMode.POWER) {
            SetEndReason.MAX_REPS_BACKSTOP
        } else {
            SetEndReason.TARGET_REPS_REACHED
        }

    internal fun isCurrentExecution(lease: ExecutionLease): Boolean = executionGuard.isCurrent(lease)

    private inline fun ifCurrent(
        lease: ExecutionLease,
        transition: String,
        block: () -> Unit,
    ) {
        if (executionGuard.isCurrent(lease)) {
            block()
        } else {
            logSuppressedStateWrite(lease, transition)
        }
    }

    private fun hasCurrentAuthority(lease: ExecutionLease, transition: String): Boolean {
        var current = false
        ifCurrent(lease, transition) { current = true }
        return current
    }

    private fun hasExpectedAuthority(lease: ExecutionLease?, transition: String): Boolean = lease == null || hasCurrentAuthority(lease, transition)

    private fun hasAutoStartAuthority(expectedLease: ExecutionLease?, transition: String): Boolean {
        if (expectedLease != null) return hasCurrentAuthority(expectedLease, transition)
        return executionGuard.currentLease == null
    }

    private fun logSuppressedStateWrite(lease: ExecutionLease, transition: String) {
        logExecutionEvent(
            LogEventType.WORKOUT_EXECUTION,
            "executionId=${lease.executionId},sessionId=${lease.sessionId}," +
                "transition=suppressed,attempted=$transition",
        )
    }

    private fun launchCompletionJob(
        lease: ExecutionLease,
        block: suspend CoroutineScope.() -> Unit,
    ) {
        if (!hasCurrentAuthority(lease, "completion_job_attach")) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } finally {
                executionGuard.clearCompletionJobIfOwned(lease)
                settleRemotePresentation(lease.sessionId)
            }
        }
        if (executionGuard.attachCompletionJob(lease, job)) {
            completionJobAttachCountForTest++
            job.start()
        } else {
            job.cancel()
        }
    }

    private fun launchPresentationContinuation(
        lease: ExecutionLease?,
        onNoLeaseFailure: ((Throwable) -> Unit)? = null,
        block: suspend CoroutineScope.() -> Unit,
    ) {
        if (lease == null) {
            scope.launch(block = block).invokeOnCompletion { cause -> if (cause != null) onNoLeaseFailure?.invoke(cause) }
        } else {
            launchCompletionJob(lease, block)
        }
    }

    private fun logExecutionEvent(eventType: String, details: String) {
        connectionLogRepository.info(eventType, "Workout execution transition", details = details)
    }

    private fun logTeardownElapsed(lease: ExecutionLease, reason: TeardownReason, elapsedMs: Long) {
        logExecutionEvent(
            LogEventType.WORKOUT_TEARDOWN,
            "executionId=${lease.executionId},sessionId=${lease.sessionId},reason=$reason,elapsedMs=$elapsedMs",
        )
    }

    private fun beginMachineTeardown(
        lease: ExecutionLease,
        reason: TeardownReason,
        attempt: Int = 1,
        afterReady: (() -> Unit)? = null,
    ): Boolean {
        if (!lease.requiresMachine) {
            if (!executionGuard.isCurrent(lease)) return false
            executionGuard.releaseQueuedSuccessorSetup(lease)
            afterReady?.invoke()
            return true
        }
        val request = DeferredMachineConfigurationTeardown(
            lease = lease,
            reason = reason,
            attempt = attempt,
            afterReady = afterReady,
        )
        if (!deferredMachineConfigurationTeardown.compareAndSet(null, request)) return false
        return when (executionGuard.requestTeardown(lease, attempt)) {
            MachineTeardownClaimResult.Begun -> {
                deferredMachineConfigurationTeardown.compareAndSet(request, null)
                launchClaimedMachineTeardown(request)
                true
            }

            MachineTeardownClaimResult.DeferredUntilConfigurationCompletes -> true

            MachineTeardownClaimResult.Rejected -> {
                deferredMachineConfigurationTeardown.compareAndSet(request, null)
                false
            }
        }
    }

    private fun launchClaimedMachineTeardown(request: DeferredMachineConfigurationTeardown) {
        val afterReady = request.afterReady
        if (afterReady != null) {
            pendingTeardownReadyContinuation.value = PendingTeardownReadyContinuation(request.lease, afterReady)
        } else {
            discardTeardownReadyContinuation(request.lease)
        }
        launchMachineTeardownReset(request.lease, request.reason)
    }

    private fun takeDeferredMachineConfigurationTeardown(
        lease: ExecutionLease,
    ): DeferredMachineConfigurationTeardown? {
        while (true) {
            val pending = deferredMachineConfigurationTeardown.value ?: return null
            if (!pending.lease.sameExecutionAs(lease)) return null
            if (deferredMachineConfigurationTeardown.compareAndSet(pending, null)) return pending
        }
    }

    private fun launchMachineTeardownReset(
        lease: ExecutionLease,
        reason: TeardownReason,
    ) {
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val startedAt = elapsedRealtimeProvider()
            var failureReason: TeardownFailureReason? = null
            try {
                withTimeout(BleConstants.GATT_OPERATION_TIMEOUT_MS) {
                    bleRepository.stopWorkout().getOrThrow()
                }
                if (bleRepository.connectionState.value !is ConnectionState.Connected) {
                    failureReason = TeardownFailureReason.DISCONNECTED
                }
            } catch (error: TimeoutCancellationException) {
                failureReason = TeardownFailureReason.TIMED_OUT
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failureReason = TeardownFailureReason.RESET_FAILED
            } finally {
                // A stale teardown must not stop polling that a newer execution
                // has already re-armed. Teardown cleanup is lease-owned too.
                if (executionGuard.isCurrent(lease)) {
                    bleRepository.stopPolling()
                }
                executionGuard.clearTeardownJobIfOwned(lease)
                logTeardownElapsed(lease, reason, elapsedRealtimeProvider() - startedAt)
            }
            if (failureReason != null) {
                executionGuard.markRecoveryRequired(lease, failureReason)
            } else {
                // #782: the set ended through a successful RESET while still connected, so its
                // hidden arm row is resolved while this lease still owns the teardown, i.e. before
                // the guard publishes Ready and before any successor start or continuation runs.
                if (executionGuard.captureMachineTeardownLease()?.sameExecutionAs(lease) == true) {
                    withContext(NonCancellable) {
                        machineSafetyCoordinator?.resolveArmedExecution(lease.executionId)
                    }
                }
                val ready = executionGuard.markTeardownReady(lease)
                if (ready) {
                    val resetOwner = resetMachineTeardownOwner.value
                        ?.takeIf { it.lease.sameExecutionAs(lease) }
                    if (resetOwner != null && resetMachineTeardownOwner.compareAndSet(resetOwner, null)) {
                        takePendingResetStart(resetOwner)?.let { pending ->
                            val resume = { startPendingResetSuccessor(pending) }
                            pendingResetStartInterceptorForTest?.invoke(resume) ?: resume()
                        }
                    }
                    takeTeardownReadyContinuation(lease)?.invoke()
                    if (executionGuard.isCurrent(lease)) {
                        scope.launch { tryStartCurrentAcceptedRetryLive() }
                    }
                } else {
                    discardTeardownReadyContinuation(lease)
                }
            }
        }
        if (executionGuard.attachTeardownJob(lease, job)) {
            job.start()
        } else {
            job.cancel()
        }
    }

    private fun launchRestoredMachineTeardownReset(guardOwner: RestoredRuntimeOwnerToken) {
        val job = scope.launch(start = CoroutineStart.LAZY) {
            var failureReason: TeardownFailureReason? = null
            try {
                withTimeout(BleConstants.GATT_OPERATION_TIMEOUT_MS) {
                    bleRepository.stopWorkout().getOrThrow()
                }
                if (bleRepository.connectionState.value !is ConnectionState.Connected) {
                    failureReason = TeardownFailureReason.DISCONNECTED
                }
            } catch (error: TimeoutCancellationException) {
                failureReason = TeardownFailureReason.TIMED_OUT
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                failureReason = TeardownFailureReason.RESET_FAILED
            } finally {
                bleRepository.stopPolling()
                executionGuard.clearRestoredTeardownJobIfOwned(guardOwner, currentCoroutineContext()[Job] ?: return@launch)
            }
            if (failureReason != null) {
                executionGuard.markRestoredRecoveryRequired(guardOwner, failureReason)
            } else {
                if (executionGuard.markRestoredTeardownReady(guardOwner)) {
                    clearRestoredTeardownRetryOwnerIfOwned(guardOwner)
                    scope.launch { tryStartCurrentAcceptedRetryRestored(guardOwner) }
                }
            }
        }
        if (executionGuard.attachRestoredTeardownJob(guardOwner, job)) {
            job.start()
        } else {
            job.cancel()
        }
    }

    private fun takeTeardownReadyContinuation(lease: ExecutionLease): (() -> Unit)? {
        while (true) {
            val pending = pendingTeardownReadyContinuation.value ?: return null
            if (!pending.lease.sameExecutionAs(lease)) return null
            if (pendingTeardownReadyContinuation.compareAndSet(pending, null)) return pending.callback
        }
    }

    private fun discardTeardownReadyContinuation(lease: ExecutionLease) {
        while (true) {
            val pending = pendingTeardownReadyContinuation.value ?: return
            if (!pending.lease.sameExecutionAs(lease)) return
            if (pendingTeardownReadyContinuation.compareAndSet(pending, null)) return
        }
    }

    private fun takePendingResetStart(owner: ResetMachineTeardownOwner): PendingResetStart? {
        while (true) {
            val pending = pendingResetStart.value ?: return null
            if (pending.owner != owner) return null
            if (pendingResetStart.compareAndSet(pending, null)) return pending
        }
    }

    private fun supersedePendingResetStart() {
        while (true) {
            val pending = pendingResetStart.value ?: return
            if (pendingResetStart.compareAndSet(pending, null)) return
        }
    }

    private fun captureExternalCommandInputStamp(): ExternalCommandInputStamp? {
        val contextBefore = userProfileRepository.activeProfileContext.value
        val ready = contextBefore as? ActiveProfileContext.Ready
            ?: return null
        val profileBackedRack = equipmentRackRepository is ProfileEquipmentRackRepository
        val profileRackItems = ready.preferences.rack.value.items.toList()
        val repositoryRackItems = if (profileBackedRack) {
            profileRackItems
        } else {
            equipmentRackRepository.rackItems.value.toList()
        }
        val contextAfter = userProfileRepository.activeProfileContext.value
        val readyAfter = contextAfter as? ActiveProfileContext.Ready ?: return null
        val repositoryRackItemsAfter = if (profileBackedRack) {
            readyAfter.preferences.rack.value.items.toList()
        } else {
            equipmentRackRepository.rackItems.value.toList()
        }
        if (contextBefore != contextAfter || repositoryRackItems != repositoryRackItemsAfter) return null
        return ExternalCommandInputStamp(
            profileId = ready.profile.id,
            profileRackItems = profileRackItems,
            profileRackMetadata = ready.preferences.rack.metadata,
            repositoryRackItems = repositoryRackItems,
        )
    }

    private fun captureQueuedStartCandidate(): QueuedStartCandidate? {
        val externalCommandInputStamp = captureExternalCommandInputStamp() ?: return null
        val loadedRoutine = coordinator._loadedRoutine.value
        val isTrackedRoutine = loadedRoutine != null &&
            !loadedRoutine.id.startsWith(DefaultWorkoutSessionManager.TEMP_SINGLE_EXERCISE_PREFIX)
        val routineContextIsCoherent = if (isTrackedRoutine) {
            loadedRoutine.profileId == externalCommandInputStamp.profileId &&
                coordinator.currentRoutineId == loadedRoutine.id &&
                coordinator.currentRoutineName == loadedRoutine.name &&
                !coordinator.currentRoutineSessionId.isNullOrBlank()
        } else {
            coordinator.currentRoutineId == null &&
                coordinator.currentRoutineName == null &&
                coordinator.currentRoutineSessionId == null
        }
        if (!routineContextIsCoherent) return null
        val exerciseIndex = coordinator._currentExerciseIndex.value
        val exercise = loadedRoutine?.exercises?.getOrNull(exerciseIndex)
        val params = coordinator._workoutParameters.value.let { current ->
            current.copy(activeRackItemIds = current.activeRackItemIds.toList())
        }
        return QueuedStartCandidate(
            profileId = externalCommandInputStamp.profileId,
            loadedRoutineId = loadedRoutine?.id,
            routineId = coordinator.currentRoutineId,
            routineSessionId = coordinator.currentRoutineSessionId,
            routineName = coordinator.currentRoutineName,
            cycleId = coordinator.activeCycleId,
            cycleDayNumber = coordinator.activeCycleDayNumber,
            routineExercise = exercise,
            selectedExerciseId = params.selectedExerciseId,
            exerciseIndex = exerciseIndex,
            setIndex = coordinator._currentSetIndex.value,
            warmupSetIndex = coordinator._currentWarmupSetIndex.value,
            requiresMachine = exercise?.exercise?.isBodyweight != true,
            workoutParameters = params,
            activeRackItemIds = coordinator._activeRackItemIds.value.toList(),
            activeRackBehaviorOverrides = coordinator._activeRackBehaviorOverrides.value.toMap(),
            externalCommandInputStamp = externalCommandInputStamp,
        )
    }

    private fun queuedStartIdentityStillCurrent(candidate: QueuedStartCandidate): Boolean {
        val current = captureQueuedStartCandidate() ?: return false
        return current.copy(workoutParameters = candidate.workoutParameters) == candidate
    }

    private fun startPendingResetSuccessor(pending: PendingResetStart) {
        startWorkoutInternal(
            skipCountdown = pending.skipCountdown,
            isJustLiftMode = pending.isJustLiftMode,
            retryRequest = null,
            queuedSuccessorToken = pending.successorToken,
            queuedStartCandidate = pending.candidate,
        )
    }

    fun retryMachineTeardown() {
        if (bleRepository.connectionState.value !is ConnectionState.Connected) return
        val restoredOwner = restoredRuntimeOwner?.guardOwner ?: restoredTeardownRetryOwner
        if (restoredOwner != null) {
            val restoredAttempt = executionGuard.beginRestoredRecoveryAttempt(restoredOwner)
            if (restoredAttempt != null) {
                launchRestoredMachineTeardownReset(restoredAttempt.owner)
                return
            }
            if (executionGuard.isRestoredRuntimeCurrent(restoredOwner)) return
        }
        val recoveryAttempt = executionGuard.beginRecoveryAttempt() ?: return
        launchMachineTeardownReset(
            lease = recoveryAttempt.lease,
            reason = TeardownReason.RECOVERY,
        )
    }

    internal fun requestTeardownForTransition(
        reason: TeardownReason,
        afterReady: () -> Unit,
    ): Boolean = requestTeardownForTransition(executionGuard.currentLease, reason, afterReady)

    internal fun requestTeardownForTransition(
        expectedLease: ExecutionLease?,
        reason: TeardownReason,
        afterReady: () -> Unit,
    ): Boolean {
        if (expectedLease == null) {
            if (executionGuard.currentLease != null) return false
            if (executionGuard.machineTeardownState.value is MachineTeardownState.Ready) {
                afterReady()
                return true
            }
            return false
        }
        if (!hasCurrentAuthority(expectedLease, "transition_request_$reason")) return false
        if (!expectedLease.requiresMachine) {
            return beginMachineTeardown(expectedLease, reason, afterReady = afterReady)
        }
        if (executionGuard.machineTeardownState.value !is MachineTeardownState.Ready) {
            logSuppressedStateWrite(expectedLease, "transition_successor_$reason")
            return false
        }
        return beginMachineTeardown(expectedLease, reason, afterReady = afterReady)
    }

    /**
     * Delegate interface for operations that require routine navigation or
     * cross-cutting orchestration from DWSM.
     */
    internal interface WorkoutFlowDelegate {
        /** Whether a still-current routine replacement is awaiting publication. */
        fun hasCurrentRoutineReplacement(): Boolean

        /** Load a routine by object (delegates to RoutineFlowManager) */
        fun loadRoutine(routine: Routine)

        /** Suspend until routine load and PR weight resolution complete */
        suspend fun loadRoutineAsync(routine: Routine): Boolean

        /** Suspend and publish only while the originating Resume UI action remains current. */
        suspend fun loadRoutineForResumeAsync(
            routine: Routine,
            launchOrigin: RoutineLaunchOrigin,
            cycleId: String?,
            cycleDayNumber: Int?,
            reportUnavailable: Boolean = false,
            publicationStillCurrent: () -> Boolean,
        ): Boolean

        fun publishRecoveredRunStart(preparation: RoutineRecoveryPreparation, commit: (() -> Unit) -> Boolean): Boolean = false
        /** Resolve cold-recovery inputs without publishing coordinator state. */
        suspend fun prepareRoutineForRecovery(
            routine: Routine,
            exerciseIndex: Int,
            setIndex: Int,
            launchOrigin: RoutineLaunchOrigin,
            cycleId: String?,
            cycleDayNumber: Int?,
            publicationStillCurrent: suspend () -> Boolean,
            publishWeightFailure: suspend (RoutineWeightFailure?) -> Boolean,
            runtime: ActiveWorkoutRuntimeDocument? = null,
        ): RoutineRecoveryPreparation?

        /** Enter SetReady screen for a specific exercise/set */
        fun enterSetReady(exerciseIndex: Int, setIndex: Int)

        /** Enter SetReady screen with recovery-adjusted weight/reps */
        fun enterSetReadyWithAdjustments(exerciseIndex: Int, setIndex: Int, adjustedWeight: Float, adjustedReps: Int)

        /** Skip the current exercise and move to the next available routine step in SetReady */
        fun skipCurrentExerciseAndEnterNextStep(): Boolean

        /** Show routine complete screen */
        fun showRoutineComplete()

        /** Get current exercise from loaded routine */
        fun getCurrentExercise(): RoutineExercise?

        /** Get next step without triggering an action-navigation observation. */
        fun getNextStepForRecovery(routine: Routine, exerciseIndex: Int, setIndex: Int): Pair<Int, Int>?

        /**
         * Issue #1428: the routine's own next step, ignoring partner turns that repeat a step.
         * Never an action-navigation observation.
         */
        fun getRoutineNextStep(routine: Routine, exerciseIndex: Int, setIndex: Int): Pair<Int, Int>? =
            getNextStepForRecovery(routine, exerciseIndex, setIndex)

        /** Get next step in routine navigation */
        fun getNextStep(routine: Routine, exerciseIndex: Int, setIndex: Int): Pair<Int, Int>?

        /**
         * Issue #572: detect whether two routine entries refer to the same physical
         * exercise (matched on name + non-null id). Used by [ActiveSessionEngine] to
         * detect "same-exercise continuations" where adjacent entries are the same
         * movement with a mode change between them (e.g. "Sumo Belt Squat 2x8 OldSchool"
         * followed by "Sumo Belt Squat 1x8 TUT").
         */
        fun isSameExercise(a: RoutineExercise, b: RoutineExercise): Boolean

        /** Check if currently in a superset */
        fun isInSuperset(): Boolean

        /** Calculate next exercise name for rest timer display */
        fun calculateNextExerciseName(isSingleExercise: Boolean, currentExercise: RoutineExercise?, routine: Routine?): String?

        /** Calculate if this is the last exercise */
        fun calculateIsLastExercise(isSingleExercise: Boolean, currentExercise: RoutineExercise?, routine: Routine?): Boolean

        /** Clear cycle context */
        fun clearCycleContext()

        /**
         * Seed rack selection for the target exercise (defaults or cleared).
         * Called when autoplay advances across exercises without entering SetReady.
         */
        fun seedRackSelectionForExercise(exerciseIndex: Int)

        /** Proceed from summary with the immutable execution completion that owns this transition. */
        fun proceedFromSummary(completion: SetExecutionCompletion)
    }

    /**
     * Flow delegate for operations that need routine navigation.
     * Set by DWSM after construction.
     */
    internal var flowDelegate: WorkoutFlowDelegate? = null

    /** Detector for identifying rep phase boundaries from position data */
    private val repBoundaryDetector = RepBoundaryDetector()

    /** Issue #237: Motion-triggered set start detector (reused across sets) */
    private val motionStartDetector = MotionStartDetector()
    private var motionStartListenerJob: Job? = null

    // Issue #649 defer deadline: moved to WorkoutCoordinator (F7, stall-detection
    // audit) so RoutineFlowManager reset paths can clear it too.

    // ===== Init Block: Workout-Related Collectors (moved from DWSM) =====

    init {
        scope.launch {
            bleRepository.connectionState.collect { state ->
                observeOldSchoolFastLoadConnection(state)
            }
        }

        // Collectors #3-8 (workout lifecycle collectors).
        // Collectors #1-2 are in RoutineFlowManager (constructed before ActiveSessionEngine).

        scope.launch {
            userProfileRepository.activeProfileContext.collect { context ->
                val ready = context as? ActiveProfileContext.Ready ?: return@collect
                val candidate = runtimeCleanupCandidateRef.value
                if (candidate != null && candidate.document.profileId != ready.profile.id) {
                    beginTrackedRuntimeCleanup(
                        reason = RuntimeCleanupReason.PROFILE_CHANGED,
                        candidate = candidate,
                    )
                }
                exitProfileMismatchedPresentationIfCurrent(ready.profile.id)
            }
        }

        // #3: Hook up RepCounter
        repCounter.onRepEvent = repEvent@{ event ->
            val eventLease = executionGuard.currentLease ?: return@repEvent
            // Issue #182 / AUD-029: Evaluate WORKOUT_COMPLETE deferral synchronously before
            // scope.launch so neither StandardTestDispatcher nor multi-threaded dispatchers can
            // outrun rep boundary timestamps, scoring, or final-rep biomechanics job launch.
            if (event.type == RepType.WORKOUT_COMPLETE && deferringWorkoutCompleteForRepNotification) {
                deferredWorkoutCompleteEvent = eventLease to event
                return@repEvent
            }
            scope.launch {
                if (!executionGuard.isCurrent(eventLease)) return@launch
                val timing = coordinator._workoutParameters.value.repCountTiming
                val params = coordinator._workoutParameters.value
                // Issue #1357: correlate workout-side decisions with the iOS collector/native
                // audio trace. This is a snapshot, not proof that a cue was emitted or heard.
                try {
                    val audioLogs = ConnectionLogRepository.instance
                    if (audioLogs.isEnabled.value) {
                        val prefs = settingsManager.userPreferences.value
                        audioLogs.debug(
                            LogEventType.WORKOUT_AUDIO,
                            "rep-event",
                            details = "type=${event.type} warmup=${event.warmupCount} working=${event.workingCount} " +
                                "timing=$timing repSound=${prefs.repSoundEnabled} " +
                                "repVoice=${prefs.audioRepCountEnabled} " +
                                "subscribers=${coordinator._hapticEvents.subscriptionCount.value}",
                            tag = "ActiveSessionEngine",
                        )
                    }
                } catch (_: Exception) {
                    // Diagnostic collection must not interrupt workout processing.
                }
                when (event.type) {
                    RepType.WORKING_PENDING -> {
                        // TOP timing: announce rep number at concentric peak
                        if (timing == RepCountTiming.TOP) {
                            val repNumber = event.workingCount + 1 // PENDING has pre-increment count
                            val prefs = settingsManager.userPreferences.value
                            workingRepCueEvents(prefs, params, repNumber).forEach {
                                coordinator._hapticEvents.emit(it)
                            }
                        }
                        // BOTTOM timing: silent grey preview only, no announcement
                    }

                    RepType.WORKING_COMPLETED -> {
                        // BOTTOM timing: announce at eccentric valley (traditional)
                        if (timing == RepCountTiming.BOTTOM) {
                            val prefs = settingsManager.userPreferences.value
                            workingRepCueEvents(prefs, params, event.workingCount).forEach {
                                coordinator._hapticEvents.emit(it)
                            }
                        }
                        // TOP timing: already announced on PENDING, no double-announce
                    }

                    RepType.WARMUP_COMPLETED -> {
                        // Issue #100: Gate warmup rep sound by repSoundEnabled preference
                        warmupRepCueEvent(settingsManager.userPreferences.value)?.let {
                            coordinator._hapticEvents.emit(it)
                        }
                    }

                    RepType.WARMUP_COMPLETE -> {
                        // Issue #531: single clean transition tone. Previously also emitted
                        // WARMUP_TO_WORKING, which maps to the same `beepboop` file on both
                        // platforms -> a stacked double-tone heard mid-set. The WARMUP_TO_WORKING
                        // enum + sound mappings remain (used by HapticEventAudioTest and the
                        // Android routing guard) but are no longer emitted from the rep-event path.
                        coordinator._hapticEvents.emit(HapticEvent.WARMUP_COMPLETE)
                    }

                    RepType.WORKOUT_COMPLETE -> {
                        // Note: WORKOUT_COMPLETE sound removed - WORKOUT_END in handleSetCompletion
                        // provides sufficient feedback, and celebration sounds (PR/badge) may also play.
                        // Playing both was causing multiple sounds to fire at once (sound stacking bug).
                        dispatchWorkoutComplete(eventLease, event)
                    }
                }
            }
        }

        // #4: Handle activity state collector for auto-start functionality
        scope.launch {
            // handleState is a StateFlow — use try-catch in collect body (SharedFlow.catch is no-op)
            bleRepository.handleState.collect { activityState ->
                try {
                    val params = coordinator._workoutParameters.value
                    val currentState = coordinator._workoutState.value
                    val currentLease = executionGuard.currentLease
                    if (activityState == HandleState.Moving &&
                        currentLease?.activationCutoverTimestampMs != null &&
                        executionGuard.isCurrent(currentLease)
                    ) {
                        repFreshnessGate.observeMovement(currentLease)
                    }
                    val isIdle = currentState is WorkoutState.Idle
                    val isSummaryAndJustLift = currentState is WorkoutState.SetSummary && params.isJustLift

                    // Handle auto-START when Idle and waiting for handles
                    // Also allow auto-start from SetSummary if in Just Lift mode (interrupting to start next set)
                    if (params.useAutoStart && (isIdle || isSummaryAndJustLift)) {
                        when (activityState) {
                            HandleState.Grabbed -> {
                                Logger.d("Handles grabbed! Starting auto-start timer (State: ${coordinator._workoutState.value})")
                                startAutoStartTimer(currentLease)
                            }

                            HandleState.Moving -> {
                                // Moving = position extended but no velocity yet
                                // Don't start countdown yet, but also don't cancel if already running
                            }

                            HandleState.Released -> {
                                Logger.d("Handles released! Canceling auto-start timer")
                                cancelAutoStartTimer()
                            }

                            HandleState.WaitingForRest -> {
                                cancelAutoStartTimer()
                            }
                        }
                    }

                    // F8 (Issue #649 follow-up, stall-detection audit): releasing the
                    // handles during the verbal-cue defer window proves the set is over —
                    // let the auto-stop paths resume immediately instead of waiting out
                    // the 30s window. Transient blips can't instantly end a set: the
                    // stall/position countdowns still need their own 2.5-5s to fire.
                    if (currentState is WorkoutState.Active &&
                        activityState == HandleState.Released &&
                        coordinator.deferAutoStopDeadlineMs != 0L
                    ) {
                        Logger.d("Handles released during verbal-cue defer window - clearing defer deadline")
                        coordinator.deferAutoStopDeadlineMs = 0L
                    }

                    // Handle auto-STOP when Active in Just Lift mode and handles released.
                    // Warmup/ROM gate: auto-stop must remain disabled until warmup is complete.
                    if (params.isJustLift && currentState is WorkoutState.Active) {
                        if (!isWarmupGateOpenForAutoStop()) {
                            resetAutoStopTimer()
                        } else if (activityState == HandleState.Released) {
                            Logger.d("Just Lift: Handles RELEASED - starting auto-stop timer")
                            if (coordinator.autoStopStartTime == null) {
                                coordinator.autoStopStartTime = currentTimeMillis()
                                Logger.d("Auto-stop timer STARTED (Just Lift) - handles released")
                            }
                        } else if (activityState == HandleState.Grabbed || activityState == HandleState.Moving) {
                            resetAutoStopTimer()
                        }
                    }

                    // Track handle activity state for UI
                    coordinator.currentHandleState = activityState
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    Logger.e(e) { "handleState collector error" }
                }
            }
        }

        // #5: Issue #98: Deload event collector for firmware-based auto-stop detection
        scope.launch {
            bleRepository.deloadOccurredEvents
                .catch { e -> Logger.e(e) { "deloadOccurredEvents collector error" } }
                .collect {
                    val params = coordinator._workoutParameters.value
                    val currentState = coordinator._workoutState.value

                    if (params.stallDetectionEnabled && currentState is WorkoutState.Active) {
                        // Echo levels are defined by the firmware's deload window (e.g. HARDER =
                        // deload after 1.25s below 40 mm/s — Issue #553), so DELOAD_OCCURRED fires
                        // routinely mid-set as the athlete fatigues. It is NOT a cable-release
                        // signal in Echo mode and must never arm the auto-stop stall timer.
                        if (params.isEchoMode) {
                            Logger.d("DELOAD_OCCURRED ignored - Echo mode (deload windows define Echo levels)")
                            return@collect
                        }
                        if (!isWarmupGateOpenForAutoStop()) {
                            Logger.d("DELOAD_OCCURRED ignored - warmup/ROM not established yet")
                            return@collect
                        }
                        val repCount = coordinator._repCount.value
                        if (shouldDeferStandardSetStall(params, repCount)) {
                            Logger.d(
                                "DELOAD_OCCURRED ignored - standard set stall guard " +
                                    "(workingReps=${repCount.workingReps}, pending=${repCount.hasPendingRep})",
                            )
                            resetStallTimer()
                            return@collect
                        }
                        if (!shouldEnableAutoStop(params)) return@collect
                        Logger.d("DELOAD_OCCURRED: Machine detected cable release - starting auto-stop timer")

                        val hasMeaningfulRange = repCounter.hasMeaningfulRange(WorkoutCoordinator.MIN_RANGE_THRESHOLD)
                        val inGrace = isInAmrapStartupGrace(hasMeaningfulRange)

                        if (coordinator.stallStartTime == null && !inGrace) {
                            coordinator.stallStartTime = currentTimeMillis()
                            coordinator.isCurrentlyStalled = true
                            coordinator.stallArmedByDeload = true
                            Logger.d("Auto-stop stall timer STARTED via DELOAD_OCCURRED flag")
                        } else if (coordinator.stallStartTime != null && !inGrace) {
                            // F4: a real deload is the stronger signal — upgrade a
                            // velocity-armed countdown so the retracting cables
                            // (position -> 0) don't cancel it via the racked-handles check.
                            coordinator.stallArmedByDeload = true
                        } else if (inGrace) {
                            Logger.d("DELOAD_OCCURRED ignored - in AMRAP startup grace period")
                        }
                    }
                }
        }

        // #6: Rep events collector for handling machine rep notifications
        coordinator.repEventsCollectionJob = scope.launch {
            bleRepository.repEvents
                .catch { e -> Logger.e(e) { "repEvents collector error" } }
                .collect(::acceptRepNotification)
        }

        // #7: CRITICAL: Global metricsFlow collection (matches parent repo)
        coordinator.monitorDataCollectionJob = scope.launch {
            Logger.d(tag = "ActiveSessionEngine") { "Starting global metricsFlow collection..." }
            bleRepository.metricsFlow
                .catch { e -> Logger.e(e) { "metricsFlow collector error" } }
                .collect { metric ->
                    coordinator._currentMetric.value = metric
                    handleMonitorMetric(metric)
                }
        }

        // #8: Heuristic data collection for Echo mode force feedback
        scope.launch {
            // heuristicData is a StateFlow — use try-catch in collect body (SharedFlow.catch is no-op)
            bleRepository.heuristicData.collect { stats ->
                try {
                    if (stats != null && coordinator._workoutState.value is WorkoutState.Active) {
                        val concentricMax = stats.concentric.kgMax
                        val eccentricMax = stats.eccentric.kgMax
                        val currentMax = maxOf(concentricMax, eccentricMax)

                        coordinator._currentHeuristicKgMax.value = currentMax

                        if (currentMax > coordinator.maxHeuristicKgMax) {
                            coordinator.maxHeuristicKgMax = currentMax
                            Logger.v(tag = "ActiveSessionEngine") { "Echo force telemetry: kgMax=$currentMax (concentric=$concentricMax, eccentric=$eccentricMax)" }
                        }
                    }
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    Logger.e(e) { "heuristicData collector error" }
                }
            }
        }
    }

    // ===== Calculation Helpers =====

    private fun resolvedSessionBodyWeightKg(): Float = coordinator._sessionBodyweightState.value.sessionBodyWeightKg?.takeIf { it > 0f }
        ?: settingsManager.userPreferences.value.bodyWeightKg

    private suspend fun resolveSelectedExercise(params: WorkoutParameters) = params.selectedExerciseId?.let { exerciseId -> exerciseRepository.getExerciseById(exerciseId) }

    private suspend fun captureRackLoadSnapshot(
        params: WorkoutParameters,
        currentExercise: RoutineExercise?,
        activeRackItemIds: List<String> = coordinator._activeRackItemIds.value,
        behaviorOverrides: Map<String, RackItemBehavior> = coordinator._activeRackBehaviorOverrides.value,
    ): WorkoutParameters {
        val selectedItems = equipmentRackRepository.resolveActiveItems(
            ActiveRackSelection(activeRackItemIds),
        )
        val physicalCableCount = currentExercise?.exercise?.preferredCableCount
            ?: resolveSelectedExercise(params)?.preferredCableCount
            ?: 1
        val adjustment = applyEquipmentRackLoadUseCase.calculate(
            programmedWeightPerCableKg = params.weightPerCableKg,
            physicalCableCount = physicalCableCount,
            selectedItems = selectedItems,
            isEchoMode = params.isEchoMode,
            validatorMinimumPerCableKg = validatorSafeMinimum(params),
            behaviorOverrides = behaviorOverrides,
        )
        coordinator._currentRackLoadAdjustment.value = adjustment
        coordinator.currentRackItemsJson = rackJson.encodeToString(selectedItems)
        val paramsWithRack = params.copy(
            activeRackItemIds = activeRackItemIds,
            externalAddedLoadKg = adjustment.externalAddedLoadKg,
            counterweightKg = adjustment.counterweightKg,
        )
        coordinator._workoutParameters.value = paramsWithRack
        return paramsWithRack
    }

    private fun applyRackToBleParams(
        params: WorkoutParameters,
        physicalCableCount: Int,
        selectedItems: List<RackItem>,
        behaviorOverrides: Map<String, RackItemBehavior> = emptyMap(),
    ): WorkoutParameters {
        val adjustment = applyEquipmentRackLoadUseCase.calculate(
            programmedWeightPerCableKg = params.weightPerCableKg,
            physicalCableCount = physicalCableCount,
            selectedItems = selectedItems,
            isEchoMode = params.isEchoMode,
            validatorMinimumPerCableKg = validatorSafeMinimum(params),
            behaviorOverrides = behaviorOverrides,
        )
        return params.copy(
            weightPerCableKg = if (params.isEchoMode) {
                params.weightPerCableKg
            } else {
                adjustment.adjustedMachineWeightPerCableKg
            },
            activeRackItemIds = coordinator._activeRackItemIds.value,
            externalAddedLoadKg = adjustment.externalAddedLoadKg,
            counterweightKg = adjustment.counterweightKg,
        )
    }

    private fun validatorSafeMinimum(params: WorkoutParameters): Float = when {
        params.isJustLift -> Constants.JUST_LIFT_MIN_VALID_WEIGHT_KG
        params.isEchoMode -> Constants.MIN_WEIGHT_KG
        else -> Constants.DEFAULT_WEIGHT_INCREMENT_KG
    }

    private fun roundUpRemainingSeconds(seconds: Float): Int {
        val wholeSeconds = seconds.toInt()
        return if (seconds > wholeSeconds.toFloat()) wholeSeconds + 1 else wholeSeconds
    }

    /**
     * A sample is concentric (lifting) only when a cable is moving outward faster than
     * the velocity dead-band. The band keeps sensor noise and the near-stationary drift
     * between reps out of the phase split, so a rep's mean concentric velocity describes
     * the pull rather than the pauses around it.
     */
    private fun isConcentricSample(metric: WorkoutMetric): Boolean {
        return metric.velocityA > VELOCITY_DEAD_BAND_MM_S || metric.velocityB > VELOCITY_DEAD_BAND_MM_S
    }

    /** Mirror of [isConcentricSample] for the lowering phase. */
    private fun isEccentricSample(metric: WorkoutMetric): Boolean {
        return metric.velocityA < -VELOCITY_DEAD_BAND_MM_S || metric.velocityB < -VELOCITY_DEAD_BAND_MM_S
    }

    /**
     * Calculate enhanced metrics for the set summary display.
     */
    internal fun calculateSetSummaryMetrics(
        metrics: List<WorkoutMetric>,
        repCount: Int,
        fallbackWeightKg: Float,
        configuredWeightKgPerCable: Float,
        isEchoMode: Boolean = false,
        warmupRepsCount: Int = 0,
        workingRepsCount: Int = 0,
        warmupCompleteTimeMs: Long = 0L,
        cableCountHint: Int? = null,
        displayMultiplierHint: Int? = null,
    ): WorkoutState.SetSummary {
        if (metrics.isEmpty()) {
            return WorkoutState.SetSummary(
                metrics = metrics,
                peakLoadKgPerCable = 0f,
                avgLoadKgPerCable = 0f,
                repCount = repCount,
                cableCount = cableCountHint ?: 1,
                displayMultiplier = displayMultiplierHint ?: 1,
                heaviestLiftKgPerCable = fallbackWeightKg,
                configuredWeightKgPerCable = configuredWeightKgPerCable,
                isEchoMode = isEchoMode,
                warmupReps = warmupRepsCount,
                workingReps = workingRepsCount,
            )
        }

        // Issue #252: Exclude warmup time from set duration
        val effectiveStart = if (warmupCompleteTimeMs > 0L) {
            warmupCompleteTimeMs.coerceAtLeast(metrics.first().timestamp)
        } else {
            metrics.first().timestamp
        }
        val durationMs = metrics.last().timestamp - effectiveStart

        val peakCableA = metrics.maxOf { it.loadA }
        val peakCableB = metrics.maxOf { it.loadB }

        // Issue #6 Fix: Detect single-cable (unilateral) exercises and don't halve the weight.
        // Heuristic: if one cable's peak load is > 5x the other's, treat as single-cable.
        // For single-cable, use the max of the active cable. For double-cable, use totalLoad/2.
        val heuristicIsSingleCable = (
            peakCableA > 0f && peakCableB > 0f &&
                (peakCableA / peakCableB > 5f || peakCableB / peakCableA > 5f)
            ) ||
            (peakCableA > 0f && peakCableB == 0f) ||
            (peakCableB > 0f && peakCableA == 0f)

        // A DUAL catalog hint describes the exercise's intended setup, but it does
        // not prove that both cables were used for this set.  Only override that
        // hint for an unambiguous, complete unilateral window: one side must be
        // loaded and moving, while the other is exactly unloaded and stationary
        // for every sample.  Keep the existing fallback for noisy, incomplete,
        // empty, or ambiguous telemetry (including EITHER/null hints).
        // `metrics` contains only samples accepted by the monitor processor, so a
        // short finite fragment cannot prove that all completed reps are covered.
        // Require two accepted samples per reported rep before allowing the DUAL
        // override; otherwise preserve the conservative DUAL fallback.
        val validCompleteWindow = repCount > 0 &&
            metrics.size >= repCount * 2 &&
            metrics.zipWithNext().all { (previous, current) -> current.timestamp > previous.timestamp } &&
            metrics.all { metric ->
                metric.timestamp >= 0L &&
                    metric.loadA.isFinite() && metric.loadB.isFinite() &&
                    metric.positionA.isFinite() && metric.positionB.isFinite() &&
                    metric.velocityA.isFinite() && metric.velocityB.isFinite()
            }
        fun hasMovement(sideA: Boolean): Boolean {
            return metrics.zipWithNext().any { (previous, current) ->
                val positionDelta = if (sideA) {
                    current.positionA - previous.positionA
                } else {
                    current.positionB - previous.positionB
                }
                val velocity = if (sideA) current.velocityA else current.velocityB
                positionDelta != 0f || velocity != 0.0
            }
        }
        fun isUnilaterallyActive(sideA: Boolean): Boolean {
            val activeSideHasLoad = metrics.any { metric ->
                val load = if (sideA) metric.loadA else metric.loadB
                load > 0f
            }
            val inactiveSideIsIdle = metrics.all { metric ->
                val load = if (sideA) metric.loadB else metric.loadA
                val velocity = if (sideA) metric.velocityB else metric.velocityA
                load == 0f && velocity == 0.0
            } && metrics.zipWithNext().all { (previous, current) ->
                if (sideA) {
                    current.positionB == previous.positionB
                } else {
                    current.positionA == previous.positionA
                }
            }
            return activeSideHasLoad && hasMovement(sideA) && inactiveSideIsIdle
        }
        val dualHintHasUnilateralWindow = validCompleteWindow && (
            isUnilaterallyActive(sideA = true) || isUnilaterallyActive(sideA = false)
        )
        val cableCount = when (cableCountHint) {
            1 -> 1
            2 -> if (dualHintHasUnilateralWindow) 1 else 2
            else -> if (heuristicIsSingleCable) 1 else 2
        }
        val isSingleCable = cableCount == 1

        // AF-1: a max-weight PR is the measured peak load over the WORKING reps only.
        // A warmup rep can produce a heavier transient than the working load (a hard
        // first pull against a light warmup weight), and that peak used to be recorded
        // as the set's heaviest lift and turned into a PR.  Fall back to every sample
        // when the set had no warmup reps, when the warmup mark was never recorded, or
        // when no sample landed after it.
        //
        // Every load and force statistic of the summary is taken over this window, so
        // the set reports one consistent answer to "how heavy was this set": the
        // heaviest lift, the phase peaks that become CONCENTRIC/ECCENTRIC PR rows, the
        // averages beside them, and Echo's measured weight (R-2, R-7, R-8, R-15, R-19,
        // R-20).  The cable-count heuristic stays whole-set (cable topology is a
        // property of the set, not of a phase), and so does the calorie integral: the
        // work done during the warmup is work the user really did.
        //
        // The mark's own sample counts as the first working sample (`>=`), which is the
        // same convention the seeded rep-1 window uses for its lower bound (R-6).
        val strictWorkingMetrics = if (warmupRepsCount > 0 && warmupCompleteTimeMs > 0L) {
            metrics.filter { it.timestamp >= warmupCompleteTimeMs }
        } else {
            metrics
        }
        val workingMetrics = if (strictWorkingMetrics.isNotEmpty()) strictWorkingMetrics else metrics

        fun peakLoadPerCable(window: List<WorkoutMetric>): Float = if (isSingleCable) {
            // Single-cable: use the active cable's load (don't halve)
            window.maxOf { maxOf(it.loadA, it.loadB) }
        } else {
            // Double-cable: raw totalLoad / 2, no baseline subtraction (parent-aligned)
            window.maxOf { it.totalLoad / 2f }
        }

        val heaviestLiftKgPerCable = peakLoadPerCable(workingMetrics)
        // Issue #1182 (R1/R2): Echo achieved load needs ACCEPTED-WORKING-SAMPLE provenance,
        // not the compatibility fallback above. When the working window is empty (warmup-only
        // telemetry, or no samples at/after the warmup mark) there is NO measurement, full
        // stop - the fallback window must never advertise a warmup transient as achieved
        // working load. Likewise a real measurement is preserved even when it equals the
        // configured metadata; numerical equality is not provenance. Non-finite or non-positive
        // peaks (invalid/zero-load telemetry) are not measurements either.
        val measuredWorkingPeakKgPerCable: Float? = if (strictWorkingMetrics.isEmpty()) {
            null
        } else {
            peakLoadPerCable(strictWorkingMetrics).takeIf { it.isFinite() && it > 0f }
        }

        // Echo volume follows the same provenance as its achieved load: a set with no accepted
        // working sample has no measured load, so it logs no volume rather than the fallback
        // heaviest (a warmup transient or the configured seed) behind "Load unavailable".
        val volumeWeightKgPerCable = if (isEchoMode) {
            measuredWorkingPeakKgPerCable ?: 0f
        } else {
            configuredWeightKgPerCable
        }
        // Fixed-load modes should log the prescribed working load, while Echo uses measured force.
        val totalVolumeKg = volumeWeightKgPerCable * cableCount.toFloat() * repCount

        // R-7/R-15: these peaks are not display-only. They travel as
        // PostSaveWorkoutInput.peakConcentricForceKg / peakEccentricForceKg into
        // updatePhaseSpecificPRs, which writes MAX_WEIGHT PersonalRecord rows with
        // phase CONCENTRIC/ECCENTRIC - and the "% of PR" resolver prefers the
        // CONCENTRIC row over COMBINED for every mode but Eccentric Only. Taking them
        // over the warmup would have let the transient set a PR and scale a future
        // commanded load through the back door.
        val concentricMetrics = workingMetrics.filter { isConcentricSample(it) }
        val eccentricMetrics = workingMetrics.filter { isEccentricSample(it) }

        val peakConcentricA = concentricMetrics.maxOfOrNull { it.loadA } ?: 0f
        val peakConcentricB = concentricMetrics.maxOfOrNull { it.loadB } ?: 0f
        val peakEccentricA = eccentricMetrics.maxOfOrNull { it.loadA } ?: 0f
        val peakEccentricB = eccentricMetrics.maxOfOrNull { it.loadB } ?: 0f

        val peakLoadA = workingMetrics.maxOf { it.loadA }
        val peakLoadB = workingMetrics.maxOf { it.loadB }
        val thresholdA = (peakLoadA * 0.1f).coerceAtLeast(1f)
        val thresholdB = (peakLoadB * 0.1f).coerceAtLeast(1f)

        val activeConcentricMetrics = concentricMetrics.filter {
            it.loadA > thresholdA || it.loadB > thresholdB
        }
        val activeEccentricMetrics = eccentricMetrics.filter {
            it.loadA > thresholdA || it.loadB > thresholdB
        }

        val avgConcentricA = if (activeConcentricMetrics.isNotEmpty()) {
            activeConcentricMetrics.map { it.loadA }.average().toFloat()
        } else {
            0f
        }
        val avgConcentricB = if (activeConcentricMetrics.isNotEmpty()) {
            activeConcentricMetrics.map { it.loadB }.average().toFloat()
        } else {
            0f
        }
        val avgEccentricA = if (activeEccentricMetrics.isNotEmpty()) {
            activeEccentricMetrics.map { it.loadA }.average().toFloat()
        } else {
            0f
        }
        val avgEccentricB = if (activeEccentricMetrics.isNotEmpty()) {
            activeEccentricMetrics.map { it.loadB }.average().toFloat()
        } else {
            0f
        }

        // Physics-based calorie estimation using work-energy theorem:
        // W = sum(force_i * delta_distance_i) for each consecutive sample pair
        // kcal = (W_joules / 4184) * 5 (metabolic efficiency multiplier ~20%)
        //
        // Issue #358: Cap position deltas to POSITION_JUMP_THRESHOLD (20mm) to prevent
        // BLE glitches from inflating calorie estimates. This matches the validation
        // applied in MonitorDataProcessor.validateSample().
        var calorieMaxRawDeltaMm = 0f
        var calorieMaxCappedDeltaMm = 0f
        var calorieTotalWorkJoules = 0.0
        val estimatedCalories = run {
            if (metrics.size < 2) {
                // Fallback for insufficient samples
                (totalVolumeKg * 0.5f * 9.81f / 4184f).coerceAtLeast(1f)
            } else {
                val maxDeltaMm = BleConstants.Thresholds.POSITION_JUMP_THRESHOLD
                var totalWorkJoules = 0.0
                for (i in 1 until metrics.size) {
                    val prev = metrics[i - 1]
                    val curr = metrics[i]
                    // Average force in N across both cables
                    val avgForceN = ((prev.totalLoad + curr.totalLoad) / 2f) * 9.81f
                    // Distance in meters (position is in mm, capped to filter BLE glitches)
                    val rawDeltaA = kotlin.math.abs(curr.positionA - prev.positionA)
                    val rawDeltaB = kotlin.math.abs(curr.positionB - prev.positionB)
                    calorieMaxRawDeltaMm = maxOf(calorieMaxRawDeltaMm, rawDeltaA, rawDeltaB)
                    val cappedDeltaA = rawDeltaA.coerceAtMost(maxDeltaMm)
                    val cappedDeltaB = rawDeltaB.coerceAtMost(maxDeltaMm)
                    calorieMaxCappedDeltaMm = maxOf(calorieMaxCappedDeltaMm, cappedDeltaA, cappedDeltaB)
                    val deltaA = cappedDeltaA / 1000f
                    val deltaB = cappedDeltaB / 1000f
                    val avgDelta = if (isSingleCable) maxOf(deltaA, deltaB) else (deltaA + deltaB) / 2f
                    totalWorkJoules += avgForceN * avgDelta
                }
                calorieTotalWorkJoules = totalWorkJoules
                ((totalWorkJoules / 4184.0) * 5.0).toFloat().coerceAtLeast(1f)
            }
        }

        Logger.d(tag = "ActiveSessionEngine") {
            "HEALTH_DEBUG_SUMMARY: cableCountHint=${cableCountHint ?: -1}, " +
                "heuristicIsSingleCable=$heuristicIsSingleCable, resolvedCableCount=$cableCount, " +
                "peakCableA=$peakCableA, peakCableB=$peakCableB, " +
                "configuredWeightKgPerCable=$configuredWeightKgPerCable, " +
                "heaviestLiftKgPerCable=$heaviestLiftKgPerCable, totalVolumeKg=$totalVolumeKg, " +
                "estimatedCalories=$estimatedCalories, metrics=${metrics.size}, " +
                "maxRawDeltaMm=$calorieMaxRawDeltaMm, maxCappedDeltaMm=$calorieMaxCappedDeltaMm, " +
                "totalWorkJoules=$calorieTotalWorkJoules"
        }

        val peakLoadKgPerCable = heaviestLiftKgPerCable
        // R-2/R-8: the average is taken over the same window as the peak, so
        // `avg <= peak` still holds by construction.
        val avgLoadKgPerCable = if (isSingleCable) {
            workingMetrics.map { maxOf(it.loadA, it.loadB) }.average().toFloat()
        } else {
            workingMetrics.map { it.totalLoad / 2f }.average().toFloat()
        }

        // Echo Mode Phase-Aware Metrics
        var warmupAvgWeightKg = 0f
        var workingAvgWeightKg = 0f
        var burnoutAvgWeightKg = 0f
        var peakWeightKg = 0f
        var burnoutReps = 0

        // R-8/R-20: Echo's measured weight comes from the same window, so a set's
        // stored peakWeightKg and heaviestLiftKg describe the same samples. Echo's own
        // ramp/working/burnout split then runs inside the working window.
        if (isEchoMode && workingMetrics.size > 10) {
            val weightSamples = workingMetrics.map { maxOf(it.loadA, it.loadB) }
            peakWeightKg = weightSamples.maxOrNull() ?: 0f
            val peakThreshold = peakWeightKg * 0.9f

            val peakIndices = weightSamples.indices.filter { weightSamples[it] >= peakThreshold }

            if (peakIndices.isNotEmpty()) {
                val firstPeakIndex = peakIndices.first()
                val lastPeakIndex = peakIndices.last()

                val warmupSamples = weightSamples.take(firstPeakIndex)
                warmupAvgWeightKg = if (warmupSamples.isNotEmpty()) {
                    warmupSamples.average().toFloat()
                } else {
                    0f
                }

                val workingSamples = weightSamples.subList(firstPeakIndex, (lastPeakIndex + 1).coerceAtMost(weightSamples.size))
                workingAvgWeightKg = if (workingSamples.isNotEmpty()) {
                    workingSamples.average().toFloat()
                } else {
                    peakWeightKg
                }

                val burnoutSamples = if (lastPeakIndex < weightSamples.lastIndex) {
                    weightSamples.drop(lastPeakIndex + 1)
                } else {
                    emptyList()
                }
                burnoutAvgWeightKg = if (burnoutSamples.isNotEmpty()) {
                    burnoutSamples.average().toFloat()
                } else {
                    0f
                }

                if (burnoutSamples.isNotEmpty() && workingRepsCount > 0) {
                    val burnoutRatio = burnoutSamples.size.toFloat() / weightSamples.size.toFloat()
                    // weightSamples already excludes the warmup window, so its phase
                    // ratio applies only to the reported working reps.
                    burnoutReps = (workingRepsCount * burnoutRatio).toInt().coerceAtLeast(0)
                }
            } else {
                workingAvgWeightKg = weightSamples.average().toFloat()
                peakWeightKg = workingAvgWeightKg
            }
        }

        return WorkoutState.SetSummary(
            metrics = metrics,
            peakLoadKgPerCable = peakLoadKgPerCable,
            avgLoadKgPerCable = avgLoadKgPerCable,
            repCount = repCount,
            durationMs = durationMs,
            totalVolumeKg = totalVolumeKg,
            cableCount = cableCount,
            displayMultiplier = displayMultiplierHint ?: cableCount,
            heaviestLiftKgPerCable = heaviestLiftKgPerCable,
            configuredWeightKgPerCable = configuredWeightKgPerCable,
            measuredWorkingPeakKgPerCable = measuredWorkingPeakKgPerCable,
            peakForceConcentricA = peakConcentricA,
            peakForceConcentricB = peakConcentricB,
            peakForceEccentricA = peakEccentricA,
            peakForceEccentricB = peakEccentricB,
            avgForceConcentricA = avgConcentricA,
            avgForceConcentricB = avgConcentricB,
            avgForceEccentricA = avgEccentricA,
            avgForceEccentricB = avgEccentricB,
            estimatedCalories = estimatedCalories,
            isEchoMode = isEchoMode,
            warmupReps = warmupRepsCount,
            workingReps = workingRepsCount,
            burnoutReps = burnoutReps,
            warmupAvgWeightKg = warmupAvgWeightKg,
            workingAvgWeightKg = workingAvgWeightKg,
            burnoutAvgWeightKg = burnoutAvgWeightKg,
            peakWeightKg = peakWeightKg,
        )
    }

    /**
     * Issue #1182: the shared persistence rule for the session's MEASURED column. Echo sets
     * record the achieved load — the accepted working-window measured peak per cable — with
     * the existing non-null 0 sentinel when unmeasured; never the summary's compatibility
     * fallback heaviest (warmup transient, or the configured seed for an empty window), which
     * is not a measurement and must never be read back as achieved load. Non-Echo keeps the
     * summary heaviest unchanged. Used by both terminal persistence sites (exit snapshot and
     * manual stop) so the rule cannot drift between them.
     */
    private fun WorkoutState.SetSummary.recordedHeaviestKg(isEchoMode: Boolean): Float =
        if (isEchoMode) {
            EchoAchievedLoadResolver.fromSummary(this) ?: 0f
        } else {
            heaviestLiftKgPerCable
        }

    /**
     * Apply bodyweight volume overrides to a set summary.
     *
     * For bodyweight exercises (no cable accessories), the cable-based volume calculation
     * produces meaningless values. This replaces totalVolumeKg and heaviestLiftKgPerCable
     * with estimates based on the user's body weight and the exercise-specific percentage
     * from [BodyweightVolumeCalculator].
     *
     * @param summary The cable-based set summary to override
     * @param currentExercise The routine exercise context (null-safe; returns summary unchanged)
     * @param bodyWeightKg User's body weight in kg (0 = not set, returns summary unchanged)
     * @return Summary with bodyweight volume applied, or the original summary if not applicable
     */
    internal fun applyBodyweightVolume(
        summary: WorkoutState.SetSummary,
        currentExercise: RoutineExercise?,
        bodyWeightKg: Float,
        selectedVariant: BodyweightVariantOption? = null,
    ): WorkoutState.SetSummary {
        if (currentExercise == null) return summary
        if (!currentExercise.exercise.isBodyweight) return summary
        if (bodyWeightKg <= 0f) return summary

        val exerciseName = currentExercise.exercise.name
        val repCount = summary.repCount
        val resolvedVariant = selectedVariant
            ?: coordinator._selectedBodyweightVariants.value[bodyweightVariantKey(currentExercise)]
        val percentage = resolvedVariant?.percentage
        val resolvedPercentage = percentage ?: BodyweightVolumeCalculator.getPercentageForExercise(exerciseName)
        val rackAdjustment = coordinator._currentRackLoadAdjustment.value
        val volume = BodyweightVolumeCalculator.calculateVolume(
            bodyWeightKg = bodyWeightKg,
            reps = repCount,
            percentage = resolvedPercentage,
            externalAddedLoadKg = rackAdjustment.externalAddedLoadKg,
            counterweightKg = rackAdjustment.counterweightKg,
        )
        val effectiveWeight = BodyweightVolumeCalculator.effectiveWeight(
            bodyWeightKg = bodyWeightKg,
            percentage = resolvedPercentage,
            externalAddedLoadKg = rackAdjustment.externalAddedLoadKg,
            counterweightKg = rackAdjustment.counterweightKg,
        )

        Logger.d(tag = "ActiveSessionEngine") {
            "applyBodyweightVolume: exercise=$exerciseName, bodyWeightSet=${bodyWeightKg > 0f}, " +
                "variant=${resolvedVariant?.label ?: "name-match"}, reps=$repCount, " +
                "externalAddedLoad=${rackAdjustment.externalAddedLoadKg}kg, counterweight=${rackAdjustment.counterweightKg}kg, " +
                "volume=${volume}kg, effectiveWeight=${effectiveWeight}kg"
        }

        return summary.copy(
            peakLoadKgPerCable = effectiveWeight,
            avgLoadKgPerCable = effectiveWeight,
            totalVolumeKg = volume,
            cableCount = 1,
            displayMultiplier = 1,
            heaviestLiftKgPerCable = effectiveWeight,
            configuredWeightKgPerCable = effectiveWeight,
        )
    }

    internal fun bodyweightVariantKey(exercise: RoutineExercise): String = exercise.exercise.id?.takeIf { it.isNotBlank() } ?: exercise.exercise.name.lowercase()

    internal fun selectBodyweightVariant(exerciseKey: String, variant: BodyweightVariantOption) {
        coordinator._selectedBodyweightVariants.update { selections ->
            selections + (exerciseKey to variant)
        }
        val entry = coordinator._workoutState.value as? WorkoutState.BodyweightRepEntry
        if (entry != null && entry.exerciseKey == exerciseKey) {
            coordinator._workoutState.value = entry.copy(selectedVariant = variant)
        }
    }

    fun confirmBodyweightSetResult(reps: Int, variant: BodyweightVariantOption) {
        val entry = coordinator._workoutState.value as? WorkoutState.BodyweightRepEntry ?: return
        val lease = executionGuard.currentLease ?: return
        val completion = bodyweightCompletionGate.pendingFor(lease) ?: return
        val coercedReps = reps.coerceAtLeast(0)
        // The delayed bodyweight gate owns the immutable activation/completion facts.
        // Confirmation may change only the final rep count; never re-read coordinator state here.
        val finalCompletion = completion.copy(actualReps = coercedReps)
        beforeBodyweightCompletionClaim(lease.executionId, lease.sessionId)
        if (!executionGuard.tryClaimCompletion(finalCompletion)) return
        if (!bodyweightCompletionGate.tryConsume(completion, finalCompletion)) {
            executionGuard.releaseCompletionClaim(lease)
            return
        }
        afterBodyweightCompletionConsume(lease.executionId, lease.sessionId)
        val committed = executionGuard.commitIfCurrent(lease) {
            selectBodyweightVariant(entry.exerciseKey, variant)
            coordinator.bodyweightCompletionVariantOverride = variant
            coordinator._repCount.value = RepCount(
                workingReps = coercedReps,
                totalReps = coercedReps,
                isWarmupComplete = true,
            )
        }
        if (!committed) {
            executionGuard.releaseCompletionClaim(lease)
            return
        }
        handleSetCompletion(
            completion = finalCompletion,
            reason = TeardownReason.AUTO_COMPLETE,
            completionClaimed = true,
        )
    }

    private suspend fun showBodyweightRepEntry(currentExercise: RoutineExercise) {
        val exerciseName = currentExercise.exercise.displayName.takeIf { it.isNotBlank() }
            ?: currentExercise.exercise.name
        val variants = BodyweightVolumeCalculator.getVariantsForExercise(currentExercise.exercise.name)
            ?: listOf(BodyweightVolumeCalculator.getDefaultVariantForExercise(currentExercise.exercise.name))
        val exerciseKey = bodyweightVariantKey(currentExercise)
        val savedVariant = coordinator._selectedBodyweightVariants.value[exerciseKey]
        val selectedVariant = savedVariant?.takeIf { saved ->
            variants.any { it.label == saved.label && it.percentage == saved.percentage }
        } ?: variants.first()
        selectBodyweightVariant(exerciseKey, selectedVariant)

        val currentSetIndex = coordinator._currentSetIndex.value
        val plannedReps = currentExercise.setReps.getOrNull(currentSetIndex)?.coerceAtLeast(0) ?: 0

        coordinator._workoutState.value = WorkoutState.BodyweightRepEntry(
            exerciseKey = exerciseKey,
            exerciseName = exerciseName,
            plannedReps = plannedReps,
            currentSet = currentSetIndex + 1,
            totalSets = currentExercise.setReps.size.coerceAtLeast(1),
            // Issue #1428: the lifter's own body weight, never the routine owner's for a partner.
            bodyWeightKg = executionGuard.currentLease?.attributedBodyWeightKg(resolvedSessionBodyWeightKg())
                ?: resolvedSessionBodyWeightKg(),
            variants = variants,
            selectedVariant = selectedVariant,
        )
    }

    /**
     * Collect metric for history recording, stamping live HRM cardiac & torso biomechanics.
     */
    private fun collectMetricForHistory(metric: WorkoutMetric) {
        val stampedMetric = hrmBleManager?.let { polar ->
            if (!polar.isConnected.value) return@let null
            // Issue #1428: never stamp the strap owner's heart rate onto a partner's set.
            if (executionGuard.currentLease?.recordsHeartRate == false) return@let null
            val hr = polar.hrMeasurement.value
            val lastAcc = polar.latestAcc.value?.samples?.lastOrNull()
            metric.copy(
                heartRateBpm = hr?.hr,
                rrIntervalMs = hr?.rrIntervalsMs?.lastOrNull()?.toFloat(),
                torsoPitchDeg = polar.torsoPitchDeg.value?.toFloat(),
                torsoRollDeg = polar.torsoRollDeg.value?.toFloat(),
                dynamicAccMg = polar.dynamicAccMg.value,
                chestAccXMg = lastAcc?.xMg,
                chestAccYMg = lastAcc?.yMg,
                chestAccZMg = lastAcc?.zMg,
            )
        } ?: metric
        coordinator.collectedMetrics.append(stampedMetric)
    }

    // ===== Auto-Stop Helpers =====

    /**
     * Reset auto-stop timer without resetting the triggered flag.
     */
    private fun resetAutoStopTimer() {
        coordinator.autoStopStartTime = null
        if (!coordinator.autoStopTriggered && !coordinator.isCurrentlyStalled) {
            coordinator._autoStopState.value = AutoStopUiState()
        }
    }

    /**
     * Reset stall detection timer.
     */
    private fun resetStallTimer() {
        coordinator.stallStartTime = null
        coordinator.isCurrentlyStalled = false
        coordinator.stallArmedByDeload = false
        if (coordinator.autoStopStartTime == null && !coordinator.autoStopTriggered) {
            coordinator._autoStopState.value = AutoStopUiState()
        }
    }

    /**
     * Fully reset auto-stop state for a new workout/set.
     */
    internal fun resetAutoStopState() {
        executionGuard.currentLease?.let(dangerZoneCountdownGate::clear)
        coordinator.resetAutoStopState()
    }

    /**
     * Issue #204: Returns true if we're in the startup grace period for auto-stop modes.
     */
    private fun isInAmrapStartupGrace(hasMeaningfulRange: Boolean): Boolean {
        val params = coordinator._workoutParameters.value
        if (!params.isAMRAP && !params.isJustLift) return false
        if (hasMeaningfulRange) return false
        if (coordinator.workoutStartTime == 0L) return true
        val elapsed = currentTimeMillis() - coordinator.workoutStartTime
        return elapsed < WorkoutCoordinator.AMRAP_STARTUP_GRACE_MS
    }

    /**
     * Issue #712 / F-070: maintain the warm-up auto-end fallback for this sample, and report
     * whether it has just opened.
     *
     * Every auto-stop path of a set with no rep target is gated on warm-up completion
     * ([isWarmupGateOpenForAutoStop]). When the machine never reports the warm-up reps that
     * gate stays shut for the whole set: each sample resets the countdowns, nothing ever ends
     * the set, and the only exit is Stop Set with the warm-up display stuck at 0 (#712).
     *
     * The fallback ends such a set once the handles have been continuously at rest for
     * [WorkoutCoordinator.AMRAP_WARMUP_FALLBACK_MS] AFTER the set showed real movement. Both
     * halves matter: the movement requirement means a set that never started cannot be ended
     * by it, and the rest window is measured from the samples' own clock and restarted by any
     * sample with the handles off the rack, so a set the user is still working is never cut
     * short. It is not latched - the flag closes again the moment the handles move.
     *
     * Scope is AMRAP and Just Lift only ([WorkoutParameters.usesUnlimitedRepTarget]), minus
     * timed-cable sets. A timed-cable set can carry `isAMRAP` (that flag is derived purely from
     * a null entry in `setReps`, independently of the exercise's `duration`), but it is not
     * stuck the way #712's set is: its own countdown ends it with `TIMER_EXPIRED` whatever the
     * warm-up counter says. The fallback would only be able to cut such a set short of its
     * timer, so it is excluded here exactly as the execution lease excludes it.
     *
     * @return true only on the sample where the fallback opens, so the caller ends the set
     * (and logs) once rather than on every sample that follows.
     */
    private fun updateWarmupFallbackState(params: WorkoutParameters, metric: WorkoutMetric): Boolean {
        val maxPosition = maxOf(metric.positionA, metric.positionB)
        if (maxPosition < WorkoutCoordinator.HANDLE_REST_THRESHOLD) {
            if (coordinator.handlesAtRestSinceMs == 0L) {
                coordinator.handlesAtRestSinceMs = metric.timestamp
            }
        } else {
            coordinator.handlesAtRestSinceMs = 0L
            // Movement is credited from THIS sample's own position, never from
            // repCounter.hasMeaningfulRange(): that range survives resetCountsOnly(), which
            // deliberately preserves it across a set boundary (RepCounterFromMachine:152-166)
            // and is what Just Lift's set start uses, so a range built in set N would let set
            // N+1 credit movement the user has not performed there. A handle past
            // MIN_RANGE_THRESHOLD is a pull, not the 5 mm of a hand resting on the grip.
            val repCount = coordinator._repCount.value
            if (maxPosition >= WorkoutCoordinator.MIN_RANGE_THRESHOLD ||
                repCount.totalReps > 0 ||
                repCount.warmupReps > 0 ||
                repCount.hasPendingRep
            ) {
                coordinator.observedSetMovement = true
            }
        }

        val restSince = coordinator.handlesAtRestSinceMs
        val wasOpen = coordinator.amrapWarmupFallbackOpen
        val isOpen = params.usesUnlimitedRepTarget &&
            !coordinator.isCurrentTimedCableExercise &&
            !coordinator._repCount.value.isWarmupComplete &&
            coordinator.observedSetMovement &&
            restSince != 0L &&
            metric.timestamp - restSince >= WorkoutCoordinator.AMRAP_WARMUP_FALLBACK_MS
        coordinator.amrapWarmupFallbackOpen = isOpen
        return isOpen && !wasOpen
    }

    /**
     * Auto-stop and stall detection are only active once warmup reps are complete.
     *
     * Issue #712 / F-070: plus the bounded fallback for a set with no rep target whose
     * warm-up the machine never reported - see [updateWarmupFallbackState], which owns the
     * flag. A shut gate is what keeps the stall, deload and Just Lift handle-release paths
     * from acting, so this disjunct only ever *enables* them; it is a backstop. The fallback
     * normally ends the set itself on the sample that opens the flag, but if that
     * `requestAutoStop` no-ops (null or stale lease) the ordinary position path still ends the
     * set 2.5 s later through the current lease. While the flag is open the handles are at
     * rest, so `maxPosition < 5 < STALL_MIN_POSITION` keeps the velocity-stall path disarmed
     * and `autoStopStopRequested` blocks a second end.
     */
    private fun isWarmupGateOpenForAutoStop(): Boolean =
        coordinator._repCount.value.isWarmupComplete || coordinator.amrapWarmupFallbackOpen

    /**
     * Whether 2.5s position-based auto-stop should run.
     */
    private fun shouldRunPositionBasedAutoStop(params: WorkoutParameters): Boolean {
        if (!isWarmupGateOpenForAutoStop()) return false
        val timedCableReadyForAutoStop = coordinator.isCurrentTimedCableExercise
        return params.isJustLift || params.isAMRAP || timedCableReadyForAutoStop
    }

    /**
     * Whether any auto-stop evaluation should run.
     * - 5s velocity/deload stall path: controlled by stallDetectionEnabled.
     * - 2.5s position path: Just Lift / AMRAP / timed cable (post-warmup).
     */
    private fun shouldEnableAutoStop(params: WorkoutParameters): Boolean {
        if (!isWarmupGateOpenForAutoStop()) return false
        return params.stallDetectionEnabled || shouldRunPositionBasedAutoStop(params)
    }

    /**
     * Standard set stall guard:
     * - Defer stall detection only when no working reps are confirmed AND no rep is pending.
     *
     * Issue #256: Removed hasPendingRep guard from deferral. A stalled pending rep IS the
     * failure scenario (e.g., failed bench press at TOP of first rep). The velocity hysteresis
     * band (STALL_VELOCITY_LOW=2.5, STALL_VELOCITY_HIGH=10.0 mm/s) already provides adequate
     * protection against false triggers during brief pauses. When workingReps == 0 but
     * hasPendingRep is true, the user is mid-first-rep and must be protected.
     */
    private fun shouldDeferStandardSetStall(params: WorkoutParameters, repCount: RepCount): Boolean {
        val isStandardSet = !params.isJustLift && !params.isAMRAP && !coordinator.isCurrentTimedCableExercise
        if (!isStandardSet) return false
        return repCount.workingReps == 0 && !repCount.hasPendingRep
    }

    /**
     * Request auto-stop (thread-safe, only triggers once).
     */
    private fun requestAutoStop(lease: ExecutionLease, reason: SetEndReason) {
        if (!executionGuard.isCurrent(lease)) return
        if (coordinator.autoStopStopRequested) return
        coordinator.autoStopStopRequested = true
        triggerAutoStop(lease, reason)
    }

    /**
     * Trigger auto-stop and handle set completion.
     */
    private fun triggerAutoStop(lease: ExecutionLease, reason: SetEndReason) {
        if (!executionGuard.isCurrent(lease)) return
        Logger.d("triggerAutoStop() called")
        coordinator.autoStopTriggered = true

        if (coordinator._workoutParameters.value.isJustLift || coordinator._workoutParameters.value.isAMRAP || coordinator.isCurrentTimedCableExercise) {
            coordinator._autoStopState.value = coordinator._autoStopState.value.copy(
                progress = 1f,
                secondsRemaining = 0,
                isActive = true,
            )
        } else {
            coordinator._autoStopState.value = AutoStopUiState()
        }

        handleSetCompletion(lease, reason)
    }

    // ===== Rep Processing =====

    /**
     * Handle rep notification from the machine.
     */
    private fun acceptRepNotification(notification: RepNotification) {
        val lease = executionGuard.currentLease ?: return
        if (coordinator._workoutState.value !is WorkoutState.Active) return

        when (val decision = repFreshnessGate.evaluate(lease, notification)) {
            RepFreshnessDecision.Process -> handleRepNotification(lease, notification)

            RepFreshnessDecision.BaselineOnly -> {
                repCounter.establishLegacyCounterBaseline(
                    topCounter = notification.topCounter,
                    completeCounter = notification.completeCounter,
                )
                logRepDrop(lease, "legacy-baseline", notification)
            }

            is RepFreshnessDecision.Drop -> logRepDrop(lease, decision.reason.name, notification)
        }
    }

    private fun handleRepNotification(lease: ExecutionLease, notification: RepNotification) {
        if (!executionGuard.isCurrent(lease)) return
        if (coordinator._isCurrentExerciseBodyweight.value) {
            return
        }

        val currentPositions = coordinator._currentMetric.value
        val rawPosA = currentPositions?.positionA ?: 0f
        val rawPosB = currentPositions?.positionB ?: 0f

        val countsBefore = repCounter.getRepCount()
        val repCountBefore = countsBefore.totalReps
        logRepNotificationReceipt(notification, repCountBefore)

        // Seed ROM from machine (only has effect on first notification with valid data)
        if (!notification.isLegacyFormat) {
            repCounter.seedRomBoundaries(notification.rangeTop, notification.rangeBottom)
        }

        var deferredWorkoutComplete: Pair<ExecutionLease, RepEvent>? = null
        deferringWorkoutCompleteForRepNotification = true
        deferredWorkoutCompleteEvent = null
        try {
            repCounter.process(
                repsRomCount = notification.repsRomCount,
                repsRomTotal = notification.repsRomTotal,
                repsSetCount = notification.repsSetCount,
                repsSetTotal = notification.repsSetTotal,
                up = notification.topCounter,
                down = notification.completeCounter,
                posA = rawPosA,
                posB = rawPosB,
                isLegacyFormat = notification.isLegacyFormat,
            )
            deferredWorkoutComplete = deferredWorkoutCompleteEvent

            repCounter.updatePhaseFromPosition(rawPosA, rawPosB)

            if (!executionGuard.isCurrent(lease)) return
            coordinator._repCount.value = repCounter.getRepCount()
            coordinator._repRanges.value = repCounter.getRepRanges()
            // Issue #1392: record the moment the rep stream reports the end of the warm-up and
            // keep the power panel's completed-rep count current.
            observePowerLossRepProgress(lease)

            // Score the rep if rep count actually incremented
            val countsAfter = repCounter.getRepCount()
            val repCountAfter = countsAfter.totalReps

            // Issue #1400 (F2): remember the last warmup rep event from the rep-event stream, on the
            // sample clock (the newest monitor sample when the event arrived). Only a notification
            // that advances the warmup count without counting a working rep qualifies, so the
            // mark can never land after working rep 1 (#252 / R-1 intent). It is consumed only when
            // working rep 1 arrives with no sample-based warmup mark (see below).
            if (repCountAfter == repCountBefore &&
                countsAfter.workingReps == 0 &&
                countsAfter.warmupReps > countsBefore.warmupReps
            ) {
                currentPositions?.timestamp?.let { coordinator.warmupRepEventSampleMs = it }
            }

            if (repCountAfter > repCountBefore) {
                // Issue #649: a completed working rep proves the user is back in
                // motion; let normal AMRAP / stall auto-stop resume by zeroing the
                // deadline (the source-of-truth field).
                coordinator.deferAutoStopDeadlineMs = 0L
                // Issue #652: the same completed-rep boundary is authoritative for
                // the shared stall countdown (both DELOAD_OCCURRED and low-velocity
                // arms write to coordinator.stallStartTime). Without this, a stale
                // countdown started at a turnaround, brief pause, or firmware de-load
                // can survive a subsequent valid rep and later auto-complete the set.
                resetStallTimer()

                // Issue #1400 (F2): working rep 1 of a set with a configured warmup (warmupReps > 0
                // once working reps count) and no sample-based warmup mark (F-022 seed). Without a
                // lower bound its window would reach back to set start and include the calibration
                // pulls. Start it at the last observed warmup rep event instead of 0L. The boundary
                // is only trustworthy when the warmup completed in an EARLIER notification; when
                // this notification force-completed it (coalesced warmup + working rep 1) the
                // window still holds unobserved calibration pulls. Either way an untrusted rep 1
                // stays counted and displayed but is kept out of set-level velocity aggregates.
                var warmupBoundaryKnown = true
                if (countsBefore.workingReps == 0 &&
                    countsAfter.warmupReps > 0 &&
                    coordinator.repBoundaryTimestamps.value.isEmpty()
                ) {
                    val warmupEventMs = coordinator.warmupRepEventSampleMs
                    if (warmupEventMs > 0L) {
                        coordinator.repBoundaryTimestamps.update { boundaries ->
                            if (boundaries.isEmpty()) listOf(warmupEventMs) else boundaries
                        }
                    }
                    warmupBoundaryKnown = warmupEventMs > 0L && countsAfter.warmupReps == countsBefore.warmupReps
                }

                // Capture rep boundary timestamp BEFORE scoring so scoreCurrentRep()
                // and processBiomechanicsForRep() both see the correct metric window.
                val now = KmpUtils.currentTimeMillis()
                coordinator.repBoundaryTimestamps.update { it + now }

                scoreCurrentRep(repCountAfter)

                // Segment metrics for this rep and process biomechanics (GATE-04: unconditional capture)
                processBiomechanicsForRep(lease, repCountAfter, now, warmupBoundaryKnown = warmupBoundaryKnown)
            }
        } finally {
            deferringWorkoutCompleteForRepNotification = false
            deferredWorkoutCompleteEvent = null
        }
        val completedEvent = deferredWorkoutComplete
        if (completedEvent != null) {
            dispatchWorkoutComplete(completedEvent.first, completedEvent.second)
        } else if (
            repCounter.shouldStopWorkout() &&
            executionGuard.isCurrent(lease) &&
            coordinator._workoutState.value is WorkoutState.Active
        ) {
            handleSetCompletion(lease, repTargetEndReason(lease))
        } else if (
            powerLossCapReachedByRepCount(lease) &&
            executionGuard.isCurrent(lease) &&
            coordinator._workoutState.value is WorkoutState.Active
        ) {
            handleSetCompletion(lease, SetEndReason.MAX_REPS_BACKSTOP)
        }
    }

    /**
     * Issue #1392 (SD4): a POWER set's max-reps backstop holds even when the monitor stream
     * yields no lifting attempts. A finite identity carries the cap in the PROGRAM frame and
     * the counter completes there; Just Lift and AMRAP keep the unlimited wire identity, so
     * the app stops at the cap from the machine's working-rep count.
     */
    private fun powerLossCapReachedByRepCount(lease: ExecutionLease): Boolean {
        val plan = lease.targetPlan ?: return false
        return plan.capStopAtWorkingAttempt(coordinator._repCount.value.workingReps)
    }

    private fun logRepDrop(lease: ExecutionLease, reason: String, notification: RepNotification) {
        connectionLogRepository.debug(
            LogEventType.WORKOUT_REP_REJECTED,
            "Rep event rejected by execution freshness gate",
            details = "executionId=${lease.executionId},sessionId=${lease.sessionId},reason=$reason," +
                "timestamp=${notification.timestamp},repsSetCount=${notification.repsSetCount}," +
                "repsSetTotal=${notification.repsSetTotal},legacy=${notification.isLegacyFormat}",
        )
    }

    private fun logRepNotificationReceipt(notification: RepNotification, repCountBefore: Int) {
        connectionLogRepository.debug(
            LogEventType.REP_RECEIVED,
            "Rep event received by session engine",
            details = "boundary=active-session-engine, packetSize=${notification.rawData.size}, " +
                "legacy=${notification.isLegacyFormat}, up=${notification.topCounter}, " +
                "down=${notification.completeCounter}, repsRomCount=${notification.repsRomCount}, " +
                "repsRomTotal=${notification.repsRomTotal}, repsSetCount=${notification.repsSetCount}, " +
                "repsSetTotal=${notification.repsSetTotal}, repCountBefore=$repCountBefore",
        )
    }

    /**
     * Score the current rep using real metrics from collected WorkoutMetric data.
     * Uses RepBoundaryDetector to segment position data into concentric/eccentric phases,
     * then extracts force, velocity, and position arrays for each phase.
     */
    private fun scoreCurrentRep(repNumber: Int) {
        val metrics = coordinator.collectedMetrics.snapshot()
        if (metrics.isEmpty()) return

        // Get all metrics for this rep (use rep boundary timestamps if available)
        val boundaries = coordinator.repBoundaryTimestamps.value
        val prevBoundary = if (boundaries.size >= 2) boundaries[boundaries.size - 2] else 0L
        val currentBoundary = if (boundaries.isNotEmpty()) boundaries.last() else KmpUtils.currentTimeMillis()

        val repMetrics = if (boundaries.size >= 2) {
            // R-18: the exclusive lower bound belongs to the previous rep, but when the
            // previous boundary is the warmup mark that sample IS this rep's first one.
            // Only fall back to it when the window would otherwise be empty, so rep 1
            // keeps producing a quality row instead of silently dropping out.
            metrics.filter { it.timestamp in (prevBoundary + 1)..currentBoundary }
                .ifEmpty { metrics.filter { it.timestamp in prevBoundary..currentBoundary } }
        } else {
            metrics.takeLast(50) // Fallback for first rep
        }

        if (repMetrics.isEmpty()) return

        // Extract position array for phase detection (use max position of A/B)
        val positions = repMetrics.map { maxOf(it.positionA, it.positionB) }.toFloatArray()

        // Detect rep phases using valley detection
        val phaseBoundaries = repBoundaryDetector.detectBoundaries(positions)

        // If boundary detection found a rep, use its phase indices; otherwise use velocity-based split
        val (concentricIndices, eccentricIndices) = if (phaseBoundaries.isNotEmpty()) {
            // Use detected boundary (usually only 1 rep worth of data at capture time)
            val boundary = phaseBoundaries.first()
            Pair(boundary.concentricIndices, boundary.eccentricIndices)
        } else {
            // Fallback: split by velocity direction. R-5/R-9/R-21: the same dead-band as
            // the set summary and the biomechanics window, so the file holds one rule for
            // "this sample is a lowering sample" rather than a third, sign-only variant.
            val velocitySplitIndex = repMetrics.indexOfFirst { isEccentricSample(it) }
                .takeIf { it > 0 } ?: (repMetrics.size / 2)
            Pair(0 until velocitySplitIndex, velocitySplitIndex until repMetrics.size)
        }

        // Extract concentric phase data
        val concentricMetrics = concentricIndices.mapNotNull { repMetrics.getOrNull(it) }
        val concentricLoadsA = concentricMetrics.map { it.loadA }.toFloatArray()
        val concentricLoadsB = concentricMetrics.map { it.loadB }.toFloatArray()
        val concentricPositions = concentricMetrics.map { maxOf(it.positionA, it.positionB) }.toFloatArray()
        val concentricVelocities = concentricMetrics.map { maxOf(kotlin.math.abs(it.velocityA.toFloat()), kotlin.math.abs(it.velocityB.toFloat())) }.toFloatArray()
        val concentricTimestamps = concentricMetrics.map { it.timestamp - repMetrics.first().timestamp }.toLongArray()
        val concentricDurationMs = if (concentricMetrics.size >= 2) {
            concentricMetrics.last().timestamp - concentricMetrics.first().timestamp
        } else {
            0L
        }

        // Extract eccentric phase data
        val eccentricMetrics = eccentricIndices.mapNotNull { repMetrics.getOrNull(it) }
        val eccentricLoadsA = eccentricMetrics.map { it.loadA }.toFloatArray()
        val eccentricLoadsB = eccentricMetrics.map { it.loadB }.toFloatArray()
        val eccentricPositions = eccentricMetrics.map { maxOf(it.positionA, it.positionB) }.toFloatArray()
        val eccentricVelocities = eccentricMetrics.map { maxOf(kotlin.math.abs(it.velocityA.toFloat()), kotlin.math.abs(it.velocityB.toFloat())) }.toFloatArray()
        val eccentricTimestamps = eccentricMetrics.map { it.timestamp - repMetrics.first().timestamp }.toLongArray()
        val eccentricDurationMs = if (eccentricMetrics.size >= 2) {
            eccentricMetrics.last().timestamp - eccentricMetrics.first().timestamp
        } else {
            0L
        }

        // Calculate summary metrics
        val peakForceA = maxOf(concentricLoadsA.maxOrNull() ?: 0f, eccentricLoadsA.maxOrNull() ?: 0f)
        val peakForceB = maxOf(concentricLoadsB.maxOrNull() ?: 0f, eccentricLoadsB.maxOrNull() ?: 0f)
        val avgForceConcentricA = concentricLoadsA.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0f
        val avgForceConcentricB = concentricLoadsB.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0f
        val avgForceEccentricA = eccentricLoadsA.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0f
        val avgForceEccentricB = eccentricLoadsB.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0f

        // ROM and velocity
        val rom = positions.max() - positions.min()
        val peakVelocity = concentricVelocities.maxOrNull() ?: 0f
        val avgVelocityConcentric = concentricVelocities.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0f
        val avgVelocityEccentric = eccentricVelocities.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0f

        // Power calculations (power = force * velocity, converting units)
        // Force in kg, velocity in mm/s -> W = kg * m/s^2 * m/s = kg * mm/s / 1000 * 9.81
        val concentricPowers = concentricMetrics.map { m ->
            ((m.loadA * m.velocityA + m.loadB * m.velocityB) / 1000.0 * 9.81).toFloat() // paired-cable signed work (W)
        }
        val peakPowerWatts = concentricPowers.maxOrNull() ?: 0f
        val avgPowerWatts = concentricPowers.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0f

        val totalDurationMs = if (repMetrics.size >= 2) {
            repMetrics.last().timestamp - repMetrics.first().timestamp
        } else {
            1000L
        }

        val repData = RepMetricData(
            repNumber = repNumber,
            isWarmup = !repCounter.getRepCount().isWarmupComplete,
            startTimestamp = repMetrics.firstOrNull()?.timestamp ?: 0L,
            endTimestamp = repMetrics.lastOrNull()?.timestamp ?: 0L,
            durationMs = totalDurationMs,
            concentricDurationMs = concentricDurationMs,
            concentricPositions = concentricPositions,
            concentricLoadsA = concentricLoadsA,
            concentricLoadsB = concentricLoadsB,
            concentricVelocities = concentricVelocities,
            concentricTimestamps = concentricTimestamps,
            eccentricDurationMs = eccentricDurationMs,
            eccentricPositions = eccentricPositions,
            eccentricLoadsA = eccentricLoadsA,
            eccentricLoadsB = eccentricLoadsB,
            eccentricVelocities = eccentricVelocities,
            eccentricTimestamps = eccentricTimestamps,
            peakForceA = peakForceA,
            peakForceB = peakForceB,
            avgForceConcentricA = avgForceConcentricA,
            avgForceConcentricB = avgForceConcentricB,
            avgForceEccentricA = avgForceEccentricA,
            avgForceEccentricB = avgForceEccentricB,
            peakVelocity = peakVelocity,
            avgVelocityConcentric = avgVelocityConcentric,
            avgVelocityEccentric = avgVelocityEccentric,
            rangeOfMotionMm = rom,
            peakPowerWatts = peakPowerWatts,
            avgPowerWatts = avgPowerWatts,
            powerMethod = PAIRED_CABLE_POWER_METHOD,
        )

        // Accumulate rep metric data for persistence at set completion
        coordinator.setRepMetrics.append(repData)

        val score = coordinator.repQualityScorer.scoreRep(repData)
        coordinator._latestRepQuality.value = score
        Logger.d { "Rep quality scored: rep=$repNumber, score=${score.composite}, concentricSamples=${concentricLoadsA.size}, eccentricSamples=${eccentricLoadsA.size}" }
    }

    /**
     * Process biomechanics analysis for a completed rep.
     *
     * Segments collectedMetrics using rep boundary timestamps, then processes
     * through BiomechanicsEngine on Dispatchers.Default (DATA-03 compliance).
     *
     * @param repNumber 1-indexed rep number
     * @param timestamp Rep completion timestamp
     * @param warmupBoundaryKnown Issue #1400: false when a warmup was configured but no warmup
     *   boundary was recorded before this (first) working rep, so its window may include the
     *   calibration pulls and the rep must stay out of set-level aggregates.
     */
    private fun processBiomechanicsForRep(
        lease: ExecutionLease,
        repNumber: Int,
        timestamp: Long,
        warmupBoundaryKnown: Boolean = true,
    ) {
        if (!executionGuard.isCurrent(lease)) return
        val context = biomechanicsContextFor(lease) ?: return
        val allMetrics = coordinator.collectedMetrics.snapshot()
        val boundaries = coordinator.repBoundaryTimestamps.value
        if (boundaries.isEmpty()) {
            Logger.d { "Biomechanics: no rep boundary for rep $repNumber" }
            return
        }
        // Issue #1400 (F2): the commanded load in force when this rep completed. The machine
        // never holds more than the connected model's per-cable ceiling, so a request above it
        // must not make every rep look like a ramp rep.
        val paramsAtRep = coordinator._workoutParameters.value
        val commandedPerCableKgAtRep = minOf(
            paramsAtRep.weightPerCableKg,
            CommandLimits.maxWeightPerCableKg(bleRepository.connectedModel),
        )

        lateinit var repJob: Job
        repJob = scope.launch(biomechanicsDispatcher, start = CoroutineStart.LAZY) {
            if (!executionGuard.isCurrent(lease)) return@launch
            try {
                // Segment: metrics between previous boundary and current boundary
                val prevBoundary = if (boundaries.size >= 2) boundaries[boundaries.size - 2] else 0L
                val currentBoundary = boundaries.last()

                // R-4/R-13: the exclusive lower bound belongs to the previous rep, except
                // when it is the warmup mark - that sample is this rep's first one. Fall
                // back to it only when the window is otherwise empty, so a rep 1 whose
                // notification arrives before any further sample still establishes
                // firstRepMcv instead of leaving velocity-loss tracking baselined on rep 2.
                //
                // Round 2, R-4: the fallback sample only counts when it actually carries
                // concentric movement. The first sample at/after warmup completion is
                // routinely inside the dead-band, and a one-sample dead-band window would
                // make firstRepMcv a couple of mm/s - which FINDING-57's `mcv == 0f` guard
                // does not catch - so every later rep's velocity loss would coerce to 0 and
                // auto-end plus the VBT alert would be silently off for the whole set, with
                // that value averaged into session avgMcvMmS. Without a usable sample this
                // returns early exactly as it did before the fallback existed and rep 2
                // establishes the baseline, one rep late but genuine. The guard is scoped
                // to the fallback branch on purpose: applying it to the whole expression
                // would break the first-half fallback below for a normal rep whose window
                // happens to hold no concentric sample.
                val repMetrics = allMetrics.filter { it.timestamp in (prevBoundary + 1)..currentBoundary }
                    .ifEmpty {
                        allMetrics.filter { it.timestamp in prevBoundary..currentBoundary }
                            .takeIf { fallback -> fallback.any { isConcentricSample(it) } }
                            .orEmpty()
                    }
                if (repMetrics.isEmpty()) {
                    Logger.d { "Biomechanics: no metrics for rep $repNumber (boundary $prevBoundary..$currentBoundary)" }
                    return@launch
                }

                // Split into concentric/eccentric using velocity direction.
                // F-022: the same +-10 mm/s dead-band the set summary uses, so a rep's
                // mean concentric velocity is not dragged down by near-zero noise
                // samples that "any positive velocity" used to accept.
                // Approximate: use first half as concentric if we can't determine from velocity
                val concentricMetrics = repMetrics.filter {
                    isConcentricSample(it)
                }.takeIf { it.isNotEmpty() } ?: run {
                    // Fallback: first half is concentric
                    val midpoint = repMetrics.size / 2
                    if (midpoint > 0) repMetrics.take(midpoint) else repMetrics
                }

                // Issue #1400 (F2): calibration-contaminated rep 1 and constant-load ramp reps
                // are analysed and kept for the per-rep display, but not aggregated.
                val reachedCommandedLoad = reachedCommandedLoadForAggregates(
                    programMode = paramsAtRep.programMode,
                    progressionRegressionKg = paramsAtRep.progressionRegressionKg,
                    commandedPerCableKg = commandedPerCableKgAtRep,
                    concentricMetrics = concentricMetrics,
                    counterweightKg = paramsAtRep.counterweightKg,
                )
                val aggregateEligible = warmupBoundaryKnown && reachedCommandedLoad
                if (!aggregateEligible) {
                    Logger.d {
                        "Biomechanics: rep $repNumber excluded from set aggregates " +
                            "(warmupBoundaryKnown=$warmupBoundaryKnown, reachedCommandedLoad=$reachedCommandedLoad)"
                    }
                }

                if (!executionGuard.isCurrent(lease)) return@launch
                val result = biomechanicsRepProcessor.process(
                    engine = context.engine,
                    input = BiomechanicsRepInput(
                        repNumber = repNumber,
                        concentricMetrics = concentricMetrics,
                        allRepMetrics = repMetrics,
                        timestamp = timestamp,
                        aggregateEligible = aggregateEligible,
                    ),
                )

                val published = executionGuard.commitIfCurrent(lease) {
                    if (biomechanicsContext.value === context) {
                        coordinator.publishBiomechanicsResult(context.engine, result)
                    }
                }
                if (!published || biomechanicsContext.value !== context) return@launch

                Logger.d { "Biomechanics processed: rep=$repNumber, metrics=${repMetrics.size}, concentric=${concentricMetrics.size}" }

                // Issue #313: Check velocity threshold for alert and auto-end.
                evaluateLatestVbtResult(lease, context, result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.e(e) { "Biomechanics processing failed for rep $repNumber" }
            }
        }
        context.activeRepJobs.track(repJob)
        repJob.start()
    }

    internal suspend fun evaluateLatestVbtResult(lease: ExecutionLease) {
        val context = biomechanicsContextFor(lease) ?: return
        val latestResult = context.engine.latestRepResult.value ?: return
        evaluateLatestVbtResult(lease, context, latestResult)
    }

    private suspend fun evaluateLatestVbtResult(
        lease: ExecutionLease,
        context: ExecutionBiomechanicsContext,
        latestResult: BiomechanicsRepResult,
    ) {
        val verbalEvent = settingsManager.userPreferences.value.verbalEncouragementEventOrNull()
        var alertEmitted = false
        var verbalEmitted = false
        var shouldComplete = false
        var consecutiveReps = 0
        val alertEvents = mutableListOf<HapticEvent>()
        val committed = executionGuard.commitIfCurrent(
            lease = lease,
            beforeCommit = {
                beforeVbtCommit(lease.executionId, lease.sessionId, latestResult.repNumber)
            },
        ) {
            if (biomechanicsContext.value !== context || !coordinator._repCount.value.isWarmupComplete) {
                return@commitIfCurrent
            }
            val runtime = coordinator.vbtRuntimeSettings.value
            if (!runtime.enabled) return@commitIfCurrent
            val velocity = latestResult.velocity
            // Issue #1392 (SD5): in POWER mode suppress the velocity auto-end and the
            // velocity-threshold voice/defer side effects entirely; velocity analysis
            // and display are preserved. REP and legacy behavior is unchanged.
            // The suppression reads the set-start frozen plan, so an impossible POWER
            // plan (which failed safe) keeps ordinary velocity behavior.
            val powerModeActive = lease.targetPlan?.targetMode == TargetMode.POWER
            if (velocity.shouldStopSet && !powerModeActive) {
                context.consecutiveThresholdReps++
                // Issue #1442: VELOCITY_THRESHOLD_REACHED is a haptic-only grace warning for
                // opt-in VBT auto-end. Do not emit it when autoEndOnVelocityLoss is disabled.
                if (runtime.autoEndOnVelocityLoss && !context.velocityThresholdAlertEmitted) {
                    context.velocityThresholdAlertEmitted = true
                    alertEvents += HapticEvent.VELOCITY_THRESHOLD_REACHED
                    alertEmitted = true
                }
                if (verbalEvent != null && !context.verbalEncouragementEmitted) {
                    context.verbalEncouragementEmitted = true
                    alertEvents += verbalEvent
                    verbalEmitted = true
                    if (!runtime.autoEndOnVelocityLoss && coordinator._workoutState.value is WorkoutState.Active) {
                        coordinator.deferAutoStopDeadlineMs = currentTimeMillis() + VERBAL_ENCOURAGEMENT_DEFER_WINDOW_MS
                        resetStallTimer()
                        resetAutoStopTimer()
                    }
                }
                consecutiveReps = context.consecutiveThresholdReps
                shouldComplete = consecutiveReps >= 2 && runtime.autoEndOnVelocityLoss
            } else {
                context.consecutiveThresholdReps = 0
            }
        }
        if (!committed || biomechanicsContext.value !== context) return
        afterVbtDecisionCommit(lease.executionId, lease.sessionId, latestResult.repNumber)
        if (!emitVbtAlerts(lease, context, alertEvents)) return
        if (alertEmitted) {
            Logger.i { "VBT: Velocity loss threshold reached (${latestResult.velocity.velocityLossPercent?.roundToInt()}%). Alert emitted." }
        }
        if (verbalEmitted && verbalEvent != null) {
            Logger.i { "VBT: VERBAL_ENCOURAGEMENT emitted (tier=${verbalEvent.vulgarTier}, dominatrix=${verbalEvent.dominatrixMode}, vulgar=${verbalEvent.vulgarMode})" }
        }
        if (shouldComplete) {
            Logger.i { "VBT: Auto-ending set — $consecutiveReps consecutive reps above threshold" }
            handleSetCompletion(lease, SetEndReason.VBT_AUTO_END)
        }
    }

    /**
     * Issue #1392 — power-loss target, monitor path. Drains the monitor reads journalled since
     * the last call, lets the set's controller seal lifting attempts and run the policy on each,
     * then acts on the decisions:
     *
     * - Stop: the HUD shows `Ending set…` and the set ends through the one-winner completion
     *   at once. The stop never waits for a cue, an animation or persistence (SD5).
     * - Near-limit: the once-per-set cue is launched without blocking this path.
     *
     * No-op unless the set's frozen plan is POWER. Returns true when it requested the set end.
     */
    private fun pumpPowerLoss(lease: ExecutionLease): Boolean {
        val plan = lease.targetPlan?.takeIf { it.targetMode == TargetMode.POWER } ?: return false
        val context = biomechanicsContextFor(lease) ?: return false
        if (!executionGuard.isCurrent(lease) || biomechanicsContext.value !== context) return false
        // Once any completion has claimed the set, later monitor reads decide nothing: a stop the
        // policy latched now would describe a set that ended for another reason.
        if (executionGuard.claimedCompletion(lease) != null) return false
        markPowerLossWarmupIfComplete(context)
        val batch = powerLossControlSource.drainObservations()
        if (batch.observations.isEmpty() && !batch.overflowed) return false
        val decisions = context.powerLoss.acceptMonitorBatch(plan, batch)
        if (decisions.isEmpty()) return false
        val stop = decisions.firstOrNull { it is PowerLossDecision.Stop } as PowerLossDecision.Stop?
        coordinator.setPowerLossHud(
            context.powerLoss.hudState(
                completedRepCount = coordinator._repCount.value.workingReps,
                endingSet = stop != null,
            ),
        )
        if (stop != null) {
            Logger.i {
                "Power-loss: stopping set (${stop.reason}) loss=${stop.lossPercentAtDecision} " +
                    "ref=${stop.referenceWorkingOrdinal}"
            }
            handleSetCompletion(lease, stop.reason.toSetEndReason())
            return true
        }
        val nearLimit = decisions.firstOrNull { it is PowerLossDecision.NearLimitWarning } as
            PowerLossDecision.NearLimitWarning?
        if (nearLimit != null &&
            context.powerLoss.consumeNearLimitCue() &&
            settingsManager.userPreferences.value.beepsEnabled
        ) {
            Logger.i {
                "Power-loss: near-limit cue at ${nearLimit.lossPercent.roundToInt()}% loss " +
                    "(ref rep ${nearLimit.referenceWorkingOrdinal})"
            }
            scope.launch {
                val delivered = emitVbtAlerts(lease, context, listOf(HapticEvent.POWER_NEAR_LIMIT))
                // Another alert still playing refuses this one; keep the cue for a later attempt.
                if (!delivered && executionGuard.isCurrent(lease) && biomechanicsContext.value === context) {
                    context.powerLoss.releaseNearLimitCue()
                }
            }
        }
        return false
    }

    /** Issue #1392: rep-stream side of the power-loss target (warm-up mark and HUD rep count). */
    private fun observePowerLossRepProgress(lease: ExecutionLease) {
        if (lease.targetPlan?.targetMode != TargetMode.POWER) return
        val context = biomechanicsContextFor(lease) ?: return
        if (biomechanicsContext.value !== context) return
        markPowerLossWarmupIfComplete(context)
        val hud = coordinator.powerLossHud.value
        if (hud.endingSet) return
        coordinator.setPowerLossHud(
            context.powerLoss.hudState(
                completedRepCount = coordinator._repCount.value.workingReps,
                endingSet = false,
            ),
        )
    }

    private fun markPowerLossWarmupIfComplete(context: ExecutionBiomechanicsContext) {
        if (!coordinator._repCount.value.isWarmupComplete || context.powerLoss.warmupMarked) return
        context.powerLoss.markWarmupComplete(powerLossControlSource.nowNs())
    }

    private suspend fun emitVbtAlerts(
        lease: ExecutionLease,
        context: ExecutionBiomechanicsContext,
        events: List<HapticEvent>,
    ): Boolean {
        if (events.isEmpty()) {
            return executionGuard.isCurrent(lease) && biomechanicsContext.value === context
        }

        lateinit var deliveryJob: Job
        deliveryJob = scope.launch(start = CoroutineStart.LAZY) {
            try {
                events.forEach { event ->
                    if (!executionGuard.isCurrent(lease) || biomechanicsContext.value !== context) {
                        return@launch
                    }
                    coordinator._hapticEvents.emit(event)
                }
            } finally {
                executionGuard.clearAlertDeliveryJobIfOwned(lease, deliveryJob)
            }
        }
        if (!executionGuard.attachAlertDeliveryJob(lease, deliveryJob)) {
            deliveryJob.cancel()
            return false
        }
        deliveryJob.start()
        deliveryJob.join()
        return !deliveryJob.isCancelled &&
            executionGuard.isCurrent(lease) &&
            biomechanicsContext.value === context
    }

    // ===== Auto-Stop Detection =====

    /**
     * Handle monitor metric data (matches parent repo logic).
     * Called on every metric from the machine, regardless of workout state.
     */
    internal fun handleMonitorMetric(metric: WorkoutMetric) {
        val params = coordinator._workoutParameters.value
        val state = coordinator._workoutState.value

        if (params.useAutoStart && state is WorkoutState.Idle) {
            repCounter.updatePositionRangesContinuously(metric.positionA, metric.positionB)
            coordinator._repRanges.value = repCounter.getRepRanges()
        }

        if (state is WorkoutState.Active) {
            collectMetricForHistory(metric)

            if (params.isJustLift || params.isAMRAP || coordinator.isCurrentTimedCableExercise) {
                repCounter.updatePositionRangesContinuously(metric.positionA, metric.positionB)
            }

            repCounter.updatePhaseFromPosition(metric.positionA, metric.positionB)
            coordinator._repCount.value = repCounter.getRepCount()
            coordinator._repRanges.value = repCounter.getRepRanges()

            // Issue #252: Record the moment warmup completes (once per set).
            // The mark is compared against sample timestamps (set duration, the
            // working-reps-only peak load, the rep-1 biomechanics window), so it is
            // stamped from this sample's own clock rather than read separately.
            // Both come from the same wall clock in production (MonitorDataProcessor
            // stamps each sample as it is parsed).
            //
            // R-1: the mark is only recorded while no working rep has been counted yet.
            // RepCounterFromMachine force-completes the warmup when the machine first
            // reports repsSetCount > workingReps, so warmup completion and working rep 1
            // can arrive in the same notification; the first sample after that lands
            // AFTER rep 1 - usually the heaviest rep - and using it as the warmup mark
            // would subtract rep 1 from the max-weight PR. With this guard no mark is
            // recorded on that path, every statistic falls back to the whole set, and
            // the only loss is Issue #252's duration exclusion (which on that path used
            // to subtract the warmup plus rep 1 anyway).
            if (coordinator.warmupCompleteTimeMs == 0L &&
                coordinator._repCount.value.isWarmupComplete &&
                coordinator._repCount.value.workingReps == 0
            ) {
                coordinator.warmupCompleteTimeMs = metric.timestamp
                hrmBleManager?.updateSessionPhase("WORKING_SET")
                // F-022: start working rep 1's window at the end of warmup. Without a
                // boundary here the window reaches back to set start, so rep 1's mean
                // concentric velocity - the baseline for velocity-loss auto-end and for
                // the VBT 1RM estimate - averaged in every warmup rep.
                // Issue #1400: when no sample arrives between the warmup and working rep 1
                // (the coalesced path), handleRepNotification starts rep 1 at the last warmup
                // rep event instead and keeps an untrusted rep 1 out of set aggregates.
                if (coordinator._repCount.value.warmupReps > 0) {
                    coordinator.repBoundaryTimestamps.update { boundaries ->
                        if (boundaries.isEmpty()) listOf(metric.timestamp) else boundaries
                    }
                }
            }

            // Issue #1392: power-loss target. Runs on every monitor sample so an attempt is
            // evaluated as soon as it seals; a qualifying stop ends the set here.
            val powerLease = executionGuard.currentLease
            if (powerLease != null && pumpPowerLoss(powerLease)) return

            // Issue #712 / F-070: the warm-up auto-end fallback runs BEFORE the gate, because
            // the gate is exactly what is stuck shut in the set it rescues.
            if (updateWarmupFallbackState(params, metric)) {
                val lease = executionGuard.currentLease
                if (lease != null) {
                    Logger.w {
                        "Issue712: warm-up never completed (" +
                            "${coordinator._repCount.value.warmupReps}/${params.warmupReps}) - ending this " +
                            "unlimited-rep set after ${WorkoutCoordinator.AMRAP_WARMUP_FALLBACK_MS}ms of " +
                            "handles at rest (isAMRAP=${params.isAMRAP}, isJustLift=${params.isJustLift})"
                    }
                    requestAutoStop(lease, SetEndReason.CABLE_RELEASED)
                    return
                }
            }

            if (shouldEnableAutoStop(params)) {
                executionGuard.currentLease?.let { lease -> checkAutoStop(lease, metric) }
            } else {
                resetAutoStopTimer()
                resetStallTimer()
            }

            // AUD-029: Check shouldStopWorkout() before !deferringWorkoutCompleteForRepNotification so
            // any @Volatile read observing shouldStop=true also observes the preceding @Volatile
            // write deferringWorkoutCompleteForRepNotification=true until processBiomechanicsForRep finishes.
            if (repCounter.shouldStopWorkout() && !deferringWorkoutCompleteForRepNotification) {
                executionGuard.currentLease?.let { lease ->
                    handleSetCompletion(lease, repTargetEndReason(lease))
                }
            }
        } else {
            resetAutoStopTimer()
        }
    }

    /**
     * Check if auto-stop should be triggered based on velocity stall detection OR position-based detection.
     */
    private fun checkAutoStop(lease: ExecutionLease, metric: WorkoutMetric) {
        if (!executionGuard.isCurrent(lease)) return
        if (coordinator._workoutState.value !is WorkoutState.Active) {
            resetAutoStopTimer()
            resetStallTimer()
            return
        }

        if (!isWarmupGateOpenForAutoStop()) {
            resetAutoStopTimer()
            resetStallTimer()
            return
        }

        // Issue #649: while a verbal VBT cue is still in flight and the user has VBT
        // auto-end OFF, neither AMRAP position nor velocity-stall may end the set.
        // The deadline field is the only source of truth — 0L means no defer.
        // Any reset path (next completed working rep, resetAutoStopState, per-set
        // boundary, deadline expiry) zeros it; this predicate then falls through.
        // Reset the live countdowns defensively each metric.
        val deferDeadline = coordinator.deferAutoStopDeadlineMs
        if (deferDeadline != 0L) {
            if (currentTimeMillis() >= deferDeadline) {
                coordinator.deferAutoStopDeadlineMs = 0L
            } else {
                resetStallTimer()
                resetAutoStopTimer()
                return
            }
        }

        val hasMeaningfulRange = repCounter.hasMeaningfulRange(WorkoutCoordinator.MIN_RANGE_THRESHOLD)
        val params = coordinator._workoutParameters.value
        val repCount = coordinator._repCount.value

        // ===== 1. VELOCITY-BASED STALL DETECTION =====
        if (params.stallDetectionEnabled && !shouldDeferStandardSetStall(params, repCount)) {
            val maxVelocity = maxOf(kotlin.math.abs(metric.velocityA), kotlin.math.abs(metric.velocityB))
            val isDefinitelyStalled = maxVelocity < WorkoutCoordinator.STALL_VELOCITY_LOW
            val isDefinitelyMoving = maxVelocity > WorkoutCoordinator.STALL_VELOCITY_HIGH

            val maxPosition = maxOf(metric.positionA, metric.positionB)
            // F4 (stall-detection audit): the handles must be in use RIGHT NOW for a
            // velocity stall — the old `|| hasMeaningfulRange` latch stayed true for
            // the rest of the set, so a racked pause between reps armed the countdown
            // and force-ended standard sets. Racked handles are the position path's
            // job (AMRAP/Just Lift); a genuine mid-set release is the deload path's job.
            val isActivelyUsing = maxPosition > WorkoutCoordinator.STALL_MIN_POSITION

            val inGrace = isInAmrapStartupGrace(hasMeaningfulRange)
            if (isDefinitelyStalled && isActivelyUsing && coordinator.stallStartTime == null && !inGrace) {
                coordinator.stallStartTime = currentTimeMillis()
                coordinator.isCurrentlyStalled = true
                coordinator.stallArmedByDeload = false
            } else if (isDefinitelyMoving && coordinator.stallStartTime != null) {
                resetStallTimer()
            }

            val startTime = coordinator.stallStartTime
            if (startTime != null) {
                // F4: re-check per sample — a velocity-armed countdown must not keep
                // running once the handles return to rest (racked pause). A deload-armed
                // countdown must survive this (real cable release retracts to ~0mm).
                if (!coordinator.stallArmedByDeload && maxPosition <= WorkoutCoordinator.STALL_MIN_POSITION) {
                    resetStallTimer()
                    return
                }

                val stallElapsed = (currentTimeMillis() - startTime) / 1000f

                if (stallElapsed >= WorkoutCoordinator.STALL_DURATION_SECONDS && !coordinator.autoStopTriggered) {
                    val terminalReason = if (coordinator.stallArmedByDeload) {
                        SetEndReason.CABLE_RELEASED
                    } else {
                        SetEndReason.STALL_FAILURE
                    }
                    requestAutoStop(lease, terminalReason)
                    return
                }

                if (stallElapsed >= 1.0f) {
                    val progress = (stallElapsed / WorkoutCoordinator.STALL_DURATION_SECONDS).coerceIn(0f, 1f)
                    val remaining = (WorkoutCoordinator.STALL_DURATION_SECONDS - stallElapsed).coerceAtLeast(0f)

                    coordinator._autoStopState.value = AutoStopUiState(
                        isActive = true,
                        progress = progress,
                        secondsRemaining = roundUpRemainingSeconds(remaining),
                    )
                }
            }
        } else {
            resetStallTimer()
        }

        if (!shouldRunPositionBasedAutoStop(params)) {
            resetAutoStopTimer()
            return
        }

        // ===== 2. POSITION-BASED DETECTION =====
        val maxPosition = maxOf(metric.positionA, metric.positionB)
        val handlesCompletelyAtRest = maxPosition < WorkoutCoordinator.HANDLE_REST_THRESHOLD

        val inGraceForPositionBased = isInAmrapStartupGrace(repCounter.hasMeaningfulRange(WorkoutCoordinator.MIN_RANGE_THRESHOLD))
        if (handlesCompletelyAtRest && !inGraceForPositionBased) {
            val startTime = coordinator.autoStopStartTime ?: run {
                coordinator.autoStopStartTime = currentTimeMillis()
                currentTimeMillis()
            }

            val elapsed = (currentTimeMillis() - startTime) / 1000f

            if (!coordinator.isCurrentlyStalled) {
                val progress = (elapsed / WorkoutCoordinator.AUTO_STOP_DURATION_SECONDS).coerceIn(0f, 1f)
                val remaining = (WorkoutCoordinator.AUTO_STOP_DURATION_SECONDS - elapsed).coerceAtLeast(0f)

                coordinator._autoStopState.value = AutoStopUiState(
                    isActive = true,
                    progress = progress,
                    secondsRemaining = roundUpRemainingSeconds(remaining),
                )
            }

            if (elapsed >= WorkoutCoordinator.AUTO_STOP_DURATION_SECONDS && !coordinator.autoStopTriggered) {
                requestAutoStop(lease, SetEndReason.CABLE_RELEASED)
            }
            return
        } else if (handlesCompletelyAtRest && inGraceForPositionBased) {
            Logger.v("AutoStop: Handles at rest but in startup grace period - waiting")
            resetAutoStopTimer()
        } else {
            resetAutoStopTimer()
        }

        consumeDangerZoneCountdownOverride(lease)?.let { startTime ->
            coordinator.autoStopStartTime = startTime
        }
        val repRanges = repCounter.getRepRanges()
        val inDangerZone = repRanges.isInDangerZone(metric.positionA, metric.positionB, WorkoutCoordinator.MIN_RANGE_THRESHOLD)

        var cableAppearsReleased = false

        repRanges.minPosA?.let { minA ->
            repRanges.maxPosA?.let { maxA ->
                val rangeA = maxA - minA
                if (rangeA > WorkoutCoordinator.MIN_RANGE_THRESHOLD) {
                    val thresholdA = minA + (rangeA * 0.05f)
                    val cableAInDanger = metric.positionA <= thresholdA
                    val cableAReleased = metric.positionA < WorkoutCoordinator.HANDLE_REST_THRESHOLD ||
                        (metric.positionA - minA) < 100
                    if (cableAInDanger && cableAReleased) {
                        cableAppearsReleased = true
                    }
                }
            }
        }

        if (!cableAppearsReleased) {
            repRanges.minPosB?.let { minB ->
                repRanges.maxPosB?.let { maxB ->
                    val rangeB = maxB - minB
                    if (rangeB > WorkoutCoordinator.MIN_RANGE_THRESHOLD) {
                        val thresholdB = minB + (rangeB * 0.05f)
                        val cableBInDanger = metric.positionB <= thresholdB
                        val cableBReleased = metric.positionB < WorkoutCoordinator.HANDLE_REST_THRESHOLD ||
                            (metric.positionB - minB) < 100
                        if (cableBInDanger && cableBReleased) {
                            cableAppearsReleased = true
                        }
                    }
                }
            }
        }

        if (inDangerZone && cableAppearsReleased) {
            val startTime = coordinator.autoStopStartTime ?: run {
                coordinator.autoStopStartTime = currentTimeMillis()
                currentTimeMillis()
            }

            val elapsed = (currentTimeMillis() - startTime) / 1000f

            if (!coordinator.isCurrentlyStalled) {
                val progress = (elapsed / WorkoutCoordinator.AUTO_STOP_DURATION_SECONDS).coerceIn(0f, 1f)
                val remaining = (WorkoutCoordinator.AUTO_STOP_DURATION_SECONDS - elapsed).coerceAtLeast(0f)

                coordinator._autoStopState.value = AutoStopUiState(
                    isActive = true,
                    progress = progress,
                    secondsRemaining = roundUpRemainingSeconds(remaining),
                )
            }

            if (elapsed >= WorkoutCoordinator.AUTO_STOP_DURATION_SECONDS && !coordinator.autoStopTriggered) {
                requestAutoStop(lease, SetEndReason.CABLE_RELEASED)
            }
        } else {
            resetAutoStopTimer()
        }
    }

    // ===== Weight Adjustment =====

    // F-059: sendWeightUpdateToMachine was deleted. It had no callers, and its own comment
    // said the REGULAR_COMMAND frame it built would fault the machine mid-set. It was also
    // an unvalidated command builder sitting beside the validated start path.

    /**
     * Adjust the weight during an active workout or rest period.
     *
     * If called during an active set, the BLE command is deferred until the next set
     * boundary: a full REGULAR_COMMAND packet mid-set resets the exercise on the machine
     * (BLE exercise packet lifecycle constraint - the machine can't receive a new
     * exercise packet until the active one fully ends).
     */
    fun adjustWeight(newWeightKg: Float, sendToMachine: Boolean = true) {
        // KD-9: bound by the CONNECTED model's per-cable ceiling (V-Form 100, Trainer+ 110,
        // unknown or not connected fails closed to 100) instead of a model-agnostic 110.
        val clampedWeight = newWeightKg.coerceIn(
            0f,
            CommandLimits.maxWeightPerCableKg(bleRepository.connectedModel),
        )

        Logger.d("ActiveSessionEngine: Adjusting weight to $clampedWeight kg (sendToMachine=$sendToMachine)")

        var transitionState: WorkoutState? = null
        var deferredToSetBoundary = false
        executionGuard.mutateConfigurationInputs {
            val currentState = coordinator._workoutState.value
            if (currentState is WorkoutState.Idle ||
                currentState is WorkoutState.Resting ||
                currentState is WorkoutState.SetSummary
            ) {
                coordinator._userAdjustedWeightDuringRest = true
                transitionState = currentState
            }

            coordinator._workoutParameters.update { params ->
                params.copy(weightPerCableKg = clampedWeight)
            }

            if (sendToMachine && currentState is WorkoutState.Active) {
                // Defer BLE weight change to next set boundary. Sending a full workout
                // command (REGULAR_COMMAND) mid-set would fault the machine.
                coordinator.pendingWeightChangeKg = clampedWeight
                deferredToSetBoundary = true
            }
        }
        transitionState?.let { state ->
            Logger.d("ActiveSessionEngine: User adjusted weight in ${state::class.simpleName} - will preserve on next set")
        }
        if (deferredToSetBoundary) {
            Logger.d("ActiveSessionEngine: Deferred weight change to $clampedWeight kg (mid-set, will apply at next set start)")
        }
    }

    suspend fun getLastWeightForExercise(exerciseId: String): Float? {
        val profileId = userProfileRepository.activeProfile.value?.id ?: "default"
        // F-034: one indexed row instead of loading the profile's whole history.
        return workoutRepository.getLastWeightForExercise(profileId = profileId, exerciseId = exerciseId)
    }

    // ===== Just Lift =====

    fun enableHandleDetection() {
        val now = currentTimeMillis()
        if (now - coordinator.handleDetectionEnabledTimestamp < coordinator.HANDLE_DETECTION_DEBOUNCE_MS) {
            Logger.d("ActiveSessionEngine: Handle detection already enabled recently, skipping (idempotent)")
            return
        }
        coordinator.handleDetectionEnabledTimestamp = now
        Logger.d("ActiveSessionEngine: Enabling handle detection for auto-start")
        bleRepository.enableHandleDetection(true)
    }

    fun prepareForJustLift() {
        supersedeConfigurationInputIntent()
        scope.launch {
            try {
                val currentState = coordinator._workoutState.value
                val currentWeight = coordinator._workoutParameters.value.weightPerCableKg
                Logger.d("prepareForJustLift: BEFORE - weight=$currentWeight kg")

                val currentLease = executionGuard.currentLease
                // Once startup reaches Active, the startup job is allowed to finish;
                // the lease and state are the durable ownership markers. Relying on
                // workoutJob alone makes screen re-preparation tear down a live set.
                val liveJustLiftExecution = currentLease?.isJustLift == true &&
                    coordinator._workoutState.value is WorkoutState.Active
                if (currentState !is WorkoutState.Idle && !liveJustLiftExecution) {
                    Logger.d("Preparing for Just Lift: Resetting abandoned/non-Just-Lift execution")
                    if (currentLease != null) {
                        resetForNewWorkoutInternal(currentLease)
                    } else {
                        resetForNewWorkout()
                    }
                } else if (liveJustLiftExecution) {
                    Logger.d("Preparing for Just Lift: preserving live Just Lift execution")
                    return@launch
                } else {
                    Logger.d("Just Lift already in Idle state, ensuring auto-start is enabled")
                }
                val justLiftParams = coordinator._workoutParameters.value.copy(
                    isJustLift = true,
                    useAutoStart = true,
                    selectedExerciseId = null,
                )
                executionGuard.mutateConfigurationInputs {
                    coordinator._workoutState.value = WorkoutState.Idle
                    coordinator.clearActiveRackSelection()
                    coordinator._workoutParameters.value = justLiftParams
                }

                enableHandleDetection()
                val newWeight = coordinator._workoutParameters.value.weightPerCableKg
                Logger.d("prepareForJustLift: AFTER - weight=$newWeight kg")
                Logger.d("Just Lift ready: State=Idle, AutoStart=enabled, waiting for handle grab")
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Logger.e(e) { "Failed to prepare for Just Lift" }
            }
        }
    }

    suspend fun getJustLiftDefaults(): JustLiftDefaults {
        // Issue #1366: the JustLiftScreen returned to by STOP -> Exit reloads these
        // defaults on composition, which races the async exit-snapshot persistence
        // (persistSnapshot commits the session before its justLiftDefaults write). The
        // exit snapshot captured the just-ended session's confirmed settings pre-teardown
        // (Issue #714), so prefer only a retained execution newer than the durable-write
        // ledger for this profile until that write lands and the snapshot is removed. A
        // snapshot whose save FAILED stays eligible: its defaults were never written, and
        // its retry on the next start writes exactly these values. A later write with no
        // execution (persistJustLiftDefaultsOutOfBand) advances the ledger past it.
        val currentProfileId = (userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready)
            ?.profile?.id
        val profilePendingSnapshots = currentProfileId?.let { profileId ->
            exitSnapshotStore.retainedSnapshots().filter {
                it.lease.profileId == profileId && it.justLiftDefaults != null
            }
        }.orEmpty()
        val newestPendingExecutionId = currentProfileId?.let { profileId ->
            executionGuard.newestPendingJustLiftDefaultsExecutionId(
                profileId = profileId,
                candidateExecutionIds = profilePendingSnapshots.map { it.lease.executionId },
            )
        }
        val pending = newestPendingExecutionId?.let { executionId ->
            profilePendingSnapshots.firstOrNull { it.lease.executionId == executionId }?.justLiftDefaults
        }
        return (pending ?: settingsManager.getJustLiftDefaultsDocument()).toRuntimeJustLiftDefaults()
    }

    internal fun saveJustLiftDefaults(defaults: JustLiftDefaults) {
        settingsManager.saveJustLiftDefaultsDocument(defaults.toDocument())
        Logger.d("saveJustLiftDefaults: weight=${defaults.weightPerCableKg}kg, mode=${defaults.workoutModeId}, restSeconds=${defaults.restSeconds}")
    }

    private fun JustLiftDefaults.toDocument() = JustLiftDefaultsDocument(
        workoutModeId = workoutModeId,
        weightPerCableKg = weightPerCableKg,
        weightChangePerRep = weightChangePerRep.toFloat(),
        eccentricLoadPercentage = eccentricLoadPercentage,
        echoLevelValue = echoLevelValue,
        stallDetectionEnabled = stallDetectionEnabled,
        repCountTimingName = repCountTimingName,
        restSeconds = restSeconds,
    )

    private fun JustLiftDefaultsDocument.toRuntimeJustLiftDefaults() = JustLiftDefaults(
        workoutModeId = workoutModeId,
        weightPerCableKg = weightPerCableKg,
        weightChangePerRep = weightChangePerRep.roundToInt(),
        eccentricLoadPercentage = eccentricLoadPercentage,
        echoLevelValue = echoLevelValue,
        stallDetectionEnabled = stallDetectionEnabled,
        repCountTimingName = repCountTimingName,
        restSeconds = restSeconds,
    )

    private suspend fun saveJustLiftDefaultsFromWorkout(profileId: String, executionId: Long?) {
        val params = coordinator._workoutParameters.value
        val defaults = toJustLiftDefaultsDocumentOrNull(params) ?: return
        try {
            val persistDefaults: suspend () -> Unit = {
                settingsManager.mutateWorkout(profileId) { workoutPreferences ->
                    workoutPreferences.copy(justLiftDefaults = defaults)
                }
            }
            val persisted = if (executionId == null) {
                executionGuard.persistJustLiftDefaultsOutOfBand(profileId, persistDefaults)
                true
            } else {
                executionGuard.persistJustLiftDefaultsIfNewer(
                    profileId = profileId,
                    executionId = executionId,
                    persist = persistDefaults,
                )
            }
            if (persisted) {
                Logger.d { "Saved Just Lift defaults: mode=${params.programMode.modeValue}, weight=${params.weightPerCableKg}kg, restSeconds=${params.justLiftRestSeconds}" }
            }
        } catch (e: CancellationException) {
            // The save suspends (ledger mutex + profile write): a cancelled stop
            // continuation must stop here, not carry on mutating state.
            throw e
        } catch (e: StaleProfileContextException) {
            // Issue #1366 review: settingsManager.mutateWorkout only accepts the ACTIVE
            // profile context, so an attributed owner profile that differs (FP-6
            // fallbacks) throws here. Swallowing that in the generic catch would silently
            // drop the save — log the skip explicitly. The durable-write ledger is
            // untouched because persistJustLiftDefaultsIfNewer only records successful
            // writes.
            Logger.w(e) { "Just Lift defaults save skipped (attributed profile is not the active profile)" }
        } catch (e: ProfileContextUnavailableException) {
            Logger.w(e) { "Just Lift defaults save skipped (active profile context unavailable)" }
        } catch (e: Exception) {
            Logger.e(e) { "Failed to save Just Lift defaults: ${e.message}" }
        }
    }

    /**
     * Shared Just Lift defaults conversion used by both the legacy manual
     * `saveJustLiftDefaultsFromWorkout()` path and the automatic-completion
     * snapshot persistence path. Centralising the conversion guarantees the
     * two paths cannot drift.
     *
     * Returns null when [params] is not a Just Lift workout. See issue #714.
     */
    internal fun toJustLiftDefaultsDocumentOrNull(params: WorkoutParameters): JustLiftDefaultsDocument? {
        if (!params.isJustLift) return null

        val eccentricLoadPct = if (params.isEchoMode) params.eccentricLoad.percentage else 100
        val echoLevelVal = if (params.isEchoMode) params.echoLevel.levelValue else 0

        return JustLiftDefaultsDocument(
            workoutModeId = params.programMode.modeValue,
            weightPerCableKg = params.weightPerCableKg.coerceAtLeast(0.1f),
            weightChangePerRep = params.progressionRegressionKg,
            eccentricLoadPercentage = eccentricLoadPct,
            echoLevelValue = echoLevelVal,
            stallDetectionEnabled = params.stallDetectionEnabled,
            repCountTimingName = params.repCountTiming.name,
            restSeconds = params.justLiftRestSeconds,
        )
    }

    suspend fun getSingleExerciseDefaults(
        exerciseId: String,
    ): com.devil.phoenixproject.data.preferences.SingleExerciseDefaults? = settingsManager.getSingleExerciseDefaultsDocument(exerciseId)?.toLegacySingleExerciseDefaults()

    internal fun saveSingleExerciseDefaults(defaults: com.devil.phoenixproject.data.preferences.SingleExerciseDefaults) {
        settingsManager.saveSingleExerciseDefaultsDocument(defaults.toDocument())
        Logger.d("saveSingleExerciseDefaults: exerciseId=${defaults.exerciseId}")
    }

    private fun captureSingleExerciseDefaultsFromWorkout(): SingleExerciseDefaultsDocument? {
        val routine = coordinator._loadedRoutine.value ?: return null

        if (!routine.id.startsWith(DefaultWorkoutSessionManager.TEMP_SINGLE_EXERCISE_PREFIX)) return null

        val currentExercise = routine.exercises.getOrNull(coordinator._currentExerciseIndex.value) ?: return null
        val exerciseId = currentExercise.exercise.id ?: return null

        val isEchoExercise = currentExercise.programMode == ProgramMode.Echo
        val eccentricLoadPct = if (isEchoExercise) currentExercise.eccentricLoad.percentage else 100
        val echoLevelVal = if (isEchoExercise) currentExercise.echoLevel.levelValue else 0

        val setReps = currentExercise.setReps.ifEmpty { listOf(10) }
        val numSets = setReps.size

        val normalizedSetWeights = when {
            currentExercise.setWeightsPerCableKg.isEmpty() -> emptyList()
            currentExercise.setWeightsPerCableKg.size == numSets -> currentExercise.setWeightsPerCableKg
            else -> emptyList()
        }

        val normalizedSetRest = when {
            currentExercise.setRestSeconds.isEmpty() -> emptyList()
            currentExercise.setRestSeconds.size == numSets -> currentExercise.setRestSeconds
            else -> emptyList()
        }

        return com.devil.phoenixproject.data.preferences.SingleExerciseDefaults(
            exerciseId = exerciseId,
            setReps = setReps.toList(),
            weightPerCableKg = currentExercise.weightPerCableKg.coerceAtLeast(0f),
            setWeightsPerCableKg = normalizedSetWeights.toList(),
            progressionKg = currentExercise.progressionKg.coerceIn(-50f, 50f),
            setRestSeconds = normalizedSetRest.toList(),
            workoutModeId = currentExercise.programMode.modeValue,
            eccentricLoadPercentage = eccentricLoadPct,
            echoLevelValue = echoLevelVal,
            duration = currentExercise.supportedTimedDurationSeconds ?: 0,
            isAMRAP = currentExercise.isAMRAP,
            perSetRestTime = currentExercise.perSetRestTime,
            defaultRackItemIds = currentExercise.defaultRackItemIds.filter { it.isNotBlank() }.distinct(),
        ).toDocument()
    }

    private suspend fun saveSingleExerciseDefaultsFromWorkout() {
        val defaults = captureSingleExerciseDefaultsFromWorkout() ?: return
        try {
            settingsManager.saveSingleExerciseDefaultsDocument(defaults)
            Logger.d { "Saved Single Exercise defaults for ${defaults.exerciseId}" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalArgumentException) {
            Logger.e(e) { "Failed to save Single Exercise defaults - validation error" }
        } catch (e: Exception) {
            Logger.e(e) { "Failed to save Single Exercise defaults: ${e.message}" }
        }
    }

    // ===== Training Cycles =====

    fun loadRoutineFromCycle(routineId: String, cycleId: String, dayNumber: Int) {
        supersedeConfigurationInputIntent()
        val epoch = executionGuard.captureConfigurationInputEpoch()
        // Template-created cycle routines (id prefix "cycle_routine_") are intentionally
        // filtered out of coordinator._routines (Daily Routines UI hygiene), so a StateFlow
        // miss must fall back to a direct DB lookup. See issue #620.
        val routine = coordinator._routines.value.find { it.id == routineId }
        if (routine != null) {
            scope.launch {
                flowDelegate?.loadRoutineForResumeAsync(routine, RoutineLaunchOrigin.TRAINING_CYCLES, cycleId, dayNumber) { executionGuard.captureConfigurationInputEpoch() == epoch }
            }
            Logger.d { "Loading routine from cycle: cycleId=$cycleId, dayNumber=$dayNumber" }
        } else {
            scope.launch {
                try {
                    val dbRoutine = workoutRepository.getRoutineById(routineId)
                    if (dbRoutine == null) {
                        Logger.w { "Routine not found for cycle load (StateFlow or DB): $routineId" }
                        return@launch
                    }
                    Logger.d { "Loading routine from cycle via DB fallback: cycleId=$cycleId, dayNumber=$dayNumber" }
                    flowDelegate?.loadRoutineForResumeAsync(dbRoutine, RoutineLaunchOrigin.TRAINING_CYCLES, cycleId, dayNumber) { executionGuard.captureConfigurationInputEpoch() == epoch }
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    Logger.e(e) { "Failed to load routine $routineId from cycle $cycleId day $dayNumber" }
                }
            }
        }
    }

    /**
     * Suspend version of [loadRoutineFromCycle] that completes only after PR-based
     * weight resolution finishes. Callers must await this before enterSetReady/startWorkout.
     */
    suspend fun loadRoutineFromCycleAsync(routineId: String, cycleId: String, dayNumber: Int): Boolean {
        supersedeConfigurationInputIntent()
        val epoch = executionGuard.captureConfigurationInputEpoch()
        // DB fallback: template-created cycle routines ("cycle_routine_" prefix) are filtered
        // out of coordinator._routines, so they can only be found via direct lookup. Issue #620.
        val routine = coordinator._routines.value.find { it.id == routineId }
            ?: workoutRepository.getRoutineById(routineId)
            ?: run {
                Logger.w { "Routine not found for cycle load (StateFlow or DB): $routineId" }
                return false
            }
        Logger.d { "Loading routine from cycle (async): cycleId=$cycleId, dayNumber=$dayNumber" }
        return flowDelegate?.loadRoutineForResumeAsync(routine, RoutineLaunchOrigin.TRAINING_CYCLES, cycleId, dayNumber) { executionGuard.captureConfigurationInputEpoch() == epoch } ?: false
    }

    internal suspend fun loadRoutineFromCycleForResumeAsync(
        routine: Routine,
        cycleId: String,
        dayNumber: Int,
        publicationStillCurrent: () -> Boolean,
    ): Boolean {
        if (routine.exercises.isEmpty() || cycleId.isBlank() || dayNumber <= 0 ||
            !publicationStillCurrent()
        ) {
            return false
        }
        val result = flowDelegate?.loadRoutineForResumeAsync(
            routine = routine,
            launchOrigin = RoutineLaunchOrigin.TRAINING_CYCLES,
            cycleId = cycleId,
            cycleDayNumber = dayNumber,
            publicationStillCurrent = publicationStillCurrent,
            reportUnavailable = true,
        ) ?: false
        currentCoroutineContext().ensureActive()
        return result && publicationStillCurrent()
    }

    fun clearCycleContext() {
        flowDelegate?.clearCycleContext()
    }

    private fun shouldUpdateCycleProgressAfterSavedSet(
        cycleId: String? = coordinator.activeCycleId,
        dayNumber: Int? = coordinator.activeCycleDayNumber,
        endsRoutineRun: Boolean = false,
    ): Boolean {
        if (cycleId == null || dayNumber == null) {
            return false
        }

        // Routine completion is now decided from the one cached, durably-plan-owned
        // successor.  An exit snapshot must not navigate or advance a cycle early.
        // Issue #1494: the routine's terminal step is the exception. Once that set is
        // saved the day has been trained, and "End workout" from the held summary, or the
        // app dying there, never reaches completeRoutineRun. Its later credit attempt is
        // then a no-op (ActiveCycleAction.Complete rejects an already-completed day).
        return coordinator._loadedRoutine.value == null || endsRoutineRun
    }

    /**
     * Issue #1494: true when ([exerciseIndex], [setIndex]) is the last step of the loaded
     * routine run. This uses the live successor query, not the transition cache: when a
     * set's exit snapshot is captured, the cache can still describe the transition into
     * that set rather than out of it.
     */
    private fun isTerminalRoutineStepAt(
        exerciseIndex: Int,
        setIndex: Int,
        ignorePartnerTurns: Boolean = false,
    ): Boolean {
        val routine = coordinator._loadedRoutine.value ?: return false
        if (routine.id.startsWith(DefaultWorkoutSessionManager.TEMP_SINGLE_EXERCISE_PREFIX)) return false
        if (coordinator._workoutParameters.value.isJustLift) return false
        if (routine.exercises.getOrNull(exerciseIndex) == null) return false
        val delegate = flowDelegate ?: return false
        val nextStep = if (ignorePartnerTurns) {
            delegate.getRoutineNextStep(routine, exerciseIndex, setIndex)
        } else {
            delegate.getNextStepForRecovery(routine, exerciseIndex, setIndex)
        }
        return nextStep == null
    }

    private suspend fun updateCycleProgressIfNeeded(
        profileId: String?,
        cycleId: String?,
        dayNumber: Int?,
    ) {
        val resolvedCycleId = cycleId ?: return
        val resolvedDayNumber = dayNumber ?: return

        // A final transition may complete after a new routine has replaced the
        // coordinator context. Only clear the fields when they still name this
        // captured source; never consume a newer cycle's identity.
        executionGuard.mutateConfigurationInputs {
            if (coordinator.activeCycleId == resolvedCycleId &&
                coordinator.activeCycleDayNumber == resolvedDayNumber
            ) {
                coordinator.activeCycleId = null
                coordinator.activeCycleDayNumber = null
            }
        }

        if (profileId != null) updateCycleProgress(profileId, resolvedCycleId, resolvedDayNumber)
    }

    private suspend fun updateCycleProgress(profileId: String, cycleId: String, dayNumber: Int) {
        try {
            val cycle = trainingCycleRepository.getCycleById(cycleId)
            if (cycle != null && cycle.profileId == profileId) {
                val updated = trainingCycleRepository.applyActiveCycleAction(
                    profileId, cycleId, ActiveCycleAction.Complete(dayNumber),
                ) ?: run {
                    Logger.d { "Skipped stale or already completed cycle day: cycleId=$cycleId day=$dayNumber" }
                    return
                }

                val completedDay = cycle.days.find { it.dayNumber == dayNumber }
                val lastWorkoutBearingDayNumber = cycle.days
                    .asSequence()
                    .filter { !it.isRestDay && it.routineId != null }
                    .maxOfOrNull { it.dayNumber }
                val isGenericRotationComplete = dayNumber >= cycle.days.size
                val isFiveThreeOneWorkoutRotationComplete = lastWorkoutBearingDayNumber != null &&
                    dayNumber == lastWorkoutBearingDayNumber &&
                    cycle.isFiveThreeOneCycleForProgress()
                val isRotationComplete = isGenericRotationComplete || isFiveThreeOneWorkoutRotationComplete
                val newRotationCount = if (isRotationComplete) updated.rotationCount + 1 else updated.rotationCount
                val targetWeek = if (isFiveThreeOneWorkoutRotationComplete) {
                    if (cycle.weekNumber >= 4) 1 else cycle.weekNumber + 1
                } else {
                    (newRotationCount % 4) + 1
                }
                val bumpTrainingMax = isFiveThreeOneWorkoutRotationComplete && cycle.weekNumber == 4
                var regenerationSucceeded = false

                if (
                    isFiveThreeOneWorkoutRotationComplete &&
                    cycle.weekNumber != targetWeek
                ) {
                    try {
                        regenerateFiveThreeOneUseCase?.let { useCase ->
                            regenerationSucceeded = useCase.execute(
                                cycleId = cycleId,
                                targetWeek = targetWeek,
                                bumpTrainingMax = bumpTrainingMax,
                            )
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (e: Exception) {
                        Logger.w(e) {
                            "5/3/1 regeneration failed after cycle completion: cycleId=$cycleId targetWeek=$targetWeek"
                        }
                    }
                }

                coordinator._cycleDayCompletionEvent.value = CycleDayCompletionEvent(
                    dayNumber = dayNumber,
                    dayName = completedDay?.name,
                    isRotationComplete = isRotationComplete,
                    rotationCount = newRotationCount,
                    newWeekNumber = if (regenerationSucceeded) targetWeek else null,
                    tmBumped = regenerationSucceeded && bumpTrainingMax,
                )

                Logger.d {
                    "Cycle progress updated: day $dayNumber completed, now on day ${updated.currentDayNumber}" +
                        if (isRotationComplete) " (rotation $newRotationCount complete!)" else ""
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (e: Exception) {
            Logger.e(e) { "Error updating cycle progress: ${e.message}" }
        }
    }

    private suspend fun TrainingCycle.isFiveThreeOneCycleForProgress(): Boolean {
        if (templateId == TEMPLATE_531_ID) {
            return true
        }

        val matchedLiftIds = mutableSetOf<String>()
        for (day in days) {
            if (day.isRestDay) {
                continue
            }

            val routineId = day.routineId ?: continue
            val routine = workoutRepository.getRoutineById(routineId) ?: continue
            for (exercise in routine.exercises) {
                FiveThreeOneRoutineDetector.knownShapeMainLiftId(exercise)?.let { matchedLiftIds += it }
            }
        }

        return matchedLiftIds.containsAll(FiveThreeOneRoutineDetector.MAIN_LIFT_IDS)
    }

    // ===== Core Workout Lifecycle =====

    fun resetForNewWorkout() {
        resetForNewWorkoutInternal(null)
    }

    internal fun resetForNewWorkoutForTest(expectedLease: ExecutionLease): Boolean =
        resetForNewWorkoutInternal(expectedLease)

    /**
     * Dismiss a completed Just Lift summary without starting another physical
     * teardown. Completion already owns the machine's final reset; a manual
     * summary action must only clear presentation state and preserve polling.
     */
    internal fun dismissCompletedJustLiftSummary(
        completion: SetExecutionCompletion,
        restSeconds: Int,
    ): Boolean {
        val lease = completion.lease
        if (!completion.isJustLift ||
            !hasCurrentAuthority(lease, "just_lift_manual_summary_dismissal") ||
            executionGuard.claimedCompletion(lease) != completion ||
            coordinator._workoutState.value !is WorkoutState.SetSummary ||
            executionGuard.machineTeardownState.value !is MachineTeardownState.Ready
        ) {
            return false
        }

        repCounter.reset()
        resetAutoStopState()
        coordinator._workoutParameters.update { params -> params.copy(selectedExerciseId = null) }

        return resetForNewWorkoutInternal(
            expectedLease = lease,
            afterExpectedLeaseReset = {
                if (restSeconds > 0) startJustLiftEggTimer(restSeconds)
                if (completion.reason != SetEndReason.USER_STOPPED) restartJustLiftAutoStartIfHandlesHeld()
                afterJustLiftResetPresentationForTest?.invoke()
            },
            skipMachineTeardown = true,
        )
    }

    private fun resetForNewWorkoutInternal(
        expectedLease: ExecutionLease?,
        afterExpectedLeaseReset: (() -> Unit)? = null,
        skipMachineTeardown: Boolean = false,
    ): Boolean {
        pendingRestRackSelections.clear()
        val expectedResetToken = expectedLease?.let { lease ->
            executionGuard.claimExpectedResetAndCaptureResetCleanupToken(lease)
                ?: return false
        }
        try {
            val cleanupCandidate = runtimeCleanupCandidateRef.value
            val restoredTimerOwner = restoredRestTimerOwnerRef.value
            val resetToken = expectedResetToken
                ?: executionGuard.supersedeRecoveryPublicationAndCaptureResetCleanupToken()
            val cleanupTarget = cleanupCandidate?.let { candidate ->
                installRuntimeCleanupIntent(
                    captureRuntimeCleanupTarget(candidate, RuntimeCleanupReason.EXPLICIT_RESTART),
                )
            }
            executionGuard.supersedeQueuedSuccessors()
            supersedePendingResetStart()
            cleanupTarget?.let(::launchRuntimeCleanup)
            if (acceptedRetryStartClaim.value != null && coordinator.workoutJob?.isActive == true) {
                afterResetCleanupTokenCaptureForTest?.invoke()
                restoredTimerOwner?.let(::detachRestoredRestTimerIfExact)?.cancel()
                coordinator.workoutJob?.cancel(CancellationException("Accepted retry reset requested"))
                afterExpectedLeaseReset?.invoke()
                return true
            }
            val lease = resetToken.lease
            afterResetCleanupTokenCaptureForTest?.invoke()
            restoredTimerOwner?.let(::detachRestoredRestTimerIfExact)?.cancel()
            coordinator.workoutJob?.cancel(CancellationException("Workout reset requested"))
            coordinator.workoutJob = null
            lease?.let(bodyweightCompletionGate::invalidate)
            lease?.let(::clearDangerZoneCountdownOverride)
            if (lease?.requiresMachine == true && !skipMachineTeardown) {
                val resetOwner = ResetMachineTeardownOwner(
                    id = resetMachineTeardownOwnerSequence.incrementAndGet(),
                    lease = lease,
                )
                if (resetMachineTeardownOwner.compareAndSet(null, resetOwner) &&
                    !beginMachineTeardown(lease, TeardownReason.RECOVERY)
                ) {
                    resetMachineTeardownOwner.compareAndSet(resetOwner, null)
                }
            }
            val invalidatedLease = if (expectedLease != null) {
                lease
            } else {
                lease?.takeIf {
                    executionGuard.invalidate(it, ExecutionInvalidationReason.RESET_FOR_NEW_WORKOUT)
                }
            }
            lease?.let(::discardTeardownReadyContinuation)
            if (invalidatedLease != null) {
                afterResetInvalidation(invalidatedLease.executionId, invalidatedLease.sessionId)
                repFreshnessGate.invalidate(invalidatedLease)
                detachBiomechanicsContext(invalidatedLease)
                if (executionContext?.lease?.sameExecutionAs(invalidatedLease) == true) {
                    executionContext = null
                }
            }
            if (lease != null && invalidatedLease == null) {
                afterExpectedLeaseReset?.invoke()
                return true
            }
            executionGuard.commitResetCleanupIfNoSuccessor(resetToken, invalidatedLease) {
                clearRunStart()
                clearSharedStateForNewWorkout()
            }
            afterExpectedLeaseReset?.invoke()
            return true
        } finally {
            expectedLease?.let(executionGuard::releaseExpectedResetClaim)
        }
    }

    /** Final presentation state of the no-snapshot manual stop, saved or not. */
    private fun applyManualStopEndState(shouldExitToIdle: Boolean, nonExitState: WorkoutState) {
        if (shouldExitToIdle) {
            clearRunStart()
            coordinator._workoutState.value = WorkoutState.Idle
            coordinator._routineFlowState.value = RoutineFlowState.NotInRoutine
            coordinator._loadedRoutine.value = null
            coordinator.routineStartTime = 0
            // Issue #392: Clear routine session context on exit
            coordinator.currentRoutineSessionId = null
            coordinator.currentRoutineName = null
            coordinator.currentRoutineId = null
            coordinator.routineAccumulatedCalories = 0f
            coordinator._completedRoutineSetKeys.value = emptySet()
            // Safe to clear origin here: every call site (e.g. ActiveWorkoutScreen) reads
            // routineExitDestination() BEFORE invoking stopWorkout(exitingWorkout=true), so
            // the navigation decision is already captured before this async block runs.
            // Clearing prevents a stale TRAINING_CYCLES origin from bleeding into the next
            // session when the user subsequently enters via DailyRoutinesScreen.
            coordinator.routineLaunchOrigin = null
        } else {
            coordinator._workoutState.value = nonExitState
        }
    }

    private fun clearSharedStateForNewWorkout() {
        cancelJustLiftEggTimer()
        coordinator.currentSessionId = null
        coordinator.workoutStartTime = 0
        coordinator.collectedMetrics.clear()
        coordinator.restDeadlineElapsedRealtimeMs = null
        coordinator._restSecondsRemaining.value = 0
        coordinator._restOriginalDuration.value = 0
        coordinator._isRestPaused.value = false
        coordinator._workoutState.value = WorkoutState.Idle
        coordinator._weightAdjustmentRecommendation.value = null
        coordinator._repCount.value = RepCount()
        coordinator._repRanges.value = null
        coordinator.setRepMetrics.clear()
        coordinator.deferAutoStopDeadlineMs = 0L
        coordinator.repBoundaryTimestamps.value = emptyList()
        coordinator.warmupRepEventSampleMs = 0L
        coordinator.warmupCompleteTimeMs = 0
        // Reset variable warm-up state
        coordinator._currentWarmupSetIndex.value = -1
        coordinator.preWarmupWorkingParameters = null
        coordinator._selectedBodyweightVariants.value = emptyMap()
        coordinator.bodyweightCompletionVariantOverride = null
        coordinator.clearActiveRackSelection()
    }

    /**
     * Tell the user what [CommandLimits.resolve] capped, once per command that actually
     * reached the machine. Stored routine values are deliberately left as they are, so
     * without this the set would just quietly run lighter than the plan says.
     *
     * Published as drainable state rather than an event: Just Lift skips the countdown and
     * navigates to the screen that shows feedback only once the state turns Active, so an
     * emission on the replay-0 feedback flow would be dropped with no subscriber.
     *
     * @param isEchoCommand true when the 32-byte Echo control frame was sent. That frame
     *   encodes neither a target weight nor a per-rep progression, so a resolution that
     *   trimmed either of them capped nothing that was going to be commanded.
     */
    private fun emitCommandLimitNotice(limits: CommandLimits.Resolution, isEchoCommand: Boolean) {
        if (isEchoCommand || !limits.cappedAnything) {
            coordinator._commandLimitNotice.value = null
            return
        }
        val notice = buildString {
            if (limits.weightCapped) {
                append("Weight capped to ${formatLimitKg(limits.maxWeightPerCableKg)} kg/cable ")
                append(if (limits.modelKnown) "for this trainer" else "(trainer model not recognised)")
            }
            if (limits.progressionCapped) {
                if (isNotEmpty()) append(". ")
                append("Progression capped to ${formatLimitKg(CommandLimits.MAX_PROGRESSION_KG)} kg/rep")
            }
        }
        Logger.w { "CommandLimits: $notice" }
        coordinator._commandLimitNotice.value = notice
    }

    private fun formatLimitKg(valueKg: Float): String {
        val rounded = kotlin.math.round(valueKg)
        return if (kotlin.math.abs(valueKg - rounded) < 0.01f) rounded.toInt().toString() else valueKg.toString()
    }

    fun updateWorkoutParameters(params: WorkoutParameters) {
        if (params != coordinator._workoutParameters.value) oldSchoolFastLoadAdmission.cancelReview()
        supersedeConfigurationInputIntent()
        // Defense: reject near-zero weight writes in Just Lift mode.
        // The JustLiftScreen param-sync LaunchedEffect can fire before defaults
        // are loaded, writing the hardcoded initial value (0.453592f). Guard
        // against this race by preserving the current weight when the incoming
        // value is suspiciously low and Just Lift mode is active.
        val safeParams = if (params.isJustLift && params.weightPerCableKg < Constants.JUST_LIFT_MIN_VALID_WEIGHT_KG) {
            val currentWeight = coordinator._workoutParameters.value.weightPerCableKg
            if (currentWeight >= Constants.JUST_LIFT_MIN_VALID_WEIGHT_KG) {
                Logger.w { "updateWorkoutParameters: Rejected near-zero weight ${params.weightPerCableKg}kg in Just Lift — preserving ${currentWeight}kg" }
                params.copy(weightPerCableKg = currentWeight)
            } else {
                params
            }
        } else {
            params
        }

        val currentState = coordinator._workoutState.value
        val preserveDuringTransition = currentState is WorkoutState.Idle ||
            currentState is WorkoutState.Resting ||
            currentState is WorkoutState.SetSummary
        executionGuard.mutateConfigurationInputs {
            if (preserveDuringTransition) {
                coordinator._userAdjustedWeightDuringRest = true
            }
            coordinator._workoutParameters.value = safeParams
        }
        if (preserveDuringTransition) {
            Logger.d("updateWorkoutParameters: User edited params in ${currentState::class.simpleName} - will preserve on transition")
        }
    }

    fun updateActiveRackSelection(itemIds: List<String>) {
        supersedeConfigurationInputIntent()
        val restTarget = currentRestRackTarget()
        // Issue #534: For body-weight exercises, recompute _currentRackLoadAdjustment
        // synchronously when the user toggles a vest / counterweight on the live-set
        // screen, so that applyBodyweightVolume (called from confirmBodyweightSetResult)
        // sees the new mass on the body-weight post-timer path.
        //
        // For cable exercises the rack-load snapshot is locked at startWorkout time
        // (see DWSMEquipmentRackTest "set start snapshot"): the BLE machine is already
        // lifting at the set-start weight, so a mid-set chip toggle must NOT mutate
        // the saved load fields on the session. We still update the active IDs
        // (so the next set / chip UI shows the new state) but skip the adjustment
        // recompute and skip the workoutParameters mirror copy.
        val distinctIds = itemIds.filter { it.isNotBlank() }.distinct()
        restTarget?.let { target ->
            pendingRestRackSelections[target] = PendingRestRackSelection(
                itemIds = distinctIds,
                behaviorOverrides = pendingRestRackSelections[target]?.behaviorOverrides
                    ?: coordinator._activeRackBehaviorOverrides.value,
            )
        }
        val currentExercise = coordinator._loadedRoutine.value
            ?.exercises
            ?.getOrNull(coordinator._currentExerciseIndex.value)
        val isBodyweight = currentExercise?.exercise?.isBodyweight == true
        if (isBodyweight) {
            val resolvedItems = equipmentRackRepository.rackItems.value
                .filter { it.enabled && it.id in distinctIds }
            val currentParams = coordinator._workoutParameters.value
            val physicalCableCount = currentExercise.exercise.preferredCableCount ?: 1
            val adjustment = applyEquipmentRackLoadUseCase.calculate(
                programmedWeightPerCableKg = currentParams.weightPerCableKg,
                physicalCableCount = physicalCableCount,
                selectedItems = resolvedItems,
                isEchoMode = currentParams.isEchoMode,
                validatorMinimumPerCableKg = validatorSafeMinimum(currentParams),
                behaviorOverrides = coordinator._activeRackBehaviorOverrides.value,
            )
            val itemsJson = rackJson.encodeToString(
                ListSerializer(RackItem.serializer()),
                resolvedItems,
            )
            executionGuard.mutateConfigurationInputs {
                coordinator.setActiveRackSelection(
                    itemIds = distinctIds,
                    precomputedAdjustment = adjustment,
                    precomputedItemsJson = itemsJson,
                )
            }
        } else {
            executionGuard.mutateConfigurationInputs {
                coordinator.setActiveRackSelection(distinctIds)
            }
        }
    }

    fun updateActiveRackBehaviorOverrides(overrides: Map<String, RackItemBehavior>) {
        currentRestRackTarget()?.let { target ->
            pendingRestRackSelections[target] = PendingRestRackSelection(
                itemIds = pendingRestRackSelections[target]?.itemIds ?: coordinator._activeRackItemIds.value,
                behaviorOverrides = overrides,
            )
        }
        publishLoadedRoutineRackBehaviorOverrides(
            updatedRoutine = null,
            overrides = overrides,
        )
    }

    private fun applyPendingRestRackSelection(target: Pair<Int, Int>): Boolean {
        val pending = pendingRestRackSelections.remove(target) ?: return false
        val exercise = coordinator._loadedRoutine.value?.exercises?.getOrNull(target.first)
        val params = coordinator._workoutParameters.value
        val selectedItems = equipmentRackRepository.rackItems.value
            .filter { it.enabled && it.id in pending.itemIds }
        val adjustment = applyEquipmentRackLoadUseCase.calculate(
            programmedWeightPerCableKg = params.weightPerCableKg,
            physicalCableCount = exercise?.exercise?.preferredCableCount ?: 1,
            selectedItems = selectedItems,
            isEchoMode = params.isEchoMode,
            validatorMinimumPerCableKg = validatorSafeMinimum(params),
            behaviorOverrides = pending.behaviorOverrides,
        )
        coordinator._activeRackBehaviorOverrides.value = pending.behaviorOverrides
        coordinator.setActiveRackSelection(
            itemIds = pending.itemIds,
            precomputedAdjustment = adjustment,
            precomputedItemsJson = rackJson.encodeToString(
                ListSerializer(RackItem.serializer()),
                selectedItems,
            ),
        )
        return true
    }

    private fun currentRestRackTarget(): Pair<Int, Int>? {
        if (coordinator._workoutState.value !is WorkoutState.Resting) return null
        val routine = coordinator._loadedRoutine.value ?: return null
        return flowDelegate?.getNextStep(
            routine,
            coordinator._currentExerciseIndex.value,
            coordinator._currentSetIndex.value,
        )
    }

    fun updateLoadedRoutineRackBehaviorOverrides(
        updatedRoutine: Routine,
        overrides: Map<String, RackItemBehavior>,
    ) {
        publishLoadedRoutineRackBehaviorOverrides(
            updatedRoutine = updatedRoutine,
            overrides = overrides,
        )
    }

    private fun publishLoadedRoutineRackBehaviorOverrides(
        updatedRoutine: Routine?,
        overrides: Map<String, RackItemBehavior>,
    ) {
        supersedeConfigurationInputIntent()
        val routine = updatedRoutine ?: coordinator._loadedRoutine.value
        val currentExercise = routine
            ?.exercises
            ?.getOrNull(coordinator._currentExerciseIndex.value)
        val activeIds = coordinator._activeRackItemIds.value.toList()
        val rackUpdate = currentExercise?.let { exercise ->
            val resolvedItems = equipmentRackRepository.rackItems.value
                .filter { it.enabled && it.id in activeIds }
            val currentParams = coordinator._workoutParameters.value
            val adjustment = applyEquipmentRackLoadUseCase.calculate(
                programmedWeightPerCableKg = currentParams.weightPerCableKg,
                physicalCableCount = exercise.exercise.preferredCableCount ?: 1,
                selectedItems = resolvedItems,
                isEchoMode = currentParams.isEchoMode,
                validatorMinimumPerCableKg = validatorSafeMinimum(currentParams),
                behaviorOverrides = overrides,
            )
            adjustment to rackJson.encodeToString(
                ListSerializer(RackItem.serializer()),
                resolvedItems,
            )
        }
        executionGuard.mutateConfigurationInputs {
            if (updatedRoutine != null) {
                coordinator._loadedRoutine.value = updatedRoutine
            }
            coordinator._activeRackBehaviorOverrides.value = overrides
            rackUpdate?.let { (adjustment, itemsJson) ->
                coordinator.setActiveRackSelection(
                    itemIds = activeIds,
                    precomputedAdjustment = adjustment,
                    precomputedItemsJson = itemsJson,
                )
            }
        }
    }

    fun clearActiveRackSelection() {
        executionGuard.mutateConfigurationInputs {
            coordinator.clearActiveRackSelection()
        }
    }

    /**
     * Internal parameter updates used by manager-driven transitions.
     *
     * Unlike [updateWorkoutParameters], this intentionally does NOT mark the
     * parameters as user-adjusted during rest.
     */
    fun setWorkoutParametersInternal(params: WorkoutParameters) {
        executionGuard.mutateConfigurationInputs {
            coordinator._userAdjustedWeightDuringRest = false
            coordinator._workoutParameters.value = params
        }
    }

    internal fun mutateConfigurationInputs(block: () -> Unit) {
        executionGuard.mutateConfigurationInputs(block)
    }

    internal fun mutateConfigurationInputsIf(
        candidateStillCurrent: () -> Boolean,
        block: () -> Unit,
    ): Boolean = executionGuard.mutateConfigurationInputsIf(candidateStillCurrent, block)

    internal fun <T> captureConfigurationInputs(block: () -> T): ConfigurationInputCapture<T> = executionGuard.captureConfigurationInputs(block)

    internal fun supersedeConfigurationInputIntent() {
        executionGuard.mutateConfigurationInputs { }
    }

    internal fun beginConfigurationInputMutation(): ConfigurationInputMutationToken = executionGuard.beginConfigurationInputMutation()

    internal fun endConfigurationInputMutation(token: ConfigurationInputMutationToken) {
        executionGuard.endConfigurationInputMutation(token)
    }

    private fun rejectStart(reason: StartRejectionReason) {
        val message = when (reason) {
            StartRejectionReason.TEARING_DOWN -> "Finishing previous workout…"
            StartRejectionReason.RECOVERY_REQUIRED -> "Trainer reset didn't complete"
            StartRejectionReason.PROFILE_SWITCHING -> "Profile switch in progress"
            StartRejectionReason.NOT_CONNECTED -> "Connect to your trainer first"
        }
        coordinator._userFeedbackEvents.tryEmit(message)
        connectionLogRepository.info(
            LogEventType.WORKOUT_EXECUTION,
            "Workout start rejected",
            details = "reason=${reason.name}",
        )
    }

    private fun failStart(lease: ExecutionLease, priorWorkoutState: WorkoutState): Boolean {
        bodyweightCompletionGate.invalidate(lease)
        clearDangerZoneCountdownOverride(lease)
        if (!executionGuard.invalidate(lease, ExecutionInvalidationReason.START_FAILED)) return false
        // Issue #1428: the lifter whose turn this was never got a running set.
        if (lease.attribution != null) coordinator.partnerPolicy?.onSetStartFailed()
        discardTeardownReadyContinuation(lease)
        executionGuard.cancelPresentationJobsFor(lease)
        repFreshnessGate.invalidate(lease)
        if (coordinator.currentSessionId == lease.sessionId) {
            coordinator.currentSessionId = null
        }
        if (coordinator._currentWarmupSetIndex.value >= 0) {
            coordinator.preWarmupWorkingParameters?.let { workingParams ->
                coordinator._workoutParameters.value = workingParams
            }
        }
        coordinator._workoutState.value = if (priorWorkoutState is WorkoutState.Idle) {
            priorWorkoutState
        } else {
            WorkoutState.Idle
        }
        return true
    }

    private enum class StartRejectionReason {
        TEARING_DOWN,
        RECOVERY_REQUIRED,
        PROFILE_SWITCHING,
        NOT_CONNECTED,
    }

    fun startWorkout(
        skipCountdown: Boolean = false,
        isJustLiftMode: Boolean = false,
        autoStartReadyCue: Boolean = false,
    ) {
        if (coordinator.finalRestDecision.value != null || coordinator.currentRoutineSessionId in finishRetries.value) return
        // Issue #1391: while a remote set-control operation owns the no-autostart
        // authority, no path may start a set — not handle auto-start, not a warm-up
        // fast-path successor, not a queued successor start. The phone/watch START
        // path (RoutineFlowManager.startSetFromReady) runs outside the window.
        if (isRemoteSetControlHoldActive()) {
            Logger.d("ActiveSessionEngine") { "startWorkout suppressed: remote set-control hold active" }
            return
        }
        when (coordinator._restTransitionPlan.value) {
            is RestTransitionPlan.UnresolvedDropOffer,
            is RestTransitionPlan.AcceptedRetry,
            -> return

            else -> Unit
        }
        if (acceptedRetryStartClaim.value != null) return
        val exercise = coordinator._loadedRoutine.value?.exercises?.getOrNull(coordinator._currentExerciseIndex.value)
        if (exercise?.exercise?.isBodyweight != true && deferStartUntilOwnedResetCompletes(skipCountdown, isJustLiftMode)) {
            return
        }
        val parameters = coordinator._workoutParameters.value
        val fastLoadAdmissionId = if (
            oldSchoolFastLoadPolicy.enabled &&
                isJustLiftMode &&
                parameters.isJustLift &&
                parameters.programMode is ProgramMode.OldSchool
        ) {
            oldSchoolFastLoadAdmission.claimHandleStart(parameters) ?: return
        } else {
            null
        }
        executionGuard.supersedeQueuedSuccessors()
        supersedePendingResetStart()
        val started = startWorkoutInternal(
            skipCountdown = skipCountdown,
            isJustLiftMode = isJustLiftMode,
            retryRequest = null,
            queuedSuccessorToken = null,
            queuedStartCandidate = null,
            autoStartReadyCue = autoStartReadyCue,
            oldSchoolFastLoadAdmissionId = fastLoadAdmissionId,
        )
        if (started == null && fastLoadAdmissionId != null) oldSchoolFastLoadAdmission.finish(fastLoadAdmissionId)
    }

    internal fun hasOwnedResetTeardown(profileId: String): Boolean {
        val owner = resetMachineTeardownOwner.value ?: return false
        return owner.lease.profileId == profileId &&
            executionGuard.captureMachineTeardownLease()?.sameExecutionAs(owner.lease) == true
    }

    private fun deferStartUntilOwnedResetCompletes(
        skipCountdown: Boolean,
        isJustLiftMode: Boolean,
    ): Boolean {
        val resetOwner = resetMachineTeardownOwner.value ?: return false
        val teardownLease = executionGuard.captureMachineTeardownLease()
            ?.takeIf { it.sameExecutionAs(resetOwner.lease) }
            ?: return false
        var persistStart: (() -> Unit)? = null
        val preparedSuccessor = executionGuard.prepareNoCurrentSuccessor {
            persistStart = syncRoutineSessionContext()
            captureQueuedStartCandidate()
        }
        if (preparedSuccessor == null) {
            rejectStart(StartRejectionReason.PROFILE_SWITCHING)
            return true
        }
        val (successorToken, candidate) = preparedSuccessor
        persistStart?.invoke()
        val pending = PendingResetStart(
            owner = resetOwner,
            successorToken = successorToken,
            candidate = candidate,
            skipCountdown = skipCountdown,
            isJustLiftMode = isJustLiftMode,
        )
        while (true) {
            val existing = pendingResetStart.value
            if (existing != null && existing.owner != resetOwner) {
                rejectStart(StartRejectionReason.TEARING_DOWN)
                return true
            }
            if (pendingResetStart.compareAndSet(existing, pending)) break
        }
        if ((
                resetMachineTeardownOwner.value != resetOwner ||
                    executionGuard.captureMachineTeardownLease()?.sameExecutionAs(teardownLease) != true
                ) &&
            pendingResetStart.compareAndSet(pending, null)
        ) {
            startPendingResetSuccessor(pending)
        }
        return true
    }

    private fun startWorkoutInternal(
        skipCountdown: Boolean,
        isJustLiftMode: Boolean,
        retryRequest: RetryStartRequest?,
        queuedSuccessorToken: NoCurrentSuccessorToken? = null,
        queuedStartCandidate: QueuedStartCandidate? = null,
        autoStartReadyCue: Boolean = false,
        oldSchoolFastLoad: Boolean = false,
        oldSchoolFastLoadSnapshot: WorkoutParameters? = null,
        oldSchoolFastLoadAdmissionId: Long? = null,
    ): ExecutionLease? {
        // Issue #1391: queued/direct successor starts share this boundary; while a
        // remote set-control operation holds the no-autostart authority none may run.
        if (isRemoteSetControlHoldActive()) {
            Logger.d("ActiveSessionEngine") { "startWorkoutInternal suppressed: remote set-control hold active" }
            return null
        }
        if (retryRequest != null && !ownsAcceptedRetryStartClaim(retryRequest)) return null
        if ((queuedSuccessorToken == null) != (queuedStartCandidate == null)) return null
        val ordinaryConfigurationInputEpoch = if (retryRequest == null && queuedSuccessorToken == null) {
            executionGuard.captureConfigurationInputEpoch()
        } else {
            null
        }
        val ordinaryExternalCommandInputStamp = if (retryRequest == null && queuedSuccessorToken == null) {
            captureExternalCommandInputStamp()
        } else {
            null
        }
        val expectedExternalCommandInputStamp = retryRequest?.externalCommandInputStamp
            ?: queuedStartCandidate?.externalCommandInputStamp
            ?: ordinaryExternalCommandInputStamp
        val readyProfile = userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready
        if (readyProfile == null) {
            Logger.w { "Workout start ignored while profile context is switching" }
            rejectStart(StartRejectionReason.PROFILE_SWITCHING)
            return null
        }
        if (expectedExternalCommandInputStamp == null ||
            readyProfile.profile.id != expectedExternalCommandInputStamp.profileId ||
            captureExternalCommandInputStamp() != expectedExternalCommandInputStamp
        ) {
            return null
        }
        if (retryRequest != null && readyProfile.profile.id != retryRequest.profileId) {
            return null
        }
        val coordinatorExercise = coordinator._loadedRoutine.value?.exercises?.getOrNull(coordinator._currentExerciseIndex.value)
        if (queuedStartCandidate != null && captureQueuedStartCandidate() != queuedStartCandidate) {
            return null
        }
        val currentExercise = queuedStartCandidate?.routineExercise ?: coordinatorExercise
        if (retryRequest != null &&
            (
                coordinator._currentExerciseIndex.value != retryRequest.exerciseIndex ||
                    coordinator._currentSetIndex.value != retryRequest.setIndex ||
                    currentExercise == null ||
                    currentExercise.id != retryRequest.routineExerciseId ||
                    !retryCommandMatchesCurrentExercise(retryRequest, currentExercise)
                )
        ) {
            return null
        }
        val isBodyweightAtStart = currentExercise?.exercise?.isBodyweight ?: false
        val requiresMachine = !isBodyweightAtStart
        if (requiresMachine) {
            when (executionGuard.machineTeardownState.value) {
                is MachineTeardownState.TearingDown -> {
                    rejectStart(StartRejectionReason.TEARING_DOWN)
                    return null
                }

                is MachineTeardownState.RecoveryRequired -> {
                    rejectStart(StartRejectionReason.RECOVERY_REQUIRED)
                    return null
                }

                MachineTeardownState.Ready -> Unit
            }
        }
        if (requiresMachine && bleRepository.connectionState.value !is ConnectionState.Connected) {
            rejectStart(StartRejectionReason.NOT_CONNECTED)
            return null
        }

        val frameParams = coordinator._workoutParameters.value
        val acceptedFastLoad = oldSchoolFastLoadAdmissionId?.let {
            oldSchoolFastLoadAdmission.isFastLoad(it, frameParams)
        } == true && oldSchoolFastLoadPolicy.enabled &&
            isJustLiftMode && frameParams.isJustLift &&
            frameParams.programMode is ProgramMode.OldSchool && !frameParams.isEchoMode
        val seedParams = oldSchoolFastLoadSnapshot
            ?: retryRequest?.params
            ?: queuedStartCandidate?.workoutParameters
            ?: coordinator._workoutParameters.value
        val durationSeconds = currentExercise?.executionTimedDurationSeconds
        val warmupIndexAtStart = queuedStartCandidate?.warmupSetIndex ?: coordinator._currentWarmupSetIndex.value
        val variableWarmupTarget = warmupIndexAtStart
            .takeIf { it >= 0 }
            ?.let { currentExercise?.warmupSets?.getOrNull(it)?.reps }
        val isTimedCableAtStart = requiresMachine && durationSeconds != null && variableWarmupTarget == null
        val leaseTarget = if (isBodyweightAtStart || isTimedCableAtStart) {
            0
        } else {
            variableWarmupTarget ?: seedParams.reps
        }
        // F-070: the "no rep target" half of this decision is
        // WorkoutParameters.usesUnlimitedRepTarget - the same predicate the PROGRAM packet's
        // 0xFF sentinel reads. isJustLiftMode is OR'd in here exactly as it is folded into
        // the params the packet is built from (`isJustLift = isJustLiftMode || ...`), so the
        // lease and the frame agree. The remaining conjuncts are lease-only: a bodyweight,
        // timed-cable or variable-warm-up set sends no unlimited frame at all.
        val usesUnlimitedRepTarget = requiresMachine &&
            !isBodyweightAtStart &&
            !isTimedCableAtStart &&
            variableWarmupTarget == null &&
            (isJustLiftMode || seedParams.usesUnlimitedRepTarget)
        // Issue #1428: in a partner workout the set belongs to whoever's turn it is. A drop-set
        // retry stays with the lifter of the set it retries; Just Lift is never partnered.
        val setAttribution = when {
            isJustLiftMode || seedParams.isJustLift -> null
            retryRequest != null -> retryRequest.expectedSource?.attribution
            else -> coordinator.partnerPolicy?.attributionForNextSet()
        }
        // A turn handed out here that never becomes a running set is handed back, so the
        // partner workout does not think its lifter is still mid-set.
        val partnerTurnTaken = retryRequest == null && setAttribution != null
        fun abandonPartnerTurn() {
            if (partnerTurnTaken) coordinator.partnerPolicy?.onSetStartFailed()
        }
        if (setAttribution != null &&
            setAttribution.persistence == SetPersistence.SAVE &&
            setAttribution.profileId != readyProfile.profile.id &&
            userProfileRepository.allProfiles.value.none { it.id == setAttribution.profileId }
        ) {
            Logger.w { "Partner set start ignored: profile ${setAttribution.profileId} is not available" }
            abandonPartnerTurn()
            rejectStart(StartRejectionReason.PROFILE_SWITCHING)
            return null
        }
        val outgoingLease = executionGuard.currentLease
        // Issue #1392 (SD4 / P3 remainder): derive the ONE frozen execution target
        // plan BEFORE lease/packet/counter creation, then propagate it through the
        // seed so every consumer reads one identical effective target. Warmup reps
        // actually applied at the packet/counter path are the firmware warmup buffer
        // forced onto every cable command (Constants.DEFAULT_WARMUP_REPS); bodyweight
        // sets send no frame and apply none. An impossible plan does NOT arm POWER
        // and fails safe to inert REP behavior.
        // Issue #1392: POWER arms only when the trainer's monitor packets carry signed
        // per-cable velocity. Otherwise the set runs to its rep target and the HUD says why.
        // A routine set (single-exercise runs included) arms the target of the exercise it
        // belongs to, whichever path started it: Set Ready, autoplay into the next set or
        // exercise, the rest timer or a retry. The seam follows, so the HUD and read-backs
        // show the same settings. A set outside a routine (Just Lift) keeps the settings
        // published from its parameters.
        val routineExerciseAtStart = currentExercise.takeUnless { isJustLiftMode || seedParams.isJustLift }
        val powerRuntimeAtStart = if (routineExerciseAtStart != null) {
            powerLossRuntimeSettingsForRoutineSet(routineExerciseAtStart, seedParams)
                .also(coordinator::updatePowerLossSettings)
        } else {
            coordinator.powerLossRuntimeSettings.value
        }
        val powerSignalAtStart = powerRuntimeAtStart.targetMode == TargetMode.POWER &&
            powerLossControlSource.signalAvailable()
        val frozenTargetPlan = deriveFrozenExecutionTargetPlan(
            runtime = powerRuntimeAtStart.copy(signalAvailable = powerSignalAtStart),
            isEchoMode = seedParams.isEchoMode,
            isJustLift = isJustLiftMode || seedParams.isJustLift,
            isAmrap = seedParams.isAMRAP,
            isBodyweight = isBodyweightAtStart,
            isTimedCable = isTimedCableAtStart,
            isVariableWarmupSet = variableWarmupTarget != null,
            warmupRepsApplied = if (isBodyweightAtStart) 0 else Constants.DEFAULT_WARMUP_REPS,
            nowMs = currentTimeMillis(),
        )
        val powerFallbackReason = powerLossFallbackReasonFor(
            runtime = powerRuntimeAtStart,
            signalAvailable = powerSignalAtStart,
            plan = frozenTargetPlan,
            isBodyweight = isBodyweightAtStart,
            isTimedCable = isTimedCableAtStart,
            isVariableWarmupSet = variableWarmupTarget != null,
        )
        if (powerFallbackReason != null) {
            Logger.w { "Power-loss target not armed for this set ($powerFallbackReason); using the rep target" }
        }
        val executionSeed = ExecutionSeed(
            sessionId = KmpUtils.randomUUID(),
            profileId = readyProfile.profile.id,
            requiresMachine = requiresMachine,
            workingRepTarget = leaseTarget,
            isBodyweight = isBodyweightAtStart,
            isJustLift = isJustLiftMode || seedParams.isJustLift,
            isAmrap = seedParams.isAMRAP,
            isTimedCable = isTimedCableAtStart,
            usesUnlimitedRepTarget = usesUnlimitedRepTarget,
            attribution = setAttribution,
            targetPlan = frozenTargetPlan,
            powerFallbackReason = powerFallbackReason,
        )
        beforeExecutionBeginForTest?.invoke()
        val leaseResult = when {
            retryRequest?.restoredOwnerToken != null -> executionGuard.beginRestoredSuccessorExecution(
                owner = retryRequest.restoredOwnerToken,
                seed = executionSeed,
                candidateStillCurrent = { restoredRetryCandidateStillCurrent(retryRequest) },
            )

            retryRequest != null -> executionGuard.beginSuccessorExecution(retryRequest.expectedSource, executionSeed)

            queuedSuccessorToken != null -> executionGuard.beginNoCurrentSuccessorExecution(
                token = queuedSuccessorToken,
                seed = executionSeed,
                candidateStillCurrent = { captureQueuedStartCandidate() == queuedStartCandidate },
            )

            else -> executionGuard.beginExecution(executionSeed)
        }
        val lease = leaseResult.getOrElse {
            abandonPartnerTurn()
            when (executionGuard.machineTeardownState.value) {
                is MachineTeardownState.RecoveryRequired -> rejectStart(StartRejectionReason.RECOVERY_REQUIRED)
                else -> rejectStart(StartRejectionReason.TEARING_DOWN)
            }
            return null
        }
        retryRequest?.restoredOwnerToken?.let { owner ->
            clearRestoredRuntimeOwnerIfOwned(owner)
            clearRestoredTeardownRetryOwnerIfOwned(owner)
        }
        if (!lease.creditsRoutineOwner) {
            nonOwnerAttemptSourceSessionIds.update { it + lease.sessionId }
        }
        if (queuedStartCandidate != null && captureQueuedStartCandidate() != queuedStartCandidate) {
            executionGuard.invalidate(lease, ExecutionInvalidationReason.START_FAILED)
            abandonPartnerTurn()
            return null
        }
        outgoingLease?.let(::discardTeardownReadyContinuation)
        afterExecutionBegin(outgoingLease?.executionId, lease.executionId)
        if (queuedStartCandidate != null && !queuedStartIdentityStillCurrent(queuedStartCandidate)) {
            executionGuard.invalidate(lease, ExecutionInvalidationReason.START_FAILED)
            abandonPartnerTurn()
            return null
        }
        bodyweightCompletionGate.beginExecution(lease)
        // Issue #1428: heart-rate telemetry is recorded only for sets lifted by the strap owner.
        if (lease.recordsHeartRate) hrmBleManager?.startSessionRecording(
            sessionId = lease.sessionId,
            phase = if (coordinator._repCount.value.warmupReps > 0 && !coordinator._repCount.value.isWarmupComplete) "WARMUP" else "WORKING_SET",
            // Routine reconnect belongs to the validated boundary below, not recording setup.
            reconnectIfDisconnected = executionSeed.isJustLift || currentExercise == null || isSingleExerciseMode(coordinator),
        )
        if (!installBiomechanicsContext(lease)) {
            abandonPartnerTurn()
            return null
        }
        retryRetainedWorkoutExitPersistence()
        executionContext = null
        val priorWorkoutState = coordinator._workoutState.value

        Logger.d { "startWorkout called: skipCountdown=$skipCountdown, isJustLiftMode=$isJustLiftMode" }
        Logger.d { "startWorkout: loadedRoutine=${coordinator._loadedRoutine.value?.name}, params=${coordinator._workoutParameters.value}" }

        cancelJustLiftEggTimer()
        coordinator.stopWorkoutInProgress.value = false
        coordinator._weightAdjustmentRecommendation.value = null
        resetAutoStopState()
        coordinator.skipCountdownRequested = skipCountdown
        coordinator.currentSessionId = lease.sessionId

        // Reset rep quality scorer for fresh set
        coordinator.repQualityScorer.reset()
        coordinator._latestRepQuality.value = null
        // F3 (stall-detection audit): a set start must never inherit the previous
        // set's biomech/VBT state. The Phase 35C variable warm-up fast path in
        // handleSetCompletion returns early — before its biomech/VBT reset block —
        // so a warm-up set's firstRepMcv (at a fraction of working weight) and the
        // one-shot VBT alert flags leaked into the first working set. Resetting here
        // covers every set-start path; the handleSetCompletion resets remain (they
        // must run before the summary is displayed) and are idempotent with these.
        coordinator.repBoundaryTimestamps.value = emptyList()
        coordinator.warmupRepEventSampleMs = 0L
        // Reset quality streak only at actual workout start, not between sets.
        // skipCountdown=true indicates a set-to-set transition within the same workout.
        if (!skipCountdown) {
            gamificationManager.resetQualityStreak()
        }

        coordinator.workoutJob?.cancel()

        coordinator._workoutState.value = WorkoutState.Initializing
        if (retryRequest == null && queuedStartCandidate == null) syncRoutineSessionContext()?.invoke()
        val routineSessionIdAtStart = retryRequest?.routineSessionId
            ?: queuedStartCandidate?.routineSessionId
            ?: coordinator.currentRoutineSessionId
        val routineIdAtStart = retryRequest?.routineId
            ?: queuedStartCandidate?.routineId
            ?: coordinator.currentRoutineId
        val routineNameAtStart = queuedStartCandidate?.routineName ?: coordinator.currentRoutineName
        val exerciseIndexAtStart = queuedStartCandidate?.exerciseIndex ?: coordinator._currentExerciseIndex.value
        val setIndexAtStart = queuedStartCandidate?.setIndex ?: coordinator._currentSetIndex.value
        val warmupSetIndexAtStart = queuedStartCandidate?.warmupSetIndex ?: coordinator._currentWarmupSetIndex.value
        val cycleIdAtStart = queuedStartCandidate?.cycleId ?: coordinator.activeCycleId
        val cycleDayNumberAtStart = queuedStartCandidate?.cycleDayNumber ?: coordinator.activeCycleDayNumber

        coordinator.workoutJob = scope.launch {
            var configMayHaveReachedMachine = false
            var commandValidationFailed = false
            var recoveryTeardownScheduled = false
            var configurationTeardownHandedOff = false
            var retryStartCommitted = false
            try {
                if (queuedStartCandidate != null && captureQueuedStartCandidate() != queuedStartCandidate) {
                    failStart(lease, priorWorkoutState)
                    return@launch
                }
                val baseParams = oldSchoolFastLoadSnapshot
                    ?: retryRequest?.params
                    ?: queuedStartCandidate?.workoutParameters
                    ?: coordinator._workoutParameters.value

                if (retryRequest != null && !hasRetryPersistenceAuthority(retryRequest)) {
                    failRetryStartAndRecover(retryRequest, lease, priorWorkoutState)
                    return@launch
                }

                val isBodyweight = currentExercise?.exercise?.isBodyweight ?: false
                // Revalidate at execution start. Stored durations must satisfy the editor
                // contract; launch modifiers may safely reduce a valid duration below it.
                val exerciseDuration = currentExercise?.executionTimedDurationSeconds
                val bodyweightDuration = if (isBodyweight) exerciseDuration else null

                val plannedSetsAtStart = currentExercise?.let { exercise ->
                    completedSetRepository.getPlannedSets(exercise.id)
                }.orEmpty()
                val plannedSetAtStart = plannedSetsAtStart.singleOrNull { it.setNumber == setIndexAtStart }
                if (retryRequest != null &&
                    !restTransitionMutex.withLock {
                        retryStartStillAuthorizedLocked(
                            request = retryRequest,
                            lease = lease,
                            exercise = currentExercise,
                            plannedSets = plannedSetsAtStart,
                        )
                    }
                ) {
                    failRetryStartAndRecover(retryRequest, lease, priorWorkoutState)
                    return@launch
                }
                val params = captureRackLoadSnapshot(
                    params = baseParams,
                    currentExercise = currentExercise,
                    activeRackItemIds = queuedStartCandidate?.activeRackItemIds
                        ?: coordinator._activeRackItemIds.value,
                    behaviorOverrides = queuedStartCandidate?.activeRackBehaviorOverrides
                        ?: coordinator._activeRackBehaviorOverrides.value,
                )
                val selectedExerciseAtStart = currentExercise?.exercise ?: resolveSelectedExercise(params)
                val semanticSetType = when {
                    retryRequest != null -> retryRequest.logicalSetKey.setKind
                    currentExercise == null -> if (seedParams.isAMRAP) SetType.AMRAP else SetType.STANDARD
                    currentExercise.setReps.getOrNull(setIndexAtStart) == null -> SetType.AMRAP
                    currentExercise.isAMRAP && setIndexAtStart == currentExercise.setReps.lastIndex -> SetType.AMRAP
                    else -> SetType.STANDARD
                }
                val plannedSetTypeAtStart = plannedSetAtStart?.setType ?: semanticSetType
                val logicalSetKeyAtStart = retryRequest?.logicalSetKey ?: if (routineSessionIdAtStart != null && currentExercise != null) {
                    LogicalSetKey(
                        routineSessionId = routineSessionIdAtStart,
                        routineExerciseId = currentExercise.id,
                        setIndex = setIndexAtStart,
                        setKind = plannedSetTypeAtStart,
                    )
                } else {
                    null
                }
                // startWorkout is intentionally non-suspending. The durable seed is resolved
                // inside its existing start job, before activation or any machine command,
                // from the immutable key captured above rather than mutable coordinator state.
                val durableAttemptNumberAtStart = retryRequest?.attemptNumber ?: logicalSetKeyAtStart
                    ?.let { completedSetRepository.nextAttemptNumber(it) }
                    ?: 1
                // Issue #1428: a partner's or guest's turn reserves the routine owner's next
                // attempt number on its step but writes no owner row there. When the runtime
                // document's source is such a set, the next turn on the step continues from that
                // reservation instead of the durable owner attempts.
                val attemptNumberAtStart = if (retryRequest == null && logicalSetKeyAtStart != null) {
                    activeRuntimeDocument
                        ?.takeIf { document ->
                            document.restTransitionPlan == null &&
                                document.logicalSetKey == logicalSetKeyAtStart &&
                                document.sourceStableSessionId in nonOwnerAttemptSourceSessionIds.value &&
                                document.matchesRoutineIdentity(
                                    lease.profileId,
                                    routineIdAtStart,
                                    routineSessionIdAtStart,
                                )
                        }
                        ?.attemptStates
                        ?.singleOrNull { it.logicalSetKey == logicalSetKeyAtStart }
                        ?.nextAttemptNumber
                        ?.takeIf { it > durableAttemptNumberAtStart }
                        ?: durableAttemptNumberAtStart
                } else {
                    durableAttemptNumberAtStart
                }
                // Issue #1428: a partner's saved set is grouped into the partner's own routine
                // session, so it numbers its attempt there. Rest and retry authority keep the
                // routine owner's logical key above.
                val partnerRoutineSessionIdAtStart = lease.attribution
                    ?.takeIf { it.persistence == SetPersistence.SAVE }
                    ?.routineSessionId
                val savedAttemptNumberAtStart = if (partnerRoutineSessionIdAtStart != null && logicalSetKeyAtStart != null) {
                    completedSetRepository.nextAttemptNumber(
                        logicalSetKeyAtStart.copy(routineSessionId = partnerRoutineSessionIdAtStart),
                    )
                } else {
                    null
                }
                val retainedManualAttemptState = if (retryRequest == null && logicalSetKeyAtStart != null) {
                    activeRuntimeDocument
                        ?.takeIf { document ->
                            document.restTransitionPlan == null &&
                                document.matchesRoutineIdentity(
                                    lease.profileId,
                                    routineIdAtStart,
                                    routineSessionIdAtStart,
                                )
                        }
                        ?.attemptStates
                        ?.filter { it.logicalSetKey == logicalSetKeyAtStart }
                        ?.let { matchingStates ->
                            val state = matchingStates.singleOrNull()
                            val expectedReservation = state?.nextAttemptNumber == attemptNumberAtStart
                            val consumedRetryReservation = state?.nextAttemptNumber == attemptNumberAtStart + 1 &&
                                activeRuntimeDocument?.sourceAttemptNumber == attemptNumberAtStart - 1 &&
                                activeRuntimeDocument?.logicalSetKey == logicalSetKeyAtStart &&
                                state.acceptedDropCount > 0
                            if (matchingStates.size > 1 ||
                                (
                                    state != null &&
                                        (
                                            (!expectedReservation && !consumedRetryReservation) ||
                                                state.acceptedDropCount !in 0..2
                                            )
                                    )
                            ) {
                                failStart(lease, priorWorkoutState)
                                return@launch
                            }
                            state
                        }
                } else {
                    null
                }
                val routineIdentityAtStart = if (
                    routineIdAtStart != null && routineSessionIdAtStart != null &&
                    currentExercise != null && logicalSetKeyAtStart != null
                ) {
                    RoutineExecutionIdentity(
                        profileId = lease.profileId,
                        routineId = routineIdAtStart,
                        routineSessionId = routineSessionIdAtStart,
                        routineExerciseId = currentExercise.id,
                        logicalSetKey = logicalSetKeyAtStart,
                        plannedSetId = retryRequest?.plannedSetId ?: plannedSetAtStart?.id,
                        exerciseIndex = exerciseIndexAtStart,
                        setIndex = setIndexAtStart,
                    )
                } else {
                    null
                }
                val programmedBaseWeight = retryRequest?.programmedBaseWeightPerCableKg ?: currentExercise?.let { exercise ->
                    RoutineSetWeightResolver(
                        RoutineSetWeightRequest(
                            exercise = exercise,
                            setIndex = setIndexAtStart,
                            currentPrKg = null,
                            occurrenceMultiplier = 1f,
                            manualAdjustmentPerCableKg = null,
                        ),
                    )
                } ?: baseParams.weightPerCableKg
                val semanticAmrap = plannedSetTypeAtStart == SetType.AMRAP
                val startedContext = WorkoutExecutionContext(
                    lease = lease,
                    exerciseName = selectedExerciseAtStart?.name,
                    summaryCableCountHint = selectedExerciseAtStart?.summaryCableCountHint,
                    displayMultiplier = selectedExerciseAtStart?.displayMultiplier,
                    sessionBodyWeightKg = lease.attributedBodyWeightKg(resolvedSessionBodyWeightKg()),
                    routineSessionId = routineSessionIdAtStart,
                    routineId = routineIdAtStart,
                    routineName = routineNameAtStart,
                    cycleId = cycleIdAtStart,
                    cycleDayNumber = cycleDayNumberAtStart,
                    completionFacts = SetExecutionActivationFacts(
                        routineIdentity = routineIdentityAtStart,
                        attemptNumber = attemptNumberAtStart,
                        acceptedDropCount = retryRequest?.acceptedDropCount
                            ?: retainedManualAttemptState?.acceptedDropCount
                            ?: 0,
                        plannedSetType = plannedSetTypeAtStart,
                        programMode = baseParams.programMode,
                        programmedBaseWeightPerCableKg = programmedBaseWeight,
                        configuredStartWeightPerCableKg = retryRequest?.expectedWeightPerCableKg ?: baseParams.weightPerCableKg,
                        progressionKg = baseParams.progressionRegressionKg,
                        // Command reps=0 is valid for open-ended Just Lift without AMRAP.
                        // Completion metadata uses null for that sentinel, as the fallback does.
                        targetReps = leaseTarget.takeIf {
                            it > 0 && !semanticAmrap && !isTimedCableAtStart && !isBodyweightAtStart
                        },
                        isWarmup = warmupSetIndexAtStart >= 0,
                        isEcho = baseParams.isEchoMode,
                        isJustLift = isJustLiftMode || baseParams.isJustLift,
                        isBodyweight = isBodyweightAtStart,
                        isTimed = durationSeconds != null && variableWarmupTarget == null,
                        isAmrap = semanticAmrap,
                        isCableExercise = requiresMachine,
                        physicalCableCount = selectedExerciseAtStart?.preferredCableCount,
                        logicalPreRackCommandTemplate = params.copy(
                            // The command must retain the pre-rack programmed weight,
                            // while the remaining metadata is the resolved set-start
                            // rack snapshot (IDs, external load, counterweight).
                            weightPerCableKg = baseParams.weightPerCableKg,
                            activeRackItemIds = params.activeRackItemIds.toList(),
                        ),
                    ),
                    savedAttemptNumber = savedAttemptNumberAtStart,
                )
                if (!executionGuard.isCurrent(lease)) return@launch
                executionContext = startedContext

                // Ordinary starts commit to their countdown; queued/retry and direct starts
                // can still lose their configuration claim. Notify those only on activation.
                var boundaryRequested = false
                fun requestSetBoundary() {
                    if (!boundaryRequested && !executionSeed.isJustLift && routineIdentityAtStart != null &&
                        !routineIdentityAtStart.routineId.startsWith(DefaultWorkoutSessionManager.TEMP_SINGLE_EXERCISE_PREFIX) &&
                        executionGuard.isCurrent(lease)
                    ) {
                        boundaryRequested = true
                        onAcceptedRoutineSetStart()
                    }
                }
                fun requestCountdownBoundary() {
                    if (queuedStartCandidate == null && retryRequest == null &&
                        ordinaryConfigurationInputEpoch == executionGuard.captureConfigurationInputEpoch() &&
                        captureExternalCommandInputStamp() == expectedExternalCommandInputStamp
                    ) requestSetBoundary()
                }

                val isVariableWarmupActive = warmupSetIndexAtStart >= 0 &&
                    currentExercise?.warmupSets?.getOrNull(warmupSetIndexAtStart) != null
                val isTimedCableExercise = !isBodyweight && exerciseDuration != null && !isVariableWarmupActive
                coordinator.isCurrentWorkoutTimed = exerciseDuration != null && !isVariableWarmupActive
                coordinator.isCurrentTimedCableExercise = isTimedCableExercise
                coordinator._isCurrentExerciseBodyweight.value = isBodyweight

                Logger.d { "Issue227: startWorkout exercise type detection:" }
                Logger.d { "  - Exercise: ${currentExercise?.exercise?.name}" }
                Logger.d { "  - Equipment: '${currentExercise?.exercise?.equipment}'" }
                Logger.d { "  - Weight: ${currentExercise?.weightPerCableKg}kg" }
                Logger.d { "  - Duration: ${exerciseDuration}s" }
                Logger.d { "  - isBodyweight: $isBodyweight" }
                Logger.d { "  - isTimedCableExercise: $isTimedCableExercise" }

                // Issue #222: For ALL bodyweight exercises, skip machine commands
                if (isBodyweight) {
                    val effectiveDuration = bodyweightDuration ?: 30
                    Logger.d("Starting bodyweight exercise: ${currentExercise.exercise.name} for ${effectiveDuration}s (bodyweightDuration=$bodyweightDuration)")

                    Logger.d(tag = "ActiveSessionEngine") { "Issue #222 v6: Bodyweight start - keeping existing polling state (matching parent repo)" }

                    repCounter.reset()
                    repCounter.configure(
                        warmupTarget = 0,
                        workingTarget = 0,
                        isJustLift = false,
                        stopAtTop = params.stopAtTop,
                        isAMRAP = false,
                    )
                    coordinator._repCount.value = RepCount()
                    coordinator.warmupCompleteTimeMs = 0

                    if (!coordinator.skipCountdownRequested) {
                        requestCountdownBoundary()
                        startMotionStartDetection(lease)
                        for (i in 5 downTo 1) {
                            if (coordinator.skipCountdownRequested) break
                            if (!executionGuard.isCurrent(lease)) return@launch
                            coordinator._workoutState.value = WorkoutState.Countdown(i)
                            delay(1000)
                            if (!hasCurrentAuthority(lease, "bodyweight_countdown_after_delay")) return@launch
                        }
                        if (!hasCurrentAuthority(lease, "bodyweight_countdown_motion_cleanup")) return@launch
                        stopMotionStartDetection()
                    }

                    val activeLease = executionGuard.activate(
                        lease = lease,
                        cutoverTimestampMs = wallClockMillisProvider(),
                        expectedConfigurationInputEpoch = retryRequest?.configurationInputEpoch
                            ?: queuedSuccessorToken?.configurationInputEpoch
                            ?: ordinaryConfigurationInputEpoch,
                        inputAuthorityStillCurrent = {
                            captureExternalCommandInputStamp() == expectedExternalCommandInputStamp &&
                                (
                                    queuedStartCandidate == null ||
                                        captureQueuedStartCandidate() == queuedStartCandidate
                                    )
                        },
                    )
                    if (activeLease == null) {
                        if (retryRequest != null) {
                            failRetryStartAndRecover(retryRequest, lease, priorWorkoutState)
                        } else {
                            failStart(lease, priorWorkoutState)
                        }
                        return@launch
                    }
                    repFreshnessGate.resetFor(activeLease)
                    if (!executionGuard.isCurrent(activeLease)) return@launch
                    // Clear before Active is published (see the cable start path).
                    coordinator.collectedMetrics.clear()
                    coordinator._workoutState.value = WorkoutState.Active
                    requestSetBoundary()
                    coordinator.workoutStartTime = currentTimeMillis()
                    if (coordinator._loadedRoutine.value != null && coordinator.routineStartTime == 0L) {
                        coordinator.routineStartTime = coordinator.workoutStartTime
                    }
                    coordinator._hapticEvents.emit(HapticEvent.WORKOUT_START)
                    if (!hasCurrentAuthority(activeLease, "bodyweight_start_after_haptic")) return@launch

                    startBodyweightTimer(activeLease, effectiveDuration)

                    return@launch
                }

                // Normal cable-based exercise
                if (coordinator.previousExerciseWasBodyweight) {
                    coordinator.previousExerciseWasBodyweight = false
                }

                val effectiveWarmupReps = Constants.DEFAULT_WARMUP_REPS
                val effectiveParams = if (params.warmupReps != effectiveWarmupReps) {
                    Logger.d(tag = "ActiveSessionEngine") { "Issue #222: Forcing warmupReps=$effectiveWarmupReps for cable exercise (was ${params.warmupReps})" }
                    val updated = params.copy(warmupReps = effectiveWarmupReps)
                    coordinator._workoutParameters.value = updated
                    updated
                } else {
                    params
                }

                // Clear any deferred mid-set weight change flag (weight already applied to _workoutParameters)
                if (coordinator.pendingWeightChangeKg != null) {
                    Logger.d("ActiveSessionEngine: Deferred weight change of ${coordinator.pendingWeightChangeKg} kg applied at set start")
                    coordinator.pendingWeightChangeKg = null
                }

                Logger.d(tag = "ActiveSessionEngine") { "Cable workout starting - bodyweightSetsInRoutine=${coordinator.bodyweightSetsCompletedInRoutine}, exerciseIdx=${coordinator._currentExerciseIndex.value}, setIdx=${coordinator._currentSetIndex.value}, echo=${effectiveParams.isEchoMode}, mode=${effectiveParams.programMode}" }
                Logger.d(tag = "ActiveSessionEngine") { "BLE params: mode=${effectiveParams.programMode.displayName}, weight=${effectiveParams.weightPerCableKg}kg, reps=${effectiveParams.reps} (AMRAP=${effectiveParams.isAMRAP}), warmup=${effectiveParams.warmupReps}, progression=${effectiveParams.progressionRegressionKg}kg/rep" }
                Logger.d(tag = "ActiveSessionEngine") { "BLE params (cont): justLift=${effectiveParams.isJustLift}, echo=${effectiveParams.isEchoMode}, echoLevel=${effectiveParams.echoLevel.displayName}, eccentricLoad=${effectiveParams.eccentricLoad.percentage}%, stopAtTop=${effectiveParams.stopAtTop}, stallDetection=${effectiveParams.stallDetectionEnabled}" }
                Logger.d(tag = "ActiveSessionEngine") { "Issue203: setReps=${currentExercise?.setReps}, currentSetIndex=${coordinator._currentSetIndex.value}, isAMRAP=${effectiveParams.isAMRAP}" }

                // ===== Variable Warm-up Sets (Phase 35C: Issue #30) =====
                // When the exercise has warmupSets defined, override weight/reps for warm-up phase.
                // Each warm-up set is a separate BLE stop/start cycle at a percentage of working weight.
                val warmupSetIndex = coordinator._currentWarmupSetIndex.value
                val isInWarmupPhase = warmupSetIndex >= 0
                val hasVariableWarmupOverrideApplied: Boolean
                val warmupOverrideParams = if (isInWarmupPhase && currentExercise != null) {
                    val warmupSet = currentExercise.warmupSets.getOrNull(warmupSetIndex)
                    if (warmupSet != null) {
                        if (warmupSetIndex == 0 || coordinator.preWarmupWorkingParameters == null) {
                            coordinator.preWarmupWorkingParameters = effectiveParams
                        }
                        val warmupWeight = (effectiveParams.weightPerCableKg * warmupSet.percentOfWorking / 100f)
                            .coerceIn(Constants.MIN_WEIGHT_KG, Constants.MAX_WEIGHT_PER_CABLE_KG)
                        Logger.d {
                            "WarmupSet ${warmupSetIndex + 1}/${currentExercise.warmupSets.size}: " +
                                "${warmupSet.reps} reps @ ${warmupSet.percentOfWorking}% = ${warmupWeight}kg (working=${effectiveParams.weightPerCableKg}kg)"
                        }
                        hasVariableWarmupOverrideApplied = true
                        effectiveParams.copy(
                            weightPerCableKg = warmupWeight,
                            reps = warmupSet.reps,
                            warmupReps = Constants.DEFAULT_WARMUP_REPS, // Preserving 3-rep firmware warmup buffer for calibration
                            isAMRAP = false, // Warm-up sets are always fixed reps
                        )
                    } else {
                        Logger.w { "WarmupSet index $warmupSetIndex out of bounds for ${currentExercise.warmupSets.size} warmup sets - falling through to working set" }
                        coordinator._currentWarmupSetIndex.value = -1
                        hasVariableWarmupOverrideApplied = false
                        effectiveParams
                    }
                } else {
                    hasVariableWarmupOverrideApplied = false
                    effectiveParams
                }
                // Update coordinator params if warm-up override applied
                if (hasVariableWarmupOverrideApplied) {
                    coordinator._workoutParameters.value = warmupOverrideParams
                }

                val rackPhysicalCableCount = currentExercise?.exercise?.preferredCableCount
                    ?: resolveSelectedExercise(effectiveParams)?.preferredCableCount
                    ?: 1
                val rackSnapshotItems = coordinator._currentRackLoadAdjustment.value.selectedItems
                val bleParams = run {
                    val base = if (isTimedCableExercise) {
                        Logger.d { "Duration cable: overriding isAMRAP=true for BLE command (prevents machine rep limit)" }
                        warmupOverrideParams.copy(isAMRAP = true)
                    } else {
                        warmupOverrideParams
                    }
                    // Issue #481: Variable warm-up sets must never carry the working-set's
                    // per-rep weight progression to the machine — the firmware applies the
                    // increment to every rep, including warm-up reps. The warm-up override
                    // (inline above) intentionally inherits
                    // progressionRegressionKg so that _workoutParameters retains the working
                    // value for the warm-up→working transition (handleSetCompletion restores
                    // weight/reps but NOT progression). So zero it here for the BLE packet
                    // ONLY, leaving persisted state intact. Covers both the inline override
                    val sendingWarmupSet = hasVariableWarmupOverrideApplied
                    if (sendingWarmupSet && base.progressionRegressionKg != 0f) {
                        Logger.d { "Issue #481: zeroing per-rep progression for warm-up BLE packet (was ${base.progressionRegressionKg}kg)" }
                        base.copy(progressionRegressionKg = 0f)
                    } else {
                        base
                    }
                }.let { paramsForBle ->
                    applyRackToBleParams(
                        params = paramsForBle,
                        physicalCableCount = rackPhysicalCableCount,
                        selectedItems = rackSnapshotItems,
                        behaviorOverrides = coordinator._activeRackBehaviorOverrides.value,
                    )
                }

                if (retryRequest != null) {
                    currentCoroutineContext().ensureActive()
                    val freshPlannedSets = currentExercise?.let { exercise ->
                        completedSetRepository.getPlannedSets(exercise.id)
                    }.orEmpty()
                    currentCoroutineContext().ensureActive()
                    val retryStillAuthorized = restTransitionMutex.withLock {
                        retryStartStillAuthorizedLocked(
                            request = retryRequest,
                            lease = lease,
                            exercise = currentExercise,
                            plannedSets = freshPlannedSets,
                        )
                    }
                    if (!retryStillAuthorized ||
                        !retryRackCommandMatches(
                            request = retryRequest,
                            capturedRackParams = params,
                            bleParams = bleParams,
                            physicalCableCount = rackPhysicalCableCount,
                        )
                    ) {
                        failRetryStartAndRecover(retryRequest, lease, priorWorkoutState)
                        return@launch
                    }
                }

                // Issue #390: Defensive guard — if weight is suspiciously low for a non-JustLift
                // routine exercise, log a critical warning. This catches cases where unresolved
                // PR% weights or stale defaults produce near-zero BLE packet values.
                val routineExercise = currentExercise
                if (!bleParams.isJustLift && routineExercise != null &&
                    bleParams.weightPerCableKg < 2f && routineExercise.weightPerCableKg > 5f
                ) {
                    Logger.e(tag = "Issue390") {
                        "CRITICAL: BLE weight (${bleParams.weightPerCableKg}kg) is far below " +
                            "routine exercise weight (${routineExercise.weightPerCableKg}kg). " +
                            "The machine will receive near-zero weight! " +
                            "This is likely a weight resolution or parameter propagation bug."
                    }
                }

                // Reject model-independent malformed fields before the countdown and before
                // persisting a machine-safety arm. Weight/progression are resolved first so
                // valid imported values above a trainer limit remain clampable rather than
                // being rejected. The connected model is resolved again at the write boundary.
                val preflightModel = bleRepository.connectedModel
                val preflightCeilingKg = CommandLimits.maxWeightPerCableKg(preflightModel)
                val preflightLimits = CommandLimits.resolve(
                    weightKg = bleParams.weightPerCableKg,
                    progressionKg = bleParams.progressionRegressionKg,
                    model = preflightModel,
                )
                val preflightParams = bleParams.copy(
                    weightPerCableKg = preflightLimits.weightPerCableKg,
                    progressionRegressionKg = preflightLimits.progressionKg,
                )
                validateResolvedWorkoutCommand(
                    params = preflightParams,
                    isJustLiftMode = isJustLiftMode,
                    maxWeightPerCableKg = preflightCeilingKg,
                ).onFailure { error ->
                    Logger.e(error) { "Invalid BLE workout command parameters: ${error.message}" }
                    coordinator._bleErrorEvents.tryEmit("Invalid BLE workout command: ${error.message}")
                    if (retryRequest != null) {
                        failRetryStartAndRecover(retryRequest, lease, priorWorkoutState)
                    } else {
                        failStart(lease, priorWorkoutState)
                    }
                    return@launch
                }

                coordinator._repCount.value = RepCount()
                coordinator.warmupCompleteTimeMs = 0
                coordinator._currentHeuristicKgMax.value = 0f
                if (isJustLiftMode) {
                    repCounter.resetCountsOnly()
                } else {
                    repCounter.reset()
                }
                // Issue #411: Keep the 3-rep firmware warmup buffer (warmupReps = 3) for variable
                // warm-up sets. Because the machine firmware always consumes the first 3 reps
                // for ROM/cable calibration before incrementing repsSetCount, setting warmupReps = 0
                // in the BLE command reduced the machine's total capacity, causing the machine to
                // dump the load 3 reps early. By setting warmupReps = 3, the machine allows the full
                // count of working reps, and the rep counter correctly counts the first 3 calibration
                // reps as warmup and the remaining as working.
                val repCounterWarmupTarget = if (hasVariableWarmupOverrideApplied) {
                    warmupOverrideParams.warmupReps
                } else {
                    effectiveParams.warmupReps
                }
                repCounter.configure(
                    warmupTarget = repCounterWarmupTarget,
                    // Issue #1392 (SD4): the counter target is the frozen effective
                    // target — POWER's max-reps backstop, never the saved nominal
                    // (a nominal below the cap must never end a POWER set early).
                    workingTarget = if (isTimedCableExercise) {
                        0
                    } else {
                        lease.targetPlan
                            ?.takeIf { it.targetMode == TargetMode.POWER }
                            ?.maxWorkingReps
                            ?: warmupOverrideParams.reps
                    },
                    isJustLift = isJustLiftMode,
                    stopAtTop = warmupOverrideParams.stopAtTop,
                    isAMRAP = if (isTimedCableExercise) true else warmupOverrideParams.isAMRAP,
                )

                if (isTimedCableExercise) {
                    Logger.d { "Starting TIMED cable exercise: ${currentExercise.exercise.name} for ${exerciseDuration}s" }
                }

                if (!coordinator.skipCountdownRequested && !isJustLiftMode) {
                    requestCountdownBoundary()
                    startMotionStartDetection(lease)
                    for (i in 5 downTo 1) {
                        if (coordinator.skipCountdownRequested) break
                        if (!executionGuard.isCurrent(lease)) return@launch
                        coordinator._workoutState.value = WorkoutState.Countdown(i)
                        delay(1000)
                        if (!hasCurrentAuthority(lease, "cable_countdown_after_delay")) return@launch
                    }
                    if (!hasCurrentAuthority(lease, "cable_countdown_motion_cleanup")) return@launch
                    stopMotionStartDetection()
                }

                if (retryRequest != null) {
                    beforeAcceptedRetryConfigAuthorityForTest?.invoke()
                    currentCoroutineContext().ensureActive()
                    val finalPlannedSets = currentExercise?.let { exercise ->
                        completedSetRepository.getPlannedSets(exercise.id)
                    }.orEmpty()
                    currentCoroutineContext().ensureActive()
                    if (!hasRetryPersistenceAuthority(retryRequest)) {
                        failRetryStartAndRecover(retryRequest, lease, priorWorkoutState)
                        return@launch
                    }
                    val finalAuthority = restTransitionMutex.withLock {
                        retryStartStillAuthorizedLocked(
                            request = retryRequest,
                            lease = lease,
                            exercise = currentExercise,
                            plannedSets = finalPlannedSets,
                        )
                    }
                    if (!finalAuthority ||
                        !retryRackCommandMatches(
                            request = retryRequest,
                            capturedRackParams = params,
                            bleParams = bleParams,
                            physicalCableCount = rackPhysicalCableCount,
                        )
                    ) {
                        failRetryStartAndRecover(retryRequest, lease, priorWorkoutState)
                        return@launch
                    }
                    afterAcceptedRetryFinalAuthorityForTest?.invoke()
                    currentCoroutineContext().ensureActive()
                }
                if (queuedStartCandidate != null && !queuedStartIdentityStillCurrent(queuedStartCandidate)) {
                    failStart(lease, priorWorkoutState)
                    return@launch
                }
                if (queuedStartCandidate != null) {
                    beforeQueuedSuccessorMachineConfigurationForTest?.invoke()
                    currentCoroutineContext().ensureActive()
                }
                beforeMachineConfigurationClaimForTest?.invoke()
                currentCoroutineContext().ensureActive()
                val machineSafetyStartAllowed = isBodyweight ||
                    (machineSafetyCoordinator?.canStartMachine() ?: true)
                if (!machineSafetyStartAllowed) {
                    // Never refuse silently: re-show the stored hazard's recovery UI (unless the only
                    // row is the replaced live set's own arm, which its teardown will resolve).
                    machineSafetyCoordinator.surfaceStoredHazard(liveExecutionId = outgoingLease?.executionId)
                    failStart(lease, priorWorkoutState)
                    return@launch
                }
                val configurationClaim = executionGuard.claimMachineConfiguration(
                    lease = lease,
                    expectedConfigurationInputEpoch = retryRequest?.configurationInputEpoch
                        ?: ordinaryConfigurationInputEpoch,
                    inputAuthorityStillCurrent = {
                        captureExternalCommandInputStamp() == expectedExternalCommandInputStamp
                    },
                )
                when (configurationClaim) {
                    MachineConfigurationClaimResult.CLAIMED -> Unit

                    MachineConfigurationClaimResult.CONFIGURATION_INPUT_SUPERSEDED -> {
                        if (retryRequest != null) {
                            failRetryStartAndRecover(retryRequest, lease, priorWorkoutState)
                        } else {
                            failStart(lease, priorWorkoutState)
                        }
                        return@launch
                    }

                    MachineConfigurationClaimResult.REJECTED -> return@launch
                }
                var activationAllowed = false
                var configurationCompletion: MachineConfigurationCompletion = MachineConfigurationCompletion.Rejected
                val configFailure: Exception? = try {
                    // Before the safety row is armed: a start refused here must leave no hazard
                    // behind to block the next set.
                    requireOldSchoolFastLoadConsent(oldSchoolFastLoadAdmissionId)
                    if (!isBodyweight && !(machineSafetyCoordinator?.armBeforeMachineCommand(
                            executionId = lease.executionId,
                            profileId = readyProfile.profile.id,
                            kind = if (isJustLiftMode || effectiveParams.isJustLift) MachineSafetyWorkoutKind.JUST_LIFT else MachineSafetyWorkoutKind.ROUTINE,
                        ) ?: true)
                    ) {
                        throw IllegalStateException("machine safety obligation could not be persisted")
                    }
                    // Resolve limits from the model that is connected at the write boundary.
                    // The user can reconnect to a different trainer during the countdown;
                    // a frame prepared before that delay may exceed the replacement model.
                    // bleParams remains the captured logical request for retry/rack checks.
                    val connectedModel = bleRepository.connectedModel
                    val commandCeilingKg = CommandLimits.maxWeightPerCableKg(connectedModel)
                    val limits = CommandLimits.resolve(
                        weightKg = bleParams.weightPerCableKg,
                        progressionKg = bleParams.progressionRegressionKg,
                        model = connectedModel,
                    )
                    val commandParams = bleParams.copy(
                        weightPerCableKg = limits.weightPerCableKg,
                        progressionRegressionKg = limits.progressionKg,
                    )
                    val commandValidation = validateResolvedWorkoutCommand(
                        params = commandParams,
                        isJustLiftMode = isJustLiftMode,
                        maxWeightPerCableKg = commandCeilingKg,
                        targetPlan = lease.targetPlan,
                    )
                    commandValidation.onFailure { error ->
                        commandValidationFailed = true
                        Logger.e(error) { "Invalid BLE workout command parameters: ${error.message}" }
                        coordinator._bleErrorEvents.tryEmit("Invalid BLE workout command: ${error.message}")
                        // The safety row was armed just above, but no frame has reached the
                        // trainer. Clear this execution's arm so a malformed command cannot
                        // leave a hidden durable hazard that blocks the next valid start.
                        machineSafetyCoordinator?.resolveArmedExecution(lease.executionId)
                        throw error
                    }
                    val command = if (commandParams.isEchoMode) {
                        BlePacketFactory.createEchoControl(
                            level = commandParams.echoLevel,
                            warmupReps = commandParams.warmupReps,
                            targetReps = commandParams.reps,
                            isJustLift = isJustLiftMode || commandParams.isJustLift,
                            isAMRAP = commandParams.isAMRAP,
                            eccentricPct = commandParams.eccentricLoad.percentage,
                            // Issue #1392 (SD4): the frame's target byte agrees with the
                            // ONE frozen plan's effective target.
                            targetPlan = lease.targetPlan,
                        )
                    } else {
                        BlePacketFactory.createProgramParams(
                            params = commandParams,
                            maxWeightPerCableKg = commandCeilingKg,
                            // Issue #1392 (SD4): the frame's total-rep byte agrees with the
                            // ONE frozen plan's effective target.
                            targetPlan = lease.targetPlan,
                            oldSchoolFastLoad = acceptedFastLoad,
                        )
                    }
                    Logger.d { "Built ${command.size}-byte workout command for ${commandParams.programMode}" }
                    // Arming suspends, so the connection can still have changed since the check above.
                    try {
                        requireOldSchoolFastLoadConsent(oldSchoolFastLoadAdmissionId)
                    } catch (error: IllegalStateException) {
                        machineSafetyCoordinator?.resolveArmedExecution(lease.executionId)
                        throw error
                    }
                    configMayHaveReachedMachine = true
                    bleRepository.sendWorkoutCommand(command).getOrThrow()
                    // Freeze what the trainer actually received on this execution. The stored
                    // routine and coordinator parameters remain the user's requested values;
                    // completion/history must use the bounded command values instead.
                    executionContext = executionContext?.let { context ->
                        if (
                            context.lease.executionId == lease.executionId &&
                            context.lease.sessionId == lease.sessionId
                        ) {
                            if (commandParams.isEchoMode) {
                                // Echo configuration packets encode the Echo level rather
                                // than target weight or per-rep progression. Command-limit
                                // normalization therefore did not change either value on the
                                // trainer. Freeze the original start metadata so an active-set
                                // edit intended for the next set cannot rewrite this completion.
                                context.copy(
                                    completionFacts = context.completionFacts.copy(
                                        executedWeightPerCableKg = warmupOverrideParams.weightPerCableKg,
                                        executedProgressionKg = bleParams.progressionRegressionKg,
                                    ),
                                )
                            } else {
                                // History stores the programmed cable weight together with rack
                                // metadata. The only rack delta on the machine weight is the
                                // counterweight, so the programmed figure that actually ran is
                                // the command plus that counterweight, capped at the request.
                                // (`programmed + (command - ble)` leaked an out-of-range request
                                // whenever the rack step had already clamped `ble` to the app-wide maximum:
                                // a 500 kg request on a 100 kg V-Form recorded 490 kg.)
                                val counterweightPerCableKg =
                                    bleParams.counterweightKg / rackPhysicalCableCount.coerceIn(1, 2)
                                val programmedWeight = warmupOverrideParams.weightPerCableKg
                                // A non-finite request stays as-is for the validator/recorder
                                // contract (commandedWeightPerCableKg never invents a number).
                                val executedWeight = if (programmedWeight.isNaN() || programmedWeight.isInfinite()) {
                                    programmedWeight
                                } else {
                                    minOf(programmedWeight, commandParams.weightPerCableKg + counterweightPerCableKg)
                                }
                                context.copy(
                                    completionFacts = context.completionFacts.copy(
                                        executedWeightPerCableKg = executedWeight,
                                        executedProgressionKg = commandParams.progressionRegressionKg,
                                    ),
                                )
                            }
                        } else {
                            // The send suspended and a successor execution won authority.
                            // Never let this stale completion erase its context.
                            context
                        }
                    }
                    emitCommandLimitNotice(limits, isEchoCommand = commandParams.isEchoMode)
                    if (retryRequest != null) {
                        afterAcceptedRetryConfigSentForTest?.invoke()
                        currentCoroutineContext().ensureActive()
                    }
                    Logger.i { "CONFIG command sent: ${command.size} bytes for ${effectiveParams.programMode}" }
                    val preview = command.take(16).joinToString(" ") { it.toUByte().toString(16).padStart(2, '0').uppercase() }
                    Logger.d { "Config preview: $preview ..." }
                    currentCoroutineContext().ensureActive()
                    bleRepository.startActiveWorkoutPolling()
                    activationAllowed = true
                    null
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    error
                } finally {
                    configurationCompletion = executionGuard.completeMachineConfiguration(
                        lease = lease,
                        activationCutoverTimestampMs = if (activationAllowed) wallClockMillisProvider() else null,
                        inputAuthorityStillCurrent = {
                            captureExternalCommandInputStamp() == expectedExternalCommandInputStamp
                        },
                    ) { activatedLease ->
                        repFreshnessGate.resetFor(activatedLease)
                        // Clear before Active is published: metrics are collected whenever the
                        // state is Active, so a clear after it discarded this set's first samples
                        // (a whole rep when this coroutine was descheduled).
                        coordinator.collectedMetrics.clear()
                        coordinator._workoutState.value = WorkoutState.Active
                        retryStartCommitted = retryRequest != null
                    }
                    if (configurationCompletion is MachineConfigurationCompletion.TeardownBegun) {
                        val deferredTeardown = takeDeferredMachineConfigurationTeardown(lease)
                            ?: DeferredMachineConfigurationTeardown(
                                lease = lease,
                                reason = TeardownReason.RECOVERY,
                                attempt = 1,
                                afterReady = if (configurationCompletion.configurationInputsSuperseded) {
                                    if (retryRequest != null) {
                                        {
                                            failRetryStartAndRecover(
                                                request = retryRequest,
                                                lease = lease,
                                                priorWorkoutState = priorWorkoutState,
                                            )
                                        }
                                    } else {
                                        { failStart(lease, priorWorkoutState) }
                                    }
                                } else {
                                    null
                                },
                            )
                        launchClaimedMachineTeardown(deferredTeardown)
                        configurationTeardownHandedOff = true
                        recoveryTeardownScheduled = true
                        retryRequest?.let(::clearAcceptedRetryStartClaim)
                    } else if (configurationCompletion is MachineConfigurationCompletion.ReleasedWithoutActivation ||
                        configurationCompletion is MachineConfigurationCompletion.Rejected
                    ) {
                        takeDeferredMachineConfigurationTeardown(lease)
                    }
                }
                if (configurationTeardownHandedOff) return@launch
                if (configFailure != null) {
                    if (!commandValidationFailed) {
                        Logger.e(configFailure) { "Failed to send config command" }
                        coordinator._bleErrorEvents.tryEmit("Failed to send command: ${configFailure.message}")
                    }
                    if (retryRequest != null) {
                        recoveryTeardownScheduled = recoverRetryStartAfterConfigAttempt(
                            retryRequest,
                            lease,
                            priorWorkoutState,
                        )
                    } else {
                        failStart(lease, priorWorkoutState)
                    }
                    return@launch
                }

                val activeLease = (configurationCompletion as? MachineConfigurationCompletion.Activated)?.lease
                    ?: return@launch
                requestSetBoundary()
                retryRequest?.let(::clearAcceptedRetryStartClaim)
                if (retryRequest != null) {
                    afterAcceptedRetryActivatedForTest?.invoke()
                    currentCoroutineContext().ensureActive()
                }
                coordinator.workoutStartTime = currentTimeMillis()
                if (coordinator._loadedRoutine.value != null && coordinator.routineStartTime == 0L) {
                    coordinator.routineStartTime = coordinator.workoutStartTime
                }
                coordinator._hapticEvents.emit(HapticEvent.WORKOUT_START)
                if (!hasCurrentAuthority(activeLease, "cable_start_after_haptic")) return@launch

                // Issue #1356: Just Lift/Echo auto-start readiness cue. Delivered only on the
                // cable activation path after the authority check above, best-effort via
                // tryEmit (non-suspending — the activation path gains no new suspension and a
                // full buffer drops the cue silently; no replay). Emission uses the captured
                // start's parameters; deferred/rejected starts never reach here with
                // autoStartReadyCue set because that intent is discarded at rejection/deferral.
                if (AutoStartReadyCuePolicy.shouldEmit(
                        isJustLift = effectiveParams.isJustLift,
                        isEchoMode = effectiveParams.isEchoMode,
                        useAutoStart = effectiveParams.useAutoStart,
                        beepsEnabled = settingsManager.userPreferences.value.beepsEnabled,
                        autoStartReadyCue = autoStartReadyCue,
                    )
                ) {
                    coordinator._hapticEvents.tryEmit(HapticEvent.AUTO_START_READY)
                }

                // exerciseDuration != null is logically redundant (implied by isTimedCableExercise)
                // but required for Kotlin smart-cast so exerciseDuration can be used as non-null below
                @Suppress("SENSELESS_COMPARISON")
                if (isTimedCableExercise && exerciseDuration != null) {
                    startTimedCableTimer(activeLease, requireNotNull(exerciseDuration))
                }

                coordinator._currentMetric.value?.let { metric ->
                    repCounter.setInitialBaseline(metric.positionA, metric.positionB)
                    coordinator._repRanges.value = repCounter.getRepRanges()
                    Logger.d(tag = "ActiveSessionEngine") { "POSITION BASELINE: Set initial baseline posA=${metric.positionA}, posB=${metric.positionB}" }

                    coordinator._loadBaselineA.value = metric.loadA
                    coordinator._loadBaselineB.value = metric.loadB
                    Logger.d(tag = "ActiveSessionEngine") { "LOAD BASELINE: Set initial baseline loadA=${metric.loadA}kg, loadB=${metric.loadB}kg" }
                }
            } catch (e: CancellationException) {
                if (retryRequest != null && !configurationTeardownHandedOff && !retryStartCommitted) {
                    if (configMayHaveReachedMachine) {
                        recoveryTeardownScheduled = recoverRetryStartAfterConfigAttempt(
                            retryRequest,
                            lease,
                            priorWorkoutState,
                        )
                    } else {
                        abortRetryStartBeforeConfig(retryRequest, lease, priorWorkoutState)
                    }
                }
                throw e // let cancellation propagate
            } catch (e: Exception) {
                Logger.e(e) { "workoutJob: uncaught exception" }
                coordinator._bleErrorEvents.tryEmit("Workout error: ${e.message}")
                if (retryRequest != null) {
                    if (!configurationTeardownHandedOff && !retryStartCommitted) {
                        if (configMayHaveReachedMachine) {
                            recoveryTeardownScheduled = recoverRetryStartAfterConfigAttempt(
                                retryRequest,
                                lease,
                                priorWorkoutState,
                            )
                        } else {
                            abortRetryStartBeforeConfig(retryRequest, lease, priorWorkoutState)
                        }
                    }
                } else {
                    failStart(lease, priorWorkoutState)
                }
            } finally {
                if (retryRequest != null &&
                    !retryStartCommitted &&
                    ownsAcceptedRetryStartClaim(retryRequest) &&
                    !recoveryTeardownScheduled
                ) {
                    if (configMayHaveReachedMachine) {
                        recoverRetryStartAfterConfigAttempt(retryRequest, lease, priorWorkoutState)
                    } else {
                        abortRetryStartBeforeConfig(retryRequest, lease, priorWorkoutState)
                    }
                }
            }
        }.also { job ->
            // Not in the job's finally: a job cancelled before its body runs never reaches it, and a
            // reservation left behind would block every later Just Lift start.
            oldSchoolFastLoadAdmissionId?.let { id -> job.invokeOnCompletion { oldSchoolFastLoadAdmission.finish(id) } }
        }
        return lease
    }

    /**
     * Ensure routine session metadata is present for routine workouts so persisted
     * sessions (and backups) can be grouped back to the originating routine run.
     * Single-exercise temp routines and Just Lift sessions intentionally stay null.
     */
    internal fun beginRoutineRun() = syncRoutineSessionContext()

    private fun syncRoutineSessionContext(): (() -> Unit)? {
        val loadedRoutine = coordinator._loadedRoutine.value
        val isTrackedRoutine = loadedRoutine != null &&
            !loadedRoutine.id.startsWith(DefaultWorkoutSessionManager.TEMP_SINGLE_EXERCISE_PREFIX)

        if (!isTrackedRoutine) {
            clearRunStart()
            coordinator.currentRoutineSessionId = null
            coordinator.currentRoutineName = null
            coordinator.currentRoutineId = null
            coordinator.routineAccumulatedCalories = 0f
            coordinator._completedRoutineSetKeys.value = emptySet()
            return null
        }

        // Issue #392: Generate new session ID when routine changes OR when no ID exists.
        // Previously only checked isNullOrBlank, so switching from Routine A → B without
        // going through the natural "routine complete" path reused Routine A's session ID,
        // merging both routines into one history entry.
        if (coordinator.currentRoutineSessionId.isNullOrBlank() ||
            coordinator.currentRoutineId != loadedRoutine.id
        ) {
            clearRunStart()
            coordinator.currentRoutineSessionId = KmpUtils.randomUUID()
            val owner = (userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready)?.profile?.id
            if (owner != null && owner == loadedRoutine.profileId) {
                val mode = if (coordinator.partnerPolicy != null || coordinator._workoutParameters.value.isJustLift) {
                    com.devil.phoenixproject.data.preferences.RoutineEffortMode.AFTER_EACH_SET
                } else settingsManager.routineEffortModeFor(owner)
                routineEffortRun.start(owner, requireNotNull(coordinator.currentRoutineSessionId), mode)
                val index = coordinator._currentExerciseIndex.value
                val exercise = loadedRoutine.exercises.getOrNull(index)
                val setIndex = coordinator._currentSetIndex.value
                if (coordinator.partnerPolicy == null && !coordinator._workoutParameters.value.isJustLift &&
                    exercise != null && setIndex in exercise.setReps.indices) {
                    try {
                        val params = coordinator._workoutParameters.value
                        val start = RoutineRunStartDocument(
                            profileId = owner, routineId = loadedRoutine.id,
                            routineSessionId = requireNotNull(coordinator.currentRoutineSessionId), routineExerciseId = exercise.id,
                            sourceExerciseIndex = index, sourceSetIndex = setIndex, routineEffortMode = mode.name,
                            cycleId = coordinator.activeCycleId, cycleDayNumber = coordinator.activeCycleDayNumber,
                            selection = RunStartSelection(params.weightPerCableKg, params.reps, params.progressionRegressionKg, params.echoLevel, params.eccentricLoad),
                        )
                        activeRunStart.value = RunStartCheckpoint(start)
                    } catch (error: IllegalArgumentException) {
                        Logger.e(error) { "Invalid routine start checkpoint" }
                    }
                }
            }
        }
        coordinator.currentRoutineName = loadedRoutine.name
        coordinator.currentRoutineId = loadedRoutine.id
        val pending = activeRunStart.value?.takeIf { it.revision == null } ?: return null
        return { persistRunStart(pending) }
    }

    private fun persistRunStart(pending: RunStartCheckpoint, allowDelayedRetry: Boolean = true) {
        val doc = pending.document
        fun isCurrent() = activeRunStart.value === pending &&
            coordinator.currentRoutineSessionId == doc.routineSessionId && coordinator.currentRoutineId == doc.routineId &&
            (userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready)?.profile?.id == doc.profileId &&
            coordinator.partnerPolicy == null && !coordinator._workoutParameters.value.isJustLift
        scope.launch {
            runStartWriteMutex.withLock {
                if (!isCurrent()) return@withLock
                try {
                    // A committed insert must either be acknowledged or conditionally retired, even on cancellation.
                    withContext(NonCancellable) {
                        val revision = activeWorkoutRuntimeRepository.insertRunStart(doc) ?: return@withContext
                        if (!isCurrent() || !activeRunStart.compareAndSet(pending, pending.copy(revision = revision))) {
                            // The owner exited/replaced/promoted while SQL was in flight. Never delete by key alone.
                            try {
                                activeWorkoutRuntimeRepository.deleteIfRevisionMatches(doc.profileId, doc.routineSessionId, revision)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                Logger.e(error) { "Could not retire superseded routine start; scheduling cleanup" }
                                retireRunStartRevision(doc, revision)
                            }
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Logger.e(error) { "Could not persist routine start" }
                    // Retry once even if the user stays at Set Ready. A later start boundary can retry again.
                    if (allowDelayedRetry) scope.launch {
                        delay(1_000)
                        if (isCurrent()) persistRunStart(pending, allowDelayedRetry = false)
                    }
                }
            }
        }
    }

    fun skipCountdown() {
        coordinator.skipCountdownRequested = true
        Logger.d { "skipCountdown: Countdown skip requested" }
    }

    /**
     * Issue #237: Start motion-start detection during countdown.
     * Collects metricsFlow and feeds load values to the MotionStartDetector.
     * On [MotionStartEvent.Started], calls [skipCountdown] to begin the set immediately.
     * On [MotionStartEvent.CountdownTick], updates hold progress for the ring-fill UI.
     * On [MotionStartEvent.Cancelled], resets progress.
     */
    private fun startMotionStartDetection(lease: ExecutionLease) {
        if (!hasCurrentAuthority(lease, "motion_start_detection")) return
        val prefs = settingsManager.userPreferences.value
        if (!prefs.motionStartEnabled) return

        motionStartDetector.reset()
        coordinator._motionStartHoldProgress.value = 0f

        // Listen for detector events
        motionStartListenerJob?.cancel()
        motionStartListenerJob = scope.launch {
            // Event listener coroutine
            launch {
                motionStartDetector.events.collect { event ->
                    if (!hasCurrentAuthority(lease, "motion_start_event")) return@collect
                    when (event) {
                        is MotionStartEvent.Started -> {
                            coordinator._motionStartHoldProgress.value = 1f
                            Logger.d { "MotionStart: Cable hold complete, skipping countdown" }
                            skipCountdown()
                        }

                        is MotionStartEvent.CountdownTick -> {
                            val progress = 1f - (event.remainingMs.toFloat() / 1500f)
                            coordinator._motionStartHoldProgress.value = progress.coerceIn(0f, 1f)
                        }

                        is MotionStartEvent.Cancelled -> {
                            coordinator._motionStartHoldProgress.value = 0f
                        }
                    }
                }
            }
            // Metric feeder coroutine
            launch {
                bleRepository.metricsFlow
                    .catch { e ->
                        if (e is CancellationException) throw e
                        Logger.e(e) { "metricsFlow collector error (motionStart)" }
                    }
                    .collect { metric ->
                        if (!hasCurrentAuthority(lease, "motion_start_metric")) return@collect
                        // Use average of both cables for load detection
                        val load = (metric.loadA + metric.loadB) / 2f
                        motionStartDetector.onMetricReceived(load, metric.timestamp)
                    }
            }
        }
    }

    /** Issue #237: Stop motion-start detection and clear UI state. */
    private fun stopMotionStartDetection() {
        motionStartListenerJob?.cancel()
        motionStartListenerJob = null
        motionStartDetector.reset()
        coordinator._motionStartHoldProgress.value = null
    }

    private fun captureExitSnapshot(
        completion: SetExecutionCompletion,
        terminalPath: TerminalPath,
    ): WorkoutExitSnapshot = exitSnapshotStore.getOrCapture(
        completion = completion,
        terminalPath = terminalPath,
        onInstalled = ::applyCaptureBookkeeping,
    ) {
        buildExitSnapshot(completion, terminalPath)
    }

    /**
     * Runs once when a set's exit snapshot is installed. Issue #1428: the partner workout learns
     * whose turn just finished here, before any successor resolution can ask it.
     */
    private fun applyCaptureBookkeeping(snapshot: WorkoutExitSnapshot) {
        applyRoutineBookkeepingAtCapture(snapshot)
        if (!executionGuard.isCurrent(snapshot.lease)) return
        coordinator.lastCapturedSetRecordedHeartRate = snapshot.lease.recordsHeartRate
        coordinator.partnerPolicy?.onSetCaptured(
            attribution = snapshot.lease.attribution,
            exerciseIndex = snapshot.exerciseIndex,
            setIndex = snapshot.setIndex,
        )
    }

    private fun WorkoutParameters.withExecutedCommand(
        completion: SetExecutionCompletion,
    ): WorkoutParameters = copy(
        weightPerCableKg = completion.executedWeightPerCableKg ?: weightPerCableKg,
        progressionRegressionKg = completion.executedProgressionKg ?: progressionRegressionKg,
    )

    private fun mergedWorkoutCompleteRepCount(
        published: RepCount,
        counter: RepCount,
        event: RepEvent,
    ): RepCount {
        val warmup = maxOf(published.warmupReps, counter.warmupReps, event.warmupCount)
        val working = maxOf(published.workingReps, counter.workingReps, event.workingCount)
        return counter.copy(
            warmupReps = warmup,
            workingReps = working,
            totalReps = maxOf(published.totalReps, counter.totalReps, working),
            isWarmupComplete = published.isWarmupComplete || counter.isWarmupComplete || warmup > 0 || working > 0,
        )
    }

    private fun completionFor(
        lease: ExecutionLease,
        reason: SetEndReason,
        actualReps: Int = coordinator._repCount.value.workingReps,
    ): SetExecutionCompletion {
        val facts = executionContext
            ?.takeIf { it.lease.executionId == lease.executionId && it.lease.sessionId == lease.sessionId }
            ?.completionFacts
            ?: coordinator._workoutParameters.value.let { params ->
                SetExecutionActivationFacts(
                    routineIdentity = null,
                    attemptNumber = 1,
                    acceptedDropCount = 0,
                    plannedSetType = if (lease.isAmrap) SetType.AMRAP else SetType.STANDARD,
                    programMode = params.programMode,
                    programmedBaseWeightPerCableKg = params.weightPerCableKg,
                    configuredStartWeightPerCableKg = params.weightPerCableKg,
                    progressionKg = params.progressionRegressionKg,
                    targetReps = lease.workingRepTarget.takeIf { !lease.isAmrap && it > 0 },
                    isWarmup = false,
                    isEcho = params.isEchoMode,
                    isJustLift = lease.isJustLift,
                    isBodyweight = lease.isBodyweight,
                    isTimed = lease.isTimedCable,
                    isAmrap = lease.isAmrap,
                    isCableExercise = lease.requiresMachine && !lease.isBodyweight,
                    logicalPreRackCommandTemplate = params.copy(
                        activeRackItemIds = params.activeRackItemIds.toList(),
                    ),
                )
            }
        return facts.complete(lease, reason, actualReps)
    }

    /**
     * The per-cable load a completed set is recorded with: what the machine was
     * **commanded** to hold, not what the user asked for.
     *
     * `_workoutParameters` carries the request. A request above the hardware
     * maximum is refused by `WorkoutCommandValidator` before the set can start,
     * so the machine can never have held it and a completed set must not claim
     * it did. Everything a set records about its load reads this one value —
     * `WorkoutSession.weightPerCableKg` (which is History, the portal's
     * rep-based `estimatedOneRepMaxKg` and, for a non-Echo set, the
     * velocity-point load axis), `CompletedSet.actualWeightKg` and the
     * MAX_VOLUME PR — so they can never disagree, and a tighter command-side
     * bound has one place to land.
     *
     * Non-finite values pass through untouched: they are the validator's to
     * reject, and a clamp must not invent a plausible number for one.
     */
    private fun commandedWeightPerCableKg(params: WorkoutParameters): Float {
        val requested = params.weightPerCableKg
        // coerceIn would clamp an infinity to a band end, inventing exactly the
        // plausible number this contract promises not to invent.
        if (requested.isNaN() || requested.isInfinite()) return requested
        return requested.coerceIn(Constants.MIN_WEIGHT_KG, Constants.MAX_WEIGHT_PER_CABLE_KG)
    }

    /**
     * The per-cable load a completed set records.
     *
     * When a frame reached the trainer, the start path froze what it ran as
     * `executedWeightPerCableKg`, already resolved against the CONNECTED model's
     * ceiling by `CommandLimits`. That value is recorded verbatim. Re-clamping it
     * here would corrupt two legitimate cases:
     * - a counterweight rack, where the programmed figure (machine command plus
     *   counterweight) can exceed 100 kg while the machine holds far less, and
     * - Echo, whose packets carry a level rather than a weight, so the frozen
     *   start metadata is the only honest figure.
     *
     * Only when nothing was frozen (no frame ever reached the trainer) does the
     * requested figure fall back through [commandedWeightPerCableKg]'s band.
     */
    private fun recordedWeightPerCableKg(
        params: WorkoutParameters,
        executedWeightPerCableKg: Float?,
    ): Float = executedWeightPerCableKg ?: commandedWeightPerCableKg(params)

    private fun buildExitSnapshot(
        completion: SetExecutionCompletion,
        terminalPath: TerminalPath,
    ): WorkoutExitSnapshot {
        val lease = completion.lease
        // Issue #1392: the completion of record decides the power-loss winner the summary and
        // evidence report; a policy stop that lost the one-winner race is not the stop cause.
        biomechanicsContextFor(lease)?.powerLoss?.settleWinner(completion.reason.toPowerStopReasonOrNull())
        val params = coordinator._workoutParameters.value
        val executedParams = params.withExecutedCommand(completion)
        // What the machine was COMMANDED with, which is what a completed set
        // records. Read once, because all three consumers share it: the session
        // row (History, the portal's rep-based `estimatedOneRepMaxKg` and — for
        // a non-Echo set, where `workingAvgWeightKg` is null — the
        // velocity-point load axis), the CompletedSet, and the MAX_VOLUME PR.
        // The frozen executed figure when a frame ran; the banded request otherwise.
        val recordedWeightPerCableKg = recordedWeightPerCableKg(params, completion.executedWeightPerCableKg)
        val repCount = coordinator._repCount.value
        val metrics = coordinator.collectedMetrics.snapshot()
        val archiveMetrics = CableTelemetryArchivalRetention.selectForRomCableSet(
            samples = metrics,
            romEnabled = completion.isCableExercise && !completion.isBodyweight && !completion.isTimed,
        )
        val exerciseIndex = coordinator._currentExerciseIndex.value
        val setIndex = coordinator._currentSetIndex.value
        val currentExercise = coordinator._loadedRoutine.value?.exercises?.getOrNull(exerciseIndex)
        val context = executionContext
            ?.takeIf { it.lease.executionId == lease.executionId && it.lease.sessionId == lease.sessionId }
            ?: WorkoutExecutionContext(
                lease = lease,
                exerciseName = currentExercise?.exercise?.name,
                summaryCableCountHint = currentExercise?.exercise?.summaryCableCountHint,
                displayMultiplier = currentExercise?.exercise?.displayMultiplier,
                sessionBodyWeightKg = lease.attributedBodyWeightKg(resolvedSessionBodyWeightKg()),
                routineSessionId = coordinator.currentRoutineSessionId,
                routineId = coordinator.currentRoutineId,
                routineName = coordinator.currentRoutineName,
                cycleId = coordinator.activeCycleId,
                cycleDayNumber = coordinator.activeCycleDayNumber,
                completionFacts = SetExecutionActivationFacts(
                    routineIdentity = completion.routineIdentity,
                    attemptNumber = completion.attemptNumber,
                    acceptedDropCount = completion.acceptedDropCount,
                    plannedSetType = completion.plannedSetType,
                    programMode = completion.programMode,
                    programmedBaseWeightPerCableKg = completion.programmedBaseWeightPerCableKg,
                    configuredStartWeightPerCableKg = completion.configuredStartWeightPerCableKg,
                    progressionKg = completion.progressionKg,
                    targetReps = completion.targetReps,
                    isWarmup = completion.isWarmup,
                    isEcho = completion.isEcho,
                    isJustLift = completion.isJustLift,
                    isBodyweight = completion.isBodyweight,
                    isTimed = completion.isTimed,
                    isAmrap = completion.isAmrap,
                    isCableExercise = completion.isCableExercise,
                    logicalPreRackCommandTemplate = params.copy(
                        activeRackItemIds = params.activeRackItemIds.toList(),
                    ),
                ),
            )
        val summary = calculateSetSummaryMetrics(
            metrics = metrics,
            repCount = repCount.workingReps,
            fallbackWeightKg = recordedWeightPerCableKg,
            configuredWeightKgPerCable = recordedWeightPerCableKg,
            isEchoMode = params.isEchoMode,
            warmupRepsCount = repCount.warmupReps,
            workingRepsCount = repCount.workingReps,
            warmupCompleteTimeMs = coordinator.warmupCompleteTimeMs,
            cableCountHint = context.summaryCableCountHint,
            displayMultiplierHint = context.displayMultiplier,
        ).let { baseSummary ->
            applyBodyweightVolume(
                baseSummary,
                currentExercise,
                context.sessionBodyWeightKg,
                coordinator.bodyweightCompletionVariantOverride,
            )
        }
        val rackAdjustment = coordinator._currentRackLoadAdjustment.value
        val biomechanicsSummary = coordinator.biomechanicsEngine.getSetSummary()
            ?.deepCopyForExitSnapshot()
        val qualitySummary = try {
            coordinator.repQualityScorer.getSetSummary()
        } catch (_: IllegalStateException) {
            null
        }
        // A reset zeroes workoutStartTime; never let that reach the row as a 1970 start with an
        // epoch-sized duration. Fall back to the first collected sample, then to "now, 0 ms".
        val timing = SessionTiming.resolve(
            workoutStartMs = coordinator.workoutStartTime,
            warmupCompleteMs = coordinator.warmupCompleteTimeMs,
            nowMs = wallClockMillisProvider(),
            fallbackStartMs = metrics.firstOrNull()?.timestamp,
        )
        if (!timing.startKnown) {
            Logger.w(tag = "ActiveSessionEngine") {
                "Set completion for session ${lease.sessionId} had no start time; saving with a zero duration"
            }
        }
        val savedWeightKg = if (lease.isBodyweight) {
            summary.heaviestLiftKgPerCable.takeIf { it > 0f } ?: recordedWeightPerCableKg
        } else {
            recordedWeightPerCableKg
        }
        // Issue #1182: an Echo set records the load the user ACHIEVED (measured peak per
        // cable), not the configured/command weight. This lands ONLY on
        // CompletedSet.actualWeightKg: WorkoutSession.weightPerCableKg (command metadata) and
        // the MAX_VOLUME PR (volumeWeightKg) keep the configured figure, and non-Echo and
        // bodyweight sets are unchanged. With no accepted measurement this is the existing
        // non-null 0 sentinel -> "Load unavailable", never the configured seed.
        val completedSetWeightKg = when {
            lease.isBodyweight -> savedWeightKg
            params.isEchoMode -> EchoAchievedLoadResolver.fromSummary(summary) ?: 0f
            else -> recordedWeightPerCableKg
        }
        // Issue #1182: the session's MEASURED column records the same achieved Echo peak
        // (non-null 0 sentinel when unmeasured), never the summary's compatibility fallback.
        // The fallback heaviest (warmup transient, or the configured seed for an empty
        // window) is not a measurement and must never be read back as achieved load.
        // Shared rule with the manual-stop path: [recordedHeaviestKg].
        val recordedHeaviestKgPerCable = summary.recordedHeaviestKg(params.isEchoMode)
        val polarSummary = if (lease.recordsHeartRate) hrmBleManager?.freezeSessionRecording(lease.sessionId) else null
        val session = WorkoutSession(
            id = lease.sessionId,
            timestamp = timing.startMs,
            mode = params.programMode.displayName,
            reps = params.reps,
            weightPerCableKg = recordedWeightPerCableKg,
            // The program frame carries progression verbatim (BlePacketFactory
            // 0x5C) and nothing bounds it, so the request IS the command here.
            progressionKg = executedParams.progressionRegressionKg,
            duration = timing.durationMs,
            totalReps = repCount.totalReps,
            warmupReps = repCount.warmupReps,
            workingReps = repCount.workingReps,
            isJustLift = params.isJustLift,
            stopAtTop = params.stopAtTop,
            exerciseId = params.selectedExerciseId,
            exerciseName = context.exerciseName,
            // Issue #1428: a partner's saved sets group into the partner's own routine session.
            routineSessionId = lease.attributedRoutineSessionId(context.routineSessionId),
            routineName = context.routineName,
            routineId = context.routineId,
            routineModifierApplied = coordinator._loadedRoutine.value
                ?.exercises
                ?.getOrNull(coordinator._currentExerciseIndex.value)
                ?.isLaunchAdjustedByRoutineModifier
                ?: (context.routineId != null || context.routineSessionId != null),
            peakForceConcentricA = summary.peakForceConcentricA,
            peakForceConcentricB = summary.peakForceConcentricB,
            peakForceEccentricA = summary.peakForceEccentricA,
            peakForceEccentricB = summary.peakForceEccentricB,
            avgForceConcentricA = summary.avgForceConcentricA,
            avgForceConcentricB = summary.avgForceConcentricB,
            avgForceEccentricA = summary.avgForceEccentricA,
            avgForceEccentricB = summary.avgForceEccentricB,
            heaviestLiftKg = recordedHeaviestKgPerCable,
            totalVolumeKg = summary.totalVolumeKg,
            cableCount = summary.cableCount,
            displayMultiplier = summary.displayMultiplier,
            externalAddedLoadKg = rackAdjustment.externalAddedLoadKg,
            counterweightKg = rackAdjustment.counterweightKg,
            rackItemsJson = coordinator.currentRackItemsJson,
            estimatedCalories = summary.estimatedCalories,
            warmupAvgWeightKg = if (params.isEchoMode) summary.warmupAvgWeightKg else null,
            workingAvgWeightKg = if (params.isEchoMode) summary.workingAvgWeightKg else null,
            burnoutAvgWeightKg = if (params.isEchoMode) summary.burnoutAvgWeightKg else null,
            peakWeightKg = if (params.isEchoMode) summary.peakWeightKg else null,
            rpe = coordinator._currentSetRpe.value,
            // Issue #1400: 0 means no aggregate-eligible rep had a valid MCV - store no MCV.
            avgMcvMmS = biomechanicsSummary?.avgMcvMmS?.takeIf { it > 0f },
            avgAsymmetryPercent = biomechanicsSummary?.avgAsymmetryPercent,
            totalVelocityLossPercent = biomechanicsSummary?.totalVelocityLossPercent,
            dominantSide = biomechanicsSummary?.dominantSide,
            strengthProfile = biomechanicsSummary?.strengthProfile?.name,
            profileId = lease.attributedProfileId,
            avgHeartRateBpm = polarSummary?.avgHeartRateBpm,
            maxHeartRateBpm = polarSummary?.maxHeartRateBpm,
            minHeartRateBpm = polarSummary?.minHeartRateBpm,
            avgRrIntervalMs = polarSummary?.avgRrIntervalMs,
            rmssdMs = polarSummary?.rmssdMs,
            hrr60Bpm = polarSummary?.hrr60Bpm,
            hrr300Bpm = polarSummary?.hrr300Bpm,
            maxTorsoPitchDeg = polarSummary?.maxTorsoPitchDeg,
            maxTorsoRollDeg = polarSummary?.maxTorsoRollDeg,
        )
        val hasExerciseIdentity = params.selectedExerciseId != null || params.isJustLift
        val persistZeroRepStallAttempt = completion.reason == SetEndReason.STALL_FAILURE &&
            completion.routineIdentity != null &&
            hasExerciseIdentity
        val persistTimedCableHold = completion.lease.isTimedCable &&
            completion.reason == SetEndReason.TIMER_EXPIRED
        val completedSet = if (hasExerciseIdentity && (repCount.workingReps > 0 || persistZeroRepStallAttempt || persistTimedCableHold)) {
            CompletedSet(
                id = generateUUID(),
                sessionId = lease.sessionId,
                plannedSetId = context.completionFacts.routineIdentity?.plannedSetId,
                setNumber = context.completionFacts.routineIdentity?.logicalSetKey?.setIndex ?: setIndex,
                setType = context.completionFacts.plannedSetType,
                actualReps = repCount.workingReps,
                actualWeightKg = completedSetWeightKg,
                loggedRpe = coordinator._currentSetRpe.value,
                isPr = false,
                completedAt = wallClockMillisProvider(),
                setEndReason = completion.reason,
                routineExerciseId = context.completionFacts.routineIdentity?.routineExerciseId,
                attemptNumber = context.savedAttemptNumber ?: context.completionFacts.attemptNumber,
            )
        } else {
            null
        }
        val presentationSummary = summary.copy(
            qualitySummary = qualitySummary,
            biomechanicsSummary = biomechanicsSummary,
            sessionId = lease.sessionId,
            taggedExerciseId = params.selectedExerciseId,
            taggedExerciseName = context.exerciseName,
            isAmrap = params.isAMRAP,
            // Issue #1392 (P3): frozen summary facts; null when POWER was not armed.
            // SD4: when the one-winner completion latch fired from the machine
            // counter path before the policy could latch its winner, the
            // committed completion reason is the winner of record so the §6
            // headline (`Stopped at 20 working reps — max-reps limit`) renders.
            powerLoss = biomechanicsContextFor(lease)?.powerLoss?.buildSummaryFacts(
                completedRepCount = repCount.workingReps,
                fallbackWinnerReason = completion.reason.toPowerStopReasonOrNull(),
            ),
        ).deepCopyForExitSnapshot()
        val isRoutineSet = context.routineSessionId != null
        // Issue #1428: routine-owner bookkeeping (cycle progress, calories, defaults, standalone
        // exports) belongs to the owner's own saved sets, never to a partner's or a guest's.
        val creditsRoutineOwner = lease.creditsRoutineOwner
        // Issue #1494: only a final set that was actually performed ends the run here. Ending
        // the workout as soon as the final exercise starts (0 reps) abandons the day.
        // Issue #1392: a power-loss target's own stops (power loss, short range of motion and
        // the max-reps backstop) end a set the user performed, like reaching the rep target.
        val performedTerminalSet = isValidCompletedSession(session) ||
            completion.reason == SetEndReason.TARGET_REPS_REACHED ||
            completion.reason.toPowerStopReasonOrNull() != null ||
            completion.reason == SetEndReason.TIMER_EXPIRED
        val performedRoutineSet = isRoutineSet &&
            performedTerminalSet &&
            context.routineId != null &&
            context.routineId == coordinator._loadedRoutine.value?.id
        val endsRoutineRun = performedRoutineSet && isTerminalRoutineStepAt(exerciseIndex, setIndex)
        // Issue #1428: in a partner workout the owner's day is trained once the owner's own last
        // turn on the routine's final step is saved, even when the partner lifts that step after
        // them (and the run ends on a set that never credits the owner).
        val partnerPolicy = coordinator.partnerPolicy
        val endsOwnersRoutineRun = endsRoutineRun || (
            partnerPolicy != null &&
                creditsRoutineOwner &&
                performedRoutineSet &&
                !partnerPolicy.routineOwnerTurnPendingAt(exerciseIndex, setIndex) &&
                isTerminalRoutineStepAt(exerciseIndex, setIndex, ignorePartnerTurns = true)
            )
        val alreadyCredited = terminalRoutineCycleCredit?.let {
            it.routineSessionId == context.routineSessionId && it.cycleId == context.cycleId && it.dayNumber == context.cycleDayNumber
        } == true
        val shouldUpdateCycleProgress = !alreadyCredited && creditsRoutineOwner && shouldUpdateCycleProgressAfterSavedSet(
            cycleId = context.cycleId,
            dayNumber = context.cycleDayNumber,
            endsRoutineRun = endsOwnersRoutineRun,
        )
        // Issue #714: capture Just Lift defaults from the pre-teardown params
        // so automatic completion persists the user's confirmed Just Lift mode.
        // Read here (before reset) and freeze into the immutable snapshot so the
        // persistSnapshot write cannot read mutable live state after teardown.
        val capturedJustLiftDefaults = if (creditsRoutineOwner) toJustLiftDefaultsDocumentOrNull(params) else null
        return WorkoutExitSnapshot(
            lease = lease,
            completion = completion,
            terminalPath = terminalPath,
            session = session,
            completedSet = completedSet,
            // Issue #1392 (P3): deep-frozen evidence at the pre-teardown latch (SD3).
            // Null when POWER was never armed; attempt-only identity survives via a
            // stable execution-scoped set id when no bottom row exists (P4 contract).
            powerLossEvidence = biomechanicsContextFor(lease)?.powerLoss?.buildEvidence(
                sessionId = lease.sessionId,
                setId = completedSet?.id ?: "attempt-${lease.executionId}",
                fallbackWinnerReason = completion.reason.toPowerStopReasonOrNull(),
                fallbackStoppedAtAttempt = repCount.workingReps,
            ),
            metrics = archiveMetrics,
            repMetrics = coordinator.setRepMetrics.snapshot().map(RepMetricData::deepCopyForExitSnapshot),
            biomechanicsRepResults = biomechanicsSummary?.repResults.orEmpty()
                .map { it.deepCopyForExitSnapshot() },
            singleExerciseDefaults = if (creditsRoutineOwner) captureSingleExerciseDefaultsFromWorkout() else null,
            justLiftDefaults = capturedJustLiftDefaults,
            presentationSummary = presentationSummary,
            exerciseIndex = exerciseIndex,
            setIndex = setIndex,
            isRoutineSet = isRoutineSet,
            shouldAccumulateRoutineCalories = isRoutineSet && isValidCompletedSession(session),
            shouldExportIndividualHealthSession = !isRoutineSet && creditsRoutineOwner,
            shouldExportIndividualBackup = creditsRoutineOwner && standaloneBackupEnabled(context.routineSessionId),
            shouldUpdateCycleProgress = shouldUpdateCycleProgress,
            cycleId = context.cycleId.takeIf { shouldUpdateCycleProgress },
            cycleDayNumber = context.cycleDayNumber.takeIf { shouldUpdateCycleProgress },
            routineCycleCredit = if (endsOwnersRoutineRun && shouldUpdateCycleProgress) {
                val routineSessionId = context.routineSessionId
                val cycleId = context.cycleId
                val dayNumber = context.cycleDayNumber
                if (routineSessionId != null && cycleId != null && dayNumber != null) {
                    RoutineCycleCreditKey(routineSessionId, cycleId, dayNumber)
                } else {
                    null
                }
            } else {
                null
            },
            postSaveInput = PostSaveWorkoutInput(
                profileId = lease.attributedProfileId,
                exerciseId = params.selectedExerciseId,
                workingReps = repCount.workingReps,
                achievedWeightKg = summary.heaviestLiftKgPerCable,
                volumeWeightKg = savedWeightKg,
                programMode = params.programMode,
                isJustLift = params.isJustLift,
                isEchoMode = params.isEchoMode,
                peakConcentricForceKg = maxOf(summary.peakForceConcentricA, summary.peakForceConcentricB),
                peakEccentricForceKg = maxOf(summary.peakForceEccentricA, summary.peakForceEccentricB),
                sessionMcvMmS = session.avgMcvMmS,
            ),
        )
    }

    private fun applyRoutineBookkeepingAtCapture(snapshot: WorkoutExitSnapshot) {
        snapshot.routineCycleCredit?.let { terminalRoutineCycleCredit = it }
        if (!snapshot.shouldAccumulateRoutineCalories || !executionGuard.isCurrent(snapshot.lease)) return
        // Issue #1428: the routine's aggregate health workout is the owner's; partner calories stay out.
        if (snapshot.lease.creditsRoutineOwner) {
            snapshot.session.estimatedCalories?.takeIf { it > 0f }?.let { calories ->
                coordinator.routineAccumulatedCalories += calories
            }
        }
        // Issue #1428: likewise the owner's completed-set count; a partner's or guest's sets are
        // not the owner's.
        if (snapshot.lease.creditsRoutineOwner) {
            coordinator._completedRoutineSetKeys.update {
                it + (snapshot.exerciseIndex to snapshot.setIndex)
            }
        }
    }

    /**
     * Starts saving [snapshot] and returns a signal that completes once the set's commit has
     * settled, or null when the session is already persisted. A save that is already in flight
     * for the same session returns that save's signal.
     */
    private fun launchSnapshotPersistence(snapshot: WorkoutExitSnapshot): Deferred<Unit>? {
        val stableSessionId = snapshot.completion.lease.sessionId
        return when (executionGuard.claimPersistence(stableSessionId, snapshot.terminalPath)) {
            PersistenceClaimResult.Claimed -> launchClaimedSnapshotPersistence(snapshot)

            PersistenceClaimResult.DuplicateInProgress -> {
                logPersistenceDeduplicated(snapshot)
                setCommitSignals.value[stableSessionId]
            }

            PersistenceClaimResult.AlreadyPersisted -> {
                logPersistenceDeduplicated(snapshot)
                null
            }
        }
    }

    private fun launchClaimedSnapshotPersistence(snapshot: WorkoutExitSnapshot): Deferred<Unit> {
        val sessionId = snapshot.completion.lease.sessionId
        // Issue #1391: the remote set-control receipt observes this exact claim's
        // commit outcome; the signal exists from claim time, not only at outcome.
        registerRemotePersistenceSignal(sessionId)
        val commitSettled = CompletableDeferred<Unit>()
        while (true) {
            val current = setCommitSignals.value
            if (setCommitSignals.compareAndSet(current, current + (sessionId to commitSettled))) break
        }
        val ownerRun = snapshot.completion.routineIdentity?.routineSessionId ?: snapshot.session.routineSessionId
        val attempt = ownerRun?.takeUnless { snapshot.lease.discardsSet }?.let { run ->
            commitBarrier(snapshot.lease.profileId, run).register(sessionId, snapshot.completedSet?.id)
        }
        val drainKey = ownerRun?.let { it to sessionId }
        val drained = drainKey?.let { key -> CompletableDeferred<Unit>().also { signal -> postSaveDrain.update { it + (key to signal) } } }
        val job = scope.launch { persistSnapshot(snapshot, commitSettled, attempt, drained) }
        // A launch on a cancelled scope never runs its body; the signal must still settle.
        job.invokeOnCompletion { cause ->
            if (cause != null) attempt?.failed(cause)
            drained?.complete(Unit)
            drainKey?.let { key -> postSaveDrain.update { if (it[key] === drained) it - key else it } }
            settleSetCommitSignal(sessionId, commitSettled)
        }
        return commitSettled
    }

    private fun settleSetCommitSignal(sessionId: String, commitSettled: CompletableDeferred<Unit>) {
        commitSettled.complete(Unit)
        while (true) {
            val current = setCommitSignals.value
            if (current[sessionId] !== commitSettled) return
            if (setCommitSignals.compareAndSet(current, current - sessionId)) return
        }
    }

    /**
     * Issue #869: Set Summary must not appear before the set it summarises is committed, or a
     * tag made from the summary finds no session and is dropped. The wait is bounded so a slow
     * or stuck write can never hold the summary back indefinitely; the save itself carries on
     * and its failure path still raises the save-failure offer.
     */
    private suspend fun awaitSetCommitBeforeSummary(lease: ExecutionLease, commitSettled: Deferred<Unit>?) {
        if (commitSettled == null || commitSettled.isCompleted) return
        val settled = withTimeoutOrNull(SUMMARY_COMMIT_WAIT_MS) { commitSettled.await() }
        if (settled == null) {
            Logger.w {
                "Issue #869: set ${lease.sessionId} not committed after ${SUMMARY_COMMIT_WAIT_MS}ms; " +
                    "showing Set Summary while the save continues"
            }
        }
    }

    // Issue #714: serialize profile-scoped Just Lift defaults writes by execution id.
    internal suspend fun persistCapturedJustLiftDefaultsSnapshot(snapshot: WorkoutExitSnapshot): Boolean {
        val pending = snapshot.justLiftDefaults ?: return false
        return executionGuard.persistJustLiftDefaultsIfNewer(
            profileId = snapshot.lease.profileId,
            executionId = snapshot.lease.executionId,
        ) {
            settingsManager.mutateWorkout(snapshot.lease.profileId) { workoutPreferences ->
                workoutPreferences.copy(justLiftDefaults = pending)
            }
        }
    }

    /**
     * Issue #714: synchronous best-effort write of the snapshot's frozen Just Lift
     * defaults. A failure is logged, not raised: the retained snapshot's retry recovers.
     * A profile-context failure is a skip, not a failure: the retry writes to the same
     * attributed profile through the same active-profile check, so it cannot recover it.
     */
    private suspend fun persistJustLiftDefaultsBestEffort(snapshot: WorkoutExitSnapshot) {
        try {
            if (persistCapturedJustLiftDefaultsSnapshot(snapshot)) {
                val saved = snapshot.justLiftDefaults
                Logger.d {
                    "Saved Just Lift defaults: mode=${saved?.workoutModeId}, " +
                        "weight=${saved?.weightPerCableKg}kg, restSeconds=${saved?.restSeconds}"
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: StaleProfileContextException) {
            Logger.w(e) { "Just Lift defaults save skipped (attributed profile is not the active profile)" }
        } catch (e: ProfileContextUnavailableException) {
            Logger.w(e) { "Just Lift defaults save skipped (active profile context unavailable)" }
        } catch (e: Throwable) {
            Logger.w(e) {
                "Issue #714: synchronous Just Lift defaults write failed; " +
                    "retained-snapshot retry will recover"
            }
        }
    }

    private fun retryRetainedWorkoutExitPersistence() {
        scope.launch {
            try {
                exitSnapshotStore.retainedSnapshots().forEach { launchSnapshotPersistence(it) }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Logger.e(e) { "Failed to retry retained workout exit persistence" }
            }
        }
    }

    internal fun retryWorkoutExitPersistence(sessionId: String): Boolean {
        legacySaveRetries.value[sessionId]?.let { retry -> scope.launch { retry() }; return true }
        finishRetries.value[sessionId]?.let { finish -> finish(); return true }
        val snapshot = exitSnapshotStore.findBySessionId(sessionId) ?: return false
        val stableSessionId = snapshot.completion.lease.sessionId
        return when (executionGuard.claimPersistence(stableSessionId, snapshot.terminalPath)) {
            PersistenceClaimResult.Claimed -> {
                launchClaimedSnapshotPersistence(snapshot)
                true
            }

            PersistenceClaimResult.DuplicateInProgress,
            PersistenceClaimResult.AlreadyPersisted,
            -> false
        }
    }

    private suspend fun persistSnapshot(
        snapshot: WorkoutExitSnapshot,
        commitSettled: CompletableDeferred<Unit>? = null,
        attempt: RoutineCommitBarrier.Attempt? = null,
        drained: CompletableDeferred<Unit>? = null,
    ) {
        val sessionId = snapshot.completion.lease.sessionId
        require(snapshot.session.id == sessionId) {
            "Workout exit snapshot session must match its completion lease"
        }
        var persistenceSucceeded = false
        if (snapshot.lease.discardsSet) {
            // Issue #1428: a guest set is summarised but never written: no rows, no
            // telemetry, no defaults and no post-save effects. It still settles every signal
            // and claim exactly like a saved set so the summary and any successor proceed.
            commitSettled?.complete(Unit)
            withContext(NonCancellable) {
                executionGuard.markPersistenceSucceeded(sessionId)
                // An explicit no-save decision: any remote waiter settles instead of timing out.
                recordRemotePersistenceOutcome(sessionId, RemotePersistenceOutcome.NOT_REQUIRED)
                exitSnapshotStore.remove(snapshot)
                executionGuard.prunePersistedClaims(retainNewest = 32)
                coordinator.withdrawWorkoutSaveFailure(sessionId)
            }
            return
        }
        try {
            // F-012: the session, its samples, its CompletedSet and both rep
            // tables land in ONE transaction. Nothing below this line can leave
            // a half-written set behind, and a sync that runs during the
            // completion can no longer push a session without its sets.
            suspend fun commit() = workoutRepository.commitCompletedSet(
                session = snapshot.session,
                metrics = snapshot.metrics,
                completedSet = snapshot.completedSet,
                repMetrics = snapshot.repMetrics,
                repBiomechanics = snapshot.biomechanicsRepResults,
                powerLossEvidence = snapshot.powerLossEvidence,
            )
            if (attempt != null) attempt.record { commit() } else commit()
            if (snapshot.lease.recordsHeartRate) hrmBleManager?.flushSessionTelemetry(sessionId)?.join()
            // Issue #869: the set is durable; Set Summary may now appear.
            commitSettled?.complete(Unit)
            snapshot.singleExerciseDefaults?.let { defaults ->
                settingsManager.mutateWorkout(snapshot.lease.profileId) { workoutPreferences ->
                    workoutPreferences.copy(
                        singleExerciseDefaults = workoutPreferences.singleExerciseDefaults +
                            (defaults.exerciseId to defaults),
                    )
                }
            }
            // Issue #714: the async path is guarded by the same profile-wide
            // execution gate as the synchronous completion write.
            persistCapturedJustLiftDefaultsSnapshot(snapshot)

            // F-012/F-040: everything from here on is bookkeeping ON TOP of a
            // workout that is already durable, so its failures are logged and
            // never reported as "couldn't be saved". Cancellation still
            // propagates: it reopens the claim and retains the snapshot, which
            // is how a torn-down scope resumes this work on the next start.
            try {
                runPostCommitEffects(snapshot)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Logger.e(error) { "Post-save processing failed for session $sessionId (the workout itself is saved)" }
            }

            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                executionGuard.markPersistenceSucceeded(sessionId)
                recordRemotePersistenceOutcome(sessionId, RemotePersistenceOutcome.SUCCEEDED)
                exitSnapshotStore.remove(snapshot)
                executionGuard.prunePersistedClaims(retainNewest = 32)
                // The retained snapshot is auto-retried on the next startWorkout, so a
                // failure raised earlier is usually resolved with no UI involved. Withdraw
                // the offer here or the screen shows "couldn't be saved" for a set that is.
                // compareAndSet: a DIFFERENT session's pending failure must survive.
                coordinator.withdrawWorkoutSaveFailure(sessionId)
            }
            persistenceSucceeded = true
        } catch (error: CancellationException) {
            executionGuard.markPersistenceFailed(sessionId)
            recordRemotePersistenceOutcome(sessionId, RemotePersistenceOutcome.FAILED)
            throw error
        } catch (error: Exception) {
            executionGuard.markPersistenceFailed(sessionId)
            recordRemotePersistenceOutcome(sessionId, RemotePersistenceOutcome.FAILED)
            Logger.e(error) { "Failed to persist workout snapshot for session $sessionId" }
            // F-040: raise a failure the UI can attach a working Retry to.
            // compareAndSet, like the success path: an earlier session's still-pending
            // offer must not be overwritten. This session stays retained, so the next
            // set start auto-retries it even while the screen names the earlier one.
            coordinator.offerWorkoutSaveFailure(sessionId)
            // Issue #869: release Set Summary together with the failure offer.
            commitSettled?.complete(Unit)
        }
        drained?.complete(Unit)
        if (!persistenceSucceeded) return
        try {
            tryStartCurrentAcceptedRetryLive()
        } catch (error: CancellationException) {
            withContext(NonCancellable) {
                failCurrentAcceptedRetryDispatchClosed(sessionId)
            }
            throw error
        } catch (error: Exception) {
            Logger.e(error) { "Failed to dispatch accepted retry for persisted session $sessionId" }
            failCurrentAcceptedRetryDispatchClosed(sessionId)
        }
    }

    private suspend fun failCurrentAcceptedRetryDispatchClosed(sourceStableSessionId: String) {
        val recoveryPublicationEpoch = executionGuard.captureRecoveryPublicationEpoch()
        val authority = restTransitionMutex.withLock {
            val document = activeRuntimeDocument ?: return@withLock null
            val plan = coordinator._restTransitionPlan.value as? RestTransitionPlan.AcceptedRetry
                ?: return@withLock null
            if (document.sourceStableSessionId != sourceStableSessionId || document.restTransitionPlan != plan) {
                return@withLock null
            }
            val source = executionGuard.currentLease
                ?.takeIf { leaseMatchesRetrySource(it, document) }
                ?: return@withLock null
            Triple(
                plan,
                activeRuntimeDocumentVersion,
                RetryFailClosedAuthority.Live(source, recoveryPublicationEpoch),
            )
        } ?: return
        failAcceptedRetryClosed(authority.first, authority.second, authority.third)
    }

    /**
     * PR evaluation, gamification, cycle progress, health export, auto-backup
     * and the sync trigger — everything that reacts to a set that is ALREADY
     * committed. Separated from the commit so that a failure in here cannot
     * tell the user their workout was not saved (F-040).
     */
    private suspend fun runPostCommitEffects(snapshot: WorkoutExitSnapshot) {
        val sessionId = snapshot.session.id
        val postSave = snapshot.postSaveInput
        val postSaveResult = gamificationManager.processPostSaveEvents(
            exerciseId = postSave.exerciseId,
            workingReps = postSave.workingReps,
            achievedWeightKg = postSave.achievedWeightKg,
            volumeWeightKg = postSave.volumeWeightKg,
            programMode = postSave.programMode,
            isJustLift = postSave.isJustLift,
            isEchoMode = postSave.isEchoMode,
            peakConcentricForceKg = postSave.peakConcentricForceKg,
            peakEccentricForceKg = postSave.peakEccentricForceKg,
            profileId = postSave.profileId,
            sessionMcvMmS = postSave.sessionMcvMmS,
            // F-021: the PR must carry the session's own timestamp, or the
            // portal push can never match it back to this session.
            achievedAtMs = snapshot.session.timestamp,
        )
        // F-058: the flag follows the broken COMBINED weight/volume records, not
        // whether a celebration was shown, so turning gamification off no longer
        // erases History's PR marker. Phase (peak-force) breaks are a different
        // metric and deliberately do not set it.
        if (postSaveResult.brokenCombinedWeightOrVolumePRs.isNotEmpty()) {
            snapshot.completedSet?.let { completedSet ->
                isolatedPostCommitEffect(sessionId, "mark PR") { completedSetRepository.markAsPr(completedSet.id) }
            }
        }
        if (snapshot.shouldExportIndividualHealthSession) {
            isolatedPostCommitEffect(sessionId, "health export") { enqueueWorkoutHealthPush(snapshot.session) }
        }
        exportCommittedStandaloneSession(snapshot.session, snapshot.shouldExportIndividualBackup)
        isolatedPostCommitEffect(sessionId, "cycle progress") { updateCycleProgressFromSnapshot(snapshot) }
        scope.launch {
            try {
                syncTriggerManager?.onWorkoutCompleted()
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Logger.e(e) { "Failed to trigger sync after session $sessionId" }
            }
        }
    }

    private fun standaloneBackupEnabled(routineSessionId: String?): Boolean =
        routineSessionId == null && dataBackupManager != null && preferencesManager.preferencesFlow.value.autoBackupEnabled

    private fun exportCommittedStandaloneSession(session: WorkoutSession, eligibleAtStop: Boolean) {
        if (!eligibleAtStop || session.routineSessionId != null) return
        val backup = dataBackupManager ?: return
        val sessionId = session.id
        scope.launch {
            try {
                backup.exportSession(sessionId)
                    .onFailure { error -> Logger.w(error) { "Auto-backup failed for session $sessionId" } }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Logger.e(e) { "Auto-backup failed for session $sessionId" }
            }
        }
    }

    /**
     * One post-commit effect failing must not abandon the ones after it: a
     * transient markAsPr error used to skip health export, cycle progress and
     * the sync trigger for an already-saved set. Cancellation still propagates
     * so a torn-down scope reopens the claim and retains the snapshot.
     */
    private inline fun isolatedPostCommitEffect(
        sessionId: String,
        name: String,
        effect: () -> Unit,
    ) {
        try {
            effect()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Logger.e(error) { "Post-save $name failed for session $sessionId (the workout itself is saved)" }
        }
    }

    private suspend fun updateCycleProgressFromSnapshot(snapshot: WorkoutExitSnapshot) {
        if (!snapshot.shouldUpdateCycleProgress) return
        val cycleId = snapshot.cycleId ?: return
        val dayNumber = snapshot.cycleDayNumber ?: return
        updateCycleProgress(snapshot.lease.profileId, cycleId, dayNumber)
    }

    private fun logPersistenceDeduplicated(snapshot: WorkoutExitSnapshot) {
        logExecutionEvent(
            LogEventType.WORKOUT_PERSISTENCE,
            "executionId=${snapshot.lease.executionId},sessionId=${snapshot.session.id}," +
                "transition=deduplicated,path=${snapshot.terminalPath}",
        )
    }

    private fun cancelSetOwnedPresentationJobs(lease: ExecutionLease) {
        executionGuard.cancelPresentationJobsFor(lease)
        coordinator._weightAdjustmentRecommendation.value = null
        coordinator.isCurrentWorkoutTimed = false
        coordinator.isCurrentTimedCableExercise = false
        coordinator._isCurrentExerciseBodyweight.value = false
        coordinator._hapticEvents.tryEmit(HapticEvent.WORKOUT_END)
        coordinator.workoutJob?.cancel()
        coordinator.workoutJob = null
        coordinator.bodyweightTimerJob?.cancel()
        coordinator.bodyweightTimerJob = null
        coordinator._timedExerciseRemainingSeconds.value = null
        coordinator.restTimerJob?.cancel()
        coordinator.restTimerJob = null
        coordinator.restDeadlineElapsedRealtimeMs = null
        cancelAutoStartTimer()
        cancelJustLiftEggTimer()
        stopMotionStartDetection()
        repFreshnessGate.invalidate(lease)
        coordinator.setRepMetrics.clear()
        resetBiomechanicsContext(lease)
        coordinator.repQualityScorer.reset()
        coordinator._latestRepQuality.value = null
        coordinator.repBoundaryTimestamps.value = emptyList()
        coordinator.warmupRepEventSampleMs = 0L
    }

    private fun detachEndedRoutineFromCoordinator() {
        clearRunStart()
        coordinator._loadedRoutine.value = null
        coordinator.routineStartTime = 0
        coordinator.currentRoutineSessionId = null
        coordinator.currentRoutineName = null
        coordinator.currentRoutineId = null
        coordinator.routineAccumulatedCalories = 0f
        coordinator._completedRoutineSetKeys.value = emptySet()
        coordinator.preWarmupWorkingParameters = null
        coordinator.routineLaunchOrigin = null
        // Issue #1494: an ended routine run must not leave its cycle day behind. With no
        // routine loaded, the next standalone set would otherwise credit that day.
        coordinator.activeCycleId = null
        coordinator.activeCycleDayNumber = null
        terminalRoutineCycleCredit = null
    }

    private fun captureRuntimeCleanupTarget(
        owner: RestoredRuntimeOwner,
        reason: RuntimeCleanupReason,
        exitPresentation: Boolean = false,
    ) = RuntimeCleanupTarget(
        reason = reason,
        lookupKey = owner.handle.lookupKey,
        initialRowRevision = null,
        expectedDocument = owner.document,
        source = RuntimeCleanupSource.RestoredOwner(
            owner = owner.guardOwner,
            engineVersion = owner.documentVersion,
        ),
        planVariant = runtimeCleanupPlanVariant(owner.document),
        exitPresentation = exitPresentation,
    )

    private fun captureRuntimeCleanupTarget(
        candidate: RuntimeCleanupCandidate,
        reason: RuntimeCleanupReason,
        exitPresentation: Boolean = false,
    ) = RuntimeCleanupTarget(
        reason = reason,
        lookupKey = ActiveWorkoutRuntimeLookupKey(
            profileId = candidate.document.profileId,
            routineSessionId = candidate.document.routineSessionId,
        ),
        initialRowRevision = (candidate.source as? RuntimeCleanupSource.ColdHandle)?.rowRevision,
        expectedDocument = candidate.document,
        source = candidate.source,
        planVariant = runtimeCleanupPlanVariant(candidate.document),
        exitPresentation = exitPresentation,
    )

    private fun captureColdRuntimeCleanupTarget(
        handle: RoutineResumeHandle.Persisted,
        loadResult: ActiveWorkoutRuntimeLoadResult,
        reason: RuntimeCleanupReason,
    ): RuntimeCleanupTarget {
        val document = (loadResult as? ActiveWorkoutRuntimeLoadResult.Loaded)?.document
        return RuntimeCleanupTarget(
            reason = reason,
            lookupKey = handle.lookupKey,
            initialRowRevision = handle.rowRevision,
            expectedDocument = document,
            source = RuntimeCleanupSource.ColdHandle(handle.rowRevision),
            planVariant = document?.let(::runtimeCleanupPlanVariant) ?: RuntimeCleanupPlanVariant.NONE,
            exitPresentation = false,
        )
    }

    private fun runtimeCleanupPlanVariant(document: ActiveWorkoutRuntimeDocument) = when (document.restTransitionPlan) {
        null -> RuntimeCleanupPlanVariant.NONE
        is RestTransitionPlan.NormalAdvance -> RuntimeCleanupPlanVariant.NORMAL
        is RestTransitionPlan.UnresolvedDropOffer -> RuntimeCleanupPlanVariant.UNRESOLVED
        is RestTransitionPlan.AcceptedRetry -> RuntimeCleanupPlanVariant.ACCEPTED
        is RestTransitionPlan.Declined -> RuntimeCleanupPlanVariant.DECLINED
    }

    private fun beginRestoredRuntimeTerminalCleanup(
        owner: RestoredRuntimeOwner,
        reason: RuntimeCleanupReason,
    ) {
        val candidate = captureRuntimeCleanupTarget(owner, reason, exitPresentation = true)
        val target = installRuntimeCleanupIntent(candidate)
            ?: pendingRuntimeCleanupRef.value.firstOrNull { existing ->
                sameRuntimeCleanupTargetIdentity(existing, candidate)
            }
            ?: run {
                coordinator.stopWorkoutInProgress.value = false
                return
            }
        ownStopWorkoutCleanupTarget(target)
        executionGuard.supersedeRecoveryPublication()
        executionGuard.supersedeQueuedSuccessors()
        supersedePendingResetStart()
        launchRuntimeCleanup(target)
    }

    internal fun beginRoutineCompletedRuntimeCleanup() {
        pendingRestRackSelections.clear()
        beginTrackedRuntimeCleanup(RuntimeCleanupReason.ROUTINE_COMPLETED)
    }

    internal fun beginRoutineAbandonmentRuntimeCleanup() {
        pendingRestRackSelections.clear()
        beginTrackedRuntimeCleanup(RuntimeCleanupReason.EXPLICIT_RESTART)
    }

    private fun clearRunStart() {
        val start = activeRunStart.getAndSet(null) ?: return
        start.revision?.let { retireRunStartRevision(start.document, it) }
    }

    private fun retireRunStartRevision(document: RoutineRunStartDocument, revision: ActiveWorkoutRuntimeRowRevision) {
        val target = RuntimeCleanupTarget(
            reason = RuntimeCleanupReason.DISCARD_RECOVERY,
            lookupKey = ActiveWorkoutRuntimeLookupKey(document.profileId, document.routineSessionId),
            initialRowRevision = revision,
            expectedDocument = null,
            source = RuntimeCleanupSource.ColdHandle(revision),
            planVariant = RuntimeCleanupPlanVariant.NONE,
            exitPresentation = false,
        )
        installRuntimeCleanupIntent(target)?.let(::launchRuntimeCleanup)
    }

    private fun beginTrackedRuntimeCleanup(reason: RuntimeCleanupReason) {
        clearRunStart()
        beginTrackedRuntimeCleanup(
            reason = reason,
            candidate = runtimeCleanupCandidateRef.value ?: return,
        )
    }

    private fun beginTrackedRuntimeCleanup(
        reason: RuntimeCleanupReason,
        candidate: RuntimeCleanupCandidate,
    ) {
        val capturedTarget = captureRuntimeCleanupTarget(
            candidate = candidate,
            reason = reason,
            exitPresentation = reason == RuntimeCleanupReason.PROFILE_CHANGED,
        )
        val target = installRuntimeCleanupIntent(capturedTarget)
        if (target == null) {
            if (capturedTarget.exitPresentation) {
                pendingRuntimeCleanupRef.value
                    .firstOrNull { existing -> sameRuntimeCleanupTargetIdentity(existing, capturedTarget) }
                    ?.let(::exitRuntimeCleanupPresentationIfCurrent)
            }
            return
        }
        launchRuntimeCleanup(target)
    }

    private fun exitRuntimeCleanupPresentationIfCurrent(
        target: RuntimeCleanupTarget,
        requireDifferentProfile: Boolean = true,
    ) {
        val document = target.expectedDocument ?: return
        executionGuard.mutateConfigurationInputsIf(
            candidateStillCurrent = {
                if (!runtimeCleanupTargetIsPending(target)) return@mutateConfigurationInputsIf false
                if (requireDifferentProfile) {
                    val readyProfile = userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready
                        ?: return@mutateConfigurationInputsIf false
                    if (readyProfile.profile.id == document.profileId) return@mutateConfigurationInputsIf false
                }
                val loadedRoutine = coordinator._loadedRoutine.value
                coordinator.currentRoutineId == document.routineId &&
                    coordinator.currentRoutineSessionId == document.routineSessionId &&
                    (
                        loadedRoutine == null ||
                            (
                                loadedRoutine.id == document.routineId &&
                                    loadedRoutine.profileId == document.profileId
                                )
                        )
            },
        ) {
            detachEndedRoutineFromCoordinator()
            coordinator._workoutState.value = WorkoutState.Idle
            coordinator._routineFlowState.value = RoutineFlowState.NotInRoutine
        }
    }

    private fun exitProfileMismatchedPresentationIfCurrent(readyProfileId: String) {
        val loadedRoutine = coordinator._loadedRoutine.value ?: return
        if (loadedRoutine.profileId == readyProfileId) return
        val routineId = coordinator.currentRoutineId
        val routineSessionId = coordinator.currentRoutineSessionId
        executionGuard.mutateConfigurationInputsIf(
            candidateStillCurrent = {
                val currentReady = userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready
                    ?: return@mutateConfigurationInputsIf false
                currentReady.profile.id == readyProfileId &&
                    coordinator._loadedRoutine.value === loadedRoutine &&
                    coordinator.currentRoutineId == routineId &&
                    coordinator.currentRoutineSessionId == routineSessionId
            },
        ) {
            detachEndedRoutineFromCoordinator()
            coordinator._workoutState.value = WorkoutState.Idle
            coordinator._routineFlowState.value = RoutineFlowState.NotInRoutine
        }
    }

    private fun runtimeCleanupTargetMatchesCandidate(
        target: RuntimeCleanupTarget,
        candidate: RuntimeCleanupCandidate,
    ): Boolean {
        if (target.expectedDocument != candidate.document) return false
        val targetEngineVersion = when (val source = target.source) {
            is RuntimeCleanupSource.ActiveDocument -> source.engineVersion

            is RuntimeCleanupSource.RestoredOwner -> source.engineVersion

            is RuntimeCleanupSource.PendingEngineReplace -> source.expectedPublishedEngineVersion

            is RuntimeCleanupSource.PendingInitialReplace,
            is RuntimeCleanupSource.ColdHandle,
            -> null
        }
        val candidateEngineVersion = when (val source = candidate.source) {
            is RuntimeCleanupSource.ActiveDocument -> source.engineVersion

            is RuntimeCleanupSource.RestoredOwner -> source.engineVersion

            is RuntimeCleanupSource.PendingEngineReplace -> source.expectedPublishedEngineVersion

            is RuntimeCleanupSource.PendingInitialReplace,
            is RuntimeCleanupSource.ColdHandle,
            -> null
        }
        if (targetEngineVersion != null || candidateEngineVersion != null) {
            return targetEngineVersion != null && targetEngineVersion == candidateEngineVersion
        }
        return target.source == candidate.source
    }

    private fun handoffPendingRuntimeReplaceToCleanup(pending: PendingRuntimeReplaceCandidate) {
        val ancestor = pendingRuntimeCleanupRef.value.firstOrNull { target ->
            runtimeCleanupTargetMatchesCandidate(target, pending.origin)
        } ?: return
        enqueueRuntimeCleanupTarget(
            RuntimeCleanupTarget(
                reason = ancestor.reason,
                lookupKey = ActiveWorkoutRuntimeLookupKey(
                    profileId = pending.document.profileId,
                    routineSessionId = pending.document.routineSessionId,
                ),
                initialRowRevision = null,
                expectedDocument = pending.document,
                source = RuntimeCleanupSource.PendingEngineReplace(
                    candidateToken = pending.candidateToken,
                    expectedPublishedEngineVersion = pending.expectedPublishedEngineVersion,
                ),
                planVariant = runtimeCleanupPlanVariant(pending.document),
                exitPresentation = ancestor.exitPresentation,
            ),
        )
    }

    private fun installRuntimeCleanupIntent(target: RuntimeCleanupTarget): RuntimeCleanupTarget? {
        val installed = enqueueRuntimeCleanupTarget(target) ?: return null
        val directOwner = (target.source as? RuntimeCleanupSource.RestoredOwner)?.owner
        val matchingOwner = restoredRuntimeOwnerRef.value
            ?.takeIf { owner ->
                val targetVersion = when (val source = target.source) {
                    is RuntimeCleanupSource.ActiveDocument -> source.engineVersion

                    is RuntimeCleanupSource.RestoredOwner -> source.engineVersion

                    is RuntimeCleanupSource.PendingEngineReplace -> source.expectedPublishedEngineVersion

                    is RuntimeCleanupSource.PendingInitialReplace,
                    is RuntimeCleanupSource.ColdHandle,
                    -> null
                }
                owner.document == target.expectedDocument &&
                    (targetVersion == null || owner.documentVersion == targetVersion)
            }
            ?.guardOwner
        (directOwner ?: matchingOwner)?.let { owner ->
            revokeRestoredActionAuthorityLocked(owner)
            clearRestoredTeardownRetryOwnerIfOwned(owner)
        }
        clearAcceptedRetryStartClaimIfOwned(target)
        pendingRuntimeReplaceCandidateRef.value?.let(::handoffPendingRuntimeReplaceToCleanup)
        return installed
    }

    private fun launchRuntimeCleanup(target: RuntimeCleanupTarget): Job = scope.launch {
        clearActiveWorkoutRuntime(target)
    }

    private fun handoffStopWorkoutCleanupTarget(
        previous: RuntimeCleanupTarget,
        successor: RuntimeCleanupTarget,
    ) {
        stopWorkoutCleanupTargetRef.compareAndSet(previous, successor)
    }

    private fun ownStopWorkoutCleanupTarget(target: RuntimeCleanupTarget) {
        stopWorkoutCleanupTargetRef.value = target
        if (!runtimeCleanupTargetIsPending(target)) {
            releaseStopWorkoutGuardIfOwned(target)
        }
    }

    private fun releaseStopWorkoutGuardIfOwned(target: RuntimeCleanupTarget) {
        if (stopWorkoutCleanupTargetRef.compareAndSet(target, null)) {
            coordinator.stopWorkoutInProgress.value = false
        }
    }

    private fun sameRuntimeCleanupTargetIdentity(
        left: RuntimeCleanupTarget,
        right: RuntimeCleanupTarget,
    ): Boolean {
        if (left.lookupKey != right.lookupKey ||
            left.initialRowRevision != right.initialRowRevision ||
            left.expectedDocument != right.expectedDocument
        ) {
            return false
        }
        if (left.source == right.source) return true
        val leftEngineVersion = when (val source = left.source) {
            is RuntimeCleanupSource.ActiveDocument -> source.engineVersion

            is RuntimeCleanupSource.RestoredOwner -> source.engineVersion

            is RuntimeCleanupSource.PendingEngineReplace -> source.expectedPublishedEngineVersion

            is RuntimeCleanupSource.PendingInitialReplace,
            is RuntimeCleanupSource.ColdHandle,
            -> null
        }
        val rightEngineVersion = when (val source = right.source) {
            is RuntimeCleanupSource.ActiveDocument -> source.engineVersion

            is RuntimeCleanupSource.RestoredOwner -> source.engineVersion

            is RuntimeCleanupSource.PendingEngineReplace -> source.expectedPublishedEngineVersion

            is RuntimeCleanupSource.PendingInitialReplace,
            is RuntimeCleanupSource.ColdHandle,
            -> null
        }
        return leftEngineVersion != null && leftEngineVersion == rightEngineVersion
    }

    private fun enqueueRuntimeCleanupTarget(candidate: RuntimeCleanupTarget): RuntimeCleanupTarget? {
        while (true) {
            val current = pendingRuntimeCleanupRef.value
            if (current.any { existing -> sameRuntimeCleanupTargetIdentity(existing, candidate) }) return null
            if (pendingRuntimeCleanupRef.compareAndSet(current, current + candidate)) {
                connectionLogRepository.info(
                    LogEventType.WORKOUT_PERSISTENCE,
                    "Active workout runtime cleanup",
                    details = "reason=${candidate.reason},planVariant=${candidate.planVariant}",
                )
                return candidate
            }
        }
    }

    private fun runtimeCleanupTargetIsPending(target: RuntimeCleanupTarget): Boolean = pendingRuntimeCleanupRef.value.any { it === target }

    private fun removeRuntimeCleanupTarget(target: RuntimeCleanupTarget) {
        while (true) {
            val current = pendingRuntimeCleanupRef.value
            if (current.none { it === target }) return
            val updated = current.filterNot { it === target }
            if (pendingRuntimeCleanupRef.compareAndSet(current, updated)) return
        }
    }

    private fun clearAcceptedRetryStartClaimIfOwned(target: RuntimeCleanupTarget) {
        val document = target.expectedDocument ?: return
        val transitionId = document.restTransitionPlan?.transitionId ?: return
        while (true) {
            val claim = acceptedRetryStartClaim.value ?: return
            if (claim.sourceStableSessionId != document.sourceStableSessionId ||
                claim.sourceExecutionId != document.sourceExecutionId ||
                claim.transitionId != transitionId
            ) {
                return
            }
            if (acceptedRetryStartClaim.compareAndSet(claim, null)) return
        }
    }

    private fun detachTransitionNavigationForCleanup(
        target: RuntimeCleanupTarget,
    ): CompletableDeferred<CachedTransitionNavigation?>? {
        val document = target.expectedDocument ?: return null
        val transitionId = document.restTransitionPlan?.transitionId
        val sourceExecutionId = document.sourceExecutionId
        if (cachedTransitionNavigation?.let {
                it.transitionId == transitionId && it.sourceExecutionId == sourceExecutionId
            } == true
        ) {
            cachedTransitionNavigation = null
        }
        val pending = pendingTransitionNavigation?.takeIf {
            it.transitionId == transitionId && it.sourceExecutionId == sourceExecutionId
        }
        if (pending != null) {
            pendingTransitionNavigation = null
        }
        return pending?.result
    }

    private fun makeRuntimeCleanupInertLocked(
        target: RuntimeCleanupTarget,
    ): RuntimeCleanupDetachedEffects {
        val document = target.expectedDocument ?: return RuntimeCleanupDetachedEffects()
        val expectedEngineVersion = when (val source = target.source) {
            is RuntimeCleanupSource.ActiveDocument -> source.engineVersion

            is RuntimeCleanupSource.RestoredOwner -> source.engineVersion

            is RuntimeCleanupSource.PendingEngineReplace -> source.expectedPublishedEngineVersion

            is RuntimeCleanupSource.PendingInitialReplace,
            is RuntimeCleanupSource.ColdHandle,
            -> null
        }
        val activeTargetMatches = expectedEngineVersion != null &&
            activeRuntimeDocument == document &&
            activeRuntimeDocumentVersion == expectedEngineVersion
        val pendingTargetMatches = target.source is RuntimeCleanupSource.PendingInitialReplace &&
            pendingInitialRestRuntimeDocument === document
        if (!activeTargetMatches && !pendingTargetMatches) return RuntimeCleanupDetachedEffects()

        if (activeTargetMatches) {
            activeRuntimeDocument = null
            activeRuntimeDocumentVersion += 1L
        }
        if (pendingTargetMatches) pendingInitialRestRuntimeDocument = null
        if (coordinator._restTransitionPlan.value == document.restTransitionPlan) {
            coordinator._restTransitionPlan.value = null
        }
        val persistedTimerJob = persistedRestTimerOwner?.job
        persistedRestTimerOwner = null
        val legacyTimerJob = coordinator.restTimerJob
        coordinator.restTimerJob = null
        coordinator.restDeadlineElapsedRealtimeMs = null
        coordinator._restSecondsRemaining.value = 0
        coordinator._restOriginalDuration.value = 0
        coordinator._isRestPaused.value = false
        val pendingNavigation = detachTransitionNavigationForCleanup(target)
        if (target.exitPresentation &&
            coordinator.currentRoutineId == document.routineId &&
            coordinator.currentRoutineSessionId == document.routineSessionId
        ) {
            detachEndedRoutineFromCoordinator()
            coordinator._workoutState.value = WorkoutState.Idle
            coordinator._routineFlowState.value = RoutineFlowState.NotInRoutine
        }
        return RuntimeCleanupDetachedEffects(
            completeNavigationFollower = pendingNavigation?.let { follower ->
                { follower.complete(null) }
            },
            jobs = listOfNotNull(persistedTimerJob, legacyTimerJob).distinct(),
        )
    }

    private fun pendingEngineReplacementTarget(
        predecessor: RuntimeCleanupTarget,
        document: ActiveWorkoutRuntimeDocument,
    ): RuntimeCleanupTarget? = pendingRuntimeCleanupRef.value.firstOrNull { candidate ->
        candidate !== predecessor &&
            candidate.reason == predecessor.reason &&
            candidate.lookupKey == predecessor.lookupKey &&
            candidate.expectedDocument == document &&
            candidate.source is RuntimeCleanupSource.PendingEngineReplace
    }

    private suspend fun clearActiveWorkoutRuntime(target: RuntimeCleanupTarget): RuntimeCleanupResult {
        var detachedEffects = RuntimeCleanupDetachedEffects()
        return try {
            restTransitionMutex.withLock {
                var currentTarget = target
                while (true) {
                    if (!runtimeCleanupTargetIsPending(currentTarget)) {
                        releaseStopWorkoutGuardIfOwned(currentTarget)
                        return@withLock RuntimeCleanupResult.SUPERSEDED
                    }
                    val nextEffects = makeRuntimeCleanupInertLocked(currentTarget)
                    detachedEffects = RuntimeCleanupDetachedEffects(
                        completeNavigationFollower = detachedEffects.completeNavigationFollower
                            ?: nextEffects.completeNavigationFollower,
                        jobs = (detachedEffects.jobs + nextEffects.jobs).distinct(),
                    )
                    val loaded = activeWorkoutRuntimeRepository.load(
                        profileId = currentTarget.lookupKey.profileId,
                        routineSessionId = currentTarget.lookupKey.routineSessionId,
                    )
                    currentCoroutineContext().ensureActive()
                    val revision = when (loaded) {
                        is ActiveWorkoutRuntimeLoadResult.Started -> {
                            if (currentTarget.source !is RuntimeCleanupSource.ColdHandle || loaded.rowRevision != currentTarget.initialRowRevision) {
                                removeRuntimeCleanupTarget(currentTarget)
                                releaseStopWorkoutGuardIfOwned(currentTarget)
                                return@withLock RuntimeCleanupResult.SUPERSEDED
                            }
                            loaded.rowRevision
                        }
                        ActiveWorkoutRuntimeLoadResult.Missing -> {
                            finishRuntimeCleanupLocked(currentTarget)
                            return@withLock RuntimeCleanupResult.CLEARED
                        }

                        is ActiveWorkoutRuntimeLoadResult.Loaded -> {
                            val exactLoadedTarget = if (currentTarget.source is RuntimeCleanupSource.ColdHandle) {
                                loaded.rowRevision == currentTarget.initialRowRevision
                            } else {
                                currentTarget.expectedDocument != null &&
                                    loaded.document == currentTarget.expectedDocument
                            }
                            if (!exactLoadedTarget) {
                                val successor = if (currentTarget.source is RuntimeCleanupSource.ColdHandle) {
                                    null // A cold handle may consume only its discovered revision.
                                } else {
                                    pendingEngineReplacementTarget(currentTarget, loaded.document)
                                }
                                if (successor != null) {
                                    handoffStopWorkoutCleanupTarget(currentTarget, successor)
                                }
                                retireRuntimeCleanupCandidate(currentTarget)
                                removeRuntimeCleanupTarget(currentTarget)
                                if (successor == null) {
                                    releaseStopWorkoutGuardIfOwned(currentTarget)
                                    return@withLock RuntimeCleanupResult.SUPERSEDED
                                }
                                currentTarget = successor
                                continue
                            }
                            loaded.rowRevision
                        }

                        is ActiveWorkoutRuntimeLoadResult.Rejected -> {
                            if (currentTarget.source !is RuntimeCleanupSource.ColdHandle ||
                                loaded.rowRevision != currentTarget.initialRowRevision
                            ) {
                                retireRuntimeCleanupCandidate(currentTarget)
                                removeRuntimeCleanupTarget(currentTarget)
                                releaseStopWorkoutGuardIfOwned(currentTarget)
                                return@withLock RuntimeCleanupResult.SUPERSEDED
                            }
                            loaded.rowRevision
                        }
                    }
                    val deleted = activeWorkoutRuntimeRepository.deleteIfRevisionMatches(
                        profileId = currentTarget.lookupKey.profileId,
                        routineSessionId = currentTarget.lookupKey.routineSessionId,
                        expectedRevision = revision,
                    )
                    currentCoroutineContext().ensureActive()
                    if (!deleted) {
                        val current = activeWorkoutRuntimeRepository.load(
                            profileId = currentTarget.lookupKey.profileId,
                            routineSessionId = currentTarget.lookupKey.routineSessionId,
                        )
                        currentCoroutineContext().ensureActive()
                        val exactTargetStillPresent = when (current) {
                            is ActiveWorkoutRuntimeLoadResult.Started -> currentTarget.source is RuntimeCleanupSource.ColdHandle &&
                                current.rowRevision == revision && current.rowRevision == currentTarget.initialRowRevision
                            ActiveWorkoutRuntimeLoadResult.Missing -> {
                                finishRuntimeCleanupLocked(currentTarget)
                                return@withLock RuntimeCleanupResult.CLEARED
                            }

                            is ActiveWorkoutRuntimeLoadResult.Loaded ->
                                current.rowRevision == revision &&
                                    if (currentTarget.source is RuntimeCleanupSource.ColdHandle) {
                                        current.rowRevision == currentTarget.initialRowRevision
                                    } else {
                                        currentTarget.expectedDocument != null &&
                                            current.document == currentTarget.expectedDocument
                                    }

                            is ActiveWorkoutRuntimeLoadResult.Rejected ->
                                currentTarget.source is RuntimeCleanupSource.ColdHandle &&
                                    current.rowRevision == revision &&
                                    current.rowRevision == currentTarget.initialRowRevision
                        }
                        if (!exactTargetStillPresent) {
                            retireRuntimeCleanupCandidate(currentTarget)
                            removeRuntimeCleanupTarget(currentTarget)
                            releaseStopWorkoutGuardIfOwned(currentTarget)
                            return@withLock RuntimeCleanupResult.SUPERSEDED
                        }
                        return@withLock RuntimeCleanupResult.RETRYABLE_FAILURE
                    }
                    finishRuntimeCleanupLocked(currentTarget)
                    return@withLock RuntimeCleanupResult.DELETED_EXACT
                }
                @Suppress("UNREACHABLE_CODE")
                RuntimeCleanupResult.SUPERSEDED
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            RuntimeCleanupResult.RETRYABLE_FAILURE
        } finally {
            detachedEffects.jobs.forEach { it.cancel() }
            detachedEffects.completeNavigationFollower?.invoke()
        }
    }

    private fun finishRuntimeCleanupLocked(target: RuntimeCleanupTarget) {
        val document = target.expectedDocument
        if (document == null) {
            removeRuntimeCleanupTarget(target)
            releaseStopWorkoutGuardIfOwned(target)
            return
        }
        val expectedEngineVersion = when (val source = target.source) {
            is RuntimeCleanupSource.ActiveDocument -> source.engineVersion

            is RuntimeCleanupSource.RestoredOwner -> source.engineVersion

            is RuntimeCleanupSource.PendingEngineReplace -> source.expectedPublishedEngineVersion

            is RuntimeCleanupSource.PendingInitialReplace,
            is RuntimeCleanupSource.ColdHandle,
            -> null
        }
        val activeTargetMatches = expectedEngineVersion != null &&
            activeRuntimeDocument == document &&
            activeRuntimeDocumentVersion == expectedEngineVersion
        val pendingTargetMatches = target.source is RuntimeCleanupSource.PendingInitialReplace &&
            pendingInitialRestRuntimeDocument === document
        if (activeTargetMatches) {
            activeRuntimeDocument = null
            activeRuntimeDocumentVersion += 1L
        }
        if (pendingTargetMatches) {
            pendingInitialRestRuntimeDocument = null
        }
        if ((activeTargetMatches || pendingTargetMatches) &&
            coordinator._restTransitionPlan.value == document.restTransitionPlan
        ) {
            coordinator._restTransitionPlan.value = null
        }
        retireRuntimeCleanupCandidate(target)
        removeRuntimeCleanupTarget(target)
        releaseStopWorkoutGuardIfOwned(target)
    }

    private fun retireRuntimeCleanupCandidate(target: RuntimeCleanupTarget) {
        val document = target.expectedDocument ?: return
        val expectedEngineVersion = when (val source = target.source) {
            is RuntimeCleanupSource.ActiveDocument -> source.engineVersion

            is RuntimeCleanupSource.RestoredOwner -> source.engineVersion

            is RuntimeCleanupSource.PendingEngineReplace -> source.expectedPublishedEngineVersion

            is RuntimeCleanupSource.PendingInitialReplace,
            is RuntimeCleanupSource.ColdHandle,
            -> null
        }
        while (true) {
            val candidate = runtimeCleanupCandidateRef.value ?: return
            val candidateEngineVersion = when (val source = candidate.source) {
                is RuntimeCleanupSource.ActiveDocument -> source.engineVersion

                is RuntimeCleanupSource.RestoredOwner -> source.engineVersion

                is RuntimeCleanupSource.PendingEngineReplace -> source.expectedPublishedEngineVersion

                is RuntimeCleanupSource.PendingInitialReplace,
                is RuntimeCleanupSource.ColdHandle,
                -> null
            }
            val targetSourceMatches = when (val source = target.source) {
                is RuntimeCleanupSource.PendingInitialReplace ->
                    (candidate.source as? RuntimeCleanupSource.PendingInitialReplace)?.candidateToken == source.candidateToken

                is RuntimeCleanupSource.ActiveDocument,
                is RuntimeCleanupSource.RestoredOwner,
                is RuntimeCleanupSource.PendingEngineReplace,
                -> candidateEngineVersion == expectedEngineVersion

                is RuntimeCleanupSource.ColdHandle -> candidate.source == source
            }
            if (candidate.document != document || !targetSourceMatches) return
            if (runtimeCleanupCandidateRef.compareAndSet(candidate, null)) return
        }
    }

    internal fun retryPendingRuntimeCleanup(): Job? {
        val target = pendingRuntimeCleanupRef.value.firstOrNull() ?: return null
        return scope.launch {
            clearActiveWorkoutRuntime(target)
        }
    }

    internal fun pendingRuntimeCleanupReasonForTest(): RuntimeCleanupReason? = pendingRuntimeCleanupRef.value.firstOrNull()?.reason

    private fun captureCompletedNoLeasePresentation(): CompletedNoLeasePresentation? {
        if (executionGuard.currentLease != null ||
            restoredRuntimeOwnerRef.value != null ||
            activeRuntimeDocument != null ||
            runtimeCleanupCandidateRef.value != null ||
            pendingRuntimeCleanupRef.value.isNotEmpty()
        ) {
            return null
        }
        val loadedRoutine = coordinator._loadedRoutine.value ?: return null
        val flowState = coordinator._routineFlowState.value as? RoutineFlowState.Complete ?: return null
        return CompletedNoLeasePresentation(
            loadedRoutine = loadedRoutine,
            routineId = coordinator.currentRoutineId,
            routineSessionId = coordinator.currentRoutineSessionId,
            workoutState = coordinator._workoutState.value,
            routineFlowState = flowState,
        )
    }

    private fun exitCompletedNoLeasePresentationIfCurrent(
        presentation: CompletedNoLeasePresentation,
    ): Boolean = executionGuard.mutateConfigurationInputsIf(
        candidateStillCurrent = {
            executionGuard.currentLease == null &&
                restoredRuntimeOwnerRef.value == null &&
                activeRuntimeDocument == null &&
                runtimeCleanupCandidateRef.value == null &&
                pendingRuntimeCleanupRef.value.isEmpty() &&
                coordinator._loadedRoutine.value === presentation.loadedRoutine &&
                coordinator.currentRoutineId == presentation.routineId &&
                coordinator.currentRoutineSessionId == presentation.routineSessionId &&
                coordinator._workoutState.value == presentation.workoutState &&
                coordinator._routineFlowState.value == presentation.routineFlowState
        },
    ) {
        executionGuard.supersedeRecoveryPublication()
        executionGuard.supersedeQueuedSuccessors()
        supersedePendingResetStart()
        detachEndedRoutineFromCoordinator()
        coordinator._workoutState.value = WorkoutState.Idle
        coordinator._routineFlowState.value = RoutineFlowState.NotInRoutine
    }

    /**
     * Stop Set / Skip Exercise leave a held final rest without completing the run. Drop the hold
     * the way Continue does (durable clear, appended rows kept) so START is not gated by it.
     */
    private fun releaseHeldFinalRestForStop() {
        val held = coordinator._finalRestDecision.value ?: return
        val document = activeRuntimeDocument ?: return
        if (document.heldPhase() == null || document.routineSessionId != held.runId ||
            coordinator._workoutState.value !is WorkoutState.Resting
        ) return
        setActiveRuntimeDocument(
            document.copy(
                restTransitionPlan = null,
                extension = document.extension?.takeIf { it.rows.isNotEmpty() }?.copy(phase = WorkoutExtensionPhase.IN_PROGRESS),
            ),
        )
        coordinator._restTransitionPlan.value = null
        coordinator._finalRestDecision.value = null
        coordinator.restTimerJob?.cancel()
        coordinator.restTimerJob = null
    }

    fun stopWorkout(exitingWorkout: Boolean = false) {
        // A decision-owned rest has already stopped the machine. Back > End Workout takes the
        // rest card's End path (identity-checked consumeFinalRest); other callers must not
        // end it anonymously.
        coordinator.finalRestDecision.value?.let { held ->
            if (exitingWorkout) scope.launch { consumeFinalRest(held, end = true) }
            return
        }
        pendingRestRackSelections.clear()
        val cleanupCandidateAtInvocation = if (exitingWorkout) runtimeCleanupCandidateRef.value else null
        val restoredOwnerAtInvocation = restoredRuntimeOwnerRef.value
        val pendingNoLeaseCleanupAtInvocation = if (
            exitingWorkout &&
            executionGuard.currentLease == null &&
            restoredOwnerAtInvocation == null
        ) {
            cleanupCandidateAtInvocation?.let { candidate ->
                pendingRuntimeCleanupRef.value.firstOrNull { target ->
                    runtimeCleanupTargetMatchesCandidate(target, candidate)
                }
            }
        } else {
            null
        }
        val completedNoLeasePresentationAtInvocation = if (
            exitingWorkout &&
            executionGuard.currentLease == null &&
            restoredOwnerAtInvocation == null &&
            pendingNoLeaseCleanupAtInvocation == null
        ) {
            captureCompletedNoLeasePresentation()
        } else {
            null
        }
        if (executionGuard.currentLease == null && restoredOwnerAtInvocation != null) {
            if (!exitingWorkout) return
            if (!coordinator.stopWorkoutInProgress.compareAndSet(expect = false, update = true)) return
            beginRestoredRuntimeTerminalCleanup(
                owner = restoredOwnerAtInvocation,
                reason = RuntimeCleanupReason.END_WORKOUT,
            )
            return
        }
        if (pendingNoLeaseCleanupAtInvocation != null) {
            if (!coordinator.stopWorkoutInProgress.compareAndSet(expect = false, update = true)) return
            ownStopWorkoutCleanupTarget(pendingNoLeaseCleanupAtInvocation)
            executionGuard.supersedeRecoveryPublication()
            executionGuard.supersedeQueuedSuccessors()
            supersedePendingResetStart()
            exitRuntimeCleanupPresentationIfCurrent(
                target = pendingNoLeaseCleanupAtInvocation,
                requireDifferentProfile = false,
            )
            launchRuntimeCleanup(pendingNoLeaseCleanupAtInvocation)
            return
        }
        if (completedNoLeasePresentationAtInvocation != null) {
            if (!coordinator.stopWorkoutInProgress.compareAndSet(expect = false, update = true)) return
            try {
                exitCompletedNoLeasePresentationIfCurrent(completedNoLeasePresentationAtInvocation)
            } finally {
                coordinator.stopWorkoutInProgress.value = false
            }
            return
        }
        executionGuard.supersedeRecoveryPublication()
        executionGuard.supersedeQueuedSuccessors()
        supersedePendingResetStart()
        // C1: Atomic compareAndSet prevents TOCTOU race — only the first caller proceeds
        if (!coordinator.stopWorkoutInProgress.compareAndSet(expect = false, update = true)) return
        if (exitingWorkout) clearRunStart()
        val cleanupTarget = cleanupCandidateAtInvocation?.let { cleanupCandidate ->
            val candidate = captureRuntimeCleanupTarget(
                cleanupCandidate,
                RuntimeCleanupReason.END_WORKOUT,
            )
            installRuntimeCleanupIntent(candidate)
                ?: pendingRuntimeCleanupRef.value.firstOrNull { existing ->
                    sameRuntimeCleanupTargetIdentity(existing, candidate)
                }
        }?.also(::ownStopWorkoutCleanupTarget)

        val lease = executionGuard.currentLease
        val requestedCompletion = try {
            lease?.let { currentLease ->
                bodyweightCompletionGate.pendingFor(currentLease)
                    ?: completionFor(currentLease, SetEndReason.USER_STOPPED)
            }
        } catch (error: IllegalArgumentException) {
            // Invalid completion metadata must remain an error, but cannot prevent RESET.
            // Keep the stop guard latched: repeated Stop must not issue another teardown
            // or manufacture a successful completion/save from the rejected facts.
            if (lease != null && executionGuard.isCurrent(lease)) {
                beginMachineTeardown(
                    lease,
                    if (exitingWorkout) TeardownReason.END_WORKOUT else TeardownReason.MANUAL_STOP,
                )
                bodyweightCompletionGate.invalidate(lease)
                clearDangerZoneCountdownOverride(lease)
                cancelSetOwnedPresentationJobs(lease)
            }
            throw error
        }
        val completion = when (val claim = requestedCompletion?.let(executionGuard::claimCompletion)) {
            is CompletionClaimResult.Claimed -> claim.completion.also { claimed ->
                afterCompletionClaim(claimed.lease.executionId, claimed.lease.sessionId, claimed.reason)
            }

            is CompletionClaimResult.AlreadyClaimed -> claim.completion

            CompletionClaimResult.Rejected -> {
                if (cleanupTarget != null) {
                    launchRuntimeCleanup(cleanupTarget)
                } else {
                    coordinator.stopWorkoutInProgress.value = false
                }
                return
            }

            null -> null
        }
        lease?.let(bodyweightCompletionGate::invalidate)
        lease?.let(::clearDangerZoneCountdownOverride)
        if (exitingWorkout && completion != null) {
            val snapshot = captureExitSnapshot(completion, TerminalPath.END_WORKOUT)
            val endingRun = coordinator.currentRoutineSessionId
            val endingProfile = coordinator._loadedRoutine.value?.profileId
            executionGuard.invalidateCurrent(ExecutionInvalidationReason.END_WORKOUT)
            cancelSetOwnedPresentationJobs(completion.lease)
            detachEndedRoutineFromCoordinator()
            coordinator._workoutState.value = WorkoutState.Idle
            coordinator._routineFlowState.value = RoutineFlowState.NotInRoutine
            launchSnapshotPersistence(snapshot)
            cleanupTarget?.let(::launchRuntimeCleanup)
            if (endingRun != null && endingProfile != null) {
                finishAfterCommits(endingProfile, endingRun, "routine-end-early") {}
            }
            beginMachineTeardown(completion.lease, TeardownReason.END_WORKOUT)
            return
        }

        val deferBiomechanicsForManualStop = completion != null && hasActiveBiomechanicsJobs(completion.lease)
        val manualSnapshot = if (deferBiomechanicsForManualStop) {
            null
        } else {
            completion?.let { captureExitSnapshot(it, TerminalPath.MANUAL_STOP) }
        }
        val manualCommit = manualSnapshot?.let { launchSnapshotPersistence(it) }
        val shouldExitToIdle = exitingWorkout
        coordinator._weightAdjustmentRecommendation.value = null

        coordinator.workoutJob?.cancel()
        coordinator.workoutJob = null

        coordinator.bodyweightTimerJob?.cancel()
        coordinator.bodyweightTimerJob = null
        coordinator._timedExerciseRemainingSeconds.value = null

        coordinator.restTimerJob?.cancel()
        coordinator.restTimerJob = null
        coordinator.restDeadlineElapsedRealtimeMs = null
        cancelJustLiftEggTimer()

        // The no-snapshot save below runs in a launched continuation, after a suspension.
        // A teardown or reset (clearSharedStateForNewWorkout, a routine start) can zero
        // workoutStartTime/warmupCompleteTimeMs and clear the samples before it runs, which
        // saved sessions starting 1970-01-01 with a duration of "now". Read the set's timing
        // here, at Stop, and let the continuation use only these values.
        val startAtStopMs = coordinator.workoutStartTime
        val warmupCompleteAtStopMs = coordinator.warmupCompleteTimeMs
        val firstSampleAtStopMs = coordinator.collectedMetrics.snapshot().firstOrNull()?.timestamp
        val manualBackupEligibleAtStop = completion == null && standaloneBackupEnabled(coordinator.currentRoutineSessionId)
        val repCountAtStop = coordinator._repCount.value
        val paramsAtStop = coordinator._workoutParameters.value
        val ownerRunAtStop = coordinator.currentRoutineSessionId
        val capturedAttribution = executionContext?.lease
        val legacySessionId = generateUUID()
        val legacySetId = if (paramsAtStop.selectedExerciseId != null && repCountAtStop.workingReps > 0) generateUUID() else null
        val hasLegacyWork = firstSampleAtStopMs != null || repCountAtStop.totalReps != 0 || SessionTiming.resolve(
            startAtStopMs, warmupCompleteAtStopMs, wallClockMillisProvider(), firstSampleAtStopMs,
        ).startKnown
        val legacyBarrier = if (completion == null && ownerRunAtStop != null && hasLegacyWork && capturedAttribution?.discardsSet != true) {
            coordinator._loadedRoutine.value?.profileId?.let { commitBarrier(it, ownerRunAtStop) }
        } else null
        val legacyAttempt = legacyBarrier?.register(legacySessionId, legacySetId)
        // Issue #1428: a partner's set never takes the strap owner's heart-rate recording.
        val stopRecordsHeartRate = executionContext?.lease?.recordsHeartRate != false
        val polarSessionIdAtStop = hrmBleManager?.currentRecordingSessionId
        val polarSummaryAtStop = if (completion == null && stopRecordsHeartRate) {
            polarSessionIdAtStop?.let { sessionId ->
                hrmBleManager.freezeSessionRecording(sessionId)
            }
        } else {
            null
        }

        val completeStop: () -> Unit = {
            launchPresentationContinuation(lease, onNoLeaseFailure = { legacyAttempt?.failed(it) }) {
                if (completion != null) {
                    var resolvedManualSnapshot = manualSnapshot
                    var resolvedManualCommit = manualCommit
                    if (resolvedManualSnapshot == null) {
                        awaitBiomechanicsJobs(completion.lease)
                        if (!hasCurrentAuthority(completion.lease, "manual_stop_after_biomechanics")) {
                            return@launchPresentationContinuation
                        }
                        resolvedManualSnapshot = captureExitSnapshot(completion, TerminalPath.MANUAL_STOP)
                        resolvedManualCommit = launchSnapshotPersistence(resolvedManualSnapshot)
                    }
                    if (!hasCurrentAuthority(resolvedManualSnapshot.lease, "manual_stop_continuation")) {
                        return@launchPresentationContinuation
                    }
                    coordinator.isCurrentWorkoutTimed = false
                    coordinator.isCurrentTimedCableExercise = false
                    coordinator._isCurrentExerciseBodyweight.value = false
                    if (!hasCurrentAuthority(resolvedManualSnapshot.lease, "manual_stop_haptic")) {
                        return@launchPresentationContinuation
                    }
                    coordinator._hapticEvents.emit(HapticEvent.WORKOUT_END)
                    if (!hasCurrentAuthority(resolvedManualSnapshot.lease, "manual_stop_after_haptic")) {
                        return@launchPresentationContinuation
                    }
                    coordinator.setRepMetrics.clear()
                    resetBiomechanicsContext(resolvedManualSnapshot.lease)
                    coordinator.repQualityScorer.reset()
                    coordinator._latestRepQuality.value = null
                    coordinator.repBoundaryTimestamps.value = emptyList()
                    coordinator.warmupRepEventSampleMs = 0L

                    if (resolvedManualSnapshot.postSaveInput.isJustLift) {
                        Logger.d("Just Lift: Restarting monitor polling to clear machine fault state")
                        bleRepository.restartMonitorPolling()
                        // Issue #714: persist the snapshot's pre-teardown capture, never live
                        // post-teardown params. persistSnapshot writes the same frozen data
                        // under the same execution id, so whichever lands first is correct.
                        persistJustLiftDefaultsBestEffort(resolvedManualSnapshot)
                        coordinator._workoutParameters.update { params ->
                            params.copy(selectedExerciseId = null)
                        }
                    }

                    // Issue #869: the summary follows the set's commit, as on auto-complete.
                    awaitSetCommitBeforeSummary(resolvedManualSnapshot.lease, resolvedManualCommit)
                    if (!hasCurrentAuthority(resolvedManualSnapshot.lease, "manual_stop_summary")) {
                        return@launchPresentationContinuation
                    }
                    coordinator._workoutState.value = resolvedManualSnapshot.presentationSummary
                    return@launchPresentationContinuation
                }

                coordinator.isCurrentWorkoutTimed = false
                coordinator.isCurrentTimedCableExercise = false
                coordinator._isCurrentExerciseBodyweight.value = false

                val currentExercise = coordinator._loadedRoutine.value?.exercises?.getOrNull(coordinator._currentExerciseIndex.value)
                val legacyContext = lease?.let { stoppedLease ->
                    executionContext?.takeIf {
                        it.lease.executionId == stoppedLease.executionId &&
                            it.lease.sessionId == stoppedLease.sessionId
                    }
                }
                val legacyAttemptNumber = legacyContext?.completionFacts?.attemptNumber ?: 1
                Logger.d(tag = "ActiveSessionEngine") { "Manual stop continuation: exitingWorkout=$shouldExitToIdle" }
                coordinator._hapticEvents.emit(HapticEvent.WORKOUT_END)

                val repCount = repCountAtStop
                val isJustLift = paramsAtStop.isJustLift

                if (isJustLift) {
                    Logger.d("Just Lift: Restarting monitor polling to clear machine fault state")
                    bleRepository.restartMonitorPolling()
                }

                // FP-6: attribute this save to the profile that OWNED the set, never to
                // whichever profile happens to be active when Stop is pressed. The outer
                // `lease` parameter of this function is always null in this branch — a
                // non-null lease always produces a completion, which takes the snapshot
                // path above. `executionContext?.lease` below is a DIFFERENT lease (the one
                // startWorkout() installed) and is the first source, so do not delete it
                // as dead code. The owning profile comes from that execution context, the same
                // start that set the coordinator state being written here; then from the
                // active runtime document (routine rest transitions publish one); and only
                // as a last resort from the live active profile, which is all this path
                // used before.
                val attributionLease = capturedAttribution
                // Issue #1428: a partner's set is saved under the partner's profile and a
                // guest's set is not saved at all.
                val discardLegacySet = attributionLease?.discardsSet == true
                val creditsLegacyRoutineOwner = attributionLease?.creditsRoutineOwner ?: true
                val attributionProfileId = attributionLease?.attributedProfileId
                    ?: activeRuntimeDocument?.profileId
                    ?: userProfileRepository.activeProfile.value?.id
                    ?: "default"
                // Issue #1366 review: attributionProfileId is derived from this same
                // lease whenever it exists, so a profile guard here can never be false.
                val attributionExecutionId = attributionLease?.executionId

                val params = paramsAtStop
                val recordedWeightPerCableKg = recordedWeightPerCableKg(
                    params,
                    legacyContext?.completionFacts?.executedWeightPerCableKg,
                )
                val legacyLogicalSetKey = legacyContext?.completionFacts?.routineIdentity?.logicalSetKey
                    ?: ownerRunAtStop?.let { routineSessionId ->
                        currentExercise?.let { exercise ->
                            LogicalSetKey(
                                routineSessionId = routineSessionId,
                                routineExerciseId = exercise.id,
                                setIndex = coordinator._currentSetIndex.value,
                                setKind = if (params.isAMRAP) SetType.AMRAP else SetType.STANDARD,
                            )
                        }
                    }

                val selectedExercise = resolveSelectedExercise(params)
                val exerciseName = selectedExercise?.name

                val metrics = coordinator.collectedMetrics.snapshot()
                val summary = calculateSetSummaryMetrics(
                    metrics = metrics,
                    repCount = repCount.totalReps,
                    fallbackWeightKg = recordedWeightPerCableKg,
                    configuredWeightKgPerCable = recordedWeightPerCableKg,
                    isEchoMode = params.isEchoMode,
                    warmupRepsCount = repCount.warmupReps,
                    workingRepsCount = repCount.workingReps,
                    warmupCompleteTimeMs = coordinator.warmupCompleteTimeMs,
                    cableCountHint = selectedExercise?.summaryCableCountHint,
                    displayMultiplierHint = selectedExercise?.displayMultiplier,
                ).let { baseSummary ->
                    // Issue #229: Override volume for bodyweight exercises. Issue #1428: with the
                    // lifter's own body weight.
                    val bodyWeightKg = attributionLease?.attributedBodyWeightKg(resolvedSessionBodyWeightKg())
                        ?: resolvedSessionBodyWeightKg()
                    applyBodyweightVolume(baseSummary, currentExercise, bodyWeightKg)
                }
                val rackAdjustment = coordinator._currentRackLoadAdjustment.value

                // Issue #252 (warmup excluded) and the 1970 bug: timing comes from the values
                // read at Stop, never from coordinator fields a reset may have zeroed since.
                val timing = SessionTiming.resolve(
                    workoutStartMs = startAtStopMs,
                    warmupCompleteMs = warmupCompleteAtStopMs,
                    nowMs = wallClockMillisProvider(),
                    fallbackStartMs = firstSampleAtStopMs,
                )
                if (!timing.startKnown && repCount.totalReps == 0 && firstSampleAtStopMs == null) {
                    // No set was running at Stop: no start, no reps, no samples. There is
                    // nothing to record, and saving here is what wrote the 1970 sessions.
                    Logger.w(tag = "ActiveSessionEngine") {
                        "Manual stop with no running set (no start time, reps or samples); not saving a session"
                    }
                    applyManualStopEndState(shouldExitToIdle, nonExitState = WorkoutState.Idle)
                    return@launchPresentationContinuation
                }
                if (!timing.startKnown) {
                    Logger.w(tag = "ActiveSessionEngine") {
                        "Manual stop had no start time; saving the set with a zero duration"
                    }
                }
                // Capture the biomechanics summary before building the session:
                // biomechanicsEngine.reset() is not called on this path before this point.
                biomechanicsContext.value?.lease?.let { activeBioLease ->
                    awaitBiomechanicsJobs(activeBioLease)
                }
                val bioSummary = coordinator.biomechanicsEngine.getSetSummary()
                // Issue #1182: Echo records the achieved peak (measured column + set row),
                // with the non-null 0 sentinel when unmeasured; non-Echo is unchanged.
                // Shared rule with the exit-snapshot path: [recordedHeaviestKg].
                val recordedHeaviestKgPerCable = summary.recordedHeaviestKg(params.isEchoMode)
                val session = WorkoutSession(
                    id = legacySessionId,
                    timestamp = timing.startMs,
                    mode = params.programMode.displayName,
                    reps = params.reps,
                    weightPerCableKg = recordedWeightPerCableKg,
                    totalReps = repCount.totalReps,
                    workingReps = repCount.workingReps,
                    warmupReps = repCount.warmupReps,
                    duration = timing.durationMs,
                    isJustLift = isJustLift,
                    exerciseId = params.selectedExerciseId,
                    exerciseName = exerciseName,
                    routineSessionId = (legacyLogicalSetKey?.routineSessionId ?: ownerRunAtStop)
                        .let { ownerSessionId -> attributionLease?.attributedRoutineSessionId(ownerSessionId) ?: ownerSessionId },
                    routineName = coordinator.currentRoutineName,
                    routineId = coordinator.currentRoutineId,
                    routineModifierApplied = coordinator._loadedRoutine.value
                        ?.exercises
                        ?.getOrNull(coordinator._currentExerciseIndex.value)
                        ?.isLaunchAdjustedByRoutineModifier
                        ?: (coordinator.currentRoutineId != null || coordinator.currentRoutineSessionId != null),
                    peakForceConcentricA = summary.peakForceConcentricA,
                    peakForceConcentricB = summary.peakForceConcentricB,
                    peakForceEccentricA = summary.peakForceEccentricA,
                    peakForceEccentricB = summary.peakForceEccentricB,
                    avgForceConcentricA = summary.avgForceConcentricA,
                    avgForceConcentricB = summary.avgForceConcentricB,
                    avgForceEccentricA = summary.avgForceEccentricA,
                    avgForceEccentricB = summary.avgForceEccentricB,
                    heaviestLiftKg = recordedHeaviestKgPerCable,
                    totalVolumeKg = summary.totalVolumeKg,
                    cableCount = summary.cableCount,
                    displayMultiplier = summary.displayMultiplier,
                    externalAddedLoadKg = rackAdjustment.externalAddedLoadKg,
                    counterweightKg = rackAdjustment.counterweightKg,
                    rackItemsJson = coordinator.currentRackItemsJson,
                    estimatedCalories = summary.estimatedCalories,
                    warmupAvgWeightKg = if (params.isEchoMode) summary.warmupAvgWeightKg else null,
                    workingAvgWeightKg = if (params.isEchoMode) summary.workingAvgWeightKg else null,
                    burnoutAvgWeightKg = if (params.isEchoMode) summary.burnoutAvgWeightKg else null,
                    peakWeightKg = if (params.isEchoMode) summary.peakWeightKg else null,
                    rpe = coordinator._currentSetRpe.value,
                    // Issue #1400: 0 means no aggregate-eligible rep had a valid MCV - store no MCV.
                    avgMcvMmS = bioSummary?.avgMcvMmS?.takeIf { it > 0f },
                    avgAsymmetryPercent = bioSummary?.avgAsymmetryPercent,
                    totalVelocityLossPercent = bioSummary?.totalVelocityLossPercent,
                    dominantSide = bioSummary?.dominantSide,
                    strengthProfile = bioSummary?.strengthProfile?.name,
                    avgHeartRateBpm = polarSummaryAtStop?.avgHeartRateBpm,
                    maxHeartRateBpm = polarSummaryAtStop?.maxHeartRateBpm,
                    minHeartRateBpm = polarSummaryAtStop?.minHeartRateBpm,
                    avgRrIntervalMs = polarSummaryAtStop?.avgRrIntervalMs,
                    rmssdMs = polarSummaryAtStop?.rmssdMs,
                    hrr60Bpm = polarSummaryAtStop?.hrr60Bpm,
                    hrr300Bpm = polarSummaryAtStop?.hrr300Bpm,
                    maxTorsoPitchDeg = polarSummaryAtStop?.maxTorsoPitchDeg,
                    maxTorsoRollDeg = polarSummaryAtStop?.maxTorsoRollDeg,
                    // C4: profileId was missing from this path. FP-6: it is the owning
                    // profile, not the live one.
                    profileId = attributionProfileId,
                )
                val completedSet = if (params.selectedExerciseId != null && repCount.workingReps > 0) {
                    val setIndex = legacyLogicalSetKey?.setIndex ?: coordinator._currentSetIndex.value
                    CompletedSet(
                        id = requireNotNull(legacySetId),
                        sessionId = session.id,
                        plannedSetId = findPlannedSetId(setIndex),
                        setNumber = setIndex,
                        setType = legacyLogicalSetKey?.setKind ?: if (params.isAMRAP) SetType.AMRAP else SetType.STANDARD,
                        actualReps = repCount.workingReps,
                        // Issue #1182: Echo records achieved load (measured peak per cable),
                        // never the configured/command seed; non-Echo is unchanged.
                        actualWeightKg = if (params.isEchoMode) {
                            recordedHeaviestKgPerCable
                        } else {
                            recordedWeightPerCableKg
                        },
                        loggedRpe = coordinator._currentSetRpe.value,
                        isPr = false,
                        completedAt = currentTimeMillis(),
                        setEndReason = SetEndReason.USER_STOPPED,
                        routineExerciseId = legacyLogicalSetKey?.routineExerciseId,
                        attemptNumber = legacyContext?.savedAttemptNumber ?: legacyAttemptNumber,
                    )
                } else {
                    null
                }
                val persistedSummary = summary.copy(
                    sessionId = session.id,
                    taggedExerciseId = params.selectedExerciseId,
                    taggedExerciseName = exerciseName,
                    isAmrap = params.isAMRAP,
                )
                if (discardLegacySet) {
                    // Issue #1428: a guest set is summarised and never written anywhere, and it
                    // is not one of the routine owner's completed sets.
                    lease?.let(::resetBiomechanicsContext)
                    applyManualStopEndState(shouldExitToIdle, nonExitState = persistedSummary)
                    return@launchPresentationContinuation
                }
                // F-012: the session row and its CompletedSet land in ONE transaction, as
                // on the snapshot path, so a failure between them can no longer leave a
                // session without its set. This path never collected samples or rep
                // metrics, so those lists stay empty; the session id is freshly generated,
                // which makes commitCompletedSet's rep-table clears no-ops.
                suspend fun commitLegacy() = workoutRepository.commitCompletedSet(
                    session = session,
                    metrics = emptyList(),
                    completedSet = completedSet,
                    repMetrics = emptyList(),
                    repBiomechanics = emptyList(),
                )
                var retriedLegacyCommit = false
                if (legacyAttempt == null) commitLegacy() else {
                    try {
                        legacyAttempt.record { commitLegacy() }
                    } catch (e: Exception) {
                        e.rethrowIfCancellation()
                        val committedOnRetry = CompletableDeferred<Unit>()
                        val retry: suspend () -> Unit = {
                            try {
                                requireNotNull(legacyBarrier).register(session.id, completedSet?.id).record { commitLegacy() }
                                legacySaveRetries.update { it - session.id }
                                coordinator.withdrawWorkoutSaveFailure(session.id)
                                committedOnRetry.complete(Unit)
                            } catch (failure: Exception) {
                                failure.rethrowIfCancellation()
                                coordinator.offerWorkoutSaveFailure(session.id)
                            }
                        }
                        legacySaveRetries.update { it + (session.id to retry) }
                        coordinator.offerWorkoutSaveFailure(session.id)
                        // Resume the original post-save path exactly once, not just the
                        // transaction. Never publish its summary into a replacement run.
                        committedOnRetry.await()
                        if (coordinator.currentRoutineSessionId != ownerRunAtStop) {
                            ownerRunAtStop?.let { finishRetries.value[it]?.invoke() }
                            return@launchPresentationContinuation
                        }
                        retriedLegacyCommit = true
                    }
                }
                exportCommittedStandaloneSession(session, manualBackupEligibleAtStop && creditsLegacyRoutineOwner)
                if (stopRecordsHeartRate) {
                    polarSessionIdAtStop?.let { recordedSourceId ->
                        hrmBleManager.flushSessionTelemetry(session.id, recordedSourceId)?.join()
                    }
                }
                val completedSetId = completedSet?.id
                if (completedSet != null) {
                    Logger.d(
                        "Saved CompletedSet (manual stop): set #${completedSet.setNumber}, ${repCount.workingReps} reps" +
                            if (completedSet.plannedSetId != null) " (linked to PlannedSet)" else "",
                    )
                }
                val isRoutineSet = session.routineSessionId != null
                if (isRoutineSet && isValidCompletedSession(session)) {
                    if (creditsLegacyRoutineOwner) {
                        session.estimatedCalories?.let { cal ->
                            if (cal > 0f) coordinator.routineAccumulatedCalories += cal
                        }
                    }
                    if (creditsLegacyRoutineOwner) {
                        coordinator._completedRoutineSetKeys.update {
                            it + (coordinator._currentExerciseIndex.value to coordinator._currentSetIndex.value)
                        }
                    }
                }

                val postSaveResult = gamificationManager.processPostSaveEvents(
                    exerciseId = params.selectedExerciseId,
                    workingReps = repCount.workingReps,
                    achievedWeightKg = summary.heaviestLiftKgPerCable,
                    volumeWeightKg = recordedWeightPerCableKg,
                    programMode = params.programMode,
                    isJustLift = isJustLift,
                    isEchoMode = params.isEchoMode,
                    peakConcentricForceKg = maxOf(summary.peakForceConcentricA, summary.peakForceConcentricB),
                    peakEccentricForceKg = maxOf(summary.peakForceEccentricA, summary.peakForceEccentricB),
                    // FP-6: PRs follow the session's owning profile.
                    profileId = attributionProfileId,
                    sessionMcvMmS = session.avgMcvMmS,
                    // F-021: same session/PR timestamp as the snapshot path.
                    achievedAtMs = session.timestamp,
                )

                // Reset biomechanics engine after manual-stop — mirrors handleSetCompletion (~line 3821).
                // Safe: processPostSaveEvents() is the last consumer of bioSummary/session.avgMcvMmS;
                // nothing below this point reads bioSummary or calls getSetSummary().
                lease?.let(::resetBiomechanicsContext)

                // F-058: driven by the broken COMBINED records, not by whether a
                // celebration was shown.
                if (postSaveResult.brokenCombinedWeightOrVolumePRs.isNotEmpty() && completedSetId != null) {
                    completedSetRepository.markAsPr(completedSetId)
                    Logger.d("Marked CompletedSet $completedSetId as PR (manual stop)")
                }

                if (!isRoutineSet && creditsLegacyRoutineOwner) {
                    enqueueWorkoutHealthPush(session)
                }

                scope.launch {
                    try {
                        syncTriggerManager?.onWorkoutCompleted()
                    } catch (e: Exception) {
                        e.rethrowIfCancellation()
                        Logger.e(e) { "Failed to trigger sync after manual stop" }
                    }
                }

                if (isJustLift) {
                    // Persist before publishing Idle: JustLiftScreen reloads its defaults
                    // from the durable profile document as soon as this stop returns there.
                    saveJustLiftDefaultsFromWorkout(
                        profileId = attributionProfileId,
                        executionId = attributionExecutionId,
                    )
                    coordinator._workoutParameters.update { p ->
                        p.copy(selectedExerciseId = null)
                    }
                } else if (isSingleExerciseMode(coordinator) && creditsLegacyRoutineOwner) {
                    // Issue #1428: per-profile defaults stay with the routine owner.
                    saveSingleExerciseDefaultsFromWorkout()
                }

                applyManualStopEndState(shouldExitToIdle, nonExitState = persistedSummary)
                if (shouldExitToIdle && legacyBarrier != null) {
                    finishAfterCommits(legacyBarrier.ownerProfileId, legacyBarrier.routineSessionId, "routine-end-manual") {}
                } else if (retriedLegacyCommit) {
                    ownerRunAtStop?.let { finishRetries.value[it]?.invoke() }
                }
            }
        }

        if (lease == null) {
            completeStop()
        } else if (shouldExitToIdle) {
            beginMachineTeardown(lease, TeardownReason.END_WORKOUT)
            executionGuard.invalidate(lease, ExecutionInvalidationReason.END_WORKOUT)
            repFreshnessGate.invalidate(lease)
            completeStop()
        } else {
            beginMachineTeardown(lease, TeardownReason.MANUAL_STOP, afterReady = completeStop)
        }
    }

    fun stopAndReturnToSetReady() {
        // A held terminal final rest has no set left to stop or skip; End Workout is its exit.
        if (coordinator.finalRestDecision.value?.phase == FinalRestPhase.HELD) return
        // C1: Atomic compareAndSet prevents TOCTOU race
        if (!coordinator.stopWorkoutInProgress.compareAndSet(expect = false, update = true)) return
        releaseHeldFinalRestForStop()

        // Issue #320: When user has completed working reps in a real routine AND the set is still
        // Active, save partial reps and advance to next set instead of discarding.
        // The Active check is critical: _repCount isn't cleared until the next set starts,
        // so pressing Back during SetSummary/Resting would also match workingReps > 0 and
        // double-save the set. Only intercept when genuinely mid-set.
        // Excludes temp single-exercise routines (temp_single_*) — those should use the
        // original discard-and-retry behavior since there's no multi-set routine to advance.
        val isActiveSet = coordinator._workoutState.value is WorkoutState.Active
        val hasCompletedReps = coordinator._repCount.value.workingReps > 0
        val isRealRoutine = !isSingleExerciseMode(coordinator)
        val isNotVariableWarmup = coordinator._currentWarmupSetIndex.value < 0

        if (isActiveSet && hasCompletedReps && isRealRoutine && isNotVariableWarmup) {
            Logger.d { "stopAndReturnToSetReady: Issue #320 - workingReps=${coordinator._repCount.value.workingReps} > 0, routing through handleSetCompletion to save reps and advance" }
            // Release stop guard before delegating — handleSetCompletion owns its lease-scoped claim.
            coordinator.stopWorkoutInProgress.value = false
            executionGuard.currentLease?.let { lease ->
                handleSetCompletion(lease, SetEndReason.USER_STOPPED)
            }
            return
        }

        discardCurrentSetAndReturnToSetReady(executionGuard.currentLease)
    }

    /**
     * Issue #1391: the EXISTING discard-and-retry tail of [stopAndReturnToSetReady]
     * (the phone's "original discard-and-retry behavior" for temp_single_* and
     * zero-working-reps sets), extracted so the remote set-control seam replays
     * exactly this path for a reserved execution. [lease] is the execution whose
     * set is discarded; it is prepared again (retry) in SetReady, never started.
     */
    private fun discardCurrentSetAndReturnToSetReady(lease: ExecutionLease?) {
        coordinator.workoutJob?.cancel()
        coordinator.workoutJob = null
        coordinator.restTimerJob?.cancel()
        coordinator.restTimerJob = null
        coordinator.restDeadlineElapsedRealtimeMs = null
        coordinator.bodyweightTimerJob?.cancel()
        coordinator.bodyweightTimerJob = null
        coordinator._timedExerciseRemainingSeconds.value = null
        cancelJustLiftEggTimer()

        lease?.let(bodyweightCompletionGate::invalidate)
        lease?.let(::clearDangerZoneCountdownOverride)
        // Leave this armed after a successful Stop Set so Idle routing cannot race the
        // SetReady observer; startWorkout() releases it when the user retries the set.
        var returnedToSetReady = false
        val returnToSetReady: () -> Unit = {
            launchPresentationContinuation(lease) {
                try {
                    if (lease != null && !hasCurrentAuthority(lease, "stop_set_continuation")) {
                        return@launchPresentationContinuation
                    }
                    repCounter.reset()
                    coordinator._repCount.value = RepCount()
                    coordinator._repRanges.value = null
                    coordinator.warmupCompleteTimeMs = 0
                    resetAutoStopState()

                    val routine = coordinator._loadedRoutine.value
                    if (routine != null) {
                        if (lease != null && !hasCurrentAuthority(lease, "stop_set_navigation")) {
                            return@launchPresentationContinuation
                        }
                        // Issue #660: publish SetReady before Idle so its observer owns navigation.
                        flowDelegate?.enterSetReady(coordinator._currentExerciseIndex.value, coordinator._currentSetIndex.value)
                    }
                    if (lease != null && !hasCurrentAuthority(lease, "stop_set_idle")) {
                        return@launchPresentationContinuation
                    }
                    coordinator._workoutState.value = WorkoutState.Idle
                    returnedToSetReady = true

                    if (lease != null && executionGuard.invalidate(lease, ExecutionInvalidationReason.STOP_SET)) {
                        repFreshnessGate.invalidate(lease)
                    }

                    Logger.d { "stopAndReturnToSetReady: Reset to SetReady for exercise=${coordinator._currentExerciseIndex.value}, set=${coordinator._currentSetIndex.value}" }
                } finally {
                    if (!returnedToSetReady) {
                        if (lease == null || executionGuard.isCurrent(lease)) {
                            coordinator.stopWorkoutInProgress.value = false
                        }
                    }
                }
            }
        }
        if (lease == null) {
            returnToSetReady()
        } else {
            beginMachineTeardown(lease, TeardownReason.STOP_SET, afterReady = returnToSetReady)
        }
    }

    fun stopAndSkipCurrentExercise() {
        // A held terminal final rest has no set left to stop or skip; End Workout is its exit.
        if (coordinator.finalRestDecision.value?.phase == FinalRestPhase.HELD) return
        // C1: Atomic compareAndSet prevents TOCTOU race
        if (!coordinator.stopWorkoutInProgress.compareAndSet(expect = false, update = true)) return
        releaseHeldFinalRestForStop()
        val lease = executionGuard.currentLease
        lease?.let(bodyweightCompletionGate::invalidate)
        lease?.let(::clearDangerZoneCountdownOverride)

        val skippedExerciseIndex = coordinator._currentExerciseIndex.value
        val skippedSetIndex = coordinator._currentSetIndex.value
        val completedCycleId = coordinator.activeCycleId
        val completedCycleDayNumber = coordinator.activeCycleDayNumber

        coordinator.workoutJob?.cancel()
        coordinator.workoutJob = null
        coordinator.restTimerJob?.cancel()
        coordinator.restTimerJob = null
        coordinator.restDeadlineElapsedRealtimeMs = null
        coordinator.bodyweightTimerJob?.cancel()
        coordinator.bodyweightTimerJob = null
        coordinator._timedExerciseRemainingSeconds.value = null
        cancelJustLiftEggTimer()

        val skipExercise: () -> Unit = {
            launchPresentationContinuation(lease) {
                var completed = false
                try {
                    if (lease != null && !hasCurrentAuthority(lease, "skip_exercise_continuation")) {
                        return@launchPresentationContinuation
                    }
                    repCounter.reset()
                    coordinator._repCount.value = RepCount()
                    coordinator._repRanges.value = null
                    coordinator.warmupCompleteTimeMs = 0
                    resetAutoStopState()
                    coordinator._workoutState.value = WorkoutState.Idle

                    val routine = coordinator._loadedRoutine.value
                    if (routine != null) {
                        if (lease != null && !hasCurrentAuthority(lease, "skip_exercise_navigation")) {
                            return@launchPresentationContinuation
                        }
                        val movedToNextStep = flowDelegate?.skipCurrentExerciseAndEnterNextStep() == true
                        if (lease != null && !hasCurrentAuthority(lease, "skip_exercise_after_navigation")) {
                            return@launchPresentationContinuation
                        }
                        if (!movedToNextStep) {
                            completeRoutineRun(
                                cachedCycleId = completedCycleId,
                                cachedCycleDayNumber = completedCycleDayNumber,
                                expectedProfileId = lease?.profileId ?: routine.profileId,
                                backupTag = "skip-final-exercise",
                            )
                        }
                    }

                    coordinator.stopWorkoutInProgress.value = false
                    completed = true
                    if (lease != null && executionGuard.invalidate(lease, ExecutionInvalidationReason.SKIP_EXERCISE)) {
                        repFreshnessGate.invalidate(lease)
                    }

                    Logger.d {
                        "stopAndSkipCurrentExercise: Skipped exercise=$skippedExerciseIndex, set=$skippedSetIndex"
                    }
                } finally {
                    if (!completed && (lease == null || executionGuard.isCurrent(lease))) {
                        coordinator.stopWorkoutInProgress.value = false
                    }
                }
            }
        }
        if (lease == null) {
            skipExercise()
        } else {
            beginMachineTeardown(lease, TeardownReason.SKIP_EXERCISE, afterReady = skipExercise)
        }
    }

    // ===== Session Persistence =====

    /**
     * Look up the PlannedSet ID for the current routine exercise and set index.
     */
    private suspend fun findPlannedSetId(setIndex: Int): String? {
        val routineExercise = flowDelegate?.getCurrentExercise() ?: return null
        val plannedSets = completedSetRepository.getPlannedSets(routineExercise.id)
        return plannedSets.find { it.setNumber == setIndex }?.id
    }

    private fun isValidCompletedSession(session: WorkoutSession): Boolean = session.workingReps > 0 && session.duration > 0L

    private fun healthProviderForPlatform(): IntegrationProvider = if (getPlatform().name.startsWith("iOS")) {
        IntegrationProvider.APPLE_HEALTH
    } else {
        IntegrationProvider.GOOGLE_HEALTH
    }

    private fun enqueueWorkoutHealthPush(session: WorkoutSession) {
        val healthIntegration = healthIntegration ?: return
        val externalActivityRepository = externalActivityRepository ?: return

        if (!isValidCompletedSession(session)) {
            Logger.i(tag = "ActiveSessionEngine") {
                "HEALTH_DEBUG_PUSH: skipped invalid workout sessionId=${session.id}, " +
                    "exerciseId=${session.exerciseId ?: "NULL"}, workingReps=${session.workingReps}, durationMs=${session.duration}"
            }
            return
        }

        val profileId = session.profileId
        scope.launch {
            try {
                val provider = healthProviderForPlatform()
                val status = externalActivityRepository.getIntegrationStatus(provider, profileId).first()
                Logger.i(tag = "ActiveSessionEngine") {
                    "HEALTH_DEBUG_PUSH: provider=${provider.key}, status=${status?.status}, " +
                        "sessionId=${session.id}, exercise=${session.exerciseName ?: "NULL"}, " +
                        "weightPerCableKg=${session.weightPerCableKg}, cableCount=${session.cableCount ?: -1}, " +
                        "estimatedCalories=${session.estimatedCalories ?: -1f}"
                }
                if (status?.status != ConnectionStatus.CONNECTED) {
                    Logger.i(tag = "ActiveSessionEngine") {
                        "Health auto-push skipped: ${provider.displayName} is not connected (status=${status?.status})"
                    }
                    return@launch
                }

                val completedSets = completedSetRepository.getCompletedSets(session.id)
                val data = HealthWorkoutExportBuilder.buildStandaloneWorkout(
                    session = session,
                    completedSets = completedSets,
                )
                if (data == null) {
                    Logger.i(tag = "ActiveSessionEngine") {
                        "Health auto-push skipped: no exportable segments for sessionId=${session.id}"
                    }
                    return@launch
                }
                val cursorRepository = healthExportCursorRepository
                if (cursorRepository != null && HealthExportMarkers.isExported(cursorRepository, provider, profileId, data.externalId)) {
                    Logger.i(tag = "ActiveSessionEngine") {
                        "Health auto-push skipped: ${data.externalId} is already marked exported"
                    }
                    return@launch
                }

                healthIntegration.writeHealthWorkout(data)
                    .onSuccess {
                        if (cursorRepository != null) {
                            HealthExportMarkers.markExported(cursorRepository, provider, profileId, data.externalId)
                        }
                        Logger.i(tag = "ActiveSessionEngine") { "Auto-pushed workout to ${provider.displayName}: sessionId=${session.id}" }
                    }
                    .onFailure { e ->
                        Logger.w(tag = "ActiveSessionEngine") { "Health auto-push failed (non-fatal): ${e.message}" }
                    }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Logger.w(tag = "ActiveSessionEngine") { "Health auto-push failed (non-fatal): ${e.message}" }
            }
        }
    }

    /**
     * Issue #395: Write a single aggregate workout to the health platform
     * for a completed routine. Fire-and-forget; failure is non-fatal.
     *
     * Must be called BEFORE coordinator.routineStartTime/currentRoutineSessionId are reset.
     */
    internal fun writeRoutineHealthData() {
        val routineSessionId = coordinator.currentRoutineSessionId ?: return
        val startTime = coordinator.routineStartTime
        if (startTime <= 0L) return
        val healthIntegration = healthIntegration ?: return
        val externalActivityRepository = externalActivityRepository ?: return

        val routineName = coordinator.currentRoutineName ?: "Phoenix Routine"
        val durationMs = currentTimeMillis() - startTime
        val totalCalories = coordinator.routineAccumulatedCalories.takeIf { it > 0f }
        val profileId = userProfileRepository.activeProfile.value?.id ?: "default"
        val skippedIndices = coordinator._skippedExercises.value
        val completedSetKeys = coordinator._completedRoutineSetKeys.value.filterNot { it.first in skippedIndices }
        val completedExerciseCount = (
            (coordinator._completedExercises.value - skippedIndices) +
                completedSetKeys.map { it.first }.toSet()
            ).size

        if (completedExerciseCount <= 0 || completedSetKeys.isEmpty()) {
            Logger.i(tag = "ActiveSessionEngine") {
                "Routine health push skipped: no valid completed routine sets " +
                    "(routineSessionId=$routineSessionId, completedExercises=$completedExerciseCount, completedSets=${completedSetKeys.size})"
            }
            coordinator.routineAccumulatedCalories = 0f
            return
        }

        scope.launch {
            try {
                val provider = healthProviderForPlatform()
                val status = externalActivityRepository.getIntegrationStatus(provider, profileId).first()
                Logger.i(tag = "ActiveSessionEngine") {
                    "HEALTH_DEBUG_ROUTINE_PUSH: provider=${provider.key}, status=${status?.status}, " +
                        "routineSessionId=$routineSessionId, completedExercises=$completedExerciseCount, " +
                        "completedSets=${completedSetKeys.size}, skippedExercises=${skippedIndices.size}, calories=${totalCalories ?: -1f}"
                }
                if (status?.status != ConnectionStatus.CONNECTED) {
                    Logger.i(tag = "ActiveSessionEngine") {
                        "Routine health push skipped: ${provider.displayName} is not connected (status=${status?.status})"
                    }
                    return@launch
                }

                val sessions = workoutRepository.getSessionsForRoutineSession(
                    profileId = profileId,
                    routineSessionId = routineSessionId,
                )
                val completedSetsBySessionId = completedSetRepository
                    .getCompletedSetsForSessions(sessions.map { it.id })
                    .groupBy { it.sessionId }
                val data = HealthWorkoutExportBuilder.buildRoutineWorkout(
                    routineSessionId = routineSessionId,
                    sessions = sessions,
                    completedSetsBySessionId = completedSetsBySessionId,
                )
                if (data == null) {
                    Logger.i(tag = "ActiveSessionEngine") {
                        "Routine health push skipped: no persisted exportable segments for routineSessionId=$routineSessionId"
                    }
                    return@launch
                }
                val cursorRepository = healthExportCursorRepository
                if (cursorRepository != null && HealthExportMarkers.isExported(cursorRepository, provider, profileId, data.externalId)) {
                    Logger.i(tag = "ActiveSessionEngine") {
                        "Routine health push skipped: ${data.externalId} is already marked exported"
                    }
                    return@launch
                }

                healthIntegration.writeHealthWorkout(data)
                    .onSuccess {
                        if (cursorRepository != null) {
                            HealthExportMarkers.markExported(cursorRepository, provider, profileId, data.externalId)
                        }
                        Logger.i(tag = "ActiveSessionEngine") {
                            "Auto-pushed routine workout to ${provider.displayName}: $routineName (${durationMs / 1000}s, segments=${data.segments.size})"
                        }
                    }
                    .onFailure { e ->
                        Logger.w(tag = "ActiveSessionEngine") { "Routine health push failed (non-fatal): ${e.message}" }
                    }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Logger.w(tag = "ActiveSessionEngine") { "Routine health push failed (non-fatal): ${e.message}" }
            } finally {
                coordinator.routineAccumulatedCalories = 0f
            }
        }
    }

    // ===== Issue #1391 (packet B1): bounded remote set-control seam =====
    //
    // The manager-level `endCurrentSetAndPrepareNext` operation ends the CURRENT
    // set through the EXISTING manual-completion machinery and prepares the
    // successor WITHOUT starting it. While the operation window is open the hold
    // below suppresses handle auto-start, summary auto-advance and any queued
    // successor start, so a watch press can never leave a motorised start armed.

    private val remoteSetControlLock = Any()
    private var remoteSetControlHoldDepth = 0
    private var remoteSetControlHoldSequence = 0L
    private var remoteSetControlReservation: RemoteSetControlReservation? = null
    private val remotePersistenceSignals = atomic<Map<String, CompletableDeferred<RemotePersistenceOutcome>>>(emptyMap())
    private val remotePresentationSignals = atomic<Map<String, CompletableDeferred<Unit>>>(emptyMap())

    /** True while a remote set-control operation owns the no-autostart authority. */
    internal fun isRemoteSetControlHoldActive(): Boolean = withPlatformLock(remoteSetControlLock) {
        remoteSetControlHoldDepth > 0
    }

    private fun armRemoteSetControlHold(): RemoteSetControlHold = withPlatformLock(remoteSetControlLock) {
        remoteSetControlHoldDepth += 1
        RemoteSetControlHold(id = ++remoteSetControlHoldSequence)
    }

    private fun releaseRemoteSetControlHold(hold: RemoteSetControlHold) = withPlatformLock(remoteSetControlLock) {
        if (remoteSetControlHoldDepth > 0) {
            remoteSetControlHoldDepth -= 1
        }
    }

    internal sealed interface RemoteSetControlReserveResult {
        data class Reserved(val reservation: RemoteSetControlReservation) : RemoteSetControlReserveResult
        data object Superseded : RemoteSetControlReserveResult
        data object PhoneInputPending : RemoteSetControlReserveResult
    }

    /**
     * Reserves the current execution for the remote set-control operation:
     * atomically claims its completion (the guard's lease-scoped reservation that
     * prevents both duplicate completion and stale execution ownership) under an
     * exact [expectedExecutionIdentity] check, then arms the no-autostart hold.
     * A mismatch, a missing execution or a completion already claimed by another
     * path (e.g. an auto-complete racing the press) returns without mutating.
     */
    internal fun reserveRemoteSetControl(
        expectedExecutionIdentity: String,
        operationId: String,
    ): RemoteSetControlReserveResult {
        // A bodyweight rep-entry prompt already owns this completion: the phone must
        // decide before anything else may end the set again. The prompt outlives the
        // execution lease, so this runs before the live-lease checks and is anchored
        // to the pressed identity — a stale press cannot hijack another execution's
        // prompt (it falls through to the honest SUPERSEDED path below).
        val pendingBodyweight = bodyweightCompletionGate.pending()
        if (pendingBodyweight != null &&
            executionIdentityOf(pendingBodyweight.lease) == expectedExecutionIdentity
        ) {
            return RemoteSetControlReserveResult.PhoneInputPending
        }
        val lease = executionGuard.currentLease ?: return RemoteSetControlReserveResult.Superseded
        // One transition per invocation: only a genuinely running set may be ended.
        // (The Issue #320 Active check — rep counts survive past set end, so a press
        // during SetSummary/Resting must never complete the set a second time.)
        if (coordinator._workoutState.value !is WorkoutState.Active) {
            return RemoteSetControlReserveResult.Superseded
        }
        if (bodyweightCompletionGate.pendingFor(lease) != null) {
            // A bodyweight rep-entry prompt already owns this completion: the phone
            // must decide before anything else may end the set again.
            return RemoteSetControlReserveResult.PhoneInputPending
        }
        val requested = completionFor(lease, SetEndReason.USER_STOPPED)
        val claimed = when (val claim = executionGuard.claimCompletion(requested)) {
            is CompletionClaimResult.Claimed -> claim.completion.also { completion ->
                afterCompletionClaim(completion.lease.executionId, completion.lease.sessionId, completion.reason)
            }
            is CompletionClaimResult.AlreadyClaimed,
            CompletionClaimResult.Rejected,
            -> return RemoteSetControlReserveResult.Superseded
        }
        if (executionIdentityOf(claimed.lease) != expectedExecutionIdentity) {
            // Superseded between the caller's observation and the claim: undo the
            // reservation and mutate nothing else.
            executionGuard.releaseCompletionClaim(claimed.lease)
            return RemoteSetControlReserveResult.Superseded
        }
        val route = when {
            coordinator.bodyweightCompletionVariantOverride == null &&
                coordinator._loadedRoutine.value != null &&
                coordinator._loadedRoutine.value
                    ?.exercises
                    ?.getOrNull(coordinator._currentExerciseIndex.value)
                    ?.exercise
                    ?.isBodyweight == true &&
                !isSingleExerciseMode(coordinator) &&
                claimed.actualReps > 0
            -> RemoteCompletionRoute.SAVE_AND_ADVANCE // completes into the rep-entry prompt

            coordinator._currentWarmupSetIndex.value >= 0 -> RemoteCompletionRoute.DISCARD_AND_RETRY
            claimed.actualReps > 0 && !isSingleExerciseMode(coordinator) -> RemoteCompletionRoute.SAVE_AND_ADVANCE
            claimed.actualReps > 0 && coordinator._workoutParameters.value.isJustLift -> RemoteCompletionRoute.SAVE_AND_ADVANCE
            else -> RemoteCompletionRoute.DISCARD_AND_RETRY
        }
        val reservation = RemoteSetControlReservation(
            operationId = operationId,
            expectedExecutionIdentity = expectedExecutionIdentity,
            lease = claimed.lease,
            completion = claimed,
            route = route,
            hold = armRemoteSetControlHold(),
            routineSessionIdAtReserve = coordinator.currentRoutineSessionId,
            routineIdAtReserve = coordinator.currentRoutineId,
        )
        withPlatformLock(remoteSetControlLock) {
            remoteSetControlReservation = reservation
        }
        return RemoteSetControlReserveResult.Reserved(reservation)
    }

    /**
     * Invokes the EXISTING manual-completion path for a reserved execution. The
     * save route replays exactly the call the phone's Issue #320 save-and-advance
     * makes (`handleSetCompletion(lease, USER_STOPPED)` == this overload with the
     * identical completion and AUTO_COMPLETE teardown reason), now identity-bound
     * by the reservation's claim. The discard route replays the phone's
     * discard-and-retry tail (`stopAndReturnToSetReady`'s return-to-SetReady path).
     */
    internal fun invokeRemoteManualCompletion(reservation: RemoteSetControlReservation) {
        when (reservation.route) {
            RemoteCompletionRoute.SAVE_AND_ADVANCE -> {
                handleSetCompletion(
                    completion = reservation.completion,
                    reason = TeardownReason.AUTO_COMPLETE,
                    completionClaimed = true,
                )
            }
            RemoteCompletionRoute.DISCARD_AND_RETRY -> {
                if (!coordinator.stopWorkoutInProgress.compareAndSet(expect = false, update = true)) return
                discardCurrentSetAndReturnToSetReady(reservation.lease)
            }
            RemoteCompletionRoute.PHONE_INPUT_PENDING -> Unit
        }
    }

    /** Releases the reservation's no-autostart hold and clears the active slot. */
    internal fun releaseRemoteSetControl(reservation: RemoteSetControlReservation) {
        withPlatformLock(remoteSetControlLock) {
            if (remoteSetControlReservation === reservation) {
                remoteSetControlReservation = null
            }
        }
        releaseRemoteSetControlHold(reservation.hold)
    }

    /** True while [reservation] still owns the remote set-control slot. */
    internal fun isRemoteSetControlReservationCurrent(reservation: RemoteSetControlReservation): Boolean =
        withPlatformLock(remoteSetControlLock) {
            remoteSetControlHoldDepth > 0 && remoteSetControlReservation === reservation
        }

    /**
     * The receipt's persistence outcome, straight from the commit-path ledger.
     * NOT_REQUIRED is only ever reported for an explicit no-save decision (no
     * persistence claim was ever made for this session id).
     */
    internal fun remotePersistenceOutcome(sessionId: String): RemotePersistenceOutcome =
        when (executionGuard.persistenceClaimStatus(sessionId)) {
            PersistenceClaimStatus.PERSISTED -> RemotePersistenceOutcome.SUCCEEDED
            PersistenceClaimStatus.FAILED -> RemotePersistenceOutcome.FAILED
            PersistenceClaimStatus.IN_PROGRESS -> RemotePersistenceOutcome.PENDING
            PersistenceClaimStatus.UNCLAIMED -> RemotePersistenceOutcome.NOT_REQUIRED
        }

    /**
     * Awaits the exact commit outcome for [sessionId] (recorded by the commit
     * path itself, never by UI-state polling) within [timeoutMs]. Returns null
     * when no outcome was observed inside the window.
     */
    internal suspend fun awaitRemoteSetCommitOutcome(
        sessionId: String,
        timeoutMs: Long = REMOTE_SET_CONTROL_RESULT_WINDOW_MS,
    ): RemotePersistenceOutcome? {
        val signal = remotePersistenceSignals.value[sessionId]
            ?: registerRemotePersistenceSignal(sessionId)
        return withTimeoutOrNull(timeoutMs) { signal.await() }
    }

    /** Installs the commit-outcome signal when the persistence claim is taken. */
    internal fun registerRemotePersistenceSignal(sessionId: String): CompletableDeferred<RemotePersistenceOutcome> {
        while (true) {
            val current = remotePersistenceSignals.value
            current[sessionId]?.let { return it }
            val signal = CompletableDeferred<RemotePersistenceOutcome>()
            if (remotePersistenceSignals.compareAndSet(current, current + (sessionId to signal))) return signal
        }
    }

    private fun recordRemotePersistenceOutcome(sessionId: String, outcome: RemotePersistenceOutcome) {
        registerRemotePersistenceSignal(sessionId).complete(outcome)
    }

    /**
     * Settles when the lease's completion/presentation job has finished running.
     * The operation awaits this before its prepare step so the existing
     * completion pipeline cannot race the successor preparation. A job that
     * settled before the first awaiter is still observed.
     */
    internal fun remotePresentationSettled(sessionId: String): Deferred<Unit> {
        while (true) {
            val current = remotePresentationSignals.value
            current[sessionId]?.let { return it }
            val signal = CompletableDeferred<Unit>()
            if (remotePresentationSignals.compareAndSet(current, current + (sessionId to signal))) return signal
        }
    }

    private fun settleRemotePresentation(sessionId: String) {
        remotePresentationSettled(sessionId).let { (it as CompletableDeferred).complete(Unit) }
    }

    /** True when a bodyweight rep-entry prompt currently owns this execution's completion. */
    internal fun isRemoteBodyweightPromptPending(lease: ExecutionLease): Boolean =
        bodyweightCompletionGate.pendingFor(lease) != null

    /** Clears the per-session remote observation signals for a finished operation. */
    internal fun clearRemoteObservationSignals(sessionId: String) {
        while (true) {
            val current = remotePersistenceSignals.value
            if (remotePersistenceSignals.compareAndSet(current, current - sessionId)) break
        }
        while (true) {
            val current = remotePresentationSignals.value
            if (remotePresentationSignals.compareAndSet(current, current - sessionId)) break
        }
    }

    // ===== Set Completion (cross-cutting) =====

    /**
     * Handle automatic set completion (when rep target is reached via auto-stop).
     * Phase A: Stop BLE, save session, emit haptics, show summary.
     * Phase B: Rest timer, navigation advancement (delegated back to DWSM via startRestTimer).
     */
    internal fun handleSetCompletion(
        lease: ExecutionLease,
        endReason: SetEndReason,
    ) {
        if (!executionGuard.isCurrent(lease)) return
        if (bodyweightCompletionGate.hasClaimedCompletion(lease)) return
        handleSetCompletion(completionFor(lease, endReason), TeardownReason.AUTO_COMPLETE)
    }

    internal fun handleSetCompletion(
        completion: SetExecutionCompletion,
        reason: TeardownReason,
        completionClaimed: Boolean = false,
    ) {
        val lease = completion.lease
        if (!executionGuard.isCurrent(lease)) return
        // Lease-scoped claim prevents both duplicate completion and stale execution ownership.
        if (!completionClaimed) {
            when (executionGuard.claimCompletion(completion)) {
                is CompletionClaimResult.Claimed ->
                    afterCompletionClaim(lease.executionId, lease.sessionId, completion.reason)

                is CompletionClaimResult.AlreadyClaimed,
                CompletionClaimResult.Rejected,
                -> {
                    Logger.d("handleSetCompletion: already in progress - ignoring")
                    return
                }
            }
        } else if (executionGuard.claimedCompletion(lease) != completion) {
            Logger.d("handleSetCompletion: claimed completion changed - ignoring")
            return
        }

        // Issue #319: Log full context at entry so we can diagnose what the pipeline receives
        val repCount = coordinator._repCount.value
        val entryParams = coordinator._workoutParameters.value
        Logger.i {
            "PR_TRACK: handleSetCompletion — workingReps=${repCount.workingReps}, " +
                "warmupReps=${repCount.warmupReps}, " +
                "exerciseId=${entryParams.selectedExerciseId ?: "NULL"}, " +
                "mode=${entryParams.programMode.displayName}, " +
                "isJustLift=${entryParams.isJustLift}, isEcho=${entryParams.isEchoMode}, " +
                "sessionId=${coordinator.currentSessionId ?: "NULL"}, " +
                "weight=${entryParams.weightPerCableKg}kg"
        }

        coordinator.bodyweightTimerJob?.cancel()
        coordinator.bodyweightTimerJob = null
        coordinator._timedExerciseRemainingSeconds.value = null
        coordinator._isExerciseTimerPaused.value = false

        val teardownReason = if (coordinator._currentWarmupSetIndex.value >= 0) {
            TeardownReason.WARMUP_TRANSITION
        } else {
            reason
        }
        val currentExerciseAtCapture = coordinator._loadedRoutine.value
            ?.exercises
            ?.getOrNull(coordinator._currentExerciseIndex.value)
        val shouldPromptBodyweightAtCapture = (currentExerciseAtCapture?.exercise?.isBodyweight ?: false) &&
            coordinator.bodyweightCompletionVariantOverride == null &&
            coordinator._loadedRoutine.value != null
        val isWarmupTransition = coordinator._currentWarmupSetIndex.value >= 0 &&
            currentExerciseAtCapture != null
        val deferBiomechanicsSnapshot = !shouldPromptBodyweightAtCapture &&
            !isWarmupTransition &&
            hasActiveBiomechanicsJobs(lease)
        if (!executionGuard.isCurrent(lease)) return
        val terminalSnapshot = if (shouldPromptBodyweightAtCapture || isWarmupTransition || deferBiomechanicsSnapshot) {
            if (shouldPromptBodyweightAtCapture && !bodyweightCompletionGate.tryPublish(completion)) {
                executionGuard.releaseCompletionClaim(lease)
                return
            }
            null
        } else {
            captureExitSnapshot(completion, TerminalPath.AUTO_COMPLETE)
        }
        val terminalCommit = terminalSnapshot?.let { launchSnapshotPersistence(it) }
        val teardownReady = CompletableDeferred<Unit>()
        launchCompletionJob(lease) {
            // This is the one lease-owned completion job. It persists the exact rest
            // decision while RESET is in flight, before any successor resolution or
            // recommendation can inspect its Normal branch. An unresolved offer alone
            // owns the early Resting state.
            if (completion.routineIdentity != null) {
                val identity = completion.routineIdentity
                val restDuration = coordinator._loadedRoutine.value
                    ?.exercises
                    ?.getOrNull(identity.exerciseIndex)
                    ?.getRestForSet(identity.setIndex)
                    ?: return@launchCompletionJob
                val plan = when (val result = installInitialRestPlan(completion, restDuration)) {
                    is InitialRestPlanInstallResult.Installed -> result.plan
                    else -> null
                }
                if (plan is RestTransitionPlan.UnresolvedDropOffer) {
                    startRestTimer(completion)
                }
            }
            var resolvedSnapshot = terminalSnapshot
            var resolvedCommit = terminalCommit
            if (deferBiomechanicsSnapshot && resolvedSnapshot == null) {
                awaitBiomechanicsJobs(lease)
                if (!hasCurrentAuthority(lease, "completion_after_biomechanics")) return@launchCompletionJob
                resolvedSnapshot = captureExitSnapshot(completion, TerminalPath.AUTO_COMPLETE)
                resolvedCommit = launchSnapshotPersistence(resolvedSnapshot)
            }
            teardownReady.await()
            if (!hasCurrentAuthority(lease, "completion_resume_after_teardown")) return@launchCompletionJob
            val params = coordinator._workoutParameters.value
            val isJustLift = params.isJustLift

            Logger.d("handleSetCompletion: isJustLift=$isJustLift")

            coordinator.isCurrentWorkoutTimed = false
            coordinator.isCurrentTimedCableExercise = false
            coordinator._isCurrentExerciseBodyweight.value = false

            val currentExercise = coordinator._loadedRoutine.value?.exercises?.getOrNull(coordinator._currentExerciseIndex.value)
            val wasBodyweight = currentExercise?.exercise?.isBodyweight ?: false
            // Issue #593: gate on "any routine bodyweight set whose reps have not been
            // confirmed via the rep-entry dialog". The pre-#593 check `currentExercise.duration
            // > 0` caused every default-reps-mode routine (duration == null) to fall through
            // `handleSetCompletion` to the legacy save path with `workingReps=0`. The
            // user had no UI path to enter their actual rep count, so PR #592's
            // history-visible filter then dropped the entire routine from Analytics while
            // Home Recent Activity surfaced the misleading "0 reps · <load>" rows.
            val shouldPromptBodyweightRepEntry = wasBodyweight &&
                coordinator.bodyweightCompletionVariantOverride == null &&
                // Defensive: a non-routine path could in theory reach here without a
                // routine-loaded exercise; require a real routine exercise so we never
                // re-prompt outside the routine flow.
                coordinator._loadedRoutine.value != null
            if (shouldPromptBodyweightRepEntry) {
                Logger.d(tag = "ActiveSessionEngine") {
                    "Bodyweight set finished; prompting for reps before saving " +
                        "(exercise=${currentExercise.exercise.name}, set=${coordinator._currentSetIndex.value + 1}, " +
                        "hasDuration=${currentExercise.duration?.let { it > 0 } == true})"
                }
                showBodyweightRepEntry(currentExercise)
                executionGuard.releaseCompletionClaim(lease)
                return@launchCompletionJob
            }

            if (wasBodyweight) {
                coordinator.bodyweightSetsCompletedInRoutine++
                Logger.d(tag = "ActiveSessionEngine") { "Bodyweight set #${coordinator.bodyweightSetsCompletedInRoutine} completed (exercise=${currentExercise.exercise.name})" }
            }

            coordinator.previousExerciseWasBodyweight = wasBodyweight
            Logger.d { "Issue #222 v8: Set coordinator.previousExerciseWasBodyweight=$wasBodyweight" }

            // ===== Phase 35C: Variable Warm-up Set Fast Path =====
            // If we just completed a warm-up set, skip session save/summary/rest
            // and immediately advance to the next warm-up set or working phase.
            val warmupSetIdx = coordinator._currentWarmupSetIndex.value
            if (warmupSetIdx >= 0 && currentExercise != null) {
                val nextWarmupIdx = warmupSetIdx + 1
                if (nextWarmupIdx < currentExercise.warmupSets.size) {
                    // More warm-up sets remaining
                    Logger.d { "Phase 35C: Warm-up set ${warmupSetIdx + 1}/${currentExercise.warmupSets.size} complete, advancing to warm-up ${nextWarmupIdx + 1}" }
                    coordinator._currentWarmupSetIndex.value = nextWarmupIdx
                    if (!hasCurrentAuthority(lease, "warmup_successor_haptic")) return@launchCompletionJob
                    coordinator._hapticEvents.emit(HapticEvent.WORKOUT_END)
                    if (!hasCurrentAuthority(lease, "warmup_successor_after_haptic")) return@launchCompletionJob
                    // Reset for next warm-up set
                    repCounter.resetCountsOnly()
                    resetAutoStopState()
                    executionGuard.releaseCompletionClaim(lease)
                    coordinator.stopWorkoutInProgress.value = false
                    // Restore working parameters before startWorkout overrides them for next warmup set
                    val preWarmup = coordinator.preWarmupWorkingParameters
                    val workingWeight = preWarmup?.weightPerCableKg ?: resolveOccurrenceSetWeight(currentExercise, 0)
                    val workingReps = preWarmup?.reps ?: (currentExercise.setReps.firstOrNull() ?: 10)
                    val workingIsAmrap = preWarmup?.isAMRAP ?: currentExercise.isAmrapSet(0)
                    coordinator._workoutParameters.update { p ->
                        p.copy(
                            weightPerCableKg = workingWeight,
                            reps = workingReps,
                            isAMRAP = workingIsAmrap,
                        )
                    }
                    ifCurrent(lease, "warmup_successor_start") {
                        startWorkout(skipCountdown = true)
                    }
                    return@launchCompletionJob
                } else {
                    // All warm-up sets done — transition to working phase
                    Logger.d { "Phase 35C: All ${currentExercise.warmupSets.size} warm-up sets complete, transitioning to working sets" }
                    coordinator._currentWarmupSetIndex.value = -1
                    if (!hasCurrentAuthority(lease, "working_successor_haptic")) return@launchCompletionJob
                    coordinator._hapticEvents.emit(HapticEvent.WORKOUT_END)
                    if (!hasCurrentAuthority(lease, "working_successor_after_haptic")) return@launchCompletionJob
                    // Reset for first working set
                    repCounter.reset()
                    resetAutoStopState()
                    executionGuard.releaseCompletionClaim(lease)
                    coordinator.stopWorkoutInProgress.value = false
                    // Restore working weight/reps/isAMRAP and consume snapshot
                    val preWarmup = coordinator.preWarmupWorkingParameters
                    coordinator.preWarmupWorkingParameters = null
                    val workingWeight = preWarmup?.weightPerCableKg ?: resolveOccurrenceSetWeight(currentExercise, 0)
                    val workingReps = preWarmup?.reps ?: (currentExercise.setReps.firstOrNull() ?: 10)
                    val workingIsAmrap = preWarmup?.isAMRAP ?: currentExercise.isAmrapSet(0)
                    coordinator._workoutParameters.update { p ->
                        p.copy(
                            weightPerCableKg = workingWeight,
                            reps = workingReps,
                            isAMRAP = workingIsAmrap,
                            warmupReps = Constants.DEFAULT_WARMUP_REPS,
                        )
                    }
                    ifCurrent(lease, "working_successor_start") {
                        startWorkout(skipCountdown = true)
                    }
                    return@launchCompletionJob
                }
            }

            if (!hasCurrentAuthority(lease, "completion_workout_end_haptic")) return@launchCompletionJob
            coordinator._hapticEvents.emit(HapticEvent.WORKOUT_END)
            if (!hasCurrentAuthority(lease, "completion_after_workout_end_haptic")) return@launchCompletionJob
            val snapshot = resolvedSnapshot
                ?: captureExitSnapshot(completion, TerminalPath.AUTO_COMPLETE)
            coordinator.setRepMetrics.clear()
            val biomechanicsSummary = snapshot.presentationSummary.biomechanicsSummary
            val qualitySummary = snapshot.presentationSummary.qualitySummary

            // Reset rep quality scorer for next set
            coordinator.repQualityScorer.reset()
            coordinator._latestRepQuality.value = null

            // Reuse biomechanics summary captured above for SetSummary display (no second engine call needed)
            // biomechanicsSummary is already captured and engine hasn't been reset yet

            // Reset biomechanics engine and rep boundary timestamps for next set
            resetBiomechanicsContext(lease)
            coordinator.deferAutoStopDeadlineMs = 0L
            coordinator.repBoundaryTimestamps.value = emptyList()
            coordinator.warmupRepEventSampleMs = 0L

            val completedReps = snapshot.postSaveInput.workingReps
            val summary = snapshot.presentationSummary
            coordinator.bodyweightCompletionVariantOverride = null

            if (completion.routineIdentity != null) {
                // The installed durable Normal transition is the sole successor
                // owner. Resolve it once before publishing SetSummary so the
                // recommendation is visible during the summary window; unresolved
                // and accepted offers deliberately never inspect a successor.
                val normalPlan = when (val persistedPlan = coordinator._restTransitionPlan.value) {
                    is RestTransitionPlan.NormalAdvance -> persistedPlan
                    is RestTransitionPlan.Declined -> persistedPlan.normalAdvance
                    else -> null
                }
                val cachedNavigation = if (normalPlan != null) resolveNavigationOnce(normalPlan) else null
                if (cachedNavigation != null) {
                    updateWeightRecommendationForCompletedSet(
                        params = params,
                        currentExercise = currentExercise,
                        completedReps = completedReps,
                        qualitySummary = qualitySummary,
                        biomechanicsSummary = biomechanicsSummary,
                        resolvedNextStep = cachedNavigation.nextStep,
                        successorWasResolved = true,
                    )
                } else {
                    coordinator._weightAdjustmentRecommendation.value = null
                }
            } else {
                updateWeightRecommendationForCompletedSet(
                    params = params,
                    currentExercise = currentExercise,
                    completedReps = completedReps,
                    qualitySummary = qualitySummary,
                    biomechanicsSummary = biomechanicsSummary,
                )
            }

            // Process quality event for Form Master badge tracking
            qualitySummary?.takeIf { !snapshot.lease.discardsSet }?.let { qs ->
                gamificationManager.processSetQualityEvent(qs.averageScore, snapshot.lease.attributedProfileId)
            }
            if (!hasCurrentAuthority(lease, "completion_after_quality_processing")) return@launchCompletionJob

            Logger.d("Set summary: heaviest=${summary.heaviestLiftKgPerCable}kg, reps=$completedReps, duration=${summary.durationMs}ms")

            val summaryCountdownSeconds = settingsManager.userPreferences.value.summaryCountdownSeconds
            val skipSummary = summaryCountdownSeconds < 0
            val summaryDelayMs = if (skipSummary) 0L else summaryCountdownSeconds * 1000L

            val effectiveSkipSummary = skipSummary

            // Issue #714: persist the captured Just Lift defaults before publishing
            // completion state; the profile-wide execution gate prevents stale writes.
            if (isJustLift && resolvedSnapshot?.justLiftDefaults != null) {
                persistJustLiftDefaultsBestEffort(resolvedSnapshot)
            }

            // Rest actions can be selected while RESET is still in flight. Read the
            // final durable plan and its visible state together under the transition
            // mutex immediately before any post-Ready presentation write.
            suspend fun planOwnsResting(): Boolean = restTransitionMutex.withLock {
                val plan = coordinator._restTransitionPlan.value
                val document = activeRuntimeDocument
                coordinator._workoutState.value is WorkoutState.Resting &&
                    plan != null &&
                    plan !is RestTransitionPlan.NormalAdvance &&
                    document != null &&
                    hasRestTransitionAuthority(document, plan, lease)
            }
            // A plan-owned rest (drop-set offer) already presents this set; this job
            // publishes nothing more for it.
            if (planOwnsResting()) return@launchCompletionJob

            // Issue #869: publish nothing that follows this set (summary, rest, next set)
            // until its commit has settled. RESET is already done or in flight; this wait
            // never delays it.
            awaitSetCommitBeforeSummary(lease, resolvedCommit)
            if (!hasCurrentAuthority(lease, "completion_after_set_commit")) return@launchCompletionJob
            // Re-read after the wait: a rest action may have landed while it ran.
            val preservePlanOwnedResting = planOwnsResting()

            // Issue #1226: a real routine's terminal summary is presented and held for
            // every summary preference — Automatic must not skip it, and no scheduler may
            // auto-advance it. Scoped to the routine/single-exercise branch: Just Lift and
            // AMRAP sessions keep their existing summary behaviour. The successor source is
            // the predicate's (cached nextStep when the cache matches the current plan, else
            // the live successor query) minus its SetSummary state check — state is not
            // SetSummary yet at this pre-publish decision.
            val holdTerminalRoutineSummary = !isJustLift && !params.isAMRAP && isTerminalRoutineStep()

            Logger.d("handleSetCompletion: summaryCountdownSeconds=$summaryCountdownSeconds, skipSummary=$skipSummary, wasBodyweight=$wasBodyweight, effectiveSkipSummary=$effectiveSkipSummary, isJustLift=$isJustLift, isAMRAP=${params.isAMRAP}, holdTerminalRoutineSummary=$holdTerminalRoutineSummary")

            if ((!effectiveSkipSummary || holdTerminalRoutineSummary) && !preservePlanOwnedResting) {
                Logger.d("handleSetCompletion: Setting state to SetSummary (effectiveSkipSummary=false)")
                val summaryPublished = executionGuard.commitIfCurrent(lease) {
                    coordinator._workoutState.value = summary
                }
                if (!summaryPublished) return@launchCompletionJob
            } else {
                Logger.d("handleSetCompletion: Skipping SetSummary state (effectiveSkipSummary=true, wasBodyweight=$wasBodyweight)")
            }

            if (preservePlanOwnedResting) return@launchCompletionJob

            if (isJustLift) {
                Logger.d("Just Lift: IMMEDIATE reset for next set (while showing summary)")

                // The completion teardown is the final physical reset for this
                // flow. Re-arm only from its still-owned Ready continuation;
                // stale completion work must not affect a successor.
                if (!hasCurrentAuthority(lease, "just_lift_rearm") ||
                    executionGuard.machineTeardownState.value !is MachineTeardownState.Ready
                ) return@launchCompletionJob

                repCounter.reset()
                resetAutoStopState()
                coordinator._workoutParameters.update { p ->
                    p.copy(selectedExerciseId = null)
                }

                bleRepository.restartMonitorPolling()

                enableHandleDetection()
                bleRepository.enableJustLiftWaitingMode()

                val justLiftRestSeconds = params.justLiftRestSeconds
                Logger.d("Just Lift: Machine armed & ready. summaryCountdownSeconds=$summaryCountdownSeconds, skipSummary=$skipSummary, restSeconds=$justLiftRestSeconds")

                if (skipSummary) {
                    Logger.d("Just Lift: Summary OFF - skipping summary")
                    val resetSucceeded = resetForNewWorkoutInternal(lease, afterExpectedLeaseReset = {
                        coordinator._workoutState.value = WorkoutState.Idle
                        if (justLiftRestSeconds > 0) {
                            startJustLiftEggTimer(justLiftRestSeconds)
                        }
                        afterJustLiftResetPresentationForTest?.invoke()
                    }, skipMachineTeardown = true)
                    if (!resetSucceeded) return@launchCompletionJob
                } else if (summaryDelayMs > 0) {
                    delay(summaryDelayMs)
                    if (!hasCurrentAuthority(lease, "just_lift_summary_delay")) return@launchCompletionJob

                    if (coordinator._workoutState.value is WorkoutState.SetSummary) {
                        Logger.d("Just Lift: Summary complete, transitioning to Idle")
                        val resetSucceeded = resetForNewWorkoutInternal(lease, afterExpectedLeaseReset = {
                            coordinator._workoutState.value = WorkoutState.Idle
                            if (justLiftRestSeconds > 0) {
                                Logger.d("Just Lift: Starting egg timer ($justLiftRestSeconds s)")
                                startJustLiftEggTimer(justLiftRestSeconds)
                            }
                            // #761. Defensive: no Just Lift completion carries USER_STOPPED here today.
                            if (completion.reason != SetEndReason.USER_STOPPED) restartJustLiftAutoStartIfHandlesHeld()
                            afterJustLiftResetPresentationForTest?.invoke()
                        }, skipMachineTeardown = true)
                        if (!resetSucceeded) return@launchCompletionJob
                    } else {
                        Logger.d("Just Lift: Summary interrupted by user action (state is ${coordinator._workoutState.value})")
                    }
                } else {
                    Logger.d("Just Lift: Summary Unlimited - waiting for user action")
                }
            } else if (params.isAMRAP) {
                Logger.d("AMRAP: Auto-advancing to rest timer")

                repCounter.reset()
                resetAutoStopState()

                bleRepository.restartMonitorPolling()

                enableHandleDetection()
                bleRepository.enableJustLiftWaitingMode()

                Logger.d("AMRAP: Machine armed & ready. summaryCountdownSeconds=$summaryCountdownSeconds, skipSummary=$skipSummary")

                if (skipSummary) {
                    Logger.d("AMRAP: Summary OFF - skipping summary, proceeding to rest timer")
                    if (!isRemoteSetControlHoldActive()) startRestTimer(completion)
                } else if (summaryDelayMs > 0) {
                    delay(summaryDelayMs)
                    if (!hasCurrentAuthority(lease, "amrap_summary_delay")) return@launchCompletionJob

                    if (coordinator._workoutState.value is WorkoutState.SetSummary &&
                        !isRemoteSetControlHoldActive()
                    ) {
                        startRestTimer(completion)
                    }
                } else {
                    Logger.d("AMRAP: Summary Unlimited - waiting for user action")
                }
            } else {
                Logger.d("Routine/SingleExercise mode: skipSummary=$skipSummary, effectiveSkipSummary=$effectiveSkipSummary, wasBodyweight=$wasBodyweight, summaryCountdownSeconds=$summaryCountdownSeconds, holdTerminalRoutineSummary=$holdTerminalRoutineSummary")
                if (effectiveSkipSummary && !holdTerminalRoutineSummary) {
                    Logger.d("Routine mode: Summary skipped (effectiveSkipSummary=true, wasBodyweight=$wasBodyweight) - calling startRestTimer()")

                    repCounter.reset()
                    resetAutoStopState()

                    Logger.d("Routine mode: Parent-aligned - no polling restart/auto-start during rest")

                    if (!isRemoteSetControlHoldActive()) startRestTimer(completion)
                } else if (summaryDelayMs > 0 && !isSingleExerciseMode(coordinator) &&
                    (finalRestAddExerciseEnabled || !holdTerminalRoutineSummary)
                ) {
                    // Issue #320: Auto-advance from summary via proceedFromSummary() which handles
                    // full bookkeeping: clearing RPE, marking exercises completed, checking routine
                    // completion, and starting rest timer. Direct startRestTimer() would bypass this.
                    // Issue #1226: never armed at a real routine's terminal summary — the engine
                    // delay is one of the three auto-advance schedulers that must be inert there.
                    Logger.d("Routine mode: Auto-advancing from summary after ${summaryDelayMs}ms (Issue #320)")
                    delay(summaryDelayMs)
                    if (!hasCurrentAuthority(lease, "routine_summary_delay")) return@launchCompletionJob
                    if (coordinator._workoutState.value is WorkoutState.SetSummary) {
                        flowDelegate?.proceedFromSummary(completion)
                            ?: run {
                                // Fallback if delegate not wired (shouldn't happen in production)
                                Logger.w("Issue #320: flowDelegate null, falling back to direct startRestTimer")
                                repCounter.reset()
                                resetAutoStopState()
                                startRestTimer(completion)
                            }
                    }
                } else {
                    // Issue #1226: the terminal summary is held like a Manual one. An
                    // explicit Complete Routine tap (no-args proceedFromSummary) still routes
                    // onward; no scheduler may.
                    Logger.d("Routine mode: Summary Unlimited - waiting for user action")
                }
            }
        }
        beginMachineTeardown(lease, teardownReason) {
            teardownReady.complete(Unit)
        }
    }

    // ===== Rest Timer and Flow Control =====

    private fun computeRemainingSeconds(
        deadlineElapsedRealtimeMs: Long,
        nowElapsedRealtimeMs: Long = elapsedRealtimeProvider(),
    ): Int {
        val remainingMs = deadlineElapsedRealtimeMs - nowElapsedRealtimeMs
        if (remainingMs <= 0L) return 0
        return ((remainingMs + 999L) / 1000L).toInt()
    }

    private fun armRestDeadline(
        remainingSeconds: Int,
        nowElapsedRealtimeMs: Long = elapsedRealtimeProvider(),
    ) {
        coordinator.restDeadlineElapsedRealtimeMs = saturatingAddMilliseconds(
            baseMs = nowElapsedRealtimeMs,
            durationMs = remainingSeconds.coerceAtLeast(0).toLong() * 1_000L,
        )
    }

    private fun currentRestRemainingSeconds(): Int {
        val deadline = coordinator.restDeadlineElapsedRealtimeMs ?: return coordinator._restSecondsRemaining.value.coerceAtLeast(0)
        return computeRemainingSeconds(deadline)
    }

    private fun deadlineEpochMs(nowEpochMs: Long, durationSeconds: Int): Long = saturatingAddMilliseconds(
        baseMs = nowEpochMs,
        durationMs = durationSeconds.coerceAtLeast(0).toLong() * 1_000L,
    )

    private fun saturatingAddMilliseconds(baseMs: Long, durationMs: Long): Long = if (durationMs > 0L && baseMs > Long.MAX_VALUE - durationMs) Long.MAX_VALUE else baseMs + durationMs

    private fun saturatingAddSeconds(baseSeconds: Int, deltaSeconds: Int): Int = (baseSeconds.toLong() + deltaSeconds.toLong()).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

    private fun armJustLiftRestDeadline(
        remainingSeconds: Int,
        nowElapsedRealtimeMs: Long = elapsedRealtimeProvider(),
    ) {
        coordinator.justLiftRestDeadlineElapsedRealtimeMs =
            nowElapsedRealtimeMs + (remainingSeconds.coerceAtLeast(0).toLong() * 1000L)
    }

    private fun currentJustLiftRestRemainingSeconds(): Int {
        val deadline = coordinator.justLiftRestDeadlineElapsedRealtimeMs
            ?: return coordinator._justLiftRestCountdown.value?.coerceAtLeast(0) ?: 0
        return computeRemainingSeconds(deadline)
    }

    private fun updateWeightRecommendationForCompletedSet(
        params: WorkoutParameters,
        currentExercise: RoutineExercise?,
        completedReps: Int,
        qualitySummary: SetQualitySummary?,
        biomechanicsSummary: BiomechanicsSetSummary?,
        resolvedNextStep: Pair<Int, Int>? = null,
        successorWasResolved: Boolean = false,
    ) {
        val prefs = settingsManager.userPreferences.value
        if (!prefs.weightSuggestionsEnabled) {
            coordinator._weightAdjustmentRecommendation.value = null
            return
        }

        val routine = coordinator._loadedRoutine.value
        // Issue #1428: in a partner workout the next set is usually someone else's, so a
        // suggestion drawn from this set would be shown to the wrong lifter.
        if (routine == null || params.isJustLift || coordinator.partnerPolicy != null) {
            coordinator._weightAdjustmentRecommendation.value = null
            return
        }

        val currentExerciseIndex = coordinator._currentExerciseIndex.value
        val currentSetIndex = coordinator._currentSetIndex.value
        val nextStep = if (successorWasResolved) {
            resolvedNextStep
        } else {
            flowDelegate?.getNextStep(routine, currentExerciseIndex, currentSetIndex)
        }
        if (nextStep == null) {
            coordinator._weightAdjustmentRecommendation.value = null
            return
        }

        val targetExercise = routine.exercises.getOrNull(nextStep.first)
        val currentExerciseId = currentExercise?.exercise?.id ?: params.selectedExerciseId
        val targetExerciseId = targetExercise?.exercise?.id
        val isSameExercise = currentExerciseId != null && currentExerciseId == targetExerciseId
        val targetExerciseIsBodyweight = targetExercise?.exercise?.isBodyweight == true
        val completedSetHasTarget = params.reps > 0 && !params.isAMRAP
        val targetWeightKgPerCable = targetExercise
            ?.setWeightsPerCableKg
            ?.getOrNull(nextStep.second)
            ?: targetExercise?.weightPerCableKg
            ?: params.weightPerCableKg

        val input = WeightAdjustmentInput(
            exerciseId = currentExerciseId,
            exerciseName = targetExercise?.exercise?.name ?: currentExercise?.exercise?.name,
            targetExerciseId = targetExerciseId,
            targetSetIndex = nextStep.second,
            targetReps = params.reps,
            actualReps = completedReps,
            currentWeightKgPerCable = targetWeightKgPerCable,
            weightIncrementKg = prefs.effectiveWeightIncrementKg,
            qualitySummary = qualitySummary,
            biomechanicsSummary = biomechanicsSummary,
            isBodyweight = currentExercise?.exercise?.isBodyweight == true,
            hasNextSetTarget = isSameExercise &&
                !targetExerciseIsBodyweight &&
                completedSetHasTarget,
        )

        coordinator._weightAdjustmentRecommendation.value = recommendWeightAdjustmentUseCase(input)
    }

    /**
     * Start the rest timer between sets.
     */
    internal fun startRestTimer() {
        startRestTimerFor(executionGuard.currentLease)
    }

    internal fun startRestTimer(lease: ExecutionLease) {
        startRestTimerFor(lease)
    }

    internal fun startRestTimer(completion: SetExecutionCompletion) {
        startRestTimerFor(completion.lease, completion)
    }

    private fun startRestTimerFor(
        lease: ExecutionLease?,
        completion: SetExecutionCompletion? = null,
    ) {
        if (!hasExpectedAuthority(lease, "rest_timer_start")) return
        val timerJob = scope.launch(start = CoroutineStart.LAZY) {
            if (!hasExpectedAuthority(lease, "rest_timer_launch")) return@launch
            val timerJob = coroutineContext[Job] ?: return@launch
            val routine = coordinator._loadedRoutine.value
            val currentExercise = routine?.exercises?.getOrNull(coordinator._currentExerciseIndex.value)
            val exerciseId = currentExercise?.exercise?.id ?: coordinator._workoutParameters.value.selectedExerciseId

            val completedSetIndex = coordinator._currentSetIndex.value

            // Capture a normal transition from immutable completion coordinates before any
            // navigation lookup. The later durable runtime installation owns publication.
            val restDuration = currentExercise?.getRestForSet(completedSetIndex) ?: 90
            val installResult = completion?.routineIdentity?.let {
                installInitialRestPlan(completion, restDuration)
            }
            val installedPlan = (installResult as? InitialRestPlanInstallResult.Installed)?.plan
            if (completion?.routineIdentity != null && installResult !is InitialRestPlanInstallResult.Installed) {
                return@launch
            }
            val persistedTimerClaim = if (installedPlan != null) {
                claimPersistedRestTimer(completion, installedPlan, restDuration, timerJob)
                    ?: return@launch
            } else {
                null
            }
            persistedTimerClaim?.previousJob
                ?.takeIf { previous -> previous !== timerJob }
                ?.cancel()
            if (persistedTimerClaim != null) {
                afterPersistedRestTimerClaimForTest?.invoke()
            }
            val resolvedTransition = when (installedPlan) {
                is RestTransitionPlan.NormalAdvance -> installedPlan
                is RestTransitionPlan.Declined -> installedPlan.normalAdvance
                else -> null
            }
            val deferredTransition = installedPlan != null && resolvedTransition == null
            val cachedNavigation = if (resolvedTransition != null) resolveNavigationOnce(resolvedTransition) else null
            val nextStep = when {
                cachedNavigation != null -> cachedNavigation.nextStep

                installedPlan == null && routine != null ->
                    flowDelegate?.getNextStep(routine, coordinator._currentExerciseIndex.value, coordinator._currentSetIndex.value)

                else -> null
            }
            val nextExerciseFromStep = if (nextStep != null && routine != null) {
                routine.exercises.getOrNull(nextStep.first)
            } else {
                null
            }
            val nextSetIdxFromStep = nextStep?.second

            // Publish the upcoming entry's defaults before the rest UI is rendered. The
            // current exercise index intentionally remains on the completed entry during rest.
            if (nextStep != null && nextExerciseFromStep != null && !nextExerciseFromStep.exercise.isBodyweight) {
                flowDelegate?.seedRackSelectionForExercise(nextStep.first)
            }

            // Issue #354: Always use the exercise's configured rest time, even within supersets.
            // Previously, supersets used a hardcoded short rest time, but users should configure
            // rest per exercise instead.
            val autoplay = effectiveAutoplay()
            val isSingleExercise = isSingleExerciseMode(coordinator)

            Logger.d("startRestTimer: restDuration=$restDuration, autoplay=$autoplay, isSingleExercise=$isSingleExercise, summaryCountdownSeconds=${settingsManager.userPreferences.value.summaryCountdownSeconds}")

            val heldFinal = activeRuntimeDocument?.let { it.restTransitionPlan == installedPlan && it.heldPhase() != null } == true
            if (restDuration == 0 && !deferredTransition && !heldFinal) {
                val canAutomaticallyDispatchPersistedPlan =
                    installedPlan is RestTransitionPlan.NormalAdvance || autoplay
                if (installedPlan != null && canAutomaticallyDispatchPersistedPlan) {
                    beforePersistedRestTimerActionForTest?.invoke()
                    if (dispatchPersistedRestTimerAction(
                            timerJob = timerJob,
                            installedPlan = installedPlan,
                            requiresExpiredDeadline = true,
                        )
                    ) {
                        return@launch
                    }
                }
                if (installedPlan == null) {
                    Logger.d { "Rest duration is 0 - skipping rest timer, advancing immediately (no BLE stop - already sent at set end)" }
                    if (!hasExpectedAuthority(lease, "zero_rest_successor")) return@launch
                    if (isSingleExerciseMode(coordinator)) {
                        advanceToNextSetInSingleExercise(lease)
                    } else {
                        startNextSetOrExerciseFor(lease)
                    }
                    return@launch
                }
            }

            // A manual routine progression still installs the immutable transition,
            // but a resolved normal plan must be durably consumed before publishing a
            // rest screen. Declined and deferred offers deliberately remain in rest.
            if (restDuration != 0 && !autoplay && installedPlan is RestTransitionPlan.NormalAdvance && !heldFinal) {
                beforePersistedRestTimerActionForTest?.invoke()
                if (dispatchPersistedRestTimerAction(
                        timerJob = timerJob,
                        installedPlan = installedPlan,
                        requiresExpiredDeadline = false,
                    )
                ) {
                    return@launch
                }
            }

            // Show superset label during rest for user context (e.g., "Superset A")
            val supersetLabel = if (flowDelegate?.isInSuperset() == true) {
                val supersetIds = routine?.supersets?.map { it.id } ?: emptyList()
                val groupIndex = supersetIds.indexOf(currentExercise?.supersetId)
                if (groupIndex >= 0) "Superset ${('A' + groupIndex)}" else "Superset"
            } else {
                null
            }

            val isLastSetOfCurrentExercise = coordinator._currentSetIndex.value >= (currentExercise?.setReps?.size ?: 1) - 1
            val isLastExerciseOverall = when {
                cachedNavigation != null -> cachedNavigation.nextStep == null
                deferredTransition -> false
                else -> flowDelegate?.calculateIsLastExercise(isSingleExercise, currentExercise, routine) ?: false
            }
            val isTransitioningToNextExercise = isLastSetOfCurrentExercise && !isLastExerciseOverall && !isSingleExercise

            val nextExercise = nextExerciseFromStep

            val exerciseForNextSet = nextExerciseFromStep ?: currentExercise
            val nextExerciseIndex = if (nextExerciseFromStep != null) nextStep?.first else coordinator._currentExerciseIndex.value
            val nextExerciseIsBodyweight = exerciseForNextSet?.exercise?.isBodyweight ?: false

            if (persistedTimerClaim == null && !deferredTransition && exerciseForNextSet != null && !nextExerciseIsBodyweight) {
                val nextSetIdx = nextSetIdxFromStep ?: (completedSetIndex + 1)

                val hasNextSet = nextSetIdx < exerciseForNextSet.setReps.size
                if (hasNextSet) {
                    val nextSetReps = exerciseForNextSet.setReps.getOrNull(nextSetIdx)
                    val nextSetWeight = resolveOccurrenceSetWeight(exerciseForNextSet, nextSetIdx)
                    val isNextSetLastSet = nextSetIdx >= exerciseForNextSet.setReps.size - 1
                    val nextIsAMRAP = nextSetReps == null || (exerciseForNextSet.isAMRAP && isNextSetLastSet)

                    coordinator._workoutParameters.value = coordinator._workoutParameters.value.copy(
                        weightPerCableKg = nextSetWeight,
                        reps = nextSetReps ?: 0,
                        programMode = exerciseForNextSet.programMode,
                        echoLevel = exerciseForNextSet.getEchoLevelForSet(nextSetIdx),
                        eccentricLoad = exerciseForNextSet.eccentricLoad,
                        progressionRegressionKg = exerciseForNextSet.progressionKg,
                        selectedExerciseId = exerciseForNextSet.exercise.id,
                        isAMRAP = nextIsAMRAP,
                        stallDetectionEnabled = exerciseForNextSet.stallDetectionEnabled,
                        warmupReps = if (nextExerciseIsBodyweight) 0 else Constants.DEFAULT_WARMUP_REPS,
                        stopAtTop = exerciseForNextSet.stopAtTop,
                        repCountTiming = exerciseForNextSet.repCountTiming,
                        // Issue #1392: the next set's power-loss target, never the finished set's.
                        powerLoss = powerLossExecutionConfigFor(exerciseForNextSet),
                    )
                    coordinator.updatePowerLossSettings(
                        powerLossRuntimeSettingsForRoutineSet(exerciseForNextSet, coordinator._workoutParameters.value),
                    )
                    Logger.d { "startRestTimer: Issue #203 - Updated params for next set: ${exerciseForNextSet.exercise.name}, setIdx=$nextSetIdx, isAMRAP=$nextIsAMRAP, nextSetReps=$nextSetReps" }
                }
            } else if (nextExerciseIsBodyweight) {
                Logger.d { "startRestTimer: Issue #222 - Skipping params update for bodyweight exercise: ${nextExerciseFromStep?.exercise?.name}" }
            }

            val displaySetIndex = nextSetIdxFromStep ?: (coordinator._currentSetIndex.value + 1)
            val displayTotalSets = nextExerciseFromStep?.setReps?.size ?: currentExercise?.setReps?.size ?: 0
            val initialNextName = when {
                cachedNavigation != null -> nextExerciseFromStep?.exercise?.displayName.orEmpty()

                deferredTransition -> ""

                else ->
                    flowDelegate?.calculateNextExerciseName(isSingleExercise, currentExercise, routine) ?: ""
            }

            // Issue #297, #228: Initialize rest timer control state
            val persistedInitialPresentation = if (persistedTimerClaim != null) {
                publishCurrentPlanOwnedRestPresentation(
                    timerJob = timerJob,
                    initializeDeadline = true,
                )
                    ?: return@launch
            } else {
                null
            }
            val initialRestDuration = persistedInitialPresentation?.originalDurationSeconds ?: restDuration
            val initialRemainingSeconds = persistedInitialPresentation?.remainingSeconds ?: restDuration
            if (persistedInitialPresentation == null) {
                coordinator._restOriginalDuration.value = initialRestDuration
                coordinator._restSecondsRemaining.value = initialRemainingSeconds
                coordinator._isRestPaused.value = false
                armRestDeadline(restDuration)
            }

            // Determine if this is a superset transition for UI display purposes.
            // This indicates we're moving between exercises in a superset group.
            val isSupersetTransition = (flowDelegate?.isInSuperset() == true) &&
                isTransitioningToNextExercise &&
                nextExercise?.supersetId == currentExercise?.supersetId

            // Emit Resting immediately so the UI timer starts without waiting on repository lookups.
            if (persistedInitialPresentation == null) {
                if (hasExpectedAuthority(lease, "rest_timer_initial_state")) {
                    coordinator._workoutState.value = WorkoutState.Resting(
                        restSecondsRemaining = initialRemainingSeconds,
                        nextExerciseName = initialNextName,
                        isLastExercise = isLastExerciseOverall,
                        currentSet = displaySetIndex,
                        totalSets = displayTotalSets,
                        isSupersetTransition = isSupersetTransition,
                        supersetLabel = supersetLabel,
                        nextExerciseIndex = nextExerciseIndex,
                    )
                } else {
                    return@launch
                }
            }

            if (exerciseId != null) {
                launch {
                    try {
                        val lastWeight = getLastWeightForExercise(exerciseId)
                        if (hasExpectedAuthority(lease, "rest_timer_weight_lookup")) {
                            coordinator._workoutParameters.value = coordinator._workoutParameters.value.copy(
                                lastUsedWeightKg = lastWeight,
                            )
                        }
                    } catch (e: Exception) {
                        e.rethrowIfCancellation()
                        Logger.w(e) { "Failed to load last weight for exercise $exerciseId during rest" }
                    }
                }
            }

            var lastRenderedSecond = initialRemainingSeconds + 1
            var lastTickedSecond = -1
            var restEndingEmitted = false

            try {
                // Issue #339: Deadline-based loop so timers catch up after background suspension.
                while (isActive) {
                    if (!hasExpectedAuthority(lease, "rest_timer_tick")) return@launch
                    val planOwnedPresentation = if (installedPlan != null) {
                        val captured = captureCurrentPlanOwnedRestPresentation(timerJob)
                        if (captured == null) {
                            afterPersistedRestTimerProfileAuthorityFailureForTest?.invoke()
                            if (retainPlanOwnedRestTimerForTransientProfile(timerJob)) {
                                delay(100L)
                                continue
                            }
                            return@launch
                        }
                        captured
                    } else {
                        null
                    }
                    val remainingSeconds = planOwnedPresentation?.remainingSeconds ?: currentRestRemainingSeconds()
                    if (planOwnedPresentation != null) {
                        beforePersistedRestTimerTickPublishForTest?.invoke()
                        if (!publishCapturedPlanOwnedRestPresentation(timerJob, planOwnedPresentation)) {
                            continue
                        }
                    } else if (remainingSeconds != coordinator._restSecondsRemaining.value) {
                        coordinator._restSecondsRemaining.value = remainingSeconds
                    }

                    // The rest-ending warning has its own cue; avoid overlapping it with per-second ticks.
                    if (!coordinator._isRestPaused.value &&
                        remainingSeconds in (ExerciseCountdownCuePolicy.REST_ENDING_CUE_REMAINING_SECONDS + 1)..10 &&
                        remainingSeconds != lastTickedSecond
                    ) {
                        lastTickedSecond = remainingSeconds
                        val prefs = settingsManager.userPreferences.value
                        if (prefs.beepsEnabled && prefs.countdownBeepsEnabled) {
                            coordinator._hapticEvents.emit(HapticEvent.COUNTDOWN_TICK(remainingSeconds))
                            if (!hasExpectedAuthority(lease, "rest_timer_after_countdown_haptic")) return@launch
                        }
                    }

                    if (remainingSeconds > ExerciseCountdownCuePolicy.REST_ENDING_CUE_REMAINING_SECONDS) {
                        restEndingEmitted = false
                    }

                    val prefs = settingsManager.userPreferences.value
                    if (ExerciseCountdownCuePolicy.shouldEmitRestEndingCue(
                            remainingSeconds = remainingSeconds,
                            isPaused = coordinator._isRestPaused.value,
                            restEndingEmitted = restEndingEmitted,
                            beepsEnabled = prefs.beepsEnabled,
                            countdownBeepsEnabled = prefs.countdownBeepsEnabled,
                        )
                    ) {
                        restEndingEmitted = true
                        coordinator._hapticEvents.emit(HapticEvent.REST_ENDING)
                        if (!hasExpectedAuthority(lease, "rest_timer_after_ending_haptic")) return@launch
                    }

                    if (planOwnedPresentation != null) {
                        lastRenderedSecond = remainingSeconds
                    } else if (remainingSeconds != lastRenderedSecond) {
                        lastRenderedSecond = remainingSeconds
                        val nextName = when {
                            cachedNavigation != null -> nextExerciseFromStep?.exercise?.displayName.orEmpty()

                            deferredTransition -> ""

                            else ->
                                flowDelegate?.calculateNextExerciseName(isSingleExercise, currentExercise, routine) ?: ""
                        }

                        coordinator._workoutState.value = WorkoutState.Resting(
                            restSecondsRemaining = remainingSeconds,
                            nextExerciseName = nextName,
                            isLastExercise = isLastExerciseOverall,
                            currentSet = displaySetIndex,
                            totalSets = displayTotalSets,
                            isSupersetTransition = isSupersetTransition,
                            supersetLabel = supersetLabel,
                            nextExerciseIndex = nextExerciseIndex,
                        )
                    }

                    val currentPlan = coordinator._restTransitionPlan.value
                    if (heldFinal && remainingSeconds <= 0) {
                        coordinator._restSecondsRemaining.first { it > 0 }
                        continue
                    }
                    val blocksAutomaticAdvance = heldFinal || currentPlan is RestTransitionPlan.UnresolvedDropOffer
                    if (remainingSeconds <= 0 && autoplay && !coordinator._isRestPaused.value && !blocksAutomaticAdvance) {
                        if (installedPlan != null) {
                            beforePersistedRestTimerActionForTest?.invoke()
                            if (dispatchPersistedRestTimerAction(
                                    timerJob = timerJob,
                                    installedPlan = installedPlan,
                                    requiresExpiredDeadline = true,
                                )
                            ) {
                                return@launch
                            }
                        } else {
                            break
                        }
                    }

                    delay(100)
                }
            } finally {
                if (installedPlan != null) {
                    withContext(NonCancellable) {
                        restTransitionMutex.withLock {
                            if (persistedRestTimerOwner?.job === timerJob) {
                                persistedRestTimerOwner = null
                                if (coordinator.restTimerJob === timerJob) {
                                    coordinator._isRestPaused.value = false
                                    coordinator.restDeadlineElapsedRealtimeMs = null
                                }
                            }
                        }
                    }
                } else if (coordinator.restTimerJob === timerJob) {
                    coordinator._isRestPaused.value = false
                    coordinator.restDeadlineElapsedRealtimeMs = null
                }
            }

            if (autoplay) {
                Logger.d(tag = "ActiveSessionEngine") { "autoplay rest complete: advancing to next set (no BLE stop - already sent at set end)" }
                if (!hasExpectedAuthority(lease, "rest_timer_successor")) return@launch
                if (isSingleExercise) {
                    advanceToNextSetInSingleExercise(lease)
                } else {
                    startNextSetOrExerciseFor(lease)
                }
            }
        }
        if (completion?.routineIdentity == null) {
            coordinator.restTimerJob?.cancel()
            coordinator.restTimerJob = timerJob
        }
        timerJob.start()
    }

    private suspend fun dispatchPersistedRestTimerAction(
        timerJob: Job,
        installedPlan: RestTransitionPlan,
        requiresExpiredDeadline: Boolean,
    ): Boolean {
        val authorized = authorizePersistedRestTimerAction(
            timerJob = timerJob,
            installedPlan = installedPlan,
            requiresExpiredDeadline = requiresExpiredDeadline,
        ) ?: return false
        afterPersistedRestTimerActionAuthorizationForTest?.invoke()
        return applyRestTransitionAwait(authorized.command, authorized.authority).normalTransitionConsumed
    }

    private suspend fun authorizePersistedRestTimerAction(
        timerJob: Job,
        installedPlan: RestTransitionPlan,
        requiresExpiredDeadline: Boolean,
    ): AuthorizedPersistedRestTimerAction? = restTransitionMutex.withLock {
        val owner = persistedRestTimerOwner?.takeIf { it.job === timerJob } ?: return@withLock null
        if (owner.transitionId != installedPlan.transitionId ||
            owner.sourceExecutionId != installedPlan.sourceExecutionId
        ) {
            return@withLock null
        }
        val lease = executionGuard.currentLease ?: return@withLock null
        val document = activeRuntimeDocument ?: return@withLock null
        val plan = coordinator._restTransitionPlan.value ?: return@withLock null
        if (plan.transitionId != owner.transitionId ||
            plan.sourceExecutionId != owner.sourceExecutionId ||
            (
                plan !is RestTransitionPlan.NormalAdvance &&
                    plan !is RestTransitionPlan.Declined &&
                    plan !is RestTransitionPlan.AcceptedRetry
                ) ||
            !hasRestTransitionAuthority(document, plan, lease)
        ) {
            return@withLock null
        }
        if (requiresExpiredDeadline &&
            (document.isRestPaused || RestDeadlineCalculator.remainingSeconds(document, wallClockMillisProvider()) > 0)
        ) {
            return@withLock null
        }
        val authority = PersistedRestTimerActionAuthority(
            timerJob = timerJob,
            transitionId = owner.transitionId,
            sourceExecutionId = owner.sourceExecutionId,
            plan = plan,
            documentVersion = activeRuntimeDocumentVersion,
            deadlineEpochMs = document.restDeadlineEpochMs,
            isPaused = document.isRestPaused,
            requiresExpiredDeadline = requiresExpiredDeadline,
        )
        AuthorizedPersistedRestTimerAction(
            command = RestTransitionCommand.SkipRest(plan.actionIdentity()),
            authority = authority,
        )
    }

    private suspend fun claimPersistedRestTimer(
        completion: SetExecutionCompletion,
        plan: RestTransitionPlan,
        restDurationSeconds: Int,
        timerJob: Job,
    ): PersistedRestTimerClaim? = restTransitionMutex.withLock {
        if (!hasCompletionRestAuthority(completion)) return@withLock null
        val document = activeRuntimeDocument ?: return@withLock null
        if (!hasRestTransitionAuthority(document, plan, completion.lease)) return@withLock null

        val owner = persistedRestTimerOwner
        if (owner?.transitionId == plan.transitionId &&
            owner.sourceExecutionId == plan.sourceExecutionId &&
            owner.job.isActive
        ) {
            return@withLock null
        }
        if (document.isRestPaused) return@withLock null

        val terminal = finalRestAddExerciseEnabled &&
            (plan is RestTransitionPlan.NormalAdvance || plan is RestTransitionPlan.Declined) &&
            isTerminalRoutineStep()
        val persistedDocument = if (document.restDeadlineEpochMs == null || (terminal && document.heldPhase() == null)) {
            val timerDocument = document.copy(
                extension = if (terminal && document.heldPhase() == null) WorkoutExtensionSnapshot(
                    generation = (document.extension?.generation ?: 0L) + 1,
                    phase = WorkoutExtensionPhase.HELD,
                    rows = document.extension?.rows.orEmpty(),
                ) else document.extension,
                restDeadlineEpochMs = deadlineEpochMs(wallClockMillisProvider(), restDurationSeconds),
                pausedRestRemainingSeconds = null,
                isRestPaused = false,
            )
            if (!replaceRuntimeDocument(timerDocument) && runtimeDocumentCommitStatus(timerDocument, document) != RuntimeDocumentCommitStatus.COMMITTED) {
                coordinator._userFeedbackEvents.tryEmit("Unable to save rest. Please try again.")
                return@withLock null
            }
            if (!hasCompletionRestAuthority(completion) ||
                coordinator._restTransitionPlan.value != plan
            ) {
                return@withLock null
            }
            setActiveRuntimeDocument(timerDocument)
            timerDocument
        } else {
            document
        }
        if (persistedDocument.restDeadlineEpochMs == null) return@withLock null
        val previousJob = coordinator.restTimerJob
        coordinator.restTimerJob = timerJob
        persistedRestTimerOwner = PersistedRestTimerOwner(
            transitionId = plan.transitionId,
            sourceExecutionId = plan.sourceExecutionId,
            job = timerJob,
        )
        PersistedRestTimerClaim(
            previousJob = previousJob,
        )
    }

    private suspend fun publishCurrentPlanOwnedRestPresentation(
        timerJob: Job,
        initializeDeadline: Boolean,
    ): PlanOwnedRestPresentation? = restTransitionMutex.withLock {
        val presentation = capturePlanOwnedRestPresentationLocked(timerJob) ?: return@withLock null
        if (!publishPlanOwnedRestPresentationLocked(timerJob, presentation, initializeDeadline)) return@withLock null
        presentation
    }

    private suspend fun captureCurrentPlanOwnedRestPresentation(timerJob: Job): PlanOwnedRestPresentation? = restTransitionMutex.withLock {
        capturePlanOwnedRestPresentationLocked(timerJob)
    }

    private suspend fun retainPlanOwnedRestTimerForTransientProfile(timerJob: Job): Boolean = restTransitionMutex.withLock {
        val owner = persistedRestTimerOwner?.takeIf { it.job === timerJob } ?: return@withLock false
        val lease = executionGuard.currentLease ?: return@withLock false
        val document = activeRuntimeDocument ?: return@withLock false
        val plan = coordinator._restTransitionPlan.value ?: return@withLock false
        val profileMayStillMatch = when (val profileContext = userProfileRepository.activeProfileContext.value) {
            is ActiveProfileContext.Switching -> true
            is ActiveProfileContext.Ready -> profileContext.profile.id == document.profileId
        }
        profileMayStillMatch &&
            owner.transitionId == plan.transitionId &&
            owner.sourceExecutionId == plan.sourceExecutionId &&
            hasRestTransitionAuthorityIgnoringReadyProfile(document, plan, lease)
    }

    private suspend fun publishCapturedPlanOwnedRestPresentation(
        timerJob: Job,
        presentation: PlanOwnedRestPresentation,
    ): Boolean = restTransitionMutex.withLock {
        publishPlanOwnedRestPresentationLocked(timerJob, presentation, initializeDeadline = false)
    }

    private fun capturePlanOwnedRestPresentationLocked(timerJob: Job): PlanOwnedRestPresentation? {
        val owner = persistedRestTimerOwner?.takeIf { it.job === timerJob } ?: return null
        val lease = executionGuard.currentLease ?: return null
        val document = activeRuntimeDocument ?: return null
        val plan = coordinator._restTransitionPlan.value ?: return null
        if (owner.transitionId != plan.transitionId ||
            owner.sourceExecutionId != plan.sourceExecutionId ||
            !hasRestTransitionAuthority(document, plan, lease)
        ) {
            return null
        }
        val routine = coordinator._loadedRoutine.value ?: return null
        val currentExercise = routine.exercises.getOrNull(document.sourceExerciseIndex) ?: return null
        val normalPlan = when (plan) {
            is RestTransitionPlan.NormalAdvance -> plan
            is RestTransitionPlan.Declined -> plan.normalAdvance
            else -> null
        }
        val navigation = normalPlan?.let { normal ->
            cachedTransitionNavigation?.takeIf {
                it.transitionId == normal.transitionId && it.sourceExecutionId == normal.sourceExecutionId
            }
        }
        val nextStep = navigation?.nextStep
        val nextExercise = nextStep?.let { routine.exercises.getOrNull(it.first) }
        val nextSetIndex = nextStep?.second
        val displaySetIndex = nextSetIndex ?: (document.sourceSetIndex + 1)
        val displayTotalSets = nextExercise?.setReps?.size ?: currentExercise.setReps.size
        val isLastExercise = normalPlan != null && navigation != null && nextStep == null
        val isLastSetOfCurrentExercise = document.sourceSetIndex >= currentExercise.setReps.size - 1
        val isTransitioningToNextExercise = nextStep != null &&
            nextStep.first != document.sourceExerciseIndex &&
            isLastSetOfCurrentExercise &&
            !isLastExercise
        val supersetId = currentExercise.supersetId
        val supersetLabel = supersetId?.let { id ->
            val groupIndex = routine.supersets.indexOfFirst { it.id == id }
            if (groupIndex >= 0) "Superset ${('A' + groupIndex)}" else "Superset"
        }
        val isSupersetTransition = supersetId != null &&
            isTransitioningToNextExercise &&
            nextExercise?.supersetId == supersetId
        val navigationParameters = if (
            !owner.navigationParametersPublished &&
            !coordinator._userAdjustedWeightDuringRest &&
            normalPlan != null &&
            navigation != null &&
            nextExercise != null &&
            nextSetIndex != null &&
            !nextExercise.exercise.isBodyweight &&
            nextSetIndex < nextExercise.setReps.size
        ) {
            val nextSetReps = nextExercise.setReps.getOrNull(nextSetIndex)
            val nextSetWeight = resolveOccurrenceSetWeight(nextExercise, nextSetIndex)
            val isNextSetLastSet = nextSetIndex >= nextExercise.setReps.size - 1
            coordinator._workoutParameters.value.copy(
                weightPerCableKg = nextSetWeight,
                reps = nextSetReps ?: 0,
                programMode = nextExercise.programMode,
                echoLevel = nextExercise.getEchoLevelForSet(nextSetIndex),
                eccentricLoad = nextExercise.eccentricLoad,
                progressionRegressionKg = nextExercise.progressionKg,
                selectedExerciseId = nextExercise.exercise.id,
                isAMRAP = nextSetReps == null || (nextExercise.isAMRAP && isNextSetLastSet),
                stallDetectionEnabled = nextExercise.stallDetectionEnabled,
                warmupReps = Constants.DEFAULT_WARMUP_REPS,
                stopAtTop = nextExercise.stopAtTop,
                repCountTiming = nextExercise.repCountTiming,
            )
        } else {
            null
        }
        val remainingSeconds = RestDeadlineCalculator.remainingSeconds(document, wallClockMillisProvider())
        return PlanOwnedRestPresentation(
            documentVersion = activeRuntimeDocumentVersion,
            remainingSeconds = remainingSeconds,
            originalDurationSeconds = document.originalRestDurationSeconds,
            isPaused = document.isRestPaused,
            restingState = WorkoutState.Resting(
                restSecondsRemaining = remainingSeconds,
                nextExerciseName = nextExercise?.exercise?.displayName.orEmpty(),
                isLastExercise = isLastExercise,
                currentSet = displaySetIndex,
                totalSets = displayTotalSets,
                isSupersetTransition = isSupersetTransition,
                supersetLabel = supersetLabel,
                nextExerciseIndex = if (nextExercise != null) nextStep?.first else document.sourceExerciseIndex,
            ),
            navigationParameters = navigationParameters,
        )
    }

    private fun publishPlanOwnedRestPresentationLocked(
        timerJob: Job,
        presentation: PlanOwnedRestPresentation,
        initializeDeadline: Boolean,
    ): Boolean {
        val owner = persistedRestTimerOwner?.takeIf { it.job === timerJob } ?: return false
        val lease = executionGuard.currentLease ?: return false
        val document = activeRuntimeDocument ?: return false
        val plan = coordinator._restTransitionPlan.value ?: return false
        if (presentation.documentVersion != activeRuntimeDocumentVersion ||
            owner.transitionId != plan.transitionId ||
            owner.sourceExecutionId != plan.sourceExecutionId ||
            !hasRestTransitionAuthority(document, plan, lease)
        ) {
            return false
        }
        coordinator._restOriginalDuration.value = presentation.originalDurationSeconds
        coordinator._restSecondsRemaining.value = presentation.remainingSeconds
        coordinator._isRestPaused.value = presentation.isPaused
        if (initializeDeadline) {
            if (presentation.isPaused) {
                coordinator.restDeadlineElapsedRealtimeMs = null
            } else {
                armRestDeadline(presentation.remainingSeconds)
            }
        }
        presentation.navigationParameters?.let { parameters ->
            coordinator._workoutParameters.value = parameters
            owner.navigationParametersPublished = true
        }
        if (document.heldPhase() != null && coordinator._finalRestDecision.value == null) publishHeldDecision(document)
        coordinator._workoutState.value = presentation.restingState
        return true
    }

    private fun refreshActivePlanOwnedRestPresentationLocked() {
        if (coordinator._workoutState.value !is WorkoutState.Resting) return
        val owner = persistedRestTimerOwner ?: return
        val presentation = capturePlanOwnedRestPresentationLocked(owner.job) ?: return
        publishPlanOwnedRestPresentationLocked(owner.job, presentation, initializeDeadline = false)
    }

    private suspend fun installInitialRestPlan(
        completion: SetExecutionCompletion,
        restDurationSeconds: Int,
    ): InitialRestPlanInstallResult {
        val identity = completion.routineIdentity
            ?: return recordInitialRestPlanInstallResult(InitialRestPlanInstallResult.SourceRejected)
        val result = restTransitionMutex.withLock {
            if (!hasCompletionRestAuthority(completion)) {
                return@withLock InitialRestPlanInstallResult.AuthorityRejected
            }
            val existing = coordinator._restTransitionPlan.value
            if (existing != null &&
                existing.sourceExecutionId == completion.lease.executionId.toString() &&
                existing.logicalSetKey == identity.logicalSetKey
            ) {
                return@withLock InitialRestPlanInstallResult.Installed(existing)
            }

            val sourceExercise = coordinator._loadedRoutine.value
                ?.exercises
                ?.getOrNull(identity.exerciseIndex)
                ?: return@withLock InitialRestPlanInstallResult.SourceRejected
            val document = pendingInitialRestRuntimeDocument
                ?.takeIf { pending ->
                    pending.profileId == identity.profileId &&
                        pending.routineId == identity.routineId &&
                        pending.routineSessionId == identity.routineSessionId &&
                        pending.routineExerciseId == identity.routineExerciseId &&
                        pending.sourceExecutionId == completion.lease.executionId.toString() &&
                        pending.sourceStableSessionId == completion.lease.sessionId &&
                        pending.logicalSetKey == identity.logicalSetKey &&
                        pending.plannedSetId == identity.plannedSetId
                }
                ?: buildInitialRestRuntimeDocument(
                    completion = completion,
                    sourceExercise = sourceExercise,
                    restDurationSeconds = restDurationSeconds,
                ).also { pendingInitialRestRuntimeDocument = it }
            ensurePendingInitialRuntimeCleanupCandidate(document)
            if (!replaceRuntimeDocument(document)) {
                return@withLock InitialRestPlanInstallResult.PersistenceFailure
            }
            if (!hasCompletionRestAuthority(completion)) {
                pendingInitialRestRuntimeDocument = null
                return@withLock InitialRestPlanInstallResult.AuthorityRejected
            }
            pendingInitialRestRuntimeDocument = null
            setActiveRuntimeDocument(document)
            val plan = document.restTransitionPlan
                ?: return@withLock InitialRestPlanInstallResult.SourceRejected
            coordinator._restTransitionPlan.value = plan
            InitialRestPlanInstallResult.Installed(plan)
        }
        return recordInitialRestPlanInstallResult(result)
    }

    private fun ensurePendingInitialRuntimeCleanupCandidate(document: ActiveWorkoutRuntimeDocument) {
        while (true) {
            val current = runtimeCleanupCandidateRef.value
            if (current?.document === document && current.source is RuntimeCleanupSource.PendingInitialReplace) return
            val replacement = RuntimeCleanupCandidate(
                document = document,
                source = RuntimeCleanupSource.PendingInitialReplace(
                    candidateToken = pendingInitialRuntimeCandidateSequence.incrementAndGet(),
                ),
            )
            if (runtimeCleanupCandidateRef.compareAndSet(current, replacement)) return
        }
    }

    internal suspend fun installInitialRestPlanForTest(
        completion: SetExecutionCompletion,
        restDurationSeconds: Int,
    ): InitialRestPlanInstallResult = installInitialRestPlan(completion, restDurationSeconds)

    private fun recordInitialRestPlanInstallResult(
        result: InitialRestPlanInstallResult,
    ): InitialRestPlanInstallResult {
        lastInitialRestPlanInstallResultForTest = result
        val reason = when (result) {
            is InitialRestPlanInstallResult.Installed -> return result
            InitialRestPlanInstallResult.PersistenceFailure -> "PERSISTENCE_FAILURE"
            InitialRestPlanInstallResult.AuthorityRejected -> "AUTHORITY_REJECTED"
            InitialRestPlanInstallResult.SourceRejected -> "SOURCE_REJECTED"
        }
        connectionLogRepository.warning(
            LogEventType.WORKOUT_PERSISTENCE,
            "Rest transition install failed",
            details = "reason=$reason",
        )
        return result
    }

    private fun buildInitialRestRuntimeDocument(
        completion: SetExecutionCompletion,
        sourceExercise: RoutineExercise,
        restDurationSeconds: Int,
    ): ActiveWorkoutRuntimeDocument {
        val identity = requireNotNull(completion.routineIdentity)
        val normalAdvance = RestTransitionPlan.NormalAdvance(
            transitionId = transitionIdGenerator(),
            sourceExecutionId = completion.lease.executionId.toString(),
            logicalSetKey = identity.logicalSetKey,
            sourceCoordinates = RestTransitionPlan.Coordinates(identity.exerciseIndex, identity.setIndex),
            plannedSetId = identity.plannedSetId,
            restDurationSeconds = restDurationSeconds,
        )
        // Issue #1428: a drop-set retry needs the source set durable under the routine
        // owner's session, so a partner's or guest's set never offers one.
        val eligibility = if (!completion.lease.creditsRoutineOwner) {
            DropSetEligibilityResult.Ineligible(DropSetIneligibleReason.FEATURE_GATED)
        } else {
            dropSetEligibilityPolicy.evaluate(
                DropSetEligibilityRequest(
                    offerId = offerIdGenerator(),
                    completion = completion,
                    configuration = dropSetConfigurationProvider(sourceExercise),
                    expectedLiveIdentity = identity,
                    commandTemplate = completion.logicalPreRackCommandTemplate,
                ),
            )
        }
        val prior = activeRuntimeDocument?.takeIf {
            it.matchesRoutineIdentity(identity.profileId, identity.routineId, identity.routineSessionId)
        }
        val attemptState = PlannedSetAttemptState(
            logicalSetKey = identity.logicalSetKey,
            nextAttemptNumber = completion.attemptNumber + 1,
            acceptedDropCount = completion.acceptedDropCount,
        )
        val cycleIdentity = runtimeCycleIdentityFor(completion)
        return ActiveWorkoutRuntimeDocument(
            profileId = identity.profileId,
            routineId = identity.routineId,
            routineSessionId = identity.routineSessionId,
            routineEffortMode = prior?.routineEffortMode ?: routineEffortRun.modeFor(identity.profileId, identity.routineSessionId),
            routineExerciseId = identity.routineExerciseId,
            sourceExecutionId = completion.lease.executionId.toString(),
            sourceStableSessionId = completion.lease.sessionId,
            sourceAttemptNumber = completion.attemptNumber,
            logicalSetKey = identity.logicalSetKey,
            plannedSetId = identity.plannedSetId,
            sourceExerciseIndex = identity.exerciseIndex,
            sourceSetIndex = identity.setIndex,
            sourceAuthority = completion.toRuntimeSourceAuthoritySnapshot(),
            teardownSeed = RestoredTeardownSeedSnapshot(
                sourceExecutionId = completion.lease.executionId,
                sourceStableSessionId = completion.lease.sessionId,
                profileId = completion.lease.profileId,
                requiresMachine = completion.lease.requiresMachine,
            ),
            exerciseLoadOverlays = prior?.exerciseLoadOverlays.orEmpty(),
            attemptStates = prior?.attemptStates.orEmpty()
                .filterNot { it.logicalSetKey == identity.logicalSetKey } + attemptState,
            restTransitionPlan = buildRestTransitionPlan(normalAdvance, eligibility),
            extension = prior?.extension?.takeIf { it.rows.isNotEmpty() }?.copy(phase = WorkoutExtensionPhase.IN_PROGRESS),
            restDeadlineEpochMs = null,
            originalRestDurationSeconds = restDurationSeconds.coerceAtLeast(0),
            cycleId = cycleIdentity?.first,
            cycleDayNumber = cycleIdentity?.second,
        )
    }

    /** Issue #1494: the cycle day a completed routine set belongs to, for the runtime document. */
    private fun runtimeCycleIdentityFor(completion: SetExecutionCompletion): Pair<String, Int>? {
        val context = executionContext?.takeIf {
            it.lease.executionId == completion.lease.executionId &&
                it.lease.sessionId == completion.lease.sessionId
        }
        val cycleId = if (context != null) context.cycleId else coordinator.activeCycleId
        val dayNumber = if (context != null) context.cycleDayNumber else coordinator.activeCycleDayNumber
        if (cycleId.isNullOrBlank() || dayNumber == null || dayNumber <= 0) return null
        return cycleId to dayNumber
    }

    private fun hasCompletionRestAuthority(completion: SetExecutionCompletion): Boolean {
        val identity = completion.routineIdentity ?: return false
        if (!executionGuard.isCurrent(completion.lease) ||
            completion.lease.profileId != identity.profileId ||
            coordinator.currentRoutineId != identity.routineId ||
            coordinator.currentRoutineSessionId != identity.routineSessionId ||
            coordinator._currentExerciseIndex.value != identity.exerciseIndex ||
            coordinator._currentSetIndex.value != identity.setIndex
        ) {
            return false
        }
        val routine = coordinator._loadedRoutine.value ?: return false
        return routine.exercises.getOrNull(identity.exerciseIndex)?.id == identity.routineExerciseId
    }

    /**
     * Start a visual-only "egg timer" for Just Lift rest.
     *
     * Unlike the routine rest timer, this does NOT change WorkoutState — the workout
     * stays in Idle and the auto-start handle-grab detection remains active. The timer
     * is purely informational: it counts down on screen and is canceled when the user
     * picks up the handles (triggering auto-start for the next set).
     *
     * Issue #113: Configurable rest timer for Just Lift mode.
     */
    internal fun startJustLiftEggTimer(restSeconds: Int) {
        coordinator.justLiftRestTimerJob?.cancel()
        coordinator._justLiftRestCountdown.value = restSeconds
        armJustLiftRestDeadline(restSeconds)

        coordinator.justLiftRestTimerJob = scope.launch {
            val timerJob = coroutineContext[Job]
            Logger.d("startJustLiftEggTimer: starting $restSeconds s visual countdown")

            var lastRenderedSecond = restSeconds + 1
            var lastTickedSecond = -1

            try {
                while (isActive) {
                    val remaining = currentJustLiftRestRemainingSeconds()
                    if (coordinator._justLiftRestCountdown.value != remaining) {
                        coordinator._justLiftRestCountdown.value = remaining
                    }

                    if (remaining in 1..10 && remaining != lastTickedSecond) {
                        lastTickedSecond = remaining
                        val prefs = settingsManager.userPreferences.value
                        if (prefs.beepsEnabled && prefs.countdownBeepsEnabled) {
                            coordinator._hapticEvents.emit(HapticEvent.COUNTDOWN_TICK(remaining))
                        }
                    }

                    if (remaining != lastRenderedSecond) {
                        lastRenderedSecond = remaining
                    }

                    if (remaining <= 0) {
                        val prefs = settingsManager.userPreferences.value
                        if (prefs.beepsEnabled) {
                            coordinator._hapticEvents.emit(HapticEvent.REST_ENDING)
                        }
                        break
                    }

                    delay(100)
                }

                coordinator._justLiftRestCountdown.value = 0
                Logger.d("startJustLiftEggTimer: countdown complete")
            } finally {
                if (coordinator.justLiftRestTimerJob === timerJob) {
                    coordinator.justLiftRestDeadlineElapsedRealtimeMs = null
                }
            }
        }
    }

    /** Cancel the Just Lift egg timer (called when auto-start fires). */
    internal fun cancelJustLiftEggTimer() {
        val timerJob = coordinator.justLiftRestTimerJob
        coordinator.justLiftRestTimerJob = null
        timerJob?.cancel()
        coordinator.justLiftRestDeadlineElapsedRealtimeMs = null
        coordinator._justLiftRestCountdown.value = null
    }

    /**
     * Advance to the next set within a single exercise (non-routine mode).
     */
    private fun advanceToNextSetInSingleExercise(lease: ExecutionLease?) {
        if (!hasExpectedAuthority(lease, "single_exercise_successor")) return
        val routine = coordinator._loadedRoutine.value
        if (routine == null) {
            coordinator._workoutState.value = WorkoutState.Completed
            coordinator._currentSetIndex.value = 0
            coordinator._currentExerciseIndex.value = 0
            repCounter.reset()
            resetAutoStopState()
            return
        }
        val currentExercise = routine.exercises.getOrNull(coordinator._currentExerciseIndex.value) ?: return

        if (coordinator._currentSetIndex.value < currentExercise.setReps.size - 1) {
            coordinator._currentSetIndex.value++
            val targetReps = currentExercise.setReps[coordinator._currentSetIndex.value]
            val currentParams = coordinator._workoutParameters.value

            val setWeight = if (coordinator._userAdjustedWeightDuringRest) {
                currentParams.weightPerCableKg
            } else {
                resolveOccurrenceSetWeight(currentExercise, coordinator._currentSetIndex.value)
            }
            val setReps = if (coordinator._userAdjustedWeightDuringRest) {
                currentParams.reps
            } else {
                targetReps ?: 0
            }
            val setProgressionKg = if (coordinator._userAdjustedWeightDuringRest) {
                currentParams.progressionRegressionKg
            } else {
                currentExercise.progressionKg
            }
            coordinator._userAdjustedWeightDuringRest = false

            val isLastSet = coordinator._currentSetIndex.value >= currentExercise.setReps.size - 1
            val nextIsAMRAP = targetReps == null || (currentExercise.isAMRAP && isLastSet)

            coordinator._workoutParameters.value = currentParams.copy(
                reps = setReps,
                weightPerCableKg = setWeight,
                isAMRAP = nextIsAMRAP,
                stallDetectionEnabled = currentExercise.stallDetectionEnabled,
                progressionRegressionKg = setProgressionKg,
            )
            // The rest UI may have captured a rack edit for this exact next set. Keep
            // the same ordering as every routine transition: destination defaults first,
            // then the pending user selection, before startWorkout snapshots command inputs.
            flowDelegate?.seedRackSelectionForExercise(coordinator._currentExerciseIndex.value)
            applyPendingRestRackSelection(
                coordinator._currentExerciseIndex.value to coordinator._currentSetIndex.value,
            )
            Logger.d { "advanceToNextSetInSingleExercise: Issue #203 - setIdx=${coordinator._currentSetIndex.value}, isAMRAP=$nextIsAMRAP" }

            repCounter.resetCountsOnly()
            resetAutoStopState()
            if (hasExpectedAuthority(lease, "single_exercise_start")) {
                startWorkout(skipCountdown = true)
            }
        } else {
            coordinator._workoutState.value = WorkoutState.Completed
            coordinator._loadedRoutine.value = null
            coordinator.routineStartTime = 0
            coordinator._currentSetIndex.value = 0
            coordinator._currentExerciseIndex.value = 0
            repCounter.reset()
            resetAutoStopState()
        }
    }

    /**
     * Start workout or enter SetReady based on autoplay preference.
     */
    private fun startWorkoutOrSetReady(lease: ExecutionLease?, autoplay: Boolean) {
        if (!hasExpectedAuthority(lease, "workout_or_set_ready")) return
        // Issue #1391: under the remote set-control hold this is prepare-only —
        // the successor lands in SetReady whether or not autoplay is enabled.
        if (autoplay && !isRemoteSetControlHoldActive()) {
            startWorkout(skipCountdown = true)
        } else {
            flowDelegate?.enterSetReady(coordinator._currentExerciseIndex.value, coordinator._currentSetIndex.value)
        }
    }

    /**
     * Issue #1394: the machine configuration the OUTGOING execution actually applied,
     * read from the lease-matched execution facts frozen at command-capture time. This
     * immutable snapshot survives the summary/rest phases; the coordinator's
     * `WorkoutParameters` must never be read for this purpose because rest-screen
     * edits (`updateWorkoutParameters` / `adjustWeight`) overwrite them before the
     * successor transition runs.
     *
     * Returns null when the outgoing applied configuration cannot be established
     * (no lease-matched execution context). Callers must then fail conservatively to
     * manual readiness.
     */
    private fun outgoingAppliedConfiguration(lease: ExecutionLease?): AppliedMachineConfiguration? {
        if (lease == null) return null
        val template = executionContext
            ?.takeIf { it.lease.executionId == lease.executionId && it.lease.sessionId == lease.sessionId }
            ?.completionFacts
            ?.logicalPreRackCommandTemplate
            ?: return null
        return AppliedMachineConfiguration(
            programMode = template.programMode,
            echoLevel = template.echoLevel,
            eccentricLoad = template.eccentricLoad,
        )
    }

    /**
     * Issue #525: write one backup for the completed routine instead of per-set files.
     */
    private fun autoBackupRoutineIfEnabled(context: String) {
        val routineSessionId = coordinator.currentRoutineSessionId ?: return
        val backupManager = dataBackupManager ?: return
        if (!preferencesManager.preferencesFlow.value.autoBackupEnabled) return

        scope.launch {
            try {
                backupManager.exportRoutine(routineSessionId)
                    .onFailure { e ->
                        Logger.w(e) { "Routine auto-backup failed for routine $routineSessionId ($context)" }
                    }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Logger.e(e) { "Routine auto-backup failed for routine $routineSessionId ($context)" }
            }
        }
    }

    internal fun invalidateSkippedExecutionLease(lease: ExecutionLease) {
        if (executionGuard.invalidate(lease, ExecutionInvalidationReason.SKIP_EXERCISE)) {
            repFreshnessGate.invalidate(lease)
        }
    }

    private fun clearInMemoryRestTransitionState() {
        pendingRestRackSelections.clear()
        coordinator._restTransitionPlan.value = null
        acceptedRetryPermission = null
        while (true) {
            val claim = acceptedRetryStartClaim.value ?: break
            if (acceptedRetryStartClaim.compareAndSet(claim, null)) break
        }
        persistedRestTimerOwner?.job?.cancel()
        persistedRestTimerOwner = null
        coordinator.restTimerJob?.cancel()
        coordinator.restTimerJob = null
        coordinator.restDeadlineElapsedRealtimeMs = null
        coordinator._restSecondsRemaining.value = 0
        coordinator._restOriginalDuration.value = 0
        coordinator._isRestPaused.value = false
        restoredRuntimeOwner?.guardOwner?.let { owner ->
            revokeRestoredActionAuthorityLocked(owner)
            clearRestoredTeardownRetryOwnerIfOwned(owner)
        }
        cachedTransitionNavigation = null
        pendingTransitionNavigation?.let { pending ->
            pendingTransitionNavigation = null
            pending.result.complete(null)
        }
        pendingInitialRestRuntimeDocument = null
    }

    internal fun clearRestTransitionForExerciseSkip() {
        clearInMemoryRestTransitionState()
        val documentToClear = activeRuntimeDocument?.takeIf { it.restTransitionPlan != null }
        if (documentToClear != null) {
            val clearedDocument = documentToClear.copy(restTransitionPlan = null)
            setActiveRuntimeDocument(clearedDocument)
            val expectedEngineVersion = activeRuntimeDocumentVersion
            scope.launch {
                restTransitionMutex.withLock {
                    if (activeRuntimeDocument == clearedDocument &&
                        activeRuntimeDocumentVersion == expectedEngineVersion
                    ) {
                        replaceRuntimeDocument(clearedDocument)
                    }
                }
            }
        }
    }

    internal fun completeRoutineRun(
        cachedCycleId: String? = coordinator.activeCycleId,
        cachedCycleDayNumber: Int? = coordinator.activeCycleDayNumber,
        expectedProfileId: String? = coordinator._loadedRoutine.value?.profileId,
        backupTag: String,
    ) {
        val run = coordinator.currentRoutineSessionId
        if (run == null || expectedProfileId == null) {
            if (coordinator._routineFlowState.value !is RoutineFlowState.Complete) finishCommittedRoutine(cachedCycleId, cachedCycleDayNumber, expectedProfileId)
            return
        }
        finishAfterCommits(expectedProfileId, run, backupTag) {
            check(coordinator.currentRoutineSessionId == run) { "Finishing run no longer owns the workout" }
            finishCommittedRoutine(cachedCycleId, cachedCycleDayNumber, expectedProfileId)
        }
    }

    private fun finishAfterCommits(expectedProfileId: String, run: String, backupTag: String, onCommitted: () -> Unit) {
        val barrier = commitBarrier(expectedProfileId, run)
        barrier.seal()
        val finish = {
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                postSaveDrain.value.filterKeys { it.first == run }.values.forEach { it.await() }
                barrier.finish(
                    onCommitted = onCommitted,
                    backupEnabled = { dataBackupManager != null && preferencesManager.preferencesFlow.value.autoBackupEnabled },
                    export = { owner, id ->
                        requireNotNull(dataBackupManager).exportRoutine(id, owner).onFailure { error ->
                            // A run that saved no sets has nothing to back up: a normal finish, not a lost save.
                            if (!isNoSessionsForRoutineFailure(error)) throw error
                        }
                    },
                ).onSuccess {
                    finishRetries.update { it - run }
                    coordinator.withdrawWorkoutSaveFailure(run)
                    runCommits.update { it - (expectedProfileId to run) }
                }.onFailure { error ->
                    Logger.e(error) { "Routine finish failed: $backupTag, run=$run" }
                    coordinator.offerWorkoutSaveFailure(run)
                }
            }
            Unit
        }
        finishRetries.update { it + (run to finish) }
        finish()
    }

    private fun finishCommittedRoutine(cachedCycleId: String?, cachedCycleDayNumber: Int?, expectedProfileId: String?) {
        pendingRestRackSelections.clear()
        coordinator._userAdjustedWeightDuringRest = false
        supersedeConfigurationInputIntent()
        // Issue #1494: when this run's terminal set was saved with the day's credit, that
        // save owns it; only the coordinator's cycle fields are released here.
        val creditOwnedBySavedTerminalSet = terminalRoutineCycleCredit?.let { credit ->
            credit.routineSessionId == coordinator.currentRoutineSessionId &&
                credit.cycleId == cachedCycleId &&
                credit.dayNumber == cachedCycleDayNumber
        } == true
        terminalRoutineCycleCredit = null
        // Issue #1428: a partner workout credits the routine owner's cycle only when the
        // owner lifted in it. Read before the partner session observes the completion.
        val ownerEarnsCycleCredit = coordinator.partnerPolicy?.routineOwnerEarnsCycleCredit() ?: true
        scope.launch {
            try {
                updateCycleProgressIfNeeded(
                    profileId = expectedProfileId.takeIf { ownerEarnsCycleCredit && !creditOwnedBySavedTerminalSet },
                    cycleId = cachedCycleId,
                    dayNumber = cachedCycleDayNumber,
                )
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Logger.e(e) { "Failed to update cycle progress on routine completion" }
            }
        }
        // Issue #395: Write aggregate health workout BEFORE clearing routine state
        writeRoutineHealthData()

        // Issue #393: Set Idle BEFORE showRoutineComplete() to prevent race where
        // routineFlowState=Complete + workoutState=SetSummary causes navigation ping-pong
        // between EnhancedMainScreen and ActiveWorkoutScreen.
        coordinator._workoutState.value = WorkoutState.Idle
        flowDelegate?.showRoutineComplete()
        clearInMemoryRestTransitionState()
        executionGuard.mutateConfigurationInputs {
            coordinator._currentSetIndex.value = 0
            coordinator._currentExerciseIndex.value = 0
            coordinator.currentRoutineSessionId = null
            coordinator.currentRoutineName = null
            coordinator.currentRoutineId = null
            coordinator._completedRoutineSetKeys.value = emptySet()
            coordinator.preWarmupWorkingParameters = null
            if (coordinator.activeCycleId == cachedCycleId &&
                coordinator.activeCycleDayNumber == cachedCycleDayNumber
            ) {
                coordinator.activeCycleId = null
                coordinator.activeCycleDayNumber = null
            }
        }
        repCounter.reset()
        coordinator._repCount.value = RepCount()
        coordinator._repRanges.value = null
        coordinator.warmupCompleteTimeMs = 0
        resetAutoStopState()
    }

    /**
     * Progress to the next set or exercise in a routine.
     */
    private fun startNextSetOrExercise(lease: ExecutionLease) {
        startNextSetOrExerciseFor(lease)
    }

    private fun startNextSetOrExerciseFor(
        lease: ExecutionLease?,
        cachedNavigation: CachedTransitionNavigation? = null,
        explicitStart: Boolean = false,
    ) {
        if (!hasExpectedAuthority(lease, "next_set_or_exercise")) return
        val currentState = coordinator._workoutState.value
        if (currentState is WorkoutState.Completed) return
        if (currentState !is WorkoutState.Resting &&
            currentState !is WorkoutState.SetSummary &&
            currentState !is WorkoutState.Active
        ) {
            return
        }

        coordinator.bodyweightTimerJob?.cancel()
        coordinator.bodyweightTimerJob = null
        coordinator._timedExerciseRemainingSeconds.value = null

        val routine = coordinator._loadedRoutine.value ?: return

        val nextStep = if (cachedNavigation != null) {
            cachedNavigation.nextStep
        } else {
            flowDelegate?.getNextStep(routine, coordinator._currentExerciseIndex.value, coordinator._currentSetIndex.value)
        }

        Logger.d { "startNextSetOrExercise: current=(${coordinator._currentExerciseIndex.value}, ${coordinator._currentSetIndex.value}), nextStep=$nextStep" }

        if (nextStep != null) {
            val (nextExIdx, nextSetIdx) = nextStep
            val nextExercise = routine.exercises[nextExIdx]
            val currentExercise = routine.exercises.getOrNull(coordinator._currentExerciseIndex.value)
            val autoplay = effectiveAutoplay() || (explicitStart && coordinator.partnerPolicy?.suppressesAutoplay != true)

            val isChangingExercise = nextExIdx != coordinator._currentExerciseIndex.value
            // Issue #572 / #1394: when getNextStep advances to the next entry but the new
            // entry is the same physical exercise as the current one (e.g. "Sumo Belt Squat
            // 2x8 OldSchool" -> "Sumo Belt Squat 1x8 TUT" the user intends as a single
            // logical movement with a mode change between sets), detect this as a
            // same-exercise continuation. The detection is IDENTITY ONLY: whether the
            // boundary may auto-continue is a separate configuration-transition decision
            // (Issue #1394), because adjacent same-exercise entries are also the standard
            // unilateral left/right pattern (one-arm rows left then right) that must
            // auto-advance like every other lift-to-lift transition.
            //
            // When the transition genuinely changes the machine configuration (Issue #572:
            // a program-mode change such as OldSchool -> TUT de-energises the cable
            // mid-movement on a fresh CONFIG frame), the successor CONFIG is deferred until
            // the user explicitly starts that set. That manual gate no longer fires for
            // equivalent settings.
            val isAdjacentLinearExercise =
                nextExIdx == coordinator._currentExerciseIndex.value + 1 &&
                    currentExercise?.supersetId == null &&
                    nextExercise.supersetId == null
            val isSameExerciseContinuation = isChangingExercise &&
                currentExercise != null &&
                isAdjacentLinearExercise &&
                flowDelegate?.isSameExercise(currentExercise, nextExercise) == true

            // Issue #1394: capture the OUTGOING execution's applied machine configuration
            // before the successor mutates any state below. It is the immutable snapshot
            // frozen at command-capture time and preserved across summary/rest — never the
            // mutable coordinator block, which rest-screen edits overwrite.
            val outgoingAppliedConfiguration = outgoingAppliedConfiguration(lease)

            coordinator._currentExerciseIndex.value = nextExIdx
            coordinator._currentSetIndex.value = nextSetIdx

            val nextSetReps = nextExercise.setReps.getOrNull(nextSetIdx)
            val currentParams = coordinator._workoutParameters.value
            val preserveRestEdits = coordinator._userAdjustedWeightDuringRest

            val nextSetWeight = if (preserveRestEdits) {
                currentParams.weightPerCableKg
            } else {
                resolveOccurrenceSetWeight(nextExercise, nextSetIdx)
            }
            val nextReps = if (preserveRestEdits) {
                currentParams.reps
            } else {
                nextSetReps ?: 0
            }
            val nextEchoLevel = if (preserveRestEdits) {
                currentParams.echoLevel
            } else {
                nextExercise.getEchoLevelForSet(nextSetIdx)
            }
            val nextEccentricLoad = if (preserveRestEdits) {
                currentParams.eccentricLoad
            } else {
                nextExercise.eccentricLoad
            }
            val nextProgressionKg = if (preserveRestEdits) {
                currentParams.progressionRegressionKg
            } else {
                nextExercise.progressionKg
            }

            val nextIsBodyweight = nextExercise.exercise.isBodyweight

            val isNextSetLastSet = nextSetIdx >= nextExercise.setReps.size - 1
            val nextIsAMRAP = nextSetReps == null || (nextExercise.isAMRAP && isNextSetLastSet)

            // Issue #1394: adjacent-duplicate IDENTITY is not a safety gate. Defer the
            // successor CONFIG to a manual Start only for real configuration transitions:
            // autoplay off, or the fully resolved successor configuration (entry mode +
            // per-set Echo values + rest overrides, exactly what the successor start will
            // CONFIG) differs from the trainer's outgoing applied configuration, or that
            // outgoing configuration is unknown. Equivalent effective settings use the
            // existing authorized autoplay start path, exactly like a distinct-lift
            // boundary.
            val resolvedSuccessorConfiguration = AppliedMachineConfiguration(
                programMode = nextExercise.programMode,
                echoLevel = nextEchoLevel,
                eccentricLoad = nextEccentricLoad,
            )
            val deferManualStart = isSameExerciseContinuation &&
                (
                    !autoplay ||
                        requiresExplicitConfigurationTransition(
                            outgoingApplied = outgoingAppliedConfiguration,
                            destination = resolvedSuccessorConfiguration,
                        )
                    )

            // Issue #572: for a deferred same-exercise continuation, the on-screen
            // programMode label and the per-set weight should reflect the new entry (so
            // the user sees the TUT finisher weight + mode), but the firmware stays in
            // the current programMode until the user explicitly starts that set, at which
            // point a fresh 0x04 BLE CONFIG frame is sent. Keeping the firmware in the
            // current mode across the boundary is what prevents the cable from
            // de-energising mid-movement. Every other case (including an authorized
            // auto-start of an equivalent duplicate) publishes the resolved successor
            // configuration, matching the distinct-lift path.
            val carryProgramMode = if (deferManualStart) {
                currentParams.programMode
            } else {
                nextExercise.programMode
            }
            val carryEchoLevel = if (deferManualStart) {
                currentParams.echoLevel
            } else {
                nextEchoLevel
            }
            val carryEccentricLoad = if (deferManualStart) {
                currentParams.eccentricLoad
            } else {
                nextEccentricLoad
            }
            coordinator._workoutParameters.value = currentParams.copy(
                weightPerCableKg = nextSetWeight,
                reps = nextReps,
                programMode = carryProgramMode,
                echoLevel = carryEchoLevel,
                eccentricLoad = carryEccentricLoad,
                progressionRegressionKg = nextProgressionKg,
                selectedExerciseId = nextExercise.exercise.id,
                isAMRAP = nextIsAMRAP,
                stallDetectionEnabled = nextExercise.stallDetectionEnabled,
                warmupReps = if (nextIsBodyweight) 0 else Constants.DEFAULT_WARMUP_REPS,
                stopAtTop = nextExercise.stopAtTop,
                repCountTiming = nextExercise.repCountTiming,
                // Issue #1392: the destination's power-loss target travels with its parameters.
                powerLoss = powerLossExecutionConfigFor(nextExercise),
            )
            coordinator.updatePowerLossSettings(
                powerLossRuntimeSettingsForRoutineSet(nextExercise, coordinator._workoutParameters.value),
            )
            Logger.d {
                "startNextSetOrExercise: Issue #203 - progressionKg=${nextExercise.progressionKg}kg for " +
                    "${nextExercise.exercise.displayName}, isBodyweight=$nextIsBodyweight, " +
                    "isAMRAP=$nextIsAMRAP, isSameExerciseContinuation=$isSameExerciseContinuation, " +
                    "deferManualStart=$deferManualStart"
            }

            if (isChangingExercise && !deferManualStart) {
                if (autoplay) {
                    // Autoplay bypasses SetReady, so publish the destination defaults and
                    // then consume the rest edit before startWorkout captures command inputs.
                    flowDelegate?.seedRackSelectionForExercise(nextExIdx)
                    applyPendingRestRackSelection(nextExIdx to nextSetIdx)
                }
                repCounter.reset()
                // Phase 35C: Initialize warm-up phase for new exercise with warmupSets
                if (nextSetIdx == 0 && nextExercise.warmupSets.isNotEmpty() && !nextIsBodyweight) {
                    coordinator._currentWarmupSetIndex.value = 0
                    Logger.d { "Phase 35C: Entering warm-up phase for ${nextExercise.exercise.displayName}: ${nextExercise.warmupSets.size} warm-up sets" }
                } else {
                    coordinator._currentWarmupSetIndex.value = -1
                }
                resetAutoStopState()
                startWorkoutOrSetReady(lease, autoplay)
                if (!autoplay) {
                    // Manual progression lets SetReady seed destination defaults first.
                    applyPendingRestRackSelection(nextExIdx to nextSetIdx)
                    // Issue #1413: mirror the deferManualStart arm below — once SetReady
                    // is set up and the rack-selection apply ran, publish Idle so
                    // ActiveWorkoutScreen can navigate off the held Resting/SetSummary UI.
                    // Without this the summary card strands and every retry tap dies in
                    // hasCompletionRestAuthority (AUTHORITY_REJECTED).
                    if (hasExpectedAuthority(lease, "manual_successor_set_ready")) {
                        coordinator._workoutState.value = WorkoutState.Idle
                    }
                }
            } else if (deferManualStart) {
                // Issue #572 / #1394: deferred manual configuration transition across
                // entries (autoplay off, a real program-mode/Echo/eccentric change, or an
                // unknown outgoing applied configuration). We do NOT call startWorkout()
                // here because that would send a fresh 0x04 BLE CONFIG frame for the TUT
                // finisher (or any other mode change embedded in a same-exercise
                // continuation) mid-movement, which de-energises the cable. Instead we go
                // to SetReady so the user explicitly starts the next set, at which point
                // the fresh CONFIG is sent at the right time. The on-screen label and
                // per-set weight have already been updated above to reflect the new entry.
                repCounter.resetCountsOnly()
                resetAutoStopState()
                // ActiveWorkoutScreen only navigates to SetReady when workoutState is Idle.
                // Leaving Resting/SetSummary after SetReady setup strands the user on the
                // rest/summary UI; once the SetReady state has preserved any rest-screen
                // edits, flip the workout state to Idle so navigation can occur.
                flowDelegate?.enterSetReady(nextExIdx, nextSetIdx)
                applyPendingRestRackSelection(nextExIdx to nextSetIdx)
                coordinator._workoutState.value = WorkoutState.Idle
            } else {
                repCounter.resetCountsOnly()
                resetAutoStopState()
                if (autoplay) {
                    applyPendingRestRackSelection(nextExIdx to nextSetIdx)
                }
                startWorkoutOrSetReady(lease, autoplay)
                if (!autoplay) {
                    // SetReady republishes this entry's defaults even for a later set.
                    applyPendingRestRackSelection(nextExIdx to nextSetIdx)
                    // Issue #1413: mirror the deferManualStart arm above — once SetReady
                    // is set up and the rack-selection apply ran, publish Idle so
                    // ActiveWorkoutScreen can navigate off the held Resting/SetSummary UI.
                    // Without this the summary card strands and every retry tap dies in
                    // hasCompletionRestAuthority (AUTHORITY_REJECTED).
                    if (hasExpectedAuthority(lease, "manual_successor_set_ready")) {
                        coordinator._workoutState.value = WorkoutState.Idle
                    }
                }
            }
            coordinator._userAdjustedWeightDuringRest = false
        } else {
            Logger.d { "startNextSetOrExercise: No more steps - showing routine complete" }
            completeRoutineRun(
                cachedCycleId = if (cachedNavigation != null) cachedNavigation.cycleId else coordinator.activeCycleId,
                cachedCycleDayNumber = if (cachedNavigation != null) cachedNavigation.cycleDayNumber else coordinator.activeCycleDayNumber,
                expectedProfileId = lease?.profileId ?: routine.profileId,
                backupTag = "routine-complete-autoplay",
            )
        }
    }

    fun skipRest() {
        if (coordinator.finalRestDecision.value != null) return
        if (coordinator._workoutState.value is WorkoutState.Resting) {
            val plan = coordinator._restTransitionPlan.value
            if (plan != null) {
                // NormalAdvance and Declined share the normal skip-rest transition;
                // UnresolvedDropOffer and AcceptedRetry remain fail-closed.
                if (plan is RestTransitionPlan.NormalAdvance || plan is RestTransitionPlan.Declined) {
                    applyRestTransition(RestTransitionCommand.SkipRest(plan.actionIdentity()))
                }
                return
            }
            coordinator._isRestPaused.value = false
            coordinator.restTimerJob?.cancel()
            coordinator.restTimerJob = null

            val isJustLift = coordinator._workoutParameters.value.isJustLift
            Logger.d(tag = "ActiveSessionEngine") { "skipRest: isJustLift=$isJustLift, advancing (no BLE stop - already sent at set end)" }

            if (isJustLift) {
                // Just Lift rest returns to Idle (ready for next auto-start set), not Completed
                coordinator._workoutState.value = WorkoutState.Idle
            } else if (isSingleExerciseMode(coordinator)) {
                advanceToNextSetInSingleExercise(executionGuard.currentLease)
            } else {
                val lease = executionGuard.currentLease
                if (lease != null) startNextSetOrExercise(lease) else startNextSetOrExerciseFor(null)
            }
        }
    }

    // ===== Rest Timer Controls (Issue #297, #228) =====

    /**
     * Extend the rest timer by the given number of seconds.
     * Updates both the original duration (for reset) and the current remaining time.
     */
    fun extendRestTime(seconds: Int) {
        val receiptId = restControlReceiptSequence.incrementAndGet()
        val ownerGeneration = restControlOwnerGeneration()
        logRestControlReceipt(
            receiptId = receiptId,
            action = RestControlActions.EXTEND_REST,
            phase = "dispatch",
            ownerGeneration = ownerGeneration,
            detail = "seconds=$seconds",
        )
        if (coordinator._workoutState.value !is WorkoutState.Resting) {
            publishRestControlCompletion(
                action = RestControlActions.EXTEND_REST,
                receiptId = receiptId,
                ownerGeneration = ownerGeneration,
                rejectedAtPhase = "dispatch",
                outcome = RestControlOutcome.Rejected(RestControlRejection.NotResting),
            )
            return
        }
        if (coordinator._restTransitionPlan.value != null) {
            val restoredTimerOwner = restoredRestTimerOwnerRef.value
            if (restoredTimerOwner != null) {
                mutateRestoredPlanOwnedRest(
                    action = RestControlActions.EXTEND_REST,
                    receiptId = receiptId,
                    ownerGeneration = ownerGeneration,
                    capturedLineage = restoredTimerOwner.controlLineage,
                    mutation = RestoredRestTimerMutation.Extend(seconds),
                )
            } else {
                mutatePlanOwnedRest(
                    action = RestControlActions.EXTEND_REST,
                    receiptId = receiptId,
                    ownerGeneration = ownerGeneration,
                ) { document ->
                    val nowEpochMs = wallClockMillisProvider()
                    val remaining = saturatingAddSeconds(
                        RestDeadlineCalculator.remainingSeconds(document, nowEpochMs),
                        seconds,
                    )
                    val originalDuration = saturatingAddSeconds(document.originalRestDurationSeconds, seconds)
                    document.copy(
                        restTransitionPlan = document.restTransitionPlan
                            ?.withRestDurationSeconds(originalDuration),
                        restDeadlineEpochMs = if (document.isRestPaused) {
                            null
                        } else {
                            deadlineEpochMs(nowEpochMs, remaining)
                        },
                        pausedRestRemainingSeconds = if (document.isRestPaused) remaining.coerceAtLeast(0) else null,
                        originalRestDurationSeconds = originalDuration,
                    ) to {
                        coordinator._restOriginalDuration.value = originalDuration
                        if (document.isRestPaused) {
                            coordinator._restSecondsRemaining.value = remaining.coerceAtLeast(0)
                        } else {
                            armRestDeadline(remaining.coerceAtLeast(0))
                            coordinator._restSecondsRemaining.value = currentRestRemainingSeconds()
                        }
                    }
                }
            }
            return
        }
        coordinator._restOriginalDuration.value += seconds
        val now = elapsedRealtimeProvider()
        val activeDeadline = coordinator.restDeadlineElapsedRealtimeMs
        if (activeDeadline != null && !coordinator._isRestPaused.value) {
            val extendedDeadline = maxOf(activeDeadline, now) + (seconds * 1000L)
            coordinator.restDeadlineElapsedRealtimeMs = extendedDeadline
            coordinator._restSecondsRemaining.value =
                computeRemainingSeconds(extendedDeadline, now)
        } else {
            coordinator._restSecondsRemaining.value += seconds
        }
        Logger.d(tag = "ActiveSessionEngine") { "extendRestTime: +${seconds}s, remaining=${coordinator._restSecondsRemaining.value}, original=${coordinator._restOriginalDuration.value}" }
        publishRestControlCompletion(
            action = RestControlActions.EXTEND_REST,
            receiptId = receiptId,
            ownerGeneration = ownerGeneration,
            rejectedAtPhase = null,
            outcome = RestControlOutcome.AppliedLocally,
        )
    }

    /**
     * Toggle rest timer pause/resume.
     * When paused, the countdown loop skips decrementing. Beeps also stop.
     */
    fun toggleRestPause() {
        val receiptId = restControlReceiptSequence.incrementAndGet()
        val ownerGeneration = restControlOwnerGeneration()
        logRestControlReceipt(
            receiptId = receiptId,
            action = RestControlActions.TOGGLE_REST_PAUSE,
            phase = "dispatch",
            ownerGeneration = ownerGeneration,
        )
        if (coordinator._workoutState.value !is WorkoutState.Resting) {
            publishRestControlCompletion(
                action = RestControlActions.TOGGLE_REST_PAUSE,
                receiptId = receiptId,
                ownerGeneration = ownerGeneration,
                rejectedAtPhase = "dispatch",
                outcome = RestControlOutcome.Rejected(RestControlRejection.NotResting),
            )
            return
        }
        if (coordinator._restTransitionPlan.value != null) {
            val restoredTimerOwner = restoredRestTimerOwnerRef.value
            if (restoredTimerOwner != null) {
                mutateRestoredPlanOwnedRest(
                    action = RestControlActions.TOGGLE_REST_PAUSE,
                    receiptId = receiptId,
                    ownerGeneration = ownerGeneration,
                    capturedLineage = restoredTimerOwner.controlLineage,
                    mutation = RestoredRestTimerMutation.TogglePause,
                )
            } else {
                mutatePlanOwnedRest(
                    action = RestControlActions.TOGGLE_REST_PAUSE,
                    receiptId = receiptId,
                    ownerGeneration = ownerGeneration,
                ) { document ->
                    val nowEpochMs = wallClockMillisProvider()
                    val pausing = !document.isRestPaused
                    val remaining = RestDeadlineCalculator.remainingSeconds(document, nowEpochMs)
                    document.copy(
                        restDeadlineEpochMs = if (pausing) null else deadlineEpochMs(nowEpochMs, remaining),
                        pausedRestRemainingSeconds = if (pausing) remaining.coerceAtLeast(0) else null,
                        isRestPaused = pausing,
                    ) to {
                        coordinator._restSecondsRemaining.value = remaining.coerceAtLeast(0)
                        coordinator._isRestPaused.value = pausing
                        if (pausing) coordinator.restDeadlineElapsedRealtimeMs = null else armRestDeadline(remaining.coerceAtLeast(0))
                    }
                }
            }
            return
        }
        val newPaused = !coordinator._isRestPaused.value
        if (!newPaused) {
            coordinator._isRestPaused.value = false
            armRestDeadline(coordinator._restSecondsRemaining.value)
        } else {
            coordinator._restSecondsRemaining.value = currentRestRemainingSeconds()
            coordinator.restDeadlineElapsedRealtimeMs = null
            coordinator._isRestPaused.value = true
        }
        Logger.d(tag = "ActiveSessionEngine") { "toggleRestPause: paused=$newPaused" }
        publishRestControlCompletion(
            action = RestControlActions.TOGGLE_REST_PAUSE,
            receiptId = receiptId,
            ownerGeneration = ownerGeneration,
            rejectedAtPhase = null,
            outcome = RestControlOutcome.AppliedLocally,
        )
    }

    /**
     * Reset the rest timer to its original duration (including any extensions).
     * Also unpauses if currently paused.
     */
    fun resetRestTimer() {
        val receiptId = restControlReceiptSequence.incrementAndGet()
        val ownerGeneration = restControlOwnerGeneration()
        logRestControlReceipt(
            receiptId = receiptId,
            action = RestControlActions.RESET_REST_TIMER,
            phase = "dispatch",
            ownerGeneration = ownerGeneration,
        )
        if (coordinator._workoutState.value !is WorkoutState.Resting) {
            publishRestControlCompletion(
                action = RestControlActions.RESET_REST_TIMER,
                receiptId = receiptId,
                ownerGeneration = ownerGeneration,
                rejectedAtPhase = "dispatch",
                outcome = RestControlOutcome.Rejected(RestControlRejection.NotResting),
            )
            return
        }
        if (coordinator._restTransitionPlan.value != null) {
            val restoredTimerOwner = restoredRestTimerOwnerRef.value
            if (restoredTimerOwner != null) {
                mutateRestoredPlanOwnedRest(
                    action = RestControlActions.RESET_REST_TIMER,
                    receiptId = receiptId,
                    ownerGeneration = ownerGeneration,
                    capturedLineage = restoredTimerOwner.controlLineage,
                    mutation = RestoredRestTimerMutation.Reset,
                )
            } else {
                mutatePlanOwnedRest(
                    action = RestControlActions.RESET_REST_TIMER,
                    receiptId = receiptId,
                    ownerGeneration = ownerGeneration,
                ) { document ->
                    val restored = document.originalRestDurationSeconds
                    document.copy(
                        restDeadlineEpochMs = deadlineEpochMs(wallClockMillisProvider(), restored),
                        pausedRestRemainingSeconds = null,
                        isRestPaused = false,
                    ) to {
                        coordinator._isRestPaused.value = false
                        coordinator._restSecondsRemaining.value = restored
                        armRestDeadline(restored)
                    }
                }
            }
            return
        }
        coordinator._isRestPaused.value = false
        coordinator._restSecondsRemaining.value = coordinator._restOriginalDuration.value
        armRestDeadline(coordinator._restOriginalDuration.value)
        Logger.d(tag = "ActiveSessionEngine") { "resetRestTimer: reset to ${coordinator._restOriginalDuration.value}s" }
        publishRestControlCompletion(
            action = RestControlActions.RESET_REST_TIMER,
            receiptId = receiptId,
            ownerGeneration = ownerGeneration,
            rejectedAtPhase = null,
            outcome = RestControlOutcome.AppliedLocally,
        )
    }

    private fun mutateRestoredPlanOwnedRest(
        action: String,
        receiptId: Long,
        ownerGeneration: String,
        capturedLineage: Any,
        mutation: RestoredRestTimerMutation,
    ) {
        scope.launch {
            afterRestoredRestTimerControlCaptureForTest?.invoke()
            var timerPublication: RestoredRestTimerPublication? = null
            var rejection: RestControlRejection? = null
            var rejectedAtPhase: String? = null
            restTransitionMutex.withLock {
                val owner = restoredRuntimeOwner
                val document = activeRuntimeDocument
                val plan = coordinator._restTransitionPlan.value
                val currentTimerOwner = restoredRestTimerOwnerRef.value
                if (owner == null || document == null || plan == null || currentTimerOwner == null) {
                    rejection = RestControlRejection.StaleOwner
                    rejectedAtPhase = "ownership"
                    return@withLock
                }
                if (currentTimerOwner.controlLineage !== capturedLineage ||
                    currentTimerOwner.job?.isCancelled == true ||
                    owner.guardOwner != currentTimerOwner.guardOwner ||
                    owner.document != currentTimerOwner.document ||
                    owner.documentVersion != currentTimerOwner.documentVersion ||
                    document != currentTimerOwner.document ||
                    activeRuntimeDocumentVersion != currentTimerOwner.documentVersion ||
                    plan.transitionId != currentTimerOwner.transitionId ||
                    plan.sourceExecutionId != currentTimerOwner.sourceExecutionId
                ) {
                    rejection = RestControlRejection.StaleOwner
                    rejectedAtPhase = "owner_identity"
                    return@withLock
                }
                if (coordinator._workoutState.value !is WorkoutState.Resting) {
                    rejection = RestControlRejection.NotResting
                    rejectedAtPhase = "resting"
                    return@withLock
                }
                if (!hasRestoredRestTransitionAuthority(owner, document, plan)) {
                    rejection = RestControlRejection.AuthorityFailed
                    rejectedAtPhase = "authority"
                    return@withLock
                }

                // Mutations and guarded publication must use the latest same-lineage snapshot.
                val capturedTimerOwner = currentTimerOwner
                val nowElapsedRealtimeMs = elapsedRealtimeProvider()
                val nowEpochMs = wallClockMillisProvider()
                val currentRemaining = if (document.isRestPaused) {
                    document.pausedRestRemainingSeconds ?: run {
                        rejection = RestControlRejection.StaleOwner
                        rejectedAtPhase = "state"
                        return@withLock
                    }
                } else {
                    capturedTimerOwner.monotonicDeadlineElapsedRealtimeMs
                        ?.let { computeRemainingSeconds(it, nowElapsedRealtimeMs) }
                        ?: 0
                }
                val updatedOriginalDuration: Int
                val updatedRemaining: Int
                val updatedPaused: Boolean
                when (mutation) {
                    is RestoredRestTimerMutation.Extend -> {
                        updatedOriginalDuration = saturatingAddSeconds(
                            document.originalRestDurationSeconds,
                            mutation.seconds,
                        )
                        updatedRemaining = saturatingAddSeconds(currentRemaining, mutation.seconds)
                            .coerceAtMost(updatedOriginalDuration)
                        updatedPaused = document.isRestPaused
                    }

                    RestoredRestTimerMutation.TogglePause -> {
                        updatedOriginalDuration = document.originalRestDurationSeconds
                        updatedRemaining = currentRemaining.coerceIn(0, updatedOriginalDuration)
                        updatedPaused = !document.isRestPaused
                    }

                    RestoredRestTimerMutation.Reset -> {
                        updatedOriginalDuration = document.originalRestDurationSeconds
                        updatedRemaining = updatedOriginalDuration
                        updatedPaused = false
                    }
                }
                val updatedMonotonicDeadline = if (!updatedPaused && updatedRemaining > 0) {
                    saturatingAddMilliseconds(
                        baseMs = nowElapsedRealtimeMs,
                        durationMs = updatedRemaining.toLong() * 1_000L,
                    )
                } else {
                    null
                }
                val updatedDocument = document.copy(
                    restTransitionPlan = if (mutation is RestoredRestTimerMutation.Extend) {
                        plan.withRestDurationSeconds(updatedOriginalDuration)
                    } else {
                        plan
                    },
                    restDeadlineEpochMs = if (updatedMonotonicDeadline == null) {
                        null
                    } else {
                        deadlineEpochMs(nowEpochMs, updatedRemaining)
                    },
                    pausedRestRemainingSeconds = if (updatedPaused) updatedRemaining else null,
                    isRestPaused = updatedPaused,
                    originalRestDurationSeconds = updatedOriginalDuration,
                )
                val replacementJob = if (updatedMonotonicDeadline != null) {
                    capturedTimerOwner.job ?: createRestoredRestTimerJob(
                        guardOwner = capturedTimerOwner.guardOwner,
                        transitionId = capturedTimerOwner.transitionId,
                        sourceExecutionId = capturedTimerOwner.sourceExecutionId,
                    )
                } else {
                    null
                }
                val createdJob = replacementJob?.takeIf { it !== capturedTimerOwner.job }
                logRestControlReceipt(
                    receiptId = receiptId,
                    action = action,
                    phase = "persist",
                    ownerGeneration = ownerGeneration,
                )
                val committed = try {
                    replaceRuntimeDocument(updatedDocument)
                } catch (error: CancellationException) {
                    when (runtimeDocumentCommitStatus(updatedDocument, document)) {
                        RuntimeDocumentCommitStatus.COMMITTED -> {
                            try {
                                withContext(NonCancellable) {
                                    val reconciled = reconcileRestoredRestTimerMutationCommitLocked(
                                        owner = owner,
                                        capturedTimerOwner = capturedTimerOwner,
                                        document = document,
                                        plan = plan,
                                        updatedDocument = updatedDocument,
                                        updatedOriginalDuration = updatedOriginalDuration,
                                        updatedRemaining = updatedRemaining,
                                        updatedPaused = updatedPaused,
                                        updatedMonotonicDeadline = updatedMonotonicDeadline,
                                        replacementJob = replacementJob,
                                        createdJob = createdJob,
                                    )
                                    publishRestoredRestTimerMutationJobs(reconciled)
                                }
                            } catch (_: Throwable) {
                                createdJob?.cancel()
                                retireRestoredActionAuthorityPreservingCancellation(owner.guardOwner)
                            }
                        }

                        RuntimeDocumentCommitStatus.UNCHANGED_PRIOR -> createdJob?.cancel()

                        RuntimeDocumentCommitStatus.DIVERGED,
                        RuntimeDocumentCommitStatus.UNKNOWN,
                        -> try {
                            createdJob?.cancel()
                            revokeRestoredActionAuthorityLocked(owner.guardOwner)
                        } catch (_: Throwable) {
                            // Preserve the causal cancellation after best-effort retirement.
                        }
                    }
                    logRestControlReceipt(
                        receiptId = receiptId,
                        action = action,
                        phase = "cancel",
                        ownerGeneration = ownerGeneration,
                        detail = "outcome=cancelled",
                    )
                    throw error
                }
                if (!committed) {
                    when (runtimeDocumentCommitStatus(updatedDocument, document)) {
                        RuntimeDocumentCommitStatus.COMMITTED -> {
                            timerPublication = reconcileRestoredRestTimerMutationCommitLocked(
                                owner = owner,
                                capturedTimerOwner = capturedTimerOwner,
                                document = document,
                                plan = plan,
                                updatedDocument = updatedDocument,
                                updatedOriginalDuration = updatedOriginalDuration,
                                updatedRemaining = updatedRemaining,
                                updatedPaused = updatedPaused,
                                updatedMonotonicDeadline = updatedMonotonicDeadline,
                                replacementJob = replacementJob,
                                createdJob = createdJob,
                            )
                        }

                        RuntimeDocumentCommitStatus.UNCHANGED_PRIOR -> {
                            createdJob?.cancel()
                            rejection = RestControlRejection.PersistenceFailed
                            rejectedAtPhase = "persist"
                        }

                        RuntimeDocumentCommitStatus.DIVERGED,
                        RuntimeDocumentCommitStatus.UNKNOWN,
                        -> {
                            createdJob?.cancel()
                            revokeRestoredActionAuthorityLocked(owner.guardOwner)
                            // DIVERGED and UNKNOWN cannot prove the failed write was refused: the
                            // candidate may have been replaced or removed after it landed.
                            rejection = RestControlRejection.PostWriteDrift
                            rejectedAtPhase = "persist"
                        }
                    }
                    return@withLock
                }
                timerPublication = reconcileRestoredRestTimerMutationCommitLocked(
                    owner = owner,
                    capturedTimerOwner = capturedTimerOwner,
                    document = document,
                    plan = plan,
                    updatedDocument = updatedDocument,
                    updatedOriginalDuration = updatedOriginalDuration,
                    updatedRemaining = updatedRemaining,
                    updatedPaused = updatedPaused,
                    updatedMonotonicDeadline = updatedMonotonicDeadline,
                    replacementJob = replacementJob,
                    createdJob = createdJob,
                )
            }
            publishRestoredRestTimerMutationJobs(timerPublication)
            val finalRejection = rejection
            val outcome = when {
                finalRejection != null -> RestControlOutcome.Rejected(finalRejection)
                timerPublication != null -> RestControlOutcome.Applied
                else -> {
                    // The durable write committed (or its status read COMMITTED) but the
                    // guarded publication refused and revoked authority: committed-but-drifted,
                    // never a blind retry or rollback.
                    if (rejectedAtPhase == null) rejectedAtPhase = "publish"
                    RestControlOutcome.Rejected(RestControlRejection.PostWriteDrift)
                }
            }
            publishRestControlCompletion(
                action = action,
                receiptId = receiptId,
                ownerGeneration = ownerGeneration,
                rejectedAtPhase = rejectedAtPhase,
                outcome = outcome,
            )
        }
    }

    private fun reconcileRestoredRestTimerMutationCommitLocked(
        owner: RestoredRuntimeOwner,
        capturedTimerOwner: RestoredRestTimerOwner,
        document: ActiveWorkoutRuntimeDocument,
        plan: RestTransitionPlan,
        updatedDocument: ActiveWorkoutRuntimeDocument,
        updatedOriginalDuration: Int,
        updatedRemaining: Int,
        updatedPaused: Boolean,
        updatedMonotonicDeadline: Long?,
        replacementJob: Job?,
        createdJob: Job?,
    ): RestoredRestTimerPublication? {
        val updatedDocumentVersion = capturedTimerOwner.documentVersion + 1L
        val replacementTimerOwner = capturedTimerOwner.copy(
            document = updatedDocument,
            documentVersion = updatedDocumentVersion,
            monotonicDeadlineElapsedRealtimeMs = updatedMonotonicDeadline,
            job = replacementJob,
        )
        val replacementOwner = owner.copy(
            document = updatedDocument,
            documentVersion = updatedDocumentVersion,
        )
        val published = executionGuard.commitRestoredTimerPublication(
            owner = capturedTimerOwner.guardOwner,
            candidateStillCurrent = {
                restoredRuntimeOwnerRef.value === owner &&
                    restoredRestTimerOwnerRef.value === capturedTimerOwner &&
                    capturedTimerOwner.job?.isCancelled != true &&
                    activeRuntimeDocument == document &&
                    activeRuntimeDocumentVersion == capturedTimerOwner.documentVersion &&
                    coordinator._restTransitionPlan.value == plan &&
                    coordinator._workoutState.value is WorkoutState.Resting &&
                    hasRestoredOwnerContextAuthority(owner, document)
            },
        ) {
            check(restoredRuntimeOwnerRef.compareAndSet(owner, replacementOwner))
            check(restoredRestTimerOwnerRef.compareAndSet(capturedTimerOwner, replacementTimerOwner))
            setActiveRuntimeDocument(updatedDocument)
            check(activeRuntimeDocumentVersion == updatedDocumentVersion)
            coordinator._restTransitionPlan.value = updatedDocument.restTransitionPlan
            clearRestoredAcceptedRetryPermissionIfOwned(owner.guardOwner)
            persistedRestTimerOwner = null
            coordinator.restTimerJob = null
            coordinator.restDeadlineElapsedRealtimeMs = null
            coordinator._restOriginalDuration.value = updatedOriginalDuration
            coordinator._restSecondsRemaining.value = updatedRemaining
            coordinator._isRestPaused.value = updatedPaused
            val resting = coordinator._workoutState.value as WorkoutState.Resting
            coordinator._workoutState.value = resting.copy(
                restSecondsRemaining = updatedRemaining,
            )
        }
        if (published) {
            return RestoredRestTimerPublication(
                jobToStart = replacementJob,
                jobsToCancel = listOfNotNull(
                    capturedTimerOwner.job?.takeIf { it !== replacementJob },
                ),
            )
        }

        if (restoredRuntimeOwnerRef.value === owner &&
            restoredRestTimerOwnerRef.value === capturedTimerOwner &&
            activeRuntimeDocument == document &&
            activeRuntimeDocumentVersion == capturedTimerOwner.documentVersion &&
            coordinator._restTransitionPlan.value == plan
        ) {
            setActiveRuntimeDocument(updatedDocument)
        }
        createdJob?.cancel()
        revokeRestoredActionAuthorityLocked(owner.guardOwner)
        return null
    }

    private fun publishRestoredRestTimerMutationJobs(publication: RestoredRestTimerPublication?) {
        publication?.jobsToCancel?.forEach { it.cancel() }
        publication?.jobToStart?.let(::startRestoredRestTimerIfOwned)
    }

    private fun mutatePlanOwnedRest(
        action: String,
        receiptId: Long,
        ownerGeneration: String,
        mutation: (ActiveWorkoutRuntimeDocument) -> Pair<ActiveWorkoutRuntimeDocument, () -> Unit>,
    ) {
        scope.launch {
            var rejection: RestControlRejection? = null
            var rejectedAtPhase: String? = null
            restTransitionMutex.withLock {
                val lease = executionGuard.currentLease
                val document = activeRuntimeDocument
                val plan = coordinator._restTransitionPlan.value
                if (lease == null || document == null || plan == null) {
                    rejection = RestControlRejection.StaleOwner
                    rejectedAtPhase = "ownership"
                    return@withLock
                }
                if (!hasRestTransitionAuthority(document, plan, lease)) {
                    rejection = RestControlRejection.AuthorityFailed
                    rejectedAtPhase = "authority"
                    return@withLock
                }
                val (updatedDocument, publish) = mutation(document)
                logRestControlReceipt(
                    receiptId = receiptId,
                    action = action,
                    phase = "persist",
                    ownerGeneration = ownerGeneration,
                )
                val version = activeRuntimeDocumentVersion
                fun publishIfStillOwned(): Boolean {
                    val resting = coordinator._workoutState.value as? WorkoutState.Resting ?: return false
                    if (activeRuntimeDocumentVersion != version || activeRuntimeDocument != document ||
                        coordinator._restTransitionPlan.value != plan || !hasRestTransitionAuthority(document, plan, lease)
                    ) return false
                    setActiveRuntimeDocument(updatedDocument)
                    coordinator._restTransitionPlan.value = updatedDocument.restTransitionPlan
                    acceptedRetryPermission = null
                    publish()
                    coordinator._workoutState.value = resting.copy(restSecondsRemaining = coordinator._restSecondsRemaining.value)
                    return true
                }
                val replaced = try {
                    replaceRuntimeDocument(updatedDocument)
                } catch (cancelled: CancellationException) {
                    // SQLDelight can commit on IO before prompt cancellation on return. Without
                    // reconciliation, live ticks continue publishing the old deadline or pause flag.
                    try {
                        if (runtimeDocumentCommitStatus(updatedDocument, document) == RuntimeDocumentCommitStatus.COMMITTED) {
                            publishIfStillOwned()
                        }
                    } catch (failure: Exception) {
                        cancelled.addSuppressed(failure)
                    }
                    throw cancelled
                }
                if (!replaced) {
                    // Issue #1360: a committed-but-drifted write must be distinguishable from
                    // a persistence failure that never landed. Never replay or roll back here.
                    when (runtimeDocumentCommitStatus(updatedDocument, document)) {
                        RuntimeDocumentCommitStatus.COMMITTED -> {
                            rejection = RestControlRejection.PostWriteDrift
                            rejectedAtPhase = "persist"
                        }

                        RuntimeDocumentCommitStatus.UNCHANGED_PRIOR -> {
                            rejection = RestControlRejection.PersistenceFailed
                            rejectedAtPhase = "persist"
                        }

                        RuntimeDocumentCommitStatus.DIVERGED,
                        RuntimeDocumentCommitStatus.UNKNOWN,
                        -> {
                            // A non-prior/non-candidate read cannot establish that the write was
                            // refused; report uncertainty rather than a definite stale-owner no-op.
                            rejection = RestControlRejection.PostWriteDrift
                            rejectedAtPhase = "persist"
                        }
                    }
                    return@withLock
                }
                if (!publishIfStillOwned()) {
                    rejection = RestControlRejection.PostWriteDrift
                    rejectedAtPhase = "revalidate"
                }
            }
            val finalRejection = rejection
            val outcome = if (finalRejection != null) {
                RestControlOutcome.Rejected(finalRejection)
            } else {
                RestControlOutcome.Applied
            }
            publishRestControlCompletion(
                action = action,
                receiptId = receiptId,
                ownerGeneration = ownerGeneration,
                rejectedAtPhase = rejectedAtPhase,
                outcome = outcome,
            )
        }
    }

    // ===== Rest Control Outcomes (Issue #1360) =====

    private val restControlReceiptSequence = atomic(0L)

    /**
     * Issue #1360: privacy-safe, ephemeral receipt for one rest-control command. Logs only the
     * action kind, receipt id, stable owner-generation identity (not a document revision) and
     * phase — never tokens, profile identifiers, or runtime documents.
     */
    private fun logRestControlReceipt(
        receiptId: Long,
        action: String,
        phase: String,
        ownerGeneration: String,
        detail: String = "",
    ) {
        Logger.d(tag = "RestControlReceipt") {
            "receipt=$receiptId action=$action phase=$phase gen=$ownerGeneration" +
                if (detail.isEmpty()) "" else " $detail"
        }
    }

    private fun restControlOwnerGeneration(): String =
        restoredRestTimerOwnerRef.value?.let { "restored-${it.guardOwner.id}" }
            ?: executionGuard.currentLease?.let { "execution-${it.executionId}" }
            ?: restoredRuntimeOwner?.let { "restored-${it.guardOwner.id}" }
            ?: "fallback"

    /**
     * Issue #1360: deliver the typed completion for one rest-control command after its outcome is
     * known — never on enqueue. [RestControlOutcome.Applied] means durable commit, ownership
     * revalidation and publication succeeded; [RestControlOutcome.AppliedLocally] identifies the
     * no-plan in-memory fallback. Rejections surface feedback through the existing coordinator
     * plumbing; feedback is emitted without suspending, so this is safe under [restTransitionMutex].
     */
    private fun publishRestControlCompletion(
        action: String,
        receiptId: Long,
        ownerGeneration: String,
        rejectedAtPhase: String?,
        outcome: RestControlOutcome,
    ) {
        logRestControlReceipt(
            receiptId = receiptId,
            action = action,
            phase = "complete",
            ownerGeneration = ownerGeneration,
            detail = when (outcome) {
                RestControlOutcome.Applied -> "outcome=applied"
                RestControlOutcome.AppliedLocally -> "outcome=applied_locally"
                is RestControlOutcome.Rejected ->
                    "outcome=rejected reason=${outcome.reason.name} rejected_at=$rejectedAtPhase"
            },
        )
        coordinator._restControlOutcomes.tryEmit(
            RestControlCompletion(
                action = action,
                receiptId = receiptId,
                ownerGeneration = ownerGeneration,
                rejectedAtPhase = rejectedAtPhase,
                outcome = outcome,
            ),
        )
        if (outcome is RestControlOutcome.Rejected) {
            coordinator._userFeedbackEvents.tryEmit(RestControlFeedback.forReason(outcome.reason))
        }
    }

    private fun startTimedCableTimer(lease: ExecutionLease, durationSeconds: Int) {
        val warmupReps = coordinator._workoutParameters.value.warmupReps
        startExerciseTimer(lease, durationSeconds, warmupReps)
    }

    private fun startBodyweightTimer(lease: ExecutionLease, durationSeconds: Int) {
        startExerciseTimer(lease, durationSeconds, warmupReps = 0)
    }

    private fun startExerciseTimer(
        lease: ExecutionLease,
        durationSeconds: Int,
        warmupReps: Int,
    ) {
        if (!hasCurrentAuthority(lease, "exercise_timer_start")) return
        coordinator.bodyweightTimerJob?.cancel()
        coordinator.exerciseTimerOriginalDuration = durationSeconds
        coordinator._isExerciseTimerPaused.value = false

        val timerJob = scope.launch(start = CoroutineStart.LAZY) {
            if (warmupReps > 0) {
                Logger.d { "Duration cable: waiting for $warmupReps warmup reps before starting ${durationSeconds}s timer" }
                coordinator._repCount.first { it.isWarmupComplete }
                if (!hasCurrentAuthority(lease, "timed_cable_warmup_complete")) return@launch
                Logger.d { "Duration cable: warmup complete, starting ${durationSeconds}s duration timer" }
            }

            if (!hasCurrentAuthority(lease, "exercise_timer_initial_state")) return@launch
            coordinator._timedExerciseRemainingSeconds.value = durationSeconds
            var lastObservedRemaining = durationSeconds
            var lastTickedSecond = emitExerciseCountdownTickIfNeeded(
                lease = lease,
                remainingSeconds = durationSeconds,
                lastTickedSecond = -1,
            )
            while ((coordinator._timedExerciseRemainingSeconds.value ?: 0) > 0) {
                if (!hasCurrentAuthority(lease, "exercise_timer_tick")) return@launch
                if (coordinator._isExerciseTimerPaused.value) {
                    delay(100L)
                    continue
                }
                delay(1000L)
                if (!hasCurrentAuthority(lease, "exercise_timer_after_delay")) return@launch
                if (!coordinator._isExerciseTimerPaused.value) {
                    var remaining = 0
                    coordinator._timedExerciseRemainingSeconds.update { current ->
                        remaining = ((current ?: 0) - 1).coerceAtLeast(0)
                        remaining
                    }
                    lastTickedSecond = ExerciseCountdownCuePolicy.lastTickedSecondAfterRemainingChange(
                        previousRemainingSeconds = lastObservedRemaining,
                        currentRemainingSeconds = remaining,
                        lastTickedSecond = lastTickedSecond,
                    )
                    lastObservedRemaining = remaining
                    lastTickedSecond = emitExerciseCountdownTickIfNeeded(
                        lease = lease,
                        remainingSeconds = remaining,
                        lastTickedSecond = lastTickedSecond,
                    )
                }
            }
            if (!hasCurrentAuthority(lease, "exercise_timer_completion")) return@launch
            coordinator._timedExerciseRemainingSeconds.value = 0
            handleSetCompletion(lease, SetEndReason.TIMER_EXPIRED)
        }
        coordinator.bodyweightTimerJob = timerJob
        timerJob.start()
    }

    private suspend fun emitExerciseCountdownTickIfNeeded(
        lease: ExecutionLease,
        remainingSeconds: Int,
        lastTickedSecond: Int,
    ): Int {
        if (!hasCurrentAuthority(lease, "exercise_countdown_haptic")) return lastTickedSecond
        val prefs = settingsManager.userPreferences.value
        if (ExerciseCountdownCuePolicy.shouldEmitTick(
                remainingSeconds = remainingSeconds,
                isPaused = coordinator._isExerciseTimerPaused.value,
                lastTickedSecond = lastTickedSecond,
                beepsEnabled = prefs.beepsEnabled,
                countdownBeepsEnabled = prefs.countdownBeepsEnabled,
            )
        ) {
            coordinator._hapticEvents.emit(HapticEvent.COUNTDOWN_TICK(remainingSeconds))
            return remainingSeconds
        }
        return lastTickedSecond
    }

    // ===== Exercise Timer Controls (Issue #190: Pause/Resume/Reset for timed exercises) =====

    /**
     * Pause the exercise timer. Pure state manipulation — no BLE commands.
     * The bodyweightTimerJob loop checks this flag and suspends decrement when true.
     */
    fun pauseExerciseTimer() {
        if (coordinator._timedExerciseRemainingSeconds.value == null) return
        coordinator._isExerciseTimerPaused.value = true
        Logger.d(tag = "ActiveSessionEngine") { "pauseExerciseTimer: paused" }
    }

    /**
     * Resume the exercise timer from the current position. Pure state manipulation — no BLE commands.
     */
    fun resumeExerciseTimer() {
        if (coordinator._timedExerciseRemainingSeconds.value == null) return
        coordinator._isExerciseTimerPaused.value = false
        Logger.d(tag = "ActiveSessionEngine") { "resumeExerciseTimer: resumed" }
    }

    /**
     * Reset the exercise timer to its original duration and unpause. Pure state manipulation — no BLE commands.
     * Does NOT cancel the bodyweightTimerJob; the loop will pick up the new remaining value.
     */
    fun resetExerciseTimer() {
        if (coordinator._timedExerciseRemainingSeconds.value == null) return
        val original = coordinator.exerciseTimerOriginalDuration
        if (original <= 0) return
        coordinator._isExerciseTimerPaused.value = false
        coordinator._timedExerciseRemainingSeconds.value = original
        Logger.d(tag = "ActiveSessionEngine") { "resetExerciseTimer: reset to ${original}s" }
    }

    // ===== Auto-Start Timer =====

    private fun startAutoStartTimer(expectedLease: ExecutionLease?) {
        if (oldSchoolFastLoadAdmission.review.value != null) return
        // Issue #1391: handle auto-start (the grab countdown) stays suppressed while a
        // remote set-control operation owns the no-autostart authority.
        if (isRemoteSetControlHoldActive()) return
        if (coordinator.autoStartJob != null) return
        if (executionGuard.machineTeardownState.value !is MachineTeardownState.Ready) return
        if (!hasAutoStartAuthority(expectedLease, "auto_start_timer_start")) return
        val currentState = coordinator._workoutState.value
        if (currentState !is WorkoutState.Idle && currentState !is WorkoutState.SetSummary) {
            return
        }

        coordinator.autoStartJob = scope.launch {
            val timerJob = coroutineContext[Job]
            try {
                val countdownSeconds = settingsManager.userPreferences.value.autoStartCountdownSeconds
                for (i in countdownSeconds downTo 1) {
                    if (!hasAutoStartAuthority(expectedLease, "auto_start_countdown")) return@launch
                    if (executionGuard.machineTeardownState.value !is MachineTeardownState.Ready) return@launch
                    coordinator._autoStartCountdown.value = i
                    delay(1000)
                }
                if (!hasAutoStartAuthority(expectedLease, "auto_start_countdown_complete")) return@launch
                coordinator._autoStartCountdown.value = null

                if (coordinator.autoStartJob?.isActive != true) {
                    Logger.d("Auto-start aborted: job cancelled during countdown")
                    return@launch
                }

                val currentHandle = bleRepository.handleState.value
                if (currentHandle != HandleState.Grabbed && currentHandle != HandleState.Moving) {
                    Logger.d("Auto-start aborted: handles no longer grabbed (state=$currentHandle)")
                    return@launch
                }

                val params = coordinator._workoutParameters.value
                if (!params.useAutoStart) {
                    Logger.d("Auto-start aborted: autoStart disabled in parameters")
                    return@launch
                }

                val state = coordinator._workoutState.value
                if (state !is WorkoutState.Idle && state !is WorkoutState.SetSummary) {
                    Logger.d("Auto-start aborted: workout state changed (state=$state)")
                    return@launch
                }

                if (executionGuard.machineTeardownState.value !is MachineTeardownState.Ready) {
                    Logger.d("Auto-start aborted: machine teardown is not ready")
                    return@launch
                }

                // Cancel Just Lift egg timer when user grabs handles to start next set
                if (params.isJustLift) {
                    cancelJustLiftEggTimer()
                }

                Logger.d { "Issue221: Auto-start timer complete - params.isJustLift=${params.isJustLift}, params.useAutoStart=${params.useAutoStart}" }
                Logger.d { "Issue221: Starting workout with isJustLiftMode=true (auto-start implies Just Lift mode)" }
                if (hasAutoStartAuthority(expectedLease, "auto_start_successor")) {
                    // Issue #1356: auto-start origin — the readiness cue may fire at cable
                    // activation for this start. No emission here: aborted/deferred/rejected
                    // starts discard the intent (never persisted).
                    startWorkout(skipCountdown = true, isJustLiftMode = true, autoStartReadyCue = true)
                }
            } finally {
                if (coordinator.autoStartJob === timerJob) {
                    coordinator.autoStartJob = null
                    coordinator._autoStartCountdown.value = null
                }
            }
        }
    }

    /**
     * #761: auto-start is edge-triggered on handleState. A grab late in a timed Just Lift
     * summary starts a countdown bound to the completed lease; the summary reset retires
     * that lease, the countdown aborts, and the still-held handles never produce a new
     * Grabbed edge. Called only from the Just Lift waiting-for-successor resets (timed
     * summary expiry and manual dismissal of a non-user-stopped completion), so
     * stop/end/skip teardowns never auto-restart a user holding the handles.
     */
    private fun restartJustLiftAutoStartIfHandlesHeld() {
        // Issue #1391: handle auto-start stays suppressed inside the remote set-control window.
        if (isRemoteSetControlHoldActive()) return
        val params = coordinator._workoutParameters.value
        if (!params.isJustLift || !params.useAutoStart) return
        // The detector keeps its last state across an unexpected link drop; never
        // re-arm from a reading that may predate a disconnect.
        if (bleRepository.connectionState.value !is ConnectionState.Connected) return
        if (bleRepository.handleState.value != HandleState.Grabbed) return
        // Any countdown still running was bound to the lease this reset just retired
        // and can never complete. Restart unbound: it only runs while no lease exists.
        cancelAutoStartTimer()
        startAutoStartTimer(expectedLease = null)
    }

    private fun cancelAutoStartTimer() {
        coordinator.autoStartJob?.cancel()
        coordinator.autoStartJob = null
        coordinator._autoStartCountdown.value = null
    }

    // ===== Cleanup =====

    fun cleanup() {
        val currentLease = executionGuard.currentLease
        val pendingTeardownLease = pendingTeardownReadyContinuation.value?.lease
        beforeCleanupGuardCloseForTest?.invoke()
        executionGuard.cancelAllOwnedJobs()
        val restoredOwner = restoredRuntimeOwnerRef.value
        val restoredTimerOwner = restoredRestTimerOwnerRef.value
        afterCleanupDisposalBoundaryForTest?.invoke()
        supersedePendingResetStart()
        resetMachineTeardownOwner.value = null
        currentLease?.let(bodyweightCompletionGate::invalidate)
        currentLease?.let(::clearDangerZoneCountdownOverride)
        val lease = executionGuard.invalidateCurrent(ExecutionInvalidationReason.CLEANUP)
        if (lease != null) {
            discardTeardownReadyContinuation(lease)
            repFreshnessGate.invalidate(lease)
            executionGuard.cancelPresentationJobsFor(lease)
        }
        pendingTeardownLease?.let(::discardTeardownReadyContinuation)
        coordinator._weightAdjustmentRecommendation.value = null
        coordinator.monitorDataCollectionJob?.cancel()
        cancelAutoStartTimer()
        if (restoredOwner != null) {
            revokeRestoredActionAuthorityLocked(restoredOwner.guardOwner)
        } else {
            restoredTimerOwner
                ?.guardOwner
                ?.let(::detachRestoredRestTimerIfOwned)
                ?.cancel()
        }
        coordinator.restTimerJob?.cancel()
        coordinator.restDeadlineElapsedRealtimeMs = null
        cancelJustLiftEggTimer()
        coordinator.bodyweightTimerJob?.cancel()
        coordinator.repEventsCollectionJob?.cancel()
        coordinator.workoutJob?.cancel()
        stopMotionStartDetection()
    }

    private companion object {
        const val TEMPLATE_531_ID = "template_531"

        // F-022: the phase dead-band (mm/s) shared by the set summary, the per-rep
        // biomechanics window and the rep-quality split, so all three split concentric
        // from eccentric the same way.
        //
        // R-16: changing this value recalibrates a load-commanding metric. MCV is a
        // plain average over the samples the dead-band admits, so widening the band
        // raises every rep's MCV, and MCV aggregates into session avgMcvMmS -> the
        // velocity-1RM regression -> the ESTIMATED_1RM scaling baseline. Pre- and
        // post-change rows mix inside that estimator's 28-day window.
        const val VELOCITY_DEAD_BAND_MM_S = 10.0

        // Issue #649: verbal cues are typically <30s; this ceiling covers the cue
        // plus a short post-cue transition window. Exceeding it releases the defer
        // so a racked mid-set handle can end the set normally.
        const val VERBAL_ENCOURAGEMENT_DEFER_WINDOW_MS = 30_000L
    }
}
