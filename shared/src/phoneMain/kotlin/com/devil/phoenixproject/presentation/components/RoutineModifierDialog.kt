package com.devil.phoenixproject.presentation.components

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.AppliedRoutineModifier
import com.devil.phoenixproject.domain.model.RoutineModifierType
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.routine_modifier_active_recovery
import projectphoenix.shared.generated.resources.routine_modifier_active_recovery_description
import projectphoenix.shared.generated.resources.routine_modifier_cancel
import projectphoenix.shared.generated.resources.routine_modifier_heavy_deload
import projectphoenix.shared.generated.resources.routine_modifier_heavy_deload_description
import projectphoenix.shared.generated.resources.routine_modifier_percent_label
import projectphoenix.shared.generated.resources.routine_modifier_start

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoutineModifierDialog(
    type: RoutineModifierType,
    onDismiss: () -> Unit,
    onConfirm: (AppliedRoutineModifier) -> Unit,
) {
    var selectedPercent by remember(type) { mutableIntStateOf(AppliedRoutineModifier.selectablePercents.first()) }
    val title = when (type) {
        RoutineModifierType.ACTIVE_RECOVERY -> stringResource(Res.string.routine_modifier_active_recovery)
        RoutineModifierType.HEAVY_DELOAD -> stringResource(Res.string.routine_modifier_heavy_deload)
    }
    val description = when (type) {
        RoutineModifierType.ACTIVE_RECOVERY -> stringResource(Res.string.routine_modifier_active_recovery_description)
        RoutineModifierType.HEAVY_DELOAD -> stringResource(Res.string.routine_modifier_heavy_deload_description)
    }

    PhoenixModalDialogFrame(
        title = title,
        onDismiss = onDismiss,
        confirmLabel = stringResource(Res.string.routine_modifier_start),
        onConfirm = { onConfirm(AppliedRoutineModifier(type, selectedPercent)) },
        dismissLabel = stringResource(Res.string.routine_modifier_cancel),
    ) {
        Text(description, style = MaterialTheme.typography.bodyMedium)
        Text(
            stringResource(Res.string.routine_modifier_percent_label),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppliedRoutineModifier.selectablePercents.forEach { percent ->
                DialogChoicePill(
                    label = "$percent%",
                    selected = selectedPercent == percent,
                    onClick = { selectedPercent = percent },
                )
            }
        }
    }
}
