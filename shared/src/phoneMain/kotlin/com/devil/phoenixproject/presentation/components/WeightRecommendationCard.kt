package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.heightIn
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.WeightAdjustmentDirection
import com.devil.phoenixproject.domain.model.WeightAdjustmentRecommendation
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import com.devil.phoenixproject.ui.theme.Spacing
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.action_apply
import projectphoenix.shared.generated.resources.action_dismiss
import projectphoenix.shared.generated.resources.weight_recommendation_decrease
import projectphoenix.shared.generated.resources.weight_recommendation_increase
import projectphoenix.shared.generated.resources.weight_recommendation_maintain
import projectphoenix.shared.generated.resources.weight_recommendation_weight_change

@Composable
fun WeightRecommendationCard(
    recommendation: WeightAdjustmentRecommendation,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Prevent double-tap while BLE write is in flight (gap-3-2).
    // Keyed to recommendation so a new/changed recommendation resets the latch.
    var isApplying by remember(recommendation) { mutableStateOf(false) }

    val semanticColor = when (recommendation.direction) {
        WeightAdjustmentDirection.INCREASE -> AccessibilityTheme.colors.success
        WeightAdjustmentDirection.DECREASE -> AccessibilityTheme.colors.warning
        WeightAdjustmentDirection.MAINTAIN -> MaterialTheme.colorScheme.primary
    }

    val icon = when (recommendation.direction) {
        WeightAdjustmentDirection.INCREASE -> Icons.Default.ArrowUpward
        WeightAdjustmentDirection.DECREASE -> Icons.Default.ArrowDownward
        WeightAdjustmentDirection.MAINTAIN -> Icons.Default.CheckCircle
    }
    val headline = when (recommendation.direction) {
        WeightAdjustmentDirection.INCREASE -> stringResource(Res.string.weight_recommendation_increase)
        WeightAdjustmentDirection.DECREASE -> stringResource(Res.string.weight_recommendation_decrease)
        WeightAdjustmentDirection.MAINTAIN -> stringResource(Res.string.weight_recommendation_maintain)
    }
    val currentWeight = formatWeight(recommendation.currentWeightKgPerCable, weightUnit)
    val recommendedWeight = formatWeight(recommendation.recommendedWeightKgPerCable, weightUnit)
    val weightChangeText = stringResource(
        Res.string.weight_recommendation_weight_change,
        currentWeight,
        recommendedWeight,
    )

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.small),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = semanticColor,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = headline,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = weightChangeText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Text(
                text = recommendation.explanation,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val dismiss: @Composable (Modifier) -> Unit = { buttonModifier ->
                // Outlined: the Home secondary button has no visible edge on this card in light theme.
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = buttonModifier.heightIn(min = 56.dp),
                    shape = PhoenixActionShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                ) {
                    Text(stringResource(Res.string.action_dismiss), textAlign = TextAlign.Center)
                }
            }
            val apply: @Composable (Modifier) -> Unit = { buttonModifier ->
                PhoenixButton(
                    label = stringResource(Res.string.action_apply),
                    onClick = {
                        isApplying = true
                        onApply()
                    },
                    enabled = !isApplying,
                    modifier = buttonModifier,
                    style = PhoenixButtonStyle.Primary,
                    height = 56.dp,
                )
            }
            if (isCompactAccessibilityLayout()) {
                apply(Modifier.fillMaxWidth())
                dismiss(Modifier.fillMaxWidth())
            } else {
                Row(
                    modifier = Modifier.height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.small),
                ) {
                    dismiss(Modifier.weight(1f).fillMaxHeight())
                    apply(Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}
