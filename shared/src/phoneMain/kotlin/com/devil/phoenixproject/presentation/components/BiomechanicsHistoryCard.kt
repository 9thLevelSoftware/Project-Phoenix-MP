package com.devil.phoenixproject.presentation.components

import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import androidx.compose.foundation.layout.FlowRow
import projectphoenix.shared.generated.resources.biomech_strength_profile_value
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.layout.ColumnScope
import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixButtonStyle
import com.devil.phoenixproject.presentation.components.PhoenixButton
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.BiomechanicsRepResult
import com.devil.phoenixproject.domain.model.BiomechanicsVelocityZone
import com.devil.phoenixproject.domain.model.StrengthProfile
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.ui.theme.ExpressiveMotion
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.ui.theme.velocityZoneColor
import com.devil.phoenixproject.ui.theme.velocityZoneLabel
import com.devil.phoenixproject.util.KmpUtils
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.biomech_asymmetry_value
import projectphoenix.shared.generated.resources.biomech_avg_mcv_empty
import projectphoenix.shared.generated.resources.biomech_avg_mcv_value
import projectphoenix.shared.generated.resources.biomech_no_per_rep_data
import projectphoenix.shared.generated.resources.biomech_rep_number
import projectphoenix.shared.generated.resources.biomech_side_balanced
import projectphoenix.shared.generated.resources.biomech_side_cable_a
import projectphoenix.shared.generated.resources.biomech_side_cable_b
import projectphoenix.shared.generated.resources.biomech_sticking_point_rom
import projectphoenix.shared.generated.resources.biomech_strength_ascending
import projectphoenix.shared.generated.resources.biomech_strength_bell_shaped
import projectphoenix.shared.generated.resources.biomech_strength_descending
import projectphoenix.shared.generated.resources.biomech_strength_flat
import projectphoenix.shared.generated.resources.biomech_title
import projectphoenix.shared.generated.resources.biomech_vel_loss_empty
import projectphoenix.shared.generated.resources.biomech_vel_loss_value
import projectphoenix.shared.generated.resources.biomech_velocity_mms
import projectphoenix.shared.generated.resources.biomech_view_per_rep_details
import projectphoenix.shared.generated.resources.cd_collapse
import projectphoenix.shared.generated.resources.cd_expand

/**
 * Human-readable label for a [StrengthProfile].
 */
@Composable
private fun strengthProfileLabel(profile: StrengthProfile): String = stringResource(
    when (profile) {
        StrengthProfile.ASCENDING -> Res.string.biomech_strength_ascending
        StrengthProfile.DESCENDING -> Res.string.biomech_strength_descending
        StrengthProfile.BELL_SHAPED -> Res.string.biomech_strength_bell_shaped
        StrengthProfile.FLAT -> Res.string.biomech_strength_flat
    },
)

// ──────────────────────────────────────────────────────────────────────────────
// 1. Set-level summary ("at a glance")
// ──────────────────────────────────────────────────────────────────────────────

/**
 * Compact set-level biomechanics summary shown in the session history card.
 *
 * Displays average MCV with velocity zone color, strength profile,
 * average asymmetry with dominant side, and velocity loss trend.
 * All values are nullable to handle graceful degradation.
 *
 * @param avgMcvMmS Average mean concentric velocity in mm/s, or null
 * @param avgAsymmetryPercent Average asymmetry percentage, or null (hidden for non-Elite)
 * @param totalVelocityLossPercent Total velocity loss from first to last rep, or null
 * @param dominantSide Dominant cable side ("A", "B", "BALANCED"), or null
 * @param strengthProfile Strength profile label, or null
 * @param onExpandReps Callback to toggle per-rep detail expansion
 */
