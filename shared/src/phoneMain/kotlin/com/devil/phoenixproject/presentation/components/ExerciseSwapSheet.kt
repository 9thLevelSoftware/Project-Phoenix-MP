package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.domain.model.AlternateDirection
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.RelatedExercises
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.canSwapTo
import com.devil.phoenixproject.domain.model.isSwapped
import com.devil.phoenixproject.domain.model.prescribedExercise
import com.devil.phoenixproject.domain.model.sameLibraryExercise
import kotlinx.coroutines.flow.flowOf

/** Test tags for the swap flow. */
object ExerciseSwapTags {
    const val SHEET = "exercise_swap_sheet"
    const val SEARCH = "exercise_swap_search"
    const val ACTION_SWAP = "action_swap_exercise"
    const val ACTION_SWAP_BACK = "action_swap_back"
}

/** One choice in the swap sheet. */
internal data class SwapChoice(
    val exercise: Exercise,
    val direction: AlternateDirection?,
)

/**
 * The choices the swap sheet lists, in order: the routine's alternates, then library exercises
 * related to the prescribed one (or, with a [query], library matches). Pure so it can be tested.
 */
internal fun swapChoices(
    routineExercise: RoutineExercise,
    library: List<Exercise>,
    query: String,
    relatedLimit: Int = 10,
    searchLimit: Int = 40,
): Pair<List<SwapChoice>, List<SwapChoice>> {
    val prescribed = routineExercise.prescribedExercise
    // Only exercises of the same type (cable / bodyweight) can take over the set settings.
    val alternates = routineExercise.alternates
        .filter { routineExercise.canSwapTo(it.exercise) }
        .map { SwapChoice(it.exercise, it.direction) }
    val sameType = library.filter { routineExercise.canSwapTo(it) }
    val trimmed = query.trim()
    val others = if (trimmed.isEmpty()) {
        RelatedExercises.suggest(
            target = prescribed,
            library = sameType,
            exclude = routineExercise.alternates.map { it.exercise },
            limit = relatedLimit,
        )
    } else {
        val needle = trimmed.lowercase()
        sameType.asSequence()
            .filter { !sameLibraryExercise(it, prescribed) }
            .filter { it.displayName.lowercase().contains(needle) || it.name.lowercase().contains(needle) }
            .sortedWith(
                compareBy<Exercise> { !it.displayName.lowercase().startsWith(needle) }
                    .thenByDescending { it.timesPerformed }
                    .thenBy { it.displayName.lowercase() },
            )
            .take(searchLimit)
            .toList()
    }.map { SwapChoice(it, null) }
    return alternates to others
}

/**
 * Pick the exercise the remaining sets of [routineExercise] run as: one of its alternates
 * (tagged easier / harder / similar), a related library exercise, or any exercise by search.
 * When already swapped, the first row swaps back to the prescribed exercise.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseSwapSheet(
    routineExercise: RoutineExercise,
    exerciseRepository: ExerciseRepository?,
    onSwap: (Exercise?) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val libraryFlow = remember(exerciseRepository) { exerciseRepository?.getAllExercises() ?: flowOf(emptyList()) }
    val library by libraryFlow.collectAsState(initial = emptyList())
    var query by remember { mutableStateOf("") }
    val (alternates, others) = remember(routineExercise, library, query) {
        swapChoices(routineExercise, library, query)
    }
    val current = routineExercise.exercise
    val prescribed = routineExercise.prescribedExercise

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag(ExerciseSwapTags.SHEET),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        "Swap exercise",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        "Remaining sets of ${prescribed.displayName} keep their reps, load and mode. " +
                            if (prescribed.isBodyweight) "Bodyweight exercises only." else "Cable exercises only.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (routineExercise.isSwapped) {
                item {
                    SwapRow(
                        title = "Back to ${prescribed.displayName}",
                        subtitle = "As prescribed",
                        icon = Icons.AutoMirrored.Filled.Undo,
                        selected = false,
                        modifier = Modifier.testTag(ExerciseSwapTags.ACTION_SWAP_BACK),
                        onClick = { onSwap(null) },
                    )
                }
            }
            if (alternates.isNotEmpty()) {
                item { SectionLabel("Alternates") }
                items(alternates, key = { "alt:" + choiceKey(it.exercise) }) { choice ->
                    SwapRow(
                        title = choice.exercise.displayName,
                        subtitle = listOfNotNull(choice.direction?.label, muscleLine(choice.exercise).takeIf { it.isNotBlank() })
                            .joinToString(" · "),
                        icon = directionIcon(choice.direction),
                        selected = sameLibraryExercise(choice.exercise, current),
                        onClick = { onSwap(choice.exercise) },
                    )
                }
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 8.dp)
                        .testTag(ExerciseSwapTags.SEARCH),
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    placeholder = { Text("Search all exercises") },
                )
            }
            item { SectionLabel(if (query.isBlank()) "Related" else "Results") }
            if (others.isEmpty()) {
                item {
                    Text(
                        if (query.isBlank()) "No related exercises found. Search to pick any exercise." else "No exercises match.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }
            items(others, key = { "lib:" + choiceKey(it.exercise) }) { choice ->
                SwapRow(
                    title = choice.exercise.displayName,
                    subtitle = muscleLine(choice.exercise),
                    icon = Icons.Default.SwapHoriz,
                    selected = sameLibraryExercise(choice.exercise, current),
                    onClick = { onSwap(choice.exercise) },
                )
            }
        }
    }
}

private fun choiceKey(exercise: Exercise): String = exercise.id ?: exercise.name

/** "Hamstrings, Lower Back" from the stored comma list. */
private fun muscleLine(exercise: Exercise): String =
    exercise.muscleGroups.split(",").map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")

/** Icon for an alternate's direction; a library pick has none. */
fun directionIcon(direction: AlternateDirection?): ImageVector = when (direction) {
    AlternateDirection.EASIER -> Icons.AutoMirrored.Filled.TrendingDown
    AlternateDirection.HARDER -> Icons.AutoMirrored.Filled.TrendingUp
    AlternateDirection.EQUIVALENT -> Icons.AutoMirrored.Filled.CompareArrows
    null -> Icons.Default.SwapHoriz
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

@Composable
private fun SwapRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ListItem(
        headlineContent = {
            Text(title, fontWeight = if (selected) FontWeight.Bold else null, maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
        supportingContent = subtitle.takeIf { it.isNotBlank() }?.let {
            { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = if (selected) {
            { Icon(Icons.Default.Check, contentDescription = "Current", tint = MaterialTheme.colorScheme.primary) }
        } else {
            null
        },
        colors = ListItemDefaults.colors(),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick),
    )
}

/**
 * The "Swap" control shared by the routine overview and the between-sets Up Next card: a
 * compact text button, plus "Instead of <prescribed>" when the exercise is swapped.
 */
@Composable
fun ExerciseSwapControl(
    routineExercise: RoutineExercise,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (routineExercise.isSwapped) {
            Text(
                "Instead of ${routineExercise.prescribedExercise.displayName}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        androidx.compose.material3.TextButton(
            onClick = onClick,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag(ExerciseSwapTags.ACTION_SWAP),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.SwapHoriz, contentDescription = null)
                val count = routineExercise.alternates.size
                Text(
                    when {
                        routineExercise.isSwapped -> "Change"
                        count > 0 -> "Swap · $count option${if (count == 1) "" else "s"}"
                        else -> "Swap"
                    },
                    maxLines = 1,
                )
            }
        }
    }
}
