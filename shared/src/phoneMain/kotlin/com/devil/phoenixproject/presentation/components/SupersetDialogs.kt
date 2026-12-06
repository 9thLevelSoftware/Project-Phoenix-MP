package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.ui.theme.SupersetTheme
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.action_cancel
import projectphoenix.shared.generated.resources.action_save
import projectphoenix.shared.generated.resources.choose_color
import projectphoenix.shared.generated.resources.label_name
import projectphoenix.shared.generated.resources.rename_superset
import projectphoenix.shared.generated.resources.routine_editor_color_option
import projectphoenix.shared.generated.resources.routine_editor_color_selected

@Composable
internal fun RenameSupersetDialog(
    name: String,
    onNameChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    PhoenixModalDialogFrame(
        title = stringResource(Res.string.rename_superset),
        onDismiss = onDismiss,
        confirmLabel = stringResource(Res.string.action_save),
        dismissLabel = stringResource(Res.string.action_cancel),
        onConfirm = onConfirm,
    ) {
        val label = stringResource(Res.string.label_name)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            val fill = MaterialTheme.colorScheme.surfaceContainerHighest
            OutlinedTextField(
                value = name,
                onValueChange = onNameChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.titleMedium,
                shape = PhoenixActionShape,
                colors = phoenixTextFieldColors().copy(focusedContainerColor = fill, unfocusedContainerColor = fill),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = label },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SupersetColorDialog(selectedIndex: Int, onSelect: (Int) -> Unit, onDismiss: () -> Unit) {
    PhoenixModalDialogFrame(
        title = stringResource(Res.string.choose_color),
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
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        ) {
            SupersetTheme.colors.forEachIndexed { index, color ->
                val selected = selectedIndex == index
                val description = if (selected) {
                    stringResource(Res.string.routine_editor_color_selected, index + 1)
                } else {
                    stringResource(Res.string.routine_editor_color_option, index + 1)
                }
                // The 56 dp box keeps room for the ring that stands off the selected swatch.
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .border(
                            width = 2.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                            shape = CircleShape,
                        )
                        .semantics {
                            role = Role.Button
                            contentDescription = description
                        }
                        .clickable { onSelect(index) }
                        .padding(5.dp)
                        .background(color, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = if (color.luminance() > 0.5f) Color.Black else Color.White,
                        )
                    }
                }
            }
        }
    }
}
