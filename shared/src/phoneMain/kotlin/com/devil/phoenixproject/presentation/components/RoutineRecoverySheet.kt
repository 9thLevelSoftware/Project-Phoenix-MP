package com.devil.phoenixproject.presentation.components

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.repository.RoutineRecoveryItem
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.data.sync.PortalTokenStorage
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.presentation.util.WeightDisplayFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.action_preview
import projectphoenix.shared.generated.resources.label_kg
import projectphoenix.shared.generated.resources.label_lbs
import projectphoenix.shared.generated.resources.recovery_hide_preview
import projectphoenix.shared.generated.resources.recovery_planned_set_slot
import projectphoenix.shared.generated.resources.recovery_reason_duplicate
import projectphoenix.shared.generated.resources.recovery_reason_server_deleted
import projectphoenix.shared.generated.resources.recovery_recover_deleted_routines_count
import projectphoenix.shared.generated.resources.recovery_recover_deleted_routines_title
import projectphoenix.shared.generated.resources.recovery_reps_count
import projectphoenix.shared.generated.resources.recovery_restore_as_copy
import projectphoenix.shared.generated.resources.recovery_restored
import projectphoenix.shared.generated.resources.recovery_sets_format
import projectphoenix.shared.generated.resources.recovery_sheet_description

/**
 * Issue #1162 — recoverable routines surface (DailyRoutinesScreen/RoutinesTab).
 *
 * Shows routines that were retained in the local-only recovery store before a
 * destructive coalesce or a server-reported hard delete, for the signed-in portal
 * user and the active profile only. `cycle_routine_*` template deletions are
 * never surfaced as user routines. Restoring is explicit restore-as-copy: fresh
 * routine and child UUIDs in the same profile, never the server-deleted identity,
 * never a silent cycle or history reconnect. The list screen is never blocked by
 * a dialog — this is a dismissible sheet behind an explicit entry point, and the
 * preview shows the conflicting source programming including planned-set slots
 * that were dropped when duplicates were cleaned up.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutineRecoveryHost(
    modifier: Modifier = Modifier,
    weightUnit: WeightUnit = WeightUnit.KG,
    workoutRepository: WorkoutRepository = koinInject(),
    profileRepository: UserProfileRepository = koinInject(),
    portalTokenStorage: PortalTokenStorage = koinInject(),
) {
    val activeProfile by profileRepository.activeProfile.collectAsState()
    val authUser by portalTokenStorage.currentUser.collectAsState()
    val scope = rememberCoroutineScope()

    // Issue #1162 final audit R4: the authorized scope is the AUTHENTICATED
    // portal user plus the active profile it owns — never stored linkage or a
    // caller string alone. A logout, an account switch or a profile change
    // changes this key immediately, and a scope whose stored owner is not the
    // signed-in account (e.g. the former owner after an account switch) is not
    // an authorized scope at all.
    val profileId = activeProfile?.id
    val authId = authUser?.id
    val scopeKey: String? =
        if (profileId != null && authId != null && activeProfile?.supabaseUserId == authId) {
            "$profileId#$authId"
        } else {
            null
        }
    // Latest scope key for stale-publication checks from in-flight loads (R4 UI).
    val currentScopeKey = rememberUpdatedState(scopeKey)

    // Scope-keyed state (R4 UI): a scope change resets items, sheet and preview
    // immediately — nothing carries over between owners or profiles.
    var items by remember(scopeKey) { mutableStateOf<List<RoutineRecoveryItem>>(emptyList()) }
    var sheetOpen by remember(scopeKey) { mutableStateOf(false) }
    var expandedKey by remember(scopeKey) { mutableStateOf<String?>(null) }
    // Bumped on explicit entry and after restore so the surface revalidates (R5).
    var refreshTick by remember(scopeKey) { mutableStateOf(0) }
    // Snapshots restored in this scope: restore keeps the snapshot listed (it is
    // never consumed), so the button itself has to show that the copy exists.
    val restoredKeys = remember(scopeKey) { mutableStateSetOf<String>() }

    LaunchedEffect(scopeKey, refreshTick) {
        if (scopeKey == null || profileId == null || authId == null) {
            items = emptyList()
            return@LaunchedEffect
        }
        try {
            // Issue #1162 final audit R5: observe the owner/profile-scoped
            // recovery store so newly retained snapshots surface on the mounted
            // screen without a remount. The repository re-authorizes at every
            // emission.
            workoutRepository
                .observeRoutineRecoveries(profileId = profileId, portalUserId = authId)
                .collect { loaded ->
                    // An in-flight load must never publish into a scope that
                    // changed while it was running (R4 UI).
                    if (currentScopeKey.value == scopeKey) {
                        items = loaded
                    }
                }
        } catch (e: CancellationException) {
            // Scope change or disposal: propagate, never swallow.
            throw e
        } catch (e: Exception) {
            Logger.w(e) { "RoutineRecovery: could not load recoverable routines" }
        }
    }

    if (scopeKey != null && items.isNotEmpty()) {
        FilledTonalButton(
            onClick = {
                sheetOpen = true
                // Explicit entry revalidates the list (R5).
                refreshTick += 1
            },
            modifier = modifier,
        ) {
            Text(stringResource(Res.string.recovery_recover_deleted_routines_count, items.size))
        }
    }

    if (sheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { sheetOpen = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            RoutineRecoveryList(
                items = items,
                expandedKey = expandedKey,
                restoredKeys = restoredKeys,
                weightUnit = weightUnit,
                onTogglePreview = { key -> expandedKey = if (expandedKey == key) null else key },
                onRestore = restore@{ item, key ->
                    val targetProfileId = profileId
                    val targetAuthId = authId
                    if (targetProfileId == null || targetAuthId == null) return@restore
                    scope.launch {
                        val newId = try {
                            // Revalidated at execution time by the
                            // repository (R4): a scope that changed
                            // after the list loaded cannot restore.
                            workoutRepository.restoreRoutineRecoveryAsCopy(
                                recoveryId = item.recoveryId,
                                graphIndex = item.graphIndex,
                                profileId = targetProfileId,
                                portalUserId = targetAuthId,
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Logger.w(e) { "RoutineRecovery: restore failed for $key" }
                            null
                        }
                        if (newId != null) restoredKeys += key
                        // Revalidate the explicit entry after restore (R5).
                        refreshTick += 1
                    }
                },
                onClose = { sheetOpen = false },
            )
        }
    }
}

private val RoutineRecoveryItem.key: String get() = "$recoveryId#$graphIndex"

/** The recovery sheet's contents: one card per retained routine, with its preview and restore. */
@Composable
internal fun RoutineRecoveryList(
    items: List<RoutineRecoveryItem>,
    expandedKey: String?,
    restoredKeys: Set<String>,
    weightUnit: WeightUnit,
    onTogglePreview: (key: String) -> Unit,
    onRestore: (item: RoutineRecoveryItem, key: String) -> Unit,
    onClose: () -> Unit,
) {
    val sides = PhoenixScreenDefaults.HorizontalPadding
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 16.dp),
    ) {
        PhoenixSheetHeader(
            title = stringResource(Res.string.recovery_recover_deleted_routines_title),
            onClose = onClose,
        )
        PhoenixMutedText(
            stringResource(Res.string.recovery_sheet_description),
            modifier = Modifier.padding(start = sides, end = sides, bottom = 12.dp),
        )
        LazyColumn(
            contentPadding = PaddingValues(horizontal = sides),
            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
        ) {
            items(items, key = { it.key }) { item ->
                val key = item.key
                RoutineRecoveryCard(
                    item = item,
                    expanded = expandedKey == key,
                    restored = key in restoredKeys,
                    weightUnit = weightUnit,
                    onTogglePreview = { onTogglePreview(key) },
                    onRestore = { onRestore(item, key) },
                )
            }
        }
    }
}

