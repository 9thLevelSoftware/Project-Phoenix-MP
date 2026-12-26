package com.devil.phoenixproject.presentation.components

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Looper
import android.view.View
import android.util.TypedValue
import android.widget.EditText
import android.widget.NumberPicker
import com.devil.phoenixproject.presentation.util.ExerciseHeadingText
import com.devil.phoenixproject.presentation.util.ExercisePickerFieldMetrics
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.devil.phoenixproject.presentation.util.LocalWeightTextScale
import com.devil.phoenixproject.presentation.util.effectiveWeightTextScale
import com.devil.phoenixproject.presentation.util.scaledForWeightValue
import com.devil.phoenixproject.presentation.util.scaledSelectorButtonSizeDp
import com.devil.phoenixproject.presentation.util.scaledSelectorIconSizeDp
import com.devil.phoenixproject.presentation.util.scaledWeightWheelHeightDp
import com.devil.phoenixproject.presentation.util.weightTextMultiplier
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal actual fun rememberExercisePickerMetrics(
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    suffix: String,
): ExercisePickerFieldMetrics? {
    // This contract is only for the non-compact, scaled exercise selectors.
    val context = LocalContext.current
    val configuration = Configuration(LocalConfiguration.current)
    val density = LocalDensity.current
    val scale = LocalWeightTextScale.current
    val effectiveScale = effectiveWeightTextScale(scale, density.fontScale)
    val textSizePx = with(density) {
        (20f * weightTextMultiplier(scale.preferenceFactor, density.fontScale)).sp.toPx()
    }.roundToInt().toFloat()
    val wheelHeight = with(density) { scaledWeightWheelHeightDp(120f, effectiveScale).dp.roundToPx() }
    val buttonSize = with(density) { scaledSelectorButtonSizeDp(48f, effectiveScale).dp.roundToPx() }
    val gap = with(density) { 8.dp.roundToPx() }
    val unitStyle = LocalTextStyle.current.merge(
        MaterialTheme.typography.titleMedium.copy(
            fontSize = (20f * weightTextMultiplier(scale.preferenceFactor, density.fontScale)).sp,
        ),
    )
    val measurer = rememberTextMeasurer()
    return remember(context, context.theme, configuration, density, scale, range.start, range.endInclusive,
        step, suffix, textSizePx, wheelHeight, buttonSize, gap, unitStyle, measurer) {
        if (Looper.myLooper() != Looper.getMainLooper() ||
            !textSizePx.isFinite() || textSizePx <= 0f || wheelHeight <= 0 || buttonSize <= 0 ||
            suffix.length > 256 || suffix.any { it == '\n' || it == '\r' }
        ) return@remember null
        val values = boundedCompactNumberPickerValues(range, step)
        if (values.isEmpty()) return@remember null
        try {
            val numeric = compactNumberPickerLabels(values, step, "")
            val full = compactNumberPickerLabels(values, step, suffix)
            if (full.any { it.length > 512 || it.any { c -> c == '\n' || c == '\r' } }) return@remember null
            val fullSize = measureNativePicker(context, textSizePx, full, wheelHeight) ?: return@remember null
            val numericSize = measureNativePicker(context, textSizePx, numeric, wheelHeight) ?: return@remember null
            // Detect platforms/themes that ignore displayed labels or clamp the native
            // requested width. This is a necessary check, not proof for every OEM.
            val shortSize = measureNativePicker(context, textSizePx, arrayOf("0"), wheelHeight) ?: return@remember null
            val longSize = measureNativePicker(context, textSizePx, arrayOf("W".repeat(128)), wheelHeight) ?: return@remember null
            if (longSize.first <= shortSize.first || fullSize.first < shortSize.first ||
                numericSize.first < shortSize.first || maxOf(fullSize.second, numericSize.second) > wheelHeight
            ) return@remember null
            val unit = if (suffix.isEmpty()) null else measurer.measure(
                text = suffix, style = unitStyle, maxLines = 1, softWrap = false,
            )
            if (unit?.hasVisualOverflow == true) return@remember null
            ExercisePickerFieldMetrics(
                fullLabelWidth = maxOf(fullSize.first, numericSize.first),
                numericWidth = numericSize.first,
                unitWidth = unit?.size?.width ?: 0,
                nativeWheelMinWidth = shortSize.first,
                nativeWheelMinHeight = wheelHeight,
                actionWidths = listOf(buttonSize, buttonSize),
                actionGap = gap,
            )
        } catch (_: Exception) {
            null
        }
    }
}

