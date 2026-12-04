package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Error dialog shown when auto-connect fails
 * Includes helpful troubleshooting suggestions for users
 */
@Composable
fun ConnectionErrorDialog(message: String, onDismiss: () -> Unit, onRetry: (() -> Unit)? = null) {
    PhoenixModalDialogFrame(
        title = stringResource(Res.string.connection_failed),
        onDismiss = onDismiss,
        actions = {
            PhoenixDialogActions(
                confirmLabel = stringResource(if (onRetry != null) Res.string.action_retry else Res.string.action_ok),
                onConfirm = {
                    onDismiss()
                    onRetry?.invoke()
                },
                modifier = Modifier.weight(1f),
                dismissLabel = if (onRetry != null) stringResource(Res.string.action_ok) else null,
                onDismiss = onDismiss,
            )
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                Icons.Default.Warning,
                contentDescription = stringResource(Res.string.cd_connection_error),
                tint = MaterialTheme.colorScheme.error,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
        }

        PhoenixSectionTitle(stringResource(Res.string.connection_troubleshooting_tips))

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TroubleshootingItem(stringResource(Res.string.connection_tip_powered_on))
            TroubleshootingItem(stringResource(Res.string.connection_tip_bluetooth))
            TroubleshootingItem(stringResource(Res.string.connection_tip_move_closer))
            TroubleshootingItem(stringResource(Res.string.connection_tip_no_other_device))
        }
    }
}

@Composable
private fun TroubleshootingItem(text: String) {
    PhoenixMutedText(text)
}
