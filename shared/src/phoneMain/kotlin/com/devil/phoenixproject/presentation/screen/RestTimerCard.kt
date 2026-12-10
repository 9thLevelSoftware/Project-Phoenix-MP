package com.devil.phoenixproject.presentation.screen

import com.devil.phoenixproject.presentation.components.WorkoutProgressLine
import com.devil.phoenixproject.presentation.components.WorkoutProgressState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import co.touchlab.kermit.Logger
import com.devil.phoenixproject.domain.model.DropPercentage
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RackItem
import com.devil.phoenixproject.domain.model.RackItemBehavior
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.percentLabel
import com.devil.phoenixproject.presentation.components.CenteredScrollColumn
import com.devil.phoenixproject.presentation.components.EccentricLoadSlider
import com.devil.phoenixproject.presentation.components.EchoLevelPillSelector
import com.devil.phoenixproject.presentation.components.EquipmentRackSelectionCard
import com.devil.phoenixproject.presentation.components.SliderWithButtons
import com.devil.phoenixproject.presentation.components.WeightChangePerRepControl
import com.devil.phoenixproject.presentation.manager.RestActionIdentity
import com.devil.phoenixproject.presentation.manager.RestControlActions
import com.devil.phoenixproject.presentation.util.ContentAwareFit
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.ui.theme.labelAllCaps
import com.devil.phoenixproject.util.Constants
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.cd_add_30_seconds
import projectphoenix.shared.generated.resources.cd_drop_set_candidate
import projectphoenix.shared.generated.resources.cd_drop_set_candidate_unavailable
import projectphoenix.shared.generated.resources.cd_drop_set_retry_disabled
import projectphoenix.shared.generated.resources.cd_end_workout
import projectphoenix.shared.generated.resources.cd_reset_timer
import projectphoenix.shared.generated.resources.cd_skip_rest
import projectphoenix.shared.generated.resources.drop_set_accepted_waiting
import projectphoenix.shared.generated.resources.drop_set_candidate_unavailable
import projectphoenix.shared.generated.resources.drop_set_offer_question
import projectphoenix.shared.generated.resources.drop_set_preparing
import projectphoenix.shared.generated.resources.drop_set_ready
import projectphoenix.shared.generated.resources.drop_set_recovery
import projectphoenix.shared.generated.resources.drop_set_remaining_many
import projectphoenix.shared.generated.resources.drop_set_remaining_one
import projectphoenix.shared.generated.resources.drop_set_retry_set
import projectphoenix.shared.generated.resources.drop_set_skip
import projectphoenix.shared.generated.resources.drop_set_skip_rest_blocked
import projectphoenix.shared.generated.resources.drop_set_waiting_timer
import projectphoenix.shared.generated.resources.rest_complete_announcement
import projectphoenix.shared.generated.resources.rest_continue
import projectphoenix.shared.generated.resources.rest_end_workout
import projectphoenix.shared.generated.resources.rest_exercise_of
import projectphoenix.shared.generated.resources.rest_mode
import projectphoenix.shared.generated.resources.rest_next_set_config
import projectphoenix.shared.generated.resources.rest_pause
import projectphoenix.shared.generated.resources.rest_paused
import projectphoenix.shared.generated.resources.rest_quick_rest
import projectphoenix.shared.generated.resources.rest_reset
import projectphoenix.shared.generated.resources.rest_resume
import projectphoenix.shared.generated.resources.rest_seconds_remaining
import projectphoenix.shared.generated.resources.rest_set_of
import projectphoenix.shared.generated.resources.rest_skip
import projectphoenix.shared.generated.resources.rest_target_reps
import projectphoenix.shared.generated.resources.rest_target_reps_amrap
import projectphoenix.shared.generated.resources.rest_time
import projectphoenix.shared.generated.resources.rest_up_next
import projectphoenix.shared.generated.resources.rest_weight_per_cable
import projectphoenix.shared.generated.resources.rest_workout_complete

