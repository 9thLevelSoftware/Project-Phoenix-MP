package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.presentation.powerloss.PowerLossAttemptRowUi
import com.devil.phoenixproject.presentation.powerloss.PowerLossHistorySetUi
import com.devil.phoenixproject.presentation.powerloss.PowerLossHudUi
import com.devil.phoenixproject.presentation.powerloss.PowerLossRepTableUi
import com.devil.phoenixproject.presentation.powerloss.PowerLossSummaryUi
import com.devil.phoenixproject.presentation.powerloss.PowerLossText
import com.devil.phoenixproject.presentation.powerloss.PowerLossUiCopy
import com.devil.phoenixproject.presentation.powerloss.resolve
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import com.devil.phoenixproject.ui.theme.Spacing

// Issue #1392 — power-loss panels for the active HUD, the set summary and history. Every line
// comes from the pure presentation state in `presentation/powerloss`; nothing here decides.

/**
 * Live power-loss panel (ui-spec §4): the current loss against the target, the status line and
 * the readback (`Power-loss target • 20%`, `Max 20 working reps`, never a nominal `9 / 12`).
 * Missing data shows `—` with its reason, never a zero. A set saved with a power-loss target
 * that runs to its rep target shows only why.
 */
@Composable
internal fun PowerLossHudPanel(hud: PowerLossHudUi, modifier: Modifier = Modifier) {
    if (!hud.visible) {
        hud.fallbackNotice?.let { PowerLossFallbackNotice(notice = it.resolve(), modifier = modifier) }
        return
    }
    PhoenixGroupCard(modifier = modifier.fillMaxWidth()) {
        val loss: @Composable () -> Unit = {
            Column {
                Text(
                    text = PowerLossUiCopy.HUD_POWER_PANEL_LABEL.resolve(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = hud.lossDisplay.resolve(),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (hud.nearLimit) AccessibilityTheme.colors.warning else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        val readback: @Composable () -> Unit = {
            Column {
                hud.targetReadback?.let {
                    Text(
                        text = it.resolve(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                hud.capReadback?.let {
                    Text(
                        text = it.resolve(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (isCompactAccessibilityLayout()) {
            loss()
            readback()
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                loss()
                readback()
            }
        }

        hud.statusLine?.let {
            Text(
                text = it.resolve(),
                style = MaterialTheme.typography.bodyMedium,
                color = if (hud.nearLimit) AccessibilityTheme.colors.warning else MaterialTheme.colorScheme.onSurface,
            )
        }
        hud.completedLine?.let { PhoenixMutedText(it.resolve()) }
        // Latest and best share one line to keep the panel short above the live metrics.
        listOfNotNull(hud.latestPowerLine, hud.bestLine)
            .takeIf { it.isNotEmpty() }
            ?.let { PhoenixMutedText(PowerLossText.Joined(it).resolve()) }
        hud.thresholdLine?.let { PhoenixMutedText(it.resolve()) }
        // Conditional facts: last-valid identity, the backstop note while power is invalid,
        // trusted short-ROM detail and the reference caveats.
        listOfNotNull(
            hud.lastValidLine,
            hud.capAndStopActive.takeIf { hud.invalidPowerLine != null },
            hud.shortRomLine,
            hud.referenceLimitedNote,
            hud.warmupNote,
            hud.referenceResetLine,
        ).forEach { PhoenixMutedText(it.resolve()) }
        PhoenixMutedText(hud.lockedNote.resolve())
    }
}

@Composable
private fun PowerLossFallbackNotice(notice: String, modifier: Modifier = Modifier) {
    PhoenixGroupCard(modifier = modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.small),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = AccessibilityTheme.colors.info,
                modifier = Modifier.size(20.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.extraSmall)) {
                Text(
                    text = PowerLossUiCopy.HUD_FALLBACK_TITLE.resolve(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                PhoenixMutedText(notice)
            }
        }
    }
}

/**
 * Set-summary power block (ui-spec §6, SD6 binding). The `Stopped at rep 9 — 21% power loss
 * (best: rep 2)` headline renders only with its adjacent `8 completed reps • lifting attempt 9`
 * clarification; the completed count comes from the saved reps and is never promoted.
 */
@Composable
internal fun PowerLossSummarySection(ui: PowerLossSummaryUi, modifier: Modifier = Modifier) {
    PhoenixGroupCard(modifier = modifier.fillMaxWidth()) {
        ui.powerActiveBadge?.let {
            Text(
                text = it.resolve(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        ui.headlineWithClarification?.let { lines ->
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.extraSmall)) {
                lines.forEachIndexed { index, line ->
                    if (index == 0) {
                        Text(
                            text = line.resolve(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    } else {
                        Text(
                            text = line.resolve(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        listOfNotNull(ui.unavailableLine, ui.secondaryLine).forEach { PhoenixMutedText(it.resolve()) }
        Text(
            text = ui.configLine.resolve(),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        PhoenixMutedText(ui.savedRepsHeader.resolve())
        ui.savedRepReadback?.let { PhoenixMutedText(it.resolve()) }
        if (ui.table.rows.isNotEmpty()) {
            PowerLossRepDetails(table = ui.table)
        }
        PhoenixMutedText(ui.helpLine.resolve())
        PhoenixMutedText(ui.disclosure.resolve())
    }
}

/**
 * The per-attempt table behind a `Power Details` toggle (ui-spec F06): one compact row per
 * working attempt; a row opens to its detail lines (reference at decision, per-cable range,
 * lifting time, quality). Nothing animates, so reduced-motion settings need no special case.
 */
@Composable
internal fun PowerLossRepDetails(table: PowerLossRepTableUi, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val stateText = (if (expanded) PowerLossUiCopy.DETAILS_HIDE else PowerLossUiCopy.DETAILS_SHOW).resolve()
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
    ) {
        PhoenixRowSurface(onClick = { expanded = !expanded }) {
            Row(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(Spacing.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = PowerLossUiCopy.DETAILS_EXPAND_LABEL.resolve(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = stateText,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (expanded) {
            PhoenixMutedText(table.caption.resolve())
            table.rows.forEach { row -> PowerLossAttemptRow(row = row) }
        }
    }
}

/** One attempt: the compact line, tap to show its detail lines. */
@Composable
private fun PowerLossAttemptRow(row: PowerLossAttemptRowUi) {
    var open by rememberSaveable(row.ordinal) { mutableStateOf(false) }
    PhoenixRowSurface(onClick = { open = !open }) {
        Column(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.extraSmall),
        ) {
            Text(
                text = row.coreLine.resolve(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (open) {
                row.detailLines.forEach { PhoenixMutedText(it.resolve()) }
            }
        }
    }
}

/**
 * History power block for one session (ui-spec §6): per set, the settings line, the expandable
 * attempt rows, any attempt that triggered without a completed rep, and the local-data note.
 */
@Composable
internal fun PowerLossHistorySection(sets: List<PowerLossHistorySetUi>, modifier: Modifier = Modifier) {
    if (sets.isEmpty()) return
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
    ) {
        PhoenixSectionTitle(PowerLossUiCopy.HUD_POWER_PANEL_LABEL.resolve())
        sets.forEach { set ->
            PhoenixGroupCard {
                Text(
                    text = set.headerLine.resolve(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                PowerLossRepDetails(table = set.table)
                set.triggerOnlyRows.forEach { PhoenixMutedText(it.resolve()) }
            }
        }
        PhoenixMutedText(sets.first().disclosure.resolve())
    }
}
