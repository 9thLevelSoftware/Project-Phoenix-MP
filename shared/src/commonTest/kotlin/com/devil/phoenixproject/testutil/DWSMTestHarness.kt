package com.devil.phoenixproject.testutil

import com.devil.phoenixproject.data.preferences.InMemoryRecentJustLiftExerciseStore
import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.data.repository.ActiveProfileContext
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeAttributionEnvelope
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeDiscoveryResult
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeDocument
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeLoadResult
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeLookupKey
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeRejection
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeRepository
import com.devil.phoenixproject.data.repository.RoutineRunStartDocument
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeRowRevision
import com.devil.phoenixproject.data.repository.BleRepository
import com.devil.phoenixproject.data.repository.BleRepositoryMachineSafetyTransport
import com.devil.phoenixproject.data.repository.CompletedSetRepository
import com.devil.phoenixproject.data.repository.ProfileEquipmentRackRepository
import com.devil.phoenixproject.data.repository.RepNotification
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.domain.model.DropSetConfiguration
import com.devil.phoenixproject.domain.model.DropSetFeatureGate
import com.devil.phoenixproject.domain.model.HapticEvent
import com.devil.phoenixproject.domain.model.LogicalSetKey
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.SetType
import com.devil.phoenixproject.domain.model.UserPreferences
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.domain.usecase.ApplyEquipmentRackLoadUseCase
import com.devil.phoenixproject.domain.usecase.ApplyRoutineModifierUseCase
import com.devil.phoenixproject.domain.usecase.DropSetCandidateResolver
import com.devil.phoenixproject.domain.usecase.DropSetEligibilityPolicy
import com.devil.phoenixproject.domain.usecase.RecommendWeightAdjustmentUseCase
import com.devil.phoenixproject.domain.usecase.RepCounterFromMachine
import com.devil.phoenixproject.domain.usecase.ResolveRoutineWeightsUseCase
import com.devil.phoenixproject.presentation.manager.BiomechanicsRepProcessor
import com.devil.phoenixproject.presentation.manager.BleConnectionManager
import com.devil.phoenixproject.presentation.manager.DefaultWorkoutSessionManager
import com.devil.phoenixproject.presentation.manager.PowerLossControlSource
import com.devil.phoenixproject.presentation.manager.GamificationManager
import com.devil.phoenixproject.presentation.manager.OldSchoolFastLoadPolicy
import com.devil.phoenixproject.presentation.manager.MachineSafetyCoordinator
import com.devil.phoenixproject.presentation.manager.SettingsManager
import com.devil.phoenixproject.presentation.manager.WorkoutServiceController
import com.devil.phoenixproject.presentation.manager.WorkoutServiceSnapshot
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope

/**
 * Test harness for constructing DefaultWorkoutSessionManager with all dependencies wired via fakes.
 *
 * MUST be constructed inside runTest {} — the harness needs the TestScope's [kotlinx.coroutines.test.TestCoroutineScheduler]
 * so advanceUntilIdle()/advanceTimeBy() control DWSM's virtual time.
 *
 * DWSM's init block launches long-running collectors (getAllRoutines, handleState, metricsFlow, etc.)
 * that never complete. To prevent [kotlinx.coroutines.test.UncompletedCoroutinesError], call [cleanup]
 * at the end of each test, or use the extension functions on [WorkoutStateFixtures] which handle this.
 *
 * The harness scope deliberately does NOT inherit the TestScope's full coroutineContext: it shares only
 * the scheduler (via [StandardTestDispatcher]) and parents its [kotlinx.coroutines.Job] to the test's root
 * job. Sharing the scheduler keeps virtual time coupled; dropping the rest of the context keeps runTest's
 * internal completion tracking from counting DWSM's never-ending collectors as pending test work — full
 * context inheritance caused order-dependent advanceUntilIdle() behavior (flaky in the full suite,
 * green in isolation). [cleanup] cancels all DWSM coroutines without affecting the parent TestScope.
 */
