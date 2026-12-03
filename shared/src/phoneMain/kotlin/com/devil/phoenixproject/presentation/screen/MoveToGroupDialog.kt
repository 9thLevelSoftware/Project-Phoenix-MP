package com.devil.phoenixproject.presentation.screen

import androidx.compose.ui.graphics.vector.ImageVector
import com.devil.phoenixproject.presentation.components.PhoenixDialogButtonStyle
import com.devil.phoenixproject.presentation.components.PhoenixDialogButton
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.RoutineGroup
import com.devil.phoenixproject.presentation.components.ConfirmEditTextField
import com.devil.phoenixproject.presentation.components.PhoenixModalDialogFrame
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Dialog for moving routine(s) to a group.
 * Shows existing groups, a "New Group..." option, and "Remove from Group" option.
 * Follows the ProfilePickerDialog visual pattern.
 */
@Composable
fun MoveToGroupDialog(
    title: String,
    subtitle: String,
    groups: List<RoutineGroup>,
    currentGroupId: String?,
    onGroupSelected: (String) -> Unit,
    onRemoveFromGroup: () -> Unit,
    onCreateNewGroup: () -> Unit,
    onDismiss: () -> Unit,
) {
    PhoenixModalDialogFrame(
        title = title,
        subtitle = subtitle,
        onDismiss = onDismiss,
        actions = {
            PhoenixDialogButton(
                label = stringResource(Res.string.action_cancel),
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                style = PhoenixDialogButtonStyle.Secondary,
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Existing groups
            groups.forEach { group ->
                GroupChoiceRow(
                    label = group.name,
                    onClick = { onGroupSelected(group.id) },
                    current = group.id == currentGroupId,
                )
            }

            GroupChoiceRow(
                label = stringResource(Res.string.group_move_new_group),
                onClick = onCreateNewGroup,
                icon = Icons.Default.Add,
            )

            // Only when the routine is in a group
            if (currentGroupId != null) {
                GroupChoiceRow(
                    label = stringResource(Res.string.group_move_remove_from_group),
                    onClick = onRemoveFromGroup,
                    icon = Icons.Default.FolderOff,
                )
            }
        }
    }
}

/** One destination; the group the routine is already in is marked and cannot be chosen. */
@Composable
private fun GroupChoiceRow(label: String, onClick: () -> Unit, icon: ImageVector? = null, current: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val ink = if (current) colors.primary else colors.onSurface
    Surface(
        onClick = onClick,
        enabled = !current,
        shape = MaterialTheme.shapes.small,
        color = if (current) colors.primary.copy(alpha = 0.16f) else colors.surfaceContainerHighest,
        contentColor = ink,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp), tint = colors.onSurfaceVariant)
            }
            Text(text = label, style = MaterialTheme.typography.titleSmall, color = ink, modifier = Modifier.weight(1f))
            if (current) {
                Text(
                    text = stringResource(Res.string.external_status_current),
                    style = MaterialTheme.typography.bodySmall,
                    color = ink,
                )
            }
        }
    }
}

/**
 * Simple text input dialog for creating or renaming a group.
 */
@Composable
fun GroupNameDialog(
    title: String,
    initialName: String = "",
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }

    PhoenixModalDialogFrame(
        title = title,
        onDismiss = onDismiss,
        confirmLabel = stringResource(Res.string.action_save),
        onConfirm = { onConfirm(name.trim()) },
        dismissLabel = stringResource(Res.string.action_cancel),
        confirmEnabled = name.isNotBlank(),
    ) {
        ConfirmEditTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(Res.string.group_name_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
