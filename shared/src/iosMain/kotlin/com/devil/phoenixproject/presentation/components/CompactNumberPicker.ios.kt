package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import co.touchlab.kermit.Logger
import com.devil.phoenixproject.presentation.util.ContentAwareFit
import com.devil.phoenixproject.presentation.util.ExerciseHeadingText
import com.devil.phoenixproject.presentation.util.exerciseClosingGapPx
import com.devil.phoenixproject.presentation.util.ExercisePickerFieldMetrics
import com.devil.phoenixproject.presentation.util.LocalWeightTextScale
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.WindowHeightSizeClass
import com.devil.phoenixproject.presentation.util.WindowWidthSizeClass
import com.devil.phoenixproject.presentation.util.effectiveWeightTextScale
import com.devil.phoenixproject.presentation.util.scaledForWeightValue
import com.devil.phoenixproject.presentation.util.scaledSelectorButtonSizeDp
import com.devil.phoenixproject.presentation.util.scaledSelectorIconSizeDp
import com.devil.phoenixproject.presentation.util.scaledWeightWheelItemHeightDp
import com.devil.phoenixproject.util.parseLocalizedDecimal
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private data class PickerSizing(
    val itemHeight: Dp,
    val containerHeight: Dp,
    val selectedTextStyle: TextStyle,
    val unselectedTextStyle: TextStyle,
    val buttonSize: Dp,
    val iconSize: Dp,
    val labelTextStyle: TextStyle,
    val compactOverlayTextStyle: TextStyle,
)

@Composable
private fun rememberPickerSizing(
    compactWheel: Boolean = false,
    applySelectorScale: Boolean = false,
): PickerSizing {
    val windowSizeClass = LocalWindowSizeClass.current
    val fontScale = LocalDensity.current.fontScale
    val weightTextScale = LocalWeightTextScale.current
    val typography = MaterialTheme.typography
    val isCompactWidth = windowSizeClass.widthSizeClass == WindowWidthSizeClass.Compact
    val preScaleEffective = if (applySelectorScale) {
        effectiveWeightTextScale(weightTextScale, fontScale)
    } else {
        fontScale.coerceAtLeast(1f)
    }
    val compactHeightMode =
        compactWheel ||
            (isCompactWidth && windowSizeClass.heightSizeClass == WindowHeightSizeClass.Compact && preScaleEffective <= 1.05f)

    val baseItemHeight: Dp
    val baseSelectedTextStyle: TextStyle
    val baseButtonSize: Dp
    val baseCompactOverlayTextStyle: TextStyle

    when {
        compactHeightMode -> {
            // Compact width + compact height (e.g. iPhone landscape)
            baseItemHeight = 30.dp
            baseSelectedTextStyle = typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 22.sp)
            baseButtonSize = 48.dp
            baseCompactOverlayTextStyle = baseSelectedTextStyle
        }

        isCompactWidth -> {
            // Compact width + normal height (e.g. iPhone portrait)
            baseItemHeight = 36.dp
            baseSelectedTextStyle = typography.titleLarge
            baseButtonSize = 48.dp
            baseCompactOverlayTextStyle = typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 22.sp)
        }

        else -> {
            // Medium+ width (iPad, large phones landscape)
            baseItemHeight = 40.dp
            baseSelectedTextStyle = if (fontScale > 1.15f) typography.titleLarge else typography.headlineMedium
            baseButtonSize = 48.dp
            baseCompactOverlayTextStyle = typography.titleMedium
        }
    }

    val baseUnselectedStyle = if (compactHeightMode) typography.bodyMedium else typography.bodyLarge
    val baseLabelStyle = typography.labelMedium

    val itemHeight: Dp
    val selectedTextStyle: TextStyle
    val unselectedTextStyle: TextStyle
    val buttonSize: Dp
    val iconSize: Dp
    val labelTextStyle: TextStyle
    val compactOverlayTextStyle: TextStyle
    if (applySelectorScale) {
        val effectiveScale = effectiveWeightTextScale(weightTextScale, fontScale)
        itemHeight = scaledWeightWheelItemHeightDp(baseItemHeight.value, effectiveScale).dp
        selectedTextStyle = baseSelectedTextStyle.scaledForWeightValue(weightTextScale, fontScale)
        unselectedTextStyle = baseUnselectedStyle.scaledForWeightValue(weightTextScale, fontScale)
        buttonSize = scaledSelectorButtonSizeDp(baseButtonSize.value, effectiveScale).dp
        iconSize = scaledSelectorIconSizeDp(24f, effectiveScale).dp
        labelTextStyle = baseLabelStyle.scaledForWeightValue(weightTextScale, fontScale)
        compactOverlayTextStyle = baseCompactOverlayTextStyle.scaledForWeightValue(weightTextScale, fontScale)
    } else {
        itemHeight = scaledWeightWheelItemHeightDp(baseItemHeight.value, fontScale.coerceAtLeast(1f)).dp
        selectedTextStyle = baseSelectedTextStyle
        unselectedTextStyle = baseUnselectedStyle
        buttonSize = baseButtonSize
        iconSize = 24.dp
        labelTextStyle = baseLabelStyle
        compactOverlayTextStyle = baseCompactOverlayTextStyle
    }

    return PickerSizing(
        itemHeight = itemHeight,
        containerHeight = itemHeight * 3,
        selectedTextStyle = selectedTextStyle,
        unselectedTextStyle = unselectedTextStyle,
        buttonSize = buttonSize,
        iconSize = iconSize,
        labelTextStyle = labelTextStyle,
        compactOverlayTextStyle = compactOverlayTextStyle,
    )
}

