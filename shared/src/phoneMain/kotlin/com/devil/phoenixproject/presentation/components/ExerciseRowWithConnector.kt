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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.ui.theme.ExpressiveMotion
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Exercise row for standalone exercises (not in supersets).
 * Exercises inside supersets use ExerciseRowInSuperset instead.
 *
 * This component provides:
 * - Drag handle for reordering
 * - Exercise card with name and set/rep/weight info
 * - Menu button for additional actions
 * - Selection mode support for multi-select operations
 *
 * @param exercise The routine exercise to display
 * @param elevation Shadow elevation for drag feedback
 * @param weightUnit User's preferred weight unit (KG or LB)
 * @param kgToDisplay Function to convert kg to display unit
 * @param onClick Called when the row is tapped
 * @param onMenuClick Called when the menu button is tapped
 * @param dragModifier Modifier for the drag handle (for drag-and-drop)
 * @param isSelectionMode Whether selection mode is active
 * @param isSelected Whether this exercise is currently selected
 * @param onLongPress Called when long-pressed (to enter selection mode)
 * @param onSelectionToggle Called to toggle selection state
 * @param modifier Optional modifier for the component
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExerciseRowWithConnector(
    exercise: RoutineExercise,
    elevation: Dp,
    weightUnit: WeightUnit,
    kgToDisplay: (Float, WeightUnit) -> Float,
    // Callbacks
    onClick: () -> Unit,
    onMenuClick: () -> Unit,
    dragModifier: Modifier,
    // Selection mode support
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onLongPress: () -> Unit = {},
    onSelectionToggle: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // supersets-bulk-edit-14: gate selection animation on reduceMotion
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(elevation, MaterialTheme.shapes.small),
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
                .heightIn(min = 64.dp)
                .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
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
            if (!isSelectionMode) {
                EditorDragHandle(stringResource(Res.string.cd_drag), dragModifier)
            }

            EditorRowText(
                name = exercise.exercise.name,
                detail = routineExerciseDetailText(exercise, weightUnit, kgToDisplay),
                modifier = Modifier.weight(1f).padding(start = 4.dp),
            )

            if (!isSelectionMode) {
                IconButton(onClick = onMenuClick) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = stringResource(Res.string.cd_menu),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Row fill in the editor; selected rows take a primary wash. */
@Composable
internal fun editorRowColor(selected: Boolean): Color {
    val colors = MaterialTheme.colorScheme
    return if (selected) colors.primary.copy(alpha = 0.22f).compositeOver(colors.surfaceContainer) else colors.surfaceContainer
}

@Composable
internal fun EditorRowText(name: String, detail: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(
            detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
