package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.Icons
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.ble.DiagnosticFault
import com.devil.phoenixproject.data.ble.DiagnosticPacket
import com.devil.phoenixproject.data.ble.formatDiagnosticUInt32
import com.devil.phoenixproject.presentation.components.LoadingIndicator
import com.devil.phoenixproject.presentation.components.LoadingIndicatorSize
import com.devil.phoenixproject.presentation.components.PhoenixButton
import com.devil.phoenixproject.presentation.components.PhoenixGroupCard
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixSectionTitle
import com.devil.phoenixproject.presentation.components.PhoenixStatusDot
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.presentation.viewmodel.DiagnosticsUiState
import com.devil.phoenixproject.presentation.viewmodel.DiagnosticsViewModel
import com.devil.phoenixproject.presentation.viewmodel.MainViewModel
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import com.devil.phoenixproject.ui.theme.Spacing
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import projectphoenix.shared.generated.resources.diagnostics_copied_to_clipboard
import projectphoenix.shared.generated.resources.diagnostics_copy_action
import projectphoenix.shared.generated.resources.diagnostics_crash
import projectphoenix.shared.generated.resources.diagnostics_empty_description
import projectphoenix.shared.generated.resources.diagnostics_empty_title
import projectphoenix.shared.generated.resources.diagnostics_faults
import projectphoenix.shared.generated.resources.diagnostics_none_reported
import projectphoenix.shared.generated.resources.diagnostics_raw
import projectphoenix.shared.generated.resources.diagnostics_seconds
import projectphoenix.shared.generated.resources.diagnostics_stack_base64
import projectphoenix.shared.generated.resources.diagnostics_status_faults_detected
import projectphoenix.shared.generated.resources.diagnostics_status_no_active_faults
import projectphoenix.shared.generated.resources.diagnostics_status_no_snapshot
import projectphoenix.shared.generated.resources.diagnostics_temperatures
import projectphoenix.shared.generated.resources.diagnostics_uptime
import projectphoenix.shared.generated.resources.diagnostics_waiting_description
import projectphoenix.shared.generated.resources.diagnostics_waiting_title
import projectphoenix.shared.generated.resources.diagnostics_warnings
import projectphoenix.shared.generated.resources.Res

