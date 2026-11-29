package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.devil.phoenixproject.data.repository.TrainingCycleRepository
import com.devil.phoenixproject.domain.model.CycleProgress
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.TrainingCycle
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.presentation.manager.GroupedRoutineHistoryItem
import com.devil.phoenixproject.presentation.manager.HistoryItem
import com.devil.phoenixproject.presentation.manager.SingleSessionHistoryItem
import com.devil.phoenixproject.presentation.util.AchievedLoadPresentation
import com.devil.phoenixproject.presentation.components.AnimatedActionButton
import com.devil.phoenixproject.presentation.components.IconAnimation
import com.devil.phoenixproject.presentation.navigation.NavigationRoutes
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.WindowHeightSizeClass
import com.devil.phoenixproject.presentation.util.WindowWidthSizeClass
import com.devil.phoenixproject.presentation.viewmodel.MainViewModel
import com.devil.phoenixproject.presentation.viewmodel.RoutineResumeEntryPoint
import com.devil.phoenixproject.ui.theme.screenBackgroundBrush
import com.devil.phoenixproject.util.KmpUtils
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.cd_start_workout
import projectphoenix.shared.generated.resources.cd_streak
import projectphoenix.shared.generated.resources.cycles_day_numbered
import projectphoenix.shared.generated.resources.home_action_cycles
import projectphoenix.shared.generated.resources.home_action_routines
import projectphoenix.shared.generated.resources.home_cd_open_cycles
import projectphoenix.shared.generated.resources.home_cd_open_just_lift
import projectphoenix.shared.generated.resources.home_cd_open_routines
import projectphoenix.shared.generated.resources.home_cd_open_single_exercise
import projectphoenix.shared.generated.resources.home_cycle_day_named
import projectphoenix.shared.generated.resources.home_cycle_day_numbered
import projectphoenix.shared.generated.resources.home_no_recent_workouts
import projectphoenix.shared.generated.resources.home_no_routine_assigned
import projectphoenix.shared.generated.resources.home_recent_activity
import projectphoenix.shared.generated.resources.home_recent_activity_date_pattern
import projectphoenix.shared.generated.resources.home_recent_activity_date_time_separator
import projectphoenix.shared.generated.resources.home_recent_activity_group_detail
import projectphoenix.shared.generated.resources.home_recent_activity_many_reps
import projectphoenix.shared.generated.resources.home_recent_activity_many_sets
import projectphoenix.shared.generated.resources.home_recent_activity_one_rep
import projectphoenix.shared.generated.resources.home_recent_activity_one_set
import projectphoenix.shared.generated.resources.home_recent_activity_time_pattern
import projectphoenix.shared.generated.resources.home_workout_session_fallback
import projectphoenix.shared.generated.resources.just_lift
import projectphoenix.shared.generated.resources.partner_entry
import projectphoenix.shared.generated.resources.nav_single_exercise
import projectphoenix.shared.generated.resources.start_workout
import projectphoenix.shared.generated.resources.weekday_initial_fri
import projectphoenix.shared.generated.resources.weekday_initial_mon
import projectphoenix.shared.generated.resources.weekday_initial_sat
import projectphoenix.shared.generated.resources.weekday_initial_sun
import projectphoenix.shared.generated.resources.weekday_initial_thu
import projectphoenix.shared.generated.resources.weekday_initial_tue
import projectphoenix.shared.generated.resources.weekday_initial_wed

private const val HOME_CONTENT_MAX_WIDTH = 720

