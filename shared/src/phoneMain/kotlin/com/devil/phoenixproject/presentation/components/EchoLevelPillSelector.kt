package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.echoLevelLabel
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.ui.theme.labelSmallAllCaps
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.echo_level_epic_description
import projectphoenix.shared.generated.resources.echo_level_hard_description
import projectphoenix.shared.generated.resources.echo_level_harder_description
import projectphoenix.shared.generated.resources.echo_level_hardest_description
import projectphoenix.shared.generated.resources.rest_echo_level

/**
 * Shared pill selector for Echo level (Hard / Harder / Hardest / Epic) used by Set Ready,
 * Rest, Routine Overview and the exercise config modal, with a line describing the selected level.
 * [compact] drops the title and that line, for the landscape overview where height is short.
 */
@Composable
fun EchoLevelPillSelector(
    selectedLevel: EchoLevel,
    onLevelChange: (EchoLevel) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    Column(modifier = modifier) {
        if (!compact) {
            Text(
                text = stringResource(Res.string.rest_echo_level),
                style = labelSmallAllCaps,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(Spacing.small))
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .background(
                    MaterialTheme.colorScheme.surfaceContainerLowest,
                    RoundedCornerShape(Spacing.medium),
                )
                .padding(Spacing.extraSmall),
            horizontalArrangement = Arrangement.spacedBy(Spacing.extraSmall),
        ) {
            EchoLevel.entries.forEach { level ->
                val isSelected = level == selectedLevel

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(Spacing.small))
                        .background(
                            if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLowest
                            },
                        )
                        .selectable(
                            selected = isSelected,
                            role = Role.RadioButton,
                            onClick = { onLevelChange(level) },
                        )
                        .padding(vertical = Spacing.small),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = echoLevelLabel(level),
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        if (!compact) {
            Spacer(modifier = Modifier.height(Spacing.extraSmall))

            Text(
                text = echoLevelDescription(selectedLevel),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun echoLevelDescription(level: EchoLevel): String = stringResource(
    when (level) {
        EchoLevel.HARD -> Res.string.echo_level_hard_description
        EchoLevel.HARDER -> Res.string.echo_level_harder_description
        EchoLevel.HARDEST -> Res.string.echo_level_hardest_description
        EchoLevel.EPIC -> Res.string.echo_level_epic_description
    },
)
