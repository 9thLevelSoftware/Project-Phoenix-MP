package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.WeightTextScale
import com.devil.phoenixproject.presentation.screen.SetRow
import com.devil.phoenixproject.presentation.util.LocalWeightTextScale
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.calculateWindowSizeClass
import com.devil.phoenixproject.presentation.viewmodel.ExerciseType
import com.devil.phoenixproject.presentation.viewmodel.SetConfiguration
import com.devil.phoenixproject.presentation.viewmodel.SetMode
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Issue #1529: layout of the real [SetRow] at real window widths, including the 10 dp sheet inset.
 * Uses MaterialTheme: PhoenixTheme updates the status bar, which needs a UIApplication the test host lacks.
 */
@OptIn(ExperimentalTestApi::class)
class ExerciseSetRowIosLayoutTest {

    private class Bounds(val decrease: Rect, val edit: Rect, val increase: Rect, val value: Rect)

    private fun ComposeUiTest.bounds(field: String, value: String): Bounds {
        fun node(description: String) =
            onNode(hasContentDescription(description, substring = true)).fetchSemanticsNode().boundsInRoot
        return Bounds(
            node("Decrease Set 2, $field"),
            node("Edit Set 2, $field"),
            node("Increase Set 2, $field"),
            node("Set 2, $field, $value"),
        )
    }

    private fun check(
        window: Int,
        suffix: String,
        scale: WeightTextScale = WeightTextScale.STANDARD,
        sideBySide: Boolean,
        detached: Boolean,
    ) = runSkikoComposeUiTest(size = Size(window * 3f, 6000f), density = Density(3f)) {
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(3f, 1f),
                LocalWindowSizeClass provides calculateWindowSizeClass(window.dp, 2000.dp),
                LocalWeightTextScale provides scale,
            ) {
                MaterialTheme {
                    Column(Modifier.width(window.dp)) {
                        SetRow(
                            setConfig = SetConfiguration(setNumber = 2, reps = 10, weightPerCable = 220.5f),
                            setMode = SetMode.REPS,
                            exerciseType = ExerciseType.STANDARD,
                            weightSuffix = suffix,
                            maxWeight = 250f,
                            weightStep = 0.5f,
                            canDelete = true,
                            onRepsChange = {},
                            onWeightChange = {},
                            onDurationChange = {},
                            onRestChange = {},
                            onDelete = {},
                            sheetInset = 10.dp,
                        )
                    }
                }
            }
        }
        waitForIdle()
        val reps = bounds("Reps", "10")
        val weight = bounds("Weight per Cable", "220.5 $suffix")
        if (sideBySide) {
            assertTrue(weight.decrease.left >= reps.increase.right, "weight should sit beside reps")
            assertTrue(abs(weight.decrease.top - reps.decrease.top) < 1f, "the selectors should share one line")
        } else {
            assertTrue(weight.decrease.top >= reps.increase.bottom, "weight should stack below reps")
        }
        for (field in listOf(reps, weight)) {
            val actions = listOf(field.decrease, field.edit, field.increase)
            assertTrue(actions.all { abs(it.center.y - field.edit.center.y) <= 1f }, "actions should share one line")
            assertTrue(field.decrease.right <= field.edit.left + 1f && field.edit.right <= field.increase.left + 1f, "actions overlap")
            val left = 24 * 3f
            val right = (window - 24) * 3f
            assertTrue(field.decrease.left >= left - 1f && field.increase.right <= right + 1f, "actions leave the card")
            assertTrue(field.value.left >= left - 1f && field.value.right <= right + 1f, "value leaves the card")
            if (detached) {
                assertTrue(field.edit.top >= field.value.bottom, "actions should sit below the value")
            } else {
                assertTrue(field.value.left >= field.decrease.right - 1f && field.value.right <= field.edit.left + 1f, "value overlaps the actions")
            }
        }
    }

    @Test
    fun sideBySideAt640Kg() = check(640, "kg", sideBySide = true, detached = false)

    @Test
    fun stackedInlineAt390Kg() = check(390, "kg", sideBySide = false, detached = false)

    @Test
    fun actionsBelowAt320ExtraLargeLbs() =
        check(320, "lbs", WeightTextScale.EXTRA_LARGE, sideBySide = false, detached = true)

    @Test
    fun actionsBelowAt220Kg() = check(220, "kg", sideBySide = false, detached = true)

    @Test
    fun actionsBelowAt220ExtraLargeLbs() =
        check(220, "lbs", WeightTextScale.EXTRA_LARGE, sideBySide = false, detached = true)
}
