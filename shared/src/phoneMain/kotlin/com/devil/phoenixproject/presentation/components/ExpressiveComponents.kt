package com.devil.phoenixproject.presentation.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.presentation.util.rememberIsTvRemoteInputMode
import com.devil.phoenixproject.presentation.util.tvSliderKeys
import kotlin.math.roundToInt

/**
 * A Material 3 Expressive Card wrapper.
 * Features:
 * - 20dp rounded corners
 * - Spring animation on press
 * - Consistent elevation and border
 *
 * ## Card usage convention
 *
 * - **Interactive cards** (navigates, expands, selects): use [ExpressiveCard].
 *   Provides press-scale spring animation, consistent 2dp border, and 8dp elevation.
 * - **Static / informational cards** (no tap action): use plain `Card(
 *   colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
 *   shape = MaterialTheme.shapes.medium,
 * )`.
 */
@Composable
fun ExpressiveCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = MaterialTheme.shapes.medium,
    colors: CardColors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    ),
    elevation: CardElevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
    border: BorderStroke? = BorderStroke(2.dp, MaterialTheme.colorScheme.outlineVariant),
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    content: @Composable ColumnScope.() -> Unit,
) {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "cardScale",
    )

    Card(
        onClick = onClick,
        modifier = modifier.scale(scale),
        enabled = enabled,
        shape = shape,
        colors = colors,
        elevation = elevation,
        border = border,
        interactionSource = interactionSource,
        content = content,
    )
}

private const val MAX_TICKED_STEPS = 30

/**
 * A slider optimized for value selection.
 * Can be configured for centered values (progression/regression).
 */
@Composable
fun ExpressiveSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    enabled: Boolean = true,
    remoteStep: Float? = null,
    onValueChangeFinished: (() -> Unit)? = null,
    trackColor: Color = MaterialTheme.colorScheme.primary,
    thumbColor: Color = MaterialTheme.colorScheme.primary,
) {
    val isTvRemoteInputMode = rememberIsTvRemoteInputMode()
    // Tick marks run together into a stripe on finely stepped ranges.
    val showTicks = steps <= MAX_TICKED_STEPS

    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.tvSliderKeys(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            explicitStep = remoteStep,
            enabled = enabled,
            isTvRemoteInputMode = isTvRemoteInputMode,
            onValueChangeFinished = onValueChangeFinished,
        ),
        enabled = enabled,
        valueRange = valueRange,
        steps = steps,
        onValueChangeFinished = onValueChangeFinished,
        colors = SliderDefaults.colors(
            thumbColor = thumbColor,
            activeTrackColor = trackColor,
            inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
            activeTickColor = if (showTicks) MaterialTheme.colorScheme.surface else Color.Transparent,
            inactiveTickColor = if (showTicks) {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            } else {
                Color.Transparent
            },
        ),
    )
}

/**
 * A specialized slider for Progression/Regression (-10 to +10).
 * Changes color based on value (Red for negative, Green/Blue for positive).
 */
@Composable
fun ProgressionSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float> = -10f..10f,
    modifier: Modifier = Modifier,
) {
    // Snap to nearest integer to guard against float imprecision from the
    // Material3 Slider's pixel→value mapping (Issue #571 continued).
    val intVal = value.roundToInt()
    val isNegative = intVal < 0
    val isPositive = intVal > 0

    val activeColor = when {
        isNegative -> MaterialTheme.colorScheme.error
        isPositive -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${valueRange.start.toInt()}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = if (intVal > 0) "+$intVal" else "$intVal",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = activeColor,
            )
            Text(
                text = "+${valueRange.endInclusive.toInt()}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        ExpressiveSlider(
            value = value,
            onValueChange = { raw -> onValueChange(raw.roundToInt().toFloat()) },
            valueRange = valueRange,
            steps = (valueRange.endInclusive - valueRange.start).toInt() - 1,
            trackColor = activeColor,
            thumbColor = activeColor,
        )
    }
}
