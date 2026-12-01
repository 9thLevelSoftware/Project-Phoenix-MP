package com.devil.phoenixproject.presentation.screen

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.echoLevelLabel
import com.devil.phoenixproject.domain.model.percentLabel
import com.devil.phoenixproject.presentation.components.CenteredScrollColumn
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.WindowWidthSizeClass
import com.devil.phoenixproject.ui.theme.screenBackgroundBrush
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.countdown_echo_level
import projectphoenix.shared.generated.resources.countdown_echo_value
import projectphoenix.shared.generated.resources.rest_target_reps_amrap
import projectphoenix.shared.generated.resources.rest_weight_per_cable

/**
 * Countdown before an autoplay set begins. The host bounds its height: the set details scroll
 * if they must, while Start Now and End Workout stay on screen. [notices] lead the scrolling body.
 */
@Composable
fun CountdownCard(
    countdownSecondsRemaining: Int,
    nextExerciseName: String,
    nextExerciseWeight: Float? = null,
    nextExerciseReps: Int? = null,
    isNextSetAmrap: Boolean = false,
    nextExerciseMode: String? = null,
    currentExerciseIndex: Int? = null,
    totalExercises: Int? = null,
    formatWeight: ((Float) -> String)? = null,
    // Echo sets show their level and eccentric load in place of a weight.
    echoLevel: EchoLevel? = null,
    eccentricLoadPercent: Int? = null,
    onSkipCountdown: () -> Unit,
    onEndWorkout: () -> Unit,
    modifier: Modifier = Modifier,
    // Issue #237: Motion-triggered set start progress (null = disabled, 0..1 = hold progress)
    motionStartHoldProgress: Float? = null,
    notices: @Composable ColumnScope.() -> Unit = {},
    scrollContent: @Composable ColumnScope.() -> Unit = {},
) {
    val countdownSize = when (LocalWindowSizeClass.current.widthSizeClass) {
        WindowWidthSizeClass.Expanded -> 280.dp
        WindowWidthSizeClass.Medium -> 240.dp
        WindowWidthSizeClass.Compact -> 200.dp
    }
    var ringHidden by remember { mutableStateOf(false) }

    val header: @Composable ColumnScope.() -> Unit = {
        if (currentExerciseIndex != null && totalExercises != null && totalExercises > 1) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(
                    text = "Exercise ${currentExerciseIndex + 1} of $totalExercises",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }

        Text(
            text = nextExerciseName,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }

    val setConfiguration: @Composable ColumnScope.() -> Unit = {
        if (nextExerciseWeight != null || nextExerciseReps != null || nextExerciseMode != null || echoLevel != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.medium,
                tonalElevation = 2.dp,
            ) {
                // Chips size to their whole value; one that does not fit beside the others moves to the next row.
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (echoLevel != null && eccentricLoadPercent != null) {
                        CountdownParamChip(
                            icon = Icons.Default.FitnessCenter,
                            label = stringResource(Res.string.countdown_echo_level),
                            value = stringResource(
                                Res.string.countdown_echo_value,
                                echoLevelLabel(echoLevel),
                                percentLabel(eccentricLoadPercent),
                            ),
                        )
                    } else if (nextExerciseWeight != null && formatWeight != null) {
                        CountdownParamChip(
                            icon = Icons.Default.FitnessCenter,
                            label = stringResource(Res.string.rest_weight_per_cable),
                            value = formatWeight(nextExerciseWeight),
                        )
                    }
                    if (isNextSetAmrap || nextExerciseReps != null) {
                        CountdownParamChip(
                            icon = Icons.Default.Repeat,
                            label = "Reps",
                            value = if (isNextSetAmrap) {
                                stringResource(Res.string.rest_target_reps_amrap)
                            } else {
                                nextExerciseReps.toString()
                            },
                        )
                    }
                    if (nextExerciseMode != null) {
                        CountdownParamChip(
                            icon = Icons.Default.Speed,
                            label = "Mode",
                            value = nextExerciseMode,
                        )
                    }
                }
            }
        }
    }

    val actions: @Composable ColumnScope.() -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = onSkipCountdown,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                ),
                shape = MaterialTheme.shapes.medium,
            ) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (ringHidden && countdownSecondsRemaining > 0) "Start Now ($countdownSecondsRemaining)" else "Start Now",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            TextButton(
                onClick = onEndWorkout,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.error,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "End Workout",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(screenBackgroundBrush())
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        if (maxWidth > maxHeight) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    header()
                    CountdownCircle(
                        secondsRemaining = countdownSecondsRemaining,
                        motionStartHoldProgress = motionStartHoldProgress,
                        maxDiameter = countdownSize,
                        onHiddenChange = { ringHidden = it },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    CenteredScrollColumn(modifier = Modifier.weight(1f)) {
                        notices()
                        setConfiguration()
                        scrollContent()
                    }
                    actions()
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                BoxWithConstraints(modifier = Modifier.weight(1f)) {
                    val screenHeight = maxHeight
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        // The ring gets what the header and the set configuration leave of one
                        // screen, so the configuration is visible without scrolling.
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = screenHeight),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            notices()
                            header()
                            CountdownCircle(
                                secondsRemaining = countdownSecondsRemaining,
                                motionStartHoldProgress = motionStartHoldProgress,
                                maxDiameter = countdownSize,
                                onHiddenChange = { ringHidden = it },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            )
                            setConfiguration()
                        }
                        scrollContent()
                    }
                }
                actions()
            }
        }
    }
}

