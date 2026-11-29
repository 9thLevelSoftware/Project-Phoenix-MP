package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.repository.UserProfile
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.presentation.components.ProfileAvatar
import com.devil.phoenixproject.ui.theme.screenBackgroundBrush
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*

internal const val PARTNER_SETUP_ROUTE = "partner-setup"

private enum class StrapOwner { Unassigned, First, Second }

/** Read-only setup. The draft (including guest identity) never leaves composition. */
@Composable
internal fun PartnerSetupScreen(
    first: UserProfile?,
    profiles: List<UserProfile>,
    connection: ConnectionState,
    onExit: () -> Unit,
) {
    var secondId by remember { mutableStateOf<String?>(null) }
    var guest by remember { mutableStateOf(false) }
    var automatic by remember { mutableStateOf(true) }
    val second = profiles.firstOrNull { it.id == secondId && it.id != first?.id }
    val firstAvailable = first != null && profiles.any { it.id == first.id }
    val valid = firstAvailable && (guest || second != null)
    var owner by remember(first?.id, second?.id, guest) { mutableStateOf(StrapOwner.Unassigned) }
    var reviewing by remember(valid) { mutableStateOf(false) }
    val guestLabel = stringResource(Res.string.partner_guest)
    val secondName = if (guest) guestLabel else second?.name
    val turnMode = stringResource(if (automatic) Res.string.partner_auto else Res.string.partner_manual)
    val firstLabel = first?.let { stringResource(Res.string.partner_first_named, it.name) }
    val secondLabel = secondName?.let { stringResource(Res.string.partner_second_named, it) }
    val unassigned = stringResource(Res.string.partner_unassigned)

    Column(
        Modifier.fillMaxSize().background(screenBackgroundBrush()).padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        key(reviewing) {
            Column(
                Modifier.weight(1f).widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(Res.string.partner_kicker), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(stringResource(if (reviewing) Res.string.partner_review else Res.string.partner_title),
                    Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                if (!reviewing) Text(stringResource(Res.string.partner_intro))
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionTitle(stringResource(Res.string.partner_first))
                        if (first != null && firstAvailable) {
                            ProfileIdentity(first)
                            Text(stringResource(Res.string.partner_history, first.name))
                        } else Text(stringResource(Res.string.partner_missing))
                        HorizontalDivider()
                        SectionTitle(stringResource(Res.string.partner_second))
                        if (!reviewing) {
                            Column(Modifier.selectableGroup()) {
                                profiles.filter { it.id != first?.id }.forEach { profile ->
                                    SetupChoice(profile.name, !guest && secondId == profile.id, profile) {
                                        guest = false
                                        secondId = profile.id
                                    }
                                }
                                SetupChoice(guestLabel, guest) { secondId = null; guest = true }
                            }
                        } else if (second != null) ProfileIdentity(second) else Text(guestLabel)
                        if (guest) Text(stringResource(Res.string.partner_no_save))
                        else if (second != null) Text(stringResource(Res.string.partner_history, second.name))
                    }
                }
                SectionTitle(stringResource(Res.string.partner_turns))
                if (reviewing) Text(turnMode) else Column(Modifier.selectableGroup()) {
                    SetupChoice(stringResource(Res.string.partner_auto), automatic) { automatic = true }
                    SetupChoice(stringResource(Res.string.partner_manual), !automatic) { automatic = false }
                }
                Text(stringResource(Res.string.partner_selection_hint))
                SectionTitle(stringResource(Res.string.partner_strap))
                if (reviewing) {
                    Text(when (owner) {
                        StrapOwner.First -> firstLabel ?: unassigned
                        StrapOwner.Second -> secondLabel ?: unassigned
                        StrapOwner.Unassigned -> unassigned
                    })
                } else Column(Modifier.selectableGroup()) {
                    SetupChoice(unassigned, owner == StrapOwner.Unassigned) { owner = StrapOwner.Unassigned }
                    if (firstAvailable && firstLabel != null) SetupChoice(firstLabel, owner == StrapOwner.First) { owner = StrapOwner.First }
                    if (secondLabel != null) SetupChoice(secondLabel, owner == StrapOwner.Second) { owner = StrapOwner.Second }
                }
                if (reviewing) {
                    SectionTitle(stringResource(Res.string.partner_trainer))
                    Text(when (connection) {
                        is ConnectionState.Connected -> stringResource(Res.string.partner_connected, connection.deviceName)
                        ConnectionState.Disconnected -> stringResource(Res.string.partner_disconnected)
                        ConnectionState.Scanning -> stringResource(Res.string.partner_scanning)
                        ConnectionState.Connecting -> stringResource(Res.string.connecting)
                        is ConnectionState.Error -> stringResource(Res.string.connection_failed)
                    })
                    Text(stringResource(Res.string.partner_machine_unknown))
                    Text(stringResource(Res.string.partner_limit))
                }
                TextButton(onClick = onExit) { Text(stringResource(Res.string.partner_exit)) }
            }
        }
        Button(onClick = { reviewing = !reviewing }, enabled = valid,
            modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(vertical = 8.dp)) {
            Text(stringResource(if (reviewing) Res.string.partner_edit else Res.string.partner_review))
        }
    }
}

@Composable
private fun SectionTitle(text: String) = Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@Composable
private fun ProfileIdentity(profile: UserProfile) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        ProfileAvatar(profile, size = 32.dp)
        Text(profile.name)
    }
}

@Composable
private fun SetupChoice(text: String, selected: Boolean, profile: UserProfile? = null, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onSelect).heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null)
        if (profile != null) ProfileAvatar(profile, size = 32.dp)
        Text(text)
    }
}
