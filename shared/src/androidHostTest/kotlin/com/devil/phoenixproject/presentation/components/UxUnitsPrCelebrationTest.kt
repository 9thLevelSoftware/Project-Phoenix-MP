package com.devil.phoenixproject.presentation.components

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.presentation.util.AchievedLoadPresentation
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.presentation.util.PlatformAccessibilitySettings
import com.devil.phoenixproject.ui.theme.PhoenixTheme
import com.devil.phoenixproject.ui.theme.ThemeMode
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** UX-19: the PR celebration states the unit and that the load is per cable. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UxUnitsPrCelebrationTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    @Test
    fun celebrationTextCarriesUnitAndPerCable() {
        assertEquals("100.1 lbs/cable × 8 reps", AchievedLoadPresentation.prCelebrationText(45.4f, 8, WeightUnit.LB))
        assertEquals("45.4 kg/cable × 8 reps", AchievedLoadPresentation.prCelebrationText(45.4f, 8, WeightUnit.KG))
    }

    @Test
    @Config(qualifiers = "w375dp-h812dp-xxhdpi", fontScale = 1.0f)
    fun celebrationRendersWholeAt375dp() = assertCelebration("pr-celebration-375dp-fs1.0.png")

    @Test
    @Config(qualifiers = "w375dp-h812dp-xxhdpi", fontScale = 1.5f)
    fun celebrationRendersWholeAt375dpFontScale150() = assertCelebration("pr-celebration-375dp-fs1.5.png")

    private fun assertCelebration(screenshot: String) {
        val text = AchievedLoadPresentation.prCelebrationText(45.4f, 8, WeightUnit.LB)
        rule.setContent {
            // Reduce motion stops the trophy pulse, whose spring ping-pong never lets the test go idle.
            CompositionLocalProvider(LocalPlatformAccessibilitySettings provides PlatformAccessibilitySettings(reduceMotion = true)) {
                PhoenixTheme(themeMode = ThemeMode.LIGHT) {
                    PRCelebrationDialog(
                        show = true,
                        exerciseName = "Barbell Squat",
                        weight = text,
                        workoutMode = "Old School",
                        onDismiss = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        val dialog = rule.onNode(isDialog())
        File("build/reports/ux-fix").apply { mkdirs() }.resolve(screenshot).outputStream().use {
            dialog.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }

        val node = rule.onNode(hasText(text), useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        assertTrue("\"$text\" is cut off", !layouts.single().hasVisualOverflow)
        val textBounds = node.getUnclippedBoundsInRoot()
        val dialogBounds = dialog.getUnclippedBoundsInRoot()
        assertTrue(
            "\"$text\" ($textBounds) leaves the dialog ($dialogBounds)",
            textBounds.left >= dialogBounds.left && textBounds.right <= dialogBounds.right,
        )
    }
}
