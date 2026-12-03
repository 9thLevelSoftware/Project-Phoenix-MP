package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.model.displayHeaviestKgPerCable
import com.devil.phoenixproject.domain.model.effectiveTotalVolumeKg
import com.devil.phoenixproject.domain.usecase.CurrentOneRepMax
import com.devil.phoenixproject.domain.usecase.CurrentOneRepMaxSource
import com.devil.phoenixproject.domain.usecase.ResolveCurrentOneRepMaxUseCase
import com.devil.phoenixproject.domain.usecase.estimatedOneRepMaxPerCableOrNull
import com.devil.phoenixproject.presentation.components.AnimatedActionButton
import com.devil.phoenixproject.presentation.components.PhoenixFilterPill
import com.devil.phoenixproject.presentation.components.PhoenixFlatCard
import com.devil.phoenixproject.presentation.components.PhoenixGroupCard
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixSectionTitle
import com.devil.phoenixproject.presentation.components.PhoenixSegmentedControl
import com.devil.phoenixproject.presentation.components.PhoenixStatusDot
import com.devil.phoenixproject.presentation.components.charts.ProgressionLineChart
import com.devil.phoenixproject.presentation.components.charts.VolumeTrendChart
import com.devil.phoenixproject.presentation.util.DurationFormatter
import com.devil.phoenixproject.presentation.util.WeightDisplayFormatter
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.presentation.viewmodel.MainViewModel
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import com.devil.phoenixproject.util.KmpUtils
import kotlin.coroutines.cancellation.CancellationException
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import projectphoenix.shared.generated.resources.*

internal data class ExerciseDetailOneRepMaxRequest(
    val exerciseId: String,
    val profileId: String,
    val completedSessions: List<WorkoutSession>,
    val isBodyweight: Boolean = false,
)

internal data class ExerciseDetailOneRepMaxLoadToken(
    val generation: Long,
    val request: ExerciseDetailOneRepMaxRequest,
)

internal class ExerciseDetailOneRepMaxLoadGate {
    private var generation = 0L
    private var active: ExerciseDetailOneRepMaxLoadToken? = null

    fun begin(request: ExerciseDetailOneRepMaxRequest): ExerciseDetailOneRepMaxLoadToken =
        ExerciseDetailOneRepMaxLoadToken(++generation, request).also { active = it }

    fun isCurrent(token: ExerciseDetailOneRepMaxLoadToken): Boolean = active == token
}

internal sealed interface ExerciseDetailOneRepMaxState {
    data object Loading : ExerciseDetailOneRepMaxState
    data class Ready(val resolution: CurrentOneRepMax?) : ExerciseDetailOneRepMaxState
    data object Failed : ExerciseDetailOneRepMaxState
}