/**
 * Key for one measured picker grid. Equal keys produce equal measurements, so every set row and its
 * picker share one measurement per range, step, suffix, text style, density and locale.
 */
private data class ExercisePickerMetricsKey(
    val rangeStart: Float,
    val rangeEnd: Float,
    val step: Float,
    val suffix: String,
    val densityValue: Float,
    val fontScale: Float,
    val sizing: PickerSizing,
    val selectedStyle: TextStyle,
    val unselectedStyle: TextStyle,
    val localeTag: String,
)

private const val EXERCISE_PICKER_METRICS_CACHE_LIMIT = 64

/** Bounded; composition runs on the main thread. A full cache is cleared rather than evicted entry by entry. */
private val exercisePickerMetricsCache = HashMap<ExercisePickerMetricsKey, ExercisePickerFieldMetrics?>()

/** Measures every value of one picker grid. Callers go through [rememberExercisePickerMetrics]'s cache. */
private fun computeExercisePickerMetrics(
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    suffix: String,
    sizing: PickerSizing,
    density: Density,
    measurer: TextMeasurer,
    selectedStyle: TextStyle,
    unselectedStyle: TextStyle,
): ExercisePickerFieldMetrics? {
    // Avoid an unbounded allocation in the shared grid builder on invalid or pathological input.
    val count = (range.endInclusive.toDouble() - range.start.toDouble()) / step.toDouble()
    if (!range.start.isFinite() || !range.endInclusive.isFinite() || !step.isFinite() ||
        step <= 0f || range.start > range.endInclusive || !(range.endInclusive - range.start).isFinite() ||
        !count.isFinite() || count > 100_000 ||
        suffix.contains('\n') || suffix.contains('\r')
    ) return null

    val values = compactNumberPickerValues(range, step)
    if (values.isEmpty()) return null
    val itemHeightPx = with(density) { sizing.itemHeight.roundToPx() }
    var fullWidth = 0
    var numericWidth = 0
    var maxTextHeight = 0
    fun measure(text: String, style: TextStyle): Int {
        val result = measurer.measure(text = text, style = style, maxLines = 1, softWrap = false)
        maxTextHeight = maxOf(maxTextHeight, result.size.height)
        return result.size.width
    }
    for (value in values) {
        val numeric = formatCompactNumberPickerValue(value, step)
        val full = if (suffix.isNotEmpty()) "$numeric $suffix" else numeric
        numericWidth = maxOf(numericWidth, measure(numeric, selectedStyle), measure(numeric, unselectedStyle))
        fullWidth = maxOf(fullWidth, measure(full, selectedStyle))
    }
    val unitWidth = if (suffix.isNotEmpty()) measure(suffix, selectedStyle) else 0
    val rowHeightPx = maxOf(itemHeightPx, maxTextHeight)

    val actionSize = with(density) { sizing.buttonSize.roundToPx() }
    val editSize = with(density) { 48.dp.roundToPx() }
    return ExercisePickerFieldMetrics(
        fullLabelWidth = maxOf(fullWidth, numericWidth),
        numericWidth = numericWidth,
        unitWidth = unitWidth,
        // Done and Cancel wrap below the editor; neither consumes wheel width.
        nativeWheelMinWidth = numericWidth,
        nativeWheelMinHeight = rowHeightPx * 3,
        actionWidths = listOf(actionSize, editSize, actionSize),
        // Detached FlowRow uses this gap; conservative for the gapless inline Row.
        actionGap = with(density) { 8.dp.roundToPx() },
    )
}

/**
 * Measures the Compose wheel used by exercise selectors (not a UIPickerView).
 * A null result means the grid cannot be certified. Tall text expands the
 * adaptive wheel's row rather than sending a valid grid to the legacy picker.
 */
