package com.devil.phoenixproject.presentation.components.cycle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.CycleItem
import com.devil.phoenixproject.presentation.components.PhoenixActionShape
import com.devil.phoenixproject.presentation.components.PhoenixButton
import com.devil.phoenixproject.presentation.components.PhoenixButtonStyle
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.phoenixTextFieldColors
import com.devil.phoenixproject.presentation.util.ResponsiveDimensions
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.action_preview
import projectphoenix.shared.generated.resources.add_rest
import projectphoenix.shared.generated.resources.add_workout
import projectphoenix.shared.generated.resources.cd_progression_settings
import projectphoenix.shared.generated.resources.cycle_editor_empty_subtitle
import projectphoenix.shared.generated.resources.cycle_editor_empty_title
import projectphoenix.shared.generated.resources.cycle_editor_length
import projectphoenix.shared.generated.resources.cycle_name
import projectphoenix.shared.generated.resources.day_count_one
import projectphoenix.shared.generated.resources.day_count_other
import projectphoenix.shared.generated.resources.label_description_optional
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * Stateless content of the cycle editor: name and description stay above the day list, which ends
 * with the two ways of adding a day.
 */
@Composable
internal fun CycleEditorContent(
    name: String,
    onNameChange: (String) -> Unit,
    description: String,
    onDescriptionChange: (String) -> Unit,
    canPreview: Boolean,
    onPreview: () -> Unit,
    onProgressionSettings: () -> Unit,
    items: List<CycleItem>,
    onDelete: (Int) -> Unit,
    onDuplicate: (Int) -> Unit,
    onTap: (Int) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
    onAddWorkout: () -> Unit,
    onAddRest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lazyListState = rememberLazyListState()
    // Only the days precede the add buttons, so list indices are day indices; the move
    // handler ignores anything past the last day.
    val reorderState = rememberReorderableLazyListState(lazyListState) { from, to ->
        onMove(from.index, to.index)
    }
    val contentMaxWidth = ResponsiveDimensions.contentMaxWidth()
    val widthModifier = if (contentMaxWidth != null) {
        Modifier.widthIn(max = contentMaxWidth).fillMaxWidth()
    } else {
        Modifier.fillMaxWidth()
    }
    val side = PhoenixScreenDefaults.HorizontalPadding

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(modifier = widthModifier.fillMaxHeight()) {
            Column(
                modifier = Modifier.padding(start = side, end = side, top = 14.dp),
                verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
            ) {
                NameAndPreview(name, onNameChange, canPreview, onPreview)
                OutlinedTextField(
                    value = description,
                    onValueChange = onDescriptionChange,
                    // A placeholder, as drawn: a floating label cuts a notch out of the filled field.
                    placeholder = { Text(stringResource(Res.string.label_description_optional)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = PhoenixActionShape,
                    colors = phoenixTextFieldColors(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val lengthCount = if (items.size == 1) {
                        stringResource(Res.string.day_count_one)
                    } else {
                        stringResource(Res.string.day_count_other, items.size)
                    }
                    Text(
                        text = stringResource(Res.string.cycle_editor_length, lengthCount),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onProgressionSettings) {
                        Icon(
                            Icons.Default.Settings,
                            contentDescription = stringResource(Res.string.cd_progression_settings),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = side, end = side, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
            ) {
                itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                    ReorderableItem(reorderState, key = item.id) { isDragging ->
                        SwipeableCycleItem(
                            item = item,
                            onDelete = { onDelete(index) },
                            onDuplicate = { onDuplicate(index) },
                            // Workout: change routine; Rest: convert to workout
                            onTap = { onTap(index) },
                            dragModifier = Modifier.draggableHandle(),
                            gesturesEnabled = !isDragging,
                        )
                    }
                }
                if (items.isEmpty()) {
                    item(key = "empty") {
                        Column {
                            PhoenixMutedText(stringResource(Res.string.cycle_editor_empty_title))
                            PhoenixMutedText(stringResource(Res.string.cycle_editor_empty_subtitle))
                        }
                    }
                }
                item(key = "add") { AddDayButtons(onAddWorkout, onAddRest) }
            }
        }
    }
}

/** The cycle name with Preview beside it, or below it where the name would be cramped. */
@Composable
private fun NameAndPreview(
    name: String,
    onNameChange: (String) -> Unit,
    canPreview: Boolean,
    onPreview: () -> Unit,
) {
    val compact = isCompactAccessibilityLayout()
    BoxWithConstraints {
        val stacked = compact || maxWidth < StackedNameBelow
        val field: @Composable (Modifier) -> Unit = { m ->
            OutlinedTextField(
                value = name,
                onValueChange = onNameChange,
                modifier = m,
                placeholder = { Text(stringResource(Res.string.cycle_name)) },
                textStyle = MaterialTheme.typography.titleMedium,
                singleLine = true,
                shape = PhoenixActionShape,
                colors = phoenixTextFieldColors(),
            )
        }
        val previewButton: @Composable (Modifier) -> Unit = { m ->
            PhoenixButton(
                label = stringResource(Res.string.action_preview),
                onClick = onPreview,
                modifier = m,
                style = PhoenixButtonStyle.Primary,
                enabled = canPreview,
                height = FieldHeight,
            )
        }
        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
                field(Modifier.fillMaxWidth())
                previewButton(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
            ) {
                field(Modifier.weight(1f))
                previewButton(Modifier)
            }
        }
    }
}

@Composable
private fun AddDayButtons(onAddWorkout: () -> Unit, onAddRest: () -> Unit) {
    val workout = stringResource(Res.string.add_workout)
    val rest = stringResource(Res.string.add_rest)
    if (isCompactAccessibilityLayout()) {
        Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
            PhoenixButton(workout, onAddWorkout, Modifier.fillMaxWidth(), height = AddHeight)
            PhoenixButton(rest, onAddRest, Modifier.fillMaxWidth(), height = AddHeight)
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
        ) {
            val half = Modifier.weight(1f).fillMaxHeight()
            PhoenixButton(workout, onAddWorkout, half, height = AddHeight)
            PhoenixButton(rest, onAddRest, half, height = AddHeight)
        }
    }
}

private val StackedNameBelow = 330.dp
private val FieldHeight = 56.dp
private val AddHeight = 60.dp
