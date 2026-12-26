package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.repository.ExerciseImageEntity
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.PersonalRecordRepository
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.domain.usecase.ResolveRoutineScalingBaselineUseCase
import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.PersonalRecord
import com.devil.phoenixproject.domain.model.RackItem
import com.devil.phoenixproject.domain.model.RepCountTiming
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.ScalingBasis
import com.devil.phoenixproject.domain.model.WarmupSet
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutMode
import com.devil.phoenixproject.domain.model.WorkoutPhase
import com.devil.phoenixproject.domain.model.echoLevelLabel
import com.devil.phoenixproject.domain.usecase.RoutineScalingBaselineSource

import com.devil.phoenixproject.presentation.components.CompactNumberPicker
import com.devil.phoenixproject.presentation.components.ExercisePickerLayout
import com.devil.phoenixproject.presentation.components.rememberExercisePickerMetrics
import com.devil.phoenixproject.presentation.components.EquipmentRackSelectionCard
import com.devil.phoenixproject.presentation.components.ExerciseDemoImage
import com.devil.phoenixproject.presentation.components.ExpressiveSlider
import com.devil.phoenixproject.presentation.components.PhoenixActionShape
import com.devil.phoenixproject.presentation.components.PhoenixButton
import com.devil.phoenixproject.presentation.components.PhoenixButtonStyle
import com.devil.phoenixproject.presentation.components.PhoenixFilterPill
import com.devil.phoenixproject.presentation.components.PhoenixGroupCard
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixSectionTitle
import com.devil.phoenixproject.presentation.components.PhoenixSegmentedControl
import com.devil.phoenixproject.presentation.components.PowerLossSetTargetSection
import com.devil.phoenixproject.presentation.powerloss.PowerLossUiCopy
import com.devil.phoenixproject.presentation.powerloss.resolve
import com.devil.phoenixproject.presentation.components.PhoenixSheetHeader
import com.devil.phoenixproject.presentation.components.ProgressionSlider
import com.devil.phoenixproject.presentation.components.ResponsiveSegmentedSelector
import com.devil.phoenixproject.presentation.components.phoenixTextFieldColors
import com.devil.phoenixproject.presentation.util.LocalWeightTextScale
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.WindowWidthSizeClass
import com.devil.phoenixproject.presentation.util.effectiveWeightTextScale
import com.devil.phoenixproject.presentation.util.exercisePickerFieldFit
import com.devil.phoenixproject.presentation.util.exercisePickerNeedsFullWidth
import com.devil.phoenixproject.presentation.util.exercisePickersNeedStack
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.presentation.util.scaledForWeightValue
import com.devil.phoenixproject.presentation.util.shouldStackExerciseSetPickers
import com.devil.phoenixproject.presentation.viewmodel.ExerciseConfigViewModel
import com.devil.phoenixproject.presentation.viewmodel.ExerciseType
import com.devil.phoenixproject.presentation.viewmodel.ScalingBaselineLoadStatus
import com.devil.phoenixproject.presentation.viewmodel.ScalingBaselineUnavailableCause
import com.devil.phoenixproject.presentation.viewmodel.SetConfiguration
import com.devil.phoenixproject.presentation.viewmodel.SetMode
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.util.CommandLimits
import com.devil.phoenixproject.util.Constants
import com.devil.phoenixproject.util.UnitConverter
import com.devil.phoenixproject.util.parseLocalizedDecimal
import com.devil.phoenixproject.util.rethrowIfCancellation
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

private val SHEET_PADDING = 10.dp
private val SET_CARD_PADDING = 14.dp
private val SECTION_GAP = 14.dp
private val SWITCH_CARD_PADDING = PaddingValues(horizontal = 14.dp, vertical = 8.dp)

