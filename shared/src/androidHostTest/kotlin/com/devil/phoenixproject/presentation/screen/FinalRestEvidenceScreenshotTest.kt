package com.devil.phoenixproject.presentation.screen

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.UserPreferences
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.data.repository.CompletedSetRepository
import com.devil.phoenixproject.data.repository.ProfileExerciseBaselineRepository
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.repository.VelocityOneRepMaxRepository
import com.devil.phoenixproject.domain.usecase.ResolveRoutineScalingBaselineUseCase
import com.devil.phoenixproject.presentation.manager.FinalRestDecision
import com.devil.phoenixproject.presentation.manager.FinalRestPhase
import com.devil.phoenixproject.testutil.FakeCompletedSetRepository
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.FakePersonalRecordRepository
import com.devil.phoenixproject.testutil.FakeProfileExerciseBaselineRepository
import com.devil.phoenixproject.testutil.FakeUserProfileRepository
import com.devil.phoenixproject.testutil.FakeVelocityOneRepMaxRepository
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Issue #1522 visual evidence. Renders the REAL [WorkoutTab] from this branch (no mock UI)
 * in each state the implementation spec names and writes one PNG per state to
 * build/reports/final-rest-evidence/. States are driven through the same
 * WorkoutUiState/FinalRestDecision inputs the engine publishes; this is host-side
 * Robolectric rendering, not an installed-app run.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w402dp-h874dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FinalRestEvidenceScreenshotTest {
    @get:Rule val rule = createComposeRule()

    // ExerciseEditBottomSheet resolves its scaling/profile collaborators through Koin,
    // mirroring ConfigureExerciseRenderTest.
    private val records = FakePersonalRecordRepository()

    @Before
    fun setUpKoin() {
        val profiles = FakeUserProfileRepository().apply { setActiveProfileForTest(id = "default") }
        stopKoin()
        startKoin {
            modules(
                module {
                    single<VelocityOneRepMaxRepository> { FakeVelocityOneRepMaxRepository() }
                    single<ProfileExerciseBaselineRepository> { FakeProfileExerciseBaselineRepository() }
                    single<CompletedSetRepository> { FakeCompletedSetRepository() }
                    single<UserProfileRepository> { profiles }
                    single { ResolveRoutineScalingBaselineUseCase(records, get(), get(), get()) }
                },
            )
        }
    }

    @After
    fun tearDownKoin() = stopKoin()

    private val last = RoutineExercise("original", Exercise("Front Raises", "Shoulders"), 0, weightPerCableKg = 5f)
    private val routine = Routine("routine", "Upper body", exercises = listOf(last))
    private val held = FinalRestDecision("run", 3, FinalRestPhase.HELD)
    private val editing = held.copy(phase = FinalRestPhase.EDITING)
    private val next = held.copy(generation = 4, phase = FinalRestPhase.UP_NEXT)
    private val rest = WorkoutState.Resting(0, "Workout Complete", true, 3, 3)
    private val summary = WorkoutState.SetSummary(emptyList(), 5f, 4f, 10)

    private fun save(name: String) {
        val dir = File("build/reports/final-rest-evidence").apply { mkdirs() }
        File(dir, name).outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun saveDialog(name: String) {
        val dir = File("build/reports/final-rest-evidence").apply { mkdirs() }
        File(dir, name).outputStream().use {
            rule.onNode(isDialog()).captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun renderImplementedFinalRestStates() {
        val exercises = FakeExerciseRepository()
        exercises.addExercise(Exercise("Biceps Curl", "Biceps"))
        val commands = mutableListOf<FinalRestDecision>()
        val actions = workoutActions(
            onScan = {}, onStopWorkout = { error("unexpected finish") }, onSkipRest = { error("unexpected continue") },
            onSkipCountdown = {}, onProceedFromSummary = {}, onRpeLogged = {}, onResetForNewWorkout = {},
            onStartNextExercise = {}, onJumpToExercise = {}, onUpdateParameters = {},
            kgToDisplay = { kg, _ -> kg }, displayToKg = { kg, _ -> kg }, formatWeight = { kg, _ -> "$kg kg" },
            finalRest = FinalRestActions(begin = { commands.add(it); true }, proceed = { commands.add(it); true }),
        )
        val base = WorkoutUiState(
            connectionState = ConnectionState.Connected(deviceName = "Test", deviceAddress = "fixture"),
            workoutState = summary,
            loadedRoutine = routine,
            currentSetIndex = 2,
            isTerminalRoutineSummary = true,
        )
        val ui = androidx.compose.runtime.mutableStateOf(base)
        rule.setContent {
            MaterialTheme {
                WorkoutTab(ui.value, actions, exercises, personalRecordRepository = records, userPreferences = UserPreferences())
            }
        }

        // (1) Post-set summary: Add Exercise is absent; the last summary says Continue to Rest.
        rule.onNodeWithText("Continue to Rest").assertExists()
        rule.onNodeWithText("Add Exercise").assertDoesNotExist()
        rule.waitForIdle()
        save("01-summary-no-add.png")

        // (2) Held final rest: Add Exercise, Continue and End Workout are offered.
        rule.runOnIdle { ui.value = ui.value.copy(workoutState = rest, finalRestDecision = held, isTerminalRoutineSummary = false) }
        rule.onNodeWithText("Add Exercise").assertExists()
        rule.waitForIdle()
        save("02-final-rest-held.png")

        // (3) Workout-only library picker opened from the held decision.
        rule.runOnIdle { ui.value = ui.value.copy(finalRestDecision = editing) }
        rule.waitForIdle()
        save("03-picker-workout-only.png")
        saveDialog("03-picker-dialog.png")

        // (4) Editor opened for the picked exercise (three configured sets by default editor).
        rule.onNodeWithText("Biceps Curl").performClick()
        rule.waitForIdle()
        save("04-editor-workout-only.png")
        saveDialog("04-editor-dialog.png")

        // (5) Canceled return: the manager republishes the same HELD decision after cancel.
        rule.runOnIdle { ui.value = ui.value.copy(finalRestDecision = held) }
        rule.onNodeWithText("Add Exercise").assertExists()
        rule.waitForIdle()
        save("05-canceled-return-held.png")

        // (6) Confirmed append: successor waits as Up Next; Continue is required to start.
        val appended = last.copy(id = "added", orderIndex = 1, exercise = Exercise("Biceps Curl", "Biceps"))
        rule.runOnIdle {
            ui.value = ui.value.copy(
                loadedRoutine = routine.copy(exercises = listOf(last, appended)),
                workoutState = rest.copy(nextExerciseName = "Biceps Curl", nextExerciseIndex = 1, isLastExercise = false, currentSet = 0),
                finalRestDecision = next,
            )
        }
        rule.onNodeWithText("Add Exercise").assertDoesNotExist()
        rule.onNodeWithText("Biceps Curl").assertExists()
        rule.onNodeWithText("Continue").assertExists()
        rule.waitForIdle()
        save("06-successor-up-next.png")
        assertEquals(emptyList<FinalRestDecision>(), commands)
    }
}
