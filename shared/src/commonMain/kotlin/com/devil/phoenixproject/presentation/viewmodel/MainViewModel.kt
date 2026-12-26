package com.devil.phoenixproject.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.data.integration.ExternalActivityRepository
import com.devil.phoenixproject.data.integration.HealthIntegration
import com.devil.phoenixproject.data.integration.IntegrationSyncCursorRepository
import com.devil.phoenixproject.data.preferences.CustomEquipmentEdit
import com.devil.phoenixproject.data.preferences.PreferencesManager
import com.devil.phoenixproject.data.preferences.RecentJustLiftExerciseStore
import com.devil.phoenixproject.data.repository.ActiveProfileContext
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeRepository
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeResumeResult
import com.devil.phoenixproject.data.repository.ManualResumeContinuation
import com.devil.phoenixproject.data.repository.AutoStopUiState
import com.devil.phoenixproject.data.repository.BleRepository
import com.devil.phoenixproject.data.repository.CompletedSetRepository
import com.devil.phoenixproject.data.repository.EquipmentRackRepository
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.GamificationRepository
import com.devil.phoenixproject.data.repository.PersonalRecordRepository
import com.devil.phoenixproject.data.repository.ProfileExerciseBaselineRepository
import com.devil.phoenixproject.data.repository.ProfilePreferencesRepository
import com.devil.phoenixproject.data.repository.ProfileRecoveryActivityTracker
import com.devil.phoenixproject.data.repository.ScannedDevice
import com.devil.phoenixproject.data.repository.TrainingCycleRepository
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.repository.VelocityOneRepMaxRepository
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.data.sync.SyncTriggerManager
import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.AppliedRoutineModifier
import com.devil.phoenixproject.domain.model.Badge
import com.devil.phoenixproject.domain.model.BleCompatibilitySetting
import com.devil.phoenixproject.domain.model.BodyweightVariantOption
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.CustomEquipmentPreferences
import com.devil.phoenixproject.domain.model.DropPercentage
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.HapticEvent
import com.devil.phoenixproject.domain.model.PRCelebrationEvent
import com.devil.phoenixproject.domain.model.PersonalRecord
import com.devil.phoenixproject.domain.model.PhoenixModel
import com.devil.phoenixproject.domain.model.RackItem
import com.devil.phoenixproject.domain.model.RackItemBehavior
import com.devil.phoenixproject.domain.model.RackLoadAdjustment
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.RoutineGroup
import com.devil.phoenixproject.domain.model.RoutineLaunchOrigin
import com.devil.phoenixproject.domain.model.SessionBodyweightState
import com.devil.phoenixproject.domain.model.UserPreferences
import com.devil.phoenixproject.domain.model.WeightTextScale
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.usecase.ApplyEquipmentRackLoadUseCase
import com.devil.phoenixproject.domain.usecase.ApplyRoutineModifierUseCase
import com.devil.phoenixproject.domain.usecase.BackfillVelocityOneRepMaxUseCase
import com.devil.phoenixproject.domain.usecase.ComputeVelocityOneRepMaxUseCase
import com.devil.phoenixproject.domain.usecase.CountVelocityOneRepMaxImprovementsUseCase
import com.devil.phoenixproject.domain.usecase.DropSetEligibilityPolicy
import com.devil.phoenixproject.domain.usecase.RecommendWeightAdjustmentUseCase
import com.devil.phoenixproject.domain.usecase.RecordPersonalMvtSampleUseCase
import com.devil.phoenixproject.domain.usecase.RepCounterFromMachine
import com.devil.phoenixproject.domain.usecase.ResolveRoutineWeightsUseCase
import com.devil.phoenixproject.presentation.components.exercisepicker.CompletedExerciseIdsState
import com.devil.phoenixproject.presentation.components.exercisepicker.completedExerciseIdsFromHistory
import com.devil.phoenixproject.presentation.components.exercisepicker.recentJustLiftExerciseIdsFromHistory
import com.devil.phoenixproject.presentation.powerloss.powerLossRuntimeSettingsFor
import com.devil.phoenixproject.presentation.garmin.GarminSessionController
import com.devil.phoenixproject.presentation.garmin.GarminOwnerSnapshot
import com.devil.phoenixproject.presentation.garmin.GarminSessionControllerHolder
import com.devil.phoenixproject.data.sync.PortalTokenStorage
import com.devil.phoenixproject.presentation.manager.WorkoutSaveFailureOffer
import com.devil.phoenixproject.presentation.manager.BleConnectionManager
import com.devil.phoenixproject.presentation.manager.DefaultWorkoutSessionManager
import com.devil.phoenixproject.presentation.manager.GamificationManager
import com.devil.phoenixproject.presentation.manager.HistoryItem
import com.devil.phoenixproject.presentation.manager.HistoryManager
import com.devil.phoenixproject.presentation.manager.JustLiftDefaults
import com.devil.phoenixproject.presentation.manager.MachineTeardownState
import com.devil.phoenixproject.presentation.manager.MachineSafetyCoordinator
import com.devil.phoenixproject.presentation.manager.OldSchoolFastLoadPolicy
import com.devil.phoenixproject.presentation.manager.MachineSafetyHazardIdentity
import com.devil.phoenixproject.presentation.manager.MachineSafetyRecoveryRequestResult
import com.devil.phoenixproject.presentation.manager.MachineSafetyUiState
import com.devil.phoenixproject.presentation.manager.RestActionIdentity
import com.devil.phoenixproject.presentation.manager.FinalRestDecision
import com.devil.phoenixproject.presentation.manager.RestTransitionCommand
import com.devil.phoenixproject.presentation.manager.RoutineResumeDiscardResult
import com.devil.phoenixproject.presentation.manager.RoutineResumeDiscovery
import com.devil.phoenixproject.presentation.manager.RoutineResumeHandle
import com.devil.phoenixproject.presentation.manager.SettingsManager
import com.devil.phoenixproject.presentation.manager.WorkoutServiceController
import com.devil.phoenixproject.presentation.manager.currentProfileTestSoundEvents
import com.devil.phoenixproject.presentation.navigation.NavigationRoutes
import com.devil.phoenixproject.presentation.partner.PartnerSessionController
import com.devil.phoenixproject.util.BackupDestination
import com.devil.phoenixproject.util.BackupStats
import com.devil.phoenixproject.util.BleConstants
import com.devil.phoenixproject.util.DataBackupManager
import kotlin.coroutines.resume
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

// HistoryItem, SingleSessionHistoryItem, GroupedRoutineHistoryItem moved to
// com.devil.phoenixproject.presentation.manager.HistoryManager

data class SettingsGlobalUiState(
    val enableVideoPlayback: Boolean,
    val bleCompatibilityMode: BleCompatibilitySetting,
    val autoBackupEnabled: Boolean,
    val includeRawTelemetryInBackups: Boolean,
    val backupDestination: BackupDestination,
    val language: String,
    val weightTextScale: WeightTextScale,
)

private fun UserPreferences.toSettingsGlobalUiState() = SettingsGlobalUiState(
    enableVideoPlayback = enableVideoPlayback,
    bleCompatibilityMode = bleCompatibilityMode,
    autoBackupEnabled = autoBackupEnabled,
    includeRawTelemetryInBackups = includeRawTelemetryInBackups,
    backupDestination = backupDestination,
    language = language,
    weightTextScale = weightTextScale,
)

internal enum class RoutineResumeRetryAction {
    RESUME,
    DISCARD,
}

internal enum class RoutineResumeEntryPoint {
    DAILY_ROUTINES,
    HOME_CYCLE,
    TRAINING_CYCLES,
}

internal class RoutineResumeActionAuthority(
    val entryPoint: RoutineResumeEntryPoint,
    private val actionToken: Int,
    private val currentToken: () -> Int,
    contextIsCurrent: () -> Boolean,
) {
    private val contextPredicate = contextIsCurrent

    fun tokenIsCurrent(): Boolean = currentToken() == actionToken

    fun contextIsCurrent(): Boolean = contextPredicate()

    fun isCurrent(): Boolean = tokenIsCurrent() && contextIsCurrent()

    suspend fun awaitCurrentPublication(
        load: suspend (publicationStillCurrent: () -> Boolean) -> Boolean,
    ): Boolean {
        if (!isCurrent()) return false
        val loaded = try {
            load(::isCurrent)
        } catch (error: CancellationException) {
            throw error
        } catch (error: com.devil.phoenixproject.presentation.manager.RoutineFlowManager.RecoveryWeightsUnavailableException) {
            throw error
        } catch (_: Exception) {
            false
        }
        return loaded && isCurrent()
    }
}

internal class RoutineResumeOperationGate {
    private var token: Int = 0
    private var job: Job? = null

    val currentToken: Int
        get() = token

    fun launch(
        scope: CoroutineScope,
        block: suspend (actionToken: Int) -> Unit,
    ): Int {
        job?.cancel()
        token += 1
        val actionToken = token
        job = scope.launch { block(actionToken) }
        return actionToken
    }

    fun supersede() {
        job?.cancel()
        job = null
        token += 1
    }
}

internal sealed interface RoutineResumeUiDecision {
    data object NavigateRecoveredSetReady : RoutineResumeUiDecision
    data object ResumeInMemory : RoutineResumeUiDecision
    data object NavigateActiveWorkout : RoutineResumeUiDecision
    data class NavigateManualSetReady(
        val exerciseIndex: Int,
        val setIndex: Int,
        val continuation: ManualResumeContinuation? = null,
    ) : RoutineResumeUiDecision
    data object EnterFreshRoutine : RoutineResumeUiDecision
    data class RetainDialog(val retryAction: RoutineResumeRetryAction) : RoutineResumeUiDecision
    data object DismissDialog : RoutineResumeUiDecision
}

internal sealed interface RoutineResumeUiOperation {
    val handle: RoutineResumeHandle

    data class Resume(override val handle: RoutineResumeHandle) : RoutineResumeUiOperation
    data class Restart(override val handle: RoutineResumeHandle) : RoutineResumeUiOperation
    data class RetryManualLoad(
        override val handle: RoutineResumeHandle.Persisted,
        val exerciseIndex: Int,
        val setIndex: Int,
        val continuation: ManualResumeContinuation? = null,
    ) : RoutineResumeUiOperation
}

