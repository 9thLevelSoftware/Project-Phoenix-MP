package com.devil.phoenixproject.presentation.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.CycleDay
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.presentation.components.PhoenixButton
import com.devil.phoenixproject.presentation.components.PhoenixButtonStyle
import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.util.ResponsiveDimensions
import com.devil.phoenixproject.ui.theme.labelSmallAllCaps
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res
import kotlin.math.roundToInt

/**
 * CycleReviewScreen - Shows a collapsible timeline of all days before the user commits the cycle.
 *
 * Design:
 * - Collapsed by default: Day number + routine name + modifier badges
 * - Tap row or expand icon -> Expands to show exercises with sets/reps
 * - Rest days show rest icon and "Rest", no expand option
 * - [Back] -> Returns to editor
 * - [Confirm & Finish] -> Commits and navigates home
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CycleReviewScreen(
    cycleName: String,
    days: List<CycleDay>,
    routines: List<Routine>,
    onSave: () -> Unit,
    viewModel: com.devil.phoenixproject.presentation.viewmodel.MainViewModel? = null,
) {
    // Track expanded state for each day by id (stable key)
    val expandedDays = remember { mutableStateMapOf<String, Boolean>() }
    val contentMaxWidth = ResponsiveDimensions.contentMaxWidth()
    val widthModifier = if (contentMaxWidth != null) {
        Modifier.widthIn(max = contentMaxWidth).fillMaxWidth()
    } else {
        Modifier.fillMaxWidth()
    }

    // Publish this cycle's name. A blank name clears the title so the shell
    // falls back to "Cycle Review".
    LaunchedEffect(cycleName) {
        viewModel?.updateTopBarTitle(cycleName)
    }

    PhoenixScreenBackground {
        Column(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                contentPadding = PaddingValues(
                    horizontal = PhoenixScreenDefaults.HorizontalPadding,
                    vertical = 14.dp,
                ),
            ) {
                itemsIndexed(days, key = { _, day -> day.id }) { _, day ->
                    val routine = day.routineId?.let { routineId ->
                        routines.find { it.id == routineId }
                    }
                    val isExpanded = expandedDays[day.id] ?: false

                    Box(modifier = widthModifier) {
                        CycleReviewDayCard(
                            day = day,
                            routine = routine,
                            isExpanded = isExpanded,
                            onToggleExpand = {
                                // Only allow expanding for non-rest days with a routine
                                if (!day.isRestDay && routine != null) {
                                    expandedDays[day.id] = !isExpanded
                                }
                            },
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(
                        horizontal = PhoenixScreenDefaults.HorizontalPadding,
                        vertical = 12.dp,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                PhoenixButton(
                    label = stringResource(Res.string.cycle_review_confirm_finish),
                    onClick = onSave,
                    modifier = widthModifier,
                    style = PhoenixButtonStyle.Primary,
                    height = 60.dp,
                )
            }
        }
    }
}

/**
 * Individual day card with expand/collapse functionality.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CycleReviewDayCard(day: CycleDay, routine: Routine?, isExpanded: Boolean, onToggleExpand: () -> Unit) {
    val canExpand = !day.isRestDay && routine != null && routine.exercises.isNotEmpty()
    val rotationAngle by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        label = "expandRotation",
    )

    PhoenixRowSurface(
        onClick = onToggleExpand,
        enabled = canExpand,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            // Header row (always visible)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(Res.string.cycles_day_numbered, day.dayNumber).uppercase(),
                        style = labelSmallAllCaps,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = when {
                            day.isRestDay -> stringResource(Res.string.cycles_rest_badge)
                            else -> routine?.name ?: stringResource(Res.string.home_no_routine_assigned)
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (!day.isRestDay && routine != null) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                if (day.isRestDay) {
                    // training-cycles-16: Material icon instead of an emoji; decorative, the
                    // "Rest" title carries the meaning.
                    Icon(
                        imageVector = Icons.Default.NightsStay,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                } else if (canExpand) {
                    Icon(
                        Icons.Default.ExpandMore,
                        contentDescription = stringResource(if (isExpanded) Res.string.cd_collapse else Res.string.cd_expand),
                        modifier = Modifier
                            .size(22.dp)
                            .rotate(rotationAngle),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            val badges = if (day.isRestDay) emptyList() else buildModifierBadges(day)
            if (badges.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    badges.forEach { badge -> ReviewModifierBadge(text = badge) }
                }
            }

            // Expanded content: Exercise list
            AnimatedVisibility(
                visible = isExpanded && canExpand,
                enter = expandVertically(),
                exit = shrinkVertically(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    routine?.exercises?.forEach { routineExercise ->
                        ExerciseRow(routineExercise = routineExercise)
                    }
                }
            }
        }
    }
}

/**
 * Single exercise row showing name and sets x reps.
 */
@Composable
private fun ExerciseRow(routineExercise: RoutineExercise) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = routineExercise.exercise.name,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = formatSetsReps(routineExercise),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Format sets and reps for display.
 * Examples: "3x10", "4x12", "3x8-10" for varied reps
 */
@Composable
private fun formatSetsReps(routineExercise: RoutineExercise): String {
    val setReps = routineExercise.setReps
    val sets = setReps.size

    if (sets == 0) return ""

    // Check if all reps are the same
    val nonNullReps = setReps.filterNotNull()
    return if (nonNullReps.isEmpty()) {
        stringResource(Res.string.cycle_review_sets_amrap, sets)
    } else if (nonNullReps.distinct().size == 1 && nonNullReps.size == sets) {
        // All same reps, no AMRAP sets
        stringResource(Res.string.cycle_review_sets_uniform, sets, nonNullReps.first())
    } else if (nonNullReps.distinct().size == 1) {
        // Some sets are AMRAP (null reps)
        stringResource(Res.string.cycle_review_sets_plus_amrap, nonNullReps.size, nonNullReps.first(), sets - nonNullReps.size)
    } else {
        // Different reps - show range or list
        val min = nonNullReps.minOrNull() ?: 0
        val max = nonNullReps.maxOrNull() ?: 0
        if (min != max) {
            stringResource(Res.string.cycle_review_sets_range, sets, min, max)
        } else {
            stringResource(Res.string.cycle_review_sets_uniform, sets, min)
        }
    }
}

/**
 * Build list of modifier badge strings from day modifiers.
 */
@Composable
private fun buildModifierBadges(day: CycleDay): List<String> {
    val badges = mutableListOf<String>()

    day.echoLevel?.let { badges.add(stringResource(Res.string.cycle_review_echo_badge, it.displayName)) }
    day.weightProgressionPercent?.let { pct ->
        val sign = if (pct >= 0) "+" else ""
        badges.add("${sign}${pct.roundToInt()}%")
    }
    day.eccentricLoadPercent?.let { pct ->
        if (pct != 100) {
            badges.add(stringResource(Res.string.cycle_review_eccentric_badge, pct))
        }
    }
    day.repModifier?.let { mod ->
        if (mod != 0) {
            val sign = if (mod > 0) "+" else ""
            badges.add(stringResource(Res.string.cycle_review_rep_mod_badge, sign, mod))
        }
    }
    day.restTimeOverrideSeconds?.let { sec ->
        // Always show rest time badge if override is set (default is 90s in config sheet)
        badges.add(stringResource(Res.string.cycle_review_rest_badge, sec))
    }

    return badges
}

/**
 * Modifier badge component for the review screen.
 */
@Composable
private fun ReviewModifierBadge(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        shape = CircleShape,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
        )
    }
}
