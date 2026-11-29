package com.devil.phoenixproject.presentation.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.domain.powerloss.PowerLossSetEvidence
import com.devil.phoenixproject.presentation.powerloss.PowerLossHistorySetUi
import com.devil.phoenixproject.presentation.powerloss.PowerLossUiCopy
import com.devil.phoenixproject.presentation.powerloss.powerLossHistorySet
import com.devil.phoenixproject.data.repository.BiomechanicsRepository
import com.devil.phoenixproject.data.repository.CompletedSetRepository
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.RepMetricRepository
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.domain.model.BiomechanicsRepResult
import com.devil.phoenixproject.domain.model.CompletedSet
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.RackItem
import com.devil.phoenixproject.domain.model.RepMetricData
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.domain.model.effectiveHeaviestKgPerCable
import com.devil.phoenixproject.domain.model.toSetSummary
import com.devil.phoenixproject.domain.usecase.EchoAchievedLoadResolver
import com.devil.phoenixproject.presentation.util.AchievedLoadPresentation
import com.devil.phoenixproject.presentation.util.formatRackItemLine
import com.devil.phoenixproject.presentation.components.BiomechanicsHistorySummary
import com.devil.phoenixproject.presentation.components.ClearExerciseLabelDialog
import com.devil.phoenixproject.presentation.components.DestructiveConfirmDialog
import com.devil.phoenixproject.presentation.components.EmptyState
import com.devil.phoenixproject.presentation.components.MiniExercisePickerDialog
import com.devil.phoenixproject.presentation.components.PhoenixSectionCard
import com.devil.phoenixproject.presentation.components.WorkoutHistoryCardSkeleton
import com.devil.phoenixproject.presentation.components.SessionHeartRateCard
import com.devil.phoenixproject.presentation.components.RepBiomechanicsDetail
import com.devil.phoenixproject.presentation.components.RepReplayCard
import com.devil.phoenixproject.presentation.components.charts.HistoryTimePeriod
import com.devil.phoenixproject.presentation.manager.HistoryItem
import com.devil.phoenixproject.presentation.manager.lazyColumnKey
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.presentation.util.ResponsiveDimensions
import com.devil.phoenixproject.presentation.util.WeightDisplayFormatter
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.ui.theme.ExpressiveMotion
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.util.KmpUtils
import com.devil.phoenixproject.util.rethrowIfCancellation
import kotlin.time.Instant
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

private val historyRackJson = Json { ignoreUnknownKeys = true }

