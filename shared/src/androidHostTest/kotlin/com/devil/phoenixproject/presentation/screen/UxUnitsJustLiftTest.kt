package com.devil.phoenixproject.presentation.screen

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.ui.theme.PhoenixTheme
import com.devil.phoenixproject.ui.theme.ThemeMode
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** UX-23: Just Lift's live load is the two-cable total and says so. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w375dp-h812dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UxUnitsJustLiftTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    @Test
    fun liveLoadIsLabelledAsTheTotalOfBothCables() {
        rule.setContent {
            PhoenixTheme(themeMode = ThemeMode.LIGHT) {
                ActiveStatusCard(
                    workoutState = WorkoutState.Active,
                    currentMetric = WorkoutMetric(loadA = 50f, loadB = 50f, positionA = 0f, positionB = 0f),
                    repCount = RepCount(workingReps = 5),
                    weightUnit = WeightUnit.KG,
                    formatWeight = { kg, _ -> "${kg.toInt()} kg" },
                    onStopWorkout = {},
                )
            }
        }
        rule.waitForIdle()
        File("build/reports/ux-fix").apply { mkdirs() }.resolve("just-lift-active-375dp.png").outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }

        rule.onNodeWithText("Total load").assertIsDisplayed()
        rule.onNodeWithText("100 kg").assertIsDisplayed()
        rule.onAllNodesWithText("Load").assertCountEquals(0)
    }
}
