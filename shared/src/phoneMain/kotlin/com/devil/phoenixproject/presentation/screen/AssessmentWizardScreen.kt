package com.devil.phoenixproject.presentation.screen

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material3.*
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.presentation.components.AnimatedActionButton
import com.devil.phoenixproject.presentation.components.ExerciseDemoImage
import com.devil.phoenixproject.presentation.components.IconAnimation
import com.devil.phoenixproject.presentation.components.LoadingIndicator
import com.devil.phoenixproject.presentation.components.LoadingIndicatorSize
import com.devil.phoenixproject.presentation.components.PhoenixActionShape
import com.devil.phoenixproject.presentation.components.PhoenixActivityRow
import com.devil.phoenixproject.presentation.components.PhoenixButton
import com.devil.phoenixproject.presentation.components.PhoenixButtonStyle
import com.devil.phoenixproject.presentation.components.PhoenixFlatCard
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixSectionTitle
import com.devil.phoenixproject.presentation.components.PhoenixStatusDot
import com.devil.phoenixproject.presentation.components.exercisepicker.ExerciseFilterShelf
import com.devil.phoenixproject.presentation.components.exercisepicker.filterAssessmentCandidates
import com.devil.phoenixproject.presentation.components.phoenixTextFieldColors
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.presentation.util.ResponsiveDimensions
import com.devil.phoenixproject.presentation.viewmodel.AssessmentStep
import com.devil.phoenixproject.presentation.viewmodel.AssessmentUiEvent
import com.devil.phoenixproject.presentation.viewmodel.AssessmentViewModel
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import com.devil.phoenixproject.ui.theme.ExpressiveMotion
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.ui.theme.celebrationBackgroundBrush
import com.devil.phoenixproject.util.KmpUtils
import com.devil.phoenixproject.util.UnitConverter
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Multi-step assessment wizard screen for guided VBT strength testing.
 *
 * Walks the user through: exercise selection -> image instruction ->
 * progressive weight loading with velocity tracking -> results with
 * 1RM estimate and override option -> save confirmation.
 *
 * @param viewModel AssessmentViewModel managing wizard state
 * @param exerciseId Optional pre-selected exercise ID (from exercise detail navigation)
 * @param onNavigateBack Callback to navigate back when assessment is complete or cancelled
 */
