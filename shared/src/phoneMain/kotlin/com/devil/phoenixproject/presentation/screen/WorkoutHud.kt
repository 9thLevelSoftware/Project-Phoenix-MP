package com.devil.phoenixproject.presentation.screen

import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import projectphoenix.shared.generated.resources.hud_tab_stats
import projectphoenix.shared.generated.resources.hud_tab_demo
import projectphoenix.shared.generated.resources.hud_tab_set
import com.devil.phoenixproject.presentation.components.WorkoutProgressLine
import com.devil.phoenixproject.presentation.components.WorkoutProgressState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devil.phoenixproject.data.repository.AutoStopUiState
import com.devil.phoenixproject.data.repository.ExerciseImageEntity
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.domain.model.*
import com.devil.phoenixproject.domain.model.BiomechanicsRepResult
import com.devil.phoenixproject.presentation.components.AnimatedRepCounter
import com.devil.phoenixproject.presentation.components.AutoStopOverlay
import com.devil.phoenixproject.presentation.components.CircularForceGauge
import com.devil.phoenixproject.presentation.components.EnhancedCablePositionBar
import com.devil.phoenixproject.presentation.components.ExerciseDemoImage
import com.devil.phoenixproject.presentation.components.ExpandedForceCurve
import com.devil.phoenixproject.presentation.components.ForceCurveMiniGraph
import com.devil.phoenixproject.presentation.components.StableRepProgress
import com.devil.phoenixproject.presentation.util.CapWorkoutFontScale
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.ResponsiveDimensions
import com.devil.phoenixproject.presentation.util.SetTypeLabel
import com.devil.phoenixproject.presentation.util.WindowWidthSizeClass
import com.devil.phoenixproject.presentation.util.formatRackItemLine
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.presentation.util.setTypeLabel
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import com.devil.phoenixproject.ui.theme.velocityZoneColor
import com.devil.phoenixproject.ui.theme.velocityZoneLabel
import com.devil.phoenixproject.ui.theme.workoutCounterStyle
import com.devil.phoenixproject.util.CommandLimits
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*

/**
 * Workout Heads-Up Display (HUD)
 * Replaces the scrolling vertical list with a pinned, paged interface.
 *
 * Slots:
 * - Top Bar: Connection Status (Left), Phase/Mode (Center), Stop Button (Right)
 * - Center: Pager (Metrics | Demo | Stats) and the auto-stop warning
 * - Bottom Bar: Selected per-cable weight (Echo: level and eccentric load), rack context, page tabs
 *
 * Pages change only through the tabs: a glove or towel brushing the screen mid-set must not
 * replace the reps and gauge. Text scale is capped by [CapWorkoutFontScale].
 *
 * Exercise navigation is not offered here. Issue #125 keeps next-exercise
 * controls off while the machine is engaged, and WorkoutTab only composes this
 * HUD for [WorkoutState.Active].
 */
