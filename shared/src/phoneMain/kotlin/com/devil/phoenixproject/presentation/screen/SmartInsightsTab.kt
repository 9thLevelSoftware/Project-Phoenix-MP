package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.repository.SmartSuggestionsRepository
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.domain.model.BalanceAnalysis
import com.devil.phoenixproject.domain.model.NeglectedExercise
import com.devil.phoenixproject.domain.model.PlateauDetection
import com.devil.phoenixproject.domain.model.SessionSummary
import com.devil.phoenixproject.domain.model.TimeOfDayAnalysis
import com.devil.phoenixproject.domain.model.TimeWindow
import com.devil.phoenixproject.domain.model.WeeklyVolumeReport
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.domain.premium.ReadinessEngine
import com.devil.phoenixproject.domain.premium.SmartSuggestionsEngine
import com.devil.phoenixproject.presentation.components.EmptyState
import com.devil.phoenixproject.presentation.components.LoadingIndicator
import com.devil.phoenixproject.presentation.components.LoadingIndicatorSize
import com.devil.phoenixproject.presentation.components.PhoenixActivityRow
import com.devil.phoenixproject.presentation.components.PhoenixFlatCard
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixSectionTitle
import com.devil.phoenixproject.presentation.components.PhoenixStatusDot
import com.devil.phoenixproject.presentation.components.ReadinessBriefingCard
import com.devil.phoenixproject.presentation.components.TrendsMovingNotice
import com.devil.phoenixproject.presentation.util.SmartInsightsWeightText
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import com.devil.phoenixproject.ui.theme.DataColors
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.util.rethrowIfCancellation
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.action_retry
import projectphoenix.shared.generated.resources.great_variety
import projectphoenix.shared.generated.resources.insights_best_window
import projectphoenix.shared.generated.resources.insights_col_muscle_group
import projectphoenix.shared.generated.resources.insights_col_reps
import projectphoenix.shared.generated.resources.insights_col_sets
import projectphoenix.shared.generated.resources.insights_col_total
import projectphoenix.shared.generated.resources.insights_days_ago
import projectphoenix.shared.generated.resources.insights_error_message
import projectphoenix.shared.generated.resources.insights_error_title
import projectphoenix.shared.generated.resources.insights_exercise_variety
import projectphoenix.shared.generated.resources.insights_legs
import projectphoenix.shared.generated.resources.insights_need_more_sessions
import projectphoenix.shared.generated.resources.insights_perform_best_in
import projectphoenix.shared.generated.resources.insights_plateau_alert
import projectphoenix.shared.generated.resources.insights_pull
import projectphoenix.shared.generated.resources.insights_push
import projectphoenix.shared.generated.resources.insights_training_balance
import projectphoenix.shared.generated.resources.insights_weekly_volume
import projectphoenix.shared.generated.resources.insights_well_balanced
import projectphoenix.shared.generated.resources.no_balance_data
import projectphoenix.shared.generated.resources.no_plateaus
import projectphoenix.shared.generated.resources.no_workouts_this_week
import projectphoenix.shared.generated.resources.smart_insights_balance_so_what
import projectphoenix.shared.generated.resources.smart_insights_best_window_so_what
import projectphoenix.shared.generated.resources.smart_insights_last_28_days
import projectphoenix.shared.generated.resources.smart_insights_last_7_days
import projectphoenix.shared.generated.resources.smart_insights_plateau_at
import projectphoenix.shared.generated.resources.smart_insights_plateau_so_what
import projectphoenix.shared.generated.resources.smart_insights_readiness_so_what
import projectphoenix.shared.generated.resources.smart_insights_readiness_time
import projectphoenix.shared.generated.resources.smart_insights_readiness_title
import projectphoenix.shared.generated.resources.smart_insights_recent_sessions
import projectphoenix.shared.generated.resources.smart_insights_sets_reps
import projectphoenix.shared.generated.resources.smart_insights_variety_so_what
import projectphoenix.shared.generated.resources.smart_insights_weekly_volume_so_what
import projectphoenix.shared.generated.resources.smart_insights_window_afternoon
import projectphoenix.shared.generated.resources.smart_insights_window_early_morning
import projectphoenix.shared.generated.resources.smart_insights_window_evening
import projectphoenix.shared.generated.resources.smart_insights_window_morning
import projectphoenix.shared.generated.resources.smart_insights_window_night
import projectphoenix.shared.generated.resources.smart_insights_window_range_afternoon
import projectphoenix.shared.generated.resources.smart_insights_window_range_early_morning
import projectphoenix.shared.generated.resources.smart_insights_window_range_evening
import projectphoenix.shared.generated.resources.smart_insights_window_range_morning
import projectphoenix.shared.generated.resources.smart_insights_window_range_night