@Composable
internal actual fun rememberExercisePickerMetrics(
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    suffix: String,
): ExercisePickerFieldMetrics? {
    val sizing = rememberPickerSizing(compactWheel = false, applySelectorScale = true)
    val density = LocalDensity.current
    val inheritedStyle = LocalTextStyle.current
    val measurer = rememberTextMeasurer()
    val locale = Locale.current
    val selectedStyle = inheritedStyle.merge(sizing.selectedTextStyle.copy(fontWeight = FontWeight.Bold))
    val unselectedStyle = inheritedStyle.merge(sizing.unselectedTextStyle.copy(fontWeight = FontWeight.Normal))

    val key = ExercisePickerMetricsKey(
        rangeStart = range.start,
        rangeEnd = range.endInclusive,
        step = step,
        suffix = suffix,
        densityValue = density.density,
        fontScale = density.fontScale,
        sizing = sizing,
        selectedStyle = selectedStyle,
        unselectedStyle = unselectedStyle,
        localeTag = locale.toLanguageTag(),
    )
    return remember(key, measurer) {
        if (exercisePickerMetricsCache.containsKey(key)) {
            return@remember exercisePickerMetricsCache.getValue(key)
        }
        computeExercisePickerMetrics(range, step, suffix, sizing, density, measurer, selectedStyle, unselectedStyle)
            .also { metrics ->
                if (exercisePickerMetricsCache.size >= EXERCISE_PICKER_METRICS_CACHE_LIMIT) {
                    exercisePickerMetricsCache.clear()
                }
                exercisePickerMetricsCache[key] = metrics
            }
    }
}

