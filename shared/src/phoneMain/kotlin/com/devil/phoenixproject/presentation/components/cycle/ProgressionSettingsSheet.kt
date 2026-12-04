package com.devil.phoenixproject.presentation.components.cycle

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixFlatCard
import com.devil.phoenixproject.presentation.components.PhoenixButtonStyle
import com.devil.phoenixproject.presentation.components.PhoenixButton
import com.devil.phoenixproject.presentation.components.PhoenixActionShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.CycleProgression
import com.devil.phoenixproject.domain.model.percentLabel
import com.devil.phoenixproject.presentation.components.ExpressiveSlider
import com.devil.phoenixproject.presentation.components.PhoenixSheetHeader
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgressionSettingsSheet(
    progression: CycleProgression,
    currentRotation: Int,
    onSave: (CycleProgression) -> Unit,
    onDismiss: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // The page colour, darker or lighter than every control so they stay visible in both themes.
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        ProgressionSettingsContent(progression, currentRotation, onSave, onDismiss)
    }
}

@Composable
internal fun ProgressionSettingsContent(
    progression: CycleProgression,
    currentRotation: Int,
    onSave: (CycleProgression) -> Unit,
    onDismiss: () -> Unit,
) {
    var frequency by remember { mutableStateOf(progression.frequencyCycles) }
    var weightEnabled by remember { mutableStateOf(progression.weightIncreasePercent != null) }
    var weightPercent by remember { mutableStateOf(progression.weightIncreasePercent ?: 2.5f) }
    var echoEnabled by remember { mutableStateOf(progression.echoLevelIncrease) }
    var eccentricEnabled by remember { mutableStateOf(progression.eccentricLoadIncreasePercent != null) }
    var eccentricPercent by remember { mutableStateOf(progression.eccentricLoadIncreasePercent ?: 5) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = 24.dp),
    ) {
        PhoenixSheetHeader(
            title = stringResource(Res.string.cd_progression_settings),
            onClose = onDismiss,
        )

        Column(
            modifier = Modifier.padding(horizontal = PhoenixScreenDefaults.HorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing),
        ) {
            // Frequency selector
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(Res.string.progression_apply_every),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = PhoenixActionShape,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        IconButton(
                            onClick = { if (frequency > 1) frequency-- },
                            enabled = frequency > 1,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Text(stringResource(Res.string.nav_previous), style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = stringResource(Res.string.progression_frequency_completions, frequency),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                        )
                        IconButton(
                            onClick = { if (frequency < 10) frequency++ },
                            enabled = frequency < 10,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Text(stringResource(Res.string.nav_next), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }

            PhoenixFlatCard(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // Weight increase
                ProgressionToggle(
                    title = stringResource(Res.string.progression_increase_weight_by),
                    checked = weightEnabled,
                    onCheckedChange = { weightEnabled = it },
                    value = if (weightEnabled) percentLabel(weightIncreasePercentLabelValue(weightPercent)) else null,
                )
                if (weightEnabled) {
                    ExpressiveSlider(
                        value = weightPercent,
                        onValueChange = { weightPercent = it },
                        valueRange = 0.5f..10f,
                        steps = 18,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Echo level increase
                ProgressionToggle(
                    title = stringResource(Res.string.progression_increase_echo_by_1),
                    detail = stringResource(Res.string.progression_applies_to_echo),
                    checked = echoEnabled,
                    onCheckedChange = { echoEnabled = it },
                )

                // Eccentric load increase
                ProgressionToggle(
                    title = stringResource(Res.string.progression_eccentric_load_increase_by),
                    checked = eccentricEnabled,
                    onCheckedChange = { eccentricEnabled = it },
                    value = if (eccentricEnabled) percentLabel(eccentricPercent) else null,
                )
                if (eccentricEnabled) {
                    ExpressiveSlider(
                        value = eccentricPercent.toFloat(),
                        onValueChange = { eccentricPercent = it.toInt() },
                        valueRange = 1f..20f,
                        steps = 18,
                        remoteStep = 1f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Progress indicator
            val cyclesUntilNext = frequency - (currentRotation % frequency)
            Column {
                PhoenixMutedText(stringResource(Res.string.progression_current_rotation, currentRotation))
                PhoenixMutedText(
                    if (cyclesUntilNext == 1) {
                        stringResource(Res.string.progression_next_after_one)
                    } else {
                        stringResource(Res.string.progression_next_after_other, cyclesUntilNext)
                    },
                )
            }

            PhoenixButton(
                label = stringResource(Res.string.action_apply),
                onClick = {
                    onSave(
                        CycleProgression(
                            cycleId = progression.cycleId,
                            frequencyCycles = frequency,
                            weightIncreasePercent = if (weightEnabled) weightPercent else null,
                            echoLevelIncrease = echoEnabled,
                            eccentricLoadIncreasePercent = if (eccentricEnabled) eccentricPercent else null,
                        ),
                    )
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth(),
                style = PhoenixButtonStyle.Primary,
            )
        }
    }
}

/** One progression rule: its name, the chosen amount when on, and the switch. */
@Composable
private fun ProgressionToggle(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    detail: String? = null,
    value: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            if (detail != null) PhoenixMutedText(detail)
        }
        if (value != null) {
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/**
 * Display value for the weight-increase slider label.
 *
 * [kotlin.math.round] on a Float returns Int, so dividing by the Int literal 10
 * truncates tenths (the default 2.5 reads as 2, and 0.5 reads as 0). Divide by
 * 10f, then drop a trailing .0 so whole percents stay "2%" while 2.5 and 0.5
 * keep their tenth. The saved [CycleProgression.weightIncreasePercent] is unchanged.
 */
internal fun weightIncreasePercentLabelValue(weightPercent: Float): Number {
    val rounded = kotlin.math.round(weightPercent * 10) / 10f
    return if (rounded == rounded.toInt().toFloat()) rounded.toInt() else rounded
}