/**
 * Exercise configuration bottom sheet for SingleExerciseScreen
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseEditBottomSheet(
    exercise: RoutineExercise,
    weightUnit: WeightUnit,
    enableVideoPlayback: Boolean,
    kgToDisplay: (Float, WeightUnit) -> Float,
    displayToKg: (Float, WeightUnit) -> Float,
    exerciseRepository: ExerciseRepository,
    personalRecordRepository: PersonalRecordRepository,
    formatWeight: (Float, WeightUnit) -> String,
    rackItems: List<RackItem> = emptyList(),
    onSave: (RoutineExercise) -> Unit,
    onDismiss: () -> Unit,
    buttonText: String = "Save",
    weightStepOverride: Float = 0f, // Issue #266/#410: 0 = use default for unit
    // KD-9: per-cable ceiling for the weight slider. This editor is used offline, so the
    // caller supplies the LAST connected trainer's ceiling (widest hardware when unknown).
    planningMaxWeightPerCableKg: Float = Constants.MAX_WEIGHT_PER_CABLE_KG,
    primaryActionEnabled: Boolean = true,
    scopeLabel: String? = null,
    primaryActionSupportingContent: (@Composable () -> Unit)? = null,
) {
    // Use the same DI-configured resolver as workout-start weight resolution.
    val scalingBaselineResolver: ResolveRoutineScalingBaselineUseCase = koinInject()
    val viewModel = remember(personalRecordRepository, scalingBaselineResolver) {
        ExerciseConfigViewModel(
            personalRecordRepository = personalRecordRepository,
            scalingBaselineResolver = scalingBaselineResolver,
        )
    }
    DisposableEffect(viewModel) {
        onDispose {
            viewModel.clear()
        }
    }
    val userProfileRepository: UserProfileRepository = koinInject()
    val activeProfile by userProfileRepository.activeProfile.collectAsState()
    val activeProfileId = activeProfile?.id ?: "default"

    var images by remember { mutableStateOf<List<ExerciseImageEntity>>(emptyList()) }
    LaunchedEffect(exercise.exercise.id) {
        exercise.exercise.id?.let { exerciseId ->
            try {
                images = exerciseRepository.getImages(exerciseId)
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                // Handle error - images will remain empty
            }
        }
    }

    // Initialize the ViewModel - PR loading is now handled internally by the ViewModel
    LaunchedEffect(exercise, weightUnit, activeProfileId) {
        viewModel.initialize(exercise, weightUnit, kgToDisplay, displayToKg, profileId = activeProfileId)
    }

    // Collect state from the ViewModel
    val exerciseType by viewModel.exerciseType.collectAsState()
    val setMode by viewModel.setMode.collectAsState()
    val sets by viewModel.sets.collectAsState()
    val rowPercentages by viewModel.rowPercentages.collectAsState()
    val selectedMode by viewModel.selectedMode.collectAsState()
    val weightChange by viewModel.weightChange.collectAsState()
    val rest by viewModel.rest.collectAsState()
    val perSetRestTime by viewModel.perSetRestTime.collectAsState()
    val eccentricLoad by viewModel.eccentricLoad.collectAsState()
    val echoLevel by viewModel.echoLevel.collectAsState()
    val stallDetectionEnabled by viewModel.stallDetectionEnabled.collectAsState()
    val repCountTiming by viewModel.repCountTiming.collectAsState()
    val stopAtTop by viewModel.stopAtTop.collectAsState()
    val dropSetEnabled by viewModel.dropSetEnabled.collectAsState()
    val dropSetMinWeightKg by viewModel.dropSetMinWeightKg.collectAsState()
    val isDropSetMinWeightValid by viewModel.isDropSetMinWeightValid.collectAsState()
    val manualWeightsValid by viewModel.manualWeightsValid.collectAsState()
    val hasPendingPercentWeightEdits by viewModel.hasPendingPercentWeightEdits.collectAsState()
    val defaultRackItemIds by viewModel.defaultRackItemIds.collectAsState()
    val rackBehaviorOverrides by viewModel.rackBehaviorOverrides.collectAsState()

    // Warm-up sets state (Issue #30)
    val warmupSets by viewModel.warmupSets.collectAsState()

    // PR weight from ViewModel - automatically updates when mode changes
    val currentExercisePR by viewModel.currentExercisePR.collectAsState()

    // PR percentage scaling state (Issue #57)
    val usePercentOfPR by viewModel.usePercentOfPR.collectAsState()
    val weightPercentOfPR by viewModel.weightPercentOfPR.collectAsState()
    // Issue #517: per-exercise scaling basis selector
    val scalingBasis by viewModel.scalingBasis.collectAsState()
    val prTypeForScaling by viewModel.prTypeForScaling.collectAsState()

    // Additional baselines for the 3-way scaling basis (Issue #517 gating + preview fix)
    val currentMaxVolumePR by viewModel.currentMaxVolumePR.collectAsState()
    val routineScalingBaseline by viewModel.routineScalingBaseline.collectAsState()
    val baselineLoadStatus by viewModel.baselineLoadStatus.collectAsState()
    val baselineResolutionReason by viewModel.baselineResolutionReason.collectAsState()
    val baselineUnavailableCause by viewModel.baselineUnavailableCause.collectAsState()
    val estimatedOneRepMaxBaselineAvailable by viewModel.estimatedOneRepMaxBaselineAvailable.collectAsState()

    // The shared resolver is authoritative for ESTIMATED_1RM so a rejected velocity value
    // cannot reappear through an editor-only fallback.
    val effectiveScalingBasis = scalingBasis ?: ScalingBasis.fromPrType(prTypeForScaling)
    val maxWeightBaselineKg = currentExercisePR?.weightPerCableKg?.takeIf { it > 0 }
    val maxVolumeBaselineKg = currentMaxVolumePR?.weightPerCableKg?.takeIf { it > 0 }
    val sharedBaseline = routineScalingBaseline
        ?.takeIf { it.basis == effectiveScalingBasis }
        ?.takeIf { it.weightPerCableKg.isFinite() && it.weightPerCableKg > 0f }
    val sharedBaselineKg = sharedBaseline?.weightPerCableKg
    val baselineWeightKg: Float? = sharedBaselineKg ?: when (effectiveScalingBasis) {
        ScalingBasis.MAX_WEIGHT_PR -> maxWeightBaselineKg
        ScalingBasis.MAX_VOLUME_PR -> maxVolumeBaselineKg
        ScalingBasis.ESTIMATED_1RM -> null
    }
    // Issue #1510: the lookup ran and found nothing, as opposed to failing. Explain why a
    // displayed PR is not a 1RM source and what does create one.
    val estimatedOneRepMaxSourceMissing = effectiveScalingBasis == ScalingBasis.ESTIMATED_1RM &&
        baselineLoadStatus == ScalingBaselineLoadStatus.UNAVAILABLE &&
        baselineUnavailableCause == ScalingBaselineUnavailableCause.NO_SOURCE
    val baselineSourceMessage = when {
        effectiveScalingBasis == ScalingBasis.ESTIMATED_1RM && sharedBaseline != null -> {
            val ageNote = if (
                sharedBaseline.source == RoutineScalingBaselineSource.VELOCITY_ESTIMATE ||
                sharedBaseline.source == RoutineScalingBaselineSource.REP_DERIVED_ESTIMATE
            ) {
                sharedBaseline.sourceAgeDays?.let { stringResource(Res.string.exercise_edit_days_old, it) }.orEmpty()
            } else {
                ""
            }
            stringResource(
                Res.string.exercise_edit_using_baseline_source,
                sharedBaseline.source.displayLabel,
                ageNote,
                sharedBaseline.resolutionReason.orEmpty(),
            )
        }

        effectiveScalingBasis == ScalingBasis.ESTIMATED_1RM && baselineLoadStatus == ScalingBaselineLoadStatus.LOADING ->
            stringResource(Res.string.exercise_edit_checking_1rm)

        estimatedOneRepMaxSourceMissing ->
            stringResource(Res.string.exercise_edit_no_valid_1rm, stringResource(Res.string.exercise_edit_est_1rm_no_source))

        effectiveScalingBasis == ScalingBasis.ESTIMATED_1RM && baselineLoadStatus == ScalingBaselineLoadStatus.UNAVAILABLE ->
            stringResource(Res.string.exercise_edit_no_valid_1rm, baselineResolutionReason.orEmpty())

        sharedBaseline?.source == RoutineScalingBaselineSource.CROSS_MODE_PR ->
            sharedBaseline.sourceMode?.let { sourceMode ->
                val basisLabel = stringResource(
                    when (effectiveScalingBasis) {
                        ScalingBasis.MAX_WEIGHT_PR -> Res.string.exercise_edit_basis_max_weight
                        ScalingBasis.MAX_VOLUME_PR -> Res.string.exercise_edit_basis_max_volume
                        ScalingBasis.ESTIMATED_1RM -> Res.string.exercise_edit_basis_est_1rm
                    },
                )
                stringResource(
                    Res.string.exercise_edit_cross_mode_pr,
                    selectedMode.displayName,
                    basisLabel,
                    sourceMode.toString(),
                )
            }

        else -> null
    }
    // True if a baseline exists for AT LEAST ONE basis. Used to gate the % toggle and
    // warning so the user can enable scaling and switch to a basis that has data, rather
    // than being locked out when only the currently-selected basis lacks a baseline (#517).
    // The ViewModel computes this from the current-basis baseline, either PR, and an
    // ESTIMATED_1RM resolution probe, so a user whose only 1RM source is a velocity or
    // rep-derived estimate can still reach the Est. 1RM basis.
    val hasAnyBaseline = maxWeightBaselineKg != null ||
        maxVolumeBaselineKg != null ||
        sharedBaselineKg != null ||
        estimatedOneRepMaxBaselineAvailable

    val weightSuffix = stringResource(if (weightUnit == WeightUnit.LB) Res.string.label_lbs else Res.string.label_kg)
    val maxWeight = kgToDisplay(planningMaxWeightPerCableKg, weightUnit)
    // Issue #266/#410: Use configured increment if provided, otherwise default for unit
    val weightStep = if (weightStepOverride > 0f) {
        kgToDisplay(weightStepOverride, weightUnit)
    } else {
        if (weightUnit == WeightUnit.LB) 0.5f else 0.25f
    }
    // KD-9 / F-020: the per-rep progression slider now offers only what may actually be
    // commanded. Values are whole display units, so LB rounds DOWN (6 lb = 2.72 kg) rather
    // than offering a step the command-resolution clamp would immediately cap.
    val maxWeightChange = kgToDisplay(CommandLimits.MAX_PROGRESSION_KG, weightUnit).toInt()
    val showCableOnlyExerciseControls = shouldShowCableOnlyExerciseControls(exerciseType)
    val isTutMode = showCableOnlyExerciseControls &&
        (selectedMode is WorkoutMode.TUT || selectedMode is WorkoutMode.TUTBeast)
    val isEchoMode = showCableOnlyExerciseControls && selectedMode is WorkoutMode.Echo

    LaunchedEffect(rackItems, defaultRackItemIds) {
        val enabledRackIds = rackItems.filter { it.enabled }.map { it.id }.toSet()
        val filtered = defaultRackItemIds.filter { it in enabledRackIds }
        if (filtered != defaultRackItemIds) {
            viewModel.onDefaultRackItemIdsChange(filtered)
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    val dismissSheet: () -> Unit = {
        scope.launch {
            sheetState.hide()
            viewModel.onDismiss()
            onDismiss()
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            viewModel.onDismiss()
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .navigationBarsPadding()
                .padding(vertical = Spacing.extraSmall),
        ) {
            Column(Modifier.padding(horizontal = SHEET_PADDING)) {
                PhoenixSheetHeader(
                    title = stringResource(Res.string.exercise_edit_title),
                    subtitle = exercise.exercise.displayName,
                    onClose = dismissSheet,
                )
                if (scopeLabel != null) {
                    Text(scopeLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }

            Spacer(modifier = Modifier.height(Spacing.small))

            val beforeSets: @Composable ColumnScope.() -> Unit = {
                if (enableVideoPlayback && images.isNotEmpty()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        ExerciseDemoImage(
                            imageUrls = images.map { it.url },
                            modifier = Modifier.fillMaxSize(),
                            contentDescription = exercise.exercise.displayName,
                        )
                    }
                }

                // Personal Record Display
                currentExercisePR?.let { pr ->
                    PersonalRecordRow(
                        title = stringResource(Res.string.exercise_edit_pr_title, pr.phase.displayLabel()),
                        summary = stringResource(
                            Res.string.exercise_edit_pr_summary,
                            formatWeight(pr.weightPerCableKg, weightUnit),
                            pr.reps,
                        ),
                    )
                }

                // Mode Selector — leads the sheet because it gates which controls appear
                // (TUT Beast toggle, Echo/Eccentric selectors, Weight Change Per Rep visibility).
                if (showCableOnlyExerciseControls) {
                    ConfigSection(stringResource(Res.string.exercise_edit_workout_mode)) {
                        ModeSelector(
                            selectedMode = selectedMode,
                            onModeChange = viewModel::onSelectedModeChange,
                        )

                        // TUT Beast toggle
                        if (isTutMode) {
                            PhoenixGroupCard(contentPadding = SWITCH_CARD_PADDING) {
                                ConfigSwitchRow(
                                    title = stringResource(Res.string.exercise_edit_beast_mode),
                                    checked = selectedMode is WorkoutMode.TUTBeast,
                                    onCheckedChange = { isBeast ->
                                        viewModel.onSelectedModeChange(if (isBeast) WorkoutMode.TUTBeast else WorkoutMode.TUT)
                                    },
                                )
                            }
                        }

                        // Echo Mode options
                        if (isEchoMode) {
                            PhoenixGroupCard(verticalArrangement = Arrangement.spacedBy(SECTION_GAP)) {
                                EccentricLoadSelector(
                                    eccentricLoad = eccentricLoad,
                                    onLoadChange = viewModel::onEccentricLoadChange,
                                )
                                EchoLevelSelector(
                                    level = echoLevel,
                                    onLevelChange = viewModel::onEchoLevelChange,
                                )
                            }
                        }
                    }
                }

                // Weight Configuration Section (PR Percentage Scaling - Issue #57)
                // Only show for standard exercises (not bodyweight)
                if (showCableOnlyExerciseControls) {
                    WeightConfigurationCard(
                        usePercentOfPR = usePercentOfPR,
                        weightPercentOfPR = weightPercentOfPR,
                        currentExercisePR = currentExercisePR,
                        effectiveScalingBasis = effectiveScalingBasis,
                        baselineWeightKg = baselineWeightKg,
                        hasAnyBaseline = hasAnyBaseline,
                        baselineSourceMessage = baselineSourceMessage,
                        baselineSource = sharedBaseline?.source,
                        missingBaselineGuidance = if (estimatedOneRepMaxSourceMissing) {
                            listOfNotNull(
                                currentExercisePR?.let { stringResource(Res.string.exercise_edit_est_1rm_pr_not_source) },
                                stringResource(Res.string.exercise_edit_est_1rm_requirements),
                            ).joinToString(separator = " ")
                        } else {
                            null
                        },
                        weightUnit = weightUnit,
                        formatWeight = formatWeight,
                        onUsePercentOfPRChange = viewModel::onUsePercentOfPRChange,
                        onWeightPercentOfPRChange = viewModel::onWeightPercentOfPRChange,
                        onScalingBasisChange = viewModel::onScalingBasisChange,
                    )
                }

            }
            val setRows: @Composable () -> Unit = {
                // Sets Configuration — the set mode leads the section because it gates the
                // per-set controls below it (routines-1).
                SetsConfiguration(
                    sets = sets,
                    rowPercentages = rowPercentages,
                    defaultPercent = if (usePercentOfPR) weightPercentOfPR else null,
                    setMode = setMode,
                    exerciseType = exerciseType,
                    weightSuffix = weightSuffix,
                    maxWeight = maxWeight,
                    weightStep = weightStep,
                    // Echo normally hides weights; show the picker when a manual selection
                    // is required so the user can resolve ambiguous persisted values.
                    isEchoMode = isEchoMode && manualWeightsValid,
                    perSetRestTime = perSetRestTime,
                    onSetModeChange = if (showCableOnlyExerciseControls) viewModel::onSetModeChange else null,
                    onRepsChange = viewModel::updateReps,
                    onWeightChange = viewModel::updateWeight,
                    onDurationChange = viewModel::updateDuration,
                    onRestChange = viewModel::updateRestTime,
                    onAddSet = viewModel::addSet,
                    onDeleteSet = viewModel::deleteSet,
                    onRepeatCountChange = viewModel::onRepeatCountChange, // Issue #667
                )

            }
            val afterSets: @Composable ColumnScope.() -> Unit = {
                // Issue #1392: the set target (Rep target | Power-loss target) sits beside the rep
                // settings. Edits run through the pure draft state machine and commit
                // atomically on Save; the active set never edits its target.
                if (showCableOnlyExerciseControls) {
                    val powerDraft by viewModel.powerLossDraft.collectAsState()
                    ConfigSection(PowerLossUiCopy.SECTION_HEADING.resolve()) {
                        PhoenixGroupCard {
                            PowerLossSetTargetSection(
                                draft = powerDraft,
                                onDraftChange = viewModel::onPowerLossDraftChange,
                                showTitle = false,
                            )
                        }
                    }
                }

                ConfigSection(stringResource(Res.string.exercise_edit_section_rest)) {
                    PhoenixGroupCard {
                        // Per Set Rest Time toggle — immediately follows SetsConfiguration so rest
                        // config lives in the same primary zone as the sets it applies to.
                        ConfigSwitchRow(
                            title = stringResource(Res.string.exercise_edit_per_set_rest),
                            checked = perSetRestTime,
                            onCheckedChange = viewModel::onPerSetRestTimeChange,
                        )

                        // Single rest time picker — kept adjacent to the Per Set Rest Time toggle
                        // (only visible when per-set rest is off).
                        if (!perSetRestTime) {
                            Column {
                                Text(
                                    stringResource(Res.string.exercise_edit_rest_time_seconds, rest),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                ExpressiveSlider(
                                    value = rest.toFloat(),
                                    onValueChange = { viewModel.onRestChange(it.toInt()) },
                                    valueRange = 0f..300f,
                                    steps = 59,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }

                        // Weight Change Per Rep
                        if (showCableOnlyExerciseControls && !isEchoMode) {
                            Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
                                Text(
                                    stringResource(Res.string.exercise_edit_weight_change_per_rep),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                ProgressionSlider(
                                    value = weightChange.toFloat(),
                                    onValueChange = { viewModel.onWeightChange(it.roundToInt()) },
                                    valueRange = -maxWeightChange.toFloat()..maxWeightChange.toFloat(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                PhoenixMutedText(stringResource(Res.string.exercise_edit_weight_change_hint))
                            }
                        }
                    }
                }

                // Every option below is cable-only (Stop at Top additionally needs a rep set).
                if (showCableOnlyExerciseControls) {
                    ConfigSection(stringResource(Res.string.exercise_edit_section_options)) {
                        PhoenixGroupCard(contentPadding = SWITCH_CARD_PADDING) {
                            // Stall Detection toggle
                            ConfigSwitchRow(
                                title = stringResource(Res.string.exercise_edit_stall_detection_title),
                                detail = stringResource(Res.string.exercise_edit_stall_detection_desc),
                                checked = stallDetectionEnabled,
                                onCheckedChange = viewModel::onStallDetectionEnabledChange,
                            )

                            // Rep Count Timing toggle
                            ConfigSwitchRow(
                                title = stringResource(Res.string.rep_count_timing),
                                detail = stringResource(
                                    if (repCountTiming == RepCountTiming.TOP) {
                                        Res.string.rep_count_timing_top
                                    } else {
                                        Res.string.rep_count_timing_bottom
                                    },
                                ),
                                checked = repCountTiming == RepCountTiming.TOP,
                                onCheckedChange = { isTop ->
                                    viewModel.onRepCountTimingChange(
                                        if (isTop) RepCountTiming.TOP else RepCountTiming.BOTTOM,
                                    )
                                },
                            )

                            // Stop at Top toggle - hidden for bodyweight and fully AMRAP exercises
                            if (shouldShowStopAtTopToggle(exerciseType, sets)) {
                                ConfigSwitchRow(
                                    title = stringResource(Res.string.exercise_edit_stop_at_top_title),
                                    detail = stringResource(
                                        if (stopAtTop) {
                                            Res.string.exercise_edit_stop_at_top_desc
                                        } else {
                                            Res.string.exercise_edit_stop_at_bottom_desc
                                        },
                                    ),
                                    checked = stopAtTop,
                                    onCheckedChange = viewModel::onStopAtTopChange,
                                )
                            }
                        }
                    }

                    if (selectedMode is WorkoutMode.OldSchool) {
                        DropSetRoutineConfigurationCard(
                            dropSetEnabled = dropSetEnabled,
                            dropSetMinWeightKg = dropSetMinWeightKg,
                            isDropSetMinWeightValid = isDropSetMinWeightValid,
                            weightUnit = weightUnit,
                            weightSuffix = weightSuffix,
                            kgToDisplay = kgToDisplay,
                            displayToKg = displayToKg,
                            onDropSetEnabledChange = viewModel::onDropSetEnabledChange,
                            onDropSetMinWeightKgChange = viewModel::onDropSetMinWeightKgChange,
                        )
                    }
                }

                // Warm-up Sets Configuration (Issue #30)
                // Only show for standard exercises (not bodyweight)
                if (showCableOnlyExerciseControls) {
                    WarmupSetsConfiguration(
                        warmupSets = warmupSets,
                        workingWeight = sets.firstOrNull()?.weightPerCable ?: 0f,
                        weightSuffix = weightSuffix,
                        onAddWarmupSet = viewModel::addWarmupSet,
                        onRemoveWarmupSet = viewModel::removeWarmupSet,
                        onUpdateReps = viewModel::updateWarmupSetReps,
                        onUpdatePercent = viewModel::updateWarmupSetPercent,
                        onApplyPreset = viewModel::applyClassicWarmupPreset,
                        onClearAll = viewModel::clearWarmupSets,
                    )
                }

                EquipmentRackSelectionCard(
                    rackItems = rackItems,
                    activeRackItemIds = defaultRackItemIds,
                    behaviorOverrides = rackBehaviorOverrides,
                    weightUnit = weightUnit,
                    formatWeight = formatWeight,
                    onSelectionChange = viewModel::onDefaultRackItemIdsChange,
                    onBehaviorOverrideChange = viewModel::onRackBehaviorOverridesChange,
                )
            }

            // The scroll viewport itself owns the safe width, including hit testing at its edges.
            val sectionSpacing = Arrangement.spacedBy(SECTION_GAP)
            val insetSections = Modifier.fillMaxWidth().padding(horizontal = SHEET_PADDING)
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = sectionSpacing,
            ) {
                if ((enableVideoPlayback && images.isNotEmpty()) || currentExercisePR != null || showCableOnlyExerciseControls) {
                    Column(insetSections, verticalArrangement = sectionSpacing, content = beforeSets)
                }
                setRows()
                Column(insetSections, verticalArrangement = sectionSpacing, content = afterSets)
            }

            Spacer(modifier = Modifier.height(Spacing.small))

            Column(Modifier.fillMaxWidth().padding(horizontal = SHEET_PADDING)) {
                primaryActionSupportingContent?.invoke()
                if (!manualWeightsValid) {
                    Text("Select a weight for each set before saving.", color = MaterialTheme.colorScheme.error)
                }
                if (hasPendingPercentWeightEdits) {
                    Text(stringResource(Res.string.exercise_edit_pending_percent_weight), color = MaterialTheme.colorScheme.error)
                }
                ExerciseEditBottomActions(
                    buttonText = buttonText,
                    enabled = sets.isNotEmpty() && primaryActionEnabled && isDropSetMinWeightValid && manualWeightsValid && !hasPendingPercentWeightEdits,
                    onCancel = dismissSheet,
                    onSave = { viewModel.onSave(onSave) },
                )
            }
        }
    }
}

/**
 * Issue #1358 visual QA F2: Configure Exercise's bottom Cancel / primary-action
 * pair. The buttons keep a 56.dp floor but grow with their label (heightIn),
 * so an accessibility-sized two-line "Start Workout" label is fully visible
 * instead of being clipped by a fixed-height button.
 */