/**
 * Rest Timer Card Component
 *
 * Displays during rest periods between sets/exercises in autoplay mode.
 * Shows countdown timer, next exercise info, and editable workout parameters.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RestTimerCard(
    restSecondsRemaining: Int,
    nextExerciseName: String,
    isLastExercise: Boolean,
    currentSet: Int,
    totalSets: Int,
    nextExerciseWeight: Float? = null,
    nextExerciseReps: Int? = null,
    isNextSetAmrap: Boolean = false,
    nextExerciseProgressionKg: Float? = null,
    nextExerciseMode: String? = null,
    currentExerciseIndex: Int? = null,
    totalExercises: Int? = null,
    /** Routine progress and the Up next list; null for a single exercise. */
    workoutProgress: WorkoutProgressState? = null,
    weightUnit: WeightUnit = WeightUnit.KG,
    formatWeightWithUnit: (Float, WeightUnit) -> String,
    isSupersetTransition: Boolean = false,
    supersetLabel: String? = null,
    // Issue #297, #228: Rest timer controls
    isRestPaused: Boolean = false,
    onSkipRest: () -> Unit,
    onExtendRest: (Int) -> Unit = {},
    onToggleRestPause: () -> Unit = {},
    onResetRest: () -> Unit = {},
    onEndWorkout: () -> Unit,
    onUpdateReps: ((Int) -> Unit)? = null,
    onUpdateWeight: ((Float) -> Unit)? = null,
    onUpdateProgressionKg: ((Float) -> Unit)? = null,
    kgToDisplay: ((Float, WeightUnit) -> Float)? = null,
    displayToKg: ((Float, WeightUnit) -> Float)? = null,
    // Echo mode specific
    programMode: ProgramMode? = null,
    echoLevel: EchoLevel? = null,
    eccentricLoadPercent: Int? = null,
    onUpdateEchoLevel: ((EchoLevel) -> Unit)? = null,
    onUpdateEccentricLoad: ((Int) -> Unit)? = null,
    // Issue #222: Flag to indicate next exercise is bodyweight (no config card needed)
    isNextExerciseBodyweight: Boolean = false,
    // Issue #266/#410: Configurable weight step from user preferences
    weightStepKg: Float = 0.25f,
    // KD-9: per-cable ceiling of the CONNECTED trainer, supplied by the caller.
    maxWeightPerCableKg: Float = Constants.MAX_WEIGHT_PER_CABLE_KG,
    rackItems: List<RackItem> = emptyList(),
    activeRackItemIds: List<String> = emptyList(),
    behaviorOverrides: Map<String, RackItemBehavior> = emptyMap(),
    onRackSelectionChange: (List<String>) -> Unit = {},
    onRackBehaviorOverrideChange: (Map<String, RackItemBehavior>) -> Unit = {},
    dropSetOffer: DropSetOfferUiState? = null,
    onAcceptDropSet: (RestActionIdentity, DropPercentage) -> Unit = { _, _ -> },
    onDeclineDropSet: (RestActionIdentity) -> Unit = {},
    modifier: Modifier = Modifier,
    // Swap the upcoming exercise to an alternate; null hides the control.
    swapControl: (@Composable () -> Unit)? = null,
    notices: @Composable ColumnScope.() -> Unit = {},
    scrollContent: @Composable ColumnScope.() -> Unit = {},
) {
    // Local state for editing parameters
    var editedReps by remember(nextExerciseReps) { mutableStateOf(nextExerciseReps ?: 10) }
    var editedWeight by remember(nextExerciseWeight) { mutableStateOf(nextExerciseWeight ?: 20f) }
    var editedEchoLevel by remember(echoLevel) { mutableStateOf(echoLevel ?: EchoLevel.HARDER) }
    var editedEccentricPercent by remember(eccentricLoadPercent) { mutableStateOf(eccentricLoadPercent ?: 100) }

    // Determine if this is Echo mode
    val isEchoMode = programMode == ProgramMode.Echo

    // Accessibility: determine if current second is an announcement interval.
    // Announce every 10s, at 5s remaining, and at 0 to avoid spamming TalkBack.
    val isAnnouncementSecond = remember(restSecondsRemaining) {
        restSecondsRemaining == 0 ||
            restSecondsRemaining == 5 ||
            (restSecondsRemaining > 0 && restSecondsRemaining % 10 == 0)
    }

    // Accessibility: liveRegion announcements are driven by changes to this state.
    // We only update it at announcement intervals so TalkBack doesn't fire every second.
    val restCompleteText = stringResource(Res.string.rest_complete_announcement)
    val secondsRemainingText = stringResource(Res.string.rest_seconds_remaining, restSecondsRemaining)
    val pausedText = stringResource(Res.string.rest_paused)
    val dropSetWaitingText = stringResource(Res.string.drop_set_waiting_timer)
    val skipRestBlockedText = stringResource(Res.string.drop_set_skip_rest_blocked)
    val unresolvedOffer = dropSetOffer as? DropSetOfferUiState.Unresolved
    val skipRestBlocked = unresolvedOffer != null
    var lastAnnouncedText by remember { mutableStateOf("") }

    LaunchedEffect(restSecondsRemaining, isRestPaused, skipRestBlocked) {
        val newText = when {
            isRestPaused -> pausedText
            restSecondsRemaining == 0 && skipRestBlocked -> dropSetWaitingText
            restSecondsRemaining == 0 -> restCompleteText
            isAnnouncementSecond -> secondsRemainingText
            else -> return@LaunchedEffect // Don't update — no announcement this tick
        }
        if (newText != lastAnnouncedText) {
            lastAnnouncedText = newText
        }
    }

    // The host gives this card a bounded height: the body scrolls and Skip Rest / End Workout stay pinned.
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(20.dp),
    ) {
        // Subtle pulsing overlay to create an immersive feel
        val infinite = rememberInfiniteTransition(label = "rest-pulse")
        val pulse by infinite.animateFloat(
            initialValue = 1f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "pulse",
        )

        // Accessibility: hidden node that announces countdown at key intervals.
        // Uses liveRegion(Polite) so TalkBack/VoiceOver reads changes without
        // interrupting other speech. Only fires when lastAnnouncedText changes.
        // Uses 1.dp (not 0.dp) to avoid zero-size AX node crashes on iOS (issue #565);
        // keeping announcements on a separate node lets the visible timer Text read
        // its actual displayed time when focused by a screen reader.
        Box(
            modifier = Modifier
                .size(1.dp)
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = lastAnnouncedText
                },
        )

        val timerSection: @Composable ColumnScope.() -> Unit = {
            // REST TIME Header - shows superset info if applicable
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (isSupersetTransition && supersetLabel != null) {
                    // Show superset badge
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                    ) {
                        Text(
                            text = supersetLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }
                Text(
                    text = if (isSupersetTransition) stringResource(Res.string.rest_quick_rest) else stringResource(Res.string.rest_time),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isSupersetTransition) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    letterSpacing = 1.5.sp,
                )
            }

            // Countdown timer - large centered text with pulsing animation
            // Issue #297, #228: Pause stops the pulse animation
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp),
                contentAlignment = Alignment.Center,
            ) {
                // Circular background with pulse effect (static when paused)
                Box(
                    modifier = Modifier
                        .size(180.dp)
                        .scale(if (isRestPaused) 1f else pulse)
                        .background(
                            color = if (isRestPaused) {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            shape = CircleShape,
                        ),
                )

                // Timer text - dimmed when paused
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = formatRestTime(restSecondsRemaining),
                        style = MaterialTheme.typography.displayLarge.copy(fontSize = 64.sp),
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isRestPaused) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                    if (isRestPaused) {
                        Text(
                            text = stringResource(Res.string.rest_paused),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.secondary,
                            letterSpacing = 2.sp,
                        )
                    }
                }
            }

            // Issue #297, #228: Timer control buttons (+30s, Pause/Resume, Reset), in equal shares of
            // as few rows as keeps every label whole. Pause and Resume are both measured so the
            // rows do not change when the timer is paused.
            val timerLabelStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
            val timerLabels = listOf("30s", stringResource(Res.string.rest_pause), stringResource(Res.string.rest_resume), stringResource(Res.string.rest_reset))
            val measurer = rememberTextMeasurer()
            val density = LocalDensity.current
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val timerButtonPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                // Label plus horizontal padding, the 20 dp icon and its 4 dp gap, with 2 dp of slack.
                val widestTimerButton = timerLabels.maxOf {
                    ContentAwareFit.requiredTextWidthDp(it, timerLabelStyle, singleLine = true, measurer, density)
                } + 8.dp * 2 + 20.dp + 4.dp + 2.dp
                val timerButtonsPerRow = (3 downTo 2).firstOrNull { n -> (maxWidth - 8.dp * (n - 1)) / n >= widestTimerButton } ?: 1
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    maxItemsInEachRow = timerButtonsPerRow,
                ) {
                    val timerButtonModifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)

                    // +30s button
                    FilledTonalButton(
                        onClick = {
                            // Issue #1360: privacy-safe tap receipt (action kind only) for
                            // tap-to-render correlation of rest-control commands.
                            Logger.d(tag = "RestControlReceipt") { "tap action=${RestControlActions.EXTEND_REST}" }
                            onExtendRest(30)
                        },
                        modifier = timerButtonModifier,
                        shape = MaterialTheme.shapes.medium,
                        contentPadding = timerButtonPadding,
                    ) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = stringResource(Res.string.cd_add_30_seconds),
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "30s",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }

                    // Pause/Resume toggle
                    FilledTonalButton(
                        onClick = {
                            // Issue #1360: privacy-safe tap receipt (action kind only).
                            Logger.d(tag = "RestControlReceipt") { "tap action=${RestControlActions.TOGGLE_REST_PAUSE}" }
                            onToggleRestPause()
                        },
                        modifier = timerButtonModifier,
                        shape = MaterialTheme.shapes.medium,
                        contentPadding = timerButtonPadding,
                        colors = if (isRestPaused) {
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            )
                        } else {
                            ButtonDefaults.filledTonalButtonColors()
                        },
                    ) {
                        Icon(
                            if (isRestPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = if (isRestPaused) {
                                stringResource(
                                    Res.string.rest_resume,
                                )
                            } else {
                                stringResource(Res.string.rest_pause)
                            },
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isRestPaused) stringResource(Res.string.rest_resume) else stringResource(Res.string.rest_pause),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }

                    // Reset button
                    FilledTonalButton(
                        onClick = {
                            // Issue #1360: privacy-safe tap receipt (action kind only).
                            Logger.d(tag = "RestControlReceipt") { "tap action=${RestControlActions.RESET_REST_TIMER}" }
                            onResetRest()
                        },
                        modifier = timerButtonModifier,
                        shape = MaterialTheme.shapes.medium,
                        contentPadding = timerButtonPadding,
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = stringResource(Res.string.cd_reset_timer),
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(Res.string.rest_reset),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        val detailsSection: @Composable ColumnScope.() -> Unit = {
            if (dropSetOffer != null) {
                DropSetOfferCard(
                    offer = dropSetOffer,
                    weightUnit = weightUnit,
                    formatWeightWithUnit = formatWeightWithUnit,
                    onAcceptDropSet = onAcceptDropSet,
                    onDeclineDropSet = onDeclineDropSet,
                )
            }

            // The next set is not configurable while a drop set is offered or retried.
            val showNextSetSetup = !isLastExercise && !isNextExerciseBodyweight && dropSetOffer == null

            // UP NEXT section with exercise info
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(Res.string.rest_up_next),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 1.2.sp,
                )

                // Next exercise name or completion message
                Text(
                    text = if (isLastExercise) stringResource(Res.string.rest_workout_complete) else nextExerciseName,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isLastExercise) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    textAlign = TextAlign.Center,
                )

                // Mode display (moved from parameters card)
                if (showNextSetSetup && nextExerciseMode != null) {
                    Text(
                        text = stringResource(Res.string.rest_mode, nextExerciseMode),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary,
                        fontWeight = FontWeight.Medium,
                    )
                }

                // Set progress indicator - FIXED: Show upcoming set (currentSet + 1)
                if (!isLastExercise) {
                    Text(
                        text = stringResource(Res.string.rest_set_of, currentSet + 1, totalSets),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (workoutProgress != null && !isLastExercise) {
                    WorkoutProgressLine(
                        state = workoutProgress,
                        compact = false,
                        weightUnit = weightUnit,
                        kgToDisplay = kgToDisplay ?: { kg, _ -> kg },
                    )
                }

                // Swap the upcoming exercise (alternates / related), before its set starts.
                if (!isLastExercise && dropSetOffer == null && swapControl != null) {
                    swapControl()
                }
            }

            // Editable workout parameters
            // Show for: non-Echo modes with weight/reps, OR Echo mode with echo settings
            val showConfigCard = showNextSetSetup && (
                (isEchoMode && (echoLevel != null || nextExerciseReps != null)) ||
                    (!isEchoMode && (nextExerciseWeight != null || nextExerciseReps != null || nextExerciseProgressionKg != null))
                )

            if (showNextSetSetup) {
                EquipmentRackSelectionCard(
                    rackItems = rackItems,
                    activeRackItemIds = activeRackItemIds,
                    behaviorOverrides = behaviorOverrides,
                    weightUnit = weightUnit,
                    formatWeight = formatWeightWithUnit,
                    onSelectionChange = onRackSelectionChange,
                    onBehaviorOverrideChange = onRackBehaviorOverrideChange,
                )
            }

            if (showConfigCard) {
                // Parameters config card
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
                            stringResource(Res.string.rest_next_set_config),
                            style = labelAllCaps.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        // Reps adjuster with hybrid slider (shown for all modes). An AMRAP set has
                        // no rep target to adjust, so it reads AMRAP instead of a clamped count.
                        if (isNextSetAmrap) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(Res.string.rest_target_reps),
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = Spacing.small),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = stringResource(Res.string.rest_target_reps_amrap),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        } else if (nextExerciseReps != null) {
                            SliderWithButtons(
                                value = editedReps.toFloat(),
                                onValueChange = { newValue ->
                                    editedReps = newValue.toInt().coerceIn(1, 50)
                                    onUpdateReps?.invoke(editedReps)
                                },
                                valueRange = 1f..50f,
                                step = 1f,
                                label = stringResource(Res.string.rest_target_reps),
                                formatValue = { it.toInt().toString() },
                            )
                        }

                        if (isEchoMode) {
                            // Echo mode: Show Echo Level selector + Eccentric Load slider
                            EchoLevelPillSelector(
                                selectedLevel = editedEchoLevel,
                                onLevelChange = { newLevel ->
                                    editedEchoLevel = newLevel
                                    onUpdateEchoLevel?.invoke(newLevel)
                                },
                            )

                            EccentricLoadSlider(
                                percent = editedEccentricPercent,
                                onPercentChange = { newPercent ->
                                    editedEccentricPercent = newPercent
                                    onUpdateEccentricLoad?.invoke(newPercent)
                                },
                            )
                        } else {
                            // Non-Echo modes: Show weight adjuster
                            if (nextExerciseWeight != null) {
                                val maxWeightKg = maxWeightPerCableKg
                                // Issue #266/#410: weightStepKg now comes from parameter

                                // Delta from baseline (nextExerciseWeight is the routine-configured weight in kg)
                                val baselineWeightKg = nextExerciseWeight
                                val deltaKg = editedWeight - baselineWeightKg
                                val deltaText = if (kotlin.math.abs(deltaKg) > 0.01f) {
                                    val sign = if (deltaKg > 0) "+" else "-"
                                    val absDeltaFormatted = formatWeightWithUnit(kotlin.math.abs(deltaKg), weightUnit)
                                    "${sign}$absDeltaFormatted"
                                } else {
                                    null
                                }

                                SliderWithButtons(
                                    value = editedWeight,
                                    onValueChange = { newWeight ->
                                        editedWeight = newWeight.coerceIn(0f, maxWeightKg)
                                        onUpdateWeight?.invoke(editedWeight)
                                    },
                                    valueRange = 0f..maxWeightKg,
                                    step = weightStepKg,
                                    label = stringResource(Res.string.rest_weight_per_cable),
                                    formatValue = { formatWeightWithUnit(it, weightUnit) },
                                    deltaText = deltaText,
                                    isDeltaPositive = deltaKg >= 0f,
                                )
                            }

                            if (
                                nextExerciseProgressionKg != null &&
                                onUpdateProgressionKg != null &&
                                kgToDisplay != null &&
                                displayToKg != null
                            ) {
                                WeightChangePerRepControl(
                                    valueKg = nextExerciseProgressionKg,
                                    weightUnit = weightUnit,
                                    kgToDisplay = kgToDisplay,
                                    displayToKg = displayToKg,
                                    onValueChangeKg = { newValueKg ->
                                        onUpdateProgressionKg.invoke(newValueKg)
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Progress through routine (if multi-exercise)
            if (currentExerciseIndex != null && totalExercises != null && totalExercises > 1) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(Res.string.rest_exercise_of, currentExerciseIndex + 1, totalExercises),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { ((currentExerciseIndex + 1).toFloat() / totalExercises).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                }
            }

            scrollContent()
        }

        val actions: @Composable ColumnScope.() -> Unit = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.small),
                verticalArrangement = Arrangement.spacedBy(Spacing.small),
            ) {
                // Skip Rest button (primary action)
                Button(
                    onClick = onSkipRest,
                    enabled = !skipRestBlocked,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .semantics {
                            if (skipRestBlocked) {
                                contentDescription = skipRestBlockedText
                                disabled()
                            }
                        },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    shape = MaterialTheme.shapes.medium,
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 4.dp,
                        pressedElevation = 2.dp,
                    ),
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = stringResource(Res.string.cd_skip_rest),
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(modifier = Modifier.width(Spacing.small))
                    Text(
                        text = if (isLastExercise) stringResource(Res.string.rest_continue) else stringResource(Res.string.rest_skip),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }

                // End Workout button (secondary/destructive action)
                TextButton(
                    onClick = onEndWorkout,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = stringResource(Res.string.cd_end_workout),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.error,
                    )
                    Spacer(modifier = Modifier.width(Spacing.small))
                    Text(
                        text = stringResource(Res.string.rest_end_workout),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        if (maxWidth > maxHeight) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                CenteredScrollColumn(modifier = Modifier.weight(1f), content = timerSection)
                Column(modifier = Modifier.weight(1f)) {
                    CenteredScrollColumn(modifier = Modifier.weight(1f)) {
                        notices()
                        detailsSection()
                    }
                    actions()
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                CenteredScrollColumn(modifier = Modifier.weight(1f)) {
                    notices()
                    timerSection()
                    detailsSection()
                }
                actions()
            }
        }
    }
}

