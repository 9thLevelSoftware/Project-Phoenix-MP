package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.CycleTemplate
import com.devil.phoenixproject.domain.model.ExerciseConfig
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.TemplateExercise
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.echoLevelLabel
import com.devil.phoenixproject.domain.model.percentLabel
import com.devil.phoenixproject.presentation.components.ExerciseConfigModal
import com.devil.phoenixproject.presentation.components.PhoenixDialogActions
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixSectionTitle
import com.devil.phoenixproject.presentation.util.ResponsiveDimensions
import com.devil.phoenixproject.presentation.util.WeightDisplayFormatter
import com.devil.phoenixproject.presentation.util.programModeShortLabel
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.util.UnitConverter
import com.devil.phoenixproject.util.format
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Mode Confirmation Screen
 *
 * Shows users the exercises in a template with their suggested modes.
 * Users can tap exercise cards to open a modal and configure mode + settings.
 *
 * @param template The cycle template being configured
 * @param oneRepMaxValues Map of exercise name to 1RM value in kg (if available)
 * @param prWeightValues Map of exercise name to best PR weight in kg (for PR indicator)
 * @param onConfirm Callback with exercise name to ExerciseConfig mapping when user confirms
 * @param onCancel Callback when user cancels
 */
/**
 * Note: This screen is rendered inside EnhancedMainScreen's Scaffold and should NOT
 * have its own Scaffold/TopAppBar to avoid visual conflicts (Unified Bar spec).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModeConfirmationScreen(
    template: CycleTemplate,
    oneRepMaxValues: Map<String, Float> = emptyMap(),
    prWeightValues: Map<String, Float> = emptyMap(),
    weightUnit: WeightUnit = WeightUnit.KG,
    kgToDisplay: (Float, WeightUnit) -> Float = { kg, unit ->
        if (unit == WeightUnit.LB) UnitConverter.kgToLb(kg) else kg
    },
    onConfirm: (Map<String, ExerciseConfig>) -> Unit,
    onCancel: () -> Unit,
    weightStepKg: Float = 2.5f, // Issue #266: Configurable weight step in kg
    // Same offline ceiling as the routine/exercise editors. The caller passes
    // CommandLimits.planningMaxWeightPerCableKg(userPreferences.lastConnectedModel).
    // No default, so a new caller cannot fall back to the widest (Trainer+) ceiling.
    planningMaxWeightPerCableKg: Float,
    displayToKg: (Float, WeightUnit) -> Float = { display, unit ->
        if (unit == WeightUnit.LB) display / UnitConverter.KG_TO_LB else display
    },
    formatWeight: (Float, WeightUnit) -> String = { kg, unit ->
        val display = kgToDisplay(kg, unit)
        "${WeightDisplayFormatter.formatDisplayNumber(display)} ${unit.name.lowercase()}"
    },
) {
    // State: Map of exercise name to ExerciseConfig
    // Note: Bodyweight exercises (null suggestedMode) are excluded - they don't use cables
    val exerciseConfigs = remember {
        mutableStateMapOf<String, ExerciseConfig>().apply {
            // Initialize with ExerciseConfig from template (skip bodyweight exercises)
            template.days.forEach { day ->
                day.routine?.exercises?.forEach { exercise ->
                    exercise.suggestedMode?.let { mode ->
                        put(
                            exercise.exerciseName,
                            ExerciseConfig.fromTemplate(
                                exerciseName = exercise.exerciseName,
                                suggestedMode = mode,
                                oneRepMaxKg = oneRepMaxValues[exercise.exerciseName],
                            ),
                        )
                    }
                }
            }
        }
    }

    val contentMaxWidth = ResponsiveDimensions.contentMaxWidth()
    val widthConstraintModifier = if (contentMaxWidth != null) {
        Modifier.widthIn(max = contentMaxWidth).fillMaxWidth()
    } else {
        Modifier.fillMaxWidth()
    }

    // D-12: Column split replaces fixed 100.dp bottom padding so the scrollable list and
    // pinned bottom bar never overlap regardless of font scaling.
    PhoenixScreenBackground {
        Column(modifier = Modifier.fillMaxSize()) {
            // Main content - scrollable list
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    horizontal = PhoenixScreenDefaults.HorizontalPadding,
                    vertical = 14.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Header with title
                item(key = "title") {
                    Text(
                        text = stringResource(Res.string.mode_confirm_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = widthConstraintModifier,
                    )
                }

                // Template name and description header
                item(key = "header") {
                    Column(
                        modifier = widthConstraintModifier,
                        verticalArrangement = Arrangement.spacedBy(Spacing.extraSmall),
                    ) {
                        Text(
                            text = template.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        PhoenixMutedText(template.description)
                        PhoenixMutedText(stringResource(Res.string.mode_confirm_subtitle))
                    }
                }

                // Group exercises by day
                template.days.forEach { day ->
                    // Day header
                    item(key = "day_header_${day.dayNumber}") {
                        val routineName = day.routine?.takeUnless { day.isRestDay }?.name
                        Column(modifier = widthConstraintModifier.padding(top = 6.dp)) {
                            PhoenixSectionTitle(
                                if (routineName == null || routineName == day.name) day.name else "${day.name} • $routineName",
                            )
                            if (routineName == null) {
                                PhoenixMutedText(stringResource(Res.string.mode_confirm_rest_day))
                            }
                        }
                    }

                    // Exercise list for this day (excluding bodyweight exercises)
                    if (!day.isRestDay && day.routine != null) {
                        // Filter to only cable exercises (those with a suggested mode)
                        val cableExercises = day.routine.exercises.filter { it.suggestedMode != null }
                        itemsIndexed(
                            items = cableExercises,
                            // Index in the key guards against same-name duplicates on one day
                            // (LazyColumn crashes on repeated keys). #633 review.
                            key = { index, exercise -> "${day.dayNumber}_${index}_${exercise.exerciseName}" },
                        ) { _, exercise ->
                            // The exact config the card displays — also the baseline for
                            // detecting a real user weight edit below. Falling back to
                            // fromTemplate keeps edit detection correct even if this exercise
                            // was never seeded into exerciseConfigs (#633 review, P2).
                            val displayedConfig = exerciseConfigs[exercise.exerciseName]
                                ?: ExerciseConfig.fromTemplate(
                                    exerciseName = exercise.exerciseName,
                                    suggestedMode = exercise.suggestedMode,
                                    oneRepMaxKg = oneRepMaxValues[exercise.exerciseName],
                                )
                            ConfigurableExerciseCard(
                                exercise = exercise,
                                config = displayedConfig,
                                oneRepMaxKg = oneRepMaxValues[exercise.exerciseName],
                                prWeight = prWeightValues[exercise.exerciseName],
                                weightUnit = weightUnit,
                                kgToDisplay = kgToDisplay,
                                displayToKg = displayToKg,
                                formatWeight = formatWeight,
                                onConfigUpdated = { newConfig ->
                                    // Mark the weight as user-edited only when it actually changed
                                    // from what the card showed — auto-filled 1RM defaults must not
                                    // pin the exercise to an absolute weight (#633 review, P1).
                                    exerciseConfigs[exercise.exerciseName] = newConfig.copy(
                                        userEditedWeight = displayedConfig.userEditedWeight ||
                                            newConfig.weightPerCableKg != displayedConfig.weightPerCableKg,
                                    )
                                },
                                weightStepKg = weightStepKg,
                                planningMaxWeightPerCableKg = planningMaxWeightPerCableKg,
                                modifier = widthConstraintModifier,
                            )
                        }
                    }
                }
            }

            // Bottom action bar
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                // One third to two thirds, stacked when a label does not fit its column.
                PhoenixDialogActions(
                    confirmLabel = stringResource(Res.string.cd_create_cycle),
                    onConfirm = { onConfirm(exerciseConfigs.toMap()) },
                    dismissLabel = stringResource(Res.string.action_cancel),
                    onDismiss = onCancel,
                    modifier = widthConstraintModifier
                        .navigationBarsPadding()
                        .padding(horizontal = PhoenixScreenDefaults.HorizontalPadding, vertical = 12.dp),
                )
            }
        }
    }
}

/**
 * Tappable card showing exercise info with mode and weight badges.
 * Tapping opens the ExerciseConfigModal for detailed configuration.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConfigurableExerciseCard(
    exercise: TemplateExercise,
    config: ExerciseConfig,
    oneRepMaxKg: Float?,
    prWeight: Float? = null,
    weightUnit: WeightUnit = WeightUnit.KG,
    kgToDisplay: (Float, WeightUnit) -> Float = { kg, unit ->
        if (unit == WeightUnit.LB) UnitConverter.kgToLb(kg) else kg
    },
    displayToKg: (Float, WeightUnit) -> Float = { display, unit ->
        if (unit == WeightUnit.LB) display / UnitConverter.KG_TO_LB else display
    },
    formatWeight: (Float, WeightUnit) -> String = { kg, unit ->
        val display = kgToDisplay(kg, unit)
        "${WeightDisplayFormatter.formatDisplayNumber(display)} ${unit.name.lowercase()}"
    },
    onConfigUpdated: (ExerciseConfig) -> Unit,
    weightStepKg: Float = 2.5f, // Issue #266
    planningMaxWeightPerCableKg: Float,
    modifier: Modifier = Modifier,
) {
    var showConfigModal by remember { mutableStateOf(false) }

    PhoenixRowSurface(modifier = modifier, onClick = { showConfigModal = true }) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(start = 12.dp, top = 8.dp, end = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = exercise.exerciseName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )

                // Sets x Reps info, then the load the exercise will start with
                val setsRepsText = if (exercise.isPercentageBased) {
                    stringResource(
                        Res.string.mode_confirm_sets_531,
                        exercise.percentageSets?.size ?: exercise.sets,
                    )
                } else {
                    "${exercise.sets} x ${exercise.reps ?: "AMRAP"}"
                }
                // Echo adapts its load to the lifter, so it shows its settings instead of a weight.
                val loadDetails = if (config.mode == ProgramMode.Echo) {
                    listOf(
                        stringResource(Res.string.hud_adaptive),
                        stringResource(
                            Res.string.echo_level_eccentric_summary,
                            echoLevelLabel(config.echoLevel),
                            percentLabel(config.eccentricLoadPercent),
                        ),
                    )
                } else if (config.weightPerCableKg > 0f) {
                    // Per-cable weight in the user's unit
                    val displayWeight = kgToDisplay(config.weightPerCableKg, weightUnit)
                    val unitLabel = weightUnit.name.lowercase()
                    listOf(
                        if (displayWeight % 1f == 0f) {
                            "${displayWeight.toInt()}$unitLabel"
                        } else {
                            "${displayWeight.format(1)}$unitLabel"
                        },
                    )
                } else {
                    emptyList()
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DetailText(setsRepsText)
                    loadDetails.forEach { detail ->
                        // The dot wraps with its detail, so no line ends on one.
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DetailText("•")
                            DetailText(detail)
                        }
                    }
                }
            }

            ModePill(programModeShortLabel(config.mode))
        }
    }

    // Show config modal when tapped
    if (showConfigModal) {
        ExerciseConfigModal(
            exerciseName = exercise.exerciseName,
            templateSets = exercise.sets,
            templateReps = exercise.reps,
            oneRepMaxKg = oneRepMaxKg,
            prWeight = prWeight,
            initialConfig = config,
            onConfirm = { newConfig ->
                onConfigUpdated(newConfig)
                showConfigModal = false
            },
            onDismiss = { showConfigModal = false },
            weightStepKg = weightStepKg,
            planningMaxWeightPerCableKg = planningMaxWeightPerCableKg,
            weightUnit = weightUnit,
            kgToDisplay = kgToDisplay,
            displayToKg = displayToKg,
            formatWeight = formatWeight,
        )
    }
}

@Composable
private fun DetailText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** The exercise's mode, drawn as a drop-down; the whole row opens the configuration. */
@Composable
private fun ModePill(label: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = CircleShape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.heightIn(min = 40.dp).padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Icon(
                Icons.Default.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
