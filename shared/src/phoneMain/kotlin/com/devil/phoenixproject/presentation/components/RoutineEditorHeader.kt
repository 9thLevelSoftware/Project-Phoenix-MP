package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.action_cancel
import projectphoenix.shared.generated.resources.action_save
import projectphoenix.shared.generated.resources.add_exercise
import projectphoenix.shared.generated.resources.cd_cancel_selection
import projectphoenix.shared.generated.resources.routine_editor_adjust_all_weights
import projectphoenix.shared.generated.resources.routine_editor_empty_prompt
import projectphoenix.shared.generated.resources.routine_editor_more_actions
import projectphoenix.shared.generated.resources.routine_name
import projectphoenix.shared.generated.resources.routines_selected_count

/** The routine name with Save and the routine-level overflow. Stacks on narrow phones and at large text. */
@Composable
internal fun RoutineEditorNameRow(
    name: String,
    onNameChange: (String) -> Unit,
    canSave: Boolean,
    onSave: () -> Unit,
    canAdjustWeights: Boolean,
    onAdjustAllWeights: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val field: @Composable (Modifier) -> Unit = { fieldModifier ->
        OutlinedTextField(
            value = name,
            onValueChange = onNameChange,
            modifier = fieldModifier.heightIn(min = 56.dp),
            placeholder = { Text(stringResource(Res.string.routine_name)) },
            textStyle = MaterialTheme.typography.titleMedium,
            singleLine = true,
            shape = PhoenixActionShape,
            colors = phoenixTextFieldColors(),
        )
    }
    val save: @Composable (Modifier) -> Unit = { saveModifier ->
        PhoenixButton(
            label = stringResource(Res.string.action_save),
            onClick = onSave,
            style = PhoenixButtonStyle.Primary,
            enabled = canSave,
            height = 56.dp,
            modifier = saveModifier,
        )
    }
    val padded = modifier
        .fillMaxWidth()
        .padding(horizontal = PhoenixScreenDefaults.HorizontalPadding, vertical = 10.dp)
    val compact = isCompactAccessibilityLayout()
    BoxWithConstraints(modifier = padded) {
        // Beside Save and the overflow the name has no room on a narrow phone.
        if (compact || maxWidth < 360.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                field(Modifier.fillMaxWidth())
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    save(Modifier.weight(1f))
                    RoutineEditorOverflow(canAdjustWeights, onAdjustAllWeights)
                }
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                field(Modifier.weight(1f))
                save(Modifier)
                RoutineEditorOverflow(canAdjustWeights, onAdjustAllWeights)
            }
        }
    }
}

@Composable
private fun RoutineEditorOverflow(canAdjustWeights: Boolean, onAdjustAllWeights: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { expanded = true },
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        ) {
            Icon(Icons.Default.MoreVert, contentDescription = stringResource(Res.string.routine_editor_more_actions))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.routine_editor_adjust_all_weights)) },
                onClick = {
                    expanded = false
                    onAdjustAllWeights()
                },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.TrendingUp, null) },
                enabled = canAdjustWeights,
            )
        }
    }
}

/** Takes the name row's place while exercises are being selected. */
@Composable
internal fun RoutineEditorSelectionHeader(count: Int, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val cancelDescription = stringResource(Res.string.cd_cancel_selection)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 76.dp)
            .padding(horizontal = PhoenixScreenDefaults.HorizontalPadding, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(Res.string.routines_selected_count, count),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = onCancel,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics { contentDescription = cancelDescription },
        ) {
            Text(stringResource(Res.string.action_cancel))
        }
    }
}

/** A 48 dp drag target; pass the reorder handle modifier. */
@Composable
internal fun EditorDragHandle(description: String, modifier: Modifier = Modifier) {
    Box(
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .then(modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Default.DragHandle,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
internal fun RoutineEditorEmptyPrompt(modifier: Modifier = Modifier) {
    PhoenixMutedText(
        stringResource(Res.string.routine_editor_empty_prompt),
        modifier = modifier.fillMaxWidth().padding(vertical = 24.dp),
        textAlign = TextAlign.Center,
    )
}

/** The Add Exercise block that ends the list; it is away while exercises are being selected. */
internal fun LazyListScope.routineEditorAddExercise(selecting: Boolean, onClick: () -> Unit) {
    if (selecting) return
    item(key = "add_exercise") {
        PhoenixButton(
            label = stringResource(Res.string.add_exercise),
            onClick = onClick,
            icon = Icons.Default.Add,
            height = 60.dp,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