internal suspend fun loadExerciseDetailOneRepMax(
    request: ExerciseDetailOneRepMaxRequest,
    gate: ExerciseDetailOneRepMaxLoadGate,
    resolve: suspend (exerciseId: String, profileId: String, isBodyweight: Boolean) -> CurrentOneRepMax?,
    publish: (ExerciseDetailOneRepMaxState) -> Unit,
) {
    val token = gate.begin(request)
    publish(ExerciseDetailOneRepMaxState.Loading)
    try {
        val resolution = resolve(request.exerciseId, request.profileId, request.isBodyweight)
        if (gate.isCurrent(token)) {
            publish(ExerciseDetailOneRepMaxState.Ready(resolution))
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        if (gate.isCurrent(token)) {
            publish(ExerciseDetailOneRepMaxState.Failed)
        }
    }
}

/**
 * Detail screen for a single exercise.
 * Shows 1RM progression, weight trend, volume chart, and workout history.
 * Supports toggling between Charts view and tabular Table view.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseDetailScreen(
    exerciseId: String,
    viewModel: MainViewModel,
    assessmentProfileId: String?,
    onNavigateToStrengthAssessment: (String) -> Unit,
) {
    val allWorkoutSessions by viewModel.allWorkoutSessions.collectAsState()
    val weightUnit by viewModel.weightUnit.collectAsState()
    val connectionState by viewModel.connectionState.collectAsState()
    val isConnected = connectionState is ConnectionState.Connected

    val profileId = assessmentProfileId
    val exerciseSessions = remember(allWorkoutSessions, exerciseId, profileId) {
        if (profileId == null) {
            emptyList()
        } else {
            allWorkoutSessions
                .asSequence()
                .filter { it.profileId == profileId && it.exerciseId == exerciseId }
                .filter { it.workingReps > 0 || it.totalReps > 0 }
                .sortedWith(
                    compareByDescending<WorkoutSession> { it.timestamp }
                        .thenByDescending { it.id },
                )
                .toList()
        }
    }

    // Get exercise name — null while the repository call is in flight
    val unknownExerciseLabel = stringResource(Res.string.exercise_unknown)
    var exerciseName by remember(exerciseId) { mutableStateOf<String?>(null) }
    var exerciseIsBodyweight by remember(exerciseId) { mutableStateOf(false) }
    LaunchedEffect(exerciseId) {
        val exercise = viewModel.exerciseRepository.getExerciseById(exerciseId)
        exerciseName = exercise?.name ?: unknownExerciseLabel
        exerciseIsBodyweight = exercise?.isBodyweight == true
    }

    // The exercise name is the screen's title; the shell's fallback shows until it resolves.
    DisposableEffect(exerciseName) {
        viewModel.updateTopBarTitle(exerciseName.orEmpty())
        onDispose {
            // Leave a title the next screen has already published.
            if (viewModel.topBarTitle.value == exerciseName) viewModel.updateTopBarTitle("")
        }
    }

    val resolveCurrentOneRepMax: ResolveCurrentOneRepMaxUseCase = koinInject()
    val loadGate = remember { ExerciseDetailOneRepMaxLoadGate() }
    val request = remember(exerciseId, profileId, exerciseSessions, exerciseIsBodyweight) {
        profileId?.let {
            ExerciseDetailOneRepMaxRequest(
                exerciseId = exerciseId,
                profileId = it,
                completedSessions = exerciseSessions,
                isBodyweight = exerciseIsBodyweight,
            )
        }
    }
    val stateHolder = remember(request) {
        mutableStateOf<ExerciseDetailOneRepMaxState>(
            ExerciseDetailOneRepMaxState.Loading,
        )
    }
    val oneRepMaxState by stateHolder

    LaunchedEffect(request, resolveCurrentOneRepMax) {
        val currentRequest = request ?: return@LaunchedEffect
        loadExerciseDetailOneRepMax(
            request = currentRequest,
            gate = loadGate,
            resolve = resolveCurrentOneRepMax::invoke,
            publish = { stateHolder.value = it },
        )
    }

    val validSessionEstimatesNewestFirst = remember(exerciseSessions, exerciseIsBodyweight) {
        exerciseSessions.mapNotNull { session ->
            session.estimatedOneRepMaxPerCableOrNull(exerciseIsBodyweight)
                ?.let { estimate -> session.timestamp to estimate }
        }
    }
    val oneRepMaxData = remember(validSessionEstimatesNewestFirst) {
        validSessionEstimatesNewestFirst.reversed()
    }
    val previousSessionOneRepMax =
        validSessionEstimatesNewestFirst.getOrNull(1)?.second

    // Weight-over-time trend data using saved per-cable load.
    val weightTrendData = remember(exerciseSessions, exerciseIsBodyweight) {
        exerciseSessions.mapNotNull { session ->
            val load = session.displayHeaviestKgPerCable(exerciseIsBodyweight)
            if (load > 0) {
                session.timestamp to load
            } else {
                null
            }
        }.reversed()
    }

    // Chronological sessions for volume chart
    val chronologicalSessions = remember(exerciseSessions) {
        exerciseSessions.reversed()
    }

    // View mode toggle: "charts" or "table"
    var viewMode by remember { mutableStateOf("charts") }

    ExerciseDetailContent(
        exerciseName = exerciseName,
        oneRepMaxState = oneRepMaxState,
        previousSessionOneRepMax = previousSessionOneRepMax,
        oneRepMaxData = oneRepMaxData,
        weightTrendData = weightTrendData,
        chronologicalSessions = chronologicalSessions,
        exerciseSessions = exerciseSessions,
        exerciseIsBodyweight = exerciseIsBodyweight,
        weightUnit = weightUnit,
        formatWeight = viewModel::formatWeight,
        isConnected = isConnected,
        assessmentProfileId = assessmentProfileId,
        onNavigateToStrengthAssessment = onNavigateToStrengthAssessment,
        viewMode = viewMode,
        onViewModeChange = { viewMode = it },
    )
}

@Composable
internal fun ExerciseDetailContent(
    exerciseName: String?,
    oneRepMaxState: ExerciseDetailOneRepMaxState,
    previousSessionOneRepMax: Float?,
    oneRepMaxData: List<Pair<Long, Float>>,
    weightTrendData: List<Pair<Long, Float>>,
    chronologicalSessions: List<WorkoutSession>,
    exerciseSessions: List<WorkoutSession>,
    exerciseIsBodyweight: Boolean,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
    isConnected: Boolean,
    assessmentProfileId: String?,
    onNavigateToStrengthAssessment: (String) -> Unit,
    viewMode: String,
    onViewModeChange: (String) -> Unit,
) {
    val blockModifier = Modifier.widthIn(max = PhoenixScreenDefaults.MaxContentWidth).fillMaxWidth()
    val sectionModifier = Modifier.padding(top = PhoenixScreenDefaults.SectionSpacing).then(blockModifier)

    PhoenixScreenBackground {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PhoenixScreenDefaults.ContentPadding,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The top bar truncates long names, so the full name also wraps here.
            if (exerciseName != null) {
                item {
                    Text(
                        exerciseName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = blockModifier,
                    )
                }
            }

            // 1RM Hero Card
            item {
                OneRepMaxCard(
                    state = oneRepMaxState,
                    previousSessionOneRepMax = previousSessionOneRepMax,
                    weightUnit = weightUnit,
                    formatWeight = formatWeight,
                    modifier = sectionModifier,
                )
            }

            // Assess 1RM button - launches VBT assessment wizard
            item {
                AnimatedActionButton(
                    label = stringResource(if (isConnected) Res.string.detail_assess_1rm else Res.string.detail_assess_1rm_connect),
                    icon = Icons.Outlined.FitnessCenter,
                    onClick = {
                        assessmentProfileId?.let(onNavigateToStrengthAssessment)
                    },
                    isPrimary = false,
                    enabled = isConnected && assessmentProfileId != null,
                    heightOverride = 60.dp,
                    allowTwoLineLabel = true,
                    modifier = sectionModifier,
                )
            }

            // View mode toggle
            item {
                ViewModeToggle(
                    viewMode = viewMode,
                    onViewModeChange = onViewModeChange,
                    modifier = sectionModifier,
                )
            }

            if (viewMode == "charts") {
                // 1RM Progression Chart
                if (oneRepMaxData.size >= 2) {
                    item {
                        ProgressionChartCard(
                            data = oneRepMaxData,
                            weightUnit = weightUnit,
                            formatWeight = formatWeight,
                            modifier = sectionModifier,
                        )
                    }
                }

                // Weight Trend Chart
                if (weightTrendData.size >= 2) {
                    item {
                        WeightTrendChartCard(
                            data = weightTrendData,
                            weightUnit = weightUnit,
                            formatWeight = formatWeight,
                            modifier = sectionModifier,
                        )
                    }
                }

                // Volume Progression Chart
                if (chronologicalSessions.isNotEmpty()) {
                    item {
                        VolumeChartCard(
                            sessions = chronologicalSessions,
                            weightUnit = weightUnit,
                            modifier = sectionModifier,
                        )
                    }
                }

                // History: the rows sit closer together than the sections do.
                item {
                    PhoenixSectionTitle(
                        stringResource(Res.string.detail_history_header),
                        modifier = sectionModifier,
                    )
                    if (exerciseSessions.isEmpty()) {
                        PhoenixMutedText(
                            stringResource(Res.string.detail_no_workout_history),
                            modifier = sectionModifier,
                        )
                    }
                }
                // The title sits right on the first row; later rows are a row gap apart.
                items(exerciseSessions, key = { it.id }) { session ->
                    val gap = if (session.id == exerciseSessions.first().id) 0.dp else PhoenixScreenDefaults.RowSpacing
                    SessionHistoryRow(
                        session = session,
                        weightUnit = weightUnit,
                        isBodyweight = exerciseIsBodyweight,
                        modifier = blockModifier.padding(top = gap),
                    )
                }
            } else {
                // Table view
                item {
                    ExerciseHistoryTable(
                        sessions = exerciseSessions,
                        weightUnit = weightUnit,
                        formatWeight = formatWeight,
                        isBodyweight = exerciseIsBodyweight,
                        modifier = sectionModifier,
                    )
                }
            }
        }
    }
}

@Composable
internal fun OneRepMaxCard(
    state: ExerciseDetailOneRepMaxState,
    previousSessionOneRepMax: Float?,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
    modifier: Modifier = Modifier,
) {
    val resolution = (state as? ExerciseDetailOneRepMaxState.Ready)?.resolution
    val delta = if (
        resolution?.source == CurrentOneRepMaxSource.SESSION &&
        previousSessionOneRepMax != null
    ) {
        resolution.perCableKg - previousSessionOneRepMax
    } else {
        null
    }

    val stacked = isCompactAccessibilityLayout() || LocalDensity.current.fontScale >= 1.3f

    PhoenixFlatCard(modifier = modifier) {
        if (stacked) {
            OneRepMaxValue(state, weightUnit, formatWeight)
            if (delta != null && delta != 0f) {
                OneRepMaxDelta(delta, weightUnit, formatWeight, Modifier.padding(top = 8.dp))
            }
        } else {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    OneRepMaxValue(state, weightUnit, formatWeight)
                }
                if (delta != null && delta != 0f) {
                    OneRepMaxDelta(delta, weightUnit, formatWeight)
                }
            }
        }
    }
}

@Composable
private fun OneRepMaxValue(
    state: ExerciseDetailOneRepMaxState,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
) {
    val resolution = (state as? ExerciseDetailOneRepMaxState.Ready)?.resolution
    Text(
        stringResource(Res.string.detail_estimated_1rm_header),
        style = MaterialTheme.typography.labelSmall,
        letterSpacing = 1.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (resolution != null) {
        Text(
            formatWeight(resolution.perCableKg, weightUnit),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        PhoenixMutedText(
            stringResource(
                when (resolution.source) {
                    CurrentOneRepMaxSource.VELOCITY -> Res.string.detail_source_velocity
                    CurrentOneRepMaxSource.ASSESSMENT -> Res.string.detail_source_assessment
                    CurrentOneRepMaxSource.SESSION -> Res.string.detail_source_session
                },
            ),
        )
    } else {
        Text(
            stringResource(
                when (state) {
                    is ExerciseDetailOneRepMaxState.Failed -> Res.string.detail_unable_to_load_1rm
                    is ExerciseDetailOneRepMaxState.Loading -> Res.string.detail_loading_ellipsis
                    is ExerciseDetailOneRepMaxState.Ready -> Res.string.label_no_data
                },
            ),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun OneRepMaxDelta(
    delta: Float,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
    modifier: Modifier = Modifier,
) {
    val isPositive = delta > 0
    val ink = if (isPositive) AccessibilityTheme.colors.success else AccessibilityTheme.colors.error
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (isPositive) {
                Icons.AutoMirrored.Filled.TrendingUp
            } else {
                Icons.AutoMirrored.Filled.TrendingDown
            },
            contentDescription = null,
            tint = ink,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(2.dp))
        Text(
            stringResource(
                Res.string.detail_delta_from_last,
                "${if (isPositive) "+" else ""}${formatWeight(delta, weightUnit)}",
            ),
            style = MaterialTheme.typography.labelLarge,
            color = ink,
        )
    }
}

@Composable
internal fun ProgressionChartCard(
    data: List<Pair<Long, Float>>,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
    modifier: Modifier = Modifier,
) {
    var selectedTimeRange by remember { mutableStateOf(TimeRange.DAYS_90) }

    // Filter data by time range
    val filteredData = remember(data, selectedTimeRange) {
        val now = kotlin.time.Clock.System.now().toEpochMilliseconds()
        val cutoff = when (selectedTimeRange) {
            TimeRange.DAYS_30 -> now - 30L * 24 * 60 * 60 * 1000
            TimeRange.DAYS_90 -> now - 90L * 24 * 60 * 60 * 1000
            TimeRange.YEAR_1 -> now - 365L * 24 * 60 * 60 * 1000
            TimeRange.ALL -> 0L
        }
        data.filter { it.first >= cutoff }
    }

    ChartSection(stringResource(Res.string.detail_chart_1rm_progression), modifier) {
        if (filteredData.size >= 2) {
            ProgressionLineChart(
                data = filteredData,
                weightUnit = weightUnit,
                formatWeight = formatWeight,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp),
            )
        }

        Spacer(Modifier.height(8.dp))

        // Time range selector
        if (isCompactAccessibilityLayout()) {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TimeRange.entries.forEach { range ->
                    PhoenixFilterPill(
                        label = range.label,
                        selected = selectedTimeRange == range,
                        onClick = { selectedTimeRange = range },
                        role = Role.RadioButton,
                    )
                }
            }
        } else {
            PhoenixSegmentedControl(
                options = TimeRange.entries,
                selected = selectedTimeRange,
                onSelect = { selectedTimeRange = it },
                label = { it.label },
            )
        }
    }
}

/** A chart under its section title. */
@Composable
private fun ChartSection(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = modifier) {
        PhoenixSectionTitle(title)
        PhoenixFlatCard(content = content)
    }
}