/**
 * iOS implementation using Compose-based scrollable picker.
 * Provides a wheel-like experience using LazyColumn with snap behavior.
 *
 * Note: This uses Compose rather than native UIPickerView due to the complexity
 * of iOS delegate/datasource patterns in Kotlin/Native. Can be enhanced later.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
actual fun CompactNumberPicker(
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier,
    label: String,
    suffix: String,
    step: Float,
    compactWheel: Boolean,
    applySelectorScale: Boolean,
    exerciseLayout: ExercisePickerLayout?,
) {
    val values = remember(range.start, range.endInclusive, step) {
        compactNumberPickerValues(range, step)
    }

    // Find current index - use minByOrNull to find CLOSEST value regardless of precision
    // This handles unit conversions (e.g., 20kg -> 44.0924 lbs) where exact matching fails
    val currentIndex = remember(value, values) {
        if (values.isEmpty()) {
            0
        } else {
            values.indices.minByOrNull { abs(values[it] - value) } ?: 0
        }
    }
    val safeCurrentIndex = if (values.isEmpty()) 0 else currentIndex.coerceIn(values.indices)

    // Format a value for display
    fun formatValue(floatVal: Float): String {
        val formatted = formatCompactNumberPickerValue(floatVal, step)
        return if (suffix.isNotEmpty()) "$formatted $suffix" else formatted
    }

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = safeCurrentIndex)
    val coroutineScope = rememberCoroutineScope()
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)
    val focusManager = LocalFocusManager.current
    val pickerSizing = rememberPickerSizing(compactWheel = compactWheel, applySelectorScale = applySelectorScale)
    val adaptiveMetrics = if (exerciseLayout != null) rememberExercisePickerMetrics(range, step, suffix) else null
    val density = LocalDensity.current
    val rowHeight = adaptiveMetrics?.let { with(density) { (it.nativeWheelMinHeight / 3).toDp() } } ?: pickerSizing.itemHeight

    // Inline editing state
    var isEditing by remember { mutableStateOf(false) }
    var inputText by remember { mutableStateOf("") }
    // Issue #571: True iff the most recent vertical drag started inside the wheel's centred
    // band (the actual pickable row). Drives `userScrollEnabled` on the LazyColumn below so
    // drags that start *outside* the centred band are NOT claimed by the wheel — they pass
    // through to the outer verticalScroll / sibling card (the slider) instead. See pointerInput
    // block on BoxWithConstraints for the gesture detector.
    var dragStartedInCenterBand by remember { mutableStateOf(true) }
    // Issue #166 Fix: Track focus state per edit session to prevent premature commitEdit
    // hasFocusedOnce is ONLY true after focus is gained in the CURRENT edit session
    var hasFocusedOnce by remember { mutableStateOf(false) }
    // Guard to prevent commitEdit during initial TextField composition
    var editSessionReady by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    // Issue #166: Track if user is actively interacting with the wheel
    // This prevents the external value sync from fighting with scroll position
    var isUserInteracting by remember { mutableStateOf(false) }
    // Track the last value we set via scroll to prevent feedback loops
    var lastScrollSetValue by remember { mutableStateOf(value) }

    // Issue #359 Fix: Track whether the current scroll was initiated by a real user drag.
    // Programmatic scrolls (commitEdit, +/- buttons, external value sync) must NOT write
    // the scroll position back to onValueChange — doing so created a feedback loop where
    // a stale `centeredVisibleIndex` (iOS layoutInfo lag) would counter-write the user's
    // value, producing the -1 lb drift and making the + button appear non-functional.
    var wasUserDragging by remember { mutableStateOf(false) }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                wasUserDragging = true
            }
        }
    }

    // Issue #224 Fix: Use rememberUpdatedState to ensure LaunchedEffects always see
    // the current value, not a stale captured value from composition time
    val currentValue by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)

    // Issue #359 Fix: Calculate target index from current value prop for re-sync on layout changes
    // This ensures we always know which index the value corresponds to, regardless of scroll position
    val targetIndexFromValue = remember(value, values) {
        if (values.isEmpty()) 0 else values.indices.minByOrNull { abs(values[it] - value) } ?: 0
    }

    // True center index derived from current viewport/layout rather than first visible item.
    val centeredVisibleIndex by remember(listState, values) {
        derivedStateOf {
            if (values.isEmpty()) {
                0
            } else {
                val layoutInfo = listState.layoutInfo
                val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
                val nearestCenteredItem = layoutInfo.visibleItemsInfo.minByOrNull { itemInfo ->
                    abs((itemInfo.offset + itemInfo.size / 2) - viewportCenter)
                }
                (nearestCenteredItem?.index ?: listState.firstVisibleItemIndex).coerceIn(values.indices)
            }
        }
    }

    // Issue #359 Fix: Re-sync scroll position when itemHeight changes (e.g., screen rotation)
    // Without this, changing itemHeight shifts which item appears "centered" in the viewport
    LaunchedEffect(rowHeight, exerciseLayout?.splitUnit, if (exerciseLayout != null) isEditing else false) {
        if (!isUserInteracting && !isEditing && values.isNotEmpty()) {
            if (centeredVisibleIndex != targetIndexFromValue) {
                listState.scrollToItem(targetIndexFromValue)
            }
        }
    }

    // Keep list position valid and in sync when value/range changes.
    LaunchedEffect(values.size, safeCurrentIndex, if (exerciseLayout != null) isEditing else false) {
        if (values.isNotEmpty() && (!isEditing || exerciseLayout == null)) {
            val clampedIndex = listState.firstVisibleItemIndex.coerceIn(values.indices)
            if (clampedIndex != listState.firstVisibleItemIndex) {
                listState.scrollToItem(clampedIndex)
            }
            if (clampedIndex != safeCurrentIndex) {
                listState.scrollToItem(safeCurrentIndex)
            }
        }
    }

    // Format value for editing (without suffix)
    fun formatValueForEdit(floatVal: Float): String = formatCompactNumberPickerValue(floatVal, step)

    fun formatOverlayValue(floatVal: Float, useCompactOverlay: Boolean): String = if (useCompactOverlay) formatValueForEdit(floatVal) else formatValue(floatVal)

    // Commit the edited value
    // Issue #4 Fix: Sanitize input and handle parse failure gracefully
    // releaseFocus = false is used by the focus-loss path so the newly focused field keeps focus.
    fun commitEdit(releaseFocus: Boolean = true) {
        if (!isEditing) return
        isEditing = false
        if (values.isEmpty()) {
            if (releaseFocus) focusManager.clearFocus()
            return
        }

        // Sanitize input: remove non-numeric chars except decimal point and minus
        // Issue #539 Fix: locales like it-IT use ',' as the decimal separator and
        // the iOS decimal-pad has no '.' for those users. Use the commonMain
        // helper so the parse is locale-tolerant (comma, NBSP, narrow NBSP,
        // apostrophe group separator) and matches the rest of the app.
        val parsed = parseLocalizedDecimal(inputText)

        if (parsed != null) {
            val clamped = parsed.coerceIn(range)
            val closestIndex = values.indices.minByOrNull { abs(values[it] - clamped) } ?: 0
            val newValue = values[closestIndex]
            lastScrollSetValue = newValue
            onValueChange(newValue)
            coroutineScope.launch {
                listState.animateScrollToItem(closestIndex)
            }
        } else if (exerciseLayout == null) {
            // Parse failed - keep current scroll position value instead of defaulting to max
            val currentScrollIndex = centeredVisibleIndex.coerceIn(values.indices)
            val currentValue = values[currentScrollIndex]
            lastScrollSetValue = currentValue
            onValueChange(currentValue)
            Logger.w { "CompactNumberPicker: Failed to parse '$inputText', keeping current value" }
        }
        if (releaseFocus) focusManager.clearFocus()
    }

    fun cancelEdit() {
        isEditing = false
        focusManager.clearFocus()
    }

    // Issue #166 Fix: Only sync list position when external value changes from OUTSIDE
    // (not from our own scroll updates) and user is not currently interacting
    // IMPORTANT: isEditing MUST be a key to prevent race condition where effect starts
    // with stale isEditing=false while user is tapping to edit
    // Issue #224 Fix: Use currentValue (rememberUpdatedState) to avoid stale captures
    LaunchedEffect(currentIndex, isUserInteracting, isEditing) {
        if (!isUserInteracting && !isEditing) {
            // Check if this is a genuine external value change (not from scroll)
            val externalValueChanged = abs(currentValue - lastScrollSetValue) > 0.001f
            if (externalValueChanged && centeredVisibleIndex != currentIndex) {
                lastScrollSetValue = currentValue
                listState.animateScrollToItem(currentIndex.coerceAtLeast(0))
            }
        }
    }

    // Focus the text field when editing starts
    LaunchedEffect(isEditing) {
        if (isEditing) {
            // Issue #166 Fix: Reset focus tracking at start of each edit session
            // MUST set these BEFORE any delays to prevent race with onFocusChanged
            hasFocusedOnce = false
            editSessionReady = false
            // Issue #359 Fix: Prefer the external value prop when not actively scrolling.
            // centeredVisibleIndex can lag on iOS after programmatic scrolls, which would
            // previously start the edit session showing a stale value (e.g. "39.0" when
            // the real value was 40.0), making the next commit drift the weight downward.
            val currentScrollIndex = if (values.isEmpty()) {
                0
            } else if (listState.isScrollInProgress || isUserInteracting) {
                centeredVisibleIndex.coerceIn(values.indices)
            } else {
                safeCurrentIndex
            }
            val currentScrollValue = values.getOrElse(currentScrollIndex) { value }
            inputText = formatValueForEdit(currentScrollValue)
            // Issue #166 Fix: iOS needs more time after clearFocus() before focus can be requested again.
            // Use retry loop with increasing delays to ensure keyboard appears reliably.
            for (attempt in 1..3) {
                kotlinx.coroutines.delay(if (attempt == 1) 150L else 100L)
                try {
                    focusRequester.requestFocus()
                    if (exerciseLayout != null && !hasFocusedOnce) continue
                    // Mark session as ready AFTER successful focus request
                    editSessionReady = true
                    break // Success, exit retry loop
                } catch (_: Exception) {
                    // Focus request failed, will retry if attempts remain
                }
            }
        } else {
            // Reset when exiting edit mode
            editSessionReady = false
        }
    }

    // Track scroll state changes and update value when scroll settles
    // Issue #224 Fix: Use currentValue and currentOnValueChange to avoid stale captures
    // Issue #359 Fix: Only write the scroll position back to onValueChange when the user
    // actually dragged the wheel (wasUserDragging). Programmatic scrolls (commitEdit,
    // +/- buttons, external sync) would otherwise fire this listener with a stale
    // centeredVisibleIndex on iOS, counter-writing the user's intended value and causing
    // the weight to drift downward each cycle.
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            isUserInteracting = true
        } else {
            if (wasUserDragging && values.isNotEmpty()) {
                // `values.indices` is an empty range when `values` is empty (invalid
                // step/range), and `coerceIn` throws on an empty range — guard above.
                val centerIndex = centeredVisibleIndex.coerceIn(values.indices)
                if (centerIndex in values.indices) {
                    val scrollValue = values[centerIndex]
                    if (abs(scrollValue - currentValue) > 0.001f) {
                        lastScrollSetValue = scrollValue
                        currentOnValueChange(scrollValue)
                    }
                }
                wasUserDragging = false
            }
            // Small delay before allowing external sync again
            kotlinx.coroutines.delay(50)
            isUserInteracting = false
        }
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (label.isNotEmpty()) {
            if (exerciseLayout != null) {
                // Correction C: only this heading may shrink (never below its unscaled size).
                ExerciseHeadingText(
                    text = label,
                    style = pickerSizing.labelTextStyle,
                    unscaledFontSize = MaterialTheme.typography.labelMedium.fontSize,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            } else {
                Text(
                    text = label,
                    style = pickerSizing.labelTextStyle,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        }

        // Blended index: use viewport-derived index during/just-after scroll so +/-
        // matches what the user currently sees; fall back to value-prop-derived index
        // when idle so buttons stay consistent with the external state.
        val actionIndex =
            if (listState.isScrollInProgress || isUserInteracting) {
                centeredVisibleIndex
            } else {
                safeCurrentIndex
            }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Decrease button
            if (exerciseLayout == null || (!exerciseLayout.detachActions && !isEditing)) IconButton(
                onClick = {
                    if (values.isNotEmpty()) {
                        val baseIndex = actionIndex.coerceIn(values.indices)
                        val newIndex = (baseIndex - 1).coerceIn(values.indices)
                        if (newIndex != baseIndex) {
                            val newValue = values[newIndex]
                            lastScrollSetValue = newValue
                            currentOnValueChange(newValue)
                            coroutineScope.launch {
                                listState.animateScrollToItem(newIndex)
                            }
                        }
                    }
                },
                enabled = values.isNotEmpty() && actionIndex > 0,
                modifier = Modifier.size(pickerSizing.buttonSize),
            ) {
                Icon(
                    imageVector = Icons.Default.Remove,
                    contentDescription = "Decrease ${exerciseLayout?.fieldName ?: label}",
                    modifier = Modifier.size(pickerSizing.iconSize),
                    tint = if (values.isNotEmpty() && actionIndex > 0) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    },
                )
            }

            val itemHeight = if (exerciseLayout?.splitUnit == true && suffix.isNotEmpty()) rowHeight * 2 else rowHeight
            val containerHeight = itemHeight * 3
            // Center padding pushes first item to middle of container
            val centerPadding = (containerHeight - itemHeight) / 2

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .height(containerHeight)
                    // Issue #571: cap the wheel's vertical drag hot zone to the centred
                    // selected row when not in edit mode. We do this by tracking where each
                    // vertical drag *started* (centred band vs. outside it) and gating the
                    // inner LazyColumn's `userScrollEnabled` on that flag. When the drag
                    // starts outside the centred band, the LazyColumn does not claim the
                    // gesture, so the outer verticalScroll and the sibling ProgressionSlider
                    // card can take over naturally — no "dead zone", no event consumption.
                    // In edit mode the wheel defers entirely to the BasicTextField so
                    // keyboard / caret interaction is not interrupted.
                    .pointerInput(isEditing, itemHeight) {
                        if (isEditing) return@pointerInput
                        val itemHeightPx: Float = itemHeight.toPx()
                        val centerY: Float = size.height.toFloat() / 2f
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val offset: Float = down.position.y - centerY
                            val absOffset: Float = if (offset < 0f) -offset else offset
                            val inCenterBand: Boolean = absOffset <= itemHeightPx / 2f
                            // Toggle the gate BEFORE the LazyColumn sees the gesture so the
                            // inner scroll connection can make its decision in the same
                            // pass. We do not consume any events — the outer verticalScroll
                            // is free to scroll when we say so.
                            dragStartedInCenterBand = inCenterBand
                            // Wait for the gesture to finish, then restore the default
                            // (centred band = scrollable) so a *next* drag that does land
                            // in the band still scrolls the wheel.
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.changes.all { !it.pressed }) break
                            }
                            dragStartedInCenterBand = true
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                val showCenteredOverlay = !isEditing && values.isNotEmpty()
                val textMeasurer = rememberTextMeasurer()
                val editButtonSize = 48.dp
                val editIconSize = 18.dp
                val previewIndexForWidth = if (values.isNotEmpty() && (listState.isScrollInProgress || isUserInteracting)) {
                    centeredVisibleIndex.coerceIn(values.indices)
                } else {
                    safeCurrentIndex
                }
                val fullPreviewText = if (values.isNotEmpty()) formatOverlayValue(values[previewIndexForWidth], useCompactOverlay = false) else ""
                val textAvailableDp = (maxWidth.value - 44f).coerceAtLeast(32f)
                val fullTextRequiredDp = if (exerciseLayout == null && fullPreviewText.isNotEmpty()) {
                    ContentAwareFit.requiredTextWidthDp(
                        text = fullPreviewText,
                        style = pickerSizing.selectedTextStyle.copy(fontWeight = FontWeight.Bold),
                        singleLine = true,
                        measurer = textMeasurer,
                        density = density,
                    ).value
                } else {
                    0f
                }
                // Switch to compact overlay whenever measured full text or scaled width would crowd the wheel
                val useCompactOverlay = exerciseLayout == null && (maxWidth < 110.dp || fullTextRequiredDp > textAvailableDp)
                val baseOverlayStyle =
                    (if (useCompactOverlay) pickerSizing.compactOverlayTextStyle else pickerSizing.selectedTextStyle)
                        .copy(fontWeight = FontWeight.Bold)
                val overlayPreviewText = if (values.isNotEmpty()) {
                    formatOverlayValue(values[previewIndexForWidth], useCompactOverlay)
                } else {
                    ""
                }
                val overlayFitScale = if (exerciseLayout != null) 1f else ContentAwareFit.singleLineFitFontScale(
                    text = overlayPreviewText,
                    style = baseOverlayStyle,
                    availableDp = textAvailableDp,
                    measurer = textMeasurer,
                    density = density,
                )
                val overlayTextStyle = if (exerciseLayout == null && overlayFitScale < 1f) {
                    baseOverlayStyle.copy(fontSize = baseOverlayStyle.fontSize * overlayFitScale)
                } else {
                    baseOverlayStyle
                }

                LazyColumn(
                    state = listState,
                    flingBehavior = flingBehavior,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    contentPadding = PaddingValues(vertical = centerPadding),
                    // Issue #571: when the current vertical drag started outside the wheel's
                    // centred band, disable the inner scroll so the outer verticalScroll
                    // (or the sibling ProgressionSlider card) can claim the gesture. The
                    // `pointerInput` above toggles `dragStartedInCenterBand` synchronously
                    // with `awaitFirstDown`, so this flag is correct for the very first
                    // event the LazyColumn sees in each gesture.
                    userScrollEnabled = dragStartedInCenterBand && !(isEditing && exerciseLayout != null),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(values) { index, floatVal ->
                        val isSelected = index == centeredVisibleIndex

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(itemHeight)
                                .then(if (exerciseLayout != null) Modifier.clearAndSetSemantics {} else Modifier)
                                // Issue #265 Fix: Selected item invisible when not editing —
                                // overlay Text renders the value. Show item only when editing (TextField).
                                .alpha(
                                    if (isSelected) {
                                        if (isEditing && exerciseLayout == null) 1f else 0f
                                    } else {
                                        0.5f
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isSelected && isEditing && exerciseLayout == null) {
                                // Issue #166 Fix: Row with TextField and visible Done button
                                // iOS keyboard may not show Done button for numeric input
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    BasicTextField(
                                        value = inputText,
                                        onValueChange = { inputText = it },
                                        textStyle = pickerSizing.selectedTextStyle.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            textAlign = TextAlign.Center,
                                        ),
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = if (step >= 1.0f) KeyboardType.Number else KeyboardType.Decimal,
                                            imeAction = ImeAction.Done,
                                        ),
                                        keyboardActions = KeyboardActions(
                                            onDone = { commitEdit() },
                                        ),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        modifier = Modifier
                                            .weight(1f)
                                            .focusRequester(focusRequester)
                                            .onFocusChanged { focusState ->
                                                if (focusState.isFocused) {
                                                    hasFocusedOnce = true
                                                } else if (editSessionReady && hasFocusedOnce && isEditing) {
                                                    // Issue #166 Fix: Only commit if:
                                                    // 1. editSessionReady = focus was successfully requested (not during initial composition)
                                                    // 2. hasFocusedOnce = we actually had focus in this session
                                                    // 3. isEditing = we're still in edit mode
                                                    commitEdit()
                                                }
                                            },
                                    )
                                    // Visible Done button for iOS (48dp touch target)
                                    IconButton(
                                        onClick = { commitEdit() },
                                        modifier = Modifier.size(48.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "Done",
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            } else if (!(showCenteredOverlay && isSelected)) {
                                // Regular Text display (no suffix — overlay shows suffix for selected)
                                Text(
                                    text = formatValueForEdit(floatVal),
                                    // Line up with the selected value, which reserves the inline Edit target.
                                    modifier = if (exerciseLayout != null && !exerciseLayout.detachActions) Modifier.padding(end = 48.dp) else Modifier,
                                    style = if (isSelected) {
                                        pickerSizing.selectedTextStyle
                                    } else {
                                        pickerSizing.unselectedTextStyle
                                    },
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = if (exerciseLayout == null) TextOverflow.Ellipsis else TextOverflow.Clip,
                                )
                            }
                        }
                    }
                }

                // The exercise editor must not live inside a lazy item: changing row height
                // can change the centered item or dispose it while the field has focus.
                if (isEditing && exerciseLayout != null) {
                    BasicTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        textStyle = pickerSizing.selectedTextStyle.copy(
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        ),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (step >= 1.0f) KeyboardType.Number else KeyboardType.Decimal,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { commitEdit() }),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = exerciseLayout.fieldName }
                            .focusRequester(focusRequester)
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    hasFocusedOnce = true
                                } else if (editSessionReady && hasFocusedOnce && isEditing) {
                                    // Focus moved away (another field, or Edit on a sibling): commit the
                                    // typed value exactly once, as the legacy editor does. Do not clear
                                    // focus here, or the newly focused field would lose it.
                                    commitEdit(releaseFocus = false)
                                }
                            },
                    )
                }

                if (showCenteredOverlay) {
                    // Issue #359 Fix: When idle, trust the external value prop over the
                    // scroll-derived center index. centeredVisibleIndex can lag behind
                    // layout on iOS, which previously made the overlay visibly disagree
                    // with the parent state after programmatic scrolls.
                    val previewIndex = if (listState.isScrollInProgress || isUserInteracting) {
                        centeredVisibleIndex.coerceIn(values.indices)
                    } else {
                        safeCurrentIndex
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (exerciseLayout != null) {
                            val fullValue = formatValue(values[previewIndex])
                            val splitUnit = exerciseLayout.splitUnit && suffix.isNotEmpty()
                            val valueDescription = listOf(exerciseLayout.fieldName, fullValue)
                                .filter { it.isNotBlank() }
                                .joinToString(", ")
                            Column(
                                modifier = Modifier
                                    .then(if (exerciseLayout.detachActions) Modifier else Modifier.padding(end = 48.dp))
                                    .semantics(mergeDescendants = true) { contentDescription = valueDescription },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = if (splitUnit) formatCompactNumberPickerValue(values[previewIndex], step) else fullValue,
                                    modifier = Modifier.clearAndSetSemantics {},
                                    style = overlayTextStyle,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                if (splitUnit) Text(
                                    text = suffix,
                                    modifier = Modifier.clearAndSetSemantics {},
                                    style = overlayTextStyle,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        } else Text(
                            text = formatOverlayValue(values[previewIndex], useCompactOverlay),
                            modifier = Modifier.padding(end = 40.dp, start = 4.dp),
                            style = overlayTextStyle,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (exerciseLayout?.detachActions != true) IconButton(
                            onClick = { isEditing = true },
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .size(editButtonSize),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit ${exerciseLayout?.fieldName ?: label}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(editIconSize),
                            )
                        }
                    }
                }

                // Selection indicator lines - positioned to frame center item
                HorizontalDivider(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(y = -(itemHeight / 2)),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                )
                HorizontalDivider(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(y = itemHeight / 2),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                )
            }

            // Increase button
            if (exerciseLayout == null || (!exerciseLayout.detachActions && !isEditing)) IconButton(
                onClick = {
                    if (values.isNotEmpty()) {
                        val baseIndex = actionIndex.coerceIn(values.indices)
                        val newIndex = (baseIndex + 1).coerceIn(values.indices)
                        if (newIndex != baseIndex) {
                            val newValue = values[newIndex]
                            lastScrollSetValue = newValue
                            currentOnValueChange(newValue)
                            coroutineScope.launch {
                                listState.animateScrollToItem(newIndex)
                            }
                        }
                    }
                },
                enabled = values.isNotEmpty() && actionIndex < values.lastIndex,
                modifier = Modifier.size(pickerSizing.buttonSize),
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Increase ${exerciseLayout?.fieldName ?: label}",
                    modifier = Modifier.size(pickerSizing.iconSize),
                    tint = if (values.isNotEmpty() && actionIndex < values.lastIndex) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    },
                )
            }
        }
        if (exerciseLayout != null && isEditing) {
            // The editor stays in one composition slot across all widths. Focus
            // changes (including reflow) are not a decision to write the draft.
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = { cancelEdit() }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Cancel ${exerciseLayout.fieldName}")
                }
                IconButton(onClick = { commitEdit() }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Check, contentDescription = "Done ${exerciseLayout.fieldName}")
                }
            }
        } else if (exerciseLayout?.detachActions == true) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Correction B: the two closing gaps share the spare width. Round each gap DOWN to a
            // whole pixel so two gaps can never exceed the row and wrap the trailing target.
            // Gaps close to 0 before a target wraps; the targets themselves are never shrunk.
            val targets = pickerSizing.buttonSize * 2 + 48.dp
            val actionGap = with(density) {
                exerciseClosingGapPx(maxWidth.roundToPx() - targets.roundToPx(), 8.dp.roundToPx()).toDp()
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(actionGap, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        if (values.isNotEmpty()) {
                            val base = actionIndex.coerceIn(values.indices)
                            val next = (base - 1).coerceIn(values.indices)
                            if (next != base) {
                                lastScrollSetValue = values[next]
                                currentOnValueChange(values[next])
                                coroutineScope.launch { listState.animateScrollToItem(next) }
                            }
                        }
                    },
                    enabled = values.isNotEmpty() && actionIndex > 0,
                    modifier = Modifier.size(pickerSizing.buttonSize),
                ) {
                    Icon(Icons.Default.Remove, contentDescription = "Decrease ${exerciseLayout.fieldName}", modifier = Modifier.size(pickerSizing.iconSize), tint = if (values.isNotEmpty() && actionIndex > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
                }
                IconButton(
                    onClick = { isEditing = true },
                    enabled = values.isNotEmpty() && !isEditing,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit ${exerciseLayout.fieldName}", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(
                    onClick = {
                        if (values.isNotEmpty()) {
                            val base = actionIndex.coerceIn(values.indices)
                            val next = (base + 1).coerceIn(values.indices)
                            if (next != base) {
                                lastScrollSetValue = values[next]
                                currentOnValueChange(values[next])
                                coroutineScope.launch { listState.animateScrollToItem(next) }
                            }
                        }
                    },
                    enabled = values.isNotEmpty() && actionIndex < values.lastIndex,
                    modifier = Modifier.size(pickerSizing.buttonSize),
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Increase ${exerciseLayout.fieldName}", modifier = Modifier.size(pickerSizing.iconSize), tint = if (values.isNotEmpty() && actionIndex < values.lastIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
                }
            }
            }
        }
    }
}

/**
 * Int overload for backward compatibility
 */
@Composable
actual fun CompactNumberPicker(
    value: Int,
    onValueChange: (Int) -> Unit,
    range: IntRange,
    modifier: Modifier,
    label: String,
    suffix: String,
    applySelectorScale: Boolean,
    exerciseLayout: ExercisePickerLayout?,
) {
    CompactNumberPicker(
        value = value.toFloat(),
        onValueChange = { onValueChange(it.roundToInt()) },
        range = range.first.toFloat()..range.last.toFloat(),
        modifier = modifier,
        label = label,
        suffix = suffix,
        step = 1.0f,
        compactWheel = false,
        applySelectorScale = applySelectorScale,
        exerciseLayout = exerciseLayout,
    )
}