class FakeWorkoutServiceController : WorkoutServiceController {
    val snapshots = mutableListOf<WorkoutServiceSnapshot>()
    var stopCount = 0

    override fun showOrUpdate(snapshot: WorkoutServiceSnapshot) {
        snapshots += snapshot
    }

    override fun stop() {
        stopCount++
    }

    fun reset() {
        snapshots.clear()
        stopCount = 0
    }
}

class FakeActiveWorkoutRuntimeRepository : ActiveWorkoutRuntimeRepository {
    data class ReplaceCall(
        val profileId: String,
        val routineSessionId: String,
        val document: ActiveWorkoutRuntimeDocument,
    )

    val replacements = mutableListOf<ReplaceCall>()
    val replaceEvents = mutableListOf<String>()
    private val starts = mutableMapOf<Pair<String, String>, ActiveWorkoutRuntimeLoadResult.Started>()
    var failNextStartInsert = false
    var beforeStartInsert: (suspend () -> Unit)? = null
    override suspend fun insertRunStart(document: RoutineRunStartDocument): ActiveWorkoutRuntimeRowRevision? {
        beforeStartInsert?.invoke()
        if (failNextStartInsert) {
            failNextStartInsert = false
            error("Injected run start checkpoint failure")
        }
        val key = document.profileId to document.routineSessionId
        if (key in documentSequences) return null
        val sequence = nextDocumentSequence++
        val revision = ActiveWorkoutRuntimeRowRevision(document.version.toLong(), sequence, document.toString())
        starts[key] = ActiveWorkoutRuntimeLoadResult.Started(document, revision)
        documentSequences[key] = sequence
        return revision
    }
    private val documents = mutableMapOf<Pair<String, String>, ActiveWorkoutRuntimeDocument>()
    private val rejectedRows = mutableMapOf<Pair<String, String>, ActiveWorkoutRuntimeLoadResult.Rejected>()
    private val documentSequences = mutableMapOf<Pair<String, String>, Long>()
    private var nextDocumentSequence = 0L
    var failingReplaceCallsRemaining: Int = 0
    var discoverBlock: (suspend () -> Unit)? = null
    var replaceBlock: (suspend () -> Unit)? = null
    var afterReplaceCommit: (suspend (ActiveWorkoutRuntimeDocument) -> Unit)? = null
    var cancellationOnNextReplace: CancellationException? = null
    var loadCalls: Int = 0
    var afterLoadSnapshot: (suspend (Int, ActiveWorkoutRuntimeLookupKey, ActiveWorkoutRuntimeLoadResult) -> Unit)? = null
    var beforeConditionalDelete: (suspend () -> Unit)? = null
    var failingConditionalDeleteCallsRemaining: Int = 0
    var cancellationOnNextConditionalDelete: CancellationException? = null

    fun committedDocument(profileId: String, routineSessionId: String): ActiveWorkoutRuntimeDocument? = documents[profileId to routineSessionId]

    fun installRejected(
        profileId: String,
        routineSessionId: String,
        reason: ActiveWorkoutRuntimeRejection,
        attribution: ActiveWorkoutRuntimeAttributionEnvelope?,
    ): ActiveWorkoutRuntimeLoadResult.Rejected {
        val key = profileId to routineSessionId
        val sequence = nextDocumentSequence++
        val rejected = ActiveWorkoutRuntimeLoadResult.Rejected(
            reason = reason,
            rowRevision = ActiveWorkoutRuntimeRowRevision(
                documentVersion = 1L,
                updatedAtEpochMs = sequence,
                encodedPayloadIdentity = "rejected:$profileId:$routineSessionId:$sequence",
            ),
            attribution = attribution,
        )
        documents.remove(key)
        starts.remove(key)
        rejectedRows[key] = rejected
        documentSequences[key] = sequence
        return rejected
    }

    fun replacePreservingRevisionTimestamp(
        profileId: String,
        routineSessionId: String,
        document: ActiveWorkoutRuntimeDocument,
    ) {
        require(document.profileId == profileId)
        require(document.routineSessionId == routineSessionId)
        val key = profileId to routineSessionId
        require(documentSequences.containsKey(key))
        documents[key] = document
        rejectedRows.remove(key)
    }