internal sealed interface RoutineResumeUiOutcome {
    data object NavigateRecoveredSetReady : RoutineResumeUiOutcome
    data object NavigateActiveWorkout : RoutineResumeUiOutcome
    data object StartAndNavigateActiveWorkout : RoutineResumeUiOutcome
    data class EnterSetReady(val exerciseIndex: Int, val setIndex: Int) : RoutineResumeUiOutcome
    data class EnterDailyOverview(val routine: Routine) : RoutineResumeUiOutcome
    data class RetainDialog(val retryAction: RoutineResumeRetryAction) : RoutineResumeUiOutcome
    data object DismissDialog : RoutineResumeUiOutcome
    data object ConnectionFailed : RoutineResumeUiOutcome
    data class LoadFailed(
        val retryOperation: RoutineResumeUiOperation.RetryManualLoad? = null,
    ) : RoutineResumeUiOutcome
    data class WeightUnavailable(val retryOperation: RoutineResumeUiOperation.RetryManualLoad? = null) : RoutineResumeUiOutcome
    data object StaleNoOp : RoutineResumeUiOutcome
}

internal sealed interface RoutineResumeCompletionDisposition {
    data object IgnoreStaleToken : RoutineResumeCompletionDisposition
    data object UnlockRetainedDialog : RoutineResumeCompletionDisposition
    data class Apply(val outcome: RoutineResumeUiOutcome) : RoutineResumeCompletionDisposition
}

internal fun classifyRoutineResumeCompletion(
    tokenCurrent: Boolean,
    contextCurrent: Boolean,
    outcome: RoutineResumeUiOutcome,
): RoutineResumeCompletionDisposition = when {
    !tokenCurrent -> RoutineResumeCompletionDisposition.IgnoreStaleToken

    !contextCurrent || outcome == RoutineResumeUiOutcome.StaleNoOp ->
        RoutineResumeCompletionDisposition.UnlockRetainedDialog

    else -> RoutineResumeCompletionDisposition.Apply(outcome)
}

internal interface RoutineResumeUiPort {
    suspend fun resume(handle: RoutineResumeHandle): ActiveWorkoutRuntimeResumeResult
    suspend fun discard(handle: RoutineResumeHandle): RoutineResumeDiscardResult
    suspend fun awaitConnection(): Boolean
    fun isInMemoryHandleCurrent(handle: RoutineResumeHandle.InMemory): Boolean
    suspend fun loadDailyRoutine(
        routine: Routine,
        continuation: ManualResumeContinuation?,
        publicationStillCurrent: () -> Boolean,
    ): Boolean
    suspend fun loadCycleRoutine(
        routine: Routine,
        cycleId: String,
        dayNumber: Int,
        continuation: ManualResumeContinuation?,
        publicationStillCurrent: () -> Boolean,
    ): Boolean
}

internal suspend fun runRoutineResumeUiOperation(
    operation: RoutineResumeUiOperation,
    authority: RoutineResumeActionAuthority,
    port: RoutineResumeUiPort,
): RoutineResumeUiOutcome {
    if (!authority.isCurrent()) return RoutineResumeUiOutcome.StaleNoOp
    val decision = when (operation) {
        is RoutineResumeUiOperation.Resume ->
            routineResumeUiDecision(operation.handle, port.resume(operation.handle))

        is RoutineResumeUiOperation.Restart ->
            routineResumeDiscardUiDecision(port.discard(operation.handle))

        is RoutineResumeUiOperation.RetryManualLoad ->
            RoutineResumeUiDecision.NavigateManualSetReady(
                exerciseIndex = operation.exerciseIndex,
                setIndex = operation.setIndex,
                continuation = operation.continuation,
            )
    }
    if (!authority.isCurrent()) return RoutineResumeUiOutcome.StaleNoOp
    return routeRoutineResumeUiDecision(
        handle = operation.handle,
        decision = decision,
        authority = authority,
        port = port,
    )
}

private fun ManualResumeContinuation.matches(handle: RoutineResumeHandle): Boolean =
    handle is RoutineResumeHandle.Persisted && profileId == handle.selectedProfileId &&
        profileId == handle.lookupKey.profileId && routineId == handle.selectedRoutine.id &&
        routineSessionId == handle.lookupKey.routineSessionId

private suspend fun routeRoutineResumeUiDecision(
    handle: RoutineResumeHandle,
    decision: RoutineResumeUiDecision,
    authority: RoutineResumeActionAuthority,
    port: RoutineResumeUiPort,
): RoutineResumeUiOutcome = when (decision) {
    RoutineResumeUiDecision.NavigateRecoveredSetReady -> RoutineResumeUiOutcome.NavigateRecoveredSetReady
    RoutineResumeUiDecision.NavigateActiveWorkout ->
        RoutineResumeUiOutcome.NavigateActiveWorkout

    is RoutineResumeUiDecision.NavigateManualSetReady -> {
        val continuation = decision.continuation
        if (continuation != null && !continuation.matches(handle)) return RoutineResumeUiOutcome.DismissDialog
        val loaded = try { when (authority.entryPoint) {
            RoutineResumeEntryPoint.DAILY_ROUTINES -> authority.awaitCurrentPublication { stillCurrent ->
                port.loadDailyRoutine(handle.selectedRoutine, continuation, stillCurrent)
            }

            RoutineResumeEntryPoint.HOME_CYCLE,
            RoutineResumeEntryPoint.TRAINING_CYCLES,
            -> {
                val cycleId = handle.cycleId?.takeIf(String::isNotBlank)
                val dayNumber = handle.cycleDayNumber?.takeIf { it > 0 }
                if (cycleId == null || dayNumber == null) {
                    return if (authority.isCurrent()) {
                        RoutineResumeUiOutcome.DismissDialog
                    } else {
                        RoutineResumeUiOutcome.StaleNoOp
                    }
                }
                authority.awaitCurrentPublication { stillCurrent ->
                    port.loadCycleRoutine(
                        routine = handle.selectedRoutine,
                        cycleId = cycleId,
                        dayNumber = dayNumber,
                        continuation = continuation,
                        publicationStillCurrent = stillCurrent,
                    )
                }
            }
        } } catch (_: com.devil.phoenixproject.presentation.manager.RoutineFlowManager.RecoveryWeightsUnavailableException) {
            return if (!authority.isCurrent()) RoutineResumeUiOutcome.StaleNoOp else RoutineResumeUiOutcome.WeightUnavailable(
                (handle as? RoutineResumeHandle.Persisted)?.let {
                    RoutineResumeUiOperation.RetryManualLoad(it, decision.exerciseIndex, decision.setIndex, continuation)
                },
            )
        }
        when {
            !authority.isCurrent() -> RoutineResumeUiOutcome.StaleNoOp

            !loaded -> RoutineResumeUiOutcome.LoadFailed(
                retryOperation = (handle as? RoutineResumeHandle.Persisted)?.let { persisted ->
                    RoutineResumeUiOperation.RetryManualLoad(
                        handle = persisted,
                        exerciseIndex = decision.exerciseIndex,
                        setIndex = decision.setIndex,
                        continuation = continuation,
                    )
                },
            )

            else -> RoutineResumeUiOutcome.EnterSetReady(decision.exerciseIndex, decision.setIndex)
        }
    }

    RoutineResumeUiDecision.ResumeInMemory -> {
        val inMemory = handle as? RoutineResumeHandle.InMemory
            ?: return RoutineResumeUiOutcome.DismissDialog
        if (!port.isInMemoryHandleCurrent(inMemory)) {
            return RoutineResumeUiOutcome.DismissDialog
        }
        val connected = port.awaitConnection()
        when {
            !authority.isCurrent() -> RoutineResumeUiOutcome.StaleNoOp

            !port.isInMemoryHandleCurrent(inMemory) -> RoutineResumeUiOutcome.DismissDialog

            !connected -> RoutineResumeUiOutcome.ConnectionFailed

            authority.entryPoint == RoutineResumeEntryPoint.DAILY_ROUTINES ->
                RoutineResumeUiOutcome.StartAndNavigateActiveWorkout

            else -> RoutineResumeUiOutcome.EnterSetReady(inMemory.exerciseIndex, inMemory.setIndex)
        }
    }

    RoutineResumeUiDecision.EnterFreshRoutine -> enterFreshRoutineFromResume(
        handle = handle,
        authority = authority,
        port = port,
    )

    is RoutineResumeUiDecision.RetainDialog ->
        RoutineResumeUiOutcome.RetainDialog(decision.retryAction)

    RoutineResumeUiDecision.DismissDialog -> RoutineResumeUiOutcome.DismissDialog
}

private suspend fun enterFreshRoutineFromResume(
    handle: RoutineResumeHandle,
    authority: RoutineResumeActionAuthority,
    port: RoutineResumeUiPort,
): RoutineResumeUiOutcome {
    if (!authority.isCurrent()) return RoutineResumeUiOutcome.StaleNoOp
    if (authority.entryPoint == RoutineResumeEntryPoint.DAILY_ROUTINES) {
        return RoutineResumeUiOutcome.EnterDailyOverview(handle.selectedRoutine)
    }
    return runFreshCycleUiOperation(
        routine = handle.selectedRoutine,
        cycleId = handle.cycleId,
        dayNumber = handle.cycleDayNumber,
        authority = authority,
        port = port,
    )
}

internal suspend fun runFreshCycleUiOperation(
    routine: Routine,
    cycleId: String?,
    dayNumber: Int?,
    authority: RoutineResumeActionAuthority,
    port: RoutineResumeUiPort,
): RoutineResumeUiOutcome {
    if (!authority.isCurrent()) return RoutineResumeUiOutcome.StaleNoOp
    if (authority.entryPoint == RoutineResumeEntryPoint.DAILY_ROUTINES) {
        return RoutineResumeUiOutcome.DismissDialog
    }
    val exactCycleId = cycleId?.takeIf(String::isNotBlank)
        ?: return RoutineResumeUiOutcome.DismissDialog
    val exactDayNumber = dayNumber?.takeIf { it > 0 }
        ?: return RoutineResumeUiOutcome.DismissDialog
    val connected = port.awaitConnection()
    if (!authority.isCurrent()) return RoutineResumeUiOutcome.StaleNoOp
    if (!connected) return RoutineResumeUiOutcome.ConnectionFailed
    val loaded = try {
        authority.awaitCurrentPublication { stillCurrent ->
            port.loadCycleRoutine(
                routine = routine,
                cycleId = exactCycleId,
                dayNumber = exactDayNumber,
                continuation = null,
                publicationStillCurrent = stillCurrent,
            )
        }
    } catch (_: com.devil.phoenixproject.presentation.manager.RoutineFlowManager.RecoveryWeightsUnavailableException) {
        return if (authority.isCurrent()) RoutineResumeUiOutcome.WeightUnavailable() else RoutineResumeUiOutcome.StaleNoOp
    }
    return when {
        !authority.isCurrent() -> RoutineResumeUiOutcome.StaleNoOp
        !loaded -> RoutineResumeUiOutcome.LoadFailed()
        else -> RoutineResumeUiOutcome.EnterSetReady(0, 0)
    }
}

