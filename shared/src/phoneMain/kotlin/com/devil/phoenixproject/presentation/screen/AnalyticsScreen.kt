package com.devil.phoenixproject.presentation.screen

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectableGroup
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.repository.ActiveProfileContext
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.PersonalRecordRepository
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.domain.model.PersonalRecord
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.presentation.components.*
import com.devil.phoenixproject.presentation.util.WeightDisplayFormatter
import com.devil.phoenixproject.presentation.viewmodel.MainViewModel
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.util.CsvExporter
import com.devil.phoenixproject.util.CsvImportResult
import com.devil.phoenixproject.util.CsvImporter
import com.devil.phoenixproject.util.KmpUtils
import com.devil.phoenixproject.util.rememberFilePicker
import com.devil.phoenixproject.util.rethrowIfCancellation
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

// Helper function for timestamp formatting
private fun formatTimestamp(timestamp: Long): String = KmpUtils.formatTimestamp(timestamp, "MMM dd, yyyy")

// ProgressTab composable - Deep-dive analytics with Personal Records list
@Composable
private fun ProgressTab(
    personalRecords: List<PersonalRecord>,
    workoutSessions: List<WorkoutSession>,
    exerciseRepository: ExerciseRepository,
    weightUnit: WeightUnit,
    assessmentEnabled: Boolean,
    onNavigateToStrengthAssessment: () -> Unit,
    onNavigateToExerciseDetail: (String) -> Unit,
    onDeletePersonalRecord: suspend (PersonalRecord) -> Unit,
    onDeletePersonalRecordError: (Throwable) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pendingDelete by remember { mutableStateOf<PersonalRecord?>(null) }
    var deletingRecord by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val widthModifier = Modifier.widthIn(max = PhoenixScreenDefaults.MaxContentWidth).fillMaxWidth()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PhoenixScreenDefaults.ContentPadding,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
    ) {
        val sectionGap = PhoenixScreenDefaults.SectionSpacing - PhoenixScreenDefaults.RowSpacing

        // Lifetime Stats Card at the top
        item {
            Box(modifier = widthModifier.padding(bottom = sectionGap)) {
                LifetimeStatsCard(
                    workoutSessions = workoutSessions,
                    exerciseRepository = exerciseRepository,
                    weightUnit = weightUnit,
                )
            }
        }

        // Workout Mode Distribution Card
        item {
            Box(modifier = widthModifier.padding(bottom = sectionGap)) {
                WorkoutModeDistributionCard(
                    workoutSessions = workoutSessions,
                )
            }
        }

        // Strength Assessment entry point
        item {
            PhoenixNavRow(
                title = stringResource(Res.string.strength_assessment_cta_title),
                detail = stringResource(Res.string.strength_assessment_cta_subtitle),
                leadingIcon = Icons.Default.FitnessCenter,
                leadingTint = MaterialTheme.colorScheme.primary,
                onClick = onNavigateToStrengthAssessment,
                enabled = assessmentEnabled,
                modifier = widthModifier.padding(bottom = sectionGap),
            )
        }

        item {
            PhoenixSectionTitle(stringResource(Res.string.analytics_personal_records), widthModifier)
        }

        if (personalRecords.isEmpty()) {
            item {
                Box(modifier = widthModifier) {
                    EmptyState(
                        icon = Icons.AutoMirrored.Filled.TrendingUp,
                        title = stringResource(Res.string.analytics_no_prs_title),
                        message = stringResource(Res.string.analytics_no_prs_message),
                    )
                }
            }
        } else {
            // Group PRs by workout mode for organized display
            // Note: No 'remember' needed here - LazyColumn scope recalculates on recomposition
            // Using toList().sortedBy().toMap() instead of toSortedMap() for Kotlin/Native compatibility
            val prsByMode = personalRecords.groupBy { it.workoutMode }
                .toList()
                .sortedBy { it.first }
                .toMap()

            prsByMode.forEach { (mode, modePRs) ->
                // Mode header
                item(key = "mode_header_$mode") {
                    Text(
                        text = mode.uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = widthModifier.padding(top = 4.dp),
                    )
                }

                items(modePRs, key = { pr -> pr.id }) { pr ->
                    val loadingLabel = stringResource(Res.string.detail_loading_ellipsis)
                    val unknownExerciseLabel = stringResource(Res.string.history_unknown_exercise)
                    var exerciseName by remember(pr.exerciseId) { mutableStateOf(loadingLabel) }
                    var isBodyweight by remember(pr.exerciseId) { mutableStateOf(false) }

                    LaunchedEffect(pr.exerciseId, unknownExerciseLabel) {
                        val exercise = exerciseRepository.getExerciseById(pr.exerciseId)
                        exerciseName = exercise?.name ?: unknownExerciseLabel
                        isBodyweight = exercise?.isBodyweight == true
                    }

                    val unitLabel = stringResource(
                        if (weightUnit == WeightUnit.LB) Res.string.label_lbs else Res.string.label_kg,
                    )
                    val loadLabel = (if (isBodyweight) unitLabel else stringResource(Res.string.summary_unit_per_cable, unitLabel)) +
                        " · " + stringResource(Res.string.analytics_pr_reps, pr.reps)

                    PhoenixActivityRow(
                        title = exerciseName,
                        // The load sits under the date so the exercise name keeps the width.
                        details = listOf(formatTimestamp(pr.timestamp), loadLabel),
                        dotColor = null,
                        onClick = { onNavigateToExerciseDetail(pr.exerciseId) },
                        modifier = widthModifier,
                        trailing = {
                            Text(
                                text = WeightDisplayFormatter.formatDisplayWeight(
                                    pr.weightPerCableKg,
                                    weightUnit,
                                ),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            IconButton(
                                onClick = { pendingDelete = pr },
                                enabled = !deletingRecord,
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = stringResource(Res.string.action_delete),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                    )
                }
            }
        }
    }

    pendingDelete?.let { pr ->
        PhoenixModalDialogFrame(
            title = stringResource(Res.string.delete_personal_record_title),
            onDismiss = { if (!deletingRecord) pendingDelete = null },
            actions = {
                PhoenixDialogActions(
                    confirmLabel = stringResource(Res.string.action_delete),
                    onConfirm = {
                        scope.launch {
                            deletingRecord = true
                            try {
                                onDeletePersonalRecord(pr)
                            } catch (error: Throwable) {
                                if (error is CancellationException) throw error
                                onDeletePersonalRecordError(error)
                            } finally {
                                deletingRecord = false
                                pendingDelete = null
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    dismissLabel = stringResource(Res.string.action_cancel),
                    onDismiss = { pendingDelete = null },
                    confirmEnabled = !deletingRecord,
                    dismissEnabled = !deletingRecord,
                    destructive = true,
                )
            },
        ) {
            Text(stringResource(Res.string.delete_personal_record_message))
        }
    }
}

/**
 * Analytics screen with three tabs: Dashboard, Progress, and History.
 * - Dashboard: Key insights and analytics overview
 * - Progress: Deep-dive into strength gains and personal records
 * - History: Workout log and session details
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsScreen(
    viewModel: MainViewModel,
    assessmentProfileId: String?,
    onNavigateToStrengthAssessment: (String) -> Unit,
    onNavigateToExerciseDetail: (String) -> Unit,
) {
    val workoutHistory by viewModel.workoutHistory.collectAsState()
    val groupedWorkoutHistory by viewModel.groupedWorkoutHistory.collectAsState()
    val isHistoryLoading by viewModel.isHistoryLoading.collectAsState()
    val allWorkoutSessions by viewModel.allWorkoutSessions.collectAsState()
    val fullHistoryState by viewModel.fullHistoryState.collectAsState()
    val recentJustLiftExerciseIds by viewModel.recentJustLiftExerciseIds.collectAsState()
    val customEquipmentOverlay by viewModel.customEquipmentOverlay.collectAsState()
    val personalRecords by viewModel.allPersonalRecords.collectAsState()
    val weightUnit by viewModel.weightUnit.collectAsState()

    // Set global title (localized — was a hardcoded English literal)
    val analyticsTitle = stringResource(Res.string.nav_analytics)
    val deletePersonalRecordFailed = stringResource(Res.string.delete_personal_record_failed)
    LaunchedEffect(analyticsTitle) {
        viewModel.updateTopBarTitle(analyticsTitle)
    }

    // Pager state for swipe gestures
    val pagerState = rememberPagerState(pageCount = { 3 })
    var showExportMenu by remember { mutableStateOf(false) }
    var showDateRangePicker by remember { mutableStateOf(false) }
    var exportMessage by remember { mutableStateOf<String?>(null) }
    var isExporting by remember { mutableStateOf(false) }

    // CsvExporter and CsvImporter from DI
    val csvExporter: CsvExporter = koinInject()
    val csvImporter: CsvImporter = koinInject()
    val userProfileRepository: UserProfileRepository = koinInject()
    val personalRecordRepository: PersonalRecordRepository = koinInject()
    val activeProfile by userProfileRepository.activeProfile.collectAsState()
    val activeProfileId = activeProfile?.id ?: "default"
    val profileContext by userProfileRepository.activeProfileContext.collectAsState()
    var targetedRequest by remember { mutableStateOf<AnalyticsHistoryRequest?>(null) }
    val scope = rememberCoroutineScope()

    // Import state
    var launchCsvFilePicker by remember { mutableStateOf(false) }
    var isImporting by remember { mutableStateOf(false) }
    var importResult by remember { mutableStateOf<CsvImportResult?>(null) }
    var showImportResultDialog by remember { mutableStateOf(false) }

    // Build exercise names map for export
    val unknownExerciseLabel = stringResource(Res.string.history_unknown_exercise)
    val exerciseNames = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(personalRecords, allWorkoutSessions, unknownExerciseLabel) {
        val allExerciseIds = personalRecords.map { it.exerciseId } +
            allWorkoutSessions.mapNotNull { it.exerciseId }
        allExerciseIds.distinct().forEach { exerciseId ->
            if (!exerciseNames.containsKey(exerciseId)) {
                val exercise = viewModel.exerciseRepository.getExerciseById(exerciseId)
                exerciseNames[exerciseId] = exercise?.name ?: unknownExerciseLabel
            }
        }
    }

    // Sync pager with tab selection
    LaunchedEffect(pagerState.currentPage) {
        // Update occurs when user swipes
    }

    // Export / Import sits in the shell's top bar, withdrawn as soon as this screen stops being
    // resumed; without a shell (tests, previews) it sits beside the tabs.
    val hasTopBar = LocalTopBarActions.current != null
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val exportLabel = stringResource(Res.string.cd_export_data)
    val exportAction: @Composable () -> Unit = {
        IconButton(onClick = { showExportMenu = true }) {
            Icon(Icons.Default.Share, contentDescription = exportLabel)
        }
    }
    if (hasTopBar && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)) {
        TopBarActions(keepsSyncStatus = true) { exportAction() }
    }

    PhoenixScreenBackground {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Tabs: Dashboard, Progress, History
            val tabLabels = listOf(
                stringResource(Res.string.analytics_dashboard),
                stringResource(Res.string.analytics_progress),
                stringResource(Res.string.analytics_history),
            )
            Row(
                modifier = Modifier
                    .widthIn(max = PhoenixScreenDefaults.MaxContentWidth)
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val selectTab: (Int) -> Unit = { page -> scope.launch { pagerState.animateScrollToPage(page) } }
                if (isCompactAccessibilityLayout()) {
                    // Three equal segments break words at large text sizes; pills wrap instead.
                    FlowRow(
                        modifier = Modifier.weight(1f).selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.small),
                        verticalArrangement = Arrangement.spacedBy(Spacing.small),
                    ) {
                        tabLabels.forEachIndexed { page, tabLabel ->
                            PhoenixFilterPill(
                                label = tabLabel,
                                selected = pagerState.currentPage == page,
                                onClick = { selectTab(page) },
                                role = Role.Tab,
                            )
                        }
                    }
                } else {
                    PhoenixSegmentedControl(
                        options = listOf(0, 1, 2),
                        selected = pagerState.currentPage,
                        onSelect = selectTab,
                        label = { tabLabels[it] },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (!hasTopBar) exportAction()
            }

            // Tab Content with Swipe Support
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                when (page) {
                    0 -> InsightsTab(
                        prs = personalRecords,
                        workoutSessions = workoutHistory,
                        fullHistoryState = fullHistoryState,
                        activeProfileId = activeProfileId,
                        onRetryFullHistory = viewModel::retryFullHistory,
                        exerciseRepository = viewModel.exerciseRepository,
                        weightUnit = weightUnit,
                        modifier = Modifier.fillMaxSize(),
                    )

                    1 -> ProgressTab(
                        personalRecords = personalRecords,
                        workoutSessions = allWorkoutSessions,
                        exerciseRepository = viewModel.exerciseRepository,
                        weightUnit = weightUnit,
                        assessmentEnabled = assessmentProfileId != null,
                        onNavigateToStrengthAssessment = {
                            assessmentProfileId?.let(onNavigateToStrengthAssessment)
                        },
                        onNavigateToExerciseDetail = onNavigateToExerciseDetail,
                        onDeletePersonalRecord = { pr ->
                            personalRecordRepository.deletePR(pr.id, pr.profileId)
                        },
                        onDeletePersonalRecordError = { _ ->
                            exportMessage = deletePersonalRecordFailed
                        },
                        modifier = Modifier.fillMaxSize(),
                    )

                    2 -> HistoryTab(
                        groupedWorkoutHistory = groupedWorkoutHistory,
                        isLoading = isHistoryLoading,
                        weightUnit = weightUnit,
                        formatWeight = viewModel::formatWeight,
                        kgToDisplay = viewModel::kgToDisplay,
                        onDeleteWorkout = { viewModel.deleteWorkout(it) },
                        // Issue #591 follow-up: route the "Delete All
                        // Sets" group action through HistoryManager
                        // so zero-rep ghost rows hidden by the History
                        // filter are soft-deleted too.
                        onDeleteRoutineGroup = { profileId, routineSessionId ->
                            viewModel.deleteRoutineWorkouts(profileId, routineSessionId)
                        },
                        exerciseRepository = viewModel.exerciseRepository,
                        onTagJustLiftSessionExercise = { sessionId, exercise, isAmrap ->
                            viewModel.tagJustLiftSessionExercise(sessionId, exercise, isAmrap)
                        },
                        onClearJustLiftSessionExercise = { sessionId ->
                            viewModel.clearJustLiftSessionExercise(sessionId)
                        },
                        recentJustLiftExerciseIds = recentJustLiftExerciseIds,
                        customEquipmentOverlay = customEquipmentOverlay,
                        hrmBleManager = viewModel.hrmBleManager,
                        workoutRepository = viewModel.workoutRepository,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        // Export result snackbar anchored inside the root container
        exportMessage?.let { message ->
            Snackbar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                action = {
                    TextButton(onClick = { exportMessage = null }) {
                        Text(stringResource(Res.string.action_dismiss))
                    }
                },
            ) {
                Text(message)
            }
        }
    }

    // Hoist format templates for use in coroutine callbacks (not composable scope).
    // stringResource is composable-only and cannot be called from a coroutine lambda, so we
    // resolve the full string here with a sentinel value and do a String.replace() at the
    // call site. TODO: replace with a non-composable i18n helper once KMP multiplatform-
    // resources provides one (tracked in https://github.com/JetBrains/compose-multiplatform/issues/3890).
    val exportSuccessTemplate = stringResource(Res.string.export_success, "__PLACEHOLDER__")
    val exportFailedTemplate = stringResource(Res.string.export_failed, "__PLACEHOLDER__")

    // Export / Import options dialog
    if (showExportMenu) {
        PhoenixModalDialogFrame(
            title = stringResource(Res.string.export_import_data),
            onDismiss = { if (!isExporting && !isImporting) showExportMenu = false },
            actions = {
                PhoenixDialogButton(
                    label = stringResource(Res.string.action_cancel),
                    onClick = { showExportMenu = false },
                    enabled = !isExporting && !isImporting,
                    style = PhoenixDialogButtonStyle.Secondary,
                    modifier = Modifier.weight(1f),
                )
            },
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                modifier = Modifier.fillMaxWidth(),
            ) {
                PhoenixMutedText(stringResource(Res.string.choose_export))

                // Export Personal Records
                PhoenixNavRow(
                    title = stringResource(Res.string.personal_records_count, personalRecords.size),
                    leadingIcon = Icons.Default.EmojiEvents,
                    endIcon = null,
                    onClick = {
                        isExporting = true
                        scope.launch(Dispatchers.Main) {
                            try {
                                val result = withContext(Dispatchers.Default) {
                                    csvExporter.exportPersonalRecords(
                                        personalRecords = personalRecords,
                                        exerciseNames = exerciseNames.toMap(),
                                        weightUnit = weightUnit,
                                        formatWeight = viewModel::formatWeight,
                                    )
                                }
                                result.fold(
                                    onSuccess = { path ->
                                        exportMessage = exportSuccessTemplate.replace("__PLACEHOLDER__", path)
                                        csvExporter.shareCSV(path, "personal_records.csv")
                                    },
                                    onFailure = { error ->
                                        exportMessage = exportFailedTemplate.replace("__PLACEHOLDER__", error.message ?: "")
                                    },
                                )
                                showExportMenu = false
                            } finally {
                                isExporting = false
                            }
                        }
                    },
                    enabled = !isExporting && personalRecords.isNotEmpty(),
                )

                // Export Workout History - Opens date range picker
                PhoenixNavRow(
                    title = stringResource(Res.string.workout_history_count, allWorkoutSessions.size),
                    leadingIcon = Icons.AutoMirrored.Filled.List,
                    endIcon = null,
                    onClick = {
                        showExportMenu = false
                        showDateRangePicker = true
                    },
                    enabled = !isExporting && allWorkoutSessions.isNotEmpty(),
                )

                PhoenixNavRow(
                    title = stringResource(Res.string.analytics_targeted_history_action),
                    leadingIcon = Icons.AutoMirrored.Filled.List,
                    endIcon = null,
                    onClick = {
                        val ready = userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready
                        if (ready != null && ready.profile.id == userProfileRepository.activeProfile.value?.id) {
                            targetedRequest = AnalyticsHistoryRequest(ready)
                            showExportMenu = false
                        }
                    },
                    enabled = !isExporting && !isImporting && profileContext is ActiveProfileContext.Ready,
                )

                // Export PR Progression
                PhoenixNavRow(
                    title = stringResource(Res.string.pr_progression),
                    leadingIcon = Icons.AutoMirrored.Filled.TrendingUp,
                    endIcon = null,
                    onClick = {
                        isExporting = true
                        scope.launch(Dispatchers.Main) {
                            try {
                                val result = withContext(Dispatchers.Default) {
                                    csvExporter.exportPRProgression(
                                        personalRecords = personalRecords,
                                        exerciseNames = exerciseNames.toMap(),
                                        weightUnit = weightUnit,
                                        formatWeight = viewModel::formatWeight,
                                    )
                                }
                                result.fold(
                                    onSuccess = { path ->
                                        exportMessage = exportSuccessTemplate.replace("__PLACEHOLDER__", path)
                                        csvExporter.shareCSV(path, "pr_progression.csv")
                                    },
                                    onFailure = { error ->
                                        exportMessage = exportFailedTemplate.replace("__PLACEHOLDER__", error.message ?: "")
                                    },
                                )
                                showExportMenu = false
                            } finally {
                                isExporting = false
                            }
                        }
                    },
                    enabled = !isExporting && personalRecords.isNotEmpty(),
                )

                PhoenixMutedText(stringResource(Res.string.import_label))

                // Import Workout History from CSV
                PhoenixNavRow(
                    title = stringResource(Res.string.import_workout_csv),
                    leadingIcon = Icons.Default.FileUpload,
                    endIcon = null,
                    onClick = {
                        showExportMenu = false
                        launchCsvFilePicker = true
                    },
                    enabled = !isExporting && !isImporting,
                )

                if (isExporting || isImporting) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }

    targetedRequest?.let { request ->
        key(request) {
            AnalyticsTargetedHistoryPicker(request, viewModel, userProfileRepository, csvExporter,
                isCurrent = { targetedRequest === request },
                onDismiss = { if (targetedRequest === request) targetedRequest = null },
            )
        }
    }

    // Date range picker for workout history export
    if (showDateRangePicker) {
        DateRangePickerDialog(
            onDateRangeSelected = { startDate, endDate ->
                showDateRangePicker = false
                isExporting = true
                scope.launch(Dispatchers.Main) {
                    try {
                        val result = withContext(Dispatchers.Default) {
                            csvExporter.exportWorkoutHistoryFiltered(
                                workoutSessions = allWorkoutSessions,
                                startDate = startDate,
                                endDate = endDate,
                                exerciseNames = exerciseNames.toMap(),
                                weightUnit = weightUnit,
                                formatWeight = viewModel::formatWeight,
                            )
                        }
                        result.fold(
                            onSuccess = { path ->
                                exportMessage = exportSuccessTemplate.replace("__PLACEHOLDER__", path)
                                csvExporter.shareCSV(path, "workout_history.csv")
                            },
                            onFailure = { error ->
                                exportMessage = exportFailedTemplate.replace("__PLACEHOLDER__", error.message ?: "")
                            },
                        )
                    } finally {
                        isExporting = false
                    }
                }
            },
            onDismiss = { showDateRangePicker = false },
            filterRecordCount = { startDate, endDate ->
                allWorkoutSessions.count { session ->
                    val afterStart = startDate == null || session.timestamp >= startDate
                    val beforeEnd = endDate == null || session.timestamp <= endDate
                    afterStart && beforeEnd
                }
            },
        )
    }

    // CSV file picker for import
    if (launchCsvFilePicker) {
        val filePicker = rememberFilePicker()
        filePicker.LaunchCsvFilePicker { selectedFile ->
            launchCsvFilePicker = false
            if (selectedFile != null) {
                isImporting = true
                scope.launch(Dispatchers.Main) {
                    try {
                        val result = withContext(Dispatchers.Default) {
                            csvImporter.importFromCsv(selectedFile, activeProfileId)
                        }
                        importResult = result
                        showImportResultDialog = true
                    } catch (e: Exception) {
                        e.rethrowIfCancellation()
                        importResult = CsvImportResult(
                            imported = 0,
                            skipped = 0,
                            failed = 0,
                            errors = listOf("Import failed: ${e.message}"),
                        )
                        showImportResultDialog = true
                    } finally {
                        isImporting = false
                    }
                }
            }
        }
    }

    // Import result dialog
    if (showImportResultDialog) {
        val result = importResult
        PhoenixModalDialogFrame(
            title = if (result != null && result.hasImports) {
                stringResource(Res.string.import_complete_title)
            } else {
                stringResource(Res.string.import_result_title)
            },
            onDismiss = { showImportResultDialog = false },
            confirmLabel = stringResource(Res.string.action_ok),
            onConfirm = { showImportResultDialog = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
                if (result != null) {
                    Text(result.summary(), style = MaterialTheme.typography.bodyLarge)

                    if (result.errors.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(Spacing.small))
                        Text(
                            stringResource(Res.string.import_issues),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        result.errors.take(5).forEach { error ->
                            Text(
                                error,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (result.errors.size > 5) {
                            Text(
                                stringResource(Res.string.import_and_more, result.errors.size - 5),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    Text(stringResource(Res.string.no_result_available))
                }
            }
        }
    }
}