@Composable
fun HomeScreen(navController: NavController, viewModel: MainViewModel, onPartnerSetup: (() -> Unit)? = null) {
    val routines by viewModel.routines.collectAsState()
    val workoutStreak by viewModel.workoutStreak.collectAsState()
    val recentSessions by viewModel.allWorkoutSessions.collectAsState()
    val recentActivityHistory by viewModel.groupedWorkoutHistory.collectAsState()
    val weightUnit by viewModel.weightUnit.collectAsState()

    val cycleRepository: TrainingCycleRepository = koinInject()
    val userProfileRepository: com.devil.phoenixproject.data.repository.UserProfileRepository = koinInject()
    val activeProfile by userProfileRepository.activeProfile.collectAsState()
    val profileId = activeProfile?.id ?: "default"
    val activeCycle by cycleRepository.getActiveCycle(profileId).collectAsState(initial = null)
    var cycleProgress by remember { mutableStateOf<CycleProgress?>(null) }
    val routineResume = rememberRoutineResumeLauncher()

    LaunchedEffect(activeCycle) {
        // Issue #549: route the Home banner through `checkAndAutoAdvance` so the cycle banner
        // refreshes to the current day on initial Home load. Previously this called
        // `getCycleProgress` directly, which is a pure read and never reconciles
        // `lastAdvancedAt` against the current calendar day. `TrainingCyclesScreen` is the only
        // other production caller of `checkAndAutoAdvance` — that is exactly why the reporter's
        // tap-Cycles-then-back workaround refreshed the banner.
        cycleProgress = activeCycle?.let { cycle -> runCatching { loadHomeCycleProgress(cycleRepository, cycle) }.getOrNull() }
    }

    LaunchedEffect(Unit) {
        viewModel.updateTopBarTitle("")
    }

    val currentCycleDayNumber = cycleProgress?.currentDayNumber ?: 1
    val currentCycleDay = remember(activeCycle, currentCycleDayNumber) {
        activeCycle?.days?.find { it.dayNumber == currentCycleDayNumber }
    }
    val currentCycleRoutine = remember(currentCycleDay?.routineId, routines) {
        currentCycleDay?.routineId?.let { routineId ->
            routines.find { it.id == routineId }
        }
    }
    val fontScale = LocalDensity.current.fontScale
    val platformAccessibilitySettings = LocalPlatformAccessibilitySettings.current
    val windowSizeClass = LocalWindowSizeClass.current
    val stackedShortcuts = fontScale >= 1.15f || platformAccessibilitySettings.boldTextEnabled
    val compactVerticalSpace = windowSizeClass.heightSizeClass == WindowHeightSizeClass.Compact && !stackedShortcuts
    val cycle = activeCycle
    val runnableCycleStart = if (
        cycle != null &&
        currentCycleDay?.isRestDay != true &&
        currentCycleDay?.routineId != null &&
        currentCycleRoutine != null
    ) {
        CycleStartRequest(
            routineId = currentCycleRoutine.id,
            cycleId = cycle.id,
            dayNumber = currentCycleDayNumber,
        )
    } else {
        null
    }

    fun startCycleWorkout(request: CycleStartRequest) {
        val routine = routines.find { it.id == request.routineId } ?: return
        routineResume.launchCycleRoutine(
            routine = routine,
            cycleId = request.cycleId,
            dayNumber = request.dayNumber,
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(screenBackgroundBrush()),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(if (compactVerticalSpace) 10.dp else 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "launch-pad") {
                HomeLaunchPad(
                    activeCycle = activeCycle,
                    currentDayNumber = currentCycleDayNumber,
                    currentDayName = currentCycleDay?.name,
                    currentRoutine = currentCycleRoutine,
                    runnableCycleStart = runnableCycleStart,
                    stackedShortcuts = stackedShortcuts,
                    compactVerticalSpace = compactVerticalSpace,
                    onStartCycleWorkout = ::startCycleWorkout,
                    onJustLift = { navController.navigate(NavigationRoutes.JustLift.route) },
                    onSingleExercise = { navController.navigate(NavigationRoutes.SingleExercise.route) },
                    onRoutines = { navController.navigate(NavigationRoutes.DailyRoutines.route) },
                    onCycles = { navController.navigate(NavigationRoutes.TrainingCycles.route) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = HOME_CONTENT_MAX_WIDTH.dp),
                )
            }

            if (onPartnerSetup != null) {
                item(key = "partner-setup") {
                    OutlinedButton(onPartnerSetup, Modifier.widthIn(max = HOME_CONTENT_MAX_WIDTH.dp).fillMaxWidth()) {
                        Text(stringResource(Res.string.partner_entry))
                    }
                }
            }

            item(key = "weekly-compliance") {
                WeeklyComplianceStrip(
                    history = recentSessions,
                    workoutStreak = workoutStreak,
                    compact = compactVerticalSpace,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = HOME_CONTENT_MAX_WIDTH.dp),
                )
            }

            item(key = "recent-activity") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = HOME_CONTENT_MAX_WIDTH.dp),
                ) {
                    Text(
                        stringResource(Res.string.home_recent_activity),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    HomeRecentActivityContent(
                        history = recentActivityHistory,
                        weightUnit = weightUnit,
                        onExerciseClick = { exerciseId ->
                            navController.navigate(NavigationRoutes.SingleExerciseForExercise.createRoute(exerciseId))
                        },
                    )
                }
            }
        }

        // Home resumes the cycle day into the active workout or set-ready screen.
        RoutineResumeDialogHost(
            launcher = routineResume,
            viewModel = viewModel,
            entryPoint = RoutineResumeEntryPoint.HOME_CYCLE,
            onNavigateActiveWorkout = {
                navController.navigate(NavigationRoutes.ActiveWorkout.route)
            },
            onNavigateSetReady = {
                navController.navigate(NavigationRoutes.SetReady.route)
            },
        )
    }
}

