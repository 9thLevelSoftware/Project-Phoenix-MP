package com.devil.phoenixproject.presentation.screen

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.FlowRow
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixFlatCard
import com.devil.phoenixproject.presentation.components.PhoenixFilterPill
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.collectAsState
import com.devil.phoenixproject.domain.analytics.TotalVolumePeriod
import com.devil.phoenixproject.domain.analytics.buildTotalVolumeSeries
import com.devil.phoenixproject.presentation.manager.FullHistoryState
import com.devil.phoenixproject.presentation.components.DashboardVolumeBucket
import com.devil.phoenixproject.presentation.components.DashboardVolumeCard
import com.devil.phoenixproject.presentation.components.DashboardVolumePeriod
import com.devil.phoenixproject.presentation.components.DashboardVolumeSeries
import com.devil.phoenixproject.presentation.components.DashboardVolumeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.datetime.plus
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.domain.model.PersonalRecord
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.presentation.components.ConsistencyGaugeCard
import com.devil.phoenixproject.presentation.components.MuscleBalanceRadarCard
import com.devil.phoenixproject.presentation.components.ThisWeekSummaryCard
import com.devil.phoenixproject.presentation.components.TotalVolumeCard
import com.devil.phoenixproject.presentation.components.TrendsMovingNotice
import com.devil.phoenixproject.presentation.components.VolumeVsIntensityCard
import com.devil.phoenixproject.presentation.components.WorkoutModeDistributionCard
import com.devil.phoenixproject.presentation.components.charts.HistoryTimePeriod
import com.devil.phoenixproject.ui.theme.Spacing
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.insights_consistency_so_what
import projectphoenix.shared.generated.resources.insights_consistency_time
import projectphoenix.shared.generated.resources.insights_mode_dist_so_what
import projectphoenix.shared.generated.resources.insights_no_insights_message
import projectphoenix.shared.generated.resources.insights_no_insights_title
import projectphoenix.shared.generated.resources.insights_performance_trends_so_what
import projectphoenix.shared.generated.resources.insights_performance_trends_time
import projectphoenix.shared.generated.resources.insights_volume_history_so_what
import projectphoenix.shared.generated.resources.insights_weekly_snapshot_so_what
import projectphoenix.shared.generated.resources.insights_weekly_snapshot_time
import projectphoenix.shared.generated.resources.insights_workload_intensity_so_what
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime

/** Keeps a block no wider than the Home content column. */
@Composable
private fun ResponsiveCardWrapper(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier = modifier.widthIn(max = PhoenixScreenDefaults.MaxContentWidth).fillMaxWidth()) {
        content()
    }
}

/** A card followed by one muted line: the timeframe it covers and what to do with it. */
@Composable
private fun InsightWithTakeaway(timeframe: String, takeaway: String, card: @Composable () -> Unit) {
    ResponsiveCardWrapper {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
            card()
            PhoenixMutedText("$timeframe • $takeaway", modifier = Modifier.padding(horizontal = 2.dp))
        }
    }
}

/**
 * Improved Insights Tab - Clear, actionable analytics with proper formatting
 */
