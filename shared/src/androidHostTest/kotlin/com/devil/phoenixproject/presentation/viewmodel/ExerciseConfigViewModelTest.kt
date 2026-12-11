package com.devil.phoenixproject.presentation.viewmodel

import com.devil.phoenixproject.data.repository.CompletedSetRepository
import com.devil.phoenixproject.data.repository.PersonalRecordRepository
import com.devil.phoenixproject.data.repository.ProfileExerciseBaselineRepository
import com.devil.phoenixproject.data.repository.VelocityOneRepMaxEntity
import com.devil.phoenixproject.data.repository.VelocityOneRepMaxRepository
import com.devil.phoenixproject.domain.model.CompletedSet
import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.PRType
import com.devil.phoenixproject.domain.model.PersonalRecord
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.ScalingBasis
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.SetType
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutMode
import com.devil.phoenixproject.domain.model.WorkoutPhase
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.domain.assessment.AssessmentEngine
import com.devil.phoenixproject.domain.onerepmax.MvtProvider
import com.devil.phoenixproject.domain.onerepmax.VelocityOneRepMaxEstimator
import com.devil.phoenixproject.domain.onerepmax.WorkoutVelocityPoint
import com.devil.phoenixproject.domain.usecase.ComputeVelocityOneRepMaxUseCase
import com.devil.phoenixproject.domain.usecase.MvtExerciseView
import com.devil.phoenixproject.domain.usecase.ResolveRoutineScalingBaselineUseCase
import com.devil.phoenixproject.domain.usecase.RoutineScalingBaselineSource
import com.devil.phoenixproject.presentation.screen.shouldShowCableOnlyExerciseControls
import com.devil.phoenixproject.presentation.screen.shouldShowStopAtTopToggle
import com.devil.phoenixproject.testutil.FakeCompletedSetRepository
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.FakePersonalRecordRepository
import com.devil.phoenixproject.testutil.FakeProfileExerciseBaselineRepository
import com.devil.phoenixproject.testutil.FakeVelocityOneRepMaxRepository
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Test

class ExerciseConfigViewModelTest {

