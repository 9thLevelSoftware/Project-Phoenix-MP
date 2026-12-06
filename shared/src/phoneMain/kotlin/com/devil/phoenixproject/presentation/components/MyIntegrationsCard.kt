package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.devil.phoenixproject.data.integration.ExternalActivityRepository
import com.devil.phoenixproject.data.integration.HealthIntegration
import com.devil.phoenixproject.data.integration.WatchCompanionState
import com.devil.phoenixproject.data.integration.WatchCompanionStatusSource
import com.devil.phoenixproject.data.integration.fitnesshub.FitnessHubSync
import com.devil.phoenixproject.data.integration.fitnesshub.FitnessHubWindow
import com.devil.phoenixproject.data.integration.routinefeed.RoutineFeedSync
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.sync.SyncTriggerManager
import com.devil.phoenixproject.domain.model.IntegrationProvider
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.isIosPlatform
import com.devil.phoenixproject.presentation.integrations.MyIntegrationsStatus
import com.devil.phoenixproject.presentation.integrations.StatusLine
import com.devil.phoenixproject.presentation.integrations.StatusTone
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import com.devil.phoenixproject.ui.theme.Spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.datetime.TimeZone
import org.koin.compose.getKoin
import org.koin.compose.koinInject

/**
 * Top of Settings in the personal build: fitness hub push, routine feed, Health and the watch,
 * one status line each. Nothing here shows a host, repo or token.
 */
@Composable
fun MyIntegrationsCard(
    onOpenIntegrations: () -> Unit,
    onOpenPortalAccount: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val koin = getKoin()
    val fitnessHub: FitnessHubSync = koinInject()
    val routineFeed: RoutineFeedSync = koinInject()
    val healthIntegration = remember { koin.getOrNull<HealthIntegration>() }
    val watchSource = remember { koin.getOrNull<WatchCompanionStatusSource>() }
    val activityRepository: ExternalActivityRepository = koinInject()
    val profileRepository: UserProfileRepository = koinInject()

    val syncTriggerManager: SyncTriggerManager = koinInject()
    val portalSyncError by syncTriggerManager.hasPersistentError.collectAsState()
    val hubStatus by fitnessHub.status.collectAsState()
    val feedStatus by routineFeed.status.collectAsState()
    val watchState by remember { watchSource?.state ?: MutableStateFlow(WatchCompanionState.UNSUPPORTED) }.collectAsState()
    val healthProvider = if (isIosPlatform) IntegrationProvider.APPLE_HEALTH else IntegrationProvider.GOOGLE_HEALTH
    val healthConnection by remember(activityRepository, profileRepository) {
        profileRepository.activeProfile
            .flatMapLatest { profile ->
                profile?.let { activityRepository.getIntegrationStatus(healthProvider, it.id) } ?: flowOf(null)
            }
            .map { it?.status }
    }.collectAsState(initial = null)
    // Re-checked on every resume: permission can change in the system Settings app.
    var resumeCount by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeCount++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val healthPermission by produceState<Boolean?>(null, healthConnection, resumeCount) {
        value = null
        value = healthIntegration?.let { runCatching { it.hasPermissions() }.getOrNull() }
    }
    // Re-render relative times ("5 min ago") while Settings stays open.
    val nowMs by produceState(currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = currentTimeMillis()
        }
    }
    val zone = remember { TimeZone.currentSystemDefault() }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .shadow(8.dp, MaterialTheme.shapes.medium),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        shape = MaterialTheme.shapes.medium,
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(Spacing.medium)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .shadow(8.dp, MaterialTheme.shapes.medium)
                        .background(
                            Brush.linearGradient(colors = listOf(Color(0xFF10B981), Color(0xFF06B6D4))),
                            MaterialTheme.shapes.medium,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Extension,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(modifier = Modifier.width(Spacing.medium))
                Text(
                    "My integrations",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
            }
            Spacer(modifier = Modifier.height(Spacing.small))

            StatusRow(
                title = "Fitness hub",
                line = MyIntegrationsStatus.fitnessHub(hubStatus, nowMs, zone),
                actionLabel = "Send now".takeIf { hubStatus.configured },
                actionEnabled = !hubStatus.sending,
                onAction = { fitnessHub.resendInBackground(FitnessHubWindow.RECENT) },
            )
            RowDivider()
            StatusRow(
                title = "Routine feed",
                line = MyIntegrationsStatus.routineFeed(feedStatus, nowMs, zone),
                actionLabel = "Sync now".takeIf { feedStatus.configured },
                actionEnabled = !feedStatus.syncing,
                onAction = { routineFeed.syncInBackground() },
            )
            RowDivider()
            StatusRow(
                title = if (isIosPlatform) "Apple Health" else "Health Connect",
                line = MyIntegrationsStatus.health(healthConnection, healthPermission),
                onClick = onOpenIntegrations,
            )
            MyIntegrationsStatus.watch(watchState)?.let { line ->
                RowDivider()
                StatusRow(title = "Apple Watch", line = line)
            }
            // The Portal card is gone, but a signed-in device can still latch a permanent sync
            // error that blocks foreground sync. Tapping clears it (issue #528) and opens the
            // account screen, which owns re-login, retry and ownership-conflict recovery.
            if (portalSyncError) {
                RowDivider()
                StatusRow(
                    title = "Phoenix Portal",
                    line = StatusLine("Sync failed · tap to fix", StatusTone.ERROR),
                    onClick = {
                        syncTriggerManager.clearError()
                        onOpenPortalAccount()
                    },
                )
            }

            Spacer(modifier = Modifier.height(Spacing.small))
            OutlinedButton(
                onClick = onOpenIntegrations,
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                shape = MaterialTheme.shapes.extraLarge,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
            ) {
                Text(
                    "Health settings & CSV import/export",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(Icons.Default.ChevronRight, contentDescription = null, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun RowDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusRow(
    title: String,
    line: StatusLine,
    actionLabel: String? = null,
    actionEnabled: Boolean = true,
    onAction: () -> Unit = {},
    onClick: (() -> Unit)? = null,
) {
    val toneColor = when (line.tone) {
        StatusTone.OK -> AccessibilityTheme.colors.connectedGreen
        StatusTone.NEUTRAL -> MaterialTheme.colorScheme.outline
        StatusTone.WARNING -> Color(0xFFF59E0B)
        StatusTone.ERROR -> MaterialTheme.colorScheme.error
    }
    val text: @Composable () -> Unit = {
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Row {
                // Dot sits on the first line of a status that wraps at large text.
                Box(
                    modifier = Modifier
                        .padding(top = 5.dp)
                        .size(8.dp)
                        .background(toneColor, CircleShape),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    line.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (line.tone == StatusTone.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    val rowModifier = Modifier
        .fillMaxWidth()
        .defaultMinSize(minHeight = 56.dp)
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .padding(vertical = 8.dp)
    if (actionLabel != null) {
        // The button moves under the text when both don't fit on one line (large text).
        FlowRow(
            modifier = rowModifier,
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            text()
            TextButton(onClick = onAction, enabled = actionEnabled) {
                Text(actionLabel, style = MaterialTheme.typography.labelLarge)
            }
        }
    } else {
        Row(
            modifier = rowModifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.small),
        ) {
            Box(modifier = Modifier.weight(1f)) { text() }
            if (onClick != null) {
                Icon(
                    Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
