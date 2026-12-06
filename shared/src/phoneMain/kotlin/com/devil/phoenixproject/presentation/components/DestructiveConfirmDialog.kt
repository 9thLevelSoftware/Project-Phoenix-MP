package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.action_cancel

/**
 * Canonical destructive-action confirmation dialog.
 *
 * Uses [PhoenixModalDialogFrame] for responsive width (`max = 560.dp`), scrollable body,
 * and the shared [PhoenixDialogActions] blocks.
 *
 * The dismiss button always shows "Cancel" (Res.string.action_cancel) — callers supply only
 * the confirm label (e.g. stringResource(Res.string.action_delete)).
 *
 * Callers are responsible for dismissing the dialog inside onConfirm and onDismiss.
 */
@Composable
fun DestructiveConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    icon: ImageVector? = null,
) {
    PhoenixModalDialogFrame(
        title = title,
        onDismiss = onDismiss,
        actions = {
            PhoenixDialogActions(
                confirmLabel = confirmText,
                onConfirm = onConfirm,
                modifier = Modifier.weight(1f),
                dismissLabel = stringResource(Res.string.action_cancel),
                onDismiss = onDismiss,
                destructive = true,
            )
        },
    ) {
        if (icon != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(28.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}
