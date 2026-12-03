package com.devil.phoenixproject.presentation.components.charts

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.presentation.components.PhoenixFlatCard
import com.devil.phoenixproject.presentation.components.VolumeHistoryChart
import com.devil.phoenixproject.presentation.components.VolumePoint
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = RENDER_PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChartsRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val day = 86_400_000L
    private val sessions = (0..4).map { daysAgo ->
        WorkoutSession(
            timestamp = currentTimeMillis() - daysAgo * day,
            weightPerCableKg = 30f + daysAgo * 4,
            totalReps = 24,
            workingReps = 24,
        )
    }
    private val modes = listOf(
        "Old School" to 14f, "Pump" to 9f, "Time Under Tension" to 6f,
        "Echo" to 5f, "Eccentric Only" to 3f, "TUT Beast" to 2f,
    )
    private val volume = listOf("Mon" to 2100f, "Tue" to 3400f, "Wed" to 1800f, "Thu" to 3840f)
    private val weight = listOf("Mon" to 40f, "Tue" to 45f, "Wed" to 42f, "Thu" to 55f)

    private fun show(theme: ThemeMode, fontScale: Float = 1f, content: @Composable () -> Unit) {
        rule.setScreen(theme, fontScale) {
            Surface(color = MaterialTheme.colorScheme.background) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }
            }
        }
    }

    @Composable
    private fun Card(content: @Composable () -> Unit) = PhoenixFlatCard(Modifier.fillMaxWidth()) { content() }

    @Composable
    private fun Filled() {
        Card { VolumeTrendChart(sessions, WeightUnit.KG) }
        Card { ComboChart(volume, weight, columnLabel = "Volume (kg)", lineLabel = "Max weight (kg)", columnUnit = "kg", lineUnit = "kg") }
        Card { MuscleGroupCircleChart(modes) }
    }

    @Composable
    private fun Rest() {
        Card { GaugeChart(36f, 50f, label = "Workouts") }
        Card { RadarChart(listOf("ROM" to 0.8f, "Velocity" to 0.6f, "Symmetry" to 0.9f, "Control" to 0.5f)) }
    }

    @Test
    fun volumePeriodIsASingleChoice() {
        show(ThemeMode.LIGHT) { Filled() }
        rule.onNodeWithText("Week").assertIsSelected()
        rule.onNodeWithText("Month").performClick().assertIsSelected()
        rule.onNodeWithText("Week").assertIsNotSelected()
        rule.saveScreen("charts-light.png")
    }

    @Test
    fun filledDark() {
        show(ThemeMode.DARK) { Filled() }
        rule.saveScreen("charts-dark.png")
    }

    @Test
    fun gaugeAndRadar() {
        show(ThemeMode.DARK) { Rest() }
        rule.saveScreen("charts-gauge-radar-dark.png")
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun narrowLargeText() {
        show(ThemeMode.LIGHT, 1.3f) { Filled() }
        rule.saveScreen("charts-narrow-de.png")
    }

    private fun slices(theme: ThemeMode, file: String) {
        val eight = modes + listOf("Seventh" to 2f, "Eighth" to 2f)
        show(theme) {
            Card { MuscleGroupCircleChart(eight.take(5)) }
            Card { MuscleGroupCircleChart(eight) }
            Card {
                VolumeHistoryChart(
                    listOf(VolumePoint("Mon", 2100f), VolumePoint("Tue", 0f), VolumePoint("Wed", 3400f)),
                )
            }
        }
        rule.saveScreen(file)
    }

    @Test
    fun fiveAndEightSlicesDark() = slices(ThemeMode.DARK, "charts-slices-dark.png")

    @Test
    fun fiveAndEightSlicesLight() = slices(ThemeMode.LIGHT, "charts-slices-light.png")

    @Test
    fun emptyStates() {
        show(ThemeMode.DARK) {
            Card { MuscleGroupCircleChart(emptyList()) }
            Card { GaugeChart(1f, 0f) }
            Card { ComboChart(emptyList(), emptyList()) }
        }
        rule.onNodeWithText("Invalid target value").assertExists()
        rule.saveScreen("charts-empty-dark.png")
    }
}
