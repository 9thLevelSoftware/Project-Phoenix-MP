package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.Icons
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.preferences.CustomEquipmentContract
import com.devil.phoenixproject.data.preferences.CustomEquipmentEdit
import com.devil.phoenixproject.data.preferences.ProfilePreferencesValidator
import com.devil.phoenixproject.data.repository.StaleProfileContextException
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.domain.model.CustomEquipmentItem
import com.devil.phoenixproject.domain.model.CustomEquipmentPreferences
import com.devil.phoenixproject.presentation.components.customCableEquipmentOptions
import com.devil.phoenixproject.presentation.components.DestructiveConfirmDialog
import com.devil.phoenixproject.presentation.components.PhoenixActionShape
import com.devil.phoenixproject.presentation.components.PhoenixButton
import com.devil.phoenixproject.presentation.components.PhoenixButtonStyle
import com.devil.phoenixproject.presentation.components.PhoenixModalDialogFrame
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixSectionTitle
import com.devil.phoenixproject.presentation.components.phoenixTextFieldColors
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.presentation.viewmodel.MainViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.action_add
import projectphoenix.shared.generated.resources.action_cancel
import projectphoenix.shared.generated.resources.action_save
import projectphoenix.shared.generated.resources.custom_equipment_add_hint
import projectphoenix.shared.generated.resources.custom_equipment_description
import projectphoenix.shared.generated.resources.custom_equipment_empty
import projectphoenix.shared.generated.resources.custom_equipment_error_comma
import projectphoenix.shared.generated.resources.custom_equipment_error_control
import projectphoenix.shared.generated.resources.custom_equipment_error_duplicate
import projectphoenix.shared.generated.resources.custom_equipment_error_empty
import projectphoenix.shared.generated.resources.custom_equipment_error_generic
import projectphoenix.shared.generated.resources.custom_equipment_error_limit
import projectphoenix.shared.generated.resources.custom_equipment_error_reserved
import projectphoenix.shared.generated.resources.custom_equipment_error_too_long
import projectphoenix.shared.generated.resources.custom_equipment_official_body
import projectphoenix.shared.generated.resources.custom_equipment_official_title
import projectphoenix.shared.generated.resources.custom_equipment_remove
import projectphoenix.shared.generated.resources.custom_equipment_remove_message
import projectphoenix.shared.generated.resources.custom_equipment_remove_title
import projectphoenix.shared.generated.resources.custom_equipment_rename
import projectphoenix.shared.generated.resources.custom_equipment_rename_message
import projectphoenix.shared.generated.resources.custom_equipment_rename_title
import projectphoenix.shared.generated.resources.custom_equipment_title
import projectphoenix.shared.generated.resources.custom_equipment_your_title
import projectphoenix.shared.generated.resources.Res

