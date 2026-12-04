package com.devil.phoenixproject.presentation.components

import androidx.compose.ui.text.style.TextAlign
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Exercise Navigator component for routine navigation.
 * Shows progress dots and prev/next buttons to navigate between exercises.
 */
@Composable
fun ExerciseNavigator(
    currentIndex: Int,
    exerciseNames: List<String>,
    skippedIndices: Set<Int>,
    completedIndices: Set<Int>,
    onNavigateToExercise: (Int) -> Unit,
    canGoBack: Boolean,
    canSkipForward: Boolean,
    modifier: Modifier = Modifier,
) {
    if (exerciseNames.isEmpty()) return

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Previous button — 48dp touch target (lens-accessibility-2)
            NavigatorArrow(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                description = stringResource(Res.string.cd_previous_exercise),
                enabled = canGoBack,
                onClick = { onNavigateToExercise(currentIndex - 1) },
            )

            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Current exercise name
                Text(
                    text = exerciseNames.getOrNull(currentIndex)
                        ?: stringResource(Res.string.exercise_numbered, currentIndex + 1),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "${currentIndex + 1} / ${exerciseNames.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Skip/Next button — 48dp touch target (lens-accessibility-2)
            NavigatorArrow(
                icon = Icons.AutoMirrored.Filled.ArrowForward,
                description = stringResource(Res.string.cd_next_exercise),
                enabled = canSkipForward,
                onClick = { onNavigateToExercise(currentIndex + 1) },
            )
        }

        // Progress dots get the full width and wrap, so long routines stay tappable.
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            exerciseNames.forEachIndexed { index, _ ->
                ExerciseDot(
                    index = index,
                    isCurrent = index == currentIndex,
                    isCompleted = index in completedIndices,
                    isSkipped = index in skippedIndices,
                    onClick = { onNavigateToExercise(index) },
                )
            }
        }
    }
}

@Composable
private fun NavigatorArrow(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalIconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(48.dp),
        shape = PhoenixActionShape,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(22.dp))
    }
}

/**
 * Individual dot representing an exercise in the routine.
 */
@Composable
private fun ExerciseDot(index: Int, isCurrent: Boolean, isCompleted: Boolean, isSkipped: Boolean, onClick: () -> Unit) {
    val backgroundColor by animateColorAsState(
        targetValue = when {
            isCurrent -> MaterialTheme.colorScheme.primary
            isCompleted -> AccessibilityTheme.colors.success
            isSkipped -> AccessibilityTheme.colors.warning
            else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
        },
        label = "dotColor",
    )

    val width by animateDpAsState(
        targetValue = if (isCurrent) 18.dp else 10.dp,
        label = "dotSize",
    )

    val dotDescription = stringResource(
        when {
            isCurrent -> Res.string.exercise_dot_cd_current
            isCompleted -> Res.string.exercise_dot_cd_completed
            isSkipped -> Res.string.exercise_dot_cd_skipped
            else -> Res.string.exercise_numbered
        },
        index + 1,
    )

    // 48dp-tall touch cell; width follows visual dot size (workout-widgets-1, lens-accessibility-1)
    Box(
        modifier = Modifier
            .height(48.dp)
            .width(width.coerceAtLeast(12.dp))
            .clickable(onClick = onClick)
            .semantics {
                role = Role.Button
                contentDescription = dotDescription
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = width, height = 10.dp)
                .clip(CircleShape)
                .background(backgroundColor),
            contentAlignment = Alignment.Center,
        ) {
            if (isCompleted && !isCurrent) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = stringResource(Res.string.cd_completed),
                    tint = AccessibilityTheme.colors.onSuccess,
                    modifier = Modifier.size(8.dp),
                )
            }
        }
    }
}