@Composable
internal fun ExerciseEditBottomActions(
    buttonText: String,
    enabled: Boolean,
    onCancel: () -> Unit,
    onSave: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.small),
    ) {
        Button(
            onClick = onCancel,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 56.dp),
            shape = PhoenixActionShape,
            // The grey block sits close to the sheet in the light theme.
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
        ) {
            Text(
                stringResource(Res.string.action_cancel),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
        Button(
            onClick = onSave,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 56.dp),
            enabled = enabled,
            shape = PhoenixActionShape,
        ) {
            Text(
                if (buttonText == "Save") stringResource(Res.string.action_save) else buttonText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
    }
}

internal fun shouldShowCableOnlyExerciseControls(exerciseType: ExerciseType): Boolean = exerciseType == ExerciseType.STANDARD

internal fun shouldShowStopAtTopToggle(exerciseType: ExerciseType, sets: List<SetConfiguration>): Boolean = shouldShowCableOnlyExerciseControls(exerciseType) && sets.any { it.reps != null }

/** A titled block of the configuration sheet. */
@Composable
private fun ConfigSection(title: String, titleModifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        PhoenixSectionTitle(title, titleModifier)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
            content = content,
        )
    }
}

/** A setting with its explanation and a switch. */
@Composable
private fun ConfigSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    detail: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            detail?.let { PhoenixMutedText(it) }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

