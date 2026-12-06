package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.domain.model.AlternateDirection
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ExerciseAlternate
import com.devil.phoenixproject.domain.model.MAX_ALTERNATES_PER_EXERCISE
import com.devil.phoenixproject.domain.model.normalizeAlternates
import com.devil.phoenixproject.ui.theme.Spacing

object ExerciseAlternatesEditorTags {
    const val CARD = "exercise_alternates_card"
    const val ACTION_ADD = "action_add_alternate"
}

/**
 * Routine editor card: the exercises this one may be swapped to mid-workout, each tagged
 * Easier (opt down), Similar or Harder (opt up). Adding opens the exercise picker.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseAlternatesEditor(
    prescribed: Exercise,
    alternates: List<ExerciseAlternate>,
    exerciseRepository: ExerciseRepository,
    onChange: (List<ExerciseAlternate>) -> Unit,
) {
    var showPicker by remember { mutableStateOf(false) }
    var typeMismatch by remember { mutableStateOf<String?>(null) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ExerciseAlternatesEditorTags.CARD),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        shape = MaterialTheme.shapes.medium,
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
        border = BorderStroke(
            2.dp,
            if (alternates.isNotEmpty()) {
                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.medium),
            verticalArrangement = Arrangement.spacedBy(Spacing.small),
        ) {
            Text("Alternates", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "Exercises you can swap to during the workout. The sets keep their reps, load and mode, " +
                    "so alternates are the same type (${if (prescribed.isBodyweight) "bodyweight" else "cable"}).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            alternates.forEachIndexed { index, alternate ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            directionIcon(alternate.direction),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            alternate.exercise.displayName,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        IconButton(
                            onClick = { onChange(alternates.filterIndexed { i, _ -> i != index }) },
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Remove ${alternate.exercise.displayName}")
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(AlternateDirection.EASIER, AlternateDirection.EQUIVALENT, AlternateDirection.HARDER).forEach { direction ->
                            FilterChip(
                                selected = alternate.direction == direction,
                                onClick = {
                                    onChange(
                                        alternates.mapIndexed { i, a -> if (i == index) a.copy(direction = direction) else a },
                                    )
                                },
                                label = { Text(direction.label) },
                            )
                        }
                    }
                }
            }

            typeMismatch?.let { name ->
                Text(
                    "$name is ${if (prescribed.isBodyweight) "a cable" else "a bodyweight"} exercise. " +
                        "Alternates must be the same type, so the sets keep their settings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (alternates.size < MAX_ALTERNATES_PER_EXERCISE) {
                OutlinedButton(
                    onClick = { showPicker = true },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(ExerciseAlternatesEditorTags.ACTION_ADD),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text("Add alternate", modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }

    if (showPicker) {
        MiniExercisePickerDialog(
            exerciseRepository = exerciseRepository,
            onDismiss = { showPicker = false },
            onExerciseSelected = { picked ->
                showPicker = false
                if (picked.isBodyweight == prescribed.isBodyweight) {
                    typeMismatch = null
                    onChange(normalizeAlternates(prescribed, alternates + ExerciseAlternate(picked, AlternateDirection.EQUIVALENT)))
                } else {
                    typeMismatch = picked.displayName
                }
            },
        )
    }
}
