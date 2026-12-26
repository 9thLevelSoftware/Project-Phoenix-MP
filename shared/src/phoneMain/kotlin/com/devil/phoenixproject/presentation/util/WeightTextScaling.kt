package com.devil.phoenixproject.presentation.util

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.devil.phoenixproject.domain.model.WeightTextScale

/**
 * Issue #1367 SD1 — rendered-cap weight text scaling.
 *
 * Contract (signoff correction 1):
 *  - app factor `A` = [WeightTextScale.preferenceFactor] (1 / 1.5 / 2)
 *  - OS font scale `O` = the platform font scale (`LocalDensity.current.fontScale`)
 *  - effective rendered scale `E = min(A * O, WEIGHT_TEXT_MAX_EFFECTIVE_SCALE)`
 *  - style multiplier `M = E / O`
 *
 * [scaledForWeightValue] multiplies the style's fontSize AND any explicit sp lineHeight
 * by `M` (SD3: line height scales too). Compose then applies the OS scale exactly once,
 * so the RENDERED size is `base * E` — physically capped at
 * [WEIGHT_TEXT_MAX_EFFECTIVE_SCALE] x base. Every layout-pressure decision must use `E`
 * (via [effectiveWeightTextScale]), never `M` and never `A` alone.
 *
 * SD2: Standard (A=1) keeps `M = 1` through `O <= 2` (base typography preserved). Above
 * the cap (`O > 2`) Standard weight values are intentionally bounded at 2x base — they
 * render smaller than unscaled base x O. Non-weight text still honors OS sizing.
 *
 * SD1 input guards: nonpositive / NaN / infinite factors or OS scales are treated as 1.0,
 * and `E` is clamped into `(0, 2]`.
 */
const val WEIGHT_TEXT_MAX_EFFECTIVE_SCALE: Float = 2.0f

private fun sanitizedScale(value: Float): Float =
    if (value.isFinite() && value > 0f) value else 1f

/**
 * Effective (rendered) scale `E = min(A * O, cap)`, with invalid inputs treated as 1.0.
 * Use for layout pressure: header stacking, value-row separation, viewport decisions.
 */
fun effectiveWeightTextScale(appFactor: Float, osFontScale: Float): Float {
    val a = sanitizedScale(appFactor)
    val o = sanitizedScale(osFontScale)
    return (a * o).coerceAtMost(WEIGHT_TEXT_MAX_EFFECTIVE_SCALE)
}

/** Enum-typed convenience overload of [effectiveWeightTextScale]. */
fun effectiveWeightTextScale(scale: WeightTextScale, osFontScale: Float): Float =
    effectiveWeightTextScale(scale.preferenceFactor, osFontScale)

/**
 * Style multiplier `M = E / O`. This is what multiplies the Compose style so the OS
 * font scale is applied exactly once at render time (SD1). Never apply `A` directly.
 */
fun weightTextMultiplier(appFactor: Float, osFontScale: Float): Float {
    val o = sanitizedScale(osFontScale)
    return effectiveWeightTextScale(appFactor, osFontScale) / o
}

private fun TextUnit.scaleBy(multiplier: Float): TextUnit =
    if (isSp) (value * multiplier).sp else this

/**
 * Pure SD1 style helper: scales fontSize and explicit sp lineHeight by `M = E / O`,
 * preserving every other style attribute. Relative/unspecified line heights are left
 * untouched. The result stays in sp so Compose applies the OS scale exactly once.
 */
fun TextStyle.scaledForWeightValue(scale: WeightTextScale, osFontScale: Float): TextStyle {
    val multiplier = weightTextMultiplier(scale.preferenceFactor, osFontScale)
    return copy(
        fontSize = fontSize.scaleBy(multiplier),
        lineHeight = lineHeight.scaleBy(multiplier),
    )
}

/**
 * Thin composable wrapper: resolves the OS font scale from the ambient density.
 */
@Composable
fun TextStyle.scaledForWeightValue(scale: WeightTextScale): TextStyle =
    scaledForWeightValue(scale, LocalDensity.current.fontScale)

/**
 * Composable `E` for layout decisions at the call boundary (SD1: `E`, not `M`).
 */
@Composable
fun currentEffectiveWeightTextScale(scale: WeightTextScale): Float =
    effectiveWeightTextScale(scale, LocalDensity.current.fontScale)

/**
 * Issue #1367 SD7: the WeightStepper numeric value moves to its own row when the
 * effective rendered scale demands it (`E > 1.5`); the +/- controls stay on one row.
 * Pure for unit testing.
 */
fun shouldSeparateWeightStepperValueRow(effectiveScale: Float): Boolean =
    sanitizedScale(effectiveScale) > 1.5f