@Composable
fun DiagnosticsScreen(
    mainViewModel: MainViewModel,
    diagnosticsViewModel: DiagnosticsViewModel = koinViewModel(),
) {
    val uiState by diagnosticsViewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showCopiedMessage by remember { mutableStateOf(false) }
    val copiedMessage = stringResource(Res.string.diagnostics_copied_to_clipboard)

    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current

    LaunchedEffect(Unit) {
        mainViewModel.updateTopBarTitle("")
    }

    LaunchedEffect(showCopiedMessage, copiedMessage) {
        if (showCopiedMessage) {
            snackbarHostState.showSnackbar(
                message = copiedMessage,
                duration = SnackbarDuration.Short,
            )
            showCopiedMessage = false
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        DiagnosticsContent(
            uiState = uiState,
            onCopy = {
                clipboardManager.setText(AnnotatedString(uiState.exportText))
                showCopiedMessage = true
            },
        )

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

@Composable
internal fun DiagnosticsContent(uiState: DiagnosticsUiState, onCopy: () -> Unit) {
    val itemModifier = Modifier.widthIn(max = PhoenixScreenDefaults.MaxContentWidth).fillMaxWidth()

    PhoenixScreenBackground {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PhoenixScreenDefaults.ContentPadding,
            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing),
        ) {
            item { DiagnosticsStatus(uiState, modifier = itemModifier) }
            item {
                PhoenixButton(
                    label = stringResource(Res.string.diagnostics_copy_action),
                    onClick = onCopy,
                    modifier = itemModifier,
                    icon = Icons.Default.ContentCopy,
                    enabled = uiState.packet != null,
                    height = 56.dp,
                )
            }

            val packet = uiState.packet
            if (!uiState.isConnected && packet == null) {
                item { DiagnosticsEmptyState(modifier = itemModifier) }
            } else if (packet == null) {
                item { DiagnosticsWaitingState(modifier = itemModifier) }
            } else {
                item { UptimeSection(packet, modifier = itemModifier) }
                item { FaultsSection(uiState.faults, modifier = itemModifier) }
                item { TemperaturesSection(packet, modifier = itemModifier) }
                packet.crash?.let { crash ->
                    item {
                        DetailSection(
                            title = stringResource(Res.string.diagnostics_crash),
                            modifier = itemModifier,
                        ) {
                            DiagnosticKeyValue(stringResource(Res.string.diagnostics_seconds), crash.seconds.toString())
                            DiagnosticKeyValue(
                                stringResource(Res.string.diagnostics_stack_base64),
                                crash.stackBase64,
                                monospace = true,
                            )
                        }
                    }
                }
                packet.warnings?.let { warnings ->
                    item {
                        DetailSection(
                            title = stringResource(Res.string.diagnostics_warnings),
                            modifier = itemModifier,
                        ) {
                            DiagnosticKeyValue(
                                stringResource(Res.string.diagnostics_raw),
                                "$warnings (${formatDiagnosticUInt32(warnings)})",
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Fault summary, connection and snapshot age. Lines wrap: none of them may be cut off. */
@Composable
private fun DiagnosticsStatus(uiState: DiagnosticsUiState, modifier: Modifier = Modifier) {
    val packet = uiState.packet
    val dotColor = when {
        packet == null -> MaterialTheme.colorScheme.outline
        packet.hasFaults -> MaterialTheme.colorScheme.error
        else -> AccessibilityTheme.colors.success
    }
    PhoenixRowSurface(modifier = modifier) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            PhoenixStatusDot(dotColor)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        packet == null -> stringResource(Res.string.diagnostics_status_no_snapshot)
                        packet.hasFaults -> stringResource(Res.string.diagnostics_status_faults_detected)
                        else -> stringResource(Res.string.diagnostics_status_no_active_faults)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (packet?.hasFaults == true) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
                PhoenixMutedText(uiState.connectionLabel)
                PhoenixMutedText(uiState.lastUpdatedLabel)
            }
        }
    }
}

@Composable
private fun DiagnosticsEmptyState(modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        PhoenixSectionTitle(stringResource(Res.string.diagnostics_empty_title))
        PhoenixMutedText(stringResource(Res.string.diagnostics_empty_description))
    }
}

@Composable
private fun DiagnosticsWaitingState(modifier: Modifier = Modifier) {
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion
    DetailSection(
        title = stringResource(Res.string.diagnostics_waiting_title),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.small),
        ) {
            // Active polling indicator — static Icon when reduceMotion is on.
            if (reduceMotion) {
                Icon(
                    imageVector = Icons.Default.Sync,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                // Phase 3 convention: LoadingIndicator is the only spinner component.
                LoadingIndicator(size = LoadingIndicatorSize.Small)
            }
            Text(
                text = stringResource(Res.string.diagnostics_waiting_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun UptimeSection(packet: DiagnosticPacket, modifier: Modifier = Modifier) {
    DetailSection(
        title = stringResource(Res.string.diagnostics_uptime),
        modifier = modifier,
    ) {
        DiagnosticKeyValue(stringResource(Res.string.diagnostics_seconds), packet.runtimeSeconds.toString())
    }
}

@Composable
private fun FaultsSection(faults: List<DiagnosticFault>, modifier: Modifier = Modifier) {
    DetailSection(
        title = stringResource(Res.string.diagnostics_faults),
        modifier = modifier,
    ) {
        if (faults.isEmpty()) {
            PhoenixMutedText(stringResource(Res.string.diagnostics_none_reported), modifier = Modifier.padding(vertical = 10.dp))
        } else {
            faults.forEachIndexed { index, fault ->
                if (index > 0) HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Box(modifier = Modifier.padding(vertical = 8.dp)) { FaultRow(fault) }
            }
        }
    }
}

@Composable
private fun FaultRow(fault: DiagnosticFault) {
    val color = if (fault.hasFault) AccessibilityTheme.colors.error else MaterialTheme.colorScheme.onSurfaceVariant
    val isCompact = isCompactAccessibilityLayout()
    if (isCompact) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = fault.category.displayName,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = fault.label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = color,
            )
            Text(
                text = "${fault.rawHex} / ${fault.code}",
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                color = color,
            )
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = fault.category.displayName,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = fault.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = color,
                )
            }
            Text(
                text = "${fault.rawHex} / ${fault.code}",
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                color = color,
            )
        }
    }
}

@Composable
private fun TemperaturesSection(packet: DiagnosticPacket, modifier: Modifier = Modifier) {
    DetailSection(
        title = stringResource(Res.string.diagnostics_temperatures),
        modifier = modifier,
    ) {
        if (packet.temperatures.isEmpty()) {
            PhoenixMutedText(stringResource(Res.string.diagnostics_none_reported), modifier = Modifier.padding(vertical = 10.dp))
        } else {
            packet.temperatures.forEachIndexed { index, temp ->
                if (index > 0) HorizontalDivider()
                DiagnosticKeyValue("T${index + 1}", temp.toString())
            }
        }
    }
}

@Composable
private fun DetailSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier) {
        PhoenixSectionTitle(title)
        PhoenixGroupCard(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.Top,
            content = content,
        )
    }
}

@Composable
private fun DiagnosticKeyValue(label: String, value: String, monospace: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.4f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            textAlign = if (monospace) TextAlign.Start else TextAlign.End,
            modifier = Modifier.weight(0.6f).padding(vertical = 4.dp),
        )
    }
}
