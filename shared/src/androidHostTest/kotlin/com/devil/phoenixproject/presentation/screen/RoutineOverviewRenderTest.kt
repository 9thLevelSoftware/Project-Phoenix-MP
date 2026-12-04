package com.devil.phoenixproject.presentation.screen

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.util.TestTags
import com.devil.phoenixproject.testutil.RENDER_NARROW
import com.devil.phoenixproject.testutil.RENDER_PHONE
import com.devil.phoenixproject.testutil.saveDialog
import com.devil.phoenixproject.testutil.saveScreen
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = RENDER_PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RoutineOverviewRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val events = mutableListOf<String>()

    @Composable
    private fun Page(
        equipment: String = "BAR",
        echo: Boolean = false,
        amrap: Boolean = false,
        completed: Boolean = false,
    ) {
        val sizing = routineOverviewSizing()
        PhoenixScreenBackground {
            Column {
                Column(Modifier.weight(1f).padding(start = 20.dp, top = RoutineOverviewTopInset, end = 20.dp)) {
                    ExerciseOverviewCard(
                        exercise = RoutineExercise(
                            id = "a",
                            exercise = Exercise(name = "Leg Press", muscleGroup = "Legs", equipment = equipment),
                            orderIndex = 0,
                            setReps = listOf(10, 10, 10),
                            weightPerCableKg = 45f,
                        ),
                        exerciseIndex = 1,
                        isCompleted = completed,
                        weightUnit = WeightUnit.KG,
                        formatWeight = { kg, _ -> "${kg.toInt()} kg" },
                        imageUrls = emptyList(),
                        adjustedWeight = 45f,
                        adjustedReps = 10,
                        isAMRAP = amrap,
                        isEchoMode = echo,
                        echoLevel = EchoLevel.HARD,
                        eccentricLoadPercent = 100,
                        sizing = sizing,
                        onWeightChange = {},
                        onRepsChange = {},
                        onEchoLevelChange = {},
                        onEccentricLoadChange = {},
                    )
                }
                RoutineOverviewDots(count = 5, current = 1, completed = setOf(0))
                RoutineOverviewActionBar(sizing, onStopRoutine = { events += "stop" }, onStartExercise = { events += "start" })
            }
        }
    }

    private fun shot(name: String, themeMode: ThemeMode = ThemeMode.DARK, fontScale: Float = 1f, content: @Composable () -> Unit) {
        rule.setScreen(themeMode, fontScale) { content() }
        rule.saveScreen("routine-overview-$name.png")
    }

    @Test
    fun standardAndBothBarActions() {
        shot("standard") { Page() }
        rule.onNodeWithTag(TestTags.ACTION_STOP_ROUTINE_OVERVIEW).performClick()
        rule.onNodeWithTag(TestTags.ACTION_START_ROUTINE_EXERCISE).performClick()
        rule.onNodeWithContentDescription("Page 2 of 5").assertExists()
        assertEquals(listOf("stop", "start"), events)
    }

    @Test
    fun completedLight() {
        shot("completed-light", ThemeMode.LIGHT) { Page(completed = true) }
        rule.onNodeWithContentDescription("Completed").assertExists()
    }

    @Test
    fun echo() = shot("echo") { Page(echo = true) }

    @Test
    fun amrapLight() = shot("amrap-light", ThemeMode.LIGHT) { Page(amrap = true) }

    @Test
    fun bodyweight() = shot("bodyweight") { Page(equipment = "") }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun germanAtLargeText() = shot("narrow", fontScale = 1.3f) { Page(echo = true, completed = true) }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun germanEchoOnNarrowPhone() = shot("echo-de") { Page(echo = true) }

    @Test
    @Config(qualifiers = "it-$RENDER_PHONE")
    fun italianEchoOnWidePhone() = shot("echo-it") { Page(echo = true) }

    @Test
    fun exitDialog() {
        rule.setScreen(ThemeMode.DARK) { RoutineExitDialog(onExit = { events += "exit" }, onDismiss = {}) }
        rule.saveDialog("routine-overview-exit.png")
        rule.onNodeWithText("Exit").performClick()
        assertEquals(listOf("exit"), events)
    }
}
