package com.devil.phoenixproject.presentation.components

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.ExerciseConfig
import com.devil.phoenixproject.domain.model.ProgramMode
import kotlin.math.roundToInt
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.percentLabel
import com.devil.phoenixproject.domain.powerloss.PowerLossProtocolFamily
import com.devil.phoenixproject.domain.powerloss.TargetMode
import com.devil.phoenixproject.presentation.powerloss.PowerLossConfigDraftState
import com.devil.phoenixproject.presentation.powerloss.PowerLossUiCopy
import com.devil.phoenixproject.presentation.powerloss.resolve
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.presentation.util.WeightDisplayFormatter
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.util.UnitConverter
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Modal dialog for configuring a single exercise's mode and mode-specific settings.
 * Does NOT include reps/sets/rest - those come from the template.
 *
 * @param exerciseName Display name of the exercise being configured
 * @param templateSets Number of sets from the template
 * @param templateReps Number of reps from the template (null for AMRAP)
 * @param oneRepMaxKg User's estimated 1RM for this exercise (null if unknown)
 * @param prWeight User's Personal Record weight for this exercise/mode (null if no PR)
 * @param initialConfig Initial exercise configuration to edit
 * @param onConfirm Callback when user confirms the configuration
 * @param onDismiss Callback when user dismisses the modal
 * @param planningMaxWeightPerCableKg Per-cable ceiling for the weight stepper, in kg.
 *   Callers supply [com.devil.phoenixproject.util.CommandLimits.planningMaxWeightPerCableKg]
 *   for the last connected trainer. Nothing is commanded from this modal.
 */
