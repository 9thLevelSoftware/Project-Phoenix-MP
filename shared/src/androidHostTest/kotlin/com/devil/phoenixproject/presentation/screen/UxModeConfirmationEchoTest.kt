package com.devil.phoenixproject.presentation.screen

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.CycleDayTemplate
import com.devil.phoenixproject.domain.model.CycleTemplate
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RoutineTemplate
import com.devil.phoenixproject.domain.model.TemplateExercise
import com.devil.phoenixproject.domain.model.WeightUnit
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-port")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UxModeConfirmationEchoTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    @Test
    fun echoExerciseShowsAdaptiveWithLevelAndEccentricInsteadOfAWeight() {
        val template = CycleTemplate(
            id = "echo-cycle",
            name = "Echo Cycle",
            description = "Push day",
            days = listOf(
                CycleDayTemplate.training(
                    dayNumber = 1,
                    name = "Day 1",
                    routine = RoutineTemplate(
                        name = "Push",
                        exercises = listOf(
                            TemplateExercise("Bench Press", sets = 3, reps = 10, suggestedMode = ProgramMode.Echo),
                            TemplateExercise("Seated Row", sets = 3, reps = 10, suggestedMode = ProgramMode.OldSchool),
                        ),
                    ),
                ),
            ),
        )

        rule.setContent {
            MaterialTheme {
                ModeConfirmationScreen(
                    template = template,
                    oneRepMaxValues = mapOf("Bench Press" to 63f, "Seated Row" to 63f),
                    weightUnit = WeightUnit.KG,
                    onConfirm = {},
                    onCancel = {},
                    planningMaxWeightPerCableKg = 100f,
                )
            }
        }
        rule.waitForIdle()
        saveScreenshot("mode-confirmation-echo-393x852.png")

        rule.onNodeWithText("ECHO").assertExists()
        rule.onAllNodesWithText("44kg").assertCountEquals(1)
        rule.onNodeWithText("Adaptive").assertExists()
        rule.onNodeWithText("Harder · 100% eccentric").assertExists()
    }

    private fun saveScreenshot(name: String) {
        val dir = File("build/reports/ux-fix").apply { mkdirs() }
        File(dir, name).outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
