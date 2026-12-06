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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.echoLevelLabel
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.ui.theme.labelSmallAllCaps
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.rest_echo_level

/**
 * Shared pill selector for Echo level (Hard / Harder / Hardest / Epic).
 *
 * Unifies the verbatim copies from SetReadyScreen, RestTimerCard, and RoutineOverviewScreen.
 * Fixes the unlocalized "ECHO LEVEL" label that existed in SetReadyScreen (was a hardcoded string).
 * Adds selectableGroup + RadioButton semantics matching the Phase 1 pattern in ModeSelector.
 */
@Composable
fun EchoLevelPillSelector(
    selectedLevel: EchoLevel,
    onLevelChange: (EchoLevel) -> Unit,
    modifier: Modifier = Modifier,
    twoRowsWhenTight: Boolean = false,
) {
    // Resolve level names up-front for locale-awareness — mirrors ModeSelector's modeNames pattern.
    // echoLevelLabel uses string resources so names update with the active locale.
    val levelNames = mapOf(
        EchoLevel.HARD to echoLevelLabel(EchoLevel.HARD),
        EchoLevel.HARDER to echoLevelLabel(EchoLevel.HARDER),
        EchoLevel.HARDEST to echoLevelLabel(EchoLevel.HARDEST),
        EchoLevel.EPIC to echoLevelLabel(EchoLevel.EPIC),
    )

    Column(modifier = modifier) {
        Text(
            text = stringResource(Res.string.rest_echo_level),
            style = labelSmallAllCaps,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(Spacing.small))

        // Four equal segments break the longer level names mid-word on narrow phones and at large
        // text. Opt-in: the second row costs height that fixed workout layouts have not budgeted.
        val tight = twoRowsWhenTight &&
            (isCompactAccessibilityLayout() || LocalWindowSizeClass.current.widthDp < 400.dp)
        val perRow = if (tight) 2 else EchoLevel.entries.size
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .phoenixSegmentTrack(),
            verticalArrangement = Arrangement.spacedBy(Spacing.extraSmall),
        ) {
            EchoLevel.entries.chunked(perRow).forEach { levels ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.extraSmall),
                ) {
                levels.forEach { level ->
                    val isSelected = level == selectedLevel
                    val levelName = levelNames[level] ?: level.displayName

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(PhoenixSegmentShape)
                            .background(phoenixSegmentFill(isSelected))
                            .selectable(
                                selected = isSelected,
                                role = Role.RadioButton,
                                onClick = { onLevelChange(level) },
                            )
                            .semantics { contentDescription = levelName }
                            .heightIn(min = 48.dp)
                            .padding(vertical = Spacing.small),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = levelName,
                            modifier = Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                }
            }
        }
    }
}
