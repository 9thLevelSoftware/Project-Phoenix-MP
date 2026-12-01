package com.devil.phoenixproject.presentation.components

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devil.phoenixproject.data.repository.AutoStopUiState
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.WindowHeightSizeClass
import com.devil.phoenixproject.presentation.util.WindowWidthSizeClass
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

internal const val AUTO_STOP_OVERLAY_TAG = "auto-stop-overlay"

/**
 * Pop-over overlay that appears when auto-stop is active (handles are down).
 * Used in Just Lift and AMRAP modes to show countdown before workout stops.
 *
 * This overlay floats on top of the workout screen and only appears when relevant.
 * On a short (landscape) window it lays out as one row so it fits between the HUD bars.
 */
@Composable
fun AutoStopOverlay(autoStopState: AutoStopUiState, isJustLift: Boolean, modifier: Modifier = Modifier) {
    // Only show when auto-stop is active
    AnimatedVisibility(
        visible = autoStopState.isActive,
        enter = fadeIn(animationSpec = tween(200)) +
            scaleIn(initialScale = 0.8f, animationSpec = tween(200)),
        exit = fadeOut(animationSpec = tween(150)) +
            scaleOut(targetScale = 0.8f, animationSpec = tween(150)),
        modifier = modifier,
    ) {
        // Responsive dialog width based on screen size
        val windowSizeClass = LocalWindowSizeClass.current
        val dialogMaxWidth = when (windowSizeClass.widthSizeClass) {
            WindowWidthSizeClass.Expanded -> 400.dp
            WindowWidthSizeClass.Medium -> 340.dp
            WindowWidthSizeClass.Compact -> 280.dp
        }

        // Pulsing animation for urgency
        val infiniteTransition = rememberInfiniteTransition(label = "autostop-pulse")
        val pulse by infiniteTransition.animateFloat(
            initialValue = 1f,
            targetValue = 1.05f,
            animationSpec = infiniteRepeatable(
                animation = tween(500, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "pulse",
        )

        val icon = @Composable { size: Dp ->
            Icon(
                imageVector = Icons.Default.PanTool,
                contentDescription = stringResource(Res.string.cd_hands_off_handles),
                modifier = Modifier.size(size),
                tint = MaterialTheme.colorScheme.error,
            )
        }
        val title = @Composable {
            Text(
                text = "AUTO-STOP",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onErrorContainer,
                letterSpacing = 1.5.sp,
            )
        }
        val countdown = @Composable { style: TextStyle ->
            Text(
                text = "${autoStopState.secondsRemaining}",
                style = style,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.error,
            )
        }
        val progress = @Composable {
            LinearProgressIndicator(
                progress = { autoStopState.progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp),
                color = MaterialTheme.colorScheme.error,
                trackColor = MaterialTheme.colorScheme.error.copy(alpha = 0.2f),
            )
        }
        val instruction = @Composable { align: TextAlign ->
            Text(
                text = if (isJustLift) {
                    "Pick up handles to continue"
                } else {
                    "Lift to continue set"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f),
                textAlign = align,
            )
        }

        Card(
            modifier = Modifier
                .testTag(AUTO_STOP_OVERLAY_TAG)
                .scale(pulse)
                .widthIn(max = dialogMaxWidth),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 16.dp),
        ) {
            if (windowSizeClass.heightSizeClass == WindowHeightSizeClass.Compact) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        icon(32.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            title()
                            instruction(TextAlign.Start)
                        }
                        countdown(MaterialTheme.typography.displaySmall)
                    }
                    progress()
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    icon(40.dp)
                    title()
                    countdown(MaterialTheme.typography.displayMedium)
                    progress()
                    instruction(TextAlign.Center)
                }
            }
        }
    }
}