/**
 * @param metricsFlow Live BLE metrics flow for velocity capture during assessment sets.
 *        When null, the wizard falls back to manual velocity entry (e.g., when not connected).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssessmentWizardScreen(
    viewModel: AssessmentViewModel,
    profileId: String,
    exerciseId: String? = null,
    onNavigateBack: () -> Unit,
    metricsFlow: StateFlow<WorkoutMetric?>? = null,
    weightUnit: WeightUnit = WeightUnit.KG,
) {
    require(profileId.isNotBlank()) { "Assessment profileId must not be blank" }
    val currentStep by viewModel.currentStep.collectAsState()
    val exercises by viewModel.exercises.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val saveFailureMessage = stringResource(Res.string.assessment_save_failed)
    LaunchedEffect(viewModel, saveFailureMessage) {
        viewModel.events.collect { event ->
            when (event) {
                AssessmentUiEvent.SaveFailed ->
                    snackbarHostState.showSnackbar(saveFailureMessage)
            }
        }
    }

    // Auto-select exercise if ID is provided
    LaunchedEffect(exerciseId, exercises) {
        if (exerciseId != null && exercises.isNotEmpty()) {
            viewModel.selectExerciseById(exerciseId)
        }
    }

    val contentMaxWidth = ResponsiveDimensions.contentMaxWidth()
    val widthModifier = if (contentMaxWidth != null) {
        Modifier.widthIn(max = contentMaxWidth).fillMaxWidth()
    } else {
        Modifier.fillMaxWidth()
    }

    PhoenixScreenBackground {
        val stepNumber = when (currentStep) {
            is AssessmentStep.ExerciseSelection -> 1
            is AssessmentStep.Instruction -> 2
            is AssessmentStep.ProgressiveLoading -> 3
            is AssessmentStep.Results -> 4
            else -> null
        }
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (stepNumber != null) {
                Box(modifier = widthModifier) {
                    WizardStepIndicator(currentStep = stepNumber, totalSteps = 4)
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Box(modifier = widthModifier.fillMaxHeight()) {
                    when (val step = currentStep) {
                        is AssessmentStep.ExerciseSelection -> ExerciseSelectionContent(
                            step = step,
                            onSearchQueryChange = viewModel::updateSearchQuery,
                            onToggleFavorites = viewModel::toggleFavorites,
                            onToggleEssentials = viewModel::toggleEssentials,
                            onToggleCustom = viewModel::toggleCustom,
                            onResetFilters = viewModel::resetSearchAndFilters,
                            onExerciseSelected = viewModel::selectExercise,
                        )

                        is AssessmentStep.Instruction -> InstructionContent(
                            step = step,
                            onStartAssessment = viewModel::startAssessment,
                            onBack = viewModel::reset,
                        )

                        is AssessmentStep.ProgressiveLoading -> ProgressiveLoadingContent(
                            step = step,
                            weightUnit = weightUnit,
                            onRecordSet = viewModel::recordSet,
                            onStartCapture = { metricsFlow?.let { viewModel.startVelocityCapture(it) } },
                            onStopCapture = { viewModel.stopVelocityCapture() },
                            hasBleMetrics = metricsFlow != null,
                            onCancel = viewModel::reset,
                        )

                        is AssessmentStep.Results -> ResultsContent(
                            step = step,
                            weightUnit = weightUnit,
                            onAccept = { overrideKg ->
                                viewModel.acceptResult(
                                    profileId = profileId,
                                    overrideKg = overrideKg,
                                )
                            },
                            onDiscard = viewModel::reset,
                        )

                        is AssessmentStep.Saving -> SavingContent()

                        is AssessmentStep.Complete -> CompleteContent(
                            step = step,
                            weightUnit = weightUnit,
                            onDone = onNavigateBack,
                        )
                    }
                }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

// ---------- Wizard Step Indicator ----------

/**
 * Compact step-progress indicator for the 4 user-visible assessment steps.
 *
 * Shows a localized "Step N of 4" label over one bar per step, filled up to the current one.
 * Hidden on Saving/Complete (transient/terminal steps).
 */
@Composable
internal fun WizardStepIndicator(
    currentStep: Int,
    totalSteps: Int,
    modifier: Modifier = Modifier,
) {
    val stepLabel = stringResource(Res.string.wizard_step_of, currentStep, totalSteps)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PhoenixScreenDefaults.HorizontalPadding, vertical = Spacing.small)
            .semantics(mergeDescendants = true) { contentDescription = stepLabel },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.extraSmall),
    ) {
        Text(
            text = stepLabel,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            repeat(totalSteps) { index ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp)
                        .background(
                            color = if (index < currentStep) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            shape = CircleShape,
                        ),
                )
            }
        }
    }
}

// ---------- Step 1: Exercise Selection ----------

