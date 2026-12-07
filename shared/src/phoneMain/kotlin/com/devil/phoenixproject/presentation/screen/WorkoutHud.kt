package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devil.phoenixproject.domain.model.percentLabel
import com.devil.phoenixproject.data.repository.ExerciseImageEntity
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.domain.model.*
import com.devil.phoenixproject.domain.model.BiomechanicsRepResult
import com.devil.phoenixproject.domain.powerloss.PowerLossHudState
import com.devil.phoenixproject.presentation.powerloss.PowerLossHudUi
import com.devil.phoenixproject.presentation.powerloss.PowerLossUiFacts
import com.devil.phoenixproject.presentation.powerloss.powerLossHudUi
import com.devil.phoenixproject.presentation.components.AnimatedRepCounter
import com.devil.phoenixproject.presentation.components.CircularForceGauge
import com.devil.phoenixproject.presentation.components.EnhancedCablePositionBar
import com.devil.phoenixproject.presentation.components.ExerciseDemoImage
import com.devil.phoenixproject.presentation.components.ExpandedForceCurve
import com.devil.phoenixproject.presentation.components.ForceCurveMiniGraph
import com.devil.phoenixproject.presentation.components.StableRepProgress
import com.devil.phoenixproject.presentation.util.LocalWeightTextScale
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.ResponsiveDimensions
import com.devil.phoenixproject.presentation.util.SetTypeLabel
import com.devil.phoenixproject.presentation.util.WindowWidthSizeClass
import com.devil.phoenixproject.presentation.util.formatRackItemLine
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.presentation.util.scaledForWeightValue
import com.devil.phoenixproject.presentation.util.setTypeLabel
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import com.devil.phoenixproject.ui.theme.velocityZoneColor
import com.devil.phoenixproject.ui.theme.velocityZoneLabel
import com.devil.phoenixproject.ui.theme.workoutCounterStyle
import kotlin.math.abs
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*

