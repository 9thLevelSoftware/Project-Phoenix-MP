package com.devil.phoenixproject.presentation.components.exercisepicker

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixFilterPill
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Issue #883: the equipment chips the picker advertises.
 *
 * Contract (regression-tested in EquipmentChipContractTest): every chip must map through
 * [com.devil.phoenixproject.presentation.components.getEquipmentDatabaseValues] to tokens
 * that at least one row the app can produce actually carries — otherwise it is a dead
 * filter like the one reported in #883. Current producers: the bundled catalogue
 * (BARBELL/CABLE/BODYWEIGHT/...), the issue #883 supplemental belt seed (BELT), and custom
 * exercises — CreateExerciseDialog now writes the full accessory vocabulary through
 * CustomExerciseEquipment (HANDLES / SHORT_BAR / BAR / ROPE / BELT / STRAPS for cable rows,
 * BODYWEIGHT otherwise).
 *
 * Issue #970 restored "Short Bar", "Rope", and "Ankle Strap": the custom-exercise dialog can
 * now produce SHORT_BAR / ROPE / STRAPS, so those filters are live again. "Bench" stays
 * retired (issue #883): no seed row, custom-exercise path, or wger refresh carries BENCH.
 * Token aliases live once in `EquipmentVocabulary` (shared by `getEquipmentDatabaseValues`,
 * the `compactEquipmentLabel` subtitle, and the custom-exercise dropdown) so legacy custom
 * rows restored from old backups still render and filter by name search.
 * "Belt" stays and is backed by the supplemental seed; "Bodyweight" stays (isBodyweight flag
 * branch); "Handles" stays because custom cable exercises default to the HANDLES token.
 */
internal val EQUIPMENT_FILTER_CHIPS: List<String> = listOf(
    "Long Bar",
    "Short Bar",
    "Handles",
    "Rope",
    "Belt",
    "Ankle Strap",
    "Cable",
    "Bodyweight",
)

/**
 * Filter shelf: a scrolling row of list filters, then one row each for muscle groups and equipment.
 */
@Composable
fun ExerciseFilterShelf(
    showFavoritesOnly: Boolean,
    onToggleFavorites: () -> Unit,
    showCustomOnly: Boolean,
    onToggleCustom: () -> Unit,
    showCustomFilter: Boolean = true,
    enableEssentialsFilter: Boolean = false,
    showEssentialsOnly: Boolean = false,
    onToggleEssentials: () -> Unit = {},
    enableRecentFilter: Boolean = false,
    showRecentOnly: Boolean = false,
    onToggleRecent: () -> Unit = {},
    enablePreviouslyCompletedFilter: Boolean = false,
    showPreviouslyCompletedOnly: Boolean = false,
    onTogglePreviouslyCompleted: () -> Unit = {},
    selectedMuscles: Set<String>,
    onToggleMuscle: (String) -> Unit,
    selectedEquipment: Set<String>,
    onToggleEquipment: (String) -> Unit,
    onClearAll: () -> Unit,
    customEquipmentOverlay: Map<String, String> = emptyMap(),
    modifier: Modifier = Modifier,
    showMuscleAndEquipmentFilters: Boolean = true,
    showClearFilter: Boolean = true,
    showSelectedCheckmark: Boolean = false,
    filterPresentation: ExerciseFilterPresentation = ExerciseFilterPresentation.PillRows,
) {
    val muscleGroups = listOf("Chest", "Back", "Legs", "Shoulders", "Arms", "Core")
    // Issue #883: see EQUIPMENT_FILTER_CHIPS for the chip contract and retired chips.
    // Issue #1227: the profile's custom names append after Bodyweight; the official eight
    // stay exactly as they are (signoff B9).
    val equipmentTypes = EQUIPMENT_FILTER_CHIPS +
        customEquipmentOverlay.values.filterNot { it in EQUIPMENT_FILTER_CHIPS }

    val previouslyCompletedDescription =
        stringResource(Res.string.cd_filter_previously_completed)
    val essentialsDescription = stringResource(Res.string.cd_filter_essentials)
    val hasActiveFilters = showFavoritesOnly || showCustomOnly || showPreviouslyCompletedOnly || showEssentialsOnly ||
        (enableRecentFilter && showRecentOnly) || selectedMuscles.isNotEmpty() || selectedEquipment.isNotEmpty()

    val sides = PhoenixScreenDefaults.HorizontalPadding

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = sides),
            horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            // Clear button (only when filters active)
            if (showClearFilter && hasActiveFilters) {
                item {
                    PhoenixFilterPill(
                        label = stringResource(Res.string.action_clear),
                        selected = false,
                        onClick = onClearAll,
                        icon = Icons.Default.Close,
                        iconContentDescription = stringResource(Res.string.cd_clear_filters),
                        role = Role.Button,
                    )
                }
            }

            // Favorites chip
            item {
                PhoenixFilterPill(
                    label = stringResource(Res.string.label_favorites),
                    selected = showFavoritesOnly,
                    onClick = onToggleFavorites,
                    icon = if (showSelectedCheckmark && showFavoritesOnly) Icons.Default.Check else Icons.Default.Star,
                )
            }

            // Recent chip (#850): exercises most recently used to tag Just Lift sets
            if (enableRecentFilter) {
                item {
                    PhoenixFilterPill(
                        label = stringResource(Res.string.label_recent),
                        selected = showRecentOnly,
                        onClick = onToggleRecent,
                        icon = Icons.Default.History,
                    )
                }
            }

            // Essentials chip (#770): opt-in, built-in common-movement set
            if (enableEssentialsFilter) {
                item {
                    PhoenixFilterPill(
                        label = stringResource(Res.string.label_essentials),
                        selected = showEssentialsOnly,
                        onClick = onToggleEssentials,
                        modifier = Modifier.semantics { contentDescription = essentialsDescription },
                        icon = if (showSelectedCheckmark && showEssentialsOnly) Icons.Default.Check else Icons.Default.FitnessCenter,
                    )
                }
            }

            // Custom chip
            if (showCustomFilter) {
                item {
                    PhoenixFilterPill(
                        label = stringResource(Res.string.label_custom),
                        selected = showCustomOnly,
                        onClick = onToggleCustom,
                        icon = if (showSelectedCheckmark && showCustomOnly) Icons.Default.Check else Icons.Default.Person,
                    )
                }
            }

            if (enablePreviouslyCompletedFilter) {
                item {
                    PhoenixFilterPill(
                        label = stringResource(Res.string.label_previously_completed),
                        selected = showPreviouslyCompletedOnly,
                        onClick = onTogglePreviouslyCompleted,
                        modifier = Modifier.semantics { contentDescription = previouslyCompletedDescription },
                    )
                }
            }
        }

        if (showMuscleAndEquipmentFilters) {
            if (filterPresentation == ExerciseFilterPresentation.CompactMenus) {
                CompactFilterMenus(muscleGroups, selectedMuscles, onToggleMuscle, equipmentTypes, selectedEquipment, onToggleEquipment)
            } else {
                FilterPillRow(muscleGroups, selectedMuscles, onToggleMuscle)
                FilterPillRow(equipmentTypes, selectedEquipment, onToggleEquipment)
            }
        }
    }
}

@Composable
private fun FilterPillRow(labels: List<String>, selected: Set<String>, onToggle: (String) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = PhoenixScreenDefaults.HorizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
    ) {
        items(labels) { label ->
            PhoenixFilterPill(label = label, selected = label in selected, onClick = { onToggle(label) })
        }
    }
}
