package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.CharacterClass
import com.devil.phoenixproject.domain.model.RpgAttribute
import com.devil.phoenixproject.domain.model.RpgProfile
import com.devil.phoenixproject.ui.theme.Spacing
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.rpg_no_data_yet

/**
 * RPG Attribute Card -- shows character class header and five attribute bars (0-100).
 * Displayed on BadgesScreen.
 */
@Composable
fun RpgAttributeCard(profile: RpgProfile, modifier: Modifier = Modifier) {
    // M13: Show a friendly empty state for zero-workout users instead of a card
    // with all-zero attribute bars, which is confusing and uninformative.
    if (profile == RpgProfile.EMPTY) {
        PhoenixFlatCard(modifier = modifier) {
            Text(
                text = stringResource(Res.string.rpg_no_data_yet),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Spacing.small),
            )
        }
        return
    }

    PhoenixFlatCard(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Header: icon + class name + description
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionHeaderIconBadge(
                imageVector = getCharacterClassIcon(profile.characterClass),
                contentDescription = profile.characterClass.displayName,
                modifier = Modifier.clip(CircleShape),
                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                contentColor = MaterialTheme.colorScheme.primary,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = profile.characterClass.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = profile.characterClass.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Five attribute bars
        RpgAttribute.entries.forEach { attribute ->
            val value = when (attribute) {
                RpgAttribute.STRENGTH -> profile.strength
                RpgAttribute.POWER -> profile.power
                RpgAttribute.STAMINA -> profile.stamina
                RpgAttribute.CONSISTENCY -> profile.consistency
                RpgAttribute.MASTERY -> profile.mastery
            }
            AttributeBar(name = attribute.displayName, value = value)
        }
    }
}

@Composable
private fun AttributeBar(name: String, value: Int, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "$value",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                softWrap = false,
                maxLines = 1,
            )
        }
        LinearProgressIndicator(
            progress = { (value / 100f).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceContainer,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    }
}

private fun getCharacterClassIcon(characterClass: CharacterClass): ImageVector = when (characterClass) {
    CharacterClass.POWERLIFTER -> Icons.Default.FitnessCenter
    CharacterClass.ATHLETE -> Icons.Default.Bolt
    CharacterClass.IRONMAN -> Icons.Default.Repeat
    CharacterClass.MONK -> Icons.Default.SelfImprovement
    CharacterClass.PHOENIX -> Icons.Default.LocalFireDepartment
}
