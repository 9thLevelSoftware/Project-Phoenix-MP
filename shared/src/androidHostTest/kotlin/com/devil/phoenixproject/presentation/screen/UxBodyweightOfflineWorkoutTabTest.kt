package com.devil.phoenixproject.presentation.screen

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.calculateWindowSizeClass
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.ui.theme.PhoenixTheme
import com.devil.phoenixproject.ui.theme.ThemeMode
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** UX-22: with the trainer off, a bodyweight set runs on the HUD; a set that needs the trainer still shows the paused card. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-port")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UxBodyweightOfflineWorkoutTabTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private enum class Case(val expectsHud: Boolean, val expectsPausedCard: Boolean) {
        ACTIVE_BODYWEIGHT(expectsHud = true, expectsPausedCard = false),
        COUNTDOWN_BODYWEIGHT(expectsHud = false, expectsPausedCard = false),
        REST_BEFORE_BODYWEIGHT(expectsHud = false, expectsPausedCard = false),
        ACTIVE_CABLE(expectsHud = false, expectsPausedCard = true),
        COUNTDOWN_CABLE(expectsHud = false, expectsPausedCard = true),
        REST_BEFORE_CABLE(expectsHud = false, expectsPausedCard = true),
    }

    private val row = Exercise(name = "Seated Row", muscleGroup = "Back", isBodyweightOverride = false)
    private val pushUp = Exercise(name = "Push Up", muscleGroup = "Chest", isBodyweightOverride = true)
    private val squat = Exercise(name = "Squat", muscleGroup = "Legs", isBodyweightOverride = false)
    private val routine = Routine(
        id = "ux22",
        name = "Mixed",
        exercises = listOf(
            RoutineExercise(id = "re-row", exercise = row, orderIndex = 0, weightPerCableKg = 20f),
            RoutineExercise(id = "re-push-up", exercise = pushUp, orderIndex = 1, weightPerCableKg = 0f),
            RoutineExercise(id = "re-squat", exercise = squat, orderIndex = 2, weightPerCableKg = 30f),
        ),
    )

    @Test
    fun bodyweightSetsRunOfflineWhileCableSetsStayPaused() {
        var case by mutableStateOf(Case.entries.first())
        rule.setContent {
            CompositionLocalProvider(LocalWindowSizeClass provides calculateWindowSizeClass(393.dp, 852.dp)) {
                PhoenixTheme(themeMode = ThemeMode.LIGHT) {
                    WorkoutTab(
                        state = uiState(case),
                        actions = actions,
                        exerciseRepository = FakeExerciseRepository(),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        val failures = mutableListOf<String>()
        for (c in Case.entries) {
            rule.runOnIdle { case = c }
            rule.waitForIdle()
            save("ux22-${c.name.lowercase().replace('_', '-')}")
            val hud = has(hasTestTag(HUD_TOP_BAR_TAG))
            val stop = has(hasText("STOP") and hasClickAction())
            val paused = has(hasText("Workout Paused"))
            if (hud != c.expectsHud) failures += "$c: HUD shown=$hud"
            if (c.expectsHud && !stop) failures += "$c: STOP is missing"
            if (paused != c.expectsPausedCard) failures += "$c: paused card shown=$paused"
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private fun has(matcher: SemanticsMatcher) =
        rule.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() ||
            rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun uiState(case: Case): WorkoutUiState {
        val bodyweightSet = case == Case.ACTIVE_BODYWEIGHT || case == Case.COUNTDOWN_BODYWEIGHT
        val workoutState = when (case) {
            Case.ACTIVE_BODYWEIGHT, Case.ACTIVE_CABLE -> WorkoutState.Active
            Case.COUNTDOWN_BODYWEIGHT, Case.COUNTDOWN_CABLE -> WorkoutState.Countdown(3)
            Case.REST_BEFORE_BODYWEIGHT, Case.REST_BEFORE_CABLE -> WorkoutState.Resting(
                restSecondsRemaining = 60,
                nextExerciseName = if (case == Case.REST_BEFORE_BODYWEIGHT) pushUp.displayName else squat.displayName,
                isLastExercise = false,
                currentSet = 1,
                totalSets = 3,
                nextExerciseIndex = if (case == Case.REST_BEFORE_BODYWEIGHT) 1 else 2,
            )
        }
        return WorkoutUiState(
            connectionState = ConnectionState.Disconnected,
            workoutState = workoutState,
            workoutParameters = WorkoutParameters(
                programMode = ProgramMode.OldSchool,
                reps = 10,
                weightPerCableKg = if (bodyweightSet) 0f else 20f,
                warmupReps = if (bodyweightSet) 0 else 3,
            ),
            repCount = RepCount(workingReps = 4, isWarmupComplete = true),
            weightUnit = WeightUnit.KG,
            enableVideoPlayback = false,
            loadedRoutine = routine,
            currentExerciseIndex = if (bodyweightSet) 1 else 0,
            currentSetIndex = 0,
            isCurrentExerciseBodyweight = bodyweightSet,
        )
    }

    private val actions = workoutActions(
        onScan = {},
        onStopWorkout = {},
        onSkipRest = {},
        onSkipCountdown = {},
        onProceedFromSummary = {},
        onRpeLogged = {},
        onResetForNewWorkout = {},
        onStartNextExercise = {},
        onJumpToExercise = {},
        onUpdateParameters = {},
        kgToDisplay = { kg, _ -> kg },
        displayToKg = { kg, _ -> kg },
        formatWeight = { kg, unit -> "$kg ${unit.name.lowercase()}" },
    )

    private fun save(name: String) {
        val dir = File("build/reports/ux-fix").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