/**
 * Scales the Android weight wheel container height (dp) modestly as [effectiveScale]
 * grows, capped against [WEIGHT_TEXT_MAX_EFFECTIVE_SCALE].
 */
fun scaledWeightWheelHeightDp(baseHeightDp: Float, effectiveScale: Float): Float {
    val e = sanitizedScale(effectiveScale).coerceIn(1f, WEIGHT_TEXT_MAX_EFFECTIVE_SCALE)
    return baseHeightDp * (1f + (e - 1f) * 0.6f)
}

/**
 * Scales the iOS weight wheel row height (dp) proportionally to [effectiveScale] (clamped
 * to `[1f, WEIGHT_TEXT_MAX_EFFECTIVE_SCALE]`) so container height (`itemHeight * 3`) and
 * selection dividers expand with the enlarged weight text.
 */
fun scaledWeightWheelItemHeightDp(baseItemHeightDp: Float, effectiveScale: Float): Float {
    val e = sanitizedScale(effectiveScale).coerceIn(1f, WEIGHT_TEXT_MAX_EFFECTIVE_SCALE)
    return baseItemHeightDp * e
}

/**
 * Stacks the Reps/Duration and Weight pickers vertically in `ExerciseEditBottomSheet.SetRow`
 * whenever a larger weight text scale is chosen or compact width combines with OS >= 1.15x.
 */
fun shouldStackExerciseSetPickers(
    weightTextScale: WeightTextScale,
    osFontScale: Float,
    isCompactWidth: Boolean,
): Boolean {
    val effectiveScale = effectiveWeightTextScale(weightTextScale, osFontScale)
    return weightTextScale != WeightTextScale.STANDARD || (isCompactWidth && effectiveScale >= 1.15f)
}

/**
 * Scales `CompactNumberPicker` +/- button bounds modestly as [effectiveScale] grows,
 * keeping touch targets larger without crowding the wheel on compact phone widths.
 */
fun scaledSelectorButtonSizeDp(baseButtonSizeDp: Float, effectiveScale: Float): Float {
    val e = sanitizedScale(effectiveScale).coerceIn(1f, WEIGHT_TEXT_MAX_EFFECTIVE_SCALE)
    return baseButtonSizeDp * (1f + (e - 1f) * 0.25f)
}

/**
 * Scales `CompactNumberPicker` +/- icon glyph size proportionally as [effectiveScale] grows,
 * capped against [WEIGHT_TEXT_MAX_EFFECTIVE_SCALE].
 */
fun scaledSelectorIconSizeDp(baseIconSizeDp: Float = 24f, effectiveScale: Float): Float {
    val e = sanitizedScale(effectiveScale).coerceIn(1f, WEIGHT_TEXT_MAX_EFFECTIVE_SCALE)
    return baseIconSizeDp * (1f + (e - 1f) * 0.5f)
}

/**
 * Issue #1529 rev 2, correction B: the closing gap for detached actions. Two gaps share the spare
 * width, so each is rounded DOWN to a whole pixel and capped at [maxGapPx]. When the bare targets
 * do not fit ([sparePx] < 0) the row wraps, and the normal [maxGapPx] spacing is kept.
 */
fun exerciseClosingGapPx(sparePx: Int, maxGapPx: Int): Int =
    if (sparePx >= 0) minOf(sparePx / 2, maxGapPx) else maxGapPx

/**
 * Issue #1529 rev 2, correction C: the only element allowed to shrink in a set selector is a
 * heading, and only when its longest word is wider than the content. It shrinks just enough to
 * fit and never below [unscaledSp] (app and system scaling removed). Values, units and touch
 * targets never shrink, and a fitting heading keeps its scaled size.
 */
fun exerciseHeadingFontSizeSp(
    scaledSp: Float,
    unscaledSp: Float,
    longestWordPx: Float,
    contentPx: Float,
): Float {
    if (!scaledSp.isFinite() || scaledSp <= 0f) return scaledSp
    if (!longestWordPx.isFinite() || longestWordPx <= 0f || longestWordPx <= contentPx) return scaledSp
    val floor = minOf(unscaledSp, scaledSp).coerceAtLeast(0f)
    val fitted = scaledSp * (contentPx / longestWordPx)
    return fitted.coerceIn(floor, scaledSp)
}

/** Passes after which the heading fit stops; letter spacing is fixed in sp, so one proportional step can undershoot. */
private const val EXERCISE_HEADING_FIT_PASSES = 4

/**
 * Issue #1529 rev 2, correction C (merge-gate fix): finds the largest heading size whose longest word
 * fits [contentPx]. [longestWordPxAt] must measure with the exact style that is drawn, so each pass
 * re-measures at the size it just chose. Width is not exactly proportional to sp (fixed letter
 * spacing), so a single proportional step can still break a word.
 */
