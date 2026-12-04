package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.RackItem
import com.devil.phoenixproject.domain.model.RackItemBehavior
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.WindowWidthSizeClass
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.ui.theme.Spacing
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.cd_collapse
import projectphoenix.shared.generated.resources.cd_expand
import projectphoenix.shared.generated.resources.equipment_rack_active_selection
import projectphoenix.shared.generated.resources.equipment_rack_behavior_added_short
import projectphoenix.shared.generated.resources.equipment_rack_behavior_counterweight_short
import projectphoenix.shared.generated.resources.equipment_rack_behavior_display_only_short
import projectphoenix.shared.generated.resources.equipment_rack_manage
import projectphoenix.shared.generated.resources.equipment_rack_no_enabled_items
import projectphoenix.shared.generated.resources.equipment_rack_none_selected
import projectphoenix.shared.generated.resources.external_cd_collapsed
import projectphoenix.shared.generated.resources.external_cd_expanded
import projectphoenix.shared.generated.resources.rack_selection_default_suffix
import projectphoenix.shared.generated.resources.rack_selection_display_suffix

/**
 * Collapsible equipment rack summary row with per-item behavior overrides.
 */
@Composable
fun EquipmentRackSelectionCard(
    rackItems: List<RackItem>,
    activeRackItemIds: List<String>,
    behaviorOverrides: Map<String, RackItemBehavior> = emptyMap(),
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
    onSelectionChange: (List<String>) -> Unit,
    onBehaviorOverrideChange: (Map<String, RackItemBehavior>) -> Unit = {},
    modifier: Modifier = Modifier,
    onManageRack: (() -> Unit)? = null,
) {
    val enabledItems = remember(rackItems) {
        rackItems
            .filter { it.enabled }
            .sortedWith(compareBy<RackItem> { it.sortOrder }.thenBy { it.name.lowercase() })
    }
    val activeIdSet = remember(activeRackItemIds) { activeRackItemIds.toSet() }
    val selectedItems = remember(enabledItems, activeIdSet) {
        enabledItems.filter { it.id in activeIdSet }
    }

    var expanded by remember { mutableStateOf(false) }
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.small),
        ) {
            val expandLabel = stringResource(Res.string.cd_expand)
            val collapseLabel = stringResource(Res.string.cd_collapse)
            val expandedState = stringResource(Res.string.external_cd_expanded)
            val collapsedState = stringResource(Res.string.external_cd_collapsed)
            val detail = when {
                enabledItems.isEmpty() -> stringResource(Res.string.equipment_rack_no_enabled_items)
                selectedItems.isEmpty() -> stringResource(Res.string.equipment_rack_none_selected)
                !expanded -> buildCollapsedSummary(
                    selectedItems = selectedItems,
                    behaviorOverrides = behaviorOverrides,
                    weightUnit = weightUnit,
                    formatWeight = formatWeight,
                )
                else -> null
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(MaterialTheme.shapes.small)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = if (expanded) collapseLabel else expandLabel,
                        ) { expanded = !expanded }
                        .semantics {
                            stateDescription = if (expanded) expandedState else collapsedState
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(Res.string.equipment_rack_active_selection),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        detail?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Icon(
                        imageVector = if (expanded) {
                            Icons.Default.KeyboardArrowUp
                        } else {
                            Icons.Default.KeyboardArrowDown
                        },
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (onManageRack != null) {
                    TextButton(
                        onClick = onManageRack,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(
                            stringResource(Res.string.equipment_rack_manage),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = expanded && enabledItems.isNotEmpty(),
                enter = if (reduceMotion) EnterTransition.None else expandVertically(),
                exit = if (reduceMotion) ExitTransition.None else shrinkVertically(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        // An inset panel, so unselected pills stand out in light theme too.
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(Spacing.small),
                    verticalArrangement = Arrangement.spacedBy(Spacing.small),
                ) {
                    // Which items are on, then how each selected one counts.
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
                        enabledItems.forEach { item ->
                            val selected = item.id in activeIdSet
                            val effectiveBehavior = behaviorOverrides[item.id] ?: item.behavior
                            PhoenixFilterPill(
                                label = "${item.name} - ${formatRackChipDetail(item, effectiveBehavior, weightUnit, formatWeight)}",
                                selected = selected,
                                onClick = {
                                    val updated = if (selected) {
                                        activeRackItemIds.filterNot { it == item.id }
                                    } else {
                                        activeRackItemIds + item.id
                                    }
                                    onSelectionChange(updated)
                                },
                            )
                        }
                    }

                    selectedItems.forEach { item ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                item.name,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            RackItemBehaviorPicker(
                                currentBehavior = behaviorOverrides[item.id] ?: item.behavior,
                                globalBehavior = item.behavior,
                                onBehaviorChange = { newBehavior ->
                                    val updatedOverrides = if (newBehavior == item.behavior) {
                                        behaviorOverrides - item.id
                                    } else {
                                        behaviorOverrides + (item.id to newBehavior)
                                    }
                                    onBehaviorOverrideChange(updatedOverrides)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RackItemBehaviorPicker(
    currentBehavior: RackItemBehavior,
    globalBehavior: RackItemBehavior,
    onBehaviorChange: (RackItemBehavior) -> Unit,
) {
    val options = RackItemBehavior.entries
    val labels = options.associateWith { behavior ->
        val label = behaviorShortLabel(behavior)
        if (behavior == globalBehavior) {
            stringResource(Res.string.rack_selection_default_suffix, label)
        } else {
            label
        }
    }
    // Three equal segments cannot hold the "(Default)" label on phones or at large text.
    val useFlowRow = isCompactAccessibilityLayout() ||
        LocalWindowSizeClass.current.widthSizeClass == WindowWidthSizeClass.Compact

    if (useFlowRow) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.small),
        ) {
            options.forEach { behavior ->
                PhoenixFilterPill(
                    label = labels.getValue(behavior),
                    selected = behavior == currentBehavior,
                    onClick = { onBehaviorChange(behavior) },
                    role = Role.RadioButton,
                )
            }
        }
    } else {
        PhoenixSegmentedControl(
            options = options,
            selected = currentBehavior,
            onSelect = onBehaviorChange,
            label = { labels.getValue(it) },
        )
    }
}

@Composable
private fun behaviorShortLabel(behavior: RackItemBehavior): String = when (behavior) {
    RackItemBehavior.ADDED_RESISTANCE -> stringResource(Res.string.equipment_rack_behavior_added_short)
    RackItemBehavior.COUNTERWEIGHT -> stringResource(Res.string.equipment_rack_behavior_counterweight_short)
    RackItemBehavior.DISPLAY_ONLY -> stringResource(Res.string.equipment_rack_behavior_display_only_short)
}

@Composable
private fun buildCollapsedSummary(
    selectedItems: List<RackItem>,
    behaviorOverrides: Map<String, RackItemBehavior>,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
): String {
    val displaySuffix = stringResource(Res.string.rack_selection_display_suffix)
    return selectedItems.joinToString(", ") { item ->
        val effectiveBehavior = behaviorOverrides[item.id] ?: item.behavior
        val behaviorSuffix = when (effectiveBehavior) {
            RackItemBehavior.ADDED_RESISTANCE -> "+"
            RackItemBehavior.COUNTERWEIGHT -> "-"
            RackItemBehavior.DISPLAY_ONLY -> displaySuffix
        }
        "${item.name} ${formatWeight(item.weightKg, weightUnit)} $behaviorSuffix"
    }
}

private fun formatRackChipDetail(
    item: RackItem,
    effectiveBehavior: RackItemBehavior,
    weightUnit: WeightUnit,
    formatWeight: (Float, WeightUnit) -> String,
): String = when (effectiveBehavior) {
    RackItemBehavior.ADDED_RESISTANCE -> "+${formatWeight(item.weightKg, weightUnit)}"
    RackItemBehavior.COUNTERWEIGHT -> "-${formatWeight(item.weightKg, weightUnit)}"
    RackItemBehavior.DISPLAY_ONLY -> formatWeight(item.weightKg, weightUnit)
}
