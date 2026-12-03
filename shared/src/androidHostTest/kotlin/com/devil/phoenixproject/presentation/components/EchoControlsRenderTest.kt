package com.devil.phoenixproject.presentation.components

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.ExerciseConfig
import com.devil.phoenixproject.domain.model.ProgramMode
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-port")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EchoControlsRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    @Test
    fun eccentricSliderShowsTheLoadTheMachineRunsForALegacyValue() {
        rule.setContent {
            MaterialTheme { EccentricLoadSlider(percent = 85, onPercentChange = {}, modifier = Modifier.width(361.dp)) }
        }

        rule.onNodeWithText("75%").assertExists()
        rule.onNode(hasText("85%")).assertDoesNotExist()
        saveScreenshot("eccentric-slider-legacy-85.png")
    }

    @Test
    fun eccentricSliderOnlyEmitsLoadsTheMachineAccepts() {
        val emitted = mutableListOf<Int>()
        rule.setContent {
            MaterialTheme { EccentricLoadSlider(percent = 100, onPercentChange = { emitted += it }) }
        }
        val slider = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        val rangeInfo = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        val positions = rangeInfo.steps + 2
        val start = rangeInfo.range.start
        val span = rangeInfo.range.endInclusive - start

        repeat(positions) { i ->
            slider.performSemanticsAction(SemanticsActions.SetProgress) { it(start + span * i / (positions - 1)) }
        }

        assertEquals(
            EccentricLoad.entries.map { it.percentage }.toSet() - 100,
            emitted.toSet(),
        )
    }

    @Test
    fun configModalEchoSliderOnlyStoresLoadsTheMachineAccepts() {
        val stored = mutableSetOf<Int>()
        rule.setContent {
            MaterialTheme {
                ExerciseConfigModal(
                    exerciseName = "Bench Press",
                    templateSets = 3,
                    templateReps = 10,
                    oneRepMaxKg = null,
                    initialConfig = ExerciseConfig(exerciseName = "Bench Press", mode = ProgramMode.Echo),
                    onConfirm = { stored += it.eccentricLoadPercent },
                    onDismiss = {},
                    planningMaxWeightPerCableKg = 100f,
                )
            }
        }
        val slider = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        val rangeInfo = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        val positions = rangeInfo.steps + 2
        val start = rangeInfo.range.start
        val span = rangeInfo.range.endInclusive - start

        repeat(positions) { i ->
            slider.performSemanticsAction(SemanticsActions.SetProgress) { it(start + span * i / (positions - 1)) }
            rule.onNodeWithText("Apply").performClick()
        }

        assertEquals(EccentricLoad.entries.map { it.percentage }.filter { it >= 100 }.toSet(), stored)
    }

    @Test
    fun configModalApplySnapsAnUntouchedLegacyEchoLoad() {
        assertEquals(75, applyUntouched(ExerciseConfig(exerciseName = "Bench Press", mode = ProgramMode.Echo, eccentricLoadPercent = 85)))
    }

    @Test
    fun configModalApplyKeepsAnUntouchedEchoLoadBelowTheSliderRange() {
        assertEquals(50, applyUntouched(ExerciseConfig(exerciseName = "Bench Press", mode = ProgramMode.Echo, eccentricLoadPercent = 50)))
    }

    @Test
    fun configModalEccentricOnlyKeepsItsOverloadRangeAfterAnEchoLoad() {
        assertEquals(100, applyUntouched(ExerciseConfig(exerciseName = "Bench Press", mode = ProgramMode.EccentricOnly, eccentricLoadPercent = 50)))
        rule.onNodeWithText("50%").assertDoesNotExist()
    }

    private fun applyUntouched(initial: ExerciseConfig): Int {
        var stored: Int? = null
        rule.setContent {
            MaterialTheme {
                ExerciseConfigModal(
                    exerciseName = initial.exerciseName,
                    templateSets = 3,
                    templateReps = 10,
                    oneRepMaxKg = null,
                    initialConfig = initial,
                    onConfirm = { stored = it.eccentricLoadPercent },
                    onDismiss = {},
                    planningMaxWeightPerCableKg = 100f,
                )
            }
        }
        rule.onNodeWithText("Apply").performClick()
        return checkNotNull(stored)
    }

    @Test
    fun echoLevelPillsAreGloveSizedRadioButtons() {
        var selected by mutableStateOf(EchoLevel.HARDER)
        rule.setContent {
            MaterialTheme {
                EchoLevelPillSelector(
                    selectedLevel = selected,
                    onLevelChange = { selected = it },
                    modifier = Modifier.width(361.dp),
                )
            }
        }

        EchoLevel.entries.forEach { level ->
            val pill = rule.onNode(hasText(level.displayName) and isRadioButton)
            val bounds = pill.getUnclippedBoundsInRoot()
            assertTrue("${level.displayName} pill is ${bounds.bottom - bounds.top} tall", bounds.bottom - bounds.top >= 48.dp)
            if (level == EchoLevel.HARDER) pill.assertIsSelected() else pill.assertIsNotSelected()
        }

        rule.onNode(hasText("Epic") and isRadioButton).performClick()
        rule.waitForIdle()

        assertEquals(EchoLevel.EPIC, selected)
        rule.onNode(hasText("Epic") and isRadioButton).assertIsSelected()
        saveScreenshot("echo-level-pills-epic.png")
    }

    private val isRadioButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    private fun saveScreenshot(name: String) {
        val dir = File("build/reports/ux-fix").apply { mkdirs() }
        File(dir, name).outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}