package com.devil.phoenixproject.presentation.components.cycle

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.CycleDay
import com.devil.phoenixproject.domain.model.CycleProgress
import com.devil.phoenixproject.domain.model.MissingFiveThreeOneTrainingMax
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.TrainingCycle
import com.devil.phoenixproject.presentation.components.AnimatedActionButton
import com.devil.phoenixproject.presentation.components.DayStrip
import com.devil.phoenixproject.presentation.components.EmptyState
import com.devil.phoenixproject.presentation.components.IconAnimation
import com.devil.phoenixproject.presentation.components.PhoenixActionShape
import com.devil.phoenixproject.presentation.components.PhoenixButton
import com.devil.phoenixproject.presentation.components.PhoenixButtonStyle
import com.devil.phoenixproject.presentation.components.PhoenixFlatCard
import com.devil.phoenixproject.presentation.components.PhoenixModalDialogFrame
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixSectionTitle
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.presentation.util.ResponsiveDimensions
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import com.devil.phoenixproject.ui.theme.ExpressiveMotion
import com.devil.phoenixproject.ui.theme.labelSmallAllCaps
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.action_delete
import projectphoenix.shared.generated.resources.action_edit
import projectphoenix.shared.generated.resources.action_ok
import projectphoenix.shared.generated.resources.assign_routine
import projectphoenix.shared.generated.resources.cd_expand
import projectphoenix.shared.generated.resources.cd_completed
import projectphoenix.shared.generated.resources.detail_loading_ellipsis
import projectphoenix.shared.generated.resources.cycles_repeat_workout
import projectphoenix.shared.generated.resources.create_cycle
import projectphoenix.shared.generated.resources.cycle_training_max_missing_action
import projectphoenix.shared.generated.resources.cycle_training_max_missing_body
import projectphoenix.shared.generated.resources.cycle_training_max_missing_title
import projectphoenix.shared.generated.resources.cycles_activate
import projectphoenix.shared.generated.resources.cycles_active_badge
import projectphoenix.shared.generated.resources.cycles_all_cycles
import projectphoenix.shared.generated.resources.cycles_day_numbered
import projectphoenix.shared.generated.resources.cycles_day_of
import projectphoenix.shared.generated.resources.cycles_day_progress_suffix
import projectphoenix.shared.generated.resources.cycles_deactivate
import projectphoenix.shared.generated.resources.cycles_previewing
import projectphoenix.shared.generated.resources.cycles_rest_badge
import projectphoenix.shared.generated.resources.cycles_rest_day_message
import projectphoenix.shared.generated.resources.cycles_routine_data_missing
import projectphoenix.shared.generated.resources.cycles_up_next
import projectphoenix.shared.generated.resources.cycles_warnings_footer
import projectphoenix.shared.generated.resources.cycles_warnings_header
import projectphoenix.shared.generated.resources.day_count_one
import projectphoenix.shared.generated.resources.day_count_other
import projectphoenix.shared.generated.resources.edit_cycle
import projectphoenix.shared.generated.resources.empty_no_cycles_message
import projectphoenix.shared.generated.resources.empty_no_cycles_title
import projectphoenix.shared.generated.resources.exercises_not_found
import projectphoenix.shared.generated.resources.home_no_routine_assigned
import projectphoenix.shared.generated.resources.jump_to_day
import projectphoenix.shared.generated.resources.label_error
import projectphoenix.shared.generated.resources.skip_rest_day
import projectphoenix.shared.generated.resources.start_workout

/**
 * Stateless content of the Training Cycles screen: the active cycle with its actions, then every
 * cycle as an expandable row, then Create Cycle.
 */