@Composable
private fun HomeLaunchPad(
    activeCycle: TrainingCycle?,
    currentDayNumber: Int,
    currentDayName: String?,
    currentRoutine: Routine?,
    runnableCycleStart: CycleStartRequest?,
    stackedShortcuts: Boolean,
    compactVerticalSpace: Boolean,
    onStartCycleWorkout: (CycleStartRequest) -> Unit,
    onJustLift: () -> Unit,
    onSingleExercise: () -> Unit,
    onRoutines: () -> Unit,
    onCycles: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cycleStatus = activeCycle?.let { cycle ->
        when {
            runnableCycleStart != null && currentRoutine != null -> currentRoutine.name
            currentDayName != null -> stringResource(Res.string.home_cycle_day_named, currentDayName, cycle.name)
            else -> stringResource(Res.string.home_cycle_day_numbered, currentDayNumber, cycle.name)
        }
    }
    val primaryHeight = if (compactVerticalSpace) 56.dp else 72.dp
    val shortcutHeight = if (compactVerticalSpace) 48.dp else 60.dp
    val launchSpacing = if (compactVerticalSpace) 6.dp else 10.dp
    val startWorkoutLabel = stringResource(Res.string.start_workout)
    val startWorkoutContentDescription = stringResource(Res.string.cd_start_workout)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(launchSpacing),
    ) {
        val cycleStart = runnableCycleStart
        if (cycleStart != null && currentRoutine != null) {
            AnimatedActionButton(
                label = startWorkoutLabel,
                supportingText = cycleStatus,
                icon = Icons.Default.PlayArrow,
                onClick = {
                    onStartCycleWorkout(cycleStart)
                },
                isPrimary = true,
                iconAnimation = IconAnimation.PULSE,
                contentDescription = startWorkoutContentDescription,
                heightOverride = primaryHeight,
                allowTwoLineLabel = true,
            )
        }

        ShortcutActions(
            actions = buildHomeShortcutActions(
                onSingleExercise = onSingleExercise,
                onRoutines = onRoutines,
                onCycles = onCycles,
                singleExerciseLabel = stringResource(Res.string.nav_single_exercise),
                singleExerciseContentDescription = stringResource(Res.string.home_cd_open_single_exercise),
                routinesLabel = stringResource(Res.string.home_action_routines),
                routinesContentDescription = stringResource(Res.string.home_cd_open_routines),
                cyclesLabel = stringResource(Res.string.home_action_cycles),
                cyclesContentDescription = stringResource(Res.string.home_cd_open_cycles),
            ),
            stacked = stackedShortcuts,
            buttonHeight = shortcutHeight,
        )

        AnimatedActionButton(
            label = stringResource(Res.string.just_lift),
            icon = Icons.Default.LocalFireDepartment,
            onClick = onJustLift,
            isPrimary = true,
            isFireButton = true,
            iconAnimation = IconAnimation.FIRE,
            contentDescription = stringResource(Res.string.home_cd_open_just_lift),
            heightOverride = primaryHeight,
            allowTwoLineLabel = true,
        )

        if (activeCycle != null) {
            CycleContextRow(
                cycle = activeCycle,
                dayNumber = currentDayNumber,
                dayName = currentDayName,
                routineName = currentRoutine?.name,
                onClick = onCycles,
            )
        }
    }
}

