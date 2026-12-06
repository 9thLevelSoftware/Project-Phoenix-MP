package com.devil.phoenixproject.presentation.components

import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.repository.UserProfile
import com.devil.phoenixproject.presentation.util.TestTags
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.add_profile
import projectphoenix.shared.generated.resources.profiles_title

internal fun canDismissProfileSwitcher(switchingInFlight: Boolean): Boolean =
    !switchingInFlight

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSwitcherSheet(
    profiles: List<UserProfile>,
    activeProfileId: String?,
    switchingInFlight: Boolean,
    switchingTargetProfileId: String?,
    errorMessage: String?,
    onSelectProfile: (UserProfile) -> Unit,
    onAddProfile: () -> Unit,
    onDismiss: () -> Unit,
) {
    val currentSwitchingInFlight by rememberUpdatedState(switchingInFlight)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { targetValue ->
            targetValue != SheetValue.Hidden ||
                canDismissProfileSwitcher(currentSwitchingInFlight)
        },
    )

    ModalBottomSheet(
        onDismissRequest = {
            if (canDismissProfileSwitcher(currentSwitchingInFlight)) onDismiss()
        },
        sheetState = sheetState,
        sheetGesturesEnabled = !switchingInFlight,
        modifier = Modifier.testTag(TestTags.PROFILE_SWITCHER_SHEET),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        ProfileSwitcherContent(
            profiles = profiles,
            activeProfileId = activeProfileId,
            switchingInFlight = switchingInFlight,
            switchingTargetProfileId = switchingTargetProfileId,
            errorMessage = errorMessage,
            onSelectProfile = onSelectProfile,
            onAddProfile = onAddProfile,
        )
    }
}

/** The switcher sheet's title, profile rows and add row. */
@Composable
internal fun ProfileSwitcherContent(
    profiles: List<UserProfile>,
    activeProfileId: String?,
    switchingInFlight: Boolean,
    switchingTargetProfileId: String?,
    errorMessage: String?,
    onSelectProfile: (UserProfile) -> Unit,
    onAddProfile: () -> Unit,
) {
    val sides = PhoenixScreenDefaults.HorizontalPadding
    Column {
        Text(
            text = stringResource(Res.string.profiles_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = sides, vertical = 8.dp),
        )
        errorMessage?.let { message ->
            Text(
                text = message,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .padding(horizontal = sides, vertical = 4.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            contentPadding = PaddingValues(start = sides, end = sides, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
        ) {
            items(
                items = profiles,
                key = UserProfile::id,
            ) { profile ->
                ProfileListItem(
                    profile = profile,
                    isActive = profile.id == activeProfileId,
                    enabled = !switchingInFlight,
                    switching = profile.id == switchingTargetProfileId,
                    onClick = { onSelectProfile(profile) },
                )
            }
            item {
                PhoenixRowSurface(
                    modifier = Modifier
                        .alpha(if (switchingInFlight) 0.38f else 1f)
                        .testTag(TestTags.ACTION_ADD_PROFILE)
                        .semantics { role = Role.Button },
                    onClick = onAddProfile,
                    enabled = !switchingInFlight,
                ) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(Res.string.add_profile),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}
