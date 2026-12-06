package com.devil.phoenixproject.presentation.components

import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.repository.MachineSafetyHazardDocument
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.cd_bluetooth_lost
import projectphoenix.shared.generated.resources.connection_lost_confirm_button
import projectphoenix.shared.generated.resources.connection_lost_confirm_load_hint
import projectphoenix.shared.generated.resources.connection_lost_reconnect_button
import projectphoenix.shared.generated.resources.connection_lost_reconnect_hint
import projectphoenix.shared.generated.resources.connection_lost_remind_later

/** Below this window height the actions share a line, the primary one last. */
private const val SHORT_WINDOW_HEIGHT = 480

/**
 * Critical alert dialog shown when BLE connection is lost during an active workout, or when a
 * durable machine-safety hazard is pending (Issue #43, #782).
 *
 * [hazard] is the stored record (null when only the in-session loss flag is set). Its cause
 * picks the title and its phase reports what the last release request did, so a tap on
 * [onReconnect] has a visible outcome.
 *
 * [onAcknowledgeUnloaded] is offered only for a stored safety hazard: it is the user's explicit
 * physical check that clears the start barrier. It lives in the pinned action row, never in
 * the scrolling body, so it cannot be clipped off-screen on short displays or large text
 * (#769 TestFlight reports). Resting cable tension (~8 lb) is normal, so the wording asks for
 * "at rest", never for zero load.
 */
@Composable
fun ConnectionLostDialog(
    hazard: MachineSafetyHazardDocument?,
    onReconnect: () -> Unit,
    onDismiss: () -> Unit,
    onAcknowledgeUnloaded: (() -> Unit)? = null,
) {
    val copy = localizedConnectionLostDialogCopy(hazard)
    val shortWindow = LocalWindowSizeClass.current.heightDp < SHORT_WINDOW_HEIGHT.dp
    PhoenixModalDialogFrame(
        title = copy.title,
        onDismiss = onDismiss,
        actions = {
            val reconnect: @Composable (Modifier) -> Unit = { modifier ->
                PhoenixDialogButton(
                    label = stringResource(Res.string.connection_lost_reconnect_button),
                    onClick = onReconnect,
                    modifier = modifier,
                    enabled = !copy.recoveryInProgress,
                )
            }
            val acknowledge: @Composable (Modifier) -> Unit = { modifier ->
                if (onAcknowledgeUnloaded != null) {
                    PhoenixDialogButton(
                        label = stringResource(Res.string.connection_lost_confirm_button),
                        onClick = onAcknowledgeUnloaded,
                        modifier = modifier,
                        style = PhoenixDialogButtonStyle.Secondary,
                    )
                }
            }
            val remindLater: @Composable (Modifier) -> Unit = { modifier ->
                PhoenixDialogButton(
                    label = stringResource(Res.string.connection_lost_remind_later),
                    onClick = onDismiss,
                    modifier = modifier,
                    style = PhoenixDialogButtonStyle.Secondary,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // A landscape phone has no height for three stacked blocks and a readable warning.
                if (shortWindow) {
                    Row(
                        modifier = Modifier.height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val column = Modifier.fillMaxHeight()
                        remindLater(column.weight(1f))
                        acknowledge(column.weight(1.6f))
                        reconnect(column.weight(1.6f))
                    }
                } else {
                    reconnect(Modifier.fillMaxWidth())
                    acknowledge(Modifier.fillMaxWidth())
                    remindLater(Modifier.fillMaxWidth())
                }
            }
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                Icons.Default.BluetoothDisabled,
                contentDescription = stringResource(Res.string.cd_bluetooth_lost),
                tint = MaterialTheme.colorScheme.error,
            )
            Text(
                copy.body,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
        }
        PhoenixMutedText(stringResource(Res.string.connection_lost_reconnect_hint))
        if (onAcknowledgeUnloaded != null) {
            Text(
                stringResource(Res.string.connection_lost_confirm_load_hint),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        copy.recoveryStatus?.let { status ->
            Text(
                status,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (copy.recoveryInProgress) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}