internal fun routineResumeUiDecision(
    handle: RoutineResumeHandle,
    result: ActiveWorkoutRuntimeResumeResult,
): RoutineResumeUiDecision = when (result) {
    ActiveWorkoutRuntimeResumeResult.RestoredSetReady -> if (handle is RoutineResumeHandle.Persisted) {
        RoutineResumeUiDecision.NavigateRecoveredSetReady
    } else RoutineResumeUiDecision.DismissDialog
    ActiveWorkoutRuntimeResumeResult.RestoredRest ->
        if (handle is RoutineResumeHandle.Persisted) {
            RoutineResumeUiDecision.NavigateActiveWorkout
        } else {
            RoutineResumeUiDecision.DismissDialog
        }

    is ActiveWorkoutRuntimeResumeResult.ManualSetReady ->
        if (handle is RoutineResumeHandle.Persisted) {
            RoutineResumeUiDecision.NavigateManualSetReady(
                exerciseIndex = result.exerciseIndex,
                setIndex = result.setIndex,
                continuation = result.continuation,
            )
        } else {
            RoutineResumeUiDecision.DismissDialog
        }

    ActiveWorkoutRuntimeResumeResult.FreshStart ->
        if (handle is RoutineResumeHandle.Persisted) {
            RoutineResumeUiDecision.EnterFreshRoutine
        } else {
            RoutineResumeUiDecision.DismissDialog
        }

    ActiveWorkoutRuntimeResumeResult.Missing -> when (handle) {
        is RoutineResumeHandle.InMemory -> RoutineResumeUiDecision.ResumeInMemory
        is RoutineResumeHandle.Persisted -> RoutineResumeUiDecision.EnterFreshRoutine
    }

    ActiveWorkoutRuntimeResumeResult.RetryableFailure ->
        RoutineResumeUiDecision.RetainDialog(RoutineResumeRetryAction.RESUME)

    ActiveWorkoutRuntimeResumeResult.Superseded -> RoutineResumeUiDecision.DismissDialog
}

internal fun routineResumeDiscardUiDecision(
    result: RoutineResumeDiscardResult,
): RoutineResumeUiDecision = when (result) {
    RoutineResumeDiscardResult.Discarded,
    RoutineResumeDiscardResult.Missing,
    -> RoutineResumeUiDecision.EnterFreshRoutine

    RoutineResumeDiscardResult.RetryableFailure ->
        RoutineResumeUiDecision.RetainDialog(RoutineResumeRetryAction.DISCARD)

    RoutineResumeDiscardResult.Superseded -> RoutineResumeUiDecision.DismissDialog
}