/** Detached native onMeasure, with the same constructor/theme and size as AndroidView. */
private fun measureNativePicker(context: Context, textSizePx: Float, labels: Array<String>, wheelHeightPx: Int): Pair<Int, Int>? {
    val picker = NumberPicker(context)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        picker.textSize = textSizePx
        if (abs(picker.textSize - textSizePx) > 0.5f) return null
    } else if (!picker.applyLegacyNumberPickerTextSize(textSizePx)) {
        // A detached probe cannot wait for a posted style update. Never report
        // dimensions from the default paint when the requested size is unknown.
        return null
    }
    picker.minValue = 0
    picker.maxValue = labels.lastIndex
    picker.displayedValues = labels
    picker.wrapSelectorWheel = false
    if (picker.displayedValues?.contentEquals(labels) != true) return null
    val unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
    // Unconstrained, NumberPicker always reports its 180dp maximum height. Measure at the
    // height the production wheel is actually given, then check that three rows of text fit.
    picker.measure(unspecified, View.MeasureSpec.makeMeasureSpec(wheelHeightPx, View.MeasureSpec.EXACTLY))
    val lineHeight = android.graphics.Paint().apply { textSize = textSizePx }.fontMetricsInt.let { it.descent - it.ascent }
    if (lineHeight * 3 > wheelHeightPx) return null
    if (picker.measuredWidth <= 0 || picker.measuredHeight <= 0 ||
        picker.measuredWidthAndState and View.MEASURED_STATE_MASK != 0 ||
        picker.measuredHeightAndState and View.MEASURED_STATE_MASK != 0
    ) return null
    return picker.measuredWidth to picker.measuredHeight
}

// Limit the extra label arrays and native widgets allocated for measurement only.
private fun boundedCompactNumberPickerValues(
    range: ClosedFloatingPointRange<Float>,
    step: Float,
): List<Float> {
    val start = range.start
    val end = range.endInclusive
    if (!start.isFinite() || !end.isFinite() || !step.isFinite() || step <= 0f || start > end) {
        return emptyList()
    }
    // Match the Float arithmetic in compactNumberPickerValues, including overflow.
    val steps = (end - start) / step
    if (!steps.isFinite() || steps > 10_000f) return emptyList()
    return compactNumberPickerValues(range, step)
}

/**
 * Android implementation using native NumberPicker wheel.
 * Provides smooth wheel-based number selection with proper physics.
 */
