package com.devil.phoenixproject.presentation.screen

import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.devil.phoenixproject.data.repository.ActiveProfileContext
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutExportIndex
import com.devil.phoenixproject.domain.model.WorkoutExportSelection
import com.devil.phoenixproject.presentation.components.WorkoutExportPicker1534
import com.devil.phoenixproject.presentation.components.select
import com.devil.phoenixproject.presentation.viewmodel.MainViewModel
import com.devil.phoenixproject.util.CsvExporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*

internal class AnalyticsHistoryRequest(val owner: ActiveProfileContext.Ready) {
    val zone = TimeZone.currentSystemDefault()
}

private class HistorySnapshot(val index: WorkoutExportIndex, val names: Map<String, String>, val unit: WeightUnit) {
    fun namesFor(selection: WorkoutExportSelection) = selection.rows.mapNotNull { it.exerciseId }.distinct()
        .associateWith(names::getValue)
}

@Composable
internal fun AnalyticsTargetedHistoryPicker(
    request: AnalyticsHistoryRequest,
    viewModel: MainViewModel,
    profiles: UserProfileRepository,
    exporter: CsvExporter,
    isCurrent: () -> Boolean,
    onDismiss: () -> Unit,
) {
    val profileId = request.owner.profile.id
    // A fresh Ready object is published after a switch, including a switch away and back.
    fun ownsRequest() = isCurrent() && profiles.activeProfileContext.value === request.owner &&
        profiles.activeProfile.value?.id == profileId

    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<HistorySnapshot?>(null) }
    var busy by remember { mutableStateOf(false) }
    var changed by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var loadAttempt by remember { mutableIntStateOf(0) }
    val unknown = stringResource(Res.string.history_unknown_exercise)
    val format = stringResource(Res.string.analytics_targeted_history_format)

    suspend fun readSnapshot() = withContext(Dispatchers.Default) {
        val rows = viewModel.workoutRepository.getAllSessions(profileId).first()
        val index = WorkoutExportIndex(profileId, request.zone, rows)
        val names = index.groups.flatMap { group -> group.rows.mapNotNull { it.exerciseId } }.distinct()
            .associateWith { viewModel.exerciseRepository.getExerciseById(it)?.name ?: unknown }
        HistorySnapshot(index, names, viewModel.weightUnit.value)
    }

    LaunchedEffect(request) {
        profiles.activeProfileContext.first { it !== request.owner }
        onDismiss()
    }
    LaunchedEffect(request, loadAttempt) {
        try {
            val initial = readSnapshot()
            if (ownsRequest()) snapshot = initial else onDismiss()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (ownsRequest()) failure = e.message.orEmpty() else onDismiss()
        }
    }

    val displayed = snapshot
    if (displayed == null && failure == null) {
        AlertDialog(onDismissRequest = onDismiss, title = { Text(format) }, text = { LinearProgressIndicator() },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } })
    }
    if (displayed != null) {
        WorkoutExportPicker1534(index = displayed.index, formatLabel = format, busy = busy, changed = changed,
            onDismiss = onDismiss, onConfirm = confirm@{ selectionScope, preview ->
                if (!ownsRequest()) { onDismiss(); return@confirm }
                if (busy || preview.rows.isEmpty() || snapshot !== displayed) return@confirm
                busy = true
                scope.launch {
                    try {
                        val fresh = readSnapshot()
                        if (!ownsRequest()) { onDismiss(); return@launch }
                        val selected = selectionScope.select(fresh.index)
                        val names = fresh.namesFor(selected)
                        if (selected != preview || names != displayed.namesFor(preview) || fresh.unit != displayed.unit) {
                            snapshot = fresh
                            changed = true
                            return@launch
                        }
                        withContext(Dispatchers.Default) {
                            val file = exporter.prepareTargetedWorkoutHistory(selected.rows, names, fresh.unit, viewModel::formatWeight)
                            // Keep cleanup on the preparing side: cancellation may drop a withContext return value.
                            try {
                                withContext(Dispatchers.Main) { file.shareIfCurrent(::ownsRequest) }
                            } finally {
                                file.discardIfUnshared()
                            }
                        }
                        onDismiss()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (ownsRequest()) failure = e.message.orEmpty() else onDismiss()
                    } finally {
                        busy = false
                    }
                }
            })
    }
    failure?.let { message ->
        val closeFailure = { if (displayed == null) onDismiss() else failure = null }
        AlertDialog(onDismissRequest = closeFailure, title = { Text(format) },
            text = { Text(stringResource(Res.string.export_failed, message)) },
            confirmButton = {
                TextButton(onClick = {
                    failure = null
                    if (displayed == null) loadAttempt++
                }) { Text(stringResource(if (displayed == null) Res.string.action_retry else Res.string.action_ok)) }
            })
    }
}
