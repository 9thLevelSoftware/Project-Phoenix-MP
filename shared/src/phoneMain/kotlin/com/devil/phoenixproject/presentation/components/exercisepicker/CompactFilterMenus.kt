package com.devil.phoenixproject.presentation.components.exercisepicker

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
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
    val keyboard = LocalSoftwareKeyboardController.current
    Column(Modifier.fillMaxWidth().padding(horizontal = PhoenixScreenDefaults.HorizontalPadding)
        .semantics { isTraversalGroup = true }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (category in FilterCategory.entries) {
                val body = category == FilterCategory.Body
                val title = stringResource(if (body) Res.string.exercise_filter_body_part else Res.string.exercise_filter_gear)
                val count = if (body) selectedMuscles.size else selectedEquipment.size
                val expanded = open == category
                val state = stringResource(if (expanded) Res.string.external_cd_expanded else Res.string.external_cd_collapsed)
                OutlinedButton(
                    onClick = {
                        if (!expanded) keyboard?.hide()
                        open = if (expanded) null else category
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics {
                        traversalIndex = if (body) 0f else 2f
                        stateDescription = state
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(stringResource(Res.string.exercise_filter_count, title, count), Modifier.weight(1f))
                    Icon(Icons.Default.ArrowDropDown, null, Modifier.rotate(if (expanded) 180f else 0f))
                }
            }
        }
        open?.let { category ->
            key(category) {
                val body = category == FilterCategory.Body
                val selected = if (body) selectedMuscles else selectedEquipment
                val toggle = if (body) toggleMuscle else toggleEquipment
                val scroll = rememberScrollState()
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // Budget from the remaining picker constraints; leave room for results.
                    val limit = (maxHeight - 218.dp).coerceIn(56.dp, 168.dp)
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Box(Modifier.fillMaxWidth().heightIn(max = limit).clipToBounds()) {
                            Column(Modifier.fillMaxWidth().semantics {
                                isTraversalGroup = true
                                traversalIndex = if (body) 1f else 3f
                            }.verticalScroll(scroll)) {
                                for (label in if (body) muscles else equipment) {
                                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                        .toggleable(label in selected, role = Role.Checkbox, onValueChange = { toggle(label) })
                                        .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked = label in selected, onCheckedChange = null)
                                        Text(label, Modifier.padding(start = 12.dp))
                                    }
                                }
                            }
                            // A proportional scrollbar in the end gutter never covers option labels.
                            if (scroll.maxValue in 1 until Int.MAX_VALUE && scroll.viewportSize > 0) {
                                BoxWithConstraints(Modifier.matchParentSize().padding(end = 4.dp), contentAlignment = Alignment.TopEnd) {
                                    val thumb = maxHeight * (scroll.viewportSize.toFloat() / (scroll.viewportSize + scroll.maxValue))
                                    val travel = maxHeight - thumb
                                    Spacer(Modifier.offset(y = travel * (scroll.value.toFloat() / scroll.maxValue))
                                        .width(4.dp).height(thumb).background(MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
