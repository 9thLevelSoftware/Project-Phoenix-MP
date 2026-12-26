package com.devil.phoenixproject.presentation.components

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import com.devil.phoenixproject.domain.model.WeightTextScale
import com.devil.phoenixproject.presentation.util.ExercisePickerFieldMetrics
import com.devil.phoenixproject.presentation.util.LocalWeightTextScale
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import kotlin.test.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Issue #1529 rev 2, acceptance A1: the Android native wheel must produce fit metrics at every
 * weight text scale. A null result silently keeps the old stacked picker, which is defect 1.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExercisePickerMetricsAvailabilityTest {

    @get:Rule
    val rule = createComposeRule()

    private fun metricsAt(scale: WeightTextScale, fontScale: Float): Triple<ExercisePickerFieldMetrics?, ExercisePickerFieldMetrics?, ExercisePickerFieldMetrics?> {
        var weight: ExercisePickerFieldMetrics? = null
        var reps: ExercisePickerFieldMetrics? = null
        var repeat: ExercisePickerFieldMetrics? = null
        rule.setScreen(ThemeMode.LIGHT, fontScale) {
            CompositionLocalProvider(LocalWeightTextScale provides scale) {
                weight = rememberExercisePickerMetrics(1f..250f, 0.5f, "kg")
                reps = rememberExercisePickerMetrics(1f..50f, 1f, "reps")
                repeat = rememberExercisePickerMetrics(1f..20f, 1f, "x")
            }
        }
        rule.waitForIdle()
        return Triple(weight, reps, repeat)
    }

    @Test
    fun metricsAreNonNullAtStandardText() {
        val (weight, reps, repeat) = metricsAt(WeightTextScale.STANDARD, 1f)
        assertNotNull(weight, "weight metrics null at Standard")
        assertNotNull(reps, "reps metrics null at Standard")
        assertNotNull(repeat, "repeat metrics null at Standard")
    }

    @Test
    fun metricsAreNonNullAtLargeText() {
        val (weight, reps, repeat) = metricsAt(WeightTextScale.LARGE, 1f)
        assertNotNull(weight, "weight metrics null at Large")
        assertNotNull(reps, "reps metrics null at Large")
        assertNotNull(repeat, "repeat metrics null at Large")
    }

    @Test
    fun metricsAreNonNullAtExtraLargeText() {
        val (weight, reps, repeat) = metricsAt(WeightTextScale.EXTRA_LARGE, 1f)
        assertNotNull(weight, "weight metrics null at Extra large")
        assertNotNull(reps, "reps metrics null at Extra large")
        assertNotNull(repeat, "repeat metrics null at Extra large")
    }
}
