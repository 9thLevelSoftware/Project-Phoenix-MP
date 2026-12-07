package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.repository.UserProfile
import com.devil.phoenixproject.presentation.components.PhoenixButton
import com.devil.phoenixproject.presentation.components.PhoenixButtonStyle
import com.devil.phoenixproject.presentation.components.PhoenixDialogActions
import com.devil.phoenixproject.presentation.components.PhoenixFilterPill
import com.devil.phoenixproject.presentation.components.PhoenixGroupCard
import com.devil.phoenixproject.presentation.components.PhoenixModalDialogFrame
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixNavRow
import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixSectionTitle
import com.devil.phoenixproject.presentation.components.ProfileAvatar
import com.devil.phoenixproject.presentation.components.ProfileColors
import com.devil.phoenixproject.presentation.components.ResponsiveSegmentedSelector
import com.devil.phoenixproject.presentation.components.normalizedProfileColorIndex
import com.devil.phoenixproject.presentation.components.profileInitialsColor
import com.devil.phoenixproject.presentation.partner.PartnerParticipant
import com.devil.phoenixproject.presentation.partner.PartnerSessionController
import com.devil.phoenixproject.presentation.partner.PartnerSessionState
import com.devil.phoenixproject.presentation.partner.PartnerSetup
import com.devil.phoenixproject.presentation.partner.PartnerStrapOwner
import com.devil.phoenixproject.presentation.partner.PartnerSwapMode
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.action_cancel
import projectphoenix.shared.generated.resources.action_close
import projectphoenix.shared.generated.resources.partner_change_order
import projectphoenix.shared.generated.resources.partner_drop_out
import projectphoenix.shared.generated.resources.partner_end
import projectphoenix.shared.generated.resources.partner_extra_set
import projectphoenix.shared.generated.resources.partner_options
import projectphoenix.shared.generated.resources.partner_options_note
import projectphoenix.shared.generated.resources.partner_setup_first
import projectphoenix.shared.generated.resources.partner_setup_guest
import projectphoenix.shared.generated.resources.partner_setup_guest_note
import projectphoenix.shared.generated.resources.partner_setup_partner
import projectphoenix.shared.generated.resources.partner_setup_profile_note
import projectphoenix.shared.generated.resources.partner_setup_start
import projectphoenix.shared.generated.resources.partner_setup_strap
import projectphoenix.shared.generated.resources.partner_setup_strap_nobody
import projectphoenix.shared.generated.resources.partner_setup_strap_note
import projectphoenix.shared.generated.resources.partner_setup_subtitle
import projectphoenix.shared.generated.resources.partner_setup_swap
import projectphoenix.shared.generated.resources.partner_setup_swap_auto
import projectphoenix.shared.generated.resources.partner_setup_swap_auto_note
import projectphoenix.shared.generated.resources.partner_setup_swap_manual
import projectphoenix.shared.generated.resources.partner_setup_swap_manual_note
import projectphoenix.shared.generated.resources.partner_setup_timer
import projectphoenix.shared.generated.resources.partner_setup_timer_note
import projectphoenix.shared.generated.resources.partner_setup_timer_off
import projectphoenix.shared.generated.resources.partner_setup_timer_seconds
import projectphoenix.shared.generated.resources.partner_skip_timer
import projectphoenix.shared.generated.resources.partner_skip_turn
import projectphoenix.shared.generated.resources.partner_swap
import projectphoenix.shared.generated.resources.partner_swap_timer_status
import projectphoenix.shared.generated.resources.partner_swap_waiting
import projectphoenix.shared.generated.resources.partner_turn_guest_note
import projectphoenix.shared.generated.resources.partner_turn_next
import projectphoenix.shared.generated.resources.partner_turn_now
import projectphoenix.shared.generated.resources.partner_turn_up_next
import projectphoenix.shared.generated.resources.partner_workout_active_detail
import projectphoenix.shared.generated.resources.partner_workout_entry_detail
import projectphoenix.shared.generated.resources.partner_workout_title

/*
 * Issue #1428: partner workout UI. Two lifters share one routine and take alternating turns;
 * every turn is an ordinary set with its own calibration reps. The state and every action live
 * in PartnerSessionController; these composables only show it.
 */

/** A lifter's display name: their profile name, or "Guest". */
@Composable
internal fun partnerDisplayName(participant: PartnerParticipant): String =
    participant.name ?: stringResource(Res.string.partner_setup_guest)

