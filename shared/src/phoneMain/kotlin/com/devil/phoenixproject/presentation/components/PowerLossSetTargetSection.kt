package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.powerloss.PowerLossProtocolFamily
import com.devil.phoenixproject.domain.powerloss.TargetMode
import com.devil.phoenixproject.presentation.powerloss.PowerLossConfigDraftState
import com.devil.phoenixproject.presentation.powerloss.PowerLossTargetReadbackUi
import com.devil.phoenixproject.presentation.powerloss.PowerLossUiCopy
import com.devil.phoenixproject.presentation.powerloss.ThresholdPreset
import com.devil.phoenixproject.presentation.powerloss.resolve
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import com.devil.phoenixproject.ui.theme.Spacing

// ==================== SET TARGET (issue #1392 power-loss) ====================

/**
 * `Set target` section (ui-spec §3): Rep target | Power-loss target, the POWER settings on the
 * pure [PowerLossConfigDraftState] machine, and the local-data disclosure. Edits stay in the
 * draft until the host's Apply/Save commits them atomically.
 *
 * Shared by `ExerciseConfigModal`, `ExerciseEditBottomSheet` and Just Lift so the copy and
 * layout cannot drift between surfaces. [showTitle] is off where the host already titles the
 * section.
 */
@Composable
internal fun PowerLossSetTargetSection(
    draft: PowerLossConfigDraftState,
    onDraftChange: (PowerLossConfigDraftState) -> Unit,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
    ) {
        if (showTitle) PhoenixSectionTitle(PowerLossUiCopy.SECTION_HEADING.resolve())

        ResponsiveSegmentedSelector(
            options = listOf(TargetMode.REP_TARGET, TargetMode.POWER),
            selectedOption = draft.effectiveTargetMode,
            onSelect = { onDraftChange(draft.selectTargetMode(it)) },
            labelForOption = { mode ->
                when (mode) {
                    TargetMode.POWER -> PowerLossUiCopy.POWER_TARGET_LABEL
                    TargetMode.REP_TARGET -> PowerLossUiCopy.REP_TARGET_LABEL
                }.resolve()
            },
        )

        if (!draft.capabilityAvailable) {
            PhoenixMutedText(PowerLossUiCopy.CAPABILITY_UNAVAILABLE.resolve())
            PhoenixMutedText(PowerLossUiCopy.CAPABILITY_UNAVAILABLE_SECONDARY.resolve())
        }
        if (draft.dormantPowerConfig) {
            PhoenixMutedText(PowerLossUiCopy.INCOMPATIBLE_SAVED_BANNER.resolve())
        }

        if (!draft.powerSectionExpanded) {
            PhoenixMutedText(PowerLossUiCopy.REP_HELPER.resolve())
            draft.committed.savedNominalReps?.let { saved ->
                PhoenixMutedText(PowerLossUiCopy.savedRepReadback(saved).resolve())
            }
        } else {
            PowerSettings(draft = draft, onDraftChange = onDraftChange)
        }

        PhoenixMutedText(PowerLossUiCopy.LOCAL_DATA_DISCLOSURE.resolve())
    }

    // Unsupported-mode confirmation (ui-spec §3); POWER settings stay dormant.
    draft.pendingModeConfirmation?.let { confirmation ->
        PhoenixModalDialogFrame(
            title = confirmation.title.resolve(),
            onDismiss = { onDraftChange(draft.dismissModeConfirmation()) },
            confirmLabel = confirmation.confirmAction.resolve(),
            onConfirm = { onDraftChange(draft.confirmUseRepTarget()) },
            dismissLabel = confirmation.cancelAction.resolve(),
        ) {
            Text(
                text = confirmation.body.resolve(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PowerSettings(
    draft: PowerLossConfigDraftState,
    onDraftChange: (PowerLossConfigDraftState) -> Unit,
) {
    Text(
        text = PowerLossUiCopy.POWER_LEAD.resolve(),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
    )
    PhoenixMutedText(PowerLossUiCopy.POWER_HELP.resolve())

    // Threshold presets — the resource keeps `10%` on one line (SD6).
    FieldLabel(PowerLossUiCopy.THRESHOLD_LABEL.resolve())
    val chips = draft.presetChips
    ResponsiveSegmentedSelector(
        options = chips.map { it.preset },
        selectedOption = chips.firstOrNull { it.selected }?.preset ?: ThresholdPreset.CUSTOM,
        onSelect = { onDraftChange(draft.selectPreset(it)) },
        labelForOption = { preset -> chips.first { it.preset == preset }.label.resolve() },
    )

    if (draft.customSelected) {
        OutlinedTextField(
            value = draft.customThresholdInput,
            onValueChange = { onDraftChange(draft.updateCustomThreshold(it)) },
            label = { Text(PowerLossUiCopy.CUSTOM_THRESHOLD_LABEL.resolve()) },
            isError = draft.customThresholdError != null,
            supportingText = {
                Text((draft.customThresholdError ?: PowerLossUiCopy.CUSTOM_THRESHOLD_HELPER).resolve())
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = PhoenixActionShape,
            colors = phoenixTextFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
    }

    if (draft.highThresholdCautionVisible) {
        // Warning treatment only; never disables Apply (ui-spec §3.4).
        PhoenixRowSurface {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(Spacing.small),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = AccessibilityTheme.colors.warning,
                    modifier = Modifier.size(20.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.extraSmall)) {
                    Text(
                        text = PowerLossUiCopy.HIGH_THRESHOLD_TITLE.resolve(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    PhoenixMutedText(PowerLossUiCopy.HIGH_THRESHOLD_BODY.resolve())
                }
            }
        }
    }

    OutlinedTextField(
        value = draft.maxRepsInput,
        onValueChange = { onDraftChange(draft.updateMaxReps(it)) },
        label = { Text(PowerLossUiCopy.MAX_WORKING_REPS_LABEL.resolve()) },
        isError = draft.maxRepsError != null,
        supportingText = {
            // SD4: the error bound is dynamic (`Enter 2–{maxAllowed} working reps.`).
            Text((draft.maxRepsError ?: PowerLossUiCopy.MAX_WORKING_REPS_HELPER).resolve())
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = PhoenixActionShape,
        colors = phoenixTextFieldColors(),
        modifier = Modifier.fillMaxWidth(),
    )

    val requireTwo = draft.draft.requireTwoConsecutive
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .toggleable(
                value = requireTwo,
                role = Role.Switch,
                onValueChange = { onDraftChange(draft.setRequireTwoConsecutive(it)) },
            ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = PowerLossUiCopy.TWO_CONSECUTIVE_LABEL.resolve(),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            // SD1 helper copy; the on/off text is shown as well as the switch state.
            val helper = if (requireTwo) {
                PowerLossUiCopy.TWO_CONSECUTIVE_ON_HELPER
            } else {
                PowerLossUiCopy.TWO_CONSECUTIVE_OFF_HELPER
            }
            PhoenixMutedText(helper.resolve())
        }
        Switch(checked = requireTwo, onCheckedChange = null)
    }

    // Non-toggleable safeguard — never an optional ROM switch (ui-spec §3.7).
    PhoenixMutedText(PowerLossUiCopy.SHORT_ROM_SAFEGUARD.resolve())
    PhoenixMutedText(PowerLossUiCopy.SHORT_ROM_SAFEGUARD_HELP.resolve())

    if (draft.protocolFamily == PowerLossProtocolFamily.ECHO) {
        PhoenixMutedText(PowerLossUiCopy.ECHO_NOTE.resolve())
    }

    FieldLabel(draft.nearLimitCueReadback.resolve())
    PhoenixMutedText(PowerLossUiCopy.NEAR_LIMIT_CUE_HELP.resolve())
}

@Composable
private fun FieldLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

// ==================== TARGET READBACK (issue #1392 P5) ====================

/**
 * Compact set-ready / Just Lift target readback (ui-spec §2): `Power-loss target • 20%`,
 * `Max 20 working reps`, the SD6 `Saved reps: 12` fact and the `Power-loss target active`
 * badge. Renders nothing for plain REP sets. Active-set usage passes `locked`, which adds
 * `Target locked for this set.`: editing is only available before the next set.
 */
@Composable
internal fun PowerLossTargetReadbackCard(
    readback: PowerLossTargetReadbackUi,
    modifier: Modifier = Modifier,
) {
    if (!readback.visible) return
    PhoenixFlatCard(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.extraSmall),
    ) {
        readback.targetLockedLine?.let { lockedLine ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.extraSmall),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = lockedLine.resolve(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        readback.lines
            .filter { it != readback.targetLockedLine && it != readback.powerActiveBadge }
            .forEach { line ->
                Text(
                    text = line.resolve(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        readback.powerActiveBadge?.let { badge ->
            Text(
                text = badge.resolve(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