@Composable
actual fun CompactNumberPicker(
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier,
    label: String,
    suffix: String,
    step: Float,
    compactWheel: Boolean,
    applySelectorScale: Boolean,
    exerciseLayout: ExercisePickerLayout?,
) {
    val density = LocalDensity.current
    val fontScale = density.fontScale
    val weightTextScale = LocalWeightTextScale.current
    val effectiveScale = if (applySelectorScale) {
        effectiveWeightTextScale(weightTextScale, fontScale)
    } else {
        1f
    }
    val baseWheelHeightDp = if (compactWheel) 96f else 120f
    val wheelHeight = if (applySelectorScale) {
        scaledWeightWheelHeightDp(baseWheelHeightDp, effectiveScale).dp
    } else {
        scaledWeightWheelHeightDp(baseWheelHeightDp, fontScale.coerceAtLeast(1f)).dp
    }
    val selectorTextSizePx: Float? = if (applySelectorScale) {
        val baseSp = if (compactWheel) 18f else 20f
        val targetSp = baseSp * weightTextMultiplier(weightTextScale.preferenceFactor, fontScale)
        with(density) { targetSp.sp.toPx() }.roundToInt().toFloat()
    } else {
        null
    }
    val baseButtonSizeDp = 48f
    val buttonSize = if (applySelectorScale) {
        scaledSelectorButtonSizeDp(baseButtonSizeDp, effectiveScale).dp
    } else {
        baseButtonSizeDp.dp
    }
    val iconSize = if (applySelectorScale) {
        scaledSelectorIconSizeDp(24f, effectiveScale).dp
    } else {
        24.dp
    }
    val labelStyle = if (applySelectorScale) {
        MaterialTheme.typography.labelMedium.scaledForWeightValue(weightTextScale, fontScale)
    } else {
        MaterialTheme.typography.labelMedium
    }
    val values = remember(range.start, range.endInclusive, step) {
        if (range.start.isFinite() && range.endInclusive.isFinite() && step.isFinite() &&
            step > 0f && ((range.endInclusive - range.start) / step).isFinite()
        ) compactNumberPickerValues(range, step) else emptyList()
    }
    if (values.isEmpty()) {
        // Do not leave a stale or default native value visible for an invalid grid.
        Text(text = "—", modifier = modifier)
        return
    }

    // Find current index - use minByOrNull to find CLOSEST value regardless of precision
    // This handles unit conversions (e.g., 20kg -> 44.0924 lbs) where exact matching fails
    val currentIndex = remember(value, values) {
        if (values.isEmpty()) {
            0
        } else {
            values.indices.minByOrNull { kotlin.math.abs(values[it] - value) } ?: 0
        }
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (label.isNotEmpty()) {
            if (exerciseLayout != null) {
                // Correction C: only this heading may shrink (never below its unscaled size).
                ExerciseHeadingText(
                    text = label,
                    style = labelStyle,
                    unscaledFontSize = MaterialTheme.typography.labelMedium.fontSize,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            } else {
                Text(
                    text = label,
                    style = labelStyle,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        }

        if (exerciseLayout == null) {
            // Preserve the original weighted Row for callers that did not opt in.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        val newIndex = (currentIndex - 1).coerceIn(values.indices)
                        onValueChange(values[newIndex])
                    },
                    enabled = currentIndex > 0,
                    modifier = Modifier.size(buttonSize),
                ) {
                    Icon(
                        imageVector = Icons.Default.Remove,
                        contentDescription = "Decrease $label",
                        modifier = Modifier.size(iconSize),
                        tint = if (currentIndex > 0) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                    )
                }
                val textColor = MaterialTheme.colorScheme.onSurface
                AndroidView(
                    factory = { context ->
                        NumberPicker(context).apply {
                            applyCompactNumberPickerState(
                                NumberPickerCompactWheel(this), values, step, suffix, currentIndex, onValueChange,
                            )
                            applyNumberPickerTextColor(textColor)
                            if (applySelectorScale && selectorTextSizePx != null) {
                                applyNumberPickerTextSize(selectorTextSizePx)
                            }
                        }
                    },
                    update = { picker ->
                        applyCompactNumberPickerState(
                            NumberPickerCompactWheel(picker), values, step, suffix, currentIndex, onValueChange,
                        )
                        picker.applyNumberPickerTextColor(textColor)
                        if (applySelectorScale && selectorTextSizePx != null) {
                            picker.applyNumberPickerTextSize(selectorTextSizePx)
                        }
                    },
                    modifier = Modifier.weight(1f).height(wheelHeight),
                )
                IconButton(
                    onClick = {
                        val newIndex = (currentIndex + 1).coerceIn(values.indices)
                        onValueChange(values[newIndex])
                    },
                    enabled = currentIndex < values.size - 1,
                    modifier = Modifier.size(buttonSize),
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Increase $label",
                        modifier = Modifier.size(iconSize),
                        tint = if (currentIndex < values.size - 1) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                    )
                }
            }
        } else {
        val detached = exerciseLayout?.detachActions == true
        val splitUnit = exerciseLayout?.splitUnit == true && suffix.isNotEmpty()
        val wheelSuffix = if (splitUnit) "" else suffix
        val actionField = exerciseLayout?.fieldName ?: label
        // Keep all children at the same composition positions during reflow so the
        // AndroidView and its native wheel/focus are not recreated.
        Layout(
            modifier = Modifier.fillMaxWidth(),
            content = {
            // Decrease button
            IconButton(
                onClick = {
                    val newIndex = (currentIndex - 1).coerceIn(values.indices)
                    onValueChange(values[newIndex])
                },
                enabled = currentIndex > 0,
                modifier = Modifier.size(buttonSize),
            ) {
                Icon(
                    imageVector = Icons.Default.Remove,
                    contentDescription = "Decrease $actionField",
                    modifier = Modifier.size(iconSize),
                    tint = if (currentIndex > 0) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    },
                )
            }

            // Get the theme-aware text color
            val textColor = MaterialTheme.colorScheme.onSurface

            // Native Android NumberPicker wrapped in AndroidView
            AndroidView(
                factory = { context ->
                    NumberPicker(context).apply {
                        if (applySelectorScale && selectorTextSizePx != null) {
                            applyNumberPickerTextSize(selectorTextSizePx)
                        }
                        applyCompactNumberPickerState(
                            picker = NumberPickerCompactWheel(this),
                            values = values,
                            step = step,
                            suffix = wheelSuffix,
                            selectedIndex = currentIndex,
                            onValueChange = onValueChange,
                        )

                        // Set text color for all Android versions
                        applyNumberPickerTextColor(textColor)
                    }
                },
                update = { picker ->
                    // Unit, increment, and suffix changes reuse this view. Refresh labels,
                    // range, and the listener here; factory alone keeps the first unit's wheel.
                    applyCompactNumberPickerState(
                        picker = NumberPickerCompactWheel(picker),
                        values = values,
                        step = step,
                        suffix = wheelSuffix,
                        selectedIndex = currentIndex,
                        onValueChange = onValueChange,
                    )

                    // Keep the native accessibility actions and virtual wheel nodes.
                    // The split-unit label is visual only; expose its unit on the view.
                    picker.contentDescription = listOfNotNull(
                        exerciseLayout.fieldName.takeIf { it.isNotEmpty() },
                        values.getOrNull(currentIndex)?.let { formatCompactNumberPickerValue(it, step) },
                        suffix.takeIf { it.isNotEmpty() },
                    ).joinToString(" ")
                    // Update text color on every recomposition
                    picker.applyNumberPickerTextColor(textColor)
                    if (applySelectorScale && selectorTextSizePx != null) {
                        picker.applyNumberPickerTextSize(selectorTextSizePx)
                    }
                },
                modifier = Modifier.height(wheelHeight),
            )

            // Increase button
            IconButton(
                onClick = {
                    val newIndex = (currentIndex + 1).coerceIn(values.indices)
                    onValueChange(values[newIndex])
                },
                enabled = currentIndex < values.size - 1,
                modifier = Modifier.size(buttonSize),
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Increase $actionField",
                    modifier = Modifier.size(iconSize),
                    tint = if (currentIndex < values.size - 1) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    },
                )
            }
            Text(
                text = if (splitUnit) suffix else "",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = ((if (compactWheel) 18f else 20f) *
                        if (applySelectorScale) weightTextMultiplier(weightTextScale.preferenceFactor, fontScale) else 1f).sp,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clearAndSetSemantics {},
            )
            },
        ) { measurables, constraints ->
            val width = if (constraints.hasBoundedWidth) constraints.maxWidth else 320.dp.roundToPx()
            val loose = Constraints(maxWidth = width)
            val decrease = measurables[0].measure(loose)
            val increase = measurables[2].measure(loose)
            val wheelWidth = if (detached) width else (width - decrease.width - increase.width).coerceAtLeast(0)
            val wheel = measurables[1].measure(Constraints.fixedWidth(wheelWidth))
            val unit = measurables[3].measure(loose)
            val unitHeight = if (splitUnit) unit.height else 0
            // Vertical spacing between the wheel block and wrapped/detached actions.
            val verticalGap = 8.dp.roundToPx()
            // Detached targets wrap only when the bare targets exceed the width. Before
            // wrapping, the horizontal gap closes from 8dp toward 0; targets never shrink.
            val actionsWrap = detached && decrease.width + increase.width > width
            val closeGap = if (actionsWrap) verticalGap
                else (width - decrease.width - increase.width).coerceIn(0, verticalGap)
            val actionsHeight = if (actionsWrap) decrease.height + verticalGap + increase.height else maxOf(decrease.height, increase.height)
            val wheelBlockHeight = wheel.height + unitHeight
            val height = if (detached) {
                wheelBlockHeight + verticalGap + actionsHeight
            } else {
                maxOf(wheelBlockHeight, actionsHeight)
            }
            layout(width, constraints.constrainHeight(height)) {
                if (detached) {
                    wheel.placeRelative(0, 0)
                    if (splitUnit) unit.placeRelative((width - unit.width) / 2, wheel.height)
                    val actionTop = wheelBlockHeight + verticalGap
                    if (actionsWrap) {
                        decrease.placeRelative((width - decrease.width) / 2, actionTop)
                        increase.placeRelative((width - increase.width) / 2, actionTop + decrease.height + verticalGap)
                    } else {
                        val start = (width - decrease.width - closeGap - increase.width) / 2
                        decrease.placeRelative(start, actionTop)
                        increase.placeRelative(start + decrease.width + closeGap, actionTop)
                    }
                } else {
                    decrease.placeRelative(0, (height - decrease.height) / 2)
                    wheel.placeRelative(decrease.width, (height - wheelBlockHeight) / 2)
                    if (splitUnit) unit.placeRelative(decrease.width + (wheelWidth - unit.width) / 2, (height - wheelBlockHeight) / 2 + wheel.height)
                    increase.placeRelative(width - increase.width, (height - increase.height) / 2)
                }
            }
        }
        }
    }
}