@Composable
internal fun ViewModeToggle(viewMode: String, onViewModeChange: (String) -> Unit, modifier: Modifier = Modifier) {
    PhoenixSegmentedControl(
        options = listOf("charts", "table"),
        selected = viewMode,
        onSelect = onViewModeChange,
        label = { stringResource(if (it == "charts") Res.string.label_charts else Res.string.label_table) },
        modifier = modifier,
    )
}

@Composable
private fun WeightTrendChartCard(
    data: List<Pair<Long, Float>>,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
    modifier: Modifier = Modifier,
) {
    ChartSection(stringResource(Res.string.detail_chart_weight_trend), modifier) {
        ProgressionLineChart(
            data = data,
            weightUnit = weightUnit,
            formatWeight = formatWeight,
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp),
            lineColor = MaterialTheme.colorScheme.tertiary,
            fillColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f),
        )
    }
}

@Composable
internal fun VolumeChartCard(sessions: List<WorkoutSession>, weightUnit: WeightUnit, modifier: Modifier = Modifier) {
    ChartSection(stringResource(Res.string.detail_chart_volume), modifier) {
        VolumeTrendChart(
            workoutSessions = sessions,
            weightUnit = weightUnit,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ExerciseHistoryTable(
    sessions: List<WorkoutSession>,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
    isBodyweight: Boolean,
    modifier: Modifier = Modifier,
) {
    if (sessions.isEmpty()) {
        PhoenixMutedText(stringResource(Res.string.detail_no_workout_history), modifier = modifier)
        return
    }

    Column(modifier = modifier) {
        PhoenixSectionTitle(stringResource(Res.string.detail_session_data_header))
        PhoenixGroupCard {
            // Horizontally scrollable to handle narrow screens
            val scrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scrollState),
            ) {
                val weightUnitLabel = stringResource(
                    if (weightUnit == WeightUnit.LB) Res.string.label_lbs else Res.string.label_kg,
                )
                // Header row
                Row(
                    modifier = Modifier
                        .widthIn(min = 500.dp)
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                            RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp),
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    TableHeaderCell(stringResource(Res.string.recent_sessions_col_date), Modifier.weight(1.5f))
                    TableHeaderCell(stringResource(Res.string.detail_table_weight_unit, weightUnitLabel), Modifier.weight(1f))
                    TableHeaderCell(stringResource(Res.string.label_reps), Modifier.weight(0.7f))
                    TableHeaderCell(stringResource(Res.string.detail_table_volume_unit, weightUnitLabel), Modifier.weight(1f))
                    TableHeaderCell(stringResource(Res.string.detail_table_1rm_unit, weightUnitLabel), Modifier.weight(1f))
                    TableHeaderCell(stringResource(Res.string.summary_stat_mode), Modifier.weight(1f))
                }

                // Data rows
                sessions.forEachIndexed { index, session ->
                    val bgColor = if (index % 2 == 0) {
                        MaterialTheme.colorScheme.surfaceContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.4f)
                    }
                    val bottomShape = if (index == sessions.lastIndex) {
                        RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp)
                    } else {
                        RoundedCornerShape(0.dp)
                    }

                    Row(
                        modifier = Modifier
                            .widthIn(min = 500.dp)
                            .background(bgColor, bottomShape)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TableCell(
                            KmpUtils.formatTimestamp(session.timestamp, "MMM dd, yyyy"),
                            Modifier.weight(1.5f),
                        )
                        TableCell(
                            WeightDisplayFormatter.formatDisplayWeight(
                                session.displayHeaviestKgPerCable(isBodyweight),
                                weightUnit,
                            ),
                            Modifier.weight(1f),
                        )
                        TableCell(
                            session.workingReps.toString(),
                            Modifier.weight(0.7f),
                        )
                        TableCell(
                            formatWeight(session.effectiveTotalVolumeKg(), weightUnit),
                            Modifier.weight(1f),
                        )
                        TableCell(
                            session.estimatedOneRepMaxPerCableOrNull(isBodyweight)
                                ?.let { formatWeight(it, weightUnit) }
                                ?: "-",
                            Modifier.weight(1f),
                        )
                        TableCell(
                            session.mode,
                            Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TableHeaderCell(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Start,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
private fun TableCell(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Start,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
internal fun SessionHistoryRow(
    session: WorkoutSession,
    weightUnit: WeightUnit,
    isBodyweight: Boolean,
    modifier: Modifier = Modifier,
) {
    var isExpanded by remember { mutableStateOf(false) }

    PhoenixRowSurface(modifier = modifier, onClick = { isExpanded = !isExpanded }) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PhoenixStatusDot(MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    val unitLabel = stringResource(
                        if (weightUnit == WeightUnit.LB) Res.string.label_lbs else Res.string.label_kg,
                    )
                    val load = WeightDisplayFormatter.formatDisplayWeight(session.displayHeaviestKgPerCable(isBodyweight), weightUnit)
                    Text(
                        stringResource(Res.string.detail_session_weight_reps, "$load $unitLabel", session.workingReps),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    PhoenixMutedText("${KmpUtils.formatTimestamp(session.timestamp, "MMM dd, yyyy")} • ${session.mode}")
                }
                Icon(
                    if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = stringResource(if (isExpanded) Res.string.cd_collapse else Res.string.cd_expand),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }

            // Expanded details
            if (isExpanded) {
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    DetailItem(stringResource(Res.string.summary_stat_mode), session.mode)
                    DetailItem(stringResource(Res.string.insights_total_reps), session.workingReps.toString())
                    DetailItem(stringResource(Res.string.label_duration), DurationFormatter.formatDuration(session.duration))
                }
            }
        }
    }
}

@Composable
private fun DetailItem(label: String, value: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

// Helpers

private enum class TimeRange(val label: String) {
    DAYS_30("30d"),
    DAYS_90("90d"),
    YEAR_1("1y"),
    ALL("All"),
}
