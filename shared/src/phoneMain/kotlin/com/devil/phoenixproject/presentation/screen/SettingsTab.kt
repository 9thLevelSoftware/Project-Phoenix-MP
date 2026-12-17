package com.devil.phoenixproject.presentation.screen

import com.devil.phoenixproject.presentation.components.phoenixTextFieldColors
import com.devil.phoenixproject.presentation.components.PhoenixSegmentedControl
import com.devil.phoenixproject.presentation.components.PhoenixSectionTitle
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.PhoenixNavRow
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixGroupCard
import com.devil.phoenixproject.presentation.components.PhoenixDialogButtonStyle
import com.devil.phoenixproject.presentation.components.PhoenixDialogButton
import com.devil.phoenixproject.presentation.components.PhoenixButtonStyle
import com.devil.phoenixproject.presentation.components.PhoenixButton
import com.devil.phoenixproject.presentation.components.PhoenixActionShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import com.devil.phoenixproject.presentation.components.LoadingIndicator
import com.devil.phoenixproject.presentation.components.LoadingIndicatorSize
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.UserProfile
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.util.rethrowIfCancellation
import com.devil.phoenixproject.data.sync.SyncTriggerManager
import com.devil.phoenixproject.domain.model.BleCompatibilitySetting
import com.devil.phoenixproject.domain.model.WeightTextScale
import com.devil.phoenixproject.presentation.components.DestructiveConfirmDialog
import com.devil.phoenixproject.presentation.components.GarminControlsSettingsCard
import com.devil.phoenixproject.presentation.components.HrmSensorSettingsCard
import com.devil.phoenixproject.presentation.components.PhoenixModalDialogFrame
import com.devil.phoenixproject.presentation.components.TelemetryCleanupSheet
import com.devil.phoenixproject.data.maintenance.TelemetryCompactionService
import com.devil.phoenixproject.data.maintenance.WorkoutSessionGuardBinding
import com.devil.phoenixproject.data.preferences.PreferencesManager
import com.devil.phoenixproject.data.preferences.RoutineEffortMode
import com.devil.phoenixproject.data.repository.ActiveProfileContext
import projectphoenix.shared.generated.resources.settings_routine_effort
import projectphoenix.shared.generated.resources.settings_routine_effort_after_set
import projectphoenix.shared.generated.resources.settings_routine_effort_at_end
import projectphoenix.shared.generated.resources.settings_routine_effort_description
import com.devil.phoenixproject.presentation.manager.TelemetryCleanupController
import com.devil.phoenixproject.presentation.manager.TelemetryCleanupUiState
import com.devil.phoenixproject.presentation.components.ProfileRecoverySettingsSection
import com.devil.phoenixproject.presentation.components.ResponsiveSegmentedSelector
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.WindowWidthSizeClass
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.ui.theme.*
import com.devil.phoenixproject.util.BackupDestination
import com.devil.phoenixproject.util.BackupProgress
import com.devil.phoenixproject.util.BackupStats
import com.devil.phoenixproject.util.DataBackupManager
import com.devil.phoenixproject.util.DeviceInfo
import com.devil.phoenixproject.util.ImportResult
import com.devil.phoenixproject.isIosPlatform
import com.devil.phoenixproject.util.autoBackupLocationNote
import com.devil.phoenixproject.util.canOpenBackupFolder
import com.devil.phoenixproject.util.defaultBackupLocationLabel
import com.devil.phoenixproject.util.rememberBackupLocationPicker
import com.devil.phoenixproject.util.rememberFilePicker
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.telemetry_cleanup_backup_switch_title
import projectphoenix.shared.generated.resources.telemetry_cleanup_row_subtitle
import projectphoenix.shared.generated.resources.telemetry_cleanup_row_title
import projectphoenix.shared.generated.resources.settings_exercise_demos_photos_note
import projectphoenix.shared.generated.resources.action_cancel
import projectphoenix.shared.generated.resources.action_ok
import projectphoenix.shared.generated.resources.delete_all
import projectphoenix.shared.generated.resources.delete_all_workouts_message
import projectphoenix.shared.generated.resources.delete_all_workouts_title
import projectphoenix.shared.generated.resources.action_save
import projectphoenix.shared.generated.resources.action_share
import projectphoenix.shared.generated.resources.backup_all_data
import projectphoenix.shared.generated.resources.backup_description
import projectphoenix.shared.generated.resources.backup_success
import projectphoenix.shared.generated.resources.diagnostics_title
import projectphoenix.shared.generated.resources.import_completed
import projectphoenix.shared.generated.resources.label_please_wait
import projectphoenix.shared.generated.resources.language_dutch
import projectphoenix.shared.generated.resources.language_english
import projectphoenix.shared.generated.resources.backup_all_data
import projectphoenix.shared.generated.resources.label_error
import projectphoenix.shared.generated.resources.language_french
import projectphoenix.shared.generated.resources.language_italian
import projectphoenix.shared.generated.resources.language_system_default
import projectphoenix.shared.generated.resources.restore_from_backup
import projectphoenix.shared.generated.resources.settings_app_info_description
import projectphoenix.shared.generated.resources.settings_auto_backup_description
import projectphoenix.shared.generated.resources.settings_auto_backup_description_with_location
import projectphoenix.shared.generated.resources.settings_auto_backup_title
import projectphoenix.shared.generated.resources.settings_backup_complete
import projectphoenix.shared.generated.resources.settings_backup_file_one
import projectphoenix.shared.generated.resources.settings_backup_file_other
import projectphoenix.shared.generated.resources.settings_backup_location
import projectphoenix.shared.generated.resources.settings_backup_location_default
import projectphoenix.shared.generated.resources.settings_change_location
import projectphoenix.shared.generated.resources.settings_cloud_sync_description
import projectphoenix.shared.generated.resources.settings_connection_logs
import projectphoenix.shared.generated.resources.settings_connection_logs_description
import projectphoenix.shared.generated.resources.settings_creating_backup
import projectphoenix.shared.generated.resources.settings_data_management
import projectphoenix.shared.generated.resources.settings_delete_all_workouts
import projectphoenix.shared.generated.resources.settings_developer_tools
import projectphoenix.shared.generated.resources.settings_donate_description
import projectphoenix.shared.generated.resources.settings_import_failed_detail
import projectphoenix.shared.generated.resources.settings_include_raw_telemetry_description
import projectphoenix.shared.generated.resources.settings_include_raw_telemetry_title
import projectphoenix.shared.generated.resources.settings_integrations
import projectphoenix.shared.generated.resources.settings_integrations_description
import projectphoenix.shared.generated.resources.settings_language_ios_restart_hint
import projectphoenix.shared.generated.resources.settings_like_work
import projectphoenix.shared.generated.resources.settings_link_portal_account
import projectphoenix.shared.generated.resources.settings_open_backup_folder
import projectphoenix.shared.generated.resources.settings_reset_to_default
import projectphoenix.shared.generated.resources.settings_restore_already_present
import projectphoenix.shared.generated.resources.settings_restore_complete
import projectphoenix.shared.generated.resources.settings_restore_failed
import projectphoenix.shared.generated.resources.settings_restore_imported
import projectphoenix.shared.generated.resources.settings_restore_incomplete
import projectphoenix.shared.generated.resources.settings_restore_incomplete_detail_one
import projectphoenix.shared.generated.resources.settings_restore_incomplete_detail_other
import projectphoenix.shared.generated.resources.settings_restore_repaired_references
import projectphoenix.shared.generated.resources.settings_restoring_data
import projectphoenix.shared.generated.resources.settings_test_sounds
import projectphoenix.shared.generated.resources.settings_test_sounds_description
import projectphoenix.shared.generated.resources.settings_unknown_database_error
import projectphoenix.shared.generated.resources.settings_unknown_error
import projectphoenix.shared.generated.resources.language_german
import projectphoenix.shared.generated.resources.language_spanish
import projectphoenix.shared.generated.resources.restore_description
import projectphoenix.shared.generated.resources.restore_from_backup
import projectphoenix.shared.generated.resources.select_file
import projectphoenix.shared.generated.resources.settings_appearance
import projectphoenix.shared.generated.resources.settings_ble_compat_auto
import projectphoenix.shared.generated.resources.settings_ble_compat_description
import projectphoenix.shared.generated.resources.settings_ble_compat_description_affected
import projectphoenix.shared.generated.resources.settings_ble_compat_off
import projectphoenix.shared.generated.resources.settings_ble_compat_on
import projectphoenix.shared.generated.resources.settings_ble_compat_reconnect_hint
import projectphoenix.shared.generated.resources.settings_ble_compat_title
import projectphoenix.shared.generated.resources.settings_cloud_sync
import projectphoenix.shared.generated.resources.settings_sync_error_tap_to_dismiss
import projectphoenix.shared.generated.resources.settings_dynamic_color
import projectphoenix.shared.generated.resources.settings_dynamic_color_description
import projectphoenix.shared.generated.resources.settings_language
import projectphoenix.shared.generated.resources.settings_language_help
import projectphoenix.shared.generated.resources.settings_machine_diagnostics_description
import projectphoenix.shared.generated.resources.settings_refresh_wger_catalog
import projectphoenix.shared.generated.resources.settings_refresh_wger_catalog_description
import projectphoenix.shared.generated.resources.settings_refresh_wger_catalog_error
import projectphoenix.shared.generated.resources.settings_refresh_wger_catalog_in_progress
import projectphoenix.shared.generated.resources.settings_refresh_wger_catalog_success
import projectphoenix.shared.generated.resources.settings_show_exercise_videos
import projectphoenix.shared.generated.resources.settings_show_exercise_videos_description
import projectphoenix.shared.generated.resources.settings_theme_dark
import projectphoenix.shared.generated.resources.settings_theme_light
import projectphoenix.shared.generated.resources.settings_theme_mode
import projectphoenix.shared.generated.resources.settings_theme_mode_description
import projectphoenix.shared.generated.resources.settings_theme_system
import projectphoenix.shared.generated.resources.settings_title
import projectphoenix.shared.generated.resources.settings_video_behavior
import projectphoenix.shared.generated.resources.settings_version
import projectphoenix.shared.generated.resources.settings_weight_text_size
import projectphoenix.shared.generated.resources.settings_weight_text_size_extra_large
import projectphoenix.shared.generated.resources.settings_weight_text_size_large
import projectphoenix.shared.generated.resources.settings_weight_text_size_standard