    override suspend fun discover(profileId: String, routineId: String): ActiveWorkoutRuntimeDiscoveryResult {
        discoverBlock?.invoke()
        val loadedCandidates = documents.entries.mapNotNull { (key, document) ->
            if (key.first != profileId || document.routineId != routineId) return@mapNotNull null
            Triple(
                key,
                documentSequences[key] ?: Long.MIN_VALUE,
                ActiveWorkoutRuntimeLoadResult.Loaded(document, rowRevision(key, document)),
            )
        }
        val rejectedCandidates = rejectedRows.entries.mapNotNull { (key, rejected) ->
            val attribution = rejected.attribution
            if (key.first != profileId || attribution?.profileId != profileId || attribution.routineId != routineId) {
                return@mapNotNull null
            }
            Triple(key, documentSequences[key] ?: Long.MIN_VALUE, rejected)
        }
        val startedCandidates = starts.filter { (key, started) -> key.first == profileId && started.document.routineId == routineId }
            .map { (key, started) -> Triple(key, started.rowRevision.updatedAtEpochMs, started) }
        return (loadedCandidates + rejectedCandidates + startedCandidates)
            .maxByOrNull { (_, sequence, _) -> sequence }
            ?.let { (key, _, loadResult) ->
                ActiveWorkoutRuntimeDiscoveryResult.Found(
                    lookupKey = ActiveWorkoutRuntimeLookupKey(key.first, key.second),
                    loadResult = loadResult,
                )
            }
            ?: ActiveWorkoutRuntimeDiscoveryResult.Missing
    }

    override suspend fun load(profileId: String, routineSessionId: String): ActiveWorkoutRuntimeLoadResult {
        val key = profileId to routineSessionId
        val result = documents[key]?.let { document ->
            ActiveWorkoutRuntimeLoadResult.Loaded(
                document,
                rowRevision(key, document),
            )
        }
            ?: starts[key] ?: rejectedRows[key]
            ?: ActiveWorkoutRuntimeLoadResult.Missing
        val call = ++loadCalls
        afterLoadSnapshot?.invoke(
            call,
            ActiveWorkoutRuntimeLookupKey(profileId, routineSessionId),
            result,
        )
        return result
    }

    private fun rowRevision(
        key: Pair<String, String>,
        document: ActiveWorkoutRuntimeDocument,
    ) = ActiveWorkoutRuntimeRowRevision(
        documentVersion = document.version.toLong(),
        updatedAtEpochMs = documentSequences[key] ?: Long.MIN_VALUE,
        encodedPayloadIdentity = document.toString(),
    )

    override suspend fun replace(
        profileId: String,
        routineSessionId: String,
        document: ActiveWorkoutRuntimeDocument,
    ) {
        replaceEvents += "entered"
        replacements += ReplaceCall(profileId, routineSessionId, document)
        replaceBlock?.invoke()
        cancellationOnNextReplace?.let { cancellation ->
            cancellationOnNextReplace = null
            throw cancellation
        }
        if (failingReplaceCallsRemaining > 0) {
            failingReplaceCallsRemaining--
            throw IllegalStateException("test runtime persistence failure")
        }
        documents[profileId to routineSessionId] = document
        starts.remove(profileId to routineSessionId)
        rejectedRows.remove(profileId to routineSessionId)
        documentSequences[profileId to routineSessionId] = nextDocumentSequence++
        replaceEvents += "persisted"
        afterReplaceCommit?.invoke(document)
    }

    override suspend fun delete(profileId: String, routineSessionId: String) {
        starts.remove(profileId to routineSessionId)
        documents.remove(profileId to routineSessionId)
        rejectedRows.remove(profileId to routineSessionId)
        documentSequences.remove(profileId to routineSessionId)
    }

