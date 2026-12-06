package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Dialog for selecting rest time from chip options.
 * Default options (superset): 0, 5, 10, 15, 20, 25, 30 seconds.
 * Override [options], [title], and [formatLabel] for different contexts (e.g. Just Lift).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RestTimePickerDialog(
    currentRestSeconds: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    options: List<Int> = listOf(0, 5, 10, 15, 20, 25, 30),
    title: String = stringResource(Res.string.rest_between_exercises),
    formatLabel: (Int) -> String = { "${it}s" },
) {
    PhoenixModalDialogFrame(
        title = title,
        onDismiss = onDismiss,
        actions = {
            PhoenixDialogButton(
                label = stringResource(Res.string.action_cancel),
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                style = PhoenixDialogButtonStyle.Secondary,
            )
        },
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { seconds ->
                DialogChoicePill(
                    label = formatLabel(seconds),
                    selected = seconds == currentRestSeconds,
                    onClick = { onSelect(seconds) },
                )
            }
        }
    }
}
