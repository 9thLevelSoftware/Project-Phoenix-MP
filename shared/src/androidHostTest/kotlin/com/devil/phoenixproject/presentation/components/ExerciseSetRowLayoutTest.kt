package com.devil.phoenixproject.presentation.components

import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import android.widget.NumberPicker
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.WeightTextScale
import com.devil.phoenixproject.presentation.screen.SetRow
import com.devil.phoenixproject.presentation.util.LocalWeightTextScale
import com.devil.phoenixproject.presentation.viewmodel.ExerciseType
import com.devil.phoenixproject.presentation.viewmodel.SetConfiguration
import com.devil.phoenixproject.presentation.viewmodel.SetMode
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Issue #1529: layout of the real [SetRow] at real window widths, including the 10 dp sheet inset.
 * The set-scoped button names exist only in the measured layout, so a silent return to the old
 * stacked picker fails here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w640dp-h2400dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExerciseSetRowLayoutTest {

    @get:Rule
    val rule = createComposeRule()

    private fun pickers(view: View): List<NumberPicker> = when (view) {
        is NumberPicker -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { pickers(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun button(description: String): Rect =
        rule.onNodeWithContentDescription(description).fetchSemanticsNode().boundsInRoot

    private fun check(
        window: Int,
        suffix: String,
        scale: WeightTextScale = WeightTextScale.STANDARD,
        sideBySide: Boolean,
        weightDetached: Boolean,
    ) {
        lateinit var root: View
        rule.setScreen(ThemeMode.LIGHT, 1f) {
            root = LocalView.current
            CompositionLocalProvider(LocalWeightTextScale provides scale) {
                Column(Modifier.width(window.dp)) {
                    SetRow(
                        setConfig = SetConfiguration(setNumber = 2, reps = 10, weightPerCable = 220.5f),
                        setMode = SetMode.REPS,
                        exerciseType = ExerciseType.STANDARD,
                        weightSuffix = suffix,
                        maxWeight = 250f,
                        weightStep = 0.5f,
                        canDelete = true,
                        repeatCount = 3,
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
        rule.waitForIdle()

        val repsDecrease = button("Decrease Set 2, Reps")
        val repsIncrease = button("Increase Set 2, Reps")
        val weightDecrease = button("Decrease Set 2, Weight per Cable")
        val weightIncrease = button("Increase Set 2, Weight per Cable")
        if (sideBySide) {
            assertTrue(weightDecrease.left >= repsIncrease.right, "weight should sit beside reps")
            assertEquals(repsDecrease.top, weightDecrease.top, "the selectors should share one line")
        } else {
            assertTrue(weightDecrease.top >= repsIncrease.bottom, "weight should stack below reps")
        }

        val left = 24 * 2f
        val right = (window - 24) * 2f
        for ((decrease, increase) in listOf(repsDecrease to repsIncrease, weightDecrease to weightIncrease)) {
            assertTrue(abs(decrease.center.y - increase.center.y) <= 1f, "buttons should share one line")
            assertTrue(decrease.right <= increase.left, "buttons overlap")
            assertTrue(decrease.left >= left - 1f && increase.right <= right + 1f, "buttons leave the card")
        }

        // Repeat, reps and weight: each selected value must be complete and fit its wheel.
        val wheels = pickers(root)
        assertEquals(listOf("3 x", "10 reps", "220.5 $suffix"), wheels.map { it.displayedValues[it.value] })
        for (wheel in wheels) {
            val text = wheel.displayedValues[wheel.value]
            val textWidth = Paint().apply { textSize = wheel.textSize }.measureText(text)
            assertTrue(textWidth <= wheel.width, "'$text' needs $textWidth px but its wheel is ${wheel.width} px")
        }
        val location = IntArray(2).also { wheels.last().getLocationInWindow(it) }
        if (weightDetached) {
            assertTrue(weightDecrease.top >= location[1] + wheels.last().height, "buttons should sit below the weight")
        } else {
            assertTrue(weightDecrease.right <= location[0] + 1f, "the decrease button overlaps the weight")
            assertTrue(weightIncrease.left >= location[0] + wheels.last().width - 1f, "the increase button overlaps the weight")
        }
    }

    @Test
    fun sideBySideAt640Kg() = check(640, "kg", sideBySide = true, weightDetached = false)

    @Test
    fun sideBySideAt412Kg() = check(412, "kg", sideBySide = true, weightDetached = false)

    @Test
    fun stackedInlineAt360Lbs() = check(360, "lbs", sideBySide = false, weightDetached = false)

    @Test
    fun weightButtonsBelowAt320ExtraLargeLbs() =
        check(320, "lbs", WeightTextScale.EXTRA_LARGE, sideBySide = false, weightDetached = true)

    @Test
    fun weightButtonsBelowAt220Kg() = check(220, "kg", sideBySide = false, weightDetached = true)

    @Test
    fun weightButtonsBelowAt220ExtraLargeLbs() =
        check(220, "lbs", WeightTextScale.EXTRA_LARGE, sideBySide = false, weightDetached = true)
}
