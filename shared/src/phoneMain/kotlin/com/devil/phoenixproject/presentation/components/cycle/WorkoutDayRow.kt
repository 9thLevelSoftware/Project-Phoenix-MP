package com.devil.phoenixproject.presentation.components.cycle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.CycleItem
import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.cd_edit
import projectphoenix.shared.generated.resources.cd_reorder
import projectphoenix.shared.generated.resources.exercise_count_one
import projectphoenix.shared.generated.resources.exercise_count_other
import projectphoenix.shared.generated.resources.workout_day_est_minutes
import projectphoenix.shared.generated.resources.workout_day_title

@Composable
fun WorkoutDayRow(workout: CycleItem.Workout, onTap: () -> Unit, dragModifier: Modifier = Modifier, modifier: Modifier = Modifier) {
    CycleDayRowFrame(
        onTap = onTap,
        dragModifier = dragModifier,
        modifier = modifier,
        trailing = {
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = stringResource(Res.string.cd_edit),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    ) {
        Text(
            text = stringResource(Res.string.workout_day_title, workout.dayNumber, workout.routineName),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (workout.exerciseNames.isNotEmpty()) {
            Text(
                text = workout.exerciseNames.joinToString(", "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val exerciseCountText = if (workout.exerciseCount == 1) {
            stringResource(Res.string.exercise_count_one)
        } else {
            stringResource(Res.string.exercise_count_other, workout.exerciseCount)
        }
        Text(
            text = workout.estimatedMinutes?.let {
                stringResource(Res.string.workout_day_est_minutes, exerciseCountText, it)
            } ?: exerciseCountText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Flat day row of a cycle: drag handle, the day's text, and a trailing mark. */
@Composable
internal fun CycleDayRowFrame(
    onTap: (() -> Unit)?,
    dragModifier: Modifier,
    modifier: Modifier,
    trailing: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    PhoenixRowSurface(modifier = modifier, onClick = onTap) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(start = 6.dp, top = 8.dp, end = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Drag handle (48dp touch target)
            Box(
                modifier = dragModifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.DragHandle,
                    contentDescription = stringResource(Res.string.cd_reorder),
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(modifier = Modifier.weight(1f), content = content)
            trailing()
        }
    }
}