    override suspend fun deleteIfRevisionMatches(
        profileId: String,
        routineSessionId: String,
        expectedRevision: ActiveWorkoutRuntimeRowRevision,
    ): Boolean {
        beforeConditionalDelete?.invoke()
        cancellationOnNextConditionalDelete?.let { cancellation ->
            cancellationOnNextConditionalDelete = null
            throw cancellation
        }
        if (failingConditionalDeleteCallsRemaining > 0) {
            failingConditionalDeleteCallsRemaining--
            throw IllegalStateException("test runtime conditional delete failure")
        }
        val key = profileId to routineSessionId
        val currentRevision = documents[key]?.let { rowRevision(key, it) }
            ?: starts[key]?.rowRevision
            ?: rejectedRows[key]?.rowRevision
            ?: return false
        if (currentRevision != expectedRevision) return false
        delete(profileId, routineSessionId)
        return true
    }
}

internal class DWSMTestHarness(
    val testScope: TestScope,
    workoutRepositoryOverride: WorkoutRepository? = null,
    trainingCycleRepositoryOverride: com.devil.phoenixproject.data.repository.TrainingCycleRepository? = null,
    hrmBleManager: HrmBleManager? = null,
    onRoutineBoundary: () -> Unit = { hrmBleManager?.requestRoutineBoundaryReconnect() },
    dataBackupManager: com.devil.phoenixproject.util.DataBackupManager? = null,
    completedSetRepositoryOverride: CompletedSetRepository? = null,
    // Issue #1522: the final-rest hold is phone-only; harnesses opt in explicitly.
    finalRestAddExerciseEnabled: Boolean = false,
    scopeDispatcher: CoroutineDispatcher = StandardTestDispatcher(testScope.testScheduler),
    biomechanicsDispatcher: CoroutineDispatcher = StandardTestDispatcher(testScope.testScheduler),
    powerLossControlSource: PowerLossControlSource? = null,
    biomechanicsRepProcessor: BiomechanicsRepProcessor = BiomechanicsRepProcessor.Default,
    beforeVbtCommit: (executionId: Long, sessionId: String, repNumber: Int) -> Unit = { _, _, _ -> },
    afterVbtDecisionCommit: (executionId: Long, sessionId: String, repNumber: Int) -> Unit = { _, _, _ -> },
    afterCompletionClaim: (executionId: Long, sessionId: String, reason: SetEndReason) -> Unit = { _, _, _ -> },
    beforeBodyweightCompletionClaim: (executionId: Long, sessionId: String) -> Unit = { _, _ -> },
    afterBodyweightCompletionConsume: (executionId: Long, sessionId: String) -> Unit = { _, _ -> },
    afterResetInvalidation: (executionId: Long, sessionId: String) -> Unit = { _, _ -> },
    afterExecutionBegin: (outgoingExecutionId: Long?, executionId: Long) -> Unit = { _, _ -> },
    dropSetEligibilityPolicy: DropSetEligibilityPolicy = DropSetEligibilityPolicy(
        DropSetFeatureGate { false },
        DropSetCandidateResolver(),
    ),
    dropSetConfigurationProvider: (RoutineExercise) -> DropSetConfiguration = {
        DropSetConfiguration(enabled = false, minimumWeightPerCableKg = null)
    },
    transitionIdGenerator: () -> String = { "test-transition" },
    offerIdGenerator: () -> String = { "test-offer" },
    wallClockMillisProvider: (() -> Long)? = null,
    elapsedRealtimeProviderOverride: (() -> Long)? = null,
    hapticEvents: MutableSharedFlow<HapticEvent> = MutableSharedFlow(
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.SUSPEND,
    ),
    /**
     * The #782 durable safety barrier is wired by default, exactly as production does, so
     * every engine test runs with machine arming ON. Pass false only for a test that
     * deliberately needs no barrier. Pass a shared [machineSafetyStore] to model a relaunch.
     */
    machineSafetyBarrier: Boolean = true,
    val machineSafetyStore: InMemoryMachineSafetyHazardRepository = InMemoryMachineSafetyHazardRepository(),
    routineEffortStore: com.devil.phoenixproject.data.preferences.SettingsRoutineEffortPreferenceStore? = null,
    val fakeActiveWorkoutRuntimeRepository: FakeActiveWorkoutRuntimeRepository = FakeActiveWorkoutRuntimeRepository(),
    resolveWeightsUseCaseOverride: ResolveRoutineWeightsUseCase? = null,
    activeWorkoutRuntimeRepositoryOverride: ActiveWorkoutRuntimeRepository? = null,
    oldSchoolFastLoadEnabled: Boolean = false,
    /** Issue #1521: lets simulator tests run the real engine over the Phantom trainer instead of [fakeBleRepo]. */
    bleRepositoryOverride: BleRepository? = null,
    onPostSaveComputed: suspend (exerciseId: String, profileId: String, sessionMcvMmS: Float?) -> Unit = { _, _, _ -> },
) {
    companion object {
        const val TEST_WALL_CLOCK_EPOCH_MS = 1_800_000_000_000L
        const val TEST_ROUTINE_SESSION_ID = "test-routine-session"
        const val TEST_ROUTINE_EXERCISE_ID = "test-routine-exercise"
        const val TEST_ROUTINE_SET_INDEX = 0

        fun logicalSetKeyFixture(
            routineSessionId: String = TEST_ROUTINE_SESSION_ID,
            routineExerciseId: String = TEST_ROUTINE_EXERCISE_ID,
            setIndex: Int = TEST_ROUTINE_SET_INDEX,
            setKind: SetType = SetType.STANDARD,
        ) = LogicalSetKey(
            routineSessionId = routineSessionId,
            routineExerciseId = routineExerciseId,
            setIndex = setIndex,
            setKind = setKind,
        )
    }

    val nowMs: Long
        get() = TEST_WALL_CLOCK_EPOCH_MS + testScope.testScheduler.currentTime

    val fakeBleRepo = FakeBleRepository()
    private val bleRepository: BleRepository = bleRepositoryOverride ?: fakeBleRepo
    val fakeWorkoutRepo = FakeWorkoutRepository()
    val fakeExerciseRepo = FakeExerciseRepository()
    val fakePRRepo = FakePersonalRecordRepository()
    val fakePrefsManager = FakePreferencesManager()
    val fakeGamificationRepo = FakeGamificationRepository()
    val fakeCompletedSetRepo = FakeCompletedSetRepository()

    val fakeRepMetricRepo = FakeRepMetricRepository()
    val fakeBiomechanicsRepo = FakeBiomechanicsRepository()

    val fakeWorkoutServiceController = FakeWorkoutServiceController()
    val fakeUserProfileRepo = FakeUserProfileRepository().apply { setActiveProfileForTest() }
    val fakeTrainingCycleRepo = FakeTrainingCycleRepository { fakeUserProfileRepo.activeProfile.value?.id }
    val recentJustLiftExerciseStore = InMemoryRecentJustLiftExerciseStore()
    private val workoutRepository = workoutRepositoryOverride ?: fakeWorkoutRepo
    private val completedSetRepository = completedSetRepositoryOverride ?: fakeCompletedSetRepo

    init {
        // Production commits the session, its samples, its CompletedSet and both
        // rep tables of ONE database in ONE transaction. The fake cannot be
        // atomic, so it writes through the sibling fakes in the same order.
        fakeWorkoutRepo.completedSetRepository = completedSetRepository
        fakeWorkoutRepo.repMetricRepository = fakeRepMetricRepo
        fakeWorkoutRepo.biomechanicsRepository = fakeBiomechanicsRepo
    }

    val repCounter = RepCounterFromMachine()
    val fakeBaselineRepo = FakeProfileExerciseBaselineRepository()
    val resolveWeightsUseCase = resolveWeightsUseCaseOverride ?: ResolveRoutineWeightsUseCase(
        fakePRRepo,
        fakeBaselineRepo,
        FakeVelocityOneRepMaxRepository(),
        completedSetRepository,
    )
    val applyRoutineModifierUseCase = ApplyRoutineModifierUseCase(
        fakePRRepo,
        fakeBaselineRepo,
        FakeVelocityOneRepMaxRepository(),
        completedSetRepository,
    )
    val recommendWeightAdjustmentUseCase = RecommendWeightAdjustmentUseCase()
    val applyEquipmentRackLoadUseCase = ApplyEquipmentRackLoadUseCase()

    // Child job of testScope so cleanup() cancels DWSM without affecting the parent TestScope.
    // dwsmScope uses StandardTestDispatcher(testScope.testScheduler) directly — NOT the full
    // testScope.coroutineContext — so that TestScopeElement is NOT inherited. Inheriting
    // TestScopeElement caused runTest's internal completion tracking to see dwsmScope's
    // long-running init collectors as "pending", interleaving teardown ordering in the
    // full test suite and making advanceUntilIdle() return before init work was truly settled.
    private val dwsmJob = Job(testScope.coroutineContext[Job])
    private val dwsmScope = CoroutineScope(scopeDispatcher + dwsmJob)
    val workoutScope: CoroutineScope get() = dwsmScope

    val fakeEquipmentRackRepo = ProfileEquipmentRackRepository(fakeUserProfileRepo, dwsmScope)
    val settingsManager = SettingsManager(fakePrefsManager, fakeUserProfileRepo, dwsmScope, routineEffortStore)
    val gamificationManager = GamificationManager(
        fakeGamificationRepo,
        fakePRRepo,
        fakeExerciseRepo,
        MutableSharedFlow<HapticEvent>(extraBufferCapacity = 10),
        dwsmScope,
        settingsManager.gamificationEnabled,
        onPostSaveComputed,
    )

    /** Real coordinator bound to the fake BLE's connected trainer address (null when opted out). */
    val machineSafetyCoordinator: MachineSafetyCoordinator? = if (machineSafetyBarrier) {
        MachineSafetyCoordinator(
            repository = machineSafetyStore,
            transport = BleRepositoryMachineSafetyTransport(bleRepository),
            scope = dwsmScope,
            nowEpochMs = { nowMs },
            persistMachineArming = true,
        )
    } else {
        null
    }

    val dwsm = DefaultWorkoutSessionManager(
        finalRestAddExerciseEnabled = finalRestAddExerciseEnabled,
        bleRepository = bleRepository,
        workoutRepository = workoutRepository,
        exerciseRepository = fakeExerciseRepo,
        personalRecordRepository = fakePRRepo,
        profileExerciseBaselineRepository = fakeBaselineRepo,
        repCounter = repCounter,
        preferencesManager = fakePrefsManager,
        gamificationManager = gamificationManager,
        trainingCycleRepository = trainingCycleRepositoryOverride ?: fakeTrainingCycleRepo,
        completedSetRepository = completedSetRepository,
        activeWorkoutRuntimeRepository = activeWorkoutRuntimeRepositoryOverride ?: fakeActiveWorkoutRuntimeRepository,
        dropSetEligibilityPolicy = dropSetEligibilityPolicy,
        dropSetConfigurationProvider = dropSetConfigurationProvider,
        transitionIdGenerator = transitionIdGenerator,
        offerIdGenerator = offerIdGenerator,
        syncTriggerManager = null,
        resolveWeightsUseCase = resolveWeightsUseCase,
        applyRoutineModifierUseCase = applyRoutineModifierUseCase,
        recommendWeightAdjustmentUseCase = recommendWeightAdjustmentUseCase,
        equipmentRackRepository = fakeEquipmentRackRepo,
        applyEquipmentRackLoadUseCase = applyEquipmentRackLoadUseCase,
        settingsManager = settingsManager,
        userProfileRepository = fakeUserProfileRepo,
        workoutServiceController = fakeWorkoutServiceController,
        scope = dwsmScope,
        biomechanicsDispatcher = biomechanicsDispatcher,
        biomechanicsRepProcessor = biomechanicsRepProcessor,
        powerLossControlSource = powerLossControlSource,
        beforeVbtCommit = beforeVbtCommit,
        afterVbtDecisionCommit = afterVbtDecisionCommit,
        afterCompletionClaim = afterCompletionClaim,
        beforeBodyweightCompletionClaim = beforeBodyweightCompletionClaim,
        afterBodyweightCompletionConsume = afterBodyweightCompletionConsume,
        afterResetInvalidation = afterResetInvalidation,
        afterExecutionBegin = afterExecutionBegin,
        onRoutineBoundary = onRoutineBoundary,
        _hapticEvents = hapticEvents,
        elapsedRealtimeProvider = elapsedRealtimeProviderOverride ?: { testScope.testScheduler.currentTime },
        wallClockMillisProvider = wallClockMillisProvider ?: { nowMs },
        machineSafetyCoordinator = machineSafetyCoordinator,
        recentJustLiftExerciseStore = recentJustLiftExerciseStore,
        hrmBleManager = hrmBleManager,
        dataBackupManager = dataBackupManager,
        oldSchoolFastLoadPolicy = OldSchoolFastLoadPolicy(oldSchoolFastLoadEnabled),
    )

    // BleConnectionManager receives errors via coordinator.bleErrorEvents (no circular dependency)
    val bleConnectionManager = BleConnectionManager(
        bleRepository,
        settingsManager,
        dwsm,
        dwsm.coordinator.bleErrorEvents,
        dwsmScope,
    )

    /** Convenience accessor for the coordinator (shared state bus) */
    val coordinator get() = dwsm.coordinator

    /** Task 6 test seam for the coordinator-owned immutable rest transition. */
    val restTransitionPlan get() = coordinator.restTransitionPlan

    /** Convenience accessor for the routine flow manager (routine CRUD, navigation, supersets) */
    val routineFlowManager get() = dwsm.routineFlowManager

    /** Convenience accessor for the active session engine (workout lifecycle, BLE, auto-stop, rest timer) */
    val activeSessionEngine get() = dwsm.activeSessionEngine

    fun startCableSet(targetReps: Int) {
        dwsm.updateWorkoutParameters(
            WorkoutParameters(
                programMode = ProgramMode.OldSchool,
                reps = targetReps,
                warmupReps = 0,
                weightPerCableKg = 25f,
            ),
        )
        dwsm.startWorkout(skipCountdown = true)
        testScope.testScheduler.advanceUntilIdle()
    }

    fun modernRepPacket(
        repsSetCount: Int,
        repsSetTotal: Int,
        timestamp: Long,
        topCounter: Int = repsSetCount,
        completeCounter: Int = repsSetCount,
        repsRomCount: Int = 0,
        repsRomTotal: Int = 3,
    ) = RepNotification(
        topCounter = topCounter,
        completeCounter = completeCounter,
        repsRomCount = repsRomCount,
        repsRomTotal = repsRomTotal,
        repsSetCount = repsSetCount,
        repsSetTotal = repsSetTotal,
        rangeTop = 800f,
        rangeBottom = 0f,
        rawData = ByteArray(24),
        timestamp = timestamp,
    )

    fun legacyRepPacket(
        topCounter: Int,
        completeCounter: Int,
        timestamp: Long,
    ) = RepNotification(
        topCounter = topCounter,
        completeCounter = completeCounter,
        repsRomCount = 0,
        repsRomTotal = 0,
        repsSetCount = 0,
        repsSetTotal = 0,
        rawData = ByteArray(6),
        timestamp = timestamp,
        isLegacyFormat = true,
    )

    private fun readyProfile(): ActiveProfileContext.Ready = fakeUserProfileRepo.activeProfileContext.value as ActiveProfileContext.Ready

    suspend fun setActiveBodyWeightKg(value: Float) {
        val ready = readyProfile()
        fakeUserProfileRepo.updateCore(
            ready.profile.id,
            ready.preferences.core.value.copy(bodyWeightKg = value),
        )
    }

    suspend fun setActiveSummaryCountdownSeconds(value: Int) {
        val ready = readyProfile()
        fakeUserProfileRepo.updateWorkout(
            ready.profile.id,
            ready.preferences.workout.value.copy(summaryCountdownSeconds = value),
        )
    }

    suspend fun setActiveCountdownBeepsEnabled(value: Boolean) {
        val ready = readyProfile()
        fakeUserProfileRepo.updateWorkout(
            ready.profile.id,
            ready.preferences.workout.value.copy(countdownBeepsEnabled = value),
        )
    }

    suspend fun setActiveProfilePreferences(value: UserPreferences) {
        val initial = readyProfile()
        fakeUserProfileRepo.updateCore(
            initial.profile.id,
            initial.preferences.core.value.copy(
                bodyWeightKg = value.bodyWeightKg,
                weightUnit = value.weightUnit,
                weightIncrement = value.weightIncrement,
            ),
        )
        var ready = readyProfile()
        fakeUserProfileRepo.updateWorkout(
            ready.profile.id,
            ready.preferences.workout.value.copy(
                stopAtTop = value.stopAtTop,
                beepsEnabled = value.beepsEnabled,
                audioRepCountEnabled = value.audioRepCountEnabled,
                repCountTiming = value.repCountTiming,
                summaryCountdownSeconds = value.summaryCountdownSeconds,
                autoStartCountdownSeconds = value.autoStartCountdownSeconds,
                gamificationEnabled = value.gamificationEnabled,
                autoStartRoutine = value.autoStartRoutine,
                countdownBeepsEnabled = value.countdownBeepsEnabled,
                repSoundEnabled = value.repSoundEnabled,
                motionStartEnabled = value.motionStartEnabled,
                weightSuggestionsEnabled = value.weightSuggestionsEnabled,
                defaultRoutineExerciseUsePercentOfPR = value.defaultRoutineExerciseUsePercentOfPR,
                defaultRoutineExerciseWeightPercentOfPR = value.defaultRoutineExerciseWeightPercentOfPR,
                voiceStopEnabled = value.voiceStopEnabled,
            ),
        )
        ready = readyProfile()
        fakeUserProfileRepo.updateLed(
            ready.profile.id,
            ready.preferences.led.value.copy(
                colorScheme = value.colorScheme,
                discoModeUnlocked = value.discoModeUnlocked,
            ),
        )
        ready = readyProfile()
        fakeUserProfileRepo.updateVbt(
            ready.profile.id,
            ready.preferences.vbt.value.copy(
                enabled = value.vbtEnabled,
                velocityLossThresholdPercent = value.velocityLossThresholdPercent,
                autoEndOnVelocityLoss = value.autoEndOnVelocityLoss,
                defaultScalingBasis = value.defaultScalingBasis,
                verbalEncouragementEnabled = value.verbalEncouragementEnabled,
                vulgarModeEnabled = value.vulgarModeEnabled,
                vulgarTier = value.vulgarTier,
                dominatrixModeUnlocked = value.dominatrixModeUnlocked,
                dominatrixModeActive = value.dominatrixModeActive,
            ),
        )
        ready = readyProfile()
        fakeUserProfileRepo.updateLocalSafety(
            ready.profile.id,
            ready.localSafety.copy(
                safeWord = value.safeWord,
                safeWordCalibrated = value.safeWordCalibrated,
                adultsOnlyConfirmed = value.adultsOnlyConfirmed,
                adultsOnlyPrompted = value.adultsOnlyPrompted,
            ),
        )
        fakePrefsManager.setPreferences(
            fakePrefsManager.preferencesFlow.value.copy(
                enableVideoPlayback = value.enableVideoPlayback,
                autoBackupEnabled = value.autoBackupEnabled,
                backupDestination = value.backupDestination,
                language = value.language,
                velocityOneRepMaxBackfillDone = value.velocityOneRepMaxBackfillDone,
                bleCompatibilityMode = value.bleCompatibilityMode,
            ),
        )
    }

    /**
     * Cancel all DWSM coroutines to prevent UncompletedCoroutinesError.
     * Call this at the end of each test after assertions are complete.
     */
    fun cleanup() {
        dwsm.cleanup()
        dwsmJob.cancel()
    }
}
