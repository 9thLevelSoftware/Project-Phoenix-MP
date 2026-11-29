package com.devil.phoenixproject.presentation.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingFlat
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devil.phoenixproject.domain.model.BiomechanicsSetSummary
import com.devil.phoenixproject.domain.model.BiomechanicsVelocityZone
import com.devil.phoenixproject.domain.model.ForceCurveResult
import com.devil.phoenixproject.domain.model.QualityTrend
import com.devil.phoenixproject.domain.model.SetQualitySummary
import com.devil.phoenixproject.domain.model.StrengthProfile
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.powerloss.PowerLossSetSummaryFacts
import com.devil.phoenixproject.presentation.powerloss.PowerLossAttemptRowUi
import com.devil.phoenixproject.presentation.powerloss.PowerLossRepTableUi
import com.devil.phoenixproject.presentation.powerloss.PowerLossSummaryUi
import com.devil.phoenixproject.presentation.powerloss.PowerLossUiCopy
import com.devil.phoenixproject.presentation.powerloss.PowerLossUiFacts
import com.devil.phoenixproject.presentation.powerloss.powerLossSummaryUi
import com.devil.phoenixproject.presentation.components.RpeIndicator
import com.devil.phoenixproject.presentation.util.AchievedLoadPresentation
import com.devil.phoenixproject.presentation.util.ContentAwareFit
import com.devil.phoenixproject.presentation.util.DurationFormatter
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.presentation.util.WeightDisplayFormatter
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import com.devil.phoenixproject.ui.theme.qualityScoreColor
import com.devil.phoenixproject.ui.theme.velocityZoneColor
import com.devil.phoenixproject.ui.theme.velocityZoneLabel
import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.presentation.components.SessionHeartRateCard
import com.devil.phoenixproject.util.KmpUtils
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Issue #1226: the auto-continue decision for [SetSummaryCard]'s countdown, extracted so
 * the scheduler contract is host-testable without a Compose UI test. The countdown runs
 * only for a live, autoplaying, timed summary that is not held by the Add Exercise flow
 * and is not the routine's terminal summary (which is held like a Manual one).
 */
internal fun shouldAutoContinueSetSummary(
    autoplayEnabled: Boolean,
    summaryCountdownSeconds: Int,
    isHistoryView: Boolean,
    holdAutoContinue: Boolean,
    isTerminalSummary: Boolean,
): Boolean =
    autoplayEnabled &&
        summaryCountdownSeconds > 0 &&
        !isHistoryView &&
        !holdAutoContinue &&
        !isTerminalSummary

/**
 * Enhanced Set Summary Card
 * Shows detailed metrics: reps, volume, mode, peak/avg forces, duration, energy
 */