/**
 * Int overload for backward compatibility
 */
@Composable
actual fun CompactNumberPicker(
    value: Int,
    onValueChange: (Int) -> Unit,
    range: IntRange,
    modifier: Modifier,
    label: String,
    suffix: String,
    applySelectorScale: Boolean,
    exerciseLayout: ExercisePickerLayout?,
) {
    CompactNumberPicker(
        value = value.toFloat(),
        onValueChange = { onValueChange(it.roundToInt()) },
        range = range.first.toFloat()..range.last.toFloat(),
        modifier = modifier,
        label = label,
        suffix = suffix,
        step = 1.0f,
        compactWheel = false,
        applySelectorScale = applySelectorScale,
        exerciseLayout = exerciseLayout,
    )
}

/**
 * Applies [textSizePx] to the wheel when [CompactNumberPicker] has `applySelectorScale = true`.
 * API 29+ uses [NumberPicker.setTextSize]; API 26–28 updates TextView children and wheel paint.
 */
internal fun NumberPicker.applyNumberPickerTextSize(textSizePx: Float) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        if (abs(textSize - textSizePx) > 0.5f) {
            textSize = textSizePx
        }
    } else {
        post {
            try {
                applyLegacyNumberPickerTextSize(textSizePx)
            } catch (_: Exception) {
                // Keep the existing fallback to the platform's default style.
            }
        }
    }
}

