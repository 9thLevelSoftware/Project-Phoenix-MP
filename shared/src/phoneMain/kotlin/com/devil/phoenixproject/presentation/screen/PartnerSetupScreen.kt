package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.repository.UserProfile
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.presentation.components.ProfileAvatar
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*

internal const val PARTNER_SETUP_ROUTE = "partner-setup"

private enum class Participant { First, Second }

/** The only callback leaving this preview is navigation. All draft state dies with composition. */
@Composable
internal fun PartnerSetupScreen(
    first: UserProfile?,
    profiles: List<UserProfile>,
    connection: ConnectionState,
    onExit: () -> Unit,
) {
    val localFirst = profiles.firstOrNull { it.id == first?.id }
    var secondId by remember(localFirst?.id) { mutableStateOf<String?>(null) }
    var guest by remember(localFirst?.id) { mutableStateOf(false) }
    var automatic by remember { mutableStateOf(true) }
    val second = profiles.firstOrNull { it.id == secondId && it.id != localFirst?.id }
    val secondName = if (guest) stringResource(Res.string.partner_guest) else second?.name
    val valid = localFirst != null && secondName != null
    var owner by remember(localFirst?.id, second?.id, guest) { mutableStateOf<Participant?>(null) }
    var reversed by remember(localFirst?.id, second?.id, guest) { mutableStateOf(false) }
    var reviewed by remember(localFirst?.id, second?.id, guest) { mutableStateOf<Participant?>(null) }
    val reviewing = reviewed != null && valid
    val firstLabel = localFirst?.let { stringResource(Res.string.partner_first_named, it.name) }
    val secondLabel = secondName?.let { stringResource(Res.string.partner_second_named, it) }
    val unassigned = stringResource(Res.string.partner_unassigned)
    val order = if (localFirst != null && secondName != null) stringResource(
        Res.string.partner_order_named, if (reversed) secondName else localFirst.name,
        if (reversed) localFirst.name else secondName,
    ) else null

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            key(reviewing) {
                Column(
                    Modifier.weight(1f).widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(stringResource(Res.string.partner_kicker), style = MaterialTheme.typography.labelLarge)
                    Text(stringResource(if (reviewing) Res.string.partner_review_title else Res.string.partner_title),
                        Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SectionTitle(stringResource(Res.string.partner_machine_unknown))
                            Text(stringResource(Res.string.partner_limit))
                            if (connection is ConnectionState.Connected) Text(stringResource(Res.string.partner_connected, connection.deviceName))
                        }
                    }
                    if (reviewing && localFirst != null && secondName != null) {
                        val isSecond = reviewed == Participant.Second
                        val name = if (isSecond) secondName else localFirst.name
                        SectionTitle(stringResource(Res.string.partner_selected))
                        val colors = MaterialTheme.colorScheme
                        Surface(color = if (isSecond) colors.secondaryContainer else colors.primaryContainer,
                            contentColor = if (isSecond) colors.onSecondaryContainer else colors.onPrimaryContainer,
                            shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(if (isSecond) secondLabel.orEmpty() else firstLabel.orEmpty(), style = MaterialTheme.typography.titleLarge)
                                Text(stringResource(if (isSecond) Res.string.partner_sample_second else Res.string.partner_sample_first))
                                Text(if (isSecond && guest) stringResource(Res.string.partner_no_save) else stringResource(Res.string.partner_history, name))
                            }
                        }
                        Text(stringResource(Res.string.partner_owner_review, when (owner) {
                            Participant.First -> firstLabel.orEmpty()
                            Participant.Second -> secondLabel.orEmpty()
                            null -> unassigned
                        }))
                        Text(stringResource(if (automatic) Res.string.partner_auto else Res.string.partner_manual))
                        Text(order.orEmpty())
                        val other = if (isSecond) Participant.First else Participant.Second
                        OutlinedButton(onClick = { reviewed = other }) {
                            Text(stringResource(Res.string.partner_review_named, if (isSecond) localFirst.name else secondName))
                        }
                        key(reviewed) {
                            PreviewDemos(automatic, onNext = { reviewed = other }, onDropout = {
                                // End the sample pair; do not promote a guest or change the active profile.
                                reviewed = null; secondId = null; guest = false
                            })
                        }
                    } else {
                        Text(stringResource(Res.string.partner_intro))
                        SectionTitle(stringResource(Res.string.partner_first))
                        if (localFirst != null) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                ProfileAvatar(localFirst, size = 32.dp)
                                Text(localFirst.name)
                            }
                        } else Text(stringResource(Res.string.partner_missing))
                        SectionTitle(stringResource(Res.string.partner_second))
                        Column(Modifier.selectableGroup()) {
                            profiles.filter { it.id != localFirst?.id }.forEach { profile ->
                                SetupChoice(profile.name, !guest && secondId == profile.id, profile) { guest = false; secondId = profile.id }
                            }
                            SetupChoice(stringResource(Res.string.partner_guest), guest) { secondId = null; guest = true }
                        }
                        if (guest) Text(stringResource(Res.string.partner_no_save))
                        if (order != null) {
                            SectionTitle(order)
                            OutlinedButton(onClick = { reversed = !reversed }) { Text(stringResource(Res.string.partner_reverse)) }
                        }
                        SectionTitle(stringResource(Res.string.partner_turns))
                        Column(Modifier.selectableGroup()) {
                            SetupChoice(stringResource(Res.string.partner_auto), automatic) { automatic = true }
                            SetupChoice(stringResource(Res.string.partner_manual), !automatic) { automatic = false }
                        }
                        Text(stringResource(Res.string.partner_selection_hint))
                        SectionTitle(stringResource(Res.string.partner_strap))
                        Column(Modifier.selectableGroup()) {
                            SetupChoice(unassigned, owner == null) { owner = null }
                            if (firstLabel != null) SetupChoice(firstLabel, owner == Participant.First) { owner = Participant.First }
                            if (secondLabel != null) SetupChoice(secondLabel, owner == Participant.Second) { owner = Participant.Second }
                        }
                    }
                    TextButton(onClick = onExit) { Text(stringResource(Res.string.partner_exit)) }
                }
            }
            Button(onClick = { reviewed = if (reviewing) null else if (reversed) Participant.Second else Participant.First },
                enabled = valid, modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(vertical = 8.dp)) {
                Text(stringResource(if (reviewing) Res.string.partner_edit else Res.string.partner_review))
            }
        }
    }
}

@Composable
private fun PreviewDemos(automatic: Boolean, onNext: () -> Unit, onDropout: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var timer by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<StringResource?>(null) }
    TextButton(onClick = { expanded = !expanded; timer = false; message = null }) {
        Text(stringResource(if (expanded) Res.string.partner_demo_hide else Res.string.partner_demos))
    }
    if (expanded) {
        // Cancel on exit, edit, changing the reviewed participant, or closing the demo.
        LaunchedEffect(timer) {
            if (timer) {
                delay(3000L)
                timer = false
                if (automatic) onNext() else message = Res.string.partner_timer_manual
            }
        }
        OutlinedButton(onClick = onNext) { Text(stringResource(Res.string.partner_skip)) }
        OutlinedButton(onClick = { timer = false; message = Res.string.partner_repeated }) { Text(stringResource(Res.string.partner_repeat)) }
        OutlinedButton(onClick = { timer = true; message = Res.string.partner_timer_pending }, enabled = !timer) { Text(stringResource(Res.string.partner_timer)) }
        OutlinedButton(onClick = onDropout) { Text(stringResource(Res.string.partner_dropout)) }
        message?.let { Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    }
}

@Composable
private fun SectionTitle(text: String) = Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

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
