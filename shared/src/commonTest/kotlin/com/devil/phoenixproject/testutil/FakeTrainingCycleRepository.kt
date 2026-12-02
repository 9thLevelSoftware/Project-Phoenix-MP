package com.devil.phoenixproject.testutil

import com.devil.phoenixproject.data.repository.ActiveCycleAction
import com.devil.phoenixproject.data.repository.TrainingCycleRepository
import com.devil.phoenixproject.data.repository.resolve
import com.devil.phoenixproject.domain.model.CycleDay
import com.devil.phoenixproject.domain.model.CycleItem
import com.devil.phoenixproject.domain.model.CycleProgress
import com.devil.phoenixproject.domain.model.CycleProgression
import com.devil.phoenixproject.domain.model.TrainingCycle
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.domain.model.generateUUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * Fake TrainingCycleRepository for testing.
 * Provides in-memory storage for training cycles and their progress, scoped by profileId.
 */
@Suppress("unused") // Test utility methods are available for future tests
class FakeTrainingCycleRepository(private val activeProfileId: () -> String? = { "default" }) : TrainingCycleRepository {

    private val cycles = mutableMapOf<String, TrainingCycle>()
    private val cycleDays = mutableMapOf<String, MutableList<CycleDay>>()
    private val cycleProgress = mutableMapOf<String, CycleProgress>()
    private val cycleProgressions = mutableMapOf<String, CycleProgression>()
    private val activeCycleIds = mutableMapOf<String, String?>()

    // Keep rejected calls observable: no mutation alone does not prove the guard was used.
    val activeActionAttempts = mutableListOf<Triple<String, String, ActiveCycleAction>>()
    private val _callLog = mutableListOf<String>()
    val callLog: List<String> get() = _callLog.toList()
    val updateCycleProgressAttempts = mutableListOf<CycleProgress>()
    var beforeUpdateCycleProgress: suspend (CycleProgress) -> Unit = {}

    fun resetCallLog() { _callLog.clear() }

    private val _cyclesFlow = MutableStateFlow<List<TrainingCycle>>(emptyList())
    private val activeCycleFlows = mutableMapOf<String, MutableStateFlow<TrainingCycle?>>()

    private fun activeCycleFlowFor(profileId: String): MutableStateFlow<TrainingCycle?> =
        activeCycleFlows.getOrPut(profileId) {
            MutableStateFlow(activeCycleIds[profileId]?.let { cycles[it]?.takeIf { c -> c.profileId == profileId } })
        }

    private fun storeCycle(cycle: TrainingCycle) {
        cycles[cycle.id] = cycle
        cycleDays[cycle.id] = cycle.days.toMutableList()
        if (cycle.isActive) {
            cycles.entries.forEach { (id, existing) ->
                if (existing.profileId == cycle.profileId && id != cycle.id && existing.isActive) {
                    cycles[id] = existing.copy(isActive = false)
                }
            }
            activeCycleIds[cycle.profileId] = cycle.id
        } else if (activeCycleIds[cycle.profileId] == cycle.id) {
            activeCycleIds.remove(cycle.profileId)
        }
        updateFlows()
    }

    // Test control methods
    fun addCycle(cycle: TrainingCycle) {
        storeCycle(cycle)
    }

    private fun updateFlows() {
        _cyclesFlow.value = cycles.values.sortedByDescending { it.createdAt }
        for ((profileId, flow) in activeCycleFlows) {
            val activeId = activeCycleIds[profileId]
            flow.value = activeId?.let { cycles[it]?.takeIf { cycle -> cycle.profileId == profileId } }
        }
    }

    // ========== TrainingCycleRepository interface implementation ==========

    override fun getAllCycles(profileId: String): Flow<List<TrainingCycle>> =
        _cyclesFlow.map { list -> list.filter { it.profileId == profileId } }

    override suspend fun getCycleById(cycleId: String): TrainingCycle? = cycles[cycleId]

    override fun getActiveCycle(profileId: String): Flow<TrainingCycle?> = activeCycleFlowFor(profileId)

    override suspend fun saveCycle(cycle: TrainingCycle) {
        storeCycle(cycle)
    }

    override suspend fun updateCycle(cycle: TrainingCycle) {
        storeCycle(cycle)
    }

    override suspend fun updateWeekNumber(cycleId: String, weekNumber: Int) {
        val cycle = cycles[cycleId] ?: return
        cycles[cycleId] = cycle.copy(weekNumber = weekNumber)
        updateFlows()
    }

    override suspend fun setActiveCycle(cycleId: String, profileId: String) {
        val selected = cycles[cycleId] ?: return
        if (selected.profileId != profileId) return
        if (activeCycleIds[profileId] == cycleId && selected.isActive) {
            if (cycleId !in cycleProgress) initializeProgress(cycleId)
            return
        }
        val previousActiveId = activeCycleIds[profileId]
        if (previousActiveId != null && previousActiveId != cycleId) {
            cycles[previousActiveId]?.let { prev ->
                cycles[previousActiveId] = prev.copy(isActive = false)
            }
        }
        cycles[cycleId] = selected.copy(isActive = true)
        activeCycleIds[profileId] = cycleId
        // Reset progress on activation so deactivate/reactivate starts fresh
        if (cycleProgress.containsKey(cycleId)) {
            resetStoredProgress(cycleId)
        } else {
            initializeProgress(cycleId)
        }
        updateFlows()
    }

