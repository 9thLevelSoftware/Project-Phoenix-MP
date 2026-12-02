package com.devil.phoenixproject.data.repository

import com.devil.phoenixproject.domain.model.CycleDay
import com.devil.phoenixproject.domain.model.CycleItem
import com.devil.phoenixproject.domain.model.CycleProgress
import com.devil.phoenixproject.domain.model.CycleProgression
import com.devil.phoenixproject.domain.model.TrainingCycle
import kotlinx.coroutines.flow.Flow

sealed interface ActiveCycleAction {
    data object Refresh : ActiveCycleAction
    data class Complete(val expectedDay: Int) : ActiveCycleAction
    data class SkipRest(val expectedDay: Int) : ActiveCycleAction
    data class Jump(val expectedDay: Int, val targetDay: Int) : ActiveCycleAction
}

/** Null means the captured action is stale or invalid. A missing row is never authority to jump. */
internal fun ActiveCycleAction.resolve(cycleId: String, days: List<CycleDay>, stored: CycleProgress?): CycleProgress? {
    val progress = stored ?: CycleProgress.create(cycleId = cycleId)
    val current = days.singleOrNull { it.dayNumber == progress.currentDayNumber && it.dayNumber > 0 }
    return when (this) {
        ActiveCycleAction.Refresh -> {
            var updated = progress
            if (current != null) {
                repeat(progress.pendingAutoAdvanceDays()) {
                    updated = updated.advanceToNextDay(days.size, updated.currentDayNumber !in updated.completedDays)
                }
            }
            updated
        }
        is ActiveCycleAction.Complete -> {
            if (current == null || current.dayNumber != expectedDay || current.isRestDay || expectedDay in progress.completedDays) return null
            progress.markDayCompleted(expectedDay)
        }
        is ActiveCycleAction.SkipRest -> {
            if (current == null || current.dayNumber != expectedDay || !current.isRestDay) return null
            progress.advanceToNextDay(days.size).takeIf { next -> days.any { it.dayNumber == next.currentDayNumber } }
        }
        is ActiveCycleAction.Jump -> {
            if (stored == null || current?.dayNumber != expectedDay || targetDay < 1 || days.none { it.dayNumber == targetDay }) return null
            progress.copy(currentDayNumber = targetDay)
        }
    }
}

/** Local sync bookkeeping for a cycle's structural graph. */
data class CycleSyncState(
    val cycleId: String,
    val dirtyGeneration: Long,
    val acknowledgedGeneration: Long,
)

/** A clocked local deletion that may only be acknowledged by its original account. */
data class PendingCycleDeletion(
    val id: String,
    val updatedAt: Long,
    val generation: Long,
)

/** Recoverable local cycle structure saved before a rejected push is overwritten. */
data class CycleConflictDraft(
    val id: String,
    val cycleId: String,
    val rejectedUpdatedAt: Long,
    val cycle: TrainingCycle,
)

/**
 * Repository for Training Cycle operations.
 * Handles the rolling schedule system that replaces WeeklyProgram.
 */
interface TrainingCycleRepository {

    // Sync scaffolds: implementations become durable with migration 50.
    suspend fun getCycleSyncState(cycleId: String): CycleSyncState? = null

    suspend fun acknowledgeCycleGeneration(cycleId: String, sentGeneration: Long) = Unit

    suspend fun getPendingCycleDeletions(ownerUserId: String, profileId: String): List<PendingCycleDeletion> = emptyList()

    suspend fun acknowledgeCycleDeletions(
        ownerUserId: String,
        sentGenerationsById: Map<String, Long>,
        acknowledgedIds: Set<String>,
        at: Long,
    ) = Unit

    /**
     * Moves a still-pending (portal-rejected) cycle deletion's clock to [at] or later, so the
     * next push can win the portal's clocked gate over a newer web edit (PR 20).
     */
    suspend fun restampPendingCycleDeletion(cycleId: String, at: Long) = Unit

    /** Persist the exact immutable component that was sent, rather than re-reading mutable state. */
    suspend fun saveRejectedCycleDraft(snapshot: CycleComponentSnapshot, rejectedUpdatedAt: Long) = Unit

