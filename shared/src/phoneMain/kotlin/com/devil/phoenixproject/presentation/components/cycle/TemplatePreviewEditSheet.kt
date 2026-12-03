package com.devil.phoenixproject.presentation.components.cycle

import androidx.compose.ui.text.style.TextAlign
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixDialogActions
import com.devil.phoenixproject.presentation.components.PhoenixButton
import com.devil.phoenixproject.presentation.components.PhoenixActionShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.domain.model.CycleDayTemplate
import com.devil.phoenixproject.domain.model.CycleTemplate
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.TemplateExercise
import com.devil.phoenixproject.domain.model.defaultPercentOfOneRmForReps
import com.devil.phoenixproject.presentation.components.MiniExercisePickerDialog
import com.devil.phoenixproject.presentation.util.ResponsiveDimensions
import com.devil.phoenixproject.ui.theme.Spacing
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.action_back
import projectphoenix.shared.generated.resources.action_continue
import projectphoenix.shared.generated.resources.add_exercise
import projectphoenix.shared.generated.resources.insights_col_sets
import projectphoenix.shared.generated.resources.label_reps
import projectphoenix.shared.generated.resources.template_preview_cd_adjust_minus_one
import projectphoenix.shared.generated.resources.template_preview_cd_adjust_plus_one
import projectphoenix.shared.generated.resources.template_preview_cd_move_down
import projectphoenix.shared.generated.resources.template_preview_cd_move_up
import projectphoenix.shared.generated.resources.template_preview_cd_remove_exercise
import projectphoenix.shared.generated.resources.template_preview_day_rest
import projectphoenix.shared.generated.resources.template_preview_day_title
import projectphoenix.shared.generated.resources.template_preview_no_exercises
import projectphoenix.shared.generated.resources.template_preview_sets_reps
import projectphoenix.shared.generated.resources.template_preview_subtitle
import projectphoenix.shared.generated.resources.template_preview_timed_lower
import projectphoenix.shared.generated.resources.template_preview_weekly_scheme

/**
 * Editable preview of a cycle template shown between template selection and the
 * 1RM input step. Lets the user customize the prefilled structure — add, remove,
 * and reorder exercises, and adjust sets/reps — before the cycle is created.
 *
 * Percentage-based 5/3/1 main lifts are structural (sets/reps come from the active
 * week's percentage scheme) and can be removed but not rep-edited here.
 */