/** The lifter's profile avatar in their profile colour, or a neutral person mark for a guest. */
@Composable
internal fun PartnerLifterMark(participant: PartnerParticipant, profiles: List<UserProfile>, size: Dp = 40.dp) {
    val profile = participant.profileId?.let { id -> profiles.firstOrNull { it.id == id } }
    if (profile != null) {
        ProfileAvatar(profile = profile, size = size)
        return
    }
    val profileColor = participant.colorIndex?.let { ProfileColors[normalizedProfileColorIndex(it)] }
    Surface(
        modifier = Modifier.size(size).clearAndSetSemantics { },
        shape = CircleShape,
        color = profileColor ?: MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = profileColor?.let(::profileInitialsColor) ?: MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(size * 0.55f))
        }
    }
}

/**
 * Whose turn it is: the lifter's colour mark and name, then who follows. [upNext] labels the
 * lifter as the next one (set summary, rest) rather than the one lifting now.
 */
@Composable
internal fun PartnerTurnBanner(
    state: PartnerSessionState,
    profiles: List<UserProfile>,
    modifier: Modifier = Modifier,
    upNext: Boolean = false,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val lifter = state.currentLifter ?: return
    val following = state.nextLifter
    PhoenixGroupCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PartnerLifterMark(lifter, profiles)
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    // One announcement per turn change.
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            ) {
                Text(
                    stringResource(if (upNext) Res.string.partner_turn_up_next else Res.string.partner_turn_now),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    partnerDisplayName(lifter),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (following != null && following.id != lifter.id) {
                    PhoenixMutedText(stringResource(Res.string.partner_turn_next, partnerDisplayName(following)))
                }
            }
        }
        if (lifter.isGuest) PhoenixMutedText(stringResource(Res.string.partner_turn_guest_note))
        content()
    }
}

/**
 * The one-line turn strip for the workout HUD, where height is scarce: the lifter's colour mark
 * and "Now Lifting • name" during a set, "Up Next • name" between sets.
 */