    override suspend fun deleteCycle(cycleId: String) {
        val removed = cycles.remove(cycleId)
        cycleDays.remove(cycleId)
        cycleProgress.remove(cycleId)
        cycleProgressions.remove(cycleId)
        if (removed != null && activeCycleIds[removed.profileId] == cycleId) {
            activeCycleIds.remove(removed.profileId)
        } else {
            activeCycleIds.entries.removeAll { it.value == cycleId }
        }
        updateFlows()
    }

    override suspend fun getCycleDays(cycleId: String): List<CycleDay> = cycleDays[cycleId]?.sortedBy { it.dayNumber } ?: emptyList()

    override suspend fun addCycleDay(day: CycleDay) {
        cycleDays.getOrPut(day.cycleId) { mutableListOf() }.add(day)
    }

    override suspend fun updateCycleDay(day: CycleDay) {
        cycleDays[day.cycleId]?.let { days ->
            val index = days.indexOfFirst { it.id == day.id }
            if (index >= 0) {
                days[index] = day
            }
        }
    }

    override suspend fun getCycleProgress(cycleId: String): CycleProgress? {
        _callLog.add("getCycleProgress")
        return cycleProgress[cycleId]
    }

    override suspend fun applyActiveCycleAction(profileId: String, cycleId: String, action: ActiveCycleAction): CycleProgress? {
        _callLog.add("applyActiveCycleAction")
        activeActionAttempts += Triple(profileId, cycleId, action)
        fun ownsCycle() = activeProfileId() == profileId && cycles[cycleId]?.profileId == profileId && activeCycleIds[profileId] == cycleId
        if (!ownsCycle()) return null
        val stored = cycleProgress[cycleId]
        val days = getCycleDays(cycleId)
        val updated = action.resolve(cycleId, days, stored) ?: return null
        if (updated != stored) {
            updateCycleProgressAttempts += updated
            beforeUpdateCycleProgress(updated)
            if (!ownsCycle() || cycleProgress[cycleId] != stored || getCycleDays(cycleId) != days) return null
            cycleProgress[cycleId] = updated
        }
        return updated
    }

    override suspend fun initializeProgress(cycleId: String): CycleProgress {
        val now = currentTimeMillis()
        val progress = CycleProgress(
            id = generateUUID(),
            cycleId = cycleId,
            currentDayNumber = 1,
            lastCompletedDate = null,
            cycleStartDate = now,
            lastAdvancedAt = null,
            completedDays = emptySet(),
            missedDays = emptySet(),
            rotationCount = 0,
        )
        cycleProgress[cycleId] = progress
        return progress
    }

    override suspend fun advanceToNextDay(cycleId: String): Int {
        val progress = cycleProgress[cycleId] ?: initializeProgress(cycleId)
        val days = cycleDays[cycleId] ?: return 1
        val totalDays = days.size

        val newProgress = progress.advanceToNextDay(totalDays, markMissed = false)
        cycleProgress[cycleId] = newProgress

        return newProgress.currentDayNumber
    }

    private fun resetStoredProgress(cycleId: String) {
        cycleProgress[cycleId]?.let { progress ->
            cycleProgress[cycleId] = progress.copy(
                currentDayNumber = 1,
                lastCompletedDate = null,
                lastAdvancedAt = null,
                completedDays = emptySet(),
                missedDays = emptySet(),
                rotationCount = 0,
            )
        }
    }

    override suspend fun jumpToDay(cycleId: String, dayNumber: Int) {
        cycleProgress[cycleId]?.let { progress ->
            cycleProgress[cycleId] = progress.copy(
                currentDayNumber = dayNumber,
            )
        }
    }

    override suspend fun markDayCompleted(cycleId: String) {
        cycleProgress[cycleId]?.let { progress ->
            val newProgress = progress.markDayCompleted(progress.currentDayNumber)
            cycleProgress[cycleId] = newProgress
        }
    }

    override suspend fun updateCycleProgress(progress: CycleProgress) {
        updateCycleProgressAttempts += progress
        beforeUpdateCycleProgress(progress)
        cycleProgress[progress.cycleId] = progress
    }

    override suspend fun checkAndAutoAdvance(cycleId: String): CycleProgress? {
        _callLog.add("checkAndAutoAdvance")
        val progress = cycleProgress[cycleId] ?: return null
        val totalDays = cycleDays[cycleId]?.size ?: return progress
        if (totalDays == 0) return progress

        val daysToAdvance = progress.pendingAutoAdvanceDays()
        if (daysToAdvance <= 0) return progress

        var updated = progress
        repeat(daysToAdvance) {
            val shouldMarkMissed = updated.currentDayNumber !in updated.completedDays
            updated = updated.advanceToNextDay(totalDays, markMissed = shouldMarkMissed)
        }
        cycleProgress[cycleId] = updated
        return updated
    }

    override suspend fun getCycleProgression(cycleId: String): CycleProgression? = cycleProgressions[cycleId]

    override suspend fun saveCycleProgression(progression: CycleProgression) {
        cycleProgressions[progression.cycleId] = progression
    }

    override suspend fun deleteCycleProgression(cycleId: String) {
        cycleProgressions.remove(cycleId)
    }

    override suspend fun getCycleItems(cycleId: String): List<CycleItem> {
        val days = cycleDays[cycleId] ?: return emptyList()

        return days.sortedBy { it.dayNumber }.map { day ->
            CycleItem.fromCycleDay(
                day = day,
                routineName = day.routineId,
                exerciseCount = 0,
            )
        }
    }

    override suspend fun clearActiveCycle(profileId: String) {
        activeCycleIds.remove(profileId)?.let { cycleId ->
            cycles[cycleId]?.let { cycle ->
                cycles[cycleId] = cycle.copy(isActive = false)
            }
        }
        updateFlows()
    }
}
