package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.Superset
import com.devil.phoenixproject.ui.theme.SupersetTheme
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Dialog for choosing which superset to add exercises to.
 * Shows existing supersets and option to create new.
 */
@Composable
fun SupersetPickerDialog(
    existingSupersets: List<Superset>,
    canCreateNew: Boolean = true,
    onCreateNew: () -> Unit,
    onSelectExisting: (Superset) -> Unit,
    onDismiss: () -> Unit,
) {
    PhoenixModalDialogFrame(
        title = stringResource(Res.string.add_to_superset),
        onDismiss = onDismiss,
        actions = {
            PhoenixDialogButton(
                label = stringResource(Res.string.action_cancel),
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                style = PhoenixDialogButtonStyle.Secondary,
            )
        },
    ) {
        // Create New option (only when enough exercises are selected)
        if (canCreateNew) {
            SupersetChoice(onClick = onCreateNew) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Text(
                    stringResource(Res.string.superset_create_new),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if (existingSupersets.isNotEmpty()) {
            PhoenixMutedText(
                stringResource(
                    if (canCreateNew) {
                        Res.string.superset_or_add_existing
                    } else {
                        Res.string.superset_add_existing
                    },
                ),
            )

            existingSupersets.forEach { superset ->
                SupersetChoice(onClick = { onSelectExisting(superset) }) {
                    Box(
                        modifier = Modifier
                            .padding(6.dp)
                            .size(12.dp)
                            .background(SupersetTheme.colorForIndex(superset.colorIndex), CircleShape),
                    )
                    Column {
                        Text(
                            superset.name,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        PhoenixMutedText(
                            if (superset.exerciseCount == 1) {
                                stringResource(Res.string.exercise_count_one)
                            } else {
                                stringResource(Res.string.exercise_count_other, superset.exerciseCount)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SupersetChoice(onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { role = Role.Button },
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier.heightIn(min = 56.dp).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}
