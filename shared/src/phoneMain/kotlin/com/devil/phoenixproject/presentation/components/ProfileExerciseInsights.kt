package com.devil.phoenixproject.presentation.components

import com.devil.phoenixproject.ui.theme.DataColors
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.model.effectiveTotalVolumeKg
import com.devil.phoenixproject.domain.usecase.CurrentOneRepMax
import com.devil.phoenixproject.domain.usecase.CurrentOneRepMaxSource
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.WeightDisplayFormatter
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.presentation.viewmodel.ProfileLoadable
import com.devil.phoenixproject.presentation.viewmodel.ProfilePrHighlights
import com.devil.phoenixproject.util.KmpUtils
import com.devil.phoenixproject.util.UnitConverter
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*

internal data class ProfileRecentHistory(
    val sessionsNewestFirst: List<WorkoutSession>,
    val chartPointsOldestFirst: List<VolumePoint>,
)

internal fun buildProfileRecentHistory(
    sessions: List<WorkoutSession>,
    labelForTimestamp: (Long) -> String,
): ProfileRecentHistory {
    val sessionsNewestFirst = sessions
        .sortedWith(
            compareByDescending<WorkoutSession> { it.timestamp }
                .thenByDescending { it.id },
        )
        .take(5)
    val chartPointsOldestFirst = sessionsNewestFirst
        .asReversed()
        .mapNotNull { session ->
            session.effectiveTotalVolumeKg()
                .takeIf { it.isFinite() && it > 0f }
                ?.let { volume ->
                    VolumePoint(
                        label = labelForTimestamp(session.timestamp),
                        volume = volume,
                    )
                }
        }
    return ProfileRecentHistory(sessionsNewestFirst, chartPointsOldestFirst)
}

@Composable
fun ProfileExerciseInsights(
    selectedExercise: Exercise?,
    missingExerciseId: String?,
    selectionFailure: Throwable?,
    currentOneRepMax: ProfileLoadable<CurrentOneRepMax>,
    prHighlights: ProfileLoadable<ProfilePrHighlights>,
    recentSessions: ProfileLoadable<List<WorkoutSession>>,
    weightUnit: WeightUnit,
    onChooseExercise: () -> Unit,
    onViewFullHistory: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val chooseLabel = stringResource(Res.string.profile_choose_exercise)
    val exerciseLabel = selectedExercise?.displayName ?: chooseLabel
    Column(modifier = modifier.fillMaxWidth()) {
        PhoenixSectionTitle(stringResource(Res.string.profile_exercise_insights))
        Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
            PhoenixNavRow(
                title = exerciseLabel,
                detail = chooseLabel.takeIf { selectedExercise != null },
                leadingIcon = Icons.Default.Search,
                onClick = onChooseExercise,
                modifier = Modifier.clearAndSetSemantics {
                    contentDescription = exerciseLabel
                    role = Role.Button
                    onClick(label = exerciseLabel) {
                        onChooseExercise()
                        true
                    }
                },
            )

            if (selectedExercise == null) {
                val message = when {
                    selectionFailure != null -> Res.string.profile_insights_load_failed
                    missingExerciseId != null -> Res.string.profile_missing_exercise
                    else -> Res.string.profile_no_exercise_history
                }
                PhoenixMutedText(stringResource(message), modifier = Modifier.padding(vertical = 8.dp))
            } else {
                PhoenixFlatCard(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CurrentOneRepMaxBlock(currentOneRepMax, weightUnit)
                    ProfilePrHighlightsBlock(prHighlights, weightUnit)
                }
            }
        }
        if (selectedExercise != null) {
            Spacer(Modifier.height(PhoenixScreenDefaults.SectionSpacing))
            ProfileRecentHistorySection(
                recentSessions = recentSessions,
                selectedExerciseId = selectedExercise.id.orEmpty(),
                weightUnit = weightUnit,
                onViewFullHistory = onViewFullHistory,
            )
        }
    }
}

@Composable
private fun CurrentOneRepMaxBlock(
    loadable: ProfileLoadable<CurrentOneRepMax>,
    weightUnit: WeightUnit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        InsightLabel(stringResource(Res.string.profile_current_one_rep_max))
        when (loadable) {
            ProfileLoadable.Empty -> Text(
                stringResource(Res.string.profile_one_rep_max_source_none),
            )
            ProfileLoadable.Loading -> LoadingIndicator(LoadingIndicatorSize.Medium)
            is ProfileLoadable.Failed -> InsightFailure()
            is ProfileLoadable.Ready -> {
                Text(
                    text = weightValue(loadable.value.perCableKg, weightUnit),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                PhoenixMutedText(
                    stringResource(
                        when (loadable.value.source) {
                            CurrentOneRepMaxSource.VELOCITY ->
                                Res.string.profile_one_rep_max_source_velocity
                            CurrentOneRepMaxSource.ASSESSMENT ->
                                Res.string.profile_one_rep_max_source_assessment
                            CurrentOneRepMaxSource.SESSION ->
                                Res.string.profile_one_rep_max_source_session
                        },
                    ),
                )
            }
        }
    }
}