/** The record the weight scaling refers to. Wraps instead of truncating. */
@Composable
private fun PersonalRecordRow(title: String, summary: String) {
    PhoenixRowSurface {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.Star,
                contentDescription = stringResource(Res.string.cd_personal_record),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium.scaledForWeightValue(LocalWeightTextScale.current),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SetModeToggle(
    setMode: SetMode,
    onModeChange: (SetMode) -> Unit,
) {
    val label: @Composable (Modifier) -> Unit = { modifier ->
        Text(
            stringResource(Res.string.exercise_edit_set_mode),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            modifier = modifier,
        )
    }
    val control: @Composable (Modifier) -> Unit = { modifier ->
        PhoenixSegmentedControl(
            options = listOf(SetMode.REPS, SetMode.DURATION),
            selected = setMode,
            onSelect = onModeChange,
            label = { stringResource(if (it == SetMode.REPS) Res.string.label_reps else Res.string.label_duration) },
            modifier = modifier,
        )
    }
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 360.dp || fontScale > 1.15f
        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
                label(Modifier)
                control(Modifier.fillMaxWidth())
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                label(Modifier.weight(1f))
                control(Modifier.width(220.dp))
            }
        }
    }
}

@Composable
private fun SetsConfiguration(
    sets: List<SetConfiguration>,
    rowPercentages: Map<String, Int?>,
    defaultPercent: Int?,
    setMode: SetMode,
    exerciseType: ExerciseType,
    weightSuffix: String,
    maxWeight: Float,
    weightStep: Float = 0.5f,
    isEchoMode: Boolean = false,
    perSetRestTime: Boolean = false,
    onSetModeChange: ((SetMode) -> Unit)? = null,
    onRepsChange: (String, Int?) -> Unit,
    onWeightChange: (String, Float) -> Unit,
    onDurationChange: (String, Int) -> Unit,
    onRestChange: (String, Int) -> Unit,
    onAddSet: () -> Unit,
    onDeleteSet: (Int) -> Unit,
    onRepeatCountChange: (String, Int) -> Unit = { _, _ -> }, // Issue #667
) {
    val inset = Modifier.padding(horizontal = SHEET_PADDING)
    ConfigSection(
        stringResource(
            Res.string.exercise_edit_sets_and_target,
            stringResource(if (setMode == SetMode.REPS) Res.string.label_reps else Res.string.label_duration),
        ),
        titleModifier = inset,
    ) {
        onSetModeChange?.let { Box(inset) { SetModeToggle(setMode = setMode, onModeChange = it) } }

        sets.forEachIndexed { index, setConfig ->
            key(setConfig.id) {
                SetRow(
                    setConfig = setConfig,
                    sheetInset = SHEET_PADDING,
                    differsFromDefault = differsFromExerciseDefault(rowPercentages[setConfig.id], defaultPercent),
                    setMode = setMode,
                    exerciseType = exerciseType,
                    weightSuffix = weightSuffix,
                    maxWeight = maxWeight,
                    weightStep = weightStep,
                    isEchoMode = isEchoMode,
                    canDelete = sets.size > 1,
                    onRepsChange = { newReps -> onRepsChange(setConfig.id, newReps) },
                    onWeightChange = { newWeight -> onWeightChange(setConfig.id, newWeight) },
                    onDurationChange = { newDuration -> onDurationChange(setConfig.id, newDuration) },
                    onRestChange = { newRest -> onRestChange(setConfig.id, newRest) },
                    onDelete = { onDeleteSet(index) },
                    perSetRestTime = perSetRestTime,
                    repeatCount = setConfig.repeatCount, // Issue #667
                    onRepeatCountChange = { newCount -> onRepeatCountChange(setConfig.id, newCount) }, // Issue #667
                )
            }
        }

        // Issue #667: Total expanded sets preview
        if (sets.any { it.repeatCount > 1 }) {
            val total = sets.sumOf { it.repeatCount.coerceIn(1, 20) }
            PhoenixMutedText(stringResource(Res.string.exercise_edit_total_sets_expanded, total), modifier = inset)
        }

        PhoenixButton(
            label = stringResource(Res.string.exercise_edit_add_set),
            onClick = onAddSet,
            modifier = inset.fillMaxWidth(),
            icon = Icons.Default.Add,
        )
    }
}