/**
 * Smart Insights Tab - training insights powered by SmartSuggestionsEngine and ReadinessEngine.
 *
 * Displays 6 insight sections:
 * 1. Weekly Volume per muscle group (SUGG-01)
 * 2. Push/Pull/Legs Balance Analysis (SUGG-02)
 * 3. Neglected Exercises (SUGG-03)
 * 4. Plateau Detection (SUGG-04)
 * 5. Time-of-Day Optimal Training Window (SUGG-05)
 * 6. Training Readiness / ACWR (ACWR-01)
 */
@Composable
fun SmartInsightsTab(
    weightUnit: WeightUnit,
    modifier: Modifier = Modifier,
) {
    SmartInsightsContent(weightUnit = weightUnit, modifier = modifier)
}

@Composable
private fun SmartInsightsContent(
    weightUnit: WeightUnit,
    modifier: Modifier = Modifier,
) {
    val repository: SmartSuggestionsRepository = koinInject()
    val userProfileRepository: UserProfileRepository = koinInject()
    val activeProfile by userProfileRepository.activeProfile.collectAsState()
    val profileId = activeProfile?.id ?: "default"

    var insightsAnchorNowMs by remember { mutableStateOf<Long?>(null) }
    val twentyEightDaysMs = 28L * 24 * 60 * 60 * 1000

    var isLoading by remember { mutableStateOf(true) }
    var hasError by remember { mutableStateOf(false) }
    var retryKey by remember { mutableStateOf(0) }
    var sessionSummaries by remember { mutableStateOf<List<SessionSummary>>(emptyList()) }
    var exerciseLastPerformed by remember { mutableStateOf<List<SessionSummary>>(emptyList()) }
    var weightHistory by remember { mutableStateOf<List<SessionSummary>>(emptyList()) }

    LaunchedEffect(profileId, retryKey) {
        // Option A: fetch a broad 28-day slice once, then compute every card's time window from
        // the exact same anchor timestamp. This avoids drift where query and computation use
        // slightly different "now" values.
        isLoading = true
        hasError = false
        insightsAnchorNowMs = null
        sessionSummaries = emptyList()
        exerciseLastPerformed = emptyList()
        weightHistory = emptyList()
        val snapshotNowMs = currentTimeMillis()

        try {
            val (fetchedSessions, fetchedLastPerformed, fetchedWeightHistory) =
                withContext(Dispatchers.IO) {
                    Triple(
                        repository.getSessionSummariesSince(snapshotNowMs - twentyEightDaysMs, profileId),
                        repository.getExerciseLastPerformed(profileId),
                        repository.getExerciseWeightHistory(profileId),
                    )
                }

            sessionSummaries = fetchedSessions
            exerciseLastPerformed = fetchedLastPerformed
            weightHistory = fetchedWeightHistory
            insightsAnchorNowMs = snapshotNowMs
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            // DB or IO failure — surface error state instead of infinite spinner (lens-state-patterns-3)
            hasError = true
        } finally {
            isLoading = false
        }
    }

    val anchorNowMs = insightsAnchorNowMs

    if (hasError) {
        PhoenixScreenBackground(modifier) {
            EmptyState(
                icon = Icons.Default.Warning,
                title = stringResource(Res.string.insights_error_title),
                message = stringResource(Res.string.insights_error_message),
                actionText = stringResource(Res.string.action_retry),
                onAction = { retryKey++ },
                modifier = Modifier.fillMaxSize(),
            )
        }
        return
    }

    if (isLoading || anchorNowMs == null) {
        PhoenixScreenBackground(modifier) {
            LoadingIndicator(LoadingIndicatorSize.Large, modifier = Modifier.align(Alignment.Center))
        }
        return
    }

    // Compute all insights from the same fetch anchor timestamp (Option A).
    val weeklyVolume = remember(sessionSummaries, anchorNowMs) {
        SmartSuggestionsEngine.computeWeeklyVolume(sessionSummaries, anchorNowMs)
    }
    val balanceAnalysis = remember(sessionSummaries, anchorNowMs) {
        SmartSuggestionsEngine.analyzeBalance(sessionSummaries, anchorNowMs)
    }
    val neglectedExercises = remember(exerciseLastPerformed, anchorNowMs) {
        SmartSuggestionsEngine.findNeglectedExercises(exerciseLastPerformed, anchorNowMs)
    }
    val plateaus = remember(weightHistory) {
        SmartSuggestionsEngine.detectPlateaus(weightHistory)
    }
    val timeOfDay = remember(sessionSummaries) {
        SmartSuggestionsEngine.analyzeTimeOfDay(sessionSummaries)
    }

    val readiness = remember(sessionSummaries, anchorNowMs) {
        ReadinessEngine.computeReadiness(sessionSummaries, anchorNowMs)
    }
    val blockModifier = Modifier.widthIn(max = PhoenixScreenDefaults.MaxContentWidth).fillMaxWidth()

    PhoenixScreenBackground(modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing),
            contentPadding = PhoenixScreenDefaults.ContentPadding,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item { TrendsMovingNotice(blockModifier) }
            // Section A: Weekly Volume (SUGG-01)
            item { WeeklyVolumeSection(weeklyVolume, weightUnit, blockModifier) }
            // Section B: Balance Analysis (SUGG-02)
            item { BalanceSection(balanceAnalysis, blockModifier) }
            // Section C: Neglected Exercises (SUGG-03)
            item { NeglectedExercisesSection(neglectedExercises, blockModifier) }
            // Section D: Plateau Detection (SUGG-04)
            item { PlateauSection(plateaus, weightUnit, blockModifier) }
            // Section E: Optimal Training Time (SUGG-05)
            item { TimeOfDaySection(timeOfDay, blockModifier) }
            // Section F: Training Readiness / ACWR (ACWR-01)
            item {
                InsightSection(
                    title = stringResource(Res.string.smart_insights_readiness_title),
                    caption = insightCaption(
                        Res.string.smart_insights_readiness_time,
                        Res.string.smart_insights_readiness_so_what,
                    ),
                    modifier = blockModifier,
                ) {
                    ReadinessBriefingCard(readinessResult = readiness, weightUnit = weightUnit)
                }
            }
        }
    }
}

