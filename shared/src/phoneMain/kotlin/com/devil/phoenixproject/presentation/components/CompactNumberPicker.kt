package com.devil.phoenixproject.presentation.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.devil.phoenixproject.util.KmpUtils
import kotlin.math.abs
import kotlin.math.roundToInt
import com.devil.phoenixproject.presentation.util.ExercisePickerFieldMetrics

/** Opt-in layout for the exercise set selectors; null retains the existing picker. */
data class ExercisePickerLayout(
    val detachActions: Boolean,
    val splitUnit: Boolean,
    val fieldName: String,
)

@Composable
internal expect fun rememberExercisePickerMetrics(
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    suffix: String,
): ExercisePickerFieldMetrics?

/**
 * Compact Number Picker - Platform-specific number picker
 *
 * Platform implementations:
 * - Android: Native Android NumberPicker wheel
 * - iOS: Native UIPickerView wheel
 *
 * Supports both integer and fractional values with configurable step size.
 *
 * @param value Current value
 * @param onValueChange Callback when value changes
 * @param range Valid range for the picker
 * @param modifier Compose modifier
 * @param label Label displayed above the picker
 * @param suffix Unit suffix (e.g., "kg", "lbs")
 * @param step Step increment between values
 * @param compactWheel Shorter, narrower wheel for dense layouts (e.g. Just Lift)
 * @param applySelectorScale Explicit opt-in so picker text, label, and +/- controls honor [LocalWeightTextScale]
 */
@Composable
expect fun CompactNumberPicker(
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    label: String = "",
    suffix: String = "",
    step: Float = 1.0f,
    compactWheel: Boolean = false,
    applySelectorScale: Boolean = false,
    exerciseLayout: ExercisePickerLayout? = null,
)

/**
 * Overload for backward compatibility with Int values
 */
@Composable
expect fun CompactNumberPicker(
    value: Int,
    onValueChange: (Int) -> Unit,
    range: IntRange,
    modifier: Modifier = Modifier,
    label: String = "",
    suffix: String = "",
    applySelectorScale: Boolean = false,
    exerciseLayout: ExercisePickerLayout? = null,
)

/**
 * Integer-step wheel grid shared by the Android and iOS number pickers.
 *
 * Each entry is `start + index * step`, clamped to the range. When the last
 * entry is farther than 0.0001 from the range end, the end is appended so the
 * maximum stays selectable. A non-positive step or an inverted range yields
 * an empty list.
 */
internal fun compactNumberPickerValues(
    range: ClosedFloatingPointRange<Float>,
    step: Float,
): List<Float> {
    if (step <= 0f || range.start > range.endInclusive) {
        return emptyList()
    }
    return buildList {
        val start = range.start
        val end = range.endInclusive
        val totalSteps = (((end - start) / step).toInt()).coerceAtLeast(0)
        for (index in 0..totalSteps) {
            add((start + (index * step)).coerceIn(start, end))
        }
        if (isEmpty() || abs(last() - end) > 0.0001f) {
            add(end)
        }
    }
}

internal fun formatCompactNumberPickerValue(value: Float, step: Float): String {
    val decimals = decimalPlacesForStep(step)
    val formatted = if (decimals <= 0) {
        if (value % 1.0f == 0f) {
            value.toInt().toString()
        } else {
            KmpUtils.formatFloat(value, 2).trimEnd('0').trimEnd('.')
        }
    } else {
        KmpUtils.formatFloat(value, decimals).trimEnd('0').trimEnd('.')
    }

    return if (formatted == "-0") "0" else formatted
}

private fun decimalPlacesForStep(step: Float): Int {
    if (step <= 0f) return 0

    var scaled = step
    for (decimals in 0..4) {
        if (abs(scaled.roundToInt() - scaled) < 0.0001f) {
            return decimals
        }
        scaled *= 10f
    }

    return 4
}