/**
 * Workout Heads-Up Display (HUD)
 * Replaces the scrolling vertical list with a pinned, paged interface.
 *
 * Slots:
 * - Top Bar: Connection Status (Left), Phase/Mode (Center), Stop Button (Right)
 * - Center: Horizontal Pager (Metrics | Demo | Stats)
 * - Bottom Bar: Selected per-cable weight and rack context
 *
 * Exercise navigation is not offered here. Issue #125 keeps next-exercise
 * controls off while the machine is engaged, and WorkoutTab only composes this
 * HUD for [WorkoutState.Active].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WorkoutHud(
    metric: WorkoutMetric?,
    workoutParameters: WorkoutParameters,
    repCount: RepCount,
    repRanges: com.devil.phoenixproject.domain.usecase.RepRanges?, // Full qualified to avoid conflict if any
    weightUnit: WeightUnit,
    connectionState: ConnectionState,
    exerciseRepository: ExerciseRepository,
    loadedRoutine: Routine?,
    currentExerciseIndex: Int,
    currentSetIndex: Int,
    enableVideoPlayback: Boolean,
    onStopWorkout: () -> Unit,
    formatWeight: (Float, WeightUnit) -> String,
    currentHeuristicKgMax: Float = 0f, // Echo mode: actual measured force per cable (kg)
    loadBaselineA: Float = 0f, // Load baseline for cable A (base tension to subtract)
    loadBaselineB: Float = 0f, // Load baseline for cable B (base tension to subtract)
    timedExerciseRemainingSeconds: Int? = null, // Issue #192: Countdown for timed exercises
    isCurrentExerciseBodyweight: Boolean = false,
    latestBiomechanicsResult: BiomechanicsRepResult? = null,
    isExerciseTimerPaused: Boolean = false,
    onPauseExerciseTimer: () -> Unit = {},
    onResumeExerciseTimer: () -> Unit = {},
    onResetExerciseTimer: () -> Unit = {},
    vbtEnabled: Boolean = true,
    velocityLossThresholdPercent: Int = 20,
    rackLoadAdjustment: RackLoadAdjustment = RackLoadAdjustment(),
    currentWarmupSetIndex: Int = -1, // Issue #646: -1 = no warm-up phase
    // Issue #1392: live power-loss HUD facts. The parallel engine packet adds the
    // `powerLossHud` StateFlow; until it lands, callers pass null and the
    // PowerLossUiFacts adapter supplies the inert state (never a fabricated readout).
    powerLossHudState: PowerLossHudState? = null,
    modifier: Modifier = Modifier,
) {
    // Determine if we're in Echo mode
    val isEchoMode = workoutParameters.isEchoMode
    val pagerState = rememberPagerState(pageCount = { 3 })
    val topBarModeLabel = if (isCurrentExerciseBodyweight) {
        stringResource(Res.string.label_bodyweight)
    } else {
        workoutParameters.programMode.displayName
    }
    val currentRoutineExercise = loadedRoutine?.exercises?.getOrNull(currentExerciseIndex)

    // Issue #1392 — HUD projection (ui-spec §4): `Power-loss target · 20%` /
    // `Max 20 working reps` readback plus the completed-vs-attempt identity line.
    // Strictly from PowerLossHudUi facts; nothing renders for REP sets.
    // SD6: warm-up identity comes from the separate warm-up rep counter; watts and
    // the qualifying streak ride on the engine's PowerLossHudState (never invented here).
    val powerLossHud = powerLossHudUi(
        state = PowerLossUiFacts.hudFacts(powerLossHudState),
        warmupActive = repCount.warmupReps > 0 && !repCount.isWarmupComplete,
        referenceRomUncertain = powerLossHudState?.referenceRomUncertain == true,
        latestPowerWatts = powerLossHudState?.lastMcpWatts,
        bestWatts = powerLossHudState?.bestMcpWatts,
        qualifyingCount = powerLossHudState?.qualifyingCount,
    )

    // Determine gradient for background based on phase?
    // For now, keep it simple dark/light surface
    Scaffold(
        modifier = modifier,
        topBar = {
            HudTopBar(
                connectionState = connectionState,
                workoutMode = topBarModeLabel,
                onStopWorkout = onStopWorkout,

            )
        },
        bottomBar = {
            HudBottomBar(
                workoutParameters = workoutParameters,
                formatWeight = formatWeight,
                weightUnit = weightUnit,
                isCurrentExerciseBodyweight = isCurrentExerciseBodyweight,
                rackLoadAdjustment = rackLoadAdjustment,
            )
        },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                // Background Pager
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    when (page) {
                        0 -> {
                            // Derive exercise info for display
                            val exerciseName = currentRoutineExercise?.exercise?.name
                            val totalSets = currentRoutineExercise?.setReps?.size ?: 0

                            Column(modifier = Modifier.fillMaxSize()) {
                                if (powerLossHud.visible) {
                                    PowerLossHudReadout(hud = powerLossHud)
                                }
                                ExecutionPage(
                                    metric = metric,
                                    repCount = repCount,
                                    weightUnit = weightUnit,
                                    formatWeight = formatWeight,
                                    workoutParameters = workoutParameters,
                                    isEchoMode = isEchoMode,
                                    echoForceKgMax = currentHeuristicKgMax,
                                    exerciseName = exerciseName,
                                    currentSetIndex = currentSetIndex,
                                    totalSets = totalSets,
                                    timedExerciseRemainingSeconds = timedExerciseRemainingSeconds,
                                    isCurrentExerciseBodyweight = isCurrentExerciseBodyweight,
                                    isExerciseTimerPaused = isExerciseTimerPaused,
                                    onPauseExerciseTimer = onPauseExerciseTimer,
                                    onResumeExerciseTimer = onResumeExerciseTimer,
                                    onResetExerciseTimer = onResetExerciseTimer,
                                    currentWarmupSetIndex = currentWarmupSetIndex,
                                )
                            }
                        }

                        1 -> InstructionPage(
                            loadedRoutine = loadedRoutine,
                            currentExerciseIndex = currentExerciseIndex,
                            selectedExerciseId = workoutParameters.selectedExerciseId,
                            exerciseRepository = exerciseRepository,
                            enableVideoPlayback = enableVideoPlayback,
                        )

                        2 -> StatsPage(
                            metric = metric,
                            weightUnit = weightUnit,
                            formatWeight = formatWeight,
                            isCurrentExerciseBodyweight = isCurrentExerciseBodyweight,
                            latestBiomechanicsResult = latestBiomechanicsResult,
                            vbtEnabled = vbtEnabled,
                            velocityLossThresholdPercent = velocityLossThresholdPercent,
                        )
                    }
                }

                // PERIPHERAL VISION BARS (Pinned to edges, overlaying the pager)
                // Detect activity quickly (movement/load), then latch per-cable for the set to avoid flicker.
                val activePositionThresholdMm = 500f // Match handle detection threshold
                val activeVelocityThresholdMms = 200.0 // Match auto-start velocity threshold
                val activeRangeThresholdMm = 200f // Lower than ROM threshold for early visibility
                val activeLoadDeltaKg = 1.0f // Above baseline to treat as engaged

                val cableAHasRange = repRanges?.isCableAActive(activeRangeThresholdMm) == true
                val cableBHasRange = repRanges?.isCableBActive(activeRangeThresholdMm) == true

                val isCableACurrentlyActive = metric?.let { metric ->
                    !isCurrentExerciseBodyweight && (
                        abs(metric.positionA) > activePositionThresholdMm ||
                            abs(metric.velocityA) > activeVelocityThresholdMms ||
                            cableAHasRange ||
                            (loadBaselineA > 0f && metric.loadA > loadBaselineA + activeLoadDeltaKg)
                        )
                } ?: false

                val isCableBCurrentlyActive = metric?.let { metric ->
                    !isCurrentExerciseBodyweight && (
                        abs(metric.positionB) > activePositionThresholdMm ||
                            abs(metric.velocityB) > activeVelocityThresholdMms ||
                            cableBHasRange ||
                            (loadBaselineB > 0f && metric.loadB > loadBaselineB + activeLoadDeltaKg)
                        )
                } ?: false

                // Track if cable has ever been active (latching - once true, stays true for this set)
                // Use guarded composition-time update instead of SideEffect to avoid
                // redundant recomposition triggers (SideEffect + mutableState is an anti-pattern).
                var cableAEverActive by remember { mutableStateOf(false) }
                var cableBEverActive by remember { mutableStateOf(false) }
                if (isCableACurrentlyActive && !cableAEverActive) cableAEverActive = true
                if (isCableBCurrentlyActive && !cableBEverActive) cableBEverActive = true

                val showCableA = cableAEverActive || isCableACurrentlyActive
                val showCableB = cableBEverActive || isCableBCurrentlyActive

                // Left Bar - show only when cable A is active/latched and metric data is available
                if (showCableA && metric != null && !isCurrentExerciseBodyweight) {
                    // Color this bar from cable A's own range. A low other cable must not paint it red.
                    val isDangerA = repRanges?.isCableAInDangerZone(metric.positionA) ?: false

                    EnhancedCablePositionBar(
                        label = stringResource(Res.string.hud_cable_left_short),
                        currentPosition = metric.positionA,
                        velocity = metric.velocityA,
                        minPosition = repRanges?.minPosA,
                        maxPosition = repRanges?.maxPosA,
                        // Ghost indicators: use last rep's rolling average positions
                        ghostMin = repRanges?.lastRepBottomA,
                        ghostMax = repRanges?.lastRepTopA,
                        isDanger = isDangerA,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(24.dp) // Thinner for HUD
                            .fillMaxHeight(0.6f)
                            .padding(start = 4.dp),
                    )
                }

                // Right Bar - show only when cable B is active/latched and metric data is available
                if (showCableB && metric != null && !isCurrentExerciseBodyweight) {
                    // Color this bar from cable B's own range. A low other cable must not paint it red.
                    val isDangerB = repRanges?.isCableBInDangerZone(metric.positionB) ?: false

                    EnhancedCablePositionBar(
                        label = stringResource(Res.string.hud_cable_right_short),
                        currentPosition = metric.positionB,
                        velocity = metric.velocityB,
                        minPosition = repRanges?.minPosB,
                        maxPosition = repRanges?.maxPosB,
                        // Ghost indicators: use last rep's rolling average positions
                        ghostMin = repRanges?.lastRepBottomB,
                        ghostMax = repRanges?.lastRepTopB,
                        isDanger = isDangerB,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .width(24.dp) // Thinner for HUD
                            .fillMaxHeight(0.6f)
                            .padding(end = 4.dp),
                    )
                }
            }

            // D-6 #2: Dedicated space above HudBottomBar so pager dots never overlap PER CABLE or gauge
            Row(
                Modifier
                    .wrapContentHeight()
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                repeat(pagerState.pageCount) { iteration ->
                    val color = if (pagerState.currentPage == iteration) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    }
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .clip(CircleShape)
                            .background(color)
                            .size(8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun HudTopBar(connectionState: ConnectionState, workoutMode: String, onStopWorkout: () -> Unit) {
    val windowSizeClass = LocalWindowSizeClass.current
    val buttonHeight = when (windowSizeClass.widthSizeClass) {
        WindowWidthSizeClass.Expanded -> 80.dp
        WindowWidthSizeClass.Medium -> 72.dp
        WindowWidthSizeClass.Compact -> 64.dp
    }
    val stopWorkoutLabel = stringResource(Res.string.cd_stop_workout)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .heightIn(min = buttonHeight)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left: Connection Status (Small Dot) + mode label
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(
                        if (connectionState is ConnectionState.Connected) AccessibilityTheme.colors.success else AccessibilityTheme.colors.error,
                    ),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                workoutMode,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Right: STOP Button (explicit onError contentColor + 48dp minimum height)
        Button(
            onClick = onStopWorkout,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics { contentDescription = stopWorkoutLabel },
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
            shape = MaterialTheme.shapes.medium,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Icon(Icons.Default.Stop, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                stringResource(Res.string.stop_label),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HudBottomBar(
    workoutParameters: WorkoutParameters,
    formatWeight: (Float, WeightUnit) -> String,
    weightUnit: WeightUnit,
    isCurrentExerciseBodyweight: Boolean,
    rackLoadAdjustment: RackLoadAdjustment,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        shadowElevation = 8.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Weight Controls - Echo mode shows "Adaptive" since weight is dynamic
            val selectedDisplayKg = workoutParameters.weightPerCableKg
            val rackContext = formatRackItemLine(
                items = rackLoadAdjustment.selectedItems,
                weightUnit = weightUnit,
                formatWeight = formatWeight,
            )
            // Issue #1367 SD9: both value-slot branches (numeric/"Adaptive" and bodyweight
            // "No machine load") get the rendered-cap weight treatment; the supporting
            // labelSmall labels ("Weight/cable"/"Bodyweight"/rack context) stay unscaled.
            val weightTextScale = LocalWeightTextScale.current
            val valueStyle = MaterialTheme.typography.titleLarge.scaledForWeightValue(weightTextScale)
            Column {
                if (isCurrentExerciseBodyweight) {
                    Text(
                        stringResource(Res.string.label_bodyweight),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "No machine load",
                        style = valueStyle,
                        fontWeight = FontWeight.Bold,
                    )
                } else {
                    Text(
                        stringResource(
                            if (workoutParameters.isEchoMode) Res.string.echo_level else Res.string.hud_weight_per_cable_label,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        if (workoutParameters.isEchoMode) {
                            stringResource(
                                Res.string.echo_level_eccentric_summary,
                                echoLevelLabel(workoutParameters.echoLevel),
                                percentLabel(workoutParameters.eccentricLoad.percentage),
                            )
                        } else {
                            formatWeight(selectedDisplayKg, weightUnit)
                        },
                        style = valueStyle,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (rackContext != null) {
                    Text(
                        stringResource(Res.string.equipment_rack_inline_context, rackContext),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExecutionPage(
    metric: WorkoutMetric?,
    repCount: RepCount,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
    workoutParameters: WorkoutParameters,
    isEchoMode: Boolean = false,
    echoForceKgMax: Float = 0f, // Echo mode: actual measured force per cable (kg)
    exerciseName: String? = null, // Current exercise name (null for Just Lift)
    currentSetIndex: Int = 0, // Current set (0-based)
    totalSets: Int = 0, // Total number of sets for current exercise
    timedExerciseRemainingSeconds: Int? = null, // Issue #192: Countdown for timed exercises
    isCurrentExerciseBodyweight: Boolean = false,
    isExerciseTimerPaused: Boolean = false,
    onPauseExerciseTimer: () -> Unit = {},
    onResumeExerciseTimer: () -> Unit = {},
    onResetExerciseTimer: () -> Unit = {},
    currentWarmupSetIndex: Int = -1, // Issue #646: -1 = no warm-up phase
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val availableHeight = maxHeight
        val isCompactHeight = availableHeight < 460.dp
        val isVeryCompactHeight = availableHeight < 380.dp
        val counterSize = when {
            isVeryCompactHeight -> 84.dp
            isCompactHeight -> 96.dp
            else -> 120.dp
        }
        val hudSize = when {
            isVeryCompactHeight -> 136.dp
            isCompactHeight -> 160.dp
            else -> ResponsiveDimensions.componentSize(baseSize = 200.dp)
        }
        val headerSpacerHeight = when {
            isVeryCompactHeight -> 8.dp
            isCompactHeight -> 12.dp
            else -> 24.dp
        }
        val gaugeSpacerHeight = when {
            isVeryCompactHeight -> 12.dp
            isCompactHeight -> 16.dp
            else -> 32.dp
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = 32.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            // Exercise Name and Set Counter (only shown for routines/single exercise, NOT Just Lift)
            // Display above the rep counter when exerciseName is available
            if (!workoutParameters.isJustLift && exerciseName != null) {
                Text(
                    text = exerciseName,
                    style = if (isCompactHeight) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(if (isCompactHeight) 4.dp else 8.dp))

                // Set Counter: "Set X / Y" - prominent secondary text
                if (totalSets > 0) {
                    Text(
                        text = stringResource(Res.string.hud_set_of, currentSetIndex + 1, totalSets),
                        style = if (isCompactHeight) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Issue #646: set-type badge (Calibration Reps / Warm-up Set N / Working Set)
                val setType = setTypeLabel(repCount, currentWarmupSetIndex, showCalibrationLabel = true)
                val setTypeText = when (setType) {
                    SetTypeLabel.Calibration -> stringResource(Res.string.set_type_calibration)
                    is SetTypeLabel.Warmup -> stringResource(Res.string.set_type_warmup, setType.setNumber)
                    SetTypeLabel.Working -> stringResource(Res.string.set_type_working)
                }
                Text(
                    text = setTypeText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(modifier = Modifier.height(headerSpacerHeight))
            }

            // Issue #192: Show countdown timer for timed exercises, rep counter for normal exercises
            val timedRemainingSeconds = timedExerciseRemainingSeconds
            if (isCurrentExerciseBodyweight) {
                Text(
                    stringResource(Res.string.hud_time_label),
                    style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 2.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                val remainingSeconds = timedExerciseRemainingSeconds
                Text(
                    text = remainingSeconds?.let { stringResource(Res.string.hud_seconds_short, it) } ?: "—",
                    style = workoutCounterStyle,
                    color = if ((remainingSeconds ?: Int.MAX_VALUE) <= 5) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )

                // Issue #190: Timer control buttons for bodyweight timed exercises
                if (timedExerciseRemainingSeconds != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    ExerciseTimerControls(
                        isPaused = isExerciseTimerPaused,
                        onPause = onPauseExerciseTimer,
                        onResume = onResumeExerciseTimer,
                        onReset = onResetExerciseTimer,
                    )
                }
            } else if (timedRemainingSeconds != null) {
                Text(
                    stringResource(Res.string.hud_time_label),
                    style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 2.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // Large countdown display
                Text(
                    text = stringResource(Res.string.hud_seconds_short, timedRemainingSeconds),
                    style = workoutCounterStyle,
                    color = if (timedRemainingSeconds <= 5) {
                        MaterialTheme.colorScheme.error // Highlight last 5 seconds
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )

                // Issue #190: Timer control buttons for timed cable exercises
                Spacer(modifier = Modifier.height(12.dp))
                ExerciseTimerControls(
                    isPaused = isExerciseTimerPaused,
                    onPause = onPauseExerciseTimer,
                    onResume = onResumeExerciseTimer,
                    onReset = onResetExerciseTimer,
                )

                // Timed cable exercises still count reps; show a secondary rep counter.
                Spacer(modifier = Modifier.height(12.dp))

                val repLabel = stringResource(
                    if (repCount.isWarmupComplete) Res.string.hud_reps_label else Res.string.hud_warmup_label,
                )
                Text(
                    repLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 2.sp,
                )

                val repText = if (repCount.isWarmupComplete) {
                    if (!workoutParameters.isJustLift && !workoutParameters.isAMRAP && workoutParameters.reps > 0) {
                        "${repCount.workingReps} / ${workoutParameters.reps}"
                    } else {
                        "${repCount.workingReps}"
                    }
                } else {
                    if (workoutParameters.warmupReps > 0) {
                        "${repCount.warmupReps} / ${workoutParameters.warmupReps}"
                    } else {
                        "${repCount.warmupReps}"
                    }
                }

                Text(
                    text = repText,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            } else {
                // Normal exercise - show rep counter
                // Issue #163: Animated Rep Counter with stable progress display
                // Shows phase label and animated counter during working reps
                // Shows warmup counter during warmup phase
                Text(
                    stringResource(
                        if (repCount.isWarmupComplete) Res.string.hud_rep_label else Res.string.hud_warmup_label,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 2.sp,
                )

                if (repCount.isWarmupComplete) {
                    // Issue #163: Animated working rep counter
                    // Shows the current rep being performed with animated visual feedback:
                    // - IDLE: Static confirmed count
                    // - CONCENTRIC: Outline reveals bottom-to-top
                    // - ECCENTRIC: Fill reveals top-to-bottom
                    AnimatedRepCounter(
                        nextRepNumber = repCount.workingReps + 1,
                        phase = repCount.activeRepPhase,
                        phaseProgress = repCount.phaseProgress,
                        confirmedReps = repCount.workingReps,
                        targetReps = workoutParameters.reps,
                        size = counterSize,
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Stable "X / Y" progress display - always visible and stable
                    if (!workoutParameters.isJustLift && !workoutParameters.isAMRAP && workoutParameters.reps > 0) {
                        StableRepProgress(
                            confirmedReps = repCount.workingReps,
                            targetReps = workoutParameters.reps,
                        )
                    }
                } else {
                    // Warmup counter (non-animated)
                    Text(
                        text = "${repCount.warmupReps} / ${workoutParameters.warmupReps}",
                        style = workoutCounterStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(gaugeSpacerHeight))

            // Circular Force Gauge
            if (metric != null && !isCurrentExerciseBodyweight) {
                // Current load is always per-cable resistance.
                // Always use max(loadA, loadB) to show peak force (peak of both cables)
                // For Echo mode: use heuristic kgMax (actual measured force)
                //
                // The heuristic data provides actual measured force via the machine's
                // force telemetry (c7b73007-b245-4503-a1ed-9e4e97eb9802), polled at 4Hz.
                // For Echo mode this is essential as the machine dynamically adjusts resistance.
                val perCableKg = if (isEchoMode && echoForceKgMax > 0f) {
                    echoForceKgMax
                } else {
                    // Use max of both loads - works for single and double cable exercises
                    maxOf(metric.loadA, metric.loadB)
                }
                val targetDisplayWeight = workoutParameters.weightPerCableKg
                val gaugeMax = (targetDisplayWeight * 1.5f).coerceAtLeast(20f)

                // For Echo mode: show "—" when force data isn't available yet (Issue #52)
                // This prevents showing "0 kg" during initial reps before heuristic data populates
                val forceLabel = if (isEchoMode && perCableKg <= 0f) {
                    "—"
                } else {
                    formatWeight(perCableKg, weightUnit)
                }

                CircularForceGauge(
                    currentForce = perCableKg,
                    maxForce = gaugeMax,
                    velocity = (metric.velocityA + metric.velocityB) / 2.0,
                    label = forceLabel,
                    subLabel = stringResource(Res.string.hud_per_cable_upper),
                    modifier = Modifier.size(hudSize),
                )
            } else if (isCurrentExerciseBodyweight) {
                Text(
                    stringResource(Res.string.hud_bodyweight_exercise),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(stringResource(Res.string.waiting_for_data), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun InstructionPage(
    loadedRoutine: Routine?,
    currentExerciseIndex: Int,
    selectedExerciseId: String?,
    exerciseRepository: ExerciseRepository,
    enableVideoPlayback: Boolean,
) {
    val currentExercise = loadedRoutine?.exercises?.getOrNull(currentExerciseIndex)
    val exerciseId = currentExercise?.exercise?.id ?: selectedExerciseId
    var images by remember(currentExerciseIndex, exerciseId) {
        mutableStateOf<List<ExerciseImageEntity>>(emptyList())
    }

    LaunchedEffect(currentExerciseIndex, exerciseId, enableVideoPlayback) {
        images = emptyList()
        if (!enableVideoPlayback) return@LaunchedEffect
        if (exerciseId != null) {
            try {
                images = exerciseRepository.getImages(exerciseId)
            } catch (e: Exception) {
                co.touchlab.kermit.Logger.e("WorkoutHud") { "Failed to load images for $exerciseId: ${e.message}" }
            }
        }
    }

    if (!enableVideoPlayback) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            Icon(
                Icons.Default.VideocamOff,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            )
            Text(
                stringResource(Res.string.settings_exercise_demos_disabled),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(Res.string.settings_show_exercise_videos_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
            )
        }
        return
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        currentExercise?.exercise?.name?.let { name ->
            Text(
                name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        ExerciseDemoImage(
            imageUrls = images.map { it.url },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(MaterialTheme.shapes.small),
            contentDescription = currentExercise?.exercise?.name,
        )
    }
}

@Composable
private fun StatsPage(
    metric: WorkoutMetric?,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
    isCurrentExerciseBodyweight: Boolean = false,
    latestBiomechanicsResult: BiomechanicsRepResult? = null,
    vbtEnabled: Boolean = true,
    velocityLossThresholdPercent: Int = 20,
) {
    if (isCurrentExerciseBodyweight) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Default.Info,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                )
                Text(
                    stringResource(Res.string.hud_no_machine_metrics_bodyweight),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    if (metric == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Default.Analytics,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                )
                Text(
                    stringResource(Res.string.hud_waiting_for_metrics),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    val useCompactAccessibility = isCompactAccessibilityLayout()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Title
        Text(
            stringResource(Res.string.hud_live_stats),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )

        // Biomechanics Velocity Card (after rep completion)
        if (latestBiomechanicsResult != null) {
            val mcv = latestBiomechanicsResult.velocity.meanConcentricVelocityMmS
            val zone = latestBiomechanicsResult.velocity.zone
            val zColor = if (vbtEnabled) {
                velocityZoneColor(zone)
            } else {
                MaterialTheme.colorScheme.onSurface
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                shape = MaterialTheme.shapes.medium,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        stringResource(Res.string.hud_mcv_upper),
                        style = MaterialTheme.typography.labelMedium,
                        color = zColor,
                        letterSpacing = 1.sp,
                    )
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatColumn(
                            label = stringResource(Res.string.hud_mcv_short),
                            value = stringResource(Res.string.hud_mcv_value, formatMcv(mcv)),
                            color = zColor,
                            modifier = Modifier.widthIn(min = 84.dp),
                        )
                        if (vbtEnabled) {
                            StatColumn(
                                label = stringResource(Res.string.hud_zone),
                                value = velocityZoneLabel(zone),
                                color = zColor,
                                modifier = Modifier.widthIn(min = 84.dp),
                            )
                        }
                        StatColumn(
                            label = stringResource(Res.string.hud_peak),
                            value = stringResource(
                                Res.string.hud_mcv_value,
                                formatMcv(latestBiomechanicsResult.velocity.peakVelocityMmS),
                            ),
                            color = zColor,
                            modifier = Modifier.widthIn(min = 84.dp),
                        )
                    }

                    // Velocity loss (only shown after rep 2)
                    val vloss = latestBiomechanicsResult.velocity.velocityLossPercent
                    if (vbtEnabled && vloss != null) {
                        VelocityLossIndicator(
                            currentLossPercent = vloss,
                            thresholdPercent = velocityLossThresholdPercent,
                            shouldStopSet = latestBiomechanicsResult.velocity.shouldStopSet,
                        )
                        val repsRemaining = latestBiomechanicsResult.velocity.estimatedRepsRemaining
                        if (repsRemaining != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                StatColumn(
                                    label = stringResource(Res.string.hud_est_reps_left),
                                    value = "$repsRemaining",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Load Section
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
            shape = MaterialTheme.shapes.medium,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(Res.string.hud_load_upper),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    letterSpacing = 1.sp,
                )
                if (useCompactAccessibility) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        StatColumn(
                            label = stringResource(Res.string.hud_left),
                            value = formatWeight(metric.loadA, weightUnit),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        StatColumn(
                            label = stringResource(Res.string.hud_right),
                            value = formatWeight(metric.loadB, weightUnit),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    StatColumn(
                        label = stringResource(Res.string.hud_total),
                        value = formatWeight(metric.totalLoad, weightUnit),
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        StatColumn(
                            label = stringResource(Res.string.hud_left),
                            value = formatWeight(metric.loadA, weightUnit),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        StatColumn(
                            label = stringResource(Res.string.hud_right),
                            value = formatWeight(metric.loadB, weightUnit),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        StatColumn(
                            label = stringResource(Res.string.hud_total),
                            value = formatWeight(metric.totalLoad, weightUnit),
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }
        }

        // Velocity Section
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
            shape = MaterialTheme.shapes.medium,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(Res.string.hud_velocity_upper),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    letterSpacing = 1.sp,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    StatColumn(
                        label = stringResource(Res.string.hud_left),
                        value = stringResource(Res.string.hud_velocity_value, metric.velocityA.toInt()),
                        color = MaterialTheme.colorScheme.secondary,
                    )
                    StatColumn(
                        label = stringResource(Res.string.hud_right),
                        value = stringResource(Res.string.hud_velocity_value, metric.velocityB.toInt()),
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }
        }

        // Position Section
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
            shape = MaterialTheme.shapes.medium,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(Res.string.hud_position_upper),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                    letterSpacing = 1.sp,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    StatColumn(
                        label = stringResource(Res.string.hud_left),
                        value = stringResource(Res.string.hud_position_value, metric.positionA.toInt()),
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                    StatColumn(
                        label = stringResource(Res.string.hud_right),
                        value = stringResource(Res.string.hud_position_value, metric.positionB.toInt()),
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
        }

        // Force Curve Mini-Graph (tap to expand)
        if (latestBiomechanicsResult != null &&
            latestBiomechanicsResult.forceCurve.normalizedForceN.isNotEmpty()
        ) {
            var showExpandedCurve by remember { mutableStateOf(false) }

            ForceCurveMiniGraph(
                forceCurveResult = latestBiomechanicsResult.forceCurve,
                onTapToExpand = { showExpandedCurve = true },
                modifier = Modifier.fillMaxWidth(),
            )

            if (showExpandedCurve) {
                ExpandedForceCurve(
                    forceCurveResult = latestBiomechanicsResult.forceCurve,
                    onDismiss = { showExpandedCurve = false },
                )
            }
        }
    }
}

@Composable
private fun VelocityLossIndicator(
    currentLossPercent: Float,
    thresholdPercent: Int,
    shouldStopSet: Boolean,
    modifier: Modifier = Modifier,
) {
    val maxDisplayPercent = (thresholdPercent * 1.5f).coerceAtMost(100f)
    val fillFraction = (currentLossPercent / maxDisplayPercent).coerceIn(0f, 1f)
    val thresholdFraction = (thresholdPercent.toFloat() / maxDisplayPercent).coerceIn(0f, 1f)

    val colors = AccessibilityTheme.colors
    val ratio = currentLossPercent / thresholdPercent
    val barColor = when {
        ratio < 0.5f -> colors.success
        ratio < 0.8f -> colors.warning
        else -> colors.error
    }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                stringResource(Res.string.hud_velocity_loss),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "${currentLossPercent.roundToInt()}% / $thresholdPercent%",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (shouldStopSet) FontWeight.Bold else FontWeight.Normal,
                color = if (shouldStopSet) colors.error else MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            // Fill bar
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fillFraction)
                    .clip(RoundedCornerShape(4.dp))
                    .background(barColor),
            )
            // Threshold marker line: fill to threshold fraction, align line at trailing edge
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(thresholdFraction),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(2.dp)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)),
                )
            }
        }
        if (shouldStopSet) {
            Text(
                stringResource(Res.string.hud_threshold_reached),
                style = MaterialTheme.typography.labelSmall,
                color = colors.error,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/**
 * Formats velocity from mm/s to m/s with 2 decimal places.
 * Uses integer arithmetic for KMP cross-platform safety (no String.format in commonMain).
 */