@Composable
internal fun ExerciseSelectionContent(
    step: AssessmentStep.ExerciseSelection,
    onSearchQueryChange: (String) -> Unit,
    onToggleFavorites: () -> Unit,
    onToggleEssentials: () -> Unit,
    onToggleCustom: () -> Unit,
    onResetFilters: () -> Unit,
    onExerciseSelected: (com.devil.phoenixproject.domain.model.Exercise) -> Unit,
) {
    val filteredExercises = remember(step) { filterAssessmentCandidates(step) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = PhoenixScreenDefaults.HorizontalPadding)
            .padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.small),
    ) {
        Text(
            text = stringResource(Res.string.strength_assessment_cta_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        PhoenixMutedText(stringResource(Res.string.assessment_select_exercise_subtitle))

        // Search field
        OutlinedTextField(
            value = step.searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = { Text(stringResource(Res.string.search_exercises)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = stringResource(Res.string.cd_search)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = PhoenixActionShape,
            colors = phoenixTextFieldColors(),
        )

        ExerciseFilterShelf(
            showFavoritesOnly = step.showFavoritesOnly,
            onToggleFavorites = onToggleFavorites,
            showCustomOnly = step.showCustomOnly,
            onToggleCustom = onToggleCustom,
            enableEssentialsFilter = true,
            showEssentialsOnly = step.showEssentialsOnly,
            onToggleEssentials = onToggleEssentials,
            selectedMuscles = emptySet(),
            onToggleMuscle = {},
            selectedEquipment = emptySet(),
            onToggleEquipment = {},
            onClearAll = onResetFilters,
            showMuscleAndEquipmentFilters = false,
            showClearFilter = false,
            showSelectedCheckmark = true,
        )

        if (filteredExercises.isEmpty()) {
            PhoenixMutedText(
                stringResource(if (step.exercises.isEmpty()) Res.string.assessment_empty_catalog else Res.string.assessment_no_matches),
            )
            if (step.exercises.isNotEmpty()) {
                PhoenixButton(
                    label = stringResource(Res.string.assessment_reset_search_filters),
                    onClick = onResetFilters,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // Exercise list
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            items(filteredExercises, key = { it.id ?: it.name }) { exercise ->
                PhoenixActivityRow(
                    title = exercise.displayName,
                    details = listOf(exercise.muscleGroup),
                    leadingIcon = Icons.Outlined.FitnessCenter,
                    showChevron = true,
                    onClick = { onExerciseSelected(exercise) },
                )
            }
        }
    }
}

// ---------- Step 2: Instruction ----------

@Composable
internal fun InstructionContent(step: AssessmentStep.Instruction, onStartAssessment: () -> Unit, onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = PhoenixScreenDefaults.HorizontalPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = step.exercise.displayName,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            if (step.images.isNotEmpty()) {
                ExerciseDemoImage(
                    imageUrls = step.images.map { it.url },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(MaterialTheme.shapes.medium),
                    contentDescription = step.exercise.displayName,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
                PhoenixSectionTitle(stringResource(Res.string.assessment_protocol_title))
                listOf(
                    stringResource(Res.string.assessment_instruction_1),
                    stringResource(Res.string.assessment_instruction_2),
                    stringResource(Res.string.assessment_instruction_3),
                    stringResource(Res.string.assessment_instruction_4),
                ).forEach { instruction -> NoteRow(instruction) }
            }
        }

        // Buttons anchored cleanly outside the scroll viewport
        PhoenixButton(
            label = stringResource(Res.string.assessment_begin),
            onClick = onStartAssessment,
            modifier = Modifier.fillMaxWidth(),
            style = PhoenixButtonStyle.Primary,
            height = 72.dp,
        )
        PhoenixButton(
            label = stringResource(Res.string.action_back),
            onClick = onBack,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** A full-width row for a sentence that may wrap, marked by a dot or an icon. */
@Composable
private fun NoteRow(text: String, icon: ImageVector? = null, tint: Color = MaterialTheme.colorScheme.primary) {
    PhoenixRowSurface {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon == null) {
                PhoenixStatusDot(tint)
            } else {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
            }
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        }
    }
}

/** One measured set: what it was on the left, its velocity on the right. */
@Composable
private fun VelocityRow(title: String, detail: String?, velocity: String, dotColor: Color) {
    PhoenixActivityRow(
        title = title,
        details = listOfNotNull(detail),
        dotColor = dotColor,
        trailing = {
            Text(velocity, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        },
    )
}

/**
 * A numeric entry. Filled, so its name floats inside the block instead of cutting a notch out of
 * an outline, and stays the field's accessible name.
 */
@Composable
private fun AssessmentField(value: String, onValueChange: (String) -> Unit, label: String, suffix: String? = null) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        suffix = suffix?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = PhoenixActionShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

// ---------- Step 3: Progressive Loading ----------

@Composable
internal fun ProgressiveLoadingContent(
    step: AssessmentStep.ProgressiveLoading,
    weightUnit: WeightUnit,
    onRecordSet: (Float, Float) -> Unit,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    hasBleMetrics: Boolean,
    onCancel: () -> Unit,
) {
    var weightInput by remember(step.currentSetNumber, weightUnit) {
        mutableStateOf(formatDisplayNumber(step.suggestedWeightKg, weightUnit))
    }
    // Manual fallback fields only used when BLE metrics are unavailable
    var velocityInput by remember(step.currentSetNumber) { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PhoenixScreenDefaults.HorizontalPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Which set this is, and the suggested weight
        PhoenixFlatCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(Res.string.assessment_set_progress, step.currentSetNumber),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(if (step.isTotalLoad) Res.string.assessment_suggested_weight_total else Res.string.assessment_suggested_weight_per_cable),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = formatAssessmentWeight(step.suggestedWeightKg, weightUnit),
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
                )
            }
        }

        // Completed sets list
        if (step.recordedSets.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
                PhoenixSectionTitle(stringResource(Res.string.assessment_completed_sets))
                step.recordedSets.forEach { set ->
                    val assessColors = AccessibilityTheme.colors
                    val velocityColor = when {
                        set.meanVelocityMs > 0.8f -> assessColors.success
                        set.meanVelocityMs > 0.5f -> assessColors.warning
                        set.meanVelocityMs > 0.3f -> assessColors.qualityBelowAverage
                        else -> assessColors.error
                    }
                    VelocityRow(
                        title = stringResource(Res.string.set_ready_set_numbered, set.setNumber),
                        detail = formatAssessmentWeight(set.loadKg, weightUnit),
                        velocity = stringResource(
                            Res.string.assessment_velocity_ms,
                            KmpUtils.formatFloat(set.meanVelocityMs, 2),
                        ),
                        dotColor = velocityColor,
                    )
                }
            }
        }

        // Velocity threshold reached: no more sets are needed
        if (step.shouldStop) {
            NoteRow(
                text = stringResource(Res.string.assessment_velocity_threshold_stop),
                icon = Icons.Default.CheckCircle,
                tint = AccessibilityTheme.colors.success,
            )
        }

        // Input section (when not stopped)
        if (!step.shouldStop) {
            if (hasBleMetrics) {
                // BLE velocity capture mode: user performs a set while we capture velocity
                BleVelocityCaptureSection(
                    isCapturing = step.isCapturing,
                    liveVelocityMs = step.liveVelocityMs,
                    suggestedWeight = step.suggestedWeightKg,
                    isTotalLoad = step.isTotalLoad,
                    weightUnit = weightUnit,
                    onStartCapture = onStartCapture,
                    onStopCapture = onStopCapture,
                )
            } else {
                // Manual fallback mode: user types weight and velocity
                ManualInputSection(
                    weightInput = weightInput,
                    isTotalLoad = step.isTotalLoad,
                    velocityInput = velocityInput,
                    weightUnit = weightUnit,
                    onWeightChange = { weightInput = it },
                    onVelocityChange = { velocityInput = it },
                    onRecordSet = onRecordSet,
                )
            }
        }

        PhoenixButton(
            label = stringResource(Res.string.cancel_assessment),
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth(),
            style = PhoenixButtonStyle.Destructive,
            enabled = !step.isCapturing,
        )
    }
}

/**
 * BLE velocity capture UI: shows instructions, live velocity, and start/stop buttons.
 */
@Composable
private fun BleVelocityCaptureSection(
    isCapturing: Boolean,
    liveVelocityMs: Float?,
    suggestedWeight: Float,
    isTotalLoad: Boolean,
    weightUnit: WeightUnit,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
    ) {
        if (!isCapturing) {
            // Pre-set instructions
            Text(
                text = stringResource(
                    Res.string.assessment_set_machine_to,
                    formatAssessmentWeight(suggestedWeight, weightUnit),
                    stringResource(if (isTotalLoad) Res.string.assessment_load_total else Res.string.assessment_load_per_cable),
                ),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            PhoenixMutedText(stringResource(Res.string.assessment_capture_instructions))
            AnimatedActionButton(
                label = stringResource(Res.string.assessment_start_set),
                icon = Icons.Default.PlayArrow,
                onClick = onStartCapture,
                isPrimary = true,
                iconAnimation = IconAnimation.PULSE,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            // Capturing: show live velocity
            PhoenixFlatCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PhoenixMutedText(stringResource(Res.string.assessment_capturing_velocity))
                    val displayVelocity = liveVelocityMs?.let { KmpUtils.formatFloat(it, 2) } ?: "--"
                    Text(
                        text = stringResource(Res.string.assessment_velocity_ms, displayVelocity),
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Black,
                    )
                    PhoenixMutedText(stringResource(Res.string.assessment_mean_concentric_velocity))
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }
            }
            PhoenixButton(
                label = stringResource(Res.string.assessment_end_set),
                onClick = onStopCapture,
                modifier = Modifier.fillMaxWidth(),
                height = 60.dp,
            )
        }
    }
}

/**
 * Manual velocity entry fallback when BLE is not connected.
 */
@Composable
private fun ManualInputSection(
    weightInput: String,
    isTotalLoad: Boolean,
    velocityInput: String,
    weightUnit: WeightUnit,
    onWeightChange: (String) -> Unit,
    onVelocityChange: (String) -> Unit,
    onRecordSet: (Float, Float) -> Unit,
) {
    val unitSuffix = stringResource(if (weightUnit == WeightUnit.LB) Res.string.label_lbs else Res.string.label_kg)
    Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
        PhoenixSectionTitle(stringResource(Res.string.assessment_log_this_set))
        PhoenixRowSurface(shape = MaterialTheme.shapes.medium) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AssessmentField(
                    value = weightInput,
                    onValueChange = onWeightChange,
                    label = stringResource(
                        Res.string.actual_weight_label,
                        stringResource(if (isTotalLoad) Res.string.assessment_load_total else Res.string.assessment_load_per_cable),
                    ),
                    suffix = unitSuffix,
                )
                AssessmentField(
                    value = velocityInput,
                    onValueChange = onVelocityChange,
                    label = stringResource(Res.string.mean_velocity_label),
                )
            }
        }

        val enteredWeight = weightInput.toFloatOrNull()
        val velocity = velocityInput.toFloatOrNull()
        val canLog = enteredWeight != null && enteredWeight > 0f && velocity != null && velocity > 0f
        PhoenixButton(
            label = stringResource(Res.string.assessment_log_set),
            onClick = {
                if (enteredWeight != null && velocity != null) {
                    onRecordSet(parseDisplayWeightToKg(enteredWeight, weightUnit), velocity)
                }
            },
            modifier = Modifier.fillMaxWidth(),
            style = PhoenixButtonStyle.Primary,
            enabled = canLog,
            height = 60.dp,
        )
    }
}

