package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.heightIn
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Alignment
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.presentation.manager.MachineTeardownState
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.reconnect
import projectphoenix.shared.generated.resources.workout_teardown_failed
import projectphoenix.shared.generated.resources.workout_teardown_finishing
import projectphoenix.shared.generated.resources.workout_teardown_retry

enum class StartGateLabel {
    START,
    FINISHING_PREVIOUS_WORKOUT,
}

data class WorkoutStartGatePresentation(
    val startEnabled: Boolean,
    val label: StartGateLabel,
    val showRecoveryActions: Boolean,
)

fun MachineTeardownState.toStartGatePresentation(
    requiresMachine: Boolean = true,
): WorkoutStartGatePresentation {
    val machinePresentation = when (this) {
        MachineTeardownState.Ready -> WorkoutStartGatePresentation(
            startEnabled = true,
            label = StartGateLabel.START,
            showRecoveryActions = false,
        )

        is MachineTeardownState.TearingDown -> WorkoutStartGatePresentation(
            startEnabled = false,
            label = StartGateLabel.FINISHING_PREVIOUS_WORKOUT,
            showRecoveryActions = false,
        )

        is MachineTeardownState.RecoveryRequired -> WorkoutStartGatePresentation(
            startEnabled = false,
            label = StartGateLabel.START,
            showRecoveryActions = true,
        )
    }
    return if (requiresMachine) {
        machinePresentation
    } else {
        machinePresentation.copy(
            startEnabled = true,
            label = StartGateLabel.START,
        )
    }
}

@Composable
fun WorkoutStartGateNotice(
    state: MachineTeardownState,
    onRetry: () -> Unit,
    onReconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (state) {
        MachineTeardownState.Ready -> Unit

        is MachineTeardownState.TearingDown -> {
            // One compact line: this notice also sits in the pinned bottom bar.
            Row(
                modifier = modifier,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Default.Sync,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = stringResource(Res.string.workout_teardown_finishing),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        is MachineTeardownState.RecoveryRequired -> {
            Surface(
                modifier = modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = AccessibilityTheme.colors.warning,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = stringResource(Res.string.workout_teardown_failed),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onRetry,
                            modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp),
                            shape = PhoenixActionShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                        ) {
                            Text(stringResource(Res.string.workout_teardown_retry), textAlign = TextAlign.Center)
                        }
                        OutlinedButton(
                            onClick = onReconnect,
                            modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp),
                            shape = PhoenixActionShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                        ) {
                            Text(stringResource(Res.string.reconnect), textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}
