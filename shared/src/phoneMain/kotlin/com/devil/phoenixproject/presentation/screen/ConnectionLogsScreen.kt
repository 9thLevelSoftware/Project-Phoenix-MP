package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.Icons
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import com.devil.phoenixproject.data.local.ConnectionLogEntity
import com.devil.phoenixproject.data.repository.LogLevel
import com.devil.phoenixproject.presentation.components.DestructiveConfirmDialog
import com.devil.phoenixproject.presentation.components.LocalTopBarActions
import com.devil.phoenixproject.presentation.components.PhoenixActionShape
import com.devil.phoenixproject.presentation.components.PhoenixFilterPill
import com.devil.phoenixproject.presentation.components.PhoenixGroupCard
import com.devil.phoenixproject.presentation.components.PhoenixModalDialogFrame
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixSectionTitle
import com.devil.phoenixproject.presentation.components.PhoenixStatusDot
import com.devil.phoenixproject.presentation.components.phoenixTextFieldColors
import com.devil.phoenixproject.presentation.components.TopBarActions
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.viewmodel.ConnectionLogsViewModel
import com.devil.phoenixproject.presentation.viewmodel.LogFilter
import com.devil.phoenixproject.presentation.viewmodel.MainViewModel
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import projectphoenix.shared.generated.resources.action_cancel
import projectphoenix.shared.generated.resources.auto_scroll
import projectphoenix.shared.generated.resources.cd_clear_logs
import projectphoenix.shared.generated.resources.cd_clear_search
import projectphoenix.shared.generated.resources.cd_export_logs
import projectphoenix.shared.generated.resources.cd_search
import projectphoenix.shared.generated.resources.clear_all
import projectphoenix.shared.generated.resources.clear_logs_message
import projectphoenix.shared.generated.resources.clear_logs_title
import projectphoenix.shared.generated.resources.copy_to_clipboard
import projectphoenix.shared.generated.resources.export_logs
import projectphoenix.shared.generated.resources.log_level_count
import projectphoenix.shared.generated.resources.logs_content_preview
import projectphoenix.shared.generated.resources.logs_copied_to_clipboard
import projectphoenix.shared.generated.resources.logs_count
import projectphoenix.shared.generated.resources.logs_device_info
import projectphoenix.shared.generated.resources.logs_device_unknown
import projectphoenix.shared.generated.resources.logs_empty_subtitle
import projectphoenix.shared.generated.resources.logs_empty_title
import projectphoenix.shared.generated.resources.logs_filter_hrm
import projectphoenix.shared.generated.resources.logs_logging
import projectphoenix.shared.generated.resources.logs_na
import projectphoenix.shared.generated.resources.logs_ready_to_export
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.search_logs

