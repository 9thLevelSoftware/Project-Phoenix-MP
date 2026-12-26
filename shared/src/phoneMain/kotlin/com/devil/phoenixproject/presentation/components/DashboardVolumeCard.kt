package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.ui.theme.Spacing
import kotlin.math.abs
import kotlin.math.round
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*

enum class DashboardVolumePeriod { WEEK, MONTH, YEAR }
data class DashboardVolumeBucket(val startDate: String, val endDate: String, val volumeKg: Double)
data class DashboardVolumeSeries(val startDate: String, val endDate: String, val workoutCount: Int, val totalKg: Double, val buckets: List<DashboardVolumeBucket>)
sealed interface DashboardVolumeState {
    data object Loading : DashboardVolumeState
    data object Failed : DashboardVolumeState
    data class Ready(val series: DashboardVolumeSeries) : DashboardVolumeState
}

/** Groups thousands with commas, e.g. 155600 -> "155,600". */
private fun groupThousands(whole: Long): String = whole.toString().reversed().chunked(3).joinToString(",").reversed()

private fun volumeText(kg: Double, unit: WeightUnit, unitLabel: String): String {
    val value = if (unit == WeightUnit.LB) kg * 2.2046226218487757 else kg
    val tenths = round(value * 10.0).toLong()
    val sign = if (tenths < 0) "-" else ""
    val whole = groupThousands(abs(tenths) / 10)
    val tenth = abs(tenths) % 10
    val number = if (tenth == 0L) whole else "$whole.$tenth"
    return "$sign$number $unitLabel"
}

@Composable
fun DashboardVolumeCard(
    state: DashboardVolumeState,
    period: DashboardVolumePeriod,
    onPeriodChange: (DashboardVolumePeriod) -> Unit,
    weightUnit: WeightUnit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val unit = stringResource(if (weightUnit == WeightUnit.KG) Res.string.label_kg else Res.string.label_lbs)
    // -1 = no bar tapped yet; the most recent bar is read out by default.
    var selectedBarIndex by remember(period) { mutableIntStateOf(-1) }
    PhoenixFlatCard(modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
            Text(stringResource(Res.string.insights_total_volume_history), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(Res.string.dashboard_volume_to_date), style = MaterialTheme.typography.bodySmall)
            FlowRow(modifier = Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
                DashboardVolumePeriod.entries.forEach { option ->
                    val label = stringResource(when (option) {
                        DashboardVolumePeriod.WEEK -> Res.string.chart_period_week
                        DashboardVolumePeriod.MONTH -> Res.string.chart_period_month
                        DashboardVolumePeriod.YEAR -> Res.string.chart_period_year
                    })
                    PhoenixFilterPill(label = label, selected = period == option, onClick = { onPeriodChange(option) }, role = Role.RadioButton)
                }
            }
            when (state) {
                DashboardVolumeState.Loading -> Text(stringResource(Res.string.detail_loading_ellipsis))
                DashboardVolumeState.Failed -> {
                    Text(stringResource(Res.string.insights_error_message))
                    TextButton(onClick = onRetry) { Text(stringResource(Res.string.action_retry)) }
                }
                is DashboardVolumeState.Ready -> {
                    val series = state.series
                    val range = stringResource(Res.string.dashboard_volume_range, formatDashboardDate(series.startDate), formatDashboardDate(series.endDate))
                    Text(range, style = MaterialTheme.typography.bodySmall)
                    Text(volumeText(series.totalKg, weightUnit, unit), style = MaterialTheme.typography.headlineSmall)
                    if (series.workoutCount == 0) Text(stringResource(Res.string.dashboard_volume_empty))
                    if (series.buckets.isNotEmpty()) {
                        val max = series.buckets.maxOf { it.volumeKg }.coerceAtLeast(1.0)
                        val selectedIndex = if (selectedBarIndex in series.buckets.indices) selectedBarIndex else series.buckets.lastIndex
                        // Every bar gets an equal share of the card width, so all buckets are visible at phone width.
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
                            series.buckets.forEachIndexed { index, bucket ->
                                val bucketRange = stringResource(Res.string.dashboard_volume_range, formatDashboardDate(bucket.startDate), formatDashboardDate(bucket.endDate))
                                val description = stringResource(Res.string.dashboard_volume_bucket, bucketRange, volumeText(bucket.volumeKg, weightUnit, unit))
                                val selected = index == selectedIndex
                                Column(
                                    Modifier
                                        .weight(1f)
                                        .semantics(mergeDescendants = true) { contentDescription = description }
                                        .clickable(role = Role.Button) { selectedBarIndex = index },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.BottomCenter) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height((116 * (bucket.volumeKg / max).coerceIn(0.0, 1.0)).dp)
                                                .background(
                                                    if (selected) MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                                ),
                                        )
                                    }
                                    Text(
                                        formatDashboardBarLabel(bucket.startDate, period),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Clip,
                                    )
                                }
                            }
                        }
                        // Readable value for the selected bar; tap any bar to change it.
                        val picked = series.buckets[selectedIndex]
                        val pickedRange = stringResource(Res.string.dashboard_volume_range, formatDashboardDate(picked.startDate), formatDashboardDate(picked.endDate))
                        Text(stringResource(Res.string.dashboard_volume_bucket, pickedRange, volumeText(picked.volumeKg, weightUnit, unit)), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