@Composable
private fun ThemeModeSelector(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
) {
    val systemLabel = stringResource(Res.string.settings_theme_system)
    val lightLabel = stringResource(Res.string.settings_theme_light)
    val darkLabel = stringResource(Res.string.settings_theme_dark)
    val modeLabels = mapOf(
        ThemeMode.SYSTEM to systemLabel,
        ThemeMode.LIGHT to lightLabel,
        ThemeMode.DARK to darkLabel,
    )

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
        Column {
            SettingTitle(stringResource(Res.string.settings_theme_mode))
            PhoenixMutedText(stringResource(Res.string.settings_theme_mode_description))
        }
        ResponsiveSegmentedSelector(
            options = listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK),
            selectedOption = themeMode,
            onSelect = onThemeModeChange,
            labelForOption = { modeLabels.getValue(it) },
        )
    }
}

/**
 * Issue #1367 SD7: Workout control size selection (Standard / Large / Extra large).
 *
 * SD7: native selected-state radio rows (whole row selectable, >=48dp bounds, child
 * radio with a null callback so the announcement is not duplicated) for compact-width
 * and large-text layouts; a horizontal segmented selection only where the three labels
 * fit without truncation.
 */
@Composable
private fun WeightTextSizeSelector(
    weightTextScale: WeightTextScale,
    onWeightTextScaleChange: (WeightTextScale) -> Unit,
) {
    val options = listOf(
        WeightTextScale.STANDARD to stringResource(Res.string.settings_weight_text_size_standard),
        WeightTextScale.LARGE to stringResource(Res.string.settings_weight_text_size_large),
        WeightTextScale.EXTRA_LARGE to stringResource(Res.string.settings_weight_text_size_extra_large),
    )
    val useRadioRows = isCompactAccessibilityLayout() ||
        LocalWindowSizeClass.current.widthSizeClass == WindowWidthSizeClass.Compact

    Column(modifier = Modifier.fillMaxWidth()) {
        SettingTitle(stringResource(Res.string.settings_weight_text_size))
        Spacer(modifier = Modifier.height(Spacing.small))

        if (useRadioRows) {
            options.forEach { (option, label) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .toggleable(
                            value = weightTextScale == option,
                            role = Role.RadioButton,
                            onValueChange = { onWeightTextScaleChange(option) },
                        )
                        .padding(horizontal = Spacing.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = weightTextScale == option,
                        onClick = null, // selection is handled by the row (no duplicate announcement)
                    )
                    Spacer(modifier = Modifier.width(Spacing.small))
                    Text(label, style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            PhoenixSegmentedControl(
                options = options.map { it.first },
                selected = weightTextScale,
                onSelect = onWeightTextScaleChange,
                label = { option -> options.first { it.first == option }.second },
            )
        }
    }
}

@Composable
private fun SettingTitle(text: String, color: Color = MaterialTheme.colorScheme.onSurface) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = color,
    )
}

