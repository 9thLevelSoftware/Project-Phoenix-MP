package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.presentation.manager.ResumableProgressInfo
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Dialog shown when user tries to start a routine that has existing progress.
 * Allows user to either resume where they left off or start fresh.
 *
 * Issue #101: Provides clear UX for resume vs restart behavior.
 */
@Composable
fun ResumeRoutineDialog(
    progressInfo: ResumableProgressInfo,
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onDismiss: () -> Unit,
    confirmEnabled: Boolean = true,
    confirmLabel: String? = null,
    supportingContent: (@Composable () -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.resume_workout_title)) },
        text = {
            Column {
                Text(stringResource(Res.string.resume_workout_saved))
                progressInfo.historicalPowerFallbackReps?.let { reps ->
                    Text(stringResource(Res.string.resume_historical_power_as_reps, reps))
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(
                        Res.string.resume_exercise_of_total,
                        progressInfo.currentExercise,
                        progressInfo.totalExercises,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    stringResource(
                        Res.string.resume_exercise_set_progress,
                        progressInfo.exerciseName,
                        progressInfo.currentSet,
                        progressInfo.totalSets,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                supportingContent?.let { content ->
                    Spacer(Modifier.height(16.dp))
                    content()
                }
                Spacer(Modifier.height(16.dp))
                OutlinedButton(
                    onClick = onRestart,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(Res.string.restart_from_set_1))
                }
            }
        },
        confirmButton = {
            Button(onClick = onResume, enabled = confirmEnabled) {
                Text(confirmLabel ?: stringResource(Res.string.action_continue))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.action_cancel))
            }
        },
    )
}