@Composable
internal fun PartnerTurnStrip(
    state: PartnerSessionState,
    profiles: List<UserProfile>,
    upNext: Boolean,
    modifier: Modifier = Modifier,
) {
    val lifter = state.currentLifter ?: return
    val label = stringResource(if (upNext) Res.string.partner_turn_up_next else Res.string.partner_turn_now)
    PhoenixRowSurface(modifier = modifier) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PartnerLifterMark(lifter, profiles, size = 28.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                "$label • ${partnerDisplayName(lifter)}",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** The SetReady panel: the turn banner plus the handover and turn controls. */
@Composable
internal fun PartnerSetReadyPanel(
    state: PartnerSessionState,
    profiles: List<UserProfile>,
    onSwap: () -> Unit,
    onSkipTimer: () -> Unit,
    onSkipTurn: () -> Unit,
    onOptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PartnerTurnBanner(state = state, profiles = profiles, modifier = modifier) {
        val handover = state.handover
        val lifterName = state.currentLifter?.let { partnerDisplayName(it) }
        when {
            handover?.awaitingSwap == true && lifterName != null -> {
                Text(
                    stringResource(Res.string.partner_swap_waiting, lifterName),
                    style = MaterialTheme.typography.bodyMedium,
                )
                PhoenixButton(
                    label = stringResource(Res.string.partner_swap),
                    onClick = onSwap,
                    style = PhoenixButtonStyle.Primary,
                    icon = Icons.Default.SwapHoriz,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            handover != null && handover.timerRemainingSeconds > 0 -> {
                Text(
                    stringResource(Res.string.partner_swap_timer_status, handover.timerRemainingSeconds),
                    style = MaterialTheme.typography.bodyMedium,
                )
                PhoenixButton(
                    label = stringResource(Res.string.partner_skip_timer),
                    onClick = onSkipTimer,
                    icon = Icons.Default.SkipNext,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        val skipTurn: @Composable (Modifier) -> Unit = { buttonModifier ->
            PhoenixButton(
                label = stringResource(Res.string.partner_skip_turn),
                onClick = onSkipTurn,
                icon = Icons.Default.SkipNext,
                modifier = buttonModifier,
            )
        }
        val options: @Composable (Modifier) -> Unit = { buttonModifier ->
            PhoenixButton(
                label = stringResource(Res.string.partner_options),
                onClick = onOptions,
                icon = Icons.Default.Tune,
                modifier = buttonModifier,
            )
        }
        if (isCompactAccessibilityLayout()) {
            Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
                if (state.isPartnered) skipTurn(Modifier.fillMaxWidth())
                options(Modifier.fillMaxWidth())
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
                if (state.isPartnered) skipTurn(Modifier.weight(1f))
                options(Modifier.weight(1f))
            }
        }
    }
}

/** The routine overview entry: set up a partner workout, or open the running one's options. */
@Composable
internal fun PartnerWorkoutEntry(
    state: PartnerSessionState?,
    onSetup: () -> Unit,
    onOptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val partnerNames = state?.participants
        ?.filter { it.id != PartnerSessionController.PRIMARY_ID && it.id in state.activeIds }
        ?.map { partnerDisplayName(it) }
        .orEmpty()
    PhoenixNavRow(
        title = stringResource(Res.string.partner_workout_title),
        onClick = if (state == null) onSetup else onOptions,
        modifier = modifier,
        detail = if (state == null) {
            stringResource(Res.string.partner_workout_entry_detail)
        } else if (partnerNames.isNotEmpty()) {
            stringResource(Res.string.partner_workout_active_detail, partnerNames.joinToString())
        } else {
            null
        },
        leadingIcon = Icons.Default.Group,
        leadingTint = if (state != null) MaterialTheme.colorScheme.primary else null,
    )
}

/**
 * Partner options. Null actions are hidden: extra set and order changes only apply between sets
 * on SetReady (order also on the overview), drop-outs only while two people are lifting.
 */
@Composable
internal fun PartnerOptionsDialog(
    state: PartnerSessionState,
    onExtraSet: (() -> Unit)?,
    onChangeOrder: (() -> Unit)?,
    onDropOut: (String) -> Unit,
    onEnd: () -> Unit,
    onDismiss: () -> Unit,
) {
    PhoenixModalDialogFrame(
        title = stringResource(Res.string.partner_options),
        onDismiss = onDismiss,
        actions = {
            PhoenixDialogActions(
                confirmLabel = stringResource(Res.string.action_close),
                onConfirm = onDismiss,
                modifier = Modifier.weight(1f),
            )
        },
    ) {
        val extraFor = state.lastLifter?.takeIf { it.id in state.activeIds }
        if (onExtraSet != null && extraFor != null) {
            PhoenixNavRow(
                title = stringResource(Res.string.partner_extra_set, partnerDisplayName(extraFor)),
                onClick = onExtraSet,
                leadingIcon = Icons.Default.Repeat,
                endIcon = null,
            )
        }
        if (onChangeOrder != null && state.isPartnered) {
            PhoenixNavRow(
                title = stringResource(Res.string.partner_change_order),
                onClick = onChangeOrder,
                leadingIcon = Icons.Default.SwapVert,
                endIcon = null,
            )
        }
        if (state.isPartnered) {
            state.activeOrder.mapNotNull(state::participant).forEach { participant ->
                PhoenixNavRow(
                    title = stringResource(Res.string.partner_drop_out, partnerDisplayName(participant)),
                    onClick = { onDropOut(participant.id) },
                    leadingIcon = Icons.Default.PersonRemove,
                    endIcon = null,
                )
            }
        }
        PhoenixNavRow(
            title = stringResource(Res.string.partner_end),
            onClick = onEnd,
            leadingIcon = Icons.Default.Group,
            endIcon = null,
            destructive = true,
        )
        PhoenixMutedText(stringResource(Res.string.partner_options_note))
    }
}

/**
 * Partner workout setup: who the partner is (another local profile or a guest), who lifts
 * first, how turns change, the optional swap timer, and who wears the heart-rate strap.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PartnerSetupDialog(
    owner: UserProfile,
    profiles: List<UserProfile>,
    onStart: (PartnerSetup) -> Unit,
    onDismiss: () -> Unit,
) {
    val candidates = remember(owner.id, profiles) { profiles.filter { it.id != owner.id } }
    // A null partner is a guest.
    var partnerId by remember { mutableStateOf(candidates.firstOrNull()?.id) }
    var partnerLiftsFirst by remember { mutableStateOf(false) }
    var swapMode by remember { mutableStateOf(PartnerSwapMode.AUTO) }
    var swapTimerSeconds by remember { mutableIntStateOf(0) }
    var strapOwner by remember { mutableStateOf(PartnerStrapOwner.PRIMARY) }

    val partner = candidates.firstOrNull { it.id == partnerId }
    val isGuest = partner == null
    val guestName = stringResource(Res.string.partner_setup_guest)
    val partnerName = partner?.name ?: guestName
    // A guest never records heart rate, so they cannot be the strap owner.
    val strapOptions = if (isGuest) {
        listOf(PartnerStrapOwner.PRIMARY, PartnerStrapOwner.NOBODY)
    } else {
        PartnerStrapOwner.entries
    }
    val effectiveStrapOwner = strapOwner.takeIf { it in strapOptions } ?: PartnerStrapOwner.NOBODY

    PhoenixModalDialogFrame(
        title = stringResource(Res.string.partner_workout_title),
        subtitle = stringResource(Res.string.partner_setup_subtitle),
        onDismiss = onDismiss,
        actions = {
            PhoenixDialogActions(
                confirmLabel = stringResource(Res.string.partner_setup_start),
                onConfirm = {
                    onStart(
                        PartnerSetup(
                            partnerProfileId = partner?.id,
                            partnerLiftsFirst = partnerLiftsFirst,
                            swapMode = swapMode,
                            swapTimerSeconds = swapTimerSeconds,
                            strapOwner = effectiveStrapOwner,
                        ),
                    )
                },
                modifier = Modifier.weight(1f),
                dismissLabel = stringResource(Res.string.action_cancel),
                onDismiss = onDismiss,
            )
        },
    ) {
        PhoenixSectionTitle(stringResource(Res.string.partner_setup_partner), Modifier.semanticsHeading())
        FlowRow(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
        ) {
            candidates.forEach { profile ->
                PhoenixFilterPill(
                    label = profile.name,
                    selected = partnerId == profile.id,
                    onClick = { partnerId = profile.id },
                    dotColor = ProfileColors[normalizedProfileColorIndex(profile.colorIndex)],
                    role = Role.RadioButton,
                )
            }
            PhoenixFilterPill(
                label = guestName,
                selected = isGuest,
                onClick = { partnerId = null },
                icon = Icons.Default.Person,
                role = Role.RadioButton,
            )
        }
        PhoenixMutedText(
            stringResource(if (isGuest) Res.string.partner_setup_guest_note else Res.string.partner_setup_profile_note),
        )

        PhoenixSectionTitle(stringResource(Res.string.partner_setup_first), Modifier.semanticsHeading())
        ResponsiveSegmentedSelector(
            options = listOf(false, true),
            selectedOption = partnerLiftsFirst,
            onSelect = { partnerLiftsFirst = it },
            labelForOption = { first -> if (first) partnerName else owner.name },
        )

        PhoenixSectionTitle(stringResource(Res.string.partner_setup_swap), Modifier.semanticsHeading())
        ResponsiveSegmentedSelector(
            options = PartnerSwapMode.entries,
            selectedOption = swapMode,
            onSelect = { swapMode = it },
            labelForOption = { mode ->
                stringResource(
                    when (mode) {
                        PartnerSwapMode.AUTO -> Res.string.partner_setup_swap_auto
                        PartnerSwapMode.MANUAL -> Res.string.partner_setup_swap_manual
                    },
                )
            },
        )
        PhoenixMutedText(
            stringResource(
                when (swapMode) {
                    PartnerSwapMode.AUTO -> Res.string.partner_setup_swap_auto_note
                    PartnerSwapMode.MANUAL -> Res.string.partner_setup_swap_manual_note
                },
            ),
        )

        PhoenixSectionTitle(stringResource(Res.string.partner_setup_timer), Modifier.semanticsHeading())
        FlowRow(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
        ) {
            PartnerSessionController.SWAP_TIMER_OPTIONS_SECONDS.forEach { seconds ->
                PhoenixFilterPill(
                    label = if (seconds == 0) {
                        stringResource(Res.string.partner_setup_timer_off)
                    } else {
                        stringResource(Res.string.partner_setup_timer_seconds, seconds)
                    },
                    selected = swapTimerSeconds == seconds,
                    onClick = { swapTimerSeconds = seconds },
                    role = Role.RadioButton,
                )
            }
        }
        PhoenixMutedText(stringResource(Res.string.partner_setup_timer_note))

        PhoenixSectionTitle(stringResource(Res.string.partner_setup_strap), Modifier.semanticsHeading())
        ResponsiveSegmentedSelector(
            options = strapOptions,
            selectedOption = effectiveStrapOwner,
            onSelect = { strapOwner = it },
            labelForOption = { option ->
                when (option) {
                    PartnerStrapOwner.PRIMARY -> owner.name
                    PartnerStrapOwner.PARTNER -> partnerName
                    PartnerStrapOwner.NOBODY -> stringResource(Res.string.partner_setup_strap_nobody)
                }
            },
        )
        PhoenixMutedText(stringResource(Res.string.partner_setup_strap_note))
    }
}

private fun Modifier.semanticsHeading(): Modifier = semantics { heading() }
