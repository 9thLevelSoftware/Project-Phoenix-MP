package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.devil.phoenixproject.data.repository.UserProfile
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.action_add
import projectphoenix.shared.generated.resources.action_cancel
import projectphoenix.shared.generated.resources.action_save
import projectphoenix.shared.generated.resources.action_retry
import projectphoenix.shared.generated.resources.add_profile
import projectphoenix.shared.generated.resources.cd_select_profile_color
import projectphoenix.shared.generated.resources.choose_color
import projectphoenix.shared.generated.resources.color_amber
import projectphoenix.shared.generated.resources.color_blue
import projectphoenix.shared.generated.resources.color_cyan
import projectphoenix.shared.generated.resources.color_green
import projectphoenix.shared.generated.resources.color_orange
import projectphoenix.shared.generated.resources.color_pink
import projectphoenix.shared.generated.resources.color_purple
import projectphoenix.shared.generated.resources.color_red
import projectphoenix.shared.generated.resources.delete_profile
import projectphoenix.shared.generated.resources.edit_profile
import projectphoenix.shared.generated.resources.label_name
import projectphoenix.shared.generated.resources.profile_delete_merge_action
import projectphoenix.shared.generated.resources.profile_delete_permanent_action
import projectphoenix.shared.generated.resources.profile_delete_permanent_message
import projectphoenix.shared.generated.resources.profile_delete_reassign_message
import projectphoenix.shared.generated.resources.profile_recovery_message
import projectphoenix.shared.generated.resources.profile_recovery_title

