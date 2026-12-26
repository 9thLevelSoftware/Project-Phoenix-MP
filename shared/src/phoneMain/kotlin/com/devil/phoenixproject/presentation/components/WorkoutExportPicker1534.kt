package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*

/** Retain the scope, not just its rows, for revalidation on confirmation. */
sealed interface WorkoutExportScope1534 {
    data class One(val key: WorkoutExportKey) : WorkoutExportScope1534
    data class Dates(val from: LocalDate, val through: LocalDate) : WorkoutExportScope1534
}

fun WorkoutExportScope1534.select(index: WorkoutExportIndex): WorkoutExportSelection = when (this) {
    is WorkoutExportScope1534.One -> index.selectOne(key)
    is WorkoutExportScope1534.Dates -> (index.selectDates(from, through) as? WorkoutExportDateResult.Selected)?.selection
        ?: WorkoutExportSelection(emptyList(), emptyList())
}

/** Callers own request identity and must revalidate before handoff. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutExportPicker1534(
    index: WorkoutExportIndex,
    formatLabel: String,
    busy: Boolean,
    changed: Boolean,
    loading: Boolean = false,
    onConfirm: (WorkoutExportScope1534, WorkoutExportSelection) -> Unit,
    onDismiss: () -> Unit,
) {
    var datesMode by remember(index.profileId) { mutableStateOf(false) }
    var selectedKey by remember(index.profileId) { mutableStateOf<WorkoutExportKey?>(null) }
    var from by remember(index.profileId) { mutableStateOf<LocalDate?>(null) }
    var through by remember(index.profileId) { mutableStateOf<LocalDate?>(null) }
    var pickingFrom by remember(index.profileId) { mutableStateOf<Boolean?>(null) }
    val dateResult = remember(index, datesMode, from, through) { if (datesMode) index.selectDates(from, through) else null }
    val scope = if (datesMode) {
        if (dateResult is WorkoutExportDateResult.Selected) WorkoutExportScope1534.Dates(from!!, through!!) else null
    } else selectedKey?.let(WorkoutExportScope1534::One)
    val preview = remember(index, scope) {
        if (scope is WorkoutExportScope1534.One) index.selectOne(scope.key)
        else (dateResult as? WorkoutExportDateResult.Selected)?.selection
    }
    val fallback = stringResource(Res.string.workout_export_1534_unknown)
    val message = when {
        // Index is not yet loaded (or failed to load): no history can be claimed.
        loading -> ""
        dateResult is WorkoutExportDateResult.MissingDates -> stringResource(Res.string.workout_export_1534_missing)
        dateResult is WorkoutExportDateResult.ReversedDates -> stringResource(Res.string.workout_export_1534_reversed)
        datesMode && preview?.groups?.isEmpty() == true -> stringResource(Res.string.workout_export_1534_empty)
        !datesMode && index.groups.isEmpty() -> stringResource(Res.string.workout_export_1534_no_history)
        !datesMode && preview?.groups.isNullOrEmpty() -> stringResource(Res.string.workout_export_1534_choose_one)
        preview != null -> stringResource(Res.string.workout_export_1534_count, preview.groups.size, preview.rows.size)
        else -> ""
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
          val statusHeightLimit = maxHeight / 3
          Column(Modifier.fillMaxSize()) {
            // Scroll controls as well as history at large font scales, never the action bar.
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                item {
                    Text(stringResource(Res.string.workout_export_1534_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    Text(formatLabel, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
                    Row(Modifier.fillMaxWidth().selectableGroup()) {
                        FilterChip(selected = !datesMode, onClick = { datesMode = false }, enabled = !busy,
                            label = { Text(stringResource(Res.string.workout_export_1534_one)) }, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        FilterChip(selected = datesMode, onClick = { datesMode = true }, enabled = !busy,
                            label = { Text(stringResource(Res.string.workout_export_1534_dates)) }, modifier = Modifier.weight(1f))
                    }
                    if (datesMode) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { pickingFrom = true }, enabled = !busy, modifier = Modifier.weight(1f)) {
                                Text(stringResource(Res.string.workout_export_1534_from_value, from?.toString() ?: stringResource(Res.string.workout_export_1534_not_set)))
                            }
                            OutlinedButton(onClick = { pickingFrom = false }, enabled = !busy, modifier = Modifier.weight(1f)) {
                                Text(stringResource(Res.string.workout_export_1534_through_value, through?.toString() ?: stringResource(Res.string.workout_export_1534_not_set)))
                            }
                        }
                    }
                }
                items(if (datesMode) preview?.groups.orEmpty() else index.groups, key = { it.key.toString() }) { group ->
                    val local = Instant.fromEpochMilliseconds(group.startTimestamp).toLocalDateTime(index.zone)
                    val name = group.rows.firstNotNullOfOrNull { it.routineName?.takeIf(String::isNotBlank) }
                        ?: group.rows.firstNotNullOfOrNull { it.exerciseName?.takeIf(String::isNotBlank) } ?: fallback
                    val context = stringResource(Res.string.workout_export_1534_context,
                        group.rows.mapNotNull { it.exerciseId ?: it.exerciseName }.distinct().size, group.rows.size)
                    Row(Modifier.fillMaxWidth().then(if (!datesMode) {
                        Modifier.selectable(selected = selectedKey == group.key, enabled = !busy, role = Role.RadioButton) { selectedKey = group.key }
                    } else Modifier.semantics(mergeDescendants = true) {}).padding(vertical = 12.dp)) {
                        if (!datesMode) RadioButton(selected = selectedKey == group.key, onClick = null, enabled = !busy)
                        Column {
                            Text("${local.date} ${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')} · $name")
                            Text(context, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            // Long translations and large type must not push Export or Cancel out of the sheet.
            Column(Modifier.heightIn(max = statusHeightLimit).verticalScroll(rememberScrollState())
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                if (changed) Text(stringResource(Res.string.workout_export_1534_changed))
                Text(message, style = MaterialTheme.typography.bodyMedium)
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text(stringResource(Res.string.action_cancel)) }
                Button(onClick = { if (!busy && scope != null && preview != null) onConfirm(scope, preview) },
                    enabled = !busy && preview?.rows?.isNotEmpty() == true, modifier = Modifier.weight(1f)) {
                    Text(stringResource(Res.string.workout_export_1534_export))
                }
            }
          }
        }
    }
    pickingFrom?.let { isFrom ->
        val dateState = rememberDatePickerState(initialSelectedDateMillis = (if (isFrom) from else through)?.toWorkoutExportPickerToken())
        DatePickerDialog(onDismissRequest = { pickingFrom = null }, confirmButton = {
            TextButton(enabled = dateState.selectedDateMillis != null, onClick = {
                dateState.selectedDateMillis?.let { token ->
                    if (isFrom) from = workoutExportPickerDate(token) else through = workoutExportPickerDate(token)
                }
                pickingFrom = null
            }) { Text(stringResource(Res.string.action_ok)) }
        }, dismissButton = {
            TextButton(onClick = { pickingFrom = null }) { Text(stringResource(Res.string.action_cancel)) }
        }) {
            DatePicker(state = dateState, title = {
                // Dialog corner clips the title's start edge without explicit inset (#1534 gate: rendered as "rom").
                Text(
                    stringResource(if (isFrom) Res.string.workout_export_1534_from else Res.string.workout_export_1534_through),
                    Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp),
                )
            })
        }
    }
}