@Composable
fun HistoryTab(
    groupedWorkoutHistory: List<HistoryItem>,
    isLoading: Boolean = false,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
    kgToDisplay: (Float, WeightUnit) -> Float,
    onDeleteWorkout: (String) -> Unit,
    onDeleteRoutineGroup: (String, String) -> Unit,
    exerciseRepository: ExerciseRepository,
    onTagJustLiftSessionExercise: suspend (String, Exercise, Boolean) -> Unit = { _, _, _ -> },
    onClearJustLiftSessionExercise: suspend (String) -> Unit = {},
    recentJustLiftExerciseIds: List<String> = emptyList(),
    // Issue #1227: TOKEN -> LABEL custom-equipment overlay for the picker dialogs.
    customEquipmentOverlay: Map<String, String> = emptyMap(),
    hrmBleManager: HrmBleManager? = null,
    workoutRepository: WorkoutRepository? = null,
    modifier: Modifier = Modifier,
) {
    // M8: Hoist koinInject calls to parent composable scope (outside LazyColumn items).
    // Calling koinInject inside lazy item lambdas can cause stale scope issues during recomposition.
    val repMetricRepository: RepMetricRepository = koinInject()
    val completedSetRepository: CompletedSetRepository = koinInject()
    val biomechanicsRepository: BiomechanicsRepository = koinInject()

    var selectedPeriod by remember { mutableStateOf(HistoryTimePeriod.ALL) }

    // Filter history items by selected time period
    val filteredHistory = remember(groupedWorkoutHistory, selectedPeriod) {
        if (selectedPeriod == HistoryTimePeriod.ALL) {
            groupedWorkoutHistory
        } else {
            val now = Instant.fromEpochMilliseconds(currentTimeMillis())
            val cutoff = now.toLocalDateTime(TimeZone.currentSystemDefault()).date
                .let { today ->
                    when (selectedPeriod) {
                        HistoryTimePeriod.DAYS_7 -> today.minus(7, DateTimeUnit.DAY)
                        HistoryTimePeriod.DAYS_14 -> today.minus(14, DateTimeUnit.DAY)
                        HistoryTimePeriod.DAYS_30 -> today.minus(30, DateTimeUnit.DAY)
                        HistoryTimePeriod.ALL -> today // unreachable
                    }
                }
            val cutoffEpoch = cutoff.atStartOfDayIn(TimeZone.currentSystemDefault()).toEpochMilliseconds()
            groupedWorkoutHistory.filter { it.timestamp >= cutoffEpoch }
        }
    }

    val contentMaxWidth = ResponsiveDimensions.contentMaxWidth()
    val widthModifier = if (contentMaxWidth != null) {
        Modifier.widthIn(max = contentMaxWidth).fillMaxWidth()
    } else {
        Modifier.fillMaxWidth()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = Spacing.medium, vertical = Spacing.medium),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Time period filter chips — scrollable for Bold Text accessibility
        Row(
            modifier = widthModifier
                .horizontalScroll(rememberScrollState())
                .padding(bottom = Spacing.small),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HistoryTimePeriod.entries.forEach { period ->
                FilterChip(
                    selected = selectedPeriod == period,
                    onClick = { selectedPeriod = period },
                    label = {
                        Text(
                            period.label,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                )
            }
        }

        if (isLoading) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.small),
                contentPadding = PaddingValues(bottom = 96.dp),
            ) {
                items(3) {
                    WorkoutHistoryCardSkeleton(modifier = widthModifier)
                }
            }
        } else if (filteredHistory.isEmpty()) {
            Box(modifier = widthModifier) {
                EmptyState(
                    icon = Icons.Default.History,
                    title = stringResource(Res.string.empty_no_history_title),
                    message = if (selectedPeriod == HistoryTimePeriod.ALL) {
                        stringResource(Res.string.empty_no_history_all)
                    } else {
                        stringResource(Res.string.empty_no_history_period, selectedPeriod.label.lowercase())
                    },
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.small),
                contentPadding = PaddingValues(bottom = 96.dp),
            ) {
                items(filteredHistory.size, key = { index ->
                    filteredHistory[index].lazyColumnKey
                }) { index ->
                    when (val item = filteredHistory[index]) {
                        is com.devil.phoenixproject.presentation.manager.SingleSessionHistoryItem -> {
                            WorkoutHistoryCard(
                                session = item.session,
                                weightUnit = weightUnit,
                                formatWeight = formatWeight,
                                kgToDisplay = kgToDisplay,
                                exerciseRepository = exerciseRepository,
                                repMetricRepository = repMetricRepository,
                                completedSetRepository = completedSetRepository,
                                biomechanicsRepository = biomechanicsRepository,
                                onTagJustLiftSessionExercise = onTagJustLiftSessionExercise,
                                onClearJustLiftSessionExercise = onClearJustLiftSessionExercise,
                                recentJustLiftExerciseIds = recentJustLiftExerciseIds,
                                customEquipmentOverlay = customEquipmentOverlay,
                                hrmBleManager = hrmBleManager,
                                workoutRepository = workoutRepository,
                                onDelete = { onDeleteWorkout(item.session.id) },
                            )
                        }

                        is com.devil.phoenixproject.presentation.manager.GroupedRoutineHistoryItem -> {
                            GroupedRoutineCard(
                                groupedItem = item,
                                weightUnit = weightUnit,
                                formatWeight = formatWeight,
                                kgToDisplay = kgToDisplay,
                                exerciseRepository = exerciseRepository,
                                repMetricRepository = repMetricRepository,
                                completedSetRepository = completedSetRepository,
                                biomechanicsRepository = biomechanicsRepository,
                                onTagJustLiftSessionExercise = onTagJustLiftSessionExercise,
                                onClearJustLiftSessionExercise = onClearJustLiftSessionExercise,
                                recentJustLiftExerciseIds = recentJustLiftExerciseIds,
                                customEquipmentOverlay = customEquipmentOverlay,
                                hrmBleManager = hrmBleManager,
                                workoutRepository = workoutRepository,
                                // Issue #591 follow-up: thread the
                                // routine-level delete callback so the
                                // History "Delete All Sets" path also
                                // cleans up zero-rep ghost rows hidden by
                                // the History filter. The single-session
                                // path above still uses onDeleteWorkout.
                                onDeleteRoutineGroup = onDeleteRoutineGroup,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkoutHistoryCard(
    session: WorkoutSession,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
    kgToDisplay: (Float, WeightUnit) -> Float,
    exerciseRepository: com.devil.phoenixproject.data.repository.ExerciseRepository,
    repMetricRepository: RepMetricRepository,
    completedSetRepository: CompletedSetRepository? = null,
    biomechanicsRepository: BiomechanicsRepository? = null,
    onTagJustLiftSessionExercise: suspend (String, Exercise, Boolean) -> Unit = { _, _, _ -> },
    onClearJustLiftSessionExercise: suspend (String) -> Unit = {},
    recentJustLiftExerciseIds: List<String> = emptyList(),
    // Issue #1227: TOKEN -> LABEL custom-equipment overlay for the tag picker.
    customEquipmentOverlay: Map<String, String> = emptyMap(),
    hrmBleManager: HrmBleManager? = null,
    workoutRepository: WorkoutRepository? = null,
    onDelete: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var showDeleteDialog by remember { mutableStateOf(false) }
    var isExpanded by remember { mutableStateOf(false) }
    var showExerciseTagPicker by remember { mutableStateOf(false) }
    // #972: destructive confirm for clearing the label. Shared by the header
    // controls and the expanded ExerciseTagSection.
    var showClearLabelConfirm by remember { mutableStateOf(false) }
    // analytics-history-13: gate all animations on reduceMotion
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion

    // Chevron rotation animation
    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = if (reduceMotion) snap() else ExpressiveMotion.SpringSnappy,
        label = "chevron",
    )

    // Get exercise name from session (no DB lookup needed!)
    val exerciseName = session.exerciseName
        ?: stringResource(if (session.isJustLift) Res.string.just_lift else Res.string.history_unknown_exercise)

    // #972: label repair is offered for every Just Lift session, labeled or not —
    // a mislabeled segment must be correctable after the fact. Routine-driven
    // sessions keep the exercise the routine assigned.
    val canEditJustLiftLabel = session.isJustLift
    val isLabeled = !session.exerciseId.isNullOrBlank() || !session.exerciseName.isNullOrBlank()

    PhoenixSectionCard(
        modifier = Modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable { isExpanded = !isExpanded },
        maxWidth = ResponsiveDimensions.contentMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
        ) {
            // Header: stringResource(Res.string.nav_single_exercise) with chevron
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(Res.string.nav_single_exercise),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = stringResource(if (isExpanded) Res.string.cd_collapse else Res.string.cd_expand),
                    modifier = Modifier.rotate(chevronRotation),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(Spacing.small))

            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            Spacer(modifier = Modifier.height(Spacing.small))

            // #972: exercise name + label controls on the card header, visible while
            // collapsed — that discoverability is the point of this change. The
            // controls are real buttons (not bare text) so a tap opens the picker or
            // the clear confirm instead of toggling the card's expand state. Unlabeled
            // Just Lift segments keep today's Tag affordance. Shared with
            // GroupedRoutineCard via JustLiftLabelControls so the two cards can't
            // drift apart.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.small),
            ) {
                Text(
                    exerciseName,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (canEditJustLiftLabel && !isCompactAccessibilityLayout()) {
                    JustLiftLabelControls(
                        isLabeled = isLabeled,
                        compact = false,
                        onChange = { showExerciseTagPicker = true },
                        onClear = { showClearLabelConfirm = true },
                    )
                }
            }
            if (canEditJustLiftLabel && isCompactAccessibilityLayout()) {
                Spacer(modifier = Modifier.height(Spacing.extraSmall))
                JustLiftLabelControls(
                    isLabeled = isLabeled,
                    compact = false,
                    onChange = { showExerciseTagPicker = true },
                    onClear = { showClearLabelConfirm = true },
                )
            }

            // Date and Time (no label, just the timestamp)
            Text(
                formatTimestamp(session.timestamp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(Spacing.medium))

            // Total Reps | Total Sets
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    stringResource(Res.string.insights_total_reps),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    session.totalReps.toString(),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    stringResource(Res.string.history_total_sets),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    singleSessionHistorySetCount(
                        reps = session.reps,
                        workingReps = session.workingReps,
                    ).toString(),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Spacer(modifier = Modifier.height(Spacing.small))

            // Measured Peak | Workout Mode
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    stringResource(Res.string.history_measured_peak),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    if (EchoAchievedLoadResolver.isEcho(session)) {
                        AchievedLoadPresentation.sessionLoadText(session, weightUnit, formatWeight)
                    } else {
                        formatWeight(session.effectiveHeaviestKgPerCable(), weightUnit)
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    stringResource(Res.string.exercise_edit_workout_mode),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    session.mode,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            RackContextRow(
                session = session,
                weightUnit = weightUnit,
                formatWeight = formatWeight,
            )

            // Expandable summary section
            AnimatedVisibility(
                visible = isExpanded,
                enter = if (reduceMotion) EnterTransition.None else expandVertically(animationSpec = ExpressiveMotion.SpringDefaultIntSize),
                exit = if (reduceMotion) ExitTransition.None else shrinkVertically(animationSpec = ExpressiveMotion.SpringDefaultIntSize),
            ) {
                Column(
                    modifier = Modifier.padding(top = Spacing.medium),
                ) {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    Spacer(modifier = Modifier.height(Spacing.medium))

                    val summary = session.toSetSummary()
                    if (summary != null) {
                        SetSummaryCard(
                            summary = summary,
                            workoutMode = session.mode,
                            weightUnit = weightUnit,
                            kgToDisplay = kgToDisplay,
                            onContinue = { },
                            autoplayEnabled = false,
                            summaryCountdownSeconds = 0, // History view - no auto-continue
                            isHistoryView = true,
                            savedRpe = session.rpe,
                            hrmBleManager = hrmBleManager,
                            // #972: the tag section doubles as the label editor on History —
                            // it shows the stored name with Change/Clear once a segment is
                            // labeled, and the Tag prompt when it is not.
                            isJustLiftTaggingEnabled = canEditJustLiftLabel,
                            taggedExerciseName = session.exerciseName,
                            onTagExerciseClick = if (canEditJustLiftLabel) {
                                { showExerciseTagPicker = true }
                            } else {
                                null
                            },
                            onClearExerciseLabel = if (canEditJustLiftLabel && isLabeled) {
                                { showClearLabelConfirm = true }
                            } else {
                                null
                            },
                        )
                    } else {
                        // Pre-v0.2.1 session - show message
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            ),
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(Spacing.medium),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.width(Spacing.small))
                                // Issue #591: see per-set drill-down note —
                                // frame this honestly instead of blaming the
                                // app version.
                                Text(
                                    stringResource(Res.string.detailed_metrics_not_captured),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    // CompletedSet breakdown (set-level tracking)
                    CompletedSetsSection(
                        session = session,
                        weightUnit = weightUnit,
                        completedSetRepository = completedSetRepository,
                    )

                    // Rep Details Section
                    RepDetailsSection(
                        sessionId = session.id,
                        weightUnit = weightUnit,
                        formatWeight = formatWeight,
                        repMetricRepository = repMetricRepository,
                    )

                    // Biomechanics Section (v0.5.0+, tier-gated)
                    BiomechanicsSection(
                        session = session,
                        biomechanicsRepository = biomechanicsRepository,
                    )

                    // HRM Cardiac & Biomechanics Telemetry Section
                    SessionHeartRateCard(
                        sessionId = session.id,
                        session = session,
                        hrmBleManager = hrmBleManager,
                        workoutRepository = workoutRepository,
                        showCooldown = false,
                    )
                }
            }

            Spacer(modifier = Modifier.height(Spacing.small))

            // Divider
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            Spacer(modifier = Modifier.height(Spacing.small))

            // Action Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { showDeleteDialog = true },
                    modifier = Modifier.heightIn(min = 48.dp), // Material 3 Expressive: Taller button
                    shape = MaterialTheme.shapes.medium, // Material 3 Expressive: More rounded (was 16dp)
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = stringResource(Res.string.cd_delete_workout),
                        modifier = Modifier.size(20.dp), // Material 3 Expressive: Larger icon (was 18dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        stringResource(Res.string.action_delete),
                        style = MaterialTheme.typography.titleMedium, // Material 3 Expressive: Larger text
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }

    // #972: one picker and one clear confirm, shared by the header controls and the
    // expanded ExerciseTagSection. They live at card scope (next to the delete
    // dialog) so a legacy card whose toSetSummary() is null can still relabel or
    // clear a segment from the header.
    if (showExerciseTagPicker) {
        MiniExercisePickerDialog(
            exerciseRepository = exerciseRepository,
            recentExerciseIds = recentJustLiftExerciseIds,
            customEquipmentOverlay = customEquipmentOverlay,
            onDismiss = { showExerciseTagPicker = false },
            onExerciseSelected = { exercise ->
                showExerciseTagPicker = false
                scope.launch {
                    // No amrap flag is persisted on a saved session, so default to
                    // false (STANDARD set type) for retroactive tagging. The stored
                    // set type is preserved by the repository (ADR-4).
                    onTagJustLiftSessionExercise(session.id, exercise, false)
                }
            },
        )
    }

    if (showClearLabelConfirm) {
        ClearExerciseLabelDialog(
            onConfirm = {
                showClearLabelConfirm = false
                scope.launch { onClearJustLiftSessionExercise(session.id) }
            },
            onDismiss = { showClearLabelConfirm = false },
        )
    }

    // Material 3 Expressive: Delete dialog
    if (showDeleteDialog) {
        DestructiveConfirmDialog(
            title = stringResource(Res.string.delete_workout_title),
            message = stringResource(Res.string.delete_workout_message),
            confirmText = stringResource(Res.string.action_delete),
            onConfirm = {
                onDelete()
                showDeleteDialog = false
            },
            onDismiss = { showDeleteDialog = false },
        )
    }
}

/**
 * Shows completed set breakdown for a workout session.
 * Only renders if CompletedSet records exist for the session.
 *
 * Note: CompletedSet.actualWeightKg stores per-cable weight (populated from
 * WorkoutParameters.weightPerCableKg in ActiveSessionEngine). We use
 * WeightDisplayFormatter for unit conversion only; ordinary display stays per-cable.
 */
@Composable
private fun CompletedSetsSection(
    session: WorkoutSession,
    weightUnit: WeightUnit,
    completedSetRepository: CompletedSetRepository?,
) {
    if (completedSetRepository == null) return
    var completedSets by remember { mutableStateOf<List<CompletedSet>>(emptyList()) }

    LaunchedEffect(session.id) {
        try {
            completedSets = completedSetRepository.getCompletedSets(session.id)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            co.touchlab.kermit.Logger.e("HistoryTab") { "Failed to load completed sets for session ${session.id}: ${e.message}" }
            completedSets = emptyList()
        }
    }

    if (completedSets.isNotEmpty()) {
        Spacer(modifier = Modifier.height(Spacing.medium))

        Text(
            stringResource(Res.string.history_set_breakdown),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )

        Spacer(modifier = Modifier.height(Spacing.small))

        completedSets.forEach { set ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Set number and type
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(Res.string.set_ready_set_numbered, set.setNumber + 1),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (set.setType.name != "STANDARD") {
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            set.setType.name.lowercase().replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    if (set.isPr) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            stringResource(Res.string.history_pr_badge),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }

                // Reps x Weight + RPE
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Issue #1182: Echo set rows show the ACHIEVED load (measured peak per
                    // cable) resolved via the associated session, never the configured
                    // placeholder. A set with no measurement shows "Load unavailable".
                    // The exact rendered row lives in AchievedLoadPresentation.
                    val setRowText = AchievedLoadPresentation.historySetText(set, session, weightUnit)
                    Text(
                        setRowText,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    set.loggedRpe?.let { rpe ->
                        Spacer(modifier = Modifier.width(Spacing.small))
                        Text(
                            stringResource(Res.string.rpe_value_label, rpe),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Shows per-rep replay cards with force sparklines for a workout session.
 * Only renders if RepMetricData records exist for the session.
 */
@Composable
private fun RepDetailsSection(
    sessionId: String,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
    repMetricRepository: RepMetricRepository,
    // Issue #1392: per-set power-loss evidence (WorkoutExitSnapshot.powerLossEvidence).
    // Threading from the history store lands with the parallel persistence packet;
    // empty keeps the legacy section byte-for-byte.
    powerLossEvidence: List<PowerLossSetEvidence> = emptyList(),
) {
    var repMetrics by remember { mutableStateOf<List<RepMetricData>>(emptyList()) }

    // M8: Wrap DB call in try/catch to prevent crashes from corrupted or missing data
    LaunchedEffect(sessionId) {
        try {
            repMetrics = repMetricRepository.getRepMetrics(sessionId)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            co.touchlab.kermit.Logger.e("HistoryTab") { "Failed to load rep metrics for session $sessionId: ${e.message}" }
            repMetrics = emptyList()
        }
    }

    // Issue #1392 — compact power-loss rows (ui-spec §6) via PowerLossHistoryUi:
    // one line per working attempt (`coreLine`), attempt-only and trigger-only rows
    // stay visible, missing data shows `—` with a reason — never a fabricated zero.
    if (powerLossEvidence.isNotEmpty()) {
        Spacer(modifier = Modifier.height(Spacing.medium))

        Text(
            PowerLossUiCopy.DETAILS_EXPAND_LABEL,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )

        Spacer(modifier = Modifier.height(Spacing.small))

        Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
            powerLossEvidence.forEach { evidence ->
                PowerLossHistoryRows(ui = powerLossHistorySet(evidence))
            }
        }
    }

    if (repMetrics.isNotEmpty()) {
        Spacer(modifier = Modifier.height(Spacing.medium))

        Text(
            stringResource(Res.string.history_rep_details),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )

        Spacer(modifier = Modifier.height(Spacing.small))

        Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
            repMetrics.forEach { rep ->
                RepReplayCard(
                    repData = rep,
                    weightUnit = weightUnit,
                    formatWeight = formatWeight,
                )
            }
        }
    }
}

/**
 * Issue #1392 — compact power-loss rows for history (ui-spec §6).
 *
 * One compact line per working attempt from [PowerLossHistorySetUi.coreRows];
 * the config header line and trigger-only row stay visible, and the local-data
 * disclosure is always rendered.
 */
@Composable
private fun PowerLossHistoryRows(ui: PowerLossHistorySetUi) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.small,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.small),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = ui.headerLine,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ui.coreRows.forEach { row ->
                Text(
                    text = row,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            ui.triggerOnlyRow?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = ui.disclosure,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            )
        }
    }
}

/**
 * Data class to hold grouped exercise information within a routine
 */
private data class ExerciseGroup(
    val exerciseId: String,
    val exerciseName: String,
    val totalReps: Int,
    val totalSets: Int,
    val highestWeightPerCableKg: Float?,
    val mode: String,
)

/**
 * Card showing a grouped routine session with multiple exercises
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupedRoutineCard(
    groupedItem: com.devil.phoenixproject.presentation.manager.GroupedRoutineHistoryItem,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
    kgToDisplay: (Float, WeightUnit) -> Float,
    exerciseRepository: com.devil.phoenixproject.data.repository.ExerciseRepository,
    repMetricRepository: RepMetricRepository,
    completedSetRepository: CompletedSetRepository? = null,
    biomechanicsRepository: BiomechanicsRepository? = null,
    onTagJustLiftSessionExercise: suspend (String, Exercise, Boolean) -> Unit = { _, _, _ -> },
    onClearJustLiftSessionExercise: suspend (String) -> Unit = {},
    recentJustLiftExerciseIds: List<String> = emptyList(),
    // Issue #1227: TOKEN -> LABEL custom-equipment overlay for the tag picker.
    customEquipmentOverlay: Map<String, String> = emptyMap(),
    hrmBleManager: HrmBleManager? = null,
    workoutRepository: WorkoutRepository? = null,
    // Issue #591 follow-up: receives routineSessionId so the caller can
    // soft-delete every WorkoutSession row for the routine (including
    // zero-rep ghost rows hidden by `getHistoryVisibleSessions`).
    onDeleteRoutineGroup: (String, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var showDeleteDialog by remember { mutableStateOf(false) }
    var isExpanded by remember { mutableStateOf(false) }
    // Tracks which session's exercise-tag picker is open (null = none).
    // A nullable session id is used because multiple sessions render in the loop below.
    var taggingSessionId by remember { mutableStateOf<String?>(null) }
    // #972: same idea for the destructive clear confirm.
    var clearingSessionId by remember { mutableStateOf<String?>(null) }
    // analytics-history-13: gate all animations on reduceMotion
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion

    // Chevron rotation animation
    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = if (reduceMotion) snap() else ExpressiveMotion.SpringSnappy,
        label = "chevron",
    )

    // Group sessions by exerciseId and use exerciseName directly (no DB lookup needed!)
    val justLiftLabel = stringResource(Res.string.just_lift)
    val unknownExerciseLabel = stringResource(Res.string.history_unknown_exercise)
    val exercisesWithNames = remember(groupedItem.sessions, justLiftLabel, unknownExerciseLabel) {
        groupedItem.sessions.groupBy { it.exerciseId ?: "just_lift" }
            .map { (exerciseId, sessions) ->
                val totalReps = sessions.sumOf { it.totalReps }
                val totalSets = sessions.size
                val highestWeightPerCableKg = if (sessions.any { EchoAchievedLoadResolver.isEcho(it) }) {
                    sessions.mapNotNull { EchoAchievedLoadResolver.primaryLoadKg(it) }.maxOrNull()
                } else {
                    sessions.maxOfOrNull { it.effectiveHeaviestKgPerCable() } ?: 0f
                }
                val mode = sessions.firstOrNull()?.mode ?: "Unknown"
                // Use exerciseName from the session (stored when workout was saved).
                // #972: an all-Just-Lift group reads as "Just Lift", not "Unknown Exercise".
                val exerciseName = sessions.firstOrNull()?.exerciseName
                    ?: if (sessions.all { it.isJustLift }) justLiftLabel else unknownExerciseLabel

                ExerciseGroup(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    totalReps = totalReps,
                    totalSets = totalSets,
                    highestWeightPerCableKg = highestWeightPerCableKg,
                    mode = mode,
                )
            }
    }

    PhoenixSectionCard(
        modifier = Modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable { isExpanded = !isExpanded },
        maxWidth = ResponsiveDimensions.contentMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
        ) {
            // Header: stringResource(Res.string.history_daily_routine) with chevron
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(Res.string.history_daily_routine),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = stringResource(if (isExpanded) Res.string.cd_collapse else Res.string.cd_expand),
                    modifier = Modifier.rotate(chevronRotation),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(Spacing.small))

            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            Spacer(modifier = Modifier.height(Spacing.small))

            // Routine Name
            Text(
                groupedItem.routineName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            // Date and Time (no label, just the timestamp)
            Text(
                formatTimestamp(groupedItem.timestamp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(Spacing.small))

            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            Spacer(modifier = Modifier.height(Spacing.medium))

            // Display each exercise group
            exercisesWithNames.forEachIndexed { index, exerciseGroup ->
                // Exercise Name
                Text(
                    exerciseGroup.exerciseName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                Spacer(modifier = Modifier.height(Spacing.small))

                // Total Reps | Total Sets
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(Res.string.insights_total_reps),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        exerciseGroup.totalReps.toString(),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(Res.string.history_total_sets),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        exerciseGroup.totalSets.toString(),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                Spacer(modifier = Modifier.height(Spacing.small))

                // Measured Peak | Workout Mode
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(Res.string.history_measured_peak),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        exerciseGroup.highestWeightPerCableKg?.let { formatWeight(it, weightUnit) }
                            ?: AchievedLoadPresentation.LOAD_UNAVAILABLE,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(Res.string.exercise_edit_workout_mode),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        exerciseGroup.mode,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                // Add spacing between exercises (except for the last one)
                if (index < exercisesWithNames.size - 1) {
                    Spacer(modifier = Modifier.height(Spacing.medium))
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    Spacer(modifier = Modifier.height(Spacing.medium))
                }
            }

            // Expandable summary section
            AnimatedVisibility(
                visible = isExpanded,
                enter = if (reduceMotion) EnterTransition.None else expandVertically(animationSpec = ExpressiveMotion.SpringDefaultIntSize),
                exit = if (reduceMotion) ExitTransition.None else shrinkVertically(animationSpec = ExpressiveMotion.SpringDefaultIntSize),
            ) {
                Column(modifier = Modifier.padding(top = Spacing.medium)) {
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(Spacing.medium))

                    Text(
                        stringResource(Res.string.history_detailed_set_metrics),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(Spacing.small))

                    groupedItem.sessions.forEachIndexed { index, session ->
                        val summary = session.toSetSummary()

                        // #972: the per-session title row carries the label controls
                        // (the routine header stays free of Change/Clear). Routine-driven
                        // rows are excluded by the isJustLift condition.
                        val canEditJustLiftLabel = session.isJustLift
                        val isLabeled = !session.exerciseId.isNullOrBlank() || !session.exerciseName.isNullOrBlank()

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.small),
                        ) {
                            Text(
                                session.exerciseName
                                    ?: stringResource(
                                        if (session.isJustLift) Res.string.just_lift else Res.string.history_unknown_exercise,
                                    ),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (canEditJustLiftLabel && !isCompactAccessibilityLayout()) {
                                // Compact tier: same controls as the single-session
                                // card header, sized down for the dense row.
                                JustLiftLabelControls(
                                    isLabeled = isLabeled,
                                    compact = true,
                                    onChange = { taggingSessionId = session.id },
                                    onClear = { clearingSessionId = session.id },
                                )
                            }
                        }
                        if (canEditJustLiftLabel && isCompactAccessibilityLayout()) {
                            Spacer(modifier = Modifier.height(Spacing.extraSmall))
                            JustLiftLabelControls(
                                isLabeled = isLabeled,
                                compact = true,
                                onChange = { taggingSessionId = session.id },
                                onClear = { clearingSessionId = session.id },
                            )
                        }
                        Spacer(modifier = Modifier.height(Spacing.small))

                        RackContextRow(
                            session = session,
                            weightUnit = weightUnit,
                            formatWeight = formatWeight,
                        )

                        if (summary != null) {
                            SetSummaryCard(
                                summary = summary,
                                workoutMode = session.mode,
                                weightUnit = weightUnit,
                                kgToDisplay = kgToDisplay,
                                onContinue = { },
                                autoplayEnabled = false,
                                summaryCountdownSeconds = 0, // History view - no auto-continue
                                isHistoryView = true,
                                savedRpe = session.rpe,
                                hrmBleManager = hrmBleManager,
                                // #972: label editing, same treatment as the single-session card.
                                isJustLiftTaggingEnabled = canEditJustLiftLabel,
                                taggedExerciseName = session.exerciseName,
                                onTagExerciseClick = if (canEditJustLiftLabel) {
                                    { taggingSessionId = session.id }
                                } else {
                                    null
                                },
                                onClearExerciseLabel = if (canEditJustLiftLabel && isLabeled) {
                                    { clearingSessionId = session.id }
                                } else {
                                    null
                                },
                            )
                        } else {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(Spacing.medium),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(modifier = Modifier.width(Spacing.small))
                                    // Issue #591: The "after v0.2.1" copy is
                                    // misleading for current sessions whose
                                    // metric columns were nulled by a sync pull
                                    // or by a zero-rep save. History now also
                                    // filters zero-rep rows out of routine
                                    // grouping so this card only appears for
                                    // real legacy / unmeasured rows. Frame it
                                    // honestly: this set's detailed metrics
                                    // were not captured for this device, not
                                    // "you need a newer app".
                                    Text(
                                        stringResource(Res.string.detailed_metrics_not_captured),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        // CompletedSet breakdown per session
                        CompletedSetsSection(
                            session = session,
                            weightUnit = weightUnit,
                            completedSetRepository = completedSetRepository,
                        )

                        // Rep Details Section per session
                        RepDetailsSection(
                            sessionId = session.id,
                            weightUnit = weightUnit,
                            formatWeight = formatWeight,
                            repMetricRepository = repMetricRepository,
                        )

                        // Biomechanics Section per session (v0.5.0+, tier-gated)
                        BiomechanicsSection(
                            session = session,
                            biomechanicsRepository = biomechanicsRepository,
                        )

                        if (index < groupedItem.sessions.size - 1) {
                            Spacer(modifier = Modifier.height(Spacing.medium))
                        }
                    }

                    // HRM Cardiac & Biomechanics Telemetry Section (rendered below all exercises & rep details)
                    val polarSession = groupedItem.sessions
                        .filter {
                            it.avgHeartRateBpm != null || it.maxHeartRateBpm != null ||
                                it.minHeartRateBpm != null || it.avgRrIntervalMs != null ||
                                it.rmssdMs != null || it.hrr60Bpm != null || it.hrr300Bpm != null ||
                                it.maxTorsoPitchDeg != null || it.maxTorsoRollDeg != null
                        }
                        .sortedWith(compareBy<WorkoutSession> {
                            it.hrr60Bpm != null || it.hrr300Bpm != null
                        }.thenBy { it.timestamp })
                        .lastOrNull()

                    if (polarSession != null) {
                        val polarExerciseName = polarSession.exerciseName ?: stringResource(Res.string.just_lift)
                        Spacer(modifier = Modifier.height(Spacing.medium))
                        Text(
                            text = if (polarSession.hrr60Bpm != null || polarSession.hrr300Bpm != null) {
                                stringResource(Res.string.history_latest_recovery_device, polarExerciseName)
                            } else {
                                stringResource(Res.string.history_most_recent_sensor_data, polarExerciseName)
                            },
                            style = MaterialTheme.typography.labelMedium,
                        )
                        SessionHeartRateCard(
                            sessionId = polarSession.id,
                            session = polarSession,
                            hrmBleManager = hrmBleManager,
                            workoutRepository = workoutRepository,
                            showCooldown = false,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(Spacing.small))

            // Divider
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            Spacer(modifier = Modifier.height(Spacing.small))

            // Action Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { showDeleteDialog = true },
                    modifier = Modifier.heightIn(min = 48.dp), // Material 3 Expressive: Taller button
                    shape = MaterialTheme.shapes.medium, // Material 3 Expressive: More rounded (was 16dp)
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = stringResource(Res.string.cd_delete_routine),
                        modifier = Modifier.size(20.dp), // Material 3 Expressive: Larger icon (was 18dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        stringResource(Res.string.delete_all_sets),
                        style = MaterialTheme.typography.titleMedium, // Material 3 Expressive: Larger text
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }

    // #972: one picker and one clear confirm shared by every per-session row in
    // this card, hoisted to card scope so they open from the title row even for a
    // legacy session whose toSetSummary() is null.
    if (taggingSessionId != null) {
        MiniExercisePickerDialog(
            exerciseRepository = exerciseRepository,
            recentExerciseIds = recentJustLiftExerciseIds,
            customEquipmentOverlay = customEquipmentOverlay,
            onDismiss = { taggingSessionId = null },
            onExerciseSelected = { exercise ->
                val sessionId = taggingSessionId
                taggingSessionId = null
                if (sessionId != null) {
                    scope.launch {
                        // No amrap flag is persisted on a saved session, so default to
                        // false (STANDARD set type) when retro-tagging. The stored set
                        // type is preserved by the repository (ADR-4).
                        onTagJustLiftSessionExercise(sessionId, exercise, false)
                    }
                }
            },
        )
    }

    clearingSessionId?.let { sessionId ->
        ClearExerciseLabelDialog(
            onConfirm = {
                clearingSessionId = null
                scope.launch { onClearJustLiftSessionExercise(sessionId) }
            },
            onDismiss = { clearingSessionId = null },
        )
    }

    // Material 3 Expressive: Delete dialog
    if (showDeleteDialog) {
        DestructiveConfirmDialog(
            title = stringResource(Res.string.delete_routine_session_title),
            message = stringResource(Res.string.delete_routine_session_message, groupedItem.sessions.size),
            confirmText = stringResource(Res.string.action_delete),
            onConfirm = {
                // Issue #591 follow-up: delete the whole routine
                // session by id so zero-rep ghost rows hidden by
                // the History filter are cleaned up too. Looping
                // over `groupedItem.sessions` would only delete
                // the visible rows.
                val profileId = groupedItem.sessions.firstOrNull()?.profileId
                if (profileId != null) {
                    onDeleteRoutineGroup(profileId, groupedItem.routineSessionId)
                }
                showDeleteDialog = false
            },
            onDismiss = { showDeleteDialog = false },
        )
    }
}

@Composable
private fun RackContextRow(
    session: WorkoutSession,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
) {
    val rackContext = session.rackContextText(weightUnit, formatWeight) ?: return
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            stringResource(Res.string.equipment_rack_title),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            rackContext,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * Snapshot items use [formatRackItemLine], the same line as the workout HUD.
 *
 * Sessions saved before rack snapshots have no items. Those keep a separate
 * line: aggregate added load and counterweight only, joined with " / ", and
 * with no item names.
 */
private fun WorkoutSession.rackContextText(
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
): String? {
    formatRackItemLine(
        items = decodeRackSnapshotItems(),
        weightUnit = weightUnit,
        formatWeight = formatWeight,
    )?.let { return it }

    val fallbackParts = buildList {
        if (externalAddedLoadKg > 0f) add("+${formatWeight(externalAddedLoadKg, weightUnit)}")
        if (counterweightKg > 0f) add("-${formatWeight(counterweightKg, weightUnit)}")
    }
    return fallbackParts.takeIf { it.isNotEmpty() }?.joinToString(" / ")
}

private fun WorkoutSession.decodeRackSnapshotItems(): List<RackItem> {
    if (rackItemsJson.isBlank() || rackItemsJson == "[]") return emptyList()
    return try {
        historyRackJson.decodeFromString<List<RackItem>>(rackItemsJson)
    } catch (_: SerializationException) {
        emptyList()
    } catch (_: IllegalArgumentException) {
        emptyList()
    }
}

/**
 * Biomechanics section for a single workout session.
 *
 * Guards against older sessions without biomechanics data (shows nothing).
 * Per-rep biomechanics data is lazy-loaded only when user expands the per-rep section
 * to avoid deserializing 101-point force curves for every session in the list.
 */
@Composable
private fun BiomechanicsSection(
    session: WorkoutSession,
    biomechanicsRepository: BiomechanicsRepository?,
) {
    // Only show for sessions that have biomechanics data (v0.5.0+)
    if (!session.hasBiomechanicsData) return

    Spacer(modifier = Modifier.height(Spacing.medium))

    var isRepBiomechanicsExpanded by remember { mutableStateOf(false) }
    // analytics-history-13: gate per-rep expand animation on reduceMotion
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion

    BiomechanicsHistorySummary(
        avgMcvMmS = session.avgMcvMmS,
        avgAsymmetryPercent = session.avgAsymmetryPercent,
        totalVelocityLossPercent = session.totalVelocityLossPercent,
        dominantSide = session.dominantSide,
        strengthProfile = session.strengthProfile,
        onExpandReps = { isRepBiomechanicsExpanded = !isRepBiomechanicsExpanded },
    )

    // Per-rep detail (lazy-loaded only when expanded)
    AnimatedVisibility(
        visible = isRepBiomechanicsExpanded,
        enter = if (reduceMotion) EnterTransition.None else expandVertically(animationSpec = ExpressiveMotion.SpringDefaultIntSize),
        exit = if (reduceMotion) ExitTransition.None else shrinkVertically(animationSpec = ExpressiveMotion.SpringDefaultIntSize),
    ) {
        var repBiomechanics by remember { mutableStateOf<List<BiomechanicsRepResult>>(emptyList()) }
        var isLoadingBiomechanics by remember { mutableStateOf(true) }

        LaunchedEffect(session.id, biomechanicsRepository) {
            isLoadingBiomechanics = true
            try {
                repBiomechanics = biomechanicsRepository?.getRepBiomechanics(session.id).orEmpty()
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                co.touchlab.kermit.Logger.e("HistoryTab") { "Failed to load biomechanics for session ${session.id}: ${e.message}" }
                repBiomechanics = emptyList()
            } finally {
                isLoadingBiomechanics = false
            }
        }

        RepBiomechanicsDetail(
            repResults = repBiomechanics,
            isLoading = isLoadingBiomechanics,
        )
    }
}

/**
 * #972: the Change/Clear (or Tag) label controls, shared by the single-session
 * history card header and each grouped routine session row so the two card
 * variants can't drift apart. Only the size tier differs: `compact` is the
 * dense per-session row (36.dp / labelMedium), the default is the card header
 * (40.dp / labelLarge).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JustLiftLabelControls(
    isLabeled: Boolean,
    compact: Boolean,
    onChange: () -> Unit,
    onClear: () -> Unit,
) {
    val labelStyle = if (compact) {
        MaterialTheme.typography.labelMedium
    } else {
        MaterialTheme.typography.labelLarge
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Spacing.extraSmall),
        verticalArrangement = Arrangement.spacedBy(Spacing.extraSmall),
    ) {
        if (isLabeled) {
            TextButton(
                onClick = onChange,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    stringResource(Res.string.action_change),
                    style = labelStyle,
                    fontWeight = FontWeight.Bold,
                )
            }
            TextButton(
                onClick = onClear,
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Text(
                    stringResource(Res.string.action_clear_label),
                    style = labelStyle,
                    fontWeight = FontWeight.Bold,
                )
            }
        } else {
            FilledTonalButton(
                onClick = onChange,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    stringResource(Res.string.action_tag),
                    style = labelStyle,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/**
 * Set count for one ungrouped history row.
 *
 * Just Lift and single-exercise sessions stay ungrouped, so each card is one
 * saved set. Show 1 when that set recorded working reps. A target of 0 (AMRAP)
 * is still one set. Do not divide working reps by the target: a partial set
 * would show 0, and a Just Lift set past the default target of 10 would show 2+.
 */
internal fun singleSessionHistorySetCount(reps: Int, workingReps: Int): Int =
    if (reps == 0 || workingReps > 0) 1 else 0

private fun formatTimestamp(timestamp: Long): String {
    // Format as "MMM dd, yyyy at HH:mm"
    val date = KmpUtils.formatTimestamp(timestamp, "MMM dd, yyyy")
    val time = KmpUtils.formatTimestamp(timestamp, "HH:mm")
    return "$date at $time"
}
