package com.devil.phoenixproject.presentation.screen

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.UserPreferences
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.presentation.manager.FinalRestDecision
import com.devil.phoenixproject.presentation.manager.FinalRestPhase
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.FakePersonalRecordRepository
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w402dp-h874dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FinalRestWorkoutTabTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun onlyHeldRestOffersAddAndPublishedSuccessorWaitsForExplicitContinue() {
        val last = RoutineExercise("original", Exercise("Front Raises", "Shoulders"), 0, weightPerCableKg = 5f)
        val routine = Routine("routine", "Upper body", exercises = listOf(last))
        val held = FinalRestDecision("run", 3, FinalRestPhase.HELD)
        val next = held.copy(generation = 4, phase = FinalRestPhase.UP_NEXT)
        val rest = WorkoutState.Resting(0, "Workout Complete", true, 3, 3)
        val state = mutableStateOf(WorkoutUiState(
            connectionState = ConnectionState.Connected(deviceName = "Test", deviceAddress = "fixture"),
            workoutState = WorkoutState.SetSummary(emptyList(), 5f, 4f, 10),
            loadedRoutine = routine,
            currentSetIndex = 2,
            isTerminalRoutineSummary = true,
        ))
        val commands = mutableListOf<FinalRestDecision>()
        val actions = workoutActions(
            onScan = {}, onStopWorkout = { error("Anonymous finish") }, onSkipRest = { error("Anonymous continue") },
            onSkipCountdown = {}, onProceedFromSummary = {}, onRpeLogged = {}, onResetForNewWorkout = {},
            onStartNextExercise = {}, onJumpToExercise = {}, onUpdateParameters = {},
            kgToDisplay = { kg, _ -> kg }, displayToKg = { kg, _ -> kg }, formatWeight = { kg, _ -> "$kg kg" },
            finalRest = FinalRestActions(begin = { commands.add(it); false }, proceed = { commands.add(it) }),
        )
        val exercises = FakeExerciseRepository()
        val records = FakePersonalRecordRepository()
        rule.setContent {
            MaterialTheme {
                WorkoutTab(state.value, actions, exercises, personalRecordRepository = records, userPreferences = UserPreferences())
            }
        }
        rule.onNodeWithText("Continue to Rest").assertExists()
        rule.onNodeWithText("Add Exercise").assertDoesNotExist()
        // Identical rest text without an engine decision is not eligible.
        rule.runOnIdle { state.value = state.value.copy(workoutState = rest, isTerminalRoutineSummary = false) }
        rule.onNodeWithText("Add Exercise").assertDoesNotExist()
        rule.runOnIdle { state.value = state.value.copy(finalRestDecision = held) }
        rule.onNodeWithText("Add Exercise").performClick()
        rule.onNodeWithText("The change could not be saved. Try again.").assertExists()
        rule.onNodeWithText("OK").performClick()
        rule.runOnIdle {
            val row = last.copy(id = "added", orderIndex = 1, exercise = Exercise("Biceps Curl", "Biceps"))
            state.value = state.value.copy(
                loadedRoutine = routine.copy(exercises = listOf(last, row)),
                workoutState = rest.copy(nextExerciseName = "Biceps Curl", nextExerciseIndex = 1, isLastExercise = false, currentSet = 0),
                finalRestDecision = next,
            )
        }
        rule.onNodeWithText("Add Exercise").assertDoesNotExist()
        rule.onNodeWithText("Biceps Curl").assertExists()
        rule.onNodeWithText("Set 1 of 3").assertExists()
        rule.onNodeWithText("Exercise 2 of 2").assertExists()
        rule.runOnIdle { assertEquals(listOf(held), commands) }
        rule.onNodeWithText("Continue").performClick()
        rule.runOnIdle { assertEquals(listOf(held, next), commands) }
    }
}
