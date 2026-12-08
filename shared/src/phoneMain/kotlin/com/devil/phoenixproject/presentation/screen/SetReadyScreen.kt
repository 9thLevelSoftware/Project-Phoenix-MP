package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.devil.phoenixproject.data.repository.ExerciseImageEntity
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RackItemBehavior
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.usecase.BodyweightVolumeCalculator
import com.devil.phoenixproject.presentation.components.BackHandler
import com.devil.phoenixproject.presentation.components.EccentricLoadSlider
import com.devil.phoenixproject.util.rethrowIfCancellation
import com.devil.phoenixproject.presentation.components.EchoLevelPillSelector
import com.devil.phoenixproject.presentation.components.EquipmentRackSelectionCard
import com.devil.phoenixproject.presentation.components.ExerciseDemoImage
import com.devil.phoenixproject.presentation.components.ExerciseQuickHistoryCard
import com.devil.phoenixproject.presentation.components.PowerLossTargetReadbackCard
import com.devil.phoenixproject.presentation.components.GarminControlsArmStrip
import com.devil.phoenixproject.presentation.components.SliderWithButtons
import com.devil.phoenixproject.presentation.components.StartGateLabel
import com.devil.phoenixproject.presentation.components.WeightChangePerRepControl
import com.devil.phoenixproject.presentation.components.WeightRecommendationCard
import com.devil.phoenixproject.presentation.components.WorkoutStartGateNotice
import com.devil.phoenixproject.presentation.components.formatRackLoadContributionSummary
import com.devil.phoenixproject.presentation.powerloss.powerLossExecutionSupported
import com.devil.phoenixproject.presentation.powerloss.powerLossTargetReadback
import com.devil.phoenixproject.presentation.components.toStartGatePresentation
import com.devil.phoenixproject.presentation.navigation.NavigationRoutes
import com.devil.phoenixproject.presentation.navigation.safePopOrNavigate
import com.devil.phoenixproject.presentation.util.SetTypeLabel
import com.devil.phoenixproject.presentation.util.setTypeLabel
import com.devil.phoenixproject.presentation.viewmodel.MainViewModel
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.ui.theme.labelAllCaps
import com.devil.phoenixproject.ui.theme.screenBackgroundBrush
import com.devil.phoenixproject.util.CommandLimits
import com.devil.phoenixproject.util.UnitConverter
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Set Ready Screen - Focused view for a single exercise/set.
 * Allows parameter adjustments before starting.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetReadyScreen(navController: NavController, viewModel: MainViewModel, exerciseRepository: ExerciseRepository) {
    val routineFlowState by viewModel.routineFlowState.collectAsState()
    val workoutState by viewModel.workoutState.collectAsState()
    val loadedRoutine by viewModel.loadedRoutine.collectAsState()
    val weightUnit by viewModel.weightUnit.collectAsState()
    val connectionState by viewModel.connectionState.collectAsState()
    val machineTeardownState by viewModel.machineTeardownState.collectAsState()
    val enableVideoPlayback by viewModel.enableVideoPlayback.collectAsState()
    val weightRecommendation by viewModel.weightAdjustmentRecommendation.collectAsState()
    val rackItems by viewModel.rackItems.collectAsState()
    val activeRackItemIds by viewModel.activeRackItemIds.collectAsState()
    // Issue #646: drive set-type badge in SetReady header
    val currentWarmupSetIndex by viewModel.currentWarmupSetIndex.collectAsState()
    val repCount by viewModel.repCount.collectAsState()
    // Issue #1428: the partner workout, if one is running, decides whose turn this SetReady is.
    val partnerState by viewModel.partnerSession.state.collectAsState()
    val partnerProfiles by viewModel.partnerSession.profiles.collectAsState()
    var showPartnerOptions by remember { mutableStateOf(false) }
    // A partner action can finish the routine straight from SetReady (nobody left to lift the
    // last step); this screen then hands over to Routine Complete like ActiveWorkout does.
    var partnerActionTaken by remember { mutableStateOf(false) }
    LaunchedEffect(routineFlowState, partnerActionTaken) {
        if (partnerActionTaken && routineFlowState is RoutineFlowState.Complete) {
            navController.navigate(NavigationRoutes.RoutineComplete.route) {
                popUpTo(NavigationRoutes.RoutineOverview.route) { inclusive = false }
                launchSingleTop = true
            }
        }
    }

    // Get current state
    val setReadyState = routineFlowState as? RoutineFlowState.SetReady
    val routine = loadedRoutine

    // If no state/routine, just return early
    // Don't auto-navigate - the caller handles navigation to avoid double-back issues
    if (setReadyState == null || routine == null) {
        return
    }

    val currentExercise = routine.exercises.getOrNull(setReadyState.exerciseIndex)
    // If exercise is invalid, just return early
    if (currentExercise == null) {
        return
    }

    // Issue #671: Exercise history quick view
    val activeProfileId by viewModel.activeProfileId.collectAsState()
    // Issue #1428: show the current lifter's history only. A partner's or guest's turn never
    // shows the routine owner's sets (the loaded history holds the owner's rows only).
    val partnerLifter = partnerState?.currentLifter
    val historyProfileId = if (partnerLifter != null) {
        partnerLifter.profileId?.takeIf { it == activeProfileId }
    } else {
        activeProfileId
    }
    val recentSessionsFlow = remember(currentExercise.exercise.id, historyProfileId) {
        viewModel.recentSessionsForExercise(currentExercise.exercise.id, historyProfileId)
    }
    val recentSessions by recentSessionsFlow.collectAsState()

    var runtimeBehaviorOverrides by remember(setReadyState.exerciseIndex) {
        mutableStateOf(currentExercise.rackBehaviorOverrides)
    }
    var showSaveOverridePrompt by remember { mutableStateOf(false) }
    var pendingOverridesToSave by remember { mutableStateOf<Map<String, RackItemBehavior>>(emptyMap()) }

    val isEchoMode = currentExercise.programMode is ProgramMode.Echo
    val isAMRAP = currentExercise.isAMRAP

    // #635: explicit stored flag with equipment-derivation fallback
    val isBodyweight = currentExercise.exercise.isBodyweight
    val startGate = machineTeardownState.toStartGatePresentation(requiresMachine = !isBodyweight)
    val matchingWeightRecommendation = weightRecommendation?.takeIf { recommendation ->
        !isBodyweight &&
            recommendation.targetExerciseId == currentExercise.exercise.id &&
            recommendation.targetSetIndex == setReadyState.setIndex
    }

    // Issue #266/#410: Use configured weight increment from user preferences
    val userPreferences by viewModel.userPreferences.collectAsState()
    val sessionBodyweightState by viewModel.sessionBodyweightState.collectAsState()
    val currentRackLoadAdjustment by viewModel.currentRackLoadAdjustment.collectAsState()
    val resolvedBodyWeightKg = sessionBodyweightState.sessionBodyWeightKg ?: userPreferences.bodyWeightKg
    val bodyweightPromptPending = sessionBodyweightState.routineHasBodyweight &&
        !sessionBodyweightState.promptHandled
    // KD-9: the live weight slider offers only what this trainer can be commanded to do.
    // While disconnected there is nothing to command, so fall back to the planning ceiling
    // rather than narrowing a Trainer+ owner to 100 before they have connected.
    val maxWeightKg = when (val link = connectionState) {
        is ConnectionState.Connected -> CommandLimits.maxWeightPerCableKg(link.hardwareModel)
        else -> CommandLimits.planningMaxWeightPerCableKg(userPreferences.lastConnectedModel)
    }
    val weightStepKg = userPreferences.effectiveWeightIncrementKg

    // Navigation state - uses superset-aware helpers from ViewModel
    val canGoPrev = viewModel.hasPreviousStep(setReadyState.exerciseIndex, setReadyState.setIndex)
    // Issue #1428: in a partner workout Next passes the current lifter's turn, like Skip Turn:
    // on to the other lifter at this step if they are still to lift it, else to the next step.
    val partnerTurnPending = partnerState?.let { s ->
        s.step == (setReadyState.exerciseIndex to setReadyState.setIndex) &&
            s.queue.count { it in s.activeIds } > 1
    } == true
    val canSkip = viewModel.hasNextStep(setReadyState.exerciseIndex, setReadyState.setIndex) || partnerTurnPending

    // Stop confirmation dialog
    var showStopConfirmation by remember { mutableStateOf(false) }

    // Issue #541: Set picker dropdown state. Exposes a dropdown menu of all set indices so the
    // user can jump directly to any set (parity with the routines flow's per-exercise selector
    // and the reporter's request for "set selection in the middle of a workout"). Disabled when
    // there is only one set (no point picking).
    var setPickerExpanded by remember { mutableStateOf(false) }

    var showSessionBodyweightEditor by remember { mutableStateOf(false) }
    var sessionBodyweightInput by remember { mutableStateOf("") }
    var saveSessionBodyweightToProfile by remember { mutableStateOf(false) }
    fun openSessionBodyweightEditor() {
        val initialKg = resolvedBodyWeightKg.takeIf { it > 0f }
        sessionBodyweightInput = initialKg?.let { formatBodyWeightNumberForUnit(it, weightUnit) } ?: ""
        saveSessionBodyweightToProfile = false
        showSessionBodyweightEditor = true
    }

    // Handle system back button
    BackHandler {
        viewModel.returnToOverview()
        navController.navigateUp()
    }

    // Clear topbar title to allow dynamic title from EnhancedMainScreen
    LaunchedEffect(Unit) {
        viewModel.updateTopBarTitle("")
    }

    // Load demonstration images for exercise
    // Issue #142: Key the remember on exerciseIndex so state resets when exercise changes.
    var images by remember(setReadyState.exerciseIndex) { mutableStateOf<List<ExerciseImageEntity>>(emptyList()) }
    LaunchedEffect(setReadyState.exerciseIndex, currentExercise.exercise.id) {
        images = emptyList()
        currentExercise.exercise.id?.let { exerciseId ->
            try {
                images = exerciseRepository.getImages(exerciseId)
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                // Image loading failed - images stay empty
            }
        }
    }

    // Watch for workout state changes to navigate to ActiveWorkout.
    // Use popUpTo(SetReady.route) { inclusive = true } to replace SetReady on the back stack
    // with ActiveWorkout, preserving the parent screen (RoutineOverview for routines, TrainingCycles
    // for cycles) so system back from ActiveWorkout lands on the right place.
    // Issue #541: this was previously popUpTo(RoutineOverview.route), which is not on the cycle back
    // stack; the RCA explicitly recommends context-aware self-pop and the per-flow inclusive-pop
    // pattern preserves both back stacks without regression.
    LaunchedEffect(workoutState) {
        when (workoutState) {
            is WorkoutState.Countdown, is WorkoutState.Active -> {
                navController.navigate(NavigationRoutes.ActiveWorkout.route) {
                    popUpTo(NavigationRoutes.SetReady.route) { inclusive = true }
                }
            }

            else -> {}
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.navigationBars,
        bottomBar = {
            // Bottom navigation bar with all action buttons
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 3.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WorkoutStartGateNotice(
                        state = machineTeardownState,
                        onRetry = { viewModel.retryWorkoutTeardown() },
                        onReconnect = { viewModel.reconnectWorkoutTeardown() },
                    )

                    // Garmin watch-controls Arm strip (issue #1391).
                    GarminControlsArmStrip(
                        modifier = Modifier.fillMaxWidth(),
                        onConfirmSkipExercise = { viewModel.setReadySkip() },
                    )

                    // D-2: Dedicated full-width primary CTA so START / teardown status never crushes
                    Button(
                        onClick = {
                            if (!startGate.startEnabled) return@Button
                            viewModel.ensureConnection(
                                onConnected = { viewModel.startSetFromReady() },
                                onFailed = {},
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                        enabled = connectionState is ConnectionState.Connected && !bodyweightPromptPending &&
                            startGate.startEnabled && partnerState?.canStart != false,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (startGate.label == StartGateLabel.FINISHING_PREVIOUS_WORKOUT) {
                                stringResource(Res.string.workout_teardown_finishing)
                            } else {
                                stringResource(Res.string.set_ready_start)
                            },
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // D-2: Separated secondary bar — PREV/NEXT grouped on left, destructive STOP isolated on right
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalIconButton(
                            onClick = { viewModel.setReadyPrev() },
                            enabled = canGoPrev,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = stringResource(Res.string.cd_previous),
                            )
                        }

                        FilledTonalIconButton(
                            onClick = {
                                if (partnerState != null) {
                                    partnerActionTaken = true
                                    viewModel.partnerSession.skipTurn()
                                } else {
                                    viewModel.setReadySkip()
                                }
                            },
                            enabled = canSkip,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = stringResource(Res.string.cd_next),
                            )
                        }

                        Spacer(Modifier.weight(1f))

                        FilledTonalIconButton(
                            onClick = { showStopConfirmation = true },
                            modifier = Modifier.size(48.dp),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = stringResource(Res.string.cd_stop),
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        // Issue #582: make the SetReady body vertically scrollable so the
        // EquipmentRackSelectionCard (always rendered for cable exercises) does
        // not get pushed below the visible/reachable viewport by the cable-only
        // SET CONFIGURATION / ECHO SETTINGS card on phone-sized portrait screens.
        // The Scaffold bottomBar stays anchored — only the body content scrolls.
        val setReadyScrollState = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(screenBackgroundBrush())
                .verticalScroll(setReadyScrollState)
                .padding(start = 16.dp, end = 16.dp, top = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Issue #1428: whose turn it is, and the partner turn controls.
            partnerState?.let { partner ->
                PartnerSetReadyPanel(
                    state = partner,
                    profiles = partnerProfiles,
                    onSwap = { viewModel.partnerSession.confirmSwap() },
                    onSkipTimer = { viewModel.partnerSession.skipSwapTimer() },
                    onSkipTurn = {
                        partnerActionTaken = true
                        viewModel.partnerSession.skipTurn()
                    },
                    onOptions = { showPartnerOptions = true },
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }

            // Compact header - exercise, set picker, and mode/bodyweight context.
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Issue #142: Display exercise name prominently
                    Text(
                        currentExercise.exercise.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                    ) {
                        // Issue #541: Make "Set X of Y" a tappable set picker. The label is the
                        // dropdown anchor; tapping it opens a menu of every set index in the current
                        // exercise. Selecting an entry calls viewModel.enterSetReady(ex, pickedSet) which
                        // the engine layer already supports. Keep Role.DropdownList and descriptions.
                        val setSelectorCd = stringResource(
                            Res.string.set_ready_set_selector_cd,
                            setReadyState.setIndex + 1,
                            currentExercise.setReps.size,
                        )
                        val tapChooseSetDesc = stringResource(Res.string.set_ready_tap_choose_set)
                        ExposedDropdownMenuBox(
                            expanded = setPickerExpanded && currentExercise.setReps.size > 1,
                            onExpandedChange = { requested ->
                                if (currentExercise.setReps.size > 1) {
                                    setPickerExpanded = requested
                                } else {
                                    setPickerExpanded = false
                                }
                            },
                        ) {
                            Text(
                                text = stringResource(
                                    Res.string.rest_set_of,
                                    setReadyState.setIndex + 1,
                                    currentExercise.setReps.size,
                                ) + if (currentExercise.setReps.size > 1) "  \u25BE" else "",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f),
                                modifier = Modifier
                                    .menuAnchor()
                                    .heightIn(min = 48.dp)
                                    .wrapContentHeight(Alignment.CenterVertically)
                                    .semantics {
                                        role = Role.DropdownList
                                        contentDescription = setSelectorCd
                                        if (currentExercise.setReps.size > 1) {
                                            stateDescription = tapChooseSetDesc
                                        }
                                    },
                            )
                            ExposedDropdownMenu(
                                expanded = setPickerExpanded && currentExercise.setReps.size > 1,
                                onDismissRequest = { setPickerExpanded = false },
                            ) {
                                currentExercise.setReps.indices.forEach { setIdx ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (setIdx == setReadyState.setIndex) {
                                                    stringResource(Res.string.set_ready_set_numbered_current, setIdx + 1)
                                                } else {
                                                    stringResource(Res.string.set_ready_set_numbered, setIdx + 1)
                                                },
                                                style = MaterialTheme.typography.bodyMedium,
                                            )
                                        },
                                        onClick = {
                                            setPickerExpanded = false
                                            if (setIdx != setReadyState.setIndex) {
                                                viewModel.enterSetReady(
                                                    setReadyState.exerciseIndex,
                                                    setIdx,
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }
                        Text(
                            text = if (isBodyweight) {
                                val durationText = currentExercise.duration?.let { "${it}s" }
                                    ?: stringResource(Res.string.set_ready_timed)
                                stringResource(Res.string.set_ready_bodyweight_header, durationText)
                            } else {
                                currentExercise.programMode.displayName
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f),
                        )
                        // Issue #646: set-type badge — calibration label suppressed at SetReady
                        // (calibration reps run during the active set, not at this screen)
                        when (val setType = setTypeLabel(repCount, currentWarmupSetIndex, showCalibrationLabel = false)) {
                            is SetTypeLabel.Warmup -> Text(
                                text = stringResource(Res.string.set_type_warmup, setType.setNumber),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f),
                            )
                            SetTypeLabel.Working -> Text(
                                text = stringResource(Res.string.set_type_working),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f),
                            )
                            SetTypeLabel.Calibration -> Unit
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Issue #1392 — Set target readback before the set (ui-spec §2). The
            // target is edited in the exercise configuration surfaces, never from
            // here; during the set the HUD renders `Target locked for this set.`
            PowerLossTargetReadbackCard(
                powerLossTargetReadback(
                    config = currentExercise.powerLoss,
                    supportedExecution = powerLossExecutionSupported(
                        config = currentExercise.powerLoss,
                        mode = currentExercise.programMode,
                        isJustLiftExecutionStyle = false,
                        isTimed = currentExercise.duration != null,
                        isBodyweight = isBodyweight,
                    ),
                    savedNominalReps = if (currentExercise.isAmrapSet(setReadyState.setIndex)) {
                        null
                    } else {
                        setReadyState.adjustedReps
                    },
                    locked = false,
                ),
            )

            // Issue #600: once-per-session Current bodyweight card for any routine
            // containing a bodyweight exercise, even if the current Set Ready exercise is cable.
            if (bodyweightPromptPending) {
                CurrentBodyweightPromptCard(
                    savedBodyWeightKg = userPreferences.bodyWeightKg,
                    resolvedBodyWeightKg = resolvedBodyWeightKg,
                    weightUnit = weightUnit,
                    onConfirmStored = { viewModel.confirmSessionBodyWeight(null, saveToProfile = false) },
                    onEdit = { openSessionBodyweightEditor() },
                    onSkip = viewModel::skipSessionBodyWeightPrompt,
                )
                Spacer(Modifier.height(12.dp))
            }

            // Issue #229/#427: Bodyweight variant picker (runtime state, carried across sets)
            if (isBodyweight) {
                val variants = remember(currentExercise.exercise.name) {
                    BodyweightVolumeCalculator.getVariantsForExercise(currentExercise.exercise.name)
                }
                if (variants != null && variants.size > 1) {
                    var expanded by remember { mutableStateOf(false) }
                    val selectedBodyweightVariants by viewModel.selectedBodyweightVariants.collectAsState()
                    val bodyweightVariantKey = remember(currentExercise) {
                        viewModel.bodyweightVariantKey(currentExercise)
                    }
                    val selectedVariant = selectedBodyweightVariants[bodyweightVariantKey]?.takeIf { saved ->
                        variants.any { it.label == saved.label && it.percentage == saved.percentage }
                    } ?: variants[0]

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(Spacing.medium),
                        ) {
                            Text(
                                stringResource(Res.string.set_ready_exercise_variant),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(4.dp))
                            ExposedDropdownMenuBox(
                                expanded = expanded,
                                onExpandedChange = { expanded = it },
                            ) {
                                OutlinedTextField(
                                    value = selectedVariant.label,
                                    onValueChange = {},
                                    readOnly = true,
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                                    modifier = Modifier
                                        .menuAnchor()
                                        .fillMaxWidth(),
                                    singleLine = true,
                                )
                                ExposedDropdownMenu(
                                    expanded = expanded,
                                    onDismissRequest = { expanded = false },
                                ) {
                                    variants.forEach { variant ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    stringResource(
                                                        Res.string.bodyweight_variant_percent,
                                                        variant.label,
                                                        (variant.percentage * 100).toInt(),
                                                    ),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                )
                                            },
                                            onClick = {
                                                viewModel.selectBodyweightVariant(bodyweightVariantKey, variant)
                                                expanded = false
                                            },
                                        )
                                    }
                                }
                            }
                            if (resolvedBodyWeightKg > 0f) {
                                val effectiveKg = BodyweightVolumeCalculator.effectiveWeight(
                                    bodyWeightKg = resolvedBodyWeightKg,
                                    percentage = selectedVariant.percentage,
                                    externalAddedLoadKg = currentRackLoadAdjustment.externalAddedLoadKg,
                                    counterweightKg = currentRackLoadAdjustment.counterweightKg,
                                )
                                val displayWeight = if (weightUnit == WeightUnit.KG) {
                                    "${com.devil.phoenixproject.util.UnitConverter.formatDecimal(effectiveKg)} ${stringResource(Res.string.label_kg)}"
                                } else {
                                    "${com.devil.phoenixproject.util.UnitConverter.formatDecimal(com.devil.phoenixproject.util.UnitConverter.kgToLb(effectiveKg))} ${stringResource(Res.string.label_lb)}"
                                }
                                val rackLoadContributionSummary = formatRackLoadContributionSummary(
                                    contributions = currentRackLoadAdjustment.loadContributions,
                                    weightUnit = weightUnit,
                                    formatWeight = viewModel::formatWeight,
                                    moreTemplate = stringResource(Res.string.bodyweight_effective_load_more),
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    stringResource(Res.string.bodyweight_effective_load, displayWeight),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                if (rackLoadContributionSummary != null) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        stringResource(
                                            Res.string.bodyweight_effective_load_includes,
                                            rackLoadContributionSummary,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }

            if (isBodyweight && sessionBodyweightState.promptHandled) {
                HandledSessionBodyweightCard(
                    resolvedBodyWeightKg = resolvedBodyWeightKg,
                    weightUnit = weightUnit,
                    onEdit = { openSessionBodyweightEditor() },
                )
                Spacer(Modifier.height(12.dp))
            }

            // Configuration card - matching RestTimerCard style
            // Issue #222: Hide for bodyweight exercises (no cable settings to configure)
            if (!isBodyweight) {
                if (matchingWeightRecommendation != null) {
                    WeightRecommendationCard(
                        recommendation = matchingWeightRecommendation,
                        weightUnit = weightUnit,
                        formatWeight = viewModel::formatWeight,
                        onApply = viewModel::applyWeightRecommendation,
                        onDismiss = viewModel::dismissWeightRecommendation,
                    )
                    Spacer(Modifier.height(12.dp))
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(Spacing.medium),
                        verticalArrangement = Arrangement.spacedBy(Spacing.medium),
                    ) {
                        Text(
                            if (isEchoMode) "ECHO SETTINGS" else "SET CONFIGURATION",
                            style = labelAllCaps.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        if (isEchoMode) {
                            // Echo Level selector - matching RestTimerCard style
                            EchoLevelPillSelector(
                                selectedLevel = setReadyState.echoLevel ?: EchoLevel.HARDER,
                                onLevelChange = { viewModel.updateSetReadyEchoLevel(it) },
                            )

                            // Eccentric Load slider - matching RestTimerCard style
                            EccentricLoadSlider(
                                percent = setReadyState.eccentricLoadPercent ?: 100,
                                onPercentChange = { viewModel.updateSetReadyEccentricLoad(it) },
                            )

                            // Reps adjuster for Echo mode too
                            if (!isAMRAP) {
                                SliderWithButtons(
                                    value = setReadyState.adjustedReps.toFloat(),
                                    onValueChange = { newValue ->
                                        viewModel.updateSetReadyReps(newValue.toInt().coerceIn(1, 50))
                                    },
                                    valueRange = 1f..50f,
                                    step = 1f,
                                    label = stringResource(Res.string.target_reps),
                                    formatValue = { it.toInt().toString() },
                                )
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        stringResource(Res.string.target_reps),
                                        style = MaterialTheme.typography.bodyLarge,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        stringResource(Res.string.label_amrap),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        } else {
                            // Standard mode: Reps -> Weight per cable (aligned with RoutineOverviewScreen & RestTimerCard)
                            if (!isAMRAP) {
                                SliderWithButtons(
                                    value = setReadyState.adjustedReps.toFloat(),
                                    onValueChange = { newValue ->
                                        viewModel.updateSetReadyReps(newValue.toInt().coerceIn(1, 50))
                                    },
                                    valueRange = 1f..50f,
                                    step = 1f,
                                    label = stringResource(Res.string.target_reps),
                                    formatValue = { it.toInt().toString() },
                                )
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        stringResource(Res.string.target_reps),
                                        style = MaterialTheme.typography.bodyLarge,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        stringResource(Res.string.label_amrap),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }

                            // Delta from routine baseline
                            val baselineWeightKg = currentExercise.setWeightsPerCableKg.getOrNull(setReadyState.setIndex)
                                ?: currentExercise.weightPerCableKg
                            val deltaKg = setReadyState.adjustedWeight - baselineWeightKg
                            val deltaText = if (kotlin.math.abs(deltaKg) > 0.01f) {
                                val sign = if (deltaKg > 0) "+" else "-"
                                val absDeltaFormatted = viewModel.formatWeight(kotlin.math.abs(deltaKg), weightUnit)
                                "${sign}$absDeltaFormatted"
                            } else {
                                null
                            }

                            SliderWithButtons(
                                value = setReadyState.adjustedWeight,
                                onValueChange = { newWeight ->
                                    viewModel.updateSetReadyWeight(newWeight.coerceIn(0f, maxWeightKg))
                                },
                                valueRange = 0f..maxWeightKg,
                                step = weightStepKg,
                                label = stringResource(Res.string.rest_weight_per_cable),
                                formatValue = { viewModel.formatWeight(it, weightUnit) },
                                deltaText = deltaText,
                                isDeltaPositive = deltaKg >= 0f,
                                isWeightValue = true,
                            )

                            WeightChangePerRepControl(
                                valueKg = setReadyState.adjustedProgressionKg,
                                weightUnit = weightUnit,
                                kgToDisplay = viewModel::kgToDisplay,
                                displayToKg = viewModel::displayToKg,
                                onValueChangeKg = { viewModel.updateSetReadyProgressionKg(it) },
                                modifier = Modifier.testTag(SetReadyTestTags.PROGRESSION_CONTROL),
                            )
                        }
                    }
                }
            }

            // Issue #671: Exercise history quick view
            ExerciseQuickHistoryCard(
                sessions = recentSessions,
                weightUnit = weightUnit,
                formatWeight = viewModel::formatWeight,
                isBodyweight = isBodyweight,
            )

            EquipmentRackSelectionCard(
                rackItems = rackItems,
                activeRackItemIds = activeRackItemIds,
                behaviorOverrides = runtimeBehaviorOverrides,
                weightUnit = weightUnit,
                formatWeight = viewModel::formatWeight,
                onSelectionChange = viewModel::updateActiveRackSelection,
                onBehaviorOverrideChange = { newOverrides ->
                    runtimeBehaviorOverrides = newOverrides
                    viewModel.updateActiveRackBehaviorOverrides(newOverrides)
                    pendingOverridesToSave = newOverrides
                    showSaveOverridePrompt = true
                },
                onManageRack = { navController.navigate(NavigationRoutes.EquipmentRack.route) },
                // Issue #582: regression tag for Compose UI / screenshot tests that
                // verify the Equipment Rack card is reachable on cable SetReady.
                modifier = Modifier.testTag(SetReadyTestTags.RACK_CARD),
            )

            Spacer(Modifier.height(12.dp))

            if (enableVideoPlayback) {
                ExerciseDemoImage(
                    imageUrls = images.map { it.url },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(96.dp)
                        .clip(MaterialTheme.shapes.small),
                    contentDescription = currentExercise.exercise.displayName,
                )
                Spacer(Modifier.height(12.dp))
            }
            // Issue #582: a trailing `Spacer(Modifier.weight(1f))` was removed here
            // because `Modifier.weight` is not allowed inside a vertically-scrollable
            // Column (Compose throws at composition). The scroll wrapper above keeps
            // the rack card reachable on small portrait screens without forcing it
            // to the bottom; the Scaffold bottomBar still anchors the action row.
            Spacer(Modifier.height(12.dp))
        }
    }

    val parsedSessionBodyWeightKg = parseBodyWeightInputKg(sessionBodyweightInput, weightUnit)
    if (showSessionBodyweightEditor) {
        AlertDialog(
            onDismissRequest = { showSessionBodyweightEditor = false },
            title = { Text(stringResource(Res.string.set_ready_edit_bodyweight)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(Spacing.small),
                ) {
                    Text(stringResource(Res.string.set_ready_bodyweight_dialog_note))
                    OutlinedTextField(
                        value = sessionBodyweightInput,
                        onValueChange = { value ->
                            sessionBodyweightInput = value.filter { it.isDigit() || it == '.' || it == ',' }
                        },
                        label = {
                            val unit = stringResource(
                                if (weightUnit == WeightUnit.KG) Res.string.label_kg else Res.string.label_lb,
                            )
                            Text(stringResource(Res.string.set_ready_bodyweight_unit_label, unit))
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { saveSessionBodyweightToProfile = !saveSessionBodyweightToProfile },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = saveSessionBodyweightToProfile,
                            onCheckedChange = { saveSessionBodyweightToProfile = it },
                        )
                        Text(stringResource(Res.string.set_ready_save_to_profile))
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = parsedSessionBodyWeightKg != null && parsedSessionBodyWeightKg > 0f,
                    onClick = {
                        parsedSessionBodyWeightKg?.let { kg ->
                            viewModel.confirmSessionBodyWeight(
                                weightKg = kg,
                                saveToProfile = saveSessionBodyweightToProfile,
                            )
                        }
                        showSessionBodyweightEditor = false
                    },
                ) {
                    Text(stringResource(Res.string.set_ready_save_for_session))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSessionBodyweightEditor = false }) {
                    Text(stringResource(Res.string.action_cancel))
                }
            },
        )
    }

    val partnerOptionsState = partnerState
    if (showPartnerOptions && partnerOptionsState != null) {
        PartnerOptionsDialog(
            state = partnerOptionsState,
            onChangeOrder = {
                showPartnerOptions = false
                viewModel.partnerSession.changeOrder()
            },
            onDropOut = { participantId ->
                showPartnerOptions = false
                partnerActionTaken = true
                viewModel.partnerSession.dropOut(participantId)
            },
            onEnd = {
                showPartnerOptions = false
                partnerActionTaken = true
                viewModel.partnerSession.endPartnerWorkout()
            },
            onDismiss = { showPartnerOptions = false },
        )
    }

    // Stop confirmation dialog
    if (showStopConfirmation) {
        AlertDialog(
            onDismissRequest = { showStopConfirmation = false },
            title = { Text(stringResource(Res.string.exit_routine_title)) },
            text = { Text(stringResource(Res.string.exit_routine_message)) },
            confirmButton = {
                // lens-navigation-ux-3: read destination BEFORE exitRoutineFlow() clears the origin.
                Button(
                    onClick = {
                        showStopConfirmation = false
                        val dest = viewModel.routineExitDestination()
                        viewModel.exitRoutineFlow()
                        navController.safePopOrNavigate(dest)
                    },
                ) {
                    Text(stringResource(Res.string.action_exit))
                }
            },
            dismissButton = {
                TextButton(onClick = { showStopConfirmation = false }) {
                    Text(stringResource(Res.string.action_cancel))
                }
            },
        )
    }

    if (showSaveOverridePrompt) {
        AlertDialog(
            onDismissRequest = { showSaveOverridePrompt = false },
            title = { Text(stringResource(Res.string.equipment_rack_save_override_title)) },
            text = {
                Text(
                    stringResource(
                        Res.string.equipment_rack_save_override_message,
                        currentExercise.exercise.name,
                    ),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSaveOverridePrompt = false
                        viewModel.saveRackBehaviorOverridesForExercise(
                            setReadyState.exerciseIndex,
                            pendingOverridesToSave,
                        )
                    },
                ) {
                    Text(stringResource(Res.string.equipment_rack_save_override_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveOverridePrompt = false }) {
                    Text(stringResource(Res.string.equipment_rack_save_override_dismiss))
                }
            },
        )
    }
}

@Composable
private fun CurrentBodyweightPromptCard(
    savedBodyWeightKg: Float,
    resolvedBodyWeightKg: Float,
    weightUnit: WeightUnit,
    onConfirmStored: () -> Unit,
    onEdit: () -> Unit,
    onSkip: () -> Unit,
) {
    val hasSavedBodyweight = savedBodyWeightKg > 0f
    val displayBodyweight = (savedBodyWeightKg.takeIf { it > 0f } ?: resolvedBodyWeightKg)
        .takeIf { it > 0f }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(SetReadyTestTags.SESSION_BODYWEIGHT_CARD),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.medium),
            verticalArrangement = Arrangement.spacedBy(Spacing.small),
        ) {
            Text(
                stringResource(Res.string.set_ready_current_bodyweight),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                if (hasSavedBodyweight) {
                    stringResource(Res.string.set_ready_bodyweight_has_saved)
                } else {
                    stringResource(Res.string.set_ready_bodyweight_missing)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (displayBodyweight != null) {
                Text(
                    formatBodyWeightForUnit(displayBodyweight, weightUnit),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.small),
                verticalArrangement = Arrangement.spacedBy(Spacing.small),
            ) {
                if (hasSavedBodyweight) {
                    Button(
                        onClick = onConfirmStored,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(Res.string.set_ready_use_for_session))
                    }
                    TextButton(
                        onClick = onEdit,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(Res.string.action_edit))
                    }
                } else {
                    Button(
                        onClick = onEdit,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(Res.string.set_ready_save_for_session))
                    }
                    TextButton(
                        onClick = onSkip,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(Res.string.set_ready_not_now))
                    }
                }
            }
        }
    }
}

@Composable
private fun HandledSessionBodyweightCard(
    resolvedBodyWeightKg: Float,
    weightUnit: WeightUnit,
    onEdit: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.medium),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(Res.string.set_ready_current_bodyweight),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    if (resolvedBodyWeightKg > 0f) {
                        formatBodyWeightForUnit(resolvedBodyWeightKg, weightUnit)
                    } else {
                        stringResource(Res.string.set_ready_not_set_session)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            TextButton(
                onClick = onEdit,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(Res.string.set_ready_edit_bodyweight))
            }
        }
    }
}

private fun formatBodyWeightNumberForUnit(weightKg: Float, weightUnit: WeightUnit): String {
    val displayValue = when (weightUnit) {
        WeightUnit.KG -> weightKg
        WeightUnit.LB -> UnitConverter.kgToLb(weightKg)
    }
    return UnitConverter.formatDecimal(displayValue)
}

@Composable
private fun formatBodyWeightForUnit(weightKg: Float, weightUnit: WeightUnit): String {
    val suffix = stringResource(
        when (weightUnit) {
            WeightUnit.KG -> Res.string.label_kg
            WeightUnit.LB -> Res.string.label_lb
        },
    )
    return "${formatBodyWeightNumberForUnit(weightKg, weightUnit)} $suffix"
}

private fun parseBodyWeightInputKg(input: String, weightUnit: WeightUnit): Float? {
    val displayValue = input.trim().replace(',', '.').toFloatOrNull() ?: return null
    return when (weightUnit) {
        WeightUnit.KG -> displayValue
        WeightUnit.LB -> UnitConverter.lbToKg(displayValue)
    }
}

/**
 * Test tags used by [SetReadyScreen]. Issue #582 introduced `RACK_CARD` so a
 * Compose UI / screenshot test can assert that the Equipment Rack card stays
 * reachable on a phone-sized portrait screen when a cable exercise is selected.
 *
 * Source-level regression coverage lives in
 * `shared/src/commonTest/.../SetReadyScreenScrollWiringTest.kt`; that test pins
 * this file's structure so the wiring here cannot regress without the unit test
 * failing first.
 */
object SetReadyTestTags {
    /** EquipmentRackSelectionCard root inside SetReadyScreen. Issue #582. */
    const val RACK_CARD: String = "set_ready_rack_card"

    /** Weight Change / Rep control inside cable non-Echo Set Configuration. Issue #604. */
    const val PROGRESSION_CONTROL: String = "set_ready_progression_control"

    /** Current bodyweight prompt card shown once per bodyweight-containing session. Issue #600. */
    const val SESSION_BODYWEIGHT_CARD: String = "set_ready_session_bodyweight_card"
}
