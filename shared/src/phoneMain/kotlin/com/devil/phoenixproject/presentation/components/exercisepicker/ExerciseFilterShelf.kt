package com.devil.phoenixproject.presentation.components.exercisepicker

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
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
 * Unified horizontal filter shelf combining favorites, custom, muscle, and equipment filters.
 * Replaces the previous 4-row filter UI with a single scrollable row.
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

    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        // Clear button (only when filters active)
        if (showClearFilter && hasActiveFilters) {
            item {
                InputChip(
                    selected = false,
                    onClick = onClearAll,
                    label = { Text(stringResource(Res.string.action_clear)) },
                    leadingIcon = {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(Res.string.cd_clear_filters),
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    colors = InputChipDefaults.inputChipColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        labelColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                )
            }
        }

        // Favorites chip
        item {
            FilterChip(
                selected = showFavoritesOnly,
                onClick = onToggleFavorites,
                label = { Text(stringResource(Res.string.label_favorites)) },
                leadingIcon = {
                    Icon(
                        if (showSelectedCheckmark && showFavoritesOnly) Icons.Default.Check else Icons.Default.Star,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            )
        }

        // Recent chip (#850): exercises most recently used to tag Just Lift sets
        if (enableRecentFilter) {
            item {
                FilterChip(
                    selected = showRecentOnly,
                    onClick = onToggleRecent,
                    label = { Text(stringResource(Res.string.label_recent)) },
                    leadingIcon = {
                        Icon(
                            Icons.Default.History,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
            }
        }

        // Essentials chip (#770): opt-in, built-in common-movement set
        if (enableEssentialsFilter) {
            item {
                FilterChip(
                    selected = showEssentialsOnly,
                    onClick = onToggleEssentials,
                    label = { Text(stringResource(Res.string.label_essentials)) },
                    leadingIcon = {
                        Icon(
                            if (showSelectedCheckmark && showEssentialsOnly) Icons.Default.Check else Icons.Default.FitnessCenter,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    modifier = Modifier.semantics { contentDescription = essentialsDescription },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
            }
        }

        // Custom chip
        if (showCustomFilter) {
            item {
                FilterChip(
                    selected = showCustomOnly,
                    onClick = onToggleCustom,
                    label = { Text(stringResource(Res.string.label_custom)) },
                    leadingIcon = {
                        Icon(
                            if (showSelectedCheckmark && showCustomOnly) Icons.Default.Check else Icons.Default.Person,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
            }
        }

        if (enablePreviouslyCompletedFilter) {
            item {
                FilterChip(
                    selected = showPreviouslyCompletedOnly,
                    onClick = onTogglePreviouslyCompleted,
                    label = { Text(stringResource(Res.string.label_previously_completed)) },
                    modifier = Modifier.semantics {
                        contentDescription = previouslyCompletedDescription
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
            }
        }

        if (showMuscleAndEquipmentFilters) {
        // Divider
        item {
            VerticalDivider(
                modifier = Modifier.height(24.dp).padding(horizontal = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }

        // Muscle group chips
        items(muscleGroups) { muscle ->
            FilterChip(
                selected = muscle in selectedMuscles,
                onClick = { onToggleMuscle(muscle) },
                label = { Text(muscle) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
            )
        }

        // Divider
        item {
            VerticalDivider(
                modifier = Modifier.height(24.dp).padding(horizontal = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }

        // Equipment chips
        items(equipmentTypes) { equipment ->
            FilterChip(
                selected = equipment in selectedEquipment,
                onClick = { onToggleEquipment(equipment) },
                label = { Text(equipment) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                ),
            )
        }
        }
    }
}
