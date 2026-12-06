package com.devil.phoenixproject.presentation.components.cycle

import androidx.compose.ui.text.style.TextOverflow
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.presentation.components.PhoenixSectionTitle
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixButton
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.presentation.components.PhoenixSheetHeader
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddDaySheet(
    routines: List<Routine>,
    recentRoutineIds: List<String>,
    onSelectRoutine: (Routine) -> Unit,
    onAddRestDay: () -> Unit,
    onDismiss: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    // When editing an existing workout day: opens the routine editor for its exercises.
    onEditExercises: (() -> Unit)? = null,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // The page colour, darker or lighter than every control so they stay visible in both themes.
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        AddDayContent(
            routines = routines,
            recentRoutineIds = recentRoutineIds,
            onSelectRoutine = onSelectRoutine,
            onAddRestDay = onAddRestDay,
            onDismiss = onDismiss,
            onEditExercises = onEditExercises,
        )
    }
}

@Composable
internal fun AddDayContent(
    routines: List<Routine>,
    recentRoutineIds: List<String>,
    onSelectRoutine: (Routine) -> Unit,
    onAddRestDay: () -> Unit,
    onDismiss: () -> Unit,
    onEditExercises: (() -> Unit)? = null,
) {
    val recentRoutines = recentRoutineIds.mapNotNull { id -> routines.find { it.id == id } }
    val otherRoutines = routines.filterNot { it.id in recentRoutineIds }
    val sides = PhoenixScreenDefaults.HorizontalPadding

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 24.dp),
    ) {
        PhoenixSheetHeader(
            title = stringResource(Res.string.add_day_title),
            onClose = onDismiss,
        )

        Column(
            modifier = Modifier.padding(horizontal = sides),
            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing),
        ) {
            val restDay: @Composable (Modifier) -> Unit = { buttonModifier ->
                PhoenixButton(
                    label = stringResource(Res.string.add_day_rest_day),
                    onClick = {
                        onAddRestDay()
                        onDismiss()
                    },
                    modifier = buttonModifier,
                    icon = Icons.Default.NightsStay,
                    height = 60.dp,
                )
            }
            // Edit the current day's routine exercises (only when editing an existing workout day)
            val editExercises: (@Composable (Modifier) -> Unit)? = onEditExercises?.let { edit ->
                { buttonModifier ->
                    PhoenixButton(
                        label = stringResource(Res.string.add_day_edit_exercises),
                        onClick = {
                            edit()
                            onDismiss()
                        },
                        modifier = buttonModifier,
                        icon = Icons.Default.Edit,
                        height = 60.dp,
                    )
                }
            }
            when {
                editExercises == null -> restDay(Modifier.fillMaxWidth())

                isCompactAccessibilityLayout() -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    restDay(Modifier.fillMaxWidth())
                    editExercises(Modifier.fillMaxWidth())
                }

                else -> Row(
                    modifier = Modifier.height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    restDay(Modifier.weight(1f).fillMaxHeight())
                    editExercises(Modifier.weight(1f).fillMaxHeight())
                }
            }

            Text(
                text = stringResource(Res.string.add_day_select_workout),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            // Routine list
            BoxWithConstraints {
                val maxSheetHeight = (maxHeight * 0.8f).coerceAtMost(600.dp).coerceAtLeast(160.dp)

                LazyColumn(
                    modifier = Modifier.heightIn(max = maxSheetHeight),
                    verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                ) {
                    // Recent routines section
                    if (recentRoutines.isNotEmpty()) {
                        item { PhoenixSectionTitle(stringResource(Res.string.add_day_recent_routines)) }
                        items(recentRoutines) { routine ->
                            RoutineListItem(
                                routine = routine,
                                onClick = {
                                    onSelectRoutine(routine)
                                    onDismiss()
                                },
                            )
                        }
                    }

                    // All routines section
                    if (otherRoutines.isNotEmpty()) {
                        item {
                            PhoenixSectionTitle(
                                stringResource(
                                    if (recentRoutines.isNotEmpty()) {
                                        Res.string.add_day_all_routines
                                    } else {
                                        Res.string.home_action_routines
                                    },
                                ),
                                modifier = Modifier.padding(top = if (recentRoutines.isNotEmpty()) 8.dp else 0.dp),
                            )
                        }
                        items(otherRoutines) { routine ->
                            RoutineListItem(
                                routine = routine,
                                onClick = {
                                    onSelectRoutine(routine)
                                    onDismiss()
                                },
                            )
                        }
                    }

                    // Empty state
                    if (routines.isEmpty()) {
                        item { PhoenixMutedText(stringResource(Res.string.add_day_empty_routines)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoutineListItem(routine: Routine, onClick: () -> Unit) {
    CycleSheetRow(onClick = onClick) {
        Text(
            text = routine.name,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        if (routine.exercises.isNotEmpty()) {
            val countText = if (routine.exercises.size == 1) {
                stringResource(Res.string.exercise_count_one)
            } else {
                stringResource(Res.string.exercise_count_other, routine.exercises.size)
            }
            Text(
                text = stringResource(
                    Res.string.add_day_routine_exercises,
                    countText,
                    routine.exercises.joinToString(", ") { it.exercise.name },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
