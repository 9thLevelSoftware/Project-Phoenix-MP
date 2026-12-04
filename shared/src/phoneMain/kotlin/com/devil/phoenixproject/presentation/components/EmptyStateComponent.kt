package com.devil.phoenixproject.presentation.components

import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.ui.theme.ExpressiveMotion
import com.devil.phoenixproject.ui.theme.Spacing
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Reusable empty state component for displaying when lists/screens have no data.
 *
 * A Home-style card with the icon, title and message, and an optional action under it.
 * The icon animates in with a SpringBouncy scale entrance; reduceMotion skips animation.
 *
 * @param icon The icon to display (defaults to FitnessCenter)
 * @param title The title text to show
 * @param message The descriptive message text
 * @param actionText Optional action button text. If null, no button is shown.
 * @param onAction Optional callback for action button. Required if actionText is provided.
 * @param iconTint Tint for the icon. Defaults to [Color.Unspecified], which resolves to
 *   `onSurfaceVariant` inside the composable.
 * @param modifier Optional modifier for the component
 */
@Composable
fun EmptyState(
    icon: ImageVector = Icons.Default.FitnessCenter,
    title: String,
    message: String,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    iconTint: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
    actionStyle: PhoenixButtonStyle = PhoenixButtonStyle.Primary,
    actionIcon: ImageVector? = null,
) {
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion

    val resolvedTint = if (iconTint == Color.Unspecified) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        iconTint
    }

    // Entrance animation: icon first, button staggered 150 ms later.
    // When reduceMotion is true both start as already-visible so no frame is skipped.
    var iconVisible by remember { mutableStateOf(reduceMotion) }
    var buttonVisible by remember { mutableStateOf(reduceMotion) }
    LaunchedEffect(Unit) {
        if (!reduceMotion) {
            iconVisible = true
            delay(150L)
            buttonVisible = true
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.medium),
            modifier = Modifier
                .padding(Spacing.large)
                .widthIn(max = 480.dp),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.small),
                ) {
                    // SpringBouncy scale-in entrance
                    AnimatedVisibility(
                        visible = iconVisible,
                        enter = if (reduceMotion) EnterTransition.None
                                else scaleIn(animationSpec = ExpressiveMotion.SpringBouncy),
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = stringResource(Res.string.cd_empty_state),
                            modifier = Modifier.size(40.dp),
                            tint = resolvedTint,
                        )
                    }

                    // Title
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )

                    // Message
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            // Optional action button — staggered entrance after the icon.
            if (actionText != null && onAction != null) {
                AnimatedVisibility(
                    visible = buttonVisible,
                    enter = if (reduceMotion) EnterTransition.None
                            else scaleIn(animationSpec = ExpressiveMotion.SpringBouncy),
                ) {
                    PhoenixButton(
                        label = actionText,
                        onClick = onAction,
                        modifier = Modifier.fillMaxWidth(),
                        style = actionStyle,
                        icon = actionIcon,
                        height = 60.dp,
                    )
                }
            }
        }
    }
}