// ---------- Step 4: Results ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ResultsContent(
    step: AssessmentStep.Results,
    weightUnit: WeightUnit,
    onAccept: (Float?) -> Unit,
    onDiscard: () -> Unit,
) {
    var overrideText by remember(step.overrideValueKg, weightUnit) {
        mutableStateOf(
            step.overrideValueKg.toFloatOrNull()
                ?.let { formatDisplayNumber(it, weightUnit) }
                ?: step.overrideValueKg,
        )
    }
    val unitSuffix = stringResource(if (weightUnit == WeightUnit.LB) Res.string.label_lbs else Res.string.label_kg)

    val confidenceText = stringResource(
        when {
            step.r2 > 0.9f -> Res.string.assessment_confidence_high
            step.r2 > 0.7f -> Res.string.assessment_confidence_moderate
            else -> Res.string.assessment_confidence_low
        },
    )
    val confidenceColor = when {
        step.r2 > 0.9f -> AccessibilityTheme.colors.success
        step.r2 > 0.7f -> AccessibilityTheme.colors.warning
        else -> AccessibilityTheme.colors.error
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PhoenixScreenDefaults.HorizontalPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = stringResource(Res.string.assessment_complete_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )

        // Estimated 1RM and how far the regression can be trusted
        PhoenixFlatCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(Res.string.assessment_estimated_1rm),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = formatAssessmentWeight(step.estimatedOneRepMaxKg, weightUnit),
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
                )
                PhoenixMutedText(stringResource(Res.string.assessment_regression_quality), textAlign = TextAlign.Center)
                Text(
                    text = stringResource(
                        Res.string.assessment_confidence_r2,
                        confidenceText,
                        KmpUtils.formatFloat(step.r2, 2),
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = confidenceColor,
                    textAlign = TextAlign.Center,
                )
            }
        }

        // Load-velocity data points
        Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
            PhoenixSectionTitle(stringResource(Res.string.assessment_load_velocity_profile))
            step.loadVelocityPoints.forEach { point ->
                VelocityRow(
                    title = formatAssessmentWeight(point.loadKg, weightUnit),
                    detail = null,
                    velocity = stringResource(Res.string.assessment_velocity_ms, point.meanVelocityMs.toString()),
                    dotColor = AccessibilityTheme.colors.info,
                )
            }
        }

        // Override section
        Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
            PhoenixSectionTitle(stringResource(Res.string.assessment_override_1rm))
            AssessmentField(
                value = overrideText,
                onValueChange = { overrideText = it },
                label = stringResource(Res.string.enter_estimate_label),
                suffix = unitSuffix,
            )
            PhoenixMutedText(stringResource(Res.string.leave_empty_hint), Modifier.padding(horizontal = 4.dp))
        }

        PhoenixButton(
            label = stringResource(Res.string.assessment_accept_and_save),
            onClick = {
                val overrideKg = overrideText.toFloatOrNull()?.let {
                    parseDisplayWeightToKg(it, weightUnit)
                }
                onAccept(overrideKg)
            },
            modifier = Modifier.fillMaxWidth(),
            style = PhoenixButtonStyle.Primary,
            height = 60.dp,
        )
        PhoenixButton(
            label = stringResource(Res.string.action_discard),
            onClick = onDiscard,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ---------- Step 5: Saving ----------

@Composable
internal fun SavingContent() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = PhoenixScreenDefaults.HorizontalPadding),
        contentAlignment = Alignment.Center,
    ) {
        PhoenixRowSurface {
            Row(
                modifier = Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LoadingIndicator(
                    size = LoadingIndicatorSize.Small,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(Res.string.assessment_saving),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

// ---------- Step 6: Complete ----------

@Composable
internal fun CompleteContent(step: AssessmentStep.Complete, weightUnit: WeightUnit, onDone: () -> Unit) {
    // exercise-library-13: SpringBouncy entrance on icon + celebrationBackgroundBrush +
    // hero metric at displayMedium. reduceMotion: iconReady OR reduceMotion = 1f immediately.
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion
    var iconReady by remember { mutableStateOf(false) }
    val iconScale by animateFloatAsState(
        targetValue = if (iconReady || reduceMotion) 1f else 0f,
        animationSpec = ExpressiveMotion.SpringBouncy,
        label = "iconScale",
    )
    LaunchedEffect(Unit) { iconReady = true }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(celebrationBackgroundBrush())
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PhoenixScreenDefaults.HorizontalPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        PhoenixFlatCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(Spacing.large)) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Success mark with SpringBouncy scale entrance
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .scale(iconScale)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = stringResource(Res.string.cd_success),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Text(
                    text = stringResource(Res.string.assessment_1rm_updated),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = step.exerciseName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                // The new value stays the largest thing on the screen
                Text(
                    text = formatAssessmentWeight(step.finalOneRepMaxKg, weightUnit),
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                )
            }
        }
        PhoenixButton(
            label = stringResource(Res.string.assessment_done),
            onClick = onDone,
            modifier = Modifier.fillMaxWidth(),
            style = PhoenixButtonStyle.Primary,
            height = 60.dp,
        )
    }
}

private fun formatDisplayNumber(kg: Float, weightUnit: WeightUnit): String {
    val display = if (weightUnit == WeightUnit.LB) UnitConverter.kgToLb(kg) else kg
    return KmpUtils.formatFloat(display, 1)
}

@Composable
private fun formatAssessmentWeight(kg: Float, weightUnit: WeightUnit): String {
    val suffix = stringResource(if (weightUnit == WeightUnit.LB) Res.string.label_lbs else Res.string.label_kg)
    return "${formatDisplayNumber(kg, weightUnit)} $suffix"
}

private fun parseDisplayWeightToKg(displayWeight: Float, weightUnit: WeightUnit): Float =
    if (weightUnit == WeightUnit.LB) UnitConverter.lbToKg(displayWeight) else displayWeight
