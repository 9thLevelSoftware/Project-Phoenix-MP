package com.devil.phoenixproject.presentation.screen

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.ExternalBodyMeasurement
import com.devil.phoenixproject.domain.model.ExternalPlaygroundPreview
import com.devil.phoenixproject.domain.model.ExternalProgram
import com.devil.phoenixproject.domain.model.ExternalProgramStats
import com.devil.phoenixproject.domain.model.ExternalRoutine
import com.devil.phoenixproject.domain.model.ExternalRoutineExercise
import com.devil.phoenixproject.domain.model.ExternalRoutineSet
import com.devil.phoenixproject.domain.model.IntegrationProvider
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.presentation.viewmodel.ExternalMeasurementsUiState
import com.devil.phoenixproject.presentation.viewmodel.IntegrationsUiState
import com.devil.phoenixproject.testutil.RENDER_NARROW
import com.devil.phoenixproject.testutil.RENDER_PHONE
import com.devil.phoenixproject.testutil.saveScreen
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = RENDER_PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExternalIntegrationRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val scenes = listOf(
        "hub",
        "hub-flag-off",
        "routines",
        "routine",
        "programs",
        "program",
        "program-percent",
        "program-unavailable",
        "playground",
        "measurements",
        "measurements-empty",
        "measurements-filtered",
        "routine-missing",
        "programs-empty",
    )

    @Test
    fun dark() = renderAll(ThemeMode.DARK, 1f, "dark")

    @Test
    fun light() = renderAll(ThemeMode.LIGHT, 1f, "light")

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun germanNarrowLargeText() = renderAll(ThemeMode.DARK, 1.3f, "narrow-de")

    private fun renderAll(theme: ThemeMode, fontScale: Float, suffix: String) {
        var scene by mutableStateOf(scenes.first())
        rule.setScreen(theme, fontScale) { Scene(scene) }
        scenes.forEach { name ->
            scene = name
            rule.waitForIdle()
            rule.saveScreen("integration-$name-$suffix.png")
        }
    }

    @Test
    fun hubRowsOpenTheirScreensAndTheFlagHidesTheRest() {
        val opened = mutableListOf<String>()
        var showAll by mutableStateOf(false)
        rule.setScreen(ThemeMode.DARK) {
            ExternalIntegrationHubContent(
                hubState,
                { opened += "workouts" },
                { opened += "routines" },
                { opened += "programs" },
                { opened += "measurements" },
                showNonActivity = showAll,
            )
        }
        rule.onNodeWithText("Hevy Routines").assertDoesNotExist()
        showAll = true
        rule.waitForIdle()
        listOf("imported activities", "Hevy Routines", "Liftosaur Programs", "measurement records").forEach {
            rule.onNodeWithText(it, substring = true, ignoreCase = true).performClick()
        }
        assertEquals(listOf("workouts", "routines", "programs", "measurements"), opened)
    }

    @Test
    fun playgroundRunsCommitsAndDiscards() {
        val calls = mutableListOf<String>()
        var simulating by mutableStateOf(false)
        var current by mutableStateOf<ExternalPlaygroundPreview?>(null)
        rule.setScreen(ThemeMode.DARK) {
            ExternalProgramPlaygroundContent(program, current, simulating, { calls += "run" }, { calls += "commit" }, { calls += "discard" })
        }
        rule.onNodeWithText("Commit").assertDoesNotExist()
        rule.onNodeWithText("Run Preview").performClick()
        current = preview
        rule.waitForIdle()
        rule.onNodeWithText("Commit").performClick()
        rule.onNodeWithText("Discard").performClick()
        assertEquals(listOf("run", "commit", "discard"), calls)
        simulating = true
        rule.waitForIdle()
        rule.onNodeWithText("Simulating", substring = true).assertIsNotEnabled()
    }

    @Test
    fun measurementPillsSelectATypeAndShowItAsSelected() {
        val picked = mutableListOf<String?>()
        var state by mutableStateOf(measurements)
        rule.setScreen(ThemeMode.DARK) {
            ExternalMeasurementsContent(state, { picked += it; state = state.copy(selectedType = it, measurements = emptyList()) }, WeightUnit.KG)
        }
        rule.onNodeWithText("All").assertIsSelected()
        rule.onNodeWithText("Waist").performClick()
        rule.onNodeWithText("Waist").assertIsSelected()
        assertEquals(listOf<String?>("Waist"), picked)
    }

    @Composable
    private fun Scene(name: String) {
        when (name) {
            "hub" -> ExternalIntegrationHubContent(hubState, {}, {}, {}, {}, showNonActivity = true)
            "hub-flag-off" -> ExternalIntegrationHubContent(hubState, {}, {}, {}, {})
            "routines" -> ExternalRoutinesContent(listOf(routine, routine.copy(id = "r2", title = "Travel Workout", folderName = null)), { _, _ -> })
            "routine" -> ExternalRoutineDetailContent(routine, WeightUnit.LB)
            "programs" -> ExternalProgramsContent(listOf(program, program.copy(id = "p2", name = "GZCLP", isCurrent = false)), { _, _ -> })
            "program" -> ExternalProgramDetailContent(program, stats("""{"upper_chest":{"direct":6,"indirect":2},"latissimus_dorsi":{"direct":5,"indirect":3},"legs":{"sets":4}}"""), { _, _ -> }, playgroundEnabled = true)
            "program-percent" -> ExternalProgramDetailContent(program.copy(scriptText = null, isCurrent = false), stats("""{"chest":60,"back":40}"""), { _, _ -> }, playgroundEnabled = true)
            "program-unavailable" -> ExternalProgramDetailContent(program, stats("""{"chest":"n/a"}"""), { _, _ -> })
            "playground" -> ExternalProgramPlaygroundContent(program, preview, isSimulating = false, {}, {}, {})
            "measurements" -> ExternalMeasurementsContent(measurements, {}, WeightUnit.LB)
            "measurements-empty" -> ExternalMeasurementsContent(ExternalMeasurementsUiState(), {}, WeightUnit.KG)
            "measurements-filtered" -> ExternalMeasurementsContent(measurements.copy(measurements = emptyList(), selectedType = "Waist"), {}, WeightUnit.KG)
            "routine-missing" -> ExternalRoutineDetailContent(null, WeightUnit.KG)
            else -> ExternalProgramsContent(emptyList(), { _, _ -> })
        }
    }

    private val routine = ExternalRoutine(
        id = "r1",
        externalId = "er1",
        provider = IntegrationProvider.HEVY,
        title = "Upper Body Hypertrophy With A Very Long Imported Name",
        folderName = "Autumn Strength Block Volume Phase",
        exercises = listOf(
            ExternalRoutineExercise(
                id = "e1",
                externalRoutineId = "r1",
                title = "Incline Bench Press With Paused Eccentric (Dumbbell)",
                exerciseType = "weight_reps",
                primaryMuscleGroups = listOf("chest", "triceps", "front delts"),
                sets = listOf(
                    ExternalRoutineSet(id = "s1", externalRoutineExerciseId = "e1", index = 0, setType = "warmup", reps = 10, weightKg = 40.0),
                    ExternalRoutineSet(id = "s2", externalRoutineExerciseId = "e1", index = 1, reps = null),
                ),
            ),
        ),
    )

    private val program = ExternalProgram(
        id = "p1",
        externalId = "ep1",
        provider = IntegrationProvider.LIFTOSAUR,
        name = "5/3/1 for Beginners With Assistance Work",
        isCurrent = true,
        scriptText = "# Week 1\n## Day 1\nSquat / 3x5 / 100kg / progress: lp(2.5kg) / warmup: 1x5 45%, 1x3 60%",
    )

    private fun stats(breakdown: String) = ExternalProgramStats(
        externalProgramId = "p1",
        days = 3,
        approximateMinutes = 55,
        setCount = 42,
        muscleGroupBreakdownJson = breakdown,
    )

    private val preview = ExternalPlaygroundPreview(
        programExternalId = "ep1",
        currentWorkoutText = "Squat 3x5 100 kg",
        updatedProgramText = "# Week 2\nSquat / 3x5 / 102.5kg",
    )

    private val hubState = IntegrationsUiState(externalRoutines = listOf(routine), externalPrograms = listOf(program))

    private val measurements = ExternalMeasurementsUiState(
        measurementTypes = listOf("Weight", "Body fat percentage", "Waist"),
        measurements = listOf(
            measurement("m1", "Weight", 82.4, "kg"),
            measurement("m2", "Body fat percentage measured by caliper", 17.5, "%"),
        ),
    )

    private fun measurement(id: String, type: String, value: Double, unit: String) = ExternalBodyMeasurement(
        id = id,
        externalId = "x-$id",
        provider = IntegrationProvider.HEVY,
        measurementType = type,
        value = value,
        unit = unit,
        measuredAt = 1_764_500_000_000L,
    )
}
