package com.devil.phoenixproject.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.devil.phoenixproject.domain.voice.SafeWordListener
import com.devil.phoenixproject.domain.voice.SafeWordListenerFactory
import com.devil.phoenixproject.domain.voice.SafeWordState
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import com.devil.phoenixproject.ui.theme.ExpressiveMotion
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.util.openAppSettings
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import projectphoenix.shared.generated.resources.*

/** Calibrates a profile's safe word with three successful local detections. */
@Composable
fun SafeWordCalibrationDialog(
    safeWord: String,
    onCalibrated: () -> Unit,
    onDismiss: () -> Unit,
) {
    val listenerFactory: SafeWordListenerFactory = koinInject()
    var detectionCount by remember { mutableStateOf(0) }
    var micError by remember { mutableStateOf(false) }
    var listener by remember { mutableStateOf<SafeWordListener?>(null) }

    DisposableEffect(safeWord) {
        val newListener = try {
            listenerFactory.create(safeWord)
        } catch (_: Exception) {
            micError = true
            null
        }
        listener = newListener
        newListener?.startListening()

        onDispose {
            newListener?.stopListening()
            listener = null
        }
    }

    val currentListener = listener
    if (currentListener != null) {
        val listenerState by currentListener.state.collectAsState()

        LaunchedEffect(currentListener) {
            currentListener.detectedWord.collect {
                detectionCount += 1
                if (detectionCount >= 3) {
                    currentListener.stopListening()
                    onCalibrated()
                }
            }
        }

        // Disabled is the in-flight RECORD_AUDIO prompt: do not flip to Open
        // Settings while the user is still answering. Unavailable (including a
        // permanent denial) keeps that Settings path. Arming still times out if
        // the recognizer never actually holds the microphone.
        LaunchedEffect(listenerState) {
            when (listenerState) {
                is SafeWordState.Unavailable -> micError = true
                is SafeWordState.Armed -> micError = false
                SafeWordState.Arming -> {
                    kotlinx.coroutines.delay(3000)
                    if (currentListener.state.value !is SafeWordState.Armed && detectionCount == 0) {
                        micError = true
                    }
                }
                SafeWordState.Disabled -> Unit
            }
        }
    }

    PhoenixModalDialogFrame(
        title = stringResource(Res.string.settings_calibration_title),
        onDismiss = onDismiss,
        actions = {
            if (micError) {
                PhoenixDialogActions(
                    confirmLabel = stringResource(Res.string.settings_calibration_open_settings),
                    onConfirm = { openAppSettings() },
                    modifier = Modifier.weight(1f),
                    dismissLabel = stringResource(Res.string.action_cancel),
                    onDismiss = onDismiss,
                )
            } else {
                PhoenixDialogButton(
                    label = stringResource(Res.string.action_cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    style = PhoenixDialogButtonStyle.Secondary,
                )
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.medium),
        ) {
            if (micError) {
                Text(
                    stringResource(Res.string.settings_calibration_mic_error),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            } else {
                Text(
                    stringResource(Res.string.settings_calibration_prompt),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                Text(
                    safeWord,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                )
                CalibrationProgress(detectionCount)
                Text(
                    stringResource(Res.string.settings_calibration_listening),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun CalibrationProgress(detectionCount: Int) {
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion
    val accessibilityColors = AccessibilityTheme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(Spacing.medium),
        modifier = Modifier.padding(vertical = Spacing.small),
    ) {
        repeat(3) { index ->
            val filled = index < detectionCount
            val circleColor by animateColorAsState(
                targetValue = if (filled) accessibilityColors.success else MaterialTheme.colorScheme.surfaceVariant,
                animationSpec = if (reduceMotion) snap() else ExpressiveMotion.SpringBouncyColor,
                label = "circleColor$index",
            )
            val circleScale by animateFloatAsState(
                targetValue = if (filled || reduceMotion) 1f else 0.8f,
                animationSpec = if (reduceMotion) snap() else ExpressiveMotion.SpringBouncy,
                label = "circleScale$index",
            )
            val checkScale by animateFloatAsState(
                targetValue = if (filled) 1f else 0f,
                animationSpec = if (reduceMotion) snap() else ExpressiveMotion.SpringBouncy,
                label = "checkScale$index",
            )
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .scale(circleScale)
                    .background(circleColor, RoundedCornerShape(50)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = if (filled) {
                        stringResource(Res.string.cd_calibration_check)
                    } else {
                        null
                    },
                    tint = accessibilityColors.onSuccess,
                    modifier = Modifier.size(24.dp).scale(checkScale).alpha(checkScale),
                )
            }
        }
    }
    Text(
        stringResource(Res.string.settings_calibration_progress, detectionCount),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun AdultsOnlyConfirmDialog(
    isSubmitting: Boolean,
    errorMessage: String?,
    onConfirm: () -> Unit,
    onDecline: () -> Unit,
    onDismiss: () -> Unit,
) {
    PhoenixModalDialogFrame(
        title = stringResource(Res.string.settings_adults_only_title),
        onDismiss = { if (!isSubmitting) onDismiss() },
        dismissOnClickOutside = !isSubmitting,
        actions = {
            PhoenixDialogActions(
                confirmLabel = stringResource(Res.string.settings_adults_only_confirm),
                onConfirm = onConfirm,
                modifier = Modifier.weight(1f),
                dismissLabel = stringResource(Res.string.settings_adults_only_decline),
                onDismiss = onDecline,
                confirmEnabled = !isSubmitting,
                dismissEnabled = !isSubmitting,
            )
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                Icons.Default.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
            Text(
                stringResource(Res.string.settings_adults_only_body),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Text(
                stringResource(Res.string.settings_adults_only_compliance_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(Spacing.medium),
            )
        }
        errorMessage?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
fun DominatrixUnlockDialog(onDismiss: () -> Unit) {
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion
    var isVisible by remember(reduceMotion) { mutableStateOf(reduceMotion) }
    LaunchedEffect(reduceMotion) { isVisible = true }
    val scale by animateFloatAsState(
        targetValue = if (isVisible || reduceMotion) 1f else 0f,
        animationSpec = if (reduceMotion) {
            snap()
        } else {
            spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium,
            )
        },
        label = "dominatrix_dialog_scale",
    )

    PhoenixModalDialogFrame(
        title = stringResource(Res.string.settings_dominatrix_unlock_toast),
        onDismiss = onDismiss,
        modifier = Modifier.scale(scale),
        actions = {
            PhoenixDialogButton(
                label = stringResource(Res.string.action_ok),
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.medium),
        ) {
            Surface(
                modifier = Modifier.size(72.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("👑", style = MaterialTheme.typography.displayMedium)
                }
            }
            Text(
                stringResource(Res.string.settings_dominatrix_mode_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun DiscoModeUnlockDialog(onDismiss: () -> Unit) {
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion
    var isVisible by remember(reduceMotion) { mutableStateOf(reduceMotion) }
    LaunchedEffect(reduceMotion) { isVisible = true }
    val scale by animateFloatAsState(
        targetValue = if (isVisible || reduceMotion) 1f else 0f,
        animationSpec = if (reduceMotion) {
            snap()
        } else {
            spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium,
            )
        },
        label = "disco_dialog_scale",
    )

    val rotation: Float
    val glowAlpha: Float
    if (reduceMotion) {
        rotation = 0f
        glowAlpha = 0.45f
    } else {
        val transition = rememberInfiniteTransition(label = "disco")
        val animatedRotation by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(1920, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "disco_rotation",
        )
        val animatedGlowAlpha by transition.animateFloat(
            initialValue = 0.3f,
            targetValue = 0.8f,
            animationSpec = infiniteRepeatable(
                animation = tween(400, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "disco_glow",
        )
        rotation = animatedRotation
        glowAlpha = animatedGlowAlpha
    }

    PhoenixModalDialogFrame(
        title = stringResource(Res.string.profile_disco_unlocked_title),
        onDismiss = onDismiss,
        modifier = Modifier.scale(scale),
        actions = {
            PhoenixDialogButton(
                label = stringResource(Res.string.profile_disco_unlocked_action),
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.medium),
        ) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .rotate(rotation)
                    .background(
                        Brush.radialGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = glowAlpha),
                                Color.Transparent,
                            ),
                        ),
                        RoundedCornerShape(40.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text("🪩", style = MaterialTheme.typography.displayLarge)
            }
            Text(
                stringResource(Res.string.profile_disco_unlocked_body),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}
