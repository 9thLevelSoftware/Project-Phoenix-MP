package com.devil.phoenixproject.presentation.screen

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.EchoLevel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-port")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CountdownAndRestTargetRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    @Test
    fun countdownShowsEchoSettingsAndAmrapInsteadOfAdaptiveAndZero() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MaterialTheme {
                CountdownCard(
                    countdownSecondsRemaining = 3,
                    nextExerciseName = "Bench Press",
                    nextExerciseReps = 0,
                    isEchoMode = true,
                    echoLevel = EchoLevel.EPIC,
                    eccentricLoadPercent = 120,
                    isAmrap = true,
                    onSkipCountdown = {},
                    onEndWorkout = {},
                )
            }
        }
        rule.mainClock.advanceTimeBy(1_000)

        rule.onNodeWithText("Epic · 120% ecc").assertExists()
        rule.onNodeWithText("AMRAP").assertExists()
        rule.onAllNodesWithText("0").assertCountEquals(0)
        rule.onAllNodesWithText("Adaptive").assertCountEquals(0)
    }

    @Test
    fun restShowsAmrapInsteadOfARepSlider() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MaterialTheme {
                RestTimerCard(
                    restSecondsRemaining = 60,
                    nextExerciseName = "Bench Press",
                    isLastExercise = false,
                    currentSet = 1,
                    totalSets = 3,
                    nextExerciseReps = 0,
                    isNextExerciseAmrap = true,
                    formatWeightWithUnit = { kg, _ -> "$kg kg" },
                    onSkipRest = {},
                    onEndWorkout = {},
                )
            }
        }
        rule.mainClock.advanceTimeBy(1_000)

        rule.onNodeWithText("AMRAP").assertExists()
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).assertCountEquals(0)
    }
}
