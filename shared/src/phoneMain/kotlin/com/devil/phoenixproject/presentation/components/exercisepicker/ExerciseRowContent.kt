package com.devil.phoenixproject.presentation.components.exercisepicker

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.Icons
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.LocalPlatformContext
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.presentation.components.compactEquipmentLabel
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/** Narrowest row that still has room for the name beside both the star and the history button. */
private val HISTORY_BUTTON_MIN_ROW_WIDTH = 320.dp

/**
 * Enhanced exercise row content with larger thumbnail, inline favorite indicator,
 * and compact layout.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExerciseRowContent(
    exercise: Exercise,
    thumbnailUrl: String?,
    isLoadingThumbnail: Boolean,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    onLongPressLabel: String? = null,
    onThumbnailClick: (() -> Unit)? = null,
    /** Row name typography. Defaults to titleMedium; the Tag exercise dialog passes titleSmall (#363). */
    rowNameStyle: TextStyle = MaterialTheme.typography.titleMedium,
    customEquipmentOverlay: Map<String, String> = emptyMap(),
    modifier: Modifier = Modifier,
    /** Shows a favorite star at the end of the row. */
    onToggleFavorite: (() -> Unit)? = null,
    /** Shows a history button at the end of the row. */
    onViewHistory: (() -> Unit)? = null,
) {
    // At large text the buttons would leave the name no room; swipe and long press still do both.
    val showActions = !isCompactAccessibilityLayout()
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .combinedClickable(
                onClick = onClick,
                onLongClickLabel = onLongPressLabel,
                onLongClick = onLongPress,
            ),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        BoxWithConstraints {
            // On narrow rows a second button would cut names off; holding the row still opens history.
            val showHistoryButton = maxWidth >= HISTORY_BUTTON_MIN_ROW_WIDTH
            Row(
                modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Thumbnail (64dp, with custom border indicator)
                ExerciseThumbnailEnhanced(
                    thumbnailUrl = thumbnailUrl,
                    exerciseName = exercise.name,
                    isLoading = isLoadingThumbnail,
                    isCustom = exercise.isCustom,
                    onClick = onThumbnailClick,
                )

                // Content
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    // Title with favorite indicator
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = exercise.name,
                            style = rowNameStyle,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (exercise.isFavorite && (onToggleFavorite == null || !showActions)) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .background(
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = CircleShape,
                                    ),
                            )
                        }
                    }

                    // Subtitle: Muscle • Equipment, with the times-performed badge beside it so the
                    // badge never narrows the name.
                    val subtitle = buildSubtitle(exercise, customEquipmentOverlay)
                    if (subtitle.isNotBlank() || exercise.timesPerformed > 0) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (subtitle.isNotBlank()) {
                                Text(
                                    text = subtitle,
                                    modifier = Modifier.weight(1f, fill = false),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (exercise.timesPerformed > 0) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(4.dp),
                                ) {
                                    Text(
                                        text = "${exercise.timesPerformed}x",
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                        }
                    }
                }

                if (showActions && (onToggleFavorite != null || onViewHistory != null)) {
                    Row {
                        if (onToggleFavorite != null) {
                            IconButton(onClick = onToggleFavorite, modifier = Modifier.size(width = 40.dp, height = 48.dp)) {
                                Icon(
                                    imageVector = if (exercise.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                    contentDescription = stringResource(
                                        if (exercise.isFavorite) {
                                            Res.string.cd_remove_from_favorites
                                        } else {
                                            Res.string.cd_add_to_favorites
                                        },
                                    ),
                                    tint = if (exercise.isFavorite) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        if (onViewHistory != null && showHistoryButton) {
                            IconButton(onClick = onViewHistory, modifier = Modifier.size(width = 40.dp, height = 48.dp)) {
                                Icon(
                                    Icons.Default.BarChart,
                                    contentDescription = stringResource(Res.string.cd_exercise_history_detail),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExerciseThumbnailEnhanced(
    thumbnailUrl: String?,
    exerciseName: String,
    isLoading: Boolean,
    isCustom: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val platformContext = LocalPlatformContext.current
    val borderModifier = if (isCustom) {
        Modifier.border(
            width = 2.dp,
            color = MaterialTheme.colorScheme.tertiary,
            shape = MaterialTheme.shapes.small,
        )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .size(64.dp)
            .then(borderModifier)
            .clip(MaterialTheme.shapes.small)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        when {
            isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
            }

            !thumbnailUrl.isNullOrBlank() -> {
                SubcomposeAsyncImage(
                    model = ImageRequest.Builder(platformContext)
                        .data(thumbnailUrl)
                        .crossfade(true)
                        .build(),
                    contentDescription = stringResource(Res.string.cd_thumbnail_for, exerciseName),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    loading = {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        )
                    },
                    error = {
                        ExerciseInitialEnhanced(exerciseName)
                    },
                    success = {
                        SubcomposeAsyncImageContent()
                    },
                )
            }

            else -> {
                ExerciseInitialEnhanced(exerciseName)
            }
        }
    }
}

@Composable
private fun ExerciseInitialEnhanced(exerciseName: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = exerciseName.firstOrNull()?.uppercase() ?: "?",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

private fun buildSubtitle(
    exercise: Exercise,
    customEquipmentOverlay: Map<String, String> = emptyMap(),
): String {
    val parts = mutableListOf<String>()

    if (exercise.muscleGroups.isNotBlank()) {
        val muscle = exercise.muscleGroups
            .split(",")
            .firstOrNull()
            ?.trim()
            ?.lowercase()
            ?.replaceFirstChar { it.uppercase() }
        if (muscle != null) {
            parts.add(muscle)
        }
    }

    if (exercise.equipment.isNotBlank() && exercise.equipment.lowercase() != "null") {
        val equipment = compactEquipmentLabel(exercise.equipment, customEquipmentOverlay)
        if (equipment.isNotBlank()) {
            parts.add(equipment)
        }
    }

    return parts.joinToString(" • ")
}