    suspend fun getCycleConflictDrafts(profileId: String): List<CycleConflictDraft> = emptyList()

    suspend fun keepServerCycle(draftId: String) = Unit

    suspend fun saveCycleDraftAsCopy(draftId: String): String? = null

    // ==================== Training Cycles ====================

    /**
     * Get all training cycles ordered by creation date (newest first).
     */
    fun getAllCycles(profileId: String): Flow<List<TrainingCycle>>

    /**
     * Get a specific training cycle by ID.
     */
    suspend fun getCycleById(cycleId: String): TrainingCycle?

    /**
     * Get the currently active training cycle (only one can be active).
     */
    fun getActiveCycle(profileId: String): Flow<TrainingCycle?>

    /**
     * Save a new training cycle (including its days).
     */
    suspend fun saveCycle(cycle: TrainingCycle)

    /**
     * Update an existing training cycle.
     */
    suspend fun updateCycle(cycle: TrainingCycle)

    /**
     * Update the persisted 5/3/1 week for a cycle.
     */
    suspend fun updateWeekNumber(cycleId: String, weekNumber: Int)

    /**
     * Set a cycle as the active one (deactivates all others).
     */
    suspend fun setActiveCycle(cycleId: String, profileId: String)

    /**
     * Deactivate all cycles (no active cycle).
     */
    suspend fun clearActiveCycle(profileId: String)

    /**
     * Delete a training cycle and all its related data.
     */
    suspend fun deleteCycle(cycleId: String)

    // ==================== Cycle Days ====================

    /**
     * Get all days for a specific cycle, ordered by day number.
     */
    suspend fun getCycleDays(cycleId: String): List<CycleDay>

    /**
     * Add a day to a cycle.
     */
    suspend fun addCycleDay(day: CycleDay)

    /**
     * Update an existing cycle day.
     */
    suspend fun updateCycleDay(day: CycleDay)

    // ==================== Cycle Progress ====================

    /** Applies only to the expected profile's still-active cycle, using its live days and progress. */
    suspend fun applyActiveCycleAction(profileId: String, cycleId: String, action: ActiveCycleAction): CycleProgress?

    /**
     * Get progress for a specific cycle.
     */
    suspend fun getCycleProgress(cycleId: String): CycleProgress?

    /**
     * Initialize progress for a cycle (called when cycle is first activated).
     */
    suspend fun initializeProgress(cycleId: String): CycleProgress

    /**
     * Advance to the next day in the cycle.
     * Wraps to day 1 if at the end.
     * @return The new current day number
     */
    suspend fun advanceToNextDay(cycleId: String): Int

    /**
     * Jump to a specific day in the cycle.
     */
    suspend fun jumpToDay(cycleId: String, dayNumber: Int)

    /**
     * Mark a day as completed (updates last completed date).
     */
    suspend fun markDayCompleted(cycleId: String)

    /**
     * Update cycle progress with a full CycleProgress object.
     * Used when using the CycleProgress model methods like markDayCompleted().
     */
    suspend fun updateCycleProgress(progress: CycleProgress)

    /**
     * Check if auto-advance is needed (one or more calendar days elapsed) and perform it.
     * If auto-advance is triggered, marks skipped days as missed and advances accordingly.
     * @return Current CycleProgress (possibly auto-advanced), or null if no progress exists
     */
    suspend fun checkAndAutoAdvance(cycleId: String): CycleProgress?

    // ==================== Cycle Progression ====================

    /**
     * Get progression settings for a cycle.
     */
    suspend fun getCycleProgression(cycleId: String): CycleProgression?

    /**
     * Save or update progression settings for a cycle.
     */
    suspend fun saveCycleProgression(progression: CycleProgression)

    /**
     * Delete progression settings for a cycle.
     */
    suspend fun deleteCycleProgression(cycleId: String)

    // ==================== Cycle Items (UI-facing) ====================

    /**
     * Get cycle days as CycleItems with routine info.
     * This is the primary method for the new playlist-style UI.
     */
    suspend fun getCycleItems(cycleId: String): List<CycleItem>
}
