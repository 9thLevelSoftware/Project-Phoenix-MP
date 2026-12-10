package com.devil.phoenixproject.presentation.screen

import com.devil.phoenixproject.presentation.components.rememberWorkoutProgress
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.presentation.components.SessionHeartRateCard
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.PersonalRecordRepository
import com.devil.phoenixproject.domain.model.BodyweightVariantOption
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RackLoadAdjustment
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.UserPreferences
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.model.generateUUID
import com.devil.phoenixproject.domain.usecase.BodyweightVolumeCalculator
import com.devil.phoenixproject.presentation.components.AutoStopOverlay
import com.devil.phoenixproject.presentation.components.ClearExerciseLabelDialog
import com.devil.phoenixproject.presentation.components.ExerciseNavigator
import com.devil.phoenixproject.presentation.components.ExercisePickerDialog
import com.devil.phoenixproject.presentation.components.ExerciseSwapControl
import com.devil.phoenixproject.presentation.components.ExerciseSwapSheet
import com.devil.phoenixproject.presentation.components.MiniExercisePickerDialog
import com.devil.phoenixproject.presentation.components.RepQualityIndicator
import com.devil.phoenixproject.presentation.components.StartGateLabel
import com.devil.phoenixproject.presentation.components.WorkoutStartGateNotice
import com.devil.phoenixproject.presentation.components.formatRackLoadContributionSummary
import com.devil.phoenixproject.presentation.components.toStartGatePresentation
import com.devil.phoenixproject.presentation.manager.MachineTeardownState
import com.devil.phoenixproject.presentation.manager.RestActionIdentity
import com.devil.phoenixproject.presentation.manager.actionIdentity
import com.devil.phoenixproject.presentation.routine.buildDefaultRoutineExerciseForEditor
import com.devil.phoenixproject.presentation.theme.phoenixStructuralContainerColor
import com.devil.phoenixproject.presentation.theme.phoenixStructuralContentColor
import com.devil.phoenixproject.presentation.util.DurationFormatter
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.ui.theme.ExpressiveMotion
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.util.CommandLimits
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.action_skip
import projectphoenix.shared.generated.resources.action_tag
import projectphoenix.shared.generated.resources.add_exercise
import projectphoenix.shared.generated.resources.add_to_workout
import projectphoenix.shared.generated.resources.bodyweight_effective_load
import projectphoenix.shared.generated.resources.bodyweight_effective_load_includes
import projectphoenix.shared.generated.resources.bodyweight_effective_load_more
import projectphoenix.shared.generated.resources.bodyweight_no_weight_volume
import projectphoenix.shared.generated.resources.bodyweight_reps_completed
import projectphoenix.shared.generated.resources.bodyweight_reps_title
import projectphoenix.shared.generated.resources.bodyweight_set_progress
import projectphoenix.shared.generated.resources.bodyweight_variant
import projectphoenix.shared.generated.resources.bodyweight_variant_percent
import projectphoenix.shared.generated.resources.bodyweight_volume
import projectphoenix.shared.generated.resources.cd_connection_lost
import projectphoenix.shared.generated.resources.cd_start_new_workout
import projectphoenix.shared.generated.resources.cd_workout_completed
import projectphoenix.shared.generated.resources.cd_workout_error
import projectphoenix.shared.generated.resources.reconnect
import projectphoenix.shared.generated.resources.save_set
import projectphoenix.shared.generated.resources.tag_lift_message
import projectphoenix.shared.generated.resources.tag_lift_title
import projectphoenix.shared.generated.resources.workout_teardown_finishing

/**
 * Active-workout surface. Production and previews both pass [WorkoutUiState] and [WorkoutActions].
 *
 * @param state Consolidated UI state
 * @param actions Callback interface for UI events
 * @param exerciseRepository Repository for loading exercise details/images
 */