@Composable
fun SetSummaryCard(
    summary: WorkoutState.SetSummary,
    workoutMode: String,
    weightUnit: WeightUnit,
    kgToDisplay: (Float, WeightUnit) -> Float,
    onContinue: () -> Unit,
    autoplayEnabled: Boolean,
    summaryCountdownSeconds: Int, // Configurable countdown duration (0 = Manual, no auto-continue)
    onAutoContinue: (() -> Unit)? = null,
    onRpeLogged: ((Int) -> Unit)? = null, // Optional RPE callback
    isHistoryView: Boolean = false, // Hide interactive elements when viewing from history
    savedRpe: Int? = null, // Show saved RPE value in history view
    isJustLiftTaggingEnabled: Boolean = false,
    taggedExerciseName: String? = null,
    onTagExerciseClick: (() -> Unit)? = null,
    // #972: optional clear action for an already-labeled Just Lift segment. When
    // null the section keeps the Change-only treatment.
    onClearExerciseLabel: (() -> Unit)? = null,
    buttonLabel: String = "Done", // Contextual label: "Next Set", "Next Exercise", "Complete Routine"
    // Issue #1018: optional secondary action above the primary button (terminal routine
    // summary only). Null keeps today's card byte-for-byte, including history. The label
    // comes from the caller; blank falls back to the existing translated add_exercise key.
    onAddExercise: (() -> Unit)? = null,
    addExerciseLabel: String = "",
    // Issue #1018: holds the auto-continue countdown while the Add Exercise dialogs are
    // open. Set by the caller before the picker opens and never cleared on dialog dismiss —
    // a restarted countdown could complete the routine out from under the user.
    holdAutoContinue: Boolean = false,
    // Issue #1226: the terminal routine summary is held like a Manual one for every
    // summary preference, so this card's auto-continue countdown must be inert there.
    // An explicit tap (onContinue) still proceeds. Non-terminal summaries are unchanged.
    isTerminalSummary: Boolean = false,
    hrmBleManager: HrmBleManager? = null,
    workoutRepository: WorkoutRepository? = null,
    // Issue #1392: power-loss set-summary facts. `WorkoutState.SetSummary.powerLoss`
    // arrives with the parallel packet; passed through PowerLossUiFacts until then.
    // Null renders no power block (plain REP sets unchanged).
    powerLossFacts: PowerLossSetSummaryFacts? = null,
) {
    // State for RPE tracking
    var loggedRpe by remember { mutableStateOf<Int?>(null) }
    val isCooldownActive = hrmBleManager?.isCooldownActive?.collectAsState()?.value ?: false
    val effectiveHoldAutoContinue = holdAutoContinue || isCooldownActive

    // Issue #142: Use a unique key derived from the summary to ensure countdown resets for each new set.
    // Using durationMs and repCount as a composite identifier since these are unique per set completion.
    val summaryKey = remember(summary) { "${summary.durationMs}_${summary.repCount}_${summary.totalVolumeKg}" }

    // Auto-continue countdown - reset when summary changes
    var autoCountdown by remember(summaryKey) {
        mutableStateOf(
            if (shouldAutoContinueSetSummary(
                    autoplayEnabled = autoplayEnabled,
                    summaryCountdownSeconds = summaryCountdownSeconds,
                    isHistoryView = isHistoryView,
                    holdAutoContinue = effectiveHoldAutoContinue,
                    isTerminalSummary = isTerminalSummary,
                )
            ) {
                summaryCountdownSeconds
            } else {
                -1
            },
        )
    }

    // Issue #142: Auto-advance countdown for routine progression.
    // The summaryKey ensures this effect restarts for each unique set completion.
    // Note: LaunchedEffect is automatically cancelled when composable leaves composition,
    // so we don't need explicit isActive checks - delay() will throw CancellationException.
    // Issue #1018: keyed on holdAutoContinue and inert while the hold is set, so opening
    // Add Exercise stops the countdown and a dialog dismiss never restarts it.
    // Issue #1226: also inert at the terminal routine summary (isTerminalSummary).
    LaunchedEffect(summaryKey, autoplayEnabled, summaryCountdownSeconds, effectiveHoldAutoContinue, isTerminalSummary) {
        if (shouldAutoContinueSetSummary(
                autoplayEnabled = autoplayEnabled,
                summaryCountdownSeconds = summaryCountdownSeconds,
                isHistoryView = isHistoryView,
                holdAutoContinue = effectiveHoldAutoContinue,
                isTerminalSummary = isTerminalSummary,
            )
        ) {
            autoCountdown = summaryCountdownSeconds
            while (autoCountdown > 0) {
                kotlinx.coroutines.delay(1000)
                autoCountdown--
            }
            // Countdown completed - advance to next set/exercise
            if (autoCountdown == 0) {
                (onAutoContinue ?: onContinue)()
            }
        }
    }

    // Calculate display values.
    // Primary load display is per-cable. Total volume is already a total value,
    // so it only needs unit conversion. The number then uses the shared weight
    // formatter so a fractional kg/lb volume is not rounded away.
    val displayReps = summary.repCount
    val totalVolumeDisplay = kgToDisplay(summary.totalVolumeKg, weightUnit)
    val unitLabel = stringResource(if (weightUnit == WeightUnit.LB) Res.string.label_lbs else Res.string.label_kg)
    // Issue #1182: an Echo set's primary load is the ACHIEVED measured peak ("Peak load"),
    // never the configured seed. A fixed-load set keeps its configured "Set Weight"; an Echo
    // set with no accepted measurement shows "Load unavailable" (not the seed, not 0).
    // The exact rendered label/value/unit live in AchievedLoadPresentation so they stay testable.
    val primary = AchievedLoadPresentation.setSummaryPrimary(summary, weightUnit)
    val setWeightLabel = primary.label
    val setWeightValueText: String = primary.valueText
    val setWeightUnitText: String = primary.unitText
    val durationFormatted = DurationFormatter.formatDuration(summary.durationMs)

    // Issue #1392 — power-loss summary projection (ui-spec §6). SD6: the headline
    // renders ONLY with its adjacent `8 completed reps · lifting attempt 9`
    // clarification; the completed count is never promoted to the headline.
    // The engine freezes facts into `WorkoutState.SetSummary.powerLoss`; the
    // explicit `powerLossFacts` param stays an override seam for callers/tests.
    val powerLossSummary = PowerLossUiFacts.summaryFacts(powerLossFacts ?: summary.powerLoss)
        ?.let { powerLossSummaryUi(it) }

    // Peak/Avg forces - take max of both cables for display
    // Force values are per-cable measurements; primary display stays per-cable.
    val peakConcentric = WeightDisplayFormatter.toDisplayWeight(maxOf(summary.peakForceConcentricA, summary.peakForceConcentricB), weightUnit)
    val peakEccentric = WeightDisplayFormatter.toDisplayWeight(maxOf(summary.peakForceEccentricA, summary.peakForceEccentricB), weightUnit)
    val avgConcentric = WeightDisplayFormatter.toDisplayWeight(maxOf(summary.avgForceConcentricA, summary.avgForceConcentricB), weightUnit)
    val avgEccentric = WeightDisplayFormatter.toDisplayWeight(maxOf(summary.avgForceEccentricA, summary.avgForceEccentricB), weightUnit)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp), // Reduced from 12dp to fit more content
    ) {
        // Gradient header with Total Reps and Total Volume
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary,
                                MaterialTheme.colorScheme.tertiary,
                            ),
                        ),
                    )
                    .padding(16.dp), // Reduced from 20dp to fit more content
            ) {
                // FlowRow so Total reps / Total volume reflow independently at large font
                // scales (#1385); content-aware shrink-to-fit keeps each value's number
                // token on one line even when the full column is narrower than the token.
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val measurer = rememberTextMeasurer()
                    val density = LocalDensity.current
                    val valueStyle = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold)
                    val repsText = "$displayReps"
                    val volumeText = WeightDisplayFormatter.formatDisplayNumber(totalVolumeDisplay)
                    fun fitValueStyle(text: String): androidx.compose.ui.text.TextStyle {
                        val factor = ContentAwareFit.singleLineFitFontScale(
                            text = text,
                            style = valueStyle,
                            availableDp = maxWidth.value,
                            measurer = measurer,
                            density = density,
                        )
                        return valueStyle.copy(fontSize = (valueStyle.fontSize.value * factor).sp)
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                stringResource(Res.string.summary_total_reps),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f),
                            )
                            Text(
                                repsText,
                                style = fitValueStyle(repsText),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                stringResource(Res.string.summary_total_volume_unit, unitLabel),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f),
                            )
                            Text(
                                volumeText,
                                style = fitValueStyle(volumeText),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        }
                    }
                }
            }
        }

        // Issue #1392 — power-loss block (renders only for POWER sets).
        powerLossSummary?.let { powerUi ->
            PowerLossSummaryBlock(ui = powerUi)
        }

        // Stats Grid: one-column fallback when two cards can't fit their actual content
        // side by side (#1385). The decision measures rendered text at the current font
        // scale — values, labels and units — instead of a fixed width/fontScale ratio,
        // so long or localized content drives stacking.
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val measurer = rememberTextMeasurer()
            val density = LocalDensity.current
            val labelStyle = MaterialTheme.typography.bodySmall
            val valueStyle = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
            val forceLabelStyle = MaterialTheme.typography.bodySmall
            val forceValueStyle = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            val arrowStyle = MaterialTheme.typography.titleMedium
            val rowSpacingDp = 8f // matches ResponsiveStatRow's spacedBy(8.dp)
            val availableDp = maxWidth.value

            // SummaryStatCard requirement: 12dp inset each side, the label row keeps its
            // 18dp icon plus a 4dp gap, and the value/unit FlowRow wraps whole items so it
            // needs the wider item. Units must stay on one line; labels and values may wrap
            // at spaces but never mid-word.
            fun statCardRequiredDp(label: String, value: String, unit: String?): Float {
                val labelRow =
                    ContentAwareFit.requiredTextWidthDp(label, labelStyle, singleLine = false, measurer, density).value + 4f + 18f
                val valueRow = maxOf(
                    ContentAwareFit.requiredTextWidthDp(value, valueStyle, singleLine = false, measurer, density).value,
                    unit?.let {
                        ContentAwareFit.requiredTextWidthDp(it, labelStyle, singleLine = true, measurer, density).value
                    } ?: 0f,
                )
                return maxOf(labelRow, valueRow) + 24f
            }

            // SummaryForceCard requirement: the label may wrap by word; each force item is
            // one Text (value + arrow) that may wrap at the space before its arrow, and the
            // FlowRow wraps whole items, so the wider item decides the row's minimum.
            fun forceCardRequiredDp(label: String, items: List<Pair<String, String>>): Float {
                val labelW = ContentAwareFit.requiredTextWidthDp(label, forceLabelStyle, singleLine = false, measurer, density).value
                val itemW = items.maxOf { (value, arrow) ->
                    maxOf(
                        ContentAwareFit.requiredTextWidthDp(value, forceValueStyle, singleLine = false, measurer, density).value,
                        ContentAwareFit.requiredTextWidthDp(arrow, arrowStyle, singleLine = true, measurer, density).value,
                    )
                }
                return maxOf(labelW, itemW) + 24f
            }

            val peakForceItems = listOf(
                WeightDisplayFormatter.formatDisplayNumber(peakConcentric) to "\u2191",
                WeightDisplayFormatter.formatDisplayNumber(peakEccentric) to "\u2193",
            )
            val avgForceItems = listOf(
                WeightDisplayFormatter.formatDisplayNumber(avgConcentric) to "\u2191",
                WeightDisplayFormatter.formatDisplayNumber(avgEccentric) to "\u2193",
            )
            val energyValue = "${summary.estimatedCalories.roundToInt()}"

            val modeStatLabel = stringResource(Res.string.summary_stat_mode)
            val peakDynamicLabel = stringResource(Res.string.summary_peak_dynamic_unit, unitLabel)
            val avgActiveLabel = stringResource(Res.string.summary_avg_active_unit, unitLabel)
            val durationLabel = stringResource(Res.string.label_duration)
            val energyLabel = stringResource(Res.string.summary_stat_energy)
            val energyUnitLabel = stringResource(Res.string.summary_unit_kcal)

            val pairModifier = Modifier.fillMaxWidth()
            Column(
                modifier = pairModifier,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Row 1: Mode and Heaviest Lift
                ResponsiveStatRow(
                    useTwoColumns = ContentAwareFit.equalColumnsFit(
                        firstRequiredDp = statCardRequiredDp(modeStatLabel, workoutMode, null),
                        secondRequiredDp = statCardRequiredDp(setWeightLabel, setWeightValueText, setWeightUnitText),
                        spacingDp = rowSpacingDp,
                        availableDp = availableDp,
                    ),
                    first = { mod -> SummaryStatCard(label = modeStatLabel, value = workoutMode, icon = Icons.Default.GridView, modifier = mod) },
                    second = { mod -> SummaryStatCard(label = setWeightLabel, value = setWeightValueText, unit = setWeightUnitText, icon = Icons.Default.FitnessCenter, modifier = mod) },
                )

                // Row 2: Peak Force (concentric/eccentric)
                ResponsiveStatRow(
                    useTwoColumns = ContentAwareFit.equalColumnsFit(
                        firstRequiredDp = forceCardRequiredDp(peakDynamicLabel, peakForceItems),
                        secondRequiredDp = forceCardRequiredDp(avgActiveLabel, avgForceItems),
                        spacingDp = rowSpacingDp,
                        availableDp = availableDp,
                    ),
                    first = { mod -> SummaryForceCard(label = peakDynamicLabel, concentricValue = peakConcentric, eccentricValue = peakEccentric, modifier = mod) },
                    second = { mod -> SummaryForceCard(label = avgActiveLabel, concentricValue = avgConcentric, eccentricValue = avgEccentric, modifier = mod) },
                )

                // Row 3: Duration and Energy
                ResponsiveStatRow(
                    useTwoColumns = ContentAwareFit.equalColumnsFit(
                        firstRequiredDp = statCardRequiredDp(durationLabel, durationFormatted, null),
                        secondRequiredDp = statCardRequiredDp(energyLabel, energyValue, energyUnitLabel),
                        spacingDp = rowSpacingDp,
                        availableDp = availableDp,
                    ),
                    first = { mod -> SummaryStatCard(label = durationLabel, value = durationFormatted, icon = Icons.Default.Timer, modifier = mod) },
                    second = { mod -> SummaryStatCard(label = energyLabel, value = energyValue, unit = energyUnitLabel, icon = Icons.Default.LocalFireDepartment, modifier = mod) },
                )

            // Echo Mode Phase Breakdown
            // Echo weights are per-cable; primary display stays per-cable.
            if (summary.isEchoMode && (summary.warmupAvgWeightKg > 0 || summary.workingAvgWeightKg > 0)) {
                EchoPhaseBreakdownCard(
                    warmupReps = summary.warmupReps,
                    workingReps = summary.workingReps,
                    burnoutReps = summary.burnoutReps,
                    warmupAvgWeight = WeightDisplayFormatter.toDisplayWeight(summary.warmupAvgWeightKg, weightUnit),
                    workingAvgWeight = WeightDisplayFormatter.toDisplayWeight(summary.workingAvgWeightKg, weightUnit),
                    burnoutAvgWeight = WeightDisplayFormatter.toDisplayWeight(summary.burnoutAvgWeightKg, weightUnit),
                    peakWeight = WeightDisplayFormatter.toDisplayWeight(summary.peakWeightKg, weightUnit),
                    unitLabel = unitLabel,
                )
            }

            // Rep Quality section (only shown for Phoenix+ tier when quality data is available)
            summary.qualitySummary?.let { quality ->
                QualityStatsSection(quality = quality)
            }

            // Velocity Analysis section (shown when biomechanics data is available)
            summary.biomechanicsSummary?.let { biomechanics ->
                VelocitySummaryCard(biomechanics)
            }

            // Force Curve Summary section (shown when averaged force curve is available)
            summary.biomechanicsSummary?.let { biomechanics ->
                biomechanics.avgForceCurve?.let { curve ->
                    ForceCurveSummaryCard(
                        avgForceCurve = curve,
                        strengthProfile = biomechanics.strengthProfile,
                    )
                }
            }

            // Balance Analysis section (shown when biomechanics data is available)
            summary.biomechanicsSummary?.let { biomechanics ->
                AsymmetrySummaryCard(biomechanics)
            }

            // Just Lift tagging affordance. Visibility is driven purely by the caller via
            // isJustLiftTaggingEnabled so it works in both the live summary and the history view
            // (retroactive tagging of untagged Just Lift sessions).
            if (isJustLiftTaggingEnabled && onTagExerciseClick != null) {
                ExerciseTagSection(
                    taggedExerciseName = taggedExerciseName,
                    onClick = onTagExerciseClick,
                    onClear = onClearExerciseLabel,
                )
            }

            // RPE section - show read-only in history view, interactive in live view
            if (isHistoryView && savedRpe != null) {
                // Show saved RPE as read-only
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp), // Reduced from 16dp to fit more content
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(Res.string.summary_rpe_label),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(Res.string.summary_rpe_out_of_ten, savedRpe),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            } else if (!isHistoryView && onRpeLogged != null) {
                // RPE Capture (optional) - shown if callback is provided in live view
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    // Issue #1345: the prompt is RpeIndicator's leading content, not a Row
                    // sibling, so the expanded slider gets the card's full width.
                    RpeIndicator(
                        currentRpe = loggedRpe,
                        onRpeChanged = { rpe ->
                            loggedRpe = rpe
                            onRpeLogged(rpe)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp), // Reduced from 16dp to fit more content
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                stringResource(Res.string.summary_rpe_prompt_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                stringResource(Res.string.summary_rpe_prompt_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        } // closes BoxWithConstraints

        // HRM Session Analytics Card (live view only; history renders at bottom below rep details)
        if (!isHistoryView) {
            SessionHeartRateCard(
                sessionId = summary.sessionId,
                hrmBleManager = hrmBleManager,
                workoutRepository = workoutRepository,
                showCooldown = false,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }

        // Done/Continue button - only show in live view
        if (!isHistoryView) {
            // Issue #1018: secondary Add Exercise action above the primary button (terminal
            // routine summary only). Null onAddExercise keeps the card unchanged, including
            // history. Label is caller-supplied; blank falls back to the translated
            // add_exercise key (no new hardcoded English label).
            val addExerciseAction = onAddExercise
            if (addExerciseAction != null) {
                OutlinedButton(
                    onClick = addExerciseAction,
                    // Issue #1385: min height — a fixed 56dp clipped the scaled label.
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                    shape = MaterialTheme.shapes.large,
                ) {
                    Text(
                        text = addExerciseLabel.ifBlank { stringResource(Res.string.add_exercise) },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
            Button(
                onClick = onContinue,
                // Issue #1385: min height — a fixed 56dp clipped the scaled label.
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                shape = MaterialTheme.shapes.large,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                ),
            ) {
                val resolvedButtonLabel = if (buttonLabel == "Done") stringResource(Res.string.assessment_done) else buttonLabel
                Text(
                    text = if (autoplayEnabled && summaryCountdownSeconds > 0 && autoCountdown > 0 && !holdAutoContinue) {
                        stringResource(Res.string.summary_button_countdown, resolvedButtonLabel, autoCountdown)
                    } else {
                        resolvedButtonLabel
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExerciseTagSection(
    taggedExerciseName: String?,
    onClick: () -> Unit,
    onClear: (() -> Unit)? = null,
) {
    val isUntagged = taggedExerciseName == null
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = if (isUntagged) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
    ) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(min = 160.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.FitnessCenter,
                    contentDescription = null,
                    tint = if (isUntagged) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = taggedExerciseName
                            ?: stringResource(Res.string.tag_exercise_prompt),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isUntagged) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                    if (isUntagged) {
                        Text(
                            text = stringResource(Res.string.tag_exercise_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    } else {
                        Text(
                            text = stringResource(Res.string.exercise_tagged),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isUntagged) {
                    FilledTonalButton(
                        onClick = onClick,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(Res.string.tag_exercise_action))
                    }
                } else {
                    TextButton(
                        onClick = onClick,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(Res.string.action_change))
                    }
                    // #972: Clear is its own control and must never open the picker.
                    if (onClear != null) {
                        TextButton(
                            onClick = onClear,
                            modifier = Modifier.heightIn(min = 48.dp),
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                        ) {
                            Text(stringResource(Res.string.action_clear_label))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Lays out two stat cards side-by-side when [useTwoColumns], or stacked full-width otherwise.
 * The caller decides via actual width/fontScale metrics; this keeps each row responsive (#1385).
 */
@Composable
private fun ResponsiveStatRow(
    useTwoColumns: Boolean,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    if (useTwoColumns) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            first(Modifier.weight(1f))
            second(Modifier.weight(1f))
        }
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            first(Modifier.fillMaxWidth())
            second(Modifier.fillMaxWidth())
        }
    }
}

/**
 * Individual stat card for the summary grid
 */
@Composable
private fun SummaryStatCard(
    label: String,
    value: String,
    unit: String? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp), // Reduced from 16dp to fit more content
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Issue #1345: weighted so the label wraps by word and the icon keeps its size.
                Text(
                    label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                icon?.let {
                    Icon(
                        it,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp)) // Reduced from 8dp to fit more content
            // Issue #1345: a FlowRow, not a Row, so a unit that does not fit beside the value
            // moves below it whole instead of being squeezed to one character per line.
            FlowRow(
                itemVerticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    value,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                unit?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
            }
        }
    }
}

/**
 * Force card showing concentric (up arrow) and eccentric (down arrow) values
 */
@Composable
private fun SummaryForceCard(label: String, concentricValue: Float, eccentricValue: Float, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp), // Reduced from 16dp to fit more content
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp)) // Reduced from 8dp to fit more content
            // Issue #1345: a FlowRow so the eccentric value moves to the next line when both
            // do not fit, and each value is one Text with its arrow so neither is squeezed.
            FlowRow(
                itemVerticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Concentric (lifting) with up arrow
                ForceValueText(
                    value = WeightDisplayFormatter.formatDisplayNumber(concentricValue),
                    arrow = "\u2191",
                    arrowColor = MaterialTheme.colorScheme.primary,
                )
                // Eccentric (lowering) with down arrow
                ForceValueText(
                    value = WeightDisplayFormatter.formatDisplayNumber(eccentricValue),
                    arrow = "\u2193",
                    arrowColor = MaterialTheme.colorScheme.secondary,
                )
            }
        }
    }
}

@Composable
private fun ForceValueText(value: String, arrow: String, arrowColor: Color) {
    val arrowStyle = MaterialTheme.typography.titleMedium
    Text(
        buildAnnotatedString {
            append(value)
            withStyle(
                SpanStyle(
                    color = arrowColor,
                    fontSize = arrowStyle.fontSize,
                    fontWeight = arrowStyle.fontWeight,
                ),
            ) {
                append(" $arrow")
            }
        },
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/**
 * Echo Mode Phase Breakdown Card
 * Shows average weight per phase (warmup, working, burnout) with rep counts
 */
@Composable
private fun EchoPhaseBreakdownCard(
    warmupReps: Int,
    workingReps: Int,
    burnoutReps: Int,
    warmupAvgWeight: Float,
    workingAvgWeight: Float,
    burnoutAvgWeight: Float,
    peakWeight: Float,
    unitLabel: String,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            // Header: FlowRow so the peak text wraps below the title at large font scales
            // instead of being squeezed into a narrow remainder (#1385).
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    stringResource(Res.string.summary_echo_phase_breakdown),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
                Text(
                    stringResource(
                        Res.string.summary_echo_peak_per_cable,
                        WeightDisplayFormatter.formatDisplayNumber(peakWeight),
                        unitLabel,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Phase breakdown: FlowRow so phase columns wrap at large font scales (#1385).
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                // Warmup Phase
                if (warmupReps > 0 || warmupAvgWeight > 0) {
                    PhaseStatColumn(
                        phaseName = stringResource(Res.string.hrm_phase_warmup),
                        reps = warmupReps,
                        avgWeight = warmupAvgWeight,
                        unitLabel = unitLabel,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }

                // Working Phase
                PhaseStatColumn(
                    phaseName = stringResource(Res.string.hrm_phase_working),
                    reps = workingReps,
                    avgWeight = workingAvgWeight,
                    unitLabel = unitLabel,
                    color = MaterialTheme.colorScheme.primary,
                    isPrimary = true,
                )

                // Burnout Phase
                if (burnoutReps > 0 || burnoutAvgWeight > 0) {
                    PhaseStatColumn(
                        phaseName = stringResource(Res.string.summary_burnout_phase),
                        reps = burnoutReps,
                        avgWeight = burnoutAvgWeight,
                        unitLabel = unitLabel,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }
        }
    }
}

/**
 * Individual phase stat column for Echo breakdown
 */
@Composable
private fun PhaseStatColumn(phaseName: String, reps: Int, avgWeight: Float, unitLabel: String, color: Color, isPrimary: Boolean = false) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            phaseName,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            fontWeight = if (isPrimary) FontWeight.Bold else FontWeight.Normal,
        )
        Text(
            WeightDisplayFormatter.formatDisplayNumber(avgWeight),
            style = if (isPrimary) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            stringResource(Res.string.summary_unit_per_cable, unitLabel),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (reps > 0) {
            Text(
                stringResource(Res.string.recovery_reps_count, reps),
                style = MaterialTheme.typography.bodySmall,
                color = color,
            )
        }
    }
}

// ===== Velocity Analysis Section =====

/**
 * Format MCV from mm/s to an m/s display string (two decimal places) using integer arithmetic (KMP-safe).
 *
 * Truncates via integer mm/s division: `toInt()` drops any fractional mm/s, then
 * `(mm/s % 1000) / 10` drops the leftover units of mm/s (thousandths of a meter).
 * WorkoutHud.formatMcv rounds to the nearest hundredth of a meter instead.
 */
private fun formatMcvDisplay(mcvMmS: Float): String {
    val mcv = mcvMmS.toInt().coerceAtLeast(0)
    val whole = mcv / 1000
    val decimal = ((mcv % 1000) / 10).toString().padStart(2, '0')
    return "$whole.$decimal"
}

/**
 * Velocity summary card showing avg MCV, peak velocity, velocity loss, and zone distribution.
 * Displayed on set summary screen when biomechanics data is available.
 */
@Composable
private fun VelocitySummaryCard(biomechanics: BiomechanicsSetSummary) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Default.Speed,
                        contentDescription = stringResource(Res.string.cd_velocity),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        stringResource(Res.string.summary_velocity_analysis),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            // Stats row: Avg MCV, Peak, Velocity Loss
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                // Avg MCV
                Column(
                    modifier = Modifier.widthIn(min = 84.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(Res.string.summary_avg_mcv),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        formatMcvDisplay(biomechanics.avgMcvMmS),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = velocityZoneColor(BiomechanicsVelocityZone.fromMcv(biomechanics.avgMcvMmS)),
                    )
                    Text(
                        stringResource(Res.string.summary_unit_m_per_s),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Peak Velocity
                Column(
                    modifier = Modifier.widthIn(min = 84.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(Res.string.hud_peak),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        formatMcvDisplay(biomechanics.peakVelocityMmS),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        stringResource(Res.string.summary_unit_m_per_s),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Velocity Loss
                Column(
                    modifier = Modifier.widthIn(min = 84.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(Res.string.hud_velocity_loss),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val lossText = biomechanics.totalVelocityLossPercent?.let { loss ->
                        "${loss.toInt()}%"
                    } ?: "--"
                    val accessColors = AccessibilityTheme.colors
                    val lossColor = biomechanics.totalVelocityLossPercent?.let { loss ->
                        when {
                            loss >= 20f -> accessColors.error
                            loss >= 10f -> accessColors.warning
                            else -> accessColors.success
                        }
                    } ?: MaterialTheme.colorScheme.onSurfaceVariant
                    Text(
                        lossText,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = lossColor,
                    )
                }
            }

            // Zone distribution bar
            if (biomechanics.zoneDistribution.isNotEmpty()) {
                val totalReps = biomechanics.zoneDistribution.values.sum()
                if (totalReps > 0) {
                    // Stacked horizontal bar
                    val zoneOrder = listOf(
                        BiomechanicsVelocityZone.EXPLOSIVE,
                        BiomechanicsVelocityZone.FAST,
                        BiomechanicsVelocityZone.MODERATE,
                        BiomechanicsVelocityZone.SLOW,
                        BiomechanicsVelocityZone.GRIND,
                    )
                    val activeZones = zoneOrder.filter { (biomechanics.zoneDistribution[it] ?: 0) > 0 }

                    // Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(12.dp),
                    ) {
                        for (zone in activeZones) {
                            val count = biomechanics.zoneDistribution[zone] ?: 0
                            val weight = count.toFloat() / totalReps
                            Box(
                                modifier = Modifier
                                    .weight(weight)
                                    .fillMaxHeight()
                                    .background(
                                        velocityZoneColor(zone),
                                        shape = when (zone) {
                                            activeZones.first() -> RoundedCornerShape(
                                                topStart = 6.dp,
                                                bottomStart = 6.dp,
                                                topEnd = if (activeZones.size == 1) 6.dp else 0.dp,
                                                bottomEnd = if (activeZones.size == 1) 6.dp else 0.dp,
                                            )

                                            activeZones.last() -> RoundedCornerShape(
                                                topEnd = 6.dp,
                                                bottomEnd = 6.dp,
                                            )

                                            else -> RoundedCornerShape(0.dp)
                                        },
                                    ),
                            )
                        }
                    }

                    // Zone labels with counts
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        for (zone in activeZones) {
                            val count = biomechanics.zoneDistribution[zone] ?: 0
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(velocityZoneColor(zone), MaterialTheme.shapes.extraSmall),
                                )
                                Text(
                                    stringResource(Res.string.summary_zone_count, velocityZoneLabel(zone), count),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ===== Force Curve Summary Section =====

/**
 * Strength profile display name mapping.
 */
@Composable
private fun strengthProfileDisplayName(profile: StrengthProfile): String = stringResource(
    when (profile) {
        StrengthProfile.ASCENDING -> Res.string.biomech_strength_ascending
        StrengthProfile.DESCENDING -> Res.string.biomech_strength_descending
        StrengthProfile.BELL_SHAPED -> Res.string.summary_strength_bell_curve
        StrengthProfile.FLAT -> Res.string.biomech_strength_flat
    },
)

/**
 * Force curve summary card for post-set review.
 * Larger than the HUD mini-graph: shows averaged concentric force curve with sticking point
 * annotation, strength profile badge, and peak/min force stats.
 */
@Composable
private fun ForceCurveSummaryCard(avgForceCurve: ForceCurveResult, strengthProfile: StrengthProfile) {
    val forceData = avgForceCurve.normalizedForceN
    if (forceData.isEmpty()) return

    val primaryColor = MaterialTheme.colorScheme.primary
    val errorColor = AccessibilityTheme.colors.error
    val stickingPointPct = avgForceCurve.stickingPointPct

    // Compute stats
    val maxForce = forceData.max()
    val minForce = forceData.min()
    // Min force excluding first/last 5% (transition noise) for display
    val interiorStart = (forceData.size * 0.05f).toInt().coerceAtLeast(1)
    val interiorEnd = (forceData.size * 0.95f).toInt().coerceAtMost(forceData.size - 1)
    val interiorMinForce = if (interiorStart < interiorEnd) {
        forceData.slice(interiorStart..interiorEnd).min()
    } else {
        minForce
    }
    val forceRange = (maxForce - minForce).coerceAtLeast(1f)

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Header row: title + strength profile badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(Res.string.summary_force_curve_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                // Strength profile badge
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(
                        text = strengthProfileDisplayName(strengthProfile),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            // Force curve Canvas
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp),
            ) {
                val canvasWidth = size.width
                val canvasHeight = size.height

                // Draw filled area under curve
                val fillPath = Path()
                forceData.forEachIndexed { index, force ->
                    val x = (index.toFloat() / (forceData.size - 1)) * canvasWidth
                    val y = canvasHeight - ((force - minForce) / forceRange) * canvasHeight
                    if (index == 0) fillPath.moveTo(x, y) else fillPath.lineTo(x, y)
                }
                fillPath.lineTo(canvasWidth, canvasHeight)
                fillPath.lineTo(0f, canvasHeight)
                fillPath.close()
                drawPath(fillPath, color = primaryColor.copy(alpha = 0.15f))

                // Draw curve line
                val linePath = Path()
                forceData.forEachIndexed { index, force ->
                    val x = (index.toFloat() / (forceData.size - 1)) * canvasWidth
                    val y = canvasHeight - ((force - minForce) / forceRange) * canvasHeight
                    if (index == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
                }
                drawPath(linePath, color = primaryColor, style = Stroke(width = 2.dp.toPx()))

                // Sticking point marker
                stickingPointPct?.let { pct ->
                    val spX = (pct / 100f) * canvasWidth
                    val spIndex = pct.toInt().coerceIn(0, forceData.lastIndex)
                    val spY = canvasHeight - ((forceData[spIndex] - minForce) / forceRange) * canvasHeight

                    // Dashed vertical error line
                    drawLine(
                        color = errorColor.copy(alpha = 0.6f),
                        start = Offset(spX, 0f),
                        end = Offset(spX, canvasHeight),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(
                            intervals = floatArrayOf(6.dp.toPx(), 4.dp.toPx()),
                            phase = 0f,
                        ),
                    )

                    // Error-color circle at sticking point on curve
                    drawCircle(
                        color = errorColor,
                        radius = 5.dp.toPx(),
                        center = Offset(spX, spY),
                    )
                }
            }

            // X-axis labels: 0%, 50%, 100% ROM
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "0%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "50%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "100%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Stats row: Sticking Point, Peak Force, Min Force
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                // Sticking Point
                Column(
                    modifier = Modifier.widthIn(min = 84.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(Res.string.summary_sticking_point),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(Res.string.summary_rom_value, (stickingPointPct?.toInt()?.toString() ?: "--")),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = if (stickingPointPct != null) errorColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Peak Force
                Column(
                    modifier = Modifier.widthIn(min = 84.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(Res.string.summary_peak_force),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(Res.string.summary_force_newton, maxForce.toInt()),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                // Min Force (interior, excluding edges)
                Column(
                    modifier = Modifier.widthIn(min = 84.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(Res.string.summary_min_force),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(Res.string.summary_force_newton, interiorMinForce.toInt()),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

// ===== Balance Analysis Section =====

/**
 * Asymmetry severity color from AccessibilityTheme.
 */
@Composable
private fun asymmetrySeverityColor(percent: Float): Color {
    val colors = AccessibilityTheme.colors
    return when {
        percent > 15f -> colors.asymmetryBad
        percent >= 10f -> colors.asymmetryCaution
        else -> colors.asymmetryGood
    }
}

/**
 * Asymmetry trend direction computed from first-half vs second-half rep data.
 */
private enum class AsymmetryTrend { IMPROVING, STABLE, WORSENING }

/**
 * Balance analysis summary card showing avg asymmetry %, dominant side, trend,
 * and per-rep asymmetry sparkline. Displayed on set summary for Phoenix-tier users (SUM-03, ASYM-06).
 */
@Composable
private fun AsymmetrySummaryCard(biomechanics: BiomechanicsSetSummary) {
    val repAsymmetries = biomechanics.repResults.map { it.asymmetry.asymmetryPercent }

    // Compute trend from first-half vs second-half average
    val trend = if (repAsymmetries.size >= 2) {
        val midpoint = repAsymmetries.size / 2
        val firstHalfAvg = repAsymmetries.subList(0, midpoint).average().toFloat()
        val secondHalfAvg = repAsymmetries.subList(midpoint, repAsymmetries.size).average().toFloat()
        when {
            secondHalfAvg > firstHalfAvg + 2f -> AsymmetryTrend.WORSENING
            firstHalfAvg > secondHalfAvg + 2f -> AsymmetryTrend.IMPROVING
            else -> AsymmetryTrend.STABLE
        }
    } else {
        AsymmetryTrend.STABLE
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Header row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.CompareArrows,
                    contentDescription = stringResource(Res.string.cd_balance),
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    stringResource(Res.string.summary_balance_analysis),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            // Main stats row: Avg Asymmetry, Dominant Side, Trend
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                // Avg Asymmetry
                Column(
                    modifier = Modifier.widthIn(min = 84.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(Res.string.summary_avg_asymmetry),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "${biomechanics.avgAsymmetryPercent.toInt()}%",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = asymmetrySeverityColor(biomechanics.avgAsymmetryPercent),
                    )
                }

                // Dominant Side
                Column(
                    modifier = Modifier.widthIn(min = 84.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(Res.string.summary_dominant_side),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val sideLabel = stringResource(
                        when (biomechanics.dominantSide) {
                            "A" -> Res.string.summary_side_left_a
                            "B" -> Res.string.summary_side_right_b
                            else -> Res.string.biomech_side_balanced
                        },
                    )
                    Text(
                        sideLabel,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                // Trend
                Column(
                    modifier = Modifier.widthIn(min = 84.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(Res.string.summary_trend_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val trendIcon = when (trend) {
                        AsymmetryTrend.WORSENING -> Icons.AutoMirrored.Filled.TrendingUp
                        AsymmetryTrend.IMPROVING -> Icons.AutoMirrored.Filled.TrendingDown
                        AsymmetryTrend.STABLE -> Icons.AutoMirrored.Filled.TrendingFlat
                    }
                    val trendColor = when (trend) {
                        AsymmetryTrend.WORSENING -> AccessibilityTheme.colors.error
                        AsymmetryTrend.IMPROVING -> AccessibilityTheme.colors.success
                        AsymmetryTrend.STABLE -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val trendLabel = stringResource(
                        when (trend) {
                            AsymmetryTrend.WORSENING -> Res.string.summary_trend_worsening
                            AsymmetryTrend.IMPROVING -> Res.string.summary_trend_improving
                            AsymmetryTrend.STABLE -> Res.string.summary_trend_stable
                        },
                    )
                    Icon(
                        trendIcon,
                        contentDescription = trendLabel,
                        modifier = Modifier.size(20.dp),
                        tint = trendColor,
                    )
                    Text(
                        trendLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = trendColor,
                    )
                }
            }

            // Per-rep asymmetry sparkline (shown if >= 3 reps)
            if (repAsymmetries.size >= 3) {
                AsymmetrySparkline(repAsymmetries)
            }
        }
    }
}

/**
 * Per-rep asymmetry sparkline with severity-colored segments
 * and a dashed reference line at 10% (yellow threshold).
 */
@Composable
private fun AsymmetrySparkline(asymmetryValues: List<Float>) {
    val thresholdYellow = 10f

    // Pre-compute colors in @Composable scope for Canvas use
    val cautionColor = AccessibilityTheme.colors.asymmetryCaution
    val segmentColors = if (asymmetryValues.size > 1) {
        (0 until asymmetryValues.size - 1).map { i ->
            val avgValue = (asymmetryValues[i] + asymmetryValues[i + 1]) / 2f
            asymmetrySeverityColor(avgValue)
        }
    } else {
        emptyList()
    }
    val dotColors = asymmetryValues.map { value -> asymmetrySeverityColor(value) }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp),
    ) {
        val canvasWidth = size.width
        val canvasHeight = size.height
        val padding = 4.dp.toPx()

        val effectiveWidth = canvasWidth - padding * 2
        val effectiveHeight = canvasHeight - padding * 2

        // Scale: 0% to max(30%, actual max) for readable chart
        val maxVal = maxOf(30f, asymmetryValues.max())
        val xStep = if (asymmetryValues.size > 1) effectiveWidth / (asymmetryValues.size - 1) else effectiveWidth / 2

        // Compute points
        val points = asymmetryValues.mapIndexed { index, value ->
            val x = padding + if (asymmetryValues.size > 1) index * xStep else effectiveWidth / 2
            val y = padding + effectiveHeight * (1f - value / maxVal)
            Offset(x, y)
        }

        // Draw dashed reference line at 10% (yellow threshold)
        val refY = padding + effectiveHeight * (1f - thresholdYellow / maxVal)
        drawLine(
            color = cautionColor.copy(alpha = 0.5f),
            start = Offset(padding, refY),
            end = Offset(padding + effectiveWidth, refY),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(
                intervals = floatArrayOf(6.dp.toPx(), 4.dp.toPx()),
                phase = 0f,
            ),
        )

        // Draw line segments with severity colors
        for (i in 0 until points.size - 1) {
            drawLine(
                color = segmentColors[i],
                start = points[i],
                end = points[i + 1],
                strokeWidth = 2.dp.toPx(),
            )
        }

        // Draw dots at each point
        points.forEachIndexed { index, point ->
            drawCircle(
                color = dotColors[index],
                radius = 3.dp.toPx(),
                center = point,
            )
        }
    }
}

// ===== Rep Quality Section =====

/**
 * Rep Quality stats section with sparkline, swipeable radar chart, trend, and improvement tip.
 * Shown after set completion for Phoenix+ tier users.
 */
@Composable
private fun QualityStatsSection(quality: SetQualitySummary) {
    var showRadar by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Header with trend indicator
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        stringResource(Res.string.summary_rep_quality),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    val trendIcon = when (quality.trend) {
                        QualityTrend.IMPROVING -> Icons.AutoMirrored.Filled.TrendingUp
                        QualityTrend.STABLE -> Icons.AutoMirrored.Filled.TrendingFlat
                        QualityTrend.DECLINING -> Icons.AutoMirrored.Filled.TrendingDown
                    }
                    val trendColor = when (quality.trend) {
                        QualityTrend.IMPROVING -> AccessibilityTheme.colors.success
                        QualityTrend.STABLE -> MaterialTheme.colorScheme.onSurfaceVariant
                        QualityTrend.DECLINING -> AccessibilityTheme.colors.error
                    }
                    Icon(
                        trendIcon,
                        contentDescription = quality.trend.name,
                        modifier = Modifier.size(18.dp),
                        tint = trendColor,
                    )
                }
                // Trend label
                val trendLabel = stringResource(
                    when (quality.trend) {
                        QualityTrend.IMPROVING -> Res.string.summary_trend_improving
                        QualityTrend.STABLE -> Res.string.summary_trend_stable
                        QualityTrend.DECLINING -> Res.string.summary_trend_declining
                    },
                )
                val trendLabelColor = when (quality.trend) {
                    QualityTrend.IMPROVING -> AccessibilityTheme.colors.success
                    QualityTrend.STABLE -> MaterialTheme.colorScheme.onSurfaceVariant
                    QualityTrend.DECLINING -> AccessibilityTheme.colors.error
                }
                Text(
                    trendLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = trendLabelColor,
                )
            }

            // Stats row: Average (large), Best, Worst
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                // Average score (large, color-coded)
                Column(
                    modifier = Modifier.widthIn(min = 84.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(Res.string.summary_quality_average),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "${quality.averageScore}",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = qualityScoreColor(quality.averageScore),
                    )
                }
                // Best rep
                Column(
                    modifier = Modifier.widthIn(min = 84.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(Res.string.summary_quality_best),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(Res.string.summary_quality_rep_score, quality.bestRepNumber, quality.bestScore),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = qualityScoreColor(quality.bestScore),
                    )
                }
                // Worst rep
                Column(
                    modifier = Modifier.widthIn(min = 84.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(Res.string.summary_quality_worst),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(Res.string.summary_quality_rep_score, quality.worstRepNumber, quality.worstScore),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = qualityScoreColor(quality.worstScore),
                    )
                }
            }

            // Swipeable content: sparkline vs radar chart
            val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion
            AnimatedContent(
                targetState = showRadar,
                transitionSpec = {
                    if (reduceMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        fadeIn() togetherWith fadeOut()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showRadar = !showRadar },
            ) { isRadar ->
                if (isRadar) {
                    RadarChart(quality = quality)
                } else {
                    QualitySparkline(quality = quality)
                }
            }

            // Swipe hint
            Text(
                text = stringResource(if (showRadar) Res.string.summary_tap_for_sparkline else Res.string.summary_tap_for_radar),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )

            // Weakest component improvement tip
            WeakestComponentTip(quality = quality)
        }
    }
}

/**
 * Mini sparkline chart showing per-rep quality scores.
 */
@Composable
private fun QualitySparkline(quality: SetQualitySummary) {
    val scores = quality.repScores.map { it.composite }
    if (scores.isEmpty()) return

    // Pre-compute colors in @Composable scope for Canvas use
    val dotColors = scores.map { score -> qualityScoreColor(score) }
    val segmentColors = if (scores.size > 1) {
        (0 until scores.size - 1).map { i ->
            val startColor = dotColors[i]
            val endColor = dotColors[i + 1]
            Color(
                red = (startColor.red + endColor.red) / 2f,
                green = (startColor.green + endColor.green) / 2f,
                blue = (startColor.blue + endColor.blue) / 2f,
                alpha = 1f,
            )
        }
    } else {
        emptyList()
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp),
    ) {
        val canvasWidth = size.width
        val canvasHeight = size.height
        val padding = 4.dp.toPx()

        val effectiveWidth = canvasWidth - padding * 2
        val effectiveHeight = canvasHeight - padding * 2

        val xStep = if (scores.size > 1) effectiveWidth / (scores.size - 1) else effectiveWidth / 2
        val minScore = 0f
        val maxScore = 100f

        val points = scores.mapIndexed { index, score ->
            val x = padding + if (scores.size > 1) index * xStep else effectiveWidth / 2
            val y = padding + effectiveHeight * (1f - (score - minScore) / (maxScore - minScore))
            Offset(x, y)
        }

        // Draw line connecting points
        for (i in 0 until points.size - 1) {
            drawLine(
                color = segmentColors[i],
                start = points[i],
                end = points[i + 1],
                strokeWidth = 2.dp.toPx(),
            )
        }

        // Draw dots at each point
        points.forEachIndexed { index, point ->
            drawCircle(
                color = dotColors[index],
                radius = 3.dp.toPx(),
                center = point,
            )
        }
    }
}

/**
 * Radar/spider chart showing average component scores across all reps in the set.
 * Four axes: ROM (max 30), Velocity (max 25), Eccentric (max 25), Smoothness (max 20).
 * Uses a Box overlay approach to place Compose Text labels around the Canvas chart.
 */
@Composable
private fun RadarChart(quality: SetQualitySummary) {
    if (quality.repScores.isEmpty()) return

    // Average component scores across all reps
    val avgRom = quality.repScores.map { it.romScore }.average().toFloat()
    val avgVelocity = quality.repScores.map { it.velocityScore }.average().toFloat()
    val avgEccentric = quality.repScores.map { it.eccentricControlScore }.average().toFloat()
    val avgSmoothness = quality.repScores.map { it.smoothnessScore }.average().toFloat()

    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
    val radarBaseColor = AccessibilityTheme.colors.success
    val fillColor = radarBaseColor.copy(alpha = 0.25f)
    val strokeColor = radarBaseColor

    // Axes: ROM (top), Velocity (right), Eccentric (bottom), Smoothness (left)
    val axisValues = listOf(avgRom / 30f, avgVelocity / 25f, avgEccentric / 25f, avgSmoothness / 20f)
    val numAxes = 4

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val stackSideLabels = maxWidth < 300.dp || LocalDensity.current.fontScale >= 1.5f
        val sideLabelWidth = (maxWidth * 0.25f).coerceIn(64.dp, 92.dp)

        val radarCanvas: @Composable (Modifier) -> Unit = { canvasModifier ->
            Canvas(modifier = canvasModifier.height(120.dp)) {
                val centerX = size.width / 2f
                val centerY = size.height / 2f
                val radius = minOf(centerX, centerY) - 4.dp.toPx()

                val angleStep = (2.0 * kotlin.math.PI / numAxes).toFloat()
                val startAngle = (-kotlin.math.PI / 2.0).toFloat()

                // Draw grid polygons (25%, 50%, 75%, 100%)
                for (level in listOf(0.25f, 0.5f, 0.75f, 1.0f)) {
                    val gridPath = Path()
                    for (i in 0 until numAxes) {
                        val angle = startAngle + i * angleStep
                        val x = centerX + radius * level * cos(angle)
                        val y = centerY + radius * level * sin(angle)
                        if (i == 0) gridPath.moveTo(x, y) else gridPath.lineTo(x, y)
                    }
                    gridPath.close()
                    drawPath(gridPath, color = gridColor, style = Stroke(width = 1.dp.toPx()))
                }

                // Draw axis lines
                for (i in 0 until numAxes) {
                    val angle = startAngle + i * angleStep
                    val endX = centerX + radius * cos(angle)
                    val endY = centerY + radius * sin(angle)
                    drawLine(
                        color = gridColor,
                        start = Offset(centerX, centerY),
                        end = Offset(endX, endY),
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                // Draw data polygon
                val dataPath = Path()
                for (i in 0 until numAxes) {
                    val angle = startAngle + i * angleStep
                    val normalizedValue = axisValues[i].coerceIn(0f, 1f)
                    val x = centerX + radius * normalizedValue * cos(angle)
                    val y = centerY + radius * normalizedValue * sin(angle)
                    if (i == 0) dataPath.moveTo(x, y) else dataPath.lineTo(x, y)
                }
                dataPath.close()
                drawPath(dataPath, color = fillColor)
                drawPath(dataPath, color = strokeColor, style = Stroke(width = 2.dp.toPx()))

                // Draw data points
                for (i in 0 until numAxes) {
                    val angle = startAngle + i * angleStep
                    val normalizedValue = axisValues[i].coerceIn(0f, 1f)
                    val x = centerX + radius * normalizedValue * cos(angle)
                    val y = centerY + radius * normalizedValue * sin(angle)
                    drawCircle(color = strokeColor, radius = 3.dp.toPx(), center = Offset(x, y))
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Top label: ROM
            Text(
                stringResource(Res.string.summary_radar_rom, KmpUtils.formatFloat(avgRom, 1)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )

            if (stackSideLabels) {
                radarCanvas(Modifier.fillMaxWidth())
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        stringResource(Res.string.summary_radar_smooth_inline, KmpUtils.formatFloat(avgSmoothness, 1)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(Res.string.summary_radar_velocity_inline, KmpUtils.formatFloat(avgVelocity, 1)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Left label: Smoothness
                    Text(
                        stringResource(Res.string.summary_radar_smooth_stacked, KmpUtils.formatFloat(avgSmoothness, 1)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(sideLabelWidth),
                    )

                    // Canvas for radar chart (no text)
                    radarCanvas(Modifier.weight(1f))

                    // Right label: Velocity
                    Text(
                        stringResource(Res.string.summary_radar_velocity_stacked, KmpUtils.formatFloat(avgVelocity, 1)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(sideLabelWidth),
                    )
                }
            }

            // Bottom label: Eccentric
            Text(
                stringResource(Res.string.summary_radar_eccentric, KmpUtils.formatFloat(avgEccentric, 1)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * Shows a brief improvement tip for the weakest component.
 */
@Composable
private fun WeakestComponentTip(quality: SetQualitySummary) {
    if (quality.repScores.isEmpty()) return

    // Calculate average component scores as percentage of max
    val avgRom = quality.repScores.map { it.romScore }.average().toFloat()
    val avgVelocity = quality.repScores.map { it.velocityScore }.average().toFloat()
    val avgEccentric = quality.repScores.map { it.eccentricControlScore }.average().toFloat()
    val avgSmoothness = quality.repScores.map { it.smoothnessScore }.average().toFloat()

    data class Component(val name: String, val percentage: Float, val tip: String)

    val components = listOf(
        Component(
            stringResource(Res.string.summary_component_rom),
            avgRom / 30f,
            stringResource(Res.string.summary_tip_rom),
        ),
        Component(
            stringResource(Res.string.summary_component_velocity),
            avgVelocity / 25f,
            stringResource(Res.string.summary_tip_velocity),
        ),
        Component(
            stringResource(Res.string.summary_component_eccentric),
            avgEccentric / 25f,
            stringResource(Res.string.summary_tip_eccentric),
        ),
        Component(
            stringResource(Res.string.summary_component_smoothness),
            avgSmoothness / 20f,
            stringResource(Res.string.summary_tip_smoothness),
        ),
    )

    val weakest = components.minByOrNull { it.percentage } ?: return

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
        ),
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Default.Lightbulb,
                contentDescription = stringResource(Res.string.cd_tip),
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.secondary,
            )
            Text(
                "${weakest.name}: ${weakest.tip}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

/**
 * Issue #1392 — power-loss summary block (ui-spec §6, SD6 binding).
 *
 * The `Stopped at rep 9 — 21% power loss (best: rep 2)` headline renders ONLY
 * adjacent to its `8 completed reps · lifting attempt 9` clarification; the
 * completed count comes from actualReps and is never promoted to the headline.
 */
@Composable
private fun PowerLossSummaryBlock(ui: PowerLossSummaryUi) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ui.powerActiveBadge?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            ui.headline?.let { headline ->
                Text(
                    text = headline,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                // SD6: the clarification must render adjacent to the headline.
                ui.clarification?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            ui.unavailableLine?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ui.secondaryLine?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = ui.configLine,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = ui.helpLine,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            )
            // ui-spec F06 — per-attempt MCP table behind a `Power details`
            // expandable. Rows carry text badges inline (coreLine) and expandable
            // detail pairs (reference-at-decision, ROM A/B, con/ecc with quality).
            PowerLossRepTable(ui = ui.table)
            Text(
                text = ui.savedRepsHeader,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ui.savedRepReadback?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = ui.disclosure,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            )
        }
    }
}

/**
 * Issue #1392 — summary per-attempt MCP table (ui-spec F06) behind a
 * `Power details` expandable. One compact row per working attempt (`coreLine`
 * carries the text badges); a row expands to its detail pairs (reference at
 * decision, ROM A/B, con/ecc with quality). Missing metrics stay `—` with a
 * reason — never a fabricated zero.
 */
@Composable
private fun PowerLossRepTable(ui: PowerLossRepTableUi) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = PowerLossUiCopy.DETAILS_EXPAND_LABEL,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (expanded) {
                    "Hide ${PowerLossUiCopy.DETAILS_EXPAND_LABEL}"
                } else {
                    "Show ${PowerLossUiCopy.DETAILS_EXPAND_LABEL}"
                },
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        if (expanded) {
            Text(
                text = ui.caption,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ui.rows.forEach { row ->
                PowerLossAttemptRow(row = row)
            }
        }
    }
}

/** One expandable attempt row: compact `coreLine`, tap to reveal detail pairs. */
@Composable
private fun PowerLossAttemptRow(row: PowerLossAttemptRowUi) {
    var open by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = row.coreLine,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { open = !open }
                .padding(vertical = 2.dp),
        )
        if (open) {
            row.details.forEach { (label, value) ->
                Text(
                    text = "$label: $value",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp, bottom = 2.dp),
                )
            }
        }
    }
}