@Composable
internal fun SetRow(
    setConfig: SetConfiguration,
    differsFromDefault: Boolean = false,
    setMode: SetMode,
    exerciseType: ExerciseType,
    weightSuffix: String,
    maxWeight: Float,
    weightStep: Float = 0.5f,
    isEchoMode: Boolean = false,
    canDelete: Boolean,
    onRepsChange: (Int?) -> Unit,
    onWeightChange: (Float) -> Unit,
    onDurationChange: (Int) -> Unit,
    onRestChange: (Int) -> Unit,
    onDelete: () -> Unit,
    perSetRestTime: Boolean = false,
    repeatCount: Int = 1, // Issue #667
    onRepeatCountChange: (Int) -> Unit = {}, // Issue #667
    sheetInset: Dp = 0.dp,
) {
    val weightTextScale = LocalWeightTextScale.current
    val density = LocalDensity.current
    val fontScale = density.fontScale
    val isCompactWidth = LocalWindowSizeClass.current.widthSizeClass == WindowWidthSizeClass.Compact
    val forcedStack = shouldStackExerciseSetPickers(weightTextScale, fontScale, isCompactWidth)
    val targetSuffix = stringResource(if (setMode == SetMode.REPS) Res.string.label_reps_suffix else Res.string.label_sec_suffix)
    val targetRange = if (setMode == SetMode.REPS) 1f..50f else
        RoutineExercise.MIN_TIMED_DURATION_SECONDS.toFloat()..RoutineExercise.MAX_TIMED_DURATION_SECONDS.toFloat()
    val measuredPickerEnabled = exerciseType == ExerciseType.STANDARD && !isEchoMode
    val targetActive = measuredPickerEnabled && (setMode != SetMode.REPS || setConfig.reps != null)
    // Echo and bodyweight sets never read these grids (every use is guarded by measuredPickerEnabled),
    // so they are not measured. Issue #1529 spec 4.5.
    val targetMetrics = if (measuredPickerEnabled) rememberExercisePickerMetrics(targetRange, 1f, targetSuffix) else null
    val weightMetrics = if (measuredPickerEnabled) rememberExercisePickerMetrics(1f..maxWeight, weightStep, weightSuffix) else null
    val repeatMetrics = rememberExercisePickerMetrics(1f..20f, 1f, "x")
    val repeatName = stringResource(Res.string.exercise_edit_repeat)
    val repeatPrefix = stringResource(Res.string.exercise_edit_repeat_colon)
    val repeatPrefixWidth = androidx.compose.ui.text.rememberTextMeasurer().measure(
        repeatPrefix, MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium), maxLines = 1,
    ).size.width
    val setName = stringResource(Res.string.set_ready_set_numbered, setConfig.setNumber)
    val targetName = stringResource(if (setMode == SetMode.REPS) Res.string.label_reps else Res.string.label_duration)
    val weightName = stringResource(Res.string.exercise_edit_weight_per_cable)

    AdaptiveSetCard(sheetInset, needsFullWidth = { innerWidth ->
        measuredPickerEnabled && (
            (targetActive && targetMetrics != null && exercisePickerNeedsFullWidth(innerWidth, targetMetrics)) ||
                (weightMetrics != null && exercisePickerNeedsFullWidth(innerWidth, weightMetrics))
            )
    }) {
        // Constraints here are the actual card content bounds, after its padding.
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val contentWidth = constraints.maxWidth
            val gap = with(density) { Spacing.small.roundToPx() }.coerceAtMost(contentWidth)
            val available = (contentWidth - gap).coerceAtLeast(0)
            val targetWidth = available / 2
            val weightWidth = available - targetWidth
            val stackPickers = if (!measuredPickerEnabled || !constraints.hasBoundedWidth) {
                forcedStack
            } else if (targetActive && targetMetrics != null && weightMetrics != null) {
                exercisePickersNeedStack(forcedStack, targetWidth, weightWidth, targetMetrics, weightMetrics)
            } else {
                forcedStack || (targetActive && (targetMetrics == null || targetWidth < targetMetrics.inlineWidth)) ||
                    weightMetrics == null || weightWidth < weightMetrics.inlineWidth
            }
            val showPickerLabels = stackPickers || setConfig.setNumber == 1
            val targetFit = if (targetActive && constraints.hasBoundedWidth) targetMetrics?.let {
                exercisePickerFieldFit(if (stackPickers) contentWidth else targetWidth, it)
            } else null
            val weightFit = if (measuredPickerEnabled && constraints.hasBoundedWidth) weightMetrics?.let {
                exercisePickerFieldFit(if (stackPickers) contentWidth else weightWidth, it)
            } else null
            val targetLayout = targetFit?.let { ExercisePickerLayout(it.detachActions, it.splitUnit, "$setName, $targetName") }
            val weightLayout = weightFit?.let { ExercisePickerLayout(it.detachActions, it.splitUnit, "$setName, $weightName") }
            val repeatStack = forcedStack ||
                (repeatMetrics != null && contentWidth < repeatPrefixWidth + gap + repeatMetrics.inlineWidth)
            // Correction A: Repeat always gets a layout when its metrics exist, sized to the width it
            // is actually given (beside "Repeat:" it loses that text and the gap). Switching between
            // this and the null branch would rebuild the native wheel or swap the iOS editor mid-edit.
            val repeatLayout = repeatMetrics?.takeIf { constraints.hasBoundedWidth }?.let {
                val repeatWidth = if (repeatStack) contentWidth else (contentWidth - repeatPrefixWidth - gap).coerceAtLeast(0)
                val fit = exercisePickerFieldFit(repeatWidth, it)
                ExercisePickerLayout(fit.detachActions, fit.splitUnit, "$setName, $repeatName")
            }
            Column(modifier = Modifier.fillMaxWidth()) {
        // Set label and Delete button row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(Res.string.set_ready_set_numbered, setConfig.setNumber),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            // Issue #667: ×N badge for repeated sets
            if (differsFromDefault) {
                Text(
                    text = " · " + stringResource(Res.string.exercise_edit_differs_from_default),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (repeatCount > 1) {
                Text(
                    " ×$repeatCount",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            IconButton(
                onClick = onDelete,
                enabled = canDelete,
            ) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = stringResource(Res.string.cd_delete_set),
                    tint = if (canDelete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant,
                )
            }
        }

        Spacer(modifier = Modifier.height(Spacing.small))

        // Issue #667: Repeat counter
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.small),
        ) {
            if (!repeatStack) {
                Text(
                    repeatPrefix,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
            }
            CompactNumberPicker(
                value = repeatCount,
                onValueChange = onRepeatCountChange,
                range = 1..20,
                label = if (repeatStack) repeatName else "",
                suffix = "x",
                modifier = if (repeatStack) Modifier.fillMaxWidth() else Modifier,
                applySelectorScale = true,
                exerciseLayout = repeatLayout,
            )
        }

        Spacer(modifier = Modifier.height(Spacing.small))

        val spacerHeight = when {
            stackPickers -> Spacing.extraSmall
            setConfig.setNumber == 1 -> 60.dp
            else -> 80.dp
        }
        val repsOrDurationSlot: @Composable (Modifier) -> Unit = { slotModifier ->
            Box(modifier = slotModifier) {
                if (setMode == SetMode.REPS) {
                    if (setConfig.reps != null) {
                        CompactNumberPicker(
                            value = setConfig.reps,
                            onValueChange = onRepsChange,
                            range = 1..50,
                            label = if (showPickerLabels) stringResource(Res.string.label_reps) else "",
                            suffix = stringResource(Res.string.label_reps_suffix),
                            modifier = Modifier.fillMaxWidth(),
                            applySelectorScale = true,
                            exerciseLayout = targetLayout,
                        )
                    } else {
                        // AMRAP label
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            if (showPickerLabels) {
                                Text(
                                    stringResource(Res.string.exercise_edit_target),
                                    style = MaterialTheme.typography.labelMedium.scaledForWeightValue(weightTextScale, fontScale),
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(bottom = 8.dp),
                                )
                            }
                            Spacer(modifier = Modifier.height(spacerHeight))
                            Text(
                                stringResource(Res.string.label_amrap),
                                style = MaterialTheme.typography.titleMedium.scaledForWeightValue(weightTextScale, fontScale),
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                } else {
                    CompactNumberPicker(
                        value = setConfig.duration,
                        onValueChange = onDurationChange,
                        range = RoutineExercise.MIN_TIMED_DURATION_SECONDS..RoutineExercise.MAX_TIMED_DURATION_SECONDS,
                        label = if (showPickerLabels) stringResource(Res.string.label_duration) else "",
                        suffix = stringResource(Res.string.label_sec_suffix),
                        modifier = Modifier.fillMaxWidth(),
                        applySelectorScale = true,
                        exerciseLayout = targetLayout,
                    )
                }
            }
        }
        val weightSlot: @Composable (Modifier) -> Unit = { slotModifier ->
            Box(modifier = slotModifier) {
                when {
                    isEchoMode -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            if (showPickerLabels) {
                                Text(
                                    stringResource(Res.string.exercise_edit_force_per_cable),
                                    style = MaterialTheme.typography.labelMedium.scaledForWeightValue(weightTextScale, fontScale),
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(bottom = 8.dp),
                                )
                            }
                            Spacer(modifier = Modifier.height(spacerHeight))
                            Text(
                                stringResource(Res.string.hud_adaptive),
                                style = MaterialTheme.typography.bodyMedium.scaledForWeightValue(weightTextScale),
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    exerciseType == ExerciseType.STANDARD -> {
                        CompactNumberPicker(
                            value = setConfig.weightPerCable,
                            onValueChange = onWeightChange,
                            range = 1f..maxWeight,
                            step = weightStep,
                            label = if (showPickerLabels) stringResource(Res.string.exercise_edit_weight_per_cable) else "",
                            suffix = weightSuffix,
                            modifier = Modifier.fillMaxWidth(),
                            applySelectorScale = true,
                            exerciseLayout = weightLayout,
                        )
                    }

                    else -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            if (showPickerLabels) {
                                Text(
                                    stringResource(Res.string.label_weight),
                                    style = MaterialTheme.typography.labelMedium.scaledForWeightValue(weightTextScale, fontScale),
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(bottom = 8.dp),
                                )
                            }
                            Spacer(modifier = Modifier.height(spacerHeight))
                            Text(
                                stringResource(Res.string.label_bodyweight),
                                style = MaterialTheme.typography.bodyMedium.scaledForWeightValue(weightTextScale),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        SetPickerLayout(
            stacked = stackPickers,
            target = { repsOrDurationSlot(Modifier.fillMaxWidth()) },
            weight = { weightSlot(Modifier.fillMaxWidth()) },
        )

        // AMRAP toggle
        if (setMode == SetMode.REPS) {
            Spacer(modifier = Modifier.height(Spacing.small))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PhoenixMutedText(
                    stringResource(Res.string.exercise_edit_amrap_full),
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = setConfig.reps == null,
                    onCheckedChange = { isAMRAP ->
                        onRepsChange(if (isAMRAP) null else 10)
                    },
                )
            }
        }

        // Rest Time picker (per-set)
        if (perSetRestTime) {
            Spacer(modifier = Modifier.height(Spacing.small))
            Text(
                stringResource(Res.string.exercise_edit_rest_time_seconds, setConfig.restSeconds),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            ExpressiveSlider(
                value = setConfig.restSeconds.toFloat(),
                onValueChange = { onRestChange(it.toInt()) },
                valueRange = 0f..300f,
                steps = 59,
                modifier = Modifier.fillMaxWidth(),
            )
        }
            }
        }
    }
}

@Composable
private fun AdaptiveSetCard(
    sheetInset: Dp,
    needsFullWidth: (Int) -> Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val insetsPx = with(LocalDensity.current) { 2 * (sheetInset.roundToPx() + SET_CARD_PADDING.roundToPx()) }
        val fullWidth = constraints.hasBoundedWidth && needsFullWidth((constraints.maxWidth - insetsPx).coerceAtLeast(0))
        // Change only padding, never the composition location of the native wheels or editor.
        PhoenixGroupCard(
            modifier = Modifier.padding(horizontal = if (fullWidth) 0.dp else sheetInset),
            contentPadding = PaddingValues(horizontal = if (fullWidth) 0.dp else SET_CARD_PADDING, vertical = SET_CARD_PADDING),
            verticalArrangement = Arrangement.Top,
            content = content,
        )
    }
}

// Keep both slots at the same composition positions when the orientation changes.
@Composable
private fun SetPickerLayout(
    stacked: Boolean,
    target: @Composable () -> Unit,
    weight: @Composable () -> Unit,
) {
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            target()
            weight()
        },
    ) { measurables, constraints ->
        val requestedGap = (if (stacked) Spacing.medium else Spacing.small).roundToPx()
        val width = constraints.maxWidth
        val boundedWidth = constraints.hasBoundedWidth
        val horizontalGap = if (boundedWidth) requestedGap.coerceAtMost(width) else requestedGap
        val availableWidth = if (boundedWidth) width - horizontalGap else 0
        // Row's equal weights distribute an odd remaining pixel to the second slot.
        val targetWidth = if (stacked) width else availableWidth / 2
        val weightWidth = if (stacked) width else availableWidth - targetWidth
        fun slotConstraints(slotWidth: Int, maxHeight: Int): Constraints =
            if (boundedWidth) {
                Constraints(minWidth = slotWidth, maxWidth = slotWidth, maxHeight = maxHeight)
            } else {
                Constraints(maxHeight = maxHeight)
            }

        val first = measurables[0].measure(slotConstraints(targetWidth, constraints.maxHeight))
        val verticalGap = if (constraints.hasBoundedHeight) {
            requestedGap.coerceAtMost((constraints.maxHeight - first.height).coerceAtLeast(0))
        } else {
            requestedGap
        }
        val secondMaxHeight = if (stacked && constraints.hasBoundedHeight) {
            (constraints.maxHeight - first.height - verticalGap).coerceAtLeast(0)
        } else {
            constraints.maxHeight
        }
        val second = measurables[1].measure(slotConstraints(weightWidth, secondMaxHeight))
        val layoutWidth = if (boundedWidth) width else constraints.constrainWidth(
            if (stacked) maxOf(first.width, second.width) else first.width + horizontalGap + second.width,
        )
        val layoutHeight = constraints.constrainHeight(
            if (stacked) first.height + verticalGap + second.height else maxOf(first.height, second.height),
        )
        layout(layoutWidth, layoutHeight) {
            first.placeRelative(0, 0)
            if (stacked) {
                second.placeRelative(0, first.height + verticalGap)
            } else {
                second.placeRelative(first.width + horizontalGap, 0)
            }
        }
    }
}

@Composable
private fun ModeSelector(
    selectedMode: WorkoutMode,
    onModeChange: (WorkoutMode) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    val allModes = listOf(
        WorkoutMode.OldSchool,
        WorkoutMode.Pump,
        WorkoutMode.TUT,
        WorkoutMode.EccentricOnly,
        WorkoutMode.Echo(EchoLevel.HARDER),
    )

    // Use Box with DropdownMenu for multiplatform compatibility
    Box(modifier = Modifier.fillMaxWidth()) {
        PhoenixRowSurface(onClick = { expanded = !expanded }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    selectedMode.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = stringResource(if (expanded) Res.string.cd_collapse else Res.string.cd_expand),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.fillMaxWidth(0.9f),
        ) {
            allModes.forEach { mode ->
                DropdownMenuItem(
                    text = { Text(mode.displayName) },
                    onClick = {
                        onModeChange(mode)
                        expanded = false
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EccentricLoadSelector(
    eccentricLoad: EccentricLoad,
    onLoadChange: (EccentricLoad) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
        Text(
            stringResource(Res.string.eccentric_load),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )

        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it },
        ) {
            OutlinedTextField(
                value = eccentricLoad.displayName,
                onValueChange = {},
                readOnly = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    .fillMaxWidth(),
                shape = PhoenixActionShape,
                colors = phoenixTextFieldColors(),
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                EccentricLoad.entries.forEach { load ->
                    DropdownMenuItem(
                        text = { Text(load.displayName) },
                        onClick = {
                            onLoadChange(load)
                            expanded = false
                        },
                        contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                    )
                }
            }
        }

        PhoenixMutedText(stringResource(Res.string.exercise_edit_eccentric_hint))
    }
}

@Composable
private fun EchoLevelSelector(
    level: EchoLevel,
    onLevelChange: (EchoLevel) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
        Text(
            stringResource(Res.string.echo_level),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )

        ResponsiveSegmentedSelector(
            options = EchoLevel.entries,
            selectedOption = level,
            onSelect = onLevelChange,
            labelForOption = { echoLevelLabel(it) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Weight Configuration Card - allows toggling between absolute weight and percentage-of-PR
 * Issue #57: PR percentage scaling feature
 */
@Composable
internal fun WeightConfigurationCard(
    usePercentOfPR: Boolean,
    weightPercentOfPR: Int,
    currentExercisePR: PersonalRecord?,
    /**
     * The basis actually in effect (already derived via effectiveScalingBasis, i.e.
     * scalingBasis ?: fromPrType(prTypeForScaling)) so legacy rows select the right basis.
     */
    effectiveScalingBasis: ScalingBasis = ScalingBasis.MAX_WEIGHT_PR,
    /**
     * Resolved baseline weight (kg/cable) for the currently-selected scaling basis.
     * When non-null the resolved-weight preview is shown and uses this weight.
     * Callers should mirror ResolveRoutineWeightsUseCase's resolution order so the
     * editor preview matches what the workout will actually start from.
     */
    baselineWeightKg: Float? = null,
    /**
     * True if a baseline exists for at least one scaling basis. Gates the % toggle and
     * the warning so the user can enable scaling and switch to a basis that has data,
     * even when the currently-selected basis lacks a baseline (Issue #517).
     */
    hasAnyBaseline: Boolean = baselineWeightKg != null,
    baselineSourceMessage: String? = null,
    baselineSource: RoutineScalingBaselineSource? = null,
    /**
     * Replaces the generic "no data for the selected basis" hint when the caller can say
     * why the selected basis has no baseline and what would create one (Issue #1510).
     */
    missingBaselineGuidance: String? = null,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
    onUsePercentOfPRChange: (Boolean) -> Unit,
    onWeightPercentOfPRChange: (Int) -> Unit,
    onScalingBasisChange: (ScalingBasis) -> Unit = {},
) {
    ConfigSection(stringResource(Res.string.exercise_edit_weight_config)) {
        PhoenixGroupCard(verticalArrangement = Arrangement.Top) {
            // Toggle between absolute weight and % of PR
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(Res.string.exercise_edit_use_percent_pr),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    // Subtitle: describes which baseline will be used
                    Text(
                        text = when (scalingSubtitle(effectiveScalingBasis, baselineWeightKg != null, baselineSource)) {
                            ScalingSubtitle.UNAVAILABLE -> stringResource(Res.string.exercise_edit_no_baseline_selected)
                            ScalingSubtitle.RESOLVED_SOURCE -> stringResource(
                                Res.string.exercise_edit_basis_and_source,
                                stringResource(when (effectiveScalingBasis) {
                                    ScalingBasis.MAX_WEIGHT_PR -> Res.string.exercise_edit_basis_max_weight
                                    ScalingBasis.MAX_VOLUME_PR -> Res.string.exercise_edit_basis_max_volume
                                    ScalingBasis.ESTIMATED_1RM -> Res.string.exercise_edit_basis_est_1rm
                                }),
                                baselineSource!!.displayLabel,
                            )
                            ScalingSubtitle.MAX_WEIGHT -> stringResource(Res.string.exercise_edit_scale_from_max_weight)
                            ScalingSubtitle.MAX_VOLUME -> stringResource(Res.string.exercise_edit_scale_from_max_volume)
                            ScalingSubtitle.ESTIMATED -> stringResource(Res.string.exercise_edit_scale_from_1rm, stringResource(Res.string.exercise_edit_selected_1rm_baseline))
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    baselineSourceMessage?.let { message ->
                        Spacer(modifier = Modifier.height(Spacing.extraSmall))
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Switch(
                    checked = usePercentOfPR,
                    onCheckedChange = onUsePercentOfPRChange,
                    // Enable the toggle whenever a baseline exists for ANY basis — the user
                    // can then switch to the basis that has data (fixes ESTIMATED_1RM lockout).
                    // If scaling was seeded by routine defaults before a baseline exists,
                    // keep the switch reversible so saving does not leave a latent % rule.
                    enabled = hasAnyBaseline || usePercentOfPR,
                )
            }

            // When scaling is ON, the basis selector is ALWAYS available so the user can
            // switch to a basis that has data; the resolved-weight preview only appears when
            // the currently-selected basis actually has a baseline (Issue #517).
            val effectiveBasisForControls = effectiveScalingBasis
            if (usePercentOfPR) {
                // Issue #517: 3-way scaling basis selector (always shown while scaling enabled)
                Spacer(modifier = Modifier.height(Spacing.medium))
                Text(
                    text = stringResource(Res.string.exercise_edit_scale_from),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(Spacing.extraSmall))
                val basisOptions = listOf(
                    ScalingBasis.MAX_WEIGHT_PR to stringResource(Res.string.exercise_edit_basis_max_weight),
                    ScalingBasis.MAX_VOLUME_PR to stringResource(Res.string.exercise_edit_basis_max_volume),
                    ScalingBasis.ESTIMATED_1RM to stringResource(Res.string.exercise_edit_basis_est_1rm),
                )
                ResponsiveSegmentedSelector(
                    options = basisOptions.map { it.first },
                    selectedOption = effectiveBasisForControls,
                    onSelect = onScalingBasisChange,
                    labelForOption = { basis -> basisOptions.first { it.first == basis }.second },
                    modifier = Modifier.fillMaxWidth(),
                )

                if (baselineWeightKg != null) {
                    Spacer(modifier = Modifier.height(Spacing.medium))
                    PhoenixMutedText(stringResource(Res.string.exercise_edit_exercise_default))

                    // Resolved weight from the selected basis's baseline (not always max-weight PR)
                    val resolvedWeight = (baselineWeightKg * weightPercentOfPR / 100f)
                        .let { (it * 2).roundToInt() / 2f } // Round to 0.5kg
                    val weightTextScale = LocalWeightTextScale.current
                    val fontScale = LocalDensity.current.fontScale
                    val effectiveScale = effectiveWeightTextScale(weightTextScale, fontScale)
                    val isCompactWidth = LocalWindowSizeClass.current.widthSizeClass == WindowWidthSizeClass.Compact

                    val percentageLabelText: @Composable () -> Unit = {
                        Text(
                            text = when (effectiveBasisForControls) {
                                ScalingBasis.ESTIMATED_1RM -> stringResource(
                                    Res.string.exercise_edit_percent_of_basis,
                                    weightPercentOfPR,
                                    stringResource(Res.string.exercise_edit_basis_est_1rm),
                                )

                                ScalingBasis.MAX_VOLUME_PR -> stringResource(
                                    Res.string.exercise_edit_percent_of_basis,
                                    weightPercentOfPR,
                                    stringResource(Res.string.exercise_edit_basis_max_volume),
                                )

                                ScalingBasis.MAX_WEIGHT_PR -> stringResource(
                                    Res.string.exercise_edit_percent_of_basis,
                                    weightPercentOfPR,
                                    stringResource(Res.string.exercise_edit_basis_max_weight),
                                )
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    val resolvedWeightText: @Composable () -> Unit = {
                        Text(
                            text = stringResource(
                                Res.string.exercise_edit_resolved_per_cable,
                                formatWeight(resolvedWeight, weightUnit),
                            ),
                            style = MaterialTheme.typography.titleMedium.scaledForWeightValue(weightTextScale, fontScale),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    // Display current percentage and resolved weight
                    if (effectiveScale > 1.0f || (isCompactWidth && fontScale >= 1.15f)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            percentageLabelText()
                            resolvedWeightText()
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            percentageLabelText()
                            resolvedWeightText()
                        }
                    }

                    Spacer(modifier = Modifier.height(Spacing.small))

                    // Percentage slider (50% - 120%, 5% increments)
                    ExpressiveSlider(
                        value = weightPercentOfPR.toFloat(),
                        onValueChange = { onWeightPercentOfPRChange(it.toInt()) },
                        valueRange = 50f..120f,
                        steps = 13, // (120-50)/5 - 1 = 13 steps for 5% increments
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Spacer(modifier = Modifier.height(Spacing.small))

                    // Common preset buttons wrapped cleanly for narrow/scaled widths
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.small),
                        verticalArrangement = Arrangement.spacedBy(Spacing.small),
                    ) {
                        listOf(70, 80, 90, 100).forEach { percent ->
                            PhoenixFilterPill(
                                label = stringResource(Res.string.percent_label, percent),
                                selected = weightPercentOfPR == percent,
                                onClick = { onWeightPercentOfPRChange(percent) },
                                modifier = Modifier.heightIn(min = 48.dp),
                                role = Role.RadioButton,
                            )
                        }
                    }
                } else {
                    // Selected basis has no baseline — guide the user to pick one that does.
                    Spacer(modifier = Modifier.height(Spacing.small))
                    Text(
                        text = missingBaselineGuidance ?: stringResource(Res.string.exercise_edit_no_data_for_basis),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Show warning when no baseline is available for any basis and toggle is off
            if (!hasAnyBaseline && !usePercentOfPR) {
                Spacer(modifier = Modifier.height(Spacing.small))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(
                        modifier = Modifier.padding(Spacing.small),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Default.Star,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(Res.string.exercise_edit_complete_workout_for_scaling),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun DropSetRoutineConfigurationCard(
    dropSetEnabled: Boolean,
    dropSetMinWeightKg: Float?,
    isDropSetMinWeightValid: Boolean,
    weightUnit: WeightUnit,
    weightSuffix: String,
    kgToDisplay: (Float, WeightUnit) -> Float,
    displayToKg: (Float, WeightUnit) -> Float,
    onDropSetEnabledChange: (Boolean) -> Unit,
    onDropSetMinWeightKgChange: (Float?) -> Unit,
) {
    var dropSetMinWeightText by remember {
        mutableStateOf(formatDropSetMinWeightInput(dropSetMinWeightKg, weightUnit, kgToDisplay))
    }
    LaunchedEffect(dropSetMinWeightKg, weightUnit) {
        val parsedKg = parseLocalizedDecimal(dropSetMinWeightText)?.let { displayToKg(it, weightUnit) }
        if (parsedKg != dropSetMinWeightKg) {
            dropSetMinWeightText = formatDropSetMinWeightInput(dropSetMinWeightKg, weightUnit, kgToDisplay)
        }
    }

    PhoenixGroupCard {
        ConfigSwitchRow(
            title = stringResource(Res.string.drop_set_title),
            detail = stringResource(Res.string.drop_set_offer_toggle),
            checked = dropSetEnabled,
            onCheckedChange = onDropSetEnabledChange,
        )

        if (dropSetEnabled) {
            // Filled, so the floating label does not cut into the field's edge.
            TextField(
                value = dropSetMinWeightText,
                onValueChange = { value ->
                    dropSetMinWeightText = value
                    onDropSetMinWeightKgChange(
                        parseLocalizedDecimal(value)?.let { displayToKg(it, weightUnit) },
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(Res.string.drop_set_min_weight)) },
                singleLine = true,
                isError = !isDropSetMinWeightValid,
                supportingText = {
                    Text(
                        text = if (isDropSetMinWeightValid) {
                            stringResource(Res.string.drop_set_min_weight_supporting, weightSuffix)
                        } else {
                            stringResource(Res.string.drop_set_min_weight_error)
                        },
                        color = if (isDropSetMinWeightValid) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = PhoenixActionShape,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    errorContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            )
        }
    }
}

internal fun formatDropSetMinWeightInput(
    weightKg: Float?,
    weightUnit: WeightUnit,
    kgToDisplay: (Float, WeightUnit) -> Float,
): String {
    val display = weightKg?.let { kgToDisplay(it, weightUnit) } ?: return ""
    return UnitConverter.formatDecimal(display)
}

/**
 * Warm-up Sets Configuration Card (Issue #30)
 * Allows users to configure variable warm-up sets before working sets.
 * Each warm-up set has a number of reps and a percentage of the working weight.
 */
@Composable
private fun WarmupSetsConfiguration(
    warmupSets: List<WarmupSet>,
    workingWeight: Float,
    weightSuffix: String,
    onAddWarmupSet: () -> Unit,
    onRemoveWarmupSet: (Int) -> Unit,
    onUpdateReps: (Int, Int) -> Unit,
    onUpdatePercent: (Int, Int) -> Unit,
    onApplyPreset: () -> Unit,
    onClearAll: () -> Unit,
) {
    var expanded by remember { mutableStateOf(warmupSets.isNotEmpty()) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
    ) {
        // Header row toggles the list
        PhoenixRowSurface(onClick = { expanded = !expanded }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(Res.string.exercise_edit_warmup_sets),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    PhoenixMutedText(
                        when (warmupSets.size) {
                            0 -> stringResource(Res.string.exercise_edit_warmup_empty)
                            1 -> stringResource(Res.string.exercise_edit_warmup_count_one)
                            else -> stringResource(Res.string.exercise_edit_warmup_count_other, warmupSets.size)
                        },
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = stringResource(if (expanded) Res.string.cd_collapse else Res.string.cd_expand),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Expanded content
        if (expanded) {
            // Quick preset button
            if (warmupSets.isEmpty()) {
                PhoenixButton(
                    label = stringResource(Res.string.exercise_edit_warmup_preset),
                    onClick = onApplyPreset,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Warm-up sets list
            warmupSets.forEachIndexed { index, warmupSet ->
                WarmupSetRow(
                    index = index,
                    warmupSet = warmupSet,
                    workingWeight = workingWeight,
                    weightSuffix = weightSuffix,
                    onUpdateReps = { reps -> onUpdateReps(index, reps) },
                    onUpdatePercent = { percent -> onUpdatePercent(index, percent) },
                    onRemove = { onRemoveWarmupSet(index) },
                )
            }

            // Add/Clear buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.small),
            ) {
                PhoenixButton(
                    label = stringResource(Res.string.exercise_edit_add_warmup),
                    onClick = onAddWarmupSet,
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.Add,
                )
                if (warmupSets.isNotEmpty()) {
                    PhoenixButton(
                        label = stringResource(Res.string.clear_all),
                        onClick = onClearAll,
                        modifier = Modifier.weight(1f),
                        style = PhoenixButtonStyle.Destructive,
                    )
                }
            }
        }
    }
}

/**
 * Individual warm-up set row with reps picker, percentage picker, and calculated weight preview.
 */
@Composable
internal fun WarmupSetRow(
    index: Int,
    warmupSet: WarmupSet,
    workingWeight: Float,
    weightSuffix: String,
    onUpdateReps: (Int) -> Unit,
    onUpdatePercent: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    val calculatedWeight = (workingWeight * warmupSet.percentOfWorking / 100f)
        .let { (it * 2).roundToInt() / 2f } // Round to 0.5
    val weightTextScale = LocalWeightTextScale.current
    val fontScale = LocalDensity.current.fontScale
    val effectiveScale = effectiveWeightTextScale(weightTextScale, fontScale)
    val calculatedWeightStyle = MaterialTheme.typography.titleMedium.scaledForWeightValue(weightTextScale, fontScale)

    val warmupLabel: @Composable () -> Unit = {
        Text(
            "W${index + 1}",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(28.dp),
        )
    }
    val repsStepper: @Composable (Modifier) -> Unit = { slotModifier ->
        Column(
            modifier = slotModifier
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(Res.string.label_reps),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = { onUpdateReps(warmupSet.reps - 1) },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    enabled = warmupSet.reps > 1,
                ) {
                    Text("-", fontWeight = FontWeight.Bold)
                }
                Text(
                    "${warmupSet.reps}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(
                    onClick = { onUpdateReps(warmupSet.reps + 1) },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    enabled = warmupSet.reps < 20,
                ) {
                    Text("+", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    val percentStepper: @Composable (Modifier) -> Unit = { slotModifier ->
        Column(
            modifier = slotModifier
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(Res.string.exercise_edit_warmup_percent_working),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = { onUpdatePercent(warmupSet.percentOfWorking - 5) },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    enabled = warmupSet.percentOfWorking > 10,
                ) {
                    Text("-", fontWeight = FontWeight.Bold)
                }
                Text(
                    "${warmupSet.percentOfWorking}%",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(
                    onClick = { onUpdatePercent(warmupSet.percentOfWorking + 5) },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    enabled = warmupSet.percentOfWorking < 100,
                ) {
                    Text("+", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    val deleteButton: @Composable () -> Unit = {
        IconButton(
            onClick = onRemove,
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        ) {
            Icon(
                Icons.Default.Delete,
                contentDescription = stringResource(Res.string.exercise_edit_cd_remove_warmup),
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp),
            )
        }
    }

    val stackWarmupRow = effectiveScale > 1.0f ||
        isCompactAccessibilityLayout() ||
        LocalWindowSizeClass.current.widthSizeClass == WindowWidthSizeClass.Compact

    PhoenixGroupCard(contentPadding = PaddingValues(0.dp)) {
        if (stackWarmupRow) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Spacing.small),
                verticalArrangement = Arrangement.spacedBy(Spacing.extraSmall),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.small),
                    ) {
                        warmupLabel()
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                "=",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "$calculatedWeight",
                                style = calculatedWeightStyle,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                            Text(
                                weightSuffix,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    deleteButton()
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repsStepper(Modifier.weight(1f))
                    percentStepper(Modifier.weight(1f))
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Spacing.small),
                horizontalArrangement = Arrangement.spacedBy(Spacing.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                warmupLabel()
                repsStepper(Modifier.weight(1f))
                percentStepper(Modifier.weight(1f))

                // Calculated weight preview
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(Res.string.label_weight),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "$calculatedWeight",
                        style = calculatedWeightStyle,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        weightSuffix,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                deleteButton()
            }
        }
    }
}

@Composable
private fun WorkoutPhase.displayLabel(): String = stringResource(
    when (this) {
        WorkoutPhase.CONCENTRIC -> Res.string.phase_concentric
        WorkoutPhase.ECCENTRIC -> Res.string.phase_eccentric
        WorkoutPhase.COMBINED -> Res.string.phase_combined
    },
)