@Composable
fun ExerciseConfigModal(
    exerciseName: String,
    templateSets: Int,
    templateReps: Int?,
    oneRepMaxKg: Float?,
    prWeight: Float? = null,
    initialConfig: ExerciseConfig,
    onConfirm: (ExerciseConfig) -> Unit,
    onDismiss: () -> Unit,
    weightStepKg: Float = 2.5f, // Issue #266: Configurable weight step in kg
    // No default: a caller that forgot it would silently get the widest (Trainer+) ceiling.
    planningMaxWeightPerCableKg: Float,
    // Callers with an execution plan supply its protocol-specific working-rep ceiling.
    maxAllowedWorkingReps: Int = com.devil.phoenixproject.presentation.manager.MAX_POWER_LOSS_CAP,
    weightUnit: WeightUnit = WeightUnit.KG,
    kgToDisplay: (Float, WeightUnit) -> Float = { kg, unit ->
        WeightDisplayFormatter.toPerCableDisplayWeight(kg, unit)
    },
    displayToKg: (Float, WeightUnit) -> Float = { display, unit ->
        when (unit) {
            WeightUnit.KG -> display
            WeightUnit.LB -> display / UnitConverter.KG_TO_LB
        }
    },
    formatWeight: (Float, WeightUnit) -> String = { kg, unit ->
        val display = kgToDisplay(kg, unit)
        "${WeightDisplayFormatter.formatDisplayNumber(display)} ${unit.name.lowercase()}"
    },
) {
    var config by remember { mutableStateOf(initialConfig) }
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion

    var powerDraft by remember {
        mutableStateOf(
            PowerLossConfigDraftState.seededFrom(
                config = initialConfig.powerLoss.copy(
                    savedNominalReps = initialConfig.powerLoss.savedNominalReps ?: templateReps,
                ),
                maxAllowedWorkingReps = maxAllowedWorkingReps,
                protocolFamily = PowerLossProtocolFamily.of(initialConfig.mode, isJustLiftExecutionStyle = false),
            ),
        )
    }
    val currentProtocolFamily = PowerLossProtocolFamily.of(config.mode, isJustLiftExecutionStyle = false)
    LaunchedEffect(currentProtocolFamily) {
        if (powerDraft.protocolFamily != currentProtocolFamily) {
            powerDraft = powerDraft.copy(protocolFamily = currentProtocolFamily)
        }
    }

    PhoenixModalDialogFrame(
        title = exerciseName,
        onDismiss = onDismiss,
        confirmLabel = stringResource(Res.string.action_apply),
        confirmEnabled = powerDraft.canApply,
        onConfirm = {
            val committed = powerDraft.apply()
            powerDraft = committed
            val modeConfig = when (config.mode) {
                ProgramMode.Echo -> config.copy(
                    eccentricLoadPercent = EccentricLoad.nearest(config.eccentricLoadPercent).percentage,
                )

                ProgramMode.EccentricOnly -> config.copy(
                    eccentricLoadPercent = config.eccentricLoadPercent.coerceIn(100, 150),
                )

                else -> config
            }
            // A Power-loss target's saved rep count follows the template's reps, not an older save.
            val savedPowerLoss = committed.savedConfig.let { saved ->
                if (saved.targetMode == TargetMode.POWER) {
                    saved.copy(savedNominalReps = templateReps ?: saved.savedNominalReps)
                } else {
                    saved
                }
            }
            onConfirm(modeConfig.copy(powerLoss = savedPowerLoss))
        },
        dismissLabel = stringResource(Res.string.action_cancel),
    ) {
        // Template metadata banner
        ExerciseConfigMetadataRow(
            templateSets = templateSets,
            templateReps = templateReps,
            oneRepMaxKg = oneRepMaxKg,
            weightUnit = weightUnit,
            formatWeight = formatWeight,
        )

        // Mode selector
        ModeSelector(
            selectedMode = config.mode,
            onModeSelected = { newMode ->
                config = config.copy(mode = newMode)
            },
        )

        // Mode-specific config panel
        AnimatedContent(
            targetState = config.mode,
            transitionSpec = {
                if (reduceMotion) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    fadeIn() + slideInVertically { it / 4 } togetherWith
                        fadeOut() + slideOutVertically { -it / 4 }
                }
            },
            label = "mode_panel",
        ) { mode ->
            ModePanelCard {
                // For TUT/TUTBeast, we show the same panel with Beast Mode toggle
                val effectiveMode = if (mode == ProgramMode.TUTBeast) ProgramMode.TUT else mode

                when (effectiveMode) {
                    ProgramMode.OldSchool -> OldSchoolConfigPanel(
                        weight = config.weightPerCableKg,
                        onWeightChange = { config = config.copy(weightPerCableKg = it) },
                        prWeight = prWeight,
                        stepKg = weightStepKg,
                        planningMaxWeightPerCableKg = planningMaxWeightPerCableKg,
                        weightUnit = weightUnit,
                        kgToDisplay = kgToDisplay,
                        displayToKg = displayToKg,
                        formatWeight = formatWeight,
                    )

                    ProgramMode.TUT -> TutConfigPanel(
                        weight = config.weightPerCableKg,
                        onWeightChange = { config = config.copy(weightPerCableKg = it) },
                        isBeastMode = config.mode == ProgramMode.TUTBeast,
                        onBeastModeChange = { enabled ->
                            config = config.copy(
                                mode = if (enabled) ProgramMode.TUTBeast else ProgramMode.TUT,
                            )
                        },
                        prWeight = prWeight,
                        stepKg = weightStepKg,
                        planningMaxWeightPerCableKg = planningMaxWeightPerCableKg,
                        weightUnit = weightUnit,
                        kgToDisplay = kgToDisplay,
                        displayToKg = displayToKg,
                        formatWeight = formatWeight,
                    )

                    ProgramMode.Pump -> PumpConfigPanel(
                        weight = config.weightPerCableKg,
                        onWeightChange = { config = config.copy(weightPerCableKg = it) },
                        prWeight = prWeight,
                        stepKg = weightStepKg,
                        planningMaxWeightPerCableKg = planningMaxWeightPerCableKg,
                        weightUnit = weightUnit,
                        kgToDisplay = kgToDisplay,
                        displayToKg = displayToKg,
                        formatWeight = formatWeight,
                    )

                    ProgramMode.EccentricOnly -> EccentricConfigPanel(
                        weight = config.weightPerCableKg,
                        onWeightChange = { config = config.copy(weightPerCableKg = it) },
                        eccentricPercent = config.eccentricLoadPercent,
                        onEccentricPercentChange = { config = config.copy(eccentricLoadPercent = it) },
                        prWeight = prWeight,
                        stepKg = weightStepKg,
                        planningMaxWeightPerCableKg = planningMaxWeightPerCableKg,
                        weightUnit = weightUnit,
                        kgToDisplay = kgToDisplay,
                        displayToKg = displayToKg,
                        formatWeight = formatWeight,
                    )

                    ProgramMode.Echo -> EchoConfigPanel(
                        echoLevel = config.echoLevel,
                        onEchoLevelChange = { config = config.copy(echoLevel = it) },
                        eccentricPercent = config.eccentricLoadPercent,
                        onEccentricPercentChange = { config = config.copy(eccentricLoadPercent = it) },
                    )

                    ProgramMode.TUTBeast -> Unit // Mapped to TUT above; unreachable but required for exhaustiveness
                }
            }
        }

        // Issue #1392: the set target (Rep target | Power-loss target) for this exercise.
        Column {
            PhoenixSectionTitle(PowerLossUiCopy.SECTION_HEADING.resolve())
            PhoenixGroupCard {
                PowerLossSetTargetSection(
                    draft = powerDraft,
                    onDraftChange = { powerDraft = it },
                    showTitle = false,
                )
            }
        }
    }
}