internal const val HUD_TOP_BAR_TAG = "hud-top-bar"
internal const val HUD_BOTTOM_BAR_TAG = "hud-bottom-bar"
internal const val HUD_FORCE_GAUGE_TAG = "hud-force-gauge"
private val MIN_STACKED_GAUGE = 160.dp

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
    kgToDisplay: (Float, WeightUnit) -> Float,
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
    autoStopState: AutoStopUiState = AutoStopUiState(),
    /** Routine progress and the Up next list; null for a single exercise or Just Lift. */
    workoutProgress: WorkoutProgressState? = null,
    modifier: Modifier = Modifier,
) {
    CapWorkoutFontScale {
        val isEchoMode = workoutParameters.isEchoMode
        val pagerState = rememberPagerState(pageCount = { 3 })
        val scope = rememberCoroutineScope()
        val topBarModeLabel = if (isCurrentExerciseBodyweight) "Bodyweight" else workoutParameters.programMode.displayName
        val currentRoutineExercise = loadedRoutine?.exercises?.getOrNull(currentExerciseIndex)
        val echoGaugeMaxKg = CommandLimits.maxWeightPerCableKg((connectionState as? ConnectionState.Connected)?.hardwareModel)

        Scaffold(
            modifier = modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            topBar = {
                HudTopBar(
                    connectionState = connectionState,
                    workoutMode = topBarModeLabel,
                    onStopWorkout = onStopWorkout,
                    progress = workoutProgress?.takeUnless { workoutParameters.isJustLift }?.let { state ->
                        { WorkoutProgressLine(state = state, compact = true, weightUnit = weightUnit, kgToDisplay = kgToDisplay) }
                    },
                )
            },
            bottomBar = {
                HudBottomBar(
                    workoutParameters = workoutParameters,
                    formatWeight = formatWeight,
                    weightUnit = weightUnit,
                    isCurrentExerciseBodyweight = isCurrentExerciseBodyweight,
                    rackLoadAdjustment = rackLoadAdjustment,
                    currentPage = pagerState.currentPage,
                    onSelectPage = { page -> scope.launch { pagerState.animateScrollToPage(page) } },
                )
            },
            containerColor = MaterialTheme.colorScheme.surface,
        ) { paddingValues ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
            ) {
                // Background Pager
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = false,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    when (page) {
                        0 -> {
                            // Derive exercise info for display
                            val exerciseName = currentRoutineExercise?.exercise?.name
                            val totalSets = currentRoutineExercise?.setReps?.size ?: 0

                            ExecutionPage(
                                metric = metric,
                                repCount = repCount,
                                weightUnit = weightUnit,
                                kgToDisplay = kgToDisplay,
                                workoutParameters = workoutParameters,
                                isEchoMode = isEchoMode,
                                echoForceKgMax = currentHeuristicKgMax,
                                echoGaugeMaxKg = echoGaugeMaxKg,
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
                val activePositionThresholdMm = 50f // Match handle detection threshold
                val activeVelocityThresholdMms = 20.0 // Match auto-start velocity threshold
                val activeRangeThresholdMm = 20f // Lower than ROM threshold for early visibility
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
                        label = "L",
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
                        label = "R",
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

                AutoStopOverlay(
                    autoStopState = autoStopState,
                    isJustLift = workoutParameters.isJustLift,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp),
                )
            }
        }
    }
}

@Composable
private fun HudTopBar(
    connectionState: ConnectionState,
    workoutMode: String,
    onStopWorkout: () -> Unit,
    progress: (@Composable () -> Unit)? = null,
) {
    val windowSizeClass = LocalWindowSizeClass.current
    val buttonHeight = when (windowSizeClass.widthSizeClass) {
        WindowWidthSizeClass.Expanded -> 80.dp
        WindowWidthSizeClass.Medium -> 72.dp
        WindowWidthSizeClass.Compact -> 64.dp
    }
    val stopWorkoutLabel = stringResource(Res.string.cd_stop_workout)
    Row(
        modifier = Modifier
            .testTag(HUD_TOP_BAR_TAG)
            .fillMaxWidth()
            .statusBarsPadding()
            .heightIn(min = buttonHeight)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left: Connection Status (Small Dot), mode and, in a routine, what's left.
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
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
            progress?.invoke()
        }

        // Right: STOP Button
        Row(verticalAlignment = Alignment.CenterVertically) {
            // STOP Button (Prominent)
            Button(
                onClick = onStopWorkout,
                modifier = Modifier
                    .heightIn(min = 56.dp)
                    .semantics { contentDescription = stopWorkoutLabel },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                shape = MaterialTheme.shapes.medium,
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 0.dp),
            ) {
                Icon(Icons.Default.Stop, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(Res.string.stop_label), fontWeight = FontWeight.Bold)
            }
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
    currentPage: Int,
    onSelectPage: (Int) -> Unit,
) {
    Surface(
        modifier = Modifier.testTag(HUD_BOTTOM_BAR_TAG),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        shadowElevation = 8.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val selectedDisplayKg = workoutParameters.weightPerCableKg
            val rackContext = formatRackItemLine(
                items = rackLoadAdjustment.selectedItems,
                weightUnit = weightUnit,
                formatWeight = formatWeight,
            )
            Column(modifier = Modifier.weight(1f)) {
                if (isCurrentExerciseBodyweight) {
                    Text(
                        "Bodyweight",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "No machine load",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                } else if (workoutParameters.isEchoMode) {
                    Text(
                        stringResource(Res.string.hud_echo_eccentric, eccentricLoadLabel(workoutParameters.eccentricLoad)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        echoLevelLabel(workoutParameters.echoLevel),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                } else {
                    Text(
                        "Weight/cable",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        formatWeight(selectedDisplayKg, weightUnit),
                        style = MaterialTheme.typography.titleLarge,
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
            HudPageTabs(currentPage = currentPage, onSelect = onSelectPage)
        }
    }
}

internal fun hudTabLabelTag(page: Int) = "hud-tab-label-$page"

/** Test-only: told whether each tab label's text ran wider than its layout. Null in the app. */
internal var hudTabLabelOverflowProbe: ((page: Int, overflowed: Boolean) -> Unit)? = null

@Composable
private fun HudPageTabs(currentPage: Int, onSelect: (Int) -> Unit) {
    val tabs = listOf(
        Triple(Icons.Default.FitnessCenter, stringResource(Res.string.hud_tab_set), stringResource(Res.string.hud_page_workout)),
        Triple(Icons.Default.PlayCircle, stringResource(Res.string.hud_tab_demo), stringResource(Res.string.hud_page_demo)),
        Triple(Icons.Default.Analytics, stringResource(Res.string.hud_tab_stats), stringResource(Res.string.hud_page_stats)),
    )
    // Labelled so the highlighted icon reads as "you are on this page", not as a dead button.
    Row(Modifier.selectableGroup()) {
        tabs.forEachIndexed { page, (icon, label, description) ->
            val selected = page == currentPage
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .sizeIn(minWidth = 52.dp, minHeight = 48.dp)
                    .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(page) })
                    .semantics { contentDescription = description },
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                        .size(20.dp),
                )
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    // Never clipped or ellipsized, so its bounds show whether it fits.
                    softWrap = false,
                    overflow = TextOverflow.Visible,
                    onTextLayout = { layout -> hudTabLabelOverflowProbe?.invoke(page, layout.didOverflowWidth || layout.multiParagraph.didExceedMaxLines) },
                    // The tab already carries the full name ("Exercise demo"); don't read both.
                    // The tag is for layout tests only; screen readers don't announce it.
                    modifier = Modifier.clearAndSetSemantics { testTag = hudTabLabelTag(page) },
                )
            }
        }
    }
}

@Composable
private fun ExecutionPage(
    metric: WorkoutMetric?,
    repCount: RepCount,
    weightUnit: WeightUnit,
    kgToDisplay: (Float, WeightUnit) -> Float,
    workoutParameters: WorkoutParameters,
    isEchoMode: Boolean = false,
    echoForceKgMax: Float = 0f, // Echo mode: actual measured force per cable (kg)
    echoGaugeMaxKg: Float,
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
    val headerName = exerciseName?.takeUnless { workoutParameters.isJustLift }
    val header = @Composable { name: String, nameStyle: TextStyle, maxNameLines: Int ->
        Text(
            text = name,
            style = nameStyle,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = maxNameLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Set Counter: "Set X / Y" - prominent secondary text
        if (totalSets > 0) {
            Text(
                text = "Set ${currentSetIndex + 1} / $totalSets",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Issue #646: set-type badge (Warmup Reps / Warm-up Set N / Working Set)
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
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
        )
    }
    val timerControls = @Composable {
        ExerciseTimerControls(
            isPaused = isExerciseTimerPaused,
            onPause = onPauseExerciseTimer,
            onResume = onResumeExerciseTimer,
            onReset = onResetExerciseTimer,
        )
    }
    val repSection = @Composable { counterStyle: TextStyle ->
        // Issue #192: Show countdown timer for timed exercises, rep counter for normal exercises
        val timedRemainingSeconds = timedExerciseRemainingSeconds
        if (isCurrentExerciseBodyweight) {
            Text(
                "TIME",
                style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 2.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val remainingSeconds = timedExerciseRemainingSeconds
            Text(
                text = remainingSeconds?.let { "${it}s" } ?: "—",
                style = counterStyle,
                color = if ((remainingSeconds ?: Int.MAX_VALUE) <= 5) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                },
            )

            // Issue #190: Timer control buttons for bodyweight timed exercises
            if (timedExerciseRemainingSeconds != null) {
                Spacer(modifier = Modifier.height(12.dp))
                timerControls()
            }
        } else if (timedRemainingSeconds != null) {
            // Timed cable sets still count reps, so the reps sit beside the time on one row.
            val labelStyle = MaterialTheme.typography.labelLarge.copy(letterSpacing = 2.sp)
            val timeText = "${timedRemainingSeconds}s"
            val timeStyle = counterStyle.copy(
                fontSize = counterStyle.fontSize * 0.6f,
                lineHeight = counterStyle.lineHeight * 0.6f,
            )
            val repsLabel = if (repCount.isWarmupComplete) "REPS" else "WARMUP"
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
            val repStyle = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold).ignoringFontScale()
            val gap = 8.dp
            val measurer = rememberTextMeasurer()
            BoxWithConstraints {
                fun columnWidth(label: String, value: String, style: TextStyle) =
                    maxOf(measurer.measure(label, labelStyle).size.width, measurer.measure(value, style).size.width)
                val density = LocalDensity.current
                val scale = (10 downTo 5).map { it / 10f }.firstOrNull { s ->
                    val rowWidth = columnWidth("TIME", timeText, timeStyle.scaledBy(s)) +
                        columnWidth(repsLabel, repText, repStyle.scaledBy(s))
                    with(density) { rowWidth.toDp() } + gap <= maxWidth
                } ?: 0.5f
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    LabeledCounter(
                        label = "TIME",
                        labelStyle = labelStyle,
                        value = timeText,
                        valueStyle = timeStyle.scaledBy(scale),
                        color = if (timedRemainingSeconds <= 5) {
                            MaterialTheme.colorScheme.error // Highlight last 5 seconds
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                    LabeledCounter(repsLabel, labelStyle, repText, repStyle.scaledBy(scale), MaterialTheme.colorScheme.onSurface)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            // Issue #190: Timer control buttons for timed cable exercises
            timerControls()
        } else {
            // Issue #163: animated working-rep counter. Between reps it shows the confirmed
            // count; the stable "X / Y" line below it only appears for fixed-rep sets.
            Text(
                if (repCount.isWarmupComplete) "REP" else "WARMUP",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                letterSpacing = 2.sp,
            )

            if (repCount.isWarmupComplete) {
                AnimatedRepCounter(
                    nextRepNumber = repCount.workingReps + 1,
                    phase = repCount.activeRepPhase,
                    phaseProgress = repCount.phaseProgress,
                    confirmedReps = repCount.workingReps,
                    targetReps = workoutParameters.reps,
                    style = counterStyle,
                )

                if (!workoutParameters.isJustLift && !workoutParameters.isAMRAP && workoutParameters.reps > 0) {
                    Spacer(modifier = Modifier.height(8.dp))
                    StableRepProgress(
                        confirmedReps = repCount.workingReps,
                        targetReps = workoutParameters.reps,
                    )
                }
            } else {
                // Warmup counter (non-animated)
                Text(
                    text = "${repCount.warmupReps} / ${workoutParameters.warmupReps}",
                    style = counterStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    val forceSection = @Composable { gaugeSize: Dp ->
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
            // Echo has no selected weight, so its ring spans the trainer's per-cable ceiling.
            val gaugeMax = if (isEchoMode) {
                echoGaugeMaxKg
            } else {
                (workoutParameters.weightPerCableKg * 1.5f).coerceAtLeast(20f)
            }

            // For Echo mode: show "—" when force data isn't available yet (Issue #52)
            // This prevents showing "0 kg" during initial reps before heuristic data populates
            val forceLabel = if (isEchoMode && perCableKg <= 0f) {
                "—"
            } else {
                kgToDisplay(perCableKg, weightUnit).roundToInt().toString()
            }
            val unitLabel = stringResource(if (weightUnit == WeightUnit.KG) Res.string.label_kg else Res.string.label_lbs)

            CircularForceGauge(
                currentForce = perCableKg,
                maxForce = gaugeMax,
                velocity = maxOf(metric.velocityA, metric.velocityB, compareBy<Double> { abs(it) }),
                label = forceLabel,
                subLabel = stringResource(Res.string.hud_gauge_unit_per_cable, unitLabel),
                modifier = Modifier.size(gaugeSize).testTag(HUD_FORCE_GAUGE_TAG),
            )
        } else if (isCurrentExerciseBodyweight) {
            Text(
                "Bodyweight exercise",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(stringResource(Res.string.waiting_for_data), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val gaugeBaseSize = ResponsiveDimensions.componentSize(baseSize = 200.dp)
        if (maxWidth > maxHeight) {
            val sidePadding = 32.dp
            val gaugeSize = minOf(gaugeBaseSize, maxHeight - 16.dp, (maxWidth - sidePadding * 2) / 3)
            val counterStyle = workoutCounterStyle.copy(fontSize = 88.sp, lineHeight = 94.sp).ignoringFontScale()
            val nameStyle = MaterialTheme.typography.titleLarge
            val measurer = rememberTextMeasurer()
            val nameLines = with(LocalDensity.current) {
                val nameLine = measurer.measure("A", nameStyle).size.height.toDp()
                val setTypeLine = measurer.measure("A", MaterialTheme.typography.labelLarge).size.height.toDp()
                val setLine = if (totalSets > 0) nameLine else 0.dp
                ((maxHeight - 8.dp - setLine - setTypeLine) / nameLine).toInt().coerceIn(1, 3)
            }
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = sidePadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (headerName != null) {
                    HudPane { header(headerName, nameStyle, nameLines) }
                }
                HudPane {
                    repSection(counterStyle)
                }
                HudPane { forceSection(gaugeSize) }
            }
        } else {
            val counterStyle = workoutCounterStyle.ignoringFontScale()
            PortraitExecutionLayout(
                header = headerName?.let { name -> @Composable { header(name, MaterialTheme.typography.headlineMedium, 2) } },
                reps = { repSection(counterStyle) },
                gauge = { forceSection(gaugeBaseSize) },
                maxGaugeSize = gaugeBaseSize,
                // Clear of the 24 dp cable bars on both edges.
                modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
            )
        }
    }
}

/** The counters are already display-sized, so they keep their size instead of growing with the text scale. */
@Composable
private fun TextStyle.ignoringFontScale(): TextStyle = with(LocalDensity.current) {
    copy(fontSize = fontSize.value.dp.toSp(), lineHeight = lineHeight.value.dp.toSp())
}

private fun TextStyle.scaledBy(scale: Float): TextStyle = copy(fontSize = fontSize * scale, lineHeight = lineHeight * scale)

@Composable
private fun LabeledCounter(label: String, labelStyle: TextStyle, value: String, valueStyle: TextStyle, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = labelStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = valueStyle, color = color)
    }
}

/**
 * Header, then reps above the gauge. When that leaves the gauge too little height (a small
 * phone or large text), the gauge moves beside the reps instead, sized from the space left.
 */
@Composable
private fun PortraitExecutionLayout(
    header: (@Composable () -> Unit)?,
    reps: @Composable () -> Unit,
    gauge: @Composable () -> Unit,
    maxGaugeSize: Dp,
    modifier: Modifier = Modifier,
) {
    val slot = @Composable { content: @Composable () -> Unit ->
        Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
    val headerSlot: @Composable () -> Unit = { if (header != null) slot(header) }
    val repsSlot: @Composable () -> Unit = { slot(reps) }
    val gaugeSlot: @Composable () -> Unit = { slot(gauge) }
    Layout(
        contents = listOf(headerSlot, repsSlot, gaugeSlot),
        modifier = modifier,
    ) { (headerMeasurables, repsMeasurables, gaugeMeasurables), constraints ->
        val gap = 16.dp.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val headerPlaceable = headerMeasurables.firstOrNull()?.measure(loose)
        val headerHeight = headerPlaceable?.let { it.height + gap } ?: 0
        val repsPlaceable = repsMeasurables.first().measure(loose.copy(maxHeight = (height - headerHeight).coerceAtLeast(0)))
        val maxGauge = minOf(maxGaugeSize.roundToPx(), width)
        val stackedRoom = height - headerHeight - repsPlaceable.height - gap
        val besideRoom = minOf(width - repsPlaceable.width - gap, height - headerHeight)
        val stacked = stackedRoom >= minOf(MIN_STACKED_GAUGE.roundToPx(), maxGauge) || stackedRoom >= besideRoom
        val gaugeSide = (if (stacked) stackedRoom else besideRoom).coerceIn(0, maxGauge)
        val gaugePlaceable = gaugeMeasurables.first().measure(Constraints(maxWidth = gaugeSide, maxHeight = gaugeSide))
        val bodyHeight = if (stacked) {
            repsPlaceable.height + gap + gaugePlaceable.height
        } else {
            maxOf(repsPlaceable.height, gaugePlaceable.height)
        }
        layout(width, height) {
            val top = ((height - headerHeight - bodyHeight) / 2).coerceAtLeast(0)
            headerPlaceable?.let { it.placeRelative((width - it.width) / 2, top) }
            val bodyTop = top + headerHeight
            if (stacked) {
                repsPlaceable.placeRelative((width - repsPlaceable.width) / 2, bodyTop)
                gaugePlaceable.placeRelative((width - gaugePlaceable.width) / 2, bodyTop + repsPlaceable.height + gap)
            } else {
                val left = (width - repsPlaceable.width - gap - gaugePlaceable.width) / 2
                repsPlaceable.placeRelative(left, bodyTop + (bodyHeight - repsPlaceable.height) / 2)
                gaugePlaceable.placeRelative(
                    left + repsPlaceable.width + gap,
                    bodyTop + (bodyHeight - gaugePlaceable.height) / 2,
                )
            }
        }
    }
}

@Composable
private fun RowScope.HudPane(content: @Composable ColumnScope.() -> Unit) {
    Box(
        modifier = Modifier.weight(1f).fillMaxHeight(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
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
                    "No machine metrics for bodyweight",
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
                    "Waiting for Metrics...",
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
            "Live Stats",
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
                        "MEAN CONCENTRIC VELOCITY",
                        style = MaterialTheme.typography.labelMedium,
                        color = zColor,
                        letterSpacing = 1.sp,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        StatColumn(
                            label = "MCV",
                            value = "${formatMcv(mcv)} m/s",
                            color = zColor,
                        )
                        if (vbtEnabled) {
                            StatColumn(
                                label = "Zone",
                                value = velocityZoneLabel(zone),
                                color = zColor,
                            )
                        }
                        StatColumn(
                            label = "Peak",
                            value = "${formatMcv(latestBiomechanicsResult.velocity.peakVelocityMmS)} m/s",
                            color = zColor,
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
                                    label = "Est. Reps Left",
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
                    "LOAD",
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
                            label = "Left",
                            value = formatWeight(metric.loadA, weightUnit),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        StatColumn(
                            label = "Right",
                            value = formatWeight(metric.loadB, weightUnit),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    StatColumn(
                        label = "Total",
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
                            label = "Left",
                            value = formatWeight(metric.loadA, weightUnit),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        StatColumn(
                            label = "Right",
                            value = formatWeight(metric.loadB, weightUnit),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        StatColumn(
                            label = "Total",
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
                    "VELOCITY",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    letterSpacing = 1.sp,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    StatColumn(
                        label = "Left",
                        value = "${metric.velocityA.toInt()} mm/s",
                        color = MaterialTheme.colorScheme.secondary,
                    )
                    StatColumn(
                        label = "Right",
                        value = "${metric.velocityB.toInt()} mm/s",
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
                    "POSITION",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                    letterSpacing = 1.sp,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    StatColumn(
                        label = "Left",
                        value = "${metric.positionA.toInt()} mm",
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                    StatColumn(
                        label = "Right",
                        value = "${metric.positionB.toInt()} mm",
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
                "Velocity Loss",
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
                "THRESHOLD REACHED",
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
    val toggleLabel = if (isPaused) "Resume" else "Pause"
    val labelStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
    val padding = 12.dp
    val iconSize = 20.dp
    val iconGap = 4.dp
    val buttonGap = 12.dp
    val measurer = rememberTextMeasurer()
    BoxWithConstraints {
        val labelsWidth = with(LocalDensity.current) {
            (listOf("Pause", "Resume").maxOf { measurer.measure(it, labelStyle).size.width } + measurer.measure("Reset", labelStyle).size.width).toDp()
        }
        val showLabels = labelsWidth + (padding * 2 + iconSize + iconGap) * 2 + buttonGap <= maxWidth
        val content = @Composable { icon: ImageVector, description: String, label: String ->
            Icon(icon, contentDescription = description, modifier = Modifier.size(iconSize))
            if (showLabels) {
                Spacer(modifier = Modifier.width(iconGap))
                Text(label, style = labelStyle)
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(buttonGap, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = if (isPaused) onResume else onPause,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.medium,
                contentPadding = PaddingValues(horizontal = padding, vertical = 8.dp),
                colors = if (isPaused) {
                    ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    )
                } else {
                    ButtonDefaults.filledTonalButtonColors()
                },
            ) {
                content(
                    if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                    if (isPaused) "Resume Timer" else "Pause Timer",
                    toggleLabel,
                )
            }
            OutlinedButton(
                onClick = onReset,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.medium,
                contentPadding = PaddingValues(horizontal = padding, vertical = 8.dp),
            ) {
                content(Icons.Default.Replay, "Reset Timer", "Reset")
            }
        }
    }
}