/**
 * Issue #1227: profile-scoped custom equipment management (prototype images 2-5, 8).
 *
 * Contract:
 * - Every add/rename/delete runs the shared [ProfilePreferencesValidator] rule set and writes
 *   through [MainViewModel.editCustomEquipment], which applies the edit to the latest stored
 *   list; this composable never touches SQL and never writes back a list it rendered earlier.
 * - Identity is mint-once (signoff B1): rename changes the label only, never the token or
 *   createdAt; remove is non-destructive (signoff B2) — exercises keep a readable humanized
 *   name and the entry simply stops being a filter/dropdown option.
 * - An in-flight edit is bound to the profile that was active when it began (signoff B3):
 *   after a profile switch the edit is cancelled, never applied to the new profile.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomEquipmentScreen(viewModel: MainViewModel) {
    val customEquipment by viewModel.customEquipment.collectAsState()
    val activeProfileId by viewModel.activeProfileId.collectAsState()
    val title = stringResource(Res.string.custom_equipment_title)
    val scope = rememberCoroutineScope()

    LaunchedEffect(title) {
        viewModel.updateTopBarTitle(title)
    }

    var newName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<CustomEquipmentItem?>(null) }
    var removeTarget by remember { mutableStateOf<CustomEquipmentItem?>(null) }
    // Signoff B3: the edit is bound to this profile and cancelled if it changes mid-edit.
    var editOriginProfileId by remember { mutableStateOf<String?>(null) }
    var writeFailed by remember { mutableStateOf(false) }

    val items = customEquipment.items

    fun applyEdit(edit: CustomEquipmentEdit) {
        val profileId = editOriginProfileId ?: activeProfileId
        if (profileId != activeProfileId) return
        writeFailed = false
        scope.launch {
            try {
                viewModel.editCustomEquipment(profileId, edit)
            } catch (e: CancellationException) {
                throw e
            } catch (_: StaleProfileContextException) {
                // Profile switched between edit start and write: reject, never re-target.
            } catch (e: Exception) {
                // Profile still switching, or the stored list changed so the edit no longer
                // validates (a synced duplicate): nothing was written.
                Logger.w(e) { "Custom equipment edit was not saved" }
                writeFailed = true
            }
        }
    }

    CustomEquipmentContent(
        customEquipment = customEquipment,
        newName = newName,
        onNewNameChange = { newName = it },
        writeFailed = writeFailed,
        onAdd = { label, createdAt ->
            editOriginProfileId = activeProfileId
            applyEdit(CustomEquipmentEdit.Add(label, createdAt))
            newName = ""
        },
        onRename = { item ->
            editOriginProfileId = activeProfileId
            renameTarget = item
        },
        onRemove = { item ->
            editOriginProfileId = activeProfileId
            removeTarget = item
        },
    )

    renameTarget?.let { target ->
        var editedLabel by remember(target) { mutableStateOf(target.label) }
        val trialDocument = customEquipment.copy(
            items = items.map { item ->
                if (item.token == target.token) item.copy(label = editedLabel.trim()) else item
            },
        )
        val blockedReason = rejectionMessage(trialDocument)
        PhoenixModalDialogFrame(
            title = stringResource(Res.string.custom_equipment_rename_title),
            onDismiss = { renameTarget = null },
            confirmLabel = stringResource(Res.string.action_save),
            onConfirm = {
                // Mint-once identity (B1): only the label moves; token and createdAt
                // are preserved exactly as stored.
                applyEdit(CustomEquipmentEdit.Rename(target.token, editedLabel))
                renameTarget = null
            },
            dismissLabel = stringResource(Res.string.action_cancel),
            confirmEnabled = blockedReason == null,
        ) {
            OutlinedTextField(
                value = editedLabel,
                onValueChange = { editedLabel = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(Res.string.custom_equipment_add_hint)) },
                singleLine = true,
                isError = blockedReason != null,
            )
            if (blockedReason != null) {
                Text(
                    text = blockedReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Text(
                text = stringResource(Res.string.custom_equipment_rename_message),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    removeTarget?.let { target ->
        DestructiveConfirmDialog(
            title = stringResource(Res.string.custom_equipment_remove_title),
            message = stringResource(Res.string.custom_equipment_remove_message),
            confirmText = stringResource(Res.string.custom_equipment_remove),
            onConfirm = {
                // Non-destructive removal (B2): no exercise row is touched; the
                // leftover U_ token humanizes its slug for display.
                applyEdit(CustomEquipmentEdit.Remove(target.token))
                removeTarget = null
            },
            onDismiss = { removeTarget = null },
            icon = Icons.Default.Delete,
        )
    }
}

@Composable
internal fun CustomEquipmentContent(
    customEquipment: CustomEquipmentPreferences,
    newName: String,
    onNewNameChange: (String) -> Unit,
    writeFailed: Boolean,
    onAdd: (label: String, createdAt: Long) -> Unit,
    onRename: (CustomEquipmentItem) -> Unit,
    onRemove: (CustomEquipmentItem) -> Unit,
) {
    val items = customEquipment.items
    val atItemCap = items.size >= CustomEquipmentContract.MAX_ITEMS

        // Add row: the Add button stays disabled until the shared validator accepts the
        // candidate document, with a plain-language rejection reason underneath.
        val trimmedName = newName.trim()
        val trialItem = CustomEquipmentContract.tokenFor(trimmedName)?.let { token ->
            CustomEquipmentItem(
                token = token,
                label = trimmedName,
                createdAt = currentTimeMillis(),
            )
        }
        val trialDocument = trialItem
            ?.let { customEquipment.copy(items = items + it) }
            ?: customEquipment
        val addBlockedReason = if (trimmedName.isEmpty()) {
            null
        } else {
            rejectionMessage(trialDocument)
        }

    val rejection = when {
        trimmedName.isNotEmpty() && addBlockedReason != null -> addBlockedReason
        writeFailed -> stringResource(Res.string.custom_equipment_error_generic)
        else -> null
    }
    val canAdd = trialItem != null && addBlockedReason == null && !atItemCap
    val add = {
        if (trialItem != null && ProfilePreferencesValidator.customEquipment(trialDocument).isEmpty()) {
            onAdd(trialItem.label, trialItem.createdAt)
        }
    }

    PhoenixScreenBackground {
        Column(
            modifier = Modifier
                .widthIn(max = PhoenixScreenDefaults.MaxContentWidth)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(PhoenixScreenDefaults.ContentPadding)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing),
        ) {
            PhoenixMutedText(stringResource(Res.string.custom_equipment_description))

            // Add row: the Add button stays disabled until the shared validator accepts the
            // candidate document, with a plain-language rejection reason underneath.
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val field: @Composable (Modifier) -> Unit = { modifier ->
                    OutlinedTextField(
                        value = newName,
                        onValueChange = onNewNameChange,
                        enabled = !atItemCap,
                        modifier = modifier.heightIn(min = 56.dp),
                        shape = PhoenixActionShape,
                        colors = phoenixTextFieldColors(),
                        label = { Text(stringResource(Res.string.custom_equipment_add_hint)) },
                        singleLine = true,
                        isError = trimmedName.isNotEmpty() && addBlockedReason != null,
                    )
                }
                val button: @Composable (Modifier) -> Unit = { modifier ->
                    PhoenixButton(
                        label = stringResource(Res.string.action_add),
                        onClick = add,
                        modifier = modifier,
                        style = PhoenixButtonStyle.Primary,
                        icon = Icons.Default.Add,
                        enabled = canAdd,
                        height = 56.dp,
                    )
                }
                if (isCompactAccessibilityLayout()) {
                    field(Modifier.fillMaxWidth())
                    button(Modifier.fillMaxWidth())
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
                        field(Modifier.weight(1f))
                        // The field reserves 8dp above its outline for the floating label.
                        button(Modifier.padding(top = 8.dp))
                    }
                }
                if (rejection != null) {
                    Text(
                        text = rejection,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                // The count carries the cap rule, so users see why adding is blocked.
                Text(
                    text = "${items.size}/${CustomEquipmentContract.MAX_ITEMS} • " +
                        stringResource(Res.string.custom_equipment_error_limit),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (atItemCap) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            Column {
                PhoenixSectionTitle(stringResource(Res.string.custom_equipment_your_title))
                if (items.isEmpty()) {
                    PhoenixMutedText(stringResource(Res.string.custom_equipment_empty))
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
                        items.forEach { item ->
                            CustomEquipmentRow(item, onRename = { onRename(item) }, onRemove = { onRemove(item) })
                        }
                    }
                }
            }

            // Read-only explanation: the official vocabulary is frozen (signoff B9).
            Column {
                PhoenixSectionTitle(stringResource(Res.string.custom_equipment_official_title))
                Text(
                    text = customCableEquipmentOptions().joinToString(" • ") { (_, label) -> label },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                PhoenixMutedText(stringResource(Res.string.custom_equipment_official_body))
            }
        }
    }
}

@Composable
private fun CustomEquipmentRow(item: CustomEquipmentItem, onRename: () -> Unit, onRemove: () -> Unit) {
    PhoenixRowSurface {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = item.label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            val tint = MaterialTheme.colorScheme.onSurfaceVariant
            IconButton(onClick = onRename, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Default.Edit,
                    contentDescription = stringResource(Res.string.custom_equipment_rename),
                    tint = tint,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(onClick = onRemove, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = stringResource(Res.string.custom_equipment_remove),
                    tint = tint,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/**
 * Issue #1227: the shared validator's first reason key rendered as a plain-language message,
 * or null when the candidate document is valid. One rule set, one message mapping.
 */
@Composable
private fun rejectionMessage(candidate: CustomEquipmentPreferences): String? {
    val first = ProfilePreferencesValidator.customEquipment(candidate).firstOrNull() ?: return null
    val resource = when (first) {
        "emptySlug" -> Res.string.custom_equipment_error_empty
        "labelTooLong" -> Res.string.custom_equipment_error_too_long
        "labelHasComma" -> Res.string.custom_equipment_error_comma
        "labelHasControlCharacter" -> Res.string.custom_equipment_error_control
        "labelReserved" -> Res.string.custom_equipment_error_reserved
        "labelDuplicate" -> Res.string.custom_equipment_error_duplicate
        "tokenDuplicate" -> Res.string.custom_equipment_error_duplicate
        "tooManyItems" -> Res.string.custom_equipment_error_limit
        else -> Res.string.custom_equipment_error_generic
    }
    return stringResource(resource)
}