/**
 * The pulsing countdown ring, as large as [maxDiameter] and the space it is given allow; hidden when that is too
 * small to read, which it reports through [onHiddenChange] so the count can show elsewhere.
 */
@Composable
private fun CountdownCircle(
    secondsRemaining: Int,
    motionStartHoldProgress: Float?,
    maxDiameter: Dp,
    onHiddenChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "countdown-pulse")
    val pulse by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )
    // Issue #237: Animate motion-start hold progress for smooth ring-fill
    val animatedHoldProgress by animateFloatAsState(
        targetValue = motionStartHoldProgress ?: 0f,
        animationSpec = tween(durationMillis = 100),
        label = "motion-start-hold",
    )
    val motionStartArcColor = MaterialTheme.colorScheme.tertiary

    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val diameter = minOf(maxDiameter, maxWidth, maxHeight)
        val hidden = diameter < MIN_RING_DIAMETER
        SideEffect { onHiddenChange(hidden) }
        if (hidden) return@BoxWithConstraints
        // The digits scale with the ring rather than the text size setting, so they always fit inside it.
        val digitSize = with(LocalDensity.current) { (diameter * 0.36f).toSp() }

        Box(
            modifier = Modifier.size(diameter),
            contentAlignment = Alignment.Center,
        ) {
            // Outer pulsing ring
            Box(
                modifier = Modifier
                    .size(diameter)
                    .scale(pulse)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.05f),
                            ),
                        ),
                    ),
            )

            // Issue #237: Motion-start ring-fill arc overlay
            if (motionStartHoldProgress != null && animatedHoldProgress > 0f) {
                Canvas(modifier = Modifier.size(diameter - 8.dp)) {
                    drawArc(
                        color = motionStartArcColor,
                        startAngle = -90f,
                        sweepAngle = 360f * animatedHoldProgress,
                        useCenter = false,
                        style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
            }

            // Inner circle
            Box(
                modifier = Modifier
                    .size(diameter - 24.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (secondsRemaining > 0) secondsRemaining.toString() else "GO!",
                    fontSize = digitSize,
                    fontWeight = FontWeight.Black,
                    color = if (secondsRemaining == 0) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
        }
    }
}

/**
 * Individual parameter chip for the countdown card
 */
@Composable
private fun CountdownParamChip(icon: ImageVector, label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .widthIn(min = 88.dp)
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // Value - prominent
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )

        // Label - subtle
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private val MIN_RING_DIAMETER = 80.dp