class MainViewModel(
    private val bleRepository: BleRepository,
    // Issue #1522: true only for phone composition (Android/iOS); TV keeps the default.
    private val finalRestAddExerciseEnabled: Boolean = false,
    val workoutRepository: WorkoutRepository,
    val exerciseRepository: ExerciseRepository,
    val personalRecordRepository: PersonalRecordRepository,
    private val profileExerciseBaselineRepository: ProfileExerciseBaselineRepository,
    private val repCounter: RepCounterFromMachine,
    private val preferencesManager: PreferencesManager,
    private val gamificationRepository: GamificationRepository,
    private val trainingCycleRepository: TrainingCycleRepository,
    private val completedSetRepository: CompletedSetRepository,
    private val activeWorkoutRuntimeRepository: ActiveWorkoutRuntimeRepository,
    private val dropSetEligibilityPolicy: DropSetEligibilityPolicy,
    private val syncTriggerManager: SyncTriggerManager? = null,
    private val resolveWeightsUseCase: ResolveRoutineWeightsUseCase,
    private val recommendWeightAdjustmentUseCase: RecommendWeightAdjustmentUseCase,
    private val equipmentRackRepository: EquipmentRackRepository,
    private val applyEquipmentRackLoadUseCase: ApplyEquipmentRackLoadUseCase,
    private val dataBackupManager: DataBackupManager,
    private val userProfileRepository: UserProfileRepository,
    private val healthIntegration: HealthIntegration? = null,
    private val externalActivityRepository: ExternalActivityRepository? = null,
    private val workoutServiceController: WorkoutServiceController,
    private val healthExportCursorRepository: IntegrationSyncCursorRepository? = null,
    // Velocity-based 1RM (issue #517): computed via GamificationManager's post-save hook.
    private val computeVelocityOneRepMaxUseCase: ComputeVelocityOneRepMaxUseCase,
    private val recordPersonalMvtSampleUseCase: RecordPersonalMvtSampleUseCase,
    // Used by the post-save velocity-1RM badge check and the default ApplyRoutineModifierUseCase.
    // ExerciseDetailScreen resolves 1RM through ResolveCurrentOneRepMaxUseCase, not this repository.
    private val velocityOneRepMaxRepository: VelocityOneRepMaxRepository,
    // Issue #882: placed after velocityOneRepMaxRepository so the default can delegate
    // baseline lookup to the canonical ResolveRoutineScalingBaselineUseCase.
    private val applyRoutineModifierUseCase: ApplyRoutineModifierUseCase =
        ApplyRoutineModifierUseCase(
            personalRecordRepository,
            profileExerciseBaselineRepository,
            velocityOneRepMaxRepository,
            completedSetRepository,
        ),
    private val countVelocityOneRepMaxImprovementsUseCase: CountVelocityOneRepMaxImprovementsUseCase,
    // Issue #517: one-time startup backfill of velocity-1RM estimates for historical data.
    private val backfillVelocityOneRepMaxUseCase: BackfillVelocityOneRepMaxUseCase,
    internal val machineSafetyCoordinator: MachineSafetyCoordinator,
    private val profileRecoveryActivityTracker: ProfileRecoveryActivityTracker? = null,
    private val recentJustLiftExerciseStore: RecentJustLiftExerciseStore? = null,
    val hrmBleManager: HrmBleManager? = null,
    private val biomechanicsDispatcher: CoroutineDispatcher = Dispatchers.Default,
    // Issue #1428: a partner's own body weight for their bodyweight sets.
    private val profilePreferencesRepository: ProfilePreferencesRepository? = null,
    private val routineEffortStore: com.devil.phoenixproject.data.preferences.SettingsRoutineEffortPreferenceStore? = null,
    val routineEffortCompletion: com.devil.phoenixproject.presentation.manager.RoutineEffortCompletion? = null,
    private val oldSchoolFastLoadPolicy: OldSchoolFastLoadPolicy = OldSchoolFastLoadPolicy(false),
) : ViewModel() {

    // Shared haptic events flow - created here, passed to both GamificationManager and WorkoutSessionManager
    private val _hapticEvents = MutableSharedFlow<HapticEvent>(
        extraBufferCapacity = 32,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.SUSPEND,
    )

    // === Phase 1b: SettingsManager (extracted from this class) ===
    private val settingsManager = SettingsManager(preferencesManager, userProfileRepository, viewModelScope, routineEffortStore)
    val routineEffortSelection get() = settingsManager.routineEffortSelection
    fun setRoutineEffortMode(profileId: String, mode: com.devil.phoenixproject.data.preferences.RoutineEffortMode) =
        settingsManager.setRoutineEffortMode(mode, profileId)

    // === Phase 1a: HistoryManager (extracted from this class) ===
    val historyManager = HistoryManager(workoutRepository, personalRecordRepository, userProfileRepository, viewModelScope)

    // Active profile id for profile-scoped reads on SingleExerciseScreen, RoutineEditorScreen,
    // and SetReadyScreen. ExerciseDetailScreen uses the assessment profile id instead.
    val activeProfileId: StateFlow<String> =
        userProfileRepository.activeProfile
            .map { it?.id ?: "default" }
            .stateIn(viewModelScope, SharingStarted.Eagerly, "default")

    /**
     * Issue #1227: the active profile's custom-equipment document. Empty document while the
     * profile is SWITCHING so a screen can never show another profile's entries (signoff B3).
     * Derived from the Ready context, which republishes after every preference write.
     */
    val customEquipment: StateFlow<CustomEquipmentPreferences> =
        userProfileRepository.activeProfileContext
            .map { context ->
                when (context) {
                    is ActiveProfileContext.Ready -> context.preferences.customEquipment.value
                    is ActiveProfileContext.Switching -> CustomEquipmentPreferences()
                }
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, CustomEquipmentPreferences())

    /** Issue #1227: TOKEN -> LABEL overlay for the picker surfaces, from [customEquipment]. */
    val customEquipmentOverlay: StateFlow<Map<String, String>> =
        customEquipment
            .map { document -> document.items.associate { it.token to it.label } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /**
     * Issue #1227: apply [edit] to the stored custom-equipment list of [profileId]. The edit
     * runs against the latest list under the profile lock, so a sync pull or another edit
     * landing first is never overwritten, and an edit begun under one profile is rejected
     * (StaleProfileContextException) after a profile switch (signoff B3).
     */
    suspend fun editCustomEquipment(profileId: String, edit: CustomEquipmentEdit) {
        userProfileRepository.mutateCustomEquipment(profileId, edit::applyTo)
    }

    /**
     * Picker-safe completed IDs.  The tag and loading sentinel prevent a picker from ever
     * using a prior profile's history during an active-profile transition.
     */
    val completedExerciseIdsState: StateFlow<CompletedExerciseIdsState> =
        userProfileRepository.activeProfileContext
            .flatMapLatest { context ->
                when (context) {
                    is ActiveProfileContext.Switching -> flowOf(
                        CompletedExerciseIdsState(
                            profileId = context.targetProfileId,
                            isLoading = true,
                        ),
                    )

                    is ActiveProfileContext.Ready ->
                        workoutRepository.getHistoryVisibleSessions(context.profile.id)
                            .map { sessions ->
                                CompletedExerciseIdsState(
                                    profileId = context.profile.id,
                                    ids = completedExerciseIdsFromHistory(sessions),
                                    isLoading = false,
                                )
                            }
                            .onStart {
                                emit(
                                    CompletedExerciseIdsState(
                                        profileId = context.profile.id,
                                        isLoading = true,
                                    ),
                                )
                            }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = CompletedExerciseIdsState(profileId = null, isLoading = true),
            )

    /**
     * The active profile's exercises most recently used to tag Just Lift sets, newest first
     * (#850). Empty while the profile is switching, so the picker never shows another
     * profile's list. A profile without a stored list is seeded once from its history, as soon
     * as that history holds a tagged Just Lift set.
     */
    val recentJustLiftExerciseIds: StateFlow<List<String>> =
        userProfileRepository.activeProfileContext
            .flatMapLatest { context ->
                val store = recentJustLiftExerciseStore
                when {
                    store == null || context !is ActiveProfileContext.Ready -> flowOf(emptyList())
                    else -> flow {
                        val profileId = context.profile.id
                        if (!store.hasEntry(profileId)) {
                            // Seed from the first history holding a tagged Just Lift set. An empty
                            // history is not stored, so sessions a first sync pulls in later still
                            // seed the list; a tag recorded meanwhile creates it and ends the wait.
                            combine(
                                store.observe(profileId),
                                workoutRepository.getHistoryVisibleSessions(profileId),
                            ) { _, sessions -> recentJustLiftExerciseIdsFromHistory(sessions) }
                                .first { seed -> seed.isNotEmpty() || store.hasEntry(profileId) }
                                .let { seed -> if (seed.isNotEmpty()) store.initializeIfAbsent(profileId, seed) }
                        }
                        emitAll(store.observe(profileId))
                    }.catch { error ->
                        // Only this profile's list is lost; later profile switches still load.
                        Logger.e(error) { "Failed to load recent Just Lift exercises" }
                        emit(emptyList())
                    }
                }
            }
            .stateIn(
                scope = viewModelScope,
                // Drop the cached list when collection stops: a profile switch made while no
                // screen collects must not replay the previous profile's list on return.
                started = SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0),
                initialValue = emptyList(),
            )

    // === Phase 2b: GamificationManager (extracted from this class) ===
    private val gamificationManager: GamificationManager = GamificationManager(
        gamificationRepository,
        personalRecordRepository,
        exerciseRepository,
        _hapticEvents,
        viewModelScope,
        settingsManager.gamificationEnabled,
        // Velocity-based 1RM post-save hook (issue #517): capture personalized-MVT sample then
        // recompute the velocity-1RM estimate for the just-saved exercise.
        onPostSaveComputed = { exId, profile, mcv ->
            mcv?.let { v ->
                exerciseRepository.getExerciseById(exId)?.let { ex ->
                    recordPersonalMvtSampleUseCase(exId, profile, ex.name, ex.muscleGroups, v)
                }
            }
            computeVelocityOneRepMaxUseCase(exId, profile, com.devil.phoenixproject.domain.model.currentTimeMillis())
            val improvements = countVelocityOneRepMaxImprovementsUseCase(
                velocityOneRepMaxRepository.getAllPassing(profile),
            )
            gamificationManager.checkVelocityOneRepMaxBadges(improvements, profile)
        },
    )

    // === Phase 3: WorkoutSessionManager (extracted from this class) ===
    val workoutSessionManager = DefaultWorkoutSessionManager(
        bleRepository = bleRepository,
        finalRestAddExerciseEnabled = finalRestAddExerciseEnabled,
        workoutRepository = workoutRepository,
        exerciseRepository = exerciseRepository,
        personalRecordRepository = personalRecordRepository,
        profileExerciseBaselineRepository = profileExerciseBaselineRepository,
        repCounter = repCounter,
        preferencesManager = preferencesManager,
        gamificationManager = gamificationManager,
        trainingCycleRepository = trainingCycleRepository,
        completedSetRepository = completedSetRepository,
        activeWorkoutRuntimeRepository = activeWorkoutRuntimeRepository,
        dropSetEligibilityPolicy = dropSetEligibilityPolicy,
        syncTriggerManager = syncTriggerManager,
        resolveWeightsUseCase = resolveWeightsUseCase,
        applyRoutineModifierUseCase = applyRoutineModifierUseCase,
        recommendWeightAdjustmentUseCase = recommendWeightAdjustmentUseCase,
        equipmentRackRepository = equipmentRackRepository,
        applyEquipmentRackLoadUseCase = applyEquipmentRackLoadUseCase,
        settingsManager = settingsManager,
        dataBackupManager = dataBackupManager,
        userProfileRepository = userProfileRepository,
        healthIntegration = healthIntegration,
        externalActivityRepository = externalActivityRepository,
        healthExportCursorRepository = healthExportCursorRepository,
        workoutServiceController = workoutServiceController,
        scope = viewModelScope,
        _hapticEvents = _hapticEvents,
        machineSafetyCoordinator = machineSafetyCoordinator,
        profileRecoveryActivityTracker = profileRecoveryActivityTracker,
        recentJustLiftExerciseStore = recentJustLiftExerciseStore,
        hrmBleManager = hrmBleManager,
        biomechanicsDispatcher = biomechanicsDispatcher,
        oldSchoolFastLoadPolicy = oldSchoolFastLoadPolicy,
    ).also { it.routineFlowManager.routineEffortCompletion = routineEffortCompletion }

    /** Issue #1428: the partner workout running on top of the routine engine, if any. */
    internal val partnerSession = PartnerSessionController(
        session = workoutSessionManager,
        userProfileRepository = userProfileRepository,
        workoutRepository = workoutRepository,
        scope = viewModelScope,
        syncTriggerManager = syncTriggerManager,
        bodyWeightKgFor = { profileId -> profilePreferencesRepository?.let { it.get(profileId).core.value.bodyWeightKg } },
    )

    // === Phase 2a: BleConnectionManager (extracted from this class) ===
    // Must be after workoutSessionManager since it implements WorkoutStateProvider
    // BLE errors flow one-way via coordinator.bleErrorEvents (no circular dependency)
    val bleConnectionManager = BleConnectionManager(
        bleRepository,
        settingsManager,
        workoutSessionManager,
        workoutSessionManager.coordinator.bleErrorEvents,
        viewModelScope,
    )

    // === Issue #1391 packet B2: Garmin watch-controls controller ===
    // Composed here because the single session manager lives in this ViewModel
    // (integration-model.md §5: existing V owns composition). The phone UI resolves the
    // controller from Koin via GarminSessionControllerHolder (PresentationModule), so
    // exactly one controller is bound to exactly one session manager. Composition is
    // best-effort: environments without Koin (tests) simply leave the holder empty.
    private var garminHolder: GarminSessionControllerHolder? = null
    val garminSessionController: GarminSessionController? = runCatching {
        val koin = org.koin.mp.KoinPlatform.getKoin()
        val holder = koin.get<GarminSessionControllerHolder>()
        val tokens = koin.get<PortalTokenStorage>()
        val recovery = requireNotNull(profileRecoveryActivityTracker)
        var lastContext: ActiveProfileContext? = null
        var profileGeneration = 0L
        holder.controller?.dispose()
        holder.controller = null
        val controller = GarminSessionController(
            transport = koin.get<com.devil.phoenixproject.data.garmin.GarminCompanionTransport>(),
            preferences = koin.get<com.devil.phoenixproject.data.garmin.GarminControlPreferences>(),
            session = workoutSessionManager,
            scope = viewModelScope,
            readOwner = {
                val context = userProfileRepository.activeProfileContext.value
                if (context !== lastContext) {
                    lastContext = context
                    profileGeneration++
                }
                val profile = (context as? ActiveProfileContext.Ready)?.profile
                val user = tokens.currentUser.value?.id
                val ready = !recovery.activity.value.recoveryReserved &&
                    tokens.isAuthenticated.value == (user != null) &&
                    (profile?.supabaseUserId == null || profile.supabaseUserId == user)
                GarminOwnerSnapshot(tokens.authGeneration(), profile?.id?.takeIf { ready }, profileGeneration)
            },
        )
        garminHolder = holder
        holder.controller = controller
        viewModelScope.launch {
            combine(tokens.currentUser, tokens.isAuthenticated, userProfileRepository.activeProfileContext, recovery.activity) {
                _, _, _, _ -> Unit
            }.collect { controller.refreshOwnerAuthority() }
        }
        controller
    }.getOrNull()

    // ===== Workout State Delegation =====

    val workoutState: StateFlow<WorkoutState> get() = workoutSessionManager.coordinator.workoutState

    /** Issue #1392: live power-loss HUD facts for the active-workout HUD panel (ui-spec §4). */
    val powerLossHud: StateFlow<com.devil.phoenixproject.domain.powerloss.PowerLossHudState>
        get() = workoutSessionManager.coordinator.powerLossHud

    val machineTeardownState: StateFlow<MachineTeardownState>
        get() = workoutSessionManager.machineTeardownState
    val isWorkoutActive: Boolean get() = workoutSessionManager.coordinator.isWorkoutActive
    val routineFlowState: StateFlow<RoutineFlowState> get() = workoutSessionManager.coordinator.routineFlowState

    /** Issue #348: Session-scoped flag covering active sets AND between-set routine screens */
    val isInWorkoutSession get() = workoutSessionManager.coordinator.isInWorkoutSession

    /** Live, synchronous read of [isInWorkoutSession] for the profile-switch guard. */
    init {
        // Issue #1425 I3: the telemetry-compaction G0 guard resolves the live session signal
        // lazily; WorkoutCoordinator is owned here and is not reachable from Koin.
        com.devil.phoenixproject.data.maintenance.WorkoutSessionGuardBinding.bind(::isInWorkoutSessionNow)
    }

    fun isInWorkoutSessionNow(): Boolean = workoutSessionManager.coordinator.isInWorkoutSessionNow()
    val currentMetric: StateFlow<WorkoutMetric?> get() = workoutSessionManager.coordinator.currentMetric
    val currentHeuristicKgMax: StateFlow<Float> get() = workoutSessionManager.coordinator.currentHeuristicKgMax
    val loadBaselineA: StateFlow<Float> get() = workoutSessionManager.coordinator.loadBaselineA
    val loadBaselineB: StateFlow<Float> get() = workoutSessionManager.coordinator.loadBaselineB
    val workoutParameters: StateFlow<WorkoutParameters> get() = workoutSessionManager.coordinator.workoutParameters
    val rackItems get() = equipmentRackRepository.rackItems
    val activeRackItemIds: StateFlow<List<String>> get() = workoutSessionManager.coordinator.activeRackItemIds
    val activeRackBehaviorOverrides: StateFlow<Map<String, RackItemBehavior>> get() = workoutSessionManager.coordinator.activeRackBehaviorOverrides
    val currentRackLoadAdjustment: StateFlow<RackLoadAdjustment> get() = workoutSessionManager.coordinator.currentRackLoadAdjustment
    val repCount: StateFlow<RepCount> get() = workoutSessionManager.coordinator.repCount
    val timedExerciseRemainingSeconds: StateFlow<Int?> get() = workoutSessionManager.coordinator.timedExerciseRemainingSeconds
    val repRanges: StateFlow<com.devil.phoenixproject.domain.usecase.RepRanges?> get() = workoutSessionManager.coordinator.repRanges
    val autoStopState: StateFlow<AutoStopUiState> get() = workoutSessionManager.coordinator.autoStopState
    val autoStartCountdown: StateFlow<Int?> get() = workoutSessionManager.coordinator.autoStartCountdown
    val oldSchoolFastLoadAvailable: Boolean get() = oldSchoolFastLoadPolicy.enabled
    val oldSchoolFastLoadReview get() = workoutSessionManager.oldSchoolFastLoadReview
    fun armOldSchoolFastLoad() = workoutSessionManager.armOldSchoolFastLoad()
    fun cancelOldSchoolFastLoad(token: Long? = null) = workoutSessionManager.cancelOldSchoolFastLoad(token)
    fun confirmOldSchoolFastLoad(token: Long) = workoutSessionManager.confirmOldSchoolFastLoad(token)
    val hapticEvents: SharedFlow<HapticEvent> get() = workoutSessionManager.coordinator.hapticEvents
    val userFeedbackEvents: SharedFlow<String> get() = workoutSessionManager.coordinator.userFeedbackEvents

    /**
     * KD-9: "the command was capped" notice, held as state so the screen that shows it can
     * arrive after the command was sent (Just Lift skips the countdown). Drained by the
     * screen that displays it.
     */
    val commandLimitNotice: StateFlow<String?> get() = workoutSessionManager.coordinator.commandLimitNotice

    fun consumeCommandLimitNotice() = workoutSessionManager.coordinator.consumeCommandLimitNotice()

    /**
     * The offer as a distinct value per publication, so a Retry that fails again is
     * shown again. The Retry snackbar keys on this.
     */
    val workoutSaveFailureOffer: StateFlow<WorkoutSaveFailureOffer?> get() = workoutSessionManager.coordinator.workoutSaveFailureOffer

    /**
     * Retry the failed commit of [sessionId]. Returns false when the retained
     * snapshot is gone or another attempt already owns it — there is then
     * nothing left to retry. The offer is dropped either way.
     */
    fun retryWorkoutSave(sessionId: String): Boolean {
        dismissWorkoutSaveFailure(sessionId)
        return workoutSessionManager.activeSessionEngine.retryWorkoutExitPersistence(sessionId)
    }

    /** Drop the save-failure offer for [sessionId] without retrying. */
    fun dismissWorkoutSaveFailure(sessionId: String) {
        workoutSessionManager.coordinator.withdrawWorkoutSaveFailure(sessionId)
    }

    val routines: StateFlow<List<Routine>> get() = workoutSessionManager.coordinator.routines
    val routineGroups: StateFlow<List<RoutineGroup>> get() = workoutSessionManager.coordinator.routineGroups
    val loadedRoutine: StateFlow<Routine?> get() = workoutSessionManager.coordinator.loadedRoutine
    val currentExerciseIndex: StateFlow<Int> get() = workoutSessionManager.coordinator.currentExerciseIndex
    val currentSetIndex: StateFlow<Int> get() = workoutSessionManager.coordinator.currentSetIndex
    val skippedExercises: StateFlow<Set<Int>> get() = workoutSessionManager.coordinator.skippedExercises
    val completedExercises: StateFlow<Set<Int>> get() = workoutSessionManager.coordinator.completedExercises
    val isCurrentExerciseBodyweight: StateFlow<Boolean> get() = workoutSessionManager.coordinator.isCurrentExerciseBodyweight
    val selectedBodyweightVariants: StateFlow<Map<String, BodyweightVariantOption>> get() = workoutSessionManager.selectedBodyweightVariants
    val sessionBodyweightState: StateFlow<SessionBodyweightState> get() = workoutSessionManager.sessionBodyweightState
    val resolvedBodyWeightKg: Float get() = workoutSessionManager.resolvedBodyWeightKg()
    val latestRepQuality get() = workoutSessionManager.coordinator.latestRepQuality
    val latestBiomechanicsResult get() = workoutSessionManager.coordinator.latestBiomechanicsResult
    val motionStartHoldProgress: StateFlow<Float?> get() = workoutSessionManager.coordinator.motionStartHoldProgress
    val justLiftRestCountdown: StateFlow<Int?> get() = workoutSessionManager.coordinator.justLiftRestCountdown
    val cycleDayCompletionEvent get() = workoutSessionManager.coordinator.cycleDayCompletionEvent
    fun clearCycleDayCompletionEvent() = workoutSessionManager.clearCycleDayCompletionEvent()

    suspend fun tagJustLiftSessionExercise(sessionId: String, exercise: Exercise, isAmrap: Boolean) = workoutSessionManager.tagJustLiftSessionExercise(sessionId, exercise, isAmrap)

    suspend fun clearJustLiftSessionExercise(sessionId: String) = workoutSessionManager.clearJustLiftSessionExercise(sessionId)

    // ===== BLE Connection Delegation =====

    val connectionState: StateFlow<ConnectionState> get() = bleConnectionManager.connectionState
    val scannedDevices: StateFlow<List<ScannedDevice>> get() = bleConnectionManager.scannedDevices
    val connectionError: StateFlow<String?> get() = bleConnectionManager.connectionError
    val connectionLostDuringWorkout: StateFlow<Boolean> get() = bleConnectionManager.connectionLostDuringWorkout
    val machineSafetyUiState: StateFlow<MachineSafetyUiState> = machineSafetyCoordinator.uiState
    val machineSafetyRecoveryInProgress: StateFlow<Boolean> = machineSafetyCoordinator.recoveryInProgress

    fun startScanning() = bleConnectionManager.startScanning()
    fun stopScanning() = bleConnectionManager.stopScanning()
    fun cancelScanOrConnection() {
        if (!machineSafetyRecoveryInProgress.value) bleConnectionManager.cancelScanOrConnection()
    }
    fun connectToDevice(deviceAddress: String) = bleConnectionManager.connectToDevice(deviceAddress)
    fun connectToDevice(device: ScannedDevice) = bleConnectionManager.connectToDevice(device)
    fun disconnect() = bleConnectionManager.disconnect()
    fun clearConnectionError() = bleConnectionManager.clearConnectionError()
    fun dismissConnectionLostAlert() = bleConnectionManager.dismissConnectionLostAlert()
    fun dismissMachineSafetyWarning() {
        viewModelScope.launch { machineSafetyCoordinator.hideTemporarily() }
    }
    fun requestMachineSafetyRecovery(identity: MachineSafetyHazardIdentity?) {
        viewModelScope.launch {
            val requestedIdentity = identity ?: run {
                machineSafetyCoordinator.surfaceStoredHazard()
                (machineSafetyCoordinator.uiState.value as? MachineSafetyUiState.Visible)?.identity
            }
            val result = if (requestedIdentity == null) {
                MachineSafetyRecoveryRequestResult.NO_VISIBLE_HAZARD
            } else {
                machineSafetyCoordinator.requestReleaseRecovery(requestedIdentity)
            }
            when (result) {
                MachineSafetyRecoveryRequestResult.NO_VISIBLE_HAZARD ->
                    workoutSessionManager.coordinator._userFeedbackEvents.tryEmit(
                        "No stored machine recovery was found. Confirm the machine is unloaded before starting again.",
                    )
                MachineSafetyRecoveryRequestResult.STALE_HAZARD ->
                    workoutSessionManager.coordinator._userFeedbackEvents.tryEmit(
                        "The machine safety warning changed. Review it and try again.",
                    )
                MachineSafetyRecoveryRequestResult.STARTED,
                MachineSafetyRecoveryRequestResult.ALREADY_IN_PROGRESS -> Unit
            }
        }
    }
    fun acknowledgeMachineSafetyUnloaded(identity: MachineSafetyHazardIdentity) {
        viewModelScope.launch { machineSafetyCoordinator.acknowledgeUnloaded(identity) }
    }
    fun ensureConnection(onConnected: () -> Unit, onFailed: () -> Unit = {}) = bleConnectionManager.ensureConnection(onConnected, onFailed)
    fun cancelConnection() = bleConnectionManager.cancelConnection()

    // ===== History Delegation =====

    val workoutHistory: StateFlow<List<WorkoutSession>> get() = historyManager.workoutHistory
    val allWorkoutSessions: StateFlow<List<WorkoutSession>> get() = historyManager.allWorkoutSessions
    val fullHistoryState get() = historyManager.fullHistoryState
    fun retryFullHistory() = historyManager.retryFullHistory()

    /**
     * Recent sessions for a specific exercise, filtered by profile.
     * Returns the latest [limit] sessions sorted by timestamp descending.
     * Used by ExerciseQuickHistoryCard in SetReadyScreen.
     */
    fun recentSessionsForExercise(
        exerciseId: String?,
        profileId: String?,
        limit: Int = 5,
    ): StateFlow<List<WorkoutSession>> = historyManager.allWorkoutSessions
        .map { sessions ->
            if (profileId == null || exerciseId == null) {
                emptyList()
            } else {
                sessions
                    .filter { it.profileId == profileId && it.exerciseId == exerciseId }
                    .filter { it.workingReps > 0 || it.totalReps > 0 }
                    .sortedWith(
                        compareByDescending<WorkoutSession> { it.timestamp }
                            .thenByDescending { it.id },
                    )
                    .take(limit)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val groupedWorkoutHistory: StateFlow<List<HistoryItem>> get() = historyManager.groupedWorkoutHistory
    val isHistoryLoading: StateFlow<Boolean> get() = historyManager.isHistoryLoading
    val allPersonalRecords: StateFlow<List<PersonalRecord>> get() = historyManager.allPersonalRecords

    val workoutStreak: StateFlow<Int?> get() = historyManager.workoutStreak
    fun deleteWorkout(sessionId: String) = historyManager.deleteWorkout(sessionId)

    /**
     * Issue #591 follow-up (chatgpt-codex-connector P2): route the
     * History "Delete All Sets" group action through the HistoryManager
     * so zero-rep ghost rows hidden by `getHistoryVisibleSessions` are
     * soft-deleted along with the visible sets.
     */
    fun deleteRoutineWorkouts(profileId: String, routineSessionId: String) =
        historyManager.deleteRoutineWorkouts(profileId, routineSessionId)

    fun deleteAllWorkouts(profileId: String) = historyManager.deleteAllWorkouts(profileId)

    // ===== Settings Delegation =====

    val userPreferences: StateFlow<UserPreferences> get() = settingsManager.userPreferences
    val weightUnit: StateFlow<WeightUnit> get() = settingsManager.weightUnit
    val enableVideoPlayback: StateFlow<Boolean> get() = settingsManager.enableVideoPlayback
    val autoplayEnabled: StateFlow<Boolean> get() = settingsManager.autoplayEnabled

    val globalSettings: StateFlow<SettingsGlobalUiState> =
        preferencesManager.preferencesFlow
            .map(UserPreferences::toSettingsGlobalUiState)
            .stateIn(
                viewModelScope,
                SharingStarted.Eagerly,
                preferencesManager.preferencesFlow.value.toSettingsGlobalUiState(),
            )

    fun setEnableVideoPlayback(enabled: Boolean) = settingsManager.setEnableVideoPlayback(enabled)

    // Issue #333: BLE small-MTU compatibility path (Auto/On/Off)
    fun setBleCompatibilityMode(setting: BleCompatibilitySetting) = settingsManager.setBleCompatibilityMode(setting)

    // Issue #1367: global/device-local weight text size (Standard/Large/Extra large)
    fun setWeightTextScale(scale: WeightTextScale) = settingsManager.setWeightTextScale(scale)
    fun setAutoBackupEnabled(enabled: Boolean) {
        settingsManager.setAutoBackupEnabled(enabled)
        refreshBackupStats()
    }

    fun setIncludeRawTelemetryInBackups(enabled: Boolean) {
        settingsManager.setIncludeRawTelemetryInBackups(enabled)
    }

    fun setBackupDestination(destination: BackupDestination) {
        settingsManager.setBackupDestination(destination)
    }

    fun setLanguage(language: String) {
        settingsManager.setLanguage(language)
    }

    // Backup stats for Settings UI
    private val _backupStats = kotlinx.coroutines.flow.MutableStateFlow<BackupStats?>(null)
    val backupStats: kotlinx.coroutines.flow.StateFlow<BackupStats?> = _backupStats

    fun refreshBackupStats() {
        viewModelScope.launch {
            _backupStats.value = dataBackupManager.getBackupStats()
        }
    }

    fun openBackupFolder() {
        dataBackupManager.openBackupFolder()
    }

    fun kgToDisplay(kg: Float, unit: WeightUnit) = settingsManager.kgToDisplay(kg, unit)
    fun displayToKg(display: Float, unit: WeightUnit) = settingsManager.displayToKg(display, unit)
    fun formatWeight(kg: Float, unit: WeightUnit) = settingsManager.formatWeight(kg, unit)

    // ===== Gamification Delegation =====

    val prCelebrationEvent: SharedFlow<PRCelebrationEvent> get() = gamificationManager.prCelebrationEvent
    val badgeEarnedEvents: SharedFlow<List<Badge>> get() = gamificationManager.badgeEarnedEvents
    fun emitPRSound() = gamificationManager.emitPRSound()

    // ===== Workout Lifecycle Delegation =====

    /**
     * Issue #1392 (P5 propagation, integration-model §4): the active parameter
     * boundary copies the per-exercise power-loss target config into the runtime
     * seam (`coordinator.powerLossRuntimeSettings`) before the parameters are
     * applied. Config intent is per-profile and never leaks across profiles;
     * mid-set policy mutation is rejected by the engine's parameter guard.
     */
    fun updateWorkoutParameters(params: WorkoutParameters) {
        workoutSessionManager.updatePowerLossSettings(
            powerLossRuntimeSettingsFor(
                config = params.powerLoss,
                mode = params.programMode,
                isJustLiftExecutionStyle = params.isJustLift,
                savedNominalReps = params.powerLoss.savedNominalReps
                    ?: params.reps.takeIf { it >= 1 },
            ),
        )
        workoutSessionManager.updateWorkoutParameters(params)
    }

    /** Live power-loss runtime settings (issue #1392); default is inert (POWER off). */
    internal val powerLossRuntimeSettings: kotlinx.coroutines.flow.StateFlow<com.devil.phoenixproject.presentation.manager.PowerLossRuntimeSettings> =
        workoutSessionManager.powerLossRuntimeSettings
    fun updateActiveRackSelection(itemIds: List<String>) = workoutSessionManager.updateActiveRackSelection(itemIds)
    fun updateActiveRackBehaviorOverrides(overrides: Map<String, RackItemBehavior>) = workoutSessionManager.updateActiveRackBehaviorOverrides(overrides)
    fun clearActiveRackSelection() = workoutSessionManager.clearActiveRackSelection()
    fun saveRackItem(item: RackItem) {
        val mutation = workoutSessionManager.beginConfigurationInputMutation()
        val job = viewModelScope.launch {
            try {
                equipmentRackRepository.upsert(item)
            } finally {
                workoutSessionManager.endConfigurationInputMutation(mutation)
            }
        }
        job.invokeOnCompletion { workoutSessionManager.endConfigurationInputMutation(mutation) }
    }

    fun deleteRackItem(id: String) {
        val mutation = workoutSessionManager.beginConfigurationInputMutation()
        val job = viewModelScope.launch {
            try {
                equipmentRackRepository.delete(id)
                val activeIds = activeRackItemIds.value
                val remainingActiveIds = activeIds.filterNot { it == id }
                if (remainingActiveIds.size != activeIds.size) {
                    updateActiveRackSelection(remainingActiveIds)
                }
            } finally {
                workoutSessionManager.endConfigurationInputMutation(mutation)
            }
        }
        job.invokeOnCompletion { workoutSessionManager.endConfigurationInputMutation(mutation) }
    }

    fun startWorkout(skipCountdown: Boolean = false, isJustLiftMode: Boolean = false) = workoutSessionManager.startWorkout(skipCountdown, isJustLiftMode)
    fun stopWorkout(exitingWorkout: Boolean = false) = workoutSessionManager.stopWorkout(exitingWorkout)
    fun retryWorkoutTeardown() = workoutSessionManager.retryMachineTeardown()
    fun reconnectWorkoutTeardown() = workoutSessionManager.reconnectWorkoutTeardown(bleConnectionManager)

    // Issue #627: Delegates read-only stop-in-progress flag to suppress resume-bounce.
    fun isStoppingWorkout(): Boolean = workoutSessionManager.isStoppingWorkout

    fun stopAndReturnToSetReady() = workoutSessionManager.stopAndReturnToSetReady()
    fun stopAndSkipCurrentExercise() = workoutSessionManager.stopAndSkipCurrentExercise()
    fun skipCountdown() = workoutSessionManager.skipCountdown()
    fun resetForNewWorkout() = workoutSessionManager.resetForNewWorkout()
    fun proceedFromSummary() = workoutSessionManager.proceedFromSummary()

    val finalRestDecision get() = workoutSessionManager.finalRestDecision
    suspend fun beginFinalRestEdit(expected: FinalRestDecision) = workoutSessionManager.beginFinalRestEdit(expected)
    suspend fun cancelFinalRestEdit(expected: FinalRestDecision) = workoutSessionManager.cancelFinalRestEdit(expected)
    suspend fun confirmFinalRestEdit(expected: FinalRestDecision, exercise: RoutineExercise) = workoutSessionManager.confirmFinalRestEdit(expected, exercise)
    suspend fun continueFinalRest(expected: FinalRestDecision) = workoutSessionManager.continueFinalRest(expected)
    suspend fun endFinalRest(expected: FinalRestDecision) = workoutSessionManager.endFinalRest(expected)

    fun isTerminalRoutineSummary(): Boolean = workoutSessionManager.isTerminalRoutineSummary()
    fun skipRest() = workoutSessionManager.skipRest()
    fun skipRest(identity: RestActionIdentity) = workoutSessionManager.applyRestTransition(RestTransitionCommand.SkipRest(identity))
    fun acceptDropSet(identity: RestActionIdentity, percentage: DropPercentage) = workoutSessionManager.applyRestTransition(RestTransitionCommand.Accept(identity, percentage))
    fun declineDropSet(identity: RestActionIdentity) = workoutSessionManager.applyRestTransition(RestTransitionCommand.Decline(identity))
    val restTransitionPlan get() = workoutSessionManager.restTransitionPlan
    fun extendRestTime(seconds: Int) = workoutSessionManager.extendRestTime(seconds)
    fun toggleRestPause() = workoutSessionManager.toggleRestPause()
    fun resetRestTimer() = workoutSessionManager.resetRestTimer()
    val isRestPaused get() = workoutSessionManager.coordinator.isRestPaused

    // Issue #190: Exercise timer controls for timed exercises (TUT/Echo/bodyweight)
    fun pauseExerciseTimer() = workoutSessionManager.pauseExerciseTimer()
    fun resumeExerciseTimer() = workoutSessionManager.resumeExerciseTimer()
    fun resetExerciseTimer() = workoutSessionManager.resetExerciseTimer()
    val isExerciseTimerPaused get() = workoutSessionManager.coordinator.isExerciseTimerPaused

    // Phase 35C: Variable warm-up set state
    val currentWarmupSetIndex: StateFlow<Int> get() = workoutSessionManager.coordinator.currentWarmupSetIndex
    val weightAdjustmentRecommendation get() = workoutSessionManager.coordinator.weightAdjustmentRecommendation
    fun logRpeForCurrentSet(rpe: Int) = workoutSessionManager.logRpeForCurrentSet(rpe)

    // ===== Routine Management Delegation =====

    /**
     * Resolve a routine by ID. Checks the in-memory routines StateFlow first, then falls
     * back to the DB — the StateFlow intentionally filters out "cycle_routine_"-prefixed
     * template-cycle routines (issue #620), which must still be loadable for editing.
     */
    suspend fun getRoutineById(routineId: String): Routine? = workoutSessionManager.getRoutineById(routineId)
        ?: workoutRepository.getRoutineById(routineId)
    fun saveRoutine(routine: Routine) = workoutSessionManager.saveRoutine(routine)
    fun updateRoutine(routine: Routine) = workoutSessionManager.updateRoutine(routine)
    fun saveRackBehaviorOverridesForExercise(
        exerciseIndex: Int,
        overrides: Map<String, RackItemBehavior>,
    ) {
        workoutSessionManager.supersedeConfigurationInputIntent()
        val routine = loadedRoutine.value ?: return
        val exercise = routine.exercises.getOrNull(exerciseIndex) ?: return
        val updatedActiveRoutine = routine.withRackBehaviorOverrides(
            exerciseIndex = exerciseIndex,
            exerciseId = exercise.id,
            overrides = overrides,
        ) ?: return
        workoutSessionManager.updateLoadedRoutineRackBehaviorOverrides(updatedActiveRoutine, overrides)
        viewModelScope.launch {
            try {
                val storedRoutine = workoutRepository.getRoutineById(routine.id)
                if (storedRoutine == null) {
                    Logger.w { "Rack override save skipped: stored routine not found for id=${routine.id}" }
                    return@launch
                }
                val updatedStoredRoutine = storedRoutine.withRackBehaviorOverrides(
                    exerciseIndex = exerciseIndex,
                    exerciseId = exercise.id,
                    overrides = overrides,
                )
                if (updatedStoredRoutine == null) {
                    Logger.w { "Rack override save skipped: exercise id=${exercise.id} not found in stored routine id=${routine.id}" }
                    return@launch
                }
                workoutRepository.updateRoutine(updatedStoredRoutine)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Logger.e(e) { "Failed to save rack behavior overrides for routine id=${routine.id}, exercise id=${exercise.id}" }
            }
        }
    }
    private fun Routine.withRackBehaviorOverrides(
        exerciseIndex: Int,
        exerciseId: String,
        overrides: Map<String, RackItemBehavior>,
    ): Routine? {
        val targetIndex = exercises.indexOfFirst { it.id == exerciseId }
            .takeIf { it >= 0 }
            ?: if (exerciseId.isBlank()) {
                exerciseIndex.takeIf { it in exercises.indices }
            } else {
                null
            }
            ?: return null

        return copy(
            exercises = exercises.mapIndexed { index, routineExercise ->
                if (index == targetIndex) {
                    routineExercise.copy(rackBehaviorOverrides = overrides)
                } else {
                    routineExercise
                }
            },
        )
    }

    fun deleteRoutine(routineId: String) = workoutSessionManager.deleteRoutine(routineId)
    fun deleteRoutines(routineIds: Set<String>) = workoutSessionManager.deleteRoutines(routineIds)
    fun moveRoutinesToProfile(routineIds: Set<String>, targetProfileId: String) = workoutSessionManager.moveRoutinesToProfile(routineIds, targetProfileId)
    fun saveRoutineToProfile(routine: Routine, targetProfileId: String) = workoutSessionManager.saveRoutineToProfile(routine, targetProfileId)

    // Routine Group CRUD
    fun createGroup(name: String) = workoutSessionManager.createGroup(name)
    fun renameGroup(groupId: String, newName: String) = workoutSessionManager.renameGroup(groupId, newName)
    fun deleteGroup(groupId: String) = workoutSessionManager.deleteGroup(groupId)
    fun moveRoutinesToGroup(routineIds: Set<String>, groupId: String?) = workoutSessionManager.moveRoutinesToGroup(routineIds, groupId)

    /** Issue #2 Fix: Suspend version that completes after routine is fully loaded (including PR weight resolution) */
    suspend fun loadRoutineAsync(routine: Routine) = workoutSessionManager.loadRoutineAsync(routine)
    val routineOverviewFailure get() = workoutSessionManager.coordinator.routineOverviewFailure
    fun dismissRoutineOverviewFailure() { workoutSessionManager.coordinator._routineOverviewFailure.value = false }
    val routineWeightFailure get() = workoutSessionManager.coordinator.routineWeightFailure
    fun dismissRoutineWeightFailure() { workoutSessionManager.coordinator._routineWeightFailure.value = null }
    suspend fun enterRoutineOverviewAsync(routine: Routine, modifier: AppliedRoutineModifier? = null) = workoutSessionManager.enterRoutineOverviewAsync(routine, modifier)
    fun enterRoutineOverview(routine: Routine) = workoutSessionManager.enterRoutineOverview(routine)
    fun enterRoutineOverview(routine: Routine, modifier: AppliedRoutineModifier) = workoutSessionManager.enterRoutineOverview(routine, modifier)
    fun selectExerciseInOverview(index: Int) = workoutSessionManager.selectExerciseInOverview(index)
    fun launchOverviewExercise(
        expectedRoutine: Routine,
        exerciseIndex: Int,
        adjustedWeight: Float,
        adjustedReps: Int,
        adjustedEchoLevel: EchoLevel? = null,
        adjustedEccentricLoad: EccentricLoad? = null,
        autoStart: Boolean = false,
    ) = workoutSessionManager.launchOverviewExercise(
        expectedRoutine, exerciseIndex, adjustedWeight, adjustedReps, adjustedEchoLevel, adjustedEccentricLoad, autoStart,
    )
    fun enterSetReady(exerciseIndex: Int, setIndex: Int) = workoutSessionManager.enterSetReady(exerciseIndex, setIndex)
    fun enterSetReadyWithAdjustments(
        exerciseIndex: Int,
        setIndex: Int,
        adjustedWeight: Float,
        adjustedReps: Int,
        adjustedEchoLevel: EchoLevel? = null,
        adjustedEccentricLoad: EccentricLoad? = null,
    ) = workoutSessionManager.enterSetReadyWithAdjustments(
        exerciseIndex,
        setIndex,
        adjustedWeight,
        adjustedReps,
        adjustedEchoLevel,
        adjustedEccentricLoad,
    )
    fun updateSetReadyWeight(weight: Float) = workoutSessionManager.updateSetReadyWeight(weight)
    fun updateSetReadyReps(reps: Int) = workoutSessionManager.updateSetReadyReps(reps)
    fun updateSetReadyProgressionKg(valueKg: Float) = workoutSessionManager.updateSetReadyProgressionKg(valueKg)
    fun updateSetReadyEchoLevel(level: EchoLevel) = workoutSessionManager.updateSetReadyEchoLevel(level)
    fun updateSetReadyEccentricLoad(percent: Int) = workoutSessionManager.updateSetReadyEccentricLoad(percent)
    fun startSetFromReady() {
        // Issue #1428: a pending partner handover (Swap tap or swap timer) holds the start.
        if (!partnerSession.startAllowed()) return
        workoutSessionManager.startSetFromReady()
    }
    fun applyWeightRecommendation() = workoutSessionManager.applyWeightRecommendation()
    fun dismissWeightRecommendation() = workoutSessionManager.dismissWeightRecommendation()
    fun bodyweightVariantKey(exercise: RoutineExercise): String = workoutSessionManager.bodyweightVariantKey(exercise)
    fun selectBodyweightVariant(exerciseKey: String, variant: BodyweightVariantOption) = workoutSessionManager.selectBodyweightVariant(exerciseKey, variant)
    fun confirmBodyweightSetResult(reps: Int, variant: BodyweightVariantOption) = workoutSessionManager.confirmBodyweightSetResult(reps, variant)
    fun confirmSessionBodyWeight(weightKg: Float?, saveToProfile: Boolean) = workoutSessionManager.confirmSessionBodyWeight(weightKg, saveToProfile)
    fun skipSessionBodyWeightPrompt() = workoutSessionManager.skipSessionBodyWeightPrompt()
    fun returnToOverview() = workoutSessionManager.returnToOverview()

    /**
     * Returns the navigation route to pop to when exiting the current routine flow.
     *
     * *** ORDERING CONTRACT — READ THIS BEFORE CALLING exitRoutineFlow() ***
     * This function MUST be called BEFORE [exitRoutineFlow] (or [stopWorkout] with
     * exitingWorkout=true). Both paths clear [routineLaunchOrigin] to null; calling
     * routineExitDestination() afterwards always returns the default DailyRoutines
     * destination, silently breaking cycle return.
     *
     * Correct call pattern at every exit site:
     *   val dest = viewModel.routineExitDestination()   // 1. read origin FIRST
     *   viewModel.exitRoutineFlow()                     // 2. clears origin
     *   navController.popBackStack(dest, false)         // 3. navigate
     */
    fun routineExitDestination(): String = if (workoutSessionManager.coordinator.routineLaunchOrigin == RoutineLaunchOrigin.TRAINING_CYCLES) {
        NavigationRoutes.TrainingCycles.route
    } else {
        NavigationRoutes.DailyRoutines.route
    }

    fun exitRoutineFlow() = workoutSessionManager.exitRoutineFlow()
    fun showRoutineComplete() = workoutSessionManager.showRoutineComplete()
    fun clearLoadedRoutine() = workoutSessionManager.clearLoadedRoutine()
    fun getCurrentExercise(): RoutineExercise? = workoutSessionManager.getCurrentExercise()
    fun hasResumableProgress(routineId: String): Boolean = workoutSessionManager.hasResumableProgress(routineId)
    suspend fun discoverRoutineResume(
        routine: Routine,
        launchOrigin: RoutineLaunchOrigin,
        cycleId: String? = null,
        cycleDayNumber: Int? = null,
    ): RoutineResumeDiscovery = workoutSessionManager.discoverRoutineResume(
        routine = routine,
        launchOrigin = launchOrigin,
        cycleId = cycleId,
        cycleDayNumber = cycleDayNumber,
    )
    suspend fun resumeRoutine(handle: RoutineResumeHandle): ActiveWorkoutRuntimeResumeResult = workoutSessionManager.resumeRoutine(handle)
    fun isRoutineResumeHandleCurrent(handle: RoutineResumeHandle.InMemory): Boolean = workoutSessionManager.isRoutineResumeHandleCurrent(handle)
    internal fun isRoutineResumeProfileCurrent(profileId: String): Boolean = (userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready)
        ?.profile?.id == profileId
    suspend fun discardRoutineResume(handle: RoutineResumeHandle): RoutineResumeDiscardResult = workoutSessionManager.discardRoutineResume(handle)

    internal fun routineResumeUiPort(): RoutineResumeUiPort = object : RoutineResumeUiPort {
        override suspend fun resume(handle: RoutineResumeHandle): ActiveWorkoutRuntimeResumeResult = resumeRoutine(handle)

        override suspend fun discard(handle: RoutineResumeHandle): RoutineResumeDiscardResult = discardRoutineResume(handle)

        override suspend fun awaitConnection(): Boolean = suspendCancellableCoroutine { continuation ->
            val completed = atomic(false)
            ensureConnection(
                onConnected = {
                    if (completed.compareAndSet(expect = false, update = true)) {
                        continuation.resume(true)
                    }
                },
                onFailed = {
                    if (completed.compareAndSet(expect = false, update = true)) {
                        continuation.resume(false)
                    }
                },
            )
        }

        override fun isInMemoryHandleCurrent(handle: RoutineResumeHandle.InMemory): Boolean = isRoutineResumeHandleCurrent(handle)

        override suspend fun loadDailyRoutine(
            routine: Routine,
            continuation: ManualResumeContinuation?,
            publicationStillCurrent: () -> Boolean,
        ): Boolean = workoutSessionManager.loadRoutineForResumeAsync(
            routine = routine,
            continuation = continuation,
            publicationStillCurrent = publicationStillCurrent,
        )

        override suspend fun loadCycleRoutine(
            routine: Routine,
            cycleId: String,
            dayNumber: Int,
            continuation: ManualResumeContinuation?,
            publicationStillCurrent: () -> Boolean,
        ): Boolean = workoutSessionManager.loadRoutineFromCycleForResumeAsync(
            routine = routine,
            cycleId = cycleId,
            dayNumber = dayNumber,
            continuation = continuation,
            publicationStillCurrent = publicationStillCurrent,
        )
    }
    fun hasNextStep(exerciseIndex: Int, setIndex: Int): Boolean = workoutSessionManager.hasNextStep(exerciseIndex, setIndex)
    fun hasPreviousStep(exerciseIndex: Int, setIndex: Int): Boolean = workoutSessionManager.hasPreviousStep(exerciseIndex, setIndex)
    fun setReadyPrev() = workoutSessionManager.setReadyPrev()
    fun setReadySkip() = workoutSessionManager.setReadySkip()

    // ===== Exercise Navigation Delegation =====

    fun advanceToNextExercise() = workoutSessionManager.advanceToNextExercise()
    fun jumpToExercise(index: Int) = workoutSessionManager.jumpToExercise(index)
    fun skipCurrentExercise() = workoutSessionManager.skipCurrentExercise()
    fun goToPreviousExercise() = workoutSessionManager.goToPreviousExercise()
    fun canGoBack(): Boolean = workoutSessionManager.canGoBack()
    fun canSkipForward(): Boolean = workoutSessionManager.canSkipForward()

    // ===== Weight Adjustment Delegation =====

    fun adjustWeight(newWeightKg: Float, sendToMachine: Boolean = true) = workoutSessionManager.adjustWeight(newWeightKg, sendToMachine)

    // ===== Just Lift / Handle Detection Delegation =====

    fun enableHandleDetection() = workoutSessionManager.enableHandleDetection()
    fun prepareForJustLift() = workoutSessionManager.prepareForJustLift()
    suspend fun getJustLiftDefaults(): JustLiftDefaults = workoutSessionManager.getJustLiftDefaults()
    suspend fun getSingleExerciseDefaults(exerciseId: String): com.devil.phoenixproject.data.preferences.SingleExerciseDefaults? = workoutSessionManager.getSingleExerciseDefaults(exerciseId)

    // ===== Training Cycle Delegation =====

    fun loadRoutineFromCycle(routineId: String, cycleId: String, dayNumber: Int) = workoutSessionManager.loadRoutineFromCycle(routineId, cycleId, dayNumber)
    suspend fun loadRoutineFromCycleAsync(routineId: String, cycleId: String, dayNumber: Int) = workoutSessionManager.loadRoutineFromCycleAsync(routineId, cycleId, dayNumber)

    // ===== Top Bar State (stays here - pure UI scaffolding) =====

    private val _topBarTitle = MutableStateFlow("Project Phoenix")
    val topBarTitle: StateFlow<String> = _topBarTitle.asStateFlow()

    fun updateTopBarTitle(title: String) {
        _topBarTitle.value = title
    }

    private val _topBarBackAction = MutableStateFlow<(() -> Unit)?>(null)
    val topBarBackAction: StateFlow<(() -> Unit)?> = _topBarBackAction.asStateFlow()

    fun setTopBarBackAction(action: () -> Unit) {
        _topBarBackAction.value = action
    }

    fun clearTopBarBackAction() {
        _topBarBackAction.value = null
    }

    // ===== Disco Mode (Easter Egg - stays here) =====

    val discoModeActive: StateFlow<Boolean> = bleRepository.discoModeActive

    fun toggleDiscoMode(enabled: Boolean) {
        if (enabled) {
            bleRepository.startDiscoMode()
        } else {
            bleRepository.stopDiscoMode()
        }
    }

    fun emitDiscoSound() {
        viewModelScope.launch {
            _hapticEvents.emit(HapticEvent.DISCO_MODE_UNLOCKED)
        }
    }

    /** Issue #611: Dominatrix 7-tap unlock → emit whip-crack SFX */
    fun emitDominatrixUnlockSound() {
        viewModelScope.launch {
            _hapticEvents.emit(HapticEvent.DOMINATRIX_MODE_UNLOCKED)
        }
    }

    // ===== Test Sounds (stays here - developer utility) =====

    fun testSounds() {
        viewModelScope.launch {
            val events = currentProfileTestSoundEvents(settingsManager.userPreferences.value)
            events.forEachIndexed { index, event ->
                _hapticEvents.emit(event)
                if (index < events.lastIndex) {
                    kotlinx.coroutines.delay(if (event == HapticEvent.REP_COMPLETED) 800 else 1000)
                }
            }
        }
    }

    // ===== Velocity-1RM Backfill (Issue #517) =====

    init {
        viewModelScope.launch { machineSafetyCoordinator.restoreOnStartup() }
        // KD-9: remember the model we connect to, so the offline planning/editor sliders
        // can use that trainer's per-cable ceiling. Unknown is never stored: it would
        // narrow a known Trainer+ owner's planning range on a bad name read.
        viewModelScope.launch {
            bleRepository.connectionState.collect { state ->
                val model = (state as? ConnectionState.Connected)?.hardwareModel
                if (model != null && model != PhoenixModel.Unknown) {
                    preferencesManager.setLastConnectedModel(model)
                }
            }
        }
        viewModelScope.launch {
            bleRepository.reconnectionRequested.collect { request ->
                machineSafetyCoordinator.recordUnexpectedDisconnect(
                    trainerAddress = request.deviceAddress,
                    trainerName = request.deviceName,
                )
            }
        }
        // Run once at startup: backfill velocity-1RM estimates for historical sets.
        // Gated by a run-once preference flag so it never re-runs after the first successful pass.
        //
        // F050: launch as a normal child of viewModelScope (NOT NonCancellable).
        // Passing NonCancellable as the launch context replaces structured
        // cancellation, so this long DB backfill would keep running after the
        // ViewModel is cleared and hold repository/ViewModel references past the
        // lifecycle. The work is idempotent (run-once flag set only on success,
        // per-profile try/catch), so cancelling on clear is safe — it resumes on
        // the next launch.
        viewModelScope.launch {
            try {
                if (!settingsManager.velocityOneRepMaxBackfillDone.value) {
                    // Backfill EVERY profile's history (not just the active one): the run-once flag
                    // is global, so a profile skipped here would never be backfilled. Await the
                    // loaded profile list (10s timeout fallback to the active profile id for genuine
                    // single-profile installs whose list stays empty).
                    val profileIds = (
                        kotlinx.coroutines.withTimeoutOrNull(10_000) {
                            userProfileRepository.allProfiles.first { it.isNotEmpty() }
                        } ?: userProfileRepository.allProfiles.value
                        ).map { it.id }.ifEmpty { listOf(activeProfileId.value) }
                    val now = com.devil.phoenixproject.domain.model.currentTimeMillis()
                    // Per-profile try/catch so one profile's failure can't abort the rest, and the
                    // run-once flag is still set afterwards (a failed profile is covered later by its
                    // own new workouts / hasEstimates idempotency rather than blocking every launch).
                    for (profileId in profileIds) {
                        try {
                            backfillVelocityOneRepMaxUseCase(profileId, now)
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            Logger.w(e) { "VELOCITY_1RM: backfill failed for profile=$profileId" }
                        }
                    }
                    preferencesManager.setVelocityOneRepMaxBackfillDone(true)
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Logger.w(e) { "VELOCITY_1RM: backfill failed" }
            }
        }
    }

    // ===== Cleanup =====

    override fun onCleared() {
        garminSessionController?.dispose()
        garminHolder?.let { if (it.controller === garminSessionController) it.controller = null }
        super.onCleared()
        bleConnectionManager.cancelConnectionJob()
        // Read before cleanup(), which invalidates the lease. Mid-set or mid-teardown
        // the trainer may still be resisting after the link drops, so try a RESET first.
        // A RESET is attempted only while the link is up: off-link it can only fail, and
        // skipping it keeps cleanup() (and the workout foreground service stop) immediate.
        val holdsMachineLease = (
            workoutState.value !is WorkoutState.Idle ||
                workoutSessionManager.machineTeardownState.value !is MachineTeardownState.Ready
            ) && bleRepository.connectionState.value is ConnectionState.Connected

        // Issue: BLE resource leak - Disconnect BLE when ViewModel is cleared
        // to prevent battery drain and orphaned connections.
        // super.onCleared() already cancelled viewModelScope, so launch cleanup on a dedicated
        // teardown scope with Dispatchers.Main.immediate. Without a lease nothing suspends before
        // cleanup(), so the no-lease path still runs synchronously inside onCleared; with a lease
        // this body can outlive the ViewModel by up to the GATT timeout and then cancels itself.
        val teardownScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        teardownScope.launch {
            try {
                if (holdsMachineLease) {
                    // Raw BLE RESET only: the engine's teardown path would resolve the #782 arm
                    // row, and this unconfirmed exit must keep it so the relaunch warning fires.
                    try {
                        val result = withTimeoutOrNull(BleConstants.GATT_OPERATION_TIMEOUT_MS) {
                            bleRepository.stopWorkout()
                        }
                        if (result?.isSuccess == true) {
                            Logger.i { "RESET before ViewModel teardown confirmed" }
                        } else {
                            // The machine may still be resisting: this is the line a field log is read for.
                            Logger.w { "RESET before ViewModel teardown NOT confirmed: ${result ?: "timed out"}" }
                        }
                    } catch (e: Exception) {
                        // Cancellation is absorbed on purpose: rethrowing would skip cleanup() and
                        // leave the radio connected.
                        Logger.e(e) { "RESET before ViewModel teardown failed, machine may still be loaded" }
                    }
                }
                workoutSessionManager.cleanup()
                try {
                    bleRepository.disconnect()
                    Logger.i { "BLE disconnected during ViewModel cleanup" }
                } catch (e: Exception) {
                    Logger.e { "Failed to disconnect BLE during cleanup: ${e.message}" }
                }
                try {
                    hrmBleManager?.disconnect()
                    Logger.i { "Polar BLE disconnected during ViewModel cleanup" }
                } catch (e: Exception) {
                    Logger.e { "Failed to disconnect Polar BLE during cleanup: ${e.message}" }
                }
                Logger.i { "MainViewModel cleared, all jobs cancelled" }
            } finally {
                teardownScope.cancel()
            }
        }
    }
}