    @Test
    fun `editor uses supplied current velocity resolver instead of stored fallback`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val now = currentTimeMillis()
            val prs = FakePersonalRecordRepository()
            val baselines = FakeProfileExerciseBaselineRepository().apply { set("default", "bench-1", 60f, now) }
            val velocity = FakeVelocityOneRepMaxRepository()
            val completed = FakeCompletedSetRepository()
            val compute = ComputeVelocityOneRepMaxUseCase(
                workoutPoints = { _, _, _ -> listOf(
                    WorkoutVelocityPoint(40f, 1200f, now - 3, 5),
                    WorkoutVelocityPoint(60f, 900f, now - 2, 5),
                    WorkoutVelocityPoint(80f, 600f, now - 1, 5),
                ) },
                exerciseLookup = { object : MvtExerciseView {
                    override val name = "Bench Press"
                    override val muscleGroups = "Chest"
                    override val mvtOverrideMs = 0.3f
                } },
                personalMvtLookup = { _, _ -> null }, mvtProvider = MvtProvider(),
                estimator = VelocityOneRepMaxEstimator(AssessmentEngine()),
                persist = { _, _, _, _ -> error("unexpected history write") },
            )
            val resolver = ResolveRoutineScalingBaselineUseCase(prs, baselines, velocity, completed, { now }, compute)
            val viewModel = ExerciseConfigViewModel(prs, resolver)
            try {
                val exercise = benchRoutineExercise(
                    id = "velocity-preview", setReps = listOf(10), weightPerCableKg = 5f,
                    usePercentOfPR = true, weightPercentOfPR = 80,
                    setWeightsPercentOfPR = listOf(80), scalingBasis = ScalingBasis.ESTIMATED_1RM,
                )
                viewModel.initialize(exercise, WeightUnit.KG, { value, _ -> value }, { value, _ -> value })
                advanceUntilIdle()
                val expected = assertNotNull(resolver("bench-1", ProgramMode.OldSchool, "default", ScalingBasis.ESTIMATED_1RM))
                assertEquals(RoutineScalingBaselineSource.VELOCITY_ESTIMATE, expected.source)
                assertEquals(expected, viewModel.routineScalingBaseline.value)
                assertEquals(80f, viewModel.sets.value.single().weightPerCable)
            } finally { viewModel.clear() }
        } finally { Dispatchers.resetMain() }
    }

    @Test
    fun `disabling initially scaled exercise requires manual weight selection for every set`() = runTest {
        val viewModel = createViewModel()
        viewModel.initialize(
            benchRoutineExercise(id = "ambiguous", setReps = listOf(10, 10), weightPerCableKg = 40f,
                usePercentOfPR = true, weightPercentOfPR = 80),
            WeightUnit.KG, { value, _ -> value }, { value, _ -> value },
        )
        viewModel.onUsePercentOfPRChange(false)
        var saved: RoutineExercise? = null
        viewModel.onSave { saved = it }
        assertNull(saved)
        viewModel.updateWeight(viewModel.sets.value[0].id, 20f)
        viewModel.onSave { saved = it }
        assertNull(saved)
        viewModel.updateWeight(viewModel.sets.value[1].id, 25f)
        viewModel.onSave { saved = it }
        assertEquals(listOf(20f, 25f), saved?.setWeightsPerCableKg)
        viewModel.clear()
    }

    @Test
    fun `manual weights survive percentage editing and toggling off`() = runTest {
        val viewModel = createViewModel()
        viewModel.initialize(
            benchRoutineExercise(id = "manual", setReps = listOf(10), weightPerCableKg = 20f),
            WeightUnit.KG, { value, _ -> value }, { value, _ -> value },
        )
        viewModel.onUsePercentOfPRChange(true)
        viewModel.updateWeight(viewModel.sets.value.single().id, 40f)
        viewModel.onUsePercentOfPRChange(false)
        var saved: RoutineExercise? = null
        viewModel.onSave { saved = it }
        assertEquals(listOf(20f), saved?.setWeightsPerCableKg)
        viewModel.clear()
    }

    @Test
    fun `saving scaled preview preserves manual weights across repeat expansion and reopening`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repository = FakePersonalRecordRepository()
        repository.addRecord(weightPR(weight = 50f))
        val editor = createViewModel(personalRecordRepository = repository)
        try {
            editor.initialize(
                benchRoutineExercise(id = "roundtrip-manual", setReps = listOf(10, 8),
                    weightPerCableKg = 20f, setWeightsPerCableKg = listOf(20f, 25f)),
                WeightUnit.KG, { value, _ -> value }, { value, _ -> value },
            )
            advanceUntilIdle()
            editor.onUsePercentOfPRChange(true)
            editor.onRepeatCountChange(editor.sets.value[1].id, 2)
            assertEquals(listOf(40f, 40f), editor.sets.value.map { it.weightPerCable })
            var saved: RoutineExercise? = null
            editor.onSave { saved = it }
            val scaled = assertNotNull(saved)
            assertEquals(listOf(20f, 25f, 25f), scaled.setWeightsPerCableKg)
            assertEquals(20f, scaled.weightPerCableKg)
            val reopened = createViewModel(personalRecordRepository = repository)
            try {
                reopened.initialize(scaled, WeightUnit.KG, { value, _ -> value }, { value, _ -> value })
                advanceUntilIdle()
                reopened.onUsePercentOfPRChange(false)
                assertEquals(listOf(20f, 25f, 25f), reopened.sets.value.map { it.weightPerCable })
                assertFalse(reopened.manualWeightsValid.value)
            } finally { reopened.clear() }
        } finally {
            editor.clear()
            Dispatchers.resetMain()
        }
    }

    private fun currentVelocityEvidence(estimateKg: Float): ComputeVelocityOneRepMaxUseCase {
        val now = currentTimeMillis()
        return ComputeVelocityOneRepMaxUseCase(
            workoutPoints = { _, _, _ -> listOf(
                WorkoutVelocityPoint(estimateKg * 0.4f, 1200f, now - 3, 5),
                WorkoutVelocityPoint(estimateKg * 0.6f, 900f, now - 2, 5),
                WorkoutVelocityPoint(estimateKg * 0.8f, 600f, now - 1, 5),
            ) },
            exerciseLookup = { object : MvtExerciseView {
                override val name = "Bench Press"
                override val muscleGroups = "Chest"
                override val mvtOverrideMs = 0.3f
            } },
            personalMvtLookup = { _, _ -> null }, mvtProvider = MvtProvider(),
            estimator = VelocityOneRepMaxEstimator(AssessmentEngine()),
            persist = { _, _, _, _ -> error("unexpected history write") },
        )
    }

    private fun createViewModel(
        personalRecordRepository: PersonalRecordRepository? = null,
        velocityOneRepMaxRepository: VelocityOneRepMaxRepository? = null,
        baselineRepository: ProfileExerciseBaselineRepository = FakeProfileExerciseBaselineRepository(),
        completedSetRepository: CompletedSetRepository = FakeCompletedSetRepository(),
        compute: ComputeVelocityOneRepMaxUseCase? = null,
    ) = ExerciseConfigViewModel(
        personalRecordRepository = personalRecordRepository,
        scalingBaselineResolver = if (personalRecordRepository != null && velocityOneRepMaxRepository != null) {
            ResolveRoutineScalingBaselineUseCase(personalRecordRepository, baselineRepository, velocityOneRepMaxRepository, completedSetRepository, computeVelocityOneRepMax = compute)
        } else null,
    )

    @Test
    fun `initialize detects bodyweight exercise and forces duration mode`() = runTest {
        val viewModel = createViewModel()
        val exercise = RoutineExercise(
            id = "rex-1",
            exercise = Exercise(
                id = "bw-1",
                name = "Plank",
                muscleGroup = "Core",
                muscleGroups = "Core",
                equipment = "",
            ),
            orderIndex = 0,
            setReps = listOf(10),
            weightPerCableKg = 0f,
        )

        viewModel.initialize(
            exercise = exercise,
            unit = WeightUnit.KG,
            toDisplay = { value, _ -> value },
            toKg = { value, _ -> value },
        )

        assertEquals(ExerciseType.BODYWEIGHT, viewModel.exerciseType.value)
        assertEquals(SetMode.DURATION, viewModel.setMode.value)
    }

    @Test
    fun `addSet before initialize is ignored instead of touching uninitialized state`() {
        val viewModel = createViewModel()

        viewModel.addSet()

        assertTrue(viewModel.sets.value.isEmpty())
    }

    @Test
    fun `addSet after initialize appends a set`() = runTest {
        val viewModel = createViewModel()
        viewModel.initialize(
            exercise = RoutineExercise(
                id = "rex-add",
                exercise = Exercise(id = "cable-1", name = "Cable Row", muscleGroup = "Back", muscleGroups = "Back", equipment = "HANDLES"),
                orderIndex = 0,
                setReps = listOf(10, 10),
                weightPerCableKg = 20f,
            ),
            unit = WeightUnit.KG,
            toDisplay = { value, _ -> value },
            toKg = { value, _ -> value },
        )
        val before = viewModel.sets.value.size

        viewModel.addSet()

        assertEquals(before + 1, viewModel.sets.value.size)
    }

    @Test
    fun `bodyweight exercise hides cable-only configuration toggles`() {
        val bodyweightSets = listOf(SetConfiguration(setNumber = 1, reps = 10))

        assertFalse(shouldShowCableOnlyExerciseControls(ExerciseType.BODYWEIGHT))
        assertFalse(shouldShowStopAtTopToggle(ExerciseType.BODYWEIGHT, bodyweightSets))
    }

    @Test
    fun `standard exercise shows cable-only configuration toggles except stop at top for all AMRAP`() {
        assertTrue(shouldShowCableOnlyExerciseControls(ExerciseType.STANDARD))
        assertTrue(
            shouldShowStopAtTopToggle(
                ExerciseType.STANDARD,
                listOf(SetConfiguration(setNumber = 1, reps = 10)),
            ),
        )
        assertFalse(
            shouldShowStopAtTopToggle(
                ExerciseType.STANDARD,
                listOf(SetConfiguration(setNumber = 1, reps = null)),
            ),
        )
    }

    @Test
    fun `onSave applies uniform rest time when per-set rest disabled`() = runTest {
        val viewModel = createViewModel()
        val exercise = RoutineExercise(
            id = "rex-2",
            exercise = Exercise(
                id = "bench-1",
                name = "Bench Press",
                muscleGroup = "Chest",
                muscleGroups = "Chest",
                equipment = "BAR",
            ),
            orderIndex = 0,
            setReps = listOf(10, 8),
            weightPerCableKg = 20f,
            setWeightsPerCableKg = listOf(20f, 20f),
            programMode = ProgramMode.OldSchool,
            eccentricLoad = EccentricLoad.LOAD_100,
            echoLevel = EchoLevel.HARDER,
            setRestSeconds = listOf(60, 60),
            perSetRestTime = true,
        )

        viewModel.initialize(
            exercise = exercise,
            unit = WeightUnit.KG,
            toDisplay = { value, _ -> value },
            toKg = { value, _ -> value },
        )

        viewModel.onRestChange(90)
        viewModel.onPerSetRestTimeChange(false)

        val firstSetId = viewModel.sets.value.firstOrNull()?.id
        assertNotNull(firstSetId)
        viewModel.updateReps(firstSetId, 12)

        var saved: RoutineExercise? = null
        viewModel.onSave { updated -> saved = updated }

        assertNotNull(saved)
        assertEquals(12, saved.setReps.first())
        assertEquals(listOf(90, 90), saved.setRestSeconds)
    }

    @Test
    fun `percent of PR syncs visible set weights and saves resolved snapshots`() = runTest {
        val repository = FakePersonalRecordRepository().apply { addRecord(weightPR(weight = 50f)) }
        // Run the view model's loads on the test scheduler so the PR load cannot race the
        // toggle and set edits below from a worker thread.
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = createViewModel(personalRecordRepository = repository)
        try {
            val exercise = benchRoutineExercise(
                id = "rex-pr-sync",
                setReps = listOf(10, 10, 10),
                weightPerCableKg = 5f,
                setWeightsPerCableKg = listOf(5f, 5f, 5f),
            )

            viewModel.initialize(
                exercise = exercise,
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            assertEquals(5f, viewModel.sets.value.first().weightPerCable)

            advanceUntilIdle()
            assertEquals(50f, viewModel.currentExercisePR.value?.weightPerCableKg)
            viewModel.onUsePercentOfPRChange(true)

            assertEquals(listOf(40f, 40f, 40f), viewModel.sets.value.map { it.weightPerCable })
            viewModel.addSet()
            assertEquals(listOf(40f, 40f, 40f, 40f), viewModel.sets.value.map { it.weightPerCable })
            viewModel.deleteSet(3)
            assertEquals(listOf(40f, 40f, 40f), viewModel.sets.value.map { it.weightPerCable })

            var saved: RoutineExercise? = null
            viewModel.onSave { updated -> saved = updated }

            assertNotNull(saved)
            assertTrue(saved.usePercentOfPR)
            assertEquals(5f, saved.weightPerCableKg)
            assertEquals(listOf(5f, 5f, 5f), saved.setWeightsPerCableKg)
            assertEquals(listOf(80, 80, 80), saved.setWeightsPercentOfPR)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `percent of PR uses nearest half kg rounding when syncing set weights`() = runTest {
        val repository = FakePersonalRecordRepository().apply { addRecord(weightPR(weight = 47f)) }
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = createViewModel(personalRecordRepository = repository)
        try {
            val exercise = benchRoutineExercise(
                id = "rex-pr-rounding",
                setReps = listOf(10),
                weightPerCableKg = 5f,
                setWeightsPerCableKg = listOf(5f),
                usePercentOfPR = true,
                weightPercentOfPR = 80,
            )

            viewModel.initialize(
                exercise = exercise,
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            advanceUntilIdle()

            assertEquals(37.5f, viewModel.sets.value.first().weightPerCable)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `global PR percent preserves custom per-set percentages`() = runTest {
        val repository = FakePersonalRecordRepository()
        repository.addRecord(weightPR(weight = 50f))
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val viewModel = createViewModel(personalRecordRepository = repository)
            try {
                val exercise = benchRoutineExercise(
                    id = "rex-pr-custom",
                    setReps = listOf(10, 10, 10),
                    weightPerCableKg = 5f,
                    setWeightsPerCableKg = listOf(5f, 5f, 5f),
                    usePercentOfPR = true,
                    weightPercentOfPR = 80,
                    setWeightsPercentOfPR = listOf(80, 80, 80),
                )

                viewModel.initialize(
                    exercise = exercise,
                    unit = WeightUnit.KG,
                    toDisplay = { value, _ -> value },
                    toKg = { value, _ -> value },
                )
                advanceUntilIdle()
                assertEquals(listOf(40f, 40f, 40f), viewModel.sets.value.map { it.weightPerCable })

                viewModel.updateWeight(viewModel.sets.value.first().id, 45f)
                assertEquals(listOf(45f, 40f, 40f), viewModel.sets.value.map { it.weightPerCable })

                viewModel.onWeightPercentOfPRChange(85)
                assertEquals(listOf(45f, 42.5f, 42.5f), viewModel.sets.value.map { it.weightPerCable })

                viewModel.addSet()
                assertEquals(listOf(45f, 42.5f, 42.5f, 42.5f), viewModel.sets.value.map { it.weightPerCable })

                var saved: RoutineExercise? = null
                viewModel.onSave { updated -> saved = updated }

                assertNotNull(saved)
                assertEquals(85, saved.weightPercentOfPR)
                assertEquals(listOf(90, 85, 85, 85), saved.setWeightsPercentOfPR)
                assertEquals(listOf(5f, 5f, 5f, 5f), saved.setWeightsPerCableKg)
            } finally {
                viewModel.clear()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `pending percent edit preserves manually selected absolute after baseline resolves`() = runTest {
        val repository = FakePersonalRecordRepository()
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = createViewModel(personalRecordRepository = repository)
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(id = "pending-manual-absolute", setReps = listOf(10),
                    weightPerCableKg = 5f, usePercentOfPR = false),
                unit = WeightUnit.KG, toDisplay = { value, _ -> value }, toKg = { value, _ -> value },
            )
            advanceUntilIdle()
            val id = viewModel.sets.value.single().id
            viewModel.updateWeight(id, 20f)
            viewModel.onUsePercentOfPRChange(true)
            viewModel.updateWeight(id, 35f)
            assertNull(viewModel.rowPercentages.value[id])

            repository.addRecord(weightPR(weight = 50f))
            viewModel.loadPRForExercise("bench-1", "Old School")
            advanceUntilIdle()
            assertEquals(70, viewModel.rowPercentages.value[id])
            assertEquals(35f, viewModel.sets.value.single().weightPerCable)

            viewModel.onUsePercentOfPRChange(false)
            assertEquals(20f, viewModel.sets.value.single().weightPerCable)
            var saved: RoutineExercise? = null
            viewModel.onSave { saved = it }
            assertEquals(listOf(20f), requireNotNull(saved).setWeightsPerCableKg)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `row percentage state tracks pending edits and row identity`() = runTest {
        val repository = FakePersonalRecordRepository()
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = createViewModel(personalRecordRepository = repository)
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(id = "row-percent", setReps = listOf(10, 10), weightPerCableKg = 5f,
                    usePercentOfPR = true, weightPercentOfPR = 80, setWeightsPercentOfPR = listOf(80, 81)),
                unit = WeightUnit.KG, toDisplay = { value, _ -> value }, toKg = { value, _ -> value },
            )
            advanceUntilIdle()
            val ids = viewModel.sets.value.map { it.id }
            assertEquals(listOf(80, 81), ids.map { viewModel.rowPercentages.value[it] })
            viewModel.updateWeight(ids[1], 9f)
            assertEquals(null, viewModel.rowPercentages.value[ids[1]])
            repository.addRecord(weightPR(weight = 10f))
            viewModel.loadPRForExercise("bench-1", "Old School")
            advanceUntilIdle()
            assertEquals(90, viewModel.rowPercentages.value[ids[1]])
            viewModel.deleteSet(0)
            assertEquals(mapOf(ids[1] to 90), viewModel.rowPercentages.value)
            viewModel.addSet()
            assertEquals(listOf(90, 80), viewModel.sets.value.map { viewModel.rowPercentages.value[it.id] })
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `distinct row percentages remain visible when resolved weights round equally`() = runTest {
        val repository = FakePersonalRecordRepository()
        repository.addRecord(weightPR(weight = 10f))
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = createViewModel(personalRecordRepository = repository)
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(id = "rounded-row-percent", setReps = listOf(10, 10),
                    weightPerCableKg = 5f, usePercentOfPR = true, weightPercentOfPR = 80,
                    setWeightsPercentOfPR = listOf(80, 81)),
                unit = WeightUnit.KG, toDisplay = { value, _ -> value }, toKg = { value, _ -> value },
            )
            advanceUntilIdle()
            assertEquals(listOf(8f, 8f), viewModel.sets.value.map { it.weightPerCable })
            assertEquals(listOf(80, 81), viewModel.sets.value.map { viewModel.rowPercentages.value[it.id] })
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `default percent changes preserve pending weight edits until baseline arrives`() = runTest {
        val repository = FakePersonalRecordRepository()
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = createViewModel(personalRecordRepository = repository)
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(
                    id = "rex-pending-default-change",
                    setReps = listOf(10, 10, 10),
                    weightPerCableKg = 5f,
                    usePercentOfPR = true,
                    weightPercentOfPR = 80,
                    setWeightsPercentOfPR = listOf(80, 80, 90),
                ),
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            advanceUntilIdle()
            viewModel.updateWeight(viewModel.sets.value.first().id, 35f)
            viewModel.onWeightPercentOfPRChange(85)
            assertEquals(listOf(35f, 5f, 5f), viewModel.sets.value.map { it.weightPerCable })

            repository.addRecord(weightPR(weight = 50f))
            viewModel.loadPRForExercise("bench-1", "Old School")
            advanceUntilIdle()
            assertEquals(listOf(35f, 42.5f, 45f), viewModel.sets.value.map { it.weightPerCable })
            var saved: RoutineExercise? = null
            viewModel.onSave { saved = it }
            assertEquals(listOf(70, 85, 90), requireNotNull(saved).setWeightsPercentOfPR)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `pending edit survives default change when every stored row matches the default`() = runTest {
        val repository = FakePersonalRecordRepository()
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = createViewModel(personalRecordRepository = repository)
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(
                    id = "rex-pending-uniform-default",
                    setReps = listOf(10, 10),
                    weightPerCableKg = 5f,
                    usePercentOfPR = true,
                    setWeightsPercentOfPR = listOf(80, 80),
                ),
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            advanceUntilIdle()
            viewModel.updateWeight(viewModel.sets.value.first().id, 35f)
            viewModel.onWeightPercentOfPRChange(85)
            repository.addRecord(weightPR(weight = 50f))
            viewModel.loadPRForExercise("bench-1", "Old School")
            advanceUntilIdle()
            assertEquals(listOf(35f, 42.5f), viewModel.sets.value.map { it.weightPerCable })
            var saved: RoutineExercise? = null
            viewModel.onSave { saved = it }
            assertEquals(listOf(70, 85), requireNotNull(saved).setWeightsPercentOfPR)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `manual PR percent weight edit before PR load converts when PR becomes available`() = runTest {
        val repository = FakePersonalRecordRepository()
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val viewModel = createViewModel(personalRecordRepository = repository)
            try {
                val exercise = benchRoutineExercise(
                    id = "rex-pr-pending",
                    setReps = listOf(10, 10),
                    weightPerCableKg = 5f,
                    setWeightsPerCableKg = listOf(5f, 5f),
                    usePercentOfPR = true,
                    weightPercentOfPR = 80,
                    setWeightsPercentOfPR = listOf(80, 80),
                )

                viewModel.initialize(
                    exercise = exercise,
                    unit = WeightUnit.KG,
                    toDisplay = { value, _ -> value },
                    toKg = { value, _ -> value },
                )
                advanceUntilIdle()
                assertNull(viewModel.currentExercisePR.value)

                viewModel.updateWeight(viewModel.sets.value.first().id, 25f)
                assertEquals(listOf(25f, 5f), viewModel.sets.value.map { it.weightPerCable })

                repository.addRecord(weightPR(weight = 50f))
                viewModel.loadPRForExercise("bench-1", "Old School")
                advanceUntilIdle()

                assertEquals(listOf(25f, 40f), viewModel.sets.value.map { it.weightPerCable })

                var saved: RoutineExercise? = null
                viewModel.onSave { updated -> saved = updated }

                assertNotNull(saved)
                assertEquals(listOf(50, 80), saved.setWeightsPercentOfPR)
                assertEquals(listOf(5f, 5f), saved.setWeightsPerCableKg)
            } finally {
                viewModel.clear()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `delete set while PR percent disabled keeps percentages aligned when re-enabled`() = runTest {
        val repository = FakePersonalRecordRepository()
        repository.addRecord(weightPR(weight = 50f))
        // Run the view model's loads on the test scheduler. On the Dispatchers.Default fallback the
        // PR load's tail resync raced the toggle below from a worker thread and could overwrite the
        // restored absolutes with the scaled preview.
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = createViewModel(personalRecordRepository = repository)
        try {
            val exercise = benchRoutineExercise(
                id = "rex-pr-delete-disabled",
                setReps = listOf(10, 10, 10),
                weightPerCableKg = 5f,
                setWeightsPerCableKg = listOf(5f, 5f, 5f),
                usePercentOfPR = true,
                weightPercentOfPR = 80,
                setWeightsPercentOfPR = listOf(80, 90, 100),
            )

            viewModel.initialize(
                exercise = exercise,
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            advanceUntilIdle()
            assertEquals(listOf(40f, 45f, 50f), viewModel.sets.value.map { it.weightPerCable })

            viewModel.onUsePercentOfPRChange(false)
            // Percent off with a baseline active restores the authored absolutes ([5,5,5]);
            // the scaled preview ([40,45,50]) is not adopted into the saved absolutes.
            assertEquals(listOf(5f, 5f, 5f), viewModel.sets.value.map { it.weightPerCable })
            viewModel.deleteSet(0)
            assertEquals(listOf(5f, 5f), viewModel.sets.value.map { it.weightPerCable })

            viewModel.onUsePercentOfPRChange(true)
            assertEquals(listOf(45f, 50f), viewModel.sets.value.map { it.weightPerCable })

            var saved: RoutineExercise? = null
            viewModel.onSave { updated -> saved = updated }

            assertNotNull(saved)
            assertEquals(listOf(90, 100), saved.setWeightsPercentOfPR)
            assertEquals(listOf(5f, 5f), saved.setWeightsPerCableKg)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `late initialize-time loads do not reapply scaled weights after percent of PR is turned off`() = runTest {
        // A CONCENTRIC record answers the editor's Old School lookup on its first (preferred-phase)
        // call, so each weight-PR load makes exactly one repository call.
        val records = FakePersonalRecordRepository().apply {
            addRecord(weightPR(weight = 50f).copy(phase = WorkoutPhase.CONCENTRIC))
        }
        val releaseLateLoads = CompletableDeferred<Unit>()
        var weightPRLookups = 0
        // The first weight-PR lookup (the editor's PR load, launched first) answers at once, so the
        // scaled preview appears. The volume-PR lookup that ends that load, and the scaling-baseline
        // resolver's own weight-PR lookup, wait until after the toggle. The LOADING and preview
        // assertions below fail loudly if that ordering ever changes.
        val gatedRecords = object : PersonalRecordRepository by records {
            override suspend fun getBestWeightPR(
                exerciseId: String,
                workoutMode: String,
                profileId: String,
                phase: WorkoutPhase,
            ): PersonalRecord? {
                weightPRLookups += 1
                if (weightPRLookups > 1) releaseLateLoads.await()
                return records.getBestWeightPR(exerciseId, workoutMode, profileId, phase)
            }

            override suspend fun getBestVolumePR(
                exerciseId: String,
                workoutMode: String,
                profileId: String,
                phase: WorkoutPhase,
            ): PersonalRecord? {
                releaseLateLoads.await()
                return records.getBestVolumePR(exerciseId, workoutMode, profileId, phase)
            }
        }
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = createViewModel(
            personalRecordRepository = gatedRecords,
            velocityOneRepMaxRepository = FakeVelocityOneRepMaxRepository(),
        )
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(
                    id = "rex-pr-late-loads-after-toggle",
                    setReps = listOf(10, 10, 10),
                    weightPerCableKg = 5f,
                    setWeightsPerCableKg = listOf(5f, 5f, 5f),
                    usePercentOfPR = true,
                    weightPercentOfPR = 80,
                    setWeightsPercentOfPR = listOf(80, 90, 100),
                ),
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            advanceUntilIdle()
            assertEquals(listOf(40f, 45f, 50f), viewModel.sets.value.map { it.weightPerCable })
            assertEquals(ScalingBaselineLoadStatus.LOADING, viewModel.baselineLoadStatus.value)

            viewModel.onUsePercentOfPRChange(false)
            assertEquals(listOf(5f, 5f, 5f), viewModel.sets.value.map { it.weightPerCable })

            releaseLateLoads.complete(Unit)
            advanceUntilIdle()
            // Both late loads landed, and neither brought the scaled preview back.
            assertEquals(ScalingBaselineLoadStatus.AVAILABLE, viewModel.baselineLoadStatus.value)
            assertEquals(listOf(5f, 5f, 5f), viewModel.sets.value.map { it.weightPerCable })

            viewModel.onUsePercentOfPRChange(true)
            assertEquals(listOf(40f, 45f, 50f), viewModel.sets.value.map { it.weightPerCable })
        } finally {
            releaseLateLoads.complete(Unit)
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `initialize and save preserve default rack item ids`() = runTest {
        val viewModel = createViewModel()
        val exercise = benchRoutineExercise(
            id = "rex-rack-defaults",
            setReps = listOf(10),
            weightPerCableKg = 20f,
            defaultRackItemIds = listOf("vest", "assist"),
        )

        viewModel.initialize(
            exercise = exercise,
            unit = WeightUnit.KG,
            toDisplay = { value, _ -> value },
            toKg = { value, _ -> value },
        )

        assertEquals(listOf("vest", "assist"), viewModel.defaultRackItemIds.value)

        viewModel.onDefaultRackItemIdsChange(listOf("assist"))

        var saved: RoutineExercise? = null
        viewModel.onSave { updated -> saved = updated }

        assertNotNull(saved)
        assertEquals(listOf("assist"), saved.defaultRackItemIds)
    }

    @Test
    fun `initialize reloads PR lookup when active profile changes`() = runTest {
        val repository = FakePersonalRecordRepository().apply {
            addRecord(weightPR(weight = 55f))
            addRecord(weightPR(weight = 72.5f).copy(id = 2, timestamp = 2_000L, profileId = "profile-b"))
        }
        var pumpLookupRan = false
        repository.beforeGetBestWeightPRReturn = { _, workoutMode, _, _ ->
            if (workoutMode == "Pump") pumpLookupRan = true
        }
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = createViewModel(personalRecordRepository = repository)
        try {
            val exercise = RoutineExercise(
                id = "rex-3",
                exercise = Exercise(
                    id = "bench-1",
                    name = "Bench Press",
                    muscleGroup = "Chest",
                    muscleGroups = "Chest",
                    equipment = "BAR",
                ),
                orderIndex = 0,
                setReps = listOf(10),
                weightPerCableKg = 20f,
                programMode = ProgramMode.OldSchool,
                eccentricLoad = EccentricLoad.LOAD_100,
                echoLevel = EchoLevel.HARDER,
            )

            viewModel.initialize(
                exercise = exercise,
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
                profileId = "default",
            )
            advanceUntilIdle()
            assertEquals(55f, viewModel.currentExercisePR.value?.weightPerCableKg)

            viewModel.initialize(
                exercise = exercise,
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
                profileId = "profile-b",
            )
            advanceUntilIdle()
            assertEquals(72.5f, viewModel.currentExercisePR.value?.weightPerCableKg)

            viewModel.loadPRForExercise("bench-1", "Pump")
            advanceUntilIdle()
            assertTrue(pumpLookupRan, "The Pump lookup should have run")
            // The explicitly requested mode does not match the editor's active mode; its late
            // result must not clear the current profile/mode PR.
            assertEquals(72.5f, viewModel.currentExercisePR.value?.weightPerCableKg)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `initialize uses concentric PR for normal workout setup and ignores higher eccentric PR`() = runTest {
        val repository = FakePersonalRecordRepository().apply {
            addRecord(weightPR(weight = 35f))
            addRecord(weightPR(weight = 45f).copy(id = 2, phase = WorkoutPhase.CONCENTRIC))
            addRecord(weightPR(weight = 90f).copy(id = 3, phase = WorkoutPhase.ECCENTRIC))
        }
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = createViewModel(personalRecordRepository = repository)
        try {
            val exercise = benchRoutineExercise(
                id = "rex-phase",
                setReps = listOf(10),
                weightPerCableKg = 20f,
            )

            viewModel.initialize(
                exercise = exercise,
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
                profileId = "default",
            )
            advanceUntilIdle()

            assertEquals(WorkoutPhase.CONCENTRIC, viewModel.currentExercisePR.value?.phase)
            assertEquals(45f, viewModel.currentExercisePR.value?.weightPerCableKg)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `velocity-only estimated baseline remains available from another selected basis`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val velocityRepository = FakeVelocityOneRepMaxRepository().apply {
            latestPassing = VelocityOneRepMaxEntity(
                id = 1L,
                exerciseId = "bench-1",
                estimatedPerCableKg = 80f,
                mvtUsedMs = 0.3f,
                r2 = 0.98f,
                distinctLoads = 4,
                passedQualityGate = true,
                computedAt = currentTimeMillis(),
                profileId = "default",
            )
        }
        val viewModel = createViewModel(
            personalRecordRepository = FakePersonalRecordRepository(),
            velocityOneRepMaxRepository = velocityRepository,
            compute = currentVelocityEvidence(80f),
        )
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(
                    id = "rex-velocity-only-availability",
                    setReps = listOf(10),
                    weightPerCableKg = 25f,
                    scalingBasis = ScalingBasis.MAX_WEIGHT_PR,
                ),
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            advanceUntilIdle()

            assertEquals(ScalingBasis.MAX_WEIGHT_PR, viewModel.effectiveScalingBasis())
            assertNull(viewModel.baselineKgForCurrentBasis())
            assertTrue(viewModel.estimatedOneRepMaxBaselineAvailable.value)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `estimated baseline cache is reused within and evicted across contexts`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        var eligibleSetLookups = 0
        val completedSets = object : CompletedSetRepository by FakeCompletedSetRepository() {
            override suspend fun getEligibleWorkingSetsForOneRepMax(
                exerciseId: String,
                profileId: String,
                mode: String,
                completedAtSince: Long,
                completedAtUntil: Long,
            ): List<CompletedSet> {
                eligibleSetLookups += 1
                return listOf(
                    CompletedSet(
                        id = "eligible-baseline-set",
                        sessionId = "eligible-baseline-session",
                        plannedSetId = "planned-set-1",
                        setNumber = 0,
                        setType = SetType.STANDARD,
                        actualReps = 10,
                        actualWeightKg = 50f,
                        loggedRpe = null,
                        isPr = false,
                        completedAt = currentTimeMillis(),
                        setEndReason = SetEndReason.TARGET_REPS_REACHED,
                    ),
                )
            }
        }
        val viewModel = createViewModel(
            personalRecordRepository = FakePersonalRecordRepository(),
            velocityOneRepMaxRepository = FakeVelocityOneRepMaxRepository(),
            completedSetRepository = completedSets,
        )
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(
                    id = "rex-reused-estimated-lookup",
                    setReps = listOf(10),
                    weightPerCableKg = 25f,
                    scalingBasis = ScalingBasis.MAX_WEIGHT_PR,
                ),
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            advanceUntilIdle()
            assertTrue(viewModel.estimatedOneRepMaxBaselineAvailable.value)
            assertEquals(1, eligibleSetLookups)

            viewModel.onScalingBasisChange(ScalingBasis.ESTIMATED_1RM)
            advanceUntilIdle()
            assertEquals("REP_DERIVED_ESTIMATE", viewModel.routineScalingBaseline.value?.source?.name)
            assertEquals(1, eligibleSetLookups)

            viewModel.onScalingBasisChange(ScalingBasis.MAX_VOLUME_PR)
            advanceUntilIdle()
            assertEquals(1, eligibleSetLookups)

            viewModel.onSelectedModeChange(WorkoutMode.Pump)
            advanceUntilIdle()
            assertEquals(2, eligibleSetLookups)

            viewModel.onSelectedModeChange(WorkoutMode.OldSchool)
            advanceUntilIdle()
            assertEquals(3, eligibleSetLookups)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `overlapping estimated availability and basis selection share an in-flight candidate lookup`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        var eligibleSetLookups = 0
        val completedQueryStarted = CompletableDeferred<Unit>()
        val releaseCompletedQuery = CompletableDeferred<Unit>()
        val completedSets = object : CompletedSetRepository by FakeCompletedSetRepository() {
            override suspend fun getEligibleWorkingSetsForOneRepMax(
                exerciseId: String,
                profileId: String,
                mode: String,
                completedAtSince: Long,
                completedAtUntil: Long,
            ): List<CompletedSet> {
                eligibleSetLookups += 1
                completedQueryStarted.complete(Unit)
                releaseCompletedQuery.await()
                return listOf(
                    CompletedSet(
                        id = "overlapping-estimated-baseline-set",
                        sessionId = "overlapping-estimated-baseline-session",
                        plannedSetId = "planned-set-1",
                        setNumber = 0,
                        setType = SetType.STANDARD,
                        actualReps = 10,
                        actualWeightKg = 50f,
                        loggedRpe = null,
                        isPr = false,
                        completedAt = currentTimeMillis(),
                        setEndReason = SetEndReason.TARGET_REPS_REACHED,
                    ),
                )
            }
        }
        val viewModel = createViewModel(
            personalRecordRepository = FakePersonalRecordRepository(),
            velocityOneRepMaxRepository = FakeVelocityOneRepMaxRepository(),
            completedSetRepository = completedSets,
        )
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(
                    id = "rex-overlapping-estimated-lookup",
                    setReps = listOf(10),
                    weightPerCableKg = 25f,
                    scalingBasis = ScalingBasis.MAX_WEIGHT_PR,
                ),
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            advanceUntilIdle()
            assertTrue(completedQueryStarted.isCompleted)
            assertEquals(1, eligibleSetLookups)

            viewModel.onScalingBasisChange(ScalingBasis.ESTIMATED_1RM)
            advanceUntilIdle()
            assertEquals(1, eligibleSetLookups)

            releaseCompletedQuery.complete(Unit)
            advanceUntilIdle()

            assertEquals("REP_DERIVED_ESTIMATE", viewModel.routineScalingBaseline.value?.source?.name)
            assertEquals(ScalingBaselineLoadStatus.AVAILABLE, viewModel.baselineLoadStatus.value)
        } finally {
            releaseCompletedQuery.complete(Unit)
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `initial estimated baseline lookup runs once after PR loading`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        var eligibleSetLookups = 0
        val completedSets = object : CompletedSetRepository by FakeCompletedSetRepository() {
            override suspend fun getEligibleWorkingSetsForOneRepMax(
                exerciseId: String,
                profileId: String,
                mode: String,
                completedAtSince: Long,
                completedAtUntil: Long,
            ): List<CompletedSet> {
                eligibleSetLookups += 1
                return emptyList()
            }
        }
        val viewModel = createViewModel(
            personalRecordRepository = FakePersonalRecordRepository(),
            velocityOneRepMaxRepository = FakeVelocityOneRepMaxRepository(),
            completedSetRepository = completedSets,
        )
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(
                    id = "rex-estimated-single-lookup",
                    setReps = listOf(10),
                    weightPerCableKg = 25f,
                    usePercentOfPR = true,
                    scalingBasis = ScalingBasis.ESTIMATED_1RM,
                ),
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            advanceUntilIdle()

            assertEquals(1, eligibleSetLookups)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `estimated baseline availability is reused when selected after basis changes`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        var eligibleSetLookups = 0
        val completedSets = object : CompletedSetRepository by FakeCompletedSetRepository() {
            override suspend fun getEligibleWorkingSetsForOneRepMax(
                exerciseId: String,
                profileId: String,
                mode: String,
                completedAtSince: Long,
                completedAtUntil: Long,
            ): List<CompletedSet> {
                eligibleSetLookups += 1
                return emptyList()
            }
        }
        val velocityRepository = FakeVelocityOneRepMaxRepository().apply {
            latestPassing = VelocityOneRepMaxEntity(
                id = 1L,
                exerciseId = "bench-1",
                estimatedPerCableKg = 80f,
                mvtUsedMs = 0.3f,
                r2 = 0.98f,
                distinctLoads = 4,
                passedQualityGate = true,
                computedAt = currentTimeMillis(),
                profileId = "default",
            )
        }
        val viewModel = createViewModel(
            personalRecordRepository = FakePersonalRecordRepository().apply {
                addRecord(weightPR(weight = 100f))
            },
            velocityOneRepMaxRepository = velocityRepository,
            completedSetRepository = completedSets,
            compute = currentVelocityEvidence(80f),
        )
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(
                    id = "rex-estimated-availability-reuse",
                    setReps = listOf(10),
                    weightPerCableKg = 25f,
                    scalingBasis = ScalingBasis.MAX_WEIGHT_PR,
                ),
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            advanceUntilIdle()

            assertEquals(1, eligibleSetLookups)
            assertTrue(viewModel.estimatedOneRepMaxBaselineAvailable.value)
            assertEquals(100f, viewModel.baselineKgForCurrentBasis())
            assertEquals(ScalingBaselineLoadStatus.AVAILABLE, viewModel.baselineLoadStatus.value)

            viewModel.onScalingBasisChange(ScalingBasis.MAX_VOLUME_PR)
            advanceUntilIdle()
            viewModel.onScalingBasisChange(ScalingBasis.ESTIMATED_1RM)
            advanceUntilIdle()

            assertEquals(1, eligibleSetLookups)
            assertTrue(viewModel.estimatedOneRepMaxBaselineAvailable.value)
            assertEquals(80f, viewModel.baselineKgForCurrentBasis())
            assertEquals(ScalingBaselineLoadStatus.AVAILABLE, viewModel.baselineLoadStatus.value)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `pending scaled weight blocks save until baseline resolves`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = createViewModel(
            personalRecordRepository = FakePersonalRecordRepository().apply {
                addRecord(weightPR(weight = 100f).copy(timestamp = currentTimeMillis()))
            },
            velocityOneRepMaxRepository = FakeVelocityOneRepMaxRepository(),
        )
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(
                    id = "pending-save",
                    setReps = listOf(10),
                    weightPerCableKg = 25f,
                    setWeightsPerCableKg = listOf(25f),
                    usePercentOfPR = true,
                    setWeightsPercentOfPR = listOf(80),
                    scalingBasis = ScalingBasis.MAX_WEIGHT_PR,
                ),
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            viewModel.updateWeight(viewModel.sets.value.single().id, 90f)
            var saved: RoutineExercise? = null
            viewModel.onSave { saved = it }
            assertNull(saved)
            assertEquals(90f, viewModel.sets.value.single().weightPerCable)

            advanceUntilIdle()
            viewModel.onSave { saved = it }
            assertEquals(listOf(90), saved?.setWeightsPercentOfPR)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `unavailable pending weights can be saved manually including copied rows`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = createViewModel(
            personalRecordRepository = FakePersonalRecordRepository(),
            velocityOneRepMaxRepository = FakeVelocityOneRepMaxRepository(),
        )
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(
                    id = "pending-manual", setReps = listOf(10), weightPerCableKg = 25f,
                    setWeightsPerCableKg = listOf(25f), usePercentOfPR = true,
                    setWeightsPercentOfPR = listOf(80), scalingBasis = ScalingBasis.MAX_WEIGHT_PR,
                ),
                unit = WeightUnit.KG, toDisplay = { value, _ -> value }, toKg = { value, _ -> value },
            )
            advanceUntilIdle()
            viewModel.updateWeight(viewModel.sets.value.single().id, 35f)
            viewModel.addSet()
            viewModel.deleteSet(0)
            assertTrue(viewModel.hasPendingPercentWeightEdits.value)
            var saved: RoutineExercise? = null
            viewModel.onSave { saved = it }
            assertNull(saved)
            viewModel.onUsePercentOfPRChange(false)
            assertEquals(25f, viewModel.sets.value.single().weightPerCable)
            assertFalse(viewModel.hasPendingPercentWeightEdits.value)
            viewModel.updateWeight(viewModel.sets.value.single().id, 35f)
            viewModel.onSave { saved = it }
            assertEquals(listOf(35f), saved?.setWeightsPerCableKg)
            assertEquals(false, saved?.usePercentOfPR)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `edited scaled weight does not replace saved absolute when baseline becomes unavailable`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val personalRecords = FakePersonalRecordRepository().apply {
            addRecord(weightPR(weight = 100f).copy(timestamp = currentTimeMillis()))
        }
        val viewModel = createViewModel(
            personalRecordRepository = personalRecords,
            velocityOneRepMaxRepository = FakeVelocityOneRepMaxRepository(),
        )
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(
                    id = "rex-authored-absolute-after-basis-change",
                    setReps = listOf(10),
                    weightPerCableKg = 25f,
                    setWeightsPerCableKg = listOf(25f),
                    usePercentOfPR = true,
                    setWeightsPercentOfPR = listOf(80),
                    scalingBasis = ScalingBasis.MAX_WEIGHT_PR,
                ),
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            advanceUntilIdle()
            assertEquals(listOf(80f), viewModel.sets.value.map { it.weightPerCable })

            viewModel.updateWeight(viewModel.sets.value.single().id, 90f)
            assertEquals(listOf(90f), viewModel.sets.value.map { it.weightPerCable })
            viewModel.onScalingBasisChange(ScalingBasis.ESTIMATED_1RM)
            advanceUntilIdle()

            assertEquals(ScalingBaselineLoadStatus.UNAVAILABLE, viewModel.baselineLoadStatus.value)
            assertEquals(listOf(25f), viewModel.sets.value.map { it.weightPerCable })
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `unavailable scaling basis restores saved absolute weights after an estimated preview`() = runTest {
        val personalRecords = FakePersonalRecordRepository().apply {
            addRecord(weightPR(weight = 100f).copy(timestamp = currentTimeMillis()))
        }
        val velocityRepository = FakeVelocityOneRepMaxRepository()
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val viewModel = createViewModel(
                personalRecordRepository = personalRecords,
                velocityOneRepMaxRepository = velocityRepository,
            )
            try {
                viewModel.initialize(
                    exercise = benchRoutineExercise(
                        id = "rex-baseline-fallback-after-context-change",
                        setReps = listOf(10, 10),
                        weightPerCableKg = 25f,
                        setWeightsPerCableKg = listOf(25f, 30f),
                        usePercentOfPR = true,
                        weightPercentOfPR = 80,
                        setWeightsPercentOfPR = listOf(80, 80),
                        scalingBasis = ScalingBasis.MAX_WEIGHT_PR,
                    ),
                    unit = WeightUnit.KG,
                    toDisplay = { value, _ -> value },
                    toKg = { value, _ -> value },
                )
                advanceUntilIdle()
                assertEquals(100f, viewModel.baselineKgForCurrentBasis())
                assertEquals(listOf(80f, 80f), viewModel.sets.value.map { it.weightPerCable })

                viewModel.onScalingBasisChange(ScalingBasis.ESTIMATED_1RM)
                assertEquals(ScalingBaselineLoadStatus.LOADING, viewModel.baselineLoadStatus.value)
                assertEquals(listOf(25f, 30f), viewModel.sets.value.map { it.weightPerCable })
                advanceUntilIdle()

                assertEquals(ScalingBasis.ESTIMATED_1RM, viewModel.effectiveScalingBasis())
                assertEquals(ScalingBaselineLoadStatus.UNAVAILABLE, viewModel.baselineLoadStatus.value)
                assertEquals(listOf(25f, 30f), viewModel.sets.value.map { it.weightPerCable })

                var saved: RoutineExercise? = null
                viewModel.onSave { updated -> saved = updated }

                assertNotNull(saved)
                assertEquals(listOf(25f, 30f), saved.setWeightsPerCableKg)
            } finally {
                viewModel.clear()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `estimated baseline shows loading then unavailable without changing saved absolute weights`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = createViewModel(
            personalRecordRepository = FakePersonalRecordRepository(),
            velocityOneRepMaxRepository = FakeVelocityOneRepMaxRepository(),
            completedSetRepository = FakeCompletedSetRepository(),
        )
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(
                    id = "rex-estimated-unavailable",
                    setReps = listOf(10, 8),
                    weightPerCableKg = 25f,
                    setWeightsPerCableKg = listOf(25f, 30f),
                    usePercentOfPR = true,
                    scalingBasis = ScalingBasis.ESTIMATED_1RM,
                ),
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )

            assertEquals(ScalingBaselineLoadStatus.LOADING, viewModel.baselineLoadStatus.value)
            assertNull(viewModel.baselineResolutionReason.value)
            assertNull(viewModel.baselineUnavailableCause.value)
            advanceUntilIdle()

            assertEquals(ScalingBaselineLoadStatus.UNAVAILABLE, viewModel.baselineLoadStatus.value)
            assertFalse(viewModel.baselineResolutionReason.value.isNullOrBlank())
            assertEquals(ScalingBaselineUnavailableCause.NO_SOURCE, viewModel.baselineUnavailableCause.value)
            assertEquals(listOf(25f, 30f), viewModel.sets.value.map { it.weightPerCable })
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `issue 1510 a phase PR alone leaves Est 1RM without a source and still offers Max-weight PR`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        // The reporter's shape: a concentric (peak-force) PR of 130.5 lb x 12 and no
        // eligible working set, velocity fit or stored 1RM.
        val records = FakePersonalRecordRepository().apply {
            addRecord(
                PersonalRecord(
                    exerciseId = "bench-1",
                    exerciseName = "Bench Press",
                    weightPerCableKg = 59.2f,
                    reps = 12,
                    oneRepMax = 0f,
                    timestamp = 1L,
                    workoutMode = "Old School",
                    volume = 59.2f * 12,
                    phase = WorkoutPhase.CONCENTRIC,
                ),
            )
        }
        val viewModel = createViewModel(
            personalRecordRepository = records,
            velocityOneRepMaxRepository = FakeVelocityOneRepMaxRepository(),
        )
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(
                    id = "rex-1510",
                    setReps = listOf(12),
                    weightPerCableKg = 50f,
                    setWeightsPerCableKg = listOf(50f),
                    usePercentOfPR = true,
                    scalingBasis = ScalingBasis.ESTIMATED_1RM,
                ),
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            advanceUntilIdle()

            assertEquals(59.2f, viewModel.currentExercisePR.value?.weightPerCableKg)
            assertNull(viewModel.routineScalingBaseline.value)
            assertNull(viewModel.baselineKgForCurrentBasis())
            assertEquals(ScalingBaselineUnavailableCause.NO_SOURCE, viewModel.baselineUnavailableCause.value)

            viewModel.onScalingBasisChange(ScalingBasis.MAX_WEIGHT_PR)
            advanceUntilIdle()

            assertEquals(ScalingBaselineLoadStatus.AVAILABLE, viewModel.baselineLoadStatus.value)
            assertNull(viewModel.baselineUnavailableCause.value)
            assertEquals(59.2f, viewModel.baselineKgForCurrentBasis())
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `estimated baseline lookup failure is reported as a failure, not a missing source`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val failingSets = object : FakeCompletedSetRepository() {
            override suspend fun getEligibleWorkingSetsForOneRepMax(
                exerciseId: String,
                profileId: String,
                mode: String,
                completedAtSince: Long,
                completedAtUntil: Long,
            ): List<CompletedSet> = throw IllegalStateException("database unavailable")
        }
        val viewModel = createViewModel(
            personalRecordRepository = FakePersonalRecordRepository(),
            velocityOneRepMaxRepository = FakeVelocityOneRepMaxRepository(),
            completedSetRepository = failingSets,
        )
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(
                    id = "rex-estimated-failed",
                    setReps = listOf(10),
                    weightPerCableKg = 25f,
                    usePercentOfPR = true,
                    scalingBasis = ScalingBasis.ESTIMATED_1RM,
                ),
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            advanceUntilIdle()

            assertEquals(ScalingBaselineLoadStatus.UNAVAILABLE, viewModel.baselineLoadStatus.value)
            assertEquals(ScalingBaselineUnavailableCause.LOOKUP_FAILED, viewModel.baselineUnavailableCause.value)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `missing resolver is reported as lookup unavailable`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = createViewModel()
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(
                    id = "rex-no-resolver",
                    setReps = listOf(10),
                    weightPerCableKg = 25f,
                    usePercentOfPR = true,
                    scalingBasis = ScalingBasis.ESTIMATED_1RM,
                ),
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            advanceUntilIdle()

            assertEquals(ScalingBaselineLoadStatus.UNAVAILABLE, viewModel.baselineLoadStatus.value)
            assertEquals(ScalingBaselineUnavailableCause.LOOKUP_UNAVAILABLE, viewModel.baselineUnavailableCause.value)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `estimated stored baseline preview rounds to half kilograms`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val baselineRepository = FakeProfileExerciseBaselineRepository()
        baselineRepository.set("default", "bench-1", 100.4f, currentTimeMillis())
        val viewModel = createViewModel(
            personalRecordRepository = FakePersonalRecordRepository(),
            velocityOneRepMaxRepository = FakeVelocityOneRepMaxRepository(),
            baselineRepository = baselineRepository,
            completedSetRepository = FakeCompletedSetRepository(),
        )
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(
                    id = "rex-estimated-rounding",
                    setReps = listOf(10),
                    weightPerCableKg = 25f,
                    setWeightsPerCableKg = listOf(25f),
                    usePercentOfPR = true,
                    weightPercentOfPR = 80,
                    setWeightsPercentOfPR = listOf(80),
                    scalingBasis = ScalingBasis.ESTIMATED_1RM,
                ),
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            advanceUntilIdle()

            assertEquals(ScalingBaselineLoadStatus.AVAILABLE, viewModel.baselineLoadStatus.value)
            assertEquals(80.5f, viewModel.sets.value.single().weightPerCable)
            assertEquals(100.4f, viewModel.baselineKgForCurrentBasis())
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `stale baseline results are ignored after mode basis and exercise changes`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val oldSchoolResult = CompletableDeferred<List<CompletedSet>>()
        val pumpResult = CompletableDeferred<List<CompletedSet>>()
        val newExerciseResult = CompletableDeferred<List<CompletedSet>>()
        val completedSets = object : CompletedSetRepository by FakeCompletedSetRepository() {
            override suspend fun getEligibleWorkingSetsForOneRepMax(
                exerciseId: String,
                profileId: String,
                mode: String,
                completedAtSince: Long,
                completedAtUntil: Long,
            ): List<CompletedSet> = when (exerciseId to mode) {
                "bench-1" to ProgramMode.OldSchool.displayName -> oldSchoolResult.await()
                "bench-1" to ProgramMode.Pump.displayName -> pumpResult.await()
                "row-2" to ProgramMode.OldSchool.displayName -> newExerciseResult.await()
                else -> emptyList()
            }
        }
        val now = currentTimeMillis()
        fun candidate(id: String, weightKg: Float, completedAt: Long) = CompletedSet(
            id = id,
            sessionId = "$id-session",
            plannedSetId = null,
            setNumber = 0,
            setType = SetType.STANDARD,
            actualReps = 10,
            actualWeightKg = weightKg,
            loggedRpe = null,
            isPr = false,
            completedAt = completedAt,
            setEndReason = SetEndReason.TARGET_REPS_REACHED,
        )
        val viewModel = createViewModel(
            personalRecordRepository = FakePersonalRecordRepository(),
            velocityOneRepMaxRepository = FakeVelocityOneRepMaxRepository(),
            completedSetRepository = completedSets,
        )
        try {
            viewModel.initialize(
                exercise = benchRoutineExercise(
                    id = "rex-stale-bench",
                    setReps = listOf(10),
                    weightPerCableKg = 25f,
                    setWeightsPerCableKg = listOf(25f),
                    usePercentOfPR = true,
                    scalingBasis = ScalingBasis.ESTIMATED_1RM,
                ),
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            viewModel.onSelectedModeChange(WorkoutMode.Pump)
            viewModel.onScalingBasisChange(ScalingBasis.MAX_VOLUME_PR)
            viewModel.onScalingBasisChange(ScalingBasis.ESTIMATED_1RM)
            viewModel.initialize(
                exercise = benchRoutineExercise(
                    id = "rex-stale-row",
                    setReps = listOf(10),
                    weightPerCableKg = 25f,
                    setWeightsPerCableKg = listOf(25f),
                    usePercentOfPR = true,
                    scalingBasis = ScalingBasis.ESTIMATED_1RM,
                ).copy(
                    exercise = Exercise(id = "row-2", name = "Cable Row", muscleGroup = "Back", equipment = "BAR"),
                ),
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            advanceUntilIdle()

            newExerciseResult.complete(listOf(candidate("current-row", 90f, now)))
            advanceUntilIdle()
            assertEquals(ScalingBaselineLoadStatus.AVAILABLE, viewModel.baselineLoadStatus.value)
            assertEquals(120f, viewModel.baselineKgForCurrentBasis())
            assertEquals(96f, viewModel.sets.value.single().weightPerCable)

            oldSchoolResult.complete(listOf(candidate("stale-old-school", 60f, now - 2_000L)))
            pumpResult.complete(listOf(candidate("stale-pump", 65f, now - 1_000L)))
            advanceUntilIdle()

            assertEquals(120f, viewModel.baselineKgForCurrentBasis())
            assertEquals(96f, viewModel.sets.value.single().weightPerCable)
        } finally {
            oldSchoolResult.complete(emptyList())
            pumpResult.complete(emptyList())
            newExerciseResult.complete(emptyList())
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `estimated baseline cache refreshes after changing profile away and back`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val lookups = mutableMapOf<Pair<String, String>, Int>()
        val setsByContext = mutableMapOf<Pair<String, String>, List<CompletedSet>>()
        val completedSets = object : CompletedSetRepository by FakeCompletedSetRepository() {
            override suspend fun getEligibleWorkingSetsForOneRepMax(
                exerciseId: String,
                profileId: String,
                mode: String,
                completedAtSince: Long,
                completedAtUntil: Long,
            ): List<CompletedSet> {
                val context = exerciseId to mode
                lookups[context] = (lookups[context] ?: 0) + 1
                return setsByContext[context].orEmpty()
            }
        }
        val now = currentTimeMillis()
        fun candidate(id: String, weightKg: Float) = CompletedSet(
            id = id,
            sessionId = "$id-session",
            plannedSetId = null,
            setNumber = 0,
            setType = SetType.STANDARD,
            actualReps = 10,
            actualWeightKg = weightKg,
            loggedRpe = null,
            isPr = false,
            completedAt = now,
            setEndReason = SetEndReason.TARGET_REPS_REACHED,
        )
        val oldSchoolContext = "bench-1" to ProgramMode.OldSchool.displayName
        setsByContext[oldSchoolContext] = listOf(candidate("old-school-first", 60f))
        val routineExercise = benchRoutineExercise(
            id = "rex-baseline-cache-context",
            setReps = listOf(10),
            weightPerCableKg = 25f,
            scalingBasis = ScalingBasis.ESTIMATED_1RM,
        )
        val viewModel = createViewModel(
            personalRecordRepository = FakePersonalRecordRepository(),
            velocityOneRepMaxRepository = FakeVelocityOneRepMaxRepository(),
            completedSetRepository = completedSets,
        )
        try {
            viewModel.initialize(
                exercise = routineExercise,
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
            )
            advanceUntilIdle()
            assertEquals(80f, viewModel.routineScalingBaseline.value?.weightPerCableKg)
            assertEquals(1, lookups[oldSchoolContext])

            setsByContext[oldSchoolContext] = listOf(candidate("old-school-updated", 75f))
            viewModel.initialize(
                exercise = routineExercise,
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
                profileId = "alternate-profile",
            )
            advanceUntilIdle()
            assertEquals(100f, viewModel.routineScalingBaseline.value?.weightPerCableKg)
            assertEquals(2, lookups[oldSchoolContext])

            viewModel.initialize(
                exercise = routineExercise,
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
                profileId = "default",
            )
            advanceUntilIdle()

            assertEquals(100f, viewModel.routineScalingBaseline.value?.weightPerCableKg)
            assertEquals(3, lookups[oldSchoolContext])
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `updateWeight in percent mode preserves absolutes for no-baseline restore`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val personalRecords = FakePersonalRecordRepository().apply {
                addRecord(weightPR(weight = 50f))
            }
            val viewModel = createViewModel(
                personalRecordRepository = personalRecords,
                velocityOneRepMaxRepository = FakeVelocityOneRepMaxRepository(),
            )
            try {
                viewModel.initialize(
                    exercise = benchRoutineExercise(
                        id = "rex-typed-absolute",
                        setReps = listOf(10, 10),
                        weightPerCableKg = 5f,
                        setWeightsPerCableKg = listOf(5f, 5f),
                        usePercentOfPR = true,
                        weightPercentOfPR = 80,
                        setWeightsPercentOfPR = listOf(80, 80),
                        scalingBasis = ScalingBasis.MAX_WEIGHT_PR,
                    ),
                    unit = WeightUnit.KG,
                    toDisplay = { value, _ -> value },
                    toKg = { value, _ -> value },
                )
                advanceUntilIdle()
                assertEquals(listOf(40f, 40f), viewModel.sets.value.map { it.weightPerCable })

                viewModel.updateWeight(viewModel.sets.value.first().id, 45f)
                assertEquals(listOf(45f, 40f), viewModel.sets.value.map { it.weightPerCable })

                // A scaled edit changes the percentage, not the stored manual weight.
                viewModel.onScalingBasisChange(ScalingBasis.ESTIMATED_1RM)
                advanceUntilIdle()
                assertEquals(listOf(5f, 5f), viewModel.sets.value.map { it.weightPerCable })
            } finally {
                viewModel.clear()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `toggling percent off with a baseline active restores authored absolutes instead of the scaled preview`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val personalRecords = FakePersonalRecordRepository().apply {
                addRecord(weightPR(weight = 50f))
            }
            val viewModel = createViewModel(
                personalRecordRepository = personalRecords,
                velocityOneRepMaxRepository = FakeVelocityOneRepMaxRepository(),
            )
            try {
                viewModel.initialize(
                    exercise = benchRoutineExercise(
                        id = "rex-percent-off-restore",
                        setReps = listOf(10, 10),
                        weightPerCableKg = 5f,
                        setWeightsPerCableKg = listOf(5f, 5f),
                        usePercentOfPR = true,
                        weightPercentOfPR = 80,
                        setWeightsPercentOfPR = listOf(80, 80),
                        scalingBasis = ScalingBasis.MAX_WEIGHT_PR,
                    ),
                    unit = WeightUnit.KG,
                    toDisplay = { value, _ -> value },
                    toKg = { value, _ -> value },
                )
                advanceUntilIdle()
                assertEquals(listOf(40f, 40f), viewModel.sets.value.map { it.weightPerCable })

                viewModel.onUsePercentOfPRChange(false)
                // Authored absolutes are restored; the scaled preview is not persisted.
                assertEquals(listOf(5f, 5f), viewModel.sets.value.map { it.weightPerCable })

                viewModel.onUsePercentOfPRChange(true)
                assertEquals(listOf(40f, 40f), viewModel.sets.value.map { it.weightPerCable })
                viewModel.onUsePercentOfPRChange(false)
                assertEquals(listOf(5f, 5f), viewModel.sets.value.map { it.weightPerCable })
            } finally {
                viewModel.clear()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `loadPRForExercise does not start a second baseline request after loadRoutineScalingBaseline`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var eligibleReads = 0
            val completedSets = object : CompletedSetRepository by FakeCompletedSetRepository() {
                override suspend fun getEligibleWorkingSetsForOneRepMax(
                    exerciseId: String,
                    profileId: String,
                    mode: String,
                    completedAtSince: Long,
                    completedAtUntil: Long,
                ): List<CompletedSet> {
                    eligibleReads += 1
                    return emptyList()
                }
            }
            val viewModel = createViewModel(
                personalRecordRepository = FakePersonalRecordRepository(),
                velocityOneRepMaxRepository = FakeVelocityOneRepMaxRepository(),
                completedSetRepository = completedSets,
            )
            try {
                viewModel.initialize(
                    exercise = benchRoutineExercise(
                        id = "rex-no-duplicate-baseline",
                        setReps = listOf(10),
                        weightPerCableKg = 25f,
                        setWeightsPerCableKg = listOf(25f),
                        usePercentOfPR = true,
                        scalingBasis = ScalingBasis.ESTIMATED_1RM,
                    ),
                    unit = WeightUnit.KG,
                    toDisplay = { value, _ -> value },
                    toKg = { value, _ -> value },
                )
                advanceUntilIdle()
                // initialize's loadPRForExercise + loadRoutineScalingBaseline must produce
                // exactly one baseline request (one resolver query).
                assertEquals(1, eligibleReads)

                viewModel.loadPRForExercise("bench-1", "Old School")
                advanceUntilIdle()
                // The PR load path must not start a second baseline request.
                assertEquals(1, eligibleReads)
            } finally {
                viewModel.clear()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `estimatedOneRepMaxBaselineAvailable is true when only an estimated 1RM baseline exists`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val velocityRepository = FakeVelocityOneRepMaxRepository().apply {
                latestPassing = VelocityOneRepMaxEntity(
                    id = 1L,
                    exerciseId = "bench-1",
                    estimatedPerCableKg = 100f,
                    mvtUsedMs = 0.3f,
                    r2 = 0.98f,
                    distinctLoads = 4,
                    passedQualityGate = true,
                    computedAt = currentTimeMillis(),
                    profileId = "default",
                )
            }
            val viewModel = createViewModel(
                personalRecordRepository = FakePersonalRecordRepository(),
                velocityOneRepMaxRepository = velocityRepository,
                compute = currentVelocityEvidence(100f),
            )
            try {
                viewModel.initialize(
                    exercise = benchRoutineExercise(
                        id = "rex-estimated-only-availability",
                        setReps = listOf(10),
                        weightPerCableKg = 25f,
                        setWeightsPerCableKg = listOf(25f),
                        scalingBasis = ScalingBasis.MAX_WEIGHT_PR,
                    ),
                    unit = WeightUnit.KG,
                    toDisplay = { value, _ -> value },
                    toKg = { value, _ -> value },
                )
                advanceUntilIdle()

                // No max-weight/max-volume PR and no stored 1RM: the ESTIMATED_1RM probe
                // still makes scaling available, without touching the visible preview.
                assertTrue(viewModel.estimatedOneRepMaxBaselineAvailable.value)
                assertNull(viewModel.baselineKgForCurrentBasis())
                assertNull(viewModel.routineScalingBaseline.value)
            } finally {
                viewModel.clear()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `initialize and save preserve explicit scalingBasis`() = runTest {
        val viewModel = createViewModel()
        val exercise = benchRoutineExercise(
            id = "rex-scaling-basis",
            setReps = listOf(10),
            weightPerCableKg = 20f,
            scalingBasis = ScalingBasis.ESTIMATED_1RM,
        )

        viewModel.initialize(
            exercise = exercise,
            unit = WeightUnit.KG,
            toDisplay = { value, _ -> value },
            toKg = { value, _ -> value },
        )

        assertEquals(ScalingBasis.ESTIMATED_1RM, viewModel.scalingBasis.value)

        viewModel.onScalingBasisChange(ScalingBasis.MAX_VOLUME_PR)
        assertEquals(ScalingBasis.MAX_VOLUME_PR, viewModel.scalingBasis.value)

        var saved: RoutineExercise? = null
        viewModel.onSave { updated -> saved = updated }

        assertNotNull(saved)
        assertEquals(ScalingBasis.MAX_VOLUME_PR, saved.scalingBasis)
    }

    @Test
    fun `legacy null scalingBasis with MAX_VOLUME prType resolves basis and baseline to volume PR`() = runTest {
        // Max-weight PR (heavier) and a distinct max-volume PR (lighter, more reps)
        val repository = FakePersonalRecordRepository().apply {
            addRecord(weightPR(weight = 60f).copy(reps = 3, oneRepMax = 66f, volume = 180f))
            addRecord(
                weightPR(weight = 40f).copy(
                    id = 2,
                    reps = 12,
                    oneRepMax = 56f,
                    timestamp = 2_000L,
                    prType = PRType.MAX_VOLUME,
                    volume = 480f,
                ),
            )
        }
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = createViewModel(personalRecordRepository = repository)
        try {
            val exercise = benchRoutineExercise(
                id = "rex-legacy-volume",
                setReps = listOf(10),
                weightPerCableKg = 5f,
                setWeightsPerCableKg = listOf(5f),
                usePercentOfPR = true,
                weightPercentOfPR = 80,
                // Legacy upgraded row: no explicit scalingBasis, but prTypeForScaling = MAX_VOLUME
                scalingBasis = null,
                prTypeForScaling = PRType.MAX_VOLUME,
            )

            viewModel.initialize(
                exercise = exercise,
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
                profileId = "default",
            )

            // Editor basis must derive to MAX_VOLUME_PR (not default MAX_WEIGHT_PR)
            assertEquals(ScalingBasis.MAX_VOLUME_PR, viewModel.effectiveScalingBasis())
            advanceUntilIdle()
            // Baseline + per-set weights resolve off the VOLUME PR (40kg), not the weight PR (60kg).
            assertEquals(40f, viewModel.baselineKgForCurrentBasis())
            // Per-set rows must re-sync to 80% of the volume PR once it loads (Finding B).
            assertEquals(32f, viewModel.sets.value.first().weightPerCable)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `initialize with null scalingBasis derives from prTypeForScaling`() = runTest {
        val viewModel = createViewModel()
        val exercise = benchRoutineExercise(
            id = "rex-scaling-null",
            setReps = listOf(10),
            weightPerCableKg = 20f,
        )

        viewModel.initialize(
            exercise = exercise,
            unit = WeightUnit.KG,
            toDisplay = { value, _ -> value },
            toKg = { value, _ -> value },
        )

        // null scalingBasis means back-compat derivation — effectiveScalingBasis should derive
        assertNull(viewModel.scalingBasis.value)

        var saved: RoutineExercise? = null
        viewModel.onSave { updated -> saved = updated }

        assertNotNull(saved)
        assertNull(saved.scalingBasis)
        assertEquals(ScalingBasis.MAX_WEIGHT_PR, saved.effectiveScalingBasis)
    }

    @Test
    fun `editor preview uses same profile cross mode baseline when selected mode has none`() = runTest {
        val prRepository = FakePersonalRecordRepository()
        val velocityRepository = FakeVelocityOneRepMaxRepository()
        val baselineRepository = FakeProfileExerciseBaselineRepository()
        prRepository.addRecord(
            PersonalRecord(
                id = 595,
                exerciseId = "bench-1",
                exerciseName = "Bench Press",
                weightPerCableKg = 60f,
                reps = 5,
                oneRepMax = 72f,
                timestamp = 2_000L,
                workoutMode = "Pump",
                prType = PRType.MAX_WEIGHT,
                volume = 300f,
                profileId = "default",
            ),
        )

        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = createViewModel(prRepository, velocityRepository, baselineRepository)
        try {
            val exercise = benchRoutineExercise(
                id = "rex-cross-mode-preview",
                setReps = listOf(10),
                weightPerCableKg = 5f,
                setWeightsPerCableKg = listOf(5f),
                usePercentOfPR = true,
                weightPercentOfPR = 80,
                scalingBasis = ScalingBasis.MAX_WEIGHT_PR,
            )

            viewModel.initialize(
                exercise = exercise,
                unit = WeightUnit.KG,
                toDisplay = { value, _ -> value },
                toKg = { value, _ -> value },
                profileId = "default",
            )
            advanceUntilIdle()

            assertNull(viewModel.currentExercisePR.value)
            assertEquals(60f, viewModel.baselineKgForCurrentBasis())
            assertEquals(48f, viewModel.sets.value.first().weightPerCable)
        } finally {
            viewModel.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `drop set defaults disabled with null minimum`() = runTest {
        val viewModel = createViewModel()
        viewModel.initialize(
            exercise = benchRoutineExercise(id = "rex-drop-default", setReps = listOf(8), weightPerCableKg = 20f),
            unit = WeightUnit.KG,
            toDisplay = { value, _ -> value },
            toKg = { value, _ -> value },
        )

        assertFalse(viewModel.dropSetEnabled.value)
        assertNull(viewModel.dropSetMinWeightKg.value)
        assertTrue(viewModel.isDropSetMinWeightValid.value)
    }

    @Test
    fun `drop set loads existing enabled floor and blocks invalid save`() = runTest {
        val viewModel = createViewModel()
        viewModel.initialize(
            exercise = benchRoutineExercise(
                id = "rex-drop-load",
                setReps = listOf(8),
                weightPerCableKg = 20f,
                dropSetEnabled = true,
                dropSetMinWeightKg = 8f,
            ),
            unit = WeightUnit.KG,
            toDisplay = { value, _ -> value },
            toKg = { value, _ -> value },
        )

        assertTrue(viewModel.dropSetEnabled.value)
        assertEquals(8f, viewModel.dropSetMinWeightKg.value)

        viewModel.onDropSetMinWeightKgChange(0f)
        assertFalse(viewModel.isDropSetMinWeightValid.value)
        var saved: RoutineExercise? = null
        viewModel.onSave { updated -> saved = updated }
        assertNull(saved)

        viewModel.onDropSetMinWeightKgChange(Float.NaN)
        assertFalse(viewModel.isDropSetMinWeightValid.value)
        viewModel.onDropSetMinWeightKgChange(-1f)
        assertFalse(viewModel.isDropSetMinWeightValid.value)

        viewModel.onDropSetMinWeightKgChange(6f)
        assertTrue(viewModel.isDropSetMinWeightValid.value)
        viewModel.onSave { updated -> saved = updated }
        val persisted = requireNotNull(saved)
        assertTrue(persisted.dropSetEnabled)
        assertEquals(6f, persisted.dropSetMinWeightKg)
    }

    @Test
    fun `drop set conversion stays canonical kilograms`() = runTest {
        val viewModel = createViewModel()
        viewModel.initialize(
            exercise = benchRoutineExercise(
                id = "rex-drop-lb",
                setReps = listOf(8),
                weightPerCableKg = 20f,
                dropSetEnabled = true,
                dropSetMinWeightKg = 10f,
            ),
            unit = WeightUnit.LB,
            toDisplay = { value, _ -> value * 2f },
            toKg = { value, _ -> value / 2f },
        )

        assertEquals(10f, viewModel.dropSetMinWeightKg.value)
        viewModel.onDropSetMinWeightKgChange(12f)
        var saved: RoutineExercise? = null
        viewModel.onSave { updated -> saved = updated }
        assertEquals(12f, saved?.dropSetMinWeightKg)
    }

    @Test
    fun `changing away from Old School preserves drop set values without blocking save`() = runTest {
        val viewModel = createViewModel()
        viewModel.initialize(
            exercise = benchRoutineExercise(
                id = "rex-drop-mode",
                setReps = listOf(8),
                weightPerCableKg = 20f,
                dropSetEnabled = true,
                dropSetMinWeightKg = 5f,
            ),
            unit = WeightUnit.KG,
            toDisplay = { value, _ -> value },
            toKg = { value, _ -> value },
        )

        viewModel.onDropSetMinWeightKgChange(null)
        assertFalse(viewModel.isDropSetMinWeightValid.value)
        viewModel.onSelectedModeChange(WorkoutMode.Pump)
        assertTrue(viewModel.isDropSetMinWeightValid.value)
        assertTrue(viewModel.dropSetEnabled.value)

        var saved: RoutineExercise? = null
        viewModel.onSave { updated -> saved = updated }
        val whileInactive = requireNotNull(saved)
        assertTrue(whileInactive.dropSetEnabled)
        assertNull(whileInactive.dropSetMinWeightKg)

        viewModel.onSelectedModeChange(WorkoutMode.OldSchool)
        assertFalse(viewModel.isDropSetMinWeightValid.value)
        viewModel.onDropSetMinWeightKgChange(5f)
        saved = null
        viewModel.onSave { updated -> saved = updated }
        val restored = requireNotNull(saved)
        assertEquals(5f, restored.dropSetMinWeightKg)
        assertEquals(ProgramMode.OldSchool, restored.programMode)
    }

    private fun benchRoutineExercise(
        id: String,
        setReps: List<Int?>,
        weightPerCableKg: Float,
        setWeightsPerCableKg: List<Float> = emptyList(),
        usePercentOfPR: Boolean = false,
        weightPercentOfPR: Int = 80,
        setWeightsPercentOfPR: List<Int> = emptyList(),
        defaultRackItemIds: List<String> = emptyList(),
        scalingBasis: ScalingBasis? = null,
        prTypeForScaling: PRType = PRType.MAX_WEIGHT,
        dropSetEnabled: Boolean = false,
        dropSetMinWeightKg: Float? = null,
    ) = RoutineExercise(
        id = id,
        exercise = Exercise(
            id = "bench-1",
            name = "Bench Press",
            muscleGroup = "Chest",
            muscleGroups = "Chest",
            equipment = "BAR",
        ),
        orderIndex = 0,
        setReps = setReps,
        weightPerCableKg = weightPerCableKg,
        setWeightsPerCableKg = setWeightsPerCableKg,
        programMode = ProgramMode.OldSchool,
        eccentricLoad = EccentricLoad.LOAD_100,
        echoLevel = EchoLevel.HARDER,
        usePercentOfPR = usePercentOfPR,
        weightPercentOfPR = weightPercentOfPR,
        setWeightsPercentOfPR = setWeightsPercentOfPR,
        defaultRackItemIds = defaultRackItemIds,
        scalingBasis = scalingBasis,
        prTypeForScaling = prTypeForScaling,
        dropSetEnabled = dropSetEnabled,
        dropSetMinWeightKg = dropSetMinWeightKg,
    )

    private fun weightPR(weight: Float) = PersonalRecord(
        id = 1,
        exerciseId = "bench-1",
        exerciseName = "Bench Press",
        weightPerCableKg = weight,
        reps = 6,
        oneRepMax = weight * 1.2f,
        timestamp = 1_000L,
        workoutMode = "Old School",
        prType = PRType.MAX_WEIGHT,
        volume = weight * 6,
    )

    private fun waitForCondition(timeoutMs: Long = 1_000L, pollMs: Long = 25L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Thread.sleep(pollMs)
        }
        assertTrue(condition(), "Timed out waiting for view model state update")
    }

    // ──────────────────────────────────────────────────────────────────
    // Issue #667: Set repetition tests
    // ──────────────────────────────────────────────────────────────────

    @Test
    fun `onRepeatCountChange updates correct set`() = runTest {
        val viewModel = createViewModel()
        val exercise = RoutineExercise(
            id = "rex-667-1",
            exercise = Exercise(id = "bench-1", name = "Bench Press", muscleGroup = "Chest", muscleGroups = "Chest", equipment = "BAR"),
            orderIndex = 0,
            setReps = listOf(10, 10, 10),
            weightPerCableKg = 20f,
            setWeightsPerCableKg = listOf(20f, 20f, 20f),
        )
        viewModel.initialize(exercise = exercise, unit = WeightUnit.KG, toDisplay = { v, _ -> v }, toKg = { v, _ -> v })

        val secondSetId = viewModel.sets.value[1].id
        viewModel.onRepeatCountChange(secondSetId, 4)

        assertEquals(1, viewModel.sets.value[0].repeatCount)
        assertEquals(4, viewModel.sets.value[1].repeatCount)
        assertEquals(1, viewModel.sets.value[2].repeatCount)
    }

    @Test
    fun `onRepeatCountChange coerces to 1-20 range`() = runTest {
        val viewModel = createViewModel()
        val exercise = RoutineExercise(
            id = "rex-667-2",
            exercise = Exercise(id = "bench-1", name = "Bench Press", muscleGroup = "Chest", muscleGroups = "Chest", equipment = "BAR"),
            orderIndex = 0,
            setReps = listOf(10),
            weightPerCableKg = 20f,
            setWeightsPerCableKg = listOf(20f),
        )
        viewModel.initialize(exercise = exercise, unit = WeightUnit.KG, toDisplay = { v, _ -> v }, toKg = { v, _ -> v })

        val setId = viewModel.sets.value[0].id

        viewModel.onRepeatCountChange(setId, 0)
        assertEquals(1, viewModel.sets.value[0].repeatCount, "0 should coerce to 1")

        viewModel.onRepeatCountChange(setId, 25)
        assertEquals(20, viewModel.sets.value[0].repeatCount, "25 should coerce to 20")
    }

    @Test
    fun `onSave with repeatCount produces expanded arrays`() = runTest {
        val viewModel = createViewModel()
        val exercise = RoutineExercise(
            id = "rex-667-4",
            exercise = Exercise(id = "bench-1", name = "Bench Press", muscleGroup = "Chest", muscleGroups = "Chest", equipment = "BAR"),
            orderIndex = 0,
            setReps = listOf(10, 8, 10),
            weightPerCableKg = 20f,
            setWeightsPerCableKg = listOf(20f, 25f, 20f),
            programMode = ProgramMode.OldSchool,
            eccentricLoad = EccentricLoad.LOAD_100,
            echoLevel = EchoLevel.HARDER,
            setRestSeconds = listOf(60, 60, 60),
        )
        viewModel.initialize(exercise = exercise, unit = WeightUnit.KG, toDisplay = { v, _ -> v }, toKg = { v, _ -> v })

        // Set 2 has repeatCount=3
        val setIds = viewModel.sets.value.map { it.id }
        viewModel.onRepeatCountChange(setIds[1], 3)

        var saved: RoutineExercise? = null
        viewModel.onSave { updated -> saved = updated }

        assertNotNull(saved)
        // 1 + 3 + 1 = 5 expanded sets
        assertEquals(5, saved!!.setReps.size, "setReps should have 5 entries")
        assertEquals(5, saved!!.setWeightsPerCableKg.size, "setWeights should have 5 entries")
        assertEquals(5, saved!!.setRestSeconds.size, "setRestSeconds should have 5 entries")
        // Check values: [10, 8, 8, 8, 10]
        assertEquals(listOf(10, 8, 8, 8, 10), saved!!.setReps)
        // Check weights: [20, 25, 25, 25, 20]
        assertEquals(listOf(20f, 25f, 25f, 25f, 20f), saved!!.setWeightsPerCableKg)
    }

    @Test
    fun `onSave with repeatCount and AMRAP sets`() = runTest {
        val viewModel = createViewModel()
        val exercise = RoutineExercise(
            id = "rex-667-5",
            exercise = Exercise(id = "bench-1", name = "Bench Press", muscleGroup = "Chest", muscleGroups = "Chest", equipment = "BAR"),
            orderIndex = 0,
            setReps = listOf(null, null),
            weightPerCableKg = 20f,
            setWeightsPerCableKg = listOf(20f, 20f),
            programMode = ProgramMode.OldSchool,
            eccentricLoad = EccentricLoad.LOAD_100,
            echoLevel = EchoLevel.HARDER,
            isAMRAP = true,
        )
        viewModel.initialize(exercise = exercise, unit = WeightUnit.KG, toDisplay = { v, _ -> v }, toKg = { v, _ -> v })

        val setIds = viewModel.sets.value.map { it.id }
        viewModel.onRepeatCountChange(setIds[0], 2)

        var saved: RoutineExercise? = null
        viewModel.onSave { updated -> saved = updated }

        assertNotNull(saved)
        assertTrue(saved!!.isAMRAP, "AMRAP should be preserved")
        assertEquals(3, saved!!.setReps.size, "2+1=3 expanded sets")
        assertTrue(saved!!.setReps.all { it == null }, "All reps should be null (AMRAP)")
    }

    @Test
    fun `onSave with repeatCount and uniform rest`() = runTest {
        val viewModel = createViewModel()
        val exercise = RoutineExercise(
            id = "rex-667-6",
            exercise = Exercise(id = "bench-1", name = "Bench Press", muscleGroup = "Chest", muscleGroups = "Chest", equipment = "BAR"),
            orderIndex = 0,
            setReps = listOf(10, 10),
            weightPerCableKg = 20f,
            setWeightsPerCableKg = listOf(20f, 20f),
            programMode = ProgramMode.OldSchool,
            eccentricLoad = EccentricLoad.LOAD_100,
            echoLevel = EchoLevel.HARDER,
            perSetRestTime = false,
        )
        viewModel.initialize(exercise = exercise, unit = WeightUnit.KG, toDisplay = { v, _ -> v }, toKg = { v, _ -> v })
        viewModel.onRestChange(90)
        viewModel.onPerSetRestTimeChange(false)

        val setIds = viewModel.sets.value.map { it.id }
        viewModel.onRepeatCountChange(setIds[0], 3)

        var saved: RoutineExercise? = null
        viewModel.onSave { updated -> saved = updated }

        assertNotNull(saved)
        assertEquals(4, saved!!.setRestSeconds.size, "3+1=4 expanded rest entries")
        assertTrue(saved!!.setRestSeconds.all { it == 90 }, "Uniform rest applied to all expanded sets")
    }

    @Test
    fun `initialize sets all repeatCount to 1`() = runTest {
        val viewModel = createViewModel()
        val exercise = RoutineExercise(
            id = "rex-667-7",
            exercise = Exercise(id = "bench-1", name = "Bench Press", muscleGroup = "Chest", muscleGroups = "Chest", equipment = "BAR"),
            orderIndex = 0,
            setReps = listOf(10, 8, 6),
            weightPerCableKg = 20f,
            setWeightsPerCableKg = listOf(20f, 25f, 30f),
        )
        viewModel.initialize(exercise = exercise, unit = WeightUnit.KG, toDisplay = { v, _ -> v }, toKg = { v, _ -> v })

        assertEquals(3, viewModel.sets.value.size)
        assertTrue(viewModel.sets.value.all { it.repeatCount == 1 }, "All sets should have repeatCount=1 after init")
    }

    @Test
    fun `addSet creates set with repeatCount 1`() = runTest {
        val viewModel = createViewModel()
        val exercise = RoutineExercise(
            id = "rex-667-8",
            exercise = Exercise(id = "bench-1", name = "Bench Press", muscleGroup = "Chest", muscleGroups = "Chest", equipment = "BAR"),
            orderIndex = 0,
            setReps = listOf(10, 10),
            weightPerCableKg = 20f,
            setWeightsPerCableKg = listOf(20f, 20f),
        )
        viewModel.initialize(exercise = exercise, unit = WeightUnit.KG, toDisplay = { v, _ -> v }, toKg = { v, _ -> v })

        viewModel.addSet()
        assertEquals(3, viewModel.sets.value.size)
        assertEquals(1, viewModel.sets.value.last().repeatCount, "New set should have repeatCount=1")
    }

    @Test
    fun `deleteSet preserves repeatCount on remaining sets`() = runTest {
        val viewModel = createViewModel()
        val exercise = RoutineExercise(
            id = "rex-667-9",
            exercise = Exercise(id = "bench-1", name = "Bench Press", muscleGroup = "Chest", muscleGroups = "Chest", equipment = "BAR"),
            orderIndex = 0,
            setReps = listOf(10, 10, 10),
            weightPerCableKg = 20f,
            setWeightsPerCableKg = listOf(20f, 20f, 20f),
        )
        viewModel.initialize(exercise = exercise, unit = WeightUnit.KG, toDisplay = { v, _ -> v }, toKg = { v, _ -> v })

        val setIds = viewModel.sets.value.map { it.id }
        viewModel.onRepeatCountChange(setIds[0], 1)
        viewModel.onRepeatCountChange(setIds[1], 3)
        viewModel.onRepeatCountChange(setIds[2], 1)

        viewModel.deleteSet(0) // Remove first set
        assertEquals(2, viewModel.sets.value.size)
        assertEquals(3, viewModel.sets.value[0].repeatCount, "Second set's repeatCount should survive reindex")
        assertEquals(1, viewModel.sets.value[1].repeatCount)
    }

    @Test
    fun `onSave backward compat - all repeatCount 1 produces identical output`() = runTest {
        val viewModel = createViewModel()
        val exercise = RoutineExercise(
            id = "rex-667-10",
            exercise = Exercise(id = "bench-1", name = "Bench Press", muscleGroup = "Chest", muscleGroups = "Chest", equipment = "BAR"),
            orderIndex = 0,
            setReps = listOf(10, 8, 6),
            weightPerCableKg = 20f,
            setWeightsPerCableKg = listOf(20f, 25f, 30f),
            programMode = ProgramMode.OldSchool,
            eccentricLoad = EccentricLoad.LOAD_100,
            echoLevel = EchoLevel.HARDER,
            setRestSeconds = listOf(60, 90, 120),
            perSetRestTime = true,
        )
        viewModel.initialize(exercise = exercise, unit = WeightUnit.KG, toDisplay = { v, _ -> v }, toKg = { v, _ -> v })

        var saved: RoutineExercise? = null
        viewModel.onSave { updated -> saved = updated }

        assertNotNull(saved)
        assertEquals(listOf(10, 8, 6), saved!!.setReps)
        assertEquals(listOf(20f, 25f, 30f), saved!!.setWeightsPerCableKg)
        assertEquals(listOf(60, 90, 120), saved!!.setRestSeconds)
    }

    @Test
    fun `onSave preserves per-set echo overrides through expansion`() = runTest {
        val viewModel = createViewModel()
        val exercise = RoutineExercise(
            id = "rex-667-echo",
            exercise = Exercise(id = "bench-1", name = "Bench Press", muscleGroup = "Chest", muscleGroups = "Chest", equipment = "BAR"),
            orderIndex = 0,
            setReps = listOf(10, 8),
            weightPerCableKg = 20f,
            setWeightsPerCableKg = listOf(20f, 25f),
            programMode = ProgramMode.OldSchool,
            eccentricLoad = EccentricLoad.LOAD_100,
            echoLevel = EchoLevel.HARDER,
            setEchoLevels = listOf(EchoLevel.HARD, EchoLevel.HARDER), // Per-set overrides
            setRestSeconds = listOf(60, 90),
            perSetRestTime = true,
        )
        viewModel.initialize(exercise = exercise, unit = WeightUnit.KG, toDisplay = { v, _ -> v }, toKg = { v, _ -> v })

        // Set 2 has repeatCount=3
        val setIds = viewModel.sets.value.map { it.id }
        viewModel.onRepeatCountChange(setIds[1], 3)

        // Verify SetConfiguration carries echo override
        assertEquals(EchoLevel.HARD, viewModel.sets.value[0].echoLevel, "Set 1 should carry HARD echo override")
        assertEquals(EchoLevel.HARDER, viewModel.sets.value[1].echoLevel, "Set 2 should carry HARDER echo override")

        var saved: RoutineExercise? = null
        viewModel.onSave { updated -> saved = updated }

        assertNotNull(saved)
        // Expanded: set1 (HARD) + set2×3 (HARDER each)
        assertEquals(
            listOf(EchoLevel.HARD, EchoLevel.HARDER, EchoLevel.HARDER, EchoLevel.HARDER),
            saved!!.setEchoLevels,
            "Per-set Echo overrides should be preserved through expansion",
        )
    }

    @Test
    fun `initialize loads per-set echo overrides into SetConfiguration`() = runTest {
        val viewModel = createViewModel()
        val exercise = RoutineExercise(
            id = "rex-667-echo-init",
            exercise = Exercise(id = "squat-1", name = "Squat", muscleGroup = "Legs", muscleGroups = "Legs", equipment = "BAR"),
            orderIndex = 0,
            setReps = listOf(10, 10, 10),
            weightPerCableKg = 50f,
            programMode = ProgramMode.OldSchool,
            eccentricLoad = EccentricLoad.LOAD_100,
            echoLevel = EchoLevel.HARDER,
            setEchoLevels = listOf(EchoLevel.HARD, null, EchoLevel.HARDER), // Mixed overrides
        )
        viewModel.initialize(exercise = exercise, unit = WeightUnit.KG, toDisplay = { v, _ -> v }, toKg = { v, _ -> v })

        val sets = viewModel.sets.value
        assertEquals(EchoLevel.HARD, sets[0].echoLevel, "Set 1 echo should be HARD")
        assertNull(sets[1].echoLevel, "Set 2 echo should be null (no override)")
        assertEquals(EchoLevel.HARDER, sets[2].echoLevel, "Set 3 echo should be HARDER")
    }
}
