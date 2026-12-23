package com.devil.phoenixproject.presentation.viewmodel

import com.devil.phoenixproject.presentation.components.select
import com.devil.phoenixproject.data.integration.HealthBackfillManager
import com.devil.phoenixproject.data.integration.HealthBodyWeightSample
import com.devil.phoenixproject.data.integration.HealthBodyWeightSyncManager
import com.devil.phoenixproject.data.integration.HealthIntegration
import com.devil.phoenixproject.data.integration.HealthIntegrationBodyWeightReader
import com.devil.phoenixproject.data.integration.IntegrationManager
import com.devil.phoenixproject.data.migration.RequiredMigrationGate
import com.devil.phoenixproject.data.migration.RequiredMigrationState
import com.devil.phoenixproject.data.sync.PortalTokenStorage
import com.devil.phoenixproject.domain.model.ConnectionStatus
import com.devil.phoenixproject.domain.model.IntegrationProvider
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.testutil.FakeCompletedSetRepository
import com.devil.phoenixproject.testutil.FakeExternalActivityRepository
import com.devil.phoenixproject.testutil.FakeExternalExerciseTemplateRepository
import com.devil.phoenixproject.testutil.FakeExternalMeasurementRepository
import com.devil.phoenixproject.testutil.FakeExternalProgramRepository
import com.devil.phoenixproject.testutil.FakeExternalRoutineRepository
import com.devil.phoenixproject.testutil.FakeIntegrationSyncCursorRepository
import com.devil.phoenixproject.testutil.FakePortalApiClient
import com.devil.phoenixproject.testutil.FakeUserProfileRepository
import com.devil.phoenixproject.testutil.FakeWorkoutRepository
import com.devil.phoenixproject.testutil.TestCoroutineRule
import com.russhwolf.settings.MapSettings
import io.mockk.coEvery
import io.mockk.mockk
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class IntegrationsViewModelTest {

    @get:Rule
    val testCoroutineRule = TestCoroutineRule()

    private lateinit var externalActivityRepo: FakeExternalActivityRepository
    private lateinit var externalRoutineRepo: FakeExternalRoutineRepository
    private lateinit var externalProgramRepo: FakeExternalProgramRepository
    private lateinit var externalMeasurementRepo: FakeExternalMeasurementRepository
    private lateinit var externalTemplateRepo: FakeExternalExerciseTemplateRepository
    private lateinit var cursorRepo: FakeIntegrationSyncCursorRepository
    private lateinit var workoutRepo: FakeWorkoutRepository
    private lateinit var completedSetRepo: FakeCompletedSetRepository
    private lateinit var userProfileRepo: FakeUserProfileRepository
    private lateinit var portalApi: FakePortalApiClient
    private lateinit var portalTokenStorage: PortalTokenStorage
    private lateinit var healthIntegration: HealthIntegration
    private lateinit var viewModel: IntegrationsViewModel

    @Before
    fun setUp() {
        externalActivityRepo = FakeExternalActivityRepository()
        externalRoutineRepo = FakeExternalRoutineRepository()
        externalProgramRepo = FakeExternalProgramRepository()
        externalMeasurementRepo = FakeExternalMeasurementRepository()
        externalTemplateRepo = FakeExternalExerciseTemplateRepository()
        cursorRepo = FakeIntegrationSyncCursorRepository()
        workoutRepo = FakeWorkoutRepository()
        completedSetRepo = FakeCompletedSetRepository()
        userProfileRepo = FakeUserProfileRepository().apply {
            setActiveProfileForTest(id = "default")
        }
        portalApi = FakePortalApiClient()
        portalTokenStorage = PortalTokenStorage(MapSettings())
        healthIntegration = mockk(relaxed = true)

        val integrationManager = IntegrationManager(
            apiClient = portalApi,
            activityRepository = externalActivityRepo,
            routineRepository = externalRoutineRepo,
            programRepository = externalProgramRepo,
            measurementRepository = externalMeasurementRepo,
            templateRepository = externalTemplateRepo,
            cursorRepository = cursorRepo,
        )
        val backfillManager = HealthBackfillManager(
            workoutRepository = workoutRepo,
            completedSetRepository = completedSetRepo,
            cursorRepository = cursorRepo,
            healthWriter = healthIntegration,
        )
        val migrationGate = object : RequiredMigrationGate {
            override val requiredMigrationState: StateFlow<RequiredMigrationState> =
                MutableStateFlow(RequiredMigrationState.Ready)

            override suspend fun awaitRequiredMigrations() = Unit
        }
        val bodyWeightSyncManager = HealthBodyWeightSyncManager(
            bodyWeightReader = HealthIntegrationBodyWeightReader(healthIntegration),
            externalActivityRepository = externalActivityRepo,
            externalMeasurementRepository = externalMeasurementRepo,
            requiredMigrationGate = migrationGate,
            userProfileRepository = userProfileRepo,
        )

        viewModel = IntegrationsViewModel(
            externalActivityRepo = externalActivityRepo,
            externalRoutineRepo = externalRoutineRepo,
            externalProgramRepo = externalProgramRepo,
            externalMeasurementRepo = externalMeasurementRepo,
            externalTemplateRepo = externalTemplateRepo,
            integrationManager = integrationManager,
            workoutRepository = workoutRepo,
            healthIntegration = healthIntegration,
            healthBackfillManager = backfillManager,
            healthBodyWeightSyncManager = bodyWeightSyncManager,
            userProfileRepository = userProfileRepo,
            portalTokenStorage = portalTokenStorage,
            powerHistoryExporter = power,
            strongWorker = testCoroutineRule.dispatcher,
        )
    }

    private val power = mockk<com.devil.phoenixproject.data.export.PowerHistoryExporter>()
    private val squat = com.devil.phoenixproject.domain.model.WorkoutSession(
        id = "set", timestamp = 1L, exerciseName = "Squat", routineSessionId = "morning",
    )

    private fun openTarget(): StrongExportDraft {
        workoutRepo.addSessions(listOf(squat, squat.copy(id = "other", routineSessionId = "evening", exerciseName = "Bench")))
        viewModel.strongExport.open(WeightUnit.LB)
        testCoroutineRule.dispatcher.scheduler.advanceUntilIdle()
        return assertNotNull(viewModel.strongExport.state.value)
    }

    private fun confirm(draft: StrongExportDraft) {
        val key = com.devil.phoenixproject.domain.model.WorkoutExportKey.RoutineExecution("default", "morning")
        viewModel.strongExport.confirm(draft.id, { it.selectOne(key) }, draft.index.selectOne(key))
    }

    @Test
    fun `only confirmed Strong rows reach saver and failed save revalidates on retry`() = runTest {
        coEvery { power.hasPowerData("default") } returns false
        val flow = viewModel.strongExport
        val draft = openTarget()
        confirm(draft)
        confirm(draft)
        advanceUntilIdle()
        val file = assertNotNull(flow.state.value?.output)
        assertEquals(com.devil.phoenixproject.data.integration.CsvExporter.generateTargetedStrongCsv(listOf(squat), WeightUnit.LB), file.content)
        assertNull(viewModel.uiState.value.csvContent)
        assertTrue(flow.finishSave(draft.id, file, false))
        workoutRepo.addSession(squat.copy(reps = 17))
        confirm(draft)
        advanceUntilIdle()
        val refreshed = assertNotNull(flow.state.value)
        assertTrue(refreshed.changed)
        assertNull(refreshed.output)
        confirm(refreshed)
        advanceUntilIdle()
        val retry = assertNotNull(flow.state.value?.output)
        assertTrue(!flow.finishSave(draft.id, file, true))
        assertTrue(flow.finishSave(draft.id, retry, true))
        assertNull(flow.state.value)
    }

    @Test
    fun `power lookup failure warns and continuing after deletion never broadens scope`() = runTest {
        coEvery { power.hasPowerData(any()) } throws IllegalStateException("lookup")
        val flow = viewModel.strongExport
        val draft = openTarget()
        confirm(draft)
        advanceUntilIdle()
        assertEquals(StrongExportPhase.Warning, flow.state.value?.phase)
        flow.choosePower(draft.id)
        assertEquals(StrongExportPhase.ConfirmPower, flow.state.value?.phase)
        flow.backToWarning(draft.id)
        workoutRepo.deleteSession(squat.id)
        flow.continueCsv(draft.id)
        advanceUntilIdle()
        assertTrue(assertNotNull(flow.state.value).changed)
        assertNull(flow.state.value?.output)
        assertNull(viewModel.uiState.value.csvContent)
    }

    @Test
    fun `continuing the power warning exports selected workout not full profile`() = runTest {
        coEvery { power.hasPowerData(any()) } returns true
        val draft = openTarget()
        val flow = viewModel.strongExport
        confirm(draft)
        advanceUntilIdle()
        flow.continueCsv(draft.id)
        advanceUntilIdle()
        val file = assertNotNull(flow.state.value?.output)
        assertEquals(com.devil.phoenixproject.data.integration.CsvExporter.generateTargetedStrongCsv(listOf(squat), WeightUnit.LB), file.content)
        assertTrue(!file.json)
        flow.dismiss(draft.id)
        assertTrue(!flow.canSave(draft.id, file))
        val next = openTarget()
        confirm(next)
        advanceUntilIdle()
        assertEquals(StrongExportPhase.Warning, flow.state.value?.phase)
        flow.dismiss(next.id)
        flow.continueCsv(next.id)
        advanceUntilIdle()
        assertNull(flow.state.value)
        assertNull(viewModel.uiState.value.csvContent)
    }

    @Test
    fun `profile switch or dismissal invalidates pending scoped disclosure`() = runTest {
        coEvery { power.hasPowerData(any()) } returns true
        val flow = viewModel.strongExport
        val draft = openTarget()
        confirm(draft)
        advanceUntilIdle()
        assertEquals(StrongExportPhase.Warning, flow.state.value?.phase)
        userProfileRepo.setActiveProfileForTest("other")
        userProfileRepo.setActiveProfileForTest("default")
        flow.continueCsv(draft.id)
        advanceUntilIdle()
        assertNull(flow.state.value)
        val next = openTarget()
        confirm(next)
        flow.dismiss(next.id)
        advanceUntilIdle()
        assertNull(flow.state.value)
    }

    @Test
    fun `changed units revoke pending bytes before handoff`() = runTest {
        coEvery { power.hasPowerData(any()) } returns false
        val draft = openTarget()
        val flow = viewModel.strongExport
        confirm(draft)
        advanceUntilIdle()
        val pending = assertNotNull(flow.state.value?.output)
        flow.updateUnit(draft.id, WeightUnit.KG)
        assertTrue(!flow.canSave(draft.id, pending))
        val refreshed = assertNotNull(flow.state.value)
        assertTrue(refreshed.changed)
        confirm(refreshed)
        advanceUntilIdle()
        assertEquals(com.devil.phoenixproject.data.integration.CsvExporter.generateTargetedStrongCsv(listOf(squat), WeightUnit.KG), flow.state.value?.output?.content)
    }

    @Test
    fun `new group in selected dates refreshes preview instead of writing`() = runTest {
        coEvery { power.hasPowerData(any()) } returns false
        val draft = openTarget()
        val dates = com.devil.phoenixproject.presentation.components.WorkoutExportScope1534.Dates(
            kotlinx.datetime.LocalDate(1969, 12, 31), kotlinx.datetime.LocalDate(1970, 1, 2),
        )
        val flow = viewModel.strongExport
        val original = dates.select(draft.index)
        workoutRepo.addSession(squat.copy(id = "new", routineSessionId = null))
        flow.confirm(draft.id, dates::select, original)
        advanceUntilIdle()
        val fresh = assertNotNull(flow.state.value)
        assertNull(fresh.output)
        assertTrue(fresh.changed)
        assertEquals(3, dates.select(fresh.index).groups.size)
    }

    @Test
    fun `profile switch during lookup drops late completion`() = runTest {
        val release = kotlinx.coroutines.CompletableDeferred<Boolean>()
        coEvery { power.hasPowerData(any()) } coAnswers { release.await() }
        val draft = openTarget()
        confirm(draft)
        advanceUntilIdle()
        assertEquals(StrongExportPhase.Preparing, viewModel.strongExport.state.value?.phase)
        userProfileRepo.setActiveProfileForTest("other")
        release.complete(false)
        advanceUntilIdle()
        assertNull(viewModel.strongExport.state.value)
    }

    @Test
    fun `separate confirmed JSON is owned by original profile and never becomes CSV`() = runTest {
        coEvery { power.hasPowerData(any()) } returns true
        coEvery { power.exportPowerData("default") } returns com.devil.phoenixproject.data.export.PowerHistoryExportResult("power.json", "{}", 1)
        val flow = viewModel.strongExport
        val draft = openTarget()
        confirm(draft)
        advanceUntilIdle()
        flow.choosePower(draft.id)
        assertNull(flow.state.value?.output)
        flow.confirmPower(draft.id)
        advanceUntilIdle()
        val file = assertNotNull(flow.state.value?.output)
        assertTrue(file.json)
        assertEquals("power.json", file.fileName)
        userProfileRepo.setActiveProfileForTest("other")
        assertTrue(!flow.canSave(draft.id, file))
        assertTrue(!flow.finishSave(draft.id, file, true))
        assertNull(viewModel.uiState.value.csvContent)
    }

    @Test
    fun `choosing power export requires separate full profile confirmation`() = runTest {
        viewModel.requestLegacyExport(WeightUnit.KG)
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.legacyExportConfirmation)

        viewModel.choosePowerDataExport()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.powerExportConfirmationVisible)
        assertNull(viewModel.uiState.value.powerExportResult)

        viewModel.backFromPowerExportConfirmation()
        assertNotNull(viewModel.uiState.value.legacyExportConfirmation)
        assertTrue(!viewModel.uiState.value.powerExportConfirmationVisible)
    }

    @Test
    fun `dismissed disclosure cannot later continue export`() = runTest {
        viewModel.requestLegacyExport(WeightUnit.KG)
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.legacyExportConfirmation)
        viewModel.dismissLegacyExportConfirmation()
        viewModel.exportWithoutPowerDetails(WeightUnit.KG)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.csvContent)
    }

    @Test
    fun `onHealthPermissionResult false preserves errorMessage alongside snackbar and settings events`() = runTest {
        coEvery { healthIntegration.hasPermissions() } returns false
        coEvery { healthIntegration.hasBodyWeightReadPermission() } returns false

        val events = mutableListOf<IntegrationUiEvent>()
        val collector = launch {
            viewModel.uiEvents.collect { events.add(it) }
        }
        advanceUntilIdle()

        viewModel.onHealthPermissionResult(granted = false)
        advanceUntilIdle()

        val errorMessage = viewModel.uiState.value.errorMessage
        assertNotNull(errorMessage)
        assertTrue(errorMessage.contains("Health permissions were not granted"))
        assertTrue(events.any { it is IntegrationUiEvent.Snackbar })
        assertTrue(events.any { it is IntegrationUiEvent.OpenHealthPermissionSettings })
        assertEquals(
            ConnectionStatus.ERROR,
            viewModel.uiState.value.integrationStatuses[IntegrationProvider.GOOGLE_HEALTH]?.status,
        )

        collector.cancel()
    }

    @Test
    fun `syncPreviousHealthWorkouts failure preserves errorMessage across finally`() = runTest {
        coEvery { healthIntegration.isAvailable() } returns true
        coEvery { healthIntegration.hasPermissions() } returns false

        viewModel.syncPreviousHealthWorkouts()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.operationLoading.isEmpty())
        val errorMessage = state.errorMessage
        assertNotNull(errorMessage)
        assertTrue(errorMessage.contains("Health sync failed:"))
    }

    @Test
    fun `body weight sync formats weight in active WeightUnit LB and KG`() = runTest {
        coEvery { healthIntegration.isAvailable() } returns true
        coEvery { healthIntegration.hasPermissions() } returns true
        coEvery { healthIntegration.hasBodyWeightReadPermission() } returns true
        coEvery { healthIntegration.readLatestScaleBodyWeight() } returns Result.success(
            HealthBodyWeightSample(
                weightKg = 80f,
                measuredAtMs = 1_700_000_000_000L,
                externalId = "bw-1",
            ),
        )

        userProfileRepo.mutateCore("default") { it.copy(weightUnit = WeightUnit.LB) }
        viewModel.onHealthPermissionResult(granted = true)
        advanceUntilIdle()

        val lbMessage = viewModel.uiState.value.successMessage
        assertNotNull(lbMessage)
        assertTrue(lbMessage.contains("176.4 lbs"), "Expected lbs formatting, got: $lbMessage")

        userProfileRepo.mutateCore("default") { it.copy(weightUnit = WeightUnit.KG) }
        viewModel.onHealthPermissionResult(granted = true)
        advanceUntilIdle()

        val kgMessage = viewModel.uiState.value.successMessage
        assertNotNull(kgMessage)
        assertTrue(kgMessage.contains("80 kg"), "Expected kg formatting, got: $kgMessage")
    }

    @Test
    fun `syncPreviousHealthWorkouts does not swallow CancellationException into errorMessage`() = runTest {
        coEvery { healthIntegration.isAvailable() } throws CancellationException("cancelled")

        viewModel.syncPreviousHealthWorkouts()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.operationLoading.isEmpty())
        assertNull(state.errorMessage)
    }
}