/**
 * Formats rest time in seconds to MM:SS format
 */
private fun formatRestTime(seconds: Int): String {
    val safeSeconds = seconds.coerceAtLeast(0)
    val minutes = safeSeconds / 60
    val remainingSeconds = safeSeconds % 60
    return "$minutes:${remainingSeconds.toString().padStart(2, '0')}"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DropSetOfferCard(
    offer: DropSetOfferUiState,
    weightUnit: WeightUnit,
    formatWeightWithUnit: (Float, WeightUnit) -> String,
    onAcceptDropSet: (RestActionIdentity, DropPercentage) -> Unit,
    onDeclineDropSet: (RestActionIdentity) -> Unit,
) {
    val identity = offer.context.identity
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = MaterialTheme.shapes.medium,
    ) {
        when (offer) {
            is DropSetOfferUiState.Unresolved -> UnresolvedDropSetOffer(
                offer = offer,
                identity = identity,
                weightUnit = weightUnit,
                formatWeightWithUnit = formatWeightWithUnit,
                onAcceptDropSet = onAcceptDropSet,
                onDeclineDropSet = onDeclineDropSet,
            )

            is DropSetOfferUiState.AcceptedWaiting -> {
                val percent = percentLabel((offer.acceptedCandidate.percentage.fraction * 100f).toInt())
                val weight = formatDropSetWeight(
                    offer.acceptedCandidate.weightPerCableKg,
                    weightUnit,
                    formatWeightWithUnit,
                )
                val waitText = when (offer.waitState) {
                    DropSetRetryWaitState.PREPARING_TRAINER ->
                        stringResource(Res.string.drop_set_preparing)

                    DropSetRetryWaitState.READY_TO_RETRY ->
                        stringResource(Res.string.drop_set_ready)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(Spacing.medium)
                        .semantics {
                            liveRegion = LiveRegionMode.Polite
                            contentDescription = waitText
                        },
                    verticalArrangement = Arrangement.spacedBy(Spacing.small),
                ) {
                    Text(
                        text = stringResource(Res.string.drop_set_accepted_waiting, percent, weight),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = waitText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            is DropSetOfferUiState.RecoveryRequired -> {
                val accepted = offer.acceptedCandidate
                val recoveryText = stringResource(Res.string.drop_set_recovery)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(Spacing.medium)
                        .semantics {
                            liveRegion = LiveRegionMode.Polite
                            contentDescription = recoveryText
                        },
                    verticalArrangement = Arrangement.spacedBy(Spacing.small),
                ) {
                    Text(
                        text = stringResource(Res.string.drop_set_recovery),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    if (accepted != null) {
                        Text(
                            text = stringResource(
                                Res.string.drop_set_accepted_waiting,
                                percentLabel((accepted.percentage.fraction * 100f).toInt()),
                                formatDropSetWeight(
                                    accepted.weightPerCableKg,
                                    weightUnit,
                                    formatWeightWithUnit,
                                ),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnresolvedDropSetOffer(
    offer: DropSetOfferUiState.Unresolved,
    identity: RestActionIdentity,
    weightUnit: WeightUnit,
    formatWeightWithUnit: (Float, WeightUnit) -> String,
    onAcceptDropSet: (RestActionIdentity, DropPercentage) -> Unit,
    onDeclineDropSet: (RestActionIdentity) -> Unit,
) {
    val offerId = identity.offerId.orEmpty()
    var selection by remember(offerId) { mutableStateOf<DropPercentage?>(null) }
    val retryEnabled = canRetryDropSet(offer, DropSetOfferSelection(offerId, selection))
    val retryDisabledText = stringResource(Res.string.cd_drop_set_retry_disabled)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(Spacing.medium),
        verticalArrangement = Arrangement.spacedBy(Spacing.small),
    ) {
        Text(
            text = stringResource(Res.string.drop_set_offer_question),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics {
                liveRegion = LiveRegionMode.Polite
            },
        )
        Text(
            text = if (offer.remainingDrops == 1) {
                stringResource(Res.string.drop_set_remaining_one)
            } else {
                stringResource(Res.string.drop_set_remaining_many, offer.remainingDrops)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.small),
        ) {
            offer.candidates.forEach { candidate ->
                val percent = percentLabel((candidate.percentage.fraction * 100f).toInt())
                val weight = formatDropSetWeight(
                    candidate.weightPerCableKg,
                    weightUnit,
                    formatWeightWithUnit,
                )
                val selected = selection == candidate.percentage
                val description = if (candidate.enabled) {
                    stringResource(Res.string.cd_drop_set_candidate, percent, weight)
                } else {
                    stringResource(Res.string.cd_drop_set_candidate_unavailable, percent)
                }
                FilterChip(
                    selected = selected,
                    enabled = candidate.enabled,
                    onClick = { selection = candidate.percentage },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .semantics {
                            role = Role.RadioButton
                            this.selected = selected
                            contentDescription = description
                            if (!candidate.enabled) disabled()
                        },
                    label = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = percent,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = if (candidate.enabled) {
                                    weight
                                } else {
                                    stringResource(Res.string.drop_set_candidate_unavailable)
                                },
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
            }
        }
        Button(
            onClick = {
                val percentage = selection ?: return@Button
                if (retryEnabled) onAcceptDropSet(identity, percentage)
            },
            enabled = retryEnabled,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .semantics {
                    if (!retryEnabled) {
                        contentDescription = retryDisabledText
                        disabled()
                    }
                },
        ) {
            Text(stringResource(Res.string.drop_set_retry_set))
        }
        TextButton(
            onClick = { onDeclineDropSet(identity) },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Text(stringResource(Res.string.drop_set_skip))
        }
    }
}

private fun formatDropSetWeight(
    weightPerCableKg: Float,
    weightUnit: WeightUnit,
    formatWeightWithUnit: (Float, WeightUnit) -> String,
): String = formatWeightWithUnit(weightPerCableKg, weightUnit)