@Composable
private fun ProfilePrHighlightsBlock(
    loadable: ProfileLoadable<ProfilePrHighlights>,
    weightUnit: WeightUnit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        InsightLabel(stringResource(Res.string.profile_pr_highlights))
        when (loadable) {
            ProfileLoadable.Empty -> PrHighlightsRow(ProfilePrHighlights(null, null, null), weightUnit)
            ProfileLoadable.Loading -> LoadingIndicator(LoadingIndicatorSize.Medium)
            is ProfileLoadable.Failed -> InsightFailure()
            is ProfileLoadable.Ready -> PrHighlightsRow(loadable.value, weightUnit)
        }
    }
}

@Composable
private fun PrHighlightsRow(highlights: ProfilePrHighlights, weightUnit: WeightUnit) {
    val repsLabel = stringResource(Res.string.label_reps)
    val perCableLabel = stringResource(Res.string.label_per_cable)
    val stackPrMetrics = isCompactAccessibilityLayout() || LocalWindowSizeClass.current.widthDp < 360.dp
    val maxWeightLabel = stringResource(Res.string.profile_pr_max_weight)
    val maxWeightValue = highlights.maxWeightPerCableKg?.let { weightValue(it, weightUnit) } ?: "—"
    val est1RmLabel = stringResource(Res.string.profile_pr_estimated_one_rep_max)
    val est1RmValue = highlights.estimatedOneRepMaxPerCableKg?.let { weightValue(it, weightUnit) } ?: "—"
    val maxVolumeLabel = stringResource(Res.string.profile_pr_max_volume)
    // maxVolumeKg is a legacy-named per-cable kg x reps value; never multiply cable count.
    val maxVolumeValue = highlights.maxVolumeKg?.let {
        "${WeightDisplayFormatter.formatPerCableWeight(it, weightUnit)} " +
            "${unitSuffix(weightUnit)} × $repsLabel · $perCableLabel"
    } ?: "—"

    if (stackPrMetrics) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PrCell(label = maxWeightLabel, value = maxWeightValue, modifier = Modifier.fillMaxWidth())
            PrCell(label = est1RmLabel, value = est1RmValue, modifier = Modifier.fillMaxWidth())
            PrCell(label = maxVolumeLabel, value = maxVolumeValue, modifier = Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PrCell(
                label = maxWeightLabel,
                value = maxWeightValue,
                modifier = Modifier.weight(1f),
            )
            PrCell(
                label = est1RmLabel,
                value = est1RmValue,
                modifier = Modifier.weight(1f),
            )
            PrCell(
                label = maxVolumeLabel,
                value = maxVolumeValue,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PrCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun ProfileRecentHistorySection(
    recentSessions: ProfileLoadable<List<WorkoutSession>>,
    selectedExerciseId: String,
    weightUnit: WeightUnit,
    onViewFullHistory: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        PhoenixSectionTitle(stringResource(Res.string.profile_recent_history))
        Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
            when (recentSessions) {
                ProfileLoadable.Empty -> PhoenixMutedText(stringResource(Res.string.profile_no_exercise_history))
                ProfileLoadable.Loading -> LoadingIndicator(LoadingIndicatorSize.Medium)
                is ProfileLoadable.Failed -> InsightFailure()
                is ProfileLoadable.Ready -> {
                    val repsLabel = stringResource(Res.string.label_reps)
                    val history = buildProfileRecentHistory(recentSessions.value) { timestamp ->
                        KmpUtils.formatTimestamp(timestamp, "MMM d")
                    }
                    if (history.sessionsNewestFirst.isEmpty()) {
                        PhoenixMutedText(stringResource(Res.string.profile_no_exercise_history))
                    } else {
                        if (history.chartPointsOldestFirst.isNotEmpty()) {
                            VolumeHistoryChart(
                                data = history.chartPointsOldestFirst,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(112.dp)
                                    .clearAndSetSemantics { },
                            )
                        }
                        history.sessionsNewestFirst.forEach { session ->
                            val volume = session.effectiveTotalVolumeKg()
                            PhoenixActivityRow(
                                title = if (volume.isFinite() && volume > 0f) {
                                    "${formatTotalVolume(volume, weightUnit)} " +
                                        "${unitSuffix(weightUnit)} × $repsLabel"
                                } else {
                                    "—"
                                },
                                dotColor = DataColors.Volume,
                                trailing = {
                                    PhoenixMutedText(KmpUtils.formatTimestamp(session.timestamp, "MMM d"))
                                },
                            )
                        }
                        if (selectedExerciseId.isNotBlank()) {
                            PhoenixButton(
                                label = stringResource(Res.string.profile_view_full_history),
                                onClick = { onViewFullHistory(selectedExerciseId) },
                                icon = Icons.Default.BarChart,
                                height = 56.dp,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InsightLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun InsightFailure() {
    Text(
        text = stringResource(Res.string.profile_insights_load_failed),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun weightValue(perCableKg: Float, weightUnit: WeightUnit): String =
    "${WeightDisplayFormatter.formatPerCableWeight(perCableKg, weightUnit)} ${unitSuffix(weightUnit)}"

private fun formatTotalVolume(totalVolumeKg: Float, weightUnit: WeightUnit): String =
    UnitConverter.formatDecimal(
        when (weightUnit) {
            WeightUnit.KG -> totalVolumeKg
            WeightUnit.LB -> UnitConverter.kgToLb(totalVolumeKg)
        },
    )

@Composable
private fun unitSuffix(weightUnit: WeightUnit): String = when (weightUnit) {
    WeightUnit.KG -> stringResource(Res.string.label_kg)
    WeightUnit.LB -> stringResource(Res.string.label_lbs)
}