@Composable
private fun RoutineRecoveryCard(
    item: RoutineRecoveryItem,
    expanded: Boolean,
    restored: Boolean,
    weightUnit: WeightUnit,
    onTogglePreview: () -> Unit,
    onRestore: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column {
                Text(item.routineName, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                PhoenixMutedText(
                    stringResource(
                        when (item.reason) {
                            "alias_coalesce" -> Res.string.recovery_reason_duplicate
                            else -> Res.string.recovery_reason_server_deleted
                        },
                    ),
                )
            }
            if (expanded) {
                val unitLabel = stringResource(
                    if (weightUnit == WeightUnit.LB) Res.string.label_lbs else Res.string.label_kg,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                            MaterialTheme.shapes.small,
                        )
                        .padding(12.dp),
                ) {
                    item.exercises.forEach { exercise ->
                        Text(
                            exercise.exerciseName,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            stringResource(Res.string.recovery_sets_format, exercise.setReps),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        exercise.plannedSets.forEach { plannedSet ->
                            val slotPrefix = stringResource(
                                Res.string.recovery_planned_set_slot,
                                plannedSet.setNumber,
                                plannedSet.setType,
                            )
                            val repsPart = plannedSet.targetReps?.let {
                                " · " + stringResource(Res.string.recovery_reps_count, it)
                            }.orEmpty()
                            val weightPart = plannedSet.targetWeightKg?.let { kg ->
                                " · ${WeightDisplayFormatter.formatDisplayWeight(kg.toFloat(), weightUnit)} $unitLabel"
                            }.orEmpty()
                            Text(
                                slotPrefix + repsPart + weightPart,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }
            }
            val previewButton: @Composable (Modifier) -> Unit = { buttonModifier ->
                PhoenixButton(
                    label = stringResource(if (expanded) Res.string.recovery_hide_preview else Res.string.action_preview),
                    onClick = onTogglePreview,
                    modifier = buttonModifier,
                    height = 56.dp,
                )
            }
            val restoreButton: @Composable (Modifier) -> Unit = { buttonModifier ->
                PhoenixButton(
                    label = stringResource(
                        if (restored) Res.string.recovery_restored else Res.string.recovery_restore_as_copy,
                    ),
                    onClick = onRestore,
                    modifier = buttonModifier,
                    style = if (restored) PhoenixButtonStyle.Secondary else PhoenixButtonStyle.Primary,
                    enabled = !restored,
                    height = 56.dp,
                )
            }
            if (isCompactAccessibilityLayout()) {
                previewButton(Modifier.fillMaxWidth())
                restoreButton(Modifier.fillMaxWidth())
            } else {
                Row(
                    modifier = Modifier.height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    previewButton(Modifier.weight(1f).fillMaxHeight())
                    restoreButton(Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