/**
 * Connection logs screen - shows BLE connection history with filtering.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionLogsScreen(
    mainViewModel: MainViewModel,
    logsViewModel: ConnectionLogsViewModel = koinViewModel(),
) {
    val logs by logsViewModel.logs.collectAsState()
    val filter by logsViewModel.filter.collectAsState()
    val isAutoScrollEnabled by logsViewModel.isAutoScrollEnabled.collectAsState()
    val isLoggingEnabled by logsViewModel.isLoggingEnabled.collectAsState()

    val listState = rememberLazyListState()

    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    val focusManager = LocalFocusManager.current

    var showExportDialog by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var exportContent by remember { mutableStateOf("") }
    var showCopiedMessage by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    // Clear topbar title to allow dynamic title from EnhancedMainScreen
    LaunchedEffect(Unit) {
        mainViewModel.updateTopBarTitle("")
    }

    // Auto-scroll to top when new logs arrive
    LaunchedEffect(logs.size, isAutoScrollEnabled) {
        if (isAutoScrollEnabled && logs.isNotEmpty()) {
            listState.animateScrollToItem(0)
        }
    }

    // Show snackbar when content is copied
    val copiedMessage = stringResource(Res.string.logs_copied_to_clipboard)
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
        ConnectionLogsContent(
            logs = logs,
            filter = filter,
            isAutoScrollEnabled = isAutoScrollEnabled,
            isLoggingEnabled = isLoggingEnabled,
            listState = listState,
            onSearchChange = logsViewModel::setSearchQuery,
            onSearchDone = { focusManager.clearFocus() },
            onToggleLevel = logsViewModel::toggleLevel,
            onToggleHrmOnly = { logsViewModel.toggleHrmOnly() },
            onToggleAutoScroll = { logsViewModel.toggleAutoScroll() },
            onLoggingChange = { logsViewModel.setLoggingEnabled(it) },
            onExport = {
                exportContent = logsViewModel.exportLogsAsText()
                showExportDialog = true
            },
            onClear = { showClearDialog = true },
        )

        // Snackbar for clipboard confirmation
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    // Export dialog
    if (showExportDialog) {
        PhoenixModalDialogFrame(
            title = stringResource(Res.string.export_logs),
            onDismiss = { showExportDialog = false },
            confirmLabel = stringResource(Res.string.copy_to_clipboard),
            dismissLabel = stringResource(Res.string.action_cancel),
            onConfirm = {
                // Issue #112 fix: Actually copy to clipboard
                clipboardManager.setText(AnnotatedString(exportContent))
                showCopiedMessage = true
                showExportDialog = false
            },
        ) {
            Text(stringResource(Res.string.logs_ready_to_export, logs.size))
            Text(
                text = stringResource(Res.string.logs_content_preview),
                style = MaterialTheme.typography.bodySmall,
            )
            val previewHeight = (LocalWindowSizeClass.current.heightDp * 0.35f).coerceIn(140.dp, 320.dp)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(previewHeight),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.small,
            ) {
                Text(
                    text = exportContent.take(2000) +
                        if (exportContent.length > 2000) "\n..." else "",
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(8.dp),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                    ),
                )
            }
        }
    }

    // Clear confirmation dialog
    if (showClearDialog) {
        DestructiveConfirmDialog(
            title = stringResource(Res.string.clear_logs_title),
            message = stringResource(Res.string.clear_logs_message, logs.size),
            confirmText = stringResource(Res.string.clear_all),
            onConfirm = {
                logsViewModel.clearAllLogs()
                showClearDialog = false
            },
            onDismiss = { showClearDialog = false },
        )
    }
}

@Composable
internal fun ConnectionLogsContent(
    logs: List<ConnectionLogEntity>,
    filter: LogFilter,
    isAutoScrollEnabled: Boolean,
    isLoggingEnabled: Boolean,
    onSearchChange: (String) -> Unit,
    onSearchDone: () -> Unit,
    onToggleLevel: (LogLevel) -> Unit,
    onToggleHrmOnly: () -> Unit,
    onToggleAutoScroll: () -> Unit,
    onLoggingChange: (Boolean) -> Unit,
    onExport: () -> Unit,
    onClear: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
) {
    // Share and clear live in the shell's top bar. They are withdrawn as soon as this screen
    // stops being resumed, so they do not linger while it animates away.
    val hasTopBar = LocalTopBarActions.current != null
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    if (hasTopBar && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)) {
        TopBarActions { LogActions(onExport, onClear) }
    }

    val itemModifier = Modifier.widthIn(max = PhoenixScreenDefaults.MaxContentWidth).fillMaxWidth()
    val sectionModifier = itemModifier.padding(
        bottom = PhoenixScreenDefaults.SectionSpacing - PhoenixScreenDefaults.RowSpacing,
    )

    PhoenixScreenBackground {
        // One list, so the controls scroll away on short screens and large text.
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PhoenixScreenDefaults.ContentPadding,
            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
        ) {
            item(key = "search") {
                OutlinedTextField(
                    value = filter.searchQuery,
                    onValueChange = onSearchChange,
                    modifier = sectionModifier.heightIn(min = 56.dp),
                    shape = PhoenixActionShape,
                    colors = phoenixTextFieldColors(),
                    placeholder = { Text(stringResource(Res.string.search_logs)) },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = stringResource(Res.string.cd_search))
                    },
                    trailingIcon = {
                        if (filter.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChange("") }) {
                                Icon(
                                    Icons.Default.Clear,
                                    contentDescription = stringResource(Res.string.cd_clear_search),
                                )
                            }
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearchDone() }),
                )
            }

            item(key = "levels") {
                FlowRow(
                    modifier = sectionModifier,
                    horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                ) {
                    listOf(
                        LogLevel.DEBUG to filter.showDebug,
                        LogLevel.INFO to filter.showInfo,
                        LogLevel.WARNING to filter.showWarning,
                        LogLevel.ERROR to filter.showError,
                    ).forEach { (level, shown) ->
                        PhoenixFilterPill(
                            label = stringResource(
                                Res.string.log_level_count,
                                level.name,
                                logs.count { it.level == level.name },
                            ),
                            selected = shown,
                            onClick = { onToggleLevel(level) },
                            dotColor = getLevelColor(level),
                        )
                    }
                    PhoenixFilterPill(
                        label = stringResource(Res.string.logs_filter_hrm),
                        selected = filter.hrmOnly,
                        onClick = onToggleHrmOnly,
                    )
                }
            }

            if (!hasTopBar) {
                item(key = "actions") {
                    Row(modifier = sectionModifier, horizontalArrangement = Arrangement.End) {
                        LogActions(onExport, onClear)
                    }
                }
            }

            item(key = "switches") {
                PhoenixGroupCard(
                    modifier = sectionModifier,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.Top,
                ) {
                    LogSwitchRow(
                        title = stringResource(Res.string.logs_logging),
                        detail = stringResource(Res.string.logs_count, logs.size),
                        checked = isLoggingEnabled,
                        onCheckedChange = onLoggingChange,
                    )
                    LogSwitchRow(
                        title = stringResource(Res.string.auto_scroll),
                        detail = null,
                        checked = isAutoScrollEnabled,
                        onCheckedChange = { onToggleAutoScroll() },
                    )
                }
            }

            if (logs.isEmpty()) {
                item(key = "empty") {
                    Column(modifier = itemModifier) {
                        PhoenixSectionTitle(stringResource(Res.string.logs_empty_title))
                        PhoenixMutedText(stringResource(Res.string.logs_empty_subtitle))
                    }
                }
            } else {
                items(logs, key = { it.id }) { log -> LogEntryRow(log, itemModifier) }
            }
        }
    }
}

@Composable
private fun LogActions(onExport: () -> Unit, onClear: () -> Unit) {
    IconButton(onClick = onExport, modifier = Modifier.size(48.dp)) {
        Icon(Icons.Default.Share, contentDescription = stringResource(Res.string.cd_export_logs))
    }
    IconButton(onClick = onClear, modifier = Modifier.size(48.dp)) {
        Icon(Icons.Default.Delete, contentDescription = stringResource(Res.string.cd_clear_logs))
    }
}

@Composable
private fun LogSwitchRow(title: String, detail: String?, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            if (detail != null) PhoenixMutedText(detail)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun LogEntryRow(log: ConnectionLogEntity, modifier: Modifier = Modifier) {
    val level = LogLevel.entries.find { it.name == log.level } ?: LogLevel.DEBUG
    val levelColor = getLevelColor(level)
    val stackTime = isCompactAccessibilityLayout()
    val time: @Composable () -> Unit = {
        Text(
            text = formatLogTimestamp(log.timestamp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            softWrap = false,
        )
    }

    PhoenixRowSurface(modifier = modifier) {
        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Top-aligned with the event name.
            PhoenixStatusDot(
                levelColor,
                modifier = Modifier.padding(top = 6.dp).semantics { contentDescription = level.name },
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = log.eventType,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (log.tag != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = MaterialTheme.shapes.extraSmall,
                            ) {
                                Text(
                                    text = log.tag,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (!stackTime) time()
                }
                if (stackTime) time()

                Text(
                    text = log.message,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )

                if (log.deviceName != null || log.deviceAddress != null) {
                    PhoenixMutedText(
                        stringResource(
                            Res.string.logs_device_info,
                            log.deviceName ?: stringResource(Res.string.logs_device_unknown),
                            log.deviceAddress ?: stringResource(Res.string.logs_na),
                        ),
                    )
                }

                if (log.details != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        Text(
                            text = log.details,
                            modifier = Modifier.fillMaxWidth().padding(8.dp),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun getLevelColor(level: LogLevel): Color {
    val colors = AccessibilityTheme.colors
    return when (level) {
        LogLevel.DEBUG -> colors.neutral

        // Blue (informational, not semantic status)
        LogLevel.INFO -> colors.info

        LogLevel.WARNING -> colors.warning

        LogLevel.ERROR -> colors.error
    }
}

private fun formatLogTimestamp(timestamp: Long): String {
    val instant = Instant.fromEpochMilliseconds(timestamp)
    val localDateTime = instant.toLocalDateTime(TimeZone.currentSystemDefault())
    return "${localDateTime.hour.toString().padStart(2, '0')}:" +
        "${localDateTime.minute.toString().padStart(2, '0')}:" +
        "${localDateTime.second.toString().padStart(
            2,
            '0',
        )}.${(timestamp % 1000).toString().padStart(3, '0')}"
}