/** Returns false when the actual legacy wheel paint cannot be confirmed. */
private fun NumberPicker.applyLegacyNumberPickerTextSize(textSizePx: Float): Boolean {
    var childStyled = false
    for (i in 0 until childCount) {
        val child = getChildAt(i)
        if (child is android.widget.TextView) {
            child.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSizePx)
            if (child is EditText && abs(child.textSize - textSizePx) <= 0.5f) childStyled = true
        }
    }
    val paintStyled = try {
        val field = NumberPicker::class.java.getDeclaredField("mSelectorWheelPaint")
        field.isAccessible = true
        val paint = field.get(this) as? android.graphics.Paint
        paint?.textSize = textSizePx
        paint != null && abs(paint.textSize - textSizePx) <= 0.5f
    } catch (_: Exception) {
        false
    }
    val sizeStyled = try {
        val field = NumberPicker::class.java.getDeclaredField("mTextSize")
        field.isAccessible = true
        field.setInt(this, textSizePx.roundToInt())
        field.getInt(this) == textSizePx.roundToInt()
    } catch (_: Exception) {
        false
    }
    invalidate()
    return childStyled && paintStyled && sizeStyled
}

/**
 * Paints the wheel with [textColor] whenever the view is created or recomposed.
 *
 * API 29+ uses [NumberPicker.setTextColor]. API 26–28 still need a posted child walk
 * plus the selector-wheel paint, because [NumberPicker.setTextColor] is not available.
 * Text color and background are applied only to [android.widget.TextView] children,
 * which includes the wheel's [android.widget.EditText]. Both the AndroidView factory
 * and update blocks share this path.
 */
