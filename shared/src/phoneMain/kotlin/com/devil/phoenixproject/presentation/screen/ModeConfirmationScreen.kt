package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.background
import com.devil.phoenixproject.presentation.components.ExpressiveCard
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.CycleTemplate
import com.devil.phoenixproject.domain.model.ExerciseConfig
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.echoLevelLabel
import com.devil.phoenixproject.domain.model.percentLabel
import com.devil.phoenixproject.domain.model.TemplateExercise
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.presentation.components.ExerciseConfigModal
import com.devil.phoenixproject.presentation.util.ResponsiveDimensions
import com.devil.phoenixproject.presentation.util.WeightDisplayFormatter
import com.devil.phoenixproject.presentation.util.programModeShortLabel
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.ui.theme.screenBackgroundBrush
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
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(screenBackgroundBrush()),
    ) {
        // Main content - scrollable list
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(Spacing.medium),
            verticalArrangement = Arrangement.spacedBy(Spacing.medium),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Header with title
            item(key = "title") {
                Text(
                    text = stringResource(Res.string.mode_confirm_title),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = widthConstraintModifier.padding(bottom = Spacing.small),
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
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = template.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(Spacing.small))
                    Text(
                        text = stringResource(Res.string.mode_confirm_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Group exercises by day
            template.days.forEach { day ->
                // Day header
                item(key = "day_header_${day.dayNumber}") {
                    Card(
                        modifier = widthConstraintModifier,
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                        ),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(Spacing.medium),
                        ) {
                            Text(
                                text = day.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )

                            if (day.isRestDay || day.routine == null) {
                                Text(
                                    text = stringResource(Res.string.mode_confirm_rest_day),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            } else {
                                Text(
                                    text = day.routine.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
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

            // Bottom spacer for better scroll experience
            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(Spacing.medium))
            }
        }

        // Bottom action bar
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = widthConstraintModifier
                        .height(IntrinsicSize.Max)
                        .navigationBarsPadding()
                        .padding(Spacing.medium),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.small),
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .heightIn(min = 56.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Text(
                            stringResource(Res.string.action_cancel),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Button(
                        onClick = { onConfirm(exerciseConfigs.toMap()) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .heightIn(min = 56.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                        ),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Text(
                            stringResource(Res.string.cd_create_cycle),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    } // End Column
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

    ExpressiveCard(
        onClick = { showConfigModal = true },
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.medium),
            horizontalArrangement = Arrangement.spacedBy(Spacing.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = exercise.exerciseName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                // Sets x Reps info
                val setsRepsText = if (exercise.isPercentageBased) {
                    stringResource(
                        Res.string.mode_confirm_sets_531,
                        exercise.percentageSets?.size ?: exercise.sets,
                    )
                } else {
                    "${exercise.sets} x ${exercise.reps ?: "AMRAP"}"
                }

                Text(
                    text = setsRepsText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Mode + Weight badges
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.extraSmall, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(Spacing.extraSmall),
            ) {
                // Mode badge
                Surface(
                    shape = RoundedCornerShape(Spacing.small),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = programModeShortLabel(config.mode),
                        modifier = Modifier.padding(horizontal = Spacing.small, vertical = Spacing.extraSmall),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }

                // Echo adapts its load to the lifter, so it shows its settings instead of a weight.
                if (config.mode == ProgramMode.Echo) {
                    Surface(
                        shape = RoundedCornerShape(Spacing.small),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = stringResource(Res.string.hud_adaptive),
                            modifier = Modifier.padding(horizontal = Spacing.small, vertical = Spacing.extraSmall),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    Text(
                        text = stringResource(
                            Res.string.echo_level_eccentric_summary,
                            echoLevelLabel(config.echoLevel),
                            percentLabel(config.eccentricLoadPercent),
                        ),
                        modifier = Modifier.padding(vertical = Spacing.extraSmall),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (config.weightPerCableKg > 0f) {
                    // Weight badge (if configured) — shows per-cable weight in user's unit
                    val displayWeight = kgToDisplay(config.weightPerCableKg, weightUnit)
                    val unitLabel = weightUnit.name.lowercase()
                    val weightText = if (displayWeight % 1f == 0f) {
                        "${displayWeight.toInt()}$unitLabel"
                    } else {
                        "${displayWeight.format(1)}$unitLabel"
                    }
                    Surface(
                        shape = RoundedCornerShape(Spacing.small),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = weightText,
                            modifier = Modifier.padding(horizontal = Spacing.small, vertical = Spacing.extraSmall),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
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