/** A titled block of the settings list: rows and groups under a Home section title. */
@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        PhoenixSectionTitle(title)
        Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing), content = content)
    }
}

@Composable
private fun GlobalSettingsSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            SettingTitle(title)
            PhoenixMutedText(description)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Backup and Restore side by side; stacked when text is large or the window is cramped. */
@Composable
private fun BackupActionPair(enabled: Boolean, onBackup: () -> Unit, onRestore: () -> Unit) {
    val backup: @Composable (Modifier) -> Unit = { modifier ->
        PhoenixButton(
            label = stringResource(Res.string.backup_all_data),
            onClick = onBackup,
            enabled = enabled,
            icon = Icons.Default.CloudUpload,
            height = 60.dp,
            modifier = modifier,
        )
    }
    val restore: @Composable (Modifier) -> Unit = { modifier ->
        PhoenixButton(
            label = stringResource(Res.string.restore_from_backup),
            onClick = onRestore,
            enabled = enabled,
            icon = Icons.Default.CloudDownload,
            height = 60.dp,
            modifier = modifier,
        )
    }
    if (isCompactAccessibilityLayout()) {
        Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
            backup(Modifier.fillMaxWidth())
            restore(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = Modifier.height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
        ) {
            backup(Modifier.weight(1f).fillMaxHeight())
            restore(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
fun SettingsTab(
    enableVideoPlayback: Boolean,
    themeMode: ThemeMode,
    dynamicColorAvailable: Boolean,
    dynamicColorEnabled: Boolean,
    onEnableVideoPlaybackChange: (Boolean) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDynamicColorEnabledChange: (Boolean) -> Unit,
    onDeleteAllWorkouts: (String) -> Unit,
    onNavigateToConnectionLogs: () -> Unit,
    onNavigateToDiagnostics: () -> Unit,
    onNavigateToLinkAccount: () -> Unit,
    onNavigateToIntegrations: () -> Unit,
    onSetTitle: (String) -> Unit,
    onTestSounds: () -> Unit,
    bleCompatibilityMode: BleCompatibilitySetting,
    onBleCompatibilityModeChange: (BleCompatibilitySetting) -> Unit,
    autoBackupEnabled: Boolean,
    onAutoBackupEnabledChange: (Boolean) -> Unit,
    includeRawTelemetryInBackups: Boolean,
    onIncludeRawTelemetryInBackupsChange: (Boolean) -> Unit,
    backupStats: BackupStats?,
    onOpenBackupFolder: () -> Unit,
    backupDestination: BackupDestination,
    onBackupDestinationChange: (BackupDestination) -> Unit,
    selectedLanguage: String,
    onLanguageChange: (String) -> Unit,
    weightTextScale: WeightTextScale,
    onWeightTextScaleChange: (WeightTextScale) -> Unit,
    routineEffortSelection: Pair<String, RoutineEffortMode>? = null,
    onRoutineEffortModeChange: (String, RoutineEffortMode) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    onBackupSaved: () -> Unit = {},
) {
    var deleteAllTarget by remember { mutableStateOf<UserProfile?>(null) }
    // Backup/Restore state
    var showBackupDialog by remember { mutableStateOf(false) }
    var showRestoreDialog by remember { mutableStateOf(false) }
    var backupInProgress by remember { mutableStateOf(false) }
    var restoreInProgress by remember { mutableStateOf(false) }
    var backupProgress by remember { mutableStateOf<BackupProgress?>(null) }
    var backupResult by remember { mutableStateOf<String?>(null) }
    var backupError by remember { mutableStateOf<String?>(null) }
    var restoreResult by remember { mutableStateOf<ImportResult?>(null) }
    var showResultDialog by remember { mutableStateOf(false) }
    var launchFilePicker by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Inject DataBackupManager for manual backup/restore operations
    val backupManager: DataBackupManager = koinInject()
    // Issue #1425: telemetry compaction is orchestrated here (I7), DataBackupManager stays untouched.
    val telemetryCompactionService: TelemetryCompactionService = koinInject()
    val preferencesManager: PreferencesManager = koinInject()
    var showCleanupSheet by remember { mutableStateOf(false) }
    var cleanUpTelemetryBeforeBackup by remember(showBackupDialog) {
        mutableStateOf(preferencesManager.cleanUpTelemetryBeforeBackup())
    }
    val cleanupController = remember(scope) {
        TelemetryCleanupController(
            service = telemetryCompactionService,
            workoutSessionGuard = { WorkoutSessionGuardBinding.isInWorkoutSession() },
            isBackupRunning = { backupInProgress || restoreInProgress },
            scope = scope,
        )
    }
    val cleanupState by cleanupController.state.collectAsState()
    val cleanupRunning = cleanupState is TelemetryCleanupUiState.Cleaning
    val exerciseRepository: ExerciseRepository = koinInject()
    val userProfileRepository: UserProfileRepository = koinInject()
    val activeProfile by userProfileRepository.activeProfile.collectAsState()
    val profileContext by userProfileRepository.activeProfileContext.collectAsState()
    var wgerRefreshInProgress by remember { mutableStateOf(false) }
    var wgerRefreshMessage by remember { mutableStateOf<String?>(null) }
    // Inject SyncTriggerManager for sync error indicator
    val syncTriggerManager: SyncTriggerManager = koinInject()
    val hasSyncError by syncTriggerManager.hasPersistentError.collectAsState()

    // Set global title
    val settingsTitle = stringResource(Res.string.settings_title)
    LaunchedEffect(settingsTitle) {
        onSetTitle(settingsTitle)
    }

    PhoenixScreenBackground(modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
        Column(
            modifier = Modifier
                .widthIn(max = PhoenixScreenDefaults.MaxContentWidth)
                .fillMaxWidth()
                .padding(PhoenixScreenDefaults.ContentPadding),
            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing),
        ) {
            // Header removed for global scaffold integration

            ProfileRecoverySettingsSection()

            // Support row (top of settings for visibility)
            val uriHandler = LocalUriHandler.current
            PhoenixNavRow(
                title = stringResource(Res.string.settings_like_work),
                detail = stringResource(Res.string.settings_donate_description) + "\nko-fi.com/phoenixredux",
                leadingIcon = Icons.Default.Favorite,
                leadingTint = MaterialTheme.colorScheme.primary,
                endIcon = Icons.AutoMirrored.Filled.OpenInNew,
                onClick = { runCatching { uriHandler.openUri("https://ko-fi.com/phoenixredux") } },
            )

            // Cloud Sync Section
            SettingsSection(stringResource(Res.string.settings_cloud_sync)) {
                PhoenixNavRow(
                    title = stringResource(Res.string.settings_link_portal_account),
                    detail = stringResource(Res.string.settings_cloud_sync_description),
                    leadingIcon = Icons.Default.Sync,
                    onClick = onNavigateToLinkAccount,
                )

                if (hasSyncError) {
                    PhoenixNavRow(
                        title = stringResource(Res.string.settings_sync_error_tap_to_dismiss),
                        leadingIcon = Icons.Default.Warning,
                        endIcon = null,
                        destructive = true,
                        // Issue #528: allow the user to dismiss a stale persistent error
                        // (e.g. PERMANENT/AUTH or pre-fix backoff latch). The trigger
                        // manager resets its backoff and consecutive-failure state so the
                        // next foreground / workout-completed trigger can run clean. The
                        // user can still retry through the Link Portal Account row.
                        onClick = { syncTriggerManager.clearError() },
                    )
                }

                PhoenixNavRow(
                    title = stringResource(Res.string.settings_integrations),
                    detail = stringResource(Res.string.settings_integrations_description),
                    leadingIcon = Icons.Default.Extension,
                    onClick = onNavigateToIntegrations,
                )
            }

            (profileContext as? ActiveProfileContext.Ready)?.takeIf {
                it.profile.id == routineEffortSelection?.first
            }?.let { ready ->
                SettingsSection(stringResource(Res.string.settings_routine_effort)) {
                    PhoenixGroupCard {
                        PhoenixMutedText(stringResource(Res.string.settings_routine_effort_description))
                        val options = listOf(
                            RoutineEffortMode.AFTER_EACH_SET to stringResource(Res.string.settings_routine_effort_after_set),
                            RoutineEffortMode.AT_END to stringResource(Res.string.settings_routine_effort_at_end),
                        )
                        options.forEach { (option, label) ->
                            Row(
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                    .toggleable(value = routineEffortSelection?.second == option, role = Role.RadioButton,
                                        onValueChange = { onRoutineEffortModeChange(ready.profile.id, option) })
                                    .padding(horizontal = Spacing.small),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = routineEffortSelection?.second == option, onClick = null)
                                Spacer(modifier = Modifier.width(Spacing.small))
                                Text(label, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }

            // Appearance Section
            SettingsSection(stringResource(Res.string.settings_appearance)) {
                PhoenixGroupCard(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing)) {
                    ThemeModeSelector(
                        themeMode = themeMode,
                        onThemeModeChange = onThemeModeChange,
                    )

                    // Issue #1367 SD8: Weight text size sits after Theme and before Dynamic color.
                    WeightTextSizeSelector(
                        weightTextScale = weightTextScale,
                        onWeightTextScaleChange = onWeightTextScaleChange,
                    )

                    if (dynamicColorAvailable) {
                        GlobalSettingsSwitchRow(
                            title = stringResource(Res.string.settings_dynamic_color),
                            description = stringResource(Res.string.settings_dynamic_color_description),
                            checked = dynamicColorEnabled,
                            onCheckedChange = onDynamicColorEnabledChange,
                        )
                    }
                }
            }

            // Language Section
            SettingsSection(stringResource(Res.string.settings_language)) {
                // Language selection dropdown
                val languageOptions = listOf(
                    "" to stringResource(Res.string.language_system_default),
                    "en" to stringResource(Res.string.language_english),
                    "nl" to stringResource(Res.string.language_dutch),
                    "de" to stringResource(Res.string.language_german),
                    "es" to stringResource(Res.string.language_spanish),
                    "fr" to stringResource(Res.string.language_french),
                    "it" to stringResource(Res.string.language_italian),
                )
                val selectedLabel = languageOptions.firstOrNull { it.first == selectedLanguage }?.second
                    ?: languageOptions.first().second
                var languageExpanded by remember { mutableStateOf(false) }
                var iosLanguageRestartRequired by remember { mutableStateOf(false) }

                @OptIn(ExperimentalMaterial3Api::class)
                ExposedDropdownMenuBox(
                    expanded = languageExpanded,
                    onExpandedChange = { languageExpanded = !languageExpanded },
                ) {
                    OutlinedTextField(
                        value = selectedLabel,
                        onValueChange = {},
                        readOnly = true,
                        leadingIcon = { Icon(Icons.Default.Language, contentDescription = null) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = languageExpanded) },
                        shape = PhoenixActionShape,
                        colors = phoenixTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                    )
                    ExposedDropdownMenu(
                        expanded = languageExpanded,
                        onDismissRequest = { languageExpanded = false },
                    ) {
                        languageOptions.forEach { (code, label) ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                },
                                onClick = {
                                    if (isIosPlatform && code != selectedLanguage) {
                                        iosLanguageRestartRequired = true
                                    }
                                    onLanguageChange(code)
                                    languageExpanded = false
                                },
                                contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                            )
                        }
                    }
                }

                if (isIosPlatform) {
                    Text(
                        stringResource(Res.string.settings_language_ios_restart_hint),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (iosLanguageRestartRequired) FontWeight.Medium else FontWeight.Normal,
                        color = if (iosLanguageRestartRequired) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) {
                            runCatching {
                                uriHandler.openUri("https://github.com/9thLevelSoftware/Project-Phoenix-MP/issues")
                            }
                        },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        stringResource(Res.string.settings_language_help),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 14.dp),
                    )
                }
            }

            SettingsSection(stringResource(Res.string.settings_video_behavior)) {
                PhoenixGroupCard {
                    GlobalSettingsSwitchRow(
                        title = stringResource(Res.string.settings_show_exercise_videos),
                        description = stringResource(
                            Res.string.settings_show_exercise_videos_description,
                        ),
                        checked = enableVideoPlayback,
                        onCheckedChange = onEnableVideoPlaybackChange,
                    )
                    // Issue #1358 (SD10/SD15): Exercise Demos also gates photos attached to
                    // custom exercises — no new preference key is introduced.
                    PhoenixMutedText(stringResource(Res.string.settings_exercise_demos_photos_note))
                }
                PhoenixNavRow(
                    title = if (wgerRefreshInProgress) {
                        stringResource(Res.string.settings_refresh_wger_catalog_in_progress)
                    } else {
                        stringResource(Res.string.settings_refresh_wger_catalog)
                    },
                    detail = stringResource(Res.string.settings_refresh_wger_catalog_description),
                    leadingIcon = Icons.Default.Refresh,
                    endIcon = null,
                    enabled = !wgerRefreshInProgress,
                    onClick = {
                        if (wgerRefreshInProgress) return@PhoenixNavRow
                        scope.launch {
                            wgerRefreshInProgress = true
                            wgerRefreshMessage = null
                            val result = exerciseRepository.updateFromWger()
                            wgerRefreshInProgress = false
                            wgerRefreshMessage = result.fold(
                                onSuccess = { count ->
                                    getString(Res.string.settings_refresh_wger_catalog_success, count)
                                },
                                onFailure = { getString(Res.string.settings_refresh_wger_catalog_error) },
                            )
                        }
                    },
                )
                wgerRefreshMessage?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            // Data Management Section
            SettingsSection(stringResource(Res.string.settings_data_management)) {
                BackupActionPair(
                    enabled = !cleanupRunning,
                    onBackup = { showBackupDialog = true },
                    onRestore = { showRestoreDialog = true },
                )

                PhoenixGroupCard {
                    GlobalSettingsSwitchRow(
                        title = stringResource(Res.string.settings_auto_backup_title),
                        description = autoBackupLocationNote?.let {
                            stringResource(Res.string.settings_auto_backup_description_with_location, it)
                        } ?: stringResource(Res.string.settings_auto_backup_description),
                        checked = autoBackupEnabled,
                        onCheckedChange = onAutoBackupEnabledChange,
                    )

                    // Raw telemetry is out of backups unless opted in (F-033)
                    GlobalSettingsSwitchRow(
                        title = stringResource(Res.string.settings_include_raw_telemetry_title),
                        description = stringResource(Res.string.settings_include_raw_telemetry_description),
                        checked = includeRawTelemetryInBackups,
                        onCheckedChange = onIncludeRawTelemetryInBackupsChange,
                    )
                }

                // Backup Location selector (Phase 42)
                var showLocationPicker by remember { mutableStateOf(false) }
                val locationName = when (backupDestination) {
                    is BackupDestination.Default -> stringResource(
                        Res.string.settings_backup_location_default,
                        defaultBackupLocationLabel,
                    )
                    is BackupDestination.Custom -> backupDestination.displayName
                }
                // File count and total size share the row with the location.
                val statsText = backupStats?.takeIf { it.fileCount > 0 }?.let { stats ->
                    val count = if (stats.fileCount == 1) {
                        stringResource(Res.string.settings_backup_file_one)
                    } else {
                        stringResource(Res.string.settings_backup_file_other, stats.fileCount)
                    }
                    "$count • ${stats.formattedSize}"
                }
                val changeLocationLabel = stringResource(Res.string.settings_change_location)
                PhoenixNavRow(
                    title = stringResource(Res.string.settings_backup_location),
                    detail = listOfNotNull(locationName, statsText).joinToString("\n"),
                    leadingIcon = Icons.Default.FolderOpen,
                    onClick = { showLocationPicker = true },
                    modifier = Modifier.semantics { onClick(label = changeLocationLabel, action = null) },
                )
                if (backupDestination.isCustom) {
                    PhoenixNavRow(
                        title = stringResource(Res.string.settings_reset_to_default),
                        leadingIcon = Icons.Default.Refresh,
                        endIcon = null,
                        onClick = { onBackupDestinationChange(BackupDestination.Default) },
                    )
                }

                // Directory picker launcher
                if (showLocationPicker) {
                    val locationPicker = rememberBackupLocationPicker()
                    locationPicker.LaunchDirectoryPicker { destination ->
                        showLocationPicker = false
                        destination?.let { onBackupDestinationChange(it) }
                    }
                }

                if (canOpenBackupFolder) {
                    PhoenixNavRow(
                        title = stringResource(Res.string.settings_open_backup_folder),
                        leadingIcon = Icons.Default.FolderOpen,
                        onClick = onOpenBackupFolder,
                    )
                }

                // Issue #1425: manual retroactive telemetry compaction entry point (D5: the row
                // is disabled during backup/restore; backup/restore is disabled while cleaning).
                PhoenixNavRow(
                    title = stringResource(Res.string.telemetry_cleanup_row_title),
                    detail = stringResource(Res.string.telemetry_cleanup_row_subtitle),
                    leadingIcon = Icons.Default.DeleteForever,
                    enabled = !backupInProgress && !restoreInProgress && !cleanupRunning,
                    onClick = {
                        showCleanupSheet = true
                        cleanupController.open()
                    },
                )

                PhoenixButton(
                    label = stringResource(Res.string.settings_delete_all_workouts),
                    onClick = { deleteAllTarget = activeProfile },
                    enabled = activeProfile != null,
                    style = PhoenixButtonStyle.Destructive,
                    icon = Icons.Default.Delete,
                    height = 56.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            deleteAllTarget?.let { targetProfile ->
                DestructiveConfirmDialog(
                    title = stringResource(Res.string.delete_all_workouts_title),
                    message = stringResource(Res.string.delete_all_workouts_message, targetProfile.name),
                    confirmText = stringResource(Res.string.delete_all),
                    onConfirm = {
                        onDeleteAllWorkouts(targetProfile.id)
                        deleteAllTarget = null
                    },
                    onDismiss = { deleteAllTarget = null },
                )
            }

            // HRM Heart Rate & Telemetry Sensor
            HrmSensorSettingsCard()

            // Garmin controls are separate from the HRM sensor.
            GarminControlsSettingsCard()

            // Developer Tools Section
            SettingsSection(stringResource(Res.string.settings_developer_tools)) {
                InnodigymP1DiagnosticsRow()
                PhoenixNavRow(
                    title = stringResource(Res.string.diagnostics_title),
                    detail = stringResource(Res.string.settings_machine_diagnostics_description),
                    leadingIcon = Icons.Default.BugReport,
                    onClick = onNavigateToDiagnostics,
                )
                PhoenixNavRow(
                    title = stringResource(Res.string.settings_connection_logs),
                    detail = stringResource(Res.string.settings_connection_logs_description),
                    leadingIcon = Icons.Default.Timeline,
                    onClick = onNavigateToConnectionLogs,
                )
                PhoenixNavRow(
                    title = stringResource(Res.string.settings_test_sounds),
                    detail = stringResource(Res.string.settings_test_sounds_description),
                    leadingIcon = Icons.Default.MusicNote,
                    onClick = onTestSounds,
                )

                // Issue #333: BLE small-MTU compatibility path (fixes BCM4389 Pixel
                // GATT_ERROR(133) disconnect at workout start)
                PhoenixGroupCard {
                    SettingTitle(stringResource(Res.string.settings_ble_compat_title))
                    PhoenixMutedText(
                        stringResource(
                            if (DeviceInfo.isBcm4389Pixel()) {
                                Res.string.settings_ble_compat_description_affected
                            } else {
                                Res.string.settings_ble_compat_description
                            },
                        ),
                    )
                    val bleAutoLabel = stringResource(Res.string.settings_ble_compat_auto)
                    val bleOnLabel = stringResource(Res.string.settings_ble_compat_on)
                    val bleOffLabel = stringResource(Res.string.settings_ble_compat_off)
                    val bleLabels = mapOf(
                        BleCompatibilitySetting.AUTO to bleAutoLabel,
                        BleCompatibilitySetting.ON to bleOnLabel,
                        BleCompatibilitySetting.OFF to bleOffLabel,
                    )
                    ResponsiveSegmentedSelector(
                        options = listOf(
                            BleCompatibilitySetting.AUTO,
                            BleCompatibilitySetting.ON,
                            BleCompatibilitySetting.OFF,
                        ),
                        selectedOption = bleCompatibilityMode,
                        onSelect = onBleCompatibilityModeChange,
                        labelForOption = { bleLabels.getValue(it) },
                    )
                    PhoenixMutedText(stringResource(Res.string.settings_ble_compat_reconnect_hint))
                }
            }

            // App version and description
            Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                PhoenixMutedText(
                    stringResource(Res.string.settings_version, DeviceInfo.appVersionName),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                PhoenixMutedText(
                    stringResource(Res.string.settings_app_info_description),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        }
    }

    // Issue #1425: Telemetry storage cleanup sheet (D1 modal frame)
    if (showCleanupSheet) {
        TelemetryCleanupSheet(
            state = cleanupState,
            includeRawTelemetryInBackups = includeRawTelemetryInBackups,
            onCleanUp = cleanupController::cleanUp,
            onStopAfterSet = cleanupController::stopAfterThisSet,
            onClose = {
                showCleanupSheet = false
                cleanupController.dismiss()
            },
        )
    }

    // Backup confirmation dialog
    if (showBackupDialog) {
        PhoenixModalDialogFrame(
            title = stringResource(Res.string.backup_all_data),
            onDismiss = { showBackupDialog = false },
            confirmLabel = stringResource(Res.string.action_save),
            dismissLabel = stringResource(Res.string.action_cancel),
            onConfirm = {
                showBackupDialog = false
                backupInProgress = true
                scope.launch {
                    try {
                        // I7 / signoff #5: pre-backup cleanup runs before Save and Share; a
                        // cleanup failure never blocks the backup (runBeforeManualBackup swallows).
                        if (includeRawTelemetryInBackups && cleanUpTelemetryBeforeBackup) {
                            cleanupController.runBeforeManualBackup()
                        }
                        val result = backupManager.exportToFile { progress ->
                            backupProgress = progress
                        }
                        result.onSuccess { path ->
                            backupResult = path
                            onBackupSaved()
                            showResultDialog = true
                        }.onFailure { error ->
                            backupError = error.message ?: getString(Res.string.settings_unknown_error)
                            showResultDialog = true
                        }
                    } catch (e: Exception) {
                        e.rethrowIfCancellation()
                        backupError = e.message ?: getString(Res.string.settings_unknown_database_error)
                        showResultDialog = true
                    } finally {
                        backupInProgress = false
                        backupProgress = null
                    }
                }
            },
        ) {
            Text(stringResource(Res.string.backup_description))
            if (includeRawTelemetryInBackups) {
                // Issue #1425 signoff #5: "Clean up telemetry first" switch, only when raw
                // telemetry is on (otherwise backups never contained these samples).
                Spacer(modifier = Modifier.height(Spacing.small))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = cleanUpTelemetryBeforeBackup,
                            role = Role.Switch,
                            onValueChange = { enabled ->
                                cleanUpTelemetryBeforeBackup = enabled
                                scope.launch { preferencesManager.setCleanUpTelemetryBeforeBackup(enabled) }
                            },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        stringResource(Res.string.telemetry_cleanup_backup_switch_title),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = cleanUpTelemetryBeforeBackup, onCheckedChange = null)
                }
            }
            Spacer(modifier = Modifier.height(Spacing.small))
            PhoenixDialogButton(
                label = stringResource(Res.string.action_share),
                style = PhoenixDialogButtonStyle.Secondary,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    showBackupDialog = false
                    backupInProgress = true
                    scope.launch {
                        try {
                            // I7 / signoff #5: Share also runs the pre-backup cleanup first.
                            if (includeRawTelemetryInBackups && cleanUpTelemetryBeforeBackup) {
                                cleanupController.runBeforeManualBackup()
                            }
                            backupManager.shareBackup()
                        } catch (e: Exception) {
                            e.rethrowIfCancellation()
                            backupError = e.message ?: getString(Res.string.settings_unknown_error)
                            showResultDialog = true
                        } finally {
                            backupInProgress = false
                            backupProgress = null
                        }
                    }
                },
            )
        }
    }

    // Restore confirmation dialog
    if (showRestoreDialog) {
        PhoenixModalDialogFrame(
            title = stringResource(Res.string.restore_from_backup),
            onDismiss = { showRestoreDialog = false },
            confirmLabel = stringResource(Res.string.select_file),
            dismissLabel = stringResource(Res.string.action_cancel),
            onConfirm = {
                showRestoreDialog = false
                launchFilePicker = true
            },
        ) {
            Text(stringResource(Res.string.restore_description))
        }
    }

    // Result dialog
    if (showResultDialog) {
        val isError = backupError != null
        val resetResultState = {
            showResultDialog = false
            backupResult = null
            backupError = null
            restoreResult = null
        }
        PhoenixModalDialogFrame(
            title = when {
                isError -> stringResource(Res.string.label_error)
                backupResult != null -> stringResource(Res.string.settings_backup_complete)
                restoreResult?.hasPartialFailure == true -> stringResource(Res.string.settings_restore_incomplete)
                else -> stringResource(Res.string.settings_restore_complete)
            },
            onDismiss = resetResultState,
            confirmLabel = stringResource(Res.string.action_ok),
            onConfirm = resetResultState,
        ) {
            when {
                isError -> {
                    Text(backupError ?: stringResource(Res.string.settings_unknown_error))
                }

                backupResult != null -> {
                    Text(stringResource(Res.string.backup_success, backupResult ?: ""))
                }

                else -> {
                    restoreResult?.let { result ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(Res.string.import_completed))
                            Spacer(modifier = Modifier.height(Spacing.small))
                            Text(stringResource(Res.string.settings_restore_imported, result.totalImported))
                            Text(stringResource(Res.string.settings_restore_already_present, result.totalSkipped))
                            Text(stringResource(Res.string.settings_restore_failed, result.entitiesFailed))
                            Text(stringResource(Res.string.settings_restore_repaired_references, result.repairedReferences))
                            if (result.hasPartialFailure) {
                                Spacer(modifier = Modifier.height(Spacing.small))
                                Text(
                                    if (result.entitiesFailed == 1) {
                                        stringResource(Res.string.settings_restore_incomplete_detail_one)
                                    } else {
                                        stringResource(Res.string.settings_restore_incomplete_detail_other, result.entitiesFailed)
                                    },
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Loading indicator dialog with streaming progress
    if (backupInProgress || restoreInProgress) {
        AlertDialog(
            onDismissRequest = { },
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
            title = {
                Text(
                    if (backupInProgress) {
                        stringResource(Res.string.settings_creating_backup)
                    } else {
                        stringResource(Res.string.settings_restoring_data)
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    backupProgress?.let { progress ->
                        Text(
                            progress.phase.displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(Spacing.small))
                        if (progress.total > 0) {
                            LinearProgressIndicator(
                                progress = { (progress.current.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(modifier = Modifier.height(Spacing.small))
                            Text(
                                "${formatCount(progress.current)} / ${formatCount(progress.total)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    } ?: Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.medium),
                    ) {
                        LoadingIndicator(LoadingIndicatorSize.Medium)
                        Text(stringResource(Res.string.label_please_wait))
                    }
                }
            },
            confirmButton = { },
        )
    }

    // File picker for restore operation
    if (launchFilePicker) {
        val filePicker = rememberFilePicker()
        filePicker.LaunchFilePicker { selectedFile ->
            launchFilePicker = false
            if (selectedFile != null) {
                restoreInProgress = true
                scope.launch {
                    try {
                        val result = backupManager.importFromFile(selectedFile)
                        result.onSuccess { importResult ->
                            restoreResult = importResult
                            showResultDialog = true
                        }.onFailure { error ->
                            // Include exception class so users sharing a screenshot give
                            // us enough to diagnose without needing a full logcat.
                            val cls = error::class.simpleName ?: getString(Res.string.label_error)
                            val msg = error.message?.take(240) ?: getString(Res.string.settings_unknown_error)
                            backupError = getString(Res.string.settings_import_failed_detail, cls, msg)
                            showResultDialog = true
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // F039: importFromFile can throw directly (not only return
                        // Result.failure). Without this catch the thrown exception
                        // escapes the coroutine after finally, leaving the user with
                        // no error dialog. Mirror the onFailure path.
                        val cls = e::class.simpleName ?: getString(Res.string.label_error)
                        val msg = e.message?.take(240) ?: getString(Res.string.settings_unknown_error)
                        backupError = getString(Res.string.settings_import_failed_detail, cls, msg)
                        showResultDialog = true
                    } finally {
                        restoreInProgress = false
                    }
                }
            }
        }
    }
}


private fun formatCount(count: Long): String = when {
    count >= 1_000_000 -> "${count / 1_000_000}.${(count % 1_000_000) / 100_000}M"
    count >= 10_000 -> "${count / 1_000}K"
    count >= 1_000 -> "${count / 1_000}.${(count % 1_000) / 100}K"
    else -> count.toString()
}
