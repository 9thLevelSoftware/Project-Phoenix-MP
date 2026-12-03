package com.devil.phoenixproject.presentation.components

import androidx.compose.ui.semantics.semantics
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.ReadinessResult
import com.devil.phoenixproject.domain.model.ReadinessStatus
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.presentation.util.SmartInsightsWeightText
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import com.devil.phoenixproject.util.KmpUtils
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.readiness_acute_7d
import projectphoenix.shared.generated.resources.readiness_acwr_label
import projectphoenix.shared.generated.resources.readiness_chronic_avg
import projectphoenix.shared.generated.resources.readiness_insufficient_data
import projectphoenix.shared.generated.resources.readiness_rec_green
import projectphoenix.shared.generated.resources.readiness_rec_red
import projectphoenix.shared.generated.resources.readiness_rec_yellow
import projectphoenix.shared.generated.resources.readiness_status_green
import projectphoenix.shared.generated.resources.readiness_status_red
import projectphoenix.shared.generated.resources.readiness_status_yellow

/**
 * Traffic-light readiness card showing ACWR-based training readiness.
 *
 * Displays:
 * - Score (0-100) ring beside the status (in its colour) and the recommendation
 * - ACWR ratio, acute and chronic volume in three columns
 * - "Insufficient data" state for new users (<28 days history)
 */
@Composable
fun ReadinessBriefingCard(
    readinessResult: ReadinessResult,
    weightUnit: WeightUnit,
    modifier: Modifier = Modifier,
) {
    PhoenixFlatCard(modifier = modifier) {
        when (readinessResult) {
            is ReadinessResult.InsufficientData -> InsufficientDataContent()
            is ReadinessResult.Ready -> ReadyContent(readinessResult, weightUnit)
        }
    }
}

@Composable
private fun InsufficientDataContent() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Default.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            stringResource(Res.string.readiness_insufficient_data),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ReadyContent(result: ReadinessResult.Ready, weightUnit: WeightUnit) {
    val unitLabel = SmartInsightsWeightText.unitLabel(weightUnit)
    val readinessColors = AccessibilityTheme.colors
    val statusColor = when (result.status) {
        ReadinessStatus.GREEN -> readinessColors.statusGreen
        ReadinessStatus.YELLOW -> readinessColors.statusYellow
        ReadinessStatus.RED -> readinessColors.statusRed
    }

    val statusLabel = stringResource(
        when (result.status) {
            ReadinessStatus.GREEN -> Res.string.readiness_status_green
            ReadinessStatus.YELLOW -> Res.string.readiness_status_yellow
            ReadinessStatus.RED -> Res.string.readiness_status_red
        },
    )

    val recommendation = stringResource(
        when (result.status) {
            ReadinessStatus.GREEN -> Res.string.readiness_rec_green
            ReadinessStatus.YELLOW -> Res.string.readiness_rec_yellow
            ReadinessStatus.RED -> Res.string.readiness_rec_red
        },
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Circular score indicator
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(72.dp),
        ) {
            CircularProgressIndicator(
                progress = { result.score / 100f },
                modifier = Modifier.fillMaxSize(),
                color = statusColor,
                trackColor = statusColor.copy(alpha = 0.15f),
                strokeWidth = 6.dp,
            )
            Text(
                text = "${result.score}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = statusColor,
            )
            Text(
                text = recommendation,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    val figures = listOf(
        stringResource(Res.string.readiness_acwr_label) to KmpUtils.formatFloat(result.acwr, 2),
        stringResource(Res.string.readiness_acute_7d) to
            SmartInsightsWeightText.volumeWithUnit(result.acuteVolumeKg, weightUnit, unitLabel),
        stringResource(Res.string.readiness_chronic_avg) to
            SmartInsightsWeightText.volumeWithUnit(result.chronicWeeklyAvgKg, weightUnit, unitLabel),
    )
    // Three columns cannot hold the figures at large text, so they become rows there.
    if (isCompactAccessibilityLayout()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            figures.forEach { (label, value) -> Figure(label, value, Modifier.fillMaxWidth()) }
        }
    } else {
        // A label that wraps (German on a narrow phone) must not push its value off the shared line.
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            figures.forEach { (label, value) -> Figure(label, value, Modifier.weight(1f).fillMaxHeight()) }
        }
    }
}

@Composable
private fun Figure(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
