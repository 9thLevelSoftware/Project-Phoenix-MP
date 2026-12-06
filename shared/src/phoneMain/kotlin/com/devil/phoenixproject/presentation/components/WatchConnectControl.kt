package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.ble.HrmBleManager
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.watch_connect
import projectphoenix.shared.generated.resources.watch_connected
import projectphoenix.shared.generated.resources.watch_connected_bpm
import projectphoenix.shared.generated.resources.watch_connecting
import projectphoenix.shared.generated.resources.watch_failed
import projectphoenix.shared.generated.resources.watch_retry

/** The Apple Watch workout for the current Phoenix workout. */
sealed interface WatchLinkState {
    data object Idle : WatchLinkState
    data object Connecting : WatchLinkState
    data object Connected : WatchLinkState
    data class Failed(val reason: String) : WatchLinkState
}

/** Manual control of the Apple Watch workout. Only iOS provides one. */
interface WatchLink {
    val state: StateFlow<WatchLinkState>

    /** Launches the watch workout for the current Phoenix workout, starting one if none is running. */
    fun connect()
}

val LocalWatchLink = staticCompositionLocalOf<WatchLink?> { null }

@Composable
fun WatchConnectControl(hrmBleManager: HrmBleManager?, modifier: Modifier = Modifier) {
    val link = LocalWatchLink.current ?: return
    val state by link.state.collectAsState()
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val secondary = MaterialTheme.colorScheme.onSurfaceVariant
        when (val current = state) {
            WatchLinkState.Idle -> TextButton(onClick = link::connect) { Text(stringResource(Res.string.watch_connect)) }
            WatchLinkState.Connecting -> {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(stringResource(Res.string.watch_connecting), style = MaterialTheme.typography.labelLarge, color = secondary)
            }
            WatchLinkState.Connected -> {
                val external = hrmBleManager?.isExternalHeartRateActive?.collectAsState()?.value == true
                val bpm = hrmBleManager?.hrMeasurement?.collectAsState()?.value?.hr?.takeIf { external }
                Text(
                    if (bpm != null) stringResource(Res.string.watch_connected_bpm, bpm) else stringResource(Res.string.watch_connected),
                    style = MaterialTheme.typography.labelLarge,
                    color = secondary,
                )
            }
            is WatchLinkState.Failed -> {
                Text(
                    stringResource(Res.string.watch_failed, current.reason),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                TextButton(onClick = link::connect) { Text(stringResource(Res.string.watch_retry)) }
            }
        }
    }
}