@Composable
fun InsightsTab(
    prs: List<PersonalRecord>,
    workoutSessions: List<WorkoutSession>,
    exerciseRepository: ExerciseRepository,
    modifier: Modifier = Modifier,
    weightUnit: WeightUnit = WeightUnit.KG,
    fullHistoryState: FullHistoryState,
    activeProfileId: String,
    onRetryFullHistory: () -> Unit,
) {
    var selectedPeriod by remember { mutableStateOf(HistoryTimePeriod.ALL) }
    var volumePeriod by remember { mutableStateOf(DashboardVolumePeriod.WEEK) }
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    var clockTick by remember { mutableStateOf(0L) }
    LaunchedEffect(lifecycleState) {
        if (lifecycleState.isAtLeast(Lifecycle.State.RESUMED)) {
            while (true) {
                clockTick++
                val zone = TimeZone.currentSystemDefault()
                val now = Instant.fromEpochMilliseconds(currentTimeMillis())
                val nextMidnight = now.toLocalDateTime(zone).date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
                delay((nextMidnight.toEpochMilliseconds() - now.toEpochMilliseconds()).coerceIn(1L, 60_000L))
            }
        }
    }
    var volumeState by remember(fullHistoryState, activeProfileId, volumePeriod) { mutableStateOf<DashboardVolumeState>(DashboardVolumeState.Loading) }
    LaunchedEffect(fullHistoryState, activeProfileId, volumePeriod, clockTick) {
        volumeState = when {
            fullHistoryState.profileId != activeProfileId -> DashboardVolumeState.Loading
            fullHistoryState is FullHistoryState.Failed -> DashboardVolumeState.Failed
            fullHistoryState is FullHistoryState.Ready -> {
                val rows = fullHistoryState.sessions
                val result = withContext(Dispatchers.Default) {
                    buildTotalVolumeSeries(rows, TotalVolumePeriod.valueOf(volumePeriod.name), Instant.fromEpochMilliseconds(currentTimeMillis()), TimeZone.currentSystemDefault())
                }
                DashboardVolumeState.Ready(DashboardVolumeSeries(result.startDate.toString(), result.endDate.toString(), result.workoutCount, result.totalVolumeKg, result.buckets.map { DashboardVolumeBucket(it.startDate.toString(), it.endDate.toString(), it.volumeKg) }))
            }
            else -> DashboardVolumeState.Loading
        }
    }

    // Filter sessions by selected time period
    val filteredSessions = remember(workoutSessions, selectedPeriod) {
        if (selectedPeriod == HistoryTimePeriod.ALL) {
            workoutSessions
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
            val cutoffEpoch = cutoff.atStartOfDayIn(
                TimeZone.currentSystemDefault(),
            ).toEpochMilliseconds()
            workoutSessions.filter { it.timestamp >= cutoffEpoch }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PhoenixScreenDefaults.ContentPadding,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing),
    ) {
        item { ResponsiveCardWrapper { TrendsMovingNotice() } }

        // Time period filter pills
        item {
            ResponsiveCardWrapper {
                HistoryPeriodPills(selected = selectedPeriod, onSelect = { selectedPeriod = it })
            }
        }

        // This Week Summary Card - week-over-week comparison
        item {
            InsightWithTakeaway(
                stringResource(Res.string.insights_weekly_snapshot_time),
                stringResource(Res.string.insights_weekly_snapshot_so_what),
            ) {
                ThisWeekSummaryCard(
                    workoutSessions = workoutSessions,
                    personalRecords = prs,
                    weightUnit = weightUnit,
                )
            }
        }

        // Muscle Balance Radar Chart
        if (prs.isNotEmpty()) {
            item {
                InsightWithTakeaway(
                    stringResource(Res.string.insights_performance_trends_time),
                    stringResource(Res.string.insights_performance_trends_so_what),
                ) {
                    MuscleBalanceRadarCard(personalRecords = prs, exerciseRepository = exerciseRepository)
                }
            }
        }

        // Workout Consistency Gauge
        item {
            InsightWithTakeaway(
                stringResource(Res.string.insights_consistency_time),
                stringResource(Res.string.insights_consistency_so_what),
            ) {
                ConsistencyGaugeCard(workoutSessions = workoutSessions)
            }
        }

        if (filteredSessions.isNotEmpty()) {
            // Volume vs Intensity Combo Chart
            item {
                InsightWithTakeaway(
                    selectedPeriod.label,
                    stringResource(Res.string.insights_workload_intensity_so_what),
                ) {
                    VolumeVsIntensityCard(workoutSessions = filteredSessions, weightUnit = weightUnit)
                }
            }


            // Workout mode breakdown
            item {
                InsightWithTakeaway(
                    selectedPeriod.label,
                    stringResource(Res.string.insights_mode_dist_so_what),
                ) {
                    WorkoutModeDistributionCard(workoutSessions = filteredSessions)
                }
            }
        }

        item {
            ResponsiveCardWrapper {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
                    DashboardVolumeCard(volumeState, volumePeriod, { volumePeriod = it }, weightUnit, onRetryFullHistory)
                    PhoenixMutedText(stringResource(Res.string.insights_volume_history_so_what), modifier = Modifier.padding(horizontal = 2.dp))
                }
            }
        }

        // Empty state
        if (prs.isEmpty() && workoutSessions.isEmpty() && fullHistoryState.profileId == activeProfileId && (fullHistoryState as? FullHistoryState.Ready)?.sessions?.isEmpty() == true) {
            item {
                ResponsiveCardWrapper {
                    PhoenixFlatCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(24.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(Spacing.small),
                        ) {
                            Icon(
                                Icons.Default.Insights,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(48.dp),
                            )
                            Text(
                                text = stringResource(Res.string.insights_no_insights_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            PhoenixMutedText(
                                stringResource(Res.string.insights_no_insights_message),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The period filter shared by the Dashboard and History tabs. */
@Composable
internal fun HistoryPeriodPills(selected: HistoryTimePeriod, onSelect: (HistoryTimePeriod) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.small),
        verticalArrangement = Arrangement.spacedBy(Spacing.small),
    ) {
        HistoryTimePeriod.entries.forEach { period ->
            PhoenixFilterPill(
                label = period.label,
                selected = selected == period,
                onClick = { onSelect(period) },
                role = Role.RadioButton,
            )
        }
    }
}
