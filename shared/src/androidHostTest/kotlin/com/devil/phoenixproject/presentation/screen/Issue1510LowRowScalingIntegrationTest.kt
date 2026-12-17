package com.devil.phoenixproject.presentation.screen

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import com.devil.phoenixproject.data.repository.CompletedSetRepository
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.PersonalMvtRepository
import com.devil.phoenixproject.data.repository.PersonalRecordRepository
import com.devil.phoenixproject.data.repository.ProfileExerciseBaselineRepository
import com.devil.phoenixproject.data.repository.SqlDelightCompletedSetRepository
import com.devil.phoenixproject.data.repository.SqlDelightPersonalMvtRepository
import com.devil.phoenixproject.data.repository.SqlDelightPersonalRecordRepository
import com.devil.phoenixproject.data.repository.SqlDelightProfileExerciseBaselineRepository
import com.devil.phoenixproject.data.repository.SqlDelightVelocityOneRepMaxRepository
import com.devil.phoenixproject.data.repository.SqlDelightWorkoutRepository
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.repository.VelocityOneRepMaxRepository
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.database.PhoenixDatabase
import com.devil.phoenixproject.di.domainModule
import com.devil.phoenixproject.domain.model.CompletedSet
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RackItem
import com.devil.phoenixproject.domain.model.RackItemBehavior
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.ScalingBasis
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.SetType
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.domain.usecase.ResolveRoutineScalingBaselineUseCase
import com.devil.phoenixproject.domain.usecase.RoutineScalingBaselineSource
import com.devil.phoenixproject.presentation.manager.SettingsManager
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.FakePreferencesManager
import com.devil.phoenixproject.testutil.FakeUserProfileRepository
import com.devil.phoenixproject.testutil.RENDER_PHONE
import com.devil.phoenixproject.testutil.seedExercise
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.Koin
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The same phase PR must coexist with both an unavailable and a usable Est. 1RM. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-$RENDER_PHONE")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Issue1510LowRowScalingIntegrationTest {
    @get:Rule
    val rule = createComposeRule()

    // JDBC's process-wide driver registry is shared with tests outside Robolectric's classloader.
    private val driver = AndroidSqliteDriver(
        schema = PhoenixDatabase.Schema,
        context = ApplicationProvider.getApplicationContext(),
        name = null,
        callback = object : AndroidSqliteDriver.Callback(PhoenixDatabase.Schema) {
            override fun onConfigure(db: SupportSQLiteDatabase) {
                db.setForeignKeyConstraintsEnabled(true)
            }
        },
    )
    private val database = PhoenixDatabase(driver)
    private val lowRow = Exercise(id = EXERCISE_ID, name = "Low Row", muscleGroup = "Back", equipment = "HANDLES")
    private val exercises = FakeExerciseRepository().apply { addExercise(lowRow) }
    private val workouts = SqlDelightWorkoutRepository(database, exercises)
    private val completedSets = SqlDelightCompletedSetRepository(database)
    private val records = SqlDelightPersonalRecordRepository(database)
    private val profiles = FakeUserProfileRepository().apply { setActiveProfileForTest(PROFILE) }
    private val scope = CoroutineScope(Dispatchers.Main)
    private val settings = SettingsManager(FakePreferencesManager(), profiles, scope)
    private lateinit var koin: Koin
    private val now = currentTimeMillis()
    private val mode = ProgramMode.OldSchool
    private val editing = mutableStateOf<RoutineExercise?>(null)
    private var saved: RoutineExercise? = null
    private val exercise = RoutineExercise(
        id = "row-in-routine",
        exercise = lowRow,
        orderIndex = 0,
        programMode = mode,
        setReps = listOf(10, 8),
        weightPerCableKg = 25f,
        setWeightsPerCableKg = listOf(25f, 30f),
        usePercentOfPR = true,
        scalingBasis = ScalingBasis.ESTIMATED_1RM,
        weightPercentOfPR = 75,
        setWeightsPercentOfPR = listOf(75, 90),
    )

    @Before
    fun setUp() {
        database.seedExercise(EXERCISE_ID, lowRow.name, lowRow.muscleGroup, lowRow.equipment)
        runBlocking {
            records.updatePhaseSpecificPRs(
                exerciseId = EXERCISE_ID,
                workoutMode = mode.displayName,
                timestamp = now - 60_000L,
                reps = 12,
                peakConcentricForceKg = 59.2f,
                peakEccentricForceKg = 0f,
                profileId = PROFILE,
            ).getOrThrow()
        }
        stopKoin()
        koin = startKoin {
            modules(
                domainModule,
                module {
                    single<UserProfileRepository> { profiles }
                    single<ExerciseRepository> { exercises }
                    single<WorkoutRepository> { workouts }
                    single<CompletedSetRepository> { completedSets }
                    single<PersonalRecordRepository> { records }
                    single<ProfileExerciseBaselineRepository> { SqlDelightProfileExerciseBaselineRepository(database) }
                    single<VelocityOneRepMaxRepository> { SqlDelightVelocityOneRepMaxRepository(database) }
                    single<PersonalMvtRepository> { SqlDelightPersonalMvtRepository(database) }
                },
            )
        }.koin
        rule.setScreen(ThemeMode.DARK) {
            editing.value?.let { row ->
                ExerciseEditBottomSheet(
                    exercise = row,
                    weightUnit = WeightUnit.LB,
                    enableVideoPlayback = false,
                    kgToDisplay = settings::kgToDisplay,
                    displayToKg = settings::displayToKg,
                    formatWeight = settings::formatWeight,
                    exerciseRepository = exercises,
                    personalRecordRepository = records,
                    onSave = {
                        saved = it
                        editing.value = null
                    },
                    onDismiss = { editing.value = null },
                )
            }
        }
    }

    @After
    fun tearDown() {
        editing.value = null
        rule.waitForIdle()
        scope.cancel()
        stopKoin()
        driver.close()
    }

    @Test
    fun phasePeakOnlyBlocksEstimateButExplicitMaxWeightUsesThePeak() = runBlocking {
        val original = records.getAllPRsForExercise(EXERCISE_ID, PROFILE)
        assertTrue(original.any { it.oneRepMax > 0f })
        assertUnavailable()

        rule.onNodeWithText("Max-weight PR").performScrollTo().performClick()
        awaitText("= 98.11 lb/cable") // 75% of the 59.2 kg peak, rounded to 44.5 kg.
        selectEightyPercent()
        awaitText("= 104.72 lb/cable")
        val reloaded = saveAndReopen(ScalingBasis.MAX_WEIGHT_PR)
        awaitText("= 104.72 lb/cable")
        verifyLaunch(reloaded, listOf(47.5f, 53.5f))
        assertEquals(original, records.getAllPRsForExercise(EXERCISE_ID, PROFILE))
    }

    @Test
    fun workingLoadSurvivesEditSaveReopenAndBothSetStarts() = runBlocking {
        commitWorkingSet()
        assertEstimatedLoads()
    }

    @Test
    fun displayOnlyHandlePreservesTheWorkingLoad() = runBlocking {
        val handle = RackItem(id = "handle", name = "Handle", weightKg = 0.5f, behavior = RackItemBehavior.DISPLAY_ONLY)
        commitWorkingSet(rackItems = listOf(handle))
        assertEstimatedLoads()
    }

    @Test
    fun manualStopCannotSupplyAnEstimate() = runBlocking {
        commitWorkingSet(endReason = SetEndReason.USER_STOPPED)
        assertUnavailable()
    }

    @Test
    fun unknownModifierProvenanceCannotSupplyAnEstimate() = runBlocking {
        commitWorkingSet(unknownModifier = true)
        assertUnavailable()
    }

    @Test
    fun anotherProfilesWorkingSetCannotSupplyAnEstimate() = runBlocking {
        commitWorkingSet(profile = "default")
        assertEquals("working-set", eligibleSets(profile = "default").single().id)
        assertUnavailable()
    }

    @Test
    fun previouslyBlockedRoutineResolvesAfterAQualifyingSetWithoutEditingTheRoutine() = runBlocking {
        val routine = persist(exercise.copy(weightPercentOfPR = 80, setWeightsPercentOfPR = listOf(80, 90)))
        open(routine.exercises.single())
        awaitText("No Est. 1RM source was found")
        verifyLaunch(routine, emptyList())
        editing.value = null
        rule.waitForIdle()

        commitWorkingSet()
        val reloaded = assertNotNull(workouts.getRoutineById(routine.id))
        open(reloaded.exercises.single())
        awaitText("Completed working-set estimate")
        awaitText("= 111.33 lb/cable")
        verifyLaunch(reloaded, listOf(50.5f, 56.5f))
    }

    private suspend fun commitWorkingSet(
        profile: String = PROFILE,
        endReason: SetEndReason = SetEndReason.TARGET_REPS_REACHED,
        unknownModifier: Boolean = false,
        rackItems: List<RackItem> = emptyList(),
    ) {
        val session = WorkoutSession(
            id = "local-row",
            timestamp = now - 60_000L,
            mode = mode.displayName,
            reps = 12,
            totalReps = 12,
            workingReps = 12,
            weightPerCableKg = 45f,
            exerciseId = EXERCISE_ID,
            profileId = profile,
            rackItemsJson = Json.encodeToString(rackItems),
        )
        val set = CompletedSet(
            id = "working-set",
            sessionId = session.id,
            plannedSetId = null,
            setNumber = 0,
            setType = SetType.STANDARD,
            actualReps = 12,
            actualWeightKg = 45f,
            loggedRpe = null,
            isPr = false,
            completedAt = now - 1_000L,
            setEndReason = endReason,
        )
        // Retain the model's fail-closed default only for unknown provenance.
        workouts.commitCompletedSet(
            session = if (unknownModifier) session else session.copy(routineModifierApplied = false),
            metrics = emptyList(),
            completedSet = set,
            repMetrics = emptyList(),
            repBiomechanics = emptyList(),
        )
        assertEquals(set, completedSets.getCompletedSets(session.id).single())
    }

    private suspend fun eligibleSets(profile: String = PROFILE) = completedSets.getEligibleWorkingSetsForOneRepMax(
        exerciseId = EXERCISE_ID,
        profileId = profile,
        mode = mode.displayName,
        completedAtSince = now - 28L * 24 * 60 * 60 * 1000,
        completedAtUntil = now,
    )

    private suspend fun estimate() = koin.get<ResolveRoutineScalingBaselineUseCase>()(
        EXERCISE_ID, mode, PROFILE, ScalingBasis.ESTIMATED_1RM,
    )

    private suspend fun assertEstimatedLoads() {
        assertEquals("working-set", eligibleSets().single().id)
        val baseline = assertNotNull(estimate())
        assertEquals(RoutineScalingBaselineSource.REP_DERIVED_ESTIMATE, baseline.source)
        assertEquals(63f, baseline.weightPerCableKg, 0.0001f)
        open(exercise.copy(scalingBasis = ScalingBasis.MAX_WEIGHT_PR))
        rule.onNodeWithText("Est. 1RM").performScrollTo().performClick()
        awaitText("Completed working-set estimate")
        awaitText("= 104.72 lb/cable") // 75% of 63 kg rounds to 47.5 kg.
        selectEightyPercent()
        awaitText("= 111.33 lb/cable")
        val reloaded = saveAndReopen(ScalingBasis.ESTIMATED_1RM)
        awaitText("Completed working-set estimate")
        awaitText("= 111.33 lb/cable")
        verifyLaunch(reloaded, listOf(50.5f, 56.5f))
    }

    private suspend fun assertUnavailable() {
        assertTrue(eligibleSets().isEmpty())
        assertNull(estimate())
        // An existing percentage routine may outlive its baseline.
        val routine = persist(exercise)
        open(routine.exercises.single())
        awaitText("No Est. 1RM source was found")
        awaitText("Personal records log peak load")
        rule.onNode(hasText("= ", substring = true) and hasText("/cable", substring = true)).assertDoesNotExist()
        rule.onNodeWithText("80%", substring = true).assertDoesNotExist()
        verifyLaunch(routine, emptyList())
    }

    private fun open(row: RoutineExercise) {
        editing.value = row
        awaitText("Concentric Personal Record")
        awaitText("130.51 lb/cable")
    }

    private fun awaitText(text: String) {
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun selectEightyPercent() {
        rule.onNodeWithText("80%", substring = true).performScrollTo().performClick()
        rule.waitForIdle()
    }

    private suspend fun persist(row: RoutineExercise): Routine {
        val routine = Routine(id = "row-routine", name = "Row", profileId = PROFILE, exercises = listOf(row))
        workouts.saveRoutine(routine)
        return assertNotNull(workouts.getRoutineById(routine.id))
    }

    private suspend fun saveAndReopen(basis: ScalingBasis): Routine {
        rule.onNodeWithText("Save").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Save").assertDoesNotExist()
        val routine = persist(assertNotNull(saved))
        val row = routine.exercises.single()
        assertTrue(row.usePercentOfPR)
        assertEquals(basis, row.scalingBasis)
        assertEquals(80, row.weightPercentOfPR)
        assertEquals(listOf(80, 90), row.setWeightsPercentOfPR)
        assertEquals(exercise.weightPerCableKg, row.weightPerCableKg)
        assertEquals(exercise.setWeightsPerCableKg, row.setWeightsPerCableKg)
        open(row)
        awaitText("Customized percentage")
        return routine
    }

    // Give the workout engine its own virtual clock, independent of Compose's test clock.
    private suspend fun verifyLaunch(routine: Routine, expectedKg: List<Float>) = withContext(Dispatchers.Default) {
        runTest(TestCoroutineScheduler()) {
            val harness = DWSMTestHarness(this, resolveWeightsUseCaseOverride = koin.get())
            try {
                harness.fakeUserProfileRepo.setActiveProfileForTest(PROFILE)
                harness.fakeExerciseRepo.addExercise(lowRow)
                harness.fakeBleRepo.simulateConnect("Vee_Test")
                advanceUntilIdle()
                val commands = harness.fakeBleRepo.programCommands
                if (expectedKg.isEmpty()) {
                    val error = backgroundScope.async(start = CoroutineStart.UNDISPATCHED) {
                        harness.coordinator.bleErrorEvents.first()
                    }
                    assertFalse(harness.routineFlowManager.loadRoutineAsync(routine))
                    assertEquals("Low Row", harness.coordinator.routineWeightFailure.value?.exerciseName)
                    assertEquals(ScalingBasis.ESTIMATED_1RM, harness.coordinator.routineWeightFailure.value?.basis)
                    assertFalse(error.isCompleted)
                    error.cancel()
                    assertNull(harness.coordinator.loadedRoutine.value)
                    assertIs<RoutineFlowState.NotInRoutine>(harness.coordinator.routineFlowState.value)
                    assertTrue(commands.isEmpty())
                    return@runTest
                }

                assertTrue(harness.routineFlowManager.loadRoutineAsync(routine))
                advanceUntilIdle()
                val loaded = assertNotNull(harness.coordinator.loadedRoutine.value).exercises.single()
                assertEquals(expectedKg, loaded.setWeightsPerCableKg)
                harness.dwsm.enterSetReady(0, 0)
                harness.dwsm.startSetFromReady()
                advanceUntilIdle()
                assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
                assertEquals(expectedKg.first(), commands.single().weightPerCableKg)

                harness.coordinator._repCount.value = RepCount(
                    workingReps = 10, totalReps = 10, isWarmupComplete = true,
                )
                harness.activeSessionEngine.handleSetCompletion(
                    harness.activeSessionEngine.currentExecutionLeaseForTest(),
                    SetEndReason.TARGET_REPS_REACHED,
                )
                advanceUntilIdle()
                assertEquals(expectedKg, commands.map { it.weightPerCableKg })
                assertEquals(8, harness.coordinator.workoutParameters.value.reps)
            } finally {
                harness.cleanup()
            }
        }
    }

    private companion object {
        const val EXERCISE_ID = "issue-1510-low-row"
        const val PROFILE = "row-profile"
    }
}
