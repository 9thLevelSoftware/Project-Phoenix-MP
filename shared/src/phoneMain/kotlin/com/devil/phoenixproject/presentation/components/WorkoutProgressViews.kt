package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.usecase.WorkoutProgress
import com.devil.phoenixproject.domain.usecase.WorkoutProgressCalculator
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.progress_compact
import projectphoenix.shared.generated.resources.progress_full
import projectphoenix.shared.generated.resources.progress_hours
import projectphoenix.shared.generated.resources.progress_minutes
import projectphoenix.shared.generated.resources.progress_sets_left
import projectphoenix.shared.generated.resources.progress_sets_left_one
import projectphoenix.shared.generated.resources.progress_time_compact
import projectphoenix.shared.generated.resources.progress_time_full
import projectphoenix.shared.generated.resources.up_next_now
import projectphoenix.shared.generated.resources.up_next_open
import projectphoenix.shared.generated.resources.up_next_superset
import projectphoenix.shared.generated.resources.up_next_title

/** Progress through the loaded routine plus a remaining-time estimate (null until estimated). */
data class WorkoutProgressState(val progress: WorkoutProgress, val minutesLeft: Int?)

/**
 * Null without a loaded routine. The app estimates with RoutineTimeEstimator (history when there
 * is enough, configured rest and set times otherwise) on just the remaining work.
 */
@Composable
fun rememberWorkoutProgress(
    routine: Routine?,
    exerciseIndex: Int,
    setIndex: Int,
    completedExercises: Set<Int>,
    skippedExercises: Set<Int>,
    warmupSetIndex: Int = -1,
    /** Seconds for the remaining work, or null for no estimate. Supplied by the app wiring. */
    estimateSeconds: suspend (Routine) -> Int? = { null },
): WorkoutProgressState? {
    if (routine == null || routine.exercises.size < 1) return null
    val progress = remember(routine, exerciseIndex, setIndex, completedExercises, skippedExercises, warmupSetIndex) {
        WorkoutProgressCalculator.compute(routine, exerciseIndex, setIndex, completedExercises, skippedExercises, warmupSetIndex)
    }
    val minutesLeft by produceState<Int?>(null, progress) {
        value = runCatching { estimateSeconds(progress.remainingRoutine) }.getOrNull()
            ?.let { seconds -> ((seconds + progress.estimateCorrectionSeconds).coerceAtLeast(0) + 59) / 60 }
    }
    return WorkoutProgressState(progress, minutesLeft)
}

object WorkoutProgressText {
    /** "Ex 4/6 · 9 sets left · ~18 min": fits the HUD top bar. */
    @Composable
    fun compact(state: WorkoutProgressState): String {
        val p = state.progress
        val base = stringResource(Res.string.progress_compact, p.exerciseNumber, p.exerciseCount, setsLeft(p.setsLeft))
        val time = state.minutesLeft?.let { stringResource(Res.string.progress_time_compact, minutes(it)) }
        return listOfNotNull(base, time).joinToString(" · ")
    }

    /** "Exercise 4 of 6 · 9 sets left · about 18 min". */
    @Composable
    fun full(state: WorkoutProgressState): String {
        val p = state.progress
        val base = stringResource(Res.string.progress_full, p.exerciseNumber, p.exerciseCount, setsLeft(p.setsLeft))
        val time = state.minutesLeft?.let { stringResource(Res.string.progress_time_full, minutes(it)) }
        return listOfNotNull(base, time).joinToString(" · ")
    }

    @Composable
    fun setsLeft(n: Int): String =
        if (n == 1) stringResource(Res.string.progress_sets_left_one) else stringResource(Res.string.progress_sets_left, n)

    @Composable
    fun minutes(m: Int): String = when {
        m < 60 -> stringResource(Res.string.progress_minutes, m.coerceAtLeast(1))
        else -> stringResource(Res.string.progress_hours, m / 60, (m % 60).toString().padStart(2, '0'))
    }
}

/** Tappable one-line summary; opens [UpNextSheet]. */
@Composable
fun WorkoutProgressLine(
    state: WorkoutProgressState,
    compact: Boolean,
    weightUnit: WeightUnit,
    kgToDisplay: (Float, WeightUnit) -> Float,
    modifier: Modifier = Modifier,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val text = if (compact) WorkoutProgressText.compact(state) else WorkoutProgressText.full(state)
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = if (compact) 40.dp else 48.dp)
            .clickable(role = Role.Button, onClickLabel = stringResource(Res.string.up_next_open)) { open = true }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Icon(
            Icons.Default.ExpandLess,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
    }
    if (open) {
        UpNextSheet(state = state, weightUnit = weightUnit, kgToDisplay = kgToDisplay, onDismiss = { open = false })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpNextSheet(
    state: WorkoutProgressState,
    weightUnit: WeightUnit,
    kgToDisplay: (Float, WeightUnit) -> Float,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text(
                stringResource(Res.string.up_next_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                WorkoutProgressText.full(state),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            LazyColumn {
                itemsIndexed(state.progress.upcoming, key = { _, item -> item.routineIndex }) { position, item ->
                    if (position > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Row(
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .background(
                                    if (item.isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    CircleShape,
                                ),
                        )
                        Column(Modifier.weight(1f)) {
                            val name = item.exercise.exercise.displayName.takeIf { it.isNotBlank() } ?: item.exercise.exercise.name
                            Text(
                                name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (item.isCurrent) FontWeight.Bold else FontWeight.Medium,
                            )
                            val detail = listOfNotNull(
                                if (item.isCurrent) stringResource(Res.string.up_next_now) else null,
                                item.supersetName?.let { stringResource(Res.string.up_next_superset, it) },
                                routineExerciseDetailText(item.remaining, weightUnit, kgToDisplay),
                            ).joinToString(" · ")
                            Text(
                                detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            WorkoutProgressText.setsLeft(item.setsLeft),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (item.isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
