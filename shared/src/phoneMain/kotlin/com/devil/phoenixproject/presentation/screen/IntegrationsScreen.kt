package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.Icons
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.devil.phoenixproject.data.integration.EXTERNAL_NON_ACTIVITY_INTEGRATIONS_ENABLED
import com.devil.phoenixproject.domain.model.ConnectionStatus
import com.devil.phoenixproject.domain.model.IntegrationProvider
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.isIosPlatform
import com.devil.phoenixproject.presentation.components.PhoenixDialogActions
import com.devil.phoenixproject.presentation.components.DestructiveConfirmDialog
import com.devil.phoenixproject.presentation.components.LoadingIndicator
import com.devil.phoenixproject.presentation.components.LoadingIndicatorSize
import com.devil.phoenixproject.presentation.components.PhoenixButton
import com.devil.phoenixproject.presentation.components.PhoenixButtonStyle
import com.devil.phoenixproject.presentation.components.PhoenixGroupCard
import com.devil.phoenixproject.presentation.components.PhoenixModalDialogFrame
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixNavRow
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixSectionTitle
import com.devil.phoenixproject.presentation.components.PhoenixSegmentedControl
import com.devil.phoenixproject.presentation.components.PhoenixStatusDot
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.presentation.viewmodel.IntegrationsViewModel
import com.devil.phoenixproject.presentation.viewmodel.IntegrationUiEvent
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.util.KmpUtils
import com.devil.phoenixproject.util.readUriContent
import com.devil.phoenixproject.util.rememberFilePicker
import com.devil.phoenixproject.util.rememberHealthPermissionRequester
import com.devil.phoenixproject.util.rememberHealthPermissionSettingsLauncher
import com.devil.phoenixproject.util.UnitConverter
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IntegrationsScreen(
    weightUnit: WeightUnit = WeightUnit.KG,
    onNavigateToExternalData: () -> Unit = {},
    onSetTitle: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val viewModel: IntegrationsViewModel = koinViewModel()
    val uiState by viewModel.uiState.collectAsState()
    val scope = rememberCoroutineScope()
    val healthPermissionRequester = rememberHealthPermissionRequester()
    val healthPermissionSettingsLauncher = rememberHealthPermissionSettingsLauncher()
    var triggerHealthPermissionRequest by remember { mutableStateOf(false) }
    var awaitingHealthPermissionSettingsReturn by remember { mutableStateOf(false) }

    // Set screen title
    val screenTitle = stringResource(Res.string.settings_integrations)
    LaunchedEffect(screenTitle) {
        onSetTitle(screenTitle)
    }

    // ── Snackbar ──────────────────────────────────────────────────────────────
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
    }
    LaunchedEffect(uiState.successMessage) {
        uiState.successMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.uiEvents.collect { event ->
            when (event) {
                is IntegrationUiEvent.Snackbar -> snackbarHostState.showSnackbar(event.message)
                IntegrationUiEvent.OpenHealthPermissionSettings -> {
                    awaitingHealthPermissionSettingsReturn = true
                    healthPermissionSettingsLauncher.openSettings()
                }
            }
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, awaitingHealthPermissionSettingsReturn) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && awaitingHealthPermissionSettingsReturn) {
                awaitingHealthPermissionSettingsReturn = false
                viewModel.checkHealthPermissionsAfterSettingsReturn()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.healthPermissionRequests.collect {
            triggerHealthPermissionRequest = true
        }
    }

    if (triggerHealthPermissionRequest) {
        healthPermissionRequester.LaunchPermissionRequest { granted ->
            triggerHealthPermissionRequest = false
            viewModel.onHealthPermissionResult(granted)
        }
    }

    // ── CSV file saver (triggered when csvContent is set) ────────────────────
    var triggerCsvSave by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.csvContent) {
        if (uiState.csvContent != null) {
            triggerCsvSave = true
        }
    }

    val csvSavedMessage = stringResource(Res.string.integrations_csv_saved)
    val fileReadErrorMessage = stringResource(Res.string.integrations_file_read_error)
    if (triggerCsvSave && uiState.csvContent != null) {
        val filePicker = rememberFilePicker()
        filePicker.LaunchFileSaver(
            fileName = "phoenix_workouts.csv",
            content = uiState.csvContent!!,
            onSaved = { path ->
                triggerCsvSave = false
                viewModel.clearCsvContent()
                if (path != null) {
                    scope.launch {
                        snackbarHostState.showSnackbar(csvSavedMessage)
                    }
                }
            },
        )
    }

    // ── Power-history file saver (issue #1392 `Export power data`) ────────────
    var triggerPowerSave by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.powerExportResult) {
        if (uiState.powerExportResult != null) {
            triggerPowerSave = true
        }
    }

    if (triggerPowerSave && uiState.powerExportResult != null) {
        val filePicker = rememberFilePicker()
        val powerExport = uiState.powerExportResult!!
        filePicker.LaunchFileSaver(
            fileName = powerExport.displayName,
            content = powerExport.content,
            onSaved = { path ->
                triggerPowerSave = false
                viewModel.clearPowerExportContent()
                if (path != null) {
                    scope.launch {
                        snackbarHostState.showSnackbar("Power data saved successfully")
                    }
                }
            },
        )
    }

    // ── CSV file picker (import) ──────────────────────────────────────────────
    var triggerCsvImport by remember { mutableStateOf(false) }

    if (triggerCsvImport) {
        val filePicker = rememberFilePicker()
        filePicker.LaunchCsvFilePicker { uri ->
            triggerCsvImport = false
            if (uri != null) {
                scope.launch {
                    val content = readUriContent(uri)
                    if (content != null) {
                        viewModel.previewCsvImport(content)
                    } else {
                        snackbarHostState.showSnackbar(fileReadErrorMessage)
                    }
                }
            }
        }
    }

    // ── Import preview dialog ─────────────────────────────────────────────────
    uiState.importPreview?.let { preview ->
        PhoenixModalDialogFrame(
            title = stringResource(Res.string.integrations_import_preview),
            onDismiss = { if (!uiState.isImporting) viewModel.cancelImport() },
            dismissOnClickOutside = !uiState.isImporting,
            actions = {
                PhoenixDialogActions(
                    confirmLabel = stringResource(Res.string.integrations_import_count, preview.activities.size),
                    onConfirm = { viewModel.confirmImport() },
                    modifier = Modifier.weight(1f),
                    dismissLabel = stringResource(Res.string.action_cancel),
                    onDismiss = { viewModel.cancelImport() },
                    confirmEnabled = !uiState.isImporting,
                    dismissEnabled = !uiState.isImporting,
                    loading = uiState.isImporting,
                )
            },
        ) {
            Text(stringResource(Res.string.integrations_format, preview.format.name), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(Res.string.integrations_workouts_found, preview.workoutCount), style = MaterialTheme.typography.bodyMedium)
            preview.dateRange?.let { (earliest, latest) ->
                Text(
                    stringResource(
                        Res.string.integrations_date_range,
                        KmpUtils.formatTimestamp(earliest),
                        KmpUtils.formatTimestamp(latest),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            val totalMins = preview.totalDurationSeconds / 60
            if (totalMins > 0) {
                Text(stringResource(Res.string.integrations_total_duration_mins, totalMins), style = MaterialTheme.typography.bodyMedium)
            }
            if (preview.errors.isNotEmpty()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (preview.errors.size == 1) {
                            stringResource(Res.string.integrations_rows_unparsed_one)
                        } else {
                            stringResource(Res.string.integrations_rows_unparsed_other, preview.errors.size)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(Spacing.small),
                    )
                }
            }
        }
    }

    // ── API Key dialogs ───────────────────────────────────────────────────────
    var showHevyApiKeyDialog by remember { mutableStateOf(false) }
    var showLiftosaurApiKeyDialog by remember { mutableStateOf(false) }
    var apiKeyInput by remember { mutableStateOf("") }

    if (showHevyApiKeyDialog) {
        ApiKeyInputDialog(
            title = stringResource(Res.string.integrations_connect_hevy),
            hint = stringResource(Res.string.integrations_hevy_api_key_hint),
            helperNote = stringResource(Res.string.integrations_hevy_api_key_note),
            value = apiKeyInput,
            onValueChange = { apiKeyInput = it },
            onConfirm = {
                viewModel.connectProvider(IntegrationProvider.HEVY, apiKeyInput.trim())
                showHevyApiKeyDialog = false
                apiKeyInput = ""
            },
            onDismiss = {
                showHevyApiKeyDialog = false
                apiKeyInput = ""
            },
        )
    }

    if (showLiftosaurApiKeyDialog) {
        ApiKeyInputDialog(
            title = stringResource(Res.string.integrations_connect_liftosaur),
            hint = stringResource(Res.string.integrations_liftosaur_api_key_hint),
            helperNote = stringResource(Res.string.integrations_liftosaur_api_key_note),
            value = apiKeyInput,
            onValueChange = { apiKeyInput = it },
            onConfirm = {
                viewModel.connectProvider(IntegrationProvider.LIFTOSAUR, apiKeyInput.trim())
                showLiftosaurApiKeyDialog = false
                apiKeyInput = ""
            },
            onDismiss = {
                showLiftosaurApiKeyDialog = false
                apiKeyInput = ""
            },
        )
    }

    // ── Integration disconnect confirmation ───────────────────────────────────
    var disconnectTarget by remember { mutableStateOf<IntegrationProvider?>(null) }
    disconnectTarget?.let { provider ->
        DestructiveConfirmDialog(
            title = stringResource(Res.string.disconnect_integration_title),
            message = stringResource(Res.string.disconnect_integration_message, provider.displayName),
            confirmText = stringResource(Res.string.disconnect),
            onConfirm = {
                viewModel.disconnectProvider(provider)
                disconnectTarget = null
            },
            onDismiss = { disconnectTarget = null },
            icon = Icons.Default.LinkOff,
        )
    }

    // ── Weight unit toggle for CSV export ─────────────────────────────────────
    var csvWeightUnit by remember(weightUnit) { mutableStateOf(weightUnit) }

    // ── Main content ─────────────────────────────────────────────────────────
    PhoenixScreenBackground(modifier) {
        Column(
            modifier = Modifier
                .widthIn(max = PhoenixScreenDefaults.MaxContentWidth)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(PhoenixScreenDefaults.ContentPadding)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing),
        ) {
            // ── Health Apps section ───────────────────────────────────────────
            val healthProvider = if (isIosPlatform) IntegrationProvider.APPLE_HEALTH else IntegrationProvider.GOOGLE_HEALTH
            val healthStatus = uiState.integrationStatuses[healthProvider]
            val healthConnected = healthStatus?.status == ConnectionStatus.CONNECTED
            val healthError = healthStatus?.status == ConnectionStatus.ERROR
            val healthBusy = uiState.operationLoading.any { it.startsWith("${healthProvider.key}:") }
            val latestHealthBodyWeight = uiState.latestHealthBodyWeight
            val latestHealthBodyWeightLabel = latestHealthBodyWeight?.let { measurement ->
                if (weightUnit == WeightUnit.KG) {
                    "${UnitConverter.formatDecimal(measurement.value.toFloat())} ${stringResource(Res.string.label_kg)}"
                } else {
                    "${UnitConverter.formatDecimal(UnitConverter.kgToLb(measurement.value.toFloat()))} ${stringResource(Res.string.label_lbs)}"
                }
            }

            Column {
                PhoenixSectionTitle(stringResource(Res.string.integrations_health_apps))
                PhoenixGroupCard(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    IntegrationHeader(
                        title = stringResource(
                            if (isIosPlatform) Res.string.integrations_apple_health else Res.string.integrations_health_connect,
                        ),
                        dotColor = integrationDotColor(healthConnected, healthError),
                        status = listOfNotNull(
                            latestHealthBodyWeightLabel?.let {
                                stringResource(Res.string.integrations_body_weight_value, it)
                            },
                        ),
                        detail = when {
                            healthError -> healthStatus.errorMessage ?: stringResource(Res.string.integrations_permissions_attention)
                            healthConnected && latestHealthBodyWeightLabel != null ->
                                stringResource(Res.string.integrations_connected_latest_weight, latestHealthBodyWeightLabel)
                            healthConnected -> stringResource(Res.string.hrm_status_connected)
                            else -> stringResource(Res.string.integrations_status_not_connected)
                        },
                        isError = healthError,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(MaterialTheme.shapes.small)
                            .toggleable(
                                value = healthConnected,
                                role = Role.Switch,
                                onValueChange = { enabled ->
                                    viewModel.toggleHealthIntegration(enabled)
                                },
                            )
                            .padding(vertical = Spacing.extraSmall),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(
                                    if (healthConnected) {
                                        Res.string.integrations_health_sync_enabled
                                    } else {
                                        Res.string.integrations_enable_health_sync
                                    },
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            healthStatus?.lastSyncAt?.let {
                                PhoenixMutedText(stringResource(Res.string.integrations_last_sync, KmpUtils.formatTimestamp(it)))
                            }
                        }
                        Switch(checked = healthConnected, onCheckedChange = null)
                    }
                    if (healthError) {
                        PhoenixButton(
                            label = stringResource(Res.string.integrations_retry_permissions),
                            onClick = { viewModel.retryHealthPermissions() },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !healthBusy,
                        )
                    }
                    if (healthConnected || healthError) {
                        PhoenixButton(
                            label = stringResource(Res.string.integrations_sync_previous),
                            onClick = { viewModel.syncPreviousHealthWorkouts() },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !healthBusy,
                            loading = healthBusy,
                        )
                    }
                }
            }

            // ── Workout Trackers section ──────────────────────────────────────
            Column {
                PhoenixSectionTitle(stringResource(Res.string.integrations_workout_trackers))
                Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {

                    // Hevy card
                    val hevyStatus = uiState.integrationStatuses[IntegrationProvider.HEVY]
                    val hevyConnected = hevyStatus?.status == ConnectionStatus.CONNECTED
                    val hevyError = hevyStatus?.status == ConnectionStatus.ERROR
                    val hevyEntitlement = uiState.entitlementStateByProvider[IntegrationProvider.HEVY]
                    val hevyBusy = uiState.operationLoading.any { it.startsWith("${IntegrationProvider.HEVY.key}:") }
                    TrackerCard(
                        title = stringResource(Res.string.integrations_hevy),
                        detail = hevyStatus?.takeIf { hevyError }?.errorMessage?.takeIf { it.isNotBlank() }
                            ?: hevyEntitlement?.upgradeReason
                            ?: hevyStatus?.errorMessage?.takeIf { it.isNotBlank() }
                            ?: hevyEntitlement?.providerPlanName?.let {
                                stringResource(Res.string.integrations_provider_plan, it)
                            }
                            ?: stringResource(Res.string.integrations_hevy_description),
                        connected = hevyConnected,
                        isError = hevyError,
                        busy = hevyBusy,
                        badges = buildList {
                            add(
                                stringResource(
                                    Res.string.integrations_workouts_chip,
                                    uiState.externalActivities.count { it.provider == IntegrationProvider.HEVY },
                                ),
                            )
                            if (EXTERNAL_NON_ACTIVITY_INTEGRATIONS_ENABLED) {
                                add(
                                    stringResource(
                                        Res.string.integrations_routines_chip,
                                        uiState.externalRoutines.count { it.provider == IntegrationProvider.HEVY },
                                    ),
                                )
                                add(
                                    stringResource(
                                        Res.string.integrations_folders_chip,
                                        uiState.externalRoutineFolders.count { it.provider == IntegrationProvider.HEVY },
                                    ),
                                )
                                add(
                                    stringResource(
                                        Res.string.integrations_templates_chip,
                                        uiState.externalExerciseTemplateCountByProvider[IntegrationProvider.HEVY] ?: 0,
                                    ),
                                )
                                add(
                                    stringResource(
                                        Res.string.integrations_measurements_chip,
                                        uiState.externalMeasurements.count { it.provider == IntegrationProvider.HEVY },
                                    ),
                                )
                            }
                        },
                        onSync = { viewModel.syncProvider(IntegrationProvider.HEVY) },
                        onDisconnect = { disconnectTarget = IntegrationProvider.HEVY },
                        onConnect = {
                            apiKeyInput = ""
                            showHevyApiKeyDialog = true
                        },
                    )

                    // Liftosaur card
                    val liftosaurStatus = uiState.integrationStatuses[IntegrationProvider.LIFTOSAUR]
                    val liftosaurConnected = liftosaurStatus?.status == ConnectionStatus.CONNECTED
                    val liftosaurError = liftosaurStatus?.status == ConnectionStatus.ERROR
                    val liftosaurEntitlement = uiState.entitlementStateByProvider[IntegrationProvider.LIFTOSAUR]
                    val liftosaurBusy = uiState.operationLoading.any { it.startsWith("${IntegrationProvider.LIFTOSAUR.key}:") }
                    TrackerCard(
                        title = stringResource(Res.string.integrations_liftosaur),
                        detail = liftosaurStatus?.takeIf { liftosaurError }?.errorMessage?.takeIf { it.isNotBlank() }
                            ?: liftosaurEntitlement?.upgradeReason
                            ?: liftosaurStatus?.errorMessage?.takeIf { it.isNotBlank() }
                            ?: liftosaurEntitlement?.providerPlanName?.let {
                                stringResource(Res.string.integrations_provider_plan, it)
                            }
                            ?: stringResource(Res.string.integrations_liftosaur_description),
                        connected = liftosaurConnected,
                        isError = liftosaurError,
                        busy = liftosaurBusy,
                        badges = buildList {
                            add(
                                stringResource(
                                    Res.string.integrations_workouts_chip,
                                    uiState.externalActivities.count { it.provider == IntegrationProvider.LIFTOSAUR },
                                ),
                            )
                            if (EXTERNAL_NON_ACTIVITY_INTEGRATIONS_ENABLED) {
                                add(
                                    stringResource(
                                        Res.string.integrations_programs_chip,
                                        uiState.externalPrograms.count { it.provider == IntegrationProvider.LIFTOSAUR },
                                    ),
                                )
                                add(
                                    stringResource(
                                        Res.string.integrations_current_chip,
                                        if (uiState.activeProgram != null) 1 else 0,
                                    ),
                                )
                                add(
                                    stringResource(
                                        Res.string.integrations_stats_chip,
                                        uiState.externalProgramStatsByProgramId.size,
                                    ),
                                )
                            }
                        },
                        onSync = { viewModel.syncProvider(IntegrationProvider.LIFTOSAUR) },
                        onDisconnect = { disconnectTarget = IntegrationProvider.LIFTOSAUR },
                        onConnect = {
                            apiKeyInput = ""
                            showLiftosaurApiKeyDialog = true
                        },
                    )

                }
            }

            // Strong / CSV card (no connection state — always available)
            Column {
                PhoenixSectionTitle(stringResource(Res.string.integrations_strong_csv))
                PhoenixGroupCard(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PhoenixMutedText(stringResource(Res.string.integrations_strong_csv_description))

                    val kgUnitLabel = stringResource(Res.string.label_kg)
                    val lbsUnitLabel = stringResource(Res.string.label_lbs)
                    val stackControls = isCompactAccessibilityLayout()
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(Res.string.integrations_export_weight_unit),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        PhoenixSegmentedControl(
                            options = listOf(WeightUnit.KG, WeightUnit.LB),
                            selected = csvWeightUnit,
                            onSelect = { csvWeightUnit = it },
                            label = { unit -> if (unit == WeightUnit.KG) kgUnitLabel else lbsUnitLabel },
                            modifier = if (stackControls) Modifier else Modifier.width(150.dp),
                        )
                    }
<<<<<<< ours

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                        verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                        maxItemsInEachRow = if (stackControls) 1 else 2,
                    ) {
                        PhoenixButton(
                            label = stringResource(Res.string.integrations_export_csv),
                            onClick = { viewModel.exportCsv(csvWeightUnit) },
                            modifier = Modifier.weight(1f),
                            icon = Icons.Default.Upload,
                            enabled = !uiState.isExporting,
                            loading = uiState.isExporting,
=======

                }

                Text(
                    stringResource(Res.string.integrations_export_weight_unit),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val kgUnitLabel = stringResource(Res.string.label_kg)
                val lbsUnitLabel = stringResource(Res.string.label_lbs)
                ResponsiveSegmentedSelector(
                    options = listOf(WeightUnit.KG, WeightUnit.LB),
                    selectedOption = csvWeightUnit,
                    onSelect = { csvWeightUnit = it },
                    labelForOption = { unit -> if (unit == WeightUnit.KG) kgUnitLabel else lbsUnitLabel },
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.small),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedButton(
                        onClick = { viewModel.requestLegacyExport() },
                        enabled = !uiState.isExporting,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        if (uiState.isExporting) {
                            LoadingIndicator(LoadingIndicatorSize.Small)
                        } else {
                            Icon(
                                Icons.Default.Upload,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                stringResource(Res.string.integrations_export_csv),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { triggerCsvImport = true },
                        enabled = !uiState.isImporting,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        if (uiState.isImporting) {
                            LoadingIndicator(LoadingIndicatorSize.Small)
                        } else {
                            Icon(
                                Icons.Default.Download,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                stringResource(Res.string.integrations_import_csv),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                val powerLossExportUi = remember { com.devil.phoenixproject.presentation.powerloss.PowerLossExportUi() }
                OutlinedButton(
                    onClick = { viewModel.exportPowerData() },
                    enabled = !uiState.isPowerExporting && !uiState.isExporting,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    if (uiState.isPowerExporting) {
                        LoadingIndicator(LoadingIndicatorSize.Small)
                    } else {
                        Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(powerLossExportUi.entryLabel, style = MaterialTheme.typography.labelMedium)
                    }
                }
                Text(
                    powerLossExportUi.localDataDisclosure,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                uiState.legacyExportConfirmation?.let { confirmation ->
                    AlertDialog(
                        onDismissRequest = { viewModel.dismissLegacyExportConfirmation() },
                        text = { Text(confirmation.disclosure) },
                        confirmButton = {
                            TextButton(onClick = { viewModel.choosePowerDataExport() }) {
                                Text(confirmation.primaryAction)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { viewModel.exportWithoutPowerDetails(csvWeightUnit) }) {
                                Text(confirmation.secondaryAction)
                            }
                        },
                    )
                }
            }

            // ── External Activities navigation link ───────────────────────────
            ExpressiveCard(
                onClick = onNavigateToExternalData,
                modifier = Modifier.fillMaxWidth(),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(Spacing.medium),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.small),
                ) {
                    SectionHeaderIconBadge(
                        imageVector = Icons.AutoMirrored.Filled.List,
                        contentDescription = null,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(Res.string.integrations_data_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
>>>>>>> theirs
                        )
                        PhoenixButton(
                            label = stringResource(Res.string.integrations_import_csv),
                            onClick = { triggerCsvImport = true },
                            modifier = Modifier.weight(1f),
                            icon = Icons.Default.Download,
                            enabled = !uiState.isImporting,
                            loading = uiState.isImporting,
                        )
                    }
                }
            }

            // ── External Activities navigation link ───────────────────────────
            val count = uiState.externalActivities.size
            PhoenixNavRow(
                title = stringResource(Res.string.integrations_data_title),
                onClick = onNavigateToExternalData,
                detail = when (count) {
                    0 -> stringResource(Res.string.integrations_data_empty_subtitle)
                    1 -> stringResource(Res.string.integrations_data_count_subtitle_one)
                    else -> stringResource(Res.string.integrations_data_count_subtitle_other, count)
                },
                leadingIcon = Icons.AutoMirrored.Filled.List,
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding(),
        )
    }
}

// ─── Shared private components ──────────────────────────────────────────────

@Composable
private fun integrationDotColor(connected: Boolean, error: Boolean): Color = when {
    error -> MaterialTheme.colorScheme.error
    connected -> AccessibilityTheme.colors.success
    else -> MaterialTheme.colorScheme.outline
}

/** Provider name with a status dot, a line of short status facts and a longer description or error. */
@Composable
private fun IntegrationHeader(title: String, dotColor: Color, status: List<String>, detail: String, isError: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        PhoenixStatusDot(dotColor)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            if (status.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    status.forEachIndexed { index, fact ->
                        if (index > 0) PhoenixMutedText("•")
                        PhoenixMutedText(fact)
                    }
                }
            }
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TrackerCard(
    title: String,
    detail: String,
    connected: Boolean,
    isError: Boolean,
    busy: Boolean,
    badges: List<String>,
    onSync: () -> Unit,
    onDisconnect: () -> Unit,
    onConnect: () -> Unit,
) {
    val connection = stringResource(
        if (connected) Res.string.hrm_status_connected else Res.string.integrations_status_not_connected,
    )
    PhoenixGroupCard(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        IntegrationHeader(
            title = title,
            dotColor = integrationDotColor(connected, isError),
            status = listOf(connection) + badges,
            detail = detail,
            isError = isError,
        )
        if (connected) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                maxItemsInEachRow = if (isCompactAccessibilityLayout()) 1 else 2,
            ) {
                PhoenixButton(
                    label = stringResource(Res.string.integrations_action_sync),
                    onClick = onSync,
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.Sync,
                    enabled = !busy,
                    loading = busy,
                )
                PhoenixButton(
                    label = stringResource(Res.string.disconnect),
                    onClick = onDisconnect,
                    modifier = Modifier.weight(1f),
                    style = PhoenixButtonStyle.Destructive,
                )
            }
        } else {
            PhoenixButton(
                label = stringResource(Res.string.hrm_action_connect),
                onClick = onConnect,
                modifier = Modifier.fillMaxWidth(),
                style = PhoenixButtonStyle.Primary,
                height = 56.dp,
            )
        }
    }
}

@Composable
private fun ApiKeyInputDialog(
    title: String,
    hint: String,
    helperNote: String,
    value: String,
    onValueChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    var showApiKey by remember { mutableStateOf(false) }

    PhoenixModalDialogFrame(
        title = title,
        onDismiss = onDismiss,
        confirmLabel = stringResource(Res.string.hrm_action_connect),
        onConfirm = onConfirm,
        dismissLabel = stringResource(Res.string.action_cancel),
        confirmEnabled = value.isNotBlank(),
    ) {
        Text(
            text = helperNote,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(hint) },
            singleLine = true,
            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
            ),
            trailingIcon = {
                IconButton(
                    onClick = { showApiKey = !showApiKey },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = stringResource(
                            if (showApiKey) {
                                Res.string.integrations_cd_hide_api_key
                            } else {
                                Res.string.integrations_cd_show_api_key
                            },
                        ),
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small,
        )
    }
}