@Composable
private fun ShortcutActions(actions: List<HomeActionSpec>, stacked: Boolean, buttonHeight: androidx.compose.ui.unit.Dp) {
    val isWideScreen = LocalWindowSizeClass.current.widthSizeClass != WindowWidthSizeClass.Compact
    if (stacked) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            actions.forEach { action ->
                AnimatedActionButton(
                    label = action.label,
                    icon = action.icon,
                    onClick = action.onClick,
                    isPrimary = false,
                    iconAnimation = action.iconAnimation,
                    contentDescription = action.contentDescription,
                    heightOverride = buttonHeight,
                    allowTwoLineLabel = true,
                    enabled = action.enabled,
                )
            }
        }
    } else if (isWideScreen && actions.size <= 3) {
        // C-14: Balanced equal-width 3-up pill row on Medium/Expanded widths
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            actions.forEach { action ->
                AnimatedActionButton(
                    label = action.label,
                    icon = action.icon,
                    onClick = action.onClick,
                    isPrimary = false,
                    iconAnimation = action.iconAnimation,
                    contentDescription = action.contentDescription,
                    heightOverride = buttonHeight,
                    allowTwoLineLabel = true,
                    enabled = action.enabled,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    } else {
        // C-14: On compact phones, pair the top 2 and span any trailing odd action cleanly full width
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            actions.chunked(2).forEach { rowActions ->
                if (rowActions.size == 1) {
                    val action = rowActions.first()
                    AnimatedActionButton(
                        label = action.label,
                        icon = action.icon,
                        onClick = action.onClick,
                        isPrimary = false,
                        iconAnimation = action.iconAnimation,
                        contentDescription = action.contentDescription,
                        heightOverride = buttonHeight,
                        allowTwoLineLabel = true,
                        enabled = action.enabled,
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowActions.forEach { action ->
                            AnimatedActionButton(
                                label = action.label,
                                icon = action.icon,
                                onClick = action.onClick,
                                isPrimary = false,
                                iconAnimation = action.iconAnimation,
                                contentDescription = action.contentDescription,
                                heightOverride = buttonHeight,
                                allowTwoLineLabel = true,
                                enabled = action.enabled,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CycleContextRow(cycle: TrainingCycle, dayNumber: Int, dayName: String?, routineName: String?, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = cycle.name,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = listOfNotNull(
                        stringResource(Res.string.cycles_day_numbered, dayNumber),
                        dayName,
                        routineName ?: stringResource(Res.string.home_no_routine_assigned),
                    ).joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun WeeklyComplianceStrip(
    history: List<WorkoutSession>,
    workoutStreak: Int?,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val today = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
    val mondayOffset = today.dayOfWeek.ordinal
    val mondayEpochDays = today.toEpochDays() - mondayOffset
    val weekDays = (0..6).map { LocalDate.fromEpochDays(mondayEpochDays + it) }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            weekDays.forEach { date ->
                val hasWorkout = history.any { session ->
                    val sessionDate = Instant.fromEpochMilliseconds(session.timestamp)
                        .toLocalDateTime(TimeZone.currentSystemDefault()).date
                    sessionDate == date
                }

                val weekdayLetter = when (date.dayOfWeek) {
                    DayOfWeek.MONDAY -> stringResource(Res.string.weekday_initial_mon)
                    DayOfWeek.TUESDAY -> stringResource(Res.string.weekday_initial_tue)
                    DayOfWeek.WEDNESDAY -> stringResource(Res.string.weekday_initial_wed)
                    DayOfWeek.THURSDAY -> stringResource(Res.string.weekday_initial_thu)
                    DayOfWeek.FRIDAY -> stringResource(Res.string.weekday_initial_fri)
                    DayOfWeek.SATURDAY -> stringResource(Res.string.weekday_initial_sat)
                    DayOfWeek.SUNDAY -> stringResource(Res.string.weekday_initial_sun)
                }
                ComplianceDot(
                    letter = weekdayLetter,
                    isActive = hasWorkout,
                    isToday = date == today,
                )
            }
        }

        if (workoutStreak != null && workoutStreak > 0) {
            val streakTopPadding = if (compact) 4.dp else 6.dp
            val streakIconSize = if (compact) 16.dp else 20.dp
            val streakLabelStyle = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge
            Surface(
                modifier = Modifier.padding(top = streakTopPadding),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(
                        horizontal = if (compact) 10.dp else 12.dp,
                        vertical = if (compact) 3.dp else 4.dp,
                    ),
                ) {
                    Icon(
                        Icons.Default.LocalFireDepartment,
                        contentDescription = stringResource(Res.string.cd_streak),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(streakIconSize),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "$workoutStreak",
                        style = streakLabelStyle,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun ComplianceDot(letter: String, isActive: Boolean, isToday: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = letter,
            style = MaterialTheme.typography.labelSmall,
            color = if (isToday) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
        )
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(
                    when {
                        isActive -> MaterialTheme.colorScheme.primary
                        isToday -> MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    },
                )
                .then(
                    if (isToday && !isActive) {
                        Modifier.border(1.dp, MaterialTheme.colorScheme.primary, CircleShape)
                    } else {
                        Modifier
                    },
                ),
        )
    }
}

@Composable
internal fun HomeRecentActivityContent(
    history: List<HistoryItem>,
    weightUnit: WeightUnit = WeightUnit.KG,
    onExerciseClick: (String) -> Unit,
) {
    RecentActivitySummary(
        history = projectHomeRecentActivities(history),
        weightUnit = weightUnit,
        onExerciseClick = onExerciseClick,
    )
}

@Composable
private fun RecentActivitySummary(
    history: List<HistoryItem>,
    weightUnit: WeightUnit = WeightUnit.KG,
    onExerciseClick: (String) -> Unit,
) {
    if (history.isEmpty()) {
        Text(
            stringResource(Res.string.home_no_recent_workouts),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            history.forEach { item ->
                when (item) {
                    is GroupedRoutineHistoryItem -> {
                        val setCount = item.sessions.size
                        val setCountLabel = if (setCount == 1) {
                            stringResource(Res.string.home_recent_activity_one_set)
                        } else {
                            stringResource(Res.string.home_recent_activity_many_sets, setCount)
                        }
                        val repCountLabel = if (item.totalReps == 1) {
                            stringResource(Res.string.home_recent_activity_one_rep)
                        } else {
                            stringResource(Res.string.home_recent_activity_many_reps, item.totalReps)
                        }
                        val detail = stringResource(
                            Res.string.home_recent_activity_group_detail,
                            setCountLabel,
                            repCountLabel,
                        )
                        RecentActivityRowSurface {
                            RecentActivityRowContent(
                                title = item.routineName,
                                detail = detail,
                                timestamp = item.timestamp,
                                showChevron = false,
                            )
                        }
                    }
                    is SingleSessionHistoryItem -> {
                        val session = item.session
                        val replayExerciseId = session.replayExerciseId()
                        RecentActivityRowSurface(
                            onClick = replayExerciseId?.let { exerciseId ->
                                { onExerciseClick(exerciseId) }
                            },
                        ) {
                            RecentActivityRowContent(
                                title = session.exerciseName ?: stringResource(Res.string.home_workout_session_fallback),
                                detail = AchievedLoadPresentation.homeRecentActivityLine(session, weightUnit),
                                timestamp = session.timestamp,
                                showChevron = replayExerciseId != null,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentActivityRowSurface(
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val color = MaterialTheme.colorScheme.surfaceContainer
    val shape = MaterialTheme.shapes.small
    val modifier = Modifier.fillMaxWidth()
    if (onClick == null) {
        Surface(color = color, shape = shape, modifier = modifier, content = content)
    } else {
        Surface(onClick = onClick, color = color, shape = shape, modifier = modifier, content = content)
    }
}

@Composable
private fun RecentActivityRowContent(title: String, detail: String, timestamp: Long, showChevron: Boolean) {
    val datePattern = stringResource(Res.string.home_recent_activity_date_pattern)
    val timePattern = stringResource(Res.string.home_recent_activity_time_pattern)
    val dateTimeSeparator = stringResource(Res.string.home_recent_activity_date_time_separator)

    Row(
        modifier = Modifier.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                formatRecentActivityDateTime(
                    timestamp = timestamp,
                    datePattern = datePattern,
                    timePattern = timePattern,
                    separator = dateTimeSeparator,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showChevron) {
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

internal fun formatRecentActivityDateTime(
    timestamp: Long,
    datePattern: String,
    timePattern: String,
    separator: String,
): String =
    "${KmpUtils.formatTimestamp(timestamp, datePattern)}$separator${KmpUtils.formatTimestamp(timestamp, timePattern)}"

private data class CycleStartRequest(
    val routineId: String,
    val cycleId: String,
    val dayNumber: Int,
)

/**
 * Issue #549: load the active cycle's progress for the Home cycle banner.
 *
 * Calls [TrainingCycleRepository.checkAndAutoAdvance] first so the banner reflects the current
 * calendar day on initial Home load (the previous `getCycleProgress`-only path left the banner
 * showing the prior day's workout until the user visited the Cycles tab, which is the only
 * other production caller of `checkAndAutoAdvance`). Falls back to `getCycleProgress` when
 * `checkAndAutoAdvance` returns null (e.g. no progress row exists for the active cycle) so
 * the Home path still renders the persisted value if one is present.
 *
 * Exposed as an `internal` suspend function so it can be unit-tested with a fake repository
 * without spinning up a Compose UI host.
 */
internal suspend fun loadHomeCycleProgress(
    repository: TrainingCycleRepository,
    cycle: TrainingCycle,
): CycleProgress? = repository.checkAndAutoAdvance(cycle.id) ?: repository.getCycleProgress(cycle.id)

internal fun buildHomeShortcutActions(
    onSingleExercise: () -> Unit,
    onRoutines: () -> Unit,
    onCycles: () -> Unit,
    singleExerciseLabel: String = "Single Exercise",
    singleExerciseContentDescription: String = "Open Single Exercise workout",
    routinesLabel: String = "Routines",
    routinesContentDescription: String = "Open Routines",
    cyclesLabel: String = "Cycles",
    cyclesContentDescription: String = "Open Training Cycles",
): List<HomeActionSpec> = listOf(
    HomeActionSpec(
        label = singleExerciseLabel,
        contentDescription = singleExerciseContentDescription,
        icon = Icons.Outlined.FitnessCenter,
        onClick = onSingleExercise,
    ),
    HomeActionSpec(
        label = routinesLabel,
        contentDescription = routinesContentDescription,
        icon = Icons.AutoMirrored.Filled.FormatListBulleted,
        onClick = onRoutines,
    ),
    HomeActionSpec(
        label = cyclesLabel,
        contentDescription = cyclesContentDescription,
        icon = Icons.Default.Loop,
        onClick = onCycles,
        iconAnimation = IconAnimation.ROTATE,
    ),
)

internal data class HomeActionSpec(
    val label: String,
    val contentDescription: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
    val iconAnimation: IconAnimation = IconAnimation.NONE,
    val enabled: Boolean = true,
)
