package com.devil.phoenixproject.presentation.components

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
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

/** UX-30: the Volume vs Intensity legend names both units; the PNG shows the labelled axes and dates. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UxUnitsVolumeChartRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    @Test
    @Config(qualifiers = "w375dp-h812dp-xxhdpi", fontScale = 1.0f)
    fun legendNamesUnitsAt375dp() = assertChart("volume-vs-intensity-375dp-fs1.0.png")

    @Test
    @Config(qualifiers = "w375dp-h812dp-xxhdpi", fontScale = 1.5f)
    fun legendNamesUnitsAt375dpFontScale150() = assertChart("volume-vs-intensity-375dp-fs1.5.png")

    private fun assertChart(screenshot: String) {
        val noonUtcNov3 = 1_793_707_200_000L
        val sessions = List(7) { i ->
            WorkoutSession(
                id = "s$i",
                timestamp = noonUtcNov3 + i * 2 * 86_400_000L,
                mode = "OldSchool",
                weightPerCableKg = 40f + i * 2.5f,
                totalReps = 10,
                totalVolumeKg = (40f + i * 2.5f) * 2 * (8 + i % 3),
                heaviestLiftKg = 40f + i * 2.5f,
            )
        }
        rule.setContent {
            PhoenixTheme(themeMode = ThemeMode.LIGHT) {
                VolumeVsIntensityCard(sessions, WeightUnit.LB, Modifier.padding(16.dp))
            }
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
        File("build/reports/ux-fix").apply { mkdirs() }.resolve(screenshot).outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }

        listOf("Volume (lbs)", "Max weight (lbs/cable)").forEach { legend ->
            val node = rule.onNodeWithText(legend)
            val layouts = mutableListOf<TextLayoutResult>()
            node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            assertEquals("$legend wraps", 1, layouts.single().lineCount)
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue("$legend ($bounds) leaves the 375dp screen", bounds.left >= 0.dp && bounds.right <= 375.dp)
        }
    }
}