/** One insight: a section title, its content and one muted "timeframe • advice" line. */
@Composable
private fun InsightSection(
    title: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier) {
        PhoenixSectionTitle(title)
        content()
        if (caption != null) {
            PhoenixMutedText(caption, modifier = Modifier.padding(start = 2.dp, top = 8.dp, end = 2.dp))
        }
    }
}

@Composable
private fun insightCaption(timeframe: StringResource, advice: StringResource): String =
    "${stringResource(timeframe)} • ${stringResource(advice)}"

// ---- Section A: Weekly Volume ----

@Composable
private fun WeeklyVolumeSection(report: WeeklyVolumeReport, weightUnit: WeightUnit, modifier: Modifier) {
    val empty = report.volumes.isEmpty()
    InsightSection(
        title = stringResource(Res.string.insights_weekly_volume),
        caption = if (empty) {
            null
        } else {
            insightCaption(Res.string.smart_insights_last_7_days, Res.string.smart_insights_weekly_volume_so_what)
        },
        modifier = modifier,
    ) {
        if (empty) {
            PhoenixMutedText(stringResource(Res.string.no_workouts_this_week))
        } else {
            PhoenixFlatCard(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (isCompactAccessibilityLayout()) {
                    StackedVolumeRows(report, weightUnit)
                } else {
                    VolumeTable(report, weightUnit)
                }
            }
        }
    }
}

@Composable
private fun StackedVolumeRows(report: WeeklyVolumeReport, weightUnit: WeightUnit) {
    val unitLabel = SmartInsightsWeightText.unitLabel(weightUnit)
    report.volumes.forEach { vol ->
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    vol.muscleGroup,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f).padding(end = Spacing.small),
                )
                Text(
                    "${SmartInsightsWeightText.volumeAmount(vol.totalKg, weightUnit)} $unitLabel",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            PhoenixMutedText(stringResource(Res.string.smart_insights_sets_reps, vol.sets, vol.reps))
        }
    }
}

@Composable
private fun VolumeTable(report: WeeklyVolumeReport, weightUnit: WeightUnit) {
    VolumeTableRow(
        cells = listOf(
            stringResource(Res.string.insights_col_muscle_group),
            stringResource(Res.string.insights_col_sets),
            stringResource(Res.string.insights_col_reps),
            stringResource(Res.string.insights_col_total, SmartInsightsWeightText.unitLabel(weightUnit)),
        ),
        header = true,
    )
    report.volumes.forEach { vol ->
        VolumeTableRow(
            cells = listOf(
                vol.muscleGroup,
                "${vol.sets}",
                "${vol.reps}",
                SmartInsightsWeightText.volumeAmount(vol.totalKg, weightUnit),
            ),
        )
    }
}

