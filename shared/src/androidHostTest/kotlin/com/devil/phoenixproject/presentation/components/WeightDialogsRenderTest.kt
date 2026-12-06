package com.devil.phoenixproject.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ExerciseConfig
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.testutil.RENDER_NARROW
import com.devil.phoenixproject.testutil.RENDER_PHONE
import com.devil.phoenixproject.testutil.saveDialog
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import com.devil.phoenixproject.util.UnitConverter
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
class WeightDialogsRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val applied = mutableListOf<Float>()

    private fun exercise(id: String, name: String, weightKg: Float, usePercentOfPR: Boolean = false) = RoutineExercise(
        id = id,
        exercise = Exercise(id = id, name = name, muscleGroup = "Legs"),
        orderIndex = 0,
        weightPerCableKg = weightKg,
        programMode = ProgramMode.OldSchool,
        usePercentOfPR = usePercentOfPR,
    )

    private fun showBulk(theme: ThemeMode, fontScale: Float = 1f) {
        rule.setScreen(theme, fontScale) {
            BulkWeightAdjustDialog(
                exercises = listOf(
                    exercise("a", "Squat", 30f),
                    exercise("b", "Leg Press", 108f),
                    exercise("c", "Bench Press", 40f, usePercentOfPR = true),
                ),
                weightUnit = WeightUnit.KG,
                formatWeight = { kg, unit -> UnitConverter.formatWeight(kg, useLb = unit == WeightUnit.LB) },
                onApply = { list -> applied += list.map { it.weightPerCableKg } },
                onDismiss = {},
            )
        }
    }

    @Test
    fun bulkPresetApplies() {
        showBulk(ThemeMode.LIGHT)
        rule.onNodeWithText("+5%").performClick()
        rule.saveDialog("weight-bulk-light.png")
        rule.onNodeWithText("Apply (2)").performClick()
        assertEquals(listOf(31.5f, 110f, 40f), applied)
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun bulkGermanNarrowLargeText() {
        showBulk(ThemeMode.DARK, 1.3f)
        rule.saveDialog("weight-bulk-narrow-de.png")
    }

    private fun showConfig(mode: ProgramMode, theme: ThemeMode, fontScale: Float = 1f) {
        rule.setScreen(theme, fontScale) {
            ExerciseConfigModal(
                exerciseName = "Bench Press",
                templateSets = 3,
                templateReps = null,
                oneRepMaxKg = 42.5f,
                prWeight = 40f,
                initialConfig = ExerciseConfig(exerciseName = "Bench Press", mode = mode, weightPerCableKg = 30f),
                onConfirm = { applied += it.weightPerCableKg },
                onDismiss = {},
                planningMaxWeightPerCableKg = 100f,
            )
        }
    }

    @Test
    fun configStepsWeightAndApplies() {
        showConfig(ProgramMode.TUT, ThemeMode.DARK)
        rule.onNodeWithContentDescription("Increase weight").performClick()
        rule.saveDialog("weight-config-tut-dark.png")
        rule.onNodeWithText("Apply").performClick()
        assertEquals(listOf(32.5f), applied)
    }

    @Test
    fun configEchoLight() {
        showConfig(ProgramMode.Echo, ThemeMode.LIGHT)
        rule.saveDialog("weight-config-echo-light.png")
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun configGermanNarrowLargeText() {
        showConfig(ProgramMode.OldSchool, ThemeMode.LIGHT, 1.3f)
        rule.saveDialog("weight-config-narrow-de.png")
    }
}