@Composable
fun TemplatePreviewEditSheet(
    template: CycleTemplate,
    exerciseRepository: ExerciseRepository,
    // Issue #1227: TOKEN -> LABEL custom-equipment overlay, passed in by TrainingCyclesScreen
    // (the sheet has no view model).
    customEquipmentOverlay: Map<String, String> = emptyMap(),
    onContinue: (CycleTemplate) -> Unit,
    onCancel: () -> Unit,
) {
    var editedDays by remember(template) { mutableStateOf(template.days) }
    // Day number currently choosing an exercise to add, or null
    var pickingForDay by remember { mutableStateOf<Int?>(null) }

    fun updateDay(dayNumber: Int, transform: (List<TemplateExercise>) -> List<TemplateExercise>) {
        editedDays = editedDays.map { day ->
            if (day.dayNumber == dayNumber && day.routine != null) {
                day.copy(routine = day.routine.copy(exercises = transform(day.routine.exercises)))
            } else {
                day
            }
        }
    }

    val contentMaxWidth = ResponsiveDimensions.contentMaxWidth()
    val widthModifier = if (contentMaxWidth != null) {
        Modifier.widthIn(max = contentMaxWidth).fillMaxWidth()
    } else {
        Modifier.fillMaxWidth()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = widthModifier.fillMaxHeight(),
                contentPadding = PaddingValues(
                    start = PhoenixScreenDefaults.HorizontalPadding,
                    end = PhoenixScreenDefaults.HorizontalPadding,
                    top = Spacing.medium,
                    bottom = Spacing.medium,
                ),
                verticalArrangement = Arrangement.spacedBy(Spacing.small),
            ) {
            item {
                Text(
                    text = template.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(4.dp))
                PhoenixMutedText(stringResource(Res.string.template_preview_subtitle))
                Spacer(Modifier.height(Spacing.small))
            }

            items(count = editedDays.size, key = { editedDays[it].dayNumber }) { index ->
                val day = editedDays[index]
                if (day.isRestDay) {
                    RestDayRow(day)
                } else {
                    TrainingDayCard(
                        day = day,
                        onMoveExercise = { exerciseIndex, delta ->
                            updateDay(day.dayNumber) { exercises ->
                                val target = exerciseIndex + delta
                                if (target !in exercises.indices) return@updateDay exercises
                                exercises.toMutableList().apply {
                                    val item = removeAt(exerciseIndex)
                                    add(target, item)
                                }
                            }
                        },
                        onRemoveExercise = { exerciseIndex ->
                            updateDay(day.dayNumber) { exercises ->
                                exercises.filterIndexed { i, _ -> i != exerciseIndex }
                            }
                        },
                        onAdjustSets = { exerciseIndex, delta ->
                            updateDay(day.dayNumber) { exercises ->
                                exercises.mapIndexed { i, ex ->
                                    if (i == exerciseIndex) {
                                        ex.copy(sets = (ex.sets + delta).coerceIn(1, 10))
                                    } else {
                                        ex
                                    }
                                }
                            }
                        },
                        onAdjustReps = { exerciseIndex, delta ->
                            updateDay(day.dayNumber) { exercises ->
                                exercises.mapIndexed { i, ex ->
                                    if (i == exerciseIndex && ex.reps != null) {
                                        val newReps = (ex.reps + delta).coerceIn(1, 50)
                                        // Keep the %-of-1RM prescription consistent with the
                                        // new rep range (5 reps → 75%, 10 → 65%, ...) so the
                                        // resolved load matches the displayed reps.
                                        ex.copy(
                                            reps = newReps,
                                            percentOfOneRm = defaultPercentOfOneRmForReps(newReps),
                                        )
                                    } else {
                                        ex
                                    }
                                }
                            }
                        },
                        onAddExercise = { pickingForDay = day.dayNumber },
                    )
                }
            }
        }
        }

        // Bottom action bar cleanly docked below the LazyColumn
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                PhoenixDialogActions(
                    confirmLabel = stringResource(Res.string.action_continue),
                    onConfirm = { onContinue(template.copy(days = editedDays)) },
                    modifier = widthModifier
                        .navigationBarsPadding()
                        .padding(horizontal = PhoenixScreenDefaults.HorizontalPadding, vertical = 12.dp),
                    dismissLabel = stringResource(Res.string.action_back),
                    onDismiss = onCancel,
                )
            }
        }
    }

    // Exercise picker for adding to a day
    pickingForDay?.let { dayNumber ->
        MiniExercisePickerDialog(
            exerciseRepository = exerciseRepository,
            customEquipmentOverlay = customEquipmentOverlay,
            onDismiss = { pickingForDay = null },
            onExerciseSelected = { exercise ->
                updateDay(dayNumber) { exercises ->
                    // Same-day duplicates would collide on ModeConfirmationScreen's
                    // name-keyed rows and configs — skip re-adding an existing exercise.
                    if (exercises.any { it.exerciseName == exercise.name }) {
                        exercises
                    } else {
                        exercises + TemplateExercise(
                            exerciseName = exercise.name,
                            sets = 3,
                            reps = 10,
                            // #635: Exercise.isBodyweight is now an explicit stored flag
                            // (catalog column + migration 39), not an equipment-string
                            // derivation, so it is safe to trust here. Bodyweight
                            // exercises get suggestedMode = null (TemplateConverter's
                            // bodyweight proxy); cable exercises get OldSchool with
                            // %-of-1RM scaling.
                            suggestedMode = if (exercise.isBodyweight) null else ProgramMode.OldSchool,
                            exerciseId = exercise.id,
                            percentOfOneRm = defaultPercentOfOneRmForReps(10),
                        )
                    }
                }
                pickingForDay = null
            },
        )
    }
}