@Composable
internal fun TrainingCyclesList(
    cycles: List<TrainingCycle>,
    activeCycleId: String?,
    activeCard: TrainingCycle?,
    cycleProgress: Map<String, CycleProgress>,
    routines: List<Routine>,
    missingTrainingMaxes: List<MissingFiveThreeOneTrainingMax>,
    selectedDayNumber: Int?,
    onSetTrainingMaxes: () -> Unit,
    onDaySelected: (Int) -> Unit,
    onStartWorkout: (routineId: String?, cycleId: String, dayNumber: Int) -> Unit,
    onAdvanceDay: () -> Unit,
    onJumpToDay: (Int) -> Unit,
    onActivate: (TrainingCycle) -> Unit,
    onDeactivate: () -> Unit,
    onEdit: (cycleId: String) -> Unit,
    onDelete: (TrainingCycle) -> Unit,
    onCreate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentMaxWidth = ResponsiveDimensions.contentMaxWidth()
    val widthModifier = if (contentMaxWidth != null) {
        Modifier.widthIn(max = contentMaxWidth).fillMaxWidth()
    } else {
        Modifier.fillMaxWidth()
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(
            start = PhoenixScreenDefaults.HorizontalPadding,
            end = PhoenixScreenDefaults.HorizontalPadding,
            top = 14.dp,
            bottom = 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
    ) {
        if (activeCard != null) {
            item {
                Column(
                    modifier = widthModifier.padding(bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (missingTrainingMaxes.isNotEmpty()) {
                        MissingTrainingMaxNotice(missingTrainingMaxes, onSetTrainingMaxes)
                    }
                    ActiveCycleSection(
                        cycle = activeCard,
                        progress = cycleProgress[activeCard.id],
                        routines = routines,
                        selectedDayNumber = selectedDayNumber,
                        onDaySelected = onDaySelected,
                        onStartWorkout = onStartWorkout,
                        onAdvanceDay = onAdvanceDay,
                        onJumpToDay = onJumpToDay,
                        onEditCycle = { onEdit(activeCard.id) },
                    )
                }
            }
        }

        item {
            PhoenixSectionTitle(stringResource(Res.string.cycles_all_cycles), modifier = widthModifier)
        }

        items(cycles, key = { it.id }) { cycle ->
            CycleListRow(
                cycle = cycle,
                progress = cycleProgress[cycle.id],
                routines = routines,
                isActive = cycle.id == activeCycleId,
                onActivate = { onActivate(cycle) },
                onDeactivate = onDeactivate,
                onEdit = { onEdit(cycle.id) },
                onDelete = { onDelete(cycle) },
                modifier = widthModifier,
            )
        }

        item {
            PhoenixButton(
                label = stringResource(Res.string.create_cycle),
                onClick = onCreate,
                modifier = widthModifier,
                icon = Icons.Default.Add,
                height = ActionHeight,
            )
        }
    }
}

private val ActionHeight = 60.dp
private val SelectionRingRoom = 4.dp

/** The screen before the first cycle exists. */
@Composable
internal fun TrainingCyclesEmpty(onCreate: () -> Unit) {
    EmptyState(
        icon = Icons.Default.Loop,
        title = stringResource(Res.string.empty_no_cycles_title),
        message = stringResource(Res.string.empty_no_cycles_message),
        actionText = stringResource(Res.string.create_cycle),
        onAction = onCreate,
        actionStyle = PhoenixButtonStyle.Secondary,
        actionIcon = Icons.Default.Add,
    )
}

/** Lists the exercises a new cycle could not find in the library. */
@Composable
internal fun CycleWarningsDialog(warnings: List<String>, onDismiss: () -> Unit) {
    PhoenixModalDialogFrame(
        title = stringResource(Res.string.exercises_not_found),
        onDismiss = onDismiss,
        confirmLabel = stringResource(Res.string.action_ok),
        onConfirm = onDismiss,
    ) {
        Text(stringResource(Res.string.cycles_warnings_header), style = MaterialTheme.typography.bodyMedium)
        Column {
            warnings.forEach { warning ->
                Text("• $warning", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
        }
        PhoenixMutedText(stringResource(Res.string.cycles_warnings_footer))
    }
}

/** Validation and cycle-creation failures. */
@Composable
internal fun CycleErrorDialog(message: String, onDismiss: () -> Unit) {
    PhoenixModalDialogFrame(
        title = stringResource(Res.string.label_error),
        onDismiss = onDismiss,
        confirmLabel = stringResource(Res.string.action_ok),
        onConfirm = onDismiss,
    ) {
        Text(message, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Mid-cycle training-max input (carryover R-24): lifts with no baseline for the cycle's profile. */
@Composable
private fun MissingTrainingMaxNotice(
    missing: List<MissingFiveThreeOneTrainingMax>,
    onSetTrainingMaxes: () -> Unit,
) {
    PhoenixRowSurface {
        Column(modifier = Modifier.padding(start = 12.dp, top = 12.dp, end = 8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = null,
                    tint = AccessibilityTheme.colors.statusYellow,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(Res.string.cycle_training_max_missing_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        stringResource(
                            Res.string.cycle_training_max_missing_body,
                            missing.joinToString(", ") { it.exerciseName },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(onClick = onSetTrainingMaxes, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(Res.string.cycle_training_max_missing_action))
            }
        }
    }
}

/** "Up Next" card for the active cycle, with the actions for the displayed day below it. */
@Composable
private fun ActiveCycleSection(
    cycle: TrainingCycle,
    progress: CycleProgress?,
    routines: List<Routine>,
    selectedDayNumber: Int?,
    onDaySelected: (Int) -> Unit,
    onStartWorkout: (routineId: String?, cycleId: String, dayNumber: Int) -> Unit,
    onAdvanceDay: () -> Unit,
    onJumpToDay: (Int) -> Unit,
    onEditCycle: () -> Unit,
) {
    val currentDay = progress?.currentDayNumber ?: 1
    // Use selected day for preview, or default to current day
    val displayedDayNumber = selectedDayNumber ?: currentDay
    val isViewingCurrentDay = displayedDayNumber == currentDay
    val isCompleted = progress != null && displayedDayNumber in progress.completedDays

    val displayedCycleDay = cycle.days.find { it.dayNumber == displayedDayNumber }
    val routine = displayedCycleDay?.routineId?.let { routineId ->
        routines.find { it.id == routineId }
    }
    val isRestDay = displayedCycleDay?.isRestDay == true
    val hasRoutine = displayedCycleDay?.routineId != null
    val isUnassignedWorkout = displayedCycleDay != null && !isRestDay && !hasRoutine

    PhoenixFlatCard(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            val accent = if (isViewingCurrentDay) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    if (isViewingCurrentDay) Icons.Default.PlayCircle else Icons.Default.CalendarToday,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp),
                )
                val state = stringResource(
                    when {
                        progress == null -> Res.string.detail_loading_ellipsis
                        !isViewingCurrentDay -> Res.string.cycles_previewing
                        isCompleted -> Res.string.cd_completed
                        else -> Res.string.cycles_up_next
                    },
                )
                val position = stringResource(Res.string.cycles_day_of, displayedDayNumber, cycle.days.size)
                Text(
                    "$state • $position".uppercase(),
                    style = labelSmallAllCaps,
                    color = accent,
                )
            }
            Text(
                displayedCycleDay?.name ?: stringResource(Res.string.cycles_day_numbered, displayedDayNumber),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )

            if (isRestDay) {
                DayNote(Icons.Default.SelfImprovement, stringResource(Res.string.cycles_rest_day_message))
            } else if (routine != null) {
                Text(routine.name, style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = routine.exercises.joinToString(", ") { it.exercise.name },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (isUnassignedWorkout) {
                DayNote(
                    Icons.Default.Warning,
                    stringResource(Res.string.home_no_routine_assigned),
                    iconTint = AccessibilityTheme.colors.statusYellow,
                )
            } else if (hasRoutine) {
                // Issue #620: routineId is set but the routine couldn't be loaded from the
                // StateFlow or the DB — data integrity problem. Never render a blank area.
                DayNote(
                    Icons.Default.Warning,
                    stringResource(Res.string.cycles_routine_data_missing),
                    iconTint = MaterialTheme.colorScheme.error,
                    textColor = MaterialTheme.colorScheme.error,
                )
            }
        }

        if (progress != null) {
            DayStrip(
                days = cycle.days,
                progress = progress,
                currentSelection = displayedDayNumber,
                onDaySelected = onDaySelected,
                // The card already insets the strip; this is only room for the selected chip's ring.
                contentPadding = PaddingValues(horizontal = SelectionRingRoom),
            )
        }
    }

    val ready = progress != null
    val edit: @Composable (Modifier) -> Unit = { m ->
        PhoenixButton(
            label = stringResource(Res.string.edit_cycle),
            onClick = onEditCycle,
            modifier = m,
            icon = Icons.Default.Edit,
            height = ActionHeight,
        )
    }
    val jump: @Composable (Modifier) -> Unit = { m ->
        PhoenixButton(
            label = stringResource(Res.string.jump_to_day, displayedDayNumber),
            onClick = { onJumpToDay(displayedDayNumber) },
            modifier = m,
            icon = Icons.Default.SkipNext,
            enabled = ready,
            height = ActionHeight,
        )
    }
    val start = { onStartWorkout(displayedCycleDay?.routineId, cycle.id, displayedDayNumber) }

    when {
        displayedCycleDay == null -> edit(Modifier.fillMaxWidth())

        isRestDay && isViewingCurrentDay -> ActionPair(edit) { m ->
            PhoenixButton(
                label = stringResource(Res.string.skip_rest_day),
                onClick = onAdvanceDay,
                modifier = m,
                icon = Icons.Default.SkipNext,
                enabled = ready,
                height = ActionHeight,
            )
        }

        isRestDay -> jump(Modifier.fillMaxWidth())

        hasRoutine && isViewingCurrentDay && isCompleted -> {
            PhoenixButton(
                label = stringResource(Res.string.cycles_repeat_workout),
                onClick = start,
                modifier = Modifier.fillMaxWidth(),
                style = PhoenixButtonStyle.Secondary,
                icon = Icons.Default.Loop,
                height = ActionHeight,
            )
            edit(Modifier.fillMaxWidth())
        }

        hasRoutine && isViewingCurrentDay -> {
            val startLabel = stringResource(Res.string.start_workout)
            AnimatedActionButton(
                label = startLabel,
                supportingText = routine?.name,
                icon = Icons.Default.PlayArrow,
                onClick = start,
                isPrimary = true,
                iconAnimation = IconAnimation.PULSE,
                enabled = ready,
                allowTwoLineLabel = true,
                modifier = Modifier.fillMaxWidth(),
            )
            edit(Modifier.fillMaxWidth())
        }

        hasRoutine -> ActionPair(jump) { m -> PairedStartButton(start, ready, m) }

        isViewingCurrentDay -> PhoenixButton(
            label = stringResource(Res.string.assign_routine),
            onClick = onEditCycle,
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Default.Edit,
            height = ActionHeight,
        )

        else -> jump(Modifier.fillMaxWidth())
    }
}

/** Primary action at the paired button's text size, so "Start Workout" keeps to one line. */
@Composable
private fun PairedStartButton(onClick: () -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = ActionHeight),
        enabled = enabled,
        shape = PhoenixActionShape,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            stringResource(Res.string.start_workout),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}

/** Two equal actions side by side; stacked where the labels would not fit. */
@Composable
private fun ActionPair(
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    if (isCompactAccessibilityLayout()) {
        Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
            first(Modifier.fillMaxWidth())
            second(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
        ) {
            first(Modifier.weight(1f).fillMaxHeight())
            second(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun DayNote(
    icon: ImageVector,
    text: String,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    textColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Row(
        modifier = Modifier.padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = textColor)
    }
}

/** One cycle in "All Cycles"; tap to show its days and actions. */
@Composable
private fun CycleListRow(
    cycle: TrainingCycle,
    progress: CycleProgress?,
    routines: List<Routine>,
    isActive: Boolean,
    onActivate: () -> Unit,
    onDeactivate: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    // training-cycles-14: gate expand animation on reduceMotion
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion

    Surface(
        onClick = { expanded = !expanded },
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(cycle.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    val dayCountLabel = if (cycle.days.size == 1) {
                        stringResource(Res.string.day_count_one)
                    } else {
                        stringResource(Res.string.day_count_other, cycle.days.size)
                    }
                    Text(
                        progress?.let {
                            stringResource(Res.string.cycles_day_progress_suffix, dayCountLabel, it.currentDayNumber)
                        } ?: dayCountLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (isActive) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                        contentColor = MaterialTheme.colorScheme.primary,
                        shape = CircleShape,
                    ) {
                        Text(
                            stringResource(Res.string.cycles_active_badge),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                            style = labelSmallAllCaps,
                        )
                    }
                }
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = stringResource(Res.string.cd_expand),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = if (reduceMotion) EnterTransition.None else fadeIn() + expandVertically(animationSpec = ExpressiveMotion.SpringDefaultIntSize),
                exit = if (reduceMotion) ExitTransition.None else fadeOut() + shrinkVertically(animationSpec = ExpressiveMotion.SpringDefaultIntSize),
            ) {
                Column(
                    modifier = Modifier.padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        cycle.days.forEach { day -> CycleDayLine(day, routines) }
                    }
                    CycleRowActions(isActive, onActivate, onDeactivate, onEdit, onDelete)
                }
            }
        }
    }
}

@Composable
private fun CycleDayLine(day: CycleDay, routines: List<Routine>) {
    val routine = day.routineId?.let { routineId -> routines.find { it.id == routineId } }
    val name = day.name ?: stringResource(Res.string.cycles_day_numbered, day.dayNumber)
    val detail = routine?.name ?: if (day.isRestDay) stringResource(Res.string.cycles_rest_badge) else null
    val style = MaterialTheme.typography.bodyMedium
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (isCompactAccessibilityLayout()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(name, style = style)
            detail?.let { Text(it, style = style, color = muted) }
        }
    } else {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(name, style = style, modifier = Modifier.weight(1f))
            detail?.let {
                Text(it, style = style, color = muted, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun CycleRowActions(
    isActive: Boolean,
    onActivate: () -> Unit,
    onDeactivate: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val toggleLabel = stringResource(if (isActive) Res.string.cycles_deactivate else Res.string.cycles_activate)
    val toggleIcon = if (isActive) Icons.Default.Cancel else Icons.Default.CheckCircle
    val toggle = if (isActive) onDeactivate else onActivate
    val editLabel = stringResource(Res.string.action_edit)
    val deleteLabel = stringResource(Res.string.action_delete)
    if (isCompactAccessibilityLayout()) {
        Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
            PhoenixButton(toggleLabel, toggle, Modifier.fillMaxWidth(), icon = toggleIcon)
            PhoenixButton(editLabel, onEdit, Modifier.fillMaxWidth(), icon = Icons.Default.Edit)
            PhoenixButton(
                deleteLabel,
                onDelete,
                Modifier.fillMaxWidth(),
                style = PhoenixButtonStyle.Destructive,
                icon = Icons.Default.Delete,
            )
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
        ) {
            val cell = Modifier.weight(1f).fillMaxHeight()
            ActionCell(toggleLabel, toggleIcon, toggle, cell)
            ActionCell(editLabel, Icons.Default.Edit, onEdit, cell)
            ActionCell(deleteLabel, Icons.Default.Delete, onDelete, cell, destructive = true)
        }
    }
}

/** Icon over label, so a third of the row still holds the longer translations. */
@Composable
private fun ActionCell(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = ActionHeight),
        color = colors.surfaceContainerHigh,
        contentColor = if (destructive) colors.error else colors.onSurface,
        shape = PhoenixActionShape,
        border = BorderStroke(1.dp, if (destructive) colors.error.copy(alpha = 0.65f) else colors.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
        }
    }
}