@Composable
private fun ExerciseConfigMetadataRow(
    templateSets: Int,
    templateReps: Int?,
    oneRepMaxKg: Float?,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(Spacing.small),
    ) {
        val tile = Modifier.weight(1f).fillMaxHeight()
        MetaTile(stringResource(Res.string.config_meta_sets), templateSets.toString(), tile)
        MetaTile(
            stringResource(Res.string.config_meta_reps),
            templateReps?.toString() ?: stringResource(Res.string.label_amrap),
            tile,
        )
        oneRepMaxKg?.let {
            MetaTile(stringResource(Res.string.config_meta_1rm), formatWeight(it, weightUnit), tile)
        }
    }
}

@Composable
private fun MetaTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = Spacing.small),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

// ==================== MODE-SPECIFIC PANELS ====================

@Composable
private fun OldSchoolConfigPanel(
    weight: Float,
    onWeightChange: (Float) -> Unit,
    planningMaxWeightPerCableKg: Float,
    prWeight: Float? = null,
    stepKg: Float = 2.5f,
    weightUnit: WeightUnit,
    kgToDisplay: (Float, WeightUnit) -> Float,
    displayToKg: (Float, WeightUnit) -> Float,
    formatWeight: (Float, WeightUnit) -> String,
) {
    ModeInfoCard(
        title = stringResource(Res.string.mode_old_school),
        description = stringResource(Res.string.config_mode_old_school_desc),
    )
    WeightStepper(
        weight = weight,
        onWeightChange = onWeightChange,
        label = stringResource(Res.string.starting_weight),
        prWeight = prWeight,
        step = stepKg,
        maxWeight = planningMaxWeightPerCableKg,
        weightUnit = weightUnit,
        kgToDisplay = kgToDisplay,
        displayToKg = displayToKg,
        formatWeight = formatWeight,
    )
}

@Composable
private fun TutConfigPanel(
    weight: Float,
    onWeightChange: (Float) -> Unit,
    isBeastMode: Boolean,
    onBeastModeChange: (Boolean) -> Unit,
    planningMaxWeightPerCableKg: Float,
    prWeight: Float? = null,
    stepKg: Float = 2.5f,
    weightUnit: WeightUnit,
    kgToDisplay: (Float, WeightUnit) -> Float,
    displayToKg: (Float, WeightUnit) -> Float,
    formatWeight: (Float, WeightUnit) -> String,
) {
    ModeInfoCard(
        title = if (isBeastMode) {
            stringResource(
                Res.string.config_mode_tut_beast_title,
            )
        } else {
            stringResource(Res.string.config_mode_tut_title)
        },
        description = if (isBeastMode) {
            stringResource(Res.string.config_mode_tut_beast_desc)
        } else {
            stringResource(Res.string.config_mode_tut_desc)
        },
    )
    WeightStepper(
        weight = weight,
        onWeightChange = onWeightChange,
        label = stringResource(Res.string.starting_weight),
        prWeight = prWeight,
        step = stepKg,
        maxWeight = planningMaxWeightPerCableKg,
        weightUnit = weightUnit,
        kgToDisplay = kgToDisplay,
        displayToKg = displayToKg,
        formatWeight = formatWeight,
    )

    // Beast Mode Toggle
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(
                value = isBeastMode,
                role = Role.Switch,
                onValueChange = onBeastModeChange,
            ),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = Spacing.small),
        ) {
            Text(
                text = stringResource(Res.string.config_beast_mode),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                letterSpacing = 1.sp,
            )
            Text(
                text = if (isBeastMode) {
                    stringResource(
                        Res.string.config_extended_difficulty,
                    )
                } else {
                    stringResource(Res.string.config_standard_tut)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = isBeastMode,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.primary,
                checkedTrackColor = MaterialTheme.colorScheme.primaryContainer,
                uncheckedThumbColor = MaterialTheme.colorScheme.outline,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
        )
    }
}

