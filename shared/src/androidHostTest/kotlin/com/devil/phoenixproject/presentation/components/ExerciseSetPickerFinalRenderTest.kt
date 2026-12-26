package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import com.devil.phoenixproject.domain.model.WeightTextScale
import com.devil.phoenixproject.presentation.util.LocalWeightTextScale
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.presentation.screen.SetRow
import com.devil.phoenixproject.presentation.viewmodel.ExerciseType
import com.devil.phoenixproject.presentation.viewmodel.SetConfiguration
import com.devil.phoenixproject.presentation.viewmodel.SetMode
import com.devil.phoenixproject.testutil.saveScreen
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Issue #1529 final-visual gate (owner decision 2026-12-26): renders the REAL production
 * [SetRow] (the Configure Exercise set selector, including the fit/stack/detach/split
 * policy) on the host through Robolectric + Compose and saves one PNG per state to
 * `build/reports/design-realignment/issue-1529-*.png`. Each test also asserts that
 * rendering alone fires no value callbacks.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExerciseSetPickerFinalRenderTest {

    @get:Rule
    val rule = createComposeRule()

    private class Callbacks {
        var weightChanges = 0
        var repsChanges = 0
        var durationChanges = 0
    }

    private fun render(
        name: String,
        theme: ThemeMode,
        fontScale: Float,
        slotWidth: Dp,
        config: SetConfiguration,
        mode: SetMode,
        suffix: String,
        maxWeight: Float,
        step: Float,
        weightScale: WeightTextScale = WeightTextScale.STANDARD,
        repeatCount: Int = 1,
        isEchoMode: Boolean = false,
    ) {
        val callbacks = Callbacks()
        rule.setScreen(theme, fontScale) {
            CompositionLocalProvider(LocalWeightTextScale provides weightScale) {
                Column(Modifier.width(slotWidth)) {
                    SetRow(
                        setConfig = config,
                        setMode = mode,
                        exerciseType = ExerciseType.STANDARD,
                        weightSuffix = suffix,
                        maxWeight = maxWeight,
                        weightStep = step,
                        isEchoMode = isEchoMode,
                        canDelete = true,
                        repeatCount = repeatCount,
                        onRepeatCountChange = {},
                        onRepsChange = { callbacks.repsChanges++ },
                        onWeightChange = { callbacks.weightChanges++ },
                        onDurationChange = { callbacks.durationChanges++ },
                        onRestChange = {},
                        onDelete = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onRoot().assertIsDisplayed()
        rule.saveScreen("issue-1529-$name.png")
        assertEquals(0, callbacks.weightChanges, "$name: weight callback fired during render")
        assertEquals(0, callbacks.repsChanges, "$name: reps callback fired during render")
        assertEquals(0, callbacks.durationChanges, "$name: duration callback fired during render")
    }

    @Test
    fun setTwoRepsLightStandardText_360_44lbs() = render(
        name = "reps-light-360-lbs-44",
        theme = ThemeMode.LIGHT,
        fontScale = 1f,
        slotWidth = 360.dp,
        config = SetConfiguration(setNumber = 2, reps = 10, weightPerCable = 44f),
        mode = SetMode.REPS,
        suffix = "lbs",
        maxWeight = 250f,
        step = 0.5f,
    )

    @Test
    fun setTwoRepsDarkStandardText_360_44lbs() = render(
        name = "reps-dark-360-lbs-44",
        theme = ThemeMode.DARK,
        fontScale = 1f,
        slotWidth = 360.dp,
        config = SetConfiguration(setNumber = 2, reps = 10, weightPerCable = 44f),
        mode = SetMode.REPS,
        suffix = "lbs",
        maxWeight = 250f,
        step = 0.5f,
    )

    @Test
    fun fractionalKgNarrow_320() = render(
        name = "reps-light-320-kg-44p5",
        theme = ThemeMode.LIGHT,
        fontScale = 1f,
        slotWidth = 320.dp,
        config = SetConfiguration(setNumber = 2, reps = 8, weightPerCable = 44.5f),
        mode = SetMode.REPS,
        suffix = "kg",
        maxWeight = 250f,
        step = 0.5f,
    )

    @Test
    fun largeTextNarrow_320_1p3() = render(
        name = "reps-light-320-large-text-1p3",
        theme = ThemeMode.LIGHT,
        fontScale = 1.3f,
        slotWidth = 320.dp,
        config = SetConfiguration(setNumber = 2, reps = 10, weightPerCable = 44f),
        mode = SetMode.REPS,
        suffix = "lbs",
        maxWeight = 250f,
        step = 0.5f,
    )

    @Test
    fun widestValueAmrap_320() = render(
        name = "reps-amrap-light-320-widest-220p5",
        theme = ThemeMode.LIGHT,
        fontScale = 1f,
        slotWidth = 320.dp,
        config = SetConfiguration(setNumber = 2, reps = null, weightPerCable = 220.5f),
        mode = SetMode.REPS,
        suffix = "kg",
        maxWeight = 250f,
        step = 0.5f,
    )

    @Test
    fun timedDuration_360() = render(
        name = "timed-light-360-sec-30",
        theme = ThemeMode.LIGHT,
        fontScale = 1f,
        slotWidth = 360.dp,
        config = SetConfiguration(setNumber = 2, duration = 30, weightPerCable = 44f),
        mode = SetMode.DURATION,
        suffix = "lbs",
        maxWeight = 250f,
        step = 0.5f,
    )

    // Issue #1529 rev 2, spec section 5.2: the Android states that apply to this platform.

    @Test
    fun wideKgSideBySide_640() = render(
        name = "reps-light-640-standard-kg-44p5",
        theme = ThemeMode.LIGHT,
        fontScale = 1f,
        slotWidth = 640.dp,
        config = SetConfiguration(setNumber = 2, reps = 10, weightPerCable = 220.5f),
        mode = SetMode.REPS,
        suffix = "kg",
        maxWeight = 250f,
        step = 0.5f,
    )

    @Test
    fun sideBySideKg_412() = render(
        name = "reps-light-412-standard-kg-44p5",
        theme = ThemeMode.LIGHT,
        fontScale = 1f,
        slotWidth = 412.dp,
        config = SetConfiguration(setNumber = 2, reps = 10, weightPerCable = 44.5f),
        mode = SetMode.REPS,
        suffix = "kg",
        maxWeight = 250f,
        step = 0.5f,
    )

    @Test
    fun sideBySideLbs_412() = render(
        name = "reps-light-412-standard-lbs-44",
        theme = ThemeMode.LIGHT,
        fontScale = 1f,
        slotWidth = 412.dp,
        config = SetConfiguration(setNumber = 2, reps = 10, weightPerCable = 44f),
        mode = SetMode.REPS,
        suffix = "lbs",
        maxWeight = 250f,
        step = 0.5f,
    )

    @Test
    fun extraLargeLbsWeightActionsBelow_320() = render(
        name = "reps-light-320-extra-large-lbs-44",
        theme = ThemeMode.LIGHT,
        fontScale = 1f,
        slotWidth = 320.dp,
        config = SetConfiguration(setNumber = 2, reps = 10, weightPerCable = 44f),
        mode = SetMode.REPS,
        suffix = "lbs",
        maxWeight = 250f,
        step = 0.5f,
        weightScale = WeightTextScale.EXTRA_LARGE,
    )

    @Test
    fun standardActionsBelow_220() = render(
        name = "reps-light-220-standard-kg-44",
        theme = ThemeMode.LIGHT,
        fontScale = 1f,
        slotWidth = 220.dp,
        config = SetConfiguration(setNumber = 2, reps = 10, weightPerCable = 44f),
        mode = SetMode.REPS,
        suffix = "kg",
        maxWeight = 250f,
        step = 0.5f,
    )

    @Test
    fun extraLargeLbsAtFloor_220() = render(
        name = "reps-light-220-extra-large-lbs-220p5",
        theme = ThemeMode.LIGHT,
        fontScale = 1f,
        slotWidth = 220.dp,
        config = SetConfiguration(setNumber = 2, reps = 10, weightPerCable = 220.5f),
        mode = SetMode.REPS,
        suffix = "lbs",
        maxWeight = 250f,
        step = 0.5f,
        weightScale = WeightTextScale.EXTRA_LARGE,
    )

    @Test
    fun repeatPresent_220() = render(
        name = "reps-light-220-standard-repeat-3",
        theme = ThemeMode.LIGHT,
        fontScale = 1f,
        slotWidth = 220.dp,
        config = SetConfiguration(setNumber = 2, reps = 10, weightPerCable = 44f),
        mode = SetMode.REPS,
        suffix = "kg",
        maxWeight = 250f,
        step = 0.5f,
        repeatCount = 3,
    )

    @Test
    fun echoRepeatPresent_220() = render(
        name = "echo-light-220-standard-repeat-2",
        theme = ThemeMode.LIGHT,
        fontScale = 1f,
        slotWidth = 220.dp,
        config = SetConfiguration(setNumber = 2, reps = 10, weightPerCable = 44f),
        mode = SetMode.REPS,
        suffix = "kg",
        maxWeight = 250f,
        step = 0.5f,
        repeatCount = 2,
        isEchoMode = true,
    )

    @Test
    fun unsupportedNarrow_180_extraLarge_recordOnly() = render(
        name = "record-unsupported-180-extra-large-lbs",
        theme = ThemeMode.LIGHT,
        fontScale = 1f,
        slotWidth = 180.dp,
        config = SetConfiguration(setNumber = 2, reps = 10, weightPerCable = 220.5f),
        mode = SetMode.REPS,
        suffix = "lbs",
        maxWeight = 250f,
        step = 0.5f,
        weightScale = WeightTextScale.EXTRA_LARGE,
    )
}
