package com.devil.phoenixproject.presentation.screen

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.devil.phoenixproject.ui.theme.ExpressiveMotion
import com.devil.phoenixproject.ui.theme.screenBackgroundBrush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.repository.ExerciseImageEntity
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.usecase.RoutineTimeEstimate
import com.devil.phoenixproject.util.rethrowIfCancellation
import com.devil.phoenixproject.domain.usecase.RoutineTimeEstimator
import com.devil.phoenixproject.presentation.components.BackHandler
import com.devil.phoenixproject.presentation.components.DestructiveConfirmDialog
import com.devil.phoenixproject.presentation.components.EccentricLoadSlider
import com.devil.phoenixproject.presentation.components.EchoLevelPillSelector
import com.devil.phoenixproject.presentation.components.SliderWithButtons
import com.devil.phoenixproject.presentation.components.ExerciseDemoImage
import com.devil.phoenixproject.presentation.navigation.NavigationRoutes
import com.devil.phoenixproject.presentation.navigation.safePopOrNavigate
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.presentation.util.LocalWeightTextScale
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.ResponsiveDimensions
import com.devil.phoenixproject.presentation.util.TestTags
import com.devil.phoenixproject.presentation.util.WindowHeightSizeClass
import com.devil.phoenixproject.presentation.util.WindowWidthSizeClass
import com.devil.phoenixproject.presentation.util.effectiveWeightTextScale
import com.devil.phoenixproject.presentation.viewmodel.MainViewModel
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.ui.theme.labelAllCaps
import com.devil.phoenixproject.util.CommandLimits
import com.devil.phoenixproject.util.Constants
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Routine Overview Screen - Entry point when starting a routine.
 * Shows a horizontal carousel of exercises with the ability to browse
 * and select where to begin.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutineOverviewScreen(navController: NavController, viewModel: MainViewModel, exerciseRepository: ExerciseRepository) {
    val routineFlowState by viewModel.routineFlowState.collectAsState()
    val completedExercises by viewModel.completedExercises.collectAsState()
    val weightUnit by viewModel.weightUnit.collectAsState()
    val enableVideoPlayback by viewModel.enableVideoPlayback.collectAsState()
    val userPreferences by viewModel.userPreferences.collectAsState()
    val connectionState by viewModel.connectionState.collectAsState()

    // Get the current routine from flow state
    val routine = when (val state = routineFlowState) {
        is RoutineFlowState.Overview -> state.routine
        else -> null
    }

    // If no routine is loaded, just return early
    // Don't auto-navigate here - the caller (dialog, back button) handles navigation
    // Auto-navigating causes double-back issues when exitRoutineFlow() clears the routine
    if (routine == null) {
        return
    }
    // Issue #190: Auto-start routine — skip overview and enter SetReady for exercise 0
    // Uses a one-shot flag to prevent re-triggering on recomposition or back-navigation.
    // Guard conditions: pref enabled, routine non-empty, BLE connected, no resumable progress.
    var autoStartFired by remember(routine.id) { mutableStateOf(false) }

    // 1. Attempt auto-connection once when entering the screen if auto-start is enabled.
    // We exclude connectionState from the keys to avoid infinite loops on connection failure/cancellation.
    LaunchedEffect(routine.id, userPreferences.autoStartRoutine) {
        if (
            userPreferences.autoStartRoutine &&
            routine.exercises.isNotEmpty() &&
            !viewModel.hasResumableProgress(routine.id) &&
            connectionState is ConnectionState.Disconnected
        ) {
            Logger.d("AutoStart") { "AutoStart: routine auto-start active but disconnected, initiating connection" }
            viewModel.ensureConnection(
                onConnected = { /* Handled by the navigation LaunchedEffect */ },
                onFailed = {},
            )
        }
    }

    // 2. Handle the actual auto-start navigation when connected.
    LaunchedEffect(routine, userPreferences.autoStartRoutine, connectionState) {
        if (
            !autoStartFired &&
            userPreferences.autoStartRoutine &&
            routine.exercises.isNotEmpty() &&
            !viewModel.hasResumableProgress(routine.id) &&
            connectionState is ConnectionState.Connected
        ) {
            val firstExercise = routine.exercises[0]
            val initialWeight = firstExercise.setWeightsPerCableKg.firstOrNull() ?: firstExercise.weightPerCableKg
            val initialReps = firstExercise.setReps.firstOrNull() ?: 10
            if (viewModel.launchOverviewExercise(routine, 0, initialWeight, initialReps, autoStart = true)) {
                autoStartFired = true
                Logger.d("AutoStart") { "AutoStart: skipping overview, entering SetReady for exercise 0" }
                navController.navigate(NavigationRoutes.SetReady.route)
            }
        }
    }

    val pagerState = rememberPagerState(
        initialPage = (routineFlowState as? RoutineFlowState.Overview)?.selectedExerciseIndex ?: 0,
        pageCount = { routine.exercises.size },
    )
    val overviewSizing = routineOverviewSizing()
    val adjustmentStates = remember(routine.id, routine.exercises) {
        routine.exercises.associate { exercise ->
            exercise.id to mutableStateOf(defaultOverviewAdjustments(exercise))
        }
    }

    // Clear topbar title to allow dynamic title from EnhancedMainScreen
    LaunchedEffect(Unit) {
        viewModel.updateTopBarTitle("")
    }

    // Sync pager with viewmodel
    LaunchedEffect(pagerState.currentPage) {
        viewModel.selectExerciseInOverview(pagerState.currentPage)
    }

    // Time estimate (Issue #225)
    val timeEstimator: RoutineTimeEstimator = koinInject()
    var timeEstimate by remember { mutableStateOf<RoutineTimeEstimate?>(null) }
    LaunchedEffect(routine) {
        try {
            timeEstimate = timeEstimator.estimateRoutineDuration(routine, routine.profileId)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Logger.w(e) { "Failed to compute routine time estimate" }
        }
    }

    // Stop routine confirmation dialog
    var showStopConfirmation by remember { mutableStateOf(false) }

    // Wire to system back (BackHandler) AND top-bar back — single code path for both sources.
    // Keyed on onBack so a re-remembered lambda re-registers if references change
    // (mirrors the pattern in ActiveWorkoutScreen per review finding 4B.1/IMPORTANT-1).
    val onBack: () -> Unit = remember { { showStopConfirmation = true } }
    BackHandler { onBack() }
    LaunchedEffect(onBack) {
        viewModel.setTopBarBackAction(onBack)
    }
    DisposableEffect(Unit) {
        onDispose {
            viewModel.clearTopBarBackAction()
        }
    }

    fun startCurrentExercise() {
        val exerciseIndex = pagerState.currentPage
        val exercise = routine.exercises.getOrNull(exerciseIndex) ?: return
        val adjustments = adjustmentStates[exercise.id]?.value ?: defaultOverviewAdjustments(exercise)

        // Use ensureConnection to auto-connect if needed (matches other start buttons)
        viewModel.ensureConnection(
            onConnected = {
                // Pass adjusted values to SetReady
                val accepted = viewModel.launchOverviewExercise(
                    expectedRoutine = routine,
                    exerciseIndex = exerciseIndex,
                    adjustedWeight = adjustments.weight,
                    adjustedReps = adjustments.reps,
                    adjustedEchoLevel = adjustments.echoLevel,
                    adjustedEccentricLoad = EccentricLoad.nearest(adjustments.eccentricLoadPercent),
                )
                if (accepted) navController.navigate(NavigationRoutes.SetReady.route)
            },
            onFailed = {},
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets.navigationBars,
        bottomBar = {
            RoutineOverviewActionBar(
                sizing = overviewSizing,
                onStopRoutine = { showStopConfirmation = true },
                onStartExercise = { startCurrentExercise() },
            )
        },
    ) { padding ->
        val contentMaxWidth = ResponsiveDimensions.contentMaxWidth()
        val widthConstraint = if (contentMaxWidth != null) {
            Modifier.widthIn(max = contentMaxWidth)
        } else {
            Modifier
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(screenBackgroundBrush()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Time estimate badge (Issue #225)
            timeEstimate?.let { estimate ->
                if (routine.exercises.isNotEmpty() && estimate.totalSeconds > 0) {
                    Row(
                        modifier = widthConstraint
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Default.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(4.dp))
                        val estPrefix = stringResource(Res.string.routine_overview_est_prefix)
                        val estSuffix = stringResource(Res.string.routine_overview_est_suffix)
                        val displayText = buildString {
                            append(estPrefix)
                            append(if (estimate.hasRange) estimate.formattedRange else estimate.formattedDuration)
                            if (estimate.isEntirelyFallback) append(estSuffix)
                        }
                        Text(
                            text = displayText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Horizontal pager for exercises
            HorizontalPager(
                state = pagerState,
                modifier = widthConstraint
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp),
                pageSpacing = 16.dp,
            ) { page ->
                val exercise = routine.exercises[page]
                val isCompleted = completedExercises.contains(page)
                val adjustmentState = adjustmentStates.getValue(exercise.id)
                val adjustments by adjustmentState

                var images by remember(exercise.exercise.id) {
                    mutableStateOf<List<ExerciseImageEntity>>(emptyList())
                }
                LaunchedEffect(exercise.exercise.id) {
                    exercise.exercise.id?.let { exerciseId ->
                        try {
                            images = exerciseRepository.getImages(exerciseId)
                        } catch (e: Exception) {
                            e.rethrowIfCancellation()
                            // Image loading failed - will show placeholder
                        }
                    }
                }

                ExerciseOverviewCard(
                    exercise = exercise,
                    exerciseIndex = page,
                    isCompleted = isCompleted,
                    weightUnit = weightUnit,
                    formatWeight = viewModel::formatWeight,
                    imageUrls = if (enableVideoPlayback) images.map { it.url } else emptyList(),
                    adjustedWeight = adjustments.weight,
                    adjustedReps = adjustments.reps,
                    isAMRAP = exercise.isAMRAP,
                    isEchoMode = exercise.programMode is ProgramMode.Echo,
                    echoLevel = adjustments.echoLevel,
                    eccentricLoadPercent = adjustments.eccentricLoadPercent,
                    sizing = overviewSizing,
                    weightStepKg = userPreferences.effectiveWeightIncrementKg, // Issue #266/#410
                    maxWeightPerCableKg = CommandLimits.planningMaxWeightPerCableKg(
                        userPreferences.lastConnectedModel,
                    ),
                    onWeightChange = { newWeight ->
                        if (newWeight >= 0f) {
                            adjustmentState.value = adjustmentState.value.copy(weight = newWeight)
                        }
                    },
                    onRepsChange = { newReps ->
                        if (newReps >= 1) {
                            adjustmentState.value = adjustmentState.value.copy(reps = newReps)
                        }
                    },
                    onEchoLevelChange = {
                        adjustmentState.value = adjustmentState.value.copy(echoLevel = it)
                    },
                    onEccentricLoadChange = {
                        adjustmentState.value = adjustmentState.value.copy(eccentricLoadPercent = it)
                    },
                )
            }

            // Page indicators — single semantics region announces current position to TalkBack
            val totalPages = routine.exercises.size
            val pageOfDesc = stringResource(Res.string.pager_page_of, pagerState.currentPage + 1, totalPages)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .semantics(mergeDescendants = true) { contentDescription = pageOfDesc },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(routine.exercises.size) { index ->
                    val isSelected = pagerState.currentPage == index
                    val isCompleted = completedExercises.contains(index)

                    Box(
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .size(if (isSelected) 12.dp else 8.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isCompleted -> MaterialTheme.colorScheme.tertiary
                                    isSelected -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.outlineVariant
                                },
                            ),
                    )
                }
            }
        }
    }

    // Stop confirmation dialog — single source of truth (top-bar back + system back + Stop button).
    // Uses origin-aware destination (4B.2 helper) so cycle-launched routines return to
    // TrainingCycles rather than DailyRoutines.
    if (showStopConfirmation) {
        DestructiveConfirmDialog(
            title = stringResource(Res.string.exit_routine_title),
            message = stringResource(Res.string.exit_routine_message),
            confirmText = stringResource(Res.string.action_exit),
            onConfirm = {
                showStopConfirmation = false
                val dest = viewModel.routineExitDestination()
                viewModel.exitRoutineFlow()
                navController.safePopOrNavigate(dest)
            },
            onDismiss = { showStopConfirmation = false },
        )
    }
}

private data class ExerciseOverviewAdjustments(
    val weight: Float,
    val reps: Int,
    val echoLevel: EchoLevel,
    val eccentricLoadPercent: Int,
)

private data class RoutineOverviewSizing(
    val isReducedViewport: Boolean,
    val cardPadding: Dp,
    val contentSpacing: Dp,
    val configPadding: Dp,
    val configSpacing: Dp,
    val videoHeight: Dp,
    val actionBarVerticalPadding: Dp,
    val actionButtonMinHeight: Dp,
)

private fun defaultOverviewAdjustments(exercise: RoutineExercise): ExerciseOverviewAdjustments {
    val initialWeight = exercise.setWeightsPerCableKg.firstOrNull() ?: exercise.weightPerCableKg
    val initialReps = exercise.setReps.firstOrNull() ?: 10

    return ExerciseOverviewAdjustments(
        weight = initialWeight,
        reps = initialReps,
        echoLevel = exercise.getEchoLevelForSet(0),
        eccentricLoadPercent = exercise.eccentricLoad.percentage,
    )
}

@Composable
private fun routineOverviewSizing(): RoutineOverviewSizing {
    val windowSizeClass = LocalWindowSizeClass.current
    val fontScale = LocalDensity.current.fontScale
    val isCompactWidth = windowSizeClass.widthSizeClass == WindowWidthSizeClass.Compact
    // Issue #1367 SD7: the effective weight-text scale (E) participates in the
    // reduced-viewport decision, so Large/Extra large trigger the compact card layout
    // even at OS fontScale 1.0. E >= 1.15f subsumes the previous fontScale-only rule.
    val effectiveWeightScale = effectiveWeightTextScale(LocalWeightTextScale.current, fontScale)
    val isReducedViewport = isCompactWidth &&
        (
            windowSizeClass.heightSizeClass == WindowHeightSizeClass.Compact ||
                windowSizeClass.heightDp < 700.dp ||
                fontScale >= 1.15f ||
                effectiveWeightScale >= 1.15f
            )

    return if (isReducedViewport) {
        RoutineOverviewSizing(
            isReducedViewport = true,
            cardPadding = 12.dp,
            contentSpacing = 8.dp,
            configPadding = 12.dp,
            configSpacing = 10.dp,
            videoHeight = 200.dp,
            actionBarVerticalPadding = 8.dp,
            actionButtonMinHeight = 52.dp,
        )
    } else {
        RoutineOverviewSizing(
            isReducedViewport = false,
            cardPadding = 16.dp,
            contentSpacing = 12.dp,
            configPadding = Spacing.medium,
            configSpacing = Spacing.medium,
            videoHeight = 220.dp,
            actionBarVerticalPadding = 12.dp,
            actionButtonMinHeight = 56.dp,
        )
    }
}

@Composable
private fun RoutineOverviewActionBar(
    sizing: RoutineOverviewSizing,
    onStopRoutine: () -> Unit,
    onStartExercise: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(
                    horizontal = 16.dp,
                    vertical = sizing.actionBarVerticalPadding,
                ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(
                onClick = onStopRoutine,
                modifier = Modifier
                    .sizeIn(
                        minWidth = sizing.actionButtonMinHeight,
                        minHeight = sizing.actionButtonMinHeight,
                    )
                    .testTag(TestTags.ACTION_STOP_ROUTINE_OVERVIEW),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(Res.string.action_stop),
                )
            }

            Button(
                onClick = onStartExercise,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = sizing.actionButtonMinHeight)
                    .testTag(TestTags.ACTION_START_ROUTINE_EXERCISE),
                shape = MaterialTheme.shapes.medium,
                contentPadding = PaddingValues(
                    horizontal = if (sizing.isReducedViewport) 12.dp else 16.dp,
                    vertical = 10.dp,
                ),
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(Res.string.start_exercise),
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ExerciseOverviewCard(
    exercise: RoutineExercise,
    exerciseIndex: Int,
    isCompleted: Boolean,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
    imageUrls: List<String>,
    adjustedWeight: Float,
    adjustedReps: Int,
    isAMRAP: Boolean,
    isEchoMode: Boolean,
    echoLevel: EchoLevel,
    eccentricLoadPercent: Int,
    sizing: RoutineOverviewSizing,
    weightStepKg: Float = 0.25f, // Issue #266/#410: Configurable weight step
    // KD-9: planning ceiling. Unknown opens up to the widest hardware so a Trainer+ owner
    // can plan before ever connecting; a known V-Form is held to its own ceiling.
    maxWeightPerCableKg: Float = Constants.MAX_WEIGHT_PER_CABLE_KG,
    onWeightChange: (Float) -> Unit,
    onRepsChange: (Int) -> Unit,
    onEchoLevelChange: (EchoLevel) -> Unit,
    onEccentricLoadChange: (Int) -> Unit,
) {
    val maxWeightKg = maxWeightPerCableKg

    // #635: explicit stored flag with equipment-derivation fallback
    val isBodyweight = exercise.exercise.isBodyweight

    Card(
        modifier = Modifier.fillMaxSize(),
        shape = MaterialTheme.shapes.medium,
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(sizing.cardPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(sizing.contentSpacing),
            ) {
                // Exercise header
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        stringResource(Res.string.exercise_numbered, exerciseIndex + 1),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        exercise.exercise.displayName,
                        modifier = Modifier.fillMaxWidth(),
                        style = if (sizing.isReducedViewport) {
                            MaterialTheme.typography.titleLarge
                        } else {
                            MaterialTheme.typography.headlineSmall
                        },
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        exercise.exercise.muscleGroups,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                ExerciseDemoImage(
                    imageUrls = imageUrls,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(sizing.videoHeight)
                        .clip(MaterialTheme.shapes.small),
                    contentDescription = exercise.exercise.displayName,
                )

                // Mode indicator (read-only) - Issue #222: Hide for bodyweight exercises
                if (!isBodyweight) {
                    Text(
                        exercise.programMode.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    // Show "Timed Exercise" or duration for bodyweight
                    val durationText = exercise.duration?.let { "${it}s" } ?: "Timed"
                    Text(
                        stringResource(Res.string.routine_overview_bodyweight_duration, durationText),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Adjustment controls - matching RestTimerCard style
                // Issue #222: Only show for cable exercises, not bodyweight
                if (!isBodyweight) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ),
                        shape = MaterialTheme.shapes.medium,
                        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(sizing.configPadding),
                            verticalArrangement = Arrangement.spacedBy(sizing.configSpacing),
                        ) {
                            Text(
                                if (isEchoMode) "ECHO SETTINGS" else "SET CONFIGURATION",
                                style = labelAllCaps.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            Text(
                                stringResource(Res.string.routine_overview_sets_count, exercise.setReps.size),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.CenterHorizontally),
                            )

                            if (isEchoMode) {
                                // Echo mode: Show Echo Level + Eccentric Load + Reps
                                EchoLevelPillSelector(
                                    selectedLevel = echoLevel,
                                    onLevelChange = onEchoLevelChange,
                                )

                                EccentricLoadSlider(
                                    percent = eccentricLoadPercent,
                                    onPercentChange = onEccentricLoadChange,
                                )

                                // Reps for Echo mode
                                if (!isAMRAP) {
                                    SliderWithButtons(
                                        value = adjustedReps.toFloat(),
                                        onValueChange = { newValue ->
                                            onRepsChange(newValue.toInt().coerceIn(1, 50))
                                        },
                                        valueRange = 1f..50f,
                                        step = 1f,
                                        label = stringResource(Res.string.rest_target_reps),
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
                                // Standard modes: Reps first, then Weight (Issue #767).
                                // Matches RestTimerCard NEXT SET CONFIGURATION so users
                                // don't swap reps/weight when hopping between screens.
                                val baselineWeightKg = exercise.setWeightsPerCableKg.firstOrNull()
                                    ?: exercise.weightPerCableKg
                                val deltaKg = adjustedWeight - baselineWeightKg
                                val deltaText = if (kotlin.math.abs(deltaKg) > 0.01f) {
                                    val sign = if (deltaKg > 0) "+" else "-"
                                    val absDeltaFormatted = formatWeight(kotlin.math.abs(deltaKg), weightUnit)
                                    "${sign}$absDeltaFormatted"
                                } else {
                                    null
                                }

                                if (isAMRAP) {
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
                                } else {
                                    SliderWithButtons(
                                        value = adjustedReps.toFloat(),
                                        onValueChange = { newValue ->
                                            onRepsChange(newValue.toInt().coerceIn(1, 50))
                                        },
                                        valueRange = 1f..50f,
                                        step = 1f,
                                        label = stringResource(Res.string.rest_target_reps),
                                        formatValue = { it.toInt().toString() },
                                    )
                                }

                                SliderWithButtons(
                                    value = adjustedWeight,
                                    onValueChange = { newWeight ->
                                        onWeightChange(newWeight.coerceIn(0f, maxWeightKg))
                                    },
                                    valueRange = 0f..maxWeightKg,
                                    step = weightStepKg,
                                    label = stringResource(Res.string.rest_weight_per_cable),
                                    formatValue = { formatWeight(it, weightUnit) },
                                    deltaText = deltaText,
                                    isDeltaPositive = deltaKg >= 0f,
                                    isWeightValue = true,
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(sizing.contentSpacing))
            }

            // Completed overlay
            // routines-15: tertiary tint (0.15f alpha) instead of flat surface scrim so the card
            // reads "accomplished" not "blocked". SpringBouncy scale-in on the CheckCircle.
            // AnimatedVisibility is not used here (BoxScope extension ambiguity); scale+alpha
            // modifier achieves identical visual.
            if (isCompleted) {
                val completedDesc = stringResource(Res.string.cd_completed)
                val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion
                var iconReady by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { iconReady = true }
                val iconProgress by animateFloatAsState(
                    // reduceMotion: OR keeps target at 1f immediately (settled channel, no animation).
                    targetValue = if (iconReady || reduceMotion) 1f else 0f,
                    animationSpec = if (reduceMotion) snap() else ExpressiveMotion.SpringBouncy,
                    label = "checkProgress",
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f))
                        .semantics(mergeDescendants = true) {
                            stateDescription = completedDesc
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.CheckCircle,
                        completedDesc,
                        modifier = Modifier
                            .size(80.dp)
                            .scale(iconProgress)
                            .alpha(iconProgress),
                        tint = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
        }
    }
}