@Composable
private fun RestDayRow(day: CycleDayTemplate) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.SelfImprovement,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                stringResource(Res.string.template_preview_day_rest, day.dayNumber),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun TrainingDayCard(
    day: CycleDayTemplate,
    onMoveExercise: (exerciseIndex: Int, delta: Int) -> Unit,
    onRemoveExercise: (exerciseIndex: Int) -> Unit,
    onAdjustSets: (exerciseIndex: Int, delta: Int) -> Unit,
    onAdjustReps: (exerciseIndex: Int, delta: Int) -> Unit,
    onAddExercise: () -> Unit,
) {
    val exercises = day.routine?.exercises ?: emptyList()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                stringResource(Res.string.template_preview_day_title, day.dayNumber, day.name),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(Spacing.small))

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                exercises.forEachIndexed { index, exercise ->
                    ExerciseEditRow(
                        exercise = exercise,
                        canMoveUp = index > 0,
                        canMoveDown = index < exercises.lastIndex,
                        onMoveUp = { onMoveExercise(index, -1) },
                        onMoveDown = { onMoveExercise(index, +1) },
                        onRemove = { onRemoveExercise(index) },
                        onAdjustSets = { delta -> onAdjustSets(index, delta) },
                        onAdjustReps = { delta -> onAdjustReps(index, delta) },
                    )
                }
            }

            if (exercises.isEmpty()) {
                PhoenixMutedText(stringResource(Res.string.template_preview_no_exercises))
            }

            Spacer(Modifier.height(12.dp))
            PhoenixButton(
                label = stringResource(Res.string.add_exercise),
                onClick = onAddExercise,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Default.Add,
            )
        }
    }
}

@Composable
private fun ExerciseEditRow(
    exercise: TemplateExercise,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
    onAdjustSets: (Int) -> Unit,
    onAdjustReps: (Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        exercise.exerciseName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (exercise.isPercentageBased) {
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = MaterialTheme.shapes.extraSmall,
                        ) {
                            Text(
                                "5/3/1",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
                Text(
                    if (exercise.isPercentageBased) {
                        stringResource(Res.string.template_preview_weekly_scheme)
                    } else {
                        stringResource(
                            Res.string.template_preview_sets_reps,
                            exercise.sets,
                            exercise.reps?.toString() ?: stringResource(Res.string.template_preview_timed_lower),
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = ReorderButtonSize) {
                Icon(
                    Icons.Default.KeyboardArrowUp,
                    contentDescription = stringResource(Res.string.template_preview_cd_move_up),
                )
            }
            IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = ReorderButtonSize) {
                Icon(
                    Icons.Default.KeyboardArrowDown,
                    contentDescription = stringResource(Res.string.template_preview_cd_move_down),
                )
            }
            IconButton(onClick = onRemove, modifier = ReorderButtonSize) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = stringResource(Res.string.template_preview_cd_remove_exercise),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }

        // Sets/reps steppers — not applicable to percentage-based lifts
        if (!exercise.isPercentageBased) {
            Spacer(Modifier.height(Spacing.small))
            val sets: @Composable (Modifier) -> Unit = { stepperModifier ->
                StepperControl(
                    label = stringResource(Res.string.insights_col_sets),
                    value = exercise.sets.toString(),
                    onDecrement = { onAdjustSets(-1) },
                    onIncrement = { onAdjustSets(+1) },
                    modifier = stepperModifier,
                )
            }
            val reps: (@Composable (Modifier) -> Unit)? = exercise.reps?.let { count ->
                { stepperModifier ->
                    StepperControl(
                        label = stringResource(Res.string.label_reps),
                        value = count.toString(),
                        onDecrement = { onAdjustReps(-1) },
                        onIncrement = { onAdjustReps(+1) },
                        modifier = stepperModifier,
                    )
                }
            }
            if (isCompactAccessibilityLayout()) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
                    sets(Modifier.fillMaxWidth())
                    reps?.invoke(Modifier.fillMaxWidth())
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
                    sets(Modifier.weight(1f))
                    // A timed exercise keeps the sets box at half width.
                    reps?.invoke(Modifier.weight(1f)) ?: Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun StepperControl(
    label: String,
    value: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = PhoenixActionShape,
    ) {
        Column(
            modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onDecrement,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        Icons.Default.Remove,
                        contentDescription = stringResource(Res.string.template_preview_cd_adjust_minus_one, label),
                        modifier = Modifier.size(20.dp),
                    )
                }
                Text(
                    value,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(min = 28.dp),
                )
                IconButton(
                    onClick = onIncrement,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = stringResource(Res.string.template_preview_cd_adjust_plus_one, label),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

private val ReorderButtonSize = Modifier.size(width = 40.dp, height = 48.dp)