internal fun fitExerciseHeadingSp(
    scaledSp: Float,
    floorSp: Float,
    contentPx: Float,
    longestWordPxAt: (Float) -> Float,
): Float {
    var sp = scaledSp
    repeat(EXERCISE_HEADING_FIT_PASSES) {
        val next = exerciseHeadingFontSizeSp(sp, floorSp, longestWordPxAt(sp), contentPx)
        if (next == sp) return sp
        sp = next
    }
    return sp
}

/**
 * Heading for an exercise set selector (label above a picker). Centres when it wraps, breaks only
 * between words, and only this heading shrinks (see [fitExerciseHeadingSp]).
 *
 * The drawn style is the same weight the text is drawn with, so the measured width matches the
 * rendered width. The shrink floor is the unscaled size with app and system scaling removed:
 * Compose multiplies sp by the system font scale when drawing, so the floor in sp is `unscaled / fontScale`.
 */
@Composable
fun ExerciseHeadingText(
    text: String,
    style: TextStyle,
    unscaledFontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    color: Color = Color.Unspecified,
) {
    val measurer = rememberTextMeasurer()
    val systemFontScale = LocalDensity.current.fontScale
    val drawStyle = style.copy(fontWeight = fontWeight ?: style.fontWeight)
    BoxWithConstraints(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val contentPx = constraints.maxWidth.toFloat()
        val fontSize = if (drawStyle.fontSize.isSp && unscaledFontSize.isSp) {
            val scale = if (systemFontScale.isFinite() && systemFontScale > 0f) systemFontScale else 1f
            val floorSp = unscaledFontSize.value / scale
            fitExerciseHeadingSp(
                scaledSp = drawStyle.fontSize.value,
                floorSp = floorSp,
                contentPx = contentPx,
            ) { sp ->
                val candidate = drawStyle.copy(fontSize = sp.sp)
                text.split(' ', '\n').filter { it.isNotEmpty() }
                    .maxOfOrNull { word ->
                        measurer.measure(text = word, style = candidate, maxLines = 1, softWrap = false).size.width.toFloat()
                    } ?: 0f
            }.sp
        } else {
            drawStyle.fontSize
        }
        Text(
            text = text,
            style = drawStyle.copy(fontSize = fontSize),
            color = color,
            textAlign = TextAlign.Center,
        )
    }
}

/** Pixel measurements from the actual platform picker, including its native content insets. */
internal data class ExercisePickerFieldMetrics(
    val fullLabelWidth: Int,
    val numericWidth: Int,
    val unitWidth: Int,
    val nativeWheelMinWidth: Int,
    val nativeWheelMinHeight: Int,
    val actionWidths: List<Int>,
    val actionGap: Int,
) {
    val splitFloor: Int get() = maxOf(numericWidth, unitWidth, nativeWheelMinWidth, actionWidths.maxOrNull() ?: 0)
    val inlineWidth: Int get() = maxOf(fullLabelWidth, nativeWheelMinWidth) +
        actionWidths.sum() // the inline row is gapless; each target already contains its own padding
}

internal data class ExercisePickerFieldFit(
    val detachActions: Boolean,
    val splitUnit: Boolean,
    val actionRows: List<Int>,
    val fitsFloor: Boolean,
)

/** Allocations are actual independently rounded pixel widths, not an averaged estimate. */
internal fun exercisePickersNeedStack(
    forced: Boolean,
    firstWidth: Int,
    secondWidth: Int,
    first: ExercisePickerFieldMetrics,
    second: ExercisePickerFieldMetrics,
): Boolean = forced || firstWidth < first.inlineWidth || secondWidth < second.inlineWidth

internal fun exercisePickerNeedsFullWidth(innerWidth: Int, metrics: ExercisePickerFieldMetrics): Boolean =
    innerWidth < metrics.splitFloor

/** Pure policy; the caller must supply platform-measured values and retain picker state. */
internal fun exercisePickerFieldFit(width: Int, metrics: ExercisePickerFieldMetrics): ExercisePickerFieldFit {
    val rows = mutableListOf<Int>()
    var rowWidth = 0
    var count = 0
    for (actionWidth in metrics.actionWidths) {
        // Gaps close up before a target wraps; targets themselves never shrink.
        val nextWidth = rowWidth + actionWidth
        if (count > 0 && nextWidth > width) {
            rows.add(count)
            count = 1
            rowWidth = actionWidth
        } else {
            count++
            rowWidth = nextWidth
        }
    }
    if (count > 0) rows.add(count)
    val detach = width < metrics.inlineWidth
    return ExercisePickerFieldFit(
        detachActions = detach,
        splitUnit = detach && width < maxOf(metrics.fullLabelWidth, metrics.nativeWheelMinWidth),
        actionRows = rows,
        fitsFloor = width >= metrics.splitFloor,
    )
}
