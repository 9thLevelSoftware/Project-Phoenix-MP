package com.devil.phoenixproject.presentation.screen

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.assessment.AssessmentSetResult
import com.devil.phoenixproject.domain.assessment.LoadVelocityPoint
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ExerciseCableIntent
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.viewmodel.AssessmentStep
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
class AssessmentRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val events = mutableListOf<String>()
    private val bench = Exercise(id = "b", name = "Bench Press", muscleGroup = "Chest", equipment = "BAR")
    private val long = Exercise(id = "l", name = "Single Arm Incline Dumbbell Press", muscleGroup = "Chest", equipment = "HANDLES")

    private val loading = AssessmentStep.ProgressiveLoading(
        currentSetNumber = 3,
        suggestedWeightKg = 32.5f,
        recordedSets = listOf(AssessmentSetResult(1, 20f, 1.12f), AssessmentSetResult(2, 27.5f, 0.42f)),
    )

    private fun show(theme: ThemeMode = ThemeMode.DARK, scale: Float = 1f, content: @Composable () -> Unit) {
        rule.setScreen(theme, scale) { PhoenixScreenBackground { content() } }
        rule.waitForIdle()
    }

    private fun shot(name: String, theme: ThemeMode = ThemeMode.DARK, scale: Float = 1f, content: @Composable () -> Unit) {
        show(theme, scale, content)
        rule.saveScreen("$name.png")
    }

    @Composable
    private fun Orm() = OneRepMaxInputScreen(
        mainLiftNames = listOf("Bench Press", "Squat", "Overhead Press With A Long Name"),
        exerciseByName = mapOf("Squat" to bench.copy(name = "Squat")),
        existingOneRepMaxValues = mapOf("Bench Press" to 40f),
        onConfirm = { events += "confirm:${it.values.count { v -> v > 0f }}" },
        onCancel = { events += "cancel" },
    )

    @Test
    fun oneRepMaxButtons() {
        shot("orm") { Orm() }
        rule.onNodeWithText("Continue").assertIsEnabled().performClick()
        rule.onNodeWithText("Skip for now").performClick()
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        assertEquals(listOf("confirm:1", "confirm:0", "cancel"), events)
    }

    @Test
    fun oneRepMaxInvalidValue() {
        show { Orm() }
        rule.onAllNodes(hasSetTextAction())[1].performTextInput("4o")
        rule.waitForIdle()
        rule.saveScreen("orm-error.png")
        rule.onNodeWithText("Continue").assertIsNotEnabled()
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun oneRepMaxGermanNarrow() = shot("orm-narrow", ThemeMode.LIGHT, 1.3f) { Orm() }

    @Test
    @Config(qualifiers = "de-$RENDER_PHONE")
    fun oneRepMaxGerman() = shot("orm-german") { Orm() }

    /** A combined-load lift labels its field as a total, in either unit. */
    @Test
    fun oneRepMaxTotalLoad() {
        val bar = Exercise(name = "Barbell Bench Press", muscleGroup = "Chest", equipment = "BAR", cableIntent = ExerciseCableIntent.DUAL)
        shot("orm-total") {
            Column {
                for (unit in listOf(WeightUnit.KG, WeightUnit.LB)) {
                    Box(Modifier.weight(1f)) {
                        OneRepMaxInputScreen(
                            mainLiftNames = listOf(bar.name),
                            exerciseByName = mapOf(bar.name to bar),
                            existingOneRepMaxValues = mapOf(bar.name to 100f),
                            weightUnit = unit,
                            onConfirm = {},
                            onCancel = {},
                        )
                    }
                }
            }
        }
        rule.onNodeWithText("Total load (kg)", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Total load (lbs)", useUnmergedTree = true).assertExists()
    }

    @Test
    fun selectionNoMatchesCanReset() {
        show {
            Column {
                WizardStepIndicator(currentStep = 1, totalSteps = 4)
                Selection(listOf(bench), query = "zzz")
            }
        }
        rule.saveScreen("assess-select-nomatch.png")
        rule.onNodeWithText("Reset", substring = true).performClick()
        rule.waitForIdle()
        assertEquals(listOf("reset"), events)
    }

    @Test
    fun saving() = shot("assess-saving") {
        Column {
            WizardStepIndicator(currentStep = 3, totalSteps = 4)
            SavingContent()
        }
    }

    @Composable
    private fun Selection(exercises: List<Exercise>, query: String = "") = ExerciseSelectionContent(
        step = AssessmentStep.ExerciseSelection(exercises = exercises, searchQuery = query),
        onSearchQueryChange = {},
        onToggleFavorites = {},
        onToggleEssentials = {},
        onToggleCustom = {},
        onResetFilters = { events += "reset" },
        onExerciseSelected = { events += it.name },
    )

    @Test
    fun selectionPicksAnExercise() {
        shot("assess-select") { Selection(listOf(bench, long)) }
        rule.onNodeWithText("Bench Press").performClick()
        rule.waitForIdle()
        assertEquals(listOf("Bench Press"), events)
    }

    @Test
    fun selectionEmpty() = shot("assess-select-empty") { Selection(emptyList()) }

    @Test
    fun instruction() {
        shot("assess-instruction") {
            InstructionContent(AssessmentStep.Instruction(bench), onStartAssessment = { events += "begin" }, onBack = { events += "back" })
        }
        rule.onNodeWithText("Begin Assessment").performClick()
        rule.onNodeWithText("Back").performClick()
        rule.waitForIdle()
        assertEquals(listOf("begin", "back"), events)
    }

    @Composable
    private fun Loading(step: AssessmentStep.ProgressiveLoading, ble: Boolean) = ProgressiveLoadingContent(
        step = step,
        weightUnit = WeightUnit.KG,
        onRecordSet = { _, _ -> events += "log" },
        onStartCapture = { events += "start" },
        onStopCapture = { events += "stop" },
        hasBleMetrics = ble,
        onCancel = { events += "cancel" },
    )

    @Test
    fun loadingFromMachine() {
        shot("assess-loading-ble") { Loading(loading, true) }
        rule.onNodeWithContentDescription("Start Set").performClick()
        rule.onNodeWithText("Cancel Assessment").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(listOf("start", "cancel"), events)
    }

    @Test
    fun loadingCapturing() {
        rule.mainClock.autoAdvance = false
        rule.setScreen(ThemeMode.DARK) {
            PhoenixScreenBackground { Loading(loading.copy(isCapturing = true, liveVelocityMs = 0.61f), true) }
        }
        rule.mainClock.advanceTimeBy(600)
        rule.saveScreen("assess-capturing.png")
        rule.onNodeWithText("Cancel Assessment").assertIsNotEnabled()
    }

    @Test
    fun loadingManualAndStopped() = shot("assess-loading-manual", ThemeMode.LIGHT) { Loading(loading, false) }

    @Test
    fun loadingThresholdReached() = shot("assess-threshold") { Loading(loading.copy(shouldStop = true), true) }

    @Composable
    private fun Results() = ResultsContent(
        step = AssessmentStep.Results(
            estimatedOneRepMaxKg = 44f,
            r2 = 0.96f,
            loadVelocityPoints = listOf(LoadVelocityPoint(20f, 1.12f), LoadVelocityPoint(32.5f, 0.61f)),
        ),
        weightUnit = WeightUnit.KG,
        onAccept = { events += "accept" },
        onDiscard = { events += "discard" },
    )

    @Test
    fun results() {
        shot("assess-results") { Results() }
        rule.onNodeWithText("Accept & Save").performScrollTo().performClick()
        rule.onNodeWithText("Discard").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(listOf("accept", "discard"), events)
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun resultsGermanNarrow() = shot("assess-results-narrow", scale = 1.3f) { Results() }

    @Test
    fun complete() {
        shot("assess-complete") { CompleteContent(AssessmentStep.Complete(44f, long.name), WeightUnit.KG) { events += "done" } }
        rule.onNodeWithText("Done").performClick()
        rule.waitForIdle()
        assertEquals(listOf("done"), events)
    }
}