@Composable
private fun PumpConfigPanel(
    weight: Float,
    onWeightChange: (Float) -> Unit,
    planningMaxWeightPerCableKg: Float,
    prWeight: Float? = null,
    stepKg: Float = 2.5f,
    weightUnit: WeightUnit,
    kgToDisplay: (Float, WeightUnit) -> Float,
    displayToKg: (Float, WeightUnit) -> Float,
    formatWeight: (Float, WeightUnit) -> String,
) {
    ModeInfoCard(
        title = stringResource(Res.string.config_mode_pump_title),
        description = stringResource(Res.string.config_mode_pump_desc),
    )
    WeightStepper(
        weight = weight,
        onWeightChange = onWeightChange,
        label = stringResource(Res.string.starting_weight),
        prWeight = prWeight,
        step = stepKg,
        maxWeight = planningMaxWeightPerCableKg,
        weightUnit = weightUnit,
        kgToDisplay = kgToDisplay,
        displayToKg = displayToKg,
        formatWeight = formatWeight,
    )
}

@Composable
private fun EccentricConfigPanel(
    weight: Float,
    onWeightChange: (Float) -> Unit,
    eccentricPercent: Int,
    onEccentricPercentChange: (Int) -> Unit,
    planningMaxWeightPerCableKg: Float,
    prWeight: Float? = null,
    stepKg: Float = 2.5f,
    weightUnit: WeightUnit,
    kgToDisplay: (Float, WeightUnit) -> Float,
    displayToKg: (Float, WeightUnit) -> Float,
    formatWeight: (Float, WeightUnit) -> String,
) {
    WeightStepper(
        weight = weight,
        onWeightChange = onWeightChange,
        label = stringResource(Res.string.starting_weight),
        prWeight = prWeight,
        step = stepKg,
        maxWeight = planningMaxWeightPerCableKg,
        weightUnit = weightUnit,
        kgToDisplay = kgToDisplay,
        displayToKg = displayToKg,
        formatWeight = formatWeight,
    )
    EccentricSlider(
        percent = eccentricPercent.coerceIn(100, 150),
        onPercentChange = onEccentricPercentChange,
        label = stringResource(Res.string.eccentric_overload),
    )
}

@Composable
private fun EchoConfigPanel(
    echoLevel: EchoLevel,
    onEchoLevelChange: (EchoLevel) -> Unit,
    eccentricPercent: Int,
    onEccentricPercentChange: (Int) -> Unit,
) {
    EchoLevelPillSelector(
        selectedLevel = echoLevel,
        onLevelChange = onEchoLevelChange,
    )

    // Echo only runs the EccentricLoad values, 10% apart in this range. A stored load below
    // the range stays as shown unless the user moves the slider.
    EccentricSlider(
        percent = EccentricLoad.nearest(eccentricPercent).percentage,
        onPercentChange = onEccentricPercentChange,
        label = stringResource(Res.string.eccentric_load),
        stepPercent = 10,
    )
}

@Composable
private fun EccentricSlider(percent: Int, onPercentChange: (Int) -> Unit, label: String, stepPercent: Int = 5) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = percentLabel(percent),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Spacer(modifier = Modifier.height(Spacing.small))

        ExpressiveSlider(
            value = percent.coerceIn(100, 150).toFloat(),
            onValueChange = { onPercentChange(it.roundToInt()) },
            valueRange = 100f..150f,
            steps = 50 / stepPercent - 1,
            remoteStep = if (stepPercent == 5) 1f else stepPercent.toFloat(),
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = percentLabel(100), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(text = percentLabel(150), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The card holding the controls of the selected mode. */
@Composable
private fun ModePanelCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
private fun ModeInfoCard(title: String, description: String) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        PhoenixMutedText(description)
    }
}