@Composable
private fun VolumeTableRow(cells: List<String>, header: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        cells.forEachIndexed { column, text ->
            val name = column == 0
            Text(
                text,
                style = when {
                    header -> MaterialTheme.typography.labelSmall
                    name -> MaterialTheme.typography.bodyMedium
                    else -> MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
                },
                fontWeight = if (!header && !name) FontWeight.SemiBold else null,
                color = if (header) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                textAlign = if (name) TextAlign.Start else TextAlign.End,
                modifier = Modifier.weight(if (name) 1.6f else 1f),
            )
        }
    }
}

// ---- Section B: Balance Analysis ----

/**
 * Integer labels for the push / pull / legs balance bars.
 *
 * Push and pull are rounded to the nearest percent. Legs is `100 - push - pull`,
 * clamped to 0..100, so the three labels sum to 100 and the last one cannot go
 * negative. A non-positive or non-finite total returns null; the card keeps the empty placeholder.
 */
internal fun balanceSharePercents(
    pushVolume: Float,
    pullVolume: Float,
    legsVolume: Float,
): BalanceSharePercents? {
    val total = pushVolume + pullVolume + legsVolume
    // roundToInt() throws on NaN, and NaN <= 0f is false: treat a non-finite
    // total like an empty one instead of crashing the card.
    if (!total.isFinite() || total <= 0f) return null
    val push = (pushVolume / total * 100f).roundToInt().coerceIn(0, 100)
    // Cap pull at the points left after push so a pair of round-ups cannot
    // force the legs remainder below zero.
    val pull = (pullVolume / total * 100f).roundToInt().coerceIn(0, 100 - push)
    val legs = (100 - push - pull).coerceIn(0, 100)
    return BalanceSharePercents(push = push, pull = pull, legs = legs)
}

internal data class BalanceSharePercents(
    val push: Int,
    val pull: Int,
    val legs: Int,
)

@Composable
private fun BalanceSection(analysis: BalanceAnalysis, modifier: Modifier) {
    val total = analysis.pushVolume + analysis.pullVolume + analysis.legsVolume
    val shares = balanceSharePercents(analysis.pushVolume, analysis.pullVolume, analysis.legsVolume)
    InsightSection(
        title = stringResource(Res.string.insights_training_balance),
        caption = shares?.let {
            insightCaption(Res.string.smart_insights_last_28_days, Res.string.smart_insights_balance_so_what)
        },
        modifier = modifier,
    ) {
        if (shares == null) {
            PhoenixMutedText(stringResource(Res.string.no_balance_data))
        } else {
            PhoenixFlatCard(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ShareBar(stringResource(Res.string.insights_push), "${shares.push}%", analysis.pushVolume / total)
                ShareBar(stringResource(Res.string.insights_pull), "${shares.pull}%", analysis.pullVolume / total)
                ShareBar(stringResource(Res.string.insights_legs), "${shares.legs}%", analysis.legsVolume / total)

                if (analysis.imbalances.isEmpty()) {
                    PhoenixMutedText(stringResource(Res.string.insights_well_balanced))
                } else {
                    analysis.imbalances.forEach { imbalance ->
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(
                                Icons.Default.Warning,
                                contentDescription = null,
                                tint = AccessibilityTheme.colors.warning,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(Spacing.small))
                            PhoenixMutedText(imbalance.suggestion)
                        }
                    }
                }
            }
        }
    }
}

/** A labelled value over an 8dp proportional bar. */
@Composable
private fun ShareBar(label: String, value: String, fraction: Float, barColor: Color = DataColors.Volume) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .clip(CircleShape)
                    .background(barColor),
            )
        }
    }
}

// ---- Section C: Neglected Exercises ----

