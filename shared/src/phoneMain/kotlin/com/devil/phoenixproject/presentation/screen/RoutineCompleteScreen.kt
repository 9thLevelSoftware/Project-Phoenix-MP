package com.devil.phoenixproject.presentation.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import com.devil.phoenixproject.presentation.manager.RoutineEffortStatus
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.devil.phoenixproject.presentation.util.DurationFormatter
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.presentation.util.ResponsiveDimensions
import com.devil.phoenixproject.ui.theme.ExpressiveMotion
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.ui.theme.celebrationBackgroundBrush
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.presentation.components.BackHandler
import com.devil.phoenixproject.presentation.components.SessionHeartRateCard
import com.devil.phoenixproject.presentation.navigation.NavigationRoutes
import com.devil.phoenixproject.presentation.navigation.safePopOrNavigate
import com.devil.phoenixproject.presentation.viewmodel.MainViewModel
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Routine Complete Screen - Celebration after finishing entire routine.
 *
 * Issue #1164: the exit must never depend on content measurement or the reveal
 * animation. The screen keeps a reserved always-visible Done footer (outside all
 * [AnimatedVisibility] reveal blocks) as a sibling of one weighted, vertically
 * scrollable celebration/stats body. The celebration content may wrap and scroll;
 * it can never shrink, overlap, or clip the exit. Normal app chrome is suppressed
 * on this route and the iOS BackHandler is a no-op, so the in-screen footer is the
 * only guaranteed exit.
 */