@Composable
fun ProfileAddDialog(
    existingProfileCount: Int,
    isSubmitting: Boolean,
    errorMessage: String?,
    onConfirm: (name: String, colorIndex: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var selectedColorIndex by remember(existingProfileCount) {
        mutableIntStateOf(suggestedProfileColorIndex(existingProfileCount))
    }

    ProfileIdentityDialog(
        title = stringResource(Res.string.add_profile),
        name = name,
        selectedColorIndex = selectedColorIndex,
        isSubmitting = isSubmitting,
        errorMessage = errorMessage,
        confirmLabel = stringResource(Res.string.action_add),
        onNameChange = { name = it },
        onColorSelected = { selectedColorIndex = it },
        onConfirm = {
            onConfirm(name.trim(), normalizedProfileColorIndex(selectedColorIndex))
        },
        onDismiss = onDismiss,
    )
}

@Composable
fun ProfileEditDialog(
    profile: UserProfile,
    isSubmitting: Boolean,
    onConfirm: (name: String, colorIndex: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(profile.id) { mutableStateOf(profile.name) }
    var selectedColorIndex by remember(profile.id) {
        mutableIntStateOf(normalizedProfileColorIndex(profile.colorIndex))
    }

    ProfileIdentityDialog(
        title = stringResource(Res.string.edit_profile),
        name = name,
        selectedColorIndex = selectedColorIndex,
        isSubmitting = isSubmitting,
        errorMessage = null,
        confirmLabel = stringResource(Res.string.action_save),
        onNameChange = { name = it },
        onColorSelected = { selectedColorIndex = it },
        onConfirm = {
            onConfirm(name.trim(), normalizedProfileColorIndex(selectedColorIndex))
        },
        onDismiss = onDismiss,
    )
}

@Composable
fun ProfileDeleteDialog(
    profile: UserProfile,
    isSubmitting: Boolean,
    onConfirm: () -> Unit,
    onDeletePermanently: () -> Unit,
    onDismiss: () -> Unit,
) {
    require(canDeleteProfile(profile)) {
        "Only the active non-default profile may be deleted from Profile"
    }

    PhoenixModalDialogFrame(
        title = stringResource(Res.string.delete_profile),
        onDismiss = {
            if (!isSubmitting) onDismiss()
        },
        dismissOnClickOutside = !isSubmitting,
        actions = {
            PhoenixDialogButton(
                label = stringResource(Res.string.action_cancel),
                onClick = onDismiss,
                enabled = !isSubmitting,
                modifier = Modifier.weight(1f),
                style = PhoenixDialogButtonStyle.Secondary,
            )
        },
    ) {
        Text(
            text = stringResource(
                Res.string.profile_delete_reassign_message,
                profile.name,
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = stringResource(
                Res.string.profile_delete_permanent_message,
                profile.name,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // The reassign option is the only filled block, so permanent delete cannot be mistaken for it.
        PhoenixDialogButton(
            label = stringResource(Res.string.profile_delete_merge_action),
            onClick = onConfirm,
            enabled = !isSubmitting,
            modifier = Modifier.fillMaxWidth(),
        )
        PhoenixDialogButton(
            label = stringResource(Res.string.profile_delete_permanent_action),
            onClick = onDeletePermanently,
            enabled = !isSubmitting,
            modifier = Modifier.fillMaxWidth(),
            style = PhoenixDialogButtonStyle.Secondary,
        )
    }
}

@Composable
fun ProfileRecoveryDialog(
    isRetrying: Boolean,
    errorMessage: String?,
    onRetry: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
        title = { Text(stringResource(Res.string.profile_recovery_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(Res.string.profile_recovery_message))
                errorMessage?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics {
                            liveRegion = LiveRegionMode.Polite
                        },
                    )
                }
            }
        },
        confirmButton = {
            PhoenixDialogButton(
                label = stringResource(Res.string.action_retry),
                onClick = onRetry,
                enabled = !isRetrying,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
    )
}

@Composable
private fun ProfileIdentityDialog(
    title: String,
    name: String,
    selectedColorIndex: Int,
    isSubmitting: Boolean,
    errorMessage: String?,
    confirmLabel: String,
    onNameChange: (String) -> Unit,
    onColorSelected: (Int) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val trimmedName = name.trim()
    PhoenixModalDialogFrame(
        title = title,
        onDismiss = {
            if (!isSubmitting) onDismiss()
        },
        dismissOnClickOutside = !isSubmitting,
        actions = {
            PhoenixDialogActions(
                confirmLabel = confirmLabel,
                onConfirm = onConfirm,
                modifier = Modifier.weight(1f),
                dismissLabel = stringResource(Res.string.action_cancel),
                onDismiss = onDismiss,
                confirmEnabled = trimmedName.isNotEmpty() && !isSubmitting,
                dismissEnabled = !isSubmitting,
            )
        },
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = onNameChange,
            enabled = !isSubmitting,
            label = { Text(stringResource(Res.string.label_name)) },
            singleLine = true,
            shape = PhoenixActionShape,
            colors = phoenixTextFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        errorMessage?.let { message ->
            Text(
                text = message,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics {
                    liveRegion = LiveRegionMode.Polite
                },
            )
        }
        Text(
            text = stringResource(Res.string.choose_color),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        ProfileColorSelector(
            selectedColorIndex = selectedColorIndex,
            enabled = !isSubmitting,
            onColorSelected = onColorSelected,
        )
    }
}

@Composable
private fun ProfileColorSelector(
    selectedColorIndex: Int,
    enabled: Boolean,
    onColorSelected: (Int) -> Unit,
) {
    val colorNames = listOf(
        stringResource(Res.string.color_blue),
        stringResource(Res.string.color_green),
        stringResource(Res.string.color_amber),
        stringResource(Res.string.color_red),
        stringResource(Res.string.color_purple),
        stringResource(Res.string.color_pink),
        stringResource(Res.string.color_cyan),
        stringResource(Res.string.color_orange),
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ProfileColors.indices.chunked(4).forEach { indices ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                indices.forEach { index ->
                    val color = ProfileColors[index]
                    val selected = normalizedProfileColorIndex(selectedColorIndex) == index
                    val description = stringResource(
                        Res.string.cd_select_profile_color,
                        colorNames[index],
                    )
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .selectable(
                                selected = selected,
                                enabled = enabled,
                                role = Role.RadioButton,
                                onClick = { onColorSelected(index) },
                            )
                            .semantics { contentDescription = description },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .background(color, CircleShape)
                                .then(
                                    if (selected) {
                                        Modifier.border(
                                            width = 2.dp,
                                            color = profileInitialsColor(color),
                                            shape = CircleShape,
                                        )
                                    } else {
                                        Modifier
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = profileInitialsColor(color),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