@Suppress("SENSELESS_COMPARISON") // Smart-cast helpers
@Composable
fun WorkoutTab(
    state: WorkoutUiState,
    actions: WorkoutActions,
    exerciseRepository: ExerciseRepository,
    modifier: Modifier = Modifier,
    // Issue #1018: editor-pair dependencies for the session-only Add Exercise flow on the
    // terminal routine summary. Defaults keep PreviewWorkoutTab compiling unchanged; the
    // button stays hidden while these are null or the summary is non-terminal.
    personalRecordRepository: PersonalRecordRepository? = null,
    userPreferences: UserPreferences? = null,
    // Issue #1227: TOKEN -> LABEL custom-equipment overlay for the picker dialogs. The host
    // passes the active profile's overlay; the empty default is for previews/tests only.
    customEquipmentOverlay: Map<String, String> = emptyMap(),
    hrmBleManager: HrmBleManager? = null,
    workoutRepository: WorkoutRepository? = null,
) {
    val connectionState = state.connectionState
    val workoutState = state.workoutState
    val currentMetric = state.currentMetric
    val currentHeuristicKgMax = state.currentHeuristicKgMax
    val workoutParameters = state.workoutParameters
    val repCount = state.repCount
    val repRanges = state.repRanges
    val autoStopState = state.autoStopState
    val weightUnit = state.weightUnit
    val enableVideoPlayback = state.enableVideoPlayback
    val machineTeardownState = state.machineTeardownState
    val loadedRoutine = state.loadedRoutine
    val currentExerciseIndex = state.currentExerciseIndex
    val currentSetIndex = state.currentSetIndex
    val skippedExercises = state.skippedExercises
    val completedExercises = state.completedExercises
    val autoplayEnabled = state.autoplayEnabled
    val summaryCountdownSeconds = state.summaryCountdownSeconds
    val onJumpToExercise = actions::onJumpToExercise
    val canGoBack = state.canGoBack
    val canSkipForward = state.canSkipForward
    val kgToDisplay = actions::kgToDisplay
    val displayToKg = actions::displayToKg
    val formatWeight = actions::formatWeight
    val onScan = actions::onScan
    val onRetryWorkoutTeardown = actions::onRetryWorkoutTeardown
    val onReconnectWorkoutTeardown = actions::onReconnectWorkoutTeardown
    val onStopWorkout = actions::onStopWorkout
    val onSkipRest = { actions.onSkipRest() }
    val onSkipRestWithIdentity: (RestActionIdentity) -> Unit = { identity -> actions.onSkipRest(identity) }
    val onAcceptDropSet = actions::onAcceptDropSet
    val onDeclineDropSet = actions::onDeclineDropSet
    val onExtendRest = actions::onExtendRest
    val onToggleRestPause = actions::onToggleRestPause
    val onResetRest = actions::onResetRest
    val onSkipCountdown = actions::onSkipCountdown
    val onProceedFromSummary = actions::onProceedFromSummary
    val onRpeLogged = actions::onRpeLogged
    val onResetForNewWorkout = actions::onResetForNewWorkout
    val onStartNextExercise = actions::onStartNextExercise
    val onUpdateParameters = actions::onUpdateParameters
    val onUpdateRackSelection = actions::onUpdateRackSelection
    val onUpdateRackBehaviorOverrides = actions::onUpdateRackBehaviorOverrides
    val loadBaselineA = state.loadBaselineA
    val loadBaselineB = state.loadBaselineB
    val timedExerciseRemainingSeconds = state.timedExerciseRemainingSeconds
    val isCurrentExerciseBodyweight = state.isCurrentExerciseBodyweight
    val latestRepQualityScore = state.latestRepQualityScore
    val latestBiomechanicsResult = state.latestBiomechanicsResult
    val onTagJustLiftSessionExercise = actions::onTagJustLiftSessionExercise
    val onClearJustLiftSessionExercise = actions::onClearJustLiftSessionExercise
    val motionStartHoldProgress = state.motionStartHoldProgress
    val isRestPaused = state.isRestPaused
    val justLiftRestCountdown = state.justLiftRestCountdown
    val isExerciseTimerPaused = state.isExerciseTimerPaused
    val onPauseExerciseTimer = actions::onPauseExerciseTimer
    val onResumeExerciseTimer = actions::onResumeExerciseTimer
    val onResetExerciseTimer = actions::onResetExerciseTimer
    val onConfirmBodyweightSetResult = actions::onConfirmBodyweightSetResult
    val vbtEnabled = state.vbtEnabled
    val velocityLossThresholdPercent = state.velocityLossThresholdPercent
    val weightStepKg = state.weightStepKg
    val rackLoadAdjustment = state.rackLoadAdjustment
    val currentWarmupSetIndex = state.currentWarmupSetIndex
    val restTransitionPlan = state.restTransitionPlan
    val rackItems = state.rackItems
    val activeRackItemIds = state.activeRackItemIds
    val activeRackBehaviorOverrides = state.activeRackBehaviorOverrides
    val recentJustLiftExerciseIds = state.recentJustLiftExerciseIds

    // Note: HapticFeedbackEffect is now global in EnhancedMainScreen
    // No need for local haptic effect here

    // Gradient backgrounds

    val setNeedsMachine = if (workoutState is WorkoutState.Resting) {
        workoutState.nextExerciseIndex?.let { loadedRoutine?.exercises?.getOrNull(it) }?.exercise?.isBodyweight != true
    } else {
        !isCurrentExerciseBodyweight
    }

    // What's left of a loaded routine. While resting, count from the set that comes next:
    // Resting.currentSet is its 0-based index and nextExerciseIndex its exercise.
    val restingState = workoutState as? WorkoutState.Resting
    val progressExerciseIndex = restingState?.nextExerciseIndex ?: currentExerciseIndex
    val movingToAnotherExercise = restingState != null && progressExerciseIndex != currentExerciseIndex
    // Moving within a superset (A1 -> B1) is not finishing A; the calculator counts rounds.
    val currentSupersetId = loadedRoutine?.exercises?.getOrNull(currentExerciseIndex)?.supersetId
    val nextSupersetId = loadedRoutine?.exercises?.getOrNull(progressExerciseIndex)?.supersetId
    val leavingExercise = movingToAnotherExercise && (currentSupersetId == null || currentSupersetId != nextSupersetId)
    val workoutProgress = rememberWorkoutProgress(
        routine = loadedRoutine,
        exerciseIndex = progressExerciseIndex,
        setIndex = restingState?.currentSet ?: currentSetIndex,
        completedExercises = if (leavingExercise) completedExercises + currentExerciseIndex else completedExercises,
        skippedExercises = skippedExercises,
        // Resting before an exercise's first set: its warm-ups (if any) still come first.
        warmupSetIndex = when {
            restingState == null -> currentWarmupSetIndex
            movingToAnotherExercise && restingState.currentSet == 0 -> 0
            else -> -1
        },
        estimateSeconds = actions::estimateRemainingSeconds,
    )

    // HUD LAYOUT FOR ACTIVE WORKOUT
    if (workoutState is WorkoutState.Active && machineReadyFor(setNeedsMachine, connectionState)) {
        Box(modifier = modifier) {
            WorkoutHud(
                metric = currentMetric,
                workoutParameters = workoutParameters,
                repCount = repCount,
                repRanges = repRanges,
                weightUnit = weightUnit,
                connectionState = connectionState,
                exerciseRepository = exerciseRepository,
                loadedRoutine = loadedRoutine,
                currentExerciseIndex = currentExerciseIndex,
                currentSetIndex = currentSetIndex,
                enableVideoPlayback = enableVideoPlayback,
                onStopWorkout = onStopWorkout,
                formatWeight = formatWeight,
                kgToDisplay = kgToDisplay,
                currentHeuristicKgMax = currentHeuristicKgMax,
                loadBaselineA = loadBaselineA,
                loadBaselineB = loadBaselineB,
                timedExerciseRemainingSeconds = timedExerciseRemainingSeconds,
                isCurrentExerciseBodyweight = isCurrentExerciseBodyweight,
                latestBiomechanicsResult = latestBiomechanicsResult,
                isExerciseTimerPaused = isExerciseTimerPaused,
                onPauseExerciseTimer = onPauseExerciseTimer,
                onResumeExerciseTimer = onResumeExerciseTimer,
                onResetExerciseTimer = onResetExerciseTimer,
                vbtEnabled = vbtEnabled,
                velocityLossThresholdPercent = velocityLossThresholdPercent,
                rackLoadAdjustment = rackLoadAdjustment,
                currentWarmupSetIndex = currentWarmupSetIndex,
                autoStopState = autoStopState,
                workoutProgress = workoutProgress,
                modifier = Modifier.fillMaxSize(),
            )

            // Rep Quality Score overlay (Phoenix+ tier only, passed as null for Free)
            RepQualityIndicator(latestRepQualityScore = latestRepQualityScore)
        }
        return
    }

    val hostsPinnedFooterCard = state.hostsPinnedFooterCard
    // Show "Workout Paused" card when connection is lost during an active workout (Issue #42)
    // Note: SetSummary is excluded because the summary screen doesn't need connection
    // and should remain fully visible to show workout results and save to history
    val isWorkoutInProgress = workoutState is WorkoutState.Active ||
        workoutState is WorkoutState.Countdown ||
        workoutState is WorkoutState.Resting
    val isDisconnected = connectionState is ConnectionState.Disconnected ||
        connectionState is ConnectionState.Error
    // A pinned-footer card puts these at the top of its scrolling body, so they never push its footer off screen.
    val notices: @Composable ColumnScope.() -> Unit = {
        WorkoutStartGateNotice(
            state = machineTeardownState,
            onRetry = onRetryWorkoutTeardown,
            onReconnect = onReconnectWorkoutTeardown,
        )
        if (isWorkoutInProgress && isDisconnected && setNeedsMachine) {
            WorkoutPausedCard(
                onScan = onScan,
                repCount = repCount,
            )
        }
    }
    val exerciseNavigator: @Composable ColumnScope.() -> Unit = {
        // Only during states where navigation makes sense (not during an active set)
        if (loadedRoutine != null &&
            loadedRoutine.exercises.size > 1 &&
            workoutState !is WorkoutState.Active
        ) {
            Spacer(modifier = Modifier.height(Spacing.medium))
            ExerciseNavigator(
                currentIndex = currentExerciseIndex,
                exerciseNames = loadedRoutine.exercises.map { it.exercise.name },
                skippedIndices = skippedExercises,
                completedIndices = completedExercises,
                onNavigateToExercise = onJumpToExercise,
                canGoBack = canGoBack,
                canSkipForward = canSkipForward,
            )
        }
    }
    val scrollState = rememberScrollState()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        // Center content column
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    top = 0.dp,
                    bottom = 8.dp, // Small additional padding for visual breathing room
                )
                .then(if (hostsPinnedFooterCard) Modifier else Modifier.verticalScroll(scrollState)),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!hostsPinnedFooterCard) notices()

            if (connectionState is ConnectionState.Connected || workoutState is WorkoutState.Completed) {
                when (workoutState) {
                    is WorkoutState.Error -> {
                        ErrorCard(message = workoutState.message)
                    }

                    is WorkoutState.Completed -> {
                        CompletedCard(
                            loadedRoutine = loadedRoutine,
                            currentExerciseIndex = currentExerciseIndex,
                            onStartNextExercise = onStartNextExercise,
                            onResetForNewWorkout = onResetForNewWorkout,
                            machineTeardownState = machineTeardownState,
                            hrmBleManager = hrmBleManager,
                            workoutRepository = workoutRepository,
                        )
                    }

                    else -> {}
                }
            }

            when (workoutState) {
                is WorkoutState.Countdown -> {
                    if (!workoutParameters.isJustLift) {
                        val currentExercise = loadedRoutine?.exercises?.getOrNull(currentExerciseIndex)
                        val nextWeightPerCable = workoutParameters.weightPerCableKg
                        CountdownCard(
                            countdownSecondsRemaining = workoutState.secondsRemaining,
                            nextExerciseName = currentExercise?.exercise?.name ?: "Exercise",
                            nextExerciseWeight = nextWeightPerCable,
                            nextExerciseReps = workoutParameters.reps,
                            isNextSetAmrap = workoutParameters.isAMRAP,
                            nextExerciseMode = workoutParameters.programMode.displayName,
                            currentExerciseIndex = if (loadedRoutine != null) currentExerciseIndex else null,
                            totalExercises = loadedRoutine?.exercises?.size,
                            formatWeight = { weight -> formatWeight(weight, weightUnit) },
                            echoLevel = workoutParameters.echoLevel.takeIf { workoutParameters.isEchoMode },
                            eccentricLoadPercent = workoutParameters.eccentricLoad.percentage.takeIf { workoutParameters.isEchoMode },
                            onSkipCountdown = onSkipCountdown,
                            onEndWorkout = onStopWorkout,
                            modifier = Modifier.weight(1f),
                            motionStartHoldProgress = motionStartHoldProgress,
                            notices = notices,
                            scrollContent = exerciseNavigator,
                        )
                    }
                }

                is WorkoutState.BodyweightRepEntry -> {
                    BodyweightRepEntryDialog(
                        entry = workoutState,
                        weightUnit = weightUnit,
                        formatWeight = formatWeight,
                        rackLoadAdjustment = rackLoadAdjustment,
                        onConfirm = onConfirmBodyweightSetResult,
                    )
                }

                is WorkoutState.SetSummary -> {
                    val summarySessionId = workoutState.sessionId
                    var showExerciseTagPicker by remember(summarySessionId) { mutableStateOf(false) }
                    // #972: destructive confirm for clearing a Just Lift label from the live
                    // summary. Same dialog component and copy as the History card.
                    var showClearLabelConfirm by remember(summarySessionId) { mutableStateOf(false) }
                    // One-time "tag this lift?" prompt shown when the user tries to dismiss an
                    // untagged Just Lift set that has real reps. Once the user decides (tag or
                    // skip) for this summary, the decision sticks so we never re-prompt (no nag).
                    var showTagPrompt by remember(summarySessionId) { mutableStateOf(false) }
                    var tagPromptResolved by remember(summarySessionId) { mutableStateOf(false) }
                    // Issue #1018: session-only Add Exercise flow on the terminal routine
                    // summary. holdAutoContinue is remembered per summary and survives dialog
                    // dismissal — dismissing the picker/sheet must never restart either
                    // countdown (a restarted countdown could complete the routine out from
                    // under the user).
                    var holdAutoContinue by remember(summarySessionId) { mutableStateOf(false) }
                    var showAddExercisePicker by remember(summarySessionId) { mutableStateOf(false) }
                    var addExerciseToConfig by remember(summarySessionId) { mutableStateOf<RoutineExercise?>(null) }
                    // Entry point: terminal session predicate + the editor pair's dependencies.
                    // This live card is never history, so no history check is needed here.
                    val canAddExercise = state.isTerminalRoutineSummary &&
                        personalRecordRepository != null &&
                        userPreferences != null
                    val scope = rememberCoroutineScope()

                    // Only offer the prompt for an untagged Just Lift set with real reps.
                    val shouldOfferTagPrompt = workoutParameters.isJustLift &&
                        summarySessionId != null &&
                        workoutState.taggedExerciseName == null &&
                        workoutState.repCount > 0

                    // Compute contextual button label
                    val buttonLabel = run {
                        val routine = loadedRoutine
                        if (routine == null) {
                            "Done" // Just Lift / Single Exercise
                        } else {
                            val currentExercise = routine.exercises.getOrNull(currentExerciseIndex)
                            val isLastSetOfExercise = currentExercise != null &&
                                currentSetIndex >= currentExercise.setReps.size - 1

                            when {
                                // Issue #1018: terminal is the session query
                                // (state.isTerminalRoutineSummary = getNextStep == null / cached
                                // successor == null), not list position — a routine ending in a
                                // superset is terminal before its last flat-list entry.
                                isLastSetOfExercise && state.isTerminalRoutineSummary -> "Complete Routine"
                                isLastSetOfExercise -> "Next Exercise"
                                else -> "Next Set"
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        SetSummaryCard(
                            summary = workoutState,
                            workoutMode = workoutParameters.programMode.displayName,
                            weightUnit = weightUnit,
                            kgToDisplay = kgToDisplay,
                            hrmBleManager = hrmBleManager,
                            workoutRepository = workoutRepository,
                            onContinue = {
                                // Intercept dismissal once to nudge tagging of an untagged
                                // Just Lift set. If the user already decided, or the set isn't a
                                // taggable Just Lift set, proceed exactly as before.
                                if (shouldOfferTagPrompt && !tagPromptResolved) {
                                    showTagPrompt = true
                                } else {
                                    onProceedFromSummary()
                                }
                            },
                            onAutoContinue = onProceedFromSummary,
                            autoplayEnabled = autoplayEnabled,
                            summaryCountdownSeconds = summaryCountdownSeconds,
                            onRpeLogged = onRpeLogged,
                            isJustLiftTaggingEnabled = workoutParameters.isJustLift && summarySessionId != null,
                            taggedExerciseName = workoutState.taggedExerciseName,
                            onTagExerciseClick = { showExerciseTagPicker = true },
                            // #972: Clear sits beside Change on an already tagged set. It does
                            // not touch tagPromptResolved: the one-time "tag this lift?" nudge
                            // must not re-open after a clear.
                            onClearExerciseLabel = if (workoutState.taggedExerciseName != null) {
                                { showClearLabelConfirm = true }
                            } else {
                                null
                            },
                            buttonLabel = buttonLabel,
                            // Issue #1018: Add Exercise above Complete Routine. The tap cancels
                            // the manager auto-advance and sets the Compose countdown hold
                            // BEFORE the picker opens.
                            onAddExercise = if (canAddExercise) {
                                {
                                    actions.onCancelSummaryAutoAdvance()
                                    holdAutoContinue = true
                                    showAddExercisePicker = true
                                }
                            } else {
                                null
                            },
                            addExerciseLabel = stringResource(Res.string.add_exercise),
                            holdAutoContinue = holdAutoContinue,
                            // Issue #1226: the terminal routine summary is held — the Compose
                            // auto-continue countdown (scheduler #3 of 3) must be inert there.
                            isTerminalSummary = state.isTerminalRoutineSummary,
                            notices = notices,
                            scrollContent = exerciseNavigator,
                        )

                        if (showExerciseTagPicker && summarySessionId != null) {
                            MiniExercisePickerDialog(
                                exerciseRepository = exerciseRepository,
                                recentExerciseIds = recentJustLiftExerciseIds,
                                customEquipmentOverlay = customEquipmentOverlay,
                                onDismiss = { showExerciseTagPicker = false },
                                onExerciseSelected = { exercise ->
                                    showExerciseTagPicker = false
                                    scope.launch {
                                        try {
                                            onTagJustLiftSessionExercise(
                                                summarySessionId,
                                                exercise,
                                                workoutState.isAmrap,
                                            )
                                        } catch (e: Exception) {
                                            co.touchlab.kermit.Logger.e("WorkoutTab") { "Failed to tag JustLift session: ${e.message}" }
                                        }
                                    }
                                },
                            )
                        }

                        // #972: one destructive confirm shared with the History card —
                        // ClearExerciseLabelDialog owns the copy and confirm contract.
                        // The manager clears the label (SQL NULL) and the in-memory
                        // summary name, so this section returns to the untagged prompt.
                        if (showClearLabelConfirm && summarySessionId != null) {
                            ClearExerciseLabelDialog(
                                onConfirm = {
                                    showClearLabelConfirm = false
                                    scope.launch {
                                        try {
                                            onClearJustLiftSessionExercise(summarySessionId)
                                        } catch (e: Exception) {
                                            co.touchlab.kermit.Logger.e("WorkoutTab") { "Failed to clear Just Lift label: ${e.message}" }
                                        }
                                    }
                                },
                                onDismiss = { showClearLabelConfirm = false },
                            )
                        }

                        // One-time nudge to tag an untagged Just Lift set before dismissal.
                        // "Tag" opens the existing exercise picker; "Skip" (or dismiss) proceeds
                        // exactly as the original Done button did. Either choice resolves the
                        // prompt so the next Done press never re-prompts.
                        if (showTagPrompt && summarySessionId != null) {
                            AlertDialog(
                                onDismissRequest = {
                                    // Scrim/back cancels the prompt and stays on the
                                    // summary - it does NOT auto-advance (an accidental
                                    // outside-tap shouldn't dismiss the workout). Resolve
                                    // so the next Done press won't re-prompt.
                                    showTagPrompt = false
                                    tagPromptResolved = true
                                },
                                title = { Text(stringResource(Res.string.tag_lift_title)) },
                                text = { Text(stringResource(Res.string.tag_lift_message)) },
                                confirmButton = {
                                    TextButton(
                                        onClick = {
                                            tagPromptResolved = true
                                            showTagPrompt = false
                                            showExerciseTagPicker = true
                                        },
                                    ) {
                                        Text(stringResource(Res.string.action_tag))
                                    }
                                },
                                dismissButton = {
                                    // Explicit Skip proceeds (honors the original Done tap).
                                    TextButton(
                                        onClick = {
                                            showTagPrompt = false
                                            tagPromptResolved = true
                                            onProceedFromSummary()
                                        },
                                    ) {
                                        Text(stringResource(Res.string.action_skip))
                                    }
                                },
                            )
                        }

                        // Issue #1018: the signed-off add flow reuses the routine editor's
                        // ExercisePickerDialog + ExerciseEditBottomSheet pair unchanged except
                        // for the caller-provided "Add to Workout" commit copy. Dismissing
                        // either dialog leaves the routine and the auto-continue hold in place.
                        if (showAddExercisePicker && canAddExercise) {
                            ExercisePickerDialog(
                                showDialog = true,
                                customEquipmentOverlay = customEquipmentOverlay,
                                onDismiss = { showAddExercisePicker = false },
                                onExerciseSelected = { selectedExercise ->
                                    val prefs = userPreferences
                                    addExerciseToConfig = if (prefs != null) {
                                        buildDefaultRoutineExerciseForEditor(
                                            id = generateUUID(),
                                            selectedExercise = selectedExercise,
                                            orderIndex = loadedRoutine?.exercises?.size ?: 0,
                                            supersetId = null,
                                            userPreferences = prefs,
                                        )
                                    } else {
                                        null
                                    }
                                    showAddExercisePicker = false
                                },
                                exerciseRepository = exerciseRepository,
                                enableVideoPlayback = false,
                                // Issue #1358 round-4 P1: attach follows the Exercise
                                // Demos preference (same value already collected for
                                // ExerciseEditBottomSheet below), decoupled from the
                                // picker's list-thumbnail suppression above.
                                enablePhotoAttach = enableVideoPlayback,
                            )
                        }

                        addExerciseToConfig?.let { exerciseToAppend ->
                            val prefs = userPreferences
                            val prRepo = personalRecordRepository
                            if (prefs != null && prRepo != null) {
                                ExerciseEditBottomSheet(
                                    exercise = exerciseToAppend,
                                    weightUnit = weightUnit,
                                    enableVideoPlayback = enableVideoPlayback,
                                    kgToDisplay = kgToDisplay,
                                    displayToKg = displayToKg,
                                    exerciseRepository = exerciseRepository,
                                    personalRecordRepository = prRepo,
                                    formatWeight = formatWeight,
                                    rackItems = rackItems,
                                    weightStepOverride = prefs.effectiveWeightIncrementKg,
                                    planningMaxWeightPerCableKg = CommandLimits.planningMaxWeightPerCableKg(
                                        prefs.lastConnectedModel,
                                    ),
                                    onSave = { configuredExercise ->
                                        // Session-only append + cached-successor rebind inside
                                        // the manager. Never updateExercises / saveRoutine /
                                        // updateRoutine — the saved routine template is not
                                        // written, and no auto-proceed: the summary stays so the
                                        // Next Exercise label is visible.
                                        actions.onAppendExerciseToActiveSession(configuredExercise)
                                        addExerciseToConfig = null
                                    },
                                    onDismiss = {
                                        // Dismiss keeps the routine and the hold in place.
                                        addExerciseToConfig = null
                                    },
                                    buttonText = stringResource(Res.string.add_to_workout),
                                )
                            }
                        }
                    }
                }

                is WorkoutState.Resting -> {
                    // Issue #222: a bodyweight next exercise has no config card. An unknown next
                    // exercise keeps the config card for the parameters the engine published.
                    val nextExercise = workoutState.nextExerciseIndex?.let { loadedRoutine?.exercises?.getOrNull(it) }
                    // Swap the upcoming exercise to an alternate before its set starts.
                    var showSwapSheet by remember(workoutState.nextExerciseIndex) { mutableStateOf(false) }
                    val swapIndex = workoutState.nextExerciseIndex
                    fun closeSwapSheet() {
                        showSwapSheet = false
                    }
                    // While the picker is open, rest autoplay waits at 0 instead of starting the
                    // prescribed set mid-choice; closing it (or leaving rest) releases the hold.
                    if (showSwapSheet) {
                        DisposableEffect(Unit) {
                            actions.onSwapPickerOpenChanged(true)
                            onDispose { actions.onSwapPickerOpenChanged(false) }
                        }
                    }
                    if (showSwapSheet && nextExercise != null && swapIndex != null) {
                        ExerciseSwapSheet(
                            routineExercise = nextExercise,
                            exerciseRepository = exerciseRepository,
                            onSwap = { replacement ->
                                // A refused swap keeps the sheet open: nothing changed.
                                if (actions.onSwapExercise(swapIndex, replacement)) closeSwapSheet()
                            },
                            onDismiss = { closeSwapSheet() },
                        )
                    }
                    val isNextBodyweight = nextExercise?.exercise?.isBodyweight == true
                    val showNextProgression = !isNextBodyweight && workoutParameters.programMode != ProgramMode.Echo

                    RestTimerCard(
                        restSecondsRemaining = workoutState.restSecondsRemaining,
                        nextExerciseName = workoutState.nextExerciseName,
                        isLastExercise = workoutState.isLastExercise,
                        currentSet = workoutState.currentSet,
                        totalSets = workoutState.totalSets,
                        nextExerciseWeight = workoutParameters.weightPerCableKg,
                        nextExerciseReps = workoutParameters.reps,
                        isNextSetAmrap = workoutParameters.isAMRAP,
                        nextExerciseProgressionKg = if (showNextProgression) workoutParameters.progressionRegressionKg else null,
                        nextExerciseMode = workoutParameters.programMode.displayName,
                        rackItems = rackItems,
                        activeRackItemIds = activeRackItemIds,
                        behaviorOverrides = activeRackBehaviorOverrides,
                        onRackSelectionChange = onUpdateRackSelection,
                        onRackBehaviorOverrideChange = onUpdateRackBehaviorOverrides,
                        currentExerciseIndex = if (loadedRoutine != null) currentExerciseIndex else null,
                        totalExercises = loadedRoutine?.exercises?.size,
                        workoutProgress = workoutProgress,
                        weightUnit = weightUnit,
                        formatWeightWithUnit = formatWeight,
                        weightStepKg = weightStepKg, // Issue #266/#410
                        // KD-9: rest-screen weight slider is bounded by the connected trainer.
                        maxWeightPerCableKg = CommandLimits.maxWeightPerCableKg(
                            (connectionState as? ConnectionState.Connected)?.hardwareModel,
                        ),
                        isSupersetTransition = workoutState.isSupersetTransition,
                        supersetLabel = workoutState.supersetLabel,
                        isRestPaused = isRestPaused,
                        dropSetOffer = dropSetOfferUiState(
                            plan = restTransitionPlan,
                            teardown = machineTeardownState,
                            exerciseDisplayName = workoutState.nextExerciseName,
                            failedSetNumber = workoutState.currentSet,
                            failedConfiguredWeightPerCableKg = workoutParameters.lastUsedWeightKg
                                ?: workoutParameters.weightPerCableKg,
                            minimumWeightPerCableKg = 0f,
                        ),
                        onAcceptDropSet = onAcceptDropSet,
                        onDeclineDropSet = onDeclineDropSet,
                        onSkipRest = {
                            val identity = restTransitionPlan?.actionIdentity()
                            if (identity != null) {
                                onSkipRestWithIdentity(identity)
                            } else {
                                onSkipRest()
                            }
                        },
                        onExtendRest = onExtendRest,
                        onToggleRestPause = onToggleRestPause,
                        onResetRest = onResetRest,
                        onEndWorkout = onStopWorkout,
                        onUpdateReps = { newReps ->
                            onUpdateParameters(workoutParameters.copy(reps = newReps))
                        },
                        onUpdateWeight = { newWeight ->
                            onUpdateParameters(workoutParameters.copy(weightPerCableKg = newWeight))
                        },
                        onUpdateProgressionKg = { newValueKg ->
                            onUpdateParameters(workoutParameters.copy(progressionRegressionKg = newValueKg))
                        },
                        kgToDisplay = kgToDisplay,
                        displayToKg = displayToKg,
                        // Echo mode specific
                        programMode = workoutParameters.programMode,
                        echoLevel = workoutParameters.echoLevel,
                        eccentricLoadPercent = workoutParameters.eccentricLoad.percentage,
                        onUpdateEchoLevel = { newLevel ->
                            onUpdateParameters(workoutParameters.copy(echoLevel = newLevel))
                        },
                        onUpdateEccentricLoad = { newPercent ->
                            // Snap to nearest EccentricLoad enum value (0-150 range)
                            val newLoad = com.devil.phoenixproject.domain.model.EccentricLoad.entries
                                .minByOrNull { kotlin.math.abs(it.percentage - newPercent) }
                                ?: com.devil.phoenixproject.domain.model.EccentricLoad.LOAD_100
                            onUpdateParameters(workoutParameters.copy(eccentricLoad = newLoad))
                        },
                        isNextExerciseBodyweight = isNextBodyweight,
                        swapControl = if (
                            nextExercise != null && swapIndex != null && swapIndex !in completedExercises &&
                            actions.canSwapExercise(swapIndex)
                        ) {
                            {
                                ExerciseSwapControl(
                                    routineExercise = nextExercise,
                                    onClick = {
                                        // Hold rest autoplay before the sheet even composes.
                                        actions.onSwapPickerOpenChanged(true)
                                        showSwapSheet = true
                                    },
                                )
                            }
                        } else {
                            null
                        },
                        modifier = Modifier.weight(1f),
                        notices = notices,
                        scrollContent = exerciseNavigator,
                    )
                }

                else -> {}
            }

            if (!hostsPinnedFooterCard) exerciseNavigator()
        }

        // --- FLOATING OVERLAYS ---
        // Auto-stop overlay - floats at bottom when active (Just Lift / AMRAP)
        if (workoutState is WorkoutState.Active) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 32.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                AutoStopOverlay(
                    autoStopState = autoStopState,
                    isJustLift = workoutParameters.isJustLift,
                )
            }
        }

        // Issue #113: Just Lift rest countdown overlay - informational egg timer between sets
        // Shown in Idle state when the engine is counting down rest. Does not block auto-start;
        // if the user grabs handles the timer is canceled by ActiveSessionEngine.
        if (workoutState is WorkoutState.Idle && justLiftRestCountdown != null && justLiftRestCountdown > 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                JustLiftRestTimerBadge(secondsRemaining = justLiftRestCountdown)
            }
        }
    }
}