@Composable
fun BiomechanicsHistorySummary(
    avgMcvMmS: Float?,
    avgAsymmetryPercent: Float?,
    totalVelocityLossPercent: Float?,
    dominantSide: String?,
    strengthProfile: String?,
    onExpandReps: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val parsedProfile = strengthProfile?.let { sp ->
        try {
            StrengthProfile.valueOf(sp)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
    val profileLabel = parsedProfile?.let { strengthProfileLabel(it) } ?: strengthProfile

    BiomechanicsCard(modifier = modifier) {
        // Section header with the zone of the average velocity
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.small),
        ) {
            Icon(
                imageVector = Icons.Default.Speed,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(Res.string.biomech_title),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            if (avgMcvMmS != null) VelocityZoneChip(BiomechanicsVelocityZone.fromMcv(avgMcvMmS))
        }

        Text(
            if (avgMcvMmS != null) {
                stringResource(Res.string.biomech_avg_mcv_value, KmpUtils.formatFloat(avgMcvMmS, 1))
            } else {
                stringResource(Res.string.biomech_avg_mcv_empty)
            },
            style = MaterialTheme.typography.bodyMedium,
        )

        // Asymmetry (only shown if non-null, i.e. Elite tier)
        if (avgAsymmetryPercent != null) {
            Text(
                asymmetryText(avgAsymmetryPercent, dominantSide),
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        Text(
            if (totalVelocityLossPercent != null) {
                stringResource(Res.string.biomech_vel_loss_value, KmpUtils.formatFloat(totalVelocityLossPercent, 1))
            } else {
                stringResource(Res.string.biomech_vel_loss_empty)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (totalVelocityLossPercent != null && totalVelocityLossPercent > 20f) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        )

        PhoenixMutedText(stringResource(Res.string.biomech_strength_profile_value, profileLabel ?: "—"))

        PhoenixButton(
            label = stringResource(Res.string.biomech_view_per_rep_details),
            onClick = onExpandReps,
            style = PhoenixButtonStyle.Secondary,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun BiomechanicsCard(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.medium,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    PhoenixRowSurface(modifier = modifier, onClick = onClick, shape = shape) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.small),
            content = content,
        )
    }
}

@Composable
private fun asymmetryText(asymmetryPercent: Float, dominantSide: String?): String {
    val sideLabel = when (dominantSide) {
        "A" -> stringResource(Res.string.biomech_side_cable_a)
        "B" -> stringResource(Res.string.biomech_side_cable_b)
        "BALANCED" -> stringResource(Res.string.biomech_side_balanced)
        else -> dominantSide ?: ""
    }
    return stringResource(Res.string.biomech_asymmetry_value, KmpUtils.formatFloat(asymmetryPercent, 1), sideLabel)
}

/**
 * Small colored chip showing the velocity zone label.
 */
@Composable
private fun VelocityZoneChip(zone: BiomechanicsVelocityZone) {
    Surface(
        color = velocityZoneColor(zone).copy(alpha = 0.22f),
        shape = CircleShape,
    ) {
        Text(
            velocityZoneLabel(zone),
            style = MaterialTheme.typography.labelMedium,
            color = velocityZoneColor(zone),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
        )
    }
}

// ──────────────────────────────────────────────────────────────────────────────
// 2. Per-rep drill-down
// ──────────────────────────────────────────────────────────────────────────────

/**
 * Per-rep biomechanics detail list, shown when the user expands from the summary.
 *
 * Each rep row shows MCV, velocity zone, velocity loss %, and asymmetry.
 * Tapping a rep row expands to show its force curve sparkline with sticking point
 * and strength profile annotations.
 *
 * @param repResults List of per-rep biomechanics results (lazy-loaded from DB)
 * @param isLoading True while data is being fetched
 */
@Composable
fun RepBiomechanicsDetail(
    repResults: List<BiomechanicsRepResult>,
    isLoading: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(top = Spacing.small),
        verticalArrangement = Arrangement.spacedBy(Spacing.small),
    ) {
        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Spacing.medium),
                contentAlignment = Alignment.Center,
            ) {
                LoadingIndicator(LoadingIndicatorSize.Medium)
            }
        } else if (repResults.isEmpty()) {
            PhoenixMutedText(
                stringResource(Res.string.biomech_no_per_rep_data),
                modifier = Modifier.padding(Spacing.small),
            )
        } else {
            repResults.forEach { rep ->
                RepBiomechanicsRow(rep = rep)
            }
        }
    }
}

/**
 * Single rep row with expandable force curve sparkline.
 */
@Composable
private fun RepBiomechanicsRow(rep: BiomechanicsRepResult) {
    var isExpanded by remember { mutableStateOf(false) }
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion
    val zone = rep.velocity.zone

    BiomechanicsCard(shape = MaterialTheme.shapes.small, onClick = { isExpanded = !isExpanded }) {
        val title: @Composable (Modifier) -> Unit = { titleModifier ->
            Text(
                stringResource(Res.string.biomech_rep_number, rep.repNumber),
                modifier = titleModifier,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        val metrics: @Composable () -> Unit = {
            rep.velocity.velocityLossPercent?.let { loss ->
                Text(
                    "-${KmpUtils.formatFloat(loss, 1)}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (loss > 20f) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Text(
                stringResource(
                    Res.string.biomech_velocity_mms,
                    KmpUtils.formatFloat(rep.velocity.meanConcentricVelocityMmS, 1),
                ),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            VelocityZoneChip(zone)
        }
        val chevron: @Composable () -> Unit = {
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = stringResource(if (isExpanded) Res.string.cd_collapse else Res.string.cd_expand),
                modifier = Modifier.size(22.dp).rotate(if (isExpanded) 180f else 0f),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val compact = isCompactAccessibilityLayout()
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.small),
        ) {
            title(Modifier.weight(1f))
            if (!compact) metrics()
            chevron()
        }
        // One line cannot hold the rep number and all its figures at large text sizes.
        if (compact) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.small),
                verticalArrangement = Arrangement.spacedBy(Spacing.extraSmall),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                metrics()
            }
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = if (reduceMotion) EnterTransition.None else expandVertically(animationSpec = ExpressiveMotion.SpringDefaultIntSize),
            exit = if (reduceMotion) ExitTransition.None else shrinkVertically(animationSpec = ExpressiveMotion.SpringDefaultIntSize),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
                val asymmetry = asymmetryText(rep.asymmetry.asymmetryPercent, rep.asymmetry.dominantSide)
                val sticking = rep.forceCurve.stickingPointPct?.let { sp ->
                    stringResource(Res.string.biomech_sticking_point_rom, KmpUtils.formatFloat(sp, 0))
                }
                PhoenixMutedText(listOfNotNull(asymmetry, sticking).joinToString(" • "))

                // Force curve sparkline (reuse existing ForceSparkline)
                if (rep.forceCurve.normalizedForceN.isNotEmpty()) {
                    ForceSparkline(
                        forceData = rep.forceCurve.normalizedForceN,
                        peakIndex = null, // Normalized curve, no single peak index
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                PhoenixMutedText(strengthProfileLabel(rep.forceCurve.strengthProfile))
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────────────────────
