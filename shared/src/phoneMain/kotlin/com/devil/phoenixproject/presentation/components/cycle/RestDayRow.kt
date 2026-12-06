package com.devil.phoenixproject.presentation.components.cycle

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.CycleItem
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.cd_rest_day
import projectphoenix.shared.generated.resources.cycle_rest_day_row
import projectphoenix.shared.generated.resources.cycles_rest_badge

@Composable
fun RestDayRow(rest: CycleItem.Rest, onTap: (() -> Unit)? = null, dragModifier: Modifier = Modifier, modifier: Modifier = Modifier) {
    CycleDayRowFrame(
        onTap = onTap,
        dragModifier = dragModifier,
        modifier = modifier,
        trailing = {
            Icon(
                imageVector = Icons.Default.NightsStay,
                contentDescription = stringResource(Res.string.cd_rest_day),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        },
    ) {
        Text(
            text = stringResource(
                Res.string.cycle_rest_day_row,
                rest.dayNumber,
                rest.note ?: stringResource(Res.string.cycles_rest_badge),
            ),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}
