package com.devil.phoenixproject.presentation.viewmodel

import com.devil.phoenixproject.data.export.PowerHistoryExporter
import com.devil.phoenixproject.data.integration.CsvExporter
import com.devil.phoenixproject.data.repository.ActiveProfileContext
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutExportIndex
import com.devil.phoenixproject.domain.model.WorkoutExportSelection
import com.devil.phoenixproject.util.rethrowIfCancellation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone

internal enum class StrongExportPhase { Loading, LoadFailed, Picker, Preparing, Warning, ConfirmPower, Save }

// Reference identity distinguishes successive attempts even when the bytes are identical.
internal class StrongOutput(val fileName: String, val content: String, val json: Boolean = false)
internal class StrongSelection(val select: (WorkoutExportIndex) -> WorkoutExportSelection, val preview: WorkoutExportSelection)
internal data class StrongExportDraft(
    val id: Long,
    val index: WorkoutExportIndex,
    val unit: WeightUnit,
    val phase: StrongExportPhase,
    val changed: Boolean = false,
    val failed: Boolean = false,
    val selection: StrongSelection? = null,
    val output: StrongOutput? = null,
)

/** Local, transient export transaction. No fallback to the full-history writer. */
internal class StrongExportController(
    private val scope: CoroutineScope,
    private val workouts: WorkoutRepository,
    private val profiles: UserProfileRepository,
    private val power: PowerHistoryExporter,
    private val worker: CoroutineDispatcher,
) {
    private val draft = MutableStateFlow<StrongExportDraft?>(null)
    val state = draft.asStateFlow()
    private var nextId = 0L

    init {
        // Invalidate at the switch, not at the next main-loop turn: switching back
        // to the original profile must never revive a disclosure or a file callback.
        scope.launch(Dispatchers.Unconfined) {
            profiles.activeProfileContext.collect { context ->
                val active = (context as? ActiveProfileContext.Ready)?.profile?.id
                draft.update { it?.takeIf { request -> request.index.profileId == active } }
            }
        }
    }

    private fun active() = (profiles.activeProfileContext.value as? ActiveProfileContext.Ready)?.profile?.id
        ?.takeIf { it == profiles.activeProfile.value?.id }

    private fun owned(id: Long) = draft.value?.takeIf { it.id == id && it.index.profileId == active() }

    fun open(unit: WeightUnit) {
        val profile = active() ?: return
        val d = StrongExportDraft(++nextId, WorkoutExportIndex(profile, TimeZone.currentSystemDefault(), emptyList()), unit, StrongExportPhase.Loading)
        if (draft.compareAndSet(null, d)) load(d)
    }

    private suspend fun readIndex(d: StrongExportDraft) = withContext(worker) {
        WorkoutExportIndex(d.index.profileId, d.index.zone, workouts.getAllSessions(d.index.profileId).first())
    }

    private fun load(d: StrongExportDraft) = run(d, StrongExportPhase.LoadFailed) {
        d.copy(index = readIndex(d), phase = StrongExportPhase.Picker)
    }

    fun retryLoad(id: Long) {
        val d = owned(id)?.takeIf { it.phase == StrongExportPhase.LoadFailed } ?: return
        val loading = d.copy(phase = StrongExportPhase.Loading, failed = false)
        if (draft.compareAndSet(d, loading)) load(loading)
    }

    fun dismiss(id: Long) { draft.update { it?.takeUnless { d -> d.id == id } } }

    /** External preferences can change while the sheet is open. Never serialize
     * with different units under a confirmation made for the original units. */
    fun updateUnit(id: Long, unit: WeightUnit) {
        val d = owned(id)?.takeIf { it.unit != unit } ?: return
        val phase = when (d.phase) {
            StrongExportPhase.Loading, StrongExportPhase.LoadFailed -> StrongExportPhase.Loading
            else -> StrongExportPhase.Picker
        }
        val next = d.copy(unit = unit, phase = phase, changed = true, failed = false, selection = null, output = null)
        if (draft.compareAndSet(d, next) && phase == StrongExportPhase.Loading) load(next)
    }

    private fun run(d: StrongExportDraft, failure: StrongExportPhase, action: suspend () -> StrongExportDraft) {
        scope.launch {
            if (owned(d.id) !== d) return@launch
            val result = try { action() } catch (e: Exception) {
                e.rethrowIfCancellation()
                d.copy(phase = failure, failed = true, output = null)
            }
            if (owned(d.id) === d) draft.compareAndSet(d, result)
        }
    }

    fun confirm(id: Long, select: (WorkoutExportIndex) -> WorkoutExportSelection, preview: WorkoutExportSelection) {
        val d = owned(id)?.takeIf { it.phase == StrongExportPhase.Picker } ?: return
        if (preview.rows.isEmpty()) return
        val preparing = d.copy(phase = StrongExportPhase.Preparing, changed = false, failed = false, selection = StrongSelection(select, preview))
        if (draft.compareAndSet(d, preparing)) prepare(preparing, checkPower = true)
    }

    private fun prepare(d: StrongExportDraft, checkPower: Boolean) = run(d, StrongExportPhase.Picker) {
        val warn = checkPower && try { withContext(worker) { power.hasPowerData(d.index.profileId) } } catch (e: Exception) {
            e.rethrowIfCancellation()
            true // Unknown is not evidence that omission is safe.
        }
        val fresh = readIndex(d)
        val selection = requireNotNull(d.selection)
        withContext(worker) {
            val confirmed = selection.select(fresh)
            when {
                confirmed != selection.preview || confirmed.rows.isEmpty() -> d.copy(index = fresh, phase = StrongExportPhase.Picker, changed = true, selection = null)
                warn -> d.copy(phase = StrongExportPhase.Warning)
                else -> d.copy(phase = StrongExportPhase.Save, output = StrongOutput("phoenix_workouts.csv", CsvExporter.generateTargetedStrongCsv(confirmed.rows, d.unit)))
            }
        }
    }

    private fun transition(id: Long, from: StrongExportPhase, to: StrongExportPhase): StrongExportDraft? {
        val d = owned(id)?.takeIf { it.phase == from } ?: return null
        val next = d.copy(phase = to, failed = false)
        return next.takeIf { draft.compareAndSet(d, next) }
    }

    fun choosePower(id: Long) { transition(id, StrongExportPhase.Warning, StrongExportPhase.ConfirmPower) }
    fun backToWarning(id: Long) { transition(id, StrongExportPhase.ConfirmPower, StrongExportPhase.Warning) }
    fun continueCsv(id: Long) { transition(id, StrongExportPhase.Warning, StrongExportPhase.Preparing)?.let { prepare(it, checkPower = false) } }

    fun confirmPower(id: Long) {
        val d = transition(id, StrongExportPhase.ConfirmPower, StrongExportPhase.Preparing) ?: return
        run(d, StrongExportPhase.ConfirmPower) {
            val file = withContext(worker) { power.exportPowerData(d.index.profileId) }
            d.copy(phase = StrongExportPhase.Save, output = StrongOutput(file.displayName, file.content, json = true))
        }
    }

    fun canSave(id: Long, output: StrongOutput) = owned(id)?.output === output

    fun finishSave(id: Long, output: StrongOutput, saved: Boolean): Boolean {
        val d = owned(id)?.takeIf { it.output === output } ?: return false
        val retry = if (output.json) StrongExportPhase.ConfirmPower else StrongExportPhase.Picker
        return draft.compareAndSet(d, if (saved) null else d.copy(phase = retry, output = null, failed = true))
    }
}
