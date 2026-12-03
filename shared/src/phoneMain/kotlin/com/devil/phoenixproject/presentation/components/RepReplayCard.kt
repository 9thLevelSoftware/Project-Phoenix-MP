package com.devil.phoenixproject.presentation.components

import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.RepMetricData
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.util.KmpUtils
import kotlin.math.max
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Card displaying a single rep's metrics and force sparkline.
 *
 * Layout:
 * +------------------------------------------+
 * | Rep 3 [warmup] |  <- Title row: rep number, optional warmup badge
 * +------------------------------------------+
 * | [====== ForceSparkline ================] |  <- Full-width sparkline
 * +------------------------------------------+
 * | Peak Force    | Concentric | Eccentric   |  <- Metric labels
 * | 45.2 kg       | 1.8s       | 2.1s        |  <- Metric values
 * +------------------------------------------+
 *
 * @param repData The rep metric data to display
 * @param weightUnit User's preferred weight unit (kg or lb)
 * @param formatWeight Function to format weight values with units
 * @param modifier Modifier for layout customization
 */
@Composable
fun RepReplayCard(
    repData: RepMetricData,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
    modifier: Modifier = Modifier,
) {
    // M7: Combine both cables (A+B) for each phase, then concatenate for a continuous curve.
    // Guard against mismatched array sizes between cables A and B by using the shorter length.
    val concentricCombined =
        FloatArray(minOf(repData.concentricLoadsA.size, repData.concentricLoadsB.size)) { i ->
            repData.concentricLoadsA[i] + repData.concentricLoadsB[i]
        }
    val eccentricCombined =
        FloatArray(minOf(repData.eccentricLoadsA.size, repData.eccentricLoadsB.size)) { i ->
            repData.eccentricLoadsA[i] + repData.eccentricLoadsB[i]
        }
    val combinedForceData = concentricCombined + eccentricCombined

    // Peak index is at the transition point (end of concentric phase)
    val peakIndex = if (concentricCombined.isNotEmpty()) {
        concentricCombined.size - 1
    } else {
        null
    }

    // Calculate peak force (max of A and B cables)
    val peakForce = max(repData.peakForceA, repData.peakForceB)

    // Format durations as seconds with 1 decimal
    val concentricSeconds = repData.concentricDurationMs / 1000f
    val eccentricSeconds = repData.eccentricDurationMs / 1000f

    PhoenixRowSurface(modifier = modifier, shape = MaterialTheme.shapes.medium) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.small),
        ) {
            // Title row: Rep number + warmup note
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
                Text(
                    stringResource(Res.string.biomech_rep_number, repData.repNumber),
                    modifier = Modifier.alignByBaseline(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (repData.isWarmup) {
                    PhoenixMutedText(
                        stringResource(Res.string.rep_replay_warmup_badge),
                        modifier = Modifier.alignByBaseline(),
                    )
                }
            }

            // Force sparkline
            ForceSparkline(
                forceData = combinedForceData,
                peakIndex = peakIndex,
                modifier = Modifier.fillMaxWidth(),
            )

            // Metrics row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.small),
            ) {
                // Peak Force
                MetricColumn(
                    label = stringResource(Res.string.summary_peak_force),
                    value = formatWeight(peakForce, weightUnit),
                    modifier = Modifier.weight(1f),
                )

                // Concentric duration
                MetricColumn(
                    label = stringResource(Res.string.phase_concentric),
                    value = stringResource(Res.string.rep_replay_seconds_short, KmpUtils.formatFloat(concentricSeconds, 1)),
                    modifier = Modifier.weight(1f),
                )

                // Eccentric duration
                MetricColumn(
                    label = stringResource(Res.string.phase_eccentric),
                    value = stringResource(Res.string.rep_replay_seconds_short, KmpUtils.formatFloat(eccentricSeconds, 1)),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/**
 * Helper composable for displaying a labeled metric value.
 */
@Composable
private fun MetricColumn(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.titleSmall)
    }
}