private fun NumberPicker.applyNumberPickerTextColor(textColor: Color) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        setTextColor(textColor.toArgb())
    } else {
        // API 28 and below: style text children and the selector paint.
        post {
            try {
                val count = childCount
                for (i in 0 until count) {
                    val child = getChildAt(i)
                    when (child) {
                        is android.widget.TextView -> {
                            child.setTextColor(textColor.toArgb())
                            child.setBackgroundColor(
                                android.graphics.Color.TRANSPARENT,
                            )
                        }
                    }
                }

                // Try to access and modify the Paint object
                try {
                    val paintField = NumberPicker::class.java.getDeclaredField(
                        "mSelectorWheelPaint",
                    )
                    paintField.isAccessible = true
                    val paint = paintField.get(this) as? android.graphics.Paint
                    paint?.color = textColor.toArgb()
                } catch (_: Exception) {
                    // Paint field not found - expected on some Android versions
                }
            } catch (_: Exception) {
                // Reflection failed - fall back to default styling
            }
        }
    }
}

/**
 * Android [NumberPicker] surface used by [applyCompactNumberPickerState].
 * Tests supply a strict stand-in that enforces the same length and index rules.
 */
internal interface CompactWheelPicker {
    var displayedValues: Array<String>?
    var minValue: Int
    var maxValue: Int
    var value: Int
    var wrapSelectorWheel: Boolean
    fun setOnIndexSelected(listener: (Int) -> Unit)
}

/**
 * Installs labels, range, selection, and the value listener on an existing wheel.
 *
 * NumberPicker indexes the installed label array while applying a new max, and the
 * selected index has to stay inside that max. A longer list (finer step, or a unit
 * change) therefore clears the old labels before the range grows, installs the new
 * labels, then moves the selection. The listener is replaced on every call so a
 * user scroll reads the current value list.
 *
 * When the labels and range are already current, only the listener and selected
 * index are updated.
 *
 * Wrapping is switched off after the range is applied. On API 26-28, NumberPicker's
 * setMinValue/setMaxValue recompute wrapSelectorWheel from the range size and discard an
 * earlier setWrapSelectorWheel(false), so the weight wheel would otherwise wrap from its
 * minimum straight to its maximum.
 */
internal fun applyCompactNumberPickerState(
    picker: CompactWheelPicker,
    values: List<Float>,
    step: Float,
    suffix: String,
    selectedIndex: Int,
    onValueChange: (Float) -> Unit,
) {
    if (values.isEmpty()) return

    val displayValues = compactNumberPickerLabels(values, step, suffix)
    val newMax = values.lastIndex
    val safeIndex = selectedIndex.coerceIn(0, newMax)
    val installed = picker.displayedValues
    val rangeMatchesInstalled = installed != null &&
        installed.size == displayValues.size &&
        picker.minValue == 0 &&
        picker.maxValue == newMax
    if (installed != null && !rangeMatchesInstalled) {
        picker.displayedValues = null
    }
    if (picker.minValue != 0) {
        picker.minValue = 0
    }
    if (picker.maxValue != newMax) {
        picker.maxValue = newMax
    }
    if (picker.displayedValues?.contentEquals(displayValues) != true) {
        picker.displayedValues = displayValues
    }
    if (picker.wrapSelectorWheel) {
        picker.wrapSelectorWheel = false
    }
    picker.setOnIndexSelected { index ->
        values.getOrNull(index)?.let(onValueChange)
    }
    if (picker.value != safeIndex) {
        picker.value = safeIndex
    }
}

private fun compactNumberPickerLabels(
    values: List<Float>,
    step: Float,
    suffix: String,
): Array<String> = Array(values.size) { index ->
    val formatted = formatCompactNumberPickerValue(values[index], step)
    if (suffix.isNotEmpty()) "$formatted $suffix" else formatted
}

private class NumberPickerCompactWheel(
    private val picker: NumberPicker,
) : CompactWheelPicker {
    override var displayedValues: Array<String>?
        get() = picker.displayedValues
        set(value) {
            picker.displayedValues = value
        }

    override var minValue: Int
        get() = picker.minValue
        set(value) {
            picker.minValue = value
        }

    override var maxValue: Int
        get() = picker.maxValue
        set(value) {
            picker.maxValue = value
        }

    override var value: Int
        get() = picker.value
        set(value) {
            picker.value = value
        }

    override var wrapSelectorWheel: Boolean
        get() = picker.wrapSelectorWheel
        set(value) {
            picker.wrapSelectorWheel = value
        }

    override fun setOnIndexSelected(listener: (Int) -> Unit) {
        picker.setOnValueChangedListener { _, _, newIndex ->
            listener(newIndex)
        }
    }
}