@Composable
fun RoutineCompleteScreen(
    navController: NavController,
    viewModel: MainViewModel,
    hrmBleManager: HrmBleManager? = viewModel.hrmBleManager,
) {
    val routineFlowState by viewModel.routineFlowState.collectAsState()

    val completeState = routineFlowState as? RoutineFlowState.Complete

    if (completeState == null) {
        LaunchedEffect(Unit) {
            // Stale-entry guard ONLY: bail out when this route is showing without a
            // Complete state (restored/deep-linked entry). The Done/Back exit action
            // clears RoutineFlowState.Complete and then navigates to its own destination
            // in the same dispatch; popping again here would undo that exit and drop the
            // user on Home instead of the origin screen (issue #1164 runtime finding).
            val stillOnThisRoute =
                navController.currentBackStackEntry?.destination?.route == NavigationRoutes.RoutineComplete.route
            if (stillOnThisRoute) {
                navController.navigateUp()
            }
        }
        return
    }

    // lens-navigation-ux-5: intercept system back so it mirrors Done and calls exitRoutineFlow()
    // before navigating, preventing stale RoutineFlowState.Complete from persisting.
    // Read destination BEFORE exitRoutineFlow() — exitRoutineFlow() clears the launch origin.
    BackHandler {
        val dest = viewModel.routineExitDestination()
        viewModel.exitRoutineFlow()
        navController.safePopOrNavigate(dest)
    }

    // workout-execution-16: staged reveal — icon → title → stats with ~100ms stagger.
    // Uses charter SpringBouncy for the scale-in on each stage.
    // reduceMotion: all stages visible immediately (channels start settled at 1f).
    // Issue #1164: the reveal covers celebration content only. The Done footer is
    // reserved outside these blocks and is present immediately on entry.
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion
    var iconVisible by remember { mutableStateOf(false) }
    var titleVisible by remember { mutableStateOf(false) }
    var statsVisible by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (reduceMotion) {
            iconVisible = true; titleVisible = true; statsVisible = true
        } else {
            iconVisible = true
            delay(100L)
            titleVisible = true
            delay(100L)
            statsVisible = true
        }
    }

    val durationFormatted = DurationFormatter.formatSessionDuration(completeState.totalDurationMs)

    // Issue #1164: safe-area padding lives on the root that contains BOTH the footer
    // and the scroll body — the scaffold applies zero window insets on this route.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(celebrationBackgroundBrush())
            .systemBarsPadding(),
    ) {
        // Max-height column with exactly one weighted vertical-scroll sibling for
        // the celebration body plus a sibling footer. No requiredHeight, no fixed
        // spacers to "make room", no text shrinking, no animation-delay tweaks.
        val contentMaxWidth = ResponsiveDimensions.contentMaxWidth()
        val widthConstraint = if (contentMaxWidth != null) {
            Modifier.widthIn(max = contentMaxWidth)
        } else {
            Modifier
        }
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Celebration/stats body: the sole scroll region. Content may wrap and
            // scroll on short/narrow roots; it can never take height from the footer.
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(top = Spacing.extraLarge)
                    .padding(horizontal = Spacing.extraLarge),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.extraLarge),
            ) {
                // Stage 1: Celebration icon — one-shot SpringBouncy scale-in (replaces infinite tween)
                // reduceMotion: EnterTransition.None so icon is immediately visible (static final frame).
                AnimatedVisibility(
                    visible = iconVisible,
                    enter = if (reduceMotion) EnterTransition.None
                            else scaleIn(animationSpec = ExpressiveMotion.SpringBouncy) + fadeIn(),
                ) {
                    Box(
                        modifier = Modifier
                            .size(150.dp)
                            .background(
                                MaterialTheme.colorScheme.primary,
                                CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Default.EmojiEvents,
                            stringResource(Res.string.cd_trophy),
                            modifier = Modifier.size(80.dp),
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }

                // Stage 2: Congratulations title
                AnimatedVisibility(
                    visible = titleVisible,
                    enter = if (reduceMotion) EnterTransition.None
                            else scaleIn(animationSpec = ExpressiveMotion.SpringBouncy) + fadeIn(),
                ) {
                    Column(
                        modifier = widthConstraint.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            stringResource(Res.string.routine_complete_banner),
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(Spacing.small))
                        Text(
                            completeState.routineName,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                // Stage 3: Stats card only (issue #1164: Done moved to the reserved footer)
                AnimatedVisibility(
                    visible = statsVisible,
                    enter = if (reduceMotion) EnterTransition.None
                            else scaleIn(animationSpec = ExpressiveMotion.SpringBouncy) + fadeIn(),
                ) {
                    Card(
                        modifier = widthConstraint.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                        ),
                    ) {
                        // Issue #1164: balanced stat cells at ordinary sizes; stack/reflow
                        // at narrow widths or enlarged accessibility text so the full
                        // values (including duration) stay readable — no ellipsis hiding.
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(Spacing.large),
                        ) {
                            val fontScale = LocalDensity.current.fontScale
                            val stackStats = maxWidth < 320.dp || fontScale >= 1.3f

                            if (stackStats) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(Spacing.medium),
                                ) {
                                    StatItem(
                                        icon = Icons.Default.FitnessCenter,
                                        value = "${completeState.totalExercises}",
                                        label = stringResource(Res.string.routine_complete_exercises_label),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    StatItem(
                                        icon = Icons.Default.Repeat,
                                        value = "${completeState.totalSets}",
                                        label = stringResource(Res.string.insights_col_sets),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    StatItem(
                                        icon = Icons.Default.Timer,
                                        value = durationFormatted,
                                        label = stringResource(Res.string.label_duration),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.medium),
                                ) {
                                    StatItem(
                                        icon = Icons.Default.FitnessCenter,
                                        value = "${completeState.totalExercises}",
                                        label = stringResource(Res.string.routine_complete_exercises_label),
                                        modifier = Modifier.weight(1f),
                                    )
                                    StatItem(
                                        icon = Icons.Default.Repeat,
                                        value = "${completeState.totalSets}",
                                        label = stringResource(Res.string.insights_col_sets),
                                        modifier = Modifier.weight(1f),
                                    )
                                    StatItem(
                                        icon = Icons.Default.Timer,
                                        value = durationFormatted,
                                        label = stringResource(Res.string.label_duration),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }

                viewModel.routineEffortCompletion?.let { effort ->
                    val state = effort.state.collectAsState().value
                    if (state.status == RoutineEffortStatus.UNAVAILABLE) {
                        Column(modifier = widthConstraint.fillMaxWidth().padding(Spacing.medium)) {
                            Text(
                                stringResource(Res.string.routine_effort_unavailable),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                            OutlinedButton(onClick = { effort.retry(state) }) { Text(stringResource(Res.string.routine_effort_retry)) }
                        }
                    } else if (state.status !in setOf(RoutineEffortStatus.HIDDEN, RoutineEffortStatus.CHECKING)) {
                        Card(modifier = widthConstraint.fillMaxWidth()) {
                            Column(Modifier.padding(Spacing.medium), verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
                                Text(stringResource(Res.string.routine_effort_prompt), style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(Res.string.routine_effort_optional), style = MaterialTheme.typography.bodyMedium)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
                                    (6..10).forEach { score ->
                                        val chosen = state.score == score
                                        FilterChip(
                                            selected = chosen,
                                            onClick = { effort.select(state, score) },
                                            label = { Text(stringResource(Res.string.routine_effort_choice, score)) },
                                            leadingIcon = if (chosen) ({ Icon(Icons.Default.Check, contentDescription = null) }) else null,
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp).semantics { selected = chosen },
                                        )
                                    }
                                }
                                val status = when (state.status) {
                                    RoutineEffortStatus.SAVING -> stringResource(Res.string.routine_effort_saving)
                                    RoutineEffortStatus.SAVED -> stringResource(Res.string.routine_effort_saved)
                                    RoutineEffortStatus.ERROR -> stringResource(Res.string.routine_effort_error)
                                    else -> null
                                }
                                if (status != null) Text(status, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                                if (state.status == RoutineEffortStatus.ERROR) {
                                    OutlinedButton(onClick = { effort.retry(state) }) { Text(stringResource(Res.string.routine_effort_retry)) }
                                }
                            }
                        }
                    }
                }

                // HRM Session Analytics & 5-minute recovery cooldown
                val lastRecordedSessionId = hrmBleManager?.lastRecordedSessionId?.collectAsState()?.value
                val workoutHistory by viewModel.workoutHistory.collectAsState()
                val latestCompletedSession = remember(lastRecordedSessionId, workoutHistory) {
                    lastRecordedSessionId?.let { id -> workoutHistory.firstOrNull { it.id == id } }
                }
                SessionHeartRateCard(
                    sessionId = lastRecordedSessionId,
                    session = latestCompletedSession,
                    modifier = widthConstraint.fillMaxWidth(),
                    hrmBleManager = hrmBleManager,
                    workoutRepository = viewModel.workoutRepository,
                )
            }

            // Reserved Done footer — sibling of the scroll body, outside every
            // AnimatedVisibility reveal block (issue #1164). Present and tappable
            // immediately on entry, including during the reveal and with Reduce
            // Motion; its height is never shared with celebration content.
            // lens-navigation-ux-2: read destination BEFORE exitRoutineFlow() clears the origin.
            Button(
                onClick = {
                    val dest = viewModel.routineExitDestination()
                    viewModel.exitRoutineFlow()
                    navController.safePopOrNavigate(dest)
                },
                modifier = widthConstraint
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.extraLarge)
                    .padding(top = Spacing.medium, bottom = Spacing.extraLarge)
                    .defaultMinSize(minHeight = 56.dp),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(stringResource(Res.string.label_done), fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * One completion stat cell. Merged semantics keep the icon, full value, and label
 * announced as one associated unit (issue #1164: values must never be hidden —
 * long values wrap inside the balanced width instead of ellipsizing).
 */
@Composable
private fun StatItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            icon,
            label,
            modifier = Modifier.size(32.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(Spacing.small))
        Text(
            value,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
