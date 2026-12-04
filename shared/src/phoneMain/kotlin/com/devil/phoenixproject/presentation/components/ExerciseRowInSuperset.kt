package com.devil.phoenixproject.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.ui.theme.ExpressiveMotion
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Simplified exercise row for display inside a superset container.
 * Shows exercise info with inherited rest time indicator.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExerciseRowInSuperset(
    exercise: RoutineExercise,
    supersetRestSeconds: Int,
    weightUnit: WeightUnit,
    kgToDisplay: (Float, WeightUnit) -> Float,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onSelectionToggle: () -> Unit,
    modifier: Modifier = Modifier,
    onRestClick: (() -> Unit)? = null,
    dragHandle: (@Composable () -> Unit)? = null,
) {
    // supersets-bulk-edit-14: gate selection animation on reduceMotion
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = editorRowColor(isSelectionMode && isSelected),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier
                .combinedClickable(
                    onClick = {
                        if (isSelectionMode) {
                            onSelectionToggle()
                        } else {
                            onClick()
                        }
                    },
                    onLongClick = {
                        if (!isSelectionMode) {
                            onLongPress()
                        } else {
                            onSelectionToggle()
                        }
                    },
                )
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Selection checkbox takes the drag handle's place
            AnimatedVisibility(
                visible = isSelectionMode,
                enter = if (reduceMotion) EnterTransition.None else scaleIn(animationSpec = ExpressiveMotion.SpringBouncy) + fadeIn(),
                exit = if (reduceMotion) ExitTransition.None else scaleOut(animationSpec = ExpressiveMotion.SpringSnappy) + fadeOut(),
            ) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onSelectionToggle() },
                    colors = CheckboxDefaults.colors(
                        checkedColor = MaterialTheme.colorScheme.primary,
                    ),
                )
            }
            if (!isSelectionMode) dragHandle?.invoke()

            Column(modifier = Modifier.weight(1f).padding(start = if (dragHandle == null && !isSelectionMode) 8.dp else 4.dp)) {
                EditorRowText(
                    name = exercise.exercise.name,
                    detail = routineExerciseDetailText(exercise, weightUnit, kgToDisplay),
                )

                // Inherited rest time indicator (tappable when onRestClick provided)
                Box(
                    modifier = if (onRestClick != null) {
                        Modifier
                            .heightIn(min = 48.dp)
                            .combinedClickable(onClick = { onRestClick() })
                    } else {
                        Modifier
                    },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        stringResource(Res.string.superset_rest_label, supersetRestSeconds),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (onRestClick != null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}
