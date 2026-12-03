package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

private val ACTION_HEIGHT = 60.dp
private val ACTION_GAP = 8.dp

/** A label may share the row while its one-line width is at most this many columns (two lines, with slack). */
private const val MAX_LABEL_COLUMNS = 1.8f

enum class PhoenixDialogButtonStyle { Primary, Secondary, Destructive }

/** A solid action block of the realigned dialogs. */
@Composable
fun PhoenixDialogButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: PhoenixDialogButtonStyle = PhoenixDialogButtonStyle.Primary,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val container = when (style) {
        PhoenixDialogButtonStyle.Primary -> colors.primary
        PhoenixDialogButtonStyle.Secondary -> colors.surfaceContainerHighest
        PhoenixDialogButtonStyle.Destructive -> colors.error
    }
    val ink = when (style) {
        PhoenixDialogButtonStyle.Primary -> colors.onPrimary
        PhoenixDialogButtonStyle.Secondary -> colors.onSurface
        PhoenixDialogButtonStyle.Destructive -> colors.onError
    }
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = ACTION_HEIGHT),
        enabled = enabled,
        shape = PhoenixActionShape,
        // The grey blocks sit close to the dialog surface in the light theme.
        border = if (style == PhoenixDialogButtonStyle.Secondary || !enabled) {
            BorderStroke(1.dp, colors.outline.copy(alpha = 0.4f))
        } else {
            null
        },
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = ink,
            disabledContainerColor = colors.surfaceVariant.copy(alpha = 0.55f),
            disabledContentColor = colors.onSurfaceVariant.copy(alpha = 0.62f),
        ),
    ) {
        if (loading) {
            LoadingIndicator(LoadingIndicatorSize.Small)
        } else {
            // No line limit: stacked blocks must show long consent and recovery labels in full.
            Text(
                label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * The action blocks of a dialog. With a dismiss action the two share a line, one third to two
 * thirds. When a label does not fit its column in two lines, or [stacked] is set, they stack
 * with the dismiss action first.
 */
@Composable
fun PhoenixDialogActions(
    confirmLabel: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    dismissLabel: String? = null,
    onDismiss: () -> Unit = {},
    confirmEnabled: Boolean = true,
    dismissEnabled: Boolean = true,
    destructive: Boolean = false,
    loading: Boolean = false,
    stacked: Boolean = false,
) {
    Layout(
        modifier = modifier,
        content = {
            if (!dismissLabel.isNullOrBlank()) {
                PhoenixDialogButton(
                    label = dismissLabel,
                    onClick = onDismiss,
                    style = PhoenixDialogButtonStyle.Secondary,
                    enabled = dismissEnabled,
                )
            }
            PhoenixDialogButton(
                label = confirmLabel,
                onClick = onConfirm,
                style = if (destructive) PhoenixDialogButtonStyle.Destructive else PhoenixDialogButtonStyle.Primary,
                enabled = confirmEnabled,
                loading = loading,
            )
        },
        measurePolicy = DialogActionsPolicy(stacked),
    )
}

private class DialogActionsPolicy(private val forceStacked: Boolean) : MeasurePolicy {

    /** Column widths when the two actions share a line, or null when they stack. */
    private fun columns(actions: List<IntrinsicMeasurable>, width: Int, gap: Int): List<Int>? {
        if (forceStacked || actions.size != 2) return null
        val third = (width - gap) / 3
        val widths = listOf(third, width - gap - third)
        val fits = actions.zip(widths).all { (action, column) ->
            action.minIntrinsicWidth(Constraints.Infinity) <= column &&
                action.maxIntrinsicWidth(Constraints.Infinity) <= column * MAX_LABEL_COLUMNS
        }
        return widths.takeIf { fits }
    }

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val gap = ACTION_GAP.roundToPx()
        val width = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            measurables.maxOf { it.maxIntrinsicWidth(Constraints.Infinity) }
        }
        val columns = columns(measurables, width, gap)
        return if (columns != null) {
            val height = rowHeight(measurables, columns)
            val placeables = measurables.zip(columns).map { (action, column) ->
                action.measure(Constraints.fixed(column, height))
            }
            layout(width, height) {
                var x = 0
                placeables.forEach {
                    it.placeRelative(x, 0)
                    x += it.width + gap
                }
            }
        } else {
            val placeables = measurables.map {
                it.measure(Constraints(minWidth = width, maxWidth = width))
            }
            val height = placeables.sumOf { it.height } + gap * (placeables.size - 1)
            layout(width, height) {
                var y = 0
                placeables.forEach {
                    it.placeRelative(0, y)
                    y += it.height + gap
                }
            }
        }
    }

    private fun rowHeight(actions: List<IntrinsicMeasurable>, columns: List<Int>): Int =
        actions.zip(columns).maxOf { (action, column) -> action.minIntrinsicHeight(column) }

    private fun IntrinsicMeasureScope.height(actions: List<IntrinsicMeasurable>, width: Int): Int {
        val gap = ACTION_GAP.roundToPx()
        val columns = columns(actions, width, gap)
        return if (columns != null) {
            rowHeight(actions, columns)
        } else {
            actions.sumOf { it.minIntrinsicHeight(width) } + gap * (actions.size - 1)
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        height(measurables, width)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        height(measurables, width)

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.maxOf { it.minIntrinsicWidth(height) }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.sumOf { it.maxIntrinsicWidth(height) } + ACTION_GAP.roundToPx() * (measurables.size - 1)
}