private fun formatMcv(mmPerSec: Float): String {
    val mPerSec = mmPerSec / 1000f
    val rounded = kotlin.math.round(mPerSec * 100f).toInt()
    val whole = rounded / 100
    val frac = rounded % 100
    return "$whole.${frac.toString().padStart(2, '0')}"
}

@Composable
private fun StatColumn(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = color,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

/**
 * Issue #190: Pause/Resume/Reset controls for timed exercise countdown.
 * Styled to match RestTimerCard button pattern. Pure UI — no BLE side effects.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExerciseTimerControls(
    isPaused: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onReset: () -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Pause/Resume toggle
        FilledTonalButton(
            onClick = if (isPaused) onResume else onPause,
            modifier = Modifier.heightIn(min = 48.dp),
            shape = MaterialTheme.shapes.medium,
            colors = if (isPaused) {
                ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                )
            } else {
                ButtonDefaults.filledTonalButtonColors()
            },
        ) {
            Icon(
                if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                contentDescription = stringResource(
                    if (isPaused) Res.string.hud_cd_resume_timer else Res.string.hud_cd_pause_timer,
                ),
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                stringResource(if (isPaused) Res.string.rest_resume else Res.string.rest_pause),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }

        // Reset button
        OutlinedButton(
            onClick = onReset,
            modifier = Modifier.heightIn(min = 48.dp),
            shape = MaterialTheme.shapes.medium,
        ) {
            Icon(
                Icons.Default.Replay,
                contentDescription = stringResource(Res.string.cd_reset_timer),
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                stringResource(Res.string.rest_reset),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/**
 * Issue #1392 — power-loss HUD readout (ui-spec §4).
 *
 * `Power-loss target · 20%` / `Max 20 working reps` (never a nominal `9 / 12`
 * fraction) plus the completed-vs-attempt identity line, rendered strictly from
 * [PowerLossHudUi] facts. Missing data shows `—` with a reason, never a zero.
 */
@Composable
private fun PowerLossHudReadout(hud: PowerLossHudUi) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                text = hud.targetReadback,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            if (hud.capReadback.isNotEmpty()) {
                Text(
                    text = hud.capReadback,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // Issue #1392 (P5 readback): the active set is read-only — the target is
        // edited before the next set, never from active-set UI.
        Text(
            text = com.devil.phoenixproject.presentation.powerloss.PowerLossUiCopy.TARGET_LOCKED,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = hud.completedLine,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Issue #1392 (ui-spec §4 power panel): label + primary loss, latest
        // lifting power, best-rep line, threshold line and the status text.
        // Strictly the projection's facts — missing data renders `—` with a
        // reason, never a fabricated zero (SD6).
        Text(
            text = "Power loss",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = hud.lossDisplay,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = hud.statusLine,
                style = MaterialTheme.typography.bodySmall,
                color = if (hud.nearLimit) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        Text(
            text = hud.latestPowerLine,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = hud.bestLine,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = hud.thresholdLine,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Conditional SD6 facts: invalid power + last-valid identity, trusted
        // short-ROM detail, warm-up note, committed Ending set… state.
        listOfNotNull(
            hud.invalidPowerLine,
            hud.lastValidLine,
            hud.shortRomLine,
            hud.referenceLimitedNote,
            hud.warmupNote,
            hud.endingLine,
            hud.referenceResetLine,
        ).forEach { line ->
            Text(
                text = line,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
