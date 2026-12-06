package com.devil.phoenixproject.presentation.components.exercisepicker

import androidx.compose.ui.draw.clip
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

private val REVEAL_WIDTH = 56.dp
private val THRESHOLD_RATIO = 0.4f // Drag 40% of reveal width to trigger

/**
 * Exercise row with swipe-to-reveal favorite button.
 *
 * Swipe RIGHT to reveal star button on the LEFT. Button stays revealed until:
 * - Tapped (toggles favorite)
 * - Swiped back left
 * - Another row is revealed (handled by parent via revealedExerciseId)
 */
@Composable
fun SwipeableExerciseRow(
    exercise: Exercise,
    thumbnailUrl: String?,
    isLoadingThumbnail: Boolean,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    onLongPressLabel: String? = null,
    onThumbnailClick: (() -> Unit)? = null,
    isRevealed: Boolean = false,
    onRevealChange: (Boolean) -> Unit = {},
    rowNameStyle: TextStyle = MaterialTheme.typography.titleMedium,
    customEquipmentOverlay: Map<String, String> = emptyMap(),
    modifier: Modifier = Modifier,
    onViewHistory: (() -> Unit)? = null,
) {
    val density = LocalDensity.current
    val revealWidthPx = with(density) { REVEAL_WIDTH.toPx() }
    val thresholdPx = revealWidthPx * THRESHOLD_RATIO
    val scope = rememberCoroutineScope()
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion

    // Single animatable for smooth drag + animate
    val offsetX = remember { Animatable(0f) }
    // Capture isRevealed without restarting pointerInput — avoids cancelling active gestures.
    val currentIsRevealed = rememberUpdatedState(isRevealed)

    // Animate to target when isRevealed changes externally
    LaunchedEffect(isRevealed, reduceMotion) {
        val target = if (isRevealed) revealWidthPx else 0f
        if (offsetX.value != target) {
            if (reduceMotion) {
                offsetX.snapTo(target)
            } else {
                offsetX.animateTo(target, tween(200))
            }
        }
    }

    val favoriteActionLabel = stringResource(
        if (exercise.isFavorite) Res.string.cd_remove_from_favorites else Res.string.cd_add_to_favorites,
    )
    val accessibilityActions = buildList {
        add(
            CustomAccessibilityAction(favoriteActionLabel) {
                onToggleFavorite()
                true
            },
        )
        if (onLongPress != null && onLongPressLabel != null) {
            add(
                CustomAccessibilityAction(onLongPressLabel) {
                    onLongPress()
                    true
                },
            )
        }
    }

    // The reveal button only exists while the row is moved, so it cannot peek past the corners.
    val showReveal by remember { derivedStateOf { offsetX.value > 0f } }

    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .semantics {
                customActions = accessibilityActions
            },
    ) {
        // Background with star button on LEFT side
        if (showReveal || isRevealed) Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(REVEAL_WIDTH)
                .fillMaxHeight()
                .background(
                    if (exercise.isFavorite) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            IconButton(
                onClick = {
                    onToggleFavorite()
                    onRevealChange(false)
                },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = if (exercise.isFavorite) {
                        Icons.Filled.Star
                    } else {
                        Icons.Outlined.Star
                    },
                    contentDescription = favoriteActionLabel,
                    tint = if (exercise.isFavorite) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    },
                    modifier = Modifier.size(28.dp),
                )
            }
        }

        // Foreground content (slides RIGHT to reveal button on left)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            scope.launch {
                                // Determine target based on current position
                                val shouldReveal = offsetX.value > thresholdPx
                                val target = if (shouldReveal) revealWidthPx else 0f
                                offsetX.animateTo(target, tween(150))
                                onRevealChange(shouldReveal)
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                val target = if (currentIsRevealed.value) revealWidthPx else 0f
                                offsetX.animateTo(target, tween(150))
                            }
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            scope.launch {
                                val newValue = (offsetX.value + dragAmount).coerceIn(
                                    0f,
                                    revealWidthPx,
                                )
                                offsetX.snapTo(newValue)
                            }
                        },
                    )
                },
        ) {
            ExerciseRowContent(
                exercise = exercise,
                thumbnailUrl = thumbnailUrl,
                isLoadingThumbnail = isLoadingThumbnail,
                rowNameStyle = rowNameStyle,
                onToggleFavorite = onToggleFavorite,
                onViewHistory = onViewHistory,
                onClick = {
                    if (offsetX.value > 0f) {
                        scope.launch {
                            offsetX.animateTo(0f, tween(150))
                            onRevealChange(false)
                        }
                    } else {
                        onSelect()
                    }
                },
                onLongPress = onLongPress,
                onLongPressLabel = onLongPressLabel,
                onThumbnailClick = onThumbnailClick,
                customEquipmentOverlay = customEquipmentOverlay,
            )
        }
    }
}
