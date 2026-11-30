package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.percentLabel
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.ui.theme.labelSmallAllCaps
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.rest_eccentric_load

/**
 * Shared eccentric-load slider for Set Ready, Rest and Routine Overview.
 *
 * It stops only at the [EccentricLoad] values the trainer accepts and reports those
 * percentages. A stored in-between [percent] shows as the load the trainer runs for it.
 */
@Composable
fun EccentricLoadSlider(
    percent: Int,
    onPercentChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val loads = EccentricLoad.entries
    val load = EccentricLoad.nearest(percent)
    val valueLabel = percentLabel(load.percentage)

    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(Res.string.rest_eccentric_load),
                style = labelSmallAllCaps,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false,
            )
        }

        Spacer(modifier = Modifier.height(Spacing.small))

        ExpressiveSlider(
            value = load.ordinal.toFloat(),
            onValueChange = { onPercentChange(loads[it.roundToInt().coerceIn(loads.indices)].percentage) },
            valueRange = 0f..loads.lastIndex.toFloat(),
            steps = loads.size - 2,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { stateDescription = valueLabel },
        )
    }
}