@Composable
private fun NeglectedExercisesSection(neglected: List<NeglectedExercise>, modifier: Modifier) {
    InsightSection(
        title = stringResource(Res.string.insights_exercise_variety),
        caption = if (neglected.isEmpty()) {
            null
        } else {
            insightCaption(Res.string.smart_insights_last_28_days, Res.string.smart_insights_variety_so_what)
        },
        modifier = modifier,
    ) {
        if (neglected.isEmpty()) {
            PhoenixMutedText(stringResource(Res.string.great_variety))
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
                neglected.take(5).forEach { exercise ->
                    val overdue = exercise.daysSinceLastPerformed > 30
                    PhoenixActivityRow(
                        title = exercise.exerciseName,
                        details = listOf(exercise.muscleGroup.replaceFirstChar { it.uppercase() }),
                        dotColor = if (overdue) {
                            AccessibilityTheme.colors.warning
                        } else {
                            MaterialTheme.colorScheme.secondary
                        },
                        trailing = {
                            PhoenixMutedText(
                                stringResource(Res.string.insights_days_ago, exercise.daysSinceLastPerformed),
                            )
                        },
                    )
                }
            }
        }
    }
}

// ---- Section D: Plateau Detection ----

@Composable
private fun PlateauSection(plateaus: List<PlateauDetection>, weightUnit: WeightUnit, modifier: Modifier) {
    InsightSection(
        title = stringResource(Res.string.insights_plateau_alert),
        caption = if (plateaus.isEmpty()) {
            null
        } else {
            insightCaption(Res.string.smart_insights_recent_sessions, Res.string.smart_insights_plateau_so_what)
        },
        modifier = modifier,
    ) {
        if (plateaus.isEmpty()) {
            PhoenixMutedText(stringResource(Res.string.no_plateaus))
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
                plateaus.forEach { plateau ->
                    PhoenixRowSurface {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                            PhoenixStatusDot(MaterialTheme.colorScheme.primary, Modifier.padding(top = 6.dp))
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    stringResource(
                                        Res.string.smart_insights_plateau_at,
                                        plateau.exerciseName,
                                        SmartInsightsWeightText.plateauLoad(
                                            plateau.currentWeightKg,
                                            weightUnit,
                                            SmartInsightsWeightText.unitLabel(weightUnit),
                                        ),
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                PhoenixMutedText(plateau.suggestion)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---- Section E: Time of Day ----

@Composable
private fun TimeOfDaySection(analysis: TimeOfDayAnalysis, modifier: Modifier) {
    val optimal = analysis.optimalWindow
    InsightSection(
        title = stringResource(Res.string.insights_best_window),
        caption = optimal?.let {
            insightCaption(Res.string.smart_insights_last_28_days, Res.string.smart_insights_best_window_so_what)
        },
        modifier = modifier,
    ) {
        if (optimal == null) {
            PhoenixMutedText(
                if (analysis.windowCounts.isEmpty()) {
                    stringResource(Res.string.insights_need_more_sessions)
                } else {
                    analysis.suggestion
                },
            )
        } else {
            PhoenixFlatCard {
                PhoenixMutedText(stringResource(Res.string.insights_perform_best_in))
                Text(
                    formatWindowName(optimal),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                PhoenixMutedText(formatWindowShort(optimal))

                // Session count bars per window
                val maxCount = analysis.windowCounts.values.maxOrNull()?.toFloat() ?: 1f
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TimeWindow.entries.forEach { window ->
                        val count = analysis.windowCounts[window] ?: 0
                        ShareBar(
                            label = formatWindowShort(window),
                            value = "$count",
                            fraction = if (maxCount > 0f) count / maxCount else 0f,
                            barColor = if (window == optimal) {
                                DataColors.Volume
                            } else {
                                DataColors.Volume.copy(alpha = 0.4f)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun formatWindowName(window: TimeWindow): String = when (window) {
    TimeWindow.EARLY_MORNING -> stringResource(Res.string.smart_insights_window_early_morning)
    TimeWindow.MORNING -> stringResource(Res.string.smart_insights_window_morning)
    TimeWindow.AFTERNOON -> stringResource(Res.string.smart_insights_window_afternoon)
    TimeWindow.EVENING -> stringResource(Res.string.smart_insights_window_evening)
    TimeWindow.NIGHT -> stringResource(Res.string.smart_insights_window_night)
}

@Composable
private fun formatWindowShort(window: TimeWindow): String = when (window) {
    TimeWindow.EARLY_MORNING -> stringResource(Res.string.smart_insights_window_range_early_morning)
    TimeWindow.MORNING -> stringResource(Res.string.smart_insights_window_range_morning)
    TimeWindow.AFTERNOON -> stringResource(Res.string.smart_insights_window_range_afternoon)
    TimeWindow.EVENING -> stringResource(Res.string.smart_insights_window_range_evening)
    TimeWindow.NIGHT -> stringResource(Res.string.smart_insights_window_range_night)
}
