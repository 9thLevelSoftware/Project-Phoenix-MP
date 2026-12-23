package com.devil.phoenixproject.presentation.components.exercisepicker

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*

enum class ExerciseFilterPresentation { PillRows, CompactMenus }
private enum class FilterCategory { Body, Gear }

@Composable
internal fun CompactFilterMenus(
    muscles: List<String>, selectedMuscles: Set<String>, toggleMuscle: (String) -> Unit,
    equipment: List<String>, selectedEquipment: Set<String>, toggleEquipment: (String) -> Unit,
) {
    var open by remember { mutableStateOf<FilterCategory?>(null) }
    var rowBounds by remember { mutableStateOf(Rect.Zero) }
    val bodyFocus = remember { FocusRequester() }
    val gearFocus = remember { FocusRequester() }
    var returnTo by remember { mutableStateOf<FilterCategory?>(null) }
    val window = LocalWindowInfo.current
    // Dismissal changes composition; the host cannot take focus until its popup window closes.
    LaunchedEffect(open, returnTo) {
        val target = returnTo ?: return@LaunchedEffect
        if (open == null) {
            snapshotFlow { window.isWindowFocused }.first { it }
            (if (target == FilterCategory.Body) bodyFocus else gearFocus).requestFocus()
            returnTo = null
        }
    }
    val density = LocalDensity.current
    val windowSize = LocalWindowInfo.current.containerSize
    val insets = WindowInsets.safeDrawing
    val top = insets.getTop(density)
    val bottom = windowSize.height - insets.getBottom(density)
    val above = (rowBounds.top.toInt() - top).coerceAtLeast(0)
    val below = (bottom - rowBounds.bottom.toInt()).coerceAtLeast(0)
    val placeBelow = below >= above
    val maxHeight = with(density) { (if (placeBelow) below else above).toDp() }
    val left = insets.getLeft(density, LayoutDirection.Ltr)
    val right = windowSize.width - insets.getRight(density, LayoutDirection.Ltr)

    Row(Modifier.fillMaxWidth().padding(horizontal = PhoenixScreenDefaults.HorizontalPadding)
        .onGloballyPositioned { rowBounds = it.boundsInWindow() },
        horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
        listOf(FilterCategory.Body, FilterCategory.Gear).forEach { category ->
            val isBody = category == FilterCategory.Body
            val selected = if (isBody) selectedMuscles else selectedEquipment
            val title = stringResource(if (isBody) Res.string.exercise_filter_body_part else Res.string.exercise_filter_gear)
            val expanded = open == category
            val state = stringResource(if (expanded) Res.string.external_cd_expanded else Res.string.external_cd_collapsed)
            val requester = if (isBody) bodyFocus else gearFocus
            Box(Modifier.weight(1f)) {
                val dismiss = { returnTo = category; open = null }
                OutlinedButton(onClick = {
                    if (expanded) dismiss() else {
                        returnTo = null
                        // Move focus off search and establish the popup's origin in the host window.
                        requester.requestFocus()
                        open = category
                    }
                },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRequester(requester)
                        .focusProperties { canFocus = true }
                        .semantics { stateDescription = state },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(stringResource(Res.string.exercise_filter_count, title, selected.size), Modifier.weight(1f))
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                }
                if (expanded && maxHeight > 0.dp) {
                    val provider = remember(rowBounds, placeBelow, left, right) {
                        object : PopupPositionProvider {
                            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                                val x = if (layoutDirection == LayoutDirection.Ltr) anchorBounds.left else anchorBounds.right - popupContentSize.width
                                return IntOffset(x.coerceIn(left, (right - popupContentSize.width).coerceAtLeast(left)),
                                    if (placeBelow) rowBounds.bottom.toInt() else rowBounds.top.toInt() - popupContentSize.height)
                            }
                        }
                    }
                    Popup(popupPositionProvider = provider, onDismissRequest = dismiss, properties = PopupProperties(focusable = true)) {
                        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.widthIn(max = with(density) { (right - left).coerceAtLeast(0).toDp() }).width(240.dp).heightIn(max = maxHeight)) {
                            Column {
                                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                                    (if (isBody) muscles else equipment).forEach { label ->
                                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                            .toggleable(value = label in selected, role = Role.Checkbox, onValueChange = { if (isBody) toggleMuscle(label) else toggleEquipment(label) })
                                            .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(checked = label in selected, onCheckedChange = null)
                                            Text(label, Modifier.padding(start = 12.dp))
                                        }
                                    }
                                }
                                HorizontalDivider()
                                TextButton(onClick = dismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                    Text(stringResource(Res.string.assessment_done))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
