package com.devil.phoenixproject.presentation.screen

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.CycleDay
import com.devil.phoenixproject.domain.model.CycleDayTemplate
import com.devil.phoenixproject.domain.model.CycleTemplate
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.RoutineTemplate
import com.devil.phoenixproject.domain.model.TemplateExercise
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.testutil.RENDER_NARROW
import com.devil.phoenixproject.testutil.RENDER_PHONE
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
class CycleReviewRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val events = mutableListOf<String>()

    private val routine = Routine(
        id = "push",
        name = "Push Day A",
        exercises = listOf("Bench Press", "Incline Dumbbell Press With A Long Name").mapIndexed { i, name ->
            RoutineExercise(
                id = "e$i",
                exercise = Exercise(id = "x$i", name = name, muscleGroup = "Chest", equipment = "BAR"),
                orderIndex = i,
                setReps = if (i == 0) listOf(8, 8, 8) else listOf(10, 10, null),
                weightPerCableKg = 20f,
            )
        },
    )

    private val days = listOf(
        CycleDay(
            id = "1", cycleId = "c", dayNumber = 1, name = null, routineId = "push", isRestDay = false,
            echoLevel = EchoLevel.HARD, eccentricLoadPercent = 120, repModifier = 2, restTimeOverrideSeconds = 90,
        ),
        CycleDay(id = "2", cycleId = "c", dayNumber = 2, name = null, routineId = null, isRestDay = false),
        CycleDay(id = "3", cycleId = "c", dayNumber = 3, name = null, routineId = null, isRestDay = true),
    )

    private val template = CycleTemplate(
        id = "t",
        name = "Push / Pull / Legs",
        description = "Three day rotation",
        days = listOf(
            CycleDayTemplate.training(
                dayNumber = 1,
                name = "Day 1",
                routine = RoutineTemplate(
                    name = "Push Day A",
                    exercises = listOf(
                        TemplateExercise("Bench Press", sets = 3, reps = 8, suggestedMode = ProgramMode.OldSchool),
                        TemplateExercise("Overhead Press With A Long Name", sets = 3, reps = null, suggestedMode = ProgramMode.Echo),
                    ),
                ),
            ),
            CycleDayTemplate.rest(dayNumber = 2),
        ),
    )

    @Composable
    private fun Review() = CycleReviewScreen("Push / Pull / Legs", days, listOf(routine), onSave = { events += "save" })

    @Composable
    private fun Modes() = ModeConfirmationScreen(
        template = template,
        oneRepMaxValues = mapOf("Bench Press" to 63f),
        weightUnit = WeightUnit.KG,
        onConfirm = { events += "create:${it.size}" },
        onCancel = { events += "cancel" },
        planningMaxWeightPerCableKg = 100f,
    )

    private fun shot(name: String, theme: ThemeMode = ThemeMode.DARK, scale: Float = 1f, content: @Composable () -> Unit) {
        rule.setScreen(theme, scale) { content() }
        rule.waitForIdle()
        rule.saveScreen("$name.png")
    }

    private fun assertEvents(vararg expected: String) {
        rule.waitForIdle()
        assertEquals(expected.toList(), events)
    }

    @Test
    fun reviewExpandsAndConfirms() {
        rule.setScreen(ThemeMode.DARK) { Review() }
        rule.onNodeWithText("Push Day A").performClick()
        rule.waitForIdle()
        rule.saveScreen("cycle-review.png")
        rule.onNodeWithText("Bench Press").assertExists()
        rule.onNodeWithText("Confirm", substring = true).performClick()
        assertEvents("save")
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun reviewGermanNarrow() {
        rule.setScreen(ThemeMode.LIGHT, 1.3f) { Review() }
        rule.onNodeWithText("Push Day A").performClick()
        rule.waitForIdle()
        rule.saveScreen("cycle-review-narrow.png")
    }

    @Test
    fun tappingAnExerciseRowOpensItsConfiguration() {
        rule.setScreen(ThemeMode.DARK) { Modes() }
        rule.onAllNodesWithText("Bench Press").assertCountEquals(1)
        rule.onNodeWithText("OLD").performClick()
        rule.waitForIdle()
        assert(rule.onAllNodesWithText("Bench Press", substring = true).fetchSemanticsNodes().size > 1)
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun modesGermanNarrowNormalText() = shot("modes-narrow-1x") { Modes() }

    @Test
    fun modesCancelAndCreate() {
        shot("modes") { Modes() }
        rule.onNodeWithText("Cancel").performClick()
        rule.onNodeWithText("Create Cycle").performClick()
        assertEvents("cancel", "create:2")
    }

    @Test
    fun modesLight() = shot("modes-light", ThemeMode.LIGHT) { Modes() }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun modesGermanNarrow() = shot("modes-narrow", scale = 1.3f) { Modes() }
}