/**
 * Compact rest timer badge for Just Lift mode (Issue #113).
 *
 * Displayed as a non-blocking pill at the top of the screen during Idle state.
 * Purely informational — the workout stays in Idle and auto-start detection is active.
 * The timer is canceled when the user grabs the handles.
 */
@Composable
private fun JustLiftRestTimerBadge(secondsRemaining: Int) {
    val timeText = DurationFormatter.formatJustLiftRestClock(secondsRemaining.toLong() * 1000L)

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        tonalElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Timer,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = timeText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

/**
 * Error Card - shown when workout fails
 */
@Composable
private fun ErrorCard(message: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        shape = MaterialTheme.shapes.medium,
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.medium),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.small),
        ) {
            Icon(
                Icons.Default.Warning,
                contentDescription = stringResource(Res.string.cd_workout_error),
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(48.dp),
            )
            Text(
                "Workout Failed to Start",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onErrorContainer,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(Spacing.small))
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(Spacing.small))
            Text(
                "Returning to previous screen...",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Countdown, Rest and the set summary keep their primary action in a footer under a bounded,
 * scrolling body; every other state scrolls the whole tab.
 */
internal val WorkoutUiState.hostsPinnedFooterCard: Boolean
    get() = workoutState is WorkoutState.Resting ||
        workoutState is WorkoutState.SetSummary ||
        (workoutState is WorkoutState.Countdown && !workoutParameters.isJustLift)

/**
 * Workout Paused Card - shown when connection is lost during an active workout (Issue #42)
 * Displays workout progress and prompts user to reconnect
 */
@Composable
private fun WorkoutPausedCard(onScan: () -> Unit, repCount: RepCount) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        shape = MaterialTheme.shapes.medium,
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.medium),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.small),
        ) {
            Icon(
                Icons.Default.BluetoothDisabled,
                contentDescription = stringResource(Res.string.cd_connection_lost),
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(48.dp),
            )
            Text(
                "Workout Paused",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "Connection to trainer lost",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                textAlign = TextAlign.Center,
            )
            Button(
                onClick = onScan,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                ),
            ) {
                Icon(
                    Icons.Default.Bluetooth,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(Spacing.small))
                Text(stringResource(Res.string.reconnect), fontWeight = FontWeight.Bold)
            }
            Text(
                when {
                    repCount.workingReps > 0 -> "Progress: ${repCount.workingReps} reps completed"
                    repCount.warmupReps > 0 -> "Progress: ${repCount.warmupReps} warmup reps"
                    else -> "Workout was in progress"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Completed Card - shown when workout/exercise is complete
 */
@Composable
private fun CompletedCard(
    loadedRoutine: Routine?,
    currentExerciseIndex: Int,
    onStartNextExercise: () -> Unit,
    onResetForNewWorkout: () -> Unit,
    machineTeardownState: MachineTeardownState,
    hrmBleManager: HrmBleManager? = null,
    workoutRepository: WorkoutRepository? = null,
) {
    // workout-setup-16: spring scaleIn entrance on the CheckCircle icon.
    // reduceMotion: EnterTransition.None — icon appears instantly (complete static final state).
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion
    var iconVisible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { iconVisible = true }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        shape = MaterialTheme.shapes.medium,
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.medium),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.small),
        ) {
            AnimatedVisibility(
                visible = iconVisible,
                enter = if (reduceMotion) {
                    EnterTransition.None
                } else {
                    scaleIn(animationSpec = ExpressiveMotion.SpringBouncy) + fadeIn()
                },
            ) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = stringResource(Res.string.cd_workout_completed),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp),
                )
            }
            Text(
                "Workout Completed!",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(Spacing.small))

            // Check if this is a routine with more exercises
            val hasMoreExercises = loadedRoutine != null &&
                currentExerciseIndex < (loadedRoutine.exercises.size - 1)

            val startGate = machineTeardownState.toStartGatePresentation()
            val nextExercise = loadedRoutine?.exercises?.getOrNull(currentExerciseIndex + 1)
            val nextExerciseStartGate = machineTeardownState.toStartGatePresentation(
                requiresMachine = nextExercise?.exercise?.isBodyweight != true,
            )
            if (hasMoreExercises && nextExercise != null) {
                // Show next exercise preview
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = phoenixStructuralContainerColor(MaterialTheme.colorScheme),
                        contentColor = phoenixStructuralContentColor(MaterialTheme.colorScheme),
                    ),
                    shape = MaterialTheme.shapes.small,
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                ) {
                    Column(modifier = Modifier.padding(Spacing.medium)) {
                        Text(
                            "Next Exercise",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = phoenixStructuralContentColor(MaterialTheme.colorScheme),
                        )

                        Spacer(Modifier.height(Spacing.small))

                        Text(
                            nextExercise.exercise.name,
                            style = MaterialTheme.typography.headlineSmall,
                            color = phoenixStructuralContentColor(MaterialTheme.colorScheme),
                        )

                        Text(
                            formatReps(nextExercise.setReps),
                            style = MaterialTheme.typography.bodyMedium,
                            color = phoenixStructuralContentColor(MaterialTheme.colorScheme),
                        )
                    }
                }
            }

            // HRM Session Analytics & Cooldown Protocol (rendered below exercise cards, above action button)
            SessionHeartRateCard(
                modifier = Modifier.padding(vertical = Spacing.small),
                hrmBleManager = hrmBleManager,
                workoutRepository = workoutRepository,
            )

            if (hasMoreExercises && nextExercise != null) {
                Button(
                    onClick = onStartNextExercise,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    enabled = nextExerciseStartGate.startEnabled,
                    shape = MaterialTheme.shapes.medium,
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 4.dp,
                        pressedElevation = 2.dp,
                    ),
                ) {
                    Text(
                        if (nextExerciseStartGate.label == StartGateLabel.FINISHING_PREVIOUS_WORKOUT) {
                            stringResource(Res.string.workout_teardown_finishing)
                        } else {
                            "Start Next Exercise"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
            } else {
                // Last exercise or not a routine - show "Start New Workout"
                Button(
                    onClick = onResetForNewWorkout,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    enabled = startGate.startEnabled,
                    shape = MaterialTheme.shapes.medium,
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 4.dp,
                        pressedElevation = 2.dp,
                    ),
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = stringResource(Res.string.cd_start_new_workout))
                    Spacer(modifier = Modifier.width(Spacing.small))
                    Text(
                        if (startGate.label == StartGateLabel.FINISHING_PREVIOUS_WORKOUT) {
                            stringResource(Res.string.workout_teardown_finishing)
                        } else {
                            "Start New Workout"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BodyweightRepEntryDialog(
    entry: WorkoutState.BodyweightRepEntry,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
    rackLoadAdjustment: RackLoadAdjustment = RackLoadAdjustment(),
    onConfirm: (Int, BodyweightVariantOption) -> Unit,
) {
    var repsText by remember(entry.exerciseKey, entry.currentSet) {
        mutableStateOf(entry.plannedReps.takeIf { it > 0 }?.toString() ?: "")
    }
    var selectedVariant by remember(entry.exerciseKey, entry.currentSet, entry.selectedVariant) {
        mutableStateOf(entry.selectedVariant)
    }
    var expanded by remember { mutableStateOf(false) }

    val reps = repsText.toIntOrNull()?.coerceAtLeast(0) ?: 0
    val effectiveWeightKg = BodyweightVolumeCalculator.effectiveWeight(
        bodyWeightKg = entry.bodyWeightKg,
        percentage = selectedVariant.percentage,
        externalAddedLoadKg = rackLoadAdjustment.externalAddedLoadKg,
        counterweightKg = rackLoadAdjustment.counterweightKg,
    )
    val volumeKg = effectiveWeightKg * reps
    val rackLoadContributionSummary = formatRackLoadContributionSummary(
        contributions = rackLoadAdjustment.loadContributions,
        weightUnit = weightUnit,
        formatWeight = formatWeight,
        moreTemplate = stringResource(Res.string.bodyweight_effective_load_more),
    )

    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(Res.string.bodyweight_reps_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.medium)) {
                Text(
                    stringResource(
                        Res.string.bodyweight_set_progress,
                        entry.exerciseName,
                        entry.currentSet,
                        entry.totalSets,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = repsText,
                    onValueChange = { value ->
                        repsText = value.filter { it.isDigit() }.take(3)
                    },
                    label = { Text(stringResource(Res.string.bodyweight_reps_completed)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )

                ExposedDropdownMenuBox(
                    expanded = expanded,
                    onExpandedChange = { expanded = it },
                ) {
                    OutlinedTextField(
                        value = selectedVariant.label,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(Res.string.bodyweight_variant)) },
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
                        entry.variants.forEach { variant ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            Res.string.bodyweight_variant_percent,
                                            variant.label,
                                            (variant.percentage * 100).toInt(),
                                        ),
                                    )
                                },
                                onClick = {
                                    selectedVariant = variant
                                    expanded = false
                                },
                            )
                        }
                    }
                }

                if (entry.bodyWeightKg > 0f) {
                    Text(
                        stringResource(
                            Res.string.bodyweight_effective_load,
                            formatWeight(effectiveWeightKg, weightUnit),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (rackLoadContributionSummary != null) {
                        Text(
                            stringResource(
                                Res.string.bodyweight_effective_load_includes,
                                rackLoadContributionSummary,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        stringResource(
                            Res.string.bodyweight_volume,
                            formatWeight(volumeKg, weightUnit),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    Text(
                        stringResource(Res.string.bodyweight_no_weight_volume),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(reps, selectedVariant) }) {
                Text(stringResource(Res.string.save_set))
            }
        },
    )
}

/**
 * Format reps for display in workout completion card.
 * Handles AMRAP (null reps), uniform reps, and varied reps.
 */
private fun formatReps(setReps: List<Int?>): String {
    if (setReps.isEmpty()) return "AMRAP - As Many Reps As Possible"

    val nonNullReps = setReps.filterNotNull()
    return when {
        nonNullReps.isEmpty() -> "${setReps.size} sets AMRAP"

        nonNullReps.size == setReps.size && nonNullReps.distinct().size == 1 ->
            "${setReps.size} sets x ${nonNullReps.first()} reps"

        else -> {
            val min = nonNullReps.minOrNull() ?: 0
            val max = nonNullReps.maxOrNull() ?: 0
            if (min != max) {
                "${setReps.size} sets x $min-$max reps"
            } else {
                "${setReps.size} sets x $min reps"
            }
        }
    }
}
